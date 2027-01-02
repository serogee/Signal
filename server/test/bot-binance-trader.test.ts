import assert from 'node:assert/strict';
import { existsSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { BinanceTrader } from '../src/bot/binance-trader.ts';
import type { BotSignalCandidate } from '../src/bot/demo-engine.ts';
import { buildCompactClientId } from '../src/bot/sizing.ts';
import type { BotOpenPosition } from '../src/bot/types.ts';

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const BASE = Date.UTC(2026, 11, 20, 12, 0, 0);

const LOT_RULES = {
  marketLot: { stepSize: 0.1, minQty: 0.1, maxQty: 100_000 },
  limitLot: { stepSize: 0.1, minQty: 0.1, maxQty: 100_000 },
  minNotional: 5,
};

function makeCandidate(overrides: Partial<BotSignalCandidate> = {}): BotSignalCandidate {
  return {
    symbol: '1000000MOGUSDT',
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
      oiChange12h: 0.05,
      oiPassed: true,
      takerBuyRatio: 0.6,
      takerPassed: true,
      vol50Passed: true,
      ruleCPassed: true,
    },
    tierMult: 1,
    ...overrides,
  };
}

interface RecordedCall {
  method: string;
  path: string;
  params: URLSearchParams;
  headers: Record<string, string>;
}

function makeMockFetch(handler: (call: RecordedCall) => Response | Promise<Response> | never): {
  fetchImpl: typeof fetch;
  calls: RecordedCall[];
} {
  const calls: RecordedCall[] = [];
  const fetchImpl = (async (input: string | URL | Request, init?: RequestInit) => {
    const rawUrl = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
    const url = new URL(rawUrl);
    const method = (init?.method ?? 'GET').toUpperCase();
    const params = new URLSearchParams(
      method === 'POST' && typeof init?.body === 'string' ? init.body : url.search.slice(1),
    );
    const headers: Record<string, string> = {};
    if (init?.headers && typeof init.headers === 'object') {
      for (const [k, v] of Object.entries(init.headers as Record<string, string>)) {
        headers[k.toLowerCase()] = v;
      }
    }
    const call: RecordedCall = { method, path: url.pathname, params, headers };
    calls.push(call);
    return handler(call);
  }) as typeof fetch;
  return { fetchImpl, calls };
}

const jsonResp = (data: unknown, status = 200): Response =>
  new Response(JSON.stringify(data), { status, headers: { 'content-type': 'application/json' } });

function tempPendingPath(): { dir: string; path: string } {
  const dir = mkdtempSync(join(tmpdir(), 'signal-trader-'));
  return { dir, path: join(dir, 'bot-pending.json') };
}

