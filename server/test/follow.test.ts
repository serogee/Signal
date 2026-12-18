import assert from 'node:assert/strict';
import { test } from 'node:test';
import { dropOrder, follow, outcome } from '../src/strategy/follow.ts';
import type { CoinEvent, CoinMemory, Context, Trade } from '../src/strategy/follow.ts';
import { chartInputsAt } from '../src/strategy/signal-inputs.ts';
import { analysisOf, at, MINUTE, type Step } from './support/analysis.ts';

const TERMS = { stopLoss: 0.04, takeProfit: 0.08, risk: 0.4 };
const READY: Step = {};
const WAITING: Step = { fail: 2 };
const ALMOST: Step = { fail: 1 };

const contextAt = (now: number, change: Partial<Context> = {}): Context => ({
  now,
  bigger: '15m',
  terms: TERMS,
  blockReason: () => null,
  freshFor: 2 * MINUTE,
  ...change,
});

/** Three seconds after the last step closed, which is when the server checks. */
const onTime = (steps: Step[]): number => at(steps.length) + 3000;

const types = (events: CoinEvent[]): string[] => events.map((e) => e.type);

/** Checks every step on time, as a server that never stops, and collects the events. */
function live(steps: Step[], change: Partial<Context> = {}): { memory: CoinMemory; events: CoinEvent[] } {
  let memory: CoinMemory | null = follow(null, analysisOf([WAITING]), contextAt(at(1))).memory;
  const events: CoinEvent[] = [];
  for (let i = 2; i <= steps.length + 1; i++) {
    const soFar = [WAITING, ...steps].slice(0, i);
    const result = follow(memory, analysisOf(soFar), contextAt(onTime(soFar), change));
    memory = result.memory;
    events.push(...result.events);
  }
  return { memory: memory!, events };
}

test('a ready setup places one order, and small moves stay quiet', () => {
  const { events, memory } = live([READY, { level: 100.04 }, { level: 100.2 }]);
  assert.deepEqual(types(events), ['ORDERED', 'PLACE', 'MOVE']);
  const move = events[2] as Extract<CoinEvent, { type: 'MOVE' }>;
  assert.deepEqual([move.from, move.entry], [100, 100.2]);
  assert.equal(memory.order?.level, 100.2);
});

test('small moves add up until one alert is due', () => {
  const { events } = live([READY, { level: 100.03 }, { level: 100.06 }]);
  assert.deepEqual(types(events), ['ORDERED', 'PLACE', 'MOVE']);
});

test('a lost check removes the order and says which check', () => {
  const { events, memory } = live([READY, ALMOST]);
  assert.deepEqual(types(events), ['ORDERED', 'PLACE', 'REMOVE']);
  const { reason } = events[2] as Extract<CoinEvent, { type: 'REMOVE' }>;
  assert.deepEqual(reason, { kind: 'CHECK', check: { name: 'biggerMacd', passed: false, up: true } });
  assert.equal(memory.almost, 'SHORT', 'no Almost ready alert right after a Remove');
});

test('a flip removes the order and places one on the other side', () => {
  const { events } = live([READY, { color: -1, level: 103 }]);
  assert.deepEqual(types(events), ['ORDERED', 'PLACE', 'REMOVE', 'ORDERED', 'PLACE']);
  assert.equal((events[2] as Extract<CoinEvent, { type: 'REMOVE' }>).reason.kind, 'FLIPPED');
  assert.equal((events[4] as Extract<CoinEvent, { type: 'PLACE' }>).side, 'LONG');
});

test('a market filter removes the order and stops new ones', () => {
  const first = live([READY]).memory;
  const steps = [WAITING, READY, READY];
  const context = contextAt(onTime(steps), { blockReason: () => 'BTC fell 6% in 7 days' });
  const { events, setup } = follow(first, analysisOf(steps), context);
  assert.equal(setup.phase, 'BLOCKED');
  const [removed] = events as Extract<CoinEvent, { type: 'REMOVE' }>[];
  assert.deepEqual(removed.reason, { kind: 'BLOCKED', text: 'BTC fell 6% in 7 days' });
});

