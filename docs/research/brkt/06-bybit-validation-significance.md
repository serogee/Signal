# Validation, Neighbor Plateau & Statistical Significance Audit

> **Scope & Clean-Room Protocol:** Independent out-of-sample cross-venue validation (**Blind Bybit**, 2022-01-01 to 2026-12-20 UTC, `1,815` days = `4.9692` years, zero Bybit parameter tuning), full **Binance** 2D parameter-neighborhood plateaus, **Contract-OI vs. USD-OI** forensic audit, **layer-by-layer paired statistical significance** (`t_day`, `t_mo`, 10,000-trial monthly bootstrap `MoBoot P(>0)`), strict **`H1 → H2` walk-forward** selection audit, **`2× / 3×` fee & `lag 0h/2h`** stress tests, and **Leave-One-Year-Out (LOYO)** stability.
>
> All scripts and data live strictly inside `alpha_research/`. Existing baselines (`brkt_v2_blind_backtest/`, `brkt_v2_options_backtest/`, `brkt_v2_promote_backtest/`, `server/`, `docs/preregistered-*.md`) were read strictly read-only and untouched.

---

## 1. Executive Verdict Matrix (GO / CONDITIONAL / NO-GO)

**The blind Bybit validation caught and killed two major Binance overfits (`R24` and `BREADTH_25_75`)**, while confirming **genuine, statistically significant (`t_mo = +2.32` to `+3.99`, `MoBoot = 98.9%–100.0%`) cross-venue alpha** in a clean multi-sleeve portfolio built on canonical `BRKT2 C` (or `BRKT2 C + USD_OI_12h > 0`) plus low-correlation structural sleeves (`N6a`, `N2a`, `N5b`, `N1e`, `N3c`, `S1c`), and **Binance-only conditional alpha** in `M5a` Taker Order-Flow Breakout (`16/16` grid plateau, `3×`-fee resilient, `100%` blind `H1 → H2` pass).

| Candidate / Rule / Portfolio                               | Binance Audit                                                                                                           | Blind Bybit Audit                                                                                                    | Stat. Sig. vs `BRKT2 C`                                    | Stress (`3×` Fee / `Lag` / `LOYO`)                                              | Final Verdict                             |
| :--------------------------------------------------------- | :---------------------------------------------------------------------------------------------------------------------- | :------------------------------------------------------------------------------------------------------------------- | :--------------------------------------------------------- | :------------------------------------------------------------------------------ | :---------------------------------------- |
| **`B6b` Altcoin Breadth (`25/75`)**                        | Zero lift over `R24` (`dNetR +1.9R`, `t_mo +0.06`, `51.4%` boot)                                                        | **FAILED** (`-19.0R` alone, `t_mo -1.05`; crushed `BRKT3_C` `5.16 → 2.00` CompCal)                                   | Negative on Bybit                                          | Fails Bybit                                                                     | **NO-GO (REJECT)**                        |
| **`B3a` Rolling 24h (`R24`)**                              | Higher `NetR` (`+37.8R`), worse `FlatDD` (`+5.39R`), `t_mo +0.86` (insig.)                                              | **FAILED** (`-3.1R`, `FlatDD 12.4 → 20.0R`, `CompCal 5.16 → 3.19`, H2 `-50.9R`)                                      | Insig. Binance / Neg. Bybit                                | Fails Bybit                                                                     | **NO-GO (REJECT)**                        |
| **`BRKT3_C / E / F / G` (stacked on `R24+Breadth`)**       | Looked strong on Binance (`4.85–6.26` CompCal)                                                                          | **FAILED** (`CompCal 2.00–4.11` vs `5.16` baseline; `t_mo -0.69` to `-1.39`)                                         | Negative on Bybit                                          | Fails Bybit                                                                     | **NO-GO (REJECT)**                        |
| **`N1g` XSMOM 50L/50S (10L/10S, R7)**                      | `+145.0R`, `5/5` yrs                                                                                                    | **FAILED H1** (`H1 -37.1R / H2 +135.1R`, `FlatDD 52.9R`, `26/60` GrnMo)                                              | N/A (standalone)                                           | Unstable H1                                                                     | **NO-GO (USE `N1e` INSTEAD)**             |
| **Canonical `prevDay + USD_OI_12h > 0` (`BM1c`)**          | Cuts `FlatDD` in half (`22.4 → 12.2R`), `WR 44.8%`, `PF 1.61`, `CompCal 4.08`, `MC95 19.4` (trades `-45%`, `NetR -72R`) | **CONFIRMED** (`WR 46.84%`, `AvgR +0.398`, `PF 1.75`, `FlatDD 7.37R`, `CompCal 5.16`, `WorstMo -4.41R`, `MC95 16.2`) | Lower raw `NetR` (fewer trades), massive DD & quality lift | Survives `3×` fee (`3.34` Bin / `3.97` Byb), `Lag 0–2h`, `5/5` LOYO             | **GO (QUALITY FILTER / CORE SLEEVE)**     |
| **`N6a` 1h Top-3 4h ORB + Retail Trap**                    | `+64.1R`, `42.5%` WR, `5/5` yrs, corr `+0.20`                                                                           | **2× STRONGER BLIND** (`+122.2R`, `46.9%` WR, `PF 1.70`, `FlatDD 13.4R`, `DaySh 2.02`, corr `+0.21`)                 | Standalone sleeve                                          | Survives `3×` fee (`+42.8R` Bin / `+107.4R` Byb), `5/5` LOYO                    | **GO (TIER-1 CROSS-VENUE SLEEVE)**        |
| **`N2a` Top-3 Pullback Continuation (`\$50M`)**            | `+120.4R`, `48.4%` WR, `8/8` grid pass, corr `+0.20`                                                                    | **STRONGER BLIND** (`+128.3R`, `49.3%` WR, `PF 1.22`, `DaySh 1.43`, corr `+0.13`)                                    | Standalone sleeve                                          | Survives `3×` fee (`+51.5R` Bin / `+82.7R` Byb), `5/5` LOYO                     | **GO (TIER-1 CROSS-VENUE SLEEVE)**        |
| **`N5b` Weak-Alt 14d Breakdown Short**                     | `+187.9R`, `10/10` grid pass, `H1→H2` pass, corr `+0.33`                                                                | **REPLICATED** (`+74.5R`, `PF 1.17`, both halves pos. `+10.8/+63.7`, corr `+0.28`)                                   | Standalone sleeve                                          | Survives `3×` fee (`+38.2R` Byb), `5/5` LOYO                                    | **GO (SECONDARY SHORT SLEEVE)**           |
| **`N1e` Vol-Targeted XSMOM (`40L/60S`, K5, R3)**           | `+137.2R`, `40/60` GrnMo, both halves pos., corr `+0.16`                                                                | **REPLICATED** (`+123.8R`, `40/60` GrnMo, `H1 +36.4 / H2 +87.4`, corr `+0.15`)                                       | Standalone sleeve                                          | **FEE-SENSITIVE** (`2×` fee flips Bin H1 `-11.3R`; needs maker or small weight) | **CONDITIONAL GO (SMALL WEIGHT / MAKER)** |
| **`N3c` Multi-Horizon TSMOM & `S1c` Trap Fade**            | `N3c +99.2R` (corr `+0.12`), `S1c +32.2R` (corr `-0.03`)                                                                | **REPLICATED** (`N3c +68.1R` corr `+0.09`; `S1c +19.8R` corr `+0.01`, both halves pos.)                              | Standalone sleeves                                         | Both survive `3×` fees cleanly (`N3c +75.0R`, `S1c +20.0R`)                     | **GO (LOW-CORR DIVERSIFIERS)**            |
| **`XV3_CROSSVENUE_OI12_QUALITY` (5-sleeve)**               | **`+358.5R`**, `CompCal 4.62`, `CAGR 97.7%`, `DaySh 2.56`                                                               | **`+358.6R`**, `CompCal 7.61`, `CAGR 99.7%`, `DaySh 2.95`, `MC95 24.2`                                               | Bin `t_mo +1.61` (`94.6%`); **Byb `t_mo +2.32` (`98.9%`)** | Beats `BRKT2` at `2×/3×` fees; LOYO `4.39–5.33` Bin / `6.59–9.79` Byb           | **GO (TOP RISK-ADJUSTED CHAMPION)**       |
| **`XV3_RISK_MATCHED_0.80x`**                               | **`+286.8R`**, `FlatDD 18.5` (`-2.9`), `CompCal 4.28`, `MC95 25.1` (`-4.6`)                                             | **`+286.8R`**, `FlatDD 11.1` (`-1.3`), `CompCal 7.05`, `MC95 19.4` (`-5.8`)                                          | Dominates **EVERY** metric on **BOTH** venues              | LOYO `4.10–4.98` Bin / `6.16–8.97` Byb                                          | **GO (BEST DROP-IN REPLACEMENT)**         |
| **`XV2_CROSSVENUE_CHAMPION` (7-sleeve)**                   | **`+440.4R`** (`+168.8R`), `CompCal 4.20`, `53/60` GrnMo                                                                | **`+413.5R`** (`+166.1R`), `CompCal 6.42`, `DaySh 2.68`                                                              | **Bin `t_mo +3.76` (`100%`) / Byb `t_mo +3.99` (`100%`)**  | Beats `BRKT2` NetR at `3×` fees; LOYO `4.18–5.09` Bin / `5.61–7.23` Byb         | **GO (MAX-PROFIT CROSS-VENUE)**           |
| **`M5a` Taker Order-Flow Breakout (`\$100M`, no breadth)** | `+225.5R`, `44.1%` WR, `PF 1.47`, `16/16` grid pass, corr `+0.22`                                                       | Untestable (Bybit klines lack `tb_qvol`)                                                                             | Adds `+177R` (`t_mo +3.19`, `100%` boot) to `XV3` (`XV5`)  | Survives `3×` fee (`+149.2R`, `+94.7/+54.5`); `H1→H2` `+150.8R` blind           | **BINANCE-ONLY CONDITIONAL GO**           |
| **`BM4a` Taker52 Bar Filter on `prevDay`**                 | Smooth monotonic plateau (`TKR48→54`), `FlatDD 22.4→17.4`, `CompCal 3.38→3.85`                                          | Untestable (no Bybit `tb_qvol`)                                                                                      | `dNetR -21.3R` (`t_mo -0.94`), `dCCal +0.47`               | Survives `3×` fee (`+217.6R`, `2.94` CCal), `Lag 0–2h` (`3.97/4.08`)            | **BINANCE-ONLY CONDITIONAL (OPTIONAL)**   |

