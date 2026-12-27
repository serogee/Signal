package io.github.serogee.signal.ui.coins

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import io.github.serogee.signal.ui.theme.Colors
import kotlin.test.Test
import kotlin.test.assertEquals
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

class CoinsScreenTest : Screenshots() {
    private val opened = mutableListOf<String>()

    @Composable
    private fun Coins(
        live: Read<Live>?,
        now: Long = Samples.now,
        watched: List<String> = emptyList(),
        view: RowView = RowView.Mixed,
        openDirection: OpenDirection = OpenDirection.ENTRY,
        onView: () -> Unit = {},
    ) = Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().weight(1f)) {
            CoinsScreen(
                live,
                now,
                watched,
                setOf("WIFUSDT"),
                view,
                onView,
                {},
                { opened += it.symbol },
                { opened += "add" },
                onScan = { opened += "scan" },
                openDirection = openDirection,
                onSwitchStrategy = { opened += "switch" },
            )
        }
        BottomBar(Tab.Coins) {}
    }

    @Test
    fun `the approved list`() {
        show { Coins(Read(Samples.live)) }
        compare("coins")
        compose.onNodeWithText("KAIAUSDT.P").performClick()
        compose.onNodeWithText("Add coin").performClick()
        assertEquals(listOf("KAIAUSDT", "add"), opened)
    }

    @Test
    fun `the button goes through the three views`() {
        var view by mutableStateOf(RowView.Mixed)
        show { Coins(Read(Samples.live), view = view, onView = { view = view.next }) }
        for (next in listOf(RowView.Checks, RowView.Open, RowView.Mixed)) {
            compose.onNodeWithContentDescription("Show ${next.name}").performClick()
            compose.waitForIdle()
            assertEquals(next, view)
            compare(if (next == RowView.Mixed) "coins" else "coins-${next.name.lowercase()}")
        }
    }

    @Test
    fun `the view button lights up under a finger`() {
        show { Coins(Read(Samples.live)) }
        val button = compose.onNodeWithContentDescription("Show Checks")
        button.performTouchInput { down(center) }
        compose.waitForIdle()
        compare("coins-pressed")
        button.performTouchInput { up() }
        compose.waitForIdle()
        compare("coins")
    }

    @Test
    fun `the rows fade to the next view`() {
        var view by mutableStateOf(RowView.Checks)
        show { Coins(Read(Samples.live), view = view, onView = { view = view.next }) }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Show Open").performClick()
        compose.runOnUiThread(Snapshot::sendApplyNotifications)
        compose.mainClock.advanceTimeBy(FADE / 2L)
        compare("coins-fade")
    }

    private val long = Samples.coin("BULLA").copy(
        status = CoinStatus.READY, entry = 100.0, stopLoss = 96.0, takeProfit = 108.0, price = 98.0,
    )
    private val short = long.copy(side = Side.SHORT, stopLoss = 104.0, takeProfit = 92.0, price = 102.0)

    @Test
    fun `the dot moves from the stop to the target for both sides`() {
        assertEquals(1 / 3f, long.entryPlace, 0.001f)
        assertEquals(1 / 3f, short.entryPlace, 0.001f)
        assertEquals(1 / 6f, long.pricePlace, 0.001f)
        assertEquals(1 / 6f, short.pricePlace, 0.001f)
        val open = short.copy(status = CoinStatus.IN_TRADE)
        assertEquals(2 / 3f, open.copy(price = 96.0).pricePlace, 0.001f)
        assertEquals(1f, open.copy(price = 90.0).pricePlace)
        assertEquals(0f, open.copy(price = 110.0).pricePlace)
    }

    @Test
    fun `an order that the price has reached waits at the entry`() {
        for (coin in listOf(long.copy(price = 101.0), short.copy(price = 99.0))) {
            assertEquals(coin.entryPlace, coin.pricePlace)
            assertEquals(0.0, coin.toEntry)
        }
        assertEquals(0.0204, long.toEntry, 0.0001)
    }

    @Test
    fun `the profit counts in the direction of the trade`() {
        assertEquals(-0.02, long.profit)
        assertEquals(0.03, short.copy(price = 97.0).profit)
        assertEquals(0.0, long.copy(price = 100.001).profit)
    }

    @Test
    fun `the price bar color follows profit on open trades and neutral states otherwise`() {
        assertEquals(Colors.Green, orderPriceBarColor(short.copy(status = CoinStatus.IN_TRADE, price = 96.0)))
        assertEquals(Colors.Red, orderPriceBarColor(short.copy(status = CoinStatus.IN_TRADE, price = 102.0)))
        assertEquals(Colors.Text, orderPriceBarColor(short.copy(status = CoinStatus.IN_TRADE, price = 100.0)))
        assertEquals(Colors.Text, orderPriceBarColor(long.copy(status = CoinStatus.READY)))
        assertEquals(Colors.Faint, orderPriceBarColor(long.copy(status = CoinStatus.NOT_READY)))
    }

    @Test
    fun `Track price puts lower prices on the left for shorts and uses price move sign`() {
        // Long is unchanged between Entry and Price modes.
        assertEquals(1 / 3f, long.barEntryPlace(OpenDirection.PRICE), 0.001f)
        assertEquals(1 / 6f, long.barPricePlace(OpenDirection.PRICE), 0.001f)
        assertEquals(-0.02, long.moveFor(OpenDirection.PRICE))

        // Short flips TP (92) to the left and SL (104) to the right, so entry (100) sits at 2/3.
        assertEquals(2 / 3f, short.barEntryPlace(OpenDirection.PRICE), 0.001f)
        // Waiting READY short (price 102 is above entry 100 -> on the right side).
        assertEquals(5 / 6f, short.barPricePlace(OpenDirection.PRICE), 0.001f)
        // Waiting READY short whose price crossed below entry (99) clamps at entry (2/3) until triggered.
        assertEquals(2 / 3f, short.copy(price = 99.0).barPricePlace(OpenDirection.PRICE), 0.001f)

        // Open IN_TRADE short in profit (price 96 moves left toward TP 92; negative move, positive profit).
        val openWin = short.copy(status = CoinStatus.IN_TRADE, price = 96.0)
        assertEquals(1 / 3f, openWin.barPricePlace(OpenDirection.PRICE), 0.001f)
        assertEquals(-0.04, openWin.moveFor(OpenDirection.PRICE))
        assertEquals(0.04, openWin.moveFor(OpenDirection.ENTRY))
        // Open IN_TRADE short in loss (price 102 moves right toward SL 104; positive move, negative profit).
        val openLoss = short.copy(status = CoinStatus.IN_TRADE, price = 102.0)
        assertEquals(5 / 6f, openLoss.barPricePlace(OpenDirection.PRICE), 0.001f)
        assertEquals(0.02, openLoss.moveFor(OpenDirection.PRICE))
        assertEquals(-0.02, openLoss.moveFor(OpenDirection.ENTRY))

        show { Coins(Read(Samples.live), openDirection = OpenDirection.PRICE) }
        compare("coins-track-price")
        compose.onNodeWithText("0.2614 TP").assertIsDisplayed()
        compose.onNodeWithText("SL 0.2954").assertIsDisplayed()
        compose.onNodeWithText("−1.80%").assertIsDisplayed()
    }

    @Test
    fun `an open trade that loses, and one at its entry`() {
        val trade = Samples.coin("ENA")
        val coins = listOf(
            trade.copy(price = 0.2898),
            trade.copy(symbol = "SOLUSDT", price = trade.entry),
            long.copy(symbol = "LONGUSDT", status = CoinStatus.READY, decimals = 2),
            // The longest prices on Binance.
            trade.copy(symbol = "1000SATSUSDT", price = 0.00001274, entry = 0.00001236, stopLoss = 0.00001285, takeProfit = 0.00001137, decimals = 8),
            long.copy(symbol = "BTCUSDT", price = 118_243.5, entry = 119_016.4, stopLoss = 114_255.7, takeProfit = 128_537.7, decimals = 1),
        )
        show { Coins(Read(Samples.live.copy(coins = coins))) }
        compare("coins-trades")
    }

    @Test
    fun `the market line in each state`() {
        fun market(alt14: Double, btc7: Double, btc30: Double?, longs: Boolean, shorts: Boolean, vararg by: MarketChange) =
            Samples.live.copy(
                alt14 = alt14, btc7 = btc7, btc30 = btc30, longsBlocked = longs, shortsBlocked = shorts,
                blockedBy = by.toSet(), coins = emptyList(),
            )
        val states = listOf(
            market(0.031, -0.014, 0.062, longs = false, shorts = false),
            market(-0.124, -0.021, -0.075, longs = true, shorts = false, MarketChange.Alts14),
            market(0.12, 0.044, 0.097, longs = false, shorts = true, MarketChange.Alts14),
            market(-0.043, -0.062, -0.038, longs = true, shorts = true, MarketChange.Btc7),
            market(0.146, 0.053, 0.21, longs = true, shorts = true, MarketChange.Alts14, MarketChange.Btc30),
            // An older server does not send the 30 days.
            market(0.031, -0.014, null, longs = false, shorts = false),
        )
        show { Column { for (live in states) Box(Modifier.height(104.dp)) { CoinsScreen(Read(live), Samples.now, emptyList(), emptySet(), RowView.Mixed, {}, {}, {}, {}) } } }
        compare("coins-market")
    }

    @Test
    fun `large text does not cut off the side`() {
        RuntimeEnvironment.setFontScale(1.3f)
        show { Coins(Read(Samples.live.copy(alt14 = -0.124, btc7 = -0.162, btc30 = -0.285))) }
        compare("coins-large-text")
    }

    @Test
    fun `large text keeps the prices of the bar whole`() {
        RuntimeEnvironment.setFontScale(1.3f)
        show { Coins(Read(Samples.live), view = RowView.Open) }
        compare("coins-open-large-text")
    }

    @Test
    fun `the server is offline`() {
        show { Coins(Read(Samples.live), Samples.now + 10 * 60_000) }
        compare("coins-offline")
    }

    @Test
    fun `the server never started`() {
        show { Coins(Read(null)) }
        compare("coins-empty")
    }

    @Test
    fun `a new watched coin waits for the server`() {
        val coins = withWatched(Samples.live.coins, listOf("ENAUSDT", "SOLUSDT"))
        show { Coins(Read(Samples.live.copy(coins = coins))) }
        compare("coins-loading")
        compose.onNodeWithText("SOLUSDT.P").assertIsDisplayed()
        compose.onNodeWithText("WIFUSDT.P").assertDoesNotExist()
    }

    @Test
    fun `a new coin has the digits of its candles`() {
        fun candles(vararg prices: Double) = prices.map { Candle(0, it, it, it, it) }
        assertEquals(6, decimalsOf(candles(0.0026, 0.002601, 0.00261)))
        assertEquals(1, decimalsOf(candles(86_300.0, 86_300.5)))
        assertEquals(0, decimalsOf(candles(120.0)))
        assertEquals(0, decimalsOf(emptyList()))
    }

    @Test
    fun `a watched coin of today's list shows in both lists`() {
        val watched = listOf("ENAUSDT", "KAIAUSDT")
        val coins = withWatched(Samples.live.coins, watched)
        assertEquals(1, coins.count { it.symbol == "KAIAUSDT" })
        assertEquals(watched, watchedCoins(coins, watched).map { it.symbol })
        show { Coins(Read(Samples.live.copy(coins = coins)), watched = watched) }
        compare("coins-watched-today")
        compose.onAllNodesWithText("KAIAUSDT.P").assertCountEquals(2)
    }

    @Test
    fun `a coin opens in the Binance app, or on the website without it`() {
        val app = RuntimeEnvironment.getApplication()
        val phone = shadowOf(app)
        phone.checkActivities(true)
        val website = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.binance.com/en/futures/KAIAUSDT"))
        val browser = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply { packageName = "browser"; name = "Browser" }
        }
        shadowOf(app.packageManager).addResolveInfoForIntent(website, browser)
        app.openBinance("KAIAUSDT")
        assertEquals(website.data, phone.nextStartedActivity.data)

        phone.checkActivities(false)
        app.openBinance("KAIAUSDT")
        val opened = phone.nextStartedActivity
        assertEquals("com.binance.dev", opened.`package`)
        assertEquals("bnc://app.binance.com/markets/marketsDetail?at=futures&symbol=KAIAUSDT", opened.dataString)
    }
}
