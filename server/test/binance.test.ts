import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import { CandleCache, fetchRange } from '../src/binance/candle-cache.ts';
import { CandleStream } from '../src/binance/candle-stream.ts';
import {
  clearLiveFundingCache,
  fetchCandles,
  fetchGlobalLongShortRatio,
  fetchLiveFundingMap,
  fetchTime,
  fetchVisionDailyMetricsAll,
  pool,
  quietWindowRemainingMs,
  resetLimits,
  setBackgroundQuietWindow,
  waitForBackgroundRoom,
  waitForRoom,
} from '../src/binance/client.ts';
import type { RawCandle } from '../src/strategy/candles.ts';
import { FakeBinance } from './support/fake-binance.ts';

const NOW = Date.UTC(2026, 11, 16, 6, 30, 3);
const REQUEST = { symbol: 'AUSDT', interval: '1m', limit: 10 };

beforeEach(resetLimits);

class FakeSocket {
  readyState = 0;
  sent: unknown[] = [];
  onopen = () => {};
  onmessage = (_: { data: string }) => {};
  onclose = () => {};
  connect(): void {
    this.readyState = 1;
    this.onopen();
  }
  send(text: string): void {
    this.sent.push(JSON.parse(text));
  }
  push(symbol: string, i: string, raw: RawCandle, x: boolean): void {
    const [t, o, h, l, c, , T, q, , , Q] = raw;
    this.onmessage({
      data: JSON.stringify({
        data: { s: symbol, k: { i, t, T, o, h, l, c, q, ...(Q !== undefined ? { Q: String(Q) } : {}), x } },
      }),
    });
  }
  close(): void {}
}

test('the stream connects again after it is closed', (t) => {
  t.mock.timers.enable({ apis: ['setTimeout', 'setInterval', 'Date'], now: NOW });
  const sockets: FakeSocket[] = [];
  const stream = new CandleStream(() => sockets[sockets.push(new FakeSocket()) - 1] as unknown as WebSocket);
  stream.add('AUSDT', '1m');
  stream.add('BUSDT', '15m');
  sockets[0].connect();
  sockets[0].onclose();
  t.mock.timers.tick(1000);
  sockets[1].connect();
  const names = ['ausdt@kline_1m', 'busdt@kline_15m'];
  assert.deepEqual(sockets[1].sent, [{ method: 'SUBSCRIBE', params: names, id: 2 }]);
  // A connection that stays open but sends nothing is replaced too.
  t.mock.timers.tick(40_000);
  assert.equal(sockets.length, 3);
  stream.close();
  t.mock.timers.tick(90_000);
  assert.equal(sockets.length, 3);
});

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

test('the cache uses the stream, and asks Binance only when the stream missed a candle', async (t) => {
  const binance = new FakeBinance(NOW, ['AUSDT']);
  t.mock.method(globalThis, 'fetch', binance.fetch);
  const socket = new FakeSocket();
  const stream = new CandleStream(() => socket as unknown as WebSocket);
  t.after(() => stream.close());
  const cache = new CandleCache('AUSDT', '1m', 3000, stream);
  socket.connect();
  assert.deepEqual(socket.sent, [{ method: 'SUBSCRIBE', params: ['ausdt@kline_1m'], id: 1 }]);

  /** Sends what Binance would send in the minute before now, and the start of the next candle. */
  const push = async () => {
    const [closed, live] = (await binance.klinesNow('AUSDT', '1m', 2)).slice(-2);
    socket.push('AUSDT', '1m', closed, true);
    socket.push('AUSDT', '1m', live, false);
  };
  await cache.read(NOW);
  await push();
  const check = async (requests: number) => {
    binance.now += 60_000;
    binance.requests = [];
    const candles = await cache.read(binance.now);
    assert.equal(binance.requests.length, requests);
    assert.deepEqual(candles, await new CandleCache('AUSDT', '1m', 3000).read(binance.now));
  };
  for (let minute = 0; minute < 3; minute++) {
    binance.now += 60_000;
    await push();
    binance.now -= 60_000;
    await check(0);
  }
  await check(1);
  binance.now += 60_000;
  await push();
  await check(1);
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
  const headers = { 'x-mbx-used-weight-1m': '2000' };
  t.mock.method(globalThis, 'fetch', async () => Response.json({ serverTime: 5 }, { headers }));
  await fetchTime();
  let free = false;
  const waiting = waitForRoom().then(() => (free = true));
  await new Promise((done) => setTimeout(done, 50));
  assert.equal(free, false);
  t.mock.timers.tick(60_000);
  await waiting;
});

