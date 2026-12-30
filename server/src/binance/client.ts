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

// Binance allows 2400 a minute for each address. A VPN shares its address, so reserve 900 headroom for live checks.
const SCAN_LIMIT = 1500;
const QUIET_WINDOW_START_MS = 58 * 60_000 + 30_000;
const QUIET_WINDOW_END_MS = 15_000;
let used = { weight: 0, until: 0 };

export interface BackgroundQuietWindowHook {
  now(): number;
  isActive(): boolean;
}

let backgroundQuietHook: BackgroundQuietWindowHook | null = null;
let backgroundQuietAbort: AbortController | null = null;

/** Registers or clears the top-of-hour (:58:30-:00:15) quiet-window hook for background REST jobs. */
export function setBackgroundQuietWindow(hook: BackgroundQuietWindowHook | null): void {
  backgroundQuietHook = hook;
  if (!hook && backgroundQuietAbort) {
    backgroundQuietAbort.abort();
    backgroundQuietAbort = null;
  }
}

/** Clears the quiet-window hook only if [hook] is the currently registered one (safe for multi-instance tests). */
export function clearBackgroundQuietWindow(hook: BackgroundQuietWindowHook): void {
  if (backgroundQuietHook === hook) setBackgroundQuietWindow(null);
}

/** Remaining milliseconds inside the :58:30-:00:15 UTC top-of-hour quiet window, or 0 outside it. */
export function quietWindowRemainingMs(now: number): number {
  const msOfHour = ((now % HOUR) + HOUR) % HOUR;
  if (msOfHour >= QUIET_WINDOW_START_MS) {
    return HOUR - msOfHour + QUIET_WINDOW_END_MS;
  }
  if (msOfHour < QUIET_WINDOW_END_MS) {
    return QUIET_WINDOW_END_MS - msOfHour;
  }
  return 0;
}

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
      const rawWeight = response.headers.get('x-mbx-used-weight-1m');
      if (rawWeight !== null && rawWeight.trim() !== '') {
        const parsedWeight = Number(rawWeight);
        if (Number.isFinite(parsedWeight)) {
          used = {
            weight: parsedWeight,
            until: nextMinute(response),
          };
        }
      }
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

/**
 * Yields background REST jobs (coin history replays, backtest syncs) during the top-of-hour (:58:30-:00:15)
 * quiet window when hooked and active, then checks Binance REST weight headroom. Unregistering the hook
 * immediately wakes any waiting caller so shutdown and tests never hang.
 */
export async function waitForBackgroundRoom(): Promise<void> {
  while (backgroundQuietHook?.isActive()) {
    const remaining = quietWindowRemainingMs(backgroundQuietHook.now());
    if (remaining <= 0) break;
    const controller = (backgroundQuietAbort ??= new AbortController());
    try {
      await wait(Math.min(remaining, 1_000), undefined, { signal: controller.signal });
    } catch {
      break;
    }
  }
  await waitForRoom();
}

