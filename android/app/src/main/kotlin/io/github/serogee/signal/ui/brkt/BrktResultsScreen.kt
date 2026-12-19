package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import io.github.serogee.signal.data.BRKT_BACKTEST_END
import io.github.serogee.signal.data.BRKT_BACKTEST_YEARS
import io.github.serogee.signal.data.BrktBacktestData
import io.github.serogee.signal.data.BrktBacktestStats
import io.github.serogee.signal.data.BrktClosedTrade
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktDayBucket
import io.github.serogee.signal.data.BrktPeriod
import io.github.serogee.signal.data.BrktResults
import io.github.serogee.signal.data.BrktTierBreakdown
import io.github.serogee.signal.data.BrktWinRange
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.brktGreenMonths
import io.github.serogee.signal.data.brktGroupByMonthBars
import io.github.serogee.signal.data.brktGroupBySundayCalendar
import io.github.serogee.signal.data.brktGroupByYearQuarters
import io.github.serogee.signal.data.brktLiveDayBuckets
import io.github.serogee.signal.data.wilson95
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.StrategyTitleBar
import io.github.serogee.signal.ui.dayOf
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
import io.github.serogee.signal.ui.timeOf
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

private enum class LiveChartMode { Curve, Bars, Heatmap }
private enum class BacktestVisualMode { Bars, Heatmap }
private enum class VisualGranularity { Month, Day }

private const val FEW_TRADES = 20
private const val MIN_RANGE_TRADES = 5
private const val CURVE_ROOM = 0.375f

private data class WinVerdict(
    val badge: String,
    val detail: String,
    val fg: Color,
    val bg: Color,
)

private fun winVerdictOf(won: Int, trades: Int, breakEven: Double): Pair<BrktWinRange, WinVerdict> {
    val range = wilson95(won, trades)
    val beLabel = wholePct(breakEven)
    val verdict = when {
        trades < FEW_TRADES -> WinVerdict("Too few", "Need more trades", Colors.Muted, Colors.Raised)
        range.low >= breakEven -> WinVerdict("Above $beLabel", "Confirmed above BE", Colors.Green, Colors.GreenBack)
        range.high < breakEven -> WinVerdict("Below $beLabel", "Confirmed below BE", Colors.Red, Colors.RedBack)
        else -> WinVerdict("Settling", "Still crosses $beLabel", Colors.Yellow, Colors.YellowBack)
    }
    return range to verdict
}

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

/**
 * Isolated Brkt Results screen with unified top-right Live | Backtest switch and shared
 * Quarterly Month, Sunday-start Day (+ Wk), and dense zoomable R Bar visuals.
 */
@Composable
fun BrktResultsScreen(
    results: Read<BrktResults>?,
    now: Long,
    start: BrktSpan = BrktSpan.Month,
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
    initialBacktest: Boolean = false,
) = Column(Modifier.fillMaxSize()) {
    var showBacktest by rememberSaveable { mutableStateOf(initialBacktest) }
    val value = results?.value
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
    if (showBacktest) {
        BrktBacktestResultsBody(
            defaultTier = value?.minConfidence ?: BrktConfidenceTier.MED,
            customRef = value != null && value.backtest == null,
        )
        return@Column
    }
    if (value == null) {
        if (results != null) Message("No Brkt results yet", "Start the server")
        return@Column
    }
    BrktLiveResultsBody(
        value = value,
        now = now,
        start = start,
        onOpenBacktest = { showBacktest = true },
    )
}

