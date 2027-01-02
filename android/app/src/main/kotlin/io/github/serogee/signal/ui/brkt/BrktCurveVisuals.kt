package io.github.serogee.signal.ui.brkt

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.CurvePoint
import io.github.serogee.signal.data.formatAnalyticsDuration
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.shortTime
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal val CURVE_ZOOM_STEPS = listOf(1.0f, 1.5f, 2.0f, 3.0f, 4.0f, 6.0f, 8.0f)
private const val MAX_RENDER_POINTS = 400
private const val MIN_CURVE_ZOOM = 1.0f
private const val MAX_CURVE_ZOOM = 8.0f
internal const val MIN_Y_ZOOM = 0.25f
internal const val MAX_Y_ZOOM = 6.0f
private const val MAX_NICE_TICKS = 30
private const val AUTO_Y_TAU_MS = 85.0
private const val AUTO_Y_SETTLE_EPS = 0.008
private const val ZOOM_ANIM_DURATION_MS = 220L
private const val TICK_FADE_DURATION_MS = 200L
private const val RANGE_LONG_PRESS_MS = 350L
private const val DOUBLE_TAP_WINDOW_MS = 320L
private const val DAY_MS_LONG = 86_400_000L
private const val HOUR_MS_LONG = 3_600_000L
private const val MIN_MS_LONG = 60_000L
private val ReadoutDivider = Color(0xFF1F2430)
private val RangeBackdropDim = Color(0x7A000000)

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

/** Formats elapsed range duration concisely without middle dots (e.g. "24d", "6d 4h", "14h 30m"). */
internal fun formatCurveDuration(spanMs: Long): String = formatAnalyticsDuration(spanMs)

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

/**
 * World-anchored 1-2-5 nice-step Y-axis ladder with hysteresis (34dp..90dp gap, 54dp target)
 * and a hard 30-tick ceiling so extreme vertical zoom never spins the UI thread.
 */
internal fun computeNiceYStep(
    ySpan: Double,
    plotHeightPx: Float,
    currentStep: Double,
    density: Float,
): Double {
    val safeSpan = ySpan.coerceAtLeast(1e-4)
    val safeH = plotHeightPx.coerceAtLeast(1f)
    val minGapPx = 34f * density
    val maxGapPx = 90f * density
    val targetGapPx = 54f * density
    val minStepForCap = safeSpan / MAX_NICE_TICKS.toDouble()

    if (currentStep > 0.0 && currentStep >= minStepForCap) {
        val gapPx = (currentStep / safeSpan) * safeH
        if (gapPx in minGapPx..maxGapPx) return currentStep
    }

    val idealStep = max(minStepForCap, safeSpan * (targetGapPx / safeH)).coerceAtLeast(0.1)
    val exponent = floor(log10(idealStep))
    val base = 10.0.pow(exponent)
    val norm = idealStep / base
    val mult = when {
        norm <= 1.4 -> 1.0
        norm <= 3.1 -> 2.0
        norm <= 7.0 -> 5.0
        else -> 10.0
    }
    var chosen = (mult * base).coerceAtLeast(0.1)
    while (safeSpan / chosen > MAX_NICE_TICKS) {
        chosen *= 2.0
    }
    return chosen
}

/** Returns integer-multiple tick values `k * step` inside `[yMin, yMax]` capped safely to [MAX_NICE_TICKS]. */
internal fun niceYTicksInRange(yMin: Double, yMax: Double, step: Double): List<Pair<Long, Double>> {
    if (step <= 0.0 || !step.isFinite() || !yMin.isFinite() || !yMax.isFinite() || yMax <= yMin) {
        return emptyList()
    }
    val kStart = ceil(yMin / step - 1e-9).toLong()
    val kEnd = floor(yMax / step + 1e-9).toLong()
    if (kEnd < kStart) return emptyList()
    val count = kEnd - kStart + 1L
    if (count > MAX_NICE_TICKS + 4L) {
        val stride = ceil(count.toDouble() / MAX_NICE_TICKS.toDouble()).toLong().coerceAtLeast(1L)
        val out = ArrayList<Pair<Long, Double>>(MAX_NICE_TICKS)
        var k = kStart
        while (k <= kEnd && out.size < MAX_NICE_TICKS) {
            out += k to (k * step)
            k += stride
        }
        return out
    }
    val out = ArrayList<Pair<Long, Double>>(count.toInt())
    for (k in kStart..kEnd) {
        out += k to (k * step)
    }
    return out
}

/** Formats a world-anchored tick value cleanly, normalizing k == 0 to "0R" (never "-0.0R"). */
internal fun formatNiceTickR(k: Long, value: Double, step: Double): String {
    if (k == 0L || abs(value) < 1e-9) return "0R"
    val digits = if (step < 1.0 - 1e-9) 1 else 0
    return formatCurveSignedR(value, digits)
}

/** Returns true when [value] falls directly on a multiple of [otherStep] (shared tick across step transitions). */
internal fun isSharedNiceTick(value: Double, otherStep: Double): Boolean {
    if (otherStep <= 0.0 || !otherStep.isFinite()) return false
    val q = value / otherStep
    return abs(q - q.roundToLong().toDouble()) < 1e-4
}

