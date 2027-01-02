import type { CandleStream } from '../binance/candle-stream.ts';
import {
  clearBackgroundQuietWindow,
  fetchTime,
  setBackgroundQuietWindow,
  type BackgroundQuietWindowHook,
} from '../binance/client.ts';
import type { BrktBot } from '../bot/bot.ts';
import type { BrktAlert } from '../brkt/alerts.ts';
import {
  BrktBacktestSync,
  type BrktBacktestAllDeltas,
  type BrktBacktestAllMemories,
  type BrktBacktestDeltaDocument,
  type BrktBacktestMemory,
} from '../brkt/backtest-sync.ts';
import type { BrktCoinHistory } from '../brkt/history.ts';
import type { BrktSettings } from '../brkt/settings.ts';
import type { BrktTradeRecord } from '../brkt/trades.ts';
import {
  BrktWatcher,
  joinBrktChanges,
  type BrktBotWatchOverlay,
  type BrktChanges,
  type BrktInputs,
  type BrktMemory,
  type BrktSaved,
} from '../brkt/watcher.ts';
import {
  V5BacktestSync,
  type V5BacktestDeltaDocument,
  type V5BacktestMemory,
} from '../results/backtest-sync.ts';
import { startOfDay } from '../scan/pick-coins.ts';
import { fetchRules, scanMarket, type DayCache } from '../scan/scan.ts';
import type { Alert } from './alerts.ts';
import type { CoinHistory } from './coin-history.ts';
import { tagLog } from './log.ts';
import { ProgressWriter, type ScanProgress } from './scan-progress.ts';
import { joinChanges, Watcher } from './watcher.ts';
import type { Changes, Inputs, Saved, SavedScan } from './watcher.ts';

const MINUTE = 60_000;
const HOUR = 3_600_000;
const CLOCK_SYNC_INTERVAL = 15 * MINUTE;
const SLEEP_JUMP_THRESHOLD = 2 * MINUTE;
/** Binance needs a moment to finish a candle. */
const AFTER_CLOSE = 3000;
const SCAN_AT = 30_000;
const V5_TOP_OF_HOUR_YIELD_MS = 5_000;

export interface LiveInputs extends Inputs {
  /** When Scan again was last pressed, or 0. */
  rescanAt: number;
}

/** Isolated storage contract for Brkt. Never touches V5 collections or documents. */
export interface BrktStore {
  load(now: number): Promise<BrktSaved>;
  watch(changed: (inputs: BrktInputs) => void): void;
  save(changes: BrktChanges): Promise<void>;
  deleteOld(now: number): Promise<void>;
  watchTests?(asked: () => void): void;
  loadBacktest?(): Promise<BrktBacktestMemory | Partial<BrktBacktestAllMemories> | null>;
  saveBacktest?(
    memory: BrktBacktestMemory | BrktBacktestAllMemories,
    delta: BrktBacktestDeltaDocument | BrktBacktestAllDeltas,
  ): Promise<void>;
  /** Atomically upgrades legacy v0.4.x config/brktSettings defaults once and records brkt2SettingsMigrated in memory/brkt. */
  migrateBrkt2Settings?(memory: BrktMemory | null): Promise<BrktMemory>;
}

/** Where everything is saved. Firestore in real use, and memory in tests. */
export interface Store {
  load(now: number): Promise<Saved>;
  /** Optional fallback read of memory/scan so Brkt3 can boot safely if V5 load() fails. */
  loadScan?(): Promise<SavedScan | null>;
  /** Calls [changed] with the inputs at the start, and after each change in the app. */
  watch(changed: (inputs: LiveInputs) => void): void;
  save(changes: Changes): Promise<void>;
  saveProgress(progress: ScanProgress): Promise<void>;
  deleteOld(now: number): Promise<void>;
  loadV5Backtest?(): Promise<V5BacktestMemory | null>;
  saveV5Backtest?(memory: V5BacktestMemory, delta: V5BacktestDeltaDocument): Promise<void>;
  brkt?: BrktStore;
}

export type Send = (alerts: Alert[]) => Promise<void>;
export type SendBrkt = (alerts: BrktAlert[]) => Promise<void>;
export type Log = (text: string) => void;

/** When the next check is due: 3 seconds into each minute, and 30 seconds into each UTC day for the scan. */
export function nextCheck(now: number): number {
  const minute = Math.floor((now - AFTER_CLOSE) / MINUTE) * MINUTE + MINUTE + AFTER_CLOSE;
  const scan = startOfDay(now) + SCAN_AT;
  return now < scan ? Math.min(minute, scan) : minute;
}

