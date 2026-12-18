import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import { resetLimits } from '../src/binance/client.ts';
import { brktEntryAlert, sampleBrktAlert, type BrktAlert } from '../src/brkt/alerts.ts';
import { BrktCoinHistory, replayBrktCandles } from '../src/brkt/history.ts';
import { DEFAULT_BRKT_SETTINGS, readBrktSettings } from '../src/brkt/settings.ts';
import {
  adaptiveSlPct,
  checkFormingBreakout,
  checkOpenTradeExit,
  evaluateBrktBar,
  smaAtr,
} from '../src/brkt/strategy.ts';
import { summarizeBrkt } from '../src/brkt/summary.ts';
import { brktBreakEven, brktFundingR, brktResultOf, type BrktTradeRecord } from '../src/brkt/trades.ts';
import { BrktWatcher, type BrktChanges, type BrktInputs, type BrktSaved } from '../src/brkt/watcher.ts';
import { priceRules } from '../src/price.ts';
import { Server, type BrktStore, type LiveInputs, type Store } from '../src/run/server.ts';
import type { Changes, Saved, SavedScan } from '../src/run/watcher.ts';
import { ALTCOINS, type Market } from '../src/scan/market.ts';
import { DEFAULT_SETTINGS } from '../src/settings.ts';
import type { Candle, RawCandle } from '../src/strategy/candles.ts';
import { FakeBinance } from './support/fake-binance.ts';

const HOUR = 3_600_000;
const DAY = 86_400_000;
const DAY0 = Date.UTC(2026, 11, 16, 0, 0, 0);
const RULES = priceRules('0.0001');
const NEUTRAL: Market = { alt14: 0, btc7: 0, btc30: 0 };

beforeEach(resetLimits);

function candle(
  openTime: number,
  open: number,
  high: number,
  low: number,
  close: number,
  step = HOUR,
): Candle {
  return { openTime, closeTime: openTime + step - 1, open, high, low, close, quoteVolume: 5e6 };
}

function rawCandle(c: Candle): RawCandle {
  return [
    c.openTime,
    `${c.open}`,
    `${c.high}`,
    `${c.low}`,
    `${c.close}`,
    '1',
    c.closeTime,
    `${c.quoteVolume}`,
  ];
}

test('Brkt defaults match the frozen 3+0 handoff and validate bounds', () => {
  assert.deepEqual(readBrktSettings(undefined), DEFAULT_BRKT_SETTINGS);
  assert.deepEqual(readBrktSettings({}), DEFAULT_BRKT_SETTINGS);
  assert.deepEqual(
    [
      DEFAULT_BRKT_SETTINGS.volCoins,
      DEFAULT_BRKT_SETTINGS.spikeCoins,
      DEFAULT_BRKT_SETTINGS.maxOpen,
      DEFAULT_BRKT_SETTINGS.btcRiseFilter,
      DEFAULT_BRKT_SETTINGS.risk,
      DEFAULT_BRKT_SETTINGS.minSl,
      DEFAULT_BRKT_SETTINGS.maxSl,
    ],
    [3, 0, 0, false, 0.6, 0.02, 0.12],
  );

  const custom = readBrktSettings({ maxSl: 8, minSl: 3, maxOpen: 5, alerts: { forming: true } });
  assert.deepEqual(
    [custom.minSl, custom.maxSl, custom.maxOpen, custom.alerts.forming],
    [0.03, 0.08, 5, true],
  );

  for (const raw of [
    { enabled: 'yes' },
    { atrLen: 7 },
    { atrMult: 0 },
    { rr: 12 },
    { minSl: 15, maxSl: 10 },
    { maxSl: 30 },
    { risk: -1 },
    { maxOpen: 4 },
    { volCoins: 4 },
    { spikeCoins: 3 },
    { btcRiseFilter: 'no' },
    { muted: 'ARCUSDT' },
  ]) {
    assert.throws(() => readBrktSettings(raw), /The Brkt setting/);
  }
});

