import { CandleCache } from '../binance/candle-cache.ts';
import type { CandleStream } from '../binance/candle-stream.ts';
import { fetchCandles, fetchFundingRates, pool } from '../binance/client.ts';
import type { PriceRules } from '../price.ts';
import type { Picked } from '../results/trades.ts';
import type { SavedScan } from '../run/watcher.ts';
import { blocks } from '../scan/market.ts';
import { pickCoins, startOfDay, type PickedCoin } from '../scan/pick-coins.ts';
import { splitLive, type Candle } from '../strategy/candles.ts';
import {
  brktClosedAlert,
  brktEntryAlert,
  brktFormingAlert,
  brktNewListAlert,
  type BrktAlert,
  type BrktAlertDraft,
} from './alerts.ts';
import { meetsMinConfidence, riskMultForTier, scoreBrktConfidence } from './confidence.ts';
import {
  brktCoinChart,
  brktCoinView,
  brktLiveDocument,
  type BrktChartDocument,
  type BrktCoinView,
  type BrktLiveDocument,
} from './documents.ts';
import type { BrktCoinHistory, BrktHistoryDocument } from './history.ts';
import type { BrktSettings } from './settings.ts';
import {
  adaptiveSlPct,
  checkFormingBreakout,
  checkOpenTradeExit,
  evaluateBrktBar,
  smaAtr,
} from './strategy.ts';
import { summarizeBrkt, type BrktSummary } from './summary.ts';
import { brktFundingR, brktResultOf, type BrktTradeRecord } from './trades.ts';

const MAX_WATCHED = 20;
const CHART_COINS = 4;
const DAY = 86_400_000;
export const BRKT_KEEP_TRADES = 365 * DAY;

export interface BrktCoinMemory {
  /** Open time of the last closed 1h candle already evaluated. */
  candle: number;
  /** Open time of the forming 1h candle that already fired a Forming alert. */
  formingCandle: number;
  trade: BrktTradeRecord | null;
  /** Filtered-out trade tracked silently in the background for unbiased live tier auditing. */
  shadowTrade?: BrktTradeRecord | null;
}

export interface BrktCoinRecord {
  pick: Picked;
  rules: PriceRules;
  memory: BrktCoinMemory;
}

/** Persisted exclusively in memory/brkt (server-only). */
export interface BrktMemory {
  alertNumber: number;
  lastScanDay: number;
  coins: Record<string, BrktCoinRecord>;
  unsent: BrktAlert[];
}

export interface BrktSaved {
  memory: BrktMemory | null;
  trades: BrktTradeRecord[];
}

export interface BrktInputs {
  settings: BrktSettings;
  watchlist: string[];
}

export interface BrktChanges {
  live: BrktLiveDocument;
  charts: Map<number, BrktChartDocument>;
  memory: BrktMemory;
  alerts: BrktAlert[];
  trades: BrktTradeRecord[];
  results: BrktSummary | null;
  history: Map<string, BrktHistoryDocument>;
  problems: string[];
}

export const joinBrktChanges = (older: BrktChanges | null, newer: BrktChanges): BrktChanges =>
  older === null
    ? newer
    : {
        ...newer,
        memory: { ...newer.memory, unsent: [...older.memory.unsent, ...newer.memory.unsent] },
        alerts: [...older.alerts, ...newer.alerts],
        trades: [...older.trades, ...newer.trades],
        results: newer.results ?? older.results,
        history: new Map([...older.history, ...newer.history]),
      };

interface BrktCoin extends BrktCoinRecord {
  symbol: string;
  h1: CandleCache;
  d1Day: number;
  d1: Candle[];
  prevHigh: number;
  prevLow: number;
  yestVolume: number;
  last: {
    price: number;
    atrSlPct: number;
    rawSlPct: number;
    h1: Candle[];
    d1: Candle[];
  } | null;
}

/**
 * Isolated hourly breakout watcher. Never touches V5 collections, memory, trades, or settings.
 * Deterministic :00 close entries are always logged to brktTrades/{id} across all confidence tiers.
 */
