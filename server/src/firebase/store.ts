import { Timestamp, type DocumentSnapshot, type Firestore } from 'firebase-admin/firestore';
import {
  DEFAULT_BRKT_BOT_SETTINGS,
  readBrktBotSettings,
  type BotMode,
  type BrktBotSettings,
} from '../bot/settings.ts';
import {
  BOT_KEEP_TRADES_MS,
  type BotLeaseResult,
  type BotMemoryState,
  type BotPersistenceChanges,
  type BotSavedState,
  type BotStore,
} from '../bot/store.ts';
import type { BotActionKind, BotActionRequest, BotClosedTrade } from '../bot/types.ts';
import type {
  BrktBacktestAllDeltas,
  BrktBacktestAllMemories,
  BrktBacktestDeltaDocument,
  BrktBacktestMemory,
} from '../brkt/backtest-sync.ts';
import {
  BRKT_CAP_MODES,
  DEFAULT_BRKT_SETTINGS,
  brktBacktestDocPaths,
  migrateLegacyBrktSettings,
  readBrktSettings,
  writeBrktSettings,
  type BrktCapMode,
  type BrktSettings,
} from '../brkt/settings.ts';
import type { BrktTradeRecord } from '../brkt/trades.ts';
import {
  BRKT_KEEP_TRADES,
  type BrktChanges,
  type BrktInputs,
  type BrktMemory,
  type BrktSaved,
} from '../brkt/watcher.ts';
import type { V5BacktestDeltaDocument, V5BacktestMemory } from '../results/backtest-sync.ts';
import type { TradeRecord } from '../results/trades.ts';
import { DEFAULT_SETTINGS, readSettings, type Settings } from '../settings.ts';
import { tagLog, type LogTag } from '../run/log.ts';
import type { ScanProgress } from '../run/scan-progress.ts';
import type { BrktStore, LiveInputs, Log, Store } from '../run/server.ts';
import { KEEP_TRADES, type Changes, type Saved, type SavedScan } from '../run/watcher.ts';

const DAY = 86_400_000;
/** Firestore tries for minutes when it is offline, which would hold up the next checks. */
const PATIENCE = 30_000;
const LISTEN_AGAIN = 30_000;
const DEFAULT_STALL_THRESHOLD = 2;
const DEFAULT_RECONNECT_COOLDOWN_MS = 60_000;
export const BACKTEST_DOC_WARN_BYTES = 700_000;
const PRIMARY_BACKTEST_CAP: BrktCapMode = 'cap3s';
const SECONDARY_BACKTEST_CAPS: readonly BrktCapMode[] = ['cap5', 'cap3', 'cap0'];

export interface FirestoreStoreOptions {
  /** Called after consecutive 30s timeouts to tear down a wedged gRPC socket and return a fresh client. */
  reconnect?: () => Promise<Firestore>;
  timeoutMs?: number;
  stallThreshold?: number;
  reconnectCooldownMs?: number;
}

/** Saves everything in Firestore. docs/PLAN.md lists the documents. */
export class FirestoreStore implements Store {
  private db: Firestore;
  private readonly v5Log: Log;
  private readonly brktLog: Log;
  private readonly serverLog: Log;
  private readonly reconnectFn?: () => Promise<Firestore>;
  private readonly timeoutMs: number;
  private readonly stallThreshold: number;
  private readonly reconnectCooldownMs: number;
  private readonly stops: (() => void)[] = [];
  private readonly registrations: ((generation: number) => void)[] = [];
  private generation = 0;
  private consecutiveTimeouts = 0;
  private lastReconnectAt = 0;
  private reconnecting: Promise<void> | null = null;
  private stopped = false;

  constructor(db: Firestore, log: Log, options: FirestoreStoreOptions = {}) {
    this.db = db;
    this.v5Log = tagLog(log, 'V5');
    this.brktLog = tagLog(log, 'Brkt3');
    this.serverLog = tagLog(log, 'Server');
    this.reconnectFn = options.reconnect;
    this.timeoutMs = options.timeoutMs ?? PATIENCE;
    this.stallThreshold = options.stallThreshold ?? DEFAULT_STALL_THRESHOLD;
    this.reconnectCooldownMs = options.reconnectCooldownMs ?? DEFAULT_RECONNECT_COOLDOWN_MS;
  }

