# BRKT2 Independent Blind Backtest Report (Binance and Bybit)

### 1. Environment & Data Audit

- Data source (klines & funding): Binance Vision bulk zips (monthly 1h klines & monthly fundingRate 2021-12..2026-11) + Binance USD-M Futures REST API (fapi/v1/klines for 1d full history, Dec 2026 1h, and patching 3504 truncated 2022-02/2022-04 Vision monthly 1h bars; fapi/v1/fundingRate for Dec 2026)
- Data source (glob_acc / L/S ratio): Binance Vision daily metrics zips (data/futures/um/daily/metrics/{SYM}/{SYM}-metrics-YYYY-MM-DD.zip), col 6 (count_long_short_ratio), sorted by create_time per 1h bucket
- Universe mode: FULL historical incl. delisted (515 TRADING + 141 SETTLING from exchangeInfo + 29 S3-only delisted USDT perpetuals; 683 with 1d bars in window; 594 uniquely picked)
- Total USDT-M perpetual symbols scanned: 686 (683 active in 2021-11..2026-12)
- Benchmark window: 2022-01-01 to 2026-12-20 UTC (1815 days, 4.9692 years)
- L/S alignment mode: lag=1h (primary) | missing-data policy: fail-closed (false)
- glob_acc coverage on Unlim MED+ signals (3_2): 100.0% (0 missing out of 1490 closed trades; 0 missing out of 1492 triggered signals)
- Funding data coverage: 100.0% of closed trades had funding history (88.6% crossed >=1 funding settlement)
- Entry fill mode: nextBar.open | Price rounding: unrounded
- Pending multi-signal priority tie-breaker (when maxOpen full): daily pick rank 1->3 (descending swing, tie-break symbol asc)
- Same-bar multi-exit ordering tie-breaker: symbol ascending
- Edge-case counters (3_2 / V2_CLEAN_FLAT):
  - ATR >6h gap resets triggered: 3 (across all 594 loaded 1h series; 0 on picked-day signal evaluations)
  - Pending fills skipped (maxOpen cap full): 111
  - Pending fills skipped (missing or zero-volume next bar): 1
  - Stop-first simultaneous SL+TP hits (counted as loss): 6
  - Delisted contracts force-settled at final nonzero-volume bar: 0
  - TP hits flipped to netR <= 0 by funding: 0

### 2. Headline Variant Comparison (Binance 2022-01-01 to 2026-12-20 UTC, Cap5, lag=1h)

