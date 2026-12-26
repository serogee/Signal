# Grid and DCA strategies, January 2021 to November 2026

Report only. Nothing goes live. Binance USDT-M perpetuals, 1m candles, delisted coins included, real funding in every number.

## Verdict

**Fail. None of the 15 counts as a pass.**

- Only D2 on V5's daily picks (S3) passed the fixed rule: +44.5% of capital, +13.2% in 2021-2023 and +31.4% in 2024-2026, up in 9 of 12 half-years, worst month -12.3%.
- But two of its four neighbours failed. With a 1% target it lost 3.7% in 2021-2023, and with a 2% target it was up in only 7 half-years. By the rule, a pass with failing neighbours does not count.
- Every grid lost money on BTC, ETH and SOL (S1) and on the top 20 (S2), in both eras. Grids win small amounts often, but each range exit takes back many weeks of them. The calm-market version (G2) did worse, not better.
- DCA that starts every day (D1) lost on every set. It wins about 97% of cycles, but one hard stop costs about 50 average wins.
- No combination can run on $35 at 1x. The smallest needs $198.

## Results

| Strategy | Set | Cycles | Capital (units) | Total   | 2021-2023 | 2024-2026 | Half-years up | Worst month | Deepest drop | Pass |
| -------- | --- | ------ | --------------- | ------- | --------- | --------- | ------------- | ----------- | ------------ | ---- |
| G1       | S1  | 927    | 3               | -72.8%  | -37.6%    | -35.2%    | 3 of 12       | -8.7%       | 88.3%        | No   |
| G1       | S2  | 6064   | 20              | -44.9%  | -20.3%    | -24.6%    | 3 of 12       | -8.8%       | 59.4%        | No   |
| G1       | S3  | 927    | 3               | +7.6%   | -0.4%     | +8.0%     | 7 of 12       | -37.9%      | 110.0%       | No   |
| G2       | S1  | 537    | 3               | -91.0%  | -40.1%    | -50.9%    | 1 of 12       | -7.9%       | 97.7%        | No   |
| G2       | S2  | 3501   | 20              | -78.7%  | -46.6%    | -32.1%    | 3 of 12       | -9.6%       | 85.9%        | No   |
| G2       | S3  | 537    | 3               | -88.4%  | -40.4%    | -48.0%    | 6 of 12       | -41.0%      | 127.3%       | No   |
| D1       | S1  | 3619   | 3               | -107.2% | -47.5%    | -59.7%    | 3 of 12       | -21.2%      | 122.8%       | No   |
| D1       | S2  | 35143  | 34              | -50.7%  | -22.3%    | -28.4%    | 3 of 12       | -7.8%       | 57.1%        | No   |
| D1       | S3  | 6455   | 10              | -15.5%  | -7.1%     | -8.3%     | 4 of 12       | -7.1%       | 34.0%        | No   |
| D2       | S1  | 239    | 3               | -18.4%  | -9.3%     | -9.1%     | 7 of 12       | -9.8%       | 31.0%        | No   |
| D2       | S2  | 8994   | 20              | +5.8%   | +3.1%     | +2.7%     | 6 of 12       | -3.6%       | 8.5%         | No   |
| D2       | S3  | 3779   | 4               | +44.5%  | +13.2%    | +31.4%    | 9 of 12       | -12.3%      | 25.3%        | Yes  |
| D3       | S1  | 57     | 3               | -20.3%  | -6.8%     | -13.5%    | 6 of 12       | -9.8%       | 20.4%        | No   |
| D3       | S2  | 4454   | 17              | +5.6%   | -2.1%     | +7.7%     | 7 of 12       | -2.7%       | 8.9%         | No   |
| D3       | S3  | 1956   | 4               | +11.9%  | -7.9%     | +19.9%    | 8 of 12       | -12.6%      | 38.0%        | No   |

"Pass" is the fixed rule alone. D2 on S3 still does not count, because 2 of its 4 neighbours fail (below). A deepest drop above 100% means the fall from the high point was larger than the capital itself.

Capital is in units of one full grid or one full DCA cycle (all its orders filled). Results are in % of that capital, after fees, slippage and funding.

## Cycles

A cycle is one grid run (up to 7 days) or one DCA cycle.

