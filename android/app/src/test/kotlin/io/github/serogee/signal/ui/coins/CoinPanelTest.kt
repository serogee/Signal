package io.github.serogee.signal.ui.coins

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The panel over the list, in every position of the approved pictures. */
class CoinPanelTest : Screenshots() {
    private lateinit var panel: PanelState
    private var view by mutableStateOf(Samples.view("KAIA"))
    private val done = mutableListOf<String>()

    private fun open(name: String, place: Place = Place.PREVIEW) {
        view = Samples.view(name)
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) { done += "closed" } }
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    CoinsScreen(Read(Samples.live), Samples.now, emptyList(), setOf("WIFUSDT"), RowView.Mixed, {}, {}, {}, {})
                }
                BottomBar(Tab.Coins) {}
            }
            val actions = CoinActions(
                onBell = { done += "bell" },
                onStar = { done += "star" },
                onCopy = { done += it },
                onBinance = { done += "binance" },
                onTradingView = { done += "tradingview" },
            )
            CoinPanel(panel, view, muted = false, watched = view.coin.kind == Kind.WATCHED, actions)
        }
        compose.runOnIdle {
            panel.resize(844f, view.coin.hasOrder)
            panel.go(place)
        }
        compose.waitForIdle()
    }

    private fun swipe(from: Offset, to: Offset, millis: Long) = compose.onRoot().performTouchInput {
        swipe(from * density, to * density, millis)
    }

    @Test
    fun `preview of a ready coin`() {
        open("KAIA")
        compare("panel-ready")
        compose.onNodeWithContentDescription("Copy stop loss, 0.02617").performClick()
        compose.onNodeWithText("Binance").performClick()
        compose.onNodeWithText("TradingView").performClick()
        compose.onNodeWithContentDescription("Mute this coin").performClick()
        compose.onNodeWithContentDescription("Watch this coin").performClick()
        assertEquals(listOf("0.02617", "binance", "tradingview", "bell", "star"), done)
    }

    @Test
    fun `preview of a coin that is not ready`() {
        open("MYX")
        compare("panel-not-ready")
    }

    @Test
    fun `preview of a blocked coin`() {
        open("BULLA")
        compare("panel-blocked")
    }

    @Test
    fun `preview of an open trade`() {
        open("ENA")
        compare("panel-in-trade")
    }

    @Test
    fun `full view of a ready coin`() {
        open("KAIA", Place.FULL)
        compare("full-ready")
        compose.onNodeWithText("15m", useUnmergedTree = false).performClick()
        compare("full-ready-bigger")
    }

    @Test
    fun `full view of a coin that is not ready`() {
        open("MYX", Place.FULL)
        compare("full-not-ready")
    }

    @Test
    fun `win rates and signals below the checks`() {
        open("KAIA", Place.FULL)
        swipe(Offset(195f, 700f), Offset(195f, 100f), 400)
        compose.waitForIdle()
        assertEquals(0f, panel.y)
        compare("full-history")
        // A pull that starts lower down only scrolls.
        swipe(Offset(195f, 200f), Offset(195f, 760f), 900)
        compose.waitForIdle()
        assertEquals(Place.FULL, panel.place)
    }

    @Test
    fun `the way from the preview to the full view`() {
        open("KAIA")
        for (part in listOf(25, 50, 75)) {
            compose.runOnIdle {
                panel.grab()
                panel.dragBy(panel.middle * (1 - part / 100f) - panel.y)
            }
            compare("slide-$part")
        }
        compose.runOnIdle { panel.release(0f) }
        compose.waitForIdle()
        assertEquals(0f, panel.y)
    }

    @Test
    fun `pulls, flicks, and presses`() {
        open("KAIA")
        val middle = panel.y
        // Too short, so it springs back.
        swipe(Offset(195f, middle + 30), Offset(195f, middle - 40), 800)
        compose.waitForIdle()
        assertEquals(middle, panel.y)
        swipe(Offset(195f, middle + 30), Offset(195f, middle - 150), 800)
        compose.waitForIdle()
        assertEquals(0f, panel.y)
        // From the very top of the content.
        swipe(Offset(195f, 180f), Offset(195f, 420f), 500)
        compose.waitForIdle()
        assertEquals(Place.PREVIEW, panel.place)
        assertEquals(middle, panel.y)
        compose.onNodeWithContentDescription("Expand").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back to preview").performClick()
        compose.waitForIdle()
        assertEquals(middle, panel.y)
        compose.onRoot().performTouchInput { click(Offset(195f, 60f) * density) }
        compose.waitForIdle()
        assertEquals(844f, panel.y)
        assertTrue("closed" in done)
    }

    @Test
    fun `new prices wait while it moves`() {
        open("KAIA")
        compose.runOnIdle {
            panel.grab()
            view = view.copy(price = 0.02600)
        }
        compose.onNodeWithText("0.02600").assertDoesNotExist()
        compose.runOnIdle { panel.release(0f) }
        compose.waitForIdle()
        compose.onNodeWithText("0.02600").assertIsDisplayed()
    }

    @Test
    fun `a chart that cannot load says so`() {
        open("MYX")
        compose.runOnIdle { view = view.copy(chart = ChartData(emptyList(), null)) }
        compose.onNodeWithText("Could not load the chart").assertIsDisplayed()
        compare("panel-no-chart")
    }
}
