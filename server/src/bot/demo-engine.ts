import { fetchFundingRates, type FundingRate } from '../binance/client.ts';
import type { BrktConfidenceResult } from '../brkt/confidence.ts';
import type { Brkt3GateState } from '../brkt/trades.ts';
import { roundPrice } from '../price.ts';
import type { PickKind } from '../scan/pick-coins.ts';
import type { Candle } from '../strategy/candles.ts';
import { directionOf, type Side } from '../strategy/setup.ts';
import type { BotLeverage, BotTpOrderType } from './settings.ts';
import { buildCompactClientId } from './sizing.ts';
import type { BotClosedTrade, BotExitReason, BotOpenPosition } from './types.ts';

export const DEMO_ENTRY_SLIPPAGE = 0.001; // 0.10% adverse market entry slippage
export const DEMO_SL_SLIPPAGE = 0.001; // 0.10% adverse STOP_MARKET exit slippage
export const DEMO_TAKER_FEE = 0.0005; // 0.05% USDT-M Futures taker fee
export const DEMO_MAKER_FEE = 0.0002; // 0.02% USDT-M Futures maker fee
const FUNDING_OPEN_GRACE_MS = 60_000;

const round2 = (value: number): number => Math.round(value * 100) / 100;
const round4 = (value: number): number => Math.round(value * 10_000) / 10_000;

export interface BotSignalCandidate {
  symbol: string;
  side: Side;
  rank: number;
  pickKind: PickKind;
  barOpenTime: number;
  barCloseTime: number;
  openedAt: number;
  entryPrice: number;
  stopLoss: number;
  takeProfit: number;
  slPct: number;
  tpPct: number;
  atrMult: number;
  rr: number;
  livePrice: number;
  decimals: number;
  tick: number;
  confidence: BrktConfidenceResult;
  brkt3: Brkt3GateState;
  tierMult: number;
}

export interface BotMarketBarUpdate {
  symbol: string;
  closedBars: Candle[];
  liveBar: Candle | null;
  markPrice: number;
  decimals: number;
  tick: number;
}

export interface DemoOpenRecord {
  position: BotOpenPosition;
  entryFeeUsdt: number;
  orderId: string;
  tick: number;
  confidence: BrktConfidenceResult;
  brkt3: Brkt3GateState;
}

export interface DemoLedgerState {
  epoch: number;
  startingUsdt: number;
  realizedBalance: number;
  open: Record<string, DemoOpenRecord>;
}

export type FundingFetcher = (symbol: string, startTime: number, endTime: number) => Promise<FundingRate[]>;

function snapTick(value: number, tick: number, decimals: number): number {
  if (tick <= 0) return Number(value.toFixed(decimals));
  return roundPrice(value, { tick, decimals });
}

/**
 * Virtual Demo execution engine running on live Binance Mainnet prices, real exchange lot rules,
 * real settled funding rates, 0.10% entry + SL slippage, and strict Limit TP penetration.
 */
export class VirtualDemoEngine {
  private state: DemoLedgerState;
  private readonly fetchFunding: FundingFetcher;
  private readonly log: (text: string) => void;

  constructor(
    saved: DemoLedgerState | null,
    startingUsdt: number,
    fetchFunding: FundingFetcher = fetchFundingRates,
    log: (text: string) => void = () => {},
  ) {
    this.state = saved
      ? structuredClone(saved)
      : {
          epoch: 1,
          startingUsdt,
          realizedBalance: startingUsdt,
          open: {},
        };
    this.fetchFunding = fetchFunding;
    this.log = log;
  }

  snapshot(): DemoLedgerState {
    return structuredClone(this.state);
  }

  get epoch(): number {
    return this.state.epoch;
  }

  get startingUsdt(): number {
    return this.state.startingUsdt;
  }

  get realizedBalance(): number {
    return this.state.realizedBalance;
  }

  openPositions(): BotOpenPosition[] {
    return Object.values(this.state.open).map((r) => ({ ...r.position }));
  }

  hasOpen(symbol: string): boolean {
    return symbol in this.state.open;
  }

  lockedMarginUsdt(): number {
    return Object.values(this.state.open).reduce((sum, r) => sum + r.position.marginUsdt, 0);
  }

