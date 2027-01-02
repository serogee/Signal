package io.github.serogee.signal.ui.results

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import io.github.serogee.signal.data.BrktDailyStat
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.ClosedTrade
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.Period
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Results
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.V5BacktestData
import io.github.serogee.signal.data.V5BacktestDelta
import io.github.serogee.signal.data.V5BacktestListDelta
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Samples.at
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import io.github.serogee.signal.ui.brkt.v5SnapshotWindow
import io.github.serogee.signal.ui.symbolText
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** With the trades of the approved pictures, unified Live visuals, and 6y offline Backtest. */
class ResultsScreenTest : Screenshots() {
    private val won = 1.97
    private val lost = -1.05
    private val trades = listOf(
        ClosedTrade("PIPPINUSDT", Side.LONG, false, lost, at(2026, 12, 16, 10, 4)),
        ClosedTrade("TACUSDT", Side.SHORT, true, won, at(2026, 12, 16, 3, 12)),
        ClosedTrade("JTOUSDT", Side.SHORT, true, won, at(2026, 12, 15, 18, 47)),
        ClosedTrade("ENAUSDT", Side.SHORT, false, lost, at(2026, 12, 13, 13, 20)),
    )

    private val monthDaily = listOf(
        BrktDailyStat("2026-11-24", -1.05, 0, 1),
        BrktDailyStat("2026-11-28", 1.97, 1, 0),
        BrktDailyStat("2026-12-03", -1.05, 0, 1),
        BrktDailyStat("2026-12-06", 1.97, 1, 0),
        BrktDailyStat("2026-12-10", 0.92, 1, 1),
        BrktDailyStat("2026-12-13", -1.05, 0, 1),
        BrktDailyStat("2026-12-15", 1.97, 1, 0),
        BrktDailyStat("2026-12-16", 0.92, 1, 1),
    )

    private val allDaily = listOf(
        BrktDailyStat("2026-10-12", -1.05, 0, 1),
        BrktDailyStat("2026-10-19", -1.05, 0, 1),
        BrktDailyStat("2026-11-04", 1.97, 1, 0),
        BrktDailyStat("2026-11-11", 1.97, 1, 0),
    ) + monthDaily

    private fun period(
        order: String,
        from: Long,
        orders: Int,
        splits: List<Count>,
        daily: List<BrktDailyStat> = emptyList(),
    ): Period {
        var sum = 0.0
        var high = 0.0
        var drop = 0.0
        val curve = order.map { result ->
            sum += if (result == 'W') won else lost
            high = maxOf(high, sum)
            drop = minOf(drop, sum - high)
            sum.toFloat()
        }
        return Period(
            from = from,
            won = order.count { it == 'W' },
            trades = order.length,
            r = sum,
            dollars = sum * 0.4,
            risk = 0.4,
            orders = orders,
            triggered = order.length,
            losingStreak = order.split('W').maxOf { it.length },
            deepestDrop = drop,
            curve = curve,
            shorts = splits[0],
            longs = splits[1],
            volatile = splits[2],
            spike = splits[3],
            watched = splits[4],
            recent = trades.take(order.length),
            daily = daily,
        )
    }

    private val month = "LWLLWLWLLLLLWWLWLLWLWWLLWLWWL"
    private val allOrder = "WLLWLWLWWLLWLWLLWLW" + month
    private val results = Results(
        bigger = "15m",
        breakEven = 0.3477,
        backtest = 0.41,
        day = period(
            month.takeLast(2),
            at(2026, 12, 16, 0, 0),
            4,
            listOf(Count(1, 1), Count(0, 1), Count(0, 1), Count(1, 1), Count(0, 1)),
            daily = monthDaily.takeLast(1),
        ),
        week = period(
            month.takeLast(7),
            at(2026, 12, 9, 14, 41),
            12,
            listOf(Count(2, 5), Count(1, 2), Count(1, 4), Count(2, 3), Count(1, 3)),
            daily = monthDaily.takeLast(4),
        ),
        month = period(
            month,
            at(2026, 11, 16, 14, 41),
            46,
            listOf(Count(7, 16), Count(5, 13), Count(5, 15), Count(7, 14), Count(4, 11)),
            daily = monthDaily,
        ),
        all = period(
            allOrder,
            at(2026, 10, 12, 8, 0),
            74,
            listOf(Count(12, 26), Count(8, 22), Count(9, 25), Count(11, 23), Count(5, 14)),
            daily = allDaily,
        ),
    )

