import { parentPort, workerData } from 'node:worker_threads';
import { readArchiveFile } from '../binance/archive.ts';
import type { Candle } from '../strategy/candles.ts';
import { replay, type ReplayInput } from './replay.ts';

/** A year takes seconds to calculate, so it runs in its own thread and never holds up the checks. */
export interface ReplayJob extends Omit<ReplayInput, 'candles'> {
  files: string[];
  /** The candles after the last file. */
  recent: Candle[];
}

const { files, recent, ...input } = workerData as ReplayJob;
const candles = files.flatMap(readArchiveFile).concat(recent);
candles.sort((a, b) => a.openTime - b.openTime);
parentPort!.postMessage(
  replay({ ...input, candles: candles.filter((c, i) => c.openTime !== candles[i - 1]?.openTime) }),
);