/** Formats an outage duration for connection restored logs. */
export function formatOutage(ms: number): string {
  const totalSeconds = Math.max(0, Math.round(ms / 1000));
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return minutes > 0 ? `${hours}h ${minutes}m` : `${hours}h`;
  if (minutes > 0) return seconds > 0 ? `${minutes}m ${seconds}s` : `${minutes}m`;
  return `${seconds}s`;
}

/** Runs the checks on time, one after the other, and saves and sends what they find. */
export class Server {
  private readonly store: Store;
  private readonly send: Send;
  private readonly sendBrkt: SendBrkt | null;
  private readonly serverLog: Log;
  private readonly v5Log: Log;
  private readonly brktLog: Log;
  private readonly stream: CandleStream | null;
  private readonly brktStream: CandleStream | null;
  private readonly history: CoinHistory | null;
  private readonly brktHistory: BrktCoinHistory | null;
  private readonly bot: BrktBot | null;
  private watcher: Watcher | null = null;
  private sharedScan: SavedScan | null = null;
  private standaloneScanRunning: Promise<SavedScan | null> | null = null;
  private readonly standaloneDayCache: DayCache = new Map();
  private v5BacktestSync: V5BacktestSync | null = null;
  private brktWatcher: BrktWatcher | null = null;
  private brktBacktestSync: BrktBacktestSync | null = null;
  private inputs: LiveInputs | null = null;
  private brktInputs: BrktInputs | null = null;
  private scannedFor = 0;
  /** The request whose list is made but not saved yet. */
  private unanswered: number | null = null;
  private readonly progress: ProgressWriter;
  private timer: NodeJS.Timeout | null = null;
  private fastBrktTimer: NodeJS.Timeout | null = null;
  private unsubCandleClose: (() => void) | null = null;
  private quietWindowHook: BackgroundQuietWindowHook | null = null;
  private readonly closed1hByHour = new Map<number, Set<string>>();
  private brktFastHourAttempted = 0;
  private brktFastHourSkipPending = 0;
  private pendingFastBrktHour: number | null = null;
  private brktRunning: Promise<void> | null = null;
  private brktAgain = false;
  private v5Running: Promise<void> | null = null;
  private v5Again = false;
  private backtestRunning: Promise<void> | null = null;
  private stopped = false;
  private unsaved: Changes | null = null;
  private brktUnsaved: BrktChanges | null = null;
  private waiting: Alert[] = [];
  private brktWaiting: BrktAlert[] = [];
  private brktCleanedDay = 0;
  private v5BacktestRetryAt = 0;
  private brktBacktestRetryAt = 0;
  /** How far Binance's clock is ahead of ours. */
  private offset = 0;
  private clockReadAt = 0;
  private clockReading: Promise<void> | null = null;
  private clockReadingForced = false;
  private lastTickWallMs = 0;
  private offlineSince: number | null = null;

  constructor(
    store: Store,
    send: Send,
    log: Log,
    stream: CandleStream | null = null,
    history: CoinHistory | null = null,
    sendBrkt: SendBrkt | null = null,
    brktHistory: BrktCoinHistory | null = null,
    bot: BrktBot | null = null,
    brktStream: CandleStream | null = stream,
  ) {
    this.store = store;
    this.send = send;
    this.sendBrkt = sendBrkt;
    this.serverLog = tagLog(log, 'Server');
    this.v5Log = tagLog(log, 'V5');
    this.brktLog = tagLog(log, 'Brkt3');
    this.stream = stream;
    this.brktStream = brktStream;
    this.history = history;
    this.brktHistory = brktHistory;
    this.bot = bot;
    this.progress = new ProgressWriter(
      (progress) => store.saveProgress(progress),
      (error) => this.serverLog(`The progress of the scan could not be saved: ${messageOf(error)}`),
    );
  }

  /** Shared Binance-synced timestamp used by Server, BrktWatcher, BrktBot, and BinanceTrader. */
  syncedNow = (): number => Date.now() + this.offset;

  private now = (): number => this.syncedNow();

  /** Combined view of all active execution lanes (used by tests awaiting idle state). */
  get running(): Promise<void> | null {
    const active = [this.brktRunning, this.v5Running, this.backtestRunning].filter(
      (p): p is Promise<void> => p !== null,
    );
    if (active.length === 0) return null;
    return Promise.all(active).then(() => undefined);
  }

  hasInFlightBotOrder(): boolean {
    return Boolean(this.bot?.hasInFlightOrder());
  }

