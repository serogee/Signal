import type { Alert } from './alerts.ts';

const DAY = 86_400_000;
const ORDER = { entry: 0.02517, stopLoss: 0.02617, takeProfit: 0.02316 };
const NO_ORDER = { entry: null, stopLoss: null, takeProfit: null };

const SAMPLES: Record<string, Partial<Alert>> = {
  place: { type: 'PLACE', ...ORDER },
  move: { type: 'MOVE', entry: 0.02521, stopLoss: 0.02621, takeProfit: 0.02319, from: 0.02517 },
  remove: { type: 'REMOVE', entry: 0.02517, text: '15m MACD is above 0' },
  triggered: { type: 'TRIGGERED', ...ORDER },
  takeProfit: { type: 'TAKE_PROFIT', ...ORDER, r: 1.97, dollars: 0.79, won: true, text: 'Target hit' },
  stopLoss: { type: 'STOP_LOSS', ...ORDER, r: -1.05, dollars: -0.42, won: false, text: 'Stop hit' },
  almost: { type: 'ALMOST', entry: 0.02517, text: '15m MACD is above 0' },
  test: { type: 'TEST', symbol: null, side: null },
};

export const SAMPLE_NAMES = Object.keys(SAMPLES);

/** A made-up alert for trying out the phone. Number 0 means that the app always shows it. */
export function sampleAlert(name: string, now: number): Alert {
  const sample = SAMPLES[name];
  if (!sample) throw new Error(`Use one of: ${SAMPLE_NAMES.join(', ')}`);
  return {
    ...{
      id: `sample-${now}`,
      number: 0,
      type: 'TEST',
      time: now,
      expiresAt: now + DAY,
      keepUntil: now + DAY,
      notify: true,
    },
    ...{
      symbol: 'KAIAUSDT',
      side: 'SHORT',
      ...NO_ORDER,
      from: null,
      r: null,
      dollars: null,
      won: null,
      text: null,
      decimals: 5,
    },
    ...sample,
  };
}
