import assert from 'node:assert/strict';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { test } from 'node:test';
import type { V5BacktestDeltaDocument } from '../src/results/backtest-sync.ts';
import type { ScanProgress } from '../src/run/scan-progress.ts';
import { sampleBrktBotDocuments } from './support/sample-brkt-bot.ts';
import { sampleBrktDocuments } from './support/sample-brkt.ts';
import { SAMPLE_TIME, sampleChanges } from './support/sample-changes.ts';

const FOLDER = join(import.meta.dirname, '..', '..', 'contract');

/** Bytes are written as {"bytes": "<base64>"}, because JSON has no bytes. */
const toJson = (document: object): string =>
  `${JSON.stringify(
    document,
    (_, value) => (value instanceof Uint8Array ? { bytes: Buffer.from(value).toString('base64') } : value),
    2,
  )}\n`;

// The app tests read these files. After a wanted change: UPDATE_CONTRACT=1 npm test, then update the app.
test('the documents for the app match contract/', async (t) => {
  // The periods of the results start at local midnight, so the files need one time zone.
  process.env.TZ = 'UTC';
  const { live, charts, scan, results, history, alerts } = await sampleChanges(t);
  const [symbol, lines] = Object.entries(charts.get(1)!.coins)[0];
  const types = new Map(alerts.map((alert) => [alert.type, alert]));
  const progress: ScanProgress = { request: SAMPLE_TIME, state: 'SCANNING', done: 12, total: 21 };
  const v5BacktestDelta: V5BacktestDeltaDocument = {
    throughDate: '2026-12-23',
    updatedAt: SAMPLE_TIME,
    lists: {
      '2_2': {
        maxDd: 130.15,
        days: [{ day: '2026-12-23', r: 1.95, won: 1, lost: 0 }],
        trades: [
          {
            symbol: 'SKYAIUSDT',
            side: 'LONG',
            kind: 'volatile',
            openedAt: 1_797_983_639_999,
            closedAt: 1_798_014_659_999,
            entry: 0.12635,
            slPct: 0.04,
            priceR: 1.97,
            fundingR: -0.02,
            netR: 1.95,
            won: true,
            exitWon: true,
          },
        ],
      },
      '2_1': {
        maxDd: 110.87,
        days: [{ day: '2026-12-23', r: 1.95, won: 1, lost: 0 }],
        trades: [
          {
            symbol: 'SKYAIUSDT',
            side: 'LONG',
            kind: 'volatile',
            openedAt: 1_797_983_639_999,
            closedAt: 1_798_014_659_999,
            entry: 0.12635,
            slPct: 0.04,
            priceR: 1.97,
            fundingR: -0.02,
            netR: 1.95,
            won: true,
            exitWon: true,
          },
        ],
      },
    },
  };
  const documents = {
    'live-coins': live,
    'charts-1': { ...charts.get(1), coins: { [symbol]: lines } },
    'scan-latest': scan!.document,
    'scan-progress': progress,
    'results-summary': results!,
    'v5-backtest-delta': v5BacktestDelta,
    history: history.get('COIN0USDT')!,
    alerts: [...types.values()],
  };
  for (const [name, document] of Object.entries(documents)) {
    const file = join(FOLDER, `${name}.json`);
    if (process.env.UPDATE_CONTRACT) {
      mkdirSync(FOLDER, { recursive: true });
      writeFileSync(file, toJson(document));
    }
    assert.equal(toJson(document), readFileSync(file, 'utf8'), `contract/${name}.json is different`);
  }
});

test('the Brkt documents for the app match contract/', () => {
  process.env.TZ = 'UTC';
  const { live, chart1, history, results, alerts, backtestDelta } = sampleBrktDocuments();
  const documents = {
    'live-brkt': live,
    'brkt-charts-1': chart1,
    'brkt-history': history,
    'brkt-results-summary': results,
    'brkt-alerts': alerts,
    'brkt-backtest-delta': backtestDelta,
  };
  for (const [name, document] of Object.entries(documents)) {
    const file = join(FOLDER, `${name}.json`);
    if (process.env.UPDATE_CONTRACT) {
      mkdirSync(FOLDER, { recursive: true });
      writeFileSync(file, toJson(document));
    }
    assert.equal(toJson(document), readFileSync(file, 'utf8'), `contract/${name}.json is different`);
  }
});

test('the Brkt Bot documents for the app match contract/', () => {
  process.env.TZ = 'UTC';
  const { status, results, alerts } = sampleBrktBotDocuments();
  const documents = {
    'brkt-bot-status': status,
    'brkt-bot-results': results,
    'brkt-bot-alerts': alerts,
  };
  for (const [name, document] of Object.entries(documents)) {
    const file = join(FOLDER, `${name}.json`);
    if (process.env.UPDATE_CONTRACT) {
      mkdirSync(FOLDER, { recursive: true });
      writeFileSync(file, toJson(document));
    }
    assert.equal(toJson(document), readFileSync(file, 'utf8'), `contract/${name}.json is different`);
  }
});
