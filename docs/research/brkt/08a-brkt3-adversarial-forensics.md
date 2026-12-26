# Brkt3 Clean-Room Adversarial Backtest & Edge Forensics Report

> **Protocol:** Zero code imported or read from existing backtest engines (`alpha_research/`, `independent_alpha_audit/`, `rebacktest_brkt3_audit/`). Rebuilt from scratch in `engine.py` reading strictly raw market caches (`universe.json`, `klines_1d.json`, `klines_1h_full/*.npz`, `klines_15m/*.npz`, `metrics_1h/*.npz`, `funding_full.json`, and blind Bybit caches).
> **Window:** `2022-01-01` through `2026-12-20 UTC` (`1,815` days = `4.9692` years, `60` months).
> **Exact Parity Gate (`00_parity_check.py`):** Matched canonical `Brkt3` (`N=961`, `44.54%` WR, `+304.68R`, `15.47R` FlatDD, `5.58` CompCal, `2.83` DaySh), `Brkt2 C+V50` (`N=1,070`, `+271.60R`), and `Bybit-Native Brkt2` (`N=855`, `+247.38R`) to **`0.00R`** before running any adversarial test.

---

## 1. Bottom-Line Verdict: Is the Edge Real and Trustworthy for Future Years?

**Yes — the core edge is real, structural, and survived every attempt to break it**, with **three concrete caveats** you should plan around for 2027+:

1. **Why it's real (not curve-fitted noise):**
   - **Deflated Sharpe Ratio (`M = 1,000` trials):** Even assuming 1,000 data-mined variants were tried (`null max SR = 1.46`), Brkt3's `DaySh = 2.835` (`skew +1.64`, `kurt 7.99`) clears **`DSR = 99.97%`**.
   - **Zero alpha decay:** **10/10 positive half-years** (`2022-H1` through `2026-H2`), 5y trade-level trend slope = `+0.039R` (`p = 0.821`).
   - **Regime-invariant:** Nearly identical expectancy across BTC Bear (`+0.325R`), Sideways (`+0.320R`), and Bull (`+0.304R`); across all 3 BTC vol terciles (`+0.28R` to `+0.37R`); across all 7 weekdays and all 4 UTC sessions.
   - **Not an execution or outlier mirage:** 15m intrabar collision resolution _improves_ Brkt3 (`+304.7R -> +319.7R`, `DaySh 2.96`); exact breakeven extra round-trip slippage is **`284.6 bps` (`2.85%` per trade)**; even waiting **60 minutes** after the signal leaves `+225.0R` (`DaySh 2.06`); dropping the **top 10% best trades** (96 trades) still leaves `+105.4R`; excluding all 171 delisted coins still leaves `+197.5R` (`+0.276R/trade`).
   - **Strict expanding walk-forward passes 4/4 OOS years (`2023–2026`):** Selecting the best filter combo in-sample each year and trading the next year blind produced **`+289.6R`** (`+56.9R / +58.7R / +74.3R / +99.7R`), beating fixed Brkt3 (`+251.9R`).
   - **Replicates natively on an independent exchange (Bybit-Native):** Zero Binance data, own picks/OI/L/S/funding → `44%–47%` WR, `+0.30R–+0.40R/trade`, `DaySh 2.26–2.68`.

