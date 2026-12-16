import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import { CandleCache, fetchRange } from '../src/binance/candle-cache.ts';
import { fetchCandles, fetchTime, pool, resetLimits, waitForRoom } from '../src/binance/client.ts';
import { FakeBinance } from './support/fake-binance.ts';

const NOW = Date.UTC(2026, 11, 16, 6, 30, 3);
const REQUEST = { symbol: 'AUSDT', interval: '1m', limit: 10 };

beforeEach(resetLimits);

test('the cache loads once, adds new candles, and stays equal to a full load', async (t) => {
  const binance = new FakeBinance(NOW, ['AUSDT']);
  t.mock.method(globalThis, 'fetch', binance.fetch);
  const cache = new CandleCache('AUSDT', '1m', 3000);
  assert.equal((await cache.read(NOW)).length, 3000);
  assert.equal(binance.requests.length, 2);
  for (const minutes of [1, 1, 5, 98, 200]) {
    binance.now += minutes * 60_000;
    binance.requests = [];
    const candles = await cache.read(binance.now);
    // More than 98 missing candles need a full load.
    assert.equal(binance.requests.length, minutes < 98 ? 1 : 3);
    assert.deepEqual(candles, await new CandleCache('AUSDT', '1m', 3000).read(binance.now));
  }
});

test('reads a long range without gaps or repeats', async (t) => {
  const binance = new FakeBinance(NOW, ['AUSDT']);
  t.mock.method(globalThis, 'fetch', binance.fetch);
  const from = Math.floor(NOW / 60_000) * 60_000 - 4000 * 60_000;
  const candles = await fetchRange('AUSDT', '1m', from, from + 3100 * 60_000);
  assert.equal(candles.length, 3100);
  assert.ok(candles.every((c, i) => c.openTime === from + i * 60_000));
});

test('a refusal for too many requests stops all requests for the time Binance asks', async (t) => {
  t.mock.timers.enable({ apis: ['Date'], now: NOW });
  const answers = t.mock.method(
    globalThis,
    'fetch',
    async () => new Response('', { status: 418, headers: { 'retry-after': '785' } }),
  );
  await assert.rejects(fetchTime(), /banned for a while/);
  await assert.rejects(fetchTime(), /Waiting until/);
  assert.equal(answers.mock.callCount(), 1);
  t.mock.timers.tick(786_000);
  await assert.rejects(fetchTime(), /banned for a while/);
  assert.equal(answers.mock.callCount(), 2);
});

test('a country block says so and is not tried again', async (t) => {
  const answers = t.mock.method(globalThis, 'fetch', async () => new Response('', { status: 451 }));
  await assert.rejects(fetchCandles(REQUEST), /does not serve this country/);
  assert.equal(answers.mock.callCount(), 1);
});

test('a problem at Binance is tried again', async (t) => {
  let calls = 0;
  t.mock.method(globalThis, 'fetch', async () =>
    ++calls < 3 ? new Response('', { status: 503 }) : Response.json({ serverTime: 5 }),
  );
  assert.equal(await fetchTime(), 5);
});

test('a scan waits for the next minute when the address is busy', async (t) => {
  t.mock.timers.enable({ apis: ['Date'], now: NOW });
  const headers = { 'x-mbx-used-weight-1m': '1500' };
  t.mock.method(globalThis, 'fetch', async () => Response.json({ serverTime: 5 }, { headers }));
  await fetchTime();
  let free = false;
  const waiting = waitForRoom().then(() => (free = true));
  await new Promise((done) => setTimeout(done, 50));
  assert.equal(free, false);
  t.mock.timers.tick(60_000);
  await waiting;
});

test('a pool keeps the order and the size', async () => {
  let busy = 0;
  let most = 0;
  const results = await pool([5, 1, 4, 2, 3], 2, async (n) => {
    most = Math.max(most, ++busy);
    await new Promise((done) => setTimeout(done, n));
    busy--;
    return n * 10;
  });
  assert.deepEqual([results, most], [[50, 10, 40, 20, 30], 2]);
});
