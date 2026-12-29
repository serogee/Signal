import { fetchRange } from '../binance/candle-cache.ts';
import { fetchBrktMetricsForSignalBars, fetchCandles, pool, waitForRoom } from '../binance/client.ts';
import type { PriceRules } from '../price.ts';
import { ALTCOINS, MARKET_DAYS, readMarket, type Market } from '../scan/market.ts';
import { startOfDay } from '../scan/pick-coins.ts';
import { splitLive, type Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';
import {
  meetsBrkt3Confidence,
  scoreBrktConfidence,
  type BrktConfidenceChecks,
  type BrktConfidenceTier,
  type BrktMinConfidence,
} from './confidence.ts';
import type { BrktSettings } from './settings.ts';
import {
  BRKT3_MIN_BARS,
  BRKT3_MIN_VOLUME_USD,
  BRKT3_OI_LOOKBACK_HOURS,
  checkOpenTradeExit,
  evaluateBrktBar,
  passesContractOiGate,
  passesTakerFlowGate,
  smaAtr,
} from './strategy.ts';
import { brktBreakEven, brktResultOf } from './trades.ts';

const HOUR = 3_600_000;
const DAY = 86_400_000;
const YEAR = 365 * DAY;
const WARMUP_HOURS = 48 * HOUR;
const TRY_AGAIN = 10 * 60_000;
const MIN_HISTORY_VOLUME = BRKT3_MIN_VOLUME_USD;

export interface BrktPastTrade {
  side: Side;
  entry: number;
  stopLoss: number;
  takeProfit: number;
  slPct: number;
  tpPct: number;
  time: number;
  closedAt: number | null;
  won: boolean | null;
  r: number | null;
  confidenceScore: number | null;
  confidenceTier: BrktConfidenceTier | null;
  checks: BrktConfidenceChecks | null;
  oiChange12h: number | null;
  takerBuyRatio: number | null;
}

/** One-year Brkt history for a single coin, newest first (brktHistory/{symbol}). */
export interface BrktHistoryDocument {
  symbol: string;
  updatedAt: number;
  since: number;
  breakEven: number;
  trades: BrktPastTrade[];
}

export interface BrktOpenHistoryTrade {
  side: Side;
  entry: number;
  stopLoss: number;
  takeProfit: number;
  slPct: number;
  tpPct: number;
  openedAt: number;
  confidenceScore: number | null;
  confidenceTier: BrktConfidenceTier | null;
  checks: BrktConfidenceChecks | null;
  oiChange12h: number | null;
  takerBuyRatio: number | null;
}

export interface BrktFloorBook {
  open: BrktOpenHistoryTrade | null;
  shadowOpen: BrktOpenHistoryTrade | null;
  closed: BrktPastTrade[];
}

export interface BrktReplayResult {
  since: number;
  lastCandle: number;
  open: BrktOpenHistoryTrade | null;
  shadowOpen?: BrktOpenHistoryTrade | null;
  closed: BrktPastTrade[];
  byMinConf?: Record<BrktMinConfidence, BrktFloorBook>;
}

const FLOORS: readonly BrktMinConfidence[] = ['LOW', 'MED', 'HIGH'];

function emptyFloorBooks(): Record<BrktMinConfidence, BrktFloorBook> {
  return {
    LOW: { open: null, shadowOpen: null, closed: [] },
    MED: { open: null, shadowOpen: null, closed: [] },
    HIGH: { open: null, shadowOpen: null, closed: [] },
  };
}

function cloneOpenTrade(slot: BrktOpenHistoryTrade | null | undefined): BrktOpenHistoryTrade | null {
  if (!slot) return null;
  return { ...slot, checks: slot.checks ? { ...slot.checks } : null };
}

function ensureFloorBooks(replay: BrktReplayResult): Record<BrktMinConfidence, BrktFloorBook> {
  if (replay.byMinConf) return replay.byMinConf;
  const books: Record<BrktMinConfidence, BrktFloorBook> = {
    LOW: {
      open: cloneOpenTrade(replay.open),
      shadowOpen: cloneOpenTrade(replay.shadowOpen),
      closed: [...replay.closed],
    },
    MED: {
      open: cloneOpenTrade(replay.open),
      shadowOpen: cloneOpenTrade(replay.shadowOpen),
      closed: [...replay.closed],
    },
    HIGH: {
      open: cloneOpenTrade(replay.open),
      shadowOpen: cloneOpenTrade(replay.shadowOpen),
      closed: [...replay.closed],
    },
  };
  replay.byMinConf = books;
  return books;
}

function closeSlot(slot: BrktOpenHistoryTrade, won: boolean, closedAt: number): BrktPastTrade {
  const r = Math.round(brktResultOf(won, slot.slPct, slot.tpPct) * 100) / 100;
  return {
    side: slot.side,
    entry: slot.entry,
    stopLoss: slot.stopLoss,
    takeProfit: slot.takeProfit,
    slPct: slot.slPct,
    tpPct: slot.tpPct,
    time: slot.openedAt,
    closedAt,
    won,
    r,
    confidenceScore: slot.confidenceScore,
    confidenceTier: slot.confidenceTier,
    checks: slot.checks ? { ...slot.checks } : null,
    oiChange12h: slot.oiChange12h,
    takerBuyRatio: slot.takerBuyRatio,
  };
}

function openSlotAsPastTrade(slot: BrktOpenHistoryTrade): BrktPastTrade {
  return {
    side: slot.side,
    entry: slot.entry,
    stopLoss: slot.stopLoss,
    takeProfit: slot.takeProfit,
    slPct: slot.slPct,
    tpPct: slot.tpPct,
    time: slot.openedAt,
    closedAt: null,
    won: null,
    r: null,
    confidenceScore: slot.confidenceScore,
    confidenceTier: slot.confidenceTier,
    checks: slot.checks ? { ...slot.checks } : null,
    oiChange12h: slot.oiChange12h,
    takerBuyRatio: slot.takerBuyRatio,
  };
}

export type ReplayBrktCoin = (
  symbol: string,
  settings: BrktSettings,
  rules: PriceRules,
  now: number,
) => Promise<BrktReplayResult | null>;

// Keep replay key independent of minConfidence / confidenceSizing / tierMult so toggling confidence avoids a full REST replay.
// Bump prefix to v3 so Brkt3 (R24 + V50 + CTOI12M5 + Taker52) histories cleanly replace legacy Brkt2 docs.
const keyOf = (s: BrktSettings): string =>
  JSON.stringify([
    'v3',
    s.atrLen,
    s.atrMult,
    s.rr,
    s.minSl,
    s.maxSl,
    s.altFilter,
    s.btcFilter,
    s.btcRiseFilter,
  ]);

/**
 * Unmasked Pass-1 scan collecting every raw R24 + V50 + Taker52 breakout bar openTime (ignoring open-trade masking)
 * so OI-rejected bars in Pass 2 never starve subsequent breakout bars of L/S and Contract OI data.
 */
export function collectBrkt3CandidateBarTimes(
  candles1h: Candle[],
  daily: Candle[],
  btcDaily: Candle[],
  altDaily: Candle[][],
  settings: BrktSettings,
  rules: PriceRules,
  from: number,
): number[] {
  if (candles1h.length < BRKT3_MIN_BARS) return [];
  const dayByStart = new Map<number, Candle>();
  for (const c of daily) dayByStart.set(startOfDay(c.openTime), c);
  const marketByDay = buildMarketByDay(btcDaily, altDaily);
  const neutralMarket: Market = { alt14: 0, btc7: 0, btc30: 0 };
  const atr = smaAtr(candles1h, settings.atrLen);

  const out: number[] = [];
  for (let i = BRKT3_MIN_BARS - 1; i < candles1h.length; i++) {
    const bar = candles1h[i];
    if (bar.openTime < from) continue;
    const day = startOfDay(bar.openTime);
    const yest = dayByStart.get(day - DAY);
    if (!yest || yest.quoteVolume < MIN_HISTORY_VOLUME) continue;
    const market = marketByDay.get(day) ?? neutralMarket;
    const signal = evaluateBrktBar({ candles: candles1h, index: i, market, settings, rules, atr });
    if (!signal) continue;
    if (!passesTakerFlowGate(signal.side, signal.bar).passed) continue;
    out.push(bar.openTime);
  }
  return out;
}

/** Replays a coin's 1h candles under Brkt3 rules (R24, V50, Taker52, CTOI12M5, and lagged L/S ratios). */
export function replayBrktCandles(
  candles1h: Candle[],
  daily: Candle[],
  btcDaily: Candle[],
  altDaily: Candle[][],
  settings: BrktSettings,
  rules: PriceRules,
  from: number,
  lsByBarTime?: Map<number, number>,
  oiByBarTime?: Map<number, number>,
): BrktReplayResult | null {
  if (candles1h.length < BRKT3_MIN_BARS) return null;
  const dayByStart = new Map<number, Candle>();
  for (const c of daily) dayByStart.set(startOfDay(c.openTime), c);

  const marketByDay = buildMarketByDay(btcDaily, altDaily);
  const neutralMarket: Market = { alt14: 0, btc7: 0, btc30: 0 };
  const atr = smaAtr(candles1h, settings.atrLen);

  const byMinConf = emptyFloorBooks();
  let since = from;

  for (let i = BRKT3_MIN_BARS - 1; i < candles1h.length; i++) {
    const bar = candles1h[i];
    if (bar.openTime < from) continue;
    if (since === from && i === BRKT3_MIN_BARS - 1) since = Math.max(from, bar.openTime);

    for (const floor of FLOORS) {
      const book = byMinConf[floor];
      if (book.open) {
        const exit = checkOpenTradeExit(book.open, bar);
        if (exit) {
          book.closed.push(closeSlot(book.open, exit.won, exit.closedAt + 1));
          book.open = null;
        }
      }
      if (book.shadowOpen) {
        const exit = checkOpenTradeExit(book.shadowOpen, bar);
        if (exit) {
          book.closed.push(closeSlot(book.shadowOpen, exit.won, exit.closedAt + 1));
          book.shadowOpen = null;
        }
      }
    }

    if (FLOORS.some((floor) => !byMinConf[floor].open)) {
      const day = startOfDay(bar.openTime);
      const yest = dayByStart.get(day - DAY);
      if (!yest || yest.quoteVolume < MIN_HISTORY_VOLUME) continue;
      const market = marketByDay.get(day) ?? neutralMarket;
      const signal = evaluateBrktBar({
        candles: candles1h,
        index: i,
        market,
        settings,
        rules,
        atr,
      });
      if (signal) {
        const takerGate = passesTakerFlowGate(signal.side, signal.bar);
        if (!takerGate.passed) continue;
        const oiNow = oiByBarTime?.get(bar.openTime) ?? null;
        const oiPrev = oiByBarTime?.get(bar.openTime - BRKT3_OI_LOOKBACK_HOURS * HOUR) ?? null;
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
          atrMult: settings.atrMult,
          maxSl: settings.maxSl,
          yestQuoteVolume: yest.quoteVolume,
          rank: 0,
          globAcc: lsByBarTime?.get(bar.openTime) ?? null,
        });
        const oiChange12h =
          oiGate.oiChange12h !== null ? Math.round(oiGate.oiChange12h * 10_000) / 10_000 : null;
        const takerBuyRatio =
          takerGate.takerBuyRatio !== null ? Math.round(takerGate.takerBuyRatio * 10_000) / 10_000 : null;
        for (const floor of FLOORS) {
          const book = byMinConf[floor];
          if (book.open) continue;
          const entry: BrktOpenHistoryTrade = {
            side: signal.side,
            entry: signal.prices.entry,
            stopLoss: signal.prices.stopLoss,
            takeProfit: signal.prices.takeProfit,
            slPct: signal.slPct,
            tpPct: signal.tpPct,
            openedAt: signal.openedAt,
            confidenceScore: conf.score,
            confidenceTier: conf.tier,
            checks: { ...conf.checks },
            oiChange12h,
            takerBuyRatio,
          };
          if (meetsBrkt3Confidence(conf, floor)) {
            book.open = entry;
          } else if (!book.shadowOpen) {
            book.shadowOpen = entry;
          }
        }
      }
    }
  }

  const firstChecked = candles1h.find((c) => c.openTime >= from)?.openTime ?? from;
  const active = byMinConf[settings.minConfidence];
  return {
    since: Math.max(from, firstChecked),
    lastCandle: candles1h.at(-1)!.openTime,
    open: active.open,
    shadowOpen: active.shadowOpen,
    closed: active.closed,
    byMinConf,
  };
}

