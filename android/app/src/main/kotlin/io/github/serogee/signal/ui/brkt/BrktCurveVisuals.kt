package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.CurvePoint
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.shortTime
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal val CURVE_ZOOM_STEPS = listOf(1.0f, 1.5f, 2.0f, 3.0f, 4.0f, 6.0f, 8.0f)
private const val MAX_RENDER_POINTS = 400
private const val MIN_CURVE_ZOOM = 1.0f
private const val MAX_CURVE_ZOOM = 8.0f
private const val DAY_MS_LONG = 86_400_000L
private val ReadoutDivider = Color(0xFF1F2430)

/** Chronological curve starting with origin (0R) at index 0 followed by one entry per trade. */
internal data class CurveSeries(
    val points: List<CurvePoint>,
    val hasExactTimestamps: Boolean,
) {
    val tradeCount: Int get() = (points.size - 1).coerceAtLeast(0)
}

/** Exact range statistics computed over trades (lo + 1)..hi in [CurveSeries]. */
internal data class CurveRangeStats(
    val lo: Int,
    val hi: Int,
    val trades: Int,
    val netR: Double,
    val netUsdt: Double?,
    val maxDd: Double,
    val ddPeakIdx: Int,
    val ddTroughIdx: Int,
    val wins: Int,
    val losses: Int,
    val winRatePct: Int,
    val avgRPerTrade: Double,
)

/** Visible fractional index window inside a [CurveSeries]. */
internal data class CurveViewport(
    val start: Float,
    val end: Float,
    val span: Float,
    val iMin: Int,
    val iMax: Int,
)

/** Maximum meaningful curve zoom so viewport span never collapses below 1 trade interval. */
internal fun effectiveMaxCurveZoom(pointCount: Int): Float =
    (pointCount - 1).toFloat().coerceIn(MIN_CURVE_ZOOM, MAX_CURVE_ZOOM)

/** Zoom button steps capped to [effectiveMaxCurveZoom] so the + button disables at true max zoom. */
internal fun curveZoomStepsFor(pointCount: Int): List<Float> {
    val maxZoom = effectiveMaxCurveZoom(pointCount)
    val base = CURVE_ZOOM_STEPS.filter { it <= maxZoom + 0.01f }
    if (base.isEmpty()) return listOf(MIN_CURVE_ZOOM)
    return if (maxZoom > base.last() + 0.05f) base + maxZoom else base
}

/** Shared local-date same-day predicate used consistently across Curve X-axis, readout, and range selection. */
internal fun curvePointsSameDay(startMs: Long, endMs: Long, zone: ZoneId): Boolean {
    val startDate = Instant.ofEpochMilli(startMs).atZone(zone).toLocalDate()
    val endDate = Instant.ofEpochMilli(endMs).atZone(zone).toLocalDate()
    return startDate == endDate
}

/**
 * Slices a newest-first trade list matching chronological curve indices `(startIdx + 1)..endIdx`
 * without ever throwing [IndexOutOfBoundsException] if the curve shrinks before anchors re-clamp.
 */
internal fun <T> sliceNewestFirstByCurveRange(
    newestFirst: List<T>,
    startIdx: Int,
    endIdx: Int,
): List<T> {
    val n = newestFirst.size
    if (n == 0) return emptyList()
    val lo = startIdx.coerceIn(0, n)
    val hi = endIdx.coerceIn(lo, n)
    return if (lo >= hi) emptyList() else newestFirst.subList(n - hi, n - lo)
}

/** Hoisted zoom, pan, and 2-point range selection state shared by Inline and Expanded Curve views. */
internal class CurveInteractionState {
    var zoom by mutableFloatStateOf(MIN_CURVE_ZOOM)
    var panStart by mutableFloatStateOf(0f)
    var anchorA by mutableStateOf<Int?>(null)
    var anchorB by mutableStateOf<Int?>(null)

    /** Clamps zoom, pan, and anchors for [pointCount]. Returns true if either anchor changed. */
    fun clampFor(pointCount: Int): Boolean {
        val prevA = anchorA
        val prevB = anchorB
        if (pointCount <= 1) {
            resetAll()
            return prevA != null || prevB != null
        }
        val maxIdx = (pointCount - 1).toFloat()
        val maxZoom = effectiveMaxCurveZoom(pointCount)
        zoom = if (pointCount <= 2) MIN_CURVE_ZOOM else zoom.coerceIn(MIN_CURVE_ZOOM, maxZoom)
        val span = (maxIdx / zoom).coerceAtLeast(1f)
        panStart = panStart.coerceIn(0f, (maxIdx - span).coerceAtLeast(0f))
        if (anchorA != null && anchorA !in 0 until pointCount) anchorA = null
        if (anchorB != null && anchorB !in 0 until pointCount) anchorB = null
        if (anchorA == null) anchorB = null
        return anchorA != prevA || anchorB != prevB
    }

