import { fetchCandles, fetchSymbols, pool, waitForRoom } from '../binance/client.ts';
import { priceRules, type PriceRules } from '../price.ts';
import { ALTCOINS, readMarket, type Market } from './market.ts';
import { isTradable, scanCoin, startOfDay, type ScannedCoin } from './pick-coins.ts';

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

/** Reads yesterday's finished candle of every coin. One failed request fails the whole scan, so no coin is missed. */
export async function scanMarket(symbols: string[], now: number): Promise<Scan> {
  const daily = async (symbol: string, limit: number) => {
    await waitForRoom();
    return fetchCandles({ symbol, interval: '1d', limit });
  };
  const closed = async (symbol: string) => (await daily(symbol, 20)).filter((c) => c.closeTime < now);
  const [btc, ...alts] = await pool(['BTCUSDT', ...ALTCOINS], 8, closed);
  const coins = await pool(symbols, 8, async (symbol) => scanCoin(symbol, await daily(symbol, 10), now));
  return {
    time: now,
    day: startOfDay(now),
    market: readMarket(btc, alts),
    symbols,
    coins: coins.filter((c) => c !== null),
  };
}
