import { join } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import { CandleStream } from '../binance/candle-stream.ts';
import { sampleBrktAlert } from '../brkt/alerts.ts';
import { binanceBrktReplay, BrktCoinHistory } from '../brkt/history.ts';
import { connect, isEmulator, ROOT } from '../firebase/connect.ts';
import { brktPhoneSender, phoneSender } from '../firebase/send.ts';
import { FirestoreStore } from '../firebase/store.ts';
import { archiveReplay, CoinHistory } from './coin-history.ts';
import { fileLog } from './log.ts';
import { sampleAlert } from './samples.ts';
import { Server, type Send, type SendBrkt } from './server.ts';
import { claim, stopRunning } from './single.ts';

/** npm run server:run */
export async function runServer(): Promise<void> {
  const log = fileLog(join(ROOT, '.local', 'logs'));
  const db = connect();
  const store = new FirestoreStore(db, log);
  const send: Send = isEmulator()
    ? async (alerts) => log(`${alerts.length} alerts not sent, because the emulator has no phones`)
    : phoneSender(db, log);
  const sendBrkt: SendBrkt = isEmulator()
    ? async (alerts) => log(`${alerts.length} Brkt alerts not sent, because the emulator has no phones`)
    : brktPhoneSender(db, log);
  const history = new CoinHistory(archiveReplay(join(ROOT, '.local', 'history')), log);
  const brktHistory = new BrktCoinHistory(binanceBrktReplay(), log);
  const server = new Server(store, send, log, new CandleStream(), history, sendBrkt, brktHistory);

  const stop = async () => {
    log('Stopping');
    store.stop();
    // A check that takes long is dropped. Nothing is lost, because the next start catches up.
    await Promise.race([server.stop(), wait(5000)]);
    process.exit(0);
  };
  if (!(await claim(stop))) throw new Error('The server is already running on this computer.');
  process.once('SIGINT', stop);
  process.once('SIGTERM', stop);

  store.watchTests(() => {
    log('The app asked for a test alert');
    send([sampleAlert('test', Date.now())]).catch((error) => log(`The test alert failed: ${error.message}`));
  });
  store.brkt.watchTests?.(() => {
    log('The app asked for a Brkt test alert');
    sendBrkt([sampleBrktAlert('test', Date.now())]).catch((error) =>
      log(`The Brkt test alert failed: ${error.message}`),
    );
  });
  await server.start();
  log(`Started${isEmulator() ? ' with the emulators' : ''}. Press Ctrl+C to stop`);
}

/** npm run server:alert -- <type> */
export async function sendSample(name = 'place'): Promise<void> {
  if (name.startsWith('brkt-')) {
    const alert = sampleBrktAlert(name.slice(5), Date.now());
    await brktPhoneSender(connect(), console.log)([alert]);
    console.log(`Sent a sample ${name} alert.`);
    return;
  }
  const alert = sampleAlert(name, Date.now());
  await phoneSender(connect(), console.log)([alert]);
  console.log(`Sent a sample ${name} alert.`);
}

/** npm run server:stop */
export async function stopServer(): Promise<void> {
  console.log((await stopRunning()) ? 'The server is stopping.' : 'No server runs on this computer.');
}
