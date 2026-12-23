import { setTimeout as wait } from 'node:timers/promises';
import { parseCandle, type Candle, type RawCandle } from '../strategy/candles.ts';
import type { SymbolInfo } from '../scan/pick-coins.ts';
import { unzip } from './archive.ts';

const API = 'https://fapi.binance.com';
const VISION_METRICS = 'https://data.binance.vision/data/futures/um/daily/metrics';
const HOUR = 3_600_000;
const TRIES = 3;

/** No request is sent before this time, because asking again makes a ban longer. */
let pausedUntil = 0;

// Binance allows 2400 a minute for each address. A VPN shares its address, so others can use most of it.
const SCAN_LIMIT = 1900;
let used = { weight: 0, until: 0 };

/** When Binance starts to count from 0 again. Its own clock counts, because the one here can be ahead. */
function nextMinute(response: Response): number {
  const clock = Date.parse(response.headers.get('date') ?? '') || Date.now();
  // The header has no parts of a second, so there is one more.
  return Date.now() + 60_000 - (clock % 60_000) + 1000;
}

const MEANING: Record<number, string> = {
  418: 'too many requests, so this address is banned for a while',
  429: 'too many requests',
  451: 'it does not serve this country or host',
};

async function get<T>(path: string): Promise<T> {
  const name = path.split('?')[0];
  for (let attempt = 1; ; attempt++) {
    if (Date.now() < pausedUntil) {
      throw new Error(
        `Waiting until ${new Date(pausedUntil).toLocaleTimeString()} before asking Binance again`,
      );
    }
    let failure: string;
    try {
      const response = await fetch(API + path, { signal: AbortSignal.timeout(10_000) });
      used = {
        weight: Number(response.headers.get('x-mbx-used-weight-1m')),
        until: nextMinute(response),
      };
      if (response.ok) return (await response.json()) as T;
      const { status } = response;
      failure = `Binance answered ${status}${MEANING[status] ? `: ${MEANING[status]}` : ''}`;
      if (status === 429 || status === 418) {
        pausedUntil = Date.now() + (Number(response.headers.get('retry-after')) || 60) * 1000;
      }
      // Other 4xx answers never change, so only a problem at Binance is tried again.
      if (status < 500) attempt = TRIES;
    } catch (error) {
      failure = `Binance could not be reached: ${error instanceof Error ? error.message : error}`;
    }
    if (attempt >= TRIES) throw new Error(`${failure} (${name})`);
    await wait(attempt * 500);
  }
}

/** Waits for the next minute when this address has used a lot, so that a scan never blocks the checks. */
export async function waitForRoom(): Promise<void> {
  while (used.weight > SCAN_LIMIT && Date.now() < used.until) await wait(1000);
}

/** For tests. */
export function resetLimits(): void {
  pausedUntil = 0;
  used = { weight: 0, until: 0 };
}

export interface CandleRequest {
  symbol: string;
  interval: string;
  limit: number;
  startTime?: number;
  endTime?: number;
}

export async function fetchCandles(request: CandleRequest): Promise<Candle[]> {
  const query = new URLSearchParams();
  for (const [name, value] of Object.entries(request))
    if (value !== undefined) query.set(name, String(value));
  return (await get<RawCandle[]>(`/fapi/v1/klines?${query}`)).map(parseCandle);
}

export interface FundingRate {
  fundingTime: number;
  fundingRate: number;
}

export interface LiveFunding {
  rate: number;
  intervalHours: number;
  nextTime: number;
}

interface RawPremiumIndex {
  symbol: string;
  lastFundingRate?: string;
  nextFundingTime?: number;
}

interface RawFundingInfo {
  symbol: string;
  fundingIntervalHours?: number;
}

export async function fetchFundingRates(
  symbol: string,
  startTime: number,
  endTime: number,
): Promise<FundingRate[]> {
  const query = new URLSearchParams({
    symbol,
    startTime: String(startTime),
    endTime: String(endTime),
    limit: '1000',
  });
  const rows = await get<{ fundingTime: number; fundingRate: string }[]>(`/fapi/v1/fundingRate?${query}`);
  return rows.map((row) => ({ fundingTime: row.fundingTime, fundingRate: Number(row.fundingRate) }));
}

export interface GlobalLongShortRatio {
  timestamp: number;
  longShortRatio: number;
}

/**
 * Fetches hourly Binance USD-M Futures Global Account Long/Short ratios (available for the recent ~30 days).
 * Uses GET /futures/data/globalLongShortAccountRatio with period=1h.
 */
