import assert from 'node:assert/strict';
import test from 'node:test';
import type { DocumentSnapshot, Firestore } from 'firebase-admin/firestore';
import {
  buildBacktestDelta,
  initialBrktBacktestMemories,
  type BrktBacktestAllDeltas,
} from '../src/brkt/backtest-sync.ts';
import { BACKTEST_DOC_WARN_BYTES, FirestoreStore } from '../src/firebase/store.ts';
import { brktPhoneSender } from '../src/firebase/send.ts';
import { sampleBrktAlert } from '../src/brkt/alerts.ts';

type SnapshotHandler = (snapshot: DocumentSnapshot) => void;
type ErrorHandler = (error: Error) => void;

interface Listener {
  onNext: SnapshotHandler;
  onError: ErrorHandler;
  stopped: boolean;
}

function fakeSnapshot(atMillis?: number): DocumentSnapshot {
  if (atMillis === undefined) {
    return { exists: false, data: () => undefined } as unknown as DocumentSnapshot;
  }
  return {
    exists: true,
    data: () => ({ at: { toMillis: () => atMillis } }),
    updateTime: { toMillis: () => atMillis },
  } as unknown as DocumentSnapshot;
}

function fakeFirestore() {
  const listeners = new Map<string, Listener[]>();
  const db = {
    doc(path: string) {
      return {
        onSnapshot(onNext: SnapshotHandler, onError: ErrorHandler) {
          const entry: Listener = { onNext, onError, stopped: false };
          const list = listeners.get(path) ?? [];
          list.push(entry);
          listeners.set(path, list);
          return () => {
            entry.stopped = true;
          };
        },
      };
    },
  } as unknown as Firestore;

  const latest = (path: string): Listener => {
    const list = listeners.get(path);
    assert.ok(list && list.length > 0, `no listener registered for ${path}`);
    return list[list.length - 1];
  };

  return { db, listeners, latest };
}

test('watchTests and brkt.watchTests ignore stale snapshots after listener reconnects', (t) => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  const { db, listeners, latest } = fakeFirestore();
  const logs: string[] = [];
  const store = new FirestoreStore(db, (line) => logs.push(line));
  t.after(() => store.stop());

  let v5Asked = 0;
  let brktAsked = 0;
  store.watchTests(() => v5Asked++);
  store.brkt.watchTests!(() => brktAsked++);

  // Initial snapshots carry previously pressed timestamps and must not fire alerts.
  latest('requests/test').onNext(fakeSnapshot(1_000));
  latest('requests/testBrkt').onNext(fakeSnapshot(2_000));
  assert.equal(v5Asked, 0);
  assert.equal(brktAsked, 0);

  // Simulated Wi-Fi drop errors both listeners and triggers re-subscribe after 30s.
  latest('requests/test').onError(new Error('Exceeded maximum number of retries allowed.'));
  latest('requests/testBrkt').onError(new Error('Exceeded maximum number of retries allowed.'));
  t.mock.timers.tick(30_000);
  assert.equal(listeners.get('requests/test')?.length, 2);
  assert.equal(listeners.get('requests/testBrkt')?.length, 2);

  // Reconnect delivers the same old documents; neither callback may fire.
  latest('requests/test').onNext(fakeSnapshot(1_000));
  latest('requests/testBrkt').onNext(fakeSnapshot(2_000));
  assert.equal(v5Asked, 0);
  assert.equal(brktAsked, 0);

  // A genuine new press with a newer timestamp fires exactly once per strategy.
  latest('requests/test').onNext(fakeSnapshot(5_000));
  latest('requests/testBrkt').onNext(fakeSnapshot(6_000));
  assert.equal(v5Asked, 1);
  assert.equal(brktAsked, 1);

  // Another reconnect with the same timestamps must still not re-fire.
  latest('requests/test').onError(new Error('offline'));
  latest('requests/testBrkt').onError(new Error('offline'));
  t.mock.timers.tick(30_000);
  latest('requests/test').onNext(fakeSnapshot(5_000));
  latest('requests/testBrkt').onNext(fakeSnapshot(6_000));
  assert.equal(v5Asked, 1);
  assert.equal(brktAsked, 1);
});

test('watchTests handles missing and deleted documents across reconnects', (t) => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  const { db, latest } = fakeFirestore();
  const store = new FirestoreStore(db, () => {});
  t.after(() => store.stop());

  let asked = 0;
  store.watchTests(() => asked++);

  // Document does not exist on startup or after reconnect.
  latest('requests/test').onNext(fakeSnapshot());
  latest('requests/test').onError(new Error('offline'));
  t.mock.timers.tick(30_000);
  latest('requests/test').onNext(fakeSnapshot());
  assert.equal(asked, 0);

  // First real press triggers once.
  latest('requests/test').onNext(fakeSnapshot(10_000));
  assert.equal(asked, 1);

  // Deleting the document does not trigger an alert, and a newer press still works.
  latest('requests/test').onNext(fakeSnapshot());
  assert.equal(asked, 1);
  latest('requests/test').onNext(fakeSnapshot(20_000));
  assert.equal(asked, 2);
});

