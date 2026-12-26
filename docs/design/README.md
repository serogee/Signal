# Approved design

> **Note:** These pictures are the original approved V5 screen mockups (`2026-12-16` to `2026-12-18`). Current automated visual regression baselines for both **Brkt3** and **V5** live in `android/app/src/test/screenshots/`.

These pictures are the spec for the app. The app must match them: layout, sizes, colors, wording, and what each tap does.

**Nothing here changes without the owner's OK.** If something cannot be built as drawn, stop and ask. Once approved, update the preview first, then the code.

- Pictures: 390 x 844 dp, at 2x. Approved on 2026-12-16 from the [canvas](https://claude.ai/artifact/5EXW6pabjZhtp4pCX7pwiS#page-next), page **New, not approved yet**. The other pages are older ideas, not the spec.
- `source/`: the drawings behind the pictures, for exact sizes, colors, and tap behavior.

| Screen         | Pictures                                                                                                                                              | Source                                                              |
| -------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------- |
| Coins          | `01-coins`, `01-coins-checks`, `01-coins-open`, `01-coins-pressed`, redesigned on 2026-12-17                                                          | The pictures themselves                                             |
| Coin panel     | `02-panel-ready`, `-not-ready`, `-blocked`, `-in-trade`                                                                                               | `N-Home`                                                            |
| Full view      | `03-full-ready`, `03-full-ready-bigger`, `03-full-not-ready`                                                                                          | `N-Home`                                                            |
| Add coin       | `04-add-coin`, `04-add-coin-spike`, `04-add-coin-change`                                                                                              | `N-Add`                                                             |
| Scan           | `05-scan`, buttons swapped on 2026-12-17, and `05-scan-asking`, `-scanning`, `-done`, `-failed`. `05-scan-panel`, `-watched`, `-full` of 2026-12-17   | `N-Scan`, and the pictures themselves for the buttons and the panel |
| Results        | `06-results-day`, `06-results-week`, `06-results-month`                                                                                               | `N-Results`                                                         |
| Alerts         | `07-alerts`                                                                                                                                           | `N-Alerts`                                                          |
| Settings       | `08-settings`, `08-settings-filters`, `08-settings-end` with the filters and version row of 2026-12-17, `09-time-frames` without the old test results | `N-Settings`                                                        |
| Notifications  | `10-notifications`, Place order sound changed on 2026-12-17                                                                                           | `N-Sounds`                                                          |
| Phone setup    | `11-phone-setup`                                                                                                                                      | `N-Setup`                                                           |
| Server offline | `12-server-offline`, with the new list                                                                                                                | `N-Offline`, and the picture itself                                 |
| Alerts outside | `13-lock-screen`, `14-pop-up`, `15-order-moved`                                                                                                       | `N-Lock`, `N-Pop`, `N-Move`                                         |
| Check drawings | `16-check-drawings`                                                                                                                                   | `G-Icons`                                                           |
| Coin history   | `17-coin-history`, approved on 2026-12-17                                                                                                             | The picture itself                                                  |
| Late entry     | `19-late-entry`, approved on 2026-12-18. It also replaces the rows of signals in `17-coin-history`, and shows the trade in `02-panel-in-trade`        | The picture itself                                                  |
| App icon       | `18-app-icon`, the cut V of 2026-12-17                                                                                                                | `res/drawable/ic_launcher_v.xml`                                    |

The panel pictures still show the old list behind the panel. Since 2026-12-17, every page has a thin line below its title, which the sources do not have.

## Not drawn

These had no picture. They are built in the same style, and the owner reviews them in the app.

- Sign-in, including an account that has no access
- First start: loading, no coins yet, no results yet, no alerts yet
- Coins: a coin that is still loading its candles
- Settings when the server is offline
- Phone setup with notifications turned off

## Limits

Android and HyperOS draw the notification card. The app controls the text, icons, order, and buttons, but not the card's shape, spacing, or font.
