# Brkt3 Top-N, Cap Mode & Adaptive Coin Picker Audit

> **Window:** `2022-01-01` through `2026-12-20 UTC` (`1,815` calendar days = `4.9692` years; `H1 = 2022-01-01..2024-06-30`, `H2 = 2024-07-01..2026-12-20`).
> **Accounting Standard:** Clean-room `Brkt3` (`3_2 MED+`, `V50_SKIP + R24 + Rule C + CTOI12M5 + Taker52`, `nextBar.open` entry, stop-first 1h SL/TP, `12/20 bps` RT costs, exact settled Binance/Bybit funding, fail-closed `lag = 1h` metrics).
> **Exact Parity Verified Before Testing:** `cap5` (`N=961, 44.54% WR, +304.68R, 15.47R DD, 5.58 Cal, 2.83 Sh`), `cap3s` (`N=903, 45.07% WR, +301.39R, 14.46R DD, 5.88 Cal, 2.87 Sh`), `cap3` (`N=852, +279.36R, 14.46R DD`), `cap0` (`N=969, +305.48R, 15.47R DD`), plus exact hourly MTM parity on `cap5` (`MtmDD 14.65R, Worst24h -6.36R, Worst7d -8.43R`) and `cap3s` (`MtmDD 15.65R, Worst24h -4.72R, Worst7d -8.43R`) — **`0.00R` diff** vs `08b`.
> **Status:** Post-audit Brkt4 research candidate log only. **Do not modify frozen live `Brkt3` (`Top-3 + cap3s`) before `N >= 250` forward trades** ([brkt3-forward-audit.md](../../strategies/brkt3-forward-audit.md)).

---

## Executive Verdict

1. **Keep `PROD Top-3 + cap3s (3L+3S)` frozen for live Brkt3.** No fixed `Top-1..5` swing picker, no proportional universe rule, and no pure threshold replacement beat `Top-3 + cap3s` on Binance post-slippage Sharpe (`2.69`) and crash protection (`Worst 24h MTM -4.72R`).
2. **Cache forensic catch on `08b`'s "Top-10" row:** Local `metrics_1h` has `98.8%–99.8%` coverage strictly for `top5_swing_daily` (Ranks `#1–#5`) and `top20_vol_daily` (Top-20 dollar volume), but only `39.2%` coverage for Ranks `#6–#10` (`>= $50M`) — of which `93.4%` (`2,672 / 2,860`) were `top20_vol_daily` coins. `08b`'s "Top-10" result (`+413R / 2.60 Sh`) was therefore not pure Top-10 swing, but an unintentional hybrid of Top-5 swing plus high-volume Top-20 coins. All results in this report stay strictly inside the **`99%+` clean-covered pool (`top5_swing ∪ top20_vol`)**.
3. **One genuine Brkt4 picker candidate discovered:** **`T3 Swing + Top20Vol (Swing >= 25%)` on `cap3s` (`3L+3S`)**. Rather than expanding deeper into noisier small-cap Ranks `#4–#5`, it keeps `Top-3 Swing` as the core anchor and adaptively adds any `Top-20` highest-volume altcoin only when yesterday's swing `>= 25%` (~`4.7` coins/day avg).
   - **Smooth cross-venue plateau (`22%–28%`):** `T3 + T20Vol >= 25%` (`cap3s`) delivers `+343.6R` (`+319.9R` TierSlip, `TierCal 5.53` vs `5.14`, `TierSh 2.65` vs `2.69`, `H1/H2 +159/+185`) on Binance and **`+317.4R` vs `+256.2R` (`Cal 5.87` vs `5.14`, `Sh 2.88` vs `2.70`, `P(>Prod Sh) = 79.4%`, `P(>Prod NetR) = 99.1%`)** on blind Bybit-Exec.
   - **Directly mitigates 2026 structural risks:** Cuts 2026 short funding drag by ~30% (`-0.0391R -> -0.0273R/tr`) and eases 2026 short skew (`73% -> 59%`).
   - **Honest limitation:** Binance Sharpe is statistically tied with `PROD Top-3` (`P(>Prod Sh) = 47.1%`), so it is a post-audit Brkt4 candidate rather than a mid-test change.