test('checkAccountPreflight validates One-Way + Single-Asset and flags Hedge / Multi-Assets mode', async () => {
  let dual = false;
  let multi = false;
  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v1/time') return jsonResp({ serverTime: BASE });
    if (call.path === '/fapi/v2/balance') {
      return jsonResp([{ asset: 'USDT', balance: '250.5', availableBalance: '240.0' }]);
    }
    if (call.path === '/fapi/v1/positionSide/dual') return jsonResp({ dualSidePosition: dual });
    if (call.path === '/fapi/v1/multiAssetsMargin') return jsonResp({ multiAssetsMargin: multi });
    if (call.path === '/fapi/v1/leverageBracket')
      return jsonResp([{ symbol: 'BTCUSDT', brackets: [{ initialLeverage: 125 }] }]);
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const okReport = await trader.checkAccountPreflight();
    assert.equal(okReport.ok, true);
    assert.equal(okReport.walletUsdt, 250.5);
    assert.equal(okReport.oneWayMode, true);
    assert.equal(okReport.singleAssetMode, true);

    dual = true;
    multi = true;
    const badReport = await trader.checkAccountPreflight();
    assert.equal(badReport.ok, false);
    assert.ok(badReport.problems.some((p) => /Hedge Mode/i.test(p)));
    assert.ok(badReport.problems.some((p) => /Multi-Assets/i.test(p)));
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('openPosition executes full 6-step bracket with RESULT, uppercase priceProtect=FALSE, leverageBracket clamp, and -1021 clock resync', async () => {
  let clockSyncs = 0;
  let sentFirstBracket = false;
  const { fetchImpl, calls } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/positionRisk')
      return jsonResp([{ symbol: '1000000MOGUSDT', positionAmt: '0' }]);
    if (call.path === '/fapi/v1/openOrders' || call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
    if (call.method === 'GET' && call.path === '/fapi/v1/order') {
      assert.equal(call.params.get('symbol'), '1000000MOGUSDT', 'GET /fapi/v1/order must include symbol');
      return jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400);
    }
    if (call.path === '/fapi/v1/leverageBracket') {
      if (!sentFirstBracket) {
        sentFirstBracket = true;
        return jsonResp(
          { code: -1021, msg: 'Timestamp for this request is outside of the recvWindow.' },
          400,
        );
      }
      return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 3 }] }]);
    }
    if (call.path === '/fapi/v1/marginType')
      return jsonResp({ code: -4046, msg: 'No need to change margin type.' }, 400);
    if (call.path === '/fapi/v1/leverage') {
      assert.equal(call.params.get('leverage'), '3', 'Must clamp 4x configured leverage to bracket max 3x');
      return jsonResp({ leverage: 3 });
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('timeInForce') === 'FOK'
    ) {
      assert.equal(call.params.get('type'), 'LIMIT');
      assert.equal(call.params.get('price'), '1.0100');
      assert.equal(call.params.get('newOrderRespType'), 'RESULT');
      assert.ok((call.params.get('newClientOrderId') ?? '').length <= 28);
      return jsonResp({ orderId: 1001, status: 'FILLED', executedQty: '10.0', avgPrice: '1.0010' });
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      assert.equal(call.params.get('type'), 'STOP_MARKET');
      assert.equal(call.params.get('workingType'), 'MARK_PRICE');
      assert.equal(call.params.get('closePosition'), 'true');
      assert.equal(call.params.get('priceProtect'), 'FALSE');
      assert.ok((call.params.get('clientAlgoId') ?? '').length <= 28);
      return jsonResp({ algoId: 7777, clientAlgoId: call.params.get('clientAlgoId') });
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('type') === 'LIMIT' &&
      call.params.get('reduceOnly') === 'true'
    ) {
      assert.equal(call.params.get('reduceOnly'), 'true');
      return jsonResp({ orderId: 2002, status: 'NEW' });
    }
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'key123',
      apiSecret: 'secret123',
      pendingFilePath: tmp.path,
      now: () => BASE + 3_000,
      syncClock: async () => {
        clockSyncs++;
      },
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });

    const res = await trader.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });

    assert.equal(res.ok, true);
    if (!res.ok) return;
    assert.equal(clockSyncs, 1);
    assert.equal(res.position.leverage, 3);
    assert.equal(res.position.fillPrice, 1.001);
    assert.equal(res.position.slArmed, true);
    assert.equal(res.position.tpArmed, true);
    assert.ok(calls.every((c) => c.headers['x-mbx-apikey'] === 'key123' || c.path === '/fapi/v1/time'));
    // Write-ahead pending file cleaned up after full bracket succeeded.
    assert.equal(existsSync(tmp.path), true);
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('openPosition handles entry timeout verification, -4116 SL duplicate verification, -2019 margin, and -4168 lock', async () => {
  const barSec = Math.floor((BASE - HOUR) / 1000);
  const slId = buildCompactClientId('s', '1000000MOGUSDT', barSec);

  // Case 1: Entry times out (verified filled via GET /fapi/v1/order?symbol=X), SL returns -4116 (verified open on openAlgoOrders -> armed!).
  let slPosted = false;
  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/positionRisk')
      return jsonResp([{ symbol: '1000000MOGUSDT', positionAmt: '0' }]);
    if (call.path === '/fapi/v1/openOrders') return jsonResp([]);
    if (call.path === '/fapi/v1/openAlgoOrders') {
      return jsonResp(slPosted ? [{ algoId: 888, clientAlgoId: slId, type: 'STOP_MARKET' }] : []);
    }
    if (call.method === 'GET' && call.path === '/fapi/v1/order') {
      if (!slPosted && !call.params.get('origClientOrderId'))
        return jsonResp({ code: -2013, msg: 'missing' }, 400);
      if (call.params.get('origClientOrderId')?.startsWith('b3e_')) {
        return slPosted
          ? jsonResp({ orderId: 901, status: 'FILLED', executedQty: '10.0', avgPrice: '1.002' })
          : jsonResp({ code: -2013, msg: 'not yet' }, 400);
      }
    }
    if (call.path === '/fapi/v1/leverageBracket')
      return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 10 }] }]);
    if (call.path === '/fapi/v1/marginType') return jsonResp({});
    if (call.path === '/fapi/v1/leverage') return jsonResp({});
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('timeInForce') === 'FOK'
    ) {
      slPosted = true;
      const err = new Error('request timed out');
      err.name = 'TimeoutError';
      throw err;
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      return jsonResp({ code: -4116, msg: 'ClientOrderId is duplicated.' }, 400);
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('type') === 'LIMIT' &&
      call.params.get('reduceOnly') === 'true'
    ) {
      return jsonResp({ orderId: 902, status: 'NEW' });
    }
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE + 3_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const res = await trader.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(res.ok, true);
    if (res.ok) {
      assert.equal(res.position.slArmed, true);
      assert.equal(res.position.tpArmed, true);
    }

    // Case 2: Multi-Assets Mode (-4168) triggers immediate LOCK; -2019 triggers non-locking MARGIN.
    let errCode = -4168;
    const { fetchImpl: errFetch } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/positionRisk')
        return jsonResp([{ symbol: '1000000MOGUSDT', positionAmt: '0' }]);
      if (call.path === '/fapi/v1/openOrders' || call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
      if (call.method === 'GET' && call.path === '/fapi/v1/order')
        return jsonResp({ code: -2013, msg: 'none' }, 400);
      if (call.path === '/fapi/v1/leverageBracket')
        return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 10 }] }]);
      if (call.path === '/fapi/v1/marginType') return jsonResp({ code: errCode, msg: 'mode error' }, 400);
      return jsonResp({});
    });
    const trader2 = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE + 3_000,
      fetchImpl: errFetch,
      retryDelaysMs: [0, 0, 0],
    });
    const lockRes = await trader2.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(lockRes.ok, false);
    if (!lockRes.ok) assert.equal(lockRes.kind, 'LOCK');

    errCode = -2019;
    const marginRes = await trader2.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(marginRes.ok, false);
    if (!marginRes.ok) assert.equal(marginRes.kind, 'MARGIN');
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('SL -2021 differentiates real markPrice breach (IMMEDIATE_SL, no lock) from bug (LOCK) and double SL+close failure keeps retrying while locked', async () => {
  let markPrice = '0.88'; // Breached SL 0.90!
  let failEmergency = false;
  let slCode = -2021;
  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/positionRisk')
      return jsonResp([{ symbol: '1000000MOGUSDT', positionAmt: '0' }]);
    if (call.path === '/fapi/v1/openOrders' || call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
    if (call.method === 'GET' && call.path === '/fapi/v1/order')
      return jsonResp({ code: -2013, msg: 'none' }, 400);
    if (call.path === '/fapi/v1/leverageBracket')
      return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 10 }] }]);
    if (call.path === '/fapi/v1/marginType' || call.path === '/fapi/v1/leverage') return jsonResp({});
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('reduceOnly') === 'true'
    ) {
      if (failEmergency) return jsonResp({ code: -1001, msg: 'outage' }, 503);
      return jsonResp({ orderId: 5005, status: 'FILLED', executedQty: '10.0', avgPrice: '0.88' });
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/order') {
      return jsonResp({ orderId: 5001, status: 'FILLED', executedQty: '10.0', avgPrice: '1.0' });
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      return jsonResp({ code: slCode, msg: 'Order would immediately trigger.' }, 400);
    }
    if (call.path === '/fapi/v1/premiumIndex') return jsonResp({ markPrice });
    if (call.path === '/fapi/v1/userTrades') {
      return jsonResp([
        {
          id: 1,
          orderId: 5005,
          symbol: '1000000MOGUSDT',
          side: 'SELL',
          price: '0.88',
          qty: '10.0',
          realizedPnl: '-1.20',
          commission: '0.01',
          commissionAsset: 'USDT',
          time: BASE + 5_000,
        },
      ]);
    }
    if (call.path === '/fapi/v1/income') return jsonResp([]);
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE + 3_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });

    // Breached markPrice (0.88 <= 0.90): immediate market close, NO hard-lock!
    const breachedRes = await trader.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(breachedRes.ok, false);
    if (!breachedRes.ok) {
      assert.equal(breachedRes.kind, 'IMMEDIATE_SL');
      assert.equal(breachedRes.closedTrade?.exitReason, 'STOP_LOSS');
    }

    // Non-breached markPrice (0.99 > 0.90) with -2021: bug -> emergency close + HARD LOCK!
    markPrice = '0.99';
    const bugRes = await trader.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(bugRes.ok, false);
    if (!bugRes.ok) {
      assert.equal(bugRes.kind, 'LOCK');
      assert.match(bugRes.reason, /without markPrice breach/);
    }

    // Both SL (5xx) AND emergency close fail -> returns unprotectedPosition with slArmed=false.
    slCode = -1001;
    failEmergency = true;
    const nakedRes = await trader.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(nakedRes.ok, false);
    if (!nakedRes.ok) {
      assert.equal(nakedRes.kind, 'LOCK');
      assert.equal(nakedRes.unprotectedPosition?.slArmed, false);
    }
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('startupRecover adopts >7d orphans via openAlgoOrders & paginated allOrders, ignores manual positions, and replays bot-pending.json', async () => {
  const oldBarSec = Math.floor((BASE - 12 * DAY) / 1000);
  const oldEntryId = buildCompactClientId('e', 'OLDUSDT', oldBarSec);
  const pendingBarSec = Math.floor((BASE - HOUR) / 1000);
  const slArmedSymbols: string[] = [];
  let allOrdersCalls = 0;

  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '500', availableBalance: '450' }]);
    if (call.path === '/fapi/v2/positionRisk') {
      return jsonResp([
        {
          symbol: 'MANUALUSDT',
          positionAmt: '5',
          entryPrice: '10',
          markPrice: '10.1',
          unRealizedProfit: '0.5',
          leverage: '3',
        },
        {
          symbol: 'OLDUSDT',
          positionAmt: '10',
          entryPrice: '1.0',
          markPrice: '1.05',
          unRealizedProfit: '0.5',
          leverage: '4',
        },
        {
          symbol: 'PENDUSDT',
          positionAmt: '10',
          entryPrice: '1.0',
          markPrice: '1.01',
          unRealizedProfit: '0.1',
          leverage: '4',
        },
      ]);
    }
    if (call.path === '/fapi/v1/openAlgoOrders' || call.path === '/fapi/v1/openOrders') return jsonResp([]);
    if (call.path === '/fapi/v1/allOrders') {
      allOrdersCalls++;
      const sym = call.params.get('symbol');
      const start = Number(call.params.get('startTime'));
      const end = Number(call.params.get('endTime'));
      if (sym === 'OLDUSDT' && oldBarSec * 1000 >= start && oldBarSec * 1000 <= end) {
        return jsonResp([{ orderId: 123, clientOrderId: oldEntryId, executedQty: '10' }]);
      }
      return jsonResp([]);
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      slArmedSymbols.push(call.params.get('symbol')!);
      return jsonResp({ algoId: 4001 });
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/order' && call.params.get('type') === 'LIMIT') {
      return jsonResp({ orderId: 4002, status: 'NEW' });
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('reduceOnly') === 'true'
    ) {
      return jsonResp({ orderId: 4003, status: 'FILLED', executedQty: '10', avgPrice: '1.05' });
    }
    if (call.path === '/fapi/v1/userTrades') return jsonResp([]);
    if (call.path === '/fapi/v1/income') return jsonResp([]);
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  writeFileSync(
    tmp.path,
    JSON.stringify({
      PENDUSDT: {
        tradeId: `live_PENDUSDT_${pendingBarSec}`,
        symbol: 'PENDUSDT',
        side: 'LONG',
        barOpenTime: pendingBarSec * 1000,
        entryClientId: buildCompactClientId('e', 'PENDUSDT', pendingBarSec),
        slClientId: buildCompactClientId('s', 'PENDUSDT', pendingBarSec),
        tpClientId: buildCompactClientId('t', 'PENDUSDT', pendingBarSec),
        qty: 10,
        stepDecimals: 1,
        entrySignal: 1.0,
        stopLoss: 0.9,
        takeProfit: 1.2,
        slPct: 0.1,
        tpPct: 0.2,
        leverage: 4,
        tpOrderType: 'LIMIT',
        plannedRiskUsdt: 1.0,
        decimals: 4,
        confidenceScore: 4,
        confidenceTier: 'HIGH',
        createdAt: BASE - 10_000,
      },
    }),
    'utf8',
  );

  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const out = await trader.startupRecover([], BASE);
    // MANUALUSDT ignored, PENDUSDT adopted and SL armed, OLDUSDT (>7d orphan with no levels) emergency-closed + locked!
    assert.deepEqual(
      out.openPositions.map((p) => p.symbol),
      ['PENDUSDT'],
    );
    assert.deepEqual(slArmedSymbols, ['PENDUSDT']);
    assert.equal(out.closedTrades.length, 1);
    assert.equal(out.closedTrades[0].symbol, 'OLDUSDT');
    assert.equal(out.closedTrades[0].exitReason, 'EMERGENCY_CLOSE');
    assert.match(out.lockReason ?? '', /OLDUSDT/);
    assert.ok(allOrdersCalls >= 2, 'Paginated backwards past 7d for >7d orphan');
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('reconcile handles idle 60s throttle, 7d pagination, actualOrderId, BNB fee conversion, funding jitter, PARTIAL_TP_SL, and DELIVERED_SETTELMENT', async () => {
  const openedAt = BASE - 10 * DAY;
  const closedAt = BASE; // 10-day swing -> requires 2x 7-day paginated userTrades calls!
  const userTradesWindows: [number, number][] = [];
  let mode: 'PARTIAL' | 'SETTLE' = 'PARTIAL';

  const { fetchImpl, calls } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '200', availableBalance: '200' }]);
    if (call.path === '/fapi/v2/positionRisk') return jsonResp([]);
    if (call.path === '/fapi/v1/algoOrder') return jsonResp({ algoId: 111, actualOrderId: 9901 });
    if (call.path === '/fapi/v1/ticker/price') return jsonResp({ price: '600' }); // BNBUSDT = $600
    if (call.path === '/fapi/v1/userTrades') {
      const s = Number(call.params.get('startTime'));
      const e = Number(call.params.get('endTime'));
      userTradesWindows.push([s, e]);
      assert.ok(e - s <= 7 * DAY, 'userTrades span must never exceed 7d (-1130)');
      if (mode === 'SETTLE') return jsonResp([]);
      if (closedAt >= s && closedAt <= e) {
        return jsonResp([
          {
            id: 10,
            orderId: 8801, // TP limit partial fill (4 qty @ 1.20)
            symbol: 'ARCUSDT',
            side: 'SELL',
            price: '1.20',
            qty: '4',
            realizedPnl: '0.80',
            commission: '0.0001',
            commissionAsset: 'BNB', // $0.06
            time: closedAt - 3600_000,
          },
          {
            id: 11,
            orderId: 9901, // SL child actualOrderId fill (6 qty @ 0.90)
            symbol: 'ARCUSDT',
            side: 'SELL',
            price: '0.90',
            qty: '6',
            realizedPnl: '-0.60',
            commission: '0.04',
            commissionAsset: 'USDT',
            time: closedAt,
          },
        ]);
      }
      return jsonResp([]);
    }
    if (call.path === '/fapi/v1/income') {
      const s = Number(call.params.get('startTime'));
      const e = Number(call.params.get('endTime'));
      if (mode === 'SETTLE' && closedAt >= s && closedAt <= e) {
        return jsonResp([
          {
            symbol: 'ARCUSDT',
            incomeType: 'DELIVERED_SETTELMENT',
            income: '-0.85',
            asset: 'USDT',
            time: closedAt,
          },
        ]);
      }
      if (closedAt >= s && closedAt <= e) {
        // Funding booked at closedAt + 4s (:00:04 jitter) for the closedAt hourly settlement -> MUST be included!
        return jsonResp([
          {
            symbol: 'ARCUSDT',
            incomeType: 'FUNDING_FEE',
            income: '-0.05',
            asset: 'USDT',
            time: closedAt + 4_000,
          },
        ]);
      }
      return jsonResp([]);
    }
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE + 10_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });

    // Idle 0-open reconcile polls balance once per 60s and NEVER calls openOrders/openAlgoOrders.
    await trader.reconcile([], false, BASE);
    await trader.reconcile([], false, BASE + 30_000);
    assert.equal(calls.filter((c) => c.path === '/fapi/v2/balance').length, 1);
    assert.equal(
      calls.filter((c) => c.path.includes('openOrders') || c.path.includes('openAlgoOrders')).length,
      0,
    );

    const pos: BotOpenPosition = {
      tradeId: 'live_ARCUSDT_1',
      mode: 'LIVE',
      symbol: 'ARCUSDT',
      side: 'LONG',
      openedAt,
      barOpenTime: openedAt - HOUR,
      qty: 10,
      entrySignal: 1.0,
      fillPrice: 1.0,
      markPrice: 1.0,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 1.0,
      actualRiskUsdt: 1.0,
      marginUsdt: 2.5,
      unrealizedPnlUsdt: 0,
      unrealizedR: 0,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    };
    // Seed orderMeta so tpOrderId=8801 is matched alongside resolved SL actualOrderId=9901.
    trader['orderMeta'].set('ARCUSDT', {
      entryOrderId: '7701',
      slClientId: 'b3s_1',
      slAlgoId: '111',
      tpClientId: 'b3t_1',
      tpOrderId: '8801',
      tpAlgoId: null,
      stepDecimals: 1,
    });

    const out = await trader.reconcile([pos], false, BASE + 10_000);
    assert.equal(out.closedTrades.length, 1);
    const tr = out.closedTrades[0];
    assert.equal(tr.exitReason, 'PARTIAL_TP_SL');
    assert.ok(userTradesWindows.length >= 2, 'Paginated 10-day hold into <=7d chunks');
    // VWAP = (4*1.20 + 6*0.90) / 10 = 1.02
    assert.equal(tr.exitPrice, 1.02);
    // Fees = -(0.0001*600 (BNB) + 0.04 (USDT)) = -0.10 (signed negative cashflow); funding = -0.05; gross = 0.20; net = 0.05
    assert.equal(tr.feeUsdt, -0.1);
    assert.equal(tr.fundingUsdt, -0.05);
    assert.equal(tr.netUsdt, 0.05);

    // Delisting DELIVERED_SETTELMENT classification.
    mode = 'SETTLE';
    const settleOut = await trader.reconcile([pos], false, BASE + 20_000);
    assert.equal(settleOut.closedTrades[0].exitReason, 'SETTLEMENT');
    assert.equal(settleOut.closedTrades[0].netUsdt, -0.85);
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('reconcile recognizes Binance Algo orderType field and ignores empty actualOrderId string', async () => {
  let slReArmCalls = 0;
  let openMode = true;
  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '200', availableBalance: '200' }]);
    if (call.path === '/fapi/v2/positionRisk') {
      return jsonResp(
        openMode
          ? [
              {
                symbol: 'BTCUSDT',
                positionAmt: '0.01',
                entryPrice: '50000',
                markPrice: '50500',
                unRealizedProfit: '5',
                leverage: '4',
              },
            ]
          : [],
      );
    }
    // Live Binance Algo Service returns `orderType` (not `type`) and `actualOrderId: ""` when untriggered.
    if (call.path === '/fapi/v1/openAlgoOrders') {
      return jsonResp([
        {
          algoId: 1001,
          clientAlgoId: 'other_sl_id',
          orderType: 'STOP_MARKET',
          algoStatus: 'NEW',
          actualOrderId: '',
        },
      ]);
    }
    if (call.path === '/fapi/v1/openOrders') {
      return jsonResp([{ orderId: 2002, clientOrderId: 'tp_id', side: 'SELL', status: 'NEW' }]);
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      slReArmCalls++;
      return jsonResp({ algoId: 1002 });
    }
    if (call.method === 'GET' && call.path === '/fapi/v1/algoOrder') {
      return jsonResp({ algoId: 1001, orderType: 'STOP_MARKET', actualOrderId: '' });
    }
    if (call.path === '/fapi/v1/userTrades') {
      return jsonResp([
        {
          id: 1,
          orderId: 3003,
          symbol: 'BTCUSDT',
          side: 'SELL',
          price: '51000',
          qty: '0.01',
          realizedPnl: '10',
          commission: '0.05',
          commissionAsset: 'USDT',
          time: BASE + 1000,
        },
      ]);
    }
    if (call.path === '/fapi/v1/income') return jsonResp([]);
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const pos: BotOpenPosition = {
      tradeId: 'live_BTCUSDT_1',
      mode: 'LIVE',
      symbol: 'BTCUSDT',
      side: 'LONG',
      openedAt: BASE - HOUR,
      barOpenTime: BASE - 2 * HOUR,
      qty: 0.01,
      entrySignal: 50000,
      fillPrice: 50000,
      markPrice: 50500,
      stopLoss: 47000,
      takeProfit: 56000,
      slPct: 0.06,
      tpPct: 0.12,
      leverage: 4,
      plannedRiskUsdt: 30,
      actualRiskUsdt: 30,
      marginUsdt: 125,
      unrealizedPnlUsdt: 5,
      unrealizedR: 0.1667,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      decimals: 1,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    };

    const openOut = await trader.reconcile([pos], false, BASE);
    assert.equal(openOut.openPositions[0].slArmed, true);
    assert.equal(slReArmCalls, 0, 'Must recognize orderType=STOP_MARKET without re-arming SL');

    // Closed trade when algoOrder returns actualOrderId: "" must not filter out closing userTrades!
    openMode = false;
    const closedOut = await trader.reconcile([pos], false, BASE + 5000);
    assert.equal(closedOut.closedTrades.length, 1);
    assert.equal(closedOut.closedTrades[0].exitPrice, 51000);
    assert.equal(closedOut.closedTrades[0].netUsdt, 9.95);
    // closedAt must come from actual closing fill timestamp (BASE + 1000), not wall-clock now (BASE + 5000)!
    assert.equal(closedOut.closedTrades[0].time, BASE + 1000);
    assert.equal(closedOut.closedTrades[0].feeUsdt, -0.05);
    assert.equal(closedOut.closedTrades[0].exitReason, 'MANUAL_CLOSE');
    assert.equal(closedOut.closedTrades[0].exitWon, true);
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('persisted stepDecimals prevents -1111 after restart, catches direction flip, preserves initialQty, cancels after emergency close, and classifies ADL/checks', async () => {
  const closedQtyStrings: string[] = [];
  let cancelFails = false;
  let riskRows: Record<string, string>[] = [];
  let openOrdersRows: Record<string, unknown>[] = [];
  let openAlgoRows: Record<string, unknown>[] = [];
  let forceOrdersRows: Record<string, unknown>[] = [];
  let incomeRows: Record<string, unknown>[] = [];
  let userTradeRows: Record<string, unknown>[] = [];
  let tpPostCount = 0;

  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '200', availableBalance: '200' }]);
    if (call.path === '/fapi/v2/positionRisk') return jsonResp(riskRows);
    if (call.path === '/fapi/v1/openOrders') return jsonResp(openOrdersRows);
    if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp(openAlgoRows);
    if (call.path === '/fapi/v1/allForceOrders') return jsonResp(forceOrdersRows);
    if (call.path === '/fapi/v1/income') return jsonResp(incomeRows);
    if (call.path === '/fapi/v1/userTrades') return jsonResp(userTradeRows);
    if (call.method === 'GET' && call.path === '/fapi/v1/algoOrder') {
      assert.equal(call.params.get('symbol'), null, 'GET /fapi/v1/algoOrder must omit symbol');
      return jsonResp({ algoId: 10, actualOrderId: '' });
    }
    if (
      call.method === 'DELETE' &&
      (call.path === '/fapi/v1/allOpenOrders' || call.path === '/fapi/v1/algoOpenOrders')
    ) {
      if (cancelFails) return jsonResp({ code: -1001, msg: 'Internal error' }, 500);
      return jsonResp({ code: 200 });
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/order') {
      if (call.params.get('type') === 'LIMIT') {
        tpPostCount++;
        return jsonResp({ orderId: 900, status: 'NEW' });
      }
      closedQtyStrings.push(call.params.get('quantity')!);
      return jsonResp({
        orderId: 901,
        status: 'FILLED',
        executedQty: call.params.get('quantity')!,
        avgPrice: '1.0',
      });
    }
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    // Fresh trader simulating a brand-new process after restart (empty in-memory orderMeta!)
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const integerPos: BotOpenPosition = {
      tradeId: 'live_DOGEUSDT_1',
      mode: 'LIVE',
      symbol: 'DOGEUSDT',
      side: 'LONG',
      openedAt: BASE - HOUR,
      barOpenTime: BASE - 2 * HOUR,
      qty: 1234,
      initialQty: 1234,
      stepDecimals: 0, // Persisted integer precision!
      entryOrderId: '500',
      slAlgoId: '10',
      tpOrderId: null,
      tpAlgoId: null,
      entrySignal: 0.1,
      fillPrice: 0.1001,
      markPrice: 0.1,
      stopLoss: 0.09,
      takeProfit: 0.12,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 12.34,
      actualRiskUsdt: 12.46,
      marginUsdt: 30.88,
      unrealizedPnlUsdt: 0,
      unrealizedR: 0,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      decimals: 5,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
      checks: {
        isShort: false,
        decisiveBreak: true,
        slUncapped: true,
        highLiquidity: true,
        retailTrapped: true,
      },
      oiChange12h: 0.04,
      takerBuyRatio: 0.61,
    };

    // 1. Manual close after restart uses persisted stepDecimals=0 ("1234", NOT "1234.0000") and preserves checks/slippage!
    riskRows = [
      {
        symbol: 'DOGEUSDT',
        positionAmt: '1234',
        entryPrice: '0.1001',
        markPrice: '0.102',
        unRealizedProfit: '2.3',
        leverage: '4',
      },
    ];
    userTradeRows = [
      {
        id: 1,
        orderId: 901,
        symbol: 'DOGEUSDT',
        side: 'SELL',
        price: '0.102',
        qty: '1234',
        realizedPnl: '2.34',
        commission: '0.06',
        commissionAsset: 'USDT',
        time: BASE - 2000,
      },
    ];
    const manual = await trader.closePositionManual(integerPos, BASE);
    assert.deepEqual(closedQtyStrings, ['1234']);
    assert.ok(manual);
    assert.equal(manual!.time, BASE - 2000);
    assert.equal(manual!.qty, 1234);
    assert.equal(manual!.checks?.decisiveBreak, true);
    assert.equal(manual!.oiChange12h, 0.04);
    assert.equal(manual!.takerBuyRatio, 0.61);
    assert.ok(manual!.slippagePct < 0, 'Adverse LONG fill > signal must be negative fractional slippage');
    assert.equal(manual!.feeUsdt, -0.06);

    // 2. Manual direction flip (LONG -> SHORT equal size) triggers immediate hard-lock without arming SL/TP!
    riskRows = [
      {
        symbol: 'DOGEUSDT',
        positionAmt: '-1234',
        entryPrice: '0.10',
        markPrice: '0.10',
        unRealizedProfit: '0',
        leverage: '4',
      },
    ];
    const flipOut = await trader.reconcile([integerPos], false, BASE + 10_000);
    assert.match(flipOut.lockReason ?? '', /direction flipped/i);

    // 3. Size mismatch locks AND refuses to re-arm TP for enlarged manual size, while preserving initialQty!
    riskRows = [
      {
        symbol: 'DOGEUSDT',
        positionAmt: '2000',
        entryPrice: '0.10',
        markPrice: '0.10',
        unRealizedProfit: '0',
        leverage: '4',
      },
    ];
    openAlgoRows = [{ algoId: 10, clientAlgoId: 's', orderType: 'STOP_MARKET' }];
    openOrdersRows = [];
    tpPostCount = 0;
    const mismatchOut = await trader.reconcile([integerPos], false, BASE + 20_000);
    assert.match(mismatchOut.lockReason ?? '', /size mismatch/i);
    assert.equal(tpPostCount, 0, 'Must NOT re-arm TP on manual size mismatch');
    assert.equal(mismatchOut.openPositions[0].qty, 1234, 'initialQty stays immutable');

    // 4. Failed orphan cancel surfaces an error alert, and allForceOrders ADL classifies exitReason = ADL!
    riskRows = [];
    cancelFails = true;
    forceOrdersRows = [{ orderId: 901, symbol: 'DOGEUSDT', autoCloseType: 'ADL', time: BASE + 25_000 }];
    const adlOut = await trader.reconcile([integerPos], false, BASE + 30_000);
    assert.equal(adlOut.errors.length, 1);
    assert.match(adlOut.errors[0].title, /cancel failed/i);
    assert.equal(adlOut.closedTrades[0].exitReason, 'ADL');
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('fetchForceOrders clamps startTime to <= 7 days on multi-week holds so liquidation classifies', async () => {
  const closedAt = BASE;
  const openedAt = closedAt - 14 * DAY; // 14-day swing trade (> 7d Binance allForceOrders limit)
  let seenForceSpan = 0;

  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '100' }]);
    if (call.path === '/fapi/v2/positionRisk') return jsonResp([]);
    if (call.method === 'DELETE') return jsonResp({ code: 200 });
    if (call.path === '/fapi/v1/allForceOrders') {
      const s = Number(call.params.get('startTime'));
      const e = Number(call.params.get('endTime'));
      seenForceSpan = e - s;
      assert.ok(seenForceSpan <= 7 * DAY, `allForceOrders span ${seenForceSpan} must stay <= 7d`);
      return jsonResp([{ orderId: 555, symbol: 'ARCUSDT', autoCloseType: 'LIQUIDATION', time: closedAt }]);
    }
    if (call.path === '/fapi/v1/userTrades') {
      const s = Number(call.params.get('startTime'));
      const e = Number(call.params.get('endTime'));
      if (closedAt >= s && closedAt <= e) {
        return jsonResp([
          {
            id: 42,
            orderId: 555,
            symbol: 'ARCUSDT',
            side: 'SELL',
            price: '0.82',
            qty: '10',
            realizedPnl: '-1.80',
            commission: '0.02',
            commissionAsset: 'USDT',
            time: closedAt,
          },
        ]);
      }
      return jsonResp([]);
    }
    if (call.path === '/fapi/v1/income') return jsonResp([]);
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => closedAt + 5_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const longHoldPos: BotOpenPosition = {
      tradeId: 'live_ARCUSDT_14d',
      mode: 'LIVE',
      symbol: 'ARCUSDT',
      side: 'LONG',
      openedAt,
      barOpenTime: openedAt - HOUR,
      qty: 10,
      initialQty: 10,
      stepDecimals: 0,
      entrySignal: 1.0,
      fillPrice: 1.0,
      markPrice: 0.82,
      stopLoss: 0.88,
      takeProfit: 1.24,
      slPct: 0.12,
      tpPct: 0.24,
      leverage: 5,
      plannedRiskUsdt: 1.2,
      actualRiskUsdt: 1.2,
      marginUsdt: 2.0,
      unrealizedPnlUsdt: 0,
      unrealizedR: 0,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    };
    const out = await trader.reconcile([longHoldPos], false, closedAt + 5_000);
    assert.ok(seenForceSpan > 0 && seenForceSpan <= 7 * DAY);
    assert.equal(out.closedTrades.length, 1);
    assert.equal(out.closedTrades[0].exitReason, 'LIQUIDATION');
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('openPosition retries transient Step 1-2 timeouts/-1007, skips redundant marginType/leverage, and tags timeout paths', async () => {
  // 1. Transient timeout on openOrders + Binance -1007 on leverage recover via 1 fast retry;
  //    already-ISOLATED positionRisk skips POST /fapi/v1/marginType; startupRecover preloads leverageBracket.
  let openOrdersAttempts = 0;
  let leverageAttempts = 0;
  const { fetchImpl, calls } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '100' }]);
    if (call.path === '/fapi/v1/leverageBracket') {
      return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 10 }] }]);
    }
    if (call.path === '/fapi/v2/positionRisk') {
      // Lowercase "isolated" with leverage "2" (differs from configured 4x -> skip marginType, POST leverage).
      return jsonResp([
        { symbol: '1000000MOGUSDT', positionAmt: '0', marginType: 'isolated', leverage: '2' },
      ]);
    }
    if (call.path === '/fapi/v1/openOrders') {
      openOrdersAttempts++;
      if (openOrdersAttempts === 1) {
        const err = new Error('The operation was aborted due to timeout');
        err.name = 'TimeoutError';
        throw err;
      }
      return jsonResp([]);
    }
    if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
    if (call.method === 'GET' && call.path === '/fapi/v1/order') {
      return jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400);
    }
    if (call.path === '/fapi/v1/leverage') {
      leverageAttempts++;
      if (leverageAttempts === 1) {
        return jsonResp({ code: -1007, msg: 'Timeout waiting for response from backend server.' }, 503);
      }
      return jsonResp({ leverage: 4 });
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('timeInForce') === 'FOK'
    ) {
      return jsonResp({ orderId: 4001, status: 'FILLED', executedQty: '10', avgPrice: '1.001' });
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      return jsonResp({ algoId: 4002, clientAlgoId: call.params.get('clientAlgoId') });
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('type') === 'LIMIT' &&
      call.params.get('reduceOnly') === 'true'
    ) {
      return jsonResp({ orderId: 4003, status: 'NEW' });
    }
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE + 3_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });

    // Startup recovery pre-loads leverageBracket once.
    await trader.startupRecover([], BASE);
    const bracketsAfterStartup = calls.filter((c) => c.path === '/fapi/v1/leverageBracket').length;
    assert.equal(bracketsAfterStartup, 1);

    const res = await trader.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(res.ok, true, 'transient Step 1 timeout and Step 2 -1007 both recover cleanly');
    assert.equal(openOrdersAttempts, 2);
    assert.equal(leverageAttempts, 2);
    assert.equal(
      calls.filter((c) => c.path === '/fapi/v1/marginType').length,
      0,
      'skips redundant marginType POST when positionRisk confirms isolated',
    );
    assert.equal(
      calls.filter((c) => c.path === '/fapi/v1/leverageBracket').length,
      bracketsAfterStartup,
      'openPosition reuses startup-warmed leverageBracket cache',
    );

    // Idle reconcile refreshes leverageBracket only inside the 60s balance branch once >24h stale.
    await trader.reconcile([], false, BASE + 10_000); // warms lastIdleBalanceAt, brackets still fresh
    assert.equal(calls.filter((c) => c.path === '/fapi/v1/leverageBracket').length, 1);
    await trader.reconcile([], false, BASE + 24 * HOUR + 10_000); // >60s balance + >24h stale brackets
    assert.equal(calls.filter((c) => c.path === '/fapi/v1/leverageBracket').length, 2);
    await trader.reconcile([], false, BASE + 24 * HOUR + 40_000); // within 60s idle balance -> early return
    assert.equal(calls.filter((c) => c.path === '/fapi/v1/leverageBracket').length, 2);
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }

  // 2. When positionRisk confirms BOTH isolated + 4x, skip both POSTs; when an existing position exists,
  //    checkCleanSymbol preserves SKIP precedence even if GET /fapi/v1/order throws a timeout;
  //    persistent timeout on openOrders tags (GET /fapi/v1/openOrders) in the error message.
  let mode: 'BOTH_SET' | 'EXISTING_POS_ORDER_FAIL' | 'PERSISTENT_TIMEOUT' = 'BOTH_SET';
  const { fetchImpl: fetchImpl2, calls: calls2 } = makeMockFetch((call) => {
    if (call.path === '/fapi/v1/leverageBracket') {
      return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 10 }] }]);
    }
    if (call.path === '/fapi/v2/positionRisk') {
      return jsonResp([
        {
          symbol: '1000000MOGUSDT',
          positionAmt: mode === 'EXISTING_POS_ORDER_FAIL' ? '5' : '0',
          marginType: 'isolated',
          leverage: '4',
        },
      ]);
    }
    if (call.path === '/fapi/v1/openOrders') {
      if (mode === 'PERSISTENT_TIMEOUT') {
        const err = new Error('The operation was aborted due to timeout');
        err.name = 'TimeoutError';
        throw err;
      }
      return jsonResp([]);
    }
    if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
    if (call.method === 'GET' && call.path === '/fapi/v1/order') {
      if (mode === 'EXISTING_POS_ORDER_FAIL') {
        return jsonResp({ code: -1001, msg: 'Disconnected' }, 503);
      }
      return jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400);
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('timeInForce') === 'FOK'
    ) {
      return jsonResp({ orderId: 5001, status: 'FILLED', executedQty: '10', avgPrice: '1.001' });
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      return jsonResp({ algoId: 5002, clientAlgoId: call.params.get('clientAlgoId') });
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('type') === 'LIMIT' &&
      call.params.get('reduceOnly') === 'true'
    ) {
      return jsonResp({ orderId: 5003, status: 'NEW' });
    }
    return jsonResp({});
  });

  const tmp2 = tempPendingPath();
  try {
    const trader2 = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp2.path,
      now: () => BASE + 3_000,
      fetchImpl: fetchImpl2,
      retryDelaysMs: [0, 0, 0],
    });

    const okRes = await trader2.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(okRes.ok, true);
    assert.equal(calls2.filter((c) => c.path === '/fapi/v1/marginType').length, 0);
    assert.equal(calls2.filter((c) => c.path === '/fapi/v1/leverage').length, 0);

    mode = 'EXISTING_POS_ORDER_FAIL';
    const skipRes = await trader2.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(skipRes.ok, false);
    if (!skipRes.ok) assert.equal(skipRes.kind, 'SKIP', 'existing position keeps SKIP precedence');

    mode = 'PERSISTENT_TIMEOUT';
    const timeoutRes = await trader2.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(timeoutRes.ok, false);
    if (!timeoutRes.ok) {
      assert.equal(timeoutRes.kind, 'ERROR');
      assert.match(timeoutRes.reason, /Network error \(GET \/fapi\/v1\/openOrders\):/);
    }
  } finally {
    rmSync(tmp2.dir, { recursive: true, force: true });
  }
});