| Preset | Variant             | Trades | AvgMult |   WR% |   NetR |   AvgR | FlatDD_R | CompDD% | FlatCal | CompCal | CAGR% | DaySh | MoSh | WorstMo_R | GrnMo | MC_DD95 |  Boot% |
| ------ | ------------------- | -----: | ------: | ----: | -----: | -----: | -------: | ------: | ------: | ------: | ----: | ----: | ---: | --------: | ----: | ------: | -----: |
| 3_2    | V04_BASE_CAP5       |   1401 |    1.00 | 39.76 | 242.00 | 0.1727 |    24.56 |   22.01 |    1.98 |    2.63 | 57.85 |  1.77 | 1.93 |    -17.62 | 44/60 |   35.36 | 100.00 |
| 3_2    | V2_CLEAN_FLAT       |   1207 |    1.00 | 41.26 | 262.10 | 0.2171 |    25.12 |   22.45 |    2.10 |    2.89 | 64.97 |  2.02 | 2.11 |    -16.51 | 43/60 |   29.94 | 100.00 |
| 3_2    | V2_CLEAN_2TIER_RAW  |   1207 |    0.95 | 41.26 | 264.97 | 0.2195 |    27.48 |   24.30 |    1.94 |    2.72 | 66.06 |  2.03 | 2.17 |    -18.05 | 48/60 |   28.69 | 100.00 |
| 3_2    | V2_CLEAN_2TIER_NORM |   1207 |    1.00 | 41.26 | 279.50 | 0.2316 |    28.99 |   25.46 |    1.94 |    2.77 | 70.49 |  2.03 | 2.17 |    -19.04 | 48/60 |   30.26 | 100.00 |
| 3_2    | V2_CLEAN_HIGH       |    592 |    1.00 | 44.43 | 179.07 | 0.3025 |    19.35 |   17.75 |    1.86 |    2.33 | 41.44 |  1.86 | 1.95 |    -12.37 | 42/60 |   21.07 | 100.00 |
| 35_15  | V04_BASE_CAP5       |   1403 |    1.00 | 46.04 | 187.89 | 0.1339 |    19.59 |   18.02 |    1.93 |    2.37 | 42.77 |  1.63 | 1.77 |    -16.07 | 45/60 |   32.33 |  99.98 |
| 35_15  | V2_CLEAN_FLAT       |   1202 |    1.00 | 47.59 | 207.99 | 0.1730 |    18.17 |   16.91 |    2.30 |    2.90 | 49.10 |  1.90 | 2.03 |    -14.39 | 46/60 |   26.90 | 100.00 |
| 35_15  | V2_CLEAN_2TIER_RAW  |   1202 |    0.92 | 47.59 | 204.79 | 0.1704 |    18.43 |   17.25 |    2.24 |    2.80 | 48.38 |  1.91 | 2.11 |    -12.58 | 47/60 |   25.08 | 100.00 |
| 35_15  | V2_CLEAN_2TIER_NORM |   1202 |    1.00 | 47.59 | 221.56 | 0.1843 |    19.94 |   18.56 |    2.24 |    2.86 | 53.01 |  1.91 | 2.11 |    -13.61 | 47/60 |   27.13 | 100.00 |
| 35_15  | V2_CLEAN_HIGH       |    512 |    1.00 | 50.59 | 122.85 | 0.2399 |    15.54 |   14.87 |    1.59 |    1.81 | 26.98 |  1.63 | 1.73 |    -10.27 | 43/60 |   18.43 |  99.99 |
| 3_175  | V04_BASE_CAP5       |   1457 |    1.00 | 41.94 | 195.34 | 0.1341 |    22.78 |   20.75 |    1.73 |    2.13 | 44.20 |  1.55 | 1.63 |    -18.50 | 41/60 |   37.11 |  99.96 |
| 3_175  | V2_CLEAN_FLAT       |   1254 |    1.00 | 43.54 | 223.13 | 0.1779 |    22.38 |   20.35 |    2.01 |    2.61 | 53.02 |  1.89 | 1.91 |    -18.03 | 43/60 |   30.34 | 100.00 |
| 3_175  | V2_CLEAN_2TIER_RAW  |   1254 |    0.95 | 43.54 | 230.25 | 0.1836 |    23.75 |   21.43 |    1.95 |    2.58 | 55.31 |  1.94 | 2.04 |    -15.18 | 45/60 |   28.80 | 100.00 |
| 3_175  | V2_CLEAN_2TIER_NORM |   1254 |    1.00 | 43.54 | 242.02 | 0.1930 |    24.96 |   22.41 |    1.95 |    2.62 | 58.65 |  1.94 | 2.04 |    -15.96 | 45/60 |   30.27 | 100.00 |
| 3_175  | V2_CLEAN_HIGH       |    604 |    1.00 | 47.52 | 167.43 | 0.2772 |    16.99 |   15.79 |    1.98 |    2.43 | 38.41 |  1.87 | 1.97 |    -12.37 | 44/60 |   20.09 | 100.00 |

### 3. 5-Point Score Monotonicity Audit (Unlim maxOpen=0, osc>=2, Valid glob_acc Only, lag=1h)

| Preset | Score5 | Trades |   WR% | PriceR | FundingR |   NetR |    AvgR |
| ------ | ------ | -----: | ----: | -----: | -------: | -----: | ------: |
| 3_2    | 2/5    |    233 | 29.61 | -30.04 |     0.88 | -29.16 | -0.1251 |
| 3_2    | 3/5    |    741 | 39.95 | 132.71 |     1.63 | 134.34 |  0.1813 |
| 3_2    | 4/5    |    407 | 43.98 | 121.92 |    -3.19 | 118.73 |  0.2917 |
| 3_2    | 5/5    |    109 | 43.12 |  29.29 |    -1.60 |  27.69 |  0.2540 |
| 35_15  | 2/5    |    237 | 36.71 | -23.23 |    -0.58 | -23.81 | -0.1005 |
| 35_15  | 3/5    |    777 | 46.33 | 112.25 |     1.92 | 114.17 |  0.1469 |
| 35_15  | 4/5    |    339 | 49.56 |  74.96 |    -2.05 |  72.91 |  0.2151 |
| 35_15  | 5/5    |     96 | 53.12 |  29.47 |    -1.22 |  28.25 |  0.2942 |

### 4. Retail_Trapped (1.0 / 1.0) Attribution & Half-Split Stability (Unlim osc>=2, Valid glob_acc Only, lag=1h)

