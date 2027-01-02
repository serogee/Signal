import assert from 'node:assert/strict';
import { beforeEach, test, type TestContext } from 'node:test';
import { resetLimits } from '../src/binance/client.ts';
import { CandleStream } from '../src/binance/candle-stream.ts';
import type { BrktBot } from '../src/bot/bot.ts';
import {
  BACKTEST_STATIC_END_DAY,
  buildBacktestDelta,
  initialBrktBacktestMemories,
} from '../src/brkt/backtest-sync.ts';
import { DEFAULT_BRKT_SETTINGS } from '../src/brkt/settings.ts';
import {
  buildV5BacktestDelta,
  initialV5BacktestMemory,
  V5_BACKTEST_STATIC_END_DAY,
} from '../src/results/backtest-sync.ts';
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

test('Server WS 1h close barrier waits for all Brkt symbols, isolates V5 at :00:03, retries on problems, and guards clock floor and early timers', async (t) => {
  const HOUR = 3_600_000;
  const startAt = Date.UTC(2026, 11, 16, 6, 59, 3);
  t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: startAt });
  const binance = new FakeBinance(startAt, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', (url: string) => binance.fetch(url));

  // Minimal fake WebSocket for CandleStream close events.
  let onMessage: ((event: { data: string }) => void) | null = null;
  const fakeSocket = {
    readyState: 1,
    send() {},
    close() {
      this.readyState = 3;
    },
    set onmessage(fn: ((event: { data: string }) => void) | null) {
      onMessage = fn;
    },
    onopen: null as (() => void) | null,
    onerror: null as (() => void) | null,
    onclose: null as (() => void) | null,
  };
  const stream = new CandleStream(() => fakeSocket as unknown as WebSocket);
  const push1hClose = (symbol: string, openTime: number) => {
    const closeTime = openTime + HOUR - 1;
    onMessage?.({
      data: JSON.stringify({
        data: {
          s: symbol,
          k: {
            i: '1h',
            t: openTime,
            T: closeTime,
            o: '1',
            h: '1.1',
            l: '0.9',
            c: '1.05',
            q: '1000',
            Q: '600',
            x: true,
          },
        },
      }),
    });
  };

  let brktChanged:
    ((inputs: { settings: typeof DEFAULT_BRKT_SETTINGS; watchlist: string[] }) => void) | null = null;
  const fakeStore = new FakeStore();
  const store: Store = fakeStore;
  store.brkt = {
    load: async () => ({ memory: null, trades: [] }),
    watch: (cb) => {
      brktChanged = cb;
    },
    save: async () => {},
    deleteOld: async () => {},
  };

  const botStub = {
    start: async () => {},
    stop: async () => {},
    isEnabled: () => true,
    isActive: () => true,
    allOpenSymbols: () => [],
    effectiveStrategy: () => DEFAULT_BRKT_SETTINGS,
    shouldMutePaperAlerts: () => false,
    updateAppBrktSettings: () => {},
    hasInFlightOrder: () => false,
    onBarSignals: async () => {},
  } as unknown as BrktBot;

  const server = new Server(
    store,
    async () => {},
    () => {},
    stream,
    null,
    null,
    null,
    botStub,
  );
  await server.start();
  t.after(() => server.stop());
  // Drive scheduled :00:03 ticks deterministically so jumping hours does not fire 59 background timers.
  if (server['timer']) clearTimeout(server['timer']);

  let brktCheckCalls = 0;
  let brktCheckTimes: number[] = [];
  let injectProblem = false;
  const origBrktCheck = server['brktWatcher']!.check.bind(server['brktWatcher']);
  server['brktWatcher']!.check = async (...args) => {
    brktCheckCalls++;
    brktCheckTimes.push(args[2]);
    const res = await origBrktCheck(...args);
    return injectProblem ? { ...res, problems: ['synthetic blip'] } : res;
  };

  brktChanged!({ settings: DEFAULT_BRKT_SETTINGS, watchlist: [] });
  fakeStore.changed(INPUTS);
  while (server['running']) await server['running'];

  const activeSymbols = server['brktWatcher']!.activeHourlySymbols();
  assert.ok(activeSymbols.length >= 2, 'BrktWatcher tracks active hourly symbols');
  const v5Before = fakeStore.saves.length;
  const brktBefore = brktCheckCalls;

  // Advance to 07:00:00.500 (closing bar 06:00:00).
  const hour7 = Date.UTC(2026, 11, 16, 7, 0, 0);
  const advanceTo = (target: number) => {
    const delta = target - binance.now;
    binance.now = target;
    t.mock.timers.tick(delta);
  };
  advanceTo(hour7 + 500);

  // Closing only the last symbol first must NOT trigger until ALL active symbols close.
  push1hClose(activeSymbols.at(-1)!, hour7 - HOUR);
  await Promise.resolve();
  assert.equal(brktCheckCalls, brktBefore, 'barrier waits until all active symbols close');

  for (const sym of activeSymbols.slice(0, -1)) push1hClose(sym, hour7 - HOUR);
  while (server['running']) await server['running'];
  assert.equal(brktCheckCalls, brktBefore + 1, 'barrier fires Brkt immediately once all symbols close');
  assert.equal(fakeStore.saves.length, v5Before, 'early WS trigger leaves V5 untouched until :00:03');

  // Regular 07:00:03.0 tick consumes the one-shot skip (no duplicate Brkt) and runs V5 cleanly.
  advanceTo(hour7 + 3000);
  server.checkNow();
  while (server['running']) await server['running'];
  assert.equal(brktCheckCalls, brktBefore + 1, ':00:03 skips duplicate Brkt after clean early WS pass');
  assert.equal(fakeStore.saves.length, v5Before + 1, ':00:03 runs V5 normally');

  // User edit at 07:00:15 still runs Brkt immediately (never suppressed for the whole minute).
  advanceTo(hour7 + 15_000);
  brktChanged!({ settings: { ...DEFAULT_BRKT_SETTINGS }, watchlist: [] });
  while (server['running']) await server['running'];
  assert.equal(brktCheckCalls, brktBefore + 2, ':00:15 user settings edit runs Brkt immediately');

  // Hour 08:00: clock-floor guard + per-coin problem triggers :00:03 retry.
  const hour8 = hour7 + HOUR;
  advanceTo(hour8 - 20); // 20ms BEFORE 08:00:00.000
  while (server['running']) await server['running'];
  injectProblem = true;
  const brktBefore8 = brktCheckCalls;
  for (const sym of activeSymbols) push1hClose(sym, hour8 - HOUR);
  await Promise.resolve();
  assert.equal(brktCheckCalls, brktBefore8, 'clock-floor guard defers execution until now >= hourStart');

  // Advance 45ms past 08:00:00.000 (20ms remaining + 20ms guard) so the clock-floor timer fires with now >= hour8.
  advanceTo(hour8 + 25);
  while (server['running']) await server['running'];
  assert.equal(brktCheckCalls, brktBefore8 + 1);
  assert.ok(brktCheckTimes.at(-1)! >= hour8, 'fast Brkt runs with now >= hourStart');

  // Because early pass had changes.problems, 08:00:03.0 MUST retry Brkt!
  injectProblem = false;
  advanceTo(hour8 + 3000);
  server.checkNow();
  while (server['running']) await server['running'];
  assert.equal(brktCheckCalls, brktBefore8 + 2, ':00:03 retries Brkt when early WS pass had problems');

  // Queue priority: when brktRunning is busy with both pendingFastBrktHour and brktAgain=true,
  // fast Brkt drains first WITHOUT clearing brktAgain so the queued regular Brkt check still executes after it.
  const hour9 = hour8 + HOUR;
  advanceTo(hour9 + 500);
  while (server['running']) await server['running'];
  const order: string[] = [];
  let releaseBlocker!: () => void;
  const blocker = new Promise<void>((resolve) => {
    releaseBlocker = resolve;
  });
  const origRunBrktOnly = server['runBrktOnly'].bind(server);
  const origRunBrktLane = server['runBrktLane'].bind(server);
  server['runBrktOnly'] = async (h) => {
    order.push('fastBrkt');
    await origRunBrktOnly(h);
  };
  server['runBrktLane'] = async () => {
    order.push('regularBrkt');
    await origRunBrktLane();
  };
  server['brktRunning'] = blocker.finally(() => server['drainBrktQueue']());
  server.checkNow(); // sets brktAgain = true
  for (const sym of activeSymbols) push1hClose(sym, hour9 - HOUR); // sets pendingFastBrktHour = hour9
  releaseBlocker();
  while (server['running']) await server['running'];
  assert.deepEqual(
    order,
    ['fastBrkt', 'regularBrkt'],
    'pendingFastBrktHour drains before brktAgain without dropping it',
  );

  // Windows early-timer guard: plan(target) called 5ms early schedules the NEXT minute, not target again.
  advanceTo(hour9 + 2995); // 5ms before 09:00:03.000
  let scheduledNext = 0;
  const origSetTimeout = globalThis.setTimeout;
  t.mock.method(globalThis, 'setTimeout', ((fn: () => void, ms?: number) => {
    scheduledNext = ms ?? 0;
    return origSetTimeout(fn, ms);
  }) as typeof setTimeout);
  server['plan'](hour9 + 3000);
  assert.ok(scheduledNext >= 59_000, `plan(target) advances to next minute (got ${scheduledNext}ms)`);
  if (server['timer']) clearTimeout(server['timer']);

  // runBrktOnly safety guard: if clock offset nudges now < hourStart right before runBrkt(false),
  // it bails without calling brktWatcher.check() and without setting brktFastHourSkipPending.
  const hour10 = hour9 + HOUR;
  advanceTo(hour10 - 5);
  server['brktFastHourSkipPending'] = 0;
  const brktBeforeBail = brktCheckCalls;
  await origRunBrktOnly(hour10);
  assert.equal(brktCheckCalls, brktBeforeBail, 'runBrktOnly bails when now < hourStart');
  assert.equal(server['brktFastHourSkipPending'], 0, 'early bail preserves :00:03 fallback');
});