export class BrktWatcher {
  private readonly coins = new Map<string, BrktCoin>();
  private trades: BrktTradeRecord[];
  private alertNumber: number;
  private lastScanDay: number;
  private resultsFor = '';
  private unsent: BrktAlert[];
  private readonly stream: CandleStream | null;
  private readonly history: BrktCoinHistory | null;
  private readonly log: (text: string) => void;

  constructor(
    saved: BrktSaved,
    stream: CandleStream | null = null,
    log: (text: string) => void = () => {},
    history: BrktCoinHistory | null = null,
  ) {
    this.stream = stream;
    this.history = history;
    this.log = log;
    this.trades = saved.trades;
    this.alertNumber = saved.memory?.alertNumber ?? 0;
    this.lastScanDay = saved.memory?.lastScanDay ?? 0;
    this.unsent = saved.memory?.unsent ?? [];
    for (const [symbol, record] of Object.entries(saved.memory?.coins ?? {})) {
      this.coins.set(symbol, {
        ...record,
        memory: { ...record.memory, shadowTrade: record.memory.shadowTrade ?? null },
        symbol,
        h1: new CandleCache(symbol, '1h', 120, stream),
        d1Day: 0,
        d1: [],
        prevHigh: 0,
        prevLow: 0,
        yestVolume: 0,
        last: null,
      });
    }
  }

  takeUnsent(now: number): BrktAlert[] {
    const alerts = this.unsent.filter((a) => a.keepUntil > now);
    this.unsent = [];
    return alerts;
  }

  stop(): void {
    for (const coin of this.coins.values()) coin.h1.close();
  }

  async check(savedScan: SavedScan, inputs: BrktInputs, now: number): Promise<BrktChanges> {
    const { settings } = inputs;
    const { scan } = savedScan;
    const picked = pickCoins(scan.coins, settings.spikeCoins, settings.volCoins);
    const listed = this.updateList(savedScan, picked, inputs.watchlist);

    const problems: string[] = [];
    const alerts: BrktAlert[] = [];
    const changed = new Map<string, BrktTradeRecord>();
    const histories = new Map<string, BrktHistoryDocument>();

    const addAlert = (draft: BrktAlertDraft | null) => {
      if (!draft) return;
      const number = ++this.alertNumber;
      alerts.push({ ...draft, number, id: String(number).padStart(8, '0') });
    };

    const isNewDay = this.lastScanDay !== scan.day;
    if (isNewDay) {
      this.lastScanDay = scan.day;
      addAlert(brktNewListAlert(now, picked.length));
    }

    const scanBySymbol = new Map(scan.coins.map((c) => [c.symbol, c]));
    const loaded = new Map<string, { closed: Candle[]; live: Candle | null; all: Candle[] }>();

    // Step 1: fetch 1h candles (and daily chart/range/volume once per UTC day) in parallel.
    let failed = 0;
    const activeSymbols = [...this.coins.keys()];
    await pool(activeSymbols, 4, async (symbol) => {
      const coin = this.coins.get(symbol)!;
      try {
        await this.ensureDaily(coin, scanBySymbol.get(symbol), scan.day, now);
        const all = await coin.h1.read(now);
        const { closed, live } = splitLive(all, now);
        loaded.set(symbol, { closed, live, all });
      } catch (error) {
        failed++;
        problems.push(`Brkt ${symbol}: ${error instanceof Error ? error.message : error}`);
      }
    });
    if (failed > 0 && failed === activeSymbols.length) throw new Error(problems.at(-1));

    // Step 2: evaluate exits first (both active trades and background shadow trades independently).
    for (const symbol of activeSymbols) {
      const coin = this.coins.get(symbol)!;
      const data = loaded.get(symbol);
      if (!data) continue;
      await this.checkExits(coin, data.closed, data.live, settings, now, changed, addAlert);
    }

    // Step 3: evaluate new :00 breakout entries in deterministic list priority order (respecting maxOpen).
    const orderedSymbols = [...listed, ...activeSymbols.filter((s) => !listed.has(s))];
    let openCount = [...this.coins.values()].filter((c) => c.memory.trade !== null).length;

    for (const symbol of orderedSymbols) {
      const coin = this.coins.get(symbol);
      const data = loaded.get(symbol);
      if (!coin || !data) continue;
      const isListed = listed.has(symbol);
      const opened = this.checkEntries(
        coin,
        isListed,
        data.closed,
        data.live,
        scan.market,
        settings,
        openCount,
        now,
        changed,
        addAlert,
      );
      if (opened) openCount++;

      const currentPrice = (data.live ?? data.closed.at(-1))?.close ?? null;
      const atrValue =
        data.closed.length >= settings.atrLen ? smaAtr(data.closed, settings.atrLen).at(-1)! : NaN;
      const atrSlPct =
        currentPrice !== null ? adaptiveSlPct(atrValue, currentPrice, settings) : settings.maxSl;
      const rawSlPct =
        currentPrice !== null && Number.isFinite(atrValue) && currentPrice > 0
          ? (settings.atrMult * atrValue) / currentPrice
          : settings.maxSl;
      if (currentPrice !== null) {
        coin.last = { price: currentPrice, atrSlPct, rawSlPct, h1: data.all, d1: coin.d1 };
      }

      if (isListed && data.closed.length >= 16) {
        const doc = this.history?.update({
          symbol,
          closed1h: data.closed,
          prevHigh: coin.prevHigh,
          prevLow: coin.prevLow,
          yestVolume: coin.yestVolume,
          market: scan.market,
          rules: coin.rules,
          settings,
          now,
        });
        if (doc) histories.set(symbol, doc);
      }
    }

    // Show listed coins plus open active trades; keep background shadow-only coins off the visible list.
    const visible = new Set<string>([
      ...listed,
      ...[...this.coins.values()].filter((c) => c.memory.trade !== null).map((c) => c.symbol),
    ]);
    this.forget(listed);
    this.history?.keepOnly(listed);

    return {
      ...this.documents(visible, scan.market, settings, openCount, now),
      memory: {
        alertNumber: this.alertNumber,
        lastScanDay: this.lastScanDay,
        coins: Object.fromEntries(
          [...this.coins].map(([symbol, { pick, rules, memory }]) => [symbol, { pick, rules, memory }]),
        ),
        unsent: alerts.filter((a) => a.notify),
      },
      alerts,
      trades: [...changed.values()],
      results: this.results(settings, now, changed.size > 0),
      history: histories,
      problems,
    };
  }

