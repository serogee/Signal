import { fetchCandles } from './client.ts';
import type { Candle } from '../strategy/candles.ts';

const PAGE = 1500;
// Binance counts a request for fewer than 100 candles as the smallest size.
const UPDATE = 99;
const REFRESH_AFTER = 6 * 3_600_000;

/**
 * Keeps the candles of one coin and time frame in memory. The first call loads the full history, and later calls
 * only ask for what is new, so that a check stays small.
 */
export class CandleCache {
  private candles: Candle[] = [];
  private loadedAt = 0;
  private readonly symbol: string;
  private readonly interval: string;
  private readonly size: number;

  constructor(symbol: string, interval: string, size: number) {
    this.symbol = symbol;
    this.interval = interval;
    this.size = size;
  }

  async read(now: number): Promise<Candle[]> {
    const last = this.candles.at(-1);
    if (!last || now - this.loadedAt > REFRESH_AFTER) return this.load(now);

    const { symbol, interval } = this;
    // The last candle may have been live, so it is read again.
    const fresh = await fetchCandles({ symbol, interval, limit: UPDATE, startTime: last.openTime });
    if (fresh.length >= UPDATE || fresh[0]?.openTime !== last.openTime) return this.load(now);
    this.candles = [...this.candles.slice(0, -1), ...fresh].slice(-this.size);
    return this.candles;
  }

  private async load(now: number): Promise<Candle[]> {
    const { symbol, interval, size } = this;
    let candles: Candle[] = [];
    while (candles.length < size) {
      const limit = Math.min(PAGE, size - candles.length);
      const endTime = candles.length > 0 ? candles[0].openTime - 1 : undefined;
      const page = await fetchCandles({ symbol, interval, limit, endTime });
      candles = [...page, ...candles];
      if (page.length < limit) break;
    }
    this.candles = candles;
    this.loadedAt = now;
    return candles;
  }
}

/** Reads every candle from [from] up to, but not including, [to]. */
export async function fetchRange(
  symbol: string,
  interval: string,
  from: number,
  to: number,
): Promise<Candle[]> {
  const candles: Candle[] = [];
  let startTime = from;
  while (startTime < to) {
    const page = await fetchCandles({ symbol, interval, limit: PAGE, startTime, endTime: to - 1 });
    candles.push(...page);
    if (page.length < PAGE) break;
    startTime = page[page.length - 1].openTime + 1;
  }
  return candles;
}
