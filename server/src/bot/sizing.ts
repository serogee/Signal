import { createHash } from 'node:crypto';
import type { BrktCapMode } from '../brkt/settings.ts';
import type { BotLeverage, BotRiskMode, BotRiskPct } from './settings.ts';

export const BOT_MIN_RISK_FLOOR_USDT = 0.65;
export const BOT_MAX_CEIL_BUMP = 1.15;
export const BOT_MIN_NOTIONAL_BUFFER_MULT = 1.05;
export const BOT_MIN_NOTIONAL_FLOOR_USDT = 5.25;
export const BOT_MARGIN_BUFFER_MULT = 1.05;
export const BOT_MAX_FRESHNESS_MS = 120_000;
export const BOT_MAX_DRIFT_FLAT = 0.01;
export const BOT_MAX_DRIFT_SL_SHARE = 0.15;

const EPS = 1e-12;

export interface EffectiveRiskInput {
  riskMode: BotRiskMode;
  riskPct: BotRiskPct;
  fixedRiskUsdt: number;
  realizedBalance: number;
  tierMult: number;
  serverMaxRiskUsd: number;
}

export interface EffectiveRiskResult {
  rawRisk: number;
  scaledRisk: number;
  effectiveRisk: number;
  floored: boolean;
  cappedByServer: boolean;
  /** Ratio in [0, inf) equal to effectiveRisk / realizedBalance (not percentage 0..100). */
  effectiveRiskShare: number;
}

/** Computes exact 1R risk using strict precedence: base -> * tierMult -> 0.65 floor -> server cap. */
export function computeEffectiveRisk(input: EffectiveRiskInput): EffectiveRiskResult {
  const balance = Math.max(0, input.realizedBalance);
  const baseRisk = input.riskMode === 'FIXED' ? input.fixedRiskUsdt : balance * (input.riskPct / 100);
  const scaledRisk = baseRisk * input.tierMult;
  const floored = scaledRisk < BOT_MIN_RISK_FLOOR_USDT;
  const afterFloor = Math.max(scaledRisk, BOT_MIN_RISK_FLOOR_USDT);
  const cappedByServer = input.serverMaxRiskUsd > 0 && afterFloor > input.serverMaxRiskUsd;
  const effectiveRisk = cappedByServer ? input.serverMaxRiskUsd : afterFloor;
  const effectiveRiskShare = balance > EPS ? effectiveRisk / balance : 1;
  return {
    rawRisk: baseRisk,
    scaledRisk,
    effectiveRisk,
    floored,
    cappedByServer,
    effectiveRiskShare,
  };
}

/** Empirical 5y Brkt3 peak simultaneous notional multiples (149.8R measured on 3L+3S). */
export function peakNotionalRForCap(capMode: BrktCapMode): number {
  switch (capMode) {
    case 'cap3':
      return 75;
    case 'cap5':
      return 125;
    case 'cap3s':
      return 150;
    case 'cap0':
      return 160;
  }
}

export type LeverageCompatibilitySeverity = 'OK' | 'CAUTION_5X' | 'TIGHT' | 'INCOMPATIBLE';

export interface LeverageCompatibility {
  peakNotionalR: number;
  peakMarginPct: number;
  approxLiqDistancePct: number;
  severity: LeverageCompatibilitySeverity;
}

/** Evaluates concurrency peak margin and 5x liquidation cushion using effectiveRisk / realizedBalance. */
export function assessLeverageCompatibility(input: {
  effectiveRisk: number;
  realizedBalance: number;
  leverage: BotLeverage;
  capMode: BrktCapMode;
}): LeverageCompatibility {
  const peakNotionalR = peakNotionalRForCap(input.capMode);
  const effectiveRiskShare = input.realizedBalance > EPS ? input.effectiveRisk / input.realizedBalance : 1;
  const peakMarginPct = ((peakNotionalR * effectiveRiskShare) / input.leverage) * 100;
  const approxLiqDistancePct = Math.max(0, 100 / input.leverage - 0.8);
  let severity: LeverageCompatibilitySeverity = 'OK';
  if (peakMarginPct > 90) severity = 'INCOMPATIBLE';
  else if (input.leverage === 5) severity = 'CAUTION_5X';
  else if (peakMarginPct > 70) severity = 'TIGHT';
  return { peakNotionalR, peakMarginPct, approxLiqDistancePct, severity };
}

