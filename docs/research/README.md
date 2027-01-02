# Strategy Research Index

Complete archive of clean-room backtests, blind cross-exchange validations, adversarial audits, next-generation candidates, and rejected ideas for V-Signal.

## Strategy Lineage

```text
V5 (1m/15m Trend Magic) ──> Live (2021-2026 6y V52 backtest + daily sync)
        │
        └──> Brkt1 (1h 24h Breakout)
                 └──> Brkt2 (5-pt L/S Confidence)
                          └──> Brkt3 (V50_SKIP + R24 + Rule C + CTOI12M5 + Taker52) ──> Live Primary
                                   └──> Brkt4 / Standalone Manual Alpha ──> Candidates (under study)
```

## Research Standards

All Brkt2, Brkt3, and Brkt4 research adheres to the same clean-room accounting baseline:

- **Zero survivorship bias:** Full historical Binance USDT-M perpetual universe (`686` contracts including `DELISTED` and `SETTLING`, settled at final nonzero-volume bar).
- **Strict causality:** `nextBar.open` entry, stop-first intrabar SL/TP resolution, fail-closed `lag = 1h` on Binance Vision OI and L/S metrics.
- **Realistic costs:** `10 bps` entry (taker + slip), `10 bps` stop loss, `2 bps` take profit maker, plus exact settled funding rates.
- **Blind out-of-venue validation:** Bybit linear perpetuals (`757` symbols including delisted) held untouched for zero-tuning cross-venue testing (`Binance-Signal -> Bybit-Exec` and `Bybit-Native Blind`).
- **Offline market datasets:** Raw binary caches live locally in `.local/market_data/` (gitignored).

---

## 1. Brkt Strategy Lineage and Production Audits (`brkt/`)

