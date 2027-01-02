import assert from 'node:assert/strict';
import { test } from 'node:test';
import { BrktBot, type LiveBotExecutor } from '../src/bot/bot.ts';
import type { BotSignalCandidate } from '../src/bot/demo-engine.ts';
import { LotRulesCache } from '../src/bot/lot-rules.ts';
import { DEFAULT_BRKT_BOT_SETTINGS, type BotEnvConfig, type BrktBotSettings } from '../src/bot/settings.ts';
import type { BotPersistenceChanges, BotSavedState, BotStore } from '../src/bot/store.ts';
import { summarizeBotResults } from '../src/bot/summary.ts';
import type {
  BotActionRequest,
  BotAlertDocument,
  BotClosedTrade,
  BotOpenPosition,
} from '../src/bot/types.ts';
import { DEFAULT_BRKT_SETTINGS } from '../src/brkt/settings.ts';
import { BRKT_STRATEGY_VERSION, type BrktTradeRecord } from '../src/brkt/trades.ts';
import { BrktWatcher } from '../src/brkt/watcher.ts';
import type { SavedScan } from '../src/run/watcher.ts';
import type { Candle } from '../src/strategy/candles.ts';

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const BASE = Date.UTC(2026, 11, 20, 12, 0, 0);

const DEMO_ENV: BotEnvConfig = {
  mainnetApiKey: null,
  mainnetApiSecret: null,
  demoApiKey: null,
  demoApiSecret: null,
  maxRiskUsd: 10,
};

class FakeBotStore implements BotStore {
  saved: BotSavedState = { memory: null, demoTrades: [], liveTrades: [] };
  writes: BotPersistenceChanges[] = [];
  onSettings: (settings: BrktBotSettings) => void = () => {};
  onAction: (action: BotActionRequest) => void = () => {};
  leaseOwner: string | null = null;
  leaseUntil = 0;

  async load(): Promise<BotSavedState> {
    return structuredClone(this.saved);
  }
  watchSettings(changed: (settings: BrktBotSettings) => void): void {
    this.onSettings = changed;
  }
  watchActions(onAction: (action: BotActionRequest) => void): void {
    this.onAction = onAction;
  }
  async save(changes: BotPersistenceChanges): Promise<void> {
    this.writes.push(structuredClone(changes));
    this.saved.memory = structuredClone(changes.memory);
    if (changes.clearDemoTrades) this.saved.demoTrades = [];
    this.saved.demoTrades.push(...changes.demoTrades);
    this.saved.liveTrades.push(...changes.liveTrades);
  }
  async deleteOld(): Promise<void> {}
  async acquireOrRenewLease(ownerId: string, now: number, ttlMs: number) {
    if (!this.leaseOwner || this.leaseOwner === ownerId || this.leaseUntil <= now) {
      this.leaseOwner = ownerId;
      this.leaseUntil = now + ttlMs;
      return { acquired: true, leaseUntil: this.leaseUntil, holder: ownerId };
    }
    return { acquired: false, leaseUntil: this.leaseUntil, holder: this.leaseOwner };
  }
  async releaseLease(ownerId: string): Promise<void> {
    if (this.leaseOwner === ownerId) {
      this.leaseOwner = null;
      this.leaseUntil = 0;
    }
  }
}

function makeCandidate(overrides: Partial<BotSignalCandidate> = {}): BotSignalCandidate {
  return {
    symbol: 'ARCUSDT',
    side: 'LONG',
    rank: 1,
    pickKind: 'volatile',
    barOpenTime: BASE - HOUR,
    barCloseTime: BASE - 1,
    openedAt: BASE,
    entryPrice: 1.0,
    stopLoss: 0.9,
    takeProfit: 1.2,
    slPct: 0.1,
    tpPct: 0.2,
    atrMult: 3,
    rr: 2,
    livePrice: 1.0,
    decimals: 4,
    tick: 0.0001,
    confidence: {
      score: 4,
      tier: 'HIGH',
      pct: 80,
      checks: {
        isShort: false,
        slUncapped: true,
        decisiveBreak: true,
        highLiquidity: true,
        retailTrapped: true,
      },
      inputs: {
        isShort: false,
        overshootAtr: 0.8,
        rawSlPct: 0.1,
        yestQuoteVolume: 150_000_000,
        bodyRatio: 0.8,
        rank: 1,
        globAcc: 0.85,
      },
    },
    brkt3: {
      oiChange12h: 0.04,
      oiPassed: true,
      takerBuyRatio: 0.58,
      takerPassed: true,
      vol50Passed: true,
      ruleCPassed: true,
    },
    tierMult: 1,
    ...overrides,
  };
}

function seededLots(): LotRulesCache {
  const lots = new LotRulesCache(async () => []);
  lots.seed({
    ARCUSDT: {
      marketLot: { stepSize: 0.1, minQty: 0.1, maxQty: 100_000 },
      limitLot: { stepSize: 0.1, minQty: 0.1, maxQty: 100_000 },
      minNotional: 5,
    },
    ENAUSDT: {
      marketLot: { stepSize: 0.1, minQty: 0.1, maxQty: 100_000 },
      limitLot: { stepSize: 0.1, minQty: 0.1, maxQty: 100_000 },
      minNotional: 5,
    },
    WIFUSDT: {
      marketLot: { stepSize: 0.1, minQty: 0.1, maxQty: 100_000 },
      limitLot: { stepSize: 0.1, minQty: 0.1, maxQty: 100_000 },
      minNotional: 5,
    },
  });
  return lots;
}

