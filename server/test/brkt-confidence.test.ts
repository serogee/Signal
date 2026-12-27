import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  encodeBrktChecksMask,
  isRetailTrapped,
  liveConfidenceFromResult,
  meetsBrkt3Confidence,
  meetsMinConfidence,
  riskMultForTier,
  riskUsdForTier,
  scoreBrktConfidence,
  waitingConfidence,
} from '../src/brkt/confidence.ts';
import {
  DEFAULT_BRKT_SETTINGS,
  LOCKED_BRKT3_ALT_FILTER,
  LOCKED_BRKT3_BTC_FILTER,
  LOCKED_BRKT3_BTC_RISE_FILTER,
  LOCKED_BRKT3_MAX_SL,
  migrateLegacyBrktSettings,
  readBrktSettings,
  writeBrktSettings,
} from '../src/brkt/settings.ts';
import { passesContractOiGate, passesTakerFlowGate, rolling24hLevels } from '../src/brkt/strategy.ts';
import { brktResultOf, brktScaledR } from '../src/brkt/trades.ts';

test('pure 5-point Brkt2 confidence maps 0-2/5 to LOW, 3/5 to MED, and 4-5/5 to HIGH with fail-closed L/S', () => {
  // 0/5: LONG, weak overshoot (0.2 ATR), SL capped (15%), thin coin ($60M), missing globAcc (fail-closed) -> LOW
  const score0 = scoreBrktConfidence({
    side: 'LONG',
    barOpen: 1.0,
    barHigh: 1.06,
    barLow: 0.99,
    barClose: 1.01,
    level: 1.0,
    atr: 0.05,
    atrMult: 3,
    maxSl: 0.12,
    yestQuoteVolume: 60_000_000,
    rank: 2,
    globAcc: null,
  });
  assert.equal(score0.score, 0);
  assert.equal(score0.pct, 0);
  assert.equal(score0.tier, 'LOW');
  assert.deepEqual(score0.checks, {
    isShort: false,
    decisiveBreak: false,
    slUncapped: false,
    highLiquidity: false,
    retailTrapped: false,
  });
  assert.equal(encodeBrktChecksMask(score0.checks), 0);

  // 2/5 thin LONG (decisiveBreak + slUncapped, vol $60M, L/S = 1.20 not trapped) -> LOW under 5-point Brkt2!
  const score2Low = scoreBrktConfidence({
    side: 'LONG',
    barOpen: 1.0,
    barHigh: 1.05,
    barLow: 0.99,
    barClose: 1.0213333333333334,
    level: 1.0,
    atr: 0.02666666666666667,
    atrMult: 3,
    maxSl: 0.12,
    yestQuoteVolume: 60_000_000,
    rank: 2,
    globAcc: 1.2,
  });
  assert.equal(score2Low.score, 2);
  assert.equal(score2Low.pct, 40);
  assert.equal(score2Low.tier, 'LOW');

  // 3/5 thin LONG with retailTrapped (L/S = 0.72 < 1.0) -> MED
  const longTrappedMed = scoreBrktConfidence({
    side: 'LONG',
    barOpen: 1.0,
    barHigh: 1.05,
    barLow: 0.99,
    barClose: 1.0213333333333334,
    level: 1.0,
    atr: 0.02666666666666667,
    atrMult: 3,
    maxSl: 0.12,
    yestQuoteVolume: 60_000_000,
    rank: 2,
    globAcc: 0.72,
  });
  assert.equal(longTrappedMed.score, 3);
  assert.equal(longTrappedMed.pct, 60);
  assert.equal(longTrappedMed.tier, 'MED');
  assert.equal(longTrappedMed.checks.retailTrapped, true);
  assert.equal(encodeBrktChecksMask(longTrappedMed.checks), 2 | 4 | 16);

  // 4/5 thin SHORT with retailTrapped (L/S = 1.85 > 1.0) -> HIGH
  const thinShortHigh = scoreBrktConfidence({
    side: 'SHORT',
    barOpen: 1.0,
    barHigh: 1.01,
    barLow: 0.95,
    barClose: 0.9786666666666667,
    level: 1.0,
    atr: 0.02666666666666667,
    atrMult: 3,
    maxSl: 0.12,
    yestQuoteVolume: 60_000_000,
    rank: 1,
    globAcc: 1.85,
  });
  assert.equal(thinShortHigh.score, 4);
  assert.equal(thinShortHigh.pct, 80);
  assert.equal(thinShortHigh.tier, 'HIGH');
  assert.equal(encodeBrktChecksMask(thinShortHigh.checks), 1 | 2 | 4 | 16);

  // 5/5 liquid SHORT with retailTrapped -> HIGH 100%
  const score5 = scoreBrktConfidence({
    side: 'SHORT',
    barOpen: 1.0,
    barHigh: 1.01,
    barLow: 0.95,
    barClose: 0.9786666666666667,
    level: 1.0,
    atr: 0.02666666666666667,
    atrMult: 3,
    maxSl: 0.12,
    yestQuoteVolume: 250_000_000,
    rank: 1,
    globAcc: 2.1,
  });
  assert.equal(score5.score, 5);
  assert.equal(score5.pct, 100);
  assert.equal(score5.tier, 'HIGH');
  assert.equal(encodeBrktChecksMask(score5.checks), 31);
  assert.deepEqual(liveConfidenceFromResult(score5), {
    score: 5,
    tier: 'HIGH',
    pct: 100,
    checks: {
      isShort: true,
      decisiveBreak: true,
      slUncapped: true,
      highLiquidity: true,
      retailTrapped: true,
    },
  });

  // Strict threshold boundary (1.0 is false on both sides; invalid/missing fails closed).
  assert.equal(isRetailTrapped('SHORT', 1.0), false);
  assert.equal(isRetailTrapped('LONG', 1.0), false);
  assert.equal(isRetailTrapped('SHORT', 1.0001), true);
  assert.equal(isRetailTrapped('LONG', 0.9999), true);
  assert.equal(isRetailTrapped('LONG', 0), false);
  assert.equal(isRetailTrapped('LONG', -0.5), false);
  assert.equal(isRetailTrapped('SHORT', Number.NaN), false);
  assert.equal(isRetailTrapped('SHORT', undefined), false);
});

