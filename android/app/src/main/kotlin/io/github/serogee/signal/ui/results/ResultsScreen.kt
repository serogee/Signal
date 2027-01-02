package io.github.serogee.signal.ui.results

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BrktDayBucket
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.ClosedTrade
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.HealthWindow
import io.github.serogee.signal.data.Period
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Results
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.data.V5BacktestData
import io.github.serogee.signal.data.V5BacktestDelta
import io.github.serogee.signal.data.V5BacktestList
import io.github.serogee.signal.data.V5BacktestStats
import io.github.serogee.signal.data.V5BacktestTrade
import io.github.serogee.signal.data.V5_BACKTEST_END
import io.github.serogee.signal.data.V5_BACKTEST_START
import io.github.serogee.signal.data.brktGreenMonths
import io.github.serogee.signal.data.brktGreenYears
import io.github.serogee.signal.data.brktGroupByMonthBars
import io.github.serogee.signal.data.brktGroupBySundayCalendar
import io.github.serogee.signal.data.brktGroupByYearQuarters
import io.github.serogee.signal.data.brktLiveDayBuckets
import io.github.serogee.signal.data.computeStrategyHealth
import io.github.serogee.signal.data.defaultHealthWindow
import io.github.serogee.signal.data.mergeV5Backtest
import io.github.serogee.signal.data.sliceV5Backtest
import io.github.serogee.signal.data.toHealthBaseline
import io.github.serogee.signal.data.toHealthTrade
import io.github.serogee.signal.ui.AnimatedDropdownPopup
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.StrategyTitleBar
import io.github.serogee.signal.ui.animatedChevronRotation
import io.github.serogee.signal.ui.brkt.BacktestRangePickerSheet
import io.github.serogee.signal.ui.brkt.BarYZoomState
import io.github.serogee.signal.ui.brkt.BigText
import io.github.serogee.signal.ui.brkt.BrktBacktestRange
import io.github.serogee.signal.ui.brkt.BrktBarItem
import io.github.serogee.signal.ui.brkt.BrktClosedTradesHeader
import io.github.serogee.signal.ui.brkt.BrktEase
import io.github.serogee.signal.ui.brkt.BrktEmptyStatusBanner
import io.github.serogee.signal.ui.brkt.BrktExpandableKpiGrid
import io.github.serogee.signal.ui.brkt.BrktGroupedItem
import io.github.serogee.signal.ui.brkt.BrktKpiSections
import io.github.serogee.signal.ui.brkt.BrktKpiTile
import io.github.serogee.signal.ui.brkt.BrktMonthSeparator
import io.github.serogee.signal.ui.brkt.BrktPerfMode
import io.github.serogee.signal.ui.brkt.BrktPerformanceCard
import io.github.serogee.signal.ui.brkt.BrktRangePreset
import io.github.serogee.signal.ui.brkt.BrktSegmentSwitch
import io.github.serogee.signal.ui.brkt.BrktSlidingSwitch
import io.github.serogee.signal.ui.brkt.BrktSplit
import io.github.serogee.signal.ui.brkt.BrktTradeSnapshot
import io.github.serogee.signal.ui.brkt.BrktTradeSnapshotSheet
import io.github.serogee.signal.ui.brkt.BrktUnifiedExpandedOverlay
import io.github.serogee.signal.ui.brkt.BrktUnifiedTradeRow
import io.github.serogee.signal.ui.brkt.BrktVisualSelection
import io.github.serogee.signal.ui.brkt.BrktWinRangeSection
import io.github.serogee.signal.ui.brkt.CurveInteractionState
import io.github.serogee.signal.ui.brkt.HeaderChip
import io.github.serogee.signal.ui.brkt.RESULTS_FEW_TRADES
import io.github.serogee.signal.ui.brkt.StrategyHealthCard
import io.github.serogee.signal.ui.brkt.VisualGranularity
import io.github.serogee.signal.ui.brkt.brktPanelPalette
import io.github.serogee.signal.ui.brkt.brktRowTimestamp
import io.github.serogee.signal.ui.brkt.brktWinVerdictOf
import io.github.serogee.signal.ui.brkt.brktYearMonthOf
import io.github.serogee.signal.ui.brkt.buildCurveSeries
import io.github.serogee.signal.ui.brkt.resolveUpdatedPeriodSelection
import io.github.serogee.signal.ui.brkt.sliceNewestFirstByCurveRange
import io.github.serogee.signal.ui.brkt.formatRangeEndpoint
import io.github.serogee.signal.ui.brkt.groupByBrktMonth
import io.github.serogee.signal.ui.brkt.monthShort
import io.github.serogee.signal.ui.brkt.toSnapshot
import io.github.serogee.signal.ui.dayOf
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.settings.short
import io.github.serogee.signal.ui.shortTime
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs

enum class Span(val of: (Results) -> Period) {
    Day({ it.day }),
    Week({ it.week }),
    Month({ it.month }),
    All({ it.all }),
}

private const val V5_BACKTEST_BREAK_EVEN = 0.34768211920529807
private const val DAY_MS = 86_400_000.0
private const val DAYS_PER_MONTH = 30.4375
private val LIST_MENU_BG = Color(0xFF141820)
private val LIST_MENU_BORDER = Color(0xFF2A3140)
private val LIST_MENU_SELECTED = Color(0xFF1B2230)

private val Count.rate get() = if (trades == 0) 0.0 else won.toDouble() / trades
private val Period.total get() = Count(won, trades)

private fun inR(value: Double, digits: Int = 1) = signed(value, digits) + "R"
private fun sign(value: Double) = if (value < 0) Colors.Red else Colors.Green
private fun whole(share: Double) = percent(share, 0, plus = false)
private fun formatCount(value: Int) = String.format(Locale.US, "%,d", value)

