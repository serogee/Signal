# Five new ideas, January 2021 to November 2026

Report only. Nothing goes live. Each idea was run once with the settings fixed in the task, and its neighbours were run for reading only. All use Binance USDT-M data with delisted coins and real funding.

## Summary

| Idea                       | Own pass rule | Neighbours                                       | Counts as a pass | $35 can run it                                                                |
| -------------------------- | ------------- | ------------------------------------------------ | ---------------- | ----------------------------------------------------------------------------- |
| 1. Funding carry           | Pass          | in >0.005%: ✗, in >0.02%: ✓, out <0.005%: ✓      | No               | No. BTC needs $100 ($50 perp, the minimum, plus $50 spot), ETH $40.           |
| 2. Trend following         | Fail          | 50/25: ✓, 200/100: ✗                             | No               | No. 1R must be at least $12.55, and up to $468 of positions are open at once. |
| 3. Weekly momentum         | Fail          | 14d: ✗, 56d: ✗, top/bottom 2: ✗, top/bottom 5: ✗ | No               | No. BTC is picked, so every position needs $50: $300.                         |
| 4. Short new listings      | Pass          | day 3: ✗, day 14: ✓, stop 15%: ✓, stop 30%: ✓    | No               | Only at 2x. Up to 14 shorts are open at once, $70 at 1x.                      |
| 5. V5 with a cheaper entry | Fail          | 5 minutes: ✗, 60 minutes: ✗                      | No               | Yes, as V5 now. Sizes do not change.                                          |

**No idea counts as a pass.** Two passed their own rule, funding carry and short new listings, but each had a neighbour that failed. With five tests, about one lucky pass is expected in every four runs of a list like this, so a pass needed its neighbours to hold too. Neither did.

## Costs and checks used everywhere

- Perp maker 0.02%; perp taker 0.05% plus 0.05% slippage on market and stop fills; spot taker 0.1% plus 0.05% slippage.
- A limit fills only when price trades through it. Inside one candle, the bad event comes first.
- Eras and half-years use UTC dates. Trades count in the half-year they closed, except for funding carry and momentum, which hold for long stretches: those use the change in marked equity in each half-year.
- Deepest drop and longest time without a new high are measured on equity marked every day, except for idea 4 (at each close) and idea 5 (at each close, as in earlier V5 reports).

## 1. Funding carry (BTC and ETH)

**Verdict: passes its own rule, but does not count.** It made +39.6% of capital, +31.9% in 2021-2023 and +7.7% in 2024-2026, and was up in 8 of 12 half-years with a worst month of -0.14%. But the neighbour that enters above 0.005% was up in only 5 half-years. The pass is also thin: two of its 8 good half-years made +0.02% and +0.40%, and most of the profit came in 2021 (+30.0% of +39.6%).

It has not been in a trade since early 2025. BTC's and ETH's funding never went above 0.01% per 8 hours in 2025-2026, so the average of three rates never passed the entry line.

Each coin is half the capital. A position is spot bought and the same value shorted on perps, with perp margin at 1x, so the capital is twice the position.

| Setting                             | Trades | Won   | Total  | 2021-2023 | 2024-2026 | Half-years up | Deepest drop | Worst month | Longest without a new high | Funding | Pass |
| ----------------------------------- | ------ | ----- | ------ | --------- | --------- | ------------- | ------------ | ----------- | -------------------------- | ------- | ---- |
| In above 0.01%, out below 0 (fixed) | 18     | 83.3% | +39.6% | +31.9%    | +7.7%     | 8             | 0.9%         | -0.14%      | 666 days                   | +41.7%  | Yes  |
| in >0.005%                          | 209    | 15.8% | +27.5% | +22.4%    | +5.2%     | 5             | 9.5%         | -1.15%      | 1060 days                  | +53.3%  | No   |
| in >0.02%                           | 14     | 85.7% | +38.1% | +31.5%    | +6.6%     | 8             | 0.9%         | -0.15%      | 666 days                   | +39.8%  | Yes  |
| out <0.005%                         | 21     | 76.2% | +37.6% | +31.5%    | +6.0%     | 8             | 0.9%         | -0.10%      | 690 days                   | +40.0%  | Yes  |