|  #  | Report                                                                                             | Date       | Venues         | Status         | Key Takeaway                                                                                         |
| :-: | -------------------------------------------------------------------------------------------------- | ---------- | -------------- | -------------- | ---------------------------------------------------------------------------------------------------- |
| 01  | [BRKT2 Blind Backtest](brkt/01-brkt2-blind-backtest.md)                                            | 2026-12-23 | Binance, Bybit | Historical     | Clean-room Brkt2 baseline (`3_2`: `1,207` trades, `+262.10R` Binance; replicated on Bybit)           |
| 02  | [BRKT2 Options Backtest](brkt/02-brkt2-options-backtest.md)                                        | 2026-12-25 | Binance        | Historical     | Isolated ablations of Rule `A`, Rule `C`, and `$50M` volume floor (`C + V50` won cleanly)            |
| 03  | [BRKT2 C + V50 Promote Verification](brkt/03-brkt2-v50-promote-verification.md)                    | 2026-12-25 | Binance, Bybit | Historical     | Confirmed `V50_SKIP` outperforms promoting rank 4+ coins                                             |
| 04  | [Alpha Pre-Registered Candidates](brkt/04-alpha-preregistered-candidates.md)                       | 2026-12-25 | Binance        | Pre-registered | Frozen candidate specs before the Brkt3 and multi-sleeve search                                      |
| 05  | [Alpha Research and BRKT3 Upgrade](brkt/05-alpha-research-brkt3-upgrade.md)                        | 2026-12-25 | Binance        | Production     | Discovered `BRKT3_G_NOBR_CTOI` (`961` trades, `+304.68R`, `CompCal 5.58`, `DaySh 2.83`)              |
| 06  | [Bybit Validation and Significance](brkt/06-bybit-validation-significance.md)                      | 2026-12-26 | Binance, Bybit | Production     | Blind Bybit validation, 2D neighbor plateaus, LOYO, and 10k paired bootstrap audit                   |
| 07  | [Independent Alpha Audit](brkt/07-independent-alpha-audit.md)                                      | 2026-12-26 | Binance, Bybit | Production     | Clean-room independent rebuild confirming `0.00R` parity and separated negative controls             |
| 08a | [Brkt3 Adversarial Forensics](brkt/08a-brkt3-adversarial-forensics.md)                             | 2026-12-26 | Binance, Bybit | Production     | DSR `99.97%`, 10/10 green half-years, block bootstrap DD, and 2026 short funding-drag risk           |
| 08b | [Brkt3 5-Suite Adversarial Audit](brkt/08b-brkt3-adversarial-5suite-audit.md)                      | 2026-12-26 | Binance, Bybit | Production     | Full 5-suite audit: zero lookahead, 15m replay conservative by `+15.03R`, `Taker52` LOO review       |
| 09  | [Brkt3 Neighborhood Audit](brkt/09-brkt3-neighborhood-audit.md)                                    | 2026-12-26 | Binance, Bybit | Production     | Exhaustive local parameter neighborhood and cliff sensitivity audit                                  |
| 10  | [Brkt1 Stress-Test & Brkt2 Exit Mods](brkt/10-brkt1-stress-and-brkt2-exit-mods.md)                 | 2026-12-24 | Binance, Bybit | Historical     | Brkt1 passes 4/4 gates (`+158R` Bybit); Brkt2 26-variant test (`C1-C3`/`S1-S6` fail, `P8` standout)  |
| 11  | [Brkt3 Capacity, Sizing & Late-Pullback Audit](brkt/11-brkt3-capacity-sizing-and-late-pullback.md) | 2026-12-28 | Binance, Bybit | Production     | `[-0.50R..0R]` pullback unlock, 480-world breakage (`0/480` loss), `Flat 1%` sizing, `$500k-$1M` cap |
| 12  | [Brkt3 Post-Entry Win Probability](brkt/12-brkt3-post-entry-win-probability.md)                    | 2026-12-28 | Binance        | Finding        | `P_DBM(x)` beats ML OOS (Brier `0.1784`); `cum_tb_dir` 12h lift; all 10 early-exit rules lose R      |
| 13  | [Brkt3 FOK Drift & OI Bleed Audit](brkt/13-brkt3-fok-drift-and-oi-bleed-audit.md)                  | 2026-12-29 | Binance        | Production     | Post-entry OI exits lose `-10R..-171R`; ms `aggTrades` & 5y `1m` FOK (`2.5%` vs `6.3%` miss)         |
| 14  | [Brkt3 Stops, Spikes & Minimal Ablations](brkt/14-brkt3-stops-spikes-and-minimal-ablations.md)     | 2026-12-30 | Binance, Bybit | Production     | 0/31 H/L stops beat fixed; `A6/A8` OLS vs `50 bps` slip; BE stops fail; `WideTP` `2.25R-3.0R` grid   |
| 15  | [Brkt3 Prosecutorial Debunking Audit](brkt/15-brkt3-prosecutorial-debunking-audit.md)              | 2026-12-30 | Binance, Bybit | Production     | `200/200` bar MCPT (`p=0.005`), `+57%` CAPM alpha vs BTC/SPY, PIT macro, FOK adverse selection       |
| 16  | [Brkt3 Volatility, LOW+ & Adaptive TP Audit](brkt/16-brkt3-volatility-lowplus-and-adaptive-tp.md)  | 2026-12-31 | Binance, Bybit | Production     | `21.1R/yr` vol & Day WR ladder; `LOW+` `-52.6R` forensic; `18%/36%` fails; fixed `3_225` > adapt TP  |
| 17  | [Brkt3 Top-N, Cap & Adaptive Picker Audit](brkt/17-brkt3-topn-adaptive-picker-audit.md)            | 2027-01-02 | Binance, Bybit | Candidate      | `metrics_1h` Rank 6-10 coverage catch, Top-N × cap matrix, and `T3 + T20Vol >= 25%` candidate        |

Production specs and live forward audit: [Brkt3 Spec](../strategies/brkt3-spec.md) | [Brkt3 Forward Audit](../strategies/brkt3-forward-audit.md).

---

## 2. Next-Generation Candidates (`candidates/`)

| Report                                                                             | Date       | Venues  | Status         | Key Takeaway                                                                    |
| ---------------------------------------------------------------------------------- | ---------- | ------- | -------------- | ------------------------------------------------------------------------------- |
| [Manual Alpha Pre-Registered Spec](candidates/manual-alpha-preregistered-spec.md)  | 2026-12-26 | Binance | Pre-registered | Frozen rules for manual-only Brkt4 upgrades and standalone 1h/4h sleeves        |
| [Manual Alpha Binance Report](candidates/manual-alpha-binance-report.md)           | 2026-12-26 | Binance | Candidate      | Binance clean-room pass (`BRKT4_HEAT_NORM`, `BRKT4_MS3_CAP6`, `M5a` standalone) |
| [Manual Alpha Bybit Blind Validation](candidates/manual-alpha-bybit-validation.md) | 2026-12-26 | Bybit   | Candidate      | Blind Bybit-Exec and Bybit-Native validation plus harsh 3x fee stress tests     |

