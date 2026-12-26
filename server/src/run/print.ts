import { pool } from '../binance/client.ts';
import { describeCheck } from '../messages.ts';
import { roundOrder, roundPrice, type PriceRules } from '../price.ts';
import { blockReason } from '../scan/market.ts';
import { pickCoins, type PickedCoin } from '../scan/pick-coins.ts';
import { fetchRules, scanMarket, type Scan } from '../scan/scan.ts';
import { DEFAULT_SETTINGS as settings } from '../settings.ts';
import { setupAt, type Setup } from '../strategy/setup.ts';
import { CoinFeed } from './coin-feed.ts';
import { printConsole } from './log.ts';

const percent = (share: number): string => `${share < 0 ? '' : '+'}${(share * 100).toFixed(1)}%`;

async function scanNow(): Promise<{ scan: Scan; picked: PickedCoin[]; rules: Map<string, PriceRules> }> {
  const rules = await fetchRules();
  const scan = await scanMarket([...rules.keys()], Date.now());
  return { scan, picked: pickCoins(scan.coins, settings.spikeCoins), rules };
}

/** npm run server:scan */
export async function printScan(): Promise<void> {
  const { scan, picked } = await scanNow();
  printConsole(
    'Server',
    `${scan.symbols.length} coins, ${scan.coins.length} above $20M, ${picked.length} picked`,
  );
  const { alt14, btc7, btc30 } = scan.market;
  printConsole(
    'Server',
    `Altcoins 14 days ${percent(alt14)}, BTC 7 days ${percent(btc7)}, BTC 30 days ${percent(btc30)}`,
  );
  for (const { symbol, kind, rank } of picked) {
    const coin = scan.coins.find((c) => c.symbol === symbol)!;
    printConsole(
      'Server',
      `${`${kind} ${rank}`.padEnd(11)} ${symbol.padEnd(16)} $${Math.round(coin.volume / 1e6)}M  ` +
        `${coin.volumeRatio.toFixed(1)}x usual  moved ${percent(coin.change)}  swing ${percent(coin.swing)}`,
    );
  }
}

const STATUS: Record<Setup['phase'], string> = {
  LOADING: 'not enough candles',
  WAITING: 'not ready',
  ALMOST: 'almost ready',
  READY: 'READY',
  BLOCKED: 'blocked',
};

/** npm run server:check */
export async function printCheck(): Promise<void> {
  const { scan, picked, rules } = await scanNow();
  await pool(picked, 4, async ({ symbol }) => {
    const analysis = await new CoinFeed(symbol, settings.bigger).read(Date.now());
    const setup = setupAt(analysis, analysis.candles.length - 1, (side) =>
      blockReason(scan.market, settings, side),
    );
    const coinRules = rules.get(symbol)!;
    const prices = roundOrder(setup.side, setup.level, settings, coinRules);
    const price = (analysis.live ?? analysis.candles.at(-1)!).close;
    const missing = setup.checks.filter((c) => !c.passed).map((c) => describeCheck(c, settings.bigger));
    printConsole(
      'V5',
      `${symbol.padEnd(16)} ${setup.side.padEnd(5)} ${STATUS[setup.phase].padEnd(13)} ` +
        `price ${roundPrice(price, coinRules)}  entry ${prices.entry}  stop ${prices.stopLoss}  ` +
        `target ${prices.takeProfit}${[setup.blocked, ...missing]
          .filter(Boolean)
          .map((text) => `\n  ${text}`)
          .join('')}`,
    );
  });
}
