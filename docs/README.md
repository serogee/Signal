# Documentation

Index of architecture, setup, strategy specifications, and historical research for V-Signal.

## Guides

| Document                            | Contents                                                                                                         |
| ----------------------------------- | ---------------------------------------------------------------------------------------------------------------- |
| [Setup](SETUP.md)                   | One-time Firebase project setup, owner access, phone alerts, Windows startup, branch rules, and release signing  |
| [Architecture](architecture.md)     | Current dual-strategy (`Brkt3` and `V5`) system layout, Firestore collections, backtest sync, and Forward Health |
| [Development](development.md)       | Repository layout, CLI scripts, contract fixtures, Roborazzi visual tests, CI workflow, and release process      |
| [Original Build Plan](PLAN.md)      | Historical v0.1 build plan, phase log, and screen interaction decisions                                          |
| [Approved Design](design/README.md) | Original V5 visual mockups and screen design references                                                          |

## Production Strategies

| Document                                                 | Contents                                                                                  |
| -------------------------------------------------------- | ----------------------------------------------------------------------------------------- |
| [Brkt3 Specification](strategies/brkt3-spec.md)          | Frozen `BRKT3_G_NOBR_CTOI` rules, gates, presets, multi-cap modes, and backtest reference |
| [Brkt3 Forward Audit](strategies/brkt3-forward-audit.md) | Pre-registered post-`2026-12-24` live evaluation plan and Forward Health criteria         |
| [V5 Specification](strategies/v5-spec.md)                | Live V5 "on the cross" rules, settings, and differences from the original handoff         |
| [V5 Forward Audit](strategies/v5-forward-audit.md)       | Frozen pre-registered live statistical tests for V5                                       |

## Research and Releases

- [Research Index](research/README.md) - Clean-room backtests, blind Bybit validations, adversarial audits, Brkt4 candidates, and rejected ideas
- [Release Notes](../releases) - Per-version changelogs (`0.1.0` through `0.6.3`)
- [Reference Implementations](../reference) - Original V5 browser scanner HTML, TradingView Pine helper, and handoff document
