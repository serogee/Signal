package io.github.serogee.signal.ui.brkt

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BrktCoin
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.ui.coins.AXIS
import io.github.serogee.signal.ui.coins.ChartWindow
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.textStyle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

private class AxisTag(val price: Double, val line: Color, val back: Color, val text: Color)

private val GRID = Color(0xFF14171C)
private const val WITH_ORDER = 0.66f
private const val FEWER = 44f / 56
private val FULL_HEIGHT = 178.dp

/**
 * Clean 1h / 1d breakout chart with yesterday's High/Low dashed levels and shaded SL/TP risk-reward zones.
 * No MACD sub-chart.
 */
private data class OrderLevels(val entry: Double, val stopLoss: Double, val takeProfit: Double)

private fun mixDouble(from: Double, to: Double, part: Float): Double = from + (to - from) * part

@Composable
fun BrktPriceChart(
    candles: List<Candle>,
    coin: BrktCoin,
    window: ChartWindow,
    showOrder: Boolean,
    crowded: () -> Float,
    modifier: Modifier,
    sweepLevel: Pair<String, Double>? = null,
) {
    val target = OrderLevels(coin.entry, coin.stopLoss, coin.takeProfit)
    var from by remember(coin.symbol) { mutableStateOf(target) }
    var last by remember(coin.symbol) { mutableStateOf(target) }
    val glide = remember(coin.symbol) { Animatable(1f) }
    LaunchedEffect(coin.symbol, target) {
        if (showOrder && coin.hasTrade && last.entry > 0 && target != last) {
            from = OrderLevels(
                entry = mixDouble(from.entry, last.entry, glide.value),
                stopLoss = mixDouble(from.stopLoss, last.stopLoss, glide.value),
                takeProfit = mixDouble(from.takeProfit, last.takeProfit, glide.value),
            )
            last = target
            glide.snapTo(0f)
            glide.animateTo(1f, tween(240, easing = BrktEase))
        } else {
            from = target
            last = target
            glide.snapTo(1f)
        }
    }
    val shownEntry = mixDouble(from.entry, target.entry, glide.value)
    val shownStop = mixDouble(from.stopLoss, target.stopLoss, glide.value)
    val shownTarget = mixDouble(from.takeProfit, target.takeProfit, glide.value)

    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        if (candles.isEmpty()) return@Canvas
        val hasOrder = showOrder && coin.hasTrade
        val tags = if (hasOrder) {
            listOf(
                AxisTag(shownStop, Colors.Red, Colors.Red, Colors.OnRed),
                AxisTag(shownEntry, Colors.Text, Colors.Text, Colors.Black),
                AxisTag(shownTarget, Colors.Green, Colors.Green, Colors.OnGreen),
            )
        } else {
            val latest = candles.last().close
            listOf(AxisTag(latest, Colors.Faint, Colors.Tag, Colors.Text))
        }
        val plot = size.width - AXIS.toPx()
        val width = if (hasOrder) plot * WITH_ORDER else plot - 6.dp.toPx()
        val step = width / (window.count * if (hasOrder) FEWER else 1f)
        val end = width + window.back * step
        val visible = visibleCandles(candles, end, step, plot)

        val extras = buildList {
            if (coin.prevHigh > 0) add(coin.prevHigh)
            if (coin.prevLow > 0) add(coin.prevLow)
            if (sweepLevel != null && sweepLevel.second > 0) add(sweepLevel.second)
            tags.forEach { add(it.price) }
        }
        val values = visible.flatMap { (_, c) -> listOf(c.low, c.high) } + extras
        val low = values.min()
        val range = (values.max() - low).takeIf { it > 0 } ?: (values.max() * 0.01).takeIf { it > 0 } ?: 1.0
        val margin = maxOf(11.dp.toPx(), size.height * 0.105f)
        val y = { price: Double -> (margin + (low + range - price) / range * (size.height - 2 * margin)).toFloat() }
        val priceAt = { at: Float -> low + range - (at - margin) / (size.height - 2 * margin) * range }

        for (i in 1..4) {
            val at = size.height * i / 5
            drawLine(GRID, Offset(0f, at), Offset(plot, at), 1.dp.toPx())
            val room = tags.minOf { abs(y(it.price) - at) } * (FULL_HEIGHT.toPx() / size.height)
            val alpha = if (room < 20.dp.toPx()) 0f else if (room < 36.dp.toPx()) crowded() else 1f
            if (alpha > 0) axisText(measurer, price(priceAt(at), coin.decimals), at, Colors.Muted.copy(alpha), false)
        }

        clipRect(right = plot) {
            val levelEnd = if (hasOrder) end.coerceAtMost(plot) else plot
            if (coin.prevHigh > 0) drawDashes(Colors.Muted.copy(alpha = 0.45f), 0f, levelEnd, y(coin.prevHigh))
            if (coin.prevLow > 0) drawDashes(Colors.Muted.copy(alpha = 0.55f), 0f, levelEnd, y(coin.prevLow))
            if (hasOrder && end < plot) drawRiskRewardBox(shownEntry, shownStop, shownTarget, end, plot, y)
            if (sweepLevel != null && sweepLevel.second > 0) {
                val sy = y(sweepLevel.second)
                drawDashes(Colors.Green.copy(alpha = 0.65f), 0f, plot, sy)
                val label = "${sweepLevel.first} ${price(sweepLevel.second, coin.decimals)}"
                val layout = measurer.measure(label, textStyle(9.5, Colors.Green.copy(alpha = 0.9f), FontWeight.SemiBold), maxLines = 1)
                val top = (sy - layout.size.height - 2.dp.toPx()).coerceAtLeast(2.dp.toPx())
                drawText(layout, topLeft = Offset(4.dp.toPx(), top))
            }
            drawCandles(visible, end, step, y)
        }

        for (tag in tags) {
            val at = y(tag.price)
            drawDashes(tag.line, if (hasOrder) end.coerceAtMost(plot) else 0f, plot, at)
            drawRoundRect(tag.back, Offset(plot, at - 9.dp.toPx()), Size(AXIS.toPx(), 18.dp.toPx()), CornerRadius(3.dp.toPx()))
            axisText(measurer, price(tag.price, coin.decimals), at, tag.text, true)
        }
    }
}

