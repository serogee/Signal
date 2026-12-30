import { fetchRange } from '../binance/candle-cache.ts';
import {
  fetchBrktMetricsForSignalBars,
  fetchCandles,
  fetchFundingRates,
  fetchLongShortForSignalBars,
  fetchSymbols,
  pool,
  waitForBackgroundRoom,
  type BrktSignalMetrics,
  type FundingRate,
} from '../binance/client.ts';
import { priceRules } from '../price.ts';
import { ALTCOINS, MARKET_DAYS, readMarket, type Market } from '../scan/market.ts';
import {
  COIN_DAYS,
  isPerpetualCoin,
  pickCoins,
  scanCoin,
  startOfDay,
  type ScannedCoin,
  type SymbolInfo,
} from '../scan/pick-coins.ts';
import type { Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';
import {
  encodeBrktChecksMask,
  meetsBrkt3Confidence,
  scoreBrktConfidence,
  type BrktConfidenceTier,
  type BrktMinConfidence,
} from './confidence.ts';
import {
  BRKT_CAP_MODES,
  DEFAULT_BRKT_SETTINGS,
  brktCapLimits,
  type BrktCapMode,
  type BrktSettings,
} from './settings.ts';
import {
  BRKT3_MIN_VOLUME_USD,
  BRKT3_OI_LOOKBACK_HOURS,
  checkOpenTradeExit,
  evaluateBrktBar,
  passesContractOiGate,
  passesTakerFlowGate,
  smaAtr,
} from './strategy.ts';
import type { BrktDailyStat, BrktPresetKey } from './summary.ts';
import { brktFundingR, brktResultOf } from './trades.ts';

const HOUR = 3_600_000;
const DAY = 86_400_000;
const DAILY_SETTLE_DELAY = 30_000;
const WARMUP_HOURS = 48 * HOUR;
const MAX_DAYS_PER_PASS = 90;
const FINE = priceRules('0.00000001');

/** Last completed UTC day baked into the static 2022 to 2026-12-24 bundled Brkt3 binaries. */
export const BACKTEST_STATIC_END_DAY = Date.UTC(2026, 11, 24);

/** Bumped whenever the bundled static baseline or delta schema changes so older checkpoints re-seed cleanly. */
export const BACKTEST_SEED_VERSION = 8;

const PRESET_SPECS: readonly { key: BrktPresetKey; atrMult: number; rr: number }[] = [
  { key: '3_2', atrMult: 3, rr: 2 },
  { key: '3_175', atrMult: 3, rr: 1.75 },
  { key: '35_15', atrMult: 3.5, rr: 1.5 },
  { key: '3_225', atrMult: 3, rr: 2.25 },
  { key: '3_25', atrMult: 3, rr: 2.5 },
  { key: '3_3', atrMult: 3, rr: 3 },
];

const TIERS: readonly BrktMinConfidence[] = ['LOW', 'MED', 'HIGH'];

export interface BrktBacktestOpenTrade {
  symbol: string;
  side: Side;
  openedAt: number;
  entry: number;
  stopLoss: number;
  takeProfit: number;
  slPct: number;
  tpPct: number;
  tier: BrktConfidenceTier;
  score?: number;
  checksMask?: number;
  oiChange12h?: number | null;
  takerBuyRatio?: number | null;
}

export interface BrktBacktestPending {
  symbol: string;
  side: Side;
  slPct: number;
  tpPct: number;
  tier: BrktConfidenceTier;
  score?: number;
  checksMask?: number;
  oiChange12h?: number | null;
  takerBuyRatio?: number | null;
}

export interface BrktBacktestClosedTrade {
  symbol: string;
  side: Side;
  openedAt: number;
  closedAt: number;
  entry: number;
  slPct: number;
  tpPct: number;
  score: number;
  tier: BrktConfidenceTier;
  checksMask: number;
  priceR: number;
  fundingR: number;
  netR: number;
  won: boolean;
  oiChange12h?: number | null;
  takerBuyRatio?: number | null;
}

export interface BrktBacktestBookMemory {
  equity: number;
  peak: number;
  maxDd: number;
  open: Record<string, BrktBacktestOpenTrade>;
  pending: BrktBacktestPending[];
  days: BrktDailyStat[];
  trades?: BrktBacktestClosedTrade[];
}

/** Server-only checkpoint persisted in memory/brktBacktest. */
export interface BrktBacktestMemory {
  /** Seed schema version so refreshing the bundled baseline cleanly re-seeds older checkpoints. */
  version?: number;
  /** Start-of-day UTC ms of the latest completed UTC day stepped into this state. */
  lastDay: number;
  books: Record<BrktPresetKey, Record<BrktMinConfidence, BrktBacktestBookMemory>>;
}

export interface BrktBacktestTierDelta {
  maxDd: number;
  days: BrktDailyStat[];
  trades: BrktBacktestClosedTrade[];
}

export interface BrktBacktestPresetDelta {
  low: BrktBacktestTierDelta;
  med: BrktBacktestTierDelta;
  high: BrktBacktestTierDelta;
}

/** Compact delta document written to brktResults/backtestDelta and merged by the Android app. */
export interface BrktBacktestDeltaDocument {
  /** YYYY-MM-DD UTC date of the latest completed day included in this delta. */
  throughDate: string;
  updatedAt: number;
  presets: Record<BrktPresetKey, BrktBacktestPresetDelta>;
}

export interface BacktestDataSource {
  fetchDaily(symbol: string, limit: number): Promise<Candle[]>;
  fetchHourly(symbol: string, startTime: number, endTime: number): Promise<Candle[]>;
  fetchFunding(symbol: string, startTime: number, endTime: number): Promise<FundingRate[]>;
  /** Returns both L/S ratios (at t) and Contract OI (at t and t - 12h) keyed by signal bar open time. */
  fetchMetrics?(symbol: string, barOpenTimes: number[], now: number): Promise<BrktSignalMetrics>;
  /** Legacy L/S-only hook retained for compatibility with older mocks. */
  fetchLongShort?(symbol: string, barOpenTimes: number[], now: number): Promise<Map<number, number>>;
  /** Optional full exchangeInfo lookup so multi-day catch-up includes coins delisted during the window. */
  fetchAllSymbols?(): Promise<SymbolInfo[]>;
}

const DEFAULT_SOURCE: BacktestDataSource = {
  async fetchDaily(symbol, limit) {
    await waitForBackgroundRoom();
    return fetchCandles({ symbol, interval: '1d', limit });
  },
  async fetchHourly(symbol, startTime, endTime) {
    await waitForBackgroundRoom();
    return fetchRange(symbol, '1h', startTime, endTime);
  },
  async fetchFunding(symbol, startTime, endTime) {
    await waitForBackgroundRoom();
    return fetchFundingRates(symbol, startTime, endTime);
  },
  async fetchMetrics(symbol, barOpenTimes, now) {
    return fetchBrktMetricsForSignalBars(symbol, barOpenTimes, now);
  },
  async fetchLongShort(symbol, barOpenTimes, now) {
    return fetchLongShortForSignalBars(symbol, barOpenTimes, now);
  },
  async fetchAllSymbols() {
    await waitForBackgroundRoom();
    return fetchSymbols();
  },
};

export const utcDayKey = (time: number): string => new Date(time).toISOString().slice(0, 10);

const round2 = (value: number): number => Math.round(value * 100) / 100;
const round3 = (value: number): number => Math.round(value * 1_000) / 1_000;
const round4 = (value: number): number => Math.round(value * 10_000) / 10_000;
const round6 = (value: number): number => Math.round(value * 1_000_000) / 1_000_000;

const notusdtCarry = (rr: number): BrktBacktestOpenTrade => {
  const entry = 0.000283;
  const slPct = 0.12;
  const tpPct = slPct * rr;
  return {
    symbol: 'NOTUSDT',
    side: 'SHORT',
    openedAt: 1_797_573_600_000,
    entry,
    stopLoss: entry * (1 + slPct),
    takeProfit: entry * (1 - tpPct),
    slPct,
    tpPct,
    tier: 'LOW',
    score: 2,
    checksMask: 9,
    oiChange12h: 0.0338,
    takerBuyRatio: 0.453,
  };
};

const atusdtCarry = (rr: number): BrktBacktestOpenTrade => {
  const entry = 0.05764;
  const slPct = 0.12;
  const tpPct = slPct * rr;
  return {
    symbol: 'ATUSDT',
    side: 'SHORT',
    openedAt: 1_797_235_200_000,
    entry,
    stopLoss: entry * (1 + slPct),
    takeProfit: entry * (1 - tpPct),
    slPct,
    tpPct,
    tier: 'HIGH',
    score: 4,
    checksMask: 27,
    oiChange12h: 0.0564,
    takerBuyRatio: 0.4519,
  };
};

const makeBook = (
  equity: number,
  peak: number,
  maxDd: number,
  open: readonly BrktBacktestOpenTrade[] = [],
  pending: readonly BrktBacktestPending[] = [],
): BrktBacktestBookMemory => ({
  equity,
  peak,
  maxDd,
  open: Object.fromEntries(open.map((trade) => [trade.symbol, { ...trade }])),
  pending: pending.map((item) => ({ ...item })),
  days: [],
  trades: [],
});

/** Exact verified end-of-day 2026-12-24 state matching the full 2022 to 2026-12-24 Brkt3 binaries for each cap mode. */
export function initialBrktBacktestMemory(capMode: BrktCapMode = 'cap5'): BrktBacktestMemory {
  const booksByCap: Record<BrktCapMode, BrktBacktestMemory['books']> = {
    cap5: {
      '3_2': {
        LOW: makeBook(276.8198, 278.9692, 20.5376, [notusdtCarry(2)]),
        MED: makeBook(304.5119, 306.6613, 15.4718),
        HIGH: makeBook(166.543, 166.543, 12.3369),
      },
      '3_175': {
        LOW: makeBook(246.2966, 248.4459, 21.415, [notusdtCarry(1.75)]),
        MED: makeBook(270.5088, 272.6582, 13.7188),
        HIGH: makeBook(144.1927, 144.1927, 12.5486),
      },
      '35_15': {
        LOW: makeBook(233.7242, 235.8735, 17.3553, [notusdtCarry(1.5)]),
        MED: makeBook(255.4402, 257.5896, 11.9378),
        HIGH: makeBook(124.6863, 124.6863, 13.5409),
      },
      '3_225': {
        LOW: makeBook(289.6277, 290.7576, 21.2027, [notusdtCarry(2.25)]),
        MED: makeBook(337.1695, 338.2993, 15.4718),
        HIGH: makeBook(186.7601, 186.7601, 14.3602),
      },
      '3_25': {
        LOW: makeBook(298.7079, 300.8573, 33.477, [atusdtCarry(2.5), notusdtCarry(2.5)]),
        MED: makeBook(342.4699, 344.6192, 16.7567, [atusdtCarry(2.5)]),
        HIGH: makeBook(196.452, 196.452, 16.7558, [atusdtCarry(2.5)]),
      },
      '3_3': {
        LOW: makeBook(282.6642, 284.817, 32.8333, [atusdtCarry(3), notusdtCarry(3)]),
        MED: makeBook(380.5546, 382.7039, 19.8177, [atusdtCarry(3)]),
        HIGH: makeBook(203.1172, 203.1172, 15.3533, [atusdtCarry(3)]),
      },
    },
    cap0: {
      '3_2': {
        LOW: makeBook(273.6503, 275.7997, 19.5369, [notusdtCarry(2)]),
        MED: makeBook(305.3189, 307.4683, 15.4718),
        HIGH: makeBook(165.5049, 165.5049, 12.3369),
      },
      '3_175': {
        LOW: makeBook(248.6508, 250.8002, 20.6136, [notusdtCarry(1.75)]),
        MED: makeBook(268.1438, 270.2932, 13.7188),
        HIGH: makeBook(143.1546, 143.1546, 12.5486),
      },
      '35_15': {
        LOW: makeBook(235.2663, 237.4156, 17.9803, [notusdtCarry(1.5)]),
        MED: makeBook(254.3022, 256.4516, 11.9378),
        HIGH: makeBook(123.6527, 123.6527, 13.5409),
      },
      '3_225': {
        LOW: makeBook(300.379, 301.5088, 19.9135, [notusdtCarry(2.25)]),
        MED: makeBook(337.8663, 338.9962, 15.4718),
        HIGH: makeBook(183.6699, 183.6699, 14.3602),
      },
      '3_25': {
        LOW: makeBook(299.3687, 301.5181, 26.7489, [atusdtCarry(2.5), notusdtCarry(2.5)]),
        MED: makeBook(338.4984, 340.6477, 19.0094, [atusdtCarry(2.5)]),
        HIGH: makeBook(191.3575, 191.3575, 17.7747, [atusdtCarry(2.5)]),
      },
      '3_3': {
        LOW: makeBook(327.2649, 329.4177, 27.9858, [atusdtCarry(3), notusdtCarry(3)]),
        MED: makeBook(382.7369, 384.8862, 19.8177, [atusdtCarry(3)]),
        HIGH: makeBook(195.8416, 195.8416, 15.3533, [atusdtCarry(3)]),
      },
    },
    cap3: {
      '3_2': {
        LOW: makeBook(239.7368, 241.8861, 20.4572, [notusdtCarry(2)]),
        MED: makeBook(279.1951, 281.3445, 14.4582),
        HIGH: makeBook(164.3003, 164.3003, 12.3369),
      },
      '3_175': {
        LOW: makeBook(214.589, 216.7383, 21.415, [notusdtCarry(1.75)]),
        MED: makeBook(234.2784, 236.4278, 13.7188),
        HIGH: makeBook(145.5269, 145.5269, 12.3587),
      },
      '35_15': {
        LOW: makeBook(201.4877, 203.6371, 19.8206, [notusdtCarry(1.5)]),
        MED: makeBook(224.5938, 226.7432, 12.635),
        HIGH: makeBook(129.2795, 129.2795, 12.7443),
      },
      '3_225': {
        LOW: makeBook(243.9221, 245.052, 21.0068, [notusdtCarry(2.25)]),
        MED: makeBook(303.5199, 304.6498, 14.4582),
        HIGH: makeBook(173.9632, 173.9632, 15.667),
      },
      '3_25': {
        LOW: makeBook(196.4509, 198.6002, 24.6345, [atusdtCarry(2.5), notusdtCarry(2.5)]),
        MED: makeBook(271.433, 273.5823, 15.5319, [atusdtCarry(2.5)]),
        HIGH: makeBook(189.6557, 189.6557, 13.8654, [atusdtCarry(2.5)]),
      },
      '3_3': {
        LOW: makeBook(160.7532, 161.7761, 22.2749, [atusdtCarry(3), notusdtCarry(3)]),
        MED: makeBook(231.9851, 234.1344, 19.5389, [atusdtCarry(3)]),
        HIGH: makeBook(157.2786, 157.2786, 12.3368, [atusdtCarry(3)]),
      },
    },
    cap3s: {
      '3_2': {
        LOW: makeBook(248.6384, 250.7877, 20.6211, [notusdtCarry(2)]),
        MED: makeBook(301.2217, 303.371, 14.4582),
        HIGH: makeBook(173.0955, 173.0955, 12.3369),
      },
      '3_175': {
        LOW: makeBook(233.9169, 236.0662, 21.415, [notusdtCarry(1.75)]),
        MED: makeBook(259.2468, 261.3962, 13.7188),
        HIGH: makeBook(152.608, 152.608, 11.9373),
      },
      '35_15': {
        LOW: makeBook(224.7972, 226.9466, 17.5496, [notusdtCarry(1.5)]),
        MED: makeBook(245.6679, 247.8172, 12.635),
        HIGH: makeBook(132.4709, 132.4709, 12.5233),
      },
      '3_225': {
        LOW: makeBook(268.7225, 269.8524, 23.7208, [notusdtCarry(2.25)]),
        MED: makeBook(328.4119, 329.5417, 16.3681),
        HIGH: makeBook(176.0152, 176.0152, 14.6577),
      },
      '3_25': {
        LOW: makeBook(266.1358, 268.2852, 25.2895, [atusdtCarry(2.5), notusdtCarry(2.5)]),
        MED: makeBook(322.8174, 324.9667, 16.3474, [atusdtCarry(2.5)]),
        HIGH: makeBook(191.3032, 191.3032, 13.8464, [atusdtCarry(2.5)]),
      },
      '3_3': {
        LOW: makeBook(264.8795, 267.0322, 25.631, [atusdtCarry(3), notusdtCarry(3)]),
        MED: makeBook(326.126, 328.2753, 16.4215, [atusdtCarry(3)]),
        HIGH: makeBook(177.1068, 177.1068, 13.3378, [atusdtCarry(3)]),
      },
    },
  };
  return {
    version: BACKTEST_SEED_VERSION,
    lastDay: BACKTEST_STATIC_END_DAY,
    books: booksByCap[capMode],
  };
}

export type BrktBacktestAllMemories = Record<BrktCapMode, BrktBacktestMemory>;
export type BrktBacktestAllDeltas = Record<BrktCapMode, BrktBacktestDeltaDocument>;

export function initialBrktBacktestMemories(): BrktBacktestAllMemories {
  return {
    cap5: initialBrktBacktestMemory('cap5'),
    cap0: initialBrktBacktestMemory('cap0'),
    cap3: initialBrktBacktestMemory('cap3'),
    cap3s: initialBrktBacktestMemory('cap3s'),
  };
}

const cloneMemory = (memory: BrktBacktestMemory): BrktBacktestMemory =>
  JSON.parse(JSON.stringify(memory)) as BrktBacktestMemory;

export function buildBacktestDelta(memory: BrktBacktestMemory, updatedAt: number): BrktBacktestDeltaDocument {
  const tierDelta = (book: BrktBacktestBookMemory): BrktBacktestTierDelta => ({
    maxDd: round2(book.maxDd),
    days: book.days.map((d) => ({ day: d.day, r: round2(d.r), won: d.won, lost: d.lost })),
    trades: (book.trades ?? []).map((t) => ({
      symbol: t.symbol,
      side: t.side,
      openedAt: t.openedAt,
      closedAt: t.closedAt,
      entry: t.entry,
      slPct: round6(t.slPct),
      tpPct: round6(t.tpPct),
      score: t.score,
      tier: t.tier,
      checksMask: t.checksMask,
      priceR: round3(t.priceR),
      fundingR: round3(t.fundingR),
      netR: round3(t.netR),
      won: t.won,
      oiChange12h:
        typeof t.oiChange12h === 'number' && Number.isFinite(t.oiChange12h) ? round4(t.oiChange12h) : null,
      takerBuyRatio:
        typeof t.takerBuyRatio === 'number' && Number.isFinite(t.takerBuyRatio)
          ? round4(t.takerBuyRatio)
          : null,
    })),
  });
  const presets = Object.fromEntries(
    PRESET_SPECS.map(({ key }) => [
      key,
      {
        low: tierDelta(memory.books[key].LOW),
        med: tierDelta(memory.books[key].MED),
        high: tierDelta(memory.books[key].HIGH),
      },
    ]),
  ) as Record<BrktPresetKey, BrktBacktestPresetDelta>;
  return {
    throughDate: utcDayKey(memory.lastDay),
    updatedAt,
    presets,
  };
}

interface DayPlan {
  day: number;
  market: Market;
  picks: { symbol: string; rank: number; volume: number; prevHigh: number; prevLow: number }[];
}

interface HourlySeries {
  status: 'ok' | 'empty' | 'error';
  candles: Candle[];
  atr: number[];
  indexByTime: Map<number, number>;
  lastNonZeroTime: number;
  lsByBarTime: Map<number, number>;
  oiByBarTime: Map<number, number>;
}

const isSingleMemory = (
  value: BrktBacktestMemory | Partial<BrktBacktestAllMemories> | null,
): value is BrktBacktestMemory => value !== null && 'books' in value && typeof value.lastDay === 'number';

const cloneAllMemories = (memories: BrktBacktestAllMemories): BrktBacktestAllMemories => ({
  cap5: cloneMemory(memories.cap5),
  cap0: cloneMemory(memories.cap0),
  cap3: cloneMemory(memories.cap3),
  cap3s: cloneMemory(memories.cap3s),
});

/**
 * Steps 72 flat-1x Brkt3 (3+0, R24, V50, Rule C, CTOI12M5, Taker52) shadow backtest books
 * (4 cap modes x 6 presets x Low+/Med+/High) through completed UTC days after 2026-12-24
 * using a single shared daily Binance fetch pass.
 */
export class BrktBacktestSync {
  private memories: BrktBacktestAllMemories;
  private readonly source: BacktestDataSource;

  constructor(
    saved: BrktBacktestMemory | Partial<BrktBacktestAllMemories> | null = null,
    source: BacktestDataSource = DEFAULT_SOURCE,
  ) {
    const byCap: Partial<BrktBacktestAllMemories> = isSingleMemory(saved) ? { cap5: saved } : (saved ?? {});
    this.memories = {
      cap5:
        byCap.cap5 && byCap.cap5.version === BACKTEST_SEED_VERSION
          ? cloneMemory(byCap.cap5)
          : initialBrktBacktestMemory('cap5'),
      cap0:
        byCap.cap0 && byCap.cap0.version === BACKTEST_SEED_VERSION
          ? cloneMemory(byCap.cap0)
          : initialBrktBacktestMemory('cap0'),
      cap3:
        byCap.cap3 && byCap.cap3.version === BACKTEST_SEED_VERSION
          ? cloneMemory(byCap.cap3)
          : initialBrktBacktestMemory('cap3'),
      cap3s:
        byCap.cap3s && byCap.cap3s.version === BACKTEST_SEED_VERSION
          ? cloneMemory(byCap.cap3s)
          : initialBrktBacktestMemory('cap3s'),
    };
    this.source = source;
  }

  get lastDay(): number {
    return Math.min(...BRKT_CAP_MODES.map((mode) => this.memories[mode].lastDay));
  }

  /** Returns a deep copy of all cap-mode checkpoints so callers can roll back after a failed save. */
  snapshot(): BrktBacktestAllMemories {
    return cloneAllMemories(this.memories);
  }

  /** Restores all cap-mode checkpoints from a prior snapshot after a failed persistence attempt. */
  restore(snapshot: BrktBacktestAllMemories): void {
    this.memories = cloneAllMemories(snapshot);
  }

  /** Returns the latest completed UTC day eligible to step at [now]. */
  static targetDayFor(now: number): number {
    const today = startOfDay(now);
    return now - today >= DAILY_SETTLE_DELAY ? today - DAY : today - 2 * DAY;
  }

  /**
   * Advances all 4 cap modes (72 virtual books) through every newly completed UTC day up to [now].
   * Returns null when all 4 cap modes are already up to date (zero network requests).
   */
  async sync(
    symbols: string[],
    now: number,
  ): Promise<{
    memory: BrktBacktestMemory;
    delta: BrktBacktestDeltaDocument;
    memories: BrktBacktestAllMemories;
    deltas: BrktBacktestAllDeltas;
  } | null> {
    const targetDay = BrktBacktestSync.targetDayFor(now);
    const minLastDay = this.lastDay;
    if (targetDay <= minLastDay) return null;

    const firstDay = minLastDay + DAY;
    const totalPending = Math.floor((targetDay - firstDay) / DAY) + 1;
    const daysToStep: number[] = [];
    for (let i = 0; i < Math.min(totalPending, MAX_DAYS_PER_PASS); i++) {
      daysToStep.push(firstDay + i * DAY);
    }
    const finalStepDay = daysToStep[daysToStep.length - 1];
    const spanDays = Math.max(1, Math.floor((startOfDay(now) - firstDay) / DAY) + 2);

    // Work on cloned copies so a mid-pass network error never corrupts in-memory state.
    const nextAll = cloneAllMemories(this.memories);

    const activeSymbols = new Set(symbols);
    const planSymbols = [...symbols];
    if (this.source.fetchAllSymbols) {
      const allInfos = await this.source.fetchAllSymbols().catch(() => [] as SymbolInfo[]);
      for (const info of allInfos) {
        if (!isPerpetualCoin(info) || activeSymbols.has(info.symbol) || info.status === 'PENDING_TRADING') {
          continue;
        }
        const recentlyDelisted =
          typeof info.deliveryDate === 'number'
            ? info.deliveryDate >= firstDay - DAY && info.deliveryDate < 4_000_000_000_000
            : info.status === 'SETTLING' || info.status === 'DELIVERING';
        if (recentlyDelisted) planSymbols.push(info.symbol);
      }
    }

    const plans = await this.buildDailyPlans(planSymbols, daysToStep, spanDays);
    const neededSymbols = new Set<string>();
    const pickedDaysBySymbol = new Map<string, number[]>();
    for (const plan of plans) {
      for (const pick of plan.picks) {
        neededSymbols.add(pick.symbol);
        const list = pickedDaysBySymbol.get(pick.symbol) ?? [];
        list.push(plan.day);
        pickedDaysBySymbol.set(pick.symbol, list);
      }
    }
    for (const mode of BRKT_CAP_MODES) {
      for (const { key } of PRESET_SPECS) {
        for (const tier of TIERS) {
          const book = nextAll[mode].books[key][tier];
          for (const sym of Object.keys(book.open)) neededSymbols.add(sym);
          for (const p of book.pending) neededSymbols.add(p.symbol);
        }
      }
    }

    const hourlyBySymbol = await this.loadHourly(
      [...neededSymbols],
      firstDay - WARMUP_HOURS,
      finalStepDay + DAY - 1,
      pickedDaysBySymbol,
      now,
    );
    const fundingCache = new Map<string, Promise<number[]>>();

    for (const mode of BRKT_CAP_MODES) {
      const mem = nextAll[mode];
      const limits = brktCapLimits(mode);
      for (const plan of plans) {
        if (plan.day <= mem.lastDay) continue;
        await this.stepDay(mem, plan, hourlyBySymbol, activeSymbols, fundingCache, limits);
        mem.lastDay = plan.day;
      }
    }

    this.memories = nextAll;
    const memories = cloneAllMemories(nextAll);
    const deltas: BrktBacktestAllDeltas = {
      cap5: buildBacktestDelta(nextAll.cap5, now),
      cap0: buildBacktestDelta(nextAll.cap0, now),
      cap3: buildBacktestDelta(nextAll.cap3, now),
      cap3s: buildBacktestDelta(nextAll.cap3s, now),
    };
    return { memory: memories.cap5, delta: deltas.cap5, memories, deltas };
  }

  private async buildDailyPlans(
    symbols: string[],
    daysToStep: number[],
    spanDays: number,
  ): Promise<DayPlan[]> {
    const marketLimit = Math.min(1000, spanDays + MARKET_DAYS + 5);
    const coinLimit = Math.min(1000, spanDays + COIN_DAYS + 5);

    const marketSymbols = ['BTCUSDT', ...ALTCOINS];
    const marketDaily = new Map<string, { candles: Candle[]; byDay: Map<number, number> }>();
    await pool(marketSymbols, 8, async (sym) => {
      const candles = await this.source.fetchDaily(sym, marketLimit);
      const byDay = new Map<number, number>();
      candles.forEach((c, idx) => byDay.set(startOfDay(c.openTime), idx));
      marketDaily.set(sym, { candles, byDay });
    });

    const coinDaily = new Map<string, { candles: Candle[]; byDay: Map<number, number> }>();
    const uniqueSymbols = [...new Set(symbols)];
    await pool(uniqueSymbols, 8, async (sym) => {
      const existing = marketDaily.get(sym);
      if (existing) {
        coinDaily.set(sym, existing);
        return;
      }
      try {
        const candles = await this.source.fetchDaily(sym, coinLimit);
        const byDay = new Map<number, number>();
        candles.forEach((c, idx) => byDay.set(startOfDay(c.openTime), idx));
        coinDaily.set(sym, { candles, byDay });
      } catch {
        // Ignore a single unavailable symbol so daily sync never stalls on delisted tickers.
      }
    });

    return daysToStep.map((day) => {
      const yest = day - DAY;
      const market = this.marketForDay(marketDaily, yest);
      const scanned: ScannedCoin[] = [];
      for (const sym of uniqueSymbols) {
        const entry = coinDaily.get(sym);
        if (!entry) continue;
        const idx = entry.byDay.get(yest);
        if (idx === undefined || idx < 7) continue;
        const res = scanCoin(sym, entry.candles.slice(Math.max(0, idx - 20), idx + 1), day);
        if (res) scanned.push(res);
      }
      const picked = pickCoins(scanned, 0, 3);
      const bySymbol = new Map(scanned.map((c) => [c.symbol, c]));
      return {
        day,
        market,
        picks: picked.map((p) => {
          const info = bySymbol.get(p.symbol)!;
          return {
            symbol: p.symbol,
            rank: p.rank,
            volume: info.volume,
            prevHigh: info.prevHigh!,
            prevLow: info.prevLow!,
          };
        }),
      };
    });
  }

  private marketForDay(
    marketDaily: Map<string, { candles: Candle[]; byDay: Map<number, number> }>,
    yest: number,
  ): Market {
    const btc = marketDaily.get('BTCUSDT');
    const bi = btc?.byDay.get(yest);
    if (!btc || bi === undefined || bi < MARKET_DAYS) return { alt14: 0, btc7: 0, btc30: 0 };
    const altSlices: Candle[][] = [];
    for (const alt of ALTCOINS) {
      const entry = marketDaily.get(alt);
      const ai = entry?.byDay.get(yest);
      if (entry && ai !== undefined && ai >= 14) {
        altSlices.push(entry.candles.slice(Math.max(0, ai - MARKET_DAYS), ai + 1));
      }
    }
    if (altSlices.length === 0) return { alt14: 0, btc7: 0, btc30: 0 };
    return readMarket(btc.candles.slice(bi - MARKET_DAYS, bi + 1), altSlices);
  }

  private async loadHourly(
    symbols: string[],
    startTime: number,
    endTime: number,
    pickedDaysBySymbol: Map<string, number[]>,
    now: number,
  ): Promise<Map<string, HourlySeries>> {
    const out = new Map<string, HourlySeries>();
    await pool(symbols, 6, async (sym) => {
      try {
        const candles = await this.source.fetchHourly(sym, startTime, endTime);
        if (candles.length === 0) {
          out.set(sym, {
            status: 'empty',
            candles: [],
            atr: [],
            indexByTime: new Map(),
            lastNonZeroTime: 0,
            lsByBarTime: new Map(),
            oiByBarTime: new Map(),
          });
          return;
        }
        const indexByTime = new Map<number, number>();
        let lastNonZeroTime = 0;
        candles.forEach((c, idx) => {
          indexByTime.set(c.openTime, idx);
          if (c.quoteVolume > 0) lastNonZeroTime = c.openTime;
        });
        let lsByBarTime = new Map<number, number>();
        let oiByBarTime = new Map<number, number>();
        const pickedDays = pickedDaysBySymbol.get(sym);
        if (pickedDays && pickedDays.length > 0) {
          const barTimes: number[] = [];
          for (const d of pickedDays) {
            for (let h = 0; h < 24; h++) barTimes.push(d + h * HOUR);
          }
          if (this.source.fetchMetrics) {
            const metrics = await this.source
              .fetchMetrics(sym, barTimes, now)
              .catch(() => ({ ls: new Map<number, number>(), oi: new Map<number, number>() }));
            lsByBarTime = metrics.ls;
            oiByBarTime = metrics.oi;
          } else if (this.source.fetchLongShort) {
            lsByBarTime = await this.source.fetchLongShort(sym, barTimes, now).catch(() => new Map());
          }
        }
        out.set(sym, {
          status: 'ok',
          candles,
          atr: smaAtr(candles, DEFAULT_BRKT_SETTINGS.atrLen),
          indexByTime,
          lastNonZeroTime,
          lsByBarTime,
          oiByBarTime,
        });
      } catch {
        // Distinguish transient network errors from confirmed HTTP-200 empty delisted responses.
        out.set(sym, {
          status: 'error',
          candles: [],
          atr: [],
          indexByTime: new Map(),
          lastNonZeroTime: 0,
          lsByBarTime: new Map(),
          oiByBarTime: new Map(),
        });
      }
    });
    return out;
  }

  private fundingRatesFor(
    cache: Map<string, Promise<number[]>>,
    symbol: string,
    openedAt: number,
    exitBarOpen: number,
  ): Promise<number[]> {
    const startTime = openedAt + 60_000;
    const endTime = exitBarOpen + 60_000;
    const key = `${symbol}:${startTime}:${endTime}`;
    let pending = cache.get(key);
    if (!pending) {
      pending = this.source
        .fetchFunding(symbol, startTime, endTime)
        .then((rows) => rows.map((r) => r.fundingRate))
        .catch(() => []);
      cache.set(key, pending);
    }
    return pending;
  }

  private async stepDay(
    memory: BrktBacktestMemory,
    plan: DayPlan,
    hourlyBySymbol: Map<string, HourlySeries>,
    activeSymbols: Set<string>,
    fundingCache: Map<string, Promise<number[]>>,
    limits: { maxOpen: 0 | 3 | 5 | 6; maxPerSide: 0 | 3 },
  ): Promise<void> {
    const dayStr = utcDayKey(plan.day);
    const dayEnd = plan.day + DAY;

    for (const { key, atrMult, rr } of PRESET_SPECS) {
      for (const minConf of TIERS) {
        const settings: BrktSettings = {
          ...DEFAULT_BRKT_SETTINGS,
          atrMult,
          rr,
          minConfidence: minConf,
          maxOpen: limits.maxOpen,
          maxPerSide: limits.maxPerSide,
        };
        const book = memory.books[key][minConf];
        let dayR = 0;
        let dayWon = 0;
        let dayLost = 0;

        for (let t = plan.day; t < dayEnd; t += HOUR) {
          // 1. Fill pending entries from the prior closed bar at this bar's open (respecting total & per-side caps and non-zero vol).
          if (book.pending.length > 0) {
            for (const p of book.pending) {
              if (book.open[p.symbol]) continue;
              const openTrades = Object.values(book.open);
              if (settings.maxOpen > 0 && openTrades.length >= settings.maxOpen) continue;
              if (
                settings.maxPerSide > 0 &&
                openTrades.filter((tr) => tr.side === p.side).length >= settings.maxPerSide
              ) {
                continue;
              }
              const series = hourlyBySymbol.get(p.symbol);
              const ix = series?.indexByTime.get(t);
              if (!series || ix === undefined) continue;
              const nextBar = series.candles[ix];
              if (nextBar.quoteVolume <= 0) continue;
              const dir = p.side === 'LONG' ? 1 : -1;
              const entry = nextBar.open;
              book.open[p.symbol] = {
                ...p,
                openedAt: t,
                entry,
                stopLoss: entry * (1 - dir * p.slPct),
                takeProfit: entry * (1 + dir * p.tpPct),
              };
            }
            book.pending = [];
          }

          // 2. Check stop-first exits (and delisted-contract force settlement) in deterministic symbol order.
          for (const symbol of Object.keys(book.open).sort()) {
            const trade = book.open[symbol];
            const series = hourlyBySymbol.get(symbol);
            // Never force-settle on a transient network error; retry cleanly on the next sync pass.
            if (!series || series.status === 'error') continue;

            const recordClose = (priceR: number, fundingR: number, closedAt: number) => {
              const netR = priceR + fundingR;
              const won = netR > 0;
              book.equity = round4(book.equity + netR);
              if (book.equity > book.peak) book.peak = book.equity;
              if (book.peak - book.equity > book.maxDd) book.maxDd = round4(book.peak - book.equity);
              dayR += netR;
              if (won) dayWon++;
              else dayLost++;
              book.trades ??= [];
              book.trades.push({
                symbol,
                side: trade.side,
                openedAt: trade.openedAt,
                closedAt,
                entry: trade.entry,
                slPct: round6(trade.slPct),
                tpPct: round6(trade.tpPct),
                score: trade.score ?? (trade.tier === 'HIGH' ? 4 : trade.tier === 'MED' ? 3 : 2),
                tier: trade.tier,
                checksMask: trade.checksMask ?? 0,
                priceR: round3(priceR),
                fundingR: round3(fundingR),
                netR: round3(netR),
                won,
                oiChange12h: trade.oiChange12h ?? null,
                takerBuyRatio: trade.takerBuyRatio ?? null,
              });
              delete book.open[symbol];
            };

            if (series.status === 'empty') {
              // Confirmed HTTP-200 empty kline response on a delisted symbol: settle conservatively at SL after 24h.
              if (!activeSymbols.has(symbol) && t >= trade.openedAt + DAY) {
                recordClose(brktResultOf(false, trade.slPct, trade.tpPct), 0, t + HOUR);
              }
              continue;
            }

            const ix = series.indexByTime.get(t);
            if (ix === undefined) {
              // Delisted contract whose bars stopped before plan.day: settle at the final non-zero volume bar.
              if (
                !activeSymbols.has(symbol) &&
                (series.lastNonZeroTime === 0 || t >= series.lastNonZeroTime)
              ) {
                const settleIx =
                  series.lastNonZeroTime > 0 ? series.indexByTime.get(series.lastNonZeroTime) : undefined;
                const settleBar = settleIx !== undefined ? series.candles[settleIx] : series.candles.at(-1);
                if (settleBar) {
                  const rates = await this.fundingRatesFor(
                    fundingCache,
                    symbol,
                    trade.openedAt,
                    settleBar.openTime,
                  );
                  const dir = trade.side === 'LONG' ? 1 : -1;
                  const priceR = (dir * (settleBar.close / trade.entry - 1) - 0.002) / trade.slPct;
                  const fundingR = brktFundingR(trade.side, rates, trade.slPct);
                  recordClose(priceR, fundingR, settleBar.openTime + HOUR);
                }
              }
              continue;
            }

            const bar = series.candles[ix];
            const exit = checkOpenTradeExit(trade, bar);
            const delistForce =
              !exit &&
              !activeSymbols.has(symbol) &&
              (series.lastNonZeroTime === 0 || t >= series.lastNonZeroTime);
            if (!exit && !delistForce) continue;

            // Anchor delist force-settlement strictly to lastNonZeroTime so trailing zero-vol SETTLING bars do not skew funding.
            const settleIx =
              delistForce && series.lastNonZeroTime > 0
                ? series.indexByTime.get(series.lastNonZeroTime)
                : undefined;
            const settleBar = delistForce && settleIx !== undefined ? series.candles[settleIx] : bar;
            const settleTime = exit ? t : settleBar.openTime;
            const rates = await this.fundingRatesFor(fundingCache, symbol, trade.openedAt, settleTime);
            const dir = trade.side === 'LONG' ? 1 : -1;
            const priceR = exit
              ? brktResultOf(exit.won, trade.slPct, trade.tpPct)
              : (dir * (settleBar.close / trade.entry - 1) - 0.002) / trade.slPct;
            const fundingR = brktFundingR(trade.side, rates, trade.slPct);
            recordClose(priceR, fundingR, settleTime + HOUR);
          }

          // 3. Evaluate new Brkt3 signals on bar t to fill at t + 1h open (persisted in book.pending across midnight).
          const nextPending: BrktBacktestPending[] = [];
          for (const pick of plan.picks) {
            if (book.open[pick.symbol]) continue;
            if (pick.volume < BRKT3_MIN_VOLUME_USD) continue;
            const series = hourlyBySymbol.get(pick.symbol);
            const ix = series?.status === 'ok' ? series.indexByTime.get(t) : undefined;
            if (!series || ix === undefined) continue;
            const signal = evaluateBrktBar({
              candles: series.candles,
              index: ix,
              market: plan.market,
              settings,
              rules: FINE,
              atr: series.atr,
            });
            if (!signal) continue;
            const takerGate = passesTakerFlowGate(signal.side, signal.bar);
            if (!takerGate.passed) continue;
            const oiNow = series.oiByBarTime.get(t) ?? null;
            const oiPrev = series.oiByBarTime.get(t - BRKT3_OI_LOOKBACK_HOURS * HOUR) ?? null;
            const oiGate = passesContractOiGate(oiNow, oiPrev);
            if (!oiGate.passed) continue;
            const conf = scoreBrktConfidence({
              side: signal.side,
              barOpen: signal.bar.open,
              barHigh: signal.bar.high,
              barLow: signal.bar.low,
              barClose: signal.bar.close,
              level: signal.level,
              atr: signal.atrValue,
              atrMult,
              maxSl: settings.maxSl,
              yestQuoteVolume: pick.volume,
              rank: pick.rank,
              globAcc: series.lsByBarTime.get(t) ?? null,
            });
            if (!meetsBrkt3Confidence(conf, minConf)) continue;
            nextPending.push({
              symbol: pick.symbol,
              side: signal.side,
              slPct: signal.slPct,
              tpPct: signal.tpPct,
              tier: conf.tier,
              score: conf.score,
              checksMask: encodeBrktChecksMask(conf.checks),
              oiChange12h: oiGate.oiChange12h !== null ? round4(oiGate.oiChange12h) : null,
              takerBuyRatio: takerGate.takerBuyRatio !== null ? round4(takerGate.takerBuyRatio) : null,
            });
          }
          if (nextPending.length > 0) book.pending = nextPending;
        }

        if (dayWon + dayLost > 0) {
          const existingIdx = book.days.findIndex((d) => d.day === dayStr);
          const bucket: BrktDailyStat = { day: dayStr, r: round2(dayR), won: dayWon, lost: dayLost };
          if (existingIdx >= 0) book.days[existingIdx] = bucket;
          else book.days.push(bucket);
          book.days.sort((a, b) => a.day.localeCompare(b.day));
        }
      }
    }
  }
}
