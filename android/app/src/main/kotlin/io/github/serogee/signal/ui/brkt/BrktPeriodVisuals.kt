package io.github.serogee.signal.ui.brkt

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BrktCalendarWeekRow
import io.github.serogee.signal.data.BrktDayBucket
import io.github.serogee.signal.data.BrktMonthBucket
import io.github.serogee.signal.data.BrktMonthCalendarBlock
import io.github.serogee.signal.data.BrktQuarterRow
import io.github.serogee.signal.data.BrktWinRange
import io.github.serogee.signal.data.BrktYearQuarterBlock
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.wilson95
import io.github.serogee.signal.ui.animatedChevronRotation
import io.github.serogee.signal.ui.lineBelow
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal val VizSurface2 = Color(0xFF151921)
internal val VizPill = Color(0xFF202530)
internal val VizViewport = Color(0xFF0C0E12)
private val VizEmptyTile = Color(0xFF13171E)
private val VizEmptyText = Color(0xFF555D6B)
private val VizSoftHighlight = Color(0x14FFFFFF)
private val VizBarHighlight = Color(0x16FFFFFF)
private val VizZeroDash = Color(0xFF303642)
private val HeatLightGreen = Color(0xFF7CF2BF)
private val HeatLightRed = Color(0xFFFF9CA8)
private val HeatDarkInk = Color(0xFF05080C)

internal val BRKT_ZOOM_STEPS = listOf(0.5f, 0.75f, 1.0f, 1.5f, 2.0f, 3.0f)

private val MONTH_NAMES = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val SUNDAY_WEEKDAYS = listOf("S", "M", "T", "W", "T", "F", "S")

internal fun monthShort(month: Int): String = MONTH_NAMES[(month - 1).coerceIn(0, 11)]

internal fun formatSignedR(value: Double, digits: Int = 1): String = signed(value, digits) + "R"

internal fun formatCellR(value: Double, decimal: Boolean = true): String {
    if (abs(value) < 0.05) return "0"
    val sign = if (value > 0) "+" else "-"
    return if (decimal) {
        String.format(Locale.US, "%s%.1f", sign, abs(value))
    } else {
        "$sign${abs(value).roundToInt()}"
    }
}

private fun heatBackground(r: Double, scale: Double): Color {
    if (abs(r) < 0.005) return VizSurface2
    val t = (abs(r) / scale).coerceIn(0.0, 1.0)
    val alpha = (0.16 + t * 0.72).toFloat()
    return (if (r > 0) Colors.Green else Colors.Red).copy(alpha = alpha)
}

private fun heatForeground(r: Double, scale: Double): Color {
    if (abs(r) < 0.005) return VizEmptyText
    val t = (abs(r) / scale).coerceIn(0.0, 1.0)
    return when {
        t > 0.54 -> HeatDarkInk
        r > 0 -> HeatLightGreen
        else -> HeatLightRed
    }
}

/** Selected tile, bar, week total, quarter total, or curve range shared by Live and Backtest. */
internal sealed interface BrktVisualSelection {
    val key: String
    val label: String
    val r: Double
    val won: Int
    val lost: Int
    val trades: Int get() = won + lost

    fun matches(date: LocalDate): Boolean

    fun matchesTrade(timeMs: Long, date: LocalDate): Boolean = matches(date)

    data class Day(val bucket: BrktDayBucket) : BrktVisualSelection {
        override val key: String = bucket.date.toString()
        override val label: String = bucket.date.toString()
        override val r: Double = bucket.r
        override val won: Int = bucket.won
        override val lost: Int = bucket.lost
        override fun matches(date: LocalDate): Boolean = date == bucket.date
    }

    data class Week(val row: BrktCalendarWeekRow) : BrktVisualSelection {
        override val key: String = "wk-${row.yearMonth}-${row.weekIndex}"
        override val label: String = run {
            val m = monthShort(row.yearMonth.monthValue)
            val d1 = row.firstDay.dayOfMonth
            val d2 = row.lastDay.dayOfMonth
            val range = if (d1 == d2) "$m $d1" else "$m $d1 to $d2"
            "Week ($range, ${row.yearMonth.year})"
        }
        override val r: Double = row.r
        override val won: Int = row.won
        override val lost: Int = row.lost
        private val dates: Set<LocalDate> = row.days.mapNotNull { it?.date }.toSet()
        override fun matches(date: LocalDate): Boolean = date in dates
    }

    data class Month(val bucket: BrktMonthBucket) : BrktVisualSelection {
        override val key: String = bucket.yearMonth.toString()
        override val label: String = "${monthShort(bucket.yearMonth.monthValue)} ${bucket.yearMonth.year}"
        override val r: Double = bucket.r
        override val won: Int = bucket.won
        override val lost: Int = bucket.lost
        override fun matches(date: LocalDate): Boolean = YearMonth.from(date) == bucket.yearMonth
    }

    data class Quarter(val row: BrktQuarterRow) : BrktVisualSelection {
        override val key: String = "q-${row.year}-${row.quarter}"
        override val label: String = run {
            val startM = (row.quarter - 1) * 3 + 1
            "Q${row.quarter} ${row.year} (${monthShort(startM)} to ${monthShort(startM + 2)})"
        }
        override val r: Double = row.r
        override val won: Int = row.won
        override val lost: Int = row.lost
        private val monthSet: Set<YearMonth> = (0..2).map { YearMonth.of(row.year, (row.quarter - 1) * 3 + 1 + it) }.toSet()
        override fun matches(date: LocalDate): Boolean = YearMonth.from(date) in monthSet
    }

    data class Range(
        override val key: String,
        override val label: String,
        override val r: Double,
        override val won: Int,
        override val lost: Int,
        val startIdx: Int,
        val endIdx: Int,
        val firstTradeTimeMs: Long,
        val lastTradeTimeMs: Long,
        val startDate: LocalDate,
        val endDate: LocalDate,
        val hasExactTimestamps: Boolean,
        val maxDd: Double,
        val netUsdt: Double?,
    ) : BrktVisualSelection {
        override fun matches(date: LocalDate): Boolean = !date.isBefore(startDate) && !date.isAfter(endDate)

        override fun matchesTrade(timeMs: Long, date: LocalDate): Boolean =
            if (hasExactTimestamps) timeMs in firstTradeTimeMs..lastTradeTimeMs else matches(date)
    }
}

internal fun resolveUpdatedPeriodSelection(
    sel: BrktVisualSelection,
    isBars: Boolean,
    isMonthGran: Boolean,
    bars: List<BrktBarItem>,
    monthBlocks: List<BrktYearQuarterBlock>,
    dayBlocks: List<BrktMonthCalendarBlock>,
): BrktVisualSelection? = when {
    isBars -> bars.firstOrNull { it.key == sel.key }?.selection
    isMonthGran -> {
        var found: BrktVisualSelection? = null
        outer@ for (yr in monthBlocks) {
            for (q in yr.quarters) {
                if ("q-${q.year}-${q.quarter}" == sel.key) {
                    found = BrktVisualSelection.Quarter(q)
                    break@outer
                }
                val m = q.months.firstOrNull { it?.yearMonth?.toString() == sel.key }
                if (m != null) {
                    found = BrktVisualSelection.Month(m)
                    break@outer
                }
            }
        }
        found
    }
    else -> {
        var found: BrktVisualSelection? = null
        outer@ for (blk in dayBlocks) {
            for (w in blk.weeks) {
                if ("wk-${w.yearMonth}-${w.weekIndex}" == sel.key) {
                    found = BrktVisualSelection.Week(w)
                    break@outer
                }
                val d = w.days.firstOrNull { it?.date?.toString() == sel.key }
                if (d != null) {
                    found = BrktVisualSelection.Day(d)
                    break@outer
                }
            }
        }
        found
    }
}

internal fun isPeriodSelectionPresent(
    sel: BrktVisualSelection,
    isBars: Boolean,
    isMonthGran: Boolean,
    bars: List<BrktBarItem>,
    monthBlocks: List<BrktYearQuarterBlock>,
    dayBlocks: List<BrktMonthCalendarBlock>,
): Boolean = resolveUpdatedPeriodSelection(sel, isBars, isMonthGran, bars, monthBlocks, dayBlocks) != null

internal data class BrktBarItem(
    val key: String,
    val shortLabel: String,
    val emphasizeLabel: Boolean,
    val r: Double,
    val won: Int,
    val lost: Int,
    val selection: BrktVisualSelection,
) {
    val trades get() = won + lost
}

/** Hoisted logical vertical Y-zoom state for Bars charts, shared between Preview and Expanded views. */
internal class BarYZoomState {
    var yAuto by mutableStateOf(true)
    var yZoom by mutableFloatStateOf(1.0f)
    var yCenter by mutableDoubleStateOf(0.0)
    var yBaseRPerPx by mutableDoubleStateOf(0.0)
    var yAxisDragging by mutableStateOf(false)
    var activeZoomTarget by mutableStateOf<Float?>(null)
    var resetToken by mutableIntStateOf(0)
    internal var zoomAnimJob: Job? = null

    fun cancelZoomAnimation() {
        zoomAnimJob?.cancel()
        zoomAnimJob = null
        activeZoomTarget = null
    }

