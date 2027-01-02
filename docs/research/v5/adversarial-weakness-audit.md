# V5 Adversarial Weakness Audit & Brkt3 Filter Transfer Study (`2021–2026`)

> **Dates:** `2026-12-27` and `2026-12-31`
> **Datasets:** Updated 6-year zero-survivorship `V52` binary (`2021-01-01` to `2026-12-22`, `580` traded symbols, exact parity with `initialV5BacktestMemory()` in [backtest-sync.ts](../../../server/src/results/backtest-sync.ts)), cross-referenced with `.local/market_data/binance/` (`2022–2026`) and live server code.
> **Status:** Production risk diagnostic (explains why V5 is far weaker than `Brkt3`, proves V5's 1m/15m indicator adds zero timing alpha, and documents why retrofitting Brkt3 filters onto V5 is not worthwhile).

---

## Executive Verdict

1. **Updated 6-year `V52` (`2+2` live default) is statistically indistinguishable from luck (`t = 0.88, p = 0.381`)** with `+75.61R` total (`+0.0212R/trade`), `130.15R` MaxDD, `1,541` days underwater (~4.2 yrs), `-50.15R` across `2021–2023`, and only **`+8.5 bps`** extra round-trip slippage to breakeven.
2. **Spike #2 is severely negative EV:** The `808` trades added by `2+2` over `2+1` won `32.18%` and lost **`-66.83R`** (`-0.0827R/tr`, `p = 0.018`), negative in `5 / 6` years.
3. **V5's 1m/15m Trend Magic + MACD indicator has ~0 timing alpha:** Holding universe, `V50_SKIP`, macro filters, `retailTrapped`, `CTOI12M5`, and `3× ATR / 2R` stops constant, V5's indicator (`+0.155R/trade`, `38.95%` WR) performs **no better than entering at a completely random hour** (`+0.158R/trade`, `39.3%` WR), while Brkt3's `R24` breakout doubles expectancy (`+0.317R/trade`).
4. **Adopting Brkt3 filters (`Top-3 + V50 + RT + CTOI12M5`) rescues V5 on paper** (`+112R / 101R DD` -> `+134.7R / 37.0R DD` at 4%/8%, or `+130.0R / 17.0R DD` with `3× ATR / 2R`), **but 100% of that lift comes from Brkt3's filters, not V5**, while `Taker52`, `R24`, and `slUncapped` actively clash with V5's mid-range pullback entry mechanics.

---

## Part 1: 6-Year `V52` Adversarial Teardown (`2021-01-01 .. 2026-12-22`)

### 1.1 `2+2` (Live Default) vs. `2+1`

| Metric (6y, Net of Fees & Real Funding)  |                     `2+2` (Live Default) |                                `2+1` |
| ---------------------------------------- | ---------------------------------------: | -----------------------------------: |
| Trades / Win Rate (BE = `34.8%`)         |                         `3,565 / 35.57%` |                     `2,764 / 36.65%` |
| Total Net R (Price / Funding)            |         **`+75.61R`** (`+84.95 / -9.34`) |   **`+150.54R`** (`+158.92 / -8.38`) |
| Avg R/trade (`t`-stat, `p`-value)        | `+0.0212R` (`t = 0.88`, **`p = 0.381`**) | `+0.0545R` (`t = 1.97`, `p = 0.049`) |
| Daily Sharpe / Sortino / Calmar          |                  `0.333 / 0.300 / 0.581` |              `0.777 / 0.679 / 1.358` |
| Max Drawdown                             |     **`130.15R`** (`2021-01 -> 2022-10`) | **`110.87R`** (`2021-01 -> 2022-07`) |
| Longest Underwater                       |              **`1,541` days** (~4.2 yrs) |          **`1,308` days** (~3.6 yrs) |
| `2021–2023` / `2024–2026` Net R          |               **`-50.15R`** / `+125.76R` |           **`-22.19R`** / `+172.73R` |
| Deflated Sharpe (`M = 10 / 100 / 1,000`) |              `22.3% / 4.2% /` **`0.7%`** |         `62.8% / 26.2% /` **`8.6%`** |
| Extra RT Slippage to Breakeven           |                           **`+8.5 bps`** |                      **`+21.8 bps`** |
| Bootstrap `P(Losing 1y / 2y / 6y)`       |              **`37.2% / 33.4% / 22.2%`** |               `22.9% / 15.2% / 3.7%` |

### 1.2 Six Hard Failure Modes

1. **Spike #2 drag (`2+2`):** `SPIKE` trades net `-15.37R` (`1,231` tr, `34.44%` WR) vs `VOLATILE` `+90.98R`. Pure trade-set diff (`808` extra `2+2` trades) lost `-66.83R` (`2021 -5.2`, `2022 -13.5`, `2023 -0.2`, `2024 -11.5`, `2025 -40.9`, `2026 +17.1`).
2. **Concentration & zero cross-venue survival:** Removing the top `10` symbols (`2+2`) flips `+75.6R -> -36.5R`; removing the best `5` months flips it to `-28.4R` (`2+1`: top `20` symbols -> `-28.4R`; best `10` months -> `-44.5R`). Failed blind Bybit (`-37.9R`, `-46.9R` w/ funding; [robustness-checks.md](robustness-checks.md), [bybit-picks.md](bybit-picks.md)).
3. **`SHORT` & `DELISTED` dependency (`2+2`):** `LONG` lost `-43.76R` (`2,014` tr, `33.81%` WR) while `SHORT` earned `+119.38R` (`1,551` tr, `37.85%` WR, `p = 0.044`). Currently `TRADING` contracts netted **`-7.08R`** (`TRADING LONG -72.11R`), while `DELISTED`/`SETTLING` contributed `+82.69R`.
4. **Regime, volatility & hold-time blind spots (`2+2`):**
   - Slow bear/chop where macro filters sleep: `2022-02` went `5W / 39L` (`11.4%` WR, `-31.18R`); `2022-H1` lost `-85.41R` (`22.4%` WR).
   - High BTC realized vol (`> 48.5%` ann.): `-32.57R`; BTC 30d `< -10%`: `-10.92R` (`2+1 -18.27R`).
   - Calm alt days (`yesterday swing < 25%`): `1,558` trades (`44%`) lost **`-88.20R`** (`-0.0566R/tr`) vs `>= 25%` `+195.20R`.
   - Low-volume `$20M–$60M` alts: `664` trades lost `-9.84R` vs `>$120M` `+103.76R`.
   - Fast whipsaws (`hold < 4h`): `1,430` trades (`40%`) lost **`-243.77R`** (`25%–32%` WR) vs `>= 4h` `+319.38R`.
   - Stationary block bootstrap 1-year `DD[p90 / p95 / p99] = 64.7R / 74.4R / 97.0R`; worst rolling `365d` = `-101.4R`.
5. **Escalating short funding-drag tail risk:** `2+2` short funding drag accelerated from `-0.83R` (`24H2`) -> `-6.67R` (`25H1`) -> `-5.24R` (`26H1`) -> `-6.51R` (`26H2`, `8.6%` of shorts paid `> 0.10R` funding). Worst trade: `ENSOUSDT SHORT` (`2026-02-26`, `21.9h`) hit `+1.97R` TP, paid **`-2.189R`** funding, finished **`-0.22R`** net; `MASKUSDT SHORT` (`2025-06-07`) paid `-1.739R`, keeping `+0.23R`.
6. **Six live server implementation gaps:** (1) `fundingR: 0` hardcoded in [summary.ts](../../../server/src/results/summary.ts) and price-only `alertOf()`, (2) `CoinFeed` `2.1d / 5.2d` warmup vs `backtest-sync.ts` `4d / 45d` path-dependent `trendMagic` drift, (3) zero concurrency/same-side cap (`2+2` hit `11` open trades / `8` same-side, worst 7d `-20.46R`), (4) `readMarketBefore()` fail-open in `backtest-sync.ts` vs fail-closed in `replay.ts`, (5) `outcome()` in `follow.ts` only checks `close <= stopLoss` on the fill candle, (6) stale UI win-rate baselines (`0.37 / 0.36`).

---

## Part 2: Why Brkt3 Works While V5 Fails & V5-With-Brkt3-Filters Ablation (`2022–2026`)

### 2.1 Entry Timing Alpha Proof (Holding Universe, Filters & `3× ATR / 2R` Stops Constant)

On the exact same volatile coins (`2022–2026`), V5's fixed `4%` SL has a median width of only **`1.16×` 1h ATR(14)** on `2+2` (**`1.00×` ATR** on `2+1`; `p25 = 0.57–0.65× ATR`), giving `3×` higher fee/slippage drag in R-units than Brkt3's `10–12%` stop. Even after removing the `4%` stop flaw, V5's indicator fails the timing-alpha test:

| Entry Signal (`2022–2026` Binance, Top-3 `>= $50M`, Macro, `RT`, `CTOI12M5`, `3× ATR / 2R`, 1/sym) | Trades |        WR% |        NetR | AvgR / Trade |
| -------------------------------------------------------------------------------------------------- | -----: | ---------: | ----------: | -----------: |
| **Random hour entry** _(Placebo 2, [08a](../brkt/08a-brkt3-adversarial-forensics.md))_             |    849 |      39.3% |     +134.3R |  **+0.158R** |
| **V5 Trend Magic + MACD entry** _(re-simulated w/ `3× ATR / 2R`)_                                  |    837 |     38.95% |     +130.0R |  **+0.155R** |
| **Brkt3 `R24` rolling breakout** _(`3_2 MED+`, `cap5`)_                                            |    961 | **44.54%** | **+304.7R** |  **+0.317R** |

- Swapping V5's `4%` stop for `3× ATR / 2R` _without_ Brkt3 filters makes unfiltered V5 worse (`-0.9R`, or `-35.3R` deduped to 1/sym, `33.7%` WR), whereas raw unfiltered Top-3 `R24` breakouts earn `+0.111R/trade` (`+885R` over `7,952` trades).
- Mechanically, `setup.ts` arms LONGs on red 1m TM and SHORTs on green 1m TM: **`99.8%` (`3,246 / 3,252`) of V5 entries occur _inside_ the prior 24h range** right after counter-trend taker flow (median prior-1h taker buy ratio `48.5%` on LONGs, `50.8%` on SHORTs).

### 2.2 Causal Ablation: Applying Brkt3 Filters to V5 `2+2` (`2022–2026`, `lag = 1h`)

| Filter Applied to V5 (`2022–2026`)            |    Trades |        WR% |        NetR |        AvgR |     MaxDD | NetR / MaxDD |
| --------------------------------------------- | --------: | ---------: | ----------: | ----------: | --------: | -----------: |
| Baseline V5 `2+2` (`4%/8%`)                   |     3,252 |     35.98% |     +112.0R |     +0.034R |    101.0R |         1.11 |
| Drop `SPIKE` picks (`VOLATILE` only)          |     2,084 |     36.76% |     +120.3R |     +0.058R |     82.4R |         1.46 |
| `V50_SKIP` (`yestVol >= $50M`)                |     2,730 |     36.45% |     +131.4R |     +0.048R |     96.1R |         1.37 |
| _Base inside `Top-3 + V50` (`valid metrics`)_ |     2,014 |     36.94% |     +127.8R |     +0.064R |     77.5R |         1.65 |
| `+ retailTrapped` (`glob_acc`)                |     1,463 |     37.39% |     +115.9R |     +0.079R |     47.4R |         2.45 |
| `+ CTOI12M5` (`12h OI >= -5%`)                |     1,373 |     38.46% |     +151.2R |     +0.110R |     61.0R |         2.48 |
| `+ USDOI12 >= -5%`                            |     1,237 |     38.72% |     +150.3R |     +0.122R |     52.5R |         2.86 |
| **`+ RT + CTOI12M5` (V5 `4%/8%` stops)**      | **1,040** | **39.04%** | **+134.7R** | **+0.130R** | **37.0R** |     **3.64** |
| `+ RT + CTOI12M5 + Taker52` (V5 `4%/8%`)      |       182 |     41.76% |      +38.4R |     +0.211R |      7.8R |         4.94 |
| **`+ RT + CTOI12M5` + `3× ATR / 2R` (1/sym)** |   **837** | **38.95%** | **+130.0R** | **+0.155R** | **17.0R** |     **7.65** |

- **Clashing Brkt3 filters:** `Taker52` kills `84%` of V5 trades (`1,040 -> 182`); `R24` kills `99.8%` (`6 / 3,252`); `slUncapped` (`< 12%`) works backwards on fixed `4%` stops (calmer `< 12%` coins lost `-3.4R`, wilder `>= 12%` made `+115.4R`).
- **Conclusion:** Retrofitting Brkt3 filters onto V5 creates a weaker, zero-timing-alpha duplicate of Brkt3 on the exact same coins and regime. For genuine diversification alongside Brkt3, use uncorrelated cross-venue sleeves (`M5a` or `SC7e` in [manual-alpha-bybit-validation.md](../candidates/manual-alpha-bybit-validation.md)) rather than V5.
