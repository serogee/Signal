import assert from 'node:assert/strict';
import { test } from 'node:test';
import { summarize } from '../src/results/summary.ts';
import { breakEven, resultOf, type Picked, type TradeRecord } from '../src/results/trades.ts';
import { DEFAULT_SETTINGS, type Settings } from '../src/settings.ts';

const HOUR = 3_600_000;
const NOW = new Date(2026, 11, 16, 14, 0).getTime();
const round = (value: number) => Math.round(value * 100) / 100;

const trade = (hoursAgo: number, won: boolean | null, change: Partial<TradeRecord> = {}): TradeRecord => ({
  ...{ id: `${hoursAgo}`, symbol: 'KAIAUSDT', side: 'SHORT', entry: 1, stopLoss: 1.04, takeProfit: 0.92 },
  ...{
    candle: 0,
    openedAt: NOW - hoursAgo * HOUR - HOUR,
    bigger: '15m',
    pick: { kind: 'volatile', rank: 1 },
  },
  ...{ hoursSinceCross: 1, hoursSinceNear1pct: 0.5, crossTimeFrame: '15m' },
  terms: { stopLoss: 0.04, takeProfit: 0.08, risk: 0.4 },
  ...{ won, closedAt: won === null ? null : NOW - hoursAgo * HOUR },
  ...change,
});

test('results in R follow the costs of the backtest for every stop and target', () => {
  const at = (stopLoss: number, takeProfit: number) => ({ stopLoss, takeProfit });
  assert.equal(round(resultOf(false, at(0.04, 0.08))), -1.05);
  assert.equal(round(resultOf(true, at(0.04, 0.08))), 1.97);
  assert.equal(round(resultOf(false, at(0.02, 0.08))), -1.1);
  assert.equal(round(resultOf(false, at(0.05, 0.08))), -1.04);
  assert.equal(round(breakEven(at(0.04, 0.08))), 0.35);
});

test('counts the same trades by day, week, and month', () => {
  const spike: Picked = { kind: 'spike', rank: 2 };
  const watched: Picked = { kind: 'watched', rank: 0 };
  const trades = [
    trade(1, false),
    trade(3, true, { pick: spike, side: 'LONG' }),
    trade(2, true, { pick: watched }),
    trade(30, false),
    trade(31, false),
    trade(24 * 20, true),
    trade(24 * 31, true),
    trade(0, null),
    trade(4, true, { bigger: '1h' }),
  ];
  const order = { time: NOW - HOUR, watched: false, bigger: '15m' } as const;
  const orders = [order, order, order, { ...order, watched: true }, { ...order, bigger: '1h' as const }];
  const { day, week, month, all, backtest, breakEven } = summarize(trades, orders, DEFAULT_SETTINGS, NOW);
  assert.deepEqual([day.won, day.trades, round(day.r), round(day.dollars)], [1, 2, 0.92, 0.37]);
  assert.deepEqual([week.won, week.trades], [1, 4]);
  assert.deepEqual([month.won, month.trades], [2, 5]);
  assert.deepEqual([all.won, all.trades], [3, 6], 'all includes trades older than 30 days');
  assert.deepEqual(
    day.daily.map((b) => ({ ...b, r: round(b.r) })),
    [{ day: '2026-12-16', r: 0.92, won: 1, lost: 1 }],
    'daily buckets aggregate listed trades per local day and exclude watched trades',
  );
  assert.equal(
    all.daily.reduce((sum, b) => sum + b.won + b.lost, 0),
    all.trades,
  );
  assert.equal(round(all.daily.reduce((sum, b) => sum + b.r, 0)), round(all.r));
  assert.deepEqual([day.orders, day.triggered], [3, 3], 'the open trade was triggered too');
  assert.deepEqual(
    [day.shorts, day.longs],
    [
      { won: 0, trades: 1 },
      { won: 1, trades: 1 },
    ],
  );
  assert.deepEqual(
    [day.volatile, day.spike, day.watched],
    [
      ...[
        { won: 0, trades: 1 },
        { won: 1, trades: 1 },
      ],
      { won: 1, trades: 1 },
    ],
  );
  assert.deepEqual([week.losingStreak, round(week.deepestDrop)], [2, -2.1]);
  assert.deepEqual(
    day.curve.map((p) => round(p.r)),
    [1.97, 0.92],
  );
  assert.deepEqual(
    day.recent.map((t) => t.won),
    [false, true],
    'newest first',
  );
  assert.equal(day.avgHoldMs, HOUR);
  assert.equal(day.recent[0].entry, 1);
  assert.equal(day.recent[0].stopLoss, 1.04);
  assert.equal(day.recent[0].takeProfit, 0.92);
  assert.equal(round(day.recent[0].priceR), -1.05);
  assert.equal(day.recent[0].fundingR, 0);
  assert.equal(day.recent[0].decimals, 4);
  assert.deepEqual([backtest, round(breakEven)], [0.36, 0.35]);
});

test('the backtest mark belongs to the settings that were tested', () => {
  const mark = (change: Partial<Settings>) =>
    summarize([], [], { ...DEFAULT_SETTINGS, ...change }, NOW).backtest;
  assert.equal(mark({ spikeCoins: 1 }), 0.37);
  assert.equal(mark({ spikeCoins: 2 }), 0.36);
  const others: Partial<Settings>[] = [
    { bigger: '30m' },
    { bigger: '1h' },
    { takeProfit: 0.06 },
    { volCoins: 3 },
    { spikeCoins: 0 },
    { altFilter: false },
    { btcFilter: false },
    { btcRiseFilter: false },
  ];
  for (const other of others) assert.equal(mark(other), null, JSON.stringify(other));
});

test('hides what would be wrong: mixed risks, and a backtest of other settings', () => {
  const other = { stopLoss: 0.04, takeProfit: 0.08, risk: 1 };
  const trades = [trade(1, true), trade(2, true, { terms: other })];
  const { day, backtest } = summarize(trades, [], { ...DEFAULT_SETTINGS, stopLoss: 0.05 }, NOW);
  assert.equal(day.risk, null);
  assert.equal(round(day.dollars), round(1.97 * 0.4 + 1.97));
  assert.equal(backtest, null);
  assert.equal(summarize([trade(1, true)], [], DEFAULT_SETTINGS, NOW).day.risk, 0.4);
});
