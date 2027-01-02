package io.github.serogee.signal.data

import java.time.Instant
import java.time.LocalDate
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrktResultsBlendingTest {
    private val hour = 3_600_000L
    private val t0 = 1_797_350_400_000L // exact UTC hour

    private fun paperTrade(symbol: String, side: Side, openedAt: Long, closedAt: Long, r: Double) = BrktClosedTrade(
        symbol = symbol,
        side = side,
        won = r > 0.0,
        r = r,
        slPct = 0.08,
        time = closedAt,
        openedAt = openedAt,
        entry = 1.0,
        stopLoss = 0.92,
        takeProfit = 1.16,
        tpPct = 0.16,
        priceR = r,
        fundingR = 0.0,
        decimals = 4,
    )

    private fun botTrade(
        id: String,
        mode: BotMode,
        symbol: String,
        side: Side,
        barOpen: Long,
        closedAt: Long,
        r: Double,
        netUsdt: Double,
        feeUsdt: Double = -0.02,
        fundingUsdt: Double = -0.01,
        exitReason: BotExitReason = if (r > 0) BotExitReason.TAKE_PROFIT else BotExitReason.STOP_LOSS,
    ) = BotClosedTrade(
        tradeId = id,
        mode = mode,
        symbol = symbol,
        side = side,
        won = r > 0.0,
        exitWon = r > 0.0,
        r = r,
        priceR = r + 0.02,
        fundingR = -0.02,
        slPct = 0.08,
        tpPct = 0.16,
        openedAt = barOpen + hour + 3_000L,
        time = closedAt,
        barOpenTime = barOpen,
        entry = 1.0,
        fillPrice = 1.001,
        exitPrice = if (r > 0) 1.16 else 0.92,
        slippagePct = -0.0010,
        stopLoss = 0.92,
        takeProfit = 1.16,
        qty = 10.0,
        leverage = 4,
        plannedRiskUsdt = 1.0,
        actualRiskUsdt = 1.0,
        feeUsdt = feeUsdt,
        fundingUsdt = fundingUsdt,
        netUsdt = netUsdt,
        tpOrderType = BotTpOrderType.LIMIT,
        exitReason = exitReason,
        orderId = "ord-$id",
        decimals = 4,
    )

    private fun paperPeriod(
        from: Long,
        won: Int,
        trades: Int,
        r: Double,
        dollars: Double,
        risk: Double? = 0.65,
        volatile: Count = Count(0, 0),
        recent: List<BrktClosedTrade> = emptyList(),
    ) = BrktPeriod(
        from = from,
        won = won,
        trades = trades,
        r = r,
        dollars = dollars,
        risk = risk,
        avgStopPct = 0.08,
        losingStreak = 0,
        deepestDrop = 0.0,
        curve = emptyList(),
        shorts = Count(0, 0),
        longs = Count(0, 0),
        volatile = volatile,
        spike = Count(0, 0),
        watched = Count(0, 0),
        recent = recent,
    )

    @Test
    fun `ALL prioritizes Live over Demo over Paper without double-counting and preserves compounded USDT`() {
        // Trade 1 (ARC): present in Live, Demo, and Paper -> Live wins
        // Trade 2 (TAO): present in Demo and Paper -> Demo wins
        // Trade 3 (WIF): skipped by Live, present in Paper only -> Paper fills the gap
        val livePeriod = BotResultsPeriod(
            from = t0,
            won = 1,
            trades = 1,
            r = 1.92,
            usdt = 2.40,
            feesUsdt = -0.03,
            fundingUsdt = -0.01,
            vsPaperR = -0.06,
            skippedCount = 1,
            recent = listOf(botTrade("live-arc", BotMode.LIVE, "ARCUSDT", Side.SHORT, t0, t0 + 4 * hour, 1.92, 2.40, -0.03, -0.01)),
        )
        val demoPeriod = BotResultsPeriod(
            from = t0,
            won = 1,
            trades = 2,
            r = 0.95,
            usdt = 0.98,
            feesUsdt = -0.04,
            fundingUsdt = -0.02,
            recent = listOf(
                botTrade("demo-tao", BotMode.DEMO, "TAOUSDT", Side.LONG, t0 + hour, t0 + 5 * hour, -1.02, -1.10, -0.02, -0.01),
                botTrade("demo-arc", BotMode.DEMO, "ARCUSDT", Side.SHORT, t0, t0 + 4 * hour, 1.97, 2.08, -0.02, -0.01),
            ),
        )
        val paperPeriod = paperPeriod(
            from = t0,
            won = 2,
            trades = 3,
            r = 2.95,
            dollars = 1.92,
            risk = 0.65,
            recent = listOf(
                // Paper openedAt is barCloseTime + 1 = barOpenTime + 1h
                paperTrade("WIFUSDT", Side.SHORT, t0 + 3 * hour, t0 + 6 * hour, 1.98),
                paperTrade("TAOUSDT", Side.LONG, t0 + 2 * hour, t0 + 5 * hour, -1.01),
                paperTrade("ARCUSDT", Side.SHORT, t0 + hour, t0 + 4 * hour, 1.98),
            ),
        )

        val blended = blendBrktResults(
            source = BrktResultsSource.ALL,
            paper = paperPeriod,
            demo = demoPeriod,
            live = livePeriod,
            appBrkt = BrktSettings(),
            botSettings = BrktBotSettings(syncStrategy = true),
        )

        assertEquals(3, blended.trades)
        assertEquals(2, blended.won)
        assertEquals(1, blended.liveCount)
        assertEquals(1, blended.demoCount)
        assertEquals(1, blended.paperCount)
        assertEquals(1, blended.liveSkippedCount)
        assertEquals("1 Live (1 skip), 1 Demo, 1 Paper", blended.sourceSubtitle)
        assertTrue(blended.showOriginBadges)
        assertFalse(blended.mixedPresets)
        assertNull(blended.riskHint)

        // Exact R sum: 1.92 (Live) - 1.02 (Demo) + 1.98 (Paper) = 2.88
        assertEquals(2.88, blended.r, 0.001)
        // Exact USDT sum: 2.40 (Live compounded) - 1.10 (Demo compounded) + 1.98 * 0.65 (Paper) = 2.587
        assertEquals(2.40 - 1.10 + 1.98 * 0.65, blended.dollars, 0.001)
        assertEquals(listOf("WIFUSDT", "TAOUSDT", "ARCUSDT"), blended.recent.map { it.symbol })
        assertEquals(
            listOf(BrktTradeOrigin.PAPER, BrktTradeOrigin.DEMO, BrktTradeOrigin.LIVE),
            blended.recent.map { it.origin },
        )
    }

    @Test
    fun `ALL falls back to pure Paper server aggregates when no Bot trades exist`() {
        val paper = paperPeriod(
            from = t0,
            won = 72,
            trades = 175,
            r = 45.2,
            dollars = 29.38,
            risk = 0.65,
            volatile = Count(72, 175),
            recent = listOf(paperTrade("ARCUSDT", Side.SHORT, t0, t0 + 4 * hour, 1.98)),
        )
        val blended = blendBrktResults(
            source = BrktResultsSource.ALL,
            paper = paper,
            demo = null,
            live = null,
            appBrkt = BrktSettings(),
            botSettings = BrktBotSettings(),
        )
        assertEquals(175, blended.trades)
        assertEquals(72, blended.won)
        assertEquals(45.2, blended.r, 0.001)
        assertEquals(0.65, blended.riskHint)
        assertTrue(blended.hasKindSplits)
        assertTrue(blended.showOriginBadges)
        assertNull(blended.sourceSubtitle)
    }

    @Test
    fun `mixedPresets activates only in ALL when Sync is Off and custom strategy differs from Brkt3`() {
        val demo = BotResultsPeriod(
            from = t0,
            won = 1,
            trades = 1,
            r = 1.45,
            usdt = 1.50,
            recent = listOf(botTrade("d1", BotMode.DEMO, "ARCUSDT", Side.SHORT, t0, t0 + 4 * hour, 1.45, 1.50)),
        )
        val customBot = BrktBotSettings(
            syncStrategy = false,
            custom = BotStrategyOverride(atrMult = 3.5, rr = 1.5),
        )
        val allView = blendBrktResults(BrktResultsSource.ALL, null, demo, null, BrktSettings(), customBot)
        assertTrue(allView.mixedPresets)
        assertEquals("3.5x/1.5R", allView.botPresetSummary)
        assertEquals("3x/2R", allView.paperPresetSummary)

        // Switching to Demo Bot clears mixedPresets
        val demoOnly = blendBrktResults(BrktResultsSource.DEMO, null, demo, null, BrktSettings(), customBot)
        assertFalse(demoOnly.mixedPresets)
        assertEquals("1 Demo Bot", demoOnly.sourceSubtitle)
    }

    @Test
    fun `ALL aligns bot barOpenTime plus 1h with paper openedAt at barCloseTime plus 1 without double counting`() {
        // 13:00 bar closes at 13:59:59.999 -> Paper opens at 14:00:00.000, Bot has barOpenTime=13:00 and fills at 14:00:03
        val live = BotResultsPeriod(
            from = t0,
            won = 1,
            trades = 1,
            r = 1.90,
            usdt = 1.90,
            recent = listOf(botTrade("live-13", BotMode.LIVE, "ARCUSDT", Side.SHORT, t0, t0 + 4 * hour, 1.90, 1.90)),
        )
        val paper = paperPeriod(
            from = t0,
            won = 2,
            trades = 2,
            r = 0.98,
            dollars = 0.64,
            recent = listOf(
                // Same bar (14:00 entry) -> deduplicated against live-13
                paperTrade("ARCUSDT", Side.SHORT, t0 + hour, t0 + 4 * hour, 1.98),
                // Next hour bar (15:00 entry) -> distinct trade, preserved
                paperTrade("ARCUSDT", Side.SHORT, t0 + 2 * hour, t0 + 5 * hour, -1.00),
            ),
        )
        val blended = blendBrktResults(BrktResultsSource.ALL, paper, null, live, BrktSettings(), BrktBotSettings())
        assertEquals(2, blended.trades)
        assertEquals(1, blended.liveCount)
        assertEquals(1, blended.paperCount)
        assertEquals(0.90, blended.r, 0.001)
    }

    @Test
    fun `manual close prioritizes closed Paper in ALL, keeps active blue Manual on LIVE and Option 2 fallback while Paper open`() {
        // ARC: Live manually closed AND Paper already closed -> Paper wins in ALL with MANUAL_PAPER & null botExecution
        // ENA: Live & Demo both manually closed while Paper is still open -> Option 2: Live beats Demo with MANUAL_ACTIVE
        val live = BotResultsPeriod(
            from = t0,
            won = 2,
            trades = 2,
            r = 1.10,
            usdt = 1.10,
            recent = listOf(
                botTrade("live-ena", BotMode.LIVE, "ENAUSDT", Side.LONG, t0 + 2 * hour, t0 + 4 * hour, 0.50, 0.50, exitReason = BotExitReason.MANUAL_CLOSE),
                botTrade("live-arc", BotMode.LIVE, "ARCUSDT", Side.SHORT, t0, t0 + 3 * hour, 0.60, 0.60, exitReason = BotExitReason.MANUAL_CLOSE),
            ),
        )
        val demo = BotResultsPeriod(
            from = t0,
            won = 1,
            trades = 1,
            r = 0.45,
            usdt = 0.45,
            recent = listOf(
                botTrade("demo-ena", BotMode.DEMO, "ENAUSDT", Side.LONG, t0 + 2 * hour, t0 + 4 * hour, 0.45, 0.45, exitReason = BotExitReason.MANUAL_CLOSE),
            ),
        )
        val paper = paperPeriod(
            from = t0,
            won = 1,
            trades = 1,
            r = 1.98,
            dollars = 1.29,
            risk = 0.65,
            recent = listOf(
                paperTrade("ARCUSDT", Side.SHORT, t0 + hour, t0 + 6 * hour, 1.98),
            ),
        )

        val all = blendBrktResults(BrktResultsSource.ALL, paper, demo, live, BrktSettings(), BrktBotSettings())
        assertEquals(2, all.trades)
        assertEquals(1, all.paperCount)
        assertEquals(1, all.liveCount)
        assertEquals(0, all.demoCount)
        assertEquals(1.98 + 0.50, all.r, 0.001)

        val arcRow = all.recent.first { it.symbol == "ARCUSDT" }
        assertEquals(BrktTradeOrigin.PAPER, arcRow.origin)
        assertEquals(BrktTradeModifier.MANUAL_PAPER, arcRow.modifier)
        assertNull(arcRow.botExecution, "Overridden manual Paper row must clear botExecution to prevent double cards")
        val arcNote = assertNotNull(arcRow.overrideNote)
        assertEquals(BotMode.LIVE, arcNote.botMode)
        assertEquals(BotOverrideKind.MANUAL_CLOSE, arcNote.kind)
        assertTrue(arcNote.detail.contains("+0.60R"))

        val enaRow = all.recent.first { it.symbol == "ENAUSDT" }
        assertEquals(BrktTradeOrigin.LIVE, enaRow.origin)
        assertEquals(BrktTradeModifier.MANUAL_ACTIVE, enaRow.modifier)
        assertNotNull(enaRow.botExecution)
        assertNull(enaRow.overrideNote)

        // LIVE filter turns origin pills on and tags manual closes with active blue Manual
        val liveOnly = blendBrktResults(BrktResultsSource.LIVE, paper, demo, live, BrktSettings(), BrktBotSettings())
        assertTrue(liveOnly.showOriginBadges)
        assertTrue(liveOnly.recent.all { it.modifier == BrktTradeModifier.MANUAL_ACTIVE })
        assertEquals(1.10, liveOnly.r, 0.001)

        // PAPER filter keeps closed Paper stats unchanged (never open ENA), with Paper + Manual pill and override note
        val paperOnly = blendBrktResults(BrktResultsSource.PAPER, paper, demo, live, BrktSettings(), BrktBotSettings())
        assertEquals(1, paperOnly.trades)
        assertEquals(1, paperOnly.won)
        assertEquals(1.98, paperOnly.r, 0.001)
        assertEquals(1.29, paperOnly.dollars, 0.001)
        assertEquals(0.65, paperOnly.riskHint)
        assertTrue(paperOnly.hasKindSplits)
        assertTrue(paperOnly.showOriginBadges)
        assertEquals(BrktTradeOrigin.PAPER, paperOnly.recent.first().origin)
        assertEquals(BrktTradeModifier.MANUAL_PAPER, paperOnly.recent.first().modifier)
        assertNull(paperOnly.recent.first().botExecution)
        val paperArcNote = assertNotNull(paperOnly.recent.first().overrideNote)
        assertEquals(BotMode.LIVE, paperArcNote.botMode)
        assertEquals(BotOverrideKind.MANUAL_CLOSE, paperArcNote.kind)
        assertNull(paperOnly.sourceSubtitle)
    }

    @Test
    fun `skip-only ALL preserves over-200 server Paper aggregates while annotating skipped rows`() {
        val paper = paperPeriod(
            from = t0,
            won = 110,
            trades = 250,
            r = 88.5,
            dollars = 57.53,
            risk = 0.65,
            volatile = Count(110, 250),
            recent = listOf(
                paperTrade("WIFUSDT", Side.SHORT, t0 + hour, t0 + 4 * hour, 1.98),
                paperTrade("ARCUSDT", Side.LONG, t0 + 2 * hour, t0 + 5 * hour, -1.00),
            ),
        )
        val live = BotResultsPeriod(
            from = t0,
            skippedCount = 1,
            skips = listOf(
                BotSkippedEntry("WIFUSDT", Side.SHORT, t0, t0 + hour + 3_000L, "Price drifted 1.45% (max 1.00%)"),
            ),
        )
        val all = blendBrktResults(BrktResultsSource.ALL, paper, null, live, BrktSettings(), BrktBotSettings())
        // Server aggregates preserved without truncating to paper.recent.size (2)
        assertEquals(250, all.trades)
        assertEquals(110, all.won)
        assertEquals(88.5, all.r, 0.001)
        assertEquals(0.65, all.riskHint)
        assertTrue(all.hasKindSplits)
        assertTrue(all.showOriginBadges)
        assertEquals("1 Live skip, 250 Paper", all.sourceSubtitle)

        val wif = all.recent.first { it.symbol == "WIFUSDT" }
        assertEquals(BrktTradeModifier.SKIPPED_PAPER, wif.modifier)
        assertEquals(BotOverrideKind.SKIPPED, wif.overrideNote?.kind)
        assertEquals("Price drifted 1.45% (max 1.00%)", wif.overrideNote?.detail)
        assertNull(all.recent.first { it.symbol == "ARCUSDT" }.modifier)

        // PAPER filter preserves exact Paper aggregates with Paper + Skipped pill and no Bot skip subtitle
        val paperOnly = blendBrktResults(BrktResultsSource.PAPER, paper, null, live, BrktSettings(), BrktBotSettings())
        assertEquals(250, paperOnly.trades)
        assertEquals(110, paperOnly.won)
        assertEquals(88.5, paperOnly.r, 0.001)
        assertEquals(57.53, paperOnly.dollars, 0.001)
        assertTrue(paperOnly.hasKindSplits)
        assertTrue(paperOnly.showOriginBadges)
        assertNull(paperOnly.sourceSubtitle)
        assertEquals(0, paperOnly.skippedCount)
        val paperWif = paperOnly.recent.first { it.symbol == "WIFUSDT" }
        assertEquals(BrktTradeModifier.SKIPPED_PAPER, paperWif.modifier)
        assertEquals(BotOverrideKind.SKIPPED, paperWif.overrideNote?.kind)
        assertEquals("Price drifted 1.45% (max 1.00%)", paperWif.overrideNote?.detail)
        assertNull(paperOnly.recent.first { it.symbol == "ARCUSDT" }.modifier)
    }

    @Test
    fun `cross-span liveAll annotates Day Paper rows across midnight without hiding non-manual trades`() {
        val dayStart = t0 + 24 * hour
        val paperDay = paperPeriod(
            from = dayStart,
            won = 2,
            trades = 3,
            r = 2.95,
            dollars = 1.92,
            recent = listOf(
                // 1) Entry 23:00 yesterday (barOpen = dayStart - 2h), Live skipped yesterday, Paper closed 02:00 today
                paperTrade("WIFUSDT", Side.SHORT, dayStart - hour, dayStart + 2 * hour, 1.98),
                // 2) Entry 22:00 yesterday (barOpen = dayStart - 3h), Live closed manually 23:30 yesterday, Paper closed 03:00 today
                paperTrade("TAOUSDT", Side.LONG, dayStart - 2 * hour, dayStart + 3 * hour, -1.01),
                // 3) Entry 21:00 yesterday (barOpen = dayStart - 4h), Live hit TP 23:55 yesterday (non-manual), Paper hit TP 00:05 today
                paperTrade("ARCUSDT", Side.SHORT, dayStart - 3 * hour, dayStart + 300_000L, 1.98),
            ),
        )
        val liveDay = BotResultsPeriod(from = dayStart) // empty today
        val liveAll = BotResultsPeriod(
            from = t0,
            won = 2,
            trades = 2,
            r = 2.50,
            usdt = 2.50,
            skippedCount = 1,
            recent = listOf(
                botTrade("live-tao-man", BotMode.LIVE, "TAOUSDT", Side.LONG, dayStart - 3 * hour, dayStart - 1_800_000L, 0.55, 0.55, exitReason = BotExitReason.MANUAL_CLOSE),
                botTrade("live-arc-tp", BotMode.LIVE, "ARCUSDT", Side.SHORT, dayStart - 4 * hour, dayStart - 300_000L, 1.95, 1.95, exitReason = BotExitReason.TAKE_PROFIT),
            ),
            skips = listOf(
                BotSkippedEntry("WIFUSDT", Side.SHORT, dayStart - 2 * hour, dayStart - hour + 3_000L, "Binance -2019: Margin is insufficient."),
            ),
        )

        val dayView = blendBrktResults(
            source = BrktResultsSource.ALL,
            paper = paperDay,
            demo = null,
            live = liveDay,
            appBrkt = BrktSettings(),
            botSettings = BrktBotSettings(),
            liveAll = liveAll,
            demoAll = null,
        )
        assertEquals(3, dayView.trades)
        assertTrue(dayView.showOriginBadges)
        assertEquals(BrktTradeModifier.SKIPPED_PAPER, dayView.recent.first { it.symbol == "WIFUSDT" }.modifier)
        assertEquals(BrktTradeModifier.MANUAL_PAPER, dayView.recent.first { it.symbol == "TAOUSDT" }.modifier)
        // Non-manual yesterday Live trade in liveAll must NOT hide today's ARC Paper row!
        val arc = dayView.recent.first { it.symbol == "ARCUSDT" }
        assertEquals(BrktTradeOrigin.PAPER, arc.origin)
        assertNull(arc.modifier)

        // PAPER filter also tags cross-span skips and manual closes across midnight without altering Paper totals
        val paperDayView = blendBrktResults(
            source = BrktResultsSource.PAPER,
            paper = paperDay,
            demo = null,
            live = liveDay,
            appBrkt = BrktSettings(),
            botSettings = BrktBotSettings(),
            liveAll = liveAll,
            demoAll = null,
        )
        assertEquals(3, paperDayView.trades)
        assertEquals(2.95, paperDayView.r, 0.001)
        assertTrue(paperDayView.showOriginBadges)
        assertNull(paperDayView.sourceSubtitle)
        assertEquals(BrktTradeModifier.SKIPPED_PAPER, paperDayView.recent.first { it.symbol == "WIFUSDT" }.modifier)
        assertEquals(BrktTradeModifier.MANUAL_PAPER, paperDayView.recent.first { it.symbol == "TAOUSDT" }.modifier)
        assertNull(paperDayView.recent.first { it.symbol == "ARCUSDT" }.modifier)
    }

    @Test
    fun `blendBrktResults re-buckets daily stats in chosen timezone up to 200 trades and flags server UTC fallback above 200`() {
        val savedTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Manila"))
            // 2026-12-17 18:00 UTC == 2026-12-18 02:00 Asia/Manila
            val closedMs = Instant.parse("2026-12-17T18:00:00Z").toEpochMilli()
            val single = paperPeriod(
                from = Instant.parse("2026-12-01T00:00:00Z").toEpochMilli(),
                won = 1,
                trades = 1,
                r = 1.98,
                dollars = 1.29,
                recent = listOf(paperTrade("ARCUSDT", Side.SHORT, closedMs - 4 * hour, closedMs, 1.98)),
            ).copy(daily = listOf(BrktDailyStat("2026-12-17", 1.98, 1, 0)))

            val localView = blendBrktResults(
                source = BrktResultsSource.ALL,
                paper = single,
                demo = null,
                live = null,
                appBrkt = BrktSettings(),
                botSettings = null,
                timeDisplay = TimeDisplay.LOCAL,
            )
            assertFalse(localView.dailyUsesServerUtc)
            assertEquals(listOf(LocalDate.of(2026, 12, 18)), localView.daily.map { it.date })

            val utcView = blendBrktResults(
                source = BrktResultsSource.ALL,
                paper = single,
                demo = null,
                live = null,
                appBrkt = BrktSettings(),
                botSettings = null,
                timeDisplay = TimeDisplay.UTC,
            )
            assertFalse(utcView.dailyUsesServerUtc)
            assertEquals(listOf(LocalDate.of(2026, 12, 17)), utcView.daily.map { it.date })

            // >200 trades (trades > recent.size): falls back to server UTC daily and marks dailyUsesServerUtc = true.
            val truncated = single.copy(trades = 250)
            val fallbackView = blendBrktResults(
                source = BrktResultsSource.ALL,
                paper = truncated,
                demo = null,
                live = null,
                appBrkt = BrktSettings(),
                botSettings = null,
                timeDisplay = TimeDisplay.LOCAL,
            )
            assertTrue(fallbackView.dailyUsesServerUtc)
            assertEquals(listOf(LocalDate.of(2026, 12, 17)), fallbackView.daily.map { it.date })
        } finally {
            TimeZone.setDefault(savedTz)
        }
    }

    @Test
    fun `TimeDisplay summary formats positive, zero, negative, and half-hour offsets cleanly`() {
        val savedTz = TimeZone.getDefault()
        val winterMs = Instant.parse("2026-12-16T12:00:00Z").toEpochMilli()
        try {
            assertEquals("Exchange UTC clock", TimeDisplay.UTC.summary(winterMs))

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Manila"))
            assertEquals("Your timezone (UTC+8)", TimeDisplay.LOCAL.summary(winterMs))

            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertEquals("Your timezone (UTC+0)", TimeDisplay.LOCAL.summary(winterMs))

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
            assertEquals("Your timezone (UTC+5:30)", TimeDisplay.LOCAL.summary(winterMs))

            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            assertEquals("Your timezone (UTC-5)", TimeDisplay.LOCAL.summary(winterMs))
        } finally {
            TimeZone.setDefault(savedTz)
        }
    }

    @Test
    fun `manual override hold duration matches Format duration for sub-minute and exact 24h holds`() {
        val bar1 = t0
        val bar2 = t0 + 2 * hour
        val bar3 = t0 + 4 * hour
        val live = BotResultsPeriod(
            from = t0,
            won = 3,
            trades = 3,
            r = 1.5,
            usdt = 1.5,
            recent = listOf(
                // <1m hold (30s)
                botTrade("sub-min", BotMode.LIVE, "ARCUSDT", Side.SHORT, bar1, bar1 + hour + 33_000L, 0.5, 0.5, exitReason = BotExitReason.MANUAL_CLOSE),
                // Exact 24h hold
                botTrade("exact-1d", BotMode.LIVE, "TAOUSDT", Side.LONG, bar2, bar2 + 25 * hour + 3_000L, 0.5, 0.5, exitReason = BotExitReason.MANUAL_CLOSE),
                // 30h hold (1d 6h)
                botTrade("day-plus", BotMode.LIVE, "WIFUSDT", Side.SHORT, bar3, bar3 + 31 * hour + 3_000L, 0.5, 0.5, exitReason = BotExitReason.MANUAL_CLOSE),
            ),
        )
        val paper = paperPeriod(
            from = t0,
            won = 3,
            trades = 3,
            r = 6.0,
            dollars = 3.9,
            recent = listOf(
                paperTrade("ARCUSDT", Side.SHORT, bar1 + hour, bar1 + 5 * hour, 2.0),
                paperTrade("TAOUSDT", Side.LONG, bar2 + hour, bar2 + 28 * hour, 2.0),
                paperTrade("WIFUSDT", Side.SHORT, bar3 + hour, bar3 + 34 * hour, 2.0),
            ),
        )
        val blended = blendBrktResults(BrktResultsSource.ALL, paper, null, live, BrktSettings(), BrktBotSettings())
        assertTrue(blended.recent.first { it.symbol == "ARCUSDT" }.overrideNote!!.detail.endsWith("after <1m"))
        assertTrue(blended.recent.first { it.symbol == "TAOUSDT" }.overrideNote!!.detail.endsWith("after 1d"))
        assertTrue(blended.recent.first { it.symbol == "WIFUSDT" }.overrideNote!!.detail.endsWith("after 1d 6h"))
    }

    @Test
    fun `PAPER ignores Demo manual close and skip annotations on bars where Live executed normally`() {
        val bar1 = t0
        val bar2 = t0 + 2 * hour
        val live = BotResultsPeriod(
            from = t0,
            won = 2,
            trades = 2,
            r = 3.80,
            usdt = 3.80,
            recent = listOf(
                botTrade("live-arc", BotMode.LIVE, "ARCUSDT", Side.SHORT, bar1, bar1 + 4 * hour, 1.90, 1.90, exitReason = BotExitReason.TAKE_PROFIT),
                botTrade("live-tao", BotMode.LIVE, "TAOUSDT", Side.LONG, bar2, bar2 + 4 * hour, 1.90, 1.90, exitReason = BotExitReason.STOP_LOSS),
            ),
        )
        val demo = BotResultsPeriod(
            from = t0,
            won = 1,
            trades = 1,
            r = 0.40,
            usdt = 0.40,
            skippedCount = 1,
            recent = listOf(
                botTrade("demo-arc", BotMode.DEMO, "ARCUSDT", Side.SHORT, bar1, bar1 + 2 * hour, 0.40, 0.40, exitReason = BotExitReason.MANUAL_CLOSE),
            ),
            skips = listOf(
                BotSkippedEntry(symbol = "TAOUSDT", side = Side.LONG, barOpenTime = bar2, time = bar2 + hour + 5_000L, reason = "Insufficient free margin"),
            ),
        )
        val paper = paperPeriod(
            from = t0,
            won = 2,
            trades = 2,
            r = 3.96,
            dollars = 2.57,
            recent = listOf(
                paperTrade("ARCUSDT", Side.SHORT, bar1 + hour, bar1 + 4 * hour, 1.98),
                paperTrade("TAOUSDT", Side.LONG, bar2 + hour, bar2 + 4 * hour, 1.98),
            ),
        )

        val paperView = blendBrktResults(BrktResultsSource.PAPER, paper, demo, live, BrktSettings(), BrktBotSettings())
        assertEquals(2, paperView.recent.size)
        assertEquals(null, paperView.recent.first { it.symbol == "ARCUSDT" }.modifier)
        assertEquals(null, paperView.recent.first { it.symbol == "TAOUSDT" }.modifier)
        assertEquals(null, paperView.recent.first { it.symbol == "ARCUSDT" }.overrideNote)
        assertEquals(null, paperView.recent.first { it.symbol == "TAOUSDT" }.overrideNote)
    }

    @Test
    fun `ALL ignores empty source from, clamps capped from, nulls Paper CurvePoint usdt, and suppresses liveNormalKeys Demo manual`() {
        val bar1 = t0
        val bar2 = t0 + 2 * hour
        // Empty Demo period carries an old 1-year from timestamp -> must NOT drag blended.from backward.
        val emptyOldDemo = BotResultsPeriod(from = t0 - 365L * 24 * hour, won = 0, trades = 0)
        // Capped Live period (trades=250 > recent.size=1) with an old from -> must clamp up to oldestFirst.first().time.
        val cappedLive = BotResultsPeriod(
            from = t0 - 180L * 24 * hour,
            won = 1,
            trades = 250,
            r = 2.0,
            usdt = 2.5,
            recent = listOf(
                botTrade("live-arc", BotMode.LIVE, "ARCUSDT", Side.SHORT, bar1, bar1 + 4 * hour, 2.0, 2.5),
            ),
        )
        // Demo manual close on the exact same bar where Live executed normally (bar1) + Paper trade on bar2
        val demoManualOnLive = BotResultsPeriod(
            from = t0,
            won = 1,
            trades = 1,
            r = 0.5,
            usdt = 0.5,
            recent = listOf(
                botTrade("demo-arc", BotMode.DEMO, "ARCUSDT", Side.SHORT, bar1, bar1 + 2 * hour, 0.5, 0.5, exitReason = BotExitReason.MANUAL_CLOSE),
            ),
        )
        val paper = paperPeriod(
            from = t0,
            won = 2,
            trades = 2,
            r = 3.9,
            dollars = 2.5,
            risk = 0.65,
            recent = listOf(
                paperTrade("WIFUSDT", Side.LONG, bar2 + hour, bar2 + 5 * hour, 1.9),
                paperTrade("ARCUSDT", Side.SHORT, bar1 + hour, bar1 + 4 * hour, 2.0),
            ),
        )

        val cappedView = blendBrktResults(BrktResultsSource.ALL, paper, emptyOldDemo, cappedLive, BrktSettings(), BrktBotSettings())
        assertEquals(bar1 + 4 * hour, cappedView.from)
        assertEquals(2, cappedView.curvePoints.size)
        assertEquals(2.5, cappedView.curvePoints[0].usdt!!, 0.001)
        assertNull(cappedView.curvePoints[1].usdt, "Paper curve points must not carry fabricated USD")
        assertEquals(2.5 + 1.9 * 0.65, cappedView.dollars, 0.001)
        assertEquals(1.16, cappedView.recent.first { it.symbol == "ARCUSDT" }.botExecution?.exitPrice)

        // When Live executed bar1 in liveAll (cross-midnight), Demo manual close in current span must be skipped and claim bar1!
        val crossView = blendBrktResults(
            source = BrktResultsSource.ALL,
            paper = paper,
            demo = demoManualOnLive,
            live = BotResultsPeriod(from = t0, won = 0, trades = 0),
            appBrkt = BrktSettings(),
            botSettings = BrktBotSettings(),
            liveAll = cappedLive,
        )
        assertEquals(listOf("WIFUSDT"), crossView.recent.map { it.symbol })
    }

    @Test
    fun `ALL preserves skippedCount and liveSkippedCount when merged trades become empty`() {
        val bar1 = t0
        val liveAll = BotResultsPeriod(
            from = t0,
            won = 1,
            trades = 1,
            r = 2.0,
            usdt = 2.0,
            recent = listOf(
                botTrade("live-arc", BotMode.LIVE, "ARCUSDT", Side.SHORT, bar1, bar1 + 4 * hour, 2.0, 2.0),
            ),
        )
        val liveDayWithSkip = BotResultsPeriod(
            from = t0,
            won = 0,
            trades = 0,
            skippedCount = 2,
            skips = listOf(
                BotSkippedEntry("WIFUSDT", Side.LONG, bar1 + hour, bar1 + 2 * hour, "Price drifted"),
                BotSkippedEntry("ENAUSDT", Side.SHORT, bar1 + 2 * hour, bar1 + 3 * hour, "Insufficient free margin"),
            ),
        )
        val demoDayManualOnLiveBar = BotResultsPeriod(
            from = t0,
            won = 1,
            trades = 1,
            r = 0.5,
            usdt = 0.5,
            skippedCount = 1,
            recent = listOf(
                botTrade("demo-arc", BotMode.DEMO, "ARCUSDT", Side.SHORT, bar1, bar1 + 2 * hour, 0.5, 0.5, exitReason = BotExitReason.MANUAL_CLOSE),
            ),
        )
        val emptyMerged = blendBrktResults(
            source = BrktResultsSource.ALL,
            paper = null,
            demo = demoDayManualOnLiveBar,
            live = liveDayWithSkip,
            appBrkt = BrktSettings(),
            botSettings = BrktBotSettings(),
            liveAll = liveAll,
        )
        assertEquals(0, emptyMerged.trades)
        assertEquals(3, emptyMerged.skippedCount)
        assertEquals(2, emptyMerged.liveSkippedCount)

        // ALL with paper == null and 0 bot trades still preserves live and demo skip counts.
        val paperNullAll = blendBrktResults(
            source = BrktResultsSource.ALL,
            paper = null,
            demo = BotResultsPeriod(from = t0, won = 0, trades = 0, skippedCount = 1),
            live = liveDayWithSkip,
            appBrkt = BrktSettings(),
            botSettings = BrktBotSettings(),
        )
        assertEquals(0, paperNullAll.trades)
        assertEquals(3, paperNullAll.skippedCount)
        assertEquals(2, paperNullAll.liveSkippedCount)

        // LIVE filter with 0 trades still preserves liveSkippedCount.
        val liveZeroTrades = blendBrktResults(
            source = BrktResultsSource.LIVE,
            paper = null,
            demo = null,
            live = liveDayWithSkip,
            appBrkt = BrktSettings(),
            botSettings = BrktBotSettings(),
        )
        assertEquals(0, liveZeroTrades.trades)
        assertEquals(2, liveZeroTrades.skippedCount)
        assertEquals(2, liveZeroTrades.liveSkippedCount)

        // ALL with non-null 0-trade Paper period and Live skips omits "0 Paper" from sourceSubtitle.
        val zeroPaperWithSkip = blendBrktResults(
            source = BrktResultsSource.ALL,
            paper = paperPeriod(from = t0, won = 0, trades = 0, r = 0.0, dollars = 0.0, recent = emptyList()),
            demo = BotResultsPeriod(from = t0, won = 0, trades = 0),
            live = liveDayWithSkip,
            appBrkt = BrktSettings(),
            botSettings = BrktBotSettings(),
        )
        assertEquals("2 Live skip", zeroPaperWithSkip.sourceSubtitle)
    }
}
