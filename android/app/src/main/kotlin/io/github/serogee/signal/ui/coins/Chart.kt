package io.github.serogee.signal.ui.coins

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.Lines
import io.github.serogee.signal.ui.brkt.BrktEase
import io.github.serogee.signal.ui.brkt.brktAnchorBarsBack
import io.github.serogee.signal.ui.brkt.resolveAxisTagY
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.textStyle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** What one time frame shows. The lines come from the server a moment after each candle closes. */
class ChartData(val candles: List<Candle>, val lines: Lines?) {
    /** Where the lines of this candle are. The newest candles use the last line until the server sends theirs. */
    fun lineIndex(candle: Candle): Int? {
        val lines = lines?.takeIf { it.step > 0 && it.line.isNotEmpty() } ?: return null
        val index = ((candle.openTime - lines.from) / lines.step).toInt()
        val last = lines.line.lastIndex
        return if (index in 0..last) index else last.takeIf { index in last..last + FRESH }
    }

    private companion object {
        const val FRESH = 3
    }
}

/** Which candles are visible: [count] of them, ending [back] candles before the newest one. */
class ChartWindow {
    var count by mutableFloatStateOf(CANDLES)
        private set
    var back by mutableFloatStateOf(0f)
        private set

    /** Moves by [candles], where more is further into the past. */
    fun move(candles: Float, total: Int) {
        back = (back + candles).coerceIn(0f, (total - MIN).coerceAtLeast(0f))
    }

    fun zoom(factor: Float, total: Int) {
        count = (count / factor).coerceIn(MIN, MAX)
        move(0f, total)
    }

    fun reset() {
        count = CANDLES
        back = 0f
    }

    private companion object {
        const val CANDLES = 56f
        const val MIN = 15f
        const val MAX = 200f
    }
}

/** A price with its own box on the axis and a dashed line. */
private class PriceTag(val price: Double, val line: Color, val back: Color, val text: Color)

private val GRID = Color(0xFF14171C)
val AXIS = 62.dp

/** How much of the width the candles take when the order is drawn to the right of them, and how many of them fit. */
private const val WITH_ORDER = 0.66f
private const val FEWER = 44f / 56

private val FULL_HEIGHT = 236.dp

private data class V5OrderBoxState(
    val entry: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val startBarsBack: Float,
    val anchorAlpha: Float,
)

private data class V5OrderAnimKey(
    val anchored: Boolean,
    val entry: Double,
    val stopLoss: Double,
    val takeProfit: Double,
)

private fun v5MixDouble(from: Double, to: Double, part: Float): Double = from + (to - from) * part
private fun v5MixFloat(from: Float, to: Float, part: Float): Float = from + (to - from) * part

/**
 * Candles with the Trend Magic line. The current time frame also shows the order, and the bigger one the price.
 * Open trades animate both horizontal entry anchor and vertical Entry/SL/TP over 240ms when toggling Signal <-> Enter now.
 * Prices between the tags have no room in a low chart, so they fade in with [crowded].
 */
