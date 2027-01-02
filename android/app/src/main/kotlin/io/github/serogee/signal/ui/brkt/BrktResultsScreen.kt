package io.github.serogee.signal.ui.brkt

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.AnalyticsTrade
import io.github.serogee.signal.data.BRKT_BACKTEST_END
import io.github.serogee.signal.data.BRKT_BACKTEST_START
import io.github.serogee.signal.data.BlendedResultsView
import io.github.serogee.signal.data.BlendedTrade
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BotResults
import io.github.serogee.signal.data.BotResultsPeriod
import io.github.serogee.signal.data.BrktBacktestData
import io.github.serogee.signal.data.BrktBacktestDelta
import io.github.serogee.signal.data.BrktBacktestStats
import io.github.serogee.signal.data.BrktBacktestTrade
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktCapMode
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktDayBucket
import io.github.serogee.signal.data.BrktMonthCalendarBlock
import io.github.serogee.signal.data.BrktPeriod
import io.github.serogee.signal.data.BrktPreset
import io.github.serogee.signal.data.BrktResults
import io.github.serogee.signal.data.BrktResultsSource
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktTierBreakdown
import io.github.serogee.signal.data.BrktYearQuarterBlock
import io.github.serogee.signal.data.CagrMetricMode
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.HealthWindow
import io.github.serogee.signal.data.LastLoseStreakState
import io.github.serogee.signal.data.MetricTone
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.ResultsAnalytics
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.data.blendBrktResults
import io.github.serogee.signal.data.brktGreenMonths
import io.github.serogee.signal.data.brktGreenYears
import io.github.serogee.signal.data.brktGroupByMonthBars
import io.github.serogee.signal.data.brktGroupBySundayCalendar
import io.github.serogee.signal.data.brktGroupByYearQuarters
import io.github.serogee.signal.data.computeLiveSpanDays
import io.github.serogee.signal.data.computeResultsAnalytics
import io.github.serogee.signal.data.computeStrategyHealth
import io.github.serogee.signal.data.defaultCagrMetricMode
import io.github.serogee.signal.data.defaultHealthWindow
import io.github.serogee.signal.data.extractBacktestAnalyticsTrades
import io.github.serogee.signal.data.extractLiveAnalyticsTrades
import io.github.serogee.signal.data.formatAnalyticsDuration
import io.github.serogee.signal.data.mergeBrktBacktest
import io.github.serogee.signal.data.sliceBrktBacktest
import io.github.serogee.signal.data.toHealthBaseline
import io.github.serogee.signal.data.toHealthTrade
import io.github.serogee.signal.ui.AnimatedDropdownPopup
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.StrategyTitleBar
import io.github.serogee.signal.ui.animatedChevronRotation
import io.github.serogee.signal.ui.dayOf
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.lineBelow
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.rememberSyncedWrMap
import io.github.serogee.signal.ui.settings.short
import io.github.serogee.signal.ui.shortTime
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs

enum class BrktSpan(val of: (BrktResults) -> BrktPeriod, val ofBot: (BotResults) -> BotResultsPeriod) {
    Day({ it.day }, { it.day }),
    Week({ it.week }, { it.week }),
    Month({ it.month }, { it.month }),
    All({ it.all }, { it.all }),
}

internal enum class BrktPerfMode(val label: String) {
    Curve("Curve"),
    Bars("Bars"),
    Heatmap("Heatmap"),
}

internal enum class VisualGranularity { Month, Day }

private val CHIP_BORDER = Color(0xFF222834)
private val CHIP_ACTIVE_BORDER = Color(0xFF363F52)
private val TIER_MENU_BG = Color(0xFF141820)
private val TIER_MENU_BORDER = Color(0xFF2A3140)
private val TIER_MENU_SELECTED = Color(0xFF1B2230)

private val Count.rate get() = if (trades == 0) 0.0 else won.toDouble() / trades

private fun inR(value: Double, digits: Int = 1) = signed(value, digits) + "R"
private fun signColor(value: Double) = if (value < 0) Colors.Red else Colors.Green
private fun wholePct(share: Double) = percent(share, 0, plus = false)
private fun formatCount(value: Int) = String.format(Locale.US, "%,d", value)

internal fun metricToneColor(tone: MetricTone): Color = when (tone) {
    MetricTone.POSITIVE -> Colors.Green
    MetricTone.NEGATIVE -> Colors.Red
    MetricTone.NEUTRAL -> Colors.Text
    MetricTone.MUTED -> Colors.Muted
}

private fun money(value: Double, plus: Boolean = true): String =
    signed(value, 2, plus).let { if (it[0].isDigit()) "$$it" else "${it[0]}$${it.drop(1)}" }

private fun dateInZone(timeMillis: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(timeMillis).atZone(zone).toLocalDate()

internal data class BrktKpiOption(
    val key: String,
    val label: String,
    val previewValue: String,
    val previewColor: Color,
    val selected: Boolean,
    val onSelect: () -> Unit,
)

internal data class BrktKpiTile(
    val name: String,
    val value: String,
    val valueColor: Color = Colors.Text,
    val dropdownOptions: List<BrktKpiOption>? = null,
    val dropdownContentDesc: String? = null,
)

private fun barsOf(
    days: List<BrktDayBucket>,
    gran: VisualGranularity,
    fillMonthGaps: Boolean,
): List<BrktBarItem> =
    if (gran == VisualGranularity.Month) {
        val months = brktGroupByMonthBars(days, fillGaps = fillMonthGaps)
        val multiYear = months.map { it.yearMonth.year }.distinct().size > 1
        months.map { m ->
            BrktBarItem(
                key = m.yearMonth.toString(),
                shortLabel = if (multiYear && m.yearMonth.monthValue == 1) "${m.yearMonth.year}" else monthShort(m.yearMonth.monthValue),
                emphasizeLabel = m.yearMonth.monthValue == 1,
                r = m.r,
                won = m.won,
                lost = m.lost,
                selection = BrktVisualSelection.Month(m),
            )
        }
    } else {
        days.filter { it.trades > 0 }.map { d ->
            BrktBarItem(
                key = d.date.toString(),
                shortLabel = String.format(Locale.US, "%02d-%02d", d.date.monthValue, d.date.dayOfMonth),
                emphasizeLabel = false,
                r = d.r,
                won = d.won,
                lost = d.lost,
                selection = BrktVisualSelection.Day(d),
            )
        }
    }

/**
 * Unified Brkt Results screen sharing identical scrollable anatomy across Live and Backtest:
 * Hero totals, 95% Wilson win-rate bar, 2x3 adaptive KPI grid, shared Curve / Bars / Heatmap performance card
 * with full-screen Expand on all three modes, lazy all-year Day heatmap, splits, month-grouped unified trade rows,
 * and clickable Opt 3A Trade Snapshot bottom sheets.
 */
@Composable
fun BrktResultsScreen(
    results: Read<BrktResults>?,
    now: Long,
    start: BrktSpan = BrktSpan.Month,
    settings: BrktSettings = BrktSettings(),
    backtestDelta: BrktBacktestDelta? = null,
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
    initialBacktest: Boolean = false,
    botSettings: BrktBotSettings? = null,
    botDemoResults: BotResults? = null,
    botLiveResults: BotResults? = null,
    initialSource: BrktResultsSource = BrktResultsSource.ALL,
    timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
    chartHeightDp: Float = DEFAULT_CHART_HEIGHT_DP,
    onChartHeightChange: (Float) -> Unit = {},
    loadSnapshotCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle> = { _, _, _ -> emptyList() },
) {
    var showBacktest by rememberSaveable { mutableStateOf(initialBacktest) }
    var source by rememberSaveable { mutableStateOf(initialSource) }
    var userCagrMode by rememberSaveable { mutableStateOf<CagrMetricMode?>(null) }
    val cagrMode = userCagrMode ?: defaultCagrMetricMode(botSettings)
    val value = results?.value
    val preset = settings.preset
    var viewPreset by rememberSaveable(preset) { mutableStateOf(preset) }
    val titleBar: @Composable () -> Unit = {
        StrategyTitleBar("Results", Strategy.BRKT, active = strategyActive, onSwitch = onSwitchStrategy) {
            BrktResultsSourceSwitch(
                source = source,
                selectedBacktest = showBacktest,
                palette = brktPanelPalette(1f),
                onPickSource = { picked ->
                    source = picked
                    showBacktest = false
                },
                onSelectBacktest = { showBacktest = it },
            )
        }
    }
    val hasAnySourceData = value != null || botDemoResults != null || botLiveResults != null
    Box(Modifier.fillMaxSize()) {
        titleBar()
        AnimatedContent(
            targetState = showBacktest,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val forward = targetState
                val enter = slideInHorizontally(tween(220, easing = BrktEase)) { w ->
                    if (forward) w / 14 else -w / 14
                } + fadeIn(tween(180))
                val exit = slideOutHorizontally(tween(180, easing = BrktEase)) { w ->
                    if (forward) -w / 14 else w / 14
                } + fadeOut(tween(140))
                enter togetherWith exit
            },
            label = "brktResultsMode",
        ) { backtest ->
            if (backtest) {
                BrktBacktestResultsSection(
                    activePreset = preset,
                    viewPreset = viewPreset,
                    onSelectViewPreset = { viewPreset = it },
                    settings = settings,
                    backtestDelta = backtestDelta,
                    defaultTier = value?.minConfidence ?: settings.minConfidence,
                    customRef = value != null && value.backtest == null,
                    now = now,
                    cagrMode = cagrMode,
                    onSelectCagrMode = { userCagrMode = it },
                    chartHeightDp = chartHeightDp,
                    onChartHeightChange = onChartHeightChange,
                    loadSnapshotCandles = loadSnapshotCandles,
                )
            } else if (!hasAnySourceData) {
                Box(Modifier.fillMaxSize().padding(top = 52.dp)) {
                    if (results != null) Message("No Brkt3 results yet", "Start the server")
                }
            } else {
                BrktLiveResultsSection(
                    value = value,
                    source = source,
                    botSettings = botSettings,
                    botDemoResults = botDemoResults,
                    botLiveResults = botLiveResults,
                    settings = settings,
                    now = now,
                    start = start,
                    timeDisplay = timeDisplay,
                    cagrMode = cagrMode,
                    onSelectCagrMode = { userCagrMode = it },
                    chartHeightDp = chartHeightDp,
                    onChartHeightChange = onChartHeightChange,
                    onPickSource = { source = it },
                    onOpenBacktest = { showBacktest = true },
                    loadSnapshotCandles = loadSnapshotCandles,
                )
            }
        }
    }
}

