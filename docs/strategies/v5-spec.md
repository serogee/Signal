# V5 ("On the Cross") Strategy Specification

Live specification for the V5 strategy running alongside Brkt3 in V-Signal.

- **Original reference implementations:** [reference/V5 Android app handoff.md](../../reference/V5%20Android%20app%20handoff.md) (sections 3 to 5), [reference/V5 coin scanner.html](../../reference/V5%20coin%20scanner.html), and [reference/V5 Trend Magic helper.pine](../../reference/V5%20Trend%20Magic%20helper.pine).
- **Pre-registered forward audit:** [docs/strategies/v5-forward-audit.md](v5-forward-audit.md).
- **Historical research:** [docs/research/v5/](../research/v5/).

## Core Strategy Rules

| Component                     | Default / Behavior                                                                                                                                                                                                                            |
| ----------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Universe**                  | Active Binance USDT-M coin perpetuals (`>= $20M` yesterday quote volume, 8 contiguous completed daily candles)                                                                                                                                |
| **Daily coin list**           | `2+2` default (`volCoins = 2` top daily swing + `spikeCoins = 2` top volume-ratio spikes with `< 8%` daily move; configurable `volCoins` `1..3`, `spikeCoins` `0..2`). If fewer spikes qualify, top volatility coins backfill the list.       |
| **Timeframes**                | Entry timeframe fixed at `1m`; higher timeframe configurable (`15m` default, `30m`, or `1h`).                                                                                                                                                 |
| **Entry checks**              | Four live checks combining higher-timeframe Trend Magic direction and MACD alignment with 1m cross-level touch and 1m MACD confirmation (`server/src/strategy/setup.ts`).                                                                     |
| **Stop loss and take profit** | Fixed `4%` SL / `8%` TP default (`stopLoss = 0.04`, `takeProfit = 0.08`), rounded conservatively to Binance price steps (`server/src/price.ts`).                                                                                              |
| **Macro market filters**      | `altFilter = true` (`Alt14 <= -10%` blocks longs, `>= +10%` blocks shorts), `btcFilter = true` (`BTC 7d < -5%` blocks both), `btcRiseFilter = true` (`BTC 30d > +15%` blocks longs). All three are configurable in Settings.                  |
| **Concurrency**               | At most one open trade per symbol at a time, matching the backtest and Pine helper.                                                                                                                                                           |
| **Early warning**             | `ALMOST` alert fires when price is within `2%` of the entry level while one check remains.                                                                                                                                                    |
| **Late entry (`Enter now`)**  | Unlocks live-price TP/SL sizing during an open trade for up to 8 hours unless the higher-timeframe Trend Magic line turns against the trade, higher-timeframe MACD turns after 30 minutes, the signal hits SL/TP, or the server goes offline. |

## Server Deviations From Original Handoff

| Handoff                                    | Production Server                                                                           | Reason                                         |
| ------------------------------------------ | ------------------------------------------------------------------------------------------- | ---------------------------------------------- |
| Phone runs all calculations                | Local Node.js server runs calculations and writes to Firestore                              | Android OEMs stop long-running background apps |
| Trigger inspects only first 3s of a minute | Each closed 1m candle is also compared against the order level before it                    | Prevents missed touches later in the minute    |
| Coin can re-arm immediately                | Strictly one active trade per coin at a time                                                | Matches backtest risk accounting               |
| Entry updates logged only                  | Silent `Move order` alert when entry shifts `> 0.05%`                                       | Stale resting orders degrade edge              |
| Cancel only on failed check                | Also cancels (`Remove order`) if macro filter blocks the side or coin leaves the daily list | Prevents orphaned resting orders               |

## Static Backtest Bundle and Daily Sync

- **Bundled binary:** `android/app/src/main/res/raw/v5_backtest_binance.bin` (`V52` gzipped trade-level binary, `2021-01-01` to `2026-12-22`, full 686-symbol zero-survivorship Binance USDT-M universe for `2+2` (`3,565` trades) and `2+1` (`2,764` trades)).
- **Daily forward sync:** `server/src/results/backtest-sync.ts` steps completed UTC days forward into `results/backtestDelta` (`V5_BACKTEST_SEED_VERSION = 1`).
- **Parity check:** `server/test/reference.test.ts` and `npm run server:compare` verify agreement with `reference/V5 coin scanner.html`.