/** −$1.20 */
private fun money(value: Double, plus: Boolean = true): String =
    signed(value, 2, plus).let { if (it[0].isDigit()) "$$it" else "${it[0]}$${it.drop(1)}" }

private fun dateInZone(timeMillis: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(timeMillis).atZone(zone).toLocalDate()

/**
 * Derives daily buckets from [period.recent] in [zone] whenever [period.recent] covers all trades in the period
 * (<= 200 trades), ensuring chart taps match the displayed timezone. Falls back to V5 server-local [period.daily]
 * only when [period.trades] exceeds the recent window.
 */
private fun liveBucketsOf(period: Period, zone: ZoneId): Pair<List<BrktDayBucket>, Boolean> {
    if (period.recent.isNotEmpty() && period.recent.size == period.trades) {
        val buckets = period.recent
            .groupBy { dateInZone(it.time, zone) }
            .entries
            .sortedBy { it.key }
            .map { (date, list) ->
                BrktDayBucket(
                    date = date,
                    r = list.sumOf { it.r },
                    won = list.count { it.won },
                    lost = list.count { !it.won },
                )
            }
        return buckets to false
    }
    if (period.daily.isNotEmpty()) return brktLiveDayBuckets(period.daily) to true
    if (period.recent.isEmpty()) return emptyList<BrktDayBucket>() to false
    val buckets = period.recent
        .groupBy { dateInZone(it.time, zone) }
        .entries
        .sortedBy { it.key }
        .map { (date, list) ->
            BrktDayBucket(
                date = date,
                r = list.sumOf { it.r },
                won = list.count { it.won },
                lost = list.count { !it.won },
            )
        }
    return buckets to false
}

private fun barsOf(
    days: List<BrktDayBucket>,
    gran: VisualGranularity,
    fillMonthGaps: Boolean,
): List<BrktBarItem> =
    if (gran == VisualGranularity.Month) {
        brktGroupByMonthBars(days, fillGaps = fillMonthGaps).map { m ->
            BrktBarItem(
                key = m.yearMonth.toString(),
                shortLabel = if (m.yearMonth.monthValue == 1) "${m.yearMonth.year}" else monthShort(m.yearMonth.monthValue),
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
 * V5 Results screen unified with Brkt3 Results: top-right Live | Backtest switch,
 * 95% Wilson true range bar, Forward Health (Backtest only), shared Curve | Bars | Heatmap
 * performance card with 3-way Expand, custom date Range Picker, monthly-separated closed trades,
 * and on-demand V5 trade snapshots (auto 1m/5m/15m candles).
 */
@Composable
fun ResultsScreen(
    results: Read<Results>?,
    now: Long,
    start: Span = Span.Month,
    strategy: Strategy? = null,
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
    settings: Settings = Settings(),
    initialBacktest: Boolean = false,
    backtestDelta: V5BacktestDelta? = null,
    timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
    loadSnapshotCandles: suspend (symbol: String, interval: String, startTime: Long, endTime: Long) -> List<Candle> =
        { _, _, _, _ -> emptyList() },
) {
    var showBacktest by rememberSaveable { mutableStateOf(initialBacktest) }
    val value = results?.value
    val titleBar: @Composable () -> Unit = {
        StrategyTitleBar("Results", strategy, active = strategyActive, onSwitch = onSwitchStrategy) {
            BrktSlidingSwitch(
                firstLabel = "Live",
                secondLabel = "Backtest",
                selectedSecond = showBacktest,
                palette = brktPanelPalette(1f),
                compact = true,
                tapAnywhereFlips = true,
                modifier = Modifier.width(132.dp),
                onSelectSecond = { showBacktest = it },
            )
        }
    }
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
            label = "v5ResultsMode",
        ) { backtest ->
            if (backtest) {
                V5BacktestResultsSection(
                    defaultList = V5BacktestList.forSpikeCoins(settings.spikeCoins),
                    backtestDelta = backtestDelta,
                    customRef = value != null && value.backtest == null,
                    now = now,
                    loadSnapshotCandles = loadSnapshotCandles,
                )
            } else if (value == null) {
                Box(Modifier.fillMaxSize().padding(top = 52.dp)) {
                    if (results != null) Message("No results yet", "Start the server")
                }
            } else {
                V5LiveResultsSection(
                    value = value,
                    settings = settings,
                    now = now,
                    start = start,
                    timeDisplay = timeDisplay,
                    onOpenBacktest = { showBacktest = true },
                    loadSnapshotCandles = loadSnapshotCandles,
                )
            }
        }
    }
}

@Composable
private fun V5LiveResultsSection(
    value: Results,
    settings: Settings,
    now: Long,
    start: Span,
    timeDisplay: TimeDisplay,
    onOpenBacktest: () -> Unit,
    loadSnapshotCandles: suspend (symbol: String, interval: String, startTime: Long, endTime: Long) -> List<Candle>,
) {
    var span by rememberSaveable { mutableStateOf(start) }
    var chartMode by rememberSaveable { mutableStateOf(BrktPerfMode.Curve) }
    var gran by rememberSaveable { mutableStateOf(VisualGranularity.Day) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.0f) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var moreStatsExpanded by rememberSaveable { mutableStateOf(false) }
    var selectedPeriod by remember(span, chartMode, gran, timeDisplay) { mutableStateOf<BrktVisualSelection?>(null) }
    val curveState = remember(span, chartMode, timeDisplay) { CurveInteractionState() }
    val barYZoom = remember(span, chartMode, gran, timeDisplay) { BarYZoomState() }
    var activeSnapshot by remember { mutableStateOf<BrktTradeSnapshot?>(null) }

    val zone = timeDisplay.zoneId()
    val useUtc = timeDisplay == TimeDisplay.UTC
    val period = span.of(value)
    val (liveDays, usedServerDaily) = remember(period, zone) { liveBucketsOf(period, zone) }
    // V5 server daily buckets are host-local, not UTC, so keep localDate matching on >200-trade fallback.
    val bucketZone = if (usedServerDaily) ZoneId.systemDefault() else zone
    val (greenMo, totalMo) = remember(liveDays) { brktGreenMonths(liveDays) }
    val (greenYr, totalYr) = remember(liveDays) { brktGreenYears(liveDays) }
    val liveBars = remember(liveDays, gran) { barsOf(liveDays, gran, fillMonthGaps = false) }
    val monthBlocks = remember(liveDays) { brktGroupByYearQuarters(liveDays, includeEmptyQuarters = false) }
    val today = remember(now, bucketZone) { dateInZone(now, bucketZone) }
    val dayBlocks = remember(liveDays, today) {
        val cap = maxOf(today, liveDays.maxOfOrNull { it.date } ?: today)
        brktGroupBySundayCalendar(liveDays, maxDate = cap)
    }
    val curveSeries = remember(period.curvePoints, period.curve, period.recent, period.from, now) {
        val enriched = if (period.curvePoints.isNotEmpty() && period.recent.isNotEmpty()) {
            val recentOldest = period.recent.asReversed()
            val offset = period.curvePoints.size - recentOldest.size
            if (offset >= 0) {
                period.curvePoints.mapIndexed { idx, pt ->
                    val rIdx = idx - offset
                    if (rIdx >= 0 && abs(pt.time - recentOldest[rIdx].time) <= 1_000L) {
                        pt.copy(won = recentOldest[rIdx].won)
                    } else {
                        pt
                    }
                }
            } else {
                period.curvePoints
            }
        } else {
            period.curvePoints
        }
        buildCurveSeries(enriched, period.curve, period.from, now)
    }
    LaunchedEffect(period.trades, liveBars, monthBlocks, dayBlocks, chartMode, gran) {
        val sel = selectedPeriod ?: return@LaunchedEffect
        if (sel is BrktVisualSelection.Range) return@LaunchedEffect
        if (period.trades == 0 || chartMode == BrktPerfMode.Curve) {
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
    val filteredRecent = remember(period.recent, selectedPeriod, bucketZone, curveSeries.tradeCount) {
        val sel = selectedPeriod ?: return@remember period.recent
        if (sel is BrktVisualSelection.Range && period.recent.size == curveSeries.tradeCount) {
            sliceNewestFirstByCurveRange(period.recent, sel.startIdx, sel.endIdx)
        } else {
            period.recent.filter { sel.matchesTrade(it.time, dateInZone(it.time, bucketZone)) }
        }
    }
    val groupedRecent = remember(filteredRecent, useUtc) {
        groupByBrktMonth(
            items = filteredRecent,
            yearMonthOf = { brktYearMonthOf(it.time, useUtc = useUtc) },
            keyOf = { idx, tr -> "v5-live-${tr.symbol}-${tr.time}-$idx" },
        )
    }
    val liveKpiSections = remember(period, span, now, liveDays, greenMo, totalMo, greenYr, totalYr, settings.stopLoss) {
        buildV5LiveKpiSections(period, span, now, liveDays, greenMo, totalMo, greenYr, totalYr, settings.stopLoss / 100.0)
    }
    val toggleSelect: (BrktVisualSelection) -> Unit = { hit ->
        selectedPeriod = if (selectedPeriod?.key == hit.key) null else hit
    }
    val clearSelection = {
        selectedPeriod = null
        curveState.clearSelection()
    }

    val curveFromLabel = if (period.trades > 0 && period.from > 0L) {
        if (span == Span.Day) shortTime(period.from, zone) else dayOf(period.from, now, zone)
    } else {
        ""
    }
    val curveToLabel = if (period.trades > 0) {
        if (span == Span.Day) "Now" else "Today"
    } else {
        ""
    }
    val liveBarSource = if (usedServerDaily && useUtc) "Live realized R (Local)" else "Live realized R"
    val isExpanded = expanded

    val defaultSl = settings.stopLoss / 100.0
    val defaultTp = settings.takeProfit / 100.0

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().padding(top = 52.dp),
            contentPadding = PaddingValues(14.dp, 8.dp),
        ) {
            item {
                SpanPicker(span) {
                    barYZoom.cancelZoomAnimation()
                    curveState.cancelZoomAnimation()
                    span = it
                    expanded = false
                }
            }
            item {
                Column(Modifier.padding(top = 8.dp, bottom = 14.dp), Arrangement.spacedBy(11.dp)) {
                    if (period.trades == 0) {
                        val detail = orders(period)?.let { "No trades yet ($it)" } ?: "No trades yet"
                        BrktEmptyStatusBanner(
                            title = detail,
                            ctaLabel = "View 6y Backtest",
                            onCta = onOpenBacktest,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Txt(
                            "1m / ${value.bigger}, ${short(settings.stopLoss)}% / ${short(settings.takeProfit)}%",
                            size = 11.5,
                            color = Colors.Muted,
                        )
                        if (value.backtest != null) {
                            Txt(
                                "Default ${settings.volCoins}+${settings.spikeCoins}",
                                size = 11.5,
                                color = Colors.Muted,
                            )
                        }
                    }
                    Totals(period, value.breakEven)
                    BrktWinRangeSection(period.won, period.trades, value.breakEven, value.backtest)
                    BrktExpandableKpiGrid(
                        sections = liveKpiSections,
                        expanded = moreStatsExpanded,
                        animKey = "$span",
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
                        curveSameDay = span == Span.Day,
                        totalR = period.r,
                        curveFromLabel = curveFromLabel,
                        curveToLabel = curveToLabel,
                        days = liveDays,
                        bars = liveBars,
                        monthBlocks = monthBlocks,
                        dayBlocks = dayBlocks,
                        monthHeatScale = 8.0,
                        greenMo = greenMo,
                        totalMo = totalMo,
                        totalTrades = period.trades,
                        selection = selectedPeriod,
                        barSource = liveBarSource,
                        onMode = { chartMode = it; zoom = 1.0f; curveState.resetAll(); barYZoom.resetAll() },
                        onGran = { gran = it; zoom = 1.0f; barYZoom.resetAll() },
                        onZoom = { zoom = it },
                        onSelect = toggleSelect,
                        onSelectRange = { selectedPeriod = it },
                        onClear = clearSelection,
                        onExpand = { expanded = true },
                    )
                    Column {
                        BrktSplit("Shorts", period.shorts, value.breakEven)
                        BrktSplit("Longs", period.longs, value.breakEven)
                        BrktSplit("Top volatility", period.volatile, value.breakEven)
                        BrktSplit("Top volume spike", period.spike, value.breakEven)
                        BrktSplit("Watched coins", period.watched, value.breakEven)
                    }
                }
                BrktClosedTradesHeader(count = filteredRecent.size, selectedLabel = selectedPeriod?.label)
            }
            if (filteredRecent.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), Alignment.Center) {
                        val msg = selectedPeriod?.let { "No recent trades in ${it.label}" } ?: "No closed trades yet"
                        Txt(msg, size = 12, color = Colors.Muted)
                    }
                }
            } else {
                v5GroupedLiveTradeItems(
                    grouped = groupedRecent,
                    now = now,
                    useUtc = useUtc,
                    defaultSlPct = defaultSl,
                    onSelectTrade = { tr -> activeSnapshot = tr.toSnapshot(defaultSl, defaultTp, useUtcTime = useUtc) },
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
            curveSameDay = span == Span.Day,
            totalR = period.r,
            curveFromLabel = curveFromLabel,
            curveToLabel = curveToLabel,
            days = liveDays,
            bars = liveBars,
            monthBlocks = monthBlocks,
            dayBlocks = dayBlocks,
            monthHeatScale = 8.0,
            greenMo = greenMo,
            totalMo = totalMo,
            totalTrades = period.trades,
            selection = selectedPeriod,
            barSource = liveBarSource,
            onMode = { chartMode = it; zoom = 1.0f; curveState.resetAll(); barYZoom.resetAll() },
            onGran = { gran = it; zoom = 1.0f; barYZoom.resetAll() },
            onZoom = { zoom = it },
            onSelect = toggleSelect,
            onSelectRange = { selectedPeriod = it },
            onClear = clearSelection,
            onClose = { expanded = false },
            lazyTradeTray = {
                if (groupedRecent.isEmpty()) {
                    item(key = "tray-v5-live-empty") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), Alignment.Center) {
                            val msg = selectedPeriod?.let { "No recent trades in ${it.label}" } ?: "No closed trades yet"
                            Txt(msg, size = 11.5, color = Colors.Muted)
                        }
                    }
                } else {
                    v5GroupedLiveTradeItems(
                        grouped = groupedRecent,
                        now = now,
                        useUtc = useUtc,
                        defaultSlPct = defaultSl,
                        onSelectTrade = { tr -> activeSnapshot = tr.toSnapshot(defaultSl, defaultTp, useUtcTime = useUtc) },
                    )
                }
            },
        )

        BrktTradeSnapshotSheet(
            snapshot = activeSnapshot,
            loadCandlesWithInterval = loadSnapshotCandles,
            onDismiss = { activeSnapshot = null },
        )
    }
}

