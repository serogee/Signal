package io.github.serogee.signal.ui.brkt

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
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

private data class OrderBoxState(
    val entry: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val startBarsBack: Float,
    val anchorAlpha: Float,
)

private data class OrderAnimKey(
    val anchored: Boolean,
    val entry: Double,
    val stopLoss: Double,
    val takeProfit: Double,
)

private fun mixDouble(from: Double, to: Double, part: Float): Double = from + (to - from) * part
private fun mixFloat(from: Float, to: Float, part: Float): Float = from + (to - from) * part

/** Index of the latest candle whose openTime <= [time], or -1 when [time] predates [candles]. */
internal fun brktCandleIndexAt(candles: List<Candle>, time: Long): Int {
    if (candles.isEmpty() || time < candles.first().openTime) return -1
    var lo = 0
    var hi = candles.lastIndex
    while (lo < hi) {
        val mid = (lo + hi + 1) ushr 1
        if (candles[mid].openTime <= time) lo = mid else hi = mid - 1
    }
    return lo
}

/**
 * Distance in bars back from the newest candle's right edge (`end`) to the center of the candle at [anchorTime].
 * Returns `0f` when [anchorTime] is null (Enter now mode, anchored at `end`).
 */
internal fun brktAnchorBarsBack(candles: List<Candle>, anchorTime: Long?): Float {
    if (anchorTime == null || candles.isEmpty()) return 0f
    val idx = brktCandleIndexAt(candles, anchorTime)
    return if (idx < 0) candles.size + 2f else (candles.lastIndex - idx) + 0.5f
}

/** Shared horizontal drag + 2-finger pinch-zoom gesture for Brkt price charts. */
internal suspend fun PointerInputScope.brktDragAndZoom(window: ChartWindow, total: Int) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    var sideways = false
    var moved = Offset.Zero
    while (true) {
        val event = awaitPointerEvent()
        val down = event.changes.filter { it.pressed }
        if (down.isEmpty()) break
        val pan = event.calculatePan()
        if (down.size > 1) {
            sideways = true
            window.zoom(event.calculateZoom(), total)
        } else if (!sideways) {
            moved += down[0].positionChange()
            if (moved.getDistance() < viewConfiguration.touchSlop) continue
            if (abs(moved.x) < abs(moved.y)) break
            sideways = true
        }
        window.move(pan.x / ((size.width - AXIS.toPx()) / window.count), total)
        event.changes.forEach { it.consume() }
    }
}

/**
 * Separates right-side axis tag pills vertically when price range compression (such as a large pre-entry wick)
 * would otherwise cause 18dp pills to overlap. Already non-overlapping positions are returned unchanged.
 */
internal fun resolveAxisTagY(rawYs: List<Float>, minGap: Float, minY: Float, maxY: Float): List<Float> {
    if (rawYs.isEmpty()) return emptyList()
    val clamped = rawYs.map { it.coerceIn(minY, maxY) }
    if (clamped.size == 1) return clamped
    val order = clamped.indices.sortedBy { clamped[it] }
    val pos = FloatArray(order.size) { clamped[order[it]] }
    for (k in 1 until pos.size) {
        if (pos[k] < pos[k - 1] + minGap) pos[k] = pos[k - 1] + minGap
    }
    if (pos[pos.lastIndex] > maxY) {
        pos[pos.lastIndex] = maxY
        for (k in pos.lastIndex - 1 downTo 0) {
            if (pos[k] > pos[k + 1] - minGap) {
                pos[k] = (pos[k + 1] - minGap).coerceAtLeast(minY)
            }
        }
    }
    val out = FloatArray(rawYs.size)
    for (k in order.indices) out[order[k]] = pos[k]
    return out.toList()
}

/**
 * Clean 1h / 1d breakout chart with yesterday's High/Low dashed levels and anchored shaded SL/TP risk-reward zones.
 * Open trades animate both horizontal entry anchor and vertical Entry/SL/TP when toggling Signal <-> Enter now.
 * Closed trade previews (`exitTime != null`) bound the shaded box cleanly from entry candle to exit candle.
 */
