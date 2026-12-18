import type { Scan } from '../scan/scan.ts';
import { startOfDay } from '../scan/pick-coins.ts';
import type { Trade } from '../strategy/follow.ts';
import type { ChartInputs } from '../strategy/signal-inputs.ts';
import { resultOf, type Picked } from './trades.ts';

const DAY = 86_400_000;

/**
 * What was known about a signal when its order was placed. Nothing uses it yet: it is recorded so that a
 * confidence score can be tested later on trades that no test has seen. Shares are fractions, such as 0.05.
 */
export interface SignalInputs extends ChartInputs {
  /** The coin's average daily high minus low of the last 7 days, as a share of the close. */
  coinRange7d: number | null;
  /** The coin's volume yesterday, compared with the average of the 20 days before. */
  coinVolRatio: number | null;
  /** The market numbers of the filters. */
  btc7: number | null;
  btc30: number | null;
  alt14: number | null;
  /** Earlier V5 trades that closed today (from 00:00 UTC), and what they made in R. */
  tradesTodayBefore: number;
  tradesTodayR: number;
  /** What the last 20 V5 trades made in R, and the shares of the last 20 and 50 that won. Null with fewer. */
  last20R: number | null;
  last20WinRate: number | null;
  last50WinRate: number | null;
  /** The share of the last 20 V5 trades on the same side that won. */
  sideLast20WinRate: number | null;
  /** This coin's trades that closed in the last 90 days, and the share that won when there were at least 5. */
  coinTrades90d: number;
  coinWinRate90d: number | null;
  /** Wins among the last 5 V5 trades, and what they made in R. */
  last5Wins: number | null;
  last5R: number | null;
}

/** A closed trade, as far as the inputs need it. */
export interface ClosedTrade {
  symbol: string;
  side: Trade['side'];
  bigger: Trade['bigger'];
  terms: Trade['terms'];
  pick: Picked;
  closedAt: number | null;
  won: boolean | null;
}

const round = (value: number, digits: number) => Number(value.toPrecision(digits));
const share = (trades: ClosedTrade[], count: number) =>
  trades.length < count ? null : round(trades.filter((t) => t.won).length / trades.length, 4);
const total = (trades: ClosedTrade[]) =>
  Math.round(trades.reduce((sum, t) => sum + resultOf(t.won!, t.terms), 0) * 100) / 100;

/**
 * The inputs of a trade that opened at [time]. V5 trades are the closed trades of the daily list on the same time
 * frame, without watched coins, as in the backtest. [scan] is the list of the day.
 */
export function signalInputs(
  trade: Pick<Trade, 'side' | 'bigger' | 'chart'>,
  symbol: string,
  time: number,
  scan: Scan | null,
  trades: ClosedTrade[],
): SignalInputs | null {
  if (!trade.chart) return null;
  const v5 = trades
    .filter((t) => t.closedAt !== null && t.won !== null && t.closedAt <= time)
    .filter((t) => t.pick.kind !== 'watched' && t.bigger === trade.bigger)
    .sort((a, b) => a.closedAt! - b.closedAt!);
  const last = (count: number, list = v5) => list.slice(-count);
  const coin = scan?.coins.find((c) => c.symbol === symbol);
  const market = scan?.market;
  const today = v5.filter((t) => t.closedAt! >= startOfDay(time));
  const mine = v5.filter((t) => t.symbol === symbol && t.closedAt! > time - 90 * DAY);
  const side = v5.filter((t) => t.side === trade.side);
  const value = (x: number | null | undefined) => (x === undefined || x === null ? null : round(x, 4));
  return {
    ...trade.chart,
    coinRange7d: value(coin?.range7),
    coinVolRatio: value(coin?.volumeRatio20),
    btc7: value(market?.btc7),
    btc30: value(market?.btc30),
    alt14: value(market?.alt14),
    tradesTodayBefore: today.length,
    tradesTodayR: total(today),
    last20R: v5.length < 20 ? null : total(last(20)),
    last20WinRate: share(last(20), 20),
    last50WinRate: share(last(50), 50),
    sideLast20WinRate: share(last(20, side), 20),
    coinTrades90d: mine.length,
    coinWinRate90d: share(mine, 5),
    last5Wins: v5.length < 5 ? null : last(5).filter((t) => t.won).length,
    last5R: v5.length < 5 ? null : total(last(5)),
  };
}
