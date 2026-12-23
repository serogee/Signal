import {
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  renameSync,
  rmSync,
  statSync,
  utimesSync,
  writeFileSync,
} from 'node:fs';
import { join } from 'node:path';
import { inflateRawSync } from 'node:zlib';
import { parseCandle, type Candle, type RawCandle } from '../strategy/candles.ts';
import { pool } from './client.ts';

// Binance publishes old candles as files. They do not count toward the request limit of this address.
const FILES = 'https://data.binance.vision/data/futures/um';
const DAY = 86_400_000;
const KEEP_UNUSED = 3 * DAY;

/** A file of one-minute candles. [until] is the first moment after it. */
interface ArchiveFile {
  path: string;
  until: number;
}

const dayText = (time: number): string => new Date(time).toISOString().slice(0, 10);
const nextMonth = (time: number): number => {
  const date = new Date(time);
  return Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + 1);
};

/** Downloads the files of one-minute candles of a coin and keeps them on the disk. */
export class Archive {
  private readonly folder: string;

  constructor(folder: string) {
    this.folder = folder;
  }

  /**
   * The files from the month of [from] up to yesterday. A month that has no file yet is read day by day. Files from
   * before the coin was listed do not exist, so they are left out.
   */
  async files(symbol: string, from: number, now: number): Promise<ArchiveFile[]> {
    this.deleteUnused(now);
    const first = new Date(from);
    const months: number[] = [];
    for (let m = Date.UTC(first.getUTCFullYear(), first.getUTCMonth()); m < now; m = nextMonth(m))
      months.push(m);
    const found = await pool(months, 4, async (month) => {
      const until = nextMonth(month);
      const name = `${symbol}-1m-${dayText(month).slice(0, 7)}.zip`;
      if (until <= now) {
        const path = await this.file(`monthly/klines/${symbol}/1m/${name}`, name);
        if (path) return [{ path, until }];
      }
      // The file of a month comes out a few days after its end.
      if (now - until > 10 * DAY) return [];
      const days: number[] = [];
      for (let day = month; day < Math.min(until, now - DAY); day += DAY) days.push(day);
      return pool(days, 4, async (day) => {
        const dayName = `${symbol}-1m-${dayText(day)}.zip`;
        const path = await this.file(`daily/klines/${symbol}/1m/${dayName}`, dayName);
        return path ? { path, until: day + DAY } : null;
      });
    });
    return found.flat().filter((file) => file !== null);
  }

  /** Returns where the file is, or null when Binance has no such file. */
  private async file(address: string, name: string): Promise<string | null> {
    const path = join(this.folder, name);
    if (existsSync(path)) {
      const now = new Date();
      utimesSync(path, now, now);
      return path;
    }
    const response = await fetch(`${FILES}/${address}`, { signal: AbortSignal.timeout(60_000) });
    if (response.status === 404) return null;
    if (!response.ok) throw new Error(`Binance's files answered ${response.status} (${name})`);
    const bytes = Buffer.from(await response.arrayBuffer());
    mkdirSync(this.folder, { recursive: true });
    // Renamed when it is complete, so that a stopped download never looks like a file.
    writeFileSync(`${path}.part`, bytes);
    renameSync(`${path}.part`, path);
    return path;
  }

  /** About 20 MB for each coin, so the files of coins that left the list go after a few days. */
  private deleteUnused(now: number): void {
    if (!existsSync(this.folder)) return;
    for (const name of readdirSync(this.folder)) {
      const path = join(this.folder, name);
      if (now - statSync(path).mtimeMs > KEEP_UNUSED) rmSync(path, { force: true });
    }
  }
}

const CENTRAL_ENTRY = Buffer.from([0x50, 0x4b, 1, 2]);

/** Reads the only file in a zip. */
export function unzip(bytes: Buffer): string {
  const entry = bytes.lastIndexOf(CENTRAL_ENTRY);
  if (entry < 0) throw new Error('This is not a zip file.');
  const size = bytes.readUInt32LE(entry + 20);
  const start = bytes.readUInt32LE(entry + 42);
  const data = start + 30 + bytes.readUInt16LE(start + 26) + bytes.readUInt16LE(start + 28);
  return inflateRawSync(bytes.subarray(data, data + size)).toString();
}

/** The candles of one downloaded file. Some files start with a line of names. */
export function readArchiveFile(path: string): Candle[] {
  const lines = unzip(readFileSync(path)).split('\n');
  return lines
    .filter((line) => /^\d/.test(line))
    .map((line) => {
      const [openTime, open, high, low, close, volume, closeTime, quoteVolume] = line.split(',');
      const raw: RawCandle = [+openTime, open, high, low, close, volume, +closeTime, quoteVolume];
      return parseCandle(raw);
    });
}
