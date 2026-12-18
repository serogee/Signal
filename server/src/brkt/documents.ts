import { roundPrice, type PriceRules } from '../price.ts';
import type { Picked } from '../results/trades.ts';
import { blocks, type Market } from '../scan/market.ts';
import type { Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';
import type { BrktSettings } from './settings.ts';
import type { BrktTradeRecord } from './trades.ts';

export type BrktCoinStatus = 'LOADING' | 'WAITING' | 'TRIGGERED' | 'BLOCKED' | 'IN_TRADE';

type Packed = Uint8Array;

export interface BrktCoinView {
  symbol: string;
  kind: Picked['kind'];
  status: BrktCoinStatus;
  side: Side | null;
  price: number;
  prevHigh: number;
  prevLow: number;
  /** Current 3x ATR(14) stop share (clamped to minSl..maxSl). */
  atrSlPct: number;
  /** Active trade stop share when triggered or in trade, else atrSlPct. */
  slPct: number;
  /** Active trade target share when triggered or in trade, else atrSlPct * rr. */
  tpPct: number;
  /** Position notional in USD for configured risk (risk / slPct). */
  posUsd: number;
  entry: number;
  stopLoss: number;
  takeProfit: number;
  openedAt: number | null;
  decimals: number;
  tick: number;
  chart: number;
}

export interface BrktLiveDocument {
  checkedAt: number;
  enabled: boolean;
  alt14: number;
  btc7: number;
  btc30: number;
  btcRiseFilter: boolean;
  blockedBy: (keyof Market)[];
  longsBlocked: boolean;
  shortsBlocked: boolean;
  openCount: number;
  maxOpen: number;
  coins: BrktCoinView[];
}

export interface BrktChartSeries {
  from: number;
  step: number;
  open: Packed;
  high: Packed;
  low: Packed;
  close: Packed;
}

export interface BrktChartDocument {
  checkedAt: number;
  coins: Record<string, { h1: BrktChartSeries; d1: BrktChartSeries }>;
}

const HOUR = 3_600_000;
const DAY = 86_400_000;
const H1_CANDLES = 120;
const D1_CANDLES = 60;

const pack = (values: number[], size: number): Packed =>
  new Uint8Array(Float32Array.from(values.slice(-size)).buffer);

function seriesOf(candles: Candle[], size: number, fallbackStep: number): BrktChartSeries {
  const shown = candles.slice(-size);
  return {
    from: shown[0]?.openTime ?? 0,
    step: shown.length > 0 ? shown[0].closeTime + 1 - shown[0].openTime : fallbackStep,
    open: pack(
      shown.map((c) => c.open),
      size,
    ),
    high: pack(
      shown.map((c) => c.high),
      size,
    ),
    low: pack(
      shown.map((c) => c.low),
      size,
    ),
    close: pack(
      shown.map((c) => c.close),
      size,
    ),
  };
}

export const brktCoinChart = (h1: Candle[], d1: Candle[]): BrktChartDocument['coins'][string] => ({
  h1: seriesOf(h1, H1_CANDLES, HOUR),
  d1: seriesOf(d1, D1_CANDLES, DAY),
});

export interface BrktCoinViewInput {
  symbol: string;
  kind: Picked['kind'];
  chart: number;
  rules: PriceRules;
  settings: BrktSettings;
  price: number | null;
  prevHigh: number;
  prevLow: number;
  atrSlPct: number;
  trade: BrktTradeRecord | null;
  allBlocked: boolean;
  now: number;
}

export function brktCoinView({
  symbol,
  kind,
  chart,
  rules,
  settings,
  price,
  prevHigh,
  prevLow,
  atrSlPct,
  trade,
  allBlocked,
  now,
}: BrktCoinViewInput): BrktCoinView {
  const base = {
    symbol,
    kind,
    chart,
    prevHigh: prevHigh > 0 ? roundPrice(prevHigh, rules) : 0,
    prevLow: prevLow > 0 ? roundPrice(prevLow, rules) : 0,
    atrSlPct,
    decimals: rules.decimals,
    tick: rules.tick,
  };
  if (price === null) {
    const slPct = atrSlPct;
    const tpPct = slPct * settings.rr;
    return {
      ...base,
      status: 'LOADING',
      side: null,
      price: 0,
      slPct,
      tpPct,
      posUsd: slPct > 0 ? Math.round((settings.risk / slPct) * 100) / 100 : 0,
      entry: 0,
      stopLoss: 0,
      takeProfit: 0,
      openedAt: null,
    };
  }

  const roundedPrice = roundPrice(price, rules);
  if (trade) {
    const status: BrktCoinStatus = now - trade.openedAt < HOUR ? 'TRIGGERED' : 'IN_TRADE';
    return {
      ...base,
      status,
      side: trade.side,
      price: roundedPrice,
      slPct: trade.slPct,
      tpPct: trade.tpPct,
      posUsd: trade.slPct > 0 ? Math.round((trade.risk / trade.slPct) * 100) / 100 : 0,
      entry: trade.entry,
      stopLoss: trade.stopLoss,
      takeProfit: trade.takeProfit,
      openedAt: trade.openedAt,
    };
  }

  const slPct = atrSlPct;
  const tpPct = slPct * settings.rr;
  const status: BrktCoinStatus = !settings.enabled || allBlocked ? 'BLOCKED' : 'WAITING';
  return {
    ...base,
    status,
    side: null,
    price: roundedPrice,
    slPct,
    tpPct,
    posUsd: slPct > 0 ? Math.round((settings.risk / slPct) * 100) / 100 : 0,
    entry: 0,
    stopLoss: 0,
    takeProfit: 0,
    openedAt: null,
  };
}

export function brktLiveDocument(
  market: Market,
  settings: BrktSettings,
  coins: BrktCoinView[],
  openCount: number,
  now: number,
): BrktLiveDocument {
  const found = blocks(market, settings);
  return {
    checkedAt: now,
    enabled: settings.enabled,
    alt14: market.alt14,
    btc7: market.btc7,
    btc30: market.btc30,
    btcRiseFilter: settings.btcRiseFilter,
    blockedBy: found.map(({ by }) => by),
    longsBlocked: found.some(({ sides }) => sides.includes('LONG')),
    shortsBlocked: found.some(({ sides }) => sides.includes('SHORT')),
    openCount,
    maxOpen: settings.maxOpen,
    coins,
  };
}
