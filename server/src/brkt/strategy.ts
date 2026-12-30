import { roundOrder, type OrderPrices, type PriceRules } from '../price.ts';
import { blockReason, type Market } from '../scan/market.ts';
import type { Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';
import type { BrktSettings } from './settings.ts';

export const BRKT3_R24_BARS = 24;
export const BRKT3_MIN_BARS = 25;
export const BRKT_MIN_BARS = BRKT3_MIN_BARS;
export const BRKT3_MIN_VOLUME_USD = 50_000_000;
export const BRKT3_OI_LOOKBACK_HOURS = 12;
export const BRKT3_OI_MIN_CHANGE = -0.05;
export const BRKT3_TAKER_MIN = 0.52;
export const FORMING_MINUTES = 50;
const HOUR = 3_600_000;
export const MAX_CANDLE_GAP = 6 * HOUR;

export const clamp = (value: number, min: number, max: number): number => Math.max(min, Math.min(max, value));

/** Rolling prior-24-bar high and low strictly excluding [index] (candles[index - 24 .. index - 1]). */
export function rolling24hLevels(
  candles: readonly Pick<Candle, 'high' | 'low'>[],
  index: number,
): { high: number; low: number } | null {
  if (index < BRKT3_R24_BARS || index > candles.length) return null;
  let high = -Infinity;
  let low = Infinity;
  for (let i = index - BRKT3_R24_BARS; i < index; i++) {
    if (candles[i].high > high) high = candles[i].high;
    if (candles[i].low < low) low = candles[i].low;
  }
  if (!Number.isFinite(high) || !Number.isFinite(low) || high <= 0 || low <= 0) return null;
  return { high, low };
}

/** Price-invariant 12h Binance Contract Open Interest gate (>= -5.0%, fail-closed). */
export function passesContractOiGate(
  oiNow: number | null | undefined,
  oiPrev12h: number | null | undefined,
): { passed: boolean; oiChange12h: number | null } {
  if (
    typeof oiNow !== 'number' ||
    !Number.isFinite(oiNow) ||
    oiNow <= 0 ||
    typeof oiPrev12h !== 'number' ||
    !Number.isFinite(oiPrev12h) ||
    oiPrev12h <= 0
  ) {
    return { passed: false, oiChange12h: null };
  }
  const oiChange12h = (oiNow - oiPrev12h) / oiPrev12h;
  return { passed: oiChange12h >= BRKT3_OI_MIN_CHANGE, oiChange12h };
}

/** Breakout-bar aggressive taker order-flow gate (LONG >= 52% buy, SHORT <= 48% buy, fail-closed). */
export function passesTakerFlowGate(
  side: Side,
  bar: Pick<Candle, 'quoteVolume' | 'takerBuyQuoteVolume'>,
): { passed: boolean; takerBuyRatio: number | null } {
  if (
    typeof bar.takerBuyQuoteVolume !== 'number' ||
    !Number.isFinite(bar.takerBuyQuoteVolume) ||
    !Number.isFinite(bar.quoteVolume) ||
    bar.quoteVolume <= 0
  ) {
    return { passed: false, takerBuyRatio: null };
  }
  const takerBuyRatio = bar.takerBuyQuoteVolume / bar.quoteVolume;
  const passed = side === 'LONG' ? takerBuyRatio >= BRKT3_TAKER_MIN : takerBuyRatio <= 1 - BRKT3_TAKER_MIN;
  return { passed, takerBuyRatio };
}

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
  /** Ignored in Brkt3 (kept optional for call-site compatibility; R24 rolling levels are always used). */
  prevHigh?: number;
  prevLow?: number;
  market: Market;
  settings: BrktSettings;
  rules: PriceRules;
  atr?: number[];
}

/** Evaluates a single closed 1h bar for a zero-lookahead Brkt3 breakout across the prior 24 closed 1h bars (R24). */
export function evaluateBrktBar({
  candles,
  index = candles.length - 1,
  market,
  settings,
  rules,
  atr,
}: EvaluateBarInput): BrktSignal | null {
  if (index < BRKT3_MIN_BARS - 1) return null;
  const r24 = rolling24hLevels(candles, index);
  if (!r24) return null;
  const bar = candles[index];
  const prev = candles[index - 1];
  if (bar.openTime - prev.openTime > MAX_CANDLE_GAP) return null;
  const atrSeries = atr ?? smaAtr(candles, settings.atrLen);
  const atrValue = atrSeries[index];
  if (!Number.isFinite(atrValue) || atrValue <= 0 || bar.close <= 0) return null;

  let side: Side | null = null;
  if (bar.close > r24.high && prev.close <= r24.high) side = 'LONG';
  else if (bar.close < r24.low && prev.close >= r24.low) side = 'SHORT';
  if (!side) return null;
  if (blockReason(market, settings, side)) return null;

  const level = side === 'LONG' ? r24.high : r24.low;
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

/** Checks whether the live forming 1h candle is currently crossing the rolling 24h range (R24) at or after :50. */
export function checkFormingBreakout(
  closed: Candle[],
  live: Candle | null,
  _prevHigh: number,
  _prevLow: number,
  market: Market,
  settings: BrktSettings,
  rules: PriceRules,
  now: number,
): FormingSignal | null {
  if (!live || closed.length < BRKT3_R24_BARS) return null;
  if (now - live.openTime < FORMING_MINUTES * 60_000) return null;
  const r24 = rolling24hLevels(closed, closed.length);
  if (!r24) return null;
  const prev = closed[closed.length - 1];
  if (live.openTime - prev.openTime > MAX_CANDLE_GAP) return null;
  let side: Side | null = null;
  if (live.close > r24.high && prev.close <= r24.high) side = 'LONG';
  else if (live.close < r24.low && prev.close >= r24.low) side = 'SHORT';
  if (!side || blockReason(market, settings, side)) return null;

  const all = [...closed, live];
  const atrValue = smaAtr(all, settings.atrLen).at(-1) ?? NaN;
  if (!Number.isFinite(atrValue) || atrValue <= 0 || live.close <= 0) return null;
  const level = side === 'LONG' ? r24.high : r24.low;
  const rawSlPct = (settings.atrMult * atrValue) / live.close;
  const slPct = adaptiveSlPct(atrValue, live.close, settings);
  const tpPct = slPct * settings.rr;
  const prices = roundOrder(side, live.close, { stopLoss: slPct, takeProfit: tpPct }, rules);
  return { side, candle: live.openTime, level, atrValue, rawSlPct, bar: live, slPct, tpPct, prices };
}
