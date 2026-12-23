package io.github.serogee.signal.data

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class V5BacktestDataTest {
    @Test
    fun `decodes bundled 6y V52 Binance 1m backtest payload with exact 2+2 and 2+1 trade stats`() {
        val context = RuntimeEnvironment.getApplication()
        val bundle = V5BacktestData.load(context)

        assertEquals(3_565, bundle.list22.trades)
        assertEquals(1_268, bundle.list22.wins)
        assertEquals(75.61, bundle.list22.totalR, 0.1)
        assertEquals(130.15, bundle.list22.maxDd, 0.1)
        assertEquals(37, bundle.list22.greenMonths)
        assertEquals(72, bundle.list22.totalMonths)
        assertEquals(4, bundle.list22.greenYears)
        assertEquals(6, bundle.list22.totalYears)
        assertEquals(3_565, bundle.list22.closedTrades.size)
        assertEquals(3_565, bundle.list22.curve.size)
        assertEquals(Count(587, 1_551), bundle.list22.shorts)
        assertEquals(Count(681, 2_014), bundle.list22.longs)
        assertEquals(Count(844, 2_334), bundle.list22.volatile)
        assertEquals(Count(424, 1_231), bundle.list22.spike)

        assertEquals(2_764, bundle.list21.trades)
        assertEquals(1_013, bundle.list21.wins)
        assertEquals(150.54, bundle.list21.totalR, 0.1)
        assertEquals(110.87, bundle.list21.maxDd, 0.1)
        assertEquals(41, bundle.list21.greenMonths)
        assertEquals(72, bundle.list21.totalMonths)
        assertEquals(4, bundle.list21.greenYears)
        assertEquals(6, bundle.list21.totalYears)
        assertEquals(2_764, bundle.list21.closedTrades.size)
        assertEquals(Count(491, 1_260), bundle.list21.shorts)
        assertEquals(Count(522, 1_504), bundle.list21.longs)
        assertEquals(Count(776, 2_106), bundle.list21.volatile)
        assertEquals(Count(237, 658), bundle.list21.spike)

        assertEquals(V5BacktestList.LIST_2_1, V5BacktestList.forSpikeCoins(1))
        assertEquals(V5BacktestList.LIST_2_2, V5BacktestList.forSpikeCoins(2))
        assertTrue(bundle.list22.days.first().date >= V5_BACKTEST_START)
        assertTrue(bundle.list22.days.last().date <= V5_BACKTEST_END)
    }

    @Test
    fun `merges server delta and slices custom UTC date ranges cleanly`() {
        val context = RuntimeEnvironment.getApplication()
        val base = V5BacktestData.load(context)
        val delta = Contract.fields("v5-backtest-delta").toV5BacktestDelta()
        val merged = mergeV5Backtest(base, delta)

        assertEquals(LocalDate.of(2026, 12, 23), merged.endDate)
        assertEquals(LocalDate.of(2026, 12, 23), merged.syncedThrough)
        assertEquals(base.list22.trades + 1, merged.list22.trades)
        assertEquals(base.list21.trades + 1, merged.list21.trades)
        assertEquals(base.list22.totalR + 1.95, merged.list22.totalR, 0.05)

        val ytd = sliceV5Backtest(merged.list21, LocalDate.of(2026, 1, 1), merged.endDate)
        assertEquals(LocalDate.of(2026, 1, 1), ytd.startDate)
        assertEquals(LocalDate.of(2026, 12, 23), ytd.endDate)
        assertEquals(1, ytd.totalYears)
        assertEquals(12, ytd.totalMonths)
        assertTrue(ytd.trades > 600)
    }
}
