import { randomUUID } from 'node:crypto';
import type { BrktSettings } from '../brkt/settings.ts';
import { brktCapModeOf, DEFAULT_BRKT_SETTINGS } from '../brkt/settings.ts';
import {
  BRKT_STRATEGY_VERSION,
  brktNetR,
  brktTradeMatchesPreset,
  type BrktTradeRecord,
} from '../brkt/trades.ts';
import { startOfDay } from '../scan/pick-coins.ts';
import {
  VirtualDemoEngine,
  type BotMarketBarUpdate,
  type BotSignalCandidate,
  type FundingFetcher,
} from './demo-engine.ts';
import {
  evaluateBlowupLock,
  evaluateBotHealthLock,
  resolveBotHealthBaseline,
  type HealthTradeSample,
} from './health.ts';
import { LotRulesCache } from './lot-rules.ts';
import {
  DEFAULT_BRKT_BOT_SETTINGS,
  resolveEffectiveBotStrategy,
  type BotEnvConfig,
  type BotLeverage,
  type BotMode,
  type BrktBotSettings,
} from './settings.ts';
import {
  assessLeverageCompatibility,
  checkFreshnessAndDrift,
  computeEffectiveRisk,
  computeFokLimitPrice,
  sizeBotOrder,
  type DualLotRules,
} from './sizing.ts';
import {
  BOT_ACTION_TTL_MS,
  BOT_KEEP_TRADES_MS,
  BOT_LEASE_MIN_REMAINING_MS,
  BOT_LEASE_TTL_MS,
  type BotMemoryState,
  type BotModeLockState,
  type BotPersistenceChanges,
  type BotStore,
  type LiveLedgerState,
  type SendBotAlerts,
} from './store.ts';
import { summarizeBotResults, type BotSkipRecord } from './summary.ts';
import type {
  BotAccountSummary,
  BotActionRequest,
  BotAlertDocument,
  BotAlertType,
  BotClosedTrade,
  BotEvent,
  BotHealthStatus,
  BotOpenPosition,
  BotStatusDocument,
} from './types.ts';

const MAX_TRACKED_IDS = 200;
const MAX_RECENT_EVENTS = 50;
const MAX_NOTIFIED_INCIDENTS = 100;
const RUNAWAY_WINDOW_MS = 10 * 60_000;
const RUNAWAY_MAX_ATTEMPTS = 6;
const MAX_CONSECUTIVE_EXEC_ERRORS = 3;
const RECONCILE_INTERVAL_MS = 30_000;
const ALERT_KEEP_MS = 24 * 3_600_000;
const LIVE_BALANCE_STALE_MS = 30_000;
const LIVE_LEASE_RENEW_THRESHOLD_MS = 45_000;
const ACTIVE_IDLE_HEARTBEAT_MS = 3 * 60_000;
const OFF_IDLE_HEARTBEAT_MS = 10 * 60_000;
const STARTUP_RECOVERY_GRACE_MS = 120_000;
const AUTH_RETRY_BACKOFF_MS = 3 * 60_000;

const round2 = (value: number): number => Math.round(value * 100) / 100;
const round4 = (value: number): number => Math.round(value * 10_000) / 10_000;

export interface LiveEntryResult {
  ok: true;
  position: BotOpenPosition;
  tpWarning?: string;
}

export interface LiveEntryFailure {
  ok: false;
  kind: 'MARGIN' | 'LOCK' | 'ERROR' | 'SKIP' | 'IMMEDIATE_SL';
  reason: string;
  closedTrade?: BotClosedTrade;
  /** True when the entry filled and SL+emergency close both failed, leaving an unprotected position to keep retrying. */
  unprotectedPosition?: BotOpenPosition;
}

export interface LiveReconcileOutput {
  walletUsdt: number;
  freeMarginUsdt: number;
  lockedMarginUsdt: number;
  unrealizedPnlUsdt: number;
  openPositions: BotOpenPosition[];
  closedTrades: BotClosedTrade[];
  errors: { key: string; symbol: string | null; title: string; detail: string }[];
  lockReason: string | null;
  degradedOutage: boolean;
  /** True when startupRecover had a partial Step 1-3 symbol failure while balance/positionRisk succeeded. */
  recoveryIncomplete?: boolean;
  /** Internal-only signal that Binance rejected auth/mode (HARD_LOCK_CODES) to throttle retries safely. */
  authHardLock?: boolean;
}

/** Exchange execution plugin implemented by PR 3's BinanceTrader (absent in Demo-only setups). */
export interface LiveBotExecutor {
  hasInFlightOrder(): boolean;
  hasPendingEntries?(): boolean;
  fetchBalance?(): Promise<{ walletUsdt: number; freeMarginUsdt: number }>;
  getSymbolMaxLeverage?(symbol: string, now?: number): Promise<number>;
  startupRecover(
    savedOpen: readonly BotOpenPosition[],
    now: number,
    knownClosedTradeIds?: ReadonlySet<string>,
  ): Promise<LiveReconcileOutput>;
  openPosition(input: {
    candidate: BotSignalCandidate;
    qty: number;
    stepDecimals: number;
    leverage: BrktBotSettings['leverage'];
    tpOrderType: BrktBotSettings['tpOrderType'];
    plannedRiskUsdt: number;
    lotRules: DualLotRules;
    limitPrice: number;
    now: number;
  }): Promise<LiveEntryResult | LiveEntryFailure>;
  closePositionManual(position: BotOpenPosition, now: number): Promise<BotClosedTrade | null>;
  reconcile(
    openPositions: readonly BotOpenPosition[],
    locked: boolean,
    now: number,
    knownClosedTradeIds?: ReadonlySet<string>,
  ): Promise<LiveReconcileOutput>;
}

export interface BrktBotOptions {
  store: BotStore;
  env: BotEnvConfig;
  sendAlerts?: SendBotAlerts;
  log?: (text: string) => void;
  now?: () => number;
  lotRules?: LotRulesCache;
  fetchFunding?: FundingFetcher;
  liveExecutor?: LiveBotExecutor | null;
  reconcileIntervalMs?: number;
  ownerId?: string;
}

function emptyLockState(): BotModeLockState {
  return {
    locked: false,
    reason: null,
    at: null,
    healthDismissedBotTrades: 0,
    healthDismissedPaperTrades: 0,
    blowupDismissedAt: 0,
    consecutiveExecErrors: 0,
    recentAttempts: [],
  };
}

function emptyLiveLedger(): LiveLedgerState {
  return {
    walletUsdt: 0,
    freeMarginUsdt: 0,
    lockedMarginUsdt: 0,
    unrealizedPnlUsdt: 0,
    startingUsdt: 0,
    open: {},
    lastBalanceSyncAt: 0,
  };
}

function pushBounded<T>(list: T[], item: T, max: number): T[] {
  const next = [...list, item];
  return next.length > max ? next.slice(next.length - max) : next;
}

function pushBoundedSkips(list: BotSkipRecord[], item: BotSkipRecord, maxPerMode: number): BotSkipRecord[] {
  const other = list.filter((s) => s.mode !== item.mode);
  const same = pushBounded(
    list.filter((s) => s.mode === item.mode),
    item,
    maxPerMode,
  );
  return [...other, ...same].sort((a, b) => a.time - b.time);
}

function paperTradeKey(symbol: string, side: string, barOpenTime: number): string {
  return `${symbol}|${side}|${barOpenTime}`;
}

function botTradeMatchesPreset(
  trade: BotClosedTrade,
  strategy: Pick<BrktSettings, 'atrMult' | 'rr'>,
): boolean {
  if (trade.atrMult !== undefined && Math.abs(trade.atrMult - strategy.atrMult) >= 1e-6) {
    return false;
  }
  if (trade.rr !== undefined) {
    return Math.abs(trade.rr - strategy.rr) < 1e-6;
  }
  return trade.slPct > 0 && Math.abs(trade.tpPct / trade.slPct - strategy.rr) < 0.05;
}

/**
 * Isolated Brkt3 automated execution controller with its own async mutex (botQueue),
 * VirtualDemoEngine, pluggable LiveBotExecutor, 3-layer lock system, and queued TTL actions.
 */
export class BrktBot {
  private readonly store: BotStore;
  private readonly env: BotEnvConfig;
  private readonly sendAlerts: SendBotAlerts | null;
  private readonly log: (text: string) => void;
  private readonly nowFn: () => number;
  private readonly lotRules: LotRulesCache;
  private readonly fetchFunding?: FundingFetcher;
  private readonly liveExecutor: LiveBotExecutor | null;
  private readonly reconcileIntervalMs: number;
  readonly ownerId: string;

  private tail: Promise<void> = Promise.resolve();
  private inFlight = false;
  private started = false;
  private stopped = false;
  private acceptingEntries = true;
  private reconcileTimer: NodeJS.Timeout | null = null;
  private cleanedDay = 0;

  private botSettings: BrktBotSettings = structuredClone(DEFAULT_BRKT_BOT_SETTINGS);
  private appBrktSettings: BrktSettings = structuredClone(DEFAULT_BRKT_SETTINGS);
  private lastAppliedAppBrktSettings: BrktSettings = structuredClone(DEFAULT_BRKT_SETTINGS);
  private paperTrades: BrktTradeRecord[] = [];
  private seenClosedPaperTradeIds = new Set<string>();
  private demo!: VirtualDemoEngine;
  private liveLedger: LiveLedgerState = emptyLiveLedger();
  private demoTrades: BotClosedTrade[] = [];
  private liveTrades: BotClosedTrade[] = [];
  private locks: Record<BotMode, BotModeLockState> = {
    DEMO: emptyLockState(),
    LIVE: emptyLockState(),
  };
  private alertNumber = 0;
  private eventNumber = 0;
  private handledActionIds: string[] = [];
  private handledEntryKeys: string[] = [];
  private skips: BotMemoryState['skips'] = [];
  private recentEvents: BotEvent[] = [];
  private unsentAlerts: BotAlertDocument[] = [];
  private notifiedIncidents: string[] = [];