  /** Returns the active Firestore instance (updates automatically after a stall reconnect). */
  currentDb(): Firestore {
    return this.db;
  }

  async load(now: number): Promise<Saved> {
    const trades = this.db.collection('trades');
    const [[server, scan, orders], open, closed] = await this.timed(
      Promise.all([
        this.db.getAll(...['server', 'scan', 'orders'].map((id) => this.db.doc(`memory/${id}`))),
        trades.where('closedAt', '==', null).get(),
        trades.where('closedAt', '>', now - KEEP_TRADES).get(),
      ]),
    );
    return {
      memory: read(server) ?? null,
      scan: read(scan) ?? null,
      orders: read(orders) ?? [],
      trades: [...open.docs, ...closed.docs].map((d) => d.data() as TradeRecord),
    };
  }

  async loadScan(): Promise<SavedScan | null> {
    const scan = await this.timed(this.db.doc('memory/scan').get());
    return (read(scan) as SavedScan | null) ?? null;
  }

  async save(changes: Changes): Promise<void> {
    const batch = this.db.batch();
    const set = (path: string, data: object) => batch.set(this.db.doc(path), data);
    const remember = (name: string, data: unknown) => set(`memory/${name}`, { json: JSON.stringify(data) });

    set('live/coins', changes.live);
    for (const [number, chart] of changes.charts) set(`charts/${number}`, chart);
    for (const alert of changes.alerts) set(`alerts/${alert.id}`, alert);
    for (const trade of changes.trades) set(`trades/${trade.id}`, trade);
    for (const history of changes.history.values()) set(`history/${history.symbol}`, history);
    if (changes.results) set('results/summary', changes.results);
    if (changes.scan) {
      const { scan, rules, document } = changes.scan;
      set('scan/latest', document);
      remember('scan', { scan, rules });
    }
    if (changes.orders) remember('orders', changes.orders);
    remember('server', changes.memory);
    await this.timed(batch.commit());
  }

  async saveProgress(progress: ScanProgress): Promise<void> {
    await this.timed(this.db.doc('scan/progress').set({ ...progress }));
  }

  async deleteOld(now: number): Promise<void> {
    const before = now - 30 * DAY;
    const old = (collection: string, field: string) =>
      this.timed(this.db.collection(collection).where(field, '<', before).limit(200).get());
    const [alerts, histories] = await Promise.all([old('alerts', 'time'), old('history', 'updatedAt')]);
    const batch = this.db.batch();
    for (const { ref } of [...alerts.docs, ...histories.docs]) batch.delete(ref);
    await this.timed(batch.commit());
  }

  async loadV5Backtest(): Promise<V5BacktestMemory | null> {
    const doc = await this.timed(this.db.doc('memory/v5Backtest').get());
    return (read(doc) as V5BacktestMemory | null) ?? null;
  }

  async saveV5Backtest(memory: V5BacktestMemory, delta: V5BacktestDeltaDocument): Promise<void> {
    const batch = this.db.batch();
    batch.set(this.db.doc('memory/v5Backtest'), { json: JSON.stringify(memory) });
    batch.set(this.db.doc('results/backtestDelta'), delta);
    await this.timed(batch.commit());
  }

  watch(changed: (inputs: LiveInputs) => void): void {
    let settings: Settings | null = null;
    let watchlist: string[] | null = null;
    let rescanAt: number | null = null;
    const report = () => {
      if (settings && watchlist && rescanAt !== null) changed({ settings, watchlist, rescanAt });
    };
    this.listen('config/settings', 'V5', (document) => {
      try {
        settings = readSettings(document.data());
      } catch (error) {
        this.v5Log(`${error instanceof Error ? error.message : error}. The last good settings stay in use`);
        settings ??= DEFAULT_SETTINGS;
      }
      report();
    });
    this.listen('config/watchlist', 'V5', (document) => {
      const symbols: unknown = document.data()?.symbols;
      watchlist = Array.isArray(symbols) ? symbols.filter((s) => typeof s === 'string') : [];
      report();
    });
    this.listen('requests/rescan', 'Server', (document) => {
      rescanAt = document.data()?.at?.toMillis() ?? 0;
      report();
    });
  }

