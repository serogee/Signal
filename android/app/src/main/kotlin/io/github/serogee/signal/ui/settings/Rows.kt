package io.github.serogee.signal.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.ui.lineBelow
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle

/** Rows on a gray card, below a small title, with an optional circle-arrow reset button and header control. */
@Composable
fun Group(
    title: String?,
    onReset: (() -> Unit)? = null,
    resetActive: Boolean = false,
    headerEnd: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (title != null) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 5.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Txt(title, Modifier.semantics { heading() }, 12, Colors.Muted, lineHeight = 16.0 / 12)
                if (headerEnd != null || onReset != null) {
                    Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        headerEnd?.invoke()
                        if (onReset != null) {
                            Box(
                                Modifier
                                    .size(28.dp, 24.dp)
                                    .press("Reset $title to default", onClick = onReset),
                                Alignment.Center,
                            ) {
                                IconView(
                                    Icon.Reset,
                                    13,
                                    if (resetActive) Colors.Text else Colors.Faint,
                                    2,
                                )
                            }
                        }
                    }
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().background(Colors.Surface, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp),
            content = content,
        )
    }
}

/** One line of a group, with a thin line below it unless it is the [last]. [detail] is small, after the name. */
@Composable
fun Line(
    name: String,
    last: Boolean = false,
    onClick: (() -> Unit)? = null,
    detail: AnnotatedString? = null,
    end: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (last) 43.dp else 44.dp)
            .then(if (last) Modifier else Modifier.lineBelow())
            .then(if (onClick == null) Modifier else Modifier.press(onClick = onClick)),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Row(Modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            Txt(name)
            if (detail != null) Txt(detail, size = 12, color = Colors.Muted)
        }
        end()
    }
}

@Composable
fun Toggle(on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val place by animateFloatAsState(if (on) 1f else 0f, label = "toggle")
    Box(
        Modifier
            .height(43.dp)
            .toggleable(on, interactionSource = null, indication = null, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = label },
        Alignment.CenterStart,
    ) {
        Box(Modifier.size(38.dp, 22.dp).background(lerp(Colors.Tag, Colors.Green, place), RoundedCornerShape(11.dp)))
        Box(
            Modifier
                .offset { IntOffset((3 + 16 * place).dp.roundToPx(), 0) }
                .size(16.dp)
                .background(lerp(Colors.Muted, Colors.OnGreen, place), CircleShape),
        )
    }
}

/** Minus and plus around a value. */
@Composable
fun Stepper(
    lower: String,
    raise: String,
    onLower: () -> Unit,
    onRaise: () -> Unit,
    content: @Composable () -> Unit,
) {
    Row(Modifier.offset(x = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Sign("−", lower, onLower)
        content()
        Sign("+", raise, onRaise)
    }
}

@Composable
private fun Sign(sign: String, label: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp, 43.dp).press(label, onClick = onClick), Alignment.Center) {
        Txt(sign, Modifier.offset(y = (-1.5).dp), 18, Colors.Muted)
    }
}

@Composable
fun ValueBox(content: @Composable () -> Unit) {
    Row(
        Modifier
            .height(30.dp)
            .widthIn(min = 44.dp)
            .background(Colors.Raised, RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp),
        Arrangement.Center,
        Alignment.CenterVertically,
    ) { content() }
}

/** A number that can be typed, or changed in steps. A text that is no number turns back into the last good one. */
@Composable
fun NumberLine(
    name: String,
    value: Double,
    range: ClosedFloatingPointRange<Double>,
    step: Double,
    write: (Double) -> String,
    before: String = "",
    after: String = "",
    width: Int = 30,
    onChange: (Double) -> Unit,
) {
    var typed by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    fun move(by: Double) {
        typed = null
        // Whole cents, so that 0.1 + 0.2 is 0.3.
        val next = Math.round((value + by) * 100) / 100.0
        // A typed number can be smaller than one step. Minus must not make it larger.
        onChange(next.coerceIn(minOf(value, maxOf(step, range.start)), range.endInclusive))
    }
    Line(name) {
        Stepper("Lower ${name.lowercase()}", "Raise ${name.lowercase()}", { move(-step) }, { move(step) }) {
            Row(
                Modifier
                    .height(30.dp)
                    .background(Colors.Raised, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (before.isNotEmpty()) Txt(before, weight = FontWeight.SemiBold)
                BasicTextField(
                    typed ?: write(value),
                    onValueChange = { text ->
                        val clean = text.replace(',', '.').filter { it.isDigit() || it == '.' }.take(8)
                        typed = clean
                        clean.toDoubleOrNull()?.takeIf { it in range }?.let(onChange)
                    },
                    modifier = Modifier
                        .width(width.dp)
                        .onFocusChanged { if (!it.isFocused) typed = null }
                        .semantics { contentDescription = name },
                    textStyle = textStyle(14, Colors.Text, FontWeight.SemiBold, TextAlign.End),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions { focus.clearFocus() },
                    singleLine = true,
                    cursorBrush = SolidColor(Colors.Text),
                )
                if (after.isNotEmpty()) Txt(after, weight = FontWeight.SemiBold)
            }
        }
    }
}

/** A small gray button at the end of a row, with room around it for a finger. */
@Composable
fun SmallButton(text: String, height: Int, side: Int, label: String = text, onClick: () -> Unit) {
    Box(Modifier.height(44.dp).press(label, onClick = onClick), Alignment.Center) {
        Box(
            Modifier
                .height(height.dp)
                .background(Colors.Raised, RoundedCornerShape(6.dp))
                .padding(horizontal = side.dp),
            Alignment.Center,
        ) { Txt(text, size = 13, weight = FontWeight.SemiBold) }
    }
}