test('Server restores BrktBacktestSync snapshot when saveBacktest fails and retries 10 minutes later', async (t) => {
  const startAt = Date.UTC(2026, 11, 26, 1, 5, 3);
  t.mock.timers.enable({ apis: ['Date'], now: startAt });
  const binance = new FakeBinance(startAt, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', (url: string) => {
    if (url.endsWith('/time')) t.mock.timers.tick(1);
    return binance.fetch(url);
  });

  let failFirstSave = true;
  let saveCalls = 0;
  const fakeStore = new FakeStore();
  const store: Store = fakeStore;
  let brktChanged:
    ((inputs: { settings: typeof DEFAULT_BRKT_SETTINGS; watchlist: string[] }) => void) | null = null;
  store.brkt = {
    load: async () => ({ memory: null, trades: [] }),
    watch: (cb) => {
      brktChanged = cb;
    },
    save: async () => {},
    deleteOld: async () => {},
    loadBacktest: async () => null,
    saveBacktest: async () => {
      saveCalls++;
      if (failFirstSave) {
        failFirstSave = false;
        throw new Error('firestore offline');
      }
    },
  };

  const log: string[] = [];
  const server = new Server(
    store,
    async () => {},
    (line) => log.push(line),
  );
  await server.start();
  t.after(() => server.stop());

  const btSync = server['brktBacktestSync']!;
  const DAY_25 = Date.UTC(2026, 11, 25);
  btSync.sync = async () => {
    const nextMemories = initialBrktBacktestMemories();
    for (const mode of ['cap5', 'cap0', 'cap3', 'cap3s'] as const) {
      nextMemories[mode].lastDay = DAY_25;
    }
    btSync.restore(nextMemories);
    const deltas = {
      cap5: buildBacktestDelta(nextMemories.cap5, startAt),
      cap0: buildBacktestDelta(nextMemories.cap0, startAt),
      cap3: buildBacktestDelta(nextMemories.cap3, startAt),
      cap3s: buildBacktestDelta(nextMemories.cap3s, startAt),
    };
    return { memory: nextMemories.cap5, delta: deltas.cap5, memories: nextMemories, deltas };
  };

  brktChanged!({ settings: DEFAULT_BRKT_SETTINGS, watchlist: [] });
  fakeStore.changed(INPUTS);
  while (server['running']) await server['running'];

  assert.equal(saveCalls, 1);
  assert.equal(btSync.lastDay, BACKTEST_STATIC_END_DAY, 'failed save restores prior lastDay');
  assert.ok(log.some((line) => line.includes('Backtest sync failed: firestore offline')));

  // 5 minutes later: still within 10-minute retry backoff.
  binance.now += 5 * 60_000;
  t.mock.timers.tick(5 * 60_000);
  server.checkNow();
  while (server['running']) await server['running'];
  assert.equal(saveCalls, 1);

  // 10 minutes after initial failure: retries and commits cleanly.
  binance.now += 5 * 60_000;
  t.mock.timers.tick(5 * 60_000);
  server.checkNow();
  while (server['running']) await server['running'];
  assert.equal(saveCalls, 2);
  assert.equal(btSync.lastDay, DAY_25);
  assert.ok(log.some((line) => line.includes('Backtest synced through 2026-12-25')));
});