By year, fixed setting: 2021 +30.0%, 2022 +0.0%, 2023 +1.9%, 2024 +7.3%, 2025 +0.4%, 2026 +0.0%.

| Half-year | in >0.01%, out <0 | in >0.005% | in >0.02% | out <0.005% |
| --------- | ----------------- | ---------- | --------- | ----------- |
| 2021 H1   | +26.58%           | +25.72%    | +26.51%   | +26.60%     |
| 2021 H2   | +3.40%            | +4.11%     | +3.30%    | +3.39%      |
| 2022 H1   | +0.02%            | -5.07%     | +0.02%    | +0.02%      |
| 2022 H2   | +0.00%            | -3.68%     | +0.00%    | +0.00%      |
| 2023 H1   | +0.47%            | -0.11%     | +0.47%    | +0.10%      |
| 2023 H2   | +1.42%            | +1.40%     | +1.26%    | +1.42%      |
| 2024 H1   | +5.78%            | +6.61%     | +5.01%    | +4.79%      |
| 2024 H2   | +1.52%            | +1.85%     | +1.22%    | +1.24%      |
| 2025 H1   | +0.40%            | -1.12%     | +0.37%    | +0.01%      |
| 2025 H2   | +0.00%            | -0.20%     | +0.00%    | +0.00%      |
| 2026 H1   | +0.00%            | -1.30%     | +0.00%    | +0.00%      |
| 2026 H2   | +0.00%            | -0.67%     | +0.00%    | +0.00%      |

Smallest account: the BTC perp order must be at least $50, so a BTC position needs $50 of spot and $50 of margin, $100. ETH needs $40. Both, at equal capital, need $200. $35 cannot run it.

## 2. Trend following (BTC and ETH)

**Verdict: fail.** It made +17.1R, but -0.9R in 2021-2023, and 6 half-years were up against 6 down. The 50/25 neighbour passed and the 200/100 one lost. Most of the profit came in 2024. Its equity high was in May 2021, from a trade still open at the top, so it went 2029 days without a new high.

1R is 2 x ATR(20) at entry, a simple average of the true range of the 20 days up to the signal. Orders are filled at the next day's open. A trade still open at the end was closed at the last close.

| Setting        | Trades | Won   | Total  | R/trade | 2021-2023 | 2024-2026 | Half-years up / down | Deepest drop | Worst month | Longest without a new high | Funding | Pass |
| -------------- | ------ | ----- | ------ | ------- | --------- | --------- | -------------------- | ------------ | ----------- | -------------------------- | ------- | ---- |
| 100/50 (fixed) | 41     | 48.8% | +17.1R | +0.42R  | -0.9R     | +18.1R    | 6 / 6                | 38.4R        | -7.2R       | 2029 days                  | -16.2R  | No   |
| 50/25          | 76     | 48.7% | +44.5R | +0.59R  | +3.5R     | +41.1R    | 9 / 3                | 24.2R        | -8.9R       | 893 days                   | -13.1R  | Yes  |
| 200/100        | 20     | 40.0% | -3.7R  | -0.19R  | -3.4R     | -0.4R     | 3 / 6                | 46.4R        | -10.6R      | 2029 days                  | -17.8R  | No   |

| Half-year | 100/50 | 50/25  | 200/100 |
| --------- | ------ | ------ | ------- |
| 2021 H1   | +8.1R  | +5.1R  | -1.1R   |
| 2021 H2   | -2.6R  | +0.2R  | +4.8R   |
| 2022 H1   | -2.2R  | -0.2R  | -7.3R   |
| 2022 H2   | +3.8R  | -2.3R  | -       |
| 2023 H1   | -5.7R  | +2.3R  | +5.0R   |
| 2023 H2   | -2.3R  | -1.7R  | -4.8R   |
| 2024 H1   | +12.2R | +16.3R | -       |
| 2024 H2   | -1.9R  | +4.7R  | +11.6R  |
| 2025 H1   | +4.3R  | +4.2R  | -2.6R   |
| 2025 H2   | +0.7R  | +0.5R  | -2.0R   |
| 2026 H1   | +4.5R  | +1.5R  | -       |
| 2026 H2   | -1.7R  | +13.9R | -7.4R   |