@Composable
private fun V5BacktestResultsSection(
    defaultList: V5BacktestList,
    backtestDelta: V5BacktestDelta?,
    customRef: Boolean,
    now: Long,
    loadSnapshotCandles: suspend (symbol: String, interval: String, startTime: Long, endTime: Long) -> List<Candle>,
) {
    val context = LocalContext.current
    val staticBundle = remember(context) { V5BacktestData.load(context) }
    val bundle = remember(staticBundle, backtestDelta) { mergeV5Backtest(staticBundle, backtestDelta) }
    val latestDate = bundle.endDate

    var listChoice by rememberSaveable(defaultList) { mutableStateOf(defaultList) }
    var chartMode by rememberSaveable { mutableStateOf(BrktPerfMode.Heatmap) }
    var gran by rememberSaveable { mutableStateOf(VisualGranularity.Month) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.0f) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var rangeSheetOpen by rememberSaveable { mutableStateOf(false) }

    var rangePreset by rememberSaveable { mutableStateOf(BrktRangePreset.All) }
    var rangeFromEpoch by rememberSaveable { mutableLongStateOf(V5_BACKTEST_START.toEpochDay()) }
    var rangeToEpoch by rememberSaveable { mutableLongStateOf(V5_BACKTEST_END.toEpochDay()) }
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

    val fullStats: V5BacktestStats = bundle.of(listChoice)
    val staticListStats: V5BacktestStats = staticBundle.of(listChoice)
    val effFrom = range.effectiveFrom(latestDate, V5_BACKTEST_START)
    val effTo = range.effectiveTo(latestDate, V5_BACKTEST_START)
    val stats: V5BacktestStats = remember(fullStats, effFrom, effTo) {
        sliceV5Backtest(fullStats, effFrom, effTo)
    }

    val healthTrades = remember(fullStats) { fullStats.closedTrades.map { it.toHealthTrade() } }
    val healthBaseline = remember(staticListStats) {
        staticListStats.toHealthBaseline(breakEven = V5_BACKTEST_BREAK_EVEN, cutoffDate = V5_BACKTEST_END)
    }
    val forwardTradesCount = remember(healthTrades) {
        healthTrades.count { it.closedDate.isAfter(V5_BACKTEST_END) }
    }
    var healthWindowOverride by remember(listChoice) { mutableStateOf<HealthWindow?>(null) }
    val activeHealthWindow = healthWindowOverride ?: defaultHealthWindow(forwardTradesCount)
    val healthReport = remember(healthTrades, healthBaseline, activeHealthWindow) {
        computeStrategyHealth(healthTrades, healthBaseline, activeHealthWindow)
    }

    var selectedPeriod by remember(listChoice, latestDate, chartMode, gran, effFrom, effTo) {
        mutableStateOf<BrktVisualSelection?>(null)
    }
    var moreStatsExpanded by rememberSaveable { mutableStateOf(false) }
    val curveState = remember(listChoice, latestDate, chartMode, effFrom, effTo) {
        CurveInteractionState()
    }
    val barYZoom = remember(listChoice, latestDate, chartMode, gran, effFrom, effTo) {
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
            keyOf = { idx, tr -> "v5-bt-${tr.symbol}-${tr.closedAt}-${tr.openedAt}-$idx" },
        )
    }
    val backtestKpiSections = remember(stats) { buildV5BacktestKpiSections(stats) }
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
                V5BacktestHeaderBar(
                        range = range,
                        latestDate = latestDate,
                        selectedList = listChoice,
                        configuredList = defaultList,
                        onPickAll = {
                            updateRange(
                                range.copy(
                                    preset = BrktRangePreset.All,
                                    fromDate = V5_BACKTEST_START,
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
                        onSelectList = {
                            barYZoom.cancelZoomAnimation()
                            curveState.cancelZoomAnimation()
                            listChoice = it
                        },
                    )
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Txt(
                            "Binance ${range.metaDescription(latestDate, V5_BACKTEST_START, V5_BACKTEST_END)}, 1m / 15m, 4% / 8%",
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
                                if (customRef) "Default ref" else "Flat 1x",
                                size = 11,
                                color = Colors.Text,
                                weight = FontWeight.SemiBold,
                            )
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
                                    updateRange(
                                        BrktBacktestRange(
                                            preset = BrktRangePreset.All,
                                            fromDate = V5_BACKTEST_START,
                                            toDate = latestDate,
                                        ),
                                    )
                                },
                            )
                        }
                        V5BacktestHeroTotals(stats = stats)
                        val sampleLabel = if (range.preset == BrktRangePreset.All) {
                            "${stats.totalYears}y sample"
                        } else {
                            "${stats.spanDays}d range"
                        }
                        BrktWinRangeSection(
                            won = stats.wins,
                            trades = stats.trades,
                            breakEven = V5_BACKTEST_BREAK_EVEN,
                            backtest = null,
                            trailingLabel = sampleLabel,
                        )
                        BrktExpandableKpiGrid(
                            sections = backtestKpiSections,
                            expanded = moreStatsExpanded,
                            animKey = "$listChoice|$effFrom|$effTo",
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
                            monthHeatScale = 22.0,
                            greenMo = stats.greenMonths,
                            totalMo = stats.totalMonths,
                            totalTrades = stats.trades,
                            selection = selectedPeriod,
                            barSource = "Binance 1m replay",
                            onMode = { chartMode = it; zoom = 1.0f; curveState.resetAll(); barYZoom.resetAll() },
                            onGran = { gran = it; zoom = 1.0f; barYZoom.resetAll() },
                            onZoom = { zoom = it },
                            onSelect = toggleSelect,
                            onSelectRange = { selectedPeriod = it },
                            onClear = clearSelection,
                            onExpand = { expanded = true },
                        )
                        Column {
                            BrktSplit("Shorts", stats.shorts, V5_BACKTEST_BREAK_EVEN)
                            BrktSplit("Longs", stats.longs, V5_BACKTEST_BREAK_EVEN)
                            BrktSplit("Volatile", stats.volatile, V5_BACKTEST_BREAK_EVEN)
                            BrktSplit("Spike", stats.spike, V5_BACKTEST_BREAK_EVEN)
                        }
                    }
                    BrktClosedTradesHeader(count = filteredTrades.size, selectedLabel = selectedPeriod?.label)
                }
                if (filteredTrades.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), Alignment.Center) {
                            val msg = selectedPeriod?.let { "No trades in ${it.label}" } ?: "No closed trades yet"
                            Txt(msg, size = 12, color = Colors.Muted)
                        }
                    }
                } else {
                    v5GroupedBacktestTradeItems(
                        grouped = groupedTrades,
                        now = now,
                        onSelectTrade = { tr -> activeSnapshot = tr.toSnapshot() },
                    )
                }
        }

        BrktUnifiedExpandedOverlay(
            visible = isExpanded,
            isBacktest = true,
            titlePrefix = "V5",
            badgeText = listChoice.label,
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
            monthHeatScale = 22.0,
            greenMo = stats.greenMonths,
            totalMo = stats.totalMonths,
            totalTrades = stats.trades,
            selection = selectedPeriod,
            barSource = "Binance 1m replay",
            onMode = { chartMode = it; zoom = 1.0f; curveState.resetAll(); barYZoom.resetAll() },
            onGran = { gran = it; zoom = 1.0f; barYZoom.resetAll() },
            onZoom = { zoom = it },
            onSelect = toggleSelect,
            onSelectRange = { selectedPeriod = it },
            onClear = clearSelection,
            onClose = { expanded = false },
            lazyTradeTray = {
                if (groupedTrades.isEmpty()) {
                    item(key = "tray-v5-bt-empty") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), Alignment.Center) {
                            val msg = selectedPeriod?.let { "No trades in ${it.label}" } ?: "No closed trades yet"
                            Txt(msg, size = 11.5, color = Colors.Muted)
                        }
                    }
                } else {
                    v5GroupedBacktestTradeItems(
                        grouped = groupedTrades,
                        now = now,
                        onSelectTrade = { tr -> activeSnapshot = tr.toSnapshot() },
                    )
                }
            },
        )

        BacktestRangePickerSheet(
            visible = rangeSheetOpen,
            initialRange = range,
            minDate = V5_BACKTEST_START,
            latestDate = latestDate,
            previewOf = { from, to ->
                val sliced = sliceV5Backtest(fullStats, from, to)
                sliced.trades to sliced.totalR
            },
            onApply = { next ->
                updateRange(next)
                rangeSheetOpen = false
            },
            onDismiss = { rangeSheetOpen = false },
        )

        BrktTradeSnapshotSheet(
            snapshot = activeSnapshot,
            loadCandlesWithInterval = loadSnapshotCandles,
            onDismiss = { activeSnapshot = null },
        )
    }
}

