# Pre-Registered Strategy Research Specification (Binance Clean-Room Pass)

Frozen **before** running any backtests on the newly fetched `alpha_research/data_binance/` dataset.  
**Bybit remains strictly untouched** as the blind out-of-venue validation holdout for any candidates that pass Binance.

---

## 1. Benchmark, Data & Anti-Overfit Protocol

### Dataset (`alpha_research/data_binance/`, `2022-01-01` to `2026-12-20 UTC`, `1,815` days = `4.9692` years)

- `klines_1d.json` (read-only from `brkt_v2_blind_backtest/data_binance/`): 683 USDT-M perps incl. delisted + `BTCUSDT`.
- `klines_1h_full/{SYM}.npz`: 682 active USDT-M perps (`2021-12`..`2026-12-20`), 9 columns `[O, H, L, C, V, QV, trades, taker_buy_vol, taker_buy_qvol]`, gap-patched.
- `funding_full.json`: 682 symbols, complete settled funding history.
- `premium_1h/{SYM}.npz`: 682 symbols, `1h` perp-vs-spot premium index `[O, H, L, C]`.
- `metrics_1h/{SYM}.npz`: 658 symbols covering exact union of `(Top-3 daily picks) ∪ (Top-5 daily swing) ∪ (Top-20 point-in-time daily quoteVolume)` + `date - 1d`, 6 columns `[sum_oi, sum_oi_usd, top_acc_lsr, top_pos_lsr, glob_acc_lsr, taker_lsr]`.
- `klines_15m/{SYM}.npz`: 646 symbols covering exact union of `(Top-3 daily pick months + 7d tail) ∪ (Top-20 daily quoteVolume months)`, 7 columns `[O, H, L, C, V, QV, taker_buy_qvol]`.

### Execution & Accounting Standard (Parity with BRKT2)

- Entry: `nextBar.open` (strict zero lookahead; all `metrics` lagged `1h`, fail-closed on `NaN`/missing).
- Intrabar exit: conservative stop-first (if a bar touches both SL and TP, count as SL).
- Costs (`1×`): `0.10%` on market entry & SL (`0.05%` taker + `0.05%` slippage), `0.02%` maker on limit TP/limit entries (limit fills only if price trades strictly through limit).
- Funding: exact settled settlements with `opened_at + 60_000 <= ts <= exit_bar + 60_000`.
- Delistings: force-settled at final nonzero-volume bar close.

### Benchmark Bar to Beat (Binance, `Cap5`, `lag=1h`, `1×` fees, flat `1.0R`)

| Baseline                 | Trades |    WR% |     NetR | FlatDD | CompDD | CompCal |   CAGR | DaySh |
| ------------------------ | -----: | -----: | -------: | -----: | -----: | ------: | -----: | ----: |
| `BRKT2 3_2 BASE`         |  1,207 | 41.26% | +262.10R | 25.12R | 22.45% |    2.89 | 64.97% |  2.02 |
| `BRKT2 3_2 C+V50_SKIP`   |  1,070 | 42.43% | +271.60R | 22.43R | 20.33% |    3.38 | 68.62% |  2.22 |
| `BRKT2 35_15 C+V50_SKIP` |  1,060 | 48.68% | +212.91R | 17.33R | 16.01% |    3.18 | 50.90% |  2.07 |

### Pass Gates (Before Promoting to Blind Bybit Validation)

- **Standalone Champion:** `5/5` positive years (`2022–2026`), `H1 (2022–2023) > 0` and `H2 (2024–2026) > 0`, positive & viable at `2×` fees, smooth neighbor plateau, and beats `BRKT2 3_2 C+V50_SKIP` on at least 2 of `{NetR/CAGR, WR%, FlatDD/CompDD, CompCal, DaySh}` without collapsing the rest.
- **Orthogonal / High-WR Sleeve:** `>= 4/5` positive years, `H1 > 0` & `H2 > 0`, `2×` fee survival, daily return correlation `< 0.25` to BRKT2, and improves portfolio `CompCal` / `DaySh` / `NetR` when blended.
- **BRKT3 Upgrade Rule:** Must improve `C+V50_SKIP` in **both** `H1` and `H2`, pass `lag ∈ {0h, 1h, 2h}` and `2×/3×` fee stress, and sit on a smooth neighbor plateau (zero single-year lottery gains).

