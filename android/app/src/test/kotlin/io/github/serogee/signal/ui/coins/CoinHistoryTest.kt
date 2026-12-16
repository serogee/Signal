package io.github.serogee.signal.ui.coins

import io.github.serogee.signal.data.PastSignal
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.pastTime
import io.github.serogee.signal.ui.theme.Colors
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class CoinHistoryTest {
    private val zone = ZoneId.of("Asia/Manila")
    private val now = Samples.now

    private fun signal(hoursAgo: Int, won: Boolean?) = PastSignal(Side.SHORT, 1.0, now - hoursAgo * 3_600_000L, won)

    @Test
    fun `the periods start at the daily list and then go back whole days`() {
        val periods = winRatePeriods(now, zone)
        assertEquals(listOf("8 AM", "7d", "30d", "90d", "365d"), periods.map { it.first })
        assertEquals(Samples.at(2026, 12, 16, 8, 0), periods[0].second)
        assertEquals(now - 7 * 86_400_000L, periods[1].second)
        // Before 8 AM, the list of yesterday still counts.
        assertEquals(Samples.at(2026, 12, 15, 8, 0), winRatePeriods(Samples.at(2026, 12, 16, 7, 59), zone)[0].second)
        assertEquals("5:30 AM", winRatePeriods(now, ZoneId.of("Asia/Kolkata"))[0].first)
    }

    @Test
    fun `an open signal does not count yet`() {
        val signals = listOf(signal(1, null), signal(2, true), signal(3, false), signal(30, true))
        assertEquals(WinRate(1, 2), winRate(signals, now - 24 * 3_600_000L))
        assertEquals(50, winRate(signals, now - 24 * 3_600_000L).percent)
        assertEquals(null, winRate(signals, now).percent)
    }

    @Test
    fun `gray at break-even and without signals`() {
        assertEquals(Colors.Green, winRateColor(36, 35))
        assertEquals(Colors.Red, winRateColor(34, 35))
        assertEquals(Colors.Muted, winRateColor(35, 35))
        assertEquals(Colors.Muted, winRateColor(null, 35))
    }

    @Test
    fun `times are relative up to yesterday`() {
        fun text(year: Int, month: Int, day: Int, hour: Int, minute: Int) =
            pastTime(Samples.at(year, month, day, hour, minute), now, zone)
        assertEquals("Just now", text(2026, 12, 16, 14, 41))
        assertEquals("5 min ago", text(2026, 12, 16, 14, 36))
        assertEquals("10 h ago", text(2026, 12, 16, 4, 12))
        assertEquals("Yesterday, 6:47 PM", text(2026, 12, 15, 18, 47))
        assertEquals("Dec 12, 11:17 AM", text(2026, 12, 12, 11, 17))
        assertEquals("Dec 30, 2025, 2:05 PM", text(2025, 12, 30, 14, 5))
    }
}
