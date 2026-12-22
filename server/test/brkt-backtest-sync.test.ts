import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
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
const DAY_18 = Date.UTC(2026, 11, 18); // 2026-12-18
const DAY_19 = Date.UTC(2026, 11, 19); // 2026-12-19
const DAY_20 = Date.UTC(2026, 11, 20); // 2026-12-20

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
    const h = t >= DAY_18 - DAY ? high : 1 + swing / 2;
    const l = t >= DAY_18 - DAY ? low : 1 - swing / 2;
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

test('BrktBacktestSync steps completed UTC days, applies funding and running maxDd, and is restart-idempotent', async () => {
  // Start with clean empty open positions on 2026-12-17 so the test isolates our synthetic coins deterministically.
  const seed: BrktBacktestMemory = initialBrktBacktestMemory();
  for (const preset of ['3_2', '3_175', '35_15'] as const) {
    for (const tier of ['LOW', 'MED', 'HIGH'] as const) {
      seed.books[preset][tier].open = {};
    }
  }

  const dailyBySym = new Map<string, Candle[]>();
  for (const sym of ['BTCUSDT', ...ALTCOINS]) {
    dailyBySym.set(sym, makeFlatDaily(DAY_20, 45, 0.04, 1.02, 0.98));
  }
  // TESTUSDT is the top volatile coin with yesterday [0.95, 1.05] and $60M volume.
  dailyBySym.set('TESTUSDT', makeFlatDaily(DAY_20, 45, 0.35, 1.05, 0.95));

  // Hour 2 on 2026-12-18 breaks decisively SHORT below 0.95 (close 0.91 -> 3/4 HIGH).
  // Hour 3 opens at 0.91 (entry fill); Hour 6 hits TP (low 0.60) on all 3 presets!
  const h1Start = DAY_18 - 48 * HOUR;
  const h1 = makeHourlyRange(h1Start, 48 + 72, {
    [DAY_18 + 2 * HOUR]: { open: 1.0, high: 1.0, low: 0.9, close: 0.91 },
    [DAY_18 + 3 * HOUR]: { open: 0.91, high: 0.92, low: 0.9, close: 0.91 },
    [DAY_18 + 4 * HOUR]: { open: 0.91, high: 0.92, low: 0.89, close: 0.9 },
    [DAY_18 + 5 * HOUR]: { open: 0.9, high: 0.91, low: 0.88, close: 0.89 },
    [DAY_18 + 6 * HOUR]: { open: 0.89, high: 0.9, low: 0.6, close: 0.65 },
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
      return [{ fundingTime: DAY_18 + 4 * HOUR, fundingRate: 0.001 }];
    },
  };

  // Before 2026-12-18 completes (at 2026-12-18 12:00 UTC), targetDay is 2026-12-17 -> no-op with zero fetches.
  const sync = new BrktBacktestSync(seed, source);
  assert.equal(await sync.sync(['TESTUSDT'], DAY_18 + 12 * HOUR), null);
  assert.equal(dailyFetches, 0);

  // At 2026-12-19 00:01:00 UTC, 2026-12-18 is complete -> steps 2026-12-18 across all 9 books.
  const res1 = await sync.sync(['TESTUSDT'], DAY_19 + 60_000);
  assert.ok(res1);
  assert.equal(res1.delta.throughDate, '2026-12-18');
  assert.equal(res1.memory.lastDay, DAY_18);
  assert.equal(fundingFetches, 1, 'shared funding window is fetched once across all 9 books');

  // Verify 3_2 MED+ recorded 1 winning trade on 2026-12-18 with positive funding and full snapshot metadata.
  const med32 = res1.delta.presets['3_2'].med;
  assert.equal(med32.days.length, 1);
  assert.equal(med32.days[0].day, '2026-12-18');
  assert.equal(med32.days[0].won, 1);
  assert.equal(med32.days[0].lost, 0);
  assert.ok(med32.days[0].r > 1.9, '2R win after fees + positive short funding');
  assert.equal(med32.trades.length, 1);
  assert.equal(med32.trades[0].symbol, 'TESTUSDT');
  assert.equal(med32.trades[0].side, 'SHORT');
  assert.equal(med32.trades[0].openedAt, DAY_18 + 3 * HOUR);
  assert.equal(med32.trades[0].closedAt, DAY_18 + 7 * HOUR);
  assert.equal(med32.trades[0].entry, 0.91);
  assert.equal(med32.trades[0].tier, 'HIGH');
  assert.equal(med32.trades[0].score, 3);
  assert.equal(med32.trades[0].won, true);
  assert.ok(med32.trades[0].fundingR > 0);
  assert.ok(Math.abs(med32.trades[0].priceR + med32.trades[0].fundingR - med32.trades[0].netR) < 0.002);

  // Verify 3_175 and 35_15 recorded lower R wins matching their respective RR targets.
  const med175 = res1.delta.presets['3_175'].med;
  const med3515 = res1.delta.presets['35_15'].med;
  assert.equal(med175.days[0].won, 1);
  assert.equal(med3515.days[0].won, 1);
  assert.ok(med32.days[0].r > med175.days[0].r && med175.days[0].r > med3515.days[0].r);

  // Restarting with persisted memory at the same timestamp is a zero-fetch idempotent no-op.
  const prevFetches = dailyFetches;
  const restarted = new BrktBacktestSync(res1.memory, source);
  assert.equal(await restarted.sync(['TESTUSDT'], DAY_19 + 2 * HOUR), null);
  assert.equal(dailyFetches, prevFetches);
});