export interface FreshnessDriftCheck {
  ok: boolean;
  reason: 'STALE_BAR' | 'PRICE_DRIFT' | 'INVALID_PRICE' | null;
  ageMs: number;
  driftPct: number;
  maxDriftPct: number;
}

/** Verifies :00 bar freshness (<= 120s) and SL-relative price drift (<= min(1%, 0.15 * slPct)). */
export function checkFreshnessAndDrift(input: {
  now: number;
  barCloseTime: number;
  signalPrice: number;
  livePrice: number;
  slPct: number;
}): FreshnessDriftCheck {
  const ageMs = input.now - input.barCloseTime;
  const maxDriftPct = Math.min(BOT_MAX_DRIFT_FLAT, BOT_MAX_DRIFT_SL_SHARE * Math.max(0, input.slPct));
  if (
    !Number.isFinite(input.signalPrice) ||
    !Number.isFinite(input.livePrice) ||
    input.signalPrice <= 0 ||
    input.livePrice <= 0 ||
    !Number.isFinite(input.slPct) ||
    input.slPct <= 0
  ) {
    return { ok: false, reason: 'INVALID_PRICE', ageMs, driftPct: 0, maxDriftPct };
  }
  if (ageMs < 0 || ageMs > BOT_MAX_FRESHNESS_MS) {
    return { ok: false, reason: 'STALE_BAR', ageMs, driftPct: 0, maxDriftPct };
  }
  const driftPct = Math.abs(input.livePrice - input.signalPrice) / input.signalPrice;
  if (driftPct > maxDriftPct + EPS) {
    return { ok: false, reason: 'PRICE_DRIFT', ageMs, driftPct, maxDriftPct };
  }
  return { ok: true, reason: null, ageMs, driftPct, maxDriftPct };
}

export interface LotFilter {
  stepSize: number;
  minQty: number;
  maxQty: number;
}

export interface DualLotRules {
  marketLot: LotFilter;
  limitLot: LotFilter;
  minNotional: number;
}

export type OrderSizingResult =
  | {
      ok: true;
      qty: number;
      stepDecimals: number;
      notional: number;
      requiredMargin: number;
      plannedRiskUsdt: number;
      bumped: boolean;
    }
  | {
      ok: false;
      reason: 'INVALID_PRICE' | 'MIN_NOTIONAL' | 'MAX_QTY' | 'INSUFFICIENT_MARGIN';
      detail: string;
    };

export function decimalsOfStep(step: number): number {
  const text = step.toString().toLowerCase();
  if (text.includes('e-')) return Number(text.split('e-')[1]);
  const dot = text.indexOf('.');
  return dot === -1 ? 0 : text.length - dot - 1;
}

function gcdInt(a: number, b: number): number {
  let x = Math.abs(a);
  let y = Math.abs(b);
  while (y !== 0) {
    const t = x % y;
    x = y;
    y = t;
  }
  return x || 1;
}

/** Returns the smallest step size that is an exact integer multiple of both market and limit steps. */
export function commonLotStep(marketStep: number, limitStep: number): number {
  if (marketStep <= 0 || limitStep <= 0) return Math.max(marketStep, limitStep, 0);
  const scale = Math.pow(10, Math.max(decimalsOfStep(marketStep), decimalsOfStep(limitStep)));
  const a = Math.round(marketStep * scale);
  const b = Math.round(limitStep * scale);
  const lcm = (a / gcdInt(a, b)) * b;
  return lcm / scale;
}

function snapStep(units: number, step: number, decimals: number): number {
  return Number((units * step).toFixed(decimals));
}

