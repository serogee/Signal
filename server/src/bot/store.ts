import type { BrktBotSettings, BotMode } from './settings.ts';
import type { DemoLedgerState } from './demo-engine.ts';
import type { BotSkipRecord } from './summary.ts';
import type {
  BotActionRequest,
  BotAlertDocument,
  BotClosedTrade,
  BotEvent,
  BotOpenPosition,
  BotResultsDocument,
  BotStatusDocument,
} from './types.ts';

export const BOT_KEEP_TRADES_MS = 365 * 86_400_000;
export const BOT_ACTION_TTL_MS = 5 * 60_000;
export const BOT_LEASE_TTL_MS = 90_000;
export const BOT_LEASE_MIN_REMAINING_MS = 20_000;

export interface BotModeLockState {
  locked: boolean;
  reason: string | null;
  at: number | null;
  healthDismissedBotTrades: number;
  healthDismissedPaperTrades: number;
  /** Timestamp watermarks survive 365-day trade expiration (fallback to counts on legacy memory). */
  healthDismissedBotClosedAt?: number;
  healthDismissedPaperClosedAt?: number;
  blowupDismissedAt: number;
  consecutiveExecErrors: number;
  recentAttempts: number[];
}

export interface LiveLedgerState {
  walletUsdt: number;
  freeMarginUsdt: number;
  lockedMarginUsdt: number;
  unrealizedPnlUsdt: number;
  startingUsdt: number;
  open: Record<string, BotOpenPosition>;
  lastBalanceSyncAt: number;
}

/** Server-only persisted state in memory/brktBot (bounded to stay well below Firestore's 1 MiB cap). */
export interface BotMemoryState {
  alertNumber: number;
  eventNumber: number;
  demo: DemoLedgerState;
  live: LiveLedgerState;
  locks: Record<BotMode, BotModeLockState>;
  /** Rolling last 200 handled brktBotActions requestIds. */
  handledActionIds: string[];
  /** Rolling last 200 executed/attempted entry keys (mode:symbol:barOpenTime). */
  handledEntryKeys: string[];
  /** Rolling last 200 skip records per mode for results skippedCount and skips. */
  skips: BotSkipRecord[];
  /** Rolling last 50 UI events mirrored into brktBot/status. */
  recentEvents: BotEvent[];
  /** Alerts saved to Firestore that still need push delivery after crash recovery. */
  unsentAlerts: BotAlertDocument[];
  /** Deduped incident keys to prevent spamming recoverable error pushes. */
  notifiedIncidents: string[];
}

export interface BotSavedState {
  settings?: BrktBotSettings | null;
  memory: BotMemoryState | null;
  demoTrades: BotClosedTrade[];
  liveTrades: BotClosedTrade[];
}

export interface BotPersistenceChanges {
  status: BotStatusDocument;
  demoResults: BotResultsDocument | null;
  liveResults: BotResultsDocument | null;
  demoTrades: BotClosedTrade[];
  liveTrades: BotClosedTrade[];
  alerts: BotAlertDocument[];
  memory: BotMemoryState;
  /** When true, deletes old brktBotDemoTrades documents from prior demo epochs. */
  clearDemoTrades?: boolean;
}

export interface BotLeaseResult {
  acquired: boolean;
  leaseUntil: number;
  holder: string | null;
}

/** Isolated Firestore storage contract for Brkt3 Bot. */
export interface BotStore {
  load(now: number): Promise<BotSavedState>;
  watchSettings(changed: (settings: BrktBotSettings) => void): void;
  watchActions(onAction: (action: BotActionRequest) => void): void;
  save(changes: BotPersistenceChanges): Promise<void>;
  deleteOld(now: number): Promise<void>;
  acquireOrRenewLease?(ownerId: string, now: number, ttlMs: number): Promise<BotLeaseResult>;
  releaseLease?(ownerId: string): Promise<void>;
}

export type SendBotAlerts = (alerts: BotAlertDocument[]) => Promise<void>;
