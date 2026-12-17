package io.github.serogee.signal.ui.coins

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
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
    ) = Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().weight(1f)) {
            CoinsScreen(live, now, watched, setOf("WIFUSDT"), {}, { opened += it.symbol }, { opened += "add" })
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