test('the minute of Binance counts, also when the clock here is ahead', async (t) => {
  // It is 12:00:00 here, and 11:59:58 at Binance.
  const noon = Date.UTC(2026, 11, 17, 12);
  t.mock.timers.enable({ apis: ['Date'], now: noon });
  const headers = { 'x-mbx-used-weight-1m': '2000', date: new Date(noon - 2000).toUTCString() };
  t.mock.method(globalThis, 'fetch', async () => Response.json({ serverTime: 5 }, { headers }));
  await fetchTime();
  let free = false;
  const waiting = waitForRoom().then(() => (free = true));
  t.mock.timers.tick(1900);
  await new Promise((done) => setTimeout(done, 1100));
  assert.equal(free, false);
  t.mock.timers.tick(1100);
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

test('fetchLiveFundingMap caches premiumIndex for ~60s and fundingInfo for 6h with 8h default', async (t) => {
  clearLiveFundingCache();
  let premiumCalls = 0;
  let infoCalls = 0;
  let rate = '-0.01760000';
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname } = new URL(String(url));
    if (pathname === '/fapi/v1/fundingInfo') {
      infoCalls++;
      return Response.json([{ symbol: 'ARCUSDT', fundingIntervalHours: 1 }]);
    }
    if (pathname === '/fapi/v1/premiumIndex') {
      premiumCalls++;
      return Response.json([
        { symbol: 'ARCUSDT', lastFundingRate: rate, nextFundingTime: NOW + 24 * 60_000 },
        { symbol: 'BTCUSDT', lastFundingRate: '0.00010000', nextFundingTime: NOW + 180 * 60_000 },
      ]);
    }
    return new Response('', { status: 404 });
  });

  const first = await fetchLiveFundingMap(NOW);
  assert.deepEqual(first.get('ARCUSDT'), { rate: -0.0176, intervalHours: 1, nextTime: NOW + 24 * 60_000 });
  assert.deepEqual(first.get('BTCUSDT'), { rate: 0.0001, intervalHours: 8, nextTime: NOW + 180 * 60_000 });
  assert.deepEqual([premiumCalls, infoCalls], [1, 1]);

  // Within 55s: uses both caches (zero extra calls).
  rate = '-0.02000000';
  const cached = await fetchLiveFundingMap(NOW + 30_000);
  assert.equal(cached.get('ARCUSDT')?.rate, -0.0176);
  assert.deepEqual([premiumCalls, infoCalls], [1, 1]);

  // Past 60s: refreshes premiumIndex but keeps 6h fundingInfo cache.
  const refreshed = await fetchLiveFundingMap(NOW + 60_000);
  assert.equal(refreshed.get('ARCUSDT')?.rate, -0.02);
  assert.deepEqual([premiumCalls, infoCalls], [2, 1]);

  // Past 6h: refreshes fundingInfo too.
  await fetchLiveFundingMap(NOW + 6 * 3_600_000 + 60_000);
  assert.deepEqual([premiumCalls, infoCalls], [3, 2]);
  clearLiveFundingCache();
});

test('REST parseCandle (raw[10]) and CandleStream (k.Q) parse takerBuyQuoteVolume identically', async (t) => {
  const openTime = Date.UTC(2026, 11, 16, 6, 0, 0);
  const closeTime = openTime + 3_600_000 - 1;
  const rawWithTaker: RawCandle = [
    openTime,
    '1.0',
    '1.1',
    '0.99',
    '1.08',
    '1000',
    closeTime,
    '2000000',
    420,
    '550',
    '1140000',
  ];
  const rawWithoutTaker: RawCandle = [openTime, '1.0', '1.1', '0.99', '1.08', '1000', closeTime, '2000000'];

  t.mock.method(globalThis, 'fetch', async () => Response.json([rawWithTaker, rawWithoutTaker]));
  const rest = await fetchCandles({ symbol: 'AUSDT', interval: '1h', limit: 2 });
  assert.equal(rest[0].takerBuyQuoteVolume, 1_140_000);
  assert.equal(rest[1].takerBuyQuoteVolume, undefined);

  const socket = new FakeSocket();
  const stream = new CandleStream(() => socket as unknown as WebSocket);
  t.after(() => stream.close());
  stream.add('AUSDT', '1h');
  socket.connect();
  socket.push('AUSDT', '1h', rawWithTaker, true);
  const streamed = stream.since('AUSDT', '1h', openTime, closeTime + 1000);
  assert.ok(streamed);
  assert.equal(streamed[0].takerBuyQuoteVolume, 1_140_000);
});