test('Server restores V5BacktestSync snapshot when saveV5Backtest fails and retries 10 minutes later', async (t) => {
  const startAt = Date.UTC(2026, 11, 24, 1, 5, 3);
  t.mock.timers.enable({ apis: ['Date'], now: startAt });
  const binance = new FakeBinance(startAt, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', (url: string) => {
    if (url.endsWith('/time')) t.mock.timers.tick(1);
    return binance.fetch(url);
  });

  let failFirstSave = true;
  let saveCalls = 0;
  const fakeStore = new FakeStore();
  const store: Store = fakeStore;
  store.loadV5Backtest = async () => null;
  store.saveV5Backtest = async () => {
    saveCalls++;
    if (failFirstSave) {
      failFirstSave = false;
      throw new Error('v5 firestore offline');
    }
  };

  const log: string[] = [];
  const server = new Server(
    store,
    async () => {},
    (line) => log.push(line),
  );
  await server.start();
  t.after(() => server.stop());

  const v5Sync = server['v5BacktestSync']!;
  const DAY_23 = Date.UTC(2026, 11, 23);
  v5Sync.sync = async () => {
    const nextMemory = initialV5BacktestMemory();
    nextMemory.lastDay = DAY_23;
    v5Sync.restore(nextMemory);
    return { memory: nextMemory, delta: buildV5BacktestDelta(nextMemory, startAt) };
  };

  fakeStore.changed(INPUTS);
  while (server['running']) await server['running'];

  assert.equal(saveCalls, 1);
  assert.equal(v5Sync.lastDay, V5_BACKTEST_STATIC_END_DAY, 'failed V5 save restores prior lastDay');
  assert.ok(log.some((line) => line.includes('Backtest sync failed: v5 firestore offline')));

  // 5 minutes later: still within 10-minute retry backoff.
  binance.now += 5 * 60_000;
  t.mock.timers.tick(5 * 60_000);
  server.checkNow();
  while (server['running']) await server['running'];
  assert.equal(saveCalls, 1);

  // 10 minutes after initial failure: retries and commits cleanly.
  binance.now += 5 * 60_000;
  t.mock.timers.tick(5 * 60_000);
  server.checkNow();
  while (server['running']) await server['running'];
  assert.equal(saveCalls, 2);
  assert.equal(v5Sync.lastDay, DAY_23);
  assert.ok(log.some((line) => line.includes('Backtest synced through 2026-12-23')));
});