test('BrktBacktestSync multi-day catch-up matches day-by-day stepping across 23:00 midnight fills and updates maxDd', async () => {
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

  const dailyBySym = new Map<string, Candle[]>();
  for (const sym of ['BTCUSDT', ...ALTCOINS]) {
    dailyBySym.set(sym, makeFlatDaily(DAY_20 + DAY, 45, 0.04, 1.02, 0.98));
  }
  dailyBySym.set('MIDUSDT', makeFlatDaily(DAY_20 + DAY, 45, 0.35, 1.05, 0.95));

  // Day 18 23:00 breaks SHORT below 0.95 -> pending across midnight -> fills at Day 19 00:00 open (0.91).
  // Day 19 02:00 spikes to 1.25 -> hits stop loss (-1.02R), raising maxDd above 0.5!
  const h1Start = DAY_18 - 48 * HOUR;
  const h1 = makeHourlyRange(h1Start, 48 + 72, {
    [DAY_18 + 23 * HOUR]: { open: 1.0, high: 1.0, low: 0.9, close: 0.91 },
    [DAY_19]: { open: 0.91, high: 0.92, low: 0.9, close: 0.91 },
    [DAY_19 + 2 * HOUR]: { open: 0.91, high: 1.25, low: 0.91, close: 1.2 },
  });

  const source: BacktestDataSource = {
    async fetchDaily(symbol) {
      return dailyBySym.get(symbol) ?? [];
    },
    async fetchHourly(symbol) {
      return symbol === 'MIDUSDT' ? h1 : [];
    },
    async fetchFunding() {
      return [];
    },
  };

  // Run 1: step day-by-day (Day 18 then Day 19).
  const stepByStep = new BrktBacktestSync(makeSeed(), source);
  const d1 = await stepByStep.sync(['MIDUSDT'], DAY_19 + 60_000);
  assert.ok(d1);
  assert.equal(d1.delta.presets['3_2'].med.days.length, 0, '23:00 signal fills on Day 19 00:00');
  assert.equal(d1.memory.books['3_2'].MED.pending.length, 1, 'pending entry carried cleanly across midnight');

  const d2 = await new BrktBacktestSync(d1.memory, source).sync(['MIDUSDT'], DAY_20 + 60_000);
  assert.ok(d2);

  // Run 2: single multi-day catch-up pass covering Day 18 + Day 19 together.
  const catchUp = await new BrktBacktestSync(makeSeed(), source).sync(['MIDUSDT'], DAY_20 + 60_000);
  assert.ok(catchUp);

  assert.deepEqual(catchUp.memory, d2.memory, 'multi-day catch-up matches day-by-day stepping bit-for-bit');
  assert.equal(catchUp.delta.throughDate, '2026-12-19');
  assert.equal(catchUp.delta.presets['3_2'].med.days.length, 1);
  assert.equal(catchUp.delta.presets['3_2'].med.days[0].day, '2026-12-19');
  assert.equal(catchUp.delta.presets['3_2'].med.days[0].lost, 1);
  const expectedLoss = brktResultOf(false, 0.12, 0.24) + brktFundingR('SHORT', [], 0.12);
  assert.ok(
    Math.abs(catchUp.delta.presets['3_2'].med.days[0].r - Math.round(expectedLoss * 100) / 100) < 0.05,
  );
  assert.ok(catchUp.delta.presets['3_2'].med.maxDd > 1.0, 'running maxDd updated after stop loss');
  assert.equal(BACKTEST_STATIC_END_DAY, Date.UTC(2026, 11, 17));

  // Legacy memory saved without the current seed version re-seeds cleanly to 2026-12-17.
  const legacy: BrktBacktestMemory = { ...d2.memory };
  delete legacy.version;
  const reseeded = new BrktBacktestSync(legacy, source);
  assert.equal(reseeded.lastDay, BACKTEST_STATIC_END_DAY);
});