  private leaseUntil = 0;
  private startedAt = 0;
  private startupRecovered = false;
  private recoveryIncompleteAlerted = false;
  private liveAuthBlocked = false;
  private liveAuthRetryAfter = 0;
  private lastStatus: BotStatusDocument | null = null;
  private lastHealthStatus: BotHealthStatus = 'TOO_EARLY';
  private demoResultsDirty = true;
  private liveResultsDirty = true;
  private lastResultsDay = 0;
  private enabledAt: Record<BotMode, number> = { DEMO: 0, LIVE: 0 };
  /** Durable retry buffers so a transient Firestore error never drops closed trades or alerts. */
  private pendingDemoTrades: BotClosedTrade[] = [];
  private pendingLiveTrades: BotClosedTrade[] = [];
  private pendingAlerts: BotAlertDocument[] = [];
  private pendingClearDemoTrades = false;
  private lastSavedFingerprint = '';
  private lastSavedAt = 0;

  constructor(options: BrktBotOptions) {
    this.store = options.store;
    this.env = options.env;
    this.sendAlerts = options.sendAlerts ?? null;
    this.log = options.log ?? (() => {});
    this.nowFn = options.now ?? (() => Date.now());
    this.lotRules = options.lotRules ?? new LotRulesCache();
    this.fetchFunding = options.fetchFunding;
    this.liveExecutor = options.liveExecutor ?? null;
    this.reconcileIntervalMs = options.reconcileIntervalMs ?? RECONCILE_INTERVAL_MS;
    this.ownerId = options.ownerId ?? `srv-${process.pid}-${randomUUID().slice(0, 8)}`;
  }

  /** Dedicated async mutex completely isolated from Server.running. */
  enqueue<T>(work: () => Promise<T>): Promise<T> {
    const run = this.tail.then(work, work);
    this.tail = run.then(
      () => undefined,
      () => undefined,
    );
    return run;
  }

  get hasLiveKeys(): boolean {
    return Boolean(this.env.mainnetApiKey && this.env.mainnetApiSecret);
  }

  get settings(): BrktBotSettings {
    return this.botSettings;
  }

  effectiveStrategy(): BrktSettings {
    return resolveEffectiveBotStrategy(this.botSettings, this.appBrktSettings);
  }

  /** True while Bot is actively enabled in either mode (used to decide overlay loading and :00 guards). */
  isEnabled(): boolean {
    return this.botSettings.enabled;
  }

  /** True when Bot is actively taking trades and not locked. */
  isActive(): boolean {
    return this.botSettings.enabled && !this.locks[this.botSettings.mode].locked;
  }

  /** True while Paper entry/exit pushes should be muted because Bot is actively handling trades. */
  shouldMutePaperAlerts(): boolean {
    return this.isActive() && this.botSettings.notifications.mutePaperWhileOn;
  }

  /** True while a live or demo order is actively executing (used for 20s shutdown drain). */
  hasInFlightOrder(): boolean {
    return this.inFlight || Boolean(this.liveExecutor?.hasInFlightOrder());
  }

  /** Current cached status document (primarily for diagnostics and tests). */
  currentStatus(): BotStatusDocument | null {
    return this.lastStatus;
  }

  /** Union of all open symbols across BOTH Demo and Live modes so mode switches never freeze candle updates. */
  allOpenSymbols(): string[] {
    const out = new Set<string>();
    if (this.demo) {
      for (const pos of this.demo.openPositions()) out.add(pos.symbol);
    }
    for (const symbol of Object.keys(this.liveLedger.open)) out.add(symbol);
    return [...out];
  }

  async start(
    initialAppBrktSettings: BrktSettings = DEFAULT_BRKT_SETTINGS,
    initialPaperTrades: readonly BrktTradeRecord[] = [],
  ): Promise<void> {
    if (this.started || this.stopped) return;
    this.appBrktSettings = initialAppBrktSettings;
    this.lastAppliedAppBrktSettings = initialAppBrktSettings;
    this.syncPaperTrades(initialPaperTrades, true);
    const now = this.nowFn();
    this.startedAt = now;
    this.lastResultsDay = startOfDay(now);
    const saved = await this.store.load(now);
    if (this.stopped) return;
    this.hydrate(saved);
    this.started = true;

    await this.enqueue(async () => {
      if (this.stopped) return;
      const bootNow = Math.max(now, this.nowFn());
      const alerts: BotAlertDocument[] = [];
      const newLiveTrades: BotClosedTrade[] = [];
      try {
        await this.recoverLiveIfNeeded(bootNow, alerts, newLiveTrades);
        this.refreshHealthStatus();
        await this.flushUnsentAlerts(bootNow);
      } finally {
        const finishNow = Math.max(bootNow, this.nowFn());
        await this.persistAndNotify(alerts, finishNow, [], newLiveTrades, false, true);
      }
    });

    if (this.stopped) return;

    this.store.watchSettings((nextSettings) => {
      void this.enqueue(async () => {
        if (this.stopped) return;
        const ts = this.nowFn();
        const alerts: BotAlertDocument[] = [];
        const newLiveTrades: BotClosedTrade[] = [];
        try {
          const shouldRefreshLive = this.applySettings(nextSettings, ts);
          if (shouldRefreshLive) {
            const justRecovered = await this.recoverLiveIfNeeded(ts, alerts, newLiveTrades);
            if (this.startupRecovered && !justRecovered) {
              await this.syncLiveBalanceIfNeeded(ts, true);
            }
          }
          this.refreshHealthStatus();
        } finally {
          await this.persistAndNotify(alerts, ts, [], newLiveTrades, false, true);
        }
      }).catch((error) => this.log(`Bot settings update failed: ${messageOf(error)}`));
    });

    this.store.watchActions((action) => {
      void this.handleAction(action).catch((error) =>
        this.log(`Bot action ${action.action} failed: ${messageOf(error)}`),
      );
    });

    if (this.reconcileIntervalMs > 0) {
      this.reconcileTimer = setInterval(() => {
        if (this.stopped) return;
        void this.reconcile().catch((error) => this.log(`Bot reconcile failed: ${messageOf(error)}`));
      }, this.reconcileIntervalMs);
      this.reconcileTimer.unref();
    }
  }

  /** Prevents new entries from starting during shutdown while allowing already-started entries to finish cleanly. */
  beginStopping(): void {
    this.acceptingEntries = false;
  }

  /** Pre-warms Binance exchangeInfo lot rules during the :57/:58 window when Bot is active and the cache is stale. */
  async prewarmLotRules(now = this.nowFn()): Promise<void> {
    if (!this.started || this.stopped || !this.isActive()) return;
    if (!this.lotRules.isStale(now)) return;
    try {
      await this.lotRules.refresh(now);
    } catch (error) {
      this.log(`Lot rules pre-warm failed: ${messageOf(error)}`);
    }
  }

  async stop(): Promise<void> {
    this.acceptingEntries = false;
    this.stopped = true;
    if (this.reconcileTimer) {
      clearInterval(this.reconcileTimer);
      this.reconcileTimer = null;
    }
    await this.tail;
    if (this.leaseUntil > 0 && this.store.releaseLease) {
      try {
        await this.store.releaseLease(this.ownerId);
      } catch (error) {
        this.log(`Bot lease release failed: ${messageOf(error)}`);
      }
      this.leaseUntil = 0;
    }
  }

  /** Updates synced app Brkt3 strategy inputs immediately and queues dirty-flag/health sync off the hot path. */
  updateAppBrktSettings(settings: BrktSettings): void {
    this.appBrktSettings = settings;
    if (!this.started || this.stopped) {
      this.lastAppliedAppBrktSettings = settings;
      return;
    }
    void this.enqueue(async () => {
      if (this.stopped) return;
      const prev = this.lastAppliedAppBrktSettings;
      const cur = this.appBrktSettings;
      this.lastAppliedAppBrktSettings = cur;
      if (!this.botSettings.syncStrategy) return;
      const presetChanged =
        prev.atrMult !== cur.atrMult ||
        prev.rr !== cur.rr ||
        prev.minSl !== cur.minSl ||
        prev.maxSl !== cur.maxSl;
      const healthOrSummaryChanged =
        presetChanged ||
        prev.minConfidence !== cur.minConfidence ||
        prev.maxOpen !== cur.maxOpen ||
        prev.maxPerSide !== cur.maxPerSide ||
        prev.volCoins !== cur.volCoins ||
        prev.spikeCoins !== cur.spikeCoins ||
        prev.confidenceSizing !== cur.confidenceSizing;
      if (!healthOrSummaryChanged) return;
      if (presetChanged) {
        this.demoResultsDirty = true;
        this.liveResultsDirty = true;
      }
      this.refreshHealthStatus();
      await this.persistAndNotify([], this.nowFn());
    }).catch((error) => this.log(`App Brkt3 settings sync failed: ${messageOf(error)}`));
  }

  /** Keeps Paper forward trades synchronized even while Bot is OFF with zero open positions. */
  async updatePaperTrades(trades: readonly BrktTradeRecord[], now = this.nowFn()): Promise<void> {
    if (!this.started || this.stopped) {
      this.syncPaperTrades(trades, true);
      return;
    }
    await this.enqueue(async () => {
      if (this.stopped) return;
      const hadNewClosed = this.syncPaperTrades(trades, false);
      if (!hadNewClosed) return;
      const ts = Math.max(now, this.nowFn());
      const alerts: BotAlertDocument[] = [];
      this.evaluatePostCloseLocks(this.botSettings.mode, alerts, ts);
      await this.persistAndNotify(alerts, ts);
    });
  }

