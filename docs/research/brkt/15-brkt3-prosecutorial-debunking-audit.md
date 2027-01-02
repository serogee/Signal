# Brkt3 Prosecutorial Debunking Audit (MCPT, CAPM Alpha, PIT Macro, FOK Drift & Risk Limits)

> **Date:** `2026-12-30`
> **Protocol:** Independent clean-room rebuild reading raw local Binance and Bybit caches (`2022-01-01` to `2026-12-20 UTC`, `1,815` days), production server code ([strategy.ts](../../../server/src/brkt/strategy.ts), [sizing.ts](../../../server/src/bot/sizing.ts), [binance-trader.ts](../../../server/src/bot/binance-trader.ts)), dividend-adjusted `SPY` (`1,246` US trading days), and early post-cutoff live logs (`2026-12-25` to `2026-12-30`).
> **Exact Parity Gate:** `Brkt3 cap3s (3L+3S)` matched canonical repo numbers to `0.00R` (`N = 903`, `45.07%` WR, `+301.39R`, `14.46R` FlatDD, `DaySh 2.868`); `Brkt2 C+V50` matched to `0.00R` (`N = 1,070`, `+271.60R`, `22.43R` DD).
> **Status:** Production adversarial audit (Algovibes-style prosecutorial stress test).

---

## Executive Verdict: Core Edge Acquitted, 4 Real Structural/Execution Cracks Exposed