  isCheckingBrkt(): boolean {
    return this.brktRunning !== null;
  }

  beginStopping(): void {
    this.bot?.beginStopping?.();
  }

  private activeScan(): SavedScan | null {
    return this.watcher?.currentScan ?? this.sharedScan;
  }

  async start(): Promise<void> {
    if (this.stopped) return;
    const startNow = this.now();
    const [v5Load, brktLoad] = await Promise.allSettled([
      this.store.load(startNow),
      this.store.brkt ? this.store.brkt.load(startNow) : Promise.resolve(null),
    ]);
    if (this.stopped) return;

    if (v5Load.status === 'fulfilled') {
      const saved = v5Load.value;
      this.watcher = new Watcher(saved, this.stream, this.serverLog, this.history);
      this.sharedScan = saved.scan;
      this.waiting = this.watcher.takeUnsent(this.now());
      this.scannedFor = saved.scan?.scan.time ?? 0;

      if (this.store.loadV5Backtest && this.store.saveV5Backtest) {
        const v5BtMemory = await this.store.loadV5Backtest().catch((error) => {
          this.v5Log(`Backtest memory could not be loaded: ${messageOf(error)}`);
          return null;
        });
        if (this.stopped) return;
        this.v5BacktestSync = new V5BacktestSync(v5BtMemory);
      }
    } else {
      if (!this.store.brkt) throw v5Load.reason;
      // Never instantiate a blank V5 Watcher on transient load failure (would overwrite memory/server).
      this.watcher = null;
      this.v5Log(`Could not start: ${messageOf(v5Load.reason)}. Brkt3 keeps running`);
      this.sharedScan = (await this.store.loadScan?.().catch(() => null)) ?? null;
      if (this.stopped) return;
    }

    let loadedBrktSettings: BrktSettings | undefined;
    let loadedBrktTrades: readonly BrktTradeRecord[] = [];
    if (this.store.brkt) {
      if (brktLoad.status === 'fulfilled' && brktLoad.value !== null) {
        try {
          const brktSaved = brktLoad.value;
          loadedBrktSettings = brktSaved.settings ?? undefined;
          loadedBrktTrades = brktSaved.trades;
          if (this.store.brkt.migrateBrkt2Settings && !brktSaved.memory?.brkt2SettingsMigrated) {
            brktSaved.memory = await this.store.brkt.migrateBrkt2Settings(brktSaved.memory);
            if (this.stopped) return;
          }
          this.brktWatcher = new BrktWatcher(brktSaved, this.brktStream, this.brktLog, this.brktHistory);
          this.brktWaiting = this.brktWatcher.takeUnsent(this.now());
          if (this.store.brkt.loadBacktest && this.store.brkt.saveBacktest) {
            const btMemory = await this.store.brkt.loadBacktest().catch((error) => {
              this.brktLog(`Backtest memory could not be loaded: ${messageOf(error)}`);
              return null;
            });
            if (this.stopped) return;
            this.brktBacktestSync = new BrktBacktestSync(btMemory);
          }
        } catch (error) {
          this.brktLog(`Could not start: ${messageOf(error)}. V5 keeps running`);
        }
      } else if (brktLoad.status === 'rejected') {
        this.brktLog(`Could not start: ${messageOf(brktLoad.reason)}. V5 keeps running`);
      }
    }

    if (!this.watcher && !this.brktWatcher && v5Load.status === 'rejected') {
      throw v5Load.reason;
    }

    if (this.stopped) return;

    if (this.bot) {
      try {
        await this.readClock(true);
        if (this.stopped) return;
        await this.bot.start(this.brktInputs?.settings ?? loadedBrktSettings, loadedBrktTrades);
      } catch (error) {
        this.brktLog(`Bot could not start: ${messageOf(error)}. Brkt3 and V5 keep running`);
      }
    }

    if (this.stopped) return;

    if (this.brktWatcher || this.bot) {
      this.quietWindowHook = {
        now: () => this.syncedNow(),
        isActive: () => this.bot?.isActive() === true,
      };
      setBackgroundQuietWindow(this.quietWindowHook);
    }

    if (this.brktStream && this.brktWatcher && !this.stopped) {
      this.unsubCandleClose = this.brktStream.onCandleClose((symbol, interval, openTime) => {
        this.onCandleClose(symbol, interval, openTime);
      });
    }

    if (this.brktWatcher && this.store.brkt && !this.stopped) {
      try {
        this.store.brkt.watch((inputs) => {
          this.brktInputs = inputs;
          this.brktFastHourSkipPending = 0;
          this.bot?.updateAppBrktSettings(inputs.settings);
          this.checkBrktNow();
        });
      } catch (error) {
        this.brktLog(`Could not watch Brkt3 settings: ${messageOf(error)}. V5 keeps running`);
      }
    }

    if (this.watcher && !this.stopped) {
      this.store.watch((inputs) => {
        const asked = inputs.rescanAt > Math.max(this.scannedFor, this.inputs?.rescanAt ?? 0);
        this.inputs = inputs;
        // The app hears this at once, even when another check has to end first.
        if (asked) this.report(inputs.rescanAt, 'SCANNING');
        this.checkV5Now();
      });
    }
    if (!this.stopped) this.plan();
  }

