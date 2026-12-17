import { blockReason, readMarket, type Market, type MarketFilters } from '../scan/market.ts';
import type { Settings } from '../settings.ts';
import type { Candle } from '../strategy/candles.ts';
import { follow, type CoinMemory, type Trade } from '../strategy/follow.ts';
import { analyze, type Analysis, type BlockReason } from '../strategy/setup.ts';

const DAY = 86_400_000;
const MINUTES: Record<Settings['bigger'], number> = { '15m': 15, '30m': 30, '1h': 60 };
/** A setup needs 35 closed candles before it. */
const BEFORE = 50;

/** The settings that change which signals there are, or how they end. */
export type ReplaySettings = Pick<Settings, 'bigger' | 'stopLoss' | 'takeProfit' | 'risk'> & MarketFilters;

export interface ReplayInput {
  /** Closed one-minute candles, oldest first. */
  candles: Candle[];
  /** Daily candles for the market filters. */
  btc: Candle[];
  alts: Candle[][];
  settings: ReplaySettings;
  /** Signals before this time only prepare the indicators. */
  from: number;
}

export interface PastTrade {
  trade: Trade;
  /** Null while the trade is open, like [won]. */
  closedAt: number | null;
  won: boolean | null;
}

export interface Replay {
  memory: CoinMemory;
  /** Finished trades, oldest first. */
  closed: PastTrade[];
  /** The first moment that was replayed. Later than asked when the coin is younger. */
  since: number;
}

/** Joins one-minute candles into bigger ones, without the last one when it is not finished. */
export function joinCandles(candles: Candle[], minutes: number): Candle[] {
  const size = minutes * 60_000;
  const joined: Candle[] = [];
  for (const c of candles) {
    const openTime = Math.floor(c.openTime / size) * size;
    const last = joined.at(-1);
    if (last?.openTime === openTime) {
      last.high = Math.max(last.high, c.high);
      last.low = Math.min(last.low, c.low);
      last.close = c.close;
      last.quoteVolume += c.quoteVolume;
    } else joined.push({ ...c, openTime, closeTime: openTime + size - 1 });
  }
  const end = candles.at(-1)?.closeTime ?? 0;
  return joined.filter((c) => c.closeTime <= end);
}

/** The filters as the daily list of that day saw them. Without enough days, only switched-off filters pass. */
function blockReasonOn(day: number, { btc, alts, settings }: ReplayInput): BlockReason {
  const before = (candles: Candle[]) => candles.filter((c) => c.closeTime < day);
  let market: Market;
  try {
    market = readMarket(before(btc), alts.map(before));
  } catch {
    const { altFilter, btcFilter, btcRiseFilter } = settings;
    const blocked = altFilter || btcFilter || btcRiseFilter ? 'The market is unknown' : null;
    return () => blocked;
  }
  return (side) => blockReason(market, settings, side);
}

const firstAfter = (candles: Candle[], time: number): number => {
  const i = candles.findIndex((c) => c.openTime >= time);
  return i < 0 ? candles.length : i;
};

/** Finds every signal in old candles with the same rules as the live checks. */
export function replay(input: ReplayInput): Replay | null {
  const { candles, settings } = input;
  const { bigger, stopLoss, takeProfit, risk } = settings;
  if (candles.length === 0) return null;
  const all = analyze(candles, null, joinCandles(candles, MINUTES[bigger]));
  const since = Math.max(input.from, candles[0].openTime);
  const end = candles[candles.length - 1].closeTime + 1;
  const start = Math.max(0, firstAfter(candles, since) - 1);
  let memory: CoinMemory = {
    ...{ candle: candles[start].openTime, bigger, order: null, trade: null, almost: null },
  };
  const closed: PastTrade[] = [];
  // Day by day, because the filters change with the daily list, and because short lists are quick to search.
  for (let day = Math.floor(since / DAY) * DAY; day < end; day += DAY) {
    const { events, memory: next } = follow(memory, part(all, day, day + DAY), {
      ...{ now: day + DAY, bigger, freshFor: 0, terms: { stopLoss, takeProfit, risk } },
      blockReason: blockReasonOn(day, input),
    });
    memory = next;
    for (const e of events)
      if (e.type === 'CLOSED') closed.push({ trade: e.trade, closedAt: e.time, won: e.won });
  }
  return { memory, closed, since };
}

/** The candles from [from] to [to], with enough before them to find a setup. */
function part(a: Analysis, from: number, to: number): Analysis {
  const range = (candles: Candle[]): [number, number] => [
    Math.max(0, firstAfter(candles, from) - BEFORE),
    firstAfter(candles, to),
  ];
  const [i, j] = range(a.candles);
  const [bi, bj] = range(a.biggerCandles);
  return {
    live: null,
    candles: a.candles.slice(i, j),
    trend: { line: a.trend.line.slice(i, j), trend: a.trend.trend.slice(i, j) },
    macd: { macd: a.macd.macd.slice(i, j), signal: a.macd.signal.slice(i, j) },
    biggerCandles: a.biggerCandles.slice(bi, bj),
    biggerTrend: { line: a.biggerTrend.line.slice(bi, bj), trend: a.biggerTrend.trend.slice(bi, bj) },
    biggerMacd: { macd: a.biggerMacd.macd.slice(bi, bj), signal: a.biggerMacd.signal.slice(bi, bj) },
  };
}
