# Brkt1 Stress-Test & Brkt2 Exit Modification Audit

> **Dates:** `2026-12-23` to `2026-12-24`
> **Venues:** Binance USDT-M Perpetuals (`2021-01-01` to `2026-11-30` for Brkt1; `2022-01-01` to `2026-12-20` for Brkt2, `686` contracts incl. delisted) & Blind Bybit Linear Perpetuals (`2021–2026`).
> **Accounting Standard:** Real historical settled funding rates, exchange taker/maker fees (`0.05%` Binance taker / `0.055%` Bybit taker + `0.05%` slippage on entry & stop, `0.02%` maker on TP), conservative stop-first intrabar conflict resolution.
> **Status:** Historical lineage confirmation (Brkt1 validation that motivated Brkt2/Brkt3, plus Brkt2 exit/structure/confirmation modification tests).

---

## Executive Verdict

1. **Brkt1 (`1h 24h Breakout`, `3× ATR / 2R`) passed all 4 pre-registered stress gates** across both Binance and blind Bybit (`998 / 1,000` matched L/S random-hour control, `13/14` Binance and `9/9` Bybit parameter neighbors positive in both eras, positive under `5×` slippage, and `+158.0R / Calmar 4.72` on Bybit including `+93.5R` across `1,298` Bybit-only trades where V5 lost `-78.1R`).
2. **Brkt2 modification suite (`26` variants on `BASE_3_2_MED+`, `+262.10R`):**
   - **Outside confirmation bar (`C1–C3`):** Decisively rejected (`-47%` to `-74%` profit loss, Calmar `10.43 -> 2.64–5.31`).
   - **Local structure stops (`S1–S6`):** Pure swing stops underperformed `3× ATR`; `S4_MAX_ATR_SWING6` edged baseline on `3_2` (`+269.10R`) but failed the `35_15` cross-preset check (`+191.08R` vs `+206.40R`).
   - **Partial TP + fixed runners (`P1–P7`):** Capping half at `2R` with fixed `4R`/`6R` runners hogged Cap-5 slots (`139h–278h` avg hold) and cut `NetR` nearly in half.
   - **Single standout (`P8_NOHALF_BE2R_ATR3`):** Skipping the partial TP and moving the stop to BE + `3× ATR` trail once `2R` hits beat baseline in both `H1` and `H2` on both `3_2` (`+287.54R`, `+0.2485 AvgR`) and `35_15` (`+229.96R`, `+0.2330 AvgR`), at the cost of higher drawdown (`27.91R` vs `25.12R` on `3_2`; `28.41R` vs `18.17R` on `35_15`) and active trail management.

---

## Part 1: Brkt1 (`1h 24h Breakout`) Full Stress-Test & Cross-Exchange Confirmation (`2021–2026`)

### 1.1 Pre-Registered Stress Gates

| Pre-Registered Pass Condition                                                        | Required                                      | Observed Result                                                                                     |  Pass   |
| ------------------------------------------------------------------------------------ | --------------------------------------------- | --------------------------------------------------------------------------------------------------- | :-----: |
| **1. Beats Random-Hour Control** (Binance, same `2+1` coins & filters, `3×ATR / 2R`) | `>= 950 / 1,000`                              | **`998 / 1,000`** matched L/S (`p = 0.002`), **`1,000 / 1,000`** any allowed (`median = -29.3R`)    | **Yes** |
| **2. Parameter Neighbor Stability** (positive in both `2021–2023` & `2024–2026`)     | `>= 75%`                                      | **Binance: `13 / 14` (`93%`)**; **Bybit: `9 / 9` (`100%`)**                                         | **Yes** |
| **3. Survives 5× Slippage (`0.25%`)** (positive in both eras)                        | `> 0` both eras                               | **Binance: `+102.2R`** (`+32.3R` / `+70.0R`); **Bybit: `+80.0R`** (`+23.5R` / `+56.4R`)             | **Yes** |
| **4. Cross-Exchange Bybit Pass** (same bar V5 failed)                                | Both eras `> 0`, `>= +0.03R/tr`, `>= 7/12` HY | **`+158.0R`** (`+64.0R` / `+94.1R`), **`+0.082R/tr`**, **`8/12` HY**, DD `33.5R`, **Calmar `4.72`** | **Yes** |