test('Server isolates Brkt3 lane and shutdown from a stalled V5 check, coalesces readClock, and fences backtests out of :55-:00', async (t) => {
  const HOUR = 3_600_000;
  const startAt = Date.UTC(2026, 11, 26, 6, 54, 3);
  t.mock.timers.enable({ apis: ['Date'], now: startAt });
  const binance = new FakeBinance(startAt, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', (url: string) => {
    if (url.endsWith('/time')) t.mock.timers.tick(1);
    return binance.fetch(url);
  });

  const makeFakeStream = () => {
    let closed = false;
    let onMessage: ((event: { data: string }) => void) | null = null;
    const sock = {
      readyState: 1,
      send() {},
      close() {
        closed = true;
        this.readyState = 3;
      },
      set onmessage(fn: ((event: { data: string }) => void) | null) {
        onMessage = fn;
      },
      onopen: null as (() => void) | null,
      onerror: null as (() => void) | null,
      onclose: null as (() => void) | null,
    };
    return {
      stream: new CandleStream(() => sock as unknown as WebSocket),
      isClosed: () => closed,
      push1hClose(symbol: string, openTime: number) {
        onMessage?.({
          data: JSON.stringify({
            data: {
              s: symbol,
              k: {
                i: '1h',
                t: openTime,
                T: openTime + HOUR - 1,
                o: '1',
                h: '1.1',
                l: '0.9',
                c: '1.05',
                q: '1000',
                Q: '600',
                x: true,
              },
            },
          }),
        });
      },
    };
  };

  const v5Ws = makeFakeStream();
  const brktWs = makeFakeStream();

  let releaseStalledV5: (() => void) | null = null;
  let stallNextV5Save = false;
  let brktChanged:
    ((inputs: { settings: typeof DEFAULT_BRKT_SETTINGS; watchlist: string[] }) => void) | null = null;
  const btOrder: string[] = [];

  const fakeStore = new FakeStore();
  const origSave = fakeStore.save.bind(fakeStore);
  fakeStore.save = async (changes) => {
    if (stallNextV5Save) {
      stallNextV5Save = false;
      await new Promise<void>((resolve) => {
        releaseStalledV5 = resolve;
      });
    }
    await origSave(changes);
  };
  const store: Store = fakeStore;
  store.loadV5Backtest = async () => null;
  store.saveV5Backtest = async () => {
    btOrder.push('v5');
  };
  store.brkt = {
    load: async () => ({ memory: null, trades: [] }),
    watch: (cb) => {
      brktChanged = cb;
    },
    save: async () => {},
    deleteOld: async () => {},
    loadBacktest: async () => null,
    saveBacktest: async () => {
      btOrder.push('brkt');
    },
  };

  let botStopped = false;
  let botBeginStopped = false;
  const botStub = {
    start: async () => {},
    beginStopping: () => {
      botBeginStopped = true;
    },
    stop: async () => {
      botStopped = true;
    },
    isEnabled: () => true,
    isActive: () => true,
    allOpenSymbols: () => [],
    effectiveStrategy: () => DEFAULT_BRKT_SETTINGS,
    shouldMutePaperAlerts: () => false,
    updateAppBrktSettings: () => {},
    hasInFlightOrder: () => false,
    onBarSignals: async () => {},
  } as unknown as BrktBot;

  const server = new Server(
    store,
    async () => {},
    () => {},
    v5Ws.stream,
    null,
    null,
    null,
    botStub,
    brktWs.stream,
  );
  await server.start();

  // Stub backtest syncs to record order without heavy 1m replays.
  const DAY_25 = Date.UTC(2026, 11, 25);
  const brktBt = server['brktBacktestSync']!;
  const v5Bt = server['v5BacktestSync']!;
  brktBt.sync = async () => {
    const nextMemories = initialBrktBacktestMemories();
    for (const mode of ['cap5', 'cap0', 'cap3', 'cap3s'] as const) nextMemories[mode].lastDay = DAY_25;
    brktBt.restore(nextMemories);
    const deltas = {
      cap5: buildBacktestDelta(nextMemories.cap5, binance.now),
      cap0: buildBacktestDelta(nextMemories.cap0, binance.now),
      cap3: buildBacktestDelta(nextMemories.cap3, binance.now),
      cap3s: buildBacktestDelta(nextMemories.cap3s, binance.now),
    };
    return { memory: nextMemories.cap5, delta: deltas.cap5, memories: nextMemories, deltas };
  };
  v5Bt.sync = async () => {
    const nextMemory = initialV5BacktestMemory();
    nextMemory.lastDay = DAY_25;
    v5Bt.restore(nextMemory);
    return { memory: nextMemory, delta: buildV5BacktestDelta(nextMemory, binance.now) };
  };

  let brktCheckCalls = 0;
  const origBrktCheck = server['brktWatcher']!.check.bind(server['brktWatcher']);
  server['brktWatcher']!.check = async (...args) => {
    brktCheckCalls++;
    return origBrktCheck(...args);
  };

  // Start at 06:55:03 UTC (inside :55-:00 backtest fence -> neither backtest sync runs yet!).
  const moveTo = (ts: number) => {
    const delta = ts - binance.now;
    binance.now = ts;
    if (delta > 0) t.mock.timers.tick(delta);
  };
  moveTo(Date.UTC(2026, 11, 26, 6, 55, 3));
  brktChanged!({ settings: DEFAULT_BRKT_SETTINGS, watchlist: [] });
  fakeStore.changed(INPUTS);
  while (server['running']) await server['running'];
  assert.deepEqual(btOrder, [], ':55 fences out both Brkt and V5 backtest syncs');

  // Coalesced readClock(): concurrent calls issue only a single /fapi/v1/time request.
  const timeBefore = binance.requests.filter((r) => r.startsWith('/fapi/v1/time')).length;
  server['clockReadAt'] = 0;
  await Promise.all([server.readClock(), server.readClock()]);
  assert.equal(
    binance.requests.filter((r) => r.startsWith('/fapi/v1/time')).length,
    timeBefore + 1,
    'concurrent readClock calls coalesce to one fetchTime',
  );

  // Defer manual rescan at :58 when Bot is enabled.
  const scansBefore58 = binance.requests.filter((r) => r.includes('exchangeInfo')).length;
  moveTo(Date.UTC(2026, 11, 26, 6, 58, 3));
  fakeStore.changed({ ...INPUTS, rescanAt: binance.now });
  while (server['running']) await server['running'];
  assert.equal(
    binance.requests.filter((r) => r.includes('exchangeInfo')).length,
    scansBefore58,
    'manual rescan is deferred during :58 when Bot is enabled',
  );

  // Stall V5 at 06:59:55 -> Brkt3 WS fast-close at 07:00:00.500 still runs immediately without waiting for V5!
  moveTo(Date.UTC(2026, 11, 26, 6, 59, 55));
  stallNextV5Save = true;
  server.checkNow();
  await server['brktRunning'];
  assert.ok(server['v5Running'] !== null, 'V5 lane is stalled in save');

  const hour7 = Date.UTC(2026, 11, 26, 7, 0, 0);
  moveTo(hour7 + 500);
  const brktBefore7 = brktCheckCalls;
  for (const sym of server['brktWatcher']!.activeHourlySymbols()) {
    brktWs.push1hClose(sym, hour7 - HOUR);
  }
  await server['brktRunning'];
  assert.equal(brktCheckCalls, brktBefore7 + 1, 'stalled V5 never blocks Brkt3 :00:00 WS fast path');
  assert.ok(server['v5Running'] !== null, 'V5 is still stalled while Brkt3 completed');

  // Release stalled V5, advance to 07:01:03 -> backtest syncs run with Brkt strictly BEFORE V5!
  releaseStalledV5!();
  while (server['running']) await server['running'];
  moveTo(Date.UTC(2026, 11, 26, 7, 1, 3));
  server.checkNow();
  while (server['running']) await server['running'];
  assert.deepEqual(btOrder, ['brkt', 'v5'], 'backtest sync runs at :01 with Brkt before V5');

  // Shutdown order: stall V5 again, call stop() -> bot.stop() and WS close finish immediately without waiting for V5!
  stallNextV5Save = true;
  server.checkNow();
  await server['brktRunning'];
  assert.ok(server['v5Running'] !== null);
  const stopPromise = server.stop();
  for (let i = 0; i < 10; i++) await Promise.resolve();
  assert.equal(botBeginStopped, true);
  assert.equal(botStopped, true, 'Server.stop releases bot/lease without waiting behind stalled V5');
  assert.equal(brktWs.isClosed(), true, 'Server.stop closes dedicated Brkt stream immediately');
  assert.equal(v5Ws.isClosed(), true, 'Server.stop closes V5 stream immediately');
  releaseStalledV5!();
  await stopPromise;
});

