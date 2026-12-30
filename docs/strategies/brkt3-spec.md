# Brkt3 (`BRKT3_G_NOBR_CTOI`) Production Design and Implementation Specification

> **Status:** Frozen production specification
> **Strategy ID:** `BRKT3` (`BRKT3_G_NOBR_CTOI`, `BRKT_STRATEGY_VERSION = 3`, `BACKTEST_SEED_VERSION = 8`)
> **Static Backtest Window:** `2022-01-01` through `2026-12-24` UTC (`3_2 MED+`: `N = 964`, `429` wins, `44.50%` WR, `+304.51R` NetR, `15.47R` MaxDD, `47/60` green months, `5/5` green years; `2022-01-01..2026-12-20` clean-room parity reference: `N = 961`, `44.54%` WR, `+304.68R`, `CompCal 5.58`, `DaySh 2.83`, `FlatDD 15.47R`).
> **Scope:** Upgrades the isolated `brkt` vertical (`server/src/brkt/`, `server/src/binance/`, `server/src/strategy/candles.ts`, `contract/brkt-*.json`, `android/.../brkt/`, `android/.../settings/BrktSettingsPage.kt`) in place, plus bundles fixes for five `v0.5.0` client and sync bugs. Leaves V5 untouched.

---

## 1. Delta from `v0.5.0` (`Brkt2`)

`Brkt3` introduces five frozen strategy upgrades under `BRKT_STRATEGY_VERSION = 3`:

|  #  | Component                         | `v0.5.0` (`Brkt2`)                          | Frozen `Brkt3` (`BRKT3_G_NOBR_CTOI`)                                                                                                   |
| :-: | :-------------------------------- | :------------------------------------------ | :------------------------------------------------------------------------------------------------------------------------------------- |
|  1  | **Liquidity Skip (`V50_SKIP`)**   | Trade all Top-3 picks (`>= $20M`)           | Rank Top-3 from `>= $20M` pool by `(H - L) / C`; skip any pick with `yestVolume < $50M` without backfilling rank 4                     |
|  2  | **Rule `C` (Score-3 Trap Gate)**  | `score >= 3` (`MED+`)                       | `score >= 4` OR (`score == 3 && checks.retailTrapped`)                                                                                 |
|  3  | **Breakout Level (`R24`)**        | Static yesterday UTC `prevHigh` / `prevLow` | Rolling prior 24 closed 1h bars: `max(high[i-24 : i])` / `min(low[i-24 : i])` (strictly excluding bar `i`; requires `i >= 24`)         |
|  4  | **Contract OI Gate (`CTOI12M5`)** | None                                        | 12h Binance Contract OI change `>= -5.0%` (`(oiNow - oiPrev12h) / oiPrev12h >= -0.05`, fail-closed)                                    |
|  5  | **Taker Flow Gate (`Taker52`)**   | None                                        | Breakout 1h bar `tb_qvol / qvol >= 0.52` (`LONG`) or `<= 0.48` (`SHORT`), parsed from REST `raw[10]` and WebSocket `k.Q` (fail-closed) |

**Locked Unchanged Invariants:**

- Daily Top-3 swing ranking: `swing = (yestHigh - yestLow) / yestClose` among non-BTC, non-stable Binance USDT-M perps with `yestQuoteVolume >= $20M` (`volCoins = 3`, `spikeCoins = 0`).
- Daily market regime (`server/src/scan/market.ts`): `btc7 = BTC_close[yest] / BTC_close[yest - 7d] - 1`; `alt14 = arithmetic mean` of 14d returns across the 8 majors (`ETH, SOL, XRP, DOGE, BNB, ADA, LINK, AVAX`). Block `LONG` when `btc7 < -0.05 || alt14 <= -0.10`; block `SHORT` when `btc7 < -0.05 || alt14 >= +0.10`; `btcRiseFilter = false`.
- ATR and stops/targets: 14-bar SMA of True Range resetting across gaps `> 6h`; `rawSlPct = (atrMult * atr) / close`; `slPct = clamp(rawSlPct, 0.02, 0.12)`; `tpPct = slPct * rr` (default `atrMult = 3.0`, `rr = 2.0`).
- Execution and costs (`server/src/brkt/trades.ts`): `:00 UTC` next-bar-open entry, configurable **Max open cap** (`3L+3S` default: `maxOpen = 6`, `maxPerSide = 3`; options `Off`, `3 L/S`, `5 L/S`, `3L+3S` with personal watched coins isolated from strategy caps), max 1 active open trade per symbol, stop-first exit on same-bar hit, `12 bps` TP / `20 bps` SL round-trip costs plus exact settled Binance funding rates in `(openedAt, closedAt]`.