@Composable
private fun BrktLiveResultsBody(
    value: BrktResults,
    now: Long,
    start: BrktSpan,
    onOpenBacktest: () -> Unit,
) {
    var span by rememberSaveable { mutableStateOf(start) }
    var chartMode by rememberSaveable { mutableStateOf(LiveChartMode.Curve) }
    var gran by rememberSaveable { mutableStateOf(VisualGranularity.Day) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.0f) }
    var selectedPeriod by remember(span, chartMode, gran) { mutableStateOf<BrktVisualSelection?>(null) }

    val period = span.of(value)
    val liveDays = remember(period) { liveBucketsOf(period) }
    val (greenMo, totalMo) = remember(liveDays) { brktGreenMonths(liveDays) }
    val filteredRecent = remember(period.recent, selectedPeriod) {
        val sel = selectedPeriod ?: return@remember period.recent
        period.recent.filter { sel.matches(localDateOf(it.time)) }
    }
    val hasLiveTiers = value.allByTier.totalTrades > 0

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp, 8.dp)) {
        item { BrktSpanPicker(span) { span = it } }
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
                                .press("View 6y Backtest", onClick = onOpenBacktest)
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            Alignment.Center,
                        ) { Txt("View 6y Backtest", size = 12, color = Colors.Text, weight = FontWeight.SemiBold) }
                    }
                    if (hasLiveTiers) {
                        BrktConfidenceAudit(value.allByTier, value.minConfidence, value.breakEven)
                    }
                }
            }
            return@LazyColumn
        }
        item {
            Column(Modifier.padding(top = 8.dp, bottom = 14.dp), Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Txt("1h, ${short(value.atrMult)}x ATR (${value.minConfidence.filterLabel})", size = 11.5, color = Colors.Muted)
                    if (value.backtest != null) {
                        Txt("Default 3+0", size = 11.5, color = Colors.Muted)
                    }
                }
                BrktTotals(period, value.breakEven)
                BrktBreakEven(value, period)
                BrktLivePerformanceCard(
                    period = period,
                    span = span,
                    now = now,
                    liveDays = liveDays,
                    chartMode = chartMode,
                    gran = gran,
                    zoom = zoom,
                    selection = selectedPeriod,
                    onMode = { chartMode = it; zoom = 1.0f },
                    onGran = { gran = it; zoom = 1.0f },
                    onZoom = { zoom = it },
                    onSelect = { hit ->
                        selectedPeriod = if (selectedPeriod?.key == hit.key) null else hit
                    },
                    onClear = { selectedPeriod = null },
                )
                Row(Modifier, Arrangement.spacedBy(6.dp)) {
                    val avgStop = period.avgStopPct?.let(::formatPctShare) ?: "-"
                    BrktTile("Avg stop", avgStop, Modifier.weight(1f))
                    if (totalMo >= 2) {
                        BrktTile("Green months", "$greenMo / $totalMo", Modifier.weight(1f), valueColor = Colors.Green)
                    } else {
                        BrktTile("Losing streak", "${period.losingStreak}", Modifier.weight(1f))
                    }
                    BrktTile("Deepest drop", inR(period.deepestDrop), Modifier.weight(1f))
                }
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
            Box(Modifier.fillMaxWidth().height(1.dp).lineBelow())
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Txt("Closed trades", size = 12, color = Colors.Text, weight = FontWeight.SemiBold)
                Txt("${filteredRecent.size} shown", size = 11.5, color = Colors.Muted)
            }
        }
        if (filteredRecent.isEmpty() && selectedPeriod != null) {
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), Alignment.Center) {
                    Txt("No recent trades in ${selectedPeriod!!.label}", size = 12, color = Colors.Muted)
                }
            }
        } else {
            items(filteredRecent) { BrktTradeRow(it, now) }
        }
    }
}

