import type { CandleStream } from '../binance/candle-stream.ts';
import { fetchLiveFundingMap, pool, type LiveFunding } from '../binance/client.ts';
import type { PriceRules } from '../price.ts';
import { signalInputs } from '../results/inputs.ts';
import { summarize, type Summary } from '../results/summary.ts';
import type { Picked, PlacedOrder, TradeRecord } from '../results/trades.ts';
import { blockReason } from '../scan/market.ts';
import { pickCoins, startOfDay, type PickedCoin } from '../scan/pick-coins.ts';
import { fetchRules, scanMarket, type DayCache, type Scan } from '../scan/scan.ts';
import type { Settings } from '../settings.ts';
import { dropOrder, follow, type CoinEvent, type CoinMemory } from '../strategy/follow.ts';
import type { Analysis, Setup, Side } from '../strategy/setup.ts';
import { alertOf, newListAlert, type Alert } from './alerts.ts';
import { CoinFeed } from './coin-feed.ts';
import type { CoinHistory, HistoryDocument } from './coin-history.ts';
import { coinChart, coinView, liveDocument, scanDocument } from './documents.ts';
import type { ChartDocument, CoinView, LiveDocument, ScanDocument } from './documents.ts';

const MAX_WATCHED = 20;
const CHART_COINS = 4;
const KEEP_RESULTS = 32 * 86_400_000;
/** Trades are kept longer, for the win rate of a coin in 90 days. */
export const KEEP_TRADES = 91 * 86_400_000;
/** The daily candles of yesterday need a moment to settle. */
const SCAN_DELAY = 30_000;

export interface CoinRecord {
  pick: Picked;
  rules: PriceRules;
  memory: CoinMemory;
}

/** Everything that the server must still know after a restart. */
export interface ServerMemory {
  alertNumber: number;
  coins: Record<string, CoinRecord>;
  /** Alerts that were saved but maybe not sent. */
  unsent: Alert[];
}

export interface SavedScan {
  scan: Scan;
  rules: Record<string, PriceRules>;
}

/** What the server starts with. */
export interface Saved {
  memory: ServerMemory | null;
  scan: SavedScan | null;
  orders: PlacedOrder[];
  trades: TradeRecord[];
}

export interface Inputs {
  settings: Settings;
  watchlist: string[];
}

/** Everything that changed in one check. It is saved in one step. */
export interface Changes {
  live: LiveDocument;
  charts: Map<number, ChartDocument>;
  memory: ServerMemory;
  alerts: Alert[];
  trades: TradeRecord[];
  scan: (SavedScan & { document: ScanDocument }) | null;
  orders: PlacedOrder[] | null;
  results: Summary | null;
  /** The last year of the coins that had a signal, or that are new. */
  history: Map<string, HistoryDocument>;
  /** Coins that could not be read, for the log. */
  problems: string[];
}

/** Joins a check that could not be saved with the next one. */
export const joinChanges = (older: Changes | null, newer: Changes): Changes =>
  older === null
    ? newer
    : {
        ...newer,
        memory: { ...newer.memory, unsent: [...older.memory.unsent, ...newer.memory.unsent] },
        alerts: [...older.alerts, ...newer.alerts],
        trades: [...older.trades, ...newer.trades],
        scan: newer.scan ?? older.scan,
        orders: newer.orders ?? older.orders,
        results: newer.results ?? older.results,
        history: new Map([...older.history, ...newer.history]),
      };

interface Coin extends CoinRecord {
  symbol: string;
  feed: CoinFeed;
  last: { analysis: Analysis; setup: Setup } | null;
}

/** Watches the coins and works out everything that the app shows. It knows nothing about Firebase. */
export class Watcher {
  private readonly coins = new Map<string, Coin>();
  private scan: SavedScan | null;
  private readonly dayCache: DayCache = new Map();
  private orders: PlacedOrder[];
  private trades: TradeRecord[];
  private alertNumber: number;
  private resultsFor = '';
  private unsent: Alert[];
  /** What happened to the coins and is not part of a finished check yet. */
  private readonly events: Found[] = [];
  private readonly stream: CandleStream | null;
  private readonly history: CoinHistory | null;
  private histories = new Map<string, HistoryDocument>();
  private readonly log: (text: string) => void;

