import type { Candle } from '../strategy/candles.ts';

const DAY = 86_400_000;
const MIN_VOLUME = 20_000_000;
/** Finished daily candles that the 20-day volume needs: yesterday and the 20 days before. */
export const COIN_DAYS = 21;

export const startOfDay = (time: number): number => Math.floor(time / DAY) * DAY;

export interface ScannedCoin {
  symbol: string;
  /** Yesterday's volume in USDT. */
  volume: number;
  /** Yesterday's volume compared with the average of the 7 days before. */
  volumeRatio: number;
  change: number;
  swing: number;
  /**
   * Recorded on trades and not used by any rule. Missing in a list of an older server. The average high minus low
   * of the last 7 days, as a share of the close.
   */
  range7?: number;
  /** Yesterday's volume compared with the average of the 20 days before. Null for a younger coin. */
  volumeRatio20?: number | null;
  /** Yesterday's finished UTC daily high and low, used by the 1h 24h breakout strategy. */
  prevHigh?: number;
  prevLow?: number;
}

export type PickKind = 'volatile' | 'spike';

export interface PickedCoin {
  symbol: string;
  kind: PickKind;
  /** Place within its kind, from 1. Results use it to compare 2 + 2 with 2 + 1. */
  rank: number;
}

export interface SymbolFilter {
  filterType: string;
  tickSize?: string;
  stepSize?: string;
  minQty?: string;
  maxQty?: string;
  notional?: string;
  minNotional?: string;
}

export interface SymbolInfo {
  symbol: string;
  contractType: string;
  quoteAsset: string;
  status: string;
  underlyingType?: string;
  deliveryDate?: number;
  filters: SymbolFilter[];
}

/** True for USDT-M coin perpetuals regardless of current TRADING status (used to include recently delisted coins). */
export const isPerpetualCoin = (s: SymbolInfo): boolean =>
  s.contractType === 'PERPETUAL' &&
  s.quoteAsset === 'USDT' &&
  (!s.underlyingType || s.underlyingType === 'COIN') &&
  !/^(USDC|FDUSD|BTCDOM)/.test(s.symbol);

export const isTradable = (s: SymbolInfo): boolean => s.status === 'TRADING' && isPerpetualCoin(s);

/** Reads yesterday's numbers, or returns null when the coin is too new, has gaps, or trades under $20M. */
export function scanCoin(symbol: string, daily: Candle[], now: number): ScannedCoin | null {
  const today = startOfDay(now);
  const days = daily.filter((c) => c.openTime < today).slice(-8);
  if (days.length < 8 || days[7].openTime !== today - DAY) return null;
  if (days.some((c, i) => i > 0 && c.openTime - days[i - 1].openTime !== DAY)) return null;

  const yesterday = days[7];
  if (yesterday.quoteVolume < MIN_VOLUME || yesterday.close <= 0 || days[6].close <= 0) return null;
  const average = days.slice(0, 7).reduce((sum, c) => sum + c.quoteVolume, 0) / 7;
  if (average <= 0) return null;
  const month = daily.filter((c) => c.openTime < today).slice(-COIN_DAYS);
  const isFull = month.length === COIN_DAYS && month[0].openTime === today - COIN_DAYS * DAY;
  const average20 = month.slice(0, -1).reduce((sum, c) => sum + c.quoteVolume, 0) / (COIN_DAYS - 1);
  return {
    symbol,
    volume: yesterday.quoteVolume,
    volumeRatio: yesterday.quoteVolume / average,
    change: yesterday.close / days[6].close - 1,
    swing: (yesterday.high - yesterday.low) / yesterday.close,
    range7: days.slice(1).reduce((sum, c) => sum + (c.high - c.low) / c.close, 0) / 7,
    volumeRatio20: isFull && average20 > 0 ? yesterday.quoteVolume / average20 : null,
    prevHigh: yesterday.high,
    prevLow: yesterday.low,
  };
}

/** Coins that count as a volume spike, strongest first. */
export const spikesOf = (coins: ScannedCoin[]): ScannedCoin[] =>
  coins
    .filter((c) => c.volumeRatio >= 3 && Math.abs(c.change) < 0.08)
    .sort((a, b) => b.volumeRatio - a.volumeRatio);

/**
 * Today's list: up to [spikeCoins] volume spikes, and then the most volatile coins until there are [volCoins]
 * more than that. On a day with fewer spikes, volatile coins take their place.
 */
export function pickCoins(coins: ScannedCoin[], spikeCoins: number, volCoins = 2): PickedCoin[] {
  const spikes = spikesOf(coins).slice(0, spikeCoins);
  const volatile = coins
    .filter((c) => !spikes.includes(c))
    .sort((a, b) => b.swing - a.swing || a.symbol.localeCompare(b.symbol))
    .slice(0, volCoins + spikeCoins - spikes.length);
  const label = (kind: PickKind) => (c: ScannedCoin, i: number) => ({ symbol: c.symbol, kind, rank: i + 1 });
  return [...volatile.map(label('volatile')), ...spikes.map(label('spike'))];
}
