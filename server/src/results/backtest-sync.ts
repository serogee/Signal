import { fetchRange } from '../binance/candle-cache.ts';
import {
  fetchCandles,
  fetchFundingRates,
  pool,
  waitForBackgroundRoom,
  type FundingRate,
} from '../binance/client.ts';
import {
  ALTCOINS,
  blockReason,
  MARKET_DAYS,
  readMarket,
  type Market,
  type MarketFilters,
} from '../scan/market.ts';
import {
  COIN_DAYS,
  pickCoins,
  scanCoin,
  startOfDay,
  type PickedCoin,
  type PickKind,
  type ScannedCoin,
} from '../scan/pick-coins.ts';
import type { Candle } from '../strategy/candles.ts';
import { dropOrder, follow, outcome, type CoinMemory, type Terms } from '../strategy/follow.ts';
import { analyze, directionOf, type Analysis, type Side } from '../strategy/setup.ts';
import { joinCandles } from './replay.ts';
import type { DailyStat } from './summary.ts';
import { resultOf } from './trades.ts';

const MINUTE = 60_000;
const DAY = 86_400_000;
const DAILY_SETTLE_DELAY = 30_000;
const WARMUP_1M_DAYS = 4;
const WARMUP_15M_DAYS = 45;
const BEFORE = 50;
const MAX_DAYS_PER_PASS = 30;

/** Last completed UTC day baked into the static 2021 to 2026 bundled V52 binary (2026-12-22). */
export const V5_BACKTEST_STATIC_END_DAY = Date.UTC(2026, 11, 22);

/** Bumped whenever the bundled static V52 baseline or delta schema changes so older checkpoints re-seed cleanly. */
export const V5_BACKTEST_SEED_VERSION = 1;

export type V5BacktestListKey = '2_2' | '2_1';

const LIST_SPECS: readonly { key: V5BacktestListKey; spikeCoins: number; volCoins: number }[] = [
  { key: '2_2', spikeCoins: 2, volCoins: 2 },
  { key: '2_1', spikeCoins: 1, volCoins: 2 },
];

const FILTERS: MarketFilters = { altFilter: true, btcFilter: true, btcRiseFilter: true };
const TERMS: Terms = { stopLoss: 0.04, takeProfit: 0.08, risk: 1 };

export interface V5BacktestClosedTrade {
  symbol: string;
  side: Side;
  kind: PickKind;
  openedAt: number;
  closedAt: number;
  entry: number;
  slPct: number;
  priceR: number;
  fundingR: number;
  netR: number;
  won: boolean;
  exitWon: boolean;
}

export interface V5BacktestCoinState {
  openPick: PickKind | null;
  memory: CoinMemory;
}

export interface V5BacktestBookMemory {
  equity: number;
  peak: number;
  maxDd: number;
  coins: Record<string, V5BacktestCoinState>;
  days: DailyStat[];
  trades: V5BacktestClosedTrade[];
}

/** Server-only checkpoint persisted in memory/v5Backtest. */
export interface V5BacktestMemory {
  version?: number;
  lastDay: number;
  lists: Record<V5BacktestListKey, V5BacktestBookMemory>;
}

export interface V5BacktestListDelta {
  maxDd: number;
  days: DailyStat[];
  trades: V5BacktestClosedTrade[];
}

/** Compact delta document written to results/backtestDelta and merged by the Android app. */
export interface V5BacktestDeltaDocument {
  throughDate: string;
  updatedAt: number;
  lists: Record<V5BacktestListKey, V5BacktestListDelta>;
}

export interface V5BacktestDataSource {
  fetchDaily(symbol: string, limit: number): Promise<Candle[]>;
  fetch1m(symbol: string, startTime: number, endTime: number): Promise<Candle[]>;
  fetch15m(symbol: string, startTime: number, endTime: number): Promise<Candle[]>;
  fetchFunding(symbol: string, startTime: number, endTime: number): Promise<FundingRate[]>;
}