function buildMarketByDay(btcDaily: Candle[], altDaily: Candle[][]): Map<number, Market> {
  const out = new Map<number, Market>();
  if (btcDaily.length < MARKET_DAYS || altDaily.some((a) => a.length < MARKET_DAYS)) return out;
  const btcIndex = new Map<number, number>();
  btcDaily.forEach((c, i) => btcIndex.set(startOfDay(c.openTime), i));
  const altIndexes = altDaily.map((arr) => {
    const map = new Map<number, number>();
    arr.forEach((c, i) => map.set(startOfDay(c.openTime), i));
    return map;
  });

  for (let i = MARKET_DAYS - 1; i < btcDaily.length; i++) {
    const yestDay = startOfDay(btcDaily[i].openTime);
    const btcSlice = btcDaily.slice(i - (MARKET_DAYS - 1), i + 1);
    const altSlices: Candle[][] = [];
    let ok = true;
    for (let k = 0; k < altDaily.length; k++) {
      const ai = altIndexes[k].get(yestDay);
      if (ai === undefined || ai < MARKET_DAYS - 1) {
        ok = false;
        break;
      }
      altSlices.push(altDaily[k].slice(ai - (MARKET_DAYS - 1), ai + 1));
    }
    if (ok) out.set(yestDay + DAY, readMarket(btcSlice, altSlices));
  }
  return out;
}

