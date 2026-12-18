# The Stycrypt short, tested

Report only. Nothing goes live. Binance USDT-M perpetuals, delisted coins included, real funding.

## Verdict

**Fail.** It fails three of the four pass conditions, so it is not tuned.

- It made +11.2R over 2,290 trades, +0.005R a trade: +33.7R in 2021-2023 but -22.5R from 2024 to September 2026.
- Shorting the same signals at market (C1) made more, +82.6R, though C1 also lost in 2021-2023 (-45.5R) and fell 189.5R at its worst.
- Only 3 of the 8 neighbours were above 0 in both eras.
- Waiting for the extra 15% picks the wrong half. Of 4,783 signals, the 48% that rose another 15% were the ones that kept rising: shorted at market, they lost 2,124.5R, and the limit only brought them back to about even. The 52% that never rose 15% fell instead, a median 13.2% within 7 days, and the limit never got in.
- His own calls were 5 closed trades with stops, +2.24R before costs. That is far too few to judge him by.

Steps 1 to 3, including the exact rule, were committed before any backtest ran (commit `3530b9e`).

## Step 1: his 13 calls, replayed

Binance 1m candles from the minute after each post, up to 2026-12-18 08:08 UTC. A limit short fills when price trades above the entry. R is by his levels, before costs: a win is (entry - TP1) / (stop - entry), and a stop is -1R.

| Coin     | Posted (UTC)         | Price then | Entry above it | Filled after | Result       | R by his levels |
| -------- | -------------------- | ---------- | -------------- | ------------ | ------------ | --------------- |
| MAGMA    | 2026-10-22 (no time) | 0.32305    | +69.9%         | 13.3 hours   | TP1          | no stop given   |
| VVV      | 2026-11-21 19:58     | 24.01      | +22.3%         | 100.2 hours  | TP1          | +2.25R          |
| PIEVERSE | 2026-11-22 09:56     | 4.9542     | +13.0%         | -            | Never filled | -               |
| BIGTIME  | 2026-11-25 12:46     | 0.006414   | +29.1%         | -            | Never filled | -               |
| BLUR     | 2026-11-25 16:03     | 0.009764   | +11.8%         | 2.0 hours    | TP1          | +1.67R          |
| NIGHT    | 2026-11-28 11:46     | 0.05453    | +31.5%         | -            | Never filled | -               |
| EVAA     | 2026-11-30 06:21     | 12.4689    | +90.8%         | -            | Never filled | -               |
| BTW      | 2026-12-02 18:50     | 2.4756     | +9.8%          | 45.5 hours   | Stop         | -1.00R          |
| HANA     | 2026-12-07 18:57     | 0.0169     | +15.1%         | -            | Never filled | -               |
| ZETA     | 2026-12-08 14:14     | 0.08484    | +9.9%          | -            | Never filled | -               |
| EDEN     | 2026-12-10 11:57     | 0.14718    | +16.9%         | 98.8 hours   | TP1          | +0.32R          |
| O        | 2026-12-14 21:43     | 1.0144     | +13.8%         | 5.8 hours    | Stop         | -1.00R          |
| INIT     | 2026-12-17 19:01     | 0.23438    | +2.4%          | 0.6 hours    | Open         | -               |

This matches the count by hand: 6 never filled; TP1 on VVV, BLUR, EDEN and MAGMA; stops on BTW and O; INIT still open.

- **EDEN** filled and reached TP1 in the same minute (14 December, 14:44 UTC). The trades in that minute show the fill 31.2 seconds in and TP1 at 35.2 seconds, with no trade at the stop, so TP1 counts. Its TP1 was only 4% below the entry, which is why its R is small.
- **MAGMA** was posted with a date only and no stop. The replay starts at 00:00 UTC, so it may have filled before the post. With no stop, its R can't be given; TP1 was 52% below the entry.
- Of the 6 filled calls with a stop, 3 won and 2 lost, for +2.24R before costs. INIT is open.

## Step 2: the coins he picked

At the time of each post, from 1m candles. Volume is yesterday's (UTC) in USDT. Funding is the last rate settled before the post.

