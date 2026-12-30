import type { BrktMinConfidence } from '../brkt/confidence.ts';
import { LOCKED_BRKT3_MAX_SL, type BrktCapMode } from '../brkt/settings.ts';
import { brktPresetKey, type BrktPresetKey } from '../brkt/summary.ts';
import { brktBreakEven } from '../brkt/trades.ts';
import type { BotHealthStatus } from './types.ts';

export const BOT_HEALTH_MIN_TRADES = 30;
export const BOT_HEALTH_FAIL_MIN_TRADES = 80;
export const BOT_BLOWUP_24H_R = -5;
export const BOT_BLOWUP_7D_R = -12;
const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const WILSON_Z95 = 1.96;

export interface BotHealthBaseline {
  wins: number;
  trades: number;
  totalR: number;
  maxDd: number;
  breakEven: number;
  /** False for custom non-standard presets where statFail (p0 z-score) must be skipped. */
  hasWrBaseline: boolean;
}

interface RawBaseline {
  wins: number;
  trades: number;
  totalR: number;
  maxDd: number;
}

/** Exact 2022-01-01 to 2026-12-24 Brkt3 3+0 baselines extracted from bundled BK3 binaries. */
const BASELINES: Record<BrktPresetKey, Record<BrktCapMode, Record<BrktMinConfidence, RawBaseline>>> = {
  '3_2': {
    cap5: {
      LOW: { wins: 537, trades: 1297, totalR: 276.82, maxDd: 20.54 },
      MED: { wins: 429, trades: 964, totalR: 304.51, maxDd: 15.47 },
      HIGH: { wins: 242, trades: 545, totalR: 166.54, maxDd: 12.34 },
    },
    cap0: {
      LOW: { wins: 548, trades: 1333, totalR: 273.65, maxDd: 19.54 },
      MED: { wins: 432, trades: 972, totalR: 305.32, maxDd: 15.47 },
      HIGH: { wins: 242, trades: 546, totalR: 165.5, maxDd: 12.34 },
    },
    cap3: {
      LOW: { wins: 454, trades: 1093, totalR: 239.74, maxDd: 20.46 },
      MED: { wins: 384, trades: 855, totalR: 279.2, maxDd: 14.46 },
      HIGH: { wins: 229, trades: 509, totalR: 164.3, maxDd: 12.34 },
    },
    cap3s: {
      LOW: { wins: 499, trades: 1219, totalR: 248.64, maxDd: 20.62 },
      MED: { wins: 408, trades: 906, totalR: 301.22, maxDd: 14.46 },
      HIGH: { wins: 236, trades: 521, totalR: 173.1, maxDd: 12.34 },
    },
  },
  '3_175': {
    cap5: {
      LOW: { wins: 590, trades: 1346, totalR: 246.3, maxDd: 21.42 },
      MED: { wins: 466, trades: 991, totalR: 270.51, maxDd: 13.72 },
      HIGH: { wins: 258, trades: 550, totalR: 144.19, maxDd: 12.55 },
    },
    cap0: {
      LOW: { wins: 597, trades: 1363, totalR: 248.65, maxDd: 20.61 },
      MED: { wins: 467, trades: 996, totalR: 268.14, maxDd: 13.72 },
      HIGH: { wins: 258, trades: 551, totalR: 143.15, maxDd: 12.55 },
    },
    cap3: {
      LOW: { wins: 522, trades: 1193, totalR: 214.59, maxDd: 21.42 },
      MED: { wins: 423, trades: 909, totalR: 234.28, maxDd: 13.72 },
      HIGH: { wins: 247, trades: 519, totalR: 145.53, maxDd: 12.36 },
    },
    cap3s: {
      LOW: { wins: 563, trades: 1286, totalR: 233.92, maxDd: 21.42 },
      MED: { wins: 448, trades: 954, totalR: 259.25, maxDd: 13.72 },
      HIGH: { wins: 254, trades: 531, totalR: 152.61, maxDd: 11.94 },
    },
  },
  '35_15': {
    cap5: {
      LOW: { wins: 654, trades: 1374, totalR: 233.72, maxDd: 17.36 },
      MED: { wins: 504, trades: 988, totalR: 255.44, maxDd: 11.94 },
      HIGH: { wins: 249, trades: 485, totalR: 124.69, maxDd: 13.54 },
    },
    cap0: {
      LOW: { wins: 664, trades: 1397, totalR: 235.27, maxDd: 17.98 },
      MED: { wins: 506, trades: 994, totalR: 254.3, maxDd: 11.94 },
      HIGH: { wins: 249, trades: 486, totalR: 123.65, maxDd: 13.54 },
    },
    cap3: {
      LOW: { wins: 575, trades: 1213, totalR: 201.49, maxDd: 19.82 },
      MED: { wins: 455, trades: 896, totalR: 224.59, maxDd: 12.63 },
      HIGH: { wins: 239, trades: 456, totalR: 129.28, maxDd: 12.74 },
    },
    cap3s: {
      LOW: { wins: 627, trades: 1318, totalR: 224.8, maxDd: 17.55 },
      MED: { wins: 483, trades: 946, totalR: 245.67, maxDd: 12.63 },
      HIGH: { wins: 246, trades: 470, totalR: 132.47, maxDd: 12.52 },
    },
  },
  '3_225': {
    cap5: {
      LOW: { wins: 488, trades: 1256, totalR: 289.63, maxDd: 21.2 },
      MED: { wins: 400, trades: 943, totalR: 337.17, maxDd: 15.47 },
      HIGH: { wins: 227, trades: 536, totalR: 186.76, maxDd: 14.36 },
    },
    cap0: {
      LOW: { wins: 507, trades: 1307, totalR: 300.38, maxDd: 19.91 },
      MED: { wins: 404, trades: 955, totalR: 337.87, maxDd: 15.47 },
      HIGH: { wins: 227, trades: 539, totalR: 183.67, maxDd: 14.36 },
    },
    cap3: {
      LOW: { wins: 402, trades: 1031, totalR: 243.92, maxDd: 21.01 },
      MED: { wins: 351, trades: 818, totalR: 303.52, maxDd: 14.46 },
      HIGH: { wins: 209, trades: 491, totalR: 173.96, maxDd: 15.67 },
    },
    cap3s: {
      LOW: { wins: 450, trades: 1162, totalR: 268.72, maxDd: 23.72 },
      MED: { wins: 377, trades: 879, totalR: 328.41, maxDd: 16.37 },
      HIGH: { wins: 214, trades: 505, totalR: 176.02, maxDd: 14.66 },
    },
  },
  '3_25': {
    cap5: {
      LOW: { wins: 441, trades: 1207, totalR: 298.71, maxDd: 33.48 },
      MED: { wins: 364, trades: 912, totalR: 342.47, maxDd: 16.76 },
      HIGH: { wins: 210, trades: 524, totalR: 196.45, maxDd: 16.76 },
    },
    cap0: {
      LOW: { wins: 463, trades: 1284, totalR: 299.37, maxDd: 26.75 },
      MED: { wins: 370, trades: 937, totalR: 338.5, maxDd: 19.01 },
      HIGH: { wins: 210, trades: 529, totalR: 191.36, maxDd: 17.77 },
    },
    cap3: {
      LOW: { wins: 341, trades: 967, totalR: 196.45, maxDd: 24.63 },
      MED: { wins: 302, trades: 768, totalR: 271.43, maxDd: 15.53 },
      HIGH: { wins: 193, trades: 472, totalR: 189.66, maxDd: 13.87 },
    },
    cap3s: {
      LOW: { wins: 404, trades: 1118, totalR: 266.14, maxDd: 25.29 },
      MED: { wins: 338, trades: 844, totalR: 322.82, maxDd: 16.35 },
      HIGH: { wins: 199, trades: 491, totalR: 191.3, maxDd: 13.85 },
    },
  },
  '3_3': {
    cap5: {
      LOW: { wins: 355, trades: 1100, totalR: 282.66, maxDd: 32.83 },
      MED: { wins: 315, trades: 862, totalR: 380.55, maxDd: 19.82 },
      HIGH: { wins: 181, trades: 507, totalR: 203.12, maxDd: 15.35 },
    },
    cap0: {
      LOW: { wins: 402, trades: 1242, totalR: 327.26, maxDd: 27.99 },
      MED: { wins: 328, trades: 911, totalR: 382.74, maxDd: 19.82 },
      HIGH: { wins: 182, trades: 518, totalR: 195.84, maxDd: 15.35 },
    },
    cap3: {
      LOW: { wins: 247, trades: 799, totalR: 160.75, maxDd: 22.27 },
      MED: { wins: 234, trades: 688, totalR: 231.99, maxDd: 19.54 },
      HIGH: { wins: 152, trades: 437, totalR: 157.28, maxDd: 12.34 },
    },
    cap3s: {
      LOW: { wins: 323, trades: 1001, totalR: 264.88, maxDd: 25.63 },
      MED: { wins: 280, trades: 779, totalR: 326.13, maxDd: 16.42 },
      HIGH: { wins: 163, trades: 461, totalR: 177.11, maxDd: 13.34 },
    },
  },
};