export async function fetchGlobalLongShortRatio(
  symbol: string,
  startTime?: number,
  endTime?: number,
  limit = 500,
): Promise<GlobalLongShortRatio[]> {
  const query = new URLSearchParams({
    symbol,
    period: '1h',
    limit: String(Math.max(1, Math.min(500, limit))),
  });
  if (startTime !== undefined) query.set('startTime', String(startTime));
  if (endTime !== undefined) query.set('endTime', String(endTime));
  const rows = await get<{ timestamp: number | string; longShortRatio: string }[]>(
    `/futures/data/globalLongShortAccountRatio?${query}`,
  );
  return rows
    .map((row) => ({ timestamp: Number(row.timestamp), longShortRatio: Number(row.longShortRatio) }))
    .filter(
      (row) =>
        Number.isFinite(row.timestamp) && Number.isFinite(row.longShortRatio) && row.longShortRatio > 0,
    )
    .sort((a, b) => a.timestamp - b.timestamp);
}

const visionMetricsCache = new Map<string, Map<number, number>>();
const VISION_CACHE_MAX = 400;

/**
 * Parses a Binance Vision daily metrics CSV and aggregates column 6 (count_long_short_ratio) into 1h buckets
 * using the finite row with the maximum create_time per hour (handling unsorted 2026 Vision CSVs).
 * Returns keys shifted by +1h (= signalBarOpenTime t) so lookup map.get(t) reads Vision bucket t - 1h (:55, 65m
 * before bar close), matching REST period=1h timestamp === t (60m before bar close).
 */
export function parseVisionDailyMetricsCsv(csvText: string): Map<number, number> {
  const best = new Map<number, { time: number; value: number }>();
  const lines = csvText.split('\n');
  for (const raw of lines) {
    const line = raw.trim();
    if (!line || line.startsWith('create_time')) continue;
    const cols = line.split(',');
    if (cols.length < 7) continue;
    const rawTime = cols[0].trim();
    const ts = /^\d+$/.test(rawTime) ? Number(rawTime) : Date.parse(rawTime.replace(' ', 'T') + 'Z');
    const ratio = Number(cols[6]);
    if (!Number.isFinite(ts) || !Number.isFinite(ratio) || ratio <= 0) continue;
    const bucket = Math.floor(ts / HOUR) * HOUR;
    const prev = best.get(bucket);
    if (!prev || ts >= prev.time) best.set(bucket, { time: ts, value: ratio });
  }
  const out = new Map<number, number>();
  for (const [bucket, entry] of best) out.set(bucket + HOUR, entry.value);
  return out;
}

/** Downloads one UTC day of Binance Vision daily metrics keyed by signalBarOpenTime (bucket + 1h), cached in memory. */
export async function fetchVisionDailyLongShort(
  symbol: string,
  dayStr: string,
): Promise<Map<number, number>> {
  const key = `${symbol}:${dayStr}`;
  const cached = visionMetricsCache.get(key);
  if (cached) return cached;
  const url = `${VISION_METRICS}/${symbol}/${symbol}-metrics-${dayStr}.zip`;
  let map = new Map<number, number>();
  try {
    const response = await fetch(url, { signal: AbortSignal.timeout(20_000) });
    if (response.ok) {
      const bytes = Buffer.from(await response.arrayBuffer());
      map = parseVisionDailyMetricsCsv(unzip(bytes));
    }
  } catch {
    // Missing or unreachable Vision day fails closed to an empty map.
  }
  if (visionMetricsCache.size >= VISION_CACHE_MAX) {
    const oldest = visionMetricsCache.keys().next().value;
    if (oldest !== undefined) visionMetricsCache.delete(oldest);
  }
  visionMetricsCache.set(key, map);
  return map;
}

const DAY_MS = 86_400_000;
const REST_LS_WINDOW = 28 * DAY_MS;

/**
 * Fetches Global Account L/S ratios keyed by signal bar open time [t] for a set of target bar open times.
 * Uses Binance REST period=1h (timestamp === t) for bars within 28 days of [now], and Binance Vision daily metrics
 * (UTC day of t - 1h, automatically handling the 00:00 UTC midnight boundary) for older bars.
 */
export async function fetchLongShortForSignalBars(
  symbol: string,
  barOpenTimes: number[],
  now: number,
  restFetcher: (
    symbol: string,
    startTime?: number,
    endTime?: number,
    limit?: number,
  ) => Promise<GlobalLongShortRatio[]> = fetchGlobalLongShortRatio,
  visionFetcher: (symbol: string, dayStr: string) => Promise<Map<number, number>> = fetchVisionDailyLongShort,
): Promise<Map<number, number>> {
  const out = new Map<number, number>();
  if (barOpenTimes.length === 0) return out;
  const recentCut = now - REST_LS_WINDOW;
  const recent: number[] = [];
  const visionDays = new Set<string>();
  for (const t of barOpenTimes) {
    if (t >= recentCut) recent.push(t);
    else visionDays.add(new Date(t - HOUR).toISOString().slice(0, 10));
  }
  if (recent.length > 0) {
    const minT = Math.min(...recent);
    const maxT = Math.max(...recent);
    try {
      await waitForRoom();
      const rows = await restFetcher(symbol, minT, maxT, 500);
      for (const row of rows) out.set(row.timestamp, row.longShortRatio);
    } catch {
      // Fall back to Vision for any recent bar missing from REST.
      for (const t of recent) visionDays.add(new Date(t - HOUR).toISOString().slice(0, 10));
    }
    // Patch any recent bar that REST did not cover (e.g. >500h span or boundary) via Vision.
    for (const t of recent) {
      if (!out.has(t) && t < now - 2 * DAY_MS) {
        visionDays.add(new Date(t - HOUR).toISOString().slice(0, 10));
      }
    }
  }
  for (const dayStr of visionDays) {
    const dayMap = await visionFetcher(symbol, dayStr);
    for (const [barTime, ratio] of dayMap) {
      if (!out.has(barTime)) out.set(barTime, ratio);
    }
  }
  return out;
}

