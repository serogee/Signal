package io.github.serogee.signal.ui.alerts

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.alerts.label
import io.github.serogee.signal.data.Alert
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.StrategyTitleBar
import io.github.serogee.signal.ui.color
import io.github.serogee.signal.ui.dayOf
import io.github.serogee.signal.ui.icon
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.timeOf

/** The last alerts, newest first. [alerts] is null until they were read. */
@Composable
fun AlertsScreen(
    alerts: List<Alert>?,
    now: Long,
    strategy: Strategy? = null,
    otherActivity: Color? = null,
    onSwitchStrategy: (() -> Unit)? = null,
) = Column(Modifier.fillMaxSize()) {
    StrategyTitleBar("Alerts", strategy, otherActivity = otherActivity, onSwitch = onSwitchStrategy)
    if (alerts == null) return@Column
    if (alerts.isEmpty()) return@Column Message("No alerts yet")
    val days = remember(alerts, dayOf(now, now)) { alerts.groupBy { dayOf(it.time, now) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp)) {
        for ((day, list) in days) {
            item(day) {
                Txt(day, Modifier.padding(vertical = 4.dp).semantics { heading() }, 12, Colors.Muted)
            }
            items(list, { it.id }) { AlertRow(it) }
        }
    }
}

@Composable
private fun AlertRow(alert: Alert) {
    Row(Modifier.fillMaxWidth().height(56.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.width(24.dp), Alignment.Center) { IconView(alert.type.icon, 20, alert.type.color, 2) }
        val symbol = alert.symbol
        Column(Modifier.weight(1f)) {
            if (symbol == null) Txt(alert.type.label, weight = FontWeight.SemiBold)
            else Txt(symbolText(symbol), weight = FontWeight.SemiBold)
            val below = if (symbol == null) alert.text else alert.type.label
            if (below != null) Txt(below, size = 12, color = Colors.Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (alert.entry != null) Txt(price(alert.entry, alert.decimals), weight = FontWeight.Medium)
            Txt(timeOf(alert.time), size = 12, color = Colors.Muted)
        }
    }
}