test('BrktBot executes in rank order, skips stale/drifted bars, handles offline-safe actions, and resets demo', async () => {
  const store = new FakeBotStore();
  const pushed: BotAlertDocument[] = [];
  let now = BASE + 3_000;
  const bot = new BrktBot({
    store,
    env: DEMO_ENV,
    sendAlerts: async (alerts) => void pushed.push(...alerts),
    now: () => now,
    lotRules: seededLots(),
    fetchFunding: async () => [],
    reconcileIntervalMs: 0,
  });

  await bot.start(DEFAULT_BRKT_SETTINGS);
  store.onSettings({
    ...DEFAULT_BRKT_BOT_SETTINGS,
    enabled: true,
    mode: 'DEMO',
    syncStrategy: false,
    custom: { ...DEFAULT_BRKT_BOT_SETTINGS.custom, maxOpen: 3, maxPerSide: 0 },
  });
  await bot.enqueue(async () => {});
  assert.equal(bot.shouldMutePaperAlerts(), true);

  // Feed 3 candidates out of rank order + 1 drifted candidate; rank 1 & 2 fill, drifted skips cleanly.
  await bot.onBarSignals({
    candidates: [
      makeCandidate({ symbol: 'WIFUSDT', rank: 3, livePrice: 1.03 }), // 3% drift > 1% max -> skip
      makeCandidate({ symbol: 'ENAUSDT', rank: 2 }),
      makeCandidate({ symbol: 'ARCUSDT', rank: 1 }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });

  const status = bot.currentStatus()!;
  assert.deepEqual(
    status.openPositions.map((p) => p.symbol),
    ['ARCUSDT', 'ENAUSDT'],
  );
  // Demo non-critical pushes are silent when silentDemo = true.
  assert.ok(pushed.some((a) => a.type === 'FILLED' && a.silent === true));
  assert.ok(pushed.some((a) => a.type === 'SKIPPED' && a.symbol === 'WIFUSDT'));

  // Stale CLOSE_POSITION (tapped offline 10 minutes before serverTimestamp) must be rejected.
  const arcPos = status.openPositions.find((p) => p.symbol === 'ARCUSDT')!;
  const staleClosed = await bot.handleAction(
    {
      requestId: 'req-stale',
      action: 'CLOSE_POSITION',
      mode: 'DEMO',
      symbol: 'ARCUSDT',
      tradeId: arcPos.tradeId,
      statusObservedAt: status.updatedAt,
      at: status.updatedAt + 10 * 60_000,
    },
    status.updatedAt + 10 * 60_000 + 500,
  );
  assert.equal(staleClosed, false);
  assert.equal(bot.currentStatus()!.openPositions.length, 2);

  // Fresh CLOSE_POSITION closes ARCUSDT and dedupes duplicate requestId.
  const freshNow = status.updatedAt + 60_000;
  const freshClosed = await bot.handleAction(
    {
      requestId: 'req-fresh',
      action: 'CLOSE_POSITION',
      mode: 'DEMO',
      symbol: 'ARCUSDT',
      tradeId: arcPos.tradeId,
      statusObservedAt: status.updatedAt,
      at: freshNow,
    },
    freshNow + 500,
  );
  assert.equal(freshClosed, true);
  assert.equal(bot.currentStatus()!.openPositions.length, 1);
  const replay = await bot.handleAction(
    {
      requestId: 'req-fresh',
      action: 'CLOSE_POSITION',
      mode: 'DEMO',
      symbol: 'ARCUSDT',
      tradeId: arcPos.tradeId,
      statusObservedAt: status.updatedAt,
      at: freshNow,
    },
    freshNow + 1000,
  );
  assert.equal(replay, false);

  // RESET_DEMO clears Demo ledger and increments epoch.
  const didReset = await bot.handleAction(
    {
      requestId: 'req-reset',
      action: 'RESET_DEMO',
      mode: 'DEMO',
      expectedDemoEpoch: 1,
      statusObservedAt: bot.currentStatus()!.updatedAt,
      at: freshNow + 2000,
    },
    freshNow + 2500,
  );
  assert.equal(didReset, true);
  assert.equal(bot.currentStatus()!.demo.demoEpoch, 2);
  assert.equal(bot.currentStatus()!.openPositions.length, 0);
  assert.equal(store.writes.at(-1)!.clearDemoTrades, true);

  await bot.stop();
});

test('BrktBot blowup lock (-5R/24h) emits loud CRITICAL even when notifications disabled, and UNLOCK watermark prevents re-lock', async () => {
  const store = new FakeBotStore();
  const pushed: BotAlertDocument[] = [];
  let now = BASE + 3_000;
  const bot = new BrktBot({
    store,
    env: DEMO_ENV,
    sendAlerts: async (alerts) => void pushed.push(...alerts),
    now: () => now,
    lotRules: seededLots(),
    fetchFunding: async () => [],
    reconcileIntervalMs: 0,
  });

  await bot.start(DEFAULT_BRKT_SETTINGS);
  store.onSettings({
    ...DEFAULT_BRKT_BOT_SETTINGS,
    enabled: true,
    mode: 'DEMO',
    notifications: {
      ...DEFAULT_BRKT_BOT_SETTINGS.notifications,
      enabled: false,
      silentDemo: true,
    },
  });
  await bot.enqueue(async () => {});

  // Take 5 consecutive stop-losses inside 6 hours -> triggers -5R/24h blowup lock.
  for (let i = 0; i < 5; i++) {
    const barOpen = BASE + i * HOUR;
    now = barOpen + HOUR + 3_000;
    await bot.onBarSignals({
      candidates: [
        makeCandidate({
          symbol: 'ARCUSDT',
          barOpenTime: barOpen,
          barCloseTime: barOpen + HOUR - 1,
          openedAt: barOpen + HOUR,
        }),
      ],
      barUpdates: [],
      paperTrades: [],
      now,
    });
    const stopBar: Candle = {
      openTime: barOpen + HOUR,
      open: 1.0,
      high: 1.02,
      low: 0.88,
      close: 0.89,
      closeTime: barOpen + 2 * HOUR - 1,
      quoteVolume: 1_000_000,
    };
    now = barOpen + 2 * HOUR + 3_000;
    await bot.onBarSignals({
      candidates: [],
      barUpdates: [
        {
          symbol: 'ARCUSDT',
          closedBars: [stopBar],
          liveBar: null,
          markPrice: 0.89,
          decimals: 4,
          tick: 0.0001,
        },
      ],
      paperTrades: [],
      now,
    });
  }

  const lockedStatus = bot.currentStatus()!;
  assert.equal(lockedStatus.locked, true);
  assert.match(lockedStatus.lockReason ?? '', /24h realized loss/);
  assert.equal(bot.shouldMutePaperAlerts(), false, 'Paper alerts auto-resume while Bot is locked');
  // CRITICAL alert bypasses notifications.enabled=false and silentDemo=true.
  const crit = pushed.find((a) => a.type === 'CRITICAL');
  assert.ok(crit);
  assert.equal(crit.silent, false);

  // Unlocking records blowupLockDismissedAt so the next reconcile does NOT immediately re-lock.
  const unlocked = await bot.handleAction(
    {
      requestId: 'req-unlock',
      action: 'UNLOCK',
      mode: 'DEMO',
      expectedLockAt: lockedStatus.lockAt!,
      statusObservedAt: lockedStatus.updatedAt,
      at: now + 5_000,
    },
    now + 6_000,
  );
  assert.equal(unlocked, true);
  assert.equal(bot.currentStatus()!.locked, false);

  await bot.reconcile(now + 35_000);
  assert.equal(bot.currentStatus()!.locked, false);
  await bot.stop();
});

test('BrktWatcher botOverlay loads extra coins when Sync=Off, evaluates independently of Paper, and excludes watched coins', async (t) => {
  const day = Date.UTC(2026, 11, 20);
  const now = day + 12 * HOUR + 3_000;

  // Build 30 closed 1h bars ending on scan.day where bar 29 breaks out above prior 24h high cleanly.
  const startBar = now - 3_000 - 30 * HOUR;
  const makeH1 = (breakout: boolean): Candle[] =>
    Array.from({ length: 30 }, (_, i) => {
      const openTime = startBar + i * HOUR;
      const close = breakout && i === 29 ? 1.15 : 1.0;
      const high = breakout && i === 29 ? 1.16 : 1.02;
      return {
        openTime,
        open: 1.0,
        high,
        low: 0.98,
        close,
        closeTime: openTime + HOUR - 1,
        quoteVolume: 5_000_000,
        takerBuyQuoteVolume: breakout && i === 29 ? 3_500_000 : 2_500_000, // 70% taker buy
      };
    });

  const makeD1 = (): Candle[] =>
    Array.from({ length: 35 }, (_, i) => {
      const openTime = day - (35 - i) * DAY;
      return {
        openTime,
        open: 1.0,
        high: 1.05,
        low: 0.95,
        close: 1.0,
        closeTime: openTime + DAY - 1,
        quoteVolume: 120_000_000,
      };
    });

  t.mock.method(globalThis, 'fetch', async (url: string) => {
    const u = String(url);
    if (u.includes('interval=1d')) {
      return new Response(
        JSON.stringify(
          makeD1().map((c) => [
            c.openTime,
            String(c.open),
            String(c.high),
            String(c.low),
            String(c.close),
            '0',
            c.closeTime,
            String(c.quoteVolume),
            0,
            '0',
            '0',
          ]),
        ),
      );
    }
    if (u.includes('interval=1h')) {
      const isBreakout = u.includes('BOTEXTRAUSDT') || u.includes('WATCHEDUSDT') || u.includes('COIN1USDT');
      return new Response(
        JSON.stringify(
          makeH1(isBreakout).map((c) => [
            c.openTime,
            String(c.open),
            String(c.high),
            String(c.low),
            String(c.close),
            '0',
            c.closeTime,
            String(c.quoteVolume),
            0,
            '0',
            String(c.takerBuyQuoteVolume ?? 0),
          ]),
        ),
      );
    }
    if (u.includes('premiumIndex') || u.includes('fundingInfo')) {
      return new Response('[]');
    }
    return new Response('[]');
  });

  const savedScan: SavedScan = {
    scan: {
      time: day + 30_000,
      day,
      market: { alt14: 0.02, btc7: 0.02, btc30: 0.05 },
      symbols: ['COIN1USDT', 'BOTEXTRAUSDT', 'WATCHEDUSDT'],
      coins: [
        {
          symbol: 'COIN1USDT',
          volume: 150_000_000,
          volumeRatio: 1.2,
          change: 0.01,
          swing: 0.15,
          prevHigh: 1.05,
          prevLow: 0.95,
        },
        {
          symbol: 'BOTEXTRAUSDT',
          volume: 150_000_000,
          volumeRatio: 1.1,
          change: 0.01,
          swing: 0.12,
          prevHigh: 1.05,
          prevLow: 0.95,
        },
        {
          symbol: 'WATCHEDUSDT',
          volume: 150_000_000,
          volumeRatio: 1.0,
          change: 0.01,
          swing: 0.05,
          prevHigh: 1.05,
          prevLow: 0.95,
        },
      ],
    },
    rules: {
      COIN1USDT: { tick: 0.0001, decimals: 4 },
      BOTEXTRAUSDT: { tick: 0.0001, decimals: 4 },
      WATCHEDUSDT: { tick: 0.0001, decimals: 4 },
    },
  };

  const watcher = new BrktWatcher(
    { memory: null, trades: [] },
    null,
    () => {},
    null,
    async (_sym, _s, end) => [{ timestamp: end!, longShortRatio: 0.7 }],
    async (_sym, _s, end) => [
      { timestamp: end! - 12 * HOUR, sumOpenInterest: 1000 },
      { timestamp: end!, sumOpenInterest: 1100 },
    ],
  );

  let receivedSymbols: string[] = [];
  const changes = await watcher.check(
    savedScan,
    {
      // Paper disabled + only picks 1 vol coin (COIN1USDT), while WATCHEDUSDT is on manual watchlist.
      settings: { ...DEFAULT_BRKT_SETTINGS, enabled: false, volCoins: 1, spikeCoins: 0 },
      watchlist: ['WATCHEDUSDT'],
    },
    now,
    {
      // Bot Sync = Off with volCoins = 2 (COIN1USDT + BOTEXTRAUSDT), active even while Paper is disabled!
      strategy: { ...DEFAULT_BRKT_SETTINGS, enabled: true, volCoins: 2, spikeCoins: 0 },
      evaluateEntries: true,
      onSignals: (payload) => {
        receivedSymbols = payload.candidates.map((c) => c.symbol).sort();
      },
    },
  );

  // Bot sees BOTH COIN1USDT and BOTEXTRAUSDT even though Paper is disabled and only has 1 vol coin,
  // and strictly EXCLUDES manual watchlist coin WATCHEDUSDT!
  assert.deepEqual(receivedSymbols, ['BOTEXTRAUSDT', 'COIN1USDT']);
  // BOTEXTRAUSDT must NOT leak into Paper's live/brkt or memory/brkt.
  assert.equal(
    changes.live.coins.some((c) => c.symbol === 'BOTEXTRAUSDT'),
    false,
  );
  assert.equal('BOTEXTRAUSDT' in changes.memory.coins, false);
  assert.equal(changes.trades.length, 0);
});

test('BrktBot reconciles open Live trades while viewing Demo, buffers failed Firestore saves, skips idle writes, syncs Live balance on switch, and avoids mid-hour STALE_BAR noise', async () => {
  let now = BASE;
  let saveCalls = 0;
  let failNextSave = false;
  const persistedLiveTrades: BotClosedTrade[] = [];
  let settingsListener: ((s: BrktBotSettings) => void) | null = null;
  let liveReconcileCalls = 0;
  let fetchBalanceCalls = 0;
  let liveClosePending = false;

  const openLivePos: BotOpenPosition = {
    tradeId: 'live_ARCUSDT_1',
    mode: 'LIVE',
    symbol: 'ARCUSDT',
    side: 'SHORT',
    openedAt: BASE - HOUR,
    barOpenTime: BASE - 2 * HOUR,
    qty: 100,
    initialQty: 100,
    stepDecimals: 0,
    entrySignal: 1.0,
    fillPrice: 1.0,
    markPrice: 1.0,
    stopLoss: 1.1,
    takeProfit: 0.8,
    slPct: 0.1,
    tpPct: 0.2,
    leverage: 4,
    plannedRiskUsdt: 1.0,
    actualRiskUsdt: 1.0,
    marginUsdt: 25,
    unrealizedPnlUsdt: 0,
    unrealizedR: 0,
    slArmed: true,
    tpArmed: true,
    tpOrderType: 'LIMIT',
    decimals: 4,
    confidenceScore: 4,
    confidenceTier: 'HIGH',
  };

  const store: BotStore = {
    load: async () => ({
      settings: { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true },
      memory: {
        alertNumber: 0,
        eventNumber: 0,
        demo: { epoch: 1, startingUsdt: 100, realizedBalance: 100, open: {} },
        live: {
          walletUsdt: 150,
          freeMarginUsdt: 125,
          lockedMarginUsdt: 25,
          unrealizedPnlUsdt: 0,
          startingUsdt: 150,
          open: { ARCUSDT: openLivePos },
          lastBalanceSyncAt: BASE - 60_000,
        },
        locks: {
          DEMO: {
            locked: false,
            reason: null,
            at: null,
            healthDismissedBotTrades: 0,
            healthDismissedPaperTrades: 0,
            blowupDismissedAt: 0,
            consecutiveExecErrors: 0,
            recentAttempts: [],
          },
          LIVE: {
            locked: false,
            reason: null,
            at: null,
            healthDismissedBotTrades: 0,
            healthDismissedPaperTrades: 0,
            blowupDismissedAt: 0,
            consecutiveExecErrors: 0,
            recentAttempts: [],
          },
        },
        handledActionIds: [],
        handledEntryKeys: [],
        skips: [],
        recentEvents: [],
        unsentAlerts: [],
        notifiedIncidents: [],
      },
      demoTrades: [],
      liveTrades: [],
    }),
    watchSettings: (cb) => {
      settingsListener = cb;
    },
    watchActions: () => {},
    save: async (changes) => {
      saveCalls++;
      if (failNextSave) {
        failNextSave = false;
        throw new Error('Transient Firestore error');
      }
      persistedLiveTrades.push(...changes.liveTrades);
    },
    deleteOld: async () => {},
  };

  const liveExecutor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    fetchBalance: async () => {
      fetchBalanceCalls++;
      return { walletUsdt: 222, freeMarginUsdt: 200 };
    },
    startupRecover: async (saved) => ({
      walletUsdt: 150,
      freeMarginUsdt: 125,
      lockedMarginUsdt: 25,
      unrealizedPnlUsdt: 0,
      openPositions: [...saved],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
    openPosition: async () => ({ ok: false, kind: 'SKIP', reason: 'not used' }),
    closePositionManual: async () => null,
    reconcile: async (open) => {
      liveReconcileCalls++;
      if (liveClosePending) {
        liveClosePending = false;
        return {
          walletUsdt: 152,
          freeMarginUsdt: 152,
          lockedMarginUsdt: 0,
          unrealizedPnlUsdt: 0,
          openPositions: [],
          closedTrades: [
            {
              tradeId: 'live_ARCUSDT_1',
              mode: 'LIVE',
              symbol: 'ARCUSDT',
              side: 'SHORT',
              won: true,
              exitWon: true,
              r: 1.95,
              priceR: 1.97,
              fundingR: -0.02,
              slPct: 0.1,
              tpPct: 0.2,
              openedAt: BASE - HOUR,
              time: now - 5000,
              barOpenTime: BASE - 2 * HOUR,
              entry: 1.0,
              fillPrice: 1.0,
              exitPrice: 0.8,
              slippagePct: 0,
              stopLoss: 1.1,
              takeProfit: 0.8,
              qty: 100,
              leverage: 4,
              plannedRiskUsdt: 1.0,
              actualRiskUsdt: 1.0,
              feeUsdt: -0.02,
              fundingUsdt: -0.02,
              netUsdt: 1.95,
              tpOrderType: 'LIMIT',
              exitReason: 'TAKE_PROFIT',
              orderId: 'ord-1',
              decimals: 4,
              confidenceScore: 4,
              confidenceTier: 'HIGH',
              checks: null,
              oiChange12h: null,
              takerBuyRatio: null,
            },
          ],
          errors: [],
          lockReason: null,
          degradedOutage: false,
        };
      }
      return {
        walletUsdt: 150,
        freeMarginUsdt: 125,
        lockedMarginUsdt: 25,
        unrealizedPnlUsdt: 0,
        openPositions: [...open],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
  };

  const bot = new BrktBot({
    store,
    env: { mainnetApiKey: 'k', mainnetApiSecret: 's', demoApiKey: null, demoApiSecret: null, maxRiskUsd: 10 },
    now: () => now,
    lotRules: seededLots(),
    liveExecutor,
    reconcileIntervalMs: 0,
  });

  await bot.start();
  assert.equal(bot.currentStatus()?.mode, 'LIVE');
  assert.equal(bot.currentStatus()?.enabled, true);
  assert.deepEqual(bot.allOpenSymbols(), ['ARCUSDT']);

  // Switch UI mode to DEMO while Live ARCUSDT is still open -> Live reconcile still runs!
  settingsListener!({ ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'DEMO', enabled: false });
  await bot.enqueue(async () => {});
  assert.deepEqual(bot.allOpenSymbols(), ['ARCUSDT']);

  // Transient Firestore failure buffers the closed Live trade and flushes it on next reconcile!
  liveClosePending = true;
  failNextSave = true;
  now += 30_000;
  await bot.reconcile(now);
  assert.equal(liveReconcileCalls, 1);
  assert.equal(persistedLiveTrades.length, 0);

  now += 30_000;
  await bot.reconcile(now);
  assert.equal(persistedLiveTrades.length, 1);
  assert.equal(persistedLiveTrades[0].tradeId, 'live_ARCUSDT_1');

  // Idle write throttling skips redundant Firestore save when unchanged!
  const savesAfterFlush = saveCalls;
  now += 30_000;
  await bot.reconcile(now);
  assert.equal(saveCalls, savesAfterFlush);

  // Turning Demo On mid-hour (:15) must NOT emit a fake STALE_BAR skip for the :00 bar!
  const barCloseAt00 = now;
  now += 15 * 60_000;
  settingsListener!({ ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'DEMO', enabled: true });
  await bot.enqueue(async () => {});
  const cand = makeCandidate({
    symbol: 'WIFUSDT',
    barOpenTime: barCloseAt00 - HOUR,
    barCloseTime: barCloseAt00,
    openedAt: barCloseAt00 + 1,
  });
  await bot.onBarSignals({
    candidates: [cand],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.equal(
    bot.currentStatus()?.recentEvents.some((e) => e.type === 'SKIPPED'),
    false,
  );

  // Switching DEMO -> LIVE triggers immediate Live balance refresh!
  settingsListener!({ ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true });
  await bot.enqueue(async () => {});
  assert.ok(fetchBalanceCalls >= 1);
  assert.equal(bot.currentStatus()?.live.walletUsdt, 222);

  // LotRulesCache.get() fails closed (null) for unknown symbol!
  const emptyLots = new LotRulesCache(async () => []);
  assert.equal(await emptyLots.get('UNKNOWNUSDT', now), null);

  await bot.stop();
});

test('startup recovery evaluates -5R blowup lock immediately and emits specific titles for non-SL/TP exits', async () => {
  const now = BASE + 24 * HOUR;
  const sentAlerts: BotAlertDocument[] = [];
  const makeClosed = (id: string, r: number, exitReason: BotClosedTrade['exitReason']): BotClosedTrade => ({
    tradeId: id,
    mode: 'LIVE',
    symbol: 'ARCUSDT',
    side: 'SHORT',
    won: false,
    exitWon: false,
    r,
    priceR: r,
    fundingR: 0,
    slPct: 0.1,
    tpPct: 0.2,
    openedAt: now - 4 * HOUR,
    time: now - HOUR,
    barOpenTime: now - 5 * HOUR,
    entry: 1.0,
    fillPrice: 1.0,
    exitPrice: 1.1,
    slippagePct: 0,
    stopLoss: 1.1,
    takeProfit: 0.8,
    qty: 100,
    leverage: 4,
    plannedRiskUsdt: 1.0,
    actualRiskUsdt: 1.0,
    feeUsdt: -0.02,
    fundingUsdt: 0,
    netUsdt: r,
    tpOrderType: 'LIMIT',
    exitReason,
    orderId: `ord-${id}`,
    decimals: 4,
    confidenceScore: 4,
    confidenceTier: 'HIGH',
    checks: null,
    oiChange12h: null,
    takerBuyRatio: null,
  });

  const store: BotStore = {
    load: async () => ({
      settings: { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true },
      memory: null,
      demoTrades: [],
      liveTrades: [],
    }),
    watchSettings: () => {},
    watchActions: () => {},
    save: async () => {},
    deleteOld: async () => {},
  };

  const liveExecutor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    startupRecover: async () => ({
      walletUsdt: 95,
      freeMarginUsdt: 95,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [
        makeClosed('t1', -1.2, 'LIQUIDATION'),
        makeClosed('t2', -1.1, 'ADL'),
        makeClosed('t3', -1.0, 'EMERGENCY_CLOSE'),
        makeClosed('t4', -1.0, 'SETTLEMENT'),
        makeClosed('t5', -1.0, 'PARTIAL_TP_SL'),
      ],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
    openPosition: async () => ({ ok: false, kind: 'SKIP', reason: 'should not open while locked' }),
    closePositionManual: async () => null,
    reconcile: async () => ({
      walletUsdt: 95,
      freeMarginUsdt: 95,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
  };

  const bot = new BrktBot({
    store,
    env: { mainnetApiKey: 'k', mainnetApiSecret: 's', demoApiKey: null, demoApiSecret: null, maxRiskUsd: 10 },
    sendAlerts: async (a) => {
      sentAlerts.push(...a);
    },
    now: () => now,
    lotRules: seededLots(),
    liveExecutor,
    reconcileIntervalMs: 0,
  });

  await bot.start();
  assert.equal(bot.currentStatus()?.locked, true, 'Startup recovery must engage -5R blowup lock immediately');
  assert.match(bot.currentStatus()?.lockReason ?? '', /-5R|24h/i);

  const titles = sentAlerts.map((a) => a.title);
  assert.ok(
    titles.some((t) => t.includes('liquidated')),
    `Expected liquidated title: ${titles.join('; ')}`,
  );
  assert.ok(
    titles.some((t) => t.includes('auto-deleveraged')),
    `Expected auto-deleveraged title: ${titles.join('; ')}`,
  );
  assert.ok(
    titles.some((t) => t.includes('emergency close')),
    `Expected emergency close title: ${titles.join('; ')}`,
  );
  assert.ok(
    titles.some((t) => t.includes('settled')),
    `Expected settled title: ${titles.join('; ')}`,
  );
  assert.ok(
    titles.some((t) => t.includes('partial TP + SL')),
    `Expected partial TP + SL title: ${titles.join('; ')}`,
  );
  await bot.stop();
});

test('onBarSignals skips redundant Firestore lease renewals while >= 45s remains and renews below 45s', async () => {
  let now = BASE;
  let leaseCalls = 0;
  const store = new FakeBotStore();
  store.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true };
  const origAcquire = store.acquireOrRenewLease.bind(store);
  store.acquireOrRenewLease = async (ownerId, ts, ttlMs) => {
    leaseCalls++;
    return origAcquire(ownerId, ts, ttlMs);
  };

  const liveExecutor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    fetchBalance: async () => ({ walletUsdt: 100, freeMarginUsdt: 100 }),
    startupRecover: async () => ({
      walletUsdt: 100,
      freeMarginUsdt: 100,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
    openPosition: async () => ({ ok: false, kind: 'SKIP', reason: 'not expected' }),
    closePositionManual: async () => null,
    reconcile: async () => ({
      walletUsdt: 100,
      freeMarginUsdt: 100,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
  };

  const bot = new BrktBot({
    store,
    env: { mainnetApiKey: 'k', mainnetApiSecret: 's', demoApiKey: null, demoApiSecret: null, maxRiskUsd: 10 },
    now: () => now,
    lotRules: seededLots(),
    liveExecutor,
    reconcileIntervalMs: 0,
  });

  await bot.start();
  assert.equal(leaseCalls, 1, 'boot startup recovery acquires the 90s lease');

  // 30s later (60s remaining >= 45s threshold): onBarSignals must NOT perform a redundant lease tx.
  now += 30_000;
  await bot.onBarSignals({ candidates: [], barUpdates: [], paperTrades: [], now });
  assert.equal(leaseCalls, 1, 'onBarSignals skips renewLiveLease while >= 45s remains');

  // 20s later (40s remaining < 45s threshold): onBarSignals renews cleanly.
  now += 20_000;
  await bot.onBarSignals({ candidates: [], barUpdates: [], paperTrades: [], now });
  assert.equal(leaseCalls, 2, 'onBarSignals renews live lease once < 45s remains');

  await bot.stop();
});

test('LIVE FOK skips never trip 3-error lock, null limitPrice skips before runaway guard, and pending drains after LIVE->DEMO switch', async () => {
  let now = BASE + 3_000;
  let seenLimitPrice: number | null = null;
  let reconcileCalls = 0;
  let pendingFlag = false;
  const store = new FakeBotStore();
  store.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true };

  const liveExecutor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    hasPendingEntries: () => pendingFlag,
    fetchBalance: async () => ({ walletUsdt: 100, freeMarginUsdt: 100 }),
    startupRecover: async () => ({
      walletUsdt: 100,
      freeMarginUsdt: 100,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
    openPosition: async (input) => {
      seenLimitPrice = input.limitPrice;
      return { ok: false, kind: 'SKIP', reason: `FOK unfilled beyond maxDrift (cap ${input.limitPrice})` };
    },
    closePositionManual: async () => null,
    reconcile: async () => {
      reconcileCalls++;
      pendingFlag = false;
      return {
        walletUsdt: 100,
        freeMarginUsdt: 100,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
  };

  const bot = new BrktBot({
    store,
    env: { mainnetApiKey: 'k', mainnetApiSecret: 's', demoApiKey: null, demoApiSecret: null, maxRiskUsd: 10 },
    now: () => now,
    lotRules: seededLots(),
    liveExecutor,
    reconcileIntervalMs: 0,
  });

  await bot.start();

  // 4 consecutive FOK SKIPs must NEVER engage the 3-error hard lock.
  for (let i = 0; i < 4; i++) {
    const barOpen = BASE - HOUR + i * HOUR;
    now = barOpen + HOUR + 3_000;
    await bot.onBarSignals({
      candidates: [
        makeCandidate({
          symbol: 'ARCUSDT',
          barOpenTime: barOpen,
          barCloseTime: barOpen + HOUR - 1,
          openedAt: barOpen + HOUR,
        }),
      ],
      barUpdates: [],
      paperTrades: [],
      now,
    });
  }
  assert.equal(seenLimitPrice, 1.01, 'openPosition receives inward-rounded FOK limitPrice');
  assert.equal(bot.currentStatus()?.locked, false, '4 FOK SKIP results never trip hard lock');

  // Invalid FOK limitPrice (tick: 0) records SKIP before incrementing runaway guard attempts.
  const attemptsBeforeBad = [...(store.writes.at(-1)?.memory.locks.LIVE.recentAttempts ?? [])];
  const barBad = BASE + 5 * HOUR;
  now = barBad + HOUR + 3_000;
  await bot.onBarSignals({
    candidates: [
      makeCandidate({
        symbol: 'ARCUSDT',
        tick: 0,
        barOpenTime: barBad,
        barCloseTime: barBad + HOUR - 1,
        openedAt: barBad + HOUR,
      }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  const savedMem = store.writes.at(-1)?.memory;
  assert.deepEqual(
    savedMem?.locks.LIVE.recentAttempts,
    attemptsBeforeBad,
    'invalid FOK limit skips before runaway guard',
  );

  // Switching LIVE -> DEMO while bot-pending.json exists still triggers liveExecutor.reconcile()!
  pendingFlag = true;
  store.onSettings({ ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'DEMO', enabled: true });
  await bot.enqueue(async () => {});
  const beforeRec = reconcileCalls;
  await bot.reconcile(now + 30_000);
  assert.equal(
    reconcileCalls,
    beforeRec + 1,
    'reconcile drains pending entries even after LIVE->DEMO switch',
  );

  await bot.stop();
});

test('skips keep 200 per mode, log margin rejects without lock, truncate reasons, preserve legacy counts, and roll over at UTC midnight', async () => {
  const longReason = 'R'.repeat(180);
  const summary = summarizeBotResults({
    mode: 'LIVE',
    trades: [],
    skips: [
      // Legacy skip without side / barOpenTime counts in skippedCount but is excluded from typed skips.
      { time: BASE - 2 * HOUR, mode: 'LIVE', symbol: 'OLDUSDT', reason: 'Legacy skip' },
      {
        time: BASE - HOUR,
        mode: 'LIVE',
        symbol: 'ARCUSDT',
        side: 'LONG',
        barOpenTime: BASE - 2 * HOUR,
        reason: longReason,
      },
    ],
    paperTrades: [],
    strategy: DEFAULT_BRKT_SETTINGS,
    now: BASE,
  });
  assert.equal(summary.day.skippedCount, 2);
  assert.equal(summary.day.skips.length, 1);
  assert.equal(summary.day.skips[0].symbol, 'ARCUSDT');
  assert.equal(summary.day.skips[0].side, 'LONG');
  assert.equal(summary.day.skips[0].barOpenTime, BASE - 2 * HOUR);
  assert.equal(summary.day.skips[0].reason.length, 140);
  assert.ok(summary.day.skips[0].reason.endsWith('...'));

  // BrktBot: per-mode 200-skip ring buffer + margin rejects (local & Binance -2019) + UTC midnight rollover.
  let now = BASE + 3_000;
  const store = new FakeBotStore();
  // Seed 2 LIVE skips from BASE - HOUR so we verify 205 DEMO skips cannot evict them.
  store.saved.memory = {
    alertNumber: 0,
    eventNumber: 0,
    demo: { epoch: 1, startingUsdt: 100, realizedBalance: 100, open: {} },
    live: {
      walletUsdt: 100,
      freeMarginUsdt: 100,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      startingUsdt: 100,
      open: {},
      lastBalanceSyncAt: BASE,
    },
    locks: {
      DEMO: {
        locked: false,
        reason: null,
        at: null,
        healthDismissedBotTrades: 0,
        healthDismissedPaperTrades: 0,
        blowupDismissedAt: 0,
        consecutiveExecErrors: 0,
        recentAttempts: [],
      },
      LIVE: {
        locked: false,
        reason: null,
        at: null,
        healthDismissedBotTrades: 0,
        healthDismissedPaperTrades: 0,
        blowupDismissedAt: 0,
        consecutiveExecErrors: 0,
        recentAttempts: [],
      },
    },
    handledActionIds: [],
    handledEntryKeys: [],
    skips: [
      {
        time: BASE - HOUR,
        mode: 'LIVE',
        symbol: 'LIVEKEEP1USDT',
        side: 'SHORT',
        barOpenTime: BASE - 2 * HOUR,
        reason: 'Live skip 1',
      },
      {
        time: BASE - 30 * 60_000,
        mode: 'LIVE',
        symbol: 'LIVEKEEP2USDT',
        side: 'LONG',
        barOpenTime: BASE - HOUR,
        reason: 'Live skip 2',
      },
    ],
    recentEvents: [],
    unsentAlerts: [],
    notifiedIncidents: [],
  };

  let liveMarginRejects = 0;
  const liveExecutor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    fetchBalance: async () => ({ walletUsdt: 100, freeMarginUsdt: 100 }),
    startupRecover: async () => ({
      walletUsdt: 100,
      freeMarginUsdt: 100,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
    openPosition: async () => {
      liveMarginRejects++;
      return { ok: false, kind: 'MARGIN', reason: 'Binance -2019: Margin is insufficient.' };
    },
    closePositionManual: async () => null,
    reconcile: async () => ({
      walletUsdt: 100,
      freeMarginUsdt: 100,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
  };

  const bot = new BrktBot({
    store,
    env: { mainnetApiKey: 'k', mainnetApiSecret: 's', demoApiKey: null, demoApiSecret: null, maxRiskUsd: 10 },
    now: () => now,
    lotRules: seededLots(),
    liveExecutor,
    reconcileIntervalMs: 0,
  });

  await bot.start(DEFAULT_BRKT_SETTINGS);
  // First reconcile on the same UTC day must NOT trigger a redundant save.
  const writesAfterStart = store.writes.length;
  now += 30_000;
  await bot.reconcile(now);
  assert.equal(store.writes.length, writesAfterStart, 'same-day reconcile skips redundant results save');

  // Record 205 DEMO skips (204 drifted + 1 local INSUFFICIENT_MARGIN); LIVE skips must remain intact!
  store.onSettings({
    ...DEFAULT_BRKT_BOT_SETTINGS,
    mode: 'DEMO',
    enabled: true,
    demoStartingUsdt: 100,
  });
  await bot.enqueue(async () => {});
  for (let i = 0; i < 204; i++) {
    const barOpen = BASE - HOUR + i * 1_000;
    await bot.onBarSignals({
      candidates: [
        makeCandidate({
          symbol: 'ARCUSDT',
          barOpenTime: barOpen,
          barCloseTime: now - 3_000,
          livePrice: 1.05, // 5% drift -> skip
        }),
      ],
      barUpdates: [],
      paperTrades: [],
      now,
    });
  }

  // Trigger a local INSUFFICIENT_MARGIN skip on DEMO (low balance = 0.5 USDT, min margin > 0.5).
  store.onSettings({
    ...DEFAULT_BRKT_BOT_SETTINGS,
    mode: 'DEMO',
    enabled: true,
    demoStartingUsdt: 0.5,
  });
  await bot.enqueue(async () => {});
  await bot.onBarSignals({
    candidates: [
      makeCandidate({
        symbol: 'ENAUSDT',
        barOpenTime: BASE + 500_000,
        barCloseTime: now - 3_000,
        livePrice: 1.0,
      }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });

  const memAfterDemo = store.writes.at(-1)!.memory;
  assert.equal(memAfterDemo.skips.filter((s) => s.mode === 'DEMO').length, 200);
  assert.equal(memAfterDemo.skips.filter((s) => s.mode === 'LIVE').length, 2);
  assert.ok(
    store.writes.at(-1)!.demoResults?.day.skips.some((s) => s.symbol === 'ENAUSDT'),
    'local INSUFFICIENT_MARGIN is recorded in demoResults.day.skips',
  );

  // Trigger 4 consecutive LIVE Binance -2019 MARGIN rejects -> recorded in liveResults.day.skips without tripping 3-error lock.
  store.onSettings({
    ...DEFAULT_BRKT_BOT_SETTINGS,
    mode: 'LIVE',
    enabled: true,
  });
  await bot.enqueue(async () => {});
  for (let i = 0; i < 4; i++) {
    const barOpen = BASE + 600_000 + i * 1_000;
    await bot.onBarSignals({
      candidates: [
        makeCandidate({
          symbol: 'WIFUSDT',
          barOpenTime: barOpen,
          barCloseTime: now - 3_000,
          livePrice: 1.0,
        }),
      ],
      barUpdates: [],
      paperTrades: [],
      now,
    });
  }
  assert.equal(liveMarginRejects, 4);
  assert.equal(bot.currentStatus()!.locked, false, '-2019 margin skips never trip 3-error lock');
  const lastLiveRes = store.writes.at(-1)!.liveResults!;
  assert.equal(lastLiveRes.day.skippedCount, 6);
  assert.ok(lastLiveRes.day.skips.some((s) => s.symbol === 'WIFUSDT' && s.reason.includes('-2019')));

  // Advance past UTC midnight while idle: reconcile refreshes both demoResults and liveResults so day.skips clears to 0!
  now = Date.UTC(2026, 11, 21, 0, 0, 30);
  await bot.reconcile(now);
  const midnightWrite = store.writes.at(-1)!;
  assert.ok(midnightWrite.demoResults, 'UTC midnight rollover refreshes demoResults');
  assert.ok(midnightWrite.liveResults, 'UTC midnight rollover refreshes liveResults');
  assert.equal(midnightWrite.demoResults.day.skippedCount, 0);
  assert.equal(midnightWrite.demoResults.day.skips.length, 0);
  assert.equal(midnightWrite.liveResults.day.skippedCount, 0);
  assert.equal(midnightWrite.liveResults.day.skips.length, 0);
  // Week still retains yesterday's skips.
  assert.equal(midnightWrite.liveResults.week.skippedCount, 6);

  await bot.stop();
});

test('BrktBot passes knownClosedTradeIds to startupRecover, reconcile, and syncLiveBalanceIfNeeded', async () => {
  const store = new FakeBotStore();
  store.saved.settings = {
    ...DEFAULT_BRKT_BOT_SETTINGS,
    mode: 'LIVE',
    enabled: true,
  };
  store.saved.liveTrades = [
    {
      tradeId: 'live_SKYAIUSDT_1798516800',
      mode: 'LIVE',
      symbol: 'SKYAIUSDT',
      side: 'SHORT',
      won: true,
      exitWon: true,
      r: 1.74,
      priceR: 1.76,
      fundingR: -0.02,
      slPct: 0.12,
      tpPct: 0.24,
      openedAt: BASE - 10 * HOUR,
      time: BASE - 5 * HOUR,
      barOpenTime: BASE - 11 * HOUR,
      entry: 0.048,
      fillPrice: 0.048,
      exitPrice: 0.0365,
      slippagePct: 0,
      stopLoss: 0.05376,
      takeProfit: 0.03648,
      qty: 100,
      leverage: 4,
      plannedRiskUsdt: 0.65,
      actualRiskUsdt: 0.65,
      feeUsdt: -0.01,
      fundingUsdt: -0.01,
      netUsdt: 1.13,
      tpOrderType: 'LIMIT',
      exitReason: 'TAKE_PROFIT',
      orderId: 'ord-skyai',
      decimals: 5,
      confidenceScore: 3,
      confidenceTier: 'MED',
      checks: null,
      oiChange12h: null,
      takerBuyRatio: null,
    },
  ];

  const startupSets: string[][] = [];
  const reconcileSets: string[][] = [];
  // Omit fetchBalance so syncLiveBalanceIfNeeded exercises its reconcile() fallback path.
  const executor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    startupRecover: async (_open, _now, knownClosed) => {
      startupSets.push([...(knownClosed ?? [])]);
      return {
        walletUsdt: 30,
        freeMarginUsdt: 28,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
    openPosition: async () => ({ ok: false, kind: 'SKIP', reason: 'unused' }),
    closePositionManual: async () => null,
    reconcile: async (_open, _locked, _now, knownClosed) => {
      reconcileSets.push([...(knownClosed ?? [])]);
      return {
        walletUsdt: 30,
        freeMarginUsdt: 28,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
  };

  let now = BASE;
  const bot = new BrktBot({
    store,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    now: () => now,
    lotRules: seededLots(),
    liveExecutor: executor,
    reconcileIntervalMs: 0,
  });

  await bot.start(DEFAULT_BRKT_SETTINGS);
  assert.deepEqual(startupSets, [['live_SKYAIUSDT_1798516800']]);

  // Regular 30s reconcile passes knownClosedTradeIds.
  now += 30_000;
  await bot.reconcile(now);
  assert.deepEqual(reconcileSets.at(-1), ['live_SKYAIUSDT_1798516800']);

  // Stale balance refresh on :00 candidate exercises syncLiveBalanceIfNeeded -> reconcile(knownClosedTradeIds).
  const beforeSyncCalls = reconcileSets.length;
  now += 5 * 60_000;
  await bot.onBarSignals({
    candidates: [makeCandidate({ symbol: 'ARCUSDT', barOpenTime: now - HOUR, barCloseTime: now - 3_000 })],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.ok(reconcileSets.length > beforeSyncCalls, 'syncLiveBalanceIfNeeded invoked reconcile fallback');
  assert.deepEqual(reconcileSets.at(-1), ['live_SKYAIUSDT_1798516800']);

  await bot.stop();
});

test('BrktBot gates Live entries and reconcile on startupRecovered without starving Demo/midnight housekeeping', async () => {
  const store = new FakeBotStore();
  store.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true };
  let recoverShouldFail = true;
  let openCalls = 0;
  let reconcileCalls = 0;
  const executor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    fetchBalance: async () => ({ walletUsdt: 100, freeMarginUsdt: 100 }),
    startupRecover: async () => {
      if (recoverShouldFail) throw new Error('Binance 503');
      return {
        walletUsdt: 100,
        freeMarginUsdt: 100,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
    openPosition: async () => {
      openCalls++;
      return { ok: false, kind: 'SKIP', reason: 'test' };
    },
    closePositionManual: async () => null,
    reconcile: async () => {
      reconcileCalls++;
      return {
        walletUsdt: 100,
        freeMarginUsdt: 100,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
  };

  let now = BASE + 3_000;
  const bot = new BrktBot({
    store,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    now: () => now,
    lotRules: seededLots(),
    liveExecutor: executor,
    reconcileIntervalMs: 0,
  });

  await bot.start(DEFAULT_BRKT_SETTINGS);
  assert.equal(bot.currentStatus()?.startupRecovered, false);
  // While startupRecover is failing, :00 candidate must NOT invoke openPosition.
  await bot.onBarSignals({
    candidates: [makeCandidate({ symbol: 'ARCUSDT' })],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.equal(openCalls, 0);
  assert.equal(bot.currentStatus()?.startupRecovered, false);
  assert.ok(bot.currentStatus()?.recentEvents.some((e) => e.title.includes('startup recovery')));

  // Reconcile past UTC midnight skips liveExecutor.reconcile while still persisting housekeeping.
  const writesBefore = store.writes.length;
  now = Date.UTC(2026, 11, 21, 0, 0, 30);
  await bot.reconcile(now);
  assert.equal(reconcileCalls, 0);
  assert.ok(store.writes.length > writesBefore, 'reconcile still completes persistence while recovery fails');

  // Once startupRecover succeeds, reconcile and new entries resume cleanly and closure alert fires.
  recoverShouldFail = false;
  now += 30_000;
  await bot.reconcile(now);
  assert.equal(reconcileCalls, 1);
  assert.equal(bot.currentStatus()?.startupRecovered, true);
  const recoveredAlert = store.writes.flatMap((w) => w.alerts).find((a) => a.type === 'RECOVERED');
  assert.ok(recoveredAlert, 'healing after an incomplete warning must emit a RECOVERED closure alert');
  assert.equal(recoveredAlert.title, 'Live Bot: Live startup recovery complete');
  assert.equal(recoveredAlert.body, 'Binance positions synced, Live entries resumed');
  assert.ok(!recoveredAlert.title.includes('\u00b7') && !recoveredAlert.title.includes('\u2014'));
  assert.ok(!recoveredAlert.body.includes('\u00b7') && !recoveredAlert.body.includes('\u2014'));
  await bot.onBarSignals({
    candidates: [
      makeCandidate({
        symbol: 'ENAUSDT',
        barOpenTime: now - HOUR,
        barCloseTime: now - 3_000,
        openedAt: now - 2_999,
      }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.equal(openCalls, 1);
  await bot.stop();
});

test('BrktBot suppresses startup recovery alert during 120s idle grace and alerts only once stalled past 120s', async () => {
  const store = new FakeBotStore();
  store.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true };
  let recoverShouldFail = true;
  const executor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    fetchBalance: async () => ({ walletUsdt: 100, freeMarginUsdt: 100 }),
    startupRecover: async () => {
      if (recoverShouldFail) throw new Error('lease held');
      return {
        walletUsdt: 100,
        freeMarginUsdt: 100,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
    openPosition: async () => ({ ok: false, kind: 'SKIP', reason: 'test' }),
    closePositionManual: async () => null,
    reconcile: async () => ({
      walletUsdt: 100,
      freeMarginUsdt: 100,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
  };

  // Case 1: Clean restart heals within 60s while idle -> neither incomplete nor complete alert fires.
  let now = BASE + 3_000;
  const cleanBot = new BrktBot({
    store,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    now: () => now,
    lotRules: seededLots(),
    liveExecutor: executor,
    reconcileIntervalMs: 0,
  });
  const allAlerts = (s: FakeBotStore) => s.writes.flatMap((w) => w.alerts);
  await cleanBot.start(DEFAULT_BRKT_SETTINGS);
  assert.equal(cleanBot.currentStatus()?.startupRecovered, false);
  now += 60_000;
  await cleanBot.onBarSignals({ candidates: [], barUpdates: [], paperTrades: [], now });
  assert.equal(allAlerts(store).length, 0, 'idle tick inside 120s grace must not emit incomplete alert');
  recoverShouldFail = false;
  now += 30_000;
  await cleanBot.reconcile(now);
  assert.equal(cleanBot.currentStatus()?.startupRecovered, true);
  assert.equal(allAlerts(store).length, 0, 'clean heal without prior incomplete warning must stay silent');
  await cleanBot.stop();

  // Case 2: Stall past 120s while idle -> emits incomplete alert, then emits RECOVERED once healed.
  const store2 = new FakeBotStore();
  store2.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true };
  recoverShouldFail = true;
  let now2 = BASE + 3_000;
  const stalledBot = new BrktBot({
    store: store2,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    now: () => now2,
    lotRules: seededLots(),
    liveExecutor: executor,
    reconcileIntervalMs: 0,
  });
  await stalledBot.start(DEFAULT_BRKT_SETTINGS);
  now2 += 125_000;
  await stalledBot.onBarSignals({ candidates: [], barUpdates: [], paperTrades: [], now: now2 });
  assert.ok(allAlerts(store2).some((a) => a.type === 'ERROR' && a.title.includes('incomplete')));
  recoverShouldFail = false;
  now2 += 30_000;
  await stalledBot.reconcile(now2);
  assert.equal(stalledBot.currentStatus()?.startupRecovered, true);
  assert.equal(allAlerts(store2).filter((a) => a.type === 'RECOVERED').length, 1);
  // Subsequent reconciles must not re-emit RECOVERED.
  now2 += 30_000;
  await stalledBot.reconcile(now2);
  assert.equal(allAlerts(store2).filter((a) => a.type === 'RECOVERED').length, 1);
  await stalledBot.stop();
});

test('BrktBot heals immediately on Live switch, suppresses incomplete warning when locked, and adjusts RECOVERED text when paused', async () => {
  const allAlerts = (s: FakeBotStore) => s.writes.flatMap((w) => w.alerts);
  const makeExecutor = (opts: {
    shouldFail: () => boolean;
    onFetchBalance?: () => void;
  }): LiveBotExecutor => ({
    hasInFlightOrder: () => false,
    fetchBalance: async () => {
      opts.onFetchBalance?.();
      return { walletUsdt: 150, freeMarginUsdt: 150 };
    },
    startupRecover: async () => {
      if (opts.shouldFail()) throw new Error('lease held');
      return {
        walletUsdt: 150,
        freeMarginUsdt: 140,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
    openPosition: async () => ({ ok: false, kind: 'SKIP', reason: 'test' }),
    closePositionManual: async () => null,
    reconcile: async () => ({
      walletUsdt: 150,
      freeMarginUsdt: 140,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
  });

  // Case 1: Boot recovery fails in Demo mode, then switching to Live heals immediately without extra fetchBalance().
  const store1 = new FakeBotStore();
  store1.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'DEMO', enabled: false };
  let fail1 = true;
  let fetchBalCalls = 0;
  let now1 = BASE + 3_000;
  const bot1 = new BrktBot({
    store: store1,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    now: () => now1,
    lotRules: seededLots(),
    liveExecutor: makeExecutor({ shouldFail: () => fail1, onFetchBalance: () => fetchBalCalls++ }),
    reconcileIntervalMs: 0,
  });
  await bot1.start(DEFAULT_BRKT_SETTINGS);
  assert.equal(bot1.currentStatus()?.startupRecovered, false);
  assert.equal(fetchBalCalls, 0);

  fail1 = false;
  now1 += 10_000;
  store1.onSettings({ ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true });
  await bot1.enqueue(async () => {});
  assert.equal(bot1.currentStatus()?.startupRecovered, true, 'switching to Live must recover immediately');
  assert.equal(bot1.currentStatus()?.live.walletUsdt, 150);
  assert.equal(fetchBalCalls, 0, 'successful immediate recovery should not call fetchBalance redundantly');

  // Subsequent toggle to Live while already recovered (even with fixed clock) still refreshes balance.
  store1.onSettings({ ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'DEMO', enabled: false });
  await bot1.enqueue(async () => {});
  store1.onSettings({ ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: false });
  await bot1.enqueue(async () => {});
  assert.equal(fetchBalCalls, 1);
  await bot1.stop();

  // Case 2: Locked Live Bot with incomplete recovery still blocks entries without emitting incomplete warning.
  const store2 = new FakeBotStore();
  store2.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true };
  store2.saved.memory = {
    demo: {
      epoch: 1,
      startingUsdt: 100,
      realizedBalance: 100,
      open: {},
    },
    live: {
      startingUsdt: 100,
      walletUsdt: 100,
      freeMarginUsdt: 100,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      lastBalanceSyncAt: 0,
      open: {},
    },
    locks: {
      DEMO: {
        locked: false,
        reason: null,
        at: null,
        healthDismissedBotTrades: 0,
        healthDismissedPaperTrades: 0,
        blowupDismissedAt: 0,
        consecutiveExecErrors: 0,
        recentAttempts: [],
      },
      LIVE: {
        locked: true,
        reason: 'Manual lock',
        at: BASE,
        healthDismissedBotTrades: 0,
        healthDismissedPaperTrades: 0,
        blowupDismissedAt: 0,
        consecutiveExecErrors: 0,
        recentAttempts: [],
      },
    },
    alertNumber: 0,
    eventNumber: 0,
    recentEvents: [],
    skips: [],
    handledActionIds: [],
    handledEntryKeys: [],
    unsentAlerts: [],
    notifiedIncidents: [],
  };
  let now2 = BASE + 3_000;
  const bot2 = new BrktBot({
    store: store2,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    now: () => now2,
    lotRules: seededLots(),
    liveExecutor: makeExecutor({ shouldFail: () => true }),
    reconcileIntervalMs: 0,
  });
  await bot2.start(DEFAULT_BRKT_SETTINGS);
  now2 += 130_000;
  await bot2.onBarSignals({
    candidates: [makeCandidate({ symbol: 'ARCUSDT', barOpenTime: now2 - HOUR, barCloseTime: now2 - 3_000 })],
    barUpdates: [],
    paperTrades: [],
    now: now2,
  });
  assert.equal(
    allAlerts(store2).length,
    0,
    'locked Live Bot should not emit startup recovery incomplete alert',
  );
  await bot2.stop();

  // Case 3: Pausing Live after incomplete warning fired emits RECOVERED without "Live entries resumed".
  const store3 = new FakeBotStore();
  store3.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true };
  let fail3 = true;
  let now3 = BASE + 3_000;
  const bot3 = new BrktBot({
    store: store3,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    now: () => now3,
    lotRules: seededLots(),
    liveExecutor: makeExecutor({ shouldFail: () => fail3 }),
    reconcileIntervalMs: 0,
  });
  await bot3.start(DEFAULT_BRKT_SETTINGS);
  now3 += 125_000;
  await bot3.onBarSignals({ candidates: [], barUpdates: [], paperTrades: [], now: now3 });
  assert.ok(allAlerts(store3).some((a) => a.type === 'ERROR' && a.title.includes('incomplete')));

  // User turns Live off while recovery heals on reconcile.
  store3.onSettings({ ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: false });
  await bot3.enqueue(async () => {});
  fail3 = false;
  now3 += 30_000;
  await bot3.reconcile(now3);
  const recAlert = allAlerts(store3).find((a) => a.type === 'RECOVERED');
  assert.ok(recAlert, 'RECOVERED closure alert should still fire');
  assert.equal(recAlert.body, 'Binance positions synced');
  await bot3.stop();
});

test('BrktBot.beginStopping blocks new entries without consuming entry keys, and onBarSignals enforces live nowFn()', async () => {
  const store = new FakeBotStore();
  let now = BASE - 60_000;
  const bot = new BrktBot({
    store,
    env: DEMO_ENV,
    now: () => now,
    lotRules: seededLots(),
    fetchFunding: async () => [],
    reconcileIntervalMs: 0,
  });

  await bot.start(DEFAULT_BRKT_SETTINGS);
  store.onSettings({ ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'DEMO', enabled: true });
  await bot.enqueue(async () => {});

  // Advance live clock past 120s bar age gate while passing an older input.now -> live nowFn() must catch stale bar.
  now = BASE + 150_000;
  await bot.onBarSignals({
    candidates: [makeCandidate({ symbol: 'ARCUSDT' })],
    barUpdates: [],
    paperTrades: [],
    now: BASE + 3_000,
  });
  assert.equal(bot.currentStatus()?.openPositions.length, 0);
  assert.ok(bot.currentStatus()?.recentEvents.some((e) => e.type === 'SKIPPED' && e.symbol === 'ARCUSDT'));

  // beginStopping() aborts entries before recording handledEntryKeys.
  now = BASE + HOUR + 3_000;
  bot.beginStopping();
  await bot.onBarSignals({
    candidates: [
      makeCandidate({
        symbol: 'ENAUSDT',
        barOpenTime: BASE,
        barCloseTime: BASE + HOUR - 1,
        openedAt: BASE + HOUR,
      }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.equal(bot.currentStatus()?.openPositions.length, 0);
  assert.equal(
    store.saved.memory?.handledEntryKeys.some((k) => k.includes('ENAUSDT')),
    false,
  );
  await bot.stop();
});

test('Live CLOSE_POSITION enforces lease, refreshes balance on success, and reconciles without deadlock on error', async () => {
  const store = new FakeBotStore();
  let now = BASE + 10_000;
  const openPos: BotOpenPosition = {
    tradeId: 'live_ARCUSDT_1',
    mode: 'LIVE',
    symbol: 'ARCUSDT',
    side: 'LONG',
    openedAt: BASE,
    barOpenTime: BASE - HOUR,
    qty: 10,
    initialQty: 10,
    stepDecimals: 0,
    entrySignal: 1.0,
    fillPrice: 1.0,
    markPrice: 1.05,
    stopLoss: 0.9,
    takeProfit: 1.2,
    slPct: 0.1,
    tpPct: 0.2,
    leverage: 4,
    plannedRiskUsdt: 1.0,
    actualRiskUsdt: 1.0,
    marginUsdt: 2.5,
    unrealizedPnlUsdt: 0.5,
    unrealizedR: 0.5,
    slArmed: true,
    tpArmed: true,
    tpOrderType: 'LIMIT',
    decimals: 4,
    confidenceScore: 4,
    confidenceTier: 'HIGH',
  };
  store.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true };
  store.saved.memory = {
    alertNumber: 0,
    eventNumber: 0,
    demo: {
      epoch: 1,
      startingUsdt: 25,
      realizedBalance: 25,
      open: {},
    },
    live: {
      walletUsdt: 100,
      freeMarginUsdt: 97.5,
      lockedMarginUsdt: 2.5,
      unrealizedPnlUsdt: 0.5,
      startingUsdt: 100,
      open: { ARCUSDT: openPos },
      lastBalanceSyncAt: now,
    },
    locks: {
      DEMO: {
        locked: false,
        reason: null,
        at: null,
        healthDismissedBotTrades: 0,
        healthDismissedPaperTrades: 0,
        blowupDismissedAt: 0,
        consecutiveExecErrors: 0,
        recentAttempts: [],
      },
      LIVE: {
        locked: false,
        reason: null,
        at: null,
        healthDismissedBotTrades: 0,
        healthDismissedPaperTrades: 0,
        blowupDismissedAt: 0,
        consecutiveExecErrors: 0,
        recentAttempts: [],
      },
    },
    handledActionIds: [],
    handledEntryKeys: [],
    skips: [],
    recentEvents: [],
    unsentAlerts: [],
    notifiedIncidents: [],
  };

  let closeShouldThrow = true;
  let closeCalls = 0;
  let reconcileCalls = 0;
  let balanceCalls = 0;
  const alertsSent: BotAlertDocument[] = [];

  const executor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    fetchBalance: async () => {
      balanceCalls++;
      return { walletUsdt: 101.5, freeMarginUsdt: 101.5 };
    },
    startupRecover: async (open) => ({
      walletUsdt: 100,
      freeMarginUsdt: 97.5,
      lockedMarginUsdt: 2.5,
      unrealizedPnlUsdt: 0.5,
      openPositions: [...open],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
    openPosition: async () => ({ ok: false, kind: 'SKIP', reason: 'unused' }),
    closePositionManual: async () => {
      closeCalls++;
      if (closeShouldThrow) throw new Error('Market close timeout');
      return {
        tradeId: openPos.tradeId,
        mode: 'LIVE',
        symbol: 'ARCUSDT',
        side: 'LONG',
        won: true,
        exitWon: true,
        r: 1.5,
        priceR: 1.5,
        fundingR: 0,
        slPct: 0.1,
        tpPct: 0.2,
        atrMult: 3,
        rr: 2,
        openedAt: openPos.openedAt,
        time: now,
        barOpenTime: openPos.barOpenTime,
        entry: 1.0,
        fillPrice: 1.0,
        exitPrice: 1.15,
        slippagePct: 0,
        stopLoss: 0.9,
        takeProfit: 1.2,
        qty: 10,
        leverage: 4,
        plannedRiskUsdt: 1.0,
        actualRiskUsdt: 1.0,
        feeUsdt: 0.01,
        fundingUsdt: 0,
        netUsdt: 1.5,
        tpOrderType: 'LIMIT',
        exitReason: 'MANUAL_CLOSE',
        orderId: 'mc-1',
        decimals: 4,
        confidenceScore: 4,
        confidenceTier: 'HIGH',
        checks: null,
        oiChange12h: null,
        takerBuyRatio: null,
      };
    },
    reconcile: async (open) => {
      reconcileCalls++;
      return {
        walletUsdt: 100,
        freeMarginUsdt: 97.5,
        lockedMarginUsdt: 2.5,
        unrealizedPnlUsdt: 0.5,
        openPositions: open.map((p) => ({ ...p, slArmed: true })),
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
  };

  const bot = new BrktBot({
    store,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    sendAlerts: async (a) => void alertsSent.push(...a),
    now: () => now,
    lotRules: seededLots(),
    liveExecutor: executor,
    reconcileIntervalMs: 0,
  });
  await bot.start(DEFAULT_BRKT_SETTINGS);

  // 1. Lease held by another host -> blocks closePositionManual and emits an error incident.
  store.leaseOwner = 'other-host';
  store.leaseUntil = now + 60_000;
  const leasedDenied = await bot.handleAction(
    {
      requestId: 'close-lease-denied',
      action: 'CLOSE_POSITION',
      mode: 'LIVE',
      at: now,
      statusObservedAt: now,
      symbol: 'ARCUSDT',
      tradeId: 'live_ARCUSDT_1',
    },
    now,
  );
  assert.equal(leasedDenied, false);
  assert.equal(closeCalls, 0);
  assert.ok(alertsSent.some((a) => a.type === 'ERROR' && a.title.includes('Live lease unavailable')));

  // 2. Lease available, closePositionManual throws -> emits error alert + directly calls liveExecutor.reconcile (no deadlock!).
  store.leaseOwner = bot.ownerId;
  store.leaseUntil = now + 60_000;
  const failedRes = await bot.handleAction(
    {
      requestId: 'close-throws',
      action: 'CLOSE_POSITION',
      mode: 'LIVE',
      at: now,
      statusObservedAt: now,
      symbol: 'ARCUSDT',
      tradeId: 'live_ARCUSDT_1',
    },
    now,
  );
  assert.equal(failedRes, false);
  assert.equal(closeCalls, 1);
  assert.equal(reconcileCalls, 1, 'directly reconciled SL without deadlocking on botQueue');
  assert.ok(alertsSent.some((a) => a.type === 'ERROR' && a.title.includes('Manual close failed')));

  // 3. Retry succeeds -> recomputes margin to 0 and immediately refreshes balance.
  closeShouldThrow = false;
  const balanceBefore = balanceCalls;
  const closedRes = await bot.handleAction(
    {
      requestId: 'close-ok',
      action: 'CLOSE_POSITION',
      mode: 'LIVE',
      at: now,
      statusObservedAt: now,
      symbol: 'ARCUSDT',
      tradeId: 'live_ARCUSDT_1',
    },
    now,
  );
  assert.equal(closedRes, true);
  assert.equal(balanceCalls, balanceBefore + 1);
  assert.equal(bot.currentStatus()?.live.walletUsdt, 101.5);
  assert.equal(bot.currentStatus()?.live.freeMarginUsdt, 101.5);
  assert.equal(bot.currentStatus()?.live.lockedMarginUsdt, 0);
  await bot.stop();
});

test('BrktBot clamps leverage via getSymbolMaxLeverage before sizing and pre-warms stale LotRulesCache only when active', async () => {
  const store = new FakeBotStore();
  let now = BASE + 3_000;
  let passedLeverage = 0;
  let exchangeInfoCalls = 0;
  const lots = new LotRulesCache(async () => {
    exchangeInfoCalls++;
    return [
      {
        symbol: 'ARCUSDT',
        contractType: 'PERPETUAL',
        quoteAsset: 'USDT',
        status: 'TRADING',
        filters: [
          { filterType: 'LOT_SIZE', stepSize: '0.1', minQty: '0.1', maxQty: '100000' },
          { filterType: 'MARKET_LOT_SIZE', stepSize: '0.1', minQty: '0.1', maxQty: '100000' },
          { filterType: 'MIN_NOTIONAL', notional: '5' },
        ],
      },
    ];
  });

  store.saved.settings = {
    ...DEFAULT_BRKT_BOT_SETTINGS,
    mode: 'LIVE',
    enabled: false,
    leverage: 5,
    riskMode: 'FIXED',
    fixedRiskUsdt: 1.0,
  };

  const executor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    fetchBalance: async () => ({ walletUsdt: 25, freeMarginUsdt: 25 }),
    getSymbolMaxLeverage: async () => 2,
    startupRecover: async () => ({
      walletUsdt: 25,
      freeMarginUsdt: 25,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
    openPosition: async (input) => {
      passedLeverage = input.leverage;
      return { ok: false, kind: 'SKIP', reason: 'captured' };
    },
    closePositionManual: async () => null,
    reconcile: async () => ({
      walletUsdt: 25,
      freeMarginUsdt: 25,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
  };

  const bot = new BrktBot({
    store,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    now: () => now,
    lotRules: lots,
    liveExecutor: executor,
    reconcileIntervalMs: 0,
  });
  await bot.start(DEFAULT_BRKT_SETTINGS);

  // Bot is OFF -> prewarmLotRules is a no-op.
  await bot.prewarmLotRules(now);
  assert.equal(exchangeInfoCalls, 0);

  // Enable Bot -> prewarmLotRules refreshes stale cache once, then skips while fresh.
  store.onSettings({ ...store.saved.settings, enabled: true });
  await bot.enqueue(async () => {});
  await bot.prewarmLotRules(now);
  assert.equal(exchangeInfoCalls, 1);
  await bot.prewarmLotRules(now + 60_000);
  assert.equal(exchangeInfoCalls, 1);
  // Within 10m of 6h TTL -> becomes stale and refreshes proactively.
  await bot.prewarmLotRules(now + 6 * HOUR - 5 * 60_000);
  assert.equal(exchangeInfoCalls, 2);

  // Leverage clamped from 5x -> 2x before sizing and openPosition.
  await bot.onBarSignals({
    candidates: [makeCandidate({ symbol: 'ARCUSDT' })],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.equal(passedLeverage, 2);
  await bot.stop();
});

test('BrktBot seeds paperTrades for UNLOCK, excludes Brkt2, isolates health by preset, clears pendingDemoTrades on reset, and persists cleared unsentAlerts', async () => {
  const now = BASE + 24 * HOUR;
  const makePaper = (
    id: string,
    closedAt: number,
    won: boolean,
    strategyVersion: number,
    symbol = 'ARCUSDT',
    candle = BASE - HOUR,
  ): BrktTradeRecord => ({
    id,
    strategyVersion,
    symbol,
    side: 'LONG',
    pick: { kind: 'volatile', rank: 1 },
    candle,
    openedAt: candle + HOUR,
    closedAt,
    won,
    entry: 1,
    stopLoss: 0.9,
    takeProfit: 1.2,
    slPct: 0.1,
    tpPct: 0.2,
    atrMult: 3,
    rr: 2,
    risk: 1,
    r: won ? 2 : -1,
    fundingR: 0,
    decimals: 4,
  });

  // 22 Brkt2 losses should be ignored completely by Brkt3 forward health!
  const brkt2Losses = Array.from({ length: 22 }, (_, i) => makePaper(`v2-${i}`, BASE + i * HOUR, false, 2));
  // 22 Brkt3 losses trigger Paper health FAILING.
  const brkt3Losses = Array.from({ length: 22 }, (_, i) =>
    makePaper(`v3-${i}`, BASE + i * HOUR, false, BRKT_STRATEGY_VERSION),
  );

  // 1. Brkt2 trades alone do NOT trip health lock.
  const botV2 = new BrktBot({
    store: new FakeBotStore(),
    env: DEMO_ENV,
    now: () => now,
    lotRules: seededLots(),
    reconcileIntervalMs: 0,
  });
  await botV2.start(DEFAULT_BRKT_SETTINGS, brkt2Losses);
  await botV2.reconcile(now);
  assert.equal(botV2.currentStatus()?.locked, false);
  await botV2.stop();

  // 2. Seeded Brkt3 losses lock the bot; UNLOCK immediately after boot records watermark so reconcile does NOT re-lock.
  const lockStore = new FakeBotStore();
  lockStore.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'DEMO', enabled: false };
  const sent: BotAlertDocument[] = [];
  const bot = new BrktBot({
    store: lockStore,
    env: DEMO_ENV,
    sendAlerts: async (alerts) => void sent.push(...alerts),
    now: () => now,
    lotRules: seededLots(),
    reconcileIntervalMs: 0,
  });
  await bot.start(DEFAULT_BRKT_SETTINGS, brkt3Losses);
  await bot.reconcile(now);
  assert.equal(bot.currentStatus()?.locked, true);
  assert.ok(sent.length >= 1, 'CRITICAL lock alert was sent');
  // Post-flush save persisted unsentAlerts: [] immediately so restarting does NOT re-send the alert!
  assert.equal(lockStore.saved.memory?.unsentAlerts.length, 0);

  const sentCountBeforeRestart = sent.length;
  const restarted = new BrktBot({
    store: lockStore,
    env: DEMO_ENV,
    sendAlerts: async (alerts) => void sent.push(...alerts),
    now: () => now + 5_000,
    lotRules: seededLots(),
    reconcileIntervalMs: 0,
  });
  await restarted.start(DEFAULT_BRKT_SETTINGS, brkt3Losses);
  assert.equal(sent.length, sentCountBeforeRestart, 'restarting must not re-send already delivered alerts');

  // UNLOCK uses seeded paperTrades (even while Bot is OFF) and does not re-lock on next reconcile.
  const unlocked = await restarted.handleAction(
    {
      requestId: 'unlock-after-boot',
      action: 'UNLOCK',
      mode: 'DEMO',
      at: now + 6_000,
      statusObservedAt: now + 6_000,
    },
    now + 6_000,
  );
  assert.equal(unlocked, true);
  await restarted.reconcile(now + 36_000);
  assert.equal(restarted.currentStatus()?.locked, false);

  // 3. Preset isolation: 22 old 2R Bot losses do NOT trip FAILING when active preset is switched to 3R.
  const presetStore = new FakeBotStore();
  presetStore.saved.settings = {
    ...DEFAULT_BRKT_BOT_SETTINGS,
    mode: 'DEMO',
    enabled: true,
    syncStrategy: false,
    custom: { ...DEFAULT_BRKT_BOT_SETTINGS.custom, atrMult: 3, rr: 3 },
  };
  presetStore.saved.demoTrades = Array.from({ length: 22 }, (_, i) => ({
    tradeId: `old-2r-${i}`,
    mode: 'DEMO',
    symbol: 'ARCUSDT',
    side: 'LONG',
    won: false,
    exitWon: false,
    r: -1,
    priceR: -1,
    fundingR: 0,
    slPct: 0.1,
    tpPct: 0.2,
    atrMult: 3,
    rr: 2,
    openedAt: BASE - 30 * DAY + i * HOUR,
    time: BASE - 30 * DAY + (i + 1) * HOUR,
    barOpenTime: BASE - 30 * DAY + (i - 1) * HOUR,
    entry: 1,
    fillPrice: 1,
    exitPrice: 0.9,
    slippagePct: 0,
    stopLoss: 0.9,
    takeProfit: 1.2,
    qty: 10,
    leverage: 4,
    plannedRiskUsdt: 1,
    actualRiskUsdt: 1,
    feeUsdt: 0.01,
    fundingUsdt: 0,
    netUsdt: -1,
    tpOrderType: 'LIMIT',
    exitReason: 'STOP_LOSS',
    orderId: null,
    decimals: 4,
    confidenceScore: 4,
    confidenceTier: 'HIGH',
    checks: null,
    oiChange12h: null,
    takerBuyRatio: null,
  }));
  const presetBot = new BrktBot({
    store: presetStore,
    env: DEMO_ENV,
    now: () => now,
    lotRules: seededLots(),
    reconcileIntervalMs: 0,
  });
  await presetBot.start(DEFAULT_BRKT_SETTINGS);
  await presetBot.reconcile(now);
  assert.equal(presetBot.currentStatus()?.locked, false, 'old 2R trades do not falsely lock 3R preset');

  // 4. Matching new closed Paper trade marks demoResults dirty and updates vsPaperR; repeated unchanged poll does 0 saves.
  const matchCandle = BASE - 30 * DAY - HOUR;
  const writesBeforePaper = presetStore.writes.length;
  await presetBot.updatePaperTrades(
    [makePaper('match-1', now - 10_000, true, BRKT_STRATEGY_VERSION, 'ARCUSDT', matchCandle)],
    now,
  );
  assert.ok(presetStore.writes.length > writesBeforePaper);
  assert.notEqual(presetStore.writes.at(-1)?.demoResults?.all.vsPaperR, null);
  const writesAfterPaper = presetStore.writes.length;
  await presetBot.updatePaperTrades(
    [makePaper('match-1', now - 10_000, true, BRKT_STRATEGY_VERSION, 'ARCUSDT', matchCandle)],
    now + 60_000,
  );
  assert.equal(
    presetStore.writes.length,
    writesAfterPaper,
    'unchanged paperTrades produces zero extra writes',
  );

  // 5. RESET_DEMO clears buffered pendingDemoTrades after a failed save.
  let failSave = false;
  const resetStore = new FakeBotStore();
  const origSave = resetStore.save.bind(resetStore);
  resetStore.save = async (changes) => {
    if (failSave) throw new Error('transient firestore error');
    await origSave(changes);
  };
  const resetBot = new BrktBot({
    store: resetStore,
    env: DEMO_ENV,
    now: () => now,
    lotRules: seededLots(),
    fetchFunding: async () => [],
    reconcileIntervalMs: 0,
  });
  await resetBot.start(DEFAULT_BRKT_SETTINGS);
  resetStore.onSettings({ ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'DEMO', enabled: true });
  await resetBot.enqueue(async () => {});
  await resetBot.onBarSignals({
    candidates: [makeCandidate({ symbol: 'ARCUSDT', barOpenTime: now - HOUR, barCloseTime: now - 3_000 })],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  failSave = true;
  await resetBot.handleAction(
    {
      requestId: 'close-buffered',
      action: 'CLOSE_POSITION',
      mode: 'DEMO',
      at: now + 1_000,
      statusObservedAt: now + 1_000,
      symbol: 'ARCUSDT',
      tradeId: resetBot.currentStatus()!.openPositions[0].tradeId,
    },
    now + 1_000,
  );
  failSave = false;
  await resetBot.handleAction(
    {
      requestId: 'reset-after-buffer',
      action: 'RESET_DEMO',
      mode: 'DEMO',
      at: now + 2_000,
      statusObservedAt: now + 2_000,
    },
    now + 2_000,
  );
  assert.equal(resetStore.saved.demoTrades.length, 0, 'RESET_DEMO dropped buffered prior-epoch trades');

  await bot.stop();
  await restarted.stop();
  await presetBot.stop();
  await resetBot.stop();
});

test('PR 1: pre-entry health lock blocks :00 entries, auth hard-lock pauses spam, inFlight drains recovery, and settings sync is race-free', async () => {
  // 1. Pre-entry Layer 1 health lock blocks :00 entries AFTER recovery and BEFORE tryOpenCandidate.
  const healthStore = new FakeBotStore();
  healthStore.saved.settings = {
    ...DEFAULT_BRKT_BOT_SETTINGS,
    mode: 'DEMO',
    enabled: true,
    syncStrategy: true,
    lockOnFailingHealth: true,
  };
  let now = BASE + 3_000;
  // 25 losing Paper trades on default 3x/2R preset push Layer 1 health to FAILING.
  const failingPaper: BrktTradeRecord[] = Array.from({ length: 25 }, (_, i) => ({
    id: `fail-${i}`,
    strategyVersion: BRKT_STRATEGY_VERSION,
    symbol: `P${i}USDT`,
    side: 'LONG',
    pick: { kind: 'volatile', rank: 1 },
    candle: now - (26 - i) * HOUR,
    openedAt: now - (25 - i) * HOUR - 30 * 60_000,
    closedAt: now - (25 - i) * HOUR,
    won: false,
    entry: 1,
    stopLoss: 0.9,
    takeProfit: 1.2,
    slPct: 0.1,
    tpPct: 0.2,
    atrMult: DEFAULT_BRKT_SETTINGS.atrMult,
    rr: DEFAULT_BRKT_SETTINGS.rr,
    risk: 1,
    r: -1,
    fundingR: 0,
    decimals: 4,
  }));
  const healthBot = new BrktBot({
    store: healthStore,
    env: DEMO_ENV,
    now: () => now,
    lotRules: seededLots(),
    fetchFunding: async () => [],
    reconcileIntervalMs: 0,
  });
  await healthBot.start(DEFAULT_BRKT_SETTINGS, failingPaper);
  // Start with lock disabled? No, enabled from start -> turning on syncStrategy / receiving :00 candidate must lock BEFORE opening.
  await healthBot.onBarSignals({
    candidates: [makeCandidate({ symbol: 'ARCUSDT', barOpenTime: now - HOUR, barCloseTime: now - 3_000 })],
    barUpdates: [],
    paperTrades: failingPaper,
    now,
  });
  assert.equal(healthBot.currentStatus()?.locked, true, 'Layer 1 FAILING health locks before :00 entry');
  assert.equal(healthBot.currentStatus()?.openPositions.length, 0, 'blocked :00 candidate must not open');

  // 2. Synchronous updateAppBrktSettings updates effectiveStrategy immediately without blocking and refreshes read-only healthStatus.
  const prevStrat = healthBot.effectiveStrategy();
  healthBot.updateAppBrktSettings({ ...prevStrat, rr: 2.5 });
  assert.equal(healthBot.effectiveStrategy().rr, 2.5, 'effectiveStrategy updates synchronously');
  await healthBot.enqueue(async () => {});
  assert.equal(
    healthBot.currentStatus()?.healthStatus,
    'TOO_EARLY',
    'read-only health status refreshes on preset switch',
  );
  await healthBot.stop();

  // 3. Auth hard-lock (boot + post-startup) stops 30s spam, backs off open positions 3m, clears on UNLOCK, and sets inFlight.
  const authStore = new FakeBotStore();
  authStore.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true };
  let recoverCalls = 0;
  let reconcileCalls = 0;
  let authBroken = true;
  let sawInFlightDuringRecover = false;
  let sawInFlightDuringReconcile = false;
  let liveBotRef: BrktBot | null = null;
  let fakeOpen: BotOpenPosition[] = [];

  const authExec: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    startupRecover: async (savedOpen) => {
      recoverCalls++;
      sawInFlightDuringRecover = liveBotRef?.hasInFlightOrder() === true;
      if (authBroken) {
        return {
          walletUsdt: 0,
          freeMarginUsdt: 0,
          lockedMarginUsdt: 0,
          unrealizedPnlUsdt: 0,
          openPositions: [...savedOpen],
          closedTrades: [],
          errors: [],
          lockReason: 'Binance auth/mode error: -2015 Invalid API-key',
          degradedOutage: true,
          authHardLock: true,
        };
      }
      return {
        walletUsdt: 100,
        freeMarginUsdt: 100,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [...fakeOpen],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
    openPosition: async () => ({ ok: false, kind: 'SKIP', reason: 'unused' }),
    closePositionManual: async () => null,
    reconcile: async (open) => {
      reconcileCalls++;
      sawInFlightDuringReconcile = liveBotRef?.hasInFlightOrder() === true;
      if (authBroken) {
        return {
          walletUsdt: 100,
          freeMarginUsdt: 100,
          lockedMarginUsdt: 0,
          unrealizedPnlUsdt: 0,
          openPositions: [...open],
          closedTrades: [],
          errors: [],
          lockReason: 'Binance auth/mode error: -2015 Invalid API-key',
          degradedOutage: true,
          authHardLock: true,
        };
      }
      return {
        walletUsdt: 100,
        freeMarginUsdt: 100,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [...open],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
  };

  const authBot = new BrktBot({
    store: authStore,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    now: () => now,
    lotRules: seededLots(),
    liveExecutor: authExec,
    reconcileIntervalMs: 0,
  });
  liveBotRef = authBot;
  await authBot.start(DEFAULT_BRKT_SETTINGS);
  assert.equal(sawInFlightDuringRecover, true, 'hasInFlightOrder is true during startupRecover');
  assert.equal(authBot.currentStatus()?.locked, true, 'boot -2015 immediately locks Live');
  assert.equal(
    authBot.currentStatus()?.startupRecovered,
    false,
    'degradedOutage keeps startupRecovered false',
  );
  assert.equal(recoverCalls, 1);

  // Idle reconcile ticks while auth-blocked must NOT spam Binance.
  now += 30_000;
  await authBot.reconcile(now);
  now += 30_000;
  await authBot.reconcile(now);
  assert.equal(recoverCalls, 1, 'idle auth-locked reconcile skips recovery spam');
  assert.equal(reconcileCalls, 0);

  // Fix key + tap UNLOCK -> immediately recovers inside UNLOCK!
  authBroken = false;
  now += 5_000;
  await authBot.handleAction(
    {
      requestId: 'unlock-after-key-fix',
      action: 'UNLOCK',
      mode: 'LIVE',
      at: now,
      statusObservedAt: now,
      expectedLockAt: authBot.currentStatus()!.lockAt ?? undefined,
    },
    now,
  );
  assert.equal(recoverCalls, 2, 'UNLOCK triggers immediate recovery when !startupRecovered');
  assert.equal(authBot.currentStatus()?.startupRecovered, true);
  assert.equal(authBot.currentStatus()?.locked, false);

  // Post-startup auth break (startupRecovered === true): first reconcile hits -2015 -> locks + stops idle hammering!
  authBroken = true;
  now += 30_000;
  await authBot.reconcile(now);
  assert.equal(reconcileCalls, 1);
  assert.equal(authBot.currentStatus()?.locked, true);
  now += 30_000;
  await authBot.reconcile(now);
  now += 30_000;
  await authBot.reconcile(now);
  assert.equal(reconcileCalls, 1, 'post-startup auth-lock stops idle 30s reconcile spam');

  // With an open Live position during auth block: applies 3m backoff and sets inFlight when retrying!
  fakeOpen = [
    {
      tradeId: 'live_OPEN_1',
      mode: 'LIVE',
      symbol: 'OPENUSDT',
      side: 'LONG',
      openedAt: now - HOUR,
      barOpenTime: now - 2 * HOUR,
      qty: 10,
      initialQty: 10,
      stepDecimals: 0,
      entrySignal: 1,
      fillPrice: 1,
      markPrice: 1.01,
      stopLoss: 0.9,
      takeProfit: 1.3,
      slPct: 0.1,
      tpPct: 0.3,
      leverage: 4,
      plannedRiskUsdt: 1,
      actualRiskUsdt: 1,
      marginUsdt: 2.5,
      unrealizedPnlUsdt: 0.1,
      unrealizedR: 0.1,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    },
  ];
  authBot['liveLedger'].open = { OPENUSDT: fakeOpen[0] };
  now += 30_000; // still within 3m backoff from first post-startup auth failure
  await authBot.reconcile(now);
  assert.equal(reconcileCalls, 1, 'open Live position obeys 3m auth backoff');
  now += 3 * 60_000; // past 3m backoff
  authBroken = false;
  await authBot.reconcile(now);
  assert.equal(reconcileCalls, 2, 'retries after 3m backoff and clears auth block on healthy reconcile');
  assert.equal(sawInFlightDuringReconcile, true, 'hasInFlightOrder is true during open-position reconcile');

  await authBot.stop();
});

test('v0.7.7 PR 1: reconcile uses fresh post-queue now, IMMEDIATE_SL without closedTrade does not count exec errors, and locked onBarSignals skips lease renewal', async () => {
  const store = new FakeBotStore();
  let now = BASE + 3_000;
  store.saved.settings = { ...DEFAULT_BRKT_BOT_SETTINGS, mode: 'LIVE', enabled: true };

  let openMode: 'DEFERRED_IMMEDIATE_SL' | 'THROW' | 'LOCK_UNPROTECTED' = 'DEFERRED_IMMEDIATE_SL';
  let reconcileReceivedNow = 0;
  let leaseAcquires = 0;
  const origAcquire = store.acquireOrRenewLease.bind(store);
  store.acquireOrRenewLease = async (ownerId: string, ts: number, ttlMs: number) => {
    leaseAcquires++;
    return origAcquire(ownerId, ts, ttlMs);
  };
  let releaseOpen!: () => void;
  const openGate = new Promise<void>((r) => {
    releaseOpen = r;
  });
  let stallFirstOpen = true;

  const exec: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    fetchBalance: async () => ({ walletUsdt: 100, freeMarginUsdt: 100 }),
    startupRecover: async () => ({
      walletUsdt: 100,
      freeMarginUsdt: 100,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      openPositions: [],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
    }),
    openPosition: async () => {
      if (stallFirstOpen) {
        stallFirstOpen = false;
        await openGate;
      }
      if (openMode === 'DEFERRED_IMMEDIATE_SL') {
        return { ok: false, kind: 'IMMEDIATE_SL', reason: 'SL -2021 immediate close (deferred reconcile)' };
      }
      if (openMode === 'THROW') {
        throw new Error('Unexpected Binance client error');
      }
      return {
        ok: false,
        kind: 'LOCK',
        reason: 'SL failed 3x',
        unprotectedPosition: {
          tradeId: 'live_ARCUSDT_unp',
          mode: 'LIVE',
          symbol: 'ARCUSDT',
          side: 'LONG',
          openedAt: now,
          barOpenTime: BASE,
          qty: 10,
          initialQty: 10,
          stepDecimals: 0,
          entrySignal: 1,
          fillPrice: 1,
          markPrice: 1,
          stopLoss: 0.9,
          takeProfit: 1.2,
          slPct: 0.1,
          tpPct: 0.2,
          leverage: 4,
          plannedRiskUsdt: 1,
          actualRiskUsdt: 1,
          marginUsdt: 2.5,
          unrealizedPnlUsdt: 0,
          unrealizedR: 0,
          slArmed: false,
          tpArmed: false,
          tpOrderType: 'LIMIT',
          decimals: 4,
          confidenceScore: 4,
          confidenceTier: 'HIGH',
        },
      };
    },
    closePositionManual: async () => null,
    reconcile: async (open, _locked, recNow) => {
      reconcileReceivedNow = recNow;
      return {
        walletUsdt: 100,
        freeMarginUsdt: 100,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [...open],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
  };

  const alertsSent: BotAlertDocument[] = [];
  const bot = new BrktBot({
    store,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    sendAlerts: async (a) => void alertsSent.push(...a),
    now: () => now,
    lotRules: seededLots(),
    liveExecutor: exec,
    reconcileIntervalMs: 0,
  });
  await bot.start(DEFAULT_BRKT_SETTINGS);

  // 1. Start onBarSignals (stalled inside openPosition) and queue reconcile() BEFORE clock advances 15s!
  const barPromise = bot.onBarSignals({
    candidates: [makeCandidate({ symbol: 'ARCUSDT', barOpenTime: BASE })],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  const recPromise = bot.reconcile();
  now += 15_000;
  releaseOpen();
  await barPromise;
  await recPromise;
  assert.equal(
    reconcileReceivedNow,
    now,
    'reconcile evaluates now inside enqueue rather than capturing stale pre-queue timestamp',
  );
  assert.equal(
    alertsSent.some((a) => a.title.includes('Order execution error')),
    false,
    'IMMEDIATE_SL with deferred closedTrade must not fall into Order execution error',
  );

  // 2. Unexpected throw from openPosition is caught cleanly without rejecting onBarSignals.
  openMode = 'THROW';
  now = BASE + HOUR + 3_000;
  await bot.onBarSignals({
    candidates: [
      makeCandidate({
        symbol: 'WIFUSDT',
        barOpenTime: BASE,
        barCloseTime: BASE + HOUR - 1,
        openedAt: BASE + HOUR,
        livePrice: 1.0,
      }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.ok(alertsSent.some((a) => a.title.includes('Order execution error')));

  // 3. LOCK with unprotectedPosition recomputes lockedMarginUsdt immediately, and locked onBarSignals skips lease renewals.
  openMode = 'LOCK_UNPROTECTED';
  now = BASE + 2 * HOUR + 3_000;
  await bot.onBarSignals({
    candidates: [
      makeCandidate({
        symbol: 'ARCUSDT',
        barOpenTime: BASE + HOUR,
        barCloseTime: BASE + 2 * HOUR - 1,
        openedAt: BASE + 2 * HOUR,
      }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.equal(bot.currentStatus()?.locked, true);
  assert.equal(
    bot.currentStatus()?.live.lockedMarginUsdt,
    2.5,
    'unprotectedPosition updates lockedMarginUsdt',
  );

  const leasesBeforeLockedBar = leaseAcquires;
  now += 120_000; // past lease renewal threshold
  await bot.onBarSignals({
    candidates: [],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.equal(
    leaseAcquires,
    leasesBeforeLockedBar,
    'locked Live Bot skips unnecessary lease renewal in onBarSignals',
  );

  await bot.stop();
});

test('PR1 follow-up: mid-run recoveryIncomplete updates liveLedger.open and re-gates startupRecovered until healed', async () => {
  let now = BASE;
  let hasPending = false;
  let startupRecoverCalls = 0;
  let nextRecoverIncomplete = true;
  let openCalls = 0;
  const openPosA: BotOpenPosition = {
    tradeId: 'SYMAUSDT-1',
    mode: 'LIVE',
    symbol: 'SYMAUSDT',
    side: 'LONG',
    openedAt: BASE - HOUR,
    barOpenTime: BASE - 2 * HOUR,
    qty: 10,
    initialQty: 10,
    stepDecimals: 0,
    entrySignal: 1,
    fillPrice: 1,
    markPrice: 1.02,
    stopLoss: 0.9,
    takeProfit: 1.2,
    slPct: 0.1,
    tpPct: 0.2,
    leverage: 4,
    plannedRiskUsdt: 1,
    actualRiskUsdt: 1,
    marginUsdt: 2.5,
    unrealizedPnlUsdt: 0.2,
    unrealizedR: 0.2,
    slArmed: true,
    tpArmed: true,
    tpOrderType: 'LIMIT',
    decimals: 4,
    confidenceScore: 4,
    confidenceTier: 'HIGH',
  };

  const store = new FakeBotStore();
  store.saved.settings = {
    ...DEFAULT_BRKT_BOT_SETTINGS,
    enabled: true,
    mode: 'LIVE',
    lockOnFailingHealth: false,
  };
  const liveExecutor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    hasPendingEntries: () => hasPending,
    fetchBalance: async () => ({ walletUsdt: 100, freeMarginUsdt: 97.5 }),
    getSymbolMaxLeverage: async () => 10,
    startupRecover: async () => {
      startupRecoverCalls++;
      return {
        walletUsdt: 100,
        freeMarginUsdt: 97.5,
        lockedMarginUsdt: 2.5,
        unrealizedPnlUsdt: 0.2,
        openPositions: startupRecoverCalls === 1 ? [] : [openPosA],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
        recoveryIncomplete: startupRecoverCalls === 1 ? false : nextRecoverIncomplete,
      };
    },
    openPosition: async () => {
      openCalls++;
      return { ok: false, kind: 'SKIP', reason: 'mock' };
    },
    closePositionManual: async () => null,
    reconcile: async () => ({
      walletUsdt: 100,
      freeMarginUsdt: 97.5,
      lockedMarginUsdt: 2.5,
      unrealizedPnlUsdt: 0.2,
      openPositions: [openPosA],
      closedTrades: [],
      errors: [],
      lockReason: null,
      degradedOutage: false,
      recoveryIncomplete: hasPending,
    }),
  };

  const bot = new BrktBot({
    store,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    sendAlerts: async () => {},
    now: () => now,
    lotRules: seededLots(),
    liveExecutor,
    reconcileIntervalMs: 0,
  });
  await bot.start(DEFAULT_BRKT_SETTINGS);
  assert.equal(bot.currentStatus()?.startupRecovered, true);

  // Mid-run reconcile delegates to startupRecover and returns degradedOutage=false + recoveryIncomplete=true:
  // SYMAUSDT MUST be adopted into liveLedger.open AND startupRecovered MUST flip back to false!
  hasPending = true;
  now += 30_000;
  await bot.reconcile();
  assert.equal(bot.currentStatus()?.openPositions.length, 1);
  assert.equal(bot.currentStatus()?.openPositions[0].symbol, 'SYMAUSDT');
  assert.equal(bot.currentStatus()?.startupRecovered, false);

  // Next :00 bar while recoveryIncomplete stays true -> recoverLiveIfNeeded retries and keeps :00 entries gated!
  now = BASE + HOUR + 3_000;
  await bot.onBarSignals({
    candidates: [
      makeCandidate({
        symbol: 'WIFUSDT',
        barOpenTime: BASE,
        barCloseTime: BASE + HOUR - 1,
        openedAt: BASE + HOUR,
      }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.equal(openCalls, 0, 'new :00 entries stay blocked while recoveryIncomplete persists');
  assert.equal(bot.currentStatus()?.startupRecovered, false);

  // Once recovery heals (recoveryIncomplete=false), startupRecovered flips back to true!
  hasPending = false;
  nextRecoverIncomplete = false;
  now += 30_000;
  await bot.reconcile();
  assert.equal(bot.currentStatus()?.startupRecovered, true);

  await bot.stop();
});

test('Audit follow-up: top-level 503 with pending entry gates :00 entries and same-bar pending halts candidate #2', async () => {
  let now = BASE + 3_000;
  let hasPending = false;
  let failStartupRecover = false;
  let startupRecoverCalls = 0;
  let openedSymbols: string[] = [];

  const store = new FakeBotStore();
  store.saved.settings = {
    ...DEFAULT_BRKT_BOT_SETTINGS,
    enabled: true,
    mode: 'LIVE',
    lockOnFailingHealth: false,
  };
  const liveExecutor: LiveBotExecutor = {
    hasInFlightOrder: () => false,
    hasPendingEntries: () => hasPending,
    fetchBalance: async () => ({ walletUsdt: 100, freeMarginUsdt: 100 }),
    getSymbolMaxLeverage: async () => 10,
    startupRecover: async (savedOpen) => {
      startupRecoverCalls++;
      if (failStartupRecover) {
        return {
          walletUsdt: 100,
          freeMarginUsdt: 100,
          lockedMarginUsdt: 0,
          unrealizedPnlUsdt: 0,
          openPositions: [...savedOpen],
          closedTrades: [],
          errors: [],
          lockReason: null,
          degradedOutage: true,
          recoveryIncomplete: true,
        };
      }
      hasPending = false;
      return {
        walletUsdt: 100,
        freeMarginUsdt: 100,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [...savedOpen],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
        recoveryIncomplete: false,
      };
    },
    openPosition: async (req) => {
      openedSymbols.push(req.candidate.symbol);
      // First candidate leaves a pending entry behind (e.g. deferred immediate SL 503).
      hasPending = true;
      return { ok: false, kind: 'IMMEDIATE_SL', reason: 'deferred close' };
    },
    closePositionManual: async () => null,
    reconcile: async (open) => {
      if (hasPending && failStartupRecover) {
        return {
          walletUsdt: 100,
          freeMarginUsdt: 100,
          lockedMarginUsdt: 0,
          unrealizedPnlUsdt: 0,
          openPositions: [...open],
          closedTrades: [],
          errors: [],
          lockReason: null,
          degradedOutage: true,
          recoveryIncomplete: true,
        };
      }
      return {
        walletUsdt: 100,
        freeMarginUsdt: 100,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        openPositions: [...open],
        closedTrades: [],
        errors: [],
        lockReason: null,
        degradedOutage: false,
      };
    },
  };

  const bot = new BrktBot({
    store,
    env: { ...DEMO_ENV, mainnetApiKey: 'k', mainnetApiSecret: 's' },
    sendAlerts: async () => {},
    now: () => now,
    lotRules: seededLots(),
    liveExecutor,
    reconcileIntervalMs: 0,
  });
  await bot.start(DEFAULT_BRKT_SETTINGS);
  assert.equal(bot.currentStatus()?.startupRecovered, true);
  assert.equal(startupRecoverCalls, 1);

  // 1. Candidate #1 leaves bot-pending.json -> candidate #2 must NOT execute in the same :00 bar!
  await bot.onBarSignals({
    candidates: [
      makeCandidate({
        symbol: 'ARCUSDT',
        rank: 1,
        barOpenTime: BASE - HOUR,
        barCloseTime: BASE - 1,
        openedAt: BASE,
      }),
      makeCandidate({
        symbol: 'WIFUSDT',
        rank: 2,
        barOpenTime: BASE - HOUR,
        barCloseTime: BASE - 1,
        openedAt: BASE,
      }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.deepEqual(openedSymbols, ['ARCUSDT'], 'candidate #2 halted once candidate #1 left pending entry');
  assert.equal(bot.currentStatus()?.startupRecovered, false);

  // 2. Top-level 503 during pending reconcile resets startupRecovered=false even when degradedOutage=true,
  //    and blocks the next :00 bar!
  bot['startupRecovered'] = true;
  failStartupRecover = true;
  now += 30_000;
  await bot.reconcile(now);
  assert.equal(
    bot.currentStatus()?.startupRecovered,
    false,
    'degradedOutage + recoveryIncomplete resets flag',
  );

  openedSymbols = [];
  now = BASE + HOUR + 3_000;
  await bot.onBarSignals({
    candidates: [
      makeCandidate({
        symbol: 'WIFUSDT',
        rank: 1,
        barOpenTime: BASE,
        barCloseTime: BASE + HOUR - 1,
        openedAt: BASE + HOUR,
      }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.deepEqual(openedSymbols, [], 'next :00 bar stays gated while pending recovery fails with 503');

  // 3. Even if startupRecovered is true when :00 fires while hasPending=true, onBarSignals runs startupRecover first!
  bot['startupRecovered'] = true;
  failStartupRecover = true;
  now = BASE + 2 * HOUR + 3_000;
  await bot.onBarSignals({
    candidates: [
      makeCandidate({
        symbol: 'WIFUSDT',
        rank: 1,
        barOpenTime: BASE + HOUR,
        barCloseTime: BASE + 2 * HOUR - 1,
        openedAt: BASE + 2 * HOUR,
      }),
    ],
    barUpdates: [],
    paperTrades: [],
    now,
  });
  assert.deepEqual(openedSymbols, [], 'onBarSignals forces pending recovery before opening new :00 entries');
  assert.equal(bot.currentStatus()?.startupRecovered, false);

  // 4. Once pending recovery heals, startupRecovered flips back to true!
  failStartupRecover = false;
  now += 30_000;
  await bot.reconcile(now);
  assert.equal(bot.currentStatus()?.startupRecovered, true);

  await bot.stop();
});
