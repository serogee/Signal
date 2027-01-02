import { createHmac } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import type { BrktConfidenceChecks } from '../brkt/confidence.ts';
import { directionOf, type Side } from '../strategy/setup.ts';
import type { LiveBotExecutor, LiveEntryFailure, LiveEntryResult, LiveReconcileOutput } from './bot.ts';
import type { BotSignalCandidate } from './demo-engine.ts';
import { parseDualLotRules } from './lot-rules.ts';
import { BOT_MAINNET_BASE_URL, type BotLeverage, type BotTpOrderType } from './settings.ts';
import {
  buildCompactClientId,
  commonLotStep,
  decimalsOfStep,
  isBotClientId,
  type DualLotRules,
} from './sizing.ts';
import type { BotClosedTrade, BotExitReason, BotOpenPosition } from './types.ts';

const RECV_WINDOW = 5_000;
const DAY_MS = 86_400_000;
const SEVEN_DAYS_MS = 7 * DAY_MS;
const ORPHAN_LOOKBACK_DAYS = 30;
const ALL_ORDERS_PAGE_LIMIT = 500;
const MAX_ALL_ORDERS_PAGES_PER_CHUNK = 10;
const IDLE_BALANCE_INTERVAL_MS = 60_000;
const LEVERAGE_BRACKET_TTL_MS = DAY_MS;
const FUNDING_JITTER_MS = 30_000;
const DEFAULT_RETRY_DELAYS_MS = [250, 750, 1500] as const;
const SAFETY_TIMEOUT_MS = 4_000;
const QUICK_CANCEL_TIMEOUT_MS = 2_000;
const READ_TIMEOUT_MS = 10_000;

const round2 = (value: number): number => Math.round(value * 100) / 100;
const round4 = (value: number): number => Math.round(value * 10_000) / 10_000;
const formatQty = (qty: number, decimals: number): string => qty.toFixed(Math.max(0, decimals));
const formatPrice = (price: number, decimals: number): string => price.toFixed(Math.max(0, decimals));
const isTrueFlag = (value: boolean | string | undefined): boolean => value === true || value === 'true';

function sortOrdersNewestFirst(orders: readonly RawOrderResp[]): RawOrderResp[] {
  return [...orders].reverse().sort((a, b) => (b.updateTime ?? b.time ?? 0) - (a.updateTime ?? a.time ?? 0));
}

export class BinanceApiError extends Error {
  readonly status: number;
  readonly code: number | null;
  readonly isTimeout: boolean;

  constructor(message: string, status: number, code: number | null = null, isTimeout = false) {
    super(message);
    this.name = 'BinanceApiError';
    this.status = status;
    this.code = code;
    this.isTimeout = isTimeout;
  }
}

export interface PendingBotEntry {
  tradeId: string;
  symbol: string;
  side: Side;
  barOpenTime: number;
  entryClientId: string;
  slClientId: string;
  tpClientId: string;
  qty: number;
  stepDecimals: number;
  entrySignal: number;
  stopLoss: number;
  takeProfit: number;
  slPct: number;
  tpPct: number;
  atrMult?: number;
  rr?: number;
  leverage: BotLeverage;
  tpOrderType: BotTpOrderType;
  plannedRiskUsdt: number;
  decimals: number;
  confidenceScore: number | null;
  confidenceTier: BotOpenPosition['confidenceTier'];
  checks?: BrktConfidenceChecks | null;
  oiChange12h?: number | null;
  takerBuyRatio?: number | null;
  createdAt: number;
}

export interface PreflightReport {
  ok: boolean;
  baseUrl: string;
  serverTimeMs: number;
  clockOffsetMs: number;
  walletUsdt: number;
  availableUsdt: number;
  oneWayMode: boolean;
  singleAssetMode: boolean;
  bracketCount: number;
  problems: string[];
}

export interface BinanceTraderOptions {
  apiKey: string;
  apiSecret: string;
  baseUrl?: string;
  pendingFilePath: string;
  now?: () => number;
  syncClock?: () => Promise<void>;
  fetchImpl?: typeof fetch;
  log?: (text: string) => void;
  retryDelaysMs?: readonly number[];
  /** Optional fallback to recompute SL/TP from 1h bars if an orphan b3e_* position survives disk loss. */
  recomputeOrphanLevels?: (
    symbol: string,
    barOpenTime: number,
    side: Side,
  ) => Promise<{
    stopLoss: number;
    takeProfit: number;
    slPct: number;
    tpPct: number;
    decimals: number;
  } | null>;
}

interface RawOrderResp {
  orderId?: number | string;
  clientOrderId?: string;
  status?: string;
  executedQty?: string;
  avgPrice?: string;
  origQty?: string;
  side?: string;
  reduceOnly?: boolean | string;
  closePosition?: boolean | string;
  updateTime?: number;
  time?: number;
}

interface RawAlgoOrderResp {
  algoId?: number | string;
  clientAlgoId?: string;
  actualOrderId?: number | string;
  orderId?: number | string;
  algoStatus?: string;
  status?: string;
  symbol?: string;
  orderType?: string;
  type?: string;
  side?: string;
  triggerPrice?: string;
}

interface RawPositionRisk {
  symbol: string;
  positionAmt: string;
  entryPrice: string;
  markPrice: string;
  unRealizedProfit: string;
  leverage: string;
  isolatedMargin?: string;
  marginType?: string;
}

interface RawBalanceRow {
  asset: string;
  balance: string;
  availableBalance: string;
  crossUnPnl?: string;
}

interface RawUserTrade {
  id: number;
  orderId: number | string;
  symbol: string;
  side: string;
  price: string;
  qty: string;
  realizedPnl: string;
  commission: string;
  commissionAsset: string;
  time: number;
  buyer?: boolean;
}

interface RawIncomeRow {
  symbol?: string;
  incomeType: string;
  income: string;
  asset: string;
  time: number;
  info?: string;
}

interface RawLeverageBracket {
  symbol: string;
  brackets?: { initialLeverage?: number }[];
}

interface RawForceOrder {
  orderId?: number | string;
  symbol?: string;
  autoCloseType?: string;
  time?: number;
}

interface RawExchangeInfoResp {
  symbols?: {
    symbol: string;
    contractType: string;
    quoteAsset: string;
    status: string;
    filters: {
      filterType: string;
      tickSize?: string;
      stepSize?: string;
      minQty?: string;
      maxQty?: string;
      notional?: string;
      minNotional?: string;
    }[];
  }[];
}

interface SymbolPrecision {
  stepDecimals: number;
  priceDecimals: number;
}

const HARD_LOCK_CODES = new Set([-2014, -2015, -4061, -4168]);
const isTerminalZeroFill = (status?: string): boolean =>
  Boolean(status && (status.startsWith('EXPIRED') || status === 'CANCELED'));

/**
 * Signed Binance USDT-M Futures API client isolated from public client.ts scan throttling.
 * Respects only real HTTP 418 IP ban headers so safety-critical SL and emergency close calls never stall.
 */
export class BinanceFuturesClient {
  private readonly apiKey: string;
  private readonly apiSecret: string;
  readonly baseUrl: string;
  private readonly nowFn: () => number;
  private readonly syncClock?: () => Promise<void>;
  private readonly fetchImpl: typeof fetch;
  private ipBannedUntil = 0;

  constructor(options: {
    apiKey: string;
    apiSecret: string;
    baseUrl?: string;
    now?: () => number;
    syncClock?: () => Promise<void>;
    fetchImpl?: typeof fetch;
  }) {
    this.apiKey = options.apiKey;
    this.apiSecret = options.apiSecret;
    this.baseUrl = (options.baseUrl ?? BOT_MAINNET_BASE_URL).replace(/\/+$/, '');
    this.nowFn = options.now ?? (() => Date.now());
    this.syncClock = options.syncClock;
    this.fetchImpl = options.fetchImpl ?? globalThis.fetch;
  }

  async publicGet<T>(path: string, timeoutMs = READ_TIMEOUT_MS): Promise<T> {
    this.assertNotIpBanned();
    return this.executeRequest<T>('GET', `${this.baseUrl}${path}`, false, timeoutMs);
  }

  async signedRequest<T>(
    method: 'GET' | 'POST' | 'DELETE',
    path: string,
    params: Record<string, string | number | boolean | undefined> = {},
    timeoutMs = READ_TIMEOUT_MS,
  ): Promise<T> {
    this.assertNotIpBanned();
    for (let clockAttempt = 0; clockAttempt < 2; clockAttempt++) {
      const query = this.buildSignedQuery(params);
      const url = method === 'POST' ? `${this.baseUrl}${path}` : `${this.baseUrl}${path}?${query}`;
      try {
        return await this.executeRequest<T>(
          method,
          url,
          true,
          timeoutMs,
          method === 'POST' ? query : undefined,
        );
      } catch (error) {
        if (
          clockAttempt === 0 &&
          error instanceof BinanceApiError &&
          error.code === -1021 &&
          this.syncClock
        ) {
          await this.syncClock();
          continue;
        }
        throw error;
      }
    }
    throw new BinanceApiError('Clock resync retry exhausted (-1021)', 400, -1021);
  }

  private assertNotIpBanned(): void {
    const now = this.nowFn();
    if (now < this.ipBannedUntil) {
      throw new BinanceApiError(
        `Binance 418 IP ban active until ${new Date(this.ipBannedUntil).toISOString()}`,
        418,
        null,
      );
    }
  }

  private buildSignedQuery(params: Record<string, string | number | boolean | undefined>): string {
    const pairs: string[] = [];
    for (const [k, v] of Object.entries(params)) {
      if (v === undefined) continue;
      pairs.push(`${encodeURIComponent(k)}=${encodeURIComponent(String(v))}`);
    }
    pairs.push(`recvWindow=${RECV_WINDOW}`);
    pairs.push(`timestamp=${Math.round(this.nowFn())}`);
    const payload = pairs.join('&');
    const signature = createHmac('sha256', this.apiSecret).update(payload).digest('hex');
    return `${payload}&signature=${signature}`;
  }

  private async executeRequest<T>(
    method: 'GET' | 'POST' | 'DELETE',
    url: string,
    signed: boolean,
    timeoutMs: number,
    formBody?: string,
  ): Promise<T> {
    const headers: Record<string, string> = {};
    if (signed) headers['X-MBX-APIKEY'] = this.apiKey;
    if (formBody !== undefined) {
      headers['Content-Type'] = 'application/x-www-form-urlencoded';
    }
    let response: Response;
    try {
      response = await this.fetchImpl(url, {
        method,
        headers,
        body: formBody,
        signal: AbortSignal.timeout(timeoutMs),
      });
    } catch (error) {
      const msg = error instanceof Error ? error.message : String(error);
      const isTimeout =
        (error instanceof Error && (error.name === 'TimeoutError' || error.name === 'AbortError')) ||
        /timeout|timed out|ETIMEDOUT/i.test(msg);
      let path = url;
      try {
        path = new URL(url).pathname;
      } catch {
        // Keep raw URL fallback if malformed in a test.
      }
      throw new BinanceApiError(`Network error (${method} ${path}): ${msg}`, 0, null, isTimeout);
    }

    if (response.status === 418) {
      const retryAfterSec = Number(response.headers.get('retry-after')) || 120;
      this.ipBannedUntil = this.nowFn() + retryAfterSec * 1000;
    }

    const rawText = await response.text();
    let parsed: unknown = null;
    if (rawText) {
      try {
        parsed = JSON.parse(rawText);
      } catch {
        parsed = null;
      }
    }

    if (response.ok) return parsed as T;

    const obj = typeof parsed === 'object' && parsed !== null ? (parsed as Record<string, unknown>) : null;
    const code = typeof obj?.code === 'number' ? obj.code : null;
    const msg = typeof obj?.msg === 'string' ? obj.msg : rawText || `HTTP ${response.status}`;
    const isTimeout = response.status === 408 || response.status === 504 || code === -1007 || code === -1001;
    throw new BinanceApiError(
      code !== null ? `Binance ${code}: ${msg}` : `Binance HTTP ${response.status}: ${msg}`,
      response.status,
      code,
      isTimeout,
    );
  }
}

/**
 * Production Binance USDT-M Futures execution engine implementing LiveBotExecutor.
 * Handles isolated margin, leverage brackets, write-ahead pending crash recovery,
 * MARK_PRICE STOP_MARKET (priceProtect=FALSE), LIMIT/MARKET TP, and 7-day paginated reconciliation.
 */
export class BinanceTrader implements LiveBotExecutor {
  readonly client: BinanceFuturesClient;
  private readonly pendingFilePath: string;
  private readonly nowFn: () => number;
  private readonly log: (text: string) => void;
  private readonly retryDelaysMs: readonly number[];
  private readonly recomputeOrphanLevels?: BinanceTraderOptions['recomputeOrphanLevels'];

  private inFlight = false;
  private leverageBrackets = new Map<string, number>();
  private bracketsLoadedAt = 0;
  private symbolPrecision = new Map<string, SymbolPrecision>();
  private symbolPrecisionLoadedAt = 0;
  private lastIdleBalanceAt = 0;
  private lastBalance: { walletUsdt: number; freeMarginUsdt: number; unrealizedPnlUsdt: number } = {
    walletUsdt: 0,
    freeMarginUsdt: 0,
    unrealizedPnlUsdt: 0,
  };
  /** Tracks order/algo metadata per managed open symbol for exact fill attribution. */
  private readonly orderMeta = new Map<
    string,
    {
      entryOrderId: string | null;
      slClientId: string;
      slAlgoId: string | null;
      tpClientId: string;
      tpOrderId: string | null;
      tpAlgoId: string | null;
      stepDecimals: number;
    }
  >();

  constructor(options: BinanceTraderOptions) {
    this.client = new BinanceFuturesClient({
      apiKey: options.apiKey,
      apiSecret: options.apiSecret,
      baseUrl: options.baseUrl ?? BOT_MAINNET_BASE_URL,
      now: options.now,
      syncClock: options.syncClock,
      fetchImpl: options.fetchImpl,
    });
    this.pendingFilePath = options.pendingFilePath;
    this.nowFn = options.now ?? (() => Date.now());
    this.log = options.log ?? (() => {});
    this.retryDelaysMs = options.retryDelaysMs ?? DEFAULT_RETRY_DELAYS_MS;
    this.recomputeOrphanLevels = options.recomputeOrphanLevels;
  }

  hasInFlightOrder(): boolean {
    return this.inFlight;
  }

  hasPendingEntries(): boolean {
    return Object.keys(this.readPendingFile()).length > 0;
  }

  /** Fetches live Futures USDT wallet and free margin on demand (used on mode switch and pre-:00 sync). */
  async fetchBalance(): Promise<{ walletUsdt: number; freeMarginUsdt: number }> {
    const bal = await this.fetchBalanceSummary();
    this.lastBalance = bal;
    this.lastIdleBalanceAt = this.nowFn();
    return bal;
  }

  /** Strictly read-only preflight check used by npm run bot:check (Mainnet-safe). */
  async checkAccountPreflight(): Promise<PreflightReport> {
    const problems: string[] = [];
    const localBefore = this.nowFn();
    const timeResp = await this.client.publicGet<{ serverTime: number }>('/fapi/v1/time');
    const clockOffsetMs = Math.round(timeResp.serverTime - (localBefore + this.nowFn()) / 2);

    const [balances, dual, multiAssets, brackets] = await Promise.all([
      this.client.signedRequest<RawBalanceRow[]>('GET', '/fapi/v2/balance'),
      this.client.signedRequest<{ dualSidePosition: boolean }>('GET', '/fapi/v1/positionSide/dual'),
      this.client.signedRequest<{ multiAssetsMargin: boolean }>('GET', '/fapi/v1/multiAssetsMargin'),
      this.client.signedRequest<RawLeverageBracket[]>('GET', '/fapi/v1/leverageBracket'),
    ]);

    const usdt = balances.find((b) => b.asset === 'USDT');
    const walletUsdt = Number(usdt?.balance ?? 0);
    const availableUsdt = Number(usdt?.availableBalance ?? 0);
    const oneWayMode = dual.dualSidePosition === false;
    const singleAssetMode = multiAssets.multiAssetsMargin === false;

    if (!oneWayMode) problems.push('Account is in Hedge Mode: switch Binance Futures to One-Way Mode.');
    if (!singleAssetMode) {
      problems.push(
        'Account is in Multi-Assets Mode: switch Binance Futures to Single-Asset Mode (required for Isolated margin).',
      );
    }
    if (Math.abs(clockOffsetMs) > 5_000) {
      problems.push(`Local clock differs from Binance server time by ${clockOffsetMs}ms.`);
    }

    return {
      ok: problems.length === 0,
      baseUrl: this.client.baseUrl,
      serverTimeMs: timeResp.serverTime,
      clockOffsetMs,
      walletUsdt: round2(walletUsdt),
      availableUsdt: round2(availableUsdt),
      oneWayMode,
      singleAssetMode,
      bracketCount: Array.isArray(brackets) ? brackets.length : 0,
      problems,
    };
  }

