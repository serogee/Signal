import assert from 'node:assert/strict';
import { after, beforeEach, test } from 'node:test';
import { initializeApp } from 'firebase-admin/app';
import { FieldValue, getFirestore } from 'firebase-admin/firestore';
import { sampleBrktAlert } from '../src/brkt/alerts.ts';
import { initialBrktBacktestMemories, initialBrktBacktestMemory } from '../src/brkt/backtest-sync.ts';
import type { BrktChanges, BrktInputs } from '../src/brkt/watcher.ts';
import { closeFirestore, connect, reconnectFirestore } from '../src/firebase/connect.ts';
import { brktBotPhoneSender, brktPhoneSender, phoneSender } from '../src/firebase/send.ts';
import { FirestoreStore } from '../src/firebase/store.ts';
import { sampleAlert } from '../src/run/samples.ts';
import type { LiveInputs } from '../src/run/server.ts';
import { sampleBrktBotDocuments } from '../test/support/sample-brkt-bot.ts';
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

test('Brkt Bot persistence, queued actions, leases, cleanup, and FCM payloads stay isolated', async () => {
  const sample = sampleBrktBotDocuments();
  const store = open();
  await store.bot.save({
    status: sample.status,
    demoResults: sample.results,
    liveResults: null,
    demoTrades: sample.results.all.recent,
    liveTrades: [],
    alerts: sample.alerts,
    memory: {
      alertNumber: 2,
      eventNumber: 2,
      demo: { epoch: 1, startingUsdt: 100, realizedBalance: 101.56, open: {} },
      live: {
        walletUsdt: 0,
        freeMarginUsdt: 0,
        lockedMarginUsdt: 0,
        unrealizedPnlUsdt: 0,
        startingUsdt: 0,
        open: {},
        lastBalanceSyncAt: 0,
      },
      locks: {
        DEMO: {
          locked: false,
          reason: null,
          at: null,
          healthDismissedBotTrades: 0,
          healthDismissedPaperTrades: 0,
          blowupDismissedAt: 0,
          consecutiveExecErrors: 0,
          recentAttempts: [],
        },
        LIVE: {
          locked: false,
          reason: null,
          at: null,
          healthDismissedBotTrades: 0,
          healthDismissedPaperTrades: 0,
          blowupDismissedAt: 0,
          consecutiveExecErrors: 0,
          recentAttempts: [],
        },
      },
      handledActionIds: [],
      handledEntryKeys: [],
      skips: [],
      recentEvents: sample.status.recentEvents,
      unsentAlerts: [],
      notifiedIncidents: [],
    },
  });

  const loaded = await store.bot.load(sample.status.updatedAt);
  assert.equal(loaded.memory?.demo.realizedBalance, 101.56);
  assert.equal(loaded.demoTrades.length, sample.results.all.recent.length);
  assert.equal((await db.doc('brktBot/status').get()).exists, true);
  assert.equal((await db.doc('brktBot/demoResults').get()).exists, true);

  // Multi-machine lease: owner-1 acquires, owner-2 is refused while active, owner-2 cannot release owner-1's lease.
  const lease1 = await store.bot.acquireOrRenewLease!('owner-1', SAMPLE_TIME, 90_000);
  assert.equal(lease1.acquired, true);
  const lease2 = await store.bot.acquireOrRenewLease!('owner-2', SAMPLE_TIME + 10_000, 90_000);
  assert.equal(lease2.acquired, false);
  assert.equal(lease2.holder, 'owner-1');
  await store.bot.releaseLease!('owner-2');
  assert.equal((await db.doc('memory/brktBotLease').get()).exists, true);
  await store.bot.releaseLease!('owner-1');
  assert.equal((await db.doc('memory/brktBotLease').get()).exists, false);

  // Queued brktBotActions listener + >24h action cleanup.
  const seenActions: string[] = [];
  let actionReady = () => {};
  const actionPromise = new Promise<void>((done) => (actionReady = done));
  store.bot.watchActions((a) => {
    seenActions.push(a.requestId);
    actionReady();
  });
  await db.doc('brktBotActions/req-1').set({
    requestId: 'req-1',
    action: 'RESET_DEMO',
    mode: 'DEMO',
    statusObservedAt: SAMPLE_TIME,
    at: FieldValue.serverTimestamp(),
  });
  await actionPromise;
  assert.deepEqual(seenActions, ['req-1']);

  await db.doc('brktBotActions/req-old').set({
    requestId: 'req-old',
    action: 'RESET_DEMO',
    mode: 'DEMO',
    statusObservedAt: SAMPLE_TIME - 48 * 3_600_000,
    at: new Date(SAMPLE_TIME - 25 * 3_600_000),
  });
  await db.doc('brktBotAlerts/old-bot').set({ time: SAMPLE_TIME - 31 * 86_400_000 });
  await store.bot.deleteOld(SAMPLE_TIME);
  assert.equal((await db.doc('brktBotActions/req-old').get()).exists, false);
  assert.equal((await db.doc('brktBotAlerts/old-bot').get()).exists, false);

  // brktBotPhoneSender uses isolated brktBotAlert FCM payload key < 4 KB.
  await db.doc('devices/a').set({ token: 'A' });
  const payloads: Record<string, string>[] = [];
  const sendBot = brktBotPhoneSender(
    db,
    (text) => log.push(text),
    async ({ data }) => {
      payloads.push(data as Record<string, string>);
      return { responses: [{ success: true }] };
    },
  );
  await sendBot([sample.alerts[0]]);
  assert.equal(payloads.length, 1);
  assert.ok('brktBotAlert' in payloads[0]);
  assert.ok(!('brktAlert' in payloads[0]));
  assert.ok(Buffer.byteLength(payloads[0].brktBotAlert, 'utf8') < 4096);
});