4. **Why `cap3s` (`3L+3S`) beats `cap4s` (`4L+4S`) as default:** Moving `cap3s -> cap4s` adds raw `NetR` on wider pickers, but drops Bybit Sharpe across all 3 tested strategies (`P(cap4s > cap3s Sh) = 31%–36%`) and worsens `Worst 24h MTM` by **+19% to +43%** (`-4.72R -> -6.36R` on Top-3; `-5.13R -> -7.32R` on `T3 + T20Vol >= 25%`).
5. **Why `T3 + 5 Top20Vol` loses to scaled `PROD Top-3`:** Although `T3 + 5 Top20Vol` (`cap4s`) yields the highest unscaled raw R (`+482.3R` base, `+435.6R` TierSlip, `+393.2R` at `3x` fees), its TierSlip DD swells to `25.2R` (`TierSh 2.46`). Scaling `PROD Top-3 (cap3s)` up to match either its `25.2R` DD (`1.68x`) or `-7.43R` worst 24h crash (`1.57x`) yields **`+474.1R`** or **`+444.2R`** with 58% fewer trades and higher Sharpe (`2.69` vs `2.46`).

---

## 1. Universe Growth, SL-Cap Saturation, and `metrics_1h` Coverage Audit

### 1.1 Liquid Universe vs. Total Binance Listings (`klines_1d.json`, excl. BTC)

Total listed USDT-M perpetuals nearly quadrupled from 2022 to 2026, **but the liquid `>= $50M/day` tradable pool did not grow** — almost all expansion came from thin sub-`$20M` contracts already filtered out by Brkt3:

| Year | Avg Active Perps/Day | `>= $20M` Vol/Day | `>= $50M` Vol/Day | Top-3 `cap3s` `12%` SL-Cap Rate |
| :--: | -------------------: | ----------------: | ----------------: | ------------------------------: |
| 2022 |                134.1 |              92.4 |              55.4 |                           16.3% |
| 2023 |                182.5 |             104.3 |              60.5 |                           26.6% |
| 2024 |                270.4 |             148.6 |              91.3 |                           36.9% |
| 2025 |                440.4 |             148.6 |              86.2 |                           73.4% |
| 2026 |                528.3 |              91.1 |              49.4 |                           87.9% |

Quarterly SL-cap saturation and underlying Top-3 median daily swing jumped sharply in `2025-Q3..Q4` (`42% -> 72.5%` swing; `49% -> 86%` capped) and then **plateaued throughout 2026** (`81%–92%` capped per quarter; `55.9%–73.0%` median swing).

### 1.2 `metrics_1h` Coverage Across Ranks (`2022-01-01 .. 2026-12-20`)

| Pool / Rank Slice            | `metrics_1h` Valid OI + `globAcc` Coverage | Audit Implication                                                           |
| :--------------------------- | -----------------------------------------: | :-------------------------------------------------------------------------- |
| Ranks `#1 – #5` (`>= $50M`)  |                          **98.8% – 99.6%** | 100% clean coverage — zero missing-data bias                                |
| `top20_vol_daily` (excl BTC) |             **99.83%** (`34,427 / 34,485`) | 100% clean coverage — zero missing-data bias                                |
| Ranks `#6 – #10` (`>= $50M`) |                **39.2%** (`2,860 / 7,294`) | `2,672` (`93.4%`) in `top20_vol`, `166` past-5d `top5`, `12` future-5d only |
| All `>= $50M`                |             **31.7%** (`38,726 / 122,135`) | Unsuitable for unbiased fail-closed OI/`globAcc` testing without full cache |

### 1.3 Pick Rank Shift Inside Top-3 (`cap3s`)

