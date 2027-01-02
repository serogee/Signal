# V5 Recent-Data Fitting, Walk-Forward Validation & Adaptive/Level-Based Exploration (`2021–2026`)

> **Date:** `2026-12-23`
> **Universe:** All `686` Binance USDT-M crypto perpetuals (`657` `PERPETUAL` incl. `SETTLING` + `29` older delisted contracts, excluding `TRADIFI_PERPETUAL` & stablecoins), `2,160` UTC days (`2021-01-01` to `2026-11-30`), exact server `trendMagic` / `macd` / `joinCandles` / `resultOf` parity, exact costs (`0.05%` taker + `0.05%` slip on entry/stop, `0.02%` maker on TP) + real settled historical funding.
> **Status:** Historical V5 finding (falsified adaptive V5 retuning, uncovered the live `CoinFeed` vs `replay.ts` 500-bar warmup discrepancy, and discovered the `1h 24h Breakout` edge that became `Brkt1`).

---

## Executive Verdict

1. **Fitting V5 to recent data (`2025–2026`) fails out-of-sample:** Across rolling walk-forward folds (`2024`, `2025`, `2026`), every adaptive optimizer (`Raw Max +75.6R`, `Calmar +26.5R`, `Plateau +9.7R`) lost badly to **Fixed Baseline V5 (`+167.8R`, `38.3%` WR, `38.3R` DD)**. Across `494` surviving configs, `2025 R` and `2026 R` were **negatively correlated (`r = -0.565`)**, and White's Reality Check across all `1,350` configs yielded **`p = 0.969`** (`+9.9R` best in-sample gain vs `+73.9R` expected null selection bias).
2. **Server parity discovery (`CoinFeed` vs `replay.ts`):** Live `CoinFeed` loads a sliding `500`-bar (`5.2`-day) `15m` window while `replay.ts` runs full history. Because `trendMagic()` initializes `direction = 0` until a full-candle cross, parabolic trends without a `15m` cross in `5.2` days stay `tm15 = 0` (`LOADING`) in live `CoinFeed`, silently skipping `~302` trades over 6 years (`~-46R` in `2021–2023`, explaining `+150.7R / 2,738` trades full-history vs `+199.4R / 2,436` trades in [robustness-checks.md](robustness-checks.md)).
3. **44-strategy adaptive & level-based study:** No pre-registered `[MAIN]` strategy cleared all 4 pass conditions vs Fixed V5. **Fading 24h sweeps (`3A`, `0/6`, `-59.7R` to `-287.6R`)** and **`15m` compression-box breakouts (`3C`, `0/7`, `-19.1R` to `-338.7R`)** failed decisively. However, **`24h Breakout on 1h close` (`3B` neighbor)** stood out above all 44 strategies (**`+187.1R`**, `+80.6R` `21–23` / `+106.5R` `24–26`, `40.6R` DD, `Calmar 4.61`, positive `+7.9R` funding) and became the `Brkt1` strategy subsequently validated in [10-brkt1-stress-and-brkt2-exit-mods.md](../brkt/10-brkt1-stress-and-brkt2-exit-mods.md).

---

## Part 1: Recent-Data Fitting & Rolling Walk-Forward (`1,350` Core V5 Configs)

### 1.1 Pre-Registered Grid & Baseline

- **Grid (`1,350` unique configs):** Daily list `{1+1, 2+0, 2+1, 2+2, 3+0}` × Direction `{BOTH, SHORTS}` × SL/TP `{3/6, 4/6, 4/8, 4/10, 5/10, 6/12}` × `btc7 {off, -5%, -8%}` × `alt14 {off, ±10%, ±15%}` × `btc30 {off, +10%, +15%, +20%}`. Survival rule: prior window `R > 0` and `MaxDD <= 70R` after funding.
- **Full-history Baseline V5 (`2+1 BOTH 4/8 -5%/±10%/+15%`):**
  - `2021–2024`: `1,501` tr, `35.8%` WR, `+12.2R` no-fund / `+6.2R` w/ fund, `106.7R` DD.
  - `2025–2026`: `1,237` tr, `37.8%` WR, `+149.9R` no-fund / `+144.5R` w/ fund, `38.3R` DD.
  - **All 6y (`2021–2026`):** `2,738` tr, `36.7%` WR, `+162.1R` no-fund / **`+150.7R` w/ fund**, `106.7R` DD (`10/12` HY+: `21H1 -26.8`, `21H2 +7.0`, `22H1 -82.3`, `22H2 +28.9`, `23H1 +12.5`, `23H2 +43.8`, `24H1 +9.8`, `24H2 +13.5`, `25H1 +84.3`, `25H2 +8.4`, `26H1 +40.9`, `26H2 +10.9`).

### 1.2 Rolling Walk-Forward Validation (Unseen `2024`, `2025`, `2026`, After Funding)

