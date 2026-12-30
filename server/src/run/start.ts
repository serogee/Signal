import { join } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import { CandleStream } from '../binance/candle-stream.ts';
import { fetchCandles, fetchSymbols } from '../binance/client.ts';
import { BinanceTrader } from '../bot/binance-trader.ts';
import { BrktBot } from '../bot/bot.ts';
import { BOT_MAINNET_BASE_URL, loadRootEnvFile, readBotEnvConfig } from '../bot/settings.ts';
import type { SendBotAlerts } from '../bot/store.ts';
import { sampleBrktAlert } from '../brkt/alerts.ts';
import { binanceBrktReplay, BrktCoinHistory } from '../brkt/history.ts';
import { adaptiveSlPct, smaAtr } from '../brkt/strategy.ts';
import { connect, isEmulator, reconnectFirestore, ROOT } from '../firebase/connect.ts';
import { brktBotPhoneSender, brktPhoneSender, phoneSender } from '../firebase/send.ts';
import { FirestoreStore } from '../firebase/store.ts';
import { priceRules, roundOrder } from '../price.ts';
import { archiveReplay, CoinHistory } from './coin-history.ts';
import { fileLog, printConsole, tagLog } from './log.ts';
import { sampleAlert } from './samples.ts';
import { Server, type Send, type SendBrkt } from './server.ts';
import { claim, stopRunning } from './single.ts';
import { serverVersion } from './version.ts';

/** npm run server:run */
export async function runServer(): Promise<void> {
  loadRootEnvFile(ROOT);
  const botEnv = readBotEnvConfig();
  const log = fileLog(join(ROOT, '.local', 'logs'));
  const serverLog = tagLog(log, 'Server');
  const v5Log = tagLog(log, 'V5');
  const brktLog = tagLog(log, 'Brkt3');
  const db = connect();
  const store = new FirestoreStore(db, log, { reconnect: reconnectFirestore });
  const activeDb = () => store.currentDb();
  const send: Send = isEmulator()
    ? async (alerts) => v5Log(`${alerts.length} alerts not sent, because the emulator has no phones`)
    : phoneSender(activeDb, log);
  const sendBrkt: SendBrkt = isEmulator()
    ? async (alerts) => brktLog(`${alerts.length} alerts not sent, because the emulator has no phones`)
    : brktPhoneSender(activeDb, log);
  const sendBot: SendBotAlerts = isEmulator()
    ? async (alerts) => brktLog(`${alerts.length} bot alerts not sent, because the emulator has no phones`)
    : brktBotPhoneSender(activeDb, log);
  const history = new CoinHistory(archiveReplay(join(ROOT, '.local', 'history')), v5Log);
  const brktHistory = new BrktCoinHistory(binanceBrktReplay(), brktLog);
  let syncedNowRef = () => Date.now();
  let syncClockRef: () => Promise<void> = async () => {};
  let botRef: BrktBot | null = null;
  const liveExecutor =
    botEnv.mainnetApiKey && botEnv.mainnetApiSecret
      ? new BinanceTrader({
          apiKey: botEnv.mainnetApiKey,
          apiSecret: botEnv.mainnetApiSecret,
          baseUrl: BOT_MAINNET_BASE_URL,
          pendingFilePath: join(ROOT, '.local', 'bot-pending.json'),
          now: () => syncedNowRef(),
          syncClock: () => syncClockRef(),
          log: brktLog,
          recomputeOrphanLevels: async (symbol, barOpenTime, side) => {
            const strategy = botRef?.effectiveStrategy();
            if (!strategy) return null;
            const hourMs = 3_600_000;
            const start = Math.max(0, barOpenTime - 40 * hourMs);
            const [candles, symbols] = await Promise.all([
              fetchCandles({
                symbol,
                interval: '1h',
                startTime: start,
                endTime: barOpenTime + hourMs,
                limit: 60,
              }),
              fetchSymbols(),
            ]);
            const idx = candles.findIndex((c) => c.openTime === barOpenTime);
            if (idx < strategy.atrLen) return null;
            const atr = smaAtr(candles, strategy.atrLen)[idx];
            if (!Number.isFinite(atr)) return null;
            const symInfo = symbols.find((s) => s.symbol === symbol);
            if (!symInfo) return null;
            const tickSize = symInfo.filters.find((f) => f.filterType === 'PRICE_FILTER')?.tickSize;
            if (!tickSize) return null;
            const rules = priceRules(tickSize);
            const bar = candles[idx];
            const slPct = adaptiveSlPct(atr, bar.close, strategy);
            const tpPct = slPct * strategy.rr;
            const levels = roundOrder(side, bar.close, { stopLoss: slPct, takeProfit: tpPct }, rules);
            return {
              stopLoss: levels.stopLoss,
              takeProfit: levels.takeProfit,
              slPct,
              tpPct,
              decimals: rules.decimals,
            };
          },
        })
      : null;
  const bot = new BrktBot({
    store: store.bot,
    env: botEnv,
    sendAlerts: sendBot,
    log: brktLog,
    now: () => syncedNowRef(),
    liveExecutor,
  });
  botRef = bot;
  const v5Stream = new CandleStream();
  const brktStream = new CandleStream(undefined, { silentMs: 90_000 });
  const server = new Server(store, send, log, v5Stream, history, sendBrkt, brktHistory, bot, brktStream);
  syncedNowRef = () => server.syncedNow();
  syncClockRef = () => server.readClock(true);

  let stopping = false;
  const stop = async () => {
    if (stopping) return;
    stopping = true;
    serverLog('Stopping');
    server.beginStopping();
    store.stop();
    // Extend shutdown drain to 20s when a bot order is in-flight or a check is running so entry + SL finish cleanly.
    const drainMs = server.hasInFlightBotOrder() || server.isCheckingBrkt() ? 20_000 : 5_000;
    await Promise.race([server.stop(), wait(drainMs)]);
    process.exit(0);
  };
  if (!(await claim(stop))) throw new Error('The server is already running on this computer.');
  process.once('SIGINT', stop);
  process.once('SIGTERM', stop);
  process.once('SIGHUP', stop);

  store.watchTests(() => {
    v5Log('The app asked for a test alert');
    send([sampleAlert('test', Date.now())]).catch((error) =>
      v5Log(`The test alert failed: ${error.message}`),
    );
  });
  store.brkt.watchTests?.(() => {
    brktLog('The app asked for a test alert');
    sendBrkt([sampleBrktAlert('test', Date.now())]).catch((error) =>
      brktLog(`The test alert failed: ${error.message}`),
    );
  });
  await server.start();
  serverLog(
    `V-Signal server ${serverVersion(ROOT)} - Brkt3 and V5 started${
      isEmulator() ? ' with the emulators' : ''
    }. Press Ctrl+C to stop`,
  );
}

/** npm run server:alert -- <type> */
export async function sendSample(name = 'place'): Promise<void> {
  if (name.startsWith('brkt-')) {
    const alert = sampleBrktAlert(name.slice(5), Date.now());
    await brktPhoneSender(connect(), (text) => printConsole('Brkt3', text))([alert]);
    printConsole('Brkt3', `Sent a sample ${name} alert.`);
    return;
  }
  const alert = sampleAlert(name, Date.now());
  await phoneSender(connect(), (text) => printConsole('V5', text))([alert]);
  printConsole('V5', `Sent a sample ${name} alert.`);
}

/** npm run server:stop */
export async function stopServer(): Promise<void> {
  printConsole(
    'Server',
    (await stopRunning()) ? 'The server is stopping.' : 'No server runs on this computer.',
  );
}
