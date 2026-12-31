package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import io.github.serogee.signal.data.CurvePoint
import io.github.serogee.signal.ui.Screenshots
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrktCurveVisualsTest : Screenshots() {
    private val t0 = Instant.parse("2026-12-01T00:00:00Z").toEpochMilli()
    private val hour = 3_600_000L

    private fun sampleSeries(withUsdt: Boolean = true): CurveSeries {
        val deltas = listOf(2.0, 2.0, -1.0, -1.0, -1.0, 2.0, 2.0)
        var cum = 0.0
        val pts = deltas.mapIndexed { idx, d ->
            cum += d
            CurvePoint(
                time = t0 + (idx + 1) * 24L * hour,
                r = cum,
                won = d > 0.0,
                usdt = if (withUsdt) d * 10.0 else null,
            )
        }
        return buildCurveSeries(pts, emptyList(), t0, t0 + 8L * 24L * hour)
    }

    @Test
    fun `computeCurveRangeStats calculates exact Net R, Max DD peak-to-trough, W-L, Avg, and USDT`() {
        val series = sampleSeries(withUsdt = true)
        // Origin at index 0 (0R), points 1..7 -> [0, +2, +4, +3, +2, +1, +3, +5]
        val full = computeCurveRangeStats(series, 0, 7)
        assertEquals(7, full.trades)
        assertEquals(5.0, full.netR, 1e-6)
        assertEquals(50.0, full.netUsdt!!, 1e-6)
        assertEquals(-3.0, full.maxDd, 1e-6)
        assertEquals(2, full.ddPeakIdx)
        assertEquals(5, full.ddTroughIdx)
        assertEquals(4, full.wins)
        assertEquals(3, full.losses)
        assertEquals(57, full.winRatePct)
        assertEquals(5.0 / 7.0, full.avgRPerTrade, 1e-6)

        // Sub-range across the drawdown only (index 2 to index 5 -> trades 3, 4, 5: all losses)
        val ddOnly = computeCurveRangeStats(series, 5, 2) // reversed order normalized
        assertEquals(2, ddOnly.lo)
        assertEquals(5, ddOnly.hi)
        assertEquals(3, ddOnly.trades)
        assertEquals(-3.0, ddOnly.netR, 1e-6)
        assertEquals(-30.0, ddOnly.netUsdt!!, 1e-6)
        assertEquals(-3.0, ddOnly.maxDd, 1e-6)
        assertEquals(2, ddOnly.ddPeakIdx)
        assertEquals(5, ddOnly.ddTroughIdx)
        assertEquals(0, ddOnly.wins)
        assertEquals(3, ddOnly.losses)
        assertEquals(0, ddOnly.winRatePct)
        assertEquals(-1.0, ddOnly.avgRPerTrade, 1e-6)

        // Single winning trade (index 5 -> index 6): zero drawdown
        val singleWin = computeCurveRangeStats(series, 5, 6)
        assertEquals(1, singleWin.trades)
        assertEquals(2.0, singleWin.netR, 1e-6)
        assertEquals(0.0, singleWin.maxDd, 1e-6)
        assertEquals(1, singleWin.wins)
        assertEquals(0, singleWin.losses)
        assertEquals(100, singleWin.winRatePct)

        // Without USDT metadata -> netUsdt is null
        val noUsdt = computeCurveRangeStats(sampleSeries(withUsdt = false), 0, 7)
        assertNull(noUsdt.netUsdt)
    }

    @Test
    fun `buildCurveSeries synthesizes legacy fallbackCurve timestamps and preserves exact timestamps`() {
        val exact = sampleSeries()
        assertTrue(exact.hasExactTimestamps)
        assertEquals(8, exact.points.size)
        assertEquals(0.0, exact.points.first().r, 1e-9)

        val fallback = buildCurveSeries(
            points = emptyList(),
            fallbackCurve = listOf(1.9f, 0.9f, 2.8f),
            fromMs = t0,
            toMs = t0 + 3 * hour,
        )
        assertFalse(fallback.hasExactTimestamps)
        assertEquals(4, fallback.points.size)
        assertEquals(t0, fallback.points[0].time)
        assertEquals(t0 + 3 * hour, fallback.points[3].time)
        val stats = computeCurveRangeStats(fallback, 0, 3)
        assertEquals(2, stats.wins)
        assertEquals(1, stats.losses)
        assertEquals(-1.0, stats.maxDd, 0.01)
    }

    @Test
    fun `downsampleCurveIndices preserves endpoints and global extrema on large series`() {
        val pts = ArrayList<CurvePoint>(1001)
        pts += CurvePoint(t0, 0.0)
        for (i in 1..1000) {
            val r = when (i) {
                237 -> 99.5
                614 -> -42.0
                else -> (i % 10).toDouble()
            }
            pts += CurvePoint(t0 + i * hour, r)
        }
        val sampled = downsampleCurveIndices(pts, 0, 1000, maxPoints = 200)
        assertTrue(sampled.size <= 202)
        assertEquals(0, sampled.first())
        assertEquals(1000, sampled.last())
        assertTrue(237 in sampled)
        assertTrue(614 in sampled)
        // Monotonic order preserved
        for (k in 1 until sampled.size) {
            assertTrue(sampled[k] > sampled[k - 1])
        }
    }

    @Test
    fun `CurveInteractionState clamps anchors and zoom safely when series shrinks`() {
        val st = CurveInteractionState()
        st.zoomTo(4.0f, 10, focalFrac = 0.5f)
        assertEquals(4.0f, st.zoom, 0.001f)
        st.anchorA = 2
        st.anchorB = 8
        st.clampFor(5)
        assertEquals(2, st.anchorA)
        assertNull(st.anchorB)
        st.clampFor(2)
        assertEquals(1.0f, st.zoom, 0.001f)
        assertEquals(0f, st.panStart, 0.001f)
        assertNull(st.anchorA)
    }

    @Test
    fun `BrktVisualSelection Range matches exact intraday timestamps and falls back to date bounds`() {
        val series = sampleSeries()
        val sel = buildCurveRangeSelection(series, 2, 5, ZoneOffset.UTC, sameDay = false)
        assertEquals(3, sel.trades)
        assertEquals(-3.0, sel.r, 1e-6)
        assertEquals(-3.0, sel.maxDd, 1e-6)
        // Trade 3..5 timestamps match, Trade 2 and Trade 6 excluded
        assertFalse(sel.matchesTrade(series.points[2].time, LocalDate.of(2026, 12, 3)))
        assertTrue(sel.matchesTrade(series.points[3].time, LocalDate.of(2026, 12, 4)))
        assertTrue(sel.matchesTrade(series.points[5].time, LocalDate.of(2026, 12, 6)))
        assertFalse(sel.matchesTrade(series.points[6].time, LocalDate.of(2026, 12, 7)))

        val dateOnly = sel.copy(hasExactTimestamps = false)
        assertTrue(dateOnly.matchesTrade(0L, LocalDate.of(2026, 12, 5)))
        assertFalse(dateOnly.matchesTrade(0L, LocalDate.of(2026, 12, 8)))
    }

    @Test
    fun `interactive curve canvas supports zoom controls, 2-tap range selection, and clear button`() {
        val series = sampleSeries(withUsdt = true)
        val state = CurveInteractionState()
        var activeRange: BrktVisualSelection.Range? = null
        show {
            Column(Modifier.fillMaxSize()) {
                BrktZoomControls(
                    zoom = state.zoom,
                    steps = CURVE_ZOOM_STEPS,
                    enabled = series.points.size > 2,
                    onZoomChange = { state.zoomTo(it, series.points.size) },
                )
                Box(Modifier.weight(1f)) {
                    BrktInteractiveCurveCanvas(
                        series = series,
                        totalR = 5.0,
                        state = state,
                        zone = ZoneOffset.UTC,
                        fromLabel = "Dec 1",
                        toLabel = "Dec 8",
                        sameDay = false,
                        onSelectRange = { activeRange = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                BrktCurveReadoutCard(
                    series = series,
                    state = state,
                    zone = ZoneOffset.UTC,
                    fromLabel = "Dec 1",
                    toLabel = "Dec 8",
                    sameDay = false,
                    onClear = {
                        state.clearSelection()
                        activeRange = null
                    },
                )
            }
        }

        // Initial 1x full readout displays total stats and disables zoom out
        compose.onNodeWithText("100%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Zoom out").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Zoom in").assertIsEnabled().performClick()
        compose.onNodeWithText("150%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Zoom out").assertIsEnabled()
        compose.onNodeWithContentDescription("Reset zoom").performClick()
        compose.onNodeWithText("100%").assertIsDisplayed()

        // Tap two points on the curve to select a range, then clear it
        compose.onNodeWithContentDescription("Running total, ending at +5.0R").performTouchInput {
            click(Offset(width * 0.35f, height * 0.5f))
        }
        compose.waitForIdle()
        compose.onNodeWithText("Tap 2nd pt").assertIsDisplayed()
        assertNull(activeRange)

        compose.onNodeWithContentDescription("Running total, ending at +5.0R").performTouchInput {
            click(Offset(width * 0.80f, height * 0.5f))
        }
        compose.waitForIdle()
        assertTrue(activeRange != null && activeRange!!.trades > 0)

        compose.onNodeWithContentDescription("Clear curve range").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertNull(activeRange)
        assertNull(state.anchorA)
        assertNull(state.anchorB)
    }

    @Test
    fun `curve zoom caps steps, slices duplicate timestamps safely, checks same-day, and survives short viewports`() {
        // 4 points -> maxIdx = 3 -> effectiveMaxCurveZoom = 3.0f
        assertEquals(3.0f, effectiveMaxCurveZoom(4), 0.001f)
        assertEquals(listOf(1.0f, 1.5f, 2.0f, 3.0f), curveZoomStepsFor(4))
        assertEquals(1.0f, effectiveMaxCurveZoom(2), 0.001f)

        // Crash-safe newest-first slicing even with duplicate timestamps or stale out-of-bounds indices
        val newest = listOf("T5", "T4", "T3", "T2", "T1")
        assertEquals(listOf("T4", "T3"), sliceNewestFirstByCurveRange(newest, 2, 4))
        assertEquals(emptyList(), sliceNewestFirstByCurveRange(newest, 10, 20))
        assertEquals(emptyList(), sliceNewestFirstByCurveRange(emptyList<String>(), 0, 2))

        // Unified LocalDate same-day helper
        assertTrue(curvePointsSameDay(t0 + hour, t0 + 5 * hour, ZoneOffset.UTC))
        assertFalse(curvePointsSameDay(t0 + 23 * hour, t0 + 25 * hour, ZoneOffset.UTC))

        // Short split-screen viewport does not throw IllegalArgumentException in coerceIn
        val series = sampleSeries()
        val state = CurveInteractionState()
        show {
            BrktInteractiveCurveCanvas(
                series = series,
                totalR = 5.0,
                state = state,
                zone = ZoneOffset.UTC,
                fromLabel = "Dec 1",
                toLabel = "Dec 8",
                sameDay = false,
                onSelectRange = {},
                modifier = Modifier.width(60.dp).height(18.dp),
            )
        }
        compose.waitForIdle()
    }

    @Test
    fun `tapping same anchor clears it cleanly without getting stuck in DragA`() {
        val series = sampleSeries()
        val state = CurveInteractionState()
        var activeRange: BrktVisualSelection.Range? = null
        show {
            BrktInteractiveCurveCanvas(
                series = series,
                totalR = 5.0,
                state = state,
                zone = ZoneOffset.UTC,
                fromLabel = "Dec 1",
                toLabel = "Dec 8",
                sameDay = false,
                onSelectRange = { activeRange = it },
                modifier = Modifier.fillMaxSize(),
            )
        }
        val canvas = compose.onNodeWithContentDescription("Running total, ending at +5.0R")
        canvas.performTouchInput { click(Offset(width * 0.45f, height * 0.5f)) }
        compose.waitForIdle()
        assertTrue(state.anchorA != null)
        assertNull(state.anchorB)

        // Tapping the exact same anchor clears anchorA!
        canvas.performTouchInput { click(Offset(width * 0.45f, height * 0.5f)) }
        compose.waitForIdle()
        assertNull(state.anchorA)
        assertNull(state.anchorB)
        assertNull(activeRange)
    }
}