While Rank `#1` dominated `2022–2024`, Ranks `#2` and `#3` strengthened substantially in `2025–2026`:

- **`2022–2024`:** Rank `#1` (`56.3% WR, +0.700R, +116.9R`) > Rank `#2` (`42.3% WR, +0.257R, +43.2R`) > Rank `#3` (`36.4% WR, +0.071R, +13.0R`).
- **`2025–2026`:** Rank `#2` (`51.5% WR, +0.489R, +63.6R`) > Rank `#3` (`44.7% WR, +0.326R, +33.6R`) > Rank `#1` (`41.7% WR, +0.225R, +29.6R`).

---

## 2. Fixed `Top-N` × Cap Mode Matrix (Strictly 99%+ Clean Pool)

### 2.1 Binance `DaySh / NetR / CompCal` Across 7 Cap Modes (`1x` Baseline Costs)

| Picker                   |     `cap2s` (2L+2S) |      `cap3` (3 tot) |     **`cap3s` (3L+3S)** | **`cap4s` (4L+4S)** |      `cap5` (5 tot) |     `cap5s` (5L+5S) |        `cap0` (Off) |
| :----------------------- | ------------------: | ------------------: | ----------------------: | ------------------: | ------------------: | ------------------: | ------------------: |
| `Top-1 Swing`            | `2.37 / +153 / 4.2` | `2.33 / +152 / 4.2` |     `2.35 / +154 / 4.3` | `2.35 / +154 / 4.3` | `2.35 / +154 / 4.3` | `2.35 / +154 / 4.3` | `2.35 / +154 / 4.3` |
| `Top-2 Swing`            | `2.92 / +248 / 6.3` | `2.80 / +249 / 6.0` |     `2.94 / +267 / 6.9` | `2.93 / +272 / 7.1` | `2.93 / +272 / 7.1` | `2.92 / +271 / 7.0` | `2.92 / +271 / 7.0` |
| **`Top-3 Swing (PROD)`** | `2.74 / +261 / 4.9` | `2.76 / +279 / 5.3` | **`2.87 / +301 / 5.9`** | `2.90 / +313 / 5.8` | `2.83 / +305 / 5.6` | `2.85 / +308 / 5.6` | `2.83 / +305 / 5.6` |
| `Top-3 V50-Backfill`     | `2.65 / +253 / 5.0` | `2.62 / +271 / 5.0` |     `2.72 / +293 / 5.6` | `2.79 / +308 / 5.6` | `2.72 / +299 / 5.4` | `2.74 / +304 / 5.5` | `2.72 / +301 / 5.4` |
| `Top-4 Swing`            | `2.63 / +269 / 6.1` | `2.53 / +289 / 4.6` |     `2.49 / +295 / 5.6` | `2.51 / +320 / 5.0` | `2.51 / +317 / 4.4` | `2.52 / +323 / 4.6` | `2.48 / +319 / 4.6` |
| `Top-5 Swing`            | `2.47 / +271 / 5.8` | `2.28 / +276 / 4.5` |     `2.37 / +306 / 5.5` | `2.51 / +352 / 5.9` | `2.43 / +339 / 5.3` | `2.47 / +358 / 5.0` | `2.41 / +355 / 4.9` |
| `Top-5 V50-Backfill`     | `2.49 / +277 / 4.6` | `2.16 / +264 / 4.1` |     `2.33 / +304 / 4.9` | `2.50 / +353 / 5.6` | `2.40 / +336 / 4.4` | `2.47 / +361 / 4.6` | `2.37 / +354 / 4.4` |
| `Top-20Vol Top-3 Sw`     | `2.49 / +246 / 4.6` | `2.33 / +252 / 3.9` |     `2.46 / +272 / 3.8` | `2.35 / +271 / 3.7` | `2.40 / +278 / 3.8` | `2.40 / +279 / 3.8` | `2.34 / +276 / 3.8` |
| `Top-20Vol Top-5 Sw`     | `2.58 / +298 / 4.4` | `2.23 / +283 / 4.5` |     `2.70 / +363 / 5.4` | `2.77 / +407 / 5.5` | `2.72 / +412 / 7.8` | `2.74 / +421 / 5.5` | `2.64 / +425 / 4.6` |
| `Top-20Vol All (19)`     | `1.68 / +236 / 2.7` | `2.22 / +337 / 4.2` |     `1.92 / +333 / 3.4` | `1.97 / +400 / 4.1` | `1.97 / +417 / 3.3` | `1.92 / +448 / 3.8` | `1.75 / +947 / 7.0` |
| `T3 Sw + 2 Top20Vol`     | `2.52 / +287 / 5.2` | `2.44 / +299 / 5.7` |     `2.59 / +334 / 5.3` | `2.52 / +355 / 4.2` | `2.68 / +381 / 5.9` | `2.79 / +413 / 7.2` | `2.60 / +405 / 4.5` |
| `T3 Sw + 5 Top20Vol`     | `2.00 / +259 / 3.8` | `2.22 / +310 / 5.0` |     `2.64 / +413 / 6.5` | `2.72 / +479 / 7.1` | `2.36 / +426 / 4.9` | `2.71 / +519 / 7.5` | `2.55 / +599 / 7.0` |
| `T3 Sw + 7 Top20Vol`     | `2.20 / +296 / 3.9` | `2.39 / +345 / 4.8` |     `2.67 / +435 / 6.1` | `2.55 / +478 / 6.3` | `2.27 / +439 / 5.6` | `2.56 / +528 / 5.9` | `2.45 / +696 / 6.8` |
| `T5 Sw + 5 Top20Vol`     | `2.08 / +276 / 4.1` | `2.20 / +310 / 4.0` |     `2.37 / +382 / 5.3` | `2.48 / +455 / 6.0` | `2.37 / +446 / 5.5` | `2.56 / +520 / 6.6` | `2.35 / +640 / 6.3` |

