import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  BACKTEST_SEED_VERSION,
  BACKTEST_STATIC_END_DAY,
  BrktBacktestSync,
  initialBrktBacktestMemories,
  initialBrktBacktestMemory,
  type BacktestDataSource,
  type BrktBacktestAllMemories,
  type BrktBacktestMemory,
} from '../src/brkt/backtest-sync.ts';
import { BRKT_CAP_MODES } from '../src/brkt/settings.ts';
import { BRKT_PRESET_KEYS } from '../src/brkt/summary.ts';
import { brktFundingR, brktResultOf } from '../src/brkt/trades.ts';
import { ALTCOINS } from '../src/scan/market.ts';
import type { Candle } from '../src/strategy/candles.ts';

const HOUR = 3_600_000;
const DAY = 86_400_000;
const DAY_25 = Date.UTC(2026, 11, 25); // 2026-12-25 (first day after 2026-12-24 static cutoff)
const DAY_26 = Date.UTC(2026, 11, 26); // 2026-12-26
const DAY_27 = Date.UTC(2026, 11, 27); // 2026-12-27

function makeCandle(
  openTime: number,
  open: number,
  high: number,
  low: number,
  close: number,
  step = HOUR,
  quoteVolume = 50_000_000,
  takerBuyShare = 0.5,
): Candle {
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

function makeFlatDaily(
  endDay: number,
  count: number,
  swing = 0.25,
  high = 1.05,
  low = 0.95,
  volume = 60_000_000,
): Candle[] {
  const out: Candle[] = [];
  for (let i = count - 1; i >= 0; i--) {
    const t = endDay - i * DAY;
    const h = t >= DAY_25 - DAY ? high : 1 + swing / 2;
    const l = t >= DAY_25 - DAY ? low : 1 - swing / 2;
    out.push(makeCandle(t, 1, h, l, 1, DAY, volume));
  }
  return out;
}

function makeHourlyRange(
  start: number,
  hours: number,
  overrides: Record<number, Partial<Candle>> = {},
): Candle[] {
  const out: Candle[] = [];
  for (let i = 0; i < hours; i++) {
    const t = start + i * HOUR;
    const base = makeCandle(t, 1, 1.015, 0.985, 1, HOUR, 2_000_000, 0.5);
    out.push({ ...base, ...(overrides[t] ?? {}) });
  }
  return out;
}

function makeOiMap(times: number[], value = 1000): Map<number, number> {
  const out = new Map<number, number>();
  for (const t of times) {
    out.set(t, value);
    out.set(t - 12 * HOUR, value);
  }
  return out;
}

test('BrktBacktestSync steps completed UTC days under Brkt3 (R24, V50, Rule C, CTOI12M5, Taker52) with idempotency', async () => {
  const initial = initialBrktBacktestMemory();
  assert.equal(initial.version, BACKTEST_SEED_VERSION);
  assert.equal(BACKTEST_SEED_VERSION, 8);
  assert.equal(BACKTEST_STATIC_END_DAY, Date.UTC(2026, 11, 24));
  for (const mode of BRKT_CAP_MODES) {
    const capSeed = initialBrktBacktestMemory(mode);
    assert.equal(capSeed.lastDay, BACKTEST_STATIC_END_DAY);
    for (const preset of ['3_2', '3_175', '35_15', '3_225'] as const) {
      assert.deepEqual(Object.keys(capSeed.books[preset].LOW.open), ['NOTUSDT']);
      assert.deepEqual(Object.keys(capSeed.books[preset].MED.open), []);
      assert.deepEqual(Object.keys(capSeed.books[preset].HIGH.open), []);
    }
    for (const preset of ['3_25', '3_3'] as const) {
      assert.deepEqual(Object.keys(capSeed.books[preset].LOW.open).sort(), ['ATUSDT', 'NOTUSDT']);
      assert.deepEqual(Object.keys(capSeed.books[preset].MED.open), ['ATUSDT']);
      assert.deepEqual(Object.keys(capSeed.books[preset].HIGH.open), ['ATUSDT']);
      assert.equal(capSeed.books[preset].MED.open.ATUSDT?.score, 4);
      assert.equal(capSeed.books[preset].MED.open.ATUSDT?.checksMask, 27);
      assert.equal(capSeed.books[preset].MED.open.ATUSDT?.oiChange12h, 0.0564);
      assert.equal(capSeed.books[preset].MED.open.ATUSDT?.takerBuyRatio, 0.4519);
    }
    assert.equal(capSeed.books['3_2'].LOW.open.NOTUSDT?.score, 2);
  }
  assert.equal(initial.books['3_2'].LOW.open.NOTUSDT?.checksMask, 9);
  assert.equal(initial.books['3_2'].LOW.open.NOTUSDT?.oiChange12h, 0.0338);
  assert.equal(initial.books['3_2'].LOW.open.NOTUSDT?.takerBuyRatio, 0.453);

  // Isolate synthetic coin with empty starting open slots.
  const seed: BrktBacktestMemory = initialBrktBacktestMemory();
  for (const preset of BRKT_PRESET_KEYS) {
    for (const tier of ['LOW', 'MED', 'HIGH'] as const) {
      seed.books[preset][tier].open = {};
    }
  }

  const dailyBySym = new Map<string, Candle[]>();
  for (const sym of ['BTCUSDT', ...ALTCOINS]) {
    dailyBySym.set(sym, makeFlatDaily(DAY_27, 45, 0.04, 1.02, 0.98));
  }
  dailyBySym.set('TESTUSDT', makeFlatDaily(DAY_27, 45, 0.35, 1.05, 0.95, 60_000_000));
  // Sub-$50M pick must be skipped by V50_SKIP even with strong breakout and metrics.
  dailyBySym.set('THINUSDT', makeFlatDaily(DAY_27, 45, 0.4, 1.05, 0.95, 35_000_000));

  // Hour 2 on 2026-12-25 breaks decisively SHORT below R24 low (0.985 -> close 0.91) with taker sell 60% (tb=40%),
  // OI flat (0% >= -5%), and globAcc 1.85 -> 4/5 HIGH! Hour 6 hits TP (low 0.50) on all 6 presets.
  const h1Start = DAY_25 - 48 * HOUR;
  const h1 = makeHourlyRange(h1Start, 48 + 72, {
    [DAY_25 + 2 * HOUR]: { open: 1.0, high: 1.0, low: 0.9, close: 0.91, takerBuyQuoteVolume: 800_000 },
    [DAY_25 + 3 * HOUR]: { open: 0.91, high: 0.92, low: 0.9, close: 0.91 },
    [DAY_25 + 4 * HOUR]: { open: 0.91, high: 0.92, low: 0.89, close: 0.9 },
    [DAY_25 + 5 * HOUR]: { open: 0.9, high: 0.91, low: 0.88, close: 0.89 },
    [DAY_25 + 6 * HOUR]: { open: 0.89, high: 0.9, low: 0.5, close: 0.55 },
  });

  let dailyFetches = 0;
  let fundingFetches = 0;
  const source: BacktestDataSource = {
    async fetchDaily(symbol) {
      dailyFetches++;
      return dailyBySym.get(symbol) ?? [];
    },
    async fetchHourly(symbol) {
      return symbol === 'TESTUSDT' || symbol === 'THINUSDT' ? h1 : [];
    },
    async fetchFunding() {
      fundingFetches++;
      return [{ fundingTime: DAY_25 + 4 * HOUR, fundingRate: 0.001 }];
    },
    async fetchMetrics() {
      return {
        ls: new Map([[DAY_25 + 2 * HOUR, 1.85]]),
        oi: makeOiMap([DAY_25 + 2 * HOUR], 1000),
      };
    },
  };

  // Before 2026-12-25 completes, targetDay is 2026-12-24 -> zero-fetch no-op.
  const sync = new BrktBacktestSync(seed, source);
  const beforeSnap = sync.snapshot();
  assert.equal(await sync.sync(['TESTUSDT', 'THINUSDT'], DAY_25 + 12 * HOUR), null);
  assert.equal(dailyFetches, 0);

  // At 2026-12-26 00:01:00 UTC, 2026-12-25 is complete -> steps 2026-12-25 across all 72 books.
  const res1 = await sync.sync(['TESTUSDT', 'THINUSDT'], DAY_26 + 60_000);
  assert.ok(res1);
  assert.equal(res1.delta.throughDate, '2026-12-25');
  assert.equal(res1.memory.lastDay, DAY_25);
  assert.equal(fundingFetches, 1, 'shared funding window fetched once across all 72 books');
  assert.deepEqual(Object.keys(res1.delta.presets), [...BRKT_PRESET_KEYS]);
  for (const preset of BRKT_PRESET_KEYS) {
    assert.equal(res1.delta.presets[preset].med.trades.length, 1, `${preset} stepped TESTUSDT`);
    assert.equal(res1.delta.presets[preset].med.trades[0].won, true);
  }
  assert.ok(
    res1.delta.presets['3_3'].med.trades[0].priceR > res1.delta.presets['3_25'].med.trades[0].priceR &&
      res1.delta.presets['3_25'].med.trades[0].priceR > res1.delta.presets['3_225'].med.trades[0].priceR &&
      res1.delta.presets['3_225'].med.trades[0].priceR > res1.delta.presets['3_2'].med.trades[0].priceR,
    'higher R:R presets record proportionally larger winning priceR',
  );

  // snapshot() and restore() revert in-memory checkpoints cleanly after a failed save.
  sync.restore(beforeSnap);
  assert.equal(sync.lastDay, BACKTEST_STATIC_END_DAY);

  const med32 = res1.delta.presets['3_2'].med;
  assert.equal(med32.days.length, 1);
  assert.equal(med32.days[0].day, '2026-12-25');
  assert.equal(med32.days[0].won, 1);
  assert.equal(med32.trades.length, 1, 'THINUSDT (<$50M) skipped by V50_SKIP');
  assert.equal(med32.trades[0].symbol, 'TESTUSDT');
  assert.equal(med32.trades[0].tier, 'HIGH');
  assert.equal(med32.trades[0].score, 4);
  assert.equal(med32.trades[0].checksMask, 1 | 2 | 4 | 16);
  assert.equal(med32.trades[0].won, true);
  assert.equal(med32.trades[0].oiChange12h, 0);
  assert.equal(med32.trades[0].takerBuyRatio, 0.4);
  assert.ok(med32.trades[0].fundingR > 0);

  const prevFetches = dailyFetches;
  const restarted = new BrktBacktestSync(res1.memories, source);
  assert.equal(await restarted.sync(['TESTUSDT', 'THINUSDT'], DAY_26 + 2 * HOUR), null);
  assert.equal(dailyFetches, prevFetches);
});

test('BrktBacktestSync enforces Cap 5, anchors delist settlement to lastNonZeroTime, handles missing/empty/error delists, and matches day-by-day across midnight', async () => {
  const makeSeed = (): BrktBacktestMemory => {
    const s = initialBrktBacktestMemory();
    for (const preset of BRKT_PRESET_KEYS) {
      for (const tier of ['LOW', 'MED', 'HIGH'] as const) {
        s.books[preset][tier].open = {};
        s.books[preset][tier].equity = 100;
        s.books[preset][tier].peak = 100;
        s.books[preset][tier].maxDd = 0.5;
      }
    }
    return s;
  };

  const dailyBySym = new Map<string, Candle[]>();
  for (const sym of ['BTCUSDT', ...ALTCOINS]) {
    dailyBySym.set(sym, makeFlatDaily(DAY_27 + DAY, 45, 0.04, 1.02, 0.98));
  }
  dailyBySym.set('MIDUSDT', makeFlatDaily(DAY_27 + DAY, 45, 0.35, 1.05, 0.95));

  const h1Start = DAY_25 - 48 * HOUR;
  const flatHold = makeHourlyRange(h1Start, 48 + 72);
  // DELISTUSDT has trailing zero-volume SETTLING bars after DAY_25 + 1h -> must settle at DAY_25 + 1h (lastNonZeroTime).
  const delistH1 = makeHourlyRange(h1Start, 48 + 72, {
    [DAY_25 + HOUR]: { open: 1.0, high: 1.01, low: 0.99, close: 0.98, quoteVolume: 1_000_000 },
    ...Object.fromEntries(
      Array.from({ length: 70 }, (_, k) => [
        DAY_25 + (2 + k) * HOUR,
        { open: 0.98, high: 0.98, low: 0.98, close: 0.98, quoteVolume: 0 },
      ]),
    ),
  });
  // MIDUSDT breaks SHORT on DAY_25 + 0h (blocked by Cap 5 full at 01:00) and again on DAY_25 + 23h (fills across midnight).
  const midH1 = makeHourlyRange(h1Start, 48 + 72, {
    [DAY_25]: { open: 1.0, high: 1.0, low: 0.9, close: 0.91, takerBuyQuoteVolume: 700_000 },
    [DAY_25 + 23 * HOUR]: { open: 1.0, high: 1.0, low: 0.85, close: 0.86, takerBuyQuoteVolume: 700_000 },
    [DAY_26]: { open: 0.86, high: 0.87, low: 0.85, close: 0.86 },
    [DAY_26 + 2 * HOUR]: { open: 0.86, high: 1.25, low: 0.86, close: 1.2 },
  });

  const withCap5 = (): BrktBacktestMemory => {
    const s = makeSeed();
    for (const sym of ['H1USDT', 'H2USDT', 'H3USDT', 'H4USDT', 'DELISTUSDT']) {
      s.books['3_2'].MED.open[sym] = {
        symbol: sym,
        side: 'SHORT',
        openedAt: DAY_25 - 10 * HOUR,
        entry: 1.0,
        stopLoss: 1.5,
        takeProfit: 0.5,
        slPct: 0.1,
        tpPct: 0.2,
        tier: 'HIGH',
        score: 4,
        checksMask: 27,
      };
    }
    return s;
  };

  const source: BacktestDataSource = {
    async fetchDaily(symbol) {
      return dailyBySym.get(symbol) ?? [];
    },
    async fetchHourly(symbol) {
      if (symbol === 'MIDUSDT') return midH1;
      if (symbol === 'DELISTUSDT') return delistH1;
      return flatHold;
    },
    async fetchFunding() {
      return [];
    },
    async fetchMetrics() {
      return {
        ls: new Map([
          [DAY_25, 1.7],
          [DAY_25 + 23 * HOUR, 1.7],
        ]),
        oi: makeOiMap([DAY_25, DAY_25 + 23 * HOUR], 1000),
      };
    },
  };

  const activeSymbols = ['H1USDT', 'H2USDT', 'H3USDT', 'H4USDT', 'MIDUSDT'];
  const stepByStep = new BrktBacktestSync(withCap5(), source);
  const d1 = await stepByStep.sync(activeSymbols, DAY_26 + 60_000);
  assert.ok(d1);
  assert.equal(d1.memory.books['3_2'].MED.open.DELISTUSDT, undefined, 'delisted contract force-settled');
  assert.equal(d1.memory.books['3_2'].MED.open.MIDUSDT, undefined, 'Cap 5 blocked 6th slot before delist');
  assert.equal(d1.memory.books['3_2'].MED.pending.length, 1, '23:00 signal carried across midnight');

  const d2 = await new BrktBacktestSync(d1.memory, source).sync(activeSymbols, DAY_27 + 60_000);
  assert.ok(d2);

  // Single multi-day catch-up pass matches day-by-day stepping bit-for-bit.
  const catchUp = await new BrktBacktestSync(withCap5(), source).sync(activeSymbols, DAY_27 + 60_000);
  assert.ok(catchUp);
  assert.deepEqual(catchUp.memory, d2.memory);
  assert.equal(catchUp.delta.throughDate, '2026-12-26');
  const day26 = catchUp.delta.presets['3_2'].med.days.find((d) => d.day === '2026-12-26');
  assert.ok(day26);
  assert.equal(day26.lost, 1);
  const expectedLoss = brktResultOf(false, 0.12, 0.24) + brktFundingR('SHORT', [], 0.12);
  assert.ok(Math.abs(day26.r - Math.round(expectedLoss * 100) / 100) < 0.05);

  // Bug #5 regression:
  // 1) Delisted coin whose candles stopped BEFORE plan.day (ix === undefined) settles at lastNonZeroTime bar.
  // 2) Delisted coin with confirmed HTTP-200 empty [] response force-settles conservatively at SL after 24h.
  // 3) Delisted coin whose fetchHourly throws a transient network error stays OPEN (never false-stopped at -1R).
  const bug5Seed = makeSeed();
  const baseOpen = {
    side: 'SHORT' as const,
    openedAt: DAY_25 - 30 * HOUR,
    entry: 1.0,
    stopLoss: 1.5,
    takeProfit: 0.5,
    slPct: 0.1,
    tpPct: 0.2,
    tier: 'HIGH' as const,
    score: 4,
    checksMask: 27,
  };
  bug5Seed.books['3_2'].MED.open.STOPPEDUSDT = { ...baseOpen, symbol: 'STOPPEDUSDT' };
  bug5Seed.books['3_2'].MED.open.PURGEDUSDT = { ...baseOpen, symbol: 'PURGEDUSDT' };
  bug5Seed.books['3_2'].MED.open.NETERRUSDT = { ...baseOpen, symbol: 'NETERRUSDT' };

  const stoppedLastNz = DAY_25 - 4 * HOUR;
  const stoppedBars = makeHourlyRange(h1Start, 48, {
    [stoppedLastNz]: { open: 1.0, high: 1.01, low: 0.94, close: 0.95, quoteVolume: 500_000 },
    [stoppedLastNz + HOUR]: { open: 0.95, high: 0.95, low: 0.95, close: 0.95, quoteVolume: 0 },
    [stoppedLastNz + 2 * HOUR]: { open: 0.95, high: 0.95, low: 0.95, close: 0.95, quoteVolume: 0 },
    [stoppedLastNz + 3 * HOUR]: { open: 0.95, high: 0.95, low: 0.95, close: 0.95, quoteVolume: 0 },
  });
  const fundingEndSeen: Record<string, number> = {};
  const bug5Source: BacktestDataSource = {
    async fetchDaily(symbol) {
      return dailyBySym.get(symbol) ?? [];
    },
    async fetchHourly(symbol) {
      if (symbol === 'STOPPEDUSDT') return stoppedBars;
      if (symbol === 'PURGEDUSDT') return [];
      if (symbol === 'NETERRUSDT') throw new Error('Binance answered 503');
      return flatHold;
    },
    async fetchFunding(symbol, _start, end) {
      fundingEndSeen[symbol] = end;
      return [];
    },
    async fetchMetrics() {
      return { ls: new Map(), oi: new Map() };
    },
  };
  const bug5Res = await new BrktBacktestSync(bug5Seed, bug5Source).sync(['BTCUSDT'], DAY_26 + 60_000);
  assert.ok(bug5Res);
  const medBug5 = bug5Res.memory.books['3_2'].MED;
  assert.equal(
    medBug5.open.STOPPEDUSDT,
    undefined,
    'stopped delisted bars settle instead of hanging forever',
  );
  assert.equal(
    medBug5.open.PURGEDUSDT,
    undefined,
    'HTTP-200 empty delisted response settles at SL after 24h',
  );
  assert.ok(medBug5.open.NETERRUSDT, 'transient network error NEVER false-stops an open trade');
  const stoppedTr = medBug5.trades!.find((tr) => tr.symbol === 'STOPPEDUSDT')!;
  assert.equal(stoppedTr.closedAt, stoppedLastNz + HOUR, 'settled strictly at lastNonZeroTime bar');
  assert.equal(fundingEndSeen.STOPPEDUSDT, stoppedLastNz + 60_000, 'funding cut off at lastNonZeroTime');
  assert.ok(stoppedTr.priceR > 0.4, 'settled at 0.95 close (+0.48R) instead of -1R');
  const purgedTr = medBug5.trades!.find((tr) => tr.symbol === 'PURGEDUSDT')!;
  assert.equal(purgedTr.won, false);

  // Legacy memory with version 7 re-seeds cleanly to 2026-12-24 (version 8).
  const legacy: BrktBacktestMemory = {
    ...initialBrktBacktestMemory(),
    version: 7,
    lastDay: Date.UTC(2026, 11, 20),
  };
  const reseeded = new BrktBacktestSync(legacy, source);
  assert.equal(reseeded.lastDay, Date.UTC(2026, 11, 24));
});

test('BrktBacktestSync steps all 4 cap modes (cap5, cap0, cap3, cap3s) with consistent cutoff and 3L+3S side cap', async () => {
  const seeds: BrktBacktestAllMemories = initialBrktBacktestMemories();
  const baseOpen = {
    openedAt: DAY_25 - 10 * HOUR,
    entry: 1.0,
    stopLoss: 1.5,
    takeProfit: 0.5,
    slPct: 0.1,
    tpPct: 0.2,
    tier: 'HIGH' as const,
    score: 4,
    checksMask: 27,
  };
  // Pre-seed 3 open SHORT trades across all 4 cap modes so a 4th SHORT and a 1st LONG diverge by cap mode.
  for (const mode of BRKT_CAP_MODES) {
    for (const preset of BRKT_PRESET_KEYS) {
      for (const tier of ['LOW', 'MED', 'HIGH'] as const) {
        seeds[mode].books[preset][tier].open = {};
      }
    }
    seeds[mode].books['3_2'].MED.open = {
      S1USDT: { ...baseOpen, symbol: 'S1USDT', side: 'SHORT' },
      S2USDT: { ...baseOpen, symbol: 'S2USDT', side: 'SHORT' },
      S3USDT: { ...baseOpen, symbol: 'S3USDT', side: 'SHORT' },
    };
  }

  const dailyBySym = new Map<string, Candle[]>();
  for (const sym of ['BTCUSDT', ...ALTCOINS]) {
    dailyBySym.set(sym, makeFlatDaily(DAY_26, 45, 0.04, 1.02, 0.98));
  }
  dailyBySym.set('S4USDT', makeFlatDaily(DAY_26, 45, 0.42, 1.05, 0.95, 120_000_000));
  dailyBySym.set('L1USDT', makeFlatDaily(DAY_26, 45, 0.38, 1.05, 0.95, 120_000_000));

  const h1Start = DAY_25 - 48 * HOUR;
  const flatHold = makeHourlyRange(h1Start, 48 + 48);
  // Hour 2: S4 breaks SHORT (4/5 HIGH), L1 breaks LONG (4/5 HIGH -> decisive + uncapped + 100M + retailTrapped).
  // Both fill at Hour 3 open and stay open past end of DAY_25.
  const s4Overrides: Record<number, Partial<Candle>> = {
    [DAY_25 + 2 * HOUR]: { open: 1.0, high: 1.0, low: 0.9, close: 0.91, takerBuyQuoteVolume: 700_000 },
  };
  const l1Overrides: Record<number, Partial<Candle>> = {
    [DAY_25 + 2 * HOUR]: { open: 1.0, high: 1.1, low: 1.0, close: 1.09, takerBuyQuoteVolume: 1_300_000 },
  };
  for (let h = 3; h < 24; h++) {
    s4Overrides[DAY_25 + h * HOUR] = { open: 0.91, high: 0.92, low: 0.9, close: 0.91 };
    l1Overrides[DAY_25 + h * HOUR] = { open: 1.09, high: 1.1, low: 1.08, close: 1.09 };
  }
  const s4Bars = makeHourlyRange(h1Start, 48 + 48, s4Overrides);
  const l1Bars = makeHourlyRange(h1Start, 48 + 48, l1Overrides);

  const source: BacktestDataSource = {
    async fetchDaily(symbol) {
      return dailyBySym.get(symbol) ?? [];
    },
    async fetchHourly(symbol) {
      if (symbol === 'S4USDT') return s4Bars;
      if (symbol === 'L1USDT') return l1Bars;
      return flatHold;
    },
    async fetchFunding() {
      return [];
    },
    async fetchMetrics(symbol) {
      return {
        ls: new Map([[DAY_25 + 2 * HOUR, symbol === 'L1USDT' ? 0.75 : 1.85]]),
        oi: makeOiMap([DAY_25 + 2 * HOUR], 1000),
      };
    },
  };

  const res = await new BrktBacktestSync(seeds, source).sync(
    ['S1USDT', 'S2USDT', 'S3USDT', 'S4USDT', 'L1USDT'],
    DAY_26 + 60_000,
  );
  assert.ok(res);
  for (const mode of BRKT_CAP_MODES) {
    assert.equal(res.deltas[mode].throughDate, '2026-12-25');
  }
  // cap3 (max 3 total): blocks BOTH S4USDT and L1USDT.
  assert.equal(res.memories.cap3.books['3_2'].MED.open.S4USDT, undefined);
  assert.equal(res.memories.cap3.books['3_2'].MED.open.L1USDT, undefined);
  // cap3s (3L+3S): blocks 4th SHORT (S4USDT), allows 1st LONG (L1USDT).
  assert.equal(res.memories.cap3s.books['3_2'].MED.open.S4USDT, undefined);
  assert.ok(res.memories.cap3s.books['3_2'].MED.open.L1USDT);
  // cap5 (max 5 total) and cap0 (Off): allow BOTH S4USDT and L1USDT.
  assert.ok(res.memories.cap5.books['3_2'].MED.open.S4USDT);
  assert.ok(res.memories.cap5.books['3_2'].MED.open.L1USDT);
  assert.ok(res.memories.cap0.books['3_2'].MED.open.S4USDT);
  assert.ok(res.memories.cap0.books['3_2'].MED.open.L1USDT);
});

test('BrktBacktestSync multi-day catch-up includes mid-outage delisted COIN perpetuals via fetchAllSymbols and force-settles them', async () => {
  const seeds = initialBrktBacktestMemories();
  for (const mode of BRKT_CAP_MODES) {
    for (const preset of BRKT_PRESET_KEYS) {
      for (const tier of ['LOW', 'MED', 'HIGH'] as const) {
        seeds[mode].books[preset][tier].open = {};
      }
    }
  }
  const dailyBySym = new Map<string, Candle[]>();
  for (const sym of ['BTCUSDT', ...ALTCOINS]) {
    dailyBySym.set(sym, makeFlatDaily(DAY_27, 45, 0.04, 1.02, 0.98));
  }
  // GONEUSDT was actively trading on DAY_25, then delisted at DAY_26 + 4h (so absent from TRADING symbols on DAY_27).
  dailyBySym.set('GONEUSDT', makeFlatDaily(DAY_26, 45, 0.45, 1.05, 0.95, 120_000_000));
  dailyBySym.set('ANCIENTUSDT', makeFlatDaily(DAY_26, 45, 0.6, 1.05, 0.95, 120_000_000));
  dailyBySym.set('DEFIUSDT', makeFlatDaily(DAY_26, 45, 0.7, 1.05, 0.95, 120_000_000));

  const h1Start = DAY_25 - 48 * HOUR;
  const lastNz = DAY_26 + 2 * HOUR;
  const goneOverrides: Record<number, Partial<Candle>> = {
    [DAY_25 + 2 * HOUR]: { open: 1.0, high: 1.0, low: 0.9, close: 0.91, takerBuyQuoteVolume: 700_000 },
  };
  for (let h = 3; h < 24; h++) {
    goneOverrides[DAY_25 + h * HOUR] = { open: 0.91, high: 0.92, low: 0.9, close: 0.91 };
  }
  goneOverrides[DAY_26] = { open: 0.91, high: 0.92, low: 0.9, close: 0.91 };
  goneOverrides[DAY_26 + HOUR] = { open: 0.91, high: 0.92, low: 0.9, close: 0.91 };
  goneOverrides[lastNz] = { open: 0.91, high: 0.91, low: 0.87, close: 0.88, quoteVolume: 500_000 };
  for (let h = 3; h < 24; h++) {
    goneOverrides[DAY_26 + h * HOUR] = { open: 0.88, high: 0.88, low: 0.88, close: 0.88, quoteVolume: 0 };
  }
  const goneH1 = makeHourlyRange(h1Start, 48 + 48, goneOverrides);

  const fetchedDaily: string[] = [];
  const source: BacktestDataSource = {
    async fetchAllSymbols() {
      return [
        {
          symbol: 'GONEUSDT',
          contractType: 'PERPETUAL',
          quoteAsset: 'USDT',
          status: 'SETTLING',
          underlyingType: 'COIN',
          deliveryDate: DAY_26 + 4 * HOUR,
          filters: [],
        },
        {
          symbol: 'ANCIENTUSDT',
          contractType: 'PERPETUAL',
          quoteAsset: 'USDT',
          status: 'SETTLING',
          underlyingType: 'COIN',
          deliveryDate: Date.UTC(2024, 5, 1),
          filters: [],
        },
        {
          symbol: 'PENDINGUSDT',
          contractType: 'PERPETUAL',
          quoteAsset: 'USDT',
          status: 'PENDING_TRADING',
          underlyingType: 'COIN',
          deliveryDate: 4_133_404_800_000,
          filters: [],
        },
        {
          symbol: 'DEFIUSDT',
          contractType: 'PERPETUAL',
          quoteAsset: 'USDT',
          status: 'SETTLING',
          underlyingType: 'INDEX',
          deliveryDate: DAY_26 + 4 * HOUR,
          filters: [],
        },
      ];
    },
    async fetchDaily(symbol) {
      fetchedDaily.push(symbol);
      return dailyBySym.get(symbol) ?? [];
    },
    async fetchHourly(symbol) {
      return symbol === 'GONEUSDT' ? goneH1 : [];
    },
    async fetchFunding() {
      return [];
    },
    async fetchMetrics() {
      return {
        ls: new Map([[DAY_25 + 2 * HOUR, 1.85]]),
        oi: makeOiMap([DAY_25 + 2 * HOUR], 1000),
      };
    },
  };

  // Multi-day catch-up across DAY_25..DAY_26 when GONEUSDT is no longer in active TRADING symbols.
  const res = await new BrktBacktestSync(seeds, source).sync(['BTCUSDT'], DAY_27 + 60_000);
  assert.ok(res);
  assert.ok(fetchedDaily.includes('GONEUSDT'), 'recently delisted SETTLING coin included in daily universe');
  assert.equal(fetchedDaily.includes('ANCIENTUSDT'), false, 'ancient historical SETTLING coin skipped');
  assert.equal(fetchedDaily.includes('PENDINGUSDT'), false, 'PENDING_TRADING year-2100 sentinel skipped');
  assert.equal(fetchedDaily.includes('DEFIUSDT'), false, 'INDEX contract skipped');
  const med = res.memories.cap3s.books['3_2'].MED;
  assert.equal(med.open.GONEUSDT, undefined, 'delisted coin force-settled by end of DAY_26');
  const tr = med.trades!.find((t) => t.symbol === 'GONEUSDT');
  assert.ok(tr, 'mid-outage delisted coin picked on DAY_25 and settled on DAY_26');
  assert.equal(tr.openedAt, DAY_25 + 3 * HOUR);
  assert.equal(tr.closedAt, lastNz + HOUR);
});
