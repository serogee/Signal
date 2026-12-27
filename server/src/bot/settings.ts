import { existsSync } from 'node:fs';
import { join } from 'node:path';
import { DEFAULT_TIER_MULT, type BrktMinConfidence, type BrktTierMult } from '../brkt/confidence.ts';
import {
  brktCapLimits,
  brktCapModeOf,
  DEFAULT_BRKT_SETTINGS,
  LOCKED_BRKT3_ALT_FILTER,
  LOCKED_BRKT3_BTC_FILTER,
  LOCKED_BRKT3_BTC_RISE_FILTER,
  LOCKED_BRKT3_MAX_SL,
  type BrktSettings,
} from '../brkt/settings.ts';

export type BotMode = 'DEMO' | 'LIVE';
export type BotRiskMode = 'FIXED' | 'PCT';
export type BotRiskPct = 0.5 | 1 | 1.5 | 2;
export type BotTpOrderType = 'LIMIT' | 'MARKET';
export type BotLeverage = 1 | 2 | 3 | 4 | 5;

export const BOT_RISK_PCT_CHOICES: readonly BotRiskPct[] = [0.5, 1, 1.5, 2] as const;
export const BOT_LEVERAGE_CHOICES: readonly BotLeverage[] = [1, 2, 3, 4, 5] as const;
export const BOT_DEMO_MIN_USDT = 10;
export const BOT_DEMO_MAX_USDT = 100_000;
export const BOT_DEFAULT_SERVER_MAX_RISK_USD = 10;
export const BOT_MAINNET_BASE_URL = 'https://fapi.binance.com';
export const BOT_DEMO_API_BASE_URL = 'https://demo-fapi.binance.com';

export interface BotNotificationSettings {
  enabled: boolean;
  errors: boolean;
  filled: boolean;
  takeProfit: boolean;
  stopLoss: boolean;
  skipped: boolean;
  mutePaperWhileOn: boolean;
  silentDemo: boolean;
}

export interface BotStrategyOverride {
  atrMult: number;
  rr: number;
  minConfidence: BrktMinConfidence;
  confidenceSizing: boolean;
  tierMult: BrktTierMult;
  maxOpen: 0 | 3 | 5 | 6;
  maxPerSide: 0 | 3;
  volCoins: 1 | 2 | 3;
  spikeCoins: 0 | 1 | 2;
}

export interface BrktBotSettings {
  enabled: boolean;
  mode: BotMode;
  syncStrategy: boolean;
  riskMode: BotRiskMode;
  riskPct: BotRiskPct;
  fixedRiskUsdt: number;
  leverage: BotLeverage;
  tpOrderType: BotTpOrderType;
  lockOnFailingHealth: boolean;
  demoStartingUsdt: number;
  notifications: BotNotificationSettings;
  custom: BotStrategyOverride;
}

export const DEFAULT_BOT_NOTIFICATIONS: BotNotificationSettings = {
  enabled: true,
  errors: true,
  filled: true,
  takeProfit: true,
  stopLoss: true,
  skipped: true,
  mutePaperWhileOn: true,
  silentDemo: true,
};

export const DEFAULT_BOT_CUSTOM_STRATEGY: BotStrategyOverride = {
  atrMult: DEFAULT_BRKT_SETTINGS.atrMult,
  rr: DEFAULT_BRKT_SETTINGS.rr,
  minConfidence: DEFAULT_BRKT_SETTINGS.minConfidence,
  confidenceSizing: DEFAULT_BRKT_SETTINGS.confidenceSizing,
  tierMult: { ...DEFAULT_TIER_MULT },
  maxOpen: DEFAULT_BRKT_SETTINGS.maxOpen,
  maxPerSide: DEFAULT_BRKT_SETTINGS.maxPerSide,
  volCoins: DEFAULT_BRKT_SETTINGS.volCoins,
  spikeCoins: DEFAULT_BRKT_SETTINGS.spikeCoins,
};