function makeBatchFirestore(
  options: {
    failPaths?: Set<string>;
    commitHook?: (paths: string[]) => Promise<void>;
  } = {},
) {
  const committedBatches: string[][] = [];
  const written = new Map<string, unknown>();
  const db = {
    doc(path: string) {
      return { path };
    },
    batch() {
      const ops: { path: string; data: unknown }[] = [];
      return {
        set(ref: { path: string }, data: unknown) {
          ops.push({ path: ref.path, data });
        },
        async commit() {
          const paths = ops.map((op) => op.path);
          if (options.commitHook) await options.commitHook(paths);
          if (paths.some((p) => options.failPaths?.has(p))) {
            throw new Error(`write failed for ${paths.join(', ')}`);
          }
          committedBatches.push(paths);
          for (const op of ops) written.set(op.path, op.data);
        },
      };
    },
  } as unknown as Firestore;
  return { db, committedBatches, written };
}

function makeAllDeltas(): {
  memories: ReturnType<typeof initialBrktBacktestMemories>;
  deltas: BrktBacktestAllDeltas;
} {
  const memories = initialBrktBacktestMemories();
  const now = Date.UTC(2026, 11, 25);
  const deltas: BrktBacktestAllDeltas = {
    cap5: buildBacktestDelta(memories.cap5, now),
    cap0: buildBacktestDelta(memories.cap0, now),
    cap3: buildBacktestDelta(memories.cap3, now),
    cap3s: buildBacktestDelta(memories.cap3s, now),
  };
  return { memories, deltas };
}

test('brkt.saveBacktest commits cap3s first in its own 2-doc batch and isolates cap0 failures', async () => {
  const { db, committedBatches } = makeBatchFirestore({
    failPaths: new Set(['memory/brktBacktest_cap0']),
  });
  const logs: string[] = [];
  const store = new FirestoreStore(db, (line) => logs.push(line));
  const { memories, deltas } = makeAllDeltas();

  await store.brkt.saveBacktest!(memories, deltas);

  assert.equal(committedBatches.length, 3, 'cap3s, cap5, and cap3 each commit in their own 2-doc batch');
  assert.deepEqual(committedBatches[0], ['memory/brktBacktest_cap3s', 'brktResults/backtestDelta_cap3s']);
  assert.ok(committedBatches.every((paths) => paths.length === 2));
  assert.ok(logs.some((line) => line.includes('Backtest save failed for cap0')));
});

test('brkt.saveBacktest rethrows when cap3s fails and logs warnings for docs over 700 KB', async () => {
  const { db, committedBatches } = makeBatchFirestore({
    failPaths: new Set(['memory/brktBacktest_cap3s']),
  });
  const logs: string[] = [];
  const store = new FirestoreStore(db, (line) => logs.push(line));
  const { memories, deltas } = makeAllDeltas();
  memories.cap3s.books['3_2'].LOW.days.push({
    day: 'x'.repeat(BACKTEST_DOC_WARN_BYTES + 10_000),
    r: 1,
    won: 1,
    lost: 0,
  });

  await assert.rejects(() => store.brkt.saveBacktest!(memories, deltas), /write failed/);
  assert.equal(committedBatches.length, 0, 'stops immediately after cap3s failure');
  assert.ok(
    logs.some(
      (line) => line.includes('memory/brktBacktest_cap3s') && line.includes('approaching 1 MiB limit'),
    ),
  );
  assert.ok(logs.some((line) => line.includes('Backtest save failed for cap3s')));
});

test('FCM sender removes already-delivered alerts before throwing on partial failure and always deletes gone devices', async () => {
  const deletedDocs: string[] = [];
  const db = {
    collection(name: string) {
      assert.equal(name, 'devices');
      return {
        async get() {
          return {
            docs: [
              { id: 'gone-phone', data: () => ({ token: 'tok-gone' }) },
              { id: 'good-phone', data: () => ({ token: 'tok-good' }) },
            ],
          };
        },
      };
    },
    doc(path: string) {
      return {
        async delete() {
          deletedDocs.push(path);
        },
      };
    },
  } as unknown as Firestore;

  let call = 0;
  const send = brktPhoneSender(
    db,
    () => {},
    async () => {
      call++;
      if (call === 1) {
        return {
          responses: [
            {
              success: false,
              error: { code: 'messaging/registration-token-not-registered', message: 'gone' },
            },
            { success: true },
          ],
        };
      }
      return {
        responses: [{ success: false, error: { code: 'messaging/internal-error', message: 'FCM 500' } }],
      };
    },
  );

  const now = Date.UTC(2026, 11, 20, 12, 0, 0);
  const a1 = { ...sampleBrktAlert('entry', now), id: '00000001' };
  const a2 = { ...sampleBrktAlert('entry', now + 1000), id: '00000002' };
  const queue = [a1, a2];

  await assert.rejects(() => send(queue), /FCM 500/);
  assert.deepEqual(
    queue.map((a) => a.id),
    ['00000002'],
    'already-delivered alert is spliced out so retry never duplicates it',
  );
  assert.deepEqual(deletedDocs, ['devices/gone-phone'], 'stale device is still deleted in finally');
});