@Composable
private fun BrktResultsSourceSwitch(
    source: BrktResultsSource,
    selectedBacktest: Boolean,
    palette: BrktPanelPalette,
    onPickSource: (BrktResultsSource) -> Unit,
    onSelectBacktest: (Boolean) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val thumbFraction by animateFloatAsState(
        targetValue = if (selectedBacktest) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f),
        label = "resultsSourceThumb",
    )
    val leftColor by animateColorAsState(
        targetValue = if (!selectedBacktest) Colors.Text else Colors.Muted,
        animationSpec = tween(180),
        label = "resultsSourceLeft",
    )
    val rightColor by animateColorAsState(
        targetValue = if (selectedBacktest) Colors.Text else Colors.Muted,
        animationSpec = tween(180),
        label = "resultsSourceRight",
    )
    val chevronRot = animatedChevronRotation(menuOpen && !selectedBacktest)

    Box {
        Row(
            Modifier
                .width(148.dp)
                .height(26.dp)
                .background(palette.surface, RoundedCornerShape(7.dp))
                .drawBehind {
                    val pad = 2.dp.toPx()
                    val halfW = (size.width - pad * 2f) / 2f
                    val h = size.height - pad * 2f
                    if (halfW > 0f && h > 0f) {
                        drawRoundRect(
                            color = palette.control,
                            topLeft = Offset(pad + thumbFraction * halfW, pad),
                            size = Size(halfW, h),
                            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                        )
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clearAndSetSemantics {
                        selected = !selectedBacktest
                        contentDescription = "Results source, ${source.menuLabel}"
                    }
                    .press {
                        if (selectedBacktest) {
                            onSelectBacktest(false)
                        } else {
                            menuOpen = !menuOpen
                        }
                    }
                    .padding(horizontal = 4.dp),
                Alignment.Center,
            ) {
                Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
                    Txt(source.pillLabel, size = 11.0, color = leftColor, weight = FontWeight.SemiBold)
                    IconView(
                        Icon.Down,
                        10,
                        leftColor,
                        2.1,
                        Modifier.graphicsLayer { rotationZ = chevronRot },
                    )
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics { selected = selectedBacktest }
                    .press("Backtest") {
                        menuOpen = false
                        onSelectBacktest(true)
                    }
                    .padding(horizontal = 4.dp),
                Alignment.Center,
            ) {
                Txt("Backtest", size = 11.0, color = rightColor, weight = FontWeight.SemiBold)
            }
        }

        AnimatedDropdownPopup(
            expanded = menuOpen && !selectedBacktest,
            onDismissRequest = { menuOpen = false },
            alignment = Alignment.TopEnd,
            yOffset = 32.dp,
        ) {
            Column(
                Modifier
                    .width(226.dp)
                    .shadow(16.dp, RoundedCornerShape(11.dp))
                    .clip(RoundedCornerShape(11.dp))
                    .background(TIER_MENU_BG)
                    .border(1.dp, TIER_MENU_BORDER, RoundedCornerShape(11.dp))
                    .padding(5.dp),
                Arrangement.spacedBy(2.dp),
            ) {
                for (option in BrktResultsSource.entries) {
                    val active = option == source
                    val dotColor = when (option) {
                        BrktResultsSource.ALL -> Colors.Blue
                        BrktResultsSource.PAPER -> Colors.Muted
                        BrktResultsSource.DEMO -> Colors.Orange
                        BrktResultsSource.LIVE -> Colors.Green
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (active) TIER_MENU_SELECTED else Color.Transparent)
                            .press("Filter results ${option.menuLabel}") {
                                menuOpen = false
                                onPickSource(option)
                            }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), Arrangement.spacedBy(1.5.dp)) {
                            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                                Box(Modifier.size(6.dp).background(dotColor, CircleShape))
                                Txt(
                                    option.menuLabel,
                                    size = 12,
                                    color = if (active) Colors.Text else Colors.Muted,
                                    weight = FontWeight.SemiBold,
                                )
                            }
                            Txt(option.description, size = 10.5, color = Colors.Muted)
                        }
                        if (active) IconView(Icon.Check, 13, Colors.Green, 2.5)
                    }
                }
            }
        }
    }
}

@Composable
private fun BrktLiveResultsSection(
    value: BrktResults?,
    source: BrktResultsSource,
    botSettings: BrktBotSettings?,
    botDemoResults: BotResults?,
    botLiveResults: BotResults?,
    settings: BrktSettings,
    now: Long,
    start: BrktSpan,
    timeDisplay: TimeDisplay,
    cagrMode: CagrMetricMode,
    onSelectCagrMode: (CagrMetricMode) -> Unit,
    chartHeightDp: Float,
    onChartHeightChange: (Float) -> Unit,
    onPickSource: (BrktResultsSource) -> Unit,
    onOpenBacktest: () -> Unit,
    loadSnapshotCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle>,
) {
    var span by rememberSaveable { mutableStateOf(start) }
    var chartMode by rememberSaveable { mutableStateOf(BrktPerfMode.Curve) }
    var gran by rememberSaveable { mutableStateOf(VisualGranularity.Day) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.0f) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var moreStatsExpanded by rememberSaveable { mutableStateOf(false) }
    var selectedPeriod by remember(span, source, chartMode, gran, timeDisplay) { mutableStateOf<BrktVisualSelection?>(null) }
    val curveState = remember(span, source, chartMode, timeDisplay) { CurveInteractionState() }
    val barYZoom = remember(span, source, chartMode, gran, timeDisplay) { BarYZoomState() }
    var activeSnapshot by remember { mutableStateOf<BrktTradeSnapshot?>(null) }

    val zone = timeDisplay.zoneId()
    val useUtc = timeDisplay == TimeDisplay.UTC
    val paperPeriod = value?.let { span.of(it) }
    val demoPeriod = botDemoResults?.let { span.ofBot(it) }
    val livePeriod = botLiveResults?.let { span.ofBot(it) }
    val demoAll = botDemoResults?.all
    val liveAll = botLiveResults?.all
    val blended = remember(source, paperPeriod, demoPeriod, livePeriod, demoAll, liveAll, settings, botSettings, timeDisplay) {
        blendBrktResults(
            source = source,
            paper = paperPeriod,
            demo = demoPeriod,
            live = livePeriod,
            appBrkt = settings,
            botSettings = botSettings,
            liveAll = liveAll,
            demoAll = demoAll,
            timeDisplay = timeDisplay,
        )
    }
    val atrMult = value?.atrMult ?: botLiveResults?.atrMult ?: botDemoResults?.atrMult ?: settings.atrMult
    val rr = value?.rr ?: botLiveResults?.rr ?: botDemoResults?.rr ?: settings.rr
    val breakEven = value?.breakEven ?: botLiveResults?.breakEven ?: botDemoResults?.breakEven ?: settings.preset.breakEven
    val minConf = value?.minConfidence ?: settings.minConfidence
    val backtestRef = value?.backtest

    val bucketZone = if (blended.dailyUsesServerUtc) ZoneOffset.UTC else zone
    val liveDays = blended.daily
    val (greenMo, totalMo) = remember(liveDays) { brktGreenMonths(liveDays) }
    val (greenYr, totalYr) = remember(liveDays) { brktGreenYears(liveDays) }
    val liveBars = remember(liveDays, gran) { barsOf(liveDays, gran, fillMonthGaps = false) }
    val monthBlocks = remember(liveDays) { brktGroupByYearQuarters(liveDays, includeEmptyQuarters = false) }
    val today = remember(now, bucketZone) { dateInZone(now, bucketZone) }
    val dayBlocks = remember(liveDays, today) {
        val cap = maxOf(today, liveDays.maxOfOrNull { it.date } ?: today)
        brktGroupBySundayCalendar(liveDays, maxDate = cap)
    }
    val curveSeries = remember(blended.curvePoints, blended.curve, blended.from, now) {
        buildCurveSeries(blended.curvePoints, blended.curve, blended.from, now)
    }
    LaunchedEffect(blended.trades, liveBars, monthBlocks, dayBlocks, chartMode, gran) {
        val sel = selectedPeriod ?: return@LaunchedEffect
        if (sel is BrktVisualSelection.Range) return@LaunchedEffect
        if (blended.trades == 0 || chartMode == BrktPerfMode.Curve) {
            selectedPeriod = null
            return@LaunchedEffect
        }
        val updated = resolveUpdatedPeriodSelection(
            sel = sel,
            isBars = chartMode == BrktPerfMode.Bars,
            isMonthGran = gran == VisualGranularity.Month,
            bars = liveBars,
            monthBlocks = monthBlocks,
            dayBlocks = dayBlocks,
        )
        if (updated != sel) selectedPeriod = updated
    }
    val filteredRecent = remember(blended.recent, selectedPeriod, bucketZone, curveSeries.tradeCount) {
        val sel = selectedPeriod ?: return@remember blended.recent
        if (sel is BrktVisualSelection.Range && blended.recent.size == curveSeries.tradeCount) {
            sliceNewestFirstByCurveRange(blended.recent, sel.startIdx, sel.endIdx)
        } else {
            blended.recent.filter { sel.matchesTrade(it.time, dateInZone(it.time, bucketZone)) }
        }
    }
    val groupedRecent = remember(filteredRecent, useUtc) {
        groupByBrktMonth(
            items = filteredRecent,
            yearMonthOf = { brktYearMonthOf(it.time, useUtc = useUtc) },
            keyOf = { idx, tr -> "${tr.key}-$idx" },
        )
    }
    val accountAllFromMs = remember(source, value?.all, demoAll, liveAll) {
        when (source) {
            BrktResultsSource.PAPER -> value?.all?.takeIf { it.trades > 0 && it.from > 0L }?.from
            BrktResultsSource.DEMO -> demoAll?.takeIf { it.trades > 0 && it.from > 0L }?.from
            BrktResultsSource.LIVE -> liveAll?.takeIf { it.trades > 0 && it.from > 0L }?.from
            BrktResultsSource.ALL -> listOfNotNull(
                value?.all?.takeIf { it.trades > 0 && it.from > 0L }?.from,
                demoAll?.takeIf { it.trades > 0 && it.from > 0L }?.from,
                liveAll?.takeIf { it.trades > 0 && it.from > 0L }?.from,
            ).minOrNull()
        }
    }
    val liveKpiSections = remember(
        blended,
        span,
        now,
        accountAllFromMs,
        liveDays,
        greenMo,
        totalMo,
        greenYr,
        totalYr,
        cagrMode,
    ) {
        buildBlendedKpiSections(
            blended = blended,
            span = span,
            now = now,
            accountAllFromMs = accountAllFromMs,
            liveDays = liveDays,
            greenMo = greenMo,
            totalMo = totalMo,
            greenYr = greenYr,
            totalYr = totalYr,
            cagrMode = cagrMode,
            onSelectCagrMode = onSelectCagrMode,
        )
    }
    val hasLiveTiers = (value?.allByTier?.totalTrades ?: 0) > 0 &&
        (source == BrktResultsSource.PAPER || source == BrktResultsSource.ALL)
    val toggleSelect: (BrktVisualSelection) -> Unit = { hit ->
        selectedPeriod = if (selectedPeriod?.key == hit.key) null else hit
    }
    val clearSelection = {
        selectedPeriod = null
        curveState.clearSelection()
    }

    val curveFromLabel = if (blended.trades > 0 && blended.from > 0L) {
        if (span == BrktSpan.Day) shortTime(blended.from, zone) else dayOf(blended.from, now, zone)
    } else {
        ""
    }
    val curveToLabel = if (blended.trades > 0) {
        if (span == BrktSpan.Day) "Now" else "Today"
    } else {
        ""
    }
    val liveBarSource = if (blended.dailyUsesServerUtc && !useUtc) "Live realized R (UTC)" else "Live realized R"
    val isExpanded = expanded

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().padding(top = 52.dp),
            contentPadding = PaddingValues(14.dp, 8.dp),
        ) {
            item {
                BrktSpanPicker(span) {
                    barYZoom.cancelZoomAnimation()
                    curveState.cancelZoomAnimation()
                    span = it
                    expanded = false
                }
            }
            item {
                Column(Modifier.padding(top = 8.dp, bottom = 14.dp), Arrangement.spacedBy(11.dp)) {
                    if (blended.trades == 0) {
                        val emptyTitle = when {
                            source == BrktResultsSource.DEMO -> "No Demo Bot trades yet"
                            source == BrktResultsSource.LIVE -> "No Live Bot trades yet"
                            hasLiveTiers -> "No active trades yet"
                            else -> "No trades yet"
                        }
                        BrktEmptyStatusBanner(
                            title = emptyTitle,
                            ctaLabel = "View 5y Backtest",
                            onCta = onOpenBacktest,
                        )
                    }
                    if (blended.mixedPresets) {
                        val botTarget = if (botSettings?.mode == BotMode.LIVE) BrktResultsSource.LIVE else BrktResultsSource.DEMO
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Colors.YellowBack)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically,
                        ) {
                            Txt(
                                "Mixed presets: Bot (${blended.botPresetSummary}) + Paper (${blended.paperPresetSummary})",
                                Modifier.weight(1f).padding(end = 8.dp),
                                size = 11.5,
                                color = Colors.Yellow,
                                weight = FontWeight.Medium,
                            )
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Colors.Surface)
                                    .press("Switch to Bot only") { onPickSource(botTarget) }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Txt("Bot only", size = 11, color = Colors.Yellow, weight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        Arrangement.spacedBy(8.dp),
                        Alignment.CenterVertically,
                    ) {
                        val leftSubtitle = blended.sourceSubtitle
                            ?: "1h, ${short(atrMult)}x ATR / ${short(rr)}R (${minConf.filterLabel})"
                        Txt(
                            leftSubtitle,
                            Modifier.weight(1f),
                            size = 11.5,
                            color = Colors.Muted,
                        )
                        if (backtestRef != null || source != BrktResultsSource.PAPER) {
                            Txt("3+0, ${settings.capMode.shortLabel}", size = 11.5, color = Colors.Muted)
                        }
                    }
                    BrktLiveHeroTotals(blended, breakEven)
                    BrktWinRangeSection(blended.won, blended.trades, breakEven, backtestRef)
                    BrktExpandableKpiGrid(
                        sections = liveKpiSections,
                        expanded = moreStatsExpanded,
                        animKey = "$span|$source",
                        onToggle = { moreStatsExpanded = !moreStatsExpanded },
                    )
                    BrktPerformanceCard(
                        mode = chartMode,
                        gran = gran,
                        zoom = zoom,
                        barYZoom = barYZoom,
                        curveSeries = curveSeries,
                        curveState = curveState,
                        curveZone = zone,
                        curveSameDay = span == BrktSpan.Day,
                        totalR = blended.r,
                        curveFromLabel = curveFromLabel,
                        curveToLabel = curveToLabel,
                        days = liveDays,
                        bars = liveBars,
                        monthBlocks = monthBlocks,
                        dayBlocks = dayBlocks,
                        monthHeatScale = 8.0,
                        greenMo = greenMo,
                        totalMo = totalMo,
                        totalTrades = blended.trades,
                        selection = selectedPeriod,
                        barSource = liveBarSource,
                        chartHeightDp = chartHeightDp,
                        onChartHeightChange = onChartHeightChange,
                        onMode = { chartMode = it; zoom = 1.0f; curveState.resetAll(); barYZoom.resetAll() },
                        onGran = { gran = it; zoom = 1.0f; barYZoom.resetAll() },
                        onZoom = { zoom = it },
                        onSelect = toggleSelect,
                        onSelectRange = { selectedPeriod = it },
                        onClear = clearSelection,
                        onExpand = { expanded = true },
                    )
                    if (hasLiveTiers && value != null) {
                        BrktConfidenceAudit(value.allByTier, value.minConfidence, breakEven)
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
                    }
                    Column {
                        BrktSplit("Shorts", blended.shorts, breakEven)
                        BrktSplit("Longs", blended.longs, breakEven)
                        if (blended.hasKindSplits) {
                            BrktSplit("Top volatility", blended.volatile, breakEven)
                            BrktSplit("Top volume spike", blended.spike, breakEven)
                            BrktSplit("Watched coins", blended.watched, breakEven)
                        }
                    }
                }
                BrktClosedTradesHeader(
                    count = filteredRecent.size,
                    selectedLabel = selectedPeriod?.label,
                )
            }
            if (filteredRecent.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), Alignment.Center) {
                        val emptyMsg = selectedPeriod?.let { "No recent trades in ${it.label}" } ?: "No closed trades yet"
                        Txt(emptyMsg, size = 12, color = Colors.Muted)
                    }
                }
            } else {
                brktGroupedBlendedTradeItems(
                    grouped = groupedRecent,
                    showOriginBadges = blended.showOriginBadges,
                    now = now,
                    useUtc = useUtc,
                    onSelectTrade = { tr ->
                        activeSnapshot = tr.toSnapshot(maxSl = settings.maxSl, rr = rr, useUtcTime = useUtc)
                    },
                )
            }
        }

        BrktUnifiedExpandedOverlay(
            visible = isExpanded,
            isBacktest = false,
            badgeText = span.name,
            mode = chartMode,
            gran = gran,
            zoom = zoom,
            barYZoom = barYZoom,
            curveSeries = curveSeries,
            curveState = curveState,
            curveZone = zone,
            curveSameDay = span == BrktSpan.Day,
            totalR = blended.r,
            curveFromLabel = curveFromLabel,
            curveToLabel = curveToLabel,
            days = liveDays,
            bars = liveBars,
            monthBlocks = monthBlocks,
            dayBlocks = dayBlocks,
            monthHeatScale = 8.0,
            greenMo = greenMo,
            totalMo = totalMo,
            totalTrades = blended.trades,
            selection = selectedPeriod,
            barSource = liveBarSource,
            chartHeightDp = chartHeightDp,
            onChartHeightChange = onChartHeightChange,
            onMode = { chartMode = it; zoom = 1.0f; curveState.resetAll(); barYZoom.resetAll() },
            onGran = { gran = it; zoom = 1.0f; barYZoom.resetAll() },
            onZoom = { zoom = it },
            onSelect = toggleSelect,
            onSelectRange = { selectedPeriod = it },
            onClear = clearSelection,
            onClose = { expanded = false },
            lazyTradeTray = {
                if (groupedRecent.isEmpty()) {
                    item(key = "tray-brkt-live-empty") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), Alignment.Center) {
                            val msg = selectedPeriod?.let { "No recent trades in ${it.label}" } ?: "No closed trades yet"
                            Txt(msg, size = 11.5, color = Colors.Muted)
                        }
                    }
                } else {
                    brktGroupedBlendedTradeItems(
                        grouped = groupedRecent,
                        showOriginBadges = blended.showOriginBadges,
                        now = now,
                        useUtc = useUtc,
                        onSelectTrade = { tr ->
                            activeSnapshot = tr.toSnapshot(maxSl = settings.maxSl, rr = rr, useUtcTime = useUtc)
                        },
                    )
                }
            },
        )

        BrktTradeSnapshotSheet(
            snapshot = activeSnapshot,
            loadCandles = loadSnapshotCandles,
            onDismiss = { activeSnapshot = null },
        )
    }
}

