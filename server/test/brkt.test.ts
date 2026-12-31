import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import {
  fetchBrktMetricsForSignalBars,
  fetchLongShortForSignalBars,
  parseVisionDailyMetricsAll,
  parseVisionDailyMetricsCsv,
  resetLimits,
} from '../src/binance/client.ts';
import { brktEntryAlert, sampleBrktAlert, type BrktAlert } from '../src/brkt/alerts.ts';
import { BrktCoinHistory, collectBrkt3CandidateBarTimes, replayBrktCandles } from '../src/brkt/history.ts';
import { DEFAULT_BRKT_SETTINGS, readBrktSettings } from '../src/brkt/settings.ts';
import {
  adaptiveSlPct,
  checkFormingBreakout,
  checkOpenTradeExit,
  evaluateBrktBar,
  smaAtr,
} from '../src/brkt/strategy.ts';
import { summarizeBrkt } from '../src/brkt/summary.ts';
import {
  BRKT_STRATEGY_VERSION,
  brktBreakEven,
  brktFundingR,
  brktResultOf,
  type BrktTradeRecord,
} from '../src/brkt/trades.ts';
import { BrktWatcher, type BrktChanges, type BrktInputs, type BrktSaved } from '../src/brkt/watcher.ts';
import { priceRules } from '../src/price.ts';
import { Server, type BrktStore, type LiveInputs, type Store } from '../src/run/server.ts';
import type { Changes, Saved, SavedScan } from '../src/run/watcher.ts';
import { ALTCOINS, type Market } from '../src/scan/market.ts';
import { DEFAULT_SETTINGS } from '../src/settings.ts';
import type { Candle, RawCandle } from '../src/strategy/candles.ts';
import { FakeBinance } from './support/fake-binance.ts';

const HOUR = 3_600_000;
const DAY = 86_400_000;
const DAY0 = Date.UTC(2026, 11, 16, 0, 0, 0);
const RULES = priceRules('0.0001');
const NEUTRAL: Market = { alt14: 0, btc7: 0, btc30: 0 };

beforeEach(resetLimits);

function candle(
  openTime: number,
  open: number,
  high: number,
  low: number,
  close: number,
  step = HOUR,
  takerBuyShare = 0.5,
): Candle {
  const quoteVolume = 5e6;
  return {
    openTime,
    closeTime: openTime + step - 1,
    open,
    high,
    low,
    close,
    quoteVolume,
    takerBuyQuoteVolume: quoteVolume * takerBuyShare,
  };
}

function rawCandle(c: Candle): RawCandle {
  return [
    c.openTime,
    `${c.open}`,
    `${c.high}`,
    `${c.low}`,
    `${c.close}`,
    '1',
    c.closeTime,
    `${c.quoteVolume}`,
    10,
    '0.5',
    c.takerBuyQuoteVolume !== undefined ? `${c.takerBuyQuoteVolume}` : `${c.quoteVolume * 0.5}`,
  ];
}

test('Brkt defaults match the frozen 3+0 handoff and validate bounds', () => {
  assert.deepEqual(readBrktSettings(undefined), DEFAULT_BRKT_SETTINGS);
  assert.deepEqual(readBrktSettings({}), DEFAULT_BRKT_SETTINGS);
  assert.deepEqual(
    [
      DEFAULT_BRKT_SETTINGS.volCoins,
      DEFAULT_BRKT_SETTINGS.spikeCoins,
      DEFAULT_BRKT_SETTINGS.maxOpen,
      DEFAULT_BRKT_SETTINGS.maxPerSide,
      DEFAULT_BRKT_SETTINGS.btcRiseFilter,
      DEFAULT_BRKT_SETTINGS.risk,
      DEFAULT_BRKT_SETTINGS.minSl,
      DEFAULT_BRKT_SETTINGS.maxSl,
    ],
    [3, 0, 6, 3, false, 0.65, 0.02, 0.12],
  );

  const custom = readBrktSettings({
    maxSl: 8,
    minSl: 3,
    maxOpen: 5,
    alerts: { forming: true, stopLoss: false },
  });
  assert.deepEqual(
    [
      custom.minSl,
      custom.maxSl,
      custom.maxOpen,
      custom.alerts.forming,
      custom.alerts.takeProfit,
      custom.alerts.stopLoss,
    ],
    // Legacy maxSl: 8 is silently coerced to the locked Brkt3 invariant 12% (0.12).
    [0.03, 0.12, 5, true, true, false],
  );
  const legacyClosed = readBrktSettings({ alerts: { closed: false } });
  assert.deepEqual([legacyClosed.alerts.takeProfit, legacyClosed.alerts.stopLoss], [false, false]);

  for (const raw of [
    { enabled: 'yes' },
    { atrLen: 7 },
    { atrMult: 0 },
    { rr: 12 },
    { minSl: 15, maxSl: 10 },
    { maxSl: 30 },
    { risk: -1 },
    { maxOpen: 4 },
    { volCoins: 4 },
    { spikeCoins: 3 },
    { btcRiseFilter: 'no' },
    { muted: 'ARCUSDT' },
  ]) {
    assert.throws(() => readBrktSettings(raw), /The Brkt setting/);
  }
});

test('SMA ATR(14) and zero-lookahead 1h rolling-24h breakout match backtest math to 1e-12', () => {
  // 24 closed bars before breakout: flat range [1.00, 1.03], close 1.01 -> TR = 0.03 every bar -> SMA ATR = 0.03
  const bars: Candle[] = [];
  for (let i = 0; i < 24; i++) {
    bars.push(candle(DAY0 + i * HOUR, 1.01, 1.03, 1.0, 1.01));
  }
  // Bar 24 closes above rolling 24h high (1.03): open 1.01, high 1.08, low 1.01, close 1.06 -> TR = 0.07
  bars.push(candle(DAY0 + 24 * HOUR, 1.01, 1.08, 1.01, 1.06, HOUR, 0.6));
  const atr = smaAtr(bars, 14);
  const expectedAtr = (13 * 0.03 + 0.07) / 14;
  assert.ok(Math.abs(atr[24] - expectedAtr) < 1e-12);

  const signal = evaluateBrktBar({
    candles: bars,
    market: NEUTRAL,
    settings: DEFAULT_BRKT_SETTINGS,
    rules: RULES,
  });
  assert.ok(signal);
  assert.equal(signal.side, 'LONG');
  assert.equal(signal.level, 1.03);
  const expectedSl = (3 * expectedAtr) / 1.06;
  assert.ok(Math.abs(signal.slPct - expectedSl) < 1e-12);
  assert.ok(Math.abs(signal.tpPct - expectedSl * 2) < 1e-12);
  assert.equal(signal.openedAt, DAY0 + 25 * HOUR);

  // Staying below the new rolling 24h high (1.08) on bar 25 must NOT trigger.
  bars.push(candle(DAY0 + 25 * HOUR, 1.06, 1.075, 1.05, 1.07, HOUR, 0.6));
  assert.equal(
    evaluateBrktBar({
      candles: bars,
      market: NEUTRAL,
      settings: DEFAULT_BRKT_SETTINGS,
      rules: RULES,
    }),
    null,
  );

  // Adaptive SL clamps to [2%, 12%].
  assert.equal(adaptiveSlPct(0.001, 1, DEFAULT_BRKT_SETTINGS), 0.02);
  assert.equal(adaptiveSlPct(0.1, 1, DEFAULT_BRKT_SETTINGS), 0.12);
});

test('daily market filters allow BTC bull longs when btc30 is off and block crash days', () => {
  const bars: Candle[] = Array.from({ length: 24 }, (_, i) => candle(DAY0 + i * HOUR, 1, 1.02, 0.98, 1));
  bars.push(candle(DAY0 + 24 * HOUR, 1, 1.07, 1, 1.06, HOUR, 0.6));

  // btc30 > +15% does NOT block longs under default Brkt3 settings (btcRiseFilter: false).
  assert.ok(
    evaluateBrktBar({
      candles: bars,
      market: { alt14: 0.05, btc7: 0.02, btc30: 0.25 },
      settings: DEFAULT_BRKT_SETTINGS,
      rules: RULES,
    }),
  );
  // Turning btcRiseFilter on directly on settings blocks longs.
  assert.equal(
    evaluateBrktBar({
      candles: bars,
      market: { alt14: 0.05, btc7: 0.02, btc30: 0.25 },
      settings: { ...DEFAULT_BRKT_SETTINGS, btcRiseFilter: true },
      rules: RULES,
    }),
    null,
  );
  // btc7 < -5% blocks all entries.
  assert.equal(
    evaluateBrktBar({
      candles: bars,
      market: { alt14: 0, btc7: -0.06, btc30: 0 },
      settings: DEFAULT_BRKT_SETTINGS,
      rules: RULES,
    }),
    null,
  );
  // alt14 <= -10% blocks longs.
  assert.equal(
    evaluateBrktBar({
      candles: bars,
      market: { alt14: -0.1, btc7: 0, btc30: 0 },
      settings: DEFAULT_BRKT_SETTINGS,
      rules: RULES,
    }),
    null,
  );
});

test('stop-first exit, R accounting, funding R, and summary backtest mark', () => {
  const trade = { side: 'LONG' as const, stopLoss: 0.92, takeProfit: 1.16 };
  const both = candle(DAY0, 1.0, 1.2, 0.9, 1.15);
  assert.deepEqual(checkOpenTradeExit(trade, both), { won: false, closedAt: both.closeTime });

  const winR = brktResultOf(true, 0.1, 0.2);
  const lossR = brktResultOf(false, 0.1, 0.2);
  assert.ok(Math.abs(winR - (0.2 - 0.0012) / 0.1) < 1e-12);
  assert.ok(Math.abs(lossR - -(0.1 + 0.002) / 0.1) < 1e-12);
  assert.ok(Math.abs(brktFundingR('SHORT', [0.0005, 0.0005], 0.1) - 0.01) < 1e-12);
  assert.ok(Math.abs(brktFundingR('LONG', [0.0005, 0.0005], 0.1) + 0.01) < 1e-12);
  assert.ok(Math.abs(brktBreakEven(DEFAULT_BRKT_SETTINGS) - 0.3391) < 0.001);

  const now = Date.UTC(2026, 11, 16, 18, 0);
  const closed: BrktTradeRecord[] = [
    {
      id: 'A-1',
      strategyVersion: BRKT_STRATEGY_VERSION,
      symbol: 'AUSDT',
      side: 'SHORT',
      pick: { kind: 'volatile', rank: 1 },
      candle: now - 8 * HOUR,
      openedAt: now - 7 * HOUR,
      closedAt: now - 4 * HOUR,
      won: true,
      entry: 1,
      stopLoss: 1.08,
      takeProfit: 0.84,
      slPct: 0.08,
      tpPct: 0.16,
      risk: 0.6,
      r: brktResultOf(true, 0.08, 0.16),
      fundingR: 0.02,
      decimals: 4,
    },
    {
      id: 'B-1',
      strategyVersion: BRKT_STRATEGY_VERSION,
      symbol: 'BUSDT',
      side: 'LONG',
      pick: { kind: 'volatile', rank: 2 },
      candle: now - 6 * HOUR,
      openedAt: now - 5 * HOUR,
      closedAt: now - 2 * HOUR,
      won: false,
      entry: 1,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      risk: 0.6,
      r: brktResultOf(false, 0.1, 0.2),
      fundingR: 0,
      decimals: 4,
    },
    {
      id: 'C-old',
      strategyVersion: BRKT_STRATEGY_VERSION,
      symbol: 'CUSDT',
      side: 'SHORT',
      pick: { kind: 'volatile', rank: 1 },
      candle: now - 45 * DAY,
      openedAt: now - 45 * DAY + HOUR,
      closedAt: now - 44 * DAY,
      won: true,
      entry: 1,
      stopLoss: 1.09,
      takeProfit: 0.82,
      slPct: 0.09,
      tpPct: 0.18,
      risk: 0.6,
      r: brktResultOf(true, 0.09, 0.18),
      fundingR: 0,
      decimals: 4,
    },
    {
      id: 'LEGACY-V1-EXCLUDED',
      symbol: 'OLDUSDT',
      side: 'SHORT',
      pick: { kind: 'volatile', rank: 1 },
      candle: now - 4 * HOUR,
      openedAt: now - 3 * HOUR,
      closedAt: now - HOUR,
      won: true,
      entry: 1,
      stopLoss: 1.08,
      takeProfit: 0.84,
      slPct: 0.08,
      tpPct: 0.16,
      risk: 0.6,
      r: brktResultOf(true, 0.08, 0.16),
      fundingR: 0,
      decimals: 4,
    },
  ];
  const summary = summarizeBrkt(closed, DEFAULT_BRKT_SETTINGS, now);
  assert.equal(summary.backtest, 0.45);
  assert.equal(summary.minConfidence, 'MED');
  assert.equal(summary.day.trades, 2);
  assert.equal(summary.day.won, 1);
  assert.equal(summary.month.trades, 2);
  assert.equal(summary.all.trades, 3);
  assert.equal(summary.all.won, 2);
  assert.equal(summary.all.from, now - 44 * DAY);
  // Daily buckets aggregate same-day trades and sum to exact period totals chronologically.
  assert.equal(summary.day.daily.length, 1);
  assert.equal(summary.day.daily[0].won, 1);
  assert.equal(summary.day.daily[0].lost, 1);
  assert.ok(Math.abs(summary.day.daily[0].r - summary.day.r) < 1e-12);
  assert.equal(summary.all.daily.length, 2);
  assert.ok(summary.all.daily[0].day < summary.all.daily[1].day);
  const allDailyR = summary.all.daily.reduce((acc, d) => acc + d.r, 0);
  const allDailyTrades = summary.all.daily.reduce((acc, d) => acc + d.won + d.lost, 0);
  assert.ok(Math.abs(allDailyR - summary.all.r) < 1e-12);
  assert.equal(allDailyTrades, summary.all.trades);
  assert.ok(Math.abs(summary.day.avgStopPct! - 0.09) < 1e-12);
  assert.equal(summary.day.avgHoldMs, 3 * HOUR);
  assert.equal(summary.day.recent[0].openedAt, now - 5 * HOUR);
  assert.equal(summary.day.recent[0].entry, 1);
  assert.equal(summary.day.recent[0].stopLoss, 0.9);
  assert.equal(summary.day.recent[0].takeProfit, 1.2);
  assert.equal(summary.day.recent[0].tpPct, 0.2);
  assert.equal(summary.day.recent[0].decimals, 4);
  assert.ok(Math.abs(summary.day.recent[1].fundingR - 0.02) < 1e-12);
  // Legacy trades without confidence are skipped by byTier / allByTier rather than binned into LOW.
  assert.equal(summary.allByTier.low.trades, 0);
  assert.equal(summary.allByTier.med.trades, 0);
  assert.equal(summary.allByTier.high.trades, 0);
  assert.equal(
    summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, minConfidence: 'LOW' }, now).backtest,
    0.409,
  );
  assert.equal(
    summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, minConfidence: 'HIGH' }, now).backtest,
    0.453,
  );
  assert.equal(
    summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, maxOpen: 5, maxPerSide: 0 }, now).backtest,
    0.445,
  );
  assert.equal(
    summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, maxOpen: 3, maxPerSide: 0 }, now).backtest,
    0.449,
  );
  assert.equal(
    summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, maxOpen: 0, maxPerSide: 0 }, now).backtest,
    0.444,
  );
  assert.equal(
    summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, maxOpen: 6, maxPerSide: 3 }, now).backtest,
    0.45,
  );
  assert.equal(summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, rr: 2.25 }, now).backtest, 0.429);
  assert.equal(summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, rr: 2.5 }, now).backtest, 0.4);
  assert.equal(summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, rr: 3 }, now).backtest, 0.359);
  assert.equal(
    summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, rr: 3, maxOpen: 5, maxPerSide: 0 }, now).backtest,
    0.365,
  );
  assert.equal(summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, volCoins: 2 }, now).backtest, null);
  assert.equal(summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, btcRiseFilter: true }, now).backtest, null);
});

test('forming breakout fires only at or after minute 50', () => {
  const closed = Array.from({ length: 24 }, (_, i) => candle(DAY0 + i * HOUR, 1, 1.02, 0.98, 1));
  const live = candle(DAY0 + 24 * HOUR, 1, 1.08, 1, 1.06, HOUR, 0.6);
  assert.equal(
    checkFormingBreakout(
      closed,
      live,
      1.05,
      0.95,
      NEUTRAL,
      DEFAULT_BRKT_SETTINGS,
      RULES,
      DAY0 + 24 * HOUR + 49 * 60_000,
    ),
    null,
  );
  const forming = checkFormingBreakout(
    closed,
    live,
    1.05,
    0.95,
    NEUTRAL,
    DEFAULT_BRKT_SETTINGS,
    RULES,
    DAY0 + 24 * HOUR + 50 * 60_000,
  );
  assert.equal(forming?.side, 'LONG');
});

