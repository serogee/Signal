package io.github.serogee.signal.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Stopped
import io.github.serogee.signal.ui.BackBar
import io.github.serogee.signal.ui.coins.color
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import java.math.BigDecimal
import java.math.RoundingMode

private val V5_STOP = 0.1..50.0
private val V5_TARGET = 0.1..100.0
private val V5_RISK = 0.01..100_000.0
private const val V5_SMALLEST = 5.0

private fun centsText(value: Double): String = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()

/** V5 strategy settings sub-page inside the Settings Hub, with circle-arrow resets on every option group header. */
@Composable
fun V5SettingsPage(
    settings: Settings,
    stopped: Map<MarketChange, Stopped>,
    onChange: ((Settings) -> Settings) -> Unit,
    onBigger: () -> Unit,
    onBack: () -> Unit,
) = Column(Modifier.fillMaxSize()) {
    BackBar("V5", onBack)
    val defaults = Settings()
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 14.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Group(
            "Strategy",
            onReset = { onChange { it.copy(enabled = defaults.enabled) } },
            resetActive = settings.enabled != defaults.enabled,
        ) {
            Line("Active", last = true) {
                Toggle(settings.enabled, "V5 active") { on -> onChange { it.copy(enabled = on) } }
            }
        }

        Group(
            "Time frames",
            onReset = { onChange { it.copy(bigger = defaults.bigger) } },
            resetActive = settings.bigger != defaults.bigger,
        ) {
            Line("Current") { Txt("1m", Modifier.padding(end = 21.dp), weight = FontWeight.SemiBold) }
            Line("Bigger", last = true, onClick = onBigger) {
                Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Txt(settings.bigger, weight = FontWeight.SemiBold)
                    IconView(Icon.Next, 15, Colors.Muted, 2)
                }
            }
        }

        val orderDirty = settings.risk != defaults.risk ||
            settings.stopLoss != defaults.stopLoss ||
            settings.takeProfit != defaults.takeProfit
        Group(
            "Order",
            onReset = {
                onChange {
                    it.copy(risk = defaults.risk, stopLoss = defaults.stopLoss, takeProfit = defaults.takeProfit)
                }
            },
            resetActive = orderDirty,
        ) {
            NumberLine("Risk per trade (1R)", settings.risk, V5_RISK, 0.1, ::centsText, before = "$", width = 36) { risk ->
                onChange { it.copy(risk = risk) }
            }
            NumberLine("Stop loss", settings.stopLoss, V5_STOP, 0.5, ::short, after = "%") { stop ->
                onChange { it.copy(stopLoss = stop) }
            }
            NumberLine("Take profit", settings.takeProfit, V5_TARGET, 0.5, ::short, after = "%") { target ->
                onChange { it.copy(takeProfit = target) }
            }
            Line("Position size", last = true) {
                val small = settings.position < V5_SMALLEST
                val text = dollars(settings.position) + if (small) ", minimum is $5" else ""
                Txt(text, color = if (small) Colors.Red else Colors.Text, weight = FontWeight.SemiBold)
            }
        }

        val coinsDirty = settings.volCoins != defaults.volCoins || settings.spikeCoins != defaults.spikeCoins
        Group(
            "Coins a day",
            onReset = { onChange { it.copy(volCoins = defaults.volCoins, spikeCoins = defaults.spikeCoins) } },
            resetActive = coinsDirty,
        ) {
            Line("Top volatility") {
                Row {
                    for (count in 1..3) {
                        CountChoice(count, count == settings.volCoins, "$count volatility coins") {
                            onChange { it.copy(volCoins = count) }
                        }
                    }
                }
            }
            Line("Top volume spike", last = true) {
                Row {
                    for (count in 0..2) {
                        val label = if (count == 1) "1 volume spike coin" else "$count volume spike coins"
                        CountChoice(count, count == settings.spikeCoins, label) {
                            onChange { it.copy(spikeCoins = count) }
                        }
                    }
                }
            }
        }

        val filtersDirty = settings.altFilter != defaults.altFilter ||
            settings.btcFilter != defaults.btcFilter ||
            settings.btcRiseFilter != defaults.btcRiseFilter
        Group(
            "Filters",
            onReset = {
                onChange {
                    it.copy(
                        altFilter = defaults.altFilter,
                        btcFilter = defaults.btcFilter,
                        btcRiseFilter = defaults.btcRiseFilter,
                    )
                }
            },
            resetActive = filtersDirty,
        ) {
            @Composable
            fun Filter(
                name: String,
                limit: String,
                days: String,
                change: MarketChange,
                on: Boolean,
                last: Boolean = false,
                with: Settings.(Boolean) -> Settings,
            ) {
                val detail = buildAnnotatedString {
                    withStyle(SpanStyle(stopped[change].takeIf { on }.color)) { append(limit) }
                    append(" in $days")
                }
                Line(name, last, detail = detail) { Toggle(on, name) { onChange { old -> old.with(it) } } }
            }
            Filter("Altcoins", "10%", "14d", MarketChange.Alts14, settings.altFilter) { copy(altFilter = it) }
            Filter("BTC drop", "5%", "7d", MarketChange.Btc7, settings.btcFilter) { copy(btcFilter = it) }
            Filter("BTC rise", "15%", "30d", MarketChange.Btc30, settings.btcRiseFilter, last = true) {
                copy(btcRiseFilter = it)
            }
        }
    }
}

@Composable
internal fun CountChoice(count: Int, on: Boolean, label: String, onClick: () -> Unit) {
    ChoicePill("$count", on, label, width = 36, onClick = onClick)
}

@Composable
internal fun ChoicePill(text: String, on: Boolean, label: String, width: Int = 42, onClick: () -> Unit) {
    Box(
        Modifier
            .width(width.dp)
            .height(43.dp)
            .semantics { selected = on }
            .press(label, onClick = onClick),
        Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .background(if (on) Colors.Selected else Color.Transparent, RoundedCornerShape(6.dp)),
            Alignment.Center,
        ) { Txt(text, color = if (on) Colors.Text else Colors.Muted, weight = FontWeight.SemiBold) }
    }
}
