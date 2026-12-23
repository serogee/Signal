import type { RawCandle } from '../../src/strategy/candles.ts';

const MINUTE = 60_000;
const LENGTH: Record<string, number> = { '1m': 1, '15m': 15, '30m': 30, '1h': 60, '1d': 1440 };

/** Random numbers that are the same in every run. */
export function random(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state + 0x6d2b79f5) | 0;
    let t = Math.imul(state ^ (state >>> 15), 1 | state);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

interface Bar {
  open: number;
  high: number;
  low: number;
  close: number;
  volume: number;
}

/** A made-up market that answers the same requests as Binance. */
export class FakeBinance {
  now: number;
  readonly symbols: string[];
  requests: string[] = [];
  private readonly start: number;
  /** Finished candles never change, so each is made once. */
  private readonly finished = new Map<string, RawCandle>();
  private readonly minutes = new Map<string, Bar[]>();
  private readonly days = new Map<string, RawCandle[]>();

  constructor(now: number, symbols: string[], seed = 1) {
    this.now = now;
    this.symbols = symbols;
    this.start = Math.floor(now / 3_600_000) * 3_600_000 - 22 * 86_400_000;
    for (const [i, symbol] of symbols.entries()) {
      const next = random(seed * 1000 + i);
      this.days.set(symbol, this.makeDays(next));
      this.seeds.set(symbol, next);
    }
  }

  private readonly seeds = new Map<string, () => number>();

  private makeDays(next: () => number): RawCandle[] {
    const today = Math.floor(this.now / 86_400_000) * 86_400_000;
    let price = 0.5 + next() * 50;
    const still = { open: price, high: price, low: price, close: price, volume: 5e6 };
    const before = Array.from({ length: 15 }, (_, i) => this.raw(today - (39 - i) * 86_400_000, 1440, still));
    const days = Array.from({ length: 25 }, (_, i) => {
      const open = price;
      price *= 1 + (next() - 0.5) * 0.2;
      const high = Math.max(open, price) * (1 + next() * 0.1);
      const low = Math.min(open, price) * (1 - next() * 0.1);
      const time = today - (24 - i) * 86_400_000;
      const volume = 5e6 + next() * 4e7 * (next() > 0.8 ? 6 : 1);
      return this.raw(time, 1440, { open, high, low, close: price, volume });
    });
    return [...before, ...days];
  }

  private raw(time: number, length: number, b: Bar): RawCandle {
    const end = time + length * MINUTE - 1;
    return [time, `${b.open}`, `${b.high}`, `${b.low}`, `${b.close}`, '1', end, `${b.volume}`];
  }

  private minutesOf(symbol: string): Bar[] {
    let bars = this.minutes.get(symbol);
    if (bars) return bars;
    const next = this.seeds.get(symbol)!;
    bars = [];
    let price = 0.02 + next() * 3;
    let drift = 0;
    for (let i = 0; i < 23 * 1440; i++) {
      // The drift changes now and then, so that there are trends and turns to find.
      if (i % 240 === 0) drift = (next() - 0.5) * 0.0006;
      const open = price;
      price *= 1 + drift + (next() - 0.5) * 0.004;
      bars.push({
        open,
        close: price,
        high: Math.max(open, price) * (1 + next() * 0.001),
        low: Math.min(open, price) * (1 - next() * 0.001),
        volume: next() * 1e5,
      });
    }
    this.minutes.set(symbol, bars);
    return bars;
  }

  private klines(query: URLSearchParams): RawCandle[] {
    const symbol = query.get('symbol')!;
    const interval = query.get('interval')!;
    const limit = Number(query.get('limit'));
    const from = query.has('startTime') ? Number(query.get('startTime')) : null;
    const to = Math.min(Number(query.get('endTime') ?? this.now), this.now);
    if (interval === '1d')
      return this.days
        .get(symbol)!
        .filter((c) => c[0] <= to)
        .slice(-limit);

    const length = LENGTH[interval];
    const size = length * MINUTE;
    const bars = this.minutesOf(symbol);
    const lastIndex = Math.floor((to - this.start) / size);
    const first = from === null ? lastIndex - limit + 1 : Math.ceil((from - this.start) / size);
    const last = Math.min(lastIndex, first + limit - 1);
    const out: RawCandle[] = [];
    const until = Math.floor((this.now - this.start) / MINUTE) + 1;
    for (let i = Math.max(0, first); i <= last; i++) {
      const key = `${symbol} ${interval} ${i}`;
      const known = this.finished.get(key);
      if (known) {
        out.push(known);
        continue;
      }
      // A candle that is still forming holds only the minutes so far.
      const part = bars.slice(i * length, Math.min((i + 1) * length, until));
      const candle = this.raw(this.start + i * size, length, {
        open: part[0].open,
        close: part[part.length - 1].close,
        high: Math.max(...part.map((b) => b.high)),
        low: Math.min(...part.map((b) => b.low)),
        volume: part.reduce((sum, b) => sum + b.volume, 0),
      });
      if ((i + 1) * length < until) this.finished.set(key, candle);
      out.push(candle);
    }
    return out;
  }

  klinesNow = (symbol: string, interval: string, limit: number): RawCandle[] =>
    this.klines(new URLSearchParams({ symbol, interval, limit: `${limit}` }));

  fetch = async (url: string | URL | Request): Promise<Response> => {
    const { pathname, searchParams } = new URL(String(url));
    this.requests.push(`${pathname}?${searchParams}`);
    switch (pathname) {
      case '/fapi/v1/klines':
        return Response.json(this.klines(searchParams));
      case '/fapi/v1/fundingRate':
        return Response.json([]);
      case '/fapi/v1/fundingInfo':
        return Response.json([{ symbol: 'COIN0USDT', fundingIntervalHours: 4 }]);
      case '/fapi/v1/premiumIndex': {
        const next8h = Math.ceil(this.now / (8 * 3_600_000)) * (8 * 3_600_000);
        const next4h = Math.ceil(this.now / (4 * 3_600_000)) * (4 * 3_600_000);
        return Response.json(
          this.symbols.map((symbol) => ({
            symbol,
            lastFundingRate: symbol === 'COIN0USDT' ? '-0.00140000' : '0.00010000',
            nextFundingTime: symbol === 'COIN0USDT' ? next4h : next8h,
          })),
        );
      }
      case '/fapi/v1/time':
        return Response.json({ serverTime: this.now });
      case '/fapi/v1/exchangeInfo':
        return Response.json({
          symbols: this.symbols.map((symbol) => ({
            symbol,
            contractType: 'PERPETUAL',
            quoteAsset: 'USDT',
            status: 'TRADING',
            filters: [{ filterType: 'PRICE_FILTER', tickSize: '0.0001000' }],
          })),
        });
      default:
        return new Response('', { status: 404 });
    }
  };
}
