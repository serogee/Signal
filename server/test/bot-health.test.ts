import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  CUSTOM_PRESET_FALLBACK_MAX_DD,
  evaluateBlowupLock,
  evaluateBotHealthLock,
  evaluateHealthStream,
  normalCdf,
  resolveBotHealthBaseline,
  wilson95,
  type BlowupTradeSample,
  type HealthTradeSample,
} from '../src/bot/health.ts';

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const BASE_TIME = Date.UTC(2027, 0, 10, 0, 0, 0);

test('normalCdf and wilson95 match StrategyHealth.kt reference values', () => {
  assert.ok(Math.abs(normalCdf(0) - 0.5) < 1e-6);
  assert.ok(Math.abs(normalCdf(-1.96) - 0.0249979) < 1e-5);
  assert.ok(Math.abs(normalCdf(2.3263) - 0.99) < 1e-4);
  const w = wilson95(45, 100);
  assert.ok(w.low > 0.35 && w.low < 0.36);
  assert.ok(w.high > 0.54 && w.high < 0.55);
});

test('evaluateHealthStream triggers ddFail regardless of trade count and skips statFail on custom presets', () => {
  const stdBaseline = resolveBotHealthBaseline({
    atrMult: 3,
    rr: 2,
    capMode: 'cap3s',
    minConfidence: 'MED',
    volCoins: 3,
    spikeCoins: 0,
  });
  assert.equal(stdBaseline.hasWrBaseline, true);
  assert.equal(stdBaseline.maxDd, 14.46);

  // 22 consecutive -1R losses (< 30 trades) still trips ddFail (>= 1.5 * 14.46 = 21.69R).
  const crash: HealthTradeSample[] = Array.from({ length: 22 }, (_, i) => ({
    closedAt: BASE_TIME + i * HOUR,
    won: false,
    netR: -1,
    fundingR: 0,
  }));
  const crashEval = evaluateHealthStream(crash, stdBaseline);
  assert.equal(crashEval.status, 'FAILING');
  assert.equal(crashEval.ddFail, true);

  // Higher-R:R standard presets (2.25R, 2.5R, 3R) resolve exact 5y baselines with exact break-even.
  const rr225 = resolveBotHealthBaseline({
    atrMult: 3,
    rr: 2.25,
    capMode: 'cap3s',
    minConfidence: 'MED',
    volCoins: 3,
    spikeCoins: 0,
  });
  assert.equal(rr225.hasWrBaseline, true);
  assert.equal(rr225.wins, 377);
  assert.equal(rr225.trades, 879);
  assert.equal(rr225.maxDd, 16.37);

  const rr25 = resolveBotHealthBaseline({
    atrMult: 3,
    rr: 2.5,
    capMode: 'cap3s',
    minConfidence: 'MED',
    volCoins: 3,
    spikeCoins: 0,
  });
  assert.equal(rr25.hasWrBaseline, true);
  assert.equal(rr25.wins, 338);
  assert.equal(rr25.trades, 844);
  assert.equal(rr25.maxDd, 16.35);

  const rr3 = resolveBotHealthBaseline({
    atrMult: 3,
    rr: 3,
    capMode: 'cap3s',
    minConfidence: 'MED',
    volCoins: 3,
    spikeCoins: 0,
  });
  assert.equal(rr3.hasWrBaseline, true);
  assert.equal(rr3.wins, 280);
  assert.equal(rr3.trades, 779);
  assert.equal(rr3.maxDd, 16.42);
  assert.ok(Math.abs(rr3.breakEven - 0.254491) < 1e-4);

  // Custom preset (rr=4) has no WR baseline: skips statFail even with 100 low-WR trades, still tracks DD.
  const customBaseline = resolveBotHealthBaseline({
    atrMult: 3,
    rr: 4,
    capMode: 'cap3s',
    minConfidence: 'MED',
    volCoins: 3,
    spikeCoins: 0,
  });
  assert.equal(customBaseline.hasWrBaseline, false);
  assert.equal(customBaseline.maxDd, CUSTOM_PRESET_FALLBACK_MAX_DD);

  // 20% WR on 4R is breakeven (~0R net, small DD), so it must NOT trigger statFail on a custom preset.
  const customTrades: HealthTradeSample[] = Array.from({ length: 100 }, (_, i) => {
    const won = i % 5 === 0;
    return { closedAt: BASE_TIME + i * HOUR, won, netR: won ? 4 : -1, fundingR: 0 };
  });
  const customEval = evaluateHealthStream(customTrades, customBaseline);
  assert.equal(customEval.statFail, false);
  assert.equal(customEval.status, 'NORMAL');
});

