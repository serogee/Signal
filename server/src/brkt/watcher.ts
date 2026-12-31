import { CandleCache } from '../binance/candle-cache.ts';
import type { CandleStream } from '../binance/candle-stream.ts';
import {
  fetchCandles,
  fetchFundingRates,
  fetchGlobalLongShortRatio,
  fetchLiveFundingMap,
  fetchOpenInterestHist,
  pool,
  type GlobalLongShortRatio,
  type LiveFunding,
  type OpenInterestPoint,
} from '../binance/client.ts';
import type { BotMarketBarUpdate, BotSignalCandidate } from '../bot/demo-engine.ts';
import type { PriceRules } from '../price.ts';
import type { Picked } from '../results/trades.ts';
import type { SavedScan } from '../run/watcher.ts';
import { blocks } from '../scan/market.ts';
import { pickCoins, startOfDay, type PickedCoin } from '../scan/pick-coins.ts';
import { splitLive, type Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';
import {
  brktClosedAlert,
  brktEntryAlert,
  brktFormingAlert,
  brktNewListAlert,
  type BrktAlert,
  type BrktAlertDraft,
} from './alerts.ts';
import { meetsBrkt3Confidence, riskMultForTier, scoreBrktConfidence } from './confidence.ts';
import {
  brktCoinChart,
  brktCoinView,
  brktLiveDocument,
  type BrktChartDocument,
  type BrktCoinView,
  type BrktLiveDocument,
} from './documents.ts';
import type { BrktCoinHistory, BrktHistoryDocument } from './history.ts';
import { computeBrktLevels, evaluateBrktLevelContext, roundBrktLevels, type BrktLevels } from './levels.ts';
import type { BrktSettings } from './settings.ts';
import {
  BRKT3_MIN_BARS,
  BRKT3_MIN_VOLUME_USD,
  BRKT3_OI_LOOKBACK_HOURS,
  BRKT3_R24_BARS,
  adaptiveSlPct,
  checkFormingBreakout,
  checkOpenTradeExit,
  evaluateBrktBar,
  passesContractOiGate,
  passesTakerFlowGate,
  rolling24hLevels,
  smaAtr,
} from './strategy.ts';
import { summarizeBrkt, type BrktSummary } from './summary.ts';
import {
  BRKT_STRATEGY_VERSION,
  brktFundingR,
  brktResultOf,
  type Brkt3GateState,
  type Brkt3RejectReason,
  type BrktTradeRecord,
} from './trades.ts';

const MAX_WATCHED = 20;
const CHART_COINS = 4;
const PREWARM_CONCURRENCY = 4;
const WATCHED_PREWARM_PROXIMITY_PCT = 0.03;
const HOUR = 3_600_000;
const DAY = 86_400_000;
const DAILY_SETTLE_DELAY = 30_000;
const FUNDING_OPEN_GRACE_MS = 60_000;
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

export interface BrktSavedMarket {
  day: number;
  market: SavedScan['scan']['market'];
}

/** Persisted exclusively in memory/brkt (server-only). */
export interface BrktMemory {
  alertNumber: number;
  lastScanDay: number;
  coins: Record<string, BrktCoinRecord>;
  unsent: BrktAlert[];
  /** Set once after legacy v0.4.x config/brktSettings defaults have been upgraded to Brkt2. */
  brkt2SettingsMigrated?: boolean;
  /** Latest UTC day market snapshot persisted so cross-midnight restarts keep prior-day regime filters. */
  currentMarket?: BrktSavedMarket | null;
  /** Prior UTC day market snapshot persisted alongside currentMarket for 23:00 UTC catch-up bars. */
  previousMarket?: BrktSavedMarket | null;
}

export interface BrktSaved {
  memory: BrktMemory | null;
  trades: BrktTradeRecord[];
  /** Loaded synchronously on startup so synced Bot recovery uses real settings before watch() fires. */
  settings?: BrktSettings | null;
}

export interface BrktInputs {
  settings: BrktSettings;
  watchlist: string[];
}

export interface BrktBotStep2Payload {
  candidates: BotSignalCandidate[];
  barUpdates: BotMarketBarUpdate[];
  paperTrades: BrktTradeRecord[];
  now: number;
}

export interface BrktBotWatchOverlay {
  strategy: BrktSettings;
  evaluateEntries: boolean;
  openSymbols?: readonly string[];
  onSignals: (payload: BrktBotStep2Payload) => Promise<void> | void;
}

export interface BrktPrewarmSummary {
  barOpenTime: number;
  warmed: number;
  alreadyCached: number;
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
  d1FetchedAt: number;
  d1: Candle[];
  prevHigh: number;
  prevLow: number;
  yestVolume: number;
  /** Cached REST period=1h Global Account L/S ratios keyed by signal bar openTime [t]. */
  lsByBarTime: Map<number, number>;
  /** Cached REST period=1h Contract Open Interest keyed by signal bar openTime [t]. */
  oiByBarTime: Map<number, number>;
  last: {
    price: number;
    r24High: number;
    r24Low: number;
    atrSlPct: number;
    rawSlPct: number;
    brkt3: Brkt3GateState | null;
    h1: Candle[];
    d1: Candle[];
  } | null;
}

function isNearBreakout(last: BrktCoin['last'], proximityPct = WATCHED_PREWARM_PROXIMITY_PCT): boolean {
  if (!last || last.price <= 0 || last.r24High <= 0 || last.r24Low <= 0) return true;
  if (last.price >= last.r24High || last.price <= last.r24Low) return true;
  const distHigh = (last.r24High - last.price) / last.r24High;
  const distLow = (last.price - last.r24Low) / last.r24Low;
  return distHigh <= proximityPct || distLow <= proximityPct;
}

/**
 * Isolated hourly Brkt3 breakout watcher. Never touches V5 collections, memory, trades, or settings.
 * Deterministic :00 close entries are logged to brktTrades/{id} with Brkt3-only shadow auditing.
 */
export class BrktWatcher {
  private readonly coins = new Map<string, BrktCoin>();
  /** Extra coins needed only by BrktBot (Sync = Off or rotated open bot trades); never written to Paper docs. */
  private readonly botExtraCoins = new Map<string, BrktCoin>();
  /** Last known price rules for symbols rotated out of Paper so open Bot trades retain rules on delist/scan gaps. */
  private readonly lastKnownRules = new Map<string, PriceRules>();
  private listedSymbols = new Set<string>();
  private trades: BrktTradeRecord[];
  private alertNumber: number;
  private lastScanDay: number;
  private currentMarket: { day: number; market: SavedScan['scan']['market'] } | null = null;
  private previousMarket: { day: number; market: SavedScan['scan']['market'] } | null = null;
  private resultsFor = '';
  private unsent: BrktAlert[];
  private brkt2SettingsMigrated: boolean;
  private readonly stream: CandleStream | null;
  private readonly history: BrktCoinHistory | null;
  private readonly log: (text: string) => void;
  private readonly fetchLongShort: (
    symbol: string,
    startTime?: number,
    endTime?: number,
    limit?: number,
  ) => Promise<GlobalLongShortRatio[]>;
  private readonly fetchOpenInterest: (
    symbol: string,
    startTime?: number,
    endTime?: number,
    limit?: number,
  ) => Promise<OpenInterestPoint[]>;

  constructor(
    saved: BrktSaved,
    stream: CandleStream | null = null,
    log: (text: string) => void = () => {},
    history: BrktCoinHistory | null = null,
    fetchLongShort: (
      symbol: string,
      startTime?: number,
      endTime?: number,
      limit?: number,
    ) => Promise<GlobalLongShortRatio[]> = fetchGlobalLongShortRatio,
    fetchOpenInterest: (
      symbol: string,
      startTime?: number,
      endTime?: number,
      limit?: number,
    ) => Promise<OpenInterestPoint[]> = fetchOpenInterestHist,
  ) {
    this.stream = stream;
    this.history = history;
    this.log = log;
    this.fetchLongShort = fetchLongShort;
    this.fetchOpenInterest = fetchOpenInterest;
    this.trades = saved.trades;
    this.alertNumber = saved.memory?.alertNumber ?? 0;
    this.lastScanDay = saved.memory?.lastScanDay ?? 0;
    this.unsent = saved.memory?.unsent ?? [];
    this.brkt2SettingsMigrated = saved.memory?.brkt2SettingsMigrated ?? false;
    this.currentMarket = saved.memory?.currentMarket ?? null;
    this.previousMarket = saved.memory?.previousMarket ?? null;
    for (const [symbol, record] of Object.entries(saved.memory?.coins ?? {})) {
      this.coins.set(symbol, {
        ...record,
        memory: { ...record.memory, shadowTrade: record.memory.shadowTrade ?? null },
        symbol,
        h1: new CandleCache(symbol, '1h', 120, stream),
        d1Day: 0,
        d1FetchedAt: 0,
        d1: [],
        prevHigh: 0,
        prevLow: 0,
        yestVolume: 0,
        lsByBarTime: new Map(),
        oiByBarTime: new Map(),
        last: null,
      });
    }
  }

  takeUnsent(now: number): BrktAlert[] {
    const alerts = this.unsent.filter((a) => a.keepUntil > now);
    this.unsent = [];
    return alerts;
  }

  /** All tracked Paper Brkt3 trades (kept in sync with BrktBot even when Bot is OFF). */
  allTrades(): readonly BrktTradeRecord[] {
    return this.trades;
  }

  stop(): void {
    for (const coin of this.coins.values()) coin.h1.close();
    for (const coin of this.botExtraCoins.values()) coin.h1.close();
  }

  /** Deduplicated union of active daily strategy picks, real open strategy trades, and Bot symbols. */
  activeHourlySymbols(): string[] {
    const out = new Set<string>();
    for (const [symbol, coin] of this.coins) {
      if (coin.pick.kind === 'watched') continue;
      const isStrategyActive =
        this.listedSymbols.size > 0
          ? this.listedSymbols.has(symbol) || coin.memory.trade !== null
          : coin.memory.trade !== null || !coin.memory.shadowTrade;
      if (isStrategyActive) out.add(symbol);
    }
    for (const symbol of this.botExtraCoins.keys()) out.add(symbol);
    return [...out];
  }

  /**
   * Silently pre-warms finalized lagged 1h L/S and Contract OI metrics for the currently forming hour
   * (barOpenTime = floor(now / 1h) * 1h) so :00 breakout checks hit RAM without REST waits.
   */
  async prewarmMetrics(
    savedScan: SavedScan,
    inputs: BrktInputs,
    now: number,
    botOverlay?: BrktBotWatchOverlay | null,
  ): Promise<BrktPrewarmSummary> {
    const barOpenTime = Math.floor(now / HOUR) * HOUR;
    const paperActive = inputs.settings.enabled;
    const botActive = botOverlay?.evaluateEntries === true;
    if (!paperActive && !botActive) {
      return { barOpenTime, warmed: 0, alreadyCached: 0 };
    }

    const candidates = new Map<string, BrktCoin>();
    if (paperActive) {
      const paperPicked = pickCoins(
        savedScan.scan.coins,
        inputs.settings.spikeCoins,
        inputs.settings.volCoins,
      );
      for (const p of paperPicked) {
        const coin = this.coins.get(p.symbol);
        if (coin) candidates.set(p.symbol, coin);
      }
      for (const symbol of inputs.watchlist.slice(0, MAX_WATCHED)) {
        if (candidates.has(symbol)) continue;
        const coin = this.coins.get(symbol);
        if (coin && coin.pick.kind === 'watched' && isNearBreakout(coin.last)) {
          candidates.set(symbol, coin);
        }
      }
    }

    if (botActive && botOverlay) {
      const botPicked = pickCoins(
        savedScan.scan.coins,
        botOverlay.strategy.spikeCoins,
        botOverlay.strategy.volCoins,
      );
      const barDay = startOfDay(barOpenTime);
      for (const p of botPicked) {
        if (candidates.has(p.symbol)) continue;
        const coin = this.coins.get(p.symbol) ?? this.botExtraCoins.get(p.symbol);
        if (!coin) continue;
        const yestVolume =
          this.dailyLevelsFor(coin, barDay, savedScan.scan.day)?.yestVolume ?? coin.yestVolume;
        if (yestVolume > 0 && yestVolume < BRKT3_MIN_VOLUME_USD) continue;
        candidates.set(p.symbol, coin);
      }
    }

    const prevOiTime = barOpenTime - BRKT3_OI_LOOKBACK_HOURS * HOUR;
    let alreadyCached = 0;
    const toWarm: { coin: BrktCoin; needsLs: boolean; needsOi: boolean }[] = [];
    for (const coin of candidates.values()) {
      const needsLs = !coin.lsByBarTime.has(barOpenTime);
      const needsOi = !coin.oiByBarTime.has(barOpenTime) || !coin.oiByBarTime.has(prevOiTime);
      if (!needsLs && !needsOi) {
        alreadyCached++;
        continue;
      }
      toWarm.push({ coin, needsLs, needsOi });
    }

    if (toWarm.length === 0) {
      return { barOpenTime, warmed: 0, alreadyCached };
    }

    await pool(toWarm, PREWARM_CONCURRENCY, async ({ coin, needsLs, needsOi }) => {
      try {
        const tasks: Promise<unknown>[] = [];
        if (needsLs) tasks.push(this.globAccForBar(coin, barOpenTime));
        if (needsOi) tasks.push(this.oiForBar(coin, barOpenTime));
        await Promise.all(tasks);
      } catch {
        // Defensive guard: helpers already catch and log internally.
      }
    });

    return { barOpenTime, warmed: toWarm.length, alreadyCached };
  }

  async check(
    savedScan: SavedScan,
    inputs: BrktInputs,
    now: number,
    botOverlay?: BrktBotWatchOverlay | null,
  ): Promise<BrktChanges> {
    const { settings } = inputs;
    const { scan } = savedScan;
    const picked = pickCoins(scan.coins, settings.spikeCoins, settings.volCoins);
    const listed = this.updateList(savedScan, picked, inputs.watchlist);
    this.listedSymbols = listed;
    const botPicked = botOverlay
      ? pickCoins(scan.coins, botOverlay.strategy.spikeCoins, botOverlay.strategy.volCoins)
      : [];
    const botPickedMap = new Map<string, PickedCoin>(botPicked.map((p) => [p.symbol, p]));
    const botExtraSymbols = this.updateBotExtraCoins(savedScan, botPicked, botOverlay?.openSymbols ?? []);

    const problems: string[] = [];
    const alerts: BrktAlert[] = [];
    const changed = new Map<string, BrktTradeRecord>();
    const histories = new Map<string, BrktHistoryDocument>();

    const addAlert = (draft: BrktAlertDraft | null) => {
      if (!draft) return;
      const number = ++this.alertNumber;
      alerts.push({ ...draft, number, id: String(number).padStart(8, '0') });
    };

    if (this.currentMarket?.day !== scan.day) {
      if (this.currentMarket) this.previousMarket = this.currentMarket;
      this.currentMarket = { day: scan.day, market: scan.market };
    }

    const isNewDay = this.lastScanDay !== scan.day;
    if (isNewDay) {
      this.lastScanDay = scan.day;
      addAlert(brktNewListAlert(now, picked.length));
    }

    const scanBySymbol = new Map(scan.coins.map((c) => [c.symbol, c]));
    const loaded = new Map<
      string,
      {
        closed: Candle[];
        live: Candle | null;
        all: Candle[];
        atr: number[];
        indexByTime: Map<number, number>;
      }
    >();

    // Step 1: fetch 1h candles (and daily chart/range/volume once per UTC day) in parallel across union of Paper + Bot.
    let failed = 0;
    const activeSymbols = [...this.coins.keys()];
    const fetchSymbolsList = [...activeSymbols, ...botExtraSymbols];
    await pool(fetchSymbolsList, 4, async (symbol) => {
      const coin = this.coins.get(symbol) ?? this.botExtraCoins.get(symbol)!;
      try {
        await this.ensureDaily(coin, scanBySymbol.get(symbol), scan.day, now);
        const all = await coin.h1.read(now);
        const { closed, live } = splitLive(all, now);
        const indexByTime = new Map<number, number>();
        closed.forEach((c, idx) => indexByTime.set(c.openTime, idx));
        loaded.set(symbol, { closed, live, all, atr: smaAtr(closed, settings.atrLen), indexByTime });
      } catch (error) {
        if (this.coins.has(symbol)) failed++;
        problems.push(`Brkt ${symbol}: ${error instanceof Error ? error.message : error}`);
      }
    });
    if (failed > 0 && failed === activeSymbols.length) throw new Error(problems.at(-1));

    // Baseline brand-new coins to the latest closed 1h bar without retroactive triggers.
    for (const symbol of activeSymbols) {
      const coin = this.coins.get(symbol)!;
      const data = loaded.get(symbol);
      if (!data || data.closed.length === 0) continue;
      if (coin.memory.candle === 0 && !coin.memory.trade && !coin.memory.shadowTrade) {
        coin.memory.candle = data.closed[data.closed.length - 1].openTime;
      }
    }

    const barTimesSet = new Set<number>();
    for (const symbol of activeSymbols) {
      const coin = this.coins.get(symbol)!;
      const data = loaded.get(symbol);
      if (!data) continue;
      for (const bar of data.closed) {
        if (bar.openTime > coin.memory.candle) barTimesSet.add(bar.openTime);
      }
    }
    const barTimes = [...barTimesSet].sort((a, b) => a - b);

    // Step 2: evaluate exits then entries chronologically bar-by-bar so multi-hour catch-up never skips exits.
    const orderedSymbols = [...listed, ...activeSymbols.filter((s) => !listed.has(s))];
    const openCounts = {
      total: 0,
      long: 0,
      short: 0,
    };
    for (const coin of this.coins.values()) {
      if (!coin.memory.trade || coin.memory.trade.pick.kind === 'watched') continue;
      openCounts.total++;
      if (coin.memory.trade.side === 'LONG') openCounts.long++;
      else openCounts.short++;
    }
    const adjustOpen = (side: Side, delta: 1 | -1) => {
      openCounts.total = Math.max(0, openCounts.total + delta);
      if (side === 'LONG') openCounts.long = Math.max(0, openCounts.long + delta);
      else openCounts.short = Math.max(0, openCounts.short + delta);
    };

    for (const barTime of barTimes) {
      for (const symbol of activeSymbols) {
        const coin = this.coins.get(symbol)!;
        const data = loaded.get(symbol);
        if (!data || barTime <= coin.memory.candle) continue;
        const idx = data.indexByTime.get(barTime);
        if (idx === undefined) continue;
        const closedSide = await this.checkCandleExits(
          coin,
          data.closed[idx],
          settings,
          now,
          changed,
          addAlert,
        );
        if (closedSide) adjustOpen(closedSide, -1);
      }
      for (const symbol of orderedSymbols) {
        const coin = this.coins.get(symbol);
        const data = loaded.get(symbol);
        if (!coin || !data || barTime <= coin.memory.candle) continue;
        const idx = data.indexByTime.get(barTime);
        if (idx === undefined) continue;
        coin.memory.candle = barTime;
        if (idx < BRKT3_MIN_BARS - 1) continue;
        const openedSide = await this.checkBarEntry(
          coin,
          listed.has(symbol),
          data.closed,
          idx,
          data.atr,
          scan,
          settings,
          openCounts,
          now,
          changed,
          addAlert,
        );
        if (openedSide) adjustOpen(openedSide, 1);
      }
    }

    // Step 2b: fire BrktBot immediately after Step 2 (1h candles + OI/LS + breakouts) and BEFORE Step 3 (history/funding).
    if (botOverlay) {
      try {
        await this.dispatchBotSignals(botOverlay, botPickedMap, loaded, scan, now);
      } catch (error) {
        this.log(`Bot signal handoff failed: ${error instanceof Error ? error.message : error}`);
      }
    }

    // Step 3: evaluate live forming-candle exits, :50 forming alerts, snapshots, and 1-year coin histories.
    for (const symbol of activeSymbols) {
      const coin = this.coins.get(symbol)!;
      const data = loaded.get(symbol);
      if (!data?.live) continue;
      const closedSide = await this.checkCandleExits(coin, data.live, settings, now, changed, addAlert, now);
      if (closedSide) adjustOpen(closedSide, -1);
    }

    for (const symbol of orderedSymbols) {
      const coin = this.coins.get(symbol);
      const data = loaded.get(symbol);
      if (!coin || !data) continue;
      const isListed = listed.has(symbol);
      await this.checkForming(
        coin,
        isListed,
        data.closed,
        data.live,
        scan,
        settings,
        openCounts,
        now,
        addAlert,
      );

      const currentPrice = (data.live ?? data.closed.at(-1))?.close ?? null;
      const atrValue = data.closed.length >= settings.atrLen ? data.atr.at(-1)! : NaN;
      const atrSlPct =
        currentPrice !== null ? adaptiveSlPct(atrValue, currentPrice, settings) : settings.maxSl;
      const rawSlPct =
        currentPrice !== null && Number.isFinite(atrValue) && currentPrice > 0
          ? (settings.atrMult * atrValue) / currentPrice
          : settings.maxSl;
      const liveR24 =
        data.closed.length >= BRKT3_R24_BARS ? rolling24hLevels(data.closed, data.closed.length) : null;
      const todayLevels = this.dailyLevelsFor(coin, startOfDay(now), scan.day);
      const yestVol = todayLevels?.yestVolume ?? coin.yestVolume;
      const vol50Passed = yestVol >= BRKT3_MIN_VOLUME_USD;
      let waitingOiChange: number | null = null;
      let waitingOiPassed: boolean | null = null;
      const latestBarTime = data.live?.openTime ?? data.closed.at(-1)?.openTime;
      const prevClosedBarTime = data.closed.at(-1)?.openTime;
      if (isListed && latestBarTime !== undefined && !coin.memory.trade) {
        let oiPair = await this.oiForBar(coin, latestBarTime);
        if (
          (oiPair.now === null || oiPair.prev12h === null) &&
          prevClosedBarTime !== undefined &&
          prevClosedBarTime !== latestBarTime
        ) {
          oiPair = await this.oiForBar(coin, prevClosedBarTime);
        }
        if (oiPair.now !== null && oiPair.prev12h !== null) {
          const oiGate = passesContractOiGate(oiPair.now, oiPair.prev12h);
          waitingOiChange = oiGate.oiChange12h;
          waitingOiPassed = oiGate.passed;
        }
      }
      if (currentPrice !== null) {
        coin.last = {
          price: currentPrice,
          r24High: liveR24?.high ?? coin.prevHigh,
          r24Low: liveR24?.low ?? coin.prevLow,
          atrSlPct,
          rawSlPct,
          brkt3: {
            oiChange12h: waitingOiChange,
            oiPassed: waitingOiPassed,
            takerBuyRatio: null,
            takerPassed: null,
            vol50Passed,
          },
          h1: data.all,
          d1: coin.d1,
        };
      }

      if (isListed && data.closed.length >= BRKT3_MIN_BARS && this.history) {
        const historyInput = {
          symbol,
          closed1h: data.closed,
          live1h: data.live,
          prevHigh: liveR24?.high ?? coin.prevHigh,
          prevLow: liveR24?.low ?? coin.prevLow,
          yestVolume: yestVol,
          daily: coin.d1.filter((c) => c.closeTime < coin.d1FetchedAt),
          scanDay: scan.day,
          marketForDay: (day: number) => this.marketFor(day, scan),
          market: scan.market,
          lsByBarTime: coin.lsByBarTime,
          oiByBarTime: coin.oiByBarTime,
          rules: coin.rules,
          settings,
          now,
        };
        for (const barTime of this.history.neededMetricBars(historyInput)) {
          await Promise.all([this.globAccForBar(coin, barTime), this.oiForBar(coin, barTime)]);
        }
        const doc = this.history.update(historyInput);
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
    const funding = await fetchLiveFundingMap(now);

    return {
      ...this.documents(visible, scan, settings, openCounts, now, funding),
      memory: {
        alertNumber: this.alertNumber,
        lastScanDay: this.lastScanDay,
        coins: Object.fromEntries(
          [...this.coins].map(([symbol, { pick, rules, memory }]) => [symbol, { pick, rules, memory }]),
        ),
        unsent: alerts.filter((a) => a.notify),
        ...(this.brkt2SettingsMigrated ? { brkt2SettingsMigrated: true } : {}),
        ...(this.currentMarket ? { currentMarket: this.currentMarket } : {}),
        ...(this.previousMarket ? { previousMarket: this.previousMarket } : {}),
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
          d1FetchedAt: 0,
          d1: [],
          prevHigh: 0,
          prevLow: 0,
          yestVolume: 0,
          lsByBarTime: new Map(),
          oiByBarTime: new Map(),
          last: null,
        });
      }
    }
    return new Set(picks.keys());
  }

  /** Tracks Bot-only symbols (Sync = Off or rotated open bot trades) isolated from Paper coins. */
  private updateBotExtraCoins(
    savedScan: SavedScan,
    botPicked: PickedCoin[],
    openSymbols: readonly string[],
  ): string[] {
    const needed = new Map<string, Picked>();
    for (const p of botPicked) needed.set(p.symbol, { kind: p.kind, rank: p.rank });
    for (const sym of openSymbols) {
      if (!needed.has(sym)) needed.set(sym, { kind: 'volatile', rank: 99 });
    }
    const extra: string[] = [];
    for (const [symbol, pick] of needed) {
      if (this.coins.has(symbol)) {
        const old = this.botExtraCoins.get(symbol);
        if (old) {
          old.h1.close();
          this.botExtraCoins.delete(symbol);
        }
        continue;
      }
      const existing = this.botExtraCoins.get(symbol);
      const rules = savedScan.rules[symbol] ?? existing?.rules ?? this.lastKnownRules.get(symbol);
      if (!rules) continue;
      this.lastKnownRules.set(symbol, rules);
      if (existing) {
        Object.assign(existing, { pick, rules });
      } else {
        this.botExtraCoins.set(symbol, {
          symbol,
          pick,
          rules,
          memory: { candle: 0, formingCandle: 0, trade: null, shadowTrade: null },
          h1: new CandleCache(symbol, '1h', 120, this.stream),
          d1Day: 0,
          d1FetchedAt: 0,
          d1: [],
          prevHigh: 0,
          prevLow: 0,
          yestVolume: 0,
          lsByBarTime: new Map(),
          oiByBarTime: new Map(),
          last: null,
        });
      }
      extra.push(symbol);
    }
    for (const [symbol, coin] of this.botExtraCoins) {
      if (needed.has(symbol)) continue;
      coin.h1.close();
      this.botExtraCoins.delete(symbol);
    }
    for (const symbol of this.lastKnownRules.keys()) {
      if (!this.coins.has(symbol) && !this.botExtraCoins.has(symbol) && !needed.has(symbol)) {
        this.lastKnownRules.delete(symbol);
      }
    }
    return extra;
  }

  /**
   * Evaluates Bot breakouts on the latest closed 1h bar completely independent of Paper's open trades,
   * Paper's enabled toggle, and Paper's maxOpen caps, strictly excluding watched coins.
   */
  private async dispatchBotSignals(
    overlay: BrktBotWatchOverlay,
    botPickedMap: ReadonlyMap<string, PickedCoin>,
    loaded: ReadonlyMap<
      string,
      {
        closed: Candle[];
        live: Candle | null;
        all: Candle[];
        atr: number[];
        indexByTime: Map<number, number>;
      }
    >,
    scan: SavedScan['scan'],
    now: number,
  ): Promise<void> {
    const botSettings = overlay.strategy;
    const candidates: BotSignalCandidate[] = [];
    const barUpdates: BotMarketBarUpdate[] = [];

    for (const [symbol, data] of loaded) {
      const coin = this.coins.get(symbol) ?? this.botExtraCoins.get(symbol);
      if (!coin) continue;
      const markPrice = (data.live ?? data.closed.at(-1))?.close ?? 0;
      barUpdates.push({
        symbol,
        closedBars: data.closed,
        liveBar: data.live,
        markPrice,
        decimals: coin.rules.decimals,
        tick: coin.rules.tick,
      });

      const pick = overlay.evaluateEntries ? botPickedMap.get(symbol) : undefined;
      if (!pick) continue;
      const idx = data.closed.length - 1;
      if (idx < BRKT3_MIN_BARS - 1) continue;

      const barDay = startOfDay(data.closed[idx].openTime);
      if (barDay !== scan.day) continue;
      const levels = this.dailyLevelsFor(coin, barDay, scan.day);
      if (!levels || levels.yestVolume < BRKT3_MIN_VOLUME_USD) continue;

      const atrSeries = botSettings.atrLen === 14 ? data.atr : smaAtr(data.closed, botSettings.atrLen);
      const signal = evaluateBrktBar({
        candles: data.closed,
        index: idx,
        market: this.marketFor(barDay, scan),
        settings: botSettings,
        rules: coin.rules,
        atr: atrSeries,
      });
      if (!signal) continue;

      const takerGate = passesTakerFlowGate(signal.side, signal.bar);
      if (!takerGate.passed) continue;

      const [globAcc, oiPair] = await Promise.all([
        this.globAccForBar(coin, signal.bar.openTime),
        this.oiForBar(coin, signal.bar.openTime),
      ]);
      const oiGate = passesContractOiGate(oiPair.now, oiPair.prev12h);
      if (!oiGate.passed) continue;

      const confidence = scoreBrktConfidence({
        side: signal.side,
        barOpen: signal.bar.open,
        barHigh: signal.bar.high,
        barLow: signal.bar.low,
        barClose: signal.bar.close,
        level: signal.level,
        atr: signal.atrValue,
        atrMult: botSettings.atrMult,
        maxSl: botSettings.maxSl,
        yestQuoteVolume: levels.yestVolume,
        rank: pick.rank,
        globAcc,
      });
      if (!meetsBrkt3Confidence(confidence, botSettings.minConfidence)) continue;

      const ruleCPassed =
        confidence.score >= 4 || (confidence.score === 3 && confidence.checks.retailTrapped);
      candidates.push({
        symbol,
        side: signal.side,
        rank: pick.rank,
        pickKind: pick.kind,
        barOpenTime: signal.bar.openTime,
        barCloseTime: signal.bar.closeTime,
        openedAt: signal.openedAt,
        entryPrice: signal.prices.entry,
        stopLoss: signal.prices.stopLoss,
        takeProfit: signal.prices.takeProfit,
        slPct: signal.slPct,
        tpPct: signal.tpPct,
        atrMult: botSettings.atrMult,
        rr: botSettings.rr,
        livePrice: data.live?.close ?? signal.bar.close,
        decimals: coin.rules.decimals,
        tick: coin.rules.tick,
        confidence,
        brkt3: {
          oiChange12h: oiGate.oiChange12h,
          oiPassed: oiGate.passed,
          takerBuyRatio: takerGate.takerBuyRatio,
          takerPassed: takerGate.passed,
          vol50Passed: true,
          ruleCPassed,
        },
        tierMult: riskMultForTier(confidence.tier, botSettings),
      });
    }

    await overlay.onSignals({ candidates, barUpdates, paperTrades: this.trades, now });
  }

  /** Uses scan prevHigh/prevLow/volume when present, and loads cached 1d candles once per UTC day for charts and fallback. */
  private async ensureDaily(
    coin: BrktCoin,
    scanned: { prevHigh?: number; prevLow?: number; volume?: number } | undefined,
    scanDay: number,
    now: number,
  ): Promise<void> {
    const today = startOfDay(now);
    const staleDay = today > startOfDay(coin.d1FetchedAt) && now - today >= DAILY_SETTLE_DELAY;
    if (coin.d1Day === scanDay && !staleDay && coin.prevHigh > 0 && coin.prevLow > 0 && coin.yestVolume > 0) {
      return;
    }
    coin.prevHigh = scanned?.prevHigh ?? 0;
    coin.prevLow = scanned?.prevLow ?? 0;
    coin.yestVolume = scanned?.volume ?? 0;
    const rawDaily = await fetchCandles({ symbol: coin.symbol, interval: '1d', limit: 100 });
    const closedDays = splitLive(rawDaily, now).closed;
    coin.d1 = rawDaily;
    coin.d1Day = scanDay;
    coin.d1FetchedAt = now;
    if ((coin.prevHigh <= 0 || coin.prevLow <= 0 || coin.yestVolume <= 0) && closedDays.length > 0) {
      const yesterday =
        closedDays.find((c) => startOfDay(c.openTime) === scanDay - DAY) ?? closedDays.at(-1)!;
      if (coin.prevHigh <= 0) coin.prevHigh = yesterday.high;
      if (coin.prevLow <= 0) coin.prevLow = yesterday.low;
      if (coin.yestVolume <= 0) coin.yestVolume = yesterday.quoteVolume;
    }
  }

  /** Resolves prior-UTC-day high, low, and quote volume for a bar's UTC day using finalized cached 1d candles across midnight. */
  private dailyLevelsFor(
    coin: BrktCoin,
    barDay: number,
    scanDay: number,
  ): { prevHigh: number; prevLow: number; yestVolume: number } | null {
    if (barDay === scanDay) {
      return coin.prevHigh > 0 && coin.prevLow > 0
        ? { prevHigh: coin.prevHigh, prevLow: coin.prevLow, yestVolume: coin.yestVolume }
        : null;
    }
    const prevDay = coin.d1.find(
      (c) => c.closeTime < coin.d1FetchedAt && startOfDay(c.openTime) === barDay - DAY,
    );
    if (!prevDay || prevDay.high <= 0 || prevDay.low <= 0) return null;
    return { prevHigh: prevDay.high, prevLow: prevDay.low, yestVolume: prevDay.quoteVolume };
  }

  /** Computes prior closed-UTC-day 30d and 90d price levels strictly before [barDay]. */
  private periodLevelsFor(coin: BrktCoin, barDay: number): BrktLevels | null {
    const closed = coin.d1.filter((c) => c.closeTime < coin.d1FetchedAt);
    if (closed.length === 0) return null;
    return roundBrktLevels(computeBrktLevels(closed, barDay), coin.rules);
  }

  private marketFor(barDay: number, scan: SavedScan['scan']): SavedScan['scan']['market'] {
    if (this.previousMarket?.day === barDay) return this.previousMarket.market;
    if (this.currentMarket?.day === barDay) return this.currentMarket.market;
    return scan.market;
  }

  private async checkCandleExits(
    coin: BrktCoin,
    candle: Candle,
    settings: BrktSettings,
    now: number,
    changed: Map<string, BrktTradeRecord>,
    addAlert: (draft: BrktAlertDraft | null) => void,
    liveNow?: number,
  ): Promise<Side | null> {
    // Evaluate active and shadow trade slots independently so closing one never interferes with the other.
    let closedActiveSide: Side | null = null;
    for (const slot of ['trade', 'shadowTrade'] as const) {
      const trade = coin.memory[slot];
      if (!trade || candle.openTime < trade.openedAt) continue;
      // On a normal :00:03 tick, do not close a brand-new trade on a 3-second-old forming candle until the next minute.
      if (liveNow !== undefined && candle.openTime === trade.openedAt && liveNow - trade.openedAt < 60_000) {
        continue;
      }
      const exit = checkOpenTradeExit(trade, candle, liveNow);
      if (!exit) continue;
      await this.closeTrade(coin, slot, trade, exit.won, exit.closedAt, settings, now, changed, addAlert);
      if (slot === 'trade' && trade.pick.kind !== 'watched') closedActiveSide = trade.side;
    }
    return closedActiveSide;
  }

  private async closeTrade(
    coin: BrktCoin,
    slot: 'trade' | 'shadowTrade',
    trade: BrktTradeRecord,
    exitWon: boolean,
    closedAt: number,
    settings: BrktSettings,
    now: number,
    changed: Map<string, BrktTradeRecord>,
    addAlert: (draft: BrktAlertDraft | null) => void,
  ): Promise<void> {
    let fundingR = 0;
    try {
      const fundingStart = trade.openedAt + FUNDING_OPEN_GRACE_MS;
      const rates = await fetchFundingRates(coin.symbol, fundingStart, closedAt);
      fundingR = brktFundingR(
        trade.side,
        rates
          .filter((r) => r.fundingTime > fundingStart && r.fundingTime <= closedAt)
          .map((r) => r.fundingRate),
        trade.slPct,
      );
    } catch (error) {
      this.log(`Funding lookup failed for ${coin.symbol}: ${error instanceof Error ? error.message : error}`);
    }
    const priceR = brktResultOf(exitWon, trade.slPct, trade.tpPct);
    const closed: BrktTradeRecord = {
      ...trade,
      closedAt,
      won: priceR + fundingR > 0,
      r: priceR,
      fundingR,
    };
    coin.memory[slot] = null;
    this.upsertTrade(changed, closed);
    if (slot === 'trade') addAlert(brktClosedAlert(closed, settings, now));
  }

  /** Lazily loads REST period=1h Global Account L/S ratio at timestamp === barOpenTime (exact 60m lag before close). */
  private async globAccForBar(coin: BrktCoin, barOpenTime: number): Promise<number | null> {
    const cached = coin.lsByBarTime.get(barOpenTime);
    if (cached !== undefined) return cached;
    try {
      const rows = await this.fetchLongShort(coin.symbol, barOpenTime - 24 * HOUR, barOpenTime, 48);
      for (const row of rows) coin.lsByBarTime.set(row.timestamp, row.longShortRatio);
      // Bound cache size per coin so memory stays small over months of uptime.
      if (coin.lsByBarTime.size > 200) {
        const keys = [...coin.lsByBarTime.keys()].sort((a, b) => a - b);
        for (const k of keys.slice(0, keys.length - 120)) coin.lsByBarTime.delete(k);
      }
      return coin.lsByBarTime.get(barOpenTime) ?? null;
    } catch (error) {
      this.log(`L/S lookup failed for ${coin.symbol}: ${error instanceof Error ? error.message : error}`);
      return null;
    }
  }

  /**
   * Lazily loads REST period=1h Contract Open Interest for both barOpenTime (t) and barOpenTime - 12h.
   * Requires BOTH timestamps in cache before returning a cache hit; fails closed on network error.
   */
  private async oiForBar(
    coin: BrktCoin,
    barOpenTime: number,
  ): Promise<{ now: number | null; prev12h: number | null }> {
    const prevTime = barOpenTime - BRKT3_OI_LOOKBACK_HOURS * HOUR;
    const cachedNow = coin.oiByBarTime.get(barOpenTime);
    const cachedPrev = coin.oiByBarTime.get(prevTime);
    if (cachedNow !== undefined && cachedPrev !== undefined) {
      return { now: cachedNow, prev12h: cachedPrev };
    }
    try {
      const rows = await this.fetchOpenInterest(coin.symbol, barOpenTime - 24 * HOUR, barOpenTime, 48);
      for (const row of rows) coin.oiByBarTime.set(row.timestamp, row.sumOpenInterest);
      if (coin.oiByBarTime.size > 200) {
        const keys = [...coin.oiByBarTime.keys()].sort((a, b) => a - b);
        for (const k of keys.slice(0, keys.length - 120)) coin.oiByBarTime.delete(k);
      }
      return {
        now: coin.oiByBarTime.get(barOpenTime) ?? null,
        prev12h: coin.oiByBarTime.get(prevTime) ?? null,
      };
    } catch (error) {
      this.log(`OI lookup failed for ${coin.symbol}: ${error instanceof Error ? error.message : error}`);
      return { now: null, prev12h: null };
    }
  }

  private async checkBarEntry(
    coin: BrktCoin,
    listed: boolean,
    closed: Candle[],
    index: number,
    atr: number[],
    scan: SavedScan['scan'],
    settings: BrktSettings,
    openCounts: { total: number; long: number; short: number },
    now: number,
    changed: Map<string, BrktTradeRecord>,
    addAlert: (draft: BrktAlertDraft | null) => void,
  ): Promise<Side | null> {
    if (coin.memory.trade || !listed || !settings.enabled) return null;
    const isWatched = coin.pick.kind === 'watched';
    // Gate strategy maxOpen BEFORE confidence/gate scoring so full slots never over-sample shadow trades into byTier.
    // Watched coins are tracked outside Brkt3 strategy performance and never consume or block strategy slots.
    if (!isWatched && settings.maxOpen > 0 && openCounts.total >= settings.maxOpen) return null;
    // On historical catch-up bars, skip entries whose next 1h bar is missing or zero-volume (delisted or halted).
    if (index < closed.length - 1) {
      const nextBar = closed[index + 1];
      if (nextBar.openTime !== closed[index].openTime + HOUR || nextBar.quoteVolume <= 0) return null;
    }

    const barDay = startOfDay(closed[index].openTime);
    const levels = this.dailyLevelsFor(coin, barDay, scan.day);
    if (!levels) return null;

    const signal = evaluateBrktBar({
      candles: closed,
      index,
      market: this.marketFor(barDay, scan),
      settings,
      rules: coin.rules,
      atr,
    });
    if (!signal) return null;
    // Gate per-side cap right after breakout direction is known and before shadow/tier logging.
    if (!isWatched && settings.maxPerSide > 0) {
      const sideOpen = signal.side === 'LONG' ? openCounts.long : openCounts.short;
      if (sideOpen >= settings.maxPerSide) return null;
    }

    const vol50Passed = levels.yestVolume >= BRKT3_MIN_VOLUME_USD;
    const takerGate = passesTakerFlowGate(signal.side, signal.bar);
    if (signal.bar.takerBuyQuoteVolume === undefined) {
      this.log(`takerBuyQuoteVolume missing on closed bar ${coin.symbol} @ ${signal.bar.openTime}`);
    }
    const [globAcc, oiPair] = await Promise.all([
      this.globAccForBar(coin, signal.bar.openTime),
      this.oiForBar(coin, signal.bar.openTime),
    ]);
    const oiGate = passesContractOiGate(oiPair.now, oiPair.prev12h);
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
      yestQuoteVolume: levels.yestVolume,
      rank: coin.pick.rank,
      globAcc,
    });
    const confPassed = meetsBrkt3Confidence(confidence, settings.minConfidence);
    const ruleCPassed = confidence.score >= 4 || (confidence.score === 3 && confidence.checks.retailTrapped);
    const brkt3: Brkt3GateState = {
      oiChange12h: oiGate.oiChange12h,
      oiPassed: oiGate.passed,
      takerBuyRatio: takerGate.takerBuyRatio,
      takerPassed: takerGate.passed,
      vol50Passed,
      ruleCPassed,
    };
    const periodLevels = this.periodLevelsFor(coin, barDay);
    const levelContext = periodLevels
      ? evaluateBrktLevelContext(signal.side, signal.prices.entry, signal.prices.takeProfit, periodLevels)
      : undefined;

    if (vol50Passed && oiGate.passed && takerGate.passed && confPassed) {
      const riskMult = riskMultForTier(confidence.tier, settings);
      const record: BrktTradeRecord = {
        id: `${coin.symbol}-${signal.candle}`,
        strategyVersion: BRKT_STRATEGY_VERSION,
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
        atrMult: settings.atrMult,
        rr: settings.rr,
        risk: settings.risk * riskMult,
        riskMult,
        shadow: false,
        confidence,
        brkt3,
        ...(periodLevels ? { levels: periodLevels, levelContext } : {}),
        r: null,
        fundingR: 0,
        decimals: coin.rules.decimals,
      };
      coin.memory.trade = record;
      this.upsertTrade(changed, record);
      addAlert(brktEntryAlert(record, settings, now));
      return isWatched ? null : record.side;
    }

    const rejectReasons: Brkt3RejectReason[] = [];
    if (!vol50Passed) rejectReasons.push('VOL50');
    if (!oiGate.passed) rejectReasons.push('OI_12H');
    if (!takerGate.passed) rejectReasons.push('TAKER_52');
    if (!confPassed) {
      if (settings.minConfidence === 'MED' && confidence.score === 3 && !confidence.checks.retailTrapped) {
        rejectReasons.push('RULE_C');
      } else {
        rejectReasons.push('SCORE');
      }
    }

    if (!coin.memory.shadowTrade) {
      // Log Brkt3-filtered breakouts silently for unbiased live gate auditing without blocking active slots.
      const shadowRecord: BrktTradeRecord = {
        id: `${coin.symbol}-${signal.candle}`,
        strategyVersion: BRKT_STRATEGY_VERSION,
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
        atrMult: settings.atrMult,
        rr: settings.rr,
        risk: settings.risk,
        riskMult: 1,
        shadow: true,
        confidence,
        brkt3,
        rejectReasons,
        ...(periodLevels ? { levels: periodLevels, levelContext } : {}),
        r: null,
        fundingR: 0,
        decimals: coin.rules.decimals,
      };
      coin.memory.shadowTrade = shadowRecord;
      this.upsertTrade(changed, shadowRecord);
      // Sub-$50M picks are non-triggering and emit zero alerts; >=$50M rejects emit a silent in-app filtered log.
      if (vol50Passed) addAlert(brktEntryAlert(shadowRecord, settings, now));
    }
    return null;
  }

  private async checkForming(
    coin: BrktCoin,
    listed: boolean,
    closed: Candle[],
    live: Candle | null,
    scan: SavedScan['scan'],
    settings: BrktSettings,
    openCounts: { total: number; long: number; short: number },
    now: number,
    addAlert: (draft: BrktAlertDraft | null) => void,
  ): Promise<void> {
    // Optional heads-up at :50 when a listed coin is breaking out on the live forming 1h candle.
    const isWatched = coin.pick.kind === 'watched';
    if (
      coin.memory.trade ||
      !listed ||
      !settings.enabled ||
      !settings.alerts.forming ||
      !live ||
      coin.memory.formingCandle === live.openTime ||
      (!isWatched && settings.maxOpen > 0 && openCounts.total >= settings.maxOpen)
    ) {
      return;
    }

    const liveDay = startOfDay(live.openTime);
    const levels = this.dailyLevelsFor(coin, liveDay, scan.day);
    if (!levels || levels.yestVolume < BRKT3_MIN_VOLUME_USD) return;

    const forming = checkFormingBreakout(
      closed,
      live,
      levels.prevHigh,
      levels.prevLow,
      this.marketFor(liveDay, scan),
      settings,
      coin.rules,
      now,
    );
    if (!forming) return;
    if (!isWatched && settings.maxPerSide > 0) {
      const sideOpen = forming.side === 'LONG' ? openCounts.long : openCounts.short;
      if (sideOpen >= settings.maxPerSide) return;
    }
    if (!passesTakerFlowGate(forming.side, forming.bar).passed) return;

    // At :50 of hour t, REST period=1h @ live.openTime (t) is already 50 minutes old and finalized (zero lookahead).
    const [globAcc, oiPair] = await Promise.all([
      this.globAccForBar(coin, live.openTime),
      this.oiForBar(coin, live.openTime),
    ]);
    if (!passesContractOiGate(oiPair.now, oiPair.prev12h).passed) return;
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
      yestQuoteVolume: levels.yestVolume,
      rank: coin.pick.rank,
      globAcc,
    });
    if (!meetsBrkt3Confidence(confidence, settings.minConfidence)) return;

    const periodLevels = this.periodLevelsFor(coin, liveDay);
    const levelContext = periodLevels
      ? evaluateBrktLevelContext(forming.side, forming.prices.entry, forming.prices.takeProfit, periodLevels)
      : undefined;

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
        levelContext,
      ),
    );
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
      this.lastKnownRules.set(symbol, coin.rules);
      coin.h1.close();
      this.coins.delete(symbol);
    }
  }

  private documents(
    visible: Set<string>,
    scan: SavedScan['scan'],
    settings: BrktSettings,
    openCounts: { total: number; long: number; short: number },
    now: number,
    funding: Map<string, LiveFunding>,
  ) {
    const charts = new Map<number, BrktChartDocument>();
    const views: BrktCoinView[] = [];
    const today = startOfDay(now);
    const market = this.marketFor(today, scan);
    const foundBlocks = blocks(market, settings);
    const allBlocked =
      foundBlocks.some(({ sides }) => sides.includes('LONG')) &&
      foundBlocks.some(({ sides }) => sides.includes('SHORT'));

    let watched = 0;
    for (const symbol of visible) {
      const coin = this.coins.get(symbol)!;
      const chart = coin.pick.kind === 'watched' ? 2 + Math.floor(watched++ / CHART_COINS) : 1;
      const levels = this.dailyLevelsFor(coin, today, scan.day);
      views.push(
        brktCoinView({
          symbol,
          kind: coin.pick.kind,
          chart,
          rules: coin.rules,
          settings,
          price: coin.last?.price ?? null,
          prevHigh: coin.last?.r24High ?? levels?.prevHigh ?? coin.prevHigh,
          prevLow: coin.last?.r24Low ?? levels?.prevLow ?? coin.prevLow,
          atrSlPct: coin.last?.atrSlPct ?? settings.maxSl,
          rawSlPct: coin.last?.rawSlPct ?? settings.maxSl,
          yestVolume: levels?.yestVolume ?? coin.yestVolume,
          trade: coin.memory.trade,
          shadowTrade: coin.memory.shadowTrade ?? null,
          brkt3: coin.last?.brkt3 ?? null,
          levels: this.periodLevelsFor(coin, today),
          funding: funding.get(symbol) ?? null,
          allBlocked,
          now,
        }),
      );
      const document = charts.get(chart) ?? { checkedAt: now, coins: {} };
      if (coin.last) document.coins[symbol] = brktCoinChart(coin.last.h1, coin.last.d1);
      charts.set(chart, document);
    }

    return {
      live: brktLiveDocument(
        market,
        settings,
        views,
        openCounts.total,
        now,
        openCounts.long,
        openCounts.short,
      ),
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
      maxPerSide,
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
      maxPerSide,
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
