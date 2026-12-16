# Approved design

These pictures are the spec for the app. The app must match them: layout, sizes, colors, wording, and what each tap does.

**Nothing here changes without the owner's OK.** If something cannot be built as drawn, stop and ask. Once approved, update the preview first, then the code.

- Pictures: 390 x 844 dp, at 2x. Approved on 2026-12-16 from the [canvas](https://claude.ai/artifact/5EXW6pabjZhtp4pCX7pwiS#page-next), page **New, not approved yet**. The other pages are older ideas, not the spec.
- `source/`: the drawings behind the pictures, for exact sizes, colors, and tap behavior.

| Screen         | Pictures                                                     | Source                      |
| -------------- | ------------------------------------------------------------ | --------------------------- |
| Coins          | `01-coins`                                                   | `N-Home`                    |
| Coin panel     | `02-panel-ready`, `-not-ready`, `-blocked`, `-in-trade`      | `N-Home`                    |
| Full view      | `03-full-ready`, `03-full-ready-bigger`, `03-full-not-ready` | `N-Home`                    |
| Add coin       | `04-add-coin`, `04-add-coin-spike`, `04-add-coin-change`     | `N-Add`                     |
| Scan           | `05-scan`                                                    | `N-Scan`                    |
| Results        | `06-results-day`, `06-results-week`, `06-results-month`      | `N-Results`                 |
| Alerts         | `07-alerts`                                                  | `N-Alerts`                  |
| Settings       | `08-settings`, `09-time-frames`                              | `N-Settings`                |
| Notifications  | `10-notifications`                                           | `N-Sounds`                  |
| Phone setup    | `11-phone-setup`                                             | `N-Setup`                   |
| Server offline | `12-server-offline`                                          | `N-Offline`                 |
| Alerts outside | `13-lock-screen`, `14-pop-up`, `15-order-moved`              | `N-Lock`, `N-Pop`, `N-Move` |
| Check drawings | `16-check-drawings`                                          | `G-Icons`                   |
| Coin history   | `17-coin-history`, approved on 2026-12-17                    | The picture itself          |

## Not drawn

These had no picture. They are built in the same style, and the owner reviews them in the app.

- Sign-in, including an account that has no access
- Launcher icon, based on the line in `13-lock-screen`
- First start: loading, no coins yet, no results yet, no alerts yet
- Coins: a coin that is still loading its candles
- Settings when the server is offline
- Phone setup with notifications turned off

## Limits

Android and HyperOS draw the notification card. The app controls the text, icons, order, and buttons, but not the card's shape, spacing, or font.
