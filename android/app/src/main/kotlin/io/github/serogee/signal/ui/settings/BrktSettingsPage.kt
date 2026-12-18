package io.github.serogee.signal.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.Stopped
import io.github.serogee.signal.ui.BackBar
import io.github.serogee.signal.ui.coins.color
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Txt
import java.math.BigDecimal
import java.math.RoundingMode

private val BRKT_RISK = 0.01..100_000.0
private const val BRKT_SMALLEST = 5.0

private fun brktCents(value: Double): String =
    BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()

/**
 * Isolated Brkt strategy settings sub-page inside the Settings Hub.
 * Matches approved preview: Strategy, Order (Risk, Max stop loss 8%/12%, Max open cap Off/3/5, Smallest size),
 * Coins a day (Top volatility 1..3 default 3, Top volume spike 0..2 default 0), Filters (btc30 off default),
 * and circle-arrow reset-to-default buttons on every option group header.
 */
@Composable
fun BrktSettingsPage(
    settings: BrktSettings,
    stopped: Map<MarketChange, Stopped>,
    onChange: ((BrktSettings) -> BrktSettings) -> Unit,
    onBack: () -> Unit,
) = Column(Modifier.fillMaxSize()) {
    BackBar("Brkt", onBack)
    val defaults = BrktSettings()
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
            Line("Active") {
                Toggle(settings.enabled, "Brkt active") { on -> onChange { it.copy(enabled = on) } }
            }
            Line("Time frame") { Txt("1h (on close)", weight = FontWeight.SemiBold) }
            Line("Stop / Target", last = true) {
                Txt("${short(settings.atrMult)}x ATR / ${short(settings.rr)}R", weight = FontWeight.SemiBold)
            }
        }

        val orderDirty = settings.risk != defaults.risk ||
            settings.maxSl != defaults.maxSl ||
            settings.maxOpen != defaults.maxOpen
        Group(
            "Order",
            onReset = {
                onChange {
                    it.copy(risk = defaults.risk, maxSl = defaults.maxSl, maxOpen = defaults.maxOpen)
                }
            },
            resetActive = orderDirty,
        ) {
            NumberLine("Risk per trade (1R)", settings.risk, BRKT_RISK, 0.1, ::brktCents, before = "$", width = 36) { risk ->
                onChange { it.copy(risk = risk) }
            }
            Line("Max stop loss") {
                Row {
                    for (cap in BrktSettings.MAX_SL_CHOICES) {
                        val txt = "${short(cap)}%"
                        ChoicePill(txt, settings.maxSl == cap, "Max stop loss $txt", width = 46) {
                            onChange { it.copy(maxSl = cap) }
                        }
                    }
                }
            }
            Line("Max open cap") {
                Row {
                    for (cap in BrktSettings.MAX_OPEN_CHOICES) {
                        val txt = if (cap == 0) "Off" else "$cap"
                        ChoicePill(txt, settings.maxOpen == cap, "Max open cap $txt", width = 38) {
                            onChange { it.copy(maxOpen = cap) }
                        }
                    }
                }
            }
            Line("Smallest size", last = true) {
                val small = settings.smallestSize < BRKT_SMALLEST
                val text = dollars(settings.smallestSize) + if (small) ", min is $5" else ""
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
                    for (count in BrktSettings.VOL_CHOICES) {
                        CountChoice(count, count == settings.volCoins, "$count volatility coins") {
                            onChange { it.copy(volCoins = count) }
                        }
                    }
                }
            }
            Line("Top volume spike", last = true) {
                Row {
                    for (count in BrktSettings.SPIKE_CHOICES) {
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
                with: BrktSettings.(Boolean) -> BrktSettings,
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