export const DEFAULT_BRKT_BOT_SETTINGS: BrktBotSettings = {
  enabled: false,
  mode: 'DEMO',
  syncStrategy: true,
  riskMode: 'PCT',
  riskPct: 1,
  fixedRiskUsdt: 0.65,
  leverage: 4,
  tpOrderType: 'LIMIT',
  lockOnFailingHealth: true,
  demoStartingUsdt: 100,
  notifications: { ...DEFAULT_BOT_NOTIFICATIONS },
  custom: { ...DEFAULT_BOT_CUSTOM_STRATEGY, tierMult: { ...DEFAULT_TIER_MULT } },
};

export interface BotEnvConfig {
  mainnetApiKey: string | null;
  mainnetApiSecret: string | null;
  demoApiKey: string | null;
  demoApiSecret: string | null;
  maxRiskUsd: number;
}

/** Loads root .env once via Node 24 built-in loadEnvFile without overwriting existing shell env vars. */
export function loadRootEnvFile(root: string): boolean {
  const path = join(root, '.env');
  if (!existsSync(path)) return false;
  process.loadEnvFile(path);
  return true;
}

/** Parses Mainnet and Demo API credentials plus server risk ceiling from process env. */
export function readBotEnvConfig(env: NodeJS.ProcessEnv = process.env): BotEnvConfig {
  const clean = (value: string | undefined): string | null => {
    const trimmed = value?.trim();
    return trimmed ? trimmed : null;
  };
  const mainnetApiKey = clean(env.BINANCE_API_KEY);
  const mainnetApiSecret = clean(env.BINANCE_API_SECRET);
  const demoApiKey = clean(env.BINANCE_DEMO_API_KEY);
  const demoApiSecret = clean(env.BINANCE_DEMO_API_SECRET);
  const rawMax = clean(env.BOT_MAX_RISK_USD);
  let maxRiskUsd = BOT_DEFAULT_SERVER_MAX_RISK_USD;
  if (rawMax !== null) {
    const parsed = Number(rawMax);
    if (!Number.isFinite(parsed) || parsed < 0) {
      throw new Error(`BOT_MAX_RISK_USD must be a non-negative number, got: ${rawMax}`);
    }
    maxRiskUsd = parsed;
  }
  return {
    mainnetApiKey: mainnetApiKey && mainnetApiSecret ? mainnetApiKey : null,
    mainnetApiSecret: mainnetApiKey && mainnetApiSecret ? mainnetApiSecret : null,
    demoApiKey: demoApiKey && demoApiSecret ? demoApiKey : null,
    demoApiSecret: demoApiKey && demoApiSecret ? demoApiSecret : null,
    maxRiskUsd,
  };
}

/** Resolves effective Brkt3 strategy parameters for the bot (either synced with app Brkt3 or custom). */
export function resolveEffectiveBotStrategy(bot: BrktBotSettings, appBrkt: BrktSettings): BrktSettings {
  if (bot.syncStrategy) return appBrkt;
  const limits = brktCapLimits(brktCapModeOf(bot.custom));
  return {
    ...appBrkt,
    enabled: true,
    atrLen: 14,
    atrMult: bot.custom.atrMult,
    rr: bot.custom.rr,
    minSl: DEFAULT_BRKT_SETTINGS.minSl,
    maxSl: LOCKED_BRKT3_MAX_SL,
    maxOpen: limits.maxOpen,
    maxPerSide: limits.maxPerSide,
    minConfidence: bot.custom.minConfidence,
    confidenceSizing: bot.custom.confidenceSizing,
    tierMult: { ...bot.custom.tierMult },
    volCoins: bot.custom.volCoins,
    spikeCoins: bot.custom.spikeCoins,
    altFilter: LOCKED_BRKT3_ALT_FILTER,
    btcFilter: LOCKED_BRKT3_BTC_FILTER,
    btcRiseFilter: LOCKED_BRKT3_BTC_RISE_FILTER,
  };
}