    fun zoomTo(nextZoom: Float, pointCount: Int, focalFrac: Float = 0.5f) {
        if (pointCount <= 2) {
            zoom = MIN_CURVE_ZOOM
            panStart = 0f
            return
        }
        val maxIdx = (pointCount - 1).toFloat()
        val maxZoom = effectiveMaxCurveZoom(pointCount)
        val oldSpan = (maxIdx / zoom.coerceIn(MIN_CURVE_ZOOM, maxZoom)).coerceAtLeast(1f)
        val focalIdx = panStart + focalFrac.coerceIn(0f, 1f) * oldSpan
        val clamped = nextZoom.coerceIn(MIN_CURVE_ZOOM, maxZoom)
        val newSpan = (maxIdx / clamped).coerceAtLeast(1f)
        zoom = clamped
        panStart = (focalIdx - focalFrac.coerceIn(0f, 1f) * newSpan)
            .coerceIn(0f, (maxIdx - newSpan).coerceAtLeast(0f))
    }

    fun panTo(nextPan: Float, pointCount: Int) {
        if (pointCount <= 2) {
            panStart = 0f
            return
        }
        val maxIdx = (pointCount - 1).toFloat()
        val maxZoom = effectiveMaxCurveZoom(pointCount)
        val span = (maxIdx / zoom.coerceIn(MIN_CURVE_ZOOM, maxZoom)).coerceAtLeast(1f)
        panStart = nextPan.coerceIn(0f, (maxIdx - span).coerceAtLeast(0f))
    }

    fun clearSelection() {
        anchorA = null
        anchorB = null
    }

    fun resetAll() {
        zoom = MIN_CURVE_ZOOM
        panStart = 0f
        anchorA = null
        anchorB = null
    }
}

/**
 * Prepends an origin anchor (0R) at index 0 onto [points]. When [points] is empty but legacy
 * [fallbackCurve] is non-empty, synthesizes evenly spaced timestamps across [fromMs]..[toMs].
 */
internal fun buildCurveSeries(
    points: List<CurvePoint>,
    fallbackCurve: List<Float>,
    fromMs: Long,
    toMs: Long,
): CurveSeries {
    if (points.isNotEmpty()) {
        val firstTime = points.first().time
        val originTime = if (fromMs > 0L) min(fromMs, firstTime) else firstTime
        val origin = CurvePoint(time = originTime, r = 0.0)
        return CurveSeries(points = listOf(origin) + points, hasExactTimestamps = true)
    }
    if (fallbackCurve.isNotEmpty()) {
        val count = fallbackCurve.size
        val endMs = if (toMs > 0L) toMs else count * 3_600_000L
        val startMs = if (fromMs > 0L && fromMs < endMs) {
            fromMs
        } else {
            (endMs - count * 3_600_000L).coerceAtLeast(0L)
        }
        val spanMs = (endMs - startMs).coerceAtLeast(count.toLong())
        val origin = CurvePoint(time = startMs, r = 0.0)
        val synthetic = fallbackCurve.mapIndexed { idx, value ->
            val t = startMs + (spanMs * (idx + 1)) / count
            CurvePoint(time = t, r = value.toDouble())
        }
        return CurveSeries(points = listOf(origin) + synthetic, hasExactTimestamps = false)
    }
    return CurveSeries(points = emptyList(), hasExactTimestamps = false)
}

/** Computes exact Net R, Max Drawdown (peak and trough indices), Win/Loss, Avg R/trade, and optional USDT. */
internal fun computeCurveRangeStats(series: CurveSeries, aIdx: Int, bIdx: Int): CurveRangeStats {
    val pts = series.points
    if (pts.isEmpty()) {
        return CurveRangeStats(0, 0, 0, 0.0, null, 0.0, 0, 0, 0, 0, 0, 0.0)
    }
    val lo = min(aIdx, bIdx).coerceIn(0, pts.lastIndex)
    val hi = max(aIdx, bIdx).coerceIn(0, pts.lastIndex)
    val baseR = pts[lo].r
    val netR = pts[hi].r - baseR
    var peakR = baseR
    var peakIdx = lo
    var maxDd = 0.0
    var ddPeakIdx = lo
    var ddTroughIdx = lo
    var wins = 0
    var losses = 0
    var sumUsdt = 0.0
    var allHaveUsdt = hi > lo

    for (i in (lo + 1)..hi) {
        val pt = pts[i]
        val prev = pts[i - 1]
        val isWin = pt.won ?: (pt.r > prev.r + 1e-9)
        if (isWin) wins++ else losses++
        val u = pt.usdt
        if (u != null) {
            sumUsdt += u
        } else {
            allHaveUsdt = false
        }
        if (pt.r > peakR) {
            peakR = pt.r
            peakIdx = i
        }
        val dd = pt.r - peakR
        if (dd < maxDd) {
            maxDd = dd
            ddPeakIdx = peakIdx
            ddTroughIdx = i
        }
    }

    val trades = hi - lo
    val wr = if (trades > 0) ((wins * 100.0) / trades).roundToInt() else 0
    val avg = if (trades > 0) netR / trades else 0.0
    return CurveRangeStats(
        lo = lo,
        hi = hi,
        trades = trades,
        netR = netR,
        netUsdt = if (allHaveUsdt && trades > 0) sumUsdt else null,
        maxDd = maxDd,
        ddPeakIdx = ddPeakIdx,
        ddTroughIdx = ddTroughIdx,
        wins = wins,
        losses = losses,
        winRatePct = wr,
        avgRPerTrade = avg,
    )
}