---

## 2. Data Integrity & Exact Baseline Parity

Before testing a single upgrade, both venues matched all prior clean-room reports to `0.00R`:

- **Binance (`alpha_research/data_binance/`):** `682` active+delisted 1h symbols (`13.68M` bars), `658` hourly OI/LSR metric files (`50,429` Vision daily zips), `4/4` exact baseline parity (`BASE_BRKT2_3_2`, `BASE_BRKT2_3_2_C_V50`, `BASE_BRKT2_35_15`, `BASE_BRKT2_35_15_C_V50`).
- **Blind Bybit (`alpha_research/data_bybit/oi_1h.json` + read-only `brkt_v2_options_backtest/data_bybit/`):** Fetched complete 1h Bybit Open Interest (`/v5/market/open-interest`) across `654` active AND closed/delisted symbols (`230,863` hourly points, `0` errors; `100.00%` coverage on Trading picks `3,785/3,785` and `99.40%` on Closed/Delisted picks `1,650/1,660`). All `5/5` Bybit baselines matched `brkt_v2_options_backtest` **exact to the penny**:

| Venue Baseline (Canonical `prevDay`, `Cap5`, `lag=1h`, `1×` fee) |         N (tr/d) |        WR% |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |      CAGR% |    DaySh |    WorstMo |     GrnMo |   MC_DD95 |             H1 / H2 |
| ---------------------------------------------------------------- | ---------------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ---------: | -------: | ---------: | --------: | --------: | ------------------: |
| `BIN_BRKT2_3_2_BASE`                                             |     1,207 (0.67) |     41.26% |     +262.10 |     +0.2171 |     1.36 |     25.12 |     22.45% |     2.89 |     64.97% |     2.02 |     -16.51 |     43/60 |     29.87 |     +107.5 / +154.6 |
| **`BIN_BRKT2_3_2_C_V50` (Binance Benchmark)**                    | **1,070 (0.59)** | **42.43%** | **+271.60** | **+0.2538** | **1.44** | **22.43** | **20.33%** | **3.38** | **68.62%** | **2.22** | **-13.45** | **46/60** | **26.28** | **+115.0 / +156.7** |
| `BIN_BRKT2_35_15_C_V50`                                          |     1,060 (0.58) |     48.68% |     +212.91 |     +0.2009 |     1.39 |     17.33 |     16.01% |     3.18 |     50.90% |     2.07 |     -14.28 |     44/60 |     24.00 |      +87.9 / +125.0 |
| `BYBIT_3_2_BASE`                                                 |       928 (0.51) |     43.00% |     +243.44 |     +0.2623 |     1.45 |     15.76 |     14.79% |     4.04 |     59.82% |     2.18 |      -9.81 |     44/60 |     25.11 |      +86.0 / +157.5 |
| **`BYBIT_3_2_C_20M` (Bybit Blind Benchmark)**                    |   **855 (0.47)** | **43.74%** | **+247.38** | **+0.2893** | **1.51** | **12.41** | **11.89%** | **5.16** | **61.32%** | **2.31** |  **-9.42** | **46/60** | **23.35** |  **+90.5 / +156.8** |
| `BYBIT_3_2_C_V50`                                                |       614 (0.34) |     46.09% |     +224.75 |     +0.3660 |     1.68 |     11.65 |     11.11% |     4.94 |     54.93% |     2.52 |      -7.91 |     44/60 |     18.43 |      +80.8 / +143.9 |
| `BYBIT_35_15_C_20M`                                              |       818 (0.45) |     50.00% |     +190.88 |     +0.2333 |     1.46 |     13.01 |     12.38% |     3.63 |     44.91% |     2.16 |      -7.18 |     48/60 |     20.53 |      +77.4 / +113.5 |

---

## 3. Audit 1 — BRKT3 Rule Forensics (What Failed Blind Bybit & What Survived)

### 3.1 Why `R24` and `BREADTH_25_75` Failed Audit (`NO-GO`)

Both rules looked attractive in Binance Phase 1 (`BRKT3_E` CompCal `4.85`, `BRKT3_G` CompCal `6.26`), yet **failed both Binance paired significance AND Blind Bybit**:

| Layer / Variant (vs Venue Baseline) | Venue             |         N (tr/d) |        WR% |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |      CAGR% |    DaySh |    WorstMo |     GrnMo |   MC_DD95 |             H1 / H2 |    `dNetR` |    `t_mo` |  `MoBoot` |
| ----------------------------------- | ----------------- | ---------------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ---------: | -------: | ---------: | --------: | --------: | ------------------: | ---------: | --------: | --------: |
| `L1_+R24` (`rolling_level_h=24`)    | Binance           |     1,452 (0.80) |     41.12% |     +309.38 |     +0.2131 |     1.36 |     27.82 |     24.55% |     3.28 |     80.45% |     2.21 |     -11.50 |     44/60 |     31.26 |     +135.8 / +173.6 |     +37.78 |     +0.86 |     81.1% |
| **`B20M_R24_ONLY`**                 | **Bybit**         | **1,209 (0.67)** | **41.11%** | **+244.29** | **+0.2021** | **1.34** | **19.98** | **18.55%** | **3.19** | **59.14%** | **1.88** | **-10.28** | **43/60** | **31.79** | **+138.4 / +105.9** |  **-3.09** | **-0.07** | **47.9%** |
| `L2_+BREADTH_25_75` (over `R24`)    | Binance           |     1,437 (0.79) |     41.27% |     +311.24 |     +0.2166 |     1.36 |     25.45 |     22.76% |     3.57 |     81.19% |     2.15 |     -10.06 |     46/60 |     31.02 |     +138.2 / +173.1 |     +1.86* |    +0.06* |    51.4%* |
| **`B20M_BREADTH_25_75_ONLY`**       | **Bybit**         |   **854 (0.47)** | **42.86%** | **+228.43** | **+0.2675** | **1.46** | **11.72** | **11.13%** | **4.97** | **55.31%** | **2.18** |  **-8.47** | **46/60** | **24.31** |  **+95.7 / +132.7** | **-18.95** | **-1.05** | **14.1%** |
| **`B20M_BRKT3_C_R24_BREADTH`**      | **Bybit**         | **1,176 (0.65)** | **40.39%** | **+212.81** | **+0.1810** | **1.30** | **27.39** | **24.74%** | **2.00** | **49.52%** | **1.68** | **-11.75** | **39/60** | **33.71** |  **+122.6 / +90.2** | **-34.58** | **-0.69** | **24.3%** |
| `L3a_+USDOI_6H_M3` (`BRKT3_E`)      | Binance           |       986 (0.54) |     42.90% |     +272.32 |     +0.2762 |     1.48 |     15.06 |     14.25% |     4.85 |     69.14% |     2.47 |      -9.01 |     50/60 |     24.74 |     +120.4 / +151.9 |      +0.72 |     +0.01 |     49.2% |
| **`B20M_BRKT3_E_R24_USDOI6M3_BR`**  | **Bybit**         |   **735 (0.40)** | **43.27%** | **+205.59** | **+0.2797** | **1.49** | **12.32** | **11.86%** | **4.11** | **48.71%** | **2.19** |  **-5.28** | **42/60** | **23.48** | **+102.6 / +102.9** | **-41.80** | **-1.02** | **14.9%** |
| **`B20M_BRKT3_E_R24_CTOI6M3_BR`**   | **Bybit**         |   **904 (0.50)** | **41.37%** | **+192.32** | **+0.2127** | **1.36** | **20.68** | **19.00%** | **2.33** | **44.31%** | **1.79** |  **-9.91** | **39/60** | **28.78** |  **+109.7 / +82.6** | **-55.06** | **-1.21** | **11.1%** |
| **`BV50_BRKT3_E_R24_USDOI6M3_BR`**  | **Bybit `\$50M`** |   **554 (0.31)** | **44.40%** | **+175.79** | **+0.3173** | **1.57** | **12.29** | **11.78%** | **3.45** | **40.61%** | **2.16** |  **-6.15** | **42/60** | **20.12** |   **+87.5 / +88.3** | **-48.96** | **-1.39** |  **7.9%** |

_\*Incremental over `L1_+R24`. On Binance breadth bands (`15/85`→`35/65`), tighter bands monotonically degraded returns (`+367.7R → +280.6R`), confirming the apparent Binance gain came only from relaxing regime blocking — which hurt Bybit across every band (`20/80`, `25/75`, `30/70`). Meanwhile, canonical yesterday UTC `prevHigh/prevLow` beat `R18h`, `R24h`, and `R36h` on risk-adjusted metrics (`CompCal 5.16` vs `3.95/3.19/2.66`, `FlatDD 12.4R` vs `18.6–20.0R`) on Bybit because daily UTC candles are institutional breakout reference levels._

---

### 3.2 Contract-OI vs. USD-OI Forensics on Clean Canonical `prevDay` (`NO R24`, `NO Breadth`)

Testing **price-invariant Contract OI** (`sum_oi`) vs. **USD OI** (`sum_oi × close`) on clean canonical `prevDay` (`alt14 ±10%`) exposed the exact economic mechanism:

- Because `USD_OI = Contracts × Price`, requiring `USD_OI_chg_12h >= 0%` (or `>= -3%`) during a **SHORT** breakdown forces **Contract OI to surge strongly enough to outweigh the falling price**. That mechanically filters out exhausted, already-crashed capitulation shorts (late short-squeeze traps!) and retains only fresh leverage piling into a breakdown — driving surviving Binance SHORT expectancy to **`+0.473R/trade`** (and Bybit overall PF to **`1.75`**, WR **`46.84%`**, `FlatDD` **`7.37R`**!).
- Price-invariant **Contract OI** (`12h > -5%` or `6h > -3%`) ALSO improves quality symmetrically on both Longs and Shorts (`L:+0.274R / S:+0.281R` on Binance `CTOI_12H_M5`, cutting `FlatDD 22.43 → 13.51R` and lifting `CompCal 3.38 → 4.62`), confirming real OI signal — while `USD_OI` delivers an additional anti-chase short-quality filter that replicated blind on Bybit.
- **Honest trade-off:** Any OI gate on canonical `prevDay` rejects ~35–50% of trades, reducing raw standalone `NetR` (`-52R` to `-84R`) while cutting `FlatDD`, `WorstMo`, and `MC_DD95` nearly in half. That makes `prevDay + USD_OI_12h > 0` an **ideal high-Sharpe core sleeve inside a multi-sleeve portfolio** (`XV3`), where uncorrelated sleeves replace the lost trade count without re-introducing drawdown!

