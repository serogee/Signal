# Systematic Ross Cameron Momentum (Bull-Flag / Micro-Pullback) Backtests

> **Date:** `2026-12-28`
> **Scope:** Evaluation of whether Ross Cameron's mechanical low-float bull-flag / micro-pullback momentum scalping rules convert into a profitable systematic bot across (1) synthetic pessimistic-friction stress tests, (2) real Binance Spot `1m / 5m / 15m` klines (`2026-09` to `2026-11`, `1,572,480` real `1m` bars across `12` USDT pairs), and (3) real Yahoo Finance US equities (`60` trading days of `5m` bars + `7` days of `1m` bars across `21` tickers).
> **Status:** **Rejected** (mechanical OHLC bull-flag rules fail across both crypto and US equities once realistic spread, slippage, and exchange fees are applied).

---

## Executive Verdict

1. **Naive backtests create massive false positives:** On identical `Mixed Realistic` synthetic sessions, switching off spread/slippage, same-bar stop-first ordering, and halt gaps turns **`-53.2%`** into **`+131.1%`**. Simulated LULD halt gaps produced `-6.15R` to `-6.23R` single-trade losses despite strict `1%` planned stops.
2. **Real Binance Spot (`1.57M` `1m` bars, `12` pairs):** `1m` bull flags lost even at zero fees (`-1.0%`) and bled `-3.8%` to `-5.6%` after taker fees (`-10.4%` without scanner). `5m` showed a tiny naive edge (`+0.6%`, `+0.20R`, PF `1.19`) that flipped negative under both `5 bps` perp taker (`-0.4%`) and `10 bps` spot fees (`-1.2%`). `15m` lost across all fee models (`-0.4%` to `-1.3%`).
3. **Real US Equities (`21` tickers, `60d` `5m` & `7d` `1m`):** Exact same pattern — `5m` No-Gap looked slightly positive naively (`+0.9%`, `+0.16R`, PF `1.25`), then flipped negative immediately under `$0`-commission spread/slippage (`-2.6%`), Pro `$0.005/sh` (`-6.1%`), and Harsh Small-Cap friction (`-8.6%`). `1m` lost even naively (`-0.9%` -> `-6.0%` harsh).
4. **Why it fails systematically:** The mechanical OHLC bull-flag pattern alone does not survive real execution friction; any discretionary edge in small-cap momentum depends on unmodeled non-OHLC inputs (SEC S-3/424B5 dilution filtering, real-time news nuance, Level 2 tape reading, and LULD halt avoidance).

---

## 1. Synthetic Stress Suite (`100` Seeded Sessions Each, `$10,000` Equity)

Formal v1 rules tested: Five Pillars scanner (`$2–$20`, low float, gap `>= 10%`, RVOL `>= 5x`), `VWAP` + `EMA(9)/EMA(20)`, 2–4 bar consolidation bull-flag breakout, `1%` risk sizing, `2R` TP1 scale-out + BE/prior-low trail, `-3%` daily lockout (`15/15` unit tests verified).

| Synthetic Regime & Execution Mode      |     Trades |             WR% |           Avg R |            PF |            Return |          Max DD |   Worst R |          Friction | Halt Gaps |
| -------------------------------------- | ---------: | --------------: | --------------: | ------------: | ----------------: | --------------: | --------: | ----------------: | --------: |
| Ideal Momentum — Naive                 |        100 |           94.0% |           +1.90 |         40.82 |           +554.4% |            1.0% |     -1.00 |              `$0` |         0 |
| Ideal Momentum — Pessimistic           |        100 |           73.0% |           +0.89 |          3.09 |           +139.9% |            5.1% |     -1.92 |         `$10,151` |         0 |
| Mixed Realistic — Naive                |        100 |           64.0% |           +0.85 |          3.29 |       **+131.1%** |            3.9% |     -1.00 |              `$0` |         0 |
| **Mixed Realistic — Pessimistic**      |        100 |       **40.0%** |       **-0.73** |      **0.50** |        **-53.2%** |       **54.3%** | **-6.15** |          `$5,327` |        13 |
| Choppy — Naive                         |        100 |           79.0% |           +0.85 |          4.95 |           +131.6% |            2.0% |     -1.00 |              `$0` |         0 |
| Choppy — Pessimistic                   |        100 |           19.0% |           -1.29 |          0.23 |            -72.9% |           73.5% |     -6.23 |          `$4,606` |         5 |
| Dilution-Heavy — No Filter / Filter ON | `100 / 64` | `27.0% / 42.2%` | `-1.27 / -0.95` | `0.32 / 0.48` | `-72.9% / -47.2%` | `72.9% / 49.5%` |   `-6.12` | `$4,956 / $4,072` | `14 / 14` |

