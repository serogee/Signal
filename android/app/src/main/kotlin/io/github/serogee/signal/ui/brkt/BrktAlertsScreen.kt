package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.alerts.brktClosedHitTarget
import io.github.serogee.signal.alerts.label
import io.github.serogee.signal.data.BotAlert
import io.github.serogee.signal.data.BotAlertType
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BrktAlert
import io.github.serogee.signal.data.BrktAlertType
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.data.brktAlertHintTag
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.StrategyTitleBar
import io.github.serogee.signal.ui.dayOf
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.timeOf
import java.time.Instant
import java.time.ZoneId

private sealed interface UnifiedBrktAlert {
    val key: String
    val time: Long

    data class Signal(val alert: BrktAlert) : UnifiedBrktAlert {
        override val key: String = "sig-${alert.id}"
        override val time: Long = alert.time
    }

    data class Bot(val alert: BotAlert) : UnifiedBrktAlert {
        override val key: String = "bot-${alert.id}"
        override val time: Long = alert.time
    }
}

/** Isolated Brkt alerts feed, newest first, unifying Brkt3 signals and Brkt3 Binance Bot events. */
@Composable
fun BrktAlertsScreen(
    alerts: List<BrktAlert>?,
    now: Long,
    minConfidence: BrktConfidenceTier = BrktConfidenceTier.MED,
    levelHints: BrktLevelHints = BrktLevelHints(),
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
    botAlerts: List<BotAlert> = emptyList(),
    timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
) = Column(Modifier.fillMaxSize()) {
    StrategyTitleBar("Alerts", Strategy.BRKT, active = strategyActive, onSwitch = onSwitchStrategy) {
        Txt("Min: ${minConfidence.filterLabel}", size = 12, color = Colors.Muted)
    }
    if (alerts == null && botAlerts.isEmpty()) return@Column
    val combined = remember(alerts, botAlerts) {
        (alerts.orEmpty().map(UnifiedBrktAlert::Signal) + botAlerts.map(UnifiedBrktAlert::Bot))
            .sortedByDescending { it.time }
    }
    if (combined.isEmpty()) return@Column Message("No Brkt3 alerts yet")
    val zone = timeDisplay.zoneId()
    val todayKey = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val days = remember(combined, todayKey, zone) { combined.groupBy { dayOf(it.time, now, zone) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp)) {
        for ((day, list) in days) {
            item(day) {
                Txt(day, Modifier.padding(vertical = 4.dp).semantics { heading() }, 12, Colors.Muted)
            }
            items(list, { it.key }) { item ->
                when (item) {
                    is UnifiedBrktAlert.Signal -> BrktAlertRow(item.alert, levelHints, zone)
                    is UnifiedBrktAlert.Bot -> BrktBotAlertRow(item.alert, zone)
                }
            }
        }
    }
}

@Composable
private fun BrktBotAlertRow(alert: BotAlert, zone: ZoneId) {
    val (icon, tint) = when (alert.type) {
        BotAlertType.CRITICAL -> Icon.Warning to Colors.Red
        BotAlertType.ERROR -> Icon.Warning to Colors.Yellow
        BotAlertType.FILLED -> Icon.Plus to Colors.Blue
        BotAlertType.TAKE_PROFIT -> Icon.ArrowUpRight to Colors.Green
        BotAlertType.STOP_LOSS -> Icon.ArrowDownRight to Colors.Red
        BotAlertType.SKIPPED, BotAlertType.WATCH -> Icon.Clock to Colors.Yellow
        BotAlertType.RECOVERED, BotAlertType.TEST -> Icon.Check to Colors.Green
    }
    val (tagLabel, tagColor, tagBg) = when (alert.type) {
        BotAlertType.CRITICAL -> Triple("Locked", Colors.Red, Colors.RedBack)
        BotAlertType.ERROR -> Triple("Error", Colors.Red, Colors.RedBack)
        BotAlertType.SKIPPED -> Triple("Skipped", Colors.Muted, Colors.Raised)
        else -> if (alert.mode == BotMode.LIVE) {
            Triple("Live Bot", Colors.Green, Colors.GreenBack)
        } else {
            Triple("Demo Bot", Colors.Orange, Colors.OrangeBack)
        }
    }
    Row(
        Modifier.fillMaxWidth().height(56.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp), Alignment.Center) { IconView(icon, 19, tint, 2) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                if (alert.symbol != null) {
                    Txt(symbolText(alert.symbol), weight = FontWeight.SemiBold)
                    if (alert.side != null) SideTag(alert.side)
                } else {
                    Txt(alert.title, Modifier.weight(1f, fill = false), weight = FontWeight.SemiBold)
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(tagBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Txt(tagLabel, size = 10, color = tagColor, weight = FontWeight.Medium)
                }
            }
            Txt(alert.body, size = 12, color = Colors.Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (alert.r != null) {
                val color = if (alert.r < 0) Colors.Red else Colors.Green
                Txt("${signed(alert.r, 2)}R", color = color, weight = FontWeight.SemiBold)
            }
            Txt(timeOf(alert.time, zone), size = 12, color = Colors.Muted)
        }
    }
}

