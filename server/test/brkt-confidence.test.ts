import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  liveConfidenceFromResult,
  meetsMinConfidence,
  riskMultForTier,
  riskUsdForTier,
  scoreBrktConfidence,
  waitingConfidence,
} from '../src/brkt/confidence.ts';
import { DEFAULT_BRKT_SETTINGS, readBrktSettings } from '../src/brkt/settings.ts';
import { brktResultOf, brktScaledR } from '../src/brkt/trades.ts';

test('pure 4-point confidence maps 0-1/4 to LOW, 2/4 to MED, and 3-4/4 to HIGH with no thin-long cap', () => {
  // 0/4: LONG, weak overshoot (0.2 ATR), SL capped (15%), thin coin ($60M) -> LOW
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
  });
  assert.equal(score0.score, 0);
  assert.equal(score0.pct, 0);
  assert.equal(score0.tier, 'LOW');
  assert.deepEqual(score0.checks, {
    isShort: false,
    decisiveBreak: false,
    slUncapped: false,
    highLiquidity: false,
  });

  // 1/4: LONG, weak overshoot (0.24 ATR), SL uncapped (8.9%), thin coin ($64M) -> LOW
  const score1 = scoreBrktConfidence({
    side: 'LONG',
    barOpen: 1.0,
    barHigh: 1.04,
    barLow: 0.99,
    barClose: 1.0072,
    level: 1.0,
    atr: 0.03,
    atrMult: 3,
    maxSl: 0.12,
    yestQuoteVolume: 64_000_000,
    rank: 3,
  });
  assert.equal(score1.score, 1);
  assert.equal(score1.pct, 25);
  assert.equal(score1.tier, 'LOW');

  // 2/4 thin LONG (decisiveBreak + slUncapped, vol $60M) -> pure MED (no thin-long override)
  const thinLongMed = scoreBrktConfidence({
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
  });
  assert.ok(Math.abs(thinLongMed.inputs.overshootAtr - 0.8) < 1e-12);
  assert.ok(thinLongMed.inputs.rawSlPct < 0.12);
  assert.equal(thinLongMed.score, 2);
  assert.equal(thinLongMed.pct, 50);
  assert.equal(thinLongMed.tier, 'MED');

  // 3/4 liquid LONG (decisiveBreak + slUncapped + highLiquidity $120M) -> HIGH
  const liquidLongHigh = scoreBrktConfidence({
    side: 'LONG',
    barOpen: 1.0,
    barHigh: 1.05,
    barLow: 0.99,
    barClose: 1.0213333333333334,
    level: 1.0,
    atr: 0.02666666666666667,
    atrMult: 3,
    maxSl: 0.12,
    yestQuoteVolume: 120_000_000,
    rank: 1,
  });
  assert.equal(liquidLongHigh.score, 3);
  assert.equal(liquidLongHigh.pct, 75);
  assert.equal(liquidLongHigh.tier, 'HIGH');

  // 3/4 thin SHORT (isShort + decisiveBreak + slUncapped, vol $60M) -> HIGH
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
  });
  assert.equal(thinShortHigh.score, 3);
  assert.equal(thinShortHigh.pct, 75);
  assert.equal(thinShortHigh.tier, 'HIGH');

  // 4/4 liquid SHORT -> HIGH 100%
  const score4 = scoreBrktConfidence({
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
  });
  assert.equal(score4.score, 4);
  assert.equal(score4.pct, 100);
  assert.equal(score4.tier, 'HIGH');
  assert.deepEqual(liveConfidenceFromResult(score4), {
    score: 4,
    tier: 'HIGH',
    pct: 100,
    checks: { isShort: true, decisiveBreak: true, slUncapped: true, highLiquidity: true },
  });
});

test('tier gating, variable R sizing, waiting checks, and backtest parity math match within 1e-12', () => {
  assert.equal(meetsMinConfidence('LOW', 'LOW'), true);
  assert.equal(meetsMinConfidence('LOW', 'MED'), false);
  assert.equal(meetsMinConfidence('MED', 'MED'), true);
  assert.equal(meetsMinConfidence('MED', 'HIGH'), false);
  assert.equal(meetsMinConfidence('HIGH', 'HIGH'), true);

  // Flat default: 1x on every tier
  assert.equal(DEFAULT_BRKT_SETTINGS.minConfidence, 'MED');
  assert.equal(DEFAULT_BRKT_SETTINGS.confidenceSizing, false);
  assert.equal(DEFAULT_BRKT_SETTINGS.maxOpen, 0);
  assert.equal(riskMultForTier('LOW', DEFAULT_BRKT_SETTINGS), 1);
  assert.equal(riskMultForTier('MED', DEFAULT_BRKT_SETTINGS), 1);
  assert.equal(riskMultForTier('HIGH', DEFAULT_BRKT_SETTINGS), 1);
  assert.ok(Math.abs(riskUsdForTier('HIGH', DEFAULT_BRKT_SETTINGS) - 0.6) < 1e-12);

  // Scaled sizing: 0.5x / 1.0x / 1.5x
  const scaled = readBrktSettings({
    minConfidence: 'MED',
    confidenceSizing: true,
    tierMult: { low: 0.5, med: 1.0, high: 1.5 },
  });
  assert.equal(riskMultForTier('LOW', scaled), 0.5);
  assert.equal(riskMultForTier('MED', scaled), 1.0);
  assert.equal(riskMultForTier('HIGH', scaled), 1.5);
  assert.ok(Math.abs(riskUsdForTier('HIGH', scaled) - 0.9) < 1e-12);

  // Scaled net R parity fixture matching backtest costs (0.10% entry, 0.02% TP, 0.10% SL)
  const rawWinR = brktResultOf(true, 0.084, 0.168);
  const expectedRawWinR = (0.168 - 0.0012) / 0.084;
  assert.ok(Math.abs(rawWinR - expectedRawWinR) < 1e-12);
  const scaledWinR = brktScaledR({ r: rawWinR, fundingR: 0.015, riskMult: 1.5 });
  assert.ok(Math.abs(scaledWinR - (expectedRawWinR + 0.015) * 1.5) < 1e-12);

  // Waiting confidence pre-fills SL < maxSl and Vol >= $100M while leaving side and push null
  assert.deepEqual(waitingConfidence(0.084, 0.12, 120_000_000), {
    score: null,
    tier: null,
    pct: null,
    checks: { isShort: null, decisiveBreak: null, slUncapped: true, highLiquidity: true },
  });
  assert.deepEqual(waitingConfidence(0.145, 0.12, 61_000_000), {
    score: null,
    tier: null,
    pct: null,
    checks: { isShort: null, decisiveBreak: null, slUncapped: false, highLiquidity: false },
  });

  // Invalid confidence settings throw clearly
  for (const bad of [
    { minConfidence: 'TOP' },
    { confidenceSizing: 'yes' },
    { tierMult: null },
    { tierMult: [0.5, 1, 1.5] },
    { tierMult: { low: 0 } },
    { tierMult: { low: 0.24 } },
    { tierMult: { high: 3.1 } },
    { tierMult: { extra: 1 } },
  ]) {
    assert.throws(() => readBrktSettings(bad), /The Brkt setting/);
  }
});