| Strategy | Set | Won   | Average win | Average loss | Worst cycle | Worst ÷ average win | Stops or range exits | Their total | Longest without a new high | Worst 12 months | Capital in use | Funding |
| -------- | --- | ----- | ----------- | ------------ | ----------- | ------------------- | -------------------- | ----------- | -------------------------- | --------------- | -------------- | ------- |
| G1       | S1  | 51.9% | +0.509%     | -0.712%      | -5.2%       | 10                  | 412                  | -261.8%     | 2143 days                  | -29.6%          | 17%            | +3.2%   |
| G1       | S2  | 51.1% | +0.120%     | -0.140%      | -4.3%       | 36                  | 3073                 | -315.8%     | 2077 days                  | -21.5%          | 14%            | +7.2%   |
| G1       | S3  | 52.0% | +1.075%     | -1.147%      | -28.8%      | 27                  | 490                  | -374.0%     | 1854 days                  | -62.7%          | 12%            | -0.8%   |
| G2       | S1  | 47.9% | +0.463%     | -0.750%      | -4.4%       | 9                   | 246                  | -174.2%     | 2143 days                  | -35.3%          | 11%            | +1.5%   |
| G2       | S2  | 48.8% | +0.112%     | -0.151%      | -4.3%       | 39                  | 1827                 | -213.8%     | 2002 days                  | -28.8%          | 8%             | +3.1%   |
| G2       | S3  | 48.2% | +1.014%     | -1.263%      | -28.8%      | 28                  | 294                  | -279.1%     | 1854 days                  | -70.1%          | 7%             | -2.3%   |
| D1       | S1  | 97.4% | +0.104%     | -5.059%      | -5.2%       | 50                  | 94                   | -475.5%     | 2150 days                  | -63.7%          | 29%            | -7.1%   |
| D1       | S2  | 97.6% | +0.009%     | -0.441%      | -0.5%       | 56                  | 846                  | -374.0%     | 2029 days                  | -30.6%          | 12%            | +2.8%   |
| D1       | S3  | 97.6% | +0.035%     | -1.496%      | -1.7%       | 49                  | 156                  | -233.3%     | 1702 days                  | -15.4%          | 5%             | +5.0%   |
| D2       | S1  | 96.2% | +0.115%     | -4.991%      | -5.1%       | 44                  | 9                    | -44.9%      | 1483 days                  | -18.3%          | 1%             | +1.1%   |
| D2       | S2  | 98.0% | +0.016%     | -0.756%      | -0.9%       | 58                  | 182                  | -137.6%     | 1494 days                  | -7.5%           | 1%             | +0.7%   |
| D2       | S3  | 98.1% | +0.083%     | -3.769%      | -4.7%       | 56                  | 70                   | -263.8%     | 906 days                   | -21.0%          | 1%             | +1.7%   |
| D3       | S1  | 91.2% | +0.084%     | -4.940%      | -5.1%       | 60                  | 5                    | -24.7%      | 2074 days                  | -9.7%           | 1%             | +0.5%   |
| D3       | S2  | 98.1% | +0.019%     | -0.891%      | -1.1%       | 59                  | 86                   | -76.6%      | 1262 days                  | -8.3%           | 1%             | +0.3%   |
| D3       | S3  | 98.0% | +0.083%     | -3.777%      | -4.7%       | 56                  | 39                   | -147.3%     | 1369 days                  | -25.9%          | 1%             | +0.7%   |

"Worst ÷ average win" is the worst cycle as a number of average winning cycles. "Capital in use" is the average value of filled positions as a share of capital. Funding is what was received (+) or paid (-).

## Half-years

In % of capital, by the time each cycle closed.

