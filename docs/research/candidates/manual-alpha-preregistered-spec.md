# Pre-Registered Manual-Only Trading Strategy Specification (Binance Clean-Room Pass)

> **Status:** FROZEN before writing or running any simulation in `manual_alpha_research/`.
> **Execution Constraint:** **100% Manual Trading Only (Zero Bots)** — every candidate fires discrete `1h` or `4h` bar-close alerts with fixed `Entry / SL / TP` bracket orders (or simple fixed time stop), manageable alert frequency (`~0.3–1.5` alerts/day), and small concurrent position caps (`Cap 3–5`).
> **Holdout Rule:** **Bybit data remains strictly untouched** throughout this entire Binance-first pass; only strategies passing all Binance gates may advance to blind Bybit validation.

---

## 1. Dataset, Accounting Standard & Exact Parity Targets

### Dataset (Read-Only Binance Clean-Room Cache, `2022-01-01 00:00 UTC` to `2026-12-20 23:59 UTC`)

- **Window:** `1,815` calendar days (`4.969199` years, `60` calendar months; `H1 = 2022–2023`, `H2 = 2024–2026`).
- **Source caches (read-only):**
  - `brkt_v2_blind_backtest/data_binance/{universe.json, klines_1d.json, daily_picks.json, glob_acc.json}` (`683` USDT-M perps incl. delisted + `BTCUSDT`)
  - `alpha_research/data_binance/klines_1h_full/*.npz` (`682` symbols: `O, H, L, C, V, QV, trades, tb_vol, tb_qvol`)
  - `alpha_research/data_binance/metrics_1h/*.npz` (`658` symbols covering exact union of `Top-3 daily picks ∪ Top-5 daily swing ∪ Top-20 daily quoteVol`: `0=sum_oi, 1=sum_oi_usd, 2=top_acc_lsr, 3=top_pos_lsr, 4=glob_acc_lsr, 5=taker_lsr`)
  - `alpha_research/data_binance/metrics_plan.json` (point-in-time `top5_swing_daily` & `top20_vol_daily`)
  - `alpha_research/data_binance/funding_full.json` (`682` symbols, complete settled funding)
  - `alpha_research/data_binance/premium_1h/*.npz` (`682` symbols, hourly perp-vs-spot premium index)

### Execution, Lag & Cost Conventions

- **Zero Lookahead:** Signals evaluate strictly on completed bar close `t`. Entry executes at `nextBar.open` (`t + 1h` for `1h` strategies, `t + 4h` for `4h` strategies), requiring `qvol > 0`.
- **Mandatory Metric Lag:** All `metrics_1h` and `glob_acc` lookups at signal bar `t` use `t - lag_hours * 1h` (default `lag = 1h`, fail-closed on missing/NaN). An `h`-hour OI or `glob_acc` delta compares `t - 1h` against `t - (1 + h)h`.
- **Worst-Case Intrabar Ordering:** On any bar touching both `SL` and `TP`, `SL` ALWAYS fills first.
- **Delisting Rule:** Non-`TRADING` symbols still open at `t >= last_nz_ts` force-close at that bar's close with `stop_cost`.
- **Baseline Costs (`1×`):** `entry_cost = 0.0010`, `stop_cost = 0.0010`, `tp_cost = 0.0002` (`12 bps` TP RT, `20 bps` SL/DELIST/TIME RT), plus exact settled Binance funding in `(openedAtMs + 60_000, exitBarMs + 60_000]`.
- **Compounding & Risk Metric Standard:** `1.0%` equity risked per `1.0R`, `CAGR% = (eq^(1/4.969199) - 1) × 100`, `CompCal = CAGR% / CompDD%`, `DaySh = mean(daily_r)/std(daily_r, ddof=1)*sqrt(365)`, `MC_DD95` via 10,000 permutations (seed `42`).
- **Canonical Macro Regime (`alt14 ±10%`):** `btc7 = BTC_close[yest]/BTC_close[yest-7d] - 1`; `alt14 = arithmetic mean` of 14d returns across the 8 majors (`ETH, SOL, XRP, DOGE, BNB, ADA, LINK, AVAX`). `blockLong = (btc7 < -0.05) or (alt14 <= -0.10)`; `blockShort = (btc7 < -0.05) or (alt14 >= +0.10)`.

