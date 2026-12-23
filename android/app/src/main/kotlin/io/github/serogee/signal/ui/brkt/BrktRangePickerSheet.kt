package io.github.serogee.signal.ui.brkt

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import io.github.serogee.signal.data.BRKT_BACKTEST_END
import io.github.serogee.signal.data.BRKT_BACKTEST_START
import io.github.serogee.signal.data.BrktBacktestStats
import io.github.serogee.signal.data.sliceBrktBacktest
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

private val PICKER_HANDLE = Color(0xFF4A505C)
private val PICKER_CARD = Color(0xFF141822)
private val PICKER_BORDER = Color(0xFF242B38)
private val PICKER_POPUP = Color(0xFF131720)
private val PICKER_POPUP_BORDER = Color(0xFF2C3547)
private val PICKER_WEEKDAYS = listOf("S", "M", "T", "W", "T", "F", "S")

internal enum class BrktRangePreset(val chipLabel: String) {
    All("All"),
    YTD("YTD"),
    OneYear("1y"),
    TwoYears("2y"),
    ThreeYears("3y"),
    Custom("Range"),
}

/** Selected UTC date range for Brkt Backtest Results with Today lock and Month / Exact day mode memory. */
internal data class BrktBacktestRange(
    val preset: BrktRangePreset = BrktRangePreset.All,
    val fromDate: LocalDate = BRKT_BACKTEST_START,
    val toDate: LocalDate = BRKT_BACKTEST_END,
    val toToday: Boolean = true,
    val exactDay: Boolean = false,
) {
    fun effectiveFrom(latestDate: LocalDate): LocalDate {
        val raw = when (preset) {
            BrktRangePreset.All -> BRKT_BACKTEST_START
            BrktRangePreset.YTD -> LocalDate.of(latestDate.year, 1, 1)
            BrktRangePreset.OneYear -> latestDate.minusYears(1).plusDays(1)
            BrktRangePreset.TwoYears -> latestDate.minusYears(2).plusDays(1)
            BrktRangePreset.ThreeYears -> latestDate.minusYears(3).plusDays(1)
            BrktRangePreset.Custom -> fromDate
        }
        return when {
            raw.isBefore(BRKT_BACKTEST_START) -> BRKT_BACKTEST_START
            raw.isAfter(latestDate) -> latestDate
            else -> raw
        }
    }

    fun effectiveTo(latestDate: LocalDate): LocalDate = when {
        preset != BrktRangePreset.Custom || toToday -> latestDate
        toDate.isAfter(latestDate) -> latestDate
        toDate.isBefore(BRKT_BACKTEST_START) -> BRKT_BACKTEST_START
        else -> toDate
    }

    fun isRangeChipActive(): Boolean = preset != BrktRangePreset.All && preset != BrktRangePreset.YTD

    fun rangeChipLabel(latestDate: LocalDate): String = when (preset) {
        BrktRangePreset.All, BrktRangePreset.YTD -> "Range"
        BrktRangePreset.OneYear -> "1y"
        BrktRangePreset.TwoYears -> "2y"
        BrktRangePreset.ThreeYears -> "3y"
        BrktRangePreset.Custom -> {
            val from = effectiveFrom(latestDate)
            val to = effectiveTo(latestDate)
            val sameMonth = YearMonth.from(from) == YearMonth.from(to)
            when {
                !toToday && sameMonth && exactDay ->
                    if (from == to) {
                        formatRangeEndpoint(from, exactDay = true)
                    } else {
                        "${monthShort(from.monthValue)} ${from.dayOfMonth} to ${to.dayOfMonth}, ${from.year}"
                    }
                !toToday && sameMonth -> formatRangeEndpoint(from, exactDay = false)
                else -> {
                    val fromTxt = formatRangeEndpoint(from, exactDay = false)
                    val toTxt = if (toToday) "Today" else formatRangeEndpoint(to, exactDay = false)
                    "$fromTxt to $toTxt"
                }
            }
        }
    }

    fun metaDescription(latestDate: LocalDate): String {
        val from = effectiveFrom(latestDate)
        val to = effectiveTo(latestDate)
        return when (preset) {
            BrktRangePreset.All -> when {
                latestDate == BRKT_BACKTEST_END -> "${BRKT_BACKTEST_START.year} to ${BRKT_BACKTEST_END.year}"
                latestDate.year == BRKT_BACKTEST_END.year ->
                    "${BRKT_BACKTEST_START.year} to ${monthShort(latestDate.monthValue)} ${latestDate.dayOfMonth}"
                else ->
                    "${BRKT_BACKTEST_START.year} to ${monthShort(latestDate.monthValue)} ${latestDate.dayOfMonth}, ${latestDate.year}"
            }
            BrktRangePreset.YTD -> "Jan 1, ${latestDate.year} to Today"
            else -> {
                val fromTxt = formatRangeEndpoint(from, exactDay = exactDay)
                val toTxt = if (preset != BrktRangePreset.Custom || toToday) {
                    "Today"
                } else {
                    formatRangeEndpoint(to, exactDay = exactDay)
                }
                "$fromTxt to $toTxt"
            }
        }
    }
}

