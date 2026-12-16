import { directionOf, type Side } from './strategy/setup.ts';

/** What Binance accepts for a coin. */
export interface PriceRules {
  /** Smallest price step, such as 0.00001. */
  tick: number;
  /** Digits after the point that the step needs. */
  decimals: number;
}

// Division leaves tiny errors, such as 0.3 / 0.1 = 2.9999999999999996.
const TINY = 1e-9;

/** Reads a step as Binance writes it, such as "0.0000100". */
export function priceRules(tickSize: string): PriceRules {
  const decimals = tickSize.replace(/0+$/, '').split('.')[1]?.length ?? 0;
  return { tick: Number(tickSize), decimals };
}

/** Numbers like 0.02617 from a count of steps, without errors such as 0.026170000000000002. */
const fromSteps = (steps: number, rules: PriceRules): number =>
  Number((steps * rules.tick).toFixed(rules.decimals));

export const roundPrice = (price: number, rules: PriceRules): number =>
  fromSteps(Math.round(price / rules.tick), rules);

export interface OrderPrices {
  entry: number;
  stopLoss: number;
  takeProfit: number;
}

/**
 * The prices to type into Binance. The stop is rounded toward the entry, so rounding never makes the risk
 * bigger than the one in Settings.
 */
export function roundOrder(
  side: Side,
  entry: number,
  terms: { stopLoss: number; takeProfit: number },
  rules: PriceRules,
): OrderPrices {
  const direction = directionOf(side);
  const steps = Math.round(entry / rules.tick);
  const stop = steps * (1 - direction * terms.stopLoss);
  return {
    entry: fromSteps(steps, rules),
    stopLoss: fromSteps(side === 'LONG' ? Math.ceil(stop - TINY) : Math.floor(stop + TINY), rules),
    takeProfit: fromSteps(Math.round(steps * (1 + direction * terms.takeProfit)), rules),
  };
}
