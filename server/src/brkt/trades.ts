import type { Picked } from '../results/trades.ts';
import type { Side } from '../strategy/setup.ts';
import type { BrktConfidenceResult } from './confidence.ts';
import type { BrktLevelContext, BrktLevels } from './levels.ts';
import type { BrktSettings } from './settings.ts';

export const BRKT_STRATEGY_VERSION = 2;

/** Deterministic :00 UTC candle-close Brkt2 trade record (server-only collection brktTrades/{id}). */
export interface BrktTradeRecord {
  id: string;
  /** Strategy version (2 = Brkt2 5-point L/S + Cap 5; absent/1 = legacy v0.4.x Brkt). */
  strategyVersion?: number;
  symbol: string;
  side: Side;
  pick: Picked;
  /** Open time of the 1h candle that triggered the breakout. */
  candle: number;
  /** Deterministic :00 UTC close/open entry time (candle.closeTime + 1). */
  openedAt: number;
  /** Null while the trade is open. */
  closedAt: number | null;
  won: boolean | null;
  entry: number;
  stopLoss: number;
  takeProfit: number;
  slPct: number;
  tpPct: number;
  /** ATR stop multiplier locked when opened (legacy trades without it default to 3). */
  atrMult?: number;
  /** Risk/reward ratio locked when opened (legacy trades without it default to 2). */
  rr?: number;
  /** Actual dollar risk applied to this trade (baseRisk * riskMult). */
  risk: number;
  /** Tier risk multiplier applied when opened (1 for flat or shadow). */
  riskMult?: number;
  /** True when filtered out by minConfidence or zero tier multiplier and tracked only for live tier auditing. */
  shadow?: boolean;
  /** Pure 4-point confidence score and inputs captured at trigger close. */
  confidence?: BrktConfidenceResult;
  /** Passive prior-day 30d and 90d levels captured at trigger close. */
  levels?: BrktLevels;
  /** Passive multi-week level context evaluated at trigger close. */
  levelContext?: BrktLevelContext;
  /** Result in unscaled 1x R after fees and slippage (before funding), or null while open. */
  r: number | null;
  /** Settled Binance funding in unscaled 1x R while open (0 while open). */
  fundingR: number;
  decimals: number;
}

// Backtest costs as shares of position notional (matching V5 and verified Brkt backtests).
const SLIPPAGE = 0.0005;
const TAKER_FEE = 0.0005;
const MAKER_FEE = 0.0002;
const ENTRY_COST = SLIPPAGE + TAKER_FEE;
const STOP_COST = SLIPPAGE + TAKER_FEE;

/** Net R of a closed Brkt trade after entry/exit fees and slippage, before funding. */
export const brktResultOf = (won: boolean, slPct: number, tpPct: number): number =>
  won ? (tpPct - ENTRY_COST - MAKER_FEE) / slPct : -(slPct + ENTRY_COST + STOP_COST) / slPct;

/** Real settled funding impact in R for a closed Brkt trade. */
export function brktFundingR(side: Side, rates: number[], slPct: number): number {
  if (rates.length === 0 || slPct <= 0) return 0;
  const dir = side === 'LONG' ? 1 : -1;
  const sum = rates.reduce((acc, rate) => acc + rate, 0);
  return (-dir * sum) / slPct;
}

/** Total net unscaled 1x R including funding for a closed Brkt trade. */
export const brktNetR = (trade: Pick<BrktTradeRecord, 'r' | 'fundingR'>): number =>
  (trade.r ?? 0) + trade.fundingR;

/** Total net R in base-1R units after applying the trade's tier risk multiplier. */
export const brktScaledR = (trade: Pick<BrktTradeRecord, 'r' | 'fundingR' | 'riskMult'>): number =>
  brktNetR(trade) * (trade.riskMult ?? 1);

/** True when a trade belongs to the active (atrMult, rr) preset (legacy records without fields default to 3x / 2R). */
export const brktTradeMatchesPreset = (
  trade: Pick<BrktTradeRecord, 'atrMult' | 'rr'>,
  settings: Pick<BrktSettings, 'atrMult' | 'rr'>,
): boolean =>
  Math.abs((trade.atrMult ?? 3) - settings.atrMult) < 1e-6 && Math.abs((trade.rr ?? 2) - settings.rr) < 1e-6;

/** Break-even win rate at typical average stop (10%) and configured risk/reward ratio. */
export function brktBreakEven(settings: Pick<BrktSettings, 'rr' | 'minSl' | 'maxSl'>): number {
  const typicalSl = Math.min(settings.maxSl, Math.max(settings.minSl, 0.1));
  const loss = -brktResultOf(false, typicalSl, typicalSl * settings.rr);
  const win = brktResultOf(true, typicalSl, typicalSl * settings.rr);
  return loss / (loss + win);
}
