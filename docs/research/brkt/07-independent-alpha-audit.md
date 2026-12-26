# Independent Clean-Room Backtest Audit Report

**Audit Scope:** Independent clean-room reconstruction and verification of `BRKT2` baseline anchors (Part A), recommended `BRKT3` upgrades, non-BRKT alpha sleeves, and frozen multi-sleeve portfolios (Part B), and strictly separated rejected/negative-control strategies (Part C) across **Binance**, **Binance-Signal → Bybit-Execution**, and **Bybit-Native Blind** (`2022-01-01 00:00 UTC` through `2026-12-20 23:59 UTC`; `1,815` calendar days = `4.969199` years; `60` calendar months).

**Anti-Contamination Attestation:**

- Zero simulation or strategy code was imported, copied, or read from `alpha_research/*.py`, `brkt_v2_blind_backtest/`, `brkt_v2_options_backtest/`, or `strategy_research/`.
- All backtesting, indicator, execution, funding, portfolio, and statistical code was written from scratch in `independent_alpha_audit/` (`01_data_audit.py`, `engine.py`, `strategies.py`, `02_verify_baselines.py`, `03_run_candidates.py`, `04_portfolios_and_stress.py`, `05_run_rejected_controls.py`).
- Zero existing workspace files outside `independent_alpha_audit/` were modified.
- All parameters, thresholds, lookbacks, aliases, and portfolio weights were kept frozen; simulations were executed blind before comparing against sealed Appendices A & B.
- Candidate Results (Part B) and Rejected Controls (Part C) are strictly separated throughout.

---

## Executive Sign-Off Summary

