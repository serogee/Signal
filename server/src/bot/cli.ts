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
import { buildCompactClientId, ceilToStep, commonLotStep, decimalsOfStep } from './sizing.ts';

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
  const tick = Number(tickStr);
  const decimals = tickStr.replace(/0+$/, '').split('.')[1]?.length ?? 0;
  const snapTick = (raw: number, dir: 'floor' | 'ceil'): number => {
    if (!Number.isFinite(tick) || tick <= 0) return Number(raw.toFixed(decimals));
    const steps = dir === 'floor' ? Math.floor(raw / tick + 1e-9) : Math.ceil(raw / tick - 1e-9);
    return Number((steps * tick).toFixed(decimals));
  };
  const price = Number(tickerResp.price);
  const step = commonLotStep(lotRules.marketLot.stepSize, lotRules.limitLot.stepSize);
  const stepDecimals = decimalsOfStep(step);
  const minQty = Math.max(
    lotRules.marketLot.minQty,
    lotRules.limitLot.minQty,
    (lotRules.minNotional * 1.15) / price,
  );
  const qty = ceilToStep(minQty, step);
  const expireCapPrice = snapTick(price * 0.99, 'floor');
  const fillCapPrice = snapTick(price * 1.01, 'floor');
  const slPrice = snapTick(price * 0.94, 'floor');
  const tpPrice = snapTick(price * 1.06, 'ceil');
  const nowSec = Math.floor(Date.now() / 1000);
  const expireEntryId = buildCompactClientId('e', symbol, nowSec - 1);
  const entryId = buildCompactClientId('e', symbol, nowSec);
  const slId = buildCompactClientId('s', symbol, nowSec);
  const tpId = buildCompactClientId('t', symbol, nowSec);

  // Set Isolated + 4x
  await client
    .signedRequest('POST', '/fapi/v1/marginType', { symbol, marginType: 'ISOLATED' })
    .catch(() => {});
  await client.signedRequest('POST', '/fapi/v1/leverage', { symbol, leverage: 4 });

  // 1a. Tight LIMIT FOK probe (-1.0% below market on BUY) must expire cleanly with zero fill (or -4016/-4024).
  try {
    const expiredResp = await client.signedRequest<{
      orderId?: number;
      status?: string;
      executedQty?: string;
    }>('POST', '/fapi/v1/order', {
      symbol,
      side: 'BUY',
      type: 'LIMIT',
      timeInForce: 'FOK',
      price: expireCapPrice.toFixed(decimals),
      quantity: qty.toFixed(stepDecimals),
      newClientOrderId: expireEntryId,
      newOrderRespType: 'RESULT',
    });
    const expQty = Number(expiredResp.executedQty ?? 0);
    if (expQty > 0) {
      await client
        .signedRequest('POST', '/fapi/v1/order', {
          symbol,
          side: 'SELL',
          type: 'MARKET',
          quantity: expQty.toFixed(stepDecimals),
          reduceOnly: 'true',
        })
        .catch(() => {});
    }
    if (expQty > 0 || !expiredResp.status?.startsWith('EXPIRED')) {
      throw new Error(
        `Unexpected tight FOK probe response: status=${expiredResp.status} executedQty=${expiredResp.executedQty}`,
      );
    }
    printConsole(
      'Brkt3',
      `1a. Tight LIMIT FOK expired cleanly: status=${expiredResp.status} cap=${expireCapPrice.toFixed(decimals)}`,
    );
  } catch (err) {
    if (err instanceof BinanceApiError && (err.code === -5021 || err.code === -4016 || err.code === -4024)) {
      printConsole(
        'Brkt3',
        `1a. Tight LIMIT FOK rejected cleanly (${err.code}) at cap=${expireCapPrice.toFixed(decimals)}`,
      );
    } else {
      throw err;
    }
  }

  // 1b. Filling LIMIT FOK entry (+1.0% cap on BUY; verify via GET /fapi/v1/order if immediate POST omits avgPrice)
  const entry = await client.signedRequest<{
    orderId: number;
    status?: string;
    executedQty?: string;
    avgPrice?: string;
  }>('POST', '/fapi/v1/order', {
    symbol,
    side: 'BUY',
    type: 'LIMIT',
    timeInForce: 'FOK',
    price: fillCapPrice.toFixed(decimals),
    quantity: qty.toFixed(stepDecimals),
    newClientOrderId: entryId,
    newOrderRespType: 'RESULT',
  });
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
  if (executedQty <= 0) {
    throw new Error(`LIMIT FOK entry did not fill on Demo API (status=${entry.status ?? 'UNKNOWN'}).`);
  }
  printConsole(
    'Brkt3',
    `1b. LIMIT FOK entry filled: orderId=${entry.orderId} qty=${executedQty} avg=${avgPrice > 0 ? avgPrice : 'pending'} cap=${fillCapPrice.toFixed(decimals)}`,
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