interface State {
  key: string;
  replay: BrktReplayResult;
}

export interface BrktHistoryCheck {
  symbol: string;
  closed1h: Candle[];
  /** Optional forming 1h candle for minute-by-minute live exit detection matching BrktWatcher. */
  live1h?: Candle | null;
  prevHigh: number;
  prevLow: number;
  yestVolume: number;
  /** Optional finalized daily candles (and scanDay) so cross-midnight catch-up uses each bar's prior UTC day. */
  daily?: Candle[];
  scanDay?: number;
  marketForDay?: (day: number) => Market;
  market: Market;
  /** Optional Global Account L/S ratios keyed by signal bar open time [t] for incremental live updates. */
  lsByBarTime?: Map<number, number>;
  /** Optional Contract Open Interest keyed by signal bar open time [t] for incremental live updates. */
  oiByBarTime?: Map<number, number>;
  rules: PriceRules;
  settings: BrktSettings;
  now: number;
}

/** Maintains 1-year Brkt3 coin history for every listed or watched Brkt coin. */
export class BrktCoinHistory {
  private readonly states = new Map<string, State>();
  private readonly waiting = new Map<string, { settings: BrktSettings; rules: PriceRules }>();
  private readonly shownFloor = new WeakMap<State, BrktMinConfidence>();
  private readonly failedAt = new Map<string, number>();
  private readonly replayCoin: ReplayBrktCoin;
  private readonly log: (text: string) => void;
  private working: Promise<void> | null = null;

