import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import type { RulesTestEnvironment } from '@firebase/rules-unit-testing';
import { deleteDoc, doc, getDoc, serverTimestamp, setDoc, setLogLevel, updateDoc } from 'firebase/firestore';
import { readFileSync } from 'node:fs';
import { after, before, test } from 'node:test';

// Most of these tests are refusals, and the library prints every one.
setLogLevel('silent');

let environment: RulesTestEnvironment;
before(async () => {
  const rules = readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8');
  environment = await initializeTestEnvironment({ projectId: 'demo-signal', firestore: { rules } });
});
after(() => environment.cleanup());

const owner = () => environment.authenticatedContext('me', { owner: true }).firestore();
const others = () => [
  environment.authenticatedContext('someone').firestore(),
  environment.authenticatedContext('someone', { owner: 'true' }).firestore(),
  environment.unauthenticatedContext().firestore(),
];

const READABLE = [
  'live/coins',
  'live/brkt',
  'charts/1',
  'brktCharts/1',
  'scan/latest',
  'scan/progress',
  'results/summary',
  'brktResults/summary',
  'history/KAIAUSDT',
  'brktHistory/KAIAUSDT',
  'alerts/1',
  'brktAlerts/1',
  'brktBot/status',
  'brktBot/demoResults',
  'brktBot/liveResults',
  'brktBotDemoTrades/1',
  'brktBotLiveTrades/1',
  'brktBotAlerts/1',
];
const WRITABLE = {
  'config/settings': { bigger: '15m' },
  'config/watchlist': { symbols: ['KAIAUSDT'] },
  'config/brktSettings': { maxOpen: 0, volCoins: 3, spikeCoins: 0 },
  'config/brktWatchlist': { symbols: ['ARCUSDT'] },
  'config/brktBotSettings': { enabled: false, mode: 'DEMO', leverage: 4 },
  'requests/rescan': { at: serverTimestamp() },
  'requests/test': { at: serverTimestamp() },
  'requests/testBrkt': { at: serverTimestamp() },
  'devices/phone': { token: 'abc', updatedAt: serverTimestamp() },
};

test('the owner reads what the server writes, and cannot change it', async () => {
  for (const path of READABLE) {
    await assertSucceeds(getDoc(doc(owner(), path)));
    await assertFails(setDoc(doc(owner(), path), { checkedAt: 1 }));
    await assertFails(deleteDoc(doc(owner(), path)));
  }
});

test('the owner writes settings, coins, requests, and phones', async () => {
  for (const [path, data] of Object.entries(WRITABLE)) await assertSucceeds(setDoc(doc(owner(), path), data));
  await assertSucceeds(getDoc(doc(owner(), 'config/settings')));
  await assertSucceeds(deleteDoc(doc(owner(), 'devices/phone')));
  await assertFails(deleteDoc(doc(owner(), 'config/settings')));
});

test('nobody else reads or writes anything', async () => {
  for (const db of others()) {
    for (const path of [...READABLE, ...Object.keys(WRITABLE)]) await assertFails(getDoc(doc(db, path)));
    for (const [path, data] of Object.entries(WRITABLE)) await assertFails(setDoc(doc(db, path), data));
  }
});

test('the memory of the server and unknown documents stay closed', async () => {
  for (const path of [
    'memory/server',
    'memory/brkt',
    'memory/brktBot',
    'memory/brktBotLease',
    'trades/1',
    'brktTrades/1',
    'other/1',
    'config/other',
    'requests/other',
  ]) {
    await assertFails(getDoc(doc(owner(), path)));
    await assertFails(setDoc(doc(owner(), path), { at: serverTimestamp() }));
  }
});

