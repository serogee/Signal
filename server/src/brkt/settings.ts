import { DEFAULT_TIER_MULT, type BrktMinConfidence, type BrktTierMult } from './confidence.ts';

export type BrktCapMode = 'cap5' | 'cap0' | 'cap3' | 'cap3s';

export const BRKT_CAP_MODES: readonly BrktCapMode[] = ['cap5', 'cap0', 'cap3', 'cap3s'] as const;

export interface BrktAlertSwitches {
  enabled: boolean;
  entry: boolean;
  takeProfit: boolean;
  stopLoss: boolean;
  forming: boolean;
}

export interface BrktSettings {
  enabled: boolean;
  atrLen: number;
  atrMult: number;
  rr: number;
  /** Minimum stop loss share of entry price (0.02 is 2%). */
  minSl: number;
  /** Maximum stop loss share of entry price (0.12 is 12%). */
  maxSl: number;
  /** Dollars lost when a stop is hit, before costs. */
  risk: number;
  /** Open trade limit (0 means unlimited; 6 is paired with maxPerSide = 3 for 3L+3S). */
  maxOpen: 0 | 3 | 5 | 6;
  /** Maximum simultaneous open trades per side (0 means shared pool; 3 pairs with maxOpen = 6 for 3L+3S). */
  maxPerSide: 0 | 3;
  /** Minimum confidence tier required to alert and open active trades. */
  minConfidence: BrktMinConfidence;
  /** When true, scale 1R risk by tierMult; when false, use flat 1x risk on all tiers. */
  confidenceSizing: boolean;
  /** Per-tier 1R multipliers used when confidenceSizing is enabled. */
  tierMult: BrktTierMult;
  /** Top volatility coins selected each UTC day. */
  volCoins: 1 | 2 | 3;
  /** Top volume spike coins selected each UTC day. */
  spikeCoins: 0 | 1 | 2;
  altFilter: boolean;
  /** Stops both sides after a BTC 7-day drop. */
  btcFilter: boolean;
  /** Stops longs after a BTC 30-day rise. Off by default for Brkt. */
  btcRiseFilter: boolean;
  alerts: BrktAlertSwitches;
  muted: string[];
}

export const LOCKED_BRKT3_MAX_SL = 0.12;
export const LOCKED_BRKT3_ALT_FILTER = true;
export const LOCKED_BRKT3_BTC_FILTER = true;
export const LOCKED_BRKT3_BTC_RISE_FILTER = false;

export const DEFAULT_BRKT_SETTINGS: BrktSettings = {
  enabled: true,
  atrLen: 14,
  atrMult: 3,
  rr: 2,
  minSl: 0.02,
  maxSl: LOCKED_BRKT3_MAX_SL,
  risk: 0.65,
  maxOpen: 6,
  maxPerSide: 3,
  minConfidence: 'MED',
  confidenceSizing: false,
  tierMult: { ...DEFAULT_TIER_MULT },
  volCoins: 3,
  spikeCoins: 0,
  altFilter: LOCKED_BRKT3_ALT_FILTER,
  btcFilter: LOCKED_BRKT3_BTC_FILTER,
  btcRiseFilter: LOCKED_BRKT3_BTC_RISE_FILTER,
  alerts: { enabled: true, entry: true, takeProfit: true, stopLoss: true, forming: false },
  muted: [],
};

/** Returns the canonical cap mode key for a BrktSettings configuration. */
export function brktCapModeOf(settings: Pick<BrktSettings, 'maxOpen' | 'maxPerSide'>): BrktCapMode {
  if (settings.maxPerSide === 3) return 'cap3s';
  if (settings.maxOpen === 0) return 'cap0';
  if (settings.maxOpen === 3) return 'cap3';
  return 'cap5';
}

