import { fetchSymbols } from '../binance/client.ts';
import { isTradable, type SymbolInfo } from '../scan/pick-coins.ts';
import type { DualLotRules, LotFilter } from './sizing.ts';

const LOT_CACHE_TTL = 6 * 3_600_000;

export const DEFAULT_DUAL_LOT_RULES: DualLotRules = {
  marketLot: { stepSize: 0.001, minQty: 0.001, maxQty: 1_000_000 },
  limitLot: { stepSize: 0.001, minQty: 0.001, maxQty: 1_000_000 },
  minNotional: 5,
};

function parseLotFilter(
  filter: { stepSize?: string; minQty?: string; maxQty?: string } | undefined,
): LotFilter | null {
  if (!filter) return null;
  const stepSize = Number(filter.stepSize);
  const minQty = Number(filter.minQty);
  const maxQty = Number(filter.maxQty);
  if (!Number.isFinite(stepSize) || stepSize <= 0 || !Number.isFinite(minQty) || minQty < 0) return null;
  return {
    stepSize,
    minQty,
    maxQty: Number.isFinite(maxQty) && maxQty > 0 ? maxQty : 1_000_000_000,
  };
}

/** Extracts MARKET_LOT_SIZE, LOT_SIZE, and MIN_NOTIONAL / NOTIONAL filters from Binance exchangeInfo. */
export function parseDualLotRules(symbol: SymbolInfo): DualLotRules | null {
  const limitLot = parseLotFilter(symbol.filters.find((f) => f.filterType === 'LOT_SIZE'));
  const marketLot =
    parseLotFilter(symbol.filters.find((f) => f.filterType === 'MARKET_LOT_SIZE')) ?? limitLot;
  if (!marketLot || !limitLot) return null;
  const notionalFilter = symbol.filters.find(
    (f) => f.filterType === 'MIN_NOTIONAL' || f.filterType === 'NOTIONAL',
  );
  const rawMinNotional = Number(notionalFilter?.notional ?? notionalFilter?.minNotional ?? 5);
  const minNotional = Number.isFinite(rawMinNotional) && rawMinNotional > 0 ? rawMinNotional : 5;
  return { marketLot, limitLot, minNotional };
}

/** Daily-cached map of Binance USDT-M symbol lot rules used by both Demo Bot and Live Bot sizing. */
export class LotRulesCache {
  private readonly fetcher: () => Promise<SymbolInfo[]>;
  private loadedAt = 0;
  private rules = new Map<string, DualLotRules>();

  constructor(fetcher: () => Promise<SymbolInfo[]> = fetchSymbols) {
    this.fetcher = fetcher;
  }

  /** Returns true when lot rules have never loaded or will expire within leadMs. */
  isStale(now = Date.now(), leadMs = 10 * 60_000): boolean {
    if (this.loadedAt === 0 || this.rules.size === 0) return true;
    const ttl = Math.max(0, LOT_CACHE_TTL - Math.max(0, leadMs));
    return Math.abs(now - this.loadedAt) >= ttl;
  }

  /** Returns live exchange lot rules, or null (fail-closed) if the symbol is absent from exchangeInfo. */
  async get(symbol: string, now = Date.now()): Promise<DualLotRules | null> {
    if (this.loadedAt === 0 || Math.abs(now - this.loadedAt) >= LOT_CACHE_TTL || !this.rules.has(symbol)) {
      await this.refresh(now);
    }
    return this.rules.get(symbol) ?? null;
  }

  async refresh(now = Date.now()): Promise<void> {
    const symbols = await this.fetcher();
    const next = new Map<string, DualLotRules>();
    for (const s of symbols.filter(isTradable)) {
      const parsed = parseDualLotRules(s);
      if (parsed) next.set(s.symbol, parsed);
    }
    if (next.size > 0) {
      this.rules = next;
      this.loadedAt = now;
    }
  }

  seed(entries: Record<string, DualLotRules>, now = Date.now()): void {
    this.rules = new Map(Object.entries(entries));
    this.loadedAt = now;
  }
}
