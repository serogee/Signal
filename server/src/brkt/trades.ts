import type { Picked } from '../results/trades.ts';
import type { Side } from '../strategy/setup.ts';
import type { BrktSettings } from './settings.ts';

/** Deterministic :00 UTC candle-close Brkt trade record (server-only collection brktTrades/{id}). */
export interface BrktTradeRecord {
  id: string;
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
  risk: number;
  /** Result in R after fees and slippage (before funding), or null while open. */
  r: number | null;
  /** Settled Binance funding in R while open (0 while open). */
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

/** Total net R including funding for a closed Brkt trade. */
export const brktNetR = (trade: Pick<BrktTradeRecord, 'r' | 'fundingR'>): number =>
  (trade.r ?? 0) + trade.fundingR;

/** Break-even win rate at typical average stop (10%) and configured risk/reward ratio. */
export function brktBreakEven(settings: Pick<BrktSettings, 'rr' | 'minSl' | 'maxSl'>): number {
  const typicalSl = Math.min(settings.maxSl, Math.max(settings.minSl, 0.1));
  const loss = -brktResultOf(false, typicalSl, typicalSl * settings.rr);
  const win = brktResultOf(true, typicalSl, typicalSl * settings.rr);
  return loss / (loss + win);
}