### 2.2 Key Fixed-Picker Findings (`cap3s`)

- **`Top-2 Swing` is H1-heavy:** Despite `2.94 Sh / 6.91 Cal` over 5y, it split `H1 +162 / H2 +106` (`2022–2026: +61/+82/+29/+25/+71`), trailing `PROD Top-3` in 2024, 2025, and 2026, and trailed on Bybit (`+215.6R / 2.68 Sh / 4.54 Cal` vs Prod `+256.2R / 2.70 Sh / 5.14 Cal`).
- **`Top-4` and `Top-5 Swing` dilute edge everywhere:** `Top-5` (`cap3s`) dropped to `41.7% WR`, `+0.234R AvgR`, `2.37 Sh` (`TierSh 2.11`, `P(Top-5 > Top-3 Sh) = 2.2%`).
- **`V50_SKIP` still beats backfilling** on both Top-3 (`2.87` vs `2.72` Sh) and Top-5 (`2.37` vs `2.33` Sh).

---

## 3. Adaptive & Threshold Coin Selection Audit (`cap3s`)

### 3.1 Rejected Adaptive Families (`cap3s`, Binance `1x`)

| Adaptive Rule Tested            |       N |       WR% |       NetR |   FlatDD |    DaySh |   TierSh |           H1 / H2 | Verdict                                                                          |
| :------------------------------ | ------: | --------: | ---------: | -------: | -------: | -------: | ----------------: | :------------------------------------------------------------------------------- |
| **PROD Top-3 (Baseline)**       | **903** | **45.1%** | **+301.4** | **14.5** | **2.87** | **2.69** | **`+155 / +146`** | **KEEP (Benchmark)**                                                             |
| `Sw >= 20%` in Top-5 (`min 1`)  |     980 |     42.8% |     +261.1 |     16.9 |     2.39 |     2.21 |     `+144 / +117` | **REJECT** — cuts good calm setups, adds noisy Ranks `#4–#5` on wild days        |
| `Sw >= 25%` in Top-5 (`min 0`)  |     779 |     42.0% |     +188.5 |     17.0 |     1.98 |     1.83 |      `+80 / +108` | **REJECT** — starves calm regimes                                                |
| `Prop >= $50M` (`L/20 in 2..5`) |     934 |     43.9% |     +280.2 |     16.6 |     2.58 |     2.40 |     `+149 / +131` | **REJECT** — worse in both halves                                                |
| `Prop Active` (`A/100 in 2..5`) |     911 |     45.0% |     +305.4 |     14.9 |     2.89 |     2.72 |     `+171 / +134` | **REJECT** — H1-only lift; loses to Prod in H2 (`+134 vs +146`, 2026 `-13R`)     |
| `Calm < 25% -> T5 else T2`      |     933 |     45.9% |     +333.0 |     11.4 |     2.97 |     2.76 |     `+210 / +123` | **REJECT (OVERFIT TRAP)** — loses to Prod in H2 on BOTH Binance & Bybit (`+103`) |
| `Calm < 30% -> T5 else T3`      |   1,126 |     43.6% |     +325.4 |     14.4 |     2.67 |     2.44 |     `+189 / +137` | **REJECT** — H1-only lift; lower Sharpe                                          |
| `Wild >= 30% -> T5 else T2`     |     951 |     43.7% |     +283.2 |     14.9 |     2.66 |     2.47 |     `+163 / +120` | **REJECT**                                                                       |
| `Neutral -> T5, OneSide -> T3`  |   1,219 |     42.2% |     +304.8 |     14.4 |     2.48 |     2.23 |     `+180 / +124` | **REJECT**                                                                       |
| `Skip R1 > 80% -> R2..R4`       |     887 |     44.8% |     +288.6 |     16.5 |     2.80 |     2.61 |     `+151 / +137` | **REJECT** — worse DD and Sharpe                                                 |
| `Idle (open = 0) -> T5 else T3` |     992 |     43.3% |     +280.7 |     16.5 |     2.57 |     2.37 |     `+154 / +127` | **REJECT** — forcing trades when idle lowers edge                                |
| `Idle (open <= 1) -> T3+T20V5`  |   1,322 |     42.3% |     +326.6 |     23.7 |     2.51 |     2.30 |     `+164 / +163` | **REJECT** — high DD, lower Sharpe                                               |

