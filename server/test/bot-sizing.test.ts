import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  assessLeverageCompatibility,
  BOT_MIN_RISK_FLOOR_USDT,
  buildCompactClientId,
  checkFreshnessAndDrift,
  commonLotStep,
  computeEffectiveRisk,
  computeFokLimitPrice,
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

test('computeFokLimitPrice rounds strictly inward to tick and fails closed on invalid bounds', () => {
  // 12% SL -> 1.00% cap. LONG rounds inward via floor; SHORT rounds inward via ceil.
  assert.equal(
    computeFokLimitPrice({
      side: 'LONG',
      signalPrice: 1.003,
      stopLoss: 0.88,
      slPct: 0.12,
      tick: 0.005,
      decimals: 3,
    }),
    1.01, // 1.003 * 1.01 = 1.01303 -> floor to 0.005 = 1.010 (never exceeds 1.00%)
  );
  assert.equal(
    computeFokLimitPrice({
      side: 'SHORT',
      signalPrice: 1.003,
      stopLoss: 1.12,
      slPct: 0.12,
      tick: 0.005,
      decimals: 3,
    }),
    0.995, // 1.003 * 0.99 = 0.99297 -> ceil to 0.005 = 0.995 (never exceeds 1.00%)
  );

  // 2% SL -> 0.15 * 0.02 = 0.30% cap.
  assert.equal(
    computeFokLimitPrice({
      side: 'LONG',
      signalPrice: 100,
      stopLoss: 98,
      slPct: 0.02,
      tick: 0.1,
      decimals: 1,
    }),
    100.3,
  );
  assert.equal(
    computeFokLimitPrice({
      side: 'SHORT',
      signalPrice: 100,
      stopLoss: 102,
      slPct: 0.02,
      tick: 0.1,
      decimals: 1,
    }),
    99.7,
  );

  // Coarse tick on sub-cent perp with 2% SL snaps strictly inward to signalPrice.
  assert.equal(
    computeFokLimitPrice({
      side: 'LONG',
      signalPrice: 0.0025,
      stopLoss: 0.00245,
      slPct: 0.02,
      tick: 0.00001,
      decimals: 5,
    }),
    0.0025,
  );

  // Fail-closed guards: non-positive tick, inverted stopLoss, NaN.
  assert.equal(
    computeFokLimitPrice({ side: 'LONG', signalPrice: 10, stopLoss: 9, slPct: 0.1, tick: 0, decimals: 2 }),
    null,
  );
  assert.equal(
    computeFokLimitPrice({
      side: 'LONG',
      signalPrice: 10,
      stopLoss: 10.5,
      slPct: 0.1,
      tick: 0.01,
      decimals: 2,
    }),
    null,
  );
  assert.equal(
    computeFokLimitPrice({
      side: 'SHORT',
      signalPrice: 10,
      stopLoss: 9.5,
      slPct: 0.1,
      tick: 0.01,
      decimals: 2,
    }),
    null,
  );
  assert.equal(
    computeFokLimitPrice({
      side: 'LONG',
      signalPrice: NaN,
      stopLoss: 9,
      slPct: 0.1,
      tick: 0.01,
      decimals: 2,
    }),
    null,
  );
});

test('sizeBotOrder validates limitPrice fail-closed and applies SHORT notional and LONG margin guards', () => {
  const rules: DualLotRules = {
    marketLot: { stepSize: 1, minQty: 1, maxQty: 100_000 },
    limitLot: { stepSize: 1, minQty: 1, maxQty: 100_000 },
    minNotional: 5,
  };

  // Fail-closed on invalid limitPrice (0 / NaN).
  for (const bad of [0, -1, NaN, Infinity]) {
    const res = sizeBotOrder({
      entryPrice: 1,
      stopLoss: 0.9,
      effectiveRisk: 1,
      serverMaxRiskUsd: 10,
      availableBalance: 50,
      leverage: 4,
      lotRules: rules,
      limitPrice: bad,
    });
    assert.equal(res.ok, false);
    if (!res.ok) assert.equal(res.reason, 'INVALID_PRICE');
  }

  // SHORT with lower limitPrice: qty=10 at entry=0.526 ($5.26 >= $5.25) drops to $5.20 at limit=0.520 (< $5.25) -> bumps to 11.
  const shortGuard = sizeBotOrder({
    entryPrice: 0.526,
    stopLoss: 0.588, // stopDist = 0.062 -> rawQty = 0.65 / 0.062 = 10.48 -> floor 10
    effectiveRisk: 0.65,
    serverMaxRiskUsd: 10,
    availableBalance: 20,
    leverage: 4,
    lotRules: rules,
    limitPrice: 0.52,
  });
  assert.equal(shortGuard.ok, true);
  if (shortGuard.ok) {
    assert.equal(shortGuard.qty, 11, 'SHORT bumps qty so qty * limitPrice meets minNotional');
    assert.equal(shortGuard.bumped, true);
    assert.ok(
      Math.abs(shortGuard.notional - 11 * 0.526) < 1e-9,
      'returned notional stays anchored to entryPrice',
    );
  }

  // LONG with higher limitPrice: margin is checked against limitPrice (higher than entryPrice).
  // qty=10, entry=1.00, limit=1.01, lev=4 -> entry margin*1.05 = 2.625, limit margin*1.05 = 2.65125.
  const longMargin = sizeBotOrder({
    entryPrice: 1.0,
    stopLoss: 0.9,
    effectiveRisk: 1.0,
    serverMaxRiskUsd: 10,
    availableBalance: 2.64,
    leverage: 4,
    lotRules: rules,
    limitPrice: 1.01,
  });
  assert.equal(longMargin.ok, false);
  if (!longMargin.ok) assert.equal(longMargin.reason, 'INSUFFICIENT_MARGIN');
});
