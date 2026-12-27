import {
  applicationDefault,
  deleteApp,
  getApps,
  initializeApp,
  type App,
  type AppOptions,
} from 'firebase-admin/app';
import { getFirestore, type Firestore } from 'firebase-admin/firestore';
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';

export const ROOT = join(import.meta.dirname, '..', '..', '..');
const KEY = join(ROOT, '.local', 'keys', 'service-account.json');
const TERMINATE_TIMEOUT_MS = 5_000;

/**
 * gRPC HTTP/2 keepalive prevents Windows network interface switches (e.g. mobile data <-> Wi-Fi)
 * from leaving @google-cloud/firestore wedged on a silent half-open TCP socket forever.
 */
export const FIRESTORE_GRPC_OPTIONS = {
  'grpc.keepalive_time_ms': 60_000,
  'grpc.keepalive_timeout_ms': 10_000,
  'grpc.keepalive_permit_without_calls': 0,
  'grpc.max_reconnect_backoff_ms': 5_000,
} as const;

/** Whether the server talks to the local emulators, which cannot send alerts to a phone. */
export const isEmulator = (): boolean => Boolean(process.env.FIRESTORE_EMULATOR_HOST);

let firestoreSeq = 0;
let activeFirestore: { app: App; db: Firestore } | null = null;

function appOptions(): AppOptions {
  if (isEmulator()) return { projectId: 'demo-signal' };
  if (!existsSync(KEY)) {
    throw new Error('The server key is missing. Save it as .local/keys/service-account.json');
  }
  const account = JSON.parse(readFileSync(KEY, 'utf8')) as { project_id?: unknown };
  if (typeof account.project_id !== 'string' || !account.project_id) {
    throw new Error('The server key in .local/keys/service-account.json is missing project_id.');
  }
  process.env.GOOGLE_APPLICATION_CREDENTIALS = KEY;
  return { credential: applicationDefault(), projectId: account.project_id };
}

function ensureDefaultApp(options: AppOptions): void {
  if (!getApps().some((app) => app.name === '[DEFAULT]')) {
    initializeApp(options);
  }
}

function createFreshFirestore(options: AppOptions): { app: App; db: Firestore } {
  const app = initializeApp(options, `firestore-${++firestoreSeq}`);
  const db = getFirestore(app);
  db.settings({ grpcOptions: { ...FIRESTORE_GRPC_OPTIONS } });
  return { app, db };
}

export function connect(): Firestore {
  const options = appOptions();
  ensureDefaultApp(options);
  if (activeFirestore) return activeFirestore.db;
  activeFirestore = createFreshFirestore(options);
  return activeFirestore.db;
}

function settleWithin(work: Promise<unknown>, timeoutMs: number): Promise<void> {
  let timer: NodeJS.Timeout;
  const limit = new Promise<void>((resolve) => {
    timer = setTimeout(resolve, timeoutMs);
    timer.unref();
  });
  return Promise.race([
    work.then(
      () => {},
      () => {},
    ),
    limit,
  ]).finally(() => clearTimeout(timer));
}

/** Terminates a stalled Firestore gRPC client and opens a fresh instance with clean sockets and DNS. */
export async function reconnectFirestore(): Promise<Firestore> {
  const options = appOptions();
  ensureDefaultApp(options);
  const previous = activeFirestore;
  const next = createFreshFirestore(options);
  activeFirestore = next;
  if (previous) {
    await settleWithin(previous.db.terminate(), TERMINATE_TIMEOUT_MS);
    await settleWithin(deleteApp(previous.app), TERMINATE_TIMEOUT_MS);
  }
  return next.db;
}

/** Terminates the active named Firestore client and deletes its Firebase app handle. */
export async function closeFirestore(): Promise<void> {
  const current = activeFirestore;
  activeFirestore = null;
  if (!current) return;
  await settleWithin(current.db.terminate(), TERMINATE_TIMEOUT_MS);
  await settleWithin(deleteApp(current.app), TERMINATE_TIMEOUT_MS);
}
