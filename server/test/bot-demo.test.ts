import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  checkDemoCandleExit,
  DEMO_ENTRY_SLIPPAGE,
  DEMO_MAKER_FEE,
  DEMO_SL_SLIPPAGE,
  DEMO_TAKER_FEE,
  VirtualDemoEngine,
  type BotSignalCandidate,
} from '../src/bot/demo-engine.ts';
import { parseDualLotRules } from '../src/bot/lot-rules.ts';
import { summarizeBotResults } from '../src/bot/summary.ts';
import { DEFAULT_BRKT_SETTINGS } from '../src/brkt/settings.ts';
import type { BrktTradeRecord } from '../src/brkt/trades.ts';
import type { SymbolInfo } from '../src/scan/pick-coins.ts';

const BASE = Date.UTC(2026, 11, 20, 12, 0, 0);
const HOUR = 3_600_000;

function candidate(overrides: Partial<BotSignalCandidate> = {}): BotSignalCandidate {
  return {
    symbol: 'ARCUSDT',
    side: 'LONG',
    rank: 1,
    pickKind: 'volatile',
    barOpenTime: BASE - HOUR,
    barCloseTime: BASE - 1,
    openedAt: BASE,
    entryPrice: 1.0,
    stopLoss: 0.9,
    takeProfit: 1.2,
    slPct: 0.1,
    tpPct: 0.2,
    atrMult: 3,
    rr: 2,
    livePrice: 1.0,
    decimals: 4,
    tick: 0.0001,
    confidence: {
      score: 4,
      tier: 'HIGH',
      pct: 80,
      checks: {
        isShort: false,
        slUncapped: true,
        decisiveBreak: true,
        highLiquidity: true,
        retailTrapped: true,
      },
      inputs: {
        isShort: false,
        overshootAtr: 0.8,
        rawSlPct: 0.1,
        yestQuoteVolume: 150_000_000,
        bodyRatio: 0.8,
        rank: 1,
        globAcc: 0.85,
      },
    },
    brkt3: {
      oiChange12h: 0.04,
      oiPassed: true,
      takerBuyRatio: 0.58,
      takerPassed: true,
      vol50Passed: true,
      ruleCPassed: true,
    },
    tierMult: 1,
    ...overrides,
  };
}

test('parseDualLotRules parses MARKET_LOT_SIZE, LOT_SIZE, and MIN_NOTIONAL cleanly', () => {
  const info: SymbolInfo = {
    symbol: 'TESTUSDT',
    contractType: 'PERPETUAL',
    quoteAsset: 'USDT',
    status: 'TRADING',
    filters: [
      { filterType: 'PRICE_FILTER', tickSize: '0.0001' },
      { filterType: 'LOT_SIZE', stepSize: '0.1', minQty: '0.1', maxQty: '100000' },
      { filterType: 'MARKET_LOT_SIZE', stepSize: '1', minQty: '1', maxQty: '50000' },
      { filterType: 'MIN_NOTIONAL', notional: '5' },
    ],
  };
  const parsed = parseDualLotRules(info);
  assert.deepEqual(parsed, {
    marketLot: { stepSize: 1, minQty: 1, maxQty: 50000 },
    limitLot: { stepSize: 0.1, minQty: 0.1, maxQty: 100000 },
    minNotional: 5,
  });
});