| Preset | Slice           | Trapped=1 N | Trapped=1 AvgR | Trapped=0 N | Trapped=0 AvgR | Spread_R |
| ------ | --------------- | ----------: | -------------: | ----------: | -------------: | -------: |
| 3_2    | ALL (2022-2026) |        1107 |         0.2394 |         383 |        -0.0350 |   0.2744 |
| 3_2    | SHORTS          |         694 |         0.2279 |         176 |        -0.0112 |   0.2392 |
| 3_2    | LONGS           |         413 |         0.2586 |         207 |        -0.0552 |   0.3138 |
| 3_2    | H1 (2022-2023)  |         433 |         0.2428 |         150 |         0.0328 |   0.2100 |
| 3_2    | H2 (2024-2026)  |         674 |         0.2372 |         233 |        -0.0786 |   0.3158 |
| 35_15  | ALL (2022-2026) |        1083 |         0.1838 |         366 |        -0.0205 |   0.2043 |
| 35_15  | SHORTS          |         691 |         0.1752 |         177 |         0.0543 |   0.1209 |
| 35_15  | LONGS           |         392 |         0.1989 |         189 |        -0.0907 |   0.2896 |
| 35_15  | H1 (2022-2023)  |         414 |         0.1762 |         143 |         0.0796 |   0.0966 |
| 35_15  | H2 (2024-2026)  |         669 |         0.1885 |         223 |        -0.0848 |   0.2733 |

### 5. Yearly Breakdown (2022 to 2026, V2_CLEAN_FLAT & V2_CLEAN_2TIER_NORM)

| Year | Preset | Variant             | Trades |   WR% |  NetR | FlatDD_R |
| ---- | ------ | ------------------- | -----: | ----: | ----: | -------: |
| 2022 | 3_2    | V2_CLEAN_FLAT       |    219 | 41.10 | 45.21 |    20.61 |
| 2023 | 3_2    | V2_CLEAN_FLAT       |    254 | 41.73 | 62.31 |    25.12 |
| 2024 | 3_2    | V2_CLEAN_FLAT       |    246 | 41.06 | 53.50 |    12.62 |
| 2025 | 3_2    | V2_CLEAN_FLAT       |    228 | 39.91 | 41.89 |    19.27 |
| 2026 | 3_2    | V2_CLEAN_FLAT       |    260 | 42.31 | 59.19 |    13.43 |
| 2022 | 3_2    | V2_CLEAN_2TIER_NORM |    219 | 41.10 | 51.97 |    23.90 |
| 2023 | 3_2    | V2_CLEAN_2TIER_NORM |    254 | 41.73 | 63.92 |    28.99 |
| 2024 | 3_2    | V2_CLEAN_2TIER_NORM |    246 | 41.06 | 62.20 |    12.09 |
| 2025 | 3_2    | V2_CLEAN_2TIER_NORM |    228 | 39.91 | 43.22 |    16.86 |
| 2026 | 3_2    | V2_CLEAN_2TIER_NORM |    260 | 42.31 | 58.19 |    12.74 |
| 2022 | 35_15  | V2_CLEAN_FLAT       |    206 | 47.57 | 34.84 |    10.54 |
| 2023 | 35_15  | V2_CLEAN_FLAT       |    263 | 48.29 | 51.59 |    18.17 |
| 2024 | 35_15  | V2_CLEAN_FLAT       |    242 | 47.52 | 42.30 |     9.25 |
| 2025 | 35_15  | V2_CLEAN_FLAT       |    228 | 48.25 | 45.18 |    16.33 |
| 2026 | 35_15  | V2_CLEAN_FLAT       |    263 | 46.39 | 34.06 |    15.58 |
| 2022 | 35_15  | V2_CLEAN_2TIER_NORM |    206 | 47.57 | 43.45 |    13.61 |
| 2023 | 35_15  | V2_CLEAN_2TIER_NORM |    263 | 48.29 | 52.11 |    19.94 |
| 2024 | 35_15  | V2_CLEAN_2TIER_NORM |    242 | 47.52 | 48.53 |     8.93 |
| 2025 | 35_15  | V2_CLEAN_2TIER_NORM |    228 | 48.25 | 44.48 |    15.18 |
| 2026 | 35_15  | V2_CLEAN_2TIER_NORM |    263 | 46.39 | 32.99 |    13.93 |

### 6. Robustness Stress Tests (V2_CLEAN_FLAT, Cap5)