@Composable
private fun BrktBacktestResultsSection(
    activePreset: BrktPreset,
    viewPreset: BrktPreset,
    onSelectViewPreset: (BrktPreset) -> Unit,
    settings: BrktSettings,
    backtestDelta: BrktBacktestDelta?,
    defaultTier: BrktConfidenceTier,
    customRef: Boolean,
    now: Long,
    cagrMode: CagrMetricMode,
    onSelectCagrMode: (CagrMetricMode) -> Unit,
    chartHeightDp: Float,
    onChartHeightChange: (Float) -> Unit,
    loadSnapshotCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle>,
) {
    val context = LocalContext.current
    val capMode = settings.capMode
    val staticBundle = remember(context, viewPreset, capMode) { BrktBacktestData.load(context, viewPreset, capMode) }
    val bundle = remember(staticBundle, backtestDelta, viewPreset, capMode) {
        mergeBrktBacktest(staticBundle, backtestDelta, viewPreset)
    }
    val latestDate = bundle.endDate
    val isTrackingOther = viewPreset != activePreset

    var tier by rememberSaveable(defaultTier) { mutableStateOf(defaultTier) }
    var chartMode by rememberSaveable { mutableStateOf(BrktPerfMode.Heatmap) }
    var gran by rememberSaveable { mutableStateOf(VisualGranularity.Month) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.0f) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var rangeSheetOpen by rememberSaveable { mutableStateOf(false) }

    var rangePreset by rememberSaveable { mutableStateOf(BrktRangePreset.All) }
    var rangeFromEpoch by rememberSaveable { mutableLongStateOf(BRKT_BACKTEST_START.toEpochDay()) }
    var rangeToEpoch by rememberSaveable { mutableLongStateOf(BRKT_BACKTEST_END.toEpochDay()) }
    var rangeToToday by rememberSaveable { mutableStateOf(true) }
    var rangeExactDay by rememberSaveable { mutableStateOf(false) }

    val range = BrktBacktestRange(
        preset = rangePreset,
        fromDate = LocalDate.ofEpochDay(rangeFromEpoch),
        toDate = LocalDate.ofEpochDay(rangeToEpoch),
        toToday = rangeToToday,
        exactDay = rangeExactDay,
    )
    fun updateRange(next: BrktBacktestRange) {
        rangePreset = next.preset
        rangeFromEpoch = next.fromDate.toEpochDay()
        rangeToEpoch = next.toDate.toEpochDay()
        rangeToToday = next.toToday
        rangeExactDay = next.exactDay
    }

    val fullStats: BrktBacktestStats = bundle.of(tier)
    val staticTierStats: BrktBacktestStats = staticBundle.of(tier)
    val effFrom = range.effectiveFrom(latestDate)
    val effTo = range.effectiveTo(latestDate)
    val stats: BrktBacktestStats = remember(fullStats, effFrom, effTo) {
        sliceBrktBacktest(fullStats, effFrom, effTo)
    }

    val wrByPreset = rememberSyncedWrMap(capMode, tier, backtestDelta)
    val breakEven = viewPreset.breakEven
    val healthTrades = remember(fullStats) { fullStats.closedTrades.map { it.toHealthTrade() } }
    val healthBaseline = remember(staticTierStats, breakEven) {
        staticTierStats.toHealthBaseline(breakEven = breakEven, cutoffDate = BRKT_BACKTEST_END)
    }
    val forwardTradesCount = remember(healthTrades) {
        healthTrades.count { it.closedDate.isAfter(BRKT_BACKTEST_END) }
    }
    var healthWindowOverride by remember(viewPreset, tier, capMode) { mutableStateOf<HealthWindow?>(null) }
    val activeHealthWindow = healthWindowOverride ?: defaultHealthWindow(forwardTradesCount)
    val healthReport = remember(healthTrades, healthBaseline, activeHealthWindow) {
        computeStrategyHealth(healthTrades, healthBaseline, activeHealthWindow)
    }

    var selectedPeriod by remember(viewPreset, capMode, latestDate, tier, chartMode, gran, effFrom, effTo) {
        mutableStateOf<BrktVisualSelection?>(null)
    }
    var moreStatsExpanded by rememberSaveable { mutableStateOf(false) }
    val curveState = remember(viewPreset, capMode, latestDate, tier, chartMode, effFrom, effTo) {
        CurveInteractionState()
    }
    val barYZoom = remember(viewPreset, capMode, latestDate, tier, chartMode, gran, effFrom, effTo) {
        BarYZoomState()
    }
    var activeSnapshot by remember { mutableStateOf<BrktTradeSnapshot?>(null) }

    val activeYears = remember(stats.startDate, stats.endDate) {
        (stats.startDate.year..stats.endDate.year).toList()
    }
    val monthBlocks = remember(stats, activeYears) {
        if (stats.trades == 0) {
            emptyList()
        } else {
            brktGroupByYearQuarters(
                days = stats.days,
                years = activeYears,
                includeEmptyQuarters = stats.spanDays >= 180L,
            )
        }
    }
    // All months across all years in the active range, lazily rendered by BrktSundayDayHeatmap's LazyColumn.
    val dayBlocks = remember(stats) {
        if (stats.trades == 0) {
            emptyList()
        } else {
            val months = buildList {
                var cursor = YearMonth.from(stats.startDate)
                val endYm = YearMonth.from(stats.endDate)
                while (!cursor.isAfter(endYm)) {
                    add(cursor)
                    cursor = cursor.plusMonths(1)
                }
            }
            brktGroupBySundayCalendar(
                days = stats.days,
                months = months,
                maxDate = stats.endDate,
            )
        }
    }
    val bars = remember(stats, gran) {
        barsOf(stats.days, gran, fillMonthGaps = stats.spanDays >= 60L)
    }
    val curveSeries = remember(stats.curvePoints, stats.curve, stats.startDate, stats.endDate) {
        val startMs = stats.startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val endMs = stats.endDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        buildCurveSeries(stats.curvePoints, stats.curve, startMs, endMs)
    }
    LaunchedEffect(stats.trades, bars, monthBlocks, dayBlocks, chartMode, gran) {
        val sel = selectedPeriod ?: return@LaunchedEffect
        if (sel is BrktVisualSelection.Range) return@LaunchedEffect
        if (stats.trades == 0 || chartMode == BrktPerfMode.Curve) {
            selectedPeriod = null
            return@LaunchedEffect
        }
        val updated = resolveUpdatedPeriodSelection(
            sel = sel,
            isBars = chartMode == BrktPerfMode.Bars,
            isMonthGran = gran == VisualGranularity.Month,
            bars = bars,
            monthBlocks = monthBlocks,
            dayBlocks = dayBlocks,
        )
        if (updated != sel) selectedPeriod = updated
    }
    val filteredTrades = remember(stats.closedTrades, selectedPeriod, curveSeries.tradeCount) {
        val newestFirst = stats.closedTrades.asReversed()
        val sel = selectedPeriod ?: return@remember newestFirst
        if (sel is BrktVisualSelection.Range && newestFirst.size == curveSeries.tradeCount) {
            sliceNewestFirstByCurveRange(newestFirst, sel.startIdx, sel.endIdx)
        } else {
            newestFirst.filter { sel.matchesTrade(it.closedAt, it.closedDate) }
        }
    }
    val groupedTrades = remember(filteredTrades) {
        groupByBrktMonth(
            items = filteredTrades,
            yearMonthOf = { YearMonth.from(it.closedDate) },
            keyOf = { idx, tr -> "bt-${tr.symbol}-${tr.closedAt}-${tr.openedAt}-$idx" },
        )
    }
    val backtestKpiSections = remember(stats, cagrMode) {
        buildBacktestKpiSections(stats, cagrMode, onSelectCagrMode)
    }
    val curveFromLabel = formatRangeEndpoint(stats.startDate, exactDay = stats.spanDays < 90L)
    val curveToLabel = if (range.preset != BrktRangePreset.Custom || range.toToday) {
        "Today"
    } else {
        formatRangeEndpoint(stats.endDate, exactDay = stats.spanDays < 90L)
    }
    val toggleSelect: (BrktVisualSelection) -> Unit = { hit ->
        selectedPeriod = if (selectedPeriod?.key == hit.key) null else hit
    }
    val clearSelection = {
        selectedPeriod = null
        curveState.clearSelection()
    }

    val isExpanded = expanded

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().padding(top = 52.dp),
            contentPadding = PaddingValues(14.dp, 8.dp),
        ) {
            item {
                BrktBacktestHeaderBar(
                        range = range,
                        latestDate = latestDate,
                        selectedPreset = viewPreset,
                        activePreset = activePreset,
                        capMode = capMode,
                        wrByPreset = wrByPreset,
                        selectedTier = tier,
                        configuredTier = defaultTier,
                        onPickAll = {
                            updateRange(
                                range.copy(
                                    preset = BrktRangePreset.All,
                                    fromDate = BRKT_BACKTEST_START,
                                    toDate = latestDate,
                                    toToday = true,
                                ),
                            )
                        },
                        onPickYtd = {
                            updateRange(
                                range.copy(
                                    preset = BrktRangePreset.YTD,
                                    fromDate = LocalDate.of(latestDate.year, 1, 1),
                                    toDate = latestDate,
                                    toToday = true,
                                ),
                            )
                        },
                        onOpenRangePicker = { rangeSheetOpen = true },
                        onSelectPreset = {
                            barYZoom.cancelZoomAnimation()
                            curveState.cancelZoomAnimation()
                            onSelectViewPreset(it)
                        },
                        onSelectTier = {
                            barYZoom.cancelZoomAnimation()
                            curveState.cancelZoomAnimation()
                            tier = it
                        },
                    )
                }
                item {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically,
                        ) {
                            Txt(
                                "Binance ${range.metaDescription(latestDate)}, 3+0, ${capMode.shortLabel}, ${viewPreset.shortLabel}",
                                Modifier.weight(1f).padding(end = 8.dp),
                                size = 11,
                                color = Colors.Muted,
                            )
                            Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                                if (bundle.syncedThrough != null) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Colors.GreenBack)
                                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                                        Alignment.Center,
                                    ) {
                                        Txt("Synced", size = 9.5, color = Colors.Green, weight = FontWeight.SemiBold)
                                    }
                                }
                                Txt(
                                    if (customRef && !isTrackingOther) "Default ref" else "Flat 1x",
                                    size = 11,
                                    color = Colors.Text,
                                    weight = FontWeight.SemiBold,
                                )
                            }
                        }
                        if (isTrackingOther) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Colors.Blue.copy(alpha = 0.12f))
                                    .border(1.dp, Colors.Blue.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                Arrangement.SpaceBetween,
                                Alignment.CenterVertically,
                            ) {
                                Row(
                                    Modifier.weight(1f).padding(end = 8.dp),
                                    Arrangement.spacedBy(6.dp),
                                    Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.size(6.dp).background(Colors.Blue, CircleShape))
                                    Txt(
                                        "Tracking ${viewPreset.shortLabel} (not active)",
                                        size = 11.5,
                                        color = Colors.Blue,
                                        weight = FontWeight.Medium,
                                    )
                                }
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Colors.Surface)
                                        .border(1.dp, Colors.Line, RoundedCornerShape(5.dp))
                                        .press("Cancel preset tracking") { onSelectViewPreset(activePreset) }
                                        .padding(horizontal = 7.dp, vertical = 3.dp),
                                    Arrangement.spacedBy(4.dp),
                                    Alignment.CenterVertically,
                                ) {
                                    IconView(Icon.Cross, 10, Colors.Text, 2.2)
                                    Txt("Cancel", size = 11, color = Colors.Text, weight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                item {
                    Column(Modifier.padding(top = 9.dp, bottom = 14.dp), Arrangement.spacedBy(11.dp)) {
                        if (stats.trades == 0) {
                            BrktEmptyStatusBanner(
                                title = "No trades in selected range",
                                ctaLabel = "Reset to All",
                                onCta = {
                                    barYZoom.cancelZoomAnimation()
                                    curveState.cancelZoomAnimation()
                                    updateRange(
                                        BrktBacktestRange(
                                            preset = BrktRangePreset.All,
                                            fromDate = BRKT_BACKTEST_START,
                                            toDate = latestDate,
                                        ),
                                    )
                                },
                            )
                        }
                        BrktBacktestHeroTotals(stats = stats, preset = viewPreset, breakEven = breakEven)
                        val sampleLabel = if (range.preset == BrktRangePreset.All) {
                            "${stats.totalYears}y sample"
                        } else {
                            "${stats.spanDays}d range"
                        }
                        BrktWinRangeSection(
                            won = stats.wins,
                            trades = stats.trades,
                            breakEven = breakEven,
                            backtest = null,
                            trailingLabel = sampleLabel,
                        )
                        BrktExpandableKpiGrid(
                            sections = backtestKpiSections,
                            expanded = moreStatsExpanded,
                            animKey = "$viewPreset|$tier|$effFrom|$effTo",
                            onToggle = { moreStatsExpanded = !moreStatsExpanded },
                        )
                        StrategyHealthCard(
                            report = healthReport,
                            onSelectWindow = { healthWindowOverride = it },
                        )
                        BrktPerformanceCard(
                            mode = chartMode,
                            gran = gran,
                            zoom = zoom,
                            barYZoom = barYZoom,
                            curveSeries = curveSeries,
                            curveState = curveState,
                            curveZone = ZoneOffset.UTC,
                            curveSameDay = false,
                            totalR = stats.totalR,
                            curveFromLabel = curveFromLabel,
                            curveToLabel = curveToLabel,
                            days = stats.days,
                            bars = bars,
                            monthBlocks = monthBlocks,
                            dayBlocks = dayBlocks,
                            monthHeatScale = if (tier == BrktConfidenceTier.HIGH) 14.0 else 18.0,
                            greenMo = stats.greenMonths,
                            totalMo = stats.totalMonths,
                            totalTrades = stats.trades,
                            selection = selectedPeriod,
                            barSource = "Binance FULL",
                            chartHeightDp = chartHeightDp,
                            onChartHeightChange = onChartHeightChange,
                            onMode = { chartMode = it; zoom = 1.0f; curveState.resetAll(); barYZoom.resetAll() },
                            onGran = { gran = it; zoom = 1.0f; barYZoom.resetAll() },
                            onZoom = { zoom = it },
                            onSelect = toggleSelect,
                            onSelectRange = { selectedPeriod = it },
                            onClear = clearSelection,
                            onExpand = { expanded = true },
                        )
                        Column {
                            BrktSplit("Shorts", stats.shorts, breakEven)
                            BrktSplit("Longs", stats.longs, breakEven)
                        }
                    }
                    BrktClosedTradesHeader(
                        count = filteredTrades.size,
                        selectedLabel = selectedPeriod?.label,
                    )
                }
                if (filteredTrades.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), Alignment.Center) {
                            val msg = selectedPeriod?.let { "No trades in ${it.label}" } ?: "No closed trades yet"
                            Txt(msg, size = 12, color = Colors.Muted)
                        }
                    }
                } else {
                    brktGroupedBacktestTradeItems(
                        grouped = groupedTrades,
                        now = now,
                        onSelectTrade = { tr ->
                            activeSnapshot = tr.toSnapshot()
                        },
                    )
                }
            }

        BrktUnifiedExpandedOverlay(
            visible = isExpanded,
            isBacktest = true,
            badgeText = null,
            subtitleText = "${viewPreset.shortLabel} | ${tier.filterLabel}",
            subtitleColor = if (isTrackingOther) Colors.Blue else Colors.Muted,
            mode = chartMode,
            gran = gran,
            zoom = zoom,
            barYZoom = barYZoom,
            curveSeries = curveSeries,
            curveState = curveState,
            curveZone = ZoneOffset.UTC,
            curveSameDay = false,
            totalR = stats.totalR,
            curveFromLabel = curveFromLabel,
            curveToLabel = curveToLabel,
            days = stats.days,
            bars = bars,
            monthBlocks = monthBlocks,
            dayBlocks = dayBlocks,
            monthHeatScale = if (tier == BrktConfidenceTier.HIGH) 14.0 else 18.0,
            greenMo = stats.greenMonths,
            totalMo = stats.totalMonths,
            totalTrades = stats.trades,
            selection = selectedPeriod,
            barSource = "Binance FULL",
            chartHeightDp = chartHeightDp,
            onChartHeightChange = onChartHeightChange,
            onMode = { chartMode = it; zoom = 1.0f; curveState.resetAll(); barYZoom.resetAll() },
            onGran = { gran = it; zoom = 1.0f; barYZoom.resetAll() },
            onZoom = { zoom = it },
            onSelect = toggleSelect,
            onSelectRange = { selectedPeriod = it },
            onClear = clearSelection,
            onClose = { expanded = false },
            lazyTradeTray = {
                if (groupedTrades.isEmpty()) {
                    item(key = "tray-bt-empty") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), Alignment.Center) {
                            val msg = selectedPeriod?.let { "No trades in ${it.label}" } ?: "No closed trades yet"
                            Txt(msg, size = 11.5, color = Colors.Muted)
                        }
                    }
                } else {
                    brktGroupedBacktestTradeItems(
                        grouped = groupedTrades,
                        now = now,
                        onSelectTrade = { tr -> activeSnapshot = tr.toSnapshot() },
                    )
                }
            },
        )

        BrktRangePickerSheet(
            visible = rangeSheetOpen,
            initialRange = range,
            fullStats = fullStats,
            latestDate = latestDate,
            onApply = { applied ->
                updateRange(applied)
                rangeSheetOpen = false
            },
            onDismiss = { rangeSheetOpen = false },
        )

        BrktTradeSnapshotSheet(
            snapshot = activeSnapshot,
            loadCandles = loadSnapshotCandles,
            onDismiss = { activeSnapshot = null },
        )
    }
}