  /** Calls [asked] when the test button in the app is pressed. */
  watchTests(asked: () => void): void {
    this.watchTestRequest('requests/test', 'V5', asked);
  }

  /** Isolated Firestore persistence for Brkt. Never reads or writes any V5 document. */
  readonly brkt: BrktStore = {
    load: async (now: number): Promise<BrktSaved> => {
      const trades = this.db.collection('brktTrades');
      const [settingsDoc, memory, open, closed] = await this.timed(
        Promise.all([
          this.db.doc('config/brktSettings').get(),
          this.db.doc('memory/brkt').get(),
          trades.where('closedAt', '==', null).get(),
          trades.where('closedAt', '>', now - BRKT_KEEP_TRADES).get(),
        ]),
      );
      let settings: BrktSettings | null = null;
      if (settingsDoc.exists) {
        try {
          settings = readBrktSettings(settingsDoc.data());
        } catch (error) {
          this.brktLog(
            `${error instanceof Error ? error.message : error}. Using default Brkt settings on load`,
          );
        }
      }
      return {
        memory: read(memory) ?? null,
        trades: [...open.docs, ...closed.docs].map((d) => d.data() as BrktTradeRecord),
        settings,
      };
    },

    save: async (changes: BrktChanges): Promise<void> => {
      const batch = this.db.batch();
      const set = (path: string, data: object) => batch.set(this.db.doc(path), data);
      set('live/brkt', changes.live);
      for (const [number, chart] of changes.charts) set(`brktCharts/${number}`, chart);
      for (const alert of changes.alerts) set(`brktAlerts/${alert.id}`, alert);
      for (const trade of changes.trades) set(`brktTrades/${trade.id}`, trade);
      for (const history of changes.history.values()) set(`brktHistory/${history.symbol}`, history);
      if (changes.results) set('brktResults/summary', changes.results);
      set('memory/brkt', { json: JSON.stringify(changes.memory) });
      await this.timed(batch.commit());
    },

    deleteOld: async (now: number): Promise<void> => {
      const before = now - 30 * DAY;
      const old = (collection: string, field: string) =>
        this.timed(this.db.collection(collection).where(field, '<', before).limit(200).get());
      const [alerts, histories] = await Promise.all([
        old('brktAlerts', 'time'),
        old('brktHistory', 'updatedAt'),
      ]);
      const batch = this.db.batch();
      for (const { ref } of [...alerts.docs, ...histories.docs]) batch.delete(ref);
      await this.timed(batch.commit());
    },

    watch: (changed: (inputs: BrktInputs) => void): void => {
      let settings: BrktSettings | null = null;
      let watchlist: string[] | null = null;
      const report = () => {
        if (settings && watchlist) changed({ settings, watchlist });
      };
      this.listen('config/brktSettings', 'Brkt3', (document) => {
        try {
          settings = readBrktSettings(document.data());
        } catch (error) {
          this.brktLog(
            `${error instanceof Error ? error.message : error}. The last good Brkt settings stay in use`,
          );
          settings ??= DEFAULT_BRKT_SETTINGS;
        }
        report();
      });
      this.listen('config/brktWatchlist', 'Brkt3', (document) => {
        const symbols: unknown = document.data()?.symbols;
        watchlist = Array.isArray(symbols) ? symbols.filter((s) => typeof s === 'string') : [];
        report();
      });
    },

    watchTests: (asked: () => void): void => {
      this.watchTestRequest('requests/testBrkt', 'Brkt3', asked);
    },

    loadBacktest: async (): Promise<Partial<BrktBacktestAllMemories> | null> => {
      const refs = BRKT_CAP_MODES.map((mode) => this.db.doc(brktBacktestDocPaths(mode).memoryDoc));
      const docs = await this.timed(this.db.getAll(...refs));
      const out: Partial<BrktBacktestAllMemories> = {};
      let found = false;
      BRKT_CAP_MODES.forEach((mode, idx) => {
        const parsed = read(docs[idx]) as BrktBacktestMemory | null;
        if (parsed) {
          out[mode] = parsed;
          found = true;
        }
      });
      return found ? out : null;
    },

    saveBacktest: async (
      memory: BrktBacktestMemory | BrktBacktestAllMemories,
      delta: BrktBacktestDeltaDocument | BrktBacktestAllDeltas,
    ): Promise<void> => {
      const warnIfLarge = (path: string, bytes: number) => {
        if (bytes > BACKTEST_DOC_WARN_BYTES) {
          this.brktLog(
            `Backtest document ${path} reached ${Math.round(bytes / 1024)} KB (approaching 1 MiB limit)`,
          );
        }
      };

      if ('cap5' in memory && 'cap5' in delta) {
        const commitCap = async (mode: BrktCapMode): Promise<void> => {
          const { memoryDoc, deltaDoc } = brktBacktestDocPaths(mode);
          const memoryJson = JSON.stringify(memory[mode]);
          warnIfLarge(memoryDoc, Buffer.byteLength(memoryJson, 'utf8'));
          warnIfLarge(deltaDoc, Buffer.byteLength(JSON.stringify(delta[mode]), 'utf8'));
          const batch = this.db.batch();
          batch.set(this.db.doc(memoryDoc), { json: memoryJson });
          batch.set(this.db.doc(deltaDoc), delta[mode]);
          await this.timed(batch.commit());
        };

        try {
          await commitCap(PRIMARY_BACKTEST_CAP);
        } catch (error) {
          this.brktLog(
            `Backtest save failed for ${PRIMARY_BACKTEST_CAP}: ${error instanceof Error ? error.message : String(error)}`,
          );
          throw error;
        }

        const results = await Promise.allSettled(SECONDARY_BACKTEST_CAPS.map((mode) => commitCap(mode)));
        results.forEach((result, idx) => {
          if (result.status === 'rejected') {
            const mode = SECONDARY_BACKTEST_CAPS[idx];
            const reason = result.reason;
            this.brktLog(
              `Backtest save failed for ${mode}: ${reason instanceof Error ? reason.message : String(reason)}`,
            );
          }
        });
        return;
      }

      const memoryJson = JSON.stringify(memory);
      warnIfLarge('memory/brktBacktest', Buffer.byteLength(memoryJson, 'utf8'));
      warnIfLarge('brktResults/backtestDelta', Buffer.byteLength(JSON.stringify(delta), 'utf8'));
      const batch = this.db.batch();
      batch.set(this.db.doc('memory/brktBacktest'), { json: memoryJson });
      batch.set(this.db.doc('brktResults/backtestDelta'), delta);
      await this.timed(batch.commit());
    },

    migrateBrkt2Settings: async (memory: BrktMemory | null): Promise<BrktMemory> => {
      if (memory?.brkt2SettingsMigrated) return memory;
      const doc = await this.timed(this.db.doc('config/brktSettings').get());
      const batch = this.db.batch();
      if (doc.exists) {
        try {
          const current = readBrktSettings(doc.data());
          const upgraded = migrateLegacyBrktSettings(current);
          if (upgraded) {
            batch.set(this.db.doc('config/brktSettings'), writeBrktSettings(upgraded));
            this.brktLog('Upgraded legacy Brkt settings defaults to Brkt3 (3L+3S, tierMult 0.5/0.75/1.25)');
          }
        } catch {
          // Leave invalid user settings untouched; watch() logs the validation error.
        }
      }
      const nextMemory: BrktMemory = memory
        ? { ...memory, brkt2SettingsMigrated: true }
        : { alertNumber: 0, lastScanDay: 0, coins: {}, unsent: [], brkt2SettingsMigrated: true };
      batch.set(this.db.doc('memory/brkt'), { json: JSON.stringify(nextMemory) });
      await this.timed(batch.commit());
      return nextMemory;
    },
  };

