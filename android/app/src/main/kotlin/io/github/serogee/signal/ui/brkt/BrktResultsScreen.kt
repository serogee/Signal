package io.github.serogee.signal.ui.brkt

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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BRKT_BACKTEST_END
import io.github.serogee.signal.data.BRKT_BACKTEST_START
import io.github.serogee.signal.data.BrktBacktestData
import io.github.serogee.signal.data.BrktBacktestDelta
import io.github.serogee.signal.data.BrktBacktestStats
import io.github.serogee.signal.data.BrktBacktestTrade
import io.github.serogee.signal.data.BrktClosedTrade
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktDayBucket
import io.github.serogee.signal.data.BrktMonthCalendarBlock
import io.github.serogee.signal.data.BrktPeriod
import io.github.serogee.signal.data.BrktPreset
import io.github.serogee.signal.data.BrktResults
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktTierBreakdown
import io.github.serogee.signal.data.BrktYearQuarterBlock
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.HealthWindow
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.brktGreenMonths
import io.github.serogee.signal.data.brktGroupByMonthBars
import io.github.serogee.signal.data.brktGroupBySundayCalendar
import io.github.serogee.signal.data.brktGroupByYearQuarters
import io.github.serogee.signal.data.brktLiveDayBuckets
import io.github.serogee.signal.data.computeStrategyHealth
import io.github.serogee.signal.data.defaultHealthWindow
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
import io.github.serogee.signal.ui.settings.short
import io.github.serogee.signal.ui.shortTime
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

enum class BrktSpan(val of: (BrktResults) -> BrktPeriod) {
    Day({ it.day }),
    Week({ it.week }),
    Month({ it.month }),
    All({ it.all }),
}

internal enum class BrktPerfMode(val label: String) {
    Curve("Curve"),
    Bars("Bars"),
    Heatmap("Heatmap"),
}

internal enum class VisualGranularity { Month, Day }

private const val CURVE_ROOM = 0.375f
private const val MAX_CURVE_POINTS = 360
private const val DAY_MS = 86_400_000.0
private const val DAYS_PER_MONTH = 30.4375
private val CHIP_BORDER = Color(0xFF222834)
private val CHIP_ACTIVE_BORDER = Color(0xFF363F52)
private val TIER_MENU_BG = Color(0xFF141820)
private val TIER_MENU_BORDER = Color(0xFF2A3140)
private val TIER_MENU_SELECTED = Color(0xFF1B2230)

private val Count.rate get() = if (trades == 0) 0.0 else won.toDouble() / trades
private val BrktPeriod.total get() = Count(won, trades)

private fun inR(value: Double, digits: Int = 1) = signed(value, digits) + "R"
private fun signColor(value: Double) = if (value < 0) Colors.Red else Colors.Green
private fun wholePct(share: Double) = percent(share, 0, plus = false)
private fun formatCount(value: Int) = String.format(Locale.US, "%,d", value)

private fun money(value: Double, plus: Boolean = true): String =
    signed(value, 2, plus).let { if (it[0].isDigit()) "$$it" else "${it[0]}$${it.drop(1)}" }

private fun localDateOf(timeMillis: Long): LocalDate =
    Instant.ofEpochMilli(timeMillis).atZone(ZoneId.systemDefault()).toLocalDate()

internal data class BrktKpiTile(
    val name: String,
    val value: String,
    val valueColor: Color = Colors.Text,
)

/** Uses server daily buckets when available, or derives them from recent closed trades for older summaries. */
private fun liveBucketsOf(period: BrktPeriod): List<BrktDayBucket> {
    if (period.daily.isNotEmpty()) return brktLiveDayBuckets(period.daily)
    if (period.recent.isEmpty()) return emptyList()
    return period.recent
        .groupBy { localDateOf(it.time) }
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
}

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