    private fun showResults(
        results: Results?,
        settings: Settings = Settings(),
        initialBacktest: Boolean = false,
        backtestDelta: V5BacktestDelta? = null,
        loadSnapshotCandles: suspend (String, String, Long, Long) -> List<Candle> = { _, _, _, _ -> emptyList() },
    ) = show {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                ResultsScreen(
                    results = Read(results),
                    now = Samples.now,
                    strategy = Strategy.V5,
                    onSwitchStrategy = {},
                    settings = settings,
                    initialBacktest = initialBacktest,
                    backtestDelta = backtestDelta,
                    loadSnapshotCandles = loadSnapshotCandles,
                )
            }
            BottomBar(Tab.Results) {}
        }
    }

    private fun syntheticCandles(
        entry: Double,
        exitPrice: Double,
        start: Long,
        end: Long,
        stepMs: Long,
        count: Int = 40,
    ): List<Candle> = List(count) { i ->
        val t = start + ((end - start).coerceAtLeast(stepMs) * i) / count.coerceAtLeast(1)
        val frac = i.toDouble() / (count - 1).coerceAtLeast(1)
        val mid = entry + (exitPrice - entry) * frac
        val wave = (if (i % 2 == 0) 1.0 else -1.0) * entry * 0.004
        val open = mid - wave * 0.5
        val close = mid + wave * 0.5
        Candle(t, open, maxOf(open, close) * 1.006, minOf(open, close) * 0.994, close)
    }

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
    fun `the approved results`() {
        showResults(results)
        compare("results-month")
        assertNoForbiddenPunctuation()
        assertEquals(0, compose.onAllNodesWithText("Forward health").fetchSemanticsNodes().size)
        compose.onNodeWithText("1m / 15m, 4% / 8%").assertIsDisplayed()
        compose.onNodeWithText("Default 2+2").assertIsDisplayed()
        compose.onNodeWithText("Performance").assertIsDisplayed()
        compose.onNodeWithText("Week").performClick()
        compare("results-week")
        compose.onNodeWithText("Day").performClick()
        compare("results-day")
    }

    @Test
    fun `v5 live supports All span, Heatmap, Bars, tap filter, and full-screen expanded tray`() {
        showResults(results)
        compose.onNodeWithText("All").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Green months").assertIsDisplayed()
        compose.onNodeWithText("2 / 3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Less stats").performClick()
        compose.waitForIdle()

        // Switch Performance card to Heatmap (Sunday-start Day, latest week on top).
        compose.onNodeWithContentDescription("Heatmap").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Latest week on top + Wk").assertIsDisplayed()
        compose.onNodeWithText("Wk").assertIsDisplayed()
        compare("results-live-heatmap")
        assertNoForbiddenPunctuation()

        // Expand Live Heatmap full-screen and tap Dec 16 to inspect matching trades inline.
        compose.onNodeWithContentDescription("Expand visuals").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Live Heatmap").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("2026-12-16").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("PIPPINUSDT.P").let { it[it.fetchSemanticsNodes().lastIndex] }.assertIsDisplayed()
        compose.onAllNodesWithText("TACUSDT.P").let { it[it.fetchSemanticsNodes().lastIndex] }.assertIsDisplayed()
        compare("results-live-expanded")
        assertNoForbiddenPunctuation()

        // Clear filter and collapse overlay cleanly.
        compose.onAllNodesWithContentDescription("Clear filter").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close expanded view").performClick()
        compose.waitForIdle()

        // Switch Performance card to Bars and verify zoom control.
        compose.onNodeWithContentDescription("Bars").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("100%").assertIsDisplayed()
    }

    @Test
    fun `v5 backtest shows 2+2 and 2+1 newest-first heatmaps, expanded viewer, and bars`() {
        showResults(results, initialBacktest = true)
        compose.onNodeWithText("Binance 2021 to 2026, 1m / 15m, 4% / 8%").assertIsDisplayed()
        compose.onNodeWithText("Settling").assertIsDisplayed()
        compose.onNodeWithText("Forward health").assertIsDisplayed()
        compose.onNodeWithText("Last 100").assertIsDisplayed()
        compose.onNodeWithText("Since cutoff").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Too early").assertIsDisplayed()
        compose.onNodeWithText("Last 100").performClick()
        compose.waitForIdle()
        compare("results-backtest-month")
        assertNoForbiddenPunctuation()

        // Expand More stats to verify Green months / Green years across 2+2 and 2+1 lists.
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("37 / 72").assertIsDisplayed()
        compose.onNodeWithText("4 / 6").assertIsDisplayed()

        // Open floating List dropdown, verify Current badge, switch to 2+1 list (41 / 72), then back to 2+2 list.
        compose.onNodeWithContentDescription("List filter, 2+2 list").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Current").assertIsDisplayed()
        compose.onNodeWithContentDescription("2+1 list").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("41 / 72").assertIsDisplayed()
        compose.onNodeWithText("Above 35%").assertIsDisplayed()
        compose.onNodeWithContentDescription("List filter, 2+1 list").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("2+2 list").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Less stats").performClick()
        compose.waitForIdle()

        // Open Range Picker sheet briefly and dismiss cleanly.
        compose.onNodeWithContentDescription("Custom date range").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Backtest range").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Close range picker").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()

        // Slow scroll to bring Performance card below Forward health into view.
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, bottom * 0.78f), Offset(centerX, bottom * 0.20f), durationMillis = 800)
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Q4 2026 (Oct to Dec)").assertIsDisplayed()

        // Switch to Day Heatmap (defaults to 2026, latest week on top).
        compose.onNodeWithContentDescription("Day").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Dec 2026").assertIsDisplayed()
        compose.onNodeWithText("Wk").assertIsDisplayed()
        compare("results-backtest-day")
        assertNoForbiddenPunctuation()

        // Expand V5 Backtest Day Heatmap full-screen and collapse cleanly.
        compose.onNodeWithContentDescription("Expand visuals").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("V5 Heatmap").assertIsDisplayed()
        compare("results-backtest-expanded")
        assertNoForbiddenPunctuation()
        compose.onNodeWithContentDescription("Close expanded view").performClick()
        compose.waitForIdle()

        // Switch to R bars and verify zoom step (disambiguate Reset zoom 100% from Forward health axis).
        compose.onNodeWithContentDescription("Bars").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("R bars chart").assertIsDisplayed()
        compose.onNodeWithContentDescription("Zoom in").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("150%").assertIsDisplayed()
        compose.onNode(hasContentDescription("Reset zoom") and hasText("100%")).assertDoesNotExist()
        compose.onNodeWithContentDescription("Reset zoom").performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("Reset zoom") and hasText("100%")).assertIsDisplayed()
    }

    @Test
    fun `v5 backtest opens trade snapshot sheet with auto interval and no confidence strip`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val latest = V5BacktestData.load(context).list22.closedTrades.last()
        val (expectedInterval, _, _) = v5SnapshotWindow(latest.openedAt, latest.closedAt)
        val stepMs = when (expectedInterval) {
            "1m" -> 60_000L
            "5m" -> 5 * 60_000L
            else -> 15 * 60_000L
        }
        val exitPrice = if (latest.exitWon) latest.takeProfit else latest.stopLoss
        var requestedInterval: String? = null
        showResults(
            results = results,
            initialBacktest = true,
            loadSnapshotCandles = { _, interval, start, end ->
                requestedInterval = interval
                syntheticCandles(latest.entry, exitPrice, start, end, stepMs)
            },
        )

        // Expand heatmap and filter Q4 2026 so the newest closed trade is immediately clickable in the tray.
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, bottom * 0.78f), Offset(centerX, bottom * 0.20f), durationMillis = 800)
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Expand visuals").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Q4 2026 (Oct to Dec)").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        val trayMatches = compose.onAllNodesWithText(symbolText(latest.symbol).text)
        trayMatches[trayMatches.fetchSemanticsNodes().lastIndex].performClick()
        compose.waitForIdle()

        assertEquals(expectedInterval, requestedInterval)
        compose.onNodeWithText("Backtest, UTC").assertIsDisplayed()
        compose.onNodeWithText(expectedInterval).assertIsDisplayed()
        compose.onNodeWithText("Price R").assertIsDisplayed()
        compose.onNodeWithText("Funding R").assertIsDisplayed()
        compose.onNodeWithText("Net R").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("L/S").fetchSemanticsNodes().size)
        assertTrue(compose.onAllNodesWithContentDescription("${latest.symbol} trade snapshot chart").fetchSemanticsNodes().isNotEmpty())
        assertNoForbiddenPunctuation()
        compare("v5-trade-snapshot")

        compose.onAllNodesWithContentDescription("Close snapshot").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close expanded view").performClick()
        compose.waitForIdle()
    }

    @Test
    fun `v5SnapshotWindow selects 1m, 5m, or 15m based on hold duration`() {
        val hour = 3_600_000L
        assertEquals("1m", v5SnapshotWindow(0L, 12L * hour).first)
        assertEquals("5m", v5SnapshotWindow(0L, 13L * hour).first)
        assertEquals("5m", v5SnapshotWindow(0L, 60L * hour).first)
        assertEquals("15m", v5SnapshotWindow(0L, 61L * hour).first)
    }

    @Test
    fun `v5 backtest shows Synced badge when delta is present`() {
        val delta = V5BacktestDelta(
            throughDate = LocalDate.of(2026, 12, 23),
            updatedAt = Samples.now,
            list22 = V5BacktestListDelta(maxDd = 130.15, days = emptyList(), trades = emptyList()),
            list21 = V5BacktestListDelta(maxDd = 110.87, days = emptyList(), trades = emptyList()),
        )
        showResults(results, initialBacktest = true, backtestDelta = delta)
        compose.onNodeWithText("Synced").assertIsDisplayed()
    }

    @Test
    fun `v5 backtest defaults to user active 2+1 spike setting`() {
        showResults(results, settings = Settings(spikeCoins = 1), initialBacktest = true)
        compose.onNodeWithText("1,013 of 2,764 won").assertIsDisplayed()
        compose.onNodeWithText("+150.5R").assertIsDisplayed()
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("41 / 72").assertIsDisplayed()
    }

    @Test
    fun `no results yet`() {
        showResults(null)
        compare("results-empty")
    }

    @Test
    fun `no trades yet`() {
        val none = period("", at(2026, 12, 16, 0, 0), 2, List(5) { Count(0, 0) })
        showResults(results.copy(month = none))
        compare("results-no-trades")
        compose.onNodeWithContentDescription("View 6y Backtest").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("37 / 72").assertIsDisplayed()
    }

    @Test
    fun `other settings have no backtest, and other risks have no single 1R`() {
        showResults(results.copy(backtest = null, month = results.month.copy(risk = null, dollars = -1.2, r = -3.0)))
        compose.onNodeWithText("−$1.20").assertIsDisplayed()
        compose.onNodeWithText("Backtest 41%").assertDoesNotExist()
    }

    @Test
    fun `v5 live and backtest render 5-row analytics KPIs with persistent CAGR dropdown`() {
        showResults(results, initialBacktest = true)
        compose.onNodeWithText("Avg R / trade").assertIsDisplayed()
        compose.onNodeWithText("Avg hold").assertIsDisplayed()
        compose.onNodeWithText("Trades / week").assertIsDisplayed()
        compose.onNodeWithText("Sharpe").assertIsDisplayed()
        compose.onNodeWithText("CAGR 1%").assertIsDisplayed()
        compose.onNodeWithText("Calmar").assertIsDisplayed()

        // Open CAGR dropdown -> pick CAGR (1.5% risk) -> verify label updates cleanly in place.
        compose.onNodeWithContentDescription("Return pace metric, CAGR (1% risk)").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("CAGR (1.5% risk)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("CAGR 1.5%").assertIsDisplayed()

        // Expand More stats: verify V5 5-row layout (Rows 3-5 present, Bot Row 6 omitted).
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
        assertEquals(0, compose.onAllNodesWithText("vs Paper").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Fees + fund").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Skipped").fetchSemanticsNodes().size)
        assertNoForbiddenPunctuation()

        // Switch Backtest -> Live and verify CAGR 1.5% selection persists across modes.
        compose.onNodeWithContentDescription("Live").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("CAGR 1.5%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Return pace metric, CAGR (1.5% risk)").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Avg / month (R)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("R / mo").assertIsDisplayed()
    }
}
