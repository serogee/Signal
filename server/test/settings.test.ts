import assert from 'node:assert/strict';
import { test } from 'node:test';
import { DEFAULT_SETTINGS, readSettings } from '../src/settings.ts';

test('missing settings get the defaults', () => {
  assert.deepEqual(readSettings(undefined), DEFAULT_SETTINGS);
  assert.deepEqual(readSettings({}), DEFAULT_SETTINGS);
  const { alerts } = readSettings({ alerts: { almost: false } });
  assert.deepEqual(alerts, { ...DEFAULT_SETTINGS.alerts, almost: false });
});

test('percentages are stored as the app shows them', () => {
  const { stopLoss, takeProfit, risk } = readSettings({ stopLoss: 5, takeProfit: 7.5, risk: 1 });
  assert.deepEqual([stopLoss, takeProfit, risk], [0.05, 0.075, 1]);
});

test('a wrong value is refused and named', () => {
  for (const raw of [
    { enabled: 'yes' },
    { bigger: '4h' },
    { stopLoss: 0 },
    { takeProfit: '8' },
    { risk: -1 },
    { volCoins: 4 },
    { spikeCoins: 3 },
    { altFilter: 'yes' },
    { expiryMinutes: 3 },
    { muted: 'KAIAUSDT' },
  ]) {
    assert.throws(() => readSettings(raw), new RegExp(`The setting ${Object.keys(raw)[0]} has`));
  }
});