export function floorToStep(value: number, step: number): number {
  if (step <= 0 || value <= 0) return 0;
  const decimals = decimalsOfStep(step);
  const units = Math.floor(value / step + EPS);
  return snapStep(units, step, decimals);
}

export function ceilToStep(value: number, step: number): number {
  if (step <= 0 || value <= 0) return 0;
  const decimals = decimalsOfStep(step);
  const units = Math.ceil(value / step - EPS);
  return snapStep(units, step, decimals);
}

/** Computes an inward-rounded LIMIT FOK entry price cap anchored strictly to signalPrice. */
export function computeFokLimitPrice(input: {
  side: 'LONG' | 'SHORT';
  signalPrice: number;
  stopLoss: number;
  slPct: number;
  tick: number;
  decimals: number;
}): number | null {
  const { side, signalPrice, stopLoss, slPct, tick, decimals } = input;
  if (
    !Number.isFinite(signalPrice) ||
    signalPrice <= 0 ||
    !Number.isFinite(stopLoss) ||
    stopLoss <= 0 ||
    !Number.isFinite(slPct) ||
    slPct <= 0 ||
    !Number.isFinite(tick) ||
    tick <= 0 ||
    !Number.isInteger(decimals) ||
    decimals < 0
  ) {
    return null;
  }
  const maxDriftPct = Math.min(BOT_MAX_DRIFT_FLAT, BOT_MAX_DRIFT_SL_SHARE * Math.max(0, slPct));
  const rawCap = side === 'LONG' ? signalPrice * (1 + maxDriftPct) : signalPrice * (1 - maxDriftPct);
  const steps = side === 'LONG' ? Math.floor(rawCap / tick + 1e-9) : Math.ceil(rawCap / tick - 1e-9);
  if (steps <= 0) return null;
  const limitPrice = Number((steps * tick).toFixed(decimals));
  if (!Number.isFinite(limitPrice) || limitPrice <= 0) return null;
  if (side === 'LONG' ? limitPrice <= stopLoss : limitPrice >= stopLoss) return null;
  return limitPrice;
}

