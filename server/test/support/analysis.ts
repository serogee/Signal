import type { Candle } from '../../src/strategy/candles.ts';
import type { Analysis } from '../../src/strategy/setup.ts';

export const MINUTE = 60_000;
export const START = Date.UTC(2026, 11, 16);
const HISTORY = 40;

/** One candle of a test. Short setups pass all checks unless [fail] says otherwise. */
export interface Step {
  open?: number;
  high?: number;
  low?: number;
  close?: number;
  /** The Trend Magic level when this candle closes. */
  level?: number;
  /** How many of the four checks fail. */
  fail?: number;
  /** Color of the current line: 1 sets up a short, and -1 a long. */
  color?: 1 | -1;
}

/** Open time of step [i]. */
export const at = (i: number): number => START + (HISTORY + i) * MINUTE;

const PRICE = 101;

const candleOf = (step: Step, openTime: number): Candle => {
  const close = step.close ?? PRICE;
  const open = step.open ?? close;
  return {
    openTime,
    closeTime: openTime + MINUTE - 1,
    open,
    close,
    high: step.high ?? Math.max(open, close),
    low: step.low ?? Math.min(open, close),
    quoteVolume: 0,
  };
};

/**
 * Builds the candles and indicators of a coin by hand, so that a test says exactly when a setup is ready. The
 * price is 101 and the level is 100, which is a short setup that waits for a fall.
 */
export function analysisOf(steps: Step[], live?: Step): Analysis {
  const all: Step[] = [...Array.from({ length: HISTORY }, () => ({ fail: 4 })), ...steps];
  const candles = all.map((step, i) => candleOf(step, START + i * MINUTE));
  const direction = (s: Step) => -(s.color ?? 1);
  /** A value that passes or fails the check with this number. */
  const value = (number: number) => (s: Step) => direction(s) * ((s.fail ?? 0) > number ? -1 : 1);
  const macd = all.map(value(3));
  const signalGap = all.map(value(2));
  // One bigger candle closes with each small one, so that every step can choose all four checks.
  return {
    candles,
    live: live ? candleOf(live, START + all.length * MINUTE) : null,
    trend: { line: all.map((s) => s.level ?? 100), trend: all.map((s) => s.color ?? 1) },
    macd: { macd, signal: macd.map((m, i) => m - signalGap[i]) },
    biggerCandles: candles,
    biggerTrend: { line: all.map(() => 100), trend: all.map((s) => value(1)(s) as 1 | -1) },
    biggerMacd: { macd: all.map(value(0)), signal: all.map(() => 0) },
  };
}
