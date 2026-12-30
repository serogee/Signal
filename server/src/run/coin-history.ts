import { once } from 'node:events';
import { Worker } from 'node:worker_threads';
import { Archive } from '../binance/archive.ts';
import { fetchRange } from '../binance/candle-cache.ts';
import { fetchCandles, pool, waitForBackgroundRoom } from '../binance/client.ts';
import { roundPrice, type PriceRules } from '../price.ts';
import type { PastTrade, Replay, ReplaySettings } from '../results/replay.ts';
import type { ReplayJob } from '../results/replay-worker.ts';
import { breakEven, resultOf } from '../results/trades.ts';
import { ALTCOINS } from '../scan/market.ts';
import { startOfDay } from '../scan/pick-coins.ts';
import type { Candle } from '../strategy/candles.ts';
import { splitLive } from '../strategy/candles.ts';
import { follow, type CoinMemory } from '../strategy/follow.ts';
import type { Analysis, BlockReason, Side } from '../strategy/setup.ts';

const DAY = 86_400_000;
const YEAR = 365 * DAY;
/** Trend Magic on 1h candles needs weeks of earlier candles to settle. */
const SETTLE = 35 * DAY;
const TRY_AGAIN = 10 * 60_000;

/** Every signal of a coin in the last year, also from days when it was not in the list. Newest first. */
export interface HistoryDocument {
  symbol: string;
  updatedAt: number;
  /** The first moment that was checked. Less than a year ago for a young coin. */
  since: number;
  breakEven: number;
  /** [closedAt], [won], and [r] are null while a trade is open. */
  trades: {
    side: Side;
    entry: number;
    stopLoss: number;
    takeProfit: number;
    time: number;
    closedAt: number | null;
    won: boolean | null;
    r: number | null;
    decimals: number;
  }[];
}

export type ReplayCoin = (symbol: string, settings: ReplaySettings, now: number) => Promise<Replay | null>;

interface State {
  key: string;
  since: number;
  memory: CoinMemory;
  closed: PastTrade[];
}

export interface HistoryCheck {
  symbol: string;
  analysis: Analysis;
  rules: PriceRules;
  settings: ReplaySettings;
  blockReason: BlockReason;
  now: number;
}

const keyOf = (s: ReplaySettings): string =>
  JSON.stringify([s.bigger, s.stopLoss, s.takeProfit, s.altFilter, s.btcFilter, s.btcRiseFilter]);

/** Keeps the last year of each followed coin: one replay of old candles, and then every new candle. */
export class CoinHistory {
  private readonly states = new Map<string, State>();
  private readonly waiting = new Map<string, ReplaySettings>();
  /** The states that the app has already got once. */
  private readonly shown = new WeakSet<State>();
  private readonly failedAt = new Map<string, number>();
  private readonly replayCoin: ReplayCoin;
  private readonly log: (text: string) => void;
  private working: Promise<void> | null = null;

  constructor(replayCoin: ReplayCoin, log: (text: string) => void = () => {}) {
    this.replayCoin = replayCoin;
    this.log = log;
  }

  /** Adds the newest candles of a coin. Returns a document when something changed. */
  update({ symbol, analysis, rules, settings, blockReason, now }: HistoryCheck): HistoryDocument | null {
    const state = this.states.get(symbol);
    const key = keyOf(settings);
    const first = analysis.candles[0]?.openTime ?? Infinity;
    // After a long pause, the candles between the two are missing.
    if (!state || state.key !== key || state.memory.candle < first) {
      this.states.delete(symbol);
      if (now - (this.failedAt.get(symbol) ?? 0) > TRY_AGAIN) this.request(symbol, settings, now);
      return null;
    }
    const isNew = !this.shown.has(state);
    const before = state.memory.trade;
    const { stopLoss, takeProfit, risk, bigger } = settings;
    const { memory, events } = follow(state.memory, analysis, {
      ...{ now, bigger, freshFor: 0, terms: { stopLoss, takeProfit, risk }, blockReason },
    });
    state.memory = memory;
    const closed = events.filter((e) => e.type === 'CLOSED');
    state.closed.push(...closed.map(({ trade, time, won }) => ({ trade, closedAt: time, won })));
    if (!isNew && closed.length === 0 && before?.candle === memory.trade?.candle) return null;
    this.shown.add(state);
    return documentOf(symbol, state, rules, settings, now);
  }

