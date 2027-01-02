# Brkt3 FOK Drift Execution Replay & Post-Entry OI Bleed Audit

> **Date:** `2026-12-29`
> **Datasets:** Cached 5-year Binance 1h klines & OI (`962/964` trades), exact `1m` entry bars (`869` still-listed trades), `15m` bars (`901` trades), and Binance Vision millisecond `aggTrades` (`73` Jul–Dec 2026 backtest trades + `7` Dec 27–29 live trades).
> **Status:** Production execution verification (validated `v0.7.1` `:59:50` pre-warm + WS `k.x === true` + atomic `LIMIT FOK` + fixed Signal SL/TP; rejected post-entry OI early exits and passive GTC/exact-price entries).

---

## Executive Verdict

1. **Post-entry OI bleed early exits lose money in every tested bucket (`-10.5R` to `-171.0R`):** Even though an **underwater LONG** with `-15%` to `-20%` rolling 12h OI bleed only wins `22.4%–30.0%`, it is typically already down `-0.35R` to `-0.47R` when the bleed appears, so closing early still loses `-0.052R` to `-0.233R/trade` vs. holding the bracket. On **SHORTs**, `-20%` OI bleed is actually bullish for the short (`58.3%` WR, `+0.735R` hold — trapped longs liquidating).
2. **Sub-second `LIMIT FOK` (`~0.7–1.0s`) beats `:00:03` `MARKET` cleanly:** Across `80` exact millisecond `aggTrades` replays, `~0.7–1.0s` `LIMIT FOK` missed `2.5%` (`2/80`) vs `6.3%` (`5/80`) for `3.5s` `MARKET`, achieved `+1.9 bps` average slippage on volatile-1m fills, had `0 / 877` `tickSize` inward-rounding failures, and caught `2/2` drift-missed live `MAGMAUSDT` `+1.99R` winners.
3. **5-year `1m` `LIMIT FOK` stress suite (`N = 869`):** Realistic `~1s` FOK (`+2` to `+5 bps` slip) scores `+289.17R` to `+293.04R` (near 1-to-1 with `+290.92R` baseline). Even extreme stress bounds (every single trade filling at worst FOK cap: `+188.18R`, or delaying a full 60s: `+239.74R`) stay `5/5` green years.
4. **Exact `signalPrice` entries fail:** Immediate `0%`-cap FOK missed `4/7` live winners (`-7.96R` in 48h), and resting passive GTC limits at `-0.25%` / `-0.50%` pullbacks lost `-62.6R` / `-76.9R` to breakout adverse selection.

---

## 1. Post-Entry OI Bleed Early-Exit Audit (`962 / 964` Trades)

Zero-lookahead verified (`0.000000` OI timestamp alignment error vs bundled `oiChange12h`). Evaluated rolling 12h Contract OI at every closed 1h bar while open, exiting at market (`20 bps` RT cost) on breach (`Brkt3 3_2 CAP_5 MED+`, base `44.5%` WR, `+305.44R` price-only):

| Rolling 12h OI Drop | Hit `N` (% of All) | HOLD WR% | HOLD AvgR | Early-Exit AvgR | Exit vs Hold / Trade | Total Portfolio Delta R | H1 / H2 Delta R |
| ------------------- | -----------------: | -------: | --------: | --------------: | -------------------: | ----------------------: | --------------: |
| `<= -5%`            |      490 (`50.8%`) |    46.5% |   +0.377R |         +0.028R |          **-0.349R** |                -170.95R |   -97.3 / -73.6 |
| `<= -10%`           |      307 (`31.8%`) |    48.9% |   +0.448R |         +0.056R |          **-0.392R** |                -120.37R |   -70.5 / -49.9 |
| `<= -15%`           |      159 (`16.5%`) |    47.2% |   +0.398R |         +0.028R |          **-0.370R** |                 -58.87R |   -43.9 / -14.9 |
| `<= -20%`           |        84 (`8.7%`) |    47.6% |   +0.412R |         -0.001R |          **-0.414R** |                 -34.75R |   -19.7 / -15.1 |
| `<= -25%`           |        39 (`4.0%`) |    46.2% |   +0.368R |         +0.030R |          **-0.339R** |                 -13.21R |     -8.4 / -4.8 |
| `<= -30%`           |        14 (`1.5%`) |    57.1% |   +0.699R |         -0.054R |          **-0.753R** |                 -10.54R |     -6.2 / -4.3 |

- **Robust across all variants:**
  - `3L+3S` (`N = 906`, `+301.69R`): `-20%` loses `-0.399R/trade` (`-31.55R`).
  - `35_15` preset (`N = 988`, `+256.06R`): `-20%` loses `-0.292R/trade` (`-22.23R`).
  - OI drop measured from _entry_ OI (`from_entry`): `-5%` -> `-133.78R`, `-15%` -> `-62.48R`, `-20%` -> `-31.31R`.
  - Live REST `lag = 0h`: `-20%` loses `-0.413R/trade` (`-34.70R`).

### Side Split & Underwater LONG Sub-Slices (`3_2 CAP_5 MED+`)