test('CandleStream.onCandleClose fires strictly on k.x === true, unsubscribes, and isolates throwing listeners', (t) => {
  const openTime = Date.UTC(2026, 11, 16, 7, 0, 0);
  const closeTime = openTime + 3_600_000 - 1;
  const bar: RawCandle = [openTime, '1', '1.1', '0.9', '1.05', '100', closeTime, '500'];
  const socket = new FakeSocket();
  const stream = new CandleStream(() => socket as unknown as WebSocket);
  t.after(() => stream.close());
  stream.add('BTCUSDT', '1h');
  socket.connect();

  const seen: string[] = [];
  const offThrow = stream.onCandleClose(() => {
    throw new Error('listener boom');
  });
  const offGood = stream.onCandleClose((symbol, interval, time) => {
    seen.push(`${symbol}:${interval}:${time}`);
  });

  // Forming update (k.x === false) must not notify close listeners.
  socket.push('BTCUSDT', '1h', bar, false);
  assert.deepEqual(seen, []);

  // Finalized update (k.x === true) notifies good listener despite throwing listener.
  socket.push('BTCUSDT', '1h', bar, true);
  assert.deepEqual(seen, [`BTCUSDT:1h:${openTime}`]);
  assert.ok(stream.since('BTCUSDT', '1h', openTime, closeTime + 500));

  offThrow();
  offGood();
  socket.push('BTCUSDT', '1h', bar, true);
  assert.equal(seen.length, 1, 'unsubscribed listeners stop receiving events');
});

test('CandleStream reference-counts shared subscriptions, prevents reconnect timer leaks, and honors silentMs', (t) => {
  t.mock.timers.enable({ apis: ['setTimeout', 'setInterval', 'Date'], now: NOW });
  const sockets: FakeSocket[] = [];
  const stream = new CandleStream(() => sockets[sockets.push(new FakeSocket()) - 1] as unknown as WebSocket, {
    silentMs: 90_000,
  });
  t.after(() => stream.close());

  // Refcount: two adds -> single SUBSCRIBE; first remove -> no UNSUBSCRIBE; second remove -> UNSUBSCRIBE.
  stream.add('ARCUSDT', '1h');
  stream.add('ARCUSDT', '1h');
  sockets[0].connect();
  assert.deepEqual(sockets[0].sent, [{ method: 'SUBSCRIBE', params: ['arcusdt@kline_1h'], id: 1 }]);
  stream.remove('ARCUSDT', '1h');
  assert.equal(sockets[0].sent.length, 1, 'refcount 2 -> 1 keeps stream subscribed');
  stream.remove('ARCUSDT', '1h');
  assert.deepEqual(sockets[0].sent[1], { method: 'UNSUBSCRIBE', params: ['arcusdt@kline_1h'], id: 2 });

  // Reconnect timer leak guard: disconnect + add() during backoff cancels old reconnect timer (only 1 new socket!).
  stream.add('AUSDT', '1h');
  sockets[0].onclose(); // schedules 1s reconnect timer
  stream.add('BUSDT', '1h'); // triggers immediate connect() -> sockets[1]
  assert.equal(sockets.length, 2);
  t.mock.timers.tick(5_000);
  assert.equal(sockets.length, 2, 'cancelled backoff timer does not spawn a duplicate socket');

  // Configurable silentMs (90s): 40s silence does NOT reconnect, 100s silence DOES reconnect.
  sockets[1].connect();
  t.mock.timers.tick(40_000);
  assert.equal(sockets.length, 2, 'quiet 1h stream stays open past 30s when silentMs=90s');
  t.mock.timers.tick(60_000);
  assert.equal(sockets.length, 3, 'reconnects once silence exceeds configured silentMs');
});