### Exact Parity Gate (Must Match to `0.00R` Before Testing Any New Candidate)

| Baseline Anchor                  | Trades |    WR% |     NetR | FlatDD | CompCal | DaySh |
| -------------------------------- | -----: | -----: | -------: | -----: | ------: | ----: |
| `BRKT2_3_2_BASE`                 |  1,207 | 41.26% | +262.10R | 25.12R |    2.89 |  2.02 |
| `BRKT2_3_2_C_V50`                |  1,070 | 42.43% | +271.60R | 22.43R |    3.38 |  2.22 |
| `BRKT3_G_NOBR_CTOI` (`3_2 MED+`) |    961 | 44.54% | +304.68R | 15.47R |    5.58 |  2.83 |
| `BRKT3_35_15` (`35_15 MED+`)     |   ~985 | ~51.0% |   ~+255R | ~11.9R |       — |     — |
| `M5a_LB48_TB60_100M`             |    818 | 44.13% | +225.45R | 33.10R |    1.91 |  1.67 |

---

## 2. Pass Gates & Mandatory Stress Suite

### Pass Gates (Strict Anti-Overfit)

- **Single-Bot `BRKT4` Winner (Beating `BRKT3`):** `5/5` positive years (`2022–2026`), improves `BRKT3` in **both** `H1` and `H2` (or lifts `CompCal`/`DaySh` across both halves without collapsing `NetR`), beats `BRKT3` on at least 2 of `{NetR, WR%, FlatDD, CompCal, DaySh}` with zero major regression on the rest, survives `2×/3×` fees, `+10/+20 bps` manual entry slippage, `lag ∈ {0h, 1h, 2h}`, `LOYO`, and sits on a smooth neighbor plateau.
- **Standalone Manual Winner (Beating `BRKT2`):** `5/5` positive years, `H1 > 0` & `H2 > 0`, beats `BRKT2_3_2_C_V50` on at least 2 of `{NetR, WR%, FlatDD, CompCal, DaySh}` while remaining viable at `3×` fees and `+20 bps` manual entry slippage.
- **Manual Second-Alert Candidate (1+1 Blend with `BRKT3/4`):** `>= 4/5` positive years, `H1 > 0` & `H2 > 0`, `<= 1.0` alerts/day, daily return correlation `< 0.25` to `BRKT3`, survives `2×/3×` fees & `+10 bps` manual slippage, and significantly lifts `BRKT3` (`P(DaySh>) >= 95%` or `P(CompCal>) >= 90%`) in a simple 2-alert manual blend (`<= 1.2` combined alerts/day).

### Mandatory Stress Suite (Run on Every Passing Candidate)

1. **Fee multiples:** `2×` (`24/40 bps`) and `3×` (`36/60 bps`) round-trip costs.
2. **Manual Entry Latency Slippage:** `+10 bps` (`+0.0010`) and `+20 bps` (`+0.0020`) extra one-way entry slippage on top of `1×` baseline costs (simulating 1–3 min human click delay).
3. **Metric Lag Sensitivity:** `lag = 0h` and `lag = 2h` vs `lag = 1h`.
4. **Leave-One-Year-Out (`LOYO`):** Drop each year `2022–2026` individually; report min `NetR`, `DaySh`, and `CompCal`.
5. **Neighbor Plateau Check:** Perturb every threshold/lookback around winning candidates to confirm smooth plateaus.
6. **Paired Monthly Block-Bootstrap (`10,000` trials, seed `42`):** Paired `dNetR`, `t_day`, `t_mo`, `P(NetR>)`, `P(DaySh>)`, `P(FlatDD<)`, `P(CompCal>)` vs `BRKT2_C_V50` and `BRKT3`.

---