  private updateList(savedScan: SavedScan, picked: PickedCoin[], watchlist: string[]): Set<string> {
    const { rules } = savedScan;
    const picks = new Map<string, Picked>(picked.map(({ symbol, kind, rank }) => [symbol, { kind, rank }]));
    for (const symbol of watchlist.slice(0, MAX_WATCHED)) {
      if (rules[symbol] && !picks.has(symbol)) picks.set(symbol, { kind: 'watched', rank: 0 });
    }
    for (const [symbol, pick] of picks) {
      const coin = this.coins.get(symbol);
      if (coin) Object.assign(coin, { pick, rules: rules[symbol] ?? coin.rules });
      else {
        this.coins.set(symbol, {
          symbol,
          pick,
          rules: rules[symbol],
          memory: { candle: 0, formingCandle: 0, trade: null, shadowTrade: null },
          h1: new CandleCache(symbol, '1h', 120, this.stream),
          d1Day: 0,
          d1: [],
          prevHigh: 0,
          prevLow: 0,
          yestVolume: 0,
          last: null,
        });
      }
    }
    return new Set(picks.keys());
  }

  /** Uses scan prevHigh/prevLow/volume when present, and loads cached 1d candles once per UTC day for charts and fallback. */
  private async ensureDaily(
    coin: BrktCoin,
    scanned: { prevHigh?: number; prevLow?: number; volume?: number } | undefined,
    scanDay: number,
    now: number,
  ): Promise<void> {
    if (coin.d1Day === scanDay && coin.prevHigh > 0 && coin.prevLow > 0 && coin.yestVolume > 0) return;
    coin.prevHigh = scanned?.prevHigh ?? 0;
    coin.prevLow = scanned?.prevLow ?? 0;
    coin.yestVolume = scanned?.volume ?? 0;
    const rawDaily = await fetchCandles({ symbol: coin.symbol, interval: '1d', limit: 60 });
    const closedDays = splitLive(rawDaily, now).closed;
    coin.d1 = rawDaily;
    coin.d1Day = scanDay;
    if ((coin.prevHigh <= 0 || coin.prevLow <= 0 || coin.yestVolume <= 0) && closedDays.length > 0) {
      const yesterday =
        closedDays.find((c) => startOfDay(c.openTime) === scanDay - DAY) ?? closedDays.at(-1)!;
      if (coin.prevHigh <= 0) coin.prevHigh = yesterday.high;
      if (coin.prevLow <= 0) coin.prevLow = yesterday.low;
      if (coin.yestVolume <= 0) coin.yestVolume = yesterday.quoteVolume;
    }
  }