test('Server boots Brkt3 safely when V5 load fails, never writes V5 docs, and rolls over sharedScan on Day D+1', async (t) => {
  const HOUR = 3_600_000;
  const day1 = Date.UTC(2026, 11, 16, 0, 0, 0);
  const startAt = day1 + 6 * HOUR + 3_000;
  t.mock.timers.enable({ apis: ['Date'], now: startAt });
  const binance = new FakeBinance(startAt, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', (url: string) => {
    if (url.endsWith('/time')) t.mock.timers.tick(1);
    return binance.fetch(url);
  });

  let v5SaveCalls = 0;
  let brktSaveCalls = 0;
  let brktChanged!: (inputs: { settings: typeof DEFAULT_BRKT_SETTINGS; watchlist: string[] }) => void;
  const wsState = { onMessage: null as ((event: { data: string }) => void) | null };
  const fakeSock = {
    readyState: 1,
    send() {},
    close() {},
    set onmessage(fn: ((event: { data: string }) => void) | null) {
      wsState.onMessage = fn;
    },
    onopen: null as (() => void) | null,
    onerror: null as (() => void) | null,
    onclose: null as (() => void) | null,
  };
  const brktStream = new CandleStream(() => fakeSock as unknown as WebSocket);

  const store: Store = {
    load: async () => {
      throw new Error('V5 Firestore unavailable');
    },
    loadScan: async () => null,
    watch: () => {
      throw new Error('V5 watch must not attach when watcher is null');
    },
    save: async () => {
      v5SaveCalls++;
    },
    saveProgress: async () => {},
    deleteOld: async () => {},
    brkt: {
      load: async () => ({ memory: null, trades: [] }),
      watch: (cb) => {
        brktChanged = cb;
      },
      save: async () => {
        brktSaveCalls++;
      },
      deleteOld: async () => {},
    },
  };

  const botStub = {
    start: async () => {},
    beginStopping: () => {},
    stop: async () => {},
    isEnabled: () => true,
    isActive: () => true,
    allOpenSymbols: () => [],
    effectiveStrategy: () => DEFAULT_BRKT_SETTINGS,
    shouldMutePaperAlerts: () => false,
    updateAppBrktSettings: () => {},
    hasInFlightOrder: () => false,
    onBarSignals: async () => {},
  } as unknown as BrktBot;

  const logs: string[] = [];
  const server = new Server(
    store,
    async () => {},
    (line) => logs.push(line),
    null,
    null,
    null,
    null,
    botStub,
    brktStream,
  );
  await server.start();
  t.after(() => server.stop());

  assert.equal(server['watcher'], null, 'failed V5 load leaves watcher null instead of blank Watcher');
  assert.ok(logs.some((l) => l.includes('Brkt3 keeps running')));

  // Delivering Brkt inputs triggers standalone scan + Brkt check with zero V5 saves.
  brktChanged!({ settings: DEFAULT_BRKT_SETTINGS, watchlist: [] });
  while (server['running']) await server['running'];
  assert.equal(v5SaveCalls, 0, 'zero V5 Firestore writes when watcher is null');
  assert.ok(brktSaveCalls >= 1, 'Brkt3 ran and saved using standalone sharedScan');
  assert.equal(server['sharedScan']?.scan.day, day1);

  // WS runBrktOnly works even when V5 this.inputs is null!
  const hour7 = day1 + 7 * HOUR;
  binance.now = hour7 + 500;
  t.mock.timers.tick(hour7 + 500 - startAt);
  const brktBeforeWs = brktSaveCalls;
  for (const sym of server['brktWatcher']!.activeHourlySymbols()) {
    wsState.onMessage?.({
      data: JSON.stringify({
        data: {
          s: sym,
          k: {
            i: '1h',
            t: hour7 - HOUR,
            T: hour7 - 1,
            o: '1',
            h: '1.1',
            l: '0.9',
            c: '1.05',
            q: '1000',
            Q: '600',
            x: true,
          },
        },
      }),
    });
  }
  while (server['running']) await server['running'];
  assert.equal(brktSaveCalls, brktBeforeWs + 1, 'runBrktOnly executes without V5 inputs');

  // Day D+1 at 00:00:35 UTC: standalone sharedScan rolls over cleanly once (single in-flight guard!).
  const day2 = day1 + 86_400_000;
  const atDay2Scan = day2 + 35_000;
  const delta = atDay2Scan - binance.now;
  binance.now = atDay2Scan;
  t.mock.timers.tick(delta);
  const exchBefore = binance.requests.filter((r) => r.includes('exchangeInfo')).length;
  // Trigger two concurrent ensureStandaloneScan calls -> must coalesce to a single exchangeInfo/scan!
  await Promise.all([server['ensureStandaloneScan'](atDay2Scan), server['ensureStandaloneScan'](atDay2Scan)]);
  assert.equal(
    binance.requests.filter((r) => r.includes('exchangeInfo')).length,
    exchBefore + 1,
    'single in-flight promise prevents overlapping 300-coin standalone scans',
  );
  assert.equal(server['sharedScan']?.scan.day, day2, 'sharedScan rolled over to Day D+1');
  assert.equal(v5SaveCalls, 0);
});