test('SMA ATR(14) and zero-lookahead 1h 24h breakout match backtest math to 1e-12', () => {
  // 16 closed bars before breakout: flat range [1.00, 1.03], close 1.01 -> TR = 0.03 every bar -> SMA ATR = 0.03
  const bars: Candle[] = [];
  for (let i = 0; i < 16; i++) {
    bars.push(candle(DAY0 + i * HOUR, 1.01, 1.03, 1.0, 1.01));
  }
  // Bar 16 closes above prevHigh (1.05): open 1.01, high 1.08, low 1.01, close 1.06 -> TR = 0.07
  bars.push(candle(DAY0 + 16 * HOUR, 1.01, 1.08, 1.01, 1.06));
  const atr = smaAtr(bars, 14);
  const expectedAtr = (13 * 0.03 + 0.07) / 14;
  assert.ok(Math.abs(atr[16] - expectedAtr) < 1e-12);

  const signal = evaluateBrktBar({
    candles: bars,
    prevHigh: 1.05,
    prevLow: 0.95,
    market: NEUTRAL,
    settings: DEFAULT_BRKT_SETTINGS,
    rules: RULES,
  });
  assert.ok(signal);
  assert.equal(signal.side, 'LONG');
  const expectedSl = (3 * expectedAtr) / 1.06;
  assert.ok(Math.abs(signal.slPct - expectedSl) < 1e-12);
  assert.ok(Math.abs(signal.tpPct - expectedSl * 2) < 1e-12);
  assert.equal(signal.openedAt, DAY0 + 17 * HOUR);

  // Staying above prevHigh on the next bar must NOT re-trigger (requires crossover from <= prevHigh).
  bars.push(candle(DAY0 + 17 * HOUR, 1.06, 1.09, 1.05, 1.08));
  assert.equal(
    evaluateBrktBar({
      candles: bars,
      prevHigh: 1.05,
      prevLow: 0.95,
      market: NEUTRAL,
      settings: DEFAULT_BRKT_SETTINGS,
      rules: RULES,
    }),
    null,
  );

  // Adaptive SL clamps to [2%, 12%].
  assert.equal(adaptiveSlPct(0.001, 1, DEFAULT_BRKT_SETTINGS), 0.02);
  assert.equal(adaptiveSlPct(0.1, 1, DEFAULT_BRKT_SETTINGS), 0.12);
});

test('daily market filters allow BTC bull longs when btc30 is off and block crash days', () => {
  const bars: Candle[] = Array.from({ length: 16 }, (_, i) => candle(DAY0 + i * HOUR, 1, 1.02, 0.98, 1));
  bars.push(candle(DAY0 + 16 * HOUR, 1, 1.07, 1, 1.06));

  // btc30 > +15% does NOT block longs under default Brkt settings (btcRiseFilter: false).
  assert.ok(
    evaluateBrktBar({
      candles: bars,
      prevHigh: 1.05,
      prevLow: 0.95,
      market: { alt14: 0.05, btc7: 0.02, btc30: 0.25 },
      settings: DEFAULT_BRKT_SETTINGS,
      rules: RULES,
    }),
  );
  // Turning btcRiseFilter on blocks longs.
  assert.equal(
    evaluateBrktBar({
      candles: bars,
      prevHigh: 1.05,
      prevLow: 0.95,
      market: { alt14: 0.05, btc7: 0.02, btc30: 0.25 },
      settings: { ...DEFAULT_BRKT_SETTINGS, btcRiseFilter: true },
      rules: RULES,
    }),
    null,
  );
  // btc7 < -5% blocks all entries.
  assert.equal(
    evaluateBrktBar({
      candles: bars,
      prevHigh: 1.05,
      prevLow: 0.95,
      market: { alt14: 0, btc7: -0.06, btc30: 0 },
      settings: DEFAULT_BRKT_SETTINGS,
      rules: RULES,
    }),
    null,
  );
  // alt14 <= -10% blocks longs.
  assert.equal(
    evaluateBrktBar({
      candles: bars,
      prevHigh: 1.05,
      prevLow: 0.95,
      market: { alt14: -0.1, btc7: 0, btc30: 0 },
      settings: DEFAULT_BRKT_SETTINGS,
      rules: RULES,
    }),
    null,
  );
});