const DEFAULT_SOURCE: V5BacktestDataSource = {
  async fetchDaily(symbol, limit) {
    await waitForBackgroundRoom();
    return fetchCandles({ symbol, interval: '1d', limit });
  },
  async fetch1m(symbol, startTime, endTime) {
    await waitForBackgroundRoom();
    return fetchRange(symbol, '1m', startTime, endTime);
  },
  async fetch15m(symbol, startTime, endTime) {
    await waitForBackgroundRoom();
    return fetchRange(symbol, '15m', startTime, endTime);
  },
  async fetchFunding(symbol, startTime, endTime) {
    await waitForBackgroundRoom();
    return fetchFundingRates(symbol, startTime, endTime);
  },
};

export const v5UtcDayKey = (time: number): string => new Date(time).toISOString().slice(0, 10);

const round2 = (value: number): number => Math.round(value * 100) / 100;
const round3 = (value: number): number => Math.round(value * 1_000) / 1_000;
const round6 = (value: number): number => Math.round(value * 1_000_000) / 1_000_000;

/** Verified open carry-over trade on 2026-12-22 23:59:59 UTC from the 686-symbol 2021 to 2026 V5 1m replay. */
const SKYAI_CARRY_STATE: V5BacktestCoinState = {
  openPick: 'volatile',
  memory: {
    candle: 1_797_983_940_000,
    bigger: '15m',
    order: null,
    trade: {
      side: 'LONG',
      entry: 0.12635,
      stopLoss: 0.121296,
      takeProfit: 0.136458,
      candle: 1_797_983_580_000,
      openedAt: 1_797_983_639_999,
      terms: { ...TERMS },
      bigger: '15m',
      hoursSinceCross: 17.88,
      hoursSinceNear1pct: 17.88,
      crossTimeFrame: '15m',
      chart: null,
    },
    almost: null,
  },
};

const cloneMemory = (memory: V5BacktestMemory): V5BacktestMemory =>
  JSON.parse(JSON.stringify(memory)) as V5BacktestMemory;

/** Exact verified end-of-day 2026-12-22 state matching the bundled 2021 to 2026 V52 trade binary. */
export function initialV5BacktestMemory(): V5BacktestMemory {
  return {
    version: V5_BACKTEST_SEED_VERSION,
    lastDay: V5_BACKTEST_STATIC_END_DAY,
    lists: {
      '2_2': {
        equity: 75.6103,
        peak: 79.8084,
        maxDd: 130.153,
        coins: { SKYAIUSDT: JSON.parse(JSON.stringify(SKYAI_CARRY_STATE)) as V5BacktestCoinState },
        days: [],
        trades: [],
      },
      '2_1': {
        equity: 150.5445,
        peak: 153.8503,
        maxDd: 110.871,
        coins: { SKYAIUSDT: JSON.parse(JSON.stringify(SKYAI_CARRY_STATE)) as V5BacktestCoinState },
        days: [],
        trades: [],
      },
    },
  };
}

export function buildV5BacktestDelta(memory: V5BacktestMemory, updatedAt: number): V5BacktestDeltaDocument {
  const listDelta = (book: V5BacktestBookMemory): V5BacktestListDelta => ({
    maxDd: round2(book.maxDd),
    days: book.days.map((d) => ({ day: d.day, r: round2(d.r), won: d.won, lost: d.lost })),
    trades: book.trades.map((t) => ({
      symbol: t.symbol,
      side: t.side,
      kind: t.kind,
      openedAt: t.openedAt,
      closedAt: t.closedAt,
      entry: t.entry,
      slPct: round6(t.slPct),
      priceR: round3(t.priceR),
      fundingR: round3(t.fundingR),
      netR: round3(t.netR),
      won: t.won,
      exitWon: t.exitWon,
    })),
  });
  return {
    throughDate: v5UtcDayKey(memory.lastDay),
    updatedAt,
    lists: {
      '2_2': listDelta(memory.lists['2_2']),
      '2_1': listDelta(memory.lists['2_1']),
    },
  };
}

interface DayPlan {
  day: number;
  market: Market;
  picks: Record<V5BacktestListKey, Map<string, PickedCoin>>;
}

interface SymbolSeries {
  days1m: Map<number, Candle[]>;
  analysis: Analysis | null;
  lastNonZeroBar: Candle | null;
}

