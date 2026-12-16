import { readFileSync } from 'node:fs';
import { createContext, runInContext } from 'node:vm';

const FILE = new URL('../../../reference/V5 coin scanner.html', import.meta.url);

export interface ReferenceCoin {
  s: string;
  type: string;
  qv: number;
  volr: number;
  chg: number;
  rng: number;
}

export interface ReferenceResult {
  /** Color of the 1-minute line: 1 is green, -1 is red. */
  cur: number;
  dir: number;
  lv: number;
  ok: { z1: boolean; s1: boolean; t15: boolean; z15: boolean };
  armed: boolean;
  primed: boolean;
  touched: boolean;
  price: number;
  asOf: number;
}

export interface ReferenceScanner {
  findCoins(): Promise<void>;
  analyze(coin: { s: string }): Promise<ReferenceResult>;
  sideBlocked(direction: number): string;
  state(): { coins: ReferenceCoin[]; alt14: number; btc7: number };
}

/** Runs the script of the original scanner page, unchanged, with a fake page around it. */
export function loadReference(fetch: typeof globalThis.fetch, now: () => number): ReferenceScanner {
  const script = readFileSync(FILE, 'utf8').match(/<script>([\s\S]*)<\/script>/)![1];
  const elements = new Map<string, object>();
  const element = () => ({ checked: true, value: '4/8', textContent: '', addEventListener() {} });
  const context = createContext({
    fetch,
    window: {},
    document: {
      getElementById: (id: string) => elements.get(id) ?? elements.set(id, element()).get(id),
    },
    localStorage: { getItem: () => null, setItem() {} },
    setTimeout,
    clearTimeout,
    Date: class extends Date {
      static now = now;
    },
  });
  const end = script.lastIndexOf('}');
  const expose = 'globalThis.scanner={findCoins,analyze,sideBlocked,state:()=>({coins,alt14,btc7})};';
  runInContext(`${script.slice(0, end)};${expose}}`, context);
  return (context as unknown as { scanner: ReferenceScanner }).scanner;
}
