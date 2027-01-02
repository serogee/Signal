# Brkt3 Stops, Spikes, Minimal Ablations, Breakeven & Wide-TP Audit

> **Dates:** `2026-12-29` to `2026-12-30`
> **Window:** `2022-01-01` through `2026-12-20 UTC` (`cap3s` = `3L+3S` default unless noted, Binance & Blind Bybit-Native / Bybit-Exec, `12/20 bps` baseline costs + exact settled funding, plus `30–100 bps/leg` slippage stress).
> **Status:** Comprehensive structural and execution ablation archive (validated keeping fixed `3× ATR` SL capped at `12%`, zero BE/trailing stops, `Prod Brkt3` under realistic slippage, and adding `2.25R / 2.5R / 3.0R` as tracked R:R presets).

---

## Executive Verdict

1. **Local high/low stops, trailing stops, and `30d/90d` level rules (`31` variants): `0 / 31` beat fixed `3× ATR / 2R`** (`P(DaySh > Base) < 40%` on every variant across Binance and Bybit-Exec). Immediate 1h pivot trailing wiped `61%` of profit (`+298.3R -> +117.5R`).
2. **Fast spikes & bar-boundary gaps (`903` trades):** Only `1 / 903` bar opens gapped past `maxDrift` (`p99 = 0.189%`). Ultra-fast `<= 1h` resolutions are net negative (`14W / 39L`, `-11.82R`), while calm final-15m bars (`0–3%`) delivered the highest expectancy (`47.0%` WR, `+0.387R`).
3. **Dropping `Taker52` & `Alt14` + DD reality check:** Core edge survives strongly without both (`+307.2R`, `DaySh 2.55` Binance; `+266.3R`, `DaySh 2.40` Bybit-Exec), and a `2,000`-trial random-drop control + `14d` block bootstrap shows `~70%` of the `14.5R vs 19.1R` DD gap is simply taking fewer trades (`Taker52` DD protection is a `55.5%` coin flip; `Alt14` is `76.4%`, driven largely by `2024 Q1`). Neither filter is toxic; keep frozen during the forward audit.
4. **Filter-spaghetti OLS & minimal `A1–A8` ladder:** Multivariate OLS across ~`8,000` raw `R24` breakouts per exchange confirms **`R24` + `retailTrapped`** (`t = +3.97` Binance, `+4.20` Bybit) as the universal core, plus **`BTC7 < -5%` on shorts only**. Minimal `A6` (`R24 + RT + V50 + BTC7sh`) beats `Brkt3` on blind Bybit-Native (`+351.9R / Sh 2.59` vs `+202.5R / Sh 2.30`) and stays `50/50` Long/Short (cutting 2026 funding drag `4.5×`), **but** at realistic `50 bps/leg` slippage on Binance, `Prod Brkt3` (`+231.2R / Sh 2.21`) decisively beats `A6` (`+195.5R / Sh 1.30`) because `A6`'s extra `1,283` Binance trades drop to `+0.024R/trade`.
5. **Breakeven stops (`17` rules 5y, `20` rules `2025–2026`):** Every practical rule loses `-23R` to `-188R` because `2:1` R:R requires saving `> 2.0` losers per killed winner, while volatile alts yield only `0.94–1.35:1`. `20 / 20` rules worsened Bybit and `A6` drawdowns in `2025–2026`.
6. **Tighter SL vs. Wider TP (`12%` cap):** Lowering SL to chase `3:1–5:1` R:R is a trap (doubles friction in R-terms and blows DD to `31–33R` at `30 bps` slip). Keeping SL at `3× ATR (12%)` and widening TP to **`2.25R–2.50R` (`27%–30%`)** sits on a broad, slippage-resistant cross-venue plateau (`p < 10^-7` vs zero; statistically indistinguishable from `2.0R` at `p = 0.19–0.53`).

---

## 1. Local High/Low Stops, Trailing Stops & `30d/90d` Level Rules (`31` Variants)

Strict causal pivots confirmed prior to entry/update, `cap3s`, `12/20 bps` + real funding. Parity check (`cap5`): `962 / 44.5% / +303.62R / 15.47R DD / 2.83 Sh`. Baseline `BASE_cap3s_3_2`: **`903` trades, `45.0%` WR, `+298.33R`, `14.46R` DD, `CCal 5.80`, `DaySh 2.86`**.

### 1.1 Binance Results (`cap3s`)