  constructor(replayCoin: ReplayBrktCoin, log: (text: string) => void = () => {}) {
    this.replayCoin = replayCoin;
    this.log = log;
  }

  /**
   * Returns new closed breakout bar timestamps strictly after lastCandle that are missing cached OI or L/S metrics.
   * Ignores open-trade masking so incremental history never fails closed when checkBarEntry skips a bar.
   */
  neededMetricBars({
    symbol,
    closed1h,
    yestVolume,
    daily,
    scanDay,
    marketForDay,
    market,
    lsByBarTime,
    oiByBarTime,
    rules,
    settings,
  }: BrktHistoryCheck): number[] {
    const state = this.states.get(symbol);
    const key = keyOf(settings);
    const first = closed1h[0]?.openTime ?? Infinity;
    const spansOldDays =
      state !== undefined &&
      scanDay !== undefined &&
      closed1h.some((b) => b.openTime > state.replay.lastCandle && startOfDay(b.openTime) < scanDay - DAY);
    if (!state || state.key !== key || state.replay.lastCandle < first || spansOldDays) return [];

    const needed: number[] = [];
    const atr = smaAtr(closed1h, settings.atrLen);
    const dayByStart = daily ? new Map(daily.map((c) => [startOfDay(c.openTime), c])) : null;
    for (let i = BRKT3_MIN_BARS - 1; i < closed1h.length; i++) {
      const bar = closed1h[i];
      if (bar.openTime <= state.replay.lastCandle) continue;
      const barDay = startOfDay(bar.openTime);
      let barYestVolume = yestVolume;
      if (scanDay !== undefined && barDay !== scanDay && dayByStart) {
        const yest = dayByStart.get(barDay - DAY);
        barYestVolume = yest?.quoteVolume ?? 0;
      }
      if (barYestVolume < MIN_HISTORY_VOLUME) continue;
      const barMarket = marketForDay ? marketForDay(barDay) : market;
      const signal = evaluateBrktBar({
        candles: closed1h,
        index: i,
        market: barMarket,
        settings,
        rules,
        atr,
      });
      const takerGate = signal ? passesTakerFlowGate(signal.side, signal.bar) : null;
      if (!signal || !takerGate?.passed) continue;
      const prevOiTime = bar.openTime - BRKT3_OI_LOOKBACK_HOURS * HOUR;
      if (
        !oiByBarTime?.has(bar.openTime) ||
        !oiByBarTime?.has(prevOiTime) ||
        !lsByBarTime?.has(bar.openTime)
      ) {
        needed.push(bar.openTime);
      }
    }
    return needed;
  }

