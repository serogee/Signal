package io.github.serogee.signal.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import io.github.serogee.signal.alerts.AlertChannel
import io.github.serogee.signal.data.AlertType
import io.github.serogee.signal.data.BrktAlertType
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktTierMult
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Release
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Stopped
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.data.UpdateState
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class SettingsTest : Screenshots() {
    private var settings by mutableStateOf(Settings())
    private var brktSettings by mutableStateOf(BrktSettings())
    private var brktLevelHints by mutableStateOf(BrktLevelHints())
    private var brktRememberEnterNow by mutableStateOf(false)
    private var openDirection by mutableStateOf(OpenDirection.ENTRY)
    private var timeDisplay by mutableStateOf(TimeDisplay.LOCAL)
    private val fixedNow = 1_797_402_603_000L
    private val pressed = mutableListOf<String>()

    @Composable
    private fun WithBar(content: @Composable () -> Unit) = Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { content() }
        BottomBar(Tab.Settings) {}
    }

    @Composable
    private fun Hub(
        serverIsOn: Boolean? = true,
        update: UpdateState = UpdateState.Idle,
    ) = WithBar {
        SettingsScreen(
            settings = settings,
            brktSettings = brktSettings,
            serverIsOn = serverIsOn,
            version = "0.1.0",
            update = update,
            onV5 = { pressed += "v5" },
            onBrkt = { pressed += "brkt" },
            onNotifications = { pressed += "notifications" },
            onPhoneSetup = { pressed += "phone" },
            onUpdate = { pressed += "update" },
            openDirection = openDirection,
            onOpenDirection = { openDirection = it },
            timeDisplay = timeDisplay,
            onTimeDisplay = { timeDisplay = it },
            now = fixedNow,
            botSettings = BrktBotSettings(),
            onBrktBot = { pressed += "bot" },
        )
    }

    @Composable
    private fun V5Page(stopped: Map<MarketChange, Stopped> = emptyMap()) = V5SettingsPage(
        settings = settings,
        stopped = stopped,
        onChange = { settings = it(settings) },
        onBigger = { pressed += "bigger" },
        onBack = { pressed += "back" },
    )

    @Composable
    private fun BrktPage(stopped: Map<MarketChange, Stopped> = emptyMap()) = BrktSettingsPage(
        settings = brktSettings,
        stopped = stopped,
        onChange = { brktSettings = it(brktSettings) },
        onBack = { pressed += "back" },
        levelHints = brktLevelHints,
        onLevelHints = { brktLevelHints = it },
        rememberEnterNow = brktRememberEnterNow,
        onRememberEnterNow = { brktRememberEnterNow = it },
    )

    @Test
    fun `the approved settings hub`() {
        show { Hub() }
        compare("settings")
        compose.onNodeWithText("Open direction").assertIsDisplayed()
        compose.onNodeWithText("Track entry, profit right").assertIsDisplayed()
        compose.onNodeWithContentDescription("Open direction Price").performClick()
        assertEquals(OpenDirection.PRICE, openDirection)
        compose.onNodeWithText("Track price, up right").assertIsDisplayed()
        compose.onNodeWithContentDescription("Open direction Entry").performClick()
        assertEquals(OpenDirection.ENTRY, openDirection)
        compose.onNodeWithText("Time display").assertIsDisplayed()
        compose.onNodeWithText("Your timezone (UTC+8)").assertIsDisplayed()
        compose.onNodeWithContentDescription("Time display UTC").performClick()
        assertEquals(TimeDisplay.UTC, timeDisplay)
        compose.onNodeWithText("Exchange UTC clock").assertIsDisplayed()
        compose.onNodeWithContentDescription("Time display Local").performClick()
        assertEquals(TimeDisplay.LOCAL, timeDisplay)
        compose.onNodeWithContentDescription("Open V5 settings").performClick()
        compose.onNodeWithContentDescription("Open Brkt3 settings").performClick()
        compose.onNodeWithContentDescription("Open Brkt3 Binance Bot settings").performScrollTo().performClick()
        for (row in listOf("Notifications", "Phone setup")) {
            compose.onNodeWithText(row).performScrollTo().performClick()
        }
        assertEquals(listOf("v5", "brkt", "bot", "notifications", "phone"), pressed)

        // Settings hub summary displays each cap mode accurately, defaulting to 3L+3S.
        compose.onNodeWithText("$0.65, Med+ flat, 3+0 list, 3L+3S").performScrollTo().assertIsDisplayed()
        brktSettings = BrktSettings(maxOpen = 5, maxPerSide = 0)
        compose.waitForIdle()
        compose.onNodeWithText("$0.65, Med+ flat, 3+0 list, max 5").assertIsDisplayed()
        brktSettings = BrktSettings(maxOpen = 3, maxPerSide = 0)
        compose.waitForIdle()
        compose.onNodeWithText("$0.65, Med+ flat, 3+0 list, max 3").assertIsDisplayed()
        brktSettings = BrktSettings(maxOpen = 0, maxPerSide = 0)
        compose.waitForIdle()
        compose.onNodeWithText("$0.65, Med+ flat, 3+0 list, unlimited").assertIsDisplayed()
    }

    @Test
    fun `the server is offline`() {
        show { Hub(serverIsOn = false) }
        compose.onNodeWithText("Offline").performScrollTo()
        compare("settings-offline")
    }

    @Test
    fun `each step of an update`() {
        var update by mutableStateOf<UpdateState>(UpdateState.Idle)
        show { Hub(update = update) }
        compose.onNodeWithText("Check").performScrollTo()
        compare("settings-end")
        val buttons = listOf(
            UpdateState.Idle to "Check",
            UpdateState.Found(Release("0.2.0", 200)) to "Get 0.2.0",
            UpdateState.Ready(File("new.apk")) to "Install",
            UpdateState.Failed to "Try again",
        )
        for ((state, text) in buttons) {
            update = state
            compose.onNodeWithText(text).performScrollTo().performClick()
        }
        assertEquals(List(buttons.size) { "update" }, pressed)
        val waiting = listOf(
            UpdateState.Checking to "Checking",
            UpdateState.Downloading(40) to "40%",
            UpdateState.UpToDate to "Up to date",
        )
        for ((state, text) in waiting) {
            update = state
            compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `v5 settings page steps, inputs, and group resets`() {
        show { V5Page() }
        compare("settings-v5")
        compose.onNodeWithText("Bigger").performClick()
        assertEquals(listOf("bigger"), pressed)
        compose.onNodeWithContentDescription("Raise risk per trade (1r)").performClick()
        assertEquals(0.5, settings.risk)
        compose.onNodeWithText("$12.50").assertIsDisplayed()
        compose.onNodeWithContentDescription("Lower stop loss").performClick()
        assertEquals(3.5, settings.stopLoss)
        compose.onNodeWithContentDescription("Take profit").performTextReplacement("7,25")
        assertEquals(7.25, settings.takeProfit)
        compose.onNodeWithContentDescription("Take profit").performTextReplacement(".")
        compose.onNodeWithContentDescription("Take profit").performImeAction()
        assertEquals(7.25, settings.takeProfit)
        compose.onNodeWithContentDescription("Reset Order to default").performClick()
        assertEquals(0.4, settings.risk)
        assertEquals(4.0, settings.stopLoss)
        assertEquals(8.0, settings.takeProfit)
    }

    @Test
    fun `a step never leaves the limits`() {
        settings = Settings(stopLoss = 0.5, risk = 0.1)
        show { V5Page() }
        compose.onNodeWithContentDescription("Lower stop loss").performClick()
        compose.onNodeWithContentDescription("Lower risk per trade (1r)").performClick()
        assertEquals(Settings(stopLoss = 0.5, risk = 0.1), settings)
        compose.onNodeWithContentDescription("Risk per trade (1R)").performTextReplacement("0.05")
        compose.onNodeWithContentDescription("Lower risk per trade (1r)").performClick()
        assertEquals(0.05, settings.risk)
    }

    @Test
    fun `a position that Binance does not accept is red`() {
        settings = Settings(risk = 0.1)
        show { V5Page() }
        compose.onNodeWithText("$2.50, minimum is $5").assertIsDisplayed()
    }

    @Test
    fun `v5 filters, coin counts, and resets`() {
        show { V5Page() }
        compose.onNodeWithContentDescription("3 volatility coins").performScrollTo().performClick()
        compose.onNodeWithContentDescription("0 volume spike coins").performScrollTo().performClick()
        assertEquals(3, settings.volCoins)
        assertEquals(0, settings.spikeCoins)
        compose.onNodeWithContentDescription("Reset Coins a day to default").performScrollTo().performClick()
        assertEquals(2, settings.volCoins)
        assertEquals(2, settings.spikeCoins)
        compose.onNodeWithContentDescription("Altcoins").performScrollTo().performClick()
        compose.onNodeWithContentDescription("1 volume spike coin").performScrollTo().performClick()
        assertEquals(Settings(altFilter = false, spikeCoins = 1), settings)
        compose.onNodeWithContentDescription("BTC rise").performScrollTo().performClick()
        assertEquals(Settings(altFilter = false, btcRiseFilter = false, spikeCoins = 1), settings)
        compose.onNodeWithContentDescription("BTC drop").performScrollTo().performClick()
        assertEquals(false, settings.btcFilter)
        compose.onNodeWithContentDescription("Reset Filters to default").performScrollTo().performClick()
        assertEquals(true, settings.altFilter)
        assertEquals(true, settings.btcFilter)
        assertEquals(true, settings.btcRiseFilter)
    }

    @Test
    fun `the limit of a filter gets a color while it stops a side`() {
        settings = Settings(altFilter = false)
        val stopped = mapOf(
            MarketChange.Alts14 to Stopped.Shorts,
            MarketChange.Btc7 to Stopped.Both,
            MarketChange.Btc30 to Stopped.Longs,
        )
        show { V5Page(stopped = stopped) }
        compose.onNodeWithText("BTC rise").performScrollTo()
        compare("settings-filters")
    }

    @Test
    fun `brkt settings page defaults, confidence controls, choices, and group resets`() {
        show { BrktPage() }
        compare("settings-brkt")
        compose.onNodeWithText("Default, WR 45% | BE 34%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Stop / Target, 3x ATR / 2R").performClick()
        compose.onNodeWithContentDescription("Select 3x ATR / 2.5R").performClick()
        assertEquals(3.0, brktSettings.atrMult)
        assertEquals(2.5, brktSettings.rr)
        compose.onNodeWithText("High R:R, WR 40% | BE 29%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Stop / Target, 3x ATR / 2.5R").performClick()
        compose.onNodeWithContentDescription("Select 3x ATR / 1.75R").performClick()
        assertEquals(3.0, brktSettings.atrMult)
        assertEquals(1.75, brktSettings.rr)
        compose.onNodeWithText("Balanced, WR 47% | BE 37%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Stop / Target, 3x ATR / 1.75R").performClick()
        compose.onNodeWithContentDescription("Select 3.5x ATR / 1.5R").performClick()
        assertEquals(3.5, brktSettings.atrMult)
        assertEquals(1.5, brktSettings.rr)
        compose.onNodeWithText("Highest WR, WR 51% | BE 41%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Reset Strategy to default").performClick()
        assertEquals(3.0, brktSettings.atrMult)
        assertEquals(2.0, brktSettings.rr)
        compose.onNodeWithContentDescription("Variable risk").performClick()
        assertEquals(true, brktSettings.confidenceSizing)
        compare("settings-brkt-scaled")
        compose.onNodeWithContentDescription("Raise high multiplier").performClick()
        assertEquals(1.5, brktSettings.tierMult.high)
        compose.onNodeWithContentDescription("Min confidence Low+").performClick()
        assertEquals(BrktConfidenceTier.LOW, brktSettings.minConfidence)
        compose.onNodeWithText("Default, WR 41% | BE 34%").assertIsDisplayed()
        compose.onNodeWithText("$2.71, min is $5").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Reset Confidence to default").performScrollTo().performClick()
        assertEquals(BrktConfidenceTier.MED, brktSettings.minConfidence)
        assertEquals(false, brktSettings.confidenceSizing)
        assertEquals(BrktTierMult(), brktSettings.tierMult)

        compose.onNodeWithContentDescription("30d / 90d Low sweep").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Lower 30d long").performScrollTo().performClick()
        assertEquals(BrktLevelHints(showSweep = false, showLower30d = true), brktLevelHints)
        compose.onNodeWithContentDescription("Reset Level hints to default").performScrollTo().performClick()
        assertEquals(BrktLevelHints(showSweep = true, showLower30d = false), brktLevelHints)

        compose.onNodeWithContentDescription("Remember Enter now").performScrollTo().performClick()
        assertEquals(true, brktRememberEnterNow)
        compose.onNodeWithContentDescription("Reset Enter now to default").performScrollTo().performClick()
        assertEquals(false, brktRememberEnterNow)

        compose.onNodeWithText("Max 3 per side (default)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Max open cap 3 L/S").performScrollTo().performClick()
        assertEquals(3, brktSettings.maxOpen)
        assertEquals(0, brktSettings.maxPerSide)
        compose.onNodeWithText("Max 3 total").assertIsDisplayed()
        compose.onNodeWithContentDescription("Max open cap 5 L/S").performScrollTo().performClick()
        assertEquals(5, brktSettings.maxOpen)
        assertEquals(0, brktSettings.maxPerSide)
        compose.onNodeWithText("Max 5 total").assertIsDisplayed()
        compose.onNodeWithContentDescription("Max open cap Off").performScrollTo().performClick()
        assertEquals(0, brktSettings.maxOpen)
        assertEquals(0, brktSettings.maxPerSide)
        compose.onNodeWithText("Unlimited open trades").assertIsDisplayed()
        compose.onNodeWithContentDescription("Reset Order to default").performScrollTo().performClick()
        assertEquals(12.0, brktSettings.maxSl)
        assertEquals(6, brktSettings.maxOpen)
        assertEquals(3, brktSettings.maxPerSide)
        compose.onNodeWithText("Max 3 per side (default)").assertIsDisplayed()
        compose.onNodeWithContentDescription("2 volatility coins").performScrollTo().performClick()
        compose.onNodeWithContentDescription("1 volume spike coin").performScrollTo().performClick()
        assertEquals(2, brktSettings.volCoins)
        assertEquals(1, brktSettings.spikeCoins)
        compose.onNodeWithContentDescription("Reset Coins a day to default").performScrollTo().performClick()
        assertEquals(3, brktSettings.volCoins)
        assertEquals(0, brktSettings.spikeCoins)
        compose.onNodeWithText("Brkt3 rules").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("OI 12h >= -5%, Taker >= 52%").performScrollTo().assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Max stop loss").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("BTC rise").fetchSemanticsNodes().size)
    }

    @Test
    fun `the approved time frames`() {
        show {
            V5Page()
            TimeFrameSheet(settings.bigger, { settings = settings.copy(bigger = it) }) { pressed += "done" }
        }
        compare("time-frames")
        compose.onNodeWithText("1h").performClick()
        compose.onNodeWithText("Bigger time frame").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals("1h", settings.bigger)
        assertEquals(listOf("done"), pressed)
    }

    @Composable
    private fun Notifications(playing: AlertChannel? = null) = NotificationsScreen(
        settings,
        brktSettings = brktSettings,
        offlineOn = true,
        sounds = emptyMap(),
        playing = playing,
        onChange = { settings = it(settings) },
        onBrktChange = { brktSettings = it(brktSettings) },
        onOffline = { pressed += "offline $it" },
        onPlay = { pressed += "play ${it.title} ${it.sound}" },
        onSound = { pressed += "sound ${it.title} ${it.sound}" },
        onBack = {},
    )

    @Test
    fun `the approved notifications`() {
        settings = Settings(muted = setOf("WIFUSDT"))
        show { Notifications() }
        compare("notifications")
        compose.onNodeWithContentDescription("Brkt3 almost ready").performClick()
        assertEquals(emptySet(), brktSettings.alertsOff)
        compose.onNodeWithContentDescription("Brkt3 stop loss hit").performClick()
        assertEquals(setOf(BrktAlertType.STOP_LOSS), brktSettings.alertsOff)
        compose.onNodeWithContentDescription("Reset Brkt3 (1h breakout) to default").performClick()
        assertEquals(setOf(BrktAlertType.FORMING), brktSettings.alertsOff)
        compose.onNodeWithContentDescription("Triggered").performScrollTo().performClick()
        compose.onNodeWithContentDescription("V5 take profit hit").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Server offline").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Play move order Pulse").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Change the remove order sound, Drop").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Longer").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Unmute WIF").performScrollTo().performClick()
        assertEquals(
            Settings(alertsOff = setOf(AlertType.TRIGGERED, AlertType.TAKE_PROFIT), expiryMinutes = 5),
            settings,
        )
        assertEquals(listOf("offline false", "play Move order Pulse", "sound Remove order Drop"), pressed)
        compose.onAllNodesWithText("Muted coins").fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }

    @Test
    fun `a tone plays`() {
        show { Notifications(playing = AlertChannel.Triggered) }
        compare("notifications-playing")
    }

    @Composable
    private fun Phone(on: Boolean) = PhoneSetupScreen(on, batteryOn = false, testSent = false, { pressed += it.name }, {}, {})

    @Test
    fun `the approved phone setup`() {
        show { Phone(on = true) }
        compare("phone-setup")
        compose.onNodeWithContentDescription("Open battery").performClick()
        assertEquals(listOf("Battery"), pressed)
    }

    @Test
    fun `notifications are turned off`() {
        show { Phone(on = false) }
        compare("phone-setup-off")
    }
}