  private async checkExits(
    coin: BrktCoin,
    closed: Candle[],
    live: Candle | null,
    settings: BrktSettings,
    now: number,
    changed: Map<string, BrktTradeRecord>,
    addAlert: (draft: BrktAlertDraft | null) => void,
  ): Promise<void> {
    // Evaluate active and shadow trade slots independently so closing one never interferes with the other.
    for (const slot of ['trade', 'shadowTrade'] as const) {
      const trade = coin.memory[slot];
      if (!trade) continue;

      const barsToCheck = closed.filter(
        (c) => c.openTime >= trade.openedAt && c.openTime > coin.memory.candle,
      );
      let exited = false;
      for (const bar of barsToCheck) {
        const exit = checkOpenTradeExit(trade, bar);
        if (exit) {
          await this.closeTrade(coin, slot, trade, exit.won, exit.closedAt, settings, now, changed, addAlert);
          exited = true;
          break;
        }
      }
      if (!exited && live && live.openTime >= trade.openedAt) {
        const exit = checkOpenTradeExit(trade, live, now);
        if (exit) {
          await this.closeTrade(coin, slot, trade, exit.won, exit.closedAt, settings, now, changed, addAlert);
        }
      }
    }
  }

  private async closeTrade(
    coin: BrktCoin,
    slot: 'trade' | 'shadowTrade',
    trade: BrktTradeRecord,
    won: boolean,
    closedAt: number,
    settings: BrktSettings,
    now: number,
    changed: Map<string, BrktTradeRecord>,
    addAlert: (draft: BrktAlertDraft | null) => void,
  ): Promise<void> {
    let fundingR = 0;
    try {
      const rates = await fetchFundingRates(coin.symbol, trade.openedAt, closedAt);
      fundingR = brktFundingR(
        trade.side,
        rates
          .filter((r) => r.fundingTime > trade.openedAt && r.fundingTime <= closedAt)
          .map((r) => r.fundingRate),
        trade.slPct,
      );
    } catch (error) {
      this.log(
        `Brkt funding lookup failed for ${coin.symbol}: ${error instanceof Error ? error.message : error}`,
      );
    }
    const closed: BrktTradeRecord = {
      ...trade,
      closedAt,
      won,
      r: brktResultOf(won, trade.slPct, trade.tpPct),
      fundingR,
    };
    coin.memory[slot] = null;
    this.upsertTrade(changed, closed);
    if (slot === 'trade') addAlert(brktClosedAlert(closed, settings, now));
  }

