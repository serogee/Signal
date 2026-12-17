import type { Firestore } from 'firebase-admin/firestore';
import { getMessaging, type MulticastMessage } from 'firebase-admin/messaging';
import type { Log, Send } from '../run/server.ts';

interface Answer {
  success: boolean;
  error?: { code: string; message: string };
}
type Multicast = (message: MulticastMessage) => Promise<{ responses: Answer[] }>;

const GONE = ['messaging/registration-token-not-registered', 'messaging/invalid-registration-token'];

/**
 * Sends alerts to the phones. The app draws the notification itself, so that the copy buttons and the sounds
 * work, and drops an alert that comes too late.
 */
export function phoneSender(
  db: Firestore,
  log: Log,
  multicast: Multicast = (message) => getMessaging().sendEachForMulticast(message),
): Send {
  return async (alerts) => {
    const phones = (await db.collection('devices').get()).docs;
    if (phones.length === 0) {
      log('No phone is signed in, so no alert was sent');
      return;
    }
    const gone = new Set<string>();
    for (const alert of alerts) {
      const left = phones.filter((phone) => !gone.has(phone.id));
      if (left.length === 0) break;
      const { responses } = await multicast({
        tokens: left.map((phone) => phone.data().token as string),
        data: { alert: JSON.stringify(alert) },
        android: { priority: 'high', ttl: Math.max(0, alert.keepUntil - Date.now()) },
      });
      const failed = responses.filter((r) => !r.success);
      for (const [i, { error }] of responses.entries()) {
        if (!error) continue;
        if (GONE.includes(error.code)) gone.add(left[i].id);
        else log(`An alert was not accepted: ${error.message}`);
      }
      // All of them failed, and not because the phone is gone, so it is worth another try.
      if (failed.length === left.length && failed.some((r) => !GONE.includes(r.error!.code))) {
        throw new Error(failed[0].error!.message);
      }
    }
    for (const id of gone) {
      log('A phone that no longer has the app was removed');
      await db.doc(`devices/${id}`).delete();
    }
  };
}