test('Almost ready comes once, only near the entry, and not again after a short loss', () => {
  assert.deepEqual(types(live([ALMOST, ALMOST]).events), ['ALMOST']);
  assert.deepEqual(types(live([{ fail: 1, close: 103 }]).events), []);
  assert.deepEqual(types(live([ALMOST, READY]).events), ['ALMOST', 'ORDERED', 'PLACE']);
});

test('the forming candle triggers the order at once', () => {
  const { memory } = live([READY]);
  const steps = [WAITING, READY];
  const { events, memory: after } = follow(
    memory,
    analysisOf(steps, { open: 101, low: 99.9 }),
    contextAt(onTime(steps)),
  );
  assert.deepEqual(types(events), ['TRIGGERED']);
  assert.deepEqual([after.order, after.trade?.entry, after.trade?.stopLoss], [null, 100, 104]);
});

test('a candle is compared with the level from before it, not with its own new level', () => {
  // It touched 100.5, but the order was still at 100.
  const { events } = live([READY, { low: 100.4, level: 100.5 }]);
  assert.deepEqual(types(events), ['ORDERED', 'PLACE', 'MOVE']);
});

test('a candle that opens past the order fills at its open', () => {
  const { memory } = live([READY, { open: 98, close: 98 }]);
  assert.equal(memory.trade?.entry, 98);
  assert.equal(memory.trade?.takeProfit, 98 * 0.92);
});

test('a target in the entry candle does not count, but a close past the stop does', () => {
  const won = live([READY, { open: 101, low: 80, high: 101, close: 99 }]);
  assert.deepEqual(types(won.events), ['ORDERED', 'PLACE', 'TRIGGERED']);
  assert.ok(won.memory.trade);
  const spike = live([READY, { open: 101, low: 99, high: 110, close: 101 }]);
  assert.ok(spike.memory.trade, 'the high may be from before the fill');
  const lost = live([READY, { open: 101, low: 99, high: 110, close: 105, fail: 2 }]);
  assert.deepEqual(types(lost.events), ['ORDERED', 'PLACE', 'TRIGGERED', 'CLOSED']);
  assert.equal((lost.events[3] as Extract<CoinEvent, { type: 'CLOSED' }>).won, false);
});

test('a trade ends at the target or the stop, and both in one candle count as a loss', () => {
  const trade: Trade = {
    ...{ side: 'SHORT', entry: 100, stopLoss: 104, takeProfit: 92, candle: at(0), openedAt: at(0) },
    ...{ terms: TERMS, bigger: '15m', crossTimeFrame: '15m' },
    ...{ hoursSinceCross: 1, hoursSinceNear1pct: 0.5 },
  };
  const result = (step: Step, side: Partial<Trade> = {}) =>
    outcome({ ...trade, ...side }, analysisOf([WAITING, step]).candles.at(-1)!);
  assert.equal(result({ low: 92, high: 100, close: 95 }), 'WON');
  assert.equal(result({ low: 95, high: 104, close: 100 }), 'LOST');
  assert.equal(result({ low: 90, high: 105, close: 100 }), 'LOST');
  assert.equal(result({ low: 93, high: 103, close: 100 }), null);
  const long = { side: 'LONG', stopLoss: 96, takeProfit: 108 } as const;
  assert.equal(result({ low: 97, high: 108, close: 100 }, long), 'WON');
  assert.equal(result({ low: 96, high: 100, close: 100 }, long), 'LOST');
});

test('a trade keeps the chart inputs of its order', () => {
  const { memory } = live([READY, { low: 99 }]);
  const a = analysisOf([WAITING, READY]);
  assert.deepEqual(memory.trade?.chart, chartInputsAt(a, a.candles.length - 1, memory.trade!.side));
});