private fun visibleCandles(candles: List<Candle>, end: Float, step: Float, plot: Float): List<Pair<Int, Candle>> {
    val last = candles.lastIndex
    val from = floor((end - plot) / step).toInt().coerceAtLeast(0)
    val to = ceil(end / step).toInt().coerceAtMost(last)
    return (from..to).map { it to candles[last - it] }
}

private fun DrawScope.drawRiskRewardBox(
    entry: Double,
    stopLoss: Double,
    takeProfit: Double,
    from: Float,
    to: Float,
    y: (Double) -> Float,
) {
    for ((price, color) in listOf(stopLoss to Colors.Red, takeProfit to Colors.Green)) {
        val (top, bottom) = listOf(y(entry), y(price)).sorted()
        drawRect(color, Offset(from, top), Size(to - from, bottom - top), alpha = 0.16f)
    }
}

private fun DrawScope.drawCandles(visible: List<Pair<Int, Candle>>, end: Float, step: Float, y: (Double) -> Float) {
    for ((i, candle) in visible) {
        val x = end - step * (i + 0.5f)
        val color = if (candle.close >= candle.open) Colors.Green else Colors.Red
        drawLine(color, Offset(x, y(candle.high)), Offset(x, y(candle.low)), 1.dp.toPx())
        val top = y(maxOf(candle.open, candle.close))
        val height = (y(minOf(candle.open, candle.close)) - top).coerceAtLeast(1.2.dp.toPx())
        drawRect(color, Offset(x - step * 0.33f, top), Size(step * 0.66f, height))
    }
}

private fun DrawScope.drawDashes(color: Color, from: Float, to: Float, y: Float) {
    val dash = 3.dp.toPx()
    drawLine(color, Offset(from, y), Offset(to, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
}

private fun DrawScope.axisText(measurer: TextMeasurer, text: String, y: Float, color: Color, bold: Boolean) {
    val weight = if (bold) FontWeight.SemiBold else FontWeight.Normal
    val layout = measurer.measure(text, textStyle(11, color, weight), maxLines = 1)
    drawText(layout, topLeft = Offset(size.width - 8.dp.toPx() - layout.size.width, y - layout.size.height / 2f))
}