@Composable
fun PriceChart(
    data: ChartData,
    coin: Coin,
    window: ChartWindow,
    isCurrent: Boolean,
    crowded: () -> Float,
    modifier: Modifier,
    anchorTime: Long? = null,
) {
    val order = isCurrent && coin.hasOrder
    val targetStartBarsBack = if (order) brktAnchorBarsBack(data.candles, anchorTime) else 0f
    val targetAnchorAlpha = if (order && anchorTime != null) 1f else 0f
    val target = V5OrderBoxState(
        entry = coin.entry,
        stopLoss = coin.stopLoss,
        takeProfit = coin.takeProfit,
        startBarsBack = targetStartBarsBack,
        anchorAlpha = targetAnchorAlpha,
    )
    val animKey = V5OrderAnimKey(
        anchored = anchorTime != null,
        entry = coin.entry,
        stopLoss = coin.stopLoss,
        takeProfit = coin.takeProfit,
    )
    var from by remember(coin.symbol, isCurrent) { mutableStateOf(target) }
    var last by remember(coin.symbol, isCurrent) { mutableStateOf(target) }
    var lastKey by remember(coin.symbol, isCurrent) { mutableStateOf(animKey) }
    val glide = remember(coin.symbol, isCurrent) { Animatable(1f) }
    LaunchedEffect(coin.symbol, isCurrent, target) {
        val shouldAnimate = order && last.entry > 0 && animKey != lastKey
        if (shouldAnimate) {
            from = V5OrderBoxState(
                entry = v5MixDouble(from.entry, last.entry, glide.value),
                stopLoss = v5MixDouble(from.stopLoss, last.stopLoss, glide.value),
                takeProfit = v5MixDouble(from.takeProfit, last.takeProfit, glide.value),
                startBarsBack = v5MixFloat(from.startBarsBack, last.startBarsBack, glide.value),
                anchorAlpha = v5MixFloat(from.anchorAlpha, last.anchorAlpha, glide.value),
            )
            last = target
            lastKey = animKey
            glide.snapTo(0f)
            glide.animateTo(1f, tween(240, easing = BrktEase))
        } else {
            from = target
            last = target
            lastKey = animKey
            glide.snapTo(1f)
        }
    }
    val shownEntry = v5MixDouble(from.entry, target.entry, glide.value)
    val shownStop = v5MixDouble(from.stopLoss, target.stopLoss, glide.value)
    val shownTarget = v5MixDouble(from.takeProfit, target.takeProfit, glide.value)
    val shownStartBarsBack = v5MixFloat(from.startBarsBack, target.startBarsBack, glide.value)
    val shownAnchorAlpha = v5MixFloat(from.anchorAlpha, target.anchorAlpha, glide.value)

    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val tags = when {
            order -> listOf(
                PriceTag(shownStop, Colors.Red, Colors.Red, Colors.OnRed),
                PriceTag(shownEntry, Colors.Text, Colors.Text, Colors.Black),
                PriceTag(shownTarget, Colors.Green, Colors.Green, Colors.OnGreen),
            )

            isCurrent && coin.side != null -> listOf(PriceTag(coin.entry, Colors.Faint, Colors.Tag, Colors.Text))
            coin.side == null -> listOf(
                PriceTag(data.candles.lastOrNull()?.close ?: coin.price, Colors.Faint, Colors.Tag, Colors.Text),
            )

            else -> listOf(
                PriceTag(data.candles.lastOrNull()?.close ?: coin.price, Colors.Text, Colors.Text, Colors.Black),
            )
        }
        val plot = size.width - AXIS.toPx()
        val width = if (order) plot * WITH_ORDER else plot - 6.dp.toPx()
        val step = width / (window.count * if (order) FEWER else 1f)
        // The place of the newest candle's right edge. It moves out of the chart when looking back.
        val end = width + window.back * step
        val visible = visibleCandles(data, end, step, plot)
        val values = visible.flatMap { (_, c) -> listOf(c.low, c.high) } +
            visible.mapNotNull { (_, c) -> data.lineIndex(c)?.let { data.lines!!.line[it].toDouble() } } +
            tags.map { it.price }
        val low = values.min()
        val range = (values.max() - low).takeIf { it > 0 } ?: (values.max() * 0.01)
        val margin = maxOf(11.dp.toPx(), size.height * 0.105f)
        val y = { price: Double -> (margin + (low + range - price) / range * (size.height - 2 * margin)).toFloat() }
        val priceAt = { at: Float -> low + range - (at - margin) / (size.height - 2 * margin) * range }
        val halfTag = 9.dp.toPx()
        val tagPillYs = resolveAxisTagY(
            rawYs = tags.map { y(it.price) },
            minGap = 19.dp.toPx(),
            minY = halfTag,
            maxY = (size.height - halfTag).coerceAtLeast(halfTag),
        )

        for (i in 1..4) {
            val at = size.height * i / 5
            drawLine(GRID, Offset(0f, at), Offset(plot, at), 1.dp.toPx())
            val room = tagPillYs.minOf { abs(it - at) } * (FULL_HEIGHT.toPx() / size.height)
            val alpha = if (room < 20.dp.toPx()) 0f else if (room < 36.dp.toPx()) crowded() else 1f
            if (alpha > 0) axisText(measurer, price(priceAt(at), coin.decimals), at, Colors.Muted.copy(alpha), false)
        }
        val rawEntryX = if (shownAnchorAlpha > 0.01f) end - shownStartBarsBack * step else end
        val boxFrom = rawEntryX.coerceIn(0f, plot)
        clipRect(right = plot) {
            if (order && boxFrom < plot) drawOrder(shownEntry, shownStop, shownTarget, boxFrom, plot, y)
            if (order && shownAnchorAlpha > 0.01f && rawEntryX in 0f..plot) {
                val topY = minOf(y(shownStop), y(shownTarget))
                val botY = maxOf(y(shownStop), y(shownTarget))
                val dash = 3.dp.toPx()
                drawLine(
                    Colors.Text.copy(alpha = 0.28f * shownAnchorAlpha),
                    Offset(rawEntryX, topY),
                    Offset(rawEntryX, botY),
                    1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
                )
            }
            drawCandles(visible, end, step, y)
            drawTrend(data, visible, end, step, y)
            if (order && shownAnchorAlpha > 0.01f && rawEntryX in 0f..plot) {
                val pt = Offset(rawEntryX, y(shownEntry))
                drawCircle(Colors.Black.copy(alpha = shownAnchorAlpha), 4.5.dp.toPx(), pt)
                drawCircle(Colors.Text.copy(alpha = shownAnchorAlpha), 3.dp.toPx(), pt)
            }
        }
        tags.forEachIndexed { idx, tag ->
            val at = y(tag.price)
            val pillY = tagPillYs[idx]
            val lineFrom = if (order) boxFrom.coerceAtMost(plot) else 0f
            drawDashes(tag.line, lineFrom, plot, at)
            if (abs(pillY - at) > 1f) {
                drawLine(tag.line.copy(alpha = 0.55f), Offset(plot - 6.dp.toPx(), at), Offset(plot, pillY), 1.dp.toPx())
            }
            drawRoundRect(tag.back, Offset(plot, pillY - halfTag), Size(AXIS.toPx(), 18.dp.toPx()), CornerRadius(3.dp.toPx()))
            axisText(measurer, price(tag.price, coin.decimals), pillY, tag.text, true)
        }
    }
}

