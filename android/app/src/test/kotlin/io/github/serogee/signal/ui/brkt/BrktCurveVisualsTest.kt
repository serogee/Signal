package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.platform.testTag
import kotlin.math.abs
import io.github.serogee.signal.data.BrktDayBucket
import io.github.serogee.signal.data.CurvePoint
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Txt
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

    @Test
    fun `nice Y-axis step hysteresis, 30-tick cap, tick formatting, duration formatting, fractional auto-Y, and state reset`() {
        // Hysteresis keeps currentStep = 5.0 while pixel gap remains within 34dp..90dp on a 200dp canvas.
        val held = computeNiceYStep(ySpan = 20.0, plotHeightPx = 400f, currentStep = 5.0, density = 2f)
        assertEquals(5.0, held, 1e-6)

        // Huge span is safely capped to <= 30 ticks so extreme zoom never spins the UI thread.
        val hugeStep = computeNiceYStep(ySpan = 10_000.0, plotHeightPx = 10_000f, currentStep = 0.0, density = 1f)
        val hugeTicks = niceYTicksInRange(-5_000.0, 5_000.0, hugeStep)
        assertTrue(hugeTicks.size in 1..30)

        // k == 0 always formats as "0R" (never "-0.0R") and shared ticks are detected cleanly.
        assertEquals("0R", formatNiceTickR(0L, -0.0, 0.5))
        assertEquals("+2.5R", formatNiceTickR(5L, 2.5, 0.5))
        assertEquals("\u221210R", formatNiceTickR(-2L, -10.0, 5.0))
        assertTrue(isSharedNiceTick(10.0, 5.0))
        assertFalse(isSharedNiceTick(2.5, 5.0))

        // Concise duration formatting without middle dots
        assertEquals("<1m", formatCurveDuration(10_000L))
        assertEquals("45m", formatCurveDuration(45 * 60_000L))
        assertEquals("14h 30m", formatCurveDuration((14 * 60 + 30) * 60_000L))
        assertEquals("6d 4h", formatCurveDuration((6 * 24 + 4) * hour))
        assertEquals("24d", formatCurveDuration(24 * 24 * hour))
        assertEquals("2y 3mo", formatCurveDuration((730 + 90) * 24 * hour))

        // Fractional Auto-Y bounds interpolate smoothly across mid-segment viewports.
        val series = sampleSeries()
        val viewFull = curveViewportOf(series.points.size, zoom = 1.0f, panStart = 0f)
        val viewMid = CurveViewport(start = 0.5f, end = 2.5f, span = 2.0f, iMin = 0, iMax = 3)
        val fullBounds = computeCurveAutoYBounds(series.points, viewFull, zoom = 1.0f)
        val midBounds = computeCurveAutoYBounds(series.points, viewMid, zoom = 3.5f)
        assertTrue(fullBounds.first < 0.0 && fullBounds.second > 5.0)
        assertTrue(midBounds.first > 0.0 && midBounds.second > 4.0)

        // Non-finite bounds return empty ticks without crashing.
        assertEquals(emptyList(), niceYTicksInRange(Double.NaN, 5.0, 1.0))
        assertEquals(emptyList(), niceYTicksInRange(-5.0, Double.POSITIVE_INFINITY, 1.0))

        // resetAll clears logical Y-zoom and drag fields and increments resetToken for per-viewport canvases.
        val st = CurveInteractionState().apply {
            zoom = 3.0f
            panStart = 2.0f
            anchorA = 1
            anchorB = 4
            yAuto = false
            yZoom = 2.5f
            yCenter = 4.0
            yBaseRPerPx = 0.05
            rangeDragActive = true
            yAxisDragging = true
            activeZoomTarget = 4.0f
        }
        val prevCurveResetToken = st.resetToken
        st.resetAll()
        assertTrue(st.yAuto)
        assertEquals(1.0f, st.yZoom, 1e-6f)
        assertEquals(0.0, st.yBaseRPerPx, 1e-6)
        assertEquals(prevCurveResetToken + 1, st.resetToken)
        assertFalse(st.rangeDragActive)
        assertFalse(st.yAxisDragging)
        assertNull(st.activeZoomTarget)

        // BarYZoomState and computeBarAutoYBounds handle empty and non-empty bars safely.
        assertEquals(-1.0 to 1.0, computeBarAutoYBounds(emptyList()))
        val barSt = BarYZoomState().apply {
            yAuto = false
            yZoom = 2.0f
            yBaseRPerPx = 0.1
        }
        val prevBarResetToken = barSt.resetToken
        barSt.resetAll()
        assertTrue(barSt.yAuto)
        assertEquals(1.0f, barSt.yZoom, 1e-6f)
        assertEquals(prevBarResetToken + 1, barSt.resetToken)
    }

    @Test
    fun `zero-trade curve, readout, bars, heatmaps, expandable KPI grid, and pull-up history panel render cleanly`() {
        val emptySeries = buildCurveSeries(emptyList(), emptyList(), 0L, 0L)
        val curveState = CurveInteractionState()
        val barYZoom = BarYZoomState()
        var moreStats by mutableStateOf(false)
        val sections = BrktKpiSections(
            primary = List(6) { idx -> BrktKpiTile("Primary $idx", "-", Colors.Muted) },
            extraRows = listOf(
                listOf(
                    BrktKpiTile("Avg / month", "-", Colors.Muted),
                    BrktKpiTile("Calmar", "-", Colors.Muted),
                    BrktKpiTile("Trades / week", "-", Colors.Muted),
                ),
            ),
        )
        show {
            Column(Modifier.fillMaxSize()) {
                BrktInteractiveCurveCanvas(
                    series = emptySeries,
                    totalR = 0.0,
                    state = curveState,
                    zone = ZoneOffset.UTC,
                    fromLabel = "",
                    toLabel = "",
                    sameDay = false,
                    onSelectRange = {},
                    modifier = Modifier.height(120.dp).width(340.dp),
                )
                BrktCurveReadoutCard(
                    series = emptySeries,
                    state = curveState,
                    zone = ZoneOffset.UTC,
                    fromLabel = "",
                    toLabel = "",
                    sameDay = false,
                    onClear = {},
                )
                BrktZoomableBarChart(
                    bars = emptyList(),
                    isMonthGranularity = true,
                    zoom = 1.0f,
                    onZoomChange = {},
                    selectedKey = null,
                    onSelect = {},
                    modifier = Modifier.height(100.dp).width(340.dp),
                    yZoomState = barYZoom,
                )
                BrktQuarterlyMonthHeatmap(
                    blocks = emptyList(),
                    selectedKey = null,
                    scale = 8.0,
                    onSelect = {},
                    modifier = Modifier.height(60.dp).width(340.dp),
                )
                BrktSundayDayHeatmap(
                    blocks = emptyList(),
                    selectedKey = null,
                    scale = 4.0,
                    onSelect = {},
                    modifier = Modifier.height(70.dp).width(340.dp),
                )
                BrktExpandableKpiGrid(
                    sections = sections,
                    expanded = moreStats,
                    animKey = "empty",
                    onToggle = { moreStats = !moreStats },
                )
            }
        }
        compose.onNodeWithContentDescription("Running total, no closed trades yet").assertIsDisplayed()
        compose.onNodeWithText("0 tr").assertIsDisplayed()
        compose.onNodeWithText("0W 0L").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("No closed trades yet").fetchSemanticsNodes().size >= 3)
        assertEquals(0, compose.onAllNodesWithText("Avg / month").fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("More stats").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Avg / month").assertIsDisplayed()
        compose.onNodeWithContentDescription("Less stats").performClick()
        compose.waitForIdle()
    }

    @Test
    fun `expanded visuals overlay pull-up history panel persists collapse and expand across selections and reopen`() {
        val series = sampleSeries()
        val selA = buildCurveRangeSelection(series, 0, 3, ZoneOffset.UTC, sameDay = false)
        val selB = buildCurveRangeSelection(series, 2, 6, ZoneOffset.UTC, sameDay = false)
        var visible by mutableStateOf(true)
        var selection by mutableStateOf<BrktVisualSelection?>(null)
        show {
            BrktExpandedVisualsOverlay(
                visible = visible,
                title = "Live Curve",
                isHeatmap = false,
                onToggleHeatmap = {},
                isDayGranularity = false,
                onToggleDay = {},
                onClose = { visible = false },
                selection = selection,
                emptyReadoutLabel = "Full range",
                emptyReadoutTrailing = "0 trades",
                footerHint = "Hint",
                showGranularity = false,
                lazyTradeTray = {
                    item { Txt("History sample trade", size = 12) }
                },
            ) { mod ->
                Box(mod)
            }
        }
        // Starts open and stays open when picking a range.
        compose.onNodeWithText("History sample trade").assertIsDisplayed()
        compose.runOnIdle { selection = selA }
        compose.waitForIdle()
        compose.onNodeWithText("History sample trade").assertIsDisplayed()

        // Collapsing keeps it collapsed when picking a different range or date.
        compose.onNodeWithContentDescription("Collapse trade history").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("History sample trade").fetchSemanticsNodes().size)
        compose.onNodeWithText("Pull up for history").assertIsDisplayed()
        compose.runOnIdle { selection = selB }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("History sample trade").fetchSemanticsNodes().size)
        compose.onNodeWithText("Pull up for history").assertIsDisplayed()

        // Closing and reopening preserves the collapsed state.
        compose.runOnIdle { visible = false }
        compose.waitForIdle()
        compose.runOnIdle { visible = true }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("History sample trade").fetchSemanticsNodes().size)
        compose.onNodeWithText("Pull up for history").assertIsDisplayed()

        // Expanding keeps it open across selection changes.
        compose.onNodeWithContentDescription("Expand trade history").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("History sample trade").assertIsDisplayed()
        compose.runOnIdle { selection = null }
        compose.waitForIdle()
        compose.onNodeWithText("History sample trade").assertIsDisplayed()
    }

    @Test
    fun `simultaneous preview and expanded curve and bar canvases settle cleanly without shared Y-state thrash`() {
        val series = sampleSeries(withUsdt = true)
        val curveState = CurveInteractionState()
        val barState = BarYZoomState()
        val bars = listOf(
            BrktBarItem(
                key = "2026-12-01",
                shortLabel = "Dec 1",
                emphasizeLabel = false,
                r = 2.0,
                won = 1,
                lost = 0,
                selection = BrktVisualSelection.Day(BrktDayBucket(LocalDate.of(2026, 12, 1), 2.0, 1, 0)),
            ),
            BrktBarItem(
                key = "2026-12-02",
                shortLabel = "Dec 2",
                emphasizeLabel = false,
                r = -1.5,
                won = 0,
                lost = 1,
                selection = BrktVisualSelection.Day(BrktDayBucket(LocalDate.of(2026, 12, 2), -1.5, 0, 1)),
            ),
        )
        show {
            Column(Modifier.fillMaxSize()) {
                BrktInteractiveCurveCanvas(
                    series = series,
                    totalR = 5.0,
                    state = curveState,
                    zone = ZoneOffset.UTC,
                    fromLabel = "Dec 1",
                    toLabel = "Dec 8",
                    sameDay = false,
                    onSelectRange = {},
                    modifier = Modifier.width(340.dp).height(180.dp),
                )
                BrktInteractiveCurveCanvas(
                    series = series,
                    totalR = 5.0,
                    state = curveState,
                    zone = ZoneOffset.UTC,
                    fromLabel = "Dec 1",
                    toLabel = "Dec 8",
                    sameDay = false,
                    onSelectRange = {},
                    modifier = Modifier.width(340.dp).height(420.dp),
                )
                BrktZoomableBarChart(
                    bars = bars,
                    isMonthGranularity = false,
                    zoom = 1.0f,
                    onZoomChange = {},
                    selectedKey = null,
                    onSelect = {},
                    modifier = Modifier.width(340.dp).height(140.dp),
                    yZoomState = barState,
                )
                BrktZoomableBarChart(
                    bars = bars,
                    isMonthGranularity = false,
                    zoom = 1.0f,
                    onZoomChange = {},
                    selectedKey = null,
                    onSelect = {},
                    modifier = Modifier.width(340.dp).height(320.dp),
                    yZoomState = barState,
                )
            }
        }
        compose.waitForIdle()

        // Panning under Auto-Y and switching to manual Y-zoom across dual-height viewports both settle cleanly.
        compose.runOnIdle {
            curveState.zoomTo(3.0f, series.points.size)
            curveState.panTo(2.0f, series.points.size)
        }
        compose.waitForIdle()

        compose.runOnIdle {
            curveState.yAuto = false
            curveState.yZoom = 1.8f
            curveState.yBaseRPerPx = 0.03
            curveState.yCenter = 2.0
            barState.yAuto = false
            barState.yZoom = 1.6f
            barState.yBaseRPerPx = 0.02
            barState.yCenter = 0.5
        }
        compose.waitForIdle()

        compose.runOnIdle {
            curveState.resetYAuto()
            barState.resetYAuto()
        }
        compose.waitForIdle()
    }

    @Test
    fun `single-point origin anchor on multi-day series shows date and resolveUpdatedPeriodSelection refreshes totals`() {
        val series = sampleSeries(withUsdt = true)
        val state = CurveInteractionState().apply { anchorA = 0 }
        show {
            BrktCurveReadoutCard(
                series = series,
                state = state,
                zone = ZoneOffset.UTC,
                fromLabel = "Dec 1",
                toLabel = "Dec 8",
                sameDay = false,
                onClear = {},
            )
        }
        compose.onNodeWithText("Start: Dec 1 (0.0R)").assertIsDisplayed()

        // resolveUpdatedPeriodSelection returns updated totals when the same day gets a new trade, and null when removed.
        val day = LocalDate.of(2026, 12, 1)
        val stale = BrktVisualSelection.Day(BrktDayBucket(day, 2.0, 1, 0))
        val updatedBar = BrktBarItem(
            key = day.toString(),
            shortLabel = "Dec 1",
            emphasizeLabel = false,
            r = 4.0,
            won = 2,
            lost = 0,
            selection = BrktVisualSelection.Day(BrktDayBucket(day, 4.0, 2, 0)),
        )
        val refreshed = resolveUpdatedPeriodSelection(
            sel = stale,
            isBars = true,
            isMonthGran = false,
            bars = listOf(updatedBar),
            monthBlocks = emptyList(),
            dayBlocks = emptyList(),
        )
        assertEquals(4.0, refreshed?.r ?: 0.0, 1e-6)
        assertEquals(2, refreshed?.won)
        assertNull(
            resolveUpdatedPeriodSelection(
                sel = stale,
                isBars = true,
                isMonthGran = false,
                bars = emptyList(),
                monthBlocks = emptyList(),
                dayBlocks = emptyList(),
            ),
        )
    }

    @Test
    fun `replacing CurveInteractionState with same pointCount keeps Auto-Y tracking and sibling disposal keeps zoom alive`() {
        val series = sampleSeries(withUsdt = true)
        var curveState by mutableStateOf(CurveInteractionState())
        val sharedBarState = BarYZoomState()
        var showSiblingAnimator by mutableStateOf(true)
        var barZoom by mutableStateOf(1.0f)
        lateinit var primaryAnimateBar: (Float) -> Unit
        show {
            Column(Modifier.fillMaxSize()) {
                primaryAnimateBar = rememberBarZoomAnimator(barZoom, sharedBarState) { barZoom = it }
                if (showSiblingAnimator) {
                    rememberBarZoomAnimator(barZoom, sharedBarState) { barZoom = it }
                }
                BrktInteractiveCurveCanvas(
                    series = series,
                    totalR = 5.0,
                    state = curveState,
                    zone = ZoneOffset.UTC,
                    fromLabel = "Dec 1",
                    toLabel = "Dec 8",
                    sameDay = false,
                    onSelectRange = {},
                    modifier = Modifier.width(340.dp).height(220.dp),
                )
            }
        }
        compose.waitForIdle()

        // Replace state instance while keeping exact same pointCount, then zoom + pan under Auto-Y.
        compose.runOnIdle {
            curveState = CurveInteractionState()
        }
        compose.waitForIdle()
        compose.runOnIdle {
            curveState.zoomTo(3.5f, series.points.size)
            curveState.panTo(3.0f, series.points.size)
        }
        compose.waitForIdle()
        assertEquals(3.5f, curveState.zoom, 0.001f)

        // Disposing a sibling rememberBarZoomAnimator must NOT cancel the primary animator's zoom.
        compose.runOnIdle {
            primaryAnimateBar(2.0f)
            showSiblingAnimator = false
        }
        compose.waitForIdle()
        assertEquals(2.0f, barZoom, 0.01f)
    }

    @Test
    fun `curve readout card displays Max DD duration sub-line only for real drawdowns with exact timestamps`() {
        // sampleSeries: idx 0 = origin (day 0), idx 1 = +2R (day 1), idx 2 = +4R (day 2, peak),
        // idx 3 = +3R (day 3), idx 4 = +2R (day 4), idx 5 = +1R (day 5, trough = 3d after peak).
        val exactSeries = sampleSeries(withUsdt = false)
        val noDdPts = listOf(
            CurvePoint(t0 + 24L * hour, 2.0, won = true),
            CurvePoint(t0 + 48L * hour, 4.0, won = true),
        )
        val noDdSeries = buildCurveSeries(noDdPts, emptyList(), t0, t0 + 72L * hour)
        val synthSeries = buildCurveSeries(emptyList(), listOf(2f, 4f, 1f, 3f), t0, t0 + 96L * hour)
        var activeSeries by mutableStateOf(exactSeries)
        val state = CurveInteractionState()
        show {
            BrktCurveReadoutCard(
                series = activeSeries,
                state = state,
                zone = ZoneOffset.UTC,
                fromLabel = "Dec 1",
                toLabel = "Dec 8",
                sameDay = false,
                onClear = {},
            )
        }
        compose.onNodeWithText("−3.0R").assertIsDisplayed()
        compose.onNodeWithText("3d").assertIsDisplayed()

        // Monotonic up series (0 drawdown) omits duration sub-line cleanly.
        compose.runOnIdle { activeSeries = noDdSeries }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("3d").fetchSemanticsNodes().size)

        // Synthetic float curve (hasExactTimestamps = false) omits duration sub-line cleanly.
        compose.runOnIdle { activeSeries = synthSeries }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("3d").fetchSemanticsNodes().size)
    }

    @Test
    fun `expanded visuals overlay accepts shared chartHeightDp and toggles History on single tap across modes`() {
        var modeIdx by mutableStateOf(0)
        var sharedHeight by mutableStateOf(320f)
        show {
            BrktExpandedVisualsOverlay(
                visible = true,
                title = "Brkt3 Visuals",
                isHeatmap = modeIdx == 2,
                onToggleHeatmap = {},
                isDayGranularity = false,
                onToggleDay = {},
                onClose = {},
                modeLabels = listOf("Curve", "Bars", "Heatmap"),
                selectedModeIndex = modeIdx,
                onSelectMode = { modeIdx = it },
                selection = null,
                emptyReadoutLabel = "Tap item",
                emptyReadoutTrailing = "10 trades",
                footerHint = "Hint",
                chartHeightDp = sharedHeight,
                onChartHeightChange = { sharedHeight = it },
                lazyTradeTray = {
                    item { Txt("Tray entry row", size = 12) }
                },
            ) { mod ->
                Box(mod)
            }
        }
        for (idx in listOf(0, 1, 2)) {
            compose.runOnIdle { modeIdx = idx }
            compose.waitForIdle()
            compose.onNodeWithText("Tray entry row").assertIsDisplayed()
            compose.onNodeWithContentDescription("Collapse trade history").performClick()
            compose.waitForIdle()
            assertEquals(0, compose.onAllNodesWithText("Tray entry row").fetchSemanticsNodes().size)
            compose.onNodeWithText("Pull up for history").assertIsDisplayed()
            compose.onNodeWithContentDescription("Expand trade history").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Tray entry row").assertIsDisplayed()
        }
    }

    @Test
    fun `preview resizable readout panel commits drag without snap-back, ignores quick drags, and resets on double tap`() {
        var committedHeight by mutableStateOf(280f)
        var previewHeight by mutableStateOf(280f)
        var resizing by mutableStateOf(false)
        var commitCount = 0
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.width(340.dp).height(previewHeight.dp))
                BrktResizableReadoutPanel(
                    chartHeightDp = previewHeight,
                    resizing = resizing,
                    onResizingChange = { resizing = it },
                    onHeightPreview = { previewHeight = it },
                    onHeightCommit = {
                        commitCount++
                        committedHeight = it
                    },
                    modifier = Modifier.testTag("resizePanel"),
                ) {
                    Txt("Readout body", size = 12)
                }
            }
        }
        // 1. Quick vertical drag (< 250ms) does NOT trigger resize or commit.
        compose.onNodeWithTag("resizePanel").performTouchInput {
            down(center)
            advanceEventTime(50L)
            moveTo(center + Offset(0f, 80f))
            advanceEventTime(40L)
            up()
        }
        compose.waitForIdle()
        assertEquals(0, commitCount)
        assertEquals(280f, previewHeight, 0.5f)

        // 2. 250ms+ hold + drag down commits taller height and retains it after release.
        compose.onNodeWithTag("resizePanel").performTouchInput {
            down(center)
            advanceEventTime(300L)
            moveTo(center + Offset(0f, 120f))
            advanceEventTime(40L)
            up()
        }
        compose.waitForIdle()
        assertEquals(1, commitCount)
        assertTrue(committedHeight > 300f, "Expected committedHeight > 300f, was $committedHeight")
        assertEquals(committedHeight, previewHeight, 0.5f)

        // 3. Double-tap resets smoothly to 280dp.
        compose.onNodeWithTag("resizePanel").performTouchInput {
            click(center)
            advanceEventTime(120L)
            click(center)
        }
        compose.waitForIdle()
        assertEquals(280f, committedHeight, 0.5f)
        assertEquals(280f, previewHeight, 0.5f)
    }

    @Test
    fun `expanded overlay fast 1-move flick toggles History and constrained stationary hold keeps saved Preview height`() {
        var committedHeight = 360f
        var commitCount = 0
        show {
            // Short constrained container (~460dp) where saved 360dp exceeds avail - minHistory.
            Box(Modifier.width(360.dp).height(460.dp)) {
                BrktExpandedVisualsOverlay(
                    visible = true,
                    title = "Brkt3 Curve",
                    isHeatmap = false,
                    onToggleHeatmap = {},
                    isDayGranularity = false,
                    onToggleDay = {},
                    onClose = {},
                    selection = null,
                    emptyReadoutLabel = "Full range",
                    emptyReadoutTrailing = "10 trades",
                    footerHint = "Hint",
                    showGranularity = false,
                    chartHeightDp = committedHeight,
                    onChartHeightChange = {
                        commitCount++
                        committedHeight = it
                    },
                    lazyTradeTray = {
                        item { Txt("Tray flick row", size = 12) }
                    },
                ) { mod ->
                    Box(mod)
                }
            }
        }
        compose.onNodeWithText("Tray flick row").assertIsDisplayed()

        // 1. Stationary 300ms hold on constrained screen must NOT clobber saved 360dp Preview height.
        compose.onNodeWithContentDescription("Collapse trade history").performTouchInput {
            down(center)
            advanceEventTime(320L)
            up()
        }
        compose.waitForIdle()
        assertEquals(0, commitCount)
        assertEquals(360f, committedHeight, 0.1f)

        // 2. Fast 1-move flick down collapses History cleanly.
        compose.onNodeWithContentDescription("Collapse trade history").performTouchInput {
            down(center)
            advanceEventTime(20L)
            moveTo(center + Offset(0f, 35f))
            advanceEventTime(20L)
            moveTo(center + Offset(0f, 90f))
            up()
        }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Tray flick row").fetchSemanticsNodes().size)
        compose.onNodeWithText("Pull up for history").assertIsDisplayed()

        // 3. Fast 1-move flick up expands History cleanly.
        compose.onNodeWithContentDescription("Expand trade history").performTouchInput {
            down(center)
            advanceEventTime(20L)
            moveTo(center - Offset(0f, 35f))
            advanceEventTime(20L)
            moveTo(center - Offset(0f, 90f))
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Tray flick row").assertIsDisplayed()
    }

    @Test
    fun `rememberCurveZoomAnimator sibling disposal preserves zoom and RangeDrag keeps grab offset`() {
        val series = sampleSeries(withUsdt = false)
        val curveState = CurveInteractionState().apply {
            anchorA = 1
            anchorB = 3
        }
        var showSibling by mutableStateOf(true)
        lateinit var primaryAnimateCurve: (Float) -> Unit
        show {
            Column(Modifier.fillMaxSize()) {
                primaryAnimateCurve = rememberCurveZoomAnimator(curveState, series.points.size)
                if (showSibling) {
                    rememberCurveZoomAnimator(curveState, series.points.size)
                }
                BrktInteractiveCurveCanvas(
                    series = series,
                    totalR = 5.0,
                    state = curveState,
                    zone = ZoneOffset.UTC,
                    fromLabel = "Dec 1",
                    toLabel = "Dec 8",
                    sameDay = false,
                    onSelectRange = {},
                    modifier = Modifier.width(340.dp).height(220.dp).testTag("curveCanvas"),
                )
            }
        }
        compose.waitForIdle()

        // Long-press inside selected range [1..3] (> RANGE_LONG_PRESS_MS 350ms) and drag right -> width stays 2.
        compose.onNodeWithTag("curveCanvas").performTouchInput {
            val start = Offset(width * 0.38f, height * 0.5f)
            down(start)
            advanceEventTime(400L)
            moveTo(Offset(width * 0.72f, height * 0.5f))
            advanceEventTime(50L)
            up()
        }
        compose.waitForIdle()
        val a = curveState.anchorA!!
        val b = curveState.anchorB!!
        assertEquals(2, abs(b - a), "RangeDrag must preserve range width (2)")
        assertTrue(minOf(a, b) > 1, "RangeDrag should translate range right from idx 1, got $a..$b")

        // Disposing sibling rememberCurveZoomAnimator must NOT cancel primary zoom animation.
        compose.runOnIdle {
            primaryAnimateCurve(2.0f)
            showSibling = false
        }
        compose.waitForIdle()
        assertEquals(2.0f, curveState.zoom, 0.05f)
    }
}