/** Serializes BrktBotSettings into the exact Firestore config/brktBotSettings document shape. */
export function writeBrktBotSettings(settings: BrktBotSettings): Record<string, unknown> {
  const limits = brktCapLimits(brktCapModeOf(settings.custom));
  return {
    enabled: settings.enabled,
    mode: settings.mode,
    syncStrategy: settings.syncStrategy,
    riskMode: settings.riskMode,
    riskPct: settings.riskPct,
    fixedRiskUsdt: settings.fixedRiskUsdt,
    leverage: settings.leverage,
    tpOrderType: settings.tpOrderType,
    lockOnFailingHealth: settings.lockOnFailingHealth,
    demoStartingUsdt: settings.demoStartingUsdt,
    notifications: { ...settings.notifications },
    custom: {
      atrMult: settings.custom.atrMult,
      rr: settings.custom.rr,
      minConfidence: settings.custom.minConfidence,
      confidenceSizing: settings.custom.confidenceSizing,
      tierMult: { ...settings.custom.tierMult },
      maxOpen: limits.maxOpen,
      maxPerSide: limits.maxPerSide,
      volCoins: settings.custom.volCoins,
      spikeCoins: settings.custom.spikeCoins,
    },
  };
}

type Raw = Record<string, unknown>;

const TOP_KEYS = new Set([
  'enabled',
  'mode',
  'syncStrategy',
  'riskMode',
  'riskPct',
  'fixedRiskUsdt',
  'leverage',
  'tpOrderType',
  'lockOnFailingHealth',
  'demoStartingUsdt',
  'notifications',
  'custom',
]);

const NOTIF_KEYS = new Set([
  'enabled',
  'errors',
  'filled',
  'takeProfit',
  'stopLoss',
  'skipped',
  'mutePaperWhileOn',
  'silentDemo',
]);

const CUSTOM_KEYS = new Set([
  'atrMult',
  'rr',
  'minConfidence',
  'confidenceSizing',
  'tierMult',
  'maxOpen',
  'maxPerSide',
  'volCoins',
  'spikeCoins',
]);