### 3.2 Threshold Sweep: `T3 Swing + Top20Vol (Swing >= X%)` (`cap3s`)

| Rule (`cap3s`)           | Coins/d |     N |       WR% |      `1x` R |  TierSlip R |   Tier DD | Tier Cal |  Base Sh |  Tier Sh |     W24h MTM |           H1 / H2 |       Bybit `1x` R / DD / Cal / Sh |
| :----------------------- | ------: | ----: | --------: | ----------: | ----------: | --------: | -------: | -------: | -------: | -----------: | ----------------: | ---------------------------------: |
| **PROD Top-3**           |     3.0 |   903 |     45.1% |     +301.4R |     +282.2R |     15.0R |     5.14 |     2.87 |     2.69 |     `-4.72R` |     `+155 / +146` |     `+256.2R / 13.2 / 5.14 / 2.70` |
| `T3 + T20Vol >= 10%`     |    10.5 | 1,934 |     40.3% |     +362.2R |     +322.5R |     32.1R |     2.97 |     2.27 |     2.02 |     `-8.41R` |     `+202 / +161` |     `+361.8R / 34.2 / 3.37 / 2.39` |
| `T3 + T20Vol >= 12%`     |     8.9 | 1,777 |     41.2% |     +380.1R |     +345.0R |     26.0R |     4.02 |     2.52 |     2.28 |     `-5.83R` |     `+206 / +175` |     `+364.0R / 24.0 / 4.62 / 2.56` |
| `T3 + T20Vol >= 15%`     |     7.2 | 1,601 |     42.0% |     +384.0R |     +353.5R |     26.0R |     4.18 |     2.72 |     2.50 |     `-6.12R` |     `+181 / +203` |     `+363.7R / 23.0 / 4.90 / 2.81` |
| `T3 + T20Vol >= 18%`     |     6.0 | 1,450 |     42.8% |     +385.2R |     +358.1R |     22.8R |     4.82 |     2.86 |     2.66 |     `-5.83R` |     `+176 / +209` |     `+374.7R / 19.0 / 6.05 / 3.02` |
| `T3 + T20Vol >= 20%`     |     5.5 | 1,372 |     42.2% |     +337.7R |     +311.7R |     21.6R |     4.18 |     2.63 |     2.42 |     `-5.83R` |     `+156 / +182` |     `+323.0R / 17.2 / 5.45 / 2.76` |
| `T3 + T20Vol >= 22%`     |     5.1 | 1,313 |     43.0% |     +349.5R |     +324.6R |     18.5R |     5.10 |     2.79 |     2.59 |     `-5.74R` |     `+168 / +182` |     `+330.7R / 16.5 / 5.83 / 2.89` |
| **`T3 + T20Vol >= 25%`** |     4.7 | 1,236 | **43.3%** | **+343.6R** | **+319.9R** | **16.4R** | **5.53** | **2.85** | **2.65** | **`-5.13R`** | **`+159 / +185`** | **`+317.4R / 15.4 / 5.87 / 2.88`** |
| **`T3 + T20Vol >= 28%`** |     4.3 | 1,188 | **43.4%** | **+335.8R** | **+312.7R** | **16.4R** | **5.37** | **2.83** | **2.63** |     `-5.30R` | **`+162 / +174`** | **`+313.0R / 13.2 / 6.73 / 2.91`** |
| `T3 + T20Vol >= 30%`     |     4.2 | 1,176 |     43.2% |     +323.9R |     +301.1R |     18.2R |     4.60 |     2.75 |     2.56 |     `-5.30R` |     `+158 / +166` |     `+307.4R / 13.2 / 6.56 / 2.85` |
| `T3 + T20Vol >= 35%`     |     3.8 | 1,107 |     42.7% |     +290.0R |     +267.9R |     17.1R |     4.22 |     2.56 |     2.37 |     `-5.17R` |     `+155 / +135` |     `+271.6R / 14.2 / 5.14 / 2.65` |

