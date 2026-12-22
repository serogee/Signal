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
        assertEquals(212.00, p32.low.totalR, 0.05)
        assertEquals(48.99, p32.low.maxDd, 0.02)
        assertEquals(47, p32.low.greenMonths)
        assertEquals(72, p32.low.totalMonths)
        assertEquals(5, p32.low.greenYears)
        assertEquals(2149, p32.low.closedTrades.size)
        assertEquals(2149, p32.low.curve.size)
        assertEquals(p32.low.totalR, p32.low.curve.last().toDouble(), 0.01)
        assertEquals(p32.low.trades, p32.low.shorts.trades + p32.low.longs.trades)

        assertEquals(1723, p32.med.trades)
        assertEquals(672, p32.med.wins)
        assertEquals(256.74, p32.med.totalR, 0.05)
        assertEquals(29.26, p32.med.maxDd, 0.02)
        assertEquals(50, p32.med.greenMonths)
        assertEquals(72, p32.med.totalMonths)
        assertEquals(6, p32.med.greenYears)
        assertEquals(1723, p32.med.closedTrades.size)
        assertTrue(p32.med.avgStopPct != null && p32.med.avgStopPct in 0.08..0.12)
        assertTrue(p32.med.avgHoldMs != null && p32.med.avgHoldMs > 0L)
        assertTrue(p32.med.losingStreak > 0)

        assertEquals(834, p32.high.trades)
        assertEquals(350, p32.high.wins)
        assertEquals(188.15, p32.high.totalR, 0.05)
        assertEquals(24.18, p32.high.maxDd, 0.02)
        assertEquals(46, p32.high.greenMonths)
        assertEquals(72, p32.high.totalMonths)
        assertEquals(6, p32.high.greenYears)
        assertEquals(834, p32.high.closedTrades.size)
        assertTrue(p32.high.closedTrades.all { it.tier == BrktConfidenceTier.HIGH })

        val p175 = loadBundled(BrktPreset.ATR3_RR175)
        assertEquals(2167, p175.low.trades)
        assertEquals(862, p175.low.wins)
        assertEquals(169.91, p175.low.totalR, 0.05)
        assertEquals(43.71, p175.low.maxDd, 0.02)
        assertEquals(45, p175.low.greenMonths)
        assertEquals(5, p175.low.greenYears)

        assertEquals(1735, p175.med.trades)
        assertEquals(719, p175.med.wins)
        assertEquals(208.67, p175.med.totalR, 0.05)
        assertEquals(25.94, p175.med.maxDd, 0.02)
        assertEquals(48, p175.med.greenMonths)
        assertEquals(6, p175.med.greenYears)

        assertEquals(838, p175.high.trades)
        assertEquals(378, p175.high.wins)
        assertEquals(177.12, p175.high.totalR, 0.05)
        assertEquals(19.20, p175.high.maxDd, 0.02)
        assertEquals(47, p175.high.greenMonths)
        assertEquals(6, p175.high.greenYears)

        val p3515 = loadBundled(BrktPreset.ATR35_RR15)
        assertEquals(2170, p3515.low.trades)
        assertEquals(955, p3515.low.wins)
        assertEquals(188.35, p3515.low.totalR, 0.05)
        assertEquals(36.58, p3515.low.maxDd, 0.02)
        assertEquals(50, p3515.low.greenMonths)
        assertEquals(5, p3515.low.greenYears)

        assertEquals(1665, p3515.med.trades)
        assertEquals(756, p3515.med.wins)
        assertEquals(196.64, p3515.med.totalR, 0.05)
        assertEquals(26.17, p3515.med.maxDd, 0.02)
        assertEquals(50, p3515.med.greenMonths)
        assertEquals(6, p3515.med.greenYears)

        assertEquals(707, p3515.high.trades)
        assertEquals(343, p3515.high.wins)
        assertEquals(132.76, p3515.high.totalR, 0.05)
        assertEquals(19.24, p3515.high.maxDd, 0.02)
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

    @Test
    fun `mergeBrktBacktest merges trade-level v3 deltas and sliceBrktBacktest computes exact custom ranges`() {
        val base = loadBundled(BrktPreset.ATR3_RR2)
        val extraTrade = BrktBacktestTrade(
            symbol = "OUSDT",
            side = Side.SHORT,
            openedAt = LocalDate.of(2026, 12, 18).atTime(2, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
            closedAt = LocalDate.of(2026, 12, 18).atTime(16, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
            entry = 0.6207,
            stopLoss = 0.695184,
            takeProfit = 0.471732,
            slPct = 0.12,
            tpPct = 0.24,
            score = 2,
            tier = BrktConfidenceTier.MED,
            checksMask = 9,
            priceR = 1.99,
            fundingR = -0.02,
            netR = 1.97,
            won = true,
        )
        val delta = BrktBacktestDelta(
            throughDate = LocalDate.of(2026, 12, 18),
            updatedAt = 3L,
            presets = mapOf(
                BrktPreset.ATR3_RR2 to BrktBacktestPresetDelta(
                    low = BrktBacktestTierDelta(48.99, emptyList(), emptyList()),
                    med = BrktBacktestTierDelta(
                        maxDd = 29.26,
                        days = listOf(BrktDayBucket(LocalDate.of(2026, 12, 18), 1.97, 1, 0)),
                        trades = listOf(extraTrade, extraTrade), // duplicate deduplicated
                    ),
                    high = BrktBacktestTierDelta(24.18, emptyList(), emptyList()),
                ),
            ),
        )
        val merged = mergeBrktBacktest(base, delta, BrktPreset.ATR3_RR2)
        assertEquals(base.med.trades + 1, merged.med.trades)
        assertEquals(base.med.closedTrades.size + 1, merged.med.closedTrades.size)
        assertEquals(base.med.totalR + 1.97, merged.med.totalR, 0.01)
        assertEquals("OUSDT", merged.med.closedTrades.last().symbol)
        assertEquals(
            BrktConfidenceChecks(isShort = true, decisiveBreak = false, slUncapped = false, highLiquidity = true),
            merged.med.closedTrades.last().checks,
        )

        // Full-range slice returns exact identity.
        assertEquals(merged.med, sliceBrktBacktest(merged.med, BRKT_BACKTEST_START, merged.endDate))

        // 2026 YTD slice recomputes trades, totalR, curve, maxDd, and month/year counts strictly within 2026.
        val ytd = sliceBrktBacktest(merged.med, LocalDate.of(2026, 1, 1), merged.endDate)
        assertEquals(LocalDate.of(2026, 1, 1), ytd.startDate)
        assertEquals(LocalDate.of(2026, 12, 18), ytd.endDate)
        assertEquals(12, ytd.totalMonths)
        assertEquals(1, ytd.totalYears)
        assertEquals(1, ytd.greenYears)
        assertEquals(ytd.closedTrades.size, ytd.trades)
        assertEquals(ytd.trades, ytd.curve.size)
        assertEquals(ytd.totalR, ytd.curve.last().toDouble(), 0.01)
        assertEquals(ytd.totalR, ytd.days.sumOf { it.r }, 0.01)
        assertEquals(ytd.trades, ytd.shorts.trades + ytd.longs.trades)
        assertTrue(ytd.maxDd > 0.0 && ytd.maxDd < merged.med.maxDd)
        assertTrue(ytd.closedTrades.all { !it.closedDate.isBefore(LocalDate.of(2026, 1, 1)) })

        // Short 2-day slice contains only the appended OUSDT trade.
        val shortSlice = sliceBrktBacktest(merged.med, LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 18))
        assertEquals(1, shortSlice.trades)
        assertEquals(1, shortSlice.wins)
        assertEquals(1.97, shortSlice.totalR, 0.001)
        assertEquals(0.0, shortSlice.maxDd, 0.001)
        assertEquals(1L, shortSlice.spanDays)
    }
}