  async stop(): Promise<void> {
    this.stopped = true;
    if (this.quietWindowHook) {
      clearBackgroundQuietWindow(this.quietWindowHook);
      this.quietWindowHook = null;
    }
    this.bot?.beginStopping?.();
    this.pendingFastBrktHour = null;
    if (this.timer) clearTimeout(this.timer);
    if (this.fastBrktTimer) {
      clearTimeout(this.fastBrktTimer);
      this.fastBrktTimer = null;
    }
    this.unsubCandleClose?.();
    this.unsubCandleClose = null;
    // Drain Brkt3 + Bot lease + WebSockets immediately without waiting behind slow V5 or backtest lanes.
    await this.brktRunning;
    await this.bot?.stop();
    this.brktWatcher?.stop();
    this.brktStream?.close();
    if (this.stream && this.stream !== this.brktStream) {
      this.stream.close();
    }
    await Promise.allSettled([this.v5Running, this.backtestRunning]);
  }

  private drainBrktQueue(): void {
    this.brktRunning = null;
    if (this.stopped) return;
    if (this.pendingFastBrktHour !== null) {
      const hourStart = this.pendingFastBrktHour;
      this.pendingFastBrktHour = null;
      if (this.now() < hourStart + AFTER_CLOSE) {
        this.startFastBrkt(hourStart);
        return;
      }
    }
    if (!this.brktAgain) return;
    this.brktAgain = false;
    this.checkBrktNow();
  }

  private drainV5Queue(): void {
    this.v5Running = null;
    if (this.stopped || !this.v5Again) return;
    this.v5Again = false;
    this.checkV5Now();
  }

  /** Checks Brkt3 and V5 on their independent lanes (Brkt3 starts first so :00 priority holds). */
  checkNow(): void {
    this.checkBrktNow();
    this.checkV5Now();
  }

  private checkBrktNow(): void {
    if (this.stopped || !this.brktWatcher || !this.brktInputs) return;
    if (this.brktRunning) {
      this.brktAgain = true;
      return;
    }
    this.brktRunning = this.runBrktLane()
      .catch((error) => this.brktLog(`Unexpected Brkt3 lane error: ${messageOf(error)}`))
      .finally(() => this.drainBrktQueue());
  }

  private checkV5Now(): void {
    if (this.stopped || !this.watcher || !this.inputs) return;
    if (this.v5Running) {
      this.v5Again = true;
      return;
    }
    this.v5Running = this.runV5Lane()
      .catch((error) => this.v5Log(`Unexpected V5 lane error: ${messageOf(error)}`))
      .finally(() => this.drainV5Queue());
  }

  private onCandleClose(symbol: string, interval: string, openTime: number): void {
    if (this.stopped || interval !== '1h' || !this.brktWatcher || this.bot?.isEnabled() !== true) return;
    const hourStart = openTime + HOUR;
    if (hourStart <= this.brktFastHourAttempted) return;
    const now = this.now();
    if (Math.abs(now - hourStart) > AFTER_CLOSE) return;

    let closed = this.closed1hByHour.get(hourStart);
    if (!closed) {
      closed = new Set<string>();
      this.closed1hByHour.set(hourStart, closed);
      for (const key of this.closed1hByHour.keys()) {
        if (key < hourStart - HOUR) this.closed1hByHour.delete(key);
      }
    }
    closed.add(symbol);

    const targets = this.brktWatcher.activeHourlySymbols();
    if (targets.length === 0 || !targets.every((s) => closed!.has(s))) return;

    this.brktFastHourAttempted = hourStart;
    if (now >= hourStart) {
      this.triggerFastBrkt(hourStart);
    } else {
      this.scheduleFastBrkt(hourStart);
    }
  }