- **SHORTs (`roll12 <= -20%`, `36` trades):** Hold WR jumped to **`58.3%` (`+0.735R`)** vs `+0.215R` exit (`-0.521R/trade` penalty).
- **LONGs (`roll12 <= -20%`, `48` trades):** Hold WR dipped to `39.6%` (`+0.170R`) vs `-0.163R` exit (`-0.333R/trade` penalty). At `-15%` (`75` trades): `36.0%` WR (`+0.063R`) vs `-0.149R` (`-0.212R/trade`).

| Underwater LONG Slice (`3_2 CAP_5 MED+`) | Hit `N` | HOLD WR% | HOLD AvgR | Exit AvgR | Exit vs Hold / Trade |
| ---------------------------------------- | ------: | -------: | --------: | --------: | -------------------: |
| `LONG` + `unr <= +0.25R` + `OI <= -15%`  |      65 |    29.2% |   -0.141R |   -0.299R |          **-0.157R** |
| `LONG` + `unr <= +0.25R` + `OI <= -20%`  |      40 |    30.0% |   -0.118R |   -0.352R |          **-0.233R** |
| `LONG` + `unr <= 0.0R` + `OI <= -15%`    |      58 |    22.4% |   -0.346R |   -0.399R |          **-0.052R** |
| `LONG` + `unr <= 0.0R` + `OI <= -20%`    |      33 |    24.2% |   -0.291R |   -0.465R |          **-0.174R** |

---

## 2. Parabolic Breakout & Fast-Completion Frequency (`3L+3S MED+`, `N = 906`)

Baseline: `45.0%` WR, `+0.332R`, `+301.2R`. Audited to test whether `MAGMAUSDT`-style parabolic runs distort forward data:

| Trait                                  |   Count (5 yrs) | % of Trades |       WR% |        AvgR |       NetR |
| -------------------------------------- | --------------: | ----------: | --------: | ----------: | ---------: |
| Extreme 1h breakout bar `>= 50%`       |       5 (~1/yr) |        0.6% |     20.0% |     -0.415R |      -2.1R |
| Huge 1h breakout bar `>= 35%`          |     8 (~1.6/yr) |        0.9% |     50.0% |     +0.485R |      +3.9R |
| **Strong 1h breakout bar `>= 20%`**    | **54 (~11/yr)** |        6.0% | **51.9%** | **+0.563R** | **+30.4R** |
| Won `2R` TP in `<= 1h`                 |    14 (~2.8/yr) |        1.6% |         — |           — |          — |
| Closed in `<= 1h` (wins + stops)       |              54 |        6.0% |     25.9% |     -0.238R |     -12.9R |
| Parabolic 48h run `>= +200%`           |     55 (~11/yr) |        6.1% |     40.0% |     +0.175R |      +9.6R |
| Raw `3× ATR` stop `>= 20%`             |             211 |       23.3% |     44.1% |     +0.296R |     +62.4R |
| SL clamped at `12%`                    |             447 |       49.3% |     44.1% |     +0.302R |    +135.0R |
| Exact `:00:00` bar-open gap `>= 1.00%` |               1 |        0.1% |      0.0% |     -1.017R |      -1.0R |

**Takeaway:** `>= 20%` 1h breakout candles are a high-edge subset (`51.9%` WR, `+0.563R`), while `>= 50%` blow-off bars occur only ~`1×/yr` and lose slightly (`1/5`, `-2.1R`).

---

## 3. Millisecond `aggTrades` Latency Comparison (`~0.7–1.0s` FOK vs `~3.5s` MARKET)

Measured across `80` exact Binance millisecond `aggTrades` replays (`73` Jul–Dec 2026 backtest trades: `47` guaranteed inside `maxDrift` for all 60s + `26` volatile-1m zips `<= 25 MB`, plus all `7` Dec 27–29 live trades):

| Slice                                 |        Both Fill |      Both Skip | Missed by `~1s` FOK Only | Missed by `3.5s` Only |          Total Missed: `~1s` FOK vs `3.5s` |
| ------------------------------------- | ---------------: | -------------: | -----------------------: | --------------------: | -----------------------------------------: |
| `73` backtest trades (`Jul–Dec 2026`) |     69 (`94.5%`) |     1 (`1.4%`) |           **1** (`1.4%`) |        **2** (`2.7%`) |     **`2/73` (`2.7%`)** vs `3/73` (`4.1%`) |
| `7` live trades (`Dec 27–29`)         |      5 (`71.4%`) |              0 |           **0** (`0.0%`) |       **2** (`28.6%`) |      **`0/7` (`0.0%`)** vs `2/7` (`28.6%`) |
| **Combined (`80` exact ms trades)**   | **74 (`92.5%`)** | **1 (`1.3%`)** |           **1 (`1.3%`)** |        **4 (`5.0%`)** | **`2/80` (`2.5%`)** vs **`5/80` (`6.3%`)** |