/** Sizes a bot entry across MARKET_LOT_SIZE + LOT_SIZE, minNotional buffer, +15% cap, server cap, and margin. */
export function sizeBotOrder(input: {
  entryPrice: number;
  stopLoss: number;
  effectiveRisk: number;
  serverMaxRiskUsd: number;
  availableBalance: number;
  leverage: number;
  lotRules: DualLotRules;
  limitPrice?: number;
}): OrderSizingResult {
  const stopDist = Math.abs(input.entryPrice - input.stopLoss);
  if (
    !Number.isFinite(input.entryPrice) ||
    !Number.isFinite(input.stopLoss) ||
    input.entryPrice <= 0 ||
    stopDist <= EPS ||
    !Number.isFinite(input.effectiveRisk) ||
    input.effectiveRisk <= 0 ||
    !Number.isFinite(input.leverage) ||
    input.leverage <= 0
  ) {
    return { ok: false, reason: 'INVALID_PRICE', detail: 'Invalid entry, stop loss, risk, or leverage' };
  }
  if (input.limitPrice !== undefined && (!Number.isFinite(input.limitPrice) || input.limitPrice <= 0)) {
    return { ok: false, reason: 'INVALID_PRICE', detail: 'Invalid limit price' };
  }

  const commonStep = commonLotStep(input.lotRules.marketLot.stepSize, input.lotRules.limitLot.stepSize);
  const commonMinQty = Math.max(input.lotRules.marketLot.minQty, input.lotRules.limitLot.minQty);
  const commonMaxQty = Math.min(input.lotRules.marketLot.maxQty, input.lotRules.limitLot.maxQty);
  if (commonStep <= 0 || commonMaxQty < commonMinQty) {
    return { ok: false, reason: 'MAX_QTY', detail: 'Incompatible exchange lot filters' };
  }

  const stepDecimals = decimalsOfStep(commonStep);
  const minNotionalBuffered = Math.max(
    input.lotRules.minNotional * BOT_MIN_NOTIONAL_BUFFER_MULT,
    BOT_MIN_NOTIONAL_FLOOR_USDT,
  );
  const notionalPrice =
    input.limitPrice !== undefined ? Math.min(input.entryPrice, input.limitPrice) : input.entryPrice;
  const marginPrice =
    input.limitPrice !== undefined ? Math.max(input.entryPrice, input.limitPrice) : input.entryPrice;
  const rawQty = input.effectiveRisk / stopDist;
  const flooredQty = Math.min(floorToStep(rawQty, commonStep), commonMaxQty);

  let chosenQty = 0;
  let bumped = false;

  if (flooredQty >= commonMinQty - EPS && flooredQty * notionalPrice >= minNotionalBuffered - EPS) {
    chosenQty = flooredQty;
  } else {
    const minQtyForNotional = Math.max(commonMinQty, minNotionalBuffered / notionalPrice);
    const ceilQty = ceilToStep(minQtyForNotional, commonStep);
    if (ceilQty > commonMaxQty + EPS) {
      return {
        ok: false,
        reason: 'MAX_QTY',
        detail: `Minimum order qty ${ceilQty} exceeds max qty ${commonMaxQty}`,
      };
    }
    const ceilRisk = ceilQty * stopDist;
    const withinBump = ceilRisk <= input.effectiveRisk * BOT_MAX_CEIL_BUMP + EPS;
    const withinServerCap = input.serverMaxRiskUsd === 0 || ceilRisk <= input.serverMaxRiskUsd + EPS;
    if (!withinBump || !withinServerCap) {
      return {
        ok: false,
        reason: 'MIN_NOTIONAL',
        detail: `Min order risk ${ceilRisk.toFixed(2)} USDT exceeds cap`,
      };
    }
    chosenQty = ceilQty;
    bumped = true;
  }

  const notional = chosenQty * input.entryPrice;
  const requiredMargin = (chosenQty * marginPrice) / input.leverage;
  if (input.availableBalance < requiredMargin * BOT_MARGIN_BUFFER_MULT - EPS) {
    return {
      ok: false,
      reason: 'INSUFFICIENT_MARGIN',
      detail: `Need ${(requiredMargin * BOT_MARGIN_BUFFER_MULT).toFixed(2)} USDT margin, have ${input.availableBalance.toFixed(2)} USDT`,
    };
  }

  return {
    ok: true,
    qty: chosenQty,
    stepDecimals,
    notional,
    requiredMargin,
    plannedRiskUsdt: chosenQty * stopDist,
    bumped,
  };
}

export type BotClientIdKind = 'e' | 's' | 't';

/** Builds a deterministic 19-to-22 char Binance client ID (strictly <= 28 chars, [a-zA-Z0-9_]). */
export function buildCompactClientId(
  kind: BotClientIdKind,
  symbol: string,
  barOpenSec: number,
  nonce?: number,
): string {
  const cleanSym = symbol.toUpperCase().replace(/[^A-Z0-9]/g, '');
  const bar36 = Math.max(0, Math.floor(barOpenSec)).toString(36);
  const sym6 = cleanSym.slice(0, 6);
  const suffix = nonce !== undefined ? `:${Math.floor(nonce)}` : '';
  const hash4 = createHash('sha256')
    .update(`${kind}:${cleanSym}:${Math.floor(barOpenSec)}${suffix}`)
    .digest('hex')
    .slice(0, 4);
  return `b3${kind}_${bar36}_${sym6}_${hash4}`;
}

export function isBotClientId(id: string | null | undefined, kind?: BotClientIdKind): boolean {
  if (!id) return false;
  if (kind) return id.startsWith(`b3${kind}_`);
  return /^b3[est]_[a-z0-9]+_[A-Z0-9]{1,6}_[a-f0-9]{4}$/.test(id);
}