  /** Isolated Firestore persistence for Brkt3 Binance Bot (never touches V5 or Paper Brkt docs). */
  readonly bot: BotStore = {
    load: async (now: number): Promise<BotSavedState> => {
      const cutoff = now - BOT_KEEP_TRADES_MS;
      const [settingsDoc, memoryDoc, demoSnap, liveSnap] = await Promise.all([
        this.timed(this.db.doc('config/brktBotSettings').get()),
        this.timed(this.db.doc('memory/brktBot').get()),
        this.timed(this.db.collection('brktBotDemoTrades').where('time', '>', cutoff).get()),
        this.timed(this.db.collection('brktBotLiveTrades').where('time', '>', cutoff).get()),
      ]);
      let settings: BrktBotSettings | null = null;
      if (settingsDoc.exists) {
        try {
          settings = readBrktBotSettings(settingsDoc.data());
        } catch (error) {
          this.brktLog(
            `${error instanceof Error ? error.message : error}. Using default Bot settings on load`,
          );
        }
      }
      return {
        settings,
        memory: (read(memoryDoc) as BotMemoryState | null) ?? null,
        demoTrades: demoSnap.docs.map((d) => d.data() as BotClosedTrade),
        liveTrades: liveSnap.docs.map((d) => d.data() as BotClosedTrade),
      };
    },

    watchSettings: (changed: (settings: BrktBotSettings) => void): void => {
      let current: BrktBotSettings | null = null;
      this.listen('config/brktBotSettings', 'Brkt3', (document) => {
        try {
          current = readBrktBotSettings(document.data());
        } catch (error) {
          this.brktLog(
            `${error instanceof Error ? error.message : error}. The last good Bot settings stay in use`,
          );
          current ??= DEFAULT_BRKT_BOT_SETTINGS;
        }
        changed(current);
      });
    },

    watchActions: (onAction: (action: BotActionRequest) => void): void => {
      const subscribe = (gen: number) => {
        if (this.stopped || gen !== this.generation) return;
        const query = this.db.collection('brktBotActions').orderBy('at', 'desc').limit(50);
        this.stops.push(
          query.onSnapshot(
            (snapshot) => {
              if (this.stopped || gen !== this.generation) return;
              const parsed: BotActionRequest[] = [];
              for (const doc of snapshot.docs) {
                const action = parseBotAction(doc);
                if (action) parsed.push(action);
              }
              parsed.sort((a, b) => a.at - b.at);
              for (const action of parsed) onAction(action);
            },
            (error) => {
              if (this.stopped || gen !== this.generation) return;
              this.brktLog(`Changes of brktBotActions could not be read: ${error.message}`);
              setTimeout(() => subscribe(gen), LISTEN_AGAIN).unref();
            },
          ),
        );
      };
      this.registrations.push(subscribe);
      subscribe(this.generation);
    },

    save: async (changes: BotPersistenceChanges): Promise<void> => {
      if (changes.clearDemoTrades) {
        const oldDemo = await this.timed(this.db.collection('brktBotDemoTrades').get());
        for (let i = 0; i < oldDemo.docs.length; i += 400) {
          const delBatch = this.db.batch();
          for (const doc of oldDemo.docs.slice(i, i + 400)) delBatch.delete(doc.ref);
          await this.timed(delBatch.commit());
        }
      }
      const batch = this.db.batch();
      const set = (path: string, data: object) => batch.set(this.db.doc(path), data);
      set('brktBot/status', changes.status);
      if (changes.demoResults) set('brktBot/demoResults', changes.demoResults);
      if (changes.liveResults) set('brktBot/liveResults', changes.liveResults);
      for (const trade of changes.demoTrades) set(`brktBotDemoTrades/${trade.tradeId}`, trade);
      for (const trade of changes.liveTrades) set(`brktBotLiveTrades/${trade.tradeId}`, trade);
      for (const alert of changes.alerts) set(`brktBotAlerts/${alert.id}`, alert);
      set('memory/brktBot', { json: JSON.stringify(changes.memory) });
      await this.timed(batch.commit());
    },

    deleteOld: async (now: number): Promise<void> => {
      const [oldAlerts, oldActions] = await Promise.all([
        this.timed(
          this.db
            .collection('brktBotAlerts')
            .where('time', '<', now - 30 * DAY)
            .limit(200)
            .get(),
        ),
        this.timed(
          this.db
            .collection('brktBotActions')
            .where('at', '<', Timestamp.fromMillis(now - DAY))
            .limit(200)
            .get(),
        ),
      ]);
      const docs = [...oldAlerts.docs, ...oldActions.docs];
      if (docs.length === 0) return;
      const batch = this.db.batch();
      for (const { ref } of docs) batch.delete(ref);
      await this.timed(batch.commit());
    },

    acquireOrRenewLease: async (ownerId: string, now: number, ttlMs: number): Promise<BotLeaseResult> => {
      const ref = this.db.doc('memory/brktBotLease');
      return this.timed(
        this.db.runTransaction(async (tx) => {
          const snap = await tx.get(ref);
          const data = snap.data();
          const currentOwner = typeof data?.ownerId === 'string' ? data.ownerId : null;
          const currentUntil = typeof data?.leaseUntil === 'number' ? data.leaseUntil : 0;
          if (!snap.exists || currentOwner === ownerId || currentUntil <= now) {
            const leaseUntil = now + ttlMs;
            tx.set(ref, { ownerId, leaseUntil, updatedAt: now });
            return { acquired: true, leaseUntil, holder: ownerId };
          }
          return { acquired: false, leaseUntil: currentUntil, holder: currentOwner };
        }),
      );
    },

    releaseLease: async (ownerId: string): Promise<void> => {
      const ref = this.db.doc('memory/brktBotLease');
      await this.timed(
        this.db.runTransaction(async (tx) => {
          const snap = await tx.get(ref);
          if (snap.exists && snap.data()?.ownerId === ownerId) {
            tx.delete(ref);
          }
        }),
      );
    },
  };