  /**
   * Called by BrktWatcher immediately after Step 2 (1h candles + OI/LS + breakouts) and BEFORE Step 3.
   * Never throws back to BrktWatcher.
   */
  async onBarSignals(input: {
    candidates: readonly BotSignalCandidate[];
    barUpdates: readonly BotMarketBarUpdate[];
    paperTrades: readonly BrktTradeRecord[];
    now: number;
  }): Promise<void> {
    if (!this.started || this.stopped) return;
    await this.enqueue(async () => {
      if (this.stopped) return;
      const liveNow = Math.max(input.now, this.nowFn());
      this.syncPaperTrades(input.paperTrades, false);
      const alerts: BotAlertDocument[] = [];
      const newDemoTrades: BotClosedTrade[] = [];
      const newLiveTrades: BotClosedTrade[] = [];

      try {
        // 1. Always process Demo exits & mark updates (even when paused/locked/in Live mode so Demo marks stay fresh).
        const demoClosed = await this.demo.processMarketUpdates(input.barUpdates, liveNow);
        if (demoClosed.length > 0) {
          for (const tr of demoClosed) {
            this.demoTrades.push(tr);
            newDemoTrades.push(tr);
            this.demoResultsDirty = true;
            this.emitTradeClosed('DEMO', tr, alerts, liveNow);
          }
          this.evaluatePostCloseLocks('DEMO', alerts, liveNow);
        }

        // 2. If active mode is LIVE, ensure startup recovery + lease renewal + fresh wallet balance before :00 entry.
        let liveRecoveryReady = true;
        if (this.botSettings.mode === 'LIVE' && this.botSettings.enabled) {
          if (!this.locks.LIVE.locked) {
            await this.recoverLiveIfNeeded(liveNow, alerts, newLiveTrades, true);
          }
          if (!this.startupRecovered && this.liveExecutor && this.hasLiveKeys) {
            liveRecoveryReady = false;
            if (!this.locks.LIVE.locked) {
              const recoverySince = Math.max(this.startedAt, this.enabledAt.LIVE);
              if (input.candidates.length > 0 || liveNow - recoverySince >= STARTUP_RECOVERY_GRACE_MS) {
                const recorded = this.recordErrorIncident(
                  'LIVE',
                  `startup-recover:${startOfDay(liveNow)}:${Math.floor(liveNow / 3_600_000)}`,
                  null,
                  null,
                  'Live startup recovery incomplete',
                  'Skipping new Live entries until Binance position recovery succeeds',
                  alerts,
                  liveNow,
                );
                if (recorded) this.recoveryIncompleteAlerted = true;
              }
            }
          } else if (!this.locks.LIVE.locked && this.liveExecutor && this.hasLiveKeys) {
            if (this.leaseUntil - liveNow < LIVE_LEASE_RENEW_THRESHOLD_MS) {
              await this.renewLiveLease(liveNow);
            }
            if (input.candidates.length > 0) {
              await this.syncLiveBalanceIfNeeded(liveNow, false);
            }
          }
        }

        // Enforce Layer 1/Layer 2 health locks after recovery and BEFORE opening new :00 entries.
        if (!this.locks[this.botSettings.mode].locked) {
          this.evaluatePostCloseLocks(this.botSettings.mode, alerts, liveNow);
        }

        // 3. Evaluate new :00 entries strictly in Top-3 daily volatility rank order.
        if (
          this.botSettings.enabled &&
          !this.locks[this.botSettings.mode].locked &&
          liveRecoveryReady &&
          input.candidates.length > 0
        ) {
          const sorted = [...input.candidates].sort((a, b) => {
            if (a.pickKind !== b.pickKind) return a.pickKind === 'volatile' ? -1 : 1;
            if (a.rank !== b.rank) return a.rank - b.rank;
            return a.symbol.localeCompare(b.symbol);
          });
          for (const candidate of sorted) {
            if (this.locks[this.botSettings.mode].locked || !this.acceptingEntries) break;
            if (this.botSettings.mode === 'LIVE' && this.liveExecutor?.hasPendingEntries?.()) {
              this.startupRecovered = false;
              break;
            }
            await this.tryOpenCandidate(candidate, alerts, newLiveTrades, liveNow);
          }
        }

        // 4. Re-evaluate Layer 1 & Layer 2 health status even if no trades closed (e.g. Paper forward stream changed).
        const evalNow = Math.max(liveNow, this.nowFn());
        this.evaluatePostCloseLocks(this.botSettings.mode, alerts, evalNow);
      } finally {
        const finishNow = Math.max(liveNow, this.nowFn());
        this.checkResultsMidnightRollover(finishNow);
        await this.persistAndNotify(alerts, finishNow, newDemoTrades, newLiveTrades);
      }
    });
  }

  /** Periodic 30s reconciliation loop (isolated behind botQueue). */
  async reconcile(nowOverride?: number): Promise<void> {
    if (!this.started || this.stopped) return;
    await this.enqueue(async () => {
      if (this.stopped) return;
      const now = nowOverride ?? this.nowFn();
      const alerts: BotAlertDocument[] = [];
      const newLiveTrades: BotClosedTrade[] = [];
      const hasOpenLive = Object.keys(this.liveLedger.open).length > 0;
      const hasPendingLive = Boolean(this.liveExecutor?.hasPendingEntries?.());
      const skipIdleAuthLocked =
        this.liveAuthBlocked && this.locks.LIVE.locked && !hasOpenLive && !hasPendingLive;
      const deferOpenAuthBackoff =
        this.liveAuthBlocked && (hasOpenLive || hasPendingLive) && now < this.liveAuthRetryAfter;

      try {
        // Always reconcile Live whenever UI is on LIVE, any Live position is open, or bot-pending.json needs draining
        // unless throttled/paused due to a Binance auth/mode hard lock.
        if (
          (this.botSettings.mode === 'LIVE' || hasOpenLive || hasPendingLive) &&
          this.liveExecutor &&
          this.hasLiveKeys &&
          !skipIdleAuthLocked &&
          !deferOpenAuthBackoff
        ) {
          await this.recoverLiveIfNeeded(now, alerts, newLiveTrades);
          if (this.startupRecovered) {
            const leased = await this.renewLiveLease(now);
            if (leased) {
              const openList = Object.values(this.liveLedger.open);
              const protectShutdown = openList.length > 0 || hasPendingLive;
              if (protectShutdown) this.inFlight = true;
              let rec: LiveReconcileOutput;
              try {
                rec = await this.liveExecutor.reconcile(
                  openList,
                  this.locks.LIVE.locked,
                  now,
                  this.knownClosedLiveIds(),
                );
              } finally {
                if (protectShutdown) this.inFlight = false;
              }
              this.applyLiveReconcile(rec, alerts, newLiveTrades, now);
            }
          }
        }

        if (newLiveTrades.length > 0 && this.botSettings.mode !== 'LIVE') {
          this.evaluatePostCloseLocks('LIVE', alerts, now);
        }
        this.evaluatePostCloseLocks(this.botSettings.mode, alerts, now);
      } finally {
        this.checkResultsMidnightRollover(now);
        await this.persistAndNotify(alerts, now, [], newLiveTrades);
      }

      const day = Math.floor(now / 86_400_000);
      if (day !== this.cleanedDay) {
        this.cleanedDay = day;
        await this.store.deleteOld(now).catch((error) => this.log(`Bot cleanup failed: ${messageOf(error)}`));
      }
    });
  }