export const CUSTOM_PRESET_FALLBACK_MAX_DD = 14.46;

/** Resolves exact 5y baseline for standard Brkt3 presets, or DD-only fallback for custom presets. */
export function resolveBotHealthBaseline(input: {
  atrMult: number;
  rr: number;
  capMode: BrktCapMode;
  minConfidence: BrktMinConfidence;
  volCoins: number;
  spikeCoins: number;
}): BotHealthBaseline {
  const key = brktPresetKey(input.atrMult, input.rr);
  const breakEven = brktBreakEven({ minSl: 0.02, maxSl: LOCKED_BRKT3_MAX_SL, rr: input.rr });
  if (key && input.volCoins === 3 && input.spikeCoins === 0) {
    const raw = BASELINES[key][input.capMode][input.minConfidence];
    return { ...raw, breakEven, hasWrBaseline: true };
  }
  return {
    wins: 0,
    trades: 0,
    totalR: 0,
    maxDd: CUSTOM_PRESET_FALLBACK_MAX_DD,
    breakEven,
    hasWrBaseline: false,
  };
}

/** Standard normal CDF (Abramowitz & Stegun 7.1.26, exact parity with Android StrategyHealth.kt). */
export function normalCdf(z: number): number {
  if (Number.isNaN(z)) return 0.5;
  if (z <= -8) return 0;
  if (z >= 8) return 1;
  const x = Math.abs(z) / Math.SQRT2;
  const t = 1 / (1 + 0.3275911 * x);
  const poly =
    t * (0.254829592 + t * (-0.284496736 + t * (1.421413741 + t * (-1.453152027 + t * 1.061405429))));
  const erf = 1 - poly * Math.exp(-x * x);
  return z >= 0 ? 0.5 * (1 + erf) : 0.5 * (1 - erf);
}