internal fun curveViewportOf(pointCount: Int, zoom: Float, panStart: Float): CurveViewport {
    if (pointCount <= 1) return CurveViewport(0f, 0f, 1f, 0, 0)
    val maxIdx = (pointCount - 1).toFloat()
    val maxZoom = effectiveMaxCurveZoom(pointCount)
    val safeZoom = if (pointCount <= 2) MIN_CURVE_ZOOM else zoom.coerceIn(MIN_CURVE_ZOOM, maxZoom)
    val span = (maxIdx / safeZoom).coerceAtLeast(1f)
    val start = panStart.coerceIn(0f, (maxIdx - span).coerceAtLeast(0f))
    val end = (start + span).coerceAtMost(maxIdx)
    val iMin = floor(start).toInt().coerceIn(0, pointCount - 1)
    val iMax = ceil(end).toInt().coerceIn(iMin, pointCount - 1)
    return CurveViewport(start = start, end = end, span = span, iMin = iMin, iMax = iMax)
}

/** Downsamples a large slice [fromIdx]..[toIdx] into column min/max anchors while preserving peaks and troughs. */
internal fun downsampleCurveIndices(
    points: List<CurvePoint>,
    fromIdx: Int,
    toIdx: Int,
    maxPoints: Int = MAX_RENDER_POINTS,
): List<Int> {
    if (points.isEmpty()) return emptyList()
    val lo = fromIdx.coerceIn(0, points.lastIndex)
    val hi = toIdx.coerceIn(lo, points.lastIndex)
    val count = hi - lo + 1
    if (count <= maxPoints || maxPoints < 4) {
        return (lo..hi).toList()
    }
    val buckets = (maxPoints / 2).coerceAtLeast(2)
    val out = ArrayList<Int>(buckets * 2 + 2)
    out += lo
    val innerSpan = (hi - lo - 1).coerceAtLeast(1)
    for (b in 0 until buckets) {
        val bStart = lo + 1 + (b * innerSpan) / buckets
        val bEnd = (lo + 1 + ((b + 1) * innerSpan) / buckets - 1).coerceAtMost(hi - 1)
        if (bStart > bEnd) continue
        var minIdx = bStart
        var maxIdx = bStart
        var minR = points[bStart].r
        var maxR = points[bStart].r
        for (i in (bStart + 1)..bEnd) {
            val r = points[i].r
            if (r < minR) {
                minR = r
                minIdx = i
            }
            if (r > maxR) {
                maxR = r
                maxIdx = i
            }
        }
        if (minIdx == maxIdx) {
            out += minIdx
        } else if (minIdx < maxIdx) {
            out += minIdx
            out += maxIdx
        } else {
            out += maxIdx
            out += minIdx
        }
    }
    if (out.last() != hi) out += hi
    return out
}

internal fun buildCurveRangeSelection(
    series: CurveSeries,
    aIdx: Int,
    bIdx: Int,
    zone: ZoneId,
    sameDay: Boolean,
): BrktVisualSelection.Range {
    val stats = computeCurveRangeStats(series, aIdx, bIdx)
    val pts = series.points
    val firstTradeIdx = (stats.lo + 1).coerceAtMost(stats.hi)
    val firstTradeTime = pts[firstTradeIdx].time
    val lastTradeTime = pts[stats.hi].time
    val startDate = Instant.ofEpochMilli(pts[stats.lo].time).atZone(zone).toLocalDate()
    val endDate = Instant.ofEpochMilli(lastTradeTime).atZone(zone).toLocalDate()
    val effectiveSameDay = sameDay || startDate == endDate
    val showYear = startDate.year != endDate.year
    val startLabel = formatCurveDateLabel(pts[stats.lo].time, zone, effectiveSameDay, showYear)
    val endLabel = formatCurveDateLabel(lastTradeTime, zone, effectiveSameDay, showYear)
    return BrktVisualSelection.Range(
        key = "range-${stats.lo}-${stats.hi}",
        label = "$startLabel to $endLabel",
        r = stats.netR,
        won = stats.wins,
        lost = stats.losses,
        startIdx = stats.lo,
        endIdx = stats.hi,
        firstTradeTimeMs = firstTradeTime,
        lastTradeTimeMs = lastTradeTime,
        startDate = startDate,
        endDate = endDate,
        hasExactTimestamps = series.hasExactTimestamps,
        maxDd = stats.maxDd,
        netUsdt = stats.netUsdt,
    )
}

private fun formatCurveDateLabel(
    ms: Long,
    zone: ZoneId,
    sameDay: Boolean,
    showYear: Boolean,
): String {
    if (sameDay) return shortTime(ms, zone)
    val zdt = Instant.ofEpochMilli(ms).atZone(zone)
    val base = "${monthShort(zdt.monthValue)} ${zdt.dayOfMonth}"
    return if (showYear) "$base, ${String.format(Locale.US, "%02d", zdt.year % 100)}" else base
}

private fun formatCurveAxisDate(
    ms: Long,
    zone: ZoneId,
    sameDay: Boolean,
    multiYear: Boolean,
): String {
    if (sameDay) return shortTime(ms, zone)
    val zdt = Instant.ofEpochMilli(ms).atZone(zone)
    return if (multiYear) {
        "${monthShort(zdt.monthValue)} ${String.format(Locale.US, "%02d", zdt.year % 100)}"
    } else {
        "${monthShort(zdt.monthValue)} ${zdt.dayOfMonth}"
    }
}