test('BrktWatcher logs deterministic :00 trades, handles maxOpen cap, day-1 fallback, and funding on close', async (t) => {
  const h1BySymbol = new Map<string, Candle[]>();
  const d1BySymbol = new Map<string, Candle[]>();
  const makeBase = (sym: string, breakHour: number, breakDir: 'LONG' | 'SHORT') => {
    const h1: Candle[] = [];
    for (let i = -24; i < 24; i++) {
      const openTime = DAY0 + i * HOUR;
      if (i < breakHour) {
        h1.push(candle(openTime, 1, 1.015, 0.985, 1));
      } else if (i === breakHour) {
        h1.push(
          breakDir === 'LONG'
            ? candle(openTime, 1, 1.08, 1, 1.07, HOUR, 0.6)
            : candle(openTime, 1, 1, 0.92, 0.93, HOUR, 0.4),
        );
      } else if (i === breakHour + 3) {
        // Hits TP on bar breakHour + 3
        h1.push(
          breakDir === 'LONG'
            ? candle(openTime, 1.07, 1.4, 1.05, 1.35)
            : candle(openTime, 0.93, 0.95, 0.6, 0.65),
        );
      } else {
        h1.push(
          breakDir === 'LONG'
            ? candle(openTime, 1.07, 1.09, 1.05, 1.08)
            : candle(openTime, 0.93, 0.95, 0.91, 0.92),
        );
      }
    }
    h1BySymbol.set(sym, h1);
    d1BySymbol.set(sym, [
      candle(DAY0 - 2 * DAY, 1, 1.04, 0.96, 1, DAY),
      candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY),
      candle(DAY0, 1, 1.08, 0.92, 1.05, DAY),
    ]);
  };
  makeBase('ARCUSDT', 1, 'SHORT');
  makeBase('PIPPINUSDT', 1, 'LONG');

  let now = DAY0 + 30 * 60_000; // 00:30 UTC (baseline check)
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    const sym = searchParams.get('symbol') ?? '';
    if (pathname === '/fapi/v1/klines') {
      const interval = searchParams.get('interval');
      const src = interval === '1d' ? d1BySymbol.get(sym)! : h1BySymbol.get(sym)!;
      const filtered = src.filter((c) => c.openTime <= now);
      return Response.json(filtered.map(rawCandle));
    }
    if (pathname === '/fapi/v1/fundingRate') {
      // Include a jittered +5ms entry-hour settlement (02:00:00.005) to verify the 60s grace window excludes it.
      return Response.json([
        { fundingTime: DAY0 + 2 * HOUR + 5, fundingRate: '-0.5' },
        { fundingTime: DAY0 + 3 * HOUR, fundingRate: '0.001' },
      ]);
    }
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      const ratio = sym === 'ARCUSDT' ? '1.85' : '0.65';
      return Response.json([{ timestamp: DAY0 + HOUR, longShortRatio: ratio }]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      return Response.json([
        { timestamp: DAY0 - 11 * HOUR, sumOpenInterest: '1000' },
        { timestamp: DAY0 - 12 * HOUR, sumOpenInterest: '1000' },
        { timestamp: DAY0, sumOpenInterest: '1040' },
        { timestamp: DAY0 + HOUR, sumOpenInterest: '1050' },
      ]);
    }
    return new Response('', { status: 404 });
  });

  // Intentionally omit prevHigh/prevLow on ARCUSDT to test day-1 fallback; PIPPINUSDT at $60M passes V50!
  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['ARCUSDT', 'PIPPINUSDT'],
      coins: [
        { symbol: 'ARCUSDT', volume: 5e7, volumeRatio: 1.5, change: 0.05, swing: 0.25 },
        {
          symbol: 'PIPPINUSDT',
          volume: 6e7,
          volumeRatio: 1.2,
          change: 0.03,
          swing: 0.2,
          prevHigh: 1.05,
          prevLow: 0.95,
        },
      ],
    },
    rules: { ARCUSDT: RULES, PIPPINUSDT: RULES },
  };

  const watcher = new BrktWatcher({ memory: null, trades: [] });
  const inputs: BrktInputs = { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] };

  // Check 1 at 00:30: baselines without retroactive entries, publishes live R24 range (1.015 / 0.985) + OI gate!
  const c0 = await watcher.check(scan, inputs, now);
  assert.equal(c0.live.coins[0].prevHigh, 1.015);
  assert.equal(c0.live.coins[0].prevLow, 0.985);
  assert.equal(c0.live.coins[0].brkt3?.vol50Passed, true);
  assert.equal(c0.live.coins[0].brkt3?.oiPassed, true);
  assert.equal(c0.trades.length, 0);

  // Check 2 at 02:00:03 UTC: bar 01:00 closed -> ARCUSDT SHORT (4/5 HIGH) and PIPPINUSDT LONG (3/5 MED) trigger under Med+.
  now = DAY0 + 2 * HOUR + 3000;
  const c1 = await watcher.check(scan, inputs, now);
  assert.equal(c1.trades.length, 2);
  assert.equal(c1.trades[0].openedAt, DAY0 + 2 * HOUR);
  assert.equal(c1.trades[0].strategyVersion, BRKT_STRATEGY_VERSION);
  assert.equal(c1.trades.find((tr) => tr.symbol === 'ARCUSDT')?.confidence?.tier, 'HIGH');
  assert.equal(c1.trades.find((tr) => tr.symbol === 'PIPPINUSDT')?.confidence?.tier, 'MED');
  assert.equal(c1.live.coins.find((c) => c.symbol === 'ARCUSDT')?.status, 'TRIGGERED');
  assert.equal(c1.live.coins.find((c) => c.symbol === 'ARCUSDT')?.confidence?.score, 4);
  assert.equal(c1.live.coins.find((c) => c.symbol === 'ARCUSDT')?.confidence?.checks.retailTrapped, true);
  assert.equal(c1.live.openCount, 2);
  assert.equal(c1.alerts.filter((a) => a.type === 'ENTRY').length, 2);
  assert.equal(c1.alerts.find((a) => a.type === 'ENTRY')?.scoreMax, 5);

  // Check 3 at 03:05 UTC (> 60m after entry): status shifts from TRIGGERED to IN_TRADE!
  now = DAY0 + 3 * HOUR + 5 * 60_000;
  const c2 = await watcher.check(scan, inputs, now);
  assert.equal(c2.live.coins.find((c) => c.symbol === 'ARCUSDT')?.status, 'IN_TRADE');

  // Check 4 at 05:00:03 UTC: bar 04:00 closed hitting TP -> both close with real fundingR!
  now = DAY0 + 5 * HOUR + 3000;
  const c3 = await watcher.check(scan, inputs, now);
  assert.equal(c3.live.openCount, 0);
  const arcClosed = c3.trades.find((tr) => tr.symbol === 'ARCUSDT')!;
  assert.equal(arcClosed.won, true);
  assert.ok(arcClosed.fundingR > 0, 'short receives positive funding');
  assert.equal(c3.alerts.filter((a) => a.type === 'CLOSED').length, 2);
  assert.equal(c3.results?.week.trades, 2);
  assert.equal(c3.results?.week.won, 2);
});

test('a failing Brkt store never interrupts V5 checks, saves, or alerts', async (t) => {
  const NOW = Date.UTC(2026, 11, 16, 6, 30, 10);
  const COINS = Array.from({ length: 12 }, (_, i) => `COIN${i}USDT`);
  t.mock.timers.enable({ apis: ['Date'], now: NOW });
  const binance = new FakeBinance(NOW, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', binance.fetch);

  const v5Saves: Changes[] = [];
  let v5Changed: (inputs: LiveInputs) => void = () => {};
  let brktChanged: (inputs: BrktInputs) => void = () => {};
  let brktSaveAttempts = 0;

  const brktStore: BrktStore = {
    load: async (): Promise<BrktSaved> => ({ memory: null, trades: [] }),
    watch: (cb) => {
      brktChanged = cb;
    },
    save: async (_changes: BrktChanges) => {
      brktSaveAttempts++;
      throw new Error('Brkt firestore error');
    },
    deleteOld: async () => {},
  };

  const store: Store = {
    load: async (): Promise<Saved> => ({ memory: null, scan: null, orders: [], trades: [] }),
    watch: (cb) => {
      v5Changed = cb;
    },
    save: async (changes: Changes) => {
      v5Saves.push(changes);
    },
    saveProgress: async () => {},
    deleteOld: async () => {},
    brkt: brktStore,
  };

  const log: string[] = [];
  const server = new Server(
    store,
    async () => {},
    (line) => log.push(line),
    null,
    null,
    async () => {},
  );
  await server.start();
  t.after(() => server.stop());

  brktChanged({ settings: DEFAULT_BRKT_SETTINGS, watchlist: [] });
  v5Changed({
    settings: { ...DEFAULT_SETTINGS, altFilter: false, btcFilter: false, btcRiseFilter: false },
    watchlist: [],
    rescanAt: 0,
  });
  while (server['running']) await server['running'];

  assert.equal(v5Saves.length, 1, 'V5 saved cleanly despite Brkt failure');
  assert.ok(brktSaveAttempts >= 1);
  assert.ok(log.some((line) => line.includes('[Brkt3]') && line.includes('Firebase did not answer')));
});

test('Brkt history replay enforces the 50M volume floor, R24, Taker52, CTOI12M5, and unmasked Pass 1', () => {
  const h1: Candle[] = [];
  const d1: Candle[] = [
    { ...candle(DAY0 - 2 * DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 60_000_000 },
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 60_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.95, 1, DAY), quoteVolume: 60_000_000 },
  ];
  // 24 warmup bars [0..23], bar 24 breaks LONG (taker 60%), bar 26 hits TP; bar 28 breaks LONG again!
  for (let i = 0; i < 32; i++) {
    const openTime = DAY0 + i * HOUR;
    if (i < 24) h1.push(candle(openTime, 1, 1.02, 0.98, 1, HOUR, 0.5));
    else if (i === 24) h1.push(candle(openTime, 1, 1.08, 1, 1.07, HOUR, 0.6));
    else if (i === 25) h1.push(candle(openTime, 1.07, 1.09, 1.05, 1.07, HOUR, 0.5));
    else if (i === 26) h1.push(candle(openTime, 1.07, 1.11, 1.06, 1.1, HOUR, 0.6));
    else if (i === 27) h1.push(candle(openTime, 1.1, 1.11, 1.08, 1.09, HOUR, 0.5));
    else if (i === 28) h1.push(candle(openTime, 1.09, 1.5, 1.08, 1.45, HOUR, 0.5));
    else h1.push(candle(openTime, 1.45, 1.46, 1.44, 1.45, HOUR, 0.5));
  }
  const bar24 = DAY0 + 24 * HOUR;
  const bar26 = DAY0 + 26 * HOUR;
  // Pass-1 unmasked candidate scan collects BOTH bar 24 and bar 26 (even though bar 26 sits inside bar 24's trade!).
  const cands = collectBrkt3CandidateBarTimes(h1, d1, [], [], DEFAULT_BRKT_SETTINGS, RULES, DAY0);
  assert.deepEqual(cands, [bar24, bar26]);

  // If bar 24 fails OI (-10% < -5%) while bar 26 passes OI (+2%), Pass 2 MUST enter on bar 26 (unmasked!).
  const oiMap = new Map<number, number>([
    [bar24 - 12 * HOUR, 1000],
    [bar24, 900],
    [bar26 - 12 * HOUR, 1000],
    [bar26, 1020],
  ]);
  const replay = replayBrktCandles(h1, d1, [], [], DEFAULT_BRKT_SETTINGS, RULES, DAY0, undefined, oiMap);
  assert.ok(replay);
  assert.equal(replay.closed.length, 1);
  assert.equal(replay.closed[0].time, bar26 + HOUR);
  assert.equal(replay.closed[0].closedAt, DAY0 + 29 * HOUR);
  assert.equal((replay.closed[0].closedAt! - replay.closed[0].time) % HOUR, 0);
  assert.equal(replay.closed[0].won, true);
  assert.equal(replay.closed[0].oiChange12h, 0.02);
  assert.equal(replay.closed[0].takerBuyRatio, 0.6);

  // Days below the $50M volume floor ($40M) are skipped in 1-year coin replay.
  const thinD1: Candle[] = [
    { ...candle(DAY0 - 2 * DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 40_000_000 },
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 40_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.95, 1, DAY), quoteVolume: 40_000_000 },
  ];
  const thinReplay = replayBrktCandles(
    h1,
    thinD1,
    [],
    [],
    DEFAULT_BRKT_SETTINGS,
    RULES,
    DAY0,
    undefined,
    oiMap,
  );
  assert.ok(thinReplay);
  assert.equal(thinReplay.closed.length, 0);
  assert.equal(thinReplay.open, null);

  const hist = new BrktCoinHistory(async () => replay);
  assert.ok(hist);

  const sampleAlerts: BrktAlert[] = [
    sampleBrktAlert('entry', DAY0),
    sampleBrktAlert('closed', DAY0),
    sampleBrktAlert('forming', DAY0),
    sampleBrktAlert('test', DAY0),
  ];
  const trade: BrktTradeRecord = {
    id: 'ARCUSDT-1',
    symbol: 'ARCUSDT',
    side: 'SHORT',
    pick: { kind: 'volatile', rank: 1 },
    candle: DAY0,
    openedAt: DAY0 + HOUR,
    closedAt: null,
    won: null,
    entry: 0.0494,
    stopLoss: 0.05355,
    takeProfit: 0.0411,
    slPct: 0.084,
    tpPct: 0.168,
    risk: 0.6,
    r: null,
    fundingR: 0,
    decimals: 5,
  };
  const draft = brktEntryAlert(trade, DEFAULT_BRKT_SETTINGS, DAY0 + HOUR + 3000);
  const serialized = JSON.stringify([...sampleAlerts, draft]);
  assert.ok(!serialized.includes('\u00b7'), 'no middle dot in Brkt alerts');
  assert.ok(!serialized.includes('\u2014'), 'no em dash in Brkt alerts');
});

test('shadow trades run independently alongside active trades, feed 365d allByTier, and respect maxOpen fairness', async (t) => {
  // Hour 1: weak thin LONG (1/4 LOW -> shadowTrade); Hour 3: strong SHORT on the same coin (3/4 HIGH -> active trade).
  // Hour 4: hits shadow LONG SL (0.91) while SHORT stays open; Hour 5: hits SHORT TP (0.70).
  const h1: Candle[] = [];
  for (let i = -25; i < 10; i++) {
    const openTime = DAY0 + i * HOUR;
    if (i < 1) {
      h1.push(candle(openTime, 1, 1.01, 0.99, 1));
    } else if (i === 1) {
      // Weak LONG poke above R24 high (1.01 -> 1.015) with valid taker 60% -> 1/5 LOW (shadowTrade)
      h1.push(candle(openTime, 1.0, 1.02, 1.0, 1.015, HOUR, 0.6));
    } else if (i === 2) {
      // Pulls back inside range without hitting shadow SL (~0.954)
      h1.push(candle(openTime, 1.01, 1.01, 0.99, 1.0));
    } else if (i === 3) {
      // Decisive SHORT break below R24 low (0.99 -> 0.925) with taker 38% -> 4/5 HIGH active trade & hits shadow LONG SL!
      h1.push(candle(openTime, 0.99, 0.995, 0.92, 0.925, HOUR, 0.38));
    } else if (i === 4) {
      // Active SHORT hits TP (below ~0.74)
      h1.push(candle(openTime, 0.92, 0.93, 0.7, 0.72));
    } else {
      h1.push(candle(openTime, 0.72, 0.74, 0.71, 0.73));
    }
  }
  const d1: Candle[] = [
    candle(DAY0 - 2 * DAY, 1, 1.04, 0.96, 1, DAY),
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 50_000_000 },
    candle(DAY0, 1, 1.06, 0.7, 0.73, DAY),
  ];

  let now = DAY0 + 30 * 60_000;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    if (pathname === '/fapi/v1/klines') {
      const src = searchParams.get('interval') === '1d' ? d1 : h1;
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/fapi/v1/fundingRate') return Response.json([]);
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      return Response.json([
        { timestamp: DAY0 + HOUR, longShortRatio: '1.35' },
        { timestamp: DAY0 + 3 * HOUR, longShortRatio: '1.85' },
      ]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      return Response.json(
        Array.from({ length: 36 }, (_, k) => ({
          timestamp: DAY0 + (k - 20) * HOUR,
          sumOpenInterest: '1000',
        })),
      );
    }
    return new Response('', { status: 404 });
  });

  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['CAPUSDT'],
      coins: [{ symbol: 'CAPUSDT', volume: 50_000_000, volumeRatio: 1.2, change: 0.02, swing: 0.25 }],
    },
    rules: { CAPUSDT: RULES },
  };
  const scaled = { ...DEFAULT_BRKT_SETTINGS, minConfidence: 'MED' as const, confidenceSizing: true };
  let replayCalls = 0;
  const history = new BrktCoinHistory(async (sym, s, r, tNow) => {
    replayCalls++;
    return replayBrktCandles(
      h1.filter((c) => c.closeTime < tNow),
      d1,
      [],
      [],
      s,
      r,
      DAY0 - DAY,
    );
  });
  const watcher = new BrktWatcher({ memory: null, trades: [] }, null, () => {}, history);

  // Baseline at 00:30
  await watcher.check(scan, { settings: scaled, watchlist: [] }, now);
  await history.idle();
  assert.equal(replayCalls, 1);

  // 02:00:03 -> 1/4 LOW shadow trade opens (notify: false, filtered: true, openCount stays 0)
  now = DAY0 + 2 * HOUR + 3000;
  const c1 = await watcher.check(scan, { settings: scaled, watchlist: [] }, now);
  assert.equal(c1.live.openCount, 0);
  assert.equal(c1.trades.length, 1);
  assert.equal(c1.trades[0].shadow, true);
  assert.equal(c1.trades[0].confidence?.tier, 'LOW');
  const shadowAlert = c1.alerts.find((a) => a.type === 'ENTRY');
  assert.ok(shadowAlert);
  assert.equal(shadowAlert.notify, false);
  assert.equal(shadowAlert.filtered, true);
  assert.equal(c1.live.coins[0].filtered, true);
  assert.equal(c1.live.coins[0].status, 'TRIGGERED');

  // 03:05:00 -> after 1 hour trigger window, coin displays WAITING even while shadowTrade is still open in background
  now = DAY0 + 3 * HOUR + 5 * 60_000;
  const c2 = await watcher.check(scan, { settings: scaled, watchlist: [] }, now);
  assert.equal(c2.live.coins[0].status, 'WAITING');
  assert.equal(c2.live.coins[0].filtered, false);

  // 04:00:03 -> bar 3 closes: shadow LONG hits stop (silently, zero CLOSED alert) AND active HIGH SHORT opens at 1.25x risk!
  now = DAY0 + 4 * HOUR + 3000;
  const c3 = await watcher.check(scan, { settings: scaled, watchlist: [] }, now);
  assert.equal(
    c3.alerts.filter((a) => a.type === 'CLOSED').length,
    0,
    'shadow exit never emits CLOSED alert',
  );
  assert.equal(c3.live.openCount, 1);
  const activeEntry = c3.trades.find((tr) => !tr.shadow);
  assert.ok(activeEntry);
  assert.equal(activeEntry.confidence?.tier, 'HIGH');
  assert.equal(activeEntry.riskMult, 1.25);
  assert.ok(Math.abs(activeEntry.risk - 0.8125) < 1e-12);
  assert.equal(c3.results?.allByTier.low.trades, 1);
  assert.equal(c3.results?.month.trades, 0, 'shadow trade excluded from active portfolio stats');

  // 05:00:03 -> bar 4 closes: active HIGH SHORT hits TP -> scaled R & dollars, 365d allByTier has both LOW and HIGH
  now = DAY0 + 5 * HOUR + 3000;
  const c4 = await watcher.check(scan, { settings: scaled, watchlist: [] }, now);
  assert.equal(c4.live.openCount, 0);
  const closedAlert = c4.alerts.find((a) => a.type === 'CLOSED');
  assert.ok(closedAlert);
  assert.ok((closedAlert.r ?? 0) > 2.3, 'scaled HIGH win reports ~2.47R at 1.25x');
  assert.equal(c4.results?.month.trades, 1);
  assert.equal(c4.results?.month.risk, 0.65, 'base risk preserved across scaled trades');
  assert.ok((c4.results?.month.recent[0].r ?? 0) > 2.3, 'recent trade r uses scaled R');
  assert.equal(c4.results?.allByTier.high.trades, 1);
  assert.equal(c4.results?.allByTier.low.trades, 1);
  // Toggling minConfidence must NOT trigger a new 1-year history replay or hide past realized active trades!
  const c5 = await watcher.check(
    scan,
    { settings: { ...scaled, minConfidence: 'HIGH' }, watchlist: [] },
    now + 60_000,
  );
  await history.idle();
  assert.equal(replayCalls, 1, 'minConfidence toggle does not trigger a full history replay');
  assert.equal(c5.results?.month.trades, 1, 'past realized trades stay visible when minConfidence changes');
});