/** The candles between the edges, with their distance from the newest one. */
private fun visibleCandles(data: ChartData, end: Float, step: Float, plot: Float): List<Pair<Int, Candle>> {
    val last = data.candles.lastIndex
    val from = floor((end - plot) / step).toInt().coerceAtLeast(0)
    val to = ceil(end / step).toInt().coerceAtMost(last)
    return (from..to).map { it to data.candles[last - it] }
}

private fun DrawScope.drawOrder(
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

private fun DrawScope.drawTrend(
    data: ChartData,
    visible: List<Pair<Int, Candle>>,
    end: Float,
    step: Float,
    y: (Double) -> Float,
) {
    val stairs = Path()
    var drawing = false
    for ((i, candle) in visible.asReversed()) {
        val index = data.lineIndex(candle)
        if (index == null) {
            drawing = false
            continue
        }
        val at = y(data.lines!!.line[index].toDouble())
        val left = end - step * (i + 1)
        if (drawing) stairs.lineTo(left, at) else stairs.moveTo(left, at)
        stairs.lineTo(left + step, at)
        drawing = true
    }
    drawPath(stairs, Colors.Trend, style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))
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

/** The MACD of the same candles, across the full width: faint bars, the MACD line, and its dashed signal. */
@Composable
fun MacdChart(data: ChartData, window: ChartWindow, hasOrder: Boolean, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val lines = data.lines
        val plot = size.width - AXIS.toPx()
        val step = plot / (window.count * if (hasOrder) FEWER else 1f)
        val end = plot + window.back * step
        val shown = visibleCandles(data, end, step, plot).mapNotNull { (i, c) -> data.lineIndex(c)?.let { i to it } }
        if (lines == null || shown.isEmpty()) return@Canvas
        val values = shown.flatMap { (_, at) -> listOf(lines.macd[at], lines.signal[at]) } + 0f
        val high = values.max()
        val range = (high - values.min()).takeIf { it > 0 } ?: 1f
        val margin = 5.dp.toPx()
        val y = { value: Float -> margin + (high - value) / range * (size.height - 2 * margin) }
        val x = { i: Int -> end - step * (i + 0.5f) }
        val curve = { curve: FloatArray ->
            Path().apply {
                shown.asReversed().forEachIndexed { n, (i, at) ->
                    if (n == 0) moveTo(x(i), y(curve[at])) else lineTo(x(i), y(curve[at]))
                }
            }
        }
        clipRect(right = plot) {
            for ((i, at) in shown) {
                val value = lines.macd[at]
                val top = minOf(y(0f), y(value))
                val color = if (value > 0) Colors.Green else Colors.Red
                drawRect(color, Offset(x(i) - step * 0.31f, top), Size(step * 0.62f, abs(y(0f) - y(value))), alpha = 0.38f)
            }
            drawLine(Color(0xFF3A404C), Offset(0f, y(0f)), Offset(plot, y(0f)), 1.dp.toPx())
            val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
            drawPath(curve(lines.signal), Colors.Signal, style = Stroke(1.6.dp.toPx(), pathEffect = dashes))
            drawPath(curve(lines.macd), Colors.Text, style = Stroke(1.8.dp.toPx(), join = StrokeJoin.Round))
        }
        axisText(measurer, "0", y(0f), Colors.Muted, false)
    }
}