  private checkEntries(
    coin: BrktCoin,
    listed: boolean,
    closed: Candle[],
    live: Candle | null,
    market: SavedScan['scan']['market'],
    settings: BrktSettings,
    openCount: number,
    now: number,
    changed: Map<string, BrktTradeRecord>,
    addAlert: (draft: BrktAlertDraft | null) => void,
  ): boolean {
    if (closed.length === 0) return false;
    const latestClosed = closed[closed.length - 1];

    // On first check of a new coin, baseline to the latest closed 1h bar without retroactive triggers.
    if (coin.memory.candle === 0) {
      coin.memory.candle = latestClosed.openTime;
      return false;
    }

    let openedNow = false;
    const atr = smaAtr(closed, settings.atrLen);
    for (let i = 15; i < closed.length; i++) {
      const bar = closed[i];
      if (bar.openTime <= coin.memory.candle) continue;
      coin.memory.candle = bar.openTime;

      if (coin.memory.trade || !listed || !settings.enabled) continue;
      // Gate maxOpen BEFORE confidence scoring so full slots never over-sample LOW shadow trades into byTier.
      if (settings.maxOpen > 0 && openCount >= settings.maxOpen) continue;
      if (coin.prevHigh <= 0 || coin.prevLow <= 0) continue;

      const signal = evaluateBrktBar({
        candles: closed,
        index: i,
        prevHigh: coin.prevHigh,
        prevLow: coin.prevLow,
        market,
        settings,
        rules: coin.rules,
        atr,
      });
      if (!signal) continue;

      const confidence = scoreBrktConfidence({
        side: signal.side,
        barOpen: signal.bar.open,
        barHigh: signal.bar.high,
        barLow: signal.bar.low,
        barClose: signal.bar.close,
        level: signal.level,
        atr: signal.atrValue,
        atrMult: settings.atrMult,
        maxSl: settings.maxSl,
        yestQuoteVolume: coin.yestVolume,
        rank: coin.pick.rank,
      });

      if (meetsMinConfidence(confidence.tier, settings.minConfidence)) {
        const riskMult = riskMultForTier(confidence.tier, settings);
        const record: BrktTradeRecord = {
          id: `${coin.symbol}-${signal.candle}`,
          symbol: coin.symbol,
          side: signal.side,
          pick: coin.pick,
          candle: signal.candle,
          openedAt: signal.openedAt,
          closedAt: null,
          won: null,
          entry: signal.prices.entry,
          stopLoss: signal.prices.stopLoss,
          takeProfit: signal.prices.takeProfit,
          slPct: signal.slPct,
          tpPct: signal.tpPct,
          risk: settings.risk * riskMult,
          riskMult,
          shadow: false,
          confidence,
          r: null,
          fundingR: 0,
          decimals: coin.rules.decimals,
        };
        coin.memory.trade = record;
        this.upsertTrade(changed, record);
        addAlert(brktEntryAlert(record, settings, now));
        openedNow = true;
        openCount++;
      } else if (!coin.memory.shadowTrade) {
        // Log filtered-out tiers unconditionally for live audit without blocking active slots or sending a push.
        const shadowRecord: BrktTradeRecord = {
          id: `${coin.symbol}-${signal.candle}`,
          symbol: coin.symbol,
          side: signal.side,
          pick: coin.pick,
          candle: signal.candle,
          openedAt: signal.openedAt,
          closedAt: null,
          won: null,
          entry: signal.prices.entry,
          stopLoss: signal.prices.stopLoss,
          takeProfit: signal.prices.takeProfit,
          slPct: signal.slPct,
          tpPct: signal.tpPct,
          risk: settings.risk,
          riskMult: 1,
          shadow: true,
          confidence,
          r: null,
          fundingR: 0,
          decimals: coin.rules.decimals,
        };
        coin.memory.shadowTrade = shadowRecord;
        this.upsertTrade(changed, shadowRecord);
        addAlert(brktEntryAlert(shadowRecord, settings, now));
      }
    }

    // Optional heads-up at :50 when a listed coin is breaking out on the live forming 1h candle.
    if (
      !coin.memory.trade &&
      listed &&
      settings.enabled &&
      settings.alerts.forming &&
      live &&
      coin.memory.formingCandle !== live.openTime &&
      (settings.maxOpen === 0 || openCount < settings.maxOpen)
    ) {
      const forming = checkFormingBreakout(
        closed,
        live,
        coin.prevHigh,
        coin.prevLow,
        market,
        settings,
        coin.rules,
        now,
      );
      if (forming) {
        const confidence = scoreBrktConfidence({
          side: forming.side,
          barOpen: forming.bar.open,
          barHigh: forming.bar.high,
          barLow: forming.bar.low,
          barClose: forming.bar.close,
          level: forming.level,
          atr: forming.atrValue,
          atrMult: settings.atrMult,
          maxSl: settings.maxSl,
          yestQuoteVolume: coin.yestVolume,
          rank: coin.pick.rank,
        });
        if (meetsMinConfidence(confidence.tier, settings.minConfidence)) {
          coin.memory.formingCandle = live.openTime;
          addAlert(
            brktFormingAlert(
              coin.symbol,
              forming.side,
              forming.prices,
              forming.slPct,
              forming.tpPct,
              coin.rules,
              settings,
              now,
              confidence,
            ),
          );
        }
      }
    }

    return openedNow;
  }