  update({
    symbol,
    closed1h,
    live1h,
    yestVolume,
    daily,
    scanDay,
    marketForDay,
    market,
    lsByBarTime,
    oiByBarTime,
    rules,
    settings,
    now,
  }: BrktHistoryCheck): BrktHistoryDocument | null {
    const state = this.states.get(symbol);
    const key = keyOf(settings);
    const first = closed1h[0]?.openTime ?? Infinity;
    const spansOldDays =
      state !== undefined &&
      scanDay !== undefined &&
      closed1h.some((b) => b.openTime > state.replay.lastCandle && startOfDay(b.openTime) < scanDay - DAY);
    if (!state || state.key !== key || state.replay.lastCandle < first || spansOldDays) {
      this.states.delete(symbol);
      if (now - (this.failedAt.get(symbol) ?? 0) > TRY_AGAIN) this.request(symbol, settings, rules, now);
      return null;
    }

    const activeFloor = settings.minConfidence;
    const floorSwitchedOrNew = this.shownFloor.get(state) !== activeFloor;
    const byMinConf = ensureFloorBooks(state.replay);
    let activeFloorChanged = false;
    const atr = smaAtr(closed1h, settings.atrLen);
    const dayByStart = daily ? new Map(daily.map((c) => [startOfDay(c.openTime), c])) : null;
    for (let i = BRKT3_MIN_BARS - 1; i < closed1h.length; i++) {
      const bar = closed1h[i];
      if (bar.openTime <= state.replay.lastCandle) continue;
      for (const floor of FLOORS) {
        const book = byMinConf[floor];
        if (book.open) {
          const exit = checkOpenTradeExit(book.open, bar);
          if (exit) {
            book.closed.push(closeSlot(book.open, exit.won, exit.closedAt + 1));
            book.open = null;
            if (floor === activeFloor) activeFloorChanged = true;
          }
        }
        if (book.shadowOpen) {
          const exit = checkOpenTradeExit(book.shadowOpen, bar);
          if (exit) {
            book.closed.push(closeSlot(book.shadowOpen, exit.won, exit.closedAt + 1));
            book.shadowOpen = null;
            if (floor === activeFloor) activeFloorChanged = true;
          }
        }
      }
      if (FLOORS.some((floor) => !byMinConf[floor].open)) {
        const barDay = startOfDay(bar.openTime);
        let barYestVolume = yestVolume;
        if (scanDay !== undefined && barDay !== scanDay && dayByStart) {
          const yest = dayByStart.get(barDay - DAY);
          barYestVolume = yest?.quoteVolume ?? 0;
        }
        const barMarket = marketForDay ? marketForDay(barDay) : market;
        if (barYestVolume >= MIN_HISTORY_VOLUME) {
          const signal = evaluateBrktBar({
            candles: closed1h,
            index: i,
            market: barMarket,
            settings,
            rules,
            atr,
          });
          const takerGate = signal ? passesTakerFlowGate(signal.side, signal.bar) : null;
          if (signal && takerGate?.passed) {
            const oiNow = oiByBarTime?.get(bar.openTime) ?? null;
            const oiPrev = oiByBarTime?.get(bar.openTime - BRKT3_OI_LOOKBACK_HOURS * HOUR) ?? null;
            const oiGate = passesContractOiGate(oiNow, oiPrev);
            if (oiGate.passed) {
              const conf = scoreBrktConfidence({
                side: signal.side,
                barOpen: signal.bar.open,
                barHigh: signal.bar.high,
                barLow: signal.bar.low,
                barClose: signal.bar.close,
                level: signal.level,
                atr: signal.atrValue,
                atrMult: settings.atrMult,
                maxSl: settings.maxSl,
                yestQuoteVolume: barYestVolume,
                rank: 0,
                globAcc: lsByBarTime?.get(bar.openTime) ?? null,
              });
              const oiChange12h =
                oiGate.oiChange12h !== null ? Math.round(oiGate.oiChange12h * 10_000) / 10_000 : null;
              const takerBuyRatio =
                takerGate.takerBuyRatio !== null
                  ? Math.round(takerGate.takerBuyRatio * 10_000) / 10_000
                  : null;
              for (const floor of FLOORS) {
                const book = byMinConf[floor];
                if (book.open) continue;
                const entry: BrktOpenHistoryTrade = {
                  side: signal.side,
                  entry: signal.prices.entry,
                  stopLoss: signal.prices.stopLoss,
                  takeProfit: signal.prices.takeProfit,
                  slPct: signal.slPct,
                  tpPct: signal.tpPct,
                  openedAt: signal.openedAt,
                  confidenceScore: conf.score,
                  confidenceTier: conf.tier,
                  checks: { ...conf.checks },
                  oiChange12h,
                  takerBuyRatio,
                };
                if (meetsBrkt3Confidence(conf, floor)) {
                  book.open = entry;
                  if (floor === activeFloor) activeFloorChanged = true;
                } else if (!book.shadowOpen) {
                  book.shadowOpen = entry;
                  if (floor === activeFloor) activeFloorChanged = true;
                }
              }
            }
          }
        }
      }
      state.replay.lastCandle = bar.openTime;
    }

    if (live1h) {
      for (const floor of FLOORS) {
        const book = byMinConf[floor];
        for (const slot of ['open', 'shadowOpen'] as const) {
          const trade = book[slot];
          if (!trade || live1h.openTime < trade.openedAt) continue;
          if (live1h.openTime === trade.openedAt && now - trade.openedAt < 60_000) continue;
          const exit = checkOpenTradeExit(trade, live1h, now);
          if (!exit) continue;
          book.closed.push(closeSlot(trade, exit.won, exit.closedAt));
          book[slot] = null;
          if (floor === activeFloor) activeFloorChanged = true;
        }
      }
    }

    const activeBook = byMinConf[activeFloor];
    state.replay.open = activeBook.open;
    state.replay.shadowOpen = activeBook.shadowOpen;
    state.replay.closed = activeBook.closed;

    if (!floorSwitchedOrNew && !activeFloorChanged) return null;
    this.shownFloor.set(state, activeFloor);
    return documentOf(symbol, state.replay, settings, now);
  }