/** Backtest header: [ All ] [ YTD ] [ Range v ] on left + read-only [ Preset v ] and [ Tier v ] on right. */
@Composable
private fun BrktBacktestHeaderBar(
    range: BrktBacktestRange,
    latestDate: LocalDate,
    selectedPreset: BrktPreset,
    activePreset: BrktPreset,
    capMode: BrktCapMode,
    wrByPreset: Map<BrktPreset, Int>,
    selectedTier: BrktConfidenceTier,
    configuredTier: BrktConfidenceTier,
    onPickAll: () -> Unit,
    onPickYtd: () -> Unit,
    onOpenRangePicker: () -> Unit,
    onSelectPreset: (BrktPreset) -> Unit,
    onSelectTier: (BrktConfidenceTier) -> Unit,
) {
    var presetMenuOpen by remember { mutableStateOf(false) }
    var tierMenuOpen by remember { mutableStateOf(false) }
    val allOn = range.preset == BrktRangePreset.All
    val ytdOn = range.preset == BrktRangePreset.YTD
    val rangeOn = range.isRangeChipActive()
    val trackingOther = selectedPreset != activePreset

    Row(
        Modifier.fillMaxWidth(),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).padding(end = 4.dp),
            Arrangement.spacedBy(4.dp),
            Alignment.CenterVertically,
        ) {
            HeaderChip(
                label = "All",
                active = allOn,
                greenTint = false,
                trailingDown = false,
                contentDesc = "Range All",
                horizontalPadding = 7.dp,
                onClick = onPickAll,
            )
            HeaderChip(
                label = "YTD",
                active = ytdOn,
                greenTint = false,
                trailingDown = false,
                contentDesc = "Range YTD",
                horizontalPadding = 7.dp,
                onClick = onPickYtd,
            )
            HeaderChip(
                label = range.rangeChipLabel(latestDate),
                active = rangeOn,
                greenTint = rangeOn,
                trailingDown = true,
                contentDesc = "Custom date range",
                modifier = Modifier.weight(1f, fill = false),
                horizontalPadding = 7.dp,
                onClick = onOpenRangePicker,
            )
        }

        Row(Modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Box {
                val presetChevronRot = animatedChevronRotation(presetMenuOpen)
                val presetBg = if (trackingOther) Colors.Blue.copy(alpha = 0.14f) else Colors.Surface
                val presetBorder = when {
                    presetMenuOpen -> if (trackingOther) Colors.Blue else Colors.Green
                    trackingOther -> Colors.Blue.copy(alpha = 0.55f)
                    else -> Color(0xFF262C38)
                }
                val presetFg = if (trackingOther) Colors.Blue else Colors.Text
                Row(
                    Modifier
                        .height(30.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(presetBg)
                        .border(1.dp, presetBorder, RoundedCornerShape(7.dp))
                        .press("Preset filter, ${selectedPreset.label}") {
                            tierMenuOpen = false
                            presetMenuOpen = !presetMenuOpen
                        }
                        .padding(horizontal = 7.dp),
                    Arrangement.spacedBy(3.dp),
                    Alignment.CenterVertically,
                ) {
                    if (trackingOther) {
                        Box(Modifier.size(5.dp).background(Colors.Blue, CircleShape))
                    }
                    Txt(selectedPreset.shortLabel, size = 11.5, color = presetFg, weight = FontWeight.SemiBold)
                    IconView(
                        Icon.Down,
                        11,
                        if (trackingOther) Colors.Blue else Colors.Muted,
                        2.0,
                        Modifier.graphicsLayer { rotationZ = presetChevronRot },
                    )
                }
                AnimatedDropdownPopup(
                    expanded = presetMenuOpen,
                    onDismissRequest = { presetMenuOpen = false },
                    alignment = Alignment.TopEnd,
                    yOffset = 35.dp,
                ) {
                    Column(
                        Modifier
                            .width(256.dp)
                            .heightIn(max = 360.dp)
                            .shadow(16.dp, RoundedCornerShape(11.dp))
                            .clip(RoundedCornerShape(11.dp))
                            .background(TIER_MENU_BG)
                            .border(1.dp, TIER_MENU_BORDER, RoundedCornerShape(11.dp))
                            .verticalScroll(rememberScrollState())
                            .padding(5.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically,
                        ) {
                            Txt("Track preset (read-only)", size = 10, color = Colors.Muted, weight = FontWeight.Medium)
                            Txt(
                                "${capMode.shortLabel}, ${selectedTier.filterLabel}",
                                size = 10,
                                color = Colors.Muted,
                                weight = FontWeight.SemiBold,
                            )
                        }
                        Box(Modifier.fillMaxWidth().padding(bottom = 2.dp).height(1.dp).background(Colors.Line))
                        for (option in BrktPreset.entries) {
                            val isSelected = option == selectedPreset
                            val isActive = option == activePreset
                            val wrPct = wrByPreset[option] ?: option.staticWrPct(selectedTier)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (isSelected) TIER_MENU_SELECTED else Color.Transparent)
                                    .semantics { selected = isSelected }
                                    .press("Track ${option.label}") {
                                        presetMenuOpen = false
                                        onSelectPreset(option)
                                    }
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                Arrangement.SpaceBetween,
                                Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 6.dp), Arrangement.spacedBy(1.5.dp)) {
                                    Txt(
                                        option.label,
                                        size = 12,
                                        color = Colors.Text,
                                        weight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                    Txt(
                                        "${option.tag}, WR ${wrPct}% | BE ${option.breakEvenPct}%",
                                        size = 10.5,
                                        color = Colors.Muted,
                                    )
                                }
                                Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                                    if (isActive) {
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(Colors.GreenBack)
                                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                            Alignment.Center,
                                        ) {
                                            Txt("Active", size = 9.5, color = Colors.Green, weight = FontWeight.SemiBold)
                                        }
                                    }
                                    if (isSelected) {
                                        IconView(Icon.Check, 12, Colors.Green, 2.5)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Box {
                val chevronRot = animatedChevronRotation(tierMenuOpen)
                Row(
                    Modifier
                        .height(30.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Colors.Surface)
                        .border(1.dp, if (tierMenuOpen) Colors.Green else Color(0xFF262C38), RoundedCornerShape(7.dp))
                        .press("Tier filter, ${selectedTier.filterLabel}") {
                            presetMenuOpen = false
                            tierMenuOpen = !tierMenuOpen
                        }
                        .padding(horizontal = 7.dp),
                    Arrangement.spacedBy(3.dp),
                    Alignment.CenterVertically,
                ) {
                    Txt(selectedTier.filterLabel, size = 11.5, color = Colors.Text, weight = FontWeight.SemiBold)
                    IconView(
                        Icon.Down,
                        11,
                        Colors.Muted,
                        2.0,
                        Modifier.graphicsLayer { rotationZ = chevronRot },
                    )
                }
                AnimatedDropdownPopup(
                    expanded = tierMenuOpen,
                    onDismissRequest = { tierMenuOpen = false },
                    alignment = Alignment.TopEnd,
                    yOffset = 35.dp,
                ) {
                    Column(
                        Modifier
                            .width(194.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(TIER_MENU_BG)
                            .border(1.dp, TIER_MENU_BORDER, RoundedCornerShape(11.dp))
                            .padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (choice in BrktConfidenceTier.entries) {
                            val isSelected = choice == selectedTier
                            val isConfigured = choice == configuredTier
                            val rangeDesc = when (choice) {
                                BrktConfidenceTier.LOW -> "0-5/5"
                                BrktConfidenceTier.MED -> "3-5/5"
                                BrktConfidenceTier.HIGH -> "4-5/5"
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (isSelected) TIER_MENU_SELECTED else Color.Transparent)
                                    .semantics { selected = isSelected }
                                    .press(choice.filterLabel) {
                                        tierMenuOpen = false
                                        onSelectTier(choice)
                                    }
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                Arrangement.SpaceBetween,
                                Alignment.CenterVertically,
                            ) {
                                Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                                    Txt(
                                        choice.filterLabel,
                                        size = 12,
                                        color = Colors.Text,
                                        weight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                    Txt(rangeDesc, size = 10.5, color = Colors.Muted)
                                }
                                Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                                    if (isConfigured) {
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(Colors.GreenBack)
                                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                            Alignment.Center,
                                        ) {
                                            Txt("Current", size = 9.5, color = Colors.Green, weight = FontWeight.SemiBold)
                                        }
                                    }
                                    if (isSelected) {
                                        IconView(Icon.Check, 12, Colors.Green, 2.5)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HeaderChip(
    label: String,
    active: Boolean,
    greenTint: Boolean,
    trailingDown: Boolean,
    contentDesc: String,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 9.dp,
    onClick: () -> Unit,
) {
    val bg = when {
        greenTint -> Colors.Green.copy(alpha = 0.10f)
        active -> VizPill
        else -> Colors.Surface
    }
    val border = when {
        greenTint -> Colors.Green.copy(alpha = 0.42f)
        active -> CHIP_ACTIVE_BORDER
        else -> CHIP_BORDER
    }
    val fg = if (active || greenTint) Colors.Text else Colors.Muted
    Row(
        modifier
            .height(30.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(7.dp))
            .semantics { selected = active }
            .press(contentDesc, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterVertically,
    ) {
        Txt(
            label,
            if (trailingDown) Modifier.weight(1f, fill = false) else Modifier,
            size = 11.5,
            color = fg,
            weight = FontWeight.SemiBold,
        )
        if (trailingDown) {
            IconView(Icon.Down, 11, if (greenTint) Colors.Green else Colors.Muted, 2.0)
        }
    }
}

@Composable
internal fun BrktPerformanceCard(
    mode: BrktPerfMode,
    gran: VisualGranularity,
    zoom: Float,
    barYZoom: BarYZoomState = remember { BarYZoomState() },
    curveSeries: CurveSeries,
    curveState: CurveInteractionState,
    curveZone: ZoneId,
    curveSameDay: Boolean,
    totalR: Double,
    curveFromLabel: String,
    curveToLabel: String,
    days: List<BrktDayBucket>,
    bars: List<BrktBarItem>,
    monthBlocks: List<BrktYearQuarterBlock>,
    dayBlocks: List<BrktMonthCalendarBlock>,
    monthHeatScale: Double,
    greenMo: Int,
    totalMo: Int,
    totalTrades: Int,
    selection: BrktVisualSelection?,
    barSource: String,
    chartHeightDp: Float = DEFAULT_CHART_HEIGHT_DP,
    onChartHeightChange: (Float) -> Unit = {},
    onMode: (BrktPerfMode) -> Unit,
    onGran: (VisualGranularity) -> Unit,
    onZoom: (Float) -> Unit,
    onSelect: (BrktVisualSelection) -> Unit,
    onSelectRange: (BrktVisualSelection.Range?) -> Unit,
    onClear: () -> Unit,
    onExpand: () -> Unit,
) {
    val animateCurveZoom = rememberCurveZoomAnimator(curveState, curveSeries.points.size)
    val animateBarZoom = rememberBarZoomAnimator(zoom, barYZoom, onZoom)
    var liveHeightDp by remember {
        mutableFloatStateOf(chartHeightDp.coerceIn(MIN_CHART_HEIGHT_DP, MAX_CHART_HEIGHT_DP))
    }
    var resizingChart by remember { mutableStateOf(false) }
    LaunchedEffect(chartHeightDp, resizingChart) {
        if (!resizingChart) {
            liveHeightDp = chartHeightDp.coerceIn(MIN_CHART_HEIGHT_DP, MAX_CHART_HEIGHT_DP)
        }
    }
    val effectiveChartHeight by animateDpAsState(
        targetValue = liveHeightDp.dp,
        animationSpec = if (resizingChart) snap() else tween(200, easing = BrktEase),
        label = "previewChartHeight",
    )

    Column(
        Modifier
            .fillMaxWidth()
            .background(Colors.Surface, RoundedCornerShape(11.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt("Performance", size = 12.5, weight = FontWeight.SemiBold)
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                BrktSegmentSwitch(
                    labels = BrktPerfMode.entries.map { it.label },
                    selectedIndex = mode.ordinal,
                    trackColor = VizSurface2,
                    thumbColor = VizPill,
                    compact = true,
                    modifier = Modifier.width(168.dp),
                    onSelect = { onMode(BrktPerfMode.entries[it]) },
                )
                BrktExpandButton(onClick = onExpand)
            }
        }
        when (mode) {
            BrktPerfMode.Curve -> {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Txt(
                        "${if (totalTrades == 0) "0.0R" else inR(totalR, 1)} across ${formatCount(totalTrades)} tr",
                        size = 11,
                        color = if (totalTrades == 0) Colors.Muted else signColor(totalR),
                        weight = FontWeight.SemiBold,
                    )
                    BrktZoomControls(
                        zoom = curveState.zoom,
                        steps = curveZoomStepsFor(curveSeries.points.size),
                        enabled = curveSeries.points.size > 2,
                        activeTarget = curveState.activeZoomTarget,
                        onZoomChange = animateCurveZoom,
                    )
                }
                Box(Modifier.fillMaxWidth().height(effectiveChartHeight)) {
                    BrktInteractiveCurveCanvas(
                        series = curveSeries,
                        totalR = totalR,
                        state = curveState,
                        zone = curveZone,
                        fromLabel = curveFromLabel,
                        toLabel = curveToLabel,
                        sameDay = curveSameDay,
                        onSelectRange = onSelectRange,
                        modifier = Modifier.fillMaxSize(),
                    )
                    BrktChartHeightBadge(
                        visible = resizingChart,
                        heightDp = liveHeightDp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 6.dp),
                    )
                }
                BrktResizableReadoutPanel(
                    chartHeightDp = liveHeightDp,
                    resizing = resizingChart,
                    onResizingChange = { resizingChart = it },
                    onHeightPreview = { liveHeightDp = it },
                    onHeightCommit = onChartHeightChange,
                ) {
                    BrktCurveReadoutCard(
                        series = curveSeries,
                        state = curveState,
                        zone = curveZone,
                        fromLabel = curveFromLabel,
                        toLabel = curveToLabel,
                        sameDay = curveSameDay,
                        onClear = onClear,
                    )
                }
                BrktHeatmapFooter(
                    hint = "Tap 2 pts, hold range, swipe Y-axis",
                    isHeatmap = false,
                    barSource = barSource,
                )
            }
            BrktPerfMode.Bars -> {
                BrktSegmentSwitch(
                    labels = listOf("Month", "Day"),
                    selectedIndex = gran.ordinal,
                    trackColor = VizSurface2,
                    thumbColor = VizPill,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = { onGran(VisualGranularity.entries[it]) },
                )
                val activeBars = bars.filter { it.trades > 0 }
                val greenCnt = activeBars.count { it.r > 1e-6 }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Txt(
                        "$greenCnt / ${activeBars.size} green",
                        size = 11,
                        color = if (activeBars.isEmpty()) Colors.Muted else Colors.Green,
                        weight = FontWeight.SemiBold,
                    )
                    BrktZoomControls(
                        zoom = zoom,
                        enabled = bars.isNotEmpty(),
                        activeTarget = barYZoom.activeZoomTarget,
                        onZoomChange = animateBarZoom,
                    )
                }
                Box(Modifier.fillMaxWidth().height(effectiveChartHeight)) {
                    BrktZoomableBarChart(
                        bars = bars,
                        isMonthGranularity = gran == VisualGranularity.Month,
                        zoom = zoom,
                        onZoomChange = onZoom,
                        selectedKey = selection?.key,
                        onSelect = onSelect,
                        modifier = Modifier.fillMaxSize(),
                        yZoomState = barYZoom,
                    )
                    BrktChartHeightBadge(
                        visible = resizingChart,
                        heightDp = liveHeightDp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 6.dp),
                    )
                }
                BrktResizableReadoutPanel(
                    chartHeightDp = liveHeightDp,
                    resizing = resizingChart,
                    onResizingChange = { resizingChart = it },
                    onHeightPreview = { liveHeightDp = it },
                    onHeightCommit = onChartHeightChange,
                ) {
                    BrktReadoutBar(
                        selection = selection,
                        emptyLabel = "Tap any bar to filter closed trades",
                        emptyTrailing = "${formatCount(totalTrades)} trades",
                        showClear = selection != null,
                        onClear = onClear,
                        useClearIcon = true,
                    )
                }
                BrktHeatmapFooter(
                    hint = "Scroll, swipe Y-axis, or pinch",
                    isHeatmap = false,
                    barSource = barSource,
                )
            }
            BrktPerfMode.Heatmap -> {
                BrktSegmentSwitch(
                    labels = listOf("Month", "Day"),
                    selectedIndex = gran.ordinal,
                    trackColor = VizSurface2,
                    thumbColor = VizPill,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = { onGran(VisualGranularity.entries[it]) },
                )
                if (gran == VisualGranularity.Month) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Txt(
                            "$greenMo / $totalMo green",
                            size = 11,
                            color = if (totalTrades == 0 || totalMo == 0) Colors.Muted else Colors.Green,
                            weight = FontWeight.SemiBold,
                        )
                        Txt("Q4 to Q1, newest first", size = 10.5, color = Colors.Muted)
                    }
                    Box(Modifier.fillMaxWidth().height(effectiveChartHeight)) {
                        BrktQuarterlyMonthHeatmap(
                            blocks = monthBlocks,
                            selectedKey = selection?.key,
                            scale = monthHeatScale,
                            onSelect = onSelect,
                            modifier = Modifier.fillMaxSize(),
                        )
                        BrktChartHeightBadge(
                            visible = resizingChart,
                            heightDp = liveHeightDp,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 6.dp),
                        )
                    }
                } else {
                    val activeDays = days.filter { it.trades > 0 }
                    val greenDays = activeDays.count { it.r > 1e-6 }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Txt(
                            "$greenDays / ${activeDays.size} green",
                            size = 11,
                            color = if (activeDays.isEmpty()) Colors.Muted else Colors.Green,
                            weight = FontWeight.SemiBold,
                        )
                        Txt("Latest week on top + Wk", size = 10.5, color = Colors.Muted)
                    }
                    Box(Modifier.fillMaxWidth().height(effectiveChartHeight)) {
                        BrktSundayDayHeatmap(
                            blocks = dayBlocks,
                            selectedKey = selection?.key,
                            scale = 4.0,
                            onSelect = onSelect,
                            modifier = Modifier.fillMaxSize(),
                        )
                        BrktChartHeightBadge(
                            visible = resizingChart,
                            heightDp = liveHeightDp,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 6.dp),
                        )
                    }
                }
                BrktResizableReadoutPanel(
                    chartHeightDp = liveHeightDp,
                    resizing = resizingChart,
                    onResizingChange = { resizingChart = it },
                    onHeightPreview = { liveHeightDp = it },
                    onHeightCommit = onChartHeightChange,
                ) {
                    BrktReadoutBar(
                        selection = selection,
                        emptyLabel = if (gran == VisualGranularity.Month) "Tap any month or Qtr to filter" else "Tap any day or Wk to filter",
                        emptyTrailing = "${formatCount(totalTrades)} trades",
                        showClear = selection != null,
                        onClear = onClear,
                        useClearIcon = true,
                    )
                }
                BrktHeatmapFooter(
                    hint = if (gran == VisualGranularity.Month) "Q4 to Q1 newest first, tap month or Qtr" else "Latest week on top, tap day or Wk",
                    isHeatmap = true,
                    barSource = barSource,
                )
            }
        }
    }
}

@Composable
internal fun BrktUnifiedExpandedOverlay(
    visible: Boolean,
    isBacktest: Boolean,
    badgeText: String?,
    mode: BrktPerfMode,
    gran: VisualGranularity,
    zoom: Float,
    barYZoom: BarYZoomState = remember { BarYZoomState() },
    curveSeries: CurveSeries,
    curveState: CurveInteractionState,
    curveZone: ZoneId,
    curveSameDay: Boolean,
    totalR: Double,
    curveFromLabel: String,
    curveToLabel: String,
    days: List<BrktDayBucket>,
    bars: List<BrktBarItem>,
    monthBlocks: List<BrktYearQuarterBlock>,
    dayBlocks: List<BrktMonthCalendarBlock>,
    monthHeatScale: Double,
    greenMo: Int,
    totalMo: Int,
    totalTrades: Int,
    selection: BrktVisualSelection?,
    barSource: String,
    chartHeightDp: Float = DEFAULT_CHART_HEIGHT_DP,
    onChartHeightChange: (Float) -> Unit = {},
    onMode: (BrktPerfMode) -> Unit,
    onGran: (VisualGranularity) -> Unit,
    onZoom: (Float) -> Unit,
    onSelect: (BrktVisualSelection) -> Unit,
    onSelectRange: (BrktVisualSelection.Range?) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
    lazyTradeTray: (LazyListScope.() -> Unit)?,
    titlePrefix: String = if (isBacktest) "Brkt3" else "Live",
    subtitleText: String? = null,
    subtitleColor: Color = Colors.Muted,
) {
    val animateCurveZoom = rememberCurveZoomAnimator(curveState, curveSeries.points.size)
    val animateBarZoom = rememberBarZoomAnimator(zoom, barYZoom, onZoom)
    val title = when (mode) {
        BrktPerfMode.Curve -> "$titlePrefix Curve"
        BrktPerfMode.Bars -> "$titlePrefix R bars"
        BrktPerfMode.Heatmap -> "$titlePrefix Heatmap"
    }
    val activeDays = days.filter { it.trades > 0 }
    val greenDays = activeDays.count { it.r > 1e-6 }
    val activeBars = bars.filter { it.trades > 0 }
    val greenBars = activeBars.count { it.r > 1e-6 }

    val metaText = when (mode) {
        BrktPerfMode.Curve -> "${if (totalTrades == 0) "0.0R" else inR(totalR, 1)} across ${formatCount(totalTrades)} trades"
        BrktPerfMode.Bars -> "$greenBars / ${activeBars.size} green"
        BrktPerfMode.Heatmap -> if (gran == VisualGranularity.Month) "$greenMo / $totalMo green" else "$greenDays / ${activeDays.size} green"
    }
    val metaColor = when (mode) {
        BrktPerfMode.Curve -> if (totalTrades == 0) Colors.Muted else signColor(totalR)
        BrktPerfMode.Bars -> if (activeBars.isEmpty()) Colors.Muted else Colors.Green
        BrktPerfMode.Heatmap -> {
            val activeCnt = if (gran == VisualGranularity.Month) totalMo else activeDays.size
            if (totalTrades == 0 || activeCnt == 0) Colors.Muted else Colors.Green
        }
    }
    val metaRight = when (mode) {
        BrktPerfMode.Curve -> null
        BrktPerfMode.Bars -> null
        BrktPerfMode.Heatmap -> if (gran == VisualGranularity.Month) "Q4 to Q1, newest first" else "Latest week on top + Wk"
    }

    BrktExpandedVisualsOverlay(
        visible = visible,
        title = title,
        badgeText = badgeText,
        subtitleText = subtitleText,
        subtitleColor = subtitleColor,
        isHeatmap = mode == BrktPerfMode.Heatmap,
        onToggleHeatmap = { onMode(if (it) BrktPerfMode.Heatmap else BrktPerfMode.Bars) },
        isDayGranularity = gran == VisualGranularity.Day,
        onToggleDay = { onGran(if (it) VisualGranularity.Day else VisualGranularity.Month) },
        onClose = onClose,
        modeLabels = BrktPerfMode.entries.map { it.label },
        selectedModeIndex = mode.ordinal,
        onSelectMode = { onMode(BrktPerfMode.entries[it]) },
        showGranularity = mode != BrktPerfMode.Curve,
        showReadout = mode != BrktPerfMode.Curve,
        customReadout = if (mode == BrktPerfMode.Curve) {
            {
                BrktCurveReadoutCard(
                    series = curveSeries,
                    state = curveState,
                    zone = curveZone,
                    fromLabel = curveFromLabel,
                    toLabel = curveToLabel,
                    sameDay = curveSameDay,
                    onClear = onClear,
                )
            }
        } else {
            null
        },
        showFooter = true,
        useClearIcon = true,
        chartHeightDp = chartHeightDp,
        onChartHeightChange = onChartHeightChange,
        metaRow = {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt(
                    metaText,
                    size = 11,
                    color = metaColor,
                    weight = FontWeight.SemiBold,
                )
                if (metaRight != null) {
                    Txt(metaRight, size = 10.5, color = Colors.Muted)
                } else if (mode == BrktPerfMode.Curve) {
                    BrktZoomControls(
                        zoom = curveState.zoom,
                        steps = curveZoomStepsFor(curveSeries.points.size),
                        enabled = curveSeries.points.size > 2,
                        activeTarget = curveState.activeZoomTarget,
                        onZoomChange = animateCurveZoom,
                    )
                } else {
                    BrktZoomControls(
                        zoom = zoom,
                        enabled = bars.isNotEmpty(),
                        activeTarget = barYZoom.activeZoomTarget,
                        onZoomChange = animateBarZoom,
                    )
                }
            }
        },
        selection = selection,
        emptyReadoutLabel = when {
            mode == BrktPerfMode.Bars -> "Tap any bar to inspect trades"
            gran == VisualGranularity.Month -> "Tap any month or Qtr to inspect trades"
            else -> "Tap any day or Wk to inspect trades"
        },
        emptyReadoutTrailing = "${formatCount(totalTrades)} trades",
        showClearFilter = selection != null,
        onClearFilter = onClear,
        footerHint = when {
            mode == BrktPerfMode.Curve -> "Tap 2 pts, hold range, swipe Y-axis"
            mode == BrktPerfMode.Bars -> "Scroll, swipe Y-axis, or pinch"
            gran == VisualGranularity.Month -> "Q4 to Q1 newest first, tap month or Qtr"
            else -> "Latest week on top, tap day or Wk"
        },
        barSource = barSource,
        lazyTradeTray = lazyTradeTray,
    ) { viewportModifier ->
        when (mode) {
            BrktPerfMode.Curve -> {
                BrktInteractiveCurveCanvas(
                    series = curveSeries,
                    totalR = totalR,
                    state = curveState,
                    zone = curveZone,
                    fromLabel = curveFromLabel,
                    toLabel = curveToLabel,
                    sameDay = curveSameDay,
                    onSelectRange = onSelectRange,
                    modifier = viewportModifier,
                )
            }
            BrktPerfMode.Bars -> {
                BrktZoomableBarChart(
                    bars = bars,
                    isMonthGranularity = gran == VisualGranularity.Month,
                    zoom = zoom,
                    onZoomChange = onZoom,
                    selectedKey = selection?.key,
                    onSelect = onSelect,
                    modifier = viewportModifier,
                    yZoomState = barYZoom,
                )
            }
            BrktPerfMode.Heatmap -> {
                if (gran == VisualGranularity.Month) {
                    BrktQuarterlyMonthHeatmap(
                        blocks = monthBlocks,
                        selectedKey = selection?.key,
                        scale = monthHeatScale,
                        onSelect = onSelect,
                        modifier = viewportModifier,
                    )
                } else {
                    BrktSundayDayHeatmap(
                        blocks = dayBlocks,
                        selectedKey = selection?.key,
                        scale = 4.0,
                        onSelect = onSelect,
                        modifier = viewportModifier,
                    )
                }
            }
        }
    }
}

