package io.github.serogee.signal.data

import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrktBacktestDataTest {
    private fun loadBundled(): BrktBacktestBundle {
        val file = listOf(
            File("src/main/res/raw/brkt_backtest_binance.bin"),
            File("app/src/main/res/raw/brkt_backtest_binance.bin"),
        ).first { it.exists() }
        return file.inputStream().use(::decodeBrktBacktest)
    }

    @Test
    fun `bundled 6y Binance backtest binary decodes to exact verified tier stats`() {
        val bundle = loadBundled()

        assertEquals(2152, bundle.low.trades)
        assertEquals(804, bundle.low.wins)
        assertEquals(219.71, bundle.low.totalR, 0.02)
        assertEquals(38.2, bundle.low.maxDd, 0.01)
        assertEquals(48, bundle.low.greenMonths)
        assertEquals(72, bundle.low.totalMonths)
        assertEquals(6, bundle.low.greenYears)

        assertEquals(1725, bundle.med.trades)
        assertEquals(674, bundle.med.wins)
        assertEquals(261.80, bundle.med.totalR, 0.02)
        assertEquals(24.9, bundle.med.maxDd, 0.01)
        assertEquals(47, bundle.med.greenMonths)
        assertEquals(72, bundle.med.totalMonths)
        assertEquals(6, bundle.med.greenYears)

        assertEquals(838, bundle.high.trades)
        assertEquals(349, bundle.high.wins)
        assertEquals(181.72, bundle.high.totalR, 0.02)
        assertEquals(23.9, bundle.high.maxDd, 0.01)
        assertEquals(46, bundle.high.greenMonths)
        assertEquals(72, bundle.high.totalMonths)
        assertEquals(6, bundle.high.greenYears)
    }

    @Test
    fun `quarterly month blocks preserve exact yearly totals newest first with Q4 on top`() {
        val bundle = loadBundled()
        val blocks = brktGroupByYearQuarters(bundle.med.days, BRKT_BACKTEST_YEARS, includeEmptyQuarters = true)
        assertEquals(listOf(2026, 2025, 2024, 2023, 2022, 2021), blocks.map { it.year })
        assertTrue(blocks.all { it.quarters.map(BrktQuarterRow::quarter) == listOf(4, 3, 2, 1) })
        // Within each quarter row, months remain chronological left-to-right (Oct, Nov, Dec for Q4).
        val q4 = blocks.first().quarters.first()
        assertEquals(listOf(10, 11, 12), q4.months.map { it?.yearMonth?.monthValue })
        for (block in blocks) {
            val quarterSum = block.quarters.sumOf { it.r }
            assertEquals(block.r, quarterSum, 1e-6)
        }
        assertEquals(bundle.med.totalR, blocks.sumOf { it.r }, 1e-6)
        assertEquals(bundle.med.greenMonths, blocks.sumOf { it.greenMonths })
    }

    @Test
    fun `sunday-start calendar places latest week on top, aligns Sunday to col 0, and sums week rows exactly`() {
        val liveDaily = listOf(
            BrktDailyStat("2025-12-01", 1.98, 1, 0), // Monday -> col 1 (older week)
            BrktDailyStat("2025-12-06", -1.02, 0, 1), // Saturday -> col 6 (older week)
            BrktDailyStat("2025-12-07", 2.01, 1, 0), // Sunday -> col 0 (latest week)
            BrktDailyStat("2025-12-13", 1.95, 1, 0), // Saturday -> col 6 (latest week)
        )
        val buckets = brktLiveDayBuckets(liveDaily)
        val blocks = brktGroupBySundayCalendar(buckets, maxDate = LocalDate.of(2025, 12, 13))
        assertEquals(1, blocks.size)
        val dec = blocks.single()
        assertEquals(YearMonth.of(2025, 12), dec.yearMonth)
        assertEquals(2, dec.weeks.size)

        // Top row: latest week Dec 7 (Sun) .. Dec 13 (Sat).
        val topWeek = dec.weeks[0]
        assertEquals(LocalDate.of(2025, 12, 7), topWeek.days[0]?.date)
        assertEquals(DayOfWeek.SUNDAY, topWeek.days[0]?.date?.dayOfWeek)
        assertEquals(LocalDate.of(2025, 12, 13), topWeek.days[6]?.date)
        assertEquals(3.96, topWeek.r, 1e-6)
        assertEquals(2, topWeek.won)
        assertEquals(0, topWeek.lost)

        // Bottom row: earlier week Dec 1 (Mon) .. Dec 6 (Sat), col 0 is empty Sunday slot.
        val earlierWeek = dec.weeks[1]
        assertNull(earlierWeek.days[0])
        assertEquals(LocalDate.of(2025, 12, 1), earlierWeek.days[1]?.date)
        assertEquals(DayOfWeek.MONDAY, earlierWeek.days[1]?.date?.dayOfWeek)
        assertEquals(LocalDate.of(2025, 12, 6), earlierWeek.days[6]?.date)
        assertEquals(0.96, earlierWeek.r, 1e-6)
        assertEquals(1, earlierWeek.won)
        assertEquals(1, earlierWeek.lost)

        assertEquals(dec.r, dec.weeks.sumOf { it.r }, 1e-6)
        assertEquals(3, dec.greenDays)
        assertEquals(4, dec.activeDays)
    }

    @Test
    fun `live quarterly grouping omits empty quarters and counts green months`() {
        val buckets = brktLiveDayBuckets(
            listOf(
                BrktDailyStat("2026-10-15", -1.02, 0, 1),
                BrktDailyStat("2026-11-12", 1.97, 1, 0),
                BrktDailyStat("2026-12-18", 1.96, 1, 0),
            ),
        )
        assertEquals(2 to 3, brktGreenMonths(buckets))
        val blocks = brktGroupByYearQuarters(buckets, includeEmptyQuarters = false)
        assertEquals(1, blocks.size)
        assertEquals(1, blocks.single().quarters.size)
        assertEquals(4, blocks.single().quarters.single().quarter)
        assertEquals(2.91, blocks.single().r, 1e-6)
    }
}
