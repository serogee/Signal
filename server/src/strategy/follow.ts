import type { Bigger } from '../settings.ts';
import type { Candle } from './candles.ts';
import { directionOf, setupAt, touches } from './setup.ts';
import type { Analysis, BlockReason, Check, Setup, Side } from './setup.ts';
import { chartInputsAt, type ChartInputs } from './signal-inputs.ts';
import { sinceCrossAt, type SinceCross } from './since-cross.ts';

/** The settings that an order was made with. A later change does not touch it, because Binance has the old ones. */
export interface Terms {
  stopLoss: number;
  takeProfit: number;
  risk: number;
}

export interface WaitingOrder {
  side: Side;
  level: number;
  /** The level in the last alert, or null when no alert was sent because the server was catching up. */
  announced: number | null;
  /** Open time of the first candle that can fill it. */
  from: number;
  terms: Terms;
  /** From the last closed candle. Missing in an order that an older server saved. */
  since?: SinceCross;
  /** From the last closed candle. Missing in an order that an older server saved. */
  chart?: ChartInputs;
}

export interface Trade extends SinceCross {
  side: Side;
  entry: number;
  stopLoss: number;
  takeProfit: number;
  /** Open time of the candle that filled the order. */
  candle: number;
  openedAt: number;
  terms: Terms;
  bigger: Bigger;
  /** The time frame of the line that the hours are about. */
  crossTimeFrame: Bigger;
  /** Null in a trade of an older server. */
  chart?: ChartInputs | null;
}

/** What the server remembers about a coin between two checks. */
export interface CoinMemory {
  /** Open time of the last closed candle that was handled. */
  candle: number;
  bigger: Bigger;
  order: WaitingOrder | null;
  trade: Trade | null;
  /** The side that already got an Almost ready alert. */
  almost: Side | null;
}

export type RemoveReason =
  | { kind: 'CHECK'; check: Check }
  | { kind: 'FLIPPED' }
  | { kind: 'BLOCKED'; text: string }
  | { kind: 'LEFT_LIST' }
  | { kind: 'TIME_FRAME' }
  | { kind: 'NO_DATA' };

export type CoinEvent =
  | { type: 'PLACE'; time: number; side: Side; entry: number; terms: Terms }
  | { type: 'MOVE'; time: number; side: Side; entry: number; from: number; terms: Terms }
  | { type: 'REMOVE'; time: number; side: Side; entry: number; reason: RemoveReason }
  | { type: 'TRIGGERED'; time: number; side: Side; entry: number; terms: Terms }
  | { type: 'ALMOST'; time: number; side: Side; entry: number; missing: Check }
  /** Not alerts. They are counted in the results. */
  | { type: 'ORDERED'; time: number }
  | { type: 'CLOSED'; time: number; trade: Trade; won: boolean };

export interface Context {
  now: number;
  bigger: Bigger;
  terms: Terms;
  blockReason: BlockReason;
  /** An alert about an older candle is not worth sending. */
  freshFor: number;
}

/** Smaller moves of the entry are ignored. */
const MIN_MOVE = 0.0005;
/** An Almost ready alert is only useful when the price is this close to the entry. */
const NEAR = 0.02;
/** A check that runs later than this after a candle closed may see touches from before the order existed. */
const ON_TIME = 10_000;

/**
 * How a trade ends in [candle], or null while it stays open. The candle that filled the order counts only when
 * it closed past the stop, because its low and high may come from before the fill.
 */
export function outcome(trade: Trade, candle: Candle): 'WON' | 'LOST' | null {
  const direction = directionOf(trade.side);
  if (candle.openTime < trade.candle) return null;
  if (candle.openTime === trade.candle) {
    return direction * (candle.close - trade.stopLoss) <= 0 ? 'LOST' : null;
  }
  const worst = direction === 1 ? candle.low : candle.high;
  const best = direction === 1 ? candle.high : candle.low;
  if (direction * (worst - trade.stopLoss) <= 0) return 'LOST';
  return direction * (best - trade.takeProfit) >= 0 ? 'WON' : null;
}

function openTrade(order: WaitingOrder, candle: Candle, time: number, bigger: Bigger): Trade {
  const { side, level, terms } = order;
  const direction = directionOf(side);
  // A candle that opened past the order fills it at the open price.
  const entry = side === 'SHORT' ? Math.min(candle.open, level) : Math.max(candle.open, level);
  return {
    side,
    entry,
    stopLoss: entry * (1 - direction * terms.stopLoss),
    takeProfit: entry * (1 + direction * terms.takeProfit),
    candle: candle.openTime,
    openedAt: time,
    terms,
    bigger,
    ...(order.since ?? { hoursSinceCross: null, hoursSinceNear1pct: null }),
    crossTimeFrame: bigger,
    chart: order.chart ?? null,
  };
}

/**
 * Moves a coin from its last known state to now, one closed candle at a time, so that a pause of the server
 * changes nothing. Each candle is compared with the order from the candle before it, because that is where the
 * order was while the candle formed. The live candle is only used to notice a fill early.
 */