/** Samples fractional R endpoints right at [view.start] and [view.end] for spike-free smooth Auto-Y bounds. */
internal fun computeCurveAutoYBounds(
    pts: List<CurvePoint>,
    view: CurveViewport,
    zoom: Float,
): Pair<Double, Double> {
    if (pts.isEmpty()) return -1.0 to 1.0
    fun sampleAt(pos: Float): Double {
        val clamped = pos.coerceIn(0f, pts.lastIndex.toFloat())
        val lo = floor(clamped).toInt().coerceIn(0, pts.lastIndex)
        val hi = ceil(clamped).toInt().coerceIn(0, pts.lastIndex)
        if (lo == hi) return pts[lo].r
        val frac = (clamped - lo).toDouble()
        return pts[lo].r + (pts[hi].r - pts[lo].r) * frac
    }
    val startR = sampleAt(view.start)
    val endR = sampleAt(view.end)
    var yMin = min(startR, endR)
    var yMax = max(startR, endR)
    val innerLo = ceil(view.start).toInt().coerceIn(0, pts.lastIndex)
    val innerHi = floor(view.end).toInt().coerceIn(0, pts.lastIndex)
    for (i in innerLo..innerHi) {
        val r = pts[i].r
        if (r < yMin) yMin = r
        if (r > yMax) yMax = r
    }
    if (zoom <= 1.01f) {
        yMin = min(yMin, 0.0)
        yMax = max(yMax, 0.0)
    }
    val padR = max(0.8, (yMax - yMin) * 0.13)
    return (yMin - padR) to (yMax + padR)
}

/** Hoisted zoom, pan, logical vertical Y-zoom, and range selection state shared by Inline and Expanded Curve views. */
internal class CurveInteractionState {
    var zoom by mutableFloatStateOf(MIN_CURVE_ZOOM)
    var panStart by mutableFloatStateOf(0f)
    var anchorA by mutableStateOf<Int?>(null)
    var anchorB by mutableStateOf<Int?>(null)

    var yAuto by mutableStateOf(true)
    var yZoom by mutableFloatStateOf(1.0f)
    var yCenter by mutableDoubleStateOf(0.0)
    var yBaseRPerPx by mutableDoubleStateOf(0.0)
    var resetToken by mutableIntStateOf(0)

    var rangeDragActive by mutableStateOf(false)
    var yAxisDragging by mutableStateOf(false)
    var activeZoomTarget by mutableStateOf<Float?>(null)
    internal var zoomAnimJob: Job? = null

    fun cancelZoomAnimation() {
        zoomAnimJob?.cancel()
        zoomAnimJob = null
        activeZoomTarget = null
    }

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

    fun resetYAuto() {
        yAuto = true
        yZoom = 1.0f
        yBaseRPerPx = 0.0
    }

    fun clearSelection() {
        anchorA = null
        anchorB = null
        rangeDragActive = false
    }

    fun resetAll() {
        cancelZoomAnimation()
        zoom = MIN_CURVE_ZOOM
        panStart = 0f
        anchorA = null
        anchorB = null
        yAuto = true
        yZoom = 1.0f
        yCenter = 0.0
        yBaseRPerPx = 0.0
        rangeDragActive = false
        yAxisDragging = false
        resetToken++
    }
}