| Selection Rule (Combined Unseen `2024–2026`) | Unseen Trades |     Win % | Total Unseen R |   R / Trade | Max DD | Max Loss Streak | `2024 / 2025 / 2026` Unseen R |
| -------------------------------------------- | ------------: | --------: | -------------: | ----------: | -----: | --------------: | ----------------------------- |
| **Fixed Baseline V5**                        |         1,656 | **38.3%** |    **+167.8R** | **+0.101R** |  38.3R |              15 | `+23.3 / +92.7 / +51.8`       |
| Raw Max-Return Fit                           |         1,113 |     33.6% |         +75.6R |     +0.068R |  30.1R |              16 | `+8.9 / +67.8 / -1.1`         |
| Raw Max (`BOTH` only)                        |         1,314 |     34.1% |         +49.4R |     +0.038R |  35.0R |              16 | `-17.3 / +67.8 / -1.1`        |
| Calmar Fit                                   |         1,007 |     35.7% |         +26.5R |     +0.026R |  41.8R |              15 | `+3.2 / +4.1 / +19.2`         |
| Plateau (Neighbor-Median) Fit                |         1,206 |     33.1% |          +9.7R |     +0.008R |  67.3R |              21 | `-0.4 / +11.2 / -1.1`         |

### 1.3 Exploratory `2025–2026` Fit, Overfitting Diagnostics & Marginal Levers (`494 / 1,350` Survivors)

- **Overfitting diagnostics:** `r(2025 R, 2026 R) = -0.565` (`494` survivors); `r(2021–24 R, 2025–26 R) = -0.006` (all `1,350`); top-2025 plateau pick collapsed `+94.1R -> -3.5R` in `2026`; White's Reality Check (`2,000` monthly bootstraps): best `25–26` gain `+9.9R` (`+154.4R` vs `+144.5R`) vs `+73.9R` expected null bias (**`p = 0.969`**).
- **Load-bearing structural levers (medians across all `1,350` configs):**
  - **`btc30` long-block:** `0%` of `BOTH` configs survived `2021–2024` with `btc30 = off` (median `-81.1R`, `136.1R` DD) vs `26%–30%` survival at `+10%..+20%`.
  - **`SHORTS`-only:** `100%` (`270 / 270`) survived `2021–2024`, slashing median 6y MaxDD from `96.3R -> 34.2R` (`2+1 SHORTS 4/10 -8%/±10%`: `+198.4R`, `22.2R` DD, `100%` neighbor survival; `2+1 SHORTS 4/8 -8%/±10%`: `+170.9R`, `20.5R` DD).
  - **List size:** `1+1` had highest survival (`75%`, `52.4R` median DD) while `2+2` had lowest (`22%`, `108.2R` median DD, `-12.9R` median `21–24` R).

---

## Part 2: 44 Adaptive & Pure-Level Strategies vs. Fixed V5 (`2021–2026`)

Tested across all `625` Binance USDT-M perps entering the `2+1` daily list (`2021-01 .. 2026-11`, after real funding).

### Controls

| Strategy                           | Trades | Win % | Avg SL | Total R | R/Trade | Max DD | Calmar | `2021–23` | `2024–26` | `2025–26` |   HY+ |
| ---------------------------------- | -----: | ----: | -----: | ------: | ------: | -----: | -----: | --------: | --------: | --------: | ----: |
| Fixed V5 baseline (`4%/8%`, `2+1`) |  2,723 | 36.7% |   4.0% | +145.1R |  +0.053 | 104.6R |   1.39 |    -14.8R |   +159.9R |   +136.2R | 10/12 |
| Fixed V5 `SHORTS` only (`4%/8%`)   |  1,245 | 39.0% |   4.0% | +130.7R |  +0.105 |  26.6R |   4.91 |    +34.2R |    +96.4R |    +94.5R | 10/12 |

### Family 1 (Vol-Adaptive V5) & Family 2 (Level-Anchored V5) Standouts

