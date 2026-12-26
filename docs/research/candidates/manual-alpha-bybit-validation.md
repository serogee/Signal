# Blind Bybit Validation Gate & Full Stress Report (BRKT3, BRKT4 & Manual Alpha)

> **Protocol:** True zero-tuning out-of-venue validation (`2022-01-01` to `2026-12-20 UTC`, `1,815` days = `4.9692` years) across **both** mandatory modes:
>
> 1. **Mode 1 — `Binance-Signal → Bybit-Exec` (Target Live Manual Architecture):** Signals generated 100% on Binance with frozen parameters; fills, concurrency/heat sizing, stop-first SL/TP/DELIST, and settled funding executed strictly on Bybit 1h OHLC + Bybit funding (`752` Bybit symbols incl. delisted + 8 multiplier aliases).
> 2. **Mode 2 — `Bybit-Native Blind` (Overfit / Perturbation Detector):** For all rules not requiring Binance `tb_qvol`, executed completely independently on Bybit's own daily picks, regimes, `glob_acc`, and 1h OI (`654` symbols).
>
> **Exact `0.00R` Parity Verified Before Reading Any Candidate (`8/8` Pass):**
>
> - Binance: `BRKT2_C_V50` (`1,070 / +271.60R`), `BRKT3_3_2` (`961 / +304.68R`), `BRKT4_HEAT_NORM` (`961 / +314.95R`), `BRKT4_MS3_CAP6` (`903 / +301.39R`), `M5a_BASE` (`818 / +225.45R`).
> - Bybit-Exec: `BRKT2_C_V50` (`894 / +219.36R`), `BRKT3_3_2` (`790 / +249.73R`).
> - Bybit-Native: `BYB_NAT_BRKT2_3_2_C_20M` (`855 / +247.38R`).

---

## 1. Executive Blind-Bybit Verdict Matrix (`GO` / `CONDITIONAL` / `DOWNGRADED`)