    fun resetYAuto() {
        yAuto = true
        yZoom = 1.0f
        yBaseRPerPx = 0.0
    }

    fun resetAll() {
        cancelZoomAnimation()
        yAuto = true
        yZoom = 1.0f
        yCenter = 0.0
        yBaseRPerPx = 0.0
        yAxisDragging = false
        resetToken++
    }
}

/** Pure shared Bars Y bounds computation used by both the sticky 44dp Y-axis and scrolled bars canvas. */
internal fun computeBarAutoYBounds(bars: List<BrktBarItem>): Pair<Double, Double> {
    if (bars.isEmpty()) return -1.0 to 1.0
    val maxPos = max(1.0, bars.maxOfOrNull { it.r } ?: 1.0)
    val maxNeg = min(-0.5, bars.minOfOrNull { it.r } ?: -0.5)
    return maxNeg to maxPos
}

/** Smoothly animates Bars horizontal zoom over 220ms using [BrktEase], supporting rapid multi-tap stepping. */
@Composable
internal fun rememberBarZoomAnimator(
    currentZoom: Float,
    yZoomState: BarYZoomState,
    onZoomChange: (Float) -> Unit,
): (Float) -> Unit {
    val scope = rememberCoroutineScope()
    val latestZoom by rememberUpdatedState(currentZoom)
    val latestOnZoom by rememberUpdatedState(onZoomChange)
    val ownedJobRef = remember(yZoomState) { arrayOfNulls<Job>(1) }
    DisposableEffect(yZoomState) {
        onDispose {
            val owned = ownedJobRef[0]
            if (owned != null && yZoomState.zoomAnimJob === owned) {
                yZoomState.cancelZoomAnimation()
            }
            ownedJobRef[0] = null
        }
    }
    return remember(yZoomState) {
        { rawTarget ->
            val target = rawTarget.coerceIn(0.5f, 3.0f)
            yZoomState.cancelZoomAnimation()
            if (abs(target - latestZoom) < 0.005f) {
                ownedJobRef[0] = null
                latestOnZoom(target)
            } else {
                yZoomState.activeZoomTarget = target
                val startZoom = latestZoom
                val job = scope.launch {
                    try {
                        var startNs = 0L
                        while (true) {
                            val done = withFrameNanos { frameNs ->
                                if (startNs == 0L) startNs = frameNs
                                val elapsedMs = (frameNs - startNs) / 1_000_000f
                                val rawT = (elapsedMs / 220f).coerceIn(0f, 1f)
                                val eased = BrktEase.transform(rawT)
                                latestOnZoom(startZoom + (target - startZoom) * eased)
                                rawT >= 1f
                            }
                            if (done) break
                        }
                        latestOnZoom(target)
                    } finally {
                        if (yZoomState.activeZoomTarget == target) {
                            yZoomState.activeZoomTarget = null
                        }
                    }
                }
                ownedJobRef[0] = job
                yZoomState.zoomAnimJob = job
            }
        }
    }
}

/**
 * Vertical Year-Month heatmap grouped in Quarterly rows (Q4 Oct-Dec down to Q1 Jan-Mar)
 * with clean unboxed right-aligned Q1-Q4 totals and zero dividing lines.
 */