| Family        | Strategy                         | Trades | Win % | Avg SL | Total R | R/Trade |    Max DD | Calmar | `2021–23` | `2024–26` |  HY+ |
| ------------- | -------------------------------- | -----: | ----: | -----: | ------: | ------: | --------: | -----: | --------: | --------: | ---: |
| `1A Range7d`  | `0.25× 7dRange, 2R [MAIN]`       |  2,620 | 36.7% |   4.7% | +124.7R |  +0.048 |     91.1R |   1.37 |    -36.3R |   +161.0R | 8/12 |
|               | `0.30× 7dRange, 2R`              |  2,506 | 37.0% |   5.5% | +156.7R |  +0.063 |     71.3R |   2.20 |    +23.0R |   +133.7R | 9/12 |
|               | `0.35× 7dRange, 2R`              |  2,421 | 37.0% |   6.1% | +169.0R |  +0.070 |     81.2R |   2.08 |    +12.2R |   +156.9R | 8/12 |
|               | `0.25× 7dRange, 2.5R`            |  2,564 | 32.4% |   4.7% | +206.7R |  +0.081 |     99.1R |   2.09 |     -2.6R |   +209.3R | 9/12 |
| `1B YestRng`  | `0.20× YestRange, 2R [MAIN]`     |  2,402 | 35.8% |   6.5% |  +71.3R |  +0.030 |     80.0R |   0.89 |    -18.3R |    +89.6R | 7/12 |
| `1C ATR15m`   | `3× 15m ATR(14), 2R [MAIN]`      |  2,463 | 35.9% |   5.8% |  +78.9R |  +0.032 |     70.4R |   1.12 |    -20.5R |    +99.4R | 7/12 |
|               | `SHORTS 3× 15m ATR, 2R`          |  1,103 | 38.7% |   5.7% | +104.0R |  +0.094 |     28.3R |   3.68 |    +37.0R |    +67.0R | 8/12 |
| `2A Swing15m` | `15m Swing (8 bars) [MAIN]`      |  2,736 | 36.5% |   3.2% |  +77.9R |  +0.028 |     98.7R |   0.79 |    -10.2R |    +88.1R | 6/12 |
| `2B TM15Line` | `15m TM line (skip >8%)`         |  1,101 | 37.1% |   4.5% |  +66.2R |  +0.060 | **38.6R** |   1.71 |    +30.1R |    +36.1R | 7/12 |
|               | `15m TM line (skip >12%) [MAIN]` |  1,545 | 37.3% |   6.2% | +114.1R |  +0.074 | **47.2R** |   2.42 |    +35.8R |    +78.3R | 8/12 |
|               | `15m TM line (skip >15%)`        |  1,744 | 37.6% |   7.2% | +146.5R |  +0.084 | **49.9R** |   2.93 |    +54.3R |    +92.1R | 8/12 |

### Family 3: Standalone Pure-Level Strategies (`15m / 1h` Close, No `1m` Trend Magic/MACD)

| Subfamily       | Strategy                                   |          Trades |           Win % |        Avg SL |          Total R |           R/Trade |        Max DD |        Calmar |        `2021–23` |        `2024–26` |      HY+ |
| --------------- | ------------------------------------------ | --------------: | --------------: | ------------: | ---------------: | ----------------: | ------------: | ------------: | ---------------: | ---------------: | -------: |
| **3A Sweep24h** | `15m wick SL, 2R (filtered) [MAIN]`        |           3,529 |           34.2% |          3.1% |          -152.2R |            -0.043 |        210.6R |         -0.72 |           -50.2R |          -102.0R |     5/12 |
| _(0/6 passed)_  | `15m wick SL, 2R (unfiltered)`             |           6,876 |           34.2% |          3.1% |          -287.6R |            -0.042 |        323.5R |         -0.89 |           -92.2R |          -195.4R |     3/12 |
|                 | `15m 3×ATR / 1h wick SL, 2R`               | `2,277 / 2,468` | `33.8% / 34.1%` | `6.7% / 4.0%` |  `-59.7 / -88.1` | `-0.026 / -0.036` |   `152 / 154` |         `< 0` |  `+18.9 / -53.4` |  `-78.6 / -34.7` |   `5/12` |
| **3B Break24h** | `15m 3×ATR SL, 2R (filtered) [MAIN]`       |           2,352 |           34.8% |          6.5% |           +24.9R |            +0.011 |         73.4R |          0.34 |           -42.8R |           +67.7R |     5/12 |
|                 | `15m 4×ATR / 15m 3×ATR 2.5R`               | `2,177 / 2,319` | `35.1% / 30.9%` | `7.9% / 6.5%` | `+63.3 / +108.7` | `+0.029 / +0.047` | `57.6 / 59.0` | `1.10 / 1.84` |  `-14.1 / -18.7` | `+77.5 / +127.5` |  `8 / 7` |
|                 | **`1h 3×ATR SL, 2R (filtered)` (`Brkt1`)** |       **1,778** |       **37.4%** |      **9.7%** |      **+187.1R** |        **+0.105** |     **40.6R** |      **4.61** |       **+80.6R** |      **+106.5R** | **8/12** |
| **3C CompBox**  | `2h box (<=40% yestRng), 2R`               |           8,174 |           33.4% |          5.7% |          -301.4R |            -0.037 |        328.0R |         -0.92 |          -285.5R |           -15.9R |     4/12 |
| _(0/7 passed)_  | `4h box (<=40% yestRng), 2R [MAIN]`        |           5,812 |           33.7% |          6.1% |          -145.5R |            -0.025 |        221.7R |         -0.66 |          -185.2R |           +39.7R |     3/12 |
|                 | `4h box (unfiltered)` / `6h box`           | `9,736 / 4,335` | `33.2% / 34.3%` | `6.5% / 6.4%` | `-338.7 / -19.1` | `-0.035 / -0.004` |   `388 / 122` |         `< 0` | `-310.4 / -84.6` |  `-28.3 / +65.5` |  `4 / 6` |
