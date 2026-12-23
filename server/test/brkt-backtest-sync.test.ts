import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  BACKTEST_SEED_VERSION,
  BACKTEST_STATIC_END_DAY,
  BrktBacktestSync,
  initialBrktBacktestMemory,
  type BacktestDataSource,
  type BrktBacktestMemory,
} from '../src/brkt/backtest-sync.ts';
import { brktFundingR, brktResultOf } from '../src/brkt/trades.ts';
import { ALTCOINS } from '../src/scan/market.ts';
import type { Candle } from '../src/strategy/candles.ts';

const HOUR = 3_600_000;
const DAY = 86_400_000;
const DAY_21 = Date.UTC(2026, 11, 21); // 2026-12-21
const DAY_22 = Date.UTC(2026, 11, 22); // 2026-12-22
const DAY_23 = Date.UTC(2026, 11, 23); // 2026-12-23

function makeCandle(
  openTime: number,
  open: number,
  high: number,
  low: number,
  close: number,
  step = HOUR,
  quoteVolume = 50_000_000,
): Candle {
  return { openTime, closeTime: openTime + step - 1, open, high, low, close, quoteVolume };
}

function makeFlatDaily(endDay: number, count: number, swing = 0.25, high = 1.05, low = 0.95): Candle[] {
  const out: Candle[] = [];
  for (let i = count - 1; i >= 0; i--) {
    const t = endDay - i * DAY;
    const h = t >= DAY_21 - DAY ? high : 1 + swing / 2;
    const l = t >= DAY_21 - DAY ? low : 1 - swing / 2;
    out.push(makeCandle(t, 1, h, l, 1, DAY, 60_000_000));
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
    const base = makeCandle(t, 1, 1.015, 0.985, 1, HOUR, 2_000_000);
    out.push({ ...base, ...(overrides[t] ?? {}) });
  }
  return out;
}