### 3.3 Replacing `Top-3` With Fixed or Relative Swing Thresholds (`cap3s`)

| Threshold Replacing `Top-3` (`cap3s`)    | Coins/d |     N |   WR% | TierSlip R | Tier DD | Tier Cal | Tier Sh |       H1 / H2 |       Bybit `1x` R / DD / Cal / Sh |
| :--------------------------------------- | ------: | ----: | ----: | ---------: | ------: | -------: | ------: | ------------: | ---------------------------------: |
| `Pure T20Vol Sw >= 18%` (no Top-3)       |     4.6 | 1,181 | 42.8% |    +293.8R |   21.8R |     3.86 |    2.43 | `+146 / +164` |     `+300.5R / 23.5 / 3.68 / 2.64` |
| `Pure T20Vol Sw >= 25%` (no Top-3)       |     2.9 |   832 | 42.8% |    +203.8R |   15.3R |     3.36 |    2.08 |  `+73 / +141` |     `+208.1R / 15.0 / 3.51 / 2.30` |
| `Pool Sw >= 18%` (`Top5 ∪ T20Vol`, min0) |     6.4 | 1,408 | 42.2% |    +322.5R |   27.4R |     3.48 |    2.44 | `+175 / +172` |     `+351.3R / 20.9 / 5.09 / 2.92` |
| `Pool Sw >= 25%` (`Top5 ∪ T20Vol`, min0) |     4.3 | 1,007 | 42.0% |    +224.4R |   21.7R |     2.70 |    2.08 |  `+86 / +156` |     `+238.6R / 19.7 / 3.23 / 2.44` |
| `Union Sw >= 2.0x Med` (min0, relative)  |     6.3 | 1,592 | 42.1% |    +356.8R |   24.4R |     4.39 |    2.55 | `+192 / +199` | **`+406.9R / 19.3 / 6.80 / 3.15`** |
| `Union Sw >= 2.5x Med` (min0, relative)  |     4.7 | 1,262 | 42.3% |    +291.9R |   19.4R |     4.06 |    2.40 | `+139 / +177` |     `+315.7R / 16.1 / 5.50 / 2.85` |
| `Top5 Sw >= 3.5x Med` (min1, relative)   |     2.5 |   720 | 45.4% |    +237.0R |   15.7R |     3.94 |    2.60 | `+135 / +115` |     `+226.2R / 11.4 / 5.05 / 2.76` |
| `T3 + T20Vol >= 2.5x Med` (hybrid rel.)  |     4.7 | 1,317 | 42.9% |    +326.3R |   18.5R |     5.07 |    2.58 | `+159 / +193` |     `+317.3R / 15.4 / 5.84 / 2.79` |