### 1.2 Head-to-Head: Binance vs. Bybit (and Fixed V5 Reference)

| Exchange / Strategy                              | Trades | Win % | Avg SL |     Total R | R/Trade | Funding |    Max DD |   Calmar | 2021–23 | 2024–26 |   HY+ |
| ------------------------------------------------ | -----: | ----: | -----: | ----------: | ------: | ------: | --------: | -------: | ------: | ------: | ----: |
| **Binance `1h 24h Breakout` (1m exact)**         |  1,778 | 37.4% |   9.7% | **+187.1R** |  +0.105 |   +7.9R |     40.6R |     4.61 |  +80.6R | +106.5R |  8/12 |
| **Binance `1h 24h Breakout` (30m conservative)** |  1,796 | 37.1% |   9.7% | **+170.3R** |  +0.095 |   +6.3R |     40.1R | **4.25** |  +64.1R | +106.2R |  8/12 |
| **Bybit `1h 24h Breakout` (1h conservative)**    |  1,929 | 37.0% |   9.4% | **+158.0R** |  +0.082 |   +4.3R | **33.5R** | **4.72** |  +64.0R |  +94.1R |  8/12 |
| _Reference: Fixed V5 on Binance (full-hist)_     |  2,723 | 36.7% |   4.0% |     +145.1R |  +0.053 |  -11.6R |    104.6R |     1.39 |  -14.8R | +159.9R | 10/12 |
| _Reference: Fixed V5 on Bybit_                   |  2,918 | 34.4% |   4.0% |  **-46.9R** |  -0.016 |   -9.0R |     94.9R |    -0.49 |  -44.6R |   +6.8R |  6/12 |

#### Independent Cross-Exchange Proof (Bybit-Only vs. Binance-Only Trades)

| Trade Group                                    | Trades | Total R (After Funding) | Notes                                                                            |
| ---------------------------------------------- | -----: | ----------------------: | -------------------------------------------------------------------------------- |
| Shared on both exchanges (Binance / Bybit)     |    631 |     **+64.8R / +64.6R** | `98.9%` win/loss agreement                                                       |
| **Bybit-only trades** (never taken on Binance) |  1,298 |              **+93.5R** | **`+40.7R`** in `2021–2023`, **`+52.8R`** in `2024–2026` (V5 lost `-78.1R` here) |
| **Binance-only trades** (never taken on Bybit) |  1,165 |             **+105.4R** | Monthly Binance–Bybit correlation: `r = 0.555`                                   |

#### Half-Year Breakdown (After Real Funding)

| Exchange          | 21H1 |  21H2 | 22H1 | 22H2 |  23H1 | 23H2 | 24H1 |  24H2 |  25H1 | 25H2 | 26H1 |  26H2 |
| ----------------- | ---: | ----: | ---: | ---: | ----: | ---: | ---: | ----: | ----: | ---: | ---: | ----: |
| **Binance (30m)** | -5.0 | -10.6 | +9.9 | +9.2 | +61.0 | -0.5 | +9.0 | +24.0 | +31.9 | -9.6 | +4.4 | +46.6 |
| **Bybit (1h)**    | -5.9 | +23.7 | +0.3 | -3.1 | +50.2 | -1.3 | +4.0 | +20.8 | +26.3 | -3.3 | +0.8 | +45.5 |

### 1.3 Parameter Neighbors (Binance `13/14` & Bybit `9/9`)

