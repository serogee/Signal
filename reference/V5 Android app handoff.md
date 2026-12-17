# Handoff: V5 signal scanner Android app (Kotlin, no server)

Paste this whole file into a new Claude Code session. It describes the trading strategy exactly, the app to build, and how to build the APK. The browser version of the same scanner (`V5 coin scanner.html`) and the TradingView helper (`V5 Trend Magic helper.pine`) are the reference implementations. If you have them, add them to the repo under `reference/` and match their maths exactly.

---

## 1. Goal

An Android app (Kotlin, min SDK 26) that, with no server of its own:

1. Each day at 00:00 UTC (08:00 Manila) builds the **2+2 coin list** from Binance USDT-M futures.
2. Every minute, 3 seconds after the candle closes, checks those coins for the **V5 "on the cross" setup**.
3. Sends notifications for **PRIMING**, **ARMED**, **CANCELLED** and **TRIGGERED**, also with the screen off.
4. Applies the two **market filters**: the altcoin 14-day filter, and the optional BTC 7-day drop filter.
5. Shows a screen with one card per coin, laid out like the TradingView table.

All data comes straight from Binance's public REST API on the phone. No API keys. The app never places orders.

---

## 2. Data sources (public, no key)

Base: `https://fapi.binance.com`

| Purpose | Endpoint | Weight |
|---|---|---|
| Symbol list | `GET /fapi/v1/exchangeInfo` | 1 |
| Daily candles (list, filters) | `GET /fapi/v1/klines?symbol=X&interval=1d&limit=10` (20 for altcoins) | 1 |
| 1m candles | `GET /fapi/v1/klines?symbol=X&interval=1m&limit=1500`, then a second call with `endTime=<first openTime − 1>` for 3,000 bars in total | 10 each |
| 15m candles | `GET /fapi/v1/klines?symbol=X&interval=15m&limit=500` | 2 |

Kline array: `[openTime, open, high, low, close, volume, closeTime, quoteVolume, ...]` (numbers as strings).

**Always drop the candle still forming**: keep only candles with `closeTime < now`. Use the live candle only for the TRIGGERED check (section 5.4).

Rate limit is 2,400 weight per minute per IP. The list build is about 550 requests: use concurrency of about 8, run once a day. Per minute: 4 coins × (10 + 10 + 2) = 88 weight. That's fine.

---

## 3. Daily coin list ("2+2")

Run at 00:00:30 UTC, on app start and on "Refresh". Use the **last finished UTC daily candle** ("yesterday").

1. Symbols: `contractType == PERPETUAL`, `quoteAsset == USDT`, `status == TRADING`. Exclude symbols starting with `USDC`, `FDUSD`, `BTCDOM`.
2. For each, fetch 10 daily candles and keep those with `openTime < today00UTC`. Need at least 8, the last must be yesterday, and the 8 must be consecutive days.
3. `qv` = yesterday's quoteVolume. Skip if `qv < 20,000,000`.
4. `volr = qv / average(quoteVolume of the 7 days before yesterday)`.
5. `chg = close_yesterday / close_dayBefore − 1`.
6. `rng = (high − low) / close` (yesterday).
7. **Volume spike coins**: `volr ≥ 3` and `|chg| < 0.08`. Sort by `volr` descending and take up to 2.
8. **Most volatile**: from the remaining coins, sort by `rng` descending and fill up to 4 coins in total.
9. Also keep any coins the user added by hand.

---

## 4. Indicators (must match exactly)

### Trend Magic (AlgoAlpha "Trend Magic Enhanced", smoothing off)
Settings: CCI period 20, ATR period 5, ATR multiplier **10**.

```
TR[0] = H[0]-L[0];  TR[i] = max(H-L, |H-C[i-1]|, |L-C[i-1]|)
ATR   = SMA(TR, 5)                 // NaN until 5 bars
MA    = SMA(C, 20)
CCI   = (C - MA) / (0.015 * meanAbsDev(C over 20 bars around MA)); if dev == 0 → 0; NaN until 20 bars
prev  = 0
for each bar i:
  v = prev
  if ATR and CCI not NaN:
     up = L - ATR*10 ; dn = H + ATR*10
     v = CCI >= 0 ? max(prev, up) : min(prev, dn)
  line[i] = v
  if i>0:
     if L[i] > line[i] && L[i-1] <= line[i-1]  → dir = +1  (green)
     else if H[i] < line[i] && H[i-1] >= line[i-1] → dir = -1 (red)
  col[i] = dir   // starts 0
  prev = v
```

