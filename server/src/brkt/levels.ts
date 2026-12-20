import { roundPrice, type PriceRules } from '../price.ts';
import { startOfDay } from '../scan/pick-coins.ts';
import type { Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';

/** Prior closed-UTC-day 30d and 90d price levels (strictly before barDay, zero lookahead). */
export interface BrktLevels {
  low30: number | null;
  high30: number | null;
  low90: number | null;
  /** Number of closed UTC daily candles strictly before barDay. */
  days: number;
}

export type BrktSweepKind = '90d' | '30d';

/** Passive multi-week level context evaluated at signal entry and target prices. */
export interface BrktLevelContext {
  sweep: BrktSweepKind | null;
  /** Entry position within the prior 30d range: (entry - low30) / (high30 - low30), or null if unavailable. */
  pos30d: number | null;
  /** True when a LONG entry sits in the lower half (< 50%) of its prior 30d range. */
  lower30dLong: boolean;
}

const MIN_DAYS_30 = 30;
const MIN_DAYS_90 = 90;

const round4 = (value: number): number => Math.round(value * 10_000) / 10_000;

/**
 * Computes prior closed-UTC-day 30d and 90d highs/lows strictly before [barDay].
 * Requires at least 30 closed UTC days for low30/high30 and 90 closed UTC days for low90.
 */
export function computeBrktLevels(closedDaily: Candle[], barDay: number): BrktLevels {
  const byDay = new Map<number, Candle>();
  for (const candle of closedDaily) {
    const day = startOfDay(candle.openTime);
    if (day < barDay) byDay.set(day, candle);
  }
  const prior = [...byDay.entries()].sort((a, b) => a[0] - b[0]).map(([, candle]) => candle);
  const days = prior.length;
  if (days < MIN_DAYS_30) {
    return { low30: null, high30: null, low90: null, days };
  }
  const last30 = prior.slice(-MIN_DAYS_30);
  let low30 = Infinity;
  let high30 = -Infinity;
  for (const candle of last30) {
    if (candle.low < low30) low30 = candle.low;
    if (candle.high > high30) high30 = candle.high;
  }
  let low90: number | null = null;
  if (days >= MIN_DAYS_90) {
    const last90 = prior.slice(-MIN_DAYS_90);
    let min90 = Infinity;
    for (const candle of last90) {
      if (candle.low < min90) min90 = candle.low;
    }
    low90 = Number.isFinite(min90) && min90 > 0 ? min90 : null;
  }
  return {
    low30: Number.isFinite(low30) && low30 > 0 ? low30 : null,
    high30: Number.isFinite(high30) && high30 > 0 ? high30 : null,
    low90,
    days,
  };
}

/** Rounds non-null level prices to the coin's Binance tick rules for clean display and storage. */
export function roundBrktLevels(levels: BrktLevels, rules: PriceRules): BrktLevels {
  return {
    low30: levels.low30 !== null && levels.low30 > 0 ? roundPrice(levels.low30, rules) : null,
    high30: levels.high30 !== null && levels.high30 > 0 ? roundPrice(levels.high30, rules) : null,
    low90: levels.low90 !== null && levels.low90 > 0 ? roundPrice(levels.low90, rules) : null,
    days: levels.days,
  };
}

/**
 * Evaluates passive multi-week level hints for a breakout trade.
 * Short sweeps take 90d precedence when entry > low90 > takeProfit, else 30d when entry > low30 > takeProfit.
 */
export function evaluateBrktLevelContext(
  side: Side,
  entry: number,
  takeProfit: number,
  levels: BrktLevels,
): BrktLevelContext {
  let sweep: BrktSweepKind | null = null;
  if (side === 'SHORT' && entry > 0 && takeProfit > 0) {
    if (levels.low90 !== null && entry > levels.low90 && takeProfit < levels.low90) {
      sweep = '90d';
    } else if (levels.low30 !== null && entry > levels.low30 && takeProfit < levels.low30) {
      sweep = '30d';
    }
  }
  const pos30d =
    levels.low30 !== null && levels.high30 !== null && levels.high30 > levels.low30 && entry > 0
      ? round4((entry - levels.low30) / (levels.high30 - levels.low30))
      : null;
  const lower30dLong = side === 'LONG' && pos30d !== null && pos30d < 0.5;
  return { sweep, pos30d, lower30dLong };
}
