import assert from 'node:assert/strict';
import { beforeEach, test, type TestContext } from 'node:test';
import { resetLimits } from '../src/binance/client.ts';
import { DEFAULT_BRKT_SETTINGS } from '../src/brkt/settings.ts';
import type { Alert } from '../src/run/alerts.ts';
import { formatOutage, nextCheck, Server, type LiveInputs, type Store } from '../src/run/server.ts';
import { ProgressWriter, type ScanProgress } from '../src/run/scan-progress.ts';
import type { Changes, Saved } from '../src/run/watcher.ts';
import { ALTCOINS } from '../src/scan/market.ts';
import { DEFAULT_SETTINGS } from '../src/settings.ts';
import { FakeBinance } from './support/fake-binance.ts';

const NOW = Date.UTC(2026, 11, 16, 6, 30, 10);
const COINS = Array.from({ length: 12 }, (_, i) => `COIN${i}USDT`);

beforeEach(resetLimits);

class FakeStore implements Store {
  saves: Changes[] = [];
  failSaves = 0;
  changed: (inputs: LiveInputs) => void = () => {};
  saved: Saved = { memory: null, scan: null, orders: [], trades: [] };
  load = async () => this.saved;
  watch(changed: (inputs: LiveInputs) => void): void {
    this.changed = changed;
  }
  async save(changes: Changes): Promise<void> {
    if (this.failSaves-- > 0) throw new Error('offline');
    this.saves.push(changes);
  }
  async deleteOld(): Promise<void> {}
  progress: ScanProgress[] = [];
  async saveProgress(progress: ScanProgress): Promise<void> {
    this.progress.push(progress);
  }
}

const INPUTS: LiveInputs = {
  settings: { ...DEFAULT_SETTINGS, altFilter: false, btcFilter: false, btcRiseFilter: false },
  watchlist: COINS,
  rescanAt: 0,
};

async function start(t: TestContext, store = new FakeStore(), send?: (alerts: Alert[]) => Promise<void>) {
  t.mock.timers.enable({ apis: ['Date'], now: NOW });
  const binance = new FakeBinance(NOW, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', (url: string) => {
    if (url.endsWith('/time')) t.mock.timers.tick(1);
    return binance.fetch(url);
  });
  const sent: Alert[] = [];
  const log: string[] = [];
  const server = new Server(store, send ?? (async (a) => void sent.push(...a)), (text) => log.push(text));
  await server.start();
  t.after(() => server.stop());
  /** Moves the clock and waits for one whole check. */
  const check = async (minutes = 0): Promise<void> => {
    binance.now += minutes * 60_000;
    t.mock.timers.tick(minutes * 60_000);
    server.checkNow();
    await server['running'];
  };
  store.changed(INPUTS);
  await server['running'];
  return { binance, store, sent, log, server, check };
}

test('checks 3 seconds into each minute, and 30 seconds into each day', () => {
  const at = (h: number, m: number, s: number) => Date.UTC(2026, 11, 16, h, m, s);
  assert.equal(nextCheck(at(6, 30, 10)), at(6, 31, 3));
  assert.equal(nextCheck(at(6, 30, 2)), at(6, 30, 3));
  assert.equal(nextCheck(at(6, 30, 3)), at(6, 31, 3));
  assert.equal(nextCheck(at(0, 0, 3)), at(0, 0, 30));
  assert.equal(nextCheck(at(0, 0, 30)), at(0, 1, 3));
});

test('saves first, then sends only the alerts that should make a notification', async (t) => {
  const { store, sent, check } = await start(t);
  for (let i = 0; i < 90; i++) await check(1);
  const alerts = store.saves.flatMap((s) => s.alerts);
  assert.ok(sent.length > 3);
  assert.deepEqual(
    sent,
    alerts.filter((a) => a.notify),
  );
  const numbers = alerts.map((a) => a.number);
  assert.deepEqual(
    numbers,
    numbers.map((_, i) => i + 1),
  );
});