Smallest account: the BTC perp order must be at least $50, so 1R must be at least $12.55, and up to $468 of positions were open at once. $35 cannot run it.

## 3. Weekly momentum (top 20 perps)

**Verdict: fail.** It made +496.3% of capital and was up in both eras, but its worst month was -82.6% against a limit of -20%, and its deepest drop was 124.6% of capital. Every neighbour also failed the worst-month limit. Losing more than the whole capital in a month would have wiped out a 1x account.

Funding was large and in its favour (+231.7% of capital). Without stops, a long on a coin being squeezed kept growing and was paid the shorts' heavy funding: MYX, held long from August to October 2025, doubled while its funding added up to -97%, and TRB did the same in late 2023. The same lack of stops made the worst weeks.

Capital is the value of the 6 positions at 1x. Each Monday, positions are resized to equal value at the open, paying costs on the part that changes. A coin needs 30 days of volume and the full ranking period to be picked. Funding uses the position value at the day's open.

| Setting                           | Positions | Won   | Total   | 2021-2023 | 2024-2026 | Half-years up | Deepest drop | Worst month | Worst 12 months | Longest without a new high | Funding | Pass |
| --------------------------------- | --------- | ----- | ------- | --------- | --------- | ------------- | ------------ | ----------- | --------------- | -------------------------- | ------- | ---- |
| 28 days, top and bottom 3 (fixed) | 953       | 46.3% | +496.3% | +32.9%    | +463.5%   | 8             | 124.6%       | -82.6%      | -43.1%          | 604 days                   | +231.7% | No   |
| with a 15% stop (reading only)    | 1305      | 38.4% | +179.4% | -36.7%    | +216.3%   | 8             | 93.4%        | -30.9%      | -66.1%          | 1567 days                  | +194.0% | -    |
| 14d                               | 1200      | 47.5% | +637.5% | +67.9%    | +569.7%   | 9             | 69.5%        | -25.4%      | -53.3%          | 503 days                   | +216.9% | No   |
| 56d                               | 669       | 47.5% | +552.9% | +26.9%    | +526.1%   | 8             | 72.9%        | -24.7%      | -67.7%          | 646 days                   | +241.4% | No   |
| top/bottom 2                      | 693       | 44.6% | +701.4% | +24.2%    | +677.3%   | 8             | 186.7%       | -110.3%     | -86.8%          | 610 days                   | +291.4% | No   |
| top/bottom 5                      | 1349      | 46.0% | +295.4% | +45.9%    | +249.6%   | 8             | 79.7%        | -51.5%      | -13.3%          | 328 days                   | +149.2% | No   |

| Half-year | 28d top/bottom 3 | with a 15% stop (reading only) | 14d     | 56d     | top/bottom 2 | top/bottom 5 |
| --------- | ---------------- | ------------------------------ | ------- | ------- | ------------ | ------------ |
| 2021 H1   | -62.2%           | -50.3%                         | -30.3%  | -28.8%  | -74.0%       | -45.1%       |
| 2021 H2   | +111.6%          | +28.7%                         | +76.3%  | +59.1%  | +113.7%      | +55.2%       |
| 2022 H1   | -16.8%           | -16.7%                         | -14.9%  | -25.7%  | -10.4%       | -1.4%        |
| 2022 H2   | -17.2%           | -31.7%                         | -8.5%   | -24.9%  | -29.1%       | -2.4%        |
| 2023 H1   | +14.0%           | +12.9%                         | +15.1%  | +22.6%  | +8.9%        | +13.8%       |
| 2023 H2   | +3.6%            | +20.3%                         | +30.1%  | +24.7%  | +15.0%       | +25.8%       |
| 2024 H1   | -8.2%            | -26.0%                         | +6.1%   | +12.0%  | -43.6%       | -9.3%        |
| 2024 H2   | +34.1%           | +44.5%                         | +25.5%  | -2.7%   | +39.2%       | +12.3%       |
| 2025 H1   | +127.4%          | +17.4%                         | +90.4%  | +73.1%  | +181.2%      | +73.3%       |
| 2025 H2   | +34.2%           | +91.2%                         | +187.5% | +97.3%  | +81.2%       | +16.2%       |
| 2026 H1   | +228.3%          | +23.4%                         | +197.5% | +275.7% | +338.1%      | +136.2%      |
| 2026 H2   | +47.7%           | +65.7%                         | +62.7%  | +70.7%  | +81.3%       | +20.9%       |