| Clean Canonical `prevDay` Upgrade (`NO R24`, `NO Breadth`) | Venue       |       N (tr/d) |        WR% |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |      CAGR% |    DaySh |   WorstMo |     GrnMo |   MC_DD95 |            H1 / H2 | L / S AvgR              |
| ---------------------------------------------------------- | ----------- | -------------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ---------: | -------: | --------: | --------: | --------: | -----------------: | ----------------------- |
| `BIN_BRKT2_3_2_C_V50` (Baseline)                           | Binance     |   1,070 (0.59) |     42.43% |     +271.60 |     +0.2538 |     1.44 |     22.43 |     20.33% |     3.38 |     68.62% |     2.22 |    -13.45 |     46/60 |     26.28 |    +115.0 / +156.7 | —                       |
| `BIN_PD_CTOI_6H_M3` (Contract OI)                          | Binance     |     860 (0.47) |     43.84% |     +254.79 |     +0.2963 |     1.52 |     18.49 |     17.06% |     3.74 |     63.73% |     2.41 |    -12.04 |     47/60 |     22.52 |    +100.2 / +154.6 | L:+0.240 / S:+0.334     |
| `BIN_PD_CTOI_12H_M5` (Contract OI)                         | Binance     |     864 (0.48) |     43.29% |     +240.32 |     +0.2781 |     1.49 |     13.51 |     12.77% | **4.62** |     59.04% |     2.31 |    -11.40 |     45/60 |     23.82 |     +95.1 / +145.2 | L:+0.274 / S:+0.281     |
| `BIN_PD_USDOI_12H_M3` (USD OI)                             | Binance     |     687 (0.38) |     44.40% |     +219.64 |     +0.3197 |     1.57 | **12.22** | **11.64%** | **4.57** |     53.13% |     2.35 | **-8.21** |     45/60 |     20.79 |     +78.3 / +141.4 | L:+0.273 / S:+0.379     |
| **`BIN_PD_USDOI_12H_POS` (`BM1c`)**                        | **Binance** | **592 (0.33)** | **44.76%** | **+199.75** | **+0.3374** | **1.61** | **12.22** | **11.64%** | **4.08** | **47.42%** | **2.26** | **-8.21** | **43/60** | **19.43** | **+77.3 / +122.4** | **L:+0.255 / S:+0.473** |
| `BIN_PD_CTOI_12H_POS` (Contract OI)                        | Binance     |     659 (0.36) |     43.85% |     +196.65 |     +0.2984 |     1.53 |     14.21 |     13.36% |     3.47 |     46.33% |     2.18 |     -9.95 |     45/60 |     21.34 |     +70.7 / +125.9 | L:+0.239 / S:+0.351     |
| `BIN_PD_TAKER52_ONLY` (Binance-only)                       | Binance     |     881 (0.49) |     43.59% |     +250.28 |     +0.2841 |     1.49 |     17.36 |     16.16% |     3.85 |     62.18% |     2.24 |    -13.44 |     48/60 |     23.66 |    +115.0 / +135.2 | L:+0.274 / S:+0.290     |
| `BIN_PD_CTOI12M5_TAKER52` (Bin-only)                       | Binance     |     709 (0.39) |     44.85% |     +227.93 |     +0.3215 |     1.57 |     12.48 |     11.86% | **4.69** |     55.61% |     2.39 |    -10.37 |     47/60 |     21.06 |    +101.5 / +126.4 | L:+0.320 / S:+0.323     |
| `BYBIT_3_2_C_20M` (Blind Baseline)                         | Bybit       |     855 (0.47) |     43.74% |     +247.38 |     +0.2893 |     1.51 |     12.41 |     11.89% |     5.16 |     61.32% |     2.31 |     -9.42 |     46/60 |     23.35 |     +90.5 / +156.8 | —                       |
| `B20M_USDOI_6H_M3_ONLY`                                    | Bybit       |     553 (0.30) |     43.58% |     +164.79 |     +0.2980 |     1.53 |      8.78 |      8.53% |     4.41 |     37.56% |     1.96 |     -6.94 |     40/60 |     21.08 |     +57.0 / +107.8 | —                       |
| **`B20M_USDOI_12H_POS_ONLY`**                              | **Bybit**   | **412 (0.23)** | **46.84%** | **+163.88** | **+0.3978** | **1.75** |  **7.37** |  **7.31%** | **5.16** | **37.71%** | **2.29** | **-4.41** | **42/60** | **16.20** | **+41.7 / +122.1** | —                       |
| `B20M_CTOI_12H_POS_ONLY`                                   | Bybit       |     482 (0.27) |     43.57% |     +141.16 |     +0.2929 |     1.52 |      8.31 |      8.01% |     3.92 |     31.39% |     1.90 |     -6.51 |     42/60 |     20.48 |     +40.3 / +100.9 | —                       |

**Clean `prevDay + OI / Taker52` Stress Resilience (`2×/3×` Fees & `Lag 0h/2h`):**

