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
    fun `bundled 5y Binance Brkt2 Cap 5 backtest binaries decode to exact verified tier stats for all 3 presets`() {
        val p32 = loadBundled(BrktPreset.ATR3_RR2)
        assertEquals(1706, p32.low.trades)
        assertEquals(643, p32.low.wins)
        assertEquals(192.73, p32.low.totalR, 0.05)
        assertEquals(32.79, p32.low.maxDd, 0.02)
        assertEquals(60, p32.low.totalMonths)
        assertEquals(5, p32.low.totalYears)
        assertEquals(1706, p32.low.closedTrades.size)
        assertEquals(1706, p32.low.curve.size)
        assertEquals(p32.low.totalR, p32.low.curve.last().toDouble(), 0.01)
        assertEquals(p32.low.trades, p32.low.shorts.trades + p32.low.longs.trades)

        assertEquals(1207, p32.med.trades)
        assertEquals(498, p32.med.wins)
        assertEquals(262.10, p32.med.totalR, 0.05)
        assertEquals(25.12, p32.med.maxDd, 0.02)
        assertEquals(43, p32.med.greenMonths)
        assertEquals(60, p32.med.totalMonths)
        assertEquals(5, p32.med.greenYears)
        assertEquals(1207, p32.med.closedTrades.size)
        assertTrue(p32.med.avgStopPct != null && p32.med.avgStopPct in 0.08..0.12)
        assertTrue(p32.med.avgHoldMs != null && p32.med.avgHoldMs > 0L)
        assertTrue(p32.med.losingStreak > 0)

        assertEquals(592, p32.high.trades)
        assertEquals(263, p32.high.wins)
        assertEquals(179.07, p32.high.totalR, 0.05)
        assertEquals(19.35, p32.high.maxDd, 0.02)
        assertEquals(42, p32.high.greenMonths)
        assertEquals(60, p32.high.totalMonths)
        assertEquals(5, p32.high.greenYears)
        assertEquals(592, p32.high.closedTrades.size)
        assertTrue(p32.high.closedTrades.all { it.tier == BrktConfidenceTier.HIGH })

        val p175 = loadBundled(BrktPreset.ATR3_RR175)
        assertEquals(1772, p175.low.trades)
        assertEquals(715, p175.low.wins)
        assertEquals(168.32, p175.low.totalR, 0.05)
        assertEquals(30.47, p175.low.maxDd, 0.02)

        assertEquals(1254, p175.med.trades)
        assertEquals(546, p175.med.wins)
        assertEquals(223.13, p175.med.totalR, 0.05)
        assertEquals(22.38, p175.med.maxDd, 0.02)
        assertEquals(43, p175.med.greenMonths)
        assertEquals(5, p175.med.greenYears)

        assertEquals(604, p175.high.trades)
        assertEquals(287, p175.high.wins)
        assertEquals(167.43, p175.high.totalR, 0.05)
        assertEquals(16.99, p175.high.maxDd, 0.02)
        assertEquals(44, p175.high.greenMonths)
        assertEquals(5, p175.high.greenYears)

        val p3515 = loadBundled(BrktPreset.ATR35_RR15)
        assertEquals(1766, p3515.low.trades)
        assertEquals(786, p3515.low.wins)
        assertEquals(177.66, p3515.low.totalR, 0.05)
        assertEquals(33.54, p3515.low.maxDd, 0.02)

        assertEquals(1202, p3515.med.trades)
        assertEquals(572, p3515.med.wins)
        assertEquals(207.99, p3515.med.totalR, 0.05)
        assertEquals(18.17, p3515.med.maxDd, 0.02)
        assertEquals(46, p3515.med.greenMonths)
        assertEquals(5, p3515.med.greenYears)

        assertEquals(512, p3515.high.trades)
        assertEquals(259, p3515.high.wins)
        assertEquals(122.85, p3515.high.totalR, 0.05)
        assertEquals(15.54, p3515.high.maxDd, 0.02)
        assertEquals(43, p3515.high.greenMonths)
        assertEquals(5, p3515.high.greenYears)
    }

    @Test
    fun `quarterly month blocks preserve exact yearly totals newest first with Q4 on top`() {
        val bundle = loadBundled()
        val blocks = brktGroupByYearQuarters(bundle.med.days, BRKT_BACKTEST_YEARS, includeEmptyQuarters = true)
        assertEquals(listOf(2026, 2025, 2024, 2023, 2022), blocks.map { it.year })
        assertTrue(blocks.all { it.quarters.map(BrktQuarterRow::quarter) == listOf(4, 3, 2, 1) })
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
            BrktDailyStat("2025-12-01", 1.98, 1, 0),
            BrktDailyStat("2025-12-06", -1.02, 0, 1),
            BrktDailyStat("2025-12-07", 2.01, 1, 0),
            BrktDailyStat("2025-12-13", 1.95, 1, 0),
        )
        val buckets = brktLiveDayBuckets(liveDaily)
        val blocks = brktGroupBySundayCalendar(buckets, maxDate = LocalDate.of(2025, 12, 13))
        assertEquals(1, blocks.size)
        val dec = blocks.single()
        assertEquals(YearMonth.of(2025, 12), dec.yearMonth)
        assertEquals(2, dec.weeks.size)

        val topWeek = dec.weeks[0]
        assertEquals(LocalDate.of(2025, 12, 7), topWeek.days[0]?.date)
        assertEquals(DayOfWeek.SUNDAY, topWeek.days[0]?.date?.dayOfWeek)
        assertEquals(LocalDate.of(2025, 12, 13), topWeek.days[6]?.date)
        assertEquals(3.96, topWeek.r, 1e-6)
        assertEquals(2, topWeek.won)
        assertEquals(0, topWeek.lost)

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
    fun `mergeBrktBacktest appends post-2026-12-20 days, deduplicates, handles 2027 rollover, and falls back when null`() {
        val base = loadBundled(BrktPreset.ATR3_RR2)
        assertEquals(base, mergeBrktBacktest(base, null, BrktPreset.ATR3_RR2))
        val stale = BrktBacktestDelta(
            throughDate = LocalDate.of(2026, 12, 20),
            updatedAt = 1L,
            presets = emptyMap(),
        )
        assertEquals(base, mergeBrktBacktest(base, stale, BrktPreset.ATR3_RR2))

        val delta = BrktBacktestDelta(
            throughDate = LocalDate.of(2027, 1, 5),
            updatedAt = 2L,
            presets = mapOf(
                BrktPreset.ATR3_RR2 to BrktBacktestPresetDelta(
                    low = BrktBacktestTierDelta(32.8, emptyList()),
                    med = BrktBacktestTierDelta(
                        maxDd = 26.4,
                        days = listOf(
                            BrktDayBucket(LocalDate.of(2026, 12, 20), 9.99, 5, 0),
                            BrktDayBucket(LocalDate.of(2026, 12, 22), 1.98, 1, 0),
                            BrktDayBucket(LocalDate.of(2027, 1, 3), 1.96, 1, 0),
                            BrktDayBucket(LocalDate.of(2027, 1, 3), 2.02, 1, 0),
                        ),
                    ),
                    high = BrktBacktestTierDelta(19.4, emptyList()),
                ),
            ),
        )
        val merged = mergeBrktBacktest(base, delta, BrktPreset.ATR3_RR2)
        assertEquals(LocalDate.of(2027, 1, 5), merged.endDate)
        assertEquals((2022..2027).toList(), merged.years)
        assertEquals(base.med.trades + 2, merged.med.trades)
        assertEquals(base.med.wins + 2, merged.med.wins)
        assertEquals(base.med.totalR + 4.00, merged.med.totalR, 0.01)
        assertEquals(26.4, merged.med.maxDd, 0.01)
        assertEquals(61, merged.med.totalMonths)
        assertEquals(base.med.greenMonths + 1, merged.med.greenMonths)
        assertEquals(6, merged.med.totalYears)
        assertEquals(6, merged.med.greenYears)
    }

    @Test
    fun `mergeBrktBacktest merges trade-level v4 deltas with 5-bit checksMask and sliceBrktBacktest computes exact custom ranges`() {
        val base = loadBundled(BrktPreset.ATR3_RR2)
        val extraTrade = BrktBacktestTrade(
            symbol = "OUSDT",
            side = Side.SHORT,
            openedAt = LocalDate.of(2026, 12, 21).atTime(2, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
            closedAt = LocalDate.of(2026, 12, 21).atTime(16, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
            entry = 0.6207,
            stopLoss = 0.695184,
            takeProfit = 0.471732,
            slPct = 0.12,
            tpPct = 0.24,
            score = 3,
            tier = BrktConfidenceTier.MED,
            checksMask = 25,
            priceR = 1.99,
            fundingR = -0.02,
            netR = 1.97,
            won = true,
        )
        val delta = BrktBacktestDelta(
            throughDate = LocalDate.of(2026, 12, 21),
            updatedAt = 3L,
            presets = mapOf(
                BrktPreset.ATR3_RR2 to BrktBacktestPresetDelta(
                    low = BrktBacktestTierDelta(32.79, emptyList(), emptyList()),
                    med = BrktBacktestTierDelta(
                        maxDd = 25.12,
                        days = listOf(BrktDayBucket(LocalDate.of(2026, 12, 21), 1.97, 1, 0)),
                        trades = listOf(extraTrade, extraTrade),
                    ),
                    high = BrktBacktestTierDelta(19.35, emptyList(), emptyList()),
                ),
            ),
        )
        val merged = mergeBrktBacktest(base, delta, BrktPreset.ATR3_RR2)
        assertEquals(base.med.trades + 1, merged.med.trades)
        assertEquals(base.med.closedTrades.size + 1, merged.med.closedTrades.size)
        assertEquals(base.med.totalR + 1.97, merged.med.totalR, 0.01)
        assertEquals("OUSDT", merged.med.closedTrades.last().symbol)
        assertEquals(
            BrktConfidenceChecks(
                isShort = true,
                decisiveBreak = false,
                slUncapped = false,
                highLiquidity = true,
                retailTrapped = true,
            ),
            merged.med.closedTrades.last().checks,
        )

        assertEquals(merged.med, sliceBrktBacktest(merged.med, BRKT_BACKTEST_START, merged.endDate))

        val ytd = sliceBrktBacktest(merged.med, LocalDate.of(2026, 1, 1), merged.endDate)
        assertEquals(LocalDate.of(2026, 1, 1), ytd.startDate)
        assertEquals(LocalDate.of(2026, 12, 21), ytd.endDate)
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

        val shortSlice = sliceBrktBacktest(merged.med, LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 21))
        assertEquals(1, shortSlice.trades)
        assertEquals(1, shortSlice.wins)
        assertEquals(1.97, shortSlice.totalR, 0.001)
        assertEquals(0.0, shortSlice.maxDd, 0.001)
        assertEquals(1L, shortSlice.spanDays)
    }
}
