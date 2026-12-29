package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktTradeModifier
import io.github.serogee.signal.data.BrktTradeOrigin
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.dayOf
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.timeOf
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MONTH_YEAR_FMT = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
private val UTC_ROW_FMT = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)

/** Flattened LazyColumn item for month-grouped Brkt trade lists (Results and Coin History). */
internal sealed interface BrktGroupedItem<out T> {
    val key: String

    data class Header(
        val yearMonth: YearMonth,
        val label: String,
    ) : BrktGroupedItem<Nothing> {
        override val key: String = "month-$yearMonth"
    }

    data class Entry<T>(
        override val key: String,
        val item: T,
        val showDivider: Boolean,
    ) : BrktGroupedItem<T>
}

internal fun brktYearMonthOf(timeMillis: Long, useUtc: Boolean = false): YearMonth {
    val zone: ZoneId = if (useUtc) ZoneOffset.UTC else ZoneId.systemDefault()
    val zdt = Instant.ofEpochMilli(timeMillis).atZone(zone)
    return YearMonth.of(zdt.year, zdt.month)
}

internal fun brktMonthLabel(yearMonth: YearMonth): String = MONTH_YEAR_FMT.format(yearMonth)

/**
 * Inserts Opt 6A monthly separator headers whenever [yearMonthOf] changes across [items].
 * Suppresses the bottom row divider directly before the next monthly separator to avoid double hairlines.
 */
internal fun <T> groupByBrktMonth(
    items: List<T>,
    yearMonthOf: (T) -> YearMonth,
    keyOf: (index: Int, item: T) -> String,
): List<BrktGroupedItem<T>> {
    if (items.isEmpty()) return emptyList()
    val out = ArrayList<BrktGroupedItem<T>>(items.size + 4)
    var currentYm: YearMonth? = null
    items.forEachIndexed { index, item ->
        val ym = yearMonthOf(item)
        if (ym != currentYm) {
            out += BrktGroupedItem.Header(ym, brktMonthLabel(ym))
            currentYm = ym
        }
        val nextYm = if (index < items.lastIndex) yearMonthOf(items[index + 1]) else null
        out += BrktGroupedItem.Entry(
            key = keyOf(index, item),
            item = item,
            showDivider = nextYm == ym,
        )
    }
    return out
}

internal fun brktRowTimestamp(
    timeMillis: Long,
    now: Long,
    useUtc: Boolean = false,
    compact: Boolean = false,
): String = when {
    useUtc -> UTC_ROW_FMT.format(Instant.ofEpochMilli(timeMillis).atZone(ZoneOffset.UTC))
    compact -> UTC_ROW_FMT.format(Instant.ofEpochMilli(timeMillis).atZone(ZoneId.systemDefault()))
    else -> "${dayOf(timeMillis, now)}, ${timeOf(timeMillis)}"
}

/** Opt 6A centered muted Month Year separator flanked by faint horizontal hairlines. */
@Composable
internal fun BrktMonthSeparator(
    label: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(Colors.Line))
        Txt(
            label,
            Modifier.padding(horizontal = 10.dp),
            size = 11,
            color = Colors.Muted,
            weight = FontWeight.Medium,
        )
        Box(Modifier.weight(1f).height(1.dp).background(Colors.Line))
    }
}

/**
 * Opt 5B unified Brkt trade row shared by Results (symbol up front) and Coin History (entry price up front).
 * Left: outcome icon, primary label + SideTag + BrktTierBadge, and SL% + timestamp subline.
 * Right: bold signed +R (or Open) stacked over trade duration.
 */
@Composable
internal fun BrktUnifiedTradeRow(
    won: Boolean?,
    primaryLabel: AnnotatedString,
    side: Side,
    confidenceTier: BrktConfidenceTier?,
    confidenceScore: Int?,
    slPct: Double,
    timestampText: String,
    r: Double?,
    durationText: String?,
    modifier: Modifier = Modifier,
    showDivider: Boolean = false,
    originTag: BrktTradeOrigin? = null,
    modifierTag: BrktTradeModifier? = null,
    onClick: (() -> Unit)? = null,
) {
    val clickMod = if (onClick != null) Modifier.press(onClick = onClick) else Modifier
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(clickMod)
                .heightIn(min = 52.dp)
                .padding(vertical = 7.dp),
            Arrangement.spacedBy(10.dp),
            Alignment.CenterVertically,
        ) {
            when (won) {
                true -> IconView(Icon.Check, 18, Colors.Green, 2.7, label = "Won")
                false -> IconView(Icon.Cross, 18, Colors.Red, 2.7, label = "Lost")
                null -> IconView(Icon.Clock, 18, Colors.Muted, 2.0, label = "Open")
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Txt(primaryLabel, Modifier.weight(1f, fill = false), weight = FontWeight.SemiBold)
                    SideTag(side)
                    if (confidenceTier != null && confidenceScore != null) {
                        BrktTierBadge(confidenceTier, confidenceScore, compact = true)
                    }
                }
                Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                    if (originTag != null || modifierTag != null) {
                        Row(Modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                            if (originTag != null) {
                                val (tagFg, tagBg) = when (originTag) {
                                    BrktTradeOrigin.LIVE -> Colors.Green to Colors.GreenBack
                                    BrktTradeOrigin.DEMO -> Colors.Yellow to Colors.YellowBack
                                    BrktTradeOrigin.PAPER -> Colors.Muted to Colors.Raised
                                }
                                BrktRowBadge(originTag.badge, tagFg, tagBg)
                            }
                            if (modifierTag != null) {
                                val (modFg, modBg) = if (modifierTag.activated) {
                                    Colors.Blue to Colors.BlueBack
                                } else {
                                    Colors.Muted to Colors.Raised
                                }
                                BrktRowBadge(modifierTag.badge, modFg, modBg)
                            }
                        }
                    }
                    Txt("${formatPctShare(slPct)} SL, $timestampText", size = 11.5, color = Colors.Muted)
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                when {
                    won == null -> {
                        Txt("Open", size = 13.5, color = Colors.Muted, weight = FontWeight.SemiBold)
                    }
                    r != null -> {
                        val color = if (r < 0) Colors.Red else Colors.Green
                        Txt("${signed(r, 2)}R", size = 13.5, color = color, weight = FontWeight.SemiBold)
                    }
                }
                if (durationText != null) {
                    Txt(durationText, size = 11.5, color = Colors.Muted)
                }
            }
        }
        if (showDivider) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
        }
    }
}

@Composable
private fun BrktRowBadge(text: String, fg: Color, bg: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(bg)
            .padding(horizontal = 4.dp, vertical = 0.5.dp),
    ) {
        Txt(text, size = 9.5, color = fg, weight = FontWeight.Medium)
    }
}