test('the clock has whole milliseconds, because Binance refuses parts of one', async (t) => {
  const { store } = await start(t);
  assert.match(JSON.stringify(store.saves), /\d{13}/);
  assert.doesNotMatch(JSON.stringify(store.saves), /\d{13}\.\d/);
});

test('nothing is lost when Firebase does not answer', async (t) => {
  const store = new FakeStore();
  store.failSaves = 3;
  const { check, log } = await start(t, store);
  assert.equal(store.saves.length, 0);
  for (let i = 0; i < 4; i++) await check(1);
  assert.ok(store.saves[0].scan, 'the scan of the first check is saved later');
  assert.equal(store.saves[0].alerts[0].type, 'NEW_LIST');
  assert.equal(log.filter((text) => text.includes('Firebase did not answer')).length, 3);
});

test('an alert that could not be sent is sent later, unless it is too old', async (t) => {
  let offline = true;
  const sent: Alert[] = [];
  const { check, store } = await start(t, undefined, async (alerts) => {
    if (offline) throw new Error('offline');
    sent.push(...alerts);
  });
  for (let i = 0; i < 90; i++) await check(1);
  offline = false;
  await check(0);
  const waiting = store.saves.flatMap((s) => s.alerts).filter((a) => a.notify);
  assert.ok(sent.length > 0 && sent.length < waiting.length);
  assert.ok(sent.every((a) => a.keepUntil > NOW + 90 * 60_000));
  assert.ok(sent.some((a) => a.type === 'PLACE' && a.expiresAt < NOW + 90 * 60_000));
  assert.ok(!sent.some((a) => a.type === 'MOVE' && a.expiresAt < NOW + 90 * 60_000));
});

test('a restarted server sends what the last one saved but did not send', async (t) => {
  const first = new FakeStore();
  const { check } = await start(t, first);
  while (first.saves.at(-1)!.memory.unsent.length === 0) await check(1);
  const { memory, scan } = first.saves.at(-1)!;
  const saved = { memory, scan: first.saves[0].scan ?? scan, orders: [], trades: [] };
  t.mock.timers.reset();
  t.mock.restoreAll();

  const second = new FakeStore();
  second.saved = structuredClone(saved);
  const { sent } = await start(t, second);
  const fresh = memory.unsent.filter((a) => a.keepUntil > NOW);
  assert.deepEqual(sent.slice(0, fresh.length), fresh);
});

test('a change in the app is checked at once, and Scan again reads the list again', async (t) => {
  const { store, binance, server } = await start(t);
  const scans = () => binance.requests.filter((r) => r.includes('exchangeInfo')).length;
  assert.equal(scans(), 1);
  // Two changes during one check need only one more check.
  store.changed({ ...INPUTS, settings: { ...INPUTS.settings, bigger: '30m' } });
  store.changed({ ...INPUTS, settings: { ...INPUTS.settings, bigger: '1h' }, rescanAt: NOW + 1 });
  const count = store.saves.length;
  while (server['running']) await server['running'];
  assert.equal(store.saves.length, count + 2);
  assert.equal(store.saves.at(-1)!.live.bigger, '1h');
  assert.equal(scans(), 2);
  store.changed({ ...INPUTS, rescanAt: NOW + 1 });
  while (server['running']) await server['running'];
  assert.equal(scans(), 2, 'the same press counts once');
});