| Preset | StressTest                             | Trades |   WR% |   NetR |   AvgR | FlatDD_R | CompDD% | CompCal |
| ------ | -------------------------------------- | -----: | ----: | -----: | -----: | -------: | ------: | ------: |
| 3_2    | Primary (lag=1h, 1x fees, fail-closed) |   1207 | 41.26 | 262.10 | 0.2171 |    25.12 |   22.45 |    2.89 |
| 3_2    | Lag = 0h (:55 close snapshot)          |   1227 | 41.08 | 261.63 | 0.2132 |    25.12 |   22.45 |    2.88 |
| 3_2    | Lag = 2h                               |   1199 | 41.28 | 261.79 | 0.2183 |    26.16 |   23.26 |    2.79 |
| 3_2    | 2x Fees & Slippage                     |   1207 | 41.26 | 240.11 | 0.1989 |    26.19 |   23.28 |    2.48 |
| 3_2    | 3x Fees & Slippage                     |   1207 | 41.26 | 218.12 | 0.1807 |    27.25 |   24.10 |    2.11 |
| 3_2    | Missing glob_acc = fail-open (true)    |   1207 | 41.26 | 262.10 | 0.2171 |    25.12 |   22.45 |    2.89 |
| 35_15  | Primary (lag=1h, 1x fees, fail-closed) |   1202 | 47.59 | 207.99 | 0.1730 |    18.17 |   16.91 |    2.90 |
| 35_15  | Lag = 0h (:55 close snapshot)          |   1223 | 47.51 | 209.88 | 0.1716 |    19.58 |   18.20 |    2.73 |
| 35_15  | Lag = 2h                               |   1193 | 47.36 | 200.11 | 0.1677 |    19.61 |   18.22 |    2.57 |
| 35_15  | 2x Fees & Slippage                     |   1202 | 47.59 | 188.27 | 0.1566 |    19.26 |   17.81 |    2.43 |
| 35_15  | 3x Fees & Slippage                     |   1202 | 47.59 | 168.56 | 0.1402 |    20.38 |   18.86 |    2.00 |
| 35_15  | Missing glob_acc = fail-open (true)    |   1202 | 47.59 | 207.99 | 0.1730 |    18.17 |   16.91 |    2.90 |

### 7. Open Carry-Over Trades at 2026-12-20 23:59:59 UTC (V2_CLEAN_FLAT)

| Preset | Symbol | Side  | OpenedAtUTC      |      Entry |         SL |         TP |  slPct |  tpPct | Score5 | Tier |
| ------ | ------ | ----- | ---------------- | ---------: | ---------: | ---------: | -----: | -----: | -----: | ---- |
| 3_2    | ATUSDT | SHORT | 2026-12-14 08:00 | 0.05764000 | 0.06455680 | 0.04380640 | 12.00% | 24.00% |    4/5 | HIGH |

### 8. Trade-Level Verification Sample (V2_CLEAN_FLAT, Cap5, lag=1h)

