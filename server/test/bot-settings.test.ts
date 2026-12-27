import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { DEFAULT_BRKT_SETTINGS } from '../src/brkt/settings.ts';
import {
  BOT_DEFAULT_SERVER_MAX_RISK_USD,
  DEFAULT_BRKT_BOT_SETTINGS,
  loadRootEnvFile,
  readBotEnvConfig,
  readBrktBotSettings,
  resolveEffectiveBotStrategy,
  writeBrktBotSettings,
} from '../src/bot/settings.ts';

test('readBrktBotSettings returns safe defaults and round-trips through writeBrktBotSettings', () => {
  const defaults = readBrktBotSettings(undefined);
  assert.equal(defaults.enabled, false);
  assert.equal(defaults.mode, 'DEMO');
  assert.equal(defaults.syncStrategy, true);
  assert.equal(defaults.riskMode, 'PCT');
  assert.equal(defaults.riskPct, 1);
  assert.equal(defaults.fixedRiskUsdt, 0.65);
  assert.equal(defaults.leverage, 4);
  assert.equal(defaults.tpOrderType, 'LIMIT');
  assert.equal(defaults.lockOnFailingHealth, true);
  assert.equal(defaults.demoStartingUsdt, 100);
  assert.deepEqual(readBrktBotSettings(writeBrktBotSettings(defaults)), defaults);
});

test('readBrktBotSettings accepts valid custom overrides and rejects invalid fields', () => {
  const custom = readBrktBotSettings({
    enabled: true,
    mode: 'LIVE',
    syncStrategy: false,
    riskMode: 'FIXED',
    riskPct: 2,
    fixedRiskUsdt: 1.5,
    leverage: 5,
    tpOrderType: 'MARKET',
    lockOnFailingHealth: false,
    demoStartingUsdt: 250,
    notifications: {
      enabled: true,
      errors: false,
      filled: true,
      takeProfit: true,
      stopLoss: true,
      skipped: false,
      mutePaperWhileOn: false,
      silentDemo: false,
    },
    custom: {
      atrMult: 3.5,
      rr: 1.5,
      minConfidence: 'HIGH',
      confidenceSizing: true,
      tierMult: { low: 0.5, med: 1, high: 1.5 },
      maxOpen: 5,
      maxPerSide: 0,
      volCoins: 2,
      spikeCoins: 1,
    },
  });
  assert.equal(custom.mode, 'LIVE');
  assert.equal(custom.leverage, 5);
  assert.equal(custom.custom.rr, 1.5);
  assert.equal(custom.custom.maxOpen, 5);
  assert.equal(custom.notifications.errors, false);

  const badInputs: Record<string, unknown>[] = [
    { enabled: 'yes' },
    { mode: 'TESTNET' },
    { riskMode: 'ALL' },
    { riskPct: 3 },
    { fixedRiskUsdt: 0.5 },
    { leverage: 6 },
    { leverage: 0 },
    { tpOrderType: 'IOC' },
    { demoStartingUsdt: 5 },
    { demoStartingUsdt: 200_000 },
    { unknownKey: true },
    { notifications: { bogus: true } },
    { custom: { maxOpen: 6, maxPerSide: 0 } },
    { custom: { maxOpen: 5, maxPerSide: 3 } },
    { custom: { tierMult: { low: 0.1 } } },
    { custom: { volCoins: 4 } },
  ];
  for (const bad of badInputs) {
    assert.throws(() => readBrktBotSettings(bad), `Expected rejection for ${JSON.stringify(bad)}`);
  }
});

test('resolveEffectiveBotStrategy mirrors app Brkt3 when synced and enforces locked filters when unsynced', () => {
  const app = { ...DEFAULT_BRKT_SETTINGS, atrMult: 3, rr: 2, maxOpen: 6 as const, maxPerSide: 3 as const };
  const synced = resolveEffectiveBotStrategy(DEFAULT_BRKT_BOT_SETTINGS, app);
  assert.equal(synced, app);

  const unsynced = resolveEffectiveBotStrategy(
    {
      ...DEFAULT_BRKT_BOT_SETTINGS,
      syncStrategy: false,
      custom: { ...DEFAULT_BRKT_BOT_SETTINGS.custom, atrMult: 3.5, rr: 1.5, maxOpen: 5, maxPerSide: 0 },
    },
    { ...app, enabled: false },
  );
  assert.equal(unsynced.enabled, true);
  assert.equal(unsynced.atrMult, 3.5);
  assert.equal(unsynced.rr, 1.5);
  assert.equal(unsynced.maxOpen, 5);
  assert.equal(unsynced.maxPerSide, 0);
  assert.equal(unsynced.maxSl, 0.12);
  assert.equal(unsynced.altFilter, true);
  assert.equal(unsynced.btcFilter, true);
  assert.equal(unsynced.btcRiseFilter, false);
});

test('readBotEnvConfig separates Mainnet and Demo keys and defaults BOT_MAX_RISK_USD to 10', () => {
  const empty = readBotEnvConfig({});
  assert.equal(empty.mainnetApiKey, null);
  assert.equal(empty.demoApiKey, null);
  assert.equal(empty.maxRiskUsd, BOT_DEFAULT_SERVER_MAX_RISK_USD);

  const partial = readBotEnvConfig({ BINANCE_API_KEY: 'only-key' });
  assert.equal(partial.mainnetApiKey, null);

  const full = readBotEnvConfig({
    BINANCE_API_KEY: 'main-k',
    BINANCE_API_SECRET: 'main-s',
    BINANCE_DEMO_API_KEY: 'demo-k',
    BINANCE_DEMO_API_SECRET: 'demo-s',
    BOT_MAX_RISK_USD: '0',
  });
  assert.equal(full.mainnetApiKey, 'main-k');
  assert.equal(full.demoApiKey, 'demo-k');
  assert.equal(full.maxRiskUsd, 0);

  assert.throws(() => readBotEnvConfig({ BOT_MAX_RISK_USD: '-5' }));
  assert.throws(() => readBotEnvConfig({ BOT_MAX_RISK_USD: 'abc' }));
});

test('loadRootEnvFile loads missing vars from .env without overwriting existing process.env values', () => {
  const dir = mkdtempSync(join(tmpdir(), 'vsignal-env-'));
  const prevA = process.env.TEST_BOT_ENV_A;
  const prevB = process.env.TEST_BOT_ENV_B;
  try {
    assert.equal(loadRootEnvFile(dir), false);
    writeFileSync(join(dir, '.env'), 'TEST_BOT_ENV_A=from_file\nTEST_BOT_ENV_B=from_file\n');
    process.env.TEST_BOT_ENV_A = 'from_shell';
    delete process.env.TEST_BOT_ENV_B;
    assert.equal(loadRootEnvFile(dir), true);
    assert.equal(process.env.TEST_BOT_ENV_A, 'from_shell');
    assert.equal(process.env.TEST_BOT_ENV_B, 'from_file');
  } finally {
    if (prevA === undefined) delete process.env.TEST_BOT_ENV_A;
    else process.env.TEST_BOT_ENV_A = prevA;
    if (prevB === undefined) delete process.env.TEST_BOT_ENV_B;
    else process.env.TEST_BOT_ENV_B = prevB;
    rmSync(dir, { recursive: true, force: true });
  }
});