  unrealizedPnlUsdt(): number {
    return Object.values(this.state.open).reduce((sum, r) => sum + r.position.unrealizedPnlUsdt, 0);
  }

  freeMarginUsdt(): number {
    return Math.max(
      0,
      this.state.realizedBalance - this.lockedMarginUsdt() + Math.min(0, this.unrealizedPnlUsdt()),
    );
  }

  /** Syncs startingUsdt immediately when no demo trades have been taken yet in this epoch. */
  syncStartingBalance(startingUsdt: number, hasClosedTrades: boolean): void {
    this.state.startingUsdt = startingUsdt;
    if (!hasClosedTrades && Object.keys(this.state.open).length === 0) {
      this.state.realizedBalance = startingUsdt;
    }
  }

  /** Clears all Demo positions and starts a fresh epoch at [startingUsdt]. */
  reset(startingUsdt: number): number {
    this.state = {
      epoch: this.state.epoch + 1,
      startingUsdt,
      realizedBalance: startingUsdt,
      open: {},
    };
    return this.state.epoch;
  }

  /** Opens a simulated Demo position with 0.10% adverse market slippage and 0.05% taker fee. */
  openTrade(input: {
    candidate: BotSignalCandidate;
    qty: number;
    leverage: BotLeverage;
    tpOrderType: BotTpOrderType;
    plannedRiskUsdt: number;
    now: number;
  }): BotOpenPosition {
    const { candidate, qty, leverage, tpOrderType, plannedRiskUsdt, now } = input;
    const dir = directionOf(candidate.side);
    const slipped = candidate.livePrice * (1 + dir * DEMO_ENTRY_SLIPPAGE);
    const fillPrice = snapTick(slipped, candidate.tick, candidate.decimals);
    const entryFeeUsdt = qty * fillPrice * DEMO_TAKER_FEE;
    const actualRiskUsdt = Math.max(1e-9, qty * Math.abs(fillPrice - candidate.stopLoss));
    const marginUsdt = (qty * fillPrice) / leverage;
    const barOpenSec = Math.floor(candidate.barOpenTime / 1000);
    const orderId = buildCompactClientId('e', candidate.symbol, barOpenSec);
    const tradeId = `demo_${this.state.epoch}_${candidate.symbol}_${barOpenSec}`;

    const unrealizedPnlUsdt = dir * qty * (candidate.livePrice - fillPrice);
    const position: BotOpenPosition = {
      tradeId,
      mode: 'DEMO',
      symbol: candidate.symbol,
      side: candidate.side,
      openedAt: now,
      barOpenTime: candidate.barOpenTime,
      qty,
      entrySignal: candidate.entryPrice,
      fillPrice,
      markPrice: candidate.livePrice,
      stopLoss: candidate.stopLoss,
      takeProfit: candidate.takeProfit,
      slPct: candidate.slPct,
      tpPct: candidate.tpPct,
      atrMult: candidate.atrMult,
      rr: candidate.rr,
      leverage,
      plannedRiskUsdt: round4(plannedRiskUsdt),
      actualRiskUsdt: round4(actualRiskUsdt),
      marginUsdt: round4(marginUsdt),
      unrealizedPnlUsdt: round2(unrealizedPnlUsdt),
      unrealizedR: round4(unrealizedPnlUsdt / actualRiskUsdt),
      slArmed: true,
      tpArmed: true,
      tpOrderType,
      decimals: candidate.decimals,
      confidenceScore: candidate.confidence.score,
      confidenceTier: candidate.confidence.tier,
    };

    this.state.open[candidate.symbol] = {
      position,
      entryFeeUsdt,
      orderId,
      tick: candidate.tick,
      confidence: candidate.confidence,
      brkt3: candidate.brkt3,
    };
    return { ...position };
  }

