# Century of Evidence on Trend-Following (Hurst–Ooi–Pedersen TSMOM) on Binance

> **Date:** `2026-12-28`
> **Reference Strategy:** Hurst, Ooi, & Pedersen (2017), _"A Century of Evidence on Trend-Following Investing"_ (`1m / 3m / 12m` equal-weighted trailing excess-return signs, `60d` inverse-vol per-market weights scaled via `120d` empirical portfolio vol to `10%` annualized ex-ante vol target, monthly rebalance).
> **Datasets:** (1) Primary survivorship-bias-free Binance USDT-M Perpetuals (`681` COIN perps incl. `SETTLING`/`DELISTED` + real settled funding, extended back to `2019-09` via public Binance REST -> `2020-09 .. 2026-12-20`, `6.3` yrs); (2) Local-only Perps (`2022-11 .. 2026-12-20`, `4.1` yrs); (3) `24` Binance Spot Majors (`2018-08 .. 2026-12-21`, `8.3` yrs).
> **Status:** **Rejected for broad Binance altcoins** (works cleanly on `BTC` / `BTC+ETH` and retains crisis alpha, but degrades sharply across multi-alt portfolios due to V-shaped short squeezes, lack of cross-asset diversification, and perp funding carry).

---

## Executive Verdict

1. **`BTC`-only (`+9.75%` CAGR, Sharpe `+0.93`, MaxDD `-15.38%`) and `BTC+ETH` (`+6.72%`, Sharpe `+0.66`) hold up cleanly** and deliver strong crisis alpha during major crypto crashes (`2022-06`, `2026-06`, `2026-11`, `2026-12`).
2. **Broad Binance altcoin TSMOM breaks down:** Expanding to `Top-10`, `Top-30`, or `All Liq >= $10M/d` compresses Sharpe to `+0.38 -> +0.20` (negative after `2-and-20` fees, and negative even pre-fee on local-only `2022-11..2026-12` at `-1.74%` to `-6.67%` CAGR).
3. **Why it breaks on crypto perps:** Unlike 4 uncorrelated macro asset classes (equities/bonds/FX/commodities), adding `30–110` altcoins concentrates correlated short-squeeze risk. **Short-only `Top-10` lost `-4.71%/yr` (`SR -0.44`, MaxDD `-42.18%`)**, getting hit `-17.7%` in a single month when BTC rallied `+35.4%`. Perp funding carry alone costs `~1.8%/yr` on `Top-10` (`+5.42%` price-only vs `+3.59%` with funding).

---

## 1. Extended Binance USDT-M Perpetuals (`2020-09 .. 2026-12-20`, `10%` Vol Target)

| Strategy (`5 bps/side`, Real Funding)         |       CAGR | Realized Vol |    Sharpe |      Max DD | Turnover | Avg Gross | Funding/yr | Corr to BTC |
| --------------------------------------------- | ---------: | -----------: | --------: | ----------: | -------: | --------: | ---------: | ----------: |
| **HOP `BTC` only**                            | **+9.75%** |       10.61% | **+0.93** | **-15.38%** |     1.6x |     0.20x |     -1.35% |       +0.20 |
| **HOP `BTC+ETH`**                             | **+6.72%** |       10.79% | **+0.66** | **-16.32%** |     2.7x |     0.24x |     -1.47% |       +0.17 |
| HOP `Top-10` _(by trailing 90d vol)_          |     +3.59% |       10.86% |     +0.38 |     -25.31% |     3.4x |     0.25x |     -1.15% |       +0.12 |
| _-> `Top-10` after `2-and-20` fees_           |   _+0.72%_ |     _10.94%_ |   _+0.12_ |   _-32.29%_ |        — |         — |          — |           — |
| HOP `Top-30`                                  |     +1.73% |       12.08% |     +0.20 |     -35.42% |     4.0x |     0.27x |     -0.88% |       -0.11 |
| _-> `Top-30` after `2-and-20` fees_           |   _-1.29%_ |     _12.18%_ |   _-0.05_ |   _-38.65%_ |        — |         — |          — |           — |
| HOP `All Liq >= $10M/d` _(avg `111.5` perps)_ |     +1.57% |       10.93% |     +0.20 |     -36.87% |     3.6x |     0.24x |     -1.08% |       -0.22 |
| _-> `All Liq` after `2-and-20` fees_          |   _-1.45%_ |     _11.06%_ |   _-0.08_ |   _-41.68%_ |        — |         — |          — |           — |
| `BTC` Buy & Hold (`10%` vol tgt, `0 bps`)     |     +5.62% |       10.66% |     +0.57 |     -22.34% |     0.4x |     0.20x |     -2.07% |       +0.97 |
| `Top-10` Equal-Wt Long (`10%` vt, `5 bps`)    |     +4.77% |       10.57% |     +0.49 |     -18.20% |     0.8x |     0.15x |     -1.43% |       +0.83 |
| `BTC` Raw Perp B&H _(unscaled, w/ fund)_      |    +13.73% |       57.50% |     +0.51 |     -78.93% |        — |     1.00x |          — |       +1.00 |
| `BTC` Raw Price B&H _(unscaled, no fund)_     |    +26.77% |       57.52% |     +0.70 |     -76.67% |        — |     1.00x |          — |       +1.00 |