test('checkDemoCandleExit enforces stop-first and strict LIMIT TP penetration vs MARKET TP touch', () => {
  const longLimit = { side: 'LONG' as const, stopLoss: 0.9, takeProfit: 1.2, tpOrderType: 'LIMIT' as const };
  // Exact wick touch on LIMIT TP must NOT fill.
  assert.equal(checkDemoCandleExit(longLimit, { high: 1.2, low: 0.95 }, BASE + HOUR), null);
  // Strict penetration fills LIMIT TP at exact takeProfit with maker fee.
  const limitFill = checkDemoCandleExit(longLimit, { high: 1.2001, low: 0.95 }, BASE + HOUR);
  assert.ok(limitFill);
  assert.equal(limitFill.exitReason, 'TAKE_PROFIT');
  assert.equal(limitFill.rawExitPrice, 1.2);
  assert.equal(limitFill.feeRate, DEMO_MAKER_FEE);

  // Stop-first when one candle hits both SL and TP.
  const bothHit = checkDemoCandleExit(longLimit, { high: 1.25, low: 0.89 }, BASE + HOUR);
  assert.ok(bothHit);
  assert.equal(bothHit.exitReason, 'STOP_LOSS');
  assert.equal(bothHit.rawExitPrice, 0.9 * (1 - DEMO_SL_SLIPPAGE));
  assert.equal(bothHit.feeRate, DEMO_TAKER_FEE);

  // MARKET TP fills on exact touch with 0.10% slippage and taker fee.
  const longMarket = { ...longLimit, tpOrderType: 'MARKET' as const };
  const marketFill = checkDemoCandleExit(longMarket, { high: 1.2, low: 0.95 }, BASE + HOUR);
  assert.ok(marketFill);
  assert.equal(marketFill.exitReason, 'TAKE_PROFIT');
  assert.equal(marketFill.rawExitPrice, 1.2 * (1 - DEMO_SL_SLIPPAGE));
  assert.equal(marketFill.feeRate, DEMO_TAKER_FEE);

  // SHORT mirror check.
  const shortLimit = {
    side: 'SHORT' as const,
    stopLoss: 1.1,
    takeProfit: 0.8,
    tpOrderType: 'LIMIT' as const,
  };
  assert.equal(checkDemoCandleExit(shortLimit, { high: 1.05, low: 0.8 }, BASE + HOUR), null);
  const shortFill = checkDemoCandleExit(shortLimit, { high: 1.05, low: 0.7999 }, BASE + HOUR);
  assert.equal(shortFill?.exitReason, 'TAKE_PROFIT');
});

test('VirtualDemoEngine models entry slippage, real funding, compounding R, manual close, and reset', async () => {
  const fundingCalls: [string, number, number][] = [];
  const engine = new VirtualDemoEngine(null, 100, async (symbol, start, end) => {
    fundingCalls.push([symbol, start, end]);
    return [{ fundingTime: BASE + 2 * HOUR, fundingRate: 0.001 }];
  });

  const pos = engine.openTrade({
    candidate: candidate(),
    qty: 10,
    leverage: 4,
    tpOrderType: 'LIMIT',
    plannedRiskUsdt: 1.0,
    now: BASE + 3_000,
  });

  assert.equal(pos.fillPrice, 1 * (1 + DEMO_ENTRY_SLIPPAGE)); // 1.001
  assert.ok(Math.abs(pos.actualRiskUsdt - 10 * (1.001 - 0.9)) < 1e-4);
  assert.equal(engine.openPositions().length, 1);

  // Bar 1 touches exact TP 1.20 -> must stay open (strict penetration).
  const firstPass = await engine.processMarketUpdates(
    [
      {
        symbol: 'ARCUSDT',
        closedBars: [
          {
            openTime: BASE,
            open: 1.0,
            high: 1.2,
            low: 0.98,
            close: 1.15,
            closeTime: BASE + HOUR - 1,
            quoteVolume: 1_000_000,
          },
        ],
        liveBar: null,
        markPrice: 1.15,
        decimals: 4,
        tick: 0.0001,
      },
    ],
    BASE + HOUR + 3_000,
  );
  assert.equal(firstPass.length, 0);
  assert.equal(engine.openPositions()[0].markPrice, 1.15);

  // Bar 2 penetrates TP > 1.20 -> closes with exact fee + funding + compounding R.
  const secondPass = await engine.processMarketUpdates(
    [
      {
        symbol: 'ARCUSDT',
        closedBars: [
          {
            openTime: BASE + HOUR,
            open: 1.15,
            high: 1.22,
            low: 1.1,
            close: 1.21,
            closeTime: BASE + 2 * HOUR + 10_000,
            quoteVolume: 1_000_000,
          },
        ],
        liveBar: null,
        markPrice: 1.21,
        decimals: 4,
        tick: 0.0001,
      },
    ],
    BASE + 2 * HOUR + 15_000,
  );

  assert.equal(secondPass.length, 1);
  const tr = secondPass[0];
  assert.equal(tr.exitReason, 'TAKE_PROFIT');
  assert.equal(tr.won, true);
  assert.equal(tr.exitWon, true);
  assert.equal(fundingCalls.length, 1);
  // Gross = 10 * (1.2 - 1.001) = 1.99, entryFee = 10*1.001*0.0005, exitFee = 10*1.2*0.0002, funding = -10*1.001*0.001
  const expectedNet = 1.99 - (10 * 1.001 * 0.0005 + 10 * 1.2 * 0.0002) - 10 * 1.001 * 0.001;
  assert.ok(Math.abs(tr.netUsdt - Math.round(expectedNet * 100) / 100) <= 0.01);
  assert.ok(Math.abs(engine.realizedBalance - (100 + expectedNet)) < 0.01);

  // Manual close and Reset epoch.
  const pos2 = engine.openTrade({
    candidate: candidate({ symbol: 'ENAUSDT', livePrice: 1.0 }),
    qty: 10,
    leverage: 4,
    tpOrderType: 'LIMIT',
    plannedRiskUsdt: 1.0,
    now: BASE + 3 * HOUR,
  });
  const manual = await engine.closeManual('ENAUSDT', pos2.tradeId, BASE + 3 * HOUR + 60_000);
  assert.equal(manual?.exitReason, 'MANUAL_CLOSE');
  assert.equal(engine.openPositions().length, 0);

  const epoch2 = engine.reset(250);
  assert.equal(epoch2, 2);
  assert.equal(engine.realizedBalance, 250);
  assert.equal(engine.startingUsdt, 250);
});