test('simultaneous active and shadow exits stay isolated, maxOpen gates before scoring, and forming alert scales size', async (t) => {
  // prevHigh=1.05, prevLow=0.98.
  // Bar 1: weak thin LONG (1/4 LOW -> shadowTrade, SL ~0.9307).
  // Bar 3: decisive SHORT break below 0.98 -> close 0.955 (2/4 MED -> active trade, SL ~1.07, TP ~0.726).
  // Bar 4: stays above 0.94 so at 04:00:03 both active SHORT and shadow LONG are simultaneously open.
  // Bar 5: low 0.92 hits shadow LONG SL (~0.9307) while active SHORT stays open.
  const h1A: Candle[] = [];
  for (let i = -24; i < 8; i++) {
    const openTime = DAY0 + i * HOUR;
    if (i < 1) h1A.push(candle(openTime, 1, 1.02, 0.98, 1));
    else if (i === 1) h1A.push(candle(openTime, 1.0, 1.03, 1.0, 1.025, HOUR, 0.6));
    else if (i === 2) h1A.push(candle(openTime, 1.02, 1.02, 0.985, 0.99));
    else if (i === 3) h1A.push(candle(openTime, 0.99, 0.995, 0.945, 0.95, HOUR, 0.4));
    else if (i === 4) h1A.push(candle(openTime, 0.95, 0.96, 0.945, 0.95));
    else if (i === 5) h1A.push(candle(openTime, 0.95, 0.955, 0.88, 0.89));
    else h1A.push(candle(openTime, 0.89, 0.9, 0.88, 0.89));
  }
  const d1A: Candle[] = [
    candle(DAY0 - 2 * DAY, 1, 1.04, 0.96, 1, DAY),
    { ...candle(DAY0 - DAY, 1, 1.05, 0.98, 1, DAY), quoteVolume: 50_000_000 },
    candle(DAY0, 1, 1.06, 0.88, 0.89, DAY),
  ];

  let now = DAY0 + 30 * 60_000;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    if (pathname === '/fapi/v1/klines') {
      const src = searchParams.get('interval') === '1d' ? d1A : h1A;
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/fapi/v1/fundingRate') return Response.json([]);
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      return Response.json([
        { timestamp: DAY0 + HOUR, longShortRatio: '1.35' },
        { timestamp: DAY0 + 3 * HOUR, longShortRatio: '1.85' },
      ]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      return Response.json(
        Array.from({ length: 36 }, (_, k) => ({
          timestamp: DAY0 + (k - 20) * HOUR,
          sumOpenInterest: '1000',
        })),
      );
    }
    return new Response('', { status: 404 });
  });

  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['TESTUSDT'],
      coins: [{ symbol: 'TESTUSDT', volume: 50_000_000, volumeRatio: 1.2, change: 0.02, swing: 0.25 }],
    },
    rules: { TESTUSDT: RULES },
  };
  const watcher = new BrktWatcher({ memory: null, trades: [] });
  const inputs: BrktInputs = { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] };

  await watcher.check(scan, inputs, now);
  now = DAY0 + 2 * HOUR + 3000;
  const c1 = await watcher.check(scan, inputs, now);
  assert.equal(c1.memory.coins.TESTUSDT.memory.shadowTrade?.side, 'LONG');
  assert.equal(c1.memory.coins.TESTUSDT.memory.trade, null);

  // At 04:00:03 -> active MED SHORT opens while shadow LONG is still open.
  now = DAY0 + 4 * HOUR + 3000;
  const c2 = await watcher.check(scan, inputs, now);
  assert.equal(c2.memory.coins.TESTUSDT.memory.trade?.side, 'SHORT');
  assert.equal(c2.memory.coins.TESTUSDT.memory.shadowTrade?.side, 'LONG');
  assert.equal(c2.live.openCount, 1);

  // At 05:00:03 -> bar 5 hits shadow LONG SL while active SHORT remains open.
  now = DAY0 + 5 * HOUR + 3000;
  const c3 = await watcher.check(scan, inputs, now);
  assert.equal(c3.memory.coins.TESTUSDT.memory.shadowTrade, null, 'shadow slot closed');
  assert.equal(c3.memory.coins.TESTUSDT.memory.trade?.side, 'SHORT', 'active trade untouched by shadow exit');
  assert.equal(c3.alerts.filter((a) => a.type === 'CLOSED').length, 0, 'no CLOSED alert for shadow exit');
  assert.equal(c3.live.openCount, 1);

  // Verify maxOpen gates BEFORE confidence scoring so full slots do not over-sample LOW shadow trades.
  const fullMemory = {
    alertNumber: 0,
    lastScanDay: DAY0,
    unsent: [],
    coins: Object.fromEntries(
      ['AUSDT', 'BUSDT', 'CUSDT'].map((sym, idx) => [
        sym,
        {
          pick: { kind: 'volatile' as const, rank: idx + 1 },
          rules: RULES,
          memory: {
            candle: DAY0,
            formingCandle: 0,
            trade: {
              id: `${sym}-open`,
              symbol: sym,
              side: 'SHORT' as const,
              pick: { kind: 'volatile' as const, rank: idx + 1 },
              candle: DAY0 - HOUR,
              openedAt: DAY0,
              closedAt: null,
              won: null,
              entry: 1,
              stopLoss: 2,
              takeProfit: 0.1,
              slPct: 0.1,
              tpPct: 0.2,
              risk: 0.6,
              r: null,
              fundingR: 0,
              decimals: 4,
            },
            shadowTrade: null,
          },
        },
      ]),
    ),
  };
  const cappedScan: SavedScan = {
    scan: {
      ...scan.scan,
      symbols: ['AUSDT', 'BUSDT', 'CUSDT', 'TESTUSDT'],
      coins: [
        ...['AUSDT', 'BUSDT', 'CUSDT'].map((symbol, i) => ({
          symbol,
          volume: 50_000_000,
          volumeRatio: 1,
          change: 0,
          swing: 0.2 - i * 0.01,
        })),
        ...scan.scan.coins.map((c) => ({ ...c, swing: 0.35 })),
      ],
    },
    rules: { AUSDT: RULES, BUSDT: RULES, CUSDT: RULES, TESTUSDT: RULES },
  };
  const cappedInputs: BrktInputs = {
    settings: { ...DEFAULT_BRKT_SETTINGS, maxOpen: 3, maxPerSide: 0 },
    watchlist: [],
  };
  const cappedWatcher = new BrktWatcher({ memory: fullMemory, trades: [] });
  now = DAY0 + 30 * 60_000;
  await cappedWatcher.check(cappedScan, cappedInputs, now);
  now = DAY0 + 2 * HOUR + 3000;
  const cappedCheck = await cappedWatcher.check(cappedScan, cappedInputs, now);
  assert.equal(
    cappedCheck.memory.coins.TESTUSDT.memory.shadowTrade,
    null,
    'full maxOpen skips shadow-logging',
  );
  assert.equal(cappedCheck.trades.length, 0);

  // Verify forming alert scales riskUsd and sizeUsd when confidenceSizing is enabled.
  const scaled = {
    ...DEFAULT_BRKT_SETTINGS,
    confidenceSizing: true,
    alerts: { ...DEFAULT_BRKT_SETTINGS.alerts, forming: true },
  };
  const formingConf = {
    score: 4 as const,
    tier: 'HIGH' as const,
    pct: 80,
    checks: {
      isShort: true,
      decisiveBreak: true,
      slUncapped: true,
      highLiquidity: false,
      retailTrapped: true,
    },
    inputs: {
      isShort: true,
      overshootAtr: 0.8,
      rawSlPct: 0.08,
      yestQuoteVolume: 6e7,
      bodyRatio: 0.7,
      rank: 1,
      globAcc: 1.85,
    },
  };
  const { brktFormingAlert } = await import('../src/brkt/alerts.ts');
  const formAlert = brktFormingAlert(
    'ARCUSDT',
    'SHORT',
    { entry: 1, stopLoss: 1.09, takeProfit: 0.82 },
    0.09,
    0.18,
    RULES,
    scaled,
    now,
    formingConf,
  );
  assert.equal(formAlert.riskUsd, 0.81);
  assert.equal(formAlert.sizeUsd, 9.03);
  assert.equal(formAlert.confidenceScore, 4);
  assert.equal(formAlert.confidenceTier, 'HIGH');
  assert.equal(formAlert.scoreMax, 5);
});

test('multi-hour outage catch-up closes active and shadow trades on intervening bars and frees maxOpen slots', async (t) => {
  // prevHigh=105, prevLow=95.
  // HOLD1USDT & HOLD2USDT: 2 pre-existing open trades so maxOpen: 3 leaves 1 free slot.
  // ACTIVEUSDT: bar 20 breaks SHORT (3/4 HIGH, SL ~99.5 -> takes slot #3), bar 21 spikes to 105 (hits SL -> frees slot #3), bar 22 returns inside range.
  // SHADOWUSDT: bar 20 pokes weakly LONG (1/4 LOW -> shadowTrade, SL ~99.3), bar 21 drops to 90 (hits shadow SL), bar 22 recovers.
  // LATERUSDT: bar 22 breaks SHORT (3/4 HIGH) -> with maxOpen: 3, must open because ACTIVEUSDT already closed on bar 21!
  const h1BySymbol = new Map<string, Candle[]>();
  const d1BySymbol = new Map<string, Candle[]>();

  const makeFlat = (endHour: number, extra: Record<number, Candle>) => {
    const out: Candle[] = [];
    for (let i = -24; i <= endHour; i++) {
      const openTime = DAY0 + i * HOUR;
      out.push(extra[i] ?? candle(openTime, 100, 101, 99, 100));
    }
    return out;
  };

  const bar21Close = DAY0 + 21 * HOUR + HOUR - 1;
  h1BySymbol.set('HOLD1USDT', makeFlat(23, {}));
  h1BySymbol.set('HOLD2USDT', makeFlat(23, {}));
  h1BySymbol.set(
    'ACTIVEUSDT',
    makeFlat(23, {
      20: candle(DAY0 + 20 * HOUR, 100, 100, 91.5, 92, HOUR, 0.4),
      21: candle(DAY0 + 21 * HOUR, 92, 105, 91.5, 93),
      22: candle(DAY0 + 22 * HOUR, 93, 94, 92, 93),
      23: candle(DAY0 + 23 * HOUR, 93, 94, 92, 93),
    }),
  );
  h1BySymbol.set(
    'SHADOWUSDT',
    makeFlat(23, {
      20: candle(DAY0 + 20 * HOUR, 100, 102, 100, 101.5, HOUR, 0.6),
      21: candle(DAY0 + 21 * HOUR, 101.5, 101.5, 90, 100),
      22: candle(DAY0 + 22 * HOUR, 100, 101, 99, 100),
      23: candle(DAY0 + 23 * HOUR, 100, 101, 99, 100),
    }),
  );
  h1BySymbol.set(
    'LATERUSDT',
    makeFlat(23, {
      22: candle(DAY0 + 22 * HOUR, 100, 100, 91.5, 92, HOUR, 0.4),
      23: candle(DAY0 + 23 * HOUR, 92, 93, 91.5, 92.5),
    }),
  );

  for (const sym of ['HOLD1USDT', 'HOLD2USDT', 'ACTIVEUSDT', 'SHADOWUSDT', 'LATERUSDT']) {
    d1BySymbol.set(sym, [
      { ...candle(DAY0 - 2 * DAY, 100, 104, 96, 100, DAY), quoteVolume: 50_000_000 },
      { ...candle(DAY0 - DAY, 100, 105, 95, 100, DAY), quoteVolume: 50_000_000 },
      { ...candle(DAY0, 100, 106, 90, 93, DAY), quoteVolume: 50_000_000 },
    ]);
  }

  let now = DAY0 + 19 * HOUR + 30 * 60_000;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    const sym = searchParams.get('symbol') ?? '';
    if (pathname === '/fapi/v1/klines') {
      const src = searchParams.get('interval') === '1d' ? d1BySymbol.get(sym)! : h1BySymbol.get(sym)!;
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/fapi/v1/fundingRate') return Response.json([]);
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      return Response.json([
        { timestamp: DAY0 + 20 * HOUR, longShortRatio: '1.85' },
        { timestamp: DAY0 + 22 * HOUR, longShortRatio: '1.85' },
      ]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      return Response.json(
        Array.from({ length: 48 }, (_, k) => ({
          timestamp: DAY0 + (k - 12) * HOUR,
          sumOpenInterest: '1000',
        })),
      );
    }
    return new Response('', { status: 404 });
  });

  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['SHADOWUSDT', 'ACTIVEUSDT', 'LATERUSDT'],
      coins: [
        { symbol: 'SHADOWUSDT', volume: 50_000_000, volumeRatio: 1.4, change: 0.04, swing: 0.35 },
        { symbol: 'ACTIVEUSDT', volume: 50_000_000, volumeRatio: 1.5, change: 0.05, swing: 0.3 },
        { symbol: 'LATERUSDT', volume: 50_000_000, volumeRatio: 1.3, change: 0.03, swing: 0.2 },
      ],
    },
    rules: {
      HOLD1USDT: RULES,
      HOLD2USDT: RULES,
      ACTIVEUSDT: RULES,
      SHADOWUSDT: RULES,
      LATERUSDT: RULES,
    },
  };

  const preOpen = Object.fromEntries(
    ['HOLD1USDT', 'HOLD2USDT'].map((sym, idx) => [
      sym,
      {
        pick: { kind: 'volatile' as const, rank: idx + 1 },
        rules: RULES,
        memory: {
          candle: DAY0 + 18 * HOUR,
          formingCandle: 0,
          trade: {
            id: `${sym}-open`,
            symbol: sym,
            side: 'SHORT' as const,
            pick: { kind: 'volatile' as const, rank: idx + 1 },
            candle: DAY0,
            openedAt: DAY0 + HOUR,
            closedAt: null,
            won: null,
            entry: 100,
            stopLoss: 112,
            takeProfit: 76,
            slPct: 0.12,
            tpPct: 0.24,
            risk: 0.6,
            r: null,
            fundingR: 0,
            decimals: 4,
          },
          shadowTrade: null,
        },
      },
    ]),
  );

  const watcher = new BrktWatcher({
    memory: { alertNumber: 0, lastScanDay: DAY0, coins: preOpen, unsent: [] },
    trades: [],
  });
  const inputs: BrktInputs = {
    settings: { ...DEFAULT_BRKT_SETTINGS, maxOpen: 3, maxPerSide: 0 },
    watchlist: [],
  };

  // Baseline at 19:30 UTC (last closed bar = 18:00).
  await watcher.check(scan, inputs, now);

  // Server returns at 23:10 UTC after missing bars 19:00, 20:00, 21:00, 22:00.
  now = DAY0 + 23 * HOUR + 10 * 60_000;
  const catchup = await watcher.check(scan, inputs, now);

  assert.equal(
    catchup.memory.coins.ACTIVEUSDT.memory.trade,
    null,
    'active trade closed on intervening bar 21',
  );
  const activeClosed = catchup.trades.find((tr) => tr.symbol === 'ACTIVEUSDT')!;
  assert.ok(activeClosed);
  assert.equal(activeClosed.won, false);
  assert.equal(activeClosed.closedAt, bar21Close);

  assert.equal(catchup.memory.coins.SHADOWUSDT.memory.shadowTrade, null, 'shadow trade closed on bar 21');
  const shadowClosed = catchup.trades.find((tr) => tr.symbol === 'SHADOWUSDT')!;
  assert.ok(shadowClosed);
  assert.equal(shadowClosed.shadow, true);
  assert.equal(shadowClosed.won, false);
  assert.equal(shadowClosed.closedAt, bar21Close);
  assert.equal(catchup.results?.allByTier.low.trades, 1);

  const activeAlerts = catchup.alerts.filter((a) => a.symbol === 'ACTIVEUSDT');
  assert.deepEqual(
    activeAlerts.map((a) => a.type),
    ['ENTRY', 'CLOSED'],
  );
  assert.equal(
    catchup.alerts.filter((a) => a.symbol === 'SHADOWUSDT' && a.type === 'CLOSED').length,
    0,
    'shadow catch-up exit emits no CLOSED alert',
  );

  // Freed maxOpen slot allows LATERUSDT to open on bar 22 alongside HOLD1USDT and HOLD2USDT.
  assert.equal(catchup.memory.coins.LATERUSDT.memory.trade?.side, 'SHORT');
  assert.equal(catchup.live.openCount, 3);
});