| Group / Variant                          |     `N` |       WR% |        NetR |      FlDD |     CCal |       Sh | `P(Sh > Base)` |
| ---------------------------------------- | ------: | --------: | ----------: | --------: | -------: | -------: | -------------: |
| **`BASE_cap3s_3_2`** (`3× ATR`, `2–12%`) | **903** | **45.0%** | **+298.33** | **14.46** | **5.80** | **2.86** |              — |
| `A1_SL_R12_RAW` (12h low/high)           |     865 |     45.1% |     +290.78 |     14.48 |     5.60 |     2.78 |          34.7% |
| `A2_SL_R12_BUF025` (+0.25 ATR)           |     852 |     44.7% |     +277.14 |     13.43 |     5.64 |     2.68 |          18.7% |
| `A3_SL_R24_BUF025` (+0.25 ATR)           |     814 |     44.1% |     +252.30 |     14.17 |     4.72 |     2.51 |           8.2% |
| `A4_SL_PIV1H_L2_BUF025` (1h pivot)       |     887 |     44.0% |     +267.66 |     16.53 |     4.44 |     2.56 |          10.0% |
| `A6_SL_MIN_ATR_PIV1H` (tighten only)     |     922 |     44.6% |     +293.12 |     16.53 |     4.98 |     2.79 |          31.9% |
| `A7_SL_MAX_ATR_PIV1H` (widen only)       |     866 |     44.3% |     +271.86 |     14.46 |     5.13 |     2.63 |          10.6% |
| `A8_SL_PIV4H_L1_BUF025` (4h pivot)       |     823 |     43.9% |     +248.62 |     14.19 |     4.62 |     2.51 |           6.9% |
| `B1_TRAIL_1H_PIV2_NOW`                   |     990 |     41.2% |     +117.53 |     17.03 |     1.59 |     1.55 |           0.0% |
| `B2_TRAIL_1H_PIV2_1R`                    |     952 |     50.1% |     +221.69 |     14.52 |     3.90 |     2.40 |           2.4% |
| `B3_TRAIL_1H_PIV2_15R`                   |     925 |     46.7% |     +272.92 |     14.46 |     5.16 |     2.73 |          16.5% |
| `B5_TRAIL_1H_PIV2_1R_NOTP`               |     849 |     48.6% |     +202.33 |     20.25 |     2.52 |     1.71 |           0.0% |
| `B11_TRAIL_4H_PIV1_1R_TP3`               |     876 |     47.4% |     +296.72 |     14.79 |     5.57 |     2.70 |          28.1% |
| `B12_BE_ONLY_1R`                         |     933 |     39.9% |     +236.77 |     14.38 |     4.29 |     2.45 |           1.1% |
| `B13_BE_ONLY_15R`                        |     913 |     43.9% |     +282.87 |     14.46 |     5.41 |     2.76 |          15.5% |
| `B14_PARTIAL50_BE_1R_TP2`                |     942 |     57.5% |     +200.33 |     12.96 |     3.91 |     2.51 |           7.1% |
| _Control:_ `CTRL_FIXED_TP3R` (no trail)  |     776 |     36.0% |     +326.13 |     16.42 |     5.67 |     2.53 |          14.6% |

- **`30d / 90d` level rules (`C1–C8`):** All degraded `NetR` (`-8R` to `-213R`) and Sharpe (`1.34–2.79`). Diagnostic note: `C7_ONLY_SWEEP30D_SHORT` (all LONGs + SHORTs targeting through `low30`) averaged `+0.378R/tr` (`PF 1.70`, `9.09R` DD) — proving `low30` is a favorable magnet, not an obstacle to avoid — but discarded too many profitable non-sweep shorts (`-119R`, `Sh 2.36`).
- **Bybit-Exec confirmation (`BYB_BASE`: `766 / 45.0% / +256.12R / 13.16R DD / CCal 5.14 / Sh 2.71`):** `B13_BE_ONLY_15R` `+248.93R / 12.18R DD / Sh 2.69` (`P = 39.1%`), `B3_TRAIL_1H_PIV2_15R` `+243.69R / Sh 2.68` (`P = 36.8%`), `A6` `+244.07R / Sh 2.59` (`P = 16.2%`). None beat fixed brackets.

---

## 2. Fast Spikes & Bar-Boundary Gap Audit (`N = 903` Trades)

