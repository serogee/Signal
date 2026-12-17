import { CandleCache } from '../binance/candle-cache.ts';
import type { CandleStream } from '../binance/candle-stream.ts';
import { CURRENT, type Bigger } from '../settings.ts';
import { splitLive } from '../strategy/candles.ts';
import { analyze, type Analysis } from '../strategy/setup.ts';

// Trend Magic depends on its own past, so it needs a long history to match the scanner.
const CURRENT_CANDLES = 3000;
const BIGGER_CANDLES = 500;

/** The candles and indicators of one coin, kept between checks. */
export class CoinFeed {
  readonly bigger: Bigger;
  private readonly currentCache: CandleCache;
  private readonly biggerCache: CandleCache;

  constructor(symbol: string, bigger: Bigger, stream: CandleStream | null = null) {
    this.bigger = bigger;
    this.currentCache = new CandleCache(symbol, CURRENT, CURRENT_CANDLES, stream);
    this.biggerCache = new CandleCache(symbol, bigger, BIGGER_CANDLES, stream);
  }

  close(): void {
    this.currentCache.close();
    this.biggerCache.close();
  }

  async read(now: number): Promise<Analysis> {
    const [current, bigger] = await Promise.all([this.currentCache.read(now), this.biggerCache.read(now)]);
    const { closed, live } = splitLive(current, now);
    return analyze(closed, live, splitLive(bigger, now).closed);
  }
}