test('cross-midnight catch-up uses prior UTC day levels and market in BrktWatcher and BrktCoinHistory', async (t) => {
  // Day 0 range: [95, 105] ($50M). Day 1 range: [80, 120] ($50M).
  // Bar Day 1 23:00 breaks SHORT below Day 0 low 95 (close 92) while staying well inside Day 1 [80, 120].
  // Day 1 market is neutral (btc7 = 0); Day 2 market is a crash day (btc7 = -0.08, blocking entries on Day 2).
  // Missed 00:00:03 tick -> next check runs at Day 2 00:00:30 with Day 2 scan.
  const h1: Candle[] = [];
  for (let i = -24; i < 24; i++) {
    const openTime = DAY0 + i * HOUR;
    if (i === 23) h1.push(candle(openTime, 100, 100, 91.5, 92, HOUR, 0.4));
    else h1.push(candle(openTime, 100, 101, 99, 100));
  }
  // Live candle on Day 2 00:00
  h1.push(candle(DAY0 + DAY, 92, 93, 91.5, 92.5));

  const d1: Candle[] = [
    { ...candle(DAY0 - 2 * DAY, 100, 105, 95, 100, DAY), quoteVolume: 50_000_000 },
    { ...candle(DAY0 - DAY, 100, 105, 95, 100, DAY), quoteVolume: 50_000_000 },
    { ...candle(DAY0, 100, 120, 80, 92, DAY), quoteVolume: 50_000_000 },
    { ...candle(DAY0 + DAY, 92, 93, 91.5, 92.5, DAY), quoteVolume: 50_000_000 },
  ];

  let now = DAY0 + 22 * HOUR + 30 * 60_000; // Day 1 22:30 UTC
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    if (pathname === '/fapi/v1/klines') {
      const src = searchParams.get('interval') === '1d' ? d1 : h1;
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/fapi/v1/fundingRate') return Response.json([]);
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      return Response.json([{ timestamp: DAY0 + 23 * HOUR, longShortRatio: '1.85' }]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      return Response.json(
        Array.from({ length: 48 }, (_, k) => ({
          timestamp: DAY0 + (k - 12) * HOUR,
          sumOpenInterest: '1000',
        })),
      );
    }
    return new Response('', { status: 404 });
  });

  const scanDay1: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['MIDUSDT'],
      coins: [
        {
          symbol: 'MIDUSDT',
          volume: 50_000_000,
          volumeRatio: 1.5,
          change: 0.05,
          swing: 0.25,
          prevHigh: 105,
          prevLow: 95,
        },
      ],
    },
    rules: { MIDUSDT: RULES },
  };
  const scanDay2: SavedScan = {
    scan: {
      time: DAY0 + DAY + 30_000,
      day: DAY0 + DAY,
      market: { alt14: 0, btc7: -0.08, btc30: 0 },
      symbols: ['MIDUSDT'],
      coins: [
        {
          symbol: 'MIDUSDT',
          volume: 50_000_000,
          volumeRatio: 1.5,
          change: -0.08,
          swing: 0.4,
          prevHigh: 120,
          prevLow: 80,
        },
      ],
    },
    rules: { MIDUSDT: RULES },
  };

  let replayCalls = 0;
  const history = new BrktCoinHistory(async (_sym, s, r, tNow) => {
    replayCalls++;
    return replayBrktCandles(
      h1.filter((c) => c.closeTime < tNow),
      d1.filter((c) => c.closeTime < tNow),
      [],
      [],
      s,
      r,
      DAY0 - DAY,
    );
  });
  const watcher = new BrktWatcher({ memory: null, trades: [] }, null, () => {}, history);
  const inputs: BrktInputs = { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] };

  // Baseline on Day 1 at 22:30 UTC (last closed bar = 21:00).
  await watcher.check(scanDay1, inputs, now);
  await history.idle();
  assert.equal(replayCalls, 1);

  // Missed 00:00:03 tick -> check runs on Day 2 at 00:00:30 with Day 2 scan.
  now = DAY0 + DAY + 30_000;
  const rollover = await watcher.check(scanDay2, inputs, now);
  assert.equal(rollover.trades.length, 1, 'Day 1 23:00 bar triggers against Day 0 range and Day 1 market');
  assert.equal(rollover.trades[0].side, 'SHORT');
  assert.equal(rollover.trades[0].candle, DAY0 + 23 * HOUR);

  const histDoc = rollover.history.get('MIDUSDT');
  assert.ok(histDoc);
  assert.equal(histDoc.trades.length, 1, 'BrktCoinHistory matches Day 1 23:00 breakout across midnight');
  assert.equal(histDoc.trades[0].side, 'SHORT');
  assert.equal(
    histDoc.trades[0].checks?.retailTrapped,
    true,
    'incremental BrktCoinHistory.update receives watcher globAcc instead of failing closed',
  );
  assert.equal(histDoc.trades[0].confidenceScore, 4);
  assert.equal(replayCalls, 1, 'single-day midnight catch-up reuses incremental update without full replay');

  // Multi-day catch-up gap (> 1 day behind scanDay) triggers a fresh replay for accurate historical market filters.
  const staleDoc = history.update({
    symbol: 'MIDUSDT',
    closed1h: [
      ...h1.slice(0, 48),
      candle(DAY0 + DAY, 92, 93, 91.5, 92.5),
      candle(DAY0 + 3 * DAY, 92.5, 94, 92, 93),
    ],
    prevHigh: 120,
    prevLow: 80,
    yestVolume: 50_000_000,
    daily: d1,
    scanDay: DAY0 + 3 * DAY,
    market: NEUTRAL,
    rules: RULES,
    settings: DEFAULT_BRKT_SETTINGS,
    now: DAY0 + 3 * DAY + 2 * HOUR,
  });
  assert.equal(staleDoc, null);
  await history.idle();
  assert.equal(replayCalls, 2, 'multi-day outage triggers a clean full history replay');
});

test('smaAtr and evaluateBrktBar reset across >6h exchange outages and skip gap crosses', () => {
  const bars: Candle[] = [];
  for (let i = 0; i < 24; i++) {
    bars.push(candle(DAY0 + i * HOUR, 1.01, 1.03, 1.0, 1.01));
  }
  // 8-hour exchange halt followed by a breakout bar above R24 high (1.03): must reset ATR and reject cross.
  bars.push(candle(DAY0 + 32 * HOUR, 1.01, 1.08, 1.01, 1.06, HOUR, 0.6));
  const atr = smaAtr(bars, 14);
  assert.ok(Number.isFinite(atr[23]));
  assert.ok(Number.isNaN(atr[24]), 'ATR resets after >6h gap until 14 fresh bars form');
  assert.equal(
    evaluateBrktBar({
      candles: bars,
      market: NEUTRAL,
      settings: DEFAULT_BRKT_SETTINGS,
      rules: RULES,
    }),
    null,
  );

  // Even with a precomputed finite ATR, a >6h gap between prev and bar must never trigger a breakout.
  const forcedAtr = bars.map(() => 0.03);
  assert.equal(
    evaluateBrktBar({
      candles: bars,
      market: NEUTRAL,
      settings: DEFAULT_BRKT_SETTINGS,
      rules: RULES,
      atr: forcedAtr,
    }),
    null,
  );
});

test('BrktWatcher skips delisted zero-volume catch-up bars and isolates live summary by Stop / Target preset', async (t) => {
  const h1: Candle[] = [];
  for (let i = 0; i <= 22; i++) {
    const openTime = DAY0 + i * HOUR;
    if (i === 20) h1.push(candle(openTime, 100, 100, 91.5, 92));
    else if (i === 21) h1.push({ ...candle(openTime, 92, 92, 92, 92), quoteVolume: 0 });
    else h1.push(candle(openTime, 100, 101, 99, 100));
  }
  const d1: Candle[] = [
    { ...candle(DAY0 - DAY, 100, 105, 95, 100, DAY), quoteVolume: 50_000_000 },
    { ...candle(DAY0, 100, 105, 91, 92, DAY), quoteVolume: 50_000_000 },
  ];

  let now = DAY0 + 19 * HOUR + 30 * 60_000;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    if (pathname === '/fapi/v1/klines') {
      const src = searchParams.get('interval') === '1d' ? d1 : h1;
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/fapi/v1/fundingRate') return Response.json([]);
    return new Response('', { status: 404 });
  });

  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['DELISTUSDT'],
      coins: [{ symbol: 'DELISTUSDT', volume: 50_000_000, volumeRatio: 1.5, change: 0.05, swing: 0.25 }],
    },
    rules: { DELISTUSDT: RULES },
  };
  const watcher = new BrktWatcher({ memory: null, trades: [] });
  const preset175 = { ...DEFAULT_BRKT_SETTINGS, atrMult: 3, rr: 1.75 };
  await watcher.check(scan, { settings: preset175, watchlist: [] }, now);

  // Catch-up past bar 20 (whose next bar 21 has quoteVolume === 0): delisting guard skips bar 20 entry.
  now = DAY0 + 22 * HOUR + 30 * 60_000;
  const skipped = await watcher.check(scan, { settings: preset175, watchlist: [] }, now);
  assert.equal(skipped.trades.length, 0);

  // Verify preset trade isolation and backtest win-rate marks across all 3 presets.
  const tradeTime = DAY0 + 10 * HOUR;
  const baseTrade: BrktTradeRecord = {
    id: 'v2-3-2',
    strategyVersion: BRKT_STRATEGY_VERSION,
    symbol: 'AUSDT',
    side: 'SHORT',
    pick: { kind: 'volatile', rank: 1 },
    candle: tradeTime - 3 * HOUR,
    openedAt: tradeTime - 2 * HOUR,
    closedAt: tradeTime,
    won: true,
    entry: 1,
    stopLoss: 1.08,
    takeProfit: 0.84,
    slPct: 0.08,
    tpPct: 0.16,
    risk: 0.6,
    r: brktResultOf(true, 0.08, 0.16),
    fundingR: 0,
    decimals: 4,
    confidence: {
      score: 4,
      tier: 'HIGH',
      pct: 80,
      checks: {
        isShort: true,
        decisiveBreak: true,
        slUncapped: true,
        highLiquidity: false,
        retailTrapped: true,
      },
      inputs: {
        isShort: true,
        overshootAtr: 0.8,
        rawSlPct: 0.08,
        yestQuoteVolume: 5e7,
        bodyRatio: 0.7,
        rank: 1,
        globAcc: 1.85,
      },
    },
  };
  const mixed: BrktTradeRecord[] = [
    baseTrade, // Belongs to 3x / 2R
    { ...baseTrade, id: 'p-175', atrMult: 3, rr: 1.75, tpPct: 0.14, r: brktResultOf(true, 0.08, 0.14) },
    {
      ...baseTrade,
      id: 'p-35-15',
      atrMult: 3.5,
      rr: 1.5,
      won: false,
      tpPct: 0.12,
      r: brktResultOf(false, 0.08, 0.12),
    },
  ];
  const s32 = summarizeBrkt(mixed, DEFAULT_BRKT_SETTINGS, tradeTime + HOUR);
  const s175 = summarizeBrkt(mixed, preset175, tradeTime + HOUR);
  const s3515 = summarizeBrkt(mixed, { ...DEFAULT_BRKT_SETTINGS, atrMult: 3.5, rr: 1.5 }, tradeTime + HOUR);
  const sCustom = summarizeBrkt(mixed, { ...DEFAULT_BRKT_SETTINGS, atrMult: 4, rr: 2.5 }, tradeTime + HOUR);

  assert.equal(s32.all.trades, 1);
  assert.equal(s32.allByTier.high.trades, 1);
  assert.equal(s32.backtest, 0.45);
  assert.equal(s175.all.trades, 1);
  assert.equal(s175.all.won, 1);
  assert.equal(s175.backtest, 0.47);
  assert.equal(s3515.all.trades, 1);
  assert.equal(s3515.all.won, 0);
  assert.equal(s3515.backtest, 0.511);
  assert.equal(sCustom.all.trades, 0);
  assert.equal(sCustom.backtest, null);

  // Non-confidence shadow rejects (VOL50, OI_12H, TAKER_52) must NEVER contaminate allByTier.high/med.
  const withGateRejects: BrktTradeRecord[] = [
    baseTrade,
    { ...baseTrade, id: 'oi-rej', shadow: true, rejectReasons: ['OI_12H'], won: false },
    { ...baseTrade, id: 'tkr-rej', shadow: true, rejectReasons: ['TAKER_52'], won: false },
    { ...baseTrade, id: 'v50-rej', shadow: true, rejectReasons: ['VOL50'], won: false },
    {
      ...baseTrade,
      id: 'rulec-rej',
      shadow: true,
      rejectReasons: ['RULE_C'],
      won: false,
      confidence: { ...baseTrade.confidence!, score: 3, tier: 'MED', pct: 60 },
    },
  ];
  const cleanSummary = summarizeBrkt(withGateRejects, DEFAULT_BRKT_SETTINGS, tradeTime + HOUR);
  assert.equal(cleanSummary.allByTier.high.trades, 1, 'OI_12H/TAKER_52/VOL50 HIGH rejects excluded');
  assert.equal(cleanSummary.allByTier.med.trades, 1, 'pure RULE_C shadow reject included in allByTier');
});

