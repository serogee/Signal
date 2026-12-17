package io.github.serogee.signal.data

import io.github.serogee.signal.ui.Samples
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PricesTest {
    private val live = Samples.live

    private fun Live.price(symbol: String) = coins.first { it.symbol == symbol }.price

    @Test
    fun `goes on after a failure and after an answer that cannot be read`() = runTest {
        val answers = mutableListOf("""[{"symbol":"KAIAUSDT","price":"0.0252","time":1}]""", null, "Not found", "[]")
        val asked = mutableListOf<String>()
        val found = followPrices({ asked += it; answers.removeFirst() ?: throw IOException("No connection") }, { 5 })
            .take(2).toList()
        assertEquals(listOf(mapOf("KAIAUSDT" to 0.0252), emptyMap()), found.map { it.bySymbol })
        assertEquals(List(4) { "/fapi/v1/ticker/price" }, asked)
        assertEquals(5, found[0].time)
    }

    @Test
    fun `newer prices replace those of the last check`() {
        val shown = live.with(Prices(live.checkedAt + 1, mapOf("KAIAUSDT" to 0.0252)))
        assertEquals(0.0252, shown.price("KAIAUSDT"))
        // A coin that Binance did not send keeps its price.
        assertEquals(live.price("ENAUSDT"), shown.price("ENAUSDT"))
        assertEquals(live.coins.map { it.status }, shown.coins.map { it.status })
    }

    @Test
    fun `the price of the server is back once it is newer`() {
        assertSame(live, live.with(Prices(live.checkedAt - 1, mapOf("KAIAUSDT" to 0.0252))))
        assertSame(live, live.with(null))
    }
}
