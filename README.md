<h1 align="center">
  <img src=".github/assets/signal-header.svg" alt="V-Signal" width="310" height="80" />
</h1>

<p align="center">
  <a href="#development">
    <img src="https://img.shields.io/badge/Node.js_24-5FA04E?style=for-the-badge&amp;logo=nodedotjs&amp;logoColor=white" alt="Node.js 24" />
    <img src="https://img.shields.io/badge/TypeScript-3178C6?style=for-the-badge&amp;logo=typescript&amp;logoColor=white" alt="TypeScript" />
    <img src="https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&amp;logo=kotlin&amp;logoColor=white" alt="Kotlin" />
    <img src="https://img.shields.io/badge/Jetpack_Compose-4285F4?style=for-the-badge&amp;logo=jetpackcompose&amp;logoColor=white" alt="Jetpack Compose" />
    <img src="https://img.shields.io/badge/Firebase-DD2C00?style=for-the-badge&amp;logo=firebase&amp;logoColor=white" alt="Firebase" />
    <img src="https://img.shields.io/badge/Android_8%2B-3DDC84?style=for-the-badge&amp;logo=android&amp;logoColor=20251C" alt="Android 8 and later" />
  </a>
</p>

V-Signal watches two systematic Binance USDT-M futures setups (**Brkt3** and **V5**) on a self-hosted Node.js server and delivers live trade signals, charts, forward-health tracking, and an optional **Brkt3 Binance Bot** (Demo and Live USD-M Futures execution) to an Android phone. V5 is strictly signal-only; Brkt3 works signal-only or with Demo Bot using no API keys, and optionally executes Live Bot orders using local Binance API keys in `.env`.

