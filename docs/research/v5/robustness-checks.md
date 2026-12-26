# V5 robustness checks, January 2021 to November 2026

Report only. No live rule changed. The baseline is the current V5, as in the [confidence score report](confidence-score.md): the 2+1 list, both altcoin filters, the BTC 7-day -5% block, the BTC 30-day +15% block on longs only, 4% stop and 8% target, 15m, and the server replay.

| Part | Question                                                                        | Verdict  |
| ---- | ------------------------------------------------------------------------------- | -------- |
| 1    | Does V5 make money on Bybit, with Bybit's own lists and data?                   | **Fail** |
| 2    | Does halving the risk after a 20R drop make drops smaller without costing much? | **Fail** |

The live tests for later are written down separately, in [v5-forward-audit.md](../../strategies/v5-forward-audit.md).

## Part 1: V5 on Bybit

### Verdict

**Fail.** On Bybit, V5 lost 37.9R over 2,918 trades, -0.013R a trade. It lost 44.6R in 2021-2023, made only 6.8R in 2024-2026, and was up in 6 of 12 half-years. It fails three of the four checks.

The replay itself is not the cause. When both exchanges took the same trade (same coin, side and entry minute, 401 times), the win or loss matched 98.5% of the time. The difference is in which coins the list picks. Bybit had about a third as many coins over $20M a day as Binance (39 against 116), so its three most volatile coins were often different coins. The trades only Bybit took lost 78.1R, while those only Binance took made 161.5R.

This test cannot say why. It may be that V5 needs Binance's wider market to pick from, or that part of Binance's result comes from which coins happened to be picked. Either way, the result did not carry over to a second exchange.

Delisted Bybit coins are left out (see below). On Binance, leaving its delisted coins out changed the total by about 10R, while Bybit would need about 125R more to pass.

### Data

