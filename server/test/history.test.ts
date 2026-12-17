import assert from 'node:assert/strict';
import { existsSync, mkdtempSync, readdirSync, rmSync, utimesSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { beforeEach, test, type TestContext } from 'node:test';
import { deflateRawSync } from 'node:zlib';
import { Archive, readArchiveFile } from '../src/binance/archive.ts';
import { fetchRange } from '../src/binance/candle-cache.ts';
import { resetLimits } from '../src/binance/client.ts';
import { joinCandles, type ReplaySettings } from '../src/results/replay.ts';
import { CoinFeed } from '../src/run/coin-feed.ts';
import { CoinHistory, type HistoryCheck } from '../src/run/coin-history.ts';
import { DEFAULT_SETTINGS } from '../src/settings.ts';
import { FakeBinance } from './support/fake-binance.ts';
import { sampleReplay } from './support/sample-changes.ts';

const MINUTE = 60_000;
const DAY = 86_400_000;
const NOW = Date.UTC(2026, 11, 16, 6, 30, 3);
const COIN = 'COIN0USDT';
const SETTINGS: ReplaySettings = {
  ...DEFAULT_SETTINGS,
  altFilter: false,
  btcFilter: false,
  btcRiseFilter: false,
};

beforeEach(resetLimits);

function start(t: TestContext) {
  const binance = new FakeBinance(NOW, [COIN], 3);
  t.mock.method(globalThis, 'fetch', binance.fetch);
  return binance;
}

const checkAt = async (feed: CoinFeed, now: number, settings = SETTINGS): Promise<HistoryCheck> => ({
  ...{ symbol: COIN, rules: { tick: 0.0001, decimals: 4 }, settings, now, blockReason: () => null },
  analysis: await feed.read(now),
});

test('one-minute candles join into the candles that Binance gives', async (t) => {
  start(t);
  const from = Date.UTC(2026, 11, 14);
  const joined = joinCandles(await fetchRange(COIN, '1m', from, NOW), 15);
  const real = (await fetchRange(COIN, '15m', from, NOW)).filter((c) => c.closeTime < NOW);
  assert.equal(joined.length, real.length);
  for (const [i, c] of joined.entries()) {
    const { quoteVolume, ...expected } = real[i];
    assert.deepEqual({ ...c, quoteVolume: 0 }, { ...expected, quoteVolume: 0 });
    assert.ok(Math.abs(c.quoteVolume / quoteVolume - 1) < 1e-9);
  }
});

test('following every minute gives the same history as a replay', async (t) => {
  const binance = start(t);
  const begin = NOW - 2 * DAY;
  binance.now = begin;
  const followed = new CoinHistory(sampleReplay);
  const feed = new CoinFeed(COIN, '15m');
  assert.equal(followed.update(await checkAt(feed, begin)), null, 'nothing to show during the replay');
  await followed.idle();
  let latest = followed.update(await checkAt(feed, begin));
  assert.ok(latest && latest.trades.length > 0, 'shown once after the replay');
  let changes = 0;
  for (binance.now = begin + MINUTE; binance.now <= NOW; binance.now += MINUTE) {
    const changed = followed.update(await checkAt(feed, binance.now));
    if (changed) [latest, changes] = [changed, changes + 1];
  }
  assert.ok(changes > 0 && changes < 60, `only signals change it, and not ${changes} checks`);

  binance.now = NOW;
  const replayed = new CoinHistory(sampleReplay);
  replayed.update(await checkAt(feed, NOW));
  await replayed.idle();
  const whole = replayed.update(await checkAt(feed, NOW))!;
  for (const { time, closedAt, won } of [...latest.trades, ...whole.trades]) {
    assert.equal(closedAt === null, won === null, 'only an open trade has no end');
    assert.ok(closedAt === null || (closedAt >= time && closedAt <= NOW));
  }
  // The two start on different days, and the indicators need some days to agree.
  const key = (trades: typeof whole.trades) =>
    trades
      .filter((x) => x.time > whole.since + 7 * DAY)
      .map(({ side, won, time, closedAt }) => {
        const minutes = [time, closedAt ?? 0].map((t) => Math.floor(t / MINUTE));
        return [side, won, ...minutes];
      });
  assert.deepEqual(key(latest.trades), key(whole.trades));
});

test('new settings start a new replay, and a failed one is tried again later', async (t) => {
  start(t);
  const asked: number[] = [];
  let fail = false;
  const history = new CoinHistory(async (symbol, settings, now) => {
    asked.push(settings.stopLoss);
    if (fail) throw new Error('no connection');
    return sampleReplay(symbol, settings, now);
  });
  const feed = new CoinFeed(COIN, '15m');
  const first = await checkAt(feed, NOW);
  const run = async (check: HistoryCheck) => {
    history.update(check);
    await history.idle();
    return history.update(check);
  };
  assert.equal((await run(first))!.breakEven.toFixed(2), '0.35');
  const tight = { ...first, settings: { ...SETTINGS, stopLoss: 0.02 } };
  assert.equal((await run(tight))!.breakEven.toFixed(2), '0.22');
  fail = true;
  assert.equal(await run(first), null);
  fail = false;
  assert.equal(await run(first), null, 'not tried again at once');
  assert.ok(await run({ ...first, now: NOW + 11 * MINUTE }));
  assert.deepEqual(asked, [0.04, 0.02, 0.04, 0.04]);
});

/** The smallest zip with one file, as Binance publishes them. */
function zip(text: string): Buffer {
  const data = deflateRawSync(text);
  const name = Buffer.from('candles.csv');
  const local = Buffer.alloc(30);
  local.writeUInt32LE(0x04034b50);
  local.writeUInt16LE(name.length, 26);
  const entry = Buffer.alloc(46);
  entry.writeUInt32LE(0x02014b50);
  entry.writeUInt32LE(data.length, 20);
  return Buffer.concat([local, name, data, entry, name]);
}

test('reads the files of Binance, and downloads each only once', async (t) => {
  const folder = mkdtempSync(join(tmpdir(), 'archive-'));
  t.after(() => rmSync(folder, { recursive: true }));
  const asked: string[] = [];
  t.mock.method(globalThis, 'fetch', async (url: string) => {
    const name = url.split('/').at(-1)!;
    asked.push(name);
    // Listed in October. The file of November is not out yet, and neither is the one of yesterday.
    const exists = /2026-10\.zip|2026-11-\d\d|2026-12-0[12]/.test(name);
    const row = '1793491200000,0.5,0.6,0.4,0.55,10,1793491259999,5.5,3,4,2.2,0';
    return exists
      ? new Response(new Uint8Array(zip(`open_time,open\n${row}\n`)))
      : new Response('', { status: 404 });
  });
  const now = Date.UTC(2026, 11, 4, 1);
  const archive = new Archive(folder);
  const files = await archive.files(COIN, Date.UTC(2026, 8, 20), now);
  assert.equal(files.length, 1 + 30 + 2);
  assert.equal(files.at(-1)!.until, Date.UTC(2026, 11, 3));
  assert.deepEqual(readArchiveFile(files[0].path), [
    {
      ...{ openTime: 1793491200000, open: 0.5, high: 0.6, low: 0.4, close: 0.55 },
      ...{ closeTime: 1793491259999, quoteVolume: 5.5 },
    },
  ]);

  asked.length = 0;
  await archive.files(COIN, Date.UTC(2026, 8, 20), now);
  assert.ok(asked.every((name) => !files.some((f) => f.path.endsWith(name))));

  const old = new Date(now - 4 * DAY);
  for (const { path } of files) utimesSync(path, old, old);
  await archive.files('OTHERUSDT', now - DAY, now);
  assert.ok(!existsSync(files[0].path), 'files of a coin that left are deleted');
  assert.ok(readdirSync(folder).every((name) => name.startsWith('OTHER')));
});
