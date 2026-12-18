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
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.Release
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Stopped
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
    private val pressed = mutableListOf<String>()

    @Composable
    private fun WithBar(content: @Composable () -> Unit) = Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { content() }
        BottomBar(Tab.Settings) {}
    }

    @Composable
    private fun Main(
        serverIsOn: Boolean? = true,
        update: UpdateState = UpdateState.Idle,
        stopped: Map<MarketChange, Stopped> = emptyMap(),
    ) = WithBar {
        SettingsScreen(
            settings,
            serverIsOn,
            stopped,
            "0.1.0",
            update,
            { settings = it(settings) },
            { pressed += "bigger" },
            { pressed += "notifications" },
            { pressed += "phone" },
            { pressed += "update" },
        )
    }

    @Test
    fun `the approved settings`() {
        show { Main() }
        compare("settings")
        for (row in listOf("Bigger", "Notifications", "Phone setup")) compose.onNodeWithText(row).performScrollTo().performClick()
        assertEquals(listOf("bigger", "notifications", "phone"), pressed)
    }

    @Test
    fun `the server is offline`() {
        show { Main(serverIsOn = false) }
        compose.onNodeWithText("Offline").performScrollTo()
        compare("settings-offline")
    }

    @Test
    fun `each step of an update`() {
        var update by mutableStateOf<UpdateState>(UpdateState.Idle)
        show { Main(update = update) }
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
    fun `steps and typed numbers change the position`() {
        show { Main() }
        compose.onNodeWithContentDescription("Raise risk per trade (1r)").performClick()
        assertEquals(0.5, settings.risk)
        compose.onNodeWithText("$12.50").assertIsDisplayed()
        compose.onNodeWithContentDescription("Lower stop loss").performClick()
        assertEquals(3.5, settings.stopLoss)
        compose.onNodeWithContentDescription("Take profit").performTextReplacement("7,25")
        assertEquals(7.25, settings.takeProfit)
        // Half a number is not saved, and the box goes back to the last good one.
        compose.onNodeWithContentDescription("Take profit").performTextReplacement(".")
        compose.onNodeWithContentDescription("Take profit").performImeAction()
        assertEquals(7.25, settings.takeProfit)
    }

    @Test
    fun `a step never leaves the limits`() {
        settings = Settings(stopLoss = 0.5, risk = 0.1)
        show { Main() }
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
        show { Main() }
        compose.onNodeWithText("$2.50, minimum is $5").assertIsDisplayed()
    }

    @Test
    fun `the filters and the number of spike coins`() {
        show { Main() }
        compose.onNodeWithContentDescription("Altcoins").performScrollTo().performClick()
        compose.onNodeWithContentDescription("1 volume spike coin").performClick()
        assertEquals(Settings(altFilter = false, spikeCoins = 1), settings)
        compose.onNodeWithContentDescription("BTC rise").performScrollTo().performClick()
        assertEquals(Settings(altFilter = false, btcRiseFilter = false, spikeCoins = 1), settings)
        compose.onNodeWithContentDescription("BTC drop").performScrollTo().performClick()
        assertEquals(false, settings.btcFilter)
    }

    @Test
    fun `the limit of a filter gets a color while it stops a side`() {
        // The altcoin filter was just switched off, and the server has not checked since.
        settings = Settings(altFilter = false)
        val stopped = mapOf(
            MarketChange.Alts14 to Stopped.Shorts,
            MarketChange.Btc7 to Stopped.Both,
            MarketChange.Btc30 to Stopped.Longs,
        )
        show { Main(stopped = stopped) }
        compose.onNodeWithText("BTC rise").performScrollTo()
        compare("settings-filters")
    }

    @Test
    fun `the approved time frames`() {
        show {
            Main()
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
        compose.onNodeWithContentDescription("Forming at :50").performClick()
        assertEquals(emptySet(), brktSettings.alertsOff)
        compose.onNodeWithContentDescription("Reset Brkt (1h breakout) to default").performClick()
        assertEquals(setOf(BrktAlertType.FORMING), brktSettings.alertsOff)
        compose.onNodeWithContentDescription("Triggered").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Server offline").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Play move order Pulse").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Change the remove order sound, Drop").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Longer").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Unmute WIF").performScrollTo().performClick()
        assertEquals(Settings(alertsOff = setOf(AlertType.TRIGGERED), expiryMinutes = 5), settings)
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