test('a coin with a trade gets no new order until the trade ends', () => {
  const open = live([READY, { low: 99 }, READY, READY]);
  assert.deepEqual(types(open.events), ['ORDERED', 'PLACE', 'TRIGGERED']);
  const { events } = live([READY, { low: 99 }, { low: 91 }]);
  assert.deepEqual(types(events), ['ORDERED', 'PLACE', 'TRIGGERED', 'CLOSED', 'ORDERED', 'PLACE']);
});

test('after a pause the result is the same as without one', () => {
  const steps = [READY, { level: 100.2 }, { low: 99, level: 100.2 }, READY, { low: 91 }, WAITING, WAITING];
  const followed = live(steps);
  const first = live([]).memory;
  const all = [WAITING, ...steps];
  const late = follow(first, analysisOf(all), contextAt(onTime(all)));
  assert.deepEqual(late.memory.trade, followed.memory.trade);
  const closed = (events: CoinEvent[]) => events.filter((e) => e.type === 'CLOSED');
  assert.deepEqual(closed(late.events), closed(followed.events));
  assert.equal(closed(late.events).length, 1);
});

test('after a pause, old orders are not announced', () => {
  const first = live([]).memory;
  const gone = [WAITING, READY, READY, WAITING, WAITING, WAITING, WAITING];
  const missed = follow(first, analysisOf(gone), contextAt(onTime(gone)));
  assert.deepEqual(types(missed.events), ['ORDERED']);

  // It was filled while the server was off, and nobody was told to place it.
  const filled = [WAITING, READY, { low: 99 }, WAITING, WAITING, WAITING, WAITING];
  assert.deepEqual(types(follow(first, analysisOf(filled), contextAt(onTime(filled))).events), ['ORDERED']);

  // It is still waiting, so it is announced now.
  const waiting = [WAITING, READY, READY, READY, READY, READY];
  const late = follow(first, analysisOf(waiting), contextAt(onTime(waiting)));
  assert.deepEqual(types(late.events), ['ORDERED', 'PLACE']);
});

test('after a pause, the fill of an announced order is still reported', () => {
  const first = live([READY]).memory;
  const steps = [WAITING, READY, READY, { low: 99 }, WAITING, WAITING, WAITING];
  const { events } = follow(first, analysisOf(steps), contextAt(onTime(steps)));
  assert.deepEqual(types(events), ['TRIGGERED']);
});

test('an order keeps its terms when the settings change', () => {
  const first = live([READY]).memory;
  const steps = [WAITING, READY, { level: 100.2 }];
  const terms = { stopLoss: 0.05, takeProfit: 0.1, risk: 1 };
  const { events, memory } = follow(first, analysisOf(steps), contextAt(onTime(steps), { terms }));
  assert.deepEqual(memory.order?.terms, TERMS);
  assert.deepEqual((events[0] as Extract<CoinEvent, { type: 'MOVE' }>).terms, TERMS);
});

test('a late first check does not count a touch from before the order existed', () => {
  const steps = [READY];
  const analysis = analysisOf(steps, { low: 99, close: 101 });
  const late = follow(null, analysis, contextAt(at(1) + 40_000));
  assert.deepEqual(types(late.events), ['ORDERED', 'PLACE']);
  // A check that runs on time saw the touch happen after the order was due. The scanner reports it as well.
  const onTimeCheck = follow(null, analysis, contextAt(at(1) + 3000));
  assert.deepEqual(types(onTimeCheck.events), ['ORDERED', 'TRIGGERED']);
});

test('only an announced order needs a Remove alert', () => {
  const { memory } = live([READY]);
  const unannounced = { ...memory, order: { ...memory.order!, announced: null } };
  assert.deepEqual(dropOrder(unannounced, 0, { kind: 'LEFT_LIST' }), []);
  assert.deepEqual(types(dropOrder(memory, 0, { kind: 'LEFT_LIST' })), ['REMOVE']);
  assert.equal(memory.order, null);
});
