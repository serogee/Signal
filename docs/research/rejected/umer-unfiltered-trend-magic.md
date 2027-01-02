# Unfiltered Trend Magic (`2%` SL / `3%–6%` TP on Pumped Coins) — 5-Year `1m` Binance Audit

> **Date:** `2026-12-25`
> **Dataset:** `5` years of Binance USDT-M `1`-minute futures history (`2022-01` to `2026-11`, `12,614` point-in-time events, `639` symbols incl. delisted contracts, exact settled funding, bit-exact parity with [indicators.ts](../../../server/src/strategy/indicators.ts) and [trades.ts](../../../server/src/results/trades.ts): `0.05%` taker + `0.05%` slip on entry/SL, `0.02%` maker on TP), plus stratified Binance Vision `aggTrades` tick audit on ambiguous entry minutes.
> **Status:** **Rejected** (unfiltered 1m Trend Magic loses across every coin universe, SL/TP grid, and timeframe/multiplier combination; also documents the `20x` `+150% ROE` social-media survivorship illusion and V5 filter ablation).

---

## Executive Verdict

1. **Unfiltered `1m` Trend Magic ("enter at the cross, `2%` SL, `3%–6%` TP, no filters") is decisively invalid:** `0 / 52` universe × TP cells were positive, and losses actually accelerated on harder-pumped coins (`Pump_4h >= +30%`: `-2,950.1R`; `Pump_24h >= +50%`: `-2,695.6R`; `Daily_Top1_Gainer`: `-1,630.6R`).
2. **No parameter or coin-selection rescue exists without multi-timeframe filters:** `0 / 208` SL/TP pairs (`1.5%–10%` SL × `2%–20%` TP), `0 / 128` timeframe × multiplier combos (`1m/3m/5m/15m` × `Mult 1/3/5/10`), `0 / 33` ATR/TM-flip dynamic exits, and `0 / 60+` coin-selection feature buckets produced a durable unfiltered edge.
3. **`20x` `+150% ROE` PnL cards are a survivorship illusion:** At `20x` isolated, `+150% ROE` is just a `7.5%` move. In a `2,000`-follower simulation of the _losing_ unfiltered `2% / 7.5%` strategy (`-1,955.9R` overall), **`84.4%` of followers collect `>= 3` `+150% ROE` green cards by trade 20**, while **`70.0%–95.6%` blow up (`-90%`) by trade 100**.
4. **Where V5's actual Binance lift comes from:** Requiring `15m TM + 15m MACD + 1m MACD + macro` alignment turns `-340.2R` into `+93.7R` on `V5_Top1_Volatile` (`4% / 8%`), with the strongest filtered pools being **`Daily_Top1_Loser`** (`+128.1R` at `3%/6%`, `+117.4R` at `4%/8%`) and **`V5_Top1_Volatile`** (`+112.9R` at `4%/10%`) — _already-dumping / high-range_ coins rather than freshly pumped gainers (`-8.7R` to `-15.4R`). _(Note: V5 still failed cross-exchange Bybit validation in [robustness-checks.md](../v5/robustness-checks.md).)_

---

## 1. Pure Unfiltered `1m` Trend Magic (`2%` SL / `4%` TP, All Crosses in 24h)

`IS` = `2022–2024 H1`; `OOS` = `2024 H2–2026`; `0Fee` = funding only; `Amb%` = share of trades whose entry minute wicked past the `2%` SL without closing past it.