  private scheduleFastBrkt(hourStart: number, retries = 0): void {
    const remaining = hourStart - this.now();
    if (remaining <= 0) {
      this.triggerFastBrkt(hourStart);
      return;
    }
    if (retries >= 5) return;
    if (this.fastBrktTimer) clearTimeout(this.fastBrktTimer);
    this.fastBrktTimer = setTimeout(() => {
      this.fastBrktTimer = null;
      if (this.stopped) return;
      if (this.now() < hourStart) {
        this.scheduleFastBrkt(hourStart, retries + 1);
        return;
      }
      this.triggerFastBrkt(hourStart);
    }, remaining + 20);
  }

  private triggerFastBrkt(hourStart: number): void {
    if (this.stopped) return;
    if (this.brktRunning) {
      this.pendingFastBrktHour = hourStart;
      return;
    }
    this.startFastBrkt(hourStart);
  }

  private startFastBrkt(hourStart: number): void {
    this.brktRunning = this.runBrktOnly(hourStart)
      .catch((error) => this.brktLog(`Unexpected fast Brkt3 error: ${messageOf(error)}`))
      .finally(() => this.drainBrktQueue());
  }

  private async runBrktOnly(hourStart: number): Promise<void> {
    if (!this.activeScan() || !this.brktWatcher || !this.brktInputs) return;
    await this.readClock(false, true);
    if (this.now() < hourStart) return;
    const { ok, hadProblems } = await this.runBrkt();
    if (ok && !hadProblems) {
      this.brktFastHourSkipPending = hourStart;
    }
    if (ok) this.markConnected();
  }

  private async runBrktLane(): Promise<void> {
    if (!this.brktWatcher || !this.brktInputs) return;
    const deferClock = new Date(this.now()).getUTCMinutes() === 0 && this.activeScan() !== null;
    await this.readClock(false, deferClock);
    const tickNow = this.now();
    const tickMinute = new Date(tickNow).getUTCMinutes();
    const hourStart = Math.floor(tickNow / HOUR) * HOUR;
    if (tickMinute === 0) {
      const skipDuplicateBrkt =
        this.brktFastHourSkipPending === hourStart && tickNow < hourStart + AFTER_CLOSE + 5_000;
      if (this.brktFastHourSkipPending === hourStart) this.brktFastHourSkipPending = 0;
      if (skipDuplicateBrkt) return;
    }
    const { ok } = await this.runBrkt();
    if (ok) this.markConnected();
    this.maybeStartBacktestSync();
  }

  private async waitBrktYield(maxMs: number): Promise<void> {
    const active = this.brktRunning;
    if (!active) return;
    let timer: NodeJS.Timeout | null = null;
    await Promise.race([
      active,
      new Promise<void>((resolve) => {
        timer = setTimeout(resolve, maxMs);
        timer.unref();
      }),
    ]).finally(() => {
      if (timer) clearTimeout(timer);
    });
  }

  private isBacktestSyncWindow(now: number): boolean {
    const minute = new Date(now).getUTCMinutes();
    return minute >= 1 && minute < 55;
  }

  private maybeStartBacktestSync(): void {
    if (this.stopped || this.backtestRunning) return;
    const scan = this.activeScan();
    if (!scan) return;
    const now = this.now();
    if (!this.isBacktestSyncWindow(now)) return;
    const needsBrkt =
      Boolean(this.store.brkt?.saveBacktest && this.brktBacktestSync) &&
      now >= this.brktBacktestRetryAt &&
      BrktBacktestSync.targetDayFor(now) > this.brktBacktestSync!.lastDay;
    const needsV5 =
      Boolean(this.store.saveV5Backtest && this.v5BacktestSync) &&
      now >= this.v5BacktestRetryAt &&
      V5BacktestSync.targetDayFor(now) > this.v5BacktestSync!.lastDay;
    if (!needsBrkt && !needsV5) return;
    const symbols = [...scan.scan.symbols];
    this.backtestRunning = this.runBacktestLane(symbols)
      .catch((error) => {
        this.brktLog(`Backtest sync failed: ${messageOf(error)}`);
      })
      .finally(() => {
        this.backtestRunning = null;
      });
  }

  private async runBacktestLane(symbols: string[]): Promise<void> {
    if (this.stopped) return;
    await this.runBrktBacktestSync(symbols);
    if (this.stopped) return;
    if (!this.isBacktestSyncWindow(this.now())) return;
    await this.runV5BacktestSync(symbols);
  }