  keepOnly(symbols: Set<string>): void {
    for (const symbol of [...this.states.keys(), ...this.waiting.keys()]) {
      if (symbols.has(symbol)) continue;
      this.states.delete(symbol);
      this.waiting.delete(symbol);
    }
  }

  async idle(): Promise<void> {
    while (this.working) await this.working;
  }

  private request(symbol: string, settings: BrktSettings, rules: PriceRules, now: number): void {
    const waiting = this.waiting.get(symbol);
    if (waiting && keyOf(waiting.settings) === keyOf(settings)) return;
    this.waiting.delete(symbol);
    this.waiting.set(symbol, { settings, rules });
    this.working ??= this.work(now).finally(() => (this.working = null));
  }

  private async work(now: number): Promise<void> {
    const started = Date.now();
    for (const [symbol, job] of this.waiting) {
      try {
        const found = await this.replayCoin(symbol, job.settings, job.rules, now + Date.now() - started);
        if (this.waiting.get(symbol) !== job) continue;
        if (!found) throw new Error('Binance has no 1h candles');
        this.waiting.delete(symbol);
        this.failedAt.delete(symbol);
        this.states.set(symbol, { key: keyOf(job.settings), replay: found });
        this.log(`History of ${symbol}: ${found.closed.length} trades in a year`);
      } catch (error) {
        this.waiting.delete(symbol);
        this.failedAt.set(symbol, now);
        this.log(`History of ${symbol} failed: ${error instanceof Error ? error.message : error}`);
      }
    }
  }
}

