import type { DocumentReference, Firestore } from 'firebase-admin/firestore';
import { existsSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import {
  BRKT_CAP_MODES,
  DEFAULT_BRKT_SETTINGS,
  brktBacktestDocPaths,
  brktCapModeOf,
  readBrktSettings,
  writeBrktSettings,
  type BrktCapMode,
  type BrktSettings,
} from '../server/src/brkt/settings.ts';
import { summarizeBrkt } from '../server/src/brkt/summary.ts';
import type { BrktMemory } from '../server/src/brkt/watcher.ts';
import { connect, isEmulator } from '../server/src/firebase/connect.ts';
import { isRunning } from '../server/src/run/single.ts';
import { LOCAL, main, makeLocalFolder, step, Stopped } from './common.ts';

const CLEAR_COLLECTIONS = ['brktTrades', 'brktAlerts', 'brktHistory', 'brktCharts'] as const;
const BACKTEST_MEMORY_DOCS = BRKT_CAP_MODES.map((mode) => ({
  mode,
  path: brktBacktestDocPaths(mode).memoryDoc,
}));
const BACKTEST_DELTA_DOCS = BRKT_CAP_MODES.map((mode) => ({
  mode,
  path: brktBacktestDocPaths(mode).deltaDoc,
}));
const CLEAR_DOCS = [
  'memory/brkt',
  ...BACKTEST_MEMORY_DOCS.map((d) => d.path),
  ...BACKTEST_DELTA_DOCS.map((d) => d.path),
  'live/brkt',
] as const;
const BATCH_LIMIT = 400;

interface Options {
  apply: boolean;
  help: boolean;
}

function parseArgs(argv: string[]): Options {
  let apply = false;
  let help = false;
  for (const arg of argv) {
    if (arg === '--apply') apply = true;
    else if (arg === '--dry-run') apply = false;
    else if (arg === '-h' || arg === '--help') help = true;
    else throw new Stopped(`Unknown flag: ${arg}. Use --dry-run (default) or --apply.`);
  }
  return { apply, help };
}

function printHelp(): void {
  console.log('Usage: node scripts/reset-brkt3.ts [--dry-run | --apply]');
  console.log('');
  console.log('Archives legacy Brkt2 Firestore state to .local/brkt2-archive-YYYYMMDD.json,');
  console.log('clears legacy Brkt runtime docs, normalizes config/brktSettings to locked Brkt3');
  console.log('invariants, and writes a clean zero-trade Brkt3 summary.');
  console.log('');
  console.log('Flags:');
  console.log('  --dry-run   Preview counts and target archive path without writing (default).');
  console.log('  --apply     Write archive backup first, then reset Brkt Firestore state.');
}

function archivePathFor(now: Date): string {
  const yyyy = String(now.getUTCFullYear());
  const mm = String(now.getUTCMonth() + 1).padStart(2, '0');
  const dd = String(now.getUTCDate()).padStart(2, '0');
  const base = join(LOCAL, `brkt2-archive-${yyyy}${mm}${dd}.json`);
  if (!existsSync(base)) return base;
  const hh = String(now.getUTCHours()).padStart(2, '0');
  const mi = String(now.getUTCMinutes()).padStart(2, '0');
  const ss = String(now.getUTCSeconds()).padStart(2, '0');
  return join(LOCAL, `brkt2-archive-${yyyy}${mm}${dd}-${hh}${mi}${ss}.json`);
}

async function deleteRefsInBatches(db: Firestore, refs: DocumentReference[]): Promise<number> {
  let deleted = 0;
  for (let i = 0; i < refs.length; i += BATCH_LIMIT) {
    const chunk = refs.slice(i, i + BATCH_LIMIT);
    const batch = db.batch();
    for (const ref of chunk) batch.delete(ref);
    await batch.commit();
    deleted += chunk.length;
  }
  return deleted;
}

function normalizeSettings(raw: Record<string, unknown> | undefined): {
  settings: BrktSettings;
  usedDefaults: boolean;
} {
  if (!raw) return { settings: DEFAULT_BRKT_SETTINGS, usedDefaults: true };
  try {
    return { settings: readBrktSettings(raw), usedDefaults: false };
  } catch {
    return { settings: DEFAULT_BRKT_SETTINGS, usedDefaults: true };
  }
}

await main(async () => {
  const opts = parseArgs(process.argv.slice(2));
  if (opts.help) {
    printHelp();
    return;
  }

  if (opts.apply && (await isRunning())) {
    throw new Stopped(
      'A server instance is running. Stop it first (npm run server:stop) before using --apply.',
    );
  }

  const now = new Date();
  const db = connect();
  const targetEnv = isEmulator() ? `emulator (${process.env.FIRESTORE_EMULATOR_HOST})` : 'live Firestore';

  step(`Inspect Brkt state on ${targetEnv}`);
  const [
    tradesSnap,
    alertsSnap,
    historySnap,
    chartsSnap,
    settingsDoc,
    summaryDoc,
    memoryDoc,
    liveDoc,
    deltaDocs,
    btMemoryDocs,
  ] = await Promise.all([
    db.collection('brktTrades').get(),
    db.collection('brktAlerts').get(),
    db.collection('brktHistory').get(),
    db.collection('brktCharts').get(),
    db.doc('config/brktSettings').get(),
    db.doc('brktResults/summary').get(),
    db.doc('memory/brkt').get(),
    db.doc('live/brkt').get(),
    Promise.all(BACKTEST_DELTA_DOCS.map((d) => db.doc(d.path).get())),
    Promise.all(BACKTEST_MEMORY_DOCS.map((d) => db.doc(d.path).get())),
  ]);

  const rawSettings = settingsDoc.exists ? settingsDoc.data() : undefined;
  const { settings: normalized, usedDefaults } = normalizeSettings(rawSettings);
  const archiveFile = archivePathFor(now);

  const presentSingleDocs: string[] = [];
  if (memoryDoc.exists) presentSingleDocs.push('memory/brkt');
  BACKTEST_MEMORY_DOCS.forEach((docInfo, idx) => {
    if (btMemoryDocs[idx].exists) presentSingleDocs.push(docInfo.path);
  });
  BACKTEST_DELTA_DOCS.forEach((docInfo, idx) => {
    if (deltaDocs[idx].exists) presentSingleDocs.push(docInfo.path);
  });
  if (liveDoc.exists) presentSingleDocs.push('live/brkt');
  if (summaryDoc.exists) presentSingleDocs.push('brktResults/summary');

  console.log(`Mode: ${opts.apply ? 'APPLY (writes enabled)' : 'DRY RUN (no changes)'}`);
  console.log(`Archive target: ${archiveFile}`);
  console.log(`  brktTrades: ${tradesSnap.size} docs`);
  console.log(`  brktAlerts: ${alertsSnap.size} docs`);
  console.log(`  brktHistory: ${historySnap.size} docs`);
  console.log(`  brktCharts: ${chartsSnap.size} docs`);
  console.log(`  Single docs present: ${presentSingleDocs.join(', ') || 'none'}`);
  console.log(
    `  Normalized config/brktSettings (${usedDefaults ? 'defaults' : 'coerced existing'}): ` +
      `preset=${normalized.atrMult}x/${normalized.rr}R, minConf=${normalized.minConfidence}, ` +
      `cap=${brktCapModeOf(normalized)} (maxOpen=${normalized.maxOpen}, maxPerSide=${normalized.maxPerSide}), ` +
      `list=${normalized.volCoins}+${normalized.spikeCoins}, ` +
      `maxSl=${normalized.maxSl * 100}%, altFilter=${normalized.altFilter}, ` +
      `btcFilter=${normalized.btcFilter}, btcRiseFilter=${normalized.btcRiseFilter}`,
  );
  console.log('  Untouched: all V5 collections and config/brktWatchlist');

  if (!opts.apply) {
    console.log('\nDry run complete. Re-run with --apply to archive and reset Brkt state.');
    return;
  }

  step('Write archive backup before reset');
  makeLocalFolder();
  const brktResultsBacktestDeltas = {} as Record<BrktCapMode, Record<string, unknown> | null>;
  BACKTEST_DELTA_DOCS.forEach(({ mode }, idx) => {
    brktResultsBacktestDeltas[mode] = deltaDocs[idx].exists ? (deltaDocs[idx].data() ?? null) : null;
  });
  const memoryBrktBacktests = {} as Record<BrktCapMode, Record<string, unknown> | null>;
  BACKTEST_MEMORY_DOCS.forEach(({ mode }, idx) => {
    memoryBrktBacktests[mode] = btMemoryDocs[idx].exists ? (btMemoryDocs[idx].data() ?? null) : null;
  });
  const payload = {
    archivedAt: now.toISOString(),
    configBrktSettings: rawSettings ?? null,
    brktResultsSummary: summaryDoc.exists ? (summaryDoc.data() ?? null) : null,
    brktResultsBacktestDelta: brktResultsBacktestDeltas.cap5,
    brktResultsBacktestDeltas,
    memoryBrkt: memoryDoc.exists ? (memoryDoc.data() ?? null) : null,
    memoryBrktBacktest: memoryBrktBacktests.cap5,
    memoryBrktBacktests,
    brktTrades: tradesSnap.docs.map((doc) => ({ id: doc.id, ...doc.data() })),
  };
  writeFileSync(archiveFile, `${JSON.stringify(payload, null, 2)}\n`, 'utf8');
  console.log(`Saved backup with ${tradesSnap.size} trade(s) to ${archiveFile}`);

  step('Clear legacy Brkt collections and checkpoints');
  const refsToDelete: DocumentReference[] = [
    ...tradesSnap.docs.map((d) => d.ref),
    ...alertsSnap.docs.map((d) => d.ref),
    ...historySnap.docs.map((d) => d.ref),
    ...chartsSnap.docs.map((d) => d.ref),
    ...CLEAR_DOCS.map((path) => db.doc(path)),
  ];
  const deleted = await deleteRefsInBatches(db, refsToDelete);
  console.log(
    `Deleted ${deleted} document reference(s) across ${CLEAR_COLLECTIONS.join(', ')} and ${CLEAR_DOCS.join(', ')}.`,
  );

  step('Write normalized Brkt3 settings, clean memory, and zero-trade summary');
  const cleanSummary = summarizeBrkt([], normalized, now.getTime());
  // Preserve brkt2SettingsMigrated so an explicit Off (maxOpen: 0) cap is not overwritten back to Cap 5 on restart.
  const cleanMemory: BrktMemory = {
    alertNumber: 0,
    lastScanDay: 0,
    coins: {},
    unsent: [],
    brkt2SettingsMigrated: true,
  };
  const batch = db.batch();
  batch.set(db.doc('config/brktSettings'), writeBrktSettings(normalized));
  batch.set(db.doc('brktResults/summary'), cleanSummary);
  batch.set(db.doc('memory/brkt'), { json: JSON.stringify(cleanMemory) });
  await batch.commit();

  console.log('Brkt3 reset complete.');
  console.log(
    'Start or restart the server (npm run server:run) to seed Brkt3 backtest sync from 2026-12-24.',
  );
});