  stop(): void {
    this.stopped = true;
    this.generation++;
    for (const stop of this.stops) stop();
    this.stops.length = 0;
  }

  private async timed<T>(work: Promise<T>): Promise<T> {
    try {
      const result = await inTime(work, this.timeoutMs);
      this.consecutiveTimeouts = 0;
      return result;
    } catch (error) {
      if (error instanceof FirestoreTimeoutError) {
        this.consecutiveTimeouts++;
        if (
          this.reconnectFn &&
          !this.stopped &&
          !this.reconnecting &&
          this.consecutiveTimeouts >= this.stallThreshold &&
          Date.now() - this.lastReconnectAt >= this.reconnectCooldownMs
        ) {
          void this.recoverStalledConnection();
        }
      }
      throw error;
    }
  }

  private async recoverStalledConnection(): Promise<void> {
    if (!this.reconnectFn || this.stopped || this.reconnecting) return;
    this.lastReconnectAt = Date.now();
    this.reconnecting = (async () => {
      this.serverLog('Firestore connection stalled; reconnecting...');
      try {
        this.generation++;
        for (const stop of this.stops) stop();
        this.stops.length = 0;
        const nextDb = await this.reconnectFn!();
        if (this.stopped) return;
        this.db = nextDb;
        this.consecutiveTimeouts = 0;
        const gen = this.generation;
        for (const register of this.registrations) register(gen);
        this.serverLog('Firestore client reconnected');
      } catch (error) {
        this.serverLog(
          `Firestore reconnect failed: ${error instanceof Error ? error.message : String(error)}`,
        );
        if (!this.stopped) {
          const gen = this.generation;
          for (const register of this.registrations) register(gen);
        }
      }
    })();
    try {
      await this.reconnecting;
    } finally {
      this.reconnecting = null;
    }
  }

