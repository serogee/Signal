import type { Count } from '../results/summary.ts';
import { startOfDay } from '../scan/pick-coins.ts';
import type { Side } from '../strategy/setup.ts';
import type { BrktConfidenceChecks, BrktConfidenceTier, BrktMinConfidence } from './confidence.ts';
import { brktCapModeOf, type BrktCapMode, type BrktSettings } from './settings.ts';
import {
  BRKT_STRATEGY_VERSION,
  brktBreakEven,
  brktNetR,
  brktScaledR,
  brktTradeMatchesPreset,
  type BrktTradeRecord,
} from './trades.ts';

const DAY = 86_400_000;
const YEAR = 365 * DAY;
const RECENT = 200;

export type BrktPresetKey = '3_2' | '3_175' | '35_15' | '3_225' | '3_25' | '3_3';

export const BRKT_PRESET_KEYS: readonly BrktPresetKey[] = [
  '3_2',
  '3_175',
  '35_15',
  '3_225',
  '3_25',
  '3_3',
] as const;

export function brktPresetKey(atrMult: number, rr: number): BrktPresetKey | null {
  if (Math.abs(atrMult - 3) < 1e-6 && Math.abs(rr - 3) < 1e-6) return '3_3';
  if (Math.abs(atrMult - 3) < 1e-6 && Math.abs(rr - 2.5) < 1e-6) return '3_25';
  if (Math.abs(atrMult - 3) < 1e-6 && Math.abs(rr - 2.25) < 1e-6) return '3_225';
  if (Math.abs(atrMult - 3) < 1e-6 && Math.abs(rr - 2) < 1e-6) return '3_2';
  if (Math.abs(atrMult - 3) < 1e-6 && Math.abs(rr - 1.75) < 1e-6) return '3_175';
  if (Math.abs(atrMult - 3.5) < 1e-6 && Math.abs(rr - 1.5) < 1e-6) return '35_15';
  return null;
}

/**
 * Verified 2022-01-01 to 2026-12-24 Binance FULL win rates for frozen Brkt3 rules
 * (3+0, R24, V50, Rule C, CTOI12M5, Taker52, locked Alt14 + BTC7, 2-12%) keyed by cap mode and preset.
 */
const BACKTEST_WIN_RATE: Record<BrktCapMode, Record<BrktPresetKey, Record<BrktMinConfidence, number>>> = {
  cap5: {
    '3_2': { LOW: 0.414, MED: 0.445, HIGH: 0.444 },
    '3_175': { LOW: 0.438, MED: 0.47, HIGH: 0.469 },
    '35_15': { LOW: 0.476, MED: 0.51, HIGH: 0.513 },
    '3_225': { LOW: 0.389, MED: 0.424, HIGH: 0.424 },
    '3_25': { LOW: 0.365, MED: 0.399, HIGH: 0.401 },
    '3_3': { LOW: 0.323, MED: 0.365, HIGH: 0.357 },
  },
  cap0: {
    '3_2': { LOW: 0.411, MED: 0.444, HIGH: 0.443 },
    '3_175': { LOW: 0.438, MED: 0.469, HIGH: 0.468 },
    '35_15': { LOW: 0.475, MED: 0.509, HIGH: 0.512 },
    '3_225': { LOW: 0.388, MED: 0.423, HIGH: 0.421 },
    '3_25': { LOW: 0.361, MED: 0.395, HIGH: 0.397 },
    '3_3': { LOW: 0.324, MED: 0.36, HIGH: 0.351 },
  },
  cap3: {
    '3_2': { LOW: 0.415, MED: 0.449, HIGH: 0.45 },
    '3_175': { LOW: 0.438, MED: 0.465, HIGH: 0.476 },
    '35_15': { LOW: 0.474, MED: 0.508, HIGH: 0.524 },
    '3_225': { LOW: 0.39, MED: 0.429, HIGH: 0.426 },
    '3_25': { LOW: 0.353, MED: 0.393, HIGH: 0.409 },
    '3_3': { LOW: 0.309, MED: 0.34, HIGH: 0.348 },
  },
  cap3s: {
    '3_2': { LOW: 0.409, MED: 0.45, HIGH: 0.453 },
    '3_175': { LOW: 0.438, MED: 0.47, HIGH: 0.478 },
    '35_15': { LOW: 0.476, MED: 0.511, HIGH: 0.523 },
    '3_225': { LOW: 0.387, MED: 0.429, HIGH: 0.424 },
    '3_25': { LOW: 0.361, MED: 0.4, HIGH: 0.405 },
    '3_3': { LOW: 0.323, MED: 0.359, HIGH: 0.354 },
  },
};