## 3. Group 1 — Direct `BRKT3 → BRKT4` Structural Upgrades (Built on `BRKT3_G_NOBR_CTOI`)

All variants preserve `BRKT3`'s `1h` `:00 UTC` alert flow, fixed `SL/TP` brackets, gap-safe `SMA_ATR(14)`, `minSl = 2%`, `maxSl = 12%`, and canonical `alt14 ±10%` macro regime.

### `B4-1` Same-Side Concurrency Control & Heat Decay

- `B4_1a_MAX_SAME_2`: Hard cap max `2` concurrent open trades on the same side (`max_open = 5`).
- `B4_1b_MAX_SAME_3`: Hard cap max `3` concurrent open trades on the same side (`max_open = 5`).
- `B4_1c_HEAT_DECAY_CAP5`: Same-side risk schedule `(1.0, 1.0, 0.75, 0.50, 0.50)` (`max_open = 5`, normalized and unnormalized reported).
- `B4_1d_HEAT_DECAY_CAP8`: Same-side risk schedule `(1.0, 1.0, 0.75, 0.50, 0.50)` (`max_open = 8`).
- `B4_1e_MAX_SAME_3_CAP6`: Hard cap `max_same_side = 3`, `max_open = 6` (up to `3L + 3S`).

### `B4-2` Legacy `score5` Cleanup & Anti-Chase Filter

- `B4_2a_TRAP_ONLY`: Drop `score5 >= 3` check; require strictly `V50 + R24 + retailTrapped + CTOI12M5 + Taker52`.
- `B4_2b_TRAP_OR_S4`: Require `retailTrapped == 1` OR `score5 >= 4` (unlocks trapped `LONG`s blocked by `isShort=0` while retaining high-score untraded shorts).
- `B4_2c_UNBLOCK_LONG_S2`: Keep `Rule C` on SHORTs; allow `LONG` with `score5 >= 2 && retailTrapped == 1`.
- `B4_2d_NO_CHASE_2ATR`: Add over-extension cap `|close - level| / atr <= 2.0` (plus neighbors `1.5` and `2.5` if promising).

### `B4-3` Universe Expansion Under Strict `BRKT3` Microstructure Gates

- `B4_3a_TOP5_SWING_50M`: Expand daily watchlist from Top-3 to point-in-time **Top-5 daily swing** (`metrics_plan["top5_swing_daily"]`, skip `< $50M` without backfilling rank 6; `glob_acc` from `base_glob_acc` fallback `metrics_1h` col 4; `CTOI12M5` from `metrics_1h` col 0).
- `B4_3b_TOP5_SWING_50M_MS3`: Same Top-5 swing with `max_same_side = 3`, `max_open = 5`.
- `B4_3c_TOP5_SWING_50M_TRAPONLY`: Top-5 swing + `B4_2a_TRAP_ONLY` + `max_same_side = 3`, `max_open = 5`.
- `B4_3d_TOP3_PLUS_TOP20_LIQ`: Union of Top-3 swing (`>= $50M`) and point-in-time Top-20 liquid (`>= $100M`, excl. BTC/stables), requiring stricter `Taker >= 0.56 / <= 0.44` on non-Top-3 Top-20 entries, `max_same_side = 3`, `max_open = 5`.
- `B4_3e_TOP20_LIQ_BRKT3`: Pure point-in-time Top-20 liquid (`>= $100M`) running `BRKT3` rules (`R24 + Rule C + CTOI12M5 + Taker52`), `max_open = 5`.

### `B4-4` Asymmetric Exits, High-WR Presets & Manual 2-Tier Conviction Sizing