  /** Evaluates conservative stop-first and strict Limit-penetration TP exits across closed + live candles. */
  async processMarketUpdates(updates: readonly BotMarketBarUpdate[], now: number): Promise<BotClosedTrade[]> {
    const closed: BotClosedTrade[] = [];
    for (const update of updates) {
      const record = this.state.open[update.symbol];
      if (!record) continue;

      const sortedClosed = [...update.closedBars].sort((a, b) => a.openTime - b.openTime);
      let exited: BotClosedTrade | null = null;

      for (const bar of sortedClosed) {
        if (bar.closeTime <= record.position.openedAt) continue;
        const hit = checkDemoCandleExit(record.position, bar, bar.closeTime);
        if (!hit) continue;
        exited = await this.settle(record, hit.exitReason, hit.rawExitPrice, hit.feeRate, hit.closedAt);
        break;
      }

      if (!exited && update.liveBar) {
        const live = update.liveBar;
        const freshOpenGrace =
          live.openTime >= record.position.barOpenTime && now - record.position.openedAt < 60_000;
        if (!freshOpenGrace && live.closeTime >= record.position.openedAt) {
          const hit = checkDemoCandleExit(record.position, live, now);
          if (hit) {
            exited = await this.settle(record, hit.exitReason, hit.rawExitPrice, hit.feeRate, hit.closedAt);
          }
        }
      }

      if (exited) {
        closed.push(exited);
      } else if (update.markPrice > 0 && Number.isFinite(update.markPrice)) {
        this.updateMark(record, update.markPrice);
      }
    }
    return closed;
  }

  /** Manually closes an open Demo trade at its latest mark price with market slippage and taker fee. */
  async closeManual(symbol: string, tradeId: string, now: number): Promise<BotClosedTrade | null> {
    const record = this.state.open[symbol];
    if (!record || record.position.tradeId !== tradeId) return null;
    const dir = directionOf(record.position.side);
    const rawExit = record.position.markPrice * (1 - dir * DEMO_SL_SLIPPAGE);
    return this.settle(record, 'MANUAL_CLOSE', rawExit, DEMO_TAKER_FEE, now);
  }

  private updateMark(record: DemoOpenRecord, markPrice: number): void {
    const pos = record.position;
    const dir = directionOf(pos.side);
    const pnl = dir * pos.qty * (markPrice - pos.fillPrice);
    pos.markPrice = markPrice;
    pos.unrealizedPnlUsdt = round2(pnl);
    pos.unrealizedR = round4(pnl / Math.max(1e-9, pos.actualRiskUsdt));
  }

  private async settle(
    record: DemoOpenRecord,
    exitReason: BotExitReason,
    rawExitPrice: number,
    exitFeeRate: number,
    closedAt: number,
  ): Promise<BotClosedTrade> {
    const pos = record.position;
    const dir = directionOf(pos.side);
    const exitPrice = snapTick(rawExitPrice, record.tick, pos.decimals);
    const grossUsdt = dir * pos.qty * (exitPrice - pos.fillPrice);
    const exitFeeUsdt = pos.qty * exitPrice * exitFeeRate;
    const feeUsdt = record.entryFeeUsdt + exitFeeUsdt;

    let fundingUsdt = 0;
    try {
      const start = pos.openedAt + FUNDING_OPEN_GRACE_MS;
      if (closedAt > start) {
        const rates = await this.fetchFunding(pos.symbol, start, closedAt);
        const rateSum = rates
          .filter((r) => r.fundingTime > start && r.fundingTime <= closedAt)
          .reduce((acc, r) => acc + r.fundingRate, 0);
        fundingUsdt = -dir * pos.qty * pos.fillPrice * rateSum;
      }
    } catch (error) {
      this.log(
        `Demo funding lookup failed for ${pos.symbol}: ${error instanceof Error ? error.message : error}`,
      );
    }

    const netUsdt = grossUsdt - feeUsdt + fundingUsdt;
    const actualRisk = Math.max(1e-9, pos.actualRiskUsdt);
    const priceR = (grossUsdt - feeUsdt) / actualRisk;
    const fundingR = fundingUsdt / actualRisk;
    const tradeR = netUsdt / actualRisk;
    // Signed fractional slippage: negative = adverse fill vs signal price, positive = favorable fill.
    const slippagePct = pos.entrySignal > 0 ? (dir * (pos.entrySignal - pos.fillPrice)) / pos.entrySignal : 0;

    delete this.state.open[pos.symbol];
    this.state.realizedBalance = round4(Math.max(0, this.state.realizedBalance + netUsdt));

    return {
      tradeId: pos.tradeId,
      mode: 'DEMO',
      symbol: pos.symbol,
      side: pos.side,
      won: netUsdt > 0,
      exitWon: exitReason === 'TAKE_PROFIT' || (exitReason === 'MANUAL_CLOSE' && grossUsdt > 0),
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
      exitPrice,
      slippagePct: round4(slippagePct),
      stopLoss: pos.stopLoss,
      takeProfit: pos.takeProfit,
      qty: pos.qty,
      leverage: pos.leverage,
      plannedRiskUsdt: pos.plannedRiskUsdt,
      actualRiskUsdt: pos.actualRiskUsdt,
      // Signed negative cashflow convention matching fundingUsdt and contract/brkt-bot-results.json.
      feeUsdt: round4(-feeUsdt),
      fundingUsdt: round4(fundingUsdt),
      netUsdt: round2(netUsdt),
      tpOrderType: pos.tpOrderType,
      exitReason,
      orderId: record.orderId,
      decimals: pos.decimals,
      confidenceScore: record.confidence.score,
      confidenceTier: record.confidence.tier,
      checks: { ...record.confidence.checks },
      oiChange12h:
        typeof record.brkt3.oiChange12h === 'number' && Number.isFinite(record.brkt3.oiChange12h)
          ? round4(record.brkt3.oiChange12h)
          : null,
      takerBuyRatio:
        typeof record.brkt3.takerBuyRatio === 'number' && Number.isFinite(record.brkt3.takerBuyRatio)
          ? round4(record.brkt3.takerBuyRatio)
          : null,
    };
  }
}

