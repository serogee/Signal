package io.github.serogee.signal.ui.results

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.serogee.signal.data.ClosedTrade
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.Period
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Results
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Samples.at
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import kotlin.test.Test

/** With the trades of the approved pictures. */
class ResultsScreenTest : Screenshots() {
    private val won = 1.97
    private val lost = -1.05
    private val trades = listOf(
        ClosedTrade("PIPPINUSDT", Side.LONG, false, lost, at(2026, 12, 16, 10, 4)),
        ClosedTrade("TACUSDT", Side.SHORT, true, won, at(2026, 12, 16, 3, 12)),
        ClosedTrade("JTOUSDT", Side.SHORT, true, won, at(2026, 12, 15, 18, 47)),
        ClosedTrade("ENAUSDT", Side.SHORT, false, lost, at(2026, 12, 13, 13, 20)),
    )

    private fun period(order: String, from: Long, orders: Int, splits: List<Count>): Period {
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
        )
    }

    private val month = "LWLLWLWLLLLLWWLWLLWLWWLLWLWWL"
    private val results = Results(
        "15m",
        0.3477,
        0.41,
        period(
            month.takeLast(2),
            at(2026, 12, 16, 0, 0),
            4,
            listOf(Count(1, 1), Count(0, 1), Count(0, 1), Count(1, 1), Count(0, 1)),
        ),
        period(
            month.takeLast(7),
            at(2026, 12, 9, 14, 41),
            12,
            listOf(Count(2, 5), Count(1, 2), Count(1, 4), Count(2, 3), Count(1, 3)),
        ),
        period(
            month,
            at(2026, 11, 16, 14, 41),
            46,
            listOf(Count(7, 16), Count(5, 13), Count(5, 15), Count(7, 14), Count(4, 11)),
        ),
    )

    private fun showResults(results: Results?) = show {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                ResultsScreen(Read(results), Samples.now, strategy = Strategy.V5, onSwitchStrategy = {})
            }
            BottomBar(Tab.Results) {}
        }
    }

    @Test
    fun `the approved results`() {
        showResults(results)
        compare("results-month")
        compose.onNodeWithText("Week").performClick()
        compare("results-week")
        compose.onNodeWithText("Day").performClick()
        compare("results-day")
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
    }

    @Test
    fun `other settings have no backtest, and other risks have no single 1R`() {
        showResults(results.copy(backtest = null, month = results.month.copy(risk = null, dollars = -1.2, r = -3.0)))
        compose.onNodeWithText("−$1.20").assertIsDisplayed()
        compose.onNodeWithText("Backtest 41%").assertDoesNotExist()
    }
}