- **`:00:00` bar-boundary gap (`|open[t+1] - close[t]| / close[t]`):** Median `0.012%`, `p95` `0.089%`, `p99` `0.189%`, max `1.299%`. Only `1 / 903` exceeded `maxDrift` (`LINAUSDT SHORT 2025-03-22`, `1.30%` gap, `-1.02R` loser).
- **Fast resolutions:** `hold <= 1h`: `53 / 903` (`5.9%`) -> `14` TPs (`+27.86R`) vs `39` SLs (`-39.68R`), net **`-11.82R`**. First `15m` (`N = 900`): `15` (`1.7%`) -> `6` TP rockets (all in `2025–2026`, all `12%`-capped with `25%–91%` 15m ranges) vs `9` SLs (`-9.15R`).
- **Final `15m` bar range before entry (`N = 899`):** `0–3%` calm (`500` tr, `47.0%` WR, `+0.387R`, `+193.66R`); `3–6%` (`206` tr, `42.2%`, `+0.235R`); `6–10%` (`115` tr, `43.5%`, `+0.318R`); `10%+` spike (`78` tr, `43.6%`, `+0.306R`, `+23.86R`).

---

## 3. Dropping `Taker52` & `Alt14` + Drawdown Reality Check

### 3.1 Four-Way Ablation (`cap3s`)

| Config (Binance / Bybit-Exec `cap3s`) | `N` (Bin / Byb) |       WR%       | NetR (Bin / Byb)  | FlDD (Bin / Byb) | CCal (Bin / Byb) | Sh (Bin / Byb) | `P(Sh > Base)`  |
| ------------------------------------- | :-------------: | :-------------: | :---------------: | :--------------: | :--------------: | :------------: | :-------------: |
| **Brkt3 (both ON)**                   |   `903 / 766`   | `45.0% / 45.0%` | `+298.3 / +256.1` |  `14.5 / 13.2`   |  `5.80 / 5.14`   | `2.86 / 2.71`  |        —        |
| Drop `Taker52` only                   |  `1,067 / 917`  | `43.3% / 43.2%` | `+306.1 / +259.5` |  `17.3 / 16.1`   |  `5.01 / 4.34`   | `2.76 / 2.56`  | `29.5% / 20.7%` |
| Drop `Alt14` only                     |  `1,091 / 921`  | `43.4% / 43.4%` | `+310.2 / +267.0` |  `20.2 / 18.2`   |  `4.45 / 3.99`   | `2.70 / 2.55`  | `23.3% / 20.8%` |
| **Drop BOTH**                         | `1,273 / 1,088` | `41.7% / 41.8%` | `+307.2 / +266.3` |  `19.1 / 20.1`   |  `4.54 / 3.60`   | `2.55 / 2.40`  | `12.6% / 12.6%` |

_(On `cap5`: Binance Brkt3 `+303.6R / 15.5R DD / Sh 2.83` -> Drop BOTH `+325.1R / 21.2R DD / Sh 2.45`; Bybit-Exec `+249.7R / 14.1R DD / Sh 2.60` -> Drop BOTH `+268.3R / 22.1R DD / Sh 2.25`. Rejected-only pools remained mildly positive: `Taker52`-only `+0.161R/tr` [`H1 +0.263 / H2 +0.075`]; `Alt14`-only `+0.237R/tr` [`H1 +0.252 / H2 +0.225`].)_

### 3.2 Drawdown Reality Check (Random-Drop `2,000` Trials & `14d` Block Bootstrap `3,000` Trials, Binance `cap3s`)

| Comparison    | Unfiltered DD | Random-Drop Median DD (`[p10, p90]`) | Actual Brkt3 DD | `P(Rand >= Act)` | `14d` Boot `P(Brkt3 DD < Abl)` |
| ------------- | ------------: | :----------------------------------: | --------------: | ---------------: | -----------------------------: |
| `Taker52`     |        17.33R |       `15.34R` `[13.2, 18.3]`        |          14.46R |          `66.8%` |        **`55.5%`** (coin flip) |
| `Alt14`       |        20.15R |       `17.29R` `[14.2, 21.1]`        |          14.46R |          `87.1%` |  **`76.4%`** (`2024 Q1`-heavy) |
| Both combined |        19.08R |       `15.83R` `[12.5, 20.7]`        |          14.46R |          `66.6%` |  **`77.8%`** (`cap5`: `87.1%`) |