- **Acquitted (Not curve-fit noise, hidden beta, survivorship bias, or simulator artifact):** The core mechanism — 1h breakouts on Top-3 volatile liquid altcoins when lagged retail accounts (`globAcc`) are trapped on the wrong side — beat **200 / 200** synthetic OHLCV bar-permuted markets (`p = 0.005`, `7.5 sigma`), **1,000 / 1,000** gate-lift permutations (`p = 0.001`), **3,300+ / 3,300+** total causal random controls (`0` losses), strictly Point-in-Time macro baskets, chronological `2022–2023 -> 2024–2026` OOS splits (`DaySh 2.75`), `M = 100,000` Deflated Sharpe (`96.4%`), and delivered `+56.6%–+56.9%/yr` zero-beta CAPM alpha vs both `BTC` and `SPY`.
- **Four Real Weaknesses Exposed:**
  1. **Blind Bybit-Native `Brkt2 -> Brkt3` contradiction:** On untouched Bybit-Native (no `Taker52`), simpler `Brkt2 C+V50` (`prevDay`, `+224.8R`, `46.4%` WR, `11.7R` DD, `Sh 2.52`) beats `Brkt3`-style (`R24 + CTOI12M5 + V50`, `+203.3R`, `44.2%` WR, `12.1R` DD, `Sh 2.26`) on every metric. Expect `~0.3–0.6` of Binance's `2.22 -> 2.87` Sharpe jump to be Binance in-sample tuning optimism (`~1.8–2.3` live Sharpe realistic).
  2. **Asymmetric adverse selection on slow `1%` `LIMIT FOK` entries:** Fast breakouts ripping `> +1%` in 15m average `+0.644R` (`55.0%` WR) and risk skipping if entries arrive late, whereas instant fakeouts ripping `< -1%` against you average `-0.046R` (`32.1%` WR) and fill 100% of the time. (`v0.7.1`'s `+280ms` WS close trigger directly mitigates this; keep `1.0%` unchanged until `20–30` live `v0.7.1` trades accumulate because widening shared `BOT_MAX_DRIFT_FLAT` stretches `sizeBotOrder` worst-case 1R loss to `1.35×`.)
  3. **`88.8%` `2026-H2` SL-cap saturation + escalating short funding bleed:** ATR stop scaling is effectively dead (`fixed 12% / 24%`), `slUncapped` starves LONGs (`74.5%` short skew), and `55%–71%` fast-funding (`< 8h`) settlements drove `2026-H2` short funding drag to `-0.0748R/short` (`-5.62R` in 6 months).
  4. **Unmodeled gap-through-stop liquidation wicks, retail capacity ceiling (`$50k–$100k`), and live REST reliability leaks:** `59 / 496` SLs wicked past `5x` isolated liq (`>= 19.2%`), `26` wicked past `4x` liq (`>= 24.2%`, 4 of worst 5 on hour 1 in `2025–2026`), and early live logs surfaced `10` fail-closed `OI lookup failed` timeouts + `33` lease conflicts.

---

## 1. Benchmarks, Crypto Beta & CAPM Alpha vs. Bitcoin and S&P 500 (`2022–2026`)

| Strategy / Benchmark (`2022–2026`)   |       Total Ret |         CAGR |       MaxDD |     Sharpe |    Sortino |     Calmar |    Worst Mo |    Green Mo | `2022 / 2023 / 2024 / 2025 / 2026`      |
| ------------------------------------ | --------------: | -----------: | ----------: | ---------: | ---------: | ---------: | ----------: | ----------: | --------------------------------------- |
| **`Brkt3 cap3s` (`1%` risk/R)**      | **`+1,721.3%`** | **`+79.3%`** | **`13.4%`** | **`2.87`** | **`2.58`** | **`5.91`** | **`-6.2%`** | **`46/60`** | `+64% / +116% / +47% / +45% / +140%`    |
| `Brkt3 cap5` (`1%` risk/R)           |     `+1,753.6%` |     `+80.0%` |     `14.4%` |     `2.82` |     `2.56` |     `5.54` |     `-7.2%` |     `47/60` | `+66% / +119% / +42% / +47% / +145%`    |
| `Brkt3 cap3s` (`2%` risk/R)          |    `+26,592.2%` |    `+207.8%` |     `25.3%` |     `2.87` |     `2.58` |     `8.21` |    `-12.1%` |     `46/60` | `+158% / +345% / +108% / +102% / +454%` |
| `BTC 200d SMA Trend` (`10 bps` cost) |       `+192.3%` |     `+24.1%` |     `31.7%` |     `0.81` |     `0.66` |     `0.76` |    `-17.7%` |     `22/60` | `-3% / +94% / +82% / -17% / +3%`        |
| `BTC Buy & Hold`                     |         `+0.5%` |      `+0.1%` |     `66.9%` |     `0.26` |     `0.26` |     `0.00` |    `-37.3%` |     `32/60` | `-64% / +156% / +121% / -6% / -47%`     |
| `Major-8 Alts Equal-Weight`          |        `-50.9%` |     `-13.3%` |     `76.6%` |     `0.15` |     `0.14` |    `-0.17` |    `-32.3%` |     `29/60` | `-74% / +173% / +108% / -34% / -50%`    |
| `ETH Buy & Hold`                     |        `-58.1%` |     `-16.1%` |     `74.0%` |     `0.09` |     `0.09` |    `-0.22` |    `-44.9%` |     `27/60` | `-67% / +91% / +46% / -11% / -48%`      |
| `SOL Buy & Hold`                     |        `-65.0%` |     `-19.1%` |     `94.6%` |     `0.26` |     `0.28` |    `-0.20` |    `-56.5%` |     `26/60` | `-94% / +921% / +86% / -34% / -52%`     |

### Daily CAPM Regression (`1.0%` Risk/Trade, `21.1%` Ann. Vol, `Rf = 4.0%`)

| Benchmark (`2022–2026`)            |  Bench CAGR / Vol / DD   |   Beta   | Daily / Monthly `r` |  `R^2`  |       Alpha (`5 bps`)        |     Alpha (`25 bps`)     |     Alpha (`50 bps`)     |
| ---------------------------------- | :----------------------: | :------: | :-----------------: | :-----: | :--------------------------: | :----------------------: | :----------------------: |
| **Bitcoin (`BTCUSDT`, `1,815d`)**  | `+0.1% / 51.2% / 66.9%`  | `-0.031` |  `-0.074 / -0.055`  | `0.55%` | **`+56.9%/yr`** (`t = 6.02`) | `+50.7%/yr` (`t = 5.37`) | `+43.0%/yr` (`t = 4.55`) |
| **S&P 500 (`SPY` adj., `1,246d`)** | `+10.4% / 17.6% / 24.5%` | `-0.015` |  `-0.012 / +0.129`  | `0.01%` | **`+56.6%/yr`** (`t = 5.89`) | `+50.4%/yr` (`t = 5.26`) | `+42.7%/yr` (`t = 4.46`) |

- **Crisis-day convexity:** On the `57` BTC crash days (`<= -5%`), Brkt3 averaged `+0.686R`; on `41` S&P 500 crash days (`<= -2%`, avg SPY `-2.95%`), Brkt3 averaged `+0.52%`; on `117` Major-8 alt crash days (`<= -5%`), `+0.768R`.
- **Realistic live alpha expectation (`1.0%` risk, `25–50 bps` slip + `~0.5` WF Sharpe shrinkage):** `~+34%` to `+42%/yr` of zero-beta alpha (at retail capacity `<= $100k`).

---

## 2. Synthetic OHLCV Bar Permutation Test (MCPT) & Complete Random-Placebo Scorecard

Generated `200` synthetic crypto markets by permuting `1h` bar log-returns across all `5,165` picked coin-day episodes (`2,198` compact slices), preserving exact start/end prices, volatility/fat-tail distributions, and intrabar `O -> H/L/C` geometry, then recomputing `SMA-ATR(14)`, `R24`, `slPct`, `tpPct`, and full `Brkt3 cap3s` execution from scratch:

| Random / Placebo Test                                             | Random Distribution                                                              | Real `Brkt3`                           |               Beats Random?                |
| ----------------------------------------------------------------- | -------------------------------------------------------------------------------- | -------------------------------------- | :----------------------------------------: |
| **Synthetic OHLCV Bar MCPT (`200` worlds)** — `NetR / DaySh / WR` | `-6.42R` (`sd 40.89`, max `+103.46R`) / `Sh -0.071` (max `+1.044`) / `34.13%` WR | **`+301.39R` / `Sh 2.868` / `45.07%`** | **`200 / 200`** (`p = 0.005`, `7.5 sigma`) |
| **Gate-Lift Subset MCPT (`1,000` trials, real bars)**             | Mean `+0.1255R` (`p95 +0.1865R`, max `+0.2544R`)                                 | **`+0.3139R`** (`N = 970`)             |     **`1,000 / 1,000`** (`p = 0.001`)      |
| **Random Direction (`1,000` trials, exact timestamps)**           | 50/50: `+29.7R (Sh 0.30)`; 62% short: `+37.8R (Sh 0.37, max +157.5R)`            | `+304.7R` (`Sh 2.82`)                  |     **`1,000 / 1,000`** (`p = 0.001`)      |
| **Random Coins (`100` seeds, all Brkt3 rules)**                   | Mean `+73.6R` (`Sh 0.83`)                                                        | `+304.7R` (`Sh 2.82`)                  |       **`100 / 100`** (`p <= 0.01`)        |
| **Random Entry Hour (`1,000` trials, same coins/days)**           | Mean `+87.6R` (`Sh 0.84`, max `2.19`)                                            | `+304.7R` (`Sh 2.82`)                  |     **`1,000 / 1,000`** (`p = 0.001`)      |
| **Post-Breakout Random Hour (`1,000` trials, `+1h..+24h`)**       | Mean `+215.7R` (`Sh 1.88`, max `2.59`)                                           | `+304.7R` (`Sh 2.82`)                  |     **`1,000 / 1,000`** (`p = 0.001`)      |

Zero losses across `3,300+` random controls rules out simulator bugs, TP/SL geometry artifacts, and short-drift illusions.

---

## 3. Zero-Survivorship Point-in-Time (PIT) `ALTCOINS` Basket Audit

Replaced hardcoded `ALTCOINS = ['ETH', 'SOL', 'XRP', 'DOGE', 'BNB', 'ADA', 'LINK', 'AVAX']` in [market.ts](../../../server/src/scan/market.ts) with strictly Point-in-Time Top-K non-BTC baskets ranked by trailing 30d quote volume strictly prior to each UTC day:

| Macro Basket Variant (`cap3s`)          |   `N` |        WR% |         NetR |        AvgR |     FlatDD |  CompCal |     DaySh |
| --------------------------------------- | ----: | ---------: | -----------: | ----------: | ---------: | -------: | --------: |
| Production Hardcoded `ALT8` (`mean`)    |   903 |     45.07% |     +301.39R |     +0.3338 |     14.46R |     5.91 |     2.868 |
| **Strictly PIT `Top-8` (`mean`)**       |   822 | **46.35%** |     +305.94R | **+0.3722** | **13.31R** | **6.47** | **3.012** |
| Strictly PIT `Top-8` (`median`)         |   901 |     45.50% |     +310.95R |     +0.3451 |     15.12R |     5.83 |     2.915 |
| Strictly PIT `Top-20` (`median`)        |   908 |     45.37% |     +310.15R |     +0.3416 |     14.18R |     6.17 |     2.923 |
| Strictly PIT `Top-50` (`median`)        |   928 |     44.94% |     +305.93R |     +0.3297 |     14.46R |     6.06 |     2.872 |
| Drop `Alt14` (`BTC7` only)              | 1,091 |     43.54% |     +315.15R |     +0.2889 |     20.15R |     4.54 |     2.744 |
| Drop `BTC7` (`Alt14` only)              | 1,088 |     43.29% |     +298.65R |     +0.2745 |     15.06R |     5.50 |     2.592 |
| **Drop ALL Macro Filters (`No_Macro`)** | 1,312 |     42.45% | **+333.50R** |     +0.2542 |     14.99R | **6.30** |     2.620 |

**Verdict:** Hardcoded `ALTCOINS` does not inflate backtest results (zero-survivorship PIT baskets beat it), though `No_Macro` (`+333.5R / CompCal 6.30`) shows `Alt14` contributes little beyond DD smoothing.

---

## 4. Blind Bybit-Native `Brkt2 -> Brkt3` Contradiction & 288-Variant OOS Grid

### 4.1 Blind Bybit-Native `2 × 3 × 2` Matrix (`cap5`, Zero Binance Signals)

| Blind Bybit-Native Config (No Taker Column)    |           `N` |             WR% |              NetR |              AvgR |        FlatDD |       CompCal |         DaySh | `22 / 23 / 24 / 25 / 26`      |
| ---------------------------------------------- | ------------: | --------------: | ----------------: | ----------------: | ------------: | ------------: | ------------: | ----------------------------- |
| `Brkt2 C` (`prevDay`, no OI, `$20M`)           |           855 |          43.98% |          +247.38R |           +0.2893 |        12.41R |          5.07 |         2.307 | `+31 / +59 / +59 / +35 / +63` |
| **`Brkt2 C+V50` (`prevDay`, no OI, `$50M`)**   |           614 |      **46.42%** |      **+224.75R** |       **+0.3660** |    **11.65R** |      **4.92** |     **2.517** | `+33 / +48 / +50 / +42 / +52` |
| `prevDay + CTOI12M5 + V50` _(08a/08b LOO ref)_ |           452 |          45.58% |          +155.60R |           +0.3443 |         8.34R |          4.39 |         2.102 | `+21 / +25 / +36 / +37 / +36` |
| `R24` only (no OI, `$20M` / `$50M`)            | `1,209 / 890` | `41.1% / 42.9%` | `+244.3 / +229.7` | `+0.202 / +0.258` | `20.0 / 20.6` | `3.12 / 2.90` | `1.88 / 2.12` | —                             |
| **`Brkt3`-style (`R24 + CTOI12M5 + V50`)**     |           684 |          44.15% |      **+203.31R** |           +0.2972 |        12.07R |      **4.19** |     **2.264** | `+39 / +58 / +27 / +31 / +48` |
| `R24 + USDOI12>=0 + $20M`                      |           567 |          45.50% |          +201.53R |           +0.3554 |        11.26R |          4.45 |         2.420 | `+35 / +56 / +43 / +30 / +38` |

Prior LOO checks made `R24` look beneficial on Bybit only because they dropped `R24` while keeping `CTOI12M5` (`+155.6R`). Simpler `Brkt2 C+V50` beats `Brkt3`-style on every metric on blind Bybit-Native.

### 4.2 Unmasked 288-Variant OOS Grid & Deflated Sharpe (`cap3s`)

Across `{prevDay, r12, r18, r24, r36, r48} × {none, ctoi12m5, ctoi6m3, usdoi12pos} × {taker 0, 50, 52, 55} × {low, med, ruleC}`:

- **100.0% (`288 / 288`)** of variants were positive OOS in both `2024–2026` and `2025–2026`.
- **Split A (`2022–2023` IS -> `2024–2026` OOS):** Cross-grid Spearman `rho = +0.573`. IS `#1` (`r18_ctoi12m5_tk50_med`) shrank `-1.22` Sharpe (`3.48 -> 2.27`); Top-10 IS shrank `3.28 -> 2.49`. `Brkt3` held steady: IS `3.03` (rank `14/288`) -> OOS `2.75` (rank `8/288`, `+170.0R`).
- **Split B (`2022–2024` IS -> `2025–2026` OOS):** Spearman `rho = +0.692`; `Brkt3` IS `2.70` -> OOS `3.13` (`+129.2R`).
- **Overall `#1`** (`r18_ctoi12m5_tk0_ruleC`: `DaySh 3.07`, `+369.8R`, `2024–2026` OOS `Sh 2.96`) drops `Taker52` completely.
- **Deflated Sharpe (`T = 1,815d`, `t = 6.40`):** `M = 10,000`: `DSR = 99.3%` (empirical grid var) / `99.8%` (null var); `M = 100,000`: **`DSR = 96.4%` / `98.8%`**.

---

## 5. Live Execution Killers: FOK Adverse Selection, Fill-Anchored Shifts, SL-Cap Saturation & Funding Stress

### 5.1 `15m` Entry-Bar Adverse Selection & Combined Slippage + FOK Stress (`N = 900`)

| First-15m Post-Signal Move (`N = 900`) | Trades |       WR% |         AvgR | Implication for Late `1%` `LIMIT FOK`       |
| -------------------------------------- | -----: | --------: | -----------: | ------------------------------------------- |
| **Rips FOR breakout (`> +1%`)**        |    209 | **55.0%** | **+0.6442R** | Skipped (`-5021`) if arrival lags past `1%` |
| Stays Flat (`[-1%, +1%]`)              |    479 |     46.8% |     +0.3751R | Fills cleanly                               |
| **Rips AGAINST breakout (`< -1%`)**    |    212 | **32.1%** | **-0.0463R** | Fills 100% of the time (negative EV)        |

- **Combined realism (`25–50 bps/leg` slip + missing top `14.4%` fast rippers `FOK25`, Binance `cap3s`):**
  - `25 bps + FOK25`: **Prod Brkt3 `+174.9R (+0.226R, 18.6R DD, Sh 1.84, 10/10 HY)`** vs `A8` `+155.8R (Sh 1.28)` vs `A6` `+123.6R (32.3R DD, Sh 0.92)`.
  - `50 bps + FOK25`: **Prod Brkt3 `+140.6R (+0.182R, 20.4R DD, Sh 1.48, 9/10 HY)`** vs `A8` `+98.7R (Sh 0.81)` vs `A6` `+55.8R (49.1R DD, Sh 0.41, 4/10 HY)`.

### 5.2 `15m` FOK Drift-Cap Sweep (`0.5%` to `Unlimited`) vs. Code-Verified `v0.7.1` Tradeoff

Charging simulated entry drift (`max(25 bps, frac × 15m_fav_peak)`) into Signal-Anchored SL/TP (`N = 900`):

| FOK Drift Cap          | Fast (`10%` 15m) `Skip% · NetR · Sh` | Med (`15%` 15m) `Skip% · NetR · DD · Sh` | Slow (`25%` 15m) `Skip% · NetR · Sh` |
| ---------------------- | ------------------------------------ | ---------------------------------------- | ------------------------------------ |
| `0.50%`                | `10.3% · +208.6R · 2.15`             | `17.8% · +162.1R · 20.7R · 1.73`         | `29.8% · +128.6R · 1.46`             |
| **`1.00%` (Current)**  | `3.4% · +251.3R · 2.47`              | `7.1% · +222.6R · 19.1R · 2.24`          | `14.4% · +170.0R · 1.79`             |
| `1.50%`                | `2.0% · +255.0R · 2.48`              | `3.7% · +246.0R · 15.9R · 2.42`          | `8.0% · +210.7R · 2.14`              |
| `1.80%` (`0.15 × 12%`) | `1.1% · +263.7R · 2.54`              | `3.0% · +254.2R · 15.9R · 2.49`          | `7.2% · +217.8R · 2.20`              |
| `2.00%` (`0.20 × sl`)  | `1.0% · +265.7R · 2.56`              | `2.4% · +251.6R · 15.9R · 2.45`          | `5.0% · +224.9R · 2.23`              |
| `Unlimited (Market)`   | `0.0% · +265.6R · 2.54`              | `0.0% · +258.3R · 15.9R · 2.48`          | `0.0% · +241.4R · 2.33`              |

- **Critical code-level catch ([bot.ts](../../../server/src/bot/bot.ts), [sizing.ts](../../../server/src/bot/sizing.ts)):** Because `sizeBotOrder` computes `qty` from `livePrice` and both `checkFreshnessAndDrift` and `computeFokLimitPrice` share `BOT_MAX_DRIFT_FLAT`, raising the shared constant from `1.0% -> 1.8%` lets a `-1.8%` snapshot -> `+1.8%` fill stretch realized 1R risk to **`1.35×`** (`1.56×` with `+15%` min-notional bump, vs `1.18×` at `1.0%`). Furthermore, the `15m` proxy has favorable selection bias and `v0.7.1`'s `280ms` WS trigger already slashed entry latency (`SKYAIUSDT #2` filled in `280ms` at `27.8 bps` vs pre-patch `+3s` `110.4 bps`). **Decision:** keep `1.0%` for `20–30` live `v0.7.1` trades; if `-5021` skips still accumulate, decouple so `checkFreshnessAndDrift` stays `1.0%` (`1.23×` max stretch) while only `computeFokLimitPrice` widens to `1.5%` (bounded by `0.15 × slPct`).

### 5.3 Signal-Anchored vs. Fill-Anchored (Chase) TP/SL & Bracket Shift (`11.5 / 24.5`, `11.0 / 25.0`)

- **Shifting `12/24` -> `11.9/24.1`, `11.5/24.5`, `11.0/25.0` at `30 bps/leg`:** Degrades **every** risk-adjusted metric on blind Bybit-Native (`Sh 2.00 -> 1.89`, `Cal 3.74 -> 2.97`, `DD 11.5R -> 15.5R`).
- **Signal-Anchored vs. Fill-Anchored (Chase `12/24`):** Current Signal-Anchored beats Fill-Anchored on both venues at all realistic slippage levels: Binance `35 bps` `+255.1R / Sh 2.43` vs `+244.1R / Sh 2.34`; Binance `50 bps` `+232.0R / Sh 2.21` vs `+221.8R / Sh 2.12`; Bybit-Native `50 bps` `+155.0R / Sh 1.76` vs `+145.3R / Sh 1.68`.

### 5.4 `2.25R / 2.5R / 3.0R` Presets Under `50 bps/leg` Slippage & Blind Bybit-Native (`cap3s`)

| Preset (`cap3s`)          | Bin `N / WR`  | Bin `5 bp` (`NetR / DD / Sh`) | **Bin `50 bp` (`NetR / Sh`)** | **Byb OOS `5 bp` (`NetR / Sh`)** | **Byb `50 bp` (`NetR / Sh`)** | Avg Hold (`p90`) | TP `>25% / >30%` |
| ------------------------- | :-----------: | :---------------------------: | :---------------------------: | :------------------------------: | :---------------------------: | :--------------: | :--------------: |
| `3.5× / 1.5R`             | `944 / 51.3%` |    `+250.3R / 12.6 / 2.82`    |       `+186.8R / 2.10`        |         `+153.1R / 2.06`         |       `+109.0R / 1.47`        |   `45h (111h)`   |    `0% / 0%`     |
| `3× / 1.75R`              | `952 / 47.2%` |    `+264.1R / 13.7 / 2.73`    |       `+192.2R / 1.99`        |         `+177.7R / 2.17`         |       `+129.5R / 1.58`        |   `45h (115h)`   |    `0% / 0%`     |
| **`3× / 2.0R` (Default)** | `903 / 45.1%` |    `+301.4R / 14.5 / 2.87`    |       `+232.3R / 2.21`        |         `+202.5R / 2.30`         |       `+155.3R / 1.77`        |   `57h (135h)`   |    `0% / 0%`     |
| **`3× / 2.25R`**          | `876 / 42.9%` |  **`+328.3R / 16.4 / 2.90`**  |     **`+260.3R / 2.31`**      |         `+233.4R / 2.44`         |     **`+187.5R / 1.97`**      |   `64h (152h)`   |    `55% / 0%`    |
| **`3× / 2.5R`**           | `842 / 40.1%` |    `+325.0R / 16.4 / 2.86`    |       `+258.4R / 2.27`        |         `+235.6R / 2.39`         |       `+190.4R / 1.94`        |   `74h (176h)`   |    `62% / 0%`    |
| `3× / 3.0R`               | `777 / 36.0%` |    `+328.3R / 16.4 / 2.56`    |       `+265.1R / 2.07`        |         `+255.3R / 2.27`         |       `+211.9R / 1.89`        |   `95h (239h)`   |   `74% / 61%`    |

- Even if every TP `> 25%` hits Binance `PERCENT_PRICE` fallback to `TAKE_PROFIT_MARKET` (`50 bps` slip + `5 bps` taker), `2.25R` still yields `+251.2R / Sh 2.25` vs `2.0R`'s `+232.3R / Sh 2.21`.

### 5.5 SL-Cap Saturation, True MTM Funding Stress, Stop Wicks & Retail Risk Ceiling

| Half-Year (`cap3s`)       |        `N` |            NetR |    Static FundR |  True MTM FundR |           Short Avg FundR | Fast Funding (`< 8h`) |  SL Capped at `12%` |
| ------------------------- | ---------: | --------------: | --------------: | --------------: | ------------------------: | --------------------: | ------------------: |
| `2022-H1` / `H2`          |  `65 / 87` | `+17.8 / +34.1` | `+0.10 / +0.42` | `+0.13 / +0.46` |       `-0.0067 / -0.0065` |         `0.0% / 0.0%` |     `24.6% / 10.3%` |
| `2023-H1` / `H2`          |  `97 / 95` | `+37.9 / +41.6` | `+2.10 / +3.29` | `+2.14 / +3.40` |       `+0.0053 / -0.0045` |        `0.0% / 16.8%` |     `15.5% / 36.8%` |
| `2024-H1` / `H2`          |  `88 / 97` | `+22.0 / +18.8` | `+0.62 / +0.49` | `+0.61 / +0.45` |       `+0.0144 / +0.0083` |       `30.7% / 57.7%` |     `44.3% / 30.9%` |
| `2025-H1` / `H2`          |  `99 / 84` | `+25.2 / +14.1` | `-0.20 / +0.31` | `-0.09 / +0.50` |       `-0.0250 / -0.0255` | **`70.7%`** / `57.1%` | **`61.6% / 84.5%`** |
| `2026-H1` / **`2026-H2`** | `84 / 107` | `+45.0 / +44.9` | `-1.85 / -5.62` | `-1.70 / -5.22` | `-0.0394 /` **`-0.0748`** |       `58.3% / 55.1%` | **`86.9% / 88.8%`** |

- **Permanent short-funding stress (if `2026-H2` `-0.075R/short` persists):** `1×` -> `+271.9R (Sh 2.60)`; `2×` (`-0.15R/short`) -> `+231.7R (Sh 2.24)`; `3×` (`-0.224R/short`) -> `+191.4R (Sh 1.86)`; `5×` (`-0.374R/short`) -> `2025` turns negative (`-5.0R`, `Sh 1.09`).
- **Gap-through-stop liquidation wicks (`496` SLs on `cap3s`):** `135` (`27.2%`) wicked `>= 15%`; **`59` (`11.9%`) wicked `>= 19.2%`** (`~5x` isolated liq); **`26` (`5.2%`) wicked `>= 24.2%`** (`~4x` isolated liq); `13` wicked `>= 30%`. Four of the 5 worst occurred on hour 1 in `2025–2026` (`PUMPBTCUSDT LONG -85.1%`, `EVAAUSDT SHORT +62.6%`, `BRUSDT SHORT +49.5%`, `AINUSDT SHORT +40.6%`). Prefer `<= 4x` isolated margin so blow-through stops cap near `~2R`.
- **Blowup lock false alarms (`-5R/24h`, `-12R/7d`):** `0` over 5 years (`cap3s` worst realized 24h `-4.04R`, worst 7d `-8.51R`).
- **5,000-path 20-day block bootstrap & retail risk ceiling (`cap3s`, `4x` isolated):**
  - `0.5%` risk: `18.8%` peak margin, 1y ret `+34.6%` (`P(loss) = 0.28%`), 3y MaxDD `p50/p95/p99 = 6.5% / 10.1% / 12.6%`, `P(DD >= 30%) = 0.0%`.
  - **`1.0%` risk (default):** `37.5%` peak margin, 1y ret `+79.3%` (`P(loss) = 0.30%`), 3y MaxDD `12.6% / 19.3% / 23.8%`, `P(DD >= 30%) = 0.1%`, underwater `116d / 247d`.
  - `2.0%` risk (hard ceiling): `75.0%` peak margin (`TIGHT`), 3y MaxDD `24.0% / 35.5% / 42.6%`, `P(DD >= 30%) = 16.9%`.
  - `3.0%` risk: `112.5%` peak margin (`INCOMPATIBLE` at `4x`), `P(DD >= 30%) = 74.8%`.
  - **Dollar `1R` liquidity ceiling:** `$500` clean (`$50k` acct @ `1%`, `p95` `0.43%` of entry 1h vol), `$1,000` hard retail FOK ceiling (`$100k` acct @ `1%`, `p95` `0.85%`); `$250k+` (`2%` risk) puts `23.6%` of orders above `1%` of full entry-hour volume.
- **Early unseen live logs (`2026-12-25` to `2026-12-30`):** `8` signals (`7` closed: `6 TP / 1 SL`, non-diagnostic `N = 7`), `4` live fills (`3` pre-FOK `+3s MARKET` slipped `35.0`, `35.9`, `110.4 bps`; first `v0.7.1` `+0.28s LIMIT FOK` slipped `27.8 bps`; `0.0 bps` exit slip on both Limit TPs), plus `10` fail-closed `OI lookup failed` timeouts, `33` lease conflicts, and `18` Firestore save timeouts.