- `B4_4a_ASYM_L3515_S32`: `LONG` uses `3.5×ATR / 1.5R`, `SHORT` uses `3.0×ATR / 2.0R`.
- `B4_4b_ASYM_L3175_S3225`: `LONG` uses `3.0×ATR / 1.75R`, `SHORT` uses `3.0×ATR / 2.25R`.
- `B4_4c_PRESET_3_175`: Canonical `BRKT3` at `3.0×ATR / 1.75R`.
- `B4_4d_PRESET_35_15`: Canonical `BRKT3` at `3.5×ATR / 1.5R`.
- `B4_4e_CONV_SIZE_TAKER`: Mean-preserving 2-tier manual risk (`1.25R` when `|tb_rat - 0.5| >= 0.05` AND `ctoi_12h >= 0.0`, else `0.85R`, scaled to exact `1.00R` mean risk).

### `B4-5` Untapped `1h` Microstructure & Live Intraday Macro Guards

- `B4_5a_WHALE_TICKET_100`: Require `avg_trade_size = qvol / trades >= 1.0 × median_72h(avg_trade_size)`.
- `B4_5b_WHALE_TICKET_125`: Require `avg_trade_size >= 1.25 × median_72h(avg_trade_size)`.
- `B4_5c_GLOB_ACC_VEL`: Require 12h `glob_acc` velocity moving _against_ breakout (`ga(t-1h) > ga(t-13h)` for SHORT, `<` for LONG; tested both fail-open on missing `t-13h` and fail-closed).
- `B4_5d_BTC4H_SHOCK`: Intraday `BTC 4h` shock guard: block `LONG` if `btc_ret_4h <= -0.025`, block `SHORT` if `btc_ret_4h >= +0.030`, block ALL if `btc_ret_4h <= -0.045`.
- `B4_5e_FUND_ANTISQUEEZE`: Block `SHORT` when trailing `24h` settled funding `<= -0.0008`, block `LONG` when `>= +0.0012`.

### Stacked `BRKT4` Candidates

Constructed strictly by combining ONLY individual `B4-1..B4-5` upgrades that independently improve `BRKT3` in **both** `H1` and `H2` (no cherry-picking failed components).

---

## 4. Group 2 — 7 Manual-Friendly Standalone Strategies (`1h` or `4h` Close, Fixed `SL/TP`)

### `M5a+` — Upgraded Taker Order-Flow Breakout (`1h`, All Liquid Coins)

- **Base (`M5a_BASE_LB48_TB60_100M`):** All non-BTC/non-stable perps with `yestQvol >= $100M`, `alt14 ±10%`, `1h` close crosses prior `48h` high/low, `qvol > 1.8× avg_qv24`, `tb_ratio >= 0.60 / <= 0.40`, `24h` CVD aligned, `3×ATR SL (2–12%)`, `2.0R TP`, `Cap5`, `24h` cooldown.
- **Frozen Upgrades:**
  - `M5a_WHALE125_100M`: Add `avg_trade_size >= 1.25 × median_72h`.
  - `M5a_WHALE150_50M`: Expand to `$50M+`, `tb >= 0.58 / <= 0.42`, require `avg_trade_size >= 1.50 × median_72h`.
  - `M5a_MS2_100M` & `M5a_MS3_100M`: Add `max_same_side = 2` / `3`.
  - `M5a_RR15_100M` & `M5a_RR175_100M`: `1.5R` / `1.75R` TP variants.
  - `M5a_WHALE125_MS2_RR20_100M`, `M5a_WHALE125_MS3_RR175_50M`, `M5a_MS2_RR175_100M`: Clean combined variants.
  - `M5a_BTC4H_GUARD_100M`: Add `BTC 4h` shock guard (`-2.5%` / `+3.0%` / `-4.5%`).

### `S-C1` — Concretum / Zarattini "Noise Area" `1h` Breakout

