import type { Candle } from '../strategy/candles.ts';
import type { Side } from '../strategy/setup.ts';
import type { Settings } from '../settings.ts';

export const ALTCOINS = ['ETH', 'SOL', 'XRP', 'DOGE', 'BNB', 'ADA', 'LINK', 'AVAX'].map((c) => `${c}USDT`);

export interface Market {
  /** Average 14-day change of the altcoins above. */
  alt14: number;
  /** 7-day change of BTC. */
  btc7: number;
}

/** Change from [days] before the last finished daily candle to that candle. */
export function change(daily: Candle[], days: number): number {
  const last = daily.at(-1);
  const before = daily.at(-1 - days);
  if (!last || !before) throw new Error(`Not enough daily candles for a ${days}-day change.`);
  return last.close / before.close - 1;
}

export function readMarket(btcDaily: Candle[], altDaily: Candle[][]): Market {
  const changes = altDaily.map((daily) => change(daily, 14));
  return { alt14: changes.reduce((a, b) => a + b, 0) / changes.length, btc7: change(btcDaily, 7) };
}

const percent = (share: number): string => `${Math.round(Math.abs(share) * 100)}%`;

/** Why the market filters stop [side], or null when they allow it. */
export function blockReason(
  market: Market,
  settings: Pick<Settings, 'altFilter' | 'btcFilter'>,
  side: Side,
): string | null {
  const { alt14, btc7 } = market;
  if (settings.btcFilter && btc7 < -0.05) return `BTC fell ${percent(btc7)} in 7 days`;
  if (settings.altFilter && side === 'SHORT' && alt14 >= 0.1)
    return `Altcoins rose ${percent(alt14)} in 14 days`;
  if (settings.altFilter && side === 'LONG' && alt14 <= -0.1)
    return `Altcoins fell ${percent(alt14)} in 14 days`;
  return null;
}