export const fetchSymbols = async (): Promise<SymbolInfo[]> =>
  (await get<{ symbols: SymbolInfo[] }>('/fapi/v1/exchangeInfo')).symbols;

export const fetchTime = async (): Promise<number> =>
  (await get<{ serverTime: number }>('/fapi/v1/time')).serverTime;

const PREMIUM_INDEX_TTL = 55_000;
const FUNDING_INFO_TTL = 6 * HOUR;
const DEFAULT_FUNDING_INTERVAL_HOURS = 8;

let cachedPremiumAt = 0;
let cachedPremium: Map<string, { rate: number; nextTime: number }> = new Map();
let cachedFundingInfoAt = 0;
let cachedFundingInfo: Map<string, number> = new Map();

export function clearLiveFundingCache(): void {
  cachedPremiumAt = 0;
  cachedPremium = new Map();
  cachedFundingInfoAt = 0;
  cachedFundingInfo = new Map();
}

/** Fetches live funding rate and next funding timestamp for all USDT-M symbols in one weight-10 call. */
export async function fetchPremiumIndex(): Promise<Map<string, { rate: number; nextTime: number }>> {
  const rows = await get<RawPremiumIndex[]>('/fapi/v1/premiumIndex');
  const out = new Map<string, { rate: number; nextTime: number }>();
  for (const row of rows) {
    const rate = Number(row.lastFundingRate);
    const nextTime = Number(row.nextFundingTime);
    if (!row.symbol || !Number.isFinite(rate) || !Number.isFinite(nextTime) || nextTime <= 0) continue;
    out.set(row.symbol, { rate, nextTime });
  }
  return out;
}

/** Fetches non-default funding settlement intervals (1h, 4h, 8h) for all USDT-M symbols in one weight-1 call. */
export async function fetchFundingInfo(): Promise<Map<string, number>> {
  const rows = await get<RawFundingInfo[]>('/fapi/v1/fundingInfo');
  const out = new Map<string, number>();
  for (const row of rows) {
    const hours = Number(row.fundingIntervalHours);
    if (!row.symbol || !Number.isFinite(hours) || hours <= 0) continue;
    out.set(row.symbol, hours);
  }
  return out;
}

/**
 * Returns a cached map of live funding snapshots across all USDT-M perpetuals (premiumIndex ~60s, fundingInfo ~6h,
 * defaulting absent symbols to 8h). Never throws so transient Binance funding hiccups cannot block strategy checks.
 */
export async function fetchLiveFundingMap(now = Date.now()): Promise<Map<string, LiveFunding>> {
  if (cachedFundingInfoAt === 0 || Math.abs(now - cachedFundingInfoAt) >= FUNDING_INFO_TTL) {
    try {
      cachedFundingInfo = await fetchFundingInfo();
      cachedFundingInfoAt = now;
    } catch {
      // Keep last cached intervals (or empty map defaulting to 8h).
    }
  }
  if (cachedPremiumAt === 0 || Math.abs(now - cachedPremiumAt) >= PREMIUM_INDEX_TTL) {
    try {
      cachedPremium = await fetchPremiumIndex();
      cachedPremiumAt = now;
    } catch {
      // Keep last cached rates (or empty map).
    }
  }
  const out = new Map<string, LiveFunding>();
  for (const [symbol, { rate, nextTime }] of cachedPremium) {
    out.set(symbol, {
      rate,
      intervalHours: cachedFundingInfo.get(symbol) ?? DEFAULT_FUNDING_INTERVAL_HOURS,
      nextTime,
    });
  }
  return out;
}

/** Runs [work] on every item, at most [size] at a time, and keeps the order of the results. A failure stops it. */
export async function pool<T, R>(items: T[], size: number, work: (item: T) => Promise<R>): Promise<R[]> {
  const results = new Array<R>(items.length);
  let next = 0;
  const worker = async () => {
    while (next < items.length) {
      const i = next++;
      try {
        results[i] = await work(items[i]);
      } catch (error) {
        next = items.length;
        throw error;
      }
    }
  };
  await Promise.all(Array.from({ length: Math.min(size, items.length) }, worker));
  return results;
}