/** 95% Wilson score interval (exact parity with Android BrktModels.kt wilson95). */
export function wilson95(won: number, trades: number): { low: number; high: number } {
  if (trades <= 0) return { low: 0, high: 1 };
  const n = trades;
  const p = Math.min(Math.max(won, 0), trades) / n;
  const z2 = WILSON_Z95 * WILSON_Z95;
  const denom = 1 + z2 / n;
  const center = (p + z2 / (2 * n)) / denom;
  const half = (WILSON_Z95 * Math.sqrt((p * (1 - p)) / n + z2 / (4 * n * n))) / denom;
  return { low: Math.max(0, center - half), high: Math.min(1, center + half) };
}

export interface HealthTradeSample {
  closedAt: number;
  won: boolean;
  netR: number;
  fundingR: number;
}

export interface BotHealthEvaluation {
  status: BotHealthStatus;
  trades: number;
  wins: number;
  winRate: number;
  netR: number;
  avgFundingR: number;
  windowDd: number;
  ddRatio: number;
  pValue: number | null;
  wilsonHigh: number;
  ddFail: boolean;
  statFail: boolean;
  reason: string | null;
}

/** Evaluates StrategyHealth parity rules on chronologically ordered closed trades. */
export function evaluateHealthStream(
  trades: readonly HealthTradeSample[],
  baseline: BotHealthBaseline,
): BotHealthEvaluation {
  const ordered = [...trades].sort((a, b) => a.closedAt - b.closedAt);
  const n = ordered.length;
  let wins = 0;
  let eq = 0;
  let peak = 0;
  let windowDd = 0;
  let fundingSum = 0;
  for (const tr of ordered) {
    if (tr.won) wins++;
    eq += tr.netR;
    fundingSum += tr.fundingR;
    if (eq > peak) peak = eq;
    if (peak - eq > windowDd) windowDd = peak - eq;
  }

  const pHat = n > 0 ? wins / n : 0;
  const avgFundingR = n > 0 ? fundingSum / n : 0;
  const ddRatio = baseline.maxDd > 1e-9 ? windowDd / baseline.maxDd : 0;

  let pValue: number | null = null;
  if (baseline.hasWrBaseline && baseline.trades > 0 && n >= BOT_HEALTH_MIN_TRADES) {
    const p0 = Math.min(0.99, Math.max(0.01, baseline.wins / baseline.trades));
    const se = Math.sqrt((p0 * (1 - p0)) / n);
    if (se > 0) pValue = normalCdf((pHat - p0) / se);
  }
  const wilsonHigh = wilson95(wins, n).high;
  const fundingDragWarn = n >= BOT_HEALTH_MIN_TRADES && avgFundingR <= -0.06;

  const statFail =
    baseline.hasWrBaseline &&
    n >= BOT_HEALTH_FAIL_MIN_TRADES &&
    pValue !== null &&
    pValue < 0.01 &&
    wilsonHigh < baseline.breakEven;
  const ddFail = ddRatio >= 1.5;
  const statWatch = pValue !== null && pValue < 0.05;
  const ddWatch = ddRatio >= 1.0;

  let status: BotHealthStatus = 'NORMAL';
  let reason: string | null = null;
  if (ddFail || statFail) {
    status = 'FAILING';
    reason =
      ddFail && statFail
        ? `DD ${windowDd.toFixed(1)}R (>= 1.5x max) and win rate below break-even`
        : statFail
          ? `Win rate 95% upper ${(wilsonHigh * 100).toFixed(1)}% dropped below ${(baseline.breakEven * 100).toFixed(1)}% BE`
          : `Drawdown ${windowDd.toFixed(1)}R exceeded 1.5x max (${baseline.maxDd.toFixed(1)}R)`;
  } else if (ddWatch) {
    status = 'WATCH';
    reason = `Drawdown ${windowDd.toFixed(1)}R reached ${ddRatio.toFixed(2)}x 5y max`;
  } else if (n < BOT_HEALTH_MIN_TRADES) {
    status = 'TOO_EARLY';
  } else if (statWatch || fundingDragWarn) {
    status = 'WATCH';
    reason = fundingDragWarn
      ? `Funding drag ${avgFundingR.toFixed(2)}R/trade`
      : `Win rate slipped below 5th percentile`;
  }

  return {
    status,
    trades: n,
    wins,
    winRate: pHat,
    netR: eq,
    avgFundingR,
    windowDd,
    ddRatio,
    pValue,
    wilsonHigh,
    ddFail,
    statFail,
    reason,
  };
}

