import type { Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';
import type { Settings } from '../settings.ts';

export const ALTCOINS = ['ETH', 'SOL', 'XRP', 'DOGE', 'BNB', 'ADA', 'LINK', 'AVAX'].map((c) => `${c}USDT`);

export interface Market {
  /** Average 14-day change of the altcoins above. */
  alt14: number;
  /** 7-day change of BTC. */
  btc7: number;
  /** 30-day change of BTC. */
  btc30: number;
}

/** Finished daily candles that the longest change needs. */
export const MARKET_DAYS = 31;

/** Change from [days] before the last finished daily candle to that candle. */
export function change(daily: Candle[], days: number): number {
  const last = daily.at(-1);
  const before = daily.at(-1 - days);
  if (!last || !before) throw new Error(`Not enough daily candles for a ${days}-day change.`);
  return last.close / before.close - 1;
}

export function readMarket(btcDaily: Candle[], altDaily: Candle[][]): Market {
  const changes = altDaily.map((daily) => change(daily, 14));
  return {
    alt14: changes.reduce((a, b) => a + b, 0) / changes.length,
    btc7: change(btcDaily, 7),
    btc30: change(btcDaily, 30),
  };
}

const percent = (share: number): string => `${Math.round(Math.abs(share) * 100)}%`;

export type MarketFilters = Pick<Settings, 'altFilter' | 'btcFilter' | 'btcRiseFilter'>;

export interface Block {
  /** The number that stops the sides. */
  by: keyof Market;
  sides: Side[];
  reason: string;
}

/** The filters that stop something now. A side can be stopped more than once, and the first reason counts. */
export function blocks({ alt14, btc7, btc30 }: Market, settings: MarketFilters): Block[] {
  const found: Block[] = [];
  if (settings.btcFilter && btc7 < -0.05)
    found.push({ by: 'btc7', sides: ['LONG', 'SHORT'], reason: `BTC fell ${percent(btc7)} in 7 days` });
  if (settings.altFilter && alt14 >= 0.1)
    found.push({ by: 'alt14', sides: ['SHORT'], reason: `Altcoins rose ${percent(alt14)} in 14 days` });
  if (settings.altFilter && alt14 <= -0.1)
    found.push({ by: 'alt14', sides: ['LONG'], reason: `Altcoins fell ${percent(alt14)} in 14 days` });
  if (settings.btcRiseFilter && btc30 > 0.15)
    found.push({ by: 'btc30', sides: ['LONG'], reason: `BTC rose ${percent(btc30)} in 30 days` });
  return found;
}

/** Why the market filters stop [side], or null when they allow it. */
export const blockReason = (market: Market, settings: MarketFilters, side: Side): string | null =>
  blocks(market, settings).find(({ sides }) => sides.includes(side))?.reason ?? null;
