# Why do Bybit-only picks lose?

Report only. No live rule changed. It follows the [robustness checks](robustness-checks.md), where V5 on Bybit lost 37.9R. There, trades that only Bybit took lost 78.1R over 2,517 trades, and trades that only Binance took made +161.5R over 2,035. A trade counts as taken on both when the coin, side and entry minute match (1000PEPE and PEPE count as the same coin).

## Verdict

**Fail.** One rule was tried: a coin needs a range of at least 31.5% yesterday to be on the list. Bybit still lost in both eras: -22.0R in 2021-2023 and -19.5R in 2024-2026. Binance stayed above the +150R it had to keep, at +168.0R, but its 2021-2023 fell from +47.1R to +2.4R. As planned, no second rule was tried.

The picks Bybit alone took were calmer and much thinner than Binance's, but making Bybit's list pick only wild coins did not fix it. Bybit's losses are not explained by how calm its picks were.

## Step 1: the two groups

Each trade is described with its own exchange's numbers, on the day its coin was on the list.

| Measure (25% / median / 75%)               | Bybit-only                 | Binance-only               |
| ------------------------------------------ | -------------------------- | -------------------------- |
| Yesterday's range, % of close              | 14 / **23.7** / 44.6       | 18.4 / **28.6** / 55.6     |
| 24h change at list time, %                 | -10.2 / **1.06** / 10.7    | -17.2 / **0.645** / 11.6   |
| Yesterday's volume, $M                     | 33.3 / **58.8** / 127      | 81.9 / **206** / 457       |
| Volume rank on its exchange                | 7 / **13** / 24            | 10 / **22** / 47           |
| Days since listing (from Oct 2020 at most) | 69.8 / **213** / 426       | 107 / **299** / 599        |
| Last funding rate at entry, % per 8h       | -0.0188 / **0.005** / 0.01 | -0.0306 / **0.005** / 0.01 |

- **Range** is yesterday's high minus low, as a share of the close. It is the number V5 ranks the volatile picks by.
- **24h change** is yesterday's close against the day before.
- **Volume rank** counts all coins the list could use on that exchange, by yesterday's volume, from 1.
- **Days since listing** is counted from October 2020 at most, the start of the Binance data, so it is too low for coins listed before then.
- **Funding** is the last rate settled before the entry.

By place on the list:

| List place | Bybit-only trades | R      | R/trade | Binance-only trades | R      | R/trade |
| ---------- | ----------------- | ------ | ------- | ------------------- | ------ | ------- |
| volatile 1 | 807               | +11.7R | +0.014R | 749                 | +98.4R | +0.131R |
| volatile 2 | 874               | -67.9R | -0.078R | 681                 | +70.1R | +0.103R |
| volatile 3 | 384               | +0.7R  | +0.002R | 73                  | -4.2R  | -0.057R |
| spike 1    | 452               | -22.5R | -0.050R | 532                 | -2.9R  | -0.005R |

R per trade by quarter of each measure, lowest values in Q1:

| Measure                                    | Group        | Q1 R/trade | Q2     | Q3     | Q4     |
| ------------------------------------------ | ------------ | ---------- | ------ | ------ | ------ |
| Yesterday's range, % of close              | Bybit-only   | -0.015     | -0.049 | -0.029 | -0.031 |
| Yesterday's range, % of close              | Binance-only | +0.008     | +0.012 | +0.119 | +0.178 |
| 24h change at list time, %                 | Bybit-only   | -0.073     | +0.071 | -0.092 | -0.031 |
| 24h change at list time, %                 | Binance-only | +0.228     | +0.089 | -0.035 | +0.036 |
| Yesterday's volume, $M                     | Bybit-only   | -0.087     | -0.010 | +0.004 | -0.031 |
| Yesterday's volume, $M                     | Binance-only | +0.032     | +0.077 | +0.107 | +0.101 |
| Volume rank on its exchange                | Bybit-only   | -0.034     | +0.023 | -0.034 | -0.079 |
| Volume rank on its exchange                | Binance-only | +0.127     | +0.060 | +0.042 | +0.089 |
| Days since listing (from Oct 2020 at most) | Bybit-only   | +0.071     | -0.077 | -0.087 | -0.031 |
| Days since listing (from Oct 2020 at most) | Binance-only | +0.062     | +0.101 | -0.018 | +0.172 |
| Last funding rate at entry, % per 8h       | Bybit-only   | +0.067     | -0.029 | -0.082 | -0.077 |
| Last funding rate at entry, % per 8h       | Binance-only | +0.102     | +0.084 | +0.108 | +0.012 |

What stands out:

