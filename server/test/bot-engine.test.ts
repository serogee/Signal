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
