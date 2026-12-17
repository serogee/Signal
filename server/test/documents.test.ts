import assert from 'node:assert/strict';
import { test } from 'node:test';
import { priceRules } from '../src/price.ts';
import { coinView } from '../src/run/documents.ts';
import { DEFAULT_SETTINGS } from '../src/settings.ts';
import { follow, type CoinMemory } from '../src/strategy/follow.ts';
import { analysisOf, at, MINUTE, type Step } from './support/analysis.ts';

const TERMS = { stopLoss: 0.04, takeProfit: 0.08, risk: 0.4 };

/** The coin as the app gets it, after a server that checked every step on time. */
function viewOf(steps: Step[]) {
  let memory: CoinMemory | null = null;
  for (let i = 1; ; i++) {
    const analysis = analysisOf(steps.slice(0, i));
    const context = { bigger: '15m', terms: TERMS, blockReason: () => null, freshFor: 2 * MINUTE } as const;
    const result = follow(memory, analysis, { ...context, now: at(i) + 3000 });
    memory = result.memory;
    if (i < steps.length) continue;
    const checked = { analysis, setup: result.setup, memory };
    return coinView('COINUSDT', 'spike', 1, priceRules('0.050'), DEFAULT_SETTINGS, checked);
  }
}

const WAITING: Step = { fail: 2 };
const FILLED: Step = { low: 99.9 };

test('a trade has its time, and a coin without one has none', () => {
  const waiting = viewOf([WAITING, {}]);
  assert.deepEqual([waiting.status, waiting.openedAt, waiting.tick], ['READY', null, 0.05]);
  const open = viewOf([WAITING, {}, FILLED, {}]);
  assert.deepEqual([open.status, open.side, open.openedAt], ['IN_TRADE', 'SHORT', at(3) - 1]);
});

test('the checks of a trade stay on its side after the line turned', () => {
  const passed = (steps: Step[]) => viewOf(steps).checks.map((c) => c.passed);
  // All four pass for a long now, so they are all against the open short.
  const turned: Step = { color: -1, level: 103 };
  assert.deepEqual(passed([WAITING, {}, FILLED, turned]), [false, false, false, false]);
  assert.deepEqual(passed([WAITING, {}, FILLED, { ...turned, fail: 4 }]), [true, true, true, true]);
  // Without a trade, they follow the line.
  assert.deepEqual(passed([WAITING, turned]), [true, true, true, true]);
});
