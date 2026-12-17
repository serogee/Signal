import type { Candle } from './candles.ts';

// The same maths as reference/V5 coin scanner.html, which was checked against the backtest.
// The order of the floating-point steps matters: test/reference.test.ts requires identical results.

export function sma(values: number[], period: number): number[] {
  const out = new Array<number>(values.length).fill(NaN);
  let sum = 0;
  for (let i = 0; i < values.length; i++) {
    sum += values[i];
    if (i >= period) sum -= values[i - period];
    if (i >= period - 1) out[i] = sum / period;
  }
  return out;
}

export function ema(values: number[], period: number): number[] {
  const k = 2 / (period + 1);
  const out = new Array<number>(values.length);
  out[0] = values[0];
  for (let i = 1; i < values.length; i++) out[i] = values[i] * k + out[i - 1] * (1 - k);
  return out;
}

export interface Macd {
  macd: number[];
  signal: number[];
}

export function macd(closes: number[]): Macd {
  const fast = ema(closes, 12);
  const slow = ema(closes, 26);
  const line = closes.map((_, i) => fast[i] - slow[i]);
  return { macd: line, signal: ema(line, 9) };
}

/** 1 is a green line, -1 is a red line, and 0 means that it has no color yet. */
export type Trend = 1 | 0 | -1;

export interface TrendMagic {
  line: number[];
  trend: Trend[];
}

/** Whether candle [i] left the line on the other side than the candle before it. This is what sets the color. */
export function crossAt(candles: Candle[], line: number[], i: number): Trend {
  if (i < 1) return 0;
  if (candles[i].low > line[i] && candles[i - 1].low <= line[i - 1]) return 1;
  return candles[i].high < line[i] && candles[i - 1].high >= line[i - 1] ? -1 : 0;
}

const ATR_MULTIPLIER = 10;
const CCI_PERIOD = 20;
const ATR_PERIOD = 5;

export function trendMagic(candles: Candle[]): TrendMagic {
  const n = candles.length;
  const closes = candles.map((c) => c.close);
  const trueRange = candles.map(({ high, low }, i) =>
    i === 0
      ? high - low
      : Math.max(high - low, Math.abs(high - closes[i - 1]), Math.abs(low - closes[i - 1])),
  );
  const atr = sma(trueRange, ATR_PERIOD);
  const average = sma(closes, CCI_PERIOD);
  const line = new Array<number>(n).fill(0);
  const trend = new Array<Trend>(n).fill(0);
  let previous = 0;
  let direction: Trend = 0;

  for (let i = 0; i < n; i++) {
    const { high, low } = candles[i];
    if (i >= CCI_PERIOD - 1) {
      let deviation = 0;
      for (let k = i - CCI_PERIOD + 1; k <= i; k++) deviation += Math.abs(closes[k] - average[i]);
      deviation /= CCI_PERIOD;
      const cci = deviation > 0 ? (closes[i] - average[i]) / (0.015 * deviation) : 0;
      previous =
        cci >= 0
          ? Math.max(previous, low - atr[i] * ATR_MULTIPLIER)
          : Math.min(previous, high + atr[i] * ATR_MULTIPLIER);
    }
    line[i] = previous;
    direction = crossAt(candles, line, i) || direction;
    trend[i] = direction;
  }
  return { line, trend };
}