  constructor(
    saved: Saved,
    stream: CandleStream | null = null,
    log: (text: string) => void = () => {},
    history: CoinHistory | null = null,
  ) {
    this.stream = stream;
    this.history = history;
    this.log = log;
    this.scan = saved.scan;
    this.orders = saved.orders;
    this.trades = saved.trades;
    this.alertNumber = saved.memory?.alertNumber ?? 0;
    this.unsent = saved.memory?.unsent ?? [];
    for (const [symbol, record] of Object.entries(saved.memory?.coins ?? {})) {
      const feed = new CoinFeed(symbol, record.memory.bigger, stream);
      this.coins.set(symbol, { ...record, symbol, feed, last: null });
    }
  }

  /** Latest shared daily scan for isolated companion strategies. */
  get currentScan(): SavedScan | null {
    return this.scan;
  }

  /** Alerts that an earlier run saved but did not send, without the ones that are too old. */
  takeUnsent(now: number): Alert[] {
    const alerts = this.unsent.filter((a) => a.keepUntil > now);
    this.unsent = [];
    return alerts;
  }

  /**
   * Checks every coin once. [rescan] reads the coin list again, even when there is one for today, and [report] hears
   * how far that is.
   */
  async check(
    inputs: Inputs,
    now: number,
    rescan = false,
    report?: (done: number, total: number) => void,
  ): Promise<Changes> {
    const { settings } = inputs;
    const problems: string[] = [];
    const newScan = await this.updateScan(now, rescan, problems, report);
    const scan = this.scan!;
    const picked = pickCoins(scan.scan.coins, settings.spikeCoins, settings.volCoins);
    const listed = this.updateList(picked, inputs.watchlist, settings);

    let failed = 0;
    await pool([...this.coins], 4, async ([symbol, coin]) => {
      try {
        const report = (found: CoinEvent[]) => this.events.push(...found.map((event) => ({ symbol, event })));
        await this.checkCoin(coin, listed.has(symbol), settings, now, report);
      } catch (error) {
        failed++;
        problems.push(`${symbol}: ${error instanceof Error ? error.message : error}`);
      }
    });
    // The app shows the server as offline when this goes on, which is true: there are no checks.
    if (failed > 0 && failed === this.coins.size) throw new Error(problems.at(-1));

    const events = inOrder(this.events.splice(0));
    const alerts: Alert[] = [];
    const addAlert = (draft: Omit<Alert, 'id' | 'number'> | null) => {
      if (!draft) return;
      const number = ++this.alertNumber;
      alerts.push({ ...draft, number, id: String(number).padStart(8, '0') });
    };
    if (newScan && newScan.isNewDay) addAlert(newListAlert(now, picked.length));
    const changed = new Map<string, TradeRecord>();
    let orders: PlacedOrder[] | null = null;
    for (const { symbol, event } of events) {
      const coin = this.coins.get(symbol)!;
      if (event.type === 'ORDERED') {
        orders ??= this.orders.filter((o) => o.time > now - KEEP_RESULTS);
        const watched = coin.pick.kind === 'watched';
        orders.push({ time: event.time, watched, bigger: coin.memory.bigger });
      } else if (event.type === 'CLOSED') {
        const { trade, time, won } = event;
        this.addTrade(changed, { ...this.recordOf(symbol, coin, trade), closedAt: time, won });
        addAlert(alertOf(event, symbol, coin.rules, settings, now));
      } else {
        addAlert(alertOf(event, symbol, coin.rules, settings, now));
      }
    }
    for (const [symbol, coin] of this.coins) {
      const { trade } = coin.memory;
      if (trade && !this.trades.some((t) => t.id === tradeId(symbol, trade))) {
        this.addTrade(changed, this.recordOf(symbol, coin, trade));
      }
    }
    if (orders) this.orders = orders;
    this.forget(listed);
    this.history?.keepOnly(listed);
    const { histories } = this;
    this.histories = new Map();
    const funding = await fetchLiveFundingMap(now);

    return {
      ...this.documents(listed, settings, now, funding),
      memory: {
        alertNumber: this.alertNumber,
        coins: Object.fromEntries(
          [...this.coins].map(([symbol, { pick, rules, memory }]) => [symbol, { pick, rules, memory }]),
        ),
        unsent: alerts.filter((a) => a.notify),
      },
      alerts,
      trades: [...changed.values()],
      scan: newScan && { ...scan, document: scanDocument(scan.scan, picked) },
      orders,
      results: this.results(settings, now, changed.size > 0 || orders !== null),
      history: histories,
      problems,
    };
  }

