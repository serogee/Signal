# Short new listings: pre-registered checks 1 and 2

Report only. Nothing goes live. The rules, control and pass rule are those of [the pre-registered checks](../preregistered-listing-shorts.md), unchanged.

## Verdict

**Not confirmed.** Day 8 and day 14 both pass check 2 but both fail check 1. The idea needed every check to pass for both settings, so check 3 can no longer confirm it.

- **Check 1, Bybit: fail.** Both settings made money, but less than shorting random older Bybit coins on the same dates: day 8 beat only 150 of 1,000 control runs, and day 14 only 25.
- **Check 2, Binance with exact fills: pass.** Exact fills changed almost nothing. Only one listing short (day 8) had a day that reached both its stop and its target, and on 1m candles it was still a stop. Day 8 beat 989 of 1,000 control runs and day 14 999.
- **A known limit works against check 1.** Bybit's API has no candles for delisted coins, so 330 of the 828 crypto USDT perps Bybit listed in the period are left out (121 of them listed in 2024). New listings that were later delisted are likely the ones that fell most, so leaving them out probably makes the listing shorts look worse. The pre-registered rule still decides: check 1 fails.

## Check 1: Bybit's new listings

Bybit USDT linear perpetuals, crypto only (no stock, ETF, commodity or forex contracts, and no coin whose name starts with USD, FDUSD or USDC). The listing day is the UTC day of `launchTime`. 498 live coins were first listed from 2021-01-01 to 2026-11-30; 482 of them have their first daily candle within a day of `launchTime`. Daily candles from Bybit's API; the days on which one candle reached both the stop and the target (5 in all) were settled on 1m candles. Bybit's fees: taker 0.055% plus 0.05% slippage, maker 0.02% on the target. Bybit's own funding. Data ends 2026-12-01, as in the five ideas report.

| Setting | Shorts | Won   | Wins: count, total, average | Losses: count, total, average | Total  | R/trade | 2021-2023 | 2024-2026 | Half-years up | Deepest drop | Worst month | Longest without a new high | Funding | Control: median (5% to 95%) | Beat the control | Result                                  |
| ------- | ------ | ----- | --------------------------- | ----------------------------- | ------ | ------- | --------- | --------- | ------------- | ------------ | ----------- | -------------------------- | ------- | --------------------------- | ---------------- | --------------------------------------- |
| day 8   | 194    | 41.8% | 81, +149.4R, +1.84R         | 113, -116.3R, -1.03R          | +33.1R | +0.170R | +3.7R     | +29.4R    | 9 of 12       | 25.2R        | -8.3R       | 716 days                   | -5.3R   | +44.2R (+26.2R to +64.3R)   | 150 of 1,000     | Fail: beat the control in only 150 runs |
| day 14  | 176    | 43.2% | 76, +128.8R, +1.70R         | 100, -101.3R, -1.01R          | +27.6R | +0.157R | +11.0R    | +16.6R    | 8 of 12       | 15.4R        | -4.7R       | 662 days                   | -1.4R   | +49.3R (+31.6R to +67.4R)   | 25 of 1,000      | Fail: beat the control in only 25 runs  |

| Half-year | day 8       | day 14     |
| --------- | ----------- | ---------- |
| 2021 H1   | +1.3R (4)   | +5.0R (4)  |
| 2021 H2   | -11.5R (12) | +0.4R (11) |
| 2022 H1   | +5.9R (6)   | +1.8R (7)  |
| 2022 H2   | +2.2R (3)   | +2.2R (3)  |
| 2023 H1   | +4.3R (10)  | +5.2R (6)  |
| 2023 H2   | +1.6R (15)  | -3.6R (12) |
| 2024 H1   | -7.4R (22)  | -1.6R (21) |
| 2024 H2   | -4.5R (18)  | -0.9R (19) |
| 2025 H1   | +23.3R (36) | +7.4R (38) |
| 2025 H2   | +16.8R (53) | +7.3R (41) |
| 2026 H1   | +0.1R (10)  | +4.7R (9)  |
| 2026 H2   | +1.0R (5)   | -0.4R (5)  |

For reading only, without the coins that were also in the Binance test (same coin, entry within 7 days): day 8 has 56 shorts making +6.7R (-0.5R in 2021-2023, +7.3R in 2024-2026), and day 14 has 55 shorts making +14.0R (+14.3R, -0.4R). Most of Bybit's qualifying listings were the same coins as Binance's.

## Check 2: Binance, with exact fills

The shorts and control of the five ideas report, with the new control seed 20271219. Every day on which one daily candle reached both the stop and the target was checked again on Binance's 1m candles, for the listing shorts and the control alike (16 days in all). Deepest drop, worst month and longest time without a new high now come from equity marked every day.

| Setting | Shorts | Won   | Wins: count, total, average | Losses: count, total, average | Total  | R/trade | 2021-2023 | 2024-2026 | Half-years up | Deepest drop | Worst month | Longest without a new high | Funding | Control: median (5% to 95%) | Beat the control | Result |
| ------- | ------ | ----- | --------------------------- | ----------------------------- | ------ | ------- | --------- | --------- | ------------- | ------------ | ----------- | -------------------------- | ------- | --------------------------- | ---------------- | ------ |
| day 8   | 487    | 45.2% | 220, +359.0R, +1.63R        | 267, -266.0R, -1.00R          | +93.0R | +0.191R | +32.0R    | +61.0R    | 9 of 12       | 24.4R        | -10.6R      | 353 days                   | -3.0R   | +53.4R (+23.5R to +83.7R)   | 989 of 1,000     | Pass   |
| day 14  | 434    | 45.9% | 199, +315.6R, +1.59R        | 235, -230.0R, -0.98R          | +85.6R | +0.197R | +18.9R    | +66.7R    | 8 of 12       | 28.9R        | -12.1R      | 532 days                   | +2.9R   | +29.0R (+0.1R to +56.3R)    | 999 of 1,000     | Pass   |

| Half-year | day 8       | day 14      |
| --------- | ----------- | ----------- |
| 2021 H1   | +9.6R (25)  | +22.0R (28) |
| 2021 H2   | -0.7R (14)  | -5.5R (14)  |
| 2022 H1   | +10.0R (15) | +7.8R (14)  |
| 2022 H2   | +3.6R (7)   | -1.1R (7)   |
| 2023 H1   | +5.4R (25)  | +7.2R (27)  |
| 2023 H2   | +4.1R (40)  | -11.5R (36) |
| 2024 H1   | +6.0R (40)  | +7.9R (38)  |
| 2024 H2   | -5.3R (68)  | -12.3R (58) |
| 2025 H1   | +49.1R (93) | +28.1R (78) |
| 2025 H2   | +9.7R (118) | +23.8R (96) |
| 2026 H1   | -0.1R (35)  | +13.6R (29) |
| 2026 H2   | +1.7R (7)   | +5.6R (9)   |

For reading only, with 0.2% slippage on every market fill instead of 0.05%: day 8 makes +85.3R and beats 989 of 1,000 control runs; day 14 makes +78.7R and beats 999. Its control also pays the higher slippage.

## Check 3

Not run. It waits for 100 closed day-8 shorts on Binance listings made after 2026-12-18, or for 2028-12-18. Because check 1 failed, its result can no longer confirm the idea, but it is still the cleanest test of whether the Binance result holds.