test('openPosition LIMIT FOK handles EXPIRED/EXPIRED_IN_MATCH, -4016/-4024, single-pass timeout verify, non-clobbering avgPrice=0, and reconcile pending self-healing', async () => {
  type Scenario =
    | 'EXPIRED'
    | 'EXPIRED_IN_MATCH'
    | 'ERR_5021'
    | 'ERR_4016'
    | 'ERR_4024'
    | 'TIMEOUT_EXPIRED'
    | 'FILLED_ZERO_AVG_NULL_VERIFY'
    | 'PRIOR_EXPIRED_CLEAN_CHECK'
    | 'AMBIGUOUS_OUTAGE_HEAL';

  let scenario: Scenario = 'EXPIRED';
  let postAttempted = false;
  let verifyOrderCalls = 0;
  let postPosRiskCalls = 0;
  let healOpenPos = false;

  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance') {
      return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '97.5' }]);
    }
    if (call.path === '/fapi/v1/leverageBracket') {
      return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 10 }] }]);
    }
    if (call.path === '/fapi/v2/positionRisk') {
      if (healOpenPos) {
        return jsonResp([
          {
            symbol: '1000000MOGUSDT',
            positionAmt: '10',
            entryPrice: '1.005',
            markPrice: '1.006',
            unRealizedProfit: '0.01',
            leverage: '4',
            marginType: 'isolated',
          },
        ]);
      }
      if (postAttempted) {
        postPosRiskCalls++;
        if (scenario === 'AMBIGUOUS_OUTAGE_HEAL') {
          const err = new Error('The operation was aborted due to timeout');
          err.name = 'TimeoutError';
          throw err;
        }
      }
      return jsonResp([
        { symbol: '1000000MOGUSDT', positionAmt: '0', marginType: 'isolated', leverage: '4' },
      ]);
    }
    if (call.path === '/fapi/v1/openOrders' || call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
    if (call.method === 'GET' && call.path === '/fapi/v1/order') {
      if (!postAttempted) {
        if (scenario === 'PRIOR_EXPIRED_CLEAN_CHECK') {
          return jsonResp({ orderId: 777, status: 'EXPIRED', executedQty: '0', avgPrice: '0' });
        }
        return jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400);
      }
      verifyOrderCalls++;
      if (scenario === 'TIMEOUT_EXPIRED') {
        return jsonResp({ orderId: 888, status: 'EXPIRED', executedQty: '0', avgPrice: '0' });
      }
      if (scenario === 'FILLED_ZERO_AVG_NULL_VERIFY' || scenario === 'AMBIGUOUS_OUTAGE_HEAL') {
        return jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400);
      }
      return jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400);
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('timeInForce') === 'FOK'
    ) {
      postAttempted = true;
      if (scenario === 'EXPIRED') {
        return jsonResp({ orderId: 6001, status: 'EXPIRED', executedQty: '0', avgPrice: '0' });
      }
      if (scenario === 'EXPIRED_IN_MATCH') {
        return jsonResp({ orderId: 6002, status: 'EXPIRED_IN_MATCH', executedQty: '0', avgPrice: '0' });
      }
      if (scenario === 'ERR_5021') {
        return jsonResp(
          {
            code: -5021,
            msg: 'Due to the order could not be filled immediately, the FOK order has been rejected.',
          },
          400,
        );
      }
      if (scenario === 'ERR_4016') {
        return jsonResp({ code: -4016, msg: "Limit price can't be higher than maxPrice." }, 400);
      }
      if (scenario === 'ERR_4024') {
        return jsonResp({ code: -4024, msg: "Limit price can't be lower than minPrice." }, 400);
      }
      if (scenario === 'TIMEOUT_EXPIRED' || scenario === 'AMBIGUOUS_OUTAGE_HEAL') {
        const err = new Error('The operation was aborted due to timeout');
        err.name = 'TimeoutError';
        throw err;
      }
      if (scenario === 'FILLED_ZERO_AVG_NULL_VERIFY') {
        return jsonResp({ orderId: 6003, status: 'FILLED', executedQty: '10', avgPrice: '0' });
      }
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      return jsonResp({ algoId: 6100, clientAlgoId: call.params.get('clientAlgoId') });
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('type') === 'LIMIT' &&
      call.params.get('reduceOnly') === 'true'
    ) {
      return jsonResp({ orderId: 6101, status: 'NEW' });
    }
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE + 3_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const run = () => {
      postAttempted = false;
      verifyOrderCalls = 0;
      postPosRiskCalls = 0;
      return trader.openPosition({
        candidate: makeCandidate(),
        qty: 10,
        stepDecimals: 1,
        leverage: 4,
        tpOrderType: 'LIMIT',
        plannedRiskUsdt: 1.0,
        lotRules: LOT_RULES,
        limitPrice: 1.01,
        now: BASE + 3_000,
      });
    };

    // 1. Immediate HTTP 200 EXPIRED and EXPIRED_IN_MATCH skip verifyEntryOrder & positionRisk and clear pending.
    for (const s of ['EXPIRED', 'EXPIRED_IN_MATCH'] as const) {
      scenario = s;
      const r = await run();
      assert.equal(r.ok, false);
      if (!r.ok) assert.equal(r.kind, 'SKIP');
      assert.equal(verifyOrderCalls, 0, `${s} must not call verifyEntryOrder`);
      assert.equal(postPosRiskCalls, 0, `${s} must not call post-entry positionRisk`);
      assert.equal(trader.hasPendingEntries(), false);
    }

    // 2. -5021 (Binance FOK reject) and -4016 / -4024 (PERCENT_PRICE) return SKIP and clear pending.
    for (const s of ['ERR_5021', 'ERR_4016', 'ERR_4024'] as const) {
      scenario = s;
      const r = await run();
      assert.equal(r.ok, false);
      if (!r.ok) assert.equal(r.kind, 'SKIP');
      assert.equal(verifyOrderCalls, 0, `${s} must not call verifyEntryOrder`);
      assert.equal(postPosRiskCalls, 0, `${s} must not call post-entry positionRisk`);
      assert.equal(trader.hasPendingEntries(), false);
    }

    // 3. Timeout -> single-pass verifyEntryOrder confirms EXPIRED -> SKIP with 1 verify call and 0 positionRisk.
    scenario = 'TIMEOUT_EXPIRED';
    const timeoutExp = await run();
    assert.equal(timeoutExp.ok, false);
    if (!timeoutExp.ok) assert.equal(timeoutExp.kind, 'SKIP');
    assert.equal(verifyOrderCalls, 1, 'verifyEntryOrder runs once and exits on EXPIRED');
    assert.equal(postPosRiskCalls, 0, 'terminal EXPIRED short-circuits without redundant positionRisk');
    assert.equal(trader.hasPendingEntries(), false);

    // 4. HTTP 200 FILLED with avgPrice="0" does NOT clobber filledQty=10 if verifyEntryOrder returns null.
    scenario = 'FILLED_ZERO_AVG_NULL_VERIFY';
    const zeroAvgRes = await run();
    assert.equal(zeroAvgRes.ok, true, 'known filledQty survives null verifyEntryOrder');
    if (zeroAvgRes.ok) {
      assert.equal(zeroAvgRes.position.qty, 10);
      assert.equal(
        zeroAvgRes.position.fillPrice,
        makeCandidate().livePrice,
        'falls back to candidate.livePrice',
      );
      assert.equal(zeroAvgRes.position.slArmed, true);
      assert.equal(zeroAvgRes.position.tpArmed, true);
    }

    // 5. checkCleanSymbol skips previously EXPIRED entryClientId to prevent -4116 after crash.
    scenario = 'PRIOR_EXPIRED_CLEAN_CHECK';
    const priorExp = await run();
    assert.equal(priorExp.ok, false);
    if (!priorExp.ok) {
      assert.equal(priorExp.kind, 'SKIP');
      assert.match(priorExp.reason, /EXPIRED/);
    }

    // 6. Ambiguous timeout where both verifiers fail retains bot-pending.json; next idle reconcile self-heals!
    scenario = 'AMBIGUOUS_OUTAGE_HEAL';
    const ambig = await run();
    assert.equal(ambig.ok, false);
    if (!ambig.ok) assert.equal(ambig.kind, 'ERROR');
    assert.equal(trader.hasPendingEntries(), true, 'retains bot-pending.json when positionRisk fails');

    healOpenPos = true;
    const healed = await trader.reconcile([], false, BASE + 33_000);
    assert.equal(
      healed.openPositions.length,
      1,
      'reconcile drains bot-pending.json and adopts filled position',
    );
    assert.equal(healed.openPositions[0].slArmed, true, 'self-healed position immediately arms SL');
    assert.equal(healed.openPositions[0].tpArmed, true, 'self-healed position immediately arms TP');
    assert.equal(trader.hasPendingEntries(), false, 'bot-pending.json cleared after self-heal');
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('startupRecover defers pending deletion until Step 3 succeeds, HTTP 400/-1007 & 408 verify fills, and active reconcile refreshes stale leverageBracket', async () => {
  // 1. HTTP 400 with Binance -1007 and HTTP 408 on POST /fapi/v1/order must NOT delete pending and MUST verify fill.
  for (const errResp of [
    { status: 400, body: { code: -1007, msg: 'Timeout waiting for response from backend server.' } },
    { status: 408, body: { code: -1001, msg: 'Disconnected.' } },
  ]) {
    let posted = false;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v1/leverageBracket')
        return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 10 }] }]);
      if (call.path === '/fapi/v2/positionRisk')
        return jsonResp([
          { symbol: '1000000MOGUSDT', positionAmt: '0', marginType: 'isolated', leverage: '4' },
        ]);
      if (call.path === '/fapi/v1/openOrders' || call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
      if (call.method === 'GET' && call.path === '/fapi/v1/order') {
        return posted
          ? jsonResp({ orderId: 7101, status: 'FILLED', executedQty: '10', avgPrice: '1.002' })
          : jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400);
      }
      if (
        call.method === 'POST' &&
        call.path === '/fapi/v1/order' &&
        call.params.get('timeInForce') === 'FOK'
      ) {
        posted = true;
        return jsonResp(errResp.body, errResp.status);
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
        return jsonResp({ algoId: 7102, clientAlgoId: call.params.get('clientAlgoId') });
      }
      if (
        call.method === 'POST' &&
        call.path === '/fapi/v1/order' &&
        call.params.get('type') === 'LIMIT' &&
        call.params.get('reduceOnly') === 'true'
      ) {
        return jsonResp({ orderId: 7103, status: 'NEW' });
      }
      return jsonResp({});
    });
    const tmp = tempPendingPath();
    try {
      const trader = new BinanceTrader({
        apiKey: 'k',
        apiSecret: 's',
        pendingFilePath: tmp.path,
        now: () => BASE + 3_000,
        fetchImpl,
        retryDelaysMs: [0, 0, 0],
      });
      const res = await trader.openPosition({
        candidate: makeCandidate(),
        qty: 10,
        stepDecimals: 1,
        leverage: 4,
        tpOrderType: 'LIMIT',
        plannedRiskUsdt: 1.0,
        lotRules: LOT_RULES,
        limitPrice: 1.01,
        now: BASE + 3_000,
      });
      assert.equal(
        res.ok,
        true,
        `HTTP ${errResp.status}/${errResp.body.code} verifies fill instead of discarding pending`,
      );
      if (res.ok) {
        assert.equal(res.position.slArmed, true);
        assert.equal(res.position.tpArmed, true);
      }
    } finally {
      rmSync(tmp.dir, { recursive: true, force: true });
    }
  }

  // 2. If startupRecover throws mid-Step 3 (during reconcile pending drain), bot-pending.json MUST remain on disk
  //    so the next 30s reconcile retries, arms SL/TP, and only then removes bot-pending.json;
  //    and active reconcile refreshes stale leverageBracket after 24h.
  let failStep3OpenOrders = true;
  const { fetchImpl, calls } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '97.5' }]);
    if (call.path === '/fapi/v1/leverageBracket')
      return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 10 }] }]);
    if (call.path === '/fapi/v2/positionRisk') {
      return jsonResp([
        {
          symbol: '1000000MOGUSDT',
          positionAmt: '10',
          entryPrice: '1.002',
          markPrice: '1.004',
          unRealizedProfit: '0.02',
          leverage: '4',
          marginType: 'isolated',
        },
      ]);
    }
    if (call.path === '/fapi/v1/openOrders') {
      if (failStep3OpenOrders) {
        const err = new Error('The operation was aborted due to timeout');
        err.name = 'TimeoutError';
        throw err;
      }
      return jsonResp([]);
    }
    if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      return jsonResp({ algoId: 8101, clientAlgoId: call.params.get('clientAlgoId') });
    }
    if (
      call.method === 'POST' &&
      call.path === '/fapi/v1/order' &&
      call.params.get('type') === 'LIMIT' &&
      call.params.get('reduceOnly') === 'true'
    ) {
      return jsonResp({ orderId: 8102, status: 'NEW' });
    }
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const barSec = Math.floor((BASE - HOUR) / 1000);
    writeFileSync(
      tmp.path,
      JSON.stringify({
        '1000000MOGUSDT': {
          tradeId: `live_1000000MOGUSDT_${barSec}`,
          symbol: '1000000MOGUSDT',
          side: 'LONG',
          barOpenTime: BASE - HOUR,
          entryClientId: buildCompactClientId('e', '1000000MOGUSDT', barSec),
          slClientId: buildCompactClientId('s', '1000000MOGUSDT', barSec),
          tpClientId: buildCompactClientId('t', '1000000MOGUSDT', barSec),
          qty: 10,
          stepDecimals: 1,
          entrySignal: 1.0,
          stopLoss: 0.9,
          takeProfit: 1.2,
          slPct: 0.1,
          tpPct: 0.2,
          leverage: 4,
          tpOrderType: 'LIMIT',
          plannedRiskUsdt: 1.0,
          decimals: 4,
          confidenceScore: 4,
          confidenceTier: 'HIGH',
          createdAt: BASE + 3_000,
        },
      }),
    );

    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE + 33_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });

    // First reconcile throws in Step 3 -> recoveryIncomplete=true (degradedOutage=false) AND bot-pending.json MUST still exist!
    const failedRec = await trader.reconcile([], false, BASE + 33_000);
    assert.equal(failedRec.degradedOutage, false);
    assert.equal(failedRec.recoveryIncomplete, true);
    assert.equal(trader.hasPendingEntries(), true, 'bot-pending.json survives Step 3 failure');

    // Second reconcile succeeds -> adopts position, arms SL/TP, and deletes bot-pending.json!
    failStep3OpenOrders = false;
    const healedRec = await trader.reconcile([], false, BASE + 63_000);
    assert.equal(healedRec.degradedOutage, false);
    assert.equal(healedRec.recoveryIncomplete, false);
    assert.equal(healedRec.openPositions.length, 1);
    assert.equal(healedRec.openPositions[0].slArmed, true);
    assert.equal(healedRec.openPositions[0].tpArmed, true);
    assert.equal(trader.hasPendingEntries(), false, 'bot-pending.json removed after Steps 1-3 succeed');

    // Active reconcile refreshes leverageBracket once >24h stale while holding an open position.
    const bracketsBefore = calls.filter((c) => c.path === '/fapi/v1/leverageBracket').length;
    await trader.reconcile(healedRec.openPositions, false, BASE + 120_000);
    assert.equal(calls.filter((c) => c.path === '/fapi/v1/leverageBracket').length, bracketsBefore);
    await trader.reconcile(healedRec.openPositions, false, BASE + 24 * HOUR + 120_000);
    assert.equal(
      calls.filter((c) => c.path === '/fapi/v1/leverageBracket').length,
      bracketsBefore + 1,
      'active reconcile refreshes stale leverageBracket after 24h',
    );
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('reconcile classifies external mid-bracket closes as MANUAL_CLOSE with price-unit inner buffer', async () => {
  async function runCase(pos: BotOpenPosition, fillPrice: number, realizedPnl: number) {
    const exitSide = pos.side === 'LONG' ? 'SELL' : 'BUY';
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '200', availableBalance: '200' }]);
      if (call.path === '/fapi/v2/positionRisk') return jsonResp([]);
      if (call.path === '/fapi/v1/openOrders') return jsonResp([]);
      if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
      if (call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
      if (call.path === '/fapi/v1/income') return jsonResp([]);
      if (call.method === 'GET' && call.path === '/fapi/v1/algoOrder') {
        return jsonResp({ algoId: 1001, actualOrderId: '' });
      }
      if (call.path === '/fapi/v1/userTrades') {
        return jsonResp([
          {
            id: 1,
            orderId: 9999,
            symbol: pos.symbol,
            side: exitSide,
            price: String(fillPrice),
            qty: String(pos.qty),
            realizedPnl: String(realizedPnl),
            commission: '0.02',
            commissionAsset: 'USDT',
            time: BASE + 1000,
          },
        ]);
      }
      return jsonResp({});
    });
    const tmp = tempPendingPath();
    try {
      const trader = new BinanceTrader({
        apiKey: 'k',
        apiSecret: 's',
        pendingFilePath: tmp.path,
        now: () => BASE + 5000,
        fetchImpl,
        retryDelaysMs: [0, 0, 0],
      });
      const rec = await trader.reconcile([pos], false, BASE + 5000);
      assert.equal(rec.closedTrades.length, 1);
      return rec.closedTrades[0];
    } finally {
      rmSync(tmp.dir, { recursive: true, force: true });
    }
  }

  const btcLong: BotOpenPosition = {
    tradeId: 'live_BTCUSDT_buf',
    mode: 'LIVE',
    symbol: 'BTCUSDT',
    side: 'LONG',
    openedAt: BASE - HOUR,
    barOpenTime: BASE - 2 * HOUR,
    qty: 0.01,
    entrySignal: 50000,
    fillPrice: 50000,
    markPrice: 49500,
    stopLoss: 47000,
    takeProfit: 56000,
    slPct: 0.06,
    tpPct: 0.12,
    leverage: 4,
    plannedRiskUsdt: 30,
    actualRiskUsdt: 30,
    marginUsdt: 125,
    unrealizedPnlUsdt: -5,
    unrealizedR: -0.1667,
    slArmed: true,
    tpArmed: true,
    tpOrderType: 'LIMIT',
    decimals: 1,
    confidenceScore: 4,
    confidenceTier: 'HIGH',
  };
  // SL wick fill bounced to 47100 (within 0.05 * 3000 = 150 inner buffer of SL=47000) -> STOP_LOSS!
  const slWick = await runCase(btcLong, 47100, -29);
  assert.equal(slWick.exitReason, 'STOP_LOSS');
  assert.equal(slWick.exitWon, false);

  // Manual close in loss strictly inside bracket (48500 > 47150) -> MANUAL_CLOSE!
  const manualLoss = await runCase(btcLong, 48500, -15);
  assert.equal(manualLoss.exitReason, 'MANUAL_CLOSE');
  assert.equal(manualLoss.exitWon, false);

  // Sub-cent SHORT: fill=0.005, SL=0.0055, TP=0.004 -> innerBuf = 0.0005 * 0.05 = 0.000025.
  const subCentShort: BotOpenPosition = {
    ...btcLong,
    tradeId: 'live_MEMEUSDT_buf',
    symbol: 'MEMEUSDT',
    side: 'SHORT',
    qty: 2000,
    entrySignal: 0.005,
    fillPrice: 0.005,
    markPrice: 0.0048,
    stopLoss: 0.0055,
    takeProfit: 0.004,
    slPct: 0.1,
    tpPct: 0.2,
    plannedRiskUsdt: 1,
    actualRiskUsdt: 1,
    marginUsdt: 2.5,
    decimals: 5,
  };
  const subManual = await runCase(subCentShort, 0.0048, 0.4);
  assert.equal(subManual.exitReason, 'MANUAL_CLOSE');
  assert.equal(subManual.exitWon, true);

  const subSlWick = await runCase(subCentShort, 0.00549, -0.98);
  assert.equal(subSlWick.exitReason, 'STOP_LOSS');
});