/** Downsamples long equity curves while keeping local peaks, troughs, and the exact terminal value. */
private fun sampleCurve(raw: List<Float>): List<Float> {
    if (raw.size <= MAX_CURVE_POINTS) return raw
    val buckets = MAX_CURVE_POINTS / 2
    val out = ArrayList<Float>(MAX_CURVE_POINTS + 2)
    for (b in 0 until buckets) {
        val start = b * raw.size / buckets
        val end = ((b + 1) * raw.size / buckets).coerceAtMost(raw.size)
        if (start >= end) continue
        var minIdx = start
        var maxIdx = start
        for (i in start until end) {
            if (raw[i] < raw[minIdx]) minIdx = i
            if (raw[i] > raw[maxIdx]) maxIdx = i
        }
        if (minIdx <= maxIdx) {
            out += raw[minIdx]
            if (maxIdx != minIdx) out += raw[maxIdx]
        } else {
            out += raw[maxIdx]
            out += raw[minIdx]
        }
    }
    if (out.lastOrNull() != raw.last()) out += raw.last()
    return out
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
    loadSnapshotCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle> = { _, _, _ -> emptyList() },
) {
    var showBacktest by rememberSaveable { mutableStateOf(initialBacktest) }
    val value = results?.value
    val preset = settings.preset
    val titleBar: @Composable () -> Unit = {
        StrategyTitleBar("Results", Strategy.BRKT, active = strategyActive, onSwitch = onSwitchStrategy) {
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
    if (showBacktest) {
        BrktBacktestResultsSection(
            titleBar = titleBar,
            preset = preset,
            settings = settings,
            backtestDelta = backtestDelta,
            defaultTier = value?.minConfidence ?: settings.minConfidence,
            customRef = value != null && value.backtest == null,
            now = now,
            loadSnapshotCandles = loadSnapshotCandles,
        )
        return
    }
    if (value == null) {
        Column(Modifier.fillMaxSize()) {
            titleBar()
            if (results != null) Message("No Brkt3 results yet", "Start the server")
        }
        return
    }
    BrktLiveResultsSection(
        titleBar = titleBar,
        value = value,
        settings = settings,
        now = now,
        start = start,
        onOpenBacktest = { showBacktest = true },
        loadSnapshotCandles = loadSnapshotCandles,
    )
}

@Composable
private fun BrktLiveResultsSection(
    titleBar: @Composable () -> Unit,
    value: BrktResults,
    settings: BrktSettings,
    now: Long,
    start: BrktSpan,
    onOpenBacktest: () -> Unit,
    loadSnapshotCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle>,
) {
    var span by rememberSaveable { mutableStateOf(start) }
    var chartMode by rememberSaveable { mutableStateOf(BrktPerfMode.Curve) }
    var gran by rememberSaveable { mutableStateOf(VisualGranularity.Day) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.0f) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selectedPeriod by remember(span, chartMode, gran) { mutableStateOf<BrktVisualSelection?>(null) }
    var activeSnapshot by remember { mutableStateOf<BrktTradeSnapshot?>(null) }

    val period = span.of(value)
    val liveDays = remember(period) { liveBucketsOf(period) }
    val (greenMo, totalMo) = remember(liveDays) { brktGreenMonths(liveDays) }
    val liveBars = remember(liveDays, gran) { barsOf(liveDays, gran, fillMonthGaps = false) }
    val monthBlocks = remember(liveDays) { brktGroupByYearQuarters(liveDays, includeEmptyQuarters = false) }
    val today = remember(now) { localDateOf(now) }
    val dayBlocks = remember(liveDays, today) {
        val cap = maxOf(today, liveDays.maxOfOrNull { it.date } ?: today)
        brktGroupBySundayCalendar(liveDays, maxDate = cap)
    }
    val filteredRecent = remember(period.recent, selectedPeriod) {
        val sel = selectedPeriod ?: return@remember period.recent
        period.recent.filter { sel.matches(localDateOf(it.time)) }
    }
    val groupedRecent = remember(filteredRecent) {
        groupByBrktMonth(
            items = filteredRecent,
            yearMonthOf = { brktYearMonthOf(it.time, useUtc = false) },
            keyOf = { idx, tr -> "live-${tr.symbol}-${tr.time}-$idx" },
        )
    }
    val liveKpis = remember(period, span, now, liveDays, greenMo, totalMo) {
        buildLiveKpiTiles(period, span, now, liveDays, greenMo, totalMo)
    }
    val hasLiveTiers = value.allByTier.totalTrades > 0
    val toggleSelect: (BrktVisualSelection) -> Unit = { hit ->
        selectedPeriod = if (selectedPeriod?.key == hit.key) null else hit
    }

    val curveFromLabel = if (span == BrktSpan.Day) shortTime(period.from) else dayOf(period.from, now)
    val curveToLabel = if (span == BrktSpan.Day) "Now" else "Today"
    val isExpanded = expanded && period.trades > 0

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            titleBar()
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp, 8.dp)) {
                item { BrktSpanPicker(span) { span = it; expanded = false } }
                if (period.trades == 0) {
                    item {
                        Column(Modifier.padding(top = 18.dp, bottom = 14.dp), Arrangement.spacedBy(18.dp)) {
                            Column(
                                Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (hasLiveTiers) {
                                    Txt("No active trades yet", size = 15, weight = FontWeight.SemiBold)
                                    Txt("Shadow logged trades appear in the 365d tier audit below", size = 12, color = Colors.Muted)
                                } else {
                                    Txt("No trades yet", size = 15, weight = FontWeight.SemiBold)
                                    Txt("Waiting for 1h breakout closes", size = 12, color = Colors.Muted)
                                }
                                Box(
                                    Modifier
                                        .padding(top = 8.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Colors.Surface)
                                        .press("View 5y Backtest", onClick = onOpenBacktest)
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    Alignment.Center,
                                ) { Txt("View 5y Backtest", size = 12, color = Colors.Text, weight = FontWeight.SemiBold) }
                            }
                            if (hasLiveTiers) {
                                BrktConfidenceAudit(value.allByTier, value.minConfidence, value.breakEven)
                            }
                        }
                    }
                    return@LazyColumn
                }
                item {
                    Column(Modifier.padding(top = 8.dp, bottom = 14.dp), Arrangement.spacedBy(11.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            Arrangement.spacedBy(8.dp),
                            Alignment.CenterVertically,
                        ) {
                            Txt(
                                "1h, ${short(value.atrMult)}x ATR / ${short(value.rr)}R (${value.minConfidence.filterLabel})",
                                Modifier.weight(1f),
                                size = 11.5,
                                color = Colors.Muted,
                            )
                            if (value.backtest != null) {
                                Txt("3+0, ${settings.capMode.shortLabel}", size = 11.5, color = Colors.Muted)
                            }
                        }
                        BrktLiveHeroTotals(period, value.breakEven)
                        BrktWinRangeSection(period.won, period.trades, value.breakEven, value.backtest)
                        BrktKpiGrid(liveKpis)
                        BrktPerformanceCard(
                            mode = chartMode,
                            gran = gran,
                            zoom = zoom,
                            curve = period.curve,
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
                            barSource = "Live realized R",
                            onMode = { chartMode = it; zoom = 1.0f },
                            onGran = { gran = it; zoom = 1.0f },
                            onZoom = { zoom = it },
                            onSelect = toggleSelect,
                            onClear = { selectedPeriod = null },
                            onExpand = { expanded = true },
                        )
                        if (hasLiveTiers) {
                            BrktConfidenceAudit(value.allByTier, value.minConfidence, value.breakEven)
                            Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
                        }
                        Column {
                            BrktSplit("Shorts", period.shorts, value.breakEven)
                            BrktSplit("Longs", period.longs, value.breakEven)
                            BrktSplit("Top volatility", period.volatile, value.breakEven)
                            BrktSplit("Top volume spike", period.spike, value.breakEven)
                            BrktSplit("Watched coins", period.watched, value.breakEven)
                        }
                    }
                    BrktClosedTradesHeader(
                        count = filteredRecent.size,
                        selectedLabel = selectedPeriod?.label,
                    )
                }
                if (filteredRecent.isEmpty() && selectedPeriod != null) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), Alignment.Center) {
                            Txt("No recent trades in ${selectedPeriod!!.label}", size = 12, color = Colors.Muted)
                        }
                    }
                } else {
                    brktGroupedLiveTradeItems(
                        grouped = groupedRecent,
                        now = now,
                        onSelectTrade = { tr ->
                            activeSnapshot = tr.toSnapshot(maxSl = settings.maxSl, rr = value.rr)
                        },
                    )
                }
            }
        }

        BrktUnifiedExpandedOverlay(
            visible = isExpanded,
            isBacktest = false,
            badgeText = span.name,
            mode = chartMode,
            gran = gran,
            zoom = zoom,
            curve = period.curve,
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
            barSource = "Live realized R",
            onMode = { chartMode = it; zoom = 1.0f },
            onGran = { gran = it; zoom = 1.0f },
            onZoom = { zoom = it },
            onSelect = toggleSelect,
            onClear = { selectedPeriod = null },
            onClose = { expanded = false },
            lazyTradeTray = selectedPeriod?.let { sel ->
                {
                    if (filteredRecent.isEmpty()) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                                Txt("No recent trades in ${sel.label}", size = 11.5, color = Colors.Muted)
                            }
                        }
                    } else {
                        itemsIndexed(filteredRecent, key = { idx, tr -> "tray-live-${tr.symbol}-${tr.time}-$idx" }) { idx, trade ->
                            BrktUnifiedTradeRow(
                                won = trade.won,
                                primaryLabel = symbolText(trade.symbol),
                                side = trade.side,
                                confidenceTier = trade.confidenceTier,
                                confidenceScore = trade.confidenceScore,
                                slPct = trade.slPct,
                                timestampText = brktRowTimestamp(trade.time, now, useUtc = false),
                                r = trade.r,
                                durationText = trade.openedAt?.let { duration((trade.time - it).coerceAtLeast(0L)) },
                                showDivider = idx < filteredRecent.lastIndex,
                                onClick = { activeSnapshot = trade.toSnapshot(maxSl = settings.maxSl, rr = value.rr) },
                            )
                        }
                    }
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
    titleBar: @Composable () -> Unit,
    preset: BrktPreset,
    settings: BrktSettings,
    backtestDelta: BrktBacktestDelta?,
    defaultTier: BrktConfidenceTier,
    customRef: Boolean,
    now: Long,
    loadSnapshotCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle>,
) {
    val context = LocalContext.current
    val capMode = settings.capMode
    val staticBundle = remember(context, preset, capMode) { BrktBacktestData.load(context, preset, capMode) }
    val bundle = remember(staticBundle, backtestDelta, preset, capMode) {
        mergeBrktBacktest(staticBundle, backtestDelta, preset)
    }
    val latestDate = bundle.endDate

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

    val breakEven = preset.breakEvenPct / 100.0
    val healthTrades = remember(fullStats) { fullStats.closedTrades.map { it.toHealthTrade() } }
    val healthBaseline = remember(staticTierStats, breakEven) {
        staticTierStats.toHealthBaseline(breakEven = breakEven, cutoffDate = BRKT_BACKTEST_END)
    }
    val forwardTradesCount = remember(healthTrades) {
        healthTrades.count { it.closedDate.isAfter(BRKT_BACKTEST_END) }
    }
    var healthWindowOverride by remember(preset, tier, capMode) { mutableStateOf<HealthWindow?>(null) }
    val activeHealthWindow = healthWindowOverride ?: defaultHealthWindow(forwardTradesCount)
    val healthReport = remember(healthTrades, healthBaseline, activeHealthWindow) {
        computeStrategyHealth(healthTrades, healthBaseline, activeHealthWindow)
    }

    var selectedPeriod by remember(preset, capMode, latestDate, tier, chartMode, gran, effFrom, effTo) {
        mutableStateOf<BrktVisualSelection?>(null)
    }
    var activeSnapshot by remember { mutableStateOf<BrktTradeSnapshot?>(null) }

    val activeYears = remember(stats.startDate, stats.endDate) {
        (stats.startDate.year..stats.endDate.year).toList()
    }
    val monthBlocks = remember(stats, activeYears) {
        brktGroupByYearQuarters(
            days = stats.days,
            years = activeYears,
            includeEmptyQuarters = stats.spanDays >= 180L,
        )
    }
    // All months across all years in the active range, lazily rendered by BrktSundayDayHeatmap's LazyColumn.
    val dayBlocks = remember(stats) {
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
    val bars = remember(stats, gran) {
        barsOf(stats.days, gran, fillMonthGaps = stats.spanDays >= 60L)
    }
    val filteredTrades = remember(stats.closedTrades, selectedPeriod) {
        val newestFirst = stats.closedTrades.asReversed()
        val sel = selectedPeriod ?: return@remember newestFirst
        newestFirst.filter { sel.matches(it.closedDate) }
    }
    val groupedTrades = remember(filteredTrades) {
        groupByBrktMonth(
            items = filteredTrades,
            yearMonthOf = { YearMonth.from(it.closedDate) },
            keyOf = { idx, tr -> "bt-${tr.symbol}-${tr.closedAt}-${tr.openedAt}-$idx" },
        )
    }
    val backtestKpis = remember(stats) { buildBacktestKpiTiles(stats) }
    val curveFromLabel = formatRangeEndpoint(stats.startDate, exactDay = stats.spanDays < 90L)
    val curveToLabel = if (range.preset != BrktRangePreset.Custom || range.toToday) {
        "Today"
    } else {
        formatRangeEndpoint(stats.endDate, exactDay = stats.spanDays < 90L)
    }
    val toggleSelect: (BrktVisualSelection) -> Unit = { hit ->
        selectedPeriod = if (selectedPeriod?.key == hit.key) null else hit
    }

    val isExpanded = expanded && stats.trades > 0

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            titleBar()
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp, 8.dp)) {
                item {
                    BrktBacktestHeaderBar(
                        range = range,
                        latestDate = latestDate,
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
                        onSelectTier = { tier = it },
                    )
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Txt(
                            "Binance ${range.metaDescription(latestDate)}, 3+0, ${capMode.shortLabel}, ${preset.shortLabel}",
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
                if (stats.trades == 0) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Txt("No trades in selected range", size = 15, weight = FontWeight.SemiBold)
                            Txt("Pick a wider date range or switch confidence tier", size = 12, color = Colors.Muted)
                            Box(
                                Modifier
                                    .padding(top = 4.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Colors.Surface)
                                    .press("Reset to All") {
                                        updateRange(BrktBacktestRange(preset = BrktRangePreset.All))
                                    }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                Alignment.Center,
                            ) { Txt("Reset to All", size = 12, color = Colors.Text, weight = FontWeight.SemiBold) }
                        }
                    }
                    return@LazyColumn
                }
                item {
                    Column(Modifier.padding(top = 9.dp, bottom = 14.dp), Arrangement.spacedBy(11.dp)) {
                        BrktBacktestHeroTotals(stats = stats, preset = preset, breakEven = breakEven)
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
                        BrktKpiGrid(backtestKpis)
                        StrategyHealthCard(
                            report = healthReport,
                            onSelectWindow = { healthWindowOverride = it },
                        )
                        BrktPerformanceCard(
                            mode = chartMode,
                            gran = gran,
                            zoom = zoom,
                            curve = stats.curve,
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
                            onMode = { chartMode = it; zoom = 1.0f },
                            onGran = { gran = it; zoom = 1.0f },
                            onZoom = { zoom = it },
                            onSelect = toggleSelect,
                            onClear = { selectedPeriod = null },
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
                if (filteredTrades.isEmpty() && selectedPeriod != null) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), Alignment.Center) {
                            Txt("No trades in ${selectedPeriod!!.label}", size = 12, color = Colors.Muted)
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
        }

        BrktUnifiedExpandedOverlay(
            visible = isExpanded,
            isBacktest = true,
            badgeText = tier.filterLabel,
            mode = chartMode,
            gran = gran,
            zoom = zoom,
            curve = stats.curve,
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
            onMode = { chartMode = it; zoom = 1.0f },
            onGran = { gran = it; zoom = 1.0f },
            onZoom = { zoom = it },
            onSelect = toggleSelect,
            onClear = { selectedPeriod = null },
            onClose = { expanded = false },
            lazyTradeTray = selectedPeriod?.let { sel ->
                {
                    if (filteredTrades.isEmpty()) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                                Txt("No trades in ${sel.label}", size = 11.5, color = Colors.Muted)
                            }
                        }
                    } else {
                        itemsIndexed(filteredTrades, key = { idx, tr -> "tray-bt-${tr.symbol}-${tr.closedAt}-${tr.openedAt}-$idx" }) { idx, trade ->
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
                                showDivider = idx < filteredTrades.lastIndex,
                                onClick = { activeSnapshot = trade.toSnapshot() },
                            )
                        }
                    }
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