| Group         | Variant                            | Binance R (`21–23` / `24–26`, DD)              | Bybit R (`21–23` / `24–26`, DD)                      |
| ------------- | ---------------------------------- | ---------------------------------------------- | ---------------------------------------------------- |
| **ATR mult**  | `2.0× ATR`                         | +102.5R (`+24.7` / `+77.8`, DD `43.3R`)        | +99.8R (`+17.4` / `+82.4`, DD `49.6R`)               |
|               | `2.5× ATR`                         | +116.7R (`+36.5` / `+80.2`, DD `34.2R`)        | +137.2R (`+42.3` / `+94.9`, DD `31.3R`)              |
|               | **`3.0× ATR` (Main)**              | **+170.3R** (`+64.1` / `+106.2`, DD `40.1R`)   | **+158.0R** (`+64.0` / `+94.1`, DD `33.5R`)          |
|               | `3.5× ATR`                         | +160.4R (`+60.6` / `+99.8`, DD `41.0R`)        | +164.5R (`+70.9` / `+93.7`, DD `33.3R`)              |
|               | `4.0× ATR`                         | +133.0R (`+51.1` / `+82.0`, DD `40.9R`)        | +181.1R (`+87.9` / `+93.2`, DD `30.3R`)              |
| **Target R**  | `1.5R`                             | +94.6R (`+29.7` / `+64.9`, DD `35.2R`)         | +120.1R (`+41.6` / `+78.5`, DD `28.2R`)              |
|               | `2.5R`                             | +172.9R (`+63.6` / `+109.3`, DD `44.7R`)       | +213.3R (`+98.5` / `+114.8`, DD `32.7R`, `12/12` HY) |
|               | `3.0R`                             | +182.7R (`+64.3` / `+118.4`, DD `40.8R`)       | _(not run)_                                          |
| **Max SL**    | `8%` (`$0.40` risk -> `$5` min OK) | +94.3R (`+37.4` / `+56.9`, DD `36.7R`)         | +112.3R (`+66.6` / `+45.7`, DD `32.1R`)              |
|               | `10%`                              | +140.4R (`+62.9` / `+77.5`, DD `36.5R`)        | +135.9R (`+90.0` / `+45.9`, DD `32.0R`)              |
|               | `15%`                              | +177.5R (`+72.8` / `+104.6`, DD `34.7R`)       | +138.0R (`+57.2` / `+80.8`, DD `34.3R`)              |
|               | `20%`                              | +178.7R (`+68.1` / `+110.6`, DD `33.6R`)       | _(not run)_                                          |
| **Timeframe** | `30m`                              | +21.8R (`-9.7` / `+31.4`, DD `46.7R`) — _FAIL_ | _(not run)_                                          |
|               | `2h`                               | +99.4R (`+33.4` / `+66.0`, DD `43.0R`)         | _(not run)_                                          |
|               | `4h`                               | +46.4R (`+28.2` / `+18.2`, DD `37.2R`)         | _(not run)_                                          |

### 1.4 Ablations, Execution Stress & Portfolio Blend (Binance)

| Test                                       |        Trades |                  Total R |               2021–23 |                2024–26 |       Max DD | Takeaway                                                                       |
| ------------------------------------------ | ------------: | -----------------------: | --------------------: | ---------------------: | -----------: | ------------------------------------------------------------------------------ |
| **Unfiltered (NO market filters)**         |         3,188 |                  +143.0R |                +45.5R |                 +97.5R |        57.5R | Edge exists without V5 filters (Bybit unfiltered: `+63.4R`, `-15.1R`/`+78.6R`) |
| **Only BTC 7d -5% filter**                 |         2,560 |                  +194.7R |                +85.7R |                +109.0R |        41.4R | Single highest-value filter                                                    |
| **Only Alt 14d ±10% filter**               |         2,601 |                  +181.9R |                +75.2R |                +106.6R |        45.7R | Helps both eras                                                                |
| **LONGS only** _(all filters)_             |           762 |                   +50.9R |                 +5.9R |                 +44.9R |        40.0R | Positive in both eras on both Binance & Bybit (`+39.0R`)                       |
| **SHORTS only** _(all filters)_            |         1,044 |                  +115.2R |                +56.0R |                 +59.2R |        35.3R | Strong on both Binance & Bybit (`+135.8R`, DD `27.4R`)                         |
| **Lists: `1+1` / `2+0` / `2+2` / `3+0`**   |   1,186–2,405 |        +116.6 to +188.7R |       +57.7 to +71.0R |       +45.6 to +122.0R |   27.2–47.5R | Every list size works in both eras                                             |
| **Volatile picks vs. Spike picks**         |   1,288 / 524 |         +138.8R / +29.8R |        +41.5 / +18.9R |         +97.2 / +10.9R | 33.4 / 31.0R | Both pick types contribute positively                                          |
| **Without 29 delisted coins**              |         1,722 |                  +168.3R |                     — |                      — |            — | Only `2.0R` difference — no delisting bias                                     |
| **Adaptive ATR vs. Fixed `8%` / `10%` SL** | 1,920 / 1,810 |          +71.2R / +79.7R |        +22.3 / +14.1R |         +48.9 / +65.6R | 40.1 / 42.9R | Adaptive `3× ATR` (`+170.3R`) more than doubles fixed stops                    |
| **Slippage `0.15%` / `0.25%` / `0.50%`**   |         1,796 | +136.2 / +102.2 / +17.1R | +48.2 / +32.3 / -7.5R | +88.1 / +70.0 / +24.6R |       41–53R | Survives up to `0.25%` slippage cleanly                                        |
| **Entered `30m` / `60m` LATE**             | 1,781 / 1,771 |         +122.9 / +141.3R |        +46.6 / +63.8R |         +76.3 / +77.5R | 37.7 / 43.6R | Very forgiving for manual phone execution                                      |