### MACD
`EMA(p)`: `k = 2/(p+1)`, `e[0] = x[0]`, `e[i] = x[i]*k + e[i-1]*(1−k)`. MACD = EMA12(close) − EMA26(close). Signal = EMA9(MACD).

### Reference JavaScript (exact parity, from the scanner)
```js
const sma=(a,p)=>{const o=new Array(a.length).fill(NaN);let s=0;for(let i=0;i<a.length;i++){s+=a[i];if(i>=p)s-=a[i-p];if(i>=p-1)o[i]=s/p;}return o;};
const ema=(a,p)=>{const k=2/(p+1),o=new Array(a.length);o[0]=a[0];for(let i=1;i<a.length;i++)o[i]=a[i]*k+o[i-1]*(1-k);return o;};
const macd=C=>{const a=ema(C,12),b=ema(C,26),m=C.map((_,i)=>a[i]-b[i]);return {m,s:ema(m,9)};};
const tm=(H,L,C,mult=10,cciP=20,atrP=5)=>{const n=C.length,tr=new Array(n);tr[0]=H[0]-L[0];
 for(let i=1;i<n;i++)tr[i]=Math.max(H[i]-L[i],Math.abs(H[i]-C[i-1]),Math.abs(L[i]-C[i-1]));
 const atr=sma(tr,atrP),ma=sma(C,cciP),line=new Array(n).fill(0),col=new Array(n).fill(0);let prev=0,dir=0;
 for(let i=0;i<n;i++){let cci=NaN;if(i>=cciP-1){let d=0;for(let k=i-cciP+1;k<=i;k++)d+=Math.abs(C[k]-ma[i]);d/=cciP;cci=d>0?(C[i]-ma[i])/(0.015*d):0;}
  let v=prev;if(!isNaN(atr[i])&&!isNaN(cci)){const up=L[i]-atr[i]*mult,dn=H[i]+atr[i]*mult;v=cci>=0?Math.max(prev,up):Math.min(prev,dn);}
  line[i]=v;if(i>0){if(L[i]>line[i]&&L[i-1]<=line[i-1])dir=1;else if(H[i]<line[i]&&H[i-1]>=line[i-1])dir=-1;}col[i]=dir;prev=v;}
 return {line,col};};
```
Use `Double` everywhere. Write a unit test that feeds the same candles to the Kotlin and JS versions and checks `line` and `col` are identical (the JS was checked equal to the backtest over 3,000 bars).

---

## 5. V5 setup logic (evaluated every minute per coin)