  private watchTestRequest(path: string, tag: LogTag, asked: () => void): void {
    let seenAt: number | null = null;
    this.listen(path, tag, (document) => {
      const at = testRequestTime(document);
      // The first snapshot is what was already there before the server started.
      if (seenAt === null) {
        seenAt = at;
        return;
      }
      if (at > seenAt) {
        seenAt = at;
        asked();
      }
    });
  }

  private listen(path: string, tag: LogTag, changed: (document: DocumentSnapshot) => void): void {
    const log = tag === 'Brkt3' ? this.brktLog : tag === 'V5' ? this.v5Log : this.serverLog;
    const attach = (gen: number) => {
      if (this.stopped || gen !== this.generation) return;
      this.stops.push(
        this.db.doc(path).onSnapshot(
          (document) => {
            if (this.stopped || gen !== this.generation) return;
            changed(document);
          },
          (error) => {
            if (this.stopped || gen !== this.generation) return;
            // Firestore connects again by itself after a short break. This is for the rest.
            log(`Changes of ${path} could not be read: ${error.message}`);
            setTimeout(() => attach(gen), LISTEN_AGAIN).unref();
          },
        ),
      );
    };
    this.registrations.push(attach);
    attach(this.generation);
  }
}

/** The memory is one text, because only the server reads it and Firestore would index every part. */
const read = (document: DocumentSnapshot) => {
  const json: unknown = document.data()?.json;
  return typeof json === 'string' ? JSON.parse(json) : null;
};

