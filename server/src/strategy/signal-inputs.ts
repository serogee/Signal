import { biggerIndexAt, directionOf, type Analysis, type Side } from './setup.ts';

/**
 * The chart when an order was last placed or moved. Like the hours since the cross, it is only recorded, so that a
 * confidence score can be tested later on trades that no test has seen.
 */
export interface ChartInputs {
  /** Hour of the day in UTC. */
  hourUtc: number;
  /** From the bigger Trend Magic line to the close, in percent. Above 0 on the side of the trade. */
  distanceFromHtfLinePct: number | null;
  /** MACD minus its signal on the smaller time frame, without its sign, as a share of the price. */
  macd1mStrength: number | null;
  /** The bigger MACD without its sign, as a share of the price. */
  macdHtfStrength: number | null;
}

const round = (value: number, digits: number) => Number(value.toPrecision(digits));

/** The numbers as they stood when candle [index] closed. Only bigger candles that had closed by then count. */
export function chartInputsAt(a: Analysis, index: number, side: Side): ChartInputs {
  const { close, closeTime } = a.candles[index];
  const bigger = biggerIndexAt(a, closeTime);
  const line = bigger >= 0 ? a.biggerTrend.line[bigger] : NaN;
  const macd = bigger >= 0 ? a.biggerMacd.macd[bigger] : NaN;
  const distance = (100 * directionOf(side) * (close - line)) / close;
  const strength = Math.abs(a.macd.macd[index] - a.macd.signal[index]) / close;
  return {
    hourUtc: new Date(closeTime + 1).getUTCHours(),
    distanceFromHtfLinePct: Number.isFinite(distance) ? round(distance, 4) : null,
    macd1mStrength: Number.isFinite(strength) ? round(strength, 4) : null,
    macdHtfStrength: Number.isFinite(macd) ? round(Math.abs(macd) / close, 4) : null,
  };
}