test('startupRecover ignores manual positions on previously bot-traded coins across closed IDs, wiped history, chunk boundaries, 500-order pages, and stray SL orders', async () => {
  const prevBarSec = Math.floor((BASE - 10 * HOUR) / 1000);
  const prevEntryId = buildCompactClientId('e', 'SKYAIUSDT', prevBarSec);
  const prevTradeId = `live_SKYAIUSDT_${prevBarSec}`;

  const crossBarSec = Math.floor((BASE - 9 * DAY) / 1000);
  const crossEntryId = buildCompactClientId('e', 'CROSSUSDT', crossBarSec);

  const flipBarSec = Math.floor((BASE - 8 * HOUR) / 1000);
  const flipEntryId = buildCompactClientId('e', 'FLIPUSDT', flipBarSec);

  const strayBarSec = Math.floor((BASE - 6 * HOUR) / 1000);
  const straySlId = buildCompactClientId('s', 'STRAYUSDT', strayBarSec);

  const busyBarSec = Math.floor((BASE - 3 * DAY) / 1000);
  const busyEntryId = buildCompactClientId('e', 'BUSYUSDT', busyBarSec);

  const orphanBarSec = Math.floor((BASE - 2 * HOUR) / 1000);
  const orphanEntryId = buildCompactClientId('e', 'ORPHANUSDT', orphanBarSec);
  const orphanSlId = buildCompactClientId('s', 'ORPHANUSDT', orphanBarSec);
  const orphanTpId = buildCompactClientId('t', 'ORPHANUSDT', orphanBarSec);

  const slOrTpPosts: string[] = [];
  let busyPages = 0;

  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance') {
      return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '80' }]);
    }
    if (call.path === '/fapi/v2/positionRisk') {
      return jsonResp([
        // 1. SKYAI: manual SHORT after an already-closed bot SHORT earlier the same day
        {
          symbol: 'SKYAIUSDT',
          positionAmt: '-200',
          entryPrice: '0.025',
          markPrice: '0.024',
          unRealizedProfit: '0.2',
          leverage: '4',
        },
        // 2. CROSS: b3e_* SHORT 9d ago (chunk 1) closed 5d ago (chunk 0) across 7d boundary
        {
          symbol: 'CROSSUSDT',
          positionAmt: '-10',
          entryPrice: '1.0',
          markPrice: '0.99',
          unRealizedProfit: '0.1',
          leverage: '4',
        },
        // 3. FLIP: opposite-direction manual LONG after a historical bot SHORT
        {
          symbol: 'FLIPUSDT',
          positionAmt: '10',
          entryPrice: '2.0',
          markPrice: '2.05',
          unRealizedProfit: '0.5',
          leverage: '4',
        },
        // 4. STRAY: offline close + manual reopen while an old bot SL algo remained open
        {
          symbol: 'STRAYUSDT',
          positionAmt: '-15',
          entryPrice: '1.5',
          markPrice: '1.48',
          unRealizedProfit: '0.3',
          leverage: '4',
        },
        // 5. BUSY: >500 orders in chunk 0 with older b3e_* on page 0 and newer manual entry on page 1
        {
          symbol: 'BUSYUSDT',
          positionAmt: '20',
          entryPrice: '3.0',
          markPrice: '3.05',
          unRealizedProfit: '1.0',
          leverage: '4',
        },
        // 6. ORPHAN: genuine unclosed bot SHORT with valid SL+TP should still be adopted
        {
          symbol: 'ORPHANUSDT',
          positionAmt: '-10',
          entryPrice: '1.0',
          markPrice: '0.98',
          unRealizedProfit: '0.2',
          leverage: '4',
        },
      ]);
    }
    if (call.path === '/fapi/v1/openAlgoOrders') {
      const sym = call.params.get('symbol');
      if (sym === 'STRAYUSDT') {
        return jsonResp([
          {
            algoId: 801,
            clientAlgoId: straySlId,
            orderType: 'STOP_MARKET',
            side: 'BUY',
            triggerPrice: '1.7',
          },
        ]);
      }
      if (sym === 'ORPHANUSDT') {
        return jsonResp([
          {
            algoId: 802,
            clientAlgoId: orphanSlId,
            orderType: 'STOP_MARKET',
            side: 'BUY',
            triggerPrice: '1.12',
          },
          {
            algoId: 803,
            clientAlgoId: orphanTpId,
            orderType: 'TAKE_PROFIT_MARKET',
            side: 'BUY',
            triggerPrice: '0.76',
          },
        ]);
      }
      return jsonResp([]);
    }
    if (call.path === '/fapi/v1/openOrders') return jsonResp([]);
    if (call.path === '/fapi/v1/allOrders') {
      const sym = call.params.get('symbol');
      const start = Number(call.params.get('startTime'));
      const end = Number(call.params.get('endTime'));
      if (sym === 'SKYAIUSDT' && end === BASE) {
        return jsonResp([
          {
            orderId: 1,
            clientOrderId: prevEntryId,
            side: 'SELL',
            reduceOnly: 'false',
            executedQty: '200',
            time: BASE - 9 * HOUR,
            updateTime: BASE - 9 * HOUR,
          },
          {
            orderId: 2,
            clientOrderId: 'web_close',
            side: 'BUY',
            reduceOnly: 'true',
            executedQty: '200',
            time: BASE - 4 * HOUR,
            updateTime: BASE - 4 * HOUR,
          },
          // String reduceOnly: 'false' must NOT be misread as truthy by Boolean('false')!
          {
            orderId: 3,
            clientOrderId: 'web_manual_short',
            side: 'SELL',
            reduceOnly: 'false',
            executedQty: '200',
            time: BASE - HOUR,
            updateTime: BASE - HOUR,
          },
        ]);
      }
      if (sym === 'CROSSUSDT') {
        if (end === BASE) {
          // Chunk 0 (5 days ago): exit BUY fill closing chunk 1's bot SHORT
          return jsonResp([
            {
              orderId: 21,
              clientOrderId: 'b3t_CROSS',
              side: 'BUY',
              reduceOnly: true,
              executedQty: '10',
              time: BASE - 5 * DAY,
              updateTime: BASE - 5 * DAY,
            },
          ]);
        }
        if (crossBarSec * 1000 >= start && crossBarSec * 1000 <= end) {
          return jsonResp([
            {
              orderId: 20,
              clientOrderId: crossEntryId,
              side: 'SELL',
              reduceOnly: false,
              executedQty: '10',
              time: crossBarSec * 1000 + HOUR,
              updateTime: crossBarSec * 1000 + HOUR,
            },
          ]);
        }
        return jsonResp([]);
      }
      if (sym === 'FLIPUSDT' && end === BASE) {
        return jsonResp([
          {
            orderId: 30,
            clientOrderId: flipEntryId,
            side: 'SELL',
            reduceOnly: false,
            executedQty: '10',
            time: BASE - 7 * HOUR,
            updateTime: BASE - 7 * HOUR,
          },
        ]);
      }
      if (sym === 'STRAYUSDT' && end === BASE) {
        return jsonResp([
          {
            orderId: 40,
            clientOrderId: buildCompactClientId('e', 'STRAYUSDT', strayBarSec),
            side: 'SELL',
            reduceOnly: false,
            executedQty: '15',
            time: BASE - 5 * HOUR,
            updateTime: BASE - 5 * HOUR,
          },
          {
            orderId: 41,
            clientOrderId: 'manual_reopen',
            side: 'SELL',
            reduceOnly: 'false',
            executedQty: '15',
            time: BASE - 30 * 60_000,
            updateTime: BASE - 30 * 60_000,
          },
        ]);
      }
      if (sym === 'BUSYUSDT' && end === BASE) {
        busyPages++;
        const firstPageStart = BASE - 7 * DAY;
        const page0BaseTime = firstPageStart + 1_000;
        if (start <= page0BaseTime) {
          // 500 orders on page 0: order 0 is an older filled b3e_* and order 1 is an unfilled order updated at BASE - 10_000
          // (after page 1's manual entry at BASE - 60_000) to verify the cursor uses creation time (o.time), not updateTime!
          const page0 = Array.from({ length: 500 }, (_, i) => ({
            orderId: 1000 + i,
            clientOrderId: i === 0 ? busyEntryId : `noise_${i}`,
            side: i === 0 ? 'BUY' : 'SELL',
            reduceOnly: i === 0 ? false : true,
            executedQty: i === 0 ? '20' : '0',
            time: page0BaseTime + i * 1_000,
            updateTime: i === 1 ? BASE - 10_000 : page0BaseTime + i * 1_000,
          }));
          return jsonResp(page0);
        }
        if (start <= BASE - 60_000) {
          return jsonResp([
            {
              orderId: 2000,
              clientOrderId: 'manual_after_500',
              side: 'BUY',
              reduceOnly: 'false',
              executedQty: '20',
              time: BASE - 60_000,
              updateTime: BASE - 60_000,
            },
          ]);
        }
        return jsonResp([]);
      }
      if (sym === 'ORPHANUSDT' && end === BASE) {
        return jsonResp([
          {
            orderId: 50,
            clientOrderId: orphanEntryId,
            side: 'SELL',
            reduceOnly: false,
            executedQty: '10',
            time: BASE - HOUR,
            updateTime: BASE - HOUR,
          },
        ]);
      }
      return jsonResp([]);
    }
    if (call.method === 'POST' && (call.path === '/fapi/v1/algoOrder' || call.path === '/fapi/v1/order')) {
      slOrTpPosts.push(`${call.path}:${call.params.get('symbol')}`);
      return jsonResp({ algoId: 9001, orderId: 9002, status: 'NEW' });
    }
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });

    // Run 1: with knownClosedTradeIds populated (SKYAI already in liveTrades)
    const outWithHistory = await trader.startupRecover([], BASE, new Set([prevTradeId]));
    assert.deepEqual(
      outWithHistory.openPositions.map((p) => p.symbol),
      ['ORPHANUSDT'],
    );
    assert.equal(outWithHistory.closedTrades.length, 0);
    assert.equal(outWithHistory.lockReason, null);
    assert.deepEqual(slOrTpPosts, [], 'No SL/TP orders may be placed on ignored manual positions');
    assert.ok(busyPages >= 2, 'Paginated past 500-order cap on BUSYUSDT using creation time cursor');

    // Run 2: with wiped knownClosedTradeIds (empty set) -> SKYAI/CROSS/FLIP/STRAY/BUSY still stay untouched!
    const outWiped = await trader.startupRecover([], BASE, new Set());
    assert.deepEqual(
      outWiped.openPositions.map((p) => p.symbol),
      ['ORPHANUSDT'],
    );
    assert.equal(outWiped.closedTrades.length, 0);
    assert.equal(outWiped.lockReason, null);
    assert.deepEqual(slOrTpPosts, []);
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('armTakeProfit falls back from LIMIT to TAKE_PROFIT_MARKET on -4016 and -4024 with fresh retry budget, orderMeta sync, and clean TAKE_PROFIT close reconciliation', async () => {
  for (const rejectCode of [-4016, -4024] as const) {
    const logs: string[] = [];
    let limitTpAttempts = 0;
    let marketTpAttempts = 0;
    let openAlgosState: { algoId: number; clientAlgoId: string; orderType: string; side: string }[] = [];
    let positionOpen = true;
    const tpClientId = buildCompactClientId('t', 'SKYAIUSDT', Math.floor((BASE - HOUR) / 1000));

    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance') {
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '95' }]);
      }
      if (call.path === '/fapi/v1/leverageBracket') {
        return jsonResp([{ symbol: 'SKYAIUSDT', brackets: [{ initialLeverage: 5 }] }]);
      }
      if (call.path === '/fapi/v2/positionRisk') {
        return jsonResp(
          positionOpen
            ? [
                {
                  symbol: 'SKYAIUSDT',
                  positionAmt: '-200',
                  entryPrice: '0.025',
                  markPrice: '0.024',
                  unRealizedProfit: '0.2',
                  leverage: '4',
                  marginType: 'isolated',
                },
              ]
            : [],
        );
      }
      if (call.path === '/fapi/v1/openOrders') return jsonResp([]);
      if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp(openAlgosState);
      if (call.method === 'GET' && call.path === '/fapi/v1/order') {
        return jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400);
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/order') {
        if (call.params.get('timeInForce') === 'FOK') {
          return jsonResp({
            orderId: 5001,
            status: 'FILLED',
            executedQty: '200',
            avgPrice: '0.025',
          });
        }
        // GTC LIMIT TP -> reject with -4016 / -4024 PERCENT_PRICE!
        limitTpAttempts++;
        return jsonResp({ code: rejectCode, msg: 'Limit price outside PERCENT_PRICE band.' }, 400);
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
        const type = call.params.get('type');
        const cid = call.params.get('clientAlgoId')!;
        if (type === 'STOP_MARKET') {
          openAlgosState.push({ algoId: 6001, clientAlgoId: cid, orderType: 'STOP_MARKET', side: 'BUY' });
          return jsonResp({ algoId: 6001 });
        }
        if (type === 'TAKE_PROFIT_MARKET') {
          marketTpAttempts++;
          // First attempt on -4016 simulates a transient timeout after exchange accepted it -> verifies fresh retry budget + findOpenAlgoOrder!
          if (rejectCode === -4016 && marketTpAttempts === 1) {
            openAlgosState.push({
              algoId: 6002,
              clientAlgoId: cid,
              orderType: 'TAKE_PROFIT_MARKET',
              side: 'BUY',
            });
            return jsonResp({ code: -1007, msg: 'Timeout waiting for response' }, 408);
          }
          openAlgosState.push({
            algoId: 6002,
            clientAlgoId: cid,
            orderType: 'TAKE_PROFIT_MARKET',
            side: 'BUY',
          });
          return jsonResp({ algoId: 6002 });
        }
      }
      if (call.method === 'DELETE') return jsonResp({ code: 200 });
      if (call.method === 'GET' && call.path === '/fapi/v1/algoOrder') {
        const algoId = call.params.get('algoId');
        if (algoId === '6002') {
          return jsonResp({ algoId: 6002, clientAlgoId: tpClientId, actualOrderId: '7777' });
        }
        return jsonResp({ algoId: 6001, actualOrderId: '' });
      }
      if (call.path === '/fapi/v1/userTrades') {
        return jsonResp([
          {
            id: 1,
            orderId: 7777,
            symbol: 'SKYAIUSDT',
            side: 'BUY',
            price: '0.019',
            qty: '200',
            realizedPnl: '1.20',
            commission: '0.01',
            commissionAsset: 'USDT',
            time: BASE + 60_000,
          },
        ]);
      }
      if (call.path === '/fapi/v1/income') return jsonResp([]);
      if (call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
      return jsonResp({});
    });

    const tmp = tempPendingPath();
    try {
      // Step 1: openPosition with LIMIT TP hits -4016 / -4024 -> falls back immediately to TAKE_PROFIT_MARKET!
      positionOpen = false; // clean symbol pre-entry check sees 0 position
      const origFetch = fetchImpl;
      let entered = false;
      const entryAwareFetch: typeof fetch = async (input, init) => {
        const url = typeof input === 'string' ? input : input.toString();
        if (
          init?.method === 'POST' &&
          url.includes('/fapi/v1/order') &&
          String(init.body ?? '').includes('timeInForce=FOK')
        ) {
          entered = true;
          positionOpen = true;
        }
        return origFetch(input, init);
      };
      const liveTrader = new BinanceTrader({
        apiKey: 'k',
        apiSecret: 's',
        pendingFilePath: tmp.path,
        now: () => BASE,
        fetchImpl: entryAwareFetch,
        log: (msg) => logs.push(msg),
        retryDelaysMs: [0, 0, 0],
      });

      const res = await liveTrader.openPosition({
        candidate: makeCandidate({
          symbol: 'SKYAIUSDT',
          side: 'SHORT',
          barOpenTime: BASE - HOUR,
          entryPrice: 0.025,
          livePrice: 0.025,
          stopLoss: 0.028,
          takeProfit: 0.019,
          slPct: 0.12,
          tpPct: 0.24,
          decimals: 5,
        }),
        qty: 200,
        stepDecimals: 0,
        leverage: 4,
        tpOrderType: 'LIMIT',
        plannedRiskUsdt: 0.6,
        lotRules: LOT_RULES,
        limitPrice: 0.02475,
        now: BASE,
      });

      assert.equal(entered, true);
      assert.equal(res.ok, true);
      assert.equal(res.tpWarning, undefined, 'Fallback to TAKE_PROFIT_MARKET emits no tpWarning error');
      assert.equal(limitTpAttempts, 1, 'Does not retry rejected LIMIT TP after -4016/-4024');
      assert.equal(marketTpAttempts, 1);
      assert.equal(res.position.tpArmed, true);
      assert.equal(res.position.tpOrderType, 'MARKET');
      assert.equal(res.position.tpOrderId, null);
      assert.equal(res.position.tpAlgoId, '6002');
      assert.ok(logs.some((l) => l.includes(`Binance ${rejectCode}`) && l.includes('TAKE_PROFIT_MARKET')));

      // Step 2: Subsequent reconcile sees existing TAKE_PROFIT_MARKET algo (hasTp=true) with zero extra TP calls.
      const recOpen = await liveTrader.reconcile([res.position], false, BASE + 30_000);
      assert.equal(recOpen.errors.length, 0);
      assert.equal(recOpen.openPositions.length, 1);
      assert.equal(recOpen.openPositions[0].tpOrderType, 'MARKET');
      assert.equal(recOpen.openPositions[0].tpAlgoId, '6002');
      assert.equal(limitTpAttempts, 1);
      assert.equal(marketTpAttempts, 1);

      // Step 3: When TAKE_PROFIT_MARKET fills, reconcile resolves actualOrderId=7777 and classifies TAKE_PROFIT!
      positionOpen = false;
      const recClosed = await liveTrader.reconcile(recOpen.openPositions, false, BASE + 65_000);
      assert.equal(recClosed.closedTrades.length, 1);
      assert.equal(recClosed.closedTrades[0].exitReason, 'TAKE_PROFIT');
      assert.equal(recClosed.closedTrades[0].tpOrderType, 'MARKET');
    } finally {
      rmSync(tmp.dir, { recursive: true, force: true });
    }
  }

  // Step 4: verifyAndProtectOpenPosition (reconcile on savedOpen after restart with empty orderMeta)
  // falls back cleanly on -4016 and also syncs pre-existing TAKE_PROFIT_MARKET algo on a LIMIT-typed position.
  let verifyLimitCalls = 0;
  let verifyMarketCalls = 0;
  const verifyAlgos: { algoId?: number; clientAlgoId: string; orderType: string; side: string }[] = [
    {
      algoId: 8001,
      clientAlgoId: buildCompactClientId('s', 'ARCUSDT', Math.floor((BASE - HOUR) / 1000)),
      orderType: 'STOP_MARKET',
      side: 'BUY',
    },
  ];
  const { fetchImpl: verifyFetch } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '95' }]);
    if (call.path === '/fapi/v1/leverageBracket')
      return jsonResp([{ symbol: 'ARCUSDT', brackets: [{ initialLeverage: 5 }] }]);
    if (call.path === '/fapi/v2/positionRisk') {
      return jsonResp([
        {
          symbol: 'ARCUSDT',
          positionAmt: '-100',
          entryPrice: '1.0',
          markPrice: '0.98',
          unRealizedProfit: '2.0',
          leverage: '4',
        },
      ]);
    }
    if (call.path === '/fapi/v1/openOrders') return jsonResp([]);
    if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp(verifyAlgos);
    if (call.method === 'POST' && call.path === '/fapi/v1/order') {
      verifyLimitCalls++;
      return jsonResp({ code: -4016, msg: "Limit price can't be lower than minPrice." }, 400);
    }
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      verifyMarketCalls++;
      verifyAlgos.push({
        algoId: 8002,
        clientAlgoId: call.params.get('clientAlgoId')!,
        orderType: 'TAKE_PROFIT_MARKET',
        side: 'BUY',
      });
      return jsonResp({ algoId: 8002 });
    }
    return jsonResp({});
  });

  const tmp2 = tempPendingPath();
  try {
    const trader2 = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp2.path,
      now: () => BASE,
      fetchImpl: verifyFetch,
      retryDelaysMs: [0, 0, 0],
    });
    const savedPos: BotOpenPosition = {
      tradeId: 'live_ARCUSDT_reconcile_tp',
      mode: 'LIVE',
      symbol: 'ARCUSDT',
      side: 'SHORT',
      openedAt: BASE,
      barOpenTime: BASE - HOUR,
      qty: 100,
      initialQty: 100,
      stepDecimals: 0,
      entrySignal: 1.0,
      fillPrice: 1.0,
      markPrice: 0.98,
      stopLoss: 1.12,
      takeProfit: 0.76,
      slPct: 0.12,
      tpPct: 0.24,
      leverage: 4,
      plannedRiskUsdt: 12,
      actualRiskUsdt: 12,
      marginUsdt: 25,
      unrealizedPnlUsdt: 2,
      unrealizedR: 0.1667,
      slArmed: true,
      tpArmed: false,
      tpOrderType: 'LIMIT',
      tpOrderId: 'stale-limit-id',
      tpAlgoId: null,
      decimals: 4,
      confidenceScore: 3,
      confidenceTier: 'MED',
    };

    const first = await trader2.reconcile([savedPos], false, BASE + 30_000);
    assert.equal(first.errors.length, 0);
    assert.equal(verifyLimitCalls, 1);
    assert.equal(verifyMarketCalls, 1);
    assert.equal(first.openPositions[0].tpArmed, true);
    assert.equal(first.openPositions[0].tpOrderType, 'MARKET');
    assert.equal(first.openPositions[0].tpOrderId, null);
    assert.equal(first.openPositions[0].tpAlgoId, '8002');

    // Reconciling even a stale LIMIT-typed copy recognizes the open TAKE_PROFIT_MARKET algo and syncs fields cleanly.
    const second = await trader2.reconcile([savedPos], false, BASE + 60_000);
    assert.equal(second.errors.length, 0);
    assert.equal(verifyLimitCalls, 1, 'No duplicate TP placement when TAKE_PROFIT_MARKET already exists');
    assert.equal(verifyMarketCalls, 1);
    assert.equal(second.openPositions[0].tpOrderType, 'MARKET');
    assert.equal(second.openPositions[0].tpOrderId, null);
    assert.equal(second.openPositions[0].tpAlgoId, '8002');
  } finally {
    rmSync(tmp2.dir, { recursive: true, force: true });
  }
});