- `3.25R` of the `4.62R` combined DD gap (`~70%`) comes simply from taking `370` fewer trades. `Alt14`'s DD gain stemmed primarily from one episode (`2024-01-06..2024-03-09`, saving `~6R`; in `2023` it worsened DD from `11.1R -> 14.5R`). Bootstrap `p90` DD is `21.8R` even with both filters ON.

---

## 4. Filter-Spaghetti OLS & Minimal `A1–A8` Ablation Ladder

### 4.1 Simultaneous Multivariate OLS on Raw `R24` Breakouts (`cap0`, Heteroskedasticity-Robust SEs)

Across `7,951` Binance and `8,038` Bybit raw `R24` breakouts (zero slot-cap confounding):

| Filter / Check           | Binance Coef (`t`) | Bin `H1 -> H2`  |   Bybit Coef (`t`) |  Byb `H1 -> H2`  | Assessment                          |
| ------------------------ | -----------------: | :-------------: | -----------------: | :--------------: | ----------------------------------- |
| **`retailTrapped`**      | **+0.148 (+3.97)** | `+0.24 / +0.10` | **+0.146 (+4.20)** | `+0.23 / +0.12`  | Core cross-venue signal             |
| `oi12_ok` (`CTOI12M5`)   |     +0.106 (+2.98) | `+0.05 / +0.15` |     +0.084 (+2.40) | `-0.003 / +0.16` | H2-heavy + 12h lookback peak        |
| `taker_ok` (`Taker52`)   |     +0.111 (+3.00) | `+0.13 / +0.10` |    _(unavailable)_ |        —         | Redundant once Rule C + OI12 active |
| `btc7_ok` (`>= -5%`)     |     +0.048 (+1.16) | `+0.16 / -0.01` |     +0.140 (+3.36) | `+0.42 / -0.05`  | Strong on shorts only; hurts longs  |
| `vol50_ok` (`>= $50M`)   |     -0.066 (-0.75) | `+0.19 / -0.13` |     +0.117 (+2.77) | `+0.09 / +0.15`  | Venue-dependent                     |
| `high_liq` (`>= $100M`)  |     +0.135 (+2.62) | `+0.07 / +0.15` |     -0.036 (-0.88) | `-0.06 / -0.02`  | Swaps sign across venues            |
| `sl_uncapped` (`< 12%`)  |     +0.056 (+1.70) | `-0.04 / +0.05` |     +0.054 (+1.61) | `+0.01 / +0.01`  | Weak & saturating in `2025–2026`    |
| `decisive` (`> 0.5 ATR`) |     -0.021 (-0.61) | `-0.16 / +0.06` |     +0.061 (+1.76) | `-0.002 / +0.08` | Sign-flipping noise                 |
| `is_short` (+1 free pt)  |     -0.028 (-0.75) | `-0.09 / +0.02` |     -0.039 (-1.09) | `+0.04 / -0.09`  | Legacy skew bias                    |
| `alt14_ok` (`±10%`)      |     -0.030 (-0.71) | `-0.05 / -0.01` |     -0.053 (-1.26) | `-0.02 / -0.07`  | Negative both halves on both venues |

- **Why `BTC7 < -5%` works on shorts only (`R24 + RT`, `cap0`):** Blocked **SHORTs** lost `-0.015R` (`-11.6R`, `N=781`) on Binance and `-0.118R` (`-84.2R`, `N=711`) on Bybit, whereas blocked **LONGs** earned `+0.247R` (`+62.2R`, `N=252`) on Binance and `+0.199R` (`+43.6R`, `N=219`) on Bybit.

### 4.2 Minimal `A1–A8` Ladder vs. Live `Prod Brkt3` (`cap3s` = `3L+3S`, `12/20 bps` + Real Funding)