test('FirestoreStore auto-reconnects after consecutive timeouts and restores writes and listeners', async () => {
  await db.doc('requests/test').set({ at: FieldValue.serverTimestamp() });
  const initialRealDb = connect();
  const stalledDb = new Proxy(initialRealDb, {
    get(target, prop, receiver) {
      if (prop === 'doc') {
        return (path: string) => {
          const ref = target.doc(path);
          if (path !== 'scan/progress') return ref;
          return new Proxy(ref, {
            get(refTarget, refProp, refReceiver) {
              if (refProp === 'set') return () => new Promise<never>(() => {});
              const value = Reflect.get(refTarget, refProp, refReceiver);
              return typeof value === 'function' ? value.bind(refTarget) : value;
            },
          });
        };
      }
      const value = Reflect.get(target, prop, receiver);
      return typeof value === 'function' ? value.bind(target) : value;
    },
  });

  let reconnectCalls = 0;
  const store = new FirestoreStore(stalledDb, (text) => log.push(text), {
    reconnect: async () => {
      reconnectCalls++;
      return reconnectFirestore();
    },
    timeoutMs: 80,
    stallThreshold: 2,
    reconnectCooldownMs: 0,
  });

  try {
    let latestInputs: LiveInputs | null = null;
    let inputsHeard = () => {};
    const nextInputs = () => new Promise<void>((done) => (inputsHeard = done));
    let inputsReady = nextInputs();
    store.watch((inputs) => {
      latestInputs = inputs;
      inputsHeard();
    });
    await inputsReady;

    let testAsked = 0;
    let testHeard = () => {};
    store.watchTests(() => {
      testAsked++;
      testHeard();
    });

    const seenActions: string[] = [];
    let actionHeard = () => {};
    store.bot.watchActions((action) => {
      seenActions.push(action.requestId);
      actionHeard();
    });
    await new Promise((done) => setTimeout(done, 300));
    assert.equal(testAsked, 0);

    const progress = { request: SAMPLE_TIME, state: 'SCANNING', done: 1, total: 5 } as const;
    await assert.rejects(() => store.saveProgress(progress), /no answer in 0 seconds/);
    assert.equal(reconnectCalls, 0);
    await assert.rejects(() => store.saveProgress(progress), /no answer in 0 seconds/);

    const deadline = Date.now() + 5_000;
    while (!log.some((entry) => entry.includes('Firestore client reconnected'))) {
      if (Date.now() > deadline) throw new Error(`Timed out waiting for reconnect. Logs: ${log.join(' | ')}`);
      await new Promise((done) => setTimeout(done, 25));
    }
    assert.equal(reconnectCalls, 1);
    assert.notEqual(store.currentDb(), stalledDb);

    // Writes now succeed on the fresh client.
    await store.saveProgress({ ...progress, state: 'DONE' });
    assert.deepEqual((await db.doc('scan/progress').get()).data(), { ...progress, state: 'DONE' });

    // Re-attached watchTests must not replay the pre-existing requests/test document.
    await new Promise((done) => setTimeout(done, 300));
    assert.equal(testAsked, 0);

    // Live updates on re-attached watch, watchTests, and watchActions all arrive cleanly.
    const testArrived = new Promise<void>((done) => (testHeard = done));
    await db.doc('requests/test').set({ at: FieldValue.serverTimestamp() });
    await testArrived;
    assert.equal(testAsked, 1);

    inputsReady = nextInputs();
    await db.doc('config/settings').set({ bigger: '1h' });
    await inputsReady;
    assert.equal(latestInputs!.settings.bigger, '1h');

    const actionArrived = new Promise<void>((done) => (actionHeard = done));
    await db.doc('brktBotActions/after-reconnect').set({
      requestId: 'after-reconnect',
      action: 'RESET_DEMO',
      mode: 'DEMO',
      statusObservedAt: SAMPLE_TIME,
      at: FieldValue.serverTimestamp(),
    });
    await actionArrived;
    assert.deepEqual(seenActions, ['after-reconnect']);
  } finally {
    store.stop();
    await closeFirestore();
  }
});
