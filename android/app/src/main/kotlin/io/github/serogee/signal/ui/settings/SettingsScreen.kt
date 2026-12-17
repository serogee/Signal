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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.UpdateState
import io.github.serogee.signal.ui.StatusDot
import io.github.serogee.signal.ui.TitleBar
import io.github.serogee.signal.ui.WideButton
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import java.math.BigDecimal
import java.math.RoundingMode

// The server accepts nothing outside these.
private val STOP = 0.1..50.0
private val TARGET = 0.1..100.0
private val RISK = 0.01..100_000.0

/** Binance accepts no smaller order. */
private const val SMALLEST = 5.0

/** 4 and 4.5, but not 4.0. */
fun short(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

private fun cents(value: Double): String = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()

/** $10, or $13.33. */
fun dollars(value: Double) = "$" + cents(value).removeSuffix(".00")

/** [serverIsOn] is null until the app knows. [blockedBy] has the changes that stop longs or shorts now. */
@Composable
fun SettingsScreen(
    settings: Settings?,
    serverIsOn: Boolean?,
    blockedBy: Set<MarketChange>,
    version: String,
    update: UpdateState,
    onChange: ((Settings) -> Settings) -> Unit,
    onBigger: () -> Unit,
    onNotifications: () -> Unit,
    onPhoneSetup: () -> Unit,
    onUpdate: () -> Unit,
) = Column(Modifier.fillMaxSize()) {
    TitleBar("Settings")
    if (settings == null) return@Column
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        Group("Time frames") {
            Line("Current") { Txt("1m", Modifier.padding(end = 21.dp), weight = FontWeight.SemiBold) }
            Line("Bigger", last = true, onClick = onBigger) {
                Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Txt(settings.bigger, weight = FontWeight.SemiBold)
                    Arrow()
                }
            }
        }
        OrderGroup(settings, onChange)
        Group("Coins a day") {
            Line("Top volatility") {
                Box(Modifier.width(46.dp), Alignment.Center) { Txt("2", weight = FontWeight.SemiBold) }
            }
            Line("Top volume spike", last = true) {
                Row {
                    for (count in 1..2) {
                        SpikeCount(count, count == settings.spikeCoins) { onChange { it.copy(spikeCoins = count) } }
                    }
                }
            }
        }
        Group("Filters") {
            @Composable
            fun Filter(
                name: String,
                limit: String,
                change: MarketChange,
                on: Boolean,
                last: Boolean = false,
                with: Settings.(Boolean) -> Settings,
            ) = Line(name, last, detail = limit, active = on && change in blockedBy) {
                Toggle(on, name) { onChange { old -> old.with(it) } }
            }
            Filter("Altcoins", "10% in 14d", MarketChange.Alts14, settings.altFilter) { copy(altFilter = it) }
            Filter("BTC drop", "5% in 7d", MarketChange.Btc7, settings.btcFilter) { copy(btcFilter = it) }
            Filter("BTC rise", "15% in 30d", MarketChange.Btc30, settings.btcRiseFilter, last = true) {
                copy(btcRiseFilter = it)
            }
        }
        Group("App") {
            Line("Notifications", onClick = onNotifications) { Arrow() }
            Line("Phone setup", onClick = onPhoneSetup) { Arrow() }
            Line("Server") {
                when (serverIsOn) {
                    true -> StatusDot("Running", Colors.Green, size = 13)
                    false -> StatusDot("Offline", Colors.Red, size = 13)
                    null -> Unit
                }
            }
            VersionLine(version, update, onUpdate)
        }
    }
}

/** The installed version, and the next step to a newer one. */
@Composable
private fun VersionLine(version: String, update: UpdateState, onUpdate: () -> Unit) {
    @Composable
    fun Step(text: String) = SmallButton(text, 30, 14, onClick = onUpdate)
    Line("Version", last = true, detail = version) {
        when (update) {
            UpdateState.Idle -> Step("Check")
            UpdateState.Checking -> Txt("Checking", size = 13, color = Colors.Muted)
            UpdateState.UpToDate -> Txt("Up to date", size = 13, color = Colors.Green)
            is UpdateState.Found -> Step("Get ${update.release.name}")
            is UpdateState.Downloading -> Txt("${update.percent}%", size = 13, color = Colors.Muted)
            is UpdateState.Ready -> Step("Install")
            UpdateState.Failed -> Step("Try again")
        }
    }
}