- Scaling risk/leverage on `Mixed Realistic` pessimistic fills from `1% / 1x` -> `4% / 4x` -> `6% / 4x` drove return from `-51.1%` -> `-96.2%` -> `-100.0%` (`worstR -10.50`).

---

## 2. Real Binance Spot Data (`2026-09-01` to `2026-11-30 UTC`, `1,572,480` `1m` Bars)

`12` representative USDT pairs (`BTC`, `ETH`, `SOL`, `BNB`, `XRP`, `NEAR`, `DOGE`, `ENA`, `STRK`, `ZEC`, `PEPE`, `SUI`), `$10,000` split evenly (`$833.33`/pair), fractional sizing (`1%` risk, `1x` cash, `5%` bar quote-volume cap), rolling 24h momentum (`>= +5%`) + RVOL scanner, UTC-reset VWAP + `EMA(9)/EMA(20)`.

| Variant                                 | Trades |                     WR% |                   Avg R |                   PF | Gross (Pre-Fee) |   Fees |              Net Return |      Max DD |
| --------------------------------------- | -----: | ----------------------: | ----------------------: | -------------------: | --------------: | -----: | ----------------------: | ----------: |
| `1m` + Scanner \| Naive (`0` fric)      |    173 |                   30.1% |                   -0.14 |                 0.83 |          `-$95` |   `$0` |        `-$95` (`-1.0%`) |        1.4% |
| `1m` + Scanner \| Spot (`10 bp/side`)   |    173 |                   27.2% |                   -0.85 |                 0.37 |         `-$294` | `$265` |       `-$558` (`-5.6%`) |        5.8% |
| `1m` + Scanner \| Spot BNB (`7.5 bp`)   |    173 |                   28.3% |                   -0.75 |                 0.41 |         `-$295` | `$200` |       `-$495` (`-5.0%`) |        5.2% |
| `1m` + Scanner \| Perps Taker (`5 bp`)  |    173 |                   28.3% |                   -0.57 |                 0.50 |         `-$242` | `$135` |       `-$377` (`-3.8%`) |        4.1% |
| `1m` + Scan + `BTC>0` \| Perps (`5 bp`) |    137 |                   27.0% |                   -0.62 |                 0.48 |         `-$204` | `$107` |       `-$311` (`-3.1%`) |        3.3% |
| `1m` NO Scanner \| Spot (`10 bp`)       |    507 |                   36.5% |                   -0.61 |                 0.48 |         `-$316` | `$723` |    `-$1,038` (`-10.4%`) |       10.6% |
| **`5m` + Scanner \| Naive (`0` fric)**  |     73 |                   35.6% |               **+0.20** |             **1.19** |          `+$61` |   `$0` |        `+$61` (`+0.6%`) |        1.2% |
| `5m` + Scanner \| Perps Taker (`5 bp`)  |     73 |                   35.6% |                   -0.03 |                 0.89 |          `+$12` |  `$54` |        `-$43` (`-0.4%`) |        1.8% |
| `5m` + Scanner \| Spot (`10 bp/side`)   |     73 |                   35.6% |                   -0.19 |                 0.74 |          `-$10` | `$108` |       `-$118` (`-1.2%`) |        2.3% |
| `5m` + Scan + `BTC>0` \| Perps (`5 bp`) |     55 |                   34.5% |                   -0.07 |                 0.82 |          `-$16` |  `$41` |        `-$57` (`-0.6%`) |        1.8% |
| `15m` + Scanner \| Naive / Perps / Spot |     44 | `38.6% / 38.6% / 34.1%` | `-0.12 / -0.27 / -0.39` | `0.81 / 0.63 / 0.52` |               — |      — | `-0.4% / -0.9% / -1.3%` | `1.4%–2.1%` |

