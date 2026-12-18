import type { PriceRules } from '../price.ts';
import type { Side } from '../strategy/setup.ts';
import type { BrktSettings } from './settings.ts';
import { brktNetR, type BrktTradeRecord } from './trades.ts';

export type BrktAlertType = 'ENTRY' | 'CLOSED' | 'FORMING' | 'NEW_LIST' | 'TEST';

export interface BrktAlert {
  id: string;
  number: number;
  type: BrktAlertType;
  time: number;
  expiresAt: number;
  keepUntil: number;
  notify: boolean;
  symbol: string | null;
  side: Side | null;
  entry: number | null;
  stopLoss: number | null;
  takeProfit: number | null;
  slPct: number | null;
  tpPct: number | null;
  sizeUsd: number | null;
  r: number | null;
  dollars: number | null;
  won: boolean | null;
  text: string | null;
  decimals: number;
}

export type BrktAlertDraft = Omit<BrktAlert, 'id' | 'number'>;

const HOUR = 3_600_000;
const DAY = 86_400_000;
const FORMING_WINDOW = 10 * 60_000;

const EMPTY = {
  symbol: null,
  side: null,
  entry: null,
  stopLoss: null,
  takeProfit: null,
  slPct: null,
  tpPct: null,
  sizeUsd: null,
  r: null,
  dollars: null,
  won: null,
  text: null,
};

export function brktEntryAlert(trade: BrktTradeRecord, settings: BrktSettings, now: number): BrktAlertDraft {
  const time = trade.openedAt;
  const keepUntil = time + DAY;
  const sizeUsd = trade.slPct > 0 ? Math.round((trade.risk / trade.slPct) * 100) / 100 : 0;
  return {
    ...EMPTY,
    type: 'ENTRY',
    time,
    expiresAt: time + HOUR,
    keepUntil,
    notify:
      settings.enabled &&
      settings.alerts.enabled &&
      settings.alerts.entry &&
      !settings.muted.includes(trade.symbol) &&
      keepUntil > now,
    symbol: trade.symbol,
    side: trade.side,
    entry: trade.entry,
    stopLoss: trade.stopLoss,
    takeProfit: trade.takeProfit,
    slPct: trade.slPct,
    tpPct: trade.tpPct,
    sizeUsd,
    decimals: trade.decimals,
  };
}

export function brktClosedAlert(trade: BrktTradeRecord, settings: BrktSettings, now: number): BrktAlertDraft {
  const time = trade.closedAt ?? now;
  const keepUntil = time + DAY;
  const netR = brktNetR(trade);
  const dollars = netR * trade.risk;
  return {
    ...EMPTY,
    type: 'CLOSED',
    time,
    expiresAt: keepUntil,
    keepUntil,
    notify:
      settings.enabled &&
      settings.alerts.enabled &&
      settings.alerts.closed &&
      !settings.muted.includes(trade.symbol) &&
      keepUntil > now,
    symbol: trade.symbol,
    side: trade.side,
    entry: trade.entry,
    stopLoss: trade.stopLoss,
    takeProfit: trade.takeProfit,
    slPct: trade.slPct,
    tpPct: trade.tpPct,
    r: Math.round(netR * 100) / 100,
    dollars: Math.round(dollars * 100) / 100,
    won: trade.won,
    text: trade.won ? 'Target hit' : 'Stop hit',
    decimals: trade.decimals,
  };
}

export function brktFormingAlert(
  symbol: string,
  side: Side,
  prices: { entry: number; stopLoss: number; takeProfit: number },
  slPct: number,
  tpPct: number,
  rules: PriceRules,
  settings: BrktSettings,
  now: number,
): BrktAlertDraft {
  const expiresAt = now + FORMING_WINDOW;
  const sizeUsd = slPct > 0 ? Math.round((settings.risk / slPct) * 100) / 100 : 0;
  return {
    ...EMPTY,
    type: 'FORMING',
    time: now,
    expiresAt,
    keepUntil: expiresAt,
    notify:
      settings.enabled &&
      settings.alerts.enabled &&
      settings.alerts.forming &&
      !settings.muted.includes(symbol) &&
      expiresAt > now,
    symbol,
    side,
    entry: prices.entry,
    stopLoss: prices.stopLoss,
    takeProfit: prices.takeProfit,
    slPct,
    tpPct,
    sizeUsd,
    text: '10 minutes to 1h close',
    decimals: rules.decimals,
  };
}

export const brktNewListAlert = (time: number, coins: number): BrktAlertDraft => ({
  ...EMPTY,
  type: 'NEW_LIST',
  time,
  expiresAt: time,
  keepUntil: time,
  notify: false,
  text: `${coins} coins`,
  decimals: 0,
});

const BRKT_SAMPLES: Record<string, Partial<BrktAlert>> = {
  entry: {
    type: 'ENTRY',
    symbol: 'ARCUSDT',
    side: 'SHORT',
    entry: 0.0494,
    stopLoss: 0.05355,
    takeProfit: 0.0411,
    slPct: 0.084,
    tpPct: 0.168,
    sizeUsd: 7.14,
    decimals: 5,
  },
  closed: {
    type: 'CLOSED',
    symbol: 'PIPPINUSDT',
    side: 'SHORT',
    entry: 0.02517,
    stopLoss: 0.02819,
    takeProfit: 0.01913,
    slPct: 0.12,
    tpPct: 0.24,
    r: 1.98,
    dollars: 1.19,
    won: true,
    text: 'Target hit',
    decimals: 5,
  },
  forming: {
    type: 'FORMING',
    symbol: 'ARCUSDT',
    side: 'SHORT',
    entry: 0.0494,
    stopLoss: 0.05355,
    takeProfit: 0.0411,
    slPct: 0.084,
    tpPct: 0.168,
    sizeUsd: 7.14,
    text: '10 minutes to 1h close',
    decimals: 5,
  },
  test: {
    type: 'TEST',
    symbol: null,
    side: null,
    decimals: 0,
  },
};

export const BRKT_SAMPLE_NAMES = Object.keys(BRKT_SAMPLES);

export function sampleBrktAlert(name: string, now: number): BrktAlert {
  const sample = BRKT_SAMPLES[name];
  if (!sample) throw new Error(`Use one of: ${BRKT_SAMPLE_NAMES.join(', ')}`);
  return {
    ...EMPTY,
    id: `brkt-sample-${now}`,
    number: 0,
    type: 'TEST',
    time: now,
    expiresAt: now + HOUR,
    keepUntil: now + DAY,
    notify: true,
    decimals: 0,
    ...sample,
  };
}
