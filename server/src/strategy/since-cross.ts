import { crossAt } from './indicators.ts';
import { biggerIndexAt, type Analysis } from './setup.ts';

const HOUR = 3_600_000;
/** A candle this close to the line counts as a test of it. */
const NEAR = 0.01;

/** How old the trend of the bigger time frame is, in hours. It is only recorded, and no check uses it. */
export interface SinceCross {
  /** Since the price last crossed the Trend Magic line, or null when no loaded candle did. */
  hoursSinceCross: number | null;
  /** The same, but a candle that came within 1% of the line counts too. */
  hoursSinceNear1pct: number | null;
}

/** The hours as they stood when candle [index] closed. Only bigger candles that had closed by then count. */
export function sinceCrossAt(a: Analysis, index: number): SinceCross {
  const { biggerCandles: candles } = a;
  const { line, trend } = a.biggerTrend;
  const closeTime = a.candles[index].closeTime;
  const since = (i: number) => Math.round(((closeTime - candles[i].closeTime) / HOUR) * 100) / 100;
  let near: number | null = null;
  for (let i = biggerIndexAt(a, closeTime); i >= 0; i--) {
    const crossed = crossAt(candles, line, i) !== 0;
    const tested =
      (trend[i] === 1 && candles[i].low <= line[i] * (1 + NEAR)) ||
      (trend[i] === -1 && candles[i].high >= line[i] * (1 - NEAR));
    if (crossed || tested) near ??= since(i);
    if (crossed) return { hoursSinceCross: since(i), hoursSinceNear1pct: near };
  }
  return { hoursSinceCross: null, hoursSinceNear1pct: near };
}
