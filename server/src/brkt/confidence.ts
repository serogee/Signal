import type { Side } from '../strategy/setup.ts';

export type BrktConfidenceTier = 'LOW' | 'MED' | 'HIGH';
export type BrktMinConfidence = 'LOW' | 'MED' | 'HIGH';

export interface BrktTierMult {
  low: number;
  med: number;
  high: number;
}

export interface BrktConfidenceChecks {
  isShort: boolean;
  decisiveBreak: boolean;
  slUncapped: boolean;
  highLiquidity: boolean;
}

export interface BrktConfidenceInputs {
  isShort: boolean;
  overshootAtr: number;
  rawSlPct: number;
  yestQuoteVolume: number;
  bodyRatio: number;
  rank: number;
}

export interface BrktConfidenceResult {
  score: 0 | 1 | 2 | 3 | 4;
  tier: BrktConfidenceTier;
  /** Exact 4-rule quality percentage: 0, 25, 50, 75, or 100. */
  pct: number;
  checks: BrktConfidenceChecks;
  inputs: BrktConfidenceInputs;
}

/** Compact live confidence state sent in live/brkt for both waiting and triggered/in-trade coins. */
export interface BrktLiveConfidence {
  score: number | null;
  tier: BrktConfidenceTier | null;
  pct: number | null;
  checks: {
    isShort: boolean | null;
    decisiveBreak: boolean | null;
    slUncapped: boolean;
    highLiquidity: boolean;
  };
}

export const HIGH_LIQUIDITY_USD = 100_000_000;
export const DECISIVE_BREAK_ATR = 0.5;

export const DEFAULT_TIER_MULT: BrktTierMult = { low: 0.5, med: 1.0, high: 1.5 };

export interface ScoreConfidenceParams {
  side: Side;
  barOpen: number;
  barHigh: number;
  barLow: number;
  barClose: number;
  /** Breakout reference level: prevHigh for LONG, prevLow for SHORT. */
  level: number;
  atr: number;
  atrMult: number;
  maxSl: number;
  yestQuoteVolume: number;
  rank: number;
}

/**
 * Pure 4-point zero-lookahead Brkt confidence score evaluated on a closed 1h breakout bar.
 * 0-1/4 -> LOW, 2/4 -> MED, 3-4/4 -> HIGH.
 */
export function scoreBrktConfidence(params: ScoreConfidenceParams): BrktConfidenceResult {
  const isShort = params.side === 'SHORT';
  const overshootAtr =
    Number.isFinite(params.atr) && params.atr > 0 ? Math.abs(params.barClose - params.level) / params.atr : 0;
  const rawSlPct =
    Number.isFinite(params.atr) && params.barClose > 0
      ? (params.atrMult * params.atr) / params.barClose
      : Number.POSITIVE_INFINITY;
  const barRange = params.barHigh - params.barLow;
  const bodyRatio = barRange > 0 ? Math.abs(params.barClose - params.barOpen) / barRange : 0.5;

  const checks: BrktConfidenceChecks = {
    isShort,
    decisiveBreak: overshootAtr > DECISIVE_BREAK_ATR,
    slUncapped: rawSlPct < params.maxSl,
    highLiquidity: params.yestQuoteVolume >= HIGH_LIQUIDITY_USD,
  };

  const score = ((checks.isShort ? 1 : 0) +
    (checks.decisiveBreak ? 1 : 0) +
    (checks.slUncapped ? 1 : 0) +
    (checks.highLiquidity ? 1 : 0)) as 0 | 1 | 2 | 3 | 4;

  const tier: BrktConfidenceTier = score <= 1 ? 'LOW' : score === 2 ? 'MED' : 'HIGH';
  const pct = score * 25;

  return {
    score,
    tier,
    pct,
    checks,
    inputs: {
      isShort,
      overshootAtr,
      rawSlPct,
      yestQuoteVolume: params.yestQuoteVolume,
      bodyRatio,
      rank: params.rank,
    },
  };
}

const TIER_RANK: Record<BrktConfidenceTier, number> = { LOW: 0, MED: 1, HIGH: 2 };

export const meetsMinConfidence = (tier: BrktConfidenceTier, min: BrktMinConfidence): boolean =>
  TIER_RANK[tier] >= TIER_RANK[min];

/** Packs the 4 boolean confidence checks into a 4-bit mask (bit0=isShort, bit1=decisiveBreak, bit2=slUncapped, bit3=highLiquidity). */
export const encodeBrktChecksMask = (checks: BrktConfidenceChecks): number =>
  (checks.isShort ? 1 : 0) |
  (checks.decisiveBreak ? 2 : 0) |
  (checks.slUncapped ? 4 : 0) |
  (checks.highLiquidity ? 8 : 0);

export interface ConfidenceSizingConfig {
  risk: number;
  confidenceSizing: boolean;
  tierMult: BrktTierMult;
}

export function riskMultForTier(
  tier: BrktConfidenceTier,
  config: Pick<ConfidenceSizingConfig, 'confidenceSizing' | 'tierMult'>,
): number {
  if (!config.confidenceSizing) return 1;
  return tier === 'LOW' ? config.tierMult.low : tier === 'MED' ? config.tierMult.med : config.tierMult.high;
}

export function riskUsdForTier(tier: BrktConfidenceTier, config: ConfidenceSizingConfig): number {
  return config.risk * riskMultForTier(tier, config);
}

export function liveConfidenceFromResult(conf: BrktConfidenceResult): BrktLiveConfidence {
  return {
    score: conf.score,
    tier: conf.tier,
    pct: conf.pct,
    checks: { ...conf.checks },
  };
}

export function waitingConfidence(
  rawSlPct: number,
  maxSl: number,
  yestQuoteVolume: number,
): BrktLiveConfidence {
  return {
    score: null,
    tier: null,
    pct: null,
    checks: {
      isShort: null,
      decisiveBreak: null,
      slUncapped: Number.isFinite(rawSlPct) && rawSlPct < maxSl,
      highLiquidity: yestQuoteVolume >= HIGH_LIQUIDITY_USD,
    },
  };
}
