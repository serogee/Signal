# Plan

> **Historical note:** This document captures the initial v0.1 build plan, phase log, and V5 screen design decisions. For up-to-date documentation covering both **Brkt3** and **V5**, see [docs/architecture.md](architecture.md), [docs/development.md](development.md), [docs/strategies/](strategies/brkt3-spec.md), and [docs/research/README.md](research/README.md).

A server watches the V5 "on the cross" setup on Binance USDT-M futures. Firebase carries the results to an Android app, which shows the coins and sends alerts. The app never places orders, and nothing uses a Binance API key.

- **Strategy rules:** [reference/V5 Android app handoff.md](../reference/V5%20Android%20app%20handoff.md), sections 3 to 5. Section 2 below lists what we changed.
- **Design:** [docs/design](design/README.md) holds the approved screens. The app matches them exactly, and **nothing that differs from them is built without your OK**.

## 1. How it fits together

```
Binance ──> Server ⇄ Firestore ⇄ App
   │           └──> Cloud Messaging ──> alerts on the phone
   └── candles for the big chart ─────> App
```

The app and the server never connect to each other. The server does every calculation, and the app only displays the results.

| Part     | Choice                                                                                 |
| -------- | -------------------------------------------------------------------------------------- |
| Server   | Node 24, TypeScript run directly (no build step), `firebase-admin`                     |
| Runs on  | The laptop, all the time. Cloud Run later with the same code                           |
| Firebase | Free Spark plan, no card: Firestore, Cloud Messaging, Google sign-in                   |
| App      | Kotlin, Jetpack Compose, min SDK 26, `io.github.serogee.signal`, same versions as Hive |
| Charts   | All drawn in Compose to match the previews. The big chart can be dragged and zoomed    |

## 2. What differs from the handoff

| Handoff                                    | Now                                                                    | Why                                                    |
| ------------------------------------------ | ---------------------------------------------------------------------- | ------------------------------------------------------ |
| The phone does all the work                | The server does                                                        | HyperOS stops long-running apps                        |
| Trigger looks at the first 3 s of a minute | Each closed candle is also compared with the order level before it     | A touch later in the minute was missed                 |
| A coin can be armed again at any time      | One trade per coin at a time, as in the backtest and the helper        | Extra trades add risk and would not match the backtest |
| Entry moves are only logged                | Silent **Move order** alert, above 0.05% from the last announced entry | An order at an old price loses the edge                |
| Cancel only when a check fails             | Also when the side becomes blocked or the coin leaves the list         | The order would stay on Binance                        |
| Fixed 1m and 15m                           | The bigger time frame can be changed (section 11)                      | Only tested pairs are offered                          |
| No results                                 | Results by day, week, and month                                        | Counts signals only                                    |
| Extra settings                             | No quiet hours or data-use counter                                     | The phone no longer polls all day                      |

## 3. Repository

```
Signal/
├─ .local/                 keys, logs, and emulator data. Ignored by Git
├─ package.json            all commands, run from the root
├─ firebase.json           emulator settings
├─ firebase/               Firestore rules and their tests
├─ contract/               sample Firestore documents, tested by the server and the app
├─ docs/                   this plan, and design/ with the approved screens
├─ reference/              handoff, browser scanner, Pine helper
├─ releases/               notes for each version, such as 0.1.0.md
├─ scripts/                TypeScript behind the longer commands
├─ server/
│  ├─ src/
│  │  ├─ main.ts           watch, scan, check, http
│  │  ├─ settings.ts
│  │  ├─ strategy/         indicators, four checks, alerts
│  │  ├─ scan/             2 + 2 list, market filters
│  │  ├─ results/          open trades, wins and losses, statistics
│  │  ├─ binance/          requests, candle cache
│  │  ├─ firebase/         reading, saving, sending
│  │  └─ run/              minute loop, one check, web endpoint
│  ├─ test/
│  └─ test-firebase/        tests that need the emulator
├─ android/                its own Gradle build, with app/
└─ .github/workflows/
```

## 4. Commands

The same flow as Hive, with `npm run` in place of `.\run`. Options go after `--`. Scripts are TypeScript, print `== step` headings, and end a failure with one clear `Stopped:` line.

| Command                                            | What it does                                                   | Phase |
| -------------------------------------------------- | -------------------------------------------------------------- | ----- |
| `npm run doctor`                                   | Checks Node, Java, the Android SDK, adb, gh, and the key files | 0     |
| `npm run check`                                    | Format, types, and all server tests, as CI runs them           | 0     |
| `npm run format`                                   | Formats the code                                               | 0     |
| `npm run server:scan`                              | Prints today's coin list                                       | 1     |
| `npm run server:check`                             | Checks the coins once and prints them                          | 1     |
| `npm run server:compare`                           | Compares the server with the browser scanner on live prices    | 1     |
| `npm run server:dev`                               | Runs the server against the emulators and restarts on changes  | 1, 3  |
| `npm run server:run`                               | Runs the real server                                           | 3     |
| `npm run server:stop`                              | Stops the server that runs on this computer                    | 3     |
| `npm run firebase:emulators`                       | Starts a local Firestore and sign-in                           | 2     |
| `npm run firebase:deploy`                          | Publishes the Firestore rules                                  | 2     |
| `npm run firebase:owner -- <email>`                | Gives one Google account access, after its first sign-in       | 2     |
| `npm run server:alert -- <type>`                   | Sends a sample alert to the phone                              | 3     |
| `npm run server:install` (`-- --remove`)           | Starts the server when you sign in to Windows                  | 3     |
| `npm run app:dev`                                  | Builds a fast app, and opens it on the connected phone         | 4     |
| `npm run app:build`                                | Runs the app tests and builds the debug APK                    | 4     |
| `npm run app:pictures`                             | Takes the screenshots again after an approved change           | 4     |
| `npm run app:tones`                                | Writes the alert tones again after a change                    | 5     |
| `npm run app:release -- --setup-key` / `<version>` | Makes the signing key once / publishes a signed release        | 9     |
| `npm run server:docker`                            | Runs the server image locally                                  | 10    |
| `npm run server:deploy`                            | Deploys to Cloud Run                                           | 10    |