@Composable
private fun BrktAlertRow(alert: BrktAlert, levelHints: BrktLevelHints, zone: ZoneId) {
    val isClosed = alert.type == BrktAlertType.CLOSED ||
        alert.type == BrktAlertType.TAKE_PROFIT ||
        alert.type == BrktAlertType.STOP_LOSS
    val wonClosed = alert.won ?: (alert.type == BrktAlertType.TAKE_PROFIT)
    val (icon, tint) = when {
        alert.filtered -> Icon.Lock to Colors.Muted
        alert.type == BrktAlertType.ENTRY -> Icon.Plus to Colors.Blue
        isClosed -> if (wonClosed) Icon.ArrowUpRight to Colors.Green else Icon.ArrowDownRight to Colors.Red
        alert.type == BrktAlertType.FORMING -> Icon.Clock to Colors.Muted
        alert.type == BrktAlertType.NEW_LIST -> Icon.List to Colors.Muted
        else -> Icon.Bell to Colors.Text
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .graphicsLayer { alpha = if (alert.filtered) 0.55f else 1f },
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp), Alignment.Center) { IconView(icon, if (alert.filtered) 16 else 20, tint, 2) }
        val symbol = alert.symbol
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            if (symbol == null) {
                Txt(alert.type.label, weight = FontWeight.SemiBold)
            } else {
                Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Txt(symbolText(symbol), weight = FontWeight.SemiBold)
                    if (alert.side != null) SideTag(alert.side, active = !alert.filtered)
                    if (alert.confidenceTier != null && alert.confidenceScore != null) {
                        BrktTierBadge(alert.confidenceTier, alert.confidenceScore, compact = true, maxScore = alert.effectiveScoreMax)
                    }
                }
            }
            val below = subtitleOf(alert, levelHints)
            if (below != null) Txt(below, size = 12, color = Colors.Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            when {
                isClosed && alert.r != null -> {
                    val color = if (wonClosed) Colors.Green else Colors.Red
                    Txt("${signed(alert.r, 2)}R", color = color, weight = FontWeight.SemiBold)
                }
                alert.entry != null -> Txt(price(alert.entry, alert.decimals), weight = FontWeight.Medium)
            }
            Txt(timeOf(alert.time, zone), size = 12, color = Colors.Muted)
        }
    }
}

private fun subtitleOf(alert: BrktAlert, levelHints: BrktLevelHints): String? {
    val hint = if (alert.filtered) null else brktAlertHintTag(alert.levelSweep, alert.lower30dLong, levelHints)
    val hintPart = hint?.let { ", $it" }.orEmpty()
    return when {
        alert.filtered -> "Shadow logged (filtered)"
        alert.type == BrktAlertType.ENTRY -> {
            val details = buildList {
                if (alert.slPct != null) add("SL ${formatPctShare(alert.slPct)}")
                if (alert.sizeUsd != null) add(formatUsd(alert.sizeUsd))
                if (hint != null) add(hint)
            }
            if (details.isEmpty()) alert.type.label else "${alert.type.label}, ${details.joinToString(", ")}"
        }
        alert.type == BrktAlertType.CLOSED || alert.type == BrktAlertType.TAKE_PROFIT || alert.type == BrktAlertType.STOP_LOSS -> {
            alert.text ?: if (brktClosedHitTarget(alert)) "Target hit" else "Stop hit"
        }
        alert.type == BrktAlertType.FORMING -> {
            val sl = alert.slPct?.let { ", SL ${formatPctShare(it)}" }.orEmpty()
            "Forming at :50$sl$hintPart"
        }
        else -> alert.text
    }
}
