import { sampleBrktAlert, type BrktAlert } from '../../src/brkt/alerts.ts';
import {
  buildBacktestDelta,
  initialBrktBacktestMemory,
  type BrktBacktestDeltaDocument,
} from '../../src/brkt/backtest-sync.ts';
import { scoreBrktConfidence } from '../../src/brkt/confidence.ts';
import {
  brktCoinChart,
  brktCoinView,
  brktLiveDocument,
  type BrktChartDocument,
  type BrktLiveDocument,
} from '../../src/brkt/documents.ts';
import type { BrktHistoryDocument } from '../../src/brkt/history.ts';
import { DEFAULT_BRKT_SETTINGS } from '../../src/brkt/settings.ts';
import { summarizeBrkt, type BrktSummary } from '../../src/brkt/summary.ts';
import {
  BRKT_STRATEGY_VERSION,
  brktBreakEven,
  brktResultOf,
  type BrktTradeRecord,
} from '../../src/brkt/trades.ts';
import { priceRules } from '../../src/price.ts';
import type { Candle } from '../../src/strategy/candles.ts';
import { SAMPLE_TIME } from './sample-changes.ts';

const HOUR = 3_600_000;
const DAY = 86_400_000;

export interface SampleBrktDocuments {
  live: BrktLiveDocument;
  chart1: BrktChartDocument;
  history: BrktHistoryDocument;
  results: BrktSummary;
  alerts: BrktAlert[];
  backtestDelta: BrktBacktestDeltaDocument;
}