/** Smoothly animates [CurveInteractionState.zoom] over 220ms using [BrktEase], supporting rapid multi-tap stepping. */
@Composable
internal fun rememberCurveZoomAnimator(
    state: CurveInteractionState,
    pointCount: Int,
): (Float) -> Unit {
    val scope = rememberCoroutineScope()
    val currentCount by rememberUpdatedState(pointCount)
    val ownedJobRef = remember(state) { arrayOfNulls<Job>(1) }
    DisposableEffect(state) {
        onDispose {
            val owned = ownedJobRef[0]
            if (owned != null && state.zoomAnimJob === owned) {
                state.cancelZoomAnimation()
            }
            ownedJobRef[0] = null
        }
    }
    return remember(state) {
        { rawTarget ->
            val count = currentCount
            val maxZoom = effectiveMaxCurveZoom(count)
            val target = rawTarget.coerceIn(MIN_CURVE_ZOOM, maxZoom)
            state.cancelZoomAnimation()
            if (count <= 2 || abs(target - state.zoom) < 0.005f) {
                ownedJobRef[0] = null
                state.zoomTo(target, count)
            } else {
                state.activeZoomTarget = target
                val startZoom = state.zoom
                val job = scope.launch {
                    try {
                        var startNs = 0L
                        while (true) {
                            val finished = withFrameNanos { frameNs ->
                                if (startNs == 0L) startNs = frameNs
                                val elapsedMs = (frameNs - startNs) / 1_000_000f
                                val rawT = (elapsedMs / ZOOM_ANIM_DURATION_MS.toFloat()).coerceIn(0f, 1f)
                                val eased = BrktEase.transform(rawT)
                                state.zoomTo(startZoom + (target - startZoom) * eased, currentCount)
                                rawT >= 1f
                            }
                            if (finished) break
                        }
                        state.zoomTo(target, currentCount)
                    } finally {
                        if (state.activeZoomTarget == target) {
                            state.activeZoomTarget = null
                        }
                    }
                }
                ownedJobRef[0] = job
                state.zoomAnimJob = job
            }
        }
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

private enum class CurveGestureMode {
    Pending,
    YAxisPending,
    YAxisZoom,
    DragA,
    DragB,
    RangeDrag,
    Pan,
    Pan2D,
    Pinch,
}

/**
 * Interactive zoomable, pannable, 2-tap range-selectable equity curve canvas with smooth Auto-Y
 * height transitions, Binance-style left Y-axis swipe zoom, !yAuto 2D free drag, long-press
 * range sliding with edge auto-scroll, world-anchored crossfading ticks, and a 0-trade empty state.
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
    val haptic = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val padLeftPx = with(density) { 44.dp.toPx() }
    val padRightPx = with(density) { 10.dp.toPx() }
    val padTopPx = with(density) { 14.dp.toPx() }
    val padBottomPx = with(density) { 22.dp.toPx() }
    val grabRadiusPx = with(density) { 22.dp.toPx() }
    val edgeZonePx = with(density) { 24.dp.toPx() }
    val edgeFadePx = with(density) { 10.dp.toPx() }
    val doubleTapSlopPx = with(density) { 24.dp.toPx() }
    val yDragScalePx = with(density) { 70.dp.toPx() }.toDouble().coerceAtLeast(1.0)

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

    LaunchedEffect(state, series.points) {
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

    val autoBounds = if (series.points.size >= 2) {
        computeCurveAutoYBounds(series.points, view, state.zoom)
    } else {
        -1.0 to 1.0
    }

    // Per-viewport visual Y state so simultaneously mounted Preview and Expanded canvases never fight.
    var plotHPx by remember { mutableFloatStateOf(0f) }
    var dispYMin by remember(state, state.resetToken) { mutableDoubleStateOf(Double.NaN) }
    var dispYMax by remember(state, state.resetToken) { mutableDoubleStateOf(Double.NaN) }
    var yStep by remember(state, state.resetToken) { mutableDoubleStateOf(0.0) }
    var prevYStep by remember(state, state.resetToken) { mutableDoubleStateOf(0.0) }
    var yStepBlend by remember(state, state.resetToken) { mutableFloatStateOf(1.0f) }

    if (series.points.size >= 2 && (dispYMin.isNaN() || dispYMax.isNaN())) {
        dispYMin = autoBounds.first
        dispYMax = autoBounds.second
    }

    val latestAutoBounds by rememberUpdatedState(autoBounds)

    // Keep local dispY synced when manual Y-zoom moves so returning to Auto glides smoothly from exact manual bounds.
    LaunchedEffect(state, state.resetToken, state.yAuto, state.yCenter, state.yZoom, state.yBaseRPerPx, plotHPx) {
        if (!state.yAuto && state.yBaseRPerPx > 0.0 && plotHPx > 1f) {
            val manualSpan = max(0.1, (state.yBaseRPerPx * plotHPx) / state.yZoom)
            dispYMin = state.yCenter - manualSpan / 2.0
            dispYMax = state.yCenter + manualSpan / 2.0
        }
    }

    // Critically damped smooth Auto-Y chase that keeps tracking continuously during pan, pinch, and button zoom.
    LaunchedEffect(state.yAuto, state, pointCount, state.resetToken) {
        if (!state.yAuto || pointCount < 2) return@LaunchedEffect
        while (state.yAuto) {
            snapshotFlow { Triple(latestAutoBounds, dispYMin, dispYMax) }.first { (target, curMin, curMax) ->
                !curMin.isNaN() && !curMax.isNaN() &&
                    (abs(target.first - curMin) > AUTO_Y_SETTLE_EPS || abs(target.second - curMax) > AUTO_Y_SETTLE_EPS)
            }
            var lastNs = 0L
            while (state.yAuto) {
                val done = withFrameNanos { frameNs ->
                    val (tMin, tMax) = latestAutoBounds
                    if (lastNs == 0L) {
                        lastNs = frameNs
                        false
                    } else {
                        val dtMs = ((frameNs - lastNs) / 1_000_000.0).coerceIn(1.0, 48.0)
                        lastNs = frameNs
                        val alpha = 1.0 - exp(-dtMs / AUTO_Y_TAU_MS)
                        dispYMin += (tMin - dispYMin) * alpha
                        dispYMax += (tMax - dispYMax) * alpha
                        if (abs(tMin - dispYMin) <= AUTO_Y_SETTLE_EPS &&
                            abs(tMax - dispYMax) <= AUTO_Y_SETTLE_EPS
                        ) {
                            dispYMin = tMin
                            dispYMax = tMax
                            true
                        } else {
                            false
                        }
                    }
                }
                if (done) break
            }
        }
    }

    // Derive world-anchored nice Y-axis step outside Canvas onDraw so draw never mutates snapshot state.
    LaunchedEffect(state, state.resetToken, density.density) {
        snapshotFlow {
            val h = plotHPx
            val span = if (!state.yAuto && state.yBaseRPerPx > 0.0 && h > 1f) {
                max(0.1, (state.yBaseRPerPx * h) / state.yZoom)
            } else {
                val lo = if (dispYMin.isNaN()) latestAutoBounds.first else dispYMin
                val hi = if (dispYMax.isNaN()) latestAutoBounds.second else dispYMax
                max(0.1, hi - lo)
            }
            span to h
        }.collect { (span, h) ->
            if (h < 8f) return@collect
            val nextStep = computeNiceYStep(span, h, yStep, density.density)
            if (yStep <= 0.0) {
                yStep = nextStep
                prevYStep = nextStep
                yStepBlend = 1.0f
            } else if (abs(nextStep - yStep) > 1e-9) {
                prevYStep = yStep
                yStep = nextStep
                yStepBlend = 0.0f
            }
        }
    }

    // Smooth 200ms crossfade whenever this viewport's nice Y-axis step changes.
    LaunchedEffect(yStep, state, state.resetToken) {
        if (yStep <= 0.0 || prevYStep <= 0.0 || abs(prevYStep - yStep) < 1e-9) {
            yStepBlend = 1.0f
            return@LaunchedEffect
        }
        var startNs = 0L
        while (true) {
            val done = withFrameNanos { frameNs ->
                if (startNs == 0L) startNs = frameNs
                val elapsedMs = (frameNs - startNs) / 1_000_000f
                val t = (elapsedMs / TICK_FADE_DURATION_MS.toFloat()).coerceIn(0f, 1f)
                yStepBlend = BrktEase.transform(t)
                t >= 1f
            }
            if (done) break
        }
        yStepBlend = 1.0f
        prevYStep = yStep
    }

    val currentDispBounds by rememberUpdatedState(
        if (!dispYMin.isNaN() && !dispYMax.isNaN()) dispYMin to dispYMax else autoBounds,
    )

    // Frame-driven edge auto-scroll while holding a dragged handle or range inside the 24dp edge zones.
    var activeEdgeDir by remember { mutableIntStateOf(0) }
    var activeEdgeMode by remember { mutableStateOf(CurveGestureMode.Pending) }
    var activeEdgeRangeSpan by remember { mutableIntStateOf(0) }
    var activeEdgeRangeGrabOffset by remember { mutableIntStateOf(0) }
    var activeEdgeLastX by remember { mutableFloatStateOf(0f) }
    var activeEdgePlotW by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(state, activeEdgeDir, activeEdgeMode) {
        if (activeEdgeDir == 0) return@LaunchedEffect
        var lastNs = 0L
        while (activeEdgeDir != 0) {
            withFrameNanos { frameNs ->
                if (lastNs == 0L) {
                    lastNs = frameNs
                    return@withFrameNanos
                }
                val dtSec = ((frameNs - lastNs) / 1_000_000_000.0).coerceIn(0.001, 0.05)
                lastNs = frameNs
                val s = currentSeries
                if (s.points.size <= 2 || state.zoom <= 1.01f) return@withFrameNanos
                val v = curveViewportOf(s.points.size, state.zoom, state.panStart)
                val deltaIdx = (activeEdgeDir * v.span * 0.85 * dtSec).toFloat()
                val prevPan = state.panStart
                state.panTo(prevPan + deltaIdx, s.points.size)
                if (abs(state.panStart - prevPan) > 1e-4f) {
                    val nv = curveViewportOf(s.points.size, state.zoom, state.panStart)
                    val frac = ((activeEdgeLastX - padLeftPx) / activeEdgePlotW.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val targetIdx = (nv.start + frac * nv.span).roundToInt().coerceIn(0, s.points.lastIndex)
                    when (activeEdgeMode) {
                        CurveGestureMode.DragA -> {
                            state.anchorA = targetIdx
                            notifySelection()
                        }
                        CurveGestureMode.DragB -> {
                            state.anchorB = targetIdx
                            notifySelection()
                        }
                        CurveGestureMode.RangeDrag -> {
                            val span = activeEdgeRangeSpan.coerceIn(1, s.points.lastIndex)
                            val maxLo = (s.points.lastIndex - span).coerceAtLeast(0)
                            val nextLo = (targetIdx - activeEdgeRangeGrabOffset).coerceIn(0, maxLo)
                            state.anchorA = nextLo
                            state.anchorB = nextLo + span
                            notifySelection()
                        }
                        else -> Unit
                    }
                }
            }
        }
    }

    var lastYAxisTapMs by remember { mutableStateOf(0L) }
    var lastYAxisTapY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier
            .onSizeChanged { sz ->
                plotHPx = (sz.height - padTopPx - padBottomPx).coerceAtLeast(1f)
            }
            .clip(RoundedCornerShape(7.dp))
            .background(VizViewport)
            .semantics {
                contentDescription = if (pointCount < 2) {
                    "Running total, no closed trades yet"
                } else {
                    "Running total, ending at $totalText"
                }
            }
            .pointerInput(state, padLeftPx, padRightPx, padTopPx, padBottomPx, grabRadiusPx, touchSlop) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    state.cancelZoomAnimation()
                    val s = currentSeries
                    if (s.points.size < 2) return@awaitEachGesture

                    val plotW = (size.width - padLeftPx - padRightPx).coerceAtLeast(1f)
                    val plotH = (size.height - padTopPx - padBottomPx).coerceAtLeast(1f)
                    val plotRight = size.width - padRightPx
                    val downView = curveViewportOf(s.points.size, state.zoom, state.panStart)
                    fun idxToX(idx: Int, v: CurveViewport): Float =
                        padLeftPx + ((idx - v.start) / v.span.coerceAtLeast(1e-6f)) * plotW
                    fun xToIdx(x: Float, v: CurveViewport): Int {
                        val frac = (x - padLeftPx) / plotW
                        return (v.start + frac * v.span).roundToInt().coerceIn(0, s.points.lastIndex)
                    }

                    val inYAxisGutter = down.position.x < padLeftPx
                    val a = state.anchorA?.takeIf { it in s.points.indices }
                    val b = state.anchorB?.takeIf { it in s.points.indices }
                    val ax = a?.let { idxToX(it, downView) }?.takeIf { it in (padLeftPx - 1f)..(plotRight + 1f) }
                    val bx = b?.let { idxToX(it, downView) }?.takeIf { it in (padLeftPx - 1f)..(plotRight + 1f) }
                    val distA = ax?.let { abs(down.position.x - it) } ?: Float.POSITIVE_INFINITY
                    val distB = bx?.let { abs(down.position.x - it) } ?: Float.POSITIVE_INFINITY

                    val candidateHandle = if (inYAxisGutter) {
                        null
                    } else {
                        when {
                            distA <= grabRadiusPx && distA <= distB -> CurveGestureMode.DragA
                            distB <= grabRadiusPx -> CurveGestureMode.DragB
                            else -> null
                        }
                    }

                    val hasActiveRange = a != null && b != null && a != b
                    val rangeLoIdx = if (a != null && b != null && a != b) min(a, b) else -1
                    val rangeHiIdx = if (a != null && b != null && a != b) max(a, b) else -1
                    val rangeSpan = (rangeHiIdx - rangeLoIdx).coerceAtLeast(0)
                    val inShadedRange = !inYAxisGutter &&
                        candidateHandle == null &&
                        hasActiveRange &&
                        down.position.x >= idxToX(rangeLoIdx, downView) &&
                        down.position.x <= idxToX(rangeHiIdx, downView)

                    var mode = if (inYAxisGutter) CurveGestureMode.YAxisPending else CurveGestureMode.Pending
                    var dragged = false
                    var startPan = state.panStart
                    var startYCenter = state.yCenter
                    var startYZoom = state.yZoom
                    var rangeGrabOffset = 0
                    val startX = down.position.x
                    val startY = down.position.y
                    val downUptime = down.uptimeMillis
                    var lastEventUptime = downUptime
                    var lastReleaseUnconsumed = true

                    fun updateEdgeZone(curX: Float, currentMode: CurveGestureMode) {
                        if (state.zoom <= 1.01f) {
                            activeEdgeDir = 0
                            return
                        }
                        activeEdgeLastX = curX
                        activeEdgePlotW = plotW
                        activeEdgeMode = currentMode
                        activeEdgeRangeSpan = rangeSpan
                        activeEdgeRangeGrabOffset = rangeGrabOffset
                        activeEdgeDir = when {
                            curX <= padLeftPx + edgeZonePx -> -1
                            curX >= plotRight - edgeZonePx -> 1
                            else -> 0
                        }
                    }

                    try {
                        while (true) {
                            val event = if (mode == CurveGestureMode.Pending && inShadedRange && !dragged) {
                                val remainingMs = RANGE_LONG_PRESS_MS - (lastEventUptime - downUptime)
                                val timed = if (remainingMs <= 0L) {
                                    null
                                } else {
                                    withTimeoutOrNull(remainingMs) {
                                        awaitPointerEvent(PointerEventPass.Main)
                                    }
                                }
                                if (timed == null) {
                                    // Stationary long-press inside shaded range -> activate RangeDrag + haptic!
                                    mode = CurveGestureMode.RangeDrag
                                    dragged = true
                                    state.rangeDragActive = true
                                    val grabIdx = xToIdx(startX, curveViewportOf(s.points.size, state.zoom, state.panStart))
                                    rangeGrabOffset = (grabIdx - rangeLoIdx).coerceIn(0, rangeSpan)
                                    activeEdgeRangeGrabOffset = rangeGrabOffset
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    continue
                                }
                                timed.changes.firstOrNull()?.uptimeMillis?.let { lastEventUptime = it }
                                timed
                            } else {
                                awaitPointerEvent(PointerEventPass.Main)
                            }

                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                lastReleaseUnconsumed = event.changes.none { it.isConsumed }
                                if (mode == CurveGestureMode.Pinch) {
                                    event.changes.forEach { it.consume() }
                                }
                                break
                            }

                            if (pressed.size >= 2 && mode != CurveGestureMode.YAxisZoom && mode != CurveGestureMode.RangeDrag) {
                                mode = CurveGestureMode.Pinch
                                dragged = true
                                activeEdgeDir = 0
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
                                CurveGestureMode.YAxisPending -> {
                                    if (abs(dy) > touchSlop) {
                                        mode = CurveGestureMode.YAxisZoom
                                        dragged = true
                                        state.yAxisDragging = true
                                        if (state.yAuto) {
                                            val bounds = currentDispBounds
                                            val curSpan = max(0.1, bounds.second - bounds.first)
                                            state.yBaseRPerPx = curSpan / plotH
                                            state.yCenter = (bounds.first + bounds.second) / 2.0
                                            state.yZoom = 1.0f
                                            state.yAuto = false
                                        }
                                        startYZoom = state.yZoom
                                        val factor = exp(-dy / yDragScalePx).toFloat()
                                        state.yZoom = (startYZoom * factor).coerceIn(MIN_Y_ZOOM, MAX_Y_ZOOM)
                                        change.consume()
                                    } else if (abs(dx) > touchSlop * 1.5f) {
                                        return@awaitEachGesture
                                    }
                                }
                                CurveGestureMode.YAxisZoom -> {
                                    val factor = exp(-dy / yDragScalePx).toFloat()
                                    state.yZoom = (startYZoom * factor).coerceIn(MIN_Y_ZOOM, MAX_Y_ZOOM)
                                    change.consume()
                                }
                                CurveGestureMode.DragA -> {
                                    dragged = true
                                    val v = curveViewportOf(s.points.size, state.zoom, state.panStart)
                                    state.anchorA = xToIdx(curX, v)
                                    notifySelection()
                                    updateEdgeZone(curX, CurveGestureMode.DragA)
                                    change.consume()
                                }
                                CurveGestureMode.DragB -> {
                                    dragged = true
                                    val v = curveViewportOf(s.points.size, state.zoom, state.panStart)
                                    state.anchorB = xToIdx(curX, v)
                                    notifySelection()
                                    updateEdgeZone(curX, CurveGestureMode.DragB)
                                    change.consume()
                                }
                                CurveGestureMode.RangeDrag -> {
                                    dragged = true
                                    val v = curveViewportOf(s.points.size, state.zoom, state.panStart)
                                    val curIdx = xToIdx(curX, v)
                                    val maxLo = (s.points.lastIndex - rangeSpan).coerceAtLeast(0)
                                    val nextLo = (curIdx - rangeGrabOffset).coerceIn(0, maxLo)
                                    if (state.anchorA != nextLo || state.anchorB != nextLo + rangeSpan) {
                                        state.anchorA = nextLo
                                        state.anchorB = nextLo + rangeSpan
                                        notifySelection()
                                    }
                                    updateEdgeZone(curX, CurveGestureMode.RangeDrag)
                                    change.consume()
                                }
                                CurveGestureMode.Pending -> {
                                    val movedVertical = abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.15f
                                    val movedHorizontal = abs(dx) > touchSlop
                                    if (movedVertical) {
                                        if (state.yAuto) {
                                            // Yield vertical drags to parent LazyColumn while Auto Y is active.
                                            return@awaitEachGesture
                                        }
                                        // Manual Y-zoom unlocked: vertical drag enters free 2D pan (even near A/B!).
                                        mode = CurveGestureMode.Pan2D
                                        dragged = true
                                        startPan = state.panStart
                                        startYCenter = state.yCenter
                                        val ySpanNow = max(0.1, (state.yBaseRPerPx * plotH) / state.yZoom)
                                        state.yCenter = startYCenter + dy * (ySpanNow / plotH)
                                        if (state.zoom > 1.01f) {
                                            val v = curveViewportOf(s.points.size, state.zoom, startPan)
                                            state.panTo(startPan + (-dx / plotW) * v.span, s.points.size)
                                        }
                                        change.consume()
                                    } else if (movedHorizontal) {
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
                                            updateEdgeZone(curX, mode)
                                            change.consume()
                                        } else if (!state.yAuto) {
                                            mode = CurveGestureMode.Pan2D
                                            startPan = state.panStart
                                            startYCenter = state.yCenter
                                            val ySpanNow = max(0.1, (state.yBaseRPerPx * plotH) / state.yZoom)
                                            state.yCenter = startYCenter + dy * (ySpanNow / plotH)
                                            if (state.zoom > 1.01f) {
                                                val v = curveViewportOf(s.points.size, state.zoom, startPan)
                                                state.panTo(startPan + (-dx / plotW) * v.span, s.points.size)
                                            }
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
                                CurveGestureMode.Pan2D -> {
                                    val ySpanNow = max(0.1, (state.yBaseRPerPx * plotH) / state.yZoom)
                                    state.yCenter = startYCenter + dy * (ySpanNow / plotH)
                                    if (state.zoom > 1.01f) {
                                        val v = curveViewportOf(s.points.size, state.zoom, startPan)
                                        state.panTo(startPan + (-dx / plotW) * v.span, s.points.size)
                                    }
                                    change.consume()
                                }
                                CurveGestureMode.Pinch -> {
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }

                        if (mode == CurveGestureMode.YAxisPending && !dragged) {
                            // Double-tap on left Y-axis resets smoothly back to Auto.
                            if (downUptime - lastYAxisTapMs <= DOUBLE_TAP_WINDOW_MS &&
                                abs(startY - lastYAxisTapY) <= doubleTapSlopPx
                            ) {
                                state.resetYAuto()
                                lastYAxisTapMs = 0L
                            } else {
                                lastYAxisTapMs = downUptime
                                lastYAxisTapY = startY
                            }
                        } else if ((mode == CurveGestureMode.DragA || mode == CurveGestureMode.DragB) &&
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
                    } finally {
                        activeEdgeDir = 0
                        state.rangeDragActive = false
                        state.yAxisDragging = false
                    }
                }
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            val pts = series.points
            val plotW = (size.width - padLeftPx - padRightPx).coerceAtLeast(1f)
            val plotH = (size.height - padTopPx - padBottomPx).coerceAtLeast(1f)
            val plotRight = size.width - padRightPx
            val plotBottom = padTopPx + plotH
            val labelRight = padLeftPx - 5.dp.toPx()

            // Empty 0-trade curve viewport: +1R / 0R / -1R axis, dashed 0R baseline, centered caption.
            if (pts.size < 2) {
                val emptyTicks = listOf("+1R" to padTopPx, "0R" to (padTopPx + plotH / 2f), "\u22121R" to plotBottom)
                if (plotH >= 12f) {
                    for ((lbl, ty) in emptyTicks) {
                        drawLine(Colors.Line, Offset(padLeftPx, ty), Offset(plotRight, ty), 1.dp.toPx())
                        val layout = measurer.measure(lbl, textStyle(9.5, Colors.Muted, FontWeight.Normal))
                        val maxLabelY = (size.height - padBottomPx - layout.size.height).coerceAtLeast(0f)
                        drawText(
                            layout,
                            topLeft = Offset(
                                (labelRight - layout.size.width).coerceAtLeast(1f),
                                (ty - layout.size.height / 2f).coerceIn(0f, maxLabelY),
                            ),
                        )
                    }
                }
                drawLine(Colors.Line, Offset(padLeftPx, padTopPx), Offset(padLeftPx, plotBottom), 1.dp.toPx())
                val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                val y0 = padTopPx + plotH / 2f
                drawLine(Color(0xFF3A404C), Offset(padLeftPx, y0), Offset(plotRight, y0), 1.dp.toPx(), pathEffect = dash)
                if (plotW >= 80f && plotH >= 24f) {
                    val emptyLayout = measurer.measure("No closed trades yet", textStyle(11.5, Colors.Muted, FontWeight.Medium))
                    drawText(
                        emptyLayout,
                        topLeft = Offset(
                            padLeftPx + ((plotW - emptyLayout.size.width) / 2f).coerceAtLeast(0f),
                            padTopPx + ((plotH - emptyLayout.size.height) / 2f).coerceAtLeast(0f),
                        ),
                    )
                }
                return@Canvas
            }

            // Resolve active Y bounds purely (read-only during draw: zero snapshot writes).
            val (yMin, yMax) = if (!state.yAuto && state.yBaseRPerPx > 0.0) {
                val manualSpan = max(0.1, (state.yBaseRPerPx * plotH) / state.yZoom)
                (state.yCenter - manualSpan / 2.0) to (state.yCenter + manualSpan / 2.0)
            } else {
                val lo = if (dispYMin.isNaN()) autoBounds.first else dispYMin
                val hi = if (dispYMax.isNaN()) autoBounds.second else dispYMax
                lo to hi
            }
            val ySpan = max(0.1, yMax - yMin)

            fun idxToX(idx: Int): Float =
                padLeftPx + ((idx - view.start) / view.span.coerceAtLeast(1e-6f)) * plotW
            fun rToY(value: Double): Float =
                padTopPx + ((yMax - value) / ySpan).toFloat() * plotH

            val axisTinted = !state.yAuto || state.yAxisDragging
            val axisBaseColor = if (axisTinted) Colors.Blue else Colors.Muted
            val axisBorderColor = if (axisTinted) Colors.Blue.copy(alpha = 0.65f) else Colors.Line

            fun drawNiceTick(k: Long, value: Double, step: Double, stepAlpha: Float) {
                val y = rToY(value)
                if (y < padTopPx - 1f || y > plotBottom + 1f) return
                val edgeDist = min(y - padTopPx, plotBottom - y)
                val edgeAlpha = if (edgeFadePx > 0f) (edgeDist / edgeFadePx).coerceIn(0f, 1f) else 1f
                val alpha = (stepAlpha * edgeAlpha).coerceIn(0f, 1f)
                if (alpha <= 0.02f) return
                drawLine(Colors.Line.copy(alpha = alpha), Offset(padLeftPx, y), Offset(plotRight, y), 1.dp.toPx())
                val layout = measurer.measure(
                    formatNiceTickR(k, value, step),
                    textStyle(9.5, axisBaseColor.copy(alpha = alpha), FontWeight.Normal),
                )
                val maxLabelY = (size.height - padBottomPx - layout.size.height).coerceAtLeast(0f)
                drawText(
                    layout,
                    topLeft = Offset(
                        (labelRight - layout.size.width).coerceAtLeast(1f),
                        (y - layout.size.height / 2f).coerceIn(0f, maxLabelY),
                    ),
                )
            }

            if (plotH >= 8f) {
                val curStep = if (yStep > 0.0) yStep else computeNiceYStep(ySpan, plotH, 0.0, density.density)
                val prevStep = prevYStep
                val blend = yStepBlend
                val crossfading = blend < 0.999f && prevStep > 0.0 && abs(prevStep - curStep) > 1e-9
                if (crossfading) {
                    for ((k, tv) in niceYTicksInRange(yMin, yMax, prevStep)) {
                        if (!isSharedNiceTick(tv, curStep)) {
                            drawNiceTick(k, tv, prevStep, 1f - blend)
                        }
                    }
                    for ((k, tv) in niceYTicksInRange(yMin, yMax, curStep)) {
                        val a = if (isSharedNiceTick(tv, prevStep)) 1f else blend
                        drawNiceTick(k, tv, curStep, a)
                    }
                } else {
                    for ((k, tv) in niceYTicksInRange(yMin, yMax, curStep)) {
                        drawNiceTick(k, tv, curStep, 1f)
                    }
                }
            }
            drawLine(axisBorderColor, Offset(padLeftPx, padTopPx), Offset(padLeftPx, plotBottom), 1.dp.toPx())

            // Dashed 0R baseline whenever 0 is inside visible Y bounds
            if (0.0 in yMin..yMax) {
                val y0 = rToY(0.0)
                val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                drawLine(
                    Color(0xFF3A404C),
                    Offset(padLeftPx, y0),
                    Offset(plotRight, y0),
                    1.dp.toPx(),
                    pathEffect = dash,
                )
            }

            val overallColor = if (totalR < 0.0) Colors.Red else Colors.Green
            val visibleIndices = downsampleCurveIndices(pts, view.iMin, view.iMax)

            clipRect(left = padLeftPx, top = padTopPx, right = plotRight, bottom = plotBottom) {
                // Shaded selected range band + long-press darkened outside backdrop
                if (rangeStats != null) {
                    val x1 = idxToX(rangeStats.lo)
                    val x2 = idxToX(rangeStats.hi)
                    val leftX = min(x1, x2)
                    val rightX = max(x1, x2)
                    if (state.rangeDragActive) {
                        if (leftX > padLeftPx) {
                            drawRect(
                                color = RangeBackdropDim,
                                topLeft = Offset(padLeftPx, padTopPx),
                                size = Size((leftX - padLeftPx).coerceAtLeast(0f), plotH),
                            )
                        }
                        if (rightX < plotRight) {
                            drawRect(
                                color = RangeBackdropDim,
                                topLeft = Offset(rightX, padTopPx),
                                size = Size((plotRight - rightX).coerceAtLeast(0f), plotH),
                            )
                        }
                    }
                    val tint = if (rangeStats.netR < 0.0) Colors.Red else Colors.Green
                    drawRect(
                        color = tint.copy(alpha = if (state.rangeDragActive) 0.19f else 0.12f),
                        topLeft = Offset(leftX, padTopPx),
                        size = Size((rightX - leftX).coerceAtLeast(0f), plotH),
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
                    val baseY = rToY(0.0).coerceIn(padTopPx, plotBottom)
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

            // Foreground markers gated on visible Y plot bounds so 2D pan never floats dots over X-axis.
            val yVisRange = (padTopPx - 2f)..(plotBottom + 2f)
            if (!hasRange && view.iMax == pts.lastIndex) {
                val endX = idxToX(pts.lastIndex)
                val endY = rToY(pts.last().r)
                if (endX in (padLeftPx - 1f)..(plotRight + 1f) && endY in yVisRange) {
                    drawCircle(overallColor, 3.2.dp.toPx(), Offset(endX, endY))
                }
            }
            if (rangeStats != null && rangeStats.maxDd < -1e-4 && rangeStats.ddTroughIdx > rangeStats.ddPeakIdx) {
                val tx = idxToX(rangeStats.ddTroughIdx)
                val ty = rToY(pts[rangeStats.ddTroughIdx].r)
                if (tx in (padLeftPx - 1f)..(plotRight + 1f) && ty in yVisRange) {
                    drawCircle(Colors.Red, 3.5.dp.toPx(), Offset(tx, ty))
                }
            }
            fun drawAnchor(idx: Int) {
                val x = idxToX(idx)
                if (x !in (padLeftPx - 1f)..(plotRight + 1f)) return
                val y = rToY(pts[idx].r)
                val pinWidth = if (state.rangeDragActive) 2.0.dp.toPx() else 1.4.dp.toPx()
                drawLine(Colors.Blue, Offset(x, padTopPx), Offset(x, plotBottom), pinWidth)
                if (y in yVisRange) {
                    drawCircle(VizViewport, 5.2.dp.toPx(), Offset(x, y))
                    drawCircle(Colors.Blue, 3.8.dp.toPx(), Offset(x, y))
                }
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
                    if (fromLabel.isNotEmpty() || toLabel.isNotEmpty()) {
                        val leftL = measurer.measure(fromLabel, textStyle(9.5, Colors.Muted, FontWeight.Normal))
                        val rightL = measurer.measure(toLabel, textStyle(9.5, Colors.Muted, FontWeight.Normal))
                        val yBot = (size.height - leftL.size.height - 3.dp.toPx()).coerceAtLeast(0f)
                        if (fromLabel.isNotEmpty()) drawText(leftL, topLeft = Offset(padLeftPx, yBot))
                        if (toLabel.isNotEmpty()) {
                            drawText(rightL, topLeft = Offset((plotRight - rightL.size.width).coerceAtLeast(padLeftPx), yBot))
                        }
                    }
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

        // Compact floating blue Auto button whenever manual vertical zoom is unlocked.
        AnimatedVisibility(
            visible = !state.yAuto && pointCount >= 2,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(120)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 50.dp, top = 6.dp),
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(Colors.BlueBack)
                    .border(1.dp, Colors.Blue.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                    .press("Auto fit Y axis") { state.resetYAuto() }
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                Alignment.Center,
            ) {
                Txt("Auto", size = 10, color = Colors.Blue, weight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Constant-height 4-stat curve readout strip (Net, Max DD, W / L, Avg / tr) with range header,
 * range duration beside the date, Clear button, and clean 0-trade empty state.
 */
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
    if (pts.size < 2) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(7.dp))
                .background(VizSurface2)
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().height(20.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Txt("Full range", Modifier.weight(1f).padding(end = 6.dp), size = 11, color = Colors.Muted, weight = FontWeight.Medium)
                Txt("0 tr", size = 10.5, color = Colors.Muted)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(ReadoutDivider))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Txt("Net", size = 10, color = Colors.Muted)
                    Txt("0.0R", size = 11.5, color = Colors.Muted, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(13.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Txt("Max DD", size = 10, color = Colors.Muted)
                    Txt("0.0R", size = 11.5, color = Colors.Muted, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(13.dp))
                }
                Column(Modifier.weight(1.15f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Txt("W / L", size = 10, color = Colors.Muted)
                    Txt("0W 0L", size = 11.5, color = Colors.Muted, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(13.dp))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Txt("Avg / tr", size = 10, color = Colors.Muted)
                    Txt("-", size = 11.5, color = Colors.Muted, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(13.dp))
                }
            }
        }
        return
    }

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
    val spanDuration = if (pts[stats.hi].time > pts[stats.lo].time) {
        formatCurveDuration(pts[stats.hi].time - pts[stats.lo].time)
    } else {
        null
    }

    val headerLabel = when {
        hasRange -> {
            val aLbl = formatCurveDateLabel(pts[stats.lo].time, zone, effectiveSameDay, showYear)
            val bLbl = formatCurveDateLabel(pts[stats.hi].time, zone, effectiveSameDay, showYear)
            "$aLbl to $bLbl"
        }
        safeA != null -> {
            val singleSameDay = sameDay || curvePointsSameDay(pts.first().time, pts.last().time, zone)
            val seriesStartYear = Instant.ofEpochMilli(pts.first().time).atZone(zone).year
            val seriesEndYear = Instant.ofEpochMilli(pts.last().time).atZone(zone).year
            val aLbl = formatCurveDateLabel(pts[safeA].time, zone, singleSameDay, seriesStartYear != seriesEndYear)
            "Start: $aLbl (${formatCurveSignedR(pts[safeA].r, 1)})"
        }
        !series.hasExactTimestamps && state.zoom <= 1.01f -> {
            if (fromLabel.isNotEmpty() && toLabel.isNotEmpty()) "Full: $fromLabel to $toLabel" else "Full range"
        }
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
        Row(
            Modifier.fillMaxWidth().height(20.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).padding(end = 6.dp),
                Arrangement.spacedBy(6.dp),
                Alignment.CenterVertically,
            ) {
                Txt(
                    headerLabel,
                    Modifier.weight(1f, fill = false),
                    size = 11,
                    color = Colors.Text,
                    weight = FontWeight.Medium,
                )
                if ((hasRange || safeA == null) && spanDuration != null) {
                    Txt(spanDuration, size = 10.5, color = Colors.Muted)
                }
            }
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
                    Txt(formatCurveSignedUsdt(stats.netUsdt), Modifier.heightIn(min = 13.dp), size = 9.5, color = Colors.Muted)
                } else {
                    Spacer(Modifier.height(13.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Txt("Max DD", size = 10, color = Colors.Muted)
                Txt(formatCurveSignedR(stats.maxDd, 1), size = 11.5, color = ddColor, weight = FontWeight.SemiBold)
                val ddStartIdx = if (stats.ddPeakIdx == 0) 1 else stats.ddPeakIdx
                val ddDuration = if (
                    stats.maxDd < -1e-4 &&
                    stats.ddTroughIdx > ddStartIdx &&
                    series.hasExactTimestamps
                ) {
                    val ms = (pts[stats.ddTroughIdx].time - pts[ddStartIdx].time).coerceAtLeast(0L)
                    if (ms > 0L) formatCurveDuration(ms) else null
                } else {
                    null
                }
                if (ddDuration != null) {
                    Txt(ddDuration, Modifier.heightIn(min = 13.dp), size = 9.5, color = Colors.Muted)
                } else {
                    Spacer(Modifier.height(13.dp))
                }
            }
            Column(Modifier.weight(1.15f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Txt("W / L", size = 10, color = Colors.Muted)
                Txt("${stats.wins}W ${stats.losses}L", size = 11.5, color = Colors.Text, weight = FontWeight.SemiBold)
                if (stats.trades > 0) {
                    Txt("${stats.winRatePct}% WR", Modifier.heightIn(min = 13.dp), size = 9.5, color = Colors.Muted)
                } else {
                    Spacer(Modifier.height(13.dp))
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Txt("Avg / tr", size = 10, color = Colors.Muted)
                Txt(formatCurveSignedR(stats.avgRPerTrade, 2), size = 11.5, color = avgColor, weight = FontWeight.SemiBold)
                Spacer(Modifier.height(13.dp))
            }
        }
    }
}