  /** Resolves daily-cached max allowed leverage for [symbol] via signed GET /fapi/v1/leverageBracket. */
  async getSymbolMaxLeverage(symbol: string, now = this.nowFn()): Promise<number> {
    if (this.bracketsLoadedAt === 0 || Math.abs(now - this.bracketsLoadedAt) >= LEVERAGE_BRACKET_TTL_MS) {
      try {
        const rows = await this.retryPreEntry(() =>
          this.client.signedRequest<RawLeverageBracket[]>('GET', '/fapi/v1/leverageBracket'),
        );
        const next = new Map<string, number>();
        if (Array.isArray(rows)) {
          for (const row of rows) {
            const maxLev = Number(row.brackets?.[0]?.initialLeverage);
            if (row.symbol && Number.isFinite(maxLev) && maxLev >= 1) next.set(row.symbol, maxLev);
          }
        }
        if (next.size > 0) {
          this.leverageBrackets = next;
          this.bracketsLoadedAt = now;
        }
      } catch (error) {
        this.log(`leverageBracket refresh failed: ${messageOf(error)}`);
      }
    }
    return this.leverageBrackets.get(symbol) ?? 5;
  }

  /**
   * Executes the exact 6-step Binance USDT-M Futures entry sequence:
   * 1. Clean-symbol check (0 pos, 0 openOrders, 0 openAlgoOrders, entry ID not already filled/expired)
   * 2. ISOLATED margin + clamped leverage
   * 3. Synchronous write-ahead .local/bot-pending.json
   * 4. LIMIT FOK entry with newOrderRespType=RESULT (+ single-pass order verification on timeout)
   * 5. STOP_MARKET SL FIRST (MARK_PRICE, closePosition=true, priceProtect=FALSE)
   * 6. LIMIT (reduceOnly=true) or TAKE_PROFIT_MARKET TP
   */
  async openPosition(input: {
    candidate: BotSignalCandidate;
    qty: number;
    stepDecimals: number;
    leverage: BotLeverage;
    tpOrderType: BotTpOrderType;
    plannedRiskUsdt: number;
    lotRules: DualLotRules;
    limitPrice: number;
    now: number;
  }): Promise<LiveEntryResult | LiveEntryFailure> {
    const { candidate, qty, stepDecimals, leverage, tpOrderType, plannedRiskUsdt, limitPrice, now } = input;
    const { symbol, side, decimals } = candidate;
    const barOpenSec = Math.floor(candidate.barOpenTime / 1000);
    const entryClientId = buildCompactClientId('e', symbol, barOpenSec);
    const slClientId = buildCompactClientId('s', symbol, barOpenSec);
    const tpClientId = buildCompactClientId('t', symbol, barOpenSec);
    const tradeId = `live_${symbol}_${barOpenSec}`;
    const entrySide = side === 'LONG' ? 'BUY' : 'SELL';
    const exitSide = side === 'LONG' ? 'SELL' : 'BUY';

    this.inFlight = true;
    try {
      // Step 1: Pre-entry clean-symbol check (prevents -4047, -4130, and never stomps manual positions).
      const clean = await this.checkCleanSymbol(symbol, entryClientId);
      if (!clean.ok) return clean.failure;

      // Step 2: Set ISOLATED margin (ignore -4046) and clamped leverage when not already confirmed by Step 1.
      const maxLev = await this.getSymbolMaxLeverage(symbol, now);
      const effectiveLev = Math.min(leverage, maxLev) as BotLeverage;
      const alreadyIsolated = clean.risk?.marginType?.toUpperCase() === 'ISOLATED';
      if (!alreadyIsolated) {
        try {
          await this.retryPreEntry(() =>
            this.client.signedRequest(
              'POST',
              '/fapi/v1/marginType',
              { symbol, marginType: 'ISOLATED' },
              SAFETY_TIMEOUT_MS,
            ),
          );
        } catch (error) {
          if (error instanceof BinanceApiError && error.code === -4046) {
            // Already ISOLATED.
          } else {
            return this.classifyPreEntryError(error);
          }
        }
      }
      const currentLev = Number(clean.risk?.leverage);
      const alreadyTargetLev = Number.isFinite(currentLev) && currentLev === effectiveLev;
      if (!alreadyTargetLev) {
        try {
          await this.retryPreEntry(() =>
            this.client.signedRequest(
              'POST',
              '/fapi/v1/leverage',
              { symbol, leverage: effectiveLev },
              SAFETY_TIMEOUT_MS,
            ),
          );
        } catch (error) {
          return this.classifyPreEntryError(error);
        }
      }

      // Step 3: Synchronous write-ahead intent BEFORE placing entry order.
      const pending: PendingBotEntry = {
        tradeId,
        symbol,
        side,
        barOpenTime: candidate.barOpenTime,
        entryClientId,
        slClientId,
        tpClientId,
        qty,
        stepDecimals,
        entrySignal: candidate.entryPrice,
        stopLoss: candidate.stopLoss,
        takeProfit: candidate.takeProfit,
        slPct: candidate.slPct,
        tpPct: candidate.tpPct,
        atrMult: candidate.atrMult,
        rr: candidate.rr,
        leverage: effectiveLev,
        tpOrderType,
        plannedRiskUsdt,
        decimals,
        confidenceScore: candidate.confidence.score,
        confidenceTier: candidate.confidence.tier,
        checks: { ...candidate.confidence.checks },
        oiChange12h:
          typeof candidate.brkt3.oiChange12h === 'number' && Number.isFinite(candidate.brkt3.oiChange12h)
            ? round4(candidate.brkt3.oiChange12h)
            : null,
        takerBuyRatio:
          typeof candidate.brkt3.takerBuyRatio === 'number' && Number.isFinite(candidate.brkt3.takerBuyRatio)
            ? round4(candidate.brkt3.takerBuyRatio)
            : null,
        createdAt: now,
      };
      this.savePendingEntry(pending);

      // Step 4: LIMIT FOK entry with newOrderRespType=RESULT (+ single-pass verification on timeout/missing avgPrice).
      let entryOrder: RawOrderResp | null = null;
      let needsVerify = false;
      try {
        entryOrder = await this.client.signedRequest<RawOrderResp>(
          'POST',
          '/fapi/v1/order',
          {
            symbol,
            side: entrySide,
            type: 'LIMIT',
            timeInForce: 'FOK',
            quantity: formatQty(qty, stepDecimals),
            price: formatPrice(limitPrice, decimals),
            newClientOrderId: entryClientId,
            newOrderRespType: 'RESULT',
          },
          SAFETY_TIMEOUT_MS,
        );
      } catch (error) {
        if (error instanceof BinanceApiError) {
          if (error.code === -5021) {
            this.removePendingEntry(symbol);
            return {
              ok: false,
              kind: 'SKIP',
              reason: `FOK unfilled beyond maxDrift (cap ${formatPrice(limitPrice, decimals)}, -5021)`,
            };
          }
          if (error.code === -4016 || error.code === -4024) {
            this.removePendingEntry(symbol);
            return {
              ok: false,
              kind: 'SKIP',
              reason: `FOK limit ${formatPrice(limitPrice, decimals)} outside Binance PERCENT_PRICE band (${error.code})`,
            };
          }
          if (error.code === -2019) {
            this.removePendingEntry(symbol);
            return { ok: false, kind: 'MARGIN', reason: error.message };
          }
          if (error.code !== null && HARD_LOCK_CODES.has(error.code)) {
            this.removePendingEntry(symbol);
            return { ok: false, kind: 'LOCK', reason: error.message };
          }
          if (!error.isTimeout && error.status >= 400 && error.status < 500) {
            this.removePendingEntry(symbol);
            return { ok: false, kind: 'ERROR', reason: error.message };
          }
        }
        // Timeout or 5xx: verify order once before ever assuming unfilled!
        needsVerify = true;
      }

      let filledQty = Number(entryOrder?.executedQty ?? 0);
      let fillPrice = Number(entryOrder?.avgPrice ?? 0);

      if (!needsVerify && filledQty <= 0 && isTerminalZeroFill(entryOrder?.status)) {
        this.removePendingEntry(symbol);
        return {
          ok: false,
          kind: 'SKIP',
          reason: `FOK unfilled beyond maxDrift (cap ${formatPrice(limitPrice, decimals)})`,
        };
      }

      if (needsVerify || filledQty <= 0 || fillPrice <= 0) {
        const verified = await this.verifyEntryOrder(symbol, entryClientId);
        if (verified) {
          const verifiedQty = Number(verified.executedQty ?? 0);
          const verifiedPrice = Number(verified.avgPrice ?? 0);
          entryOrder = verified;
          if (verifiedQty > 0) filledQty = verifiedQty;
          if (verifiedPrice > 0) fillPrice = verifiedPrice;
        }
      }

      if (filledQty <= 0 && isTerminalZeroFill(entryOrder?.status)) {
        this.removePendingEntry(symbol);
        return {
          ok: false,
          kind: 'SKIP',
          reason: `FOK unfilled beyond maxDrift (cap ${formatPrice(limitPrice, decimals)})`,
        };
      }

      if (filledQty <= 0) {
        let posCheckOk = false;
        let riskRow: RawPositionRisk | null = null;
        try {
          riskRow = await this.fetchSymbolPosition(symbol);
          posCheckOk = true;
        } catch {
          posCheckOk = false;
        }
        const posAmt = Math.abs(Number(riskRow?.positionAmt ?? 0));
        if (posCheckOk && posAmt > 0) {
          filledQty = posAmt;
          fillPrice = Number(riskRow?.entryPrice ?? candidate.livePrice) || candidate.livePrice;
        } else {
          // Keep bot-pending.json intact when both verifiers failed so reconcile() self-heals within 30s.
          if (posCheckOk) this.removePendingEntry(symbol);
          return {
            ok: false,
            kind: 'ERROR',
            reason: `Entry order ${entryClientId} did not fill (status=${entryOrder?.status ?? 'UNKNOWN'})`,
          };
        }
      }
      if (fillPrice <= 0) fillPrice = candidate.livePrice;

      const actualRiskUsdt = Math.max(1e-9, filledQty * Math.abs(fillPrice - candidate.stopLoss));
      const marginUsdt = (filledQty * fillPrice) / effectiveLev;
      const entryOrderId = entryOrder?.orderId !== undefined ? String(entryOrder.orderId) : null;
      const basePosition: BotOpenPosition = {
        tradeId,
        mode: 'LIVE',
        symbol,
        side,
        openedAt: now,
        barOpenTime: candidate.barOpenTime,
        qty: filledQty,
        initialQty: filledQty,
        stepDecimals,
        entryOrderId,
        slAlgoId: null,
        tpOrderId: null,
        tpAlgoId: null,
        entrySignal: candidate.entryPrice,
        fillPrice,
        markPrice: fillPrice,
        stopLoss: candidate.stopLoss,
        takeProfit: candidate.takeProfit,
        slPct: candidate.slPct,
        tpPct: candidate.tpPct,
        atrMult: candidate.atrMult,
        rr: candidate.rr,
        leverage: effectiveLev,
        plannedRiskUsdt: round4(plannedRiskUsdt),
        actualRiskUsdt: round4(actualRiskUsdt),
        marginUsdt: round4(marginUsdt),
        unrealizedPnlUsdt: 0,
        unrealizedR: 0,
        slArmed: false,
        tpArmed: false,
        tpOrderType,
        decimals,
        confidenceScore: candidate.confidence.score,
        confidenceTier: candidate.confidence.tier,
        checks: { ...candidate.confidence.checks },
        oiChange12h:
          typeof candidate.brkt3.oiChange12h === 'number' && Number.isFinite(candidate.brkt3.oiChange12h)
            ? round4(candidate.brkt3.oiChange12h)
            : null,
        takerBuyRatio:
          typeof candidate.brkt3.takerBuyRatio === 'number' && Number.isFinite(candidate.brkt3.takerBuyRatio)
            ? round4(candidate.brkt3.takerBuyRatio)
            : null,
      };
      this.orderMeta.set(symbol, {
        entryOrderId,
        slClientId,
        slAlgoId: null,
        tpClientId,
        tpOrderId: null,
        tpAlgoId: null,
        stepDecimals,
      });

      // Step 5: Stop Loss FIRST (STOP_MARKET, MARK_PRICE, closePosition=true, priceProtect=FALSE).
      const slOutcome = await this.armStopLossWithFailsafe(
        basePosition,
        slClientId,
        exitSide,
        stepDecimals,
        now,
      );
      if (!slOutcome.ok) {
        if (!slOutcome.failure.unprotectedPosition && slOutcome.failure.closedTrade !== undefined) {
          this.removePendingEntry(symbol);
          this.orderMeta.delete(symbol);
        }
        return slOutcome.failure;
      }
      basePosition.slArmed = true;
      basePosition.slAlgoId = slOutcome.algoId;
      const meta = this.orderMeta.get(symbol)!;
      meta.slAlgoId = slOutcome.algoId;
      meta.slClientId = slOutcome.clientId;

      // Step 6: Take Profit (LIMIT reduceOnly=true default, or TAKE_PROFIT_MARKET).
      const tpOutcome = await this.armTakeProfit(basePosition, tpClientId, exitSide, stepDecimals, now);
      if (tpOutcome.kind !== 'ALREADY_CLOSED' || tpOutcome.closedTrade !== undefined) {
        this.removePendingEntry(symbol);
      }

      if (tpOutcome.kind === 'ALREADY_CLOSED') {
        if (tpOutcome.closedTrade !== undefined) {
          this.orderMeta.delete(symbol);
        }
        return {
          ok: false,
          kind: 'IMMEDIATE_SL',
          reason: tpOutcome.reason,
          closedTrade: tpOutcome.closedTrade,
        };
      }
      if (tpOutcome.kind === 'ARMED') {
        basePosition.tpArmed = true;
        basePosition.tpOrderType = tpOutcome.effectiveTpOrderType;
        basePosition.tpOrderId = tpOutcome.orderId;
        basePosition.tpAlgoId = tpOutcome.algoId;
        meta.tpOrderId = tpOutcome.orderId;
        meta.tpAlgoId = tpOutcome.algoId;
        meta.tpClientId = tpOutcome.clientId;
        if (tpOutcome.fallbackNote) {
          this.log(`${symbol}: ${tpOutcome.fallbackNote}`);
        }
        return { ok: true, position: basePosition };
      }
      // TP failed after retries: keep SL armed and retry TP on next reconcile!
      basePosition.tpArmed = false;
      return { ok: true, position: basePosition, tpWarning: tpOutcome.warning };
    } finally {
      this.inFlight = false;
    }
  }