internal fun formatRangeEndpoint(date: LocalDate, exactDay: Boolean): String =
    if (exactDay) {
        "${monthShort(date.monthValue)} ${date.dayOfMonth}, ${date.year}"
    } else {
        "${monthShort(date.monthValue)} ${date.year}"
    }

private enum class EndpointFocus { From, To }
private enum class PickerPopup { None, Year, Month }

/**
 * Hybrid Backtest Date Range Picker bottom sheet:
 * explicit [ Month | Exact day ] toggle, quick presets (All / YTD / 1y / 2y / 3y), From (Start) / To (Today)
 * boxes, scalable floating Popup Year & Month overlays with zero layout shift, live trade count & R preview.
 */
@Composable
internal fun BrktRangePickerSheet(
    visible: Boolean,
    initialRange: BrktBacktestRange,
    fullStats: BrktBacktestStats,
    latestDate: LocalDate,
    onApply: (BrktBacktestRange) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)

    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(150)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .press("Close range picker", onClick = onDismiss),
        )
    }

    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        enter = slideInVertically(tween(240, easing = BrktEase)) { it / 2 } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(180, easing = BrktEase)) { it / 2 } + fadeOut(tween(140)),
    ) {
        Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
            BrktRangePickerCard(
                initialRange = initialRange,
                fullStats = fullStats,
                latestDate = latestDate,
                onApply = onApply,
            )
        }
    }
}

