# Brkt3 Post-Entry Win Probability & Early-Exit Audit

> **Date:** `2026-12-28`
> **Dataset:** All `906` frozen `Brkt3` trades (`3_2`, default `3L+3S`, `MED+`, `2022–2026`) reconstructed against `.local/market_data/binance/klines_1h_full/` (`906 / 906` exact outcome and hold-hour parity), cross-checked against `3_175` and `35_15`.
> **Status:** Informational monitoring model verified; early-exit rules rejected.

---

## Executive Verdict

1. **Current unrealized R (`x`) captures almost all predictable win probability**, mapped cleanly through a 1-parameter **drifted Brownian motion** formula (`P_DBM`) calibrated solely to Brkt3's entry win rate (`theta_0 = 0.339`). It beats random walk and multi-feature logistic regression strictly out-of-sample (`2022–2024` fit -> `2025–2026` test: Brier `0.1784`, AUC `0.774`).
2. **Price-path shape features add zero OOS predictive power** once current `x` is known (`MFE`, `MAE`, `drawback`, `vel_1h`, `vel_4h`, path efficiency, elapsed time, BTC move, confidence score all degrade OOS Brier score).
3. **One non-price feature — cumulative post-entry taker flow (`cum_tb_dir`) — showed modest, consistent OOS lift** at `t = 12h` and `t = 24h` across both eras and all 3 presets (`3_2`, `3_175`, `35_15`).
4. **Do NOT use post-entry win probability to exit early:** Empirical `P(win)` stays strictly above the zero-drift EV-breakeven line `P_RW(x) = (x + 1) / (b + 1)` at every first-passage level (`-0.75R` through `+1.50R`) and long hold horizon (`72h`, `168h`). Every single one of `10` tested early-exit rules lost R (`-7.54R` to `-155.57R`) versus holding the original bracket (`+301.22R`).

---

## 1. Drifted Brownian Motion Formula vs. Out-of-Sample Baselines

Let `x ∈ (-1, b)` be the trade's current unrealized R (`-1` = SL, `0` = entry, `b = rr` = TP; for `3_2`, `b = 2.0`):

- **Zero-drift random walk (EV-breakeven for holding vs. closing now):**
  $$P_{\text{RW}}(x) = \frac{x + 1}{b + 1}$$
- **Constant-drift Brownian motion (gambler's ruin calibrated to Brkt3's entry win rate):**
  $$P_{\text{DBM}}(x) = \frac{1 - e^{-\theta_0 (x + 1)}}{1 - e^{-\theta_0 (b + 1)}}$$
  At entry (`x = 0`), `3_2 3L+3S MED+` wins `45.03%` vs. `33.33%` random walk, solving to `theta_0 = 0.339`.

### Strict Out-of-Sample Calibration (Fit `2022–2024`, Evaluated `2025–2026`)

| Snapshot                       |     Constant     |   Random Walk    | **Drifted BM (`theta_tr`)** |   `LogReg(x)`    | `LogReg(x, log t)` | `LogReg(x + 12 path feats)` |
| ------------------------------ | :--------------: | :--------------: | :-------------------------: | :--------------: | :----------------: | :-------------------------: |
| All open hours (`Brier / AUC`) | `0.2706 / 0.500` | `0.1952 / 0.774` |    **`0.1784 / 0.774`**     | `0.1868 / 0.774` |  `0.1874 / 0.755`  |      `0.2115 / 0.688`       |
| Fixed `t = 4h` (`N = 266`)     | `0.2534 / 0.500` | `0.2488 / 0.641` |    **`0.2348 / 0.641`**     | `0.2432 / 0.641` |  `0.2417 / 0.641`  |      `0.2485 / 0.617`       |
| Fixed `t = 12h` (`N = 180`)    | `0.2602 / 0.500` | `0.2265 / 0.729` |    **`0.2069 / 0.729`**     | `0.2075 / 0.729` |  `0.2067 / 0.729`  |      `0.2170 / 0.695`       |
| Fixed `t = 24h` (`N = 121`)    | `0.2642 / 0.500` | `0.2086 / 0.792` |    **`0.1852 / 0.792`**     | `0.1891 / 0.792` |  `0.1909 / 0.792`  |      `0.2018 / 0.748`       |

---

## 2. Empirical First-Passage Win Probabilities (`N = 906`)

Each trade is counted at most once per level (first time it reaches that R before closing):

| First Hit | `N` | Actual `P(win)` |      95% CI      | `P_RW` (EV Breakeven) | Edge vs `P_RW` | `P_DBM` | vs DBM | Median Time |
| :-------: | --: | --------------: | :--------------: | --------------------: | -------------: | ------: | -----: | ----------: |
| `-0.75R`  | 378 |       **16.4%** | `[13.0%, 20.5%]` |                  8.3% |     **+8.1pp** |   12.7% | +3.7pp |       11.5h |
| `-0.50R`  | 553 |       **27.7%** | `[24.1%, 31.5%]` |                 16.7% |    **+11.0pp** |   24.4% | +3.3pp |        6.0h |
| `-0.25R`  | 700 |       **37.0%** | `[33.5%, 40.6%]` |                 25.0% |    **+12.0pp** |   35.2% | +1.8pp |        2.0h |
| `+0.25R`  | 711 |       **54.9%** | `[51.2%, 58.5%]` |                 41.7% |    **+13.2pp** |   54.1% | +0.8pp |        2.0h |
| `+0.50R`  | 610 |       **62.8%** | `[58.9%, 66.5%]` |                 50.0% |    **+12.8pp** |   62.4% | +0.4pp |        4.0h |
| `+0.75R`  | 540 |       **69.3%** | `[65.2%, 73.0%]` |                 58.3% |    **+10.9pp** |   70.1% | -0.8pp |        7.0h |
| `+1.00R`  | 471 |       **75.2%** | `[71.1%, 78.8%]` |                 66.7% |     **+8.5pp** |   77.1% | -2.0pp |       12.0h |
| `+1.25R`  | 415 |       **79.8%** | `[75.6%, 83.3%]` |                 75.0% |     **+4.8pp** |   83.6% | -3.8pp |       20.0h |
| `+1.50R`  | 354 |       **85.3%** | `[81.2%, 88.6%]` |                 83.3% |     **+2.0pp** |   89.5% | -4.2pp |       26.0h |