test('Brkt3 defaults (3L+3S, 0.5/0.75/1.25), legacy migration, waiting checks, and sizing math match spec', () => {
  assert.equal(meetsMinConfidence('LOW', 'LOW'), true);
  assert.equal(meetsMinConfidence('LOW', 'MED'), false);
  assert.equal(meetsMinConfidence('MED', 'MED'), true);
  assert.equal(meetsMinConfidence('MED', 'HIGH'), false);
  assert.equal(meetsMinConfidence('HIGH', 'HIGH'), true);

  // Flat default: 1x on every tier, 3L+3S (maxOpen 6, maxPerSide 3)
  assert.equal(DEFAULT_BRKT_SETTINGS.minConfidence, 'MED');
  assert.equal(DEFAULT_BRKT_SETTINGS.confidenceSizing, false);
  assert.equal(DEFAULT_BRKT_SETTINGS.maxOpen, 6);
  assert.equal(DEFAULT_BRKT_SETTINGS.maxPerSide, 3);
  assert.deepEqual(DEFAULT_BRKT_SETTINGS.tierMult, { low: 0.5, med: 0.75, high: 1.25 });
  assert.equal(riskMultForTier('LOW', DEFAULT_BRKT_SETTINGS), 1);
  assert.equal(riskMultForTier('MED', DEFAULT_BRKT_SETTINGS), 1);
  assert.equal(riskMultForTier('HIGH', DEFAULT_BRKT_SETTINGS), 1);
  assert.ok(Math.abs(riskUsdForTier('HIGH', DEFAULT_BRKT_SETTINGS) - 0.65) < 1e-12);

  // Scaled sizing: 0.5x / 0.75x / 1.25x
  const scaled = readBrktSettings({ confidenceSizing: true });
  assert.equal(riskMultForTier('LOW', scaled), 0.5);
  assert.equal(riskMultForTier('MED', scaled), 0.75);
  assert.equal(riskMultForTier('HIGH', scaled), 1.25);
  assert.ok(Math.abs(riskUsdForTier('HIGH', scaled) - 0.8125) < 1e-12);

  // One-time legacy settings migration only upgrades v0.4.x defaults while preserving user customizations.
  const legacy = readBrktSettings({
    maxOpen: 0,
    risk: 1.2,
    tierMult: { low: 0.5, med: 1.0, high: 1.5 },
  });
  const migrated = migrateLegacyBrktSettings(legacy);
  assert.ok(migrated);
  assert.equal(migrated.maxOpen, 6);
  assert.equal(migrated.maxPerSide, 3);
  assert.equal(migrated.risk, 1.2);
  assert.deepEqual(migrated.tierMult, { low: 0.5, med: 0.75, high: 1.25 });
  assert.equal(migrateLegacyBrktSettings(migrated), null);
  assert.deepEqual(readBrktSettings(writeBrktSettings(migrated)), migrated);

  // Custom maxOpen: 3 and custom tierMult stay untouched.
  const custom = readBrktSettings({ maxOpen: 3, tierMult: { low: 0.5, med: 0.9, high: 1.4 } });
  assert.equal(migrateLegacyBrktSettings(custom), null);

  // Legacy Firestore parity-breaking settings are silently coerced to locked Brkt3 invariants without throwing.
  const coerced = readBrktSettings({
    maxSl: 8,
    altFilter: false,
    btcFilter: false,
    btcRiseFilter: true,
  });
  assert.equal(coerced.maxSl, LOCKED_BRKT3_MAX_SL);
  assert.equal(coerced.altFilter, LOCKED_BRKT3_ALT_FILTER);
  assert.equal(coerced.btcFilter, LOCKED_BRKT3_BTC_FILTER);
  assert.equal(coerced.btcRiseFilter, LOCKED_BRKT3_BTC_RISE_FILTER);
  const written = writeBrktSettings({
    ...coerced,
    maxSl: 0.08,
    altFilter: false,
    btcFilter: false,
    btcRiseFilter: true,
  });
  assert.deepEqual(
    [written.maxSl, written.altFilter, written.btcFilter, written.btcRiseFilter],
    [12, true, true, false],
  );

  // Brkt3 Rule C confidence gate: score 3 requires retailTrapped under MED+; score >= 4 always passes.
  const score3NoTrap = {
    score: 3 as const,
    checks: {
      isShort: true,
      decisiveBreak: true,
      slUncapped: true,
      highLiquidity: false,
      retailTrapped: false,
    },
  };
  const score3Trap = {
    score: 3 as const,
    checks: { ...score3NoTrap.checks, decisiveBreak: false, retailTrapped: true },
  };
  const score4NoTrap = {
    score: 4 as const,
    checks: { ...score3NoTrap.checks, highLiquidity: true, retailTrapped: false },
  };
  assert.equal(meetsBrkt3Confidence(score3NoTrap, 'MED'), false);
  assert.equal(meetsBrkt3Confidence(score3NoTrap, 'LOW'), true);
  assert.equal(meetsBrkt3Confidence(score3Trap, 'MED'), true);
  assert.equal(meetsBrkt3Confidence(score3Trap, 'HIGH'), false);
  assert.equal(meetsBrkt3Confidence(score4NoTrap, 'MED'), true);
  assert.equal(meetsBrkt3Confidence(score4NoTrap, 'HIGH'), true);

  // Brkt3 Contract OI 12h >= -5% gate (fail-closed)
  assert.deepEqual(passesContractOiGate(95, 100), { passed: true, oiChange12h: -0.05 });
  assert.equal(passesContractOiGate(94.9, 100).passed, false);
  assert.deepEqual(passesContractOiGate(null, 100), { passed: false, oiChange12h: null });
  assert.deepEqual(passesContractOiGate(100, 0), { passed: false, oiChange12h: null });

  // Brkt3 Taker 52% directional flow gate (fail-closed)
  assert.equal(passesTakerFlowGate('LONG', { quoteVolume: 100, takerBuyQuoteVolume: 52 }).passed, true);
  assert.equal(passesTakerFlowGate('LONG', { quoteVolume: 100, takerBuyQuoteVolume: 51.9 }).passed, false);
  assert.equal(passesTakerFlowGate('SHORT', { quoteVolume: 100, takerBuyQuoteVolume: 48 }).passed, true);
  assert.equal(passesTakerFlowGate('SHORT', { quoteVolume: 100, takerBuyQuoteVolume: 48.1 }).passed, false);
  assert.deepEqual(passesTakerFlowGate('LONG', { quoteVolume: 100 }), {
    passed: false,
    takerBuyRatio: null,
  });

  // Rolling 24h levels exclude bar [index]
  const r24Bars = Array.from({ length: 25 }, (_, i) => ({
    high: i === 24 ? 999 : 10 + i * 0.1,
    low: i === 24 ? 1 : 9 - i * 0.05,
  }));
  assert.equal(rolling24hLevels(r24Bars, 23), null);
  const lvl = rolling24hLevels(r24Bars, 24);
  assert.ok(lvl);
  assert.ok(Math.abs(lvl.high - 12.3) < 1e-12);
  assert.ok(Math.abs(lvl.low - (9 - 23 * 0.05)) < 1e-12);

  // Scaled net R parity fixture matching backtest costs
  const rawWinR = brktResultOf(true, 0.084, 0.168);
  const expectedRawWinR = (0.168 - 0.0012) / 0.084;
  assert.ok(Math.abs(rawWinR - expectedRawWinR) < 1e-12);
  const scaledWinR = brktScaledR({ r: rawWinR, fundingR: 0.015, riskMult: 1.25 });
  assert.ok(Math.abs(scaledWinR - (expectedRawWinR + 0.015) * 1.25) < 1e-12);

  // Waiting confidence pre-fills SL < maxSl and Vol >= $100M while leaving side, push, and retailTrapped null.
  assert.deepEqual(waitingConfidence(0.084, 0.12, 120_000_000), {
    score: null,
    tier: null,
    pct: null,
    checks: {
      isShort: null,
      decisiveBreak: null,
      slUncapped: true,
      highLiquidity: true,
      retailTrapped: null,
    },
  });
  assert.deepEqual(waitingConfidence(0.145, 0.12, 61_000_000), {
    score: null,
    tier: null,
    pct: null,
    checks: {
      isShort: null,
      decisiveBreak: null,
      slUncapped: false,
      highLiquidity: false,
      retailTrapped: null,
    },
  });

  // Invalid confidence settings throw clearly
  for (const bad of [
    { minConfidence: 'TOP' },
    { confidenceSizing: 'yes' },
    { tierMult: null },
    { tierMult: [0.5, 0.75, 1.25] },
    { tierMult: { low: 0 } },
    { tierMult: { low: 0.24 } },
    { tierMult: { high: 3.1 } },
    { tierMult: { extra: 1 } },
  ]) {
    assert.throws(() => readBrktSettings(bad), /The Brkt setting/);
  }
});