@Composable
private fun V5BacktestHeaderBar(
    range: BrktBacktestRange,
    latestDate: LocalDate,
    selectedList: V5BacktestList,
    configuredList: V5BacktestList,
    onPickAll: () -> Unit,
    onPickYtd: () -> Unit,
    onOpenRangePicker: () -> Unit,
    onSelectList: (V5BacktestList) -> Unit,
) {
    var listMenuOpen by remember { mutableStateOf(false) }
    val allOn = range.preset == BrktRangePreset.All
    val ytdOn = range.preset == BrktRangePreset.YTD
    val rangeOn = range.isRangeChipActive()

    Row(
        Modifier.fillMaxWidth(),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).padding(end = 6.dp),
            Arrangement.spacedBy(5.dp),
            Alignment.CenterVertically,
        ) {
            HeaderChip(
                label = "All",
                active = allOn,
                greenTint = false,
                trailingDown = false,
                contentDesc = "Range All",
                onClick = onPickAll,
            )
            HeaderChip(
                label = "YTD",
                active = ytdOn,
                greenTint = false,
                trailingDown = false,
                contentDesc = "Range YTD",
                onClick = onPickYtd,
            )
            HeaderChip(
                label = range.rangeChipLabel(latestDate, V5_BACKTEST_START),
                active = rangeOn,
                greenTint = rangeOn,
                trailingDown = true,
                contentDesc = "Custom date range",
                modifier = Modifier.weight(1f, fill = false),
                onClick = onOpenRangePicker,
            )
        }

        Box {
            val chevronRot = animatedChevronRotation(listMenuOpen)
            Row(
                Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Colors.Surface)
                    .border(1.dp, if (listMenuOpen) Colors.Green else Color(0xFF262C38), RoundedCornerShape(7.dp))
                    .press("List filter, ${selectedList.label}") { listMenuOpen = !listMenuOpen }
                    .padding(horizontal = 9.dp),
                Arrangement.spacedBy(4.dp),
                Alignment.CenterVertically,
            ) {
                Txt(selectedList.label, size = 11.5, color = Colors.Text, weight = FontWeight.SemiBold)
                IconView(
                    Icon.Down,
                    11,
                    Colors.Muted,
                    2.0,
                    Modifier.graphicsLayer { rotationZ = chevronRot },
                )
            }
            AnimatedDropdownPopup(
                expanded = listMenuOpen,
                onDismissRequest = { listMenuOpen = false },
                alignment = Alignment.TopEnd,
                yOffset = 35.dp,
            ) {
                Column(
                    Modifier
                        .width(184.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(LIST_MENU_BG)
                        .border(1.dp, LIST_MENU_BORDER, RoundedCornerShape(11.dp))
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (choice in V5BacktestList.entries) {
                        val isSelected = choice == selectedList
                        val isConfigured = choice == configuredList
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (isSelected) LIST_MENU_SELECTED else Color.Transparent)
                                .semantics { selected = isSelected }
                                .press(choice.label) {
                                    listMenuOpen = false
                                    onSelectList(choice)
                                }
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically,
                        ) {
                            Txt(
                                choice.label,
                                size = 12,
                                color = Colors.Text,
                                weight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            )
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

private fun buildV5LiveKpiSections(
    period: Period,
    span: Span,
    now: Long,
    liveDays: List<BrktDayBucket>,
    greenMo: Int,
    totalMo: Int,
    greenYr: Int,
    totalYr: Int,
    defaultSlPct: Double,
): BrktKpiSections {
    val hasTrades = period.trades > 0
    val avgHoldMs = if (hasTrades) {
        period.avgHoldMs ?: period.recent
            .mapNotNull { tr -> tr.openedAt?.let { (tr.time - it).coerceAtLeast(0L) } }
            .takeIf { it.isNotEmpty() }
            ?.average()
            ?.toLong()
    } else {
        null
    }
    val avgHold = avgHoldMs?.let(::duration) ?: "-"
    val avgRPerTrade = if (!hasTrades) 0.0 else period.r / period.trades
    val activeDays = liveDays.filter { it.trades > 0 }
    val greenDays = activeDays.count { it.r > 1e-6 }
    val avgStop = if (hasTrades) {
        BigDecimal.valueOf(defaultSlPct * 100.0)
            .setScale(2, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString() + "%"
    } else {
        "-"
    }

    val primary = listOf(
        BrktKpiTile("Avg R / trade", if (hasTrades) inR(avgRPerTrade, 2) else "-", if (hasTrades) sign(avgRPerTrade) else Colors.Muted),
        BrktKpiTile("Deepest drop", if (hasTrades) inR(period.deepestDrop, 1) else "-", if (hasTrades) Colors.Text else Colors.Muted),
        BrktKpiTile("Losing streak", if (hasTrades) "${period.losingStreak}" else "-", if (hasTrades) Colors.Text else Colors.Muted),
        BrktKpiTile("Avg hold", avgHold, if (avgHold == "-") Colors.Muted else Colors.Text),
        BrktKpiTile("Avg stop", avgStop, if (avgStop == "-") Colors.Muted else Colors.Text),
        BrktKpiTile(
            "Green days",
            if (activeDays.isNotEmpty()) "$greenDays / ${activeDays.size}" else "0 / 0",
            if (activeDays.isNotEmpty()) Colors.Green else Colors.Muted,
        ),
    )

    val spanDays = if (hasTrades && period.from > 0L) {
        val raw = ((now - period.from).coerceAtLeast(DAY_MS.toLong()) / DAY_MS).coerceAtLeast(1.0)
        when (span) {
            Span.Day -> 1.0
            Span.Week -> minOf(raw, 7.0)
            Span.Month -> raw
            Span.All -> raw
        }
    } else {
        0.0
    }
    val rPerMonth = if (hasTrades && spanDays >= 28.0) period.r / (spanDays / DAYS_PER_MONTH) else null
    val rPerYear = if (hasTrades && spanDays >= 180.0) period.r / (spanDays / 365.0) else null
    val calmar = if (!hasTrades || abs(period.deepestDrop) <= 1e-6) {
        "-"
    } else {
        String.format(Locale.US, "%.1f", period.r / abs(period.deepestDrop))
    }
    val tradesPerWeek = if (hasTrades && spanDays >= 7.0) {
        String.format(Locale.US, "%.1f", period.trades / (spanDays / 7.0))
    } else {
        "-"
    }

    val row3 = listOf(
        BrktKpiTile("Avg / month", rPerMonth?.let { inR(it, 1) } ?: "-", rPerMonth?.let(::sign) ?: Colors.Muted),
        BrktKpiTile("Calmar", calmar, if (calmar == "-") Colors.Muted else Colors.Text),
        BrktKpiTile("Trades / week", tradesPerWeek, if (tradesPerWeek == "-") Colors.Muted else Colors.Text),
    )
    val row4 = listOf(
        BrktKpiTile(
            "Green months",
            if (hasTrades && spanDays >= 28.0 && totalMo > 0) "$greenMo / $totalMo" else "-",
            if (hasTrades && spanDays >= 28.0 && totalMo > 0) Colors.Green else Colors.Muted,
        ),
        BrktKpiTile(
            "Green years",
            if (hasTrades && spanDays >= 180.0 && totalYr > 0) "$greenYr / $totalYr" else "-",
            if (hasTrades && spanDays >= 180.0 && totalYr > 0) Colors.Green else Colors.Muted,
        ),
        BrktKpiTile("Avg / year", rPerYear?.let { inR(it, 1) } ?: "-", rPerYear?.let(::sign) ?: Colors.Muted),
    )
    return BrktKpiSections(primary = primary, extraRows = listOf(row3, row4))
}

private fun buildV5BacktestKpiSections(stats: V5BacktestStats): BrktKpiSections {
    val hasTrades = stats.trades > 0
    val activeDays = stats.days.filter { it.trades > 0 }
    val greenDays = activeDays.count { it.r > 1e-6 }
    val avgR = if (!hasTrades) 0.0 else stats.totalR / stats.trades
    val avgHold = if (hasTrades) stats.avgHoldMs?.let(::duration) ?: "-" else "-"

    val primary = listOf(
        BrktKpiTile("Avg R / trade", if (hasTrades) inR(avgR, 2) else "-", if (hasTrades) sign(avgR) else Colors.Muted),
        BrktKpiTile("Deepest drop", if (hasTrades) inR(-stats.maxDd, 1) else "-", if (hasTrades) Colors.Text else Colors.Muted),
        BrktKpiTile("Losing streak", if (hasTrades) "${stats.losingStreak}" else "-", if (hasTrades) Colors.Text else Colors.Muted),
        BrktKpiTile("Avg hold", avgHold, if (avgHold == "-") Colors.Muted else Colors.Text),
        BrktKpiTile("Avg stop", if (hasTrades) "4%" else "-", if (hasTrades) Colors.Text else Colors.Muted),
        BrktKpiTile(
            "Green days",
            if (activeDays.isNotEmpty()) "$greenDays / ${activeDays.size}" else "0 / 0",
            if (activeDays.isNotEmpty()) Colors.Green else Colors.Muted,
        ),
    )

    val calmar = if (!hasTrades || stats.maxDd <= 1e-6) {
        "-"
    } else {
        String.format(Locale.US, "%.1f", stats.totalR / stats.maxDd)
    }
    val tradesPerWeek = if (hasTrades && stats.spanDays >= 7L) {
        String.format(Locale.US, "%.1f", stats.tradesPerWeek)
    } else {
        "-"
    }
    val showMonths = hasTrades && stats.spanDays >= 28L
    val showYears = hasTrades && stats.spanDays >= 180L
    val row3 = listOf(
        BrktKpiTile("Avg / month", if (showMonths) inR(stats.rPerMonth, 1) else "-", if (showMonths) sign(stats.rPerMonth) else Colors.Muted),
        BrktKpiTile("Calmar", calmar, if (calmar == "-") Colors.Muted else Colors.Text),
        BrktKpiTile("Trades / week", tradesPerWeek, if (tradesPerWeek == "-") Colors.Muted else Colors.Text),
    )
    val row4 = listOf(
        BrktKpiTile(
            "Green months",
            if (showMonths && stats.totalMonths > 0) "${stats.greenMonths} / ${stats.totalMonths}" else "-",
            if (showMonths && stats.totalMonths > 0) Colors.Green else Colors.Muted,
        ),
        BrktKpiTile(
            "Green years",
            if (showYears && stats.totalYears > 0) "${stats.greenYears} / ${stats.totalYears}" else "-",
            if (showYears && stats.totalYears > 0) Colors.Green else Colors.Muted,
        ),
        BrktKpiTile("Avg / year", if (showYears) inR(stats.rPerYear, 1) else "-", if (showYears) sign(stats.rPerYear) else Colors.Muted),
    )
    return BrktKpiSections(primary = primary, extraRows = listOf(row3, row4))
}

private fun LazyListScope.v5GroupedLiveTradeItems(
    grouped: List<BrktGroupedItem<ClosedTrade>>,
    now: Long,
    useUtc: Boolean,
    defaultSlPct: Double,
    onSelectTrade: (ClosedTrade) -> Unit,
) {
    items(grouped, key = { it.key }) { entry ->
        when (entry) {
            is BrktGroupedItem.Header -> BrktMonthSeparator(entry.label)
            is BrktGroupedItem.Entry -> {
                val trade = entry.item
                val sl = if (trade.entry != null && trade.stopLoss != null && trade.entry > 0.0) {
                    abs(trade.entry - trade.stopLoss) / trade.entry
                } else {
                    defaultSlPct
                }
                BrktUnifiedTradeRow(
                    won = trade.won,
                    primaryLabel = symbolText(trade.symbol),
                    side = trade.side,
                    confidenceTier = null,
                    confidenceScore = null,
                    slPct = sl,
                    timestampText = brktRowTimestamp(trade.time, now, useUtc = useUtc),
                    r = trade.r,
                    durationText = trade.openedAt?.let { duration((trade.time - it).coerceAtLeast(0L)) },
                    showDivider = entry.showDivider,
                    onClick = { onSelectTrade(trade) },
                )
            }
        }
    }
}

private fun LazyListScope.v5GroupedBacktestTradeItems(
    grouped: List<BrktGroupedItem<V5BacktestTrade>>,
    now: Long,
    onSelectTrade: (V5BacktestTrade) -> Unit,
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
                    confidenceTier = null,
                    confidenceScore = null,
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

private fun orders(period: Period) = when (period.orders) {
    0 -> null
    1 -> "1 order placed"
    else -> "${period.orders} orders placed"
}

@Composable
private fun SpanPicker(current: Span, onPick: (Span) -> Unit) {
    BrktSegmentSwitch(
        labels = Span.entries.map { it.name },
        selectedIndex = Span.entries.indexOf(current),
        trackColor = Colors.Surface,
        thumbColor = Colors.Selected,
        modifier = Modifier.fillMaxWidth(),
        trackHeight = 44.dp,
        trackPad = 4.dp,
        textSize = 13.0,
        itemRole = Role.Tab,
        contentDescOf = null,
    ) { idx ->
        onPick(Span.entries[idx])
    }
}

@Composable
private fun Totals(period: Period, breakEven: Double) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        val hasTrades = period.trades > 0
        val (_, verdict) = brktWinVerdictOf(period.won, period.trades, breakEven)
        Column {
            Txt("Win rate", size = 12, color = Colors.Muted)
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                BigText(if (hasTrades) whole(period.total.rate) else "-", if (hasTrades) Colors.Text else Colors.Muted)
                Box(
                    Modifier
                        .background(verdict.bg, RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    Alignment.Center,
                ) { Txt(verdict.badge, size = 11, color = verdict.fg, weight = FontWeight.SemiBold) }
            }
            val hint = if (hasTrades && period.trades < RESULTS_FEW_TRADES) ", too few to judge" else ""
            Txt("${period.won} of ${period.trades} won$hint", size = 12, color = Colors.Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Txt("After fees", size = 12, color = Colors.Muted)
            BigText(if (hasTrades) inR(period.r) else "0.0R", if (hasTrades) sign(period.r) else Colors.Muted)
            val risk = period.risk?.let { " (1R = ${money(it, plus = false)})" }.orEmpty()
            Txt((if (hasTrades) money(period.dollars) else "$0.00") + risk, size = 12, color = Colors.Muted)
        }
    }

@Composable
private fun V5BacktestHeroTotals(stats: V5BacktestStats) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        val hasTrades = stats.trades > 0
        val (_, verdict) = brktWinVerdictOf(stats.wins, stats.trades, V5_BACKTEST_BREAK_EVEN)
        val badgeText = if (stats.trades >= RESULTS_FEW_TRADES && verdict.badge.startsWith("Above")) {
            "Above 35%"
        } else {
            verdict.badge
        }
        Column {
            Txt("Win rate", size = 11.5, color = Colors.Muted)
            Row(Modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                BigText(if (hasTrades) whole(stats.winRate) else "-", if (hasTrades) Colors.Text else Colors.Muted)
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
            BigText(if (hasTrades) inR(stats.totalR, 1) else "0.0R", if (hasTrades) sign(stats.totalR) else Colors.Muted)
            val sub = when {
                !hasTrades -> "-"
                stats.spanDays >= 30L -> "${inR(stats.rPerMonth, 1)}/mo, ${inR(stats.rPerYear, 1)}/yr"
                else -> {
                    val avgR = stats.totalR / stats.trades
                    "${inR(avgR, 2)}/trade"
                }
            }
            Txt(sub, size = 11.5, color = Colors.Muted)
        }
    }