test('Vision metrics parser extracts OI + L/S, paginates REST in <=500h chunks, and crosses UTC midnight for t-12h', async () => {
  const csv = [
    'create_time,symbol,sum_open_interest,sum_open_interest_value,count_toptrader_long_short_ratio,sum_toptrader_long_short_ratio,count_long_short_ratio,sum_taker_long_short_vol_ratio',
    '2026-08-15 23:55:00,BTCUSDT,82500.5,1,1,1,1.87897,1',
    '2026-08-15 23:05:00,BTCUSDT,81000.0,1,1,1,1.11111,1',
    '2026-08-15 23:50:00,BTCUSDT,82000.0,1,1,1,1.50000,1',
    '2026-08-15 11:55:00,BTCUSDT,80000.0,1,1,1,1.40000,1',
  ].join('\n');
  const parsed = parseVisionDailyMetricsCsv(csv);
  const parsedAll = parseVisionDailyMetricsAll(csv);
  const midnightBar = Date.UTC(2026, 7, 16, 0, 0, 0);
  const noonBar = Date.UTC(2026, 7, 15, 12, 0, 0);
  assert.equal(parsed.get(midnightBar), 1.87897);
  assert.deepEqual(parsedAll.get(midnightBar), { ls: 1.87897, oi: 82500.5 });
  assert.deepEqual(parsedAll.get(noonBar), { ls: 1.4, oi: 80000 });

  const now = Date.UTC(2026, 11, 24, 12, 0, 0);
  // Two recent bars 26 days apart (>500h!) + one Vision bar at 02:00 UTC (whose t-12h crosses midnight to previous day!)
  const recentEarly = now - 26 * DAY;
  const recentLate = now - 2 * HOUR;
  const visionBar = Date.UTC(2026, 7, 16, 2, 0, 0); // t-1h=Aug 16 01:00, t-13h=Aug 15 13:00 (2 UTC days!)

  const lsWindows: [number | undefined, number | undefined][] = [];
  const oiWindows: [number | undefined, number | undefined][] = [];
  const visionDays: string[] = [];
  const metrics = await fetchBrktMetricsForSignalBars(
    'BTCUSDT',
    [visionBar, recentEarly, recentLate],
    now,
    async (_sym, start, end) => {
      lsWindows.push([start, end]);
      return [
        { timestamp: recentEarly, longShortRatio: 1.5 },
        { timestamp: recentLate, longShortRatio: 1.8 },
      ];
    },
    async (_sym, start, end) => {
      oiWindows.push([start, end]);
      return [
        { timestamp: recentEarly - 12 * HOUR, sumOpenInterest: 900 },
        { timestamp: recentEarly, sumOpenInterest: 950 },
        { timestamp: recentLate - 12 * HOUR, sumOpenInterest: 1000 },
        { timestamp: recentLate, sumOpenInterest: 1050 },
      ];
    },
    async (_sym, dayStr) => {
      visionDays.push(dayStr);
      return new Map([
        [visionBar, { ls: 1.6, oi: 84000 }],
        [visionBar - 12 * HOUR, { ls: 1.3, oi: 82000 }],
      ]);
    },
  );
  // 26-day span MUST paginate into 2 separate <=500h REST calls so recentLate is never truncated!
  assert.equal(lsWindows.length, 2, 'REST L/S paginated across >500h span');
  assert.equal(oiWindows.length, 2, 'REST OI paginated across >500h span');
  assert.ok(visionDays.includes('2026-08-15') && visionDays.includes('2026-08-16'), 't-12h crosses midnight');
  assert.equal(metrics.oi.get(recentLate), 1050);
  assert.equal(metrics.oi.get(recentLate - 12 * HOUR), 1000);
  assert.equal(metrics.oi.get(visionBar), 84000);
  assert.equal(metrics.oi.get(visionBar - 12 * HOUR), 82000);

  // Legacy fetchLongShortForSignalBars continues working cleanly too.
  const combined = await fetchLongShortForSignalBars(
    'BTCUSDT',
    [midnightBar, recentLate],
    now,
    async () => [{ timestamp: recentLate, longShortRatio: 1.8769 }],
    async () => parsed,
  );
  assert.equal(combined.get(midnightBar), 1.87897);
  assert.equal(combined.get(recentLate), 1.8769);
});

test('BrktWatcher enforces V50_SKIP with zero alerts, checks both OI cache keys, and logs Brkt3 rejectReasons', async (t) => {
  const h1: Candle[] = [];
  for (let i = -24; i < 6; i++) {
    const openTime = DAY0 + i * HOUR;
    if (i === 1) h1.push(candle(openTime, 1, 1.0, 0.91, 0.92, HOUR, 0.4));
    else h1.push(candle(openTime, 1, 1.01, 0.99, 1));
  }
  const d1Thin: Candle[] = [
    { ...candle(DAY0 - 2 * DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 35_000_000 },
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 35_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.91, 0.92, DAY), quoteVolume: 35_000_000 },
  ];
  const d1Liquid: Candle[] = d1Thin.map((c) => ({ ...c, quoteVolume: 80_000_000 }));

  let now = DAY0 + 30 * 60_000;
  const oiFetchesBySym = new Map<string, number>();
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    const sym = searchParams.get('symbol') ?? '';
    if (pathname === '/fapi/v1/klines') {
      const src = searchParams.get('interval') === '1d' ? (sym === 'THINUSDT' ? d1Thin : d1Liquid) : h1;
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/fapi/v1/fundingRate') return Response.json([]);
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      return Response.json([{ timestamp: DAY0 + HOUR, longShortRatio: '1.85' }]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      const count = (oiFetchesBySym.get(sym) ?? 0) + 1;
      oiFetchesBySym.set(sym, count);
      // On baseline for THINUSDT, omit live hour DAY0 so waiting OI falls back cleanly to closed bar DAY0 - HOUR.
      if (sym === 'THINUSDT' && count === 1) {
        return Response.json([
          { timestamp: DAY0 - 13 * HOUR, sumOpenInterest: '1000' },
          { timestamp: DAY0 - HOUR, sumOpenInterest: '980' },
        ]);
      }
      // Return only the current bar on LIQUIDUSDT's first call, then both t and t-12h on subsequent calls
      // to verify the two-key cache check refetches when t-12h is missing!
      if (sym === 'LIQUIDUSDT' && count === 1) {
        return Response.json([{ timestamp: DAY0 + HOUR, sumOpenInterest: '1000' }]);
      }
      return Response.json([
        { timestamp: DAY0 - 13 * HOUR, sumOpenInterest: '1000' },
        { timestamp: DAY0 - 11 * HOUR, sumOpenInterest: '1000' },
        { timestamp: DAY0 - HOUR, sumOpenInterest: '980' },
        { timestamp: DAY0 + HOUR, sumOpenInterest: '1040' },
      ]);
    }
    return new Response('', { status: 404 });
  });

  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['THINUSDT', 'LIQUIDUSDT'],
      coins: [
        { symbol: 'THINUSDT', volume: 35_000_000, volumeRatio: 1.5, change: 0.05, swing: 0.3 },
        { symbol: 'LIQUIDUSDT', volume: 80_000_000, volumeRatio: 1.5, change: 0.05, swing: 0.25 },
      ],
    },
    rules: { THINUSDT: RULES, LIQUIDUSDT: RULES },
  };
  const watcher = new BrktWatcher({ memory: null, trades: [] });
  const inputs: BrktInputs = { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] };

  // Baseline at 00:30 (first OI fetch for LIQUIDUSDT returns only t, missing t-12h!)
  const base = await watcher.check(scan, inputs, now);
  const thinView = base.live.coins.find((c) => c.symbol === 'THINUSDT')!;
  assert.equal(thinView.status, 'WAITING');
  assert.equal(thinView.brkt3?.vol50Passed, false);
  // Waiting sub-$50M coin still populates live OI 12h via previous closed bar fallback when live hour is unpublished.
  assert.equal(thinView.brkt3?.oiPassed, true);
  assert.ok(Math.abs((thinView.brkt3?.oiChange12h ?? 0) - -0.02) < 1e-9);

  // 02:00:03 -> bar 01:00 closes:
  // THINUSDT (<$50M) is non-triggering, zero ENTRY alerts, logged as shadow with rejectReasons=['VOL50'].
  // LIQUIDUSDT refetches OI (two-key cache check!) and opens an active Brkt3 trade!
  now = DAY0 + 2 * HOUR + 3000;
  const c1 = await watcher.check(scan, inputs, now);
  assert.equal(c1.memory.coins.THINUSDT.memory.trade, null);
  assert.deepEqual(c1.memory.coins.THINUSDT.memory.shadowTrade?.rejectReasons, ['VOL50']);
  assert.equal(
    c1.alerts.filter((a) => a.symbol === 'THINUSDT' && a.type === 'ENTRY').length,
    0,
    'sub-$50M pick emits zero alerts',
  );
  assert.equal(c1.live.coins.find((c) => c.symbol === 'THINUSDT')?.status, 'WAITING');
  assert.equal(c1.live.coins.find((c) => c.symbol === 'THINUSDT')?.filtered, false);
  assert.ok(c1.memory.coins.LIQUIDUSDT.memory.trade, 'two-key OI cache refetched t-12h and opened trade');
  assert.equal(c1.memory.coins.LIQUIDUSDT.memory.trade?.brkt3?.oiPassed, true);
  assert.equal(c1.memory.coins.LIQUIDUSDT.memory.trade?.brkt3?.takerPassed, true);
  assert.ok((oiFetchesBySym.get('LIQUIDUSDT') ?? 0) >= 2);
});

test('BrktWatcher sets won from netR > 0 while closed alerts route Target hit from price exit', async (t) => {
  const h1: Candle[] = [];
  for (let i = -24; i < 6; i++) {
    const openTime = DAY0 + i * HOUR;
    if (i === 1) h1.push(candle(openTime, 1, 1.0, 0.91, 0.92, HOUR, 0.4));
    else if (i === 2 || i === 3) h1.push(candle(openTime, 0.92, 0.93, 0.91, 0.92, HOUR, 0.5));
    else if (i === 4) h1.push(candle(openTime, 0.92, 0.93, 0.5, 0.55, HOUR, 0.5));
    else if (i >= 5) h1.push(candle(openTime, 0.55, 0.56, 0.54, 0.55, HOUR, 0.5));
    else h1.push(candle(openTime, 1, 1.01, 0.99, 1));
  }
  const d1: Candle[] = [
    { ...candle(DAY0 - 2 * DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 80_000_000 },
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 80_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.5, 0.55, DAY), quoteVolume: 80_000_000 },
  ];

  let now = DAY0 + 30 * 60_000;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    if (pathname === '/fapi/v1/klines') {
      const src = searchParams.get('interval') === '1d' ? d1 : h1;
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/fapi/v1/fundingRate') {
      // Extreme adverse short funding (-0.30 on ~6% SL -> -5R funding) turns a +2R TP hit into a net-R loss.
      return Response.json([{ fundingTime: DAY0 + 3 * HOUR, fundingRate: '-0.30' }]);
    }
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      return Response.json([{ timestamp: DAY0 + HOUR, longShortRatio: '1.85' }]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      return Response.json([
        { timestamp: DAY0 - 12 * HOUR, sumOpenInterest: '1000' },
        { timestamp: DAY0 - 11 * HOUR, sumOpenInterest: '1000' },
        { timestamp: DAY0, sumOpenInterest: '1010' },
        { timestamp: DAY0 + HOUR, sumOpenInterest: '1020' },
      ]);
    }
    return new Response('', { status: 404 });
  });

  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['HEAVYUSDT'],
      coins: [{ symbol: 'HEAVYUSDT', volume: 80_000_000, volumeRatio: 1.5, change: 0.05, swing: 0.25 }],
    },
    rules: { HEAVYUSDT: RULES },
  };
  const watcher = new BrktWatcher({ memory: null, trades: [] });
  const settings = {
    ...DEFAULT_BRKT_SETTINGS,
    alerts: { ...DEFAULT_BRKT_SETTINGS.alerts, takeProfit: true, stopLoss: false },
  };
  await watcher.check(scan, { settings, watchlist: [] }, now);
  now = DAY0 + 2 * HOUR + 3000;
  const opened = await watcher.check(scan, { settings, watchlist: [] }, now);
  assert.equal(opened.trades.length, 1);

  now = DAY0 + 5 * HOUR + 3000;
  const closedCheck = await watcher.check(scan, { settings, watchlist: [] }, now);
  const closed = closedCheck.trades.find((tr) => tr.symbol === 'HEAVYUSDT')!;
  assert.ok((closed.r ?? 0) > 1.5, 'price exit hit take profit');
  assert.ok(closed.fundingR < -2, 'adverse funding exceeded price gain');
  assert.equal(closed.won, false, 'netR <= 0 marks trade as lost to match BrktBacktestSync');
  const closedAlert = closedCheck.alerts.find((a) => a.type === 'CLOSED')!;
  assert.equal(closedAlert.text, 'Target hit');
  assert.equal(closedAlert.notify, true, 'routes through takeProfit switch even when funding flipped netR');
  assert.equal(closedAlert.won, false);
});

test('Brkt3 cap modes normalize maxOpen/maxPerSide, map per-cap backtest win rates, and enforce 3L+3S live', async (t) => {
  const s33 = readBrktSettings({ maxOpen: 6, maxPerSide: 3 });
  assert.equal(s33.maxOpen, 6);
  assert.equal(s33.maxPerSide, 3);
  assert.equal(readBrktSettings({ maxOpen: 5, maxPerSide: 3 }).maxOpen, 6);
  assert.equal(readBrktSettings({ maxOpen: 6 }).maxPerSide, 3);
  assert.equal(readBrktSettings({ maxOpen: 5 }).maxOpen, 5);
  assert.equal(readBrktSettings({ maxOpen: 5 }).maxPerSide, 0);
  assert.equal(readBrktSettings({ maxOpen: 3 }).maxPerSide, 0);
  assert.equal(readBrktSettings({ maxOpen: 0 }).maxOpen, 0);
  assert.equal(readBrktSettings({ maxOpen: 0 }).maxPerSide, 0);
  assert.equal(readBrktSettings({ maxPerSide: 0 }).maxOpen, 5);
  assert.equal(readBrktSettings({ maxPerSide: 0 }).maxPerSide, 0);
  assert.equal(readBrktSettings({ maxPerSide: 3 }).maxOpen, 6);
  assert.equal(readBrktSettings({ maxPerSide: 3 }).maxPerSide, 3);

  // All 4 cap modes match a verified 5-year Brkt3 backtest win-rate benchmark in summarizeBrkt.
  assert.equal(
    summarizeBrkt([], { ...DEFAULT_BRKT_SETTINGS, maxOpen: 5, maxPerSide: 0 }, DAY0).backtest,
    0.445,
  );
  assert.equal(
    summarizeBrkt([], { ...DEFAULT_BRKT_SETTINGS, maxOpen: 0, maxPerSide: 0 }, DAY0).backtest,
    0.444,
  );
  assert.equal(
    summarizeBrkt([], { ...DEFAULT_BRKT_SETTINGS, maxOpen: 3, maxPerSide: 0 }, DAY0).backtest,
    0.449,
  );
  assert.equal(
    summarizeBrkt([], { ...DEFAULT_BRKT_SETTINGS, maxOpen: 6, maxPerSide: 3 }, DAY0).backtest,
    0.45,
  );

  // Live 3L+3S: with 3 open SHORTs, a 4th SHORT breakout is blocked (and not shadow-logged), while a LONG opens.
  const h1Short: Candle[] = [];
  const h1Long: Candle[] = [];
  const h1Flat: Candle[] = [];
  for (let i = -24; i < 3; i++) {
    const openTime = DAY0 + i * HOUR;
    h1Flat.push(candle(openTime, 1, 1.01, 0.99, 1));
    if (i === 1) {
      h1Short.push(candle(openTime, 1, 1.0, 0.91, 0.92, HOUR, 0.4));
      h1Long.push(candle(openTime, 1, 1.09, 1.0, 1.08, HOUR, 0.6));
    } else if (i === 2) {
      h1Short.push(candle(openTime, 0.92, 0.93, 0.91, 0.92, HOUR, 0.5));
      h1Long.push(candle(openTime, 1.08, 1.09, 1.07, 1.08, HOUR, 0.5));
    } else {
      h1Short.push(candle(openTime, 1, 1.01, 0.99, 1));
      h1Long.push(candle(openTime, 1, 1.01, 0.99, 1));
    }
  }
  const d1: Candle[] = [
    { ...candle(DAY0 - 2 * DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
  ];
  let now = DAY0 + 2 * HOUR + 3000;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    const sym = searchParams.get('symbol') ?? '';
    if (pathname === '/fapi/v1/klines') {
      const src =
        searchParams.get('interval') === '1d'
          ? d1
          : sym === 'S4USDT'
            ? h1Short
            : sym === 'L1USDT'
              ? h1Long
              : h1Flat;
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      return Response.json([{ timestamp: DAY0 + HOUR, longShortRatio: sym === 'L1USDT' ? '0.75' : '1.85' }]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      return Response.json([
        { timestamp: DAY0 - 11 * HOUR, sumOpenInterest: '1000' },
        { timestamp: DAY0 + HOUR, sumOpenInterest: '1020' },
      ]);
    }
    return new Response('', { status: 404 });
  });

  const makeOpenShort = (symbol: string): BrktTradeRecord => ({
    id: `${symbol}-${DAY0 - 2 * HOUR}`,
    strategyVersion: 3,
    symbol,
    side: 'SHORT',
    pick: { kind: 'volatile', rank: 1 },
    candle: DAY0 - 2 * HOUR,
    openedAt: DAY0 - HOUR,
    closedAt: null,
    won: null,
    entry: 1,
    stopLoss: 1.5,
    takeProfit: 0.5,
    slPct: 0.1,
    tpPct: 0.2,
    atrMult: 3,
    rr: 2,
    risk: 0.6,
    r: null,
    fundingR: 0,
    decimals: 4,
  });
  const initMem = {
    alertNumber: 0,
    lastScanDay: DAY0,
    unsent: [],
    coins: {
      S1USDT: {
        pick: { kind: 'volatile' as const, rank: 1 },
        rules: RULES,
        memory: { candle: DAY0, formingCandle: 0, trade: makeOpenShort('S1USDT'), shadowTrade: null },
      },
      S2USDT: {
        pick: { kind: 'volatile' as const, rank: 2 },
        rules: RULES,
        memory: { candle: DAY0, formingCandle: 0, trade: makeOpenShort('S2USDT'), shadowTrade: null },
      },
      S3USDT: {
        pick: { kind: 'volatile' as const, rank: 3 },
        rules: RULES,
        memory: { candle: DAY0, formingCandle: 0, trade: makeOpenShort('S3USDT'), shadowTrade: null },
      },
      S4USDT: {
        pick: { kind: 'volatile' as const, rank: 1 },
        rules: RULES,
        memory: { candle: DAY0, formingCandle: 0, trade: null, shadowTrade: null },
      },
      L1USDT: {
        pick: { kind: 'volatile' as const, rank: 2 },
        rules: RULES,
        memory: { candle: DAY0, formingCandle: 0, trade: null, shadowTrade: null },
      },
    },
  };
  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['S4USDT', 'L1USDT'],
      coins: [
        { symbol: 'S4USDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.3 },
        { symbol: 'L1USDT', volume: 120_000_000, volumeRatio: 1.5, change: 0.05, swing: 0.28 },
      ],
    },
    rules: { S1USDT: RULES, S2USDT: RULES, S3USDT: RULES, S4USDT: RULES, L1USDT: RULES },
  };
  const watcher = new BrktWatcher({
    memory: initMem,
    trades: [makeOpenShort('S1USDT'), makeOpenShort('S2USDT'), makeOpenShort('S3USDT')],
  });
  const res = await watcher.check(
    scan,
    { settings: { ...DEFAULT_BRKT_SETTINGS, maxOpen: 6, maxPerSide: 3 }, watchlist: [] },
    now,
  );
  assert.equal(
    res.trades.find((tr) => tr.symbol === 'S4USDT'),
    undefined,
    '4th SHORT blocked by 3L+3S',
  );
  assert.ok(
    res.trades.find((tr) => tr.symbol === 'L1USDT' && tr.side === 'LONG'),
    '1st LONG allowed by 3L+3S',
  );
  assert.equal(res.live.maxOpen, 6);
  assert.equal(res.live.maxPerSide, 3);
  assert.equal(res.live.openLongCount, 1);
  assert.equal(res.live.openShortCount, 3);
  assert.equal(res.live.openCount, 4);
});

