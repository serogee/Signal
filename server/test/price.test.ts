import assert from 'node:assert/strict';
import { test } from 'node:test';
import { priceRules, roundOrder, roundPrice } from '../src/price.ts';
import { random } from './support/fake-binance.ts';

const TERMS = { stopLoss: 0.04, takeProfit: 0.08 };

test('reads the price step as Binance writes it', () => {
  assert.deepEqual(priceRules('0.0000100'), { tick: 0.00001, decimals: 5 });
  assert.deepEqual(priceRules('0.10'), { tick: 0.1, decimals: 1 });
  assert.deepEqual(priceRules('1'), { tick: 1, decimals: 0 });
  assert.deepEqual(priceRules('10'), { tick: 10, decimals: 0 });
  assert.equal(roundPrice(0.0251749, priceRules('0.00001')), 0.02517);
});

test('rounds the stop toward the entry, as in the approved screens', () => {
  const rules = priceRules('0.00001');
  assert.deepEqual(roundOrder('SHORT', 0.025169, TERMS, rules), {
    ...{ entry: 0.02517, stopLoss: 0.02617, takeProfit: 0.02316 },
  });
  assert.deepEqual(roundOrder('LONG', 0.03342, TERMS, rules), {
    ...{ entry: 0.03342, stopLoss: 0.03209, takeProfit: 0.03609 },
  });
});

test('a stop that is already on a step stays there', () => {
  assert.equal(roundOrder('SHORT', 100, TERMS, priceRules('0.10')).stopLoss, 104);
  assert.equal(roundOrder('LONG', 100, TERMS, priceRules('0.10')).stopLoss, 96);
});

test('rounding never makes the risk bigger than the setting', () => {
  const next = random(7);
  for (let i = 0; i < 5000; i++) {
    const decimals = 1 + Math.floor(next() * 6);
    const rules = priceRules((10 ** -decimals).toFixed(decimals));
    const entry = rules.tick * (50 + next() * 50_000);
    const stopLoss = 0.005 + next() * 0.1;
    const side = next() > 0.5 ? 'LONG' : 'SHORT';
    const prices = roundOrder(side, entry, { stopLoss, takeProfit: 0.08 }, rules);
    const risk = Math.abs(prices.stopLoss / prices.entry - 1);
    assert.ok(risk <= stopLoss + 1e-9, `${side} ${entry} ${stopLoss}`);
    assert.equal(prices.stopLoss, Number(prices.stopLoss.toFixed(decimals)));
  }
});
