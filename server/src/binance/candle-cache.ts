import { fetchCandles } from './client.ts';
import type { CandleStream } from './candle-stream.ts';
import type { Candle } from '../strategy/candles.ts';

const PAGE = 1500;
// Binance counts a request for fewer than 100 candles as the smallest size.
const UPDATE = 99;
const SETTLED = 10_000;

/**
 * Keeps the candles of one coin and time frame in memory. The first call loads the full history. Later calls take
 * the new candles from the stream, and ask Binance only when the stream missed some.
 */
export class CandleCache {
  private candles: Candle[] = [];
  private readAt = 0;
  private readonly symbol: string;
  private readonly interval: string;
  private readonly size: number;
  private readonly stream: CandleStream | null;

  constructor(symbol: string, interval: string, size: number, stream: CandleStream | null = null) {
    this.symbol = symbol;
    this.interval = interval;
    this.size = size;
    this.stream = stream;
    stream?.add(symbol, interval);
  }

  close(): void {
    this.stream?.remove(this.symbol, this.interval);
  }

  async read(now: number): Promise<Candle[]> {
    const [previous, last] = this.candles.slice(-2);
    if (!last) return this.load(now);
    // The last candle may have been live. The one before it can still change right after its close.
    const first = previous.closeTime > this.readAt - SETTLED ? previous : last;

    const { symbol, interval } = this;
    const streamed = this.stream?.since(symbol, interval, first.openTime, now);
    if (streamed) return this.append(streamed, now);

    const fresh = await fetchCandles({ symbol, interval, limit: UPDATE, startTime: first.openTime });
    if (fresh.length >= UPDATE || fresh[0]?.openTime !== first.openTime) return this.load(now);
    return this.append(fresh, now);
  }

  /** Adds [fresh], which starts with newer versions of the last candles. */
  private append(fresh: Candle[], now: number): Candle[] {
    const known = this.candles.slice(-3).filter((c) => c.openTime >= fresh[0].openTime).length;
    this.candles = [...this.candles.slice(0, -known), ...fresh].slice(-this.size);
    this.readAt = now;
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
    this.readAt = now;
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