test('watched coins stay isolated from Brkt3 strategy caps and midnight restart keeps persisted previousMarket', async (t) => {
  // 1. With 3 open watched SHORTs under 3L+3S, a real Top-3 SHORT and another watched SHORT both still open,
  // and openCounts tracks only strategy (non-watched) trades across opens and closes.
  const h1Short: Candle[] = [];
  const h1Flat: Candle[] = [];
  const h1Stop: Candle[] = [];
  for (let i = -24; i < 5; i++) {
    const openTime = DAY0 + i * HOUR;
    h1Flat.push(candle(openTime, 1, 1.01, 0.99, 1));
    h1Stop.push(i === 3 ? candle(openTime, 1, 1.6, 0.99, 1.55) : candle(openTime, 1, 1.01, 0.99, 1));
    if (i === 1) {
      h1Short.push(candle(openTime, 1, 1.0, 0.91, 0.92, HOUR, 0.4));
    } else if (i >= 2) {
      h1Short.push(candle(openTime, 0.92, 0.93, 0.91, 0.92, HOUR, 0.5));
    } else {
      h1Short.push(candle(openTime, 1, 1.01, 0.99, 1));
    }
  }
  const d1: Candle[] = [
    { ...candle(DAY0 - 2 * DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
  ];
  let now = DAY0 + 2 * HOUR + 3000;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    const sym = searchParams.get('symbol') ?? '';
    if (pathname === '/fapi/v1/klines') {
      const src =
        searchParams.get('interval') === '1d'
          ? d1
          : sym === 'TOP1USDT' || sym === 'W4USDT'
            ? h1Short
            : sym === 'W1USDT'
              ? h1Stop
              : h1Flat;
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      return Response.json([{ timestamp: DAY0 + HOUR, longShortRatio: '1.85' }]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      return Response.json([
        { timestamp: DAY0 - 11 * HOUR, sumOpenInterest: '1000' },
        { timestamp: DAY0 + HOUR, sumOpenInterest: '1020' },
      ]);
    }
    if (pathname === '/fapi/v1/fundingRate') return Response.json([]);
    return new Response('', { status: 404 });
  });

  const makeWatchedShort = (symbol: string): BrktTradeRecord => ({
    id: `${symbol}-${DAY0 - 2 * HOUR}`,
    strategyVersion: 3,
    symbol,
    side: 'SHORT',
    pick: { kind: 'watched', rank: 0 },
    candle: DAY0 - 2 * HOUR,
    openedAt: DAY0 - HOUR,
    closedAt: null,
    won: null,
    entry: 1,
    stopLoss: 1.5,
    takeProfit: 0.5,
    slPct: 0.1,
    tpPct: 0.2,
    atrMult: 3,
    rr: 2,
    risk: 0.6,
    r: null,
    fundingR: 0,
    decimals: 4,
  });
  const initCoins = {
    W1USDT: {
      pick: { kind: 'watched' as const, rank: 0 },
      rules: RULES,
      memory: { candle: DAY0, formingCandle: 0, trade: makeWatchedShort('W1USDT'), shadowTrade: null },
    },
    W2USDT: {
      pick: { kind: 'watched' as const, rank: 0 },
      rules: RULES,
      memory: { candle: DAY0, formingCandle: 0, trade: makeWatchedShort('W2USDT'), shadowTrade: null },
    },
    W3USDT: {
      pick: { kind: 'watched' as const, rank: 0 },
      rules: RULES,
      memory: { candle: DAY0, formingCandle: 0, trade: makeWatchedShort('W3USDT'), shadowTrade: null },
    },
    W4USDT: {
      pick: { kind: 'watched' as const, rank: 0 },
      rules: RULES,
      memory: { candle: DAY0, formingCandle: 0, trade: null, shadowTrade: null },
    },
    TOP1USDT: {
      pick: { kind: 'volatile' as const, rank: 1 },
      rules: RULES,
      memory: { candle: DAY0, formingCandle: 0, trade: null, shadowTrade: null },
    },
  };
  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['TOP1USDT', 'W1USDT', 'W2USDT', 'W3USDT', 'W4USDT'],
      coins: [{ symbol: 'TOP1USDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.3 }],
    },
    rules: { W1USDT: RULES, W2USDT: RULES, W3USDT: RULES, W4USDT: RULES, TOP1USDT: RULES },
  };
  const watcher = new BrktWatcher({
    memory: { alertNumber: 0, lastScanDay: DAY0, unsent: [], coins: initCoins },
    trades: [makeWatchedShort('W1USDT'), makeWatchedShort('W2USDT'), makeWatchedShort('W3USDT')],
  });
  const res = await watcher.check(
    scan,
    { settings: DEFAULT_BRKT_SETTINGS, watchlist: ['W1USDT', 'W2USDT', 'W3USDT', 'W4USDT'] },
    now,
  );
  assert.ok(
    res.trades.find((tr) => tr.symbol === 'TOP1USDT' && tr.side === 'SHORT'),
    'real Top-3 SHORT opens even with 3 watched SHORTs active',
  );
  assert.ok(
    res.trades.find((tr) => tr.symbol === 'W4USDT' && tr.side === 'SHORT'),
    '4th watched SHORT opens independently without strategy cap blocking it',
  );
  assert.equal(res.live.openShortCount, 1, 'openShortCount excludes watched trades');
  assert.equal(res.live.openCount, 1, 'openCount excludes watched trades');

  // Closing watched W1USDT on bar 3 must never decrement strategy openCount below 1.
  now = DAY0 + 4 * HOUR + 3000;
  const res2 = await watcher.check(
    scan,
    { settings: DEFAULT_BRKT_SETTINGS, watchlist: ['W1USDT', 'W2USDT', 'W3USDT', 'W4USDT'] },
    now,
  );
  assert.ok(res2.trades.find((tr) => tr.symbol === 'W1USDT' && tr.closedAt !== null));
  assert.equal(res2.live.openShortCount, 1, 'watched close keeps strategy openShortCount intact');
  assert.equal(res2.live.openCount, 1, 'watched close keeps strategy openCount intact');

  // 2. Restarting BrktWatcher across UTC midnight preserves Day 1 market in memory so Day 1 23:00 bar uses Day 1 regime.
  const h1Mid: Candle[] = [];
  for (let i = -1; i < 25; i++) {
    const openTime = DAY0 + i * HOUR;
    if (i === 23) h1Mid.push(candle(openTime, 1, 1.0, 0.91, 0.92, HOUR, 0.4));
    else if (i === 24) h1Mid.push(candle(openTime, 0.92, 0.93, 0.91, 0.92, HOUR, 0.5));
    else h1Mid.push(candle(openTime, 1, 1.01, 0.99, 1));
  }
  const d1Mid: Candle[] = [
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
    { ...candle(DAY0 + DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
  ];
  let midNow = DAY0 + 23 * HOUR + 30 * 60_000;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    if (pathname === '/fapi/v1/klines') {
      const src = searchParams.get('interval') === '1d' ? d1Mid : h1Mid;
      return Response.json(src.filter((c) => c.openTime <= midNow).map(rawCandle));
    }
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      return Response.json([{ timestamp: DAY0 + 23 * HOUR, longShortRatio: '1.85' }]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      return Response.json([
        { timestamp: DAY0 + 11 * HOUR, sumOpenInterest: '1000' },
        { timestamp: DAY0 + 23 * HOUR, sumOpenInterest: '1020' },
      ]);
    }
    return new Response('', { status: 404 });
  });

  const day1Scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['MIDUSDT'],
      coins: [{ symbol: 'MIDUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.3 }],
    },
    rules: { MIDUSDT: RULES },
  };
  const day2Scan: SavedScan = {
    scan: {
      time: DAY0 + DAY + 30_000,
      day: DAY0 + DAY,
      // Day 2 blocks SHORTs (alt14 >= +10%), whereas Day 1 was NEUTRAL.
      market: { alt14: 0.14, btc7: 0.02, btc30: 0.04 },
      symbols: ['MIDUSDT'],
      coins: [{ symbol: 'MIDUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.3 }],
    },
    rules: { MIDUSDT: RULES },
  };
  const beforeRestart = new BrktWatcher({ memory: null, trades: [] });
  const savedDay1 = await beforeRestart.check(
    day1Scan,
    { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] },
    midNow,
  );
  assert.deepEqual(savedDay1.memory.currentMarket, { day: DAY0, market: NEUTRAL });

  // Simulate full process restart across 00:00 UTC using only persisted memory.
  midNow = DAY0 + DAY + 30_000;
  const afterRestart = new BrktWatcher({ memory: savedDay1.memory, trades: [] });
  const rollover = await afterRestart.check(
    day2Scan,
    { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] },
    midNow,
  );
  assert.equal(rollover.trades.length, 1, 'Day 1 23:00 SHORT fires using persisted Day 1 NEUTRAL market');
  assert.equal(rollover.trades[0].candle, DAY0 + 23 * HOUR);
  assert.deepEqual(rollover.memory.previousMarket, { day: DAY0, market: NEUTRAL });
  assert.deepEqual(rollover.memory.currentMarket, { day: DAY0 + DAY, market: day2Scan.scan.market });
});

test('summarizeBrkt anchors day cutoff and daily buckets strictly to UTC across timezones', () => {
  const now = Date.UTC(2026, 11, 17, 2, 0); // 10:00 in UTC+8, 18:00 Dec 16 in UTC-8
  const makeClosed = (id: string, closedAt: number, won: boolean): BrktTradeRecord => ({
    id,
    strategyVersion: BRKT_STRATEGY_VERSION,
    symbol: `${id}USDT`,
    side: 'SHORT',
    pick: { kind: 'volatile', rank: 1 },
    candle: closedAt - 4 * HOUR,
    openedAt: closedAt - 3 * HOUR,
    closedAt,
    won,
    entry: 1,
    stopLoss: 1.08,
    takeProfit: 0.84,
    slPct: 0.08,
    tpPct: 0.16,
    risk: 0.6,
    r: brktResultOf(won, 0.08, 0.16),
    fundingR: 0,
    decimals: 4,
  });
  const trades = [
    // 22:00 UTC on Dec 16 (06:00 Dec 17 in UTC+8) -> MUST belong to UTC 2026-12-16, NOT Dec 17 day tab.
    makeClosed('PREV', Date.UTC(2026, 11, 16, 22, 0), true),
    // 00:30 UTC on Dec 17 (16:30 Dec 16 in UTC-8) -> MUST belong to UTC 2026-12-17 and appear in day tab.
    makeClosed('CURR', Date.UTC(2026, 11, 17, 0, 30), false),
  ];
  const summary = summarizeBrkt(trades, DEFAULT_BRKT_SETTINGS, now);
  assert.equal(summary.day.from, Date.UTC(2026, 11, 17, 0, 0));
  assert.equal(summary.day.trades, 1);
  assert.deepEqual(
    summary.day.daily.map((d) => d.day),
    ['2026-12-17'],
  );
  assert.deepEqual(
    summary.all.daily.map((d) => d.day),
    ['2026-12-16', '2026-12-17'],
  );
});

test('BrktWatcher fetches missing OI and L/S for brktHistory even when checkBarEntry skips a capped or paused breakout', async (t) => {
  const breakBarTime = DAY0 + 2 * HOUR;
  const h1: Candle[] = [];
  for (let i = -24; i < 4; i++) {
    const openTime = DAY0 + i * HOUR;
    if (i === 2) h1.push(candle(openTime, 1, 1.0, 0.9, 0.91, HOUR, 0.4));
    else if (i === 3) h1.push(candle(openTime, 0.91, 0.92, 0.9, 0.91, HOUR, 0.5));
    else h1.push(candle(openTime, 1, 1.01, 0.99, 1));
  }
  const d1: Candle[] = [
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
  ];
  let now = DAY0 + 1 * HOUR + 3000;
  let lsCalls = 0;
  let oiCalls = 0;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    if (pathname === '/fapi/v1/klines') {
      const src = searchParams.get('interval') === '1d' ? d1 : h1;
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/futures/data/globalLongShortAccountRatio') {
      lsCalls++;
      return Response.json([{ timestamp: breakBarTime, longShortRatio: '1.85' }]);
    }
    if (pathname === '/futures/data/openInterestHist') {
      oiCalls++;
      return Response.json([
        { timestamp: breakBarTime - 12 * HOUR, sumOpenInterest: '1000' },
        { timestamp: breakBarTime, sumOpenInterest: '1050' },
      ]);
    }
    return new Response('', { status: 404 });
  });

  const history = new BrktCoinHistory(async () => ({
    since: DAY0 - 30 * DAY,
    lastCandle: DAY0 + HOUR,
    open: null,
    closed: [],
  }));
  const watcher = new BrktWatcher({ memory: null, trades: [] }, null, () => {}, history);
  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['CAPUSDT'],
      coins: [{ symbol: 'CAPUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.3 }],
    },
    rules: { CAPUSDT: RULES },
  };
  // Pause Brkt3 so checkBarEntry returns early without ever fetching OI or L/S.
  const pausedSettings = { ...DEFAULT_BRKT_SETTINGS, enabled: false };

  // Tick 1 queues the initial 1-year history replay; wait a microtask turn for it to populate.
  await watcher.check(scan, { settings: pausedSettings, watchlist: [] }, now);
  await new Promise((resolve) => setTimeout(resolve, 20));
  await watcher.check(scan, { settings: pausedSettings, watchlist: [] }, now + 1000);

  // Tick 2 closes the breakout bar at DAY0 + 2h while paused (checkBarEntry exits early).
  now = DAY0 + 3 * HOUR + 3000;
  const res = await watcher.check(scan, { settings: pausedSettings, watchlist: [] }, now);
  assert.equal(res.trades.length, 0, 'paused watcher does not open a live trade');
  assert.ok(lsCalls >= 1 && oiCalls >= 1, 'history pre-fetches missing OI and L/S for breakout bar');
  const histDoc = res.history.get('CAPUSDT');
  assert.ok(histDoc, 'history document emitted with new breakout');
  assert.equal(histDoc.trades.length, 1);
  assert.equal(histDoc.trades[0].side, 'SHORT');
  assert.equal(histDoc.trades[0].oiChange12h, 0.05);
  assert.equal(histDoc.trades[0].takerBuyRatio, 0.4);
  assert.equal(histDoc.trades[0].checks?.retailTrapped, true);
});