test('only valid settings are accepted', async () => {
  const save = (data: object) => setDoc(doc(owner(), 'config/settings'), data);
  await assertSucceeds(
    save({
      ...{ bigger: '1h', stopLoss: 2.5, takeProfit: 8, risk: 0.5, altFilter: false, btcFilter: true },
      ...{
        btcRiseFilter: false,
        spikeCoins: 1,
        expiryMinutes: 10,
        muted: ['KAIAUSDT'],
        alerts: { place: true, takeProfit: true, stopLoss: false, almost: false },
      },
    }),
  );
  for (const wrong of [
    { bigger: '4h' },
    { stopLoss: 0 },
    { stopLoss: 51 },
    { takeProfit: '8' },
    { risk: -1 },
    { altFilter: 1 },
    { btcRiseFilter: 'no' },
    { spikeCoins: 3 },
    { expiryMinutes: 3 },
    { muted: 'KAIAUSDT' },
    { alerts: { place: 'yes' } },
    { alerts: { takeProfit: 'yes' } },
    { alerts: { stopLoss: 0 } },
    { alerts: { other: true } },
    { other: true },
  ]) {
    await assertFails(save(wrong));
  }
});

test('only valid Brkt settings are accepted', async () => {
  const save = (data: object) => setDoc(doc(owner(), 'config/brktSettings'), data);
  await assertSucceeds(
    save({
      enabled: true,
      atrLen: 14,
      atrMult: 3,
      rr: 2,
      minSl: 2,
      maxSl: 12,
      risk: 0.6,
      maxOpen: 0,
      maxPerSide: 0,
      minConfidence: 'MED',
      confidenceSizing: true,
      tierMult: { low: 0.5, med: 1, high: 1.5 },
      volCoins: 3,
      spikeCoins: 0,
      altFilter: true,
      btcFilter: true,
      btcRiseFilter: false,
      muted: ['ARCUSDT'],
      alerts: { enabled: true, entry: true, takeProfit: true, stopLoss: false, forming: false },
    }),
  );
  await assertSucceeds(save({ maxOpen: 6, maxPerSide: 3 }));
  for (const wrong of [
    { enabled: 'yes' },
    { atrLen: 7 },
    { atrMult: 0 },
    { rr: 11 },
    { minSl: 15, maxSl: 10 },
    { maxSl: 30 },
    { risk: -1 },
    { maxOpen: 4 },
    { maxOpen: 6, maxPerSide: 0 },
    { maxOpen: 5, maxPerSide: 3 },
    { maxPerSide: 2 },
    { minConfidence: 'ULTRA' },
    { confidenceSizing: 'yes' },
    { tierMult: { low: 0 } },
    { tierMult: { low: 0.2 } },
    { tierMult: { high: 3.5 } },
    { tierMult: { other: 1 } },
    { volCoins: 4 },
    { spikeCoins: 3 },
    { btcRiseFilter: 'no' },
    { muted: 'ARCUSDT' },
    { alerts: { entry: 'yes' } },
    { alerts: { takeProfit: 'yes' } },
    { alerts: { stopLoss: 1 } },
    { alerts: { other: true } },
    { other: true },
  ]) {
    await assertFails(save(wrong));
  }
});

test('at most 20 watched coins, and requests carry the time of the server', async () => {
  const coins = Array.from({ length: 21 }, (_, i) => `COIN${i}USDT`);
  await assertFails(setDoc(doc(owner(), 'config/watchlist'), { symbols: coins }));
  await assertSucceeds(setDoc(doc(owner(), 'config/watchlist'), { symbols: coins.slice(1) }));
  await assertFails(setDoc(doc(owner(), 'config/brktWatchlist'), { symbols: coins }));
  await assertSucceeds(setDoc(doc(owner(), 'config/brktWatchlist'), { symbols: coins.slice(1) }));
  await assertFails(setDoc(doc(owner(), 'requests/rescan'), { at: new Date(2030, 1, 1) }));
  await assertFails(setDoc(doc(owner(), 'requests/testBrkt'), { at: new Date(2030, 1, 1) }));
  await assertFails(setDoc(doc(owner(), 'devices/phone'), { token: '', updatedAt: serverTimestamp() }));
});