**Takeaway:** Hard fixed `%` thresholds cannot replace `Top-3` (they starve calm 2022–2024 markets at high thresholds and blow out drawdown at low thresholds). Relative thresholds (`>= 2.0x` daily median swing) solve calm-year starvation and excel on Bybit (`3.15 Sh`), but still suffer `24.4R` Binance DD and lower Binance TierSlip Sharpe (`2.55`) than keeping `Top-3` as the anchor.

---

## 4. `cap3s` vs. `cap4s`, Post-Fee Stress, MTM Crash Risk & Risk-Matched Scaling

### 4.1 Full Cost & Hourly MTM Comparison

| Strategy + Cap                 |     N |  WR% (Bin / Byb)  |      `1x` R | **TierSlip R** |      `2x` R |      `3x` R |   TierSlip DD / Cal / Sh    |      MtmDD / W24h / W7d      |    Bybit `1x` (`3x`) / Cal / Sh     | 2026 Fund / Short% |
| :----------------------------- | ----: | :---------------: | ----------: | -------------: | ----------: | ----------: | :-------------------------: | :--------------------------: | :---------------------------------: | :----------------: |
| **PROD Top-3 `cap3s`**         |   903 | **45.1% / 45.0%** |     +301.4R |        +282.2R |     +285.1R |     +268.9R | **15.0R** / 5.14 / **2.69** | 15.7R / **-4.72R** / -8.43R  |   +256.2R (+228.6R) / 5.14 / 2.70   |   -0.0391R / 73%   |
| PROD Top-3 `cap4s`             |   953 |   44.9% / 44.7%   |     +312.9R |        +292.5R |     +295.5R |     +278.2R |   16.0R / 5.08 / **2.71**   |  14.7R / `-6.36R` / -8.43R   |   +256.7R (+228.2R) / 4.86 / 2.67   |   -0.0372R / 74%   |
| **`T3 + T20Vol >= 25% cap3s`** | 1,236 | **43.3% / 44.2%** |     +343.6R |        +319.9R |     +322.4R |     +301.3R |     16.4R / 5.53 / 2.65     | 18.3R / **-5.13R** / -10.05R | +317.4R (+281.8R) / 5.87 / **2.88** | **-0.0273R / 59%** |
| **`T3 + T20Vol >= 25% cap4s`** | 1,343 |   43.1% / 44.0%   |     +364.0R |        +338.0R |     +340.9R |     +317.8R |   16.4R / **6.03** / 2.64   |  16.3R / `-7.32R` / -10.05R  | +331.6R (+293.8R) / **6.78** / 2.84 | **-0.0260R / 63%** |
| `T3 + 5 Top20Vol cap3s`        | 1,879 |   41.3% / 42.1%   |     +413.0R |        +372.8R |     +374.8R |     +336.6R |     20.6R / 5.49 / 2.38     |  22.1R / `-6.26R` / -13.19R  |   +409.9R (+340.4R) / 6.47 / 2.77   |   -0.0239R / 57%   |
| `T3 + 5 Top20Vol cap4s`        | 2,164 |   41.5% / 41.9%   | **+482.3R** |    **+435.6R** | **+437.7R** | **+393.2R** |     25.2R / 5.63 / 2.46     |  23.0R / `-7.43R` / -13.06R  |   +455.5R (+373.5R) / 6.75 / 2.72   |   -0.0297R / 61%   |