- Bybit-only picks were calmer (median range 23.7% against 28.6%) and thinner ($59M a day against $206M), and they were younger.
- Within Binance-only trades, R per trade rose with range: about +0.01R in the lower half and +0.12R to +0.18R in the upper half. Within Bybit-only trades, most quarters of every measure were below 0, and none rose steadily with the measure.
- By place, Bybit's second most volatile pick lost the most, -67.9R, while on Binance the first two picks made nearly all the profit.
- The median 24h change and funding were alike in both groups.

## Step 2: one rule, set from Binance only

**Rule:** a coin can be on the list only if yesterday's range was at least **31.5%**. It applies to every candidate, the volume spike too, like the $20M rule.

**Reason:** the biggest gap between the groups that also goes with results on Binance is range. Volume was not used: on Binance the thinnest quarter of traded coins did not do worse.

**Threshold:** the median range of all 2,436 Binance V5 trades, 2021-2026. No Bybit result was looked at to set it. On those Binance trades:

| Range yesterday | Trades | R/trade | 2021-2023 | 2024-2026 |
| --------------- | ------ | ------- | --------- | --------- |
| Under 19.3%     | 609    | +0.056R | +24.9R    | +9.1R     |
| 19.3% to 31.5%  | 609    | +0.031R | +16.2R    | +2.7R     |
| 31.5% to 61.2%  | 609    | +0.120R | +1.1R     | +72.2R    |
| Over 61.2%      | 609    | +0.135R | +5.0R     | +77.3R    |

This also showed that the rule would cost Binance most of its 2021-2023 result. That was known before the rule was applied, and it was applied anyway, as the task fixed one rule and one run.

## Step 3: the rule on both exchanges, once

Both lists were rebuilt with the rule and replayed with the same settings, costs and funding as before. Lists grew shorter: Binance had 3,293 list places instead of 6,480, with no coin at all on 734 days. Bybit had 2,631 instead of 6,435, with no coin on 1,017 days.

| Exchange | Rule   | Trades | Won   | Total   | R/trade | 2021-2023 | 2024-2026 | Half-years above 0 | Deepest drop | After funding |
| -------- | ------ | ------ | ----- | ------- | ------- | --------- | --------- | ------------------ | ------------ | ------------- |
| Binance  | before | 2436   | 37.6% | +208.5R | +0.086R | +47.1R    | +161.4R   | 10                 | 69.4R        | +199.4R       |
| Binance  | after  | 1442   | 38.6% | +168.0R | +0.117R | +2.4R     | +165.6R   | 8                  | 32.0R        | +154.9R       |
| Bybit    | before | 2918   | 34.4% | -37.9R  | -0.013R | -44.6R    | +6.8R     | 6                  | 94.9R        | -46.9R        |
| Bybit    | after  | 1380   | 33.8% | -41.5R  | -0.030R | -22.0R    | -19.5R    | 4                  | 92.4R        | -48.7R        |

| Half-year | Binance before | Binance after | Bybit before | Bybit after |
| --------- | -------------- | ------------- | ------------ | ----------- |
| 2021 H1   | -6.4R          | -11.3R        | +9.6R        | -2.1R       |
| 2021 H2   | +17.4R         | +4.3R         | -8.4R        | -6.5R       |
| 2022 H1   | -58.0R         | -14.6R        | -65.0R       | -10.4R      |
| 2022 H2   | +46.3R         | -1.0R         | +23.2R       | +1.3R       |
| 2023 H1   | +9.3R          | +10.9R        | +11.2R       | -0.7R       |
| 2023 H2   | +38.6R         | +14.1R        | -15.2R       | -3.6R       |
| 2024 H1   | +6.0R          | -4.2R         | -2.8R        | -16.4R      |
| 2024 H2   | +11.0R         | +14.2R        | +9.1R        | +8.6R       |
| 2025 H1   | +87.4R         | +70.6R        | +33.6R       | +45.8R      |
| 2025 H2   | +3.8R          | +1.3R         | +16.9R       | +20.5R      |
| 2026 H1   | +32.3R         | +44.8R        | -32.2R       | -55.5R      |
| 2026 H2   | +20.9R         | +38.9R        | -17.8R       | -22.5R      |

| Check            | Needed      | Result  | Pass |
| ---------------- | ----------- | ------- | ---- |
| Bybit, 2021-2023 | above 0     | -22.0R  | No   |
| Bybit, 2024-2026 | above 0     | -19.5R  | No   |
| Binance, total   | above +150R | +168.0R | Yes  |

On Binance, the rule cut the deepest drop from 69.4R to 32.0R and raised R per trade from +0.086R to +0.117R, but with 994 fewer trades and almost nothing left in 2021-2023. That is a result of looking at Binance's own trades to set the rule, so it is not evidence for using it.