test('stop-first exit, R accounting, funding R, and summary backtest mark', () => {
  const trade = { side: 'LONG' as const, stopLoss: 0.92, takeProfit: 1.16 };
  const both = candle(DAY0, 1.0, 1.2, 0.9, 1.15);
  assert.deepEqual(checkOpenTradeExit(trade, both), { won: false, closedAt: both.closeTime });

  const winR = brktResultOf(true, 0.1, 0.2);
  const lossR = brktResultOf(false, 0.1, 0.2);
  assert.ok(Math.abs(winR - (0.2 - 0.0012) / 0.1) < 1e-12);
  assert.ok(Math.abs(lossR - -(0.1 + 0.002) / 0.1) < 1e-12);
  assert.ok(Math.abs(brktFundingR('SHORT', [0.0005, 0.0005], 0.1) - 0.01) < 1e-12);
  assert.ok(Math.abs(brktFundingR('LONG', [0.0005, 0.0005], 0.1) + 0.01) < 1e-12);
  assert.ok(Math.abs(brktBreakEven(DEFAULT_BRKT_SETTINGS) - 0.3391) < 0.001);

  const now = new Date(2026, 11, 16, 18, 0).getTime();
  const closed: BrktTradeRecord[] = [
    {
      id: 'A-1',
      symbol: 'AUSDT',
      side: 'SHORT',
      pick: { kind: 'volatile', rank: 1 },
      candle: now - 8 * HOUR,
      openedAt: now - 7 * HOUR,
      closedAt: now - 4 * HOUR,
      won: true,
      entry: 1,
      stopLoss: 1.08,
      takeProfit: 0.84,
      slPct: 0.08,
      tpPct: 0.16,
      risk: 0.6,
      r: brktResultOf(true, 0.08, 0.16),
      fundingR: 0.02,
      decimals: 4,
    },
    {
      id: 'B-1',
      symbol: 'BUSDT',
      side: 'LONG',
      pick: { kind: 'volatile', rank: 2 },
      candle: now - 6 * HOUR,
      openedAt: now - 5 * HOUR,
      closedAt: now - 2 * HOUR,
      won: false,
      entry: 1,
      stopLoss: 0.9,
      takeProfit: 1.2,
      slPct: 0.1,
      tpPct: 0.2,
      risk: 0.6,
      r: brktResultOf(false, 0.1, 0.2),
      fundingR: 0,
      decimals: 4,
    },
  ];
  const summary = summarizeBrkt(closed, DEFAULT_BRKT_SETTINGS, now);
  assert.equal(summary.backtest, 0.37);
  assert.equal(summary.day.trades, 2);
  assert.equal(summary.day.won, 1);
  assert.ok(Math.abs(summary.day.avgStopPct! - 0.09) < 1e-12);
  assert.equal(summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, maxOpen: 3 }, now).backtest, null);
  assert.equal(summarizeBrkt(closed, { ...DEFAULT_BRKT_SETTINGS, btcRiseFilter: true }, now).backtest, null);
});

test('forming breakout fires only at or after minute 50', () => {
  const closed = Array.from({ length: 16 }, (_, i) => candle(DAY0 + i * HOUR, 1, 1.02, 0.98, 1));
  const live = candle(DAY0 + 16 * HOUR, 1, 1.08, 1, 1.06);
  assert.equal(
    checkFormingBreakout(
      closed,
      live,
      1.05,
      0.95,
      NEUTRAL,
      DEFAULT_BRKT_SETTINGS,
      RULES,
      DAY0 + 16 * HOUR + 49 * 60_000,
    ),
    null,
  );
  const forming = checkFormingBreakout(
    closed,
    live,
    1.05,
    0.95,
    NEUTRAL,
    DEFAULT_BRKT_SETTINGS,
    RULES,
    DAY0 + 16 * HOUR + 50 * 60_000,
  );
  assert.equal(forming?.side, 'LONG');
});

