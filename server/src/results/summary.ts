import type { Bigger, Settings } from '../settings.ts';
import type { Side } from '../strategy/setup.ts';
import { breakEven, resultOf, type PlacedOrder, type TradeRecord } from './trades.ts';

const DAY = 86_400_000;
const RETAINED = 91 * DAY;
const RECENT = 200;

/**
 * Win rates for each number of volume spike coins, from the verified 2021 to 2026 Binance 1m replay with these rules.
 * They count only for the settings that it used.
 */
const BACKTEST: Partial<Record<Settings['spikeCoins'], number>> = { 1: 0.37, 2: 0.36 };

export interface RecentTrade {
  symbol: string;
  side: Side;
  won: boolean;
  r: number;
  time: number;
  openedAt: number;
  entry: number;
  stopLoss: number;
  takeProfit: number;
  priceR: number;
  fundingR: number;
  decimals: number;
}

export interface Count {
  won: number;
  trades: number;
}

export interface DailyStat {
  day: string;
  r: number;
  won: number;
  lost: number;
}

export interface Period {
  from: number;
  won: number;
  trades: number;
  /** Sum of all results in R, after costs. */
  r: number;
  dollars: number;
  /** Dollars in 1R, or null when the trades had different risks. */
  risk: number | null;
  orders: number;
  triggered: number;
  avgHoldMs: number | null;
  losingStreak: number;
  /** The largest fall of the sum from a high, as a number of 0 or less. */
  deepestDrop: number;
  /** The sum after each trade, oldest first. */
  curve: { time: number; r: number }[];
  /** Daily realized R and win/loss buckets for listed closed trades, chronological. */
  daily: DailyStat[];
  shorts: Count;
  longs: Count;
  volatile: Count;
  spike: Count;
  watched: Count;
  recent: RecentTrade[];
}

export interface Summary {
  bigger: Bigger;
  breakEven: number;
  /** Null when the settings differ from the backtest. */
  backtest: number | null;
  day: Period;
  week: Period;
  month: Period;
  /** All retained closed trades of the active time frame (up to 91 days). */
  all: Period;
}

const isBacktest = (s: Settings): boolean =>
  s.bigger === '15m' &&
  s.stopLoss === 0.04 &&
  s.takeProfit === 0.08 &&
  s.volCoins === 2 &&
  s.altFilter &&
  s.btcFilter &&
  s.btcRiseFilter;

const localDayKey = (time: number): string => {
  const date = new Date(time);
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
};

/** The numbers of the Results screen. Only trades of the time frames in use count. */
export function summarize(
  trades: TradeRecord[],
  orders: PlacedOrder[],
  settings: Settings,
  now: number,
): Summary {
  const midnight = new Date(now).setHours(0, 0, 0, 0);
  const own = trades.filter((t) => t.bigger === settings.bigger);
  const ownOrders = orders.filter((o) => o.bigger === settings.bigger && !o.watched);
  const earliest = own.reduce((min, t) => (t.closedAt !== null ? Math.min(min, t.closedAt) : min), Infinity);
  const allFrom = Number.isFinite(earliest) ? earliest : now - RETAINED;
  const period = (from: number) => periodOf(own, ownOrders, from);
  return {
    bigger: settings.bigger,
    breakEven: breakEven(settings),
    backtest: isBacktest(settings) ? (BACKTEST[settings.spikeCoins] ?? null) : null,
    day: period(midnight),
    week: period(now - 7 * DAY),
    month: period(now - 30 * DAY),
    all: period(allFrom),
  };
}

function periodOf(trades: TradeRecord[], orders: PlacedOrder[], from: number): Period {
  const closed = trades
    .filter((t) => t.closedAt !== null && t.closedAt >= from)
    .sort((a, b) => a.closedAt! - b.closedAt!);
  const listed = closed.filter((t) => t.pick.kind !== 'watched');
  const count = (filter: (t: TradeRecord) => boolean, all = listed): Count => {
    const found = all.filter(filter);
    return { won: found.filter((t) => t.won).length, trades: found.length };
  };

  let sum = 0;
  let high = 0;
  let dollars = 0;
  let deepestDrop = 0;
  let streak = 0;
  let losingStreak = 0;
  let holdSum = 0;
  const byDay = new Map<string, DailyStat>();
  const curve = listed.map((t) => {
    const r = resultOf(t.won!, t.terms);
    sum += r;
    dollars += r * t.terms.risk;
    holdSum += Math.max(0, t.closedAt! - t.openedAt);
    high = Math.max(high, sum);
    deepestDrop = Math.min(deepestDrop, sum - high);
    streak = t.won ? 0 : streak + 1;
    losingStreak = Math.max(losingStreak, streak);
    const day = localDayKey(t.closedAt!);
    const bucket = byDay.get(day) ?? { day, r: 0, won: 0, lost: 0 };
    bucket.r += r;
    if (t.won) bucket.won += 1;
    else bucket.lost += 1;
    byDay.set(day, bucket);
    return { time: t.closedAt!, r: sum };
  });
  const daily = [...byDay.values()].sort((a, b) => a.day.localeCompare(b.day));
  const risks = new Set(listed.map((t) => t.terms.risk));
  return {
    from,
    ...count(() => true),
    r: sum,
    dollars,
    risk: risks.size === 1 ? [...risks][0] : null,
    orders: orders.filter((o) => o.time >= from).length,
    triggered: trades.filter((t) => t.openedAt >= from && t.pick.kind !== 'watched').length,
    avgHoldMs: listed.length > 0 ? Math.round(holdSum / listed.length) : null,
    losingStreak,
    deepestDrop,
    curve,
    daily,
    shorts: count((t) => t.side === 'SHORT'),
    longs: count((t) => t.side === 'LONG'),
    volatile: count((t) => t.pick.kind === 'volatile'),
    spike: count((t) => t.pick.kind === 'spike'),
    watched: count((t) => t.pick.kind === 'watched', closed),
    recent: listed
      .slice(-RECENT)
      .reverse()
      .map((t) => {
        const priceR = resultOf(t.won!, t.terms);
        return {
          symbol: t.symbol,
          side: t.side,
          won: t.won!,
          r: priceR,
          time: t.closedAt!,
          openedAt: t.openedAt,
          entry: t.entry,
          stopLoss: t.stopLoss,
          takeProfit: t.takeProfit,
          priceR,
          fundingR: 0,
          decimals: t.decimals ?? decimalsOfPrice(t.entry),
        };
      }),
  };
}

function decimalsOfPrice(price: number): number {
  const abs = Math.abs(price);
  if (abs >= 1000) return 1;
  if (abs >= 100) return 2;
  if (abs >= 1) return 4;
  if (abs >= 0.01) return 5;
  return 6;
}
