import { join } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import { CandleStream } from '../binance/candle-stream.ts';
import { sampleBrktAlert } from '../brkt/alerts.ts';
import { binanceBrktReplay, BrktCoinHistory } from '../brkt/history.ts';
import { connect, isEmulator, ROOT } from '../firebase/connect.ts';
import { brktPhoneSender, phoneSender } from '../firebase/send.ts';
import { FirestoreStore } from '../firebase/store.ts';
import { archiveReplay, CoinHistory } from './coin-history.ts';
import { fileLog, printConsole, tagLog } from './log.ts';
import { sampleAlert } from './samples.ts';
import { Server, type Send, type SendBrkt } from './server.ts';
import { claim, stopRunning } from './single.ts';
import { serverVersion } from './version.ts';

/** npm run server:run */
export async function runServer(): Promise<void> {
  const log = fileLog(join(ROOT, '.local', 'logs'));
  const serverLog = tagLog(log, 'Server');
  const v5Log = tagLog(log, 'V5');
  const brktLog = tagLog(log, 'Brkt3');
  const db = connect();
  const store = new FirestoreStore(db, log);
  const send: Send = isEmulator()
    ? async (alerts) => v5Log(`${alerts.length} alerts not sent, because the emulator has no phones`)
    : phoneSender(db, log);
  const sendBrkt: SendBrkt = isEmulator()
    ? async (alerts) => brktLog(`${alerts.length} alerts not sent, because the emulator has no phones`)
    : brktPhoneSender(db, log);
  const history = new CoinHistory(archiveReplay(join(ROOT, '.local', 'history')), v5Log);
  const brktHistory = new BrktCoinHistory(binanceBrktReplay(), brktLog);
  const server = new Server(store, send, log, new CandleStream(), history, sendBrkt, brktHistory);

  let stopping = false;
  const stop = async () => {
    if (stopping) return;
    stopping = true;
    serverLog('Stopping');
    store.stop();
    // A check that takes long is dropped. Nothing is lost, because the next start catches up.
    await Promise.race([server.stop(), wait(5000)]);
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
