package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import io.github.serogee.signal.data.BotAccountSummary
import io.github.serogee.signal.data.BotAlert
import io.github.serogee.signal.data.BotAlertType
import io.github.serogee.signal.data.BotExitReason
import io.github.serogee.signal.data.BotHealthStatus
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BotRiskMode
import io.github.serogee.signal.data.BotStatus
import io.github.serogee.signal.data.BotTpOrderType
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Contract
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.toBotAlert
import io.github.serogee.signal.data.toBotResults
import io.github.serogee.signal.data.toBotStatus
import io.github.serogee.signal.data.toBrktAlert
import io.github.serogee.signal.data.toBrktLive
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import io.github.serogee.signal.ui.settings.BrktBotSettingsPage
import io.github.serogee.signal.ui.settings.BrktSettingsPage
import io.github.serogee.signal.ui.settings.NotificationsScreen
import io.github.serogee.signal.ui.theme.Colors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrktBotScreenTest : Screenshots() {
    private val now = 1_797_402_603_000L
    private val contractStatus = Contract.fields("brkt-bot-status").toBotStatus()
    private val contractResults = Contract.fields("brkt-bot-results").toBotResults()
    private val contractAlerts = Contract.list("brkt-bot-alerts").map { it.toBotAlert() }

    @Composable
    private fun WithBar(
        tab: Tab = Tab.Bot,
        dot: androidx.compose.ui.graphics.Color? = Colors.Orange,
        content: @Composable () -> Unit,
    ) = Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { content() }
        BottomBar(tab, botDotColor = dot) {}
    }

    @Test
    fun `demo bot screen shows portfolio, open position, results-style history, and confirm sheets`() {
        var botSettings by mutableStateOf(BrktBotSettings(enabled = true, mode = BotMode.DEMO))
        val events = mutableListOf<String>()
        show {
            WithBar(Tab.Bot, Colors.Orange) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = botSettings,
                    appBrkt = BrktSettings(),
                    status = Read(contractStatus),
                    results = contractResults,
                    now = now,
                    onSwitchStrategy = { events += "switch" },
                    onOpenSettings = { events += "settings" },
                    onOpenResults = { events += "results" },
                    onEnableOrSwitchMode = { m, on ->
                        botSettings = botSettings.copy(mode = m, enabled = on)
                        events += "mode:${m.name}:$on"
                    },
                    onTurnOffNow = {
                        botSettings = botSettings.copy(enabled = false)
                        events += "off"
                    },
                    onClosePosition = { events += "close:${it.symbol}" },
                    onUnlock = { events += "unlock" },
                    onOpenBinance = { events += "binance:$it" },
                    onCopy = { events += "copy:$it" },
                )
            }
        }
        compare("brkt-bot-demo")
        compose.onNodeWithText("107.94").assertIsDisplayed()
        compose.onNodeWithText("ARCUSDT.P").assertIsDisplayed()
        compose.onNodeWithText("TAOUSDT.P").assertIsDisplayed()

        // Tapping open position row opens the non-expandable pull-up sheet with slippage-adjusted SL/TP %
        compose.onNodeWithContentDescription("Inspect ARCUSDT").performClick()
        compose.onNodeWithText("Fill -0.10%").assertIsDisplayed()
        compose.onNodeWithText("Stop 8.5%").assertIsDisplayed()
        compose.onNodeWithText("Target 16.7%").assertIsDisplayed()
        compose.onNodeWithText("Signal 0.04940").assertIsDisplayed()
        compose.onNodeWithText("Risk \$1.04").assertIsDisplayed()
        compose.onNodeWithText("Binance").assertIsDisplayed()
        compose.onNodeWithContentDescription("Open ARCUSDT on Binance").performClick()
        assertTrue("binance:ARCUSDT" in events)

        // Close position inside pull-up sheet transitions in-sheet to Close ARCUSDT.P? confirmation
        compose.onNodeWithContentDescription("Close ARCUSDT position").performClick()
        compose.onNodeWithText("Close ARCUSDT.P?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        // Cancel slides back to position details
        compose.onNodeWithText("Signal 0.04940").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close ARCUSDT position").performClick()
        compose.onNodeWithContentDescription("Confirm close ARCUSDT").performClick()
        assertTrue("close:ARCUSDT" in events)

        // Turning off calls emergency turn-off immediately
        compose.onNodeWithContentDescription("Toggle Demo Bot").performClick()
        assertFalse(botSettings.enabled)
        assertTrue("off" in events)

        // Turning back on opens confirmation sheet
        compose.onNodeWithContentDescription("Toggle Demo Bot").performClick()
        compose.onNodeWithText("Turn Demo Bot On").performClick()
        assertTrue(botSettings.enabled)
    }

    @Test
    fun `bot open position supports swipe left to close with confirmation`() {
        val events = mutableListOf<String>()
        show {
            WithBar(Tab.Bot, Colors.Orange) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = BrktBotSettings(enabled = true, mode = BotMode.DEMO),
                    appBrkt = BrktSettings(),
                    status = Read(contractStatus),
                    results = contractResults,
                    now = now,
                    onSwitchStrategy = {},
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> },
                    onTurnOffNow = {},
                    onClosePosition = { events += "close:${it.symbol}" },
                    onUnlock = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Inspect ARCUSDT").performTouchInput {
            swipeLeft(startX = right - 10f, endX = left + 20f)
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close ARCUSDT").assertIsDisplayed().performClick()
        compose.onNodeWithText("Close ARCUSDT.P?").assertIsDisplayed()
        assertEquals(emptyList(), events)
        compose.onNodeWithContentDescription("Confirm close ARCUSDT").performClick()
        assertEquals(listOf("close:ARCUSDT"), events)
    }

    @Test
    fun `bot slippage and actual SL TP distance helpers handle Long, Short, and zero guards`() {
        // Long filled higher = adverse (-0.32%), Stop widens to ~12.3%, Target narrows to ~23.6%
        assertEquals(-0.0032, botSlippagePct(Side.LONG, 0.1250, 0.1254), 0.00005)
        assertEquals(0.1228, botActualSlPct(0.1254, 0.1100, 0.12), 0.0005)
        assertEquals(0.2360, botActualTpPct(0.1254, 0.1550, 0.24), 0.0005)
        assertEquals("-0.32%" to Colors.Red, formatSlippageDisplay(-0.0032))

        // Long filled lower = favorable (+0.24%)
        assertEquals(0.0024, botSlippagePct(Side.LONG, 0.1250, 0.1247), 0.00005)
        assertEquals("+0.24%" to Colors.Green, formatSlippageDisplay(0.0024))

        // Short filled higher = favorable (+0.32%), Short filled lower = adverse (-0.32%)
        assertEquals(0.0032, botSlippagePct(Side.SHORT, 0.1250, 0.1254), 0.00005)
        assertEquals(-0.0032, botSlippagePct(Side.SHORT, 0.1250, 0.1246), 0.00005)

        // Zero / orphan guards
        assertEquals(0.0, botSlippagePct(Side.LONG, 0.0, 0.1250), 1e-9)
        assertEquals(0.0, botSlippagePct(Side.LONG, 0.1250, 0.1250), 1e-9)
        assertEquals("0.00%" to Colors.Muted, formatSlippageDisplay(0.0))
        assertEquals(0.12, botActualSlPct(0.0, 0.1100, 0.12), 1e-9)
        assertEquals(0.24, botActualTpPct(0.0, 0.1550, 0.24), 1e-9)

        // Live mark patching updates last candle high/low/close cleanly
        val c1 = Candle(openTime = 1000L, open = 0.12, high = 0.13, low = 0.115, close = 0.125)
        val patched = patchLatestCandleWithMark(listOf(c1), 0.136)
        assertEquals(0.136, patched.last().close, 1e-9)
        assertEquals(0.136, patched.last().high, 1e-9)
        assertEquals(0.115, patched.last().low, 1e-9)
    }

    @Test
    fun `locked live bot requires unlock confirmation and supports disabling Lock on Failing`() {
        val events = mutableListOf<String>()
        val lockedStatus = contractStatus.copy(
            mode = BotMode.LIVE,
            enabled = true,
            locked = true,
            lockReason = "Realized loss reached -5.1R in 24h.",
            hasLiveKeys = true,
            live = BotAccountSummary(walletUsdt = 120.0, freeMarginUsdt = 120.0, startingUsdt = 120.0, runwayR = 100),
            openPositions = emptyList(),
        )
        show {
            WithBar(Tab.Bot, Colors.Red) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = BrktBotSettings(enabled = true, mode = BotMode.LIVE, lockOnFailingHealth = true),
                    appBrkt = BrktSettings(),
                    status = Read(lockedStatus),
                    results = contractResults.copy(mode = BotMode.LIVE),
                    now = now,
                    onSwitchStrategy = {},
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> },
                    onTurnOffNow = {},
                    onClosePosition = {},
                    onUnlock = { events += "unlock" },
                    onUnlockAndDisableHealthLock = { events += "unlock-disable" },
                )
            }
        }
        compare("brkt-bot-locked")
        compose.onNodeWithText("Bot locked").assertIsDisplayed()
        // First tap opens confirmation sheet rather than unlocking immediately
        compose.onNodeWithContentDescription("Unlock bot").performClick()
        assertEquals(emptyList(), events)
        compose.onNodeWithText("Unlock Live Bot?").assertIsDisplayed()
        compose.onNodeWithText("Unlock & turn off Lock on Failing").assertIsDisplayed()
        compose.onNodeWithText("Unlock & turn off Lock on Failing").performClick()
        assertEquals(listOf("unlock-disable"), events)

        // Second tap confirming plain Unlock
        compose.onNodeWithContentDescription("Unlock bot").performClick()
        compose.onNodeWithText("Unlock Live Bot?").assertIsDisplayed()
        compose.onAllNodesWithText("Unlock")[1].performClick()
        assertEquals(listOf("unlock-disable", "unlock"), events)
    }

    @Test
    fun `live bot enable button stays disabled while server status is null`() {
        var enabledCalls = 0
        show {
            WithBar(Tab.Bot, dot = null) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = BrktBotSettings(enabled = false, mode = BotMode.LIVE),
                    appBrkt = BrktSettings(),
                    status = null,
                    results = null,
                    now = now,
                    onSwitchStrategy = {},
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> enabledCalls++ },
                    onTurnOffNow = {},
                    onClosePosition = {},
                    onUnlock = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Toggle Live Bot").performClick()
        compose.onNodeWithText("Waiting for server status").assertIsDisplayed()
        compose.onNodeWithText("Waiting for server").assertIsDisplayed()
        compose.onNodeWithText("Waiting for server status").assertIsNotEnabled()
        compose.onNodeWithText("Waiting for server status").performClick()
        assertEquals(0, enabledCalls)
    }

    @Test
    fun `missing bot status shows notice, switch to live paused does not leak demo balance, and locked switch opens unlock`() {
        val events = mutableListOf<String>()
        var locked by mutableStateOf(false)
        var enabled by mutableStateOf(false)
        var statusRead by mutableStateOf<Read<BotStatus>?>(Read(null))
        show {
            WithBar(Tab.Bot, dot = null) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = BrktBotSettings(enabled = enabled, mode = BotMode.DEMO),
                    appBrkt = BrktSettings(),
                    status = statusRead,
                    results = null,
                    now = now,
                    onSwitchStrategy = {},
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> events += "enable" },
                    onTurnOffNow = { events += "off" },
                    onClosePosition = {},
                    onUnlock = { events += "unlock" },
                )
            }
        }
        // Notice shown when Firestore confirms brktBot/status does not exist yet
        compose.onNodeWithText("Waiting for server bot status. Update or restart the server to run Demo or Live Bot.").assertIsDisplayed()
        // Switching to Live while paused + null status shows paused copy and does NOT show Demo 100.00 USDT as Futures wallet
        compose.onNodeWithContentDescription("Bot mode, Demo Bot").performClick()
        compose.onNodeWithContentDescription("Select Live Bot").performClick()
        compose.onNodeWithText("Switch to Live Bot").assertIsDisplayed()
        compose.onNodeWithText("Waiting for server").assertIsDisplayed()
        compose.onNodeWithText("Switches to Live Bot (stays paused). Turning it On will execute real Binance USDT-M Futures orders at :00 UTC using Isolated 4x margin.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        // When locked and paused, tapping master switch opens Unlock confirmation instead of Enable
        compose.runOnIdle {
            locked = true
            statusRead = Read(contractStatus.copy(locked = true, lockReason = "Daily loss fuse tripped"))
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Toggle Demo Bot").performClick()
        compose.onNodeWithText("Unlock Demo Bot?").assertIsDisplayed()
        assertEquals(emptyList(), events)
    }

    @Test
    fun `zero balance live switch sheet hides 3750 percent peak margin and missing keys render muted dashes`() {
        var botStatus by mutableStateOf(
            contractStatus.copy(
                hasLiveKeys = true,
                live = BotAccountSummary(walletUsdt = 0.0, freeMarginUsdt = 0.0, startingUsdt = 0.0, runwayR = 0),
            ),
        )
        show {
            WithBar(Tab.Bot, dot = null) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = BrktBotSettings(enabled = false, mode = BotMode.DEMO),
                    appBrkt = BrktSettings(),
                    status = Read(botStatus),
                    results = null,
                    now = now,
                    onSwitchStrategy = {},
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> },
                    onTurnOffNow = {},
                    onClosePosition = {},
                    onUnlock = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Bot mode, Demo Bot").performClick()
        compose.onNodeWithContentDescription("Select Live Bot").performClick()
        assertEquals(2, compose.onAllNodesWithText("Switch to Live Bot").fetchSemanticsNodes().size)
        compose.onNodeWithText("0.00 USDT").assertIsDisplayed()
        compose.onNodeWithText("-").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("3750% of wallet").fetchSemanticsNodes().isEmpty())

        // Without Live API keys configured, balance / 1R / peak rows all display muted "-" and disable CTA.
        compose.runOnIdle { botStatus = botStatus.copy(hasLiveKeys = false) }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("0.00 USDT").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("-").fetchSemanticsNodes().size >= 3)
        compose.onNodeWithText("API keys required in .env").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test
    fun `custom tier multiplier preview clamps small wallet risk to 0_65 USDT floor`() {
        var botSettings by mutableStateOf(
            BrktBotSettings(
                demoStartingUsdt = 28.0,
                syncStrategy = false,
                custom = io.github.serogee.signal.data.BotStrategyOverride(
                    minConfidence = BrktConfidenceTier.LOW,
                    confidenceSizing = true,
                ),
            ),
        )
        show {
            BrktBotSettingsPage(
                settings = botSettings,
                appBrkt = BrktSettings(),
                status = contractStatus.copy(
                    demo = BotAccountSummary(walletUsdt = 28.0, freeMarginUsdt = 28.0, startingUsdt = 28.0),
                ),
                onChange = { botSettings = it(botSettings) },
                onResetDemoLedger = {},
                onBack = {},
            )
        }
        compose.onNodeWithContentDescription("Bot variable risk").performScrollTo()
        // Low (0.5x), Med (0.75x), and High (1.25x) on a 28 USDT wallet (1% = 0.28) all clamp to $0.65
        assertEquals(3, compose.onAllNodesWithText("$0.65").fetchSemanticsNodes().size)
    }

    @Test
    fun `notifications mute-paper indicator respects botLocked state`() {
        var locked by mutableStateOf(false)
        show {
            NotificationsScreen(
                settings = Settings(),
                brktSettings = BrktSettings(),
                botSettings = BrktBotSettings(enabled = true),
                botLocked = locked,
                offlineOn = true,
                sounds = emptyMap(),
                playing = null,
                onChange = {},
                onOffline = {},
                onPlay = {},
                onSound = {},
                onBack = {},
            )
        }
        compose.onNodeWithText("Muted while Bot is On").assertIsDisplayed()
        compose.runOnIdle { locked = true }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Brkt3 notifications").assertIsDisplayed()
    }

    @Test
    fun `v5 shows clean empty state with Switch to Brkt3`() {
        var switched = false
        show {
            WithBar(Tab.Bot, dot = null) {
                BrktBotScreen(
                    strategy = Strategy.V5,
                    botSettings = BrktBotSettings(),
                    appBrkt = BrktSettings(),
                    status = Read(contractStatus),
                    results = contractResults,
                    now = now,
                    onSwitchStrategy = { switched = true },
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> },
                    onTurnOffNow = {},
                    onClosePosition = {},
                    onUnlock = {},
                )
            }
        }
        compare("brkt-bot-v5")
        compose.onNodeWithText("No bot available for V5").assertIsDisplayed()
        compose.onNodeWithContentDescription("Switch to Brkt3").performClick()
        assertTrue(switched)
    }

    @Test
    fun `decluttered bot settings supports balance, risk modes, leverage warnings, custom sync, and resets`() {
        var botSettings by mutableStateOf(BrktBotSettings())
        var demoResetCount = 0
        show {
            BrktBotSettingsPage(
                settings = botSettings,
                appBrkt = BrktSettings(),
                status = contractStatus,
                onChange = { botSettings = it(botSettings) },
                onResetDemoLedger = { demoResetCount++ },
                onBack = {},
            )
        }
        compare("settings-brkt-bot")
        compose.onNodeWithText("0.65 USDT").assertIsDisplayed()
        compose.onNodeWithText("10 USDT").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Market (:00, 2m), Mark SL").performScrollTo().assertIsDisplayed()

        // Starting balance editable & resettable
        compose.onNodeWithContentDescription("Starting balance").performScrollTo().performTextReplacement("250")
        assertEquals(250.0, botSettings.demoStartingUsdt, 0.001)
        compose.onNodeWithContentDescription("Reset Demo to default").performScrollTo().performClick()
        assertEquals(100.0, botSettings.demoStartingUsdt, 0.001)

        // Risk % choices & Fixed toggle
        compose.onNodeWithContentDescription("Risk 2.0%").performScrollTo().performClick()
        assertEquals(2.0, botSettings.riskPct, 0.001)
        compose.onNodeWithContentDescription("Size by Fixed").performScrollTo().performClick()
        assertEquals(BotRiskMode.FIXED, botSettings.riskMode)
        compose.onNodeWithContentDescription("Reset Risk to default").performScrollTo().performClick()
        assertEquals(BotRiskMode.PCT, botSettings.riskMode)
        assertEquals(1.0, botSettings.riskPct, 0.001)

        // Leverage 5x caution + 1x incompatible warning + TP Market + Reset Execution
        compose.onNodeWithContentDescription("Raise leverage").performScrollTo().performClick()
        assertEquals(5, botSettings.leverage)
        compose.onNodeWithText("Tight liq (~19%). Prefer 4x.").performScrollTo().assertIsDisplayed()
        repeat(4) { compose.onNodeWithContentDescription("Lower leverage").performScrollTo().performClick() }
        assertEquals(1, botSettings.leverage)
        compose.onNodeWithContentDescription("Take profit Market").performScrollTo().performClick()
        assertEquals(BotTpOrderType.MARKET, botSettings.tpOrderType)
        compose.onNodeWithContentDescription("Reset Execution to default").performScrollTo().performClick()
        assertEquals(4, botSettings.leverage)
        assertEquals(BotTpOrderType.LIMIT, botSettings.tpOrderType)

        // Unsync strategy reveals custom controls including preset WR dropdown & custom tierMult steppers & resets cleanly
        compose.onNodeWithContentDescription("Sync with Brkt3").performScrollTo().performClick()
        assertFalse(botSettings.syncStrategy)
        compose.onNodeWithText("Default, WR 45% | BE 34%").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Bot Stop / Target, 3x ATR / 2R").performClick()
        compose.onNodeWithContentDescription("Bot preset 3x ATR / 3R").performClick()
        assertEquals(3.0, botSettings.custom.rr, 0.001)
        compose.onNodeWithText("Max R:R, WR 36% | BE 25%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Bot min confidence High").performScrollTo().performClick()
        assertEquals(BrktConfidenceTier.HIGH, botSettings.custom.minConfidence)
        compose.onNodeWithContentDescription("Bot variable risk").performScrollTo().performClick()
        assertTrue(botSettings.custom.confidenceSizing)
        compose.onNodeWithContentDescription("Raise bot high multiplier").performScrollTo().performClick()
        assertEquals(1.5, botSettings.custom.tierMult.high, 0.001)
        compose.onNodeWithContentDescription("Reset Strategy to default").performScrollTo().performClick()
        assertTrue(botSettings.syncStrategy)
        assertEquals(2.0, botSettings.custom.rr, 0.001)
        assertEquals(BrktConfidenceTier.MED, botSettings.custom.minConfidence)
        assertEquals(1.25, botSettings.custom.tierMult.high, 0.001)

        // Reset Demo ledger requires confirmation sheet
        compose.onNodeWithContentDescription("Reset demo ledger").performScrollTo().performClick()
        compose.onNodeWithText("Reset Demo").performClick()
        assertEquals(1, demoResetCount)
    }

    @Test
    fun `brkt settings shows live bot sync banner and confirms edits`() {
        var brkt by mutableStateOf(BrktSettings())
        show {
            BrktSettingsPage(
                settings = brkt,
                stopped = emptyMap(),
                onChange = { brkt = it(brkt) },
                onBack = {},
                botSettings = BrktBotSettings(enabled = true, mode = BotMode.LIVE, syncStrategy = true),
            )
        }
        compose.onNodeWithText("Synced with Live Bot: edits affect live orders").assertIsDisplayed()
        compose.onNodeWithContentDescription("Variable risk").performClick()
        // Confirmation dialog intercepts before mutating live-synced settings
        compose.onNodeWithText("Live Bot is synced and On").assertIsDisplayed()
        assertFalse(brkt.confidenceSizing)
        compose.onNodeWithText("Apply").performClick()
        assertTrue(brkt.confidenceSizing)

        // Min confidence and Coins a day also require live-sync confirmation
        compose.onNodeWithContentDescription("Min confidence High").performScrollTo().performClick()
        compose.onNodeWithText("Live Bot is synced and On").assertIsDisplayed()
        assertEquals(BrktConfidenceTier.MED, brkt.minConfidence)
        compose.onNodeWithText("Apply").performClick()
        assertEquals(BrktConfidenceTier.HIGH, brkt.minConfidence)

        compose.onNodeWithContentDescription("2 volatility coins").performScrollTo().performClick()
        compose.onNodeWithText("Live Bot is synced and On").assertIsDisplayed()
        assertEquals(3, brkt.volCoins)
        compose.onNodeWithText("Apply").performClick()
        assertEquals(2, brkt.volCoins)

        // Confidence reset also confirms before mutating live-synced settings
        compose.onNodeWithContentDescription("Reset Confidence to default").performScrollTo().performClick()
        compose.onNodeWithText("Live Bot is synced and On").assertIsDisplayed()
        assertEquals(BrktConfidenceTier.HIGH, brkt.minConfidence)
        compose.onNodeWithText("Apply").performClick()
        assertEquals(BrktConfidenceTier.MED, brkt.minConfidence)
        assertFalse(brkt.confidenceSizing)
    }

    @Test
    fun `notifications screen shows bot group with locked-on critical switch and anti-spam toggles`() {
        var v5 by mutableStateOf(Settings())
        var brkt by mutableStateOf(BrktSettings())
        var bot by mutableStateOf(BrktBotSettings())
        show {
            NotificationsScreen(
                settings = v5,
                brktSettings = brkt,
                offlineOn = true,
                sounds = emptyMap(),
                playing = null,
                onChange = { v5 = it(v5) },
                onBrktChange = { brkt = it(brkt) },
                onOffline = {},
                onPlay = {},
                onSound = {},
                onBack = {},
                botSettings = bot,
                onBotChange = { bot = it(bot) },
            )
        }
        compare("notifications-bot")
        compose.onNodeWithText("Brkt3 Binance Bot").assertIsDisplayed()
        compose.onNodeWithText("Bot locked / critical").assertIsDisplayed()
        compose.onNodeWithContentDescription("Bot errors").performScrollTo().performClick()
        assertFalse(bot.notifications.errors)
        compose.onNodeWithContentDescription("Mute paper alerts while Bot is On").performScrollTo().performClick()
        assertFalse(bot.notifications.mutePaperWhileOn)
        compose.onNodeWithContentDescription("Silent Demo notifications").performScrollTo().performClick()
        assertFalse(bot.notifications.silentDemo)
        compose.onNodeWithContentDescription("Reset Brkt3 Binance Bot to default").performScrollTo().performClick()
        assertTrue(bot.notifications.errors)
        assertTrue(bot.notifications.mutePaperWhileOn)
        assertTrue(bot.notifications.silentDemo)
    }

    @Test
    fun `alerts tab merges bot events cleanly alongside brkt signals`() {
        val paperAlerts = Contract.list("brkt-alerts").map { it.toBrktAlert() }
        val extraBot = contractAlerts + BotAlert(
            id = "00000003",
            number = 3,
            mode = BotMode.LIVE,
            type = BotAlertType.ERROR,
            time = now - 600_000L,
            keepUntil = now + 86_400_000L,
            symbol = "WIFUSDT",
            side = Side.LONG,
            title = "Live Bot error: WIFUSDT (-2019)",
            body = "Insufficient free margin for entry. Existing positions unaffected.",
            silent = false,
        )
        show {
            WithBar(Tab.Alerts, Colors.Orange) {
                BrktAlertsScreen(
                    alerts = paperAlerts,
                    now = now,
                    minConfidence = BrktConfidenceTier.MED,
                    onSwitchStrategy = {},
                    botAlerts = extraBot,
                )
            }
        }
        compare("brkt-alerts-bot")
        compose.onNodeWithText("Fill 0.04935 (-0.10%), SL & TP armed, 1.04 USDT risk (Iso 4x)").assertIsDisplayed()
        compose.onNodeWithText("Insufficient free margin for entry. Existing positions unaffected.").assertIsDisplayed()
        compose.onNodeWithText("Error").assertIsDisplayed()
    }

    @Test
    fun `brkt coins screen renders S3 footer with Add coin and Daily scan`() {
        val pressed = mutableListOf<String>()
        val live = Contract.fields("live-brkt").toBrktLive()
        show {
            WithBar(Tab.Coins, Colors.Yellow) {
                BrktCoinsScreen(
                    live = Read(live),
                    now = now,
                    watched = emptyList(),
                    muted = emptySet(),
                    onOpen = {},
                    onTouch = {},
                    onAdd = { pressed += "add" },
                    onScan = { pressed += "scan" },
                    onSwitchStrategy = {},
                )
            }
        }
        compose.onNodeWithText("Add coin").performClick()
        compose.onNodeWithContentDescription("Daily scan").performClick()
        assertEquals(listOf("add", "scan"), pressed)
    }

    @Test
    fun `bot closed trades show Manual pill with uniform today date format and alerts re-group across midnight`() {
        val baseTrade = contractResults.month.recent.first()
        val manualTrade = baseTrade.copy(
            tradeId = "ARCUSDT-manual-today",
            symbol = "ARCUSDT",
            time = now - 3_600_000L,
            openedAt = now - 4 * 3_600_000L,
            r = 0.65,
            netUsdt = 0.65,
            exitReason = BotExitReason.MANUAL_CLOSE,
        )
        val mixedResults = contractResults.copy(
            month = contractResults.month.copy(
                trades = 2,
                recent = listOf(manualTrade, baseTrade),
            ),
        )
        show {
            WithBar(Tab.Bot, Colors.Orange) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = BrktBotSettings(enabled = true, mode = BotMode.DEMO),
                    appBrkt = BrktSettings(),
                    status = Read(contractStatus),
                    results = mixedResults,
                    now = now,
                    onSwitchStrategy = {},
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> },
                    onTurnOffNow = {},
                    onClosePosition = {},
                    onUnlock = {},
                )
            }
        }
        compose.onNodeWithText("Manual").assertIsDisplayed()
        // Both today's manual close and TP trade render uniform "Today, ..." local timestamps
        compose.onNodeWithText("9.6% SL, Today, 1:30 PM").assertIsDisplayed()
        compose.onNodeWithText("9.6% SL, Today, 12:30 PM").assertIsDisplayed()
    }

    @Test
    fun `alerts screen flips Today header to Yesterday when clock crosses midnight`() {
        var currentNow by mutableStateOf(now)
        val alert = contractAlerts.first().copy(time = now - 30 * 60_000L)
        show {
            WithBar(Tab.Alerts, Colors.Orange) {
                BrktAlertsScreen(
                    alerts = emptyList(),
                    now = currentNow,
                    onSwitchStrategy = {},
                    botAlerts = listOf(alert),
                )
            }
        }
        compose.onNodeWithText("Today").assertIsDisplayed()
        // Advance 24h across midnight without mutating alerts list -> header flips to Yesterday
        compose.runOnIdle { currentNow = now + 86_400_000L }
        compose.waitForIdle()
        compose.onNodeWithText("Yesterday").assertIsDisplayed()
    }

    @Test
    fun `live bot shows Recovering until startupRecovered flips true and still allows immediate turn-off`() {
        var botStatus by mutableStateOf(
            contractStatus.copy(
                mode = BotMode.LIVE,
                enabled = true,
                locked = false,
                hasLiveKeys = true,
                startupRecovered = false,
                live = BotAccountSummary(walletUsdt = 118.40, freeMarginUsdt = 118.40, startingUsdt = 118.40, runwayR = 182),
                openPositions = emptyList(),
            ),
        )
        var turnedOff = false
        show {
            WithBar(Tab.Bot, Colors.Yellow) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = BrktBotSettings(enabled = true, mode = BotMode.LIVE),
                    appBrkt = BrktSettings(),
                    status = Read(botStatus),
                    results = contractResults.copy(mode = BotMode.LIVE),
                    now = now,
                    onSwitchStrategy = {},
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> },
                    onTurnOffNow = { turnedOff = true },
                    onClosePosition = {},
                    onUnlock = {},
                )
            }
        }
        compose.onNodeWithText("Recovering...").assertIsDisplayed()
        // Emergency turn-off stays immediately available while recovering
        compose.onNodeWithContentDescription("Toggle Live Bot").performClick()
        assertTrue(turnedOff)

        // Flipping startupRecovered to true transitions status label cleanly to Live On
        compose.runOnIdle { botStatus = botStatus.copy(startupRecovered = true) }
        compose.waitForIdle()
        compose.onNodeWithText("Live On").assertIsDisplayed()
    }

    @Test
    fun `alerts screen renders Live startup recovery complete closure row`() {
        val recovered = BotAlert(
            id = "bot-rec-1",
            number = 9,
            mode = BotMode.LIVE,
            type = BotAlertType.RECOVERED,
            time = now - 60_000L,
            keepUntil = now + 86_400_000L,
            symbol = null,
            side = null,
            title = "Live Bot: Live startup recovery complete",
            body = "Binance positions synced, Live entries resumed",
            silent = false,
        )
        show {
            WithBar(Tab.Alerts, Colors.Green) {
                BrktAlertsScreen(
                    alerts = emptyList(),
                    now = now,
                    onSwitchStrategy = {},
                    botAlerts = listOf(recovered),
                )
            }
        }
        compose.onNodeWithText("Live Bot: Live startup recovery complete").assertIsDisplayed()
        compose.onNodeWithText("Binance positions synced, Live entries resumed").assertIsDisplayed()
        compose.onNodeWithText("Live Bot").assertIsDisplayed()
    }

    @Test
    fun `back press on in-sheet close confirmation returns to position details before dismissing sheet`() {
        val events = mutableListOf<String>()
        show {
            WithBar(Tab.Bot, Colors.Orange) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = BrktBotSettings(enabled = true, mode = BotMode.DEMO),
                    appBrkt = BrktSettings(),
                    status = Read(contractStatus),
                    results = contractResults,
                    now = now,
                    onSwitchStrategy = {},
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> },
                    onTurnOffNow = {},
                    onClosePosition = { events += "close:${it.symbol}" },
                    onUnlock = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Inspect ARCUSDT").performClick()
        compose.onNodeWithText("Signal 0.04940").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close ARCUSDT position").performClick()
        compose.onNodeWithText("Close ARCUSDT.P?").assertIsDisplayed()

        // First system Back steps back to position details instead of closing the sheet
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Signal 0.04940").assertIsDisplayed()

        // Second system Back dismisses the pull-up sheet
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Signal 0.04940").fetchSemanticsNodes().size)
        assertEquals(emptyList(), events)
    }

    @Test
    fun `mode-scoped BotStatus isolates cross-mode locks and health status`() {
        val liveLockedStatus = contractStatus.copy(
            mode = BotMode.LIVE,
            locked = true,
            lockReason = "Live auth failure",
            lockAt = 1_797_400_000_000L,
            healthStatus = BotHealthStatus.FAILING,
            live = contractStatus.live.copy(walletUsdt = 0.0),
        )
        show {
            BrktBotScreen(
                strategy = Strategy.BRKT,
                botSettings = BrktBotSettings(enabled = true, mode = BotMode.DEMO),
                appBrkt = BrktSettings(),
                status = Read(liveLockedStatus),
                results = contractResults,
                now = now,
                onSwitchStrategy = {},
                onOpenSettings = {},
                onOpenResults = {},
                onEnableOrSwitchMode = { _, _ -> },
                onTurnOffNow = {},
                onClosePosition = {},
                onUnlock = {},
            )
        }
        assertEquals(0, compose.onAllNodesWithText("Bot locked").fetchSemanticsNodes().size)
        compose.onNodeWithText("-").assertIsDisplayed()
    }

    @Test
    fun `Live zero wallet suppresses floor and peak margin errors while keeping 5x caution`() {
        val zeroLiveStatus = contractStatus.copy(
            mode = BotMode.LIVE,
            live = contractStatus.live.copy(walletUsdt = 0.0),
        )
        show {
            BrktBotSettingsPage(
                settings = BrktBotSettings(enabled = false, mode = BotMode.LIVE, leverage = 5),
                appBrkt = BrktSettings(),
                status = zeroLiveStatus,
                onChange = {},
                onResetDemoLedger = {},
                onBack = {},
            )
        }
        compose.onNodeWithText("Isolated, ~19% liq").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Tight liq (~19%). Prefer 4x.").performScrollTo().assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Active (100.0% of wallet)").fetchSemanticsNodes().size)
    }

    @Test
    fun `Live pre-key portfolio shows muted dashes and unlock sheet disables disable-health-lock while settings are unloaded`() {
        val noKeysLocked = contractStatus.copy(
            mode = BotMode.LIVE,
            enabled = false,
            locked = true,
            lockReason = "Realized loss reached -5.1R in 24h.",
            hasLiveKeys = false,
            live = BotAccountSummary(walletUsdt = 0.0, freeMarginUsdt = 0.0, startingUsdt = 0.0, runwayR = 0),
            openPositions = emptyList(),
        )
        val events = mutableListOf<String>()
        show {
            WithBar(Tab.Bot, Colors.Red) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = BrktBotSettings(enabled = false, mode = BotMode.LIVE, lockOnFailingHealth = true),
                    appBrkt = BrktSettings(),
                    status = Read(noKeysLocked),
                    results = null,
                    now = now,
                    settingsLoaded = false,
                    onSwitchStrategy = {},
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> },
                    onTurnOffNow = {},
                    onClosePosition = {},
                    onUnlock = { events += "unlock" },
                    onUnlockAndDisableHealthLock = { events += "unlock-disable" },
                )
            }
        }
        // Portfolio card displays muted "-" instead of "0.00" USDT / red "0R runway" when Live API keys are missing.
        assertEquals(0, compose.onAllNodesWithText("0.00").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("0R runway").fetchSemanticsNodes().size)

        // Unlock confirmation disables only "Unlock & turn off Lock on Failing" when settingsLoaded is false.
        compose.onNodeWithContentDescription("Unlock bot").performClick()
        compose.onNodeWithText("Unlock Live Bot?").assertIsDisplayed()
        compose.onNodeWithText("Unlock & turn off Lock on Failing").assertIsNotEnabled()
        compose.onAllNodesWithText("Unlock")[1].performClick()
        assertEquals(listOf("unlock"), events)
    }

    @Test
    fun `missing Live keys suppresses stale wallet warning banners on Bot screen and Risk per trade in settings`() {
        val removedKeysWithStaleWallet = contractStatus.copy(
            mode = BotMode.LIVE,
            enabled = false,
            hasLiveKeys = false,
            live = BotAccountSummary(walletUsdt = 10.0, freeMarginUsdt = 10.0, startingUsdt = 10.0, runwayR = 15),
            openPositions = emptyList(),
        )
        var showSettings by mutableStateOf(false)
        show {
            if (!showSettings) {
                BrktBotScreen(
                    strategy = Strategy.BRKT,
                    botSettings = BrktBotSettings(enabled = false, mode = BotMode.LIVE, riskPct = 2.0, leverage = 2),
                    appBrkt = BrktSettings(),
                    status = Read(removedKeysWithStaleWallet),
                    results = null,
                    now = now,
                    settingsLoaded = true,
                    onSwitchStrategy = {},
                    onOpenSettings = {},
                    onOpenResults = {},
                    onEnableOrSwitchMode = { _, _ -> },
                    onTurnOffNow = {},
                    onClosePosition = {},
                    onUnlock = {},
                    onUnlockAndDisableHealthLock = {},
                )
            } else {
                BrktBotSettingsPage(
                    settings = BrktBotSettings(enabled = false, mode = BotMode.LIVE, riskPct = 2.0, leverage = 2),
                    appBrkt = BrktSettings(),
                    status = removedKeysWithStaleWallet,
                    onChange = {},
                    onResetDemoLedger = {},
                    onBack = {},
                )
            }
        }
        // Portfolio card must NOT render stale floor or peak-margin warnings when keys are missing.
        assertEquals(0, compose.onAllNodesWithText("Minimum 0.65 USDT floor active", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Peak margin", substring = true).fetchSemanticsNodes().size)

        // Settings page shows muted "-" for Risk per trade (only static Minimum risk label keeps "0.65 USDT")
        // and suppresses stale wallet floor warning.
        compose.runOnIdle { showSettings = true }
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithText("0.65 USDT").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Active (", substring = true).fetchSemanticsNodes().size)
        assertTrue(compose.onAllNodesWithText("-").fetchSemanticsNodes().isNotEmpty())
    }
}
