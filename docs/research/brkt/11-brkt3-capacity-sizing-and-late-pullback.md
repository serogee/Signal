# Brkt3 Late-Pullback Entry, Joint Breakage, Sizing & Capacity Audit

> **Dates:** `2026-12-27` to `2026-12-28`
> **Window:** `2022-01-01` through `2026-12-20` / `2026-12-24 UTC` (`Brkt3 3_2 MED+`, Binance clean-room + bundled `v0.6.2` `3L+3S` trade set + Bybit-Exec).
> **Status:** Production operational & risk-sizing audit (informed PR #100 late-pullback unlock, `Flat 1.0%` portfolio sizing default, `4x/5x` isolated leverage guidance, and retail capacity bounds).

---

## Executive Verdict

1. **Late-pullback manual entry (`[-0.50R .. 0R]`):** Confirmed across `961` Brkt3 trades with a sharp structural cliff at `-0.50R`. Shallow late pullbacks (`2h–12h` missed-alert arrival) deliver `+0.317R/trade` (`+84.6R`, `P(>0) = 99.8%`, survives `3×` fees), while deep pullbacks `< -0.50R` are overwhelmingly failed breakouts (`-0.418R` to `-1.126R`). Validated `[-0.50R .. 0R]` strictly beats `[-0.25R .. 0R]`.
2. **Joint parameter breakage (`480`-combo simultaneous failure grid):** `0 / 480` joint worlds lost money across Binance, Binance Tiered Slippage, and Bybit-Exec. Even if all 4 fragile knobs (`Taker52`, `OI12`, `Alt14`, `BTC7`) break simultaneously, 1-year `P(Loss)` stays `1.2%–3.8%` (`< 1%` over 2–3 years) — though turning all 4 off raises 1y `P(DD >= 22R)` from `2.1%` to `30.6%`. Real loss risk (`57%–64%`) only occurs if `globAcc` retail-trapping itself inverts. Even a moderately broken `Brkt3 (3L+3S)` still beats unbroken `Brkt2 (v0.5.0)` across Binance Tiered Slippage and Bybit (`P(Brkt3 > Brkt2 Sh) = 98.7%–99.6%`).
3. **Portfolio sizing & leverage (`906` bundled `3L+3S` trades):** **Flat `% of portfolio` (`Variable risk = OFF`) at `1.0%` (aggressive `1.5%`, hard max `2.0%`)** strictly dominates Constant Risk and Variable Risk (`0.75x MED / 1.25x HIGH` hurts because `MED` earns `+0.351R` vs `HIGH` `+0.312R`). `3x–5x` isolated leverage has `0%` drag on returns (`0 / 906` margin-blocked trades at `3x` up to `1.5%` risk).
4. **Crowding & notional capacity:** Practical edge on Binance starts decaying around `~$250k` coordinated notional/trade, erodes heavily at `~$500k–$1M`, and breaks down past `~$1.5M–$3M` due to the thin `p05–p10` entry 15m liquidity tail (`$346k–$677k` 15m quote volume).

---

## 1. Late-Pullback Manual Entry Audit (`961` Brkt3 `3_2 MED+` Trades)

Tested entering after the `60m` late window when live price offers a price at or better than the original signal entry (`real settled funding` from late entry to exit, stop-first exits, `12/20 bps` costs, `2×`/`3×` fee stress).

### 1.1 Expectancy by Pullback Depth (Single Random Arrival in `2h–12h`, Real Funding)

| Pullback Depth vs. Original Entry | `N` | Signal TP/SL (`WR%` / `AvgR` / `PF`) | Chase TP/SL (`WR%` / `AvgR` / `PF`) |  Bootstrap `P(>0)` |
| --------------------------------- | --: | ------------------------------------ | ----------------------------------- | -----------------: |
| Deep `[-0.95 .. -0.70R)`          |  12 | `0.0%` / **-1.126R** / `0.00`        | `25.0%` / **-0.266R** / `0.66`      |   `0.0%` / `19.6%` |
| Mid-deep `[-0.70 .. -0.50R)`      |  40 | `10.0%` / **-0.418R** / `0.56`       | `35.0%` / `+0.043R` / `1.07`        |  `10.5%` / `56.7%` |
| **Shallow `[-0.50 .. -0.25R)`**   | 102 | `27.5%` / **+0.238R** / `1.32`       | `41.2%` / **+0.220R** / `1.37`      |  `87.9%` / `93.4%` |
| **Near-entry `[-0.25 .. 0.00R]`** | 193 | `42.0%` / **+0.398R** / `1.67`       | `45.1%` / **+0.322R** / `1.58`      | `100.0%` / `99.9%` |

- **By fixed horizon (`Signal TP/SL`, real funding):**
  - `+1h`: shallow `422` tr `+0.25R` (Chase `+0.22R`) vs deep `31` tr `+0.58R`.
  - `+2h`: shallow `378` tr `+0.27R` (`+101.2R`, `PF 1.41`, `P(>0) = 99.9%`) vs deep `41` tr `-0.23R`.
  - `+4h`: shallow `317` tr `+0.30R` vs deep `54` tr `+0.53R`.
  - `+6h`: shallow `263` tr `+0.33R` (`+84.6R`, `DD 14.1R`) vs deep `72` tr `+0.03R`.
  - `+12h`: shallow `194` tr `+0.37R` (`+71.8R`, `DD 11.5R`) vs deep `51` tr `-0.40R`.
  - `+24h`: shallow `99` tr `+0.71R`.

### 1.2 Cutoff Comparison (`Random 2h–12h` Late Arrival, Real Funding, `1×` Fees)

| Cutoff              | Mode       |     `N` |       WR% |       NetR |       AvgR |       PF |    FlatDD | Worst Yr (`2024`) |   `P(>0)` |
| ------------------- | ---------- | ------: | --------: | ---------: | ---------: | -------: | --------: | ----------------: | --------: |
| `[-0.25 .. 0R]`     | Signal     |     181 |     37.6% |     +43.0R |     +0.237 |     1.38 |     17.7R |            -12.4R |     97.4% |
| **`[-0.50 .. 0R]`** | **Signal** | **267** |     36.3% | **+84.6R** | **+0.317** | **1.49** | **15.1R** |         **-8.3R** | **99.8%** |
| `[-0.25 .. 0R]`     | Chase      |     181 |     40.9% |     +36.9R |     +0.204 |     1.34 |     14.7R |             -9.4R |     96.8% |
| **`[-0.50 .. 0R]`** | **Chase**  | **267** | **43.4%** | **+74.8R** | **+0.280** | **1.49** | **10.1R** |         **-3.8R** | **99.9%** |

- **Fee stress on `[-0.50R .. 0R]` Signal (`2h–12h`):** `2×` fees `+78.1R` (`+0.292R/tr`, `P(>0) = 99.4%`); `3×` fees `+71.5R` (`+0.268R/tr`, `99.1%`); `H1 +52.3R / H2 +32.3R`; `4/5` green years (`2022 +32.8`, `2023 +24.7`, `2024 -8.3`, `2025 +15.8`, `2026 +19.6`).
- **First post-`1h` pullback touch across all `961` trades:** Option 2 (`[-0.50R .. 0R]`) earned `+221.0R` (`N = 670`, `+0.330R/tr`, `PF 1.52`, `DD 18.9R`, `H1 +135.3 / H2 +85.7`), beating Option 1 (`[-0.95R .. 0R]`, `+216.7R`, `DD 20.7R`).
- **Note on `27.5%` WR in `[-0.50 .. -0.25R)`:** Under Signal TP/SL, entering `-0.35R` closer to SL creates a `~3.6R` payoff (`22%` break-even WR), so `27.5%` WR yields `+0.238R/tr`; under Chase TP/SL (fixed `2R`), the same bin runs `41.2%` WR (`+0.220R/tr`).

---

## 2. Joint Parameter Breakage & Brkt2 vs. Brkt3 Comparison

### 2.1 Simultaneous Breakage Grid (`480` Joint Worlds on `cap3s`)

Swept all `480` combinations of `Taker ∈ {OFF, 0.515, 0.52, 0.525, 0.53, 0.54}` × `OI_lb ∈ {OFF, 6h, 12h, 24h}` × `Alt14 ∈ {±6%, ±8%, ±10%, ±14%, OFF}` × `BTC7 ∈ {-3%, -5%, -8%, OFF}`:

- **Binance (`12/20 bps`):** `0 / 480` lose money (worst combo `+95.5R`, `DaySh 1.23`, median `2.11`).
- **Binance Tiered Slippage:** `0 / 480` lose money (worst `+85.3R`, `DaySh 1.01`, median `1.90`).
- **Bybit-Exec:** `0 / 480` lose money (worst `+49.6R`, `DaySh 0.69`, median `2.02`).

| Breakage Scenario (`3_2 MED+`, `3L+3S`)                                |   `N` |      NetR |       AvgR |     DaySh | TieredSlip Sh |  Bybit Sh |
| ---------------------------------------------------------------------- | ----: | --------: | ---------: | --------: | ------------: | --------: |
| Production baseline                                                    |   903 |   +301.4R |     +0.334 |      2.86 |          2.68 |      2.74 |
| All 4 fragile knobs die (`Tkr+OI+Alt14+BTC7 = OFF`)                    | 1,848 |   +295.1R |     +0.160 |      1.96 |          1.70 |      2.13 |
| Moderate joint miss (`Tkr .525 + OI 6h + Alt ±8% + BTC -7%`)           |   979 |   +259.5R |     +0.265 |      2.30 |          2.10 |      2.10 |
| **Extreme worst joint cliff** (`Tkr .53 + OI 24h + Alt ±6% + BTC -3%`) |   528 |   +118.2R |     +0.224 |      1.49 |          1.33 |      1.28 |
| _Contrast: Drop Rule C / `globAcc` (`LOW+`)_                           | 1,215 |   +246.8R |     +0.203 |      2.06 |          1.84 |      1.86 |
| _**Contrast: `globAcc` inverts (retail NOT trapped)**_                 |   258 | **-3.0R** | **-0.012** | **-0.06** |     **-0.18** | **-0.33** |

#### Forward Probability of Loss (`3L+3S` + Tiered Slippage, `10,000 × 7d` Block Bootstrap)

| Stress Case                                   | 1y `P(Loss)` | 1y `P(DD >= 22R)` | 1y Median | 2y `P(Loss)` | 3y `P(Loss)` |
| --------------------------------------------- | -----------: | ----------------: | --------: | -----------: | -----------: |
| **Baseline** (`DaySh 2.68`)                   |     **0.3%** |              2.1% |    +56.3R |     **0.0%** |     **0.0%** |
| **Moderate joint miss** (`DaySh 2.10`)        |     **1.2%** |              4.1% |    +47.3R |     **0.1%** |     **0.0%** |
| **All 4 fragile knobs `OFF`** (`DaySh 1.70`)  |     **3.8%** |         **30.6%** |    +51.4R |     **0.6%** |     **0.2%** |
| **Extreme simultaneous cliff** (`DaySh 1.33`) |     **9.5%** |              3.4% |    +20.6R |     **3.4%** |     **1.1%** |
| **50% structural alpha decay** (`AvgR +0.15`) |     **8.8%** |             14.9% |    +28.1R |     **2.6%** |     **0.9%** |
| **75% structural alpha decay** (`AvgR +0.07`) |    **24.6%** |             30.3% |    +13.9R |    **15.8%** |    **12.0%** |
| **`globAcc` inverts**                         |    **57.4%** |              7.2% | **-2.1R** |    **60.5%** |    **63.8%** |

### 2.2 Head-to-Head: Brkt2 (`v0.5.0`) vs. Brkt3 (`3L+3S`)

| Strategy                                           |   `N` |   WR% |    NetR |   AvgR |    FlatDD |  CompCal |    DaySh | TierSlip Sh | Bybit Sh |
| -------------------------------------------------- | ----: | ----: | ------: | -----: | --------: | -------: | -------: | ----------: | -------: |
| Brkt2 (`v0.5.0`, `cap5`)                           | 1,207 | 41.3% | +262.1R | +0.217 |     25.1R |     2.89 |     2.02 |        1.81 |     1.85 |
| Brkt2 (`v0.5.0`, `3L+3S`)                          | 1,108 | 40.7% | +224.5R | +0.203 |     25.9R |     2.31 |     1.90 |        1.69 |     1.77 |
| Brkt3-Core (`R24+V50+RuleC`, no Tkr/OI, `3L+3S`)   | 1,281 | 41.8% | +302.9R | +0.236 |     22.2R |     3.91 |     2.42 |        2.21 |     2.21 |
| Brkt3-NoTaker (`R24+V50+OI+RuleC`, `3L+3S`)        | 1,065 | 43.3% | +305.0R | +0.286 |     17.3R |     4.99 |     2.77 |        2.57 |     2.57 |
| **Brkt3 (`3L+3S` prod)**                           |   903 | 45.1% | +301.4R | +0.334 | **14.5R** | **5.87** | **2.86** |    **2.68** | **2.74** |
| Brkt3 (`3L+3S`, 4 fragile knobs moderately broken) |   979 | 43.0% | +259.5R | +0.265 |     14.9R |     4.62 |     2.30 |    **2.10** | **2.10** |

- Paired `10,000`-trial 7d block bootstrap `P(Brkt3 3L+3S > Brkt2 cap5)`: **Binance Tiered Slippage `P(DaySh) = 98.7%`** (`95% CI: [+0.12, +1.66]`, `P(CompCal) = 94.3%`); **Bybit-Exec `P(DaySh) = 99.2%`** (`95% CI: [+0.16, +1.61]`). Vs. Brkt2 `3L+3S`: `99.5%` Binance / `99.6%` Bybit.
- Forward 1y `P(DD >= 22R)` under Tiered Slippage: Brkt2 `cap5` `18.5%` (`P95 DD 29.1R`) vs Brkt3 `3L+3S` `2.1%` (`P95 DD 18.8R`).

---

## 3. Portfolio Sizing, Leverage, Micro-Account & Cycle Regimes (`N = 906`, Bundled `3_2 3L+3S`)

All equity simulations size realistically at each trade's **entry-time equity** (`openedAt`).

### 3.1 Why Variable Risk (`0.75x MED / 1.25x HIGH`) Hurts `MED+`

| Tier in `3L+3S MED+` (`N = 906`)    |   `N` (Share) |   WR% |    NetR |       AvgR |   PF |    H1 / H2 AvgR |
| ----------------------------------- | ------------: | ----: | ------: | ---------: | ---: | --------------: |
| **`MED` (`3/5` + `retailTrapped`)** | 473 (`52.2%`) | 45.5% | +166.1R | **+0.351** | 1.64 | +0.440 / +0.294 |
| **`HIGH` (`4–5/5`)**                | 433 (`47.8%`) | 44.6% | +135.1R | **+0.312** | 1.55 | +0.291 / +0.340 |

Because Rule `C` enforces `retailTrapped = true` on `MED`, `MED` slightly outperforms `HIGH`; Variable Risk down-weights the stronger half and adds variance.

### 3.2 All 4 Sizing Regimes Head-to-Head (5-Year Raw Backtest)

| Sizing Regime                                    | Avg Risk / Trade |     5y Final |       CAGR |    Max DD |   Calmar |    DaySh | Worst Mo | Peak Gross Lev |
| ------------------------------------------------ | ---------------: | -----------: | ---------: | --------: | -------: | -------: | -------: | -------------: |
| Constant Risk (Flat `1.0x` @ `1.0%` init)        |    `1.00%` fixed |      `4.01x` |     +32.2% |  `14.5%`* |     4.15 |     2.85 |    -6.3% |          1.12x |
| Constant Risk (Flat `1.0x` @ `2.0%` init)        |    `2.00%` fixed |      `7.02x` |     +47.9% |  `28.9%`* |     3.60 |     2.85 |   -12.5% |          1.78x |
| Variable Constant (`0.75/1.25` @ `1.0%`)         |    `0.99%` fixed |      `3.93x` |     +31.6% |  `15.5%`* |     3.62 |     2.70 |    -7.3% |          1.12x |
| **% of Portfolio** (Flat `1.0x` @ `0.5%` eq)     |       `0.50%` eq |      `4.36x` |     +34.4% |      7.0% |     4.90 |     2.84 |    -3.1% |          0.75x |
| **% of Portfolio** (Flat `1.0x` @ **`1.0%` eq**) |       `1.00%` eq | **`17.77x`** | **+78.1%** | **13.6%** | **5.74** | **2.84** |    -6.2% |          1.49x |
| **% of Portfolio** (Flat `1.0x` @ **`1.5%` eq**) |       `1.50%` eq |     `67.99x` |    +133.2% |     19.9% |     6.69 |     2.83 |    -9.2% |          2.24x |
| **% of Portfolio** (Flat `1.0x` @ `2.0%` eq)     |       `2.00%` eq |    `244.47x` |    +201.5% |     25.9% |     7.79 |     2.82 |   -12.1% |          2.98x |
| **% of Portfolio** (Flat `1.0x` @ `3.0%` eq)     |       `3.00%` eq |     `2,644x` |    +386.1% |     36.9% |    10.47 |     2.81 |   -17.8% |          4.46x |
| Variable % Port (`0.75/1.25` @ `1.0%` eq)        |       `0.99%` eq |     `16.31x` |     +75.1% |     14.5% |     5.17 |     2.69 |    -7.1% |          1.56x |
| Variable % Port (`0.75/1.25` @ `2.0%` eq)        |       `1.98%` eq |    `203.08x` |    +190.4% |     27.2% |     7.00 |     2.67 |   -13.9% |          3.12x |

_\*Constant-risk DD shown as `%` of initial capital (`14.46R × risk%`)._

### 3.3 Realistic Live Compounding (`-0.10R/trade` Haircut -> `AvgR +0.23R`, `10,000 × 7d` Block Bootstrap)

Discrete Full-Kelly is `16.5%` raw / `11.1%` live-haircut (`1/4 Kelly = 2.8%`, `1/8 Kelly = 1.4%`). Historical worst streaks: `-8.80R` (7d) and `-13.44R` (30d).

| % of Portfolio (Live Haircut, Flat `1.0x`) |    5y Final |  Live CAGR | Hist DD | Peak Lev | 1y P95 DD | 5y P95 DD | 5y `P(DD >= 30%)` | 5y `P(DD >= 40%)` | 5y `P(DD >= 50%)` |
| ------------------------------------------ | ----------: | ---------: | ------: | -------: | --------: | --------: | ----------------: | ----------------: | ----------------: |
| `0.5%` / trade                             |     `2.78x` |     +22.8% |    8.5% |    0.75x |     10.6% |     14.6% |              0.0% |              0.0% |              0.0% |
| **`1.0%` / trade (sweet spot)**            | **`7.27x`** | **+48.9%** |   16.4% |    1.50x | **20.3%** |     27.4% |              2.3% |              0.1% |              0.0% |
| `1.25%` / trade                            |     `11.5x` |       +63% |   20.1% |        — |     24.8% |         — |             10.2% |              0.9% |                 — |
| **`1.5%` / trade (aggressive sweet spot)** |    `17.92x` |     +78.5% |   23.8% |    2.24x |     29.1% |     38.6% |             26.0% |              3.6% |              0.4% |
| `2.0%` / trade (hard ceiling)              |    `41.73x` |    +111.4% |   30.7% |    2.98x |     37.1% |     48.4% |             66.5% |             20.2% |              3.6% |
| `3.0%` / trade (danger zone)               |    `191.4x` |    +187.0% |   43.0% |    4.47x |     51.0% |     64.2% |             98.9% |             76.2% |             34.4% |

- **Year-by-year live-haircut returns (`1.0%` / `1.5%` portfolio, `~+42.1R/yr`):** `2022` `+36.7R` (`+41.8%` / `+66.6%`), `2023` `+60.3R` (`+77.6%` / `+131.8%`), `2024` `+22.2R` (`+21.5%` / `+31.2%`), `2025` `+21.0R` (`+20.6%` / `+30.2%`), `2026` `+70.4R` (`+96.9%` / `+171.2%`).

### 3.4 Isolated Leverage & `$29` Micro-Account Floor (`N = 906`)

Because position size is fixed by `Risk / SL%`, leverage does not change PnL, fees, or funding — only margin locked and isolated liquidation buffer:

| Isolated Leverage |     Approx. Liq Dist | Safe vs `12%` Max SL?                                                  | Peak Margin (`3L+3S` @ `1.0% / 1.5% / 2.0%`) |
| ----------------: | -------------------: | ---------------------------------------------------------------------- | -------------------------------------------- |
|              `3x` |               `~31%` | Very safe (`0 / 906` blocked at `1.0%–1.5%`; `1 / 906` >90% at `2.0%`) | `49.8%` / `74.6%` / `99.4%`                  |
|              `4x` |               `~23%` | Safe (big cushion)                                                     | `38%` / `56%` / `75%`                        |
|              `5x` |             `~18.4%` | Tighter cushion against extreme wicks                                  | `30%` / `45%` / `60%`                        |
|     `7x` / `10x+` | `~13.1%` / `<= 9.2%` | Unsafe / broken on `12%` SL                                            | `21%–30%`                                    |

- **`$29` micro-account with `max($0.60, 1% equity)` at `3x` isolated (`0 / 906` margin-blocked):** Under `-0.10R` haircut, 5y progression `$29 -> $51.03 -> $92.17 -> $112.01 -> $135.24 -> $266.14` (5,000-trial bootstrap 1y median `$54`, 10th–90th pct `$38–$72`, `2.3%` chance of 1y loss; `< 1%` chance of dipping below `$15`). Raw backtest 5y: `$29 -> $649.09`.

### 3.5 BTC Market-Cycle Regimes & Drawdowns (`3L+3S MED+`)

| Real Market Phase                    | `N` |   WR% |   NetR | Shorts / Longs  | Backtest DD | Live Haircut DD | Max Streak | Longest UW |
| ------------------------------------ | --: | ----: | -----: | --------------- | ----------: | --------------: | ---------: | ---------: |
| 2022 Bear Crash (`Jan–Nov 22`)       | 139 | 46.0% | +50.3R | +30.6R / +19.8R |        9.3R |           10.2R |          9 |       3 mo |
| 2023 Recovery/Chop (`Dec 22–Sep 23`) | 161 | 44.1% | +53.2R | +38.6R / +14.6R |   **14.5R** |           15.9R |     **14** |       3 mo |
| ETF Bull Run (`Oct 23–Mar 24`)       |  81 | 40.7% | +17.5R | -7.6R / +25.1R  |       14.3R |       **17.5R** |          9 |       3 mo |
| Mid-Cycle Chop (`Apr–Oct 24`)        | 126 | 48.4% | +55.5R | +33.0R / +22.4R |        8.2R |            9.6R |          6 |       1 mo |
| Vertical Mania (`Nov–Dec 24`)        |  25 | 32.0% |  -1.5R | +3.6R / -5.1R   |        7.3R |            8.6R |          7 |       2 mo |
| 2025 Pullbacks/Chop (`Jan–Dec 25`)   | 184 | 41.3% | +40.8R | +5.4R / +35.4R  |       11.4R |           16.0R |          9 |     3.5 mo |
| 2026 Cycle (`Jan–Dec 26`)            | 190 | 50.0% | +85.4R | +70.3R / +15.1R |        5.6R |            6.1R |          5 |       1 mo |

- Expectancy by BTC 30d trend is nearly invariant: Bear (`< -10%`, `N=150`): `44.7% WR / +0.314R`; Sideways (`-10%..+10%`, `N=594`): `44.4% WR / +0.315R`; Bull (`> +10%`, `N=217`): `44.7% WR / +0.324R`.

---

## 4. Strategy Capacity & Crowding Wall (`N = 937` Replicated Trades)

### 4.1 Actual Entry Liquidity Distribution (`2025–2026`, `n = 373`)

Even with `V50_SKIP` (`$50M+` yesterday volume, median `$331M/day`), actual entry-bar liquidity is thin in the lower decile:

| Actual `Brkt3` Trade Liquidity (`2025–2026`) |        `p05` |        `p10` | Median (`p50`) |
| -------------------------------------------- | -----------: | -----------: | -------------: |
| Entry `1h` quote volume                      |     `$1.15M` |     `$2.14M` |      `$12.47M` |
| Entry `15m` quote volume                     |  **`$346k`** |  **`$677k`** |   **`$3.81M`** |
| Open Interest at signal (`oi_usd`)           | **`$4.19M`** | **`$5.47M`** |  **`$15.03M`** |

### 4.2 Square-Root Market Impact Replay (`Baseline: +297.50R, DaySh 2.88`)

Modeled `delta_p ~ eta * sigma * sqrt(Q / V)` on entry + `1.5×` SL / `0.3×` TP legs:

| Coordinated Notional `Q` / Trade | Median 15m Vol Share (`p10`) | Median OI Share (`p10`) | 5-Min Sync Bots (`DaySh / NetR`) | 15-Min Spread (`DaySh / NetR`) |
| -------------------------------: | ---------------------------: | ----------------------: | -------------------------------: | -----------------------------: |
|                          `$100k` |             `2.6%` (`14.8%`) |         `0.7%` (`1.8%`) |                 `2.18` / `+227R` |                              — |
|                          `$250k` |             `6.6%` (`36.9%`) |         `1.7%` (`4.6%`) |                 `1.59` / `+168R` |               `2.06` / `+215R` |
|                      **`$500k`** |        **`13.1%` (`73.9%`)** |     **`3.3%` (`9.1%`)** |              **`0.78` / `+85R`** |           **`1.55` / `+164R`** |
|                      **`$1.0M`** |       **`26.2%` (`147.7%`)** |    **`6.7%` (`18.3%`)** |             **`-0.50` / `-59R`** |            **`0.68` / `+75R`** |
|                          `$2.5M` |           `65.6%` (`369.3%`) |       `16.6%` (`45.7%`) |                `-2.82` / `-437R` |              `-1.25` / `-157R` |

- **Equivalent headcount (at `12%` median SL, `1R ≈ 8.3×` notional):**
  - `$10` risk (`$1k` acct @ `1%`, `~$83` notional): `~3,000` (decay) / `~6,000–12,000` (heavily eroded) / `~18,000–36,000` (dead).
  - `$100` risk (`$10k` acct @ `1%`, `~$833` notional): `~300` / `~600–1,200` / `~1,800–3,600`.
  - `$500` risk (`$50k` acct @ `1%`, `~$4,167` notional): `~60` / `~120–240` / `~360–720`.
  - `$2,500` risk (`$250k` acct @ `1%`, `~$20,833` notional): `~12` / `~24–48` / `~72–145`.
- **Three non-slippage crowding killers:** (1) identical stops stacked at exact `12.00%` (`>75%` of `2025–2026` trades), (2) crowded short funding drag (`-0.0521R/trade` in `2026-H2`), and (3) predictable `:00:00 UTC` order sweeps inviting front-running. Staggering entries across 15–60m, adding slight stop jitter, and splitting across Binance + Bybit roughly `1.5–2×` capacity.