test('armTakeProfit handles TAKE_PROFIT_MARKET -2021 with price-breach verification and safe -2022 attribution', async () => {
  for (const scenario of ['breached_filled', 'breached_2022', 'not_breached'] as const) {
    let marketCloseCalls = 0;
    let cancelCalls = 0;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '90' }]);
      if (call.path === '/fapi/v1/leverageBracket')
        return jsonResp([{ symbol: 'ARCUSDT', brackets: [{ initialLeverage: 5 }] }]);
      if (call.path === '/fapi/v2/positionRisk') {
        const amt = scenario === 'breached_2022' && marketCloseCalls > 0 ? '0' : '10';
        return jsonResp([
          {
            symbol: 'ARCUSDT',
            positionAmt: amt,
            entryPrice: '1.0',
            markPrice: scenario === 'not_breached' ? '1.05' : '1.22',
            unRealizedProfit: '2.0',
            leverage: '4',
          },
        ]);
      }
      if (call.path === '/fapi/v1/openOrders') return jsonResp([]);
      if (call.path === '/fapi/v1/openAlgoOrders') {
        return jsonResp([
          {
            algoId: 5001,
            clientAlgoId: buildCompactClientId('s', 'ARCUSDT', Math.floor((BASE - HOUR) / 1000)),
            orderType: 'STOP_MARKET',
            side: 'SELL',
          },
        ]);
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
        return jsonResp({ code: -2021, msg: 'Order would immediately trigger.' }, 400);
      }
      if (call.path === '/fapi/v1/ticker/price') {
        return jsonResp({ price: scenario === 'not_breached' ? '1.05' : '1.22' });
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/order') {
        marketCloseCalls++;
        if (scenario === 'breached_2022') {
          return jsonResp({ code: -2022, msg: 'ReduceOnly Order is rejected.' }, 400);
        }
        return jsonResp({ orderId: 9101, status: 'FILLED', executedQty: '10', avgPrice: '1.21' });
      }
      if (call.method === 'DELETE') {
        cancelCalls++;
        return jsonResp({});
      }
      if (call.path === '/fapi/v1/algoOrder') {
        if (call.params.get('algoId') === '5001') {
          return jsonResp({ algoId: 5001, actualOrderId: scenario === 'breached_2022' ? '9202' : '0' });
        }
        return jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400);
      }
      if (call.path === '/fapi/v1/userTrades') {
        if (scenario === 'breached_2022') {
          return jsonResp([
            {
              id: 1,
              orderId: 9202,
              symbol: 'ARCUSDT',
              side: 'SELL',
              price: '0.90',
              qty: '10',
              realizedPnl: '-1.0',
              commission: '0.005',
              commissionAsset: 'USDT',
              time: BASE + 5_000,
            },
          ]);
        }
        return jsonResp([
          {
            id: 1,
            orderId: 9101,
            symbol: 'ARCUSDT',
            side: 'SELL',
            price: '1.21',
            qty: '10',
            realizedPnl: '2.1',
            commission: '0.006',
            commissionAsset: 'USDT',
            time: BASE + 5_000,
          },
        ]);
      }
      if (call.path === '/fapi/v1/income' || call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
      return jsonResp({});
    });

    const tmp = tempPendingPath();
    try {
      const trader = new BinanceTrader({
        apiKey: 'k',
        apiSecret: 's',
        pendingFilePath: tmp.path,
        now: () => BASE + 30_000,
        fetchImpl,
        retryDelaysMs: [0, 0, 0],
      });
      const pos: BotOpenPosition = {
        tradeId: 'live_ARCUSDT_tp2021',
        mode: 'LIVE',
        symbol: 'ARCUSDT',
        side: 'LONG',
        openedAt: BASE,
        barOpenTime: BASE - HOUR,
        qty: 10,
        initialQty: 10,
        stepDecimals: 0,
        entrySignal: 1.0,
        fillPrice: 1.0,
        markPrice: 1.05,
        stopLoss: 0.9,
        takeProfit: 1.2,
        slPct: 0.1,
        tpPct: 0.2,
        atrMult: 3,
        rr: 2,
        leverage: 4,
        plannedRiskUsdt: 1.0,
        actualRiskUsdt: 1.0,
        marginUsdt: 2.5,
        unrealizedPnlUsdt: 0.5,
        unrealizedR: 0.5,
        slArmed: true,
        tpArmed: false,
        tpOrderType: 'MARKET',
        slAlgoId: '5001',
        decimals: 4,
        confidenceScore: 4,
        confidenceTier: 'HIGH',
      };

      const rec = await trader.reconcile([pos], false, BASE + 30_000);
      if (scenario === 'not_breached') {
        assert.equal(marketCloseCalls, 0, 'Must NOT market-close when price did not breach TP');
        assert.equal(rec.openPositions.length, 1);
        assert.equal(rec.closedTrades.length, 0);
        assert.equal(rec.errors.length, 1);
      } else if (scenario === 'breached_filled') {
        assert.equal(marketCloseCalls, 1);
        assert.ok(cancelCalls >= 2);
        assert.equal(rec.openPositions.length, 0);
        assert.equal(rec.closedTrades.length, 1);
        assert.equal(rec.closedTrades[0].exitReason, 'TAKE_PROFIT');
        assert.equal(rec.closedTrades[0].atrMult, 3);
        assert.equal(rec.closedTrades[0].rr, 2);
      } else {
        assert.equal(marketCloseCalls, 1);
        assert.equal(rec.closedTrades.length, 1);
        assert.equal(
          rec.closedTrades[0].exitReason,
          'STOP_LOSS',
          '-2022 with orderId=null must classify from fills instead of forcing TAKE_PROFIT',
        );
      }
    } finally {
      rmSync(tmp.dir, { recursive: true, force: true });
    }
  }
});