---

## 2. Exact Mathematical and Edge-Case Rules

### 2.1 Rolling 24h Breakout Levels (`R24`)

For a closed 1h signal bar at index `i` (`openTime = t`, `closeTime = t + 3,599,999`):

- **Minimum bars:** Require `i >= 24` (`BRKT3_MIN_BARS = 25`).
- **Gap guard:** Require `candles[i].openTime - candles[i - 1].openTime <= 6 * HOUR`.
- **Levels:** `r24High = max(high[i - 24 .. i - 1])`, `r24Low = min(low[i - 24 .. i - 1])`.
- **Cross trigger:**
  - `LONG`: `!blockLong && bar.close > r24High && prev.close <= r24High` (`level = r24High`).
  - `SHORT`: `!blockShort && bar.close < r24Low && prev.close >= r24Low` (`level = r24Low`).
- **Live display:** Publish live `r24High` and `r24Low` from the latest 24 closed 1h bars into `live/brkt` `prevHigh` / `prevLow`.

### 2.2 Liquidity Gate (`V50_SKIP`)

- `BRKT3_MIN_VOLUME_USD = 50_000_000` (`$50M`) applies consistently across Top-3 daily picks, watched coins, `backtest-sync.ts`, and `history.ts` (`MIN_HISTORY_VOLUME = 50_000_000`).
- Wire compatibility: preserve `BrktCoinStatus` (`LOADING | WAITING | TRIGGERED | BLOCKED | IN_TRADE`) and emit additive `brkt3.vol50Passed: false` (plus `filtered: true` during shadow trigger windows). The Android Coins list keeps all 3 daily picks visible, dims `< $50M` coins with a `Vol < $50M` badge and `Inactive` status, and suppresses alerts and active triggers.

### 2.3 Confidence Score (`score5`) and Rule `C`

Compute the 5-point confidence score using `level = r24High` (LONG) or `r24Low` (SHORT) for `decisiveBreak`:

1. `isShort`: `side === 'SHORT'`
2. `decisiveBreak`: `Math.abs(bar.close - level) / atr > 0.5`
3. `slUncapped`: `rawSlPct < settings.maxSl` (`0.12`)
4. `highLiquidity`: `yestVolume >= 100_000_000`
5. `retailTrapped`: `globAcc !== null && globAcc > 0 && (side === 'SHORT' ? globAcc > 1 : globAcc < 1)`

Rule `C` (`meetsBrkt3Confidence`):

- `minConfidence = 'MED'`: `conf.score >= 4 || (conf.score === 3 && conf.checks.retailTrapped)`.
- `minConfidence = 'HIGH'`: `conf.score >= 4`.
- `minConfidence = 'LOW'`: all scores `0..5`.

### 2.4 Contract Open Interest Gate (`CTOI12M5`)

- Uses base-asset Contract Open Interest (`sumOpenInterest`), not USD notional (`sumOpenInterestValue`).
- Threshold: `(oiNow - oiPrev12h) / oiPrev12h >= -0.05` (fail-closed when either sample is missing, non-finite, or `<= 0`).
- **REST vs. Vision alignment:**
  - Live REST: `GET /futures/data/openInterestHist?symbol={SYM}&period=1h`, keyed by `timestamp`. Look up `t` and `t - 12h` (both finalized before bar `t` closes).
  - Binance Vision daily metrics zip: parse both `col[2]` (`sum_open_interest`) and `col[6]` (`count_long_short_ratio`) using the latest finite row per hour bucket, stored under shifted key `bucket + HOUR` (`= signalBarOpenTime t`).
  - `fetchBrktMetricsForSignalBars` requests both `t` and `t - 12h` across UTC midnight boundaries and paginates REST calls in `<= 500h` chunks across the 28-day REST window.
  - `BrktWatcher.oiForBar` checks both `oiByBarTime.has(t)` and `oiByBarTime.has(t - 12h)` before returning a cache hit.

### 2.5 Aggressive Taker Flow Gate (`Taker52`)