```csv
preset,symbol,side,signalBarUTC,openedAtUTC,exitBarUTC,exitType,entry,sl,tp,slPct,tpPct,globAcc,retailTrapped,score5,tier,priceR,fundingR,netR
3_2,GTCUSDT,SHORT,2022-01-05 22:00,2022-01-05 23:00,2022-01-10 14:00,TP,13.327000,14.847416,10.286169,0.114085,0.228171,3.347145,true,4,HIGH,1.9895,0.0122,2.0017
3_2,ROSEUSDT,LONG,2022-01-15 01:00,2022-01-15 02:00,2022-01-16 10:00,SL,0.58509000,0.53203937,0.69119126,0.090671,0.181342,0.541335,true,3,MED,-1.0221,0.0545,-0.9675
3_2,NEARUSDT,LONG,2022-01-14 00:00,2022-01-14 01:00,2022-01-17 16:00,SL,20.059200,18.424121,23.329357,0.081513,0.163025,0.567899,true,3,MED,-1.0245,-0.0109,-1.0355
3_2,CELRUSDT,SHORT,2022-01-17 00:00,2022-01-17 01:00,2022-01-18 18:00,TP,0.08857000,0.09333786,0.07903429,0.053832,0.107663,1.886887,true,5,HIGH,1.9777,0.0093,1.9870
3_2,PEOPLEUSDT,SHORT,2022-01-14 02:00,2022-01-14 03:00,2022-01-19 08:00,TP,0.07586000,0.08491382,0.05775237,0.119349,0.238698,5.851229,true,4,HIGH,1.9899,0.0134,2.0034
3_2,RIVERUSDT,SHORT,2026-12-02 03:00,2026-12-02 04:00,2026-12-02 21:00,SL,0.74850000,0.83832000,0.56886000,0.120000,0.240000,2.365606,true,3,MED,-1.0167,0.0017,-1.0150
3_2,PORTALUSDT,SHORT,2026-11-29 16:00,2026-11-29 17:00,2026-12-03 09:00,TP,0.01426000,0.01597120,0.01083760,0.120000,0.240000,1.671843,true,3,MED,1.9900,-0.0024,1.9876
3_2,WLFIUSDT,SHORT,2026-11-29 23:00,2026-11-30 00:00,2026-12-03 10:00,TP,0.01543000,0.01722143,0.01184714,0.116100,0.232201,0.939501,false,3,MED,1.9897,-0.1738,1.8158
3_2,ROBOUSDT,SHORT,2026-11-30 16:00,2026-11-30 17:00,2026-12-04 21:00,TP,0.00306600,0.00338283,0.00243235,0.103335,0.206670,1.162690,true,3,MED,1.9884,-0.0087,1.9797
3_2,KOMAUSDT,SHORT,2026-11-09 05:00,2026-11-09 06:00,2026-12-04 22:00,TP,0.01325100,0.01484112,0.01007076,0.120000,0.240000,1.896015,true,4,HIGH,1.9900,0.2795,2.2695
3_2,POWERUSDT,SHORT,2026-12-14 00:00,2026-12-14 01:00,2026-12-14 08:00,SL,0.10679000,0.11960480,0.08116040,0.120000,0.240000,1.552604,true,3,MED,-1.0167,0.0008,-1.0158
3_2,INITUSDT,SHORT,2026-12-14 10:00,2026-12-14 11:00,2026-12-14 11:00,SL,0.13658000,0.15296960,0.10380080,0.120000,0.240000,0.768632,false,3,MED,-1.0167,0.0000,-1.0167
3_2,OUSDT,SHORT,2026-12-19 03:00,2026-12-19 04:00,2026-12-20 10:00,TP,0.62070000,0.69518400,0.47173200,0.120000,0.240000,1.262241,true,3,MED,1.9900,-0.9812,1.0088
35_15,RIVERUSDT,SHORT,2026-12-02 03:00,2026-12-02 04:00,2026-12-02 21:00,SL,0.74850000,0.83832000,0.61377000,0.120000,0.180000,2.365606,true,3,MED,-1.0167,0.0017,-1.0150
35_15,PORTALUSDT,SHORT,2026-11-29 16:00,2026-11-29 17:00,2026-12-03 09:00,TP,0.01426000,0.01597120,0.01169320,0.120000,0.180000,1.671843,true,3,MED,1.4900,-0.0024,1.4876
35_15,ROBOUSDT,SHORT,2026-11-30 22:00,2026-11-30 23:00,2026-12-03 12:00,TP,0.00307300,0.00336635,0.00263298,0.095459,0.143188,1.096845,true,3,MED,1.4874,-0.0063,1.4811
35_15,KOMAUSDT,SHORT,2026-11-09 05:00,2026-11-09 06:00,2026-12-04 22:00,TP,0.01325100,0.01484112,0.01086582,0.120000,0.180000,1.896015,true,4,HIGH,1.4900,0.2795,1.7695
35_15,POWERUSDT,SHORT,2026-12-14 00:00,2026-12-14 01:00,2026-12-14 08:00,SL,0.10679000,0.11960480,0.08756780,0.120000,0.180000,1.552604,true,3,MED,-1.0167,0.0008,-1.0158
35_15,INITUSDT,SHORT,2026-12-14 10:00,2026-12-14 11:00,2026-12-14 11:00,SL,0.13658000,0.15296960,0.11199560,0.120000,0.180000,0.768632,false,3,MED,-1.0167,0.0000,-1.0167
35_15,ATUSDT,SHORT,2026-12-14 07:00,2026-12-14 08:00,2026-12-16 00:00,TP,0.05764000,0.06455680,0.04726480,0.120000,0.180000,1.226258,true,4,HIGH,1.4900,-0.0050,1.4850
35_15,OUSDT,SHORT,2026-12-19 03:00,2026-12-19 04:00,2026-12-20 05:00,TP,0.62070000,0.69518400,0.50897400,0.120000,0.180000,1.262241,true,3,MED,1.4900,-0.8245,0.6655
```

### 9. Optional Cross-Exchange Confirmation (Bybit 2022-01-01 to 2026-12-20 UTC, Cap5, lag=1h)

