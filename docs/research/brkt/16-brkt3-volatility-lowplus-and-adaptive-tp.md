# Brkt3 Volatility Profile, `LOW+` Forensics, `18%` SL Cap & Adaptive TP Audit

> **Date:** `2026-12-31`
> **Window:** `2022-01-01` through `2026-12-24 UTC` (bundled `BACKTEST_SEED_VERSION = 8` 6-preset binaries + clean-room Binance & blind Bybit-Exec `2022-01-01..2026-12-20` simulations).
> **Status:** Production preset reference & rejected-modification archive (confirmed keeping `MED+`, `maxSl = 12%`, and fixed-R:R presets `3_2` / `3_225` over `LOW+`, `18%/36%`, and adaptive `6× ATR` TP).

---

## Executive Verdict

1. **Strategy volatility is stable across years (`20.3R–22.0R/yr`, `21.1R/yr` overall on `3_2 3L+3S`):** At `1.0%` risk/trade, Brkt3 runs at `21.2%` annualized equity volatility (roughly equity-index vol, far calmer than spot BTC's `50%–70%`), with `49.8%` active-day WR and `46 / 60` (`76.7%`) green months.
2. **Do NOT enable `LOW+` based on the recent 100 trades:** The last-100 pop (`+41.09R` vs `MED+` `+37.34R`) came from `16` bottom-tier trades (`score <= 1` and `score = 2` without trapped retail) hitting `10/16` (`62.5%`) by noise while nearly tripling drawdown (`3.19R -> 8.96R`). Across `1,120` rolling 100-trade windows, `LOW+` randomly beats `MED+` `21.5%` of the time and then loses `-5.15R` on average over the next 100 trades. Over 5 years (`3L+3S`), `LOW+` costs `-52.58R`, raises MaxDD `+43%` (`14.46R -> 20.62R`), and displaces `88` valid `MED+` trades (`+30.30R`).
3. **Do NOT raise `maxSl` from `12%` to `18%` (`36%` TP):** Costs `-29.9R` Linked / `-44.8R` Decoupled on Binance and `-38.3R` / `-43.6R` on blind Bybit-Exec, stretches `2026` average hold `2.5×` (`37h -> 94h`, costing `-40.5R` in `2026` alone), worsens `2026` short funding drag (`-0.039R -> -0.051R/tr`), collides with `5x` isolated liquidation (`~18–19.2%`), and raises Binance `$5.25` min-notional risk floor to `$0.82` (breaking `$0.65` small-account floors).
4. **Capped `12%` SL + adaptive `6× ATR` TP (`<= 27%..36%`) beats `18%/36%` decisively (`+54.6R` Bin / `+47.4R` Byb), but still loses to existing fixed `3_225` (`12% / 27%`):** Fixed `3_225` delivers `+328.9R / Sh 2.91` on Binance and `+270.8R / Sh 2.68` on Bybit-Exec with zero `BK3` binary or health-monitor schema changes.

---

## 1. Volatility Profile, Day WR & Green Months Across All 6 Presets

### 1.1 Default `3_2 MED+` Volatility Breakdown (`2022-01-01 .. 2026-12-24`, `N = 906`)

| Metric                                       |                `3L+3S` (`cap3s`, default) |                          `5 L/S` (`cap5`) |
| -------------------------------------------- | ----------------------------------------: | ----------------------------------------: |
| Annualized Vol (daily realized R)            |                            **21.1R / yr** |                                21.6R / yr |
| Daily Std Dev (all days / active close days) |                           `1.11R / 1.83R` |                           `1.13R / 1.85R` |
| Monthly Mean ± Std (`p05 / p50 / p95`)       | `+5.02R ± 5.57R` (`-5.0 / +5.5 / +13.8R`) | `+5.08R ± 5.41R` (`-3.2 / +5.1 / +13.1R`) |
| Per-Trade Mean ± Std (`WR%`)                 |                `+0.33R ± 1.49R` (`45.0%`) |                `+0.32R ± 1.49R` (`44.5%`) |
| Daily Sharpe / Sortino                       |                             `2.86 / 6.16` |                             `2.83 / 6.01` |
| MaxDD (closed / hourly MTM)                  |                         `14.46R / 15.65R` |                         `15.47R / 14.65R` |
| 5y Block-Bootstrap MaxDD (`p95 / p99`)       |                         `~21.1R / ~28.8R` |                         `~22.0R / ~28.8R` |
| Worst 24h MTM / Worst 7d MTM                 |                         `-4.72R / -8.43R` |                         `-6.36R / -8.43R` |
| Worst Month / Worst Quarter                  |                        `-6.27R / -10.30R` |                         `-7.32R / -9.30R` |
| Max Losing Streak / Longest Underwater       |            `14` trades / `156d` (`66` tr) |            `15` trades / `124d` (`52` tr) |

- **Compounded account volatility (`3_2 MED+ 3L+3S`):** `0.5%` risk -> `10.6%` ann. vol (`7.0%` hist DD, `~10%` p95 DD, `34.6%` CAGR); `1.0%` risk -> `21.2%` vol (`13.5%` hist DD, `~19%` p95 DD, `79.3%` CAGR); `1.5%` risk -> `31.9%` vol (`19.8%` hist DD, `~27%` p95 DD, `136.3%` CAGR); `2.0%` risk -> `42.6%` vol (`25.6%` hist DD, `~35%` p95 DD, `208.3%` CAGR).

### 1.2 Six-Preset Volatility, Day WR & Green-Month Ladder (`3L+3S MED+`)

| Preset (Max SL / TP)      | `N` | Trade WR |        NetR |      MaxDD | Ann. Vol (`1%` Eq) |   CompCal / DaySh   | Avg Hold |   **Day WR (Active)** | Green Wks |    **Green Months** | `2026` Fund/tr |
| ------------------------- | --: | -------: | ----------: | ---------: | -----------------: | :-----------------: | -------: | --------------------: | --------: | ------------------: | -------------: |
| `35_15` (`12% / 18%`)     | 946 |    51.1% |     +245.7R | **12.63R** |    `17.7R (17.8%)` |    `5.07 / 2.78`    |  **45h** | **56.2%** (`366/651`) |     65.0% | **48/60** (`80.0%`) |    **-0.027R** |
| `3_175` (`12% / 21%`)     | 954 |    47.0% |     +259.2R |     13.72R |    `19.3R (19.4%)` |    `5.05 / 2.69`    |  **45h** |   `52.4%` (`349/666`) | **66.2%** |   `47/60` (`78.3%`) |        -0.034R |
| **`3_2` (`12% / 24%`)**   | 906 |    45.0% |     +301.2R |     14.46R |    `21.1R (21.2%)` | **`5.86`** `/ 2.86` |      57h |   `49.8%` (`317/636`) |     62.4% |   `46/60` (`76.7%`) |        -0.039R |
| **`3_225` (`12% / 27%`)** | 879 |    42.9% | **+328.4R** |     16.37R |    `22.7R (22.8%)` | `5.81 /` **`2.90`** |      63h |   `47.7%` (`300/629`) |     65.9% |   `47/60` (`78.3%`) |        -0.044R |
| `3_25` (`12% / 30%`)      | 844 |    40.0% |     +322.8R |     16.35R |    `22.8R (22.9%)` |    `5.64 / 2.84`    |      73h |   `46.1%` (`292/634`) |     60.8% |   `46/60` (`76.7%`) |        -0.043R |
| `3_3` (`12% / 36%`)       | 779 |    35.9% |     +326.1R |     16.42R |    `25.8R (25.9%)` |    `5.65 / 2.54`    |      94h |   `39.6%` (`237/599`) |     56.8% |   `44/60` (`73.3%`) |        -0.049R |

_(On `cap5`, Day WR is nearly identical — `55.6% / 52.0% / 49.6% / 47.3% / 46.4% / 40.4%` — and Green Months tick up by 1–2 months: `49 / 48 / 47 / 47 / 48 / 46` out of `60`.)_

---

## 2. `LOW+` Last-100-Trades Forensic Audit (`3_2`, `3L+3S`)

### 2.1 Last 100 `LOW+` Trades (`2026-08-29 .. 2026-12-24`) vs. `MED+`

| Slice (`3L+3S`)                  | Trades |       WR% |    NetR |        AvgR |     MaxDD |
| -------------------------------- | -----: | --------: | ------: | ----------: | --------: |
| `LOW+` (last 100)                |    100 |     49.0% | +41.09R |     +0.411R | **8.96R** |
| **`MED+` (same dates)**          |     64 | **54.7%** | +37.34R | **+0.584R** | **3.19R** |
| Added `LOW` / Rule-C rejects     |     43 |     41.9% |  +8.59R |     +0.200R |         — |
| `MED+` trades displaced by slots |      7 |         — |  +4.85R |           — |         — |

### 2.2 Rejected Sub-Bucket Breakdown (`cap0`, Unconfounded)

| Rejected Sub-Bucket                                      | 5y (`2022–2026`)         | `2026-H1`              | `2026-H2`              | Last-100 Span             |
| -------------------------------------------------------- | ------------------------ | ---------------------- | ---------------------- | ------------------------- |
| `score = 2 & retailTrapped = true` _(SL-cap downgrades)_ | `163 tr, 30.7%, -12.90R` | `28 tr, 21.4%, -8.51R` | `36 tr, 30.6%, -3.83R` | `23 tr, 30.4%, -2.55R`    |
| `score = 3 & retailTrapped = false` _(Rule C rejects)_   | `91 tr, 36.3%, -0.46R`   | `10 tr, 30.0%, -3.90R` | `3 tr, 33.3%, -0.48R`  | `2 tr, 0.0%, -2.47R`      |
| **`score <= 1` (lowest tier)**                           | `44 tr, 36.4%, +0.44R`   | `6 tr, 33.3%, -0.28R`  | `10 tr, 60.0%, +7.26R` | **`8 tr, 62.5%, +6.84R`** |
| **`score = 2 & retailTrapped = false`**                  | `110 tr, 33.6%, -6.28R`  | `24 tr, 41.7%, +3.78R` | `14 tr, 50.0%, +4.30R` | **`8 tr, 62.5%, +5.81R`** |

- **SL-cap downgrade hypothesis rejected:** `score = 2 & retailTrapped = true` lost money in every period (`-12.90R` 5y, `-2.55R` last 100). The entire `+8.59R` pop came from `16` bottom-tier non-trapped trades going `10/16` (`+12.65R`) after running `28%` WR (`-20.9R`) in `2022–2025`.
- **Full 5-year double penalty (`3L+3S`):** `401` added `LOW` trades ran `32.7%` WR (`-22.28R`, `-0.056R/tr`, `55.1R` standalone DD) AND displaced `88` genuine `MED+` trades (`45.5%` WR, `+30.30R`, `+0.344R/tr`), yielding a **`-52.58R`** net hit (`+248.6R` vs `+301.2R`), losing in **5 / 5** calendar years (incl. full `2026`: `+80.7R` vs `+89.8R`).
- **Rolling 100-trade base rate (`1,120` windows):** `LOW+` beat `MED+` in `21.5%` of rolling 100-trade spans, then won the _next_ 100 trades only `10.0%` (`15/150`) of the time (`-5.15R` avg vs `MED+`).

---

## 3. `18%` SL / `36%` TP Sweep (`Linked` & `Decoupled`) vs. `12%` Cap

Tested both **Linked** (moving `slUncapped` with `maxSl`) and **Decoupled** (keeping `slUncapped < 12%`) across Binance and blind Bybit-Exec (`2022–2026`, `3_2 MED+`, `3L+3S`):

| Venue & Config (`3L+3S`)             |     `N` |       WR% |                NetR |     FlatDD |  CompCal |    DaySh |   Worst Mo | Avg Hold |             H1 / H2 |
| ------------------------------------ | ------: | --------: | ------------------: | ---------: | -------: | -------: | ---------: | -------: | ------------------: |
| **Binance `12% / 24%` (current)**    | **904** | **45.0%** |        **+301.95R** | **14.46R** | **5.89** | **2.87** | **-6.27R** |  **57h** | **+153.6 / +148.4** |
| Binance `14% / 28%` (Linked)         |     907 |     43.7% |            +263.53R |     13.26R |     5.25 |     2.57 |     -7.29R |      66h |     +151.5 / +112.0 |
| Binance `16% / 32%` (Linked)         |     890 |     43.6% |            +257.71R |     15.30R |     4.47 |     2.56 |     -7.29R |      74h |     +143.6 / +114.1 |
| Binance `18% / 36%` (Linked)         |     873 |     44.3% | +272.09R (`-29.9R`) |     15.04R |     4.83 |     2.65 |     -7.29R |      80h |     +151.3 / +120.8 |
| Binance `18% / 36%` (Decoupled)      |     819 |     44.3% | +257.14R (`-44.8R`) |     15.29R |     4.51 |     2.57 |     -6.27R |      80h |     +141.4 / +115.7 |
| Binance `25% / 50%` (Linked)         |     851 |     43.5% |            +245.76R |     16.13R |     3.98 |     2.40 |     -7.29R |      96h |      +150.6 / +95.2 |
| **Bybit-Exec `12% / 24%` (current)** | **767** | **44.9%** |        **+252.16R** | **13.16R** | **5.04** | **2.66** | **-6.18R** |  **57h** | **+135.8 / +116.4** |
| Bybit-Exec `18% / 36%` (Linked)      |     733 |     43.5% | +213.85R (`-38.3R`) |     17.29R |     3.12 |     2.33 |     -8.36R |      88h |      +130.7 / +83.2 |
| Bybit-Exec `18% / 36%` (Decoupled)   |     698 |     43.7% | +208.54R (`-43.6R`) |     15.92R |     3.26 |     2.33 |     -8.36R |      85h |      +120.2 / +88.4 |

- **10,000 paired 7d block bootstraps `P(18% > 12%)`:** `16.1% NetR / 19.0% Sh` Binance Linked (`4.5% / 9.5%` Decoupled); `7.4% / 9.6%` Bybit-Exec Linked (`3.2% / 6.3%` Decoupled).
- **`2026` failure mechanism:** Hold time exploded `37h -> 94h`, clogging `3L+3S` slots (`191 -> 157` trades), dropping `2026` WR `50.8% -> 45.9%` (`+89.9R -> +49.4R`, `-40.5R`), worsening worst single-trade funding `-1.11R -> -1.56R`, while `61%` of `2026` trades still hit `18%` (`2026` median raw `3× ATR = 21.4%`). Only `2025` improved (`+39.7R -> +57.6R`).
- **Live bot breaks:** `18%` SL sits directly on `5x` isolated liquidation (`~18–19.2%`), and clearing Binance's buffered `$5.25` min notional within `+15%` risk-bump requires `$0.82` risk/trade (`$0.95` unbumped), breaking `$0.65` small-account floors.

---

## 4. `12%` Capped SL + Adaptive `6× ATR` TP (`maxTp` `27%` to Uncapped)

Tested `slPct = clamp(3×ATR, 2%, 12%)` paired with `tpPct = clamp(6×ATR, 4%, maxTp)` (`3L+3S MED+`):

| Config (`12%` SL Cap, `3L+3S MED+`) |    Bin NetR |     Bin `DD / CCal / Sh`     |  Bin `GrMo / DayWR`   | Byb-Exec NetR |    Byb `DD / CCal / Sh`    |  Byb `GrMo / DayWR`   |  Hold | Avg R:R |
| ----------------------------------- | ----------: | :--------------------------: | :-------------------: | ------------: | :------------------------: | :-------------------: | ----: | ------: |
| Fixed `3_2` (`24%`, `2.00R`)        |     +302.0R |     `14.5 / 5.89 / 2.87`     |    `46/60 · 49.8%`    |       +252.2R |    `13.2 / 5.04 / 2.66`    |    `41/60 · 48.3%`    |   57h |    2.00 |
| Adapt `TP <= 27%` (`<= 2.25R`)      |     +310.4R | `14.5 /` **`6.11`** `/ 2.90` |    `46/60 · 48.8%`    |       +255.4R | **`12.4 / 5.39`** `/ 2.64` |    `44/60 · 47.6%`    |   61h |    2.11 |
| Adapt `TP <= 30%` (`<= 2.50R`)      |     +308.3R |     `16.6 / 5.33 / 2.90`     |    `46/60 · 48.4%`    |       +253.1R |    `15.5 / 4.34 / 2.60`    |    `43/60 · 47.0%`    |   66h |    2.21 |
| Adapt `TP <= 36%` (`<= 3.00R`)      |     +326.7R |     `16.6 / 5.76 / 2.88`     |    `46/60 · 46.3%`    |       +261.2R |    `14.3 / 4.92 / 2.55`    |    `44/60 · 45.1%`    |   71h |    2.35 |
| _Adapt `TP Uncapped`_               |   _+273.3R_ |    _`16.6 / 4.51 / 2.40`_    |   _`45/60 · 43.5%`_   |     _+219.0R_ |   _`15.4 / 3.61 / 2.12`_   |   _`39/60 · 42.4%`_   | _89h_ |  _2.76_ |
| **Fixed `3_225` (`27%`, `2.25R`)**  | **+328.9R** |  `16.4 / 5.84 /` **`2.91`**  | **`47/60`** `· 47.5%` |   **+270.8R** | `15.2 / 4.83 /` **`2.68`** | **`44/60`** `· 46.8%` |   64h |    2.25 |
| Fixed `3_25` (`30%`, `2.50R`)       |     +325.4R |     `16.4 / 5.72 / 2.86`     |    `46/60 · 46.1%`    |       +274.2R |    `18.8 / 4.03 / 2.61`    |    `44/60 · 44.6%`    |   73h |    2.50 |
| Fixed `3_3` (`36%`, `3.00R`)        |     +328.5R |     `16.4 / 5.72 / 2.56`     |    `44/60 · 39.7%`    |       +279.3R |    `17.1 / 4.45 / 2.35`    |    `44/60 · 39.1%`    |   95h |    3.00 |

- **Verdict:** Leaving TP uncapped sets `60%–100%` targets in `2026` (`+56R` Bin, `+26R` Byb). `Adapt TP <= 36%` beats `18%/36%` by `+54.6R` Bin / `+47.4R` Byb, but **existing Fixed `3_225`** beats `Adapt TP <= 36%` on both venues (`+328.9R / 2.91 Sh` vs `+326.7R / 2.88 Sh` Bin; `+270.8R / 2.68 Sh` vs `+261.2R / 2.55 Sh` Byb, paired Bybit bootstrap `P(NetR>) = 83.9%` vs `64.5%`) because `3_225` harvests `+0.25R` on cleaner normal-ATR breakouts too, without breaking `BK3` binary or fixed-R:R health-monitor math.
