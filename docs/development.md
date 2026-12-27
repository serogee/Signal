# Development

Repository structure, commands, testing, visual regression baselines, and release workflow for V-Signal.

## Requirements

- **Node.js 24+** (runs TypeScript files directly without a compilation step)
- **Java 21** (required for Firebase Firestore/Auth emulators and Android Gradle)
- **Android SDK** (`compileSdk 37`, `targetSdk 36`, `minSdk 26`) with the included **Gradle 9.9.1** wrapper (`android/gradlew`)
- **Git** and **GitHub CLI (`gh`)** for pull requests and GitHub releases

## Repository Layout

```text
Signal/
├── .github/workflows/ci.yml   # GitHub Actions: Server checks + path-filtered App checks
├── .github/assets/            # README banner assets
├── android/                   # Kotlin / Jetpack Compose Android app (independent Gradle project)
├── contract/                  # Shared JSON fixtures verified by both server and Android tests
├── docs/                      # Setup, architecture, development, design mockups, strategies, research
├── firebase/                  # Firestore security rules and emulator tests
├── reference/                 # Original V5 scanner HTML (used by reference tests), Pine helper, handoff
├── releases/                  # Per-version release notes (read by scripts/release.ts)
├── scripts/                   # TypeScript CLI helpers behind root npm scripts
├── server/                    # Node.js / TypeScript signal server and test suites
└── .local/                    # Gitignored private keys, logs, history cache, backups, local APKs, market data
```

## Root Commands

Run all commands from the repository root (`package.json`):

| Command                                                   | Purpose                                                                                 |
| --------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| `npm run doctor`                                          | Verify Node, Java, Android SDK, `adb`, `gh`, `.local/` folders, and key files           |
| `npm run check`                                           | Run `format:check`, `typecheck`, `test`, and `test:firebase` (matches CI `Server` job)  |
| `npm run format` / `npm run format:check`                 | Format or verify files with Prettier (`.prettierrc.json`)                               |
| `npm run typecheck`                                       | Type-check `scripts/`, `firebase/`, and `server/` via TypeScript                        |
| `npm test`                                                | Run all server unit tests (`server/test/**/*.test.ts`)                                  |
| `npm run test:firebase`                                   | Run Firestore security rules and `FirestoreStore` tests under local emulators           |
| `npm run firebase:emulators`                              | Start persistent local Firestore and Auth emulators                                     |
| `npm run firebase:deploy`                                 | Publish `firebase/firestore.rules` to your Firebase project                             |
| `npm run firebase:owner -- <email>`                       | Grant the `owner: true` custom claim to your Google account                             |
| `npm run server:scan`                                     | Run one live Binance scan and print today's V5 coin list                                |
| `npm run server:check`                                    | Check today's V5 coins once and print setups                                            |
| `npm run server:compare`                                  | Compare live server math against `reference/V5 coin scanner.html`                       |
| `npm run server:dev`                                      | Run the server in watch mode against local Firebase emulators                           |
| `npm run server:run`                                      | Run the live server against your Firebase project                                       |
| `npm run server:stop`                                     | Gracefully stop the running local server                                                |
| `npm run server:alert -- <type>`                          | Send a sample V5 or Brkt (`brkt-entry`, `brkt-closed`, `brkt-forming`) test alert       |
| `npm run bot:check`                                       | Read-only Binance Mainnet preflight for Brkt3 Live Bot (keys, modes, balance, brackets) |
| `npm run bot:smoke`                                       | End-to-end bracket smoke test against `demo-fapi.binance.com` using Demo keys only      |
| `npm run server:autostart` (`-- --on`/`--off`/`--status`) | Toggle Windows startup launch in a visible terminal (re-opens after `Ctrl+C`)           |
| `npm run server:install` (`-- --remove`)                  | Enable or remove Windows startup launch in a visible terminal                           |
| `npm run brkt:reset` (`-- --apply`)                       | Dry-run or archive and reset live Brkt Firestore collections without touching V5        |
| `npm run app:dev`                                         | Build the optimized `phone` APK and install it over ADB                                 |
| `npm run app:build`                                       | Run Android tests and build the debug APK                                               |
| `npm run app:pictures`                                    | Re-record Roborazzi visual baselines after an intentional UI change                     |
| `npm run app:tones`                                       | Regenerate notification `.wav` tones in `android/app/src/main/res/raw/`                 |
| `npm run app:release -- <version>`                        | Run tests, build signed APK, tag `v<version>`, and create a GitHub release              |

## Contract Fixtures

Documents exchanged between the server and Android app have canonical JSON fixtures in `contract/`:

- Server contract tests (`server/test/contract.test.ts`) verify that serialized server outputs match `contract/*.json`.
- Android contract tests (`android/app/src/test/kotlin/.../ContractTest.kt`) parse those exact JSON files to verify client models and backward compatibility.
- Whenever a Firestore payload changes, update the fixtures and verify both `npm test` and Android unit tests.

## Android Checks and Screenshots

Run the full Android verification suite (matching the CI `App` job):

```powershell
cd android
.\gradlew.bat :app:verifyRoborazziDebug :app:lintDebug :app:assembleDebug
```

- Visual regression screenshots live in `android/app/src/test/screenshots/`.
- If an intentional UI change alters rendered pixels, update baselines with `npm run app:pictures` (or `.\gradlew.bat :app:recordRoborazziDebug`), inspect the diffs, and commit the refreshed PNGs.

## Branching, CI, and Releases

- **CI (`.github/workflows/ci.yml`):** Runs `Server` (`npm run check`) on every push and PR; runs `App` (`verifyRoborazziDebug`, `lintDebug`, `assembleDebug`) whenever `android/`, `contract/`, or `ci.yml` changes.
- **Branch workflow:** Open feature, fix, and docs pull requests targeting `dev`, merge with merge commits once checks pass, and prepare release PRs from `dev` into `main`.
- **Releases:** Write `releases/<version>.md` first, merge `dev` into `main`, then run `npm run app:release -- <version>` on an up-to-date `main`. See [docs/SETUP.md](SETUP.md) for signing key setup.