Let `k` = the last **closed** 1m candle, and `q` = the last **closed** 15m candle (closeTime ≤ k's closeTime).

### 5.1 Side
- `cur = col1m[k]`. If 0, show "warming up".
- Trade **toward a flip**: `dir = −cur`. A green 1m line means a SHORT setup. A red line means a LONG setup.
- Entry level `lv = line1m[k]`.

### 5.2 Four checks (all must pass)
| Check | LONG needs | SHORT needs |
|---|---|---|
| 1m MACD vs zero | MACD > 0 | MACD < 0 |
| 1m MACD vs signal | MACD > signal | MACD < signal |
| 15m Trend Magic | col15m[q] == +1 | col15m[q] == −1 |
| 15m MACD vs zero | MACD15 > 0 | MACD15 < 0 |

### 5.3 Market filters (computed once a day, from finished daily candles)
- **Altcoin 14-day** = average over ETH, SOL, XRP, DOGE, BNB, ADA, LINK, AVAX (USDT perps) of `close_yesterday / close_15_days_ago − 1`. Use 20 daily candles and finished ones only: `c[last] / c[last−14] − 1`.
  - `≥ +10%` → **block SHORTS**. `≤ −10%` → **block LONGS**. On by default.
- **BTC 7-day** = `close_yesterday / close_8_days_ago − 1`, i.e. `c[last] / c[last−7] − 1`.
  - `< −5%` → **block ALL setups**. Rises never block. On by default, with an off switch.

### 5.4 States
- `fails` = number of the 4 checks failing. `blocked` = the market filter blocks this side.
- **BLOCKED**: blocked, and the setup would otherwise be primed, armed or triggered. No sound, no notification.
- **ARMED**: `fails == 0`. Place a stop order at `lv`. SL = `lv × (1 − dir × SL%)`, TP = `lv × (1 + dir × TP%)`.
- **PRIMING**: `fails == 1`. Show what's missing, for example "needs 15m ▲zero".
- **TRIGGERED**: ARMED and the live (forming) candle touched `lv`: for a short, `live.low ≤ lv`; for a long, `live.high ≥ lv`.
- **WAITING**: anything else.

### 5.5 Events (compare with the previous minute's state per coin)
| Event | Condition | Notification |
|---|---|---|
| TRIGGERED | triggered now, not last minute | "KAIA SHORT TRIGGERED @ 0.02517" (high priority) |
| ARMED | armed now, not last minute | "KAIA SHORT ARMED @ 0.02517 · SL … · TP …" |
| CANCELLED | was armed (not triggered), now not armed | "KAIA setup CANCELLED: remove your order" |
| PRIMING | primed now, not primed or armed last minute | "KAIA SHORT PRIMING ~0.02517, needs …" (low priority, off by default: about 48 a day) |
| Move order | armed both minutes and `lv` moved > 0.05% | in-app log only |

---

## 6. Trade settings
Default **stop 4%, target 8%**. Options: 4/8, 4/6, 5/7.5, 3/6, 2/6. Show the suggested position next to each, so every loss costs about $0.40: 4% → $10, 5% → $8, 3% → about $13, 2% → $20. Advise 10x leverage or less, isolated margin.

---

## 7. App design (Kotlin)

- **Stack:** Kotlin, Jetpack Compose, OkHttp or Ktor client, kotlinx.serialization, Coroutines, DataStore for settings.
- **Background:** a **foreground service** (`foregroundServiceType="dataSync"`) with a persistent notification ("Watching 4 coins · BTC −6% · alt −21%"). A coroutine loop wakes at each minute + 3 s. The daily list rebuild runs inside the loop when the UTC day changes. Also schedule a WorkManager job to restart the service after reboot (`RECEIVE_BOOT_COMPLETED`).
- **Permissions:** `INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS` (Android 13+), `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK`. Add a button that opens the battery-optimization settings (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) and explain that Xiaomi/Oppo/Vivo/Samsung need "No restrictions".
- **Notification channels:** "Triggered" (high, sound), "Armed / Cancelled" (default, sound), "Priming" (low, silent), "Service" (min).
- **Screen:**
  - Top bar: Start/Stop, Refresh list, list date.
  - Market box: altcoin 14-day change and what it blocks, BTC 7-day change.
  - Switches: Altcoin filter, BTC filter, Sound, Priming alerts.
  - Stop/target dropdown.
  - Add-coin field (accept "BULLA" → "BULLAUSDT").
  - One card per coin (table below), plus an event log (last 200 events).
- **Card table (match the TradingView helper):**

| Row | Content | Colour |
|---|---|---|
| 1m TM | ▲ trend / ▼ trend | gray |
| 1m MACD | ▲/▼ zero · ▲/▼ signal (two cells) | green = passes, red = fails |
| 15m TM | ▲/▼ trend | green or red |
| 15m MACD | ▲/▼ zero | green or red |
| Market | ▲/▼ alt NN% · ▲/▼ BTC NN% (two cells) | green = allows this side, red = blocks it, gray = filter off |
| LONG/SHORT Setup | WAITING / PRIMING ~x, needs … / ARMED @ x / TRIGGERED @ x / BLOCKED (reason) | gray / yellow / orange / green / gray |
| SL / TP | only when armed | — |

  Card border: yellow when primed, orange when armed, green when triggered. Each card has buttons: "Copy entry", "Open Binance" (`https://www.binance.com/en/futures/<SYMBOL>`) and "Open TradingView" (`https://www.tradingview.com/chart/?symbol=BINANCE:<SYMBOL>.P`).
- **Price formatting:** ≥100 → 2 decimals, ≥1 → 4, ≥0.01 → 5, otherwise 7.
- **Errors:** a failed coin shows "Could not load" and retries next minute. Never crash the service.
- **Data and battery (required):**
  - **Incremental candles.** On start, and when a coin is added to the list, fetch the full history once (3,000 × 1m and 500 × 15m candles) and keep it in memory. Each minute after that, fetch only `limit=3` (1m) and `limit=2` (15m), merge by openTime (replace the last candle, append new ones), and trim to 3,000 / 500. Recompute indicators from the cached arrays. Do a full refetch if a gap is detected (missing minutes) or after 6 hours. Target: under 10 MB of mobile data a day for 4 coins. A full refetch every minute would be about 2–3 GB a day, so it's not allowed.
  - **Short wake-ups.** Run the 4 coins in parallel, finish within a few seconds, and hold no wake lock between minutes.
  - **Quiet hours (setting).** Optional start and end time when the loop pauses. Show "Paused until 07:00" in the service notification.
  - **Fully blocked days.** When the BTC filter blocks everything (and it's on), check once an hour instead of every minute, and resume minute checks when it no longer blocks.
  - **Show usage.** Put an estimate of today's data use in Settings, so the user can confirm it stays small.

---

## 8. Build without the Android SDK on your machine
Use **GitHub Actions**:
- Repo: create a new private repo, e.g. `v5-scanner-android`.
- Workflow `.github/workflows/build.yml`: `actions/checkout`, `actions/setup-java` (Temurin 17), `gradle/actions/setup-gradle`, `./gradlew assembleRelease` (or `assembleDebug` to start), upload `app/build/outputs/apk/**/*.apk` with `actions/upload-artifact`. Optionally attach it to a GitHub Release on tags.
- Signing: for personal sideloading a debug APK is fine. For a release build, generate a keystore, store it as base64 in repo secrets, and decode it in the workflow.
- **Commits and PRs: use the repo's configured git user. Add NO AI attribution anywhere: no Co-Authored-By trailers, no "Generated with" lines, no session links in commits, PR text, code or comments.**

Install: download the APK on the phone → allow "Install unknown apps" for the browser or file manager → open it.

---

## 9. Acceptance checks
1. Unit test: Kotlin Trend Magic and MACD equal the JS reference on a fixed candle set (exact `col`, `line` within 1e-12 relative).
2. The coin list for a given day matches the browser scanner's list.
3. A card's states match the browser scanner and the TradingView helper on the same coin at the same minute.
4. With the screen off for 30 minutes, the minute loop keeps running (check the log timestamps).
7. After an hour of watching 4 coins, data use is under 1 MB (Android Settings → App → Mobile data), and battery use shows as small in Android's battery screen.
5. Blocked setups never notify.
6. Turning the BTC filter off removes "BLOCKED: BTC fell" immediately.

---

## 10. Strategy background (for context, do not change the rules)
Backtested on Binance USDT-M 1m data, Mar 2024–Nov 2026 (33 months), with realistic fills: 0.05% slippage on stop entries and stop exits, 0.05% taker fee, limit take-profit at 0.02% maker fee. Every loss sized to about $0.40.

| Setup | Total | Profitable 3-month periods | Worst period | Deepest drop | Win % |
|---|---|---|---|---|---|
| 4/8, 15m, both filters (default) | +$80 | 8 of 11 | −$3 | −$11 | 41% |
| 4/6, 15m, both filters | +$68 | 7 of 11 | −$4 | −$12 | 47% |
| 4/8, no filters | +$52 | 7 of 11 | −$9 | −$20 | 38% |
| 5m higher timeframe instead of 15m | loses (−$41) | 5 of 11 | −$16 | −$77 | 35% |

- Average about $1.50–2.50 a month at these sizes. Most profit came in Sep 2025–Nov 2026, and 2024–25 was only modestly positive.
- Losing streaks of 10–12 happen. Slow, drifting markets are the weak spot, and there's no reliable early warning for them.
- Execution matters: fills 0.2% worse than the order level erase the edge. Use resting stop-market orders, never chase with market orders.
- Not financial advice. The app only shows signals.