/** Returns exact (maxOpen, maxPerSide) limits for a canonical cap mode key. */
export function brktCapLimits(mode: BrktCapMode): { maxOpen: 0 | 3 | 5 | 6; maxPerSide: 0 | 3 } {
  switch (mode) {
    case 'cap0':
      return { maxOpen: 0, maxPerSide: 0 };
    case 'cap3':
      return { maxOpen: 3, maxPerSide: 0 };
    case 'cap3s':
      return { maxOpen: 6, maxPerSide: 3 };
    case 'cap5':
      return { maxOpen: 5, maxPerSide: 0 };
  }
}

/** Returns Firestore document paths for each cap mode's backtest memory and public delta (cap5 keeps legacy paths). */
export function brktBacktestDocPaths(mode: BrktCapMode): { memoryDoc: string; deltaDoc: string } {
  if (mode === 'cap5') return { memoryDoc: 'memory/brktBacktest', deltaDoc: 'brktResults/backtestDelta' };
  return {
    memoryDoc: `memory/brktBacktest_${mode}`,
    deltaDoc: `brktResults/backtestDelta_${mode}`,
  };
}

/** Serializes Brkt3 settings into the exact 19-key Firestore config/brktSettings shape with locked invariants. */
export function writeBrktSettings(settings: BrktSettings): Record<string, unknown> {
  const limits = brktCapLimits(brktCapModeOf(settings));
  return {
    enabled: settings.enabled,
    atrLen: settings.atrLen,
    atrMult: settings.atrMult,
    rr: settings.rr,
    minSl: Math.round(settings.minSl * 100 * 1e6) / 1e6,
    maxSl: Math.round(LOCKED_BRKT3_MAX_SL * 100 * 1e6) / 1e6,
    risk: settings.risk,
    maxOpen: limits.maxOpen,
    maxPerSide: limits.maxPerSide,
    minConfidence: settings.minConfidence,
    confidenceSizing: settings.confidenceSizing,
    tierMult: { ...settings.tierMult },
    volCoins: settings.volCoins,
    spikeCoins: settings.spikeCoins,
    altFilter: LOCKED_BRKT3_ALT_FILTER,
    btcFilter: LOCKED_BRKT3_BTC_FILTER,
    btcRiseFilter: LOCKED_BRKT3_BTC_RISE_FILTER,
    alerts: { ...settings.alerts },
    muted: [...settings.muted],
  };
}

/** Upgrades legacy v0.4.x Brkt defaults (maxOpen 0, tierMult 0.5/1.0/1.5) to Brkt2 defaults once. */
export function migrateLegacyBrktSettings(settings: BrktSettings): BrktSettings | null {
  const legacyMaxOpen = settings.maxOpen === 0;
  const legacyTierMult =
    Math.abs(settings.tierMult.low - 0.5) < 1e-6 &&
    Math.abs(settings.tierMult.med - 1.0) < 1e-6 &&
    Math.abs(settings.tierMult.high - 1.5) < 1e-6;
  if (!legacyMaxOpen && !legacyTierMult) return null;
  return {
    ...settings,
    maxOpen: legacyMaxOpen ? DEFAULT_BRKT_SETTINGS.maxOpen : settings.maxOpen,
    maxPerSide: legacyMaxOpen ? DEFAULT_BRKT_SETTINGS.maxPerSide : settings.maxPerSide,
    tierMult: legacyTierMult ? { ...DEFAULT_TIER_MULT } : { ...settings.tierMult },
  };
}

type Raw = Record<string, unknown>;