| Coin Selection Universe             | Events | Trades |   WR% |      NetR |   AvgR | `0Fee` NetR | IS (`22–24H1`) | OOS (`24H2–26`) |    Shorts |     Longs |  Amb% | Pos HY |
| ----------------------------------- | -----: | -----: | ----: | --------: | -----: | ----------: | -------------: | --------------: | --------: | --------: | ----: | -----: |
| `Majors_Control` (`BTC/ETH/SOL`)    |  1,792 |  3,396 | 36.1% |   -419.2R | -0.123 |     -112.1R |        -231.7R |         -187.5R |   -140.9R |   -278.3R |  0.6% | `1/10` |
| `Daily_Top1_Loser` (#1 24h dump)    |  1,787 | 10,818 | 33.7% |   -843.2R | -0.078 |      +94.2R |        -265.0R |         -578.2R |   -282.9R |   -560.3R | 12.0% | `0/10` |
| `V5_Top1_Volatile` (#1 24h swing)   |  1,783 | 13,486 | 33.0% | -1,291.3R | -0.096 |     -120.3R |        -645.5R |         -645.8R |   -630.0R |   -661.4R | 15.9% | `0/10` |
| `Daily_Top1_Gainer` (All, `>=$20M`) |  1,790 | 14,190 | 32.4% | -1,630.6R | -0.115 |     -395.1R |        -686.5R |         -944.0R |   -819.8R |   -810.8R | 16.7% | `0/10` |
| `Daily_Top1_Gainer` (`>= +40%`)     |    687 |  8,228 | 33.0% |   -796.6R | -0.097 |      -82.4R |        -165.0R |         -631.6R |   -431.4R |   -365.2R | 24.2% | `1/10` |
| `Pump_24h >= +50%` (intraday)       |  1,905 | 22,823 | 32.3% | -2,695.6R | -0.118 |     -708.2R |        -299.8R |       -2,395.8R | -1,391.9R | -1,303.7R | 24.3% | `0/10` |
| `Pump_4h >= +30%` (intraday)        |  1,954 | 23,201 | 32.0% | -2,950.1R | -0.127 |     -927.0R |        -224.6R |       -2,725.5R | -1,589.8R | -1,360.3R | 24.8% | `1/10` |
| `Pump_1h >= +20%` (intraday)        |  1,603 | 18,536 | 31.9% | -2,404.7R | -0.130 |     -787.6R |        -187.8R |       -2,216.9R | -1,292.2R | -1,112.5R | 24.9% | `0/10` |
| `Pump_1h >= +30%` (intraday)        |    497 |  6,482 | 31.1% | -1,006.9R | -0.155 |     -439.1R |         -64.0R |         -942.9R |   -477.8R |   -529.1R | 28.8% | `2/10` |
| `Pump_24h >= +100%` (intraday)      |     51 |    851 | 31.4% |   -125.1R | -0.147 |      -50.7R |         -17.2R |         -107.9R |    -59.8R |    -65.3R | 34.2% |  `0/6` |

- **All other TPs (`3%`, `6%`, `7.5%`) failed identically:** `Pump_24h >= +50%` lost `-3,292R` (`2/3`), `-2,696R` (`2/4`), `-1,993R` (`2/6`), `-1,956R` (`2/7.5`).
- **Microstructure breakdown on `2%` SL:** Median hold on `Pump_24h >= +50%` is `8` minutes (vs `12.4h` on BTC/ETH/SOL); `24%–34%` of trades wick past `2%` inside the entry minute (`aggTrades` tick audit: `~11%` instant SL, `~78%` survived minute, `~11%` hit TP); `20 bps` RT costs turn every loss into `-1.10R` (raising `2/4` BE WR to `36.2%`, `2/3` to `43.3%`), plus `p10` negative funding of `-0.44%` to `-0.66%` per settlement.
- **Exhaustive unfiltered sweeps:** `0 / 208` SL/TP pairs positive both sides (`0/208` longs; only `1/208` shorts barely positive at `10%/12%`: `+0.0024R/tr`, negative IS `-27.4R`); `0 / 128` TF × mult combos positive both sides; `0 / 21` ATR-scaled SL/TP; `0 / 12` opposite-TM-flip trailing; `0 / 60+` feature buckets across `4,836` deduplicated pumped coin-days.

---

## 2. `20x` Isolated Leverage / `+150% ROE` Follower Simulation (`2,000` Followers)

Simulated `2,000` followers trading consecutive stretches of the _losing_ unfiltered `Pump_24h >= +50%` (`2%` SL / `7.5%` TP, `-1,955.9R`, `21.0%` WR = `4,101` `+150% ROE` wins over 5y, max losing streak `44`) at `20x` isolated (`25%` equity margin/trade -> `-44%` margin per stop):

| Follower Horizon | Profitable | Up `>= +10R` | Median Net R | Top 5% (`P95`) | `>= 3` `+150% ROE` Cards |       Ruined (`-90%` at `20x`) |
| ---------------- | ---------: | -----------: | -----------: | -------------: | -----------------------: | -----------------------------: |
| `10` trades      |      34.1% |         3.5% |        -1.4R |          +8.2R |                **34.2%** |                           0.0% |
| `20` trades      |  **41.6%** |         9.2% |        -2.8R |         +11.6R |                **84.4%** |                           0.4% |
| `50` trades      |      34.2% |        14.0% |        -6.9R |         +20.1R |               **100.0%** |                      **28.9%** |
| `100` trades     |      29.9% |        14.1% |        -9.5R |         +24.1R |               **100.0%** | **70.0%** (`95.6%` worst-case) |

---

## 3. V5 Filter Ablation & Coin Selection Under Full V5 Filters (`4%/8%` & Optimal SL/TP)

### 3.1 Stepwise Filter Ablation (`V5_Top1_Volatile`, `4% / 8%`)

| Filter Stage                     |  Trades |       WR% |       NetR |       AvgR | Worst-Case |        IS |        OOS |     Pos HY |
| -------------------------------- | ------: | --------: | ---------: | ---------: | ---------: | --------: | ---------: | ---------: |
| Pure `1m` TM Cross (unfiltered)  |   7,070 |     33.7% |    -340.2R |     -0.048 |    -868.1R |   -160.6R |    -179.6R |     `4/10` |
| `+ 1m MACD` only                 |   6,574 |     34.0% |    -280.3R |     -0.043 |    -518.8R |   -193.2R |     -87.2R |     `3/10` |
| `+ 15m TM` only                  |   2,908 |     35.5% |     -18.8R |     -0.006 |    -186.0R |    +13.6R |     -32.4R |     `5/10` |
| `+ 15m TM & 15m MACD`            |   2,036 |     36.5% |     +34.5R |     +0.017 |     -69.2R |    +31.3R |      +3.2R |     `6/10` |
| `+ All 4 Tech Checks` (no macro) |     960 |     39.7% |    +100.8R |     +0.105 |     +81.1R |    +24.0R |     +76.8R |     `8/10` |
| **Full V5 (`4` tech + macro)**   | **597** | **41.7%** | **+93.7R** | **+0.157** | **+87.4R** | **+9.9R** | **+83.8R** | **`8/10`** |

### 3.2 Coin Selection & SL/TP Under Full V5 Filters (Binance Only)

| Coin Selection (Full V5 Filters)  | SL / TP    | Trades |   WR% |        NetR |       AvgR | `t`-stat |    Max DD |   `2×` Fee | Shorts / Longs   | Yearly (`22 / 23 / 24 / 25 / 26`)      |
| --------------------------------- | ---------- | -----: | ----: | ----------: | ---------: | -------: | --------: | ---------: | ---------------- | -------------------------------------- |
| `Daily_Top1_Loser` (#1 24h dump)  | `3% / 6%`  |  1,073 | 40.6% | **+128.1R** |     +0.119 |    +2.65 |     25.7R |     +67.3R | `+115.0 / +13.1` | `+1.6 / +25.7 / +15.3 / +28.3 / +57.2` |
| `Daily_Top1_Loser`                | `4% / 8%`  |    984 | 42.1% |     +117.4R |     +0.119 |    +2.53 |     22.4R |     +74.8R | `+120.9 / -3.5`  | `+5.2 / +23.2 / +2.3 / +44.3 / +42.4`  |
| `V5_Top1_Volatile` (#1 24h range) | `4% / 10%` |    584 | 38.4% | **+112.9R** | **+0.193** |    +2.74 | **14.6R** | **+87.4R** | `+89.6 / +23.3`  | `+11.6 / +6.0 / +2.7 / +39.9 / +52.6`  |
| `V5_Top1_Volatile`                | `4% / 8%`  |    597 | 41.7% |      +93.7R |     +0.157 |    +2.59 |     16.6R |     +68.3R | `+73.7 / +19.9`  | `+8.5 / +3.5 / +2.1 / +33.5 / +46.0`   |
| `V5_Top1_Volatile`                | `5% / 10%` |    559 | 42.8% |      +90.6R |     +0.162 |    +2.58 | **12.8R** |     +71.4R | `+67.3 / +23.3`  | `+10.0 / +4.7 / -1.1 / +44.1 / +32.8`  |
| `Pump_4h >= +30%`                 | `4% / 8%`  |    402 | 36.1% |      +17.0R |     +0.042 |    +0.59 |     18.1R |      -0.2R | `+21.1 / -4.0`   | `-5.3 / -1.2 / -9.8 / +10.9 / +22.3`   |
| `Daily_Top1_Gainer` (#1 24h pump) | `4% / 8%`  |    118 | 34.7% |   **-8.7R** |     -0.074 |    -0.56 |     14.8R |     -14.0R | `-16.7 / +8.0`   | `-6.0 / -2.8 / +0.8 / +0.9 / -1.7`     |
| `Pump_24h >= +50%`                | `4% / 8%`  |    229 | 32.3% |  **-15.4R** |     -0.067 |    -0.73 |     31.0R |     -25.4R | `-2.3 / -13.1`   | `-0.2 / +1.8 / -8.4 / +6.3 / -14.9`    |
| `Majors_Control` (`BTC/ETH/SOL`)  | `4% / 8%`  |    484 | 41.7% |  **-27.9R** |     -0.058 |    -0.86 |     34.1R |     -51.4R | `-1.6 / -26.3`   | `-16.6 / -10.1 / +1.3 / -6.5 / +4.1`   |