@Composable
internal fun BrktQuarterlyMonthHeatmap(
    blocks: List<BrktYearQuarterBlock>,
    selectedKey: String?,
    scale: Double,
    onSelect: (BrktVisualSelection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    Box(modifier.clip(RoundedCornerShape(7.dp)).background(VizViewport)) {
        if (blocks.isEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                Txt("No closed trades yet", size = 11.5, color = Colors.Muted, weight = FontWeight.Medium)
            }
            return@Box
        }
        Column(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .verticalScroll(scroll)
                .padding(horizontal = 7.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (block in blocks) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        Arrangement.SpaceBetween,
                        Alignment.Bottom,
                    ) {
                        Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.Bottom) {
                            Txt("${block.year}", size = 12, weight = FontWeight.Bold)
                            Txt("${block.greenMonths}/${block.activeMonths} green", size = 10, color = Colors.Muted)
                        }
                        Txt(
                            formatSignedR(block.r, 1),
                            size = 11.5,
                            color = when {
                                block.activeMonths == 0 || abs(block.r) < 1e-6 -> Colors.Muted
                                block.r < 0 -> Colors.Red
                                else -> Colors.Green
                            },
                            weight = FontWeight.Bold,
                        )
                    }
                    for (qRow in block.quarters) {
                        val qSel = BrktVisualSelection.Quarter(qRow)
                        Row(
                            Modifier.fillMaxWidth(),
                            Arrangement.spacedBy(5.dp),
                            Alignment.CenterVertically,
                        ) {
                            qRow.months.forEachIndexed { offset, monthBucket ->
                                val monthNum = (qRow.quarter - 1) * 3 + 1 + offset
                                val ym = YearMonth.of(block.year, monthNum)
                                val bucket = monthBucket ?: BrktMonthBucket(ym, 0.0, 0, 0)
                                val hasTrades = bucket.trades > 0
                                val isSel = selectedKey == ym.toString()
                                val bg = if (hasTrades) heatBackground(bucket.r, scale) else VizEmptyTile
                                val fg = if (hasTrades) heatForeground(bucket.r, scale) else VizEmptyText
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .height(39.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(bg)
                                        .then(
                                            if (isSel) Modifier.border(1.5.dp, Colors.Text, RoundedCornerShape(6.dp))
                                            else Modifier,
                                        )
                                        .semantics { selected = isSel }
                                        .press("${monthShort(monthNum)} ${block.year}") {
                                            onSelect(BrktVisualSelection.Month(bucket))
                                        }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Txt(monthShort(monthNum), size = 9, color = fg.copy(alpha = 0.84f))
                                        if (hasTrades) {
                                            Txt("${bucket.won}W ${bucket.lost}L", size = 8.5, color = fg.copy(alpha = 0.84f))
                                        }
                                    }
                                    Txt(
                                        if (hasTrades) "${formatCellR(bucket.r, decimal = true)}R" else "-",
                                        size = 11,
                                        color = fg,
                                        weight = FontWeight.Bold,
                                    )
                                }
                            }
                            // Unboxed right-aligned Q1..Q4 total column (no box, no hairline).
                            val qSelected = selectedKey == qSel.key
                            val hasQ = qRow.trades > 0
                            Column(
                                Modifier
                                    .width(50.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (qSelected) VizSoftHighlight else Color.Transparent)
                                    .semantics { selected = qSelected }
                                    .press(qSel.label) { onSelect(qSel) }
                                    .padding(horizontal = 2.dp, vertical = 2.dp),
                                horizontalAlignment = Alignment.End,
                            ) {
                                Txt("Q${qRow.quarter}", size = 8.5, color = Colors.Muted, lineHeight = 1.1)
                                Txt(
                                    if (hasQ) "${formatCellR(qRow.r, decimal = true)}R" else "-",
                                    size = 10,
                                    color = if (!hasQ) Colors.Muted else if (qRow.r < 0) Colors.Red else Colors.Green,
                                    weight = FontWeight.Bold,
                                    lineHeight = 1.15,
                                )
                                if (hasQ) {
                                    Txt("${qRow.won}W ${qRow.lost}L", size = 8, color = Colors.Muted, lineHeight = 1.1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Sunday-start Day calendar heatmap (S M T W T F S | Wk) with a fixed non-bleeding weekday header
 * placed strictly outside and above the clipped vertical scroll viewport, plus unboxed right-aligned Wk totals.
 */
@Composable
internal fun BrktSundayDayHeatmap(
    blocks: List<BrktMonthCalendarBlock>,
    selectedKey: String?,
    scale: Double,
    onSelect: (BrktVisualSelection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(blocks.firstOrNull()?.yearMonth, blocks.size) {
        if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
            listState.scrollToItem(0)
        }
    }
    Column(modifier.clip(RoundedCornerShape(7.dp)).background(VizViewport)) {
        // Fixed non-bleeding header strictly ABOVE the lazily scrollable calendar container.
        Row(
            Modifier
                .fillMaxWidth()
                .background(VizViewport)
                .padding(start = 7.dp, top = 6.dp, end = 7.dp, bottom = 5.dp),
            Arrangement.spacedBy(3.dp),
            Alignment.CenterVertically,
        ) {
            for (dayLabel in SUNDAY_WEEKDAYS) {
                Txt(
                    dayLabel,
                    Modifier.weight(1f),
                    size = 9.5,
                    color = Colors.Muted,
                    weight = FontWeight.SemiBold,
                    align = TextAlign.Center,
                )
            }
            Txt(
                "Wk",
                Modifier.width(44.dp).padding(end = 2.dp),
                size = 9.5,
                color = Colors.Muted,
                weight = FontWeight.SemiBold,
                align = TextAlign.End,
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
        if (blocks.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Txt("No closed trades yet", size = 11.5, color = Colors.Muted, weight = FontWeight.Medium)
            }
            return@Column
        }
        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds(),
            state = listState,
            contentPadding = PaddingValues(start = 7.dp, top = 4.dp, end = 7.dp, bottom = 8.dp),
        ) {
            itemsIndexed(blocks, key = { _, block -> block.yearMonth.toString() }) { idx, block ->
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = if (idx == 0) 2.dp else 9.dp, bottom = 4.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                            Txt(
                                "${monthShort(block.yearMonth.monthValue)} ${block.yearMonth.year}",
                                size = 11,
                                weight = FontWeight.Bold,
                            )
                            Txt("${block.greenDays}/${block.activeDays} green", size = 9.5, color = Colors.Muted)
                        }
                        Txt(
                            formatSignedR(block.r, 1),
                            size = 11,
                            color = when {
                                block.activeDays == 0 || abs(block.r) < 1e-6 -> Colors.Muted
                                block.r < 0 -> Colors.Red
                                else -> Colors.Green
                            },
                            weight = FontWeight.Bold,
                        )
                    }
                    for (week in block.weeks) {
                        val wkSel = BrktVisualSelection.Week(week)
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 3.dp),
                            Arrangement.spacedBy(3.dp),
                            Alignment.CenterVertically,
                        ) {
                            for (day in week.days) {
                                if (day == null) {
                                    Spacer(Modifier.weight(1f).height(30.dp))
                                } else {
                                    val hasTrades = day.trades > 0
                                    val isSel = selectedKey == day.date.toString()
                                    val bg = if (hasTrades) heatBackground(day.r, scale) else VizEmptyTile
                                    val fg = if (hasTrades) heatForeground(day.r, scale) else VizEmptyText
                                    Column(
                                        Modifier
                                            .weight(1f)
                                            .height(30.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(bg)
                                            .then(
                                                if (isSel) Modifier.border(1.5.dp, Colors.Text, RoundedCornerShape(5.dp))
                                                else Modifier,
                                            )
                                            .semantics { selected = isSel }
                                            .press(day.date.toString()) { onSelect(BrktVisualSelection.Day(day)) }
                                            .padding(horizontal = 1.dp, vertical = 2.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Txt("${day.date.dayOfMonth}", size = 8, color = fg.copy(alpha = 0.75f), lineHeight = 1.0)
                                        if (hasTrades) {
                                            Txt(
                                                formatCellR(day.r, decimal = true),
                                                size = 8.5,
                                                color = fg,
                                                weight = FontWeight.Bold,
                                                lineHeight = 1.1,
                                            )
                                        }
                                    }
                                }
                            }
                            // Unboxed right-aligned Wk total column (no container box, no dividing line).
                            val wkSelected = selectedKey == wkSel.key
                            val hasWk = week.trades > 0
                            Column(
                                Modifier
                                    .width(44.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (wkSelected) VizSoftHighlight else Color.Transparent)
                                    .semantics { selected = wkSelected }
                                    .press(wkSel.label) { onSelect(wkSel) }
                                    .padding(horizontal = 2.dp, vertical = 2.dp),
                                horizontalAlignment = Alignment.End,
                            ) {
                                Txt(
                                    if (hasWk) formatCellR(week.r, decimal = true) else "-",
                                    size = 9.5,
                                    color = if (!hasWk) Colors.Muted else if (week.r < 0) Colors.Red else Colors.Green,
                                    weight = FontWeight.Bold,
                                    lineHeight = 1.1,
                                )
                                if (hasWk) {
                                    Txt("${week.won}W ${week.lost}L", size = 7.5, color = Colors.Muted, lineHeight = 1.1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dense horizontally scrollable and zoomable R bar histogram with a pinned 44dp left R Y-axis
 * supporting Binance-style vertical Y-zoom, world-anchored nice ticks, clipping, and 0-trade empty state.
 */
@Composable
internal fun BrktZoomableBarChart(
    bars: List<BrktBarItem>,
    isMonthGranularity: Boolean,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    selectedKey: String?,
    onSelect: (BrktVisualSelection) -> Unit,
    modifier: Modifier = Modifier,
    yZoomState: BarYZoomState? = null,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val scroll = rememberScrollState()
    val yState = yZoomState ?: remember { BarYZoomState() }
    val padTopPx = with(density) { 16.dp.toPx() }
    val padBotPx = with(density) { 22.dp.toPx() }
    val edgeFadePx = with(density) { 10.dp.toPx() }
    val doubleTapSlopPx = with(density) { 24.dp.toPx() }
    val yDragScalePx = with(density) { 70.dp.toPx() }.toDouble().coerceAtLeast(1.0)

    val autoBounds = remember(bars) { computeBarAutoYBounds(bars) }

    // Per-viewport visual Y state so simultaneously mounted Preview and Expanded Bars charts never fight.
    var plotHPx by remember { mutableFloatStateOf(0f) }
    var dispYMin by remember(yState, yState.resetToken) { mutableDoubleStateOf(Double.NaN) }
    var dispYMax by remember(yState, yState.resetToken) { mutableDoubleStateOf(Double.NaN) }
    var yStep by remember(yState, yState.resetToken) { mutableDoubleStateOf(0.0) }
    var prevYStep by remember(yState, yState.resetToken) { mutableDoubleStateOf(0.0) }
    var yStepBlend by remember(yState, yState.resetToken) { mutableFloatStateOf(1.0f) }

    if (dispYMin.isNaN() || dispYMax.isNaN()) {
        dispYMin = autoBounds.first
        dispYMax = autoBounds.second
    }

    val latestAutoBounds by rememberUpdatedState(autoBounds)

    LaunchedEffect(yState, yState.resetToken, yState.yAuto, yState.yCenter, yState.yZoom, yState.yBaseRPerPx, plotHPx) {
        if (!yState.yAuto && yState.yBaseRPerPx > 0.0 && plotHPx > 1f) {
            val span = max(0.2, (yState.yBaseRPerPx * plotHPx) / yState.yZoom)
            dispYMin = yState.yCenter - span / 2.0
            dispYMax = yState.yCenter + span / 2.0
        }
    }

    LaunchedEffect(yState.yAuto, yState, yState.resetToken) {
        if (!yState.yAuto) return@LaunchedEffect
        while (yState.yAuto) {
            snapshotFlow { Triple(latestAutoBounds, dispYMin, dispYMax) }.first { (target, curMin, curMax) ->
                !curMin.isNaN() && !curMax.isNaN() &&
                    (abs(target.first - curMin) > 0.008 || abs(target.second - curMax) > 0.008)
            }
            var lastNs = 0L
            while (yState.yAuto) {
                val done = withFrameNanos { frameNs ->
                    val (tMin, tMax) = latestAutoBounds
                    if (lastNs == 0L) {
                        lastNs = frameNs
                        false
                    } else {
                        val dtMs = ((frameNs - lastNs) / 1_000_000.0).coerceIn(1.0, 48.0)
                        lastNs = frameNs
                        val alpha = 1.0 - exp(-dtMs / 85.0)
                        dispYMin += (tMin - dispYMin) * alpha
                        dispYMax += (tMax - dispYMax) * alpha
                        if (abs(tMin - dispYMin) <= 0.008 && abs(tMax - dispYMax) <= 0.008) {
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

    LaunchedEffect(yState, yState.resetToken, density.density) {
        snapshotFlow {
            val h = plotHPx
            val span = if (!yState.yAuto && yState.yBaseRPerPx > 0.0 && h > 1f) {
                max(0.2, (yState.yBaseRPerPx * h) / yState.yZoom)
            } else {
                val lo = if (dispYMin.isNaN()) latestAutoBounds.first else dispYMin
                val hi = if (dispYMax.isNaN()) latestAutoBounds.second else dispYMax
                max(0.2, hi - lo)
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

    LaunchedEffect(yStep, yState, yState.resetToken) {
        if (yStep <= 0.0 || prevYStep <= 0.0 || abs(prevYStep - yStep) < 1e-9) {
            yStepBlend = 1.0f
            return@LaunchedEffect
        }
        var startNs = 0L
        while (true) {
            val done = withFrameNanos { frameNs ->
                if (startNs == 0L) startNs = frameNs
                val elapsedMs = (frameNs - startNs) / 1_000_000f
                val t = (elapsedMs / 200f).coerceIn(0f, 1f)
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

    val baseStepDp = if (isMonthGranularity) {
        if (bars.size <= 12) 34f else 14f
    } else {
        if (bars.size <= 45) 12f else 5f
    }
    val stepDp = (baseStepDp * zoom).coerceAtLeast(3f)
    val gapDp = if (stepDp >= 18f) 2f else 1f
    val barWDp = (stepDp - gapDp).coerceAtLeast(2f)
    val leftPadDp = 6f
    val contentWidthDp = max(300f, leftPadDp * 2f + bars.size * stepDp)
    val labelEvery = if (isMonthGranularity) {
        if (bars.size <= 12) 1 else if (stepDp >= 20f) 3 else 6
    } else {
        max(3, (56f / stepDp).roundToInt())
    }
    val showBarValues = stepDp >= 28f

    val currentZoom by rememberUpdatedState(zoom)
    val currentOnZoom by rememberUpdatedState(onZoomChange)
    val currentBars by rememberUpdatedState(bars)
    val currentStepDp by rememberUpdatedState(stepDp)
    val currentOnSelect by rememberUpdatedState(onSelect)

    var lastYTapMs by remember { mutableStateOf(0L) }
    var lastYTapY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(bars.lastOrNull()?.key, bars.size, isMonthGranularity) {
        scroll.scrollTo(scroll.maxValue)
    }

    Row(
        modifier
            .onSizeChanged { sz ->
                plotHPx = (sz.height - padTopPx - padBotPx).coerceAtLeast(1f)
            }
            .clip(RoundedCornerShape(7.dp))
            .background(VizViewport),
    ) {
        // Sticky 44dp left R Y-axis with vertical swipe zoom and double-tap Auto reset.
        Canvas(
            Modifier
                .width(44.dp)
                .fillMaxHeight()
                .background(VizViewport)
                .pointerInput(yState, touchSlop) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (currentBars.isEmpty()) return@awaitEachGesture
                        val plotH = (size.height - padTopPx - padBotPx).coerceAtLeast(1f)
                        val startX = down.position.x
                        val startY = down.position.y
                        val downTime = down.uptimeMillis
                        var dragging = false
                        var startYZoom = yState.yZoom
                        var lastReleaseUnconsumed = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) {
                                    lastReleaseUnconsumed = event.changes.none { it.isConsumed }
                                    break
                                }
                                val change = pressed.first()
                                val dx = change.position.x - startX
                                val dy = change.position.y - startY
                                if (!dragging && abs(dx) > touchSlop * 1.5f && abs(dx) > abs(dy)) {
                                    return@awaitEachGesture
                                }
                                if (!dragging && abs(dy) > touchSlop) {
                                    dragging = true
                                    yState.yAxisDragging = true
                                    if (yState.yAuto) {
                                        val b = currentDispBounds
                                        val span = max(0.2, b.second - b.first)
                                        yState.yBaseRPerPx = span / plotH
                                        yState.yCenter = (b.first + b.second) / 2.0
                                        yState.yZoom = 1.0f
                                        yState.yAuto = false
                                    }
                                    startYZoom = yState.yZoom
                                }
                                if (dragging) {
                                    val factor = exp(-dy / yDragScalePx).toFloat()
                                    yState.yZoom = (startYZoom * factor).coerceIn(MIN_Y_ZOOM, MAX_Y_ZOOM)
                                    change.consume()
                                }
                            }
                            if (!dragging && !down.isConsumed && lastReleaseUnconsumed) {
                                if (downTime - lastYTapMs <= 320L && abs(startY - lastYTapY) <= doubleTapSlopPx) {
                                    yState.resetYAuto()
                                    lastYTapMs = 0L
                                } else {
                                    lastYTapMs = downTime
                                    lastYTapY = startY
                                }
                            }
                        } finally {
                            yState.yAxisDragging = false
                        }
                    }
                },
        ) {
            val padTop = padTopPx
            val padBot = padBotPx
            val plotH = (size.height - padTop - padBot).coerceAtLeast(1f)
            if (plotH < 8f) return@Canvas
            val plotBottom = padTop + plotH
            val (yMin, yMax) = if (!yState.yAuto && yState.yBaseRPerPx > 0.0) {
                val span = max(0.2, (yState.yBaseRPerPx * plotH) / yState.yZoom)
                (yState.yCenter - span / 2.0) to (yState.yCenter + span / 2.0)
            } else {
                val lo = if (dispYMin.isNaN()) autoBounds.first else dispYMin
                val hi = if (dispYMax.isNaN()) autoBounds.second else dispYMax
                lo to hi
            }
            val ySpan = max(0.2, yMax - yMin)
            fun rToY(value: Double): Float = padTop + ((yMax - value) / ySpan).toFloat() * plotH

            val axisTinted = !yState.yAuto || yState.yAxisDragging
            val axisColor = if (axisTinted) Colors.Blue else Colors.Muted
            val rightEdge = size.width - 5.dp.toPx()

            fun drawTickLabel(k: Long, tv: Double, step: Double, stepAlpha: Float) {
                val y = rToY(tv)
                if (y < padTop - 1f || y > plotBottom + 1f) return
                val edgeDist = min(y - padTop, plotBottom - y)
                val edgeAlpha = if (edgeFadePx > 0f) (edgeDist / edgeFadePx).coerceIn(0f, 1f) else 1f
                val alpha = (stepAlpha * edgeAlpha).coerceIn(0f, 1f)
                if (alpha <= 0.02f) return
                val layout = measurer.measure(
                    formatNiceTickR(k, tv, step),
                    textStyle(9.5, axisColor.copy(alpha = alpha), FontWeight.Normal),
                )
                val maxLabelY = (size.height - layout.size.height).coerceAtLeast(0f)
                drawText(
                    layout,
                    topLeft = Offset(
                        (rightEdge - layout.size.width).coerceAtLeast(1f),
                        (y - layout.size.height / 2f).coerceIn(0f, maxLabelY),
                    ),
                )
            }

            val curStep = if (yStep > 0.0) yStep else computeNiceYStep(ySpan, plotH, 0.0, density.density)
            val prevStep = prevYStep
            val blend = yStepBlend
            val crossfading = blend < 0.999f && prevStep > 0.0 && abs(prevStep - curStep) > 1e-9
            if (crossfading) {
                for ((k, tv) in niceYTicksInRange(yMin, yMax, prevStep)) {
                    if (!isSharedNiceTick(tv, curStep)) drawTickLabel(k, tv, prevStep, 1f - blend)
                }
                for ((k, tv) in niceYTicksInRange(yMin, yMax, curStep)) {
                    val a = if (isSharedNiceTick(tv, prevStep)) 1f else blend
                    drawTickLabel(k, tv, curStep, a)
                }
            } else {
                for ((k, tv) in niceYTicksInRange(yMin, yMax, curStep)) {
                    drawTickLabel(k, tv, curStep, 1f)
                }
            }
        }
        Box(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(if (!yState.yAuto || yState.yAxisDragging) Colors.Blue.copy(alpha = 0.65f) else Colors.Line),
        )
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .semantics { contentDescription = "R bars chart" }
                    .pointerInput(yState) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            yState.cancelZoomAnimation()
                            var pinched = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) {
                                    if (pinched) event.changes.forEach { it.consume() }
                                    break
                                }
                                if (pressed.size >= 2) {
                                    pinched = true
                                    val gestureZoom = event.calculateZoom()
                                    if (abs(gestureZoom - 1f) > 0.005f) {
                                        currentOnZoom((currentZoom * gestureZoom).coerceIn(0.5f, 3.0f))
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (pinched) {
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                    .horizontalScroll(scroll),
            ) {
                Canvas(
                    Modifier
                        .width(contentWidthDp.dp)
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                val list = currentBars
                                if (list.isEmpty()) return@detectTapGestures
                                val leftPx = with(density) { leftPadDp.dp.toPx() }
                                val stepPx = with(density) { currentStepDp.dp.toPx() }
                                val idx = ((offset.x - leftPx) / stepPx).toInt().coerceIn(0, list.lastIndex)
                                currentOnSelect(list[idx].selection)
                            }
                        },
                ) {
                    val padTop = padTopPx
                    val padBot = padBotPx
                    val plotH = (size.height - padTop - padBot).coerceAtLeast(1f)
                    val plotBottom = padTop + plotH
                    val (yMin, yMax) = if (!yState.yAuto && yState.yBaseRPerPx > 0.0) {
                        val span = max(0.2, (yState.yBaseRPerPx * plotH) / yState.yZoom)
                        (yState.yCenter - span / 2.0) to (yState.yCenter + span / 2.0)
                    } else {
                        val lo = if (dispYMin.isNaN()) autoBounds.first else dispYMin
                        val hi = if (dispYMax.isNaN()) autoBounds.second else dispYMax
                        lo to hi
                    }
                    val ySpan = max(0.2, yMax - yMin)
                    fun rToY(value: Double): Float = padTop + ((yMax - value) / ySpan).toFloat() * plotH
                    val zeroY = rToY(0.0)
                    val leftPx = leftPadDp.dp.toPx()
                    val stepPx = stepDp.dp.toPx()
                    val barWPx = barWDp.dp.toPx()
                    val radius = CornerRadius(if (barWDp >= 10f) 2.dp.toPx() else 1.dp.toPx())
                    val dashes = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                    val edgePad = 2.dp.toPx()

                    clipRect(left = 0f, top = padTop, right = size.width, bottom = plotBottom) {
                        fun drawGridLine(tv: Double, stepAlpha: Float) {
                            val gy = rToY(tv)
                            if (gy < padTop - 1f || gy > plotBottom + 1f) return
                            val edgeDist = min(gy - padTop, plotBottom - gy)
                            val edgeAlpha = if (edgeFadePx > 0f) (edgeDist / edgeFadePx).coerceIn(0f, 1f) else 1f
                            val alpha = (stepAlpha * edgeAlpha).coerceIn(0f, 1f)
                            if (alpha <= 0.02f) return
                            drawLine(Colors.Line.copy(alpha = alpha), Offset(0f, gy), Offset(size.width, gy), 1.dp.toPx())
                        }
                        val curStep = if (yStep > 0.0) yStep else computeNiceYStep(ySpan, plotH, 0.0, density.density)
                        val prevStep = prevYStep
                        val blend = yStepBlend
                        val crossfading = blend < 0.999f && prevStep > 0.0 && abs(prevStep - curStep) > 1e-9
                        if (crossfading) {
                            for ((_, tv) in niceYTicksInRange(yMin, yMax, prevStep)) {
                                if (!isSharedNiceTick(tv, curStep)) drawGridLine(tv, 1f - blend)
                            }
                            for ((_, tv) in niceYTicksInRange(yMin, yMax, curStep)) {
                                val a = if (isSharedNiceTick(tv, prevStep)) 1f else blend
                                drawGridLine(tv, a)
                            }
                        } else {
                            for ((_, tv) in niceYTicksInRange(yMin, yMax, curStep)) {
                                drawGridLine(tv, 1f)
                            }
                        }
                        if (0.0 in yMin..yMax) {
                            drawLine(VizZeroDash, Offset(0f, zeroY), Offset(size.width, zeroY), 1.dp.toPx(), pathEffect = dashes)
                        }
                        bars.forEachIndexed { idx, bar ->
                            val x = leftPx + idx * stepPx
                            val rawH = if (abs(bar.r) < 1e-6) 0f else max(2.dp.toPx(), (abs(bar.r) / ySpan).toFloat() * plotH)
                            val y = if (bar.r >= 0) zeroY - rawH else zeroY
                            val isSel = selectedKey == bar.key
                            val alpha = if (selectedKey != null && !isSel) 0.50f else 0.94f
                            if (isSel) {
                                drawRoundRect(
                                    VizBarHighlight,
                                    Offset(x - 1.dp.toPx(), padTop),
                                    Size(barWPx + 2.dp.toPx(), plotH),
                                    CornerRadius(2.dp.toPx()),
                                )
                            }
                            if (rawH > 0f) {
                                drawRoundRect(
                                    color = (if (bar.r >= 0) Colors.Green else Colors.Red).copy(alpha = alpha),
                                    topLeft = Offset(x, y),
                                    size = Size(barWPx, rawH),
                                    cornerRadius = radius,
                                )
                            }
                            val tipY = if (bar.r >= 0) y else y + rawH
                            if (showBarValues && abs(bar.r) >= 0.05 && tipY in padTop..plotBottom) {
                                val txt = formatCellR(bar.r, decimal = !isMonthGranularity)
                                val layout = measurer.measure(txt, textStyle(8.5, Colors.Text, FontWeight.SemiBold))
                                val maxTx = (size.width - layout.size.width - edgePad).coerceAtLeast(edgePad)
                                val tx = (x + (barWPx - layout.size.width) / 2f).coerceIn(edgePad, maxTx)
                                val ty = if (bar.r >= 0) {
                                    (y - layout.size.height - 2.dp.toPx()).coerceAtLeast(padTop + 1.dp.toPx())
                                } else {
                                    val maxNegY = (plotBottom - layout.size.height - 1.dp.toPx()).coerceAtLeast(padTop + 1.dp.toPx())
                                    (y + rawH + 2.dp.toPx()).coerceAtMost(maxNegY)
                                }
                                drawText(layout, topLeft = Offset(tx, ty))
                            }
                        }
                    }

                    // X-axis labels strictly outside clipRect so bars never bleed over dates.
                    bars.forEachIndexed { idx, bar ->
                        val x = leftPx + idx * stepPx
                        val showLbl = if (isMonthGranularity) {
                            bars.size <= 12 || bar.emphasizeLabel || (idx % labelEvery == 0)
                        } else {
                            idx % labelEvery == 0
                        }
                        if (showLbl) {
                            val lblColor = if (bar.emphasizeLabel && isMonthGranularity) Colors.Text else Colors.Muted
                            val layout = measurer.measure(bar.shortLabel, textStyle(9.0, lblColor, FontWeight.Normal))
                            val maxTx = (size.width - layout.size.width - edgePad).coerceAtLeast(edgePad)
                            val tx = (x + (barWPx - layout.size.width) / 2f).coerceIn(edgePad, maxTx)
                            drawText(
                                layout,
                                topLeft = Offset(
                                    tx,
                                    (size.height - layout.size.height - 4.dp.toPx()).coerceAtLeast(0f),
                                ),
                            )
                        }
                    }
                }
            }

            if (bars.isEmpty()) {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Txt("No closed trades yet", size = 11.5, color = Colors.Muted, weight = FontWeight.Medium)
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = !yState.yAuto && bars.isNotEmpty(),
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(120)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 6.dp, top = 6.dp),
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(Colors.BlueBack)
                        .border(1.dp, Colors.Blue.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                        .press("Auto fit Y axis") { yState.resetYAuto() }
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    Alignment.Center,
                ) {
                    Txt("Auto", size = 10, color = Colors.Blue, weight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun BrktZoomControls(
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    steps: List<Float> = BRKT_ZOOM_STEPS,
    enabled: Boolean = true,
    activeTarget: Float? = null,
) {
    val effectiveZoom = activeTarget ?: zoom
    val minStep = steps.firstOrNull() ?: 1.0f
    val maxStep = steps.lastOrNull() ?: 1.0f
    val canOut = enabled && effectiveZoom > minStep + 0.01f
    val canIn = enabled && effectiveZoom < maxStep - 0.01f
    Row(
        Modifier.background(VizSurface2, RoundedCornerShape(7.dp)).padding(2.dp),
        Arrangement.spacedBy(2.dp),
        Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(5.dp))
                .press("Zoom out", enabled = canOut) {
                    val prev = steps.lastOrNull { it < effectiveZoom - 0.01f } ?: minStep
                    onZoomChange(prev)
                },
            Alignment.Center,
        ) { Txt("-", size = 13, color = if (canOut) Colors.Text else Colors.Muted.copy(alpha = 0.35f), weight = FontWeight.SemiBold) }
        Box(
            Modifier
                .width(34.dp)
                .height(22.dp)
                .press("Reset zoom", enabled = enabled) { onZoomChange(1.0f) },
            Alignment.Center,
        ) { Txt("${(zoom * 100f).roundToInt()}%", size = 10, color = Colors.Muted, weight = FontWeight.SemiBold) }
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(5.dp))
                .press("Zoom in", enabled = canIn) {
                    val next = steps.firstOrNull { it > effectiveZoom + 0.01f } ?: maxStep
                    onZoomChange(next)
                },
            Alignment.Center,
        ) { Txt("+", size = 13, color = if (canIn) Colors.Text else Colors.Muted.copy(alpha = 0.35f), weight = FontWeight.SemiBold) }
    }
}

@Composable
internal fun BrktYearStrip(
    choices: List<Int?>,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterVertically,
    ) {
        for (yr in choices) {
            val on = yr == selected
            val label = yr?.toString() ?: "All"
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (on) VizPill else VizSurface2)
                    .semantics { this.selected = on }
                    .press(label) { onSelect(yr) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                Alignment.Center,
            ) { Txt(label, size = 10.5, color = if (on) Colors.Text else Colors.Muted, weight = FontWeight.SemiBold) }
        }
    }
}

@Composable
internal fun BrktReadoutBar(
    selection: BrktVisualSelection?,
    emptyLabel: String,
    emptyTrailing: String,
    showClear: Boolean = false,
    onClear: (() -> Unit)? = null,
    useClearIcon: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(VizSurface2, RoundedCornerShape(7.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp)
            .height(20.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        if (selection == null) {
            Txt(emptyLabel, size = 11, color = Colors.Muted)
            Txt(emptyTrailing, size = 11, color = Colors.Muted)
        } else {
            Txt(selection.label, Modifier.weight(1f).padding(end = 6.dp), size = 11, color = Colors.Muted)
            Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                val hasTrades = selection.trades > 0
                val valText = if (!hasTrades) "No close" else formatSignedR(selection.r, 2)
                val valColor = if (!hasTrades) Colors.Muted else if (selection.r < 0) Colors.Red else Colors.Green
                Txt(valText, size = 11, color = valColor, weight = FontWeight.SemiBold)
                if (hasTrades) {
                    Txt("(${selection.won}W ${selection.lost}L)", size = 11, color = Colors.Muted)
                }
                if (showClear && onClear != null) {
                    if (useClearIcon) {
                        Box(
                            Modifier
                                .size(22.dp, 20.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(VizPill)
                                .press("Clear filter", onClick = onClear),
                            Alignment.Center,
                        ) {
                            IconView(Icon.Cross, 10, Colors.Text, 2.4)
                        }
                    } else {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(VizPill)
                                .press("Clear filter", onClick = onClear)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            Alignment.Center,
                        ) { Txt("All", size = 10, color = Colors.Text, weight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BrktHeatmapFooter(
    hint: String,
    isHeatmap: Boolean,
    barSource: String = "Binance FULL",
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Txt(hint, Modifier.weight(1f).padding(end = 8.dp), size = 10, color = Colors.Muted)
        if (isHeatmap) {
            Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
                Txt("Loss", size = 10, color = Colors.Muted)
                LegendDot(Colors.Red.copy(alpha = 0.85f))
                LegendDot(Color(0xFF171C25))
                LegendDot(Colors.Green.copy(alpha = 0.85f))
                Txt("Win", size = 10, color = Colors.Muted)
            }
        } else {
            Txt(barSource, size = 10, color = Colors.Muted)
        }
    }
}

@Composable
private fun LegendDot(color: Color) {
    Box(Modifier.size(8.dp).background(color, RoundedCornerShape(2.dp)))
}

internal const val RESULTS_FEW_TRADES = 20
internal const val RESULTS_MIN_RANGE_TRADES = 5

internal data class BrktWinVerdict(
    val badge: String,
    val detail: String,
    val fg: Color,
    val bg: Color,
)

private fun wholePercent(share: Double) = percent(share, 0, plus = false)

private fun namedLabel(name: String, value: String): AnnotatedString = buildAnnotatedString {
    append("$name ")
    withStyle(SpanStyle(Colors.Text)) { append(value) }
}

internal fun brktWinVerdictOf(won: Int, trades: Int, breakEven: Double): Pair<BrktWinRange, BrktWinVerdict> {
    val range = wilson95(won, trades)
    val beLabel = wholePercent(breakEven)
    val verdict = when {
        trades < RESULTS_FEW_TRADES -> BrktWinVerdict("Too few", "Need more trades", Colors.Muted, Colors.Raised)
        range.low >= breakEven -> BrktWinVerdict("Above $beLabel", "Confirmed above BE", Colors.Green, Colors.GreenBack)
        range.high < breakEven -> BrktWinVerdict("Below $beLabel", "Confirmed below BE", Colors.Red, Colors.RedBack)
        else -> BrktWinVerdict("Settling", "Still crosses $beLabel", Colors.Yellow, Colors.YellowBack)
    }
    return range to verdict
}

@Composable
internal fun BrktRateBar(
    count: Count,
    breakEven: Double,
    modifier: Modifier,
    mark: Boolean = false,
    range: BrktWinRange? = null,
    rangeColor: Color = Colors.Muted,
) {
    val rate = if (count.trades == 0) 0.0 else count.won.toDouble() / count.trades
    Box(
        modifier.drawBehind {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(Colors.Raised, cornerRadius = round)
            val color = if (rate >= breakEven) Colors.Green else Colors.Red
            val width = size.width * rate.toFloat()
            if (width > 0) drawRoundRect(color, size = Size(width, size.height), cornerRadius = round)
            if (range != null) {
                val loX = size.width * range.low.toFloat()
                val hiX = size.width * range.high.toFloat()
                val capW = 2.dp.toPx()
                val bandW = (hiX - loX).coerceAtLeast(capW * 1.5f)
                val bandTop = -3.dp.toPx()
                val bandH = size.height + 6.dp.toPx()
                drawRoundRect(
                    rangeColor.copy(alpha = 0.24f),
                    Offset(loX, bandTop),
                    Size(bandW, bandH),
                    CornerRadius(3.dp.toPx()),
                )
                drawRect(rangeColor, Offset(loX, bandTop), Size(capW, bandH))
                drawRect(rangeColor, Offset((loX + bandW - capW).coerceAtLeast(loX), bandTop), Size(capW, bandH))
            }
            if (mark) {
                val x = size.width * breakEven.toFloat()
                drawRect(Colors.Text, Offset(x, -5.dp.toPx()), Size(2.dp.toPx(), size.height + 10.dp.toPx()))
            }
        },
    )
}

/** Shared win-rate bar with 95% Wilson true range band, break-even tick, and optional backtest reference. */
@Composable
internal fun BrktWinRangeSection(
    won: Int,
    trades: Int,
    breakEven: Double,
    backtest: Double?,
    trailingLabel: String? = null,
) = Column {
    val (range, verdict) = brktWinVerdictOf(won, trades, breakEven)
    val showRange = trades >= RESULTS_MIN_RANGE_TRADES
    BrktRateBar(
        count = Count(won, trades),
        breakEven = breakEven,
        modifier = Modifier.fillMaxWidth().height(8.dp),
        mark = true,
        range = range.takeIf { showRange },
        rangeColor = verdict.fg,
    )
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Txt(
            buildAnnotatedString {
                append("True range (95%) ")
                withStyle(SpanStyle(verdict.fg, fontWeight = FontWeight.SemiBold)) {
                    append(if (showRange) "${wholePercent(range.low)} to ${wholePercent(range.high)}" else "not enough trades")
                }
            },
            size = 12,
            color = Colors.Muted,
        )
        Txt(verdict.detail, size = 11.5, color = verdict.fg, weight = FontWeight.Medium)
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) {
        Txt(namedLabel("Break-even", wholePercent(breakEven)), size = 12, color = Colors.Muted)
        if (backtest != null) {
            Txt(namedLabel("Backtest", wholePercent(backtest)), size = 12, color = Colors.Muted)
        } else if (trailingLabel != null) {
            Txt(trailingLabel, size = 12, color = Colors.Muted)
        }
    }
}

@Composable
internal fun BrktExpandButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(26.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(VizSurface2)
            .press("Expand visuals", onClick = onClick),
        Alignment.Center,
    ) {
        IconView(Icon.Expand, 13, Colors.Muted, 2.0)
    }
}

internal const val DEFAULT_CHART_HEIGHT_DP = 280f
internal const val MIN_CHART_HEIGHT_DP = 180f
internal const val MAX_CHART_HEIGHT_DP = 380f
private const val RESIZE_HOLD_MS = 250L
private const val RESIZE_DOUBLE_TAP_MS = 320L

private fun LayoutCoordinates?.safeRoot(pos: Offset): Offset =
    if (this != null && isAttached) localToRoot(pos) else pos

@Composable
internal fun BrktChartHeightBadge(
    visible: Boolean,
    heightDp: Float,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(120)) + scaleIn(tween(120), initialScale = 0.92f),
        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.94f),
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Colors.BlueBack)
                .border(1.dp, Colors.Blue.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp),
            Alignment.Center,
        ) {
            Txt("${heightDp.roundToInt()}dp", size = 10, color = Colors.Blue, weight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun BrktResizeGrabber(
    resizing: Boolean,
    modifier: Modifier = Modifier,
) {
    val barWidth by animateDpAsState(
        targetValue = if (resizing) 54.dp else 36.dp,
        animationSpec = tween(160, easing = BrktEase),
        label = "resizeGrabberWidth",
    )
    val barColor by animateColorAsState(
        targetValue = if (resizing) Colors.Blue else Colors.Line,
        animationSpec = tween(140),
        label = "resizeGrabberColor",
    )
    Box(
        modifier
            .width(barWidth)
            .height(3.5.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(barColor),
    )
}

/**
 * Preview readout panel matching Expanded's pull-up panel feel:
 * - Centered top grabber pill above the readout content.
 * - Hold ~250ms and drag vertically to resize the shared chart height 1:1 (blue highlight + haptic).
 * - Quick vertical drag passes straight through to outer LazyColumn scroll.
 * - Double-tap resets smoothly to [DEFAULT_CHART_HEIGHT_DP].
 * - Inner buttons (such as Clear filter X) consume their own clicks cleanly.
 */
@Composable
internal fun BrktResizableReadoutPanel(
    chartHeightDp: Float,
    resizing: Boolean,
    onResizingChange: (Boolean) -> Unit,
    onHeightPreview: (Float) -> Unit,
    onHeightCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val doubleTapSlopPx = with(density) { 24.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    val latestHeightDp by rememberUpdatedState(chartHeightDp)
    val latestOnResizing by rememberUpdatedState(onResizingChange)
    val latestOnPreview by rememberUpdatedState(onHeightPreview)
    val latestOnCommit by rememberUpdatedState(onHeightCommit)
    val coordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val panelBorder by animateColorAsState(
        targetValue = if (resizing) Colors.Blue.copy(alpha = 0.55f) else Colors.Line,
        animationSpec = tween(140),
        label = "previewResizeBorder",
    )

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Colors.Surface)
            .border(1.dp, panelBorder, RoundedCornerShape(10.dp))
            .onGloballyPositioned { coordsRef[0] = it }
            .pointerInput(Unit) {
                var lastTapMs = 0L
                var lastTapRoot = Offset.Zero
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    var lastPos = down.position
                    var releasedEarly = false
                    var movedBeforeHold = false
                    val waited = withTimeoutOrNull(RESIZE_HOLD_MS) {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            lastPos = ch.position
                            if (ch.isConsumed) {
                                movedBeforeHold = true
                                break
                            }
                            if (!ch.pressed) {
                                releasedEarly = true
                                break
                            }
                            if ((ch.position - down.position).getDistance() > touchSlop) {
                                movedBeforeHold = true
                                break
                            }
                        }
                        true
                    }
                    if (waited != null) {
                        if (releasedEarly && !movedBeforeHold) {
                            val downRoot = coordsRef[0].safeRoot(down.position)
                            if (down.uptimeMillis - lastTapMs <= RESIZE_DOUBLE_TAP_MS &&
                                (downRoot - lastTapRoot).getDistance() <= doubleTapSlopPx
                            ) {
                                latestOnPreview(DEFAULT_CHART_HEIGHT_DP)
                                latestOnCommit(DEFAULT_CHART_HEIGHT_DP)
                                lastTapMs = 0L
                            } else {
                                lastTapMs = down.uptimeMillis
                                lastTapRoot = downRoot
                            }
                        }
                        return@awaitEachGesture
                    }

                    lastTapMs = 0L
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    latestOnResizing(true)
                    val startRootY = coordsRef[0].safeRoot(lastPos).y
                    val startHeight = latestHeightDp
                    var currentHeight = startHeight
                    var didDrag = false
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) {
                                ch.consume()
                                break
                            }
                            val curRootY = coordsRef[0].safeRoot(ch.position).y
                            val dyPx = curRootY - startRootY
                            if (abs(dyPx) > 1f) {
                                didDrag = true
                                val nextDp = (startHeight + dyPx / density.density)
                                    .coerceIn(MIN_CHART_HEIGHT_DP, MAX_CHART_HEIGHT_DP)
                                currentHeight = nextDp
                                latestOnPreview(nextDp)
                            }
                            ch.consume()
                        }
                    } finally {
                        latestOnResizing(false)
                        if (didDrag) latestOnCommit(currentHeight)
                    }
                }
            }
            .padding(start = 8.dp, top = 5.dp, end = 8.dp, bottom = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(12.dp), Alignment.Center) {
            BrktResizeGrabber(resizing = resizing)
        }
        content()
    }
}

@Composable
internal fun BrktCloseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Colors.Surface)
            .press("Close expanded view", onClick = onClick),
        Alignment.Center,
    ) {
        IconView(Icon.Cross, 15, Colors.Text, 2.2)
    }
}

/**
 * Animated full-screen overlay for Curve, R Bars, and Heatmap shared across V5 and Brkt (Live and Backtest).
 * Preserves synced granularity, year, zoom, variant selector, shared chart height, and active selection,
 * and supports an inline pull-up trade history tray with single-tap toggle and hold-to-resize.
 */
@Composable
internal fun BrktExpandedVisualsOverlay(
    visible: Boolean,
    title: String,
    badgeText: String? = null,
    subtitleText: String? = null,
    subtitleColor: Color = Colors.Muted,
    statText: String? = null,
    isHeatmap: Boolean,
    onToggleHeatmap: (Boolean) -> Unit,
    isDayGranularity: Boolean,
    onToggleDay: (Boolean) -> Unit,
    onClose: () -> Unit,
    variantSelector: (@Composable () -> Unit)? = null,
    metaRow: (@Composable () -> Unit)? = null,
    yearChoices: List<Int?>? = null,
    selectedYear: Int? = null,
    onSelectYear: ((Int?) -> Unit)? = null,
    zoom: Float = 1.0f,
    onZoomChange: ((Float) -> Unit)? = null,
    selection: BrktVisualSelection?,
    emptyReadoutLabel: String,
    emptyReadoutTrailing: String,
    showClearFilter: Boolean = false,
    onClearFilter: (() -> Unit)? = null,
    footerHint: String,
    barSource: String = "Binance FULL",
    tradeTray: (@Composable () -> Unit)? = null,
    modeLabels: List<String>? = null,
    selectedModeIndex: Int = 0,
    onSelectMode: ((Int) -> Unit)? = null,
    showGranularity: Boolean = true,
    showReadout: Boolean = true,
    customReadout: (@Composable () -> Unit)? = null,
    showFooter: Boolean = true,
    useClearIcon: Boolean = false,
    chartHeightDp: Float = DEFAULT_CHART_HEIGHT_DP,
    onChartHeightChange: (Float) -> Unit = {},
    lazyTradeTray: (LazyListScope.() -> Unit)? = null,
    viewportContent: @Composable (Modifier) -> Unit,
) {
    BackHandler(enabled = visible, onBack = onClose)
    var historyOpen by rememberSaveable { mutableStateOf(true) }
    var liveHeightDp by remember {
        mutableFloatStateOf(chartHeightDp.coerceIn(MIN_CHART_HEIGHT_DP, MAX_CHART_HEIGHT_DP))
    }
    var resizingChart by remember { mutableStateOf(false) }
    var badgeHeightDp by remember { mutableFloatStateOf(liveHeightDp) }
    LaunchedEffect(chartHeightDp) {
        if (!resizingChart) {
            liveHeightDp = chartHeightDp.coerceIn(MIN_CHART_HEIGHT_DP, MAX_CHART_HEIGHT_DP)
        }
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        enter = fadeIn(tween(240, easing = BrktEase)) +
            slideInVertically(tween(240, easing = BrktEase)) { it / 18 } +
            scaleIn(tween(240, easing = BrktEase), initialScale = 0.97f),
        exit = fadeOut(tween(180)) +
            slideOutVertically(tween(180)) { it / 22 } +
            scaleOut(tween(180), targetScale = 0.98f),
    ) {
        val hasPullUpHistory = lazyTradeTray != null || tradeTray != null
        val density = LocalDensity.current
        val touchSlop = LocalViewConfiguration.current.touchSlop
        val haptic = LocalHapticFeedback.current

        Column(
            Modifier
                .fillMaxSize()
                .background(Colors.Black)
                .pointerInput(Unit) {},
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .lineBelow()
                    .padding(horizontal = 14.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).padding(end = 6.dp),
                    Arrangement.spacedBy(6.dp),
                    Alignment.CenterVertically,
                ) {
                    if (subtitleText != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Txt(title, size = if (modeLabels != null) 14.0 else 15.0, weight = FontWeight.Bold)
                            Txt(subtitleText, size = 10.5, color = subtitleColor, weight = FontWeight.SemiBold)
                        }
                    } else {
                        Txt(title, size = if (modeLabels != null) 14.5 else 15.0, weight = FontWeight.Bold)
                    }
                    if (badgeText != null) {
                        Box(
                            Modifier
                                .background(VizSurface2, RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            Alignment.Center,
                        ) {
                            Txt(badgeText, size = 10.5, color = Colors.Muted, weight = FontWeight.SemiBold)
                        }
                    }
                    if (statText != null) {
                        Txt(statText, size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                    }
                }
                Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    if (modeLabels != null && onSelectMode != null) {
                        BrktSegmentSwitch(
                            labels = modeLabels,
                            selectedIndex = selectedModeIndex,
                            trackColor = VizSurface2,
                            thumbColor = VizPill,
                            compact = true,
                            modifier = Modifier.width(164.dp),
                            onSelect = onSelectMode,
                        )
                    } else {
                        BrktSlidingSwitch(
                            firstLabel = "Bars",
                            secondLabel = "Heatmap",
                            selectedSecond = isHeatmap,
                            palette = BrktPanelPalette(surface = VizSurface2, control = VizPill, divider = Colors.Line),
                            compact = true,
                            tapAnywhereFlips = true,
                            modifier = Modifier.width(126.dp),
                            onSelectSecond = onToggleHeatmap,
                        )
                    }
                    BrktCloseButton(onClick = onClose)
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                variantSelector?.invoke()
                if (showGranularity) {
                    BrktSegmentSwitch(
                        labels = listOf("Month", "Day"),
                        selectedIndex = if (isDayGranularity) 1 else 0,
                        trackColor = VizSurface2,
                        thumbColor = VizPill,
                        compact = true,
                        modifier = Modifier.fillMaxWidth(),
                        onSelect = { onToggleDay(it == 1) },
                    )
                }
                metaRow?.invoke()
                val showYears = showGranularity && yearChoices != null && onSelectYear != null
                val showZoom = showGranularity && !isHeatmap && onZoomChange != null
                if (showYears || showZoom) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                        if (yearChoices != null && onSelectYear != null) {
                            BrktYearStrip(
                                choices = yearChoices,
                                selected = selectedYear,
                                onSelect = onSelectYear,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Txt("Left axis = R", Modifier.weight(1f), size = 10.5, color = Colors.Muted)
                        }
                        if (!isHeatmap && onZoomChange != null) {
                            BrktZoomControls(zoom = zoom, onZoomChange = onZoomChange)
                        }
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val infoChromeHeight = if (customReadout != null) 128.dp else 72.dp
                    val avail = (maxHeight - infoChromeHeight).coerceAtLeast(0.dp)
                    val maxHistory = (avail - 160.dp).coerceAtLeast(0.dp)
                    val minHistory = if (maxHistory >= 100.dp) 100.dp else maxHistory
                    val openHistoryHeight = (avail - liveHeightDp.dp).coerceIn(minHistory, maxHistory)
                    val showHistoryToggle = hasPullUpHistory && openHistoryHeight > 1.dp
                    val displayedChartDp = (avail - openHistoryHeight).value
                        .coerceIn(MIN_CHART_HEIGHT_DP, MAX_CHART_HEIGHT_DP)
                    val maxDragChartDp = maxOf(
                        MIN_CHART_HEIGHT_DP,
                        minOf(MAX_CHART_HEIGHT_DP, (avail - minHistory).value),
                    )
                    val minDragChartDp = MIN_CHART_HEIGHT_DP.coerceAtMost(maxDragChartDp)

                    val animatedHistoryHeight by animateDpAsState(
                        targetValue = if (showHistoryToggle && historyOpen) openHistoryHeight else 0.dp,
                        animationSpec = if (resizingChart) snap() else tween(260, easing = BrktEase),
                        label = "pullUpHistoryHeight",
                    )
                    val historyAlpha by animateFloatAsState(
                        targetValue = if (showHistoryToggle && historyOpen) 1f else 0f,
                        animationSpec = tween(200),
                        label = "pullUpHistoryAlpha",
                    )
                    val panelBorder by animateColorAsState(
                        targetValue = if (resizingChart) Colors.Blue.copy(alpha = 0.55f) else Colors.Line,
                        animationSpec = tween(140),
                        label = "expandedPanelBorder",
                    )
                    val chevronRot = animatedChevronRotation(!historyOpen)
                    val headerCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
                    var historyRowHeightPx by remember { mutableFloatStateOf(0f) }

                    val latestHistoryOpen by rememberUpdatedState(historyOpen)
                    val latestDisplayedChartDp by rememberUpdatedState(displayedChartDp)
                    val latestMinDragDp by rememberUpdatedState(minDragChartDp)
                    val latestMaxDragDp by rememberUpdatedState(maxDragChartDp)
                    val latestOnHeightCommit by rememberUpdatedState(onChartHeightChange)

                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            viewportContent(Modifier.fillMaxSize())
                            BrktChartHeightBadge(
                                visible = resizingChart,
                                heightDp = badgeHeightDp,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp),
                            )
                        }

                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Colors.Surface)
                                .border(1.dp, panelBorder, RoundedCornerShape(10.dp)),
                        ) {
                            // Unified pull-up handle + Info header:
                            // single tap on History row or quick vertical swipe toggles History immediately;
                            // hold ~250ms while History is open resizes the shared chart height 1:1.
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { headerCoordsRef[0] = it }
                                    .then(
                                        if (showHistoryToggle) {
                                            Modifier.pointerInput(showHistoryToggle) {
                                                val topTapPadPx = with(density) { 10.dp.toPx() }
                                                val swipeThreshPx = with(density) { 28.dp.toPx() }
                                                val flingPxPerSec = with(density) { 400.dp.toPx() }
                                                awaitEachGesture {
                                                    val down = awaitFirstDown(requireUnconsumed = true)
                                                    val startRootY = headerCoordsRef[0].safeRoot(down.position).y
                                                    var lastPos = down.position
                                                    var lastRootY = startRootY
                                                    var lastTimeMs = down.uptimeMillis
                                                    var prevSwipeRootY = startRootY
                                                    var prevSwipeTimeMs = down.uptimeMillis
                                                    var releasedEarly = false
                                                    var quickSwipe = false

                                                    val waited = withTimeoutOrNull(RESIZE_HOLD_MS) {
                                                        while (true) {
                                                            val ev = awaitPointerEvent(PointerEventPass.Main)
                                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                                            val curRootY = headerCoordsRef[0].safeRoot(ch.position).y
                                                            prevSwipeRootY = lastRootY
                                                            prevSwipeTimeMs = lastTimeMs
                                                            lastPos = ch.position
                                                            lastRootY = curRootY
                                                            lastTimeMs = ch.uptimeMillis
                                                            if (ch.isConsumed) {
                                                                return@withTimeoutOrNull false
                                                            }
                                                            if (!ch.pressed) {
                                                                releasedEarly = true
                                                                break
                                                            }
                                                            val dist = (ch.position - down.position).getDistance()
                                                            if (dist > touchSlop) {
                                                                quickSwipe = true
                                                                break
                                                            }
                                                        }
                                                        true
                                                    }

                                                    if (waited == false) return@awaitEachGesture

                                                    if (waited != null) {
                                                        if (releasedEarly && !quickSwipe) {
                                                            val tapZoneBottom = historyRowHeightPx + topTapPadPx
                                                            if (down.position.y <= tapZoneBottom) {
                                                                historyOpen = !latestHistoryOpen
                                                            }
                                                        } else if (quickSwipe) {
                                                            var prevRootY = lastRootY
                                                            var prevTimeMs = lastTimeMs
                                                            val initDt = (lastTimeMs - prevSwipeTimeMs).coerceAtLeast(1L)
                                                            val initDy = lastRootY - prevSwipeRootY
                                                            var velocityY = if (abs(initDy) > 0.5f) {
                                                                (initDy / initDt) * 1000f
                                                            } else {
                                                                0f
                                                            }
                                                            while (true) {
                                                                val ev = awaitPointerEvent(PointerEventPass.Main)
                                                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                                                val curRootY = headerCoordsRef[0].safeRoot(ch.position).y
                                                                val dtMs = (ch.uptimeMillis - prevTimeMs).coerceAtLeast(1L)
                                                                val dy = curRootY - prevRootY
                                                                if (abs(dy) > 0.5f) {
                                                                    velocityY = (dy / dtMs) * 1000f
                                                                }
                                                                prevRootY = curRootY
                                                                prevTimeMs = ch.uptimeMillis
                                                                ch.consume()
                                                                if (!ch.pressed) break
                                                            }
                                                            val totalDy = prevRootY - startRootY
                                                            historyOpen = when {
                                                                velocityY < -flingPxPerSec -> true
                                                                velocityY > flingPxPerSec -> false
                                                                totalDy < -swipeThreshPx -> true
                                                                totalDy > swipeThreshPx -> false
                                                                else -> latestHistoryOpen
                                                            }
                                                        }
                                                        return@awaitEachGesture
                                                    }

                                                    // Hold reached >= 250ms: resize only when History is open and viewport has room.
                                                    if (!latestHistoryOpen || latestMaxDragDp - latestMinDragDp < 1f) {
                                                        while (true) {
                                                            val ev = awaitPointerEvent(PointerEventPass.Main)
                                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                                            if (!ch.pressed) break
                                                        }
                                                        return@awaitEachGesture
                                                    }

                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    val holdStartRootY = headerCoordsRef[0].safeRoot(lastPos).y
                                                    val startHeight = latestDisplayedChartDp
                                                    badgeHeightDp = startHeight
                                                    resizingChart = true
                                                    var currentHeight = startHeight
                                                    var didDrag = false
                                                    try {
                                                        while (true) {
                                                            val ev = awaitPointerEvent(PointerEventPass.Main)
                                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                                            if (!ch.pressed) {
                                                                ch.consume()
                                                                break
                                                            }
                                                            val curRootY = headerCoordsRef[0].safeRoot(ch.position).y
                                                            val dyPx = curRootY - holdStartRootY
                                                            if (abs(dyPx) > 1f) {
                                                                didDrag = true
                                                                val nextDp = (startHeight + dyPx / density.density)
                                                                    .coerceIn(latestMinDragDp, latestMaxDragDp)
                                                                currentHeight = nextDp
                                                                badgeHeightDp = nextDp
                                                                liveHeightDp = nextDp
                                                            }
                                                            ch.consume()
                                                        }
                                                    } finally {
                                                        resizingChart = false
                                                        if (didDrag) latestOnHeightCommit(currentHeight)
                                                    }
                                                }
                                            }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(start = 8.dp, top = 5.dp, end = 8.dp, bottom = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (showHistoryToggle) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .onSizeChanged { historyRowHeightPx = it.height.toFloat() }
                                            .semantics {
                                                contentDescription =
                                                    if (historyOpen) "Collapse trade history" else "Expand trade history"
                                                role = Role.Button
                                                onClick {
                                                    historyOpen = !historyOpen
                                                    true
                                                }
                                            }
                                            .padding(vertical = 2.dp),
                                    ) {
                                        Txt(
                                            if (historyOpen) "History" else "Pull up for history",
                                            Modifier.align(Alignment.CenterStart),
                                            size = 10,
                                            color = Colors.Muted,
                                            weight = FontWeight.Medium,
                                        )
                                        BrktResizeGrabber(
                                            resizing = resizingChart,
                                            modifier = Modifier.align(Alignment.Center),
                                        )
                                        IconView(
                                            Icon.Down,
                                            11,
                                            Colors.Muted,
                                            2.0,
                                            Modifier
                                                .align(Alignment.CenterEnd)
                                                .graphicsLayer { rotationZ = chevronRot },
                                        )
                                    }
                                }
                                if (customReadout != null) {
                                    customReadout()
                                } else if (showReadout) {
                                    BrktReadoutBar(
                                        selection = selection,
                                        emptyLabel = emptyReadoutLabel,
                                        emptyTrailing = emptyReadoutTrailing,
                                        showClear = showClearFilter,
                                        onClear = onClearFilter,
                                        useClearIcon = useClearIcon,
                                    )
                                }
                            }
                            if (hasPullUpHistory && animatedHistoryHeight > 1.dp) {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
                                if (lazyTradeTray != null) {
                                    LazyColumn(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(animatedHistoryHeight)
                                            .alpha(historyAlpha),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        content = lazyTradeTray,
                                    )
                                } else if (tradeTray != null) {
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(animatedHistoryHeight)
                                            .alpha(historyAlpha)
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        tradeTray()
                                    }
                                }
                            }
                        }
                    }
                }
                if (showFooter) {
                    BrktHeatmapFooter(
                        hint = footerHint,
                        isHeatmap = isHeatmap,
                        barSource = barSource,
                    )
                }
            }
        }
    }
}