test('Server attaches brkt.watch after bot.start, syncs paperTrades unconditionally, and retries readClock after failed post-sleep fetch', async (t) => {
  const startAt = Date.UTC(2026, 11, 16, 6, 0, 3);
  t.mock.timers.enable({ apis: ['Date'], now: startAt });
  let failTime = false;
  let timeFetches = 0;
  const binance = new FakeBinance(startAt, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', (url: string) => {
    if (url.endsWith('/time')) {
      timeFetches++;
      if (failTime) return Promise.reject(new Error('network blip'));
      t.mock.timers.tick(1);
    }
    return binance.fetch(url);
  });

  const order: string[] = [];
  let updatePaperCalls = 0;
  let v5Watch!: (inputs: LiveInputs) => void;
  const store: Store = {
    load: async () => ({ scan: null, orders: [], memory: null, trades: [] }),
    watch: (cb) => {
      v5Watch = cb;
    },
    save: async () => {},
    saveProgress: async () => {},
    deleteOld: async () => {},
    brkt: {
      load: async () => ({ memory: null, trades: [] }),
      watch: (cb) => {
        order.push('brkt.watch');
        cb({ settings: DEFAULT_BRKT_SETTINGS, watchlist: [] });
      },
      save: async () => {},
      deleteOld: async () => {},
    },
  };
  const botStub = {
    start: async () => {
      order.push('bot.start');
    },
    beginStopping: () => {},
    stop: async () => {},
    isEnabled: () => true,
    isActive: () => true,
    allOpenSymbols: () => [],
    effectiveStrategy: () => DEFAULT_BRKT_SETTINGS,
    shouldMutePaperAlerts: () => false,
    updateAppBrktSettings: () => {},
    updatePaperTrades: async () => {
      updatePaperCalls++;
    },
    hasInFlightOrder: () => false,
    onBarSignals: async () => {},
  } as unknown as BrktBot;

  const server = new Server(
    store,
    async () => {},
    () => {},
    null,
    null,
    null,
    null,
    botStub,
    null,
  );
  await server.start();
  t.after(() => server.stop());
  v5Watch({ settings: DEFAULT_SETTINGS, watchlist: [], rescanAt: 0 });
  while (server['running']) await server['running'];

  assert.deepEqual(order, ['bot.start', 'brkt.watch'], 'brkt.watch attaches strictly after bot.start');
  assert.ok(
    updatePaperCalls >= 1,
    'runBrkt syncs paperTrades unconditionally even when botOverlay is active',
  );

  // Sleep 3 minutes with failing /time -> must reset clockReadAt so the very next tick retries /time!
  const beforeSleepFetches = timeFetches;
  failTime = true;
  t.mock.timers.tick(3 * 60_000);
  await server.readClock(false);
  const afterFailedFetches = timeFetches;
  assert.ok(afterFailedFetches > beforeSleepFetches, 'sleep jump attempted /time');

  failTime = false;
  t.mock.timers.tick(60_000);
  await server.readClock(false);
  assert.equal(
    timeFetches,
    afterFailedFetches + 1,
    'failed post-sleep /time retries immediately on next tick',
  );
});

