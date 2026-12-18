package io.github.serogee.signal.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.R
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt

/**
 * Tappable top-left switcher showing [V logo] V5 v or [V logo] Brkt v on the Coins tab,
 * with a subtle activity dot when the inactive strategy has a ready or triggered setup.
 */
@Composable
fun StrategyBrand(
    strategy: Strategy,
    otherActivity: Color? = null,
    onSwitch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) = Row(
    modifier
        .height(44.dp)
        .then(if (onSwitch != null) Modifier.press("Switch strategy, ${strategy.label}", onClick = onSwitch) else Modifier)
        .padding(end = 8.dp),
    Arrangement.spacedBy(6.dp),
    Alignment.CenterVertically,
) {
    Image(painterResource(R.drawable.ic_logo), null, Modifier.size(26.dp, 18.dp))
    Txt(strategy.label, Modifier.padding(start = 2.dp).semantics { heading() }, 18, weight = FontWeight.SemiBold)
    if (onSwitch != null) {
        IconView(Icon.Down, 14, Colors.Muted, 2.2)
        if (otherActivity != null) {
            Box(Modifier.size(5.dp).background(otherActivity, CircleShape))
        }
    }
}

/** Tappable strategy pill next to the tab title on Scan, Results, and Alerts. */
@Composable
fun StrategyTitleBar(
    title: String,
    strategy: Strategy?,
    otherActivity: Color? = null,
    onSwitch: (() -> Unit)? = null,
    end: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).lineBelow().padding(horizontal = 16.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        if (strategy != null && onSwitch != null) {
            Row(
                Modifier
                    .height(44.dp)
                    .press("Switch strategy, ${strategy.label}", onClick = onSwitch)
                    .padding(end = 8.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterVertically,
            ) {
                Txt(title, Modifier.semantics { heading() }, 18, weight = FontWeight.SemiBold)
                Row(
                    Modifier
                        .height(22.dp)
                        .background(Colors.Raised, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp),
                    Arrangement.spacedBy(4.dp),
                    Alignment.CenterVertically,
                ) {
                    Txt(strategy.label, size = 12, color = Colors.Muted, weight = FontWeight.Medium)
                    IconView(Icon.Down, 12, Colors.Muted, 2.2)
                    if (otherActivity != null) {
                        Box(Modifier.size(5.dp).background(otherActivity, CircleShape))
                    }
                }
            }
        } else {
            Txt(title, Modifier.semantics { heading() }, 18, weight = FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.CenterVertically) { end() }
    }
}

/** Bottom picker sheet matching TimeFrameSheet (#1A1D23 surface) to switch globally between V5 and Brkt. */
@Composable
fun StrategyPickerSheet(
    current: Strategy,
    v5Summary: String,
    brktSummary: String,
    onPick: (Strategy) -> Unit,
    onClose: () -> Unit,
) {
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
                .semantics { paneTitle = "Strategy" }
                .pointerInput(Unit) {}
                .drawBehind {
                    val all = Size(size.width, size.height + 200.dp.toPx())
                    drawRoundRect(Colors.Raised, size = all, cornerRadius = CornerRadius(16.dp.toPx()))
                }
                .padding(horizontal = 16.dp, vertical = 20.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 2.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Txt("Strategy", size = 17, weight = FontWeight.SemiBold)
                Txt("Independent daily lists", size = 12, color = Colors.Muted)
            }
            StrategyOption(
                name = "V5",
                subtitle = "1m / 15m",
                summary = v5Summary,
                active = current == Strategy.V5,
                onClick = { onPick(Strategy.V5) },
            )
            StrategyOption(
                name = "Brkt",
                subtitle = "1h on close",
                summary = brktSummary,
                active = current == Strategy.BRKT,
                onClick = { onPick(Strategy.BRKT) },
            )
            Box(Modifier.padding(top = 4.dp)) { WideButton("Done", onClose) }
        }
    }
}

@Composable
private fun StrategyOption(
    name: String,
    subtitle: String,
    summary: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .semantics { selected = active }
            .background(if (active) Colors.Selected else Colors.Surface, RoundedCornerShape(10.dp))
            .press("Switch to $name", onClick = onClick)
            .padding(14.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Txt(name, size = 15, weight = FontWeight.SemiBold)
                Txt(subtitle, size = 11, color = Colors.Muted, weight = FontWeight.Medium)
            }
            Txt(summary, size = 12, color = Colors.Muted)
        }
        Txt(
            if (active) "Active" else "Open",
            size = 12,
            color = if (active) Colors.Green else Colors.Muted,
            weight = FontWeight.SemiBold,
        )
    }
}