  /** Manually closes an open live position and reconciles its exact fills, fees, and funding. */
  async closePositionManual(position: BotOpenPosition, now: number): Promise<BotClosedTrade | null> {
    this.inFlight = true;
    try {
      const exitSide = position.side === 'LONG' ? 'SELL' : 'BUY';
      const stepDecimals = await this.resolveStepDecimals(position.symbol, position, now);
      const risk = await this.fetchSymbolPosition(position.symbol);
      const rawAmt = Number(risk?.positionAmt ?? 0);
      const liveQty = Math.abs(rawAmt);
      const sameSide = exitSide === 'SELL' ? rawAmt > 0 : rawAmt < 0;
      let closeOrderId: string | null = null;
      let flippedOpposite = false;

      if (liveQty > 0 && !sameSide) {
        // User already closed the bot position and manually opened the opposite direction:
        // leave the user's opposite-side orders untouched and reconcile the bot trade.
        flippedOpposite = true;
      } else if (liveQty > 0 && sameSide) {
        // Cancel only regular open orders before MARKET close so any live algo SL stays active if close fails.
        const regCancel = await this.cancelRegularSymbolOrders(position.symbol, true);
        let regCancelOk = regCancel.ok;
        if (!regCancel.ok) {
          this.log(`Manual close regular cancel warning on ${position.symbol}: ${regCancel.error}`);
        }
        try {
          const resp = await this.client.signedRequest<RawOrderResp>(
            'POST',
            '/fapi/v1/order',
            {
              symbol: position.symbol,
              side: exitSide,
              type: 'MARKET',
              quantity: formatQty(liveQty, stepDecimals),
              reduceOnly: 'true',
              newOrderRespType: 'RESULT',
            },
            SAFETY_TIMEOUT_MS,
          );
          if (resp.orderId !== undefined) closeOrderId = String(resp.orderId);
        } catch (error) {
          if (!(error instanceof BinanceApiError && error.code === -2022)) throw error;
          const check = await this.fetchSymbolPositionChecked(position.symbol);
          if (!check.ok) throw error;
          const afterRaw = Number(check.risk?.positionAmt ?? 0);
          const afterQty = Math.abs(afterRaw);
          const afterSameSide = exitSide === 'SELL' ? afterRaw > 0 : afterRaw < 0;
          if (afterQty > 0 && !afterSameSide) {
            flippedOpposite = true;
          } else if (afterQty > 0 && afterSameSide) {
            const retryRegCancel = await this.cancelRegularSymbolOrders(position.symbol, true);
            regCancelOk = retryRegCancel.ok;
            try {
              const retryResp = await this.client.signedRequest<RawOrderResp>(
                'POST',
                '/fapi/v1/order',
                {
                  symbol: position.symbol,
                  side: exitSide,
                  type: 'MARKET',
                  quantity: formatQty(afterQty, stepDecimals),
                  reduceOnly: 'true',
                  newOrderRespType: 'RESULT',
                },
                SAFETY_TIMEOUT_MS,
              );
              if (retryResp.orderId !== undefined) closeOrderId = String(retryResp.orderId);
            } catch (retryError) {
              if (!(retryError instanceof BinanceApiError && retryError.code === -2022)) throw retryError;
              const finalCheck = await this.fetchSymbolPositionChecked(position.symbol);
              if (!finalCheck.ok) throw retryError;
              const finalRaw = Number(finalCheck.risk?.positionAmt ?? 0);
              const finalQty = Math.abs(finalRaw);
              const finalSameSide = exitSide === 'SELL' ? finalRaw > 0 : finalRaw < 0;
              if (finalQty > 0 && finalSameSide) throw retryError;
              if (finalQty > 0 && !finalSameSide) flippedOpposite = true;
            }
          }
        }
        if (!flippedOpposite) {
          const postCancel = regCancelOk
            ? await this.cancelAlgoSymbolOrders(position.symbol)
            : await this.cancelAllSymbolOrders(position.symbol);
          if (!postCancel.ok) {
            this.log(`Manual close post-close cancel warning on ${position.symbol}: ${postCancel.error}`);
          }
        }
      } else {
        const cancelRes = await this.cancelAllSymbolOrders(position.symbol);
        if (!cancelRes.ok) {
          this.log(`Manual close cancel warning on ${position.symbol}: ${cancelRes.error}`);
        }
      }

      const closed = await this.reconcileClosedTrade(
        position,
        closeOrderId ? 'MANUAL_CLOSE' : null,
        closeOrderId,
        now,
      );
      this.orderMeta.delete(position.symbol);
      this.removePendingEntry(position.symbol);
      return closed;
    } finally {
      this.inFlight = false;
    }
  }

  /**
   * Startup crash recovery running before any new :00 bar check:
   * - Replays .local/bot-pending.json entries
   * - Scans positionRisk for non-zero symbols, checking openAlgoOrders/openOrders for b3s_/b3t_ FIRST,
   *   then paginating allOrders backwards in 7d chunks up to 30d for b3e_* orphans
   * - Arms missing SL/TP (checking markPrice first) or emergency-closes unrecoverable orphans
   * - Settles any saved positions closed while offline.
   */
  async startupRecover(
    savedOpen: readonly BotOpenPosition[],
    now: number,
    knownClosedTradeIds?: ReadonlySet<string>,
  ): Promise<LiveReconcileOutput> {
    const errors: LiveReconcileOutput['errors'] = [];
    const closedTrades: BotClosedTrade[] = [];
    let lockReason: string | null = null;

    const pendingMap = this.readPendingFile();
    let bal: { walletUsdt: number; freeMarginUsdt: number; unrealizedPnlUsdt: number };
    let allPositions: RawPositionRisk[];
    try {
      [bal, allPositions] = await Promise.all([
        this.fetchBalanceSummary(),
        this.client.signedRequest<RawPositionRisk[]>('GET', '/fapi/v2/positionRisk'),
      ]);
    } catch (error) {
      if (error instanceof BinanceApiError && error.code !== null && HARD_LOCK_CODES.has(error.code)) {
        return this.handleReconcileError(error, savedOpen, true);
      }
      throw error;
    }
    this.lastBalance = bal;
    await this.getSymbolMaxLeverage('', now);

    const nonZeroBySymbol = new Map<string, RawPositionRisk>();
    for (const row of allPositions) {
      if (Math.abs(Number(row.positionAmt)) > 0) nonZeroBySymbol.set(row.symbol, row);
    }

    const managed = new Map<string, BotOpenPosition>();
    for (const pos of savedOpen) managed.set(pos.symbol, { ...pos });

    // 1. Replay .local/bot-pending.json write-ahead intents (defer disk removal until Steps 1-3 succeed).
    let recoveryIncomplete = false;
    let authHardLock = false;
    const pendingToRemove: string[] = [];
    for (const pending of Object.values(pendingMap)) {
      if (managed.has(pending.symbol)) {
        pendingToRemove.push(pending.symbol);
        continue;
      }
      if (knownClosedTradeIds?.has(pending.tradeId)) {
        pendingToRemove.push(pending.symbol);
        continue;
      }
      const risk = nonZeroBySymbol.get(pending.symbol);
      if (!risk) {
        let entryOrder: RawOrderResp | null = null;
        try {
          entryOrder = await this.client.signedRequest<RawOrderResp>(
            'GET',
            '/fapi/v1/order',
            { symbol: pending.symbol, origClientOrderId: pending.entryClientId },
            SAFETY_TIMEOUT_MS,
          );
        } catch (error) {
          if (error instanceof BinanceApiError && error.code === -2013) {
            pendingToRemove.push(pending.symbol);
          } else {
            recoveryIncomplete = true;
            if (error instanceof BinanceApiError && error.code !== null && HARD_LOCK_CODES.has(error.code)) {
              authHardLock = true;
              lockReason ??= `Binance auth/mode error: ${messageOf(error)}`;
            }
            errors.push({
              key: `pending:${pending.symbol}:${pending.barOpenTime}`,
              symbol: pending.symbol,
              title: 'Pending entry recovery failed',
              detail: messageOf(error),
            });
          }
          continue;
        }
        const filledQty = Number(entryOrder?.executedQty ?? 0);
        if (filledQty > 0) {
          const fillPrice = Number(entryOrder?.avgPrice ?? 0) || pending.entrySignal;
          const entryOrderId = entryOrder?.orderId !== undefined ? String(entryOrder.orderId) : null;
          const actualRisk = Math.max(1e-9, filledQty * Math.abs(fillPrice - pending.stopLoss));
          const cancelRes = await this.cancelAllSymbolOrders(pending.symbol);
          if (!cancelRes.ok) {
            errors.push({
              key: `cancel:${pending.symbol}:${pending.barOpenTime}`,
              symbol: pending.symbol,
              title: 'Orphan order cancel failed',
              detail: cancelRes.error ?? `Failed to cancel remaining orders on ${pending.symbol}`,
            });
          }
          const pendingPos: BotOpenPosition = {
            tradeId: pending.tradeId,
            mode: 'LIVE',
            symbol: pending.symbol,
            side: pending.side,
            openedAt: pending.createdAt,
            barOpenTime: pending.barOpenTime,
            qty: filledQty,
            initialQty: filledQty,
            stepDecimals: pending.stepDecimals,
            entryOrderId,
            slAlgoId: null,
            tpOrderId: null,
            tpAlgoId: null,
            entrySignal: pending.entrySignal,
            fillPrice,
            markPrice: fillPrice,
            stopLoss: pending.stopLoss,
            takeProfit: pending.takeProfit,
            slPct: pending.slPct,
            tpPct: pending.tpPct,
            ...(pending.atrMult !== undefined ? { atrMult: pending.atrMult } : {}),
            ...(pending.rr !== undefined ? { rr: pending.rr } : {}),
            leverage: pending.leverage,
            plannedRiskUsdt: round4(pending.plannedRiskUsdt),
            actualRiskUsdt: round4(actualRisk),
            marginUsdt: round4((filledQty * fillPrice) / pending.leverage),
            unrealizedPnlUsdt: 0,
            unrealizedR: 0,
            slArmed: false,
            tpArmed: false,
            tpOrderType: pending.tpOrderType,
            decimals: pending.decimals,
            confidenceScore: pending.confidenceScore,
            confidenceTier: pending.confidenceTier,
            checks: pending.checks ?? null,
            oiChange12h: pending.oiChange12h ?? null,
            takerBuyRatio: pending.takerBuyRatio ?? null,
          };
          const existingMeta = this.orderMeta.get(pending.symbol);
          const prevMeta =
            existingMeta && isSameBarClientId(existingMeta.slClientId, pending.slClientId)
              ? existingMeta
              : undefined;
          this.orderMeta.set(pending.symbol, {
            entryOrderId: prevMeta?.entryOrderId ?? entryOrderId,
            slClientId: prevMeta?.slClientId ?? pending.slClientId,
            slAlgoId: prevMeta?.slAlgoId ?? null,
            tpClientId: prevMeta?.tpClientId ?? pending.tpClientId,
            tpOrderId: prevMeta?.tpOrderId ?? null,
            tpAlgoId: prevMeta?.tpAlgoId ?? null,
            stepDecimals: prevMeta?.stepDecimals ?? pending.stepDecimals,
          });
          try {
            const closed = await this.reconcileClosedTrade(pendingPos, null, null, now);
            closedTrades.push(closed);
            pendingToRemove.push(pending.symbol);
            this.orderMeta.delete(pending.symbol);
          } catch (error) {
            recoveryIncomplete = true;
            if (error instanceof BinanceApiError && error.code !== null && HARD_LOCK_CODES.has(error.code)) {
              authHardLock = true;
              lockReason ??= `Binance auth/mode error: ${messageOf(error)}`;
            }
            if (!prevMeta) this.orderMeta.delete(pending.symbol);
            errors.push({
              key: `pending-reconcile:${pending.symbol}:${pending.barOpenTime}`,
              symbol: pending.symbol,
              title: 'Pending trade reconcile failed',
              detail: messageOf(error),
            });
          }
          continue;
        }
        pendingToRemove.push(pending.symbol);
        continue;
      }
      const filledQty = Math.abs(Number(risk.positionAmt));
      const fillPrice = Number(risk.entryPrice) || pending.entrySignal;
      const actualRisk = Math.max(1e-9, filledQty * Math.abs(fillPrice - pending.stopLoss));
      managed.set(pending.symbol, {
        tradeId: pending.tradeId,
        mode: 'LIVE',
        symbol: pending.symbol,
        side: pending.side,
        openedAt: pending.createdAt,
        barOpenTime: pending.barOpenTime,
        qty: filledQty,
        initialQty: filledQty,
        stepDecimals: pending.stepDecimals,
        entryOrderId: null,
        slAlgoId: null,
        tpOrderId: null,
        tpAlgoId: null,
        entrySignal: pending.entrySignal,
        fillPrice,
        markPrice: Number(risk.markPrice) || fillPrice,
        stopLoss: pending.stopLoss,
        takeProfit: pending.takeProfit,
        slPct: pending.slPct,
        tpPct: pending.tpPct,
        ...(pending.atrMult !== undefined ? { atrMult: pending.atrMult } : {}),
        ...(pending.rr !== undefined ? { rr: pending.rr } : {}),
        leverage: pending.leverage,
        plannedRiskUsdt: round4(pending.plannedRiskUsdt),
        actualRiskUsdt: round4(actualRisk),
        marginUsdt: round4((filledQty * fillPrice) / pending.leverage),
        unrealizedPnlUsdt: round2(Number(risk.unRealizedProfit) || 0),
        unrealizedR: round4((Number(risk.unRealizedProfit) || 0) / actualRisk),
        slArmed: false,
        tpArmed: false,
        tpOrderType: pending.tpOrderType,
        decimals: pending.decimals,
        confidenceScore: pending.confidenceScore,
        confidenceTier: pending.confidenceTier,
        checks: pending.checks ?? null,
        oiChange12h: pending.oiChange12h ?? null,
        takerBuyRatio: pending.takerBuyRatio ?? null,
      });
      const existingOpenMeta = this.orderMeta.get(pending.symbol);
      const prevOpenMeta =
        existingOpenMeta && isSameBarClientId(existingOpenMeta.slClientId, pending.slClientId)
          ? existingOpenMeta
          : undefined;
      this.orderMeta.set(pending.symbol, {
        entryOrderId: prevOpenMeta?.entryOrderId ?? null,
        slClientId: prevOpenMeta?.slClientId ?? pending.slClientId,
        slAlgoId: prevOpenMeta?.slAlgoId ?? null,
        tpClientId: prevOpenMeta?.tpClientId ?? pending.tpClientId,
        tpOrderId: prevOpenMeta?.tpOrderId ?? null,
        tpAlgoId: prevOpenMeta?.tpAlgoId ?? null,
        stepDecimals: prevOpenMeta?.stepDecimals ?? pending.stepDecimals,
      });
      pendingToRemove.push(pending.symbol);
    }

    // 2. Detect crash-orphaned bot positions (even >7d old!) on Binance not present in managed map.
    const failedStep2Orphans = new Set<string>();
    for (const [symbol, risk] of nonZeroBySymbol) {
      if (managed.has(symbol)) continue;
      let detected: Awaited<ReturnType<BinanceTrader['detectOrphanBotPosition']>> = null;
      try {
        detected = await this.detectOrphanBotPosition(symbol, risk, now, knownClosedTradeIds);
      } catch (error) {
        recoveryIncomplete = true;
        if (error instanceof BinanceApiError && error.code !== null && HARD_LOCK_CODES.has(error.code)) {
          authHardLock = true;
          lockReason ??= `Binance auth/mode error: ${messageOf(error)}`;
        }
        errors.push({
          key: `orphan-detect:${symbol}:${Math.floor(now / 3_600_000)}`,
          symbol,
          title: 'Orphan position check failed',
          detail: messageOf(error),
        });
        continue;
      }
      if (!detected) continue; // Unrelated manual position -> leave untouched!

      if (detected.stopLoss !== null && detected.takeProfit !== null) {
        managed.set(symbol, detected.position);
      } else {
        // Disk wiped / no SL/TP recoverable -> cancel regular open orders only (preserve any live algo SL
        // until market close succeeds), immediately emergency-close, and hard-lock!
        const exitSide = detected.position.side === 'LONG' ? 'SELL' : 'BUY';
        let orphanStepDecimals = detected.position.stepDecimals ?? 3;
        try {
          orphanStepDecimals = await this.resolveStepDecimals(symbol, detected.position, now);
        } catch (error) {
          this.log(`Orphan step decimals lookup failed on ${symbol}: ${messageOf(error)}`);
        }
        const regCancel = await this.cancelRegularSymbolOrders(symbol, false);
        if (!regCancel.ok) {
          errors.push({
            key: `cancel-reg:${symbol}:${detected.position.barOpenTime}`,
            symbol,
            title: 'Orphan order cancel failed',
            detail: regCancel.error ?? `Failed to cancel open orders on ${symbol}`,
          });
        }
        const emClose = await this.emergencyMarketClose(
          symbol,
          exitSide,
          Math.abs(Number(risk.positionAmt)),
          orphanStepDecimals,
        );
        if (emClose.closed) {
          lockReason ??= `Unrecoverable orphan bot position on ${symbol}: emergency closed and locked`;
          const algoCancel = await this.cancelAlgoSymbolOrders(symbol);
          if (!algoCancel.ok) {
            errors.push({
              key: `cancel-algo:${symbol}:${detected.position.barOpenTime}`,
              symbol,
              title: 'Orphan order cancel failed',
              detail: algoCancel.error ?? `Failed to cancel algo orders on ${symbol}`,
            });
          }
          try {
            const closed = await this.reconcileClosedTrade(
              detected.position,
              emClose.orderId ? 'EMERGENCY_CLOSE' : null,
              emClose.orderId,
              now,
            );
            closedTrades.push(closed);
          } catch (error) {
            errors.push({
              key: `orphan-reconcile:${symbol}:${detected.position.barOpenTime}`,
              symbol,
              title: 'Orphan close fill reconcile failed',
              detail: messageOf(error),
            });
            closedTrades.push(
              this.buildFallbackClosedTrade(detected.position, 'EMERGENCY_CLOSE', emClose.orderId, now),
            );
          }
        } else {
          lockReason ??= `Unrecoverable orphan bot position on ${symbol}: emergency close failed; locked and retrying on reconcile`;
          failedStep2Orphans.add(symbol);
          managed.set(symbol, { ...detected.position, slArmed: false, tpArmed: false });
        }
      }
    }

    // 3. Reconcile all managed symbols (settle closed ones, verify/arm missing SL & TP on open ones).
    const surviving: BotOpenPosition[] = [];
    const failedStep3Symbols = new Set<string>();
    for (const pos of managed.values()) {
      if (failedStep2Orphans.has(pos.symbol)) {
        surviving.push(pos);
        continue;
      }
      try {
        const risk = nonZeroBySymbol.get(pos.symbol);
        if (!risk) {
          const cancelRes = await this.cancelAllSymbolOrders(pos.symbol);
          if (!cancelRes.ok) {
            errors.push({
              key: `cancel:${pos.symbol}:${pos.barOpenTime}`,
              symbol: pos.symbol,
              title: 'Orphan order cancel failed',
              detail: cancelRes.error ?? `Failed to cancel remaining orders on ${pos.symbol}`,
            });
          }
          const closed = await this.reconcileClosedTrade(pos, null, null, now);
          closedTrades.push(closed);
          this.orderMeta.delete(pos.symbol);
          continue;
        }
        const rawAmt = Number(risk.positionAmt);
        const actualSide: Side = rawAmt >= 0 ? 'LONG' : 'SHORT';
        if (actualSide !== pos.side) {
          lockReason ??= `Position direction flipped on ${pos.symbol} (expected ${pos.side}, found ${actualSide})`;
          surviving.push(pos);
          continue;
        }
        const baselineQty = pos.initialQty ?? pos.qty;
        const sizeMismatch = Math.abs(rawAmt) > baselineQty * 1.05;
        if (sizeMismatch) {
          lockReason ??= `Unexpected position size mismatch on ${pos.symbol} (expected ${baselineQty}, found ${Math.abs(rawAmt)})`;
        }
        const checked = await this.verifyAndProtectOpenPosition(pos, risk, now, sizeMismatch);
        if (checked.closedTrade) {
          closedTrades.push(checked.closedTrade);
          this.orderMeta.delete(pos.symbol);
        } else {
          surviving.push(checked.position);
        }
        if (checked.deferredClose) {
          recoveryIncomplete = true;
          failedStep3Symbols.add(pos.symbol);
        }
        if (checked.error) errors.push(checked.error);
        if (checked.lockReason && !lockReason) lockReason = checked.lockReason;
      } catch (error) {
        failedStep3Symbols.add(pos.symbol);
        recoveryIncomplete = true;
        if (error instanceof BinanceApiError && error.code !== null && HARD_LOCK_CODES.has(error.code)) {
          authHardLock = true;
          lockReason ??= `Binance auth/mode error: ${messageOf(error)}`;
        }
        surviving.push(pos);
        errors.push({
          key: `recover-pos:${pos.symbol}:${Math.floor(now / 3_600_000)}`,
          symbol: pos.symbol,
          title: 'Position recovery check failed',
          detail: messageOf(error),
        });
      }
    }

    for (const symbol of pendingToRemove) {
      if (!failedStep3Symbols.has(symbol)) {
        this.removePendingEntry(symbol);
      }
    }

    if (!recoveryIncomplete) {
      this.lastIdleBalanceAt = now;
    }

    return {
      walletUsdt: bal.walletUsdt,
      freeMarginUsdt: bal.freeMarginUsdt,
      lockedMarginUsdt: round2(surviving.reduce((sum, p) => sum + p.marginUsdt, 0)),
      unrealizedPnlUsdt: round2(surviving.reduce((sum, p) => sum + p.unrealizedPnlUsdt, 0)),
      openPositions: surviving,
      closedTrades,
      errors,
      lockReason,
      degradedOutage: false,
      recoveryIncomplete,
      ...(authHardLock ? { authHardLock } : {}),
    };
  }