## 5. Firestore

One owner, so the paths are flat.

| Document           | Written by | Contents                                                                                                                                                                                                                                                                                                                                                               |
| ------------------ | ---------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `live/coins`       | Server     | Last check time, market filters, and each coin: side, price, entry, when its trade opened, price step, checks, mini charts, and which `charts` document it is in                                                                                                                                                                                                       |
| `charts/{n}`       | Server     | Trend Magic, MACD, and signal lines for the last 300 candles of both time frames, 4 coins in each document. `charts/1` is Today's list                                                                                                                                                                                                                                 |
| `scan/latest`      | Server     | Counts, picked coins, next coins, and every coin that can be added                                                                                                                                                                                                                                                                                                     |
| `results/summary`  | Server     | Finished numbers for day, week, and month                                                                                                                                                                                                                                                                                                                              |
| `history/{symbol}` | Server     | Break-even, and every signal of the coin in the last year with its start and end, also from days when it was not in the list                                                                                                                                                                                                                                           |
| `scan/progress`    | Server     | How far the scan is that the app asked for, and how it ended                                                                                                                                                                                                                                                                                                           |
| `trades/{id}`      | Server     | Each triggered signal: entry, stop, target, time frames, how the coin was picked (such as spike 2), risk in dollars, outcome. Also `hoursSinceCross` and `hoursSinceNear1pct` (a number or null) with `crossTimeFrame`, and `inputs`: what was known when the order was placed, recorded to test a confidence score later. The server keeps 91 days of trades for them |
| `alerts/{id}`      | Server     | Alert history. The server deletes entries after 30 days                                                                                                                                                                                                                                                                                                                |
| `memory/{name}`    | Server     | Each coin's last state, so a restart sends nothing twice. The app cannot read it                                                                                                                                                                                                                                                                                       |
| `config/settings`  | App        | Time frames, risk per trade, stop loss, take profit, filters, coins a day, alert switches, muted coins                                                                                                                                                                                                                                                                 |
| `config/watchlist` | App        | Coins added by hand                                                                                                                                                                                                                                                                                                                                                    |
| `requests/{name}`  | App        | `rescan`: when **Scan again** was last pressed. `test`: when **Send test alert** was                                                                                                                                                                                                                                                                                   |
| `devices/{id}`     | App        | The address that alerts are sent to                                                                                                                                                                                                                                                                                                                                    |

- **Rules:** only a signed-in account marked as owner can read. It can write only the last four rows, and the values are checked. Everyone else is refused. The mark is set by `firebase:owner`, so no email address is in the code.
- **Free limits:** 20,000 writes and 50,000 reads a day, and 10 GiB of downloads a month.
  - **Writes:** `live/coins`, `memory/server`, and each `charts` document are written every minute. That is about 4,300 a day with Today's list alone and 11,500 with all 24 coins. Trades, alerts, scans, and results add fewer than 500.
  - **Reads:** one document a minute while the app is open, two while a coin panel is open.
- **The prices in Coins come straight from Binance**, every 3 seconds while that screen is open. They change the price, the percent, and the bar. The status, checks, and entry still come from the server once a minute. Without an answer from Binance, the rows show the price of the last check.
  - One request has every coin. It is about 11 KB, or 13 MB an hour, and uses 40 of the 2,400 that Binance allows a minute.
- **Chart data is loaded only for the coin you open.** One document for all 24 coins would be 480 KB, or about 29 MB an hour if the app followed it all the time. Instead:
  - The app listens to `live/coins` while it is on screen, and to nothing in the background.
  - Pressing a coin starts listening to its `charts` document, about 80 KB. Closing the panel stops it. An hour with a panel open is about 5 MB.
  - One document per coin would be smaller still, but 24 coins would need about 35,000 writes a day, over the free limit.
- **Document size:** Firestore allows 1 MB per document and indexes every number in a list. The lines are limited to 300 candles and saved as packed bytes, about 20 KB per coin. The server still calculates them from 3,000 candles, because Trend Magic needs that history to match.
- **Contract:** the server tests write the files in `contract/`, and the app tests read the same files. A change on one side that breaks the other fails CI.

## 6. Server logic

**Every minute, 3 seconds after it starts**, using Binance's clock:

1. Read new candles for each coin. The first read loads 3,000 candles of the current time frame and 500 of the bigger one. Later reads only ask for what is new.
2. Find the side and entry from Trend Magic, and run the four checks on closed candles.
3. Apply the market filters:
   - **Altcoins:** an average rise of 10% or more in 14 days stops shorts, and a fall of 10% or more stops longs.
   - **BTC drop:** a fall of more than 5% in 7 days stops both sides.
   - **BTC rise:** a rise of more than 15% in 30 days stops longs. Shorts go on, because nothing showed that they do worse then.
4. Follow open trades to a win or loss.
5. Compare with the last known state and list the alerts. A coin with an open trade gets none.
6. Save to Firestore, then send the alerts.