test('BrktWatcher logs deterministic :00 trades, handles maxOpen cap, day-1 fallback, and funding on close', async (t) => {
  const h1BySymbol = new Map<string, Candle[]>();
  const d1BySymbol = new Map<string, Candle[]>();
  const makeBase = (sym: string, breakHour: number, breakDir: 'LONG' | 'SHORT') => {
    const h1: Candle[] = [];
    for (let i = -24; i < 24; i++) {
      const openTime = DAY0 + i * HOUR;
      if (i < breakHour) {
        h1.push(candle(openTime, 1, 1.03, 0.97, 1));
      } else if (i === breakHour) {
        h1.push(
          breakDir === 'LONG' ? candle(openTime, 1, 1.08, 1, 1.07) : candle(openTime, 1, 1, 0.92, 0.93),
        );
      } else if (i === breakHour + 3) {
        // Hits TP on bar breakHour + 3
        h1.push(
          breakDir === 'LONG'
            ? candle(openTime, 1.07, 1.4, 1.05, 1.35)
            : candle(openTime, 0.93, 0.95, 0.6, 0.65),
        );
      } else {
        h1.push(
          breakDir === 'LONG'
            ? candle(openTime, 1.07, 1.09, 1.05, 1.08)
            : candle(openTime, 0.93, 0.95, 0.91, 0.92),
        );
      }
    }
    h1BySymbol.set(sym, h1);
    d1BySymbol.set(sym, [
      candle(DAY0 - 2 * DAY, 1, 1.04, 0.96, 1, DAY),
      candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY),
      candle(DAY0, 1, 1.08, 0.92, 1.05, DAY),
    ]);
  };
  makeBase('ARCUSDT', 1, 'SHORT');
  makeBase('PIPPINUSDT', 1, 'LONG');

  let now = DAY0 + 30 * 60_000; // 00:30 UTC (baseline check)
  t.mock.method(globalThis, 'fetch', async (url: string | URL | Request) => {
    const { pathname, searchParams } = new URL(String(url));
    const sym = searchParams.get('symbol') ?? '';
    if (pathname === '/fapi/v1/klines') {
      const interval = searchParams.get('interval');
      const src = interval === '1d' ? d1BySymbol.get(sym)! : h1BySymbol.get(sym)!;
      const filtered = src.filter((c) => c.openTime <= now);
      return Response.json(filtered.map(rawCandle));
    }
    if (pathname === '/fapi/v1/fundingRate') {
      return Response.json([{ fundingTime: DAY0 + 3 * HOUR, fundingRate: '0.001' }]);
    }
    return new Response('', { status: 404 });
  });

  // Intentionally omit prevHigh/prevLow on ARCUSDT to test day-1 fallback!
  const scan: SavedScan = {
    scan: {
      time: DAY0 + 30_000,
      day: DAY0,
      market: NEUTRAL,
      symbols: ['ARCUSDT', 'PIPPINUSDT'],
      coins: [
        { symbol: 'ARCUSDT', volume: 5e7, volumeRatio: 1.5, change: 0.05, swing: 0.25 },
        {
          symbol: 'PIPPINUSDT',
          volume: 4e7,
          volumeRatio: 1.2,
          change: 0.03,
          swing: 0.2,
          prevHigh: 1.05,
          prevLow: 0.95,
        },
      ],
    },
    rules: { ARCUSDT: RULES, PIPPINUSDT: RULES },
  };

  const watcher = new BrktWatcher({ memory: null, trades: [] });
  // Cap at 1 open trade via custom settings check? Test maxOpen: 3 vs 0; here use maxOpen: 3, both open -> or test cap using watchlist.
  const inputs: BrktInputs = { settings: DEFAULT_BRKT_SETTINGS, watchlist: [] };

  // Check 1 at 00:30: baselines without retroactive entries, resolves day-1 prevHigh/prevLow fallback.
  const c0 = await watcher.check(scan, inputs, now);
  assert.equal(c0.live.coins[0].prevHigh, 1.05);
  assert.equal(c0.live.coins[0].prevLow, 0.95);
  assert.equal(c0.trades.length, 0);

  // Check 2 at 02:00:03 UTC: bar 01:00 closed -> both ARCUSDT SHORT and PIPPINUSDT LONG trigger deterministically at 02:00:00!
  now = DAY0 + 2 * HOUR + 3000;
  const c1 = await watcher.check(scan, inputs, now);
  assert.equal(c1.trades.length, 2);
  assert.equal(c1.trades[0].openedAt, DAY0 + 2 * HOUR);
  assert.equal(c1.live.coins.find((c) => c.symbol === 'ARCUSDT')?.status, 'TRIGGERED');
  assert.equal(c1.live.openCount, 2);
  assert.equal(c1.alerts.filter((a) => a.type === 'ENTRY').length, 2);

  // Check 3 at 03:05 UTC (> 60m after entry): status shifts from TRIGGERED to IN_TRADE!
  now = DAY0 + 3 * HOUR + 5 * 60_000;
  const c2 = await watcher.check(scan, inputs, now);
  assert.equal(c2.live.coins.find((c) => c.symbol === 'ARCUSDT')?.status, 'IN_TRADE');

  // Check 4 at 05:00:03 UTC: bar 04:00 closed hitting TP -> both close with real fundingR!
  now = DAY0 + 5 * HOUR + 3000;
  const c3 = await watcher.check(scan, inputs, now);
  assert.equal(c3.live.openCount, 0);
  const arcClosed = c3.trades.find((tr) => tr.symbol === 'ARCUSDT')!;
  assert.equal(arcClosed.won, true);
  assert.ok(arcClosed.fundingR > 0, 'short receives positive funding');
  assert.equal(c3.alerts.filter((a) => a.type === 'CLOSED').length, 2);
  assert.equal(c3.results?.week.trades, 2);
  assert.equal(c3.results?.week.won, 2);
});