export function follow(
  previous: CoinMemory | null,
  a: Analysis,
  context: Context,
): { memory: CoinMemory; setup: Setup; events: CoinEvent[] } {
  const last = a.candles.length - 1;
  const memory: CoinMemory = previous
    ? structuredClone(previous)
    : { candle: -1, bigger: context.bigger, order: null, trade: null, almost: null };
  let events: CoinEvent[] = [];

  const fill = (candle: Candle, time: number) => {
    const order = memory.order!;
    memory.trade = openTrade(order, candle, time, memory.bigger);
    memory.order = null;
    memory.almost = null;
    // An order that was announced in this same check needs only the newer alert.
    events = events.filter((e) => e.type !== 'PLACE' && e.type !== 'MOVE');
    if (order.announced === null) return;
    events.push({ type: 'TRIGGERED', time, side: order.side, entry: memory.trade.entry, terms: order.terms });
  };

  const closeOf = (index: number): void => {
    const { closeTime } = a.candles[index];
    const setup = setupAt(a, index, context.blockReason);
    const missing = setup.checks.filter((c) => !c.passed);
    const fresh = context.now - closeTime <= context.freshFor;

    if (memory.order && (setup.phase !== 'READY' || setup.side !== memory.order.side)) {
      const sameSide = setup.side === memory.order.side;
      events.push(...dropOrder(memory, closeTime, removeReason(setup, memory.order.side)));
      memory.almost = sameSide && setup.phase === 'ALMOST' ? setup.side : null;
    }
    if (setup.phase === 'READY') {
      memory.almost = null;
      if (!memory.order) {
        const { live } = a;
        const late = index === last && context.now - closeTime > ON_TIME;
        const touched = late && live && touches(live, setup.side, setup.level);
        memory.order = {
          side: setup.side,
          level: setup.level,
          announced: null,
          from: touched ? live.closeTime + 1 : closeTime + 1,
          terms: context.terms,
        };
        events.push({ type: 'ORDERED', time: closeTime });
      }
      const { order } = memory;
      order.level = setup.level;
      order.since = sinceCrossAt(a, index);
      order.chart = chartInputsAt(a, index, order.side);
      const { side, level: entry, announced, terms } = order;
      if (fresh && announced === null) {
        events.push({ type: 'PLACE', time: closeTime, side, entry, terms });
        order.announced = entry;
      } else if (fresh && announced !== null && Math.abs(entry - announced) / entry > MIN_MOVE) {
        events.push({ type: 'MOVE', time: closeTime, side, entry, from: announced, terms });
        order.announced = entry;
      }
    } else if (setup.phase === 'ALMOST') {
      const { side, level: entry } = setup;
      if (memory.almost !== null && memory.almost !== side) memory.almost = null;
      const near = Math.abs(a.candles[index].close / entry - 1) <= NEAR;
      if (fresh && near && memory.almost === null) {
        events.push({ type: 'ALMOST', time: closeTime, side, entry, missing: missing[0] });
        memory.almost = side;
      }
    } else {
      memory.almost = null;
    }
  };

  const start = previous ? a.candles.findIndex((c) => c.openTime > previous.candle) : last;
  if (start >= 0) {
    for (let i = start; i <= last; i++) {
      const candle = a.candles[i];
      if (memory.order && candle.openTime >= memory.order.from) {
        if (touches(candle, memory.order.side, memory.order.level)) fill(candle, candle.closeTime);
      }
      const result = memory.trade && outcome(memory.trade, candle);
      if (memory.trade && result) {
        events.push({ type: 'CLOSED', time: candle.closeTime, trade: memory.trade, won: result === 'WON' });
        memory.trade = null;
      }
      if (!memory.trade) closeOf(i);
      memory.candle = candle.openTime;
    }
  } else if (last >= 0 && !memory.trade) {
    // No new candle, but a setting may have changed.
    closeOf(last);
  }

  const { order } = memory;
  if (order && a.live && a.live.openTime >= order.from && touches(a.live, order.side, order.level)) {
    fill(a.live, context.now);
  }
  return { memory, setup: setupAt(a, last, context.blockReason), events };
}

function removeReason(now: Setup, side: Side): RemoveReason {
  if (now.phase === 'LOADING') return { kind: 'NO_DATA' };
  if (now.side !== side) return { kind: 'FLIPPED' };
  if (now.blocked) return { kind: 'BLOCKED', text: now.blocked };
  return { kind: 'CHECK', check: now.checks.find((c) => !c.passed)! };
}

/** Takes the waiting order away. It needs an alert only when the order was announced. */
export function dropOrder(memory: CoinMemory, time: number, reason: RemoveReason): CoinEvent[] {
  const { order } = memory;
  memory.order = null;
  if (!order || order.announced === null) return [];
  return [{ type: 'REMOVE', time, side: order.side, entry: order.announced, reason }];
}
