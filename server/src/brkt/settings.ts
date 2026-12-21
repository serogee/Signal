import { DEFAULT_TIER_MULT, type BrktMinConfidence, type BrktTierMult } from './confidence.ts';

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
  /** Open trade limit (0 means unlimited). */
  maxOpen: 0 | 3 | 5;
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

export const DEFAULT_BRKT_SETTINGS: BrktSettings = {
  enabled: true,
  atrLen: 14,
  atrMult: 3,
  rr: 2,
  minSl: 0.02,
  maxSl: 0.12,
  risk: 0.6,
  maxOpen: 0,
  minConfidence: 'MED',
  confidenceSizing: false,
  tierMult: { ...DEFAULT_TIER_MULT },
  volCoins: 3,
  spikeCoins: 0,
  altFilter: true,
  btcFilter: true,
  btcRiseFilter: false,
  alerts: { enabled: true, entry: true, takeProfit: true, stopLoss: true, forming: false },
  muted: [],
};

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
  const maxSl = amount('maxSl', 12, 25) / 100;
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
  return {
    enabled: flag('enabled', d.enabled),
    atrLen: oneOf('atrLen', d.atrLen, [14]),
    atrMult: amount('atrMult', d.atrMult, 10),
    rr: amount('rr', d.rr, 10),
    minSl,
    maxSl,
    risk: amount('risk', d.risk, 100_000),
    maxOpen: oneOf('maxOpen', d.maxOpen, [0, 3, 5]),
    minConfidence: oneOf('minConfidence', d.minConfidence, ['LOW', 'MED', 'HIGH'] as const),
    confidenceSizing: flag('confidenceSizing', d.confidenceSizing),
    tierMult: {
      low: mult('low', tierMultRaw),
      med: mult('med', tierMultRaw),
      high: mult('high', tierMultRaw),
    },
    volCoins: oneOf('volCoins', d.volCoins, [1, 2, 3]),
    spikeCoins: oneOf('spikeCoins', d.spikeCoins, [0, 1, 2]),
    altFilter: flag('altFilter', d.altFilter),
    btcFilter: flag('btcFilter', d.btcFilter),
    btcRiseFilter: flag('btcRiseFilter', d.btcRiseFilter),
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