@Composable
fun BrktPriceChart(
    candles: List<Candle>,
    coin: BrktCoin,
    window: ChartWindow,
    showOrder: Boolean,
    crowded: () -> Float,
    modifier: Modifier,
    sweepLevel: Pair<String, Double>? = null,
    anchorTime: Long? = null,
    exitTime: Long? = null,
    exitWon: Boolean? = null,
    exitPrice: Double? = null,
) {
    val targetStartBarsBack = brktAnchorBarsBack(candles, anchorTime)
    val targetAnchorAlpha = if (anchorTime != null) 1f else 0f
    val target = OrderBoxState(
        entry = coin.entry,
        stopLoss = coin.stopLoss,
        takeProfit = coin.takeProfit,
        startBarsBack = targetStartBarsBack,
        anchorAlpha = targetAnchorAlpha,
    )
    val animKey = OrderAnimKey(
        anchored = anchorTime != null,
        entry = coin.entry,
        stopLoss = coin.stopLoss,
        takeProfit = coin.takeProfit,
    )
    var from by remember(coin.symbol, exitTime != null) { mutableStateOf(target) }
    var last by remember(coin.symbol, exitTime != null) { mutableStateOf(target) }
    var lastKey by remember(coin.symbol, exitTime != null) { mutableStateOf(animKey) }
    val glide = remember(coin.symbol, exitTime != null) { Animatable(1f) }
    LaunchedEffect(coin.symbol, exitTime != null, target) {
        val shouldAnimate = exitTime == null && showOrder && coin.hasTrade && last.entry > 0 && animKey != lastKey
        if (shouldAnimate) {
            from = OrderBoxState(
                entry = mixDouble(from.entry, last.entry, glide.value),
                stopLoss = mixDouble(from.stopLoss, last.stopLoss, glide.value),
                takeProfit = mixDouble(from.takeProfit, last.takeProfit, glide.value),
                startBarsBack = mixFloat(from.startBarsBack, last.startBarsBack, glide.value),
                anchorAlpha = mixFloat(from.anchorAlpha, last.anchorAlpha, glide.value),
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
    val shownEntry = mixDouble(from.entry, target.entry, glide.value)
    val shownStop = mixDouble(from.stopLoss, target.stopLoss, glide.value)
    val shownTarget = mixDouble(from.takeProfit, target.takeProfit, glide.value)
    val shownStartBarsBack = mixFloat(from.startBarsBack, target.startBarsBack, glide.value)
    val shownAnchorAlpha = mixFloat(from.anchorAlpha, target.anchorAlpha, glide.value)

    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        if (candles.isEmpty()) return@Canvas
        val hasOrder = showOrder && coin.hasTrade
        val isClosed = hasOrder && exitTime != null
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
        val hasRightLeeway = hasOrder && !isClosed
        val width = if (hasRightLeeway) plot * WITH_ORDER else plot - 6.dp.toPx()
        val step = width / (window.count * if (hasRightLeeway) FEWER else 1f)
        val end = width + window.back * step
        val visible = visibleCandles(candles, end, step, plot)

        val validExitPrice = exitPrice?.takeIf { it > 0.0 }
        val resolvedExitPrice = validExitPrice ?: if (exitWon != false) shownTarget else shownStop
        val extras = buildList {
            if (coin.prevHigh > 0) add(coin.prevHigh)
            if (coin.prevLow > 0) add(coin.prevLow)
            if (sweepLevel != null && sweepLevel.second > 0) add(sweepLevel.second)
            if (isClosed && validExitPrice != null) add(validExitPrice)
            tags.forEach { add(it.price) }
        }
        val values = visible.flatMap { (_, c) -> listOf(c.low, c.high) } + extras
        val low = values.min()
        val range = (values.max() - low).takeIf { it > 0 } ?: (values.max() * 0.01).takeIf { it > 0 } ?: 1.0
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

        val rawEntryX = if (isClosed) {
            val idx = brktCandleIndexAt(candles, anchorTime ?: candles.first().openTime)
            if (idx < 0) -step else end - step * ((candles.lastIndex - idx) + 0.5f)
        } else {
            end - shownStartBarsBack * step
        }
        val rawExitX = if (isClosed) {
            val exitLookup = (exitTime - 1L).coerceAtLeast(anchorTime ?: 0L)
            val exitIdx = brktCandleIndexAt(candles, exitLookup).coerceAtLeast(0)
            end - step * ((candles.lastIndex - exitIdx) + 0.5f)
        } else {
            plot
        }
        val boxFrom = rawEntryX.coerceIn(0f, plot)
        val boxTo = if (isClosed) {
            maxOf(rawExitX, rawEntryX + maxOf(step * 0.6f, 3.dp.toPx())).coerceIn(0f, plot)
        } else {
            plot
        }

        clipRect(right = plot) {
            val levelEnd = if (hasRightLeeway) end.coerceAtMost(plot) else plot
            if (coin.prevHigh > 0) drawDashes(Colors.Muted.copy(alpha = 0.45f), 0f, levelEnd, y(coin.prevHigh))
            if (coin.prevLow > 0) drawDashes(Colors.Muted.copy(alpha = 0.55f), 0f, levelEnd, y(coin.prevLow))
            if (hasOrder && boxFrom < boxTo) {
                drawRiskRewardBox(shownEntry, shownStop, shownTarget, boxFrom, boxTo, y)
            }
            if (hasOrder && shownAnchorAlpha > 0.01f && rawEntryX in 0f..plot) {
                val topY = minOf(y(shownStop), y(shownTarget))
                val botY = maxOf(y(shownStop), y(shownTarget))
                drawVerticalDashes(Colors.Text.copy(alpha = 0.28f * shownAnchorAlpha), rawEntryX, topY, botY)
            }
            if (isClosed && rawExitX in 0f..plot) {
                val exitY = y(resolvedExitPrice)
                val topY = minOf(y(shownStop), y(shownTarget), exitY)
                val botY = maxOf(y(shownStop), y(shownTarget), exitY)
                val exitColor = if (exitWon != false) Colors.Green else Colors.Red
                drawVerticalDashes(exitColor.copy(alpha = 0.34f), rawExitX, topY, botY)
            }
            if (sweepLevel != null && sweepLevel.second > 0) {
                val sy = y(sweepLevel.second)
                drawDashes(Colors.Green.copy(alpha = 0.65f), 0f, plot, sy)
                val label = "${sweepLevel.first} ${price(sweepLevel.second, coin.decimals)}"
                val layout = measurer.measure(label, textStyle(9.5, Colors.Green.copy(alpha = 0.9f), FontWeight.SemiBold), maxLines = 1)
                val top = (sy - layout.size.height - 2.dp.toPx()).coerceAtLeast(2.dp.toPx())
                drawText(layout, topLeft = Offset(4.dp.toPx(), top))
            }
            drawCandles(visible, end, step, y)
            if (hasOrder && shownAnchorAlpha > 0.01f && rawEntryX in 0f..plot) {
                val pt = Offset(rawEntryX, y(shownEntry))
                drawCircle(Colors.Black.copy(alpha = shownAnchorAlpha), 4.5.dp.toPx(), pt)
                drawCircle(Colors.Text.copy(alpha = shownAnchorAlpha), 3.dp.toPx(), pt)
            }
            if (isClosed && rawExitX in 0f..plot) {
                val exitColor = if (exitWon != false) Colors.Green else Colors.Red
                val exitY = y(resolvedExitPrice)
                val pt = Offset(rawExitX, exitY)
                drawCircle(Colors.Black, 4.5.dp.toPx(), pt)
                drawCircle(exitColor, 3.2.dp.toPx(), pt)
            }
        }

        tags.forEachIndexed { idx, tag ->
            val at = y(tag.price)
            val pillY = tagPillYs[idx]
            if (isClosed) {
                if (boxFrom < boxTo) {
                    drawLine(tag.line.copy(alpha = 0.85f), Offset(boxFrom, at), Offset(boxTo, at), 1.dp.toPx())
                }
                if (boxTo < plot) {
                    drawDashes(tag.line.copy(alpha = 0.35f), boxTo, plot, at)
                }
            } else {
                val lineStart = if (hasOrder) boxFrom else 0f
                drawDashes(tag.line, lineStart, plot, at)
            }
            drawRoundRect(tag.back, Offset(plot, pillY - halfTag), Size(AXIS.toPx(), 18.dp.toPx()), CornerRadius(3.dp.toPx()))
            axisText(measurer, price(tag.price, coin.decimals), pillY, tag.text, true)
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

private fun DrawScope.drawVerticalDashes(color: Color, x: Float, fromY: Float, toY: Float) {
    val dash = 3.dp.toPx()
    drawLine(color, Offset(x, fromY), Offset(x, toY), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
}

private fun DrawScope.axisText(measurer: TextMeasurer, text: String, y: Float, color: Color, bold: Boolean) {
    val weight = if (bold) FontWeight.SemiBold else FontWeight.Normal
    val layout = measurer.measure(text, textStyle(11, color, weight), maxLines = 1)
    drawText(layout, topLeft = Offset(size.width - 8.dp.toPx() - layout.size.width, y - layout.size.height / 2f))
}