  /** Handles one queued app action (CLOSE_POSITION, RESET_DEMO, UNLOCK) with strict TTL & target guards. */
  async handleAction(action: BotActionRequest, nowOverride?: number): Promise<boolean> {
    if (!this.started || this.stopped) return false;
    return this.enqueue(async () => {
      if (this.stopped) return false;
      const now = nowOverride ?? this.nowFn();
      if (this.handledActionIds.includes(action.requestId)) return false;
      this.handledActionIds = pushBounded(this.handledActionIds, action.requestId, MAX_TRACKED_IDS);

      const alerts: BotAlertDocument[] = [];
      const newDemoTrades: BotClosedTrade[] = [];
      const newLiveTrades: BotClosedTrade[] = [];
      let clearDemoTrades = false;
      let executed = false;

      if (action.action === 'CLOSE_POSITION') {
        const tapLag = action.at - action.statusObservedAt;
        const deliveryLag = now - action.at;
        if (tapLag > BOT_ACTION_TTL_MS || deliveryLag > BOT_ACTION_TTL_MS) {
          this.log(
            `Ignored stale CLOSE_POSITION ${action.requestId} (tapLag=${Math.round(tapLag / 1000)}s, deliveryLag=${Math.round(deliveryLag / 1000)}s)`,
          );
          await this.persistAndNotify([], now);
          return false;
        }
        if (action.mode === 'DEMO' && action.symbol && action.tradeId) {
          const closed = await this.demo.closeManual(action.symbol, action.tradeId, now);
          if (closed) {
            this.demoTrades.push(closed);
            newDemoTrades.push(closed);
            this.demoResultsDirty = true;
            this.emitTradeClosed('DEMO', closed, alerts, now);
            this.evaluatePostCloseLocks('DEMO', alerts, now);
            executed = true;
          }
        } else if (action.mode === 'LIVE' && action.symbol && action.tradeId && this.liveExecutor) {
          const openPos = this.liveLedger.open[action.symbol];
          if (openPos && openPos.tradeId === action.tradeId) {
            const leased = await this.renewLiveLease(now);
            if (!leased) {
              this.recordErrorIncident(
                'LIVE',
                `close-lease:${action.requestId}`,
                action.symbol,
                openPos.side,
                'Live lease unavailable',
                'Another host holds memory/brktBotLease; manual close was not sent',
                alerts,
                now,
              );
            } else {
              this.inFlight = true;
              try {
                const closed = await this.liveExecutor.closePositionManual(openPos, now);
                if (closed) {
                  delete this.liveLedger.open[action.symbol];
                  this.recomputeLiveMarginTotals();
                  this.liveTrades.push(closed);
                  newLiveTrades.push(closed);
                  this.liveResultsDirty = true;
                  this.emitTradeClosed('LIVE', closed, alerts, now);
                  this.evaluatePostCloseLocks('LIVE', alerts, now);
                  this.liveLedger.lastBalanceSyncAt = 0;
                  await this.syncLiveBalanceIfNeeded(now, true);
                  executed = true;
                }
              } catch (error) {
                const detail = messageOf(error);
                this.log(`Live manual close failed for ${action.symbol}: ${detail}`);
                this.recordErrorIncident(
                  'LIVE',
                  `close-fail:${action.requestId}`,
                  action.symbol,
                  openPos.side,
                  'Manual close failed',
                  `Failed to close ${action.symbol}: ${detail}`,
                  alerts,
                  now,
                );
                try {
                  const rec = await this.liveExecutor.reconcile(
                    Object.values(this.liveLedger.open),
                    this.locks.LIVE.locked,
                    now,
                    this.knownClosedLiveIds(),
                  );
                  this.applyLiveReconcile(rec, alerts, newLiveTrades, now);
                  if (newLiveTrades.length > 0) {
                    this.evaluatePostCloseLocks('LIVE', alerts, now);
                  }
                } catch (recError) {
                  this.log(`Post-close-error reconcile failed for ${action.symbol}: ${messageOf(recError)}`);
                }
              } finally {
                this.inFlight = false;
              }
            }
          }
        }
      } else if (action.action === 'RESET_DEMO') {
        if (
          action.mode === 'DEMO' &&
          (action.expectedDemoEpoch === undefined || action.expectedDemoEpoch === this.demo.epoch)
        ) {
          const nextEpoch = this.demo.reset(this.botSettings.demoStartingUsdt);
          this.demoTrades = [];
          this.pendingDemoTrades = [];
          this.skips = this.skips.filter((s) => s.mode !== 'DEMO');
          this.locks.DEMO = emptyLockState();
          this.demoResultsDirty = true;
          clearDemoTrades = true;
          this.addEvent(
            'DEMO',
            'WATCH',
            null,
            null,
            'Demo ledger reset',
            `Reset to ${this.botSettings.demoStartingUsdt.toFixed(2)} USDT (epoch ${nextEpoch})`,
            now,
          );
          this.refreshHealthStatus();
          executed = true;
        }
      } else if (action.action === 'UNLOCK') {
        const lock = this.locks[action.mode];
        if (lock.locked && (action.expectedLockAt === undefined || action.expectedLockAt === lock.at)) {
          const strategy = this.effectiveStrategy();
          const modeTrades = (action.mode === 'DEMO' ? this.demoTrades : this.liveTrades).filter((t) =>
            botTradeMatchesPreset(t, strategy),
          );
          const paperForward = this.paperForwardSamples();
          lock.locked = false;
          lock.reason = null;
          lock.at = null;
          lock.healthDismissedBotTrades = modeTrades.length;
          lock.healthDismissedPaperTrades = paperForward.length;
          lock.healthDismissedBotClosedAt = modeTrades.reduce((max, t) => Math.max(max, t.time), 0);
          lock.healthDismissedPaperClosedAt = paperForward.reduce((max, t) => Math.max(max, t.closedAt), 0);
          lock.blowupDismissedAt = now;
          lock.consecutiveExecErrors = 0;
          lock.recentAttempts = [];
          this.addEvent(
            action.mode,
            'WATCH',
            null,
            null,
            'Bot unlocked',
            'Safety lock cleared by owner; monitoring resumed',
            now,
          );
          if (action.mode === 'LIVE') {
            this.liveAuthBlocked = false;
            this.liveAuthRetryAfter = 0;
            if (!this.startupRecovered) {
              await this.recoverLiveIfNeeded(now, alerts, newLiveTrades);
            }
          }
          this.refreshHealthStatus();
          executed = true;
        }
      }

      await this.persistAndNotify(alerts, now, newDemoTrades, newLiveTrades, clearDemoTrades, true);
      return executed;
    });
  }

  private hydrate(saved: {
    settings?: BrktBotSettings | null;
    memory: BotMemoryState | null;
    demoTrades: BotClosedTrade[];
    liveTrades: BotClosedTrade[];
  }): void {
    if (saved.settings) {
      this.botSettings = structuredClone(saved.settings);
    }
    const mem = saved.memory;
    this.demoTrades = [...saved.demoTrades].sort((a, b) => a.time - b.time);
    this.liveTrades = [...saved.liveTrades].sort((a, b) => a.time - b.time);
    this.demo = new VirtualDemoEngine(
      mem?.demo ?? null,
      this.botSettings.demoStartingUsdt,
      this.fetchFunding,
      this.log,
    );
    this.liveLedger = mem?.live ? structuredClone(mem.live) : emptyLiveLedger();
    this.locks = mem?.locks
      ? { DEMO: { ...emptyLockState(), ...mem.locks.DEMO }, LIVE: { ...emptyLockState(), ...mem.locks.LIVE } }
      : { DEMO: emptyLockState(), LIVE: emptyLockState() };
    this.alertNumber = mem?.alertNumber ?? 0;
    this.eventNumber = mem?.eventNumber ?? 0;
    this.handledActionIds = [...(mem?.handledActionIds ?? [])].slice(-MAX_TRACKED_IDS);
    this.handledEntryKeys = [...(mem?.handledEntryKeys ?? [])].slice(-MAX_TRACKED_IDS);
    const savedSkips = mem?.skips ?? [];
    const demoSkips = savedSkips.filter((s) => s.mode === 'DEMO').slice(-MAX_TRACKED_IDS);
    const liveSkips = savedSkips.filter((s) => s.mode === 'LIVE').slice(-MAX_TRACKED_IDS);
    this.skips = [...demoSkips, ...liveSkips].sort((a, b) => a.time - b.time);
    this.recentEvents = [...(mem?.recentEvents ?? [])].slice(-MAX_RECENT_EVENTS);
    this.unsentAlerts = [...(mem?.unsentAlerts ?? [])];
    this.notifiedIncidents = [...(mem?.notifiedIncidents ?? [])].slice(-MAX_NOTIFIED_INCIDENTS);
  }

  /** Returns true when a transition into LIVE requires an immediate Binance wallet balance refresh. */
  private applySettings(next: BrktBotSettings, now: number): boolean {
    const prev = this.botSettings;
    const prevMode = prev.mode;
    const prevEnabled = prev.enabled;
    this.botSettings = structuredClone(next);
    this.demo.syncStartingBalance(next.demoStartingUsdt, this.demoTrades.length > 0);
    if (next.enabled && (!prevEnabled || prevMode !== next.mode)) {
      this.enabledAt[next.mode] = now;
    }
    const strategyChanged =
      prev.syncStrategy !== next.syncStrategy ||
      prev.custom.atrMult !== next.custom.atrMult ||
      prev.custom.rr !== next.custom.rr;
    if (prevMode !== next.mode || strategyChanged) {
      this.demoResultsDirty = true;
      this.liveResultsDirty = true;
    }
    const switchedToLive = next.mode === 'LIVE' && prevMode !== 'LIVE';
    const enabledLive = next.mode === 'LIVE' && next.enabled && !prevEnabled;
    return switchedToLive || enabledLive;
  }

  private recomputeLiveMarginTotals(): void {
    const open = Object.values(this.liveLedger.open);
    this.liveLedger.lockedMarginUsdt = open.reduce((sum, p) => sum + p.marginUsdt, 0);
    this.liveLedger.unrealizedPnlUsdt = open.reduce((sum, p) => sum + p.unrealizedPnlUsdt, 0);
  }

  private syncPaperTrades(trades: readonly BrktTradeRecord[], seedOnly: boolean): boolean {
    this.paperTrades = [...trades];
    let hadNewClosed = false;
    const newlyClosedKeys = new Set<string>();
    for (const tr of trades) {
      if (tr.closedAt === null || tr.shadow || tr.pick.kind === 'watched') continue;
      if (!this.seenClosedPaperTradeIds.has(tr.id)) {
        this.seenClosedPaperTradeIds.add(tr.id);
        if (!seedOnly) {
          hadNewClosed = true;
          newlyClosedKeys.add(paperTradeKey(tr.symbol, tr.side, tr.candle));
        }
      }
    }
    if (newlyClosedKeys.size > 0) {
      if (this.demoTrades.some((t) => newlyClosedKeys.has(paperTradeKey(t.symbol, t.side, t.barOpenTime)))) {
        this.demoResultsDirty = true;
      }
      if (this.liveTrades.some((t) => newlyClosedKeys.has(paperTradeKey(t.symbol, t.side, t.barOpenTime)))) {
        this.liveResultsDirty = true;
      }
    }
    return hadNewClosed;
  }

  private knownClosedLiveIds(): ReadonlySet<string> {
    return new Set(this.liveTrades.map((t) => t.tradeId));
  }

  private async syncLiveBalanceIfNeeded(now: number, force: boolean): Promise<void> {
    if (!this.liveExecutor || !this.hasLiveKeys) return;
    if (!force && now - this.liveLedger.lastBalanceSyncAt <= LIVE_BALANCE_STALE_MS) return;
    try {
      if (this.liveExecutor.fetchBalance) {
        const bal = await this.liveExecutor.fetchBalance();
        if (this.liveLedger.startingUsdt <= 0 && bal.walletUsdt > 0) {
          this.liveLedger.startingUsdt = bal.walletUsdt;
        }
        this.liveLedger.walletUsdt = bal.walletUsdt;
        this.liveLedger.freeMarginUsdt = bal.freeMarginUsdt;
        this.liveLedger.lastBalanceSyncAt = now;
        return;
      }
      const leased = await this.renewLiveLease(now);
      if (!leased) return;
      const openList = Object.values(this.liveLedger.open);
      const rec = await this.liveExecutor.reconcile(
        openList,
        this.locks.LIVE.locked,
        now,
        this.knownClosedLiveIds(),
      );
      if (!rec.degradedOutage) {
        if (this.liveLedger.startingUsdt <= 0 && rec.walletUsdt > 0) {
          this.liveLedger.startingUsdt = rec.walletUsdt;
        }
        this.liveLedger.walletUsdt = rec.walletUsdt;
        this.liveLedger.freeMarginUsdt = rec.freeMarginUsdt;
        this.liveLedger.lastBalanceSyncAt = now;
      }
    } catch (error) {
      this.log(`Live balance refresh failed: ${messageOf(error)}`);
    }
  }