- Threshold: `takerBuyRatio = bar.takerBuyQuoteVolume / bar.quoteVolume`; `LONG` requires `>= 0.52`, `SHORT` requires `<= 0.48` (fail-closed if `takerBuyQuoteVolume` or `quoteVolume` is missing or `<= 0`).
- Parsed identically from Binance REST klines (`raw[10]` in `server/src/strategy/candles.ts`) and Binance WebSocket kline stream (`k.Q` in `server/src/binance/candle-stream.ts`).

### 2.6 Forming Alerts, Shadow Auditing, and History Replay

- Forming alerts (`:50`) use live `R24` levels and require `V50_SKIP`, `Rule C`, `CTOI12M5`, and provisional `Taker52`.
- Rejected `Brkt3` breakouts are shadow-logged with explicit `rejectReasons` (`VOL50`, `SCORE`, `RULE_C`, `OI_12H`, `TAKER_52`).
- `tierBreakdownOf` in `server/src/brkt/summary.ts` excludes shadow trades carrying non-confidence reject reasons (`VOL50`, `OI_12H`, `TAKER_52`) so `allByTier` stays uncontaminated.
- `server/src/brkt/history.ts` uses cache prefix `v3` and unmasked Pass-1 candidate collection (`collectBrkt3CandidateBarTimes`) so a bar later rejected on OI never masks subsequent breakout bars from metric fetches.

---

## 3. Verified Static Backtest Reference (`2022-01-01` to `2026-12-24`)

All six static binaries (`android/app/src/main/res/raw/brkt_backtest_{3_3,3_25,3_225,3_2,3_175,35_15}.bin`) apply `V50_SKIP + R24 + CTOI12M5 + Taker52` across `LOW+`, `MED+` (Rule `C`), and `HIGH` for all four cap modes (`cap5`, `cap0`, `cap3`, `cap3s`). Table below shows `cap5` reference totals alongside the active `3L+3S` (`cap3s`) `MED+` defaults:

| Preset                | Tier       |  Trades |    Wins |        WR% |        NetR |     MaxDD | Green Months | Green Years |
| :-------------------- | :--------- | ------: | ------: | ---------: | ----------: | --------: | -----------: | ----------: |
| `3_3` (3x / 3R)       | `LOW+`     |   1,100 |     355 |     32.27% |     +282.66 |     32.83 |      40 / 60 |       5 / 5 |
| `3_3` (3x / 3R)       | **`MED+`** | **862** | **315** | **36.54%** | **+380.55** | **19.82** |  **46 / 60** |   **5 / 5** |
| `3_3` (3x / 3R)       | `HIGH`     |     507 |     181 |     35.70% |     +203.12 |     15.35 |      39 / 60 |       5 / 5 |
| `3_25` (3x / 2.5R)    | `LOW+`     |   1,207 |     441 |     36.54% |     +298.71 |     33.48 |      46 / 60 |       5 / 5 |
| `3_25` (3x / 2.5R)    | **`MED+`** | **912** | **364** | **39.91%** | **+342.47** | **16.76** |  **48 / 60** |   **5 / 5** |
| `3_25` (3x / 2.5R)    | `HIGH`     |     524 |     210 |     40.08% |     +196.45 |     16.76 |      43 / 60 |       5 / 5 |
| `3_225` (3x / 2.25R)  | `LOW+`     |   1,256 |     488 |     38.85% |     +289.63 |     21.20 |      46 / 60 |       5 / 5 |
| `3_225` (3x / 2.25R)  | **`MED+`** | **943** | **400** | **42.42%** | **+337.17** | **15.47** |  **47 / 60** |   **5 / 5** |
| `3_225` (3x / 2.25R)  | `HIGH`     |     536 |     227 |     42.35% |     +186.76 |     14.36 |      44 / 60 |       5 / 5 |
| `3_2` (3x / 2R)       | `LOW+`     |   1,297 |     537 |     41.40% |     +276.82 |     20.54 |      47 / 60 |       5 / 5 |
| `3_2` (3x / 2R)       | **`MED+`** | **964** | **429** | **44.50%** | **+304.51** | **15.47** |  **47 / 60** |   **5 / 5** |
| `3_2` (3x / 2R)       | `HIGH`     |     545 |     242 |     44.40% |     +166.54 |     12.34 |      43 / 60 |       5 / 5 |
| `3_175` (3x / 1.75R)  | `LOW+`     |   1,346 |     590 |     43.83% |     +246.30 |     21.42 |      50 / 60 |       5 / 5 |
| `3_175` (3x / 1.75R)  | **`MED+`** | **991** | **466** | **47.02%** | **+270.51** | **13.72** |  **48 / 60** |   **5 / 5** |
| `3_175` (3x / 1.75R)  | `HIGH`     |     550 |     258 |     46.91% |     +144.19 |     12.55 |      45 / 60 |       5 / 5 |
| `35_15` (3.5x / 1.5R) | `LOW+`     |   1,374 |     654 |     47.60% |     +233.72 |     17.36 |      46 / 60 |       5 / 5 |
| `35_15` (3.5x / 1.5R) | **`MED+`** | **988** | **504** | **51.01%** | **+255.44** | **11.94** |  **49 / 60** |   **5 / 5** |
| `35_15` (3.5x / 1.5R) | `HIGH`     |     485 |     249 |     51.34% |     +124.69 |     13.54 |      45 / 60 |       4 / 5 |

