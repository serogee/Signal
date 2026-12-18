package io.github.serogee.signal.ui.alerts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import io.github.serogee.signal.data.Alert
import io.github.serogee.signal.data.AlertType
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Samples
import io.github.serogee.signal.ui.Samples.at
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import kotlin.test.Test

class AlertsScreenTest : Screenshots() {
    private fun alert(type: AlertType, time: Long, symbol: String? = null, entry: Double? = null, text: String? = null) =
        Alert("$time", time, type, time, time, symbol, null, entry, null, null, null, text, if ((entry ?: 0.0) > 1) 4 else 5)

    private fun today(hour: Int, minute: Int) = at(2026, 12, 16, hour, minute)

    private val alerts = listOf(
        alert(AlertType.PLACE, today(14, 41), "KAIAUSDT", 0.02517),
        alert(AlertType.REMOVE, today(13, 58), "MYXUSDT", 2.3710),
        alert(AlertType.PLACE, today(13, 52), "MYXUSDT", 2.3710),
        alert(AlertType.TRIGGERED, today(9, 26), "PIPPINUSDT", 0.03342),
        alert(AlertType.MOVE, today(9, 18), "PIPPINUSDT", 0.03342),
        alert(AlertType.PLACE, today(9, 11), "PIPPINUSDT", 0.03335),
        alert(AlertType.NEW_LIST, today(8, 0), text = "4 coins"),
    )

    private fun showAlerts(alerts: List<Alert>) = show {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { AlertsScreen(alerts, Samples.now, strategy = Strategy.V5, onSwitchStrategy = {}) }
            BottomBar(Tab.Alerts) {}
        }
    }

    @Test
    fun `the approved alerts`() {
        showAlerts(alerts)
        compare("alerts")
    }

    @Test
    fun `older alerts have their own day`() {
        showAlerts(alerts + alert(AlertType.ALMOST, at(2026, 12, 15, 23, 59), "TACUSDT", 0.1234))
        compose.onNodeWithText("Yesterday").assertIsDisplayed()
    }

    @Test
    fun `no alerts yet`() {
        showAlerts(emptyList())
        compare("alerts-empty")
    }
}