2. **Three real risks to plan for in 2027+:**
   - **Emerging 2026 short funding-drag regime:** Average funding per trade shifted from `+0.001R..+0.032R` (`2022–2025`) to `-0.0195R` (`2026-H1`) and **`-0.0521R` (`2026-H2`)** as Binance shifted hot altcoins to 1h/2h/4h settlement intervals with punitive negative funding. It hasn't broken the edge yet (`2026` was still `+91.8R`), but extreme negative funding on shorts is the #1 live structural threat to monitor.
   - **Realistic live expectation & drawdown:** Don't anchor on 2026 (`+92R`) or 2023 (`+81R`). In slower years (`2024–2025`), Brkt3 ran at `40%` WR / `+0.20R/trade` (`~+40R/yr`) with a **124-day / 52-trade underwater stretch**. Stationary block bootstrap (`block = 20d`, 10,000 paths) gives:
     - `P(losing 6 months) = 1.6%`, `P(losing 1 year) = 0.08%`
     - `1y NetR [p05 / p50 / p95] = [+27.3R / +61.3R / +94.1R]`
     - `1y MaxDD [p50 / p90 / p95 / p99] = [10.2R / 15.6R / 17.7R / 22.3R]`
     - `5y MaxDD [p50 / p90 / p95 / p99] = [15.4R / 21.1R / 23.4R / 28.8R]`
   - **Correlated same-side stopout clusters:** Worst 24h losses are 4 simultaneous same-side stopouts (`-4.0R` to `-4.2R`); worst 7d cluster is `-8.80R` (9/9 losses).

---

## 2. Where Does the Edge Actually Come From? (Placebo & Waterfall Proof)

| Experiment (`01_edge_decomposition.py`)                                                          |       N |       WR% |          AvgR |          NetR |      DaySh | Takeaway                                                                                                       |
| :----------------------------------------------------------------------------------------------- | ------: | --------: | ------------: | ------------: | ---------: | :------------------------------------------------------------------------------------------------------------- |
| **Placebo 3:** 50/50 random side at exact R24 breakout                                           |   2,396 |     34.0% |     `-0.006R` |      `-14.6R` |    `-0.09` | Zero simulator/market-drift bias                                                                               |
| **Placebo 1:** **Random 3 coins** + ALL Brkt3 rules                                              |     318 |     38.6% |     `+0.119R` |      `+37.8R` |     `0.59` | **Pillar 1:** Top-3 volatility selection is essential (`Top-3 Volume = 1.26 Sh`; `Bottom-3 Swing = 0.46 Sh`)   |
| **Placebo 2:** **Random hour entry** on Top-3 `>=$50M` + Macro + CTOI + `retailTrapped` (no R24) |     849 |     39.3% |     `+0.158R` |     `+134.3R` |     `1.34` | **Pillar 2:** Fading trapped retail on volatile alts generates **half the edge** even with random entry timing |
| **Raw Top-3 `R24` breakouts** (zero filters, Cap=∞)                                              |   7,952 |     37.9% |     `+0.111R` |     `+885.0R` |          — | **Pillar 3:** Volatile alt breakout continuation is genuinely positive on its own                              |
| **Full `Brkt3`** (All pillars combined)                                                          | **961** | **44.5%** | **`+0.317R`** | **`+304.7R`** | **`2.83`** | Synergy doubles expectancy (`+0.158R -> +0.317R`) and Sharpe (`1.34 -> 2.83`)                                  |

**Mechanism:** Daily top-3 volatile perps attract heavy retail counter-trend fading (`glob_acc > 1` on dumps, `< 1` on pumps). Entering on a rolling range breakout _while_ contract OI is intact (leverage still trapped, not flushed) and BTC isn't crashing captures forced liquidation cascades across wide `3× ATR` (`~11–12%` median) stops.

---

## 3. Filter-by-Filter Audit: What to KEEP vs. What Could Be DROPPED

### A. Unconfounded Marginal Forensics (`Cap = ∞`, Raw `7,952` R24 Breakouts)

Each row isolates signals **killed ONLY by filter `F`** (passing all other 5 Brkt3 gates), compared against the `1,587` signals passing all 6 gates (`AvgR = +0.3499`, `WR = 45.8%`):