- For each UTC hour `h ∈ [1..23]`, `noise_band(d, h) = mean_{k=1..14}(|close(d-k, h) / open(d-k, 0) - 1|)` (using strictly prior completed 14 days).
- Upper = `open(d, 0) * (1 + mult * noise_band(d, h))`; Lower = `open(d, 0) * (1 - mult * noise_band(d, h))` (`mult = 1.0`).
- Trigger on first `1h` close crossing outside band (max 1 entry per side per coin-day), `tb_ratio >= 0.54 / <= 0.46`, `alt14 ±10%` regime, `2.5×ATR SL (2–10%)`, `Cap5`, `12h` cooldown.
- **Variants:**
  - `SC1a_NOISE_TOP20_RR20`: Top-20 liquid (`>= $100M`), `2.0R TP`, `36h` time stop.
  - `SC1b_NOISE_TOP20_RR15`: Top-20 liquid (`>= $100M`), `1.5R TP`, `36h` time stop.
  - `SC1c_NOISE_TOP5_TRAP`: Top-5 swing (`>= $50M`) + lagged `glob_acc` retail trap, `2.0R TP`, `36h` time stop.
  - `SC1d_NOISE_TOP20_VWAP_EXIT`: Top-20 liquid exiting dynamically when `1h` close crosses back across intraday UTC session VWAP, or `2.5×ATR` hard SL, or `23:00 UTC` close.

### `S-C3` — Confirmed Post-Pump Structure Breakdown Short ("Anti-Stycrypt" `1h`)

- **Universe:** All non-BTC/non-stable perps with `yestQvol >= $50M`; `not blockShort`.
- **Pump Precondition:** Trailing `72h` high-to-low run `>= +25%` (`max(hi[i-72:i]) / min(lo[i-72:i]) - 1 >= 0.25`) AND coin rose `>= +20%` from its `72h` low to a peak within the last `48h` (peak occurred in `[i-48 .. i-1]`, confirming active post-pump rollover rather than a stale crash).
- **Trigger:** `1h` close breaks below rolling `lb ∈ {12, 24}` low (`cl[i] < min(lo[i-lb:i])` & `cl[i-1] >= prev_lo`) WITH `tb_ratio <= 0.45`, `qvol >= 1.2 × avg_qv24`, AND anti-squeeze funding guard (`24h` settled funding `>= -0.0005`).
- **Exit:** `sl_pct = clamp(3.0 × atr14 / cl[i], 0.02, 0.12)`, `tp_pct = rr × sl_pct`, `Cap5`, `max_same_side = 3`, `48h` cooldown.
- **Variants:** `SC3a_PUMP25_LB12_RR15`, `SC3b_PUMP25_LB12_RR20`, `SC3c_PUMP25_LB24_RR15`, `SC3d_PUMP35_LB12_RR15`.

### `S-C4` — `1h` Liquidity Sweep / Stop-Hunt Reversal (`SFP` + OI-Flush + Retail Trap)

- **Universe:** Point-in-time `Top-20 liquid ∪ Top-5 swing` (`>= $50M`, full `metrics_1h` coverage); `alt14 ±10%` regime.
- **Sweep Trigger:** Against rolling `lb ∈ {24, 48}` prior high/low (`rh, rl`):
  - **SHORT:** `hi[i] > rh` & `cl[i] < rh` & `cl[i] < op[i]` & `(hi[i] - max(op[i], cl[i])) / (hi[i] - lo[i]) >= 0.35` & `glob_acc(t-1h) > 1.0`.
  - **LONG:** `lo[i] < rl` & `cl[i] > rl` & `cl[i] > op[i]` & `(min(op[i], cl[i]) - lo[i]) / (hi[i] - lo[i]) >= 0.35` & `glob_acc(t-1h) < 1.0`.
- **Exit:** `sl_pct = clamp(wick_dist / cl[i] + 0.5 × atr14 / cl[i], 0.02, 0.10)`, `tp_pct = rr × sl_pct`, `48h` time stop, `Cap5`, `24h` cooldown.
- **Variants:**
  - `SC4a_SFP24_TRAP_RR15`: `lb = 24h`, `rr = 1.5`.
  - `SC4b_SFP48_TRAP_RR15`: `lb = 48h`, `rr = 1.5`.
  - `SC4c_SFP24_TRAP_VOL_RR125`: `lb = 24h`, `qvol >= 1.5 × avg_qv24`, `rr = 1.25`.
  - `SC4d_SFP48_OIFLUSH_RR15`: `lb = 48h`, `6h` Contract OI change `<= +0.02` (exhausted sweep, no fresh breakout OI), `rr = 1.5`.

