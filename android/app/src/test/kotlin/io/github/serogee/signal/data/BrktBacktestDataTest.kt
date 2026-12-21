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
    private fun loadBundled(preset: BrktPreset = BrktPreset.ATR3_RR2): BrktBacktestBundle {
        val name = "brkt_backtest_${preset.key}.bin"
        val file = listOf(
            File("src/main/res/raw/$name"),
            File("app/src/main/res/raw/$name"),
        ).first { it.exists() }
        return file.inputStream().use { decodeBrktBacktest(it, preset) }
    }

    @Test
    fun `bundled 6y Binance backtest binaries decode to exact verified tier stats for all 3 presets`() {
        val p32 = loadBundled(BrktPreset.ATR3_RR2)
        assertEquals(2149, p32.low.trades)
        assertEquals(800, p32.low.wins)
        assertEquals(212.05, p32.low.totalR, 0.05)
        assertEquals(49.0, p32.low.maxDd, 0.01)
        assertEquals(47, p32.low.greenMonths)
        assertEquals(72, p32.low.totalMonths)
        assertEquals(5, p32.low.greenYears)

        assertEquals(1723, p32.med.trades)
        assertEquals(672, p32.med.wins)
        assertEquals(256.81, p32.med.totalR, 0.05)
        assertEquals(29.3, p32.med.maxDd, 0.01)
        assertEquals(50, p32.med.greenMonths)
        assertEquals(72, p32.med.totalMonths)
        assertEquals(6, p32.med.greenYears)

        assertEquals(834, p32.high.trades)
        assertEquals(350, p32.high.wins)
        assertEquals(188.02, p32.high.totalR, 0.05)
        assertEquals(24.2, p32.high.maxDd, 0.01)
        assertEquals(46, p32.high.greenMonths)
        assertEquals(72, p32.high.totalMonths)
        assertEquals(6, p32.high.greenYears)

        val p175 = loadBundled(BrktPreset.ATR3_RR175)
        assertEquals(2167, p175.low.trades)
        assertEquals(862, p175.low.wins)
        assertEquals(169.85, p175.low.totalR, 0.15)
        assertEquals(43.7, p175.low.maxDd, 0.01)
        assertEquals(45, p175.low.greenMonths)
        assertEquals(5, p175.low.greenYears)

        assertEquals(1735, p175.med.trades)
        assertEquals(719, p175.med.wins)
        assertEquals(208.58, p175.med.totalR, 0.15)
        assertEquals(25.9, p175.med.maxDd, 0.01)
        assertEquals(48, p175.med.greenMonths)
        assertEquals(6, p175.med.greenYears)

        assertEquals(838, p175.high.trades)
        assertEquals(378, p175.high.wins)
        assertEquals(177.02, p175.high.totalR, 0.15)
        assertEquals(19.2, p175.high.maxDd, 0.01)
        assertEquals(47, p175.high.greenMonths)
        assertEquals(6, p175.high.greenYears)

        val p3515 = loadBundled(BrktPreset.ATR35_RR15)
        assertEquals(2170, p3515.low.trades)
        assertEquals(955, p3515.low.wins)
        assertEquals(188.25, p3515.low.totalR, 0.15)
        assertEquals(36.6, p3515.low.maxDd, 0.01)
        assertEquals(50, p3515.low.greenMonths)
        assertEquals(5, p3515.low.greenYears)

        assertEquals(1665, p3515.med.trades)
        assertEquals(756, p3515.med.wins)
        assertEquals(196.64, p3515.med.totalR, 0.15)
        assertEquals(26.2, p3515.med.maxDd, 0.01)
        assertEquals(50, p3515.med.greenMonths)
        assertEquals(6, p3515.med.greenYears)

        assertEquals(707, p3515.high.trades)
        assertEquals(343, p3515.high.wins)
        assertEquals(132.61, p3515.high.totalR, 0.15)
        assertEquals(19.2, p3515.high.maxDd, 0.01)
        assertEquals(47, p3515.high.greenMonths)
        assertEquals(6, p3515.high.greenYears)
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

    @Test
    fun `mergeBrktBacktest appends post-2026-12-17 days, deduplicates, handles 2027 rollover, and falls back when null`() {
        val base = loadBundled(BrktPreset.ATR3_RR2)
        // Null or stale delta returns static bundle unchanged.
        assertEquals(base, mergeBrktBacktest(base, null, BrktPreset.ATR3_RR2))
        val stale = BrktBacktestDelta(
            throughDate = LocalDate.of(2026, 12, 17),
            updatedAt = 1L,
            presets = emptyMap(),
        )
        assertEquals(base, mergeBrktBacktest(base, stale, BrktPreset.ATR3_RR2))

        // Delta crossing into January 2027 adds new trades, ignores <= 2026-12-17 duplicates, and rolls years to 7.
        val delta = BrktBacktestDelta(
            throughDate = LocalDate.of(2027, 1, 5),
            updatedAt = 2L,
            presets = mapOf(
                BrktPreset.ATR3_RR2 to BrktBacktestPresetDelta(
                    low = BrktBacktestTierDelta(49.0, emptyList()),
                    med = BrktBacktestTierDelta(
                        maxDd = 30.4,
                        days = listOf(
                            // Stale date <= 2026-12-17 must be ignored to prevent double counting.
                            BrktDayBucket(LocalDate.of(2026, 12, 17), 9.99, 5, 0),
                            BrktDayBucket(LocalDate.of(2026, 12, 19), 1.98, 1, 0),
                            BrktDayBucket(LocalDate.of(2027, 1, 3), 1.96, 1, 0),
                            // Duplicate date overrides cleanly without double counting.
                            BrktDayBucket(LocalDate.of(2027, 1, 3), 2.02, 1, 0),
                        ),
                    ),
                    high = BrktBacktestTierDelta(24.2, emptyList()),
                ),
            ),
        )
        val merged = mergeBrktBacktest(base, delta, BrktPreset.ATR3_RR2)
        assertEquals(LocalDate.of(2027, 1, 5), merged.endDate)
        assertEquals((2021..2027).toList(), merged.years)
        assertEquals(base.med.trades + 2, merged.med.trades)
        assertEquals(base.med.wins + 2, merged.med.wins)
        assertEquals(base.med.totalR + 4.00, merged.med.totalR, 0.01)
        assertEquals(30.4, merged.med.maxDd, 0.01)
        assertEquals(73, merged.med.totalMonths)
        assertEquals(base.med.greenMonths + 1, merged.med.greenMonths)
        assertEquals(7, merged.med.totalYears)
        assertEquals(7, merged.med.greenYears)
    }
}
