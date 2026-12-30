import assert from 'node:assert/strict';
import { test } from 'node:test';
import type { FundingRate } from '../src/binance/client.ts';
import {
  buildV5BacktestDelta,
  initialV5BacktestMemory,
  V5_BACKTEST_SEED_VERSION,
  V5_BACKTEST_STATIC_END_DAY,
  V5BacktestSync,
  type V5BacktestDataSource,
  type V5BacktestListDelta,
} from '../src/results/backtest-sync.ts';
import { ALTCOINS } from '../src/scan/market.ts';
import type { Candle } from '../src/strategy/candles.ts';

const MINUTE = 60_000;
const DAY = 86_400_000;

function flatDaily(endDay: number, days: number, close = 100, qv = 50_000_000): Candle[] {
  const out: Candle[] = [];
  for (let i = days; i >= 1; i--) {
    const openTime = endDay - i * DAY;
    out.push({
      openTime,
      closeTime: openTime + DAY - 1,
      open: close,
      high: close * 1.02,
      low: close * 0.98,
      close,
      quoteVolume: qv,
    });
  }
  return out;
}

function make1mDay(
  dayMs: number,
  priceFn: (min: number) => { o: number; h: number; l: number; c: number; qv?: number },
): Candle[] {
  const out: Candle[] = [];
  for (let m = 0; m < 1440; m++) {
    const p = priceFn(m);
    const openTime = dayMs + m * MINUTE;
    out.push({
      openTime,
      closeTime: openTime + MINUTE - 1,
      open: p.o,
      high: p.h,
      low: p.l,
      close: p.c,
      quoteVolume: p.qv ?? 50_000,
    });
  }
  return out;
}

test('targetDayFor waits until 00:00:30 UTC before stepping yesterday', () => {
  const day24 = Date.UTC(2026, 11, 24);
  assert.equal(V5BacktestSync.targetDayFor(day24 + 10_000), Date.UTC(2026, 11, 22));
  assert.equal(V5BacktestSync.targetDayFor(day24 + 30_000), Date.UTC(2026, 11, 23));
});

test('sync resolves seeded SKYAIUSDT carry-over with real funding and returns null when caught up', async () => {
  const dec23 = Date.UTC(2026, 11, 23);
  const dec24 = Date.UTC(2026, 11, 24);
  const marketSyms = new Set(['BTCUSDT', ...ALTCOINS]);

  const source: V5BacktestDataSource = {
    async fetchDaily(symbol, limit) {
      if (marketSyms.has(symbol)) return flatDaily(dec24, Math.min(limit, 40), 100, 500_000_000);
      // Low volume so no new coins qualify on Dec 23 while SKYAIUSDT resolves cleanly after leaving the list.
      return flatDaily(dec24, Math.min(limit, 25), 1, 1_000_000);
    },
    async fetch1m(symbol, startTime, endTime) {
      if (symbol !== 'SKYAIUSDT') return [];
      // SKYAIUSDT LONG entry = 0.12635, SL = 0.121296, TP = 0.136458 -> hit TP at 08:30 UTC on Dec 23.
      return make1mDay(dec23, (m) => {
        if (m === 510) return { o: 0.132, h: 0.137, l: 0.131, c: 0.1365 };
        return { o: 0.127, h: 0.128, l: 0.125, c: 0.127 };
      }).filter((c) => c.openTime >= startTime && c.openTime <= endTime);
    },
    async fetch15m() {
      return [];
    },
    async fetchFunding(symbol): Promise<FundingRate[]> {
      if (symbol !== 'SKYAIUSDT') return [];
      // Settled at 00:00 and 08:00 UTC on Dec 23 (+0.0004 each -> -0.0008 / 0.04 = -0.02R for LONG).
      return [
        { fundingTime: dec23, fundingRate: 0.0004 },
        { fundingTime: dec23 + 8 * 3_600_000, fundingRate: 0.0004 },
      ];
    },
  };

  const sync = new V5BacktestSync(null, source);
  assert.equal(sync.lastDay, V5_BACKTEST_STATIC_END_DAY);

  const res = await sync.sync(['BTCUSDT', ...ALTCOINS, 'SKYAIUSDT'], dec24 + 60_000);
  if (!res) throw new Error('expected sync result');
  assert.equal(res.memory.version, V5_BACKTEST_SEED_VERSION);
  assert.equal(res.delta.throughDate, '2026-12-23');

  for (const key of ['2_2', '2_1'] as const) {
    const listDelta: V5BacktestListDelta = res.delta.lists[key];
    assert.equal(listDelta.trades.length, 1);
    assert.equal(listDelta.trades[0].symbol, 'SKYAIUSDT');
    assert.equal(listDelta.trades[0].kind, 'volatile');
    assert.equal(listDelta.trades[0].side, 'LONG');
    assert.equal(listDelta.trades[0].exitWon, true);
    assert.equal(listDelta.trades[0].won, true);
    assert.equal(listDelta.trades[0].priceR, 1.97);
    assert.equal(listDelta.trades[0].fundingR, -0.02);
    assert.equal(listDelta.trades[0].netR, 1.95);
    assert.equal(listDelta.days.length, 1);
    assert.deepEqual(listDelta.days[0], { day: '2026-12-23', r: 1.95, won: 1, lost: 0 });
    assert.deepEqual(res.memory.lists[key].coins, {});
  }

  // Already synced through Dec 23 -> returns null with zero work.
  const again = await sync.sync(['BTCUSDT', ...ALTCOINS, 'SKYAIUSDT'], dec24 + 120_000);
  assert.equal(again, null);
});