| Coin       | 24h   | 7 days | 30 days | Above 30-day low | Below all-time high | Volume yesterday | Funding  |
| ---------- | ----- | ------ | ------- | ---------------- | ------------------- | ---------------- | -------- |
| MAGMA      | +16%  | +39%   | +41%    | +74%             | -61%                | $54.1M           | +0.0050% |
| VVV        | +21%  | +36%   | -8%     | +44%             | -31%                | $52.9M           | +0.0050% |
| PIEVERSE   | +66%  | +152%  | +376%   | +423%            | -2%                 | $106.0M          | +0.0130% |
| BIGTIME    | +60%  | +45%   | -6%     | +69%             | -99%                | $8.0M            | -1.0774% |
| BLUR       | +21%  | +53%   | +33%    | +73%             | -99%                | $10.0M           | -0.0090% |
| NIGHT      | +12%  | +37%   | +43%    | +55%             | -54%                | $15.3M           | -0.0000% |
| EVAA       | +681% | +327%  | +958%   | +1122%           | -9%                 | $2,087.3M        | +0.1918% |
| BTW        | +2%   | +174%  | +127%   | +648%            | -10%                | $424.1M          | +0.0119% |
| HANA       | +37%  | +5%    | +25%    | +92%             | -93%                | $2.0M            | +0.0744% |
| ZETA       | +57%  | +198%  | +144%   | +320%            | -97%                | $385.9M          | -0.0173% |
| EDEN       | +13%  | +274%  | +215%   | +399%            | -86%                | $838.1M          | -0.0048% |
| O          | +77%  | +18%   | +104%   | +132%            | -18%                | $9.5M            | +0.0108% |
| INIT       | +49%  | +67%   | +132%   | +202%            | -84%                | $67.1M           | +0.0050% |
| **Median** | +37%  | +53%   | +104%   | +132%            | -61%                | $54.1M           | +0.0050% |

The rule is checked at 00:00 UTC on daily candles, so the same numbers were also taken at 00:00 UTC of each posting day. The number in brackets is the coin's percentile among all USDT perps with at least $20M of volume yesterday on that day (100 = the highest).

| Coin       | 24h        | 7 days      | 30 days     | Above 30-day low | Below all-time high | Volume yesterday |
| ---------- | ---------- | ----------- | ----------- | ---------------- | ------------------- | ---------------- |
| MAGMA      | +16% (95)  | +39% (89)   | +41% (86)   | +74% (84)        | -61% (82)           | $54M (44)        |
| VVV        | -5% (57)   | +9% (84)    | -23% (72)   | +24% (80)        | -40% (93)           | $53M (46)        |
| PIEVERSE   | +13% (95)  | +87% (98)   | +234% (98)  | +260% (98)       | -6% (100)           | $106M (71)       |
| BIGTIME    | +6% (86)   | -8% (62)    | -40% (25)   | +7% (25)         | -100% (1)           | $8M (0)          |
| BLUR       | +8% (88)   | +38% (90)   | +15% (88)   | +53% (81)        | -99% (4)            | $10M (0)         |
| NIGHT      | +4% (75)   | +19% (83)   | +25% (92)   | +43% (78)        | -58% (84)           | $15M (0)         |
| EVAA       | +190% (99) | +239% (99)  | +593% (100) | +675% (100)      | -43% (94)           | $2,087M (97)     |
| BTW        | +19% (99)  | +190% (97)  | +118% (95)  | +603% (97)       | -15% (100)          | $424M (87)       |
| HANA       | +17% (88)  | -18% (25)   | -7% (79)    | +44% (79)        | -95% (44)           | $2M (0)          |
| ZETA       | +28% (97)  | +50% (96)   | +18% (86)   | +111% (91)       | -99% (18)           | $386M (90)       |
| EDEN       | +25% (94)  | +154% (100) | +134% (99)  | +263% (96)       | -90% (54)           | $838M (95)       |
| O          | -10% (6)   | -33% (3)    | +12% (80)   | +31% (59)        | -54% (88)           | $10M (0)         |
| INIT       | +16% (92)  | +18% (81)   | +77% (91)   | +132% (90)       | -88% (59)           | $67M (58)        |
| **Median** | +16% (92)  | +38% (89)   | +25% (88)   | +74% (84)        | -61% (82)           | $54M (46)        |

What his picks have in common:

- They had already risen: on the posting day his median coin was in the top 8% of the market by its 24h change, and in the top 11% by its 7-day change.
- His entries were a median 15.1% above the price when posted, his stops a median 13.2% above the entry, and his TP1 a median 24.7% below it. These match the 15%, 13% and 25% of step 4.
- They were not always liquid: 5 of 13 had less than $20M of volume the day before (BIGTIME, BLUR, NIGHT, HANA and O), so the $20M rule of step 4 would have skipped them.
- They did not share a distance from their all-time high: some were near it (PIEVERSE, BTW) and some 99% below (BIGTIME, BLUR, ZETA).

**Which measure separates his picks best.** For each measure, the threshold is the median of his picks at 00:00 UTC, rounded to the nearest 5%. It is compared with every other perp with $20M+ of volume on his 13 posting days:

| Measure          | Threshold | His picks at or above | Other perps at or above | Ratio |
| ---------------- | --------- | --------------------- | ----------------------- | ----- |
| 24h change       | +15%      | 7 of 13 (54%)         | 78 of 1,001 (7.8%)      | 6.9   |
| 7-day change     | +40%      | 5 of 13 (38%)         | 91 of 1,001 (9.1%)      | 4.2   |
| 30-day change    | +25%      | 6 of 13 (46%)         | 126 of 1,000 (12.6%)    | 3.7   |
| Above 30-day low | +75%      | 6 of 13 (46%)         | 140 of 1,000 (14.0%)    | 3.3   |

The 24h change separates best by this ratio, and also has the highest median percentile (92). It is chosen.

## Step 3: the rule, fixed before step 4

Signals:

- Binance USDT-M perpetuals, including delisted ones. USDC, FDUSD and BTCDOM contracts are left out.
- Checked once a day at 00:00 UTC, on daily candles. A coin signals when:
  - its volume yesterday was at least $20M, and
  - its 24h change, yesterday's close against the close the day before, was at least +15%.
- One signal per coin per 30 days, counted from the signal day. No new signal on a coin while a trade on it is still open.
- The signal price is the open at 00:00 UTC. Signals run from 2021-01-01 to 2026-09-30.

Trades:

- **Entry:** a limit short at the signal price plus 15%, valid 7 days (until 00:00 UTC seven days later). It fills when a 1m candle trades above it, at the limit price.
- **Stop:** 13% above the entry. **Target:** 25% below the entry. No time limit; trades still open at the end of the data are closed at the last price and counted.
- **Costs:** maker 0.02% on the entry and the target; taker 0.05% plus 0.05% slippage on the stop. Funding on the position value at each funding time.
- **1R** is the stop distance plus the costs of a stop: 13% + 0.02% + 0.10% = 13.12% of the entry.
- **Inside the entry minute:** a touch of the stop in the fill minute is a stop. A touch of the target in the fill minute does not count, since it may have come before the fill.
- **Later minutes:** a minute that reaches both the stop and the target is a stop.
- **A coin delisted while a short is open** closes at its last traded price.
- **Eras and half-years** go by the day the order filled, since trades have no time limit and the test window is set by the signal dates.

Controls:

- **C1:** the same signals, shorted at market at the signal price, with the stop 13% above and the target 25% below that price. Costs are taker 0.05% plus 0.05% on entry, so 1R is 13.20%.
- **C2:** BTC's change in each half-year, next to the results.

Neighbours, one setting changed at a time: entry +10% and +20%; stop 10% and 16%; target 20% and 30%; valid 3 and 14 days.

Pass, all of these:

- Above 0 in 2021-2023 and in 2024 to September 2026.
- Above 0 in at least 2/3 of half-years with trades.
- More total R than C1.
- At least 5 of the 8 neighbours above 0 in both eras.

If it fails, it is not tuned.

## Step 4: backtest, January 2021 to September 2026

All USDT perps with a signal under the step 3 rule, 4,783 signals in all. Fills and exits come from 1m candles: daily candles find the fill day and the first day that reaches the stop or the target, and that day's 1m candles settle it. Four trades were checked again with separate code, and all matched. Deepest drop, worst month and longest losing streak come from closed trades, in the order they closed. R includes funding.

| Pass condition                                    | Result                | Met |
| ------------------------------------------------- | --------------------- | --- |
| Above 0 in 2021-2023 and 2024 to Sep 2026         | +33.7R and -22.5R     | No  |
| Above 0 in at least 2/3 of half-years with trades | 8 of 12               | Yes |
| More total R than C1                              | +11.2R against +82.6R | No  |
| At least 5 of 8 neighbours above 0 in both eras   | 3 of 8                | No  |