/** Validates and parses Firestore config/brktBotSettings with strict parity to firestore.rules. */
export function readBrktBotSettings(raw: Raw | undefined): BrktBotSettings {
  const d = DEFAULT_BRKT_BOT_SETTINGS;
  if (!raw)
    return {
      ...d,
      notifications: { ...d.notifications },
      custom: { ...d.custom, tierMult: { ...d.custom.tierMult } },
    };

  const fail = (name: string): never => {
    throw new Error(`The Brkt bot setting ${name} has an invalid value: ${JSON.stringify(raw[name])}`);
  };
  for (const key of Object.keys(raw)) {
    if (!TOP_KEYS.has(key)) fail(key);
  }
  const flag = (name: string, fallback: boolean, from: Raw = raw): boolean => {
    const value = from[name] ?? fallback;
    return typeof value === 'boolean' ? value : fail(name);
  };
  const oneOf = <T>(name: string, fallback: T, allowed: readonly T[], from: Raw = raw): T => {
    const value = (from[name] ?? fallback) as T;
    return allowed.includes(value) ? value : fail(name);
  };
  const range = (name: string, fallback: number, min: number, max: number, from: Raw = raw): number => {
    const value = from[name] ?? fallback;
    return typeof value === 'number' && Number.isFinite(value) && value >= min && value <= max
      ? value
      : fail(name);
  };
  const positive = (name: string, fallback: number, max: number, from: Raw = raw): number => {
    const value = from[name] ?? fallback;
    return typeof value === 'number' && Number.isFinite(value) && value > 0 && value <= max
      ? value
      : fail(name);
  };

  const rawNotif = raw.notifications;
  if (
    rawNotif !== undefined &&
    (typeof rawNotif !== 'object' || rawNotif === null || Array.isArray(rawNotif))
  ) {
    fail('notifications');
  }
  const notifObj = (rawNotif ?? {}) as Raw;
  for (const key of Object.keys(notifObj)) {
    if (!NOTIF_KEYS.has(key)) fail('notifications');
  }

  const rawCustom = raw.custom;
  if (
    rawCustom !== undefined &&
    (typeof rawCustom !== 'object' || rawCustom === null || Array.isArray(rawCustom))
  ) {
    fail('custom');
  }
  const customObj = (rawCustom ?? {}) as Raw;
  for (const key of Object.keys(customObj)) {
    if (!CUSTOM_KEYS.has(key)) fail('custom');
  }

  const rawMult = customObj.tierMult;
  if (rawMult !== undefined && (typeof rawMult !== 'object' || rawMult === null || Array.isArray(rawMult))) {
    fail('custom');
  }
  const multObj = (rawMult ?? {}) as Raw;
  for (const key of Object.keys(multObj)) {
    if (key !== 'low' && key !== 'med' && key !== 'high') fail('custom');
  }

  const rawMaxOpen = oneOf('maxOpen', d.custom.maxOpen, [0, 3, 5, 6] as const, customObj);
  const rawMaxPerSide = oneOf('maxPerSide', d.custom.maxPerSide, [0, 3] as const, customObj);
  const validPair =
    (rawMaxPerSide === 3 && rawMaxOpen === 6) ||
    (rawMaxPerSide === 0 && (rawMaxOpen === 0 || rawMaxOpen === 3 || rawMaxOpen === 5));
  if (!validPair) fail('custom');

  return {
    enabled: flag('enabled', d.enabled),
    mode: oneOf('mode', d.mode, ['DEMO', 'LIVE'] as const),
    syncStrategy: flag('syncStrategy', d.syncStrategy),
    riskMode: oneOf('riskMode', d.riskMode, ['FIXED', 'PCT'] as const),
    riskPct: oneOf('riskPct', d.riskPct, BOT_RISK_PCT_CHOICES),
    fixedRiskUsdt: range('fixedRiskUsdt', d.fixedRiskUsdt, 0.65, 100_000),
    leverage: oneOf('leverage', d.leverage, BOT_LEVERAGE_CHOICES),
    tpOrderType: oneOf('tpOrderType', d.tpOrderType, ['LIMIT', 'MARKET'] as const),
    lockOnFailingHealth: flag('lockOnFailingHealth', d.lockOnFailingHealth),
    demoStartingUsdt: range('demoStartingUsdt', d.demoStartingUsdt, BOT_DEMO_MIN_USDT, BOT_DEMO_MAX_USDT),
    notifications: {
      enabled: flag('enabled', d.notifications.enabled, notifObj),
      errors: flag('errors', d.notifications.errors, notifObj),
      filled: flag('filled', d.notifications.filled, notifObj),
      takeProfit: flag('takeProfit', d.notifications.takeProfit, notifObj),
      stopLoss: flag('stopLoss', d.notifications.stopLoss, notifObj),
      skipped: flag('skipped', d.notifications.skipped, notifObj),
      mutePaperWhileOn: flag('mutePaperWhileOn', d.notifications.mutePaperWhileOn, notifObj),
      silentDemo: flag('silentDemo', d.notifications.silentDemo, notifObj),
    },
    custom: {
      atrMult: positive('atrMult', d.custom.atrMult, 10, customObj),
      rr: positive('rr', d.custom.rr, 10, customObj),
      minConfidence: oneOf(
        'minConfidence',
        d.custom.minConfidence,
        ['LOW', 'MED', 'HIGH'] as const,
        customObj,
      ),
      confidenceSizing: flag('confidenceSizing', d.custom.confidenceSizing, customObj),
      tierMult: {
        low: range('low', d.custom.tierMult.low, 0.25, 3, multObj),
        med: range('med', d.custom.tierMult.med, 0.25, 3, multObj),
        high: range('high', d.custom.tierMult.high, 0.25, 3, multObj),
      },
      maxOpen: rawMaxOpen,
      maxPerSide: rawMaxPerSide,
      volCoins: oneOf('volCoins', d.custom.volCoins, [1, 2, 3] as const, customObj),
      spikeCoins: oneOf('spikeCoins', d.custom.spikeCoins, [0, 1, 2] as const, customObj),
    },
  };
}