  private async recoverLiveIfNeeded(
    now: number,
    alerts: BotAlertDocument[],
    newLiveTrades: BotClosedTrade[],
    forceIfPending = false,
  ): Promise<boolean> {
    const hasPending = forceIfPending && Boolean(this.liveExecutor?.hasPendingEntries?.());
    if ((this.startupRecovered && !hasPending) || !this.liveExecutor || !this.hasLiveKeys) return false;
    const leased = await this.renewLiveLease(now);
    if (!leased) return false;
    this.inFlight = true;
    try {
      const rec = await this.liveExecutor.startupRecover(
        Object.values(this.liveLedger.open),
        now,
        this.knownClosedLiveIds(),
      );
      this.applyLiveReconcile(rec, alerts, newLiveTrades, now);
      if (newLiveTrades.length > 0) {
        this.evaluatePostCloseLocks('LIVE', alerts, now);
      }
      if (rec.degradedOutage || rec.recoveryIncomplete) {
        this.startupRecovered = false;
        return false;
      }
      this.startupRecovered = true;
      if (this.recoveryIncompleteAlerted) {
        this.recoveryIncompleteAlerted = false;
        const liveActive =
          this.botSettings.mode === 'LIVE' && this.botSettings.enabled && !this.locks.LIVE.locked;
        const title = 'Live startup recovery complete';
        const detail = liveActive
          ? 'Binance positions synced, Live entries resumed'
          : 'Binance positions synced';
        this.addEvent('LIVE', 'RECOVERED', null, null, title, detail, now);
        if (this.channelAllowed('LIVE', 'RECOVERED')) {
          alerts.push(
            this.makeAlert({
              mode: 'LIVE',
              type: 'RECOVERED',
              symbol: null,
              side: null,
              title: `Live Bot: ${title}`,
              body: detail,
              tradeId: null,
              r: null,
              netUsdt: null,
              now,
            }),
          );
        }
      }
      return true;
    } catch (error) {
      if (hasPending) this.startupRecovered = false;
      this.log(`Live startup recovery failed: ${messageOf(error)}`);
      return false;
    } finally {
      this.inFlight = false;
    }
  }

  private async renewLiveLease(now: number): Promise<boolean> {
    if (!this.store.acquireOrRenewLease) {
      this.leaseUntil = now + BOT_LEASE_TTL_MS;
      return true;
    }
    try {
      const res = await this.store.acquireOrRenewLease(this.ownerId, now, BOT_LEASE_TTL_MS);
      if (res.acquired) {
        this.leaseUntil = res.leaseUntil;
        return true;
      }
      this.leaseUntil = 0;
      this.log(`Live lease held by ${res.holder ?? 'another host'} until ${res.leaseUntil}`);
      return false;
    } catch (error) {
      this.log(`Live lease check failed: ${messageOf(error)}`);
      return false;
    }
  }

  private async tryOpenCandidate(
    candidate: BotSignalCandidate,
    alerts: BotAlertDocument[],
    newLiveTrades: BotClosedTrade[],
    now: number,
  ): Promise<void> {
    if (!this.acceptingEntries || this.stopped) return;
    const candidateNow = Math.max(now, this.nowFn());
    const mode = this.botSettings.mode;
    const entryKey = `${mode}:${candidate.symbol}:${candidate.barOpenTime}`;
    if (this.handledEntryKeys.includes(entryKey)) return;

    // Mark entryKey seen immediately so freeing a slot or toggling on mid-hour never replays an old :00 bar.
    this.handledEntryKeys = pushBounded(this.handledEntryKeys, entryKey, MAX_TRACKED_IDS);

    const openList = mode === 'DEMO' ? this.demo.openPositions() : Object.values(this.liveLedger.open);
    if (openList.some((p) => p.symbol === candidate.symbol)) return;

    const strategy = this.effectiveStrategy();
    if (strategy.maxOpen > 0 && openList.length >= strategy.maxOpen) return;
    if (strategy.maxPerSide > 0) {
      const sideOpen = openList.filter((p) => p.side === candidate.side).length;
      if (sideOpen >= strategy.maxPerSide) return;
    }

    const freshness = checkFreshnessAndDrift({
      now: candidateNow,
      barCloseTime: candidate.barCloseTime,
      signalPrice: candidate.entryPrice,
      livePrice: candidate.livePrice,
      slPct: candidate.slPct,
    });
    if (!freshness.ok) {
      // If the bot was enabled AFTER this stale bar already closed (e.g. turned On at :15), skip silently.
      if (
        freshness.reason === 'STALE_BAR' &&
        this.enabledAt[mode] > 0 &&
        candidate.barCloseTime < this.enabledAt[mode]
      ) {
        return;
      }
      const reasonText =
        freshness.reason === 'STALE_BAR'
          ? `Bar age ${Math.round(freshness.ageMs / 1000)}s exceeded 120s gate`
          : `Price drifted ${(freshness.driftPct * 100).toFixed(2)}% (max ${(freshness.maxDriftPct * 100).toFixed(2)}%)`;
      this.recordSkip(
        mode,
        candidate.symbol,
        candidate.side,
        candidate.barOpenTime,
        reasonText,
        alerts,
        candidateNow,
      );
      return;
    }

    if (mode === 'LIVE') {
      if (!this.hasLiveKeys || !this.liveExecutor) {
        this.recordErrorIncident(
          mode,
          `no-keys:${candidate.barOpenTime}`,
          candidate.symbol,
          candidate.side,
          'Live keys missing',
          'Add BINANCE_API_KEY and BINANCE_API_SECRET to .env to enable Live Bot',
          alerts,
          candidateNow,
        );
        return;
      }
      if (this.leaseUntil - candidateNow < BOT_LEASE_MIN_REMAINING_MS) {
        const renewed = await this.renewLiveLease(candidateNow);
        if (!renewed || this.leaseUntil - candidateNow < BOT_LEASE_MIN_REMAINING_MS) {
          this.recordErrorIncident(
            mode,
            `lease:${candidate.barOpenTime}`,
            candidate.symbol,
            candidate.side,
            'Live lease unavailable',
            'Another host holds memory/brktBotLease',
            alerts,
            candidateNow,
          );
          return;
        }
      }
    }

    const realizedBalance = mode === 'DEMO' ? this.demo.realizedBalance : this.liveLedger.walletUsdt;
    const availableBalance = mode === 'DEMO' ? this.demo.freeMarginUsdt() : this.liveLedger.freeMarginUsdt;
    const riskCalc = computeEffectiveRisk({
      riskMode: this.botSettings.riskMode,
      riskPct: this.botSettings.riskPct,
      fixedRiskUsdt: this.botSettings.fixedRiskUsdt,
      realizedBalance,
      tierMult: candidate.tierMult,
      serverMaxRiskUsd: this.env.maxRiskUsd,
    });

    const lotRules = await this.lotRules.get(candidate.symbol, candidateNow).catch(() => null);
    if (!lotRules) {
      this.recordErrorIncident(
        mode,
        `lot:${candidate.symbol}:${candidate.barOpenTime}`,
        candidate.symbol,
        candidate.side,
        'Exchange filters unavailable',
        `Could not load Binance lot rules for ${candidate.symbol}`,
        alerts,
        candidateNow,
      );
      return;
    }

    let limitPrice: number | undefined;
    let effectiveLeverage: BotLeverage = this.botSettings.leverage;
    if (mode === 'LIVE') {
      const computed = computeFokLimitPrice({
        side: candidate.side,
        signalPrice: candidate.entryPrice,
        stopLoss: candidate.stopLoss,
        slPct: candidate.slPct,
        tick: candidate.tick,
        decimals: candidate.decimals,
      });
      if (computed === null) {
        this.recordSkip(
          mode,
          candidate.symbol,
          candidate.side,
          candidate.barOpenTime,
          'Invalid FOK limit price bounds',
          alerts,
          candidateNow,
        );
        return;
      }
      limitPrice = computed;
      if (this.liveExecutor?.getSymbolMaxLeverage) {
        const maxLev = await this.liveExecutor
          .getSymbolMaxLeverage(candidate.symbol, candidateNow)
          .catch(() => null);
        if (maxLev !== null && Number.isFinite(maxLev) && maxLev >= 1) {
          effectiveLeverage = Math.max(
            1,
            Math.min(this.botSettings.leverage, Math.floor(maxLev)),
          ) as BotLeverage;
        }
      }
    }

    const sized = sizeBotOrder({
      entryPrice: candidate.livePrice,
      stopLoss: candidate.stopLoss,
      effectiveRisk: riskCalc.effectiveRisk,
      serverMaxRiskUsd: this.env.maxRiskUsd,
      availableBalance,
      leverage: effectiveLeverage,
      lotRules,
      ...(limitPrice !== undefined ? { limitPrice } : {}),
    });

    if (!sized.ok) {
      if (sized.reason === 'INSUFFICIENT_MARGIN') {
        this.appendSkipRecord(
          mode,
          candidate.symbol,
          candidate.side,
          candidate.barOpenTime,
          sized.detail,
          candidateNow,
        );
        this.recordErrorIncident(
          mode,
          `margin:${candidate.symbol}:${candidate.barOpenTime}`,
          candidate.symbol,
          candidate.side,
          'Insufficient free margin',
          sized.detail,
          alerts,
          candidateNow,
        );
      } else {
        this.recordSkip(
          mode,
          candidate.symbol,
          candidate.side,
          candidate.barOpenTime,
          sized.detail,
          alerts,
          candidateNow,
        );
      }
      return;
    }

    // Runaway guard (> 6 entry attempts in 10m).
    const lock = this.locks[mode];
    lock.recentAttempts = [
      ...lock.recentAttempts.filter((t) => candidateNow - t <= RUNAWAY_WINDOW_MS),
      candidateNow,
    ];
    if (lock.recentAttempts.length > RUNAWAY_MAX_ATTEMPTS) {
      this.engageLock(
        mode,
        `Runaway guard: ${lock.recentAttempts.length} entry attempts within 10m`,
        alerts,
        candidateNow,
      );
      return;
    }

    if (mode === 'DEMO') {
      const pos = this.demo.openTrade({
        candidate,
        qty: sized.qty,
        leverage: this.botSettings.leverage,
        tpOrderType: this.botSettings.tpOrderType,
        plannedRiskUsdt: sized.plannedRiskUsdt,
        now: candidateNow,
      });
      this.emitFilled('DEMO', pos, alerts, candidateNow);
      return;
    }

    // LIVE mode execution via plugged LiveBotExecutor (PR 3).
    this.inFlight = true;
    try {
      const execNow = Math.max(candidateNow, this.nowFn());
      let result: LiveEntryResult | LiveEntryFailure;
      try {
        result = await this.liveExecutor!.openPosition({
          candidate,
          qty: sized.qty,
          stepDecimals: sized.stepDecimals,
          leverage: effectiveLeverage,
          tpOrderType: this.botSettings.tpOrderType,
          plannedRiskUsdt: sized.plannedRiskUsdt,
          lotRules,
          limitPrice: limitPrice!,
          now: execNow,
        });
      } catch (error) {
        const errNow = Math.max(execNow, this.nowFn());
        const detail = messageOf(error);
        lock.consecutiveExecErrors++;
        this.recordErrorIncident(
          'LIVE',
          `exec:${candidate.symbol}:${candidate.barOpenTime}`,
          candidate.symbol,
          candidate.side,
          'Order execution error',
          detail,
          alerts,
          errNow,
        );
        if (lock.consecutiveExecErrors >= MAX_CONSECUTIVE_EXEC_ERRORS) {
          this.engageLock(
            'LIVE',
            `${lock.consecutiveExecErrors} consecutive order execution errors: ${detail}`,
            alerts,
            errNow,
          );
        }
        return;
      }
      const postNow = Math.max(execNow, this.nowFn());
      if (result.ok) {
        lock.consecutiveExecErrors = 0;
        this.liveLedger.open[candidate.symbol] = result.position;
        this.liveLedger.freeMarginUsdt = Math.max(
          0,
          this.liveLedger.freeMarginUsdt - result.position.marginUsdt,
        );
        this.liveLedger.lockedMarginUsdt += result.position.marginUsdt;
        this.emitFilled('LIVE', result.position, alerts, postNow);
        if (result.tpWarning) {
          this.recordErrorIncident(
            'LIVE',
            `tp:${candidate.symbol}:${candidate.barOpenTime}`,
            candidate.symbol,
            candidate.side,
            'TP order pending retry',
            result.tpWarning,
            alerts,
            postNow,
          );
        }
      } else if (result.kind === 'IMMEDIATE_SL') {
        lock.consecutiveExecErrors = 0;
        if (result.closedTrade) {
          this.liveTrades.push(result.closedTrade);
          newLiveTrades.push(result.closedTrade);
          this.liveResultsDirty = true;
          this.emitTradeClosed('LIVE', result.closedTrade, alerts, postNow);
          this.evaluatePostCloseLocks('LIVE', alerts, postNow);
        } else {
          this.log(
            `Immediate exit on ${candidate.symbol} deferred fill reconcile to next cycle: ${result.reason}`,
          );
        }
        this.recomputeLiveMarginTotals();
        this.liveLedger.lastBalanceSyncAt = 0;
        await this.syncLiveBalanceIfNeeded(postNow, true);
      } else if (result.kind === 'LOCK') {
        if (result.unprotectedPosition) {
          this.liveLedger.open[candidate.symbol] = result.unprotectedPosition;
          this.recomputeLiveMarginTotals();
        }
        if (result.closedTrade) {
          this.liveTrades.push(result.closedTrade);
          newLiveTrades.push(result.closedTrade);
          this.liveResultsDirty = true;
          this.recomputeLiveMarginTotals();
          this.liveLedger.lastBalanceSyncAt = 0;
          await this.syncLiveBalanceIfNeeded(postNow, true);
        }
        this.engageLock('LIVE', result.reason, alerts, postNow);
      } else if (result.kind === 'MARGIN') {
        // -2019 insufficient margin never counts toward the 3 consecutive API failures hard lock.
        this.appendSkipRecord(
          'LIVE',
          candidate.symbol,
          candidate.side,
          candidate.barOpenTime,
          result.reason,
          postNow,
        );
        this.recordErrorIncident(
          'LIVE',
          `margin:${candidate.symbol}:${candidate.barOpenTime}`,
          candidate.symbol,
          candidate.side,
          'Binance margin insufficient',
          result.reason,
          alerts,
          postNow,
        );
      } else if (result.kind === 'SKIP') {
        this.recordSkip(
          'LIVE',
          candidate.symbol,
          candidate.side,
          candidate.barOpenTime,
          result.reason,
          alerts,
          postNow,
        );
      } else {
        lock.consecutiveExecErrors++;
        this.recordErrorIncident(
          'LIVE',
          `exec:${candidate.symbol}:${candidate.barOpenTime}`,
          candidate.symbol,
          candidate.side,
          'Order execution error',
          result.reason,
          alerts,
          postNow,
        );
        if (lock.consecutiveExecErrors >= MAX_CONSECUTIVE_EXEC_ERRORS) {
          this.engageLock(
            'LIVE',
            `${lock.consecutiveExecErrors} consecutive order execution errors: ${result.reason}`,
            alerts,
            postNow,
          );
        }
      }
    } finally {
      this.inFlight = false;
    }
  }

