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
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Check
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.LiveFunding
import io.github.serogee.signal.data.PastSignal
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Side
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

    private fun open(
        name: String,
        place: Place = Place.PREVIEW,
        loadSnapshotCandles: suspend (String, String, Long, Long) -> List<Candle> = { _, _, _, _ -> emptyList() },
    ) {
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
            CoinPanel(
                panel = panel,
                view = view,
                muted = false,
                watched = view.coin.kind == Kind.WATCHED,
                actions = actions,
                loadSnapshotCandles = loadSnapshotCandles,
            )
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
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
        compose.onNodeWithContentDescription("Enter now").performClick()
        compare("panel-enter-now")
        for (text in listOf("Copy entry now, 0.2790", "Copy stop loss, 0.2901", "Copy take profit, 0.2567")) {
            compose.onNodeWithContentDescription(text).performClick()
        }
        compose.onNodeWithContentDescription("Signal").performClick()
        compose.onNodeWithContentDescription("Copy entry, 0.2841").performClick()
        assertEquals(listOf("0.2790", "0.2901", "0.2567", "0.2841"), done)
    }

    @Test
    fun `a late entry locks when the trend turns`() {
        open("ENA")
        compose.onNodeWithContentDescription("Enter now").performClick()
        val turned = view.coin.checks.map { if (it.name == Check.Name.BIGGER_TREND) it.copy(passed = false, up = true) else it }
        compose.runOnIdle { view = view.copy(coin = view.coin.copy(checks = turned, mini = Samples.biggerTrendUp(view.coin.mini!!))) }
        compare("panel-locked")
        compose.onNodeWithContentDescription("Enter now, locked").assertIsNotEnabled().performClick()
        compose.onNodeWithContentDescription("Copy entry, 0.2841").assertIsDisplayed()
        // The prices do not change by themselves when it opens again.
        compose.runOnIdle { view = Samples.view("ENA") }
        compose.onNodeWithContentDescription("Copy entry, 0.2841").assertIsDisplayed()
    }

    @Test
    fun `an older server has no late entry`() {
        open("ENA")
        compose.runOnIdle { view = view.copy(coin = view.coin.copy(openedAt = null)) }
        compose.onNodeWithContentDescription("Enter now").assertDoesNotExist()
        compose.onNodeWithText("1.80% from entry").assertIsDisplayed()
    }

    @Test
    fun `full view of an open trade`() {
        open("ENA")
        val open = PastSignal(Side.SHORT, 0.2841, view.coin.openedAt!!, null)
        compose.runOnIdle {
            val currentHistory = view.history?.value
            if (currentHistory != null) {
                view = view.copy(history = Read(currentHistory.copy(signals = listOf(open) + currentHistory.signals)))
            }
            panel.go(Place.FULL)
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Enter now").performClick()
        compare("full-enter-now")
        swipe(Offset(195f, 700f), Offset(195f, 100f), 400)
        compose.waitForIdle()
        compare("full-in-trade-history")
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
    fun `a young coin without enough candles has no checks yet`() {
        open("MYX")
        compose.runOnIdle { view = view.copy(coin = view.coin.copy(status = CoinStatus.LOADING, side = null, checks = emptyList())) }
        compose.onNodeWithText("Loading").assertIsDisplayed()
    }

    @Test
    fun `a chart that cannot load says so`() {
        open("MYX")
        compose.runOnIdle { view = view.copy(chart = ChartData(emptyList(), null)) }
        compose.onNodeWithText("Could not load the chart").assertIsDisplayed()
        compare("panel-no-chart")
    }

    @Test
    fun `v5 coin panel shows standalone Option 2 live Funding card with daily rate and side carry`() {
        open("ENA")
        val funding = LiveFunding(rate = -0.0176, intervalHours = 1, nextTime = Samples.now + 24 * 60_000L)
        compose.runOnIdle {
            view = view.copy(coin = view.coin.copy(funding = funding))
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()
        compose.onNodeWithText("Funding").assertIsDisplayed()
        compose.onNodeWithText("~-42.2%/d").assertIsDisplayed()
        compose.onNodeWithText("Rate -1.76%/1h").assertIsDisplayed()
        compose.onNodeWithText("Next 24m").assertIsDisplayed()
        compose.onNodeWithText("~Short -10.62R/d").assertIsDisplayed()
        compare("panel-in-trade-funding")
    }

    @Test
    fun `clicking a closed past signal in v5 coin history opens snapshot sheet without confidence strip`() {
        open(
            "KAIA",
            Place.FULL,
            loadSnapshotCandles = { _, _, start, end ->
                List(30) { i ->
                    val t = start + ((end - start).coerceAtLeast(60_000L) * i) / 29
                    val mid = 0.02544 + (i - 15) * 0.00004
                    Candle(t, mid - 0.0001, mid + 0.0002, mid - 0.0002, mid + 0.0001)
                }
            },
        )
        swipe(Offset(195f, 700f), Offset(195f, 100f), 400)
        compose.waitForIdle()
        compose.onNodeWithText("December 2026").assertIsDisplayed()
        compose.onNodeWithText("0.02544").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("History").assertIsDisplayed()
        // Both the 1m timeframe button and the snapshot interval pill display "1m".
        assertEquals(2, compose.onAllNodesWithText("1m").fetchSemanticsNodes().size)
        compose.onNodeWithText("Outcome").assertIsDisplayed()
        compose.onNodeWithText("Hold").assertIsDisplayed()
        compose.onNodeWithText("Net R").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("L/S").fetchSemanticsNodes().size)
        compose.onAllNodesWithContentDescription("Close snapshot").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
    }
}