  /**
   * Symbol-scoped 30s reconciliation (5 weight/min idle):
   * - Idle (0 open): GET /fapi/v2/balance at most once per 60s.
   * - Active: balance + positionRisk + symbol-scoped openOrders/openAlgoOrders only for managed symbols.
   * - Even when [locked] is true, keeps retrying SL arming / emergency close on any slArmed=false position!
   */
  async reconcile(
    openPositions: readonly BotOpenPosition[],
    _locked: boolean,
    now: number,
    knownClosedTradeIds?: ReadonlySet<string>,
  ): Promise<LiveReconcileOutput> {
    if (!this.inFlight && this.hasPendingEntries()) {
      try {
        const rec = await this.startupRecover(openPositions, now, knownClosedTradeIds);
        if (!rec.degradedOutage) this.lastIdleBalanceAt = now;
        return rec;
      } catch (error) {
        return this.handleReconcileError(error, openPositions, true);
      }
    }

    if (openPositions.length === 0) {
      if (this.lastIdleBalanceAt > 0 && now - this.lastIdleBalanceAt < IDLE_BALANCE_INTERVAL_MS) {
        return {
          walletUsdt: this.lastBalance.walletUsdt,
          freeMarginUsdt: this.lastBalance.freeMarginUsdt,
          lockedMarginUsdt: 0,
          unrealizedPnlUsdt: 0,
          openPositions: [],
          closedTrades: [],
          errors: [],
          lockReason: null,
          degradedOutage: false,
        };
      }
      try {
        const bal = await this.fetchBalanceSummary();
        this.lastBalance = bal;
        this.lastIdleBalanceAt = now;
        if (this.bracketsLoadedAt === 0 || Math.abs(now - this.bracketsLoadedAt) >= LEVERAGE_BRACKET_TTL_MS) {
          await this.getSymbolMaxLeverage('', now);
        }
        return {
          walletUsdt: bal.walletUsdt,
          freeMarginUsdt: bal.freeMarginUsdt,
          lockedMarginUsdt: 0,
          unrealizedPnlUsdt: 0,
          openPositions: [],
          closedTrades: [],
          errors: [],
          lockReason: null,
          degradedOutage: false,
        };
      } catch (error) {
        return this.handleReconcileError(error, openPositions, false);
      }
    }

    try {
      const [bal, allPositions] = await Promise.all([
        this.fetchBalanceSummary(),
        this.client.signedRequest<RawPositionRisk[]>('GET', '/fapi/v2/positionRisk'),
      ]);
      this.lastBalance = bal;
      if (this.bracketsLoadedAt === 0 || Math.abs(now - this.bracketsLoadedAt) >= LEVERAGE_BRACKET_TTL_MS) {
        await this.getSymbolMaxLeverage('', now);
      }
      const riskBySymbol = new Map<string, RawPositionRisk>();
      for (const r of allPositions) riskBySymbol.set(r.symbol, r);

      const surviving: BotOpenPosition[] = [];
      const closedTrades: BotClosedTrade[] = [];
      const errors: LiveReconcileOutput['errors'] = [];
      let lockReason: string | null = null;
      let authHardLock = false;
      let recoveryIncomplete = false;

      for (const pos of openPositions) {
        let flatOnExchange = false;
        try {
          const risk = riskBySymbol.get(pos.symbol);
          const rawAmt = Number(risk?.positionAmt ?? 0);
          const liveAmt = Math.abs(rawAmt);
          if (liveAmt <= 0) {
            flatOnExchange = true;
            const cancelRes = await this.cancelAllSymbolOrders(pos.symbol);
            if (!cancelRes.ok) {
              errors.push({
                key: `cancel:${pos.symbol}:${pos.barOpenTime}`,
                symbol: pos.symbol,
                title: 'Orphan order cancel failed',
                detail: cancelRes.error ?? `Failed to cancel remaining orders on ${pos.symbol}`,
              });
            }
            const closed = await this.reconcileClosedTrade(pos, null, null, now);
            closedTrades.push(closed);
            this.orderMeta.delete(pos.symbol);
            continue;
          }

          // Check manual direction flip (LONG <-> SHORT) before touching SL/TP orders!
          const actualSide: Side = rawAmt >= 0 ? 'LONG' : 'SHORT';
          if (actualSide !== pos.side) {
            lockReason ??= `Position direction flipped on ${pos.symbol} (expected ${pos.side}, found ${actualSide})`;
            surviving.push(pos);
            continue;
          }

          // Check unexpected manual size addition (> 5% larger than immutable initial qty -> hard lock).
          const baselineQty = pos.initialQty ?? pos.qty;
          const sizeMismatch = liveAmt > baselineQty * 1.05;
          if (sizeMismatch) {
            lockReason ??= `Unexpected position size mismatch on ${pos.symbol} (expected ${baselineQty}, found ${liveAmt})`;
          }

          const checked = await this.verifyAndProtectOpenPosition(pos, risk!, now, sizeMismatch);
          if (checked.deferredClose) {
            recoveryIncomplete = true;
          }
          if (checked.closedTrade) {
            closedTrades.push(checked.closedTrade);
            this.orderMeta.delete(pos.symbol);
          } else {
            surviving.push(checked.position);
          }
          if (checked.error) errors.push(checked.error);
          if (checked.lockReason && !lockReason) lockReason = checked.lockReason;
        } catch (error) {
          if (error instanceof BinanceApiError && error.code !== null && HARD_LOCK_CODES.has(error.code)) {
            authHardLock = true;
            lockReason ??= `Binance auth/mode error: ${messageOf(error)}`;
          }
          if (flatOnExchange) {
            recoveryIncomplete = true;
            surviving.push({ ...pos, slArmed: false, tpArmed: false });
          } else {
            surviving.push(pos);
          }
          errors.push({
            key: `reconcile-pos:${pos.symbol}:${Math.floor(now / 3_600_000)}`,
            symbol: pos.symbol,
            title: 'Position reconcile check failed',
            detail: messageOf(error),
          });
        }
      }

      return {
        walletUsdt: bal.walletUsdt,
        freeMarginUsdt: bal.freeMarginUsdt,
        lockedMarginUsdt: round2(surviving.reduce((sum, p) => sum + p.marginUsdt, 0)),
        unrealizedPnlUsdt: round2(surviving.reduce((sum, p) => sum + p.unrealizedPnlUsdt, 0)),
        openPositions: surviving,
        closedTrades,
        errors,
        lockReason,
        degradedOutage: false,
        ...(recoveryIncomplete ? { recoveryIncomplete } : {}),
        ...(authHardLock ? { authHardLock } : {}),
      };
    } catch (error) {
      return this.handleReconcileError(error, openPositions, false);
    }
  }

  private handleReconcileError(
    error: unknown,
    openPositions: readonly BotOpenPosition[],
    recoveryIncomplete: boolean,
  ): LiveReconcileOutput {
    const isAuthLock =
      error instanceof BinanceApiError && error.code !== null && HARD_LOCK_CODES.has(error.code);
    return {
      walletUsdt: this.lastBalance.walletUsdt,
      freeMarginUsdt: this.lastBalance.freeMarginUsdt,
      lockedMarginUsdt: round2(openPositions.reduce((sum, p) => sum + p.marginUsdt, 0)),
      unrealizedPnlUsdt: round2(openPositions.reduce((sum, p) => sum + p.unrealizedPnlUsdt, 0)),
      openPositions: [...openPositions],
      closedTrades: [],
      errors: [],
      lockReason: isAuthLock ? `Binance auth/mode error: ${messageOf(error)}` : null,
      degradedOutage: true,
      ...(recoveryIncomplete ? { recoveryIncomplete: true } : {}),
      authHardLock: isAuthLock,
    };
  }

  /** Retries an idempotent pre-entry call once on transient timeout/network/5xx or Binance -1007/-1001. */
  private async retryPreEntry<T>(work: () => Promise<T>): Promise<T> {
    try {
      return await work();
    } catch (error) {
      const transient =
        error instanceof BinanceApiError &&
        (error.isTimeout ||
          error.status >= 500 ||
          error.status === 0 ||
          error.code === -1007 ||
          error.code === -1001);
      if (!transient) throw error;
      const delay = this.retryDelaysMs[0] ?? 250;
      if (delay > 0) await wait(delay);
      return work();
    }
  }

  private async checkCleanSymbol(
    symbol: string,
    entryClientId: string,
  ): Promise<{ ok: true; risk: RawPositionRisk | null } | { ok: false; failure: LiveEntryFailure }> {
    try {
      const existingEntryPromise = this.retryPreEntry(() =>
        this.client.signedRequest<RawOrderResp>(
          'GET',
          '/fapi/v1/order',
          { symbol, origClientOrderId: entryClientId },
          SAFETY_TIMEOUT_MS,
        ),
      ).then(
        (order) => ({ order, error: null as unknown }),
        (error) =>
          error instanceof BinanceApiError && error.code === -2013
            ? { order: null, error: null as unknown }
            : { order: null, error },
      );

      const [risk, openOrders, openAlgoOrders, existingEntry] = await Promise.all([
        this.retryPreEntry(() => this.fetchSymbolPosition(symbol)),
        this.retryPreEntry(() =>
          this.client.signedRequest<RawOrderResp[]>(
            'GET',
            '/fapi/v1/openOrders',
            { symbol },
            SAFETY_TIMEOUT_MS,
          ),
        ),
        this.retryPreEntry(() =>
          this.client.signedRequest<RawAlgoOrderResp[]>(
            'GET',
            '/fapi/v1/openAlgoOrders',
            { symbol },
            SAFETY_TIMEOUT_MS,
          ),
        ),
        existingEntryPromise,
      ]);
      if (Math.abs(Number(risk?.positionAmt ?? 0)) > 0) {
        return { ok: false, failure: { ok: false, kind: 'SKIP', reason: `Existing position on ${symbol}` } };
      }
      if (openOrders.length > 0 || openAlgoOrders.length > 0) {
        return {
          ok: false,
          failure: { ok: false, kind: 'SKIP', reason: `Existing open order on ${symbol}` },
        };
      }
      if (existingEntry.error) throw existingEntry.error;
      if (
        existingEntry.order &&
        (Number(existingEntry.order.executedQty ?? 0) > 0 || isTerminalZeroFill(existingEntry.order.status))
      ) {
        const statusLabel =
          Number(existingEntry.order.executedQty ?? 0) > 0
            ? 'already filled'
            : `already ${existingEntry.order.status}`;
        return {
          ok: false,
          failure: { ok: false, kind: 'SKIP', reason: `Entry ${entryClientId} ${statusLabel}` },
        };
      }
      return { ok: true, risk };
    } catch (error) {
      return { ok: false, failure: this.classifyPreEntryError(error) };
    }
  }

  private classifyPreEntryError(error: unknown): LiveEntryFailure {
    if (error instanceof BinanceApiError) {
      if (error.code === -2019) return { ok: false, kind: 'MARGIN', reason: error.message };
      if (error.code !== null && HARD_LOCK_CODES.has(error.code)) {
        return { ok: false, kind: 'LOCK', reason: error.message };
      }
    }
    return { ok: false, kind: 'ERROR', reason: messageOf(error) };
  }