/** R1-C Backtest header: [ All ] [ YTD ] [ Range v ] quick chips on left + floating Tier dropdown on right. */
@Composable
private fun BrktBacktestHeaderBar(
    range: BrktBacktestRange,
    latestDate: LocalDate,
    selectedTier: BrktConfidenceTier,
    configuredTier: BrktConfidenceTier,
    onPickAll: () -> Unit,
    onPickYtd: () -> Unit,
    onOpenRangePicker: () -> Unit,
    onSelectTier: (BrktConfidenceTier) -> Unit,
) {
    var tierMenuOpen by remember { mutableStateOf(false) }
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
                label = range.rangeChipLabel(latestDate),
                active = rangeOn,
                greenTint = rangeOn,
                trailingDown = true,
                contentDesc = "Custom date range",
                modifier = Modifier.weight(1f, fill = false),
                onClick = onOpenRangePicker,
            )
        }

        Box {
            val chevronRot = animatedChevronRotation(tierMenuOpen)
            Row(
                Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Colors.Surface)
                    .border(1.dp, if (tierMenuOpen) Colors.Green else Color(0xFF262C38), RoundedCornerShape(7.dp))
                    .press("Tier filter, ${selectedTier.filterLabel}") { tierMenuOpen = !tierMenuOpen }
                    .padding(horizontal = 9.dp),
                Arrangement.spacedBy(4.dp),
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

@Composable
internal fun HeaderChip(
    label: String,
    active: Boolean,
    greenTint: Boolean,
    trailingDown: Boolean,
    contentDesc: String,
    modifier: Modifier = Modifier,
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
            .padding(horizontal = 9.dp),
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
    curve: List<Float>,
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
    onMode: (BrktPerfMode) -> Unit,
    onGran: (VisualGranularity) -> Unit,
    onZoom: (Float) -> Unit,
    onSelect: (BrktVisualSelection) -> Unit,
    onClear: () -> Unit,
    onExpand: () -> Unit,
) {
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
                BrktEquityCurve(
                    curve = curve,
                    totalR = totalR,
                    fromLabel = curveFromLabel,
                    toLabel = curveToLabel,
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
                    Txt("$greenCnt / ${activeBars.size} green", size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                    BrktZoomControls(zoom = zoom, onZoomChange = onZoom)
                }
                BrktZoomableBarChart(
                    bars = bars,
                    isMonthGranularity = gran == VisualGranularity.Month,
                    zoom = zoom,
                    onZoomChange = onZoom,
                    selectedKey = selection?.key,
                    onSelect = onSelect,
                    modifier = Modifier.fillMaxWidth().height(216.dp),
                )
                BrktReadoutBar(
                    selection = selection,
                    emptyLabel = "Tap any bar to filter closed trades",
                    emptyTrailing = "${formatCount(totalTrades)} trades",
                    showClear = selection != null,
                    onClear = onClear,
                    useClearIcon = true,
                )
                BrktHeatmapFooter(
                    hint = "Scroll sideways or pinch zoom",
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
                        Txt("$greenMo / $totalMo green", size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                        Txt("Q4 to Q1, newest first", size = 10.5, color = Colors.Muted)
                    }
                    BrktQuarterlyMonthHeatmap(
                        blocks = monthBlocks,
                        selectedKey = selection?.key,
                        scale = monthHeatScale,
                        onSelect = onSelect,
                        modifier = Modifier.fillMaxWidth().height(216.dp),
                    )
                } else {
                    val activeDays = days.filter { it.trades > 0 }
                    val greenDays = activeDays.count { it.r > 1e-6 }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Txt("$greenDays / ${activeDays.size} green", size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                        Txt("Latest week on top + Wk", size = 10.5, color = Colors.Muted)
                    }
                    BrktSundayDayHeatmap(
                        blocks = dayBlocks,
                        selectedKey = selection?.key,
                        scale = 4.0,
                        onSelect = onSelect,
                        modifier = Modifier.fillMaxWidth().height(230.dp),
                    )
                }
                BrktReadoutBar(
                    selection = selection,
                    emptyLabel = if (gran == VisualGranularity.Month) "Tap any month or Qtr to filter" else "Tap any day or Wk to filter",
                    emptyTrailing = "${formatCount(totalTrades)} trades",
                    showClear = selection != null,
                    onClear = onClear,
                    useClearIcon = true,
                )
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
    badgeText: String,
    mode: BrktPerfMode,
    gran: VisualGranularity,
    zoom: Float,
    curve: List<Float>,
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
    onMode: (BrktPerfMode) -> Unit,
    onGran: (VisualGranularity) -> Unit,
    onZoom: (Float) -> Unit,
    onSelect: (BrktVisualSelection) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
    lazyTradeTray: (LazyListScope.() -> Unit)?,
    titlePrefix: String = if (isBacktest) "Brkt3" else "Live",
) {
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
        BrktPerfMode.Curve -> "${inR(totalR, 1)} across ${formatCount(totalTrades)} trades"
        BrktPerfMode.Bars -> "$greenBars / ${activeBars.size} green"
        BrktPerfMode.Heatmap -> if (gran == VisualGranularity.Month) "$greenMo / $totalMo green" else "$greenDays / ${activeDays.size} green"
    }
    val metaRight = when (mode) {
        BrktPerfMode.Curve -> "$curveFromLabel to $curveToLabel"
        BrktPerfMode.Bars -> null
        BrktPerfMode.Heatmap -> if (gran == VisualGranularity.Month) "Q4 to Q1, newest first" else "Latest week on top + Wk"
    }

    BrktExpandedVisualsOverlay(
        visible = visible,
        title = title,
        badgeText = badgeText,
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
        showFooter = mode != BrktPerfMode.Curve,
        useClearIcon = true,
        metaRow = {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt(
                    metaText,
                    size = 11,
                    color = if (mode == BrktPerfMode.Curve && totalR < 0) Colors.Red else Colors.Green,
                    weight = FontWeight.SemiBold,
                )
                if (metaRight != null) {
                    Txt(metaRight, size = 10.5, color = Colors.Muted)
                } else {
                    BrktZoomControls(zoom = zoom, onZoomChange = onZoom)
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
            mode == BrktPerfMode.Bars -> "Scroll sideways or pinch zoom"
            gran == VisualGranularity.Month -> "Q4 to Q1 newest first, tap month or Qtr"
            else -> "Latest week on top, tap day or Wk"
        },
        barSource = barSource,
        lazyTradeTray = if (mode != BrktPerfMode.Curve) lazyTradeTray else null,
    ) { viewportModifier ->
        when (mode) {
            BrktPerfMode.Curve -> {
                Box(
                    viewportModifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(VizViewport)
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                ) {
                    BrktEquityCurve(
                        curve = curve,
                        totalR = totalR,
                        fromLabel = curveFromLabel,
                        toLabel = curveToLabel,
                        modifier = Modifier.fillMaxSize(),
                        expandChart = true,
                    )
                }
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

private fun buildLiveKpiTiles(
    period: BrktPeriod,
    span: BrktSpan,
    now: Long,
    liveDays: List<BrktDayBucket>,
    greenMo: Int,
    totalMo: Int,
): List<BrktKpiTile> {
    val avgStop = period.avgStopPct?.let(::formatPctShare) ?: "-"
    val avgHoldMs = period.avgHoldMs ?: period.recent
        .mapNotNull { tr -> tr.openedAt?.let { (tr.time - it).coerceAtLeast(0L) } }
        .takeIf { it.isNotEmpty() }
        ?.average()
        ?.toLong()
    val avgHold = avgHoldMs?.let(::duration) ?: "-"
    val avgRPerTrade = if (period.trades == 0) 0.0 else period.r / period.trades
    val activeDays = liveDays.filter { it.trades > 0 }
    val greenDays = activeDays.count { it.r > 1e-6 }

    if (span == BrktSpan.Day || span == BrktSpan.Week) {
        val lastTile = if (span == BrktSpan.Day) {
            BrktKpiTile("Closed today", "${period.trades}")
        } else {
            BrktKpiTile("Green days", "$greenDays / ${activeDays.size}", Colors.Green)
        }
        return listOf(
            BrktKpiTile("Avg R / trade", inR(avgRPerTrade, 2), signColor(avgRPerTrade)),
            BrktKpiTile("Deepest drop", inR(period.deepestDrop, 1)),
            BrktKpiTile("Losing streak", "${period.losingStreak}"),
            BrktKpiTile("Avg hold", avgHold),
            BrktKpiTile("Avg stop", avgStop),
            lastTile,
        )
    }

    val spanDays = ((now - period.from).coerceAtLeast(DAY_MS.toLong()) / DAY_MS).coerceAtLeast(1.0)
    val rPerMonth = period.r / (spanDays / DAYS_PER_MONTH)
    val calmar = if (abs(period.deepestDrop) <= 1e-6) "-" else String.format(Locale.US, "%.1f", period.r / abs(period.deepestDrop))
    val tradesPerWeek = String.format(Locale.US, "%.1f", period.trades / (spanDays / 7.0))
    val greenTile = if (totalMo >= 2) {
        BrktKpiTile("Green months", "$greenMo / $totalMo", Colors.Green)
    } else {
        BrktKpiTile("Green days", "$greenDays / ${activeDays.size}", Colors.Green)
    }
    return listOf(
        BrktKpiTile("Avg / month", inR(rPerMonth, 1), signColor(rPerMonth)),
        BrktKpiTile("Deepest drop", inR(period.deepestDrop, 1)),
        BrktKpiTile("Calmar", calmar),
        BrktKpiTile("Trades / week", tradesPerWeek),
        greenTile,
        BrktKpiTile("Avg stop", avgStop),
    )
}

private fun buildBacktestKpiTiles(stats: BrktBacktestStats): List<BrktKpiTile> {
    if (stats.spanDays < 60L) {
        val activeDays = stats.days.filter { it.trades > 0 }
        val greenDays = activeDays.count { it.r > 1e-6 }
        return listOf(
            BrktKpiTile("Avg R / trade", inR(stats.rPerTrade, 2), signColor(stats.rPerTrade)),
            BrktKpiTile("Deepest drop", inR(-stats.maxDd, 1)),
            BrktKpiTile("Losing streak", "${stats.losingStreak}"),
            BrktKpiTile("Avg hold", stats.avgHoldMs?.let(::duration) ?: "-"),
            BrktKpiTile("Avg stop", stats.avgStopPct?.let(::formatPctShare) ?: "-"),
            BrktKpiTile("Green days", "$greenDays / ${activeDays.size}", Colors.Green),
        )
    }
    return listOf(
        BrktKpiTile("Avg / month", inR(stats.rPerMonth, 1), signColor(stats.rPerMonth)),
        BrktKpiTile("Deepest drop", inR(-stats.maxDd, 1)),
        BrktKpiTile("Calmar", String.format(Locale.US, "%.1f", stats.calmar)),
        BrktKpiTile("Trades / week", String.format(Locale.US, "%.1f", stats.tradesPerWeek)),
        BrktKpiTile("Green months", "${stats.greenMonths} / ${stats.totalMonths}", Colors.Green),
        BrktKpiTile("Green years", "${stats.greenYears} / ${stats.totalYears}", Colors.Green),
    )
}

@Composable
internal fun BrktKpiGrid(tiles: List<BrktKpiTile>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in tiles.chunked(3)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                for (tile in row) {
                    BrktTile(
                        name = tile.name,
                        value = tile.value,
                        modifier = Modifier.weight(1f),
                        valueColor = tile.valueColor,
                        compact = true,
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

private fun LazyListScope.brktGroupedLiveTradeItems(
    grouped: List<BrktGroupedItem<BrktClosedTrade>>,
    now: Long,
    onSelectTrade: (BrktClosedTrade) -> Unit,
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
                    timestampText = brktRowTimestamp(trade.time, now, useUtc = false),
                    r = trade.r,
                    durationText = trade.openedAt?.let { duration((trade.time - it).coerceAtLeast(0L)) },
                    showDivider = entry.showDivider,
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
    Row(Modifier.fillMaxWidth().background(Colors.Surface, RoundedCornerShape(8.dp))) {
        for (span in BrktSpan.entries) {
            val on = span == current
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .semantics { selected = on }
                    .press(role = Role.Tab) { onPick(span) }
                    .padding(4.dp)
                    .background(if (on) Colors.Selected else Color.Transparent, RoundedCornerShape(6.dp)),
                Alignment.Center,
            ) { Txt(span.name, size = 13, color = if (on) Colors.Text else Colors.Muted, weight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun BrktLiveHeroTotals(period: BrktPeriod, breakEven: Double) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        val (_, verdict) = brktWinVerdictOf(period.won, period.trades, breakEven)
        Column {
            Txt("Win rate", size = 12, color = Colors.Muted)
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                BigText(wholePct(period.total.rate), Colors.Text)
                Box(
                    Modifier
                        .background(verdict.bg, RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    Alignment.Center,
                ) { Txt(verdict.badge, size = 11, color = verdict.fg, weight = FontWeight.SemiBold) }
            }
            val hint = if (period.trades < RESULTS_FEW_TRADES) ", too few to judge" else ""
            Txt("${period.won} of ${period.trades} won$hint", size = 12, color = Colors.Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Txt("After fees", size = 12, color = Colors.Muted)
            BigText(inR(period.r), signColor(period.r))
            val risk = period.risk?.let { " (1R = ${money(it, plus = false)})" }.orEmpty()
            Txt(money(period.dollars) + risk, size = 12, color = Colors.Muted)
        }
    }

@Composable
private fun BrktBacktestHeroTotals(
    stats: BrktBacktestStats,
    preset: BrktPreset,
    breakEven: Double,
) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
    val (_, verdict) = brktWinVerdictOf(stats.wins, stats.trades, breakEven)
    val badgeText = if (stats.trades >= RESULTS_FEW_TRADES && verdict.badge.startsWith("Above")) {
        "Above ${preset.breakEvenPct}%"
    } else {
        verdict.badge
    }
    Column {
        Txt("Win rate", size = 11.5, color = Colors.Muted)
        Row(Modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            BigText(wholePct(stats.winRate), Colors.Text)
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
        BigText(inR(stats.totalR, 1), signColor(stats.totalR))
        val sub = if (stats.spanDays >= 30L) {
            "${inR(stats.rPerMonth, 1)}/mo, ${inR(stats.rPerYear, 1)}/yr"
        } else {
            "${inR(stats.rPerTrade, 2)}/trade"
        }
        Txt(sub, size = 11.5, color = Colors.Muted)
    }
}

@Composable
internal fun BigText(text: String, color: Color) =
    Txt(text, Modifier.height(30.dp).wrapContentHeight(unbounded = true), 25, color, FontWeight.SemiBold)

@Composable
private fun BrktEquityCurve(
    curve: List<Float>,
    totalR: Double,
    fromLabel: String,
    toLabel: String,
    modifier: Modifier = Modifier,
    expandChart: Boolean = false,
) {
    val measurer = rememberTextMeasurer()
    val total = inR(totalR)
    val color = signColor(totalR)
    val sampled = remember(curve) { sampleCurve(curve) }
    Column(modifier) {
        val plotMod = if (expandChart) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth().height(122.dp)
        Box(
            plotMod
                .semantics { contentDescription = "Running total, ending at $total" }
                .drawBehind {
                    val values = listOf(0f) + sampled
                    val high = values.max() + CURVE_ROOM
                    val low = values.min() - CURVE_ROOM
                    val span = (high - low).coerceAtLeast(0.01f)
                    val right = size.width - 48.dp.toPx()
                    val steps = (values.size - 1).coerceAtLeast(1)
                    fun y(value: Float) = (high - value) / span * size.height
                    val line = Path()
                    values.forEachIndexed { i, value ->
                        val x = right * i / steps
                        if (i == 0) line.moveTo(x, y(value)) else line.lineTo(x, y(value))
                    }
                    val area = Path().apply {
                        addPath(line)
                        lineTo(right, y(0f))
                        lineTo(0f, y(0f))
                        close()
                    }
                    drawPath(area, color, alpha = 0.12f)
                    val dashes = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                    drawLine(Color(0xFF3A404C), Offset(0f, y(0f)), Offset(right, y(0f)), 1.dp.toPx(), pathEffect = dashes)
                    drawPath(line, color, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
                    val end = y(values.last())
                    drawCircle(color, 3.5.dp.toPx(), Offset(right, end))
                    fun label(text: String, y: Float, labelColor: Color, weight: FontWeight) {
                        val layout = measurer.measure(text, textStyle(11, labelColor, weight))
                        drawText(
                            layout,
                            topLeft = Offset(
                                size.width - layout.size.width,
                                (y - layout.size.height / 2f).coerceIn(0f, size.height - layout.size.height),
                            ),
                        )
                    }
                    label("0R", y(0f), Colors.Muted, FontWeight.Normal)
                    if (abs(end - y(0f)) > 14.dp.toPx()) label(total, end, color, FontWeight.SemiBold)
                },
        )
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, end = 48.dp), Arrangement.SpaceBetween) {
            Txt(fromLabel, size = 11, color = Colors.Muted)
            Txt(toLabel, size = 11, color = Colors.Muted)
        }
    }
}

@Composable
private fun BrktTile(
    name: String,
    value: String,
    modifier: Modifier,
    valueColor: Color = Colors.Text,
    compact: Boolean = false,
) {
    Column(
        modifier
            .background(Colors.Surface, RoundedCornerShape(8.dp))
            .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 6.dp else 8.dp),
    ) {
        Txt(name, size = if (compact) 10.5 else 12.0, color = Colors.Muted)
        Txt(value, size = if (compact) 13.0 else 14.0, color = valueColor, weight = FontWeight.SemiBold)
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
