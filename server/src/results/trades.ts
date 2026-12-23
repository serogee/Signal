import type { Bigger } from '../settings.ts';
import type { PickKind } from '../scan/pick-coins.ts';
import type { Terms, Trade } from '../strategy/follow.ts';
import type { SignalInputs } from './inputs.ts';

/** How a coin got into the list. Watched coins were added by hand. */
export interface Picked {
  kind: PickKind | 'watched';
  rank: number;
}

/** A triggered signal, as it is saved. */
export interface TradeRecord extends Omit<Trade, 'chart'> {
  id: string;
  symbol: string;
  pick: Picked;
  /** Null while the trade is open. */
  closedAt: number | null;
  won: boolean | null;
  /** Price decimals for snapshot formatting. Missing in older trades. */
  decimals?: number;
  /** Recorded only. Missing in a trade of an older server, and null when its order had no chart inputs. */
  inputs?: SignalInputs | null;
}

export interface PlacedOrder {
  time: number;
  watched: boolean;
  bigger: Bigger;
}

// The costs of the backtest, as shares of the position.
const SLIPPAGE = 0.0005;
const TAKER_FEE = 0.0005;
const MAKER_FEE = 0.0002;
const ENTRY_COST = SLIPPAGE + TAKER_FEE;

type Exits = Pick<Terms, 'stopLoss' | 'takeProfit'>;

/** What a trade makes in R: how many times the risk, after costs. */
export const resultOf = (won: boolean, { stopLoss, takeProfit }: Exits): number =>
  won
    ? (takeProfit - ENTRY_COST - MAKER_FEE) / stopLoss
    : -(stopLoss + ENTRY_COST + SLIPPAGE + TAKER_FEE) / stopLoss;

/** The share of trades that must win to lose nothing. */
export function breakEven(terms: Exits): number {
  const loss = -resultOf(false, terms);
  return loss / (loss + resultOf(true, terms));
}
