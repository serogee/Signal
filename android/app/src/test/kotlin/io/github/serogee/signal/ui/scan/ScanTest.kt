package io.github.serogee.signal.ui.scan

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.PickedCoin
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.RescanState
import io.github.serogee.signal.data.Scan
import io.github.serogee.signal.data.ScannedCoin
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.Ticker
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import io.github.serogee.signal.ui.coins.ChartData
import io.github.serogee.signal.ui.coins.CoinActions
import io.github.serogee.signal.ui.coins.CoinPanel
import io.github.serogee.signal.ui.coins.PanelState
import io.github.serogee.signal.ui.coins.Place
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
    /** The picture shows 4 of the 9 coins that were left out. */
    private val few = (picked.map { it.symbol } + listOf("HMSTRUSDT", "TACUSDT", "JTOUSDT", "WIFUSDT"))
        .let { shown -> scan.copy(coins = coins.filter { it.symbol in shown }) }
    private val tickers = coins.map { Ticker(it.symbol, it.change, it.volume) } + Ticker("BTCUSDC", 0.9, 1e9)
    private val pressed = mutableListOf<String>()

    @Composable
    private fun Screen(scan: Read<Scan>?, rescan: RescanState = RescanState.Idle) = Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            ScanScreen(
                scan = scan,
                rescan = rescan,
                onAdd = { pressed += "add" },
                onScan = { pressed += "scan" },
                onOpen = { pressed += it.coin.symbol },
                strategy = Strategy.V5,
                onSwitchStrategy = {},
            )
        }
        BottomBar(Tab.Scan) {}
    }

    @Test
    fun `the approved scan`() {
        show { Screen(Read(few)) }
        compare("scan")
        compose.onNodeWithContentDescription("Add coin").performClick()
        compose.onNodeWithContentDescription("Scan again").performClick()
        compose.onNodeWithText("HMSTRUSDT.P").performClick()
        compose.onNodeWithText("KAIAUSDT.P").performClick()
        assertEquals(listOf("add", "scan", "HMSTRUSDT", "KAIAUSDT"), pressed)
    }

    /** HMSTR, which was not picked, with the candles of another coin at its price. */
    private val notPicked = Samples.view("PIPPIN").let { other ->
        fun ChartData.scaled(): ChartData {
            val scale = 0.002431 / candles.last().close
            return ChartData(
                candles.map { Candle(it.openTime, it.open * scale, it.high * scale, it.low * scale, it.close * scale) },
                null,
            )
        }
        val coin = other.coin.copy(
            symbol = "HMSTRUSDT", status = CoinStatus.LOADING, side = null, decimals = 6, checks = emptyList(), mini = null,
        )
        other.copy(
            coin = coin,
            price = 0.002431,
            chart = other.chart?.scaled(),
            biggerChart = other.biggerChart?.scaled(),
            followed = false,
            yesterday = few.yesterday(few.coins.first { it.symbol == "HMSTRUSDT" }),
        )
    }

    @Test
    fun `the panel of a coin that was not picked`() {
        lateinit var panel: PanelState
        var view by mutableStateOf(notPicked)
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            Screen(Read(few))
            val actions = CoinActions({ pressed += "bell" }, { pressed += "star" }, {}, { pressed += "binance" }, {})
            CoinPanel(panel, view, muted = false, watched = view.followed, actions)
        }
        fun go(place: Place) {
            compose.runOnIdle {
                panel.resize(844f, view.previewHeight)
                panel.go(place)
            }
            compose.waitForIdle()
        }
        go(Place.PREVIEW)
        compare("scan-panel")
        compose.onNodeWithContentDescription("Mute this coin").assertDoesNotExist()
        compose.onNodeWithContentDescription("Watch this coin").performClick()
        compose.onNodeWithText("Binance").performClick()
        assertEquals(listOf("star", "binance"), pressed)
        compose.runOnIdle { view = view.copy(followed = true) }
        compare("scan-panel-watched")
        compose.onNodeWithContentDescription("Mute this coin").assertIsDisplayed()
        compose.runOnIdle { view = notPicked }
        go(Place.FULL)
        compare("scan-panel-full")
        compose.onNodeWithText("Win rate").assertDoesNotExist()
        // The server has checked the coin, so the usual panel takes its place.
        compose.runOnIdle { view = Samples.view("KAIA") }
        compose.onNodeWithText("Yesterday").assertDoesNotExist()
        compose.onNodeWithText("Ready").assertIsDisplayed()
    }

    @Test
    fun `the place of a swing`() {
        assertEquals(Yesterday(coins.first { it.symbol == "HMSTRUSDT" }, 3, picked = false), notPicked.yesterday)
        assertEquals(1, scan.yesterday(coins.first { it.symbol == "BULLAUSDT" }).place)
        val places = listOf(1, 2, 3, 4, 11, 12, 13, 21, 22, 23, 101, 111)
        assertEquals(
            listOf("Highest") + listOf("2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "23rd", "101st", "111th")
                .map { "$it highest" },
            places.map(::placeText),
        )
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
