import { waitForRoom } from '../src/binance/client.ts';
import { CoinFeed } from '../src/run/coin-feed.ts';
import { setupAt } from '../src/strategy/setup.ts';
import { loadReference } from './support/reference-scanner.ts';

// npm run server:compare: both programs read the live prices of today's coins, and must say the same.
let refused = false;
// The scanner keeps asking after a refusal, which makes a ban longer, so nothing is sent after the first one.
const careful = async (url: string | URL | Request): Promise<Response> => {
  if (refused) throw new Error('Binance refused a request');
  await waitForRoom();
  const response = await fetch(url);
  refused = response.status === 418 || response.status === 429;
  return response;
};
const reference = loadReference(careful, Date.now);
await reference.findCoins();
let different = 0;
for (const { s } of reference.state().coins) {
  for (let attempt = 1; ; attempt++) {
    const feed = new CoinFeed(s, '15m');
    const [expected, analysis] = await Promise.all([reference.analyze({ s }), feed.read(Date.now())]);
    const last = analysis.candles.length - 1;
    // A candle can close between the two reads, so that pair is read again.
    if (analysis.candles[last].closeTime !== expected.asOf && attempt < 3) continue;
    const { phase, side, level } = setupAt(analysis, last, () => null);
    const ours = `${side} ${phase} ${level}`;
    const state = expected.armed ? 'READY' : expected.primed ? 'ALMOST' : 'WAITING';
    const theirs = `${expected.dir === 1 ? 'LONG' : 'SHORT'} ${state} ${expected.lv}`;
    if (ours !== theirs) different++;
    console.log(
      `${ours === theirs ? 'same     ' : 'DIFFERENT'} ${s.padEnd(16)} ${ours}${ours === theirs ? '' : ` / ${theirs}`}`,
    );
    break;
  }
}
console.log(different === 0 ? '\nThe server and the scanner agree.' : `\n${different} coins differ.`);
process.exitCode = different === 0 ? 0 : 1;