| Strategy | Set | 2021 H1 | 2021 H2 | 2022 H1 | 2022 H2 | 2023 H1 | 2023 H2 | 2024 H1 | 2024 H2 | 2025 H1 | 2025 H2 | 2026 H1 | 2026 H2 |
| -------- | --- | ------- | ------- | ------- | ------- | ------- | ------- | ------- | ------- | ------- | ------- | ------- | ------- |
| G1       | S1  | -14.5   | -4.4    | +0.0    | -0.7    | -11.5   | -6.6    | -8.3    | -13.9   | -6.8    | -9.9    | +2.5    | +1.2    |
| G1       | S2  | -5.2    | -1.4    | -4.3    | -2.7    | -7.7    | +1.1    | +1.2    | -12.5   | -7.0    | -6.8    | -1.7    | +2.2    |
| G1       | S3  | +35.1   | +8.2    | -24.4   | -8.5    | -17.4   | +6.5    | +13.7   | +1.2    | -17.1   | -33.4   | +24.3   | +19.2   |
| G2       | S1  | -7.0    | -12.5   | -3.8    | -4.0    | -8.3    | -4.5    | -10.7   | -17.2   | -12.1   | -10.2   | +1.2    | -1.8    |
| G2       | S2  | -5.2    | -10.5   | -11.2   | -7.4    | -11.8   | -0.5    | +0.4    | -15.0   | -7.4    | -11.0   | +0.7    | +0.3    |
| G2       | S3  | +2.1    | +1.0    | -23.7   | -9.6    | -18.1   | +7.9    | +8.0    | -11.5   | -10.3   | -55.2   | +11.5   | +9.6    |
| D1       | S1  | -19.4   | -18.9   | -14.5   | -7.2    | +4.7    | +7.8    | +5.5    | -9.1    | -28.7   | -16.8   | -8.9    | -1.7    |
| D1       | S2  | -3.4    | -3.3    | -6.5    | -3.5    | -11.9   | +6.4    | +1.7    | -10.7   | -9.6    | -1.4    | -9.2    | +0.7    |
| D1       | S3  | +2.2    | +0.0    | -5.9    | -4.3    | -6.5    | +7.4    | -2.8    | -8.4    | -0.1    | -2.9    | -0.6    | +6.4    |
| D2       | S1  | +4.3    | +3.7    | +2.6    | -2.1    | -9.3    | -8.6    | +1.0    | -9.2    | +1.6    | +0.6    | +1.5    | -4.6    |
| D2       | S2  | -0.8    | +5.0    | +2.9    | +0.5    | -3.3    | -1.2    | +4.0    | -1.2    | +2.1    | -2.7    | -0.9    | +1.4    |
| D2       | S3  | -3.7    | +15.4   | +3.7    | +5.1    | -8.6    | +1.1    | +10.3   | -13.5   | +10.0   | +14.3   | +6.0    | +4.3    |
| D3       | S1  | -4.5    | +0.8    | +0.8    | +0.6    | -4.4    | +0.0    | +0.3    | -9.8    | +0.7    | +0.0    | +0.1    | -4.8    |
| D3       | S2  | +0.0    | +0.4    | +4.9    | +0.8    | -4.5    | -3.7    | +5.2    | -0.1    | +1.6    | -0.7    | -1.0    | +2.6    |
| D3       | S3  | -4.8    | +2.7    | +12.1   | +3.3    | -12.4   | -8.8    | +4.1    | -10.4   | +1.5    | +14.3   | +3.4    | +7.0    |

## Neighbouring settings

Each cell is pass or fail by the same rule, and the total. Grid neighbours change the levels (10 or 20) or the range exit (3% or 8%). DCA neighbours change the target (1% or 2%) or the hard stop (10% or 20%).

| Strategy | Set | Fixed settings | Levels 10 or target 1% | Levels 20 or target 2% | Exit 3% or stop 10% | Exit 8% or stop 20% |
| -------- | --- | -------------- | ---------------------- | ---------------------- | ------------------- | ------------------- |
| G1       | S1  | fail           | fail, -49.4%           | fail, -73.5%           | fail, -85.7%        | fail, -66.1%        |
| G1       | S2  | fail           | fail, -35.3%           | fail, -47.4%           | fail, -49.4%        | fail, -53.9%        |
| G1       | S3  | fail           | fail, +22.0%           | fail, +3.8%            | fail, +46.0%        | fail, -17.9%        |
| G2       | S1  | fail           | fail, -79.8%           | fail, -95.0%           | fail, -88.4%        | fail, -85.7%        |
| G2       | S2  | fail           | fail, -73.8%           | fail, -82.4%           | fail, -74.3%        | fail, -98.0%        |
| G2       | S3  | fail           | fail, -91.2%           | fail, -87.5%           | fail, -55.7%        | fail, -126.7%       |
| D1       | S1  | fail           | fail, -72.2%           | fail, -116.9%          | fail, -120.5%       | fail, -35.8%        |
| D1       | S2  | fail           | fail, -46.4%           | fail, -71.3%           | fail, -54.1%        | fail, -42.3%        |
| D1       | S3  | fail           | fail, -31.5%           | fail, -12.1%           | fail, -12.3%        | fail, -27.3%        |
| D2       | S1  | fail           | fail, -1.3%            | fail, -14.3%           | fail, -18.8%        | fail, -25.9%        |
| D2       | S2  | fail           | fail, -5.6%            | fail, +21.8%           | pass, +4.7%         | fail, +8.5%         |
| D2       | S3  | pass           | fail, +3.0%            | fail, +81.1%           | pass, +53.6%        | pass, +47.4%        |
| D3       | S1  | fail           | fail, -2.3%            | fail, -17.1%           | fail, -12.3%        | fail, -21.3%        |
| D3       | S2  | fail           | fail, +0.5%            | fail, +8.3%            | fail, +5.9%         | fail, +7.9%         |
| D3       | S3  | fail           | fail, -5.8%            | fail, +11.3%           | fail, +38.9%        | fail, +22.2%        |

## Account size

Every order must be at least $5. A grid of 15 levels needs $75 per coin, and a DCA cycle needs $65.94 (13.1875 × $5). The smallest account is that times the most grids or cycles that were open at once.

