import type { BrktConfidenceChecks, BrktConfidenceTier } from '../brkt/confidence.ts';
import type { BrktDailyStat, BrktTierBreakdown } from '../brkt/summary.ts';
import type { Side } from '../strategy/setup.ts';
import type { BotMode, BotTpOrderType } from './settings.ts';

export type BotExitReason =
  | 'TAKE_PROFIT'
  | 'STOP_LOSS'
  | 'MANUAL_CLOSE'
  | 'PARTIAL_TP_SL'
  | 'EMERGENCY_CLOSE'
  | 'LIQUIDATION'
  | 'ADL'
  | 'SETTLEMENT';

export type BotHealthStatus = 'TOO_EARLY' | 'NORMAL' | 'WATCH' | 'FAILING';

export type BotAlertType =
  'CRITICAL' | 'ERROR' | 'RECOVERED' | 'FILLED' | 'TAKE_PROFIT' | 'STOP_LOSS' | 'SKIPPED' | 'WATCH' | 'TEST';

export type BotActionKind = 'CLOSE_POSITION' | 'RESET_DEMO' | 'UNLOCK';

export interface BotActionRequest {
  requestId: string;
  action: BotActionKind;
  mode: BotMode;
  symbol?: string;
  tradeId?: string;
  expectedLockAt?: number;
  expectedDemoEpoch?: number;
  statusObservedAt: number;
  at: number;
}

export interface BotAccountSummary {
  walletUsdt: number;
  freeMarginUsdt: number;
  lockedMarginUsdt: number;
  unrealizedPnlUsdt: number;
  startingUsdt: number;
  current1RUsdt: number;
  floored: boolean;
  effectiveRiskShare: number;
  runwayR: number;
  peakMarginPct: number;
  openCount: number;
  openLongCount: number;
  openShortCount: number;
  demoEpoch?: number;
}

export interface BotOpenPosition {
  tradeId: string;
  mode: BotMode;
  symbol: string;
  side: Side;
  openedAt: number;
  barOpenTime: number;
  qty: number;
  entrySignal: number;
  fillPrice: number;
  markPrice: number;
  stopLoss: number;
  takeProfit: number;
  slPct: number;
  tpPct: number;
  atrMult?: number;
  rr?: number;
  leverage: number;
  plannedRiskUsdt: number;
  actualRiskUsdt: number;
  marginUsdt: number;
  unrealizedPnlUsdt: number;
  unrealizedR: number;
  slArmed: boolean;
  tpArmed: boolean;
  tpOrderType: BotTpOrderType;
  decimals: number;
  confidenceScore: number | null;
  confidenceTier: BrktConfidenceTier | null;
  /** Persisted execution metadata for crash/restart-safe precision, reconciliation, and closed-trade snapshots. */
  stepDecimals?: number;
  initialQty?: number;
  entryOrderId?: string | null;
  slAlgoId?: string | null;
  tpOrderId?: string | null;
  tpAlgoId?: string | null;
  checks?: BrktConfidenceChecks | null;
  oiChange12h?: number | null;
  takerBuyRatio?: number | null;
}

export interface BotEvent {
  id: string;
  time: number;
  mode: BotMode;
  type: BotAlertType;
  symbol: string | null;
  side: Side | null;
  title: string;
  detail: string;
}

export interface BotStatusDocument {
  updatedAt: number;
  mode: BotMode;
  enabled: boolean;
  locked: boolean;
  lockReason: string | null;
  lockAt: number | null;
  hasLiveKeys: boolean;
  startupRecovered: boolean;
  serverMaxRiskUsd: number;
  healthStatus: BotHealthStatus;
  strategySummary: string;
  syncStrategy: boolean;
  demo: BotAccountSummary;
  live: BotAccountSummary;
  openPositions: BotOpenPosition[];
  recentEvents: BotEvent[];
}

export interface BotClosedTrade {
  tradeId: string;
  mode: BotMode;
  symbol: string;
  side: Side;
  won: boolean;
  exitWon: boolean;
  r: number;
  priceR: number;
  fundingR: number;
  slPct: number;
  tpPct: number;
  atrMult?: number;
  rr?: number;
  openedAt: number;
  time: number;
  barOpenTime: number;
  entry: number;
  fillPrice: number;
  exitPrice: number;
  slippagePct: number;
  stopLoss: number;
  takeProfit: number;
  qty: number;
  leverage: number;
  plannedRiskUsdt: number;
  actualRiskUsdt: number;
  feeUsdt: number;
  fundingUsdt: number;
  netUsdt: number;
  tpOrderType: BotTpOrderType;
  exitReason: BotExitReason;
  orderId: string | null;
  decimals: number;
  confidenceScore: number | null;
  confidenceTier: BrktConfidenceTier | null;
  checks: BrktConfidenceChecks | null;
  oiChange12h: number | null;
  takerBuyRatio: number | null;
}

export interface BotSkippedEntry {
  symbol: string;
  side: Side;
  barOpenTime: number;
  time: number;
  reason: string;
}

export interface BotResultsPeriod {
  from: number;
  won: number;
  trades: number;
  r: number;
  usdt: number;
  feesUsdt: number;
  fundingUsdt: number;
  vsPaperR: number | null;
  skippedCount: number;
  avgStopPct: number | null;
  avgHoldMs: number | null;
  losingStreak: number;
  deepestDrop: number;
  curve: { time: number; r: number }[];
  daily: BrktDailyStat[];
  byTier: BrktTierBreakdown;
  recent: BotClosedTrade[];
  skips: BotSkippedEntry[];
}

export interface BotResultsDocument {
  mode: BotMode;
  updatedAt: number;
  atrMult: number;
  rr: number;
  breakEven: number;
  day: BotResultsPeriod;
  week: BotResultsPeriod;
  month: BotResultsPeriod;
  all: BotResultsPeriod;
}

export interface BotAlertDocument {
  id: string;
  number: number;
  mode: BotMode;
  type: BotAlertType;
  time: number;
  keepUntil: number;
  symbol: string | null;
  side: Side | null;
  title: string;
  body: string;
  silent: boolean;
  tradeId: string | null;
  r: number | null;
  netUsdt: number | null;
}
