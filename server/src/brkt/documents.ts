import type { LiveFunding } from '../binance/client.ts';
import { roundPrice, type PriceRules } from '../price.ts';
import type { Picked } from '../results/trades.ts';
import { blocks, type Market } from '../scan/market.ts';
import type { Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';
import {
  liveConfidenceFromResult,
  riskMultForTier,
  waitingConfidence,
  type BrktLiveConfidence,
  type BrktMinConfidence,
} from './confidence.ts';
import { roundBrktLevels, type BrktLevels } from './levels.ts';
import type { BrktSettings } from './settings.ts';
import { BRKT3_MIN_VOLUME_USD } from './strategy.ts';
import type { Brkt3GateState, BrktTradeRecord } from './trades.ts';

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
  /** Effective dollar risk for this coin or open trade. */
  riskUsd: number;
  /** Effective tier risk multiplier (1 when flat or waiting). */
  riskMult: number;
  /** Position notional in USD for effective risk (riskUsd / slPct). */
  posUsd: number;
  /** True when suggested position notional is below Binance's $5 minimum order. */
  belowMinNotional: boolean;
  /** Pure 5-point confidence state (null only while loading). */
  confidence: BrktLiveConfidence | null;
  /** Brkt3 execution gate state (OI 12h, Taker 52%, $50M liquidity; null while loading). */
  brkt3?: Brkt3GateState | null;
  /** Prior closed-UTC-day 30d and 90d price levels (null while loading or unavailable). */
  levels: BrktLevels | null;
  /** Latest Binance live funding snapshot, or null when unavailable. */
  funding?: LiveFunding | null;
  /** True when showing a recent below-minConfidence shadow breakout. */
  filtered: boolean;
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
  maxPerSide: number;
  openLongCount: number;
  openShortCount: number;
  minConfidence: BrktMinConfidence;
  confidenceSizing: boolean;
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
const MIN_NOTIONAL_USD = 5;

const round2 = (value: number): number => Math.round(value * 100) / 100;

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
  rawSlPct?: number;
  yestVolume?: number;
  trade: BrktTradeRecord | null;
  shadowTrade?: BrktTradeRecord | null;
  brkt3?: Brkt3GateState | null;
  levels?: BrktLevels | null;
  funding?: LiveFunding | null;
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
  rawSlPct = atrSlPct,
  yestVolume = 0,
  trade,
  shadowTrade = null,
  brkt3 = null,
  levels = null,
  funding = null,
  allBlocked,
  now,
}: BrktCoinViewInput): BrktCoinView {
  const roundedLevels = levels ? roundBrktLevels(levels, rules) : null;
  const base = {
    symbol,
    kind,
    chart,
    prevHigh: prevHigh > 0 ? roundPrice(prevHigh, rules) : 0,
    prevLow: prevLow > 0 ? roundPrice(prevLow, rules) : 0,
    atrSlPct,
    decimals: rules.decimals,
    tick: rules.tick,
    funding,
  };
  if (price === null) {
    const slPct = atrSlPct;
    const tpPct = slPct * settings.rr;
    const riskUsd = round2(settings.risk);
    const posUsd = slPct > 0 ? round2(settings.risk / slPct) : 0;
    return {
      ...base,
      status: 'LOADING',
      side: null,
      price: 0,
      slPct,
      tpPct,
      riskUsd,
      riskMult: 1,
      posUsd,
      belowMinNotional: posUsd < MIN_NOTIONAL_USD,
      confidence: null,
      brkt3: null,
      levels: null,
      filtered: false,
      entry: 0,
      stopLoss: 0,
      takeProfit: 0,
      openedAt: null,
    };
  }

  const roundedPrice = roundPrice(price, rules);
  if (trade) {
    const status: BrktCoinStatus = now - trade.openedAt < HOUR ? 'TRIGGERED' : 'IN_TRADE';
    const riskUsd = round2(trade.risk);
    const posUsd = trade.slPct > 0 ? round2(trade.risk / trade.slPct) : 0;
    return {
      ...base,
      status,
      side: trade.side,
      price: roundedPrice,
      slPct: trade.slPct,
      tpPct: trade.tpPct,
      riskUsd,
      riskMult: trade.riskMult ?? 1,
      posUsd,
      belowMinNotional: posUsd < MIN_NOTIONAL_USD,
      confidence: trade.confidence ? liveConfidenceFromResult(trade.confidence) : null,
      brkt3: trade.brkt3 ?? brkt3,
      levels: trade.levels ? roundBrktLevels(trade.levels, rules) : roundedLevels,
      filtered: false,
      entry: trade.entry,
      stopLoss: trade.stopLoss,
      takeProfit: trade.takeProfit,
      openedAt: trade.openedAt,
    };
  }

  // Show a recent filtered shadow breakout during the 1-hour trigger window (excluding <$50M non-triggering skips).
  const showShadow =
    shadowTrade &&
    now - shadowTrade.openedAt < HOUR &&
    !(shadowTrade.rejectReasons?.includes('VOL50') ?? false);
  if (showShadow) {
    const mult = shadowTrade.confidence ? riskMultForTier(shadowTrade.confidence.tier, settings) : 1;
    const rawRisk = settings.risk * mult;
    const riskUsd = round2(rawRisk);
    const posUsd = shadowTrade.slPct > 0 ? round2(rawRisk / shadowTrade.slPct) : 0;
    return {
      ...base,
      status: 'TRIGGERED',
      side: shadowTrade.side,
      price: roundedPrice,
      slPct: shadowTrade.slPct,
      tpPct: shadowTrade.tpPct,
      riskUsd,
      riskMult: mult,
      posUsd,
      belowMinNotional: posUsd < MIN_NOTIONAL_USD,
      confidence: shadowTrade.confidence ? liveConfidenceFromResult(shadowTrade.confidence) : null,
      brkt3: shadowTrade.brkt3 ?? brkt3,
      levels: shadowTrade.levels ? roundBrktLevels(shadowTrade.levels, rules) : roundedLevels,
      filtered: true,
      entry: shadowTrade.entry,
      stopLoss: shadowTrade.stopLoss,
      takeProfit: shadowTrade.takeProfit,
      openedAt: shadowTrade.openedAt,
    };
  }

  const slPct = atrSlPct;
  const tpPct = slPct * settings.rr;
  const status: BrktCoinStatus = !settings.enabled || allBlocked ? 'BLOCKED' : 'WAITING';
  const riskUsd = round2(settings.risk);
  const posUsd = slPct > 0 ? round2(settings.risk / slPct) : 0;
  const waitingBrkt3: Brkt3GateState = brkt3 ?? {
    oiChange12h: null,
    oiPassed: null,
    takerBuyRatio: null,
    takerPassed: null,
    vol50Passed: yestVolume >= BRKT3_MIN_VOLUME_USD,
  };
  return {
    ...base,
    status,
    side: null,
    price: roundedPrice,
    slPct,
    tpPct,
    riskUsd,
    riskMult: 1,
    posUsd,
    belowMinNotional: posUsd < MIN_NOTIONAL_USD,
    confidence: waitingConfidence(rawSlPct, settings.maxSl, yestVolume),
    brkt3: waitingBrkt3,
    levels: roundedLevels,
    filtered: false,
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
  openLongCount = 0,
  openShortCount = 0,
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
    maxPerSide: settings.maxPerSide,
    openLongCount,
    openShortCount,
    minConfidence: settings.minConfidence,
    confidenceSizing: settings.confidenceSizing,
    coins,
  };
}