test('BrktBacktestSync steps completed UTC days with 5-point L/S, funding, Cap 5, and restart idempotency', async () => {
  const initial = initialBrktBacktestMemory();
  assert.equal(initial.version, BACKTEST_SEED_VERSION);
  assert.equal(BACKTEST_STATIC_END_DAY, Date.UTC(2026, 11, 20));
  assert.equal(initial.books['3_2'].MED.open.ATUSDT?.score, 4);
  assert.equal(initial.books['3_2'].MED.open.ATUSDT?.checksMask, 27);
  assert.deepEqual(Object.keys(initial.books['3_175'].MED.open), []);
  assert.deepEqual(Object.keys(initial.books['35_15'].MED.open), []);

  // Isolate synthetic coin with empty starting open slots.
  const seed: BrktBacktestMemory = initialBrktBacktestMemory();
  for (const preset of ['3_2', '3_175', '35_15'] as const) {
    for (const tier of ['LOW', 'MED', 'HIGH'] as const) {
      seed.books[preset][tier].open = {};
    }
  }

  const dailyBySym = new Map<string, Candle[]>();
  for (const sym of ['BTCUSDT', ...ALTCOINS]) {
    dailyBySym.set(sym, makeFlatDaily(DAY_23, 45, 0.04, 1.02, 0.98));
  }
  dailyBySym.set('TESTUSDT', makeFlatDaily(DAY_23, 45, 0.35, 1.05, 0.95));

  // Hour 2 on 2026-12-21 breaks decisively SHORT below 0.95 (close 0.91) with globAcc 1.85 -> 4/5 HIGH!
  // Hour 3 opens at 0.91; Hour 6 hits TP (low 0.60) on all 3 presets.
  const h1Start = DAY_21 - 48 * HOUR;
  const h1 = makeHourlyRange(h1Start, 48 + 72, {
    [DAY_21 + 2 * HOUR]: { open: 1.0, high: 1.0, low: 0.9, close: 0.91 },
    [DAY_21 + 3 * HOUR]: { open: 0.91, high: 0.92, low: 0.9, close: 0.91 },
    [DAY_21 + 4 * HOUR]: { open: 0.91, high: 0.92, low: 0.89, close: 0.9 },
    [DAY_21 + 5 * HOUR]: { open: 0.9, high: 0.91, low: 0.88, close: 0.89 },
    [DAY_21 + 6 * HOUR]: { open: 0.89, high: 0.9, low: 0.6, close: 0.65 },
  });

  let dailyFetches = 0;
  let fundingFetches = 0;
  const source: BacktestDataSource = {
    async fetchDaily(symbol) {
      dailyFetches++;
      return dailyBySym.get(symbol) ?? [];
    },
    async fetchHourly(symbol) {
      return symbol === 'TESTUSDT' ? h1 : [];
    },
    async fetchFunding() {
      fundingFetches++;
      return [{ fundingTime: DAY_21 + 4 * HOUR, fundingRate: 0.001 }];
    },
    async fetchLongShort() {
      return new Map([[DAY_21 + 2 * HOUR, 1.85]]);
    },
  };

  // Before 2026-12-21 completes, targetDay is 2026-12-20 -> zero-fetch no-op.
  const sync = new BrktBacktestSync(seed, source);
  assert.equal(await sync.sync(['TESTUSDT'], DAY_21 + 12 * HOUR), null);
  assert.equal(dailyFetches, 0);

  // At 2026-12-22 00:01:00 UTC, 2026-12-21 is complete -> steps 2026-12-21 across all 9 books.
  const res1 = await sync.sync(['TESTUSDT'], DAY_22 + 60_000);
  assert.ok(res1);
  assert.equal(res1.delta.throughDate, '2026-12-21');
  assert.equal(res1.memory.lastDay, DAY_21);
  assert.equal(fundingFetches, 1, 'shared funding window fetched once across all 9 books');

  const med32 = res1.delta.presets['3_2'].med;
  assert.equal(med32.days.length, 1);
  assert.equal(med32.days[0].day, '2026-12-21');
  assert.equal(med32.days[0].won, 1);
  assert.equal(med32.trades.length, 1);
  assert.equal(med32.trades[0].tier, 'HIGH');
  assert.equal(med32.trades[0].score, 4);
  assert.equal(med32.trades[0].checksMask, 1 | 2 | 4 | 16);
  assert.equal(med32.trades[0].won, true);
  assert.ok(med32.trades[0].fundingR > 0);

  const prevFetches = dailyFetches;
  const restarted = new BrktBacktestSync(res1.memory, source);
  assert.equal(await restarted.sync(['TESTUSDT'], DAY_22 + 2 * HOUR), null);
  assert.equal(dailyFetches, prevFetches);
});