@Composable
private fun BrktRangePickerCard(
    initialRange: BrktBacktestRange,
    fullStats: BrktBacktestStats,
    latestDate: LocalDate,
    onApply: (BrktBacktestRange) -> Unit,
) {
    var draft by remember(initialRange, latestDate) { mutableStateOf(initialRange) }
    var focus by remember(initialRange) { mutableStateOf(EndpointFocus.From) }
    var popup by remember { mutableStateOf(PickerPopup.None) }
    var viewYear by remember(initialRange, latestDate) {
        val anchor = initialRange.effectiveTo(latestDate)
        mutableIntStateOf(anchor.year)
    }
    var viewMonth by remember(initialRange, latestDate) {
        val anchor = initialRange.effectiveTo(latestDate)
        mutableIntStateOf(anchor.monthValue)
    }

    LaunchedEffect(draft.exactDay) { popup = PickerPopup.None }

    val minYear = BRKT_BACKTEST_START.year
    val maxYear = latestDate.year
    val descYears = remember(minYear, maxYear) { (minYear..maxYear).reversed().toList() }

    val effFrom = draft.effectiveFrom(latestDate)
    val effTo = draft.effectiveTo(latestDate)
    val previewStats = remember(fullStats, effFrom, effTo) {
        sliceBrktBacktest(fullStats, effFrom, effTo)
    }

    fun applyEndpoint(pickedFrom: LocalDate?, pickedTo: LocalDate?, keepToday: Boolean = false) {
        val nextFrom = pickedFrom ?: effFrom
        val nextTo = if (keepToday) latestDate else (pickedTo ?: effTo)
        val (lo, hi, resolvedToday) = if (nextFrom.isAfter(nextTo)) {
            if (!draft.exactDay) {
                val monthStart = YearMonth.from(nextTo).atDay(1)
                val monthEnd = YearMonth.from(nextFrom).atEndOfMonth()
                val clampedLo = if (monthStart.isBefore(BRKT_BACKTEST_START)) BRKT_BACKTEST_START else monthStart
                val clampedHi = if (monthEnd.isAfter(latestDate)) latestDate else monthEnd
                Triple(clampedLo, clampedHi, false)
            } else {
                Triple(nextTo, nextFrom, false)
            }
        } else {
            Triple(nextFrom, nextTo, keepToday)
        }
        draft = draft.copy(
            preset = BrktRangePreset.Custom,
            fromDate = lo,
            toDate = hi,
            toToday = resolvedToday,
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .background(Colors.Sheet)
            .pointerInput(Unit) {}
            .semantics { paneTitle = "Backtest range picker" }
            .padding(start = 14.dp, end = 14.dp, bottom = 16.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(20.dp), Alignment.Center) {
            Box(Modifier.size(36.dp, 4.dp).background(PICKER_HANDLE, RoundedCornerShape(2.dp)))
        }

        // Header: Title + Explicit [ Month | Exact day ] segmented toggle.
        Row(
            Modifier.fillMaxWidth().padding(bottom = 10.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Txt("Backtest range", size = 14, weight = FontWeight.Bold)
            BrktSegmentSwitch(
                labels = listOf("Month", "Exact day"),
                selectedIndex = if (draft.exactDay) 1 else 0,
                trackColor = VizSurface2,
                thumbColor = VizPill,
                compact = true,
                modifier = Modifier.width(156.dp),
                onSelect = { idx ->
                    val nextExact = idx == 1
                    draft = draft.copy(exactDay = nextExact)
                    if (nextExact) {
                        val anchor = if (focus == EndpointFocus.From) effFrom else effTo
                        viewYear = anchor.year.coerceIn(minYear, maxYear)
                        viewMonth = anchor.monthValue
                    }
                },
            )
        }

        // Quick preset chips: All | YTD | 1y | 2y | 3y.
        val presets = listOf(
            BrktRangePreset.All,
            BrktRangePreset.YTD,
            BrktRangePreset.OneYear,
            BrktRangePreset.TwoYears,
            BrktRangePreset.ThreeYears,
        )
        Row(
            Modifier.fillMaxWidth().padding(bottom = 9.dp),
            Arrangement.spacedBy(5.dp),
        ) {
            for (p in presets) {
                val on = draft.preset == p
                Box(
                    Modifier
                        .weight(1f)
                        .height(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (on) VizPill else PICKER_CARD)
                        .border(1.dp, if (on) Color(0xFF3C465C) else PICKER_BORDER, RoundedCornerShape(7.dp))
                        .semantics { selected = on }
                        .press("Preset ${p.chipLabel}") {
                            popup = PickerPopup.None
                            val next = draft.copy(preset = p, toToday = true)
                            draft = next.copy(
                                fromDate = next.effectiveFrom(latestDate),
                                toDate = latestDate,
                            )
                            viewYear = latestDate.year
                            viewMonth = if (p == BrktRangePreset.YTD) 1 else latestDate.monthValue
                        },
                    Alignment.Center,
                ) {
                    Txt(
                        p.chipLabel,
                        size = 11,
                        color = if (on) Colors.Text else Colors.Muted,
                        weight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // From (Start shortcut) and To (Today lock) boxes.
        Row(
            Modifier.fillMaxWidth().padding(bottom = 10.dp),
            Arrangement.spacedBy(7.dp),
        ) {
            val fromFocused = focus == EndpointFocus.From
            val atStart = effFrom == BRKT_BACKTEST_START
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (fromFocused) Colors.Green.copy(alpha = 0.06f) else PICKER_CARD)
                    .border(
                        1.5.dp,
                        if (fromFocused) Colors.Green else PICKER_BORDER,
                        RoundedCornerShape(9.dp),
                    )
                    .press("Edit From date") {
                        focus = EndpointFocus.From
                        popup = PickerPopup.None
                        viewYear = effFrom.year.coerceIn(minYear, maxYear)
                        viewMonth = effFrom.monthValue
                    }
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Txt("From", size = 10, color = Colors.Muted)
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (atStart) Colors.GreenBack else VizPill)
                            .press("Set Start date") {
                                popup = PickerPopup.None
                                applyEndpoint(
                                    pickedFrom = BRKT_BACKTEST_START,
                                    pickedTo = effTo,
                                    keepToday = draft.toToday,
                                )
                                viewYear = minYear
                                viewMonth = 1
                            }
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                        Alignment.Center,
                    ) {
                        Txt(
                            "Start",
                            size = 9.5,
                            color = if (atStart) Colors.Green else Colors.Muted,
                            weight = FontWeight.SemiBold,
                        )
                    }
                }
                Txt(
                    formatRangeEndpoint(effFrom, exactDay = draft.exactDay),
                    size = 12.5,
                    color = Colors.Text,
                    weight = FontWeight.SemiBold,
                )
            }

            val toFocused = focus == EndpointFocus.To
            val isToday = draft.preset != BrktRangePreset.Custom || draft.toToday
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (toFocused) Colors.Green.copy(alpha = 0.06f) else PICKER_CARD)
                    .border(
                        1.5.dp,
                        if (toFocused) Colors.Green else PICKER_BORDER,
                        RoundedCornerShape(9.dp),
                    )
                    .press("Edit To date") {
                        focus = EndpointFocus.To
                        popup = PickerPopup.None
                        viewYear = effTo.year.coerceIn(minYear, maxYear)
                        viewMonth = effTo.monthValue
                    }
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Txt("To", size = 10, color = Colors.Muted)
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isToday) Colors.GreenBack else VizPill)
                            .press("Lock To Today") {
                                popup = PickerPopup.None
                                if (effFrom == BRKT_BACKTEST_START) {
                                    draft = draft.copy(
                                        preset = BrktRangePreset.All,
                                        fromDate = BRKT_BACKTEST_START,
                                        toDate = latestDate,
                                        toToday = true,
                                    )
                                } else {
                                    applyEndpoint(pickedFrom = effFrom, pickedTo = latestDate, keepToday = true)
                                }
                                viewYear = maxYear
                                viewMonth = latestDate.monthValue
                            }
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                        Alignment.Center,
                    ) {
                        Txt(
                            "Today",
                            size = 9.5,
                            color = if (isToday) Colors.Green else Colors.Muted,
                            weight = FontWeight.SemiBold,
                        )
                    }
                }
                Txt(
                    if (isToday) "Today" else formatRangeEndpoint(effTo, exactDay = draft.exactDay),
                    size = 12.5,
                    color = if (isToday) Colors.Green else Colors.Text,
                    weight = FontWeight.SemiBold,
                )
            }
        }

        // Navigation header with floating Popup Year & Month selectors (zero layout shift).
        val currentYm = YearMonth.of(viewYear, viewMonth)
        val minYm = YearMonth.from(BRKT_BACKTEST_START)
        val maxYm = YearMonth.from(latestDate)
        val canStepPrev = if (draft.exactDay) currentYm.isAfter(minYm) else viewYear > minYear
        val canStepNext = if (draft.exactDay) currentYm.isBefore(maxYm) else viewYear < maxYear

        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            StepChevronButton(
                icon = Icon.Back,
                label = if (draft.exactDay) "Previous month" else "Previous year",
                enabled = canStepPrev,
            ) {
                popup = PickerPopup.None
                if (draft.exactDay) {
                    val prev = currentYm.minusMonths(1)
                    viewYear = prev.year
                    viewMonth = prev.monthValue
                } else {
                    viewYear = (viewYear - 1).coerceAtLeast(minYear)
                }
            }

            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                if (draft.exactDay) {
                    Box {
                        SelectorPill(
                            label = monthShort(viewMonth),
                            open = popup == PickerPopup.Month,
                            description = "Select month",
                        ) {
                            popup = if (popup == PickerPopup.Month) PickerPopup.None else PickerPopup.Month
                        }
                        if (popup == PickerPopup.Month) {
                            FloatingMonthOverlay(
                                selectedMonth = viewMonth,
                                viewYear = viewYear,
                                latestDate = latestDate,
                                onPick = { m ->
                                    viewMonth = m
                                    popup = PickerPopup.None
                                },
                                onDismiss = { popup = PickerPopup.None },
                            )
                        }
                    }
                }
                Box {
                    SelectorPill(
                        label = "$viewYear",
                        open = popup == PickerPopup.Year,
                        description = "Select year",
                    ) {
                        popup = if (popup == PickerPopup.Year) PickerPopup.None else PickerPopup.Year
                    }
                    if (popup == PickerPopup.Year) {
                        FloatingYearOverlay(
                            years = descYears,
                            selectedYear = viewYear,
                            onPick = { yr ->
                                viewYear = yr
                                if (yr == maxYear && viewMonth > latestDate.monthValue) {
                                    viewMonth = latestDate.monthValue
                                }
                                popup = PickerPopup.None
                            },
                            onDismiss = { popup = PickerPopup.None },
                        )
                    }
                }
            }

            StepChevronButton(
                icon = Icon.Next,
                label = if (draft.exactDay) "Next month" else "Next year",
                enabled = canStepNext,
            ) {
                popup = PickerPopup.None
                if (draft.exactDay) {
                    val next = currentYm.plusMonths(1)
                    viewYear = next.year
                    viewMonth = next.monthValue
                } else {
                    viewYear = (viewYear + 1).coerceAtMost(maxYear)
                }
            }
        }

        // Body: 4x3 Fast Month Grid OR Sunday-start Calendar Grid.
        if (!draft.exactDay) {
            val fromYm = YearMonth.from(effFrom)
            val toYm = YearMonth.from(effTo)
            Column(
                Modifier.fillMaxWidth().padding(bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                for (rowIdx in 0..2) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
                        for (colIdx in 0..3) {
                            val monthNum = rowIdx * 4 + colIdx + 1
                            val ym = YearMonth.of(viewYear, monthNum)
                            val disabled = ym.isBefore(minYm) || ym.isAfter(maxYm)
                            val isEdge = !disabled && (ym == fromYm || ym == toYm)
                            val inRange = !disabled && ym.isAfter(fromYm) && ym.isBefore(toYm)
                            val bg = when {
                                isEdge -> Colors.Green
                                inRange -> Colors.Green.copy(alpha = 0.16f)
                                else -> PICKER_CARD
                            }
                            val border = when {
                                isEdge -> Colors.Green
                                inRange -> Colors.Green.copy(alpha = 0.28f)
                                else -> PICKER_BORDER
                            }
                            val fg = when {
                                disabled -> Colors.Muted.copy(alpha = 0.35f)
                                isEdge -> Colors.OnGreen
                                inRange -> Color(0xFFBBF7D0)
                                else -> Colors.Text
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(bg)
                                    .border(1.dp, border, RoundedCornerShape(7.dp))
                                    .press(
                                        "${monthShort(monthNum)} $viewYear",
                                        enabled = !disabled,
                                    ) {
                                        popup = PickerPopup.None
                                        if (focus == EndpointFocus.From) {
                                            applyEndpoint(
                                                pickedFrom = ym.atDay(1),
                                                pickedTo = effTo,
                                                keepToday = draft.toToday,
                                            )
                                            focus = EndpointFocus.To
                                        } else {
                                            val endOfMonth = ym.atEndOfMonth()
                                            val clamped = if (endOfMonth.isAfter(latestDate)) latestDate else endOfMonth
                                            applyEndpoint(pickedFrom = effFrom, pickedTo = clamped, keepToday = false)
                                        }
                                    },
                                Alignment.Center,
                            ) {
                                Txt(
                                    monthShort(monthNum),
                                    size = 11.5,
                                    color = fg,
                                    weight = if (isEdge) FontWeight.Bold else FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Sunday-start weekday header + exact day grid.
            Row(
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                Arrangement.spacedBy(2.dp),
            ) {
                for (w in PICKER_WEEKDAYS) {
                    Txt(
                        w,
                        Modifier.weight(1f),
                        size = 9.5,
                        color = Colors.Muted,
                        weight = FontWeight.SemiBold,
                        align = TextAlign.Center,
                    )
                }
            }
            val firstDay = currentYm.atDay(1)
            val leadBlanks = firstDay.dayOfWeek.value % 7 // Sunday = 0 .. Saturday = 6
            val daysInMonth = currentYm.lengthOfMonth()
            val totalSlots = ((leadBlanks + daysInMonth + 6) / 7) * 7
            Column(
                Modifier.fillMaxWidth().padding(bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (rowStart in 0 until totalSlots step 7) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
                        for (col in 0..6) {
                            val dayNum = rowStart + col - leadBlanks + 1
                            if (dayNum !in 1..daysInMonth) {
                                Spacer(Modifier.weight(1f).height(28.dp))
                            } else {
                                val date = currentYm.atDay(dayNum)
                                val disabled = date.isBefore(BRKT_BACKTEST_START) || date.isAfter(latestDate)
                                val isEdge = !disabled && (date == effFrom || date == effTo)
                                val inRange = !disabled && date.isAfter(effFrom) && date.isBefore(effTo)
                                val bg = when {
                                    isEdge -> Colors.Green
                                    inRange -> Colors.Green.copy(alpha = 0.16f)
                                    else -> Color.Transparent
                                }
                                val fg = when {
                                    disabled -> Colors.Muted.copy(alpha = 0.35f)
                                    isEdge -> Colors.OnGreen
                                    inRange -> Color(0xFFBBF7D0)
                                    else -> Colors.Text
                                }
                                val shape = RoundedCornerShape(if (inRange) 2.dp else 6.dp)
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(28.dp)
                                        .clip(shape)
                                        .background(bg)
                                        .press(date.toString(), enabled = !disabled) {
                                            popup = PickerPopup.None
                                            if (focus == EndpointFocus.From) {
                                                applyEndpoint(
                                                    pickedFrom = date,
                                                    pickedTo = effTo,
                                                    keepToday = draft.toToday,
                                                )
                                                focus = EndpointFocus.To
                                            } else {
                                                applyEndpoint(pickedFrom = effFrom, pickedTo = date, keepToday = false)
                                            }
                                        },
                                    Alignment.Center,
                                ) {
                                    Txt(
                                        "$dayNum",
                                        size = 11,
                                        color = fg,
                                        weight = if (isEdge) FontWeight.Bold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Footer: Reset (All) | Live R + trade count preview | Apply.
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, PICKER_BORDER, RoundedCornerShape(8.dp))
                    .press("Reset range") {
                        popup = PickerPopup.None
                        draft = BrktBacktestRange(
                            preset = BrktRangePreset.All,
                            fromDate = BRKT_BACKTEST_START,
                            toDate = latestDate,
                            toToday = true,
                            exactDay = draft.exactDay,
                        )
                        viewYear = maxYear
                        viewMonth = latestDate.monthValue
                    }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                Alignment.Center,
            ) {
                Txt("Reset (All)", size = 11.5, color = Colors.Muted, weight = FontWeight.SemiBold)
            }

            val previewColor = if (previewStats.totalR < 0) Colors.Red else Colors.Green
            val tradeCountFmt = String.format(Locale.US, "%,d", previewStats.trades)
            Txt(
                buildAnnotatedString {
                    withStyle(SpanStyle(previewColor, fontWeight = FontWeight.Bold)) {
                        append("${signed(previewStats.totalR, 1)}R")
                    }
                    append(" ($tradeCountFmt trades)")
                },
                size = 11,
                color = Colors.Muted,
            )

            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Colors.Text)
                    .press("Apply range") {
                        popup = PickerPopup.None
                        onApply(draft)
                    }
                    .padding(horizontal = 15.dp, vertical = 7.dp),
                Alignment.Center,
            ) {
                Txt("Apply", size = 12, color = Colors.Black, weight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun StepChevronButton(
    icon: Icon,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(PICKER_CARD)
            .border(1.dp, PICKER_BORDER, RoundedCornerShape(6.dp))
            .press(label, enabled = enabled, onClick = onClick),
        Alignment.Center,
    ) {
        IconView(
            icon = icon,
            size = 13,
            color = if (enabled) Colors.Text else Colors.Muted.copy(alpha = 0.35f),
            stroke = 2.0,
        )
    }
}

@Composable
private fun SelectorPill(
    label: String,
    open: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(PICKER_CARD)
            .border(1.dp, if (open) Colors.Green else PICKER_BORDER, RoundedCornerShape(6.dp))
            .press(description, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterVertically,
    ) {
        Txt(label, size = 11.5, color = Colors.Text, weight = FontWeight.Bold)
        IconView(Icon.Down, 11, Colors.Muted, 2.0)
    }
}

@Composable
private fun FloatingYearOverlay(
    years: List<Int>,
    selectedYear: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val yOff = with(LocalDensity.current) { 32.dp.roundToPx() }
    Popup(
        alignment = Alignment.TopCenter,
        offset = IntOffset(0, yOff),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            Modifier
                .width(204.dp)
                .heightIn(max = 184.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(PICKER_POPUP)
                .border(1.dp, PICKER_POPUP_BORDER, RoundedCornerShape(10.dp))
                .verticalScroll(rememberScrollState())
                .padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            years.chunked(3).forEach { rowYears ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
                    for (yr in rowYears) {
                        val on = yr == selectedYear
                        Box(
                            Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (on) Colors.Green else Color(0xFF181D29))
                                .border(1.dp, if (on) Colors.Green else PICKER_BORDER, RoundedCornerShape(6.dp))
                                .press("Year $yr") { onPick(yr) },
                            Alignment.Center,
                        ) {
                            Txt(
                                "$yr",
                                size = 11.5,
                                color = if (on) Colors.OnGreen else Colors.Text,
                                weight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                            )
                        }
                    }
                    repeat(3 - rowYears.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun FloatingMonthOverlay(
    selectedMonth: Int,
    viewYear: Int,
    latestDate: LocalDate,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val minYm = YearMonth.from(BRKT_BACKTEST_START)
    val maxYm = YearMonth.from(latestDate)
    val yOff = with(LocalDensity.current) { 32.dp.roundToPx() }
    Popup(
        alignment = Alignment.TopCenter,
        offset = IntOffset(0, yOff),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            Modifier
                .width(236.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(PICKER_POPUP)
                .border(1.dp, PICKER_POPUP_BORDER, RoundedCornerShape(10.dp))
                .padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (r in 0..2) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                    for (c in 0..3) {
                        val m = r * 4 + c + 1
                        val ym = YearMonth.of(viewYear, m)
                        val disabled = ym.isBefore(minYm) || ym.isAfter(maxYm)
                        val on = m == selectedMonth
                        Box(
                            Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (on) Colors.Green else Color(0xFF181D29))
                                .border(1.dp, if (on) Colors.Green else PICKER_BORDER, RoundedCornerShape(6.dp))
                                .press("Month ${monthShort(m)}", enabled = !disabled) { onPick(m) },
                            Alignment.Center,
                        ) {
                            Txt(
                                monthShort(m),
                                size = 11,
                                color = when {
                                    disabled -> Colors.Muted.copy(alpha = 0.35f)
                                    on -> Colors.OnGreen
                                    else -> Colors.Text
                                },
                                weight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}