### Year-by-Year Excess Returns (`5 bps/side` + Funding)

| Strategy              |   `2020*` |   `2021` |    `2022` |    `2023` |     `2024` |  `2025` |    `2026*` |
| --------------------- | --------: | -------: | --------: | --------: | ---------: | ------: | ---------: |
| HOP `BTC` only        |    +24.6% |    +2.3% | **+8.2%** |     -1.5% | **+13.8%** |   +3.9% | **+11.1%** |
| HOP `BTC+ETH`         |    +21.1% |   +11.0% | **+5.2%** |     -1.2% | **+12.0%** |   -6.2% |      +2.2% |
| HOP `Top-10`          |    +21.1% |    +7.6% |     +4.8% |     -5.1% |     -10.8% |   -2.9% |     +10.8% |
| HOP `Top-30`          |    +21.1% |    +7.1% |     +9.8% |     +3.6% | **-29.7%** |   +2.5% |      +4.7% |
| HOP `All Liq >= $10M` |    +21.1% |    +7.4% |    +12.5% |     -5.1% | **-32.6%** |  +11.7% |      +5.4% |
| _BTC Raw Price B&H_   | _+172.8%_ | _+59.6%_ |  _-64.2%_ | _+155.9%_ |  _+121.1%_ | _-6.4%_ |   _-47.0%_ |

---

## 2. Crisis Alpha vs. V-Shaped Squeeze Failures

- **Sustained BTC crash months (crisis alpha works):**
  - `2022-06` (`BTC -37.5%`): `BTC-only +5.3%`, `Top-10 +3.8%`, `Top-30 +3.2%`, `All Liq +2.6%`.
  - `2026-11` (`BTC -23.5%`): `BTC-only +6.4%`, `Top-10 +5.2%`, `Top-30 +4.5%`, `All Liq +5.4%`.
  - `2026-12*` (`BTC -22.2%`): `BTC-only +5.4%`, `Top-10 +3.1%`, `Top-30 +1.8%`, `All Liq +2.4%`.
  - `2026-06` (`BTC -20.6%`): `BTC-only +4.0%`, `Top-10 +2.5%`, `Top-30 +3.4%`, `All Liq +3.8%`.
- **Worst altcoin squeeze months (`All Liq >= $10M`):** `-17.7%` (BTC `+35.4%`), `-7.5%` (BTC `+42.0%`), `-7.0%` (BTC `+38.7%`).

---

## 3. Ablations (`Top-10` Extended Perps) & Out-of-Sample Checks

| `Top-10` Variant                 |                       CAGR |                  Sharpe |                     Max DD |
| -------------------------------- | -------------------------: | ----------------------: | -------------------------: |
| Gross (`0 bps/side`, w/ funding) |                     +3.76% |                   +0.39 |                    -24.73% |
| `5 / 10 / 20 bps/side`           | `+3.59% / +3.41% / +3.06%` | `+0.38 / +0.36 / +0.33` | `-25.3% / -25.9% / -27.0%` |
| Price-only (ignoring funding)    |                 **+5.42%** |               **+0.53** |                    -25.45% |
| **Long-Only (`1/3/12m`)**        |                 **+4.74%** |               **+0.52** |                    -21.14% |
| **Short-Only (`1/3/12m`)**       |                 **-4.71%** |               **-0.44** |                **-42.18%** |
| `1m / 3m / 12m` lookback only    | `+3.35% / -0.93% / +4.80%` | `+0.37 / -0.03 / +0.50` | `-27.7% / -39.5% / -17.9%` |
| `180d / 365d` vol windows        |          `+2.75% / +2.44%` |         `+0.32 / +0.28` |          `-25.2% / -24.9%` |

- **Strictly local-only Perps (`2022-11 .. 2026-12-20`, zero REST extension):** `Top-10 -1.74% (SR -0.11)`, `Top-30 -5.34% (SR -0.38)`, `All Liq >= $10M -6.17% (SR -0.55)`, `All Liq >= $5M -6.67% (SR -0.61)`. Only `BTC+ETH` stayed positive (`+1.66%, SR +0.21`).
- **Spot Majors (`2018-08 .. 2026-12-21`, `8.3` yrs, `10 bps/side`, `24` majors):** Same hierarchy — `BTC Long-Only +8.80% (SR +1.01, MDD -17.7%)`, `BTC L/S +9.93% (SR +0.92, MDD -25.0%)`, `Top-10 Long-Only +8.16% (SR +0.82)`, `BTC+ETH L/S +7.32% (SR +0.70)`, `Top-10 L/S +3.92% (SR +0.36)`, `All 24 Spot L/S +2.25% (SR +0.24, MDD -33.3%)`.
