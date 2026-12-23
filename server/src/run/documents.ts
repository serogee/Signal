import type { LiveFunding } from '../binance/client.ts';
import { roundOrder, roundPrice, type PriceRules } from '../price.ts';
import { blocks, type Market } from '../scan/market.ts';
import type { PickedCoin } from '../scan/pick-coins.ts';
import type { Scan } from '../scan/scan.ts';
import { CURRENT, type Settings } from '../settings.ts';
import type { Picked } from '../results/trades.ts';
import type { CoinMemory } from '../strategy/follow.ts';
import { checksAt, type Analysis, type Check, type Setup, type Side } from '../strategy/setup.ts';
import type { Candle } from '../strategy/candles.ts';
import type { Macd, TrendMagic } from '../strategy/indicators.ts';

// These are the documents that the app reads. The files in contract/ show one of each, and both sides test them.

export type CoinStatus = 'LOADING' | 'NOT_READY' | 'READY' | 'BLOCKED' | 'IN_TRADE';

/** Numbers that are packed as 4 bytes each, because Firestore indexes every number in a list. */
type Packed = Uint8Array;

export interface CoinView {
  symbol: string;
  kind: Picked['kind'];
  status: CoinStatus;
  side: Side | null;
  price: number;
  entry: number;
  stopLoss: number;
  takeProfit: number;
  /** When the open trade was entered, or null without one. */
  openedAt: number | null;
  decimals: number;
  /** The smallest price step. The app needs it for the prices of a late entry. */
  tick: number;
  /** For the side of the open trade, also after the line turned. */
  checks: Check[];
  /** The last candles of each check, for the small drawings. */
  mini: { macd: Packed; signal: Packed; biggerLine: Packed; biggerClose: Packed; biggerMacd: Packed } | null;
  /** Number of the charts document that has the lines of this coin. */
  chart: number;
  /** Latest Binance live funding snapshot, or null when unavailable. */
  funding?: LiveFunding | null;
}

export interface LiveDocument {
  checkedAt: number;
  current: string;
  bigger: string;
  alt14: number;
  btc7: number;
  btc30: number;
  /** The changes above that stop a side now. */
  blockedBy: (keyof Market)[];
  longsBlocked: boolean;
  shortsBlocked: boolean;
  coins: CoinView[];
}

interface ChartLines {
  /** Open time of the first candle. The others follow without gaps in [step] milliseconds. */
  from: number;
  step: number;
  line: Packed;
  trend: Packed;
  macd: Packed;
  signal: Packed;
}

export interface ChartDocument {
  checkedAt: number;
  coins: Record<string, { current: ChartLines; bigger: ChartLines }>;
}

export interface ScanDocument {
  time: number;
  day: number;
  total: number;
  picked: PickedCoin[];
  coins: Scan['coins'];
  symbols: string[];
}

const MINI_CANDLES = 12;
const CHART_CANDLES = 300;

const pack = (values: number[], size: number): Packed =>
  new Uint8Array(Float32Array.from(values.slice(-size)).buffer);

export function coinView(
  symbol: string,
  kind: Picked['kind'],
  chart: number,
  rules: PriceRules,
  settings: Settings,
  checked: { analysis: Analysis; setup: Setup; memory: CoinMemory } | null,
  funding: LiveFunding | null = null,
): CoinView {
  const openedAt = checked?.memory.trade?.openedAt ?? null;
  const empty = { symbol, kind, chart, openedAt, decimals: rules.decimals, tick: rules.tick, funding };
  if (!checked) {
    const prices = { price: 0, entry: 0, stopLoss: 0, takeProfit: 0 };
    return { ...empty, ...prices, status: 'LOADING', side: null, checks: [], mini: null };
  }
  const { analysis: a, setup, memory } = checked;
  const order = memory.trade ?? memory.order;
  const side = order?.side ?? setup.side;
  const status: CoinStatus = memory.trade
    ? 'IN_TRADE'
    : memory.order
      ? 'READY'
      : setup.phase === 'LOADING' || setup.phase === 'BLOCKED'
        ? setup.phase
        : 'NOT_READY';
  return {
    ...empty,
    status,
    side: status === 'LOADING' ? null : side,
    price: roundPrice((a.live ?? a.candles.at(-1))?.close ?? 0, rules),
    ...roundOrder(side, memory.trade?.entry ?? setup.level, order?.terms ?? settings, rules),
    checks:
      memory.trade && setup.phase !== 'LOADING' ? checksAt(a, a.candles.length - 1, side) : setup.checks,
    mini: {
      macd: pack(a.macd.macd, MINI_CANDLES),
      signal: pack(a.macd.signal, MINI_CANDLES),
      biggerLine: pack(a.biggerTrend.line, MINI_CANDLES),
      biggerClose: pack(
        a.biggerCandles.map((c) => c.close),
        MINI_CANDLES,
      ),
      biggerMacd: pack(a.biggerMacd.macd, MINI_CANDLES),
    },
  };
}

export function liveDocument(scan: Scan, settings: Settings, coins: CoinView[], now: number): LiveDocument {
  const found = blocks(scan.market, settings);
  return {
    checkedAt: now,
    current: CURRENT,
    bigger: settings.bigger,
    alt14: scan.market.alt14,
    btc7: scan.market.btc7,
    btc30: scan.market.btc30,
    blockedBy: found.map(({ by }) => by),
    longsBlocked: found.some(({ sides }) => sides.includes('LONG')),
    shortsBlocked: found.some(({ sides }) => sides.includes('SHORT')),
    coins,
  };
}

function chartLines(candles: Candle[], trend: TrendMagic, macd: Macd): ChartLines {
  const shown = candles.slice(-CHART_CANDLES);
  return {
    from: shown[0]?.openTime ?? 0,
    step: shown.length > 0 ? shown[0].closeTime + 1 - shown[0].openTime : 0,
    line: pack(trend.line, CHART_CANDLES),
    trend: new Uint8Array(Int8Array.from(trend.trend.slice(-CHART_CANDLES)).buffer),
    macd: pack(macd.macd, CHART_CANDLES),
    signal: pack(macd.signal, CHART_CANDLES),
  };
}

export const coinChart = (a: Analysis): ChartDocument['coins'][string] => ({
  current: chartLines(a.candles, a.trend, a.macd),
  bigger: chartLines(a.biggerCandles, a.biggerTrend, a.biggerMacd),
});

export const scanDocument = (scan: Scan, picked: PickedCoin[]): ScanDocument => ({
  ...{ time: scan.time, day: scan.day, total: scan.symbols.length, picked },
  // The numbers that are only used on the server stay out of the app's document.
  coins: scan.coins.map(({ range7, volumeRatio20, prevHigh, prevLow, ...coin }) => coin),
  symbols: scan.symbols,
});