test('fetchVisionDailyMetricsAll avoids poisoning cache on transient errors or recent 404s, and missing weight header preserves used.weight', async (t) => {
  t.mock.timers.enable({ apis: ['Date'], now: Date.UTC(2026, 11, 20, 12, 0, 0) });

  // 1. Transient 500 and recent yesterday 404 are NOT cached; >2d old 404 IS cached.
  let visionCalls = 0;
  let statusToReturn = 500;
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const u = String(url);
    if (u.includes('data.binance.vision')) {
      visionCalls++;
      return new Response('', { status: statusToReturn });
    }
    if (u.includes('/fapi/v1/time')) {
      return Response.json({ serverTime: 5 }, { headers: { 'x-mbx-used-weight-1m': '2000' } });
    }
    // /futures/data/* response omits x-mbx-used-weight-1m header.
    return Response.json([]);
  });

  await fetchVisionDailyMetricsAll('ARCUSDT', '2026-12-10');
  await fetchVisionDailyMetricsAll('ARCUSDT', '2026-12-10');
  assert.equal(visionCalls, 2, '500 response is never cached');

  statusToReturn = 404;
  await fetchVisionDailyMetricsAll('ARCUSDT', '2026-12-19');
  await fetchVisionDailyMetricsAll('ARCUSDT', '2026-12-19');
  assert.equal(visionCalls, 4, 'recent yesterday 404 is not cached');

  await fetchVisionDailyMetricsAll('ARCUSDT', '2026-12-10');
  await fetchVisionDailyMetricsAll('ARCUSDT', '2026-12-10');
  assert.equal(visionCalls, 5, '404 strictly older than 2 UTC days is cached');

  // 2. Missing x-mbx-used-weight-1m header on /futures/data/* does NOT wipe used.weight back to 0.
  await fetchTime(); // sets weight = 2000
  await fetchGlobalLongShortRatio('ARCUSDT'); // omits header -> must keep weight = 2000
  let free = false;
  const waiting = waitForRoom().then(() => (free = true));
  await new Promise((done) => setTimeout(done, 50));
  assert.equal(free, false, 'used.weight stayed above SCAN_LIMIT despite headerless response');
  t.mock.timers.tick(62_000);
  await waiting;
});

test('waitForBackgroundRoom reserves headroom above 1500, yields during :58:30-:00:15 only when hooked, and wakes on unregister', async (t) => {
  t.after(() => setBackgroundQuietWindow(null));

  // Verify exact quiet-window boundary calculation.
  assert.equal(quietWindowRemainingMs(Date.UTC(2026, 11, 20, 6, 58, 29)), 0);
  assert.equal(quietWindowRemainingMs(Date.UTC(2026, 11, 20, 6, 58, 30)), 105_000);
  assert.equal(quietWindowRemainingMs(Date.UTC(2026, 11, 20, 7, 0, 5)), 10_000);
  assert.equal(quietWindowRemainingMs(Date.UTC(2026, 11, 20, 7, 0, 15)), 0);

  // Without a registered hook, waitForBackgroundRoom never blocks even inside :58:30-:00:15.
  await waitForBackgroundRoom();

  // Lowered SCAN_LIMIT (1500): weight 1600 triggers waitForRoom().
  t.mock.timers.enable({ apis: ['Date'], now: Date.UTC(2026, 11, 20, 6, 30, 0) });
  t.mock.method(globalThis, 'fetch', async () =>
    Response.json({ serverTime: 5 }, { headers: { 'x-mbx-used-weight-1m': '1600' } }),
  );
  await fetchTime();
  let weightFree = false;
  const weightWait = waitForRoom().then(() => (weightFree = true));
  await new Promise((done) => setTimeout(done, 50));
  assert.equal(weightFree, false, 'weight 1600 waits under lowered 1500 SCAN_LIMIT');
  t.mock.timers.tick(62_000);
  await weightWait;
  resetLimits();

  // Hooked + active inside :58:30-:00:15 -> waitForBackgroundRoom yields while waitForRoom does NOT!
  let simNow = Date.UTC(2026, 11, 20, 6, 59, 50);
  setBackgroundQuietWindow({ now: () => simNow, isActive: () => true });
  await waitForRoom(); // must resolve immediately!
  let bgDone = false;
  const bgWait = waitForBackgroundRoom().then(() => (bgDone = true));
  await new Promise((done) => setTimeout(done, 50));
  assert.equal(bgDone, false, 'background job yields during :58:30-:00:15 quiet window');

  // Unregistering the hook wakes the waiting caller immediately (no lingering timer on shutdown!).
  setBackgroundQuietWindow(null);
  await bgWait;
  assert.equal(bgDone, true, 'unregistering hook wakes waiting background job immediately');

  // Active hook outside quiet window (or inactive hook inside quiet window) resolves immediately.
  setBackgroundQuietWindow({ now: () => Date.UTC(2026, 11, 20, 6, 59, 50), isActive: () => false });
  await waitForBackgroundRoom();
  simNow = Date.UTC(2026, 11, 20, 7, 0, 15);
  setBackgroundQuietWindow({ now: () => simNow, isActive: () => true });
  await waitForBackgroundRoom();
});