If the laptop was asleep, the next check goes through every candle it missed.

**The last year of each coin**

- When a coin joins the list, the server replays the strategy on its one-minute candles of the last year, with the same code as the live checks and the settings in use. After that, each check adds the newest candle.
- The old candles come from the files on `data.binance.vision`, which do not count toward Binance's request limit. They are kept in `.local/history`, about 20 MB for each coin, until a coin was away for 3 days.
- A replay takes about 15 seconds the first time, in its own thread, one coin at a time. A change of the stop, target, filters, or bigger time frame starts it again for every coin.
- The market filters are applied with the numbers of each day.

**Alerts**, worded as in the approved screens

| Alert        | Sent when                                                                    | Sound            | If the phone is offline |
| ------------ | ---------------------------------------------------------------------------- | ---------------- | ----------------------- |
| Place order  | All four checks pass and the side is allowed                                 | Yes, pops up     | Shown if it still waits |
| Move order   | The entry moved more than 0.05% since the last alert                         | Silent           | Dropped after 2 min     |
| Remove order | A check fails, the side is blocked, or the coin leaves the list              | Yes              | Kept for a day          |
| Triggered    | The price touched the order                                                  | Loudest, pops up | Kept for a day          |
| Almost ready | One check is missing and the price is within 2% of the entry, about 29 a day | Yes              | Dropped after 2 min     |

The Alerts screen also lists **New list** after each daily scan. It sends no notification.

Each coin has one notification, which newer alerts replace. Each alert has a number, so a late one never covers a newer one.

Move and Almost ready alerts are dropped after 2 minutes, because an old price is no use. In a 60-day check, 69% of the orders that filled did so within 2 minutes. The app also checks the age of an alert before showing it.

An order can wait much longer than 2 minutes. So a Place order alert that comes later, up to a day, makes the app ask for the last check of the server. When the order still waits, the alert shows with its sound and the prices of now. Otherwise it is dropped.

**One trade per coin**

- A trigger opens a trade. Until its stop or target is hit, that coin sends no order alerts and shows **In trade**.
- When the trade closes, the coin can be armed again at the close of that same candle. There is no cooldown, which tested worse.
- The app cannot know whether you took the trade, so a signal you skipped also keeps the coin quiet until it closes.

**Daily, at 00:00:30 UTC (8:00 AM Manila):** rebuild the 2 + 2 list and the market filters from yesterday's finished candles. If the server was off at that time, it scans as soon as it starts. A scan with missing coins is retried, not saved as complete.

**Changing settings:** a new time frame reloads the candles and removes waiting orders first. Open trades keep the stop and target that they started with.

**Risk per trade:** $0.40 by default, changed in Settings.

- The app shows the position size: risk ÷ stop loss. $0.40 ÷ 4% = $10. Costs come on top, about 0.05R at a 4% stop and more at a tighter one (see Results).
- The server reads the risk from `config/settings` and saves it with each signal when it sends **Place order**. A later change does not touch waiting orders or open trades, because your order on Binance still has the old size.
- In Results, each trade's dollars use its own saved risk. If a period has trades with different risks, "1R = $0.40" is left out.
- Binance does not accept very small orders. The minimum is $5 for almost every coin, so a position under $5 is shown in red. ETH, BCH, LTC, ETC, and LINK need $20 and BTC $50, which matters only if you watch one of them.
- The server and the Firestore rules accept only a number above 0.

**Rounding for Binance:** Binance rejects numbers that do not fit a coin's steps. The server reads the steps and minimums from Binance's coin list in each daily scan.

- **Prices:** every price that the app shows or copies fits the coin's price step (`tickSize`). The checks and Results keep the exact values, so they still match the scanner.
  - Entry: the nearest step.
  - Stop: calculated from the rounded entry, then rounded **toward the entry**: up for a long, down for a short. Rounding never makes the risk bigger than you chose.
  - Target: calculated from the rounded entry, then the nearest step.
- **Quantity:** the previews show only the position size in dollars. If the app ever shows or copies a quantity, it is position ÷ entry, rounded **down** to the coin's quantity step (`stepSize`), never up, so the risk is never more than you chose.
- The minimum order is checked again after rounding down. If nothing is left, the app says so instead of copying 0.
- The sums use whole steps, not plain decimals, so 0.3 ÷ 0.1 gives 3 steps and not 2.
- At $10, rounding down costs under 0.4% for a typical coin, but 10 of the 83 coins with $20M volume lose over 10%. AVAX drops to $5.50, and QNT cannot be traded at that size. R stays the same for those trades, but the real dollars are lower than Results shows.

**Results**

- A trade starts at the trigger and ends at the stop or target, whichever comes first. If one candle reaches both, it is a loss.
- The entry is the order level, or the open price if the candle opened past it. The stop and target are measured from that entry.
- In the entry candle itself, only a close past the stop counts, as a loss. This is the rule in the helper. The backtest treated that one candle slightly differently, so small differences from its numbers are expected.
- A coin that leaves the list is still followed until its trade ends.
- Costs follow the backtest: 0.05% slippage and 0.05% fee on the entry, the same on a stop, and 0.02% fee on a target. A $10 trade at 4% / 8% loses $0.42 or wins $0.79, which is −1.05R or +1.97R.
- These R values are never fixed numbers. The server works them out from each trade's own stop and target:
  - Loss = (stop + 0.20%) ÷ stop. That is 1.10R at a 2% stop, 1.05R at 4%, and 1.04R at 5%.
  - Win = (target − 0.12%) ÷ stop.
  - Break-even win rate = loss ÷ (loss + win). It is 35% at 4% / 8%, and the mark in Results moves with the stop and target in use.