---

## 2. Track 1A — Price / Volume / Funding Standalone Strategies (`N1`–`N7`)

### `N1` — Vol-Targeted Residual Cross-Sectional Momentum (Alpha-Pure XSMOM)

- **Universe:** All daily perps (excl. stables & `BTCUSDT`), `yestQuoteVol >= $30M`, `>= 30` daily bars.
- **Signal:** Trailing `L ∈ {14d, 21d, 30d}` return skipping last 1d (`cl[t-2] / cl[t-1-L] - 1`), residualized against BTC (`r_coin - beta_30d * r_btc`), divided by `14d` realized daily return vol.
- **Portfolio:** Long top `K ∈ {5, 10}`, Short bottom `K ∈ {5, 10}` (variants: `50/50` dollar-neutral and `40/60` short-tilt). Inverse `14d` vol weights per coin (single-coin cap `15%`), rebalanced every `3d` or `7d`.
- **Risk Overlay:** Scale gross exposure to `20%` or `25%` annualized portfolio vol target (trailing `20d` realized portfolio vol lagged 1d, gross scalar clamped `[0.25x, 1.5x]`) + intraday `1h` hard stop on short legs (`18%` adverse move from rebalance entry).

### `N2` — Trend-Aligned 1h Pullback Continuation (High-WR Target: `52–60%`)

- **`N2a` (Top-3 + `glob_acc` Pullback):** On Top-3 daily picks with `yestQuoteVol >= $50M` and directional yesterday candle (`|cl - op| / (hi - lo) >= 0.50`), wait for `1h` bar dipping within `0.5×ATR(14)` of yesterday's midpoint or `EMA(20)` and closing back in yesterday's trend direction (`cl > op` & `cl > prev_hi` for LONG; mirror for SHORT), requiring lagged `glob_acc` retail-trapped + macro regime. SL `2.5×ATR` (`2–10%`), TP `1.25R` & `1.5R`, 48h time stop, `Cap5`.
- **`N2b` (Broad Liquid Universe Pullback):** Across point-in-time Top-40 liquid coins (`>= $50M`), coin in top/bottom 25% of 7d return & aligned with `EMA(20d)`; `1h RSI(14)` dips `< 35` (LONG) or `> 65` (SHORT) within last 3h, enter on resumption bar (`cl > prev_hi` / `cl < prev_lo`) + macro regime. SL `2.5×ATR`, TP `1.25R` / `1.5R`, 48h time stop, `Cap5`.

### `N3` — Multi-Horizon CTA Time-Series Trend Basket (TSMOM)

- **Universe:** Point-in-time Top-25 liquid perps by 30d avg quoteVol (`>= $50M`, excl. stables, incl. `BTCUSDT`).
- **Signal:** Equal average of 3 continuous EMA spreads (`7/21d`, `14/42d`, `28/84d`) normalized by `ATR(20d)` and clipped `[-1, +1]` (plus variant with funding-carry tilt).
- **Sizing:** Inverse `20d` EWMA vol per coin, portfolio vol-targeted to `20%` (`[0.25x, 1.5x]` gross), daily rebalance with `20%` relative weight-drift no-trade buffer.

### `N4` — True Volatility-Compression Expansion Breakout

- **Universe:** Point-in-time Top-40 liquid perps (`>= $100M`, excl. stables & `BTCUSDT`).
- **Compression:** `ATR(14h) / ATR(168h) < 0.65` OR `BB_width(24h)` in bottom 20% of trailing `14d`.
- **Trigger:** `1h` close breaks `48h` (or `72h`) high/low with `bar_qvol > 2.0 × avg_24h_qvol` AND `close` aligned with `EMA(168h)` + macro regime. SL `3×ATR` (`2–12%`), TP `2.0R`, `Cap5` prioritized by tightest compression ratio.