interface DemoExitHit {
  exitReason: BotExitReason;
  rawExitPrice: number;
  feeRate: number;
  closedAt: number;
}

/**
 * Evaluates a candle against an open Demo trade:
 * - Stop loss checked FIRST (with 0.10% adverse SL slippage + 0.05% taker fee).
 * - LIMIT TP requires strict penetration (high > tp for LONG, low < tp for SHORT) for 0.02% maker fill.
 * - MARKET TP triggers on touch (high >= tp / low <= tp) with 0.10% slippage + 0.05% taker fee.
 */
export function checkDemoCandleExit(
  position: Pick<BotOpenPosition, 'side' | 'stopLoss' | 'takeProfit' | 'tpOrderType'>,
  candle: Pick<Candle, 'high' | 'low'>,
  closedAt: number,
): DemoExitHit | null {
  if (position.side === 'LONG') {
    if (candle.low <= position.stopLoss) {
      return {
        exitReason: 'STOP_LOSS',
        rawExitPrice: position.stopLoss * (1 - DEMO_SL_SLIPPAGE),
        feeRate: DEMO_TAKER_FEE,
        closedAt,
      };
    }
    const tpHit =
      position.tpOrderType === 'LIMIT'
        ? candle.high > position.takeProfit
        : candle.high >= position.takeProfit;
    if (tpHit) {
      return {
        exitReason: 'TAKE_PROFIT',
        rawExitPrice:
          position.tpOrderType === 'LIMIT'
            ? position.takeProfit
            : position.takeProfit * (1 - DEMO_SL_SLIPPAGE),
        feeRate: position.tpOrderType === 'LIMIT' ? DEMO_MAKER_FEE : DEMO_TAKER_FEE,
        closedAt,
      };
    }
    return null;
  }

  if (candle.high >= position.stopLoss) {
    return {
      exitReason: 'STOP_LOSS',
      rawExitPrice: position.stopLoss * (1 + DEMO_SL_SLIPPAGE),
      feeRate: DEMO_TAKER_FEE,
      closedAt,
    };
  }
  const tpHit =
    position.tpOrderType === 'LIMIT' ? candle.low < position.takeProfit : candle.low <= position.takeProfit;
  if (tpHit) {
    return {
      exitReason: 'TAKE_PROFIT',
      rawExitPrice:
        position.tpOrderType === 'LIMIT' ? position.takeProfit : position.takeProfit * (1 + DEMO_SL_SLIPPAGE),
      feeRate: position.tpOrderType === 'LIMIT' ? DEMO_MAKER_FEE : DEMO_TAKER_FEE,
      closedAt,
    };
  }
  return null;
}