  private upsertTrade(changed: Map<string, BrktTradeRecord>, trade: BrktTradeRecord): void {
    const existing = this.trades.find((t) => t.id === trade.id);
    const record = existing ? { ...trade, pick: existing.pick } : trade;
    this.trades = [...this.trades.filter((t) => t.id !== trade.id), record];
    changed.set(trade.id, record);
  }

  private forget(listed: Set<string>): void {
    for (const [symbol, coin] of this.coins) {
      if (listed.has(symbol) || coin.memory.trade || coin.memory.shadowTrade) continue;
      coin.h1.close();
      this.coins.delete(symbol);
    }
  }

  private documents(
    visible: Set<string>,
    market: SavedScan['scan']['market'],
    settings: BrktSettings,
    openCount: number,
    now: number,
  ) {
    const charts = new Map<number, BrktChartDocument>();
    const views: BrktCoinView[] = [];
    const foundBlocks = blocks(market, settings);
    const allBlocked =
      foundBlocks.some(({ sides }) => sides.includes('LONG')) &&
      foundBlocks.some(({ sides }) => sides.includes('SHORT'));

    let watched = 0;
    for (const symbol of visible) {
      const coin = this.coins.get(symbol)!;
      const chart = coin.pick.kind === 'watched' ? 2 + Math.floor(watched++ / CHART_COINS) : 1;
      views.push(
        brktCoinView({
          symbol,
          kind: coin.pick.kind,
          chart,
          rules: coin.rules,
          settings,
          price: coin.last?.price ?? null,
          prevHigh: coin.prevHigh,
          prevLow: coin.prevLow,
          atrSlPct: coin.last?.atrSlPct ?? settings.maxSl,
          rawSlPct: coin.last?.rawSlPct ?? settings.maxSl,
          yestVolume: coin.yestVolume,
          trade: coin.memory.trade,
          shadowTrade: coin.memory.shadowTrade ?? null,
          allBlocked,
          now,
        }),
      );
      const document = charts.get(chart) ?? { checkedAt: now, coins: {} };
      if (coin.last) document.coins[symbol] = brktCoinChart(coin.last.h1, coin.last.d1);
      charts.set(chart, document);
    }

    return {
      live: brktLiveDocument(market, settings, views, openCount, now),
      charts,
    };
  }

  private results(settings: BrktSettings, now: number, changed: boolean): BrktSummary | null {
    const {
      atrMult,
      rr,
      minSl,
      maxSl,
      maxOpen,
      minConfidence,
      confidenceSizing,
      tierMult,
      volCoins,
      spikeCoins,
      altFilter,
      btcFilter,
      btcRiseFilter,
    } = settings;
    const key = JSON.stringify([
      atrMult,
      rr,
      minSl,
      maxSl,
      maxOpen,
      minConfidence,
      confidenceSizing,
      tierMult,
      volCoins,
      spikeCoins,
      altFilter,
      btcFilter,
      btcRiseFilter,
      Math.floor(now / 3_600_000),
    ]);
    if (!changed && key === this.resultsFor) return null;
    this.resultsFor = key;
    this.trades = this.trades.filter((t) => t.closedAt === null || t.closedAt > now - BRKT_KEEP_TRADES);
    return summarizeBrkt(this.trades, settings, now);
  }
}