/** Deterministic Brkt documents matching the app contract in contract/brkt-*.json. */
export function sampleBrktDocuments(): SampleBrktDocuments {
  const now = SAMPLE_TIME;
  const rules5 = priceRules('0.00001');
  const rules4 = priceRules('0.0001');
  const market = { alt14: 0.04, btc7: 0.015, btc30: 0.18 };

  // 4/5 HIGH: SHORT, decisive break (> 0.5 ATR), SL uncapped (8.4% < 12%), thin ($68M), retailTrapped (L/S 1.85 > 1)
  const arcConf = scoreBrktConfidence({
    side: 'SHORT',
    barOpen: 0.0505,
    barHigh: 0.0507,
    barLow: 0.0491,
    barClose: 0.0494,
    level: 0.0501,
    atr: 0.00138,
    atrMult: 3,
    maxSl: 0.12,
    yestQuoteVolume: 68_000_000,
    rank: 1,
    globAcc: 1.85,
  });

  // 3/5 MED: SHORT, weak break (0.3 ATR), SL uncapped (10% < 12%), thin ($82M), retailTrapped (L/S 1.45 > 1)
  const pippinConf = scoreBrktConfidence({
    side: 'SHORT',
    barOpen: 0.0256,
    barHigh: 0.0258,
    barLow: 0.0249,
    barClose: 0.02517,
    level: 0.02542,
    atr: 0.00084,
    atrMult: 3,
    maxSl: 0.12,
    yestQuoteVolume: 82_000_000,
    rank: 2,
    globAcc: 1.45,
  });

  // 1/5 LOW: LONG, weak break (0.25 ATR), SL uncapped (9.5% < 12%), thin ($64M), retail not trapped (L/S 1.25 >= 1)
  const wifLowConf = scoreBrktConfidence({
    side: 'LONG',
    barOpen: 1.535,
    barHigh: 1.56,
    barLow: 1.53,
    barClose: 1.551,
    level: 1.54,
    atr: 0.049,
    atrMult: 3,
    maxSl: 0.12,
    yestQuoteVolume: 64_000_000,
    rank: 0,
    globAcc: 1.25,
  });

  const arcLevels = { low30: 0.0472, high30: 0.0685, low90: 0.0452, days: 90 };
  const pippinLevels = { low30: 0.0238, high30: 0.036, low90: null, days: 45 };
  const sirenLevels = { low30: 0.009, high30: 0.024, low90: 0.0072, days: 90 };
  const wifLevels = { low30: 1.25, high30: 2.1, low90: 0.98, days: 90 };

  const arcOpen: BrktTradeRecord = {
    id: `ARCUSDT-${now - HOUR}`,
    strategyVersion: BRKT_STRATEGY_VERSION,
    symbol: 'ARCUSDT',
    side: 'SHORT',
    pick: { kind: 'volatile', rank: 1 },
    candle: now - HOUR,
    openedAt: now - 15 * 60_000,
    closedAt: null,
    won: null,
    entry: 0.0494,
    stopLoss: 0.05355,
    takeProfit: 0.0411,
    slPct: 0.084,
    tpPct: 0.168,
    risk: 0.6,
    riskMult: 1,
    shadow: false,
    confidence: arcConf,
    brkt3: {
      oiChange12h: 0.042,
      oiPassed: true,
      takerBuyRatio: 0.39,
      takerPassed: true,
      vol50Passed: true,
      ruleCPassed: true,
    },
    levels: arcLevels,
    levelContext: { sweep: '90d', pos30d: 0.1033, lower30dLong: false },
    r: null,
    fundingR: 0,
    decimals: 5,
  };

  const pippinOpen: BrktTradeRecord = {
    id: `PIPPINUSDT-${now - 5 * HOUR}`,
    strategyVersion: BRKT_STRATEGY_VERSION,
    symbol: 'PIPPINUSDT',
    side: 'SHORT',
    pick: { kind: 'volatile', rank: 2 },
    candle: now - 5 * HOUR,
    openedAt: now - 4 * HOUR,
    closedAt: null,
    won: null,
    entry: 0.02517,
    stopLoss: 0.02819,
    takeProfit: 0.01913,
    slPct: 0.12,
    tpPct: 0.24,
    risk: 0.6,
    riskMult: 1,
    shadow: false,
    confidence: pippinConf,
    brkt3: {
      oiChange12h: 0.018,
      oiPassed: true,
      takerBuyRatio: 0.44,
      takerPassed: true,
      vol50Passed: true,
      ruleCPassed: true,
    },
    levels: pippinLevels,
    levelContext: { sweep: '30d', pos30d: 0.1123, lower30dLong: false },
    r: null,
    fundingR: 0,
    decimals: 5,
  };

  const wifShadow: BrktTradeRecord = {
    id: `WIFUSDT-${now - HOUR}`,
    strategyVersion: BRKT_STRATEGY_VERSION,
    symbol: 'WIFUSDT',
    side: 'LONG',
    pick: { kind: 'watched', rank: 0 },
    candle: now - HOUR,
    openedAt: now - 15 * 60_000,
    closedAt: null,
    won: null,
    entry: 1.551,
    stopLoss: 1.4037,
    takeProfit: 1.8456,
    slPct: 0.095,
    tpPct: 0.19,
    risk: 0.6,
    riskMult: 1,
    shadow: true,
    confidence: wifLowConf,
    brkt3: {
      oiChange12h: -0.068,
      oiPassed: false,
      takerBuyRatio: 0.505,
      takerPassed: false,
      vol50Passed: true,
      ruleCPassed: false,
    },
    rejectReasons: ['OI_12H', 'TAKER_52', 'SCORE'],
    levels: wifLevels,
    levelContext: { sweep: null, pos30d: 0.3541, lower30dLong: true },
    r: null,
    fundingR: 0,
    decimals: 4,
  };

  const sampleSettings = { ...DEFAULT_BRKT_SETTINGS, risk: 0.6 };

  const coins = [
    brktCoinView({
      symbol: 'ARCUSDT',
      kind: 'volatile',
      chart: 1,
      rules: rules5,
      settings: sampleSettings,
      price: 0.04905,
      prevHigh: 0.0581,
      prevLow: 0.0501,
      atrSlPct: 0.084,
      rawSlPct: 0.084,
      yestVolume: 68_000_000,
      trade: arcOpen,
      levels: arcLevels,
      funding: { rate: -0.0176, intervalHours: 1, nextTime: now + 24 * 60_000 },
      allBlocked: false,
      now,
    }),
    brktCoinView({
      symbol: 'PIPPINUSDT',
      kind: 'volatile',
      chart: 1,
      rules: rules5,
      settings: sampleSettings,
      price: 0.02364,
      prevHigh: 0.0278,
      prevLow: 0.0249,
      atrSlPct: 0.12,
      rawSlPct: 0.1,
      yestVolume: 82_000_000,
      trade: pippinOpen,
      levels: pippinLevels,
      funding: { rate: -0.0014, intervalHours: 4, nextTime: now + 72 * 60_000 },
      allBlocked: false,
      now,
    }),
    brktCoinView({
      symbol: 'SIRENUSDT',
      kind: 'volatile',
      chart: 1,
      rules: rules5,
      settings: sampleSettings,
      price: 0.01494,
      prevHigh: 0.02022,
      prevLow: 0.00925,
      atrSlPct: 0.12,
      rawSlPct: 0.145,
      yestVolume: 61_000_000,
      trade: null,
      brkt3: {
        oiChange12h: 0.025,
        oiPassed: true,
        takerBuyRatio: null,
        takerPassed: null,
        vol50Passed: true,
      },
      levels: sirenLevels,
      funding: { rate: 0.0001, intervalHours: 8, nextTime: now + 192 * 60_000 },
      allBlocked: false,
      now,
    }),
    brktCoinView({
      symbol: 'WIFUSDT',
      kind: 'watched',
      chart: 2,
      rules: rules4,
      settings: sampleSettings,
      price: 1.554,
      prevHigh: 1.54,
      prevLow: 1.31,
      atrSlPct: 0.095,
      rawSlPct: 0.095,
      yestVolume: 64_000_000,
      trade: null,
      shadowTrade: wifShadow,
      levels: wifLevels,
      funding: { rate: 0.0001, intervalHours: 8, nextTime: now + 192 * 60_000 },
      allBlocked: false,
      now,
    }),
  ];

  const live = brktLiveDocument(market, DEFAULT_BRKT_SETTINGS, coins, 2, now, 0, 2);

  const h1: Candle[] = Array.from({ length: 48 }, (_, i) => {
    const openTime = now - (48 - i) * HOUR;
    const base = 0.054 - i * 0.0001;
    return {
      openTime,
      closeTime: openTime + HOUR - 1,
      open: base,
      high: base + 0.0012,
      low: base - 0.0012,
      close: base - 0.0002,
      quoteVolume: 1_500_000,
    };
  });
  const d1: Candle[] = Array.from({ length: 14 }, (_, i) => {
    const openTime = now - (14 - i) * DAY;
    const base = 0.056 - i * 0.0004;
    return {
      openTime,
      closeTime: openTime + DAY - 1,
      open: base,
      high: base + 0.004,
      low: base - 0.004,
      close: base - 0.0005,
      quoteVolume: 35_000_000,
    };
  });
  const chart1: BrktChartDocument = {
    checkedAt: now,
    coins: { ARCUSDT: brktCoinChart(h1, d1) },
  };

  const closedTrades: BrktTradeRecord[] = [
    {
      id: 'ARCUSDT-1',
      strategyVersion: BRKT_STRATEGY_VERSION,
      symbol: 'ARCUSDT',
      side: 'SHORT',
      pick: { kind: 'volatile', rank: 1 },
      candle: now - 30 * HOUR,
      openedAt: now - 29 * HOUR,
      closedAt: now - 2 * HOUR,
      won: true,
      entry: 0.052,
      stopLoss: 0.05637,
      takeProfit: 0.04326,
      slPct: 0.084,
      tpPct: 0.168,
      risk: 0.6,
      riskMult: 1,
      shadow: false,
      confidence: arcConf,
      brkt3: {
        oiChange12h: 0.042,
        oiPassed: true,
        takerBuyRatio: 0.39,
        takerPassed: true,
        vol50Passed: true,
        ruleCPassed: true,
      },
      r: brktResultOf(true, 0.084, 0.168),
      fundingR: 0.015,
      decimals: 5,
    },
    {
      id: 'SIRENUSDT-2',
      strategyVersion: BRKT_STRATEGY_VERSION,
      symbol: 'SIRENUSDT',
      side: 'LONG',
      pick: { kind: 'volatile', rank: 3 },
      candle: now - 60 * HOUR,
      openedAt: now - 59 * HOUR,
      closedAt: now - 36 * HOUR,
      won: false,
      entry: 0.016,
      stopLoss: 0.01408,
      takeProfit: 0.01984,
      slPct: 0.12,
      tpPct: 0.24,
      risk: 0.6,
      riskMult: 1,
      shadow: false,
      confidence: pippinConf,
      brkt3: {
        oiChange12h: 0.018,
        oiPassed: true,
        takerBuyRatio: 0.57,
        takerPassed: true,
        vol50Passed: true,
        ruleCPassed: true,
      },
      r: brktResultOf(false, 0.12, 0.24),
      fundingR: -0.005,
      decimals: 5,
    },
    {
      id: 'PIPPINUSDT-3',
      strategyVersion: BRKT_STRATEGY_VERSION,
      symbol: 'PIPPINUSDT',
      side: 'SHORT',
      pick: { kind: 'volatile', rank: 2 },
      candle: now - 10 * DAY,
      openedAt: now - 10 * DAY + HOUR,
      closedAt: now - 9 * DAY,
      won: true,
      entry: 0.031,
      stopLoss: 0.0341,
      takeProfit: 0.0248,
      slPct: 0.1,
      tpPct: 0.2,
      risk: 0.6,
      riskMult: 1,
      shadow: false,
      confidence: arcConf,
      brkt3: {
        oiChange12h: -0.012,
        oiPassed: true,
        takerBuyRatio: 0.43,
        takerPassed: true,
        vol50Passed: true,
        ruleCPassed: true,
      },
      r: brktResultOf(true, 0.1, 0.2),
      fundingR: 0.01,
      decimals: 5,
    },
    {
      id: 'SIRENUSDT-shadow-4',
      strategyVersion: BRKT_STRATEGY_VERSION,
      symbol: 'SIRENUSDT',
      side: 'LONG',
      pick: { kind: 'volatile', rank: 3 },
      candle: now - 14 * DAY,
      openedAt: now - 14 * DAY + HOUR,
      closedAt: now - 13 * DAY,
      won: false,
      entry: 0.015,
      stopLoss: 0.0135,
      takeProfit: 0.018,
      slPct: 0.1,
      tpPct: 0.2,
      risk: 0.6,
      riskMult: 1,
      shadow: true,
      confidence: wifLowConf,
      r: brktResultOf(false, 0.1, 0.2),
      fundingR: 0,
      decimals: 5,
    },
    {
      id: 'PIPPINUSDT-older-5',
      strategyVersion: BRKT_STRATEGY_VERSION,
      symbol: 'PIPPINUSDT',
      side: 'SHORT',
      pick: { kind: 'volatile', rank: 2 },
      candle: now - 60 * DAY,
      openedAt: now - 60 * DAY + HOUR,
      closedAt: now - 59 * DAY,
      won: true,
      entry: 0.029,
      stopLoss: 0.0319,
      takeProfit: 0.0232,
      slPct: 0.1,
      tpPct: 0.2,
      risk: 0.6,
      riskMult: 1,
      shadow: false,
      confidence: pippinConf,
      brkt3: {
        oiChange12h: 0.064,
        oiPassed: true,
        takerBuyRatio: 0.41,
        takerPassed: true,
        vol50Passed: true,
        ruleCPassed: true,
      },
      r: brktResultOf(true, 0.1, 0.2),
      fundingR: 0.008,
      decimals: 5,
    },
  ];
  const results = summarizeBrkt(closedTrades, DEFAULT_BRKT_SETTINGS, now);

  const history: BrktHistoryDocument = {
    symbol: 'ARCUSDT',
    updatedAt: now,
    since: now - 365 * DAY,
    breakEven: brktBreakEven(DEFAULT_BRKT_SETTINGS),
    trades: [
      {
        side: 'SHORT',
        entry: 0.0494,
        stopLoss: 0.05355,
        takeProfit: 0.0411,
        slPct: 0.084,
        tpPct: 0.168,
        time: arcOpen.openedAt,
        closedAt: null,
        won: null,
        r: null,
        confidenceScore: 4,
        confidenceTier: 'HIGH',
        checks: { ...arcConf.checks },
        oiChange12h: 0.042,
        takerBuyRatio: 0.39,
      },
      {
        side: 'SHORT',
        entry: 0.052,
        stopLoss: 0.05637,
        takeProfit: 0.04326,
        slPct: 0.084,
        tpPct: 0.168,
        time: now - 29 * HOUR,
        closedAt: now - 2 * HOUR,
        won: true,
        r: 1.99,
        confidenceScore: 4,
        confidenceTier: 'HIGH',
        checks: { ...arcConf.checks },
        oiChange12h: 0.031,
        takerBuyRatio: 0.42,
      },
      {
        side: 'LONG',
        entry: 0.048,
        stopLoss: 0.04272,
        takeProfit: 0.05856,
        slPct: 0.11,
        tpPct: 0.22,
        time: now - 12 * DAY,
        closedAt: now - 11 * DAY,
        won: false,
        r: -1.02,
        confidenceScore: 1,
        confidenceTier: 'LOW',
        checks: { ...wifLowConf.checks },
        oiChange12h: -0.015,
        takerBuyRatio: 0.56,
      },
    ],
  };

  const alerts: BrktAlert[] = [
    {
      ...sampleBrktAlert('test', now - 4 * HOUR),
      id: '00000001',
      number: 1,
      type: 'NEW_LIST',
      notify: false,
      text: '3 coins',
    },
    {
      ...sampleBrktAlert('entry', now - 15 * 60_000),
      id: '00000002',
      number: 2,
    },
    {
      ...sampleBrktAlert('entry', now - 15 * 60_000),
      id: '00000003',
      number: 3,
      notify: false,
      symbol: 'WIFUSDT',
      side: 'LONG',
      entry: 1.551,
      stopLoss: 1.4037,
      takeProfit: 1.8456,
      slPct: 0.095,
      tpPct: 0.19,
      sizeUsd: 6.32,
      riskUsd: 0.6,
      confidenceScore: 1,
      confidenceTier: 'LOW',
      levelSweep: null,
      lower30dLong: true,
      filtered: true,
      decimals: 4,
    },
    {
      ...sampleBrktAlert('closed', now - 2 * HOUR),
      id: '00000004',
      number: 4,
    },
    {
      ...sampleBrktAlert('forming', now - 10 * 60_000),
      id: '00000005',
      number: 5,
    },
    {
      ...sampleBrktAlert('test', now),
      id: '00000006',
      number: 6,
    },
  ];

  const btMem = initialBrktBacktestMemory();
  btMem.lastDay = Date.UTC(2026, 11, 26);
  btMem.books['3_2'].MED.days.push(
    { day: '2026-12-25', r: 1.97, won: 1, lost: 0 },
    { day: '2026-12-26', r: -1.02, won: 0, lost: 1 },
  );
  btMem.books['3_2'].MED.trades!.push(
    {
      symbol: 'OUSDT',
      side: 'SHORT',
      openedAt: Date.UTC(2026, 11, 25, 2, 0),
      closedAt: Date.UTC(2026, 11, 25, 16, 0),
      entry: 0.6207,
      slPct: 0.12,
      tpPct: 0.24,
      score: 3,
      tier: 'MED',
      checksMask: 25,
      priceR: 1.99,
      fundingR: -0.02,
      netR: 1.97,
      won: true,
      oiChange12h: 0.042,
      takerBuyRatio: 0.39,
    },
    {
      symbol: 'POWERUSDT',
      side: 'SHORT',
      openedAt: Date.UTC(2026, 11, 26, 1, 0),
      closedAt: Date.UTC(2026, 11, 26, 8, 0),
      entry: 0.1068,
      slPct: 0.12,
      tpPct: 0.24,
      score: 3,
      tier: 'MED',
      checksMask: 19,
      priceR: -1.017,
      fundingR: -0.003,
      netR: -1.02,
      won: false,
      oiChange12h: 0.018,
      takerBuyRatio: 0.44,
    },
  );
  btMem.books['3_175'].MED.days.push({ day: '2026-12-25', r: 1.72, won: 1, lost: 0 });
  btMem.books['3_175'].MED.trades!.push({
    symbol: 'OUSDT',
    side: 'SHORT',
    openedAt: Date.UTC(2026, 11, 25, 2, 0),
    closedAt: Date.UTC(2026, 11, 25, 12, 0),
    entry: 0.6207,
    slPct: 0.12,
    tpPct: 0.21,
    score: 3,
    tier: 'MED',
    checksMask: 25,
    priceR: 1.74,
    fundingR: -0.02,
    netR: 1.72,
    won: true,
    oiChange12h: 0.042,
    takerBuyRatio: 0.39,
  });
  btMem.books['3_25'].MED.days.push({ day: '2026-12-25', r: 2.47, won: 1, lost: 0 });
  btMem.books['3_25'].MED.trades!.push({
    symbol: 'OUSDT',
    side: 'SHORT',
    openedAt: Date.UTC(2026, 11, 25, 2, 0),
    closedAt: Date.UTC(2026, 11, 25, 18, 0),
    entry: 0.6207,
    slPct: 0.12,
    tpPct: 0.3,
    score: 3,
    tier: 'MED',
    checksMask: 25,
    priceR: 2.49,
    fundingR: -0.02,
    netR: 2.47,
    won: true,
    oiChange12h: 0.042,
    takerBuyRatio: 0.39,
  });
  const backtestDelta = buildBacktestDelta(btMem, now);

  return { live, chart1, history, results, alerts, backtestDelta };
}
