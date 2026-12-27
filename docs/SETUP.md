# Setup

Do these once. `npm run doctor` shows what is still missing.

## 1. Firebase project

In the [Firebase console](https://console.firebase.google.com), on the free Spark plan. No card is needed.

1. **Create a project**, for example `v-signal`. Turn Google Analytics off.
2. **Build > Firestore Database > Create database**: Standard edition, location `asia-southeast1`, production mode. The location cannot be changed later.
3. **Build > Authentication > Get started > Google**: turn it on and pick a support email.

## 2. The app in Firebase

1. Print the SHA-1 of the debug key on this computer:

   ```powershell
   keytool -list -v -alias androiddebugkey -keystore "$env:USERPROFILE\.android\debug.keystore" -storepass android
   ```

2. **Project settings > General > Your apps > Android**: package name `io.github.serogee.signal`, and paste the SHA-1.
3. Download `google-services.json` and save it as `android/app/google-services.json`.

Turn on Google under Authentication first. If `google-services.json` was downloaded before that, download it again, because sign-in needs an entry that is added then. If sign-in still fails, check that the SHA-1 is listed under **Your apps**.

## 3. The server key

1. **Project settings > Service accounts > Generate new private key**.
2. Save the file as `.local/keys/service-account.json`.

This key gives full access to the project. Git ignores it. Never share it or paste it anywhere. If it leaks, delete it in the same place and make a new one.

## 4. Publish the rules and start

```powershell
npm install
npm run firebase:deploy
npm run server:run
```

Signal-only mode and Demo Bot need no environment variables and no `.env` file. See Section 10 below if you want to enable optional Brkt3 Live Bot execution on Binance USD-M Futures.

## 5. Your phone

1. Connect the phone with USB debugging on, and run `npm run app:dev`.
2. Sign in with Google in the app. It says that the account has no access yet.
3. Give your account access, then press **Try again** in the app:

   ```powershell
   npm run firebase:owner -- you@gmail.com
   ```

4. In the app, open **Settings > Phone setup**, follow the steps, and send a test alert.

## 6. Keep the server running

```powershell
npm run server:autostart
```

This adds a Windows Startup shortcut that opens a visible **V-Signal Server** terminal when you sign in to Windows (and opens it right away). Logs are also saved in `.local/logs`.

- **Pause and restart after server changes:** Press `Ctrl+C` in the server terminal to stop it cleanly while keeping Windows boot autostart enabled. Run `npm run server:autostart` again to reopen the terminal with your updated code.
- **Turn autostart off and stop:** Run `npm run server:autostart` while the server is running (or `npm run server:autostart -- --off` anytime).
- **Explicit flags:** `-- --on`, `-- --off`, and `-- --status` (`npm run server:install` and `npm run server:install -- --remove` do the same as `-- --on` and `-- --off`).

Also set Windows to never sleep while plugged in: **Settings > System > Power**.

**VPN:** Binance limits requests for each internet address. Cloudflare WARP and other VPNs share theirs with strangers, who can get it blocked for minutes. Live checks go on during a block, but the daily scan and newly added coins wait. If Binance works without the VPN on this computer, leave the VPN off, or exclude `fapi.binance.com` and `fstream.binance.com` from it.

## 7. GitHub

The checks run by themselves on every pull request, and need no secrets. To protect the branches, open **Settings > Rules > Rulesets > New branch ruleset**:

- Target branches `main` and `dev`
- **Restrict deletions** and **Block force pushes**
- **Require a pull request before merging**, with 0 approvals, because GitHub does not let you approve your own
- **Require status checks to pass**: `Server` and `App`
- Allowed merge methods: **Merge** only

## 8. Releases

1. Make the signing key once. Its password goes into the `gradle.properties` of your Windows user, and a copy of both goes into Documents. Keep another copy outside this computer, because an installed app accepts updates only with the same key.

   ```powershell
   npm run app:release -- --setup-key
   ```

2. In Firebase, open **Project settings > General > Your apps > Add fingerprint**, and paste the SHA-1 that the command printed. Download `google-services.json` again and save it as `android/app/google-services.json`. Without this, sign-in fails in a release.
3. On an up-to-date `main`, publish a version. The command tests and builds the app, and asks before it publishes.

   ```powershell
   npm run app:release -- 0.1.0
   ```

4. Uninstall the version from `npm run app:dev` once, and install the app from the GitHub release. Sign in, and go through **Phone setup** again. Later versions install from **Settings > Version**.

To try a signed app without a release, run `npm run app:release -- --build 0.6.3`. It is saved in `.local/releases`.

## 9. Resetting live Brkt3 history (optional)

If you ever need to archive live Brkt Firestore collections and start Brkt3 fresh (leaving V5 and watchlists untouched), inspect the dry run first and then apply:

```powershell
npm run brkt:reset
npm run brkt:reset -- --apply
```

The archive is written to `.local/brkt2-archive-YYYYMMDD.json` (or move completed backups into `.local/backups/`).

## 10. Brkt3 Binance Bot (optional)

Demo Bot works out of the box with no API keys. To run **Live Bot** on Binance USD-M Futures (or run the Demo Trading API smoke test):

1. In Binance Futures Preferences, set **Position Mode = One-Way** and **Asset Mode = Single-Asset**. Use a dedicated Futures wallet or sub-account with no manual orders on traded symbols.
2. Create a Binance API key with **Enable Reading** and **Enable Futures** only (keep **Withdrawals OFF** and whitelist your host IP).
3. Save the keys in gitignored root `.env`:

   ```env
   BINANCE_API_KEY=<mainnet api key>
   BINANCE_API_SECRET=<mainnet api secret>
   BOT_MAX_RISK_USD=10
   ```

   (`BOT_MAX_RISK_USD` defaults to `10` as a server-side fat-finger cap; set `0` to disable for unlimited compounding. To run `npm run bot:smoke` against `https://demo-fapi.binance.com`, also set `BINANCE_DEMO_API_KEY` and `BINANCE_DEMO_API_SECRET` from Binance Demo Trading.)

4. Verify your Mainnet account before enabling Live Bot in the app:

   ```powershell
   npm run bot:check
   npm run bot:smoke
   ```

   `bot:check` is strictly read-only on Mainnet; `bot:smoke` is hardcoded to Binance Demo Trading and never touches Mainnet or Firestore. Restart the server after editing `.env`.
