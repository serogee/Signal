import type { Firestore } from 'firebase-admin/firestore';
import { getMessaging, type MulticastMessage } from 'firebase-admin/messaging';
import type { SendBotAlerts } from '../bot/store.ts';
import type { BotAlertDocument } from '../bot/types.ts';
import type { BrktAlert } from '../brkt/alerts.ts';
import { tagLog, type LogTag } from '../run/log.ts';
import type { Log, Send, SendBrkt } from '../run/server.ts';

interface Answer {
  success: boolean;
  error?: { code: string; message: string };
}
type Multicast = (message: MulticastMessage) => Promise<{ responses: Answer[] }>;

const GONE = ['messaging/registration-token-not-registered', 'messaging/invalid-registration-token'];

type DbSource = Firestore | (() => Firestore);

const resolveDb = (source: DbSource): Firestore => (typeof source === 'function' ? source() : source);

function makeSender<T extends { keepUntil: number }>(
  dbSource: DbSource,
  log: Log,
  tag: LogTag,
  field: 'alert' | 'brktAlert' | 'brktBotAlert',
  multicast: Multicast = (message) => getMessaging().sendEachForMulticast(message),
): (alerts: T[]) => Promise<void> {
  const scopedLog = tagLog(log, tag);
  const serverLog = tagLog(log, 'Server');
  return async (alerts) => {
    const db = resolveDb(dbSource);
    const phones = (await db.collection('devices').get()).docs;
    if (phones.length === 0) {
      scopedLog('No phone is signed in, so no alert was sent');
      return;
    }
    const gone = new Set<string>();
    let sentCount = 0;
    try {
      for (const alert of alerts) {
        const left = phones.filter((phone) => !gone.has(phone.id));
        if (left.length === 0) break;
        const { responses } = await multicast({
          tokens: left.map((phone) => phone.data().token as string),
          data: { [field]: JSON.stringify(alert) },
          android: { priority: 'high', ttl: Math.max(0, alert.keepUntil - Date.now()) },
        });
        const failed = responses.filter((r) => !r.success);
        for (const [i, { error }] of responses.entries()) {
          if (!error) continue;
          if (GONE.includes(error.code)) gone.add(left[i].id);
          else scopedLog(`An alert was not accepted: ${error.message}`);
        }
        // All of them failed, and not because the phone is gone, so it is worth another try.
        if (failed.length === left.length && failed.some((r) => !GONE.includes(r.error!.code))) {
          throw new Error(failed[0].error!.message);
        }
        sentCount++;
      }
    } catch (error) {
      if (sentCount > 0) alerts.splice(0, sentCount);
      throw error;
    } finally {
      for (const id of gone) {
        serverLog('A phone that no longer has the app was removed');
        try {
          await resolveDb(dbSource).doc(`devices/${id}`).delete();
        } catch (error) {
          serverLog(
            `Could not remove gone device: ${error instanceof Error ? error.message : String(error)}`,
          );
        }
      }
    }
  };
}

/**
 * Sends V5 alerts to the phones. The app draws the notification itself, so that the copy buttons and the sounds
 * work, and drops an alert that comes too late.
 */
export const phoneSender = (db: DbSource, log: Log, multicast?: Multicast): Send =>
  makeSender(db, log, 'V5', 'alert', multicast);

/** Sends isolated Brkt alerts under the separate brktAlert FCM payload key. */
export const brktPhoneSender = (db: DbSource, log: Log, multicast?: Multicast): SendBrkt =>
  makeSender<BrktAlert>(db, log, 'Brkt3', 'brktAlert', multicast);

/** Sends isolated Brkt3 Bot pushes under the separate brktBotAlert FCM payload key (< 4 KB). */
export const brktBotPhoneSender = (db: DbSource, log: Log, multicast?: Multicast): SendBotAlerts =>
  makeSender<BotAlertDocument>(db, log, 'Brkt3', 'brktBotAlert', multicast);