- Bybit universe mode & symbol count: FULL historical crypto Linear USDT perpetuals (837 total: 502 Trading + 335 Closed; excluded TradFi stock/ETF/commodity/forex and USDC/FDUSD/BTCDOM; 794 had 1d klines on API; 654 uniquely picked; glob_acc coverage on 3_2 MED+ signals = 99.9%)
- Daily pick overlap vs. Binance: 52.97% (2884/5445 pick-days)
  | Preset | Variant             | Trades |   WR% |   NetR |   AvgR | FlatDD_R | CompDD% | FlatCal | CompCal |
  | ------ | ------------------- | -----: | ----: | -----: | -----: | -------: | ------: | ------: | ------: |
  | 3_2    | V04_BASE_CAP5       |   1129 | 41.54 | 250.50 | 0.2219 |    25.15 |   22.62 |    2.00 |    2.72 |
  | 3_2    | V2_CLEAN_FLAT       |    928 | 43.00 | 243.44 | 0.2623 |    15.76 |   14.79 |    3.11 |    4.04 |
  | 3_2    | V2_CLEAN_2TIER_NORM |    928 | 43.00 | 255.65 | 0.2755 |    18.42 |   17.06 |    2.79 |    3.73 |
  | 35_15  | V04_BASE_CAP5       |   1081 | 47.83 | 190.76 | 0.1765 |    15.03 |   14.31 |    2.55 |    3.10 |
  | 35_15  | V2_CLEAN_FLAT       |    882 | 49.43 | 190.54 | 0.2160 |    14.04 |   13.27 |    2.73 |    3.37 |
  | 35_15  | V2_CLEAN_2TIER_NORM |    882 | 49.43 | 197.00 | 0.2234 |    15.78 |   14.77 |    2.51 |    3.14 |

### 10. Implementation Notes / Deviations

- Implemented 100% from scratch in Python without reading or reusing any pre-existing workspace files, caches, or prior reports.
- Binance Vision monthly 1h kline archive quirk discovered & patched: 31 symbols had truncated 2022-02 (missing Feb 26-28) and/or late-starting 2022-04 (missing Apr 1-2) monthly 1h zips on Vision; all 3504 missing 1h bars were patched from Binance fapi/v1/klines, leaving only 3 genuine exchange-side >6h contract transition pauses (AERGOUSDT 2025-04-16, PUMPUSDT 2025-07-10, AIAUSDT 2026-01-20) and 0 funding gaps across 2147157 funding points.
- Binance Vision daily metrics CSV quirk handled: 2026 metrics files contain unsorted 5-minute rows; aggregation explicitly tracks the finite value with the maximum create_time per 1h bucket rather than file line order. Five daily metrics zips returned 404 (LUNAUSDT 2022-05-13, ANCUSDT 2022-05-14, SRMUSDT 2022-11-16, ICPUSDT/WLDUSDT 2023-12-16); all five fell on BTC7 < -5% regime-blocked days, yielding 100.0% glob_acc coverage on triggered MED+ signals and identical fail-closed vs. fail-open stress results.
- Four S3-only delisted Binance symbols (AERGOUSDT, BDXNUSDT, BTCSTUSDT, SXPUSDT) returned HTTP 400 on fapi/v1/klines and were loaded directly from Binance Vision S3 1d/1h archives.
- Zero delisted contracts got stranded in open positions; all trades on the 146 picked delisted Binance contracts exited via SL or TP prior to final trading hour (0 DELIST force-settlements in 3_2 / V2_CLEAN_FLAT; 1 open carry-over at 2026-12-20 23:59:59 UTC: ATUSDT SHORT in 3_2, which already hit TP on 2026-12-16 00:00 in 35_15).
- Bybit note: 43 older Closed/PendingOpen Bybit contracts returned empty/purged klines from Bybit v5 API; remaining 794 crypto Linear USDT perpetuals (Trading + Closed) were scanned with Bybit's own 1d/1h klines, funding history, and 1h account-ratio (buyRatio / sellRatio, strict lag=1h). Bybit's lower per-symbol USDT turnover ($100M+ on 38.9% of top-3 picks vs. 84.2% on Binance) naturally reduces highLiquidity points and total trade count compared to Binance.
- Attribution half-split (Section 4) assigns H1 (2022-2023) vs. H2 (2024-2026) by trade openedAt UTC year; yearly breakdown (Section 5) and Daily/Monthly Sharpe aggregate closed-trade netR by exit UTC date/year.