Smallest account: BTC was picked, and the positions are equal, so each needs the $50 BTC minimum: $300. $35 cannot run it.

## 4. Short new listings

**Verdict: passes its own rule, but does not count.** It made +93.0R over 487 shorts, +32.0R in 2021-2023 and +61.0R in 2024-2026, was up in 9 of 12 half-years, and beat 98.8% of the 1,000 random-coin runs. But the day-3 neighbour beat only 82.1% of its control runs.

The control shows how much is just the market falling. Shorting a random older coin on the same dates made +53.1R at the median (5% to 95%: +23.9R to +82.2R). New listings did better than that, but more than half the result is the general fall.

Listing day is the coin's first day in the Binance archive. For coins already listed when the daily data starts (October 2020), it is the first month of their archive. Daily candles are used, with the stop first when a day reaches both. For the day-3 and day-14 neighbours, the $20M rule is checked on the day before entry. 1R is the stop plus 0.2% of costs.

| Setting                 | Trades | Won   | Total   | R/trade | 2021-2023 | 2024-2026 | Half-years up | Deepest drop | Worst month | Longest without a new high | Funding | Beat the control | Pass |
| ----------------------- | ------ | ----- | ------- | ------- | --------- | --------- | ------------- | ------------ | ----------- | -------------------------- | ------- | ---------------- | ---- |
| day 8, stop 20% (fixed) | 487    | 45.2% | +93.0R  | +0.191R | +32.0R    | +61.0R    | 9 of 12       | 22.7R        | -10.1R      | 253 days                   | -3.0R   | 98.8%            | Yes  |
| day 3                   | 550    | 44.2% | +78.3R  | +0.142R | +21.6R    | +56.6R    | 11 of 12      | 35.8R        | -18.0R      | 484 days                   | -10.3R  | 82.1%            | No   |
| day 14                  | 434    | 45.9% | +85.6R  | +0.197R | +18.9R    | +66.7R    | 8 of 12       | 27.0R        | -8.4R       | 554 days                   | +2.9R   | 100.0%           | Yes  |
| stop 15%                | 487    | 43.3% | +111.6R | +0.229R | +32.1R    | +79.5R    | 9 of 12       | 17.3R        | -7.6R       | 317 days                   | -4.3R   | 99.4%            | Yes  |
| stop 30%                | 487    | 53.0% | +85.0R  | +0.175R | +16.3R    | +68.7R    | 10 of 12      | 22.8R        | -8.5R       | 328 days                   | -1.9R   | 100.0%           | Yes  |

| Half-year | day 8, stop 20% | day 3  | day 14 | stop 15% | stop 30% |
| --------- | --------------- | ------ | ------ | -------- | -------- |
| 2021 H1   | +9.6R           | +2.9R  | +22.0R | +9.2R    | +5.6R    |
| 2021 H2   | -0.7R           | +9.1R  | -5.5R  | -4.7R    | +0.9R    |
| 2022 H1   | +10.0R          | +6.2R  | +7.8R  | +8.7R    | +10.8R   |
| 2022 H2   | +3.6R           | +8.9R  | -1.1R  | +5.1R    | +2.0R    |
| 2023 H1   | +5.4R           | +4.5R  | +7.2R  | +6.6R    | -1.8R    |
| 2023 H2   | +4.1R           | -9.9R  | -11.5R | +7.2R    | -1.1R    |
| 2024 H1   | +6.0R           | +1.4R  | +7.9R  | -0.4R    | +5.9R    |
| 2024 H2   | -5.3R           | +5.2R  | -12.3R | +8.3R    | +0.7R    |
| 2025 H1   | +49.1R          | +37.2R | +28.1R | +56.5R   | +35.9R   |
| 2025 H2   | +9.7R           | +6.5R  | +23.8R | +14.9R   | +7.6R    |
| 2026 H1   | -0.1R           | +3.9R  | +13.6R | -1.6R    | +15.5R   |
| 2026 H2   | +1.7R           | +2.3R  | +5.6R  | +1.8R    | +3.2R    |