test('startupRecover reconciles offline-closed bot-pending entries, skips knownClosedTradeIds, and cancels stray orders', async () => {
  const barSec = Math.floor((BASE - HOUR) / 1000);
  const slId = buildCompactClientId('s', 'OFFUSDT', barSec);
  const tpId = buildCompactClientId('t', 'OFFUSDT', barSec);
  const entryId = buildCompactClientId('e', 'OFFUSDT', barSec);
  const canceledSymbols: string[] = [];
  const queriedAlgoClientIds: string[] = [];

  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '99', availableBalance: '99' }]);
    if (call.path === '/fapi/v1/leverageBracket') return jsonResp([]);
    if (call.path === '/fapi/v2/positionRisk') return jsonResp([]);
    if (call.method === 'GET' && call.path === '/fapi/v1/order') {
      if (call.params.get('symbol') === 'OFFUSDT' && call.params.get('origClientOrderId') === entryId) {
        return jsonResp({ orderId: 3301, status: 'FILLED', executedQty: '10', avgPrice: '1.0' });
      }
      return jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400);
    }
    if (call.method === 'DELETE') {
      canceledSymbols.push(call.params.get('symbol') ?? '');
      return jsonResp({});
    }
    if (call.path === '/fapi/v1/algoOrder') {
      const cid = call.params.get('clientAlgoId') ?? '';
      queriedAlgoClientIds.push(cid);
      if (cid === slId) return jsonResp({ algoId: 4401, actualOrderId: '3302' });
      return jsonResp({ code: -2013, msg: 'Not found' }, 400);
    }
    if (call.path === '/fapi/v1/userTrades') {
      return jsonResp([
        {
          id: 10,
          orderId: 3301,
          symbol: 'OFFUSDT',
          side: 'BUY',
          price: '1.0',
          qty: '10',
          realizedPnl: '0',
          commission: '0.005',
          commissionAsset: 'USDT',
          time: BASE + 100,
        },
        {
          id: 11,
          orderId: 3302,
          symbol: 'OFFUSDT',
          side: 'SELL',
          price: '0.9',
          qty: '10',
          realizedPnl: '-1.0',
          commission: '0.0045',
          commissionAsset: 'USDT',
          time: BASE + 120_000,
        },
      ]);
    }
    if (call.path === '/fapi/v1/income' || call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    writeFileSync(
      tmp.path,
      JSON.stringify({
        OFFUSDT: {
          tradeId: `live_OFFUSDT_${barSec}`,
          symbol: 'OFFUSDT',
          side: 'LONG',
          barOpenTime: BASE - HOUR,
          entryClientId: entryId,
          slClientId: slId,
          tpClientId: tpId,
          qty: 10,
          stepDecimals: 0,
          entrySignal: 1.0,
          stopLoss: 0.9,
          takeProfit: 1.2,
          slPct: 0.1,
          tpPct: 0.2,
          atrMult: 3,
          rr: 2,
          leverage: 4,
          tpOrderType: 'LIMIT',
          plannedRiskUsdt: 1.0,
          decimals: 4,
          confidenceScore: 4,
          confidenceTier: 'HIGH',
          createdAt: BASE,
        },
        DONEUSDT: {
          tradeId: `live_DONEUSDT_${barSec}`,
          symbol: 'DONEUSDT',
          side: 'LONG',
          barOpenTime: BASE - HOUR,
          entryClientId: buildCompactClientId('e', 'DONEUSDT', barSec),
          slClientId: buildCompactClientId('s', 'DONEUSDT', barSec),
          tpClientId: buildCompactClientId('t', 'DONEUSDT', barSec),
          qty: 5,
          stepDecimals: 0,
          entrySignal: 2.0,
          stopLoss: 1.8,
          takeProfit: 2.4,
          slPct: 0.1,
          tpPct: 0.2,
          leverage: 4,
          tpOrderType: 'LIMIT',
          plannedRiskUsdt: 1.0,
          decimals: 4,
          confidenceScore: 4,
          confidenceTier: 'HIGH',
          createdAt: BASE,
        },
      }),
      'utf8',
    );
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE + 300_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const rec = await trader.startupRecover([], BASE + 300_000, new Set([`live_DONEUSDT_${barSec}`]));
    assert.equal(rec.closedTrades.length, 1);
    assert.equal(rec.closedTrades[0].symbol, 'OFFUSDT');
    assert.equal(rec.closedTrades[0].exitReason, 'STOP_LOSS');
    assert.ok(
      canceledSymbols.includes('OFFUSDT'),
      'cancels lingering bracket orders on offline-closed pending',
    );
    assert.ok(!canceledSymbols.includes('DONEUSDT'), 'skips knownClosedTradeIds without touching orders');
    assert.ok(queriedAlgoClientIds.includes(slId), 'temporarily populates orderMeta for algo lookup');
    assert.equal(trader.hasPendingEntries(), false);
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('reconcileClosedTrade accumulates partial TP + external/liquidation fills up to initialQty, excludes later manual trade, and rounds funding boundary', async () => {
  const openedAt = Date.UTC(2026, 11, 20, 7, 0, 5);
  const eightAm = Date.UTC(2026, 11, 20, 8, 0, 0);
  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '95', availableBalance: '95' }]);
    if (call.path === '/fapi/v1/leverageBracket') return jsonResp([]);
    if (call.path === '/fapi/v2/positionRisk') return jsonResp([]);
    if (call.method === 'DELETE') return jsonResp({});
    if (call.path === '/fapi/v1/algoOrder') return jsonResp({ code: -2013, msg: 'Not found' }, 400);
    if (call.path === '/fapi/v1/userTrades') {
      return jsonResp([
        {
          id: 1,
          orderId: 500,
          symbol: 'PARTUSDT',
          side: 'BUY',
          price: '1.0',
          qty: '10',
          realizedPnl: '0',
          commission: '0.005',
          commissionAsset: 'USDT',
          time: openedAt + 200,
        },
        // Partial Limit TP fill (3 of 10)
        {
          id: 2,
          orderId: 601,
          symbol: 'PARTUSDT',
          side: 'SELL',
          price: '1.2',
          qty: '3',
          realizedPnl: '0.6',
          commission: '0.001',
          commissionAsset: 'USDT',
          time: openedAt + 30 * 60_000,
        },
        // External / liquidation fill closing remaining 7 of 10
        {
          id: 3,
          orderId: 777,
          symbol: 'PARTUSDT',
          side: 'SELL',
          price: '0.8',
          qty: '7',
          realizedPnl: '-1.4',
          commission: '0.003',
          commissionAsset: 'USDT',
          time: eightAm + 10_000,
        },
        // Unrelated later manual trade after bot closed (must NOT be absorbed!)
        {
          id: 4,
          orderId: 888,
          symbol: 'PARTUSDT',
          side: 'BUY',
          price: '0.82',
          qty: '50',
          realizedPnl: '0',
          commission: '0.05',
          commissionAsset: 'USDT',
          time: eightAm + 60_000,
        },
        {
          id: 5,
          orderId: 889,
          symbol: 'PARTUSDT',
          side: 'SELL',
          price: '0.95',
          qty: '50',
          realizedPnl: '6.5',
          commission: '0.05',
          commissionAsset: 'USDT',
          time: eightAm + 120_000,
        },
      ]);
    }
    if (call.path === '/fapi/v1/income') {
      // Stamped 1ms early at 07:59:59.999 -> Math.round maps to 08:00:00 (> openedAt 07:00:05).
      return jsonResp([
        { symbol: 'PARTUSDT', incomeType: 'FUNDING_FEE', income: '-0.05', asset: 'USDT', time: eightAm - 1 },
      ]);
    }
    if (call.path === '/fapi/v1/allForceOrders') {
      return jsonResp([
        { orderId: 777, symbol: 'PARTUSDT', autoCloseType: 'LIQUIDATION', time: eightAm + 10_000 },
      ]);
    }
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => eightAm + 180_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const pos: BotOpenPosition = {
      tradeId: 'live_PARTUSDT_part',
      mode: 'LIVE',
      symbol: 'PARTUSDT',
      side: 'LONG',
      openedAt,
      barOpenTime: openedAt - HOUR,
      qty: 10,
      initialQty: 10,
      stepDecimals: 0,
      entryOrderId: null,
      tpOrderId: '601',
      entrySignal: 1.0,
      fillPrice: 1.0,
      markPrice: 0.9,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 1.0,
      actualRiskUsdt: 1.0,
      marginUsdt: 2.5,
      unrealizedPnlUsdt: 0,
      unrealizedR: 0,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    };
    const rec = await trader.reconcile([pos], false, eightAm + 180_000);
    assert.equal(rec.closedTrades.length, 1);
    const closed = rec.closedTrades[0];
    assert.equal(closed.exitReason, 'LIQUIDATION');
    assert.equal(closed.time, eightAm + 10_000, 'closedAt stops at bot exit, excluding later manual trade');
    // Gross = +0.6 - 1.4 = -0.8; fees = -(0.005 + 0.001 + 0.003) = -0.009; funding = -0.05; net = -0.859 -> -0.86
    assert.equal(closed.netUsdt, -0.86);
    assert.equal(closed.fundingUsdt, -0.05, '07:59:59.999 funding rounds to 08:00:00 and is counted');
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('verifyAndProtectOpenPosition handles -4116 SL re-arm with time-derived nonce and syncs orderMeta', async () => {
  const seenSlClientIds: string[] = [];
  let slPosts = 0;
  let positionOpen = true;
  const queriedAlgoIds: string[] = [];

  const { fetchImpl } = makeMockFetch((call) => {
    if (call.path === '/fapi/v2/balance')
      return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '90' }]);
    if (call.path === '/fapi/v1/leverageBracket')
      return jsonResp([{ symbol: 'REARMUSDT', brackets: [{ initialLeverage: 5 }] }]);
    if (call.path === '/fapi/v2/positionRisk') {
      return jsonResp(
        positionOpen
          ? [
              {
                symbol: 'REARMUSDT',
                positionAmt: '10',
                entryPrice: '1.0',
                markPrice: '1.02',
                unRealizedProfit: '0.2',
                leverage: '4',
              },
            ]
          : [],
      );
    }
    if (call.path === '/fapi/v1/openOrders') {
      return jsonResp([
        {
          orderId: 8801,
          clientOrderId: buildCompactClientId('t', 'REARMUSDT', Math.floor((BASE - HOUR) / 1000)),
          side: 'SELL',
        },
      ]);
    }
    if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
    if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
      slPosts++;
      const cid = call.params.get('clientAlgoId')!;
      seenSlClientIds.push(cid);
      if (slPosts === 1) {
        return jsonResp({ code: -4116, msg: 'ClientOrderId is duplicated.' }, 400);
      }
      return jsonResp({ algoId: 9902, clientAlgoId: cid });
    }
    if (call.method === 'GET' && call.path === '/fapi/v1/algoOrder') {
      if (call.params.get('algoId')) queriedAlgoIds.push(call.params.get('algoId')!);
      if (call.params.get('algoId') === '9902') {
        return jsonResp({ algoId: 9902, actualOrderId: '9911' });
      }
      return jsonResp({ algoId: 1111, algoStatus: 'CANCELED' });
    }
    if (call.method === 'DELETE') return jsonResp({});
    if (call.path === '/fapi/v1/userTrades') {
      return jsonResp([
        {
          id: 1,
          orderId: 9911,
          symbol: 'REARMUSDT',
          side: 'SELL',
          price: '0.90',
          qty: '10',
          realizedPnl: '-1.0',
          commission: '0.005',
          commissionAsset: 'USDT',
          time: BASE + 90_000,
        },
      ]);
    }
    if (call.path === '/fapi/v1/income' || call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
    return jsonResp({});
  });

  const tmp = tempPendingPath();
  try {
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp.path,
      now: () => BASE + 30_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const pos: BotOpenPosition = {
      tradeId: 'live_REARMUSDT_rearm',
      mode: 'LIVE',
      symbol: 'REARMUSDT',
      side: 'LONG',
      openedAt: BASE,
      barOpenTime: BASE - HOUR,
      qty: 10,
      initialQty: 10,
      stepDecimals: 0,
      entrySignal: 1.0,
      fillPrice: 1.0,
      markPrice: 1.02,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 1.0,
      actualRiskUsdt: 1.0,
      marginUsdt: 2.5,
      unrealizedPnlUsdt: 0.2,
      unrealizedR: 0.2,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      slAlgoId: '1111',
      tpOrderId: null,
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    };

    const rearmed = await trader.reconcile([pos], false, BASE + 30_000);
    assert.equal(rearmed.lockReason, null, '-4116 on canceled prior SL re-arms cleanly without locking');
    assert.equal(rearmed.openPositions.length, 1);
    assert.equal(rearmed.openPositions[0].slArmed, true);
    assert.equal(rearmed.openPositions[0].slAlgoId, '9902');
    assert.equal(
      rearmed.openPositions[0].tpOrderId,
      '8801',
      'backfills missing LIMIT tpOrderId from openOrders',
    );
    assert.equal(seenSlClientIds.length, 2);
    assert.notEqual(seenSlClientIds[0], seenSlClientIds[1], 'switches clientAlgoId via time-derived nonce');
    assert.match(seenSlClientIds[1], /^b3s_[a-z0-9]+_REARMU_[a-f0-9]{4}$/);

    // Subsequent close uses synced orderMeta.slAlgoId = 9902 (not stale 1111).
    positionOpen = false;
    const closed = await trader.reconcile(rearmed.openPositions, false, BASE + 95_000);
    assert.equal(closed.closedTrades.length, 1);
    assert.equal(closed.closedTrades[0].exitReason, 'STOP_LOSS');
    assert.ok(queriedAlgoIds.includes('9902'));
  } finally {
    rmSync(tmp.dir, { recursive: true, force: true });
  }
});

test('PR 1: startupRecover -2015 fail-fast, safe orphan algo-SL preservation, -2022 sameSide retry, and manual SL/TP sync', async () => {
  // 1. startupRecover catches -2015 on initial fetch without calling leverageBracket, returning degradedOutage + authHardLock.
  const authTmp = tempPendingPath();
  try {
    let bracketCalled = false;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v1/leverageBracket') {
        bracketCalled = true;
        return jsonResp([]);
      }
      if (call.path === '/fapi/v2/balance' || call.path === '/fapi/v2/positionRisk') {
        return jsonResp({ code: -2015, msg: 'Invalid API-key, IP, or permissions for action' }, 401);
      }
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: authTmp.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const rec = await trader.startupRecover([], BASE);
    assert.equal(bracketCalled, false, 'fails fast before firing leverageBracket');
    assert.equal(rec.degradedOutage, true);
    assert.equal(rec.authHardLock, true);
    assert.match(rec.lockReason ?? '', /-2015/);
  } finally {
    rmSync(authTmp.dir, { recursive: true, force: true });
  }

  // 2. Unrecoverable orphan (SL armed, TP missing + recompute null) with failing market close preserves algo SL & retries on reconcile!
  const orphanTmp = tempPendingPath();
  try {
    let marketCloseFail = true;
    const deletedPaths: string[] = [];
    const barOpenSec = Math.floor((BASE - HOUR) / 1000);
    const slCid = buildCompactClientId('s', 'ORPHUSDT', barOpenSec);
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '100' }]);
      if (call.path === '/fapi/v1/leverageBracket')
        return jsonResp([{ symbol: 'ORPHUSDT', brackets: [{ initialLeverage: 10 }] }]);
      if (call.path === '/fapi/v2/positionRisk') {
        return jsonResp([
          {
            symbol: 'ORPHUSDT',
            positionAmt: '10',
            entryPrice: '1.0',
            markPrice: '0.98',
            unRealizedProfit: '-0.2',
            leverage: '4',
          },
        ]);
      }
      if (call.path === '/fapi/v1/openAlgoOrders') {
        return jsonResp([
          { algoId: 7001, clientAlgoId: slCid, orderType: 'STOP_MARKET', side: 'SELL', triggerPrice: '0.9' },
        ]);
      }
      if (call.path === '/fapi/v1/openOrders') return jsonResp([]);
      if (call.path === '/fapi/v1/allOrders') return jsonResp([]);
      if (call.method === 'DELETE') {
        deletedPaths.push(call.path);
        return jsonResp({ code: 200 });
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/order' && call.params.get('type') === 'MARKET') {
        if (marketCloseFail) return jsonResp({ code: -1001, msg: 'Disconnected' }, 500);
        return jsonResp({ orderId: 8001, status: 'FILLED', executedQty: '10', avgPrice: '0.98' });
      }
      if (call.path === '/fapi/v1/userTrades') {
        return jsonResp([
          {
            id: 1,
            orderId: 8001,
            symbol: 'ORPHUSDT',
            side: 'SELL',
            price: '0.98',
            qty: '10',
            realizedPnl: '-0.2',
            commission: '0.004',
            commissionAsset: 'USDT',
            time: BASE + 30_000,
          },
        ]);
      }
      if (call.path === '/fapi/v1/income' || call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: orphanTmp.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
      recomputeOrphanLevels: async () => null,
    });
    const boot = await trader.startupRecover([], BASE);
    assert.equal(boot.openPositions.length, 1, 'failed Step 2 orphan must remain in openPositions');
    assert.equal(boot.openPositions[0].slArmed, false);
    assert.equal(boot.openPositions[0].tpArmed, false);
    assert.ok(
      deletedPaths.includes('/fapi/v1/allOpenOrders'),
      'cancels regular open orders before market close',
    );
    assert.ok(
      !deletedPaths.includes('/fapi/v1/algoOpenOrders'),
      'must NOT cancel live SL algo order when emergency market close fails',
    );
    assert.match(boot.lockReason ?? '', /failed/i);

    // Next reconcile retries closing via verifyAndProtectOpenPosition's early stopLoss<=0||takeProfit<=0 branch!
    marketCloseFail = false;
    const healed = await trader.reconcile(boot.openPositions, true, BASE + 30_000);
    assert.equal(healed.openPositions.length, 0);
    assert.equal(healed.closedTrades.length, 1);
    assert.equal(healed.closedTrades[0].exitReason, 'EMERGENCY_CLOSE');
    assert.ok(
      deletedPaths.includes('/fapi/v1/algoOpenOrders'),
      'cancels algo orders only after emergency close succeeds',
    );
  } finally {
    rmSync(orphanTmp.dir, { recursive: true, force: true });
  }

  // 3. emergencyMarketClose -2022 retry honors sameSide (does NOT cancel orders on flipped manual position) + manual SL/TP sync.
  const syncTmp = tempPendingPath();
  try {
    let deleteAllCount = 0;
    let openAlgoRows: Record<string, unknown>[] = [
      { algoId: 5555, clientAlgoId: 'manual_sl', orderType: 'STOP_MARKET', side: 'SELL' },
    ];
    let openOrderRows: Record<string, unknown>[] = [
      { orderId: 6666, clientOrderId: 'manual_tp_limit', side: 'SELL', reduceOnly: true, origQty: '10' },
    ];
    let riskAmt = '10';
    let postedTpCount = 0;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '100' }]);
      if (call.path === '/fapi/v1/leverageBracket')
        return jsonResp([{ symbol: 'SYNCUSDT', brackets: [{ initialLeverage: 10 }] }]);
      if (call.path === '/fapi/v2/positionRisk') {
        return jsonResp([
          {
            symbol: 'SYNCUSDT',
            positionAmt: riskAmt,
            entryPrice: '1.0',
            markPrice: '1.02',
            unRealizedProfit: '0.2',
            leverage: '4',
          },
        ]);
      }
      if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp(openAlgoRows);
      if (call.path === '/fapi/v1/openOrders') return jsonResp(openOrderRows);
      if (call.method === 'DELETE' && call.path === '/fapi/v1/allOpenOrders') {
        deleteAllCount++;
        return jsonResp({ code: 200 });
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/order' && call.params.get('type') === 'MARKET') {
        return jsonResp({ code: -2022, msg: 'ReduceOnly Order is rejected.' }, 400);
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
        postedTpCount++;
        return jsonResp({ algoId: 7777 });
      }
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: syncTmp.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const pos: BotOpenPosition = {
      tradeId: 'live_SYNCUSDT_1',
      mode: 'LIVE',
      symbol: 'SYNCUSDT',
      side: 'LONG',
      openedAt: BASE - HOUR,
      barOpenTime: BASE - 2 * HOUR,
      qty: 10,
      initialQty: 10,
      stepDecimals: 0,
      entrySignal: 1,
      fillPrice: 1,
      markPrice: 1.02,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 1,
      actualRiskUsdt: 1,
      marginUsdt: 2.5,
      unrealizedPnlUsdt: 0.2,
      unrealizedR: 0.2,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'MARKET',
      slAlgoId: '1111',
      tpOrderId: null,
      tpAlgoId: '2222',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    };

    // Manual SL replacement refreshes slAlgoId; manual LIMIT TP flips MARKET -> LIMIT without posting duplicate TP!
    const synced = await trader.reconcile([pos], false, BASE + 10_000);
    assert.equal(synced.openPositions[0].slAlgoId, '5555', 'refreshes replaced SL algoId');
    assert.equal(synced.openPositions[0].tpOrderType, 'LIMIT', 'flips MARKET -> LIMIT on manual LIMIT TP');
    assert.equal(synced.openPositions[0].tpOrderId, '6666');
    assert.equal(synced.openPositions[0].tpAlgoId, null);
    assert.equal(postedTpCount, 0, 'does not post duplicate TP over manual LIMIT TP');

    // Partial non-full LIMIT order (origQty < 95% liveQty) is ignored so bot re-arms TP.
    openOrderRows = [
      { orderId: 6667, clientOrderId: 'partial_exit', side: 'SELL', reduceOnly: true, origQty: '2' },
    ];
    const rearmedTp = await trader.reconcile([pos], false, BASE + 20_000);
    assert.equal(rearmedTp.openPositions[0].tpArmed, true);
    assert.equal(postedTpCount, 1, 'ignores partial order and arms full TP');

    // emergencyMarketClose on flipped position (exitSide=SELL but rawAmt=-10) must NOT cancel orders!
    riskAmt = '-10';
    const flipped = await trader['emergencyMarketClose']('SYNCUSDT', 'SELL', 10, 0);
    assert.equal(flipped.closed, false);
    assert.equal(deleteAllCount, 0, 'sameSide guard prevents cancelling flipped manual position orders');
  } finally {
    rmSync(syncTmp.dir, { recursive: true, force: true });
  }
});

