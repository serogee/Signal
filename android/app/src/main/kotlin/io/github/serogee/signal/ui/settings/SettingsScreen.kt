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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.UpdateState
import io.github.serogee.signal.ui.StatusDot
import io.github.serogee.signal.ui.TitleBar
import io.github.serogee.signal.ui.WideButton
import io.github.serogee.signal.ui.lineBelow
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import java.math.BigDecimal
import java.math.RoundingMode

/** 4 and 4.5, but not 4.0. */
fun short(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

private fun cents(value: Double): String = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()

/** $10, or $13.33. */
fun dollars(value: Double) = "$" + cents(value).removeSuffix(".00")

/** Settings Hub with Strategies (V5, Brkt) and App (Open direction, Notifications, Phone setup, Server, Version). */
@Composable
fun SettingsScreen(
    settings: Settings?,
    brktSettings: BrktSettings?,
    serverIsOn: Boolean?,
    version: String,
    update: UpdateState,
    onV5: () -> Unit,
    onBrkt: () -> Unit,
    onNotifications: () -> Unit,
    onPhoneSetup: () -> Unit,
    onUpdate: () -> Unit,
    openDirection: OpenDirection = OpenDirection.ENTRY,
    onOpenDirection: (OpenDirection) -> Unit = {},
) = Column(Modifier.fillMaxSize()) {
    TitleBar("Settings")
    if (settings == null) return@Column
    val brkt = brktSettings ?: BrktSettings()
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 14.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Group("Strategies") {
            val v5Summary = "\$${cents(settings.risk)}, ${short(settings.stopLoss)}% / ${short(settings.takeProfit)}%, " +
                "${settings.volCoins}+${settings.spikeCoins} list"
            StrategyRow(
                name = "V5",
                subtitle = "1m / ${settings.bigger}",
                summary = v5Summary,
                active = settings.enabled,
                last = false,
                onClick = onV5,
            )
            val capText = if (brkt.maxOpen > 0) ", max ${brkt.maxOpen}" else ", unlimited"
            val confText = "${brkt.minConfidence.filterLabel} ${if (brkt.confidenceSizing) "scaled" else "flat"}"
            val brktSummary = "\$${cents(brkt.risk)}, $confText, ${brkt.volCoins}+${brkt.spikeCoins} list$capText"
            StrategyRow(
                name = "Brkt2",
                subtitle = "1h",
                summary = brktSummary,
                active = brkt.enabled,
                last = true,
                onClick = onBrkt,
            )
        }
        Group("App") {
            OpenDirectionLine(openDirection, onOpenDirection)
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

@Composable
private fun OpenDirectionLine(current: OpenDirection, onPick: (OpenDirection) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(57.dp).lineBelow(),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Txt("Open direction")
            Txt(current.summary, size = 12, color = Colors.Muted)
        }
        Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            for (option in OpenDirection.entries) {
                val on = option == current
                Box(
                    Modifier
                        .height(44.dp)
                        .semantics { selected = on }
                        .press("Open direction ${option.label}") { onPick(option) },
                    Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(54.dp)
                            .height(30.dp)
                            .background(if (on) Colors.Text else Colors.Raised, RoundedCornerShape(6.dp)),
                        Alignment.Center,
                    ) {
                        Txt(
                            option.label,
                            size = 13,
                            color = if (on) Colors.Black else Colors.Text,
                            weight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StrategyRow(
    name: String,
    subtitle: String,
    summary: String,
    active: Boolean,
    last: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (last) 56.dp else 57.dp)
            .then(if (last) Modifier else Modifier.lineBelow())
            .press("Open $name settings", onClick = onClick),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Txt(name, weight = FontWeight.SemiBold)
                Txt(subtitle, size = 12, color = Colors.Muted)
            }
            Txt(summary, size = 12, color = Colors.Muted)
        }
        Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Txt(if (active) "On" else "Off", size = 12, color = if (active) Colors.Green else Colors.Muted)
            Arrow()
        }
    }
}

/** The installed version, and the next step to a newer one. */
@Composable
private fun VersionLine(version: String, update: UpdateState, onUpdate: () -> Unit) {
    @Composable
    fun Step(text: String) = SmallButton(text, 30, 14, onClick = onUpdate)
    Line("Version", last = true, detail = AnnotatedString(version)) {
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
            Txt("Bigger time frame", size = 17, weight = FontWeight.SemiBold)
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
    Box(
        modifier
            .height(64.dp)
            .semantics { selected = on }
            .background(if (on) Colors.Text else Colors.Selected, RoundedCornerShape(8.dp))
            .press(onClick = onClick),
        Alignment.Center,
    ) { Txt(interval, size = 16, color = if (on) Colors.Black else Colors.Text, weight = FontWeight.SemiBold) }
}
