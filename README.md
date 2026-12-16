# V-Signal

Watches the V5 "on the cross" setup on Binance USDT-M futures and sends the signals to an Android phone. It only shows signals: it never places orders and needs no Binance account or key.

```
Binance ──> Server ⇄ Firestore ⇄ App
   │           └──> Cloud Messaging ──> alerts on the phone
   └── candles for the big chart ─────> App
```

- **Server** (`server/`): Node and TypeScript, on your own computer. It does every calculation.
- **App** (`android/`): Kotlin and Jetpack Compose. It shows the results and the alerts.
- **Firebase**: carries the data between them, on the free plan.

## Start

```
npm install
npm run doctor
```

`doctor` lists what is missing and how to get it.

## More

- [docs/SETUP.md](docs/SETUP.md): Firebase, the phone, the server at startup, and GitHub
- [docs/PLAN.md](docs/PLAN.md): how it works, the rules, and the build order
- [docs/design](docs/design/README.md): the approved screens
- [reference](reference): the original scanner and TradingView helper that the server must agree with

Not financial advice.