  private applyLiveReconcile(
    rec: LiveReconcileOutput,
    alerts: BotAlertDocument[],
    newLiveTrades: BotClosedTrade[],
    now: number,
  ): void {
    if (rec.recoveryIncomplete) {
      this.startupRecovered = false;
    }
    if (!rec.degradedOutage) {
      if (!rec.authHardLock) {
        this.liveAuthBlocked = false;
        this.liveAuthRetryAfter = 0;
      }
      if (this.liveLedger.startingUsdt <= 0 && rec.walletUsdt > 0) {
        this.liveLedger.startingUsdt = rec.walletUsdt;
      }
      this.liveLedger.walletUsdt = rec.walletUsdt;
      this.liveLedger.freeMarginUsdt = rec.freeMarginUsdt;
      this.liveLedger.lockedMarginUsdt = rec.lockedMarginUsdt;
      this.liveLedger.unrealizedPnlUsdt = rec.unrealizedPnlUsdt;
      this.liveLedger.open = Object.fromEntries(rec.openPositions.map((p) => [p.symbol, p]));
      this.liveLedger.lastBalanceSyncAt = now;
    }
    if (rec.authHardLock) {
      this.liveAuthBlocked = true;
      this.liveAuthRetryAfter = now + AUTH_RETRY_BACKOFF_MS;
    }
    for (const tr of rec.closedTrades) {
      if (!this.liveTrades.some((existing) => existing.tradeId === tr.tradeId)) {
        this.liveTrades.push(tr);
        newLiveTrades.push(tr);
        this.liveResultsDirty = true;
        this.emitTradeClosed('LIVE', tr, alerts, now);
      }
    }
    for (const err of rec.errors) {
      this.recordErrorIncident('LIVE', err.key, err.symbol, null, err.title, err.detail, alerts, now);
    }
    if (rec.lockReason && !this.locks.LIVE.locked) {
      this.engageLock('LIVE', rec.lockReason, alerts, now);
    }
  }

  /** Recomputes cached read-only health status for the active mode without engaging locks or emitting alerts. */
  private refreshHealthStatus(): void {
    const mode = this.botSettings.mode;
    const lock = this.locks[mode];
    const modeTrades = mode === 'DEMO' ? this.demoTrades : this.liveTrades;
    const strategy = this.effectiveStrategy();
    const baseline = resolveBotHealthBaseline({
      atrMult: strategy.atrMult,
      rr: strategy.rr,
      capMode: brktCapModeOf(strategy),
      minConfidence: strategy.minConfidence,
      volCoins: strategy.volCoins,
      spikeCoins: strategy.spikeCoins,
    });
    const botSamples: HealthTradeSample[] = modeTrades
      .filter((t) => botTradeMatchesPreset(t, strategy))
      .map((t) => ({
        closedAt: t.time,
        won: t.won,
        netR: t.r,
        fundingR: t.fundingR,
      }));
    const health = evaluateBotHealthLock({
      lockEnabled: this.botSettings.lockOnFailingHealth,
      syncStrategy: this.botSettings.syncStrategy,
      botTrades: botSamples,
      paperForwardTrades: this.paperForwardSamples(),
      baseline,
      dismissedBotTrades: lock.healthDismissedBotTrades,
      dismissedPaperTrades: lock.healthDismissedPaperTrades,
      dismissedBotClosedAt: lock.healthDismissedBotClosedAt,
      dismissedPaperClosedAt: lock.healthDismissedPaperClosedAt,
    });
    this.lastHealthStatus = health.status;
  }

  private paperForwardSamples(): HealthTradeSample[] {
    const strategy = this.effectiveStrategy();
    return this.paperTrades
      .filter(
        (t) =>
          (t.strategyVersion ?? 1) === BRKT_STRATEGY_VERSION &&
          t.closedAt !== null &&
          !t.shadow &&
          t.pick.kind !== 'watched' &&
          brktTradeMatchesPreset(t, strategy),
      )
      .map((t) => ({
        closedAt: t.closedAt!,
        won: Boolean(t.won),
        netR: brktNetR(t),
        fundingR: t.fundingR,
      }));
  }

