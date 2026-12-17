package io.github.serogee.signal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt

/** The title bar of a tab, with something small at its right end and a line below it. */
@Composable
fun TitleBar(title: String, end: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).lineBelow().padding(horizontal = 16.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Txt(title, Modifier.semantics { heading() }, 18, weight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, content = end)
    }
}

/** The title bar of a screen that opened from another one. */
@Composable
fun BackBar(title: String, onBack: () -> Unit, end: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).lineBelow().padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Icon.Back, "Back", onBack, stroke = 2)
        Txt(title, Modifier.weight(1f).semantics { heading() }, 16, weight = FontWeight.SemiBold)
        end()
    }
}

/** A thin line along the bottom edge. */
fun Modifier.lineBelow() = drawBehind {
    val y = size.height - 0.5.dp.toPx()
    drawLine(Colors.Line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
}

@Composable
fun IconButton(
    icon: Icon,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Number = 20,
    color: Color = Colors.Text,
    stroke: Number = 1.8,
    filled: Boolean = false,
) {
    Box(
        modifier.size(44.dp).clip(CircleShape).press(label, onClick = onClick),
        Alignment.Center,
    ) { IconView(icon, size, color, stroke, filled = filled) }
}

/** The green dot with the time of the last check, or a red one when the server is offline. */
@Composable
fun StatusDot(text: String, color: Color, textColor: Color = color, size: Number = 12) {
    Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Txt(text, size = size, color = textColor)
    }
}

val Side.color get() = if (this == Side.LONG) Colors.Green else Colors.Red

/** Long or Short. It is gray when it is not [active]. */
@Composable
fun SideTag(side: Side, active: Boolean = true) {
    val long = side == Side.LONG
    Box(
        Modifier
            .height(16.dp)
            .background(if (!active) Colors.SheetRaised else if (long) Colors.GreenBack else Colors.RedBack, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp),
        Alignment.Center,
    ) { Txt(if (long) "Long" else "Short", size = 11, color = if (active) side.color else Colors.Muted, weight = FontWeight.Medium) }
}

/** Keeps the phone's text size at or below [max] where bigger text would not fit. */
@Composable
fun LimitText(max: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val limited = Density(density.density, density.fontScale.coerceAtMost(max))
    CompositionLocalProvider(LocalDensity provides limited, content)
}

/** A button as wide as the screen. The main one is white. */
@Composable
fun WideButton(text: String, onClick: () -> Unit, main: Boolean = true, enabled: Boolean = true, height: Int = 46) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(height.dp)
            .background(if (main && enabled) Colors.Text else Colors.Raised, RoundedCornerShape(8.dp))
            .press(enabled = enabled, onClick = onClick),
        Alignment.Center,
    ) {
        val color = if (!enabled) Colors.Muted else if (main) Colors.Black else Colors.Text
        Txt(text, color = color, weight = FontWeight.SemiBold)
    }
}

/** A press without the gray ripple. Each screen answers a press by what it changes, or follows the [touches]. */
fun Modifier.press(
    label: String? = null,
    enabled: Boolean = true,
    role: Role = Role.Button,
    touches: MutableInteractionSource? = null,
    onClick: () -> Unit,
): Modifier {
    val named = if (label == null) this else semantics { contentDescription = label }
    return named.clickable(interactionSource = touches, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** What an empty screen says, and what to do about it. */
@Composable
fun Message(title: String, hint: String? = null) {
    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Txt(title, size = 15, weight = FontWeight.SemiBold)
        if (hint != null) Txt(hint, size = 13, color = Colors.Muted)
    }
}
