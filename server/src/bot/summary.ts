import type { BrktConfidenceTier } from '../brkt/confidence.ts';
import type { BrktSettings } from '../brkt/settings.ts';
import type { BrktDailyStat, BrktTierBreakdown, BrktTierStat } from '../brkt/summary.ts';
import { brktBreakEven, brktNetR, type BrktTradeRecord } from '../brkt/trades.ts';
import { startOfDay } from '../scan/pick-coins.ts';
import type { Side } from '../strategy/setup.ts';
import type { BotMode } from './settings.ts';
import type { BotClosedTrade, BotResultsDocument, BotResultsPeriod, BotSkippedEntry } from './types.ts';

const DAY = 86_400_000;
const YEAR = 365 * DAY;
const RECENT_MAX = 200;
const SKIP_REASON_MAX = 140;

export interface BotSkipRecord {
  time: number;
  mode: BotMode;
  symbol: string;
  reason: string;
  side?: Side;
  barOpenTime?: number;
}

const utcDayKey = (time: number): string => new Date(time).toISOString().slice(0, 10);
const round2 = (value: number): number => Math.round(value * 100) / 100;
const round4 = (value: number): number => Math.round(value * 10_000) / 10_000;
const truncateReason = (reason: string): string =>
  reason.length > SKIP_REASON_MAX ? `${reason.slice(0, SKIP_REASON_MAX - 3)}...` : reason;

function paperKey(symbol: string, side: string, barOpenTime: number): string {
  return `${symbol}|${side}|${barOpenTime}`;
}

function tierBreakdownOf(trades: readonly BotClosedTrade[]): BrktTierBreakdown {
  const stat = (tier: BrktConfidenceTier): BrktTierStat => {
    const group = trades.filter((t) => t.confidenceTier === tier);
    const won = group.filter((t) => t.won).length;
    const totalR = group.reduce((acc, t) => acc + t.r, 0);
    return {
      won,
      trades: group.length,
      r: round4(totalR),
      rPerTrade: group.length > 0 ? round4(totalR / group.length) : 0,
    };
  };
  return { high: stat('HIGH'), med: stat('MED'), low: stat('LOW') };
}

function periodOf(
  allClosed: readonly BotClosedTrade[],
  skips: readonly BotSkipRecord[],
  paperByKey: ReadonlyMap<string, number>,
  from: number,
): BotResultsPeriod {
  const closed = allClosed.filter((t) => t.time >= from).sort((a, b) => a.time - b.time);
  const periodSkips = skips.filter((s) => s.time >= from).sort((a, b) => a.time - b.time);
  const skippedCount = periodSkips.length;
  const recentSkips: BotSkippedEntry[] = periodSkips
    .filter(
      (s): s is BotSkipRecord & { side: Side; barOpenTime: number } =>
        s.side !== undefined && s.barOpenTime !== undefined,
    )
    .slice(-RECENT_MAX)
    .reverse()
    .map((s) => ({
      symbol: s.symbol,
      side: s.side,
      barOpenTime: s.barOpenTime,
      time: s.time,
      reason: truncateReason(s.reason),
    }));

  let won = 0;
  let sumR = 0;
  let sumUsdt = 0;
  let feesUsdt = 0;
  let fundingUsdt = 0;
  let slSum = 0;
  let holdSum = 0;
  let high = 0;
  let deepestDrop = 0;
  let streak = 0;
  let losingStreak = 0;
  let matchedPaperCount = 0;
  let matchedVsPaperR = 0;

  const byDay = new Map<string, BrktDailyStat>();
  const curve: { time: number; r: number }[] = [];

  for (const t of closed) {
    if (t.won) won++;
    sumR += t.r;
    sumUsdt += t.netUsdt;
    feesUsdt += t.feeUsdt;
    fundingUsdt += t.fundingUsdt;
    slSum += t.slPct;
    holdSum += Math.max(0, t.time - t.openedAt);
    high = Math.max(high, sumR);
    deepestDrop = Math.min(deepestDrop, sumR - high);
    streak = t.won ? 0 : streak + 1;
    losingStreak = Math.max(losingStreak, streak);

    const paperR = paperByKey.get(paperKey(t.symbol, t.side, t.barOpenTime));
    if (paperR !== undefined) {
      matchedPaperCount++;
      matchedVsPaperR += t.r - paperR;
    }

    const day = utcDayKey(t.time);
    const bucket = byDay.get(day) ?? { day, r: 0, won: 0, lost: 0 };
    bucket.r = round4(bucket.r + t.r);
    if (t.won) bucket.won += 1;
    else bucket.lost += 1;
    byDay.set(day, bucket);

    curve.push({ time: t.time, r: round4(sumR) });
  }

  return {
    from,
    won,
    trades: closed.length,
    r: round4(sumR),
    usdt: round2(sumUsdt),
    feesUsdt: round2(feesUsdt),
    fundingUsdt: round2(fundingUsdt),
    vsPaperR: matchedPaperCount > 0 ? round4(matchedVsPaperR) : null,
    skippedCount,
    avgStopPct: closed.length > 0 ? round4(slSum / closed.length) : null,
    avgHoldMs: closed.length > 0 ? Math.round(holdSum / closed.length) : null,
    losingStreak,
    deepestDrop: round4(deepestDrop),
    curve,
    daily: [...byDay.values()].sort((a, b) => a.day.localeCompare(b.day)),
    byTier: tierBreakdownOf(closed),
    recent: closed.slice(-RECENT_MAX).reverse(),
    skips: recentSkips,
  };
}

/** Builds brktBot/demoResults or brktBot/liveResults strictly matching contract/brkt-bot-results.json. */
export function summarizeBotResults(input: {
  mode: BotMode;
  trades: readonly BotClosedTrade[];
  skips: readonly BotSkipRecord[];
  paperTrades: readonly BrktTradeRecord[];
  strategy: Pick<BrktSettings, 'atrMult' | 'rr' | 'minSl' | 'maxSl'>;
  now: number;
}): BotResultsDocument {
  const modeTrades = input.trades.filter((t) => t.mode === input.mode);
  const modeSkips = input.skips.filter((s) => s.mode === input.mode);

  const paperByKey = new Map<string, number>();
  for (const pt of input.paperTrades) {
    if (pt.closedAt === null || pt.shadow || pt.pick.kind === 'watched') continue;
    paperByKey.set(paperKey(pt.symbol, pt.side, pt.candle), brktNetR(pt));
  }

  const midnight = startOfDay(input.now);
  const earliestTrade = modeTrades.reduce((min, t) => Math.min(min, t.time), Infinity);
  const earliestSkip = modeSkips.reduce((min, s) => Math.min(min, s.time), Infinity);
  const earliest = Math.min(earliestTrade, earliestSkip);
  const allFrom = Number.isFinite(earliest) ? earliest : input.now - YEAR;

  return {
    mode: input.mode,
    updatedAt: input.now,
    atrMult: input.strategy.atrMult,
    rr: input.strategy.rr,
    breakEven: round4(brktBreakEven(input.strategy)),
    day: periodOf(modeTrades, modeSkips, paperByKey, midnight),
    week: periodOf(modeTrades, modeSkips, paperByKey, input.now - 7 * DAY),
    month: periodOf(modeTrades, modeSkips, paperByKey, input.now - 30 * DAY),
    all: periodOf(modeTrades, modeSkips, paperByKey, allFrom),
  };
}