  private async verifyEntryOrder(symbol: string, origClientOrderId: string): Promise<RawOrderResp | null> {
    for (let i = 0; i < 3; i++) {
      try {
        const resp = await this.client.signedRequest<RawOrderResp>(
          'GET',
          '/fapi/v1/order',
          { symbol, origClientOrderId },
          SAFETY_TIMEOUT_MS,
        );
        if (
          resp &&
          ((Number(resp.executedQty ?? 0) > 0 && Number(resp.avgPrice ?? 0) > 0) ||
            isTerminalZeroFill(resp.status))
        ) {
          return resp;
        }
        if (i === 2 && resp && Number(resp.executedQty ?? 0) > 0) {
          return resp;
        }
      } catch (error) {
        if (error instanceof BinanceApiError && error.code === -2013) return null;
      }
      if (i < 2) await wait(this.retryDelaysMs[0] ?? 250);
    }
    return null;
  }

  private async armStopLossWithFailsafe(
    position: BotOpenPosition,
    slClientId: string,
    exitSide: 'BUY' | 'SELL',
    stepDecimals: number,
    now: number,
  ): Promise<
    { ok: true; algoId: string | null; clientId: string } | { ok: false; failure: LiveEntryFailure }
  > {
    const { symbol, stopLoss, decimals, side, qty } = position;
    const barOpenSec = Math.floor(position.barOpenTime / 1000);
    let currentSlClientId = slClientId;
    let lastError = 'Unknown SL placement error';

    for (let attempt = 0; attempt < 3; attempt++) {
      try {
        const resp = await this.client.signedRequest<RawAlgoOrderResp>(
          'POST',
          '/fapi/v1/algoOrder',
          {
            algoType: 'CONDITIONAL',
            symbol,
            side: exitSide,
            type: 'STOP_MARKET',
            triggerPrice: formatPrice(stopLoss, decimals),
            closePosition: 'true',
            workingType: 'MARK_PRICE',
            priceProtect: 'FALSE',
            clientAlgoId: currentSlClientId,
          },
          SAFETY_TIMEOUT_MS,
        );
        return {
          ok: true,
          algoId: resp.algoId !== undefined ? String(resp.algoId) : null,
          clientId: currentSlClientId,
        };
      } catch (error) {
        lastError = messageOf(error);
        if (error instanceof BinanceApiError) {
          // Timeout or -4116 duplicate clientAlgoId: verify openAlgoOrders before retrying or failing!
          if (error.isTimeout || error.code === -4116) {
            const existing = await this.findOpenAlgoOrder(symbol, currentSlClientId);
            if (existing) {
              return {
                ok: true,
                algoId: existing.algoId !== undefined ? String(existing.algoId) : null,
                clientId: currentSlClientId,
              };
            }
            if (error.code === -4116) {
              currentSlClientId = buildCompactClientId(
                's',
                symbol,
                barOpenSec,
                Math.floor(now / 1000) + attempt,
              );
            }
          }
          // Immediate-trigger -2021: verify markPrice actually breached stopLoss!
          if (error.code === -2021) {
            const markPrice = await this.fetchMarkPrice(symbol);
            const breached =
              markPrice !== null && (side === 'LONG' ? markPrice <= stopLoss : markPrice >= stopLoss);
            const emClose = await this.emergencyMarketClose(symbol, exitSide, qty, stepDecimals);
            let closedTrade: BotClosedTrade | undefined;
            if (emClose.closed) {
              try {
                closedTrade = await this.reconcileClosedTrade(
                  position,
                  emClose.orderId ? (breached ? 'STOP_LOSS' : 'EMERGENCY_CLOSE') : null,
                  emClose.orderId,
                  now,
                );
              } catch (reconcileError) {
                this.log(
                  `SL -2021 closed-trade reconcile failed for ${symbol}: ${messageOf(reconcileError)}`,
                );
              }
            }
            if (breached && emClose.closed) {
              return {
                ok: false,
                failure: {
                  ok: false,
                  kind: 'IMMEDIATE_SL',
                  reason: `Mark price ${markPrice} crossed SL ${stopLoss} immediately (-2021)`,
                  closedTrade,
                },
              };
            }
            return {
              ok: false,
              failure: {
                ok: false,
                kind: 'LOCK',
                reason: breached
                  ? `SL -2021 immediate close failed on ${symbol}`
                  : `SL rejected with -2021 without markPrice breach (mark=${markPrice}, SL=${stopLoss})`,
                closedTrade,
                unprotectedPosition: emClose.closed
                  ? undefined
                  : { ...position, slArmed: false, tpArmed: false },
              },
            };
          }
        }
        if (attempt < 2) await wait(this.retryDelaysMs[attempt] ?? 250);
      }
    }

    // All 3 SL retries failed: attempt emergency MARKET reduceOnly=true close + hard lock!
    const emClose = await this.emergencyMarketClose(symbol, exitSide, qty, stepDecimals);
    let closedTrade: BotClosedTrade | undefined;
    if (emClose.closed) {
      try {
        closedTrade = await this.reconcileClosedTrade(
          position,
          emClose.orderId ? 'EMERGENCY_CLOSE' : null,
          emClose.orderId,
          now,
        );
      } catch (reconcileError) {
        this.log(`3x SL failure closed-trade reconcile failed for ${symbol}: ${messageOf(reconcileError)}`);
      }
    }
    return {
      ok: false,
      failure: {
        ok: false,
        kind: 'LOCK',
        reason: emClose.closed
          ? `SL failed 3x (${lastError}); position emergency-closed`
          : `CRITICAL: SL failed 3x (${lastError}) and emergency close also failed; retrying SL on reconcile`,
        closedTrade,
        unprotectedPosition: emClose.closed ? undefined : { ...position, slArmed: false, tpArmed: false },
      },
    };
  }

  private async armTakeProfit(
    position: BotOpenPosition,
    tpClientId: string,
    exitSide: 'BUY' | 'SELL',
    stepDecimals: number,
    now: number,
  ): Promise<
    | {
        kind: 'ARMED';
        orderId: string | null;
        algoId: string | null;
        clientId: string;
        effectiveTpOrderType: BotTpOrderType;
        fallbackNote?: string;
      }
    | {
        kind: 'ALREADY_CLOSED';
        reason: string;
        closedTrade?: BotClosedTrade;
        orderId?: string | null;
        clientId?: string;
      }
    | { kind: 'PENDING_RETRY'; warning: string }
  > {
    const { symbol, takeProfit, decimals, qty } = position;
    const barOpenSec = Math.floor(position.barOpenTime / 1000);
    let currentTpClientId = tpClientId;
    let activeTpOrderType: BotTpOrderType = position.tpOrderType;
    let fellBackToMarket = false;
    let fallbackCode: number | null = null;
    let lastError = 'Unknown TP error';

    const fallbackNoteOf = (): string | undefined =>
      fellBackToMarket
        ? `LIMIT TP rejected (Binance ${fallbackCode}); armed TAKE_PROFIT_MARKET fallback`
        : undefined;

    for (let attempt = 0; attempt < 3; attempt++) {
      try {
        if (activeTpOrderType === 'LIMIT') {
          const resp = await this.client.signedRequest<RawOrderResp>(
            'POST',
            '/fapi/v1/order',
            {
              symbol,
              side: exitSide,
              type: 'LIMIT',
              timeInForce: 'GTC',
              price: formatPrice(takeProfit, decimals),
              quantity: formatQty(qty, stepDecimals),
              reduceOnly: 'true',
              newClientOrderId: currentTpClientId,
              newOrderRespType: 'RESULT',
            },
            SAFETY_TIMEOUT_MS,
          );
          if (resp.status === 'FILLED') {
            const tpOrderId = resp.orderId !== undefined ? String(resp.orderId) : null;
            if (tpOrderId) {
              const existingMeta = this.orderMeta.get(symbol);
              if (existingMeta) {
                existingMeta.tpOrderId = tpOrderId;
                existingMeta.tpClientId = currentTpClientId;
              } else {
                this.orderMeta.set(symbol, {
                  entryOrderId: position.entryOrderId ?? null,
                  slClientId: buildCompactClientId('s', symbol, barOpenSec),
                  slAlgoId: position.slAlgoId ?? null,
                  tpClientId: currentTpClientId,
                  tpOrderId,
                  tpAlgoId: position.tpAlgoId ?? null,
                  stepDecimals,
                });
              }
            }
            await this.cancelAllSymbolOrders(symbol);
            let closedTrade: BotClosedTrade | undefined;
            try {
              closedTrade = await this.reconcileClosedTrade(position, 'TAKE_PROFIT', tpOrderId, now);
            } catch (reconcileError) {
              this.log(
                `Deferred fill reconcile after immediate LIMIT TP fill on ${symbol}: ${messageOf(reconcileError)}`,
              );
            }
            return {
              kind: 'ALREADY_CLOSED',
              reason: 'Limit TP filled immediately',
              closedTrade,
              orderId: tpOrderId,
              clientId: currentTpClientId,
            };
          }
          return {
            kind: 'ARMED',
            orderId: resp.orderId !== undefined ? String(resp.orderId) : null,
            algoId: null,
            clientId: currentTpClientId,
            effectiveTpOrderType: 'LIMIT',
          };
        }

        const resp = await this.client.signedRequest<RawAlgoOrderResp>(
          'POST',
          '/fapi/v1/algoOrder',
          {
            algoType: 'CONDITIONAL',
            symbol,
            side: exitSide,
            type: 'TAKE_PROFIT_MARKET',
            triggerPrice: formatPrice(takeProfit, decimals),
            closePosition: 'true',
            workingType: 'CONTRACT_PRICE',
            clientAlgoId: currentTpClientId,
          },
          SAFETY_TIMEOUT_MS,
        );
        const fallbackNote = fallbackNoteOf();
        return {
          kind: 'ARMED',
          orderId: null,
          algoId: resp.algoId !== undefined ? String(resp.algoId) : null,
          clientId: currentTpClientId,
          effectiveTpOrderType: 'MARKET',
          ...(fallbackNote ? { fallbackNote } : {}),
        };
      } catch (error) {
        lastError = messageOf(error);
        if (error instanceof BinanceApiError) {
          if (
            activeTpOrderType === 'LIMIT' &&
            !fellBackToMarket &&
            (error.code === -4016 || error.code === -4024)
          ) {
            activeTpOrderType = 'MARKET';
            fellBackToMarket = true;
            fallbackCode = error.code;
            attempt = -1;
            continue;
          }
          if (activeTpOrderType === 'MARKET' && error.code === -2021) {
            const livePrice = (await this.fetchSymbolPrice(symbol)) ?? (await this.fetchMarkPrice(symbol));
            const breached =
              livePrice !== null &&
              (position.side === 'LONG' ? livePrice >= takeProfit : livePrice <= takeProfit);
            if (!breached) {
              return {
                kind: 'PENDING_RETRY',
                warning: `TAKE_PROFIT_MARKET rejected (-2021) without price breach (price=${livePrice}, TP=${takeProfit})`,
              };
            }
            const emClose = await this.emergencyMarketClose(symbol, exitSide, qty, stepDecimals);
            if (!emClose.closed) {
              return {
                kind: 'PENDING_RETRY',
                warning: `TP breached (${livePrice}) with -2021, but immediate market close failed; will retry on reconcile`,
              };
            }
            await this.cancelAllSymbolOrders(symbol);
            let closedTrade: BotClosedTrade | undefined;
            try {
              closedTrade = await this.reconcileClosedTrade(
                position,
                emClose.orderId ? 'TAKE_PROFIT' : null,
                emClose.orderId,
                now,
              );
            } catch (reconcileError) {
              this.log(`TP -2021 closed-trade reconcile failed for ${symbol}: ${messageOf(reconcileError)}`);
            }
            return {
              kind: 'ALREADY_CLOSED',
              reason: `Price ${livePrice} crossed TP ${takeProfit} immediately (-2021)`,
              closedTrade,
            };
          }
          if (error.code === -2022) {
            const check = await this.fetchSymbolPositionChecked(symbol);
            if (check.ok && Math.abs(Number(check.risk?.positionAmt ?? 0)) <= 0) {
              await this.cancelAllSymbolOrders(symbol);
              let closedTrade: BotClosedTrade | undefined;
              try {
                closedTrade = await this.reconcileClosedTrade(position, null, null, now);
              } catch (reconcileError) {
                this.log(
                  `TP -2022 closed-trade reconcile failed for ${symbol}: ${messageOf(reconcileError)}`,
                );
              }
              return {
                kind: 'ALREADY_CLOSED',
                reason: 'Position already closed before TP (-2022)',
                closedTrade,
              };
            }
          }
          if (error.isTimeout || error.code === -4116) {
            if (activeTpOrderType === 'LIMIT') {
              const found = await this.findOpenOrder(symbol, currentTpClientId);
              if (found) {
                return {
                  kind: 'ARMED',
                  orderId: found.orderId !== undefined ? String(found.orderId) : null,
                  algoId: null,
                  clientId: currentTpClientId,
                  effectiveTpOrderType: 'LIMIT',
                };
              }
            } else {
              const found = await this.findOpenAlgoOrder(symbol, currentTpClientId);
              if (found) {
                const fallbackNote = fallbackNoteOf();
                return {
                  kind: 'ARMED',
                  orderId: null,
                  algoId: found.algoId !== undefined ? String(found.algoId) : null,
                  clientId: currentTpClientId,
                  effectiveTpOrderType: 'MARKET',
                  ...(fallbackNote ? { fallbackNote } : {}),
                };
              }
            }
            if (error.code === -4116) {
              currentTpClientId = buildCompactClientId(
                't',
                symbol,
                barOpenSec,
                Math.floor(now / 1000) + attempt,
              );
            }
          }
        }
        if (attempt < 2) await wait(this.retryDelaysMs[attempt] ?? 250);
      }
    }

    return {
      kind: 'PENDING_RETRY',
      warning: `SL is armed, but ${activeTpOrderType} TP failed (${lastError}); will retry on reconcile`,
    };
  }