| Strategy (`cap3s`)            |  Bin `N` / WR% / DayWR  |   Bin NetR (`AvgR`) |  Bin FDD / Cal / Sh  |  Bin GrMo (`WMo`) / UW  | Byb-Nat `N` / WR% |   Byb-Nat NetR / FDD / Cal / Sh   | Byb NonOv AvgR |
| ----------------------------- | :---------------------: | ------------------: | :------------------: | :---------------------: | :---------------: | :-------------------------------: | -------------: |
| **LIVE: Prod Brkt3**          |  `904 / 45.0% / 49.9%`  |     +300.4 (+0.332) | `14.5 / 5.85 / 2.86` | `46/60 (-6.3R) / 156d`  |  `670* / 44.3%`   |   `+202.5 / 10.9 / 4.61 / 2.30`   |        +0.169R |
| Brkt3 minus `Taker52`         | `1,066 / 43.2% / 48.7%` |     +304.0 (+0.285) | `17.3 / 4.97 / 2.75` |  `49/60 (-8.3R) / 95d`  |         —         |                 —                 |              — |
| `A1: R24 + RT` only           | `2,163 / 38.6% / 43.4%` |     +322.0 (+0.149) | `20.2 / 4.49 / 2.02` | `43/60 (-13.9R) / 119d` |  `2,120 / 38.8%`  |   `+330.8 / 28.0 / 3.41 / 2.02`   |        +0.112R |
| `A3: R24 + RT + BTC7(sh)`     | `1,961 / 39.3% / 44.3%` |     +335.0 (+0.171) | `21.5 / 4.48 / 2.20` | `46/60 (-15.1R) / 119d` |  `1,929 / 39.9%`  |   `+367.0 / 24.2 / 4.65 / 2.35`   |        +0.158R |
| **`A6: R24+RT+V50+BTC7(sh)`** | `1,901 / 39.6% / 44.5%` | **+336.8** (+0.177) | `21.5 / 4.52 / 2.24` | `46/60 (-15.1R) / 97d`  |  `1,431 / 41.7%`  | **`+351.9 / 14.9 / 6.92 / 2.59`** |    **+0.198R** |
| **`A8: A6 + OI12`**           | `1,589 / 40.6% / 46.0%` |     +336.2 (+0.212) | `15.7 / 6.08 / 2.53` |  `45/60 (-8.2R) / 98d`  |  `1,198 / 41.7%`  |   `+294.4 / 18.1 / 4.55 / 2.49`   |        +0.193R |
| Old Brkt2 (`PD+Mac+RC+V50`)   |  `988 / 42.6% / 47.8%`  |     +258.2 (+0.261) | `21.5 / 3.29 / 2.31` | `44/60 (-13.5R) / 165d` |   `604 / 46.0%`   |   `+221.5 / 11.8 / 4.77 / 2.51`   |        +0.331R |

