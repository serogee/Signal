package io.github.serogee.signal.ui.coins

import io.github.serogee.signal.data.Check
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.price
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class LateEntryTest {
    private val minute = 60_000L
    private val ena = Samples.coin("ENA")

    private fun Coin.after(minutes: Int, at: Double = price) = canEnterNow(at, openedAt!! + minutes * minute)
    private fun Coin.failing(name: Check.Name) = copy(checks = checks.map { if (it.name == name) it.copy(passed = false) else it })

    @Test
    fun `open for 8 hours while the bigger line agrees`() {
        assertTrue(ena.after(0))
        assertTrue(ena.after(8 * 60))
        assertFalse(ena.after(8 * 60 + 1))
        assertFalse(ena.failing(Check.Name.BIGGER_TREND).after(0))
        // The checks of the current time frame do not matter.
        assertTrue(ena.failing(Check.Name.MACD).failing(Check.Name.SIGNAL).after(60))
    }

    @Test
    fun `the bigger MACD counts from 30 minutes on`() {
        val turned = ena.failing(Check.Name.BIGGER_MACD)
        assertTrue(turned.after(29))
        assertFalse(turned.after(30))
    }

    @Test
    fun `locked at the stop and target of the signal, and without a trade`() {
        assertFalse(ena.after(5, ena.stopLoss))
        assertFalse(ena.after(5, ena.takeProfit))
        assertFalse(ena.after(5, 0.0))
        assertFalse(Samples.coin("KAIA").canEnterNow(0.02531, Samples.now))
        assertFalse(ena.copy(openedAt = null).canEnterNow(ena.price, Samples.now))
    }

    @Test
    fun `the new prices fit the price step, with the stop toward the entry`() {
        fun prices(coin: Coin, at: Double, settings: Settings = Settings()) =
            coin.enteredAt(at, settings).run { listOf(entry, stopLoss, takeProfit).map { price(it, decimals) } }
        assertEquals(listOf("0.2790", "0.2901", "0.2567"), prices(ena, 0.2790))
        assertEquals(listOf("0.2790", "0.2845", "0.2623"), prices(ena, 0.2790, Settings(stopLoss = 2.0, takeProfit = 6.0)))
        // The same numbers as in the tests of the server.
        val long = ena.copy(side = Side.LONG, decimals = 5, tick = 0.00001)
        assertEquals(listOf("0.03342", "0.03209", "0.03609"), prices(long, 0.03342))
        assertEquals(listOf("0.02517", "0.02617", "0.02316"), prices(long.copy(side = Side.SHORT), 0.025169))
        // A step that is not a power of ten.
        assertEquals(listOf("100.05", "96.05", "108.05"), prices(long.copy(decimals = 2, tick = 0.05), 100.04))
    }

    @Test
    fun `durations have two units at most`() {
        fun text(minutes: Int) = duration(minutes * minute)
        assertEquals(listOf("<1m", "1m", "59m", "1h", "3h 10m"), listOf(0, 1, 59, 60, 190).map(::text))
        assertEquals(listOf("23h 59m", "1d", "1d", "2d 6h"), listOf(1439, 1440, 1499, 3240).map(::text))
    }
}
