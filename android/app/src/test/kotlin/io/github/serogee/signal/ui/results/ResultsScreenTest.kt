package io.github.serogee.signal.ui.results

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import io.github.serogee.signal.data.BrktDailyStat
import io.github.serogee.signal.data.ClosedTrade
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.Period
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Results
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Samples.at
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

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
                )
            }
            BottomBar(Tab.Results) {}
        }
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
        compose.onNodeWithText("Green months").assertIsDisplayed()
        compose.onNodeWithText("2 / 3").assertIsDisplayed()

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
        compose.onNodeWithText("Above 35%").assertIsDisplayed()
        compose.onNodeWithText("37 / 72").assertIsDisplayed()
        compose.onNodeWithText("4 / 6").assertIsDisplayed()
        compose.onNodeWithContentDescription("Q4 2026 (Oct to Dec)").assertIsDisplayed()
        compose.onAllNodesWithText("Q4").fetchSemanticsNodes().let { assertEquals(6, it.size) }
        compare("results-backtest-month")
        assertNoForbiddenPunctuation()

        // Switch list size to 2+1 list (38 / 72 green months), then back to 2+2 list.
        compose.onNodeWithContentDescription("2+1 list").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("38 / 72").assertIsDisplayed()
        compose.onNodeWithContentDescription("2+2 list").performClick()
        compose.waitForIdle()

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

        // Switch to R bars and verify zoom step.
        compose.onNodeWithContentDescription("Bars").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("R bars").assertIsDisplayed()
        compose.onNodeWithContentDescription("Zoom in").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("150%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Reset zoom").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("100%").assertIsDisplayed()
    }

    @Test
    fun `v5 backtest defaults to user active 2+1 spike setting`() {
        showResults(results, settings = Settings(spikeCoins = 1), initialBacktest = true)
        compose.onNodeWithText("38 / 72").assertIsDisplayed()
        compose.onNodeWithText("1,006 of 2,738 won").assertIsDisplayed()
        compose.onNodeWithText("+150.6R").assertIsDisplayed()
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
        compose.onNodeWithText("37 / 72").assertIsDisplayed()
    }

    @Test
    fun `other settings have no backtest, and other risks have no single 1R`() {
        showResults(results.copy(backtest = null, month = results.month.copy(risk = null, dollars = -1.2, r = -3.0)))
        compose.onNodeWithText("−$1.20").assertIsDisplayed()
        compose.onNodeWithText("Backtest 41%").assertDoesNotExist()
    }
}