Default `3L+3S` (`cap3s`) `MED+` 5-year reference: `3_3` (`280/779`, `35.94%`, `+326.13R`, `16.42R` MaxDD), `3_25` (`338/844`, `40.05%`, `+322.82R`, `16.35R` MaxDD), `3_225` (`377/879`, `42.89%`, `+328.41R`, `16.37R` MaxDD), `3_2` (`408/906`, `45.03%`, `+301.22R`, `14.46R` MaxDD), `3_175` (`448/954`, `46.96%`, `+259.25R`, `13.72R` MaxDD), `35_15` (`483/946`, `51.06%`, `+245.67R`, `12.63R` MaxDD).

---

## 4. Settings Invariants and Migration

- `config/brktSettings` preserves its 19-key Firestore document schema while silently coercing `maxSl = 12%`, `altFilter = true`, `btcFilter = true`, and `btcRiseFilter = false` on read and write across server and Android.
- `BrktSettingsPage.kt` removes the `Filters` group and `Max stop loss` selector, keeps the 4-mode `Max open cap` selector (`Off`, `3 L/S`, `5 L/S`, `3L+3S` default) and `Coins a day` (default `3+0`), and renders a read-only `Brkt3 rules` summary.
- Static `BK3` binaries (`android/app/src/main/res/raw/brkt_backtest_{3_3,3_25,3_225,3_2,3_175,35_15}.bin`) bundle all 4 cap modes across all 6 presets and 3 tiers through `2026-12-24`, paired with per-cap daily Firestore sync (`brktResults/backtestDelta*`).
- Live Firestore cutover uses `scripts/reset-brkt3.ts` (`--dry-run` default; `--apply` archives legacy `Brkt2` and per-cap state to `.local/brkt2-archive-YYYYMMDD.json` before resetting `brkt*` collections and checkpoints without touching V5).

---

## 5. Bundled `v0.5.0` Bug Fixes

1. **Enter now preview clipping (`BrktCoinPanel.kt`, `BrktCoinsTab.kt`):** Dynamically add `+42dp` to preview height when `Enter now` is active and enable bounded preview scroll on overflowing viewports so `Risk` and `Liquidation` remain reachable.
2. **Copy Toast overlap (`BrktCoinPanel.kt`):** Move `BrktCopyToast` from `bottom = 70.dp` to `bottom = 16.dp` over the `Binance | TradingView` bar.
3. **Missing Backtest `Synced` badge (`BrktBacktestData.kt`, `BrktResultsScreen.kt`):** Track `syncedThrough` on merged `BrktBacktestBundle` and display the green `Synced` pill next to `Flat 1x`.
4. **Past-level `Signal TP/SL` mislabel (`BrktCoinPanel.kt`):** When `plan.signalOrder == null`, display `Chase TP/SL | Past original level` and hide the unavailable switch button.
5. **Delist force-settlement gap (`server/src/brkt/backtest-sync.ts`):** Distinguish `'ok' | 'empty' | 'error'` hourly fetch outcomes, never force-stop on transient network errors, anchor delisted settlements strictly to `lastNonZeroTime` with funding cut off at `settleBar.openTime`, and settle confirmed empty delists conservatively after 24h.