  /** Forgets the coins that are not followed anymore. */
  keepOnly(symbols: Set<string>): void {
    for (const symbol of [...this.states.keys(), ...this.waiting.keys()]) {
      if (symbols.has(symbol)) continue;
      this.states.delete(symbol);
      this.waiting.delete(symbol);
    }
  }

  /** Done when no replay is left to do. */
  async idle(): Promise<void> {
    while (this.working) await this.working;
  }

  private request(symbol: string, settings: ReplaySettings, now: number): void {
    const waiting = this.waiting.get(symbol);
    if (waiting && keyOf(waiting) === keyOf(settings)) return;
    // Added at the end again, so that a replay with the old settings is not the last one.
    this.waiting.delete(symbol);
    this.waiting.set(symbol, settings);
    this.working ??= this.work(now).finally(() => (this.working = null));
  }

  /** One coin at a time, because each takes all of one processor. */
  private async work(now: number): Promise<void> {
    const started = Date.now();
    for (const [symbol, settings] of this.waiting) {
      try {
        const found = await this.replayCoin(symbol, settings, now + Date.now() - started);
        // The settings may have changed, or the coin may have left, in the meantime.
        if (this.waiting.get(symbol) !== settings) continue;
        if (!found) throw new Error('Binance has no candles');
        this.waiting.delete(symbol);
        this.failedAt.delete(symbol);
        this.states.set(symbol, { key: keyOf(settings), ...found });
        this.log(`History of ${symbol}: ${found.closed.length} trades in a year`);
      } catch (error) {
        this.waiting.delete(symbol);
        this.failedAt.set(symbol, now);
        this.log(`The history of ${symbol} failed: ${error instanceof Error ? error.message : error}`);
      }
    }
  }
}

function documentOf(
  symbol: string,
  { since, closed, memory }: State,
  rules: PriceRules,
  settings: ReplaySettings,
  now: number,
): HistoryDocument {
  const all: PastTrade[] = memory.trade
    ? [...closed, { trade: memory.trade, closedAt: null, won: null }]
    : closed;
  return {
    ...{ symbol, updatedAt: now, since: Math.max(since, now - YEAR), breakEven: breakEven(settings) },
    trades: all
      .filter(({ trade }) => trade.openedAt >= now - YEAR)
      .map(({ trade, closedAt, won }) => {
        const { side, openedAt: time } = trade;
        const r =
          closedAt !== null && won !== null ? Math.round(resultOf(won, trade.terms) * 100) / 100 : null;
        return {
          side,
          entry: roundPrice(trade.entry, rules),
          stopLoss: roundPrice(trade.stopLoss, rules),
          takeProfit: roundPrice(trade.takeProfit, rules),
          time,
          closedAt,
          won,
          r,
          decimals: rules.decimals,
        };
      })
      .reverse(),
  };
}

/** Replays a year from Binance's files. [folder] keeps them for the next time. */
export function archiveReplay(folder: string): ReplayCoin {
  const archive = new Archive(folder);
  let daily: { day: number; btc: Candle[]; alts: Candle[][] } | null = null;
  const closedDays = async (symbol: string, now: number) => {
    await waitForBackgroundRoom();
    return splitLive(await fetchCandles({ symbol, interval: '1d', limit: 400 }), now).closed;
  };
  return async (symbol, settings, now) => {
    const from = now - YEAR;
    const files = await archive.files(symbol, from - SETTLE, now);
    // A coin without any file was listed in the last days.
    const until = files.length > 0 ? Math.max(...files.map((f) => f.until)) : now - 5 * DAY;
    await waitForBackgroundRoom();
    const recent = splitLive(await fetchRange(symbol, '1m', until, now), now).closed;
    if (daily?.day !== startOfDay(now)) {
      const [btc, ...alts] = await pool(['BTCUSDT', ...ALTCOINS], 3, (s) => closedDays(s, now));
      daily = { day: startOfDay(now), btc, alts };
    }
    const { btc, alts } = daily;
    const job: ReplayJob = { files: files.map((f) => f.path), recent, btc, alts, settings, from };
    const worker = new Worker(new URL('../results/replay-worker.ts', import.meta.url), { workerData: job });
    const [result] = (await once(worker, 'message')) as [Replay | null];
    return result;
  };
}