| Setting                                   | Signals | Filled | Trades | Won   | Total  | R/trade | 2021-2023 | 2024 to Sep 2026 | Half-years up | Deepest drop | Worst month | Longest losing streak | Funding | Open over 30 days | Both eras above 0 |
| ----------------------------------------- | ------- | ------ | ------ | ----- | ------ | ------- | --------- | ---------------- | ------------- | ------------ | ----------- | --------------------- | ------- | ----------------- | ----------------- |
| Fixed: +15%, stop 13%, target 25%, 7 days | 4,783   | 48%    | 2,290  | 34.8% | +11.2R | +0.005R | +33.7R    | -22.5R           | 8 of 12       | 72.7R        | -52.6R      | 38                    | -11.4R  | 42                | No                |
| C1: market at the signal                  | 4,782   | 100%   | 4,782  | 35.4% | +82.6R | +0.017R | -45.5R    | +128.0R          | 6 of 12       | 189.5R       | -86.0R      | 76                    | -21.3R  | 230               | No                |
| entry +10%                                | 4,784   | 61%    | 2,899  | 34.9% | +22.3R | +0.008R | -22.1R    | +44.4R           | 7 of 12       | 112.0R       | -77.2R      | 67                    | -20.6R  | 62                | No                |
| entry +20%                                | 4,784   | 38%    | 1,841  | 36.1% | +82.4R | +0.045R | +34.7R    | +47.7R           | 8 of 12       | 47.7R        | -22.2R      | 26                    | -7.2R   | 22                | Yes               |
| stop 10%                                  | 4,784   | 48%    | 2,291  | 29.9% | +68.5R | +0.030R | +76.7R    | -8.2R            | 8 of 12       | 77.5R        | -57.4R      | 47                    | -14.8R  | 28                | No                |
| stop 16%                                  | 4,783   | 48%    | 2,290  | 39.6% | +9.7R  | +0.004R | +13.6R    | -3.9R            | 8 of 12       | 68.9R        | -43.0R      | 38                    | -10.2R  | 52                | No                |
| target 20%                                | 4,784   | 48%    | 2,290  | 40.5% | +34.5R | +0.015R | +34.3R    | +0.2R            | 10 of 12      | 66.6R        | -22.6R      | 22                    | -10.7R  | 14                | Yes               |
| target 30%                                | 4,782   | 48%    | 2,290  | 30.2% | -31.3R | -0.014R | -2.8R     | -28.5R           | 6 of 12       | 117.8R       | -54.3R      | 42                    | -8.5R   | 101               | No                |
| valid 3 days                              | 4,783   | 36%    | 1,702  | 34.1% | -34.3R | -0.020R | +29.9R    | -64.2R           | 5 of 12       | 81.0R        | -30.9R      | 27                    | -17.7R  | 26                | No                |
| valid 14 days                             | 4,783   | 57%    | 2,707  | 34.9% | +30.5R | +0.011R | +27.7R    | +2.8R            | 7 of 12       | 85.6R        | -62.5R      | 41                    | -5.7R   | 55                | Yes               |

C1 enters every signal, so it has twice the trades of the fixed setting, and its drops are larger for that reason too.

**C2, the market.** Half-years go by the day the order filled; C1's by the signal day. BTC's change is from the half-year's first open to its last close.

| Half-year        | Fixed        | C1            | BTC (C2) |
| ---------------- | ------------ | ------------- | -------- |
| 2021 H1          | +14.7R (256) | -73.9R (409)  | +21.0%   |
| 2021 H2          | +8.2R (136)  | -43.3R (271)  | +31.9%   |
| 2022 H1          | +5.0R (78)   | +44.3R (218)  | -56.9%   |
| 2022 H2          | +11.1R (52)  | +87.2R (199)  | -17.0%   |
| 2023 H1          | +2.5R (91)   | -2.9R (188)   | +84.2%   |
| 2023 H2          | -7.9R (109)  | -57.0R (246)  | +38.9%   |
| 2024 H1          | +9.1R (179)  | +28.9R (368)  | +48.3%   |
| 2024 H2          | -15.6R (237) | -79.0R (476)  | +49.0%   |
| 2025 H1          | +15.6R (255) | +80.0R (579)  | +14.5%   |
| 2025 H2          | +9.0R (366)  | +118.2R (769) | -18.2%   |
| 2026 H1          | -39.2R (343) | +31.8R (702)  | -33.1%   |
| 2026 H2 (to Sep) | -1.4R (188)  | -51.9R (357)  | +42.6%   |

In the 4 half-years BTC fell, the fixed setting made -14.0R; in the 8 it rose, +25.2R. So it did not depend on a falling market: its worst half-year, 2026 H1 (-39.2R), was one of BTC's worst too.

**How the trades ended.** 1,491 stops, 794 targets, 4 closed when their coin was delisted, and 1 still open at the end of the data, closed at its last price. A win was +1.89R on average, after costs and funding, and a loss -1.00R. The median trade lasted 1.6 days; 42 lasted more than 30.

**What the unfilled signals did.** 2,493 signals never rose 15% within 7 days; their median highest point was 6.0% above the signal price. After 7 days, 90% were lower than the signal price, by a median 13.2%. After 30 days, 77% were lower, by a median 20.1%. Shorted at market (C1), they made +2,210.0R, while the 2,288 signals that did fill lost 2,124.5R at market.

That split can't be traded: whether a signal will rise another 15% is only known afterwards. It shows that the extra 15% is not a better price for the same trade. It sorts the signals into coins still running, which the limit shorts, and coins already turning down, which it misses.