  private async verifyAndProtectOpenPosition(
    pos: BotOpenPosition,
    risk: RawPositionRisk,
    now: number,
    sizeMismatch = false,
  ): Promise<{
    position: BotOpenPosition;
    closedTrade?: BotClosedTrade;
    deferredClose?: boolean;
    error?: LiveReconcileOutput['errors'][number];
    lockReason?: string;
  }> {
    const symbol = pos.symbol;
    const markPrice = Number(risk.markPrice) || pos.markPrice;
    const liveQty = Math.abs(Number(risk.positionAmt));
    const initialQty = pos.initialQty ?? pos.qty;
    const unrealizedPnlUsdt = round2(Number(risk.unRealizedProfit) || 0);
    const updated: BotOpenPosition = {
      ...pos,
      qty: initialQty,
      initialQty,
      markPrice,
      unrealizedPnlUsdt,
      unrealizedR: round4(unrealizedPnlUsdt / Math.max(1e-9, pos.actualRiskUsdt)),
    };

    const [openOrders, openAlgos] = await Promise.all([
      this.client.signedRequest<RawOrderResp[]>('GET', '/fapi/v1/openOrders', { symbol }),
      this.client.signedRequest<RawAlgoOrderResp[]>('GET', '/fapi/v1/openAlgoOrders', { symbol }),
    ]);

    const barOpenSec = Math.floor(pos.barOpenTime / 1000);
    const slClientId =
      this.orderMeta.get(symbol)?.slClientId ?? buildCompactClientId('s', symbol, barOpenSec);
    const tpClientId =
      this.orderMeta.get(symbol)?.tpClientId ?? buildCompactClientId('t', symbol, barOpenSec);
    const stepDecimals = await this.resolveStepDecimals(symbol, pos, now);
    updated.stepDecimals = stepDecimals;
    const exitSide = pos.side === 'LONG' ? 'SELL' : 'BUY';

    // Unrecoverable orphan surviving a failed Step 2 close: never attempt to arm invalid stopPrice=0 orders.
    if (pos.stopLoss <= 0 || pos.takeProfit <= 0) {
      const regCancel = await this.cancelRegularSymbolOrders(symbol, false);
      const emClose = await this.emergencyMarketClose(symbol, exitSide, liveQty, stepDecimals);
      if (emClose.closed) {
        const algoCancel = await this.cancelAlgoSymbolOrders(symbol);
        const cancelFailures = [regCancel.error, algoCancel.error].filter((e): e is string => Boolean(e));
        const cancelError = cancelFailures.length > 0 ? cancelFailures.join('; ') : undefined;
        const closedTrade = await this.reconcileClosedTrade(
          updated,
          emClose.orderId ? 'EMERGENCY_CLOSE' : null,
          emClose.orderId,
          now,
        );
        return {
          position: updated,
          closedTrade,
          ...(cancelError
            ? {
                error: {
                  key: `cancel:${symbol}:${pos.barOpenTime}`,
                  symbol,
                  title: 'Orphan order cancel failed',
                  detail: cancelError,
                },
              }
            : {}),
        };
      }
      updated.slArmed = false;
      updated.tpArmed = false;
      return {
        position: updated,
        lockReason: `Unrecoverable orphan bot position on ${symbol}: emergency close failed; retrying on reconcile`,
      };
    }

    const existingSl = openAlgos.find(
      (a) => (a.orderType ?? a.type) === 'STOP_MARKET' || a.clientAlgoId === slClientId,
    );
    const hasSl = Boolean(existingSl);
    const existingTpLimit =
      openOrders.find((o) => o.clientOrderId === tpClientId) ??
      openOrders.find((o) => {
        if (o.side !== exitSide) return false;
        if (o.reduceOnly !== undefined && !isTrueFlag(o.reduceOnly)) return false;
        const origQty = Number(o.origQty);
        if (Number.isFinite(origQty) && origQty > 0 && origQty < liveQty * 0.95) return false;
        return true;
      });
    const existingTpAlgo = openAlgos.find(
      (a) => (a.orderType ?? a.type) === 'TAKE_PROFIT_MARKET' || a.clientAlgoId === tpClientId,
    );
    const hasTp = Boolean(existingTpLimit || existingTpAlgo);

    if (existingSl) {
      if (existingSl.algoId !== undefined) {
        updated.slAlgoId = String(existingSl.algoId);
      }
      const meta = this.orderMeta.get(symbol);
      if (meta) {
        if (existingSl.algoId !== undefined) meta.slAlgoId = String(existingSl.algoId);
        if (existingSl.clientAlgoId) meta.slClientId = existingSl.clientAlgoId;
      }
    }

    if (existingTpLimit && !existingTpAlgo) {
      updated.tpOrderType = 'LIMIT';
      updated.tpAlgoId = null;
      if (existingTpLimit.orderId !== undefined) {
        updated.tpOrderId = String(existingTpLimit.orderId);
      }
      const meta = this.orderMeta.get(symbol);
      if (meta) {
        meta.tpAlgoId = null;
        if (existingTpLimit.orderId !== undefined) meta.tpOrderId = String(existingTpLimit.orderId);
        if (existingTpLimit.clientOrderId) meta.tpClientId = existingTpLimit.clientOrderId;
      }
    } else if (existingTpAlgo && !existingTpLimit) {
      updated.tpOrderType = 'MARKET';
      updated.tpOrderId = null;
      updated.tpAlgoId =
        existingTpAlgo.algoId !== undefined ? String(existingTpAlgo.algoId) : updated.tpAlgoId;
      const meta = this.orderMeta.get(symbol);
      if (meta) {
        meta.tpOrderId = null;
        meta.tpAlgoId = updated.tpAlgoId ?? null;
        if (existingTpAlgo.clientAlgoId) meta.tpClientId = existingTpAlgo.clientAlgoId;
      }
    } else if (existingTpLimit && existingTpAlgo) {
      if (existingTpLimit.orderId !== undefined) {
        updated.tpOrderId = String(existingTpLimit.orderId);
      }
      if (existingTpAlgo.algoId !== undefined) {
        updated.tpAlgoId = String(existingTpAlgo.algoId);
      }
      const meta = this.orderMeta.get(symbol);
      if (meta) {
        if (existingTpLimit.orderId !== undefined) meta.tpOrderId = String(existingTpLimit.orderId);
        if (existingTpAlgo.algoId !== undefined) meta.tpAlgoId = String(existingTpAlgo.algoId);
      }
    }

    updated.slArmed = hasSl;
    updated.tpArmed = hasTp;

    if (!hasSl) {
      const breached = pos.side === 'LONG' ? markPrice <= pos.stopLoss : markPrice >= pos.stopLoss;
      if (breached) {
        if (existingTpLimit) {
          await this.cancelRegularSymbolOrders(symbol, true);
        }
        const emClose = await this.emergencyMarketClose(symbol, exitSide, liveQty, stepDecimals);
        if (emClose.closed) {
          const cancelRes = await this.cancelAllSymbolOrders(symbol);
          try {
            const closedTrade = await this.reconcileClosedTrade(
              updated,
              emClose.orderId ? 'STOP_LOSS' : null,
              emClose.orderId,
              now,
            );
            return {
              position: updated,
              closedTrade,
              ...(cancelRes.ok
                ? {}
                : {
                    error: {
                      key: `cancel:${symbol}:${pos.barOpenTime}`,
                      symbol,
                      title: 'Orphan order cancel failed',
                      detail: cancelRes.error ?? `Failed to cancel open orders on ${symbol}`,
                    },
                  }),
            };
          } catch (reconcileError) {
            this.log(
              `Deferred fill reconcile after SL-breached emergency close on ${symbol}: ${messageOf(reconcileError)}`,
            );
            updated.slArmed = false;
            updated.tpArmed = false;
            return {
              position: updated,
              deferredClose: true,
              error: !cancelRes.ok
                ? {
                    key: `cancel:${symbol}:${pos.barOpenTime}`,
                    symbol,
                    title: 'Orphan order cancel failed',
                    detail: cancelRes.error ?? `Failed to cancel open orders on ${symbol}`,
                  }
                : {
                    key: `close-reconcile:${symbol}:${pos.barOpenTime}`,
                    symbol,
                    title: 'Closed trade reconcile deferred',
                    detail: messageOf(reconcileError),
                  },
            };
          }
        }
        return {
          position: updated,
          lockReason: `Unprotected ${symbol} breached SL (${markPrice}) and emergency close failed`,
        };
      }
      const armed = await this.armStopLossWithFailsafe(
        { ...updated, qty: liveQty },
        slClientId,
        exitSide,
        stepDecimals,
        now,
      );
      if (armed.ok) {
        updated.slArmed = true;
        updated.slAlgoId = armed.algoId;
        const meta = this.orderMeta.get(symbol);
        if (meta) {
          meta.slAlgoId = armed.algoId;
          meta.slClientId = armed.clientId;
        } else {
          this.orderMeta.set(symbol, {
            entryOrderId: updated.entryOrderId ?? null,
            slClientId: armed.clientId,
            slAlgoId: armed.algoId,
            tpClientId,
            tpOrderId: updated.tpOrderId ?? null,
            tpAlgoId: updated.tpAlgoId ?? null,
            stepDecimals,
          });
        }
      } else {
        let cancelErr: LiveReconcileOutput['errors'][number] | undefined;
        const closedOnExchange = !armed.failure.unprotectedPosition;
        if (closedOnExchange) {
          const cancelRes = await this.cancelAllSymbolOrders(symbol);
          if (!cancelRes.ok) {
            cancelErr = {
              key: `cancel:${symbol}:${pos.barOpenTime}`,
              symbol,
              title: 'Orphan order cancel failed',
              detail: cancelRes.error ?? `Failed to cancel open orders after emergency close on ${symbol}`,
            };
          }
        }
        const deferredClose = closedOnExchange && !armed.failure.closedTrade;
        if (deferredClose) {
          updated.slArmed = false;
          updated.tpArmed = false;
        }
        const errorIncident =
          cancelErr ??
          (deferredClose
            ? {
                key: `close-reconcile:${symbol}:${pos.barOpenTime}`,
                symbol,
                title: 'Closed trade reconcile deferred',
                detail: armed.failure.reason,
              }
            : undefined);
        return {
          position: armed.failure.unprotectedPosition ?? updated,
          closedTrade: armed.failure.closedTrade,
          ...(deferredClose ? { deferredClose: true } : {}),
          error: errorIncident,
          lockReason: armed.failure.kind === 'LOCK' ? armed.failure.reason : undefined,
        };
      }
    }

    if (!hasTp && !sizeMismatch) {
      const tpQty = Math.min(liveQty, initialQty);
      const tpRes = await this.armTakeProfit(
        { ...updated, qty: tpQty },
        tpClientId,
        exitSide,
        stepDecimals,
        now,
      );
      if (tpRes.kind === 'ALREADY_CLOSED') {
        if (!tpRes.closedTrade) {
          if (tpRes.orderId) updated.tpOrderId = tpRes.orderId;
          updated.slArmed = false;
          updated.tpArmed = false;
          return {
            position: updated,
            deferredClose: true,
            error: {
              key: `close-reconcile:${symbol}:${pos.barOpenTime}`,
              symbol,
              title: 'Closed trade reconcile deferred',
              detail: tpRes.reason,
            },
          };
        }
        return { position: updated, closedTrade: tpRes.closedTrade };
      }
      if (tpRes.kind === 'ARMED') {
        updated.tpArmed = true;
        updated.tpOrderType = tpRes.effectiveTpOrderType;
        updated.tpOrderId = tpRes.orderId;
        updated.tpAlgoId = tpRes.algoId;
        const meta = this.orderMeta.get(symbol);
        if (meta) {
          meta.tpOrderId = tpRes.orderId;
          meta.tpAlgoId = tpRes.algoId;
          meta.tpClientId = tpRes.clientId;
        } else {
          this.orderMeta.set(symbol, {
            entryOrderId: updated.entryOrderId ?? null,
            slClientId,
            slAlgoId: updated.slAlgoId ?? null,
            tpClientId: tpRes.clientId,
            tpOrderId: tpRes.orderId,
            tpAlgoId: tpRes.algoId,
            stepDecimals,
          });
        }
        if (tpRes.fallbackNote) {
          this.log(`${symbol}: ${tpRes.fallbackNote}`);
        }
      } else {
        return {
          position: updated,
          error: {
            key: `tp-retry:${symbol}:${pos.barOpenTime}`,
            symbol,
            title: 'TP failed to arm',
            detail: tpRes.warning,
          },
        };
      }
    }

    return { position: updated };
  }

  private async fetchWindowOrders(
    symbol: string,
    startTime: number,
    endTime: number,
  ): Promise<RawOrderResp[]> {
    const collected: RawOrderResp[] = [];
    const seenIds = new Set<string>();
    let cursorStart = startTime;

    for (let page = 0; page < MAX_ALL_ORDERS_PAGES_PER_CHUNK; page++) {
      const batch = await this.client.signedRequest<RawOrderResp[]>('GET', '/fapi/v1/allOrders', {
        symbol,
        startTime: cursorStart,
        endTime,
        limit: ALL_ORDERS_PAGE_LIMIT,
      });
      if (!Array.isArray(batch) || batch.length === 0) break;

      let maxTime = -1;
      for (const o of batch) {
        const idKey = o.orderId !== undefined ? String(o.orderId) : null;
        if (idKey !== null) {
          if (seenIds.has(idKey)) continue;
          seenIds.add(idKey);
        }
        collected.push(o);
        const createdAt = o.time ?? o.updateTime;
        if (typeof createdAt === 'number' && Number.isFinite(createdAt) && createdAt > maxTime) {
          maxTime = createdAt;
        }
      }

      if (batch.length < ALL_ORDERS_PAGE_LIMIT) break;
      if (maxTime < cursorStart) break;
      const nextStart = maxTime + 1;
      if (nextStart > endTime) break;
      cursorStart = nextStart;
    }

    return collected;
  }

  private async detectOrphanBotPosition(
    symbol: string,
    risk: RawPositionRisk,
    now: number,
    knownClosedTradeIds?: ReadonlySet<string>,
  ): Promise<{ position: BotOpenPosition; stopLoss: number | null; takeProfit: number | null } | null> {
    const rawAmt = Number(risk.positionAmt);
    const side: Side = rawAmt >= 0 ? 'LONG' : 'SHORT';
    const entrySide: 'BUY' | 'SELL' = side === 'LONG' ? 'BUY' : 'SELL';
    const exitSide: 'BUY' | 'SELL' = side === 'LONG' ? 'SELL' : 'BUY';

    const [openAlgos, openOrders] = await Promise.all([
      this.client.signedRequest<RawAlgoOrderResp[]>('GET', '/fapi/v1/openAlgoOrders', { symbol }),
      this.client.signedRequest<RawOrderResp[]>('GET', '/fapi/v1/openOrders', { symbol }),
    ]);

    const sideMatchesExit = (orderSide?: string): boolean => !orderSide || orderSide === exitSide;
    const isNotClosedBotId = (clientId?: string): boolean => {
      if (!clientId) return false;
      const parsedBarSec = parseBarOpenSecFromClientId(clientId);
      return parsedBarSec === null || !knownClosedTradeIds?.has(`live_${symbol}_${parsedBarSec}`);
    };
    const isFilledOpeningOrder = (o: RawOrderResp): boolean =>
      Number(o.executedQty ?? 0) > 0 &&
      (o.side === undefined || o.side === entrySide) &&
      !isTrueFlag(o.reduceOnly) &&
      !isTrueFlag(o.closePosition);

    const botSl = openAlgos.find(
      (a) =>
        isBotClientId(a.clientAlgoId, 's') && sideMatchesExit(a.side) && isNotClosedBotId(a.clientAlgoId),
    );
    const botTpAlgo = openAlgos.find(
      (a) =>
        isBotClientId(a.clientAlgoId, 't') && sideMatchesExit(a.side) && isNotClosedBotId(a.clientAlgoId),
    );
    const botTpLimit = openOrders.find(
      (o) =>
        isBotClientId(o.clientOrderId, 't') && sideMatchesExit(o.side) && isNotClosedBotId(o.clientOrderId),
    );

    let matchedId = botSl?.clientAlgoId ?? botTpAlgo?.clientAlgoId ?? botTpLimit?.clientOrderId ?? null;

    if (matchedId) {
      // Cross-check the latest 7-day window so an offline close + manual reopen under a stray b3s_/b3t_ is ignored.
      const parsedBarSec = parseBarOpenSecFromClientId(matchedId);
      if (parsedBarSec !== null) {
        const recentOrders = await this.fetchWindowOrders(symbol, Math.max(0, now - SEVEN_DAYS_MS), now);
        const latestOpening = sortOrdersNewestFirst(recentOrders).find(isFilledOpeningOrder);
        if (latestOpening && !isBotClientId(latestOpening.clientOrderId, 'e')) {
          const openTs = latestOpening.updateTime ?? latestOpening.time ?? 0;
          if (openTs === 0 || openTs > parsedBarSec * 1000 + 3_600_000) {
            return null;
          }
        }
      }
    } else {
      // No open bot SL/TP orders: walk 7-day chunks newest-first up to 30 days and accumulate newer closing fills.
      let newerExitQty = 0;
      for (let chunk = 0; chunk < Math.ceil(ORPHAN_LOOKBACK_DAYS / 7); chunk++) {
        const endTime = now - chunk * SEVEN_DAYS_MS;
        const startTime = Math.max(0, endTime - SEVEN_DAYS_MS);
        const orders = await this.fetchWindowOrders(symbol, startTime, endTime);
        const newestFirst = sortOrdersNewestFirst(orders);

        let foundOpening = false;
        for (const o of newestFirst) {
          const execQty = Number(o.executedQty ?? 0);
          if (execQty <= 0) continue;
          if (o.side === exitSide) {
            newerExitQty += execQty;
            continue;
          }
          if (!isFilledOpeningOrder(o)) continue;

          foundOpening = true;
          if (!isBotClientId(o.clientOrderId, 'e') || !o.clientOrderId) {
            return null;
          }
          if (!isNotClosedBotId(o.clientOrderId)) {
            return null;
          }
          if (newerExitQty >= execQty - 1e-8) {
            return null;
          }
          matchedId = o.clientOrderId;
          break;
        }
        if (foundOpening) break;
      }
    }

    if (!matchedId) return null;

    const barOpenSec = parseBarOpenSecFromClientId(matchedId) ?? Math.floor(now / 1000);
    const barOpenTime = barOpenSec * 1000;
    const qty = Math.abs(rawAmt);
    const fillPrice = Number(risk.entryPrice) || Number(risk.markPrice) || 0;
    const markPrice = Number(risk.markPrice) || fillPrice;
    const leverage = Math.min(5, Math.max(1, Number(risk.leverage) || 4)) as BotLeverage;

    let stopLoss = botSl?.triggerPrice ? Number(botSl.triggerPrice) : null;
    let takeProfit = botTpAlgo?.triggerPrice
      ? Number(botTpAlgo.triggerPrice)
      : botTpLimit && 'price' in botTpLimit
        ? Number((botTpLimit as { price?: string }).price ?? 0) || null
        : null;
    let slPct = stopLoss && fillPrice > 0 ? Math.abs(fillPrice - stopLoss) / fillPrice : 0.1;
    let tpPct = takeProfit && fillPrice > 0 ? Math.abs(takeProfit - fillPrice) / fillPrice : slPct * 2;
    const prec = await this.resolveSymbolPrecision(symbol, now);
    let decimals = prec?.priceDecimals ?? 4;
    const stepDecimals = prec?.stepDecimals ?? inferQtyDecimals(qty);

    if ((stopLoss === null || takeProfit === null) && this.recomputeOrphanLevels) {
      const recomputed = await this.recomputeOrphanLevels(symbol, barOpenTime, side).catch(() => null);
      if (recomputed) {
        stopLoss ??= recomputed.stopLoss;
        takeProfit ??= recomputed.takeProfit;
        slPct = recomputed.slPct;
        tpPct = recomputed.tpPct;
        decimals = recomputed.decimals;
      }
    }

    const actualRisk = Math.max(
      1e-9,
      stopLoss !== null ? qty * Math.abs(fillPrice - stopLoss) : qty * fillPrice * slPct,
    );
    const position: BotOpenPosition = {
      tradeId: `live_${symbol}_${barOpenSec}`,
      mode: 'LIVE',
      symbol,
      side,
      openedAt: barOpenTime + 3_600_000,
      barOpenTime,
      qty,
      initialQty: qty,
      stepDecimals,
      entryOrderId: null,
      slAlgoId: botSl?.algoId !== undefined ? String(botSl.algoId) : null,
      tpOrderId: botTpLimit?.orderId !== undefined ? String(botTpLimit.orderId) : null,
      tpAlgoId: botTpAlgo?.algoId !== undefined ? String(botTpAlgo.algoId) : null,
      entrySignal: fillPrice,
      fillPrice,
      markPrice,
      stopLoss: stopLoss ?? 0,
      takeProfit: takeProfit ?? 0,
      slPct,
      tpPct,
      leverage,
      plannedRiskUsdt: round4(actualRisk),
      actualRiskUsdt: round4(actualRisk),
      marginUsdt: round4((qty * fillPrice) / leverage),
      unrealizedPnlUsdt: round2(Number(risk.unRealizedProfit) || 0),
      unrealizedR: round4((Number(risk.unRealizedProfit) || 0) / actualRisk),
      slArmed: Boolean(botSl),
      tpArmed: Boolean(botTpAlgo || botTpLimit),
      tpOrderType: botTpAlgo ? 'MARKET' : 'LIMIT',
      decimals,
      confidenceScore: null,
      confidenceTier: null,
    };

    return { position, stopLoss, takeProfit };
  }