internal data class BrktKpiSections(
    val primary: List<BrktKpiTile>,
    val extraRows: List<List<BrktKpiTile>>,
)

internal fun buildAnalyticsKpiSections(
    analytics: ResultsAnalytics,
    avgHoldMs: Long?,
    deepestDropSignedR: Double,
    greenMo: Int,
    totalMo: Int,
    greenYr: Int,
    totalYr: Int,
    cagrMode: CagrMetricMode,
    onSelectCagrMode: (CagrMetricMode) -> Unit,
    trailingRow: List<BrktKpiTile>? = null,
): BrktKpiSections {
    val hasTrades = analytics.trades > 0
    val avgR = if (hasTrades) analytics.totalR / analytics.trades else 0.0
    val avgHold = if (hasTrades) avgHoldMs?.let(::duration) ?: "-" else "-"
    val tradesPerWeek = if (hasTrades && analytics.spanDays >= 7.0) {
        String.format(Locale.US, "%.1f", analytics.trades / (analytics.spanDays / 7.0))
    } else {
        "-"
    }

    val sharpeMetric = analytics.formatSharpe()
    val paceMetric = analytics.evaluatePace(cagrMode)
    val calmarMetric = analytics.formatCalmar()

    val cagrOptions = CagrMetricMode.entries.map { mode ->
        val preview = analytics.evaluatePace(mode)
        BrktKpiOption(
            key = mode.key,
            label = mode.menuLabel,
            previewValue = preview.text,
            previewColor = metricToneColor(preview.tone),
            selected = mode == cagrMode,
            onSelect = { onSelectCagrMode(mode) },
        )
    }

    val primary = listOf(
        BrktKpiTile("Avg R / trade", if (hasTrades) inR(avgR, 2) else "-", if (hasTrades) signColor(avgR) else Colors.Muted),
        BrktKpiTile("Avg hold", avgHold, if (avgHold == "-") Colors.Muted else Colors.Text),
        BrktKpiTile("Trades / week", tradesPerWeek, if (tradesPerWeek == "-") Colors.Muted else Colors.Text),
        BrktKpiTile("Sharpe", sharpeMetric.text, metricToneColor(sharpeMetric.tone)),
        BrktKpiTile(
            name = cagrMode.tileLabel,
            value = paceMetric.text,
            valueColor = metricToneColor(paceMetric.tone),
            dropdownOptions = cagrOptions,
            dropdownContentDesc = "Return pace metric, ${cagrMode.menuLabel}",
        ),
        BrktKpiTile("Calmar", calmarMetric.text, metricToneColor(calmarMetric.tone)),
    )

    val dayWrPct = analytics.dayWrPct
    val showMonths = hasTrades && analytics.spanDays >= 28.0 && totalMo > 0
    val showYears = hasTrades && analytics.spanDays >= 180.0 && totalYr > 0
    val row3 = listOf(
        BrktKpiTile(
            "Day WR",
            dayWrPct?.let { "$it%" } ?: "-",
            when {
                dayWrPct == null -> Colors.Muted
                dayWrPct >= 50 -> Colors.Green
                else -> Colors.Text
            },
        ),
        BrktKpiTile(
            "Green months",
            if (showMonths) "$greenMo / $totalMo" else "-",
            if (showMonths) Colors.Green else Colors.Muted,
        ),
        BrktKpiTile(
            "Green years",
            if (showYears) "$greenYr / $totalYr" else "-",
            if (showYears) Colors.Green else Colors.Muted,
        ),
    )

    val lastLoseText: String
    val lastLoseColor: Color
    when (val state = analytics.lastLoseStreak) {
        LastLoseStreakState.None -> {
            lastLoseText = "-"
            lastLoseColor = Colors.Muted
        }
        LastLoseStreakState.Active -> {
            lastLoseText = "Active"
            lastLoseColor = Colors.Red
        }
        is LastLoseStreakState.Elapsed -> {
            lastLoseText = formatAnalyticsDuration(state.durationMs)
            lastLoseColor = Colors.Text
        }
    }
    val maxLoseStreak = analytics.maxLoseStreak
    val maxLosingDays = analytics.maxLosingDays
    val row4 = listOf(
        BrktKpiTile("Last lose streak", lastLoseText, lastLoseColor),
        BrktKpiTile(
            "Max lose streak",
            if (hasTrades && maxLoseStreak != null) "$maxLoseStreak" else "-",
            if (hasTrades && maxLoseStreak != null) Colors.Text else Colors.Muted,
        ),
        BrktKpiTile(
            "Max losing days",
            if (maxLosingDays != null) "${maxLosingDays}d" else "-",
            if (maxLosingDays != null) Colors.Text else Colors.Muted,
        ),
    )

    val maxUw = analytics.maxUnderwaterMs
    val avgUw = analytics.avgUnderwaterMs
    val row5 = listOf(
        BrktKpiTile(
            "Deepest drop",
            if (hasTrades) inR(deepestDropSignedR, 1) else "-",
            if (hasTrades) Colors.Text else Colors.Muted,
        ),
        BrktKpiTile(
            "Max underwater",
            maxUw?.let(::formatAnalyticsDuration) ?: "-",
            if (maxUw != null) Colors.Text else Colors.Muted,
        ),
        BrktKpiTile(
            "Avg underwater",
            avgUw?.let(::formatAnalyticsDuration) ?: "-",
            if (avgUw != null) Colors.Text else Colors.Muted,
        ),
    )

    val extraRows = buildList {
        add(row3)
        add(row4)
        add(row5)
        if (trailingRow != null) add(trailingRow)
    }
    return BrktKpiSections(primary = primary, extraRows = extraRows)
}

