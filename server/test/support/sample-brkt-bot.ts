import type { BotAlertDocument, BotResultsDocument, BotStatusDocument } from '../../src/bot/types.ts';
import { SAMPLE_TIME } from './sample-changes.ts';

const HOUR = 3_600_000;
const DAY = 24 * HOUR;

export interface SampleBrktBotDocuments {
  status: BotStatusDocument;
  results: BotResultsDocument;
  alerts: BotAlertDocument[];
}

/** Deterministic Brkt3 Bot documents matching contract/brkt-bot-*.json. */
export function sampleBrktBotDocuments(): SampleBrktBotDocuments {
  const now = SAMPLE_TIME;
  const openBar = now - HOUR;
  const openedAt = now - 15 * 60_000;
  const closedOpen = now - 14 * HOUR;
  const closedAt = now - 2 * HOUR;

  const status: BotStatusDocument = {
    updatedAt: now,
    mode: 'DEMO',
    enabled: true,
    locked: false,
    lockReason: null,
    lockAt: null,
    hasLiveKeys: false,
    startupRecovered: false,
    serverMaxRiskUsd: 10,
    healthStatus: 'NORMAL',
    strategySummary: '3x/2R, Med+, 3L+3S, 1.0%, Limit TP',
    syncStrategy: true,
    demo: {
      walletUsdt: 107.94,
      freeMarginUsdt: 104.88,
      lockedMarginUsdt: 3.06,
      unrealizedPnlUsdt: 0.41,
      startingUsdt: 100,
      current1RUsdt: 1.08,
      floored: false,
      effectiveRiskShare: 0.01,
      runwayR: 100,
      peakMarginPct: 37.5,
      openCount: 1,
      openLongCount: 0,
      openShortCount: 1,
      demoEpoch: 1,
    },
    live: {
      walletUsdt: 0,
      freeMarginUsdt: 0,
      lockedMarginUsdt: 0,
      unrealizedPnlUsdt: 0,
      startingUsdt: 0,
      current1RUsdt: 0.65,
      floored: true,
      effectiveRiskShare: 1,
      runwayR: 0,
      peakMarginPct: 0,
      openCount: 0,
      openLongCount: 0,
      openShortCount: 0,
    },
    openPositions: [
      {
        tradeId: `ARCUSDT-${openBar}`,
        mode: 'DEMO',
        symbol: 'ARCUSDT',
        side: 'SHORT',
        openedAt,
        barOpenTime: openBar,
        qty: 248,
        entrySignal: 0.0494,
        fillPrice: 0.04935,
        markPrice: 0.0477,
        stopLoss: 0.05355,
        takeProfit: 0.0411,
        slPct: 0.084,
        tpPct: 0.168,
        leverage: 4,
        plannedRiskUsdt: 1.03,
        actualRiskUsdt: 1.04,
        marginUsdt: 3.06,
        unrealizedPnlUsdt: 0.41,
        unrealizedR: 0.39,
        slArmed: true,
        tpArmed: true,
        tpOrderType: 'LIMIT',
        decimals: 5,
        confidenceScore: 4,
        confidenceTier: 'HIGH',
      },
    ],
    recentEvents: [
      {
        id: 'bot-evt-0001',
        time: openedAt,
        mode: 'DEMO',
        type: 'FILLED',
        symbol: 'ARCUSDT',
        side: 'SHORT',
        title: 'Demo Bot: ARC Short filled',
        detail: 'Fill 0.04935 (-0.10%), SL & TP armed, 1.04 USDT risk (Iso 4x)',
      },
    ],
  };

  const closedTrade = {
    tradeId: `TAOUSDT-${closedOpen}`,
    mode: 'DEMO' as const,
    symbol: 'TAOUSDT',
    side: 'SHORT' as const,
    won: true,
    exitWon: true,
    r: 1.94,
    priceR: 1.95,
    fundingR: -0.01,
    slPct: 0.096,
    tpPct: 0.192,
    openedAt: closedOpen,
    time: closedAt,
    barOpenTime: closedOpen,
    entry: 412.82,
    fillPrice: 412.61,
    exitPrice: 333.56,
    slippagePct: -0.0005,
    stopLoss: 452.45,
    takeProfit: 333.56,
    qty: 0.025,
    leverage: 4,
    plannedRiskUsdt: 0.99,
    actualRiskUsdt: 1.0,
    feeUsdt: -0.01,
    fundingUsdt: -0.01,
    netUsdt: 1.94,
    tpOrderType: 'LIMIT' as const,
    exitReason: 'TAKE_PROFIT' as const,
    orderId: 'demo-order-1',
    decimals: 2,
    confidenceScore: 3,
    confidenceTier: 'MED' as const,
    checks: {
      isShort: true,
      decisiveBreak: false,
      slUncapped: true,
      highLiquidity: false,
      retailTrapped: true,
    },
    oiChange12h: 0.031,
    takerBuyRatio: 0.42,
  };

  const period = {
    from: now - DAY,
    won: 1,
    trades: 1,
    r: 1.94,
    usdt: 1.94,
    feesUsdt: -0.01,
    fundingUsdt: -0.01,
    vsPaperR: -0.04,
    skippedCount: 0,
    avgStopPct: 0.096,
    avgHoldMs: 12 * HOUR,
    losingStreak: 0,
    deepestDrop: 0,
    curve: [{ time: closedAt, r: 1.94 }],
    daily: [{ day: '2026-12-16', r: 1.94, won: 1, lost: 0 }],
    byTier: {
      high: { won: 0, trades: 0, r: 0, rPerTrade: 0 },
      med: { won: 1, trades: 1, r: 1.94, rPerTrade: 1.94 },
      low: { won: 0, trades: 0, r: 0, rPerTrade: 0 },
    },
    recent: [closedTrade],
    skips: [],
  };

  const results: BotResultsDocument = {
    mode: 'DEMO',
    updatedAt: now,
    atrMult: 3,
    rr: 2,
    breakEven: 0.3390957446808511,
    day: period,
    week: { ...period, from: now - 7 * DAY },
    month: { ...period, from: now - 30 * DAY },
    all: { ...period, from: closedOpen },
  };

  const alerts: BotAlertDocument[] = [
    {
      id: '00000001',
      number: 1,
      mode: 'DEMO',
      type: 'FILLED',
      time: openedAt,
      keepUntil: openedAt + DAY,
      symbol: 'ARCUSDT',
      side: 'SHORT',
      title: 'Demo Bot: ARC Short filled',
      body: 'Fill 0.04935 (-0.10%), SL & TP armed, 1.04 USDT risk (Iso 4x)',
      silent: true,
      tradeId: `ARCUSDT-${openBar}`,
      r: null,
      netUsdt: null,
    },
    {
      id: '00000002',
      number: 2,
      mode: 'DEMO',
      type: 'TAKE_PROFIT',
      time: closedAt,
      keepUntil: closedAt + DAY,
      symbol: 'TAOUSDT',
      side: 'SHORT',
      title: 'Demo Bot: TAO TP hit (+1.94 USDT)',
      body: '+1.94R after fees and funding (12h).',
      silent: true,
      tradeId: `TAOUSDT-${closedOpen}`,
      r: 1.94,
      netUsdt: 1.94,
    },
  ];

  return { status, results, alerts };
}