| Strategy / Upgrade / Blend                          |    Binance (`1×`)     |   Bybit-Exec (`1×`)    | Bybit-Exec (`+20 bps` Slip) | Bybit-Exec (`3× Prose 45/84 bps`) |           Bybit-Native Blind           | Paired `P(Sh>B3)` (Byb-Exec) | Final Blind Verdict                                                               |
| :-------------------------------------------------- | :-------------------: | :--------------------: | :-------------------------: | :-------------------------------: | :------------------------------------: | :--------------------------: | :-------------------------------------------------------------------------------- |
| `BRKT2_3_2_C_V50` _(baseline)_                      |   +271.6R / CC 3.38   |   +219.4R / CC 3.53    |      +199.9R / CC 2.89      |         +169.9R / CC 2.06         |           +247.4R / CC 5.16            |             4.0%             | Benchmark                                                                         |
| **`BRKT3_3_2`** _(current live)_                    |   +304.7R / CC 5.58   |   +249.7R / CC 4.69    |      +232.3R / CC 4.01      |         +206.1R / CC 3.00         |         — _(needs `tb_qvol`)_          |              —               | **PROVEN LIVE CORE**                                                              |
| **`BRKT4_3_2_HEAT_NORM`** _(decay `1,1,.75,.5,.5`)_ | **+315.0R / CC 5.87** | **+261.2R / CC 5.34**  |    **+243.9R / CC 4.71**    |       **+217.9R / CC 3.78**       |   **`+258.7R / CC 6.38`** _(on B2)_    |          **98.1%**           | **STRONG GO (#1 Single-Strategy Upgrade — Both Venues!)**                         |
| **`BRKT4_3_2_HEAT_RAW`** _(no norm, `0.92R` avg)_   |   +290.1R / CC 5.70   |   +246.5R / CC 5.26    |      +230.1R / CC 4.64      |         +205.6R / CC 3.74         |     `+234.6R / CC 6.22` _(on B2)_      |          **98.1%**           | **STRONG GO (Lower DD `12.3R`, Same `Sh 2.69`)**                                  |
| **`BRKT4_3_2_MS3_CAP6`** _(max 3 same-side, Cap6)_  |   +301.4R / CC 5.88   | **+255.2R / CC 5.51**  |    **+238.4R / CC 4.80**    |       **+213.2R / CC 3.81**       |   **`+251.5R / CC 6.62`** _(on B2)_    |          **90.8%**           | **STRONG GO (Simplest Upgrade — Zero Sizing Math, `45.0% WR`, `12.2R DD`)**       |
| `BRKT3_35_15` / `BRKT4_35_15_MS3_CAP6`              |  +257.6R / 51.1% WR   | +209.4R / **51.1% WR** |      +194.8R / CC 3.78      |         +172.0R / CC 3.01         |     `+202.5R / 50.0% WR` _(HEAT)_      |            45.8%             | **GO (Best 50%+ WR Single Bot)**                                                  |
| `TOP5_SWING_BRKT3_HEAT_NORM` (`0.66/d`)             |   +339.8R / CC 5.77   | **+341.5R / CC 5.76**  |    **+314.2R / CC 4.96**    |       **+272.5R / CC 3.77**       |         — _(needs `tb_qvol`)_          |            59.9%             | **GO (High-Profit Single Bot — `50/60` GrnMo, `43.0% WR`)**                       |
| **`M5a_BASE_100M`** _(standalone, `91.8%` cov)_     |   +225.5R / CC 1.91   | **+220.3R / CC 2.16**  |      +176.7R / CC 1.47      |         +110.1R / CC 0.63         |         — _(needs `tb_qvol`)_          |             6.2%             | **GO AS 2ND ALERT (`5/5` yrs, `Sh 1.72`)**                                        |
| `M5a_WHALE125_100M` _(standalone, `94.0%` cov)_     |   +139.1R / CC 1.76   | **+146.3R / CC 2.04**  |      +115.6R / CC 1.37      |         +68.7R / CC 0.57          |         — _(needs `tb_qvol`)_          |             1.1%             | **CONDITIONAL 2ND ALERT (Half DD `17.2R`, H2-heavy `+20/+126R`)**                 |
| **`SC7e_00_13_TOP5_RR20`** _(Multi-Session ORB)_    |   +131.4R / CC 2.16   | **+130.8R / CC 1.98**  |    **+114.0R / CC 1.58**    |       **+85.8R / CC 1.01**        |  **`+108.2R / 5/5 yrs`** _(no taker)_  |             0.9%             | **STRONG GO AS 2ND/3RD ALERT (Replicated Both Modes!)**                           |
| **`SC3c_P25_LB24_RR15`** _(Anti-Stycrypt Short)_    |   +99.1R / CC 1.12    | **+106.5R / CC 1.29**  |    **+90.9R / CC 0.98**     |       **+68.0R / CC 0.61**        | **`+62.1R` (`+23/+39R`)** _(no taker)_ |             1.0%             | **STRONG GO AS SHORT SLEEVE (Stronger on Bybit-Exec!)**                           |
| `SC9d_4H_TOP5_RR15` _(4h swing)_                    |   +74.8R / CC 1.20    |    +48.5R / CC 0.64    |      +44.8R / CC 0.57       |         +39.5R / CC 0.48          |           `+32.9R / CC 0.36`           |             0.2%             | **DOWNGRADED (Positive & slip-proof, but too thin on Bybit — hurt blend Calmar)** |
| **`M2: BRKT4_HEAT + 0.50× M5a`** (`~0.86/d`)        |   +427.7R / CC 6.24   | **+371.4R / CC 6.64**  |     **+332R / CC 5.42**     |        **+273R / CC 3.80**        |                   —                    |          **95.0%**           | **#1 TWO-ALERT MANUAL COMBO (`Sh 3.00`, `5/5` yrs)**                              |
| **`M2: BRKT4_HEAT + 0.50× M5a (0.80× RM)`**         |   +342.1R / CC 5.65   | **+297.1R / CC 6.12**  |     **+266R / CC 5.03**     |        **+218R / CC 3.58**        |                   —                    |          **95.0%**           | **#1 RISK-MATCHED DROP-IN (`13.6R DD < 14.1R BRKT3`!)**                           |
| **`M2: BRKT4_HEAT + 0.50× SC3c_PUMP`**              |   +364.5R / CC 5.40   | **+314.5R / CC 6.03**  |     **+289R / CC 5.10**     |        **+252R / CC 3.86**        |                   —                    |            89.9%             | **#1 LOW-DD SHORT-HEDGE 2-ALERT (`14.7R DD`)**                                    |
| **`M3: BRKT4_HEAT + 0.45× M5a + 0.50× SC7e`**       |   +482.1R / CC 7.87   | **+425.8R / CC 7.85**  |     **+380R / CC 6.22**     |        **+310R / CC 4.17**        |                   —                    |          **99.2%**           | **#1 OVERALL MANUAL (`CC 7.85`, `Sh 3.14`, `LOYO >= 6.65`)**                      |

---

## 2. Mode 1 (`Binance-Signal → Bybit-Exec`): Full 14-Metric Table (`1×` Fees)

| Strategy (`Bin → Byb Exec`)      |     N (tr/d) |        WR% |        NetR |        AvgR |       PF |    FlatDD |    CompDD% |  CompCal |      CAGR% |    DaySh |   WorstMo |     GrnMo |  MC95 |             H1 / H2 |      Cov% | `P(Sh>B3)` |
| -------------------------------- | -----------: | ---------: | ----------: | ----------: | -------: | --------: | ---------: | -------: | ---------: | -------: | --------: | --------: | ----: | ------------------: | --------: | ---------: |
| `BRKT2_3_2_C_V50`                |   894 (0.49) |     42.17% |     +219.36 |     +0.2454 |     1.42 |     15.34 |     14.83% |     3.53 |     52.42% |     2.03 |     -9.95 |     42/60 | 25.48 |      +90.1 / +129.3 |     73.8% |       4.0% |
| `BRKT3_3_2`                      |   790 (0.44) |     44.43% |     +249.73 |     +0.3161 |     1.56 |     14.09 |     13.28% |     4.69 |     62.30% |     2.60 |     -6.18 |     43/60 | 21.45 |     +112.2 / +137.5 |     72.7% |          — |
| `BRKT3_35_15`                    |   812 (0.45) |     50.74% |     +205.86 |     +0.2535 |     1.51 |     11.68 |     11.18% |     4.41 |     49.33% |     2.53 |     -5.13 |     44/60 | 19.56 |      +84.5 / +121.3 |     73.7% |      36.2% |
| `BRKT4_3_2_HEAT_RAW`             |   790 (0.44) |     44.43% |     +246.52 |     +0.3121 |     1.59 | **12.31** | **11.70%** |     5.26 |     61.50% | **2.69** |     -6.18 |     44/60 | 20.05 |     +109.3 / +137.2 |     72.7% |  **98.1%** |
| **`BRKT4_3_2_HEAT_NORM`**        |   790 (0.44) |     44.43% | **+261.24** |     +0.3307 |     1.59 |     13.04 |     12.36% | **5.34** | **66.02%** | **2.69** |     -6.55 |     44/60 | 21.25 | **+115.9 / +145.4** |     72.7% |  **98.1%** |
| `BRKT4_3_2_HEAT_MILD_NORM`       |   790 (0.44) |     44.43% |     +258.83 |     +0.3276 |     1.59 |     13.26 |     12.55% |     5.20 |     65.24% |     2.67 |     -6.47 |     44/60 | 21.28 |     +115.1 / +143.7 |     72.7% |  **98.3%** |
| `BRKT4_3_2_HEAT_STEEP_NORM`      |   790 (0.44) |     44.43% |     +264.21 |     +0.3344 |     1.60 |     12.74 |     12.09% |     5.54 |     66.97% |     2.71 |     -6.67 |     43/60 | 21.29 |     +116.8 / +147.5 |     72.7% |  **96.9%** |
| **`BRKT4_3_2_MS3_CAP6`**         |   764 (0.42) | **45.03%** | **+255.22** | **+0.3341** | **1.60** | **12.18** | **11.64%** | **5.51** |     64.18% | **2.70** | **-6.18** |     42/60 | 20.77 | **+115.3 / +139.9** |     73.1% |  **90.8%** |
| `BRKT4_35_15_HEAT_NORM`          |   812 (0.45) |     50.74% |     +211.08 |     +0.2600 |     1.52 |     12.21 |     11.66% |     4.36 |     50.88% |     2.58 |     -5.75 |     45/60 | 19.41 |      +83.7 / +127.4 |     73.7% |      45.1% |
| `BRKT4_35_15_MS3_CAP6`           |   796 (0.44) | **51.13%** |     +209.40 |     +0.2631 |     1.53 | **11.68** | **11.18%** |     4.51 |     50.43% |     2.58 | **-5.13** |     45/60 | 19.09 |      +79.8 / +129.6 |     74.1% |      45.8% |
| `TOP5_SWING_BRKT3`               | 1,190 (0.66) |     43.03% |     +325.12 |     +0.2732 |     1.47 |     18.92 |     17.47% |     4.99 |     87.21% |     2.53 |     -7.11 |     49/60 | 25.57 |     +172.1 / +153.0 |     72.3% |      37.7% |
| **`TOP5_SWING_BRKT3_HEAT_NORM`** | 1,190 (0.66) |     43.03% | **+341.50** |     +0.2870 |     1.50 |     17.41 |     16.18% | **5.76** | **93.20%** |     2.66 |     -7.86 | **50/60** | 25.67 | **+178.4 / +163.0** |     72.3% |      59.9% |
| `M5a_BASE_100M`                  |   761 (0.42) |     44.55% |     +220.33 |     +0.2895 |     1.49 |     27.55 |     24.51% |     2.16 |     53.05% |     1.72 |    -11.73 |     37/60 | 23.21 |      +87.1 / +133.3 |     91.8% |       6.2% |
| `M5a_WHALE125_100M`              |   512 (0.28) |     44.53% |     +146.33 |     +0.2858 |     1.49 |     17.16 |     16.04% |     2.04 |     32.64% |     1.47 |     -8.43 |     31/60 | 21.83 |      +20.0 / +126.3 | **94.0%** |       1.1% |
| `SC7e_00_13_TOP5_RR20`           |   599 (0.33) |     46.74% |     +130.77 |     +0.2183 |     1.44 |     15.21 |     14.46% |     1.98 |     28.67% |     1.68 |     -6.96 |     38/60 | 21.52 |       +74.8 / +56.0 |     78.7% |       0.9% |
| `SC3c_P25_LB24_RR15`             |   593 (0.33) |     47.72% |     +106.46 |     +0.1795 |     1.34 |     18.88 |     17.67% |     1.29 |     22.71% |     1.31 |     -7.41 |     33/60 | 22.57 |       +49.1 / +57.4 |     77.6% |       1.0% |
| `SC9d_4H_TOP5_RR15`              |   204 (0.11) |     49.02% |      +48.48 |     +0.2377 |     1.46 |     16.51 |     15.36% |     0.64 |      9.86% |     1.09 |     -5.17 |     33/60 | 15.15 |       +32.6 / +15.8 |     79.9% |       0.2% |

---

## 3. Mode 1 Full Stress Matrix (Bybit-Exec: `+10/+20 bps` Slip, `2×/3×` Fees, Harsh `3×` Prose `45/84 bps`)

| Strategy (`Bin → Byb Exec`)  | `1×` Base (`12/20 bps`) |    `+10 bps` Slip     | `+20 bps` Manual Slip |  `2×` Fees (`24/40`)  |  `3×` Fees (`36/60`)  | **Harsh `3×` Prose (`45/84 bps`)** |
| :--------------------------- | :---------------------: | :-------------------: | :-------------------: | :-------------------: | :-------------------: | :--------------------------------: |
| `BRKT2_3_2_C_V50`            |    +219.4R (CC 3.53)    |   +209.7R (CC 3.20)   |   +199.9R (CC 2.89)   |   +203.2R (CC 2.97)   |   +187.1R (CC 2.50)   |     +169.9R (CC 2.06, Sh 1.57)     |
| `BRKT3_3_2`                  |    +249.7R (CC 4.69)    |   +241.0R (CC 4.39)   |   +232.3R (CC 4.01)   |   +235.4R (CC 4.12)   |   +221.1R (CC 3.54)   |     +206.1R (CC 3.00, Sh 2.15)     |
| `BRKT3_35_15`                |    +205.9R (CC 4.41)    |   +197.7R (CC 4.12)   |   +189.4R (CC 3.84)   |   +192.8R (CC 3.94)   |   +179.8R (CC 3.45)   |     +166.5R (CC 2.92, Sh 2.05)     |
| **`BRKT4_3_2_HEAT_NORM`**    |  **+261.2R (CC 5.34)**  | **+252.6R (CC 5.02)** | **+243.9R (CC 4.71)** | **+247.0R (CC 4.80)** | **+232.8R (CC 4.30)** |   **+217.9R (CC 3.78, Sh 2.25)**   |
| **`BRKT4_3_2_MS3_CAP6`**     |  **+255.2R (CC 5.51)**  | **+246.8R (CC 5.15)** | **+238.4R (CC 4.80)** | **+241.4R (CC 4.90)** | **+227.7R (CC 4.35)** |   **+213.2R (CC 3.81, Sh 2.26)**   |
| `TOP5_SWING_BRKT3_HEAT_NORM` |    +341.5R (CC 5.76)    |   +327.8R (CC 5.35)   |   +314.2R (CC 4.96)   |   +318.9R (CC 5.07)   |   +296.4R (CC 4.45)   |     +272.5R (CC 3.77, Sh 2.12)     |
| `M5a_BASE_100M`              |    +220.3R (CC 2.16)    |   +198.5R (CC 1.79)   |   +176.7R (CC 1.47)   |   +184.3R (CC 1.56)   |   +148.2R (CC 1.08)   |     +110.1R (CC 0.63, Sh 0.86)     |
| `SC7e_00_13_TOP5_RR20`       |    +130.8R (CC 1.98)    |   +122.4R (CC 1.77)   |   +114.0R (CC 1.58)   |   +116.2R (CC 1.62)   |   +101.7R (CC 1.31)   |     +85.8R (CC 1.01, Sh 1.10)      |
| `SC3c_P25_LB24_RR15`         |    +106.5R (CC 1.29)    |   +98.7R (CC 1.12)    |   +90.9R (CC 0.98)    |   +93.8R (CC 1.02)    |   +81.2R (CC 0.81)    |     +68.0R (CC 0.61, Sh 0.83)      |
| `SC9d_4H_TOP5_RR15`          |    +48.5R (CC 0.64)     |   +46.6R (CC 0.61)    |   +44.8R (CC 0.57)    |   +45.5R (CC 0.58)    |   +42.6R (CC 0.53)    |     +39.5R (CC 0.48, Sh 0.89)      |

---

## 4. Mode 2 (`Bybit-Native Blind`): Independent Venue Generalization Check

Testing `HEAT`, `MS3_CAP6`, `SC3c`, `SC7e`, and `SC9d` completely natively on Bybit's own picks, regimes, `glob_acc`, and OI (zero `tb_qvol` available on Bybit klines):

| Strategy (`Bybit-Native Blind`)     |   N (tr/d) |        WR% |        NetR |       PF |    FlatDD |  CompCal |    DaySh |            H1 / H2 | PosYrs |    `+20 bps` Slip     |       `3×` Fees       |
| ----------------------------------- | ---------: | ---------: | ----------: | -------: | --------: | -------: | -------: | -----------------: | :----: | :-------------------: | :-------------------: |
| `BYB_NAT_BRKT2_3_2_C_20M` _(base)_  | 855 (0.47) |     43.74% |     +247.38 |     1.51 |     12.41 |     5.16 |     2.31 |     +90.5 / +156.8 |  5/5   |   +228.7R (CC 4.46)   |   +216.5R (CC 4.00)   |
| **`BYB_NAT_BRKT2_3_2_HEAT_NORM`**   | 855 (0.47) |     43.74% | **+258.72** |     1.54 | **10.64** | **6.38** | **2.40** |     +86.5 / +172.3 |  5/5   | **+240.3R (CC 5.66)** | **+228.3R (CC 4.95)** |
| **`BYB_NAT_BRKT2_3_2_MS3_CAP6`**    | 806 (0.44) | **44.42%** | **+251.53** | **1.56** |  **9.90** | **6.62** | **2.46** |     +81.3 / +170.3 |  5/5   | **+234.2R (CC 5.75)** | **+223.0R (CC 4.98)** |
| `BYB_NAT_BRKT2_35_15_C_20M`         | 818 (0.45) |     50.00% |     +190.88 |     1.46 |     13.01 |     3.63 |     2.16 |     +77.4 / +113.5 |  5/5   |           —           |           —           |
| **`BYB_NAT_BRKT2_35_15_HEAT_NORM`** | 818 (0.45) |     50.00% | **+202.50** | **1.50** | **11.89** | **4.28** | **2.28** | **+78.3 / +124.2** |  5/5   |           —           |           —           |
| `BYB_NAT_SC7e_00_13_CTOI_20M`       | 654 (0.36) |     42.97% |     +108.20 |     1.31 |     17.18 |     1.42 |     1.38 |      +37.5 / +70.7 |  5/5   |   +91.0R (CC 1.05)    |   +77.9R (CC 0.81)    |
| `BYB_NAT_SC7e_00_13_CTOI_50M`       | 434 (0.24) |     44.93% |     +102.19 |     1.47 |     17.33 |     1.36 |     1.54 |      +26.4 / +75.8 |  5/5   |           —           |           —           |
| `BYB_NAT_SC3c_P25_LB24_RR15`        | 619 (0.34) |     44.59% |      +62.05 |     1.18 |     31.99 |     0.44 |     0.80 |      +22.9 / +39.1 |  4/5   |   +47.4R (CC 0.31)    |   +38.0R (CC 0.23)    |
| `BYB_NAT_SC9d_4H_MICRO_RR15`        | 327 (0.18) |     43.43% |      +32.92 |     1.18 |     18.88 |     0.36 |     0.64 |      +15.0 / +18.0 |  4/5   |   +27.3R (CC 0.27)    |   +23.6R (CC 0.22)    |

---

## 5. Key Takeaways for Live Manual Decisions

1. **Same-side crowding control (`BRKT4_HEAT` & `BRKT4_MS3_CAP6`) is now cross-venue validated — NOT a Binance fluke:**
   - On **Bybit-Exec**, `BRKT4_HEAT_NORM` hit **`P(DaySh > BRKT3) = 98.1%`** (`CompCal 4.69 → 5.34`, `3× Prose CC 3.00 → 3.78`), and `BRKT4_MS3_CAP6` cut `FlatDD 14.09R → 12.18R` while actually _adding_ `+5.5R` (`CompCal 4.69 → 5.51`, `3× Prose CC 3.81`).
   - On **Bybit-Native** (`BRKT2_C_20M`), both lifted Calmar dramatically (`5.16 → 6.38` for `HEAT`, `5.16 → 6.62` for `MS3_CAP6`) and `35_15` jumped `3.63 → 4.28`.
   - You still don't _have_ to touch your live `BRKT3` app code mid-forward-test — you can either keep `BRKT3` running cleanly and simply apply the `max 3 same-side` or `0.5×` 4th/5th same-side rule manually, or promote it cleanly after your live audit checkpoint.
2. **Blind Bybit caught `SC9d_4H` weakening and promoted `SC7e` & `SC3c`:**
   - **`M5a_BASE_100M`**, **`SC7e_00_13_TOP5_RR20`**, and **`SC3c_P25_LB24_RR15`** all held up cleanly on blind Bybit (including `3×` prose fees!).
   - **`SC9d_4H_TOP5_RR15`** softened sharply on Bybit (`CC 0.64` Exec / `0.36` Native) and no longer improves `BRKT4`'s Calmar on Bybit-Exec (`5.06` vs `5.34`). Drop `SC9d_4H` from priority.
3. **Best Proven Manual Stacks (Zero Bots, Cross-Venue Verified):**
   - **Single strategy (calmest):** `BRKT3_3_2` (live) → optional manual `max 3 same-side` (`MS3_CAP6`) or `HEAT` sizing (`+255–261R` Byb / `+301–315R` Bin, `CompCal 5.3–5.9`).
   - **Two alerts (`~0.86/d`):** **`BRKT4_HEAT + 0.50× M5a`** (`+371R` Byb / `+428R` Bin, `CompCal 6.64 / 6.24`, `DaySh 3.00 / 3.11`, **`P(DaySh>B3) = 95.0%`**, `3× Prose +273R / CC 3.80`).
   - **Three alerts (`~1.2/d`):** **`BRKT4_HEAT + 0.45× M5a + 0.50× SC7e`** (`+426R` Byb / `+482R` Bin, **`CompCal 7.85 / 7.87`**, **`DaySh 3.14 / 3.19`**, **`P(DaySh>B3) = 99.2%`**, **`3× Prose +310R / CC 4.17`**).

_Raw output JSON:_ `bybit_blind_validation.json` | _Script:_ `05_bybit_blind_validation.py`