private fun buildBlendedKpiSections(
    blended: BlendedResultsView,
    span: BrktSpan,
    now: Long,
    accountAllFromMs: Long?,
    liveDays: List<BrktDayBucket>,
    greenMo: Int,
    totalMo: Int,
    greenYr: Int,
    totalYr: Int,
    cagrMode: CagrMetricMode,
    onSelectCagrMode: (CagrMetricMode) -> Unit,
): BrktKpiSections {
    val hasTrades = blended.trades > 0
    val avgHoldMs = if (hasTrades) {
        blended.avgHoldMs ?: blended.recent
            .mapNotNull { tr -> tr.openedAt?.let { (tr.time - it).coerceAtLeast(0L) } }
            .takeIf { it.isNotEmpty() }
            ?.average()
            ?.toLong()
    } else {
        null
    }
    val maxSpanDays = when (span) {
        BrktSpan.Day -> 1.0
        BrktSpan.Week -> 7.0
        BrktSpan.Month -> 30.0
        BrktSpan.All -> null
    }
    val spanDays = computeLiveSpanDays(
        hasTrades = hasTrades,
        periodFromMs = blended.from,
        accountAllFromMs = accountAllFromMs,
        nowMs = now,
        maxSpanDays = maxSpanDays,
    )
    val (tradeSeq, hasExact) = extractLiveAnalyticsTrades(
        trades = blended.trades,
        curvePoints = blended.curvePoints,
        curve = blended.curve,
    )
    val spanEndMs = maxOf(now, tradeSeq.lastOrNull()?.timeMs ?: now)
    val analytics = computeResultsAnalytics(
        trades = blended.trades,
        totalR = blended.r,
        maxDdAbs = abs(blended.deepestDrop),
        fallbackLosingStreak = blended.losingStreak,
        daily = liveDays,
        spanDays = spanDays,
        spanEndMs = spanEndMs,
        tradeSeq = tradeSeq,
        hasExactTimestamps = hasExact,
    )
    val hasBotFees = blended.feesUsdt != null || blended.fundingUsdt != null
    val feeFund = (blended.feesUsdt ?: 0.0) + (blended.fundingUsdt ?: 0.0)
    val vsPaper = blended.vsPaperR
    val botRow = listOf(
        BrktKpiTile("vs Paper", vsPaper?.let { inR(it, 2) } ?: "-", vsPaper?.let(::signColor) ?: Colors.Muted),
        BrktKpiTile(
            "Fees + fund",
            if (hasBotFees) "${signed(feeFund, 2)} USDT" else "-",
            when {
                !hasBotFees -> Colors.Muted
                feeFund < 0 -> Colors.Red
                else -> Colors.Text
            },
        ),
        BrktKpiTile(
            "Skipped",
            if (blended.skippedCount > 0) "${blended.skippedCount}" else "-",
            if (blended.skippedCount > 0) Colors.Text else Colors.Muted,
        ),
    )
    return buildAnalyticsKpiSections(
        analytics = analytics,
        avgHoldMs = avgHoldMs,
        deepestDropSignedR = blended.deepestDrop,
        greenMo = greenMo,
        totalMo = totalMo,
        greenYr = greenYr,
        totalYr = totalYr,
        cagrMode = cagrMode,
        onSelectCagrMode = onSelectCagrMode,
        trailingRow = botRow,
    )
}