  private evaluatePostCloseLocks(mode: BotMode, alerts: BotAlertDocument[], now: number): void {
    const lock = this.locks[mode];
    const modeTrades = mode === 'DEMO' ? this.demoTrades : this.liveTrades;
    const strategy = this.effectiveStrategy();
    const baseline = resolveBotHealthBaseline({
      atrMult: strategy.atrMult,
      rr: strategy.rr,
      capMode: brktCapModeOf(strategy),
      minConfidence: strategy.minConfidence,
      volCoins: strategy.volCoins,
      spikeCoins: strategy.spikeCoins,
    });

    const presetTrades = modeTrades.filter((t) => botTradeMatchesPreset(t, strategy));
    const botSamples: HealthTradeSample[] = presetTrades.map((t) => ({
      closedAt: t.time,
      won: t.won,
      netR: t.r,
      fundingR: t.fundingR,
    }));
    const health = evaluateBotHealthLock({
      lockEnabled: this.botSettings.lockOnFailingHealth,
      syncStrategy: this.botSettings.syncStrategy,
      botTrades: botSamples,
      paperForwardTrades: this.paperForwardSamples(),
      baseline,
      dismissedBotTrades: lock.healthDismissedBotTrades,
      dismissedPaperTrades: lock.healthDismissedPaperTrades,
      dismissedBotClosedAt: lock.healthDismissedBotClosedAt,
      dismissedPaperClosedAt: lock.healthDismissedPaperClosedAt,
    });

    if (mode === this.botSettings.mode) {
      this.lastHealthStatus = health.status;
    }

    if (!lock.locked && health.shouldLock && health.reason) {
      this.engageLock(mode, health.reason, alerts, now);
      return;
    }

    const blowup = evaluateBlowupLock({
      trades: modeTrades.map((t) => ({
        closedAt: t.time,
        tradeR: t.r,
        netUsdt: t.netUsdt,
        plannedRiskUsdt: t.plannedRiskUsdt,
      })),
      now,
      dismissedAt: lock.blowupDismissedAt,
    });
    if (!lock.locked && blowup.shouldLock && blowup.reason) {
      this.engageLock(mode, blowup.reason, alerts, now);
    }
  }

  private engageLock(mode: BotMode, reason: string, alerts: BotAlertDocument[], now: number): void {
    const lock = this.locks[mode];
    lock.locked = true;
    lock.reason = reason;
    lock.at = now;
    this.log(`[${mode}] Bot locked: ${reason}`);
    this.addEvent(
      mode,
      'CRITICAL',
      null,
      null,
      `${mode === 'LIVE' ? 'Live' : 'Demo'} Bot locked`,
      reason,
      now,
    );
    alerts.push(
      this.makeAlert({
        mode,
        type: 'CRITICAL',
        symbol: null,
        side: null,
        title: `${mode === 'LIVE' ? 'Live' : 'Demo'} Bot locked`,
        body: reason,
        tradeId: null,
        r: null,
        netUsdt: null,
        now,
      }),
    );
  }

  private emitFilled(mode: BotMode, pos: BotOpenPosition, alerts: BotAlertDocument[], now: number): void {
    const label = mode === 'LIVE' ? 'Live Bot' : 'Demo Bot';
    const title = `${label}: ${pos.symbol} ${pos.side.toLowerCase()} filled`;
    const body = `Fill ${pos.fillPrice.toFixed(pos.decimals)}, SL ${pos.stopLoss.toFixed(pos.decimals)}, TP ${pos.takeProfit.toFixed(pos.decimals)} (${pos.leverage}x)`;
    this.addEvent(mode, 'FILLED', pos.symbol, pos.side, title, body, now);
    if (this.channelAllowed(mode, 'FILLED')) {
      alerts.push(
        this.makeAlert({
          mode,
          type: 'FILLED',
          symbol: pos.symbol,
          side: pos.side,
          title,
          body,
          tradeId: pos.tradeId,
          r: null,
          netUsdt: null,
          now,
        }),
      );
    }
  }

  private emitTradeClosed(
    mode: BotMode,
    trade: BotClosedTrade,
    alerts: BotAlertDocument[],
    now: number,
  ): void {
    const type: BotAlertType = trade.exitWon ? 'TAKE_PROFIT' : 'STOP_LOSS';
    const label = mode === 'LIVE' ? 'Live Bot' : 'Demo Bot';
    const outcome = (() => {
      switch (trade.exitReason) {
        case 'MANUAL_CLOSE':
          return 'manual close';
        case 'PARTIAL_TP_SL':
          return 'partial TP + SL';
        case 'EMERGENCY_CLOSE':
          return 'emergency close';
        case 'LIQUIDATION':
          return 'liquidated';
        case 'ADL':
          return 'auto-deleveraged';
        case 'SETTLEMENT':
          return 'settled';
        case 'TAKE_PROFIT':
          return 'take profit hit';
        case 'STOP_LOSS':
        default:
          return trade.exitWon ? 'take profit hit' : 'stop loss hit';
      }
    })();
    const rSign = trade.r >= 0 ? '+' : '';
    const uSign = trade.netUsdt >= 0 ? '+' : '';
    const title = `${label}: ${trade.symbol} ${outcome}`;
    const body = `${rSign}${trade.r.toFixed(2)}R (${uSign}${trade.netUsdt.toFixed(2)} USDT net)`;
    this.addEvent(mode, type, trade.symbol, trade.side, title, body, now);
    if (this.channelAllowed(mode, type)) {
      alerts.push(
        this.makeAlert({
          mode,
          type,
          symbol: trade.symbol,
          side: trade.side,
          title,
          body,
          tradeId: trade.tradeId,
          r: trade.r,
          netUsdt: trade.netUsdt,
          now,
        }),
      );
    }
  }

  private checkResultsMidnightRollover(now: number): void {
    const today = startOfDay(now);
    if (this.lastResultsDay !== 0 && today !== this.lastResultsDay) {
      if (this.demoTrades.length > 0 || this.skips.some((s) => s.mode === 'DEMO')) {
        this.demoResultsDirty = true;
      }
      if (this.liveTrades.length > 0 || this.skips.some((s) => s.mode === 'LIVE')) {
        this.liveResultsDirty = true;
      }
    }
    this.lastResultsDay = today;
  }

  private appendSkipRecord(
    mode: BotMode,
    symbol: string,
    side: BotSignalCandidate['side'],
    barOpenTime: number,
    detail: string,
    now: number,
  ): void {
    this.skips = pushBoundedSkips(
      this.skips,
      { time: now, mode, symbol, side, barOpenTime, reason: detail },
      MAX_TRACKED_IDS,
    );
    if (mode === 'DEMO') this.demoResultsDirty = true;
    else this.liveResultsDirty = true;
  }

  private recordSkip(
    mode: BotMode,
    symbol: string,
    side: BotSignalCandidate['side'],
    barOpenTime: number,
    detail: string,
    alerts: BotAlertDocument[],
    now: number,
  ): void {
    this.appendSkipRecord(mode, symbol, side, barOpenTime, detail, now);
    const title = `${mode === 'LIVE' ? 'Live' : 'Demo'} Bot skipped ${symbol}`;
    this.addEvent(mode, 'SKIPPED', symbol, side, title, detail, now);
    if (this.channelAllowed(mode, 'SKIPPED')) {
      alerts.push(
        this.makeAlert({
          mode,
          type: 'SKIPPED',
          symbol,
          side,
          title,
          body: detail,
          tradeId: null,
          r: null,
          netUsdt: null,
          now,
        }),
      );
    }
  }

  private recordErrorIncident(
    mode: BotMode,
    incidentKey: string,
    symbol: string | null,
    side: BotSignalCandidate['side'] | null,
    title: string,
    detail: string,
    alerts: BotAlertDocument[],
    now: number,
  ): boolean {
    const key = `${mode}:${incidentKey}`;
    if (this.notifiedIncidents.includes(key)) return false;
    this.notifiedIncidents = pushBounded(this.notifiedIncidents, key, MAX_NOTIFIED_INCIDENTS);
    this.addEvent(mode, 'ERROR', symbol, side, title, detail, now);
    if (this.channelAllowed(mode, 'ERROR')) {
      alerts.push(
        this.makeAlert({
          mode,
          type: 'ERROR',
          symbol,
          side,
          title: `${mode === 'LIVE' ? 'Live' : 'Demo'} Bot: ${title}`,
          body: detail,
          tradeId: null,
          r: null,
          netUsdt: null,
          now,
        }),
      );
    }
    return true;
  }

  private channelAllowed(_mode: BotMode, type: BotAlertType): boolean {
    if (type === 'CRITICAL' || type === 'TEST') return true;
    const n = this.botSettings.notifications;
    if (!n.enabled) return false;
    switch (type) {
      case 'ERROR':
      case 'RECOVERED':
        return n.errors;
      case 'FILLED':
        return n.filled;
      case 'TAKE_PROFIT':
        return n.takeProfit;
      case 'STOP_LOSS':
        return n.stopLoss;
      case 'SKIPPED':
      case 'WATCH':
        return n.skipped;
    }
  }

  private addEvent(
    mode: BotMode,
    type: BotAlertType,
    symbol: string | null,
    side: BotSignalCandidate['side'] | null,
    title: string,
    detail: string,
    now: number,
  ): void {
    const id = `evt-${String(++this.eventNumber).padStart(6, '0')}`;
    this.recentEvents = pushBounded(
      this.recentEvents,
      { id, time: now, mode, type, symbol, side, title, detail },
      MAX_RECENT_EVENTS,
    );
  }

  private makeAlert(input: {
    mode: BotMode;
    type: BotAlertType;
    symbol: string | null;
    side: BotSignalCandidate['side'] | null;
    title: string;
    body: string;
    tradeId: string | null;
    r: number | null;
    netUsdt: number | null;
    now: number;
  }): BotAlertDocument {
    const number = ++this.alertNumber;
    const isCritical = input.type === 'CRITICAL';
    const silent = !isCritical && input.mode === 'DEMO' && this.botSettings.notifications.silentDemo;
    return {
      id: String(number).padStart(8, '0'),
      number,
      mode: input.mode,
      type: input.type,
      time: input.now,
      keepUntil: input.now + ALERT_KEEP_MS,
      symbol: input.symbol,
      side: input.side,
      title: input.title,
      body: input.body,
      silent,
      tradeId: input.tradeId,
      r: input.r,
      netUsdt: input.netUsdt,
    };
  }