### `N5` — Structural Weak-Altcoin Breakdown (Short-Only Secular Bleed)

- **Universe:** All 682 coins with `yestQuoteVol >= $30M`, excl. stables & `BTCUSDT`.
- **Trigger:** `1h` close breaks new `168h` (7d) or `336h` (14d) low, below `EMA(30d)`, 14d return lags BTC by `<= -10%`, **anti-squeeze guard** (`24h` settled funding `>= -0.0003`), macro `alt14 < +10%`. SL `3×ATR` (`3–12%`), TP `2.0R` (and Chandelier `3.5×ATR` variant), `Cap5`.

### `N6` — Intraday Opening Range Breakout (`1h` & `15m` ORB)

- **`N6a` (`1h` ORB):** Anchor `00:00 UTC` (and `13:00 UTC` variant) on Top-3 picks & Top-20 liquid coins. Define `ORH/ORL` from first `2h` or `4h`; trigger on `1h` close break with `vol > 1.5× avg_24h` (+ `glob_acc` trap variant on Top-3). SL opposite OR edge or `2.5×ATR` (`2–10%`), TP `1.5R` / `2.0R`, 36h time stop, `Cap5`.
- **`N6b` (`15m` ORB — `M6`):** Anchor `00:00 UTC` / `13:00 UTC` using `klines_15m`. Define `ORH/ORL` from first `30m` or `60m` (`2` or `4` `15m` bars); trigger on `15m` close break with `bar_qvol > 1.8× avg_24h_15m`. SL `2.5×ATR_15m` (`1.5–8%`), TP `1.5R` / `2.0R`, 24h time stop, `Cap5`.

### `N7` — Dynamic Cointegrated Pairs / Statistical Arbitrage (`1h`)

- **Universe:** Curated sector pairs (`ETH/SOL`, `ETH/BNB`, `SOL/AVAX`, `ADA/XRP`, `DOGE/1000SHIB`, `ARB/OP`, `LINK/AAVE`, `LTC/BCH`, `ATOM/DOT`, `NEAR/APT`, `SUI/SEI`, `UNI/SUSHI`) + dynamic Top-20 rolling correlated pairs (`30d corr > 0.75`).
- **Signal:** Rolling `168h` OLS log-price hedge ratio $\beta_t$; spread Z-score over `168h`; enter when `|Z| > 2.2` AND turning (`|Z_t| < |Z_{t-1}|`) AND expected reversion to `Z=0` clears `>= 0.60%`. Exit `|Z| < 0.3`, stop `|Z| > 3.8` or `72h` time stop. Report at both taker (`0.10%/leg`) and maker (`0.02%/leg`) fees + exact two-leg funding.

---

## 3. Track 1B — Microstructure-Powered Standalone Strategies (`M1`–`M5`)

### `M1` — Liquidation Flush / OI-Washout Reversal (High-WR Target: `55–68%`)

- **Universe:** Point-in-time Top-20 liquid + Top-5 swing (`metrics_1h` + `premium_1h`).
- **Trigger (LONG):** `4h–12h` price drop `<= -8%` AND lagged `OI_USD` drops `<= -12%` (over same window) AND `premiumIndex < -0.0002` AND stabilization bar (`cl > op`). Mirror for SHORT (`+12%` pump + `OI_USD <= -12%` flush + `cl < op`).
- **Exit:** SL beyond flush extreme `+ 0.5×ATR` (`2–10%`), TP `1.25R` / `1.5R`, 48h time stop, `Cap5`.

### `M2` — Whale-vs-Retail Positioning Divergence Squeeze (`metrics_1h`)