function documentOf(
  symbol: string,
  replay: BrktReplayResult,
  settings: BrktSettings,
  now: number,
): BrktHistoryDocument {
  const book = replay.byMinConf?.[settings.minConfidence] ?? {
    open: replay.open,
    shadowOpen: replay.shadowOpen ?? null,
    closed: replay.closed,
  };
  const all: BrktPastTrade[] = [...book.closed];
  if (book.open) all.push(openSlotAsPastTrade(book.open));
  if (book.shadowOpen) all.push(openSlotAsPastTrade(book.shadowOpen));
  return {
    symbol,
    updatedAt: now,
    since: Math.max(replay.since, now - YEAR),
    breakEven: brktBreakEven(settings),
    trades: all.filter((t) => t.time >= now - YEAR).sort((a, b) => b.time - a.time),
  };
}

/** Fetches 1 year of 1h candles, daily market filters, and exact L/S ratios for candidate signal bars. */
export function binanceBrktReplay(): ReplayBrktCoin {
  let dailyMarket: { day: number; btc: Candle[]; alts: Candle[][] } | null = null;
  const closedDays = async (symbol: string, now: number) => {
    await waitForRoom();
    return splitLive(await fetchCandles({ symbol, interval: '1d', limit: 400 }), now).closed;
  };
  return async (symbol, settings, rules, now) => {
    const from = now - YEAR;
    await waitForRoom();
    const h1 = splitLive(await fetchRange(symbol, '1h', from - WARMUP_HOURS, now), now).closed;
    await waitForRoom();
    const daily = await closedDays(symbol, now);
    if (dailyMarket?.day !== startOfDay(now)) {
      const [btc, ...alts] = await pool(['BTCUSDT', ...ALTCOINS], 3, (s) => closedDays(s, now));
      dailyMarket = { day: startOfDay(now), btc, alts };
    }
    // Pass 1 (unmasked): locate every raw R24 + V50 + Taker52 breakout bar openTime so OI rejects never mask later bars.
    if (h1.length < BRKT3_MIN_BARS) return null;
    const candidateBarTimes = collectBrkt3CandidateBarTimes(
      h1,
      daily,
      dailyMarket.btc,
      dailyMarket.alts,
      settings,
      rules,
      from,
    );
    if (candidateBarTimes.length === 0) {
      const firstChecked = h1.find((c) => c.openTime >= from)?.openTime ?? from;
      return {
        since: Math.max(from, firstChecked),
        lastCandle: h1.at(-1)!.openTime,
        open: null,
        shadowOpen: null,
        closed: [],
        byMinConf: emptyFloorBooks(),
      };
    }
    const { ls, oi } = await fetchBrktMetricsForSignalBars(symbol, candidateBarTimes, now);
    return replayBrktCandles(h1, daily, dailyMarket.btc, dailyMarket.alts, settings, rules, from, ls, oi);
  };
}
