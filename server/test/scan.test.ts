import assert from 'node:assert/strict';
import { test } from 'node:test';
import { ALTCOINS, blockReason } from '../src/scan/market.ts';
import { pickCoins, scanCoin, startOfDay, type ScannedCoin } from '../src/scan/pick-coins.ts';
import { scanMarket } from '../src/scan/scan.ts';
import { DEFAULT_SETTINGS } from '../src/settings.ts';
import type { Candle } from '../src/strategy/candles.ts';
import { FakeBinance } from './support/fake-binance.ts';

const DAY = 86_400_000;
const NOW = Date.UTC(2026, 11, 16, 0, 0, 30);

const coin = (symbol: string, numbers: Partial<ScannedCoin>): ScannedCoin => ({
  ...{ symbol, volume: 3e7, volumeRatio: 1, change: 0.01, swing: 0.1 },
  ...numbers,
});

const picks = (coins: ScannedCoin[], spikeCoins: number) =>
  pickCoins(coins, spikeCoins).map((p) => `${p.kind} ${p.rank} ${p.symbol}`);

const SPIKES = [
  coin('S1', { volumeRatio: 5 }),
  coin('S2', { volumeRatio: 4 }),
  coin('S3', { volumeRatio: 3 }),
];
const CALM = [coin('V1', { swing: 0.5 }), coin('V2', { swing: 0.4 }), coin('V3', { swing: 0.3 })];
const REST = [coin('V4', { swing: 0.2 })];

test('2 + 2 takes the two strongest spikes and the two most volatile', () => {
  const expected = ['volatile 1 V1', 'volatile 2 V2', 'spike 1 S1', 'spike 2 S2'];
  assert.deepEqual(picks([...SPIKES, ...CALM], 2), expected);
});

test('2 + 1 takes the top spike and the two most volatile', () => {
  assert.deepEqual(picks([...SPIKES, ...CALM], 1), ['volatile 1 V1', 'volatile 2 V2', 'spike 1 S1']);
});

test('without spikes, volatile coins fill the list', () => {
  assert.equal(
    picks([...CALM, ...REST], 2).join(),
    'volatile 1 V1,volatile 2 V2,volatile 3 V3,volatile 4 V4',
  );
  assert.equal(picks([...CALM, ...REST], 1).join(), 'volatile 1 V1,volatile 2 V2,volatile 3 V3');
});

test('a coin that moved 8% or more is not a spike', () => {
  const [moved] = pickCoins([coin('A', { volumeRatio: 9, change: -0.08 })], 2);
  assert.equal(moved.kind, 'volatile');
});

const daily = (change: (candles: Candle[]) => Candle[] = (c) => c): Candle[] =>
  change(
    Array.from({ length: 10 }, (_, i) => {
      const openTime = startOfDay(NOW) - (9 - i) * DAY;
      return {
        openTime,
        closeTime: openTime + DAY - 1,
        open: 1,
        high: 1.2,
        low: 0.9,
        close: 1,
        quoteVolume: 3e7,
      };
    }),
  );

test('a coin needs 8 whole days in a row and $20M yesterday', () => {
  assert.ok(scanCoin('A', daily(), NOW));
  assert.equal(scanCoin('A', daily().slice(-8), NOW), null, 'only 7 finished days');
  assert.equal(
    scanCoin(
      'A',
      daily((c) => c.filter((_, i) => i !== 5)),
      NOW,
    ),
    null,
    'a missing day',
  );
  assert.equal(scanCoin('A', daily().slice(0, -2), NOW), null, 'yesterday is missing');
  const quiet = daily((c) => c.map((x) => ({ ...x, quoteVolume: 19_999_999 })));
  assert.equal(scanCoin('A', quiet, NOW), null);
});

test('market filters stop the sides that lost in the backtest', () => {
  const reason = (alt14: number, btc7: number, change = {}) =>
    (['LONG', 'SHORT'] as const).map((s) =>
      blockReason({ alt14, btc7 }, { ...DEFAULT_SETTINGS, ...change }, s),
    );
  assert.deepEqual(reason(0.05, -0.05), [null, null]);
  assert.deepEqual(reason(0.1, 0), [null, 'Altcoins rose 10% in 14 days']);
  assert.deepEqual(reason(-0.124, 0), ['Altcoins fell 12% in 14 days', null]);
  assert.deepEqual(reason(0, -0.06), ['BTC fell 6% in 7 days', 'BTC fell 6% in 7 days']);
  assert.deepEqual(reason(-0.2, -0.2, { altFilter: false, btcFilter: false }), [null, null]);
});

test('a scan that was stopped goes on where it was', async (t) => {
  const coins = Array.from({ length: 30 }, (_, i) => `COIN${i}USDT`);
  const binance = new FakeBinance(NOW, ['BTCUSDT', ...ALTCOINS, ...coins]);
  let left = 20;
  t.mock.method(globalThis, 'fetch', async (url: string) =>
    left-- > 0 ? binance.fetch(url) : new Response('', { status: 400 }),
  );
  const read = new Map();
  await assert.rejects(scanMarket(coins, NOW, read), /Binance answered 400/);
  assert.equal(binance.requests.length, 20);
  left = 1000;
  const scan = await scanMarket(coins, NOW, read);
  assert.equal(binance.requests.length, 39, 'each coin is asked once');
  assert.deepEqual(scan, await scanMarket(coins, NOW));
  assert.equal((await scanMarket(coins, NOW + DAY, read)).day, NOW - 30_000 + DAY);
});
