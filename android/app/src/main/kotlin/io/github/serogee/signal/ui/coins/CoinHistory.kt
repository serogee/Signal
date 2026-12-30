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
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.brkt.BrktGroupedItem
import io.github.serogee.signal.ui.brkt.BrktMonthSeparator
import io.github.serogee.signal.ui.brkt.brktYearMonthOf
import io.github.serogee.signal.ui.brkt.groupByBrktMonth
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.pastTime
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.shortTime
import io.github.serogee.signal.ui.signed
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

/** Win rates and monthly-separated past signals, below the checks of the full view. */
fun LazyListScope.coinHistory(
    read: Read<History>?,
    decimals: Int,
    now: Long,
    modifier: Modifier,
    timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
    onSelectSignal: ((PastSignal) -> Unit)? = null,
) {
    if (read == null) return
    val zone = timeDisplay.zoneId()
    val useUtc = timeDisplay == TimeDisplay.UTC
    item { WinRates(read.value, now, zone, modifier) }
    val grouped = groupByBrktMonth(
        items = read.value?.signals.orEmpty(),
        yearMonthOf = { brktYearMonthOf(it.time, useUtc = useUtc) },
        keyOf = { idx, s -> "v5-sig-${s.time}-$idx" },
    )
    items(grouped, key = { it.key }) { entry ->
        when (entry) {
            is BrktGroupedItem.Header -> BrktMonthSeparator(entry.label, modifier.padding(horizontal = 16.dp))
            is BrktGroupedItem.Entry -> SignalRow(
                signal = entry.item,
                decimals = entry.item.decimals ?: decimals,
                now = now,
                zone = zone,
                modifier = modifier,
                showDivider = entry.showDivider,
                onClick = onSelectSignal?.takeIf { entry.item.won != null && entry.item.closedAt != null }
                    ?.let { cb -> { cb(entry.item) } },
            )
        }
    }
}

@Composable
private fun WinRates(history: History?, now: Long, zone: ZoneId, modifier: Modifier) {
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
            for ((name, since) in winRatePeriods(now, zone)) {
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
private fun SignalRow(
    signal: PastSignal,
    decimals: Int,
    now: Long,
    zone: ZoneId,
    modifier: Modifier,
    showDivider: Boolean,
    onClick: (() -> Unit)?,
) {
    val clickMod = if (onClick != null) Modifier.press(onClick = onClick) else Modifier
    Column(modifier.padding(horizontal = 16.dp).semantics(mergeDescendants = true) {}) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(clickMod)
                .heightIn(min = 48.dp)
                .padding(vertical = 6.dp),
            Arrangement.spacedBy(10.dp),
            Alignment.CenterVertically,
        ) {
            when (signal.won) {
                true -> IconView(Icon.Check, 18, Colors.Green, 2.7, label = "Won")
                false -> IconView(Icon.Cross, 18, Colors.Red, 2.7, label = "Lost")
                null -> IconView(Icon.Clock, 18, Colors.Muted, 2, label = "Open")
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Txt(price(signal.entry, decimals), weight = FontWeight.SemiBold)
                    SideTag(signal.side)
                }
                Txt(pastTime(signal.time, now, zone), size = 11.5, color = Colors.Muted, lineHeight = 16.0 / 11.5)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                when {
                    signal.won == null -> {
                        Txt("Open", size = 13, color = Colors.Muted, weight = FontWeight.SemiBold, lineHeight = 16.0 / 13)
                    }
                    signal.r != null -> {
                        val color = if (signal.r < 0) Colors.Red else Colors.Green
                        Txt("${signed(signal.r, 2)}R", size = 13.5, color = color, weight = FontWeight.SemiBold, lineHeight = 16.0 / 13.5)
                    }
                }
                if (signal.won != null && signal.closedAt != null) {
                    Txt(duration((signal.closedAt - signal.time).coerceAtLeast(0L)), size = 11.5, color = Colors.Muted, lineHeight = 15.0 / 11.5)
                }
            }
        }
        if (showDivider) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
        }
    }
}
