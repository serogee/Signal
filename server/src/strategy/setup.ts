import type { Candle } from './candles.ts';
import { macd, trendMagic, type Macd, type TrendMagic } from './indicators.ts';

export type Side = 'LONG' | 'SHORT';
/** READY: all checks pass. ALMOST: one is missing. BLOCKED: it would be one of those, but a market filter stops it. */
export type Phase = 'LOADING' | 'WAITING' | 'ALMOST' | 'READY' | 'BLOCKED';
export type CheckName = 'macd' | 'signal' | 'biggerTrend' | 'biggerMacd';

export interface Check {
  name: CheckName;
  passed: boolean;
  /** Whether the indicator points up now: above zero, above its signal, or a green line. */
  up: boolean;
}

export interface Setup {
  phase: Phase;
  side: Side;
  /** Where the stop order goes: the Trend Magic line of the current time frame. */
  level: number;
  checks: Check[];
  /** Why a market filter stops this side, or null. */
  blocked: string | null;
}

/** The candles of one coin with their indicators. All arrays hold closed candles only. */
export interface Analysis {
  candles: Candle[];
  live: Candle | null;
  trend: TrendMagic;
  macd: Macd;
  biggerCandles: Candle[];
  biggerTrend: TrendMagic;
  biggerMacd: Macd;
}

export type BlockReason = (side: Side) => string | null;

export const directionOf = (side: Side): 1 | -1 => (side === 'LONG' ? 1 : -1);

// MACD needs 26 candles, and its signal needs 9 more.
const MIN_CANDLES = 35;

export function analyze(candles: Candle[], live: Candle | null, biggerCandles: Candle[]): Analysis {
  return {
    candles,
    live,
    trend: trendMagic(candles),
    macd: macd(candles.map((c) => c.close)),
    biggerCandles,
    biggerTrend: trendMagic(biggerCandles),
    biggerMacd: macd(biggerCandles.map((c) => c.close)),
  };
}

/** Index of the last bigger candle that closed no later than [closeTime], or -1. */
export function biggerIndexAt(a: Analysis, closeTime: number): number {
  let i = a.biggerCandles.length - 1;
  while (i >= 0 && a.biggerCandles[i].closeTime > closeTime) i--;
  return i;
}

/** The four checks for a trade on [side], as they stood when candle [index] closed. */
export function checksAt(a: Analysis, index: number, side: Side): Check[] {
  const bigger = biggerIndexAt(a, a.candles[index].closeTime);
  const direction = directionOf(side);
  const check = (name: CheckName, value: number): Check => ({
    name,
    passed: direction * value > 0,
    up: value > 0,
  });
  return [
    check('macd', a.macd.macd[index]),
    check('signal', a.macd.macd[index] - a.macd.signal[index]),
    check('biggerTrend', a.biggerTrend.trend[bigger]),
    check('biggerMacd', a.biggerMacd.macd[bigger]),
  ];
}

/** The setup as it stood when candle [index] closed. */
export function setupAt(a: Analysis, index: number, blockReason: BlockReason): Setup {
  const candle = a.candles[index];
  const bigger = candle ? biggerIndexAt(a, candle.closeTime) : -1;
  const color = a.trend.trend[index] ?? 0;
  // The trade goes toward a flip: a green line sets up a short, and a red line sets up a long.
  const side: Side = color === 1 ? 'SHORT' : 'LONG';
  const level = a.trend.line[index] ?? 0;
  if (color === 0 || index + 1 < MIN_CANDLES || bigger + 1 < MIN_CANDLES) {
    return { phase: 'LOADING', side, level, checks: [], blocked: null };
  }

  const checks = checksAt(a, index, side);
  const failed = checks.filter((c) => !c.passed).length;
  if (failed > 1) return { phase: 'WAITING', side, level, checks, blocked: null };
  const blocked = blockReason(side);
  return { phase: blocked ? 'BLOCKED' : failed === 0 ? 'READY' : 'ALMOST', side, level, checks, blocked };
}

/** Whether [candle] reached a stop order on [side] at [level]. */
export const touches = (candle: Candle, side: Side, level: number): boolean =>
  side === 'SHORT' ? candle.low <= level : candle.high >= level;