test('v0.7.7 PR 1: -2022 fetch errors preserve SL, closePositionManual protects SL/flipped positions, and 503 fill lookups preserve hard locks', async () => {
  // 1. emergencyMarketClose & armTakeProfit on -2022 when fetchSymbolPosition throws must NEVER treat position as flat or cancel SL.
  const errTmp = tempPendingPath();
  try {
    let deleteCount = 0;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v1/leverageBracket')
        return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 10 }] }]);
      if (call.path === '/fapi/v2/positionRisk') {
        const err = new Error('The operation was aborted due to timeout');
        err.name = 'TimeoutError';
        throw err;
      }
      if (call.method === 'DELETE') {
        deleteCount++;
        return jsonResp({ code: 200 });
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/order') {
        return jsonResp({ code: -2022, msg: 'ReduceOnly Order is rejected.' }, 400);
      }
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: errTmp.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });

    const em = await trader['emergencyMarketClose']('1000000MOGUSDT', 'SELL', 10, 1);
    assert.equal(em.closed, false, 'timeout during -2022 positionRisk verify must never return closed=true');
    assert.equal(deleteCount, 0);

    const openPos: BotOpenPosition = {
      tradeId: 'live_1000000MOGUSDT_1',
      mode: 'LIVE',
      symbol: '1000000MOGUSDT',
      side: 'LONG',
      openedAt: BASE,
      barOpenTime: BASE - HOUR,
      qty: 10,
      initialQty: 10,
      stepDecimals: 1,
      entrySignal: 1,
      fillPrice: 1,
      markPrice: 1,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 1,
      actualRiskUsdt: 1,
      marginUsdt: 2.5,
      unrealizedPnlUsdt: 0,
      unrealizedR: 0,
      slArmed: true,
      tpArmed: false,
      tpOrderType: 'LIMIT',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    };
    const tpRes = await trader['armTakeProfit'](openPos, 'b3t_1', 'SELL', 1, BASE);
    assert.equal(
      tpRes.kind,
      'PENDING_RETRY',
      'timeout during TP -2022 verify must fall back to PENDING_RETRY',
    );
    assert.equal(deleteCount, 0, 'must NOT delete live SL when TP -2022 verify fails');
  } finally {
    rmSync(errTmp.dir, { recursive: true, force: true });
  }

  // 2. closePositionManual checks positionRisk + sameSide first, keeps algo SL intact on close failure, and verifies -2022.
  const manTmp = tempPendingPath();
  try {
    let scenario: 'FAIL_CLOSE' | 'FLIPPED' | 'ERR_2022_RETRY' | 'ERR_2022_TIMEOUT' = 'FAIL_CLOSE';
    const orderSeq: string[] = [];
    let marketAttempts = 0;
    let riskCalls = 0;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/positionRisk') {
        riskCalls++;
        if (scenario === 'ERR_2022_TIMEOUT' && riskCalls >= 2) {
          const err = new Error('timeout');
          err.name = 'TimeoutError';
          throw err;
        }
        const amt = scenario === 'FLIPPED' ? '-10' : '10';
        return jsonResp([
          { symbol: 'MANUSDT', positionAmt: amt, entryPrice: '1', markPrice: '1.05', leverage: '4' },
        ]);
      }
      if (call.method === 'DELETE') {
        orderSeq.push(`DELETE:${call.path}`);
        return jsonResp({ code: 200 });
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/order' && call.params.get('type') === 'MARKET') {
        marketAttempts++;
        orderSeq.push('POST:MARKET');
        if (scenario === 'FAIL_CLOSE') return jsonResp({ code: -1001, msg: 'Disconnected' }, 500);
        if (scenario === 'ERR_2022_TIMEOUT')
          return jsonResp({ code: -2022, msg: 'ReduceOnly rejected' }, 400);
        if (scenario === 'ERR_2022_RETRY' && marketAttempts === 1) {
          return jsonResp({ code: -2022, msg: 'ReduceOnly rejected' }, 400);
        }
        return jsonResp({ orderId: 9100, status: 'FILLED', executedQty: '10', avgPrice: '1.05' });
      }
      if (call.path === '/fapi/v1/userTrades') {
        return jsonResp([
          {
            id: 1,
            orderId: 9100,
            symbol: 'MANUSDT',
            side: 'SELL',
            price: '1.05',
            qty: '10',
            realizedPnl: '0.5',
            commission: '0.004',
            commissionAsset: 'USDT',
            time: BASE + 5_000,
          },
        ]);
      }
      if (call.path === '/fapi/v1/income' || call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: manTmp.path,
      now: () => BASE + 5_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const pos: BotOpenPosition = {
      tradeId: 'live_MANUSDT_1',
      mode: 'LIVE',
      symbol: 'MANUSDT',
      side: 'LONG',
      openedAt: BASE,
      barOpenTime: BASE - HOUR,
      qty: 10,
      initialQty: 10,
      stepDecimals: 0,
      entrySignal: 1,
      fillPrice: 1,
      markPrice: 1.05,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 1,
      actualRiskUsdt: 1,
      marginUsdt: 2.5,
      unrealizedPnlUsdt: 0.5,
      unrealizedR: 0.5,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    };

    // Failing MARKET close keeps algo SL intact (never calls DELETE /fapi/v1/algoOpenOrders).
    await assert.rejects(() => trader.closePositionManual(pos, BASE + 5_000));
    assert.deepEqual(orderSeq, ['DELETE:/fapi/v1/allOpenOrders', 'POST:MARKET']);

    // -2022 followed by positionRisk timeout must throw (never swallow as closed).
    scenario = 'ERR_2022_TIMEOUT';
    riskCalls = 0;
    await assert.rejects(() => trader.closePositionManual(pos, BASE + 5_000));

    // -2022 with sameSide still open cancels regular orders and retries MARKET, then deletes algo orders AFTER close!
    scenario = 'ERR_2022_RETRY';
    orderSeq.length = 0;
    marketAttempts = 0;
    riskCalls = 0;
    const closedRetry = await trader.closePositionManual(pos, BASE + 5_000);
    assert.equal(closedRetry?.exitReason, 'MANUAL_CLOSE');
    assert.equal(orderSeq[orderSeq.length - 1], 'DELETE:/fapi/v1/algoOpenOrders');
    assert.equal(marketAttempts, 2);

    // Flipped manual position (!sameSide): cancels ZERO orders on Binance and settles cleanly.
    scenario = 'FLIPPED';
    orderSeq.length = 0;
    const closedFlipped = await trader.closePositionManual(pos, BASE + 5_000);
    assert.ok(closedFlipped !== null);
    assert.deepEqual(orderSeq, [], 'flipped manual position orders must never be cancelled');
  } finally {
    rmSync(manTmp.dir, { recursive: true, force: true });
  }

  // 3. 3x SL failure + emergency close + 503 during reconcileClosedTrade STILL returns LOCK and keeps bot-pending.json!
  const slTmp = tempPendingPath();
  try {
    let failUserTrades = true;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '100' }]);
      if (call.path === '/fapi/v1/leverageBracket')
        return jsonResp([{ symbol: '1000000MOGUSDT', brackets: [{ initialLeverage: 10 }] }]);
      if (call.path === '/fapi/v2/positionRisk') {
        return jsonResp([
          { symbol: '1000000MOGUSDT', positionAmt: '0', marginType: 'isolated', leverage: '4' },
        ]);
      }
      if (call.path === '/fapi/v1/openOrders' || call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
      if (call.method === 'GET' && call.path === '/fapi/v1/order') {
        return failUserTrades
          ? jsonResp({ code: -2013, msg: 'Order does not exist.' }, 400)
          : jsonResp({ orderId: 9200, status: 'FILLED', executedQty: '10', avgPrice: '1.0' });
      }
      if (
        call.method === 'POST' &&
        call.path === '/fapi/v1/order' &&
        call.params.get('timeInForce') === 'FOK'
      ) {
        return jsonResp({ orderId: 9200, status: 'FILLED', executedQty: '10', avgPrice: '1.0' });
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
        return jsonResp({ code: -1001, msg: 'Service unavailable' }, 503);
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/order' && call.params.get('type') === 'MARKET') {
        return jsonResp({ orderId: 9201, status: 'FILLED', executedQty: '10', avgPrice: '0.99' });
      }
      if (call.method === 'DELETE') return jsonResp({ code: 200 });
      if (call.path === '/fapi/v1/userTrades') {
        if (failUserTrades) return jsonResp({ code: -1001, msg: '503' }, 503);
        return jsonResp([
          {
            id: 2,
            orderId: 9201,
            symbol: '1000000MOGUSDT',
            side: 'SELL',
            price: '0.99',
            qty: '10',
            realizedPnl: '-0.1',
            commission: '0.004',
            commissionAsset: 'USDT',
            time: BASE + 4_000,
          },
        ]);
      }
      if (call.path === '/fapi/v1/income' || call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: slTmp.path,
      now: () => BASE + 3_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const openRes = await trader.openPosition({
      candidate: makeCandidate(),
      qty: 10,
      stepDecimals: 1,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1.0,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE + 3_000,
    });
    assert.equal(openRes.ok, false);
    if (!openRes.ok) {
      assert.equal(
        openRes.kind,
        'LOCK',
        'reconcileClosedTrade 503 must NEVER bypass 3x SL failure hard lock',
      );
      assert.equal(openRes.closedTrade, undefined);
    }
    assert.equal(
      trader.hasPendingEntries(),
      true,
      'keeps bot-pending.json so reconcile settles the trade once 503 clears',
    );

    // Once 503 clears, reconcile replays bot-pending.json and settles exact closed trade!
    failUserTrades = false;
    const settled = await trader.reconcile([], true, BASE + 33_000);
    assert.equal(settled.closedTrades.length, 1);
    assert.equal(trader.hasPendingEntries(), false);
  } finally {
    rmSync(slTmp.dir, { recursive: true, force: true });
  }

  // 4. startupRecover isolates Step 2 fill-lookup 503 (fallback trade + lock preserved) and Step 3 503 on another symbol!
  const isoTmp = tempPendingPath();
  try {
    const barSec = Math.floor((BASE - HOUR) / 1000);
    const slCid = buildCompactClientId('s', 'ORPH1USDT', barSec);
    const savedPos: BotOpenPosition = {
      tradeId: 'live_KEEPUSDT_1',
      mode: 'LIVE',
      symbol: 'KEEPUSDT',
      side: 'LONG',
      openedAt: BASE - HOUR,
      barOpenTime: BASE - 2 * HOUR,
      qty: 10,
      initialQty: 10,
      stepDecimals: 0,
      entrySignal: 1,
      fillPrice: 1,
      markPrice: 1.01,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 1,
      actualRiskUsdt: 1,
      marginUsdt: 2.5,
      unrealizedPnlUsdt: 0.1,
      unrealizedR: 0.1,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    };
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '97.5' }]);
      if (call.path === '/fapi/v1/leverageBracket')
        return jsonResp([
          { symbol: 'ORPH1USDT', brackets: [{ initialLeverage: 10 }] },
          { symbol: 'KEEPUSDT', brackets: [{ initialLeverage: 10 }] },
        ]);
      if (call.path === '/fapi/v2/positionRisk') {
        return jsonResp([
          { symbol: 'ORPH1USDT', positionAmt: '10', entryPrice: '1', markPrice: '0.96', leverage: '4' },
          { symbol: 'KEEPUSDT', positionAmt: '10', entryPrice: '1', markPrice: '1.01', leverage: '4' },
        ]);
      }
      if (call.path === '/fapi/v1/openAlgoOrders') {
        if (call.params.get('symbol') === 'ORPH1USDT') {
          return jsonResp([
            { algoId: 1, clientAlgoId: slCid, orderType: 'STOP_MARKET', side: 'SELL', triggerPrice: '0.9' },
          ]);
        }
        return jsonResp({ code: -1001, msg: '503 on KEEPUSDT' }, 503);
      }
      if (call.path === '/fapi/v1/openOrders' || call.path === '/fapi/v1/allOrders') return jsonResp([]);
      if (call.method === 'DELETE') return jsonResp({ code: 200 });
      if (call.method === 'POST' && call.path === '/fapi/v1/order' && call.params.get('type') === 'MARKET') {
        return jsonResp({ orderId: 9300, status: 'FILLED', executedQty: '10', avgPrice: '0.96' });
      }
      if (call.path === '/fapi/v1/userTrades') return jsonResp({ code: -1001, msg: '503' }, 503);
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: isoTmp.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
      recomputeOrphanLevels: async () => null,
    });
    const rec = await trader.startupRecover([savedPos], BASE);
    assert.equal(
      rec.degradedOutage,
      false,
      'non-pending Step 3 failure must not block liveLedger.open updates',
    );
    assert.equal(rec.recoveryIncomplete, true, 'Step 3 failure marks recoveryIncomplete so boot stays gated');
    assert.match(rec.lockReason ?? '', /ORPH1USDT/);
    assert.equal(rec.closedTrades.length, 1, 'fallback closed trade preserved even when userTrades 503s');
    assert.equal(rec.closedTrades[0].exitReason, 'EMERGENCY_CLOSE');
    assert.equal(rec.closedTrades[0].exitWon, false, 'EMERGENCY_CLOSE fallback keeps exitWon=false');
    assert.equal(rec.openPositions.length, 1, 'KEEPUSDT survives its transient Step 3 503');
    assert.equal(rec.openPositions[0].symbol, 'KEEPUSDT');
  } finally {
    rmSync(isoTmp.dir, { recursive: true, force: true });
  }
});

test('PR1 follow-up: reconcile per-symbol isolation, live-clock userTrades endTime, LIMIT FILLED 503, and deferred verify close', async () => {
  // 1. Normal reconcile() isolates per-symbol 503 so SymA lock/close survives and SymC still arms SL.
  const tmp1 = tempPendingPath();
  try {
    const baseOpen = (symbol: string, slArmed: boolean): BotOpenPosition => ({
      tradeId: `${symbol}-t1`,
      mode: 'LIVE',
      symbol,
      side: 'LONG',
      openedAt: BASE - HOUR,
      barOpenTime: BASE - 2 * HOUR,
      qty: 10,
      initialQty: 10,
      stepDecimals: 0,
      entrySignal: 1,
      fillPrice: 1,
      markPrice: 1.02,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 1,
      actualRiskUsdt: 1,
      marginUsdt: 2.5,
      unrealizedPnlUsdt: 0.2,
      unrealizedR: 0.2,
      slArmed,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    });
    const slCidC = buildCompactClientId('s', 'SYMCUSDT', Math.floor((BASE - 2 * HOUR) / 1000));
    const { fetchImpl, calls } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '92.5' }]);
      if (call.path === '/fapi/v1/leverageBracket')
        return jsonResp([
          { symbol: 'SYMAUSDT', brackets: [{ initialLeverage: 10 }] },
          { symbol: 'SYMBUSDT', brackets: [{ initialLeverage: 10 }] },
          { symbol: 'SYMCUSDT', brackets: [{ initialLeverage: 10 }] },
        ]);
      if (call.path === '/fapi/v2/positionRisk') {
        return jsonResp([
          // SymA flipped to SHORT -> triggers hard lock!
          { symbol: 'SYMAUSDT', positionAmt: '-10', entryPrice: '1', markPrice: '1.01', leverage: '4' },
          // SymB open -> will throw 503 on openOrders
          { symbol: 'SYMBUSDT', positionAmt: '10', entryPrice: '1', markPrice: '1.02', leverage: '4' },
          // SymC open with missing SL -> must still arm SL despite SymB 503!
          { symbol: 'SYMCUSDT', positionAmt: '10', entryPrice: '1', markPrice: '1.02', leverage: '4' },
        ]);
      }
      if (call.path === '/fapi/v1/openOrders') {
        if (call.params.get('symbol') === 'SYMBUSDT') return jsonResp({ code: -1001, msg: '503' }, 503);
        return jsonResp([{ orderId: 101, side: 'SELL', reduceOnly: true, origQty: '10', price: '1.2' }]);
      }
      if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
      if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
        return jsonResp({ algoId: 777, clientAlgoId: slCidC });
      }
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp1.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const rec = await trader.reconcile(
      [baseOpen('SYMAUSDT', true), baseOpen('SYMBUSDT', true), baseOpen('SYMCUSDT', false)],
      false,
      BASE,
    );
    assert.equal(rec.degradedOutage, false);
    assert.match(rec.lockReason ?? '', /flipped on SYMAUSDT/);
    assert.ok(rec.errors.some((e) => e.symbol === 'SYMBUSDT'));
    assert.equal(
      rec.openPositions.find((p) => p.symbol === 'SYMCUSDT')?.slArmed,
      true,
      'SymC still gets SL armed even after SymB threw 503',
    );
    assert.ok(calls.some((c) => c.method === 'POST' && c.path === '/fapi/v1/algoOrder'));
  } finally {
    rmSync(tmp1.dir, { recursive: true, force: true });
  }

  // 2. reconcileClosedTrade refreshes userTrades endTime on a live advancing clock while keeping closedAt + 30s on income/forceOrders.
  const tmp2 = tempPendingPath();
  try {
    let clock = BASE;
    let userTradesEndTime = 0;
    let incomeEndTime = 0;
    let forceEndTime = 0;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/positionRisk') {
        return jsonResp([
          { symbol: 'CLKUSDT', positionAmt: '10', entryPrice: '1.0', markPrice: '1.05', leverage: '4' },
        ]);
      }
      if (call.method === 'DELETE') return jsonResp({ code: 200 });
      if (call.method === 'POST' && call.path === '/fapi/v1/order' && call.params.get('type') === 'MARKET') {
        clock = BASE + 4_200; // simulate 4.2s RTT before fill completes
        return jsonResp({ orderId: 8801, status: 'FILLED', executedQty: '10', avgPrice: '1.05' });
      }
      if (call.path === '/fapi/v1/userTrades') {
        userTradesEndTime = Number(call.params.get('endTime'));
        const fillTime = BASE + 4_100;
        const rows = [
          {
            id: 1,
            orderId: 8800,
            side: 'BUY',
            price: '1.00',
            qty: '10',
            realizedPnl: '0',
            commission: '0.005',
            commissionAsset: 'USDT',
            time: BASE - 10_000,
          },
          {
            id: 2,
            orderId: 8801,
            side: 'SELL',
            price: '1.05',
            qty: '10',
            realizedPnl: '0.50',
            commission: '0.005',
            commissionAsset: 'USDT',
            time: fillTime,
          },
        ].filter((r) => r.time <= userTradesEndTime);
        return jsonResp(rows);
      }
      if (call.path === '/fapi/v1/income') {
        incomeEndTime = Number(call.params.get('endTime'));
        return jsonResp([]);
      }
      if (call.path === '/fapi/v1/allForceOrders') {
        forceEndTime = Number(call.params.get('endTime'));
        return jsonResp([]);
      }
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp2.path,
      now: () => clock,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const pos: BotOpenPosition = {
      tradeId: 'CLKUSDT-1',
      mode: 'LIVE',
      symbol: 'CLKUSDT',
      side: 'LONG',
      openedAt: BASE - 10_000,
      barOpenTime: BASE - HOUR,
      qty: 10,
      initialQty: 10,
      stepDecimals: 0,
      entryOrderId: '8800',
      entrySignal: 1,
      fillPrice: 1,
      markPrice: 1.01,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 1,
      actualRiskUsdt: 1,
      marginUsdt: 2.5,
      unrealizedPnlUsdt: 0.1,
      unrealizedR: 0.1,
      slArmed: true,
      tpArmed: true,
      tpOrderType: 'LIMIT',
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH',
    };
    const closed = await trader.closePositionManual(pos, BASE);
    assert.ok(closed);
    assert.ok(userTradesEndTime >= BASE + 4_200, 'userTrades endTime advances past pre-order now');
    assert.equal(closed.exitPrice, 1.05, 'live closing fill was not truncated');
    assert.equal(closed.feeUsdt, -0.01);
    assert.equal(incomeEndTime, BASE + 4_100 + 30_000, 'income preserves 30s funding jitter window');
    assert.equal(forceEndTime, BASE + 4_100 + 30_000, 'forceOrders preserves 30s window around closedAt');
  } finally {
    rmSync(tmp2.dir, { recursive: true, force: true });
  }

  // 3. armTakeProfit() immediate LIMIT status==='FILLED' + userTrades 503 defers cleanly without retrying LIMIT or dropping bot-pending.json,
  //    and Step 1 preserves tpOrderId in orderMeta across a second 503.
  const tmp3 = tempPendingPath();
  try {
    let entryPlaced = false;
    let limitPosts = 0;
    let userTrades503 = true;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v1/leverageBracket')
        return jsonResp([{ symbol: 'TPFILLUSDT', brackets: [{ initialLeverage: 10 }] }]);
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '100' }]);
      if (call.path === '/fapi/v2/positionRisk') return jsonResp([]);
      if (call.path === '/fapi/v1/openOrders' || call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
      if (call.method === 'POST' && call.path === '/fapi/v1/marginType') return jsonResp({ code: 200 });
      if (call.method === 'POST' && call.path === '/fapi/v1/leverage') return jsonResp({ leverage: 4 });
      if (call.method === 'POST' && call.path === '/fapi/v1/order') {
        if (call.params.get('timeInForce') === 'FOK') {
          entryPlaced = true;
          return jsonResp({ orderId: 9101, status: 'FILLED', executedQty: '10', avgPrice: '1.0' });
        }
        if (call.params.get('type') === 'LIMIT') {
          limitPosts++;
          return jsonResp({ orderId: 9102, status: 'FILLED', executedQty: '10', avgPrice: '1.10' });
        }
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/algoOrder') {
        return jsonResp({ algoId: 9103, clientAlgoId: call.params.get('clientAlgoId') });
      }
      if (call.method === 'DELETE') return jsonResp({ code: 200 });
      if (call.method === 'GET' && call.path === '/fapi/v1/order') {
        if (!entryPlaced) return jsonResp({ code: -2013, msg: 'Order does not exist' }, 400);
        return jsonResp({ orderId: 9101, status: 'FILLED', executedQty: '10', avgPrice: '1.0' });
      }
      if (call.path === '/fapi/v1/userTrades') {
        if (userTrades503) return jsonResp({ code: -1001, msg: '503' }, 503);
        return jsonResp([
          {
            id: 1,
            orderId: 9101,
            side: 'BUY',
            price: '1.0',
            qty: '10',
            realizedPnl: '0',
            commission: '0.005',
            commissionAsset: 'USDT',
            time: BASE,
          },
          {
            id: 2,
            orderId: 9102,
            side: 'SELL',
            price: '1.10',
            qty: '10',
            realizedPnl: '1.0',
            commission: '0.002',
            commissionAsset: 'USDT',
            time: BASE + 1_000,
          },
        ]);
      }
      if (call.path === '/fapi/v1/income' || call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp3.path,
      now: () => BASE + 2_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const openRes = await trader.openPosition({
      candidate: makeCandidate({ symbol: 'TPFILLUSDT', side: 'LONG' }),
      qty: 10,
      stepDecimals: 0,
      leverage: 4,
      tpOrderType: 'LIMIT',
      plannedRiskUsdt: 1,
      lotRules: LOT_RULES,
      limitPrice: 1.01,
      now: BASE,
    });
    assert.equal(openRes.ok, false);
    assert.equal(openRes.kind, 'IMMEDIATE_SL');
    assert.equal(openRes.closedTrade, undefined);
    assert.equal(limitPosts, 1, 'must NOT retry LIMIT TP after status===FILLED + userTrades 503');
    assert.equal(trader.hasPendingEntries(), true, 'bot-pending.json kept for deferred settle');

    // Step 1 hits a second 503 -> must preserve tpOrderId=9102 in orderMeta instead of wiping in finally!
    const retry1 = await trader.startupRecover([], BASE + 30_000);
    assert.equal(retry1.degradedOutage, false);
    assert.equal(retry1.recoveryIncomplete, true);
    assert.equal(trader.hasPendingEntries(), true);

    // Step 1 heals -> matches exact tpOrderId=9102 (inner-bracket price 1.10 proves order-ID attribution!) and removes bot-pending.json!
    userTrades503 = false;
    const retry2 = await trader.startupRecover([], BASE + 60_000);
    assert.equal(retry2.degradedOutage, false);
    assert.equal(retry2.recoveryIncomplete, false);
    assert.equal(retry2.closedTrades.length, 1);
    assert.equal(retry2.closedTrades[0].exitReason, 'TAKE_PROFIT');
    assert.equal(trader.hasPendingEntries(), false);
  } finally {
    rmSync(tmp3.dir, { recursive: true, force: true });
  }
});

