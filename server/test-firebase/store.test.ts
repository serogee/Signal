import assert from 'node:assert/strict';
import { after, beforeEach, test } from 'node:test';
import { initializeApp } from 'firebase-admin/app';
import { FieldValue, getFirestore } from 'firebase-admin/firestore';
import { sampleBrktAlert } from '../src/brkt/alerts.ts';
import { initialBrktBacktestMemories, initialBrktBacktestMemory } from '../src/brkt/backtest-sync.ts';
import type { BrktChanges, BrktInputs } from '../src/brkt/watcher.ts';
import { brktPhoneSender, phoneSender } from '../src/firebase/send.ts';
import { FirestoreStore } from '../src/firebase/store.ts';
import { sampleAlert } from '../src/run/samples.ts';
import type { LiveInputs } from '../src/run/server.ts';
import { sampleBrktDocuments } from '../test/support/sample-brkt.ts';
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

test('Brkt persistence, alerts, and settings stay completely isolated from V5 collections', async () => {
  const sample = sampleBrktDocuments();
  const changes: BrktChanges = {
    live: sample.live,
    charts: new Map([[1, sample.chart1]]),
    memory: { alertNumber: 5, lastScanDay: SAMPLE_TIME, coins: {}, unsent: [] },
    alerts: sample.alerts,
    trades: [
      {
        id: 'ARCUSDT-1',
        symbol: 'ARCUSDT',
        side: 'SHORT',
        pick: { kind: 'volatile', rank: 1 },
        candle: SAMPLE_TIME - 3_600_000,
        openedAt: SAMPLE_TIME,
        closedAt: null,
        won: null,
        entry: 0.0494,
        stopLoss: 0.05355,
        takeProfit: 0.0411,
        slPct: 0.084,
        tpPct: 0.168,
        risk: 0.6,
        r: null,
        fundingR: 0,
        decimals: 5,
      },
    ],
    results: sample.results,
    history: new Map([[sample.history.symbol, sample.history]]),
    problems: [],
  };

  await open().brkt.save(changes);

  // Confirm zero V5 documents were created by Brkt.
  assert.equal((await db.doc('live/coins').get()).exists, false);
  assert.equal((await db.collection('charts').get()).size, 0);
  assert.equal((await db.collection('alerts').get()).size, 0);
  assert.equal((await db.collection('trades').get()).size, 0);
  assert.equal((await db.collection('history').get()).size, 0);
  assert.equal((await db.doc('results/summary').get()).exists, false);
  assert.equal((await db.doc('memory/server').get()).exists, false);

  // Confirm Brkt round-trip load matches saved state.
  const loaded = await open().brkt.load(SAMPLE_TIME);
  assert.deepEqual(loaded.memory, changes.memory);
  assert.equal(loaded.trades.length, 1);
  assert.equal(loaded.trades[0].id, 'ARCUSDT-1');
  assert.equal((await db.doc('live/brkt').get()).exists, true);
  assert.equal((await db.doc('brktResults/summary').get()).exists, true);

  // Confirm Brkt settings watch and invalid settings fallback.
  let latest: BrktInputs | null = null;
  let heard = () => {};
  const next = () => new Promise<void>((done) => (heard = done));
  const store = open();
  let arrived = next();
  store.brkt.watch((inputs) => {
    latest = inputs;
    heard();
  });
  await arrived;
  assert.deepEqual(
    [
      latest!.settings.volCoins,
      latest!.settings.spikeCoins,
      latest!.settings.maxOpen,
      latest!.settings.maxPerSide,
    ],
    [3, 0, 6, 3],
  );

  // Confirm one-time Brkt2 migration upgrades legacy v0.4.x defaults atomically and never reverts intentional later edits.
  await db.doc('config/brktSettings').set({
    maxOpen: 0,
    risk: 1.1,
    tierMult: { low: 0.5, med: 1.0, high: 1.5 },
  });
  const migratedMem = await store.brkt.migrateBrkt2Settings!(null);
  assert.equal(migratedMem.brkt2SettingsMigrated, true);
  const upgradedDoc = (await db.doc('config/brktSettings').get()).data()!;
  assert.equal(upgradedDoc.maxOpen, 6);
  assert.equal(upgradedDoc.maxPerSide, 3);
  assert.equal(upgradedDoc.risk, 1.1);
  assert.deepEqual(upgradedDoc.tierMult, { low: 0.5, med: 0.75, high: 1.25 });
  // Explicitly opting back into maxOpen: 0 after migration stays preserved across restarts.
  await db.doc('config/brktSettings').set({ ...upgradedDoc, maxOpen: 0, maxPerSide: 0 });
  const afterRestart = await store.brkt.migrateBrkt2Settings!(migratedMem);
  assert.equal(afterRestart.brkt2SettingsMigrated, true);
  assert.equal((await db.doc('config/brktSettings').get()).data()!.maxOpen, 0);

  arrived = next();
  await db.doc('config/brktSettings').set({ maxOpen: 5, btcRiseFilter: true, maxSl: 8, altFilter: false });
  await arrived;
  assert.deepEqual(
    [
      latest!.settings.maxOpen,
      latest!.settings.maxPerSide,
      latest!.settings.btcRiseFilter,
      latest!.settings.maxSl,
      latest!.settings.altFilter,
    ],
    [5, 0, false, 0.12, true],
  );

  arrived = next();
  await db.doc('config/brktSettings').set({ maxOpen: 9 });
  await arrived;
  assert.equal(latest!.settings.maxOpen, 5);

  // Confirm Brkt test request fires only after startup.
  let asked = 0;
  let testHeard = () => {};
  open().brkt.watchTests?.(() => {
    asked++;
    testHeard();
  });
  await new Promise((done) => setTimeout(done, 400));
  assert.equal(asked, 0);
  const testArrived = new Promise<void>((done) => (testHeard = done));
  await db.doc('requests/testBrkt').set({ at: FieldValue.serverTimestamp() });
  await testArrived;
  assert.equal(asked, 1);

  // Confirm brktPhoneSender uses the isolated brktAlert FCM data key.
  await db.doc('devices/a').set({ token: 'A' });
  const payloads: Record<string, string>[] = [];
  const sendBrkt = brktPhoneSender(
    db,
    (text) => log.push(text),
    async ({ data }) => {
      payloads.push(data as Record<string, string>);
      return { responses: [{ success: true }] };
    },
  );
  await sendBrkt([sampleBrktAlert('entry', Date.now())]);
  assert.equal(payloads.length, 1);
  assert.ok('brktAlert' in payloads[0]);
  assert.ok(!('alert' in payloads[0]));
  assert.equal(JSON.parse(payloads[0].brktAlert).type, 'ENTRY');

  // Confirm Brkt 30-day alert cleanup leaves recent alerts untouched.
  await db.doc('brktAlerts/old').set({ time: SAMPLE_TIME - 31 * 86_400_000 });
  await open().brkt.deleteOld(SAMPLE_TIME);
  assert.equal((await db.doc('brktAlerts/old').get()).exists, false);
  assert.equal((await db.doc('brktAlerts/00000002').get()).exists, true);

  // Confirm Brkt backtest sync checkpoints and public deltas persist cleanly for all 4 cap modes.
  assert.equal(await open().brkt.loadBacktest!(), null);
  const btMems = initialBrktBacktestMemories();
  btMems.cap5.lastDay = Date.UTC(2026, 11, 24);
  const btDeltas = {
    cap5: sample.backtestDelta,
    cap0: sample.backtestDelta,
    cap3: sample.backtestDelta,
    cap3s: sample.backtestDelta,
  };
  await open().brkt.saveBacktest!(btMems, btDeltas);
  assert.deepEqual(await open().brkt.loadBacktest!(), btMems);
  assert.deepEqual((await db.doc('brktResults/backtestDelta').get()).data(), sample.backtestDelta);
  assert.deepEqual((await db.doc('brktResults/backtestDelta_cap3s').get()).data(), sample.backtestDelta);
  assert.equal(initialBrktBacktestMemory('cap3s').books['3_2'].MED.equity, 301.2217);
});
