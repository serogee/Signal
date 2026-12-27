import { join } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import { ROOT } from '../firebase/connect.ts';
import { printConsole, printConsoleError } from '../run/log.ts';
import { BinanceApiError, BinanceFuturesClient, BinanceTrader } from './binance-trader.ts';
import { parseDualLotRules } from './lot-rules.ts';
import {
  BOT_DEMO_API_BASE_URL,
  BOT_MAINNET_BASE_URL,
  loadRootEnvFile,
  readBotEnvConfig,
} from './settings.ts';
import { buildCompactClientId, ceilToStep } from './sizing.ts';

async function createSyncedClock(baseUrl: string): Promise<{
  now: () => number;
  syncClock: () => Promise<void>;
  offsetMs: () => number;
}> {
  let offset = 0;
  const syncClock = async () => {
    try {
      const before = Date.now();
      const resp = await fetch(`${baseUrl}/fapi/v1/time`, { signal: AbortSignal.timeout(5_000) });
      if (!resp.ok) return;
      const body = (await resp.json()) as { serverTime?: number };
      const after = Date.now();
      if (typeof body.serverTime === 'number' && Number.isFinite(body.serverTime)) {
        offset = Math.round(body.serverTime - (before + after) / 2);
      }
    } catch {
      // Keep last offset if time check fails transiently.
    }
  };
  await syncClock();
  return {
    now: () => Date.now() + offset,
    syncClock,
    offsetMs: () => offset,
  };
}

/**
 * npm run bot:check
 * Strictly read-only Mainnet preflight using BINANCE_API_KEY / BINANCE_API_SECRET.
 * Never places orders or writes to Firestore.
 */
export async function runBotCheck(): Promise<void> {
  loadRootEnvFile(ROOT);
  const env = readBotEnvConfig();
  if (!env.mainnetApiKey || !env.mainnetApiSecret) {
    throw new Error('Set BINANCE_API_KEY and BINANCE_API_SECRET in root .env before running bot:check.');
  }
  const clock = await createSyncedClock(BOT_MAINNET_BASE_URL);
  const trader = new BinanceTrader({
    apiKey: env.mainnetApiKey,
    apiSecret: env.mainnetApiSecret,
    baseUrl: BOT_MAINNET_BASE_URL,
    pendingFilePath: join(ROOT, '.local', 'bot-pending.json'),
    now: clock.now,
    syncClock: clock.syncClock,
  });
  const report = await trader.checkAccountPreflight();
  printConsole('Brkt3', `Binance Mainnet preflight (${report.baseUrl}):`);
  printConsole(
    'Brkt3',
    `  Wallet USDT:      ${report.walletUsdt.toFixed(2)} (free ${report.availableUsdt.toFixed(2)})`,
  );
  printConsole('Brkt3', `  Clock offset:     ${clock.offsetMs()}ms`);
  printConsole('Brkt3', `  One-Way mode:     ${report.oneWayMode ? 'OK' : 'FAIL (Hedge mode enabled)'}`);
  printConsole(
    'Brkt3',
    `  Single-Asset:     ${report.singleAssetMode ? 'OK' : 'FAIL (Multi-Assets enabled)'}`,
  );
  printConsole('Brkt3', `  Leverage brackets:${report.bracketCount} symbols`);
  printConsole('Brkt3', `  Server risk cap:  ${env.maxRiskUsd > 0 ? `$${env.maxRiskUsd}` : 'Disabled (0)'}`);
  if (!report.ok) {
    for (const problem of report.problems) printConsoleError('Brkt3', `  Problem: ${problem}`);
    throw new Error('Binance preflight failed. Fix the items above before enabling Live Bot.');
  }
  printConsole('Brkt3', 'Preflight passed. Mainnet account is ready for Brkt3 Live Bot.');
}

/**
 * npm run bot:smoke
 * Hardcoded to https://demo-fapi.binance.com using BINANCE_DEMO_API_KEY / BINANCE_DEMO_API_SECRET ONLY.
 * Never reads Mainnet keys and never touches Firestore.
 */