test('Audit follow-up: nonce-preserving orderMeta, normal reconcile deferredClose/flat-503/-2015, empty-meta LIMIT FILLED, and manual close regCancelOk', async () => {
  const makeOpen = (symbol: string, overrides: Partial<BotOpenPosition> = {}): BotOpenPosition => ({
    tradeId: `${symbol}-t1`,
    mode: 'LIVE',
    symbol,
    side: 'LONG',
    openedAt: BASE - HOUR,
    barOpenTime: BASE - 2 * HOUR,
    qty: 10,
    initialQty: 10,
    stepDecimals: 0,
    entryOrderId: '7001',
    entrySignal: 1,
    fillPrice: 1,
    markPrice: 1.02,
    stopLoss: 0.9,
    takeProfit: 1.2,
    slPct: 0.1,
    tpPct: 0.2,
    leverage: 4,
    plannedRiskUsdt: 1,
    actualRiskUsdt: 1,
    marginUsdt: 2.5,
    unrealizedPnlUsdt: 0.2,
    unrealizedR: 0.2,
    slArmed: true,
    tpArmed: true,
    tpOrderType: 'LIMIT',
    decimals: 4,
    confidenceScore: 4,
    confidenceTier: 'HIGH',
    ...overrides,
  });

  // 1. Step 1 orderMeta preserves -4116 nonce'd slClientId + slAlgoId across retries and rejects stale-bar meta.
  const tmp1 = tempPendingPath();
  try {
    const barOpenSec = Math.floor((BASE - HOUR) / 1000);
    const oldBarOpenSec = Math.floor((BASE - 5 * HOUR) / 1000);
    const baseSlId = buildCompactClientId('s', 'NONCEUSDT', barOpenSec);
    const noncedSlId = buildCompactClientId('s', 'NONCEUSDT', barOpenSec, 999);
    const staleBarSlId = buildCompactClientId('s', 'STALEUSDT', oldBarOpenSec);
    const baseTpId = buildCompactClientId('t', 'NONCEUSDT', barOpenSec);
    assert.notEqual(noncedSlId, baseSlId);

    const pendingBase = (symbol: string, slClientId: string, tpClientId: string) => ({
      tradeId: `${symbol}-pend`,
      symbol,
      side: 'LONG' as const,
      barOpenTime: BASE - HOUR,
      createdAt: BASE - HOUR + 1_000,
      entryClientId: buildCompactClientId('e', symbol, barOpenSec),
      slClientId,
      tpClientId,
      qty: 10,
      stepDecimals: 0,
      entrySignal: 1,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      leverage: 4,
      plannedRiskUsdt: 1,
      tpOrderType: 'LIMIT' as const,
      decimals: 4,
      confidenceScore: 4,
      confidenceTier: 'HIGH' as const,
    });

    let failUserTrades = true;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '100' }]);
      if (call.path === '/fapi/v1/leverageBracket') return jsonResp([]);
      if (call.path === '/fapi/v2/positionRisk') return jsonResp([]);
      if (call.method === 'GET' && call.path === '/fapi/v1/order') {
        return jsonResp({ orderId: 6001, status: 'FILLED', executedQty: '10', avgPrice: '1.0' });
      }
      if (call.method === 'DELETE') return jsonResp({ code: 200 });
      if (call.path === '/fapi/v1/userTrades') {
        if (failUserTrades) return jsonResp({ code: -1001, msg: '503' }, 503);
        return jsonResp([
          {
            id: 1,
            orderId: 6001,
            side: 'BUY',
            price: '1.0',
            qty: '10',
            realizedPnl: '0',
            commission: '0.005',
            commissionAsset: 'USDT',
            time: BASE - HOUR + 1_000,
          },
          {
            id: 2,
            orderId: 6002,
            side: 'SELL',
            price: '1.10',
            qty: '10',
            realizedPnl: '1.0',
            commission: '0.005',
            commissionAsset: 'USDT',
            time: BASE - HOUR + 5_000,
          },
        ]);
      }
      if (call.path === '/fapi/v1/income' || call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp1.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    writeFileSync(
      tmp1.path,
      JSON.stringify({
        NONCEUSDT: pendingBase('NONCEUSDT', baseSlId, baseTpId),
        STALEUSDT: pendingBase(
          'STALEUSDT',
          buildCompactClientId('s', 'STALEUSDT', barOpenSec),
          buildCompactClientId('t', 'STALEUSDT', barOpenSec),
        ),
      }),
    );
    trader['orderMeta'].set('NONCEUSDT', {
      entryOrderId: '6001',
      slClientId: noncedSlId,
      slAlgoId: '8888',
      tpClientId: baseTpId,
      tpOrderId: '6002',
      tpAlgoId: null,
      stepDecimals: 0,
    });
    trader['orderMeta'].set('STALEUSDT', {
      entryOrderId: '5001',
      slClientId: staleBarSlId,
      slAlgoId: '5555',
      tpClientId: 'old-tp',
      tpOrderId: '5002',
      tpAlgoId: null,
      stepDecimals: 0,
    });

    const first = await trader.startupRecover([], BASE);
    assert.equal(first.recoveryIncomplete, true);
    assert.equal(
      trader['orderMeta'].get('NONCEUSDT')?.slClientId,
      noncedSlId,
      '-4116 nonced slClientId survived Step 1 503',
    );
    assert.equal(trader['orderMeta'].get('NONCEUSDT')?.tpOrderId, '6002');
    assert.equal(
      trader['orderMeta'].get('STALEUSDT'),
      undefined,
      'stale-bar metadata was rejected and not preserved',
    );

    failUserTrades = false;
    const second = await trader.startupRecover([], BASE + 30_000);
    assert.equal(second.recoveryIncomplete, false);
    const nonceClosed = second.closedTrades.find((t) => t.symbol === 'NONCEUSDT');
    assert.equal(
      nonceClosed?.exitReason,
      'TAKE_PROFIT',
      'inner-bracket 1.10 matched preserved tpOrderId=6002',
    );
  } finally {
    rmSync(tmp1.dir, { recursive: true, force: true });
  }

  // 2. Normal reconcile(): SL-breached deferredClose, flat-pos 503, and per-symbol -2015 isolation.
  const tmp2 = tempPendingPath();
  try {
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '90' }]);
      if (call.path === '/fapi/v1/leverageBracket') return jsonResp([]);
      if (call.path === '/fapi/v2/positionRisk') {
        return jsonResp([
          // BREACHUSDT: missing SL and markPrice <= stopLoss -> emergency close succeeds, userTrades 503s!
          { symbol: 'BREACHUSDT', positionAmt: '10', entryPrice: '1', markPrice: '0.88', leverage: '4' },
          // AUTHUSDT: openOrders throws -2015 -> authHardLock isolated while BREACHUSDT/FLATUSDT keep results!
          { symbol: 'AUTHUSDT', positionAmt: '10', entryPrice: '1', markPrice: '1.01', leverage: '4' },
          // FLATUSDT: absent (0 qty) -> userTrades 503s -> recoveryIncomplete=true + slArmed/tpArmed=false!
        ]);
      }
      if (call.path === '/fapi/v1/openOrders') {
        if (call.params.get('symbol') === 'AUTHUSDT')
          return jsonResp({ code: -2015, msg: 'Invalid API-key' }, 401);
        return jsonResp([]);
      }
      if (call.path === '/fapi/v1/openAlgoOrders') return jsonResp([]);
      if (call.method === 'POST' && call.path === '/fapi/v1/order' && call.params.get('type') === 'MARKET') {
        return jsonResp({ orderId: 7701, status: 'FILLED', executedQty: '10', avgPrice: '0.88' });
      }
      if (call.method === 'DELETE') return jsonResp({ code: 200 });
      if (call.path === '/fapi/v1/userTrades') return jsonResp({ code: -1001, msg: '503' }, 503);
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp2.path,
      now: () => BASE,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const rec = await trader.reconcile(
      [makeOpen('BREACHUSDT', { slArmed: false }), makeOpen('FLATUSDT'), makeOpen('AUTHUSDT')],
      false,
      BASE,
    );
    assert.equal(rec.degradedOutage, false);
    assert.equal(rec.recoveryIncomplete, true, 'deferred/failed closes mark normal reconcile incomplete');
    assert.equal(
      rec.authHardLock,
      true,
      'per-symbol -2015 sets authHardLock without discarding other symbols',
    );
    assert.match(rec.lockReason ?? '', /auth\/mode error/);
    const breachOut = rec.openPositions.find((p) => p.symbol === 'BREACHUSDT');
    assert.equal(breachOut?.slArmed, false);
    assert.equal(breachOut?.tpArmed, false);
    const flatOut = rec.openPositions.find((p) => p.symbol === 'FLATUSDT');
    assert.equal(flatOut?.slArmed, false);
    assert.equal(flatOut?.tpArmed, false);
  } finally {
    rmSync(tmp2.dir, { recursive: true, force: true });
  }

  // 3. Post-restart empty orderMeta + verifyAndProtectOpenPosition LIMIT TP immediate FILLED + 503 preserves tpOrderId.
  const tmp3 = tempPendingPath();
  try {
    let failUserTrades = true;
    let positionOpen = true;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/balance')
        return jsonResp([{ asset: 'USDT', balance: '100', availableBalance: '95' }]);
      if (call.path === '/fapi/v1/leverageBracket') return jsonResp([]);
      if (call.path === '/fapi/v2/positionRisk') {
        return jsonResp(
          positionOpen
            ? [{ symbol: 'HYDRUSDT', positionAmt: '10', entryPrice: '1', markPrice: '1.15', leverage: '4' }]
            : [],
        );
      }
      if (call.path === '/fapi/v1/openOrders') return jsonResp([]);
      if (call.path === '/fapi/v1/openAlgoOrders') {
        return jsonResp([
          {
            algoId: 8001,
            clientAlgoId: buildCompactClientId('s', 'HYDRUSDT', Math.floor((BASE - 2 * HOUR) / 1000)),
            side: 'SELL',
            orderType: 'STOP_MARKET',
            triggerPrice: '0.9',
          },
        ]);
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/order' && call.params.get('type') === 'LIMIT') {
        positionOpen = false;
        return jsonResp({ orderId: 8102, status: 'FILLED', executedQty: '10', avgPrice: '1.10' });
      }
      if (call.method === 'DELETE') return jsonResp({ code: 200 });
      if (call.path === '/fapi/v1/userTrades') {
        if (failUserTrades) return jsonResp({ code: -1001, msg: '503' }, 503);
        return jsonResp([
          {
            id: 1,
            orderId: 7001,
            side: 'BUY',
            price: '1.0',
            qty: '10',
            realizedPnl: '0',
            commission: '0.005',
            commissionAsset: 'USDT',
            time: BASE - HOUR,
          },
          {
            id: 2,
            orderId: 8102,
            side: 'SELL',
            price: '1.10',
            qty: '10',
            realizedPnl: '1.0',
            commission: '0.002',
            commissionAsset: 'USDT',
            time: BASE + 500,
          },
        ]);
      }
      if (call.path === '/fapi/v1/income' || call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp3.path,
      now: () => BASE + 1_000,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    // Empty orderMeta simulates process restart before reconcile re-arms missing LIMIT TP.
    const rec1 = await trader.reconcile(
      [makeOpen('HYDRUSDT', { tpArmed: false, tpOrderId: null })],
      false,
      BASE,
    );
    assert.equal(rec1.recoveryIncomplete, true);
    assert.equal(rec1.openPositions[0].tpOrderId, '8102', 'tpOrderId persisted onto surviving open position');
    assert.equal(trader['orderMeta'].get('HYDRUSDT')?.tpOrderId, '8102', 'tpOrderId upserted into orderMeta');

    // Simulate another restart (wipe orderMeta) -> next reconcile still matches tpOrderId='8102' from position!
    trader['orderMeta'].clear();
    failUserTrades = false;
    const rec2 = await trader.reconcile(rec1.openPositions, false, BASE + 30_000);
    assert.equal(rec2.closedTrades.length, 1);
    assert.equal(rec2.closedTrades[0].exitReason, 'TAKE_PROFIT');
  } finally {
    rmSync(tmp3.dir, { recursive: true, force: true });
  }

  // 4. closePositionManual() tracks retry regCancelOk so post-close skips redundant regular cancel.
  const tmp4 = tempPendingPath();
  try {
    let allOpenOrderDeletes = 0;
    let marketAttempts = 0;
    const { fetchImpl } = makeMockFetch((call) => {
      if (call.path === '/fapi/v2/positionRisk') {
        return jsonResp([
          { symbol: 'MANUSDT', positionAmt: '10', entryPrice: '1', markPrice: '1.05', leverage: '4' },
        ]);
      }
      if (call.method === 'DELETE' && call.path === '/fapi/v1/allOpenOrders') {
        allOpenOrderDeletes++;
        // First pre-close cancel fails (503); second retry cancel succeeds!
        if (allOpenOrderDeletes === 1) return jsonResp({ code: -1001, msg: '503' }, 503);
        return jsonResp({ code: 200 });
      }
      if (call.method === 'DELETE' && call.path === '/fapi/v1/algoOpenOrders') {
        return jsonResp({ code: 200 });
      }
      if (call.method === 'POST' && call.path === '/fapi/v1/order' && call.params.get('type') === 'MARKET') {
        marketAttempts++;
        if (marketAttempts === 1) return jsonResp({ code: -2022, msg: 'ReduceOnly Order is rejected.' }, 400);
        return jsonResp({ orderId: 9901, status: 'FILLED', executedQty: '10', avgPrice: '1.05' });
      }
      if (call.path === '/fapi/v1/userTrades') {
        return jsonResp([
          {
            id: 1,
            orderId: 7001,
            side: 'BUY',
            price: '1.0',
            qty: '10',
            realizedPnl: '0',
            commission: '0.005',
            commissionAsset: 'USDT',
            time: BASE - HOUR,
          },
          {
            id: 2,
            orderId: 9901,
            side: 'SELL',
            price: '1.05',
            qty: '10',
            realizedPnl: '0.5',
            commission: '0.005',
            commissionAsset: 'USDT',
            time: BASE + 100,
          },
        ]);
      }
      if (call.path === '/fapi/v1/income' || call.path === '/fapi/v1/allForceOrders') return jsonResp([]);
      return jsonResp({});
    });
    const trader = new BinanceTrader({
      apiKey: 'k',
      apiSecret: 's',
      pendingFilePath: tmp4.path,
      now: () => BASE + 200,
      fetchImpl,
      retryDelaysMs: [0, 0, 0],
    });
    const closed = await trader.closePositionManual(makeOpen('MANUSDT'), BASE);
    assert.ok(closed);
    assert.equal(marketAttempts, 2);
    assert.equal(
      allOpenOrderDeletes,
      2,
      'retry regCancelOk=true prevents a 3rd redundant DELETE /fapi/v1/allOpenOrders after close',
    );
  } finally {
    rmSync(tmp4.dir, { recursive: true, force: true });
  }
});