/** Reads Brkt settings saved by the app (percentages stored as 2 and 12, not 0.02 and 0.12). */
export function readBrktSettings(raw: Raw | undefined): BrktSettings {
  const d = DEFAULT_BRKT_SETTINGS;
  if (!raw) return d;
  const fail = (name: string): never => {
    throw new Error(`The Brkt setting ${name} has a value that cannot be used: ${JSON.stringify(raw[name])}`);
  };
  const amount = (name: string, fallback: number, max: number): number => {
    const value = raw[name] ?? fallback;
    return typeof value === 'number' && Number.isFinite(value) && value > 0 && value <= max
      ? value
      : fail(name);
  };
  const mult = (name: keyof BrktTierMult, from: Raw): number => {
    const value = from[name] ?? d.tierMult[name];
    return typeof value === 'number' && Number.isFinite(value) && value >= 0.25 && value <= 3
      ? value
      : fail('tierMult');
  };
  const flag = (name: string, fallback: boolean, from: Raw = raw): boolean => {
    const value = from[name] ?? fallback;
    return typeof value === 'boolean' ? value : fail(name);
  };
  const oneOf = <T>(name: string, fallback: T, allowed: readonly T[]): T => {
    const value = (raw[name] ?? fallback) as T;
    return allowed.includes(value) ? value : fail(name);
  };
  const minSl = amount('minSl', 2, 20) / 100;
  // Silently coerce legacy Firestore values for parity-critical Brkt3 invariants rather than throwing on boot.
  if (raw.maxSl !== undefined) amount('maxSl', 12, 25);
  const maxSl = LOCKED_BRKT3_MAX_SL;
  if (minSl > maxSl) fail('minSl');
  const rawMult = raw.tierMult;
  if (rawMult !== undefined && (typeof rawMult !== 'object' || rawMult === null || Array.isArray(rawMult))) {
    fail('tierMult');
  }
  const tierMultRaw = (rawMult ?? {}) as Raw;
  for (const key of Object.keys(tierMultRaw)) {
    if (key !== 'low' && key !== 'med' && key !== 'high') fail('tierMult');
  }
  const alerts = (raw.alerts ?? {}) as Raw;
  const muted = raw.muted ?? [];
  const hasMaxOpen = raw.maxOpen !== undefined;
  const hasMaxPerSide = raw.maxPerSide !== undefined;
  const rawMaxOpen = oneOf('maxOpen', hasMaxPerSide ? (raw.maxPerSide === 3 ? 6 : 5) : d.maxOpen, [
    0, 3, 5, 6,
  ] as const);
  const rawMaxPerSide = oneOf('maxPerSide', hasMaxOpen ? (rawMaxOpen === 6 ? 3 : 0) : d.maxPerSide, [
    0, 3,
  ] as const);
  const maxPerSide: 0 | 3 = rawMaxPerSide === 3 || rawMaxOpen === 6 ? 3 : 0;
  const maxOpen: 0 | 3 | 5 | 6 = maxPerSide === 3 ? 6 : rawMaxOpen;
  return {
    enabled: flag('enabled', d.enabled),
    atrLen: oneOf('atrLen', d.atrLen, [14]),
    atrMult: amount('atrMult', d.atrMult, 10),
    rr: amount('rr', d.rr, 10),
    minSl,
    maxSl,
    risk: amount('risk', d.risk, 100_000),
    maxOpen,
    maxPerSide,
    minConfidence: oneOf('minConfidence', d.minConfidence, ['LOW', 'MED', 'HIGH'] as const),
    confidenceSizing: flag('confidenceSizing', d.confidenceSizing),
    tierMult: {
      low: mult('low', tierMultRaw),
      med: mult('med', tierMultRaw),
      high: mult('high', tierMultRaw),
    },
    volCoins: oneOf('volCoins', d.volCoins, [1, 2, 3]),
    spikeCoins: oneOf('spikeCoins', d.spikeCoins, [0, 1, 2]),
    // Validate legacy boolean types if present, then silently coerce to locked Brkt3 regime invariants.
    altFilter: (flag('altFilter', d.altFilter), LOCKED_BRKT3_ALT_FILTER),
    btcFilter: (flag('btcFilter', d.btcFilter), LOCKED_BRKT3_BTC_FILTER),
    btcRiseFilter: (flag('btcRiseFilter', d.btcRiseFilter), LOCKED_BRKT3_BTC_RISE_FILTER),
    alerts: {
      enabled: flag('enabled', true, alerts),
      entry: flag('entry', true, alerts),
      takeProfit: flag('takeProfit', flag('closed', true, alerts), alerts),
      stopLoss: flag('stopLoss', flag('closed', true, alerts), alerts),
      forming: flag('forming', false, alerts),
    },
    muted: Array.isArray(muted) ? muted.filter((s) => typeof s === 'string') : fail('muted'),
  };
}
