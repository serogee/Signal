# Pre-registered checks: short new listings

Start time: the time of this file's first commit in git. Nothing in this file may change after that commit. No setting is tuned, and no check is added later.

The [five ideas report](research/five-ideas.md) found that shorting new listings on day 8 or day 14 beat shorts on random older coins in at least 98.8% of runs, but that the day-3 neighbour did not. Three checks follow. Checks 1 and 3 use data that played no part in choosing these settings. Check 2 runs the same Binance data again with exact fills. Each check runs once, with the settings below.

## The rules being checked

These are the rules of idea 4 in the five ideas report, unchanged:

- **Coins:** USDT perpetuals first listed in the period of the check. Listing day is the coin's first day of trading, and it is day 1.
- **Volume:** at least $20M of volume on the day before entry.
- **Entry:** short at market at the open of the entry day. There are two settings: **day 8** and **day 14**.
- **Exit:** stop 20% above the entry open, target 40% below it, a limit that fills only when price trades through. Otherwise close at market at the open 30 days after entry. A coin that stops trading is closed at its last price.
- **R:** 1R is 20% plus the costs of entry and stop. Funding is included in every number.
- **Inside a candle, the bad event comes first:** if one candle reaches both the stop and the target, the stop counts.

## The control

The same control as in the report, for every check and both settings:

- For each short, on the same entry day, short a coin listed more than 365 days before, picked at random from those with over $20M of volume the day before, with the same stop, target, time limit and costs.
- Repeat 1,000 times, with the random seed 20271219. The check compares the total R of the listing shorts with the total R of each control run, on the same trades.
- A short with no coin to pick for its control is left out of both totals.

## Pass rule, the same for every check

A setting passes a check only if all of these hold:

- Total R above 0 in 2021-2023 and in 2024-2026. As in the report, a short counts in the era and half-year it closed, by UTC date. Check 3 has no eras: its total must be above 0.
- Above 0 in at least 2/3 of the half-years that have trades. Check 3 uses quarters instead.
- Better than the control in at least 950 of the 1,000 runs.
- At least 10 shorts in each era (check 3: at least 50 in all). With fewer, the result is "too few trades", which is not a pass.

The idea counts as confirmed only if **both day 8 and day 14 pass all three checks**. A confirmed idea becomes a candidate. It then needs its own decision before anything goes live.

## Check 1: Bybit's new listings

A different exchange, run on its own data only.

- **Data:** Bybit USDT linear perpetuals. 1m and daily candles and funding come from Bybit's API.
- **Coins:** crypto only. Bybit's stock, ETF, commodity and forex contracts are left out, and so are stablecoins (USDC, FDUSD, USD1 and any coin whose name starts with USD).
- **Listing day:** the UTC day of the contract's `launchTime`.
- **Period:** coins listed from 2021-01-01 to 2026-11-30, and entries before 2026-12-01.
- **Delisted coins are left out:** Bybit's API gives no candles for them. This is a known limit. The report must say how many of Bybit's delisted USDT perpetuals were first listed in the period.
- **The control** uses Bybit coins too, with a listing date from `launchTime`.
- **Costs:** Bybit's fees: taker 0.055% plus 0.05% slippage on entry, stop and the time exit, and maker 0.02% on the target.
- **Fills:** 1m candles.
- **For reading only:** many coins list on Binance and Bybit around the same time. The report also gives the result without the coins that were in the Binance test (same coin, entry within 7 days). This does not change the pass.

## Check 2: Binance, with exact fills

The same Binance shorts and control as in the report, but with exact fills.

- **Data:** the daily candles of the report. Every day on which one candle reaches both the stop and the target is checked again on Binance's 1m candles (data.binance.vision), for the listing shorts and the control alike. Inside a minute, the stop still counts first.
- **Everything else** is the report's: the coins, listing days, costs, funding and the period from January 2021 to November 2026.
- **For reading only:** the same run with slippage of 0.2% instead of 0.05% on every market fill. This does not change the pass.

## Check 3: new listings from now on

Binance listings that no test has seen.

- **Coins:** Binance USDT perpetuals first listed after the start time of this file. Only public data is needed (data.binance.vision), so nothing has to be recorded live.
- **Fills:** 1m candles, with Binance's costs as in the report.
- **When it runs:** on the first day that has at least 100 closed day-8 shorts, or on 2028-12-18 if that comes first. It runs once.
- **Quarters:** calendar quarters, UTC. Above 0 in at least 2/3 of the quarters that have trades.

## What the report must show, for each check and setting

- Shorts, win rate, total R, R per trade, and the wins and losses: their count, total and average.
- R per half-year (check 3: per quarter), and for 2021-2023 and 2024-2026.
- Deepest drop, worst month and longest time without a new high, from equity marked every day.
- Total funding.
- The control: its median, 5% and 95% points, and how many of the 1,000 runs the listing shorts beat.
- Pass or fail, and why.
