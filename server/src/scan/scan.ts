import { fetchCandles, fetchSymbols, pool, waitForRoom } from '../binance/client.ts';
import type { Candle } from '../strategy/candles.ts';
import { priceRules, type PriceRules } from '../price.ts';
import { ALTCOINS, MARKET_DAYS, readMarket, type Market } from './market.ts';
import { COIN_DAYS, isTradable, scanCoin, startOfDay, type ScannedCoin } from './pick-coins.ts';

export interface Scan {
  time: number;
  /** Start of the UTC day that this list is for. */
  day: number;
  market: Market;
  /** Every coin that can be added by hand. */
  symbols: string[];
  /** The coins above the volume limit, with yesterday's numbers. */
  coins: ScannedCoin[];
}

export async function fetchRules(): Promise<Map<string, PriceRules>> {
  const rules = new Map<string, PriceRules>();
  for (const s of (await fetchSymbols()).filter(isTradable)) {
    const tick = s.filters.find((f) => f.filterType === 'PRICE_FILTER')?.tickSize;
    if (tick) rules.set(s.symbol, priceRules(tick));
  }
  return rules;
}

/** Daily candles that were read today. They stay the same until the next day. */
export type DayCache = Map<string, Candle[]>;

/**
 * Reads yesterday's finished candle of every coin. One failed request stops the scan, so no coin is missed. The
 * next try goes on where it stopped when it gets the same [read].
 */
export async function scanMarket(
  symbols: string[],
  now: number,
  read: DayCache = new Map(),
  report: (done: number, total: number) => void = () => {},
): Promise<Scan> {
  const day = startOfDay(now);
  if (read.values().next().value?.at(-1)?.openTime !== day) read.clear();
  const daily = async (symbol: string, limit: number) => {
    const known = read.get(symbol);
    if (known && known.length >= limit) return known.slice(-limit);
    await waitForRoom();
    const candles = await fetchCandles({ symbol, interval: '1d', limit });
    if (candles.at(-1)?.openTime === day) read.set(symbol, candles);
    return candles;
  };
  // One more, because the last one is not finished.
  const closed = async (symbol: string) =>
    (await daily(symbol, MARKET_DAYS + 1)).filter((c) => c.closeTime < now);
  const [btc, ...alts] = await pool(['BTCUSDT', ...ALTCOINS], 8, closed);
  let done = 0;
  const coins = await pool(symbols, 8, async (symbol) => {
    const candles = await daily(symbol, COIN_DAYS + 1);
    report(++done, symbols.length);
    return scanCoin(symbol, candles, now);
  });
  return { time: now, day, market: readMarket(btc, alts), symbols, coins: coins.filter((c) => c !== null) };
}