test('BrktWatcher.prewarmMetrics warms L/S and OI for Paper picks, botExtraCoins, and open Paper trades with zero :00 REST waits', async (t) => {
  // Base 24 closed bars [DAY0 - 22h .. DAY0 + 1h], then bar at DAY0 + 2h breaks SHORT on PICKUSDT and EXTRAUSDT.
  const barOpen = DAY0 + 2 * HOUR;
  const makeBars = (breaks: boolean): Candle[] => {
    const out: Candle[] = [];
    for (let i = -22; i <= 3; i++) {
      const openTime = DAY0 + i * HOUR;
      if (i === 2 && breaks) out.push(candle(openTime, 1, 1.0, 0.9, 0.91, HOUR, 0.4));
      else if (i === 3) out.push(candle(openTime, 0.91, 0.92, 0.9, 0.91, HOUR, 0.5));
      else out.push(candle(openTime, 1, 1.01, 0.99, 1));
    }
    return out;
  };
  const h1BySymbol: Record<string, Candle[]> = {
    PICKUSDT: makeBars(true),
    OPENUSDT: makeBars(false),
    EXTRAUSDT: makeBars(true),
    ROTUSDT: makeBars(false),
  };
  const d1: Candle[] = [
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
  ];

  let now = barOpen + 57 * 60_000 + 3000;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    if (pathname === '/fapi/v1/klines') {
      const sym = searchParams.get('symbol')!;
      const src = searchParams.get('interval') === '1d' ? d1 : h1BySymbol[sym];
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/fapi/v1/premiumIndex' || pathname === '/fapi/v1/fundingInfo') {
      return Response.json([]);
    }
    return new Response('', { status: 404 });
  });

  const lsCalls: string[] = [];
  const oiCalls: string[] = [];
  const logs: string[] = [];
  const saved: BrktSaved = {
    memory: {
      alertNumber: 0,
      lastScanDay: DAY0,
      unsent: [],
      coins: {
        OPENUSDT: {
          pick: { kind: 'volatile', rank: 2 },
          rules: RULES,
          memory: {
            candle: barOpen - HOUR,
            formingCandle: 0,
            trade: {
              id: 'OPENUSDT-open',
              strategyVersion: BRKT_STRATEGY_VERSION,
              symbol: 'OPENUSDT',
              side: 'SHORT',
              pick: { kind: 'volatile', rank: 2 },
              candle: barOpen - 2 * HOUR,
              openedAt: barOpen - HOUR,
              closedAt: null,
              won: null,
              entry: 1,
              stopLoss: 1.1,
              takeProfit: 0.8,
              slPct: 0.1,
              tpPct: 0.2,
              atrMult: 3,
              rr: 2,
              risk: 0.65,
              r: null,
              fundingR: 0,
              decimals: 4,
            },
            shadowTrade: null,
          },
        },
      },
    },
    trades: [],
  };

  const watcher = new BrktWatcher(
    saved,
    null,
    (msg) => logs.push(msg),
    null,
    async (symbol, _start, end) => {
      lsCalls.push(`${symbol}@${end}`);
      return [{ timestamp: barOpen, longShortRatio: 1.85 }];
    },
    async (symbol, _start, end) => {
      oiCalls.push(`${symbol}@${end}`);
      return [
        { timestamp: barOpen - 12 * HOUR, sumOpenInterest: 1000 },
        { timestamp: barOpen, sumOpenInterest: 1050 },
      ];
    },
  );

  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['PICKUSDT', 'OPENUSDT', 'EXTRAUSDT', 'ROTUSDT'],
      coins: [
        { symbol: 'PICKUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.4 },
        { symbol: 'OPENUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.3 },
        { symbol: 'EXTRAUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.2 },
        { symbol: 'ROTUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.1 },
      ],
    },
    rules: { PICKUSDT: RULES, OPENUSDT: RULES, EXTRAUSDT: RULES, ROTUSDT: RULES },
  };
  const paperInputs: BrktInputs = {
    settings: { ...DEFAULT_BRKT_SETTINGS, volCoins: 2, spikeCoins: 0 },
    watchlist: [],
  };
  const botCandidates: string[] = [];
  const botOverlay = {
    strategy: { ...DEFAULT_BRKT_SETTINGS, volCoins: 3 as const, spikeCoins: 0 as const },
    evaluateEntries: true,
    openSymbols: ['ROTUSDT'],
    onSignals: ({ candidates }: { candidates: { symbol: string }[] }) => {
      botCandidates.push(...candidates.map((c) => c.symbol));
    },
  };

  // :57:03 regular check registers this.coins (PICKUSDT, OPENUSDT) and botExtraCoins (EXTRAUSDT, ROTUSDT).
  // Step 3 warms OI for PICKUSDT only (skips OPENUSDT because coin.memory.trade !== null, and skips botExtraCoins).
  await watcher.check(scan, paperInputs, now, botOverlay);
  assert.deepEqual(oiCalls, [`PICKUSDT@${barOpen}`]);
  assert.deepEqual(lsCalls, []);

  // Pre-warm at :57:03 warms L/S for PICKUSDT + both L/S and OI for OPENUSDT and EXTRAUSDT; skips ROTUSDT.
  const prewarm1 = await watcher.prewarmMetrics(scan, paperInputs, now, botOverlay);
  assert.equal(prewarm1.barOpenTime, barOpen);
  assert.equal(prewarm1.warmed, 3);
  assert.equal(prewarm1.alreadyCached, 0);
  assert.deepEqual(
    new Set(lsCalls),
    new Set([`PICKUSDT@${barOpen}`, `OPENUSDT@${barOpen}`, `EXTRAUSDT@${barOpen}`]),
  );
  assert.deepEqual(
    new Set(oiCalls),
    new Set([`PICKUSDT@${barOpen}`, `OPENUSDT@${barOpen}`, `EXTRAUSDT@${barOpen}`]),
  );
  assert.deepEqual(logs, [], 'prewarmMetrics stays silent on success');

  // Calling prewarmMetrics again at :58:03 is a complete RAM no-op.
  const prewarm2 = await watcher.prewarmMetrics(scan, paperInputs, barOpen + 58 * 60_000 + 3000, botOverlay);
  assert.equal(prewarm2.warmed, 0);
  assert.equal(prewarm2.alreadyCached, 3);
  assert.equal(lsCalls.length, 3);
  assert.equal(oiCalls.length, 3);

  // Subsequent :00:03 breakout check hits RAM with ZERO additional L/S calls and zero OI calls for barOpen!
  const lsBeforeClose = lsCalls.length;
  const oiForBarOpenBefore = oiCalls.filter((c) => c.endsWith(`@${barOpen}`)).length;
  now = barOpen + HOUR + 3000;
  const closeRes = await watcher.check(scan, paperInputs, now, botOverlay);
  assert.equal(lsCalls.length, lsBeforeClose, ':00 breakout makes 0 extra fetchLongShort calls');
  assert.equal(
    oiCalls.filter((c) => c.endsWith(`@${barOpen}`)).length,
    oiForBarOpenBefore,
    ':00 breakout makes 0 extra fetchOpenInterest calls for the closing bar',
  );
  assert.ok(closeRes.trades.some((tr) => tr.symbol === 'PICKUSDT' && tr.candle === barOpen));
  assert.deepEqual(new Set(botCandidates), new Set(['PICKUSDT', 'EXTRAUSDT']));
});

test('BrktWatcher.prewarmMetrics applies 3% proximity filter to watched coins, handles errors, gating, and 23:57 UTC rollover', async (t) => {
  const bar23 = DAY0 + 23 * HOUR;
  const makeWatchedBars = (liveClose: number, spikeAtClose = false): Candle[] => {
    const out: Candle[] = [];
    for (let i = -1; i <= 24; i++) {
      const openTime = DAY0 + i * HOUR;
      if (i === 23) {
        const close = spikeAtClose ? 0.85 : liveClose;
        out.push(candle(openTime, 1.0, 1.0, Math.min(close, 1.0), close, HOUR, 0.4));
      } else if (i === 24) {
        out.push(candle(openTime, 0.85, 0.86, 0.84, 0.85, HOUR, 0.5));
      } else {
        // Rolling 24h band: [0.90, 1.10]
        out.push(candle(openTime, 1.0, 1.1, 0.9, 1.0));
      }
    }
    return out;
  };

  let spikeFar = false;
  let now = bar23 + 57 * 60_000 + 3000;
  const d1: Candle[] = [
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
  ];
  const d1LowVol: Candle[] = [
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 30_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.95, 1, DAY), quoteVolume: 30_000_000 },
  ];

  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    if (pathname === '/fapi/v1/klines') {
      const sym = searchParams.get('symbol')!;
      if (searchParams.get('interval') === '1d') {
        return Response.json(
          (sym === 'LOWVOLUSDT' ? d1LowVol : d1).filter((c) => c.openTime <= now).map(rawCandle),
        );
      }
      const src =
        sym === 'NEARUSDT'
          ? makeWatchedBars(0.92) // 2.2% above 0.90 -> within 3%
          : sym === 'FARUSDT'
            ? makeWatchedBars(1.0, spikeFar) // 11% from both 0.90 and 1.10 -> skipped until spike
            : makeWatchedBars(1.0);
      return Response.json(src.filter((c) => c.openTime <= now).map(rawCandle));
    }
    if (pathname === '/fapi/v1/premiumIndex' || pathname === '/fapi/v1/fundingInfo') {
      return Response.json([]);
    }
    return new Response('', { status: 404 });
  });

  let failLsOnce = true;
  const lsCalls: string[] = [];
  const watcher = new BrktWatcher(
    { memory: null, trades: [] },
    null,
    () => {},
    null,
    async (symbol, _s, end) => {
      lsCalls.push(`${symbol}@${end}`);
      if (failLsOnce && symbol === 'NEARUSDT') {
        failLsOnce = false;
        throw new Error('transient timeout');
      }
      return [{ timestamp: bar23, longShortRatio: 1.9 }];
    },
    async () => [
      { timestamp: bar23 - 12 * HOUR, sumOpenInterest: 1000 },
      { timestamp: bar23, sumOpenInterest: 1050 },
    ],
  );

  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['LOWVOLUSDT', 'NEARUSDT', 'FARUSDT'],
      coins: [
        { symbol: 'LOWVOLUSDT', volume: 30_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.4 },
        { symbol: 'NEARUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.2 },
        { symbol: 'FARUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.1 },
      ],
    },
    rules: { LOWVOLUSDT: RULES, NEARUSDT: RULES, FARUSDT: RULES },
  };
  const inputs: BrktInputs = {
    settings: { ...DEFAULT_BRKT_SETTINGS, volCoins: 1, spikeCoins: 0 },
    watchlist: ['NEARUSDT', 'FARUSDT'],
  };

  // Register coins at 23:57:03 UTC.
  await watcher.check(scan, inputs, now);

  // Disabled Paper + absent/locked Bot skips pre-warm completely.
  const disabledRes = await watcher.prewarmMetrics(
    scan,
    { ...inputs, settings: { ...inputs.settings, enabled: false } },
    now,
    { strategy: inputs.settings, evaluateEntries: false, onSignals: () => {} },
  );
  assert.equal(disabledRes.warmed, 0);
  assert.equal(lsCalls.length, 0);

  // Disabled Paper + active Bot skips <$50M Bot picks.
  const lowVolBotRes = await watcher.prewarmMetrics(
    scan,
    { ...inputs, settings: { ...inputs.settings, enabled: false } },
    now,
    { strategy: inputs.settings, evaluateEntries: true, onSignals: () => {} },
  );
  assert.equal(lowVolBotRes.warmed, 0);
  assert.equal(lsCalls.length, 0);

  // Enabled Paper at 23:57:03 warms LOWVOLUSDT (<$50M Paper pick) + NEARUSDT (<=3%) for 23:00:00 (not 00:00:00),
  // skips FARUSDT, and swallows transient NEARUSDT failure without caching null.
  const warm2357 = await watcher.prewarmMetrics(scan, inputs, now);
  assert.equal(warm2357.barOpenTime, bar23);
  assert.deepEqual(new Set(lsCalls), new Set([`LOWVOLUSDT@${bar23}`, `NEARUSDT@${bar23}`]));

  // Retry at 23:58:03 skips already-warm LOWVOLUSDT and cleanly retries NEARUSDT!
  const warm2358 = await watcher.prewarmMetrics(scan, inputs, bar23 + 58 * 60_000 + 3000);
  assert.equal(warm2358.warmed, 1);
  assert.equal(warm2358.alreadyCached, 1);
  assert.equal(lsCalls.filter((c) => c === `NEARUSDT@${bar23}`).length, 2);

  // If FARUSDT unexpectedly spikes past 0.90 at 00:00:03, lazy fetch still fires cleanly.
  spikeFar = true;
  now = DAY0 + DAY + 3000;
  const closeRes = await watcher.check(scan, inputs, now);
  assert.ok(lsCalls.includes(`FARUSDT@${bar23}`), 'skipped watched coin falls back lazily at :00');
  assert.ok(closeRes.trades.some((tr) => tr.symbol === 'FARUSDT' && tr.candle === bar23));
});

test('BrktWatcher.activeHourlySymbols scopes WS barrier to strategy picks, real open strategy trades, and botExtraCoins', async (t) => {
  const barOpen = DAY0 + 2 * HOUR;
  const bars: Candle[] = [];
  for (let i = -24; i <= 2; i++) bars.push(candle(DAY0 + i * HOUR, 1, 1.01, 0.99, 1));
  const d1: Candle[] = [
    { ...candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
    { ...candle(DAY0, 1, 1.05, 0.95, 1, DAY), quoteVolume: 120_000_000 },
  ];
  const now = barOpen + 3000;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    if (pathname === '/fapi/v1/klines') {
      return Response.json(
        (searchParams.get('interval') === '1d' ? d1 : bars).filter((c) => c.openTime <= now).map(rawCandle),
      );
    }
    if (pathname === '/fapi/v1/premiumIndex' || pathname === '/fapi/v1/fundingInfo') return Response.json([]);
    return new Response('', { status: 404 });
  });

  const makeTrade = (sym: string, shadow: boolean): BrktTradeRecord => ({
    id: `${sym}-1`,
    strategyVersion: BRKT_STRATEGY_VERSION,
    symbol: sym,
    side: 'SHORT',
    pick: { kind: 'volatile', rank: 1 },
    candle: DAY0,
    openedAt: DAY0 + HOUR,
    closedAt: null,
    won: null,
    entry: 1,
    stopLoss: 1.1,
    takeProfit: 0.8,
    slPct: 0.1,
    tpPct: 0.2,
    atrMult: 3,
    rr: 2,
    risk: 0.65,
    shadow,
    r: null,
    fundingR: 0,
    decimals: 4,
  });

  const saved: BrktSaved = {
    memory: {
      alertNumber: 0,
      lastScanDay: DAY0,
      unsent: [],
      coins: {
        OPENSTRATUSDT: {
          pick: { kind: 'volatile', rank: 2 },
          rules: RULES,
          memory: {
            candle: barOpen,
            formingCandle: 0,
            trade: makeTrade('OPENSTRATUSDT', false),
            shadowTrade: null,
          },
        },
        SHADOWONLYUSDT: {
          pick: { kind: 'volatile', rank: 3 },
          rules: RULES,
          memory: {
            candle: barOpen,
            formingCandle: 0,
            trade: null,
            shadowTrade: makeTrade('SHADOWONLYUSDT', true),
          },
        },
      },
    },
    trades: [],
  };

  const watcher = new BrktWatcher(
    saved,
    null,
    () => {},
    null,
    async () => [],
    async () => [],
  );

  // Even before first check(), shadow-only rotated coin is excluded while open strategy trade is kept.
  assert.deepEqual(watcher.activeHourlySymbols(), ['OPENSTRATUSDT']);

  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['PICK1USDT', 'BOTEXTRAUSDT', 'WATCHEDUSDT', 'OPENSTRATUSDT', 'SHADOWONLYUSDT'],
      coins: [
        { symbol: 'PICK1USDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.4 },
        { symbol: 'BOTEXTRAUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.3 },
        { symbol: 'WATCHEDUSDT', volume: 120_000_000, volumeRatio: 1.5, change: -0.05, swing: 0.1 },
      ],
    },
    rules: {
      PICK1USDT: RULES,
      BOTEXTRAUSDT: RULES,
      WATCHEDUSDT: RULES,
      OPENSTRATUSDT: RULES,
      SHADOWONLYUSDT: RULES,
    },
  };

  await watcher.check(
    scan,
    { settings: { ...DEFAULT_BRKT_SETTINGS, volCoins: 1, spikeCoins: 0 }, watchlist: ['WATCHEDUSDT'] },
    now,
    {
      strategy: { ...DEFAULT_BRKT_SETTINGS, volCoins: 2, spikeCoins: 0 },
      evaluateEntries: true,
      openSymbols: [],
      onSignals: () => {},
    },
  );

  assert.deepEqual(
    new Set(watcher.activeHourlySymbols()),
    new Set(['PICK1USDT', 'OPENSTRATUSDT', 'BOTEXTRAUSDT']),
    'excludes watched and rotated-off shadowTrade-only coins from WS barrier',
  );
});