test('sync force-settles delisted open carry-over symbols that leave exchangeInfo with zero volume', async () => {
  const dec24 = Date.UTC(2026, 11, 24);
  const marketSyms = new Set(['BTCUSDT', ...ALTCOINS]);

  const source: V5BacktestDataSource = {
    async fetchDaily(symbol, limit) {
      if (marketSyms.has(symbol)) return flatDaily(dec24, Math.min(limit, 40), 100, 500_000_000);
      return [];
    },
    async fetch1m() {
      return [];
    },
    async fetch15m() {
      return [];
    },
    async fetchFunding() {
      return [];
    },
  };

  const sync = new V5BacktestSync(initialV5BacktestMemory(), source);
  // SKYAIUSDT omitted from active symbols -> delisted guard force-settles it instead of leaving it stranded.
  const res = await sync.sync(['BTCUSDT', ...ALTCOINS], dec24 + 60_000);
  assert.ok(res !== null);
  assert.equal(res.delta.lists['2_2'].trades.length, 1);
  assert.equal(res.delta.lists['2_2'].trades[0].symbol, 'SKYAIUSDT');
  assert.equal(res.delta.lists['2_2'].trades[0].won, false);
  assert.deepEqual(res.memory.lists['2_2'].coins, {});
  assert.deepEqual(res.memory.lists['2_1'].coins, {});
});

test('buildV5BacktestDelta produces clean rounded schema matching initial seed', () => {
  const seed = initialV5BacktestMemory();
  const delta = buildV5BacktestDelta(seed, Date.UTC(2026, 11, 23, 0, 1, 0));
  assert.equal(delta.throughDate, '2026-12-22');
  assert.equal(delta.lists['2_2'].maxDd, 130.15);
  assert.equal(delta.lists['2_1'].maxDd, 110.87);
  assert.deepEqual(delta.lists['2_2'].days, []);
  assert.deepEqual(delta.lists['2_1'].trades, []);
});

test('V5BacktestSync throws on BTC/ALTCOINS fetch errors, supports snapshot/restore, and fetches full-day funding ranges', async () => {
  const dec23 = Date.UTC(2026, 11, 23);
  const dec24 = Date.UTC(2026, 11, 24);
  const marketSyms = new Set(['BTCUSDT', ...ALTCOINS]);

  // 1. Failing BTCUSDT fetch must reject sync() instead of synthesizing neutral market filters.
  const failingSource: V5BacktestDataSource = {
    async fetchDaily(symbol, limit) {
      if (symbol === 'BTCUSDT') throw new Error('BTC 503');
      return flatDaily(dec24, Math.min(limit, 40), 100, 500_000_000);
    },
    async fetch1m() {
      return [];
    },
    async fetch15m() {
      return [];
    },
    async fetchFunding() {
      return [];
    },
  };
  const failSync = new V5BacktestSync(null, failingSource);
  await assert.rejects(() => failSync.sync(['BTCUSDT', ...ALTCOINS], dec24 + 60_000), /BTC 503/);

  // 2. sumFunding fetches full [startOfDay(openedAt), startOfDay(closedAt) + DAY] so a second same-day trade gets its funding.
  const fundingQueries: { symbol: string; start: number; end: number }[] = [];
  const fundingSource: V5BacktestDataSource = {
    async fetchDaily(symbol, limit) {
      if (marketSyms.has(symbol)) return flatDaily(dec24, Math.min(limit, 40), 100, 500_000_000);
      return flatDaily(dec24, Math.min(limit, 25), 1, 1_000_000);
    },
    async fetch1m() {
      return [];
    },
    async fetch15m() {
      return [];
    },
    async fetchFunding(symbol, startTime, endTime) {
      fundingQueries.push({ symbol, start: startTime, end: endTime });
      return [
        { fundingTime: dec23 + 8 * 3_600_000, fundingRate: 0.0005 },
        { fundingTime: dec23 + 16 * 3_600_000, fundingRate: 0.0007 },
      ].filter((r) => r.fundingTime >= startTime && r.fundingTime <= endTime);
    },
  };
  const sync = new V5BacktestSync(null, fundingSource);
  const cache = new Map<string, Promise<FundingRate[]>>();
  const firstTradeFunding = await sync['sumFunding'](
    'ARCUSDT',
    dec23 + 1 * 3_600_000,
    dec23 + 9 * 3_600_000,
    cache,
  );
  const secondTradeFunding = await sync['sumFunding'](
    'ARCUSDT',
    dec23 + 12 * 3_600_000,
    dec23 + 18 * 3_600_000,
    cache,
  );
  assert.equal(fundingQueries.length, 1, 'same-day trades share one full-day cached query');
  assert.deepEqual(fundingQueries[0], { symbol: 'ARCUSDT', start: dec23, end: dec24 });
  assert.equal(firstTradeFunding, 0.0005);
  assert.equal(secondTradeFunding, 0.0007);

  // 3. snapshot() / restore() isolates memory state cleanly.
  const snap = sync.snapshot();
  const modified = sync.snapshot();
  modified.lastDay = dec23;
  sync.restore(modified);
  assert.equal(sync.lastDay, dec23);
  sync.restore(snap);
  assert.equal(sync.lastDay, V5_BACKTEST_STATIC_END_DAY);
});
