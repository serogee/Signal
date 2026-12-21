import { roundOrder, type OrderPrices, type PriceRules } from '../price.ts';
import { blockReason, type Market } from '../scan/market.ts';
import type { Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';
import type { BrktSettings } from './settings.ts';

export const BRKT_MIN_BARS = 16;
export const FORMING_MINUTES = 50;
const HOUR = 3_600_000;
export const MAX_CANDLE_GAP = 6 * HOUR;

export const clamp = (value: number, min: number, max: number): number => Math.max(min, Math.min(max, value));

/**
 * Simple moving average of True Range matching the verified 1h 24h breakout backtest.
 * Resets its rolling window across >6h exchange outages or trading halts so stale gaps never skew ATR.
 */
export function smaAtr(candles: Candle[], period = 14): number[] {
  const n = candles.length;
  const out = new Array<number>(n).fill(NaN);
  const tr = new Array<number>(n);
  let runLen = 0;
  let sum = 0;
  for (let i = 0; i < n; i++) {
    const isBreak = i === 0 || candles[i].openTime - candles[i - 1].openTime > MAX_CANDLE_GAP;
    if (isBreak) {
      runLen = 0;
      sum = 0;
    }
    const barTr = isBreak
      ? candles[i].high - candles[i].low
      : Math.max(
          candles[i].high - candles[i].low,
          Math.abs(candles[i].high - candles[i - 1].close),
          Math.abs(candles[i].low - candles[i - 1].close),
        );
    tr[i] = barTr;
    sum += barTr;
    runLen++;
    if (runLen > period) sum -= tr[i - period];
    if (runLen >= period) out[i] = sum / period;
  }
  return out;
}

export function adaptiveSlPct(
  atrValue: number,
  closePrice: number,
  settings: Pick<BrktSettings, 'atrMult' | 'minSl' | 'maxSl'>,
): number {
  if (!Number.isFinite(atrValue) || closePrice <= 0) return settings.maxSl;
  return clamp((settings.atrMult * atrValue) / closePrice, settings.minSl, settings.maxSl);
}

export interface BrktSignal {
  side: Side;
  candle: number;
  openedAt: number;
  level: number;
  atrValue: number;
  rawSlPct: number;
  bar: Candle;
  slPct: number;
  tpPct: number;
  prices: OrderPrices;
}

export interface EvaluateBarInput {
  candles: Candle[];
  index?: number;
  prevHigh: number;
  prevLow: number;
  market: Market;
  settings: BrktSettings;
  rules: PriceRules;
  atr?: number[];
}

/** Evaluates a single closed 1h bar for a zero-lookahead breakout across yesterday's UTC range. */
export function evaluateBrktBar({
  candles,
  index = candles.length - 1,
  prevHigh,
  prevLow,
  market,
  settings,
  rules,
  atr,
}: EvaluateBarInput): BrktSignal | null {
  if (index < BRKT_MIN_BARS - 1 || prevHigh <= 0 || prevLow <= 0) return null;
  const bar = candles[index];
  const prev = candles[index - 1];
  if (bar.openTime - prev.openTime > MAX_CANDLE_GAP) return null;
  const atrSeries = atr ?? smaAtr(candles, settings.atrLen);
  const atrValue = atrSeries[index];
  if (!Number.isFinite(atrValue) || bar.close <= 0) return null;

  let side: Side | null = null;
  if (bar.close > prevHigh && prev.close <= prevHigh) side = 'LONG';
  else if (bar.close < prevLow && prev.close >= prevLow) side = 'SHORT';
  if (!side) return null;
  if (blockReason(market, settings, side)) return null;

  const level = side === 'LONG' ? prevHigh : prevLow;
  const rawSlPct = (settings.atrMult * atrValue) / bar.close;
  const slPct = adaptiveSlPct(atrValue, bar.close, settings);
  const tpPct = slPct * settings.rr;
  const prices = roundOrder(side, bar.close, { stopLoss: slPct, takeProfit: tpPct }, rules);
  return {
    side,
    candle: bar.openTime,
    openedAt: bar.closeTime + 1,
    level,
    atrValue,
    rawSlPct,
    bar,
    slPct,
    tpPct,
    prices,
  };
}

export interface OpenBrktExit {
  won: boolean;
  closedAt: number;
}

/** Conservative stop-first exit check: if one candle touches both stop and target, it counts as a loss. */
export function checkOpenTradeExit(
  trade: { side: Side; stopLoss: number; takeProfit: number },
  candle: Candle,
  closedAt = candle.closeTime,
): OpenBrktExit | null {
  if (trade.side === 'LONG') {
    if (candle.low <= trade.stopLoss) return { won: false, closedAt };
    if (candle.high >= trade.takeProfit) return { won: true, closedAt };
    return null;
  }
  if (candle.high >= trade.stopLoss) return { won: false, closedAt };
  if (candle.low <= trade.takeProfit) return { won: true, closedAt };
  return null;
}

export interface FormingSignal {
  side: Side;
  candle: number;
  level: number;
  atrValue: number;
  rawSlPct: number;
  bar: Candle;
  slPct: number;
  tpPct: number;
  prices: OrderPrices;
}

/** Checks whether the live forming 1h candle is currently crossing prevHigh or prevLow at or after :50. */
export function checkFormingBreakout(
  closed: Candle[],
  live: Candle | null,
  prevHigh: number,
  prevLow: number,
  market: Market,
  settings: BrktSettings,
  rules: PriceRules,
  now: number,
): FormingSignal | null {
  if (!live || closed.length < BRKT_MIN_BARS - 1 || prevHigh <= 0 || prevLow <= 0) return null;
  if (now - live.openTime < FORMING_MINUTES * 60_000) return null;
  const prev = closed[closed.length - 1];
  let side: Side | null = null;
  if (live.close > prevHigh && prev.close <= prevHigh) side = 'LONG';
  else if (live.close < prevLow && prev.close >= prevLow) side = 'SHORT';
  if (!side || blockReason(market, settings, side)) return null;

  const all = [...closed, live];
  const atrValue = smaAtr(all, settings.atrLen).at(-1) ?? NaN;
  const level = side === 'LONG' ? prevHigh : prevLow;
  const rawSlPct =
    Number.isFinite(atrValue) && live.close > 0 ? (settings.atrMult * atrValue) / live.close : settings.maxSl;
  const slPct = adaptiveSlPct(atrValue, live.close, settings);
  const tpPct = slPct * settings.rr;
  const prices = roundOrder(side, live.close, { stopLoss: slPct, takeProfit: tpPct }, rules);
  return { side, candle: live.openTime, level, atrValue, rawSlPct, bar: live, slPct, tpPct, prices };
}