test('only valid Brkt bot settings are accepted, and emergency disable update always works', async () => {
  const ref = doc(owner(), 'config/brktBotSettings');
  await assertSucceeds(
    setDoc(ref, {
      enabled: false,
      mode: 'DEMO',
      syncStrategy: true,
      riskMode: 'PCT',
      riskPct: 1,
      fixedRiskUsdt: 0.65,
      leverage: 4,
      tpOrderType: 'LIMIT',
      lockOnFailingHealth: true,
      demoStartingUsdt: 100,
      notifications: {
        enabled: true,
        errors: true,
        filled: true,
        takeProfit: true,
        stopLoss: true,
        skipped: true,
        mutePaperWhileOn: true,
        silentDemo: true,
      },
      custom: {
        atrMult: 3,
        rr: 2,
        minConfidence: 'MED',
        confidenceSizing: false,
        tierMult: { low: 0.5, med: 0.75, high: 1.25 },
        maxOpen: 6,
        maxPerSide: 3,
        volCoins: 3,
        spikeCoins: 0,
      },
    }),
  );

  for (const wrong of [
    { enabled: 'yes' },
    { mode: 'TESTNET' },
    { riskPct: 3 },
    { fixedRiskUsdt: 0.5 },
    { leverage: 6 },
    { leverage: 0 },
    { tpOrderType: 'IOC' },
    { demoStartingUsdt: 5 },
    { demoStartingUsdt: 200_000 },
    { custom: { maxOpen: 6, maxPerSide: 0 } },
    { custom: { maxOpen: 5, maxPerSide: 3 } },
    { notifications: { bogus: true } },
    { extraField: 1 },
  ]) {
    await assertFails(setDoc(ref, wrong));
  }

  // Seed a legacy/drifted doc via admin bypass and confirm emergency .update({ enabled: false }) still succeeds.
  await environment.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'config/brktBotSettings'), {
      enabled: true,
      mode: 'LIVE',
      legacyField: 'stale',
    });
  });
  await assertSucceeds(updateDoc(ref, { enabled: false }));
  // Re-enabling via partial bypass must NOT bypass full schema validation.
  await assertFails(updateDoc(ref, { enabled: true }));
  await assertFails(deleteDoc(ref));
});

test('brktBotActions enforces create-only UUID actions with server time and statusObservedAt', async () => {
  const validId = 'act-close-001';
  const ref = doc(owner(), `brktBotActions/${validId}`);
  await assertSucceeds(
    setDoc(ref, {
      requestId: validId,
      action: 'CLOSE_POSITION',
      mode: 'DEMO',
      symbol: 'ARCUSDT',
      tradeId: 'ARCUSDT-1797401703000',
      statusObservedAt: 1_797_402_603_000,
      at: serverTimestamp(),
    }),
  );
  await assertSucceeds(getDoc(ref));
  // Immutable once created: no update or delete by client.
  await assertFails(updateDoc(ref, { mode: 'LIVE' }));
  await assertFails(deleteDoc(ref));

  // Reject mismatched requestId, client timestamp, missing statusObservedAt, or unknown action.
  await assertFails(
    setDoc(doc(owner(), 'brktBotActions/act-bad-1'), {
      requestId: 'other-id',
      action: 'UNLOCK',
      mode: 'LIVE',
      statusObservedAt: 1,
      at: serverTimestamp(),
    }),
  );
  await assertFails(
    setDoc(doc(owner(), 'brktBotActions/act-bad-2'), {
      requestId: 'act-bad-2',
      action: 'UNLOCK',
      mode: 'LIVE',
      statusObservedAt: 1,
      at: new Date(2030, 1, 1),
    }),
  );
  await assertFails(
    setDoc(doc(owner(), 'brktBotActions/act-bad-3'), {
      requestId: 'act-bad-3',
      action: 'CLOSE_ALL',
      mode: 'LIVE',
      statusObservedAt: 1,
      at: serverTimestamp(),
    }),
  );
  for (const db of others()) {
    await assertFails(
      setDoc(doc(db, 'brktBotActions/act-other'), {
        requestId: 'act-other',
        action: 'UNLOCK',
        mode: 'DEMO',
        statusObservedAt: 1,
        at: serverTimestamp(),
      }),
    );
  }
});
