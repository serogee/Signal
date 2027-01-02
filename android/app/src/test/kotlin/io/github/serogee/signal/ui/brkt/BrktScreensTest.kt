package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import io.github.serogee.signal.data.BotRiskMode
import io.github.serogee.signal.data.Brkt3Gates
import io.github.serogee.signal.data.BrktAlert
import io.github.serogee.signal.data.BrktAlertType
import io.github.serogee.signal.data.BrktBacktestDelta
import io.github.serogee.signal.data.BrktBacktestPresetDelta
import io.github.serogee.signal.data.BrktBacktestTierDelta
import io.github.serogee.signal.data.BrktBacktestTrade
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktChaseState
import io.github.serogee.signal.data.BrktClosedTrade
import io.github.serogee.signal.data.BrktCoin
import io.github.serogee.signal.data.BrktConfidence
import io.github.serogee.signal.data.BrktConfidenceChecks
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktDailyStat
import io.github.serogee.signal.data.BrktDayBucket
import io.github.serogee.signal.data.BrktEnterNowMode
import io.github.serogee.signal.data.BrktHistory
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.BrktLevels
import io.github.serogee.signal.data.BrktLive
import io.github.serogee.signal.data.BrktOrderFormat
import io.github.serogee.signal.data.BrktPastSignal
import io.github.serogee.signal.data.BrktPreset
import io.github.serogee.signal.data.LiveFunding
import io.github.serogee.signal.data.BrktPeriod
import io.github.serogee.signal.data.BrktResults
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.BrktSweep
import io.github.serogee.signal.data.BrktTierBreakdown
import io.github.serogee.signal.data.BrktTierStat
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.PickedCoin
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Scan
import io.github.serogee.signal.data.ScannedCoin
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples.at
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.StrategyTitleBar
import io.github.serogee.signal.ui.Tab
import io.github.serogee.signal.ui.coins.CoinActions
import io.github.serogee.signal.ui.coins.PanelState
import io.github.serogee.signal.ui.coins.Place
import io.github.serogee.signal.ui.scan.forStrategy
import io.github.serogee.signal.ui.theme.Colors
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrktScreensTest : Screenshots() {
    private val now = at(2026, 12, 18, 9, 14)

    private val highConf = BrktConfidence(
        score = 4,
        tier = BrktConfidenceTier.HIGH,
        pct = 80,
        checks = BrktConfidenceChecks(isShort = true, decisiveBreak = true, slUncapped = true, highLiquidity = false, retailTrapped = true),
    )

    private val medConf = BrktConfidence(
        score = 3,
        tier = BrktConfidenceTier.MED,
        pct = 60,
        checks = BrktConfidenceChecks(isShort = true, decisiveBreak = false, slUncapped = true, highLiquidity = false, retailTrapped = true),
    )

    private val lowConf = BrktConfidence(
        score = 1,
        tier = BrktConfidenceTier.LOW,
        pct = 20,
        checks = BrktConfidenceChecks(isShort = false, decisiveBreak = false, slUncapped = true, highLiquidity = false, retailTrapped = false),
    )

    private val waitingConf = BrktConfidence(
        score = null,
        tier = null,
        pct = null,
        checks = BrktConfidenceChecks(isShort = null, decisiveBreak = null, slUncapped = false, highLiquidity = false, retailTrapped = null),
    )

    private val siren = BrktCoin(
        symbol = "SIRENUSDT",
        kind = Kind.VOLATILE,
        status = BrktStatus.WAITING,
        side = null,
        price = 0.01094,
        prevHigh = 0.02022,
        prevLow = 0.00925,
        atrSlPct = 0.145,
        slPct = 0.12,
        tpPct = 0.24,
        posUsd = 5.0,
        entry = 0.0,
        stopLoss = 0.0,
        takeProfit = 0.0,
        openedAt = null,
        decimals = 5,
        tick = 0.00001,
        chart = 1,
        riskUsd = 0.6,
        confidence = waitingConf,
        levels = BrktLevels(low30 = 0.00850, high30 = 0.02450, low90 = 0.00720, days = 90),
    )

    private val bulla = BrktCoin(
        symbol = "BULLAUSDT",
        kind = Kind.VOLATILE,
        status = BrktStatus.TRIGGERED,
        side = Side.SHORT,
        price = 0.02410,
        prevHigh = 0.02980,
        prevLow = 0.02450,
        atrSlPct = 0.084,
        slPct = 0.084,
        tpPct = 0.168,
        posUsd = 7.14,
        entry = 0.02420,
        stopLoss = 0.02623,
        takeProfit = 0.02013,
        openedAt = at(2026, 12, 18, 9, 0),
        decimals = 5,
        tick = 0.00001,
        chart = 1,
        riskUsd = 0.6,
        riskMult = 1.0,
        confidence = highConf,
        brkt3 = Brkt3Gates(
            oiChange12h = 0.042,
            oiPassed = true,
            takerBuyRatio = 0.39,
            takerPassed = true,
            vol50Passed = true,
            ruleCPassed = true,
        ),
        levels = BrktLevels(low30 = 0.02310, high30 = 0.03840, low90 = 0.02210, days = 90),
    )

    private val capFiltered = BrktCoin(
        symbol = "CAPUSDT",
        kind = Kind.WATCHED,
        status = BrktStatus.TRIGGERED,
        side = Side.LONG,
        price = 0.13620,
        prevHigh = 0.13500,
        prevLow = 0.07575,
        atrSlPct = 0.089,
        slPct = 0.089,
        tpPct = 0.178,
        posUsd = 6.74,
        entry = 0.13590,
        stopLoss = 0.12380,
        takeProfit = 0.16010,
        openedAt = at(2026, 12, 18, 9, 0),
        decimals = 5,
        tick = 0.00001,
        chart = 2,
        riskUsd = 0.6,
        riskMult = 1.0,
        confidence = lowConf,
        filtered = true,
    )

    private val ena = BrktCoin(
        symbol = "ENAUSDT",
        kind = Kind.VOLATILE,
        status = BrktStatus.IN_TRADE,
        side = Side.SHORT,
        price = 0.2730,
        prevHigh = 0.2980,
        prevLow = 0.2855,
        atrSlPct = 0.065,
        slPct = 0.065,
        tpPct = 0.130,
        posUsd = 9.23,
        entry = 0.2841,
        stopLoss = 0.3026,
        takeProfit = 0.2472,
        openedAt = at(2026, 12, 18, 4, 0),
        decimals = 4,
        tick = 0.0001,
        chart = 1,
        riskUsd = 0.6,
        riskMult = 1.0,
        confidence = medConf,
        levels = BrktLevels(low30 = 0.2680, high30 = 0.3650, low90 = null, days = 45),
    )

    private val live = BrktLive(
        checkedAt = now,
        enabled = true,
        alt14 = 0.082,
        btc7 = 0.061,
        btc30 = 0.183,
        btcRiseFilter = false,
        blockedBy = emptySet(),
        longsBlocked = false,
        shortsBlocked = false,
        openCount = 1,
        maxOpen = 0,
        coins = listOf(bulla, ena, siren, capFiltered),
        minConfidence = BrktConfidenceTier.MED,
        confidenceSizing = false,
    )

    private fun sampleCandles(base: Double, stepMs: Long = 3_600_000L): List<Candle> {
        val count = 36
        val start = now - count * stepMs
        return List(count) { i ->
            val drift = (count - i) * 0.00009
            val wave = if (i % 3 == 0) 0.00035 else -0.00025
            val open = base + drift + wave
            val close = if (i == count - 1) base else open - 0.00012
            val high = maxOf(open, close) + 0.00045
            val low = minOf(open, close) - 0.00042
            Candle(start + i * stepMs, open, high, low, close)
        }
    }

    private val sampleHistory = BrktHistory(
        since = now - 365 * 86_400_000L,
        breakEven = 0.342,
        signals = listOf(
            BrktPastSignal(Side.SHORT, 0.02420, 0.084, at(2026, 12, 18, 9, 0), null, null, null, 4, BrktConfidenceTier.HIGH, 0.02623, 0.02013, 0.168, highConf.checks),
            BrktPastSignal(Side.SHORT, 0.02815, 0.091, at(2026, 12, 15, 9, 0), true, at(2026, 12, 16, 18, 0), 1.98, 4, BrktConfidenceTier.HIGH, 0.03071, 0.02303, 0.182, highConf.checks),
            BrktPastSignal(Side.LONG, 0.02190, 0.075, at(2026, 12, 12, 10, 0), false, at(2026, 12, 12, 23, 0), -1.03, 1, BrktConfidenceTier.LOW, 0.02026, 0.02519, 0.150, lowConf.checks),
            BrktPastSignal(Side.SHORT, 0.03140, 0.102, at(2026, 11, 28, 9, 0), true, at(2026, 11, 30, 6, 0), 1.97, 3, BrktConfidenceTier.MED, 0.03460, 0.02499, 0.204, medConf.checks),
            BrktPastSignal(Side.LONG, 0.02650, 0.068, at(2026, 11, 14, 11, 0), false, at(2026, 11, 15, 3, 0), -1.02, 3, BrktConfidenceTier.MED, 0.02470, 0.03010, 0.136, medConf.checks),
        ),
    )

    private fun assertNoForbiddenPunctuation() {
        val texts = buildList {
            fun walk(node: androidx.compose.ui.semantics.SemanticsNode) {
                node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.forEach { add(it.text) }
                node.children.forEach(::walk)
            }
            compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().forEach(::walk)
        }
        for (text in texts) {
            assertFalse('\u00B7' in text, "Found middle dot in UI text: $text")
            assertFalse('\u2014' in text, "Found em dash in UI text: $text")
        }
    }

    @Test
    fun `brkt coins screen toggles TP SL and High Low views with immediate SL TP on active triggers`() {
        val events = mutableListOf<String>()
        var rowView by mutableStateOf(BrktRowView.TpSl)
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktCoinsScreen(
                        live = Read(live),
                        now = now,
                        watched = listOf("CAPUSDT"),
                        muted = emptySet(),
                        onTouch = {},
                        onOpen = { events += it.symbol },
                        onAdd = { events += "add" },
                        onScan = { events += "scan" },
                        view = rowView,
                        onView = { rowView = rowView.next },
                        onSwitchStrategy = { events += "switch" },
                    )
                }
                BottomBar(Tab.Coins) {}
            }
        }
        compare("brkt-coins")
        assertNoForbiddenPunctuation()
        compose.onNodeWithText("TP/SL").assertIsDisplayed()
        compose.onAllNodesWithText("24h Low to High / Open")[0].assertIsDisplayed()
        compose.onNodeWithText("High 4/5").assertIsDisplayed()
        compose.onNodeWithText("Med 3/5").assertIsDisplayed()
        compose.onNodeWithText("Low 1/5").assertIsDisplayed()
        compose.onNodeWithText("Filtered").assertIsDisplayed()
        // Active TRIGGERED BULLA switches straight to SL/TP and shows positive profit move in Track entry default.
        compose.onNodeWithText("0.02623 SL").assertIsDisplayed()
        compose.onNodeWithText("TP 0.02013").assertIsDisplayed()
        compose.onNodeWithText("+0.41%").assertIsDisplayed()
        compose.onNodeWithText("+3.91%").assertIsDisplayed()
        // Waiting SIREN keeps neutral 24h range bar and distance from closer Low.
        compose.onNodeWithText("0.00925 L").assertIsDisplayed()
        compose.onNodeWithText("H 0.02022").assertIsDisplayed()
        compose.onNodeWithText("18.3%").assertIsDisplayed()

        // Toggle top-right button to High/Low: active rows switch to 24h range bars and closest-level distance.
        compose.onNodeWithContentDescription("Show High/Low").performClick()
        compose.waitForIdle()
        assertEquals(BrktRowView.HighLow, rowView)
        compare("brkt-coins-high-low")
        assertNoForbiddenPunctuation()
        compose.onNodeWithText("High/Low").assertIsDisplayed()
        compose.onAllNodesWithText("24h Low to High")[0].assertIsDisplayed()
        compose.onNodeWithText("0.02450 L").assertIsDisplayed()
        compose.onNodeWithText("H 0.02980").assertIsDisplayed()

        // Toggle back to TP/SL and verify row interactions.
        compose.onNodeWithContentDescription("Show TP/SL").performClick()
        compose.waitForIdle()
        assertEquals(BrktRowView.TpSl, rowView)
        compose.onNodeWithContentDescription("Switch strategy, Brkt3").performClick()
        compose.onNodeWithText("BULLAUSDT.P").performClick()
        compose.onNodeWithText("Add coin").performClick()
        assertEquals(listOf("switch", "BULLAUSDT", "add"), events)
    }

    @Test
    fun `brkt entry move sign follows price vs entry while profit tracks trade side, and closest level ties prioritize high`() {
        // Winning SHORT (price below entry): negative move in Track price, positive profit in Track entry.
        val winShort = bulla.copy(side = Side.SHORT, entry = 0.01520, price = 0.01472)
        assertEquals(-0.0316, winShort.entryMove)
        assertEquals(0.0316, winShort.profit)
        assertEquals(0.0316, winShort.moveFor(OpenDirection.ENTRY))
        assertEquals(-0.0316, winShort.moveFor(OpenDirection.PRICE))
        // Losing SHORT (price above entry): positive move in Track price, negative profit in Track entry.
        val loseShort = bulla.copy(side = Side.SHORT, entry = 0.2510, price = 0.2564)
        assertEquals(0.0215, loseShort.entryMove)
        assertEquals(-0.0215, loseShort.profit)
        assertEquals(-0.0215, loseShort.moveFor(OpenDirection.ENTRY))
        assertEquals(0.0215, loseShort.moveFor(OpenDirection.PRICE))
        // Winning LONG (price above entry): positive in both modes.
        val winLong = bulla.copy(side = Side.LONG, entry = 0.0994, price = 0.1048)
        assertEquals(0.0543, winLong.entryMove)
        assertEquals(0.0543, winLong.profit)
        assertEquals(0.0543, winLong.moveFor(OpenDirection.ENTRY))
        assertEquals(0.0543, winLong.moveFor(OpenDirection.PRICE))
        // Losing LONG (price below entry): negative in both modes.
        val loseLong = bulla.copy(side = Side.LONG, entry = 0.1000, price = 0.0975)
        assertEquals(-0.025, loseLong.entryMove)
        assertEquals(-0.025, loseLong.profit)
        assertEquals(-0.025, loseLong.moveFor(OpenDirection.ENTRY))
        assertEquals(-0.025, loseLong.moveFor(OpenDirection.PRICE))

        // Closer to Low while inside range -> up arrow (price above Low).
        val nearLow = siren.copy(prevLow = 0.0556, prevHigh = 0.0684, price = 0.0568).closestLevel
        assertFalse(nearLow.toHigh)
        kotlin.test.assertTrue(nearLow.up)
        assertEquals(0.0216, nearLow.distance, 0.0005)

        // Exact midpoint tie -> prioritizes High, down arrow (price below High).
        val tied = siren.copy(prevLow = 0.1000, prevHigh = 0.1100, price = 0.1050).closestLevel
        kotlin.test.assertTrue(tied.toHigh)
        assertFalse(tied.up)
        assertEquals(0.0455, tied.distance, 0.0005)

        // Breakdown below Low -> down arrow from Low.
        val brokeLow = siren.copy(prevLow = 0.01540, prevHigh = 0.02022, price = 0.01472).closestLevel
        assertFalse(brokeLow.toHigh)
        assertFalse(brokeLow.up)

        // Range price bar carries breakout color only on active triggered breaks and stays muted when filtered.
        assertEquals(Colors.Red, brktRangeBarColor(bulla, beyondHigh = false, beyondLow = true))
        assertEquals(Colors.Text, brktRangeBarColor(bulla, beyondHigh = false, beyondLow = false))
        assertEquals(Colors.Green, brktRangeBarColor(bulla.copy(side = Side.LONG), beyondHigh = true, beyondLow = false))
        assertEquals(Colors.Muted, brktRangeBarColor(capFiltered, beyondHigh = true, beyondLow = false))
        assertEquals(Colors.Text, brktRangeBarColor(siren, beyondHigh = true, beyondLow = false))
        assertEquals(Colors.Text, brktRangeBarColor(ena, beyondHigh = false, beyondLow = true))
    }

    @Test
    fun `brkt Track price puts TP left on shorts and shows signed negative price moves`() {
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktCoinsScreen(
                        live = Read(live),
                        now = now,
                        watched = listOf("CAPUSDT"),
                        muted = emptySet(),
                        onTouch = {},
                        onOpen = {},
                        onAdd = {},
                        openDirection = OpenDirection.PRICE,
                        onSwitchStrategy = {},
                    )
                }
                BottomBar(Tab.Coins) {}
            }
        }
        compare("brkt-coins-track-price")
        assertNoForbiddenPunctuation()
        compose.onNodeWithText("0.02013 TP").assertIsDisplayed()
        compose.onNodeWithText("SL 0.02623").assertIsDisplayed()
        compose.onNodeWithText("0.2472 TP").assertIsDisplayed()
        compose.onNodeWithText("SL 0.3026").assertIsDisplayed()
        compose.onNodeWithText("−0.41%").assertIsDisplayed()
        compose.onNodeWithText("−3.91%").assertIsDisplayed()
    }

    @Test
    fun `brkt coins screen shows BTC 30d when rise filter is enabled`() {
        val capped = live.copy(btcRiseFilter = true, maxOpen = 3, blockedBy = setOf(MarketChange.Btc30), longsBlocked = true)
        show {
            BrktCoinsScreen(
                live = Read(capped),
                now = now,
                watched = listOf("CAPUSDT"),
                muted = emptySet(),
                onTouch = {},
                onOpen = {},
                onAdd = {},
                onSwitchStrategy = {},
            )
        }
        compose.onNodeWithText("BTC 30d").assertIsDisplayed()
        compose.onNodeWithText("TP/SL").assertIsDisplayed()
        compose.onNodeWithText("Shorts only").assertIsDisplayed()
    }

    @Test
    fun `brkt coin panel shows quiet single surface, copy toast, leverage animations, setup win rate, and filtered guard`() {
        lateinit var panel: PanelState
        var leverage by mutableIntStateOf(5)
        val liveTiers = BrktTierBreakdown(
            high = BrktTierStat(won = 23, trades = 54, r = 18.2, rPerTrade = 0.34),
            med = BrktTierStat(won = 22, trades = 56, r = 9.4, rPerTrade = 0.17),
            low = BrktTierStat(won = 9, trades = 31, r = -4.2, rPerTrade = -0.14),
        )
        val emptyPeriod = BrktPeriod(
            from = now - 30 * 86_400_000L,
            won = 0,
            trades = 0,
            r = 0.0,
            dollars = 0.0,
            risk = 0.60,
            avgStopPct = null,
            losingStreak = 0,
            deepestDrop = 0.0,
            curve = emptyList(),
            shorts = Count(0, 0),
            longs = Count(0, 0),
            volatile = Count(0, 0),
            spike = Count(0, 0),
            watched = Count(0, 0),
            recent = emptyList(),
            byTier = liveTiers,
        )
        val panelResults = BrktResults(
            atrMult = 3.0,
            rr = 2.0,
            breakEven = 0.34,
            backtest = 0.39,
            day = emptyPeriod,
            week = emptyPeriod,
            month = emptyPeriod,
            all = emptyPeriod,
            minConfidence = BrktConfidenceTier.MED,
            allByTier = liveTiers,
        )
        var view by mutableStateOf(
            BrktCoinView(
                coin = bulla,
                price = 0.02410,
                h1Candles = sampleCandles(0.02410),
                d1Candles = sampleCandles(0.02410, 86_400_000L),
                history = Read(sampleHistory),
                now = now,
                settings = BrktSettings(confidenceSizing = true),
                results = panelResults,
            ),
        )
        val copied = mutableListOf<String>()
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktCoinsScreen(Read(live), now, listOf("CAPUSDT"), emptySet(), {}, {}, {}, onSwitchStrategy = {})
                }
                BottomBar(Tab.Coins) {}
            }
            val actions = CoinActions({}, {}, { copied += it }, {}, {})
            BrktCoinPanel(
                panel = panel,
                view = view,
                muted = false,
                watched = false,
                leverage = leverage,
                onLeverage = { leverage = it },
                actions = actions,
                loadSnapshotCandles = { _, _, _ -> sampleCandles(0.02815) },
            )
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()
        compare("brkt-panel")
        assertNoForbiddenPunctuation()
        // Locked riskUsd ($0.60 at entry, 1x) does NOT jump to $0.90 when confidenceSizing is toggled later.
        compose.onNodeWithText("\u25B2 90d Low").assertIsDisplayed()
        compose.onNodeWithText("TP crosses 90d L (55% hist WR)").assertIsDisplayed()
        compose.onNodeWithText("+0.41% from entry, 14m ago").assertIsDisplayed()
        compose.onNodeWithText("Stop 8.4%").assertIsDisplayed()
        compose.onNodeWithText("Target 16.8%").assertIsDisplayed()
        compose.onAllNodesWithText("Short").fetchSemanticsNodes().let { kotlin.test.assertTrue(it.size >= 2) }
        compose.onNodeWithText("> 0.5 ATR").assertIsDisplayed()
        compose.onNodeWithText("SL < 12%").assertIsDisplayed()
        compose.onNodeWithText("Vol >= $100M").assertIsDisplayed()
        compose.onNodeWithText("L/S > 1").assertIsDisplayed()
        compose.onNodeWithText("OI 12h (>= -5%)").assertIsDisplayed()
        compose.onNodeWithText("+4.2%").assertIsDisplayed()
        compose.onNodeWithText("Taker (>= 52%)").assertIsDisplayed()
        compose.onNodeWithText("61% S").assertIsDisplayed()
        compose.onNodeWithText("Risk $0.60").assertIsDisplayed()
        compose.onNodeWithText("Liquidation 18%").assertIsDisplayed()

        // Copying keeps prices visible and raises the Style A floating toast above bottom buttons.
        compose.onNodeWithContentDescription("Copy entry, 0.02420").performClick()
        compose.onNodeWithText("0.02420").assertIsDisplayed()
        compose.onNodeWithText("Copied Entry 0.02420").assertIsDisplayed()
        compare("brkt-panel-toast")
        compose.onNodeWithContentDescription("Copy put in (margin), $1.43").performClick()
        compose.onNodeWithText("Copied Margin $1.43").assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy order size, $7.14").performClick()
        compose.onNodeWithText("Copied Order size $7.14").assertIsDisplayed()
        assertEquals(listOf("0.02420", "1.43", "7.14"), copied)
        compose.mainClock.advanceTimeBy(2_000L)
        compose.waitForIdle()

        // Stepping leverage to 10x drops approx liquidation to 9%, turning danger state red.
        compose.onNodeWithContentDescription("Raise leverage").performClick()
        compose.onNodeWithContentDescription("Raise leverage").performClick()
        compose.waitForIdle()
        assertEquals(10, leverage)
        compose.onNodeWithText("Liquidation 9%").assertIsDisplayed()

        // Toggle Enter now within the 60-minute window.
        compose.onNodeWithContentDescription("Enter now").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Copy entry now, 0.02410").assertIsDisplayed()
        compare("brkt-panel-enter-now")

        // Past 60 minutes locks Enter now.
        compose.runOnIdle { view = view.copy(now = now + 65 * 60_000L) }
        compose.onNodeWithContentDescription("Enter now, locked").assertIsNotEnabled()

        // Expand into full screen and verify 1d toggle + Setup win rate (Live | Backtest) + per-coin signals.
        compose.runOnIdle {
            view = view.copy(now = now)
            leverage = 5
            panel.go(Place.FULL)
        }
        compose.waitForIdle()
        compare("brkt-full")
        compose.onNodeWithText("1d").performClick()
        compose.onNodeWithText("1h").performClick()
        compose.onRoot().performTouchInput { swipe(Offset(195f, 700f) * density, Offset(195f, 100f) * density, 400) }
        compose.waitForIdle()
        // All active tiers have >= 20 live trades so Live mode is selected by default.
        compose.onNodeWithText("Setup win rate").assertIsDisplayed()
        compose.onNodeWithText("BE 34%").assertIsDisplayed()
        compose.onNodeWithText("43%").assertIsDisplayed()
        compose.onNodeWithText("23 of 54").assertIsDisplayed()
        compose.onNodeWithText("Past signals on BULLA").assertIsDisplayed()
        compose.onNodeWithText("December 2026").assertIsDisplayed()
        compose.onNodeWithText("November 2026").assertIsDisplayed()
        compose.onNodeWithText("0.02815", substring = true).assertIsDisplayed()
        compose.onNodeWithText("+1.98R", substring = true).assertIsDisplayed()
        compose.onNodeWithText("1d 9h", substring = true).assertIsDisplayed()
        // Tap Backtest to flip Setup win rate to 5y verified figures.
        compose.onNodeWithContentDescription("Backtest").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("44%").let { nodes ->
            assertEquals(2, nodes.fetchSemanticsNodes().size)
            nodes[0].assertIsDisplayed()
        }
        compose.onNodeWithText("402 trades").assertIsDisplayed()
        compare("brkt-full-history")
        assertNoForbiddenPunctuation()

        // Tapping a closed past signal opens its trade snapshot bottom sheet; closing returns cleanly.
        compose.onNodeWithText("0.02815", substring = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("BULLAUSDT trade snapshot chart").assertIsDisplayed()
        compose.onNodeWithText("Take profit").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Close snapshot").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()

        // Filtered LOW trigger hides Enter now and live order boxes while displaying the 4-pill check strip.
        compose.runOnIdle {
            panel.go(Place.PREVIEW)
            view = view.copy(coin = capFiltered, price = capFiltered.price)
        }
        compose.waitForIdle()
        compose.onNodeWithText("Shadow logged, 14m ago").assertIsDisplayed()
        compose.onAllNodesWithText("Enter now").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        compose.onAllNodesWithText("Stop 8.9%").fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }

    @Test
    fun `brkt results screen shows Live Curve Bars Heatmap with tap filter and All tab`() {
        val hour = 3_600_000L
        val trades = listOf(
            BrktClosedTrade(
                symbol = "BULLAUSDT",
                side = Side.SHORT,
                won = true,
                r = 1.98,
                slPct = 0.084,
                time = at(2026, 12, 18, 8, 0),
                confidenceScore = 4,
                confidenceTier = BrktConfidenceTier.HIGH,
                openedAt = at(2026, 12, 18, 8, 0) - 27 * hour,
                entry = 0.02420,
                stopLoss = 0.02623,
                takeProfit = 0.02013,
                tpPct = 0.168,
                priceR = 1.99,
                fundingR = -0.01,
                decimals = 5,
                checks = highConf.checks,
            ),
            BrktClosedTrade(
                symbol = "SIRENUSDT",
                side = Side.LONG,
                won = false,
                r = -1.03,
                slPct = 0.120,
                time = at(2026, 12, 17, 15, 0),
                confidenceScore = 3,
                confidenceTier = BrktConfidenceTier.MED,
                openedAt = at(2026, 12, 17, 15, 0) - 14 * hour,
                entry = 0.01600,
                stopLoss = 0.01408,
                takeProfit = 0.01984,
                tpPct = 0.24,
                priceR = -1.02,
                fundingR = -0.01,
                decimals = 5,
                checks = medConf.checks,
            ),
            BrktClosedTrade(
                symbol = "PIPPINUSDT",
                side = Side.SHORT,
                won = true,
                r = 1.96,
                slPct = 0.072,
                time = at(2026, 12, 16, 21, 0),
                confidenceScore = 4,
                confidenceTier = BrktConfidenceTier.HIGH,
                openedAt = at(2026, 12, 16, 21, 0) - 18 * hour,
                entry = 0.03100,
                stopLoss = 0.03323,
                takeProfit = 0.02654,
                tpPct = 0.144,
                priceR = 1.99,
                fundingR = -0.03,
                decimals = 5,
                checks = highConf.checks,
            ),
            BrktClosedTrade(
                symbol = "ENAUSDT",
                side = Side.SHORT,
                won = false,
                r = -1.02,
                slPct = 0.065,
                time = at(2026, 12, 15, 11, 0),
                confidenceScore = 3,
                confidenceTier = BrktConfidenceTier.MED,
                openedAt = at(2026, 12, 15, 11, 0) - 9 * hour,
                entry = 0.2841,
                stopLoss = 0.3026,
                takeProfit = 0.2472,
                tpPct = 0.13,
                priceR = -1.02,
                fundingR = 0.0,
                decimals = 4,
                checks = medConf.checks,
            ),
        )
        val monthDaily = listOf(
            BrktDailyStat("2026-12-02", -1.02, 0, 1),
            BrktDailyStat("2026-12-04", 1.95, 1, 0),
            BrktDailyStat("2026-12-06", -1.02, 0, 1),
            BrktDailyStat("2026-12-08", 1.99, 1, 0),
            BrktDailyStat("2026-12-10", -1.01, 0, 1),
            BrktDailyStat("2026-12-12", 2.01, 1, 0),
            BrktDailyStat("2026-12-15", -1.02, 0, 1),
            BrktDailyStat("2026-12-16", 1.96, 1, 0),
            BrktDailyStat("2026-12-17", -1.03, 0, 1),
            BrktDailyStat("2026-12-18", 1.98, 1, 0),
        )
        val allDaily = listOf(
            BrktDailyStat("2026-09-18", 1.94, 1, 0),
            BrktDailyStat("2026-09-25", 1.98, 1, 0),
            BrktDailyStat("2026-10-14", -1.01, 0, 1),
            BrktDailyStat("2026-10-21", -1.02, 0, 1),
            BrktDailyStat("2026-11-05", 1.95, 1, 0),
            BrktDailyStat("2026-11-20", 1.96, 1, 0),
        ) + monthDaily
        val tiers = BrktTierBreakdown(
            high = BrktTierStat(won = 38, trades = 88, r = 29.4, rPerTrade = 0.33),
            med = BrktTierStat(won = 34, trades = 87, r = 13.8, rPerTrade = 0.16),
            low = BrktTierStat(won = 14, trades = 49, r = -6.9, rPerTrade = -0.14),
        )
        val monthPeriod = BrktPeriod(
            from = at(2026, 11, 18, 9, 0),
            won = 9,
            trades = 22,
            r = 8.5,
            dollars = 5.10,
            risk = 0.60,
            avgStopPct = 0.084,
            losingStreak = 3,
            deepestDrop = -3.1,
            curve = listOf(-1.0f, -2.0f, 0.0f, -1.0f, 1.0f, 3.0f, 2.0f, 4.0f, 3.0f, 6.5f, 8.5f),
            shorts = Count(7, 15),
            longs = Count(2, 7),
            volatile = Count(9, 22),
            spike = Count(0, 0),
            watched = Count(2, 5),
            recent = trades,
            byTier = tiers,
            daily = monthDaily,
        )
        val allPeriod = monthPeriod.copy(
            from = at(2026, 5, 18, 9, 0),
            won = 72,
            trades = 175,
            r = 38.1,
            dollars = 22.86,
            avgStopPct = 0.094,
            losingStreak = 7,
            deepestDrop = -11.4,
            curve = listOf(-2.0f, 1.5f, 6.0f, 3.2f, 11.8f, 9.0f, 18.4f, 15.1f, 24.6f, 29.5f, 38.1f),
            shorts = Count(45, 102),
            longs = Count(27, 73),
            volatile = Count(72, 175),
            daily = allDaily,
        )
        val emptyDay = monthPeriod.copy(
            won = 0,
            trades = 0,
            r = 0.0,
            dollars = 0.0,
            curve = emptyList(),
            recent = emptyList(),
            daily = emptyList(),
        )
        val results = BrktResults(
            atrMult = 3.0,
            rr = 2.0,
            breakEven = 0.34,
            backtest = 0.39,
            day = emptyDay,
            week = monthPeriod.copy(won = 4, trades = 9, r = 2.8, dollars = 1.68, recent = trades),
            month = monthPeriod,
            all = allPeriod,
            minConfidence = BrktConfidenceTier.MED,
            allByTier = tiers,
        )
        var liveSettings by mutableStateOf(BrktSettings())
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktResultsScreen(
                        results = Read(results),
                        now = now,
                        settings = liveSettings,
                        onSwitchStrategy = {},
                        loadSnapshotCandles = { _, _, _ -> sampleCandles(0.02420) },
                    )
                }
                BottomBar(Tab.Results) {}
            }
        }
        compare("brkt-results")
        assertNoForbiddenPunctuation()
        compose.onNodeWithText("1h, 3x ATR / 2R (Med+)").assertIsDisplayed()
        compose.onNodeWithText("3+0, 3L+3S").assertIsDisplayed()
        liveSettings = BrktSettings(maxOpen = 5, maxPerSide = 0)
        compose.waitForIdle()
        compose.onNodeWithText("3+0, Cap 5").assertIsDisplayed()
        liveSettings = BrktSettings()
        compose.waitForIdle()
        compose.onNodeWithText("Settling").assertIsDisplayed()
        compose.onNodeWithText("Still crosses 34%").assertIsDisplayed()
        compose.onNodeWithText("Performance").assertIsDisplayed()
        compose.onNodeWithText("Avg R / trade").assertIsDisplayed()
        compose.onNodeWithText("Sharpe").assertIsDisplayed()
        compose.onNodeWithText("CAGR 1%").assertIsDisplayed()
        compose.onNodeWithText("Calmar").assertIsDisplayed()
        compose.onNodeWithText("Backtest 39%").assertIsDisplayed()
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Day WR").assertIsDisplayed()
        compose.onNodeWithText("Last lose streak").assertIsDisplayed()
        compose.onNodeWithText("Max lose streak").assertIsDisplayed()
        compose.onNodeWithText("Max losing days").assertIsDisplayed()
        compose.onNodeWithText("Deepest drop").assertIsDisplayed()
        compose.onNodeWithText("Max underwater").assertIsDisplayed()
        compose.onNodeWithText("Avg underwater").assertIsDisplayed()
        compose.onNodeWithContentDescription("Less stats").performClick()
        compose.waitForIdle()
        // Forward Health is strictly Backtest-only and never rendered on Live Results.
        assertEquals(0, compose.onAllNodesWithText("Forward health").fetchSemanticsNodes().size)

        // Expand is allowed on Curve too and switches cleanly inside expanded mode.
        compose.onNodeWithContentDescription("Expand visuals").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Live Curve").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close expanded view").performClick()
        compose.waitForIdle()

        // All tab (72 of 175 = 41%, Wilson 95% 34% to 49%) confirms above 34% and shows Green months inside More stats.
        compose.onNodeWithText("All").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Above 34%").assertIsDisplayed()
        compose.onNodeWithText("True range (95%) 34% to 49%").assertIsDisplayed()
        compare("brkt-results-all")
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Green months").assertIsDisplayed()
        compose.onNodeWithText("3 / 4").assertIsDisplayed()
        compose.onNodeWithContentDescription("Less stats").performClick()
        compose.waitForIdle()
        assertNoForbiddenPunctuation()

        // Switch Live Performance card to Heatmap (Sunday-start Day + Wk, latest week on top) and test tap-to-filter closed trades.
        compose.onNodeWithContentDescription("Heatmap").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Latest week on top + Wk").assertIsDisplayed()
        compose.onNodeWithText("Wk").assertIsDisplayed()
        compare("brkt-results-live-heatmap")
        assertNoForbiddenPunctuation()

        // Expand Live Heatmap full-screen, inspect matching closed trade, and tap it to open Trade Snapshot Sheet.
        compose.onNodeWithContentDescription("Expand visuals").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Live Heatmap").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("2026-12-18").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("BULLAUSDT.P").let { it[it.fetchSemanticsNodes().lastIndex] }.assertIsDisplayed()
        compose.onAllNodesWithText("1d 3h").let { it[it.fetchSemanticsNodes().lastIndex] }.assertIsDisplayed()
        compose.onAllNodesWithText("BULLAUSDT.P").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("BULLAUSDT trade snapshot chart").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Close snapshot").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Clear filter").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close expanded view").performClick()
        compose.waitForIdle()

        // Tap Dec 18 tile inline to filter closed trades to 1, scroll outer page slightly above heatmap so 280dp readout is visible, then clear.
        compose.onNodeWithContentDescription("2026-12-18").performClick()
        compose.waitForIdle()
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, bottom * 0.42f), Offset(centerX, bottom * 0.20f), durationMillis = 300)
        }
        compose.waitForIdle()
        compose.onNodeWithText("2026-12-18").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear filter").performClick()
        compose.waitForIdle()

        // Switch Live Heatmap to Quarterly Month view (Q4 down to Q1, newest first).
        compose.onNodeWithContentDescription("Month").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Q4 to Q1, newest first").assertIsDisplayed()
        compose.onNodeWithText("Q4").assertIsDisplayed()

        // Switch Live Performance card to Bars and verify zoom controls.
        compose.onNodeWithContentDescription("Bars").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("100%").assertIsDisplayed()

        // Scroll back to top so span tabs are visible again.
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, bottom * 0.22f), Offset(centerX, bottom * 0.52f), durationMillis = 300)
        }
        compose.waitForIdle()

        // Week tab (9 trades < 20) adapts KPI tiles to short-span metrics (Avg R / trade, Avg hold, Green days).
        compose.onNodeWithText("Week").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Too few").assertIsDisplayed()
        compose.onNodeWithText("Avg R / trade").assertIsDisplayed()
        compose.onNodeWithText("Avg hold").assertIsDisplayed()

        // Switching to Day (0 active trades) shows top empty banner, full layout, and keeps 365d By confidence reachable.
        compose.onAllNodesWithText("Day")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("No active trades yet").assertIsDisplayed()
        compose.onNodeWithText("View 5y Backtest").assertIsDisplayed()
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, bottom * 0.78f), Offset(centerX, bottom * 0.18f), durationMillis = 600)
        }
        compose.waitForIdle()
        compose.onNodeWithText("By confidence").assertIsDisplayed()
    }

    @Test
    fun `brkt empty results screen offers one-tap switch into offline 5y Backtest visuals`() {
        val emptyPeriod = BrktPeriod(
            from = at(2026, 11, 18, 9, 0),
            won = 0,
            trades = 0,
            r = 0.0,
            dollars = 0.0,
            risk = 0.60,
            avgStopPct = null,
            losingStreak = 0,
            deepestDrop = 0.0,
            curve = emptyList(),
            shorts = Count(0, 0),
            longs = Count(0, 0),
            volatile = Count(0, 0),
            spike = Count(0, 0),
            watched = Count(0, 0),
            recent = emptyList(),
        )
        val emptyResults = BrktResults(
            atrMult = 3.0,
            rr = 2.0,
            breakEven = 0.34,
            backtest = 0.39,
            day = emptyPeriod,
            week = emptyPeriod,
            month = emptyPeriod,
            all = emptyPeriod,
            minConfidence = BrktConfidenceTier.MED,
            allByTier = BrktTierBreakdown(),
        )
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktResultsScreen(Read(emptyResults), now, onSwitchStrategy = {})
                }
                BottomBar(Tab.Results) {}
            }
        }
        compare("brkt-results-empty")
        assertNoForbiddenPunctuation()
        compose.onNodeWithText("No trades yet").assertIsDisplayed()
        compose.onNodeWithContentDescription("View 5y Backtest").performClick()
        compose.waitForIdle()
        // Unified Backtest screen: R1-C header (All, YTD, Range, floating Tier dropdown) + Wilson bar + Month Heatmap.
        compose.onNodeWithContentDescription("Range All").assertIsDisplayed()
        compose.onNodeWithContentDescription("Range YTD").assertIsDisplayed()
        compose.onNodeWithContentDescription("Custom date range").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tier filter, Med+").assertIsDisplayed()
        compose.onNodeWithText("Forward health").assertIsDisplayed()
        compose.onNodeWithText("Dot: actual, Band: 95% expected").assertIsDisplayed()
        // Auto-defaults to Last 100 on Day 1 (< 30 forward trades); user can switch to Since cutoff and back.
        compose.onNodeWithContentDescription("Since cutoff").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Too early").assertIsDisplayed()
        compose.onNodeWithContentDescription("Last 100").performClick()
        compose.waitForIdle()
        compare("brkt-results-backtest-month")
        assertNoForbiddenPunctuation()

        // Expand More stats to verify Green months / Green years across tiers and YTD.
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Green months").assertIsDisplayed()
        compose.onNodeWithText("46 / 60").assertIsDisplayed()
        compose.onNodeWithText("5 / 5").assertIsDisplayed()

        // Switch Backtest tier via floating dropdown (Current badge marks configured Med+ tier).
        compose.onNodeWithContentDescription("Tier filter, Med+").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Current").assertIsDisplayed()
        compose.onNodeWithContentDescription("Low+").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("45 / 60").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tier filter, Low+").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("High").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("43 / 60").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tier filter, High").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Med+").performClick()
        compose.waitForIdle()

        // Quick YTD chip slices Backtest dynamically to 2026 (12 months, 1 year), then back to All.
        compose.onNodeWithContentDescription("Range YTD").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1 / 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("Range All").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Less stats").performClick()
        compose.waitForIdle()

        // Scroll past Forward Health (slow drag, no fling) so BrktPerformanceCard fills the viewport cleanly.
        compose.onRoot().performTouchInput {
            swipe(
                start = Offset(centerX, bottom * 0.78f),
                end = Offset(centerX, bottom * 0.20f),
                durationMillis = 800,
            )
        }
        compose.waitForIdle()

        // Switch Backtest Heatmap to lazy all-year Sunday-start Day Calendar (no separate Day year picker).
        compose.onNodeWithContentDescription("Day").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Wk").assertIsDisplayed()
        compose.onNodeWithText("Dec 2026").assertIsDisplayed()
        compare("brkt-results-backtest-day")
        assertNoForbiddenPunctuation()

        // Expand Backtest Day Heatmap full-screen, switch to Curve inside Expanded, and collapse cleanly.
        compose.onNodeWithContentDescription("Expand visuals").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Brkt3 Heatmap").assertIsDisplayed()
        compare("brkt-results-backtest-expanded")
        assertNoForbiddenPunctuation()
        compose.onAllNodesWithContentDescription("Curve").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Brkt3 Curve").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Heatmap").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close expanded view").performClick()
        compose.waitForIdle()

        // Switch Backtest to dense zoomable R Bars and verify zoom step.
        compose.onNodeWithContentDescription("Bars").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Month").performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("Reset zoom") and hasText("100%")).assertIsDisplayed()
        compare("brkt-results-backtest-bars")
        compose.onNodeWithContentDescription("Zoom in").performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("Reset zoom") and hasText("150%")).assertIsDisplayed()
        compose.onNodeWithContentDescription("Reset zoom").performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("Reset zoom") and hasText("100%")).assertIsDisplayed()
        assertNoForbiddenPunctuation()
    }

    @Test
    fun `brkt R bars chart supports 1-finger scroll, scrolled bar tap, and 2-finger pinch zoom`() {
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktResultsScreen(
                        results = null,
                        now = now,
                        onSwitchStrategy = {},
                        initialBacktest = true,
                    )
                }
                BottomBar(Tab.Results) {}
            }
        }
        compose.onRoot().performTouchInput {
            swipe(
                start = Offset(centerX, bottom * 0.78f),
                end = Offset(centerX, bottom * 0.20f),
                durationMillis = 800,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Bars").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Tap any bar to filter closed trades").assertIsDisplayed()
        compose.onNode(hasContentDescription("Reset zoom") and hasText("100%")).assertIsDisplayed()

        // 1-finger swipe right scrolls toward older years instead of being swallowed by pinch zoom.
        compose.onNodeWithContentDescription("R bars chart").performTouchInput {
            swipeRight()
            swipeRight()
        }
        compose.waitForIdle()
        // Tapping a visible older bar populates the readout and exposes the X clear button.
        compose.onNodeWithContentDescription("R bars chart").performTouchInput {
            click(center)
        }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Tap any bar to filter closed trades").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("Clear filter").assertIsDisplayed()

        // 2-finger pinch out zooms in smoothly above 100%.
        compose.onNodeWithContentDescription("R bars chart").performTouchInput {
            pinch(
                start0 = Offset(centerX - 30f, centerY),
                end0 = Offset(centerX - 110f, centerY),
                start1 = Offset(centerX + 30f, centerY),
                end1 = Offset(centerX + 110f, centerY),
            )
        }
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(hasContentDescription("Reset zoom") and hasText("100%")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `brkt live day calendar keeps buckets ahead of device clock across midnight`() {
        val futureDay = BrktDailyStat("2026-12-19", 1.97, 1, 0)
        val trade = BrktClosedTrade("BULLAUSDT", Side.SHORT, true, 1.97, 0.084, at(2026, 12, 19, 0, 5), 3, BrktConfidenceTier.HIGH)
        val period = BrktPeriod(
            from = at(2026, 12, 18, 0, 0),
            won = 1,
            trades = 1,
            r = 1.97,
            dollars = 1.18,
            risk = 0.60,
            avgStopPct = 0.084,
            losingStreak = 0,
            deepestDrop = 0.0,
            curve = listOf(1.97f),
            shorts = Count(1, 1),
            longs = Count(0, 0),
            volatile = Count(1, 1),
            spike = Count(0, 0),
            watched = Count(0, 0),
            recent = listOf(trade),
            daily = listOf(futureDay),
        )
        val skewedResults = BrktResults(
            atrMult = 3.0,
            rr = 2.0,
            breakEven = 0.34,
            backtest = 0.39,
            day = period,
            week = period,
            month = period,
            all = period,
            minConfidence = BrktConfidenceTier.MED,
            allByTier = BrktTierBreakdown(high = BrktTierStat(1, 1, 1.97, 1.97)),
        )
        show {
            BrktResultsScreen(Read(skewedResults), now = at(2026, 12, 18, 23, 59), start = BrktSpan.All, onSwitchStrategy = {})
        }
        compose.onNodeWithContentDescription("Heatmap").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("2026-12-19").assertIsDisplayed()
    }

    @Test
    fun `brkt alerts screen shows tier badges, min label, and shadow-logged filtered rows`() {
        val alerts = listOf(
            BrktAlert(
                id = "1",
                number = 4,
                type = BrktAlertType.ENTRY,
                time = at(2026, 12, 18, 9, 0),
                expiresAt = now + 3_600_000L,
                keepUntil = now + 86_400_000L,
                symbol = "BULLAUSDT",
                side = Side.SHORT,
                entry = 0.02420,
                stopLoss = 0.02623,
                takeProfit = 0.02013,
                slPct = 0.084,
                tpPct = 0.168,
                sizeUsd = 7.14,
                r = null,
                dollars = null,
                won = null,
                text = null,
                decimals = 5,
                riskUsd = 0.6,
                confidenceScore = 4,
                confidenceTier = BrktConfidenceTier.HIGH,
                levelSweep = BrktSweep.LOW_90D,
                filtered = false,
                scoreMax = 5,
            ),
            BrktAlert(
                id = "2",
                number = 3,
                type = BrktAlertType.ENTRY,
                time = at(2026, 12, 18, 9, 0),
                expiresAt = now + 3_600_000L,
                keepUntil = now + 86_400_000L,
                symbol = "CAPUSDT",
                side = Side.LONG,
                entry = 0.13590,
                stopLoss = 0.12380,
                takeProfit = 0.16010,
                slPct = 0.089,
                tpPct = 0.178,
                sizeUsd = 6.74,
                r = null,
                dollars = null,
                won = null,
                text = null,
                decimals = 5,
                riskUsd = 0.6,
                confidenceScore = 1,
                confidenceTier = BrktConfidenceTier.LOW,
                filtered = true,
                scoreMax = 5,
            ),
            BrktAlert(
                id = "3",
                number = 2,
                type = BrktAlertType.CLOSED,
                time = at(2026, 12, 18, 8, 12),
                expiresAt = now,
                keepUntil = now + 86_400_000L,
                symbol = "PIPPINUSDT",
                side = Side.SHORT,
                entry = null,
                stopLoss = null,
                takeProfit = null,
                slPct = 0.072,
                tpPct = null,
                sizeUsd = null,
                r = 1.98,
                dollars = 1.19,
                won = true,
                text = "Target hit",
                decimals = 4,
                confidenceScore = 3,
                confidenceTier = BrktConfidenceTier.MED,
                scoreMax = 5,
            ),
            BrktAlert(
                id = "4",
                number = 1,
                type = BrktAlertType.NEW_LIST,
                time = at(2026, 12, 17, 8, 0),
                expiresAt = now,
                keepUntil = now + 86_400_000L,
                symbol = null,
                side = null,
                entry = null,
                stopLoss = null,
                takeProfit = null,
                slPct = null,
                tpPct = null,
                sizeUsd = null,
                r = null,
                dollars = null,
                won = null,
                text = "3 coins",
                decimals = 0,
            ),
        )
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktAlertsScreen(alerts, now, minConfidence = BrktConfidenceTier.MED, onSwitchStrategy = {})
                }
                BottomBar(Tab.Alerts) {}
            }
        }
        compare("brkt-alerts")
        assertNoForbiddenPunctuation()
        compose.onNodeWithText("Min: Med+").assertIsDisplayed()
        compose.onNodeWithText("High 4/5").assertIsDisplayed()
        compose.onNodeWithText("Low 1/5").assertIsDisplayed()
        compose.onNodeWithText("Shadow logged (filtered)").assertIsDisplayed()
        compose.onNodeWithText("Breakout entry, SL 8.4%, $7.14, 90d Low").assertIsDisplayed()
        compose.onNodeWithText("+1.98R").assertIsDisplayed()
    }

    @Test
    fun `brkt level hints show lower 30d caution, young coin notice, and hide when toggles off`() {
        val low30Coin = bulla.copy(
            symbol = "INITUSDT",
            side = Side.LONG,
            price = 0.2952,
            entry = 0.2930,
            stopLoss = 0.2666,
            takeProfit = 0.3458,
            decimals = 4,
            tick = 0.0001,
            levels = BrktLevels(low30 = 0.2210, high30 = 0.5030, low90 = 0.1940, days = 120),
        )
        val youngCoin = bulla.copy(
            symbol = "FRESHUSDT",
            levels = BrktLevels(low30 = null, high30 = null, low90 = null, days = 15),
        )
        lateinit var panel: PanelState
        var view by mutableStateOf(
            BrktCoinView(
                coin = low30Coin,
                price = low30Coin.price,
                h1Candles = sampleCandles(low30Coin.price),
                d1Candles = sampleCandles(low30Coin.price, 86_400_000L),
                history = Read(sampleHistory),
                now = now,
                levelHints = BrktLevelHints(showSweep = true, showLower30d = true),
            ),
        )
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            BrktCoinPanel(panel, view, muted = false, watched = false, leverage = 5, onLeverage = {}, actions = CoinActions({}, {}, {}, {}, {}))
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()
        compose.onNodeWithText("\u25BC Low 30d").assertIsDisplayed()
        compose.onNodeWithText("26% of 30d range (27% hist WR)").assertIsDisplayed()
        assertNoForbiddenPunctuation()

        // Young coin (< 30d listed) shows history notice and dashes with no header chip.
        compose.runOnIdle { view = view.copy(coin = youngCoin, price = youngCoin.price) }
        compose.waitForIdle()
        compose.onNodeWithText("Needs 30d history (15d listed)").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("\u25B2 90d Low").fetchSemanticsNodes().size)

        // Both toggles OFF hides the Level Strip completely.
        compose.runOnIdle { view = view.copy(coin = bulla, price = bulla.price, levelHints = BrktLevelHints(false, false)) }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("30d / 90d levels").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("\u25B2 90d Low").fetchSemanticsNodes().size)
    }

    @Test
    fun `strategy flip toggle switches V5 and Brkt directly and greys out inactive name`() {
        var current by mutableStateOf(Strategy.BRKT)
        var brktActive by mutableStateOf(false)
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktCoinsScreen(
                        live = Read(live),
                        now = now,
                        watched = listOf("CAPUSDT"),
                        muted = emptySet(),
                        onTouch = {},
                        onOpen = {},
                        onAdd = {},
                        strategyActive = brktActive,
                        onSwitchStrategy = { current = current.other },
                    )
                }
                StrategyTitleBar(
                    title = "Results",
                    strategy = current,
                    active = if (current == Strategy.BRKT) brktActive else true,
                    onSwitch = { current = current.other },
                )
            }
        }
        compare("brkt-coins-inactive")
        assertNoForbiddenPunctuation()
        compose.onAllNodesWithText("Brkt3")[0].assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Switch strategy, Brkt3")[1].performClick()
        compose.waitForIdle()
        assertEquals(Strategy.V5, current)
        compose.onNodeWithContentDescription("Switch strategy, V5").performClick()
        compose.waitForIdle()
        assertEquals(Strategy.BRKT, current)
        brktActive = true
        compose.waitForIdle()
    }

    @Test
    fun `scan picks independent daily lists for V5 and Brkt`() {
        val pool = listOf(
            ScannedCoin("BULLAUSDT", 60e6, 1.4, 0.21, 0.38),
            ScannedCoin("SIRENUSDT", 55e6, 1.2, -0.14, 0.34),
            ScannedCoin("PIPPINUSDT", 47e6, 1.1, -0.11, 0.31),
            ScannedCoin("KAIAUSDT", 214e6, 4.2, 0.031, 0.12),
            ScannedCoin("MYXUSDT", 88e6, 3.4, -0.052, 0.14),
        )
        val scan = Scan(now, 500, emptyList(), pool, pool.map { it.symbol })
        val v5Scan = scan.forStrategy(Strategy.V5, Settings(), BrktSettings())
        val brktScan = scan.forStrategy(Strategy.BRKT, Settings(), BrktSettings())
        assertEquals(
            listOf(
                PickedCoin("BULLAUSDT", Kind.VOLATILE),
                PickedCoin("SIRENUSDT", Kind.VOLATILE),
                PickedCoin("KAIAUSDT", Kind.SPIKE),
                PickedCoin("MYXUSDT", Kind.SPIKE),
            ),
            v5Scan.picked,
        )
        assertEquals(
            listOf(
                PickedCoin("BULLAUSDT", Kind.VOLATILE),
                PickedCoin("SIRENUSDT", Kind.VOLATILE),
                PickedCoin("PIPPINUSDT", Kind.VOLATILE),
            ),
            brktScan.picked,
        )
    }

    @Test
    fun `brkt backtest results and coin panel adapt to active Stop Target preset`() {
        var brktSettings by mutableStateOf(BrktSettings(atrMult = 3.0, rr = 1.75))
        show {
            BrktResultsScreen(
                results = null,
                now = now,
                settings = brktSettings,
                onSwitchStrategy = {},
                initialBacktest = true,
            )
        }
        compose.onNodeWithText("Binance 2022 to 2026, 3+0, 3L+3S, 3x / 1.75R").assertIsDisplayed()
        compose.onNodeWithText("Above 37%").assertIsDisplayed()
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("47 / 60").assertIsDisplayed()
        assertNoForbiddenPunctuation()

        brktSettings = BrktSettings(atrMult = 3.5, rr = 1.5)
        compose.waitForIdle()
        compose.onNodeWithText("Binance 2022 to 2026, 3+0, 3L+3S, 3.5x / 1.5R").assertIsDisplayed()
        compose.onNodeWithText("Above 41%").assertIsDisplayed()
        compose.onNodeWithText("48 / 60").assertIsDisplayed()
        assertNoForbiddenPunctuation()

        brktSettings = BrktSettings(atrMult = 3.0, rr = 2.0, maxOpen = 5, maxPerSide = 0)
        compose.waitForIdle()
        compose.onNodeWithText("Binance 2022 to 2026, 3+0, Cap 5, 3x / 2R").assertIsDisplayed()
        compose.onNodeWithText("+304.5R").assertIsDisplayed()
        assertNoForbiddenPunctuation()
    }

    @Test
    fun `brkt backtest results display synced server delta date and merged totals`() {
        val delta = io.github.serogee.signal.data.BrktBacktestDelta(
            throughDate = java.time.LocalDate.of(2026, 12, 25),
            updatedAt = now,
            presets = mapOf(
                io.github.serogee.signal.data.BrktPreset.ATR3_RR2 to io.github.serogee.signal.data.BrktBacktestPresetDelta(
                    low = io.github.serogee.signal.data.BrktBacktestTierDelta(20.6, emptyList()),
                    med = io.github.serogee.signal.data.BrktBacktestTierDelta(
                        maxDd = 15.5,
                        days = listOf(io.github.serogee.signal.data.BrktDayBucket(java.time.LocalDate.of(2026, 12, 25), 2.00, 1, 0)),
                    ),
                    high = io.github.serogee.signal.data.BrktBacktestTierDelta(12.4, emptyList()),
                ),
            ),
        )
        show {
            BrktResultsScreen(
                results = null,
                now = now,
                settings = BrktSettings(),
                backtestDelta = delta,
                onSwitchStrategy = {},
                initialBacktest = true,
            )
        }
        compose.onNodeWithText("Binance 2022 to Dec 25, 3+0, 3L+3S, 3x / 2R").assertIsDisplayed()
        compose.onNodeWithText("Synced").assertIsDisplayed()
        compose.onNodeWithText("+303.2R").assertIsDisplayed()
        assertNoForbiddenPunctuation()
    }

    @Test
    fun `brkt backtest read-only preset picker tracks higher R presets, survives Live flip, gates Default ref, and cancels cleanly`() {
        val customLiveResults = BrktResults(
            atrMult = 3.0,
            rr = 2.0,
            breakEven = BrktPreset.ATR3_RR2.breakEven,
            backtest = null,
            day = BrktPeriod(0L, 0, 0, 0.0, 0.0, null, null, 0, 0.0, emptyList(), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), emptyList()),
            week = BrktPeriod(0L, 0, 0, 0.0, 0.0, null, null, 0, 0.0, emptyList(), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), emptyList()),
            month = BrktPeriod(0L, 0, 0, 0.0, 0.0, null, null, 0, 0.0, emptyList(), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), emptyList()),
        )
        show {
            BrktResultsScreen(
                results = Read(customLiveResults),
                now = now,
                settings = BrktSettings(),
                onSwitchStrategy = {},
                initialBacktest = true,
            )
        }
        compose.onNodeWithText("Default ref").assertIsDisplayed()
        compose.onNodeWithText("3x / 2R").assertIsDisplayed()
        compose.onNodeWithContentDescription("Preset filter, 3x ATR / 2R").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Track preset (read-only)").assertIsDisplayed()
        compose.onNodeWithText("Active").assertIsDisplayed()
        compose.onNodeWithText("Max R:R, WR 36% | BE 25%").assertIsDisplayed()
        compose.onNodeWithText("High R:R, WR 40% | BE 29%").assertIsDisplayed()
        compose.onNodeWithText("Higher R:R, WR 43% | BE 31%").assertIsDisplayed()
        assertNoForbiddenPunctuation()

        // Pick 3x ATR / 2.5R: updates chip to 3x / 2.5R, hero, meta, gates Default ref -> Flat 1x, and shows tracking banner.
        compose.onNodeWithContentDescription("Track 3x ATR / 2.5R").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("3x / 2.5R").assertIsDisplayed()
        compose.onNodeWithText("Binance 2022 to 2026, 3+0, 3L+3S, 3x / 2.5R").assertIsDisplayed()
        compose.onNodeWithText("Tracking 3x / 2.5R (not active)").assertIsDisplayed()
        compose.onNodeWithText("Flat 1x").assertIsDisplayed()
        compose.onNodeWithText("+322.8R").assertIsDisplayed()
        compose.onNodeWithText("Above 29%").assertIsDisplayed()
        assertNoForbiddenPunctuation()

        // Pick 3.5x ATR / 1.5R and verify full ATR multiplier preview on the chip, then switch back to 2.5R.
        compose.onNodeWithContentDescription("Preset filter, 3x ATR / 2.5R").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Track 3.5x ATR / 1.5R").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("3.5x / 1.5R").assertIsDisplayed()
        compose.onNodeWithText("Tracking 3.5x / 1.5R (not active)").assertIsDisplayed()
        compose.onNodeWithContentDescription("Preset filter, 3.5x ATR / 1.5R").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Track 3x ATR / 2.5R").performClick()
        compose.waitForIdle()

        // Flip Backtest -> Live -> Backtest: hoisted viewPreset preserves 3x / 2.5R.
        compose.onNodeWithContentDescription("Results source, All (Recommended)").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Backtest").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Tracking 3x / 2.5R (not active)").assertIsDisplayed()
        compose.onNodeWithText("+322.8R").assertIsDisplayed()

        // Tapping x Cancel returns to active 3x / 2R and hides the tracking banner.
        compose.onNodeWithContentDescription("Cancel preset tracking").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Tracking 3x / 2.5R (not active)").fetchSemanticsNodes().size)
        compose.onNodeWithText("Binance 2022 to 2026, 3+0, 3L+3S, 3x / 2R").assertIsDisplayed()
        compose.onNodeWithText("Default ref").assertIsDisplayed()
        assertNoForbiddenPunctuation()
    }

    @Test
    fun `brkt chart anchor math maps entry timestamps to exact candle centers and clamps off-screen anchors`() {
        val hour = 3_600_000L
        val base = at(2026, 12, 18, 0, 0)
        val candles = List(10) { i -> Candle(base + i * hour, 1.0, 1.1, 0.9, 1.05) }

        // Enter now (null anchor) stays at 0f bars back from end.
        assertEquals(0f, brktAnchorBarsBack(candles, null))
        // Latest candle (index 9) maps to 0.5 bars back (center of latest bar).
        assertEquals(9, brktCandleIndexAt(candles, base + 9 * hour))
        assertEquals(0.5f, brktAnchorBarsBack(candles, base + 9 * hour))
        // Entry 4 hours before latest (index 5) maps to 4.5 bars back.
        assertEquals(5, brktCandleIndexAt(candles, base + 5 * hour + 15 * 60_000L))
        assertEquals(4.5f, brktAnchorBarsBack(candles, base + 5 * hour))
        // Entry earlier than loaded candles returns -1 and an off-screen left distance (> candle count).
        assertEquals(-1, brktCandleIndexAt(candles, base - hour))
        assertTrue(brktAnchorBarsBack(candles, base - hour) > candles.size)
    }

    @Test
    fun `brkt trade snapshot sheet renders bounded chart, checks, R breakdown, and delisted fallback`() {
        val hour = 3_600_000L
        val opened = java.time.LocalDate.of(2026, 12, 18).atTime(2, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
        val closed = opened + 14 * hour
        val btTrade = io.github.serogee.signal.data.BrktBacktestTrade(
            symbol = "OUSDT",
            side = Side.SHORT,
            openedAt = opened,
            closedAt = closed,
            entry = 0.6207,
            stopLoss = 0.69518,
            takeProfit = 0.47173,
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
        val snapCandles = List(36) { i ->
            val t = opened - 12 * hour + i * hour
            val progress = (i - 12).coerceIn(0, 14) / 14.0
            val close = 0.6207 - progress * (0.6207 - 0.47173)
            val open = close + 0.008
            Candle(t, open, open + 0.012, close - 0.012, close)
        }
        var shown by mutableStateOf<BrktTradeSnapshot?>(btTrade.toSnapshot())
        var provideCandles by mutableStateOf(true)
        show {
            Box(Modifier.fillMaxSize()) {
                BrktTradeSnapshotSheet(
                    snapshot = shown,
                    loadCandles = { _, _, _ -> if (provideCandles) snapCandles else emptyList() },
                    onDismiss = { shown = null },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("OUSDT.P").assertIsDisplayed()
        compose.onNodeWithText("Med 3/5").assertIsDisplayed()
        compose.onNodeWithText("L/S > 1").assertIsDisplayed()
        compose.onNodeWithText("OI 12h (>= -5%)").assertIsDisplayed()
        compose.onNodeWithText("+4.2%").assertIsDisplayed()
        compose.onNodeWithText("Taker (>= 52%)").assertIsDisplayed()
        compose.onNodeWithText("61% S").assertIsDisplayed()
        compose.onNodeWithContentDescription("OUSDT trade snapshot chart").assertIsDisplayed()
        compose.onNodeWithText("0.6207").assertIsDisplayed()
        compose.onNodeWithText("Stop 12%").assertIsDisplayed()
        compose.onNodeWithText("Target 24%").assertIsDisplayed()
        compose.onNodeWithText("Price R").assertIsDisplayed()
        compose.onNodeWithText("+1.99R").assertIsDisplayed()
        compose.onNodeWithText("Funding R").assertIsDisplayed()
        compose.onNodeWithText("−0.02R").assertIsDisplayed()
        compose.onNodeWithText("Backtest, UTC").assertIsDisplayed()
        compare("brkt-trade-snapshot")
        assertNoForbiddenPunctuation()

        // Delisted contract with empty historical candles falls back cleanly while keeping trade numbers visible.
        compose.runOnIdle {
            provideCandles = false
            shown = btTrade.copy(symbol = "BZRXUSDT").toSnapshot()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Historical chart unavailable").assertIsDisplayed()
        compose.onNodeWithText("Contract delisted or offline").assertIsDisplayed()

        // Legacy live trade without entry/openedAt or Brkt3 gates shows legacy notice and omits gate strip.
        compose.runOnIdle {
            shown = BrktClosedTrade("ARCUSDT", Side.SHORT, true, 1.98, 0.084, closed).toSnapshot()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Recorded before trade snapshots").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("OI 12h (>= -5%)").fetchSemanticsNodes().size)

        // Dismiss closes the sheet.
        compose.onAllNodesWithContentDescription("Close snapshot").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        assertEquals(null, shown)
    }

    @Test
    fun `groupByBrktMonth inserts monthly separators and omits double dividers before next month`() {
        val grouped = groupByBrktMonth(
            items = sampleHistory.signals,
            yearMonthOf = { brktYearMonthOf(it.time) },
            keyOf = { idx, s -> "sig-${s.time}-$idx" },
        )
        assertEquals(7, grouped.size) // 2 month headers + 5 signals
        assertEquals("December 2026", (grouped[0] as BrktGroupedItem.Header).label)
        assertTrue((grouped[1] as BrktGroupedItem.Entry).showDivider)
        assertTrue((grouped[2] as BrktGroupedItem.Entry).showDivider)
        assertFalse((grouped[3] as BrktGroupedItem.Entry).showDivider) // directly before November 2026
        assertEquals("November 2026", (grouped[4] as BrktGroupedItem.Header).label)
        assertTrue((grouped[5] as BrktGroupedItem.Entry).showDivider)
        assertFalse((grouped[6] as BrktGroupedItem.Entry).showDivider) // last item
    }

    @Test
    fun `brkt range picker supports fast month, exact day calendar, floating year and month overlays, and live preview`() {
        val latest = io.github.serogee.signal.data.BRKT_BACKTEST_END
        var applied by mutableStateOf<BrktBacktestRange?>(null)
        show {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val fullMed = remember(ctx) { io.github.serogee.signal.data.BrktBacktestData.load(ctx).med }
            Box(Modifier.fillMaxSize()) {
                BrktRangePickerSheet(
                    visible = true,
                    initialRange = BrktBacktestRange(),
                    fullStats = fullMed,
                    latestDate = latest,
                    onApply = { applied = it },
                    onDismiss = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Backtest range").assertIsDisplayed()
        compose.onNodeWithText("Month").assertIsDisplayed()
        compose.onNodeWithText("Exact day").assertIsDisplayed()
        compose.onAllNodesWithText("Today")[0].assertIsDisplayed()
        compose.onNodeWithText("+304.5R (964 trades)").assertIsDisplayed()
        compare("brkt-range-picker")
        assertNoForbiddenPunctuation()

        // Open floating Year overlay and pick 2025, then pick Mar 2025 as From.
        compose.onNodeWithContentDescription("Select year").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Year 2025").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Mar 2025").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Mar 2025").assertIsDisplayed()

        // Switch to Exact day calendar mode (focus is on To -> 2026) and open floating Month overlay.
        compose.onNodeWithContentDescription("Exact day").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Select month").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Month Jun").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("2026-06-15").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Jun 15, 2026").assertIsDisplayed()
        assertNoForbiddenPunctuation()

        // Apply emits the exact custom range.
        compose.onNodeWithContentDescription("Apply range").performClick()
        compose.waitForIdle()
        assertEquals(BrktRangePreset.Custom, applied?.preset)
        assertEquals(java.time.LocalDate.of(2025, 3, 1), applied?.fromDate)
        assertEquals(java.time.LocalDate.of(2026, 6, 15), applied?.toDate)
        assertFalse(applied?.toToday ?: true)
        assertTrue(applied?.exactDay ?: false)
    }

    @Test
    fun `brkt backtest heatmap selection filters closed trades and opens trade snapshot sheet`() {
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktResultsScreen(
                        results = null,
                        now = now,
                        onSwitchStrategy = {},
                        initialBacktest = true,
                        loadSnapshotCandles = { _, _, _ -> sampleCandles(0.11273) },
                    )
                }
                BottomBar(Tab.Results) {}
            }
        }
        // Expand Heatmap and tap Q4 2026 to filter Backtest trades in the inline tray, then tap a trade for snapshot.
        compose.onNodeWithContentDescription("Expand visuals").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Q4 2026 (Oct to Dec)").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Clear filter").let { it[it.fetchSemanticsNodes().lastIndex] }.assertIsDisplayed()
        compose.onAllNodesWithText("OUSDT.P")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("OUSDT trade snapshot chart").assertIsDisplayed()
        compose.onNodeWithText("Backtest, UTC").assertIsDisplayed()
        assertNoForbiddenPunctuation()
        compose.onAllNodesWithContentDescription("Close snapshot").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close expanded view").performClick()
        compose.waitForIdle()
    }

    @Test
    fun `resolveAxisTagY separates crowded price tags and keeps well-spaced tags unchanged`() {
        // Well-spaced tags stay at their exact Y coordinates.
        assertEquals(listOf(30f, 80f, 140f), resolveAxisTagY(listOf(30f, 80f, 140f), minGap = 19f, minY = 9f, maxY = 180f))

        // Crowded tags (e.g. pre-entry wick compressing Stop/Entry) separate by at least minGap within chart bounds.
        val resolved = resolveAxisTagY(listOf(102f, 110f, 170f), minGap = 19f, minY = 9f, maxY = 180f)
        assertEquals(102f, resolved[0])
        assertEquals(121f, resolved[1])
        assertEquals(170f, resolved[2])

        // Bottom-crowded tags push upward so none overflow past maxY.
        val bottom = resolveAxisTagY(listOf(165f, 174f, 179f), minGap = 19f, minY = 9f, maxY = 180f)
        assertTrue(bottom[0] >= 9f && bottom[2] <= 180f)
        assertTrue(bottom[1] - bottom[0] >= 18.9f)
        assertTrue(bottom[2] - bottom[1] >= 18.9f)
    }

    @Test
    fun `brkt range picker normalizes inverted month endpoints and compact same-month chip labels`() {
        val latest = java.time.LocalDate.of(2026, 12, 24)
        var applied by mutableStateOf<BrktBacktestRange?>(null)
        show {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val fullMed = remember(ctx) { io.github.serogee.signal.data.BrktBacktestData.load(ctx).med }
            Box(Modifier.fillMaxSize()) {
                BrktRangePickerSheet(
                    visible = true,
                    initialRange = BrktBacktestRange(),
                    fullStats = fullMed,
                    latestDate = latest,
                    onApply = { applied = it },
                    onDismiss = {},
                )
            }
        }
        compose.waitForIdle()

        // Pick Mar 2026 as From, then pick Jan 2026 as To (inverted) -> must span full Jan 1..Mar 31, 2026.
        compose.onNodeWithContentDescription("Mar 2026").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Jan 2026").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Apply range").performClick()
        compose.waitForIdle()
        assertEquals(java.time.LocalDate.of(2026, 1, 1), applied?.fromDate)
        assertEquals(java.time.LocalDate.of(2026, 3, 31), applied?.toDate)
        assertFalse(applied?.toToday ?: true)

        // Same-month custom ranges render concise labels instead of repeating the month name.
        val oneMonth = BrktBacktestRange(
            preset = BrktRangePreset.Custom,
            fromDate = java.time.LocalDate.of(2025, 3, 1),
            toDate = java.time.LocalDate.of(2025, 3, 31),
            toToday = false,
            exactDay = false,
        )
        assertEquals("Mar 2025", oneMonth.rangeChipLabel(latest))

        val sameMonthDays = oneMonth.copy(
            fromDate = java.time.LocalDate.of(2025, 3, 5),
            toDate = java.time.LocalDate.of(2025, 3, 20),
            exactDay = true,
        )
        assertEquals("Mar 5 to 20, 2025", sameMonthDays.rangeChipLabel(latest))
    }

    @Test
    fun `backtest trade snapshot keeps frozen 12 percent SL check even when live maxSl is 8 percent`() {
        show {
            BrktResultsScreen(
                results = null,
                now = now,
                settings = BrktSettings(maxSl = 8.0),
                onSwitchStrategy = {},
                initialBacktest = true,
                loadSnapshotCandles = { _, _, _ -> sampleCandles(0.11273) },
            )
        }
        compose.onNodeWithContentDescription("Expand visuals").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Q4 2026 (Oct to Dec)").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("OUSDT.P")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("SL < 12%").assertIsDisplayed()
    }

    @Test
    fun `brkt order format dropdown supports Price, Offset, ROI bare positive copy and Signal vs Chase Enter now`() {
        // Pure model verification across safe, pullback, mild, heavy, and near-SL edge cases.
        val safePlan = bulla.enterNowPlan(0.02410, BrktSettings())!!
        assertEquals(BrktChaseState.SAFE, safePlan.chaseState)
        assertFalse(safePlan.nearStopWarning)
        val signalOrder = safePlan.signalOrder!!
        assertEquals(0.02623, signalOrder.stopLoss, 1e-6)
        assertEquals(0.02013, signalOrder.takeProfit, 1e-6)
        assertEquals(6.79, signalOrder.posUsd, 0.05)

        val pullbackPlan = bulla.enterNowPlan(0.02480, BrktSettings())!!
        assertEquals(BrktChaseState.PULLBACK, pullbackPlan.chaseState)
        assertTrue(pullbackPlan.signalRr!! > 3.2)

        val mildPlan = bulla.enterNowPlan(0.02355, BrktSettings())!!
        assertEquals(BrktChaseState.MILD_EXTENDED, mildPlan.chaseState)

        val heavyPlan = bulla.enterNowPlan(0.02302, BrktSettings())!!
        assertEquals(BrktChaseState.HEAVY_EXTENDED, heavyPlan.chaseState)

        val nearStopPlan = bulla.enterNowPlan(0.02610, BrktSettings())!!
        assertTrue(nearStopPlan.nearStopWarning)

        lateinit var panel: PanelState
        var leverage by mutableIntStateOf(5)
        var orderFormat by mutableStateOf(BrktOrderFormat.OFFSET)
        var rememberMode by mutableStateOf(false)
        var savedMode by mutableStateOf(BrktEnterNowMode.SIGNAL_TPSL)
        var view by mutableStateOf(
            BrktCoinView(
                coin = bulla,
                price = 0.02410,
                h1Candles = sampleCandles(0.02410),
                d1Candles = sampleCandles(0.02410, 86_400_000L),
                history = Read(sampleHistory),
                now = now,
                settings = BrktSettings(),
            ),
        )
        val copied = mutableListOf<String>()
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            BrktCoinPanel(
                panel = panel,
                view = view,
                muted = false,
                watched = false,
                leverage = leverage,
                onLeverage = { leverage = it },
                actions = CoinActions({}, {}, { copied += it }, {}, {}),
                orderFormat = orderFormat,
                onOrderFormat = { orderFormat = it },
                rememberEnterNow = rememberMode,
                savedEnterNowMode = savedMode,
                onSaveEnterNowMode = { savedMode = it },
            )
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()

        // On Signal tab with Offset selected: displays -8.4% / +16.8% and copies bare positive numbers.
        compose.onNodeWithText("-8.4%").assertIsDisplayed()
        compose.onNodeWithText("+16.8%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy stop offset, 8.4").performClick()
        compose.onNodeWithContentDescription("Copy target offset, 16.8").performClick()
        assertEquals(listOf("8.4", "16.8"), copied)

        // Switch dropdown to ROI (5x): shows -42.0% / +84.0% and scales live with leverage.
        compose.onNodeWithContentDescription("Order display, Offset").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Select ROI (5x)").performClick()
        compose.waitForIdle()
        assertEquals(BrktOrderFormat.ROI, orderFormat)
        compose.onNodeWithText("ROI 5x").assertIsDisplayed()
        compose.onNodeWithText("-42.0%").assertIsDisplayed()
        compose.onNodeWithText("+84.0%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy stop ROI, 42.0").performClick()
        compose.onNodeWithContentDescription("Copy target ROI, 84.0").performClick()
        assertEquals(listOf("8.4", "16.8", "42.0", "84.0"), copied)

        // Entering Enter now defaults to Signal TP/SL, locks strip to Price, and grays out dropdown without lock icon.
        compose.onNodeWithContentDescription("Enter now").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Signal TP/SL | Original levels, 1.9R").assertIsDisplayed()
        compose.onNodeWithText("0.02623").assertIsDisplayed()
        compose.onNodeWithText("0.02013").assertIsDisplayed()
        compose.onNodeWithContentDescription("Order display, ROI 5x, unavailable in Signal TP/SL").assertIsNotEnabled()
        assertNoForbiddenPunctuation()

        // Switch to Chase TP/SL: pill flips to Safe Chase and unlocks saved ROI 5x dropdown immediately.
        compose.onNodeWithContentDescription("Switch to Chase TP/SL").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Chase TP/SL | Re-anchored, 2.0R").assertIsDisplayed()
        compose.onNodeWithText("-41.9%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Order display, ROI 5x").assertIsDisplayed()
        assertNoForbiddenPunctuation()

        // Extended price (+0.58R) shows amber heavy chase caution pill.
        compose.runOnIdle { view = view.copy(price = 0.02302) }
        compose.waitForIdle()
        compose.onNodeWithText("Chase TP/SL | +0.58R (+4.9%) past").assertIsDisplayed()
        compare("brkt-panel-chase-extended")
        assertNoForbiddenPunctuation()

        // Pullback price (-0.30R) shows soft green Signal RR hint.
        compose.runOnIdle { view = view.copy(price = 0.02480) }
        compose.waitForIdle()
        compose.onNodeWithText("Chase TP/SL | Pullback, Signal gives 3.3R").assertIsDisplayed()

        // With Remember Enter now OFF (default), leaving Enter now resets back to Signal TP/SL.
        compose.onNodeWithContentDescription("Signal").performClick()
        compose.waitForIdle()
        compose.runOnIdle { view = view.copy(price = 0.02410) }
        compose.onNodeWithContentDescription("Enter now").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Signal TP/SL | Original levels, 1.9R").assertIsDisplayed()

        // With Remember Enter now ON, switching to Chase TP/SL persists across Signal -> Enter now.
        compose.runOnIdle { rememberMode = true }
        compose.onNodeWithContentDescription("Switch to Chase TP/SL").performClick()
        compose.waitForIdle()
        assertEquals(BrktEnterNowMode.CHASE_TPSL, savedMode)
        compose.onNodeWithContentDescription("Signal").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Enter now").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Chase TP/SL | Re-anchored, 2.0R").assertIsDisplayed()
    }

    @Test
    fun `brkt coin panel merges 30d 90d levels with Option 2 live Funding and collapses when hints off`() {
        val fundedBulla = bulla.copy(
            slPct = 0.12,
            funding = LiveFunding(rate = -0.0176, intervalHours = 1, nextTime = now + 24 * 60_000L),
        )
        lateinit var panel: PanelState
        var view by mutableStateOf(
            BrktCoinView(
                coin = fundedBulla,
                price = fundedBulla.price,
                h1Candles = sampleCandles(fundedBulla.price),
                d1Candles = sampleCandles(fundedBulla.price, 86_400_000L),
                history = Read(sampleHistory),
                now = now,
                levelHints = BrktLevelHints(showSweep = true, showLower30d = false),
            ),
        )
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            BrktCoinPanel(
                panel = panel,
                view = view,
                muted = false,
                watched = false,
                leverage = 5,
                onLeverage = {},
                actions = CoinActions({}, {}, {}, {}, {}),
            )
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()
        compose.onNodeWithText("30d / 90d levels").assertIsDisplayed()
        compose.onNodeWithText("Funding").assertIsDisplayed()
        compose.onNodeWithText("High funding (55% hist WR)").assertIsDisplayed()
        compose.onNodeWithText("Rate -1.76%/1h").assertIsDisplayed()
        compose.onNodeWithText("Next 24m").assertIsDisplayed()
        compose.onNodeWithText("~Short -3.52R/d").assertIsDisplayed()
        compare("brkt-panel-funding")
        assertNoForbiddenPunctuation()

        // Turning level hints OFF keeps standalone Funding card visible.
        compose.runOnIdle {
            view = view.copy(levelHints = BrktLevelHints(showSweep = false, showLower30d = false))
            panel.resize(844f, view.previewHeight)
        }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("30d / 90d levels").fetchSemanticsNodes().size)
        compose.onNodeWithText("Funding").assertIsDisplayed()
        compose.onNodeWithText("High funding (55% hist WR)").assertIsDisplayed()
    }

    @Test
    fun `brkt3 coins list dims sub-50M picks with badge and coin panel renders failing OI and Taker gates`() {
        val lowVolCoin = siren.copy(
            symbol = "VOXELUSDT",
            brkt3 = Brkt3Gates(
                oiChange12h = -0.072,
                oiPassed = false,
                takerBuyRatio = 0.505,
                takerPassed = false,
                vol50Passed = false,
                ruleCPassed = false,
            ),
        )
        show {
            BrktCoinsScreen(
                live = Read(live.copy(coins = listOf(bulla, lowVolCoin))),
                now = now,
                watched = emptyList(),
                muted = emptySet(),
                onTouch = {},
                onOpen = {},
                onAdd = {},
                onSwitchStrategy = {},
            )
        }
        compose.onNodeWithText("VOXELUSDT.P").assertIsDisplayed()
        compose.onNodeWithText("Vol < $50M").assertIsDisplayed()
        compose.onNodeWithText("Inactive").assertIsDisplayed()
        assertNoForbiddenPunctuation()
    }

    @Test
    fun `brkt3 coin panel renders failing OI and Taker gates and Vol under 50M status badge`() {
        val lowVolCoin = siren.copy(
            symbol = "VOXELUSDT",
            side = Side.LONG,
            brkt3 = Brkt3Gates(
                oiChange12h = -0.072,
                oiPassed = false,
                takerBuyRatio = 0.505,
                takerPassed = false,
                vol50Passed = false,
                ruleCPassed = false,
            ),
        )
        lateinit var panel: PanelState
        val view = BrktCoinView(
            coin = lowVolCoin,
            price = lowVolCoin.price,
            h1Candles = sampleCandles(lowVolCoin.price),
            d1Candles = sampleCandles(lowVolCoin.price, 86_400_000L),
            history = Read(sampleHistory),
            now = now,
        )
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            BrktCoinPanel(
                panel = panel,
                view = view,
                muted = false,
                watched = false,
                leverage = 5,
                onLeverage = {},
                actions = CoinActions({}, {}, {}, {}, {}),
            )
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()
        compose.onNodeWithText("Vol < $50M").assertIsDisplayed()
        compose.onNodeWithText("Skipped under $50M daily volume floor").assertIsDisplayed()
        compose.onNodeWithText("OI 12h (>= -5%)").assertIsDisplayed()
        compose.onNodeWithText("-7.2%").assertIsDisplayed()
        compose.onNodeWithText("Taker (>= 52%)").assertIsDisplayed()
        compose.onNodeWithText("50.5% B").assertIsDisplayed()
        assertNoForbiddenPunctuation()
    }

    @Test
    fun `brkt enter now dynamically expands preview height, keeps footer unclipped, and labels past-level fallback as Chase`() {
        val fundedBulla = bulla.copy(
            funding = LiveFunding(rate = -0.0176, intervalHours = 1, nextTime = now + 24 * 60_000L),
        )
        lateinit var panel: PanelState
        var reportedEnterNow by mutableStateOf(false)
        var view by mutableStateOf(
            BrktCoinView(
                coin = fundedBulla,
                price = fundedBulla.price,
                h1Candles = sampleCandles(fundedBulla.price),
                d1Candles = sampleCandles(fundedBulla.price, 86_400_000L),
                history = Read(sampleHistory),
                now = now,
                levelHints = BrktLevelHints(showSweep = true, showLower30d = false),
            ),
        )
        assertEquals(view.previewHeight + 42f, view.previewHeightFor(true))
        assertEquals(view.previewHeight, view.previewHeightFor(false))

        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            BrktCoinPanel(
                panel = panel,
                view = view,
                muted = false,
                watched = false,
                leverage = 5,
                onLeverage = {},
                actions = CoinActions({}, {}, {}, {}, {}),
                onEnterNowChanged = { reportedEnterNow = it },
            )
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()

        // Toggling Enter now reports active state, resizes preview upward, and keeps Risk / Liquidation reachable.
        val beforeY = panel.y
        compose.onNodeWithContentDescription("Enter now").performClick()
        compose.waitForIdle()
        assertTrue(reportedEnterNow)
        assertTrue(panel.y < beforeY)
        compose.onNodeWithText("Signal TP/SL | Original levels, 1.9R").assertIsDisplayed()
        // Scroll preview if viewport clamped at MIN_MIDDLE so Risk / Liquidation footer is always reachable.
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, bottom * 0.70f), Offset(centerX, bottom * 0.35f), 250)
        }
        compose.waitForIdle()
        compose.onNodeWithText("Risk $0.60").assertIsDisplayed()
        compose.onNodeWithText("Liquidation 18%").assertIsDisplayed()

        // When live price crosses past the original Signal TP (short price <= rounded TP), pill labels Chase TP/SL with no Signal switch.
        val pastTpCoin = fundedBulla.copy(takeProfit = 0.02410, stopLoss = 0.02623)
        compose.runOnIdle {
            view = view.copy(coin = pastTpCoin, price = 0.024101)
        }
        compose.waitForIdle()
        assertEquals(null, view.enterNowPlan?.signalOrder)
        compose.onNodeWithText("Chase TP/SL | Past original level").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithContentDescription("Switch to Chase TP/SL").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithContentDescription("Switch to Signal TP/SL").fetchSemanticsNodes().size)
        assertNoForbiddenPunctuation()
    }

    @Test
    fun `brkt enter now unlocks past 60m only on shallow pullbacks within minus 0_5R to 0R`() {
        val lateTime = bulla.openedAt!! + 4 * 3_600_000L // 4h after entry (> 60m)

        // SHORT (entry 0.02420, slPct 8.4%, SL 0.02623, TP 0.02013):
        // In profit (+0.05R) locks past 60m; at entry (0R) and shallow pullback (-0.30R, -0.50R) stay unlocked;
        // deep pullback (< -0.50R) locks.
        assertFalse(bulla.canEnterNow(0.02410, lateTime))
        assertTrue(bulla.canEnterNow(0.02420, lateTime))
        assertTrue(bulla.canEnterNow(0.02480, lateTime)) // -0.295R
        assertTrue(bulla.canEnterNow(0.02420 * (1.0 + 0.50 * bulla.slPct), lateTime)) // exact -0.50R
        assertFalse(bulla.canEnterNow(0.02540, lateTime)) // -0.59R deep pullback

        // LONG (entry 1.00, slPct 10%, SL 0.90, TP 1.20):
        val longCoin = bulla.copy(
            symbol = "SUIUSDT",
            side = Side.LONG,
            price = 0.97,
            entry = 1.00,
            stopLoss = 0.90,
            takeProfit = 1.20,
            slPct = 0.10,
            tpPct = 0.20,
            decimals = 4,
            tick = 0.0001,
        )
        assertFalse(longCoin.canEnterNow(1.01, lateTime)) // in profit
        assertTrue(longCoin.canEnterNow(1.00, lateTime)) // at entry
        assertTrue(longCoin.canEnterNow(0.97, lateTime)) // -0.30R shallow pullback
        assertTrue(longCoin.canEnterNow(0.95, lateTime)) // exact -0.50R boundary
        assertFalse(longCoin.canEnterNow(0.94, lateTime)) // -0.60R deep pullback
        assertFalse(longCoin.canEnterNow(0.89, lateTime)) // past stop

        // Live UI transition past 60m: locked in profit -> unlocks on shallow pullback -> locks on deep pullback.
        lateinit var panel: PanelState
        var view by mutableStateOf(
            BrktCoinView(
                coin = bulla,
                price = 0.02410,
                h1Candles = sampleCandles(0.02410),
                d1Candles = sampleCandles(0.02410, 86_400_000L),
                history = Read(sampleHistory),
                now = lateTime,
            ),
        )
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            BrktCoinPanel(
                panel = panel,
                view = view,
                muted = false,
                watched = false,
                leverage = 5,
                onLeverage = {},
                actions = CoinActions({}, {}, {}, {}, {}),
            )
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Enter now, locked").assertIsNotEnabled()

        // Price pulls back to 0.02480 (-0.30R): Enter now unlocks cleanly and shows 3.3R Signal TP/SL.
        compose.runOnIdle { view = view.copy(price = 0.02480) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Enter now").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Signal TP/SL | Original levels, 3.3R").assertIsDisplayed()

        // Price drops deeper to 0.02540 (-0.59R): Enter now locks again and reverts off Enter now.
        compose.runOnIdle { view = view.copy(price = 0.02540) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Enter now, locked").assertIsNotEnabled()
        assertNoForbiddenPunctuation()
    }

    @Test
    fun `liveBrktPrice uses live 1h close across all 60 minutes only when direct fetch is fresh`() {
        val hourOpen = Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()
        val liveCandle = listOf(Candle(hourOpen, 1.0, 1.05, 0.99, 1.04))
        val fallback = 1.00

        // Active forming 1h candle stays live at :00, :02, :30, and :59 when recently fetched.
        val t00 = hourOpen + 30_000L
        val t02 = hourOpen + 2 * 60_000L + 5_000L
        val t30 = hourOpen + 30 * 60_000L
        val t59 = hourOpen + 59 * 60_000L + 59_000L
        assertEquals(1.04, liveBrktPrice(liveCandle, t00, t00, fallback))
        assertEquals(1.04, liveBrktPrice(liveCandle, t02, t02, fallback))
        assertEquals(1.04, liveBrktPrice(liveCandle, t30, t30, fallback))
        assertEquals(1.04, liveBrktPrice(liveCandle, t59, t59, fallback))
        // Cached :05 candle must NOT override a fresh :50 Firestore price when direct Binance REST failed.
        val fetchedAt05 = hourOpen + 5 * 60_000L
        val checkedAt50 = hourOpen + 50 * 60_000L
        assertEquals(fallback, liveBrktPrice(liveCandle, fetchedAt05, checkedAt50, fallback))
        assertEquals(fallback, liveBrktPrice(liveCandle, null, checkedAt50, fallback))
        // 1m into next hour stays within the 2m rollover grace; 3m into next hour is stale and falls back.
        val t61 = hourOpen + 61 * 60_000L
        val t63 = hourOpen + 63 * 60_000L
        assertEquals(1.04, liveBrktPrice(liveCandle, t61, t61, fallback))
        assertEquals(fallback, liveBrktPrice(liveCandle, t63, t63, fallback))
        assertEquals(fallback, liveBrktPrice(emptyList(), t00, t00, fallback))
        assertEquals(fallback, liveBrktPrice(null, t00, t00, fallback))
    }

    @Test
    fun `brkt live heatmap filters daily buckets in both Local and UTC time display modes`() {
        // Asia/Manila (UTC+8): 2026-12-18 02:00 local == 2026-12-17 18:00 UTC.
        val closedMs = at(2026, 12, 18, 2, 0)
        val trade = BrktClosedTrade(
            symbol = "ARCUSDT",
            side = Side.SHORT,
            won = true,
            r = 1.98,
            slPct = 0.084,
            time = closedMs,
            confidenceScore = 4,
            confidenceTier = BrktConfidenceTier.HIGH,
            openedAt = closedMs - 8 * 3_600_000L,
            entry = 0.052,
            stopLoss = 0.05637,
            takeProfit = 0.04326,
            tpPct = 0.168,
            priceR = 1.99,
            fundingR = -0.01,
            decimals = 5,
            checks = highConf.checks,
        )
        assertFalse(trade.toSnapshot().useUtcTime)
        assertTrue(trade.toSnapshot(useUtcTime = true).useUtcTime)
        val period = BrktPeriod(
            from = Instant.parse("2026-12-01T00:00:00Z").toEpochMilli(),
            won = 1,
            trades = 1,
            r = 1.98,
            dollars = 1.19,
            risk = 0.60,
            avgStopPct = 0.084,
            losingStreak = 0,
            deepestDrop = 0.0,
            curve = listOf(1.98f),
            shorts = Count(1, 1),
            longs = Count(0, 0),
            volatile = Count(1, 1),
            spike = Count(0, 0),
            watched = Count(0, 0),
            recent = listOf(trade),
            daily = listOf(BrktDailyStat("2026-12-17", 1.98, 1, 0)),
        )
        val results = BrktResults(
            atrMult = 3.0,
            rr = 2.0,
            breakEven = 0.34,
            backtest = 0.45,
            day = period,
            week = period,
            month = period,
            all = period,
            minConfidence = BrktConfidenceTier.MED,
            allByTier = BrktTierBreakdown(high = BrktTierStat(1, 1, 1.98, 1.98)),
        )
        var mode by mutableStateOf(io.github.serogee.signal.data.TimeDisplay.LOCAL)
        show {
            BrktResultsScreen(
                results = Read(results),
                now = at(2026, 12, 18, 9, 14),
                start = BrktSpan.All,
                onSwitchStrategy = {},
                timeDisplay = mode,
            )
        }
        compose.onNodeWithContentDescription("Heatmap").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Expand visuals").performClick()
        compose.waitForIdle()
        // Local (Asia/Manila): re-bucketed into 2026-12-18!
        compose.onAllNodesWithContentDescription("2026-12-18").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("ARCUSDT.P").let { it[it.fetchSemanticsNodes().lastIndex] }.assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("No recent trades in 2026-12-18").fetchSemanticsNodes().size)

        // Switching to UTC re-buckets into 2026-12-17 and clears the stale 2026-12-18 selection!
        mode = io.github.serogee.signal.data.TimeDisplay.UTC
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("2026-12-17").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("ARCUSDT.P").let { it[it.fetchSemanticsNodes().lastIndex] }.assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("No recent trades in 2026-12-17").fetchSemanticsNodes().size)
    }

    @Test
    fun `brkt setup win rate backtest tab merges synced post-cutoff backtestDelta`() {
        val syncedDate = LocalDate.of(2026, 12, 25)
        val extraHighTrade = BrktBacktestTrade(
            symbol = "TESTUSDT",
            side = Side.SHORT,
            openedAt = Instant.parse("2026-12-25T03:00:00Z").toEpochMilli(),
            closedAt = Instant.parse("2026-12-25T15:00:00Z").toEpochMilli(),
            entry = 0.5,
            stopLoss = 0.54,
            takeProfit = 0.42,
            slPct = 0.08,
            tpPct = 0.16,
            score = 4,
            tier = BrktConfidenceTier.HIGH,
            checksMask = 23,
            priceR = 1.985,
            fundingR = 0.005,
            netR = 1.99,
            won = true,
        )
        val emptyTier = BrktBacktestTierDelta(0.0, emptyList(), emptyList())
        val lowDelta = BrktBacktestTierDelta(
            maxDd = 0.0,
            days = listOf(BrktDayBucket(syncedDate, 1.99, 1, 0)),
            trades = listOf(extraHighTrade),
        )
        val delta = BrktBacktestDelta(
            throughDate = syncedDate,
            updatedAt = Instant.parse("2026-12-26T00:05:00Z").toEpochMilli(),
            presets = mapOf(
                BrktPreset.ATR3_RR3 to BrktBacktestPresetDelta(emptyTier, emptyTier, emptyTier),
                BrktPreset.ATR3_RR25 to BrktBacktestPresetDelta(emptyTier, emptyTier, emptyTier),
                BrktPreset.ATR3_RR225 to BrktBacktestPresetDelta(emptyTier, emptyTier, emptyTier),
                BrktPreset.ATR3_RR2 to BrktBacktestPresetDelta(low = lowDelta, med = lowDelta, high = lowDelta),
                BrktPreset.ATR3_RR175 to BrktBacktestPresetDelta(emptyTier, emptyTier, emptyTier),
                BrktPreset.ATR35_RR15 to BrktBacktestPresetDelta(emptyTier, emptyTier, emptyTier),
            ),
        )
        lateinit var panel: PanelState
        val view = BrktCoinView(
            coin = bulla,
            price = bulla.price,
            h1Candles = sampleCandles(bulla.price),
            d1Candles = sampleCandles(bulla.price, 86_400_000L),
            history = Read(sampleHistory),
            backtestDelta = delta,
            now = now,
        )
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            BrktCoinPanel(
                panel = panel,
                view = view,
                muted = false,
                watched = false,
                leverage = 5,
                onLeverage = {},
                actions = CoinActions({}, {}, {}, {}, {}),
            )
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.FULL)
        }
        compose.waitForIdle()
        // Scroll down to Setup win rate; default 3L+3S static HIGH count is 402 -> merged delta yields 403 trades.
        compose.onRoot().performTouchInput {
            swipe(
                start = Offset(centerX, bottom * 0.80f),
                end = Offset(centerX, bottom * 0.15f),
                durationMillis = 700,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithText("Setup win rate").assertIsDisplayed()
        compose.onNodeWithText("403 trades").assertIsDisplayed()
    }

    @Test
    fun `brkt coin preview dynamically measures content height without bottom gap across states and full round-trip`() {
        val fundedBulla = bulla.copy(
            funding = LiveFunding(rate = -0.0176, intervalHours = 1, nextTime = now + 24 * 60_000L),
        )
        lateinit var panel: PanelState
        var reportedPreview by mutableStateOf<Float?>(null)
        var view by mutableStateOf(
            BrktCoinView(
                coin = fundedBulla,
                price = fundedBulla.price,
                h1Candles = sampleCandles(fundedBulla.price),
                d1Candles = sampleCandles(fundedBulla.price, 86_400_000L),
                history = Read(sampleHistory),
                now = now,
                levelHints = BrktLevelHints(showSweep = true, showLower30d = false),
            ),
        )
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            BrktCoinPanel(
                panel = panel,
                view = view,
                muted = false,
                watched = false,
                leverage = 5,
                onLeverage = {},
                actions = CoinActions({}, {}, {}, {}, {}),
                onPreviewHeightChanged = { reportedPreview = it },
            )
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()

        val activeFullHeight = reportedPreview!!
        // Tighter than the old hardcoded 648 + 108 + 38 = 794dp constant by ~50dp.
        assertTrue(activeFullHeight in 720f..755f, "Active+levels+funding height was $activeFullHeight")
        val signalY = panel.y

        // Expanding to FULL and returning to PREVIEW must NOT pollute measured preview height with full-mode growth.
        compose.runOnIdle { panel.go(Place.FULL) }
        compose.waitForIdle()
        assertEquals(0f, panel.y, 0.5f)
        compose.runOnIdle { panel.go(Place.PREVIEW) }
        compose.waitForIdle()
        assertEquals(activeFullHeight, reportedPreview!!, 1.0f)
        assertEquals(signalY, panel.y, 1.0f)

        // Turning level hints OFF shrinks preview height dynamically by the removed level rows.
        compose.runOnIdle {
            view = view.copy(levelHints = BrktLevelHints(showSweep = false, showLower30d = false))
        }
        compose.waitForIdle()
        val noLevelsHeight = reportedPreview!!
        assertTrue(activeFullHeight - noLevelsHeight in 35f..65f, "Delta was ${activeFullHeight - noLevelsHeight}")

        // Waiting coin without confidence shrinks dramatically instead of leaving dead air at the bottom.
        compose.runOnIdle {
            view = view.copy(
                coin = siren.copy(confidence = null, levels = null, funding = null),
                price = siren.price,
            )
        }
        compose.waitForIdle()
        val waitingBareHeight = reportedPreview!!
        assertTrue(waitingBareHeight in 440f..480f, "Waiting bare height was $waitingBareHeight")
    }

    @Test
    fun `brkt results 6-row analytics KPIs seed CAGR from async botSettings and persist dropdown selection across Live and Backtest`() {
        var botSettings by mutableStateOf<BrktBotSettings?>(null)
        show {
            BrktResultsScreen(
                results = Read(
                    BrktResults(
                        atrMult = 3.0,
                        rr = 2.0,
                        breakEven = 0.34,
                        backtest = 0.39,
                        day = BrktPeriod(now, 0, 0, 0.0, 0.0, 0.60, null, 0, 0.0, emptyList(), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), emptyList()),
                        week = BrktPeriod(now, 0, 0, 0.0, 0.0, 0.60, null, 0, 0.0, emptyList(), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), emptyList()),
                        month = BrktPeriod(now, 0, 0, 0.0, 0.0, 0.60, null, 0, 0.0, emptyList(), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), emptyList()),
                        all = BrktPeriod(now, 0, 0, 0.0, 0.0, 0.60, null, 0, 0.0, emptyList(), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), Count(0, 0), emptyList()),
                        minConfidence = BrktConfidenceTier.MED,
                        allByTier = BrktTierBreakdown(),
                    ),
                ),
                now = now,
                initialBacktest = true,
                botSettings = botSettings,
            )
        }
        // Starts at default CAGR 1% before async botSettings loads.
        compose.onNodeWithText("Avg R / trade").assertIsDisplayed()
        compose.onNodeWithText("Avg hold").assertIsDisplayed()
        compose.onNodeWithText("Trades / week").assertIsDisplayed()
        compose.onNodeWithText("Sharpe").assertIsDisplayed()
        compose.onNodeWithText("CAGR 1%").assertIsDisplayed()
        compose.onNodeWithText("Calmar").assertIsDisplayed()

        // Async Firestore botSettings load with 2% PCT risk updates default CAGR tile seamlessly.
        compose.runOnIdle {
            botSettings = BrktBotSettings(riskMode = BotRiskMode.PCT, riskPct = 2.0)
        }
        compose.waitForIdle()
        compose.onNodeWithText("CAGR 2%").assertIsDisplayed()

        // Open CAGR dropdown -> pick CAGR (0.5% risk) -> verify subsequent botSettings update does NOT override user choice.
        compose.onNodeWithContentDescription("Return pace metric, CAGR (2% risk)").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("CAGR (0.5% risk)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("CAGR 0.5%").assertIsDisplayed()
        compose.runOnIdle {
            botSettings = BrktBotSettings(riskMode = BotRiskMode.PCT, riskPct = 1.5)
        }
        compose.waitForIdle()
        compose.onNodeWithText("CAGR 0.5%").assertIsDisplayed()

        // Switch to Avg / year (R) and verify all 4 extra rows render cleanly with zero forbidden punctuation.
        compose.onNodeWithContentDescription("Return pace metric, CAGR (0.5% risk)").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Avg / year (R)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("R / yr").assertIsDisplayed()
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Day WR").assertIsDisplayed()
        compose.onNodeWithText("Green months").assertIsDisplayed()
        compose.onNodeWithText("Green years").assertIsDisplayed()
        compose.onNodeWithText("Last lose streak").assertIsDisplayed()
        compose.onNodeWithText("Max lose streak").assertIsDisplayed()
        compose.onNodeWithText("Max losing days").assertIsDisplayed()
        compose.onNodeWithText("Deepest drop").assertIsDisplayed()
        compose.onNodeWithText("Max underwater").assertIsDisplayed()
        compose.onNodeWithText("Avg underwater").assertIsDisplayed()
        compose.onNodeWithText("vs Paper").assertIsDisplayed()
        compose.onNodeWithText("Fees + fund").assertIsDisplayed()
        compose.onNodeWithText("Skipped").assertIsDisplayed()
        assertNoForbiddenPunctuation()

        // Switching Backtest -> Live preserves the selected R / yr mode.
        compose.onNodeWithContentDescription("Results source, All (Recommended)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("R / yr").assertIsDisplayed()
    }

    @Test
    fun `backtest 6-row KPIs and CAGR dropdown render cleanly at 1_15x fontScale and empty Heatmap shows no trades message`() {
        show {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.15f)) {
                Column(Modifier.fillMaxSize()) {
                    BrktResultsScreen(
                        results = null,
                        now = now,
                        initialBacktest = true,
                    )
                }
            }
        }
        compose.onNodeWithText("Avg R / trade").assertIsDisplayed()
        compose.onNodeWithText("Sharpe").assertIsDisplayed()
        compose.onNodeWithText("CAGR 1%").assertIsDisplayed()
        compose.onNodeWithText("Calmar").assertIsDisplayed()
        compose.onNodeWithContentDescription("Return pace metric, CAGR (1% risk)").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("CAGR (1.5% risk)").assertIsDisplayed()
        compose.onNodeWithContentDescription("CAGR (1.5% risk)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("CAGR 1.5%").assertIsDisplayed()
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Last lose streak").assertIsDisplayed()
        compose.onNodeWithText("Max lose streak").assertIsDisplayed()
        compose.onNodeWithText("Max losing days").assertIsDisplayed()
        compose.onNodeWithText("Max underwater").assertIsDisplayed()
        compose.onNodeWithText("Avg underwater").assertIsDisplayed()
        assertNoForbiddenPunctuation()
    }

    @Test
    fun `backtest 0-trade custom range heatmap displays empty state instead of blank blocks`() {
        val emptyDays = emptyList<BrktDayBucket>()
        show {
            Column(Modifier.fillMaxSize()) {
                BrktPerformanceCard(
                    mode = BrktPerfMode.Heatmap,
                    gran = VisualGranularity.Month,
                    zoom = 1.0f,
                    curveSeries = buildCurveSeries(emptyList(), emptyList(), 0L, 0L),
                    curveState = CurveInteractionState(),
                    curveZone = java.time.ZoneOffset.UTC,
                    curveSameDay = false,
                    totalR = 0.0,
                    curveFromLabel = "",
                    curveToLabel = "",
                    days = emptyDays,
                    bars = emptyList(),
                    monthBlocks = emptyList(),
                    dayBlocks = emptyList(),
                    monthHeatScale = 18.0,
                    greenMo = 0,
                    totalMo = 0,
                    totalTrades = 0,
                    selection = null,
                    barSource = "Binance FULL",
                    onMode = {},
                    onGran = {},
                    onZoom = {},
                    onSelect = {},
                    onSelectRange = {},
                    onClear = {},
                    onExpand = {},
                )
            }
        }
        compose.onNodeWithText("No closed trades yet").assertIsDisplayed()
        compose.onNodeWithText("0 / 0 green").assertIsDisplayed()
    }
}