- Results are shown in **R**. 1R is the risk of one trade, so trades stay comparable if the risk changes. The total also shows dollars underneath.
- **On chart** in the helper has no costs and counts everything loaded on the chart. Compare wins and losses over the same hours, not profit.
- The backtest mark shows the tested win rate at 15m: 38% with 1 volume spike coin and 36% with 2. It comes from a replay of January 2021 to November 2026 with the rules of the server and all three market filters. With any other time frame, stop, target, or filter it is hidden, because that was not the test. The older 41% and 40% could not be reproduced with these rules.
- Numbers cover only trades made with the time frames in use now. Under 20 trades shows "too few to judge".

**Where candles come from**

- History, gaps, and the daily scan are requests to Binance. Live candles come from its stream, which does not count as requests.
- Binance limits requests for each address, and a VPN such as Cloudflare WARP shares its address with strangers. On 2026-12-16 such an address was refused with error 418 although we had sent little. With the stream, checks go on during a refusal.
- A scan that is stopped goes on where it was. Until it is done, the old list stays.
- **Scan again** shows how it goes in its own button: a gray ring until the server answers, a green ring with the percentage, and a check when the new list is there. It says **No internet** or **Server offline** at once, **Server offline** also after 10 seconds without an answer, and **Binance did not answer** when the scan fails.
- The server writes `scan/progress` at most twice a second, so a scan is about 15 to 60 writes.
- The server waits as long as Binance asks before it sends another request.

**Two ways to run the same check**

|                  | Laptop (`watch`)     | Cloud Run (`http`), later      |
| ---------------- | -------------------- | ------------------------------ |
| Started by       | Its own loop         | Cloud Scheduler, once a minute |
| Candles          | Kept in memory       | Loaded each time               |
| Settings changes | Picked up in seconds | Picked up at the next minute   |
| Last state       | `memory/server`      | `memory/server`                |

## 7. Phases

Each phase ends with something that works, and starts only when the one before it is done. A phase with screens also shows you pictures of the real app next to the approved ones.

### Phase 0: Repository

- [x] npm workspace, TypeScript, Prettier, Git settings, reference files
- [x] `.local/` for private files
- [x] `doctor`, which also makes `.local/` in a new clone, README, and the server workflow
- [x] First commit on `main`, then work on `dev`

**Done when** `npm run check` passes on the laptop and on GitHub.

### Phase 1: Strategy, without Firebase

- [x] Indicators, four checks, alerts, filters, and 2 + 2 picking
- [x] Binance requests, candle cache, live stream, and the minute loop
- [x] Tests against the original browser scanner (section 8)

**Done when** `server:compare` shows the same coins, entries, and checks as the scanner on live prices.

### Phase 2: Firebase