/** For tests. */
export function resetLimits(): void {
  pausedUntil = 0;
  used = { weight: 0, until: 0 };
  visionMetricsCache.clear();
  setBackgroundQuietWindow(null);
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

export interface OpenInterestPoint {
  timestamp: number;
  sumOpenInterest: number;
}

/**
 * Fetches hourly Binance USD-M Futures Contract Open Interest (available for the recent ~30 days).
 * Uses GET /futures/data/openInterestHist with period=1h (sumOpenInterest in base asset contracts).
 */
export async function fetchOpenInterestHist(
  symbol: string,
  startTime?: number,
  endTime?: number,
  limit = 500,
): Promise<OpenInterestPoint[]> {
  const query = new URLSearchParams({
    symbol,
    period: '1h',
    limit: String(Math.max(1, Math.min(500, limit))),
  });
  if (startTime !== undefined) query.set('startTime', String(startTime));
  if (endTime !== undefined) query.set('endTime', String(endTime));
  const rows = await get<{ timestamp: number | string; sumOpenInterest: string }[]>(
    `/futures/data/openInterestHist?${query}`,
  );
  return rows
    .map((row) => ({ timestamp: Number(row.timestamp), sumOpenInterest: Number(row.sumOpenInterest) }))
    .filter(
      (row) =>
        Number.isFinite(row.timestamp) && Number.isFinite(row.sumOpenInterest) && row.sumOpenInterest > 0,
    )
    .sort((a, b) => a.timestamp - b.timestamp);
}

export interface VisionHourlyMetrics {
  ls: number | null;
  oi: number | null;
}

const visionMetricsCache = new Map<string, Map<number, VisionHourlyMetrics>>();
const VISION_CACHE_MAX = 400;

/**
 * Parses a Binance Vision daily metrics CSV and extracts both column 2 (sum_open_interest) and column 6
 * (count_long_short_ratio) into 1h buckets using the finite row with the maximum create_time per hour.
 * Returns keys shifted by +1h (= signalBarOpenTime t) so lookup map.get(t) reads Vision bucket t - 1h (:55,
 * 65m before bar close), matching REST period=1h timestamp === t (60m before bar close).
 */
export function parseVisionDailyMetricsAll(csvText: string): Map<number, VisionHourlyMetrics> {
  const bestLs = new Map<number, { time: number; value: number }>();
  const bestOi = new Map<number, { time: number; value: number }>();
  const lines = csvText.split('\n');
  for (const raw of lines) {
    const line = raw.trim();
    if (!line || line.startsWith('create_time')) continue;
    const cols = line.split(',');
    if (cols.length < 7) continue;
    const rawTime = cols[0].trim();
    const ts = /^\d+$/.test(rawTime) ? Number(rawTime) : Date.parse(rawTime.replace(' ', 'T') + 'Z');
    if (!Number.isFinite(ts)) continue;
    const bucket = Math.floor(ts / HOUR) * HOUR;
    const oi = Number(cols[2]);
    if (Number.isFinite(oi) && oi > 0) {
      const prev = bestOi.get(bucket);
      if (!prev || ts >= prev.time) bestOi.set(bucket, { time: ts, value: oi });
    }
    const ratio = Number(cols[6]);
    if (Number.isFinite(ratio) && ratio > 0) {
      const prev = bestLs.get(bucket);
      if (!prev || ts >= prev.time) bestLs.set(bucket, { time: ts, value: ratio });
    }
  }
  const buckets = new Set<number>([...bestLs.keys(), ...bestOi.keys()]);
  const out = new Map<number, VisionHourlyMetrics>();
  for (const bucket of buckets) {
    out.set(bucket + HOUR, {
      ls: bestLs.get(bucket)?.value ?? null,
      oi: bestOi.get(bucket)?.value ?? null,
    });
  }
  return out;
}

/** Parses column 6 (count_long_short_ratio) from a Binance Vision daily metrics CSV, keyed by bucket + 1h. */
export function parseVisionDailyMetricsCsv(csvText: string): Map<number, number> {
  const out = new Map<number, number>();
  for (const [barTime, m] of parseVisionDailyMetricsAll(csvText)) {
    if (m.ls !== null) out.set(barTime, m.ls);
  }
  return out;
}

/** Downloads one UTC day of Binance Vision daily metrics (L/S + Contract OI) keyed by signalBarOpenTime. */
export async function fetchVisionDailyMetricsAll(
  symbol: string,
  dayStr: string,
): Promise<Map<number, VisionHourlyMetrics>> {
  const key = `${symbol}:${dayStr}`;
  const cached = visionMetricsCache.get(key);
  if (cached) return cached;
  const url = `${VISION_METRICS}/${symbol}/${symbol}-metrics-${dayStr}.zip`;
  const dayMs = Date.parse(`${dayStr}T00:00:00Z`);
  const todayStart = Math.floor(Date.now() / DAY_MS) * DAY_MS;
  const isOlderThanTwoDays = Number.isFinite(dayMs) && todayStart - dayMs > 2 * DAY_MS;
  let shouldCache = false;
  let map = new Map<number, VisionHourlyMetrics>();
  try {
    const response = await fetch(url, { signal: AbortSignal.timeout(20_000) });
    if (response.ok) {
      const bytes = Buffer.from(await response.arrayBuffer());
      map = parseVisionDailyMetricsAll(unzip(bytes));
      shouldCache = true;
    } else if (response.status === 404 && isOlderThanTwoDays) {
      shouldCache = true;
    }
  } catch {
    // Missing or unreachable Vision day fails closed to an empty map without poisoning the cache.
  }
  if (shouldCache) {
    if (visionMetricsCache.size >= VISION_CACHE_MAX) {
      const oldest = visionMetricsCache.keys().next().value;
      if (oldest !== undefined) visionMetricsCache.delete(oldest);
    }
    visionMetricsCache.set(key, map);
  }
  return map;
}

/** Downloads one UTC day of Binance Vision daily L/S ratios keyed by signalBarOpenTime (bucket + 1h). */
export async function fetchVisionDailyLongShort(
  symbol: string,
  dayStr: string,
): Promise<Map<number, number>> {
  const all = await fetchVisionDailyMetricsAll(symbol, dayStr);
  const out = new Map<number, number>();
  for (const [barTime, m] of all) {
    if (m.ls !== null) out.set(barTime, m.ls);
  }
  return out;
}

const DAY_MS = 86_400_000;
const REST_LS_WINDOW = 28 * DAY_MS;
const MAX_REST_SPAN = 499 * HOUR;
const OI_LOOKBACK_MS = 12 * HOUR;

/** Splits sorted target timestamps into <=500h windows so Binance REST limit=500 never truncates recent hours. */
function restWindows(times: number[]): { start: number; end: number }[] {
  if (times.length === 0) return [];
  const sorted = [...new Set(times)].sort((a, b) => a - b);
  const out: { start: number; end: number }[] = [];
  let start = sorted[0];
  let end = sorted[0];
  for (let i = 1; i < sorted.length; i++) {
    const t = sorted[i];
    if (t - start <= MAX_REST_SPAN) {
      end = t;
    } else {
      out.push({ start, end });
      start = t;
      end = t;
    }
  }
  out.push({ start, end });
  return out;
}

/**
 * Fetches Global Account L/S ratios keyed by signal bar open time [t] for a set of target bar open times.
 * Uses paginated Binance REST period=1h (<=500h windows) within 28 days of [now], and Binance Vision daily
 * metrics (UTC day of t - 1h, automatically handling the 00:00 UTC midnight boundary) for older bars.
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
    for (const win of restWindows(recent)) {
      try {
        await waitForBackgroundRoom();
        const rows = await restFetcher(symbol, win.start, win.end, 500);
        for (const row of rows) out.set(row.timestamp, row.longShortRatio);
      } catch {
        for (const t of recent) {
          if (t >= win.start && t <= win.end) visionDays.add(new Date(t - HOUR).toISOString().slice(0, 10));
        }
      }
    }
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

export interface BrktSignalMetrics {
  ls: Map<number, number>;
  oi: Map<number, number>;
}

/**
 * Fetches both Global Account L/S ratios (at t) and Contract Open Interest (at t and t - 12h) for a set of
 * signal bar open times, paginating REST in <=500h chunks across the 28-day window and downloading each
 * Binance Vision daily metrics zip at most once.
 */
export async function fetchBrktMetricsForSignalBars(
  symbol: string,
  barOpenTimes: number[],
  now: number,
  restLsFetcher: (
    symbol: string,
    startTime?: number,
    endTime?: number,
    limit?: number,
  ) => Promise<GlobalLongShortRatio[]> = fetchGlobalLongShortRatio,
  restOiFetcher: (
    symbol: string,
    startTime?: number,
    endTime?: number,
    limit?: number,
  ) => Promise<OpenInterestPoint[]> = fetchOpenInterestHist,
  visionFetcher: (
    symbol: string,
    dayStr: string,
  ) => Promise<Map<number, VisionHourlyMetrics>> = fetchVisionDailyMetricsAll,
): Promise<BrktSignalMetrics> {
  const ls = new Map<number, number>();
  const oi = new Map<number, number>();
  if (barOpenTimes.length === 0) return { ls, oi };

  const recentCut = now - REST_LS_WINDOW;
  const recentLs: number[] = [];
  const recentOi: number[] = [];
  const visionDays = new Set<string>();

  for (const t of barOpenTimes) {
    if (t >= recentCut) recentLs.push(t);
    else visionDays.add(new Date(t - HOUR).toISOString().slice(0, 10));

    for (const oiT of [t, t - OI_LOOKBACK_MS]) {
      if (oiT >= recentCut) recentOi.push(oiT);
      else visionDays.add(new Date(oiT - HOUR).toISOString().slice(0, 10));
    }
  }

  for (const win of restWindows(recentLs)) {
    try {
      await waitForBackgroundRoom();
      const rows = await restLsFetcher(symbol, win.start, win.end, 500);
      for (const row of rows) ls.set(row.timestamp, row.longShortRatio);
    } catch {
      for (const t of recentLs) {
        if (t >= win.start && t <= win.end) visionDays.add(new Date(t - HOUR).toISOString().slice(0, 10));
      }
    }
  }
  for (const t of recentLs) {
    if (!ls.has(t) && t < now - 2 * DAY_MS) visionDays.add(new Date(t - HOUR).toISOString().slice(0, 10));
  }

  for (const win of restWindows(recentOi)) {
    try {
      await waitForBackgroundRoom();
      const rows = await restOiFetcher(symbol, win.start, win.end, 500);
      for (const row of rows) oi.set(row.timestamp, row.sumOpenInterest);
    } catch {
      for (const t of recentOi) {
        if (t >= win.start && t <= win.end) visionDays.add(new Date(t - HOUR).toISOString().slice(0, 10));
      }
    }
  }
  for (const t of recentOi) {
    if (!oi.has(t) && t < now - 2 * DAY_MS) visionDays.add(new Date(t - HOUR).toISOString().slice(0, 10));
  }

  for (const dayStr of visionDays) {
    const dayMap = await visionFetcher(symbol, dayStr);
    for (const [barTime, m] of dayMap) {
      if (m.ls !== null && !ls.has(barTime)) ls.set(barTime, m.ls);
      if (m.oi !== null && !oi.has(barTime)) oi.set(barTime, m.oi);
    }
  }
  return { ls, oi };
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
