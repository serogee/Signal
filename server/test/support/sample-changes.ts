import type { TestContext } from 'node:test';
import { Watcher, type Changes } from '../../src/run/watcher.ts';
import { ALTCOINS } from '../../src/scan/market.ts';
import { DEFAULT_SETTINGS } from '../../src/settings.ts';
import { FakeBinance } from './fake-binance.ts';

export const SAMPLE_TIME = Date.UTC(2026, 11, 16, 6, 30, 3);

/** Two made-up hours, with everything that was saved joined into one. They are the same in every run. */
export async function sampleChanges(t: TestContext): Promise<Changes> {
  const coins = Array.from({ length: 12 }, (_, i) => `COIN${i}USDT`);
  const binance = new FakeBinance(SAMPLE_TIME, ['BTCUSDT', ...ALTCOINS, ...coins], 3);
  t.mock.method(globalThis, 'fetch', binance.fetch);
  const watcher = new Watcher({ memory: null, scan: null, orders: [], trades: [] });
  const settings = { ...DEFAULT_SETTINGS, altFilter: false, btcFilter: false };
  const inputs = { settings, watchlist: coins.slice(0, 6) };
  const all: Changes[] = [];
  for (let minute = 0; minute <= 120; minute++) {
    binance.now = SAMPLE_TIME + minute * 60_000;
    all.push(await watcher.check(inputs, binance.now));
  }
  t.mock.restoreAll();
  const last = all.at(-1)!;
  return {
    ...last,
    alerts: all.flatMap((c) => c.alerts),
    trades: [...new Map(all.flatMap((c) => c.trades).map((trade) => [trade.id, trade])).values()],
    scan: all[0].scan,
    orders: all.findLast((c) => c.orders)?.orders ?? null,
    results: all.findLast((c) => c.results)!.results,
  };
}
