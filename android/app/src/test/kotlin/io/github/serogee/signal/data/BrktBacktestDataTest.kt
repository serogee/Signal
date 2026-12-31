package io.github.serogee.signal.data

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import io.github.serogee.signal.ui.AdaptiveDropdownPositionProvider
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrktBacktestDataTest {
    private fun loadBundled(
        preset: BrktPreset = BrktPreset.ATR3_RR2,
        capMode: BrktCapMode = BrktCapMode.CAP_5,
    ): BrktBacktestBundle {
        val name = "brkt_backtest_${preset.key}.bin"
        val file = listOf(
            File("src/main/res/raw/$name"),
            File("app/src/main/res/raw/$name"),
        ).first { it.exists() }
        return file.inputStream().use { decodeBrktBacktest(it, preset, capMode) }
    }

    @Test
    fun `bundled 5y Binance Brkt3 Cap 5 backtest binaries decode to exact verified tier stats for all 3 presets`() {
        val p32 = loadBundled(BrktPreset.ATR3_RR2)
        assertEquals(1297, p32.low.trades)
        assertEquals(537, p32.low.wins)
        assertEquals(276.82, p32.low.totalR, 0.05)
        assertEquals(20.54, p32.low.maxDd, 0.02)
        assertEquals(60, p32.low.totalMonths)
        assertEquals(5, p32.low.totalYears)
        assertEquals(1297, p32.low.closedTrades.size)
        assertEquals(1297, p32.low.curve.size)
        assertEquals(p32.low.totalR, p32.low.curve.last().toDouble(), 0.01)
        assertEquals(p32.low.trades, p32.low.shorts.trades + p32.low.longs.trades)

        assertEquals(964, p32.med.trades)
        assertEquals(429, p32.med.wins)
        assertEquals(304.51, p32.med.totalR, 0.05)
        assertEquals(15.47, p32.med.maxDd, 0.02)
        assertEquals(47, p32.med.greenMonths)
        assertEquals(60, p32.med.totalMonths)
        assertEquals(5, p32.med.greenYears)
        assertEquals(964, p32.med.closedTrades.size)
        assertTrue(p32.med.avgStopPct != null && p32.med.avgStopPct in 0.08..0.12)
        assertTrue(p32.med.avgHoldMs != null && p32.med.avgHoldMs > 0L)
        assertTrue(p32.med.losingStreak > 0)

        assertEquals(545, p32.high.trades)
        assertEquals(242, p32.high.wins)
        assertEquals(166.54, p32.high.totalR, 0.05)
        assertEquals(12.34, p32.high.maxDd, 0.02)
        assertEquals(43, p32.high.greenMonths)
        assertEquals(60, p32.high.totalMonths)
        assertEquals(5, p32.high.greenYears)
        assertEquals(545, p32.high.closedTrades.size)
        assertTrue(p32.high.closedTrades.all { it.tier == BrktConfidenceTier.HIGH })
        assertTrue(
            p32.low.closedTrades.all { tr ->
                val oi = tr.oiChange12h
                val tb = tr.takerBuyRatio
                oi != null && oi >= -0.05 && tb != null &&
                    (if (tr.side == Side.LONG) tb >= 0.52 else (1.0 - tb) >= 0.52)
            },
        )

        val p175 = loadBundled(BrktPreset.ATR3_RR175)
        assertEquals(1346, p175.low.trades)
        assertEquals(590, p175.low.wins)
        assertEquals(246.30, p175.low.totalR, 0.05)
        assertEquals(21.42, p175.low.maxDd, 0.02)

        assertEquals(991, p175.med.trades)
        assertEquals(466, p175.med.wins)
        assertEquals(270.51, p175.med.totalR, 0.05)
        assertEquals(13.72, p175.med.maxDd, 0.02)
        assertEquals(48, p175.med.greenMonths)
        assertEquals(5, p175.med.greenYears)

        assertEquals(550, p175.high.trades)
        assertEquals(258, p175.high.wins)
        assertEquals(144.19, p175.high.totalR, 0.05)
        assertEquals(12.55, p175.high.maxDd, 0.02)
        assertEquals(45, p175.high.greenMonths)
        assertEquals(5, p175.high.greenYears)

        val p3515 = loadBundled(BrktPreset.ATR35_RR15)
        assertEquals(1374, p3515.low.trades)
        assertEquals(654, p3515.low.wins)
        assertEquals(233.72, p3515.low.totalR, 0.05)
        assertEquals(17.36, p3515.low.maxDd, 0.02)

        assertEquals(988, p3515.med.trades)
        assertEquals(504, p3515.med.wins)
        assertEquals(255.44, p3515.med.totalR, 0.05)
        assertEquals(11.94, p3515.med.maxDd, 0.02)
        assertEquals(49, p3515.med.greenMonths)
        assertEquals(5, p3515.med.greenYears)

        assertEquals(485, p3515.high.trades)
        assertEquals(249, p3515.high.wins)
        assertEquals(124.69, p3515.high.totalR, 0.05)
        assertEquals(13.54, p3515.high.maxDd, 0.02)
        assertEquals(45, p3515.high.greenMonths)
        assertEquals(4, p3515.high.greenYears)
    }

    @Test
    fun `bundled BK3 multi-cap binaries decode all 4 cap modes with consistent 2026-12-24 cutoff`() {
        val p32Off = loadBundled(BrktPreset.ATR3_RR2, BrktCapMode.OFF)
        assertEquals(BRKT_BACKTEST_END, p32Off.endDate)
        assertEquals(1333, p32Off.low.trades)
        assertEquals(972, p32Off.med.trades)
        assertEquals(305.32, p32Off.med.totalR, 0.05)
        assertEquals(15.47, p32Off.med.maxDd, 0.02)
        assertEquals(546, p32Off.high.trades)

        val p32Cap3 = loadBundled(BrktPreset.ATR3_RR2, BrktCapMode.CAP_3)
        assertEquals(BRKT_BACKTEST_END, p32Cap3.endDate)
        assertEquals(1093, p32Cap3.low.trades)
        assertEquals(855, p32Cap3.med.trades)
        assertEquals(279.20, p32Cap3.med.totalR, 0.05)
        assertEquals(14.46, p32Cap3.med.maxDd, 0.02)
        assertEquals(509, p32Cap3.high.trades)

        val p32Side3 = loadBundled(BrktPreset.ATR3_RR2, BrktCapMode.SIDE_3)
        assertEquals(BRKT_BACKTEST_END, p32Side3.endDate)
        assertEquals(1219, p32Side3.low.trades)
        assertEquals(906, p32Side3.med.trades)
        assertEquals(408, p32Side3.med.wins)
        assertEquals(301.22, p32Side3.med.totalR, 0.05)
        assertEquals(14.46, p32Side3.med.maxDd, 0.02)
        assertEquals(521, p32Side3.high.trades)
        assertEquals(173.10, p32Side3.high.totalR, 0.05)

        val p175Side3 = loadBundled(BrktPreset.ATR3_RR175, BrktCapMode.SIDE_3)
        assertEquals(954, p175Side3.med.trades)
        assertEquals(259.25, p175Side3.med.totalR, 0.05)

        val p3515Side3 = loadBundled(BrktPreset.ATR35_RR15, BrktCapMode.SIDE_3)
        assertEquals(946, p3515Side3.med.trades)
        assertEquals(245.67, p3515Side3.med.totalR, 0.05)

        val p225Cap5 = loadBundled(BrktPreset.ATR3_RR225, BrktCapMode.CAP_5)
        assertEquals(943, p225Cap5.med.trades)
        assertEquals(400, p225Cap5.med.wins)
        assertEquals(337.17, p225Cap5.med.totalR, 0.05)
        assertEquals(15.47, p225Cap5.med.maxDd, 0.02)
        val p225Side3 = loadBundled(BrktPreset.ATR3_RR225, BrktCapMode.SIDE_3)
        assertEquals(1162, p225Side3.low.trades)
        assertEquals(450, p225Side3.low.wins)
        assertEquals(879, p225Side3.med.trades)
        assertEquals(377, p225Side3.med.wins)
        assertEquals(328.41, p225Side3.med.totalR, 0.05)
        assertEquals(16.37, p225Side3.med.maxDd, 0.02)
        assertEquals(505, p225Side3.high.trades)
        assertEquals(214, p225Side3.high.wins)

        val p25Cap5 = loadBundled(BrktPreset.ATR3_RR25, BrktCapMode.CAP_5)
        assertEquals(912, p25Cap5.med.trades)
        assertEquals(364, p25Cap5.med.wins)
        assertEquals(342.47, p25Cap5.med.totalR, 0.05)
        val p25Side3 = loadBundled(BrktPreset.ATR3_RR25, BrktCapMode.SIDE_3)
        assertEquals(1118, p25Side3.low.trades)
        assertEquals(404, p25Side3.low.wins)
        assertEquals(844, p25Side3.med.trades)
        assertEquals(338, p25Side3.med.wins)
        assertEquals(322.82, p25Side3.med.totalR, 0.05)
        assertEquals(16.35, p25Side3.med.maxDd, 0.02)
        assertEquals(491, p25Side3.high.trades)
        assertEquals(199, p25Side3.high.wins)

        val p3Cap5 = loadBundled(BrktPreset.ATR3_RR3, BrktCapMode.CAP_5)
        assertEquals(862, p3Cap5.med.trades)
        assertEquals(315, p3Cap5.med.wins)
        assertEquals(380.55, p3Cap5.med.totalR, 0.05)
        val p3Side3 = loadBundled(BrktPreset.ATR3_RR3, BrktCapMode.SIDE_3)
        assertEquals(1001, p3Side3.low.trades)
        assertEquals(323, p3Side3.low.wins)
        assertEquals(779, p3Side3.med.trades)
        assertEquals(280, p3Side3.med.wins)
        assertEquals(326.13, p3Side3.med.totalR, 0.05)
        assertEquals(16.42, p3Side3.med.maxDd, 0.02)
        assertEquals(461, p3Side3.high.trades)
        assertEquals(163, p3Side3.high.wins)

        // Every preset's exact breakEven formula matches server trades.ts and staticWrPct matches standalone 3L+3S books.
        assertEquals(0.254491, BrktPreset.ATR3_RR3.breakEven, 1e-5)
        assertEquals(0.290764, BrktPreset.ATR3_RR25.breakEven, 1e-5)
        assertEquals(0.313076, BrktPreset.ATR3_RR225.breakEven, 1e-5)
        assertEquals(0.339096, BrktPreset.ATR3_RR2.breakEven, 1e-5)
        assertEquals(0.369833, BrktPreset.ATR3_RR175.breakEven, 1e-5)
        assertEquals(0.406699, BrktPreset.ATR35_RR15.breakEven, 1e-5)
        assertEquals(43, brktWholeWrPct(0.425))
        assertEquals(42, brktWholeWrPct(0.4249))
        for (preset in BrktPreset.entries) {
            val side3 = loadBundled(preset, BrktCapMode.SIDE_3)
            for (tier in BrktConfidenceTier.entries) {
                assertEquals(
                    brktWholeWrPct(side3.of(tier).winRate),
                    preset.staticWrPct(tier),
                    "${preset.key} ${tier.name} staticWrPct mismatch",
                )
            }
        }
    }

    @Test
    fun `AdaptiveDropdownPositionProvider preserves downward offset, flips above near bottom, and clamps horizontally`() {
        val provider = AdaptiveDropdownPositionProvider(
            alignment = Alignment.TopEnd,
            yOffsetPx = 36,
            edgeMarginPx = 8,
            minGapPx = 4,
        )
        val window = IntSize(width = 360, height = 780)
        val popup = IntSize(width = 256, height = 300)

        // Top anchor: keeps exact downward placement anchorBounds.top + yOffsetPx.
        val topPos = provider.calculatePosition(
            anchorBounds = IntRect(left = 260, top = 80, right = 344, bottom = 110),
            windowSize = window,
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = popup,
        )
        assertEquals(344 - 256, topPos.x)
        assertEquals(80 + 36, topPos.y)

        // Near-bottom anchor: flips cleanly above anchor using gap = (36 - 30) = 6px.
        val bottomPos = provider.calculatePosition(
            anchorBounds = IntRect(left = 260, top = 620, right = 344, bottom = 650),
            windowSize = window,
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = popup,
        )
        assertEquals(344 - 256, bottomPos.x)
        assertEquals(620 - 6 - 300, bottomPos.y)

        // Narrow left anchor with TopEnd alignment clamps safely to edgeMarginPx (8px).
        val leftClamped = provider.calculatePosition(
            anchorBounds = IntRect(left = 100, top = 80, right = 180, bottom = 110),
            windowSize = window,
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = popup,
        )
        assertEquals(8, leftClamped.x)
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
        assertEquals(1 to 1, brktGreenYears(buckets))
        assertEquals(0 to 0, brktGreenYears(emptyList()))
        val multiYear = brktLiveDayBuckets(
            listOf(
                BrktDailyStat("2025-11-01", -1.02, 0, 1),
                BrktDailyStat("2026-02-10", 1.98, 1, 0),
            ),
        )
        assertEquals(1 to 2, brktGreenYears(multiYear))
        val blocks = brktGroupByYearQuarters(buckets, includeEmptyQuarters = false)
        assertEquals(1, blocks.size)
        assertEquals(1, blocks.single().quarters.size)
        assertEquals(4, blocks.single().quarters.single().quarter)
        assertEquals(2.91, blocks.single().r, 1e-6)
    }

    @Test
    fun `mergeBrktBacktest appends post-2026-12-24 days, deduplicates, handles 2027 rollover, and falls back when null`() {
        val base = loadBundled(BrktPreset.ATR3_RR2)
        assertNull(base.syncedThrough)
        assertEquals(base, mergeBrktBacktest(base, null, BrktPreset.ATR3_RR2))
        val stale = BrktBacktestDelta(
            throughDate = LocalDate.of(2026, 12, 24),
            updatedAt = 1L,
            presets = emptyMap(),
        )
        assertEquals(base, mergeBrktBacktest(base, stale, BrktPreset.ATR3_RR2))

        val delta = BrktBacktestDelta(
            throughDate = LocalDate.of(2027, 1, 5),
            updatedAt = 2L,
            presets = mapOf(
                BrktPreset.ATR3_RR2 to BrktBacktestPresetDelta(
                    low = BrktBacktestTierDelta(20.6, emptyList()),
                    med = BrktBacktestTierDelta(
                        maxDd = 16.4,
                        days = listOf(
                            BrktDayBucket(LocalDate.of(2026, 12, 24), 9.99, 5, 0),
                            BrktDayBucket(LocalDate.of(2026, 12, 26), 1.98, 1, 0),
                            BrktDayBucket(LocalDate.of(2027, 1, 3), 1.96, 1, 0),
                            BrktDayBucket(LocalDate.of(2027, 1, 3), 2.02, 1, 0),
                        ),
                    ),
                    high = BrktBacktestTierDelta(12.4, emptyList()),
                ),
            ),
        )
        val merged = mergeBrktBacktest(base, delta, BrktPreset.ATR3_RR2)
        assertEquals(LocalDate.of(2027, 1, 5), merged.endDate)
        assertEquals(LocalDate.of(2027, 1, 5), merged.syncedThrough)
        assertEquals((2022..2027).toList(), merged.years)
        assertEquals(base.med.trades + 2, merged.med.trades)
        assertEquals(base.med.wins + 2, merged.med.wins)
        assertEquals(base.med.totalR + 4.00, merged.med.totalR, 0.01)
        assertEquals(16.4, merged.med.maxDd, 0.01)
        assertEquals(61, merged.med.totalMonths)
        assertEquals(base.med.greenMonths + 1, merged.med.greenMonths)
        assertEquals(6, merged.med.totalYears)
        assertEquals(6, merged.med.greenYears)
    }

    @Test
    fun `mergeBrktBacktest merges trade-level v5 deltas with 5-bit checksMask and sliceBrktBacktest computes exact custom ranges`() {
        val base = loadBundled(BrktPreset.ATR3_RR2)
        val extraTrade = BrktBacktestTrade(
            symbol = "OUSDT",
            side = Side.SHORT,
            openedAt = LocalDate.of(2026, 12, 25).atTime(2, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
            closedAt = LocalDate.of(2026, 12, 25).atTime(16, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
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
            oiChange12h = 0.042,
            takerBuyRatio = 0.39,
        )
        val delta = BrktBacktestDelta(
            throughDate = LocalDate.of(2026, 12, 25),
            updatedAt = 3L,
            presets = mapOf(
                BrktPreset.ATR3_RR2 to BrktBacktestPresetDelta(
                    low = BrktBacktestTierDelta(20.54, emptyList(), emptyList()),
                    med = BrktBacktestTierDelta(
                        maxDd = 15.47,
                        days = listOf(BrktDayBucket(LocalDate.of(2026, 12, 25), 1.97, 1, 0)),
                        trades = listOf(extraTrade, extraTrade),
                    ),
                    high = BrktBacktestTierDelta(12.34, emptyList(), emptyList()),
                ),
            ),
        )
        val merged = mergeBrktBacktest(base, delta, BrktPreset.ATR3_RR2)
        assertEquals(base.med.trades + 1, merged.med.trades)
        assertEquals(base.med.closedTrades.size + 1, merged.med.closedTrades.size)
        assertEquals(base.med.totalR + 1.97, merged.med.totalR, 0.01)
        assertEquals("OUSDT", merged.med.closedTrades.last().symbol)
        assertEquals(0.042, merged.med.closedTrades.last().oiChange12h!!, 1e-6)
        assertEquals(0.39, merged.med.closedTrades.last().takerBuyRatio!!, 1e-6)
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
        assertEquals(LocalDate.of(2026, 12, 25), ytd.endDate)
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

        val shortSlice = sliceBrktBacktest(merged.med, LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 25))
        assertEquals(1, shortSlice.trades)
        assertEquals(1, shortSlice.wins)
        assertEquals(1.97, shortSlice.totalR, 0.001)
        assertEquals(0.0, shortSlice.maxDd, 0.001)
        assertEquals(1L, shortSlice.spanDays)
    }
}
