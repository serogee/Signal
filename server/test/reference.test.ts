import assert from 'node:assert/strict';
import { test, type TestContext } from 'node:test';
import { CoinFeed } from '../src/run/coin-feed.ts';
import { ALTCOINS, blockReason } from '../src/scan/market.ts';
import { pickCoins } from '../src/scan/pick-coins.ts';
import { fetchRules, scanMarket } from '../src/scan/scan.ts';
import { DEFAULT_SETTINGS } from '../src/settings.ts';
import { setupAt, touches } from '../src/strategy/setup.ts';
import { FakeBinance } from './support/fake-binance.ts';
import { loadReference } from './support/reference-scanner.ts';

const NOW = Date.UTC(2026, 11, 16, 6, 30, 3);
const COINS = Array.from({ length: 30 }, (_, i) => `COIN${i}USDT`);

function start(t: TestContext, seed: number) {
  const binance = new FakeBinance(NOW, ['BTCUSDT', ...ALTCOINS, ...COINS], seed);
  t.mock.method(globalThis, 'fetch', binance.fetch);
  return { binance, reference: loadReference(binance.fetch as typeof fetch, () => binance.now) };
}

test('agrees with the original scanner on every check, level, and touch', async (t) => {
  const { binance, reference } = start(t, 1);
  const seen = { READY: 0, ALMOST: 0, WAITING: 0, touched: 0 };
  for (const symbol of COINS.slice(2, 4)) {
    binance.now = NOW;
    // One feed is kept for all checks, so this also covers the candles that are added later.
    const feed = new CoinFeed(symbol, '15m');
    for (let check = 0; check < 150; check++) {
      const expected = await reference.analyze({ s: symbol });
      const analysis = await feed.read(binance.now);
      const last = analysis.candles.length - 1;
      const setup = setupAt(analysis, last, () => null);
      const { checks, phase, side, level } = setup;
      const passed = checks.map((c) => c.passed);
      assert.deepEqual(passed, [expected.ok.z1, expected.ok.s1, expected.ok.t15, expected.ok.z15]);
      assert.equal(level, expected.lv);
      assert.equal(side, expected.dir === 1 ? 'LONG' : 'SHORT');
      assert.equal(phase, expected.armed ? 'READY' : expected.primed ? 'ALMOST' : 'WAITING');
      assert.equal(analysis.candles[last].closeTime, expected.asOf);
      const touched = phase === 'READY' && touches(analysis.live!, side, level);
      assert.equal(touched, Boolean(expected.touched));
      seen[phase as 'READY']++;
      if (touched) seen.touched++;
      // A ready setup is followed every minute until the price reaches it or it ends.
      binance.now += (phase === 'READY' ? 1 : 4) * 60_000;
    }
  }
  assert.ok(seen.READY > 5 && seen.ALMOST > 5 && seen.WAITING > 5 && seen.touched > 0, JSON.stringify(seen));
});

test('agrees with the original scanner on the coin list and the market filters', async (t) => {
  for (let seed = 1; seed <= 15; seed++) {
    const { reference } = start(t, seed);
    await reference.findCoins();
    const { coins, alt14, btc7 } = reference.state();

    const scan = await scanMarket([...(await fetchRules()).keys()], NOW);
    const picked = pickCoins(scan.coins, 2);
    const type = { volatile: 'Most volatile', spike: 'Volume spike' };
    const ours = picked.map(({ symbol, kind }) => `${type[kind]} ${symbol}`).sort();
    assert.deepEqual(ours, Array.from(coins, (c) => `${c.type} ${c.s}`).sort());
    for (const { s, qv, volr, chg, rng } of coins) {
      const { symbol, volume, volumeRatio, change, swing } = scan.coins.find((c) => c.symbol === s)!;
      assert.deepEqual([symbol, volume, volumeRatio, change, swing], [s, qv, volr, chg, rng]);
    }
    assert.ok(Math.abs(scan.market.alt14 - alt14) < 1e-12);
    assert.equal(scan.market.btc7, btc7);
    for (const side of ['LONG', 'SHORT'] as const) {
      // The original scanner has no filter for a BTC rise.
      const settings = { ...DEFAULT_SETTINGS, btcRiseFilter: false };
      const blocked = blockReason(scan.market, settings, side) !== null;
      assert.equal(blocked, reference.sideBlocked(side === 'LONG' ? 1 : -1) !== '');
    }
    t.mock.restoreAll();
  }
});
