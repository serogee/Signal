import assert from 'node:assert/strict';
import { after, beforeEach, test } from 'node:test';
import { initializeApp } from 'firebase-admin/app';
import { FieldValue, getFirestore } from 'firebase-admin/firestore';
import { phoneSender } from '../src/firebase/send.ts';
import { FirestoreStore } from '../src/firebase/store.ts';
import { sampleAlert } from '../src/run/samples.ts';
import type { LiveInputs } from '../src/run/server.ts';
import { sampleChanges, SAMPLE_TIME } from '../test/support/sample-changes.ts';

assert.ok(process.env.FIRESTORE_EMULATOR_HOST, 'Run this with: npm run test:firebase');
initializeApp({ projectId: 'demo-signal' });
const db = getFirestore();
const log: string[] = [];
const stores: FirestoreStore[] = [];
const open = () => {
  const store = new FirestoreStore(db, (text) => log.push(text));
  stores.push(store);
  return store;
};

beforeEach(async () => {
  log.length = 0;
  for (const collection of await db.listCollections()) await db.recursiveDelete(collection);
});
after(async () => {
  for (const store of stores) store.stop();
  await db.terminate();
});

test('a new project starts empty', async () => {
  assert.deepEqual(await open().load(SAMPLE_TIME), { memory: null, scan: null, orders: [], trades: [] });
});

test('what one server saves, the next one loads', async (t) => {
  const changes = await sampleChanges(t);
  await open().save(changes);
  const { memory, scan, orders, trades } = await open().load(SAMPLE_TIME);
  const plain = (value: unknown) => JSON.parse(JSON.stringify(value));
  assert.deepEqual(memory, plain(changes.memory));
  assert.deepEqual(scan, plain({ scan: changes.scan!.scan, rules: changes.scan!.rules }));
  assert.deepEqual(orders, plain(changes.orders ?? []));
  const byId = (a: { id: string }, b: { id: string }) => a.id.localeCompare(b.id);
  assert.deepEqual(trades.sort(byId), changes.trades.toSorted(byId));
});

test('the app gets the documents as they are in contract/', async (t) => {
  const changes = await sampleChanges(t);
  await open().save(changes);
  const live = (await db.doc('live/coins').get()).data()!;
  assert.equal(live.coins.length, changes.live.coins.length);
  assert.deepEqual(new Uint8Array(live.coins[0].mini.macd), changes.live.coins[0].mini!.macd);
  const chart = (await db.doc('charts/1').get()).data()!;
  assert.deepEqual(Object.keys(chart.coins).sort(), Object.keys(changes.charts.get(1)!.coins).sort());
  assert.equal((await db.collection('alerts').get()).size, changes.alerts.length);
});

test('changes in the app arrive, and wrong settings keep the last good ones', async () => {
  let latest: LiveInputs | null = null;
  let heard = () => {};
  const next = () => new Promise<void>((done) => (heard = done));
  const store = open();
  let arrived = next();
  store.watch((inputs) => {
    latest = inputs;
    heard();
  });
  await arrived;
  assert.deepEqual([latest!.settings.bigger, latest!.watchlist, latest!.rescanAt], ['15m', [], 0]);

  const write = async (path: string, data: object) => {
    arrived = next();
    await db.doc(path).set(data);
    await arrived;
  };
  await write('config/settings', { bigger: '1h', risk: 0.5 });
  assert.deepEqual([latest!.settings.bigger, latest!.settings.risk], ['1h', 0.5]);
  await write('config/settings', { bigger: '9h' });
  assert.equal(latest!.settings.bigger, '1h');
  assert.match(log[0], /The setting bigger has a value that cannot be used/);
  await write('config/watchlist', { symbols: ['KAIAUSDT', 5] });
  assert.deepEqual(latest!.watchlist, ['KAIAUSDT']);
  await write('requests/rescan', { at: FieldValue.serverTimestamp() });
  assert.ok(latest!.rescanAt > SAMPLE_TIME - 1e12);
});

test('only presses after the start ask for a test alert', async () => {
  await db.doc('requests/test').set({ at: FieldValue.serverTimestamp() });
  let asked = 0;
  let heard = () => {};
  open().watchTests(() => {
    asked++;
    heard();
  });
  await new Promise((done) => setTimeout(done, 500));
  assert.equal(asked, 0);
  const arrived = new Promise<void>((done) => (heard = done));
  await db.doc('requests/test').set({ at: FieldValue.serverTimestamp() });
  await arrived;
  assert.equal(asked, 1);
});

test('the progress of a scan is one document', async () => {
  const progress = { request: SAMPLE_TIME, state: 'SCANNING', done: 12, total: 21 } as const;
  await open().saveProgress(progress);
  await open().saveProgress({ ...progress, state: 'DONE' });
  assert.deepEqual((await db.doc('scan/progress').get()).data(), { ...progress, state: 'DONE' });
});

test('alerts older than 30 days are deleted', async () => {
  const alert = (id: string, daysAgo: number) =>
    db.doc(`alerts/${id}`).set({ time: SAMPLE_TIME - daysAgo * 86_400_000 });
  await Promise.all([alert('old', 31), alert('new', 29)]);
  await open().deleteOld(SAMPLE_TIME);
  assert.deepEqual(
    (await db.collection('alerts').get()).docs.map((d) => d.id),
    ['new'],
  );
});

test('sends to every phone, removes the ones that are gone, and fails when none can be reached', async () => {
  await db.doc('devices/a').set({ token: 'A' });
  await db.doc('devices/b').set({ token: 'B' });
  const codes: Record<string, string> = { B: 'messaging/registration-token-not-registered' };
  const messages: { tokens: string[]; alert: { type: string }; ttl: number }[] = [];
  const send = phoneSender(
    db,
    (text) => log.push(text),
    async ({ tokens, data, android }) => {
      messages.push({ tokens, alert: JSON.parse(data!.alert), ttl: android!.ttl! });
      return {
        responses: tokens.map((token) =>
          codes[token]
            ? { success: false, error: { code: codes[token], message: 'refused' } }
            : { success: true },
        ),
      };
    },
  );
  const alerts = [sampleAlert('place', Date.now()), sampleAlert('remove', Date.now())];
  await send(alerts);
  assert.deepEqual(
    messages.map((m) => [m.tokens.join(), m.alert.type]),
    [
      ['A,B', 'PLACE'],
      ['A', 'REMOVE'],
    ],
  );
  assert.ok(messages[0].ttl > 86_000_000);
  assert.deepEqual(
    (await db.collection('devices').get()).docs.map((d) => d.id),
    ['a'],
  );
  codes.A = 'messaging/server-unavailable';
  await assert.rejects(send(alerts), /refused/);
});