export async function runBotSmoke(symbol = 'BTCUSDT'): Promise<void> {
  loadRootEnvFile(ROOT);
  const env = readBotEnvConfig();
  if (!env.demoApiKey || !env.demoApiSecret) {
    throw new Error(
      'Set BINANCE_DEMO_API_KEY and BINANCE_DEMO_API_SECRET (from demo.binance.com) in root .env before running bot:smoke.',
    );
  }
  const clock = await createSyncedClock(BOT_DEMO_API_BASE_URL);
  const client = new BinanceFuturesClient({
    apiKey: env.demoApiKey,
    apiSecret: env.demoApiSecret,
    baseUrl: BOT_DEMO_API_BASE_URL,
    now: clock.now,
    syncClock: clock.syncClock,
  });

  printConsole('Brkt3', `Running Demo Trading API smoke test on ${BOT_DEMO_API_BASE_URL} (${symbol})...`);
  const demoTrader = new BinanceTrader({
    apiKey: env.demoApiKey,
    apiSecret: env.demoApiSecret,
    baseUrl: BOT_DEMO_API_BASE_URL,
    pendingFilePath: join(ROOT, '.local', 'bot-smoke-pending.json'),
    now: clock.now,
    syncClock: clock.syncClock,
  });
  const preflight = await demoTrader.checkAccountPreflight();
  printConsole(
    'Brkt3',
    `0. Demo preflight: wallet=${preflight.walletUsdt.toFixed(2)} USDT (free ${preflight.availableUsdt.toFixed(2)}), One-Way=${preflight.oneWayMode ? 'OK' : 'FAIL'}, Single-Asset=${preflight.singleAssetMode ? 'OK' : 'FAIL'}, clockOffset=${clock.offsetMs()}ms`,
  );
  if (!preflight.ok) {
    for (const problem of preflight.problems) printConsoleError('Brkt3', `  Problem: ${problem}`);
    throw new Error('Demo Trading preflight failed.');
  }
  const [infoResp, tickerResp] = await Promise.all([
    client.publicGet<{
      symbols: {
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
    }>('/fapi/v1/exchangeInfo'),
    client.publicGet<{ price: string }>(`/fapi/v1/ticker/price?symbol=${encodeURIComponent(symbol)}`),
  ]);

  const symInfo = infoResp.symbols.find((s) => s.symbol === symbol);
  if (!symInfo) throw new Error(`Symbol ${symbol} not found on Demo Trading exchangeInfo.`);
  const lotRules = parseDualLotRules(symInfo);
  if (!lotRules) throw new Error(`Lot rules missing for ${symbol}.`);
  const tickStr = symInfo.filters.find((f) => f.filterType === 'PRICE_FILTER')?.tickSize ?? '0.1';
  const decimals = tickStr.replace(/0+$/, '').split('.')[1]?.length ?? 0;
  const price = Number(tickerResp.price);
  const step = Math.max(lotRules.marketLot.stepSize, lotRules.limitLot.stepSize);
  const stepDecimals = step.toString().includes('.') ? step.toString().split('.')[1].length : 0;
  const minQty = Math.max(
    lotRules.marketLot.minQty,
    lotRules.limitLot.minQty,
    (lotRules.minNotional * 1.15) / price,
  );
  const qty = ceilToStep(minQty, step);
  const slPrice = Number((price * 0.94).toFixed(decimals));
  const tpPrice = Number((price * 1.06).toFixed(decimals));
  const nowSec = Math.floor(Date.now() / 1000);
  const entryId = buildCompactClientId('e', symbol, nowSec);
  const slId = buildCompactClientId('s', symbol, nowSec);
  const tpId = buildCompactClientId('t', symbol, nowSec);

  // Set Isolated + 4x
  await client
    .signedRequest('POST', '/fapi/v1/marginType', { symbol, marginType: 'ISOLATED' })
    .catch(() => {});
  await client.signedRequest('POST', '/fapi/v1/leverage', { symbol, leverage: 4 });

  // 1. Market entry (verify via GET /fapi/v1/order if immediate POST omits avgPrice)
  const entry = await client.signedRequest<{ orderId: number; executedQty?: string; avgPrice?: string }>(
    'POST',
    '/fapi/v1/order',
    {
      symbol,
      side: 'BUY',
      type: 'MARKET',
      quantity: qty.toFixed(stepDecimals),
      newClientOrderId: entryId,
      newOrderRespType: 'RESULT',
    },
  );
  let executedQty = Number(entry.executedQty ?? 0);
  let avgPrice = Number(entry.avgPrice ?? 0);
  if (executedQty <= 0 || avgPrice <= 0) {
    const verified = await client.signedRequest<{ executedQty?: string; avgPrice?: string }>(
      'GET',
      '/fapi/v1/order',
      { symbol, origClientOrderId: entryId },
    );
    executedQty = Number(verified.executedQty ?? executedQty);
    avgPrice = Number(verified.avgPrice ?? avgPrice);
  }
  printConsole(
    'Brkt3',
    `1. Entry filled: orderId=${entry.orderId} qty=${executedQty} avg=${avgPrice > 0 ? avgPrice : 'pending'}`,
  );

  try {
    // 2. STOP_MARKET SL (MARK_PRICE, closePosition=true, priceProtect=FALSE)
    const sl = await client.signedRequest<Record<string, unknown>>('POST', '/fapi/v1/algoOrder', {
      algoType: 'CONDITIONAL',
      symbol,
      side: 'SELL',
      type: 'STOP_MARKET',
      triggerPrice: slPrice.toFixed(decimals),
      closePosition: 'true',
      workingType: 'MARK_PRICE',
      priceProtect: 'FALSE',
      clientAlgoId: slId,
    });
    printConsole('Brkt3', `2. STOP_MARKET SL armed: algoId=${sl.algoId} trigger=${slPrice}`);

    // 3. LIMIT TP (reduceOnly=true)
    const tp = await client.signedRequest<{ orderId: number; status: string }>('POST', '/fapi/v1/order', {
      symbol,
      side: 'SELL',
      type: 'LIMIT',
      timeInForce: 'GTC',
      price: tpPrice.toFixed(decimals),
      quantity: executedQty.toFixed(stepDecimals),
      reduceOnly: 'true',
      newClientOrderId: tpId,
      newOrderRespType: 'RESULT',
    });
    printConsole('Brkt3', `3. LIMIT TP armed: orderId=${tp.orderId} status=${tp.status}`);

    // 4. Inspect GET /fapi/v1/algoOrder schema (retrying briefly across Algo Service replica lag)
    let queriedAlgo: Record<string, unknown> | null = null;
    for (const delayMs of [300, 700, 1200]) {
      try {
        queriedAlgo = await client.signedRequest<Record<string, unknown>>('GET', '/fapi/v1/algoOrder', {
          algoId: sl.algoId !== undefined ? String(sl.algoId) : undefined,
          clientAlgoId: sl.algoId === undefined ? slId : undefined,
        });
        break;
      } catch (err) {
        if (err instanceof BinanceApiError && err.code === -2013) {
          await wait(delayMs);
          continue;
        }
        throw err;
      }
    }
    if (!queriedAlgo) throw new Error('GET /fapi/v1/algoOrder returned -2013 after retries.');
    const openAlgos = await client.signedRequest<Record<string, unknown>[]>(
      'GET',
      '/fapi/v1/openAlgoOrders',
      {
        symbol,
      },
    );
    printConsole(
      'Brkt3',
      `4. Algo schema verified: orderType=${String(queriedAlgo.orderType ?? queriedAlgo.type)}, actualOrderIdKey=${'actualOrderId' in queriedAlgo}, openAlgoOrders=${openAlgos.length}`,
    );
  } finally {
    // 5. Cleanup: cancel open orders + algo orders and flatten position
    await Promise.allSettled([
      client.signedRequest('DELETE', '/fapi/v1/allOpenOrders', { symbol }),
      client.signedRequest('DELETE', '/fapi/v1/algoOpenOrders', { symbol }),
    ]);
    await client
      .signedRequest('POST', '/fapi/v1/order', {
        symbol,
        side: 'SELL',
        type: 'MARKET',
        quantity: executedQty.toFixed(stepDecimals),
        reduceOnly: 'true',
        newOrderRespType: 'RESULT',
      })
      .catch(() => {});
    printConsole('Brkt3', '5. Cleanup complete: cancelled bracket orders and flattened Demo position.');
  }
}