| Filter             | Killed-ONLY-by-F `N` | Killed WR% |           Killed AvgR (`H1 / H2`) | Marginal Lift (`dAvgR`) | Perm `p-val` | Verdict                                                                                             |
| :----------------- | -------------------: | ---------: | --------------------------------: | ----------------------: | -----------: | :-------------------------------------------------------------------------------------------------- |
| **`RULE_C`**       |                  575 |      33.9% | **`-0.0287`** (`+0.194 / -0.119`) |           **`+0.3787`** | **`0.0002`** | **MUST KEEP** (kills negative-EV trash)                                                             |
| **`BTC7 (< -5%)`** |                  359 |      35.1% | **`+0.0118`** (`+0.120 / -0.092`) |           **`+0.3381`** | **`0.0002`** | **MUST KEEP** (kills dead/negative crash days on all 3 venues)                                      |
| **`V50_SKIP`**     |                   66 |      31.8% | **`-0.0608`** (`-0.782 / +0.099`) |           **`+0.4108`** | **`0.0300`** | **KEEP** (cleanly kills illiquid losers; skipping beats rank-4 backfill on all 3 venues)            |
| **`CTOI12M5`**     |                  788 |      39.9% |     `+0.1616` (`+0.203 / +0.119`) |               `+0.1883` | **`0.0052`** | **KEEP** (critical drawdown shield across all 3 venues)                                             |
| **`TAKER52`**      |                  470 |      38.7% |     `+0.1613` (`+0.338 / +0.075`) |               `+0.1886` |     `0.0146` | **WATCH / OPTIONAL** (cliff above `52%`, rejected 4/4 yrs by walk-forward, untestable Bybit-Native) |
| **`ALT14 (±10%)`** |                  419 |      41.5% | **`+0.2388`** (`+0.313 / +0.193`) |               `+0.1111` | **`0.1796`** | **WEAKEST / DROPPABLE** (not stat-sig; kills profitable trades in both halves; DD smoother only)    |

### B. Cross-Venue Leave-One-Out Impact (`Binance` vs. `Bin→Byb Exec` vs. `Bybit-Native`)

| Action (Drop or Change Filter)       | Binance (`Base: +304.7R / 15.5DD / 2.83Sh`)              | Bin→Byb Exec (`Base: +252.7R / 14.1DD / 2.63Sh`)         | Bybit-Native (`Base: +203.3R / 12.1DD / 2.26Sh`)             | Conclusion                                                                           |
| :----------------------------------- | :------------------------------------------------------- | :------------------------------------------------------- | :----------------------------------------------------------- | :----------------------------------------------------------------------------------- |
| **Drop `Rule C` (`LOW+`)**           | `-29.7R`, DD `20.5`, Sh `2.20` (`P=0.1%`)                | `-47.9R`, DD `20.7`, Sh `1.88` (`P=0.0%`)                | `+35.4R`, DD `24.8`, Sh `1.91` (`P=13%`)                     | **Keep `Rule C`**                                                                    |
| **Simplify `Rule C` → `RT_ONLY`**    | `-25.6R`, Sh `2.46` (`P=0.8%`)                           | `-23.4R`, Sh `2.29` (`P=1.0%`)                           | `+1.1R`, DD `17.7`, Sh `2.00` (`P=13%`)                      | **Keep `Rule C`** (`score=2 & rt=True` is toxic `-0.036R`)                           |
| **Tighten to `HIGH` (`score >= 4`)** | `-140.1R`, Sh `1.99` (`P=0.3%`)                          | `-114.9R`, Sh `1.91` (`P=0.8%`)                          | `-117.4R`, Sh `1.40` (`P=0.5%`)                              | **Never use `HIGH`**                                                                 |
| **Drop `BTC7`**                      | `+8.8R`, Sh `2.60` (`P=6.9%`)                            | `-5.0R`, DD `16.5`, Sh `2.32` (`P=2.9%`)                 | `-11.4R`, DD `16.3`, Sh `1.91` (`P=1.1%`)                    | **Keep `BTC7`**                                                                      |
| **Drop `V50_SKIP` (`$20M`)**         | `-6.5R`, DD `16.5`, Sh `2.70` (`P=5.6%`)                 | `-4.3R`, DD `15.1`, Sh `2.51` (`P=4.0%`)                 | `+25.8R`, DD `14.3`, Sh `2.14` (`P=25%`)                     | **Keep `V50_SKIP`**                                                                  |
| **Drop `CTOI12M5`**                  | `+32.9R`, **DD `23.9`**, Sh `2.54` (`P=9.3%`)            | `+20.1R`, **DD `18.6`**, Sh `2.33` (`P=11%`)             | `+26.4R`, **DD `20.6`**, Sh `2.12` (`P=24%`)                 | **Keep `CTOI12M5`** (cuts DD by 25–40% everywhere)                                   |
| **Drop `R24` (use `prevDay`)**       | `-76.8R`, Sh `2.39` (`P=6.1%`)                           | `-71.5R`, Sh `2.12` (`P=3.2%`)                           | `-47.7R`, Sh `2.10` (`P=33%`)                                | **Keep Rolling Breakout** (with CTOI, `R12–R24` beats `prevDay` everywhere!)         |
| **Drop `TAKER52`**                   | **`+26.5R` (`+331.2R`)**, DD `19.4`, Sh `2.81` (`P=44%`) | **`+11.3R` (`+264.0R`)**, DD `18.1`, Sh `2.51` (`P=26%`) | N/A (untestable)                                             | **Suspect / Watch** (cliff at `53%`; walk-forward dropped it 4/4 yrs; helps DD only) |
| **Drop `ALT14`**                     | **`+30.0R` (`+334.7R`)**, DD `20.2`, Sh `2.71` (`P=30%`) | **`+11.7R` (`+264.4R`)**, DD `17.2`, Sh `2.41` (`P=20%`) | **`+31.2R` (`+234.5R`)**, DD `14.9`, **Sh `2.28`** (`P=52%`) | **Candidate to drop** if you want higher NetR & simpler rules (trades +DD for +30R)  |