export interface DualHealthLockResult {
  shouldLock: boolean;
  status: BotHealthStatus;
  triggerSource: 'BOT' | 'PAPER' | null;
  reason: string | null;
  botEval: BotHealthEvaluation;
  paperEval: BotHealthEvaluation | null;
}

const STATUS_RANK: Record<BotHealthStatus, number> = {
  TOO_EARLY: 0,
  NORMAL: 1,
  WATCH: 2,
  FAILING: 3,
};

/** Evaluates Layer 1 StrategyHealth lock on Active Bot OR synced Paper, respecting unlock watermarks. */
export function evaluateBotHealthLock(input: {
  lockEnabled: boolean;
  syncStrategy: boolean;
  botTrades: readonly HealthTradeSample[];
  paperForwardTrades: readonly HealthTradeSample[];
  baseline: BotHealthBaseline;
  dismissedBotTrades?: number;
  dismissedPaperTrades?: number;
  dismissedBotClosedAt?: number;
  dismissedPaperClosedAt?: number;
}): DualHealthLockResult {
  const botEval = evaluateHealthStream(input.botTrades, input.baseline);
  const paperEval = input.syncStrategy
    ? evaluateHealthStream(input.paperForwardTrades, input.baseline)
    : null;

  const status: BotHealthStatus =
    paperEval && STATUS_RANK[paperEval.status] > STATUS_RANK[botEval.status]
      ? paperEval.status
      : botEval.status;

  if (!input.lockEnabled) {
    return { shouldLock: false, status, triggerSource: null, reason: null, botEval, paperEval };
  }

  const latestClosedAt = (trades: readonly HealthTradeSample[]): number =>
    trades.reduce((max, t) => Math.max(max, t.closedAt), 0);

  const botFresh =
    input.dismissedBotClosedAt !== undefined
      ? latestClosedAt(input.botTrades) > input.dismissedBotClosedAt
      : input.botTrades.length > (input.dismissedBotTrades ?? 0);
  if (botEval.status === 'FAILING' && botFresh) {
    return {
      shouldLock: true,
      status: 'FAILING',
      triggerSource: 'BOT',
      reason: `Bot health Failing: ${botEval.reason}`,
      botEval,
      paperEval,
    };
  }

  const paperFresh =
    input.dismissedPaperClosedAt !== undefined
      ? latestClosedAt(input.paperForwardTrades) > input.dismissedPaperClosedAt
      : input.paperForwardTrades.length > (input.dismissedPaperTrades ?? 0);
  if (paperEval && paperEval.status === 'FAILING' && paperFresh) {
    return {
      shouldLock: true,
      status: 'FAILING',
      triggerSource: 'PAPER',
      reason: `Brkt3 forward health Failing: ${paperEval.reason}`,
      botEval,
      paperEval,
    };
  }

  return { shouldLock: false, status, triggerSource: null, reason: null, botEval, paperEval };
}