- **Exchange.** Bybit USDT perpetuals. OKX was not needed. Bybit's daily list had its 3 coins on every day but 34, all in January to March 2021.
- **Coins.** Bybit lists 847 live USDT perpetuals. 342 of them were left out, as the server leaves them out on Binance: stock, ETF, commodity and forex contracts, which Binance does not list as ordinary perpetuals, and stablecoins (USDC, FDUSD and BTCDOM by the server's own rule, and USD1). That left 505 coins, and 455 of them were on the list at least once.
- **Delisted coins: 331 found, none used.** Bybit's API gives no candles for them. Their only history is a file of every trade, one per coin-day, 186,677 files in all. A first check on 1,500 live coin-days showed that every $20M day had a file of at least 600 KB. But 77% of the delisted coin-days were over even 300 KB, so about 370 GB would still have had to be downloaded. They were left out, and the effect of leaving them out was measured on Binance instead (below).
- **Candles and funding.** 1m candles and funding came from Bybit's API: 29,717 coin-days of 1m candles, and funding for every coin on the list. Daily candles came from Bybit for all 847 coins.
- **Missing data.** No month had missing data. None of the 29,717 days missed more than an hour of candles.
- **Filters.** Bybit's own BTCUSDT and the same eight altcoins as the server: ETH, SOL, XRP, DOGE, BNB, ADA, LINK and AVAX. Bybit listed only ETH of the eight until late March 2021, so the altcoin number used ETH alone for the first 88 days. The longs block used Bybit's BTC 30-day change.

### Lists

The daily 2+1 list was made from Bybit's daily candles with the server's own rules: 8 whole days of history, at least $20M of volume yesterday, the top volume spike, then the most volatile coins.

| Year | Coins over $20M a day, Bybit | Binance |
| ---- | ---------------------------- | ------- |
| 2021 | 9.5                          | 100.3   |
| 2022 | 19.5                         | 96.5    |
| 2023 | 31.0                         | 105.9   |
| 2024 | 66.2                         | 150.1   |
| 2025 | 68.9                         | 150.0   |
| 2026 | 40.3                         | 93.1    |
| All  | 39.2                         | 116.3   |

Bybit's list shared at least one coin with Binance's on 1,503 of 2,160 days (70%). Coins like 1000PEPE and PEPE were counted as the same coin.

### Costs

Bybit's fees: 0.055% to take and 0.02% to make. As on Binance, the entry and the stop pay the taker fee plus 0.05% slippage, and the target pays the maker fee.

- A loss is **-1.0525R** (Binance: -1.05R).
- A win is **+1.9688R** (Binance: +1.97R).
- Break-even is 34.84% won (Binance: 34.8%).

### Results

| Exchange               | Trades | Won   | Total   | R/trade | Deepest drop | Longest losing streak | After funding |
| ---------------------- | ------ | ----- | ------- | ------- | ------------ | --------------------- | ------------- |
| Bybit                  | 2918   | 34.4% | -37.9R  | -0.013R | 94.9R        | 16                    | -46.9R        |
| Binance (the baseline) | 2436   | 37.6% | +208.5R | +0.086R | 69.4R        | 15                    | +199.4R       |

| Era       | Bybit trades | Bybit total | Binance trades | Binance total |
| --------- | ------------ | ----------- | -------------- | ------------- |
| 2021-2023 | 1271         | -44.6R      | 910            | +47.1R        |
| 2024-2026 | 1647         | +6.8R       | 1526           | +161.4R       |

| Half-year | Bybit trades | Bybit R | Binance trades | Binance R |
| --------- | ------------ | ------- | -------------- | --------- |
| 2021 H1   | 143          | +9.6R   | 78             | -6.4R     |
| 2021 H2   | 186          | -8.4R   | 87             | +17.4R    |
| 2022 H1   | 211          | -65.0R  | 153            | -58.0R    |
| 2022 H2   | 242          | +23.2R  | 209            | +46.3R    |
| 2023 H1   | 242          | +11.2R  | 181            | +9.3R     |
| 2023 H2   | 247          | -15.2R  | 202            | +38.6R    |
| 2024 H1   | 195          | -2.8R   | 187            | +6.0R     |
| 2024 H2   | 198          | +9.1R   | 188            | +11.0R    |
| 2025 H1   | 281          | +33.6R  | 282            | +87.4R    |
| 2025 H2   | 271          | +16.9R  | 238            | +3.8R     |
| 2026 H1   | 355          | -32.2R  | 323            | +32.3R    |
| 2026 H2   | 347          | -17.8R  | 308            | +20.9R    |

Monthly R on Bybit had a correlation of 0.54 with Binance's, over 71 months. The months often went the same way, but Bybit's were lower.

### Pass rule

| Check              | Needed           | Bybit   | Pass |
| ------------------ | ---------------- | ------- | ---- |
| Total, 2021-2023   | above 0          | -44.6R  | No   |
| Total, 2024-2026   | above 0          | +6.8R   | Yes  |
| R per trade        | at least +0.03R  | -0.013R | No   |
| Half-years above 0 | at least 7 of 12 | 6       | No   |

### Where the difference comes from

| Trades                                    | Count | Won   | Total   |
| ----------------------------------------- | ----- | ----- | ------- |
| Taken on both exchanges, Bybit's result   | 401   |       | +40.2R  |
| Taken on both exchanges, Binance's result | 401   |       | +47.0R  |
| Only on Bybit                             | 2517  | 33.8% | -78.1R  |
| Only on Binance                           | 2035  | 37.4% | +161.5R |

On the 401 shared trades, the win or loss matched 395 times. Bybit made 6.8R less on them, from slightly higher fees and the 6 that differed.

### Delisted coins, checked on Binance

Binance's data has its delisted coins, so V5 was run again on Binance without the 29 coins that are delisted now. The lists were rebuilt without them, and 300 of 2,160 days changed.

| Binance                            | Trades | Won   | Total   | R/trade | Deepest drop | 2021-2023 | 2024-2026 | Half-years above 0 |
| ---------------------------------- | ------ | ----- | ------- | ------- | ------------ | --------- | --------- | ------------------ |
| With delisted coins (the baseline) | 2436   | 37.6% | +208.5R | +0.086R | 69.4R        | +47.1R    | +161.4R   | 10                 |
| Without them                       | 2448   | 37.5% | +198.9R | +0.081R | 74.6R        | +47.4R    | +151.5R   | 10                 |

On Binance, the delisted coins added about 10R. Bybit has many more of them (331 against 505 live crypto coins), so their effect there could be larger. To pass, though, Bybit would need about 125R more in total and 45R more in 2021-2023.

## Part 2: Smaller risk after a drop

### Verdict

**Fail.** Halving the risk after a 20R drop made the deepest drop 34% smaller in 2021-2023, but only 18% smaller in 2024-2026, where the rule needs 25%. It also cut the total by 46% and 36%, where the rule allows 15%. The drops of V5 come in long runs, so half risk stays on for most of the slow climb back and misses much of the recovery: 1,162 of about 2,160 days were at half risk. None of the variants for reading did better on both counts.

### How it was done

- The 2,436 baseline trades of the confidence score report, in time order, with trades open at the same time as now.
- The risk of a trade is set when it opens, from the balance of the closed trades at that moment. It changes nothing else about the trade.
- A drop is measured from the highest closed balance. Half risk starts once a drop of 20R is reached. Full risk comes back once the balance is at its old high again.
- All numbers are in R at full risk, without funding unless a column says so. 2021-2023 and 2024-2026 are separate runs, each starting at 0 and at full risk.
- Longest without a new high is the most days between two highs of the closed balance. Worst 12 months is the lowest change over any 365 days, measured at every close.

#### Jan 2021 - Nov 2026

| Rule                                                     | Total   | Deepest drop                | Longest without a new high | Worst 12 months | Days at reduced risk | Total with funding |
| -------------------------------------------------------- | ------- | --------------------------- | -------------------------- | --------------- | -------------------- | ------------------ |
| Baseline, 1R always                                      | +208.5R | 69.4R                       | 450 days                   | -44.4R          | 0                    | +199.4R            |
| Main: 0.5R from a 20R drop                               | +129.4R | 45.8R                       | 699 days                   | -24.6R          | 1162                 | +121.9R            |
| 0.5R from 15R (reading only)                             | +114.3R | 40.9R                       | 615 days                   | -28.4R          | 1364                 | +105.4R            |
| 0.5R from 25R (reading only)                             | +127.7R | 47.9R                       | 705 days                   | -26.7R          | 960                  | +118.2R            |
| 0.5R from 20R, 0.25R from 40R (reading only)             | +70.5R  | 42.7R                       | 1182 days                  | -25.3R          | 1531                 | +62.5R             |
| 1% of the balance, compounding, from 100R (reading only) | +512.6R | 117.9R (51% of the balance) | 606 days                   | -37.4R          | -                    | +468.9R            |

#### 2021-2023

| Rule                                                     | Total  | Deepest drop               | Longest without a new high | Worst 12 months | Days at reduced risk | Total with funding |
| -------------------------------------------------------- | ------ | -------------------------- | -------------------------- | --------------- | -------------------- | ------------------ |
| Baseline, 1R always                                      | +47.1R | 69.4R                      | 450 days                   | -44.4R          | 0                    | +46.4R             |
| Main: 0.5R from a 20R drop                               | +25.3R | 45.8R                      | 699 days                   | -24.6R          | 651                  | +24.3R             |
| 0.5R from 15R (reading only)                             | +17.4R | 40.9R                      | 615 days                   | -28.4R          | 775                  | +16.4R             |
| 0.5R from 25R (reading only)                             | +18.5R | 47.9R                      | 705 days                   | -26.7R          | 656                  | +17.5R             |
| 0.5R from 20R, 0.25R from 40R (reading only)             | +1.0R  | 42.7R                      | 734 days                   | -25.3R          | 686                  | -0.1R              |
| 1% of the balance, compounding, from 100R (reading only) | +43.9R | 60.7R (51% of the balance) | 606 days                   | -37.4R          | -                    | +42.8R             |

#### 2024-2026

| Rule                                                     | Total   | Deepest drop               | Longest without a new high | Worst 12 months | Days at reduced risk | Total with funding |
| -------------------------------------------------------- | ------- | -------------------------- | -------------------------- | --------------- | -------------------- | ------------------ |
| Baseline, 1R always                                      | +161.4R | 32.1R                      | 152 days                   | +19.1R          | 0                    | +153.0R            |
| Main: 0.5R from a 20R drop                               | +104.0R | 26.5R                      | 256 days                   | +8.4R           | 511                  | +97.7R             |
| 0.5R from 15R (reading only)                             | +96.8R  | 23.7R                      | 230 days                   | +0.5R           | 589                  | +88.9R             |
| 0.5R from 25R (reading only)                             | +109.2R | 28.8R                      | 239 days                   | +6.7R           | 304                  | +100.7R            |
| 0.5R from 20R, 0.25R from 40R (reading only)             | +104.0R | 26.5R                      | 256 days                   | +8.4R           | 511                  | +97.7R             |
| 1% of the balance, compounding, from 100R (reading only) | +325.7R | 81.9R (28% of the balance) | 153 days                   | +16.1R          | -                    | +296.1R            |

#### Pass rule for the main rule

| Period    | Baseline drop | Main drop | Smaller by | Baseline total | Main total | Lower by | Pass |
| --------- | ------------- | --------- | ---------- | -------------- | ---------- | -------- | ---- |
| 2021-2023 | 69.4R         | 45.8R     | 34%        | +47.1R         | +25.3R     | 46%      | No   |
| 2024-2026 | 32.1R         | 26.5R     | 18%        | +161.4R        | +104.0R    | 36%      | No   |

### Dollars

From $35, with $0.40 a trade at full risk ($0.20 at half risk, Binance's minimum for a $5 position at a 4% stop), with funding, January 2021 to November 2026:

| Sizing       | Lowest balance        | End balance | Under $15                       |
| ------------ | --------------------- | ----------- | ------------------------------- |
| $0.40 always | $14.53, on 2022-06-28 | $114.77     | 2022-06-28 to 2022-06-29, twice |
| Main rule    | $23.98, on 2022-06-28 | $83.77      | Never                           |

Starting in January 2024 instead, neither went under $15. The lowest was $32.48 on 2024-01-15, and the end balances were $96.21 and $74.06.

The 0.25R step would be $0.10, under the minimum of $0.20, so it cannot be traded at $0.40 a trade. Risking 1% of $35 is $0.35, and under $20 of balance it would also fall under the minimum.

### For reading only

- **Other drop limits.** 15R and 25R behaved like 20R. Each cut both the drop and the total, and none kept the total within 15%.
- **A second step to 0.25R at 40R** changed nothing after 2024, because no drop reached 40R. In 2021-2023 it left almost nothing: +1.0R against +47.1R.
- **1% of the balance, compounding** from 100R made the most, +512.6R. Its deepest drop was 117.9R, and its deepest as a share of the balance was 51%. It grows the bets after the good times and so also the drops. It is a different goal from this test, which was fewer deep drops.

## A note on dates

While making this report, a date helper used by the earlier replay scripts turned out to read dates in local time (UTC+8), so dates meant as 00:00 UTC fell at 16:00 UTC the day before. This report uses the corrected helper.

- **Splits by era.** One trade moved: a -1.05R loss opened on 31 December 2023 after 16:00 UTC, which had been counted in 2024-2026. That is why 2021-2023 is +47.1R here, and +48.2R in results given before this report. The hold-out split of the confidence score report moved no trades.
- **The end date.** It also cut one trade off the baseline: a -1.05R loss opened at 20:50 UTC on 30 November 2026. This report first said the end date moved no trades, which was wrong. With it, Binance's baseline is 2,437 trades and +207.5R, with +160.3R in 2024-2026. The tables above still show 2,436 trades and +208.5R; the conclusions do not change.
- **The confidence score report needs a re-run.** Its tradesTodayBefore counted trades closed since 16:00 UTC the day before, not since 00:00 UTC as the report says and as the live server records it. For 550 of the 2,436 trades this changes the group (0, 1, or 2 or more), and both models use this input. Its 2021-23 and 2024-26 columns, and the split of its building period, also had one trade in the wrong part. Until it is re-run, its numbers and the frozen models in [v5-forward-audit.md](../../strategies/v5-forward-audit.md) are built on a slightly different input than the live trades record.