| Strategy | Set | Smallest account | $35 at 1x | Leverage for $35 | Move that liquidates |
| -------- | --- | ---------------- | --------- | ---------------- | -------------------- |
| G1       | S1  | $225             | No        | 7x               | about 14.3%          |
| G1       | S2  | $1,500           | No        | 43x              | about 2.3%           |
| G1       | S3  | $225             | No        | 7x               | about 14.3%          |
| G2       | S1  | $225             | No        | 7x               | about 14.3%          |
| G2       | S2  | $1,500           | No        | 43x              | about 2.3%           |
| G2       | S3  | $225             | No        | 7x               | about 14.3%          |
| D1       | S1  | $198             | No        | 6x               | about 16.7%          |
| D1       | S2  | $2,242           | No        | 65x              | about 1.5%           |
| D1       | S3  | $659             | No        | 19x              | about 5.3%           |
| D2       | S1  | $198             | No        | 6x               | about 16.7%          |
| D2       | S2  | $1,319           | No        | 38x              | about 2.6%           |
| D2       | S3  | $264             | No        | 8x               | about 12.5%          |
| D3       | S1  | $198             | No        | 6x               | about 16.7%          |
| D3       | S2  | $1,121           | No        | 33x              | about 3.0%           |
| D3       | S3  | $264             | No        | 8x               | about 12.5%          |

Leverage is the smallest that lets $35 carry the smallest account. The move that liquidates is roughly 100% ÷ leverage against all filled positions at once, a little less after maintenance margin. Even at the smallest leverage, the S2 sets would be wiped out by a 1.5% to 3% move.

## How it was done

- **Data.** Binance USDT-M 1m candles and monthly funding files from data.binance.vision, January 2021 to November 2026. S2 drew on 623 different coins over the period, delisted ones included.
- **Coin sets.** S1 is BTC, ETH and SOL. S2 is the top 20 by yesterday's quote volume, without USDC, FDUSD and BTCDOM, as the server leaves them out. S3 is V5's daily 2+1 list. A set is read on the day a grid or cycle starts. A cycle keeps running after its coin leaves the set.
- **Costs.** Maker 0.02% on limit fills. Taker 0.05% plus 0.05% slippage on market orders, stops and range exits.
- **Fills.** A limit fills only if the price trades through it. In each 1m candle the bad move comes first. An order placed after a fill cannot fill in the same candle.
- **Capital** is the most full grids or cycles that were open at the same moment. This is only known afterwards, so a live account would have to hold more to be safe.
- **Grid.** Starts every 7 days from 1 January 2021, 00:00 UTC. The range is the low and high of the 7 daily candles before. Levels are spaced evenly in %, with equal order sizes. Each level below the first price buys and sells one level up. Each level above it shorts and covers one level down. The orders repeat. Long and short orders are kept apart, as in Binance's hedge mode. A 1m close beyond the range by the exit % closes everything at that close. After a range exit the coin waits for the next 7-day start. G2 starts only when BTC's 7-day change is between -5% and +5%.
- **DCA.** The base order buys at market at 00:00 UTC. Adds are limits at -2%, -4%, -6% and -8% from that price, each 1.5 times the one before. The target is a limit at +1.5% from the average entry. It is not taken in the candle of the entry or of an add, because the price would have had to fall and rise again within the minute. The hard stop closes everything at market when the price loss of the open position reaches 15% of the full cycle. A new cycle can start at the next 00:00 UTC after one closes. Shorts mirror all of this.
- **D2 and D3** start a long when yesterday's daily candle fell 10% or more (close against open), and a short when it rose 10% or more, checked at 00:00 UTC. D3 adds V5's market filters as the server reads them: BTC down more than 5% in 7 days blocks both sides, altcoins up 10% or more in 14 days block shorts, altcoins down 10% or more block longs, and BTC up more than 15% in 30 days blocks longs.
- **Delisted coins.** After a delisting, Binance's files keep flat candles with no volume. Positions were settled at the delisting, so a cycle closes at the last traded price on the first day with no volume.
- **Checks.** Four grid runs (three range exits, among them the worst one below, and one that ran its 7 days) and three DCA cycles (two longs and a short, with all four adds, ending at a target or a stop) were recomputed with a separate script. They matched exactly, except the 7-day run, which differed by 0.00002 units because the replay closes at the next minute's open.

## Notes

- **The worst grid** was SOMI from 5 September 2025. Its 7-day range was 0.38 to 1.73, and the price started at 0.52, near the bottom. In the next two days it ran to 1.65, so nearly every short level filled before the range exit. That grid lost 86% of its own value, 28.8% of the S3 capital. V5 picks the most volatile coins, so their 7-day ranges can be this wide, and a grid that starts near one edge has most of its orders on the wrong side.
- **DCA's win rate is not an edge.** Every DCA row won 91% to 98% of its cycles, and every one has a worst cycle of 44 to 60 average wins. So a few stops decide the result.
