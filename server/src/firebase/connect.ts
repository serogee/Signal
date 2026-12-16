import { cert, initializeApp } from 'firebase-admin/app';
import { getFirestore, type Firestore } from 'firebase-admin/firestore';
import { existsSync } from 'node:fs';
import { join } from 'node:path';

export const ROOT = join(import.meta.dirname, '..', '..', '..');
const KEY = join(ROOT, '.local', 'keys', 'service-account.json');

/** Whether the server talks to the local emulators, which cannot send alerts to a phone. */
export const isEmulator = (): boolean => Boolean(process.env.FIRESTORE_EMULATOR_HOST);

export function connect(): Firestore {
  if (isEmulator()) initializeApp({ projectId: 'demo-signal' });
  else if (existsSync(KEY)) initializeApp({ credential: cert(KEY) });
  else throw new Error('The server key is missing. Save it as .local/keys/service-account.json');
  return getFirestore();
}