- Standalone `PEPEUSDT` (`1m` Spot, `$10k` test sleeve) illustrated fee dominance: `+$304` gross (`45.5%` WR) turned into `-$56` net after `$360` in fees.

---

## 3. Real Yahoo Finance US Equities (`21` Symbols, `60d` `5m` & `7d` `1m`)

- **Universe (`21` active symbols):** `6` large-cap/benchmarks (`SPY`, `QQQ`, `NVDA`, `TSLA`, `AMD`, `PLTR`) + `15` volatile `$1–$35` small/mid-cap tickers (`MARA`, `RIOT`, `CLSK`, `SOUN`, `PLUG`, `LCID`, `BBAI`, `OPEN`, `NIO`, `RIVN`, `ACHR`, `JOBY`, `IONQ`, `HIMS`, `TLRY`). Windows: `5m` `2026-10-02..2026-12-28` (`60` trading days); `1m` `2026-12-17..2026-12-28` (`7` trading days).

| Variant                                               |            Trades |                     WR% |                   Avg R |                   PF |   Gross |   Fees |              Net Return |               Max DD |
| ----------------------------------------------------- | ----------------: | ----------------------: | ----------------------: | -------------------: | ------: | -----: | ----------------------: | -------------------: |
| `5m` ALL \| `Gap>=5% RVOL>=1.5` \| Naive              |                10 |                   40.0% |                   +0.19 |                 1.41 |  `+$10` |   `$0` |        `+$10` (`+0.1%`) |                 0.1% |
| `5m` ALL \| `Gap>=5%` \| `$0`-comm / Pro / Harsh      |                10 |                   40.0% | `-0.25 / -0.85 / -1.26` | `0.80 / 0.38 / 0.24` |       — |      — | `-0.1% / -0.3% / -0.5%` |          `0.2%–0.5%` |
| **`5m` ALL \| No-Gap `RVOL>=1.2` \| Naive**           |               151 |                   40.4% |               **+0.16** |             **1.25** |  `+$86` |   `$0` |        `+$86` (`+0.9%`) |                 0.5% |
| `5m` ALL \| No-Gap \| `$0`-comm (spread+slip)         |               151 |                   37.7% |                   -0.51 |                 0.55 | `-$261` |   `$2` |       `-$262` (`-2.6%`) |                 2.7% |
| `5m` ALL \| No-Gap \| Pro `$0.005` (`$1` min)         |               151 |                   31.1% |                   -1.26 |                 0.22 | `-$256` | `$350` |       `-$606` (`-6.1%`) |                 6.1% |
| `5m` ALL \| No-Gap \| Harsh SC                        |               148 |                   26.4% |                   -1.86 |                 0.12 | `-$516` | `$340` |       `-$856` (`-8.6%`) |                 8.6% |
| `5m` Small/Mid \| No-Gap \| Naive / `$0`-comm / Harsh | `106 / 106 / 105` | `40.6% / 37.7% / 32.4%` | `+0.15 / -0.44 / -1.34` | `1.25 / 0.57 / 0.19` |       — |      — | `+1.0% / -2.8% / -8.0%` | `0.6% / 2.9% / 8.0%` |
| `1m` ALL (`7d`) \| No-Gap \| Naive / `$0`-comm        |         `55 / 54` |         `25.5% / 18.5%` |         `-0.26 / -1.34` |        `0.41 / 0.12` |       — |      — |         `-0.9% / -2.6%` |        `0.9% / 2.6%` |
| `1m` Small/Mid (`7d`) \| No-Gap \| Harsh SC           |                42 |                    4.8% |                   -2.80 |                 0.02 | `-$512` |  `$89` |       `-$601` (`-6.0%`) |                 6.0% |

- Per-symbol on `5m` No-Gap `$0`-comm (`$10k` standalone each): only `4 / 21` finished green (`ACHR +2.7%`, `IONQ +1.4%`, `JOBY +1.3%`, `BBAI +1.1%`, all `n <= 9`), while `16` lost (`AMD -9.4%`, `TLRY -8.1%`, `TSLA -7.9%`, `RIVN -7.8%`, `SOUN -5.9%`).
- **Caveats:** Both real datasets carry active-ticker survivorship bias (which normally flatters long-only strategies, yet performance still turned negative) and lack full-market `~8,000`-stock historical float, LULD halt, and SEC dilution feeds.