Smallest account: each short must be at least $5, and up to 14 were open at once: $70 at 1x. $35 could run it only at 2x, with 1R of about $1.

Worst month and deepest drop are measured at closes only, so open shorts' swings inside a month are not counted.

## 5. V5 with a cheaper entry

**Verdict: fail.** The 15-minute limit filled 87.9% of signals and made +173.0R against the baseline's +207.5R. It made more in 2021-2023 (+62.1R against +47.1R) but less in 2024-2026 (+110.9R against +160.3R), and less per trade (+0.078R against +0.085R). Both neighbours failed too.

The fills got a better price: those same signals made +66.6R with the normal entry, against +173.0R filled at the line. But the signals it missed were the ones that ran away and never came back. With the normal entry they made +136.4R, and 50.3% of them won, against the baseline's 37.6%.

The limit is placed after the candle where the stop order would have filled. It is valid for the window and fills when price trades back through the line. In the candle it fills, a stop counts but a target does not. After a miss, the coin goes back to V5's normal rules, so a new signal can arm it again.

| Setting              | Trades | Won   | Total   | R/trade | 2021-2023 | 2024-2026 | Half-years up | Deepest drop | Worst month | Longest without a new high | Funding | Filled | Missed trades, with the normal entry | Pass |
| -------------------- | ------ | ----- | ------- | ------- | --------- | --------- | ------------- | ------------ | ----------- | -------------------------- | ------- | ------ | ------------------------------------ | ---- |
| Baseline, stop entry | 2437   | 37.6% | +207.5R | +0.085R | +47.1R    | +160.3R   | 10            | 69.4R        | -21.5R      | 450 days                   | -9.1R   | -      | -                                    | -    |
| 15 minutes (fixed)   | 2207   | 36.7% | +173.0R | +0.078R | +62.1R    | +110.9R   | 9             | 59.9R        | -19.9R      | 415 days                   | -9.4R   | 87.9%  | 290: +136.4R, 50.3% won              | No   |
| 5 minutes            | 2083   | 36.2% | +134.6R | +0.065R | +50.0R    | +84.6R    | 8             | 56.6R        | -19.8R      | 436 days                   | -7.2R   | 80.4%  | 467: +165.0R, 46.5% won              | No   |
| 60 minutes           | 2304   | 36.7% | +178.8R | +0.078R | +50.1R    | +128.7R   | 9             | 67.1R        | -20.9R      | 436 days                   | -9.8R   | 93.9%  | 148: +128.5R, 63.5% won              | No   |

| Half-year | Baseline | 15 minutes | 5 minutes | 60 minutes |
| --------- | -------- | ---------- | --------- | ---------- |
| 2021 H1   | -6.4R    | -4.7R      | -1.5R     | -4.8R      |
| 2021 H2   | +17.4R   | +19.2R     | +12.2R    | +18.1R     |
| 2022 H1   | -58.0R   | -49.7R     | -44.4R    | -56.8R     |
| 2022 H2   | +46.3R   | +43.9R     | +42.0R    | +47.6R     |
| 2023 H1   | +9.3R    | +12.3R     | +7.5R     | +11.1R     |
| 2023 H2   | +38.6R   | +41.1R     | +34.2R    | +34.8R     |
| 2024 H1   | +6.0R    | -8.9R      | -9.7R     | -6.1R      |
| 2024 H2   | +11.0R   | +0.1R      | -1.7R     | +9.0R      |
| 2025 H1   | +87.4R   | +62.5R     | +46.6R    | +69.3R     |
| 2025 H2   | +3.8R    | +16.2R     | +16.4R    | +16.0R     |
| 2026 H1   | +32.3R   | +27.2R     | +27.7R    | +30.0R     |
| 2026 H2   | +19.8R   | +13.8R     | +5.1R     | +10.5R     |

Totals are without funding, as in earlier V5 reports. The funding column shows what funding would add.

The baseline here has 2,437 trades and +207.5R, one trade more than the 2,436 and +208.5R of earlier reports. That trade, a -1.05R loss opened at 20:50 UTC on 30 November 2026, was cut off by the same 8-hour date error described in the robustness checks report.

Smallest account: unchanged from V5 now, which runs on $35.
