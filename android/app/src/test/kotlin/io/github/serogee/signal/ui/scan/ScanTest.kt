package io.github.serogee.signal.ui.scan

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.PickedCoin
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.RescanState
import io.github.serogee.signal.data.Scan
import io.github.serogee.signal.data.ScannedCoin
import io.github.serogee.signal.data.Ticker
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import io.github.serogee.signal.ui.shortName
import kotlin.test.Test
import kotlin.test.assertEquals

/** With the coins of the approved pictures. */
class ScanTest : Screenshots() {
    private fun coin(name: String, volume: Int, change: Double, ratio: Double, swing: Int) =
        ScannedCoin("${name}USDT", volume * 1e6, ratio, change / 100, swing / 100.0)

    private val coins = listOf(
        coin("ENA", 164, -2.2, 3.2, 14),
        coin("WIF", 182, 4.0, 2.8, 19),
        coin("JTO", 74, 3.7, 2.2, 22),
        coin("TAC", 52, -6.3, 1.9, 27),
        coin("ONDO", 96, 1.4, 1.7, 12),
        coin("PENGU", 121, 5.8, 1.6, 23),
        coin("TIA", 58, -3.1, 1.3, 16),
        coin("HMSTR", 39, 14.2, 5.1, 28),
        coin("ARKM", 27, 7.9, 2.4, 25),
        coin("KAIA", 214, 3.1, 4.2, 12),
        coin("MYX", 88, -5.2, 3.4, 14),
        coin("BULLA", 61, 21.4, 1.4, 38),
        coin("PIPPIN", 47, -11.3, 1.1, 31),
    )
    private val picked = listOf(
        PickedCoin("BULLAUSDT", Kind.VOLATILE),
        PickedCoin("PIPPINUSDT", Kind.VOLATILE),
        PickedCoin("KAIAUSDT", Kind.SPIKE),
        PickedCoin("MYXUSDT", Kind.SPIKE),
    )
    private val scan = Scan(Samples.now, 548, picked, coins, coins.map { it.symbol } + "ZORAUSDT")
    private val tickers = coins.map { Ticker(it.symbol, it.change, it.volume) } + Ticker("BTCUSDC", 0.9, 1e9)
    private val pressed = mutableListOf<String>()

    @Composable
    private fun Screen(scan: Read<Scan>?, rescan: RescanState = RescanState.Idle) = Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { ScanScreen(scan, rescan, { pressed += "add" }, { pressed += "scan" }) }
        BottomBar(Tab.Scan) {}
    }

    @Test
    fun `the approved scan`() {
        // The picture shows 4 of the 9 coins that were left out, and 96 coins above the line that counts them.
        val shown = picked.map { it.symbol } + listOf("HMSTRUSDT", "TACUSDT", "JTOUSDT", "WIFUSDT")
        show { Screen(Read(scan.copy(coins = coins.filter { it.symbol in shown }))) }
        compare("scan")
        compose.onNodeWithContentDescription("Add coin").performClick()
        compose.onNodeWithContentDescription("Scan again").performClick()
        assertEquals(listOf("add", "scan"), pressed)
    }

    @Test
    fun `the button shows how the scan goes`() {
        var state by mutableStateOf<RescanState>(RescanState.Asking)
        // The ring turns without an end, so the clock moves by hand.
        compose.mainClock.autoAdvance = false
        show { Screen(Read(scan), state) }
        fun picture(next: RescanState, name: String) {
            compose.runOnUiThread {
                state = next
                Snapshot.sendApplyNotifications()
            }
            compose.mainClock.advanceTimeBy(1_000)
            compare(name)
        }
        compare("scan-asking")
        picture(RescanState.Scanning(0.57f), "scan-scanning")
        compose.onNodeWithText("57%").assertIsDisplayed()
        picture(RescanState.Done, "scan-done")
        compose.onNodeWithText("57%").assertDoesNotExist()
        compose.onNodeWithContentDescription("List updated").assertIsDisplayed()
        picture(RescanState.Failed("Binance did not answer"), "scan-failed")
        compose.onNodeWithContentDescription("Scan again").performClick()
        assertEquals(listOf("scan"), pressed)
    }

    @Test
    fun `before the first scan`() {
        show { Screen(Read(null)) }
        compare("scan-empty")
    }

    private var watched by mutableStateOf(listOf("ENAUSDT", "WIFUSDT"))

    private fun showAdd(load: () -> List<Ticker>? = { tickers }) = show {
        AddCoinScreen(scan, watched, { load() }, { watched = if (it in watched) watched - it else watched + it }) {}
    }

    @Test
    fun `the approved next in line`() {
        showAdd()
        compare("add-coin")
        compose.onNodeWithText("Spike").performClick()
        compare("add-coin-spike")
        compose.onNodeWithContentDescription("Add ARKM").performClick()
        compose.onNodeWithContentDescription("Remove ENA").performClick()
        assertEquals(listOf("WIFUSDT", "ARKMUSDT"), watched)
    }

    @Test
    fun `the approved last 24 hours`() {
        showAdd()
        compose.onNodeWithText("Change").performClick()
        compare("add-coin-change")
        compose.onNodeWithContentDescription("BULLA is in today's list").assertIsNotEnabled()
        compose.onNodeWithText("Change ↓").performClick()
        compose.onNodeWithText("Change ↑").assertIsDisplayed()
    }

    @Test
    fun `Binance does not answer`() {
        showAdd { null }
        compose.onNodeWithText("Volume").performClick()
        compose.onNodeWithText("Binance did not answer").assertIsDisplayed()
    }

    @Test
    fun `a search finds a coin without numbers`() {
        showAdd()
        compose.onNodeWithContentDescription("Search coins").performTextInput("zor")
        compose.onNodeWithContentDescription("Add ZORA").assertIsDisplayed()
        compose.onNodeWithContentDescription("Search coins").performTextInput("xx")
        compose.onNodeWithText("No coin found").assertIsDisplayed()
    }

    private fun names(sort: Sort, rising: Boolean = false, search: String = "") =
        choices(scan, tickers, sort, rising, search).map { shortName(it.symbol) }

    @Test
    fun `the order of each sort`() {
        assertEquals(listOf("HMSTR", "TAC", "ARKM"), names(Sort.Volatility).take(3))
        // HMSTR moved 14%, which is too much for a volume spike.
        assertEquals(listOf("ENA", "WIF", "ARKM"), names(Sort.Spike).take(3))
        assertEquals(listOf("BULLA", "HMSTR", "ARKM"), names(Sort.Change).take(3))
        assertEquals(listOf("PIPPIN", "TAC", "MYX"), names(Sort.Change, rising = true).take(3))
        assertEquals(listOf("KAIA", "WIF", "ENA"), names(Sort.Volume).take(3))
        assertEquals(false, "BTCUSDC" in names(Sort.Volume))
    }

    @Test
    fun `a search also finds today's coins`() {
        val whole = "kaiausdt.p"
        for (length in 3..whole.length) assertEquals(listOf("KAIA"), names(Sort.Spike, search = whole.take(length)))
        for (text in listOf(" kaiausdt.p ", "KAIA/USDT", "kaia usdt")) assertEquals(listOf("KAIA"), names(Sort.Spike, search = text))
        assertEquals(emptyList(), names(Sort.Spike, search = "kaiausdc"))
        assertEquals(names(Sort.Spike), names(Sort.Spike, search = "usdt.p"))
        assertEquals(listOf("PIPPIN", "PENGU"), names(Sort.Volatility, search = "P").filter { it.startsWith("P") })
    }
}
