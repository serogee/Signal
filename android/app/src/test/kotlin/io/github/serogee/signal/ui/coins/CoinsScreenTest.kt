package io.github.serogee.signal.ui.coins

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import kotlin.test.Test
import kotlin.test.assertEquals

class CoinsScreenTest : Screenshots() {
    private val opened = mutableListOf<String>()

    @Composable
    private fun Coins(live: Read<Live>?, now: Long = Samples.now) = Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().weight(1f)) {
            CoinsScreen(live, now, setOf("WIFUSDT"), {}, { opened += it.symbol }, { opened += "add" })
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
    fun `a watched coin of today's list shows once`() {
        val coins = withWatched(Samples.live.coins, listOf("KAIAUSDT"))
        assertEquals(1, coins.count { it.symbol == "KAIAUSDT" })
        assertEquals(0, coins.count { it.kind == Kind.WATCHED })
    }
}