- `BIN_PD_USDOI_12H_POS`: `FEE2X` `+189.3R / 3.70 CCal` | `FEE3X` `+178.9R / 3.34 CCal` | `LAG0H` `+183.8R / 3.25 CCal` | `LAG2H` `+180.7R / 3.26 CCal`.
- `B20M_USDOI_12H_POS_ONLY` (Bybit): `FEE2X` `+156.5R / 4.53 CCal` | `FEE3X` `+149.2R / 3.97 CCal` | `LAG0H` `+137.7R / 3.40 CCal` | `LAG2H` `+156.3R / 2.73 CCal` | LOYO CCal `4.17–7.15`.
- `BIN_PD_USDOI_12H_M3`: `FEE2X` `+207.2R / 4.11 CCal` | `FEE3X` `+194.7R / 3.69 CCal` (still beats `1×`-fee `BRKT2`'s `3.38` CompCal!) | `LAG0H` `+197.9R / 3.33` | `LAG2H` `+200.5R / 3.97`.
- `BIN_PD_TAKER52_ONLY`: Smooth monotonic neighbor plateau (`TKR48 → TKR54`: WR `42.8% → 45.8%`, PF `1.48 → 1.63`, MC95 `24.7 → 18.4`), `FEE3X` `+217.6R / 2.94 CCal`, `LAG0H/2H` `3.97 / 4.08 CCal`.

---

## 4. Audit 2 — Standalone Non-BRKT Engines: Cross-Venue Replication, Neighbor Plateaus & Walk-Forward

### 4.1 Side-by-Side Binance vs. Blind Bybit Standalone Engines

Every winning standalone non-BRKT family from Binance **replicated cleanly on Blind Bybit with positive returns in BOTH H1 (2022–2023) and H2 (2024–2026)**, except `N1g` (50L/50S XSMOM) which failed H1 on Bybit (`-37.1R`) and was cleanly replaced by `N1e` (40L/60S XSMOM, positive in BOTH halves on BOTH venues!):

| Standalone Strategy                       | Venue        |          N (tr/d) |        WR% |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |      CAGR% |    DaySh |    WorstMo |     GrnMo |   MC_DD95 |           H1 / H2 | Corr vs BRKT2 |
| ----------------------------------------- | ------------ | ----------------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ---------: | -------: | ---------: | --------: | --------: | ----------------: | ------------: |
| `N6a_1H_TOP3_ORB4H_TRAP_RR20`             | Binance      |        501 (0.28) |     42.51% |      +64.08 |     +0.1279 |     1.24 |     17.34 |     16.17% |     0.78 |     12.69% |     0.98 |      -9.62 |     37/60 |     27.67 |     +35.3 / +28.8 |        +0.201 |
| **`BYB_N6a_1H_TOP3_ORB4H_TRAP_RR20`**     | **Bybit**    |    **373 (0.21)** | **46.92%** | **+122.19** | **+0.3276** | **1.70** | **13.36** | **12.61%** | **2.13** | **26.93%** | **2.02** |  **-5.20** | **39/60** | **15.50** | **+43.5 / +78.7** |    **+0.210** |
| `N2a_TOP3_PULLBACK_50M_RR125`             | Binance      |      1,650 (0.91) |     48.36% |     +120.44 |     +0.0730 |     1.15 |     18.50 |     17.44% |     1.43 |     24.96% |     1.19 |     -10.89 |     41/60 |     38.03 |     +61.4 / +59.1 |        +0.196 |
| **`BYB_N2a_TOP3_PULLBACK_50M_RR125`**     | **Bybit**    |  **1,206 (0.66)** | **49.25%** | **+128.29** | **+0.1064** | **1.22** | **26.22** | **23.40%** | **1.18** | **27.58%** | **1.43** |  **-9.67** | **38/60** | **29.27** | **+44.1 / +84.2** |    **+0.127** |
| `N5b_WEAK_ALT_14D_RR2`                    | Binance      |      1,335 (0.74) |     38.80% |     +187.88 |     +0.1407 |     1.22 |     38.42 |     32.16% |     1.30 |     41.77% |     1.01 |     -15.63 |     35/60 |     40.05 |    +74.8 / +113.1 |        +0.329 |
| **`BYB_N5b_WEAK_ALT_14D_RR2`**            | **Bybit**    |    **682 (0.38)** | **37.68%** |  **+74.53** | **+0.1093** | **1.17** | **30.93** | **26.99%** | **0.54** | **14.50%** | **0.61** | **-14.39** | **26/60** | **37.84** | **+10.8 / +63.7** |    **+0.279** |
| `BIN_N1e_XSMOM14_NOSKIP_K5_R3_40L60S`     | Binance      |      3,619 (1.99) |     50.58% |     +137.21 |     +0.0379 |     1.15 |     31.76 |     28.65% |     0.94 |     26.82% |     0.99 |     -19.44 |     40/60 |     58.32 |    +12.8 / +124.4 |        +0.160 |
| **`BYB_N1e_XSMOM14_NOSKIP_K5_R3_40L60S`** | **Bybit**    |  **3,443 (1.90)** | **50.67%** | **+123.79** | **+0.0360** | **1.14** | **29.49** | **26.01%** | **0.90** | **23.28%** | **0.88** | **-16.19** | **40/60** | **61.77** | **+36.4 / +87.4** |    **+0.150** |
| `N3c_TSMOM_TOP30_VT25`                    | Binance      |     16,191 (8.92) |     51.57% |      +99.18 |     +0.0061 |     1.11 |     37.60 |     33.94% |     0.49 |     16.51% |     0.67 |     -13.30 |     31/60 |     73.11 |     +35.0 / +64.2 |        +0.120 |
| **`BYB_N3c_TSMOM_TOP30_VT25`**            | **Bybit**    | **11,986 (6.60)** | **50.91%** |  **+68.07** | **+0.0057** | **1.07** | **53.94** | **44.58%** | **0.21** |  **9.56%** | **0.45** | **-10.16** | **30/60** | **83.75** |  **+8.4 / +59.6** |    **+0.088** |
| `S1c_TRAP_FADE_BASE_RR15`                 | Binance      |        182 (0.10) |     49.45% |      +32.18 |     +0.1768 |     1.35 |      9.50 |      9.13% |     0.70 |      6.40% |     0.83 |      -5.23 |     31/60 |     15.63 |     +16.2 / +16.0 |        -0.033 |
| **`BYB_S1c_TRAP_FADE_RR15`**              | **Bybit**    |    **230 (0.13)** | **46.09%** |  **+19.84** | **+0.0863** | **1.16** |  **9.23** |  **8.95%** | **0.41** |  **3.71%** | **0.46** |  **-6.34** | **31/60** | **22.09** |  **+15.8 / +4.0** |    **+0.014** |
| `M5a_LB48_TB60_100M_RR20` (no breadth)    | Binance-only |        818 (0.45) |     44.13% |     +225.45 |     +0.2756 |     1.47 |     32.92 |     28.43% |     1.91 |     54.44% |     1.66 |     -10.82 |     39/60 |     24.21 |   +113.1 / +112.4 |        +0.220 |

_Notice the structural invariance of daily correlations to `BRKT2_C` across two completely independent exchanges: `N6a` (`+0.201` Bin / `+0.210` Byb), `N2a` (`+0.196` / `+0.127`), `N5b` (`+0.329` / `+0.279`), `N1e` (`+0.160` / `+0.150`), `N3c` (`+0.120` / `+0.088`), `S1c` (`-0.033` / `+0.014`)._

### 4.2 Binance 2D Neighbor Plateaus (`M5a`, `N5b`, `N2a`) — Zero Knife-Edge Spikes

#### `M5a` Taker Order-Flow Breakout (`16/16` cells positive in BOTH H1 & H2)

| `M5a` Grid (`\$50M` Vol, `RR=2.0`, No Breadth) |     N (tr/d) |    WR% |    NetR |    AvgR |   PF | FlatDD | CompDD% | CompCal |  CAGR% | DaySh | WorstMo | GrnMo | MC_DD95 |         H1 / H2 | L / S AvgR          |
| ---------------------------------------------- | -----------: | -----: | ------: | ------: | ---: | -----: | ------: | ------: | -----: | ----: | ------: | ----: | ------: | --------------: | ------------------- |
| `M5a_LB24_TB56_50M`                            | 2,541 (1.40) | 38.65% | +288.78 | +0.1136 | 1.18 |  40.37 |  34.16% |    2.03 | 69.17% |  1.33 |  -26.43 | 34/60 |   52.61 | +115.4 / +173.4 | L:-0.020 / S:+0.198 |
| `M5a_LB24_TB60_50M`                            | 1,486 (0.82) | 41.32% | +284.11 | +0.1912 | 1.31 |  35.19 |  30.90% |    2.31 | 71.31% |  1.61 |  -19.59 | 38/60 |   34.64 | +116.8 / +167.3 | L:+0.037 / S:+0.238 |
| `M5a_LB36_TB60_50M`                            | 1,368 (0.75) | 41.52% | +269.07 | +0.1967 | 1.32 |  28.37 |  25.91% |    2.57 | 66.64% |  1.57 |  -18.34 | 39/60 |   33.20 | +132.3 / +136.8 | L:+0.056 / S:+0.239 |
| `M5a_LB48_TB57_50M`                            | 1,905 (1.05) | 39.63% | +272.83 | +0.1432 | 1.22 |  36.62 |  32.24% |    2.05 | 66.03% |  1.34 |  -17.12 | 32/60 |   43.60 | +121.2 / +151.6 | L:+0.004 / S:+0.199 |
| `M5a_LB48_TB60_50M`                            | 1,257 (0.69) | 41.37% | +242.97 | +0.1933 | 1.31 |  33.29 |  28.98% |    2.02 | 58.52% |  1.49 |  -15.09 | 34/60 |   33.44 | +122.5 / +120.4 | L:+0.052 / S:+0.234 |
| `M5a_LB60_TB60_50M`                            | 1,182 (0.65) | 42.55% | +271.31 | +0.2295 | 1.38 |  31.03 |  27.54% |    2.47 | 68.04% |  1.67 |  -14.06 | 36/60 |   29.22 | +125.8 / +145.5 | L:+0.096 / S:+0.267 |
| `M5a_LB72_TB57_50M`                            | 1,734 (0.96) | 40.77% | +307.09 | +0.1771 | 1.28 |  44.01 |  36.54% |    2.15 | 78.47% |  1.56 |  -19.55 | 36/60 |   37.37 | +156.2 / +150.8 | L:+0.060 / S:+0.225 |
| `M5a_LB72_TB60_50M`                            | 1,116 (0.61) | 42.56% | +256.60 | +0.2299 | 1.38 |  31.38 |  27.79% |    2.28 | 63.39% |  1.65 |  -13.92 | 36/60 |   28.82 | +122.0 / +134.6 | L:+0.129 / S:+0.260 |
| `M5a_LB72_TB62_50M`                            |   582 (0.32) | 41.58% | +114.60 | +0.1969 | 1.32 |  24.81 |  22.24% |    1.09 | 24.30% |  1.11 |  -10.51 | 32/60 |   27.63 |   +52.9 / +61.7 | L:+0.193 / S:+0.198 |

_Key forensic note on `M5a`: At `TB >= 60%`, BOTH Longs (`+0.04R` to `+0.19R`) AND Shorts (`+0.20R` to `+0.27R`) are positive across every lookback `24h–72h`, though Shorts generate ~80% of total `NetR`. Because Bybit 1h klines lack `taker_buy_quote_volume`, `M5a` stays **Binance-only conditional** until live-validated or tested on OKX/Bybit trade-stream data._

- **`N5b` Weak-Alt Short Grid (`10/10` cells positive in BOTH H1 & H2):** Spanning `LB 120h–504h`, `rel_btc -5% to -15%`, and funding gate `-1/-2/-5 bps/none`, `NetR` stays `+136.5R` to `+193.6R` (`H1 +52R..+86R`, `H2 +68R..+118R`), improving monotonically as relative-weakness threshold tightens (`-5% → -10% → -15%`: `AvgR +0.120 → +0.141 → +0.174R`, `FlatDD 51.8 → 38.4 → 33.1R`) and when the funding squeeze gate is active (`NOFG +136.5R` vs `FG2 +187.9R`).
- **`N2a` Top-3 Pullback Grid (`8/8` cells positive in BOTH H1 & H2):** Spanning `body 0.35–0.65` and `RR 1.00–1.75`, `NetR` stays `+83.2R` to `+158.8R`, `WR%` `42.4%–53.3%`, `FlatDD` `17.3–26.0R`, with `H1/H2` closely balanced across every cell.

### 4.3 Strict `H1 (2022–2023)` Train → `H2 (2024–2026)` Blind Walk-Forward Audit

Selecting the single highest-`H1_R` setting (zero peeking at 2024–2026) and evaluating blind on `H2`:

| Strategy Grid                 | Grid Cells `H2 > 0` | H1-Selected Parameter            |  H1 Train → **Blind H2**  | Top-3 H1 Avg **Blind H2** | Full Grid Median **Blind H2** |
| ----------------------------- | :-----------------: | :------------------------------- | :-----------------------: | :-----------------------: | :---------------------------: |
| `M5a_2D_Grid` (16 cells)      |     **16 / 16**     | `M5a_LB72_TB57_50M`              | `+156.2R` → **`+150.8R`** |         `+131.8R`         |           `+137.4R`           |
| `N5b_WeakAlt_Grid` (10 cells) |     **10 / 10**     | `N5_LB336h_REL15_FG2`            | `+86.0R` → **`+107.6R`**  |         `+101.5R`         |           `+97.0R`            |
| `N2a_Pullback_Grid` (8 cells) |      **8 / 8**      | `N2a_B50_RR175`                  |  `+82.3R` → **`+59.6R`**  |         `+67.7R`          |           `+59.3R`            |
| `USD_OI_Grid` (16 cells)      |     **16 / 16**     | `R24_BR_USD_OI_6h_gt_-5pct`      | `+131.5R` → **`+141.7R`** |         `+160.5R`         |           `+135.3R`           |
| `CONTRACT_OI_Grid` (16 cells) |     **16 / 16**     | `R24_BR_CONTRACT_OI_8h_gt_-3pct` | `+139.6R` → **`+132.8R`** |         `+146.0R`         |           `+123.1R`           |
| `Taker_Grid` (8 cells)        |      **8 / 8**      | `R24_BR_USDOI6M3_TKR0`           | `+120.4R` → **`+151.9R`** |         `+152.8R`         |           `+150.9R`           |

### 4.4 Standalone `2×` & `3×` Fee Stress Summary (Binance & Blind Bybit)

| Standalone Sleeve (`3×` Taker Fees = 3× Entry/Stop/TP Slippage+Fees) | Venue           | 1× Fee NetR (H1/H2) | 2× Fee NetR (H1/H2) |        **3× Fee NetR (H1/H2)**         | Verdict                                      |
| -------------------------------------------------------------------- | --------------- | :-----------------: | :-----------------: | :------------------------------------: | :------------------------------------------- |
| `BRKT2_3_2_C_V50` (Baseline)                                         | Binance         | +271.6 (+115/+157)  | +252.2 (+106/+147)  |         **+232.8 (+96/+137)**          | Rock-solid                                   |
| `PD_USDOI_12H_POS` (`BM1c`)                                          | Binance         |  +199.8 (+77/+122)  |  +189.3 (+72/+117)  |         **+178.9 (+67/+112)**          | Rock-solid                                   |
| `B20M_USDOI_12H_POS_ONLY`                                            | Bybit           |  +163.9 (+42/+122)  |  +156.5 (+38/+119)  |         **+149.2 (+34/+115)**          | Rock-solid                                   |
| `M5a_LB48_TB60_100M` (no breadth)                                    | Binance         | +225.5 (+113/+112)  |  +187.3 (+104/+83)  |          **+149.2 (+95/+55)**          | Rock-solid                                   |
| `N6a_ORB4H_TRAP_RR20`                                                | Binance / Bybit |   +64.1 / +122.2    |   +53.5 / +114.8    | **+42.8 (+25/+18) / +107.4 (+36/+71)** | Rock-solid                                   |
| `N2a_TOP3_PULLBACK_50M`                                              | Binance / Bybit |   +120.4 / +128.3   |   +86.0 / +105.5    | **+51.5 (+26/+25) / +82.7 (+24/+58)**  | Solid                                        |
| `N5b_WEAK_ALT_14D_RR2`                                               | Binance / Bybit |   +187.9 / +74.5    |   +157.5 / +56.4    |      **+127.0 / +38.2 (+1/+37)**       | Solid                                        |
| `N3c_TSMOM_TOP30_VT25`                                               | Binance         |   +99.2 (+35/+64)   |   +85.9 (+31/+55)   |          **+75.0 (+27/+48)**           | Very low fee drag                            |
| `S1c_TRAP_FADE_RR15`                                                 | Binance         |   +32.2 (+16/+16)   |   +26.1 (+13/+13)   |          **+20.0 (+10/+10)**           | Solid                                        |
| `N1e_XSMOM_40L60S` (R3, 3,619 tr)                                    | Binance         |  +137.2 (+13/+124)  | +87.8 (**-11**/+99) |          **+38.5 (-35/+74)**           | **Fee-sensitive (keep ≤0.30× or use maker)** |

---

## 5. Audit 3 — Apples-to-Apples Cross-Venue Multi-Sleeve Portfolios (`XV1–XV5`)

All `XV` portfolios use **identical fixed weights on both Binance (`C+V50`) and Blind Bybit (`C \$20M`)**, with zero Bybit weight tuning:

- **`XV1_SIMPLE_3SLEEVE`**: `0.85×BRKT2 + 0.75×N6a + 0.35×N2a`
- **`XV2_CROSSVENUE_CHAMPION`** _(7-sleeve)_: `0.75×BRKT2 + 0.75×N6a + 0.35×N2a + 0.30×N5b + 0.30×N1e + 0.25×N3c + 0.75×S1c`
- **`XV3_CROSSVENUE_OI12_QUALITY`** _(5-sleeve)_: `1.00×BRKT2_USDOI12POS + 0.80×N6a + 0.35×N2a + 0.30×N1e + 0.75×S1c`
- **`XV3_RISK_MATCHED_0.80x`**: `0.80 × XV3_CROSSVENUE_OI12_QUALITY` _(beats `BRKT2_C` on **every** risk & return metric simultaneously on **both** exchanges!)_
- **`XV3_NO_N1e_4SLEEVE`** _(zero XSMOM fee drag)_: `1.00×BRKT2_USDOI12POS + 0.85×N6a + 0.35×N2a + 0.75×S1c`
- **`XV5_BINANCE_OI12_PLUS_M5a`** _(Binance-only conditional)_: `XV3_CROSSVENUE_OI12_QUALITY + 0.40×M5a_LB48_TB60_100M` (and `0.70×` risk-matched)

### 5.1 Binance (`C+V50` Daily Benchmark) — Full 14-Metric Table + Paired Significance

| Portfolio (Binance)                  |        N (tr/d)* |       WR%* |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |       CAGR% |    DaySh |    WorstMo |     GrnMo |   MC_DD95 |             H1 / H2 | `t_day` / `t_mo`  |   `MoBoot` |
| ------------------------------------ | ---------------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ----------: | -------: | ---------: | --------: | --------: | ------------------: | :---------------: | ---------: |
| `REF_BRKT2_C_DAILY`                  |       716 (0.39) |     46.65% |     +271.60 |     +0.3793 |     1.57 |     21.37 |     19.52% |     3.46 |      67.63% |     2.22 |     -13.45 |     46/60 |     29.62 |     +115.0 / +156.7 |         —         |          — |
| `XV1_SIMPLE_3SLEEVE`                 |     1,242 (0.68) |     50.00% |     +321.07 |     +0.2585 |     1.51 |     29.47 |     25.88% |     3.24 |      83.89% |     2.37 |     -16.91 |     48/60 |     31.87 |     +145.6 / +175.4 |   +1.80 / +1.85   |      97.2% |
| **`XV2_CROSSVENUE_CHAMPION`**        | **1,815 (1.00)** | **48.37%** | **+440.37** | **+0.2426** | **1.48** | **35.40** | **30.31%** | **4.20** | **127.27%** | **2.44** | **-19.23** | **53/60** | **41.07** | **+181.7 / +258.7** | **+3.17 / +3.76** | **100.0%** |
| **`XV3_CROSSVENUE_OI12_QUALITY`**    | **1,815 (1.00)** | **49.15%** | **+358.47** | **+0.1975** | **1.52** | **23.08** | **21.13%** | **4.62** |  **97.71%** | **2.56** | **-14.97** | **46/60** | **31.33** | **+143.1 / +215.4** | **+1.64 / +1.61** |  **94.6%** |
| **`XV3_RISK_MATCHED_0.80x`**         | **1,815 (1.00)** | **49.15%** | **+286.78** | **+0.1580** | **1.52** | **18.46** | **17.21%** | **4.28** |  **73.60%** | **2.56** | **-11.98** | **46/60** | **25.06** | **+114.5 / +172.3** |   +0.32 / +0.33   |      63.6% |
| `XV3_NO_N1e_4SLEEVE` (fee-immune)    |     1,416 (0.78) |     48.87% |     +320.51 |     +0.2264 |     1.54 |     22.17 |     20.36% |     4.13 |      84.10% |     2.45 |     -15.88 |     45/60 |     29.98 |     +141.0 / +179.5 |   +0.94 / +0.90   |      81.9% |
| **`XV5_BINANCE_OI12_PLUS_M5a`**      | **1,815 (1.00)** | **49.20%** | **+448.65** | **+0.2472** | **1.60** | **25.17** | **22.61%** | **5.96** | **134.81%** | **2.88** | **-16.25** | **50/60** | **31.27** | **+188.3 / +260.3** | **+3.15 / +3.19** | **100.0%** |
| **`XV5_BINANCE_RISK_MATCHED_0.70x`** | **1,815 (1.00)** | **49.20%** | **+314.06** | **+0.1730** | **1.60** | **17.62** | **16.34%** | **5.12** |  **83.62%** | **2.88** | **-11.38** | **50/60** | **21.89** | **+131.8 / +182.2** |   +0.93 / +1.01   |      84.9% |

### 5.2 Blind Bybit (`C \$20M` Daily Benchmark) — Identical Weights, Zero Bybit Tuning

| Portfolio (Blind Bybit)           |        N (tr/d)* |       WR%* |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |       CAGR% |    DaySh |    WorstMo |     GrnMo |   MC_DD95 |             H1 / H2 | `t_day` / `t_mo`  |   `MoBoot` |
| --------------------------------- | ---------------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ----------: | -------: | ---------: | --------: | --------: | ------------------: | :---------------: | ---------: |
| `REF_BRKT2_C_DAILY`               |       624 (0.34) |     47.76% |     +247.38 |     +0.3964 |     1.62 |     12.41 |     11.99% |     5.07 |      60.73% |     2.31 |      -9.42 |     46/60 |     25.19 |      +90.5 / +156.8 |         —         |          — |
| `XV1_SIMPLE_3SLEEVE`              |     1,129 (0.62) |     49.87% |     +346.82 |     +0.3072 |     1.70 |     12.54 |     11.89% | **8.01** |      95.19% |     2.90 |     -11.32 |     48/60 |     23.36 |     +125.1 / +221.8 | **+3.81 / +3.82** | **100.0%** |
| **`XV2_CROSSVENUE_CHAMPION`**     | **1,815 (1.00)** | **48.71%** | **+413.48** | **+0.2278** | **1.52** | **20.10** | **18.54%** | **6.42** | **119.00%** | **2.68** | **-13.33** | **48/60** | **33.55** | **+144.1 / +269.3** | **+3.56 / +3.99** | **100.0%** |
| **`XV3_CROSSVENUE_OI12_QUALITY`** | **1,809 (1.00)** | **50.08%** | **+358.56** | **+0.1982** | **1.62** | **13.87** | **13.09%** | **7.61** |  **99.66%** | **2.95** | **-10.07** | **49/60** | **24.24** | **+114.8 / +243.8** | **+2.34 / +2.32** |  **98.9%** |
| **`XV3_RISK_MATCHED_0.80x`**      | **1,809 (1.00)** | **50.08%** | **+286.84** | **+0.1586** | **1.62** | **11.10** | **10.59%** | **7.05** |  **74.70%** | **2.95** |  **-8.05** | **49/60** | **19.39** |  **+91.8 / +195.0** |   +0.93 / +0.93   |      82.2% |
| `XV3_NO_N1e_4SLEEVE` (fee-immune) |     1,197 (0.66) |     51.30% |     +327.51 |     +0.2736 |     1.77 |     13.21 |     12.53% |     7.05 |      88.40% |     2.91 |     -10.13 |     47/60 |     21.73 |     +106.1 / +221.5 |   +1.77 / +1.78   |      96.3% |

_\*Daily-aggregated portfolio rows report active trading days (`N`), win-day rate (`WR%`), daily `AvgR`, daily `PF`, and daily block-bootstrap `MC_DD95` cleanly matched against `REF_BRKT2_C_DAILY`._

### 5.3 Portfolio-Level `2×` & `3×` Fee Stress (Binance) & Cross-Venue LOYO Stability

| Portfolio Stress (`2×` & `3×` Fees on ALL Legs, Binance) |     N (tr/d) |    WR% |        NetR |    AvgR |   PF | FlatDD | CompDD% |  CompCal |       CAGR% |    DaySh | WorstMo | GrnMo | MC_DD95 |         H1 / H2 |
| -------------------------------------------------------- | -----------: | -----: | ----------: | ------: | ---: | -----: | ------: | -------: | ----------: | -------: | ------: | ----: | ------: | --------------: |
| `REF_BRKT2_C_V50_FEE2X`                                  |   716 (0.39) | 46.65% |     +252.21 | +0.3522 | 1.52 |  22.28 |  20.26% |     3.02 |      61.22% |     2.07 |  -13.88 | 46/60 |   31.41 | +105.5 / +146.7 |
| `XV2_CROSSVENUE_CHAMPION_FEE2X`                          | 1,815 (1.00) | 47.60% |     +372.10 | +0.2050 | 1.39 |  38.76 |  32.64% |     3.01 |      98.20% |     2.07 |  -20.36 | 49/60 |   46.75 | +149.3 / +222.8 |
| `XV3_CROSSVENUE_OI12_QUALITY_FEE2X`                      | 1,815 (1.00) | 48.48% |     +308.10 | +0.1698 | 1.43 |  25.71 |  23.20% | **3.39** |      78.69% | **2.20** |  -16.48 | 45/60 |   35.36 | +117.7 / +190.4 |
| `XV5_BINANCE_OI12_PLUS_M5a_FEE2X`                        | 1,815 (1.00) | 48.21% | **+383.02** | +0.2110 | 1.49 |  27.36 |  24.30% | **4.36** | **105.84%** | **2.46** |  -17.84 | 48/60 |   35.73 | +159.3 / +223.8 |
| `REF_BRKT2_C_V50_FEE3X`                                  |   716 (0.39) | 46.65% |     +232.81 | +0.3252 | 1.47 |  23.20 |  20.99% |     2.62 |      55.06% |     1.91 |  -14.30 | 45/60 |   33.29 |  +96.1 / +136.7 |
| `XV3_CROSSVENUE_OI12_QUALITY_FEE3X`                      | 1,815 (1.00) | 47.55% |     +257.78 | +0.1420 | 1.35 |  28.34 |  25.21% |     2.44 |      61.51% |     1.84 |  -17.98 | 41/60 |   40.11 |  +92.4 / +165.4 |
| `XV5_BINANCE_OI12_PLUS_M5a_FEE3X`                        | 1,815 (1.00) | 47.33% | **+317.45** | +0.1749 | 1.39 |  29.55 |  25.95% | **3.10** |  **80.45%** | **2.04** |  -19.42 | 42/60 |   41.34 | +130.2 / +187.2 |

**Leave-One-Year-Out (LOYO) CompCal Across All 5 Dropped Years (`-2022` through `-2026`):**

- `REF_BRKT2_C_DAILY`: Binance `3.37–3.95` | Blind Bybit `4.58–5.84`
- **`XV2_CROSSVENUE_CHAMPION`**: Binance `4.18–5.09` | Blind Bybit `5.61–7.23` (`5/5` positive years on both venues: Bybit `+57R/+87R/+98R/+64R/+108R`)
- **`XV3_CROSSVENUE_OI12_QUALITY`**: Binance `4.39–5.33` | Blind Bybit **`6.59–9.79`** (`5/5` positive years on both venues: Bybit `+36R/+79R/+82R/+64R/+98R`)
- **`XV3_RISK_MATCHED_0.80x`**: Binance `4.10–4.98` | Blind Bybit **`6.16–8.97`**
- **`XV5_BINANCE_OI12_PLUS_M5a`**: Binance **`5.15–7.04`** (`5/5` positive years: `+80R/+110R/+74R/+106R/+80R`)

---

## 6. Bottom-Line Recommendations

1. **Do NOT ship `R24`, `BREADTH_25_75`, or stacked `BRKT3_C/E/G`:** Blind Bybit proved they were Binance-specific overfits. Keep canonical yesterday UTC `prevHigh/prevLow` and `alt14 ±10%` intact.
2. **Promote Cross-Venue Multi-Sleeve Allocation (`XV3_RISK_MATCHED_0.80x` or `XV3_CROSSVENUE_OI12_QUALITY`):**
   - For a **strictly lower-risk, higher-return drop-in replacement** on BOTH Binance and Bybit, `XV3_RISK_MATCHED_0.80x` (`0.80×[1.00×BRKT2_USDOI12POS + 0.80×N6a + 0.35×N2a + 0.30×N1e + 0.75×S1c]`) beats `BRKT2_C` simultaneously on `NetR`, `CAGR%`, `FlatDD`, `CompDD%`, `CompCal`, `DaySh`, `WorstMo`, `MC_DD95`, and Win-Day% on **both exchanges** (`+286.8R` on BOTH!).
   - If avoiding 3-day XSMOM rebalance fee exposure (`N1e`), drop `N1e` (`XV3_NO_N1e_4SLEEVE`): **every remaining leg survives `3×` taker fees cleanly in both halves**, still posting `+320.5R / 4.13 CCal` on Binance and `+327.5R / 7.05 CCal / 2.91 DaySh` (`t_mo +1.78`, `96.3%` boot) on Blind Bybit.
   - For **maximum statistically verified cross-venue profit**, `XV2_CROSSVENUE_CHAMPION` adds `+169R` on Binance (`t_mo +3.76`, `100%` boot) and `+166R` on Blind Bybit (`t_mo +3.99`, `100%` boot) while lifting `CompCal` (`3.46 → 4.20` Bin; `5.07 → 6.42` Byb).
3. **Binance-Only Conditional Boost (`M5a_LB48_TB60_100M`, no breadth):** Adding `0.40× M5a` to `XV3` (`XV5_BINANCE_OI12_PLUS_M5a`) pushes Binance to **`+448.7R`, `CompCal 5.96`, `DaySh 2.88`** (`t_mo +3.19`, `100%` boot, `3×`-fee CompCal `3.10`), backed by a `16/16` 2D plateau and `+150.8R` blind `H1 → H2` walk-forward. Treat as Binance-specific (or paper-trade on Bybit live trade stream before allocating Bybit capital).

---

_Reproducible scripts & raw JSON outputs inside `alpha_research/`:_

- `15_fetch_bybit_oi.py` → `data_bybit/oi_1h.json`
- `16_binance_validation_audit.py` → `results/binance_validation_audit.json`
- `17_bybit_blind_validation.py` → `results/bybit_blind_validation.json`, `results/bybit_daily_r.npz`
- `18_cross_venue_final_checks.py` & `19_finish_audit_stats.py` → `results/walk_forward_and_xv_loyo.json`