_\*Bybit-Native has no `Taker52` column. Every variant in `A1–A8` achieved `10/10` green half-years and `5/5` green years on both Binance and Bybit-Native. Removing `Rule C` keeps `A6` at `51%` LONG (`+20.3R` 5y net funding; `-0.0080R/tr` in 2026 vs Prod Brkt3's `-0.0365R/tr`)._

- **`OI12` sensitivity on `A6`:** On Bybit-Native, `OFF` (`A6`: `+351.9R / 14.9R DD / Sh 2.59`) beats every `>= -5%` OI lookback (`6h` `+318.7R`, `12h` `+294.4R`, `18h` `+265.3R`, `24h` `+275.1R`). On Binance, `12h >= -5%` sits on a narrow island (`-2%` blows DD to `27.8R`; `-10%` gives `+362.3R / 16.3R DD / Sh 2.48` Bin and `+334.8R / Sh 2.68` Byb).

---

## 5. Slippage Stress Ladder (`5` to `100 bps/leg`): Why `Prod Brkt3` Wins Live on Binance

| Slippage / Market Leg (RT TP / SL incl. Fees) |   WR% | BE @ `10%` SL |       NetR (`AvgR`) |    FlatDD |     Cal / Sh      |  Green HY   | Green Mo (`WMo`) |
| --------------------------------------------- | ----: | ------------: | ------------------: | --------: | :---------------: | :---------: | :--------------: |
| `5 bps` (`12 / 20 bps` — backtest)            | 45.0% |         33.9% |     +300.4 (+0.332) |     14.5R |   `5.85 / 2.86`   |   `10/10`   | `46/60 (-6.3R)`  |
| `10 bps` (`17 / 30 bps` — Demo Bot)           | 45.0% |         34.2% |     +292.7 (+0.324) |     14.6R |   `5.54 / 2.79`   |   `10/10`   | `46/60 (-6.4R)`  |
| `25 bps` (`32 / 60 bps` — typical live FOK)   | 45.0% |         35.0% |     +269.6 (+0.298) |     15.5R |   `4.68 / 2.57`   |   `10/10`   | `45/60 (-6.8R)`  |
| **`50 bps` (`57 / 110 bps` — `10×` slip)**    | 45.0% |         36.4% | **+231.2 (+0.256)** | **17.1R** | **`3.51 / 2.21`** | **`10/10`** | `43/60 (-7.4R)`  |
| `75 bps` (`82 / 160 bps`)                     | 45.0% |         37.7% |     +192.8 (+0.213) |     18.6R |   `2.56 / 1.84`   |   `10/10`   | `42/60 (-8.1R)`  |
| `100 bps` (`107 / 210 bps` — full FOK cap)    | 45.0% |         39.0% |     +154.4 (+0.171) |     20.5R |   `1.78 / 1.47`   |   `10/10`   | `40/60 (-8.7R)`  |

- **At `50 bps/leg`, higher `AvgR` wins on Binance:** `Prod Brkt3` (`+231.2R`, `-69.1R` drag, `17.1R` DD, `Sh 2.21`, `10/10` HY) beats `A8` (`+218.4R`, `-117.8R` drag, `Sh 1.64`) and `A6` (`+195.5R`, `-141.3R` drag, `25.8R` DD, `Sh 1.30`), because the `1,283` extra Binance `A6`-only trades drop to `+0.024R/trade`. On Bybit-Native at `50 bps/leg`, `A6` (`+253.2R / 16.9R DD / Sh 1.87`) still edges `Brkt3` (`+155.3R / 12.3R DD / Sh 1.77`).
- **Live statistical power (`Brkt3` vs `A6`, daily `r = 0.611`, trade `std ≈ 1.50R`):** First practical decision gate is `~250` active trades + `~350` rejects (`~16–18` months, `SE = 0.122R`); formal `80%` two-sided power requires `~540` active trades (`~3` yrs) at `0.23R` lift or `~1,280` (`~7` yrs) at `0.15R` lift.

---

## 6. Causal Breakeven Stop Audit (Full 5y `17` Rules & `2025–2026` `20` Rules)

Armed on closed 1h bar -> active next bar (`cap3s`). Because `2:1` R:R costs `-2R` per killed winner and saves `+1R` per avoided stop, any BE stop needs **`> 2.0` losers saved per winner killed** just to break even:

| Breakeven Rule (`Prod Brkt3 cap3s`) |   5y Bin NetR (`FDD / Sh`)   | 5y `W->BE / L->BE` (Ratio) |   5y Byb NetR (`FDD / Sh`)   | `25–26` Bin NetR (`FDD`) | `25–26` Byb NetR (`FDD`) |
| ----------------------------------- | :--------------------------: | :------------------------: | :--------------------------: | :----------------------: | :----------------------: |
| **BASELINE (no BE stop)**           | **`+300.4` (`14.5 / 2.86`)** |             —              | **`+202.5` (`10.9 / 2.30`)** |  **`+124.4` (`11.4`)**   |   **`+81.9` (`9.7`)**    |
| Green `3h` consec -> BE             |   `+112.3` (`16.2 / 1.51`)   |    `211 / 227` (`1.08`)    |   `+91.4` (`13.5 / 1.41`)    |     `+67.1` (`16.2`)     |     `+36.5` (`13.5`)     |
| Green `6h` consec -> BE             |   `+170.3` (`13.1 / 2.01`)   |    `156 / 170` (`1.09`)    |   `+121.4` (`12.7 / 1.70`)   |     `+94.7` (`7.4`)      |     `+54.8` (`12.7`)     |
| Green `12h` consec -> BE            |   `+196.6` (`13.1 / 2.17`)   |    `113 / 109` (`0.96`)    |   `+148.0` (`11.4 / 1.94`)   |     `+96.8` (`11.1`)     |     `+63.8` (`11.4`)     |
| Green `24h` consec -> BE            |   `+245.9` (`13.4 / 2.52`)   |     `67 / 74` (`1.10`)     |   `+186.8` (`11.3 / 2.31`)   |    `+111.4` (`11.5`)     |            —             |
| Green `48h` consec -> BE            |   `+277.1` (`16.4 / 2.72`)   |     `34 / 46` (`1.35`)     |   `+180.9` (`11.3 / 2.16`)   |    `+130.0` (`12.5`)*    |     `+78.5` (`11.3`)     |
| Hit `+0.5R` & green -> BE           |   `+122.2` (`10.6 / 1.57`)   |    `197 / 212` (`1.08`)    |   `+87.7` (`12.4 / 1.36`)    |     `+56.4` (`10.4`)     |     `+44.0` (`10.5`)     |
| Hit `+1.0R` & green -> BE           |   `+219.7` (`14.4 / 2.37`)   |    `95 / 112` (`1.18`)     |   `+144.8` (`12.8 / 1.87`)   |    `+100.5` (`10.2`)     |     `+61.6` (`12.8`)     |
| Hit `+1.5R` & green -> BE           |   `+261.3` (`15.4 / 2.64`)   |     `41 / 51` (`1.24`)     |   `+185.8` (`11.9 / 2.22`)   |     `+120.7` (`9.5`)     |     `+73.4` (`10.4`)     |

_\*`Green 48h` fired on only `16` trades (`4.5%`) in `25–26` Binance, worsened Binance `FDD` (`12.5R`), and failed on Bybit (`-3.4R`) and 5y overall. `20 / 20` rules worsened `FDD` on Bybit and `A6` in `2025–2026`._

---

## 7. Overwater/Underwater Duration & Open-Trade Excursion Anatomy (`cap3s`)

- **Equity-curve residency (`1,815` days, Binance / Bybit-Native):** Exact ATH (`0R` DD): `26.6%` / `30.4%`; Near-high (`< 3R` DD): **`65.1%` / `67.8%`**; Deep DD (`>= 5R`): `19.1%` / `14.0%`; Severe DD (`>= 10R`): `4.4%` / `0.2%`; Rolling 30d green: `80.7%` / `71.8%`; Rolling 90d green: `92.7%` / `89.3%`.
- **Typical vs max spell duration (Binance / Bybit-Native):** Strict underwater median `6d` (`3` tr) / `10d`, `p90` `36d` / `50d`, max **`156d` (`65` tr) / `115d` (`55` tr)**; Meaningful DD (`>= 3R`) median `20d` / `33d`; Deep DD (`>= 5R`) median `41d` / `58d`; Consecutive red months median `1` mo, max `3` mo (Bin) / `2` mo (Byb).
- **Random start-date probability of profit (Bin / Byb):** `7d`: `55% / 49%`; `30d`: `81% / 72%`; `90d`: `93% / 89%`; `180d`: `100.0% / 99.6%`. Worst start-date recovery above `0R`: `167d` (Bin) / `188d` (Byb).
- **5 longest Binance droughts:** `2025-09-24..2026-02-26` (`156d`, `-11.4R`), `2024-01-07..2024-04-12` (`97d`, `-14.2R`), `2023-06-12..2023-09-09` (`90d`, `-13.4R`), `2022-01-31..2022-04-24` (`84d`, `-7.3R`), `2024-10-25..2025-01-12` (`80d`, `-8.7R`).
- **Open-trade hourly path (`N = 904` Binance):** Median hold `20h` (`30h` winners vs `14h` losers; `p90` `133h`, max `1,849h`). **`64.9%` (`264/407`) of eventual winners go red first** (median `6h` total / `4h` continuous red, `p90` `24h` continuous, max `95h`), while **`65.4%` (`325/497`) of eventual losers go green first** (median `8h` total / `6h` continuous green, `p90` `59h`).

---

## 8. `12%` SL-Cap Saturation, Tighter SL Trap & `WideTP` (`2.0R–4.0R`) Significance

### 8.1 `rawSl = 3 × ATR(14) / close` Slope (All Using `12% SL / 24% TP` Cap)

Yearly `12%`-cap saturation climbed from `16.3%` (`2022`, med `rawSl 7.7%`) -> `26.6%` (`2023`) -> `36.9%` (`2024`) -> `73.4%` (`2025`, med `16.5%`) -> **`87.8%` (`2026`, med `24.0%`; Bybit `91.4%`, med `30.9%`)**. In `2025–2026`, `slUncapped` blocked `105 / 271` (`39%`) otherwise-valid LONGs vs only `68 / 674` (`10%`) SHORTs.

| `rawSl` (`12%` SL in ATR Terms)       | Bin Prod AvgR (`N`) | Byb-Nat AvgR (`N`) | Bin `A6` AvgR (`N`) | Med Hold | Stopped in 1st Hour |
| ------------------------------------- | ------------------: | -----------------: | ------------------: | -------: | ------------------: |
| `< 12%` (`3.0× ATR`, uncapped)        |   **+0.362R** (459) |  **+0.437R** (268) |       +0.183R (777) | `29–34h` |         `0.4%–1.2%` |
| `12–18%` (`2.0–3.0× ATR`, mild cap)   |   **+0.333R** (200) |  **+0.373R** (131) |   **+0.338R** (466) | `27–28h` |         `1.5%–2.4%` |
| `18–36%` (`1.0–2.0× ATR`, heavy cap)  |       +0.208R (183) |      +0.194R (186) |       +0.027R (510) |   `5–9h` |            `5%–16%` |
| `36–60%` (`0.6–1.0× ATR`)             |        +0.610R (42) |       +0.264R (37) |        +0.204R (94) |   `5–7h` |           `12%–15%` |
| `>= 60%` (`< 0.6× ATR` — noise floor) |        +0.186R (20) |   **-0.196R** (48) |        +0.067R (54) |   `1–2h` |       **`35%–42%`** |

### 8.2 Tighter SL Trap vs. `WideTP` (`30 bps/leg` Live Slippage & Cross-Exchange)

| Config (`SL / TP -> R:R`, Binance `30 bps` `cap3s`) |   `N` |   WR% |        NetR |    FlatDD |     Cal / Sh      |   Cost / tr | Bybit `5 bps` NetR (`FDD / Sh`) |
| --------------------------------------------------- | ----: | ----: | ----------: | --------: | :---------------: | ----------: | :-----------------------------: |
| **LIVE: `3×(12%) / 6×(24%)` `2.0R`**                |   904 | 45.0% |     +262.0R | **15.8R** |   `4.43 / 2.50`   |     -0.060R |    `+202.5R (10.9R / 2.30)`     |
| TightSL `2.5×(10%) / 6×(24%)` `2.4R`                |   929 | 40.5% |     +278.5R |     18.9R |   `4.03 / 2.38`   |     -0.075R |    `+186.9R (18.8R / 1.95)`     |
| TightSL `2.0×(8%) / 6×(24%)` `3.0R`                 |   962 | 34.7% |     +274.8R |     19.0R |   `3.78 / 2.06`   |     -0.097R |    `+210.4R (17.7R / 1.94)`     |
| TightSL `1.5×(6%) / 6×(24%)` `4.0R`                 |   996 | 27.8% |     +250.2R | **30.8R** |   `2.10 / 1.59`   | **-0.133R** |    `+191.9R (18.4R / 1.47)`     |
| TightSL `1.2×(4.8%) / 6×(24%)` `5.0R`               | 1,029 | 24.0% |     +271.6R | **33.0R** |   `2.13 / 1.51`   | **-0.167R** |                —                |
| **WideTP `3×(12%) / 2.25R (27%)`**                  |   877 | 42.9% | **+290.0R** |     16.4R | **`4.54 / 2.57`** |     -0.061R |    `+233.4R (13.5R / 2.44)`     |
| **WideTP `3×(12%) / 2.50R (30%)`**                  |   843 | 40.1% |     +287.0R |     17.8R |   `4.46 / 2.53`   |     -0.062R |    `+235.6R (13.2R / 2.39)`     |
| WideTP `3×(12%) / 2.75R (33%)`                      |     — |     — |     +269.5R |         — |    `— / 2.24`     |           — |      `+227.4R (— / 2.17)`       |
| **WideTP `3×(12%) / 3.00R (36%)`**                  |   778 | 36.0% | **+292.1R** |     17.8R |   `4.52 / 2.28`   |     -0.064R |  **`+255.3R (12.8R / 2.27)`**   |

- **Statistical significance (`cap3s`):** Every preset from `2.0R` through `3.0R` is overwhelmingly significant vs. zero (`t = +5.40` to `+6.03`, `p < 10^-7` on Binance `30 bps`; `t = +5.23` to `+5.87`, `p < 10^-6` on Bybit-Native). Against `2.0R`, **none of `2.25R / 2.35R / 2.50R / 3.00R` is statistically distinguishable** (Binance `30 bps` paired `p = 0.33 / 0.68 / 0.50 / 0.55`; Bybit `p = 0.19 / 0.15 / 0.31 / 0.22`), while `2.0R` significantly beats `1.00R` (`p = 0.0001`) and `1.25R` (`p = 0.0039`).
- **Bad months & droughts (`5 bps` / `30 bps` Binance; `5 bps` Bybit):** `2.0R` `14/60` (`16/60`) Bin, `21/60` Byb, `156d` max UW; `2.25R` `13/60` (`14/60`) Bin, `18/60` Byb, `117d` max UW; `2.5R` `14/60` (`16/60`) Bin, `15/60` Byb, `96d` max UW; `3.0R` `16/60` (`16/60`) Bin, `13/60` Byb, `p90` hold `238h` (~10d) with worst single short funding hit `-1.74R` Bin / `-4.47R` Byb.
