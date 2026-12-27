import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  assessLeverageCompatibility,
  BOT_MIN_RISK_FLOOR_USDT,
  buildCompactClientId,
  checkFreshnessAndDrift,
  commonLotStep,
  computeEffectiveRisk,
  isBotClientId,
  sizeBotOrder,
  type DualLotRules,
} from '../src/bot/sizing.ts';

test('computeEffectiveRisk applies tierMult before the 0.65 floor and enforces server cap last', () => {
  const small = computeEffectiveRisk({
    riskMode: 'PCT',
    riskPct: 1,
    fixedRiskUsdt: 0.65,
    realizedBalance: 29,
    tierMult: 1,
    serverMaxRiskUsd: 10,
  });
  assert.equal(small.floored, true);
  assert.equal(small.effectiveRisk, BOT_MIN_RISK_FLOOR_USDT);
  assert.ok(Math.abs(small.effectiveRiskShare - 0.65 / 29) < 1e-9);

  // tierMult applies BEFORE the floor, so 1.25x on $0.40 becomes $0.50 -> floored to $0.65 (not 0.65 * 1.25).
  const tiered = computeEffectiveRisk({
    riskMode: 'PCT',
    riskPct: 1,
    fixedRiskUsdt: 0.65,
    realizedBalance: 40,
    tierMult: 1.25,
    serverMaxRiskUsd: 10,
  });
  assert.equal(tiered.scaledRisk, 0.5);
  assert.equal(tiered.effectiveRisk, 0.65);
  assert.equal(tiered.floored, true);

  // Large wallet capped by BOT_MAX_RISK_USD = 10.
  const capped = computeEffectiveRisk({
    riskMode: 'PCT',
    riskPct: 2,
    fixedRiskUsdt: 0.65,
    realizedBalance: 1000,
    tierMult: 1,
    serverMaxRiskUsd: 10,
  });
  assert.equal(capped.cappedByServer, true);
  assert.equal(capped.effectiveRisk, 10);
});

test('assessLeverageCompatibility uses effectiveRisk / realizedBalance and flags 5x caution and >90% incompatibility', () => {
  const normal = assessLeverageCompatibility({
    effectiveRisk: 1,
    realizedBalance: 100,
    leverage: 4,
    capMode: 'cap3s',
  });
  assert.equal(normal.severity, 'OK');
  assert.equal(Math.round(normal.peakMarginPct), 38);

  const lev5 = assessLeverageCompatibility({
    effectiveRisk: 1,
    realizedBalance: 100,
    leverage: 5,
    capMode: 'cap3s',
  });
  assert.equal(lev5.severity, 'CAUTION_5X');
  assert.equal(Math.round(lev5.peakMarginPct), 30);

  // Small wallet on 0.65 floor at 2x leverage exceeds 90% peak margin even if raw riskPct was 1%.
  const smallIncompatible = assessLeverageCompatibility({
    effectiveRisk: 0.65,
    realizedBalance: 29,
    leverage: 2,
    capMode: 'cap3s',
  });
  assert.equal(smallIncompatible.severity, 'INCOMPATIBLE');
  assert.ok(smallIncompatible.peakMarginPct > 150);
});

test('checkFreshnessAndDrift enforces <= 120s age and SL-relative drift bound', () => {
  const barClose = 1_800_000_000_000;
  // On 2% SL, max drift is 0.15 * 0.02 = 0.30%, so +0.5% must be rejected.
  const tightFail = checkFreshnessAndDrift({
    now: barClose + 5_000,
    barCloseTime: barClose,
    signalPrice: 100,
    livePrice: 100.5,
    slPct: 0.02,
  });
  assert.equal(tightFail.ok, false);
  assert.equal(tightFail.reason, 'PRICE_DRIFT');

  // On 10% SL, max drift caps at 1.0%, so +0.8% passes.
  const widePass = checkFreshnessAndDrift({
    now: barClose + 60_000,
    barCloseTime: barClose,
    signalPrice: 100,
    livePrice: 100.8,
    slPct: 0.1,
  });
  assert.equal(widePass.ok, true);

  // Older than 120s is rejected.
  const stale = checkFreshnessAndDrift({
    now: barClose + 121_000,
    barCloseTime: barClose,
    signalPrice: 100,
    livePrice: 100,
    slPct: 0.1,
  });
  assert.equal(stale.ok, false);
  assert.equal(stale.reason, 'STALE_BAR');
});