  private buildAccountSummary(mode: BotMode): BotAccountSummary {
    const strategy = this.effectiveStrategy();
    const capMode = brktCapModeOf(strategy);
    const open = mode === 'DEMO' ? this.demo.openPositions() : Object.values(this.liveLedger.open);
    const walletUsdt = mode === 'DEMO' ? this.demo.realizedBalance : this.liveLedger.walletUsdt;
    const lockedMarginUsdt =
      mode === 'DEMO' ? this.demo.lockedMarginUsdt() : this.liveLedger.lockedMarginUsdt;
    const unrealizedPnlUsdt =
      mode === 'DEMO' ? this.demo.unrealizedPnlUsdt() : this.liveLedger.unrealizedPnlUsdt;
    const freeMarginUsdt = mode === 'DEMO' ? this.demo.freeMarginUsdt() : this.liveLedger.freeMarginUsdt;
    const startingUsdt = mode === 'DEMO' ? this.demo.startingUsdt : this.liveLedger.startingUsdt;

    const riskCalc = computeEffectiveRisk({
      riskMode: this.botSettings.riskMode,
      riskPct: this.botSettings.riskPct,
      fixedRiskUsdt: this.botSettings.fixedRiskUsdt,
      realizedBalance: walletUsdt,
      tierMult: 1,
      serverMaxRiskUsd: this.env.maxRiskUsd,
    });
    const compat = assessLeverageCompatibility({
      effectiveRisk: riskCalc.effectiveRisk,
      realizedBalance: walletUsdt,
      leverage: this.botSettings.leverage,
      capMode,
    });
    const runwayR = riskCalc.effectiveRisk > 0 ? Math.floor(walletUsdt / riskCalc.effectiveRisk) : 0;

    return {
      walletUsdt: round2(walletUsdt),
      freeMarginUsdt: round2(freeMarginUsdt),
      lockedMarginUsdt: round2(lockedMarginUsdt),
      unrealizedPnlUsdt: round2(unrealizedPnlUsdt),
      startingUsdt: round2(startingUsdt),
      current1RUsdt: round2(riskCalc.effectiveRisk),
      floored: riskCalc.floored,
      effectiveRiskShare: round4(riskCalc.effectiveRiskShare),
      runwayR,
      peakMarginPct: round2(compat.peakMarginPct),
      openCount: open.length,
      openLongCount: open.filter((p) => p.side === 'LONG').length,
      openShortCount: open.filter((p) => p.side === 'SHORT').length,
      ...(mode === 'DEMO' ? { demoEpoch: this.demo.epoch } : {}),
    };
  }

  private strategySummaryText(): string {
    const s = this.effectiveStrategy();
    const cap = brktCapModeOf(s);
    const capLabel =
      cap === 'cap3s' ? '3L+3S' : cap === 'cap5' ? 'max 5' : cap === 'cap3' ? 'max 3' : 'unlimited';
    const conf = s.minConfidence === 'LOW' ? 'All' : s.minConfidence === 'MED' ? 'Med+' : 'High';
    const sizing = s.confidenceSizing ? 'scaled' : 'flat';
    return `${s.atrMult}x / ${s.rr}R, ${conf} ${sizing}, ${s.volCoins}+${s.spikeCoins}, ${capLabel}`;
  }

  private buildStatus(now: number): BotStatusDocument {
    const mode = this.botSettings.mode;
    const lock = this.locks[mode];
    const openPositions = mode === 'DEMO' ? this.demo.openPositions() : Object.values(this.liveLedger.open);
    return {
      updatedAt: now,
      mode,
      enabled: this.botSettings.enabled,
      locked: lock.locked,
      lockReason: lock.reason,
      lockAt: lock.at,
      hasLiveKeys: this.hasLiveKeys,
      startupRecovered: this.startupRecovered,
      serverMaxRiskUsd: this.env.maxRiskUsd,
      healthStatus: this.lastHealthStatus,
      strategySummary: this.strategySummaryText(),
      syncStrategy: this.botSettings.syncStrategy,
      demo: this.buildAccountSummary('DEMO'),
      live: this.buildAccountSummary('LIVE'),
      openPositions,
      recentEvents: [...this.recentEvents].reverse(),
    };
  }

  private buildMemory(): BotMemoryState {
    return {
      alertNumber: this.alertNumber,
      eventNumber: this.eventNumber,
      demo: this.demo.snapshot(),
      live: structuredClone(this.liveLedger),
      locks: structuredClone(this.locks),
      handledActionIds: [...this.handledActionIds],
      handledEntryKeys: [...this.handledEntryKeys],
      skips: [...this.skips],
      recentEvents: [...this.recentEvents],
      unsentAlerts: [...this.unsentAlerts],
      notifiedIncidents: [...this.notifiedIncidents],
    };
  }

  private buildFingerprint(status: BotStatusDocument): string {
    const { updatedAt: _ignoredUpdatedAt, ...stableStatus } = status;
    return JSON.stringify({
      status: stableStatus,
      alertNumber: this.alertNumber,
      eventNumber: this.eventNumber,
      handledActionCount: this.handledActionIds.length,
      handledEntryCount: this.handledEntryKeys.length,
      unsentAlertCount: this.unsentAlerts.length,
    });
  }

  private async persistAndNotify(
    newAlerts: BotAlertDocument[],
    now: number,
    newDemoTrades: BotClosedTrade[] = [],
    newLiveTrades: BotClosedTrade[] = [],
    clearDemoTrades = false,
    forceSave = false,
  ): Promise<void> {
    this.demoTrades = this.demoTrades.filter((t) => t.time > now - BOT_KEEP_TRADES_MS);
    this.liveTrades = this.liveTrades.filter((t) => t.time > now - BOT_KEEP_TRADES_MS);
    if (newDemoTrades.length > 0) {
      this.pendingDemoTrades.push(...newDemoTrades);
    }
    if (newLiveTrades.length > 0) {
      this.pendingLiveTrades.push(...newLiveTrades);
    }
    if (newAlerts.length > 0) {
      this.pendingAlerts.push(...newAlerts);
      this.unsentAlerts = [...this.unsentAlerts, ...newAlerts].filter((a) => a.keepUntil > now);
    }
    if (clearDemoTrades) {
      this.pendingClearDemoTrades = true;
    }

    const strategy = this.effectiveStrategy();
    const status = this.buildStatus(now);
    this.lastStatus = status;

    const fingerprint = this.buildFingerprint(status);
    const hasPendingWrites =
      this.pendingDemoTrades.length > 0 ||
      this.pendingLiveTrades.length > 0 ||
      this.pendingAlerts.length > 0 ||
      this.pendingClearDemoTrades ||
      this.demoResultsDirty ||
      this.liveResultsDirty;
    const hasOpenPositions = this.allOpenSymbols().length > 0;
    const heartbeatMs =
      this.botSettings.enabled || hasOpenPositions ? ACTIVE_IDLE_HEARTBEAT_MS : OFF_IDLE_HEARTBEAT_MS;
    const shouldWrite =
      forceSave ||
      hasPendingWrites ||
      fingerprint !== this.lastSavedFingerprint ||
      now - this.lastSavedAt >= heartbeatMs;

    if (!shouldWrite) {
      await this.flushUnsentAlerts(now);
      return;
    }

    const demoResults = this.demoResultsDirty
      ? summarizeBotResults({
          mode: 'DEMO',
          trades: this.demoTrades,
          skips: this.skips,
          paperTrades: this.paperTrades,
          strategy,
          now,
        })
      : null;
    const liveResults = this.liveResultsDirty
      ? summarizeBotResults({
          mode: 'LIVE',
          trades: this.liveTrades,
          skips: this.skips,
          paperTrades: this.paperTrades,
          strategy,
          now,
        })
      : null;

    const changes: BotPersistenceChanges = {
      status,
      demoResults,
      liveResults,
      demoTrades: [...this.pendingDemoTrades],
      liveTrades: [...this.pendingLiveTrades],
      alerts: [...this.pendingAlerts],
      memory: this.buildMemory(),
      ...(this.pendingClearDemoTrades ? { clearDemoTrades: true } : {}),
    };

    try {
      await this.store.save(changes);
      this.pendingDemoTrades = [];
      this.pendingLiveTrades = [];
      this.pendingAlerts = [];
      this.pendingClearDemoTrades = false;
      this.demoResultsDirty = false;
      this.liveResultsDirty = false;
      this.lastSavedFingerprint = fingerprint;
      this.lastSavedAt = now;
    } catch (error) {
      this.log(`Bot Firestore save failed (buffered for retry): ${messageOf(error)}`);
      return;
    }

    await this.flushUnsentAlerts(now);
  }

  private async flushUnsentAlerts(now: number): Promise<void> {
    this.unsentAlerts = this.unsentAlerts.filter((a) => a.keepUntil > now);
    if (this.unsentAlerts.length === 0 || !this.sendAlerts) return;
    try {
      await this.sendAlerts(this.unsentAlerts);
      this.unsentAlerts = [];
    } catch (error) {
      this.log(`Bot push alert failed: ${messageOf(error)}`);
      return;
    }
    // Persist cleared unsentAlerts immediately so a restart before the next reconcile never re-sends them.
    if (!this.lastStatus) return;
    try {
      const status = this.buildStatus(now);
      this.lastStatus = status;
      await this.store.save({
        status,
        demoResults: null,
        liveResults: null,
        demoTrades: [],
        liveTrades: [],
        alerts: [],
        memory: this.buildMemory(),
      });
      this.lastSavedFingerprint = this.buildFingerprint(status);
      this.lastSavedAt = now;
    } catch (error) {
      this.log(`Bot post-alert memory save failed (will retry): ${messageOf(error)}`);
    }
  }
}

const messageOf = (error: unknown): string => (error instanceof Error ? error.message : String(error));
