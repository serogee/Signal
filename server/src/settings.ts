/** Every test of the strategy used 1-minute candles for the entry, so this one is fixed. */
export const CURRENT = '1m';
export const BIGGER = ['15m', '30m', '1h'] as const;
export type Bigger = (typeof BIGGER)[number];

export const EXPIRY_MINUTES = [1, 2, 5, 10] as const;

export interface AlertSwitches {
  enabled: boolean;
  place: boolean;
  move: boolean;
  remove: boolean;
  triggered: boolean;
  takeProfit: boolean;
  stopLoss: boolean;
  almost: boolean;
}

export interface Settings {
  enabled: boolean;
  bigger: Bigger;
  /** Share of the entry price: 0.04 is 4%. */
  stopLoss: number;
  takeProfit: number;
  /** Dollars lost when a stop is hit, without costs. This is 1R. */
  risk: number;
  altFilter: boolean;
  /** Stops both sides after a BTC drop. */
  btcFilter: boolean;
  /** Stops longs after a BTC rise. */
  btcRiseFilter: boolean;
  /** Most volatile coins in the daily list. */
  volCoins: 1 | 2 | 3;
  /** Volume spike coins in the daily list, next to the most volatile. */
  spikeCoins: 0 | 1 | 2;
  alerts: AlertSwitches;
  /** How long a Place, Move, or Almost ready alert stays useful. */
  expiryMinutes: number;
  muted: string[];
}

export const DEFAULT_SETTINGS: Settings = {
  enabled: true,
  bigger: '15m',
  stopLoss: 0.04,
  takeProfit: 0.08,
  risk: 0.4,
  altFilter: true,
  btcFilter: true,
  btcRiseFilter: true,
  volCoins: 2,
  spikeCoins: 2,
  alerts: {
    enabled: true,
    place: true,
    move: true,
    remove: true,
    triggered: true,
    takeProfit: true,
    stopLoss: true,
    almost: true,
  },
  expiryMinutes: 2,
  muted: [],
};

type Raw = Record<string, unknown>;

/** Reads the settings that the app saved, with percentages as 4 and not 0.04. Missing values get the default. */
export function readSettings(raw: Raw | undefined): Settings {
  const d = DEFAULT_SETTINGS;
  if (!raw) return d;
  const fail = (name: string): never => {
    throw new Error(`The setting ${name} has a value that cannot be used: ${JSON.stringify(raw[name])}`);
  };
  const amount = (name: string, fallback: number, max: number): number => {
    const value = raw[name] ?? fallback;
    return typeof value === 'number' && value > 0 && value <= max ? value : fail(name);
  };
  const flag = (name: string, fallback: boolean, from: Raw = raw): boolean => {
    const value = from[name] ?? fallback;
    return typeof value === 'boolean' ? value : fail(name);
  };
  const oneOf = <T>(name: string, fallback: T, allowed: readonly T[]): T => {
    const value = (raw[name] ?? fallback) as T;
    return allowed.includes(value) ? value : fail(name);
  };
  const alerts = (raw.alerts ?? {}) as Raw;
  const muted = raw.muted ?? [];
  return {
    enabled: flag('enabled', d.enabled),
    bigger: oneOf('bigger', d.bigger, BIGGER),
    stopLoss: amount('stopLoss', 4, 50) / 100,
    takeProfit: amount('takeProfit', 8, 100) / 100,
    risk: amount('risk', d.risk, 100_000),
    altFilter: flag('altFilter', d.altFilter),
    btcFilter: flag('btcFilter', d.btcFilter),
    btcRiseFilter: flag('btcRiseFilter', d.btcRiseFilter),
    volCoins: oneOf('volCoins', d.volCoins, [1, 2, 3]),
    spikeCoins: oneOf('spikeCoins', d.spikeCoins, [0, 1, 2]),
    alerts: {
      enabled: flag('enabled', true, alerts),
      place: flag('place', true, alerts),
      move: flag('move', true, alerts),
      remove: flag('remove', true, alerts),
      triggered: flag('triggered', true, alerts),
      takeProfit: flag('takeProfit', true, alerts),
      stopLoss: flag('stopLoss', true, alerts),
      almost: flag('almost', true, alerts),
    },
    expiryMinutes: oneOf<number>('expiryMinutes', d.expiryMinutes, EXPIRY_MINUTES),
    muted: Array.isArray(muted) ? muted.filter((s) => typeof s === 'string') : fail('muted'),
  };
}
