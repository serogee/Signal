# Pre-registered live test: Brkt3 (`BRKT3_G_NOBR_CTOI`)

Frozen cutoff: `2026-12-24T23:59:59Z`. Only live `Brkt3` trades opened strictly after this timestamp count.
Frozen specification: [docs/strategies/brkt3-spec.md](brkt3-spec.md).

This forward audit plan is written before running `Brkt3` on live capital. Nothing in the pass criteria, parameter locks, or test definitions may be retuned while trades accumulate.

## Locked Strategy Parameters (No Mid-Test Tuning)

- Strategy version: `strategyVersion === 3` (`BRKT3_G_NOBR_CTOI`).
- Universe & list: Binance USDT-M perpetuals, Top-3 daily volatile picks (`volCoins = 3`, `spikeCoins = 0`) ranked by `(H - L) / C` from the `>= $20M` pool.
- Hard gates: `V50_SKIP` (`yestVolume >= $50M`, no backfill), rolling 24-hour breakout levels (`R24`), `Rule C` (`score >= 4 || (score == 3 && retailTrapped)`), 12-hour Contract OI `>= -5.0%` (`CTOI12M5`, fail-closed), and breakout-bar aggressive taker share `>= 52%` (`Taker52`, fail-closed).
- Stops, cap, and macro filters: `3x ATR(14) / 2R` default preset (`minSl = 2%`, `maxSl = 12%` locked), `maxOpen = 5`, `altFilter = true` (`10%` 14d mean), `btcFilter = true` (`-5%` 7d), `btcRiseFilter = false`.

## Reference Static Backtest (`2022-01-01` to `2026-12-24`, `3_2 MED+`)

| Metric                            | Reference Value |
| :-------------------------------- | --------------: |
| Closed trades (`N`)               |             964 |
| Wins (`W`)                        |             429 |
| Win rate (`p0`)                   |          44.50% |
| Break-even win rate (`BE`)        |          33.91% |
| Net R (after 12/20 bps + funding) |        +304.51R |
| Average Net R per trade           |        +0.3159R |
| Flat max drawdown (`MaxDD`)       |          15.47R |
| Green months                      |         47 / 60 |
| Green years                       |           5 / 5 |

## Qualifying Trades

- Closed records in `brktTrades/{id}` with `strategyVersion === 3`, `closedAt !== null`, `openedAt > 2026-12-24T23:59:59Z`, `pick.kind !== 'watched'`, and matching the active preset (`atrMult = 3`, `rr = 2`).
- Primary performance metrics use realized active trades (`shadow !== true`) at flat 1x R (`brktNetR = priceR + fundingR`).
- Gate-lift diagnostics include shadow-logged `Brkt3` rejects (`shadow === true`, `strategyVersion === 3`) carrying `rejectReasons`.

## Interim Forward Health Monitoring (Automatic in App)

Matches `StrategyHealth.kt` on Backtest Results (`Since cutoff` window):

- **`N < 30`:** `Too early` (no statistical action; continue normal operation).
- **`Watch` (`N >= 30`):** One-sided z-test against `p0 = 44.50%` has `p < 0.05`, OR window drawdown `>= 1.0x` static MaxDD (`15.47R`), OR funding drag erases net profit (`avgNetR <= 0` and `avgFundingR <= -0.05R` while `priceWr >= 40.5%`). Action: review execution slippage and funding; optionally halve risk.
- **`Failing` (`N >= 80`):** 95% Wilson upper bound of live win rate drops below break-even (`33.9%`) with `p < 0.01`, OR window drawdown reaches `>= 1.5x` static MaxDD (`23.21R`). Action: pause live trading and audit data/execution parity.

## Primary Pre-Registered Evaluation (`N >= 250`)

Runs once when at least **250** qualifying closed active `Brkt3` trades have accumulated after `2026-12-24T23:59:59Z`:

1. **Live edge survival:**
   - Realized cumulative Net R is positive (`> 0R`).
   - 95% Wilson lower bound on live win rate exceeds `33.91%` break-even.
   - One-sided z-test against the `44.50%` backtest win rate does not reject at `p < 0.01`, and realized MaxDD remains below `1.5x` static MaxDD (`23.21R`).
2. **Gate-lift verification (active vs. shadow-rejected `Brkt3` breakouts):**
   - Compare mean flat 1x Net R of active `Brkt3` trades against closed shadow-rejected breakouts (`VOL50`, `RULE_C`, `OI_12H`, `TAKER_52`) using a two-sided 10,000-trial permutation test (random seed `20261224`).
   - Report per-gate breakdown (`VOL50`, `RULE_C`, `OI_12H`, `TAKER_52`) and confidence-tier lift (`HIGH` vs. `MED` vs. `LOW` via `allByTier`, which excludes non-confidence gate rejects).
   - No individual gate is removed or retuned unless a post-audit decision is separately documented and pre-registered.
