import { fetchRange } from '../binance/candle-cache.ts';
import { fetchCandles, fetchLongShortForSignalBars, pool, waitForRoom } from '../binance/client.ts';
import type { PriceRules } from '../price.ts';
import { ALTCOINS, MARKET_DAYS, readMarket, type Market } from '../scan/market.ts';
import { startOfDay } from '../scan/pick-coins.ts';
import { splitLive, type Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';
import { scoreBrktConfidence, type BrktConfidenceChecks, type BrktConfidenceTier } from './confidence.ts';
import type { BrktSettings } from './settings.ts';
import { checkOpenTradeExit, evaluateBrktBar, smaAtr } from './strategy.ts';
import { brktBreakEven, brktResultOf } from './trades.ts';

const DAY = 86_400_000;
const YEAR = 365 * DAY;
const WARMUP_HOURS = 48 * 3_600_000;
const TRY_AGAIN = 10 * 60_000;
const MIN_HISTORY_VOLUME = 20_000_000;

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
}

/** One-year Brkt history for a single coin, newest first (brktHistory/{symbol}). */
export interface BrktHistoryDocument {
  symbol: string;
  updatedAt: number;
  since: number;
  breakEven: number;
  trades: BrktPastTrade[];
}

export interface BrktReplayResult {
  since: number;
  lastCandle: number;
  open: {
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
  } | null;
  closed: BrktPastTrade[];
}

export type ReplayBrktCoin = (
  symbol: string,
  settings: BrktSettings,
  rules: PriceRules,
  now: number,
) => Promise<BrktReplayResult | null>;

// Keep replay key independent of minConfidence / confidenceSizing / tierMult so toggling confidence avoids a full REST replay.
// Bump prefix to v2 so Brkt2 5-point L/S histories cleanly replace legacy 4-point brktHistory docs.
const keyOf = (s: BrktSettings): string =>
  JSON.stringify([
    'v2',
    s.atrLen,
    s.atrMult,
    s.rr,
    s.minSl,
    s.maxSl,
    s.altFilter,
    s.btcFilter,
    s.btcRiseFilter,
  ]);

