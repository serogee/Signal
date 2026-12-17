package io.github.serogee.signal.ui.coins

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.Check
import io.github.serogee.signal.data.Check.Name
import io.github.serogee.signal.data.Mini
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Txt
import kotlin.math.abs

/** The short name below a drawing in the list. */
val Name.label
    get() = if (this == Name.BIGGER_TREND) "Trend" else "MACD"

/** The name in the panel, where there is room. */
val Name.fullName
    get() = when (this) {
        Name.BIGGER_TREND -> "Trend Magic"
        Name.SIGNAL -> "MACD signal"
        else -> "MACD"
    }

/** What the indicator does now, such as Below 0. */
val Check.state
    get() = when (name) {
        Name.BIGGER_TREND -> if (up) "Up" else "Down"
        Name.SIGNAL -> if (up) "Above" else "Below"
        else -> if (up) "Above 0" else "Below 0"
    }

private val Check.color get() = if (passed) Colors.Green else Colors.Red

private fun Check.describe(timeFrame: String) =
    "$timeFrame ${name.fullName}: ${if (passed) "passed" else "not passed"}, ${state.lowercase()}"

/** A check in the list: 40 by 46 dp, with a red box when it has not passed. [ready] gives a green box to each passed check. */
@Composable
fun CheckTile(check: Check, mini: Mini, timeFrame: String, ready: Boolean) {
    val shape = RoundedCornerShape(7.dp)
    Box(Modifier.size(40.dp, 46.dp).clearAndSetSemantics { contentDescription = check.describe(timeFrame) }) {
        val boxed = ready || !check.passed
        if (boxed) {
            val back = if (check.passed) Colors.GreenBack else Colors.RedBack
            Box(Modifier.fillMaxSize().background(back, shape).border(1.dp, check.color, shape))
        }
        Column(
            Modifier.fillMaxWidth().padding(top = 7.dp),
            Arrangement.spacedBy(3.dp),
            Alignment.CenterHorizontally,
        ) {
            CheckDrawing(check, mini, Modifier.size(30.dp, 19.dp), bars = 6)
            Txt(
                check.name.label,
                size = 11,
                color = if (boxed) check.color else Colors.Muted,
                weight = if (boxed) FontWeight.SemiBold else FontWeight.Medium,
                lineHeight = 14.0 / 11,
            )
        }
        TimeFrameTag(timeFrame, right = (-3).dp)
    }
}

/** A check in the coin panel, with its name and state in words. */
@Composable
fun CheckCard(check: Check, mini: Mini, timeFrame: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .height(67.5.dp)
            .clearAndSetSemantics { contentDescription = check.describe(timeFrame) },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(if (check.passed) Colors.Tile else Colors.RedBack, shape)
                .border(1.dp, if (check.passed) Colors.Raised else Colors.Red, shape),
        )
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), Arrangement.SpaceBetween) {
                Txt(check.name.fullName, size = 13, weight = FontWeight.SemiBold)
                Txt(check.state, size = 13, color = check.color)
            }
            CheckDrawing(check, mini, Modifier.fillMaxSize(), bars = 12)
        }
        TimeFrameTag(timeFrame, right = 8.dp)
    }
}

/** The time frame, half over the top edge of its check. */
@Composable
private fun BoxScope.TimeFrameTag(text: String, right: Dp) {
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .offset(x = -right, y = (-7).dp)
            .height(14.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Colors.Tag)
            .padding(horizontal = 4.dp),
        Alignment.Center,
    ) { Txt(text, size = 10, weight = FontWeight.SemiBold) }
}

/** A tiny drawing of the indicator's last candles. Only the last [bars] fit in the list. */
@Composable
private fun CheckDrawing(check: Check, mini: Mini, modifier: Modifier, bars: Int) = Canvas(modifier) {
    when (check.name) {
        Name.MACD -> drawBars(mini.macd.takeLast(bars), check.color)
        Name.BIGGER_MACD -> drawBars(mini.biggerMacd.takeLast(bars), check.color)
        Name.SIGNAL -> drawSignal(mini.macd, mini.signal, check.color)
        Name.BIGGER_TREND -> drawTrend(mini.biggerClose, mini.biggerLine, check.color)
    }
}

private fun DrawScope.drawBars(values: List<Float>, color: Color) {
    val middle = size.height / 2
    val step = (size.width - 4.dp.toPx()) / values.size
    val largest = values.maxOfOrNull { abs(it) }?.takeIf { it > 0 } ?: 1f
    drawLine(Colors.Faint, Offset(0f, middle), Offset(size.width, middle), 1.dp.toPx())
    values.forEachIndexed { i, value ->
        // A value near zero still shows on which side it is.
        val height = (abs(value) / largest).coerceAtLeast(0.12f) * (middle - 2.dp.toPx())
        val top = if (value > 0) middle - height else middle
        drawRect(color, Offset(2.dp.toPx() + step * (i + 0.17f), top), Size(step * 0.66f, height))
    }
}

private fun DrawScope.drawSignal(macd: FloatArray, signal: FloatArray, color: Color) {
    val y = scale(macd.asList() + signal.asList(), 0.06f)
    drawPath(line(signal.asList(), y), Colors.Faint, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
    drawPath(line(macd.asList(), y), color, style = Stroke(2.4.dp.toPx(), join = StrokeJoin.Round))
}

private fun DrawScope.drawTrend(closes: FloatArray, trend: FloatArray, color: Color) {
    val y = scale(closes.asList() + trend.asList(), 0.06f)
    drawPath(line(closes.asList(), y), Colors.Faint, style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round))
    val stairs = Path()
    val left = 2.dp.toPx()
    val step = (size.width - 2 * left) / trend.size
    trend.forEachIndexed { i, value ->
        if (i == 0) stairs.moveTo(left, y(value)) else stairs.lineTo(left + step * i, y(value))
        stairs.lineTo(left + step * (i + 1), y(value))
    }
    drawPath(stairs, color, style = Stroke(2.4.dp.toPx(), join = StrokeJoin.Round))
}

/** Fits [values] in the height of the drawing, with [margin] of it free on both sides. */
private fun DrawScope.scale(values: List<Float>, margin: Float): (Float) -> Float {
    val high = values.maxOrNull() ?: 0f
    val range = (high - (values.minOrNull() ?: 0f)).takeIf { it > 0 } ?: 1f
    return { value -> size.height * (margin + (1 - 2 * margin) * (high - value) / range) }
}

private fun DrawScope.line(values: List<Float>, y: (Float) -> Float) = Path().apply {
    val left = 2.dp.toPx()
    val step = (size.width - 2 * left) / (values.size - 1).coerceAtLeast(1)
    values.forEachIndexed { i, value ->
        if (i == 0) moveTo(left, y(value)) else lineTo(left + step * i, y(value))
    }
}