- **Empirical volatile-1m slippage at `~1s`:** Average **`+1.9 bps`** (well inside the backtest's `5 bps` slippage budget).
- **Tick-snapping check (`877 / 906` still-listed 5y trades):** `0` trades snapped to zero drift room, and `0` lost `> 50%` of drift room from inward `tickSize` rounding.
- **Divergent trades:** `~1s` FOK missed only `1` (`2026-07-23 DEXEUSDT SHORT`, `-1.03%` at `0.7s` -> `-0.44%` at `3.5s`, `+0.92R`) while catching `4` missed by `3.5s` (`LABUSDT`, `APRUSDT`, and both `MAGMAUSDT` `+1.99R` wins where `12-28` had dipped `-1.87%` by `:00:03` and `12-29` spiked `+3.95%` by `:00:03`).

---

## 4. 5-Year `1m` `LIMIT FOK` Stress Suite & Exact/Passive Entry Comparison

### 4.1 5-Year `LIMIT FOK` Backtest (`N = 869` Still-Listed Trades, Fixed Signal SL/TP)

| Scenario                                                 | Trades |    WR% |         NetR |   AvgR |  MaxDD |         H1 / H2 | Green Yrs |
| -------------------------------------------------------- | -----: | -----: | -----------: | -----: | -----: | --------------: | :-------: |
| 1. Exact Backtest Baseline (`:00:00`, `10 bps` entry)    |    869 | 45.11% |     +290.92R | +0.335 | 13.42R | +130.8 / +160.1 |    5/5    |
| 2. Exact `1m` Open + FOK (`0 bps` extra slip)            |    869 | 45.11% |     +295.65R | +0.340 | 13.35R | +133.0 / +162.7 |    5/5    |
| **3a. Realistic `1s` FOK** (`+2 bps` empirical slip)     |    869 | 45.11% | **+293.04R** | +0.337 | 13.35R | +131.7 / +161.3 |    5/5    |
| **3b. Conservative `1s` FOK** (`+5 bps` slip = baseline) |    869 | 45.11% | **+289.17R** | +0.333 | 13.34R | +130.0 / +159.2 |    5/5    |
| 4. Extreme: _every trade_ fills at worst FOK cap         |    869 | 45.11% |     +188.18R | +0.217 | 14.65R |  +86.5 / +101.7 |    5/5    |
| 5. Extreme: 60s delayed FOK (check & fill at `1m` close) |    737 | 44.78% |     +239.74R | +0.325 | 12.24R | +117.8 / +121.9 |    5/5    |
| 6. Extreme: skip if _any_ adverse wick in 60s hit cap    |    694 | 44.81% |     +231.15R | +0.333 | 13.11R | +109.7 / +121.5 |    5/5    |
| 7. Extreme: skip if _any_ wick (either way) > cap in 60s |    591 | 45.18% |     +198.09R | +0.335 | 10.08R |  +108.4 / +89.7 |    5/5    |

- `0 / 869` trades opened past the FOK cap at `:00:00`. The `132` trades that moved past `maxDrift` by `60s` averaged `+0.412R` (stronger than `+0.335R` overall), confirming fast `:00` triggering protects high-edge breakouts.

### 4.2 Exact `signalPrice` FOK vs. Resting Passive GTC Pullback Limits (`N = 901`, Local `15m` Bars)

- **Immediate exact-price FOK (`0%` cap) on the 7 live Dec 27–29 trades at `:00:01.0s`:** Filled only `3 / 7` and **missed `4` `+1.99R` winners (`-7.96R` lost)** (`BTWUSDT -0.64%`, `MAGMA 12-28 +0.80%`, `SKYAI 13:00 -0.27%`, `MAGMA 22:00 +0.23%`), vs `7 / 7` filled for `±maxDrift` FOK.

| Entry Strategy (`901 / 906` Trades, `2 bps` Maker Fee on Passive) |        Filled |        WR% |         NetR |      MaxDD | Missed (`W / L`) |
| ----------------------------------------------------------------- | ------------: | ---------: | -----------: | ---------: | :--------------: |
| Baseline (`:00:00`, `10 bps`)                                     |  901 (`100%`) |     45.28% |     +306.49R |     14.46R |    `0W / 0L`     |
| **`LIMIT FOK ±maxDrift` (`+2 bps`)**                              |  901 (`100%`) | **45.28%** | **+309.46R** | **14.41R** |    `0W / 0L`     |
| Passive exact `signalPrice` (`15m` wait)*                         | 892 (`99.0%`) |     45.29% |     +311.28R |     16.02R |    `4W / 5L`     |
| Passive `-0.25%` dip (`15m` wait)                                 | 761 (`84.5%`) |     43.50% | **+243.93R** |     16.38R |   `77W / 63L`    |
| Passive `-0.50%` dip (`1h` wait)                                  | 768 (`85.2%`) |     41.93% | **+229.58R** |     18.79R |   `86W / 47L`    |

_\*The `15m` exact-price row has optimistic bias because `low < signalPrice` counts sub-second `0.0–0.8s` dips occurring before a resting order can reach Binance, yet MaxDD still rose from `14.41R` to `16.02R`._