private fun formatCurveSignedR(value: Double, digits: Int): String {
    val bd = BigDecimal.valueOf(abs(value)).setScale(digits, RoundingMode.HALF_UP)
    val zero = bd.compareTo(BigDecimal.ZERO) == 0
    val prefix = when {
        zero -> ""
        value > 0.0 -> "+"
        else -> "\u2212"
    }
    return "$prefix${bd.toPlainString()}R"
}

private fun formatCurveSignedUsdt(value: Double): String {
    val bd = BigDecimal.valueOf(abs(value)).setScale(2, RoundingMode.HALF_UP)
    val zero = bd.compareTo(BigDecimal.ZERO) == 0
    val prefix = when {
        zero -> ""
        value > 0.0 -> "+"
        else -> "\u2212"
    }
    return "$prefix$${bd.toPlainString()}"
}

private enum class CurveGestureMode { Pending, DragA, DragB, Pan, Pinch }

/**
 * Interactive zoomable, pannable, 2-tap range-selectable equity curve canvas with dynamic Y-axis
 * auto-fit and red Max Drawdown peak-to-trough highlighting.
 */
@Composable
internal fun BrktInteractiveCurveCanvas(
    series: CurveSeries,
    totalR: Double,
    state: CurveInteractionState,
    zone: ZoneId,
    fromLabel: String,
    toLabel: String,
    sameDay: Boolean,
    onSelectRange: (BrktVisualSelection.Range?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pointCount = series.points.size
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val padLeftPx = with(density) { 44.dp.toPx() }
    val padRightPx = with(density) { 10.dp.toPx() }
    val padTopPx = with(density) { 14.dp.toPx() }
    val padBottomPx = with(density) { 22.dp.toPx() }
    val grabRadiusPx = with(density) { 22.dp.toPx() }

    val currentSeries by rememberUpdatedState(series)
    val currentZone by rememberUpdatedState(zone)
    val currentSameDay by rememberUpdatedState(sameDay)
    val currentOnSelectRange by rememberUpdatedState(onSelectRange)

    fun notifySelection() {
        val s = currentSeries
        val a = state.anchorA
        val b = state.anchorB
        if (a != null && b != null && a != b && a in s.points.indices && b in s.points.indices) {
            currentOnSelectRange(buildCurveRangeSelection(s, a, b, currentZone, currentSameDay))
        } else {
            currentOnSelectRange(null)
        }
    }

    LaunchedEffect(series.points) {
        val hadRange = state.anchorA != null && state.anchorB != null && state.anchorA != state.anchorB
        val mutated = state.clampFor(series.points.size)
        if (mutated || hadRange) {
            notifySelection()
        }
    }

    val totalText = formatCurveSignedR(totalR, 1)
    val safeA = state.anchorA?.takeIf { it in series.points.indices }
    val safeB = state.anchorB?.takeIf { it in series.points.indices }
    val hasRange = safeA != null && safeB != null && safeA != safeB
    val rangeStats = if (hasRange) computeCurveRangeStats(series, safeA, safeB) else null
    val view = curveViewportOf(pointCount, state.zoom, state.panStart)

    Box(
        modifier
            .clip(RoundedCornerShape(7.dp))
            .background(VizViewport)
            .semantics { contentDescription = "Running total, ending at $totalText" }
            .pointerInput(state, padLeftPx, padRightPx, grabRadiusPx, touchSlop) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val s = currentSeries
                    if (s.points.size < 2) return@awaitEachGesture

                    val plotW = (size.width - padLeftPx - padRightPx).coerceAtLeast(1f)
                    val plotRight = size.width - padRightPx
                    val downView = curveViewportOf(s.points.size, state.zoom, state.panStart)
                    fun idxToX(idx: Int, v: CurveViewport): Float =
                        padLeftPx + ((idx - v.start) / v.span.coerceAtLeast(1e-6f)) * plotW
                    fun xToIdx(x: Float, v: CurveViewport): Int {
                        val frac = (x - padLeftPx) / plotW
                        return (v.start + frac * v.span).roundToInt().coerceIn(0, s.points.lastIndex)
                    }

                    val a = state.anchorA?.takeIf { it in s.points.indices }
                    val b = state.anchorB?.takeIf { it in s.points.indices }
                    val ax = a?.let { idxToX(it, downView) }?.takeIf { it in (padLeftPx - 1f)..(plotRight + 1f) }
                    val bx = b?.let { idxToX(it, downView) }?.takeIf { it in (padLeftPx - 1f)..(plotRight + 1f) }
                    val distA = ax?.let { abs(down.position.x - it) } ?: Float.POSITIVE_INFINITY
                    val distB = bx?.let { abs(down.position.x - it) } ?: Float.POSITIVE_INFINITY

                    val candidateHandle = when {
                        distA <= grabRadiusPx && distA <= distB -> CurveGestureMode.DragA
                        distB <= grabRadiusPx -> CurveGestureMode.DragB
                        else -> null
                    }
                    var mode = CurveGestureMode.Pending
                    var dragged = false
                    var startPan = state.panStart
                    val startX = down.position.x
                    val startY = down.position.y
                    var lastReleaseUnconsumed = true

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            lastReleaseUnconsumed = event.changes.none { it.isConsumed }
                            if (mode == CurveGestureMode.Pinch) {
                                event.changes.forEach { it.consume() }
                            }
                            break
                        }

                        if (pressed.size >= 2) {
                            mode = CurveGestureMode.Pinch
                            dragged = true
                            val gestureZoom = event.calculateZoom()
                            if (abs(gestureZoom - 1f) > 0.005f) {
                                val centroidX = event.calculateCentroid().x
                                val focalFrac = ((centroidX - padLeftPx) / plotW).coerceIn(0f, 1f)
                                state.zoomTo(state.zoom * gestureZoom, s.points.size, focalFrac)
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        val change = pressed.first()
                        val curX = change.position.x
                        val curY = change.position.y
                        val dx = curX - startX
                        val dy = curY - startY

                        when (mode) {
                            CurveGestureMode.DragA -> {
                                dragged = true
                                val v = curveViewportOf(s.points.size, state.zoom, state.panStart)
                                state.anchorA = xToIdx(curX, v)
                                notifySelection()
                                change.consume()
                            }
                            CurveGestureMode.DragB -> {
                                dragged = true
                                val v = curveViewportOf(s.points.size, state.zoom, state.panStart)
                                state.anchorB = xToIdx(curX, v)
                                notifySelection()
                                change.consume()
                            }
                            CurveGestureMode.Pending -> {
                                if (abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.15f) {
                                    // Yield vertical gestures immediately to parent LazyColumn scroll.
                                    return@awaitEachGesture
                                }
                                if (abs(dx) > touchSlop) {
                                    dragged = true
                                    if (candidateHandle != null) {
                                        mode = candidateHandle
                                        val v = curveViewportOf(s.points.size, state.zoom, state.panStart)
                                        if (mode == CurveGestureMode.DragA) {
                                            state.anchorA = xToIdx(curX, v)
                                        } else {
                                            state.anchorB = xToIdx(curX, v)
                                        }
                                        notifySelection()
                                        change.consume()
                                    } else if (state.zoom > 1.01f) {
                                        mode = CurveGestureMode.Pan
                                        startPan = state.panStart
                                        val v = curveViewportOf(s.points.size, state.zoom, startPan)
                                        val dxIdx = (-dx / plotW) * v.span
                                        state.panTo(startPan + dxIdx, s.points.size)
                                        change.consume()
                                    }
                                }
                            }
                            CurveGestureMode.Pan -> {
                                val v = curveViewportOf(s.points.size, state.zoom, startPan)
                                val dxIdx = (-dx / plotW) * v.span
                                state.panTo(startPan + dxIdx, s.points.size)
                                change.consume()
                            }
                            CurveGestureMode.Pinch -> {
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }

                    if ((mode == CurveGestureMode.DragA || mode == CurveGestureMode.DragB) &&
                        state.anchorA != null && state.anchorA == state.anchorB
                    ) {
                        state.anchorB = null
                        notifySelection()
                    } else if (!dragged && mode == CurveGestureMode.Pending && !down.isConsumed && lastReleaseUnconsumed) {
                        val v = curveViewportOf(s.points.size, state.zoom, state.panStart)
                        val tappedIdx = xToIdx(startX, v)
                        val curA = state.anchorA?.takeIf { it in s.points.indices }
                        val curB = state.anchorB?.takeIf { it in s.points.indices }
                        when {
                            curA == null || curB != null -> {
                                state.anchorA = tappedIdx
                                state.anchorB = null
                            }
                            tappedIdx == curA -> {
                                state.anchorA = null
                                state.anchorB = null
                            }
                            else -> {
                                state.anchorB = tappedIdx
                            }
                        }
                        notifySelection()
                    }
                }
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            val pts = series.points
            if (pts.size < 2) return@Canvas

            val plotW = (size.width - padLeftPx - padRightPx).coerceAtLeast(1f)
            val plotH = (size.height - padTopPx - padBottomPx).coerceAtLeast(1f)

            // Dynamic Y-axis auto-fit to the visible slice
            var yMin = Double.POSITIVE_INFINITY
            var yMax = Double.NEGATIVE_INFINITY
            for (i in view.iMin..view.iMax) {
                val r = pts[i].r
                if (r < yMin) yMin = r
                if (r > yMax) yMax = r
            }
            if (state.zoom <= 1.01f) {
                yMin = min(yMin, 0.0)
                yMax = max(yMax, 0.0)
            }
            val padR = max(0.8, (yMax - yMin) * 0.13)
            yMin -= padR
            yMax += padR
            val ySpan = max(0.1, yMax - yMin)

            fun idxToX(idx: Int): Float =
                padLeftPx + ((idx - view.start) / view.span.coerceAtLeast(1e-6f)) * plotW
            fun rToY(value: Double): Float =
                padTopPx + ((yMax - value) / ySpan).toFloat() * plotH

            // Grid lines & sticky left Y-axis ticks
            val yTicks = listOf(yMax - padR * 0.35, (yMax + yMin) / 2.0, yMin + padR * 0.35)
            val yDigits = if (yMax - yMin < 8.0) 1 else 0
            val labelRight = padLeftPx - 5.dp.toPx()
            if (plotH >= 8f) {
                for (tv in yTicks) {
                    val y = rToY(tv)
                    drawLine(Colors.Line, Offset(padLeftPx, y), Offset(size.width - padRightPx, y), 1.dp.toPx())
                    val layout = measurer.measure(formatCurveSignedR(tv, yDigits), textStyle(9.5, Colors.Muted, FontWeight.Normal))
                    val maxLabelY = (size.height - padBottomPx - layout.size.height).coerceAtLeast(0f)
                    drawText(
                        layout,
                        topLeft = Offset(
                            (labelRight - layout.size.width).coerceAtLeast(1f),
                            (y - layout.size.height / 2f).coerceIn(0f, maxLabelY),
                        ),
                    )
                }
            }
            drawLine(Colors.Line, Offset(padLeftPx, padTopPx), Offset(padLeftPx, padTopPx + plotH), 1.dp.toPx())

            // Dashed 0R baseline whenever 0 is inside visible Y bounds
            if (0.0 in yMin..yMax) {
                val y0 = rToY(0.0)
                val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                drawLine(
                    Color(0xFF3A404C),
                    Offset(padLeftPx, y0),
                    Offset(size.width - padRightPx, y0),
                    1.dp.toPx(),
                    pathEffect = dash,
                )
            }

            val overallColor = if (totalR < 0.0) Colors.Red else Colors.Green
            val visibleIndices = downsampleCurveIndices(pts, view.iMin, view.iMax)

            clipRect(left = padLeftPx, top = padTopPx, right = size.width - padRightPx, bottom = padTopPx + plotH) {
                // Shaded selected range band
                if (rangeStats != null) {
                    val x1 = idxToX(rangeStats.lo)
                    val x2 = idxToX(rangeStats.hi)
                    val tint = if (rangeStats.netR < 0.0) Colors.Red else Colors.Green
                    drawRect(
                        color = tint.copy(alpha = 0.12f),
                        topLeft = Offset(min(x1, x2), padTopPx),
                        size = Size(abs(x2 - x1), plotH),
                    )
                }

                // Main curve path
                val mainLine = Path()
                visibleIndices.forEachIndexed { pos, idx ->
                    val x = idxToX(idx)
                    val y = rToY(pts[idx].r)
                    if (pos == 0) mainLine.moveTo(x, y) else mainLine.lineTo(x, y)
                }
                if (!hasRange && visibleIndices.size >= 2) {
                    val baseY = rToY(0.0).coerceIn(padTopPx, padTopPx + plotH)
                    val area = Path().apply {
                        addPath(mainLine)
                        lineTo(idxToX(visibleIndices.last()), baseY)
                        lineTo(idxToX(visibleIndices.first()), baseY)
                        close()
                    }
                    drawPath(area, overallColor, alpha = 0.11f)
                }
                drawPath(
                    mainLine,
                    color = overallColor.copy(alpha = if (hasRange) 0.34f else 1f),
                    style = Stroke(2.dp.toPx(), join = StrokeJoin.Round),
                )

                // Highlighted selected curve segment + Max Drawdown peak-to-trough segment
                if (rangeStats != null) {
                    val segLo = max(rangeStats.lo, view.iMin)
                    val segHi = min(rangeStats.hi, view.iMax)
                    if (segLo <= segHi) {
                        val segColor = if (rangeStats.netR < 0.0) Colors.Red else Colors.Green
                        val segIndices = downsampleCurveIndices(pts, segLo, segHi)
                        val segPath = Path()
                        segIndices.forEachIndexed { pos, idx ->
                            val x = idxToX(idx)
                            val y = rToY(pts[idx].r)
                            if (pos == 0) segPath.moveTo(x, y) else segPath.lineTo(x, y)
                        }
                        drawPath(segPath, segColor, style = Stroke(2.4.dp.toPx(), join = StrokeJoin.Round))
                    }

                    if (rangeStats.maxDd < -1e-4 && rangeStats.ddTroughIdx > rangeStats.ddPeakIdx) {
                        val ddLo = max(rangeStats.ddPeakIdx, view.iMin)
                        val ddHi = min(rangeStats.ddTroughIdx, view.iMax)
                        if (ddLo <= ddHi) {
                            val ddIndices = downsampleCurveIndices(pts, ddLo, ddHi)
                            val ddPath = Path()
                            ddIndices.forEachIndexed { pos, idx ->
                                val x = idxToX(idx)
                                val y = rToY(pts[idx].r)
                                if (pos == 0) ddPath.moveTo(x, y) else ddPath.lineTo(x, y)
                            }
                            drawPath(ddPath, Colors.Red, style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round))
                        }

                        val px = idxToX(rangeStats.ddPeakIdx)
                        val py = rToY(pts[rangeStats.ddPeakIdx].r)
                        val tx = idxToX(rangeStats.ddTroughIdx)
                        val ty = rToY(pts[rangeStats.ddTroughIdx].r)
                        val ddDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                        drawLine(Colors.Red.copy(alpha = 0.72f), Offset(px, py), Offset(tx, py), 1.2.dp.toPx(), pathEffect = ddDash)
                        drawLine(Colors.Red.copy(alpha = 0.72f), Offset(tx, py), Offset(tx, ty), 1.2.dp.toPx(), pathEffect = ddDash)
                    }
                }
            }

            // Unclipped foreground markers (terminal dot, DD trough dot, anchor pins & drag handles)
            val plotRight = size.width - padRightPx
            if (!hasRange && view.iMax == pts.lastIndex) {
                val endX = idxToX(pts.lastIndex)
                if (endX in (padLeftPx - 1f)..(plotRight + 1f)) {
                    drawCircle(overallColor, 3.2.dp.toPx(), Offset(endX, rToY(pts.last().r)))
                }
            }
            if (rangeStats != null && rangeStats.maxDd < -1e-4 && rangeStats.ddTroughIdx > rangeStats.ddPeakIdx) {
                val tx = idxToX(rangeStats.ddTroughIdx)
                if (tx in (padLeftPx - 1f)..(plotRight + 1f)) {
                    drawCircle(Colors.Red, 3.5.dp.toPx(), Offset(tx, rToY(pts[rangeStats.ddTroughIdx].r)))
                }
            }
            fun drawAnchor(idx: Int) {
                val x = idxToX(idx)
                if (x !in (padLeftPx - 1f)..(plotRight + 1f)) return
                val y = rToY(pts[idx].r)
                drawLine(Colors.Blue, Offset(x, padTopPx), Offset(x, padTopPx + plotH), 1.4.dp.toPx())
                drawCircle(VizViewport, 5.2.dp.toPx(), Offset(x, y))
                drawCircle(Colors.Blue, 3.8.dp.toPx(), Offset(x, y))
                val handleY = padTopPx + 6.dp.toPx()
                drawCircle(VizViewport, 6.4.dp.toPx(), Offset(x, handleY))
                drawCircle(Colors.Blue, 4.8.dp.toPx(), Offset(x, handleY))
            }
            if (safeA != null) drawAnchor(safeA)
            if (safeB != null && safeB != safeA) drawAnchor(safeB)

            // Bottom X-axis labels
            if (size.height >= padBottomPx && plotW >= 16f) {
                val showLegacyEndpoints = !series.hasExactTimestamps && state.zoom <= 1.01f
                if (showLegacyEndpoints) {
                    val leftL = measurer.measure(fromLabel, textStyle(9.5, Colors.Muted, FontWeight.Normal))
                    val rightL = measurer.measure(toLabel, textStyle(9.5, Colors.Muted, FontWeight.Normal))
                    val yBot = (size.height - leftL.size.height - 3.dp.toPx()).coerceAtLeast(0f)
                    drawText(leftL, topLeft = Offset(padLeftPx, yBot))
                    drawText(rightL, topLeft = Offset((plotRight - rightL.size.width).coerceAtLeast(padLeftPx), yBot))
                } else {
                    val leftIdx = view.start.roundToInt().coerceIn(0, pts.lastIndex)
                    val rightIdx = (view.start + view.span).roundToInt().coerceIn(leftIdx, pts.lastIndex)
                    val spanMs = (pts[rightIdx].time - pts[leftIdx].time).coerceAtLeast(0L)
                    val axisSameDay = sameDay || curvePointsSameDay(pts[leftIdx].time, pts[rightIdx].time, zone)
                    val startYear = Instant.ofEpochMilli(pts[leftIdx].time).atZone(zone).year
                    val endYear = Instant.ofEpochMilli(pts[rightIdx].time).atZone(zone).year
                    val multiYear = endYear - startYear >= 1 && spanMs > 240L * DAY_MS_LONG
                    val leftLabel = formatCurveAxisDate(pts[leftIdx].time, zone, axisSameDay, multiYear)
                    val rightLabel = formatCurveAxisDate(pts[rightIdx].time, zone, axisSameDay, multiYear)
                    val leftLayout = measurer.measure(leftLabel, textStyle(9.5, Colors.Muted, FontWeight.Normal))
                    val rightLayout = measurer.measure(rightLabel, textStyle(9.5, Colors.Muted, FontWeight.Normal))
                    val yBot = (size.height - leftLayout.size.height - 3.dp.toPx()).coerceAtLeast(0f)
                    val rightX = (plotRight - rightLayout.size.width).coerceAtLeast(padLeftPx)
                    drawText(leftLayout, topLeft = Offset(padLeftPx, yBot))
                    if (rightIdx != leftIdx) {
                        drawText(rightLayout, topLeft = Offset(rightX, yBot))
                    }
                    if (view.span > 1.5f) {
                        val midIdx = (view.start + view.span * 0.5f).roundToInt().coerceIn(0, pts.lastIndex)
                        val midLabel = formatCurveAxisDate(pts[midIdx].time, zone, axisSameDay, multiYear)
                        if (midLabel != leftLabel && midLabel != rightLabel) {
                            val midLayout = measurer.measure(midLabel, textStyle(9.5, Colors.Muted, FontWeight.Normal))
                            val maxMidX = (plotRight - midLayout.size.width).coerceAtLeast(padLeftPx)
                            val midX = (padLeftPx + plotW * 0.5f - midLayout.size.width / 2f)
                                .coerceIn(padLeftPx, maxMidX)
                            val leftEnd = padLeftPx + leftLayout.size.width + 6.dp.toPx()
                            val rightStart = rightX - 6.dp.toPx()
                            if (midX >= leftEnd && midX + midLayout.size.width <= rightStart) {
                                drawText(midLayout, topLeft = Offset(midX, yBot))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Compact 4-stat curve readout strip (Net, Max DD, W / L, Avg / tr) with range header and Clear button. */
@Composable
internal fun BrktCurveReadoutCard(
    series: CurveSeries,
    state: CurveInteractionState,
    zone: ZoneId,
    fromLabel: String,
    toLabel: String,
    sameDay: Boolean,
    onClear: () -> Unit,
) {
    val pts = series.points
    if (pts.isEmpty()) return

    val safeA = state.anchorA?.takeIf { it in pts.indices }
    val safeB = state.anchorB?.takeIf { it in pts.indices }
    val hasRange = safeA != null && safeB != null && safeA != safeB
    val view = curveViewportOf(pts.size, state.zoom, state.panStart)

    val stats = when {
        hasRange -> computeCurveRangeStats(series, safeA, safeB)
        safeA != null -> computeCurveRangeStats(series, 0, safeA)
        state.zoom > 1.01f -> {
            val leftIdx = view.start.roundToInt().coerceIn(0, pts.lastIndex)
            val rightIdx = (view.start + view.span).roundToInt().coerceIn(leftIdx, pts.lastIndex)
            computeCurveRangeStats(series, leftIdx, rightIdx)
        }
        else -> computeCurveRangeStats(series, 0, pts.lastIndex)
    }

    val startYear = Instant.ofEpochMilli(pts[stats.lo].time).atZone(zone).year
    val endYear = Instant.ofEpochMilli(pts[stats.hi].time).atZone(zone).year
    val showYear = startYear != endYear
    val effectiveSameDay = sameDay || curvePointsSameDay(pts[stats.lo].time, pts[stats.hi].time, zone)

    val headerLabel = when {
        hasRange -> {
            val aLbl = formatCurveDateLabel(pts[stats.lo].time, zone, effectiveSameDay, showYear)
            val bLbl = formatCurveDateLabel(pts[stats.hi].time, zone, effectiveSameDay, showYear)
            "$aLbl to $bLbl"
        }
        safeA != null -> {
            val aLbl = formatCurveDateLabel(pts[safeA].time, zone, effectiveSameDay, showYear)
            "Start: $aLbl (${formatCurveSignedR(pts[safeA].r, 1)})"
        }
        !series.hasExactTimestamps && state.zoom <= 1.01f -> "Full: $fromLabel to $toLabel"
        else -> {
            val prefix = if (state.zoom > 1.01f) "In view: " else "Full: "
            val aLbl = formatCurveDateLabel(pts[stats.lo].time, zone, effectiveSameDay, showYear)
            val bLbl = formatCurveDateLabel(pts[stats.hi].time, zone, effectiveSameDay, showYear)
            "$prefix$aLbl to $bLbl"
        }
    }
    val trailingText = if (!hasRange && safeA != null) "Tap 2nd pt" else "${stats.trades} tr"
    val showClear = safeA != null

    val netColor = if (stats.netR < -1e-6) Colors.Red else if (stats.netR > 1e-6) Colors.Green else Colors.Text
    val ddColor = if (stats.maxDd < -1e-4) Colors.Red else Colors.Muted
    val avgColor = if (stats.avgRPerTrade < -1e-6) Colors.Red else if (stats.avgRPerTrade > 1e-6) Colors.Green else Colors.Text

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(VizSurface2)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt(headerLabel, Modifier.weight(1f).padding(end = 6.dp), size = 11, color = Colors.Text, weight = FontWeight.Medium)
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Txt(trailingText, size = 10.5, color = Colors.Muted)
                if (showClear) {
                    Box(
                        Modifier
                            .size(22.dp, 20.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(VizPill)
                            .press("Clear curve range", onClick = onClear),
                        Alignment.Center,
                    ) {
                        IconView(Icon.Cross, 10, Colors.Text, 2.4)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ReadoutDivider))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Txt("Net", size = 10, color = Colors.Muted)
                Txt(formatCurveSignedR(stats.netR, 1), size = 11.5, color = netColor, weight = FontWeight.SemiBold)
                if (stats.netUsdt != null) {
                    Txt(formatCurveSignedUsdt(stats.netUsdt), size = 9.5, color = Colors.Muted)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Txt("Max DD", size = 10, color = Colors.Muted)
                Txt(formatCurveSignedR(stats.maxDd, 1), size = 11.5, color = ddColor, weight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1.15f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Txt("W / L", size = 10, color = Colors.Muted)
                Txt("${stats.wins}W ${stats.losses}L", size = 11.5, color = Colors.Text, weight = FontWeight.SemiBold)
                if (stats.trades > 0) {
                    Txt("${stats.winRatePct}% WR", size = 9.5, color = Colors.Muted)
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Txt("Avg / tr", size = 10, color = Colors.Muted)
                Txt(formatCurveSignedR(stats.avgRPerTrade, 2), size = 11.5, color = avgColor, weight = FontWeight.SemiBold)
            }
        }
    }
}