  /** Reads the coin list when there is none for today. The old one stays when that fails. */
  private async updateScan(
    now: number,
    rescan: boolean,
    problems: string[],
    report?: (done: number, total: number) => void,
  ) {
    const day = startOfDay(now);
    const old = this.scan;
    // A list that an older server saved has no 30-day change, so it cannot be used.
    const isComplete = old?.scan.market.btc30 !== undefined;
    if (old && isComplete && !rescan && (old.scan.day === day || now - day < SCAN_DELAY)) return null;
    try {
      if (rescan && old?.scan.day === day) this.dayCache.clear();
      const rules = await fetchRules();
      this.log(`Reading the daily candles of ${rules.size} coins`);
      const scan = await scanMarket([...rules.keys()], now, this.dayCache, report);
      this.log(`New list: ${scan.coins.length} coins are above $20M`);
      this.scan = { scan, rules: Object.fromEntries(rules) };
      return { isNewDay: old?.scan.day !== day };
    } catch (error) {
      if (!isComplete) throw error;
      problems.push(`Scan: ${error instanceof Error ? error.message : error}`);
      return null;
    }
  }

  /** Brings the followed coins in line with the list, and returns the ones that the app shows, in order. */
  private updateList(picked: PickedCoin[], watchlist: string[], settings: Settings): Set<string> {
    const { rules } = this.scan!;
    const picks = new Map<string, Picked>(picked.map(({ symbol, kind, rank }) => [symbol, { kind, rank }]));
    for (const symbol of watchlist.slice(0, MAX_WATCHED)) {
      if (rules[symbol] && !picks.has(symbol)) picks.set(symbol, { kind: 'watched', rank: 0 });
    }
    for (const [symbol, pick] of picks) {
      const coin = this.coins.get(symbol);
      // A list that could not be read again may miss the steps of a coin, so the old ones are kept.
      if (coin) Object.assign(coin, { pick, rules: rules[symbol] ?? coin.rules });
      else {
        const { bigger } = settings;
        this.coins.set(symbol, {
          ...{ symbol, pick, rules: rules[symbol], last: null },
          memory: { candle: 0, bigger, order: null, trade: null, almost: null },
          feed: new CoinFeed(symbol, bigger, this.stream),
        });
      }
    }
    return new Set(picks.keys());
  }

  /** [report] is called as things happen, so that nothing is lost when a later step fails. */
  private async checkCoin(
    coin: Coin,
    listed: boolean,
    settings: Settings,
    now: number,
    report: (events: CoinEvent[]) => void,
  ): Promise<void> {
    const { bigger } = settings;
    if (!listed) report(dropOrder(coin.memory, now, { kind: 'LEFT_LIST' }));
    else if (coin.feed.bigger !== bigger) {
      report(dropOrder(coin.memory, now, { kind: 'TIME_FRAME' }));
      coin.memory = { ...coin.memory, bigger, almost: null };
      coin.feed.close();
      coin.feed = new CoinFeed(coin.symbol, bigger, this.stream);
      coin.last = null;
    }
    const analysis = await coin.feed.read(now);
    const { scan } = this.scan!;
    const isNew = coin.memory.candle === 0;
    // A coin that left the list gets no new orders. It is only followed until its trade ends.
    const reason = (side: Side) => (listed ? blockReason(scan.market, settings, side) : 'Left the coin list');
    const { memory, setup, events } = follow(isNew ? null : coin.memory, analysis, {
      ...{ now, bigger: coin.feed.bigger, freshFor: settings.expiryMinutes * 60_000 },
      terms: { stopLoss: settings.stopLoss, takeProfit: settings.takeProfit, risk: settings.risk },
      blockReason: reason,
    });
    coin.memory = memory;
    coin.last = { analysis, setup };
    report(events);
    if (!listed) return;
    const { symbol, rules } = coin;
    const history = this.history?.update({ symbol, rules, analysis, settings, now, blockReason: reason });
    if (history) this.histories.set(symbol, history);
  }