@Composable
private fun Arrow() = IconView(Icon.Next, 15, Colors.Muted, 2)

@Composable
private fun OrderGroup(settings: Settings, onChange: ((Settings) -> Settings) -> Unit) = Group("Order") {
    NumberLine("Risk per trade (1R)", settings.risk, RISK, 0.1, ::cents, before = "$", width = 36) { risk ->
        onChange { it.copy(risk = risk) }
    }
    NumberLine("Stop loss", settings.stopLoss, STOP, 0.5, ::short, after = "%") { stop ->
        onChange { it.copy(stopLoss = stop) }
    }
    NumberLine("Take profit", settings.takeProfit, TARGET, 0.5, ::short, after = "%") { target ->
        onChange { it.copy(takeProfit = target) }
    }
    Line("Position size", last = true) {
        val small = settings.position < SMALLEST
        val text = dollars(settings.position) + if (small) ", minimum is $5" else ""
        Txt(text, color = if (small) Colors.Red else Colors.Text, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun SpikeCount(count: Int, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .width(46.dp)
            .height(43.dp)
            .semantics { selected = on }
            .press(if (count == 1) "1 volume spike coin" else "2 volume spike coins", onClick = onClick),
        Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .background(if (on) Colors.Selected else Color.Transparent, RoundedCornerShape(6.dp)),
            Alignment.Center,
        ) { Txt("$count", color = if (on) Colors.Text else Colors.Muted, weight = FontWeight.SemiBold) }
    }
}

/** What each time frame made in the backtest of docs/PLAN.md. */
private val BACKTEST = mapOf("15m" to "+$80", "30m" to "+$60", "1h" to "+$32")
private val GreenOnWhite = Color(0xFF14664A)

/** Picks the bigger time frame, at the bottom of the screen. */
@Composable
fun TimeFrameSheet(bigger: String, onPick: (String) -> Unit, onClose: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Colors.Black, alpha = 0.72f) }
            .press("Close", onClick = onClose),
    )
    Column(Modifier.fillMaxSize(), Arrangement.Bottom) {
        Column(
            Modifier
                .fillMaxWidth()
                .semantics { paneTitle = "Bigger time frame" }
                // A press between the buttons must not close it.
                .pointerInput(Unit) {}
                .drawBehind {
                    // Also behind the navigation bar of the phone.
                    val all = Size(size.width, size.height + 200.dp.toPx())
                    drawRoundRect(Colors.Raised, size = all, cornerRadius = CornerRadius(16.dp.toPx()))
                }
                .padding(horizontal = 16.dp, vertical = 20.dp),
            Arrangement.spacedBy(22.dp),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt("Bigger time frame", size = 17, weight = FontWeight.SemiBold)
                Txt("Backtest", size = 12, color = Colors.Muted)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                for (interval in Settings.BIGGER) {
                    TimeFrameChoice(interval, interval == bigger, Modifier.weight(1f)) { onPick(interval) }
                }
            }
            WideButton("Done", onClose)
        }
    }
}

@Composable
private fun TimeFrameChoice(interval: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .height(64.dp)
            .semantics { selected = on }
            .background(if (on) Colors.Text else Colors.Selected, RoundedCornerShape(8.dp))
            .press(onClick = onClick),
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Txt(
            interval,
            size = 16,
            color = if (on) Colors.Black else Colors.Text,
            weight = FontWeight.SemiBold,
            lineHeight = 1.3,
        )
        Txt(
            BACKTEST.getValue(interval),
            size = 12,
            color = if (on) GreenOnWhite else Colors.Green,
            weight = FontWeight.SemiBold,
            lineHeight = 1.3,
        )
    }
}