test('Server isolates throwing updatePaperTrades in runBrkt and aborts start cleanly when stopped mid-boot', async (t) => {
  const startAt = Date.UTC(2026, 11, 16, 6, 0, 3);
  t.mock.timers.enable({ apis: ['Date'], now: startAt });
  const binance = new FakeBinance(startAt, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', (url: string) => {
    if (url.endsWith('/time')) t.mock.timers.tick(1);
    return binance.fetch(url);
  });

  // 1. Throwing updatePaperTrades is isolated inside runBrkt (does not crash the Brkt lane).
  let v5Watch!: (inputs: LiveInputs) => void;
  const logs: string[] = [];
  const store1: Store = {
    load: async () => ({ scan: null, orders: [], memory: null, trades: [] }),
    watch: (cb) => {
      v5Watch = cb;
    },
    save: async () => {},
    saveProgress: async () => {},
    deleteOld: async () => {},
    brkt: {
      load: async () => ({ memory: null, trades: [] }),
      watch: (cb) => cb({ settings: DEFAULT_BRKT_SETTINGS, watchlist: [] }),
      save: async () => {},
      deleteOld: async () => {},
    },
  };
  const throwingBot = {
    start: async () => {},
    beginStopping: () => {},
    stop: async () => {},
    isEnabled: () => true,
    isActive: () => true,
    allOpenSymbols: () => [],
    effectiveStrategy: () => DEFAULT_BRKT_SETTINGS,
    shouldMutePaperAlerts: () => false,
    updateAppBrktSettings: () => {},
    updatePaperTrades: async () => {
      throw new Error('simulated paper sync failure');
    },
    hasInFlightOrder: () => false,
    onBarSignals: async () => {},
  } as unknown as BrktBot;

  const s1 = new Server(
    store1,
    async () => {},
    (line) => logs.push(line),
    null,
    null,
    null,
    null,
    throwingBot,
    null,
  );
  await s1.start();
  v5Watch({ settings: DEFAULT_SETTINGS, watchlist: [], rescanAt: 0 });
  while (s1['running']) await s1['running'];
  assert.ok(logs.some((l) => l.includes('Bot Paper trade sync failed')));
  await s1.stop();

  // 2. Stopping mid-boot prevents attaching store.watch / brkt.watch / quietWindowHook.
  let releaseLoad!: () => void;
  const loadGate = new Promise<void>((r) => {
    releaseLoad = r;
  });
  let watchAttached = false;
  let brktWatchAttached = false;
  let botStartCalled = false;
  let streamAdds = 0;
  let brktStreamAdds = 0;
  const fakeStream = {
    add: () => {
      streamAdds++;
    },
    remove: () => {},
    drop: () => {},
    close: () => {},
    onCandleClose: () => () => {},
  };
  const fakeBrktStream = {
    add: () => {
      brktStreamAdds++;
    },
    remove: () => {},
    drop: () => {},
    close: () => {},
    onCandleClose: () => () => {},
  };
  const validV5Memory = {
    alertNumber: 0,
    unsent: [],
    coins: {
      WIFUSDT: {
        kind: 'volatile' as const,
        rank: 1,
        decimals: 4,
        tick: 0.0001,
        step: 0.01,
        memory: { bigger: '15m' as const, trade: null, alertedAt: 0 },
      },
    },
  } as unknown as NonNullable<Awaited<ReturnType<Store['load']>>['memory']>;
  const validBrktMemory = {
    alertNumber: 0,
    lastScanDay: 0,
    unsent: [],
    brkt2SettingsMigrated: true,
    currentMarket: null,
    previousMarket: null,
    coins: {
      ARCUSDT: {
        kind: 'volatile' as const,
        rank: 1,
        decimals: 4,
        tick: 0.0001,
        step: 0.01,
        memory: { trade: null, shadowTrade: null, lastBarTime: 0 },
      },
    },
  } as unknown as NonNullable<Awaited<ReturnType<NonNullable<Store['brkt']>['load']>>['memory']>;

  const store2: Store = {
    load: async () => {
      await loadGate;
      return {
        scan: null,
        orders: [],
        memory: validV5Memory,
        trades: [],
      };
    },
    watch: () => {
      watchAttached = true;
    },
    save: async () => {},
    saveProgress: async () => {},
    deleteOld: async () => {},
    brkt: {
      load: async () => ({
        memory: validBrktMemory,
        trades: [],
      }),
      watch: () => {
        brktWatchAttached = true;
      },
      save: async () => {},
      deleteOld: async () => {},
    },
  };
  const bot2 = {
    start: async () => {
      botStartCalled = true;
    },
    beginStopping: () => {},
    stop: async () => {},
    isEnabled: () => false,
    isActive: () => false,
    allOpenSymbols: () => [],
    effectiveStrategy: () => DEFAULT_BRKT_SETTINGS,
    shouldMutePaperAlerts: () => false,
    updateAppBrktSettings: () => {},
    hasInFlightOrder: () => false,
    onBarSignals: async () => {},
  } as unknown as BrktBot;

  const s2 = new Server(
    store2,
    async () => {},
    () => {},
    fakeStream as unknown as ConstructorParameters<typeof Server>[3],
    null,
    null,
    null,
    bot2,
    fakeBrktStream as unknown as ConstructorParameters<typeof Server>[8],
  );
  const startPromise = s2.start();
  await s2.stop();
  releaseLoad();
  await startPromise;
  assert.equal(botStartCalled, false);
  assert.equal(watchAttached, false);
  assert.equal(brktWatchAttached, false);
  assert.equal(streamAdds, 0, 'mid-boot stop must not open V5 WebSockets via Watcher');
  assert.equal(brktStreamAdds, 0, 'mid-boot stop must not open Brkt3 WebSockets via BrktWatcher');
  assert.equal(s2['quietWindowHook'], null);

  // Control check: the exact same valid fixtures DO call stream.add when start() is not stopped.
  const sControl = new Server(
    store2,
    async () => {},
    () => {},
    fakeStream as unknown as ConstructorParameters<typeof Server>[3],
    null,
    null,
    null,
    bot2,
    fakeBrktStream as unknown as ConstructorParameters<typeof Server>[8],
  );
  await sControl.start();
  assert.ok(streamAdds > 0, 'valid V5 fixture actually subscribes WebSocket on normal start');
  assert.ok(brktStreamAdds > 0, 'valid Brkt3 fixture actually subscribes WebSocket on normal start');
  await sControl.stop();
});