  /** A new record. Its inputs come from the trades that had closed when it opened. */
  private recordOf(symbol: string, coin: CoinRecord, trade: NonNullable<CoinMemory['trade']>): TradeRecord {
    const inputs = signalInputs(trade, symbol, trade.candle, this.scan?.scan ?? null, this.trades);
    return recordOf(symbol, coin, trade, inputs);
  }

  private addTrade(changed: Map<string, TradeRecord>, trade: TradeRecord): void {
    const opened = this.trades.find((t) => t.id === trade.id);
    // The coin may have moved to another group since, so the first pick, decimals, and inputs are kept.
    const record = opened
      ? {
          ...trade,
          pick: opened.pick,
          decimals: opened.decimals ?? trade.decimals,
          inputs: opened.inputs ?? null,
        }
      : trade;
    this.trades = [...this.trades.filter((t) => t.id !== trade.id), record];
    changed.set(trade.id, record);
  }

  /** Stops following the coins that are neither shown nor in a trade. */
  private forget(listed: Set<string>): void {
    for (const [symbol, coin] of this.coins) {
      if (listed.has(symbol) || coin.memory.trade || coin.memory.order) continue;
      coin.feed.close();
      this.coins.delete(symbol);
    }
  }

  private documents(listed: Set<string>, settings: Settings, now: number, funding: Map<string, LiveFunding>) {
    const charts = new Map<number, ChartDocument>();
    const views: CoinView[] = [];
    // Today's list always has the first document, and watched coins fill the next ones.
    let watched = 0;
    for (const symbol of listed) {
      const coin = this.coins.get(symbol)!;
      const { pick, rules, memory, last } = coin;
      const chart = pick.kind === 'watched' ? 2 + Math.floor(watched++ / CHART_COINS) : 1;
      views.push(
        coinView(
          symbol,
          pick.kind,
          chart,
          rules,
          settings,
          last && { ...last, memory },
          funding.get(symbol) ?? null,
        ),
      );
      const document = charts.get(chart) ?? { checkedAt: now, coins: {} };
      if (last) document.coins[symbol] = coinChart(last.analysis);
      charts.set(chart, document);
    }
    return { live: liveDocument(this.scan!.scan, settings, views, now), charts };
  }

  /** The results change with a trade, an order, a setting, or the hour, because old trades leave a period. */
  private results(settings: Settings, now: number, changed: boolean): Summary | null {
    const { bigger, stopLoss, takeProfit, altFilter, btcFilter, btcRiseFilter, volCoins, spikeCoins } =
      settings;
    const key = JSON.stringify([
      bigger,
      stopLoss,
      takeProfit,
      altFilter,
      btcFilter,
      btcRiseFilter,
      volCoins,
      spikeCoins,
      Math.floor(now / 3_600_000),
    ]);
    if (!changed && key === this.resultsFor) return null;
    this.resultsFor = key;
    this.trades = this.trades.filter((t) => t.closedAt === null || t.closedAt > now - KEEP_TRADES);
    return summarize(this.trades, this.orders, settings, now);
  }
}

interface Found {
  symbol: string;
  event: CoinEvent;
}

/**
 * Sorts by time, but keeps the order within each coin. An order is removed now, while the one that replaces it
 * belongs to the candle that closed before now.
 */
function inOrder(events: Found[]): Found[] {
  const earliest = new Map<string, number>();
  const keys = new Map<Found, number>();
  for (const found of events.toReversed()) {
    const key = Math.min(found.event.time, earliest.get(found.symbol) ?? Infinity);
    earliest.set(found.symbol, key);
    keys.set(found, key);
  }
  return events.sort((a, b) => keys.get(a)! - keys.get(b)!);
}

const tradeId = (symbol: string, trade: { candle: number }): string => `${symbol}-${trade.candle}`;

const recordOf = (
  symbol: string,
  coin: CoinRecord,
  { chart, ...trade }: NonNullable<CoinMemory['trade']>,
  inputs: TradeRecord['inputs'],
): TradeRecord => ({
  ...{
    ...trade,
    id: tradeId(symbol, trade),
    symbol,
    pick: coin.pick,
    closedAt: null,
    won: null,
    decimals: coin.rules.decimals,
    inputs,
  },
});