export interface BlowupTradeSample {
  closedAt: number;
  tradeR: number;
  netUsdt: number;
  plannedRiskUsdt: number;
}

export interface BlowupLockResult {
  shouldLock: boolean;
  window: '24H' | '7D' | null;
  loss24hR: number;
  loss7dR: number;
  reason: string | null;
}

/**
 * Evaluates Layer 2 catastrophic blowup fuse (-5R / 24h, -12R / 7d) after blowupLockDismissedAt.
 * Compares both sum(tradeR) and sum(netUsdt / plannedRiskUsdt) so 10x sizing bugs trip immediately.
 */
export function evaluateBlowupLock(input: {
  trades: readonly BlowupTradeSample[];
  now: number;
  dismissedAt?: number;
}): BlowupLockResult {
  const dismissedAt = input.dismissedAt ?? 0;
  const cut24h = Math.max(input.now - DAY, dismissedAt);
  const cut7d = Math.max(input.now - 7 * DAY, dismissedAt);

  let tradeR24 = 0;
  let plannedR24 = 0;
  let tradeR7 = 0;
  let plannedR7 = 0;

  for (const tr of input.trades) {
    if (tr.closedAt <= dismissedAt || tr.closedAt > input.now) continue;
    const plannedR = tr.plannedRiskUsdt > 1e-9 ? tr.netUsdt / tr.plannedRiskUsdt : tr.tradeR;
    if (tr.closedAt >= cut7d) {
      tradeR7 += tr.tradeR;
      plannedR7 += plannedR;
    }
    if (tr.closedAt >= cut24h) {
      tradeR24 += tr.tradeR;
      plannedR24 += plannedR;
    }
  }

  const loss24hR = Math.min(tradeR24, plannedR24);
  const loss7dR = Math.min(tradeR7, plannedR7);

  if (loss24hR <= BOT_BLOWUP_24H_R) {
    return {
      shouldLock: true,
      window: '24H',
      loss24hR,
      loss7dR,
      reason: `24h realized loss hit ${loss24hR.toFixed(2)}R (limit ${BOT_BLOWUP_24H_R}R)`,
    };
  }
  if (loss7dR <= BOT_BLOWUP_7D_R) {
    return {
      shouldLock: true,
      window: '7D',
      loss24hR,
      loss7dR,
      reason: `7d realized loss hit ${loss7dR.toFixed(2)}R (limit ${BOT_BLOWUP_7D_R}R)`,
    };
  }
  return { shouldLock: false, window: null, loss24hR, loss7dR, reason: null };
}