private fun buildBacktestKpiSections(
    stats: BrktBacktestStats,
    cagrMode: CagrMetricMode,
    onSelectCagrMode: (CagrMetricMode) -> Unit,
): BrktKpiSections {
    val closedAnalytics = stats.closedTrades.map {
        AnalyticsTrade(timeMs = it.closedAt, deltaR = it.netR, won = it.won)
    }
    val (tradeSeq, hasExact) = extractBacktestAnalyticsTrades(
        trades = stats.trades,
        closedTrades = closedAnalytics,
        curvePoints = stats.curvePoints,
        curve = stats.curve,
    )
    val endOfDayMs = stats.endDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val spanEndMs = maxOf(endOfDayMs, tradeSeq.lastOrNull()?.timeMs ?: endOfDayMs)
    val analytics = computeResultsAnalytics(
        trades = stats.trades,
        totalR = stats.totalR,
        maxDdAbs = stats.maxDd,
        fallbackLosingStreak = stats.losingStreak,
        daily = stats.days,
        spanDays = stats.spanDays.toDouble(),
        spanEndMs = spanEndMs,
        tradeSeq = tradeSeq,
        hasExactTimestamps = hasExact,
    )
    val botRow = listOf(
        BrktKpiTile("vs Paper", "-", Colors.Muted),
        BrktKpiTile("Fees + fund", "-", Colors.Muted),
        BrktKpiTile("Skipped", "-", Colors.Muted),
    )
    return buildAnalyticsKpiSections(
        analytics = analytics,
        avgHoldMs = stats.avgHoldMs,
        deepestDropSignedR = -stats.maxDd,
        greenMo = stats.greenMonths,
        totalMo = stats.totalMonths,
        greenYr = stats.greenYears,
        totalYr = stats.totalYears,
        cagrMode = cagrMode,
        onSelectCagrMode = onSelectCagrMode,
        trailingRow = botRow,
    )
}