test('evaluateBotHealthLock checks Bot OR synced Paper and respects unlock watermarks', () => {
  const baseline = resolveBotHealthBaseline({
    atrMult: 3,
    rr: 2,
    capMode: 'cap3s',
    minConfidence: 'MED',
    volCoins: 3,
    spikeCoins: 0,
  });
  const badPaper: HealthTradeSample[] = Array.from({ length: 22 }, (_, i) => ({
    closedAt: BASE_TIME + i * HOUR,
    won: false,
    netR: -1,
    fundingR: 0,
  }));

  // Synced = true -> Paper failing locks the bot even when Bot has 0 trades.
  const locked = evaluateBotHealthLock({
    lockEnabled: true,
    syncStrategy: true,
    botTrades: [],
    paperForwardTrades: badPaper,
    baseline,
  });
  assert.equal(locked.shouldLock, true);
  assert.equal(locked.triggerSource, 'PAPER');

  // After explicit unlock with dismissedPaperTrades = 22, same 22 trades do NOT re-lock immediately.
  const unlocked = evaluateBotHealthLock({
    lockEnabled: true,
    syncStrategy: true,
    botTrades: [],
    paperForwardTrades: badPaper,
    baseline,
    dismissedPaperTrades: 22,
  });
  assert.equal(unlocked.shouldLock, false);

  // Unsynced -> Paper failing does NOT lock a custom-preset bot.
  const unsynced = evaluateBotHealthLock({
    lockEnabled: true,
    syncStrategy: false,
    botTrades: [],
    paperForwardTrades: badPaper,
    baseline,
  });
  assert.equal(unsynced.shouldLock, false);

  // Timestamp watermarks survive 365-day expiration where array length stays unchanged or shrinks.
  const lastPaperClose = badPaper[badPaper.length - 1].closedAt;
  const dismissedByTime = evaluateBotHealthLock({
    lockEnabled: true,
    syncStrategy: true,
    botTrades: [],
    paperForwardTrades: badPaper,
    baseline,
    dismissedPaperTrades: badPaper.length,
    dismissedPaperClosedAt: lastPaperClose,
  });
  assert.equal(dismissedByTime.shouldLock, false, 'same latest closedAt does not re-lock');

  // Drop 1 old expired trade and append 1 brand-new loss -> length is still 22, but latest closedAt advanced!
  const agedPlusNew: HealthTradeSample[] = [
    ...badPaper.slice(1),
    { closedAt: lastPaperClose + HOUR, won: false, netR: -1, fundingR: 0 },
  ];
  assert.equal(agedPlusNew.length, badPaper.length);
  const relockedByTime = evaluateBotHealthLock({
    lockEnabled: true,
    syncStrategy: true,
    botTrades: [],
    paperForwardTrades: agedPlusNew,
    baseline,
    dismissedPaperTrades: badPaper.length,
    dismissedPaperClosedAt: lastPaperClose,
  });
  assert.equal(relockedByTime.shouldLock, true, 'newer closedAt re-locks even when aged length is equal');
  assert.equal(relockedByTime.triggerSource, 'PAPER');
});

test('evaluateBlowupLock enforces -5R/24h and -12R/7d, catches 10x sizing bugs, and honors dismiss watermark', () => {
  const now = BASE_TIME + 10 * DAY;

  // Normal -4.04R 24h cluster does NOT trigger.
  const ok24: BlowupTradeSample[] = Array.from({ length: 4 }, (_, i) => ({
    closedAt: now - (i + 1) * HOUR,
    tradeR: -1.01,
    netUsdt: -1.01,
    plannedRiskUsdt: 1,
  }));
  assert.equal(evaluateBlowupLock({ trades: ok24, now }).shouldLock, false);

  // -5R in 24h triggers.
  const bad24: BlowupTradeSample[] = [
    ...ok24,
    { closedAt: now - 30 * 60_000, tradeR: -1, netUsdt: -1, plannedRiskUsdt: 1 },
  ];
  const res24 = evaluateBlowupLock({ trades: bad24, now });
  assert.equal(res24.shouldLock, true);
  assert.equal(res24.window, '24H');

  // Explicit unlock watermark prevents immediate re-lock on the same trades.
  assert.equal(evaluateBlowupLock({ trades: bad24, now, dismissedAt: now }).shouldLock, false);

  // 10x sizing bug: tradeR is only -1.0R, but netUsdt / plannedRiskUsdt is -10R -> trips immediately!
  const sizingBug: BlowupTradeSample[] = [
    { closedAt: now - HOUR, tradeR: -1.0, netUsdt: -10.0, plannedRiskUsdt: 1.0 },
  ];
  const bugRes = evaluateBlowupLock({ trades: sizingBug, now });
  assert.equal(bugRes.shouldLock, true);
  assert.equal(bugRes.window, '24H');

  // -12R spread across 5 days (only -3R in last 24h) trips 7D window.
  const bad7d: BlowupTradeSample[] = Array.from({ length: 12 }, (_, i) => ({
    closedAt: now - Math.floor(i / 3) * DAY - ((i % 3) + 1) * HOUR,
    tradeR: -1.01,
    netUsdt: -1.01,
    plannedRiskUsdt: 1,
  }));
  const res7d = evaluateBlowupLock({ trades: bad7d, now });
  assert.equal(res7d.shouldLock, true);
  assert.equal(res7d.window, '7D');
});