  /**
   * When V5 failed to boot (watcher === null), maintains sharedScan on boot and across UTC midnight
   * using a single in-flight scan promise so Brkt3/Bot never freeze on a stale scan.day.
   */
  private async ensureStandaloneScan(now: number): Promise<SavedScan | null> {
    if (this.watcher) return this.watcher.currentScan;
    const today = startOfDay(now);
    const needsInitial = this.sharedScan === null;
    const needsRollover =
      this.sharedScan !== null && today > this.sharedScan.scan.day && now - today >= SCAN_AT;
    if (!needsInitial && !needsRollover) return this.sharedScan;
    const minute = new Date(now).getUTCMinutes();
    if (!needsInitial && this.bot?.isEnabled() === true && (minute === 58 || minute === 59)) {
      return this.sharedScan;
    }
    if (!this.standaloneScanRunning) {
      this.standaloneScanRunning = (async () => {
        try {
          const rulesMap = await fetchRules();
          const scan = await scanMarket([...rulesMap.keys()], this.now(), this.standaloneDayCache);
          this.sharedScan = { scan, rules: Object.fromEntries(rulesMap) };
          return this.sharedScan;
        } catch (error) {
          this.brktLog(`Standalone market scan failed: ${messageOf(error)}`);
          return this.sharedScan;
        } finally {
          this.standaloneScanRunning = null;
        }
      })();
    }
    return this.standaloneScanRunning;
  }

  private plan(minBase = 0): void {
    if (this.stopped) return;
    const now = this.now();
    const target = nextCheck(Math.max(now, minBase));
    this.timer = setTimeout(
      () => {
        this.checkNow();
        this.plan(target);
      },
      Math.max(0, target - this.now()),
    );
  }

  private report(request: number, state: ScanProgress['state'], done = 0, total = 0): void {
    this.progress.write({ request, state, done, total });
  }

  private markDisconnected(): void {
    if (this.offlineSince !== null) return;
    this.offlineSince = Date.now();
    this.serverLog('Connection failed, retrying...');
  }

  private markConnected(): void {
    if (this.offlineSince === null) return;
    const duration = formatOutage(Date.now() - this.offlineSince);
    this.offlineSince = null;
    this.serverLog(`Connection restored (offline for ${duration})`);
  }

  private async runV5Lane(): Promise<void> {
    if (!this.inputs || !this.watcher) return;
    let failed = false;
    const { rescanAt } = this.inputs;
    const hasScan = this.watcher.currentScan !== null;
    const isTopOfHour = hasScan && this.brktWatcher !== null && new Date(this.now()).getUTCMinutes() === 0;
    // On :00 ticks, yield briefly while Brkt3 + Bot finish so V5 never competes for CPU or network.
    if (isTopOfHour && this.brktRunning) {
      await this.waitBrktYield(V5_TOP_OF_HOUR_YIELD_MS);
      if (this.stopped) return;
    }

    await this.readClock(false, isTopOfHour);
    const tickNow = this.now();
    const tickMinute = new Date(tickNow).getUTCMinutes();
    // Defer manual rescans during :58-:59 when Bot is enabled so a 300-coin scan cannot spill into :00.
    const deferRescan =
      hasScan &&
      this.brktWatcher !== null &&
      this.bot?.isEnabled() === true &&
      (tickMinute === 58 || tickMinute === 59);
    const rescan = rescanAt > this.scannedFor && !deferRescan;

    let updatedScan = false;
    try {
      const changes = await this.watcher.check(this.inputs, this.now(), rescan, (done, total) => {
        if (rescan) this.report(rescanAt, 'SCANNING', done, total);
      });
      if (rescan) {
        this.scannedFor = rescanAt;
        if (changes.scan) this.unanswered = rescanAt;
        else this.report(rescanAt, 'FAILED');
      }
      if (changes.scan) {
        this.sharedScan = this.watcher.currentScan;
        updatedScan = true;
      }
      for (const problem of changes.problems) this.v5Log(`Problem: ${problem}`);
      for (const alert of changes.alerts) this.v5Log(describe(alert));
      this.unsaved = joinChanges(this.unsaved, changes);
    } catch (error) {
      failed = true;
      if (rescan) this.report(rescanAt, 'FAILED');
      this.v5Log(`The check failed: ${messageOf(error)}`);
      this.markDisconnected();
    }
    // Notify Brkt3 immediately when an initial, daily, or manual scan updates sharedScan.
    if (updatedScan && this.brktWatcher && this.brktInputs) {
      this.checkBrktNow();
    }
    if (!(await this.saveAndSend())) failed = true;
    if (!failed) this.markConnected();
    this.maybeStartBacktestSync();
  }

