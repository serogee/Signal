import type { CandleStream } from '../binance/candle-stream.ts';
import { fetchTime } from '../binance/client.ts';
import { startOfDay } from '../scan/pick-coins.ts';
import type { Alert } from './alerts.ts';
import type { CoinHistory } from './coin-history.ts';
import { joinChanges, Watcher } from './watcher.ts';
import type { Changes, Inputs, Saved } from './watcher.ts';

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;
/** Binance needs a moment to finish a candle. */
const AFTER_CLOSE = 3000;
const SCAN_AT = 30_000;

export interface LiveInputs extends Inputs {
  /** When Scan again was last pressed, or 0. */
  rescanAt: number;
}

/** Where everything is saved. Firestore in real use, and memory in tests. */
export interface Store {
  load(now: number): Promise<Saved>;
  /** Calls [changed] with the inputs at the start, and after each change in the app. */
  watch(changed: (inputs: LiveInputs) => void): void;
  save(changes: Changes): Promise<void>;
  deleteOld(now: number): Promise<void>;
}

export type Send = (alerts: Alert[]) => Promise<void>;
export type Log = (text: string) => void;

/** When the next check is due: 3 seconds into each minute, and 30 seconds into each UTC day for the scan. */
export function nextCheck(now: number): number {
  const minute = Math.floor((now - AFTER_CLOSE) / MINUTE) * MINUTE + MINUTE + AFTER_CLOSE;
  const scan = startOfDay(now) + SCAN_AT;
  return now < scan ? Math.min(minute, scan) : minute;
}

/** Runs the checks on time, one after the other, and saves and sends what they find. */
export class Server {
  private readonly store: Store;
  private readonly send: Send;
  private readonly log: Log;
  private readonly stream: CandleStream | null;
  private readonly history: CoinHistory | null;
  private watcher: Watcher | null = null;
  private inputs: LiveInputs | null = null;
  private scannedFor = 0;
  private timer: NodeJS.Timeout | null = null;
  private running: Promise<void> | null = null;
  private again = false;
  private stopped = false;
  private unsaved: Changes | null = null;
  private waiting: Alert[] = [];
  /** How far Binance's clock is ahead of ours. */
  private offset = 0;
  private clockReadAt = 0;

  constructor(
    store: Store,
    send: Send,
    log: Log,
    stream: CandleStream | null = null,
    history: CoinHistory | null = null,
  ) {
    this.store = store;
    this.send = send;
    this.log = log;
    this.stream = stream;
    this.history = history;
  }

  private now = (): number => Date.now() + this.offset;

  async start(): Promise<void> {
    const saved = await this.store.load(this.now());
    this.watcher = new Watcher(saved, this.stream, this.log, this.history);
    this.waiting = this.watcher.takeUnsent(this.now());
    this.scannedFor = saved.scan?.scan.time ?? 0;
    this.store.watch((inputs) => {
      this.inputs = inputs;
      this.checkNow();
    });
    this.plan();
  }

  async stop(): Promise<void> {
    this.stopped = true;
    if (this.timer) clearTimeout(this.timer);
    await this.running;
    this.stream?.close();
  }

  /** Checks at once, or right after the check that is running now. */
  checkNow(): void {
    if (this.running) {
      this.again = true;
      return;
    }
    this.running = this.run().finally(() => {
      this.running = null;
      if (!this.again || this.stopped) return;
      this.again = false;
      this.checkNow();
    });
  }

  private plan(): void {
    if (this.stopped) return;
    const now = this.now();
    this.timer = setTimeout(
      () => {
        this.checkNow();
        this.plan();
      },
      nextCheck(now) - now,
    );
  }

  private async run(): Promise<void> {
    if (!this.inputs || !this.watcher) return;
    try {
      await this.readClock();
      const { rescanAt } = this.inputs;
      const rescan = rescanAt > this.scannedFor;
      const changes = await this.watcher.check(this.inputs, this.now(), rescan);
      if (rescan) this.scannedFor = rescanAt;
      for (const problem of changes.problems) this.log(`Problem: ${problem}`);
      for (const alert of changes.alerts) this.log(describe(alert));
      this.unsaved = joinChanges(this.unsaved, changes);
    } catch (error) {
      this.log(`The check failed: ${messageOf(error)}`);
    }
    await this.saveAndSend();
  }

  /** An alert is sent only after it is saved, so that a crash cannot send it twice with two numbers. */
  private async saveAndSend(): Promise<void> {
    try {
      const changes = this.unsaved;
      if (changes) {
        await this.store.save(changes);
        this.unsaved = null;
        this.waiting.push(...changes.alerts.filter((a) => a.notify));
        if (changes.scan) await this.store.deleteOld(this.now());
      }
      this.waiting = this.waiting.filter((a) => a.keepUntil > this.now());
      if (this.waiting.length === 0) return;
      await this.send(this.waiting);
      this.waiting = [];
    } catch (error) {
      this.log(`Firebase did not answer: ${messageOf(error)}. Trying again with the next check`);
    }
  }

  private async readClock(): Promise<void> {
    if (Date.now() - this.clockReadAt < HOUR) return;
    this.clockReadAt = Date.now();
    try {
      const before = Date.now();
      const time = await fetchTime();
      // Rounded, because Binance refuses a time with a part of a millisecond.
      this.offset = Math.round(time - (before + Date.now()) / 2);
      if (Math.abs(this.offset) > 2000) {
        this.log(
          `The clock of this computer is ${Math.round(-this.offset / 1000)} seconds off. Using Binance's`,
        );
      }
    } catch (error) {
      this.log(`Binance's clock could not be read: ${messageOf(error)}`);
    }
  }
}

const messageOf = (error: unknown): string => (error instanceof Error ? error.message : String(error));

const describe = (a: Alert): string =>
  [a.type, a.symbol, a.side, a.entry, a.text, a.notify || a.type === 'NEW_LIST' ? null : '(not sent)']
    .filter((part) => part !== null)
    .join(' ');
