import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import { resetLimits } from '../src/binance/client.ts';
import { computeBrktLevels, evaluateBrktLevelContext, roundBrktLevels } from '../src/brkt/levels.ts';
import { DEFAULT_BRKT_SETTINGS } from '../src/brkt/settings.ts';
import { BrktWatcher } from '../src/brkt/watcher.ts';
import { priceRules } from '../src/price.ts';
import type { SavedScan } from '../src/run/watcher.ts';
import type { Candle } from '../src/strategy/candles.ts';

const HOUR = 3_600_000;
const DAY = 86_400_000;
const BAR_DAY = Date.UTC(2026, 11, 20);

beforeEach(resetLimits);

const dailyCandles = (
  count: number,
  endExclusiveDay: number,
  lowAt?: (daysAgo: number) => number,
): Candle[] =>
  Array.from({ length: count }, (_, i) => {
    const daysAgo = count - i;
    const openTime = endExclusiveDay - daysAgo * DAY;
    const low = lowAt ? lowAt(daysAgo) : 100 + daysAgo * 0.1;
    return {
      openTime,
      closeTime: openTime + DAY - 1,
      open: low + 5,
      high: low + 20,
      low,
      close: low + 10,
      quoteVolume: 50_000_000,
    };
  });

test('computeBrktLevels enforces 30d and 90d history thresholds with zero lookahead', () => {
  const young = dailyCandles(15, BAR_DAY);
  assert.deepEqual(computeBrktLevels(young, BAR_DAY), {
    low30: null,
    high30: null,
    low90: null,
    days: 15,
  });

  const mid = dailyCandles(45, BAR_DAY, (ago) => (ago === 10 ? 80 : ago === 40 ? 50 : 100));
  const midLevels = computeBrktLevels(mid, BAR_DAY);
  assert.equal(midLevels.days, 45);
  assert.equal(midLevels.low30, 80);
  assert.equal(midLevels.high30, 120);
  assert.equal(midLevels.low90, null);

  // Include today's candle (barDay) with an extreme low/high to prove zero lookahead.
  const mature = [
    ...dailyCandles(95, BAR_DAY, (ago) => (ago === 5 ? 90 : ago === 60 ? 70 : ago === 93 ? 40 : 110)),
    {
      openTime: BAR_DAY,
      closeTime: BAR_DAY + DAY - 1,
      open: 100,
      high: 999,
      low: 1,
      close: 50,
      quoteVolume: 50_000_000,
    },
  ];
  const matureLevels = computeBrktLevels(mature, BAR_DAY);
  assert.equal(matureLevels.days, 95);
  assert.equal(matureLevels.low30, 90);
  assert.equal(matureLevels.high30, 130);
  // Day 93 (40) lies outside the trailing 90 closed days, so low90 picks day 60 (70).
  assert.equal(matureLevels.low90, 70);

  const rounded = roundBrktLevels(
    { low30: 0.023456, high30: 0.045678, low90: 0.019876, days: 90 },
    priceRules('0.0001'),
  );
  assert.deepEqual(rounded, { low30: 0.0235, high30: 0.0457, low90: 0.0199, days: 90 });
});

test('evaluateBrktLevelContext prioritizes 90d sweep over 30d and flags lower-30d longs only', () => {
  const levels = { low30: 0.0231, high30: 0.0384, low90: 0.0221, days: 90 };

  // Short whose TP crosses both 30d and 90d low -> 90d precedence.
  const sweep90 = evaluateBrktLevelContext('SHORT', 0.0242, 0.0201, levels);
  assert.equal(sweep90.sweep, '90d');
  assert.equal(sweep90.lower30dLong, false);

  // Short whose TP crosses 30d low but stops above 90d low -> 30d sweep.
  const sweep30 = evaluateBrktLevelContext('SHORT', 0.0242, 0.0225, levels);
  assert.equal(sweep30.sweep, '30d');
  assert.equal(sweep30.lower30dLong, false);

  // Short already entered below 30d low and 90d low -> no fresh sweep.
  const alreadyBelow = evaluateBrktLevelContext('SHORT', 0.0215, 0.018, levels);
  assert.equal(alreadyBelow.sweep, null);

  // Long in lower half of 30d range -> lower30dLong true, sweep null.
  const lowLong = evaluateBrktLevelContext('LONG', 0.0268, 0.032, levels);
  assert.equal(lowLong.sweep, null);
  assert.ok(lowLong.pos30d !== null && lowLong.pos30d < 0.5);
  assert.equal(lowLong.lower30dLong, true);

  // Long in upper half of 30d range -> lower30dLong false.
  const upperLong = evaluateBrktLevelContext('LONG', 0.033, 0.039, levels);
  assert.equal(upperLong.sweep, null);
  assert.equal(upperLong.lower30dLong, false);

  // Young coin (< 30d) -> neutral context.
  const young = evaluateBrktLevelContext('LONG', 0.5, 0.6, {
    low30: null,
    high30: null,
    low90: null,
    days: 12,
  });
  assert.deepEqual(young, { sweep: null, pos30d: null, lower30dLong: false });
});