**10,000-Trial Paired 7-Day Block Bootstrap (`cap4s` vs `cap3s`):**

- `PROD Top-3`: Binance `P(Sh>) = 63.1%`, `P(NetR>) = 83.9%` | Bybit `P(Sh>) = 30.9%`, `P(NetR>) = 51.5%`
- `T3 + T20Vol >= 25%`: Binance `P(Sh>) = 48.5%`, `P(NetR>) = 89.5%` | Bybit `P(Sh>) = 36.2%`, `P(NetR>) = 87.2%`
- `T3 + 5 Top20Vol`: Binance `P(Sh>) = 73.6%`, `P(NetR>) = 99.5%` | Bybit `P(Sh>) = 34.4%`, `P(NetR>) = 97.4%`

### 4.2 Equal-Risk Scaling Check (`PROD Top-3 cap3s` Scaled to Match Challenger Risk, Tiered Slippage)

| Match Target                                | Scale on `PROD Top-3` | Scaled `PROD` TierSlip R | Challenger TierSlip R | Flat DD (`PROD` vs Ch) | Worst 24h MTM (`PROD` vs Ch) |
| :------------------------------------------ | :-------------------: | -----------------------: | --------------------: | :--------------------: | :--------------------------: |
| `T3 + 5 Top20Vol cap4s` (by TierSlip DD)    |        `1.68x`        |            **`+474.1R`** |             `+435.6R` |     `25.2R` (tie)      |     `-7.93R` vs `-7.43R`     |
| `T3 + 5 Top20Vol cap4s` (by Worst 24h MTM)  |        `1.57x`        |            **`+444.2R`** |             `+435.6R` | **`23.6R`** vs `25.2R` |        `-7.43R` (tie)        |
| `T3 + 5 Top20Vol cap3s` (by TierSlip DD)    |        `1.37x`        |            **`+387.6R`** |             `+372.8R` |     `20.6R` (tie)      |     `-6.48R` vs `-6.26R`     |
| `T3 + T20Vol >= 25% cap3s` (by TierSlip DD) |        `1.09x`        |                `+308.5R` |         **`+319.9R`** |     `16.4R` (tie)      |     `-5.16R` vs `-5.13R`     |
| `T3 + T20Vol >= 25% cap4s` (by TierSlip DD) |        `1.09x`        |                `+308.5R` |         **`+338.0R`** |     `16.4R` (tie)      |   **`-5.16R`** vs `-7.32R`   |

---

## 5. Next-Cycle Action Items (Post-`N = 250` Audit Only)

- **Promote to Brkt4 pre-registered candidate pool:** `T3 Swing + Top20Vol (Swing >= 25%)` on `cap3s` (`3L+3S`), evaluated alongside `USDOI_12h >= -5%` and `R12h–R18h` from [08a-brkt3-adversarial-forensics.md](08a-brkt3-adversarial-forensics.md).
- **Do not pursue:** Fixed `Top-4 / Top-5` small-cap expansion, `T3 + 5 Top20Vol` (dominated by scaled `Top-3` and `>= 25%` after tiered slippage), proportional-to-listings `Top-N`, idle-slot expansion, calm/wild `Top-N` switches, or `cap4s` on `Top-3`.
