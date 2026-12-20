import assert from 'node:assert/strict';
import { beforeEach, test, type TestContext } from 'node:test';
import { resetLimits } from '../src/binance/client.ts';
import { Watcher, joinChanges } from '../src/run/watcher.ts';
import type { Changes, Inputs, Saved } from '../src/run/watcher.ts';
import { ALTCOINS } from '../src/scan/market.ts';
import { DEFAULT_SETTINGS, type Settings } from '../src/settings.ts';
import { FakeBinance } from './support/fake-binance.ts';

const MINUTE = 60_000;
const NOW = Date.UTC(2026, 11, 16, 6, 30, 3);
const COINS = Array.from({ length: 12 }, (_, i) => `COIN${i}USDT`);
const EMPTY: Saved = { memory: null, scan: null, orders: [], trades: [] };
/** Filters are off, so that a made-up fall of BTC does not stop everything. */
const SETTINGS: Settings = { ...DEFAULT_SETTINGS, altFilter: false, btcFilter: false, btcRiseFilter: false };
const INPUTS: Inputs = { settings: SETTINGS, watchlist: ['COIN0USDT', 'COIN1USDT', 'UNKNOWNUSDT'] };

beforeEach(resetLimits);

function start(t: TestContext) {
  const binance = new FakeBinance(NOW, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', binance.fetch);
  return binance;
}

/** What a restarted server reads, after everything went through JSON as it does in Firestore. */
const savedFrom = (all: Changes[]): Saved =>
  structuredClone({
    memory: all.at(-1)!.memory,
    scan: all.findLast((c) => c.scan)!.scan!,
    orders: all.findLast((c) => c.orders)?.orders ?? [],
    trades: [...new Map(all.flatMap((c) => c.trades).map((t) => [t.id, t])).values()],
  });

test('follows the list and the watched coins, and saves what the app shows', async (t) => {
  start(t);
  const { live, charts, scan, alerts, results } = await new Watcher(EMPTY).check(INPUTS, NOW);
  assert.deepEqual(
    live.coins.map((c) => c.kind).sort(),
    ['spike', 'spike', 'volatile', 'volatile', 'watched', 'watched'].sort(),
  );
  assert.equal(new Set(live.coins.map((c) => c.symbol)).size, 6, 'no coin twice, and no unknown coin');
  assert.deepEqual([...charts.keys()], [1, 2]);
  assert.equal(Object.keys(charts.get(1)!.coins).length, 4);
  const chart = Object.values(charts.get(1)!.coins)[0].current;
  assert.deepEqual([chart.line.length, chart.trend.length, chart.step], [1200, 300, MINUTE]);
  assert.equal(scan?.document.picked.length, 4);
  assert.equal(alerts.find((a) => a.type === 'NEW_LIST')?.text, '4 coins');
  assert.equal(results?.day.trades, 0);
});

test('a restart sends nothing twice and misses nothing', async (t) => {
  const binance = start(t);
  const run = async (restartEvery: number): Promise<string[]> => {
    binance.now = NOW;
    const all = [await new Watcher(EMPTY).check(INPUTS, NOW)];
    let watcher = new Watcher(savedFrom(all));
    for (let minute = 1; minute <= 240; minute++) {
      binance.now = NOW + minute * MINUTE;
      if (minute % restartEvery === 0) watcher = new Watcher(savedFrom(all));
      all.push(await watcher.check(INPUTS, binance.now));
    }
    const trades = savedFrom(all)
      .trades.map((trade) => JSON.stringify(trade))
      .sort();
    return [...all.flatMap((c) => c.alerts).map((a) => JSON.stringify(a)), ...trades];
  };
  const steady = await run(1000);
  const types = new Set(steady.map((text) => JSON.parse(text).type));
  for (const type of ['PLACE', 'REMOVE', 'TRIGGERED', 'ALMOST']) assert.ok(types.has(type), `no ${type}`);
  const records = steady.map((text) => JSON.parse(text)).filter((x) => 'pick' in x);
  assert.ok(
    records.length > 0 && records.every((r) => typeof r.inputs?.btc30 === 'number' && !('chart' in r)),
  );
  assert.deepEqual(await run(40), steady);
});

test('a pause gives the same trades as no pause', async (t) => {
  const binance = start(t);
  const inputs = { ...INPUTS, watchlist: COINS };
  const run = async (gap: number) => {
    binance.now = NOW;
    const watcher = new Watcher(EMPTY);
    const all = [await watcher.check(inputs, NOW)];
    for (let minute = gap; minute <= 360; minute += gap) {
      binance.now = NOW + minute * MINUTE;
      all.push(await watcher.check(inputs, binance.now));
    }
    return savedFrom(all).trades.map(({ symbol, entry, candle, won }) => ({ symbol, entry, candle, won }));
  };
  const bySymbol = (a: { symbol: string; candle: number }, b: typeof a) =>
    a.symbol.localeCompare(b.symbol) || a.candle - b.candle;
  const steady = (await run(1)).sort(bySymbol);
  assert.ok(steady.length > 1);
  assert.deepEqual((await run(60)).sort(bySymbol), steady);
});

test('a muted coin and a switched-off alert are listed but not sent', async (t) => {
  const binance = start(t);
  const run = async (settings: Partial<Settings>) => {
    binance.now = NOW;
    const watcher = new Watcher(EMPTY);
    const alerts = [];
    for (let minute = 0; minute <= 120; minute++) {
      binance.now = NOW + minute * MINUTE;
      const inputs = { ...INPUTS, settings: { ...SETTINGS, ...settings } };
      alerts.push(...(await watcher.check(inputs, binance.now)).alerts.filter((a) => a.type !== 'NEW_LIST'));
    }
    return alerts;
  };
  const normal = await run({});
  assert.ok(normal.length > 5 && normal.every((a) => a.notify));
  const muted = normal[0].symbol!;
  for (const alert of await run({ muted: [muted] })) assert.equal(alert.notify, alert.symbol !== muted);
  const off = await run({ alerts: { ...SETTINGS.alerts, place: false } });
  for (const alert of off) assert.equal(alert.notify, alert.type !== 'PLACE');
  assert.equal(off.length, normal.length);
});

/** Runs until an order waits, and returns its coin. */
async function untilOrder(binance: FakeBinance, watcher: Watcher, inputs: Inputs): Promise<string> {
  for (;;) {
    const { memory } = await watcher.check(inputs, binance.now);
    const found = Object.entries(memory.coins).find(
      ([, c]) => c.memory.order && !c.memory.trade && c.pick.kind === 'watched',
    );
    if (found) return found[0];
    binance.now += MINUTE;
  }
}

test('a coin that leaves the list gets a Remove alert, and only while an order waits', async (t) => {
  const binance = start(t);
  const watcher = new Watcher(EMPTY);
  const inputs = { ...INPUTS, watchlist: COINS };
  const symbol = await untilOrder(binance, watcher, inputs);
  const without = { ...inputs, watchlist: COINS.filter((c) => c !== symbol) };
  const { alerts, live, memory } = await watcher.check(without, binance.now);
  const own = alerts.filter((a) => a.symbol === symbol);
  assert.deepEqual(
    own.map((a) => [a.type, a.text]),
    [['REMOVE', 'Left the coin list']],
  );
  assert.ok(!live.coins.some((c) => c.symbol === symbol));
  assert.ok(!(symbol in memory.coins));
});

test('a new time frame removes waiting orders first', async (t) => {
  const binance = start(t);
  const watcher = new Watcher(EMPTY);
  const inputs = { ...INPUTS, watchlist: COINS };
  const symbol = await untilOrder(binance, watcher, inputs);
  const { alerts, live } = await watcher.check(
    { ...inputs, settings: { ...SETTINGS, bigger: '1h' } },
    binance.now,
  );
  const [first] = alerts.filter((a) => a.symbol === symbol);
  assert.deepEqual([first.type, first.text], ['REMOVE', 'Time frame changed']);
  assert.equal(live.bigger, '1h');
});

test('a new day makes a new list, and a failed scan keeps the old one', async (t) => {
  const binance = start(t);
  const watcher = new Watcher(EMPTY);
  const first = await watcher.check(INPUTS, NOW);
  const midnight = Date.UTC(2026, 11, 17);
  binance.now = midnight + 3000;
  assert.equal((await watcher.check(INPUTS, binance.now)).scan, null, 'too early');

  binance.now = midnight + 30_000;
  const failing = t.mock.method(globalThis, 'fetch', async (url: string) =>
    url.includes('exchangeInfo') ? new Response('', { status: 400 }) : binance.fetch(url),
  );
  const failed = await watcher.check(INPUTS, binance.now);
  assert.equal(failed.scan, null);
  assert.match(failed.problems[0], /^Scan: Binance answered 400/);
  assert.equal(failed.live.coins.length, first.live.coins.length);
  failing.mock.restore();
});

test('a list that an older server saved is read again', async (t) => {
  const binance = start(t);
  const saved = savedFrom([await new Watcher(EMPTY).check(INPUTS, NOW)]);
  delete (saved.scan!.scan.market as { btc30?: number }).btc30;
  const { scan, alerts } = await new Watcher(structuredClone(saved)).check(INPUTS, NOW + MINUTE);
  assert.equal(typeof scan?.scan.market.btc30, 'number');
  assert.ok(!alerts.some((a) => a.type === 'NEW_LIST'), 'the coins are the same');

  t.mock.method(globalThis, 'fetch', async (url: string) =>
    url.includes('exchangeInfo') ? new Response('', { status: 400 }) : binance.fetch(url),
  );
  await assert.rejects(new Watcher(saved).check(INPUTS, NOW + MINUTE), /Binance answered 400/);
});

test('one coin that cannot be read does not stop the others', async (t) => {
  const binance = start(t);
  const watcher = new Watcher(EMPTY);
  const { live } = await watcher.check(INPUTS, NOW);
  const broken = live.coins[0].symbol;
  binance.now += MINUTE;
  const only = (blocked: string) =>
    t.mock.method(globalThis, 'fetch', async (url: string) =>
      url.includes(blocked) ? new Response('', { status: 400 }) : binance.fetch(url),
    );
  only(`symbol=${broken}`);
  const second = await watcher.check(INPUTS, binance.now);
  assert.equal(second.problems.length, 1);
  assert.equal(second.live.coins.length, live.coins.length);
  only('klines');
  binance.now += MINUTE;
  await assert.rejects(watcher.check(INPUTS, binance.now), /Binance answered 400/);
});

test('checks that could not be saved are saved with the next one', async (t) => {
  const binance = start(t);
  const watcher = new Watcher(EMPTY);
  const first = await watcher.check(INPUTS, NOW);
  binance.now += MINUTE;
  const second = await watcher.check(INPUTS, binance.now);
  const joined = joinChanges(first, second);
  assert.equal(joined.live, second.live);
  assert.equal(joined.scan, first.scan);
  assert.deepEqual(joined.alerts, [...first.alerts, ...second.alerts]);
});

test('closed trades emit takeProfit and stopLoss alerts gated by their switches', async (t) => {
  const binance = start(t);
  const run = async (alertsPatch: Partial<Settings['alerts']>) => {
    binance.now = NOW;
    const watcher = new Watcher(EMPTY);
    const inputs: Inputs = {
      ...INPUTS,
      watchlist: COINS,
      settings: {
        ...SETTINGS,
        stopLoss: 0.01,
        takeProfit: 0.01,
        alerts: { ...SETTINGS.alerts, ...alertsPatch },
      },
    };
    const closed = [];
    for (let minute = 0; minute <= 240; minute++) {
      binance.now = NOW + minute * MINUTE;
      const out = await watcher.check(inputs, binance.now);
      closed.push(...out.alerts.filter((a) => a.type === 'TAKE_PROFIT' || a.type === 'STOP_LOSS'));
    }
    return closed;
  };
  const bothOn = await run({});
  assert.ok(
    bothOn.some((a) => a.type === 'TAKE_PROFIT'),
    'expected at least one takeProfit alert',
  );
  assert.ok(
    bothOn.some((a) => a.type === 'STOP_LOSS'),
    'expected at least one stopLoss alert',
  );
  assert.ok(
    bothOn.every(
      (a) =>
        a.notify &&
        typeof a.r === 'number' &&
        typeof a.dollars === 'number' &&
        a.won === (a.type === 'TAKE_PROFIT'),
    ),
  );
  const noTp = await run({ takeProfit: false });
  assert.equal(noTp.length, bothOn.length);
  for (const a of noTp) assert.equal(a.notify, a.type !== 'TAKE_PROFIT');
  const noSl = await run({ stopLoss: false });
  assert.equal(noSl.length, bothOn.length);
  for (const a of noSl) assert.equal(a.notify, a.type !== 'STOP_LOSS');
});