### C. Three Real Upgrade Candidates Discovered (For Post-Audit Consideration Only)

Do **not** retune mid-forward-test (`docs/preregistered-brkt3.md`), but log these three cross-venue winners for your next pre-registered cycle:

1. **Same-side crowding cap (`maxSameSide = 3, Cap 6` or Heat-Decay `1, 1, 0.75, 0.5, 0.5`):** Improves Sharpe and cuts MaxDD on **all 3 venues** (`Bin->Byb Exec`: `+262.2R`, `DD 14.1 -> 12.2R`, `CompCal 4.77 -> 5.71`, **`P(Sh>) = 98.8%`**, heat-decay **`99.8%`**). Zero extra data feeds.
2. **`USDOI_12h >= -5%` instead of `CTOI_12h >= -5%`:** Dominates `CTOI` on **all 3 venues** — Binance `DaySh 3.07 / DD 12.4R`, Bin->Byb Exec `DaySh 2.94 / DD 12.1R` (`P(Sh>) = 89.7%`), Bybit-Native `DaySh 2.68 / DD 10.3R` (`P(Sh>) = 97.5%`).
3. **Faster rolling breakout (`R12h` or `R18h`):** Outperforms `R24h` on **all 3 venues** (`Bybit-Native R12h: +274.1R / 2.66 Sh, P(Sh>)=94.6%`; `Bin->Byb Exec R12h+TKR52: +318.4R / 5.36 CCal`; `Binance R12h: +375.4R / 2.82 Sh`), and walk-forward picked `R12h` in 4/4 OOS years.
4. **Do NOT add a 7-day time stop (`MAX_HOLD_168H`):** Helped Binance marginally (`CCal 5.58 -> 6.30`), but **degraded** both `Bin->Byb Exec` and `Bybit-Native` (`-17R`, `Sh 2.26 -> 2.17`).

---

## 4. Reproducible Scripts & Raw JSON Outputs

All audit artifacts live isolated inside `brkt3_adversarial_audit/`:

- `engine.py` & `00_parity_check.py` — zero-import clean-room engine & `0.00R` parity verification
- `01_edge_decomposition.py` → `results/01_edge_decomposition.json`
- `02_overfit_and_regime.py` → `results/02_overfit_and_regime.json`
- `03_adversarial_torture.py` → `results/03_adversarial_torture.json`
- `04_bybit_cross_venue.py` → `results/04_bybit_cross_venue.json`