test('summarizeBotResults aggregates compounded R, net USDT, fees, funding, skips, and vsPaperR', () => {
  const closed = [
    {
      tradeId: 'demo_1_ARCUSDT_1',
      mode: 'DEMO' as const,
      symbol: 'ARCUSDT',
      side: 'SHORT' as const,
      won: true,
      exitWon: true,
      r: 1.92,
      priceR: 1.95,
      fundingR: -0.03,
      slPct: 0.08,
      tpPct: 0.16,
      openedAt: BASE,
      time: BASE + 2 * HOUR,
      barOpenTime: BASE - HOUR,
      entry: 1.0,
      fillPrice: 0.999,
      exitPrice: 0.84,
      slippagePct: -0.001,
      stopLoss: 1.08,
      takeProfit: 0.84,
      qty: 10,
      leverage: 4,
      plannedRiskUsdt: 1.0,
      actualRiskUsdt: 0.81,
      feeUsdt: -0.01,
      fundingUsdt: -0.02,
      netUsdt: 1.56,
      tpOrderType: 'LIMIT' as const,
      exitReason: 'TAKE_PROFIT' as const,
      orderId: 'b3e_1',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH' as const,
      checks: null,
      oiChange12h: 0.05,
      takerBuyRatio: 0.4,
    },
  ];
  const paper: BrktTradeRecord[] = [
    {
      id: 'ARCUSDT-paper',
      strategyVersion: 3,
      symbol: 'ARCUSDT',
      side: 'SHORT',
      pick: { kind: 'volatile', rank: 1 },
      candle: BASE - HOUR,
      openedAt: BASE,
      closedAt: BASE + 2 * HOUR,
      won: true,
      entry: 1.0,
      stopLoss: 1.08,
      takeProfit: 0.84,
      slPct: 0.08,
      tpPct: 0.16,
      risk: 0.65,
      r: 1.98,
      fundingR: 0,
      decimals: 4,
    },
  ];

  const summary = summarizeBotResults({
    mode: 'DEMO',
    trades: closed,
    skips: [{ time: BASE + HOUR, mode: 'DEMO', symbol: 'WIFUSDT', reason: 'drift' }],
    paperTrades: paper,
    strategy: DEFAULT_BRKT_SETTINGS,
    now: BASE + 3 * HOUR,
  });

  assert.equal(summary.all.trades, 1);
  assert.equal(summary.all.won, 1);
  assert.equal(summary.all.r, 1.92);
  assert.equal(summary.all.usdt, 1.56);
  assert.equal(summary.all.feesUsdt, -0.01);
  assert.equal(summary.all.fundingUsdt, -0.02);
  assert.equal(summary.all.skippedCount, 1);
  assert.ok(Math.abs((summary.all.vsPaperR ?? 0) - (1.92 - 1.98)) < 1e-4);
  assert.equal(summary.all.byTier.high.trades, 1);
});