  private async emergencyMarketClose(
    symbol: string,
    exitSide: 'BUY' | 'SELL',
    qty: number,
    stepDecimals: number,
  ): Promise<{ closed: boolean; orderId: string | null }> {
    try {
      const resp = await this.client.signedRequest<RawOrderResp>(
        'POST',
        '/fapi/v1/order',
        {
          symbol,
          side: exitSide,
          type: 'MARKET',
          quantity: formatQty(qty, stepDecimals),
          reduceOnly: 'true',
          newOrderRespType: 'RESULT',
        },
        SAFETY_TIMEOUT_MS,
      );
      return { closed: true, orderId: resp.orderId !== undefined ? String(resp.orderId) : null };
    } catch (error) {
      if (error instanceof BinanceApiError && error.code === -2022) {
        const check = await this.fetchSymbolPositionChecked(symbol);
        if (!check.ok) {
          this.log(`Emergency close -2022 position verify failed for ${symbol}: ${check.error}`);
          return { closed: false, orderId: null };
        }
        const rawAmt = Number(check.risk?.positionAmt ?? 0);
        const liveAmt = Math.abs(rawAmt);
        if (liveAmt <= 0) {
          return { closed: true, orderId: null };
        }
        const sameSide = exitSide === 'SELL' ? rawAmt > 0 : rawAmt < 0;
        if (sameSide) {
          await this.cancelRegularSymbolOrders(symbol, true);
          try {
            const retryResp = await this.client.signedRequest<RawOrderResp>(
              'POST',
              '/fapi/v1/order',
              {
                symbol,
                side: exitSide,
                type: 'MARKET',
                quantity: formatQty(liveAmt, stepDecimals),
                reduceOnly: 'true',
                newOrderRespType: 'RESULT',
              },
              SAFETY_TIMEOUT_MS,
            );
            return {
              closed: true,
              orderId: retryResp.orderId !== undefined ? String(retryResp.orderId) : null,
            };
          } catch (retryError) {
            if (retryError instanceof BinanceApiError && retryError.code === -2022) {
              const afterCheck = await this.fetchSymbolPositionChecked(symbol);
              if (afterCheck.ok && Math.abs(Number(afterCheck.risk?.positionAmt ?? 0)) <= 0) {
                return { closed: true, orderId: null };
              }
            }
            this.log(`Emergency close retry failed for ${symbol}: ${messageOf(retryError)}`);
            return { closed: false, orderId: null };
          }
        }
      }
      this.log(`Emergency close failed for ${symbol}: ${messageOf(error)}`);
      return { closed: false, orderId: null };
    }
  }

  /** Builds a conservative fallback closed trade when an emergency-closed orphan's fill lookup fails. */
  private buildFallbackClosedTrade(
    pos: BotOpenPosition,
    exitReason: BotExitReason,
    closeOrderId: string | null,
    now: number,
  ): BotClosedTrade {
    const dir = pos.side === 'LONG' ? 1 : -1;
    const qty = pos.initialQty ?? pos.qty;
    const exitPrice = pos.markPrice > 0 ? pos.markPrice : pos.fillPrice;
    const grossUsdt = dir * qty * (exitPrice - pos.fillPrice);
    const actualRisk = Math.max(1e-9, pos.actualRiskUsdt);
    const tradeR = grossUsdt / actualRisk;
    const slippagePct = pos.entrySignal > 0 ? (dir * (pos.entrySignal - pos.fillPrice)) / pos.entrySignal : 0;
    return {
      tradeId: pos.tradeId,
      mode: 'LIVE',
      symbol: pos.symbol,
      side: pos.side,
      won: grossUsdt > 0,
      exitWon:
        exitReason === 'TAKE_PROFIT' ||
        ((exitReason === 'MANUAL_CLOSE' || exitReason === 'PARTIAL_TP_SL') && grossUsdt > 0),
      r: round4(tradeR),
      priceR: round4(tradeR),
      fundingR: 0,
      slPct: pos.slPct,
      tpPct: pos.tpPct,
      ...(pos.atrMult !== undefined ? { atrMult: pos.atrMult } : {}),
      ...(pos.rr !== undefined ? { rr: pos.rr } : {}),
      openedAt: pos.openedAt,
      time: Math.max(pos.openedAt, now),
      barOpenTime: pos.barOpenTime,
      entry: pos.entrySignal,
      fillPrice: pos.fillPrice,
      exitPrice: Number(exitPrice.toFixed(pos.decimals)),
      slippagePct: round4(slippagePct),
      stopLoss: pos.stopLoss,
      takeProfit: pos.takeProfit,
      qty,
      leverage: pos.leverage,
      plannedRiskUsdt: pos.plannedRiskUsdt,
      actualRiskUsdt: pos.actualRiskUsdt,
      feeUsdt: 0,
      fundingUsdt: 0,
      netUsdt: round2(grossUsdt),
      tpOrderType: pos.tpOrderType,
      exitReason,
      orderId: pos.entryOrderId ?? closeOrderId ?? null,
      decimals: pos.decimals,
      confidenceScore: pos.confidenceScore,
      confidenceTier: pos.confidenceTier,
      checks: pos.checks ?? null,
      oiChange12h: pos.oiChange12h ?? null,
      takerBuyRatio: pos.takerBuyRatio ?? null,
    };
  }

  /**
   * Reconciles a closed live trade across 7-day paginated userTrades + income:
   * - Resolves triggered algo child actualOrderId from GET /fapi/v1/algoOrder
   * - Converts non-USDT (BNB) commissions via BNBUSDT price
   * - Queries funding through closedAt + 30s and filters to settlement boundaries inside (openedAt, closedAt]
   * - Classifies TAKE_PROFIT, STOP_LOSS, PARTIAL_TP_SL, MANUAL_CLOSE, EMERGENCY_CLOSE, LIQUIDATION, ADL, SETTLEMENT.
   */
  private async reconcileClosedTrade(
    pos: BotOpenPosition,
    forcedReason: BotExitReason | null,
    knownCloseOrderId: string | null,
    now: number,
  ): Promise<BotClosedTrade> {
    const meta = this.orderMeta.get(pos.symbol);
    const barOpenSec = Math.floor(pos.barOpenTime / 1000);
    const slClientId = meta?.slClientId ?? buildCompactClientId('s', pos.symbol, barOpenSec);
    const tpClientId = meta?.tpClientId ?? buildCompactClientId('t', pos.symbol, barOpenSec);
    const entryOrderId = meta?.entryOrderId ?? pos.entryOrderId ?? null;
    const slAlgoId = meta?.slAlgoId ?? pos.slAlgoId ?? null;
    const tpAlgoId = meta?.tpAlgoId ?? pos.tpAlgoId ?? null;
    const tpLimitOrderId = meta?.tpOrderId ?? pos.tpOrderId ?? null;

    // Resolve triggered algo child orderIds when available.
    const slChildOrderId = await this.resolveAlgoChildOrderId(slAlgoId, slClientId);
    const tpChildOrderId =
      pos.tpOrderType === 'MARKET'
        ? await this.resolveAlgoChildOrderId(tpAlgoId, tpClientId)
        : tpLimitOrderId;

    const queryNow = Math.max(now, this.nowFn());
    const queryEnd = queryNow + 5_000;
    const trades = await this.fetchPaginatedUserTrades(pos.symbol, pos.openedAt - 60_000, queryEnd);
    const exitSide = pos.side === 'LONG' ? 'SELL' : 'BUY';
    const targetQty = pos.initialQty ?? pos.qty;

    const entryCandidates = trades.filter((t) => t.side !== exitSide && t.time >= pos.openedAt - 60_000);
    const entryFills = entryOrderId
      ? entryCandidates.filter((t) => String(t.orderId) === entryOrderId)
      : collectFillsToQty(entryCandidates, targetQty);
    const earliestEntryTime =
      entryFills.length > 0
        ? entryFills.reduce((min, f) => Math.min(min, f.time), Infinity)
        : pos.openedAt - 5_000;

    // Accumulate exit fills chronologically up to initialQty so partial TP + SL/manual/liquidation fills
    // are all captured without absorbing exit fills from a later manual trade after an outage.
    const exitCandidates = trades.filter((t) => t.side === exitSide && t.time >= earliestEntryTime);
    const closingFills = collectFillsToQty(exitCandidates, targetQty);

    // Use actual latest closing fill timestamp (never overwrite with later reconcile wall-clock now).
    const closedAt =
      closingFills.length > 0 ? closingFills.reduce((max, t) => Math.max(max, t.time), 0) : queryNow;
    const [incomeRows, forceOrders] = await Promise.all([
      this.fetchPaginatedIncome(pos.symbol, pos.openedAt, closedAt + FUNDING_JITTER_MS),
      this.fetchForceOrders(pos.symbol, pos.openedAt, closedAt + FUNDING_JITTER_MS),
    ]);

    // Filter FUNDING_FEE to scheduled hourly settlement boundaries strictly inside (openedAt, closedAt].
    const fundingUsdt = incomeRows
      .filter((row) => row.incomeType === 'FUNDING_FEE')
      .filter((row) => {
        const boundary = Math.round(row.time / 3_600_000) * 3_600_000;
        return boundary > pos.openedAt && boundary <= closedAt;
      })
      .reduce((sum, row) => sum + Number(row.income), 0);

    const hasSettlement = incomeRows.some((r) => r.incomeType === 'DELIVERED_SETTELMENT');
    const hasForceLiq = forceOrders.some((f) => f.autoCloseType === 'LIQUIDATION');
    const hasForceAdl = forceOrders.some((f) => f.autoCloseType === 'ADL');
    const hasLiquidation =
      hasForceLiq ||
      incomeRows.some((r) => r.incomeType === 'INSURANCE_CLEAR' || /liquidation/i.test(r.info ?? ''));
    const hasAdl = hasForceAdl || incomeRows.some((r) => /adl/i.test(r.info ?? '') || r.incomeType === 'ADL');

    // Compute fees (converting BNB or other non-USDT commission assets to USDT).
    const allTradeFills = [...entryFills, ...closingFills];
    let bnbPrice: number | null = null;
    let feeUsdt = 0;
    for (const fill of allTradeFills) {
      const comm = Math.abs(Number(fill.commission) || 0);
      if (comm <= 0) continue;
      if (
        fill.commissionAsset === 'USDT' ||
        fill.commissionAsset === 'BUSD' ||
        fill.commissionAsset === 'USDC'
      ) {
        feeUsdt += comm;
      } else if (fill.commissionAsset === 'BNB') {
        if (bnbPrice === null) bnbPrice = await this.fetchSymbolPrice('BNBUSDT');
        feeUsdt += comm * (bnbPrice ?? 0);
      } else {
        const assetPrice = await this.fetchSymbolPrice(`${fill.commissionAsset}USDT`);
        feeUsdt += comm * (assetPrice ?? 0);
      }
    }

    // VWAP exit price & gross realized PnL across all closing fills (handles partial TP + SL cleanly!).
    const totalExitQty = closingFills.reduce((sum, f) => sum + Number(f.qty), 0);
    const vwapExit =
      totalExitQty > 0
        ? closingFills.reduce((sum, f) => sum + Number(f.price) * Number(f.qty), 0) / totalExitQty
        : pos.markPrice;
    const dir = directionOf(pos.side);
    const realizedFromTrades = closingFills.reduce((sum, f) => sum + Number(f.realizedPnl), 0);
    const settlementIncome = hasSettlement
      ? incomeRows
          .filter((r) => r.incomeType === 'DELIVERED_SETTELMENT')
          .reduce((sum, r) => sum + Number(r.income), 0)
      : 0;
    const insuranceClearIncome = incomeRows
      .filter((r) => r.incomeType === 'INSURANCE_CLEAR')
      .reduce((sum, r) => sum + Number(r.income), 0);
    const grossUsdt =
      closingFills.length > 0
        ? realizedFromTrades + insuranceClearIncome
        : hasSettlement
          ? settlementIncome
          : insuranceClearIncome !== 0
            ? insuranceClearIncome
            : dir * (pos.initialQty ?? pos.qty) * (vwapExit - pos.fillPrice);

    const netUsdt = grossUsdt - feeUsdt + fundingUsdt;
    const actualRisk = Math.max(1e-9, pos.actualRiskUsdt);
    const priceR = (grossUsdt - feeUsdt) / actualRisk;
    const fundingR = fundingUsdt / actualRisk;
    const tradeR = netUsdt / actualRisk;

    // Classify exit reason accurately (including PARTIAL_TP_SL, LIQUIDATION, ADL, SETTLEMENT, external MANUAL_CLOSE).
    const hasSlFill =
      slChildOrderId !== null && closingFills.some((f) => String(f.orderId) === slChildOrderId);
    const hasTpFill =
      tpChildOrderId !== null && closingFills.some((f) => String(f.orderId) === tpChildOrderId);
    const slDist = Math.abs(pos.fillPrice - pos.stopLoss);
    const innerBuf = slDist > 0 ? slDist * 0.05 : Math.min(pos.stopLoss, pos.takeProfit) * (pos.slPct * 0.05);
    const bracketLo = Math.min(pos.stopLoss, pos.takeProfit) + innerBuf;
    const bracketHi = Math.max(pos.stopLoss, pos.takeProfit) - innerBuf;
    const closedInsideBracket =
      closingFills.length > 0 &&
      pos.stopLoss > 0 &&
      pos.takeProfit > 0 &&
      bracketLo < bracketHi &&
      vwapExit > bracketLo &&
      vwapExit < bracketHi;
    let exitReason: BotExitReason;
    if (forcedReason) {
      exitReason = forcedReason;
    } else if (hasSettlement) {
      exitReason = 'SETTLEMENT';
    } else if (hasLiquidation) {
      exitReason = 'LIQUIDATION';
    } else if (hasAdl) {
      exitReason = 'ADL';
    } else if (hasTpFill && hasSlFill) {
      exitReason = 'PARTIAL_TP_SL';
    } else if (hasTpFill) {
      exitReason = 'TAKE_PROFIT';
    } else if (hasSlFill) {
      exitReason = 'STOP_LOSS';
    } else if (closedInsideBracket) {
      exitReason = 'MANUAL_CLOSE';
    } else {
      exitReason = grossUsdt > 0 ? 'TAKE_PROFIT' : 'STOP_LOSS';
    }

    // Signed fractional slippage: negative = adverse fill vs signal price, positive = favorable fill.
    const slippagePct = pos.entrySignal > 0 ? (dir * (pos.entrySignal - pos.fillPrice)) / pos.entrySignal : 0;

    return {
      tradeId: pos.tradeId,
      mode: 'LIVE',
      symbol: pos.symbol,
      side: pos.side,
      won: netUsdt > 0,
      exitWon:
        exitReason === 'TAKE_PROFIT' ||
        ((exitReason === 'MANUAL_CLOSE' || exitReason === 'PARTIAL_TP_SL') && grossUsdt > 0),
      r: round4(tradeR),
      priceR: round4(priceR),
      fundingR: round4(fundingR),
      slPct: pos.slPct,
      tpPct: pos.tpPct,
      ...(pos.atrMult !== undefined ? { atrMult: pos.atrMult } : {}),
      ...(pos.rr !== undefined ? { rr: pos.rr } : {}),
      openedAt: pos.openedAt,
      time: closedAt,
      barOpenTime: pos.barOpenTime,
      entry: pos.entrySignal,
      fillPrice: pos.fillPrice,
      exitPrice: Number(vwapExit.toFixed(pos.decimals)),
      slippagePct: round4(slippagePct),
      stopLoss: pos.stopLoss,
      takeProfit: pos.takeProfit,
      qty: pos.initialQty ?? pos.qty,
      leverage: pos.leverage,
      plannedRiskUsdt: pos.plannedRiskUsdt,
      actualRiskUsdt: pos.actualRiskUsdt,
      // Signed negative cashflow convention matching fundingUsdt and contract/brkt-bot-results.json.
      feeUsdt: round4(-feeUsdt),
      fundingUsdt: round4(fundingUsdt),
      netUsdt: round2(netUsdt),
      tpOrderType: pos.tpOrderType,
      exitReason,
      orderId: entryOrderId ?? knownCloseOrderId ?? null,
      decimals: pos.decimals,
      confidenceScore: pos.confidenceScore,
      confidenceTier: pos.confidenceTier,
      checks: pos.checks ?? null,
      oiChange12h: pos.oiChange12h ?? null,
      takerBuyRatio: pos.takerBuyRatio ?? null,
    };
  }