test('BrktCoinHistory parallel shadow slots prevent Low breakouts from masking Med+ entries without extra replays', async () => {
  // Build 24 warmup bars in [98, 100], then:
  // - Bar 24 (t0): LONG breakout at 100.3 (Low 2/5: LONG=0, overshoot<0.5 ATR=0, SL uncapped=1, Vol>=100M=1, LS=1.5->trapped=0) -> shadowOpen under MED
  // - Bar 25 (t0 + 1h): LONG breakout at 103.0 (Med 3/5: decisiveBreak=1, slUncapped=1, highLiquidity=1, LS=0.4->trapped=1 -> High 4/5 or Med 3/5 w/ Rule C) -> enters open without being masked by Bar 24!
  // - Bar 26 (t0 + 2h): another Low breakout while open is active -> ignored by shadowOpen (strict watcher.ts parity)
  // - Bar 27 (t0 + 3h): rallies to hit TP for both shadowOpen (Bar 24) and open (Bar 25)
  const bars: Candle[] = [];
  for (let i = 0; i < 25; i++) {
    bars.push(candle(DAY0 + i * HOUR, 99, 100, 98, 99.2, HOUR, 0.5));
  }
  const tLow = DAY0 + 25 * HOUR;
  const tMed = DAY0 + 26 * HOUR;
  const tAfter = DAY0 + 27 * HOUR;
  const tExit = DAY0 + 28 * HOUR;

  // Bar 25: subtle LONG breakout above 100 (overshoot = 0.2 / 2 = 0.1 ATR < 0.5 -> decisiveBreak=false, LS=1.4 -> trapped=false -> Low 1/5)
  bars.push(candle(tLow, 99.5, 100.4, 99.3, 100.2, HOUR, 0.6));
  // Bar 26: strong LONG breakout above 100.4 (close=102.5, overshoot > 0.5 ATR -> decisiveBreak=true, LS=0.5 -> trapped=true, vol=80M < 100M -> Med 3/5 w/ Rule C)
  bars.push(candle(tMed, 100.2, 102.8, 100.0, 102.5, HOUR, 0.62));
  // Bar 27: holds inside SL/TP of both trades
  bars.push(candle(tAfter, 102.5, 104.0, 102.0, 103.5, HOUR, 0.6));
  // Bar 28: pumps sharply to hit TP of both trades
  bars.push(candle(tExit, 103.5, 125.0, 103.0, 124.0, HOUR, 0.6));

  const daily = [
    { ...candle(DAY0 - DAY, 99, 100, 98, 99, DAY, 0.5), quoteVolume: 80_000_000 },
    { ...candle(DAY0, 99, 100, 98, 99, DAY, 0.5), quoteVolume: 80_000_000 },
  ];
  const lsMap = new Map<number, number>([
    [tLow, 1.4], // LONG with LS > 1 -> retailTrapped = false -> score 1/5 (slUncapped only, vol 80M < 100M) -> LOW
    [tMed, 0.5], // LONG with LS < 1 -> retailTrapped = true + decisiveBreak + slUncapped -> score 3/5 MED Rule C
    [tAfter, 1.5],
  ]);
  const oiMap = new Map<number, number>([
    [tLow - 12 * HOUR, 1000],
    [tLow, 1050],
    [tMed - 12 * HOUR, 1000],
    [tMed, 1060],
    [tAfter - 12 * HOUR, 1000],
    [tAfter, 1070],
  ]);

  // 1. Full replay under MED must emit BOTH the Low shadow trade and the unmasked Med active trade.
  const full = replayBrktCandles(bars, daily, [], [], DEFAULT_BRKT_SETTINGS, RULES, DAY0, lsMap, oiMap);
  assert.ok(full);
  assert.equal(full.closed.length, 2, 'both Low shadow trade and unmasked Med active trade closed');
  const fullEntries = full.closed.map((tr) => tr.entry).sort((a, b) => a - b);
  assert.deepEqual(fullEntries, [100.2, 102.5]);
  assert.equal(
    full.byMinConf?.LOW.closed.length,
    1,
    'under LOW floor, Bar 24 occupies open and blocks Bar 25',
  );
  assert.equal(
    full.byMinConf?.HIGH.closed.length,
    1,
    'under HIGH floor, Bar 24 occupies shadowOpen and blocks Bar 25 shadow',
  );

  // 2. Incremental BrktCoinHistory.update shows simultaneous Open rows, sorts newest first, and switches floors with zero REST replays.
  let replayCalls = 0;
  const history = new BrktCoinHistory(async (_sym, s, r) => {
    replayCalls++;
    return replayBrktCandles(bars.slice(0, 25), daily, [], [], s, r, DAY0, lsMap, oiMap);
  });

  const baseCheck = (closed1h: Candle[], settings = DEFAULT_BRKT_SETTINGS, now = DAY0 + 26 * HOUR) => ({
    symbol: 'MAGMAUSDT',
    closed1h,
    prevHigh: 100,
    prevLow: 98,
    yestVolume: 80_000_000,
    daily,
    scanDay: DAY0 + DAY,
    market: NEUTRAL,
    lsByBarTime: lsMap,
    oiByBarTime: oiMap,
    rules: RULES,
    settings,
    now,
  });

  assert.equal(history.update(baseCheck(bars.slice(0, 25))), null);
  await history.idle();
  assert.equal(replayCalls, 1);

  // Initial document after warmup (0 trades)
  const initialDoc = history.update(baseCheck(bars.slice(0, 25)));
  assert.ok(initialDoc);
  assert.equal(initialDoc.trades.length, 0);

  // Advance through Bar 25 (Low) and Bar 26 (Med) -> BOTH are simultaneously open under MED, sorted newest first!
  const overlapDoc = history.update(baseCheck(bars.slice(0, 27), DEFAULT_BRKT_SETTINGS, tMed + HOUR + 5_000));
  assert.ok(overlapDoc);
  assert.equal(overlapDoc.trades.length, 2, 'simultaneous Low shadowOpen and Med open are both visible');
  assert.equal(overlapDoc.trades[0].entry, 102.5, 'newest entry (Med) appears first');
  assert.equal(overlapDoc.trades[0].won, null);
  assert.equal(overlapDoc.trades[1].entry, 100.2, 'older shadow entry (Low) appears second');
  assert.equal(overlapDoc.trades[1].won, null);

  // Switching minConfidence to LOW and back to MED reuses RAM floor books with ZERO extra REST replays.
  const lowFloorDoc = history.update(
    baseCheck(bars.slice(0, 27), { ...DEFAULT_BRKT_SETTINGS, minConfidence: 'LOW' }, tMed + HOUR + 10_000),
  );
  assert.ok(lowFloorDoc);
  assert.equal(lowFloorDoc.trades.length, 1);
  assert.equal(lowFloorDoc.trades[0].entry, 100.2);
  assert.equal(replayCalls, 1, 'toggling minConfidence never triggers a REST replay');

  const medAgainDoc = history.update(
    baseCheck(bars.slice(0, 27), DEFAULT_BRKT_SETTINGS, tMed + HOUR + 15_000),
  );
  assert.ok(medAgainDoc);
  assert.equal(medAgainDoc.trades.length, 2);
  assert.equal(replayCalls, 1);

  // No-op check on same bar returns null (no redundant Firestore writes).
  assert.equal(
    history.update(baseCheck(bars.slice(0, 27), DEFAULT_BRKT_SETTINGS, tMed + HOUR + 20_000)),
    null,
  );
});

test('BrktCoinHistory closes live forming-candle exits immediately after 60s guard and avoids false stop-first flip', async () => {
  const bars: Candle[] = [];
  for (let i = 0; i < 25; i++) {
    bars.push(candle(DAY0 + i * HOUR, 99, 100, 98, 99.2, HOUR, 0.5));
  }
  const tSig = DAY0 + 25 * HOUR;
  // Strong Med 3/5 LONG breakout at 102.5 (ATR ~= 2.0, SL ~= 6.0 -> ~96.5, TP ~= 114.5)
  bars.push(candle(tSig, 99.5, 102.8, 99.4, 102.5, HOUR, 0.65));

  const daily = [
    { ...candle(DAY0 - DAY, 99, 100, 98, 99, DAY, 0.5), quoteVolume: 80_000_000 },
    { ...candle(DAY0, 99, 100, 98, 99, DAY, 0.5), quoteVolume: 80_000_000 },
  ];
  const lsMap = new Map<number, number>([[tSig, 0.45]]);
  const oiMap = new Map<number, number>([
    [tSig - 12 * HOUR, 1000],
    [tSig, 1080],
  ]);

  const history = new BrktCoinHistory(async (_sym, s, r) =>
    replayBrktCandles(bars.slice(0, 25), daily, [], [], s, r, DAY0, lsMap, oiMap),
  );
  const openedAt = tSig + HOUR;

  const makeCheck = (closed1h: Candle[], live1h: Candle | null, now: number) => ({
    symbol: 'MAGMAUSDT',
    closed1h,
    live1h,
    prevHigh: 100,
    prevLow: 98,
    yestVolume: 80_000_000,
    daily,
    scanDay: DAY0 + DAY,
    market: NEUTRAL,
    lsByBarTime: lsMap,
    oiByBarTime: oiMap,
    rules: RULES,
    settings: DEFAULT_BRKT_SETTINGS,
    now,
  });

  history.update(makeCheck(bars.slice(0, 25), null, openedAt));
  await history.idle();
  assert.ok(history.update(makeCheck(bars.slice(0, 25), null, openedAt)));

  // At :00:03 (within 60s fresh-open guard): forming bar spiking past TP must NOT close the trade yet.
  const spikeLive = candle(openedAt, 102.5, 125.0, 102.0, 124.0, HOUR, 0.7);
  const openDoc = history.update(makeCheck(bars, spikeLive, openedAt + 3_000));
  assert.ok(openDoc);
  assert.equal(openDoc.trades.length, 1);
  assert.equal(openDoc.trades[0].won, null, '60s fresh-open guard prevents immediate :00:03 close');

  // At :04:00 (past 60s guard): forming bar hitting TP closes immediately with closedAt === now!
  const hitAt = openedAt + 4 * 60_000;
  const tpDoc = history.update(makeCheck(bars, spikeLive, hitAt));
  assert.ok(tpDoc);
  assert.equal(tpDoc.trades.length, 1);
  assert.equal(tpDoc.trades[0].won, true);
  assert.equal(tpDoc.trades[0].closedAt, hitAt, 'live exit uses exact wall-clock now without +1');

  // At :05:00: no redundant doc emitted while bar is still forming.
  assert.equal(history.update(makeCheck(bars, spikeLive, hitAt + 60_000)), null);

  // At next :00 close: even if the finalized 1h bar later crashed through SL, the trade stays a Win (not flipped to SL)!
  const wickedClosed = candle(openedAt, 102.5, 125.0, 80.0, 85.0, HOUR, 0.4);
  const afterClose = history.update(makeCheck([...bars, wickedClosed], null, openedAt + HOUR + 3_000));
  assert.equal(
    afterClose,
    null,
    'already-closed live trade is not double-closed or flipped to SL on bar close',
  );
});

test('BrktWatcher dispatchBotSignals skips prior-day 23:00 bar after 00:00:30 daily scan updates scan.day', async () => {
  const dayD1 = DAY0 + DAY;
  const dayD = dayD1 + DAY;
  const bar23 = dayD - HOUR;
  const h1: Candle[] = [];
  for (let i = 0; i < 24; i++) {
    h1.push(candle(bar23 - (24 - i) * HOUR, 99, 100, 98, 99.2, HOUR, 0.5));
  }
  // 23:00 UTC bar of Day D-1 breaks out strongly (Med+ 4/5 with LS=0.4, OI +10%, taker 0.65).
  h1.push(candle(bar23, 99.5, 103.5, 99.4, 103.0, HOUR, 0.65));
  // Forming 00:00 UTC bar of Day D.
  h1.push(candle(dayD, 103.0, 103.1, 102.9, 103.0, HOUR, 0.5));

  const d1 = [
    { ...candle(dayD1 - DAY, 99, 100, 98, 99, DAY, 0.5), quoteVolume: 120_000_000 },
    { ...candle(dayD1, 99, 103.5, 98, 103, DAY, 0.5), quoteVolume: 120_000_000 },
  ];
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (url: string | URL | Request) => {
    const parsed = new URL(String(url));
    if (parsed.pathname === '/fapi/v1/klines') {
      const interval = parsed.searchParams.get('interval');
      const rows = interval === '1d' ? d1 : h1;
      return Response.json(rows.map(rawCandle));
    }
    if (parsed.pathname === '/fapi/v1/premiumIndex') return Response.json([]);
    if (parsed.pathname === '/fapi/v1/fundingInfo') return Response.json([]);
    if (parsed.pathname === '/fapi/v1/fundingRate') return Response.json([]);
    return new Response('', { status: 404 });
  };
  try {
    const watcher = new BrktWatcher(
      { memory: null, trades: [] },
      null,
      () => {},
      null,
      async () => [{ timestamp: bar23, longShortRatio: 0.4 }],
      async () => [
        { timestamp: bar23 - 12 * HOUR, sumOpenInterest: 1000 },
        { timestamp: bar23, sumOpenInterest: 1100 },
      ],
    );

    const makeScan = (scanDay: number): SavedScan => ({
      scan: {
        time: scanDay + 30_000,
        day: scanDay,
        market: NEUTRAL,
        symbols: ['NEWUSDT'],
        coins: [
          {
            symbol: 'NEWUSDT',
            volume: 120_000_000,
            volumeRatio: 1,
            change: 0.04,
            swing: 0.08,
            prevHigh: 100,
            prevLow: 98,
          },
        ],
      },
      rules: { NEWUSDT: RULES },
    });

    // At 00:00:03 UTC (scan.day is still Day D-1): barDay === scan.day -> emits Bot candidate normally.
    const emittedAt0000: string[] = [];
    await watcher.check(makeScan(dayD1), { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] }, dayD + 3_000, {
      strategy: DEFAULT_BRKT_SETTINGS,
      evaluateEntries: true,
      onSignals: ({ candidates }) => {
        emittedAt0000.push(...candidates.map((c) => c.symbol));
      },
    });
    assert.deepEqual(emittedAt0000, ['NEWUSDT'], '00:00:03 with Day D-1 scan emits Day D-1 23:00 candidate');

    // At 00:01:03 UTC (after 00:00:30 scan sets scan.day = Day D): barDay (Day D-1) !== scan.day -> skipped!
    const emittedAt0001: string[] = [];
    await watcher.check(makeScan(dayD), { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] }, dayD + 63_000, {
      strategy: DEFAULT_BRKT_SETTINGS,
      evaluateEntries: true,
      onSignals: ({ candidates }) => {
        emittedAt0001.push(...candidates.map((c) => c.symbol));
      },
    });
    assert.deepEqual(
      emittedAt0001,
      [],
      '00:01:03 with Day D scan must NOT emit Day D-1 23:00 breakout on Day D picks',
    );
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('checkFormingBreakout returns null when smaAtr is NaN after a >6h exchange outage gap', () => {
  // 15 bars before a 10h outage, then 10 bars after -> 25 total closed bars (>= R24=24),
  // but fewer than atrLen=14 contiguous bars after the >6h gap, so smaAtr returns NaN.
  const closed: Candle[] = [];
  for (let i = 0; i < 15; i++) {
    closed.push(candle(DAY0 + i * HOUR, 99, 100, 98, 99.5));
  }
  const afterGapStart = DAY0 + 25 * HOUR; // 10h gap after bar 14 (openTime = DAY0 + 14h)
  for (let i = 0; i < 10; i++) {
    closed.push(candle(afterGapStart + i * HOUR, 99, 100, 98, 99.5));
  }
  const liveOpen = afterGapStart + 10 * HOUR;
  const live = candle(liveOpen, 99.5, 104, 99.5, 103.5);
  const forming = checkFormingBreakout(
    closed,
    live,
    100,
    98,
    NEUTRAL,
    DEFAULT_BRKT_SETTINGS,
    RULES,
    liveOpen + 55 * 60_000,
  );
  assert.equal(forming, null, 'non-finite ATR after outage gap suppresses forming breakout');
});

test('BrktWatcher preserves lastKnownRules for rotated open Bot symbols dropped from savedScan.rules', async () => {
  const originalFetch = globalThis.fetch;
  const bars: Candle[] = [];
  for (let i = -30; i <= 0; i++) {
    bars.push(candle(DAY0 + i * HOUR, 100, 101, 99, 100));
  }
  const d1 = [
    { ...candle(DAY0 - 2 * DAY, 100, 105, 95, 100, DAY), quoteVolume: 100_000_000 },
    { ...candle(DAY0 - DAY, 100, 105, 95, 100, DAY), quoteVolume: 100_000_000 },
    { ...candle(DAY0, 100, 105, 95, 100, DAY), quoteVolume: 100_000_000 },
  ];
  globalThis.fetch = (async (input: string | URL | Request) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url);
    if (url.pathname.endsWith('/fapi/v1/klines')) {
      return Response.json((url.searchParams.get('interval') === '1d' ? d1 : bars).map(rawCandle));
    }
    if (url.pathname.endsWith('/fapi/v1/fundingRate')) return Response.json([]);
    if (url.pathname.endsWith('/futures/data/globalLongShortAccountRatio')) return Response.json([]);
    if (url.pathname.endsWith('/futures/data/openInterestHist')) return Response.json([]);
    return new Response('', { status: 404 });
  }) as typeof fetch;

  try {
    const watcher = new BrktWatcher({ memory: null, trades: [] });
    const scan1: SavedScan = {
      scan: {
        time: DAY0 + 30_000,
        day: DAY0,
        market: NEUTRAL,
        symbols: ['ROTUSDT'],
        coins: [
          {
            symbol: 'ROTUSDT',
            volume: 100_000_000,
            volumeRatio: 1,
            change: 0.04,
            swing: 0.1,
            prevHigh: 105,
            prevLow: 95,
          },
        ],
      },
      rules: { ROTUSDT: RULES },
    };
    await watcher.check(scan1, { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] }, DAY0 + HOUR + 3_000, {
      strategy: DEFAULT_BRKT_SETTINGS,
      evaluateEntries: false,
      openSymbols: ['ROTUSDT'],
      onSignals: () => {},
    });

    // Tick 2: ROTUSDT drops from both picked coins and savedScan.rules while Bot still holds an open trade.
    const scan2: SavedScan = {
      scan: { time: DAY0 + 2 * HOUR, day: DAY0, market: NEUTRAL, symbols: [], coins: [] },
      rules: {},
    };
    const seenBarUpdates: string[] = [];
    // Tick 2 forgets ROTUSDT from this.coins -> caches its rules in lastKnownRules.
    await watcher.check(scan2, { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] }, DAY0 + 2 * HOUR + 3_000, {
      strategy: DEFAULT_BRKT_SETTINGS,
      evaluateEntries: false,
      openSymbols: ['ROTUSDT'],
      onSignals: ({ barUpdates }) => {
        seenBarUpdates.push(...barUpdates.map((u) => u.symbol));
      },
    });
    // Tick 3: ROTUSDT is no longer in this.coins, so botExtraCoins adopts it using lastKnownRules!
    seenBarUpdates.length = 0;
    await watcher.check(scan2, { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] }, DAY0 + 3 * HOUR + 3_000, {
      strategy: DEFAULT_BRKT_SETTINGS,
      evaluateEntries: false,
      openSymbols: ['ROTUSDT'],
      onSignals: ({ barUpdates }) => {
        seenBarUpdates.push(...barUpdates.map((u) => u.symbol));
      },
    });
    assert.ok(seenBarUpdates.includes('ROTUSDT'), 'botExtraCoins retains rules from lastKnownRules');
  } finally {
    globalThis.fetch = originalFetch;
  }
});
