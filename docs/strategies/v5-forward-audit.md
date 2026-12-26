# Pre-registered live tests

First committed in: commit `8f766d2`, 2026-12-18T11:57:18+08:00. Only trades opened after this time count.
Frozen models from: commit `dda64ce`, [the confidence score report](../research/v5/confidence-score.md).

These five tests were written down before any live trade with `inputs` existed. They run once, and nothing in this file may change after its first commit. No test is tuned, and none is added later.

## When they run

All of these must hold, and the tests run on the first day they do:

- At least 550 closed live trades that count (below).
- The date is 2027-12-18 or later.

## Which trades count

- Closed trades in `trades/{id}` that were opened after the time of this file's first commit, and that have `inputs` that are not null.
- Only coins of the daily list: `pick.kind` is `volatile` or `spike`, not `watched`.
- Only the settings of the backtest: the 15m time frame, a 4% stop loss, and an 8% take profit.
- R is the server's: a win is +1.97R and a loss -1.05R. Break-even is 34.8% won. Funding is left out.
- The same set of trades is used in all five tests.

## How the p-value is found

- Two-sided shuffle test on R per trade, for tests 1 to 4. The difference is the mean R per trade of group 1 minus that of group 2. The group labels are shuffled 10,000 times across the trades, with the random seed 20271218. p = (1 + the shuffles whose difference is at least as far from 0 as the real one) / 10,001.
- Five tests, so each needs p < 0.01.
- A trade without the value that a test needs is left out of that test only.

## The tests

1. **Distance from the 15m line.** `inputs.distanceFromHtfLinePct` above 3.811252 and up to 7.328907, against all other trades. Pass: the group makes at least +0.10R per trade more, p < 0.01, and the group won more than 34.8%.
2. **Shorts against longs.** Pass: shorts make at least +0.08R per trade more than longs, p < 0.01.
3. **Spike 1 against volatile 1 and 2 together.** Pass: volatile 1 and 2 make at least +0.08R per trade more than spike 1, p < 0.01. Other ranks are left out.
4. **The last 5 trades.** `inputs.last5Wins` of 3 or more, against fewer. Pass: at least +0.10R per trade more, p < 0.01.
5. **Confidence score.** Models A and B exactly as below, with no refit. Pass, for either model:
   - High makes more R per trade than Low.
   - Low won less than 34.8%.
   - Shuffling "won" across the live trades 1,000 times (seed 20271218), with the bands kept, gives a gap in R per trade between High and Low as big as the real one in under 1% of the shuffles.

A test that passes becomes a candidate rule. Each candidate then needs its own decision and its own new test. None goes live by itself.

## Models A and B, frozen

The live server saves some numbers as shares, and the replay used percent. Convert first:

| Input                           | Live field                                                                        | Use as       |
| ------------------------------- | --------------------------------------------------------------------------------- | ------------ |
| alt14, btc7                     | `inputs.alt14`, `inputs.btc7`                                                     | times 100    |
| last20WinRate, last50WinRate    | `inputs.last20WinRate`, `inputs.last50WinRate`                                    | times 100    |
| coinRange7d                     | `inputs.coinRange7d`                                                              | times 100    |
| macd1mStrength, macdHtfStrength | `inputs.macd1mStrength`, `inputs.macdHtfStrength`                                 | times 10,000 |
| everything else                 | the field of the same name, and `inputs.tradesTodayR` for "tradesTodayBefore (R)" | as it is     |

**Model A**, logistic regression:

- z = -0.456712 - 0.209754 × [tradesTodayBefore = 1] - 0.146528 × [tradesTodayBefore ≥ 2] - 0.054971 × s(alt14) + 0.019642 × s(last5R) + 0.033474 × s(btc7) - 0.006069 × s(coinTrades90d)
- s(x) = (x - mean) / sd, with a missing x replaced by the median first:

| Input         | Mean     | SD        | Median    |
| ------------- | -------- | --------- | --------- |
| alt14 (%)     | 1.197863 | 14.367432 | -1.266883 |
| last5R        | 0.156819 | 3.249133  | 0.79      |
| btc7 (%)      | 1.998528 | 5.918785  | 0.663249  |
| coinTrades90d | 1.19052  | 1.616681  | 1.0       |

- p = 1 / (1 + e^-z). Low: p up to 0.3503461654097179. High: p above 0.37831775587979344. Medium: between.

**Model B**, +1 point for each condition met. A missing value meets no condition.

| Condition                                                   |
| ----------------------------------------------------------- |
| distanceFromHtfLinePct above 3.811252, up to 7.328907       |
| coinVolRatio above 3.878288, up to 7.249754                 |
| last20WinRate (%) above 30, up to 35                        |
| macdHtfStrength (× 10,000) above 26.412924, up to 66.213204 |
| last50WinRate (%) above 36, up to 42                        |
| coinTrades90d 2 or more                                     |
| tradesTodayBefore 0                                         |
| last5R above 0.79                                           |
| last5Wins 3 or more                                         |
| macd1mStrength (× 10,000) up to 6.284528                    |
| tradesTodayBefore (R) above -1.05, up to 0                  |
| coinRange7d (%) above 12.84759                              |

Low is 0 to 3 points, Medium 4, and High 5 or more.