### `S-C5` — Extreme Funding Squeeze & Post-Settlement Unwind (`1h`)

- **`SC5a_NEGFUND_SQZ_RR20` & `SC5b_NEGFUND_SQZ_RR15` (Long-Only):** All `>= $50M` coins; trailing `24h` settled funding `<= -0.0008`; `1h` close crosses rolling `24h` high with `tb_ratio >= 0.58`, `qvol >= 1.5 × avg_qv24`, `avg_trade_size >= 1.25 × median_72h`, `not blockLong`. `3×ATR SL (2–12%)`, `2.0R / 1.5R TP`, `Cap5`, `24h` cooldown.
- **`SC5c_POSFUND_UNWIND_SHORT` (Short-Only):** Hours `h ∈ {0..3, 8..11, 16..19}` UTC (within 4h of an 8h funding settlement); last settled funding `>= +0.0005`; `1h` close breaks rolling `6h` low with `tb_ratio <= 0.44` and `not blockShort`. `2.5×ATR SL (2–10%)`, `1.5R TP`, `36h` time stop, `Cap5`, `24h` cooldown.

### `S-C7` — Upgraded `1h` Session Breakout (`00 / 07 / 13 UTC` 4h-ORB + `BRKT3` Microstructure)

- Opening Range = first `4` hourly bars `[S..S+3]`; scan next `12` hours `[S+4..S+15]` for first close break with `qvol >= 1.5 × avg_qv24`, lagged `glob_acc` retail trap, `Taker52`, and `CTOI12M5` (plus `no-OI` check on `00 UTC`). `2.5×ATR SL (2–10%)`, `2.0R` TP (`1.75R` neighbor), `36h` time stop, `Cap5`, `12h` cooldown.
- **Variants:** `SC7a_ORB00_TOP3_BRKT3`, `SC7b_ORB00_TOP5_BRKT3`, `SC7c_ORB13_US_TOP5_BRKT3`, `SC7d_ORB07_EU_TOP5_BRKT3`, `SC7e_MULTISESS_00_13_TOP5`.

### `S-C9` — `4h` Swing Microstructure Breakout (6 Checks/Day — Calm Manual Trading)

- Cleanly resampled `4h` UTC candles (`00/04/08/12/16/20 UTC`) from `klines_1h_full` (exact OHLC, summed `qvol`, `tb_qvol`, `trades`; gap-safe `SMA_ATR_4h(14)` with `24h` gap limit). Entry executes strictly on next `4h` bar open (`t + 4h`), exits checked on `1h` bars inside each `4h` window (conservative stop-first!).
- **Variants:**
  - `SC9a_4H_ALL100M_LB18_RR20`: All `>= $100M` coins, `72h` (`18×4h`) breakout, `4h` `tb_ratio >= 0.56 / <= 0.44`, `4h qvol >= 1.5 × avg_12_4h`, `avg_trade_size >= 1.15 × median_18_4h`, `2.5×ATR_4h SL (2–12%)`, `2.0R TP`, `Cap5`, `max_same_side = 3`, `24h` cooldown.
  - `SC9b_4H_ALL100M_LB30_RR20`: Same with `120h` (`30×4h`) breakout.
  - `SC9c_4H_TOP5_MICRO_RR20`: Top-5 swing (`>= $50M`) + lagged `glob_acc` trap + `CTOI12M5` + `4h` `Taker52`, `2.5×ATR_4h SL`, `2.0R TP`, `Cap5`, `max_same_side = 3`.
  - `SC9d_4H_TOP5_MICRO_RR15`: Same with `1.5R TP` (high-WR `4h` manual target).
  - `SC9e_4H_TOP20_MICRO_RR175`: Top-20 liquid (`>= $100M`) + lagged `glob_acc` trap + `CTOI12M5` + `4h` `Taker54`, `1.75R TP`, `Cap5`, `max_same_side = 3`.