  /** Steps the 2 shadow V5 backtest books (2+2 and 2+1) once per completed UTC day, isolated from live checks. */
  private async runV5BacktestSync(symbols: string[]): Promise<void> {
    if (!this.store.saveV5Backtest || !this.v5BacktestSync) return;
    const now = this.now();
    if (now < this.v5BacktestRetryAt) return;
    if (V5BacktestSync.targetDayFor(now) <= this.v5BacktestSync.lastDay) return;
    const snapshot = this.v5BacktestSync.snapshot();
    try {
      const result = await this.v5BacktestSync.sync(symbols, now);
      if (!result) return;
      await this.store.saveV5Backtest(result.memory, result.delta);
      this.v5Log(`Backtest synced through ${result.delta.throughDate}`);
    } catch (error) {
      this.v5BacktestSync.restore(snapshot);
      this.v5BacktestRetryAt = now + 10 * MINUTE;
      this.v5Log(`Backtest sync failed: ${messageOf(error)}`);
    }
  }

  /** Runs Brkt in complete isolation so any Brkt error can never interrupt V5 checks, saves, or alerts. */
  private async runBrkt(): Promise<{ ok: boolean; hadProblems: boolean }> {
    const brktStore = this.store.brkt;
    if (!brktStore || !this.brktWatcher || !this.brktInputs) {
      return { ok: true, hadProblems: false };
    }
    const scan = this.watcher ? this.watcher.currentScan : await this.ensureStandaloneScan(this.now());
    if (!scan) {
      return { ok: true, hadProblems: false };
    }
    let ok = true;
    let checkOk = false;
    let hadProblems = false;
    const bot = this.bot;
    const botOpenSymbols = bot?.allOpenSymbols() ?? [];
    const botNeedsOverlay = bot !== null && (bot.isEnabled() || botOpenSymbols.length > 0);
    const botOverlay: BrktBotWatchOverlay | null = botNeedsOverlay
      ? {
          strategy: bot.effectiveStrategy(),
          evaluateEntries: bot.isActive(),
          openSymbols: botOpenSymbols,
          onSignals: async (payload) => {
            await bot.onBarSignals(payload);
          },
        }
      : null;
    try {
      const changes = await this.brktWatcher.check(scan, this.brktInputs, this.now(), botOverlay);
      checkOk = true;
      hadProblems = changes.problems.length > 0;
      for (const problem of changes.problems) this.brktLog(`Problem: ${problem}`);
      for (const alert of changes.alerts) this.brktLog(describeBrkt(alert));
      this.brktUnsaved = joinBrktChanges(this.brktUnsaved, changes);
    } catch (error) {
      ok = false;
      this.brktLog(`Check failed: ${messageOf(error)}`);
      this.markDisconnected();
    }
    try {
      const changes = this.brktUnsaved;
      if (changes) {
        await brktStore.save(changes);
        this.brktUnsaved = null;
        const mutePaper = this.bot?.shouldMutePaperAlerts() ?? false;
        const pushable = changes.alerts.filter(
          (a) => a.notify && !(mutePaper && (a.type === 'ENTRY' || a.type === 'CLOSED')),
        );
        this.brktWaiting.push(...pushable);
        if (scan.scan.day !== this.brktCleanedDay) {
          this.brktCleanedDay = scan.scan.day;
          await brktStore.deleteOld(this.now());
        }
      }
      this.brktWaiting = this.brktWaiting.filter((a) => a.keepUntil > this.now());
      if (this.brktWaiting.length > 0 && this.sendBrkt) {
        await this.sendBrkt(this.brktWaiting);
        this.brktWaiting = [];
      }
    } catch (error) {
      ok = false;
      this.brktLog(`Firebase did not answer: ${messageOf(error)}. Trying again with the next check`);
      this.markDisconnected();
    }
    if (checkOk) {
      if (bot !== null) {
        try {
          await bot.updatePaperTrades?.(this.brktWatcher.allTrades(), this.now());
        } catch (error) {
          this.brktLog(`Bot Paper trade sync failed: ${messageOf(error)}`);
        }
      }
      const prewarmNow = this.now();
      const prewarmDate = new Date(prewarmNow);
      const prewarmMinute = prewarmDate.getUTCMinutes();
      const inPrewarmWindow =
        prewarmMinute === 57 || (prewarmMinute === 58 && prewarmDate.getUTCSeconds() < 40);
      if (inPrewarmWindow) {
        try {
          await this.brktWatcher.prewarmMetrics(scan, this.brktInputs, prewarmNow, botOverlay);
        } catch (error) {
          this.brktLog(`Metric pre-warm failed: ${messageOf(error)}`);
        }
        try {
          await this.bot?.prewarmLotRules?.(prewarmNow);
        } catch (error) {
          this.brktLog(`Lot rules pre-warm failed: ${messageOf(error)}`);
        }
      }
    }
    return { ok, hadProblems };
  }