test('BrktBacktestSync enforces Cap 5, force-settles delisted contracts, and matches day-by-day across midnight', async () => {
  const makeSeed = (): BrktBacktestMemory => {
    const s = initialBrktBacktestMemory();
    for (const preset of ['3_2', '3_175', '35_15'] as const) {
      for (const tier of ['LOW', 'MED', 'HIGH'] as const) {
        s.books[preset][tier].open = {};
        s.books[preset][tier].equity = 100;
        s.books[preset][tier].peak = 100;
        s.books[preset][tier].maxDd = 0.5;
      }
    }
    return s;
  };

  // Seed 4 open trades + 1 delisted open trade (total 5 open = Cap 5 full!).
  // DELISTUSDT is absent from active symbols and has its final nonzero-volume bar at DAY_21 + 1h, freeing slot #5!
  // MIDUSDT breaks on DAY_21 + 0h (pending fill at DAY_21 + 1h skipped because Cap 5 is full!), then breaks again on DAY_21 + 23h
  // and fills across midnight at DAY_22 + 0h because DELISTUSDT freed a slot at DAY_21 + 1h!
  const dailyBySym = new Map<string, Candle[]>();
  for (const sym of ['BTCUSDT', ...ALTCOINS]) {
    dailyBySym.set(sym, makeFlatDaily(DAY_23 + DAY, 45, 0.04, 1.02, 0.98));
  }
  dailyBySym.set('MIDUSDT', makeFlatDaily(DAY_23 + DAY, 45, 0.35, 1.05, 0.95));

  const h1Start = DAY_21 - 48 * HOUR;
  const flatHold = makeHourlyRange(h1Start, 48 + 72);
  const delistH1 = makeHourlyRange(h1Start, 48 + 72, {
    [DAY_21 + HOUR]: { open: 1.0, high: 1.01, low: 0.99, close: 0.98, quoteVolume: 1_000_000 },
    ...Object.fromEntries(
      Array.from({ length: 70 }, (_, k) => [
        DAY_21 + (2 + k) * HOUR,
        { open: 0.98, high: 0.98, low: 0.98, close: 0.98, quoteVolume: 0 },
      ]),
    ),
  });
  const midH1 = makeHourlyRange(h1Start, 48 + 72, {
    [DAY_21]: { open: 1.0, high: 1.0, low: 0.9, close: 0.91 },
    [DAY_21 + 23 * HOUR]: { open: 1.0, high: 1.0, low: 0.9, close: 0.91 },
    [DAY_22]: { open: 0.91, high: 0.92, low: 0.9, close: 0.91 },
    [DAY_22 + 2 * HOUR]: { open: 0.91, high: 1.25, low: 0.91, close: 1.2 },
  });

  const withCap5 = (): BrktBacktestMemory => {
    const s = makeSeed();
    for (const sym of ['H1USDT', 'H2USDT', 'H3USDT', 'H4USDT', 'DELISTUSDT']) {
      s.books['3_2'].MED.open[sym] = {
        symbol: sym,
        side: 'SHORT',
        openedAt: DAY_21 - 10 * HOUR,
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
    async fetchLongShort() {
      return new Map([
        [DAY_21, 1.7],
        [DAY_21 + 23 * HOUR, 1.7],
      ]);
    },
  };

  const activeSymbols = ['H1USDT', 'H2USDT', 'H3USDT', 'H4USDT', 'MIDUSDT']; // DELISTUSDT delisted!
  const stepByStep = new BrktBacktestSync(withCap5(), source);
  const d1 = await stepByStep.sync(activeSymbols, DAY_22 + 60_000);
  assert.ok(d1);
  // On DAY_21 + 1h, MIDUSDT's 00:00 signal was skipped by Cap 5 (5 open), then DELISTUSDT force-settled at its final nonzero bar!
  assert.equal(d1.memory.books['3_2'].MED.open.DELISTUSDT, undefined, 'delisted contract force-settled');
  assert.equal(
    d1.memory.books['3_2'].MED.open.MIDUSDT,
    undefined,
    'Cap 5 blocked 6th slot before delist exit',
  );
  assert.equal(d1.memory.books['3_2'].MED.pending.length, 1, '23:00 signal carried across midnight');

  const d2 = await new BrktBacktestSync(d1.memory, source).sync(activeSymbols, DAY_23 + 60_000);
  assert.ok(d2);

  // Single multi-day catch-up pass must match day-by-day stepping bit-for-bit.
  const catchUp = await new BrktBacktestSync(withCap5(), source).sync(activeSymbols, DAY_23 + 60_000);
  assert.ok(catchUp);
  assert.deepEqual(catchUp.memory, d2.memory);
  assert.equal(catchUp.delta.throughDate, '2026-12-22');
  const day22 = catchUp.delta.presets['3_2'].med.days.find((d) => d.day === '2026-12-22');
  assert.ok(day22);
  assert.equal(day22.lost, 1);
  const expectedLoss = brktResultOf(false, 0.12, 0.24) + brktFundingR('SHORT', [], 0.12);
  assert.ok(Math.abs(day22.r - Math.round(expectedLoss * 100) / 100) < 0.05);
  assert.ok(catchUp.delta.presets['3_2'].med.maxDd > 1.0);

  // Legacy memory without version 4 re-seeds cleanly to 2026-12-20.
  const legacy: BrktBacktestMemory = { ...d2.memory, version: 3 };
  const reseeded = new BrktBacktestSync(legacy, source);
  assert.equal(reseeded.lastDay, BACKTEST_STATIC_END_DAY);
});