test('the app hears how far its scan is, and how it ended', async (t) => {
  const { store, server, binance } = await start(t);
  const answers = async (): Promise<ScanProgress[]> => {
    while (server['running']) await server['running'];
    await server['progress'].idle();
    return store.progress.splice(0);
  };
  assert.deepEqual(await answers(), [], 'the daily scan has nobody to tell');

  store.changed({ ...INPUTS, rescanAt: NOW + 1 });
  const good = await answers();
  assert.deepEqual(good[0], { request: NOW + 1, state: 'SCANNING', done: 0, total: 0 });
  assert.deepEqual(good.at(-1), { request: NOW + 1, state: 'DONE', done: 0, total: 0 });

  // The list counts only once it is saved.
  store.failSaves = 1;
  store.changed({ ...INPUTS, rescanAt: NOW + 2 });
  assert.deepEqual(new Set((await answers()).map((p) => p.state)), new Set(['SCANNING']));
  server.checkNow();
  assert.deepEqual(
    (await answers()).map((p) => [p.request, p.state]),
    [[NOW + 2, 'DONE']],
  );

  const { fetch } = binance;
  t.mock.method(globalThis, 'fetch', (url: string) =>
    url.includes('exchangeInfo') ? Promise.resolve(new Response('', { status: 400 })) : fetch(url),
  );
  store.changed({ ...INPUTS, rescanAt: NOW + 3 });
  assert.equal((await answers()).at(-1)?.state, 'FAILED');
});

test('progress is saved now and then, with the newest last', async () => {
  const saved: number[] = [];
  const problems: unknown[] = [];
  const writer = new ProgressWriter(
    async ({ done }) => {
      if (done === 0) throw new Error('offline');
      saved.push(done);
    },
    (error) => problems.push(error),
  );
  for (let done = 0; done <= 50; done++) writer.write({ request: 1, state: 'SCANNING', done, total: 50 });
  writer.write({ request: 1, state: 'DONE', done: 50, total: 50 });
  await writer.idle();
  assert.equal(problems.length, 1);
  assert.deepEqual(saved, [50]);
});

test('formatOutage formats seconds, minutes, and hours cleanly', () => {
  assert.equal(formatOutage(-500), '0s');
  assert.equal(formatOutage(0), '0s');
  assert.equal(formatOutage(45_000), '45s');
  assert.equal(formatOutage(59_600), '1m');
  assert.equal(formatOutage(60_000), '1m');
  assert.equal(formatOutage(99_000), '1m 39s');
  assert.equal(formatOutage(3_600_000), '1h');
  assert.equal(formatOutage(3_900_000), '1h 5m');
});

test('logs connection failed once per outage and connection restored once on recovery', async (t) => {
  const store = new FakeStore();
  const { binance, check, log } = await start(t, store);
  assert.equal(
    log.filter((line) => line.includes('Connection failed') || line.includes('Connection restored')).length,
    0,
  );

  // Single-coin blip must not mark the server offline.
  const { fetch } = binance;
  let blipCoin = true;
  t.mock.method(globalThis, 'fetch', (url: string) => {
    if (blipCoin && url.includes('symbol=COIN0USDT')) return Promise.reject(new Error('blip'));
    if (url.endsWith('/time')) t.mock.timers.tick(1);
    return fetch(url);
  });
  await check(1);
  blipCoin = false;
  assert.ok(log.some((line) => line.includes('Problem: COIN0USDT')));
  assert.equal(
    log.filter((line) => line.includes('Connection failed') || line.includes('Connection restored')).length,
    0,
  );

  // Consecutive Firestore save failures emit one disconnect log and one recovery log with elapsed time.
  store.failSaves = 2;
  await check(1);
  await check(1);
  assert.deepEqual(
    log.filter((line) => line.includes('Connection failed')),
    ['[Server] Connection failed, retrying...'],
  );
  assert.equal(log.filter((line) => line.includes('Connection restored')).length, 0);

  await check(1);
  await check(1);
  assert.deepEqual(
    log.filter((line) => line.includes('Connection restored')),
    ['[Server] Connection restored (offline for 2m)'],
  );

  // Total Binance outage across all coins also emits one disconnect and one recovery log.
  let binanceDown = true;
  t.mock.method(globalThis, 'fetch', (url: string) => {
    if (binanceDown && url.includes('/klines')) return Promise.reject(new Error('fetch failed'));
    if (url.endsWith('/time')) t.mock.timers.tick(1);
    return fetch(url);
  });
  await check(1);
  await check(1);
  assert.equal(log.filter((line) => line.includes('Connection failed, retrying...')).length, 2);
  assert.equal(log.filter((line) => line.includes('Connection restored')).length, 1);

  binanceDown = false;
  await check(1);
  assert.deepEqual(
    log.filter((line) => line.includes('Connection restored')),
    ['[Server] Connection restored (offline for 2m)', '[Server] Connection restored (offline for 2m)'],
  );
});

