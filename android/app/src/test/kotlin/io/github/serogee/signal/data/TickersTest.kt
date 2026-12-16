package io.github.serogee.signal.data

import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class TickersTest {
    @Test
    fun `reads the change as a share`() = runTest {
        val row = """{"symbol":"KAIAUSDT","priceChangePercent":"-2.500","quoteVolume":"164000000.5","count":9}"""
        assertEquals(listOf(Ticker("KAIAUSDT", -0.025, 164000000.5)), loadTickers { "[$row]" })
    }

    @Test
    fun `gives null when Binance does not answer`() = runTest {
        assertNull(loadTickers { throw IOException("no internet") })
        assertNull(loadTickers { """{"code":-1003}""" })
    }
}