@Composable
private fun BrktLivePerformanceCard(
    period: BrktPeriod,
    span: BrktSpan,
    now: Long,
    liveDays: List<BrktDayBucket>,
    chartMode: LiveChartMode,
    gran: VisualGranularity,
    zoom: Float,
    selection: BrktVisualSelection?,
    onMode: (LiveChartMode) -> Unit,
    onGran: (VisualGranularity) -> Unit,
    onZoom: (Float) -> Unit,
    onSelect: (BrktVisualSelection) -> Unit,
    onClear: () -> Unit,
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
            BrktSegmentSwitch(
                labels = listOf("Curve", "Bars", "Heatmap"),
                selectedIndex = chartMode.ordinal,
                trackColor = VizSurface2,
                thumbColor = VizPill,
                compact = true,
                modifier = Modifier.width(178.dp),
                onSelect = { onMode(LiveChartMode.entries[it]) },
            )
        }
        when (chartMode) {
            LiveChartMode.Curve -> BrktCurve(period, span, now)
            LiveChartMode.Bars -> {
                BrktSegmentSwitch(
                    labels = listOf("Month", "Day"),
                    selectedIndex = gran.ordinal,
                    trackColor = VizSurface2,
                    thumbColor = VizPill,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = { onGran(VisualGranularity.entries[it]) },
                )
                val bars = remember(liveDays, gran) {
                    if (gran == VisualGranularity.Month) {
                        brktGroupByMonthBars(liveDays).map { m ->
                            BrktBarItem(
                                key = m.yearMonth.toString(),
                                shortLabel = monthShort(m.yearMonth.monthValue),
                                emphasizeLabel = m.yearMonth.monthValue == 1,
                                r = m.r,
                                won = m.won,
                                lost = m.lost,
                                selection = BrktVisualSelection.Month(m),
                            )
                        }
                    } else {
                        liveDays.filter { it.trades > 0 }.map { d ->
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
                }
                val greenCnt = bars.count { it.r > 1e-6 }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Txt("$greenCnt / ${bars.size} green", size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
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
                    emptyTrailing = "${period.trades} trades",
                    showClear = selection != null,
                    onClear = onClear,
                )
            }
            LiveChartMode.Heatmap -> {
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
                    val blocks = remember(liveDays) {
                        brktGroupByYearQuarters(liveDays, includeEmptyQuarters = false)
                    }
                    val (gm, tm) = remember(liveDays) { brktGreenMonths(liveDays) }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Txt("$gm / $tm green", size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                        Txt("Quarterly Q1 to Q4", size = 10.5, color = Colors.Muted)
                    }
                    BrktQuarterlyMonthHeatmap(
                        blocks = blocks,
                        selectedKey = selection?.key,
                        scale = 8.0,
                        onSelect = onSelect,
                        modifier = Modifier.fillMaxWidth().height(216.dp),
                    )
                } else {
                    val today = remember(now) { localDateOf(now) }
                    val blocks = remember(liveDays, today) {
                        val cap = maxOf(today, liveDays.maxOfOrNull { it.date } ?: today)
                        brktGroupBySundayCalendar(liveDays, maxDate = cap)
                    }
                    val activeDays = liveDays.filter { it.trades > 0 }
                    val greenDays = activeDays.count { it.r > 1e-6 }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Txt("$greenDays / ${activeDays.size} green", size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                        Txt("Sunday start + Wk", size = 10.5, color = Colors.Muted)
                    }
                    BrktSundayDayHeatmap(
                        blocks = blocks,
                        selectedKey = selection?.key,
                        scale = 4.0,
                        onSelect = onSelect,
                        modifier = Modifier.fillMaxWidth().height(230.dp),
                    )
                }
                BrktReadoutBar(
                    selection = selection,
                    emptyLabel = if (gran == VisualGranularity.Month) "Tap any month or Qtr to filter" else "Tap any day or Wk to filter",
                    emptyTrailing = "${period.trades} trades",
                    showClear = selection != null,
                    onClear = onClear,
                )
            }
        }
    }
}

/**
 * Offline 2021 to 2026 Binance FULL 3+0 backtest dashboard fitting cleanly inside one screen
 * using the exact same Quarterly Month, Sunday-start Day (+ Wk), and dense zoomable R Bar visuals.
 */