- **Universe:** Point-in-time Top-20 liquid + Top-5 swing.
- **Trigger:** `24h` breakout (`cl > prev_24h_hi` / `< prev_24h_lo`) where lagged `glob_acc` is retail-trapped (`< 1.0` LONG / `> 1.0` SHORT) **AND** lagged `top_pos_lsr` (whale position value) is aligned (`> 1.15` LONG / `< 0.90` SHORT) **AND** `6h OI_USD change > 0%` + macro regime. SL `3×ATR` (`2–12%`), TP `2.0R`, `Cap5`.

### `M3` — Spot-Led / Negative-Basis Breakout & Basis-Momentum (`premium_1h`, ALL 682 coins, Bybit-Compatible!)

- **`M3a` (Directional Basis Breakout):** Across all 682 coins (`yestQuoteVol >= $50M`), `48h` breakout UP when `24h avg premium < -0.0002` (spot leading, positive carry!) OR `48h` breakdown DOWN when `24h avg premium > +0.0005` (frothy trapped perp longs!) + macro regime. SL `3×ATR` (`2–12%`), TP `2.0R`, `Cap5`.
- **`M3b` (Cross-Sectional Basis-Momentum L/S):** Daily vol-targeted (`20%`) L/S portfolio ranking liquid coins by equal z-score blend of `14d` residual momentum and `-1 × 7d avg premium` (long spot-led winners, short frothy losers).

### `M4` — Intraday `1h` BTC-Residual Breakout & BTC Impulse Catch-Up (`BTCUSDT 1h`)

- **`M4a` (1h Residual Breakout):** Rolling `72h` OLS beta of each liquid alt (`>= $50M`) vs `BTCUSDT 1h`; trigger when `24h` cumulative residual breaks `72h` high/low while `BTC 4h ret > -2.5%` (for LONG). SL `3×ATR`, TP `2.0R`, `Cap5`.
- **`M4b` (BTC Impulse -> Lagging Alt Catch-Up):** When `BTCUSDT` moves `|ret_2h| > 2.0×ATR_14h(BTC)` with `qvol > 2.0× avg_24h`, enter top-3 liquid high-beta alts (`>= $100M`, `beta > 0.8`) lagging their beta-implied move by `>= 1.0%` in BTC's direction. SL `2.0×ATR` (`1.5–6%`), TP `1.25R` / `1.5R`, 12h time stop.

### `M5` — CVD / Aggressive Taker Order-Flow Breakout & Absorption (`klines_1h_full`)

- **`M5a` (Taker-Confirmed Breakout):** Across liquid coins (`>= $50M`), `48h` breakout where `taker_buy_qvol / qvol >= 0.58` (LONG) or `<= 0.42` (SHORT) AND `bar_qvol > 1.8× avg_24h` AND `24h` net CVD (`sum(2*tb_qv - qv)`) aligned with breakout + macro regime. SL `3×ATR` (`2–12%`), TP `2.0R`, `Cap5`.
- **`M5b` (CVD Absorption Failed-Breakout Fade):** Upgrade to `S1c`: on Top-3 picks, wick past `prevHigh`/`prevLow` closing back inside (`>= 35%` wick) WITH retail trapped (`glob_acc`) AND aggressive taker flow trapped (`taker_buy_ratio > 0.52` on failed bull break / `< 0.48` on failed bear break — passive whale absorption!). SL wick `+ 0.5×ATR`, TP `1.5R`, 48h time stop.

---

## 4. Track 2 — Major Structural Upgrades to BRKT2 ("BRKT3" on `C + V50_SKIP`)

Every upgrade is tested cleanly via **true chronological `Cap5` re-simulation** on `C + V50_SKIP` (`3_2` and `35_15`), evaluated on `H1` vs `H2`, yearly stability, `lag`, and `2×/3×` fees:

### Price, Execution & Portfolio Upgrades (`B1`–`B6`)