  /** Steps the 72 shadow backtest books once per completed UTC day, isolated from V5 and live Brkt. */
  private async runBrktBacktestSync(symbols: string[]): Promise<void> {
    const brktStore = this.store.brkt;
    if (!brktStore?.saveBacktest || !this.brktBacktestSync) return;
    const now = this.now();
    if (now < this.brktBacktestRetryAt) return;
    if (BrktBacktestSync.targetDayFor(now) <= this.brktBacktestSync.lastDay) return;
    const snapshot = this.brktBacktestSync.snapshot();
    try {
      const result = await this.brktBacktestSync.sync(symbols, now);
      if (!result) return;
      await brktStore.saveBacktest(result.memories, result.deltas);
      this.brktLog(`Backtest synced through ${result.deltas.cap3s.throughDate}`);
    } catch (error) {
      this.brktBacktestSync.restore(snapshot);
      this.brktBacktestRetryAt = now + 10 * MINUTE;
      this.brktLog(`Backtest sync failed: ${messageOf(error)}`);
    }
  }

  /** An alert is sent only after it is saved, so that a crash cannot send it twice with two numbers. */
  private async saveAndSend(): Promise<boolean> {
    try {
      const changes = this.unsaved;
      if (changes) {
        await this.store.save(changes);
        this.unsaved = null;
        if (this.unanswered !== null) this.report(this.unanswered, 'DONE');
        this.unanswered = null;
        this.waiting.push(...changes.alerts.filter((a) => a.notify));
        if (changes.scan) await this.store.deleteOld(this.now());
      }
      this.waiting = this.waiting.filter((a) => a.keepUntil > this.now());
      if (this.waiting.length === 0) return true;
      await this.send(this.waiting);
      this.waiting = [];
      return true;
    } catch (error) {
      this.v5Log(`Firebase did not answer: ${messageOf(error)}. Trying again with the next check`);
      this.markDisconnected();
      return false;
    }
  }

  /** Syncs shared Binance clock offset on startup, every 15m, on -1021, and after host sleep/wake jumps (> 2m). */
  async readClock(force = false, deferPeriodic = false): Promise<void> {
    while (this.clockReading) {
      const coalesced = !force || this.clockReadingForced;
      await this.clockReading;
      if (coalesced) return;
    }
    const wall = Date.now();
    const slept = this.lastTickWallMs > 0 && Math.abs(wall - this.lastTickWallMs) > SLEEP_JUMP_THRESHOLD;
    this.lastTickWallMs = wall;
    if (slept) this.clockReadAt = 0;
    if (
      !force &&
      !slept &&
      this.clockReadAt > 0 &&
      (deferPeriodic || wall - this.clockReadAt < CLOCK_SYNC_INTERVAL)
    ) {
      return;
    }
    this.clockReadingForced = force;
    const reading = (async () => {
      try {
        const before = Date.now();
        const time = await fetchTime();
        // Rounded, because Binance refuses a time with a part of a millisecond.
        this.offset = Math.round(time - (before + Date.now()) / 2);
        this.clockReadAt = Date.now();
        if (Math.abs(this.offset) > 2000) {
          this.serverLog(
            `The clock of this computer is ${Math.round(-this.offset / 1000)} seconds off. Using Binance's`,
          );
        }
      } catch (error) {
        this.serverLog(`Binance's clock could not be read: ${messageOf(error)}`);
      }
    })();
    this.clockReading = reading;
    try {
      await reading;
    } finally {
      if (this.clockReading === reading) {
        this.clockReading = null;
        this.clockReadingForced = false;
      }
    }
  }
}

const messageOf = (error: unknown): string => (error instanceof Error ? error.message : String(error));

const describe = (a: Alert): string =>
  [a.type, a.symbol, a.side, a.entry, a.text, a.notify || a.type === 'NEW_LIST' ? null : '(not sent)']
    .filter((part) => part !== null)
    .join(' ');

const describeBrkt = (a: BrktAlert): string =>
  [a.type, a.symbol, a.side, a.entry, a.text, a.notify || a.type === 'NEW_LIST' ? null : '(not sent)']
    .filter((part) => part !== null)
    .join(' ');