- **Portfolio blend with V5:** Monthly correlation over 71 months is `r = 0.176`. A 50/50 blend (`0.5R` V5 + `0.5R` Brk1h) earned `+157.7R` with `59.3R` MaxDD (nearly halving V5's `104.6R` drawdown).
- **Operational caveats:** Longest underwater stretch was `610` days (max losing streak `16`, worst month `2025-12` at `-21.9R`); median hold `23.5h` (`p95` `250.5h` / ~10d), up to `10` concurrent trades. At `$0.60` risk (`maxSL = 12%` clears Binance `$5.00` min notional), a `$35` account starting Jan 2021 dipped to `$22.15` (Jan 2022) and ended at `$137.16` (starting Jan 2024: low `$23.26`, end `$98.73`).

---

## Part 2: Brkt2 26-Variant Structure-Stop, Partial-TP & Confirmation-Bar Audit (`2022–2026`)

Tested on the 686-symbol Binance USDT-M perpetual dataset (`2022-01-01` to `2026-12-20 UTC`, Cap 5, `MED+`, real funding, `glob_acc` 1h lag, conservative stop-first). `BASE_3_2_MED+` reproduced shipped `v0.5.0` Brkt2 exactly (`1,207` trades, `41.26%` WR, `+262.10R`, `25.12R` MaxDD, `10.43` Calmar).

### 2.1 Strategy Definitions

- **Group A (Structure Stop, zero lookahead, clamped `2%–12%`, `2R` TP):**
  - `S1/S2/S3_SWING{6,12,24}_PURE`: stop at prior `{6,12,24}`-bar low/high plus `0.25× ATR` buffer.
  - `S4/S5_MAX_ATR_SWING{6,12}`: `max(3× ATR, swing + 0.25× ATR)`.
  - `S6_MIN_ATR_SWING12`: `min(3× ATR, swing12 + 0.25× ATR)`.
- **Group B (Partial TP + Runner, conservative next-bar activation after Leg 1):**
  - `P1/P2`: 50% TP at `2R`, runner stop to BE + fixed `4R` / `6R` TP.
  - `P3`: 50% TP at `2R`, runner BE + `3× ATR(14)` trailing stop.
  - `P4`: 50% TP at `2R`, runner BE + `12h` local swing trailing stop.
  - `P5`: 50% TP at `2R`, runner BE + `72h` time stop.
  - `P6/P7`: 50% TP at `1.5R`, runner BE + `4R` TP / `3× ATR(14)` trail.
  - `P8_NOHALF_BE2R_ATR3` _(control)_: `0%` partial TP; once `2R` is touched, move stop to BE and trail `100%` with `3× ATR(14)`.
- **Group C (Outside Confirmation Bar, fill at `t + 2` open):**
  - `C1_STRICT_OUT`: bar `t + 1` completely outside (`low > prevHigh` for long, `high < prevLow` for short), recompute ATR stop & confidence on `t + 1`.
  - `C2_CLOSE_OUT`: bar `t + 1` closes outside, recompute ATR stop & confidence on `t + 1`.
  - `C3_STRICT_OUT_SIG_SL`: same as `C1`, keeping bar `t` stop & confidence.

### 2.2 Results (`3_2 MED+` Baseline vs Groups A, B, C)

| Strategy                  | Trades |    WR% |        NetR |        AvgR |     MaxDD |    Calmar |  AvgSL | AvgHold |        H1 AvgR (Net) |        H2 AvgR (Net) |
| ------------------------- | -----: | -----: | ----------: | ----------: | --------: | --------: | -----: | ------: | -------------------: | -------------------: |
| `BASE_3_2_MED+`           |  1,207 | 41.26% |     +262.10 |     +0.2171 |     25.12 |     10.43 | 10.08% |   63.4h |     +0.2322 (+110.5) |     +0.2074 (+151.6) |
| `S1_SWING6_PURE`          |  1,343 | 40.43% |     +256.58 |     +0.1910 |     26.26 |      9.77 |  9.39% |   49.4h |     +0.2143 (+114.2) |     +0.1758 (+142.4) |
| `S2_SWING12_PURE`         |  1,139 | 40.65% |     +229.10 |     +0.2011 |     29.25 |      7.83 | 10.62% |   74.0h |      +0.2104 (+87.7) |     +0.1958 (+141.4) |
| `S3_SWING24_PURE`         |    912 | 41.01% |     +193.26 |     +0.2119 |     24.21 |      7.98 | 11.65% |   91.8h |      +0.1988 (+60.6) |     +0.2185 (+132.6) |
| **`S4_MAX_ATR_SWING6`**   |  1,163 | 41.70% | **+269.10** |     +0.2314 | **23.23** | **11.59** | 10.35% |   67.0h |     +0.2616 (+118.3) |     +0.2122 (+150.9) |
| `S5_MAX_ATR_SWING12`      |  1,088 | 40.81% |     +224.34 |     +0.2062 |     26.22 |      8.56 | 10.84% |   78.2h |      +0.2141 (+86.5) |     +0.2015 (+137.8) |
| `S6_MIN_ATR_SWING12`      |  1,255 | 41.12% |     +267.46 |     +0.2131 |     26.26 |     10.19 |  9.92% |   60.7h |     +0.2319 (+113.2) |     +0.2011 (+154.3) |
| `P1_HALF2R_BE_TP4R`       |    744 | 38.71% |     +139.89 |     +0.1880 |     21.20 |      6.60 | 10.15% |  138.8h |      +0.1348 (+39.5) |     +0.2226 (+100.4) |
| `P2_HALF2R_BE_TP6R`       |    483 | 38.51% |      +94.94 |     +0.1966 |     20.80 |      4.56 | 10.11% |  277.6h |      +0.1003 (+21.7) |      +0.2744 (+73.3) |
| `P3_HALF2R_BE_ATR3`       |  1,157 | 40.80% |     +261.35 |     +0.2259 |     26.00 |     10.05 | 10.02% |   68.0h |     +0.2538 (+117.0) |     +0.2074 (+144.3) |
| `P4_HALF2R_BE_SWING12`    |  1,045 | 40.67% |     +227.45 |     +0.2177 |     26.22 |      8.67 | 10.05% |   71.4h |      +0.2386 (+99.0) |     +0.2039 (+128.4) |
| `P5_HALF2R_BE_TIME72`     |  1,012 | 39.92% |     +201.84 |     +0.1994 |     26.26 |      7.69 |  9.94% |   70.7h |      +0.1967 (+83.6) |     +0.2014 (+118.2) |
| `P6_HALF15R_BE_TP4R`      |    800 | 45.88% |     +134.97 |     +0.1687 |     23.55 |      5.73 | 10.05% |  119.9h |      +0.1087 (+34.7) |     +0.2085 (+100.3) |
| `P7_HALF15R_BE_ATR3`      |  1,218 | 45.89% |     +197.66 |     +0.1623 |     22.39 |      8.83 |  9.98% |   47.6h |      +0.1964 (+95.8) |     +0.1395 (+101.8) |
| **`P8_NOHALF_BE2R_ATR3`** |  1,157 | 40.10% | **+287.54** | **+0.2485** |     27.91 |     10.30 | 10.02% |   68.0h | **+0.2947 (+135.9)** | **+0.2179 (+151.7)** |
| `C1_STRICT_OUT`           |    789 | 37.01% |      +67.28 |     +0.0853 |     25.46 |      2.64 | 10.12% |   64.9h |      +0.0890 (+28.9) |      +0.0827 (+38.4) |
| `C2_CLOSE_OUT`            |    958 | 39.04% |     +137.69 |     +0.1437 |     25.91 |      5.31 | 10.03% |   68.7h |      +0.1059 (+41.2) |      +0.1696 (+96.5) |
| `C3_STRICT_OUT_SIG_SL`    |    841 | 38.05% |      +99.58 |     +0.1184 |     24.78 |      4.02 | 10.07% |   62.0h |      +0.1598 (+55.0) |      +0.0897 (+44.6) |

### 2.3 Combinations & `35_15 MED+` Cross-Preset Sanity Check

| Strategy               | Trades |    WR% |        NetR |        AvgR | MaxDD | Calmar |  AvgSL | AvgHold |    H1 AvgR (Net) |    H2 AvgR (Net) |
| ---------------------- | -----: | -----: | ----------: | ----------: | ----: | -----: | -----: | ------: | ---------------: | ---------------: |
| `D1_S4_MAX_A+P8_NOHAL` |  1,114 | 40.22% |     +274.59 |     +0.2465 | 25.74 |  10.67 | 10.28% |   71.7h | +0.2924 (+127.8) | +0.2169 (+146.8) |
| `D2_P8_NOHAL+C2_CLOSE` |    928 | 37.61% |     +168.39 |     +0.1815 | 27.78 |   6.06 |  9.96% |   70.6h |  +0.1303 (+50.2) | +0.2177 (+118.2) |
| `D3_S4_MAX_A+C2_CLOSE` |    915 | 39.13% |     +135.50 |     +0.1481 | 24.89 |   5.44 | 10.35% |   73.3h |  +0.0994 (+36.1) |  +0.1801 (+99.4) |
| `D4_BEST_A+B+C`        |    888 | 37.73% |     +167.67 |     +0.1888 | 27.30 |   6.14 | 10.26% |   75.0h |  +0.1305 (+47.2) | +0.2289 (+120.4) |
| `BASE_35_15_MED+`      |  1,200 | 47.50% |     +206.40 |     +0.1720 | 18.17 |  11.36 | 10.59% |   48.1h |  +0.1848 (+87.0) | +0.1637 (+119.4) |
| `35_15+P8_NOHALF_BE2R` |    987 | 39.51% | **+229.96** | **+0.2330** | 28.41 |   8.09 | 10.58% |   77.2h |  +0.2589 (+99.9) | +0.2164 (+130.0) |
| `35_15+S4_MAX_ATR_SWI` |  1,178 | 47.11% |     +191.08 |     +0.1622 | 19.69 |   9.70 | 10.67% |   48.9h |  +0.1757 (+81.2) | +0.1535 (+109.9) |
| `35_15+C2_CLOSE_OUT`   |    992 | 47.68% |     +173.96 |     +0.1754 | 25.58 |   6.80 | 10.52% |   51.3h |  +0.1764 (+69.9) | +0.1747 (+104.1) |

### Key Conclusions

- **Keep fixed `3× ATR` stop and direct breakout entry:** Waiting a full confirmation bar (`C1–C3`) buys late into stretched candles and destroys `47%–74%` of NetR; structure stops (`S1–S6`) fail cross-preset validation.
- **Scaling out half at `2R` costs `+26.2R`** compared to letting `100%` trail via `P8_NOHALF_BE2R_ATR3`, though `P8` raises MaxDD (`27.91R` on `3_2`, `28.41R` on `35_15`) and adds operational complexity over fixed set-and-forget TP brackets.
