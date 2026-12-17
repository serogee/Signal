import assert from 'node:assert/strict';
import { test } from 'node:test';
import type { Candle } from '../src/strategy/candles.ts';
import { follow, type CoinMemory, type Context } from '../src/strategy/follow.ts';
import { crossAt, trendMagic } from '../src/strategy/indicators.ts';
import type { Analysis } from '../src/strategy/setup.ts';
import { sinceCrossAt } from '../src/strategy/since-cross.ts';
import { analysisOf, at, MINUTE, START, type Step } from './support/analysis.ts';

const HOUR = 60 * MINUTE;
const LINE = 100;

/** Low and high of a bigger candle, with the line at 100. */
type Range = [low: number, high: number];
const ABOVE: Range = [103, 104];
const ACROSS: Range = [99, 101];
const BELOW: Range = [96, 97];

const candle = (openTime: number, size: number, [low, high]: Range): Candle => ({
  ...{ openTime, closeTime: openTime + size - 1, open: low, close: high, low, high, quoteVolume: 0 },
});

/** One-minute candles up to [end], and bigger candles of [size] from [START]. */
function analysis(ranges: Range[], size: number, end: number): Analysis {
  const bigger = ranges.map((range, i) => candle(START + i * size, size, range));
  const line = bigger.map(() => LINE);
  let color: 1 | 0 | -1 = 0;
  const trend = bigger.map((_, i) => (color = crossAt(bigger, line, i) || color));
  return {
    ...analysisOf([]),
    candles: [candle(end - MINUTE, MINUTE, ABOVE)],
    biggerCandles: bigger,
    biggerTrend: { line, trend },
  };
}

const hours = (ranges: Range[], end: number, size = 15 * MINUTE) => {
  const { hoursSinceCross, hoursSinceNear1pct } = sinceCrossAt(analysis(ranges, size, START + end), 0);
  return [hoursSinceCross, hoursSinceNear1pct];
};

test('the hours start when the candle that crossed up or down has closed', () => {
  // The third candle crosses, and closes after 45 minutes.
  assert.deepEqual(hours([ACROSS, ACROSS, ABOVE, ABOVE, ABOVE], 1.25 * HOUR), [0.5, 0.5]);
  assert.deepEqual(hours([ACROSS, ACROSS, BELOW, BELOW, BELOW], 1.25 * HOUR), [0.5, 0.5]);
  assert.deepEqual(hours([ACROSS, ACROSS, ABOVE], 45 * MINUTE), [0, 0]);
  assert.deepEqual(hours([ACROSS, ABOVE, BELOW, BELOW], HOUR), [0.25, 0.25], 'the last cross counts');
  assert.deepEqual(hours([ACROSS, ABOVE], 40 * MINUTE), [0.17, 0.17], 'two decimals');
});

test('without a cross there are no hours', () => {
  assert.deepEqual(hours([ABOVE, ABOVE, ABOVE], 45 * MINUTE), [null, null]);
  assert.deepEqual(hours([], 45 * MINUTE), [null, null]);
});

test('a candle that has not closed yet does not count', () => {
  const ranges = [ACROSS, ABOVE, ABOVE, BELOW];
  assert.deepEqual(hours(ranges, HOUR - MINUTE), [0.48, 0.48]);
  assert.deepEqual(hours(ranges, HOUR), [0, 0]);
});

test('a candle within 1% of the line restarts only the second clock', () => {
  assert.deepEqual(hours([ACROSS, ABOVE, ABOVE, [101, 103], ABOVE], 1.25 * HOUR), [0.75, 0.25]);
  assert.deepEqual(hours([ACROSS, BELOW, BELOW, [97, 99], BELOW], 1.25 * HOUR), [0.75, 0.25]);
  assert.deepEqual(hours([ACROSS, ABOVE, ABOVE, [101.1, 103], ABOVE], 1.25 * HOUR), [0.75, 0.75]);
  assert.deepEqual(hours([ACROSS, BELOW, BELOW, [97, 98.9], BELOW], 1.25 * HOUR), [0.75, 0.75]);
});

test('30m and 1h use their own candles', () => {
  assert.deepEqual(hours([ACROSS, ABOVE, ABOVE], 1.5 * HOUR, 30 * MINUTE), [0.5, 0.5]);
  assert.deepEqual(hours([ACROSS, ABOVE, ABOVE, ABOVE], 4 * HOUR, HOUR), [2, 2]);
});

test('a cross is what sets the color of the Trend Magic line', () => {
  const wave = Array.from({ length: 400 }, (_, i) => 100 + 20 * Math.sin(i / 25) + Math.sin(i * 7));
  const candles = wave.map((price, i) => candle(START + i * MINUTE, MINUTE, [price - 0.5, price + 0.5]));
  const { line, trend } = trendMagic(candles);
  const changes = trend.flatMap((color, i) => (i > 0 && color !== trend[i - 1] ? [i] : []));
  assert.ok(changes.length > 3);
  for (const i of changes) assert.equal(crossAt(candles, line, i), trend[i]);
});

test('a trade keeps the hours of the minute before its fill, also after a restart', () => {
  // Each step also closes a bigger candle. The line is at 100, and the price touches it in the first step.
  const steps: Step[] = [{ fail: 2, low: 99, high: 102 }, {}, {}, {}];
  const fill: Step = { low: 99 };
  const context = (count: number): Context => ({
    ...{ now: at(count) + 3000, bigger: '15m', freshFor: 2 * MINUTE, blockReason: () => null },
    terms: { stopLoss: 0.04, takeProfit: 0.08, risk: 0.4 },
  });
  let memory: CoinMemory | null = null;
  const armed: (number | null | undefined)[] = [];
  for (let i = 1; i <= steps.length; i++) {
    const all = steps.slice(0, i);
    memory = follow(memory, analysisOf(all), context(i)).memory;
    memory = JSON.parse(JSON.stringify(memory)) as CoinMemory;
    armed.push(memory.order?.since?.hoursSinceCross);
  }
  assert.deepEqual(armed, [undefined, 0, 0.02, 0.03], 'it moves with each minute that the order waits');
  const { trade } = follow(memory, analysisOf([...steps, fill]), context(5)).memory;
  assert.deepEqual(
    [trade?.hoursSinceCross, trade?.hoursSinceNear1pct, trade?.crossTimeFrame],
    [0.03, 0, '15m'],
  );

  const { since, ...order } = memory!.order!;
  assert.ok(since);
  const old = follow({ ...memory!, order }, analysisOf([...steps, fill]), context(5)).memory;
  assert.equal(old.trade?.hoursSinceCross, null, 'an order of an older server has no hours');
});
