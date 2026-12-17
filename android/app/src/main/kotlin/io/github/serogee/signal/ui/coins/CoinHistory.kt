package io.github.serogee.signal.ui.coins

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.History
import io.github.serogee.signal.data.PastSignal
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.pastTime
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.shortTime
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import java.time.ZoneId
import kotlin.math.roundToInt

/** The finished signals of one period. */
data class WinRate(val won: Int, val total: Int) {
    val percent get() = if (total == 0) null else wholePercent(won.toDouble() / total)
}

private const val DAY = 86_400_000L

/** The periods with their first moment: since the last daily list, at midnight UTC, and then whole days back. */
fun winRatePeriods(now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, Long>> {
    val list = now - now % DAY
    return listOf(shortTime(list, zone) to list) + listOf(7, 30, 90, 365).map { "${it}d" to now - it * DAY }
}

fun wholePercent(share: Double) = (share * 100).roundToInt()

/** A signal belongs to the period in which it was triggered, once it has ended. */
fun winRate(signals: List<PastSignal>, since: Long): WinRate {
    val ended = signals.filter { it.won != null && it.time >= since }
    return WinRate(ended.count { it.won == true }, ended.size)
}

/** Green above break-even and red below it. Gray without signals, or at the same whole percent. */
fun winRateColor(percent: Int?, breakEven: Int): Color = when {
    percent == null || percent == breakEven -> Colors.Muted
    percent > breakEven -> Colors.Green
    else -> Colors.Red
}

/** Win rates and past signals, below the checks of the full view. */
fun LazyListScope.coinHistory(read: Read<History>?, decimals: Int, now: Long, modifier: Modifier) {
    if (read == null) return
    item { WinRates(read.value, now, modifier) }
    items(read.value?.signals.orEmpty()) { SignalRow(it, decimals, now, modifier) }
}

@Composable
private fun WinRates(history: History?, now: Long, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(20.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt("Win rate", Modifier.semantics { heading() }, weight = FontWeight.SemiBold)
            if (history != null) {
                val text = buildAnnotatedString {
                    append("Break-even ")
                    withStyle(SpanStyle(Colors.Text)) { append("${wholePercent(history.breakEven)}%") }
                }
                Txt(text, size = 12, color = Colors.Muted)
            }
        }
        if (history == null) {
            // The first replay of a coin takes the server up to a few minutes.
            Txt("The server is still counting", Modifier.padding(top = 6.dp), 12, Colors.Muted)
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            for ((name, since) in winRatePeriods(now)) {
                val rate = winRate(history.signals, since)
                val color = winRateColor(rate.percent, wholePercent(history.breakEven))
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    Txt(name, size = 12, color = Colors.Muted, lineHeight = 15.0 / 12)
                    val percent = rate.percent?.let { "$it%" } ?: "–"
                    Txt(percent, size = 15, color = color, weight = FontWeight.SemiBold, lineHeight = 19.0 / 15)
                    Txt("${rate.won} of ${rate.total}", size = 11, color = Colors.Muted, lineHeight = 14.0 / 11)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.height(24.dp)) {
            Txt("Signals", Modifier.semantics { heading() }, weight = FontWeight.SemiBold)
        }
        if (history.signals.isEmpty()) Txt("None in the past year", size = 13, color = Colors.Muted)
    }
}

@Composable
private fun SignalRow(signal: PastSignal, decimals: Int, now: Long, modifier: Modifier) {
    Column(modifier.padding(horizontal = 16.dp).semantics(mergeDescendants = true) {}) {
        Row(Modifier.fillMaxWidth().heightIn(min = 43.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            when (signal.won) {
                true -> IconView(Icon.Check, 18, Colors.Green, 2.7, label = "Won")
                false -> IconView(Icon.Cross, 18, Colors.Red, 2.7, label = "Lost")
                null -> IconView(Icon.Clock, 18, Colors.Muted, 2, label = "Open")
            }
            SideTag(signal.side)
            Txt(price(signal.entry, decimals), Modifier.weight(1f), weight = FontWeight.SemiBold)
            Column(horizontalAlignment = Alignment.End) {
                if (signal.won == null) {
                    Txt("Open", size = 13, color = Colors.Muted, weight = FontWeight.Medium, lineHeight = 16.0 / 13)
                } else if (signal.closedAt != null) {
                    Txt(duration(signal.closedAt - signal.time), size = 13, weight = FontWeight.Medium, lineHeight = 16.0 / 13)
                }
                Txt(pastTime(signal.time, now), size = 11.5, color = Colors.Muted, lineHeight = 16.0 / 11.5)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
    }
}