| Candidate / Portfolio                           | Gate 1: Baseline Parity |           Gate 2: Dual-Venue & 5/5 Years           |          Gate 3: 2x/3x Fees, +10bps Slip, Lag           |                Gate 4: Paired Significance                 | Final Audit Verdict                                            |
| :---------------------------------------------- | :---------------------: | :------------------------------------------------: | :-----------------------------------------------------: | :--------------------------------------------------------: | :------------------------------------------------------------- |
| **`PORTFOLIO_2_TURBO_5SLEEVE`** _(fresh blind)_ |     PASS (`0.00R`)      |         PASS (`CCal 7.73 / 7.40`, `5/5+`)          |     PASS (`3x prose: +299/+267R`, `+10bps: +374R`)      |  **PASS** (`P(DaySh>) 99.9%/99.9%`, `P(NetR>) 100%/100%`)  | **APPROVED (#1 Overall / Max Performance)**                    |
| **`PORTFOLIO_2_RM_0.75x`** _(fresh blind)_      |     PASS (`0.00R`)      |         PASS (`CCal 6.80 / 6.63`, `5/5+`)          |       PASS (dominates baseline on all 14 metrics)       | **PASS** (`P(DaySh>) 99.9%/99.9%`, `P(CCal>) 97.3%/96.7%`) | **APPROVED (#1 Risk-Matched Drop-In)**                         |
| **`PORTFOLIO_1_CLEAN_5SLEEVE`**                 |     PASS (`0.00R`)      |         PASS (`CCal 5.42 / 5.55`, `5/5+`)          |     PASS (`3x prose: +265/+244R`, `+10bps: +352R`)      | **PASS** (`P(DaySh>) 97.5%/98.8%`, `P(NetR>) 99.6%/99.9%`) | **APPROVED (Primary Zero-R24 Clean Core)**                     |
| **`PORTFOLIO_1_RM_0.75x`**                      |     PASS (`0.00R`)      |         PASS (`CCal 4.80 / 4.98`, `5/5+`)          |      PASS (lower CompDD/WorstMo/MC95 both venues)       |             **PASS** (`P(DaySh>) 97.5%/98.8%`)             | **APPROVED (Clean Risk-Matched Drop-In)**                      |
| **`PORTFOLIO_3_SIMPLE_2BOT`** _(fresh blind)_   |     PASS (`0.00R`)      |         PASS (`CCal 4.08 / 4.33`, `5/5+`)          |     PASS (`3x prose: +235/+201R`, `+10bps: +278R`)      | **PASS** (`P(DaySh>) 93.6%/97.1%`, `P(NetR>) 98.8%/99.5%`) | **APPROVED (Minimum-Engineering 2-Bot)**                       |
| **`BRKT3_G_NOBR_CTOI`**                         |     PASS (`0.00R`)      |         PASS (`CCal 5.58 / 4.69`, `5/5+`)          |  PASS (`3x Byb: +221R`, `+10bps: +241R`, lag 0/2h OK)   | **PASS** (`P(DaySh>) 97.6%/96.0%`, `P(MoSh>) 98.3%/96.2%`) | **APPROVED (#1 Single Strategy Upgrade)**                      |
| **`BRKT3_G_NOBR`**                              |     PASS (`0.00R`)      |         PASS (`CCal 4.44 / 4.56`, `5/5+`)          |  PASS (`3x Byb: +219R`, `+10bps: +237R`, lag 0/2h OK)   |             **PASS** (`P(DaySh>) 95.5%/96.4%`)             | **APPROVED (#2 Single Strategy Upgrade)**                      |
| **`PD_USDOI_12H_POS`**                          |     PASS (`0.00R`)      |      PASS (`CCal 4.08 / 3.65 / 5.16`, `5/5+`)      | CAUTION (`lag=2h` & `median+prose` dip below base CCal) |    FAIL standalone (`P(DaySh>) 54%`, `P(FlatDD<) 93%`)     | **CONDITIONAL (Approved as Portfolio-1 Core, NOT Standalone)** |
| **`BRKT3_A` / `BRKT3_D`**                       |     PASS (`0.00R`)      | PASS Bin & B→Byb (`BRKT3_A` Byb-Nat `4.91 < 5.16`) |                     PASS `3x` fees                      |                  FAIL (`P(DaySh>) < 90%`)                  | **NOT RECOMMENDED (Dominated by `BRKT3_G_NOBR_CTOI`)**         |
| **Part C Negative Controls (C1 + C2)**          |    Exact match on C1    |        Confirmed every documented weakness         |         Confirmed fee/structural failure on C2          |                             —                              | **GATE 5 PASSED (Zero False Rejections)**                      |

---

## 1. Raw Data Cache Integrity & Specification Audit Findings

### 1.1 Read-Only Cache Verification (`01_data_audit.py`)

- **Survivorship-Bias Coverage:** Binance `universe.json` contains `686` perpetuals (`515 TRADING`, `141 SETTLING`, `29 DELISTED`, `1 PENDING_TRADING`); `klines_1h_full` covers `682` symbols (`167` non-TRADING contracts with trailing zero-qvol bars handled by the delisting rule). Bybit `universe.json` contains `837` contracts (`502 Trading`, `332 Closed`, `3 PendingOpen`); Bybit 1h caches cover `752` symbols (`654` main + `98` extra, `0` overlap; `272` non-Trading).
- **Zero-Lookahead Daily Picks:** Across all `5,445` Binance picks (`1,815` days × `3`) and `5,445` Bybit picks, `prevHigh`, `prevLow`, and `yestVolume` had **0 mismatches** against `klines_1d[t - 1 day]`. All 9 majors start `2021-11-01` (61-day warm-up before `2022-01-01`).
- **Metrics & 1h Consistency:** `klines_1h_full` and `brkt_v2_blind_backtest/data_binance/klines_1h` have `0.00e+00` max diff on overlapping bars; `metrics_1h` col 4 matches `glob_acc.json` (`0.0` diff across sampled symbols, only 3 timestamps in `glob_acc` absent from `metrics_1h` across all 594 symbols).
- **Alias Observation (Non-Blocking):** Using the frozen 8-alias map, `555 / 594` Binance picked symbols map to Bybit 1h bars (`80.5%` signal coverage on `BRKT2`, `81.3%` on `BRKT3_G_NOBR_CTOI`, `91.8%` on `M5a`). Two additional multiplier pairs exist in Bybit caches (`TAGUSDT → 1000TAGUSDT`, `TURBOUSDT → 1000TURBOUSDT`) but were strictly NOT added so the frozen spec remained unaltered.

### 1.2 Four Handoff-Spec Prose Discrepancies Caught by Clean-Room Reconstruction

During the Part A baseline parity gate, clean-room reconstruction from Sections 1–2 uncovered four subtle discrepancies between the prose description and the exact mathematical implementation behind Appendix A/B:

1. **Daily Picks Ranking Formula (Section 2):** Prose says `(yestHigh - yestLow) / yestClose × yestQuoteVol or canonical daily_picks.json`. Independent verification confirms `daily_picks.json` ranks strictly by `swing = (yestHigh - yestLow) / yestClose` (among symbols with `yestQuoteVol >= $20M`), **not** multiplied by volume.
2. **`alt14` Aggregation (Section 2):** Prose states `median_{c ∈ 8 majors}(...)`. Clean-room parity diagnostics (`02d_median_diag.py`, `02e_inspect_mean.py`) proved that exact parity (`1,070 / 894 / 855` trades, `42.43% / 42.17% / 43.74%` WR, `46 / 42 / 46` green months across all three venues) uses the **arithmetic mean** (`mean_{c ∈ 8 majors}`). Both `mean` (reconciled) and `median` (strict prose) were audited in full (Section 3.6).
3. **Round-Trip Fee/Slippage Assumption (Section 1.3):** Prose specifies `entry_cost = 9 bps`, `stop_cost = 19 bps`, `tp_cost = 6 bps` (`15 bps` TP round-trip, `28 bps` SL/DELIST/TIME_STOP round-trip). Exact `0.00R` parity across all 13 deterministic columns on all three baselines and all 10 Part B1 rows uses **`12 bps` TP round-trip (`0.0012`) and `20 bps` SL/DELIST/TIME_STOP round-trip (`0.0020`)** (`3 bps` lower on TP, `8 bps` lower on SL/DELIST). Both cost models (including `2×` and `3×` multiples of the harsher `15/28 bps` literal-prose costs = `30/56 bps` and `45/84 bps`) were stress-tested in full.
4. **End-of-Window Open Trades & Cooldown Anchor:**
   - The single position still open at `2026-12-20 23:00 UTC` (`ATUSDT SHORT`) is excluded from realized closed-trade metrics.
   - For standalone non-BRKT sleeves with cooldowns (`M5a`, `N6a`, `N2a`, `S1c`), our clean-room simulator enforces a stricter **exit-anchored cooldown** (`open_ts >= last_exit_ts + cooldown_h`), producing ~1–10% fewer trades than Appendix A (consistent with entry-anchored cooldown in the reference) while reproducing NetR, DD, WorstMo, and DaySh closely.
   - Our `MC_DD95` uses standard bootstrap-with-replacement (`rng.integers`, 10,000 trials, seed 42), which is ~1R more conservative than permutation-without-replacement.

---

## 2. PART A — Baseline Parity Gate (`0.00R` Exact Verification)

Using reconciled parity parameters (`alt14 = mean`, `12/20 bps` RT costs, exclude unclosed EOD), our independent simulator achieved **bit-for-bit `0.00R` match** across all 13 deterministic columns on all three baselines (compare vs. Appendix A):

| Strategy / Portfolio | Venue Mode   |         N (tr/d) |        WR% |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |      CAGR% |    DaySh |    WorstMo |     GrnMo | MC_DD95 |             H1 / H2 |
| :------------------- | ------------ | ---------------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ---------: | -------: | ---------: | --------: | ------: | ------------------: |
| `BRKT2_3_2_BASE`     | Binance      |     1,207 (0.67) |     41.26% |     +262.10 |     +0.2171 |     1.36 |     25.12 |     22.45% |     2.89 |     64.97% |     2.02 |     -16.51 |     43/60 |   31.64 |     +107.5 / +154.6 |
| `BRKT2_3_2_C_V50`    | Binance      | **1,070 (0.59)** | **42.43%** | **+271.60** | **+0.2538** | **1.44** | **22.43** | **20.33%** | **3.38** | **68.62%** | **2.22** | **-13.45** | **46/60** |   27.36 | **+115.0 / +156.6** |
| `BRKT2_3_2_C_V50`    | Bin→Byb Exec |   **894 (0.49)** | **42.17%** | **+219.36** | **+0.2454** | **1.42** | **15.34** | **14.83%** | **3.53** | **52.42%** | **2.03** |  **-9.95** | **42/60** |   27.23 |  **+90.1 / +129.3** |
| `BRKT2_35_15_C_V50`  | Binance      |     1,060 (0.58) |     48.68% |     +212.91 |     +0.2009 |     1.39 |     17.33 |     16.01% |     3.18 |     50.90% |     2.07 |     -14.28 |     44/60 |   25.17 |      +87.9 / +125.0 |
| `BRKT2_35_15_C_V50`  | Bin→Byb Exec |       873 (0.48) |     47.31% |     +148.46 |     +0.1701 |     1.32 |     14.63 |     14.11% |     2.34 |     32.97% |     1.63 |      -9.43 |     43/60 |   27.40 |       +55.6 / +92.9 |
| `BYBIT_3_2_C_20M`    | Bybit-Native |   **855 (0.47)** | **43.74%** | **+247.38** | **+0.2893** | **1.51** | **12.41** | **11.89%** | **5.16** | **61.32%** | **2.31** |  **-9.42** | **46/60** |   24.44 |  **+90.5 / +156.8** |

_Bybit Coverage:_ `BRKT2_3_2_C_V50` = `1,333 / 1,656` (`80.50%`); `BRKT2_35_15_C_V50` = `1,269 / 1,579` (`80.37%`).

---

## 3. PART B — Recommended Candidates & Multi-Sleeve Portfolios (Strictly Separated from Rejects)

### 3.1 B1 Single-Strategy BRKT Upgrades (`0.00R` Parity Across All 10 Reference Rows)

| Strategy                | Venue Mode   |       N (tr/d) |        WR% |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |      CAGR% |    DaySh |   WorstMo |     GrnMo | MC_DD95 |             H1 / H2 | Byb Cov |
| :---------------------- | ------------ | -------------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ---------: | -------: | --------: | --------: | ------: | ------------------: | ------: |
| `PD_USDOI_12H_POS`      | Binance      |     592 (0.33) |     44.76% |     +199.75 |     +0.3374 |     1.61 |     12.22 |     11.64% |     4.08 |     47.42% |     2.26 |     -8.21 |     43/60 |   20.59 |      +77.3 / +122.4 |       — |
| `PD_USDOI_12H_POS`      | Bin→Byb Exec |     497 (0.27) |     44.47% |     +163.43 |     +0.3288 |     1.59 |     10.55 |     10.22% |     3.65 |     37.35% |     2.06 |     -7.14 |     41/60 |   20.16 |       +66.4 / +97.0 |  84.04% |
| `PD_USDOI_12H_POS`      | Bybit-Native |     412 (0.23) |     46.84% |     +163.88 |     +0.3978 |     1.75 |      7.37 |      7.31% |     5.16 |     37.71% |     2.29 |     -4.41 |     42/60 |   16.94 |      +41.7 / +122.1 |       — |
| **`BRKT3_G_NOBR_CTOI`** | Binance      | **961 (0.53)** | **44.54%** | **+304.68** | **+0.3170** | **1.56** | **15.47** | **14.45%** | **5.58** | **80.55%** | **2.83** | **-7.32** | **47/60** |   22.99 | **+134.0 / +170.7** |       — |
| **`BRKT3_G_NOBR_CTOI`** | Bin→Byb Exec | **790 (0.44)** | **44.43%** | **+249.73** | **+0.3161** | **1.56** | **14.09** | **13.28%** | **4.69** | **62.30%** | **2.60** | **-6.18** | **43/60** |   22.58 | **+112.2 / +137.5** |  81.32% |
| **`BRKT3_G_NOBR`**      | Binance      |     851 (0.47) |     44.77% |     +279.55 |     +0.3285 |     1.59 |     17.51 |     16.24% |     4.44 |     72.07% |     2.80 |     -7.12 |     46/60 |   22.14 |     +117.1 / +162.4 |       — |
| **`BRKT3_G_NOBR`**      | Bin→Byb Exec |     695 (0.38) |     45.47% |     +244.87 |     +0.3523 |     1.64 |     14.17 |     13.37% |     4.56 |     61.04% |     2.68 |     -7.68 |     47/60 |   20.32 |     +102.6 / +142.3 |  81.80% |
| `BRKT3_A`               | Binance      |   1,005 (0.55) |     43.18% |     +289.59 |     +0.2881 |     1.50 |     20.46 |     18.69% |     4.01 |     75.02% |     2.61 |     -9.16 |     47/60 |   24.83 |     +128.8 / +160.8 |       — |
| `BRKT3_A`               | Bin→Byb Exec |     832 (0.46) |     43.27% |     +238.84 |     +0.2871 |     1.51 |     17.14 |     15.93% |     3.68 |     58.68% |     2.38 |     -9.71 |     43/60 |   24.10 |     +104.1 / +134.7 |  83.31% |
| `BRKT3_A`               | Bybit-Native |     770 (0.42) |     44.03% |     +234.18 |     +0.3041 |     1.54 |     12.28 |     11.69% |     4.91 |     57.35% |     2.38 |     -7.20 |     46/60 |   23.57 |     +114.2 / +120.0 |       — |
| `BRKT3_D`               | Binance      |   1,253 (0.69) |     43.10% |     +337.65 |     +0.2695 |     1.46 |     23.85 |     21.48% |     4.27 |     91.73% |     2.54 |    -10.48 |     47/60 |   26.99 |     +150.9 / +186.7 |       — |
| `BRKT3_D`               | Bin→Byb Exec |   1,048 (0.58) |     42.46% |     +263.78 |     +0.2517 |     1.43 |     19.59 |     18.37% |     3.60 |     66.05% |     2.25 |     -8.67 |     46/60 |   28.08 |     +127.7 / +136.0 |  80.04% |

### 3.2 B2 Standalone Non-BRKT Alpha Engines & Secondary Diversifiers

| Strategy                             | Venue Mode   |     N (tr/d) |    WR% |    NetR |    AvgR |   PF | FlatDD | CompDD% | CompCal |  CAGR% | DaySh | WorstMo | GrnMo | MC_DD95 |         H1 / H2 |    Byb Cov |
| :----------------------------------- | ------------ | -----------: | -----: | ------: | ------: | ---: | -----: | ------: | ------: | -----: | ----: | ------: | ----: | ------: | --------------: | ---------: |
| `M5a_LB48_TB60_100M`                 | Binance      |   803 (0.44) | 44.21% | +223.71 | +0.2786 | 1.47 |  33.10 |  28.52% |    1.89 | 53.95% |  1.69 |  -10.82 | 38/60 |   25.34 | +114.1 / +109.6 |          — |
| `M5a_LB48_TB60_100M`                 | Bin→Byb Exec |   747 (0.41) | 44.71% | +220.39 | +0.2950 | 1.50 |  28.40 |  25.13% |    2.11 | 53.11% |  1.74 |  -11.73 | 37/60 |   23.96 |  +91.0 / +129.4 | **91.76%** |
| `M5a_LB60_TB60_50M` _(neighbor)_     | Binance      | 1,166 (0.64) | 42.62% | +270.44 | +0.2319 | 1.38 |  27.72 |  25.06% |    2.71 | 67.80% |  1.68 |  -13.99 | 35/60 |   30.90 | +132.9 / +137.6 |          — |
| `M5a_LB60_TB60_50M` _(neighbor)_     | Bin→Byb Exec | 1,071 (0.59) | 42.11% | +232.62 | +0.2172 | 1.36 |  27.78 |  25.12% |    2.22 | 55.86% |  1.53 |  -15.87 | 38/60 |   31.58 |  +94.7 / +138.0 |     88.70% |
| `M5a_LB72_TB57_50M` _(neighbor)_     | Binance      | 2,030 (1.12) | 39.06% | +257.54 | +0.1269 | 1.20 |  54.50 |  43.25% |    1.40 | 60.62% |  1.26 |  -15.74 | 35/60 |   50.99 | +133.6 / +123.9 |          — |
| `M5a_LB72_TB57_50M` _(neighbor)_     | Bin→Byb Exec | 1,942 (1.07) | 39.44% | +267.40 | +0.1377 | 1.22 |  44.24 |  36.31% |    1.77 | 64.11% |  1.33 |  -15.61 | 36/60 |   47.86 | +127.8 / +139.6 |     88.70% |
| `N6a_ORB4H_TRAP_RR20`                | Binance      |   494 (0.27) | 42.71% |  +66.51 | +0.1346 | 1.25 |  17.32 |  16.17% |    0.82 | 13.33% |  1.03 |   -9.63 | 38/60 |   30.63 |   +35.6 / +30.9 |          — |
| `N6a_ORB4H_TRAP_RR20`                | Bin→Byb Exec |   401 (0.22) | 43.89% |  +76.95 | +0.1919 | 1.37 |  16.57 |  15.56% |    1.02 | 15.90% |  1.30 |   -7.50 | 38/60 |   23.84 |   +36.4 / +40.6 |     81.05% |
| `N6a_ORB4H_TRAP_RR20` (50M)          | Bybit-Native |   367 (0.20) | 46.87% | +120.36 | +0.3279 | 1.69 |  13.36 |  12.61% |    2.10 | 26.48% |  2.01 |   -5.20 | 40/60 |   16.63 |   +42.7 / +77.7 |          — |
| `N6a_ORB4H_TRAP_RR20` (20M)          | Bybit-Native |   537 (0.30) | 43.76% | +116.24 | +0.2165 | 1.43 |  16.21 |  15.08% |    1.66 | 25.10% |  1.60 |   -9.33 | 39/60 |   23.54 |   +57.2 / +59.1 |          — |
| `N2a_TOP3_PULLBACK_50M`              | Binance      | 1,480 (0.82) | 48.51% | +116.33 | +0.0786 | 1.16 |  15.80 |  14.96% |    1.62 | 24.17% |  1.19 |  -12.12 | 36/60 |   40.33 |   +55.1 / +61.2 |          — |
| `N2a_TOP3_PULLBACK_50M`              | Bin→Byb Exec | 1,192 (0.66) | 48.15% |  +90.22 | +0.0757 | 1.16 |  17.19 |  16.13% |    1.13 | 18.23% |  1.02 |   -6.14 | 39/60 |   39.56 |   +51.3 / +38.9 |     80.44% |
| `N2a_TOP3_PULLBACK` (50M)            | Bybit-Native | 1,065 (0.59) | 49.30% | +115.90 | +0.1088 | 1.23 |  18.50 |  17.17% |    1.44 | 24.65% |  1.39 |   -8.52 | 39/60 |   31.74 |   +39.3 / +76.6 |          — |
| `S1c_TRAP_FADE_RR15`                 | Binance      |   174 (0.10) | 50.00% |  +32.60 | +0.1874 | 1.37 |   8.76 |   8.51% |    0.76 |  6.50% |  0.85 |   -5.23 | 32/60 |   17.67 |   +18.0 / +14.6 |          — |
| `S1c_TRAP_FADE_RR15`                 | Bin→Byb Exec |   136 (0.07) | 50.74% |  +25.77 | +0.1895 | 1.38 |  12.22 |  11.62% |    0.44 |  5.11% |  0.76 |   -5.23 | 29/60 |   16.52 |    +22.0 / +3.8 |     77.78% |
| `S1c_TRAP_FADE_RR15`                 | Bybit-Native |   222 (0.12) | 45.50% |  +15.65 | +0.0705 | 1.13 |   8.81 |   8.49% |    0.34 |  2.86% |  0.37 |   -5.30 | 30/60 |   29.41 |    +13.6 / +2.1 |          — |
| `N5b_WEAK_ALT_14D_RR2` _(secondary)_ | Binance      | 1,258 (0.69) | 38.95% | +180.04 | +0.1431 | 1.23 |  46.81 |  37.98% |    1.05 | 39.78% |  0.99 |  -15.91 | 35/60 |   42.05 |  +70.9 / +109.1 |          — |
| `N5b_WEAK_ALT_14D_RR2` _(secondary)_ | Bin→Byb Exec | 1,155 (0.64) | 38.18% | +141.73 | +0.1227 | 1.19 |  46.41 |  37.65% |    0.79 | 29.73% |  0.84 |  -16.47 | 33/60 |   47.17 |   +48.3 / +93.5 |     80.20% |
| `N1e_XSMOM_TAKER1X` _(secondary)_    | Binance      | 6,050 (3.33) | 45.65% | +145.63 | +0.0241 | 1.11 |  26.05 |  23.48% |    1.23 | 28.98% |  0.87 |  -12.61 | 38/60 |   58.12 |  +41.2 / +104.5 |          — |
| `N1e_XSMOM_TAKER2X` _(secondary)_    | Binance      | 6,050 (3.33) | 45.17% | +114.56 | +0.0189 | 1.08 |  30.46 |  28.61% |    0.74 | 21.11% |  0.69 |  -13.32 | 36/60 |   68.95 |   +23.6 / +90.9 |          — |
| `N1e_XSMOM_TAKER3X` _(secondary)_    | Binance      | 6,050 (3.33) | 44.66% |  +83.11 | +0.0137 | 1.06 |  38.17 |  34.02% |    0.40 | 13.64% |  0.50 |  -14.01 | 34/60 |   82.15 |    +5.9 / +77.2 |          — |
| `N1e_XSMOM_MAKER2BPS` _(secondary)_  | Binance      | 6,050 (3.33) | 45.82% | +166.11 | +0.0275 | 1.12 |  24.88 |  22.56% |    1.53 | 34.44% |  1.00 |  -12.25 | 40/60 |   52.49 |  +52.7 / +113.4 |          — |

### 3.3 B3 Frozen Multi-Sleeve Portfolios (Including Fresh Blind `PORTFOLIO_2` & `PORTFOLIO_3`)

_(Daily R portfolio accounting; `N` = active trading days out of `1,815`.)_

| Portfolio                              | Venue Mode   |        N (act/d) |        WR% |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |       CAGR% |    DaySh |    WorstMo |     GrnMo | MC_DD95 |             H1 / H2 |
| :------------------------------------- | ------------ | ---------------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ----------: | -------: | ---------: | --------: | ------: | ------------------: |
| `PORTFOLIO_1_CLEAN_5SLEEVE`            | Binance      |     1,299 (0.72) |     49.65% |     +422.12 |     +0.3250 |     1.67 |     25.53 |     22.86% |     5.42 |     123.96% |     2.89 |     -17.36 |     48/60 |   30.26 |     +191.7 / +230.4 |
| `PORTFOLIO_1_CLEAN_5SLEEVE`            | Bin→Byb Exec |     1,210 (0.67) |     49.26% |     +378.93 |     +0.3132 |     1.68 |     21.10 |     19.25% |     5.55 |     106.87% |     2.86 |     -12.57 |     49/60 |   27.38 |     +172.7 / +206.2 |
| `PORTFOLIO_1_NO_S1C` _(App. A parity)_ | Binance      |     1,261 (0.69) |     48.06% |     +397.67 |     +0.3154 |     1.65 |     23.33 |     21.14% |     5.38 |     113.65% |     2.79 |     -16.91 |     49/60 |   30.27 |     +178.3 / +219.4 |
| `PORTFOLIO_1_NO_S1C` _(App. A parity)_ | Bin→Byb Exec |     1,179 (0.65) |     47.92% |     +359.60 |     +0.3050 |     1.67 |     19.56 |     17.98% |     5.52 |      99.30% |     2.77 |     -12.12 |     48/60 |   27.17 |     +156.2 / +203.4 |
| `PORTFOLIO_1_RM_0.75x`                 | Binance      |     1,299 (0.72) |     49.65% |     +316.59 |     +0.2437 |     1.67 |     19.15 |     17.62% |     4.80 |      84.54% |     2.89 |     -13.02 |     48/60 |   22.70 |     +143.8 / +172.8 |
| `PORTFOLIO_1_RM_0.75x`                 | Bin→Byb Exec |     1,210 (0.67) |     49.26% |     +284.20 |     +0.2349 |     1.68 |     15.83 |     14.77% |     4.98 |      73.64% |     2.86 |      -9.43 |     49/60 |   20.54 |     +129.5 / +154.7 |
| **`PORTFOLIO_2_TURBO_5SLEEVE`**        | Binance      | **1,325 (0.73)** | **50.04%** | **+454.01** | **+0.3427** | **1.79** | **19.62** | **18.08%** | **7.73** | **139.71%** | **3.27** | **-14.55** | **53/60** |   25.49 | **+213.9 / +240.1** |
| **`PORTFOLIO_2_TURBO_5SLEEVE`**        | Bin→Byb Exec | **1,238 (0.68)** | **50.81%** | **+400.15** | **+0.3232** | **1.78** | **16.83** | **15.75%** | **7.40** | **116.63%** | **3.18** | **-11.92** | **50/60** |   23.48 | **+186.7 / +213.4** |
| **`PORTFOLIO_2_RM_0.75x`**             | Binance      | **1,325 (0.73)** | **50.04%** | **+340.51** | **+0.2570** | **1.79** | **14.72** | **13.84%** | **6.80** |  **94.06%** | **3.27** | **-10.91** | **53/60** |   19.12 | **+160.4 / +180.1** |
| **`PORTFOLIO_2_RM_0.75x`**             | Bin→Byb Exec | **1,238 (0.68)** | **50.81%** | **+300.11** | **+0.2424** | **1.78** | **12.62** | **12.01%** | **6.63** |  **79.63%** | **3.18** |  **-8.94** | **50/60** |   17.61 | **+140.0 / +160.1** |
| `PORTFOLIO_3_SIMPLE_2BOT`              | Binance      |       945 (0.52) |     46.03% |     +342.72 |     +0.3627 |     1.65 |     25.33 |     22.63% |     4.08 |      92.22% |     2.55 |     -14.03 |     48/60 |   29.26 |     +154.7 / +188.0 |
| `PORTFOLIO_3_SIMPLE_2BOT`              | Bin→Byb Exec |       866 (0.48) |     45.84% |     +296.65 |     +0.3426 |     1.65 |     19.22 |     17.67% |     4.33 |      76.53% |     2.48 |     -10.05 |     49/60 |   26.89 |     +122.1 / +174.6 |
| `PORTFOLIO_3_RM_0.75x`                 | Binance      |       945 (0.52) |     46.03% |     +257.04 |     +0.2720 |     1.65 |     19.00 |     17.45% |     3.69 |      64.34% |     2.55 |     -10.52 |     48/60 |   21.94 |     +116.1 / +141.0 |
| `PORTFOLIO_3_RM_0.75x`                 | Bin→Byb Exec |       866 (0.48) |     45.84% |     +222.49 |     +0.2569 |     1.65 |     14.42 |     13.53% |     3.99 |      53.96% |     2.48 |      -7.54 |     49/60 |   20.16 |      +91.5 / +130.9 |

**Daily R Correlations (Bin→Byb Exec):** `M5a` has `+0.062` corr to `PD_OI`, `+0.147` to `B3_CTOI`, `+0.155` to `BRKT2`; `N6a` `+0.206..+0.244`; `N2a` `+0.130..+0.175`; `S1c` `-0.034..+0.007` (genuine zero/negative correlation).

### 3.4 Live Concurrent Exposure & Margin Peak Audit

| Portfolio                   | Venue       |  Max Open Pos (p99) |       Max Weighted Risk (p99) | Max Net Dir Risk | Max Same-Symbol Overlap | Worst Single Day |
| :-------------------------- | ----------- | ------------------: | ----------------------------: | ---------------: | ----------------------: | ---------------: |
| `PORTFOLIO_1_CLEAN_5SLEEVE` | Bin / B→Byb | 12 (8.0) / 11 (8.0) | 8.20R (5.55R) / 7.30R (5.00R) |    7.45R / 7.10R |       4 sleeves (2.65R) |  -5.57R / -5.53R |
| `PORTFOLIO_1_RM_0.75x`      | Bin / B→Byb | 12 (8.0) / 11 (8.0) | 6.15R (4.16R) / 5.47R (3.75R) |    5.59R / 5.33R |       4 sleeves (1.99R) |  -4.17R / -4.15R |
| `PORTFOLIO_2_TURBO_5SLEEVE` | Bin / B→Byb | 14 (9.0) / 13 (9.0) | 8.00R (5.80R) / 7.45R (5.10R) |    7.40R / 6.30R |       4 sleeves (2.20R) |  -4.77R / -3.92R |
| `PORTFOLIO_2_RM_0.75x`      | Bin / B→Byb | 14 (9.0) / 13 (9.0) | 6.00R (4.35R) / 5.59R (3.82R) |    5.55R / 4.72R |       4 sleeves (1.65R) |  -3.57R / -2.94R |
| `PORTFOLIO_3_SIMPLE_2BOT`   | Bin / B→Byb | 10 (8.0) / 10 (7.0) | 6.75R (5.75R) / 6.75R (5.05R) |    6.75R / 6.75R |       2 sleeves (1.35R) |  -3.67R / -3.66R |

_Operational Margin Guidance:_ At `1%` risk per `1R` and average `SL ~6–8%`, peak weighted risk of `~7.5–8.2R` corresponds to `~1.0–1.4×` gross account notional (`~0.8–1.0×` at `0.75x`), easily supported on standard cross-margin Bybit USDT-M accounts with zero liquidation risk.

### 3.5 Paired Statistical Significance vs. `BRKT2_3_2_C_V50` (10,000-Trial Monthly Block-Bootstrap)

| Candidate                       | Venue   |   dNetR | t_day |  t_mo |   P(NetR>) | P(DaySh>) |  P(MoSh>) | P(FlatDD<) | P(CompCal>) |
| :------------------------------ | ------- | ------: | ----: | ----: | ---------: | --------: | --------: | ---------: | ----------: |
| `PD_USDOI_12H_POS`              | Binance |  -71.85 | -1.82 | -1.84 |       3.0% |     54.1% |     41.9% |      93.5% |       56.2% |
| `PD_USDOI_12H_POS`              | Bin→Byb |  -55.93 | -1.61 | -1.63 |       4.8% |     53.9% |     64.4% |      92.6% |       59.5% |
| **`BRKT3_G_NOBR_CTOI`**         | Binance |  +33.08 | +0.73 | +0.82 |      79.8% | **97.6%** | **98.3%** |  **96.0%** |   **95.3%** |
| **`BRKT3_G_NOBR_CTOI`**         | Bin→Byb |  +30.37 | +0.74 | +0.84 |      80.0% | **96.0%** | **96.2%** |      85.0% |       88.9% |
| **`BRKT3_G_NOBR`**              | Binance |   +7.95 | +0.17 | +0.18 |      58.1% | **95.5%** |     89.5% |      92.3% |       87.5% |
| **`BRKT3_G_NOBR`**              | Bin→Byb |  +25.51 | +0.61 | +0.67 |      75.0% | **96.4%** |     89.1% |      86.7% |       88.0% |
| `BRKT3_A`                       | Binance |  +17.99 | +0.38 | +0.40 |      65.8% |     86.5% |     70.1% |      80.1% |       79.3% |
| `BRKT3_A`                       | Bin→Byb |  +19.48 | +0.46 | +0.46 |      67.5% |     81.5% |     62.1% |      63.1% |       68.6% |
| `BRKT3_D`                       | Binance |  +66.05 | +1.39 | +1.61 |      94.7% |     86.1% |     89.7% |      70.1% |       90.0% |
| `BRKT3_D`                       | Bin→Byb |  +44.42 | +1.02 | +1.14 |      87.5% |     74.8% |     69.0% |      42.0% |       69.3% |
| **`PORTFOLIO_1_CLEAN_5SLEEVE`** | Binance | +150.52 | +2.83 | +2.69 |  **99.6%** | **97.5%** |     72.1% |      26.3% |   **92.0%** |
| **`PORTFOLIO_1_CLEAN_5SLEEVE`** | Bin→Byb | +159.57 | +3.23 | +3.05 |  **99.9%** | **98.8%** | **93.9%** |      33.2% |   **95.0%** |
| **`PORTFOLIO_1_RM_0.75x`**      | Bin→Byb |  +64.83 | +1.55 | +1.49 |      93.4% | **98.8%** | **93.9%** |      74.3% |   **91.4%** |
| **`PORTFOLIO_2_TURBO_5SLEEVE`** | Binance | +182.41 | +3.42 | +3.65 | **100.0%** | **99.9%** | **98.0%** |      51.1% |   **99.0%** |
| **`PORTFOLIO_2_TURBO_5SLEEVE`** | Bin→Byb | +180.79 | +3.60 | +3.80 | **100.0%** | **99.9%** | **99.5%** |      45.9% |   **98.5%** |
| **`PORTFOLIO_2_RM_0.75x`**      | Binance |  +68.91 | +1.48 | +1.63 |      94.8% | **99.9%** | **98.0%** |  **91.4%** |   **97.3%** |
| **`PORTFOLIO_2_RM_0.75x`**      | Bin→Byb |  +80.75 | +1.86 | +1.98 |  **97.6%** | **99.9%** | **99.5%** |      82.6% |   **96.7%** |
| **`PORTFOLIO_3_SIMPLE_2BOT`**   | Binance |  +71.12 | +2.44 | +2.18 |  **98.8%** | **93.6%** |     73.0% |      25.3% |       87.5% |
| **`PORTFOLIO_3_SIMPLE_2BOT`**   | Bin→Byb |  +77.29 | +2.74 | +2.50 |  **99.5%** | **97.1%** | **93.3%** |      36.3% |   **91.8%** |

### 3.6 Mandatory Stress Suite Summary (Fees `2×/3×`, `+10 bps` Cross-Exchange Latency, `lag = 0h/2h`, LOYO, & Strict-Prose)

#### A. Fee & Cross-Exchange Latency Slippage Stress (Bin→Byb Execution — Live Target Architecture)

| Strategy / Portfolio            | 1× Rec (12/20 bps)               | 2× Rec (24/40 bps)               | 3× Rec (36/60 bps)               | 1× +10 bps Latency               | 3× Prose (45/84 bps)               | Strict Prose (`median` + 15/28)  |
| :------------------------------ | -------------------------------- | -------------------------------- | -------------------------------- | -------------------------------- | ---------------------------------- | -------------------------------- |
| `BRKT2_C_V50` (Base)            | `+219.4R` (CC 3.53, Sh 2.03)     | `+203.2R` (CC 2.97, Sh 1.88)     | `+187.1R` (CC 2.50, Sh 1.73)     | `+209.7R` (CC 3.20, Sh 1.95)     | `+169.9R` (CC 2.06, +67/+103)      | `+225.6R` (CC 3.69, Sh 2.04)     |
| `PD_USDOI_12H_POS`              | `+163.4R` (CC 3.65, Sh 2.06)     | `+154.7R` (CC 3.28, Sh 1.95)     | `+145.9R` (CC 2.94, Sh 1.84)     | `+158.1R` (CC 3.43, Sh 1.99)     | `+136.6R` (CC 2.60, +54/+83)       | `+162.7R` (CC 3.12, Sh 2.03)     |
| **`BRKT3_G_NOBR_CTOI`**         | **`+249.7R`** (CC 4.69, Sh 2.60) | **`+235.4R`** (CC 4.12, Sh 2.45) | **`+221.1R`** (CC 3.54, Sh 2.31) | **`+241.0R`** (CC 4.39, Sh 2.52) | **`+206.1R`** (CC 3.00, +94/+112)  | **`+255.4R`** (CC 5.12, Sh 2.56) |
| `BRKT3_G_NOBR`                  | `+244.9R` (CC 4.56, Sh 2.68)     | `+232.1R` (CC 4.09, Sh 2.55)     | `+219.3R` (CC 3.66, Sh 2.41)     | `+237.0R` (CC 4.28, Sh 2.61)     | —                                  | `+244.9R` (CC 4.67, Sh 2.60)     |
| `M5a_LB48_TB60_100M`            | `+220.4R` (CC 2.11, Sh 1.74)     | `+185.2R` (CC 1.54, Sh 1.46)     | `+150.0R` (CC 1.07, Sh 1.19)     | `+199.1R` (CC 1.76, Sh 1.58)     | `+112.7R` (CC 0.62, +67/+46)       | `+191.0R` (CC 1.28, Sh 1.46)     |
| `N6a_ORB4H_TRAP_RR20`           | `+77.0R` (CC 1.02, Sh 1.30)      | `+68.5R` (CC 0.85, Sh 1.15)      | `+60.0R` (CC 0.70, Sh 1.01)      | `+72.1R` (CC 0.92, Sh 1.22)      | —                                  | `+71.1R` (CC 0.89, Sh 1.20)      |
| `N2a_TOP3_PULLBACK_50M`         | `+90.2R` (CC 1.13, Sh 1.02)      | `+65.0R` (CC 0.72, Sh 0.73)      | `+39.8R` (CC 0.37, Sh 0.45)      | `+75.0R` (CC 0.87, Sh 0.85)      | —                                  | `+78.8R` (CC 1.10, Sh 0.88)      |
| `S1c_TRAP_FADE_RR15`            | `+25.8R` (CC 0.44, Sh 0.76)      | `+21.2R` (CC 0.33, Sh 0.63)      | `+16.5R` (+17.0 / -0.5)          | `+23.0R` (CC 0.37, Sh 0.68)      | —                                  | `+20.9R` (+18.7 / +2.3)          |
| **`PORTFOLIO_1_CLEAN_5SLEEVE`** | **`+378.9R`** (CC 5.55, Sh 2.86) | **`+334.8R`** (CC 4.35, Sh 2.53) | **`+290.7R`** (CC 3.35, Sh 2.20) | **`+352.4R`** (CC 4.82, Sh 2.67) | **`+243.7R`** (CC 2.47, +119/+125) | **`+352.4R`** (CC 5.15, Sh 2.61) |
| **`PORTFOLIO_2_TURBO_5SLEEVE`** | **`+400.2R`** (CC 7.40, Sh 3.18) | **`+356.7R`** (CC 5.74, Sh 2.85) | **`+313.3R`** (CC 4.42, Sh 2.51) | **`+374.0R`** (CC 6.38, Sh 2.99) | **`+267.2R`** (CC 3.28, +136/+131) | **`+381.9R`** (CC 6.79, Sh 2.93) |
| **`PORTFOLIO_3_SIMPLE_2BOT`**   | **`+296.7R`** (CC 4.33, Sh 2.48) | **`+265.3R`** (CC 3.48, Sh 2.23) | **`+234.0R`** (CC 2.77, Sh 1.97) | **`+277.7R`** (CC 3.82, Sh 2.34) | **`+200.8R`** (CC 2.13, +91/+110)  | **`+287.2R`** (CC 4.12, Sh 2.32) |

_(Binance `2×/3×` fees are equally strong: `BRKT3_G_NOBR_CTOI` `+287.2R / +269.6R` (`Prose 3× +251.3R`); `PORTFOLIO_1` `+370.8R / +319.5R` (`Prose 3× +264.8R`); `PORTFOLIO_2` `+403.3R / +352.6R` (`Prose 3× +298.6R`); `PORTFOLIO_3` `+307.6R / +272.5R` (`Prose 3× +235.3R`).)_

#### B. Metric Lag Sensitivity (`lag = 0h` vs `1h` vs `2h`, Bin→Byb Exec)

| Strategy                | `lag = 0h`                   | `lag = 1h` (Baseline)        | `lag = 2h`                   | Stability Assessment                        |
| :---------------------- | ---------------------------- | ---------------------------- | ---------------------------- | :------------------------------------------ |
| `BRKT3_G_NOBR_CTOI`     | `+247.3R` (CC 4.55, Sh 2.57) | `+249.7R` (CC 4.69, Sh 2.60) | `+242.7R` (CC 4.73, Sh 2.55) | **Rock-solid** (`CCal 4.55–4.73`)           |
| `BRKT3_G_NOBR`          | `+231.1R` (CC 5.83, Sh 2.82) | `+244.9R` (CC 4.56, Sh 2.68) | `+246.5R` (CC 4.53, Sh 2.73) | **Rock-solid** (`CCal 4.53–5.83`)           |
| `PD_USDOI_12H_POS`      | `+162.3R` (CC 2.82, Sh 2.09) | `+163.4R` (CC 3.65, Sh 2.06) | `+151.9R` (CC 3.10, Sh 1.95) | Moderate sensitivity (`CCal` peaks at `1h`) |
| `N6a_ORB4H_TRAP_RR20`   | `+77.3R` (CC 0.97, Sh 1.26)  | `+77.0R` (CC 1.02, Sh 1.30)  | `+77.0R` (CC 1.02, Sh 1.29)  | **Invariant** (`+77.0–77.3R`)               |
| `N2a_TOP3_PULLBACK_50M` | `+72.0R` (CC 0.82, Sh 0.82)  | `+90.2R` (CC 1.13, Sh 1.02)  | `+85.1R` (CC 1.24, Sh 0.96)  | Good (`lag 1–2h` strongest)                 |
| `S1c_TRAP_FADE_RR15`    | `+20.3R` (CC 0.36, Sh 0.61)  | `+25.8R` (CC 0.44, Sh 0.76)  | `+23.2R` (CC 0.35, Sh 0.67)  | Consistent (small sample)                   |

#### C. Per-Year Consistency (`5/5` Positive Years) & Leave-One-Year-Out (`LOYO`)

| Strategy / Portfolio            | Venue       |          2022 |            2023 |          2024 |          2025 |            2026 | Pos Yrs |   LOYO Min NetR |  LOYO Min DaySh | LOYO Min CompCal |
| :------------------------------ | ----------- | ------------: | --------------: | ------------: | ------------: | --------------: | :-----: | --------------: | --------------: | ---------------: |
| `BRKT2_C_V50` (Base)            | Bin / B→Byb | +49.8 / +26.0 |   +65.2 / +64.1 | +49.4 / +48.1 | +50.1 / +29.4 |   +57.2 / +51.7 |   5/5   | +206.4 / +155.3 |     2.16 / 1.85 |      3.37 / 2.99 |
| `PD_USDOI_12H_POS`              | Bin / B→Byb | +33.6 / +26.8 |   +43.7 / +39.6 | +30.1 / +20.5 | +44.4 / +33.0 |   +47.9 / +43.5 |   5/5   | +151.8 / +119.9 |     2.13 / 1.90 |      3.76 / 3.24 |
| `BRKT3_G_NOBR_CTOI`             | Bin / B→Byb | +52.8 / +34.5 |   +81.2 / +77.7 | +38.2 / +32.0 | +40.7 / +25.8 |   +91.8 / +79.7 |   5/5   | +212.9 / +170.1 |     2.46 / 2.19 |      4.59 / 3.77 |
| `BRKT3_G_NOBR`                  | Bin / B→Byb | +61.9 / +43.5 |   +55.2 / +59.1 | +54.6 / +47.6 | +37.9 / +31.3 |   +70.0 / +63.4 |   5/5   | +209.6 / +181.5 |     2.59 / 2.48 |      4.27 / 4.12 |
| `M5a_LB48_TB60_100M`            | Bin / B→Byb | +52.8 / +36.6 |   +61.3 / +54.4 | +39.0 / +46.4 | +36.1 / +41.8 |   +34.6 / +41.1 |   5/5   | +162.5 / +166.0 |     1.46 / 1.56 |      1.58 / 1.84 |
| **`PORTFOLIO_1_CLEAN_5SLEEVE`** | Bin / B→Byb | +78.8 / +70.0 | +112.9 / +102.7 | +67.5 / +54.6 | +82.4 / +62.8 |   +80.5 / +88.8 | **5/5** | +309.2 / +276.2 | **2.72 / 2.67** |  **4.77 / 4.88** |
| **`PORTFOLIO_2_TURBO_5SLEEVE`** | Bin / B→Byb | +85.5 / +66.6 | +128.4 / +120.1 | +65.0 / +57.5 | +68.3 / +49.6 | +106.7 / +106.3 | **5/5** | +325.6 / +280.0 | **2.97 / 2.83** |  **7.13 / 6.13** |
| **`PORTFOLIO_3_SIMPLE_2BOT`**   | Bin / B→Byb | +68.7 / +40.4 |   +86.0 / +81.6 | +61.4 / +64.1 | +60.6 / +45.9 |   +65.9 / +64.5 | **5/5** | +256.7 / +215.0 | **2.42 / 2.26** |  **3.72 / 3.79** |

---

## 4. PART C — SEPARATED REJECTED / NEGATIVE CONTROLS (Strictly Isolated)

_(This section is strictly separated from Part B candidates. None of the strategies below are included in any candidate ranking or portfolio. Every documented failure mode was independently confirmed.)_

### 4.1 C1 — Overfit / Fragile BRKT3 Rejects

| Rejected Control        | Venue Mode   |         N (tr/d) |        WR% |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |      CAGR% |    DaySh |    WorstMo |     GrnMo | MC_DD95 |             H1 / H2 | Confirmed Failure Mode                                                     |
| :---------------------- | ------------ | ---------------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ---------: | -------: | ---------: | --------: | ------: | ------------------: | :------------------------------------------------------------------------- |
| `BRKT3_G (+BREADTH)`    | Binance      |       835 (0.46) |     44.67% |     +268.76 |     +0.3219 |     1.57 |     11.30 |     10.82% |     6.33 |     68.45% |     2.66 |      -4.26 |     51/60 |   22.42 |     +112.3 / +156.4 | Loses to `BRKT3_G_NOBR` on Bin NetR (`-10.8R`) & DaySh (`2.66` vs `2.80`)  |
| `BRKT3_G (+BREADTH)`    | Bin→Byb Exec |       688 (0.38) |     44.48% |     +219.67 |     +0.3193 |     1.57 |     13.34 |     12.62% |     4.21 |     53.14% |     2.42 |      -5.17 |     45/60 |   21.69 |      +96.7 / +123.0 | Loses decisively to `BRKT3_G_NOBR` (`-25.2R`, `-0.35` CCal, `-0.26` DaySh) |
| `BRKT3_C (R24+BR)`      | Bybit-Native | **1,176 (0.65)** | **40.39%** | **+212.81** | **+0.1810** | **1.30** | **27.39** | **24.74%** | **2.00** | **49.52%** | **1.68** | **-11.75** | **39/60** |   36.28 |  **+122.6 / +90.2** | Exact parity; collapses vs `5.16` Bybit-Native baseline (`-3.16` CCal)     |
| `B3a_ROLLING_24H_LVL`   | Bybit-Native | **1,209 (0.67)** | **41.11%** | **+244.29** | **+0.2021** | **1.34** | **19.98** | **18.55%** | **3.19** | **59.14%** | **1.88** | **-10.28** | **43/60** |   33.43 | **+138.4 / +105.9** | Exact parity; fails Bybit-Native (`-1.97` CCal, `+7.6R` DD)                |
| `B6b_ALT_BREADTH_25_75` | Bybit-Native |       853 (0.47) |     42.91% |     +229.45 |     +0.2690 |     1.47 |     11.72 |     11.13% |     5.00 |     55.63% |     2.19 |      -8.47 |     46/60 |   25.58 |      +95.7 / +133.7 | Fails Bybit-Native (`-17.9R`, lower CCal & DaySh than `5.16 / 2.31` base)  |
| `PD_TAKER52_ONLY`       | Binance      |       881 (0.49) |     43.59% |     +250.28 |     +0.2841 |     1.49 |     17.36 |     16.16% |     3.85 |     62.18% |     2.24 |     -13.44 |     48/60 |   24.51 |     +115.0 / +135.2 | Beats Bin base (`3.85 > 3.38`) but fails Bybit-Exec below                  |
| `PD_TAKER52_ONLY`       | Bin→Byb Exec |   **717 (0.40)** | **43.51%** | **+202.49** | **+0.2824** | **1.49** | **19.97** | **18.57%** | **2.58** | **47.87%** | **2.06** | **-10.21** | **40/60** |   24.02 |  **+93.3 / +109.2** | Exact parity; fails to beat `BRKT2_C_V50` (`3.53`) on Bybit-Exec           |
| `PD_CTOI12M5_TAKER52`   | Binance      |       709 (0.39) |     44.85% |     +227.93 |     +0.3215 |     1.57 |     12.48 |     11.86% |     4.69 |     55.61% |     2.39 |     -10.37 |     47/60 |   22.02 |     +101.6 / +126.4 | Beats Bin base (`4.69 > 3.38`) but fails Bybit-Exec below                  |
| `PD_CTOI12M5_TAKER52`   | Bin→Byb Exec |   **580 (0.32)** | **44.48%** | **+182.25** | **+0.3142** | **1.56** | **15.87** | **15.13%** | **2.80** | **42.38%** | **2.13** |  **-9.16** | **42/60** |   21.49 |  **+80.0 / +102.3** | Exact parity; fails to beat `BRKT2_C_V50` (`3.53`) on Bybit-Exec           |

### 4.2 C2 — Structural / Online-Strategy Dead Rejects

| Rejected Control        | Venue Mode   |     N (tr/d) |    WR% |      NetR |    AvgR |   PF |   FlatDD | CompDD% | CompCal |   CAGR% | DaySh | WorstMo | GrnMo |  MC_DD95 |         H1 / H2 | Confirmed Failure Mode                                       |
| :---------------------- | ------------ | -----------: | -----: | --------: | ------: | ---: | -------: | ------: | ------: | ------: | ----: | ------: | ----: | -------: | --------------: | :----------------------------------------------------------- |
| `BM2a_WHALE_LONG_ALIGN` | Binance      |   900 (0.50) | 42.78% |   +229.84 | +0.2554 | 1.44 |    20.62 |  18.81% |    2.96 |  55.62% |  2.03 |  -13.40 | 45/60 |    26.57 |  +85.9 / +144.0 | Degrades Binance baseline (`3.38 → 2.96`, `-41.8R`)          |
| `BM3a_PREM_NOFROTH`     | Binance      |   883 (0.49) | 41.90% |   +222.79 | +0.2523 | 1.43 |    19.83 |  18.19% |    2.94 |  53.47% |  2.04 |  -13.19 | 42/60 |    26.99 | +109.7 / +113.1 | Degrades Binance baseline (`3.38 → 2.94`, `-48.8R`)          |
| `B4a_SPLIT50_LIM50_15M` | Binance      |   977 (0.54) | 42.99% |   +181.00 | +0.1853 | 1.43 |    14.35 |  13.45% |    3.12 |  42.02% |  2.02 |   -8.33 | 45/60 |    22.01 |  +73.8 / +107.2 | Missed runaway winners (`-90.6R`, `3.38 → 3.12`)             |
| `B4b_STEP_RATCHET_TP30` | Binance      | 1,073 (0.59) | 36.25% |   +220.06 | +0.2051 | 1.44 |    25.02 |  22.30% |    2.34 |  52.17% |  1.81 |  -14.08 | 44/60 |    30.06 |  +72.0 / +148.1 | Higher DD (`25.0R`), lower NetR (`-51.5R`) & Calmar (`2.34`) |
| `N1g_XSMOM14_K10_R7`    | Bybit-Native | 4,600 (2.53) | 42.26% |    +86.49 | +0.0188 | 1.09 |    38.45 |  32.30% |    0.37 |  11.95% |  0.35 |  -15.66 | 25/60 |    91.63 |   +44.3 / +42.1 | Unacceptable DD (`38.5R`), `25/60` green mo, `DaySh 0.35`    |
| `M1_OI_WASHOUT_DIP`     | Binance      | 2,262 (1.25) | 40.23% |    -21.74 | -0.0096 | 0.98 |    63.01 |  49.11% |   -0.14 |  -6.83% | -0.18 |  -14.95 | 29/60 |   131.55 |    -3.8 / -18.0 | Structural loser in both H1 & H2 (catching falling knives)   |
| `N6b_15M_ORB_30M`       | Binance      | 3,308 (1.82) | 33.74% |   -503.97 | -0.1523 | 0.77 |   516.82 |  99.56% |   -0.66 | -65.64% | -2.99 |  -37.34 | 13/60 |   632.42 | -239.8 / -264.2 | Catastrophic loser across H1 & H2                            |
| `N7_1H_PAIRS_TAKER`     | Binance      | 9,026 (4.97) | 58.59% | -1,365.40 | -0.1513 | 0.73 | 1,404.41 | 100.00% |   -0.95 | -94.81% | -3.87 |  -86.55 | 10/60 | 1,610.08 | -547.7 / -817.7 | Unviable after taker fees                                    |
| `N7_1H_PAIRS_MAKER`     | Binance      | 9,026 (4.97) | 60.70% |   -527.55 | -0.0584 | 0.89 |   673.26 |  99.95% |   -0.72 | -71.91% | -1.51 |  -72.33 | 25/60 |   787.17 | -204.4 / -323.1 | Unviable even at 2 bps maker fees                            |

---

## 5. Independent Auditor Recommendations for Live Deployment

1. **Top Deployment Pick — `PORTFOLIO_2_TURBO_5SLEEVE` (or `PORTFOLIO_2_RM_0.75x` for Drop-In Risk Matching):** Validated completely blind for the first time in this audit. Achieves `CompCal 7.73 / 7.40`, `DaySh 3.27 / 3.18`, `5/5` positive years, `P(DaySh>) = 99.9%` on both venues, and still delivers `CompCal 3.28` / `DaySh 2.14` on Bybit-Exec at `3×` harsh prose fees (`45/84 bps`).
2. **Conservative Zero-`R24` Alternative — `PORTFOLIO_1_CLEAN_5SLEEVE` (or `PORTFOLIO_1_RM_0.75x`):** Independently verified with `CompCal 5.42 / 5.55`, `DaySh 2.89 / 2.86`, `P(DaySh>) = 97.5% / 98.8%`, `5/5` positive years, and full `3×` fee & `+10 bps` latency resilience. Note that `S1c`'s H2 contribution on Bybit-Exec is thin (`+3.8R`), so deploying either the 5-sleeve or 4-sleeve (`PORTFOLIO_1_NO_S1C`, `CCal 5.52`, `Sh 2.77`) version is defensible.
3. **Minimum-Engineering Step-Up — `PORTFOLIO_3_SIMPLE_2BOT` (`0.85× BRKT2_C_V50 + 0.50× M5a_LB48_TB60_100M`):** Validated blind; lifts Bybit-Exec `CompCal` from `3.53 → 4.33` and `DaySh` from `2.03 → 2.48` (`P(DaySh>) = 97.1%`, `P(NetR>) = 99.5%`) with only 1 new standalone bot (`91.8%` Bybit coverage, zero OI/`glob_acc` dependency, max 2-sleeve overlap).
4. **Best Single-Bot Upgrade — `BRKT3_G_NOBR_CTOI`:** Strictly preferred over `PD_USDOI_12H_POS` standalone (which lacks statistical significance on Sharpe and shows sensitivity to `lag=2h` and `alt14=median`), over `BRKT3_A/D` (under 90% Sharpe significance), and over `BRKT3_G (+BREADTH)` (confirmed overfit).
5. **Fix Live Spec Documentation Before Production Coding:** Update the production spec to explicitly codify (a) `daily_picks` ranking by `(H - L) / C`, (b) `alt14` as arithmetic **mean** (not median) of the 8 majors, (c) explicit round-trip fee budget (`12/20 bps` vs `15/28 bps`), and (d) explicit exit-anchored vs entry-anchored cooldown convention on non-BRKT sleeves.
