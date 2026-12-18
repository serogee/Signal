package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import io.github.serogee.signal.data.BrktAlert
import io.github.serogee.signal.data.BrktAlertType
import io.github.serogee.signal.data.BrktClosedTrade
import io.github.serogee.signal.data.BrktCoin
import io.github.serogee.signal.data.BrktHistory
import io.github.serogee.signal.data.BrktLive
import io.github.serogee.signal.data.BrktPastSignal
import io.github.serogee.signal.data.BrktPeriod
import io.github.serogee.signal.data.BrktResults
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.PickedCoin
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Scan
import io.github.serogee.signal.data.ScannedCoin
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Samples.at
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.StrategyPickerSheet
import io.github.serogee.signal.ui.Tab
import io.github.serogee.signal.ui.coins.CoinActions
import io.github.serogee.signal.ui.coins.PanelState
import io.github.serogee.signal.ui.coins.Place
import io.github.serogee.signal.ui.scan.forStrategy
import io.github.serogee.signal.ui.theme.Colors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class BrktScreensTest : Screenshots() {
    private val now = at(2026, 12, 18, 9, 14)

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
    )

    private val pippin = BrktCoin(
        symbol = "PIPPINUSDT",
        kind = Kind.VOLATILE,
        status = BrktStatus.WAITING,
        side = null,
        price = 0.0418,
        prevHigh = 0.0456,
        prevLow = 0.0362,
        atrSlPct = 0.072,
        slPct = 0.072,
        tpPct = 0.144,
        posUsd = 8.33,
        entry = 0.0,
        stopLoss = 0.0,
        takeProfit = 0.0,
        openedAt = null,
        decimals = 4,
        tick = 0.0001,
        chart = 1,
    )

    private val ena = BrktCoin(
        symbol = "ENAUSDT",
        kind = Kind.WATCHED,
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
        coins = listOf(bulla, siren, pippin, ena),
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
            BrktPastSignal(Side.SHORT, 0.02420, 0.084, at(2026, 12, 18, 9, 0), null, null, null),
            BrktPastSignal(Side.SHORT, 0.02815, 0.091, at(2026, 12, 15, 9, 0), true, at(2026, 12, 16, 18, 0), 1.98),
            BrktPastSignal(Side.LONG, 0.02190, 0.075, at(2026, 12, 12, 10, 0), false, at(2026, 12, 12, 23, 0), -1.03),
            BrktPastSignal(Side.SHORT, 0.03140, 0.102, at(2026, 11, 28, 9, 0), true, at(2026, 11, 30, 6, 0), 1.97),
            BrktPastSignal(Side.LONG, 0.02650, 0.068, at(2026, 11, 14, 11, 0), false, at(2026, 11, 15, 3, 0), -1.02),
        ),
    )

    private fun assertNoForbiddenPunctuation() {
        val texts = compose.onRoot().fetchSemanticsNode().let { root ->
            buildList {
                fun walk(node: androidx.compose.ui.semantics.SemanticsNode) {
                    node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.forEach { add(it.text) }
                    node.children.forEach(::walk)
                }
                walk(root)
            }
        }
        for (text in texts) {
            assertFalse('\u00B7' in text, "Found middle dot in UI text: $text")
            assertFalse('\u2014' in text, "Found em dash in UI text: $text")
        }
    }

    @Test
    fun `brkt coins screen shows neutral range bars, L right of low price, and in-trade bar`() {
        val events = mutableListOf<String>()
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktCoinsScreen(
                        live = Read(live),
                        now = now,
                        watched = listOf("ENAUSDT"),
                        muted = emptySet(),
                        onTouch = {},
                        onOpen = { events += it.symbol },
                        onAdd = { events += "add" },
                        otherActivity = Colors.Green,
                        onSwitchStrategy = { events += "switch" },
                    )
                }
                BottomBar(Tab.Coins) {}
            }
        }
        compare("brkt-coins")
        assertNoForbiddenPunctuation()
        compose.onNodeWithText("0.00925 L").assertIsDisplayed()
        compose.onNodeWithText("H 0.02022").assertIsDisplayed()
        compose.onNodeWithText("1 open").assertIsDisplayed()
        compose.onNodeWithText("1h close").assertIsDisplayed()
        compose.onNodeWithContentDescription("Switch strategy, Brkt").performClick()
        compose.onNodeWithText("BULLAUSDT.P").performClick()
        compose.onNodeWithText("Add coin").performClick()
        assertEquals(listOf("switch", "BULLAUSDT", "add"), events)
    }

    @Test
    fun `brkt coins screen shows BTC 30d when rise filter is enabled and max open cap`() {
        val capped = live.copy(btcRiseFilter = true, maxOpen = 3, blockedBy = setOf(MarketChange.Btc30), longsBlocked = true)
        show {
            BrktCoinsScreen(
                live = Read(capped),
                now = now,
                watched = listOf("ENAUSDT"),
                muted = emptySet(),
                onTouch = {},
                onOpen = {},
                onAdd = {},
                onSwitchStrategy = {},
            )
        }
        compose.onNodeWithText("BTC 30d").assertIsDisplayed()
        compose.onNodeWithText("1 / 3 open").assertIsDisplayed()
        compose.onNodeWithText("Shorts only").assertIsDisplayed()
    }

    @Test
    fun `brkt coin panel preview, enter now toggle, leverage calculator, and expanded history`() {
        lateinit var panel: PanelState
        var leverage by mutableIntStateOf(5)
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
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktCoinsScreen(Read(live), now, listOf("ENAUSDT"), emptySet(), {}, {}, {}, onSwitchStrategy = {})
                }
                BottomBar(Tab.Coins) {}
            }
            val actions = CoinActions({}, {}, { copied += it }, {}, {})
            BrktCoinPanel(panel, view, muted = false, watched = false, leverage = leverage, onLeverage = { leverage = it }, actions = actions)
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()
        compare("brkt-panel")
        assertNoForbiddenPunctuation()
        compose.onNodeWithText("Stop 8.4%").assertIsDisplayed()
        compose.onNodeWithText("Target 16.8%").assertIsDisplayed()
        compose.onNodeWithText("Risk $0.60").assertIsDisplayed()
        compose.onNodeWithText("Liquidation 18%").assertIsDisplayed()
        compose.onAllNodesWithText("24h Breakout").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        compose.onAllNodesWithText("3x ATR").fetchSemanticsNodes().let { assertEquals(0, it.size) }

        compose.onNodeWithContentDescription("Copy entry, 0.02420").performClick()
        compose.onNodeWithContentDescription("Copy put in (margin), $1.43").performClick()
        compose.onNodeWithContentDescription("Copy order size, $7.14").performClick()
        assertEquals(listOf("0.02420", "1.43", "7.14"), copied)
        compose.mainClock.advanceTimeBy(2_100L)
        compose.waitForIdle()

        // Stepping leverage to 10x drops approx liquidation to 9%, turning danger state red.
        compose.onNodeWithContentDescription("Raise leverage").performClick()
        compose.onNodeWithContentDescription("Raise leverage").performClick()
        assertEquals(10, leverage)
        compose.onNodeWithText("Liquidation 9%").assertIsDisplayed()

        // Toggle Enter now within the 60-minute window.
        compose.onNodeWithContentDescription("Enter now").performClick()
        compose.onNodeWithContentDescription("Copy entry now, 0.02410").assertIsDisplayed()
        compare("brkt-panel-enter-now")

        // Past 60 minutes locks Enter now.
        compose.runOnIdle { view = view.copy(now = now + 65 * 60_000L) }
        compose.onNodeWithContentDescription("Enter now, locked").assertIsNotEnabled()

        // Expand into full screen and verify 1d toggle + Coin History.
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
        compare("brkt-full-history")
        compose.onNodeWithText("Win rate").assertIsDisplayed()
        compose.onNodeWithText("Break-even 34%").assertIsDisplayed()
        compose.onNodeWithText("8.4% SL").assertIsDisplayed()
    }

    @Test
    fun `brkt results screen shows avg stop, 34 percent break-even, and trade stop percent`() {
        val trades = listOf(
            BrktClosedTrade("BULLAUSDT", Side.SHORT, true, 1.98, 0.084, at(2026, 12, 18, 8, 0)),
            BrktClosedTrade("SIRENUSDT", Side.LONG, false, -1.03, 0.120, at(2026, 12, 17, 15, 0)),
            BrktClosedTrade("PIPPINUSDT", Side.SHORT, true, 1.96, 0.072, at(2026, 12, 16, 21, 0)),
            BrktClosedTrade("ENAUSDT", Side.SHORT, false, -1.02, 0.065, at(2026, 12, 15, 11, 0)),
        )
        val period = BrktPeriod(
            from = at(2026, 11, 18, 9, 0),
            won = 11,
            trades = 26,
            r = 6.4,
            dollars = 3.84,
            risk = 0.60,
            avgStopPct = 0.084,
            losingStreak = 4,
            deepestDrop = -4.2,
            curve = listOf(-1.0f, -2.0f, 0.0f, -1.0f, 1.0f, 3.0f, 2.0f, 4.0f, 3.0f, 5.0f, 6.4f),
            shorts = Count(8, 16),
            longs = Count(3, 10),
            volatile = Count(9, 21),
            spike = Count(0, 0),
            watched = Count(2, 5),
            recent = trades,
        )
        val results = BrktResults(
            atrMult = 3.0,
            rr = 2.0,
            breakEven = 0.342,
            backtest = 0.374,
            day = period.copy(won = 1, trades = 2, r = 0.95, dollars = 0.57, recent = trades.take(2)),
            week = period.copy(won = 4, trades = 9, r = 2.8, dollars = 1.68, recent = trades),
            month = period,
        )
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktResultsScreen(Read(results), now, onSwitchStrategy = {})
                }
                BottomBar(Tab.Results) {}
            }
        }
        compare("brkt-results")
        assertNoForbiddenPunctuation()
        compose.onNodeWithText("1h, 3x ATR").assertIsDisplayed()
        compose.onNodeWithText("Avg stop").assertIsDisplayed()
        compose.onNodeWithText("8.4%").assertIsDisplayed()
        compose.onNodeWithText("Break-even 34%").assertIsDisplayed()
        compose.onNodeWithText("Backtest 37%").assertIsDisplayed()
        compose.onNodeWithText("+$3.84 (1R = $0.60)").assertIsDisplayed()
        compose.onNodeWithText("8.4% SL").assertIsDisplayed()
    }

    @Test
    fun `brkt alerts screen groups breakout alerts cleanly`() {
        val alerts = listOf(
            BrktAlert(
                id = "1",
                number = 3,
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
            ),
            BrktAlert(
                id = "2",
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
            ),
            BrktAlert(
                id = "3",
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
                text = "BULLA, SIREN, PIPPIN",
                decimals = 0,
            ),
        )
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktAlertsScreen(alerts, now, onSwitchStrategy = {})
                }
                BottomBar(Tab.Alerts) {}
            }
        }
        compare("brkt-alerts")
        assertNoForbiddenPunctuation()
        compose.onNodeWithText("Breakout entry, SL 8.4%, $7.14").assertIsDisplayed()
        compose.onNodeWithText("Target hit").assertIsDisplayed()
        compose.onNodeWithText("+1.98R").assertIsDisplayed()
    }

    @Test
    fun `strategy picker switches between V5 and Brkt`() {
        var picked by mutableStateOf<Strategy?>(null)
        show {
            BrktCoinsScreen(Read(live), now, listOf("ENAUSDT"), emptySet(), {}, {}, {}, onSwitchStrategy = {})
            StrategyPickerSheet(
                current = Strategy.BRKT,
                v5Summary = "1 ready, 1 open",
                brktSummary = "1 triggered, 1 open",
                onPick = { picked = it },
                onClose = {},
            )
        }
        compare("strategy-picker")
        assertNoForbiddenPunctuation()
        compose.onNodeWithContentDescription("Switch to V5").performClick()
        assertEquals(Strategy.V5, picked)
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
}