/** Replays a coin's 1h candles against yesterday's UTC daily High/Low, historical market filters, and lagged L/S ratios. */
export function replayBrktCandles(
  candles1h: Candle[],
  daily: Candle[],
  btcDaily: Candle[],
  altDaily: Candle[][],
  settings: BrktSettings,
  rules: PriceRules,
  from: number,
  lsByBarTime?: Map<number, number>,
): BrktReplayResult | null {
  if (candles1h.length < 20) return null;
  const dayByStart = new Map<number, Candle>();
  for (const c of daily) dayByStart.set(startOfDay(c.openTime), c);

  const marketByDay = buildMarketByDay(btcDaily, altDaily);
  const neutralMarket: Market = { alt14: 0, btc7: 0, btc30: 0 };
  const atr = smaAtr(candles1h, settings.atrLen);

  let open: BrktReplayResult['open'] = null;
  const closed: BrktPastTrade[] = [];
  let since = from;

  for (let i = 15; i < candles1h.length; i++) {
    const bar = candles1h[i];
    if (bar.openTime < from) continue;
    if (since === from && i === 15) since = Math.max(from, bar.openTime);

    if (open) {
      const exit = checkOpenTradeExit(open, bar);
      if (exit) {
        const r = Math.round(brktResultOf(exit.won, open.slPct, open.tpPct) * 100) / 100;
        closed.push({
          side: open.side,
          entry: open.entry,
          stopLoss: open.stopLoss,
          takeProfit: open.takeProfit,
          slPct: open.slPct,
          tpPct: open.tpPct,
          time: open.openedAt,
          closedAt: exit.closedAt,
          won: exit.won,
          r,
          confidenceScore: open.confidenceScore,
          confidenceTier: open.confidenceTier,
          checks: open.checks ? { ...open.checks } : null,
        });
        open = null;
      }
    }

    if (!open) {
      const day = startOfDay(bar.openTime);
      const yest = dayByStart.get(day - DAY);
      if (!yest || yest.quoteVolume < MIN_HISTORY_VOLUME) continue;
      const market = marketByDay.get(day) ?? neutralMarket;
      const signal = evaluateBrktBar({
        candles: candles1h,
        index: i,
        prevHigh: yest.high,
        prevLow: yest.low,
        market,
        settings,
        rules,
        atr,
      });
      if (signal) {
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
        open = {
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
        };
      }
    }
  }

  const firstChecked = candles1h.find((c) => c.openTime >= from)?.openTime ?? from;
  return {
    since: Math.max(from, firstChecked),
    lastCandle: candles1h.at(-1)!.openTime,
    open,
    closed,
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
  rules: PriceRules;
  settings: BrktSettings;
  now: number;
}

/** Maintains 1-year Brkt coin history for every listed or watched Brkt coin. */
export class BrktCoinHistory {
  private readonly states = new Map<string, State>();
  private readonly waiting = new Map<string, { settings: BrktSettings; rules: PriceRules }>();
  private readonly shown = new WeakSet<State>();
  private readonly failedAt = new Map<string, number>();
  private readonly replayCoin: ReplayBrktCoin;
  private readonly log: (text: string) => void;
  private working: Promise<void> | null = null;

  constructor(replayCoin: ReplayBrktCoin, log: (text: string) => void = () => {}) {
    this.replayCoin = replayCoin;
    this.log = log;
  }

  update({
    symbol,
    closed1h,
    prevHigh,
    prevLow,
    yestVolume,
    daily,
    scanDay,
    marketForDay,
    market,
    lsByBarTime,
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

    const isNew = !this.shown.has(state);
    let changed = false;
    const atr = smaAtr(closed1h, settings.atrLen);
    const dayByStart = daily ? new Map(daily.map((c) => [startOfDay(c.openTime), c])) : null;
    for (let i = 15; i < closed1h.length; i++) {
      const bar = closed1h[i];
      if (bar.openTime <= state.replay.lastCandle) continue;
      if (state.replay.open) {
        const exit = checkOpenTradeExit(state.replay.open, bar);
        if (exit) {
          const r =
            Math.round(brktResultOf(exit.won, state.replay.open.slPct, state.replay.open.tpPct) * 100) / 100;
          state.replay.closed.push({
            side: state.replay.open.side,
            entry: state.replay.open.entry,
            stopLoss: state.replay.open.stopLoss,
            takeProfit: state.replay.open.takeProfit,
            slPct: state.replay.open.slPct,
            tpPct: state.replay.open.tpPct,
            time: state.replay.open.openedAt,
            closedAt: exit.closedAt,
            won: exit.won,
            r,
            confidenceScore: state.replay.open.confidenceScore,
            confidenceTier: state.replay.open.confidenceTier,
            checks: state.replay.open.checks ? { ...state.replay.open.checks } : null,
          });
          state.replay.open = null;
          changed = true;
        }
      }
      if (!state.replay.open) {
        const barDay = startOfDay(bar.openTime);
        let barPrevHigh = prevHigh;
        let barPrevLow = prevLow;
        let barYestVolume = yestVolume;
        if (scanDay !== undefined && barDay !== scanDay && dayByStart) {
          const yest = dayByStart.get(barDay - DAY);
          barPrevHigh = yest?.high ?? 0;
          barPrevLow = yest?.low ?? 0;
          barYestVolume = yest?.quoteVolume ?? 0;
        }
        const barMarket = marketForDay ? marketForDay(barDay) : market;
        if (barPrevHigh > 0 && barPrevLow > 0 && barYestVolume >= MIN_HISTORY_VOLUME) {
          const signal = evaluateBrktBar({
            candles: closed1h,
            index: i,
            prevHigh: barPrevHigh,
            prevLow: barPrevLow,
            market: barMarket,
            settings,
            rules,
            atr,
          });
          if (signal) {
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
            state.replay.open = {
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
            };
            changed = true;
          }
        }
      }
      state.replay.lastCandle = bar.openTime;
    }

    if (!isNew && !changed) return null;
    this.shown.add(state);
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
        this.log(`Brkt history of ${symbol}: ${found.closed.length} trades in a year`);
      } catch (error) {
        this.waiting.delete(symbol);
        this.failedAt.set(symbol, now);
        this.log(`Brkt history of ${symbol} failed: ${error instanceof Error ? error.message : error}`);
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
  const all: BrktPastTrade[] = replay.open
    ? [
        ...replay.closed,
        {
          side: replay.open.side,
          entry: replay.open.entry,
          stopLoss: replay.open.stopLoss,
          takeProfit: replay.open.takeProfit,
          slPct: replay.open.slPct,
          tpPct: replay.open.tpPct,
          time: replay.open.openedAt,
          closedAt: null,
          won: null,
          r: null,
          confidenceScore: replay.open.confidenceScore,
          confidenceTier: replay.open.confidenceTier,
          checks: replay.open.checks ? { ...replay.open.checks } : null,
        },
      ]
    : replay.closed;
  return {
    symbol,
    updatedAt: now,
    since: Math.max(replay.since, now - YEAR),
    breakEven: brktBreakEven(settings),
    trades: all.filter((t) => t.time >= now - YEAR).reverse(),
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
    // Pass 1: locate candidate breakout bar openTimes (typically 2-12/year) so we only fetch L/S for needed hours.
    const prelim = replayBrktCandles(h1, daily, dailyMarket.btc, dailyMarket.alts, settings, rules, from);
    if (!prelim) return null;
    const candidateBarTimes: number[] = [];
    for (const tr of prelim.closed) candidateBarTimes.push(tr.time - 3_600_000);
    if (prelim.open) candidateBarTimes.push(prelim.open.openedAt - 3_600_000);
    if (candidateBarTimes.length === 0) return prelim;
    const lsByBarTime = await fetchLongShortForSignalBars(symbol, candidateBarTimes, now);
    return replayBrktCandles(
      h1,
      daily,
      dailyMarket.btc,
      dailyMarket.alts,
      settings,
      rules,
      from,
      lsByBarTime,
    );
  };
}
