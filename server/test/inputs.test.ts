import assert from 'node:assert/strict';
import { test } from 'node:test';
import { signalInputs, type ClosedTrade } from '../src/results/inputs.ts';
import type { Scan } from '../src/scan/scan.ts';
import type { Candle } from '../src/strategy/candles.ts';
import type { Analysis, Side } from '../src/strategy/setup.ts';
import { chartInputsAt, type ChartInputs } from '../src/strategy/signal-inputs.ts';

const HOUR = 3_600_000;
const NOW = Date.UTC(2026, 11, 16, 6, 30);
const TERMS = { stopLoss: 0.04, takeProfit: 0.08, risk: 0.4 };

const candle = (openTime: number, size: number, close: number): Candle => ({
  ...{
    openTime,
    closeTime: openTime + size - 1,
    open: close,
    high: close,
    low: close,
    close,
    quoteVolume: 0,
  },
});

/** A close of 100 at 06:29 UTC, after a bigger candle with its line at 102 and a MACD of -0.5. */
function analysis(biggerOpen: number): Analysis {
  const empty = { line: [], trend: [] };
  return {
    candles: [candle(NOW - 60_000, 60_000, 100)],
    live: null,
    trend: empty,
    macd: { macd: [0.3], signal: [0.1], histogram: [0.2] },
    biggerCandles: [candle(biggerOpen, 15 * 60_000, 101)],
    biggerTrend: { line: [102], trend: [-1] },
    biggerMacd: { macd: [-0.5], signal: [0], histogram: [-0.5] },
  } as unknown as Analysis;
}

test('the chart inputs come from the candle that set the order, and only closed bigger candles', () => {
  const closed = analysis(NOW - 30 * 60_000);
  assert.deepEqual(chartInputsAt(closed, 0, 'SHORT'), {
    ...{ hourUtc: 6, distanceFromHtfLinePct: 2 },
    ...{ macd1mStrength: 0.002, macdHtfStrength: 0.005 },
  });
  assert.equal(chartInputsAt(closed, 0, 'LONG').distanceFromHtfLinePct, -2, 'on the wrong side of the line');
  const open = chartInputsAt(analysis(NOW - 5 * 60_000), 0, 'SHORT');
  assert.deepEqual([open.distanceFromHtfLinePct, open.macdHtfStrength], [null, null]);
});

const CHART: ChartInputs = {
  ...{ hourUtc: 6, distanceFromHtfLinePct: 1, macd1mStrength: 0.001, macdHtfStrength: 0.002 },
};
const closedTrade = (hoursAgo: number, won: boolean, change: Partial<ClosedTrade> = {}): ClosedTrade => ({
  ...{ symbol: 'A', side: 'LONG' as Side, bigger: '15m' as const, terms: TERMS },
  ...{ pick: { kind: 'volatile' as const, rank: 1 }, closedAt: NOW - hoursAgo * HOUR, won },
  ...change,
});
const SCAN = {
  market: { btc7: 0.01, btc30: 0.2, alt14: -0.05 },
  coins: [
    { symbol: 'A', volume: 3e7, volumeRatio: 2, change: 0, swing: 0.1, range7: 0.12, volumeRatio20: 1.5 },
  ],
} as unknown as Scan;
const TRADE = { side: 'LONG' as Side, bigger: '15m' as const, chart: CHART };

test('the inputs count only closed V5 trades of the same time frame', () => {
  // Wins every third hour, 60 trades over 60 hours, half of them shorts.
  const trades = Array.from({ length: 60 }, (_, i) =>
    closedTrade(i + 1, i % 3 === 0, { side: i % 2 === 0 ? 'LONG' : 'SHORT' }),
  );
  const other = [
    closedTrade(0.5, true, { pick: { kind: 'watched', rank: 0 } }),
    closedTrade(0.5, true, { bigger: '1h' }),
    closedTrade(-1, true, { symbol: 'B' }),
    closedTrade(0.5, false, { closedAt: null, won: null }),
  ];
  const inputs = signalInputs(TRADE, 'A', NOW, SCAN, [...other, ...trades])!;
  const win = 1.97;
  const loss = -1.05;
  assert.deepEqual(inputs, {
    ...CHART,
    ...{ coinRange7d: 0.12, coinVolRatio: 1.5, btc7: 0.01, btc30: 0.2, alt14: -0.05 },
    // 6 trades since 00:00 UTC, of which 2 won.
    ...{ tradesTodayBefore: 6, tradesTodayR: Math.round((2 * win + 4 * loss) * 100) / 100 },
    ...{ last20R: Math.round((7 * win + 13 * loss) * 100) / 100, last20WinRate: 0.35, last50WinRate: 0.34 },
    // The longs are the trades 1, 3, 5... hours ago, and won 4 hours ago, 10 hours ago...
    ...{ sideLast20WinRate: 0.35, coinTrades90d: 60, coinWinRate90d: 0.3333 },
    ...{ last5Wins: 2, last5R: Math.round((2 * win + 3 * loss) * 100) / 100 },
  });
});

test('the inputs are blank without enough trades, a scan, or chart inputs', () => {
  const inputs = signalInputs(TRADE, 'C', NOW, null, [closedTrade(1, true)])!;
  assert.deepEqual(
    [inputs.coinRange7d, inputs.btc30, inputs.last20R, inputs.last5Wins, inputs.coinWinRate90d],
    [null, null, null, null, null],
  );
  assert.equal(inputs.coinTrades90d, 0);
  assert.equal(signalInputs({ ...TRADE, chart: null }, 'A', NOW, SCAN, []), null);
});
