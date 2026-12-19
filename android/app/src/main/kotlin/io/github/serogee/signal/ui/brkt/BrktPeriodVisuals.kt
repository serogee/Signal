package io.github.serogee.signal.ui.brkt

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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BrktCalendarWeekRow
import io.github.serogee.signal.data.BrktDayBucket
import io.github.serogee.signal.data.BrktMonthBucket
import io.github.serogee.signal.data.BrktMonthCalendarBlock
import io.github.serogee.signal.data.BrktQuarterRow
import io.github.serogee.signal.data.BrktYearQuarterBlock
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs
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

/** Selected tile, bar, week total, or quarter total shared by Live (filtering) and Backtest (readout). */
internal sealed interface BrktVisualSelection {
    val key: String
    val label: String
    val r: Double
    val won: Int
    val lost: Int
    val trades: Int get() = won + lost

    fun matches(date: LocalDate): Boolean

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
}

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

/**
 * Vertical Year-Month heatmap grouped in Quarterly rows (Jan Feb Mar | Q1 .. Oct Nov Dec | Q4)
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
                            color = if (block.r < 0) Colors.Red else Colors.Green,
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
    val scroll = rememberScrollState()
    Column(modifier.clip(RoundedCornerShape(7.dp)).background(VizViewport)) {
        // Fixed non-bleeding header strictly ABOVE the scrollable calendar container.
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
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .verticalScroll(scroll)
                .padding(start = 7.dp, top = 4.dp, end = 7.dp, bottom = 8.dp),
        ) {
            blocks.forEachIndexed { idx, block ->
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
                        color = if (block.r < 0) Colors.Red else Colors.Green,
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

/**
 * Dense horizontally scrollable and zoomable R bar histogram with a pinned left R Y-axis.
 * Auto-scrolls to the newest bars on dataset change and supports both tap-to-select and pinch zoom.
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
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val scroll = rememberScrollState()

    val maxPos = max(1.0, bars.maxOfOrNull { it.r } ?: 1.0)
    val maxNeg = min(-0.5, bars.minOfOrNull { it.r } ?: -0.5)
    val range = (maxPos - maxNeg).coerceAtLeast(1.0)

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

    LaunchedEffect(bars.lastOrNull()?.key, bars.size, isMonthGranularity) {
        scroll.scrollTo(scroll.maxValue)
    }

    Row(modifier.clip(RoundedCornerShape(7.dp)).background(VizViewport)) {
        // Sticky left R Y-axis pinned outside the horizontal scroll container.
        Canvas(Modifier.width(38.dp).fillMaxHeight().background(VizViewport)) {
            val padTop = 16.dp.toPx()
            val padBot = 22.dp.toPx()
            val plotH = (size.height - padTop - padBot).coerceAtLeast(1f)
            val zeroY = padTop + (maxPos / range).toFloat() * plotH
            val digits = if (isMonthGranularity) 0 else 1
            val ticks = listOf(
                formatSignedR(maxPos, digits) to padTop,
                "0R" to zeroY,
                formatSignedR(maxNeg, digits) to (padTop + plotH),
            )
            val rightEdge = size.width - 5.dp.toPx()
            for ((text, y) in ticks) {
                val layout = measurer.measure(text, textStyle(9.5, Colors.Muted, FontWeight.Normal))
                drawText(
                    layout,
                    topLeft = Offset(
                        (rightEdge - layout.size.width).coerceAtLeast(1f),
                        (y - layout.size.height / 2f).coerceIn(0f, size.height - layout.size.height),
                    ),
                )
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(Colors.Line))
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .clipToBounds()
                .semantics { contentDescription = "R bars chart" }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                val gestureZoom = event.calculateZoom()
                                if (abs(gestureZoom - 1f) > 0.005f) {
                                    currentOnZoom((currentZoom * gestureZoom).coerceIn(0.5f, 3.0f))
                                }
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
                val padTop = 16.dp.toPx()
                val padBot = 22.dp.toPx()
                val plotH = (size.height - padTop - padBot).coerceAtLeast(1f)
                val zeroY = padTop + (maxPos / range).toFloat() * plotH
                val leftPx = leftPadDp.dp.toPx()
                val stepPx = stepDp.dp.toPx()
                val barWPx = barWDp.dp.toPx()
                val radius = CornerRadius(if (barWDp >= 10f) 2.dp.toPx() else 1.dp.toPx())
                val dashes = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                val edgePad = 2.dp.toPx()
                val xAxisTop = size.height - 17.dp.toPx()
                drawLine(VizZeroDash, Offset(0f, zeroY), Offset(size.width, zeroY), 1.dp.toPx(), pathEffect = dashes)

                bars.forEachIndexed { idx, bar ->
                    val x = leftPx + idx * stepPx
                    val h = if (abs(bar.r) < 1e-6) 0f else max(2.dp.toPx(), (abs(bar.r) / range).toFloat() * plotH)
                    val y = if (bar.r >= 0) zeroY - h else zeroY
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
                    if (h > 0f) {
                        drawRoundRect(
                            color = (if (bar.r >= 0) Colors.Green else Colors.Red).copy(alpha = alpha),
                            topLeft = Offset(x, y),
                            size = Size(barWPx, h),
                            cornerRadius = radius,
                        )
                    }
                    if (showBarValues && abs(bar.r) >= 0.05) {
                        val txt = formatCellR(bar.r, decimal = !isMonthGranularity)
                        val layout = measurer.measure(txt, textStyle(8.5, Colors.Text, FontWeight.SemiBold))
                        val maxTx = (size.width - layout.size.width - edgePad).coerceAtLeast(edgePad)
                        val tx = (x + (barWPx - layout.size.width) / 2f).coerceIn(edgePad, maxTx)
                        val ty = if (bar.r >= 0) {
                            (y - layout.size.height - 2.dp.toPx()).coerceAtLeast(1.dp.toPx())
                        } else {
                            (y + h + 2.dp.toPx()).coerceAtMost((xAxisTop - layout.size.height).coerceAtLeast(zeroY))
                        }
                        drawText(layout, topLeft = Offset(tx, ty))
                    }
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
                                size.height - layout.size.height - 4.dp.toPx(),
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BrktZoomControls(
    zoom: Float,
    onZoomChange: (Float) -> Unit,
) {
    val canOut = zoom > BRKT_ZOOM_STEPS.first() + 0.01f
    val canIn = zoom < BRKT_ZOOM_STEPS.last() - 0.01f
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
                    val prev = BRKT_ZOOM_STEPS.lastOrNull { it < zoom - 0.01f } ?: BRKT_ZOOM_STEPS.first()
                    onZoomChange(prev)
                },
            Alignment.Center,
        ) { Txt("-", size = 13, color = if (canOut) Colors.Text else Colors.Muted.copy(alpha = 0.35f), weight = FontWeight.SemiBold) }
        Box(
            Modifier
                .width(34.dp)
                .height(22.dp)
                .press("Reset zoom") { onZoomChange(1.0f) },
            Alignment.Center,
        ) { Txt("${(zoom * 100f).roundToInt()}%", size = 10, color = Colors.Muted, weight = FontWeight.SemiBold) }
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(5.dp))
                .press("Zoom in", enabled = canIn) {
                    val next = BRKT_ZOOM_STEPS.firstOrNull { it > zoom + 0.01f } ?: BRKT_ZOOM_STEPS.last()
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
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(VizSurface2, RoundedCornerShape(7.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        if (selection == null) {
            Txt(emptyLabel, size = 11, color = Colors.Muted)
            Txt(emptyTrailing, size = 11, color = Colors.Muted)
        } else {
            Txt(selection.label, size = 11, color = Colors.Muted)
            Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                val hasTrades = selection.trades > 0
                val valText = if (!hasTrades) "No close" else formatSignedR(selection.r, 2)
                val valColor = if (!hasTrades) Colors.Muted else if (selection.r < 0) Colors.Red else Colors.Green
                Txt(valText, size = 11, color = valColor, weight = FontWeight.SemiBold)
                if (hasTrades) {
                    Txt("(${selection.won}W ${selection.lost}L)", size = 11, color = Colors.Muted)
                }
                if (showClear && onClear != null) {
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

@Composable
internal fun BrktHeatmapFooter(
    hint: String,
    isHeatmap: Boolean,
    barSource: String = "Binance FULL",
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Txt(hint, size = 10, color = Colors.Muted)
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
