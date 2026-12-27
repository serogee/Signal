package io.github.serogee.signal.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
        exitReason = if (r > 0) BotExitReason.TAKE_PROFIT else BotExitReason.STOP_LOSS,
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
        assertFalse(blended.showOriginBadges)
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
}