test('readClock defers periodic 15m sync when requested but still syncs on sleep jump or force', async (t) => {
  const { binance, server } = await start(t);
  const timeCalls = () => binance.requests.filter((r) => r.startsWith('/fapi/v1/time')).length;
  const initialCalls = timeCalls();
  assert.equal(initialCalls, 1);

  // Advance 15 minutes in 1-minute steps so no sleep jump triggers; deferPeriodic=true skips the sync.
  for (let i = 0; i < 15; i++) {
    binance.now += 60_000;
    t.mock.timers.tick(60_000);
    await server.readClock(false, true);
  }
  assert.equal(timeCalls(), initialCalls, 'periodic refresh deferred on :00');

  // Normal non-deferred call refreshes immediately.
  await server.readClock(false, false);
  assert.equal(timeCalls(), initialCalls + 1);

  // Sleep jump (> 2m) still forces a sync even when deferPeriodic=true.
  binance.now += 3 * 60_000;
  t.mock.timers.tick(3 * 60_000);
  await server.readClock(false, true);
  assert.equal(timeCalls(), initialCalls + 2, 'sleep jump overrides deferPeriodic');

  // force=true always syncs immediately.
  await server.readClock(true, true);
  assert.equal(timeCalls(), initialCalls + 3);
});

test('Server triggers Brkt pre-warm at :57 and :58 (<40s) and skips at :58:45 and :59', async (t) => {
  const base = Date.UTC(2026, 11, 16, 6, 56, 3);
  t.mock.timers.enable({ apis: ['Date'], now: base });
  const binance = new FakeBinance(base, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  let prewarmCalls = 0;
  t.mock.method(globalThis, 'fetch', (url: string) => {
    if (url.endsWith('/time')) t.mock.timers.tick(1);
    return binance.fetch(url);
  });

  let brktChanged:
    ((inputs: { settings: typeof DEFAULT_BRKT_SETTINGS; watchlist: string[] }) => void) | null = null;
  const store: Store = new FakeStore();
  store.brkt = {
    load: async () => ({ memory: null, trades: [] }),
    watch: (cb) => {
      brktChanged = cb;
    },
    save: async () => {},
    deleteOld: async () => {},
  };

  const server = new Server(
    store,
    async () => {},
    () => {},
  );
  await server.start();
  t.after(() => server.stop());

  const origPrewarm = server['brktWatcher']!.prewarmMetrics.bind(server['brktWatcher']);
  server['brktWatcher']!.prewarmMetrics = async (...args) => {
    prewarmCalls++;
    return origPrewarm(...args);
  };

  brktChanged!({ settings: DEFAULT_BRKT_SETTINGS, watchlist: [] });
  (store as FakeStore).changed(INPUTS);
  while (server['running']) await server['running'];
  assert.equal(prewarmCalls, 0, ':56:03 does not pre-warm');

  const tickTo = async (minute: number, second: number) => {
    const target = Date.UTC(2026, 11, 16, 6, minute, second);
    const delta = target - binance.now;
    binance.now = target;
    t.mock.timers.tick(delta);
    server.checkNow();
    while (server['running']) await server['running'];
  };

  await tickTo(57, 3);
  assert.equal(prewarmCalls, 1, ':57:03 triggers pre-warm');

  await tickTo(58, 3);
  assert.equal(prewarmCalls, 2, ':58:03 (<40s) triggers pre-warm');

  await tickTo(58, 45);
  assert.equal(prewarmCalls, 2, ':58:45 (>=40s) skips pre-warm');

  await tickTo(59, 3);
  assert.equal(prewarmCalls, 2, ':59:03 skips pre-warm');
});