const firstAfter = (candles: Candle[], time: number): number => {
  let lo = 0;
  let hi = candles.length;
  while (lo < hi) {
    const mid = (lo + hi) >>> 1;
    if (candles[mid].openTime < time) lo = mid + 1;
    else hi = mid;
  }
  return lo;
};

function sliceAnalysis(a: Analysis, from: number, to: number): Analysis {
  const i = Math.max(0, firstAfter(a.candles, from) - BEFORE);
  const j = firstAfter(a.candles, to);
  const bi = Math.max(0, firstAfter(a.biggerCandles, from) - BEFORE);
  const bj = firstAfter(a.biggerCandles, to);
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

/**
 * Steps the 2 default V5 shadow backtest books (2+2 and 2+1; 1m/15m, 4%/8%, all 3 market filters, after fees and
 * real funding) through completed UTC days after 2026-12-22.
 */
export class V5BacktestSync {
  private memory: V5BacktestMemory;
  private readonly source: V5BacktestDataSource;

  constructor(saved: V5BacktestMemory | null = null, source: V5BacktestDataSource = DEFAULT_SOURCE) {
    this.memory =
      saved && saved.version === V5_BACKTEST_SEED_VERSION ? cloneMemory(saved) : initialV5BacktestMemory();
    this.source = source;
  }

  get lastDay(): number {
    return this.memory.lastDay;
  }

  /** Returns a deep copy of current memory so callers can roll back on persistence errors. */
  snapshot(): V5BacktestMemory {
    return cloneMemory(this.memory);
  }

  /** Restores previously captured memory after a failed persistence attempt. */
  restore(memory: V5BacktestMemory): void {
    this.memory = cloneMemory(memory);
  }

  /** Returns the latest completed UTC day eligible to step at [now]. */
  static targetDayFor(now: number): number {
    const today = startOfDay(now);
    return now - today >= DAILY_SETTLE_DELAY ? today - DAY : today - 2 * DAY;
  }

  /**
   * Advances both V5 backtest lists through newly completed UTC days up to [now].
   * Returns null when already up to date (zero network requests).
   */
  async sync(
    symbols: string[],
    now: number,
  ): Promise<{ memory: V5BacktestMemory; delta: V5BacktestDeltaDocument } | null> {
    const targetDay = V5BacktestSync.targetDayFor(now);
    if (targetDay <= this.memory.lastDay) return null;

    const firstDay = this.memory.lastDay + DAY;
    const totalPending = Math.floor((targetDay - firstDay) / DAY) + 1;
    const daysToStep: number[] = [];
    for (let i = 0; i < Math.min(totalPending, MAX_DAYS_PER_PASS); i++) {
      daysToStep.push(firstDay + i * DAY);
    }
    const finalStepDay = daysToStep[daysToStep.length - 1];
    const spanDays = Math.max(1, Math.floor((startOfDay(now) - firstDay) / DAY) + 2);

    const next = cloneMemory(this.memory);
    const activeSymbols = new Set(symbols);
    const plans = await this.buildDailyPlans(symbols, daysToStep, spanDays);

    const listedSymbols = new Set<string>();
    const carrySymbols = new Set<string>();
    for (const plan of plans) {
      for (const { key } of LIST_SPECS) {
        for (const sym of plan.picks[key].keys()) listedSymbols.add(sym);
      }
    }
    for (const { key } of LIST_SPECS) {
      for (const sym of Object.keys(next.lists[key].coins)) carrySymbols.add(sym);
    }

    const seriesBySymbol = await this.loadSeries(
      listedSymbols,
      carrySymbols,
      firstDay,
      finalStepDay + DAY - 1,
    );
    const fundingCache = new Map<string, Promise<FundingRate[]>>();

    for (const plan of plans) {
      await this.stepDay(next, plan, seriesBySymbol, activeSymbols, fundingCache);
      next.lastDay = plan.day;
    }

    this.memory = next;
    return { memory: cloneMemory(next), delta: buildV5BacktestDelta(next, now) };
  }

  private async buildDailyPlans(symbols: string[], days: number[], spanDays: number): Promise<DayPlan[]> {
    const marketLimit = Math.min(1000, MARKET_DAYS + spanDays + 5);
    const coinLimit = Math.min(1000, COIN_DAYS + spanDays + 5);
    const marketSymbols = ['BTCUSDT', ...ALTCOINS];
    const marketSet = new Set(marketSymbols);
    const coinSymbols = [...new Set(symbols.filter((s) => !marketSet.has(s)))];

    const dailyBySymbol = new Map<string, Candle[]>();
    // Macro filter series (BTC + ALTCOINS) must succeed so a transient error never fakes neutral market filters.
    await pool(marketSymbols, 8, async (symbol) => {
      const candles = await this.source.fetchDaily(symbol, marketLimit);
      if (candles.length > 0) dailyBySymbol.set(symbol, candles);
    });
    await pool(coinSymbols, 8, async (symbol) => {
      try {
        const candles = await this.source.fetchDaily(symbol, coinLimit);
        if (candles.length > 0) dailyBySymbol.set(symbol, candles);
      } catch {
        // Ignore a single missing or delisted symbol during daily scan.
      }
    });

    const btc = dailyBySymbol.get('BTCUSDT') ?? [];
    const alts = ALTCOINS.map((sym) => dailyBySymbol.get(sym) ?? []);
    const plans: DayPlan[] = [];
    for (const day of days) {
      const market = readMarketBefore(btc, alts, day);
      const scanned: ScannedCoin[] = [];
      for (const symbol of symbols) {
        const daily = dailyBySymbol.get(symbol);
        if (!daily) continue;
        const coin = scanCoin(symbol, daily, day);
        if (coin) scanned.push(coin);
      }
      const p22 = pickCoins(scanned, 2, 2);
      const p21 = pickCoins(scanned, 1, 2);
      plans.push({
        day,
        market,
        picks: {
          '2_2': new Map(p22.map((p) => [p.symbol, p])),
          '2_1': new Map(p21.map((p) => [p.symbol, p])),
        },
      });
    }
    return plans;
  }

  private async loadSeries(
    listedSymbols: Set<string>,
    carrySymbols: Set<string>,
    firstDay: number,
    endTime: number,
  ): Promise<Map<string, SymbolSeries>> {
    const all = [...new Set([...listedSymbols, ...carrySymbols])];
    const map = new Map<string, SymbolSeries>();
    await pool(all, 4, async (symbol) => {
      const needsAnalysis = listedSymbols.has(symbol);
      const start1m = needsAnalysis ? firstDay - WARMUP_1M_DAYS * DAY : firstDay;
      try {
        const c1m = await this.source.fetch1m(symbol, start1m, endTime);
        const days1m = new Map<number, Candle[]>();
        let lastNonZeroBar: Candle | null = null;
        for (const c of c1m) {
          const d = startOfDay(c.openTime);
          let arr = days1m.get(d);
          if (!arr) {
            arr = [];
            days1m.set(d, arr);
          }
          arr.push(c);
          if (c.quoteVolume > 0) lastNonZeroBar = c;
        }
        let analysis: Analysis | null = null;
        if (needsAnalysis && c1m.length > 0) {
          let c15m: Candle[] = [];
          try {
            c15m = await this.source.fetch15m(symbol, firstDay - WARMUP_15M_DAYS * DAY, endTime);
          } catch {
            // Fall back to joining available 1m bars if 15m fetch fails.
          }
          if (c15m.length === 0) c15m = joinCandles(c1m, 15);
          if (c15m.length > 0) analysis = analyze(c1m, null, c15m);
        }
        map.set(symbol, { days1m, analysis, lastNonZeroBar });
      } catch {
        // Missing symbol series leaves open trades waiting or delist-settled.
      }
    });
    return map;
  }

  private async stepDay(
    memory: V5BacktestMemory,
    plan: DayPlan,
    seriesBySymbol: Map<string, SymbolSeries>,
    activeSymbols: Set<string>,
    fundingCache: Map<string, Promise<FundingRate[]>>,
  ): Promise<void> {
    const dayKey = v5UtcDayKey(plan.day);
    const reasonListed = (side: Side) => blockReason(plan.market, FILTERS, side);
    const bothBlocked = plan.market.btc7 < -0.05;

    for (const { key } of LIST_SPECS) {
      const book = memory.lists[key];
      const picks = plan.picks[key];
      const closedToday: V5BacktestClosedTrade[] = [];

      const relevantSymbols = [...new Set([...Object.keys(book.coins), ...picks.keys()])].sort();
      for (const symbol of relevantSymbols) {
        const pick = picks.get(symbol) ?? null;
        let state: V5BacktestCoinState | undefined = book.coins[symbol];
        const series = seriesBySymbol.get(symbol);
        const day1m = series?.days1m.get(plan.day) ?? [];

        if (!pick) {
          if (!state) continue;
          if (state.memory.order) dropOrder(state.memory, plan.day, { kind: 'LEFT_LIST' });
          if (!state.memory.trade) {
            delete book.coins[symbol];
            continue;
          }
          let closed = false;
          let hasNonZero = false;
          for (const c of day1m) {
            if (c.quoteVolume > 0) hasNonZero = true;
            const res = outcome(state.memory.trade, c);
            if (res) {
              closedToday.push(
                await this.buildClosedTrade(
                  symbol,
                  state.memory.trade,
                  state.openPick ?? 'volatile',
                  c.closeTime,
                  res === 'WON',
                  fundingCache,
                ),
              );
              delete book.coins[symbol];
              closed = true;
              break;
            }
          }
          if (!closed && !hasNonZero && !activeSymbols.has(symbol)) {
            const tr = state.memory.trade;
            const dir = directionOf(tr.side);
            const settleBar = series?.lastNonZeroBar;
            const settlePrice = settleBar ? settleBar.close : tr.entry;
            const settleTime = settleBar ? settleBar.closeTime : plan.day + DAY - 1;
            const forcedPriceR = ((dir * (settlePrice - tr.entry)) / tr.entry - 0.002) / TERMS.stopLoss;
            closedToday.push(
              await this.buildClosedTrade(
                symbol,
                tr,
                state.openPick ?? 'volatile',
                settleTime,
                forcedPriceR > 0,
                fundingCache,
                forcedPriceR,
              ),
            );
            delete book.coins[symbol];
          } else if (!closed && day1m.length > 0) {
            state.memory.candle = day1m[day1m.length - 1].openTime;
          }
          continue;
        }

        // Listed today.
        if (bothBlocked && !state?.memory.order && !state?.memory.trade) continue;
        if (bothBlocked && !state?.memory.order && state?.memory.trade) {
          for (const c of day1m) {
            const res = outcome(state.memory.trade, c);
            if (res) {
              closedToday.push(
                await this.buildClosedTrade(
                  symbol,
                  state.memory.trade,
                  state.openPick ?? pick.kind,
                  c.closeTime,
                  res === 'WON',
                  fundingCache,
                ),
              );
              state.memory = { candle: c.openTime, bigger: '15m', order: null, trade: null, almost: null };
              state.openPick = null;
              break;
            }
          }
          if (state.memory.trade && day1m.length > 0) {
            state.memory.candle = day1m[day1m.length - 1].openTime;
          }
          continue;
        }

        if (!series?.analysis) continue;
        const daySlice = sliceAnalysis(series.analysis, plan.day, plan.day + DAY);
        if (daySlice.candles.length === 0) continue;

        if (!state) {
          const dayStartIdx = firstAfter(daySlice.candles, plan.day);
          if (dayStartIdx >= daySlice.candles.length) continue;
          const prevCandle = dayStartIdx > 0 ? daySlice.candles[dayStartIdx - 1].openTime : plan.day - MINUTE;
          state = {
            openPick: null,
            memory: { candle: prevCandle, bigger: '15m', order: null, trade: null, almost: null },
          };
          book.coins[symbol] = state;
        }

        const prevTrade = state.memory.trade;
        const { memory: nextMem, events } = follow(state.memory, daySlice, {
          now: plan.day + DAY,
          bigger: '15m',
          freshFor: 0,
          terms: TERMS,
          blockReason: reasonListed,
        });

        let usedPrevPick = false;
        for (const ev of events) {
          if (ev.type !== 'CLOSED') continue;
          const isPrev =
            prevTrade !== null &&
            !usedPrevPick &&
            ev.trade.candle === prevTrade.candle &&
            ev.trade.entry === prevTrade.entry;
          const kind = isPrev ? (state.openPick ?? pick.kind) : pick.kind;
          if (isPrev) usedPrevPick = true;
          closedToday.push(
            await this.buildClosedTrade(symbol, ev.trade, kind, ev.time, ev.won, fundingCache),
          );
        }
        if (nextMem.trade) {
          const stillPrev =
            prevTrade !== null &&
            nextMem.trade.candle === prevTrade.candle &&
            nextMem.trade.entry === prevTrade.entry;
          state.openPick = stillPrev ? (state.openPick ?? pick.kind) : pick.kind;
        } else {
          state.openPick = null;
        }
        state.memory = nextMem;
      }

      // Apply closed trades in deterministic chronological + symbol order.
      closedToday.sort((a, b) => a.closedAt - b.closedAt || a.symbol.localeCompare(b.symbol));
      let dayR = 0;
      let dayWon = 0;
      let dayLost = 0;
      for (const tr of closedToday) {
        book.equity += tr.netR;
        if (book.equity > book.peak) book.peak = book.equity;
        const dd = book.peak - book.equity;
        if (dd > book.maxDd) book.maxDd = dd;
        book.trades.push(tr);
        dayR += tr.netR;
        if (tr.won) dayWon++;
        else dayLost++;
      }
      if (dayWon + dayLost > 0) {
        const existing = book.days.find((d) => d.day === dayKey);
        if (existing) {
          existing.r += dayR;
          existing.won += dayWon;
          existing.lost += dayLost;
        } else {
          book.days.push({ day: dayKey, r: dayR, won: dayWon, lost: dayLost });
        }
      }
    }
  }

  private async buildClosedTrade(
    symbol: string,
    trade: NonNullable<CoinMemory['trade']>,
    kind: PickKind,
    closedAt: number,
    exitWon: boolean,
    fundingCache: Map<string, Promise<FundingRate[]>>,
    forcedPriceR?: number,
  ): Promise<V5BacktestClosedTrade> {
    const dir = directionOf(trade.side);
    const priceR = forcedPriceR !== undefined ? forcedPriceR : resultOf(exitWon, TERMS);
    const fundingRateSum = await this.sumFunding(symbol, trade.openedAt, closedAt, fundingCache);
    const fundingR = (-dir * fundingRateSum) / TERMS.stopLoss;
    const netR = priceR + fundingR;
    return {
      symbol,
      side: trade.side,
      kind,
      openedAt: trade.openedAt,
      closedAt,
      entry: trade.entry,
      slPct: TERMS.stopLoss,
      priceR,
      fundingR,
      netR,
      won: netR > 0,
      exitWon,
    };
  }

  private async sumFunding(
    symbol: string,
    openedAt: number,
    closedAt: number,
    cache: Map<string, Promise<FundingRate[]>>,
  ): Promise<number> {
    const dayStart = startOfDay(openedAt);
    const dayEnd = startOfDay(closedAt) + DAY;
    const key = `${symbol}:${dayStart}:${dayEnd}`;
    let promise = cache.get(key);
    if (!promise) {
      promise = this.source.fetchFunding(symbol, dayStart, dayEnd).catch(() => []);
      cache.set(key, promise);
    }
    const rates = await promise;
    let sum = 0;
    for (const r of rates) {
      if (r.fundingTime > openedAt && r.fundingTime <= closedAt) sum += r.fundingRate;
    }
    return sum;
  }
}

function readMarketBefore(btc: Candle[], alts: Candle[][], day: number): Market {
  const before = (candles: Candle[]) => candles.filter((c) => c.openTime < day);
  const btcBefore = before(btc);
  const altBefore = alts.map(before).filter((c) => c.length >= 15);
  if (btcBefore.length < MARKET_DAYS || altBefore.length === 0) return { alt14: 0, btc7: 0, btc30: 0 };
  try {
    return readMarket(btcBefore, altBefore);
  } catch {
    return { alt14: 0, btc7: 0, btc30: 0 };
  }
}