**[Download the latest release](https://github.com/serogee/Signal/releases/latest)** | [Setup guide](docs/SETUP.md) | [Strategies and research](docs/research/README.md) | [Release notes](releases)

This README describes the current source. Check each release's notes for the features included in its APK.

## 📑 Contents

- [🚀 1. Quick start](#quick-start)
- [📱 2. Demo](#demo)
- [📈 3. About the strategies](#about-the-strategies)
- [✨ 4. Features](#features)
- [🔒 5. Privacy and security](#privacy-and-security)
- [🛠️ 6. Development](#development)
- [💬 7. Contact and support](#contact-and-support)

<a id="quick-start"></a>

## 🚀 1. Quick start

```text
Binance ──> Server ⇄ Firestore ⇄ App
   │           └──> Cloud Messaging ──> alerts on the phone
   └── candles and live prices ───────> App
```

1. Clone the repository and check your environment:

   ```powershell
   npm install
   npm run doctor
   ```

2. Configure your own free-tier Firebase project, save `.local/keys/service-account.json` and `android/app/google-services.json`, then publish rules and start the server:

   ```powershell
   npm run firebase:deploy
   npm run server:run
   ```

3. Build or install the Android APK from [GitHub Releases](https://github.com/serogee/Signal/releases), sign in with Google, and grant your account owner access:

   ```powershell
   npm run firebase:owner -- you@gmail.com
   ```

4. In the app, open **Settings > Phone setup**, enable notifications, and send a test alert.

V-Signal requires **Android 8.0 (API 26) or later** for the phone app and **Node.js 24+** for the local server. See [docs/SETUP.md](docs/SETUP.md) for full Firebase, Windows startup, and release signing instructions.

<a id="demo"></a>

## 📱 2. Demo

Screenshots below are rendered directly from the app's automated UI suite (`android/app/src/test/screenshots/`).

<table>
  <tr>
    <td align="center" width="33%">
      <img src="android/app/src/test/screenshots/brkt-coins.png" alt="Brkt3 Coins screen" width="240" /><br />
      <sub><strong>Brkt3 Coins</strong> - daily picks, macro regime bar, and strategy switcher</sub>
    </td>
    <td align="center" width="33%">
      <img src="android/app/src/test/screenshots/brkt-panel-enter-now.png" alt="Brkt3 Coin panel with Enter now" width="240" /><br />
      <sub><strong>Brkt3 Coin Panel</strong> - live funding, OI and taker gates, and Enter now sizing</sub>
    </td>
    <td align="center" width="33%">
      <img src="android/app/src/test/screenshots/brkt-results-live-heatmap.png" alt="Brkt3 Results heatmap" width="240" /><br />
      <sub><strong>Unified Results</strong> - UTC calendar heatmap, equity curve, and range filters</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="android/app/src/test/screenshots/brkt-trade-snapshot.png" alt="Brkt3 Trade snapshot sheet" width="240" /><br />
      <sub><strong>Trade Snapshot</strong> - entry-anchored TP/SL chart with confidence and gate breakdown</sub>
    </td>
    <td align="center" width="33%">
      <img src="android/app/src/test/screenshots/coins.png" alt="V5 Coins screen" width="240" /><br />
      <sub><strong>V5 Coins</strong> - Trend Magic checks, open trade progress bars, and watched coins</sub>
    </td>
    <td align="center" width="33%">
      <img src="android/app/src/test/screenshots/brkt-alerts.png" alt="Brkt3 Alerts screen" width="240" /><br />
      <sub><strong>Alerts</strong> - isolated strategy alert feed with entry, TP, SL, and forming events</sub>
    </td>
  </tr>
</table>

<a id="about-the-strategies"></a>

## 📈 3. About the strategies

Not financial advice. Both strategies are backed by zero-survivorship historical simulations that include delisted Binance USDT-M perpetual contracts, realistic fee/slippage costs, and exact settled funding where applicable. V5 is strictly signal-only; Brkt3 supports signal-only tracking, virtual Demo Bot simulation, and optional self-hosted Live Bot execution.

| Property             | **Brkt3** (Primary)                                                                                                                        | **V5** ("On the Cross")                                                         |
| -------------------- | ------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------- |
| **Timeframe**        | 1h closed bars (`:00 UTC`, forming alert at `:50`)                                                                                         | 1m entries aligned with 15m (or 30m / 1h) Trend Magic and MACD                  |
| **Daily universe**   | Top-3 volatile USDT-M perps (`>= $20M` rank pool), skipping `< $50M` (`V50_SKIP`, no rank-4 backfill)                                      | `2+2` (or `2+1`) daily volatility + volume-spike coins (`>= $20M`)              |
| **Entry trigger**    | Rolling 24h (`R24`) high/low breakout at closed 1h bar                                                                                     | 1m Trend Magic / MACD alignment after higher-timeframe cross                    |
| **Quality gates**    | 5-point Rule `C` (`MED+` default), 12h Contract OI `>= -5%`, breakout taker share `>= 52%`                                                 | Four live indicator checks + 2% Almost-ready early warning                      |
| **Macro filters**    | Locked: block both on `BTC 7d < -5%`, block side on `Alt14 <= -10%` / `>= +10%` (`BTC 30d` off)                                            | Configurable: `Alt14`, `BTC 7d` drop, and `BTC 30d` rise                        |
| **Stops and caps**   | ATR(14) presets (`3x / 2R` default, `3x / 1.75R`, `3.5x / 1.5R`; `2%-12%` clamped SL), `3L+3S` default cap (`Off / 3 L/S / 5 L/S / 3L+3S`) | Fixed `4%` SL / `8%` TP default (configurable), one open trade per coin         |
| **Bundled backtest** | 5y (`2022-01-01` to `2026-12-24`, `3_2 MED+`): `964` trades, `44.50%` WR, `+304.51R`, `15.47R` MaxDD, `5/5` green years                    | 6y (`2021-01-01` to `2026-12-22`, `V52` trade-level bundle for `2+2` and `2+1`) |

### Backtest sync and Forward Health

- The Android app bundles zero-survivorship historical binaries (`BK3` for Brkt3 across all cap modes and presets, `V52` for V5) covering 686 Binance USDT-M contracts including delisted coins.
- Each UTC day, the server automatically steps completed shadow backtest books forward into Firestore (`brktResults/backtestDelta*` and `results/backtestDelta`) so Backtest Results stay current without rebuilding the app.
- **Forward Health** compares live post-cutoff performance against static backtest expectations (win rate z-test, Wilson break-even bound, drawdown multiples `1.0x` / `1.5x`, and funding drag) and flags `Healthy`, `Watch`, or `Failing` automatically.

Read the frozen strategy specifications, pre-registered forward audits, and complete clean-room research history:

- [Brkt3 production specification](docs/strategies/brkt3-spec.md) and [Brkt3 forward audit](docs/strategies/brkt3-forward-audit.md)
- [V5 strategy specification](docs/strategies/v5-spec.md) and [V5 forward audit](docs/strategies/v5-forward-audit.md)
- [Research index and audit reports](docs/research/README.md) (Brkt2 to Brkt3 evolution, blind Bybit validation, adversarial forensics, Brkt4 candidates, and rejected ideas)

<a id="features"></a>

## ✨ 4. Features

### Dual-strategy server and daily scanner

- Runs **Brkt3** and **V5** in isolated loops so a failure in one strategy never disrupts the other.
- Scans all active Binance USDT-M perpetuals at `00:00:30 UTC`, calculates macro market regimes (`BTC 7d`, `BTC 30d`, `Alt14`), and tracks personal watchlists separately from strategy caps.
- Streams live candles over Binance WebSockets with REST gap healing, Binance clock-offset synchronization, and automatic outage catch-up on restart.
- Replays per-coin 1-year trade history using Binance Vision archives and REST metrics.

### Android app and interactive coin panels

- Switch between **Brkt3** and **V5** from the Coins header with strategy-aware tabs, alerts, results, and settings.
- Slide up any coin for a dynamically sized preview or expand to a full chart with draggable zoom, entry/SL/TP lines, live funding countdown strips, and one-tap deep links to Binance and TradingView.
- Built-in order calculator with 1R risk sizing, position size, estimated liquidation, and **Enter now** late-entry pricing with pullback and freshness guards.
- Drag-to-dismiss sheets, copy-price toasts, and per-coin mute toggles.

### Brkt3 Binance Bot (optional)

- Switch between **Demo Bot** (real Mainnet prices and funding on an editable virtual USDT balance, zero keys required) and **Live Bot** (Binance USD-M Futures Isolated margin via local `.env` API keys) directly from the **Bot** tab.
- Supports `% Balance` (`0.5%` to `2.0%`) or Fixed USDT risk with a `$0.65` minimum floor, `1x` to `5x` Isolated leverage (`4x` default), `STOP_MARKET` Algo stop-losses (`MARK_PRICE`, `closePosition=true`), `LIMIT` or `MARKET` take profits, Strategy Sync or independent overrides, and one-tap manual close.
- Built-in safeguards: `BOT_MAX_RISK_USD` server-side risk cap, freshness and SL-relative price drift gates, write-ahead crash recovery and orphan adoption, multi-host Firestore lease, and auto-locks on Failing Forward Health or rolling `-5R / 24h` and `-12R / 7d` drawdown.

### Unified Live and Backtest Results

- Inspect Live and Backtest results side by side with UTC daily/monthly heatmaps, interactive tap-to-filter ranges, equity curves, split breakdowns, monthly-grouped trade histories, integrated Alerts, and a 4-way Brkt3 source filter (`All`, `Paper`, `Demo`, `Live`).
- Tap any closed trade (Live, Backtest, or Coin History) to open an entry-anchored **Trade Snapshot** sheet with confidence checks and Brkt3 OI/taker gate readings.
- Monitor real-time strategy drift on Backtest Results with the always-visible **Forward Health** card.

### Alerts, custom tones, and updates

- Isolated Firebase Cloud Messaging channels with custom generated tones (`Chime`, `Drop`, `Low`, `Pulse`, `Rise`, `Sink`, `Sparkle`, `Tap`) for entries, forming `:50` alerts, moves, removals, take profits, stop losses, and offline warnings.
- Action buttons on notifications copy prices directly to the clipboard without opening a heavy screen.
- Check for new signed APKs from **Settings > Version** and install updates directly from GitHub Releases.

<a id="privacy-and-security"></a>

## 🔒 5. Privacy and security

- **Optional local Binance API keys.** Signal-only mode and Demo Bot use public market data only and need no API keys. Live Bot reads `BINANCE_API_KEY` and `BINANCE_API_SECRET` strictly from your local gitignored `.env` file (never stored in Firestore or the Android app; keep Withdrawals OFF and IP restriction ON).
- **Self-hosted server.** All strategy math, order execution, candle caches, and logs stay on your own computer.
- **Private single-owner Firebase project.** Firestore security rules ([firebase/firestore.rules](firebase/firestore.rules)) lock every read and write to your own Google account's `owner` custom claim.
- **Secrets stay local and gitignored.** `.env`, `.local/keys/service-account.json`, `android/app/google-services.json`, signing keystores, and local market datasets are excluded by [.gitignore](.gitignore).
- **On-demand updates.** Update checks only contact GitHub Releases when requested.

### Android permissions and external endpoints

| Access or Endpoint             | Purpose                                                                                                        |
| ------------------------------ | -------------------------------------------------------------------------------------------------------------- |
| `INTERNET`                     | Connect to Firebase (Auth, Firestore, Cloud Messaging), Binance public chart/ticker APIs, and GitHub Releases. |
| `POST_NOTIFICATIONS`           | Deliver strategy signal alerts, forming warnings, and server-offline notifications.                            |
| `REQUEST_INSTALL_PACKAGES`     | Open Android's package installer when downloading an in-app update from GitHub Releases.                       |
| Firebase Auth (Google Sign-In) | Authenticate the single authorized owner account against your private Firestore instance.                      |

<a id="development"></a>

## 🛠️ 6. Development

### Requirements

- **Node.js 24+** (native TypeScript execution, no build step for the server).
- **Java 21** (for Firebase emulators and Android Gradle builds).
- **Android SDK** (`compileSdk 37`, `targetSdk 36`, `minSdk 26`) and the included **Gradle 9.9.1** wrapper (`android/gradlew`).
- **Git** and **GitHub CLI (`gh`)** for pull requests and releases.

Android dependency versions are managed in [android/gradle/libs.versions.toml](android/gradle/libs.versions.toml). Server and root tooling dependencies are in [package.json](package.json) and [server/package.json](server/package.json).

### Build and run

```powershell
git clone https://github.com/serogee/Signal.git
cd Signal
npm install
npm run doctor
```

Run against local Firebase emulators during development:

```powershell
# Terminal 1
npm run firebase:emulators

# Terminal 2
npm run server:dev
```

Build and install the Android app on a connected device or emulator:

```powershell
npm run app:dev
```

Or build the debug APK directly with Gradle:

```powershell
cd android
.\gradlew.bat :app:assembleDebug
```

### Checks

Run all server formatting, type, unit, and Firestore rules checks (matching CI):

```powershell
npm run check
```

Run Android unit tests, Roborazzi visual checks, lint, and debug build:

```powershell
cd android
.\gradlew.bat :app:verifyRoborazziDebug :app:lintDebug :app:assembleDebug
```

See [docs/development.md](docs/development.md) for the full command reference, contract fixture workflow, Roborazzi screenshot updates, and release process. Architecture details live in [docs/architecture.md](docs/architecture.md), and version changelogs live in [releases/](releases).

<a id="contact-and-support"></a>

## 💬 7. Contact and support

For bug reports, questions, or ideas, [open a GitHub issue](https://github.com/serogee/Signal/issues).

When reporting an issue, include the app version, Android version and phone model, whether the issue affects **Brkt3** or **V5**, reproduction steps, and any relevant server log excerpt from `.local/logs/`. Review logs before posting and never share `.local/keys/service-account.json` or `google-services.json`.