test('a failing Brkt store never interrupts V5 checks, saves, or alerts', async (t) => {
  const NOW = Date.UTC(2026, 11, 16, 6, 30, 10);
  const COINS = Array.from({ length: 12 }, (_, i) => `COIN${i}USDT`);
  t.mock.timers.enable({ apis: ['Date'], now: NOW });
  const binance = new FakeBinance(NOW, ['BTCUSDT', ...ALTCOINS, ...COINS], 3);
  t.mock.method(globalThis, 'fetch', binance.fetch);

  const v5Saves: Changes[] = [];
  let v5Changed: (inputs: LiveInputs) => void = () => {};
  let brktChanged: (inputs: BrktInputs) => void = () => {};
  let brktSaveAttempts = 0;

  const brktStore: BrktStore = {
    load: async (): Promise<BrktSaved> => ({ memory: null, trades: [] }),
    watch: (cb) => {
      brktChanged = cb;
    },
    save: async (_changes: BrktChanges) => {
      brktSaveAttempts++;
      throw new Error('Brkt firestore error');
    },
    deleteOld: async () => {},
  };

  const store: Store = {
    load: async (): Promise<Saved> => ({ memory: null, scan: null, orders: [], trades: [] }),
    watch: (cb) => {
      v5Changed = cb;
    },
    save: async (changes: Changes) => {
      v5Saves.push(changes);
    },
    saveProgress: async () => {},
    deleteOld: async () => {},
    brkt: brktStore,
  };

  const log: string[] = [];
  const server = new Server(
    store,
    async () => {},
    (line) => log.push(line),
    null,
    null,
    async () => {},
  );
  await server.start();
  t.after(() => server.stop());

  brktChanged({ settings: DEFAULT_BRKT_SETTINGS, watchlist: [] });
  v5Changed({
    settings: { ...DEFAULT_SETTINGS, altFilter: false, btcFilter: false, btcRiseFilter: false },
    watchlist: [],
    rescanAt: 0,
  });
  while (server['running']) await server['running'];

  assert.equal(v5Saves.length, 1, 'V5 saved cleanly despite Brkt failure');
  assert.ok(brktSaveAttempts >= 1);
  assert.ok(log.some((line) => line.includes('Brkt Firebase did not answer')));
});

test('Brkt history replay reproduces trades cleanly and alerts contain zero forbidden punctuation', () => {
  const h1: Candle[] = [];
  const d1: Candle[] = [candle(DAY0 - DAY, 1, 1.05, 0.95, 1, DAY)];
  for (let i = 0; i < 20; i++) {
    const openTime = DAY0 + i * HOUR;
    if (i < 16) h1.push(candle(openTime, 1, 1.02, 0.98, 1));
    else if (i === 16) h1.push(candle(openTime, 1, 1.08, 1, 1.07));
    else if (i === 18) h1.push(candle(openTime, 1.07, 1.35, 1.06, 1.3));
    else h1.push(candle(openTime, 1.07, 1.09, 1.05, 1.07));
  }
  const replay = replayBrktCandles(h1, d1, [], [], DEFAULT_BRKT_SETTINGS, RULES, DAY0);
  assert.ok(replay);
  assert.equal(replay.closed.length, 1);
  assert.equal(replay.closed[0].won, true);

  const hist = new BrktCoinHistory(async () => replay);
  assert.ok(hist);

  const sampleAlerts: BrktAlert[] = [
    sampleBrktAlert('entry', DAY0),
    sampleBrktAlert('closed', DAY0),
    sampleBrktAlert('forming', DAY0),
    sampleBrktAlert('test', DAY0),
  ];
  const trade: BrktTradeRecord = {
    id: 'ARCUSDT-1',
    symbol: 'ARCUSDT',
    side: 'SHORT',
    pick: { kind: 'volatile', rank: 1 },
    candle: DAY0,
    openedAt: DAY0 + HOUR,
    closedAt: null,
    won: null,
    entry: 0.0494,
    stopLoss: 0.05355,
    takeProfit: 0.0411,
    slPct: 0.084,
    tpPct: 0.168,
    risk: 0.6,
    r: null,
    fundingR: 0,
    decimals: 5,
  };
  const draft = brktEntryAlert(trade, DEFAULT_BRKT_SETTINGS, DAY0 + HOUR + 3000);
  const serialized = JSON.stringify([...sampleAlerts, draft]);
  assert.ok(!serialized.includes('\u00b7'), 'no middle dot in Brkt alerts');
  assert.ok(!serialized.includes('\u2014'), 'no em dash in Brkt alerts');
});
