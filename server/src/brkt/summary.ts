import type { Count } from '../results/summary.ts';
import type { Side } from '../strategy/setup.ts';
import type { BrktSettings } from './settings.ts';
import { brktBreakEven, brktNetR, type BrktTradeRecord } from './trades.ts';

const DAY = 86_400_000;
const RECENT = 50;
/** Verified 2021 to 2026 Binance FULL win rate for frozen Brkt defaults (3+0, btc30 OFF, Unlimited, 3x ATR, 2R, 2-12%). */
const BACKTEST_WIN_RATE = 0.37;

export interface BrktRecentTrade {
  symbol: string;
  side: Side;
  won: boolean;
  r: number;
  slPct: number;
  time: number;
}

export interface BrktPeriod {
  from: number;
  won: number;
  trades: number;
  r: number;
  dollars: number;
  risk: number | null;
  avgStopPct: number | null;
  losingStreak: number;
  deepestDrop: number;
  curve: { time: number; r: number }[];
  shorts: Count;
  longs: Count;
  volatile: Count;
  spike: Count;
  watched: Count;
  recent: BrktRecentTrade[];
}

export interface BrktSummary {
  atrMult: number;
  rr: number;
  breakEven: number;
  /** Null when current Brkt settings differ from the frozen backtest defaults. */
  backtest: number | null;
  day: BrktPeriod;
  week: BrktPeriod;
  month: BrktPeriod;
}

const isFrozenBacktest = (s: BrktSettings): boolean =>
  s.atrLen === 14 &&
  s.atrMult === 3 &&
  s.rr === 2 &&
  s.minSl === 0.02 &&
  s.maxSl === 0.12 &&
  s.maxOpen === 0 &&
  s.volCoins === 3 &&
  s.spikeCoins === 0 &&
  s.altFilter &&
  s.btcFilter &&
  !s.btcRiseFilter;

/** Builds brktResults/summary from closed Brkt trades. Strictly separate from V5 results/summary. */
export function summarizeBrkt(trades: BrktTradeRecord[], settings: BrktSettings, now: number): BrktSummary {
  const midnight = new Date(now).setHours(0, 0, 0, 0);
  const period = (from: number) => periodOf(trades, from);
  return {
    atrMult: settings.atrMult,
    rr: settings.rr,
    breakEven: brktBreakEven(settings),
    backtest: isFrozenBacktest(settings) ? BACKTEST_WIN_RATE : null,
    day: period(midnight),
    week: period(now - 7 * DAY),
    month: period(now - 30 * DAY),
  };
}

function periodOf(trades: BrktTradeRecord[], from: number): BrktPeriod {
  const closed = trades
    .filter((t) => t.closedAt !== null && t.closedAt >= from)
    .sort((a, b) => a.closedAt! - b.closedAt!);
  const listed = closed.filter((t) => t.pick.kind !== 'watched');
  const count = (filter: (t: BrktTradeRecord) => boolean, all = listed): Count => {
    const found = all.filter(filter);
    return { won: found.filter((t) => t.won).length, trades: found.length };
  };

  let sum = 0;
  let high = 0;
  let dollars = 0;
  let deepestDrop = 0;
  let streak = 0;
  let losingStreak = 0;
  let slSum = 0;
  const curve = listed.map((t) => {
    const netR = brktNetR(t);
    sum += netR;
    dollars += netR * t.risk;
    slSum += t.slPct;
    high = Math.max(high, sum);
    deepestDrop = Math.min(deepestDrop, sum - high);
    streak = t.won ? 0 : streak + 1;
    losingStreak = Math.max(losingStreak, streak);
    return { time: t.closedAt!, r: sum };
  });
  const risks = new Set(listed.map((t) => t.risk));
  return {
    from,
    ...count(() => true),
    r: sum,
    dollars,
    risk: risks.size === 1 ? [...risks][0] : null,
    avgStopPct: listed.length > 0 ? slSum / listed.length : null,
    losingStreak,
    deepestDrop,
    curve,
    shorts: count((t) => t.side === 'SHORT'),
    longs: count((t) => t.side === 'LONG'),
    volatile: count((t) => t.pick.kind === 'volatile'),
    spike: count((t) => t.pick.kind === 'spike'),
    watched: count((t) => t.pick.kind === 'watched', closed),
    recent: listed
      .slice(-RECENT)
      .reverse()
      .map((t) => ({
        symbol: t.symbol,
        side: t.side,
        won: t.won!,
        r: brktNetR(t),
        slPct: t.slPct,
        time: t.closedAt!,
      })),
  };
}