const testRequestTime = (document: DocumentSnapshot): number => {
  const at: unknown = document.data()?.at;
  if (typeof at === 'object' && at !== null && 'toMillis' in at && typeof at.toMillis === 'function') {
    return (at as { toMillis: () => number }).toMillis();
  }
  if (typeof at === 'number' && Number.isFinite(at)) return at;
  return document.updateTime?.toMillis() ?? 0;
};

const VALID_BOT_ACTIONS = new Set<BotActionKind>(['CLOSE_POSITION', 'RESET_DEMO', 'UNLOCK']);

function parseBotAction(document: DocumentSnapshot): BotActionRequest | null {
  const d = document.data();
  if (!d) return null;
  const rawAt = d.at;
  let at = 0;
  if (
    typeof rawAt === 'object' &&
    rawAt !== null &&
    'toMillis' in rawAt &&
    typeof rawAt.toMillis === 'function'
  ) {
    at = (rawAt as { toMillis: () => number }).toMillis();
  } else if (typeof rawAt === 'number' && Number.isFinite(rawAt)) {
    at = rawAt;
  } else {
    return null;
  }
  if (
    typeof d.requestId !== 'string' ||
    !VALID_BOT_ACTIONS.has(d.action as BotActionKind) ||
    (d.mode !== 'DEMO' && d.mode !== 'LIVE') ||
    typeof d.statusObservedAt !== 'number' ||
    !Number.isFinite(d.statusObservedAt)
  ) {
    return null;
  }
  return {
    requestId: d.requestId,
    action: d.action as BotActionKind,
    mode: d.mode as BotMode,
    ...(typeof d.symbol === 'string' ? { symbol: d.symbol } : {}),
    ...(typeof d.tradeId === 'string' ? { tradeId: d.tradeId } : {}),
    ...(typeof d.expectedLockAt === 'number' ? { expectedLockAt: d.expectedLockAt } : {}),
    ...(typeof d.expectedDemoEpoch === 'number' ? { expectedDemoEpoch: d.expectedDemoEpoch } : {}),
    statusObservedAt: d.statusObservedAt,
    at,
  };
}

class FirestoreTimeoutError extends Error {
  constructor(ms: number) {
    super(`no answer in ${Math.round(ms / 1000)} seconds`);
    this.name = 'FirestoreTimeoutError';
  }
}

async function inTime<T>(work: Promise<T>, timeoutMs = PATIENCE): Promise<T> {
  let timer: NodeJS.Timeout;
  const late = new Promise<never>((_, reject) => {
    timer = setTimeout(() => reject(new FirestoreTimeoutError(timeoutMs)), timeoutMs);
  });
  return Promise.race([work, late]).finally(() => clearTimeout(timer));
}