You do these in the [Firebase console](https://console.firebase.google.com). [SETUP.md](SETUP.md) has the exact steps:

1. Create a project on the free Spark plan, without Analytics.
2. Create a Firestore database: Standard edition, region `asia-southeast1`. The region cannot be changed later.
3. Turn on Google under Authentication.
4. Add an Android app `io.github.serogee.signal` with the debug SHA-1, and save `google-services.json` in `android/app/`.
5. Create a service account key and save it as `.local/keys/service-account.json`. It gives full access to the project. Git ignores it. Never paste it in a chat.

Then in the repository:

- [x] `firebase-tools` as a dev dependency, `firebase.json`, emulators
- [x] `firestore.rules` with tests, `firebase:deploy`, `firebase:owner`

**Done when** the rule tests pass and the rules are published.

### Phase 3: Server with Firebase

- [x] Read settings, watchlist, and rescan requests. Save coins, charts, scan, alerts, and memory
- [x] Send alerts, and forget phones that no longer exist
- [x] Trades and results
- [x] `server:install`, and log files in `.local/logs`, kept for 14 days. No `.env` file is needed
- [x] Contract files

**Done when** the server runs for 24 hours, survives a restart and a sleep, and sends nothing twice.

### Phase 4: Android boilerplate

- [x] Gradle project with Hive's version catalog, plus Firebase and WorkManager
- [x] `app:dev`, `app:build`, and the Android workflow
- [x] Theme: pure black, the greens, reds, and grays from the canvas, IBM Plex Sans
- [x] The sign-in screen and the launcher icon, in the approved style
- [x] Five tabs with empty screens, and Google sign-in
- [x] Firestore reading with its offline copy, and data classes tested against `contract/`
- [ ] Listening stops when the app leaves the screen or a panel closes. Measure the data used in 10 minutes, with and without a panel open
- [ ] **Early test on your Xiaomi:** an alert with copy buttons, with the app closed and the phone locked

The last item comes early because it is the riskiest part. If HyperOS gets in the way, I bring you the options before anything changes.

**Done when** you sign in, see raw live data, and a test alert arrives on the locked phone.

### Phase 5: Coins and alerts (first useful version)

- [x] The states listed under Not drawn in docs/design, in the approved style
- [x] Coins: list with mini charts, opened coin, copy buttons
- [x] Coin panel: the preview, which slides up and closes smoothly. Sliding up to the full view comes in phase 7, with the big chart
- [x] All alerts with their own channels, copy buttons, and opening the right coin
- [x] Phone setup with the test alert
- [x] Server offline: after 3 minutes without an update while the app is open, and from a background check about every 15 minutes
- [x] Settings, with the time frame picker

**Done when** you can use it for real signals from alert to order.

### Phase 6: Trial week

The alerts are what matter most, so they are proven before the remaining screens are built. Polish never holds up phases 5 and 6.

- [ ] One week on the laptop and phone, with the phone checklist
- [ ] Compare every alert with the TradingView helper, set to the same stop, target, and time frame
- [ ] Note how long each alert took to arrive, and whether there was time to place the order
- [ ] Fix what the week shows

A week checks the alerts. It is too short to judge whether the strategy makes money. The server has recorded results since phase 3, so this week counts in them.

**Done when** every difference from the helper is explained or fixed.

### Phase 7: Coin chart and scan

- [x] Full view of the coin panel: candles, Trend Magic, MACD with its signal, entry, stop, and target, both time frames, with dragging and zooming
- [x] The slide from preview to full view and back, with the spring, drawn without rebuilding the screen on each frame
- [ ] Screenshot tests of the panel, and a count of late frames on your Xiaomi
- [x] Coin history below the checks: win rates and signals
- [x] Scan, Scan again, and Add coin

**Done when** at most 1 in 100 frames is late while the panel moves on your phone, at its full refresh rate.

Until this phase, an alert opens its coin in the preview.

### Phase 8: Results and alert history

- [x] Results by day, week, and month
- [x] Alerts history

### Phase 9: Release 0.1.0

- [x] Signing key, `app:release`, and updates from GitHub in Settings
- [x] `app:release` publishes the notes of `releases/<version>.md`, and stops without them. The title is the tag, such as `v0.1.0`
- [x] Release SHA-1 in Firebase, then `app:release -- 0.1.0` from `main`
- [x] 0.1.1: late entries, and the duration of each signal
- [x] 0.2.0: 1h 24h Breakout (Brkt), pure 4-point confidence scoring, variable R sizing, and Settings Hub
- [x] 0.3.0: Brkt unified Live and 6y Backtest visuals, quiet coin panel redesign, 1-tap strategy flip, TP/SL toggle, and shared Open direction setting
- [x] 0.3.1: unified V5 Results with offline 6y backtest, newest-first heatmaps, expandable visuals, and swapped bar and circle markers
- [x] 0.4.0: Brkt Stop / Target presets with auto-syncing daily backtest, phone-local 30d/90d level hints, and split TP/SL notifications with Sparkle and Sink tones
- [x] 0.4.1: full 686-symbol zero-survivorship refresh of all three Brkt 6y backtest bundles and automatic daily sync re-seeding
- [x] 0.4.2: unified Brkt Live and Backtest Results, hybrid Backtest range picker, entry-anchored TP/SL charts, trade snapshot bottom sheet, and monthly-separated trade history
- [x] 0.5.0: Brkt2 5-point L/S strategy and order UX, live Coin Panel funding strips, drag-to-dismiss sheets, Forward health on Backtest Results, and full V5 0.4.2 parity with 6y V52 trade binary and daily sync
- [x] 0.6.0: Brkt3 strategy (R24, $50M floor, 12h contract OI, Taker 52%, Rule C, locked invariants), BK3 backtest bundles with OI/taker Trade Snapshots, shallow-pullback late Enter now, and live server/UI fixes
- [x] 0.6.1: Brkt3 Max open cap modes (Off, 3 L/S, 5 L/S, 3L+3S), multi-cap BK3 backtest bundles and 36-book per-cap forward sync, cap-label UI polish, and per-cap brkt:reset archiving
- [x] 0.6.2: Brkt3 3L+3S default cap, watchlist slot isolation, midnight market persistence, UTC live results and snapshots, live 1h price freshness guard, hardened Forward Health gates, and history/sync reliability fixes
- [x] 0.6.3: dynamic Brkt3 coin preview height measurement eliminating bottom dead space across Waiting, Active, Enter now, and context-strip states
- [x] 0.7.0: self-hosted Brkt3 Binance Bot (Demo and Live USD-M Futures execution, safety locks, crash recovery, bot:check and bot:smoke CLIs), Android Bot tab and settings, 4-way Results filter with Bot snapshots, unified Results Alerts, and Firestore gRPC keepalive auto-reconnect
- [x] 0.7.1: Brkt3 WebSocket 1h close triggers, pre-warmed :57/:58 metrics, atomic LIMIT FOK Live entries, manual-position orphan recovery guard, LIMIT to TAKE_PROFIT_MARKET -4016/-4024 fallback, parallel shadow-slot Past Signals with live exits, consistent Paper/Manual/Skipped Results pills with Paper prioritization, and phone-local Local/UTC time display toggle
- [x] 0.7.2: Brkt3 2.25R, 2.5R, and 3R presets across bundled 5-year multi-cap BK3 binaries, daily forward sync (seed v8), and Bot Health baselines; read-only Backtest preset tracker left of Med+ with hoisted tracking state and Cancel banner; exact after-fee break-even math; live-synced 5-year WR and BE across all preset dropdowns with viewport-aware popups; and isolated per-cap Firestore backtest saves with rollback retry and 700 KB size warnings
- [x] 0.7.3: show full ATR multiplier and R:R (`3x / 2R`, `3x / 2.25R`, `3.5x / 1.5R`) on the collapsed Brkt3 Backtest preset dropdown chip and expanded Backtest overlay subtitle
- [x] 0.7.4: Bot `176dp` Coins-matched open-trade slider with swipe-left close and non-expandable pull-up sheet (slippage-adjusted Stop/Target % and in-sheet close confirm), yellow `Recovering...` Bot switch status with noise-guarded `RECOVERED` closure alert, app-wide Compose transitions, isolated Brkt3/Bot execution lanes with dedicated WebSocket and REST headroom reservation, and Bot/CandleStream/FCM/backtest sync hardening
- [x] 0.7.5: interactive zoomable and range-selectable Results equity curve with draggable handles, red Max Drawdown highlight, 4-stat readout strip, and trade-tray filtering across Brkt3 and V5 Live/Backtest; animated confirmation sheets with Back step-back; unified Demo Orange styling and swapped Bot switch layout; V5 Results transition parity, strategy-scoped listeners, and Paper/All normal-Live consistency; and Live Bot startup recovery transition hardening
- [x] 0.7.6: Binance-style Curve/Bars 44dp left Y-axis swipe zoom, world-anchored nice ticks with crossfade, smoothed Auto-Y, 2D pan, long-press range drag with edge scroll, split-screen-safe pull-up History panel with persistent state across selections, unified 6-tile KPI grid with animated More stats drawer, always-visible zero-trade Results dashboards, interactive curve fixes, Android Bot/blending/sheet/alert hardening, and Live Bot recovery, auth-lock throttling, orphan close, clock, and rules-cache fixes
- [x] 0.7.7: 6-row Brkt3 / 5-row V5 Results analytics KPIs (annualized Sharpe, tappable log-space CAGR risk-pace dropdown seeded from Bot risk %, annualized Calmar, Day WR %, max/last lose streaks, max losing days, simultaneous-batch underwater durations, and clock-skew span guards), shared persisted hold-to-resize charts (`180dp` to `380dp`, default `280dp`) across Curve/Bars/Heatmap Preview and Expanded views with centered History grabber bar and `Max DD` duration sub-line, isolated per-viewport Y state and `Deferred` Bot settings flush safety, pre-key Live warning guards, and Live Bot `recoveryIncomplete` separation, pending-entry `:00` gating, `-4116` nonced `orderMeta` merge, per-symbol reconcile isolation, live-clock fill queries, and mid-boot stop guards

**Updates:** the version row in Settings asks GitHub for the latest release only when it is pressed. It downloads the app, checks its name, version, and signing key, and opens Android's installer. A version from `npm run app:dev` has another key, so it has to be uninstalled once before the first release.

### Phase 10: Cloud Run, optional

- [ ] First, one small test service in `asia-southeast1` (Singapore, the same region as Firestore) that asks Binance futures for its coin list, repeated for a day
- [ ] Dockerfile, `server:docker`, `server:deploy` with the region fixed to `asia-southeast1`, Cloud Scheduler

**Region:** never a US one. Binance refuses API requests from the US with error 451. Some people on other cloud hosts got the same error from Southeast Asia addresses, so Singapore is tested before the laptop stops. If it is refused, the laptop stays the server and I bring you the options.

This needs a card on file. Only one server may run at a time, so the laptop stops first.

## 8. Tests

| Where                         | What                                                                                                                                                                                                                                                            |
| ----------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `server/test/reference`       | Runs the **original scanner file** next to the server on the same candles. Lines, colors, coin list, and entries must be identical                                                                                                                              |
| `server/test/strategy`        | Each check for long and short, blocked sides, each alert, missed minutes, no repeated alerts, nothing sent for a muted coin, old risk kept after a change, quiet during a trade, hours since the last cross and the last test of the line, armed again after it |
| `server/test/scan`            | Volume limit, spike rule, new coins, missing days, fewer than 2 spikes, filter limits, price and quantity steps, stop rounded toward the entry on both sides                                                                                                    |
| `server/test/results`         | Win, loss, both in one candle, the entry candle, a gap past the entry, all costs, periods, trades from other time frames                                                                                                                                        |
| `server/test/binance`         | Candle cache, live stream, gaps, errors, and rate limits, with made-up answers                                                                                                                                                                                  |
| `server/test/firebase`        | Saving, reading, and contract files, on the emulator                                                                                                                                                                                                            |
| `server/test/rules`           | Owner, another account, and signed out, for every document                                                                                                                                                                                                      |
| `android/app/src/test`        | Reading contract files, price format, alert texts, old alerts ignored, offline rule, screen states                                                                                                                                                              |
| `android/app/src/test` panel  | Where the panel comes to rest after a slow pull, a short pull, and a flick                                                                                                                                                                                      |
| Screenshot tests              | Every screen with the same sample data as its approved picture, and the coin panel at 0, 25, 50, 75, and 100% open. A visual change fails CI until you approve it                                                                                               |
| `android/app/src/androidTest` | Opening a coin, copy buttons, time frame picker. Run on a phone, not in CI                                                                                                                                                                                      |
| Phone checklist               | Locked, app closed, after a restart, battery saver, Wi-Fi to mobile data, laptop off                                                                                                                                                                            |

Tests never call Binance or the real Firebase. `server:compare` does, so it is run by hand.

## 9. GitHub workflow

One file, `ci.yml`, runs on pull requests and on `dev` and `main`. A newer push cancels the older run.

| Job      | Runs when these change                        | Steps                                                                        |
| -------- | --------------------------------------------- | ---------------------------------------------------------------------------- |
| `Server` | Anything outside `android/`                   | Format, types, tests, then rules and Firestore tests on emulators            |
| `App`    | `android/`, `contract/`, or the workflow file | Unit tests, screenshot tests, lint, debug APK kept as a download for 14 days |

- A job that is not needed is skipped, and GitHub counts that as passed. Two files with path filters would leave a required check waiting forever.
- CI uses a placeholder `google-services.json`, and needs no secrets.
- Releases are made from the laptop, as in Hive, so the signing key never leaves it.

**Branches and commits:** feature branches like `feat/coin-list` go into `dev`, and `dev` goes into `main` when it is verified. Commits follow Hive: `feat(server): add the four checks`. Scopes are `repo`, `server`, and `client`, which is the app. No AI attribution anywhere.

## 10. Risks

| Risk                                          | Answer                                                                                                                                                                                |
| --------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Orders fill before you can place them         | In a 60-day check at 1m / 15m, 60 of 100 fills came in the first minute after the alert. Measured for real in phase 6. Almost ready gives an earlier warning                          |
| HyperOS delays or drops alerts                | Tested in phase 4, Phone setup, test alert                                                                                                                                            |
| The laptop sleeps or restarts                 | `server:install`, sleep turned off while plugged in, catch-up, offline warning                                                                                                        |
| Google is replacing its way of sending alerts | The new one is still a preview, so use the stable one and keep sending in one file                                                                                                    |
| Server and scanner disagree                   | Tests against the original file, and `server:compare`                                                                                                                                 |
| Binance limits requests                       | Small updates, 8 requests at a time in the daily scan, stop when Binance says so. With 24 coins the first load is about 500 of the 2,400 allowed a minute, and coins load 4 at a time |
| A leaked key                                  | Git ignores key files. A leaked one can be replaced in the console                                                                                                                    |

## 11. Decisions

Decided on 2026-12-16.

1. **App name:** V-Signal. "Signal" alone is also a well-known messaging app.
2. **Screens:** the new screens below, the In trade state, the time frame picker, and the alert expiry setting (1, 2, 5, or 10 minutes, 2 by default).
3. **Time frames:** 15m, 30m, or 1h as the bigger one. The current one stays at 1m, which every test used. 5m lost money over the 33 months. At 4% / 8% with both filters, over 33 months:

   | Bigger | Total | Trades | Won | Profitable periods |
   | ------ | ----- | ------ | --- | ------------------ |
   | 15m    | +$80  | 1,314  | 41% | 8 of 11            |
   | 30m    | +$60  | 1,211  | 40% | 9 of 11            |
   | 1h     | +$32  | 643    | 40% | 8 of 11            |

   The rules of the server did not reproduce these numbers, so the app does not show them. A replay of January 2021 to December 2026 with 2 + 1 coins, before the BTC rise filter, gave +115R for 15m, +8R for 30m, and −263R for 1h.

4. **Almost ready alerts:** on by default, and only when the price is within 2% of the entry. In the same check that meant about 29 a day, and 75% of fills had at least 2 minutes of warning, against 40% with Place order alone.
5. **Coins a day:** a setting for 1 or 2 volume spike coins next to the 2 most volatile, with 2 as the default.
   - Over 33 months, one spike coin made the same profit as two (+$76 and +$77) with 18% fewer trades, 8 losing months instead of 10, and a worst drop of −$7.70 instead of −$10.
   - The +$77 here and the +$80 for 15m in item 3 are both 2 + 2. They come from two separate backtest runs, so the small gap is not an error. Compare numbers only within the same run.
   - My 60-day check went the other way: the second spike coin won 10 of 16 and made most of the profit. That is too few trades to decide on.
   - So the trial runs with 2. Every trade records how its coin was picked, so the same trades show what 1 would have made.
   - With 1, the list is the top spike plus the 2 most volatile, or the 3 most volatile on a day without a spike. The backtest used this rule, so it is always 3 coins.

### Screens

How the approved screens in [docs/design](design/README.md) behave.

**Coins**

- Today's list has two groups: **Top volatility** first, then **Top volume spike**, normally 2 coins each. Each group starts with its muted name on a line, the number of its coins, and the names of the columns. On a day with fewer than 2 spikes, volatility fills the list to 4, as the rules say.
- **Watched coins** holds up to 20 coins that you add. They get the same checks, filters, and alerts, and stay until you remove them. A coin that is also in today's list shows in both places, and gets its alerts once.
- **The numbers below the title** are the change of the altcoins in 14 days, and of BTC in 7 and 30 days. Only the percent has a color, and only while it stops something: red while it stops longs, green while it stops shorts, and yellow while it stops both. **Orders** at the right says what is left: **Longs / Shorts**, **Shorts only** in red, **Longs only** in green, or **Avoid** in yellow.
- **The button at the top right** goes from **Checks** to **Open** to **Mixed**, and the rows fade to the new view. It lights up and gets a little smaller under a finger. The phone remembers the view. It starts on Mixed.
  - **Checks:** the four checks of every coin.
  - **Open:** a bar from the stop loss to the take profit, with a mark at the entry and a dot at the price. The way to the target is always to the right, also for a short.
  - **Mixed:** the checks, and the bar once a coin has an order or a trade. The column says **Checks / Open**.
- **The color of a row** says what to do. With an order to place, the name, the side, and the entry are green for a long or red for a short. In a trade, only the side keeps its color, and the price and its profit are green or red. The profit is the move from the entry, without costs and leverage. Otherwise the side is gray.
- **Below the price** is the way to the entry, with an arrow up or down, or **Blocked**. An order that the price has reached waits at 0% until the next check of the server.
- Symbols are written in full everywhere, such as `KAIAUSDT.P`.
- **Short** is red and **Long** is green. In the list, a check that has not passed gets a dark red box with an outline. A passed check has no box, until all four have passed and the coin is not blocked. Then all four are green.

**Coin panel**

- Pressing a coin slides up a preview: chart, entry, stop, target, checks, and buttons for Binance and TradingView, which open their apps. The star adds the coin to Watched coins or removes it.
- Sliding up, or the expand button, opens the full view with a Back button, both time frames, and the MACD pane. This replaces the separate coin screen.
- Pulling down or Back returns to the preview. A short pull springs back, and a quick flick counts as a full pull. Pulling the preview down or pressing outside closes it.
- **Smooth from start to end.** One number, the height of the panel, drives everything: position, chart size, fades, corners, and the Back button. Nothing switches halfway, the panel keeps the finger's speed when let go, and the buttons stay at the bottom edge.
- The chart lines and the candles start loading the moment a finger touches the coin. The panel never waits for them, because on a slow connection that would feel stuck.
- Everything except the chart is already in `live/coins`, so it is there from the first frame. The chart shows the last saved copy if the coin was opened before. Otherwise its space stays empty and the chart fades in once the panel rests, never during the slide. New prices wait for that moment too.
- The full view scrolls, and only a pull from the very top returns to the preview. The Binance and TradingView buttons stay at the bottom.

**Coins of Scan**

- Every coin in Scan can be pressed. A picked or watched coin opens the panel above.
- A coin that was not picked has no checks, because the server does not follow it. Its panel has the candles straight from Binance, **Not picked** next to the price, and yesterday's swing, volume, volume against usual, and move. Next to each number is what the rule needs, and a passed volume spike rule is green.
- The star adds it to Watched coins. It then shows **Loading** and gets its bell, and the usual panel takes over once the server has checked it. Removing the star goes back.

**Late entry**, for a coin that is in a trade

- The panel says how long ago the trade opened, and switches between **Signal** and **Enter now**. Signal has the prices of the alert. Enter now has the live price with the stop loss and take profit of Settings from there, and follows the price until you copy it.
- Enter now has a lock when the bigger Trend Magic line turned against the trade, when the bigger MACD turned and the trade is 30 minutes old, after 8 hours, at the signal's stop or target, and while the server is offline. A lock brings back the prices of the signal.
- The rules come from a test on the trades of January 2021 to November 2026. Entries up to 8 hours late still earned, and the distance from the old entry did not matter.
- The app keeps following the signal: the status, history, and results end at its stop or target, not at those of a late entry.

**Coin history**, below the checks in the full view

- **Win rate** since the last daily list (8 AM in the Philippines), and for the past 7, 30, 90, and 365 days, with the number of signals below each. A signal counts in the period in which it was triggered, once it has ended.
- Green is above break-even and red is below. Gray means no signals, or the same whole percent as break-even.
- **Signals** lists every signal of the past year, newest first: won or lost, side, entry, how long the trade lasted, and when. The time is relative up to yesterday ("10 h ago", "Yesterday, 6:47 PM"), then the date and time, with the year only when it is not this year. A signal that is still open has a clock in place of the result, and says Open.
- It counts every signal of the coin, also from days when the coin was not in the list. Results counts only signals of coins that were followed, so the two differ.
- Most coins have a few signals a week, so the short periods are often empty and say little.

**Add coin**

| Sort                     | Order                                                                             | Numbers from                   |
| ------------------------ | --------------------------------------------------------------------------------- | ------------------------------ |
| Next in line: Volatility | Yesterday's swing, without today's coins. Opens on this one                       | Daily scan                     |
| Next in line: Spike      | Yesterday's volume against usual, only coins that moved under 8%, as in the rules | Daily scan                     |
| Last 24h: Change, Volume | Highest first. Pressing Change again reverses it                                  | Binance, when the screen opens |

**Alert sounds**

- The copy buttons of an alert open a screen that nobody sees and that closes at once, because HyperOS lets an app copy only while it is in front.
- Each alert type has its own Android channel and its own tone: Place order, Move order (silent), Remove order, Triggered, Almost ready, and Server offline. Each can be switched off.
- Android does not let an app change the sound of an existing channel. Pressing a row opens Android's own page for that alert, where any sound on the phone can be picked.
- To test in phase 4: whether HyperOS plays the right tone when a new alert replaces an older one for the same coin.

**Muting a coin**

- Muting is done only in the coin panel: its bell turns all alerts off for that coin. A small crossed-out bell marks it in the list.
- It stays muted until you turn it back on, also when the coin leaves the list and returns. Settings > Notifications lists every muted coin with an **Unmute** button.
- Only the notifications stop. The checks go on, its alerts are still written to the Alerts screen, and its trades still count in Results.
- A muted coin sends no **Remove order** either, so an order already placed on Binance has to be watched by hand. Muting a coin that is armed removes nothing on Binance.
- The server does the muting, from a list in `config/settings`, so a muted coin costs no messages.

**Settings**

- **Risk per trade (1R)** is the first row under Order, changed with − and + in steps of $0.10 or typed in. **Position size** below it follows at once.
- **Filters** has a switch for Altcoins, BTC drop, and BTC rise, with the limit next to the name. The percent gets the same color as in Coins while that filter stops longs or shorts.

**What this changes**

- With 24 coins, the server writes 6 `charts` documents instead of 1, about 12,000 writes a day in total out of 20,000. The app still downloads only the one with the open coin.
- More coins mean more alerts and more trades open at once, each with its own risk.
- The backtest covers only Today's list. In Results, the main numbers keep to it, and Watched coins get their own row.