  private async resolveAlgoChildOrderId(algoId: string | null, clientAlgoId: string): Promise<string | null> {
    try {
      const params: Record<string, string> = algoId ? { algoId } : { clientAlgoId };
      const resp = await this.client.signedRequest<RawAlgoOrderResp>('GET', '/fapi/v1/algoOrder', params);
      const child = resp.actualOrderId ?? resp.orderId;
      const text = child !== undefined ? String(child).trim() : '';
      return text !== '' && text !== '0' ? text : null;
    } catch {
      return null;
    }
  }

  private async fetchForceOrders(
    symbol: string,
    startTime: number,
    endTime: number,
  ): Promise<RawForceOrder[]> {
    try {
      const clampedStart = Math.max(0, startTime, endTime - SEVEN_DAYS_MS + 60_000);
      const rows = await this.client.signedRequest<RawForceOrder[]>(
        'GET',
        '/fapi/v1/allForceOrders',
        { symbol, startTime: clampedStart, endTime, limit: 50 },
        SAFETY_TIMEOUT_MS,
      );
      return Array.isArray(rows) ? rows : [];
    } catch {
      return [];
    }
  }

  private async fetchPaginatedUserTrades(
    symbol: string,
    startTime: number,
    endTime: number,
  ): Promise<RawUserTrade[]> {
    const out: RawUserTrade[] = [];
    const seen = new Set<number>();
    let cursor = Math.max(0, startTime);
    while (cursor <= endTime) {
      const chunkEnd = Math.min(endTime, cursor + SEVEN_DAYS_MS - 1);
      const rows = await this.client.signedRequest<RawUserTrade[]>('GET', '/fapi/v1/userTrades', {
        symbol,
        startTime: cursor,
        endTime: chunkEnd,
        limit: 1000,
      });
      for (const row of rows) {
        if (!seen.has(row.id)) {
          seen.add(row.id);
          out.push(row);
        }
      }
      cursor = chunkEnd + 1;
    }
    return out.sort((a, b) => a.time - b.time);
  }

  private async fetchPaginatedIncome(
    symbol: string,
    startTime: number,
    endTime: number,
  ): Promise<RawIncomeRow[]> {
    const out: RawIncomeRow[] = [];
    let cursor = Math.max(0, startTime);
    while (cursor <= endTime) {
      const chunkEnd = Math.min(endTime, cursor + SEVEN_DAYS_MS - 1);
      const rows = await this.client.signedRequest<RawIncomeRow[]>('GET', '/fapi/v1/income', {
        symbol,
        startTime: cursor,
        endTime: chunkEnd,
        limit: 1000,
      });
      out.push(...rows);
      cursor = chunkEnd + 1;
    }
    return out;
  }

  private async fetchBalanceSummary(): Promise<{
    walletUsdt: number;
    freeMarginUsdt: number;
    unrealizedPnlUsdt: number;
  }> {
    const rows = await this.client.signedRequest<RawBalanceRow[]>('GET', '/fapi/v2/balance');
    const usdt = rows.find((r) => r.asset === 'USDT');
    return {
      walletUsdt: round2(Number(usdt?.balance ?? 0)),
      freeMarginUsdt: round2(Number(usdt?.availableBalance ?? 0)),
      unrealizedPnlUsdt: round2(Number(usdt?.crossUnPnl ?? 0)),
    };
  }

  private async fetchSymbolPosition(symbol: string): Promise<RawPositionRisk | null> {
    const rows = await this.client.signedRequest<RawPositionRisk[]>(
      'GET',
      '/fapi/v2/positionRisk',
      { symbol },
      SAFETY_TIMEOUT_MS,
    );
    return rows.find((r) => r.symbol === symbol) ?? null;
  }

  private async fetchSymbolPositionChecked(
    symbol: string,
  ): Promise<{ ok: true; risk: RawPositionRisk | null } | { ok: false; error: string }> {
    try {
      const risk = await this.fetchSymbolPosition(symbol);
      return { ok: true, risk };
    } catch (error) {
      return { ok: false, error: messageOf(error) };
    }
  }

  private async fetchMarkPrice(symbol: string): Promise<number | null> {
    try {
      const resp = await this.client.publicGet<{ markPrice?: string }>(
        `/fapi/v1/premiumIndex?symbol=${encodeURIComponent(symbol)}`,
        SAFETY_TIMEOUT_MS,
      );
      const val = Number(resp.markPrice);
      return Number.isFinite(val) && val > 0 ? val : null;
    } catch {
      const pos = await this.fetchSymbolPosition(symbol).catch(() => null);
      const val = Number(pos?.markPrice);
      return Number.isFinite(val) && val > 0 ? val : null;
    }
  }

  private async fetchSymbolPrice(symbol: string): Promise<number | null> {
    try {
      const resp = await this.client.publicGet<{ price?: string }>(
        `/fapi/v1/ticker/price?symbol=${encodeURIComponent(symbol)}`,
        SAFETY_TIMEOUT_MS,
      );
      const val = Number(resp.price);
      return Number.isFinite(val) && val > 0 ? val : null;
    } catch {
      return null;
    }
  }

  private async findOpenAlgoOrder(symbol: string, clientAlgoId: string): Promise<RawAlgoOrderResp | null> {
    try {
      const rows = await this.client.signedRequest<RawAlgoOrderResp[]>(
        'GET',
        '/fapi/v1/openAlgoOrders',
        { symbol },
        SAFETY_TIMEOUT_MS,
      );
      const hit = rows.find((r) => r.clientAlgoId === clientAlgoId);
      if (hit) return hit;
    } catch {
      // Fall back to direct algoOrder lookup below.
    }
    try {
      const direct = await this.client.signedRequest<RawAlgoOrderResp>(
        'GET',
        '/fapi/v1/algoOrder',
        { clientAlgoId },
        SAFETY_TIMEOUT_MS,
      );
      const status = (direct.algoStatus ?? direct.status ?? '').toUpperCase();
      if (status === 'NEW' || status === 'WORKING') return direct;
      return null;
    } catch {
      return null;
    }
  }

  private async findOpenOrder(symbol: string, clientOrderId: string): Promise<RawOrderResp | null> {
    try {
      const rows = await this.client.signedRequest<RawOrderResp[]>(
        'GET',
        '/fapi/v1/openOrders',
        { symbol },
        SAFETY_TIMEOUT_MS,
      );
      return rows.find((r) => r.clientOrderId === clientOrderId) ?? null;
    } catch {
      return null;
    }
  }

  private async cancelEndpointOrders(
    symbol: string,
    path: '/fapi/v1/allOpenOrders' | '/fapi/v1/algoOpenOrders',
    singleQuickAttempt = false,
  ): Promise<{ ok: boolean; error?: string }> {
    const attempts = singleQuickAttempt ? 1 : 2;
    const timeoutMs = singleQuickAttempt ? QUICK_CANCEL_TIMEOUT_MS : SAFETY_TIMEOUT_MS;
    let lastErr = '';
    for (let attempt = 0; attempt < attempts; attempt++) {
      try {
        await this.client.signedRequest('DELETE', path, { symbol }, timeoutMs);
        return { ok: true };
      } catch (error) {
        // -2011 / -2013 mean no open orders existed to cancel (safe no-op).
        if (error instanceof BinanceApiError && (error.code === -2011 || error.code === -2013)) {
          return { ok: true };
        }
        lastErr = `${path}: ${messageOf(error)}`;
        if (attempt + 1 < attempts) await wait(this.retryDelaysMs[0] ?? 250);
      }
    }
    this.log(`Cancel open orders failed on ${symbol}: ${lastErr}`);
    return { ok: false, error: lastErr };
  }

  private async cancelRegularSymbolOrders(
    symbol: string,
    singleQuickAttempt = false,
  ): Promise<{ ok: boolean; error?: string }> {
    return this.cancelEndpointOrders(symbol, '/fapi/v1/allOpenOrders', singleQuickAttempt);
  }

  private async cancelAlgoSymbolOrders(symbol: string): Promise<{ ok: boolean; error?: string }> {
    return this.cancelEndpointOrders(symbol, '/fapi/v1/algoOpenOrders', false);
  }

  private async cancelAllSymbolOrders(symbol: string): Promise<{ ok: boolean; error?: string }> {
    const reg = await this.cancelRegularSymbolOrders(symbol, false);
    const algo = await this.cancelAlgoSymbolOrders(symbol);
    const failures = [reg.error, algo.error].filter((e): e is string => Boolean(e));
    if (failures.length > 0) {
      return { ok: false, error: failures.join('; ') };
    }
    return { ok: true };
  }

  private async resolveStepDecimals(
    symbol: string,
    pos: BotOpenPosition | null,
    now: number,
  ): Promise<number> {
    const fromMeta = this.orderMeta.get(symbol)?.stepDecimals;
    if (typeof fromMeta === 'number' && Number.isFinite(fromMeta)) return fromMeta;
    if (typeof pos?.stepDecimals === 'number' && Number.isFinite(pos.stepDecimals)) return pos.stepDecimals;
    const prec = await this.resolveSymbolPrecision(symbol, now);
    if (prec) return prec.stepDecimals;
    return pos ? inferQtyDecimals(pos.initialQty ?? pos.qty) : 0;
  }

  private async resolveSymbolPrecision(symbol: string, now: number): Promise<SymbolPrecision | null> {
    if (
      this.symbolPrecisionLoadedAt > 0 &&
      Math.abs(now - this.symbolPrecisionLoadedAt) < 6 * 3_600_000 &&
      this.symbolPrecision.has(symbol)
    ) {
      return this.symbolPrecision.get(symbol) ?? null;
    }
    try {
      const info = await this.client.publicGet<RawExchangeInfoResp>(
        '/fapi/v1/exchangeInfo',
        SAFETY_TIMEOUT_MS,
      );
      const next = new Map<string, SymbolPrecision>();
      for (const s of info.symbols ?? []) {
        const lot = parseDualLotRules(s);
        if (!lot) continue;
        const step = commonLotStep(lot.marketLot.stepSize, lot.limitLot.stepSize);
        const tickStr = s.filters.find((f) => f.filterType === 'PRICE_FILTER')?.tickSize ?? '0.0001';
        const priceDecimals = tickStr.replace(/0+$/, '').split('.')[1]?.length ?? 0;
        next.set(s.symbol, { stepDecimals: decimalsOfStep(step), priceDecimals });
      }
      if (next.size > 0) {
        this.symbolPrecision = next;
        this.symbolPrecisionLoadedAt = now;
      }
      return this.symbolPrecision.get(symbol) ?? null;
    } catch {
      return this.symbolPrecision.get(symbol) ?? null;
    }
  }

  private readPendingFile(): Record<string, PendingBotEntry> {
    try {
      if (!existsSync(this.pendingFilePath)) return {};
      const parsed = JSON.parse(readFileSync(this.pendingFilePath, 'utf8'));
      return typeof parsed === 'object' && parsed !== null ? parsed : {};
    } catch {
      return {};
    }
  }

  private savePendingEntry(entry: PendingBotEntry): void {
    const map = this.readPendingFile();
    map[entry.symbol] = entry;
    this.writePendingFile(map);
  }

  private removePendingEntry(symbol: string): void {
    const map = this.readPendingFile();
    if (!(symbol in map)) return;
    delete map[symbol];
    this.writePendingFile(map);
  }

  private writePendingFile(map: Record<string, PendingBotEntry>): void {
    mkdirSync(dirname(this.pendingFilePath), { recursive: true });
    const tmp = `${this.pendingFilePath}.tmp`;
    writeFileSync(tmp, `${JSON.stringify(map, null, 2)}\n`, 'utf8');
    renameSync(tmp, this.pendingFilePath);
  }
}

function parseBarOpenSecFromClientId(id: string): number | null {
  const parts = id.split('_');
  if (parts.length < 4) return null;
  const parsed = Number.parseInt(parts[1], 36);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
}

function isSameBarClientId(actual: string, expected: string): boolean {
  const cut = expected.lastIndexOf('_');
  return cut > 0 ? actual.startsWith(expected.slice(0, cut + 1)) : actual === expected;
}

function inferQtyDecimals(qty: number): number {
  if (!Number.isFinite(qty) || qty <= 0) return 0;
  const text = qty.toString().toLowerCase();
  if (text.includes('e-')) return Number(text.split('e-')[1]);
  const dot = text.indexOf('.');
  return dot === -1 ? 0 : text.length - dot - 1;
}

function collectFillsToQty(candidates: readonly RawUserTrade[], targetQty: number): RawUserTrade[] {
  const sorted = [...candidates].sort((a, b) => a.time - b.time || a.id - b.id);
  if (targetQty <= 0) return sorted;
  const out: RawUserTrade[] = [];
  let cumQty = 0;
  let closingOrderId: string | null = null;
  for (const fill of sorted) {
    const fillOrderId = String(fill.orderId);
    if (closingOrderId !== null) {
      if (fillOrderId === closingOrderId) out.push(fill);
      continue;
    }
    out.push(fill);
    cumQty += Math.abs(Number(fill.qty) || 0);
    if (cumQty >= targetQty - 1e-8) {
      closingOrderId = fillOrderId;
    }
  }
  return out;
}

const messageOf = (error: unknown): string => (error instanceof Error ? error.message : String(error));
