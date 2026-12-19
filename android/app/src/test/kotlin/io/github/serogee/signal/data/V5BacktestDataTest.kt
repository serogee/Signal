package io.github.serogee.signal.data

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class V5BacktestDataTest {
    @Test
    fun `decodes bundled 6y Binance 1m V5 backtest payload with exact 2+2 and 2+1 totals`() {
        val context = RuntimeEnvironment.getApplication()
        val bundle = V5BacktestData.load(context)

        assertEquals(3_529, bundle.list22.trades)
        assertEquals(1_255, bundle.list22.wins)
        assertEquals(78.0, bundle.list22.totalR, 0.2)
        assertEquals(115.5, bundle.list22.maxDd, 0.01)
        assertEquals(37, bundle.list22.greenMonths)
        assertEquals(72, bundle.list22.totalMonths)
        assertEquals(4, bundle.list22.greenYears)
        assertEquals(6, bundle.list22.totalYears)
        assertEquals(1_306, bundle.list22.days.size)

        assertEquals(2_738, bundle.list21.trades)
        assertEquals(1_006, bundle.list21.wins)
        assertEquals(150.7, bundle.list21.totalR, 0.2)
        assertEquals(106.7, bundle.list21.maxDd, 0.01)
        assertEquals(38, bundle.list21.greenMonths)
        assertEquals(72, bundle.list21.totalMonths)
        assertEquals(4, bundle.list21.greenYears)
        assertEquals(6, bundle.list21.totalYears)
        assertEquals(1_196, bundle.list21.days.size)

        assertEquals(V5BacktestList.LIST_2_1, V5BacktestList.forSpikeCoins(1))
        assertEquals(V5BacktestList.LIST_2_2, V5BacktestList.forSpikeCoins(2))
        assertTrue(bundle.list22.days.first().date >= V5_BACKTEST_START)
        assertTrue(bundle.list22.days.last().date <= V5_BACKTEST_END)
    }
}