- **`B1` Asymmetric Dual-Preset:** `LONG` uses `35_15` (`3.5×ATR`, `1.5R`), `SHORT` uses `3_2` (`3.0×ATR`, `2.0R`).
- **`B2` Portfolio Risk Controls:**
  - `B2a` Soft Same-Side Heat Decay (`1.0R, 1.0R, 0.75R, 0.50R, 0.50R` by concurrent same-side count; test `Cap5` and `Cap8`).
  - `B2b` Equity Drawdown Throttle (`0.5R` when flat drawdown `> 8R` or `10R`, restore at `< 4R` or new peak).
- **`B3` Rolling Breakout Levels:** Replace midnight-UTC `prevHigh/prevLow` with rolling `24h` or `48h` high/low on Top-3 picks.
- **`B4` Execution & Exit Geometry:**
  - `B4a` Split Entry (`50%` market at `nextBar.open` + `50%` maker limit at `entry - 0.35×SL` valid 6h, exact fill checked on `klines_15m`!).
  - `B4b` Step-Stop Ratchet (at `+1.0R` move SL to `-0.5R`; at `+1.5R` move SL to `+0.5R`; TP `2.5R` / `3.0R`).
  - `B4c` Wider SL Cap (`maxSl: 12% -> 16% / 20%`, flat `1.0R` risk unchanged).
  - `B4d` Underwater-Only Time Stop (close at `48h` only if unrealized `< -0.25R` or funding `< -0.20R`).
- **`B5` Daily Pick Quality Filter (Inside Top 3):** Skip blowoff/doji exhaustion days (yesterday `swing > 3.5× avg_7d_swing` AND weak close location `|cl-op|/(hi-lo) < 0.25`); test `vr7 >= 1.25x`.
- **`B6` Macro Regime Upgrade:** Allow SHORTs during moderate BTC drops (`btc7` between `-5%` and `-12%`); test altcoin market breadth (`% of liquid alts > EMA20d`); test live intraday `BTC 4h` dump guard (`BTC 4h ret < -2.5%` blocks LONGs / `< -4%` pauses all).

### Microstructure Upgrades Directly on BRKT2 (`BM1`–`BM5`, using `D1`–`D5`)

- **`BM1` OI Expansion Filter/Score:** Require non-collapsing / expanding lagged `OI_USD` (`6h` or `12h` OI change `> -3%` or `> 0%`, or add as 6th confidence point).
- **`BM2` Whale Position L/S (`top_pos_lsr`) Filter/Score:** Test requiring `top_pos_lsr` aligned with breakout (especially on LONGs: `top_pos_lsr > 1.0`, or whale-vs-retail ratio `top_pos_lsr / glob_acc > 1.0` for LONG / `< 1.0` for SHORT).
- **`BM3` Spot-Led Premium Gate (`premium_1h`):** Filter out frothy breakouts (`24h avg premium > +0.0005` on LONG or `< -0.0005` on SHORT) / add spot-led point (`Bybit-compatible!`).
- **`BM4` Taker Order-Flow Confirmation (`klines_1h_full` + `taker_lsr`):** Require breakout bar aggressive taker confirmation (`taker_buy_qvol / qvol >= 0.52` LONG / `<= 0.48` SHORT) or lagged `taker_lsr` confirmation.
- **`BM5` `15m` Intrabar Resolution & Retest Audit (`klines_15m`):** Re-evaluate BRKT2 simultaneous SL/TP bars at `15m` precision + test `15m` post-breakout hold/retest entry.

---

## 5. Track 3 — Multi-Sleeve Meta-Portfolio Construction

After evaluating Tracks 1A, 1B, and 2 independently, construct strictly out-of-correlation multi-sleeve portfolios combining:

1. Best verified **BRKT3** engine (Track 2),
2. Best verified **Cross-Sectional / Trend** sleeve (`N1`, `N3`, or `M3b`), and
3. Best verified **High-WR / Microstructure** sleeve (`M1`, `M5b`/`S1c`, `N2`, or `M4b`)

using equal-risk and inverse-volatility sleeve weights, then promote all passing standalone champions, BRKT3 upgrades, and blends to a clean **blind Bybit holdout test**.