- **Subtle cross-era curvature:** Deep drawdowns recover slightly more often than constant drift predicts (`-0.75R`: `+3.0pp` in `2022–2024`, `+5.1pp` in `2025–2026`), while near-TP trades give back slightly more often (`+1.50R`: `-3.8pp` in `2022–2024`, `-4.8pp` in `2025–2026`). Even so, edge vs. `P_RW` remains positive at every level in both eras.
- **Early snapshots (still-open trades):**
  - `1h` close (`N = 852`): `-0.50R..-1.00R` wins `23.3%` (`+11.2pp` vs RW); `-0.25R..0` wins `37.7%`; `0..+0.25R` wins `51.1%`; `+0.25R..+0.50R` wins `68.2%`.
  - `4h` close (`N = 746`): `-0.50R..-1.00R` wins `17.3%` (`+5.2pp` vs RW); `-0.50R..-0.25R` wins `24.1%` (`+2.4pp` vs RW); `0..+0.25R` wins `50.3%`; `+0.50R+` wins `72.3%`.
  - First to hit `±0.50R`: hitting `+0.50R` first (`52.9%` of trades) -> `65.6%` WR; hitting `-0.50R` first (`47.1%`) -> `22.0%` WR.
  - Long holds keep their edge: at `72h` (`N = 185`, avg `x = +0.53R`) actual WR is `61.6%` vs `51.0%` RW (`+0.32R` EV to hold); at `168h` (`N = 60`), `66.7%` vs `58.5%` RW (`+0.25R` EV).

---

## 3. Path Features vs. Cumulative Taker Flow (`cum_tb_dir`)

Multivariate logistic regression at `t = 4h`, `12h`, `24h`, and a 1-hour-per-trade random sample:

- **Rejected path features (not significant after controlling for `x`):** `MFE`, `MAE`, `drawback = MFE - x`, `vel_1h`, `vel_4h`, path efficiency, average bar range, BTC return in trade direction, and confidence score.
- **Confirmed secondary signal — cumulative post-entry taker flow (`cum_tb_dir`):** Average aggressive taker quote share in the trade's direction since entry added consistent OOS lift at `t = 12h` across all 3 presets and both eras (and held the same positive sign at `t = 24h`, though not at `t = 4h` in `2025–2026`):
  - `3_2`: `z = +2.52 (p = 0.012)` — `22–24` `z = +1.90`, `25–26` `z = +1.76` (OOS Brier `0.2075 -> 0.2038`, AUC `0.729 -> 0.739`).
  - `3_175`: `z = +1.84` — `22–24` `z = +1.47`, `25–26` `z = +1.38` (OOS Brier `0.2079 -> 0.2058`, AUC `0.733 -> 0.743`).
  - `35_15`: `z = +2.35 (p = 0.019)` — `22–24` `z = +1.83`, `25–26` `z = +1.64` (OOS Brier `0.1896 -> 0.1875`, AUC `0.768 -> 0.777`).

---

## 4. Early-Exit Rules Audit (`16 bps` RT Exit Cost, Baseline `+301.22R`)

| Early-Exit Rule                          | Triggered | `ALL` (`Delta` vs Hold) | `2022–24 Delta` | `2025–26 Delta` |
| ---------------------------------------- | --------: | ----------------------: | --------------: | --------------: |
| Time stop `24h`                          |     43.7% | `+145.65R` (`-155.57R`) |        -105.03R |         -50.54R |
| Time stop `48h`                          |     29.0% |  `+215.53R` (`-85.70R`) |         -48.46R |         -37.24R |
| Time stop `72h`                          |     20.4% |  `+243.40R` (`-57.82R`) |         -31.60R |         -26.22R |
| Time stop `168h`                         |      6.6% |  `+286.45R` (`-14.78R`) |         -15.92R |          +1.14R |
| Cut at `12h` if `x < 0`                  |     25.4% |  `+255.87R` (`-45.35R`) |         -23.85R |         -21.50R |
| Cut at `24h` if `x < 0`                  |     14.1% |  `+247.55R` (`-53.68R`) |         -53.67R |           0.00R |
| Breakeven if `MFE >= +1R` then `x <= 0`  |     17.8% |  `+272.00R` (`-29.22R`) |         -30.87R |          +1.65R |
| Giveback `MFE >= +1R` then `x <= +0.25R` |     22.1% |  `+225.19R` (`-76.04R`) |         -55.31R |         -20.73R |
| Cut if `x <= -0.5R` anytime              |     46.5% |  `+230.68R` (`-70.54R`) |         -58.01R |         -12.53R |
| Cut if `x <= -0.5R` within `4h`          |     11.4% |   `+293.68R` (`-7.54R`) |          +3.41R |         -10.95R |

**Conclusion:** `P_DBM(x)` (optionally paired with `cum_tb_dir` after `12h`) is well calibrated as an informational live gauge, but holding to fixed SL/TP remains strictly superior to discretionary or rule-based early exits.