---

## 3. V5 Strategy Research (`v5/`)

| Report                                                                        | Date       | Venues         | Status         | Key Takeaway                                                                                        |
| ----------------------------------------------------------------------------- | ---------- | -------------- | -------------- | --------------------------------------------------------------------------------------------------- |
| [V5 Robustness Checks](v5/robustness-checks.md)                               | 2026-12-19 | Binance        | Production     | 6-year (`2021-2026`) V5 stability, filter ablations, and parameter checks                           |
| [V5 Confidence Score](v5/confidence-score.md)                                 | 2026-12-19 | Binance        | Pre-registered | Frozen logistic (Model A) and points (Model B) models for the V5 forward audit                      |
| [Bybit-Only Picks Analysis](v5/bybit-picks.md)                                | 2026-12-19 | Bybit          | Finding        | Explains why Bybit-only V5 picks underperform Binance-screened picks                                |
| [V5 Adaptive & Recent-Data Fit](v5/adaptive-and-recent-fit.md)                | 2026-12-23 | Binance        | Finding        | Walk-forward fit fails (White `p=0.969`); 500-bar `CoinFeed` gap; `1h 24h Breakout` (`Brkt1`) found |
| [V5 Adversarial Weakness & Filter Transfer](v5/adversarial-weakness-audit.md) | 2026-12-31 | Binance, Bybit | Finding        | `V52 2+2` `t=0.88`, `+8.5 bps` BE, `130R` DD; V5 indicator adds `~0` timing alpha vs random hour    |

Production spec and live forward audit: [V5 Spec](../strategies/v5-spec.md) | [V5 Forward Audit](../strategies/v5-forward-audit.md).

---

## 4. Tested and Rejected Ideas (`rejected/`)

Kept as institutional memory so dead-end ideas are not re-tested:

| Report                                                                            | Date       | Venues               | Status         | Key Takeaway                                                                                  |
| --------------------------------------------------------------------------------- | ---------- | -------------------- | -------------- | --------------------------------------------------------------------------------------------- |
| [Five New Ideas](rejected/five-ideas.md)                                          | 2026-12-19 | Binance              | Rejected       | Five alternative setups evaluated on `2021-2026`; none cleared promotion gates                |
| [Grid and DCA Strategies](rejected/grid-dca.md)                                   | 2026-12-19 | Binance              | Rejected       | Tail-risk and adverse-trend losses outweigh grid/DCA recovery gains                           |
| [Stycrypt Short](rejected/stycrypt-short.md)                                      | 2026-12-19 | Binance              | Rejected       | Failed out-of-sample stability after costs and funding                                        |
| [New Listing Shorts (Pre-Registered)](rejected/listing-short-preregistered.md)    | 2026-12-19 | Binance, Bybit       | Pre-registered | Frozen test rules for shorting newly listed perpetuals                                        |
| [New Listing Shorts (Checks 1 and 2)](rejected/listing-short-checks.md)           | 2026-12-19 | Binance, Bybit       | Rejected       | Failed execution and Bybit verification checks                                                |
| [Umer Unfiltered Trend Magic (1m Audit)](rejected/umer-unfiltered-trend-magic.md) | 2026-12-25 | Binance              | Rejected       | `0/52` universes, `0/208` SL/TP, `0/128` TF×mult positive; `20x` `+150% ROE` ruin simulation  |
| [Century of Trend-Following (HOP TSMOM)](rejected/century-tsmom-binance.md)       | 2026-12-28 | Binance              | Rejected       | Works on `BTC` (`SR +0.93`) and crisis alpha; broad altcoin shorts break on squeezes & carry  |
| [Ross Cameron Systematic Momentum](rejected/ross-cameron-momentum.md)             | 2026-12-28 | Binance, US Equities | Rejected       | `1m`/`5m` mechanical bull flags flip negative after real fees/slippage on crypto and equities |