@Composable
private fun BrktBacktestResultsBody(
    defaultTier: BrktConfidenceTier,
    customRef: Boolean,
) {
    val context = LocalContext.current
    val bundle = remember(context) { BrktBacktestData.load(context) }
    var tier by rememberSaveable(defaultTier) { mutableStateOf(defaultTier) }
    var visual by rememberSaveable { mutableStateOf(BacktestVisualMode.Heatmap) }
    var gran by rememberSaveable { mutableStateOf(VisualGranularity.Month) }
    var selectedYear by rememberSaveable { mutableStateOf<Int?>(2025) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.0f) }
    var picked by remember(tier, visual, gran, selectedYear) { mutableStateOf<BrktVisualSelection?>(null) }

    val stats: BrktBacktestStats = bundle.of(tier)
    val isHeatmap = visual == BacktestVisualMode.Heatmap
    val activeDayYear = selectedYear ?: 2025

    val monthBlocks = remember(stats) {
        brktGroupByYearQuarters(stats.days, years = BRKT_BACKTEST_YEARS, includeEmptyQuarters = true)
    }
    val dayBlocks = remember(stats, activeDayYear) {
        val yearDays = stats.days.filter { it.date.year == activeDayYear }
        val allMonths = (1..12).map { YearMonth.of(activeDayYear, it) }
        brktGroupBySundayCalendar(
            days = yearDays,
            months = allMonths,
            maxDate = if (activeDayYear == BRKT_BACKTEST_END.year) BRKT_BACKTEST_END else null,
        )
    }
    val bars = remember(stats, gran, selectedYear) {
        if (gran == VisualGranularity.Month) {
            brktGroupByMonthBars(stats.days, fillGaps = true).map { m ->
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
            val filtered = if (selectedYear == null) stats.days else stats.days.filter { it.date.year == selectedYear }
            filtered.map { d ->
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
    }

    val defaultSelection: BrktVisualSelection? = remember(stats, isHeatmap, gran, activeDayYear, bars) {
        when {
            !isHeatmap -> bars.lastOrNull()?.selection
            gran == VisualGranularity.Month -> brktGroupByMonthBars(stats.days).lastOrNull()?.let(BrktVisualSelection::Month)
            else -> stats.days.lastOrNull { it.date.year == activeDayYear }?.let(BrktVisualSelection::Day)
        }
    }
    val shownSelection = picked ?: defaultSelection

    val statText = when {
        !isHeatmap -> {
            val active = bars.filter { it.trades > 0 }
            val green = active.count { it.r > 1e-6 }
            "$green / ${active.size} green"
        }
        gran == VisualGranularity.Month -> "${stats.greenMonths} / ${stats.totalMonths} green"
        else -> {
            val active = stats.days.filter { it.date.year == activeDayYear && it.trades > 0 }
            val green = active.count { it.r > 1e-6 }
            "$green / ${active.size} green ($activeDayYear)"
        }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BrktSegmentSwitch(
            labels = listOf("Low+", "Med+", "High"),
            selectedIndex = tier.ordinal,
            trackColor = Colors.Surface,
            thumbColor = VizPill,
            modifier = Modifier.fillMaxWidth(),
            onSelect = { tier = BrktConfidenceTier.entries[it] },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt("Binance 2021 to 2026, 3+0, 3x ATR, 2R", size = 11, color = Colors.Muted)
            Txt(if (customRef) "Default ref" else "Flat 1x", size = 11, color = Colors.Text, weight = FontWeight.SemiBold)
        }
        // Hero totals (R-only, zero simulated dollars).
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
            Column {
                Txt("Win rate", size = 11, color = Colors.Muted)
                Row(Modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                    BigText(wholePct(stats.winRate), Colors.Text)
                    Box(
                        Modifier
                            .background(Colors.GreenBack, RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        Alignment.Center,
                    ) { Txt("Above 34%", size = 10.5, color = Colors.Green, weight = FontWeight.SemiBold) }
                }
                Txt("${formatCount(stats.wins)} of ${formatCount(stats.trades)} won", size = 11, color = Colors.Muted)
            }
            Column(horizontalAlignment = Alignment.End) {
                Txt("After fees (6y)", size = 11, color = Colors.Muted)
                BigText(inR(stats.totalR, 1), Colors.Green)
                Txt(
                    "${inR(stats.rPerMonth, 1)}/mo, ${inR(stats.rPerYear, 1)}/yr",
                    size = 11,
                    color = Colors.Muted,
                )
            }
        }
        // Compact 2x3 KPI grid with Green months fraction (replaces Red months %).
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                BrktTile("Avg / month", inR(stats.rPerMonth, 1), Modifier.weight(1f), valueColor = Colors.Green, compact = true)
                BrktTile("Deepest drop", inR(-stats.maxDd, 1), Modifier.weight(1f), compact = true)
                BrktTile("Calmar", String.format(Locale.US, "%.1f", stats.calmar), Modifier.weight(1f), compact = true)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                BrktTile("Trades / week", String.format(Locale.US, "%.1f", stats.tradesPerWeek), Modifier.weight(1f), compact = true)
                BrktTile("Green months", "${stats.greenMonths} / ${stats.totalMonths}", Modifier.weight(1f), valueColor = Colors.Green, compact = true)
                BrktTile("Green years", "${stats.greenYears} / ${stats.totalYears}", Modifier.weight(1f), valueColor = Colors.Green, compact = true)
            }
        }
        // Main Visuals Card fills remaining viewport height cleanly with zero bottom cutoff.
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Colors.Surface, RoundedCornerShape(11.dp))
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Row(Modifier, Arrangement.spacedBy(7.dp), Alignment.Bottom) {
                    Txt(if (isHeatmap) "Heatmap" else "R bars", size = 12.5, weight = FontWeight.SemiBold)
                    Txt(statText, size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                }
                BrktSlidingSwitch(
                    firstLabel = "Bars",
                    secondLabel = "Heatmap",
                    selectedSecond = isHeatmap,
                    palette = BrktPanelPalette(surface = VizSurface2, control = VizPill, divider = Colors.Line),
                    compact = true,
                    tapAnywhereFlips = true,
                    modifier = Modifier.width(126.dp),
                    onSelectSecond = {
                        visual = if (it) BacktestVisualMode.Heatmap else BacktestVisualMode.Bars
                        zoom = 1.0f
                    },
                )
            }
            BrktSegmentSwitch(
                labels = listOf("Month", "Day"),
                selectedIndex = gran.ordinal,
                trackColor = VizSurface2,
                thumbColor = VizPill,
                compact = true,
                modifier = Modifier.fillMaxWidth(),
                onSelect = {
                    gran = VisualGranularity.entries[it]
                    zoom = 1.0f
                },
            )
            val showYearStrip = gran == VisualGranularity.Day
            val showZoom = !isHeatmap
            if (showYearStrip || showZoom) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    if (showYearStrip) {
                        val choices: List<Int?> = if (isHeatmap) BRKT_BACKTEST_YEARS else listOf(null) + BRKT_BACKTEST_YEARS
                        val current: Int? = if (isHeatmap) activeDayYear else selectedYear
                        BrktYearStrip(
                            choices = choices,
                            selected = current,
                            onSelect = { selectedYear = it },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Txt("Left axis = R", Modifier.weight(1f), size = 10.5, color = Colors.Muted)
                    }
                    if (showZoom) {
                        BrktZoomControls(zoom = zoom, onZoomChange = { zoom = it })
                    }
                }
            }
            if (isHeatmap) {
                if (gran == VisualGranularity.Month) {
                    BrktQuarterlyMonthHeatmap(
                        blocks = monthBlocks,
                        selectedKey = shownSelection?.key,
                        scale = if (tier == BrktConfidenceTier.HIGH) 14.0 else 18.0,
                        onSelect = { picked = it },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    BrktSundayDayHeatmap(
                        blocks = dayBlocks,
                        selectedKey = shownSelection?.key,
                        scale = 4.0,
                        onSelect = { picked = it },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            } else {
                BrktZoomableBarChart(
                    bars = bars,
                    isMonthGranularity = gran == VisualGranularity.Month,
                    zoom = zoom,
                    onZoomChange = { zoom = it },
                    selectedKey = shownSelection?.key,
                    onSelect = { picked = it },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            BrktReadoutBar(
                selection = shownSelection,
                emptyLabel = "Tap any period",
                emptyTrailing = "${formatCount(stats.trades)} trades",
            )
            BrktHeatmapFooter(
                hint = when {
                    !isHeatmap -> "Scroll sideways or pinch zoom"
                    gran == VisualGranularity.Month -> "Quarterly rows, tap month or Q1-Q4"
                    else -> "Sunday start, tap day or Wk"
                },
                isHeatmap = isHeatmap,
            )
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
private fun BrktTotals(period: BrktPeriod, breakEven: Double) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        val (_, verdict) = winVerdictOf(period.won, period.trades, breakEven)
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
            val hint = if (period.trades < FEW_TRADES) ", too few to judge" else ""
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
private fun BigText(text: String, color: Color) =
    Txt(text, Modifier.height(30.dp).wrapContentHeight(unbounded = true), 25, color, FontWeight.SemiBold)

@Composable
private fun BrktBreakEven(results: BrktResults, period: BrktPeriod) = Column {
    val (range, verdict) = winVerdictOf(period.won, period.trades, results.breakEven)
    val showRange = period.trades >= MIN_RANGE_TRADES
    RateBar(
        count = period.total,
        breakEven = results.breakEven,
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
                    append(if (showRange) "${wholePct(range.low)} to ${wholePct(range.high)}" else "not enough trades")
                }
            },
            size = 12,
            color = Colors.Muted,
        )
        Txt(verdict.detail, size = 11.5, color = verdict.fg, weight = FontWeight.Medium)
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) {
        Txt(namedValue("Break-even", wholePct(results.breakEven)), size = 12, color = Colors.Muted)
        if (results.backtest != null) {
            Txt(namedValue("Backtest", wholePct(results.backtest)), size = 12, color = Colors.Muted)
        }
    }
}

private fun namedValue(name: String, value: String): AnnotatedString = buildAnnotatedString {
    append("$name ")
    withStyle(SpanStyle(Colors.Text)) { append(value) }
}

@Composable
private fun RateBar(
    count: Count,
    breakEven: Double,
    modifier: Modifier,
    mark: Boolean = false,
    range: BrktWinRange? = null,
    rangeColor: Color = Colors.Muted,
) {
    Box(
        modifier.drawBehind {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(Colors.Raised, cornerRadius = round)
            val color = if (count.rate >= breakEven) Colors.Green else Colors.Red
            val width = size.width * count.rate.toFloat()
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

@Composable
private fun BrktCurve(period: BrktPeriod, span: BrktSpan, now: Long) = Column {
    val measurer = rememberTextMeasurer()
    val total = inR(period.r)
    val color = signColor(period.r)
    Box(
        Modifier
            .fillMaxWidth()
            .height(112.dp)
            .semantics { contentDescription = "Running total, ending at $total" }
            .drawBehind {
                val values = listOf(0f) + period.curve
                val high = values.max() + CURVE_ROOM
                val low = values.min() - CURVE_ROOM
                val right = size.width - 46.dp.toPx()
                fun y(value: Float) = (high - value) / (high - low) * size.height
                val line = Path()
                values.forEachIndexed { i, value ->
                    val x = right * i / (values.size - 1)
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
                fun label(text: String, y: Float, color: Color, weight: FontWeight) {
                    val layout = measurer.measure(text, textStyle(11, color, weight))
                    drawText(layout, topLeft = Offset(size.width - layout.size.width, y - layout.size.height / 2f))
                }
                label("0R", y(0f), Colors.Muted, FontWeight.Normal)
                if (abs(end - y(0f)) > 14.dp.toPx()) label(total, end, color, FontWeight.SemiBold)
            },
    )
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, end = 46.dp), Arrangement.SpaceBetween) {
        Txt(if (span == BrktSpan.Day) shortTime(period.from) else dayOf(period.from, now), size = 11, color = Colors.Muted)
        Txt(if (span == BrktSpan.Day) "Now" else "Today", size = 11, color = Colors.Muted)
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
        Triple("High (3-4/4)", Count(tiers.high.won, tiers.high.trades), BrktConfidenceTier.HIGH),
        Triple("Med (2/4)", Count(tiers.med.won, tiers.med.trades), BrktConfidenceTier.MED),
        Triple("Low (0-1/4)", Count(tiers.low.won, tiers.low.trades), BrktConfidenceTier.LOW),
    )
    for ((name, count, tier) in rows) {
        val tone = if (tier.meets(minConfidence)) Colors.Text else Colors.Muted
        BrktSplit(name, count, breakEven, nameColor = tone, rateColor = tone)
    }
}

@Composable
private fun BrktSplit(
    name: String,
    count: Count,
    breakEven: Double,
    nameColor: Color = Colors.Text,
    rateColor: Color = Colors.Text,
) {
    Row(Modifier.fillMaxWidth().height(30.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Txt(name, Modifier.width(104.dp), 13, color = nameColor)
        RateBar(count, breakEven, Modifier.weight(1f).height(6.dp))
        Txt("${count.won}/${count.trades}", Modifier.width(62.dp), 13, Colors.Muted, align = TextAlign.End)
        val rate = if (count.trades == 0) "-" else wholePct(count.rate)
        Txt(rate, Modifier.width(38.dp), 13, color = rateColor, weight = FontWeight.SemiBold, align = TextAlign.End)
    }
}

@Composable
private fun BrktTradeRow(trade: BrktClosedTrade, now: Long) {
    Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (trade.won) IconView(Icon.Check, 18, Colors.Green, 2.6, label = "Won")
        else IconView(Icon.Cross, 18, Colors.Red, 3, label = "Lost")
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Txt(symbolText(trade.symbol), weight = FontWeight.SemiBold)
                SideTag(trade.side)
                if (trade.confidenceTier != null && trade.confidenceScore != null) {
                    BrktTierBadge(trade.confidenceTier, trade.confidenceScore, compact = true)
                }
            }
            Txt("${formatPctShare(trade.slPct)} SL", size = 12, color = Colors.Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Txt(inR(trade.r, 2), color = if (trade.won) Colors.Green else Colors.Red, weight = FontWeight.SemiBold)
            Txt("${dayOf(trade.time, now)}, ${timeOf(trade.time)}", size = 12, color = Colors.Muted)
        }
    }
}
