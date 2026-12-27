# Architecture

V-Signal runs a local Node.js server that monitors two independent Binance USDT-M perpetual futures strategies (**Brkt3** and **V5**), persists state in a private Firebase Firestore database, and pushes alerts via Firebase Cloud Messaging (FCM) to an Android Jetpack Compose app.

```text
Binance (REST + WS + Vision) ──> Node.js Server ⇄ Firestore ⇄ Android App
   │                                  └──> Cloud Messaging ──> Phone Alerts
   └────────────── live charts & ticker prices ──────────────> Android App
```

The server and phone never connect directly to each other. The server runs all strategy math, daily scans, history replays, and backtest delta syncs; the app renders Firestore documents and fetches live Binance chart candles and tickers directly for interactive display.

## Components

| Component          | Path        | Technology                                                    | Role                                                                                                                                                                   |
| ------------------ | ----------- | ------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Server**         | `server/`   | Node.js 24, TypeScript (native execution), `firebase-admin`   | Runs daily coin scans, 1m V5 checks, 1h Brkt3 checks, optional Brkt3 Demo/Live bot execution, per-coin 1y history replays, daily backtest sync, and FCM alert delivery |
| **Android App**    | `android/`  | Kotlin, Jetpack Compose, Material 3, Coroutines, Firebase SDK | Renders Coins, Coin Panel, Scan, Results (Live + Backtest + Forward Health + Alerts), Bot, and Settings for both Brkt3 and V5                                          |
| **Firebase Rules** | `firebase/` | Firestore Security Rules + Rules Unit Testing                 | Locks all client reads and writes to the single authenticated `owner` Google account                                                                                   |
| **Contracts**      | `contract/` | JSON fixtures (17 files)                                      | Shared schema verified by both `server/test/contract.test.ts` and `android/.../ContractTest.kt`                                                                        |
| **Scripts**        | `scripts/`  | TypeScript CLI scripts                                        | Developer ergonomics (`doctor`, `firebase:*`, `server:*`, `bot:*`, `app:*`, `brkt:reset`)                                                                              |

## Strategy Isolation

V5 and Brkt3 share the Binance client, WebSocket candle stream, and midnight UTC daily market scan (`scan/latest`), but stay completely isolated in state, storage, alerts, and error handling:

- **V5 pipeline:** `server/src/strategy/`, `server/src/results/`, `server/src/run/watcher.ts`, `server/src/run/coin-history.ts`
- **Brkt3 pipeline:** `server/src/brkt/` (`strategy.ts`, `watcher.ts`, `confidence.ts`, `levels.ts`, `trades.ts`, `history.ts`, `summary.ts`, `backtest-sync.ts`, `alerts.ts`, `documents.ts`, `settings.ts`)
- **Brkt3 Bot pipeline:** `server/src/bot/` (`bot.ts`, `binance-trader.ts`, `demo-engine.ts`, `sizing.ts`, `lot-rules.ts`, `health.ts`, `summary.ts`, `settings.ts`, `store.ts`, `types.ts`, `cli.ts`)

If Brkt3 encounters a storage or network error, `Server.runBrkt()` catches it in isolation so V5 checks, saves, and notifications continue uninterrupted.

## Firestore Data Model

| Collection or Document                                                                                                                           | Written By | Read By     | Purpose                                                                                                                                         |
| ------------------------------------------------------------------------------------------------------------------------------------------------ | ---------- | ----------- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| `config/settings`, `config/watchlist`                                                                                                            | App        | Server, App | V5 strategy settings, muted coins, and personal watchlist                                                                                       |
| `config/brktSettings`, `config/brktWatchlist`                                                                                                    | App        | Server, App | Brkt3 settings (preset, cap mode, risk, alerts) and personal watchlist                                                                          |
| `config/brktBotSettings`, `brktBotActions/{requestId}`                                                                                           | App        | Server, App | Brkt3 Bot settings (with emergency `enabled: false` update rule) and create-only queued actions (`CLOSE_POSITION`, `RESET_DEMO`, `UNLOCK`)      |
| `requests/rescan`, `requests/test`, `requests/testBrkt`                                                                                          | App        | Server      | On-demand daily rescan and test notification triggers                                                                                           |
| `devices/{id}`                                                                                                                                   | App        | Server      | Registered FCM device tokens                                                                                                                    |
| `scan/latest`, `scan/progress`                                                                                                                   | Server     | App         | Daily Binance USDT-M scan results, macro filters, and scan progress                                                                             |
| `live/coins`, `charts/{n}`, `alerts/{id}`, `trades/{id}`, `history/{symbol}`, `results/summary`, `results/backtestDelta`                         | Server     | App         | V5 live state, chart payloads, alerts, trades, 1y coin histories, summary, and daily backtest sync                                              |
| `live/brkt`, `brktCharts/{n}`, `brktAlerts/{id}`, `brktTrades/{id}`, `brktHistory/{symbol}`, `brktResults/summary`, `brktResults/backtestDelta*` | Server     | App         | Brkt3 live state, charts, alerts, active/shadow trades, 1y coin histories, summary, and per-cap backtest sync (`cap5`, `cap0`, `cap3`, `cap3s`) |
| `brktBot/status`, `brktBot/demoResults`, `brktBot/liveResults`, `brktBotDemoTrades/{id}`, `brktBotLiveTrades/{id}`, `brktBotAlerts/{id}`         | Server     | App         | Brkt3 Bot live/demo status, aggregated results, closed trade logs, and bot alert history                                                        |
| `memory/server`, `memory/v5Backtest`, `memory/brkt`, `memory/brktBacktest*`, `memory/brktBot`, `memory/brktBotLease`                             | Server     | Server      | Private server checkpoints and single-writer Live Bot lease for crash recovery and idempotent catch-up                                          |

## Bundled Backtests and Forward Health

- **Static binaries** in `android/app/src/main/res/raw/` ship full zero-survivorship trade histories (`brkt_backtest_3_2.bin`, `brkt_backtest_3_175.bin`, `brkt_backtest_35_15.bin` in `BK3` multi-cap format through `2026-12-24`; `v5_backtest_binance.bin` in `V52` format through `2026-12-22`).
- **Daily delta sync** (`BrktBacktestSync` and `V5BacktestSync`) appends each newly completed UTC day to Firestore, and the Android app merges the static binary with the Firestore delta seamlessly.
- **Forward Health** (`StrategyHealth.kt`) continuously compares live post-cutoff performance against bundled static baselines (win rate z-test, Wilson break-even bound, drawdown multiples `1.0x` and `1.5x`, and funding drag) and reports `Too early`, `Healthy`, `Watch`, or `Failing`.

## Local Runtime Storage (`.local/`)

Everything under `.local/` is gitignored and local to the host computer:

- `.local/keys/service-account.json` - Firebase Admin credentials
- `.local/bot-pending.json` - Write-ahead journal for in-flight Live Bot entries so crash recovery can arm missing SL orders
- `.local/logs/server-YYYY-MM-DD.log` - Daily rotating server logs (kept for 14 days)
- `.local/history/` - 1-minute Binance Vision archive zips for V5 history replays (pruned after 3 inactive days)
- `.local/backups/` - Pre-reset Firestore snapshots created by `npm run brkt:reset -- --apply`
- `.local/releases/` - Local signed APK builds
- `.local/market_data/` - Consolidated offline Binance and Bybit historical datasets for strategy research
