export interface Candle {
  openTime: number;
  closeTime: number;
  open: number;
  high: number;
  low: number;
  close: number;
  quoteVolume: number;
  /** Taker buy quote asset volume (Binance kline index 10 / WS k.Q). */
  takerBuyQuoteVolume?: number;
}

/** Binance sends each candle as an array, with the numbers as text. */
export type RawCandle = [number, string, string, string, string, string, number, string, ...unknown[]];

export const parseCandle = (raw: RawCandle): Candle => {
  const takerRaw = raw[10];
  const takerBuyQuoteVolume =
    typeof takerRaw === 'string' || typeof takerRaw === 'number' ? Number(takerRaw) : undefined;
  return {
    openTime: raw[0],
    open: +raw[1],
    high: +raw[2],
    low: +raw[3],
    close: +raw[4],
    closeTime: raw[6],
    quoteVolume: +raw[7],
    ...(takerBuyQuoteVolume !== undefined && Number.isFinite(takerBuyQuoteVolume)
      ? { takerBuyQuoteVolume }
      : {}),
  };
};

/** Splits off the candle that is still forming. Every rule except the live touch uses closed candles only. */
export function splitLive(candles: Candle[], now: number): { closed: Candle[]; live: Candle | null } {
  const last = candles.at(-1);
  return {
    closed: candles.filter((c) => c.closeTime < now),
    live: last && last.closeTime >= now ? last : null,
  };
}