export interface BrktTierStat {
  won: number;
  trades: number;
  r: number;
  rPerTrade: number;
}

export interface BrktTierBreakdown {
  high: BrktTierStat;
  med: BrktTierStat;
  low: BrktTierStat;
}

export interface BrktRecentTrade {
  symbol: string;
  side: Side;
  won: boolean;
  r: number;
  slPct: number;
  time: number;
  openedAt: number;
  entry: number;
  stopLoss: number;
  takeProfit: number;
  tpPct: number;
  priceR: number;
  fundingR: number;
  decimals: number;
  confidenceScore: number | null;
  confidenceTier: BrktConfidenceTier | null;
  checks: BrktConfidenceChecks | null;
  oiChange12h: number | null;
  takerBuyRatio: number | null;
}

export interface BrktDailyStat {
  day: string;
  r: number;
  won: number;
  lost: number;
}

export interface BrktPeriod {
  from: number;
  won: number;
  trades: number;
  r: number;
  dollars: number;
  risk: number | null;
  avgStopPct: number | null;
  avgHoldMs: number | null;
  losingStreak: number;
  deepestDrop: number;
  curve: { time: number; r: number }[];
  daily: BrktDailyStat[];
  shorts: Count;
  longs: Count;
  volatile: Count;
  spike: Count;
  watched: Count;
  byTier: BrktTierBreakdown;
  recent: BrktRecentTrade[];
}

export interface BrktSummary {
  atrMult: number;
  rr: number;
  breakEven: number;
  minConfidence: BrktMinConfidence;
  /** Null when current Brkt settings differ from the frozen backtest defaults. */
  backtest: number | null;
  /** Cumulative live tier audit across all retained (365d) non-watched closed trades (active + shadow, flat 1x R). */
  allByTier: BrktTierBreakdown;
  day: BrktPeriod;
  week: BrktPeriod;
  month: BrktPeriod;
  /** All retained closed trades (up to 365 days), used for true win-rate range and cumulative audit. */
  all: BrktPeriod;
}

const frozenPresetKey = (s: BrktSettings): BrktPresetKey | null =>
  s.atrLen === 14 &&
  s.minSl === 0.02 &&
  s.maxSl === 0.12 &&
  s.volCoins === 3 &&
  s.spikeCoins === 0 &&
  s.altFilter &&
  s.btcFilter &&
  !s.btcRiseFilter
    ? brktPresetKey(s.atrMult, s.rr)
    : null;

/** Builds brktResults/summary strictly from closed Brkt3 trades (strategyVersion === 3) for the active preset. */
export function summarizeBrkt(trades: BrktTradeRecord[], settings: BrktSettings, now: number): BrktSummary {
  const midnight = startOfDay(now);
  const allClosed = trades.filter(
    (t) =>
      t.closedAt !== null &&
      (t.strategyVersion ?? 1) === BRKT_STRATEGY_VERSION &&
      brktTradeMatchesPreset(t, settings),
  );
  const earliest = allClosed.reduce((min, t) => Math.min(min, t.closedAt!), Infinity);
  const allFrom = Number.isFinite(earliest) ? earliest : now - YEAR;
  const period = (from: number) => periodOf(allClosed, from);
  const preset = frozenPresetKey(settings);
  return {
    atrMult: settings.atrMult,
    rr: settings.rr,
    breakEven: brktBreakEven(settings),
    minConfidence: settings.minConfidence,
    backtest: preset ? BACKTEST_WIN_RATE[brktCapModeOf(settings)][preset][settings.minConfidence] : null,
    allByTier: tierBreakdownOf(allClosed),
    day: period(midnight),
    week: period(now - 7 * DAY),
    month: period(now - 30 * DAY),
    all: period(allFrom),
  };
}

const NON_CONFIDENCE_REJECTS = new Set(['VOL50', 'OI_12H', 'TAKER_52']);

