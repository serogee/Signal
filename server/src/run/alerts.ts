import { describeCheck, describeReason } from '../messages.ts';
import { roundOrder, roundPrice, type PriceRules } from '../price.ts';
import { resultOf } from '../results/trades.ts';
import type { Settings } from '../settings.ts';
import type { CoinEvent } from '../strategy/follow.ts';
import type { Side } from '../strategy/setup.ts';

export type AlertType =
  'PLACE' | 'MOVE' | 'REMOVE' | 'TRIGGERED' | 'TAKE_PROFIT' | 'STOP_LOSS' | 'ALMOST' | 'NEW_LIST' | 'TEST';

/** An alert as it is saved for the Alerts screen and sent to the phone. */
export interface Alert {
  id: string;
  /** Rises with every alert, so that a late one never covers a newer one. */
  number: number;
  type: AlertType;
  time: number;
  /** After this time its prices are too old to show. */
  expiresAt: number;
  /**
   * It is sent until this time. A Place order that comes after expiresAt is still useful while the order waits, so
   * the phone then asks for the prices of now.
   */
  keepUntil: number;
  /** False when it is only listed: the coin is muted, the alert is switched off, or it is too old. */
  notify: boolean;
  symbol: string | null;
  side: Side | null;
  entry: number | null;
  stopLoss: number | null;
  takeProfit: number | null;
  /** The old entry of a moved order. */
  from: number | null;
  /** Net R of a closed trade, or null for open/order alerts. */
  r: number | null;
  /** Realized dollar P&L of a closed trade, or null for open/order alerts. */
  dollars: number | null;
  /** True when a closed trade hit take profit, false on stop loss, null otherwise. */
  won: boolean | null;
  /** Why an order is removed, what an Almost ready setup misses, or how many coins are new. */
  text: string | null;
  /** Digits after the point in the prices. */
  decimals: number;
}

type Draft = Omit<Alert, 'id' | 'number'>;

const DAY = 86_400_000;
const round2 = (value: number): number => Math.round(value * 100) / 100;

const SWITCH = {
  PLACE: 'place',
  MOVE: 'move',
  REMOVE: 'remove',
  TRIGGERED: 'triggered',
  TAKE_PROFIT: 'takeProfit',
  STOP_LOSS: 'stopLoss',
  ALMOST: 'almost',
} as const;

const EMPTY = {
  symbol: null,
  side: null,
  entry: null,
  stopLoss: null,
  takeProfit: null,
  from: null,
  r: null,
  dollars: null,
  won: null,
  text: null,
};

/** Turns what happened to a coin into an alert, or null when it needs none. */
export function alertOf(
  event: CoinEvent,
  symbol: string,
  rules: PriceRules,
  settings: Settings,
  now: number,
): Draft | null {
  if (event.type === 'ORDERED') return null;
  if (event.type === 'CLOSED') {
    const { trade, time, won } = event;
    const type: 'TAKE_PROFIT' | 'STOP_LOSS' = won ? 'TAKE_PROFIT' : 'STOP_LOSS';
    const keepUntil = time + DAY;
    const netR = resultOf(won, trade.terms);
    return {
      ...EMPTY,
      type,
      time,
      expiresAt: keepUntil,
      keepUntil,
      notify:
        settings.enabled &&
        settings.alerts.enabled &&
        settings.alerts[SWITCH[type]] &&
        !settings.muted.includes(symbol) &&
        keepUntil > now,
      symbol,
      side: trade.side,
      entry: roundPrice(trade.entry, rules),
      stopLoss: roundPrice(trade.stopLoss, rules),
      takeProfit: roundPrice(trade.takeProfit, rules),
      r: round2(netR),
      dollars: round2(netR * trade.terms.risk),
      won,
      text: won ? 'Target hit' : 'Stop hit',
      decimals: rules.decimals,
    };
  }
  const { type, side, time } = event;
  const entry = roundPrice(event.entry, rules);
  const lasts = type === 'REMOVE' || type === 'TRIGGERED' ? DAY : settings.expiryMinutes * 60_000;
  const keepUntil = time + (type === 'PLACE' ? DAY : lasts);
  const draft: Draft = {
    ...{ ...EMPTY, type, time, symbol, side, entry, decimals: rules.decimals },
    ...{ expiresAt: time + lasts, keepUntil },
    notify:
      settings.enabled &&
      settings.alerts.enabled &&
      settings.alerts[SWITCH[type]] &&
      !settings.muted.includes(symbol) &&
      keepUntil > now,
  };
  if (event.type === 'REMOVE') return { ...draft, text: describeReason(event.reason, settings.bigger) };
  if (event.type === 'ALMOST') return { ...draft, text: describeCheck(event.missing, settings.bigger) };

  Object.assign(draft, roundOrder(side, event.entry, event.terms, rules));
  if (event.type !== 'MOVE') return draft;
  const from = roundPrice(event.from, rules);
  // With large price steps, a small move can end on the same price.
  return from === entry ? null : { ...draft, from };
}

export const newListAlert = (time: number, coins: number): Draft => ({
  ...EMPTY,
  ...{
    type: 'NEW_LIST',
    time,
    expiresAt: time,
    keepUntil: time,
    notify: false,
    text: `${coins} coins`,
    decimals: 0,
  },
});