test('BrktWatcher fetches 100 daily candles, keeps 60d chart payload, and passively logs levels on trades and alerts', async (t) => {
  const day = Date.UTC(2026, 11, 20);
  const t0 = day + 3 * HOUR + 3_000;
  const t1 = day + 4 * HOUR + 3_000;
  let fetchedDailyLimit = 0;

  const d1Raw = dailyCandles(95, day, (ago) => (ago === 5 ? 95 : ago === 50 ? 92 : 100));
  const h1Base: Candle[] = Array.from({ length: 24 }, (_, i) => {
    const openTime = day - 21 * HOUR + i * HOUR;
    return {
      openTime,
      closeTime: openTime + HOUR - 1,
      open: 102,
      high: 104,
      low: 100,
      close: 101,
      quoteVolume: 2_000_000,
    };
  });
  const breakCandle: Candle = {
    openTime: day + 3 * HOUR,
    closeTime: day + 4 * HOUR - 1,
    open: 101,
    high: 101.2,
    low: 96,
    close: 97,
    quoteVolume: 4_000_000,
  };

  let now = t0;
  t.mock.method(globalThis, 'fetch', async (url: string) => {
    const parsed = new URL(url);
    const interval = parsed.searchParams.get('interval');
    if (interval === '1d') {
      fetchedDailyLimit = Number(parsed.searchParams.get('limit'));
      const rows = d1Raw.map((c) => [
        c.openTime,
        String(c.open),
        String(c.high),
        String(c.low),
        String(c.close),
        '0',
        c.closeTime,
        String(c.quoteVolume),
      ]);
      return new Response(JSON.stringify(rows), { status: 200 });
    }
    const list = now >= t1 ? [...h1Base, breakCandle] : h1Base;
    const rows = list.map((c) => [
      c.openTime,
      String(c.open),
      String(c.high),
      String(c.low),
      String(c.close),
      '0',
      c.closeTime,
      String(c.quoteVolume),
    ]);
    return new Response(JSON.stringify(rows), { status: 200 });
  });

  const savedScan: SavedScan = {
    scan: {
      day,
      time: day + 30_000,
      market: { alt14: 0, btc7: 0, btc30: 0 },
      symbols: ['ARCUSDT'],
      coins: [
        {
          symbol: 'ARCUSDT',
          swing: 0.2,
          range7: 0.3,
          volume: 150_000_000,
          volumeRatio: 1.2,
          change: -0.02,
          prevHigh: 112,
          prevLow: 100,
        },
      ],
    },
    rules: { ARCUSDT: priceRules('0.01') },
  };
  const inputs = { settings: { ...DEFAULT_BRKT_SETTINGS, minConfidence: 'LOW' as const }, watchlist: [] };
  const watcher = new BrktWatcher({ memory: null, trades: [] });

  const first = await watcher.check(savedScan, inputs, t0);
  assert.equal(fetchedDailyLimit, 100);
  // Chart document still slices daily candles to 60 floats (240 bytes).
  assert.equal(first.charts.get(1)!.coins.ARCUSDT.d1.close.byteLength, 60 * 4);
  assert.deepEqual(first.live.coins[0].levels, { low30: 95, high30: 120, low90: 92, days: 95 });

  now = t1;
  const second = await watcher.check(savedScan, inputs, t1);
  assert.equal(second.trades.length, 1);
  const trade = second.trades[0];
  assert.equal(trade.side, 'SHORT');
  assert.deepEqual(trade.levels, { low30: 95, high30: 120, low90: 92, days: 95 });
  assert.equal(trade.levelContext?.sweep, '90d');
  assert.equal(trade.levelContext?.lower30dLong, false);

  const entryAlert = second.alerts.find((a) => a.type === 'ENTRY');
  assert.ok(entryAlert);
  assert.equal(entryAlert.levelSweep, '90d');
  assert.equal(entryAlert.lower30dLong, false);
});