function tierBreakdownOf(closed: BrktTradeRecord[]): BrktTierBreakdown {
  // Include active trades plus pure confidence/Rule-C shadow rejects only; exclude VOL50/OI_12H/TAKER_52 rejects
  // so non-confidence Brkt3 gate filters never contaminate allByTier.high / allByTier.med live tier auditing.
  const scored = closed.filter(
    (t) =>
      t.pick.kind !== 'watched' &&
      t.confidence !== undefined &&
      (!t.shadow || !(t.rejectReasons ?? []).some((r) => NON_CONFIDENCE_REJECTS.has(r))),
  );
  const stat = (tier: BrktConfidenceTier): BrktTierStat => {
    const group = scored.filter((t) => t.confidence!.tier === tier);
    const won = group.filter((t) => t.won).length;
    const totalR = group.reduce((acc, t) => acc + brktNetR(t), 0);
    return {
      won,
      trades: group.length,
      r: totalR,
      rPerTrade: group.length > 0 ? totalR / group.length : 0,
    };
  };
  return {
    high: stat('HIGH'),
    med: stat('MED'),
    low: stat('LOW'),
  };
}

const utcDayKey = (time: number): string => new Date(time).toISOString().slice(0, 10);

function periodOf(allClosed: BrktTradeRecord[], from: number): BrktPeriod {
  const closed = allClosed.filter((t) => t.closedAt! >= from).sort((a, b) => a.closedAt! - b.closedAt!);
  // Active realized trades only (!t.shadow) so changing minConfidence later never rewrites historical performance.
  const active = closed.filter((t) => !t.shadow);
  const listed = active.filter((t) => t.pick.kind !== 'watched');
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
  let holdSum = 0;
  const byDay = new Map<string, BrktDailyStat>();
  const curve = listed.map((t) => {
    const scaledR = brktScaledR(t);
    sum += scaledR;
    dollars += brktNetR(t) * t.risk;
    slSum += t.slPct;
    holdSum += Math.max(0, t.closedAt! - t.openedAt);
    high = Math.max(high, sum);
    deepestDrop = Math.min(deepestDrop, sum - high);
    streak = t.won ? 0 : streak + 1;
    losingStreak = Math.max(losingStreak, streak);
    const day = utcDayKey(t.closedAt!);
    const bucket = byDay.get(day) ?? { day, r: 0, won: 0, lost: 0 };
    bucket.r += scaledR;
    if (t.won) bucket.won += 1;
    else bucket.lost += 1;
    byDay.set(day, bucket);
    return { time: t.closedAt!, r: sum };
  });
  const daily = [...byDay.values()].sort((a, b) => a.day.localeCompare(b.day));
  const baseRisks = new Set(listed.map((t) => Math.round((t.risk / (t.riskMult ?? 1)) * 10_000) / 10_000));
  return {
    from,
    ...count(() => true),
    r: sum,
    dollars,
    risk: baseRisks.size === 1 ? [...baseRisks][0] : null,
    avgStopPct: listed.length > 0 ? slSum / listed.length : null,
    avgHoldMs: listed.length > 0 ? Math.round(holdSum / listed.length) : null,
    losingStreak,
    deepestDrop,
    curve,
    daily,
    shorts: count((t) => t.side === 'SHORT'),
    longs: count((t) => t.side === 'LONG'),
    volatile: count((t) => t.pick.kind === 'volatile'),
    spike: count((t) => t.pick.kind === 'spike'),
    watched: count((t) => t.pick.kind === 'watched', active),
    byTier: tierBreakdownOf(closed),
    recent: listed
      .slice(-RECENT)
      .reverse()
      .map((t) => ({
        symbol: t.symbol,
        side: t.side,
        won: t.won!,
        r: brktScaledR(t),
        slPct: t.slPct,
        time: t.closedAt!,
        openedAt: t.openedAt,
        entry: t.entry,
        stopLoss: t.stopLoss,
        takeProfit: t.takeProfit,
        tpPct: t.tpPct,
        priceR: (t.r ?? 0) * (t.riskMult ?? 1),
        fundingR: t.fundingR * (t.riskMult ?? 1),
        decimals: t.decimals,
        confidenceScore: t.confidence?.score ?? null,
        confidenceTier: t.confidence?.tier ?? null,
        checks: t.confidence?.checks ? { ...t.confidence.checks } : null,
        oiChange12h:
          typeof t.brkt3?.oiChange12h === 'number' && Number.isFinite(t.brkt3.oiChange12h)
            ? Math.round(t.brkt3.oiChange12h * 10_000) / 10_000
            : null,
        takerBuyRatio:
          typeof t.brkt3?.takerBuyRatio === 'number' && Number.isFinite(t.brkt3.takerBuyRatio)
            ? Math.round(t.brkt3.takerBuyRatio * 10_000) / 10_000
            : null,
      })),
  };
}