@Composable
internal fun BrktExpandableKpiGrid(
    sections: BrktKpiSections,
    expanded: Boolean,
    animKey: String,
    onToggle: () -> Unit,
) {
    val chevronRot = animatedChevronRotation(expanded)
    val cachedByKey = remember { LinkedHashMap<String, BrktKpiSections>(4) }
    cachedByKey[animKey] = sections
    while (cachedByKey.size > 4) {
        val it = cachedByKey.entries.iterator()
        it.next()
        it.remove()
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Crossfade(
            targetState = animKey,
            animationSpec = tween(160),
            label = "kpiGridFade",
        ) { shownKey ->
            val shown = if (shownKey == animKey) sections else (cachedByKey[shownKey] ?: sections)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BrktKpiGrid(shown.primary, dismissKey = animKey)
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically(tween(240, easing = BrktEase)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(200, easing = BrktEase)) + fadeOut(tween(140)),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (row in shown.extraRows) {
                            Row(
                                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                Arrangement.spacedBy(6.dp),
                            ) {
                                for (tile in row) {
                                    BrktTile(
                                        tile = tile,
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                        compact = true,
                                        dismissKey = animKey,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(7.dp))
                .background(Colors.Surface)
                .press(if (expanded) "Less stats" else "More stats", onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            Arrangement.Center,
            Alignment.CenterVertically,
        ) {
            Txt(
                if (expanded) "Less stats" else "More stats",
                size = 11,
                color = Colors.Muted,
                weight = FontWeight.Medium,
            )
            IconView(
                Icon.Down,
                11,
                Colors.Muted,
                2.0,
                Modifier.padding(start = 4.dp).graphicsLayer { rotationZ = chevronRot },
            )
        }
    }
}

@Composable
internal fun BrktEmptyStatusBanner(
    title: String,
    ctaLabel: String,
    onCta: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Colors.Surface)
            .border(1.dp, Colors.Line, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Txt(title, Modifier.weight(1f).padding(end = 8.dp), size = 12, color = Colors.Muted, weight = FontWeight.Medium)
        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(VizPill)
                .press(ctaLabel, onClick = onCta)
                .padding(horizontal = 9.dp, vertical = 4.dp),
            Alignment.Center,
        ) {
            Txt(ctaLabel, size = 11, color = Colors.Text, weight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun BrktKpiGrid(tiles: List<BrktKpiTile>, dismissKey: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in tiles.chunked(3)) {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                Arrangement.spacedBy(6.dp),
            ) {
                for (tile in row) {
                    BrktTile(
                        tile = tile,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        compact = true,
                        dismissKey = dismissKey,
                    )
                }
            }
        }
    }
}

@Composable
internal fun BrktClosedTradesHeader(count: Int, selectedLabel: String?) {
    Box(Modifier.fillMaxWidth().height(1.dp).lineBelow())
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Txt("Closed trades", size = 12, color = Colors.Text, weight = FontWeight.SemiBold)
        val right = if (selectedLabel != null) {
            "$selectedLabel (${formatCount(count)})"
        } else {
            "${formatCount(count)} shown"
        }
        Txt(right, size = 11.5, color = Colors.Muted)
    }
}

private fun LazyListScope.brktGroupedBlendedTradeItems(
    grouped: List<BrktGroupedItem<BlendedTrade>>,
    showOriginBadges: Boolean,
    now: Long,
    useUtc: Boolean,
    onSelectTrade: (BlendedTrade) -> Unit,
) {
    items(grouped, key = { it.key }) { entry ->
        when (entry) {
            is BrktGroupedItem.Header -> BrktMonthSeparator(entry.label)
            is BrktGroupedItem.Entry -> {
                val trade = entry.item
                BrktUnifiedTradeRow(
                    won = trade.won,
                    primaryLabel = symbolText(trade.symbol),
                    side = trade.side,
                    confidenceTier = trade.confidenceTier,
                    confidenceScore = trade.confidenceScore,
                    slPct = trade.slPct,
                    timestampText = brktRowTimestamp(
                        trade.time,
                        now,
                        useUtc = useUtc,
                        compact = showOriginBadges || trade.modifier != null,
                    ),
                    r = trade.r,
                    durationText = trade.openedAt?.let { duration((trade.time - it).coerceAtLeast(0L)) },
                    showDivider = entry.showDivider,
                    originTag = if (showOriginBadges) trade.origin else null,
                    modifierTag = trade.modifier,
                    onClick = { onSelectTrade(trade) },
                )
            }
        }
    }
}

private fun LazyListScope.brktGroupedBacktestTradeItems(
    grouped: List<BrktGroupedItem<BrktBacktestTrade>>,
    now: Long,
    onSelectTrade: (BrktBacktestTrade) -> Unit,
) {
    items(grouped, key = { it.key }) { entry ->
        when (entry) {
            is BrktGroupedItem.Header -> BrktMonthSeparator(entry.label)
            is BrktGroupedItem.Entry -> {
                val trade = entry.item
                BrktUnifiedTradeRow(
                    won = trade.won,
                    primaryLabel = symbolText(trade.symbol),
                    side = trade.side,
                    confidenceTier = trade.tier,
                    confidenceScore = trade.score,
                    slPct = trade.slPct,
                    timestampText = brktRowTimestamp(trade.closedAt, now, useUtc = true),
                    r = trade.netR,
                    durationText = duration(trade.holdMs),
                    showDivider = entry.showDivider,
                    onClick = { onSelectTrade(trade) },
                )
            }
        }
    }
}

@Composable
private fun BrktSpanPicker(current: BrktSpan, onPick: (BrktSpan) -> Unit) {
    BrktSegmentSwitch(
        labels = BrktSpan.entries.map { it.name },
        selectedIndex = BrktSpan.entries.indexOf(current),
        trackColor = Colors.Surface,
        thumbColor = Colors.Selected,
        modifier = Modifier.fillMaxWidth(),
        trackHeight = 44.dp,
        trackPad = 4.dp,
        textSize = 13.0,
        itemRole = Role.Tab,
        contentDescOf = null,
    ) { idx ->
        onPick(BrktSpan.entries[idx])
    }
}

@Composable
private fun BrktLiveHeroTotals(blended: BlendedResultsView, breakEven: Double) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        val hasTrades = blended.trades > 0
        val total = Count(blended.won, blended.trades)
        val (_, verdict) = brktWinVerdictOf(blended.won, blended.trades, breakEven)
        Column {
            Txt("Win rate", size = 12, color = Colors.Muted)
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                BigText(if (hasTrades) wholePct(total.rate) else "-", if (hasTrades) Colors.Text else Colors.Muted)
                Box(
                    Modifier
                        .background(verdict.bg, RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    Alignment.Center,
                ) { Txt(verdict.badge, size = 11, color = verdict.fg, weight = FontWeight.SemiBold) }
            }
            val hint = if (hasTrades && blended.trades < RESULTS_FEW_TRADES) ", too few to judge" else ""
            Txt("${blended.won} of ${blended.trades} won$hint", size = 12, color = Colors.Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Txt("After fees", size = 12, color = Colors.Muted)
            BigText(if (hasTrades) inR(blended.r) else "0.0R", if (hasTrades) signColor(blended.r) else Colors.Muted)
            val moneyLine = if (blended.source == BrktResultsSource.DEMO || blended.source == BrktResultsSource.LIVE) {
                if (hasTrades) "${signed(blended.dollars, 2)} USDT" else "0.00 USDT"
            } else {
                val risk = blended.riskHint?.let { " (1R = ${money(it, plus = false)})" }.orEmpty()
                (if (hasTrades) money(blended.dollars) else "$0.00") + risk
            }
            Txt(moneyLine, size = 12, color = Colors.Muted)
        }
    }

@Composable
private fun BrktBacktestHeroTotals(
    stats: BrktBacktestStats,
    preset: BrktPreset,
    breakEven: Double,
) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
    val hasTrades = stats.trades > 0
    val (_, verdict) = brktWinVerdictOf(stats.wins, stats.trades, breakEven)
    val badgeText = if (stats.trades >= RESULTS_FEW_TRADES && verdict.badge.startsWith("Above")) {
        "Above ${preset.breakEvenPct}%"
    } else {
        verdict.badge
    }
    Column {
        Txt("Win rate", size = 11.5, color = Colors.Muted)
        Row(Modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            BigText(if (hasTrades) wholePct(stats.winRate) else "-", if (hasTrades) Colors.Text else Colors.Muted)
            Box(
                Modifier
                    .background(verdict.bg, RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                Alignment.Center,
            ) { Txt(badgeText, size = 10.5, color = verdict.fg, weight = FontWeight.SemiBold) }
        }
        Txt("${formatCount(stats.wins)} of ${formatCount(stats.trades)} won", size = 11.5, color = Colors.Muted)
    }
    Column(horizontalAlignment = Alignment.End) {
        val spanTag = when {
            stats.spanDays >= 360L -> "${stats.totalYears}y"
            stats.spanDays >= 60L -> "${stats.totalMonths}mo"
            else -> "${stats.spanDays}d"
        }
        Txt("After fees ($spanTag)", size = 11.5, color = Colors.Muted)
        BigText(if (hasTrades) inR(stats.totalR, 1) else "0.0R", if (hasTrades) signColor(stats.totalR) else Colors.Muted)
        val sub = when {
            !hasTrades -> "-"
            stats.spanDays >= 30L -> "${inR(stats.rPerMonth, 1)}/mo, ${inR(stats.rPerYear, 1)}/yr"
            else -> "${inR(stats.rPerTrade, 2)}/trade"
        }
        Txt(sub, size = 11.5, color = Colors.Muted)
    }
}

@Composable
internal fun BigText(text: String, color: Color) =
    Txt(text, Modifier.height(30.dp).wrapContentHeight(unbounded = true), 25, color, FontWeight.SemiBold)

@Composable
private fun BrktTile(
    tile: BrktKpiTile,
    modifier: Modifier,
    compact: Boolean = false,
    dismissKey: String = "",
) {
    val animatedColor by animateColorAsState(
        targetValue = tile.valueColor,
        animationSpec = tween(180),
        label = "kpiValueColor",
    )
    val options = tile.dropdownOptions
    if (options == null) {
        Column(
            modifier
                .background(Colors.Surface, RoundedCornerShape(8.dp))
                .padding(horizontal = if (compact) 7.dp else 10.dp, vertical = if (compact) 6.dp else 8.dp),
        ) {
            Txt(tile.name, size = if (compact) 10.0 else 12.0, color = Colors.Muted)
            Txt(tile.value, size = if (compact) 13.0 else 14.0, color = animatedColor, weight = FontWeight.SemiBold)
        }
        return
    }

    var menuOpen by remember { mutableStateOf(false) }
    var tileHeightPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(dismissKey) { menuOpen = false }
    val chevronRot = animatedChevronRotation(menuOpen)
    val density = LocalDensity.current
    val popupOffset = if (tileHeightPx > 0) {
        with(density) { tileHeightPx.toDp() } + 4.dp
    } else {
        50.dp
    }

    Box(modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .onSizeChanged { tileHeightPx = it.height }
                .clip(RoundedCornerShape(8.dp))
                .background(Colors.Surface)
                .border(
                    1.dp,
                    if (menuOpen) Colors.Green else Color(0xFF262C38),
                    RoundedCornerShape(8.dp),
                )
                .press(tile.dropdownContentDesc ?: tile.name) { menuOpen = !menuOpen }
                .padding(horizontal = if (compact) 7.dp else 10.dp, vertical = if (compact) 6.dp else 8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                Arrangement.spacedBy(3.dp),
                Alignment.CenterVertically,
            ) {
                Txt(
                    tile.name,
                    Modifier.weight(1f, fill = false),
                    size = if (compact) 10.0 else 12.0,
                    color = Colors.Muted,
                )
                IconView(
                    Icon.Down,
                    9,
                    Colors.Muted,
                    2.0,
                    Modifier.graphicsLayer { rotationZ = chevronRot },
                )
            }
            Txt(tile.value, size = if (compact) 13.0 else 14.0, color = animatedColor, weight = FontWeight.SemiBold)
        }
        AnimatedDropdownPopup(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            alignment = Alignment.TopCenter,
            yOffset = popupOffset,
        ) {
            Column(
                Modifier
                    .width(214.dp)
                    .shadow(16.dp, RoundedCornerShape(11.dp))
                    .clip(RoundedCornerShape(11.dp))
                    .background(TIER_MENU_BG)
                    .border(1.dp, TIER_MENU_BORDER, RoundedCornerShape(11.dp))
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (opt in options) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (opt.selected) TIER_MENU_SELECTED else Color.Transparent)
                            .semantics { selected = opt.selected }
                            .press(opt.label) {
                                menuOpen = false
                                opt.onSelect()
                            }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Txt(
                            opt.label,
                            Modifier.weight(1f).padding(end = 6.dp),
                            size = 11.5,
                            color = Colors.Text,
                            weight = if (opt.selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                        Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                            Txt(
                                opt.previewValue,
                                size = 11.5,
                                color = opt.previewColor,
                                weight = FontWeight.SemiBold,
                            )
                            if (opt.selected) {
                                IconView(Icon.Check, 12, Colors.Green, 2.5)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrktConfidenceAudit(
    tiers: BrktTierBreakdown,
    minConfidence: BrktConfidenceTier,
    breakEven: Double,
) = Column {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Txt("By confidence", size = 12, color = Colors.Text, weight = FontWeight.SemiBold)
        Txt("365d all tiers", size = 12, color = Colors.Muted)
    }
    val rows = listOf(
        Triple("High (4-5/5)", Count(tiers.high.won, tiers.high.trades), BrktConfidenceTier.HIGH),
        Triple("Med (3/5)", Count(tiers.med.won, tiers.med.trades), BrktConfidenceTier.MED),
        Triple("Low (0-2/5)", Count(tiers.low.won, tiers.low.trades), BrktConfidenceTier.LOW),
    )
    for ((name, count, tier) in rows) {
        val tone = if (tier.meets(minConfidence)) Colors.Text else Colors.Muted
        BrktSplit(name, count, breakEven, nameColor = tone, rateColor = tone)
    }
}

@Composable
internal fun BrktSplit(
    name: String,
    count: Count,
    breakEven: Double,
    nameColor: Color = Colors.Text,
    rateColor: Color = Colors.Text,
) {
    Row(Modifier.fillMaxWidth().height(30.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Txt(name, Modifier.width(104.dp), 13, color = nameColor)
        BrktRateBar(count, breakEven, Modifier.weight(1f).height(6.dp))
        Txt("${count.won}/${count.trades}", Modifier.width(62.dp), 13, Colors.Muted, align = TextAlign.End)
        val rate = if (count.trades == 0) "-" else wholePct(count.rate)
        Txt(rate, Modifier.width(38.dp), 13, color = rateColor, weight = FontWeight.SemiBold, align = TextAlign.End)
    }
}