test('sizeBotOrder reconciles MARKET_LOT_SIZE + LOT_SIZE, +15% bump, server cap, and margin buffer', () => {
  assert.equal(commonLotStep(1, 0.1), 1);
  assert.equal(commonLotStep(0.2, 0.5), 1);

  const rules: DualLotRules = {
    marketLot: { stepSize: 1, minQty: 1, maxQty: 100_000 },
    limitLot: { stepSize: 0.1, minQty: 0.1, maxQty: 200_000 },
    minNotional: 5,
  };

  // Normal floor fits cleanly above buffered $5.25 minNotional.
  const ok = sizeBotOrder({
    entryPrice: 0.5,
    stopLoss: 0.45, // 10% SL
    effectiveRisk: 1.0,
    serverMaxRiskUsd: 10,
    availableBalance: 50,
    leverage: 4,
    lotRules: rules,
  });
  assert.equal(ok.ok, true);
  if (ok.ok) {
    assert.equal(ok.qty, 20);
    assert.equal(ok.bumped, false);
    assert.ok(Math.abs(ok.plannedRiskUsdt - 1.0) < 1e-9);
  }

  // Ceil bump allowed within +15% AND within serverMaxRiskUsd.
  const bumped = sizeBotOrder({
    entryPrice: 0.5,
    stopLoss: 0.44, // 12% SL -> $0.65 / 0.06 = 10.83 -> floor 10 = $5.00 < $5.25 -> ceil 11 = $5.50, risk $0.66 (+1.5%)
    effectiveRisk: 0.65,
    serverMaxRiskUsd: 10,
    availableBalance: 20,
    leverage: 4,
    lotRules: rules,
  });
  assert.equal(bumped.ok, true);
  if (bumped.ok) {
    assert.equal(bumped.qty, 11);
    assert.equal(bumped.bumped, true);
  }

  // Ceil bump blocked if it exceeds serverMaxRiskUsd (e.g. BTCUSDT $100 minNotional).
  const btcBlocked = sizeBotOrder({
    entryPrice: 100_000,
    stopLoss: 90_000,
    effectiveRisk: 10,
    serverMaxRiskUsd: 10,
    availableBalance: 500,
    leverage: 4,
    lotRules: {
      marketLot: { stepSize: 0.001, minQty: 0.001, maxQty: 100 },
      limitLot: { stepSize: 0.001, minQty: 0.001, maxQty: 100 },
      minNotional: 100,
    },
  });
  assert.equal(btcBlocked.ok, false);
  if (!btcBlocked.ok) assert.equal(btcBlocked.reason, 'MIN_NOTIONAL');

  // Insufficient margin check rejects before order submission.
  const lowMargin = sizeBotOrder({
    entryPrice: 0.5,
    stopLoss: 0.45,
    effectiveRisk: 1.0,
    serverMaxRiskUsd: 10,
    availableBalance: 2.0, // Needs $10 / 4 * 1.05 = $2.625
    leverage: 4,
    lotRules: rules,
  });
  assert.equal(lowMargin.ok, false);
  if (!lowMargin.ok) assert.equal(lowMargin.reason, 'INSUFFICIENT_MARGIN');
});

test('buildCompactClientId stays <= 22 chars even on long Binance symbols and is deterministic', () => {
  const barSec = Math.floor(Date.UTC(2026, 11, 27, 15, 0, 0) / 1000);
  for (const sym of ['BTCUSDT', '1000000MOGUSDT', '1000CHEEMSUSDT', 'FARTCOINUSDT']) {
    for (const kind of ['e', 's', 't'] as const) {
      const id = buildCompactClientId(kind, sym, barSec);
      assert.ok(id.length >= 18 && id.length <= 24, `Unexpected length for ${id}`);
      assert.equal(isBotClientId(id), true);
      assert.equal(isBotClientId(id, kind), true);
      assert.equal(id, buildCompactClientId(kind, sym, barSec));
    }
  }
  assert.notEqual(
    buildCompactClientId('e', '1000000MOGUSDT', barSec),
    buildCompactClientId('e', '1000000PEPEUSDT', barSec),
  );
  assert.equal(isBotClientId('manual_order_1'), false);
});
