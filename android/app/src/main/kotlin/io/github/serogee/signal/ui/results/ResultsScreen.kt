package io.github.serogee.signal.ui.results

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
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BrktDayBucket
import io.github.serogee.signal.data.BrktMonthCalendarBlock
import io.github.serogee.signal.data.BrktYearQuarterBlock
import io.github.serogee.signal.data.ClosedTrade
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.Period
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Results
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.V5BacktestData
import io.github.serogee.signal.data.V5BacktestList
import io.github.serogee.signal.data.V5BacktestStats
import io.github.serogee.signal.data.V5_BACKTEST_END
import io.github.serogee.signal.data.V5_BACKTEST_YEARS
import io.github.serogee.signal.data.brktGreenMonths
import io.github.serogee.signal.data.brktGroupByMonthBars
import io.github.serogee.signal.data.brktGroupBySundayCalendar
import io.github.serogee.signal.data.brktGroupByYearQuarters
import io.github.serogee.signal.data.brktLiveDayBuckets
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.StrategyTitleBar
import io.github.serogee.signal.ui.brkt.BrktBarItem
import io.github.serogee.signal.ui.brkt.BrktExpandButton
import io.github.serogee.signal.ui.brkt.BrktExpandedVisualsOverlay
import io.github.serogee.signal.ui.brkt.BrktHeatmapFooter
import io.github.serogee.signal.ui.brkt.BrktPanelPalette
import io.github.serogee.signal.ui.brkt.BrktQuarterlyMonthHeatmap
import io.github.serogee.signal.ui.brkt.BrktRateBar
import io.github.serogee.signal.ui.brkt.BrktReadoutBar
import io.github.serogee.signal.ui.brkt.BrktSegmentSwitch
import io.github.serogee.signal.ui.brkt.BrktSlidingSwitch
import io.github.serogee.signal.ui.brkt.BrktSundayDayHeatmap
import io.github.serogee.signal.ui.brkt.BrktVisualSelection
import io.github.serogee.signal.ui.brkt.BrktWinRangeSection
import io.github.serogee.signal.ui.brkt.BrktYearStrip
import io.github.serogee.signal.ui.brkt.BrktZoomControls
import io.github.serogee.signal.ui.brkt.BrktZoomableBarChart
import io.github.serogee.signal.ui.brkt.RESULTS_FEW_TRADES
import io.github.serogee.signal.ui.brkt.VizPill
import io.github.serogee.signal.ui.brkt.VizSurface2
import io.github.serogee.signal.ui.brkt.brktPanelPalette
import io.github.serogee.signal.ui.brkt.brktWinVerdictOf
import io.github.serogee.signal.ui.brkt.monthShort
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

enum class Span(val of: (Results) -> Period) {
    Day({ it.day }),
    Week({ it.week }),
    Month({ it.month }),
    All({ it.all }),
}

private enum class V5LiveChartMode { Curve, Bars, Heatmap }
private enum class V5BacktestVisualMode { Bars, Heatmap }
private enum class V5VisualGranularity { Month, Day }

/** Space above and below the curve, in R. */
private const val ROOM = 0.375f

private val Count.rate get() = if (trades == 0) 0.0 else won.toDouble() / trades
private val Period.total get() = Count(won, trades)

private fun inR(value: Double, digits: Int = 1) = signed(value, digits) + "R"
private fun sign(value: Double) = if (value < 0) Colors.Red else Colors.Green
private fun whole(share: Double) = percent(share, 0, plus = false)
private fun formatCount(value: Int) = String.format(Locale.US, "%,d", value)

/** −$1.20 */
private fun money(value: Double, plus: Boolean = true): String =
    signed(value, 2, plus).let { if (it[0].isDigit()) "$$it" else "${it[0]}$${it.drop(1)}" }

private fun localDateOf(timeMillis: Long): LocalDate =
    Instant.ofEpochMilli(timeMillis).atZone(ZoneId.systemDefault()).toLocalDate()

/** Uses server daily buckets when available, or derives them from recent closed trades for older summaries. */
private fun liveBucketsOf(period: Period): List<BrktDayBucket> {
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

private fun liveBarsOf(liveDays: List<BrktDayBucket>, gran: V5VisualGranularity): List<BrktBarItem> =
    if (gran == V5VisualGranularity.Month) {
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

/**
 * V5 Results screen unified with Brkt Results: top-right Live | Backtest switch,
 * 95% Wilson true range bar, shared Curve | Bars | Heatmap performance card,
 * offline 6y Binance 1m backtest (2+2 and 2+1), and expandable full-screen visuals.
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
    if (showBacktest) {
        V5BacktestResultsSection(
            titleBar = titleBar,
            defaultList = V5BacktestList.forSpikeCoins(settings.spikeCoins),
            customRef = value != null && value.backtest == null,
        )
        return
    }
    if (value == null) {
        Column(Modifier.fillMaxSize()) {
            titleBar()
            if (results != null) Message("No results yet", "Start the server")
        }
        return
    }
    V5LiveResultsSection(
        titleBar = titleBar,
        value = value,
        settings = settings,
        now = now,
        start = start,
        onOpenBacktest = { showBacktest = true },
    )
}

@Composable
private fun V5LiveResultsSection(
    titleBar: @Composable () -> Unit,
    value: Results,
    settings: Settings,
    now: Long,
    start: Span,
    onOpenBacktest: () -> Unit,
) {
    var span by rememberSaveable { mutableStateOf(start) }
    var chartMode by rememberSaveable { mutableStateOf(V5LiveChartMode.Curve) }
    var gran by rememberSaveable { mutableStateOf(V5VisualGranularity.Day) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.0f) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selectedPeriod by remember(span, chartMode, gran) { mutableStateOf<BrktVisualSelection?>(null) }

    val period = span.of(value)
    val liveDays = remember(period) { liveBucketsOf(period) }
    val (greenMo, totalMo) = remember(liveDays) { brktGreenMonths(liveDays) }
    val liveBars = remember(liveDays, gran) { liveBarsOf(liveDays, gran) }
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
    val toggleSelect: (BrktVisualSelection) -> Unit = { hit ->
        selectedPeriod = if (selectedPeriod?.key == hit.key) null else hit
    }

    val isExpanded = expanded && period.trades > 0 && chartMode != V5LiveChartMode.Curve
    val isLiveHeatmap = chartMode == V5LiveChartMode.Heatmap

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            titleBar()
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp, 8.dp)) {
                item { SpanPicker(span) { span = it; expanded = false } }
                if (period.trades == 0) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(top = 56.dp, bottom = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Txt("No trades yet", size = 15, weight = FontWeight.SemiBold)
                            val detail = orders(period) ?: "Waiting for 1m signals"
                            Txt(detail, size = 12, color = Colors.Muted)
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
                    }
                    return@LazyColumn
                }
                item {
                    Column(Modifier.padding(top = 8.dp, bottom = 14.dp), Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Txt(
                                "1m / ${value.bigger}, ${short(settings.stopLoss)}% / ${short(settings.takeProfit)}%",
                                size = 11.5,
                                color = Colors.Muted,
                            )
                            if (value.backtest != null) {
                                Txt("Default ${settings.volCoins}+${settings.spikeCoins}", size = 11.5, color = Colors.Muted)
                            }
                        }
                        Totals(period, value.breakEven)
                        BrktWinRangeSection(period.won, period.trades, value.breakEven, value.backtest)
                        V5LivePerformanceCard(
                            period = period,
                            span = span,
                            now = now,
                            liveDays = liveDays,
                            liveBars = liveBars,
                            monthBlocks = monthBlocks,
                            dayBlocks = dayBlocks,
                            greenMo = greenMo,
                            totalMo = totalMo,
                            chartMode = chartMode,
                            gran = gran,
                            zoom = zoom,
                            selection = selectedPeriod,
                            onMode = { chartMode = it; zoom = 1.0f },
                            onGran = { gran = it; zoom = 1.0f },
                            onZoom = { zoom = it },
                            onSelect = toggleSelect,
                            onClear = { selectedPeriod = null },
                            onExpand = { expanded = true },
                        )
                        Row(Modifier, Arrangement.spacedBy(6.dp)) {
                            Tile("Triggered", "${period.triggered} of ${period.orders}", Modifier.weight(1f))
                            if (totalMo >= 2) {
                                Tile("Green months", "$greenMo / $totalMo", Modifier.weight(1f), valueColor = Colors.Green)
                            } else {
                                Tile("Losing streak", "${period.losingStreak}", Modifier.weight(1f))
                            }
                            Tile("Deepest drop", inR(period.deepestDrop), Modifier.weight(1f))
                        }
                        Column {
                            Split("Shorts", period.shorts, value.breakEven)
                            Split("Longs", period.longs, value.breakEven)
                            Split("Top volatility", period.volatile, value.breakEven)
                            Split("Top volume spike", period.spike, value.breakEven)
                            Split("Watched coins", period.watched, value.breakEven)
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
                    items(filteredRecent) { TradeRow(it, now) }
                }
            }
        }

        val activeDayCount = liveDays.count { it.trades > 0 }
        val greenDayCount = liveDays.count { it.trades > 0 && it.r > 1e-6 }
        val liveGreenText = when {
            !isLiveHeatmap -> "${liveBars.count { it.r > 1e-6 }} / ${liveBars.size} green"
            gran == V5VisualGranularity.Month -> "$greenMo / $totalMo green"
            else -> "$greenDayCount / $activeDayCount green"
        }
        val liveMetaRight = when {
            !isLiveHeatmap -> null
            gran == V5VisualGranularity.Month -> "Q4 to Q1, newest first"
            else -> "Latest week on top + Wk"
        }

        BrktExpandedVisualsOverlay(
            visible = isExpanded,
            title = if (isLiveHeatmap) "Live Heatmap" else "Live R bars",
            badgeText = span.name,
            isHeatmap = isLiveHeatmap,
            onToggleHeatmap = {
                chartMode = if (it) V5LiveChartMode.Heatmap else V5LiveChartMode.Bars
                zoom = 1.0f
            },
            isDayGranularity = gran == V5VisualGranularity.Day,
            onToggleDay = {
                gran = if (it) V5VisualGranularity.Day else V5VisualGranularity.Month
                zoom = 1.0f
            },
            onClose = { expanded = false },
            metaRow = {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Txt(liveGreenText, size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                    if (liveMetaRight != null) {
                        Txt(liveMetaRight, size = 10.5, color = Colors.Muted)
                    } else {
                        BrktZoomControls(zoom = zoom, onZoomChange = { zoom = it })
                    }
                }
            },
            selection = selectedPeriod,
            emptyReadoutLabel = when {
                !isLiveHeatmap -> "Tap any bar to inspect trades"
                gran == V5VisualGranularity.Month -> "Tap any month or Qtr to inspect trades"
                else -> "Tap any day or Wk to inspect trades"
            },
            emptyReadoutTrailing = "${period.trades} trades",
            showClearFilter = selectedPeriod != null,
            onClearFilter = { selectedPeriod = null },
            footerHint = when {
                !isLiveHeatmap -> "Scroll sideways or pinch zoom"
                gran == V5VisualGranularity.Month -> "Q4 to Q1 newest first, tap month or Qtr"
                else -> "Latest week on top, tap day or Wk"
            },
            barSource = "Live realized R",
            tradeTray = selectedPeriod?.let { sel ->
                {
                    if (filteredRecent.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                            Txt("No recent trades in ${sel.label}", size = 11.5, color = Colors.Muted)
                        }
                    } else {
                        filteredRecent.forEachIndexed { idx, trade ->
                            TradeRow(trade, now)
                            if (idx < filteredRecent.lastIndex) {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
                            }
                        }
                    }
                }
            },
        ) { viewportModifier ->
            if (isLiveHeatmap) {
                if (gran == V5VisualGranularity.Month) {
                    BrktQuarterlyMonthHeatmap(
                        blocks = monthBlocks,
                        selectedKey = selectedPeriod?.key,
                        scale = 8.0,
                        onSelect = toggleSelect,
                        modifier = viewportModifier,
                    )
                } else {
                    BrktSundayDayHeatmap(
                        blocks = dayBlocks,
                        selectedKey = selectedPeriod?.key,
                        scale = 4.0,
                        onSelect = toggleSelect,
                        modifier = viewportModifier,
                    )
                }
            } else {
                BrktZoomableBarChart(
                    bars = liveBars,
                    isMonthGranularity = gran == V5VisualGranularity.Month,
                    zoom = zoom,
                    onZoomChange = { zoom = it },
                    selectedKey = selectedPeriod?.key,
                    onSelect = toggleSelect,
                    modifier = viewportModifier,
                )
            }
        }
    }
}

@Composable
private fun V5LivePerformanceCard(
    period: Period,
    span: Span,
    now: Long,
    liveDays: List<BrktDayBucket>,
    liveBars: List<BrktBarItem>,
    monthBlocks: List<BrktYearQuarterBlock>,
    dayBlocks: List<BrktMonthCalendarBlock>,
    greenMo: Int,
    totalMo: Int,
    chartMode: V5LiveChartMode,
    gran: V5VisualGranularity,
    zoom: Float,
    selection: BrktVisualSelection?,
    onMode: (V5LiveChartMode) -> Unit,
    onGran: (V5VisualGranularity) -> Unit,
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
                    labels = listOf("Curve", "Bars", "Heatmap"),
                    selectedIndex = chartMode.ordinal,
                    trackColor = VizSurface2,
                    thumbColor = VizPill,
                    compact = true,
                    modifier = Modifier.width(168.dp),
                    onSelect = { onMode(V5LiveChartMode.entries[it]) },
                )
                if (chartMode != V5LiveChartMode.Curve) {
                    BrktExpandButton(onClick = onExpand)
                }
            }
        }
        when (chartMode) {
            V5LiveChartMode.Curve -> Curve(period, span, now)
            V5LiveChartMode.Bars -> {
                BrktSegmentSwitch(
                    labels = listOf("Month", "Day"),
                    selectedIndex = gran.ordinal,
                    trackColor = VizSurface2,
                    thumbColor = VizPill,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = { onGran(V5VisualGranularity.entries[it]) },
                )
                val greenCnt = liveBars.count { it.r > 1e-6 }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Txt("$greenCnt / ${liveBars.size} green", size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                    BrktZoomControls(zoom = zoom, onZoomChange = onZoom)
                }
                BrktZoomableBarChart(
                    bars = liveBars,
                    isMonthGranularity = gran == V5VisualGranularity.Month,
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
            V5LiveChartMode.Heatmap -> {
                BrktSegmentSwitch(
                    labels = listOf("Month", "Day"),
                    selectedIndex = gran.ordinal,
                    trackColor = VizSurface2,
                    thumbColor = VizPill,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = { onGran(V5VisualGranularity.entries[it]) },
                )
                if (gran == V5VisualGranularity.Month) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Txt("$greenMo / $totalMo green", size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                        Txt("Q4 to Q1, newest first", size = 10.5, color = Colors.Muted)
                    }
                    BrktQuarterlyMonthHeatmap(
                        blocks = monthBlocks,
                        selectedKey = selection?.key,
                        scale = 8.0,
                        onSelect = onSelect,
                        modifier = Modifier.fillMaxWidth().height(216.dp),
                    )
                } else {
                    val activeDays = liveDays.filter { it.trades > 0 }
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
                    emptyLabel = if (gran == V5VisualGranularity.Month) "Tap any month or Qtr to filter" else "Tap any day or Wk to filter",
                    emptyTrailing = "${period.trades} trades",
                    showClear = selection != null,
                    onClear = onClear,
                )
            }
        }
    }
}

/**
 * Offline 2021 to 2026 Binance 1m V5 backtest dashboard (2+2 and 2+1 lists) sharing the
 * exact newest-first Quarterly Month, Sunday-start Day (+ Wk), dense zoomable R Bars, and
 * full-screen expandable viewer used by Brkt.
 */
@Composable
private fun V5BacktestResultsSection(
    titleBar: @Composable () -> Unit,
    defaultList: V5BacktestList,
    customRef: Boolean,
) {
    val context = LocalContext.current
    val bundle = remember(context) { V5BacktestData.load(context) }
    val descYears = remember { V5_BACKTEST_YEARS.reversed() }
    var listChoice by rememberSaveable(defaultList) { mutableStateOf(defaultList) }
    var visual by rememberSaveable { mutableStateOf(V5BacktestVisualMode.Heatmap) }
    var gran by rememberSaveable { mutableStateOf(V5VisualGranularity.Month) }
    var selectedYear by rememberSaveable { mutableStateOf<Int?>(V5_BACKTEST_END.year) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.0f) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var picked by remember(listChoice, visual, gran, selectedYear) { mutableStateOf<BrktVisualSelection?>(null) }

    val stats: V5BacktestStats = bundle.of(listChoice)
    val isHeatmap = visual == V5BacktestVisualMode.Heatmap
    val activeDayYear = selectedYear ?: V5_BACKTEST_END.year

    val monthBlocks = remember(stats) {
        brktGroupByYearQuarters(stats.days, years = V5_BACKTEST_YEARS, includeEmptyQuarters = true)
    }
    val dayBlocks = remember(stats, activeDayYear) {
        val yearDays = stats.days.filter { it.date.year == activeDayYear }
        val allMonths = (1..12).map { YearMonth.of(activeDayYear, it) }
        brktGroupBySundayCalendar(
            days = yearDays,
            months = allMonths,
            maxDate = if (activeDayYear == V5_BACKTEST_END.year) V5_BACKTEST_END else null,
        )
    }
    val bars = remember(stats, gran, selectedYear) {
        if (gran == V5VisualGranularity.Month) {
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
            gran == V5VisualGranularity.Month -> brktGroupByMonthBars(stats.days).lastOrNull()?.let(BrktVisualSelection::Month)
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
        gran == V5VisualGranularity.Month -> "${stats.greenMonths} / ${stats.totalMonths} green"
        else -> {
            val active = stats.days.filter { it.date.year == activeDayYear && it.trades > 0 }
            val green = active.count { it.r > 1e-6 }
            "$green / ${active.size} green"
        }
    }
    val footerHint = when {
        !isHeatmap -> "Scroll sideways or pinch zoom"
        gran == V5VisualGranularity.Month -> "Q4 to Q1 newest first, tap month or Qtr"
        else -> "Latest week on top, tap day or Wk"
    }
    val yearChoices: List<Int?>? = if (gran == V5VisualGranularity.Day) {
        if (isHeatmap) descYears else listOf(null) + descYears
    } else {
        null
    }
    val currentYearChoice: Int? = if (isHeatmap) activeDayYear else selectedYear

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            titleBar()
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BrktSegmentSwitch(
                    labels = V5BacktestList.entries.map { it.label },
                    selectedIndex = listChoice.ordinal,
                    trackColor = Colors.Surface,
                    thumbColor = VizPill,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = { listChoice = V5BacktestList.entries[it] },
                )
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Txt("Binance 2021 to 2026, 1m / 15m, 4% / 8%", size = 11, color = Colors.Muted)
                    Txt(if (customRef) "Default ref" else "Flat 1x", size = 11, color = Colors.Text, weight = FontWeight.SemiBold)
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                    Column {
                        Txt("Win rate", size = 11, color = Colors.Muted)
                        Row(Modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                            Big(whole(stats.winRate), Colors.Text)
                            Box(
                                Modifier
                                    .background(Colors.GreenBack, RoundedCornerShape(5.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                Alignment.Center,
                            ) { Txt("Above 35%", size = 10.5, color = Colors.Green, weight = FontWeight.SemiBold) }
                        }
                        Txt("${formatCount(stats.wins)} of ${formatCount(stats.trades)} won", size = 11, color = Colors.Muted)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Txt("After fees (6y)", size = 11, color = Colors.Muted)
                        Big(inR(stats.totalR, 1), Colors.Green)
                        Txt(
                            "${inR(stats.rPerMonth, 1)}/mo, ${inR(stats.rPerYear, 1)}/yr",
                            size = 11,
                            color = Colors.Muted,
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                        Tile("Avg / month", inR(stats.rPerMonth, 1), Modifier.weight(1f), valueColor = Colors.Green, compact = true)
                        Tile("Deepest drop", inR(-stats.maxDd, 1), Modifier.weight(1f), compact = true)
                        Tile("Calmar", String.format(Locale.US, "%.1f", stats.calmar), Modifier.weight(1f), compact = true)
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                        Tile("Trades / week", String.format(Locale.US, "%.1f", stats.tradesPerWeek), Modifier.weight(1f), compact = true)
                        Tile("Green months", "${stats.greenMonths} / ${stats.totalMonths}", Modifier.weight(1f), valueColor = Colors.Green, compact = true)
                        Tile("Green years", "${stats.greenYears} / ${stats.totalYears}", Modifier.weight(1f), valueColor = Colors.Green, compact = true)
                    }
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Colors.Surface, RoundedCornerShape(11.dp))
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).padding(end = 6.dp), Arrangement.spacedBy(6.dp), Alignment.Bottom) {
                            Txt(if (isHeatmap) "Heatmap" else "R bars", size = 12.5, weight = FontWeight.SemiBold)
                            Txt(statText, size = 11, color = Colors.Green, weight = FontWeight.SemiBold)
                        }
                        Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                            BrktSlidingSwitch(
                                firstLabel = "Bars",
                                secondLabel = "Heatmap",
                                selectedSecond = isHeatmap,
                                palette = BrktPanelPalette(surface = VizSurface2, control = VizPill, divider = Colors.Line),
                                compact = true,
                                tapAnywhereFlips = true,
                                modifier = Modifier.width(126.dp),
                                onSelectSecond = {
                                    visual = if (it) V5BacktestVisualMode.Heatmap else V5BacktestVisualMode.Bars
                                    zoom = 1.0f
                                },
                            )
                            BrktExpandButton(onClick = { expanded = true })
                        }
                    }
                    BrktSegmentSwitch(
                        labels = listOf("Month", "Day"),
                        selectedIndex = gran.ordinal,
                        trackColor = VizSurface2,
                        thumbColor = VizPill,
                        compact = true,
                        modifier = Modifier.fillMaxWidth(),
                        onSelect = {
                            gran = V5VisualGranularity.entries[it]
                            zoom = 1.0f
                        },
                    )
                    val showYearStrip = yearChoices != null
                    val showZoom = !isHeatmap
                    if (showYearStrip || showZoom) {
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                            if (yearChoices != null) {
                                BrktYearStrip(
                                    choices = yearChoices,
                                    selected = currentYearChoice,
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
                        if (gran == V5VisualGranularity.Month) {
                            BrktQuarterlyMonthHeatmap(
                                blocks = monthBlocks,
                                selectedKey = shownSelection?.key,
                                scale = 22.0,
                                onSelect = { picked = it },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        } else {
                            BrktSundayDayHeatmap(
                                blocks = dayBlocks,
                                selectedKey = shownSelection?.key,
                                scale = 5.0,
                                onSelect = { picked = it },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        }
                    } else {
                        BrktZoomableBarChart(
                            bars = bars,
                            isMonthGranularity = gran == V5VisualGranularity.Month,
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
                        hint = footerHint,
                        isHeatmap = isHeatmap,
                        barSource = "Binance 1m replay",
                    )
                }
            }
        }

        BrktExpandedVisualsOverlay(
            visible = expanded,
            title = if (isHeatmap) "V5 Heatmap" else "V5 R bars",
            statText = statText,
            isHeatmap = isHeatmap,
            onToggleHeatmap = {
                visual = if (it) V5BacktestVisualMode.Heatmap else V5BacktestVisualMode.Bars
                zoom = 1.0f
            },
            isDayGranularity = gran == V5VisualGranularity.Day,
            onToggleDay = {
                gran = if (it) V5VisualGranularity.Day else V5VisualGranularity.Month
                zoom = 1.0f
            },
            onClose = { expanded = false },
            variantSelector = {
                BrktSegmentSwitch(
                    labels = V5BacktestList.entries.map { it.label },
                    selectedIndex = listChoice.ordinal,
                    trackColor = Colors.Surface,
                    thumbColor = VizPill,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = { listChoice = V5BacktestList.entries[it] },
                )
            },
            yearChoices = yearChoices,
            selectedYear = currentYearChoice,
            onSelectYear = { selectedYear = it },
            zoom = zoom,
            onZoomChange = { zoom = it },
            selection = shownSelection,
            emptyReadoutLabel = "Tap any period",
            emptyReadoutTrailing = "${formatCount(stats.trades)} trades",
            footerHint = footerHint,
            barSource = "Binance 1m replay",
        ) { viewportModifier ->
            if (isHeatmap) {
                if (gran == V5VisualGranularity.Month) {
                    BrktQuarterlyMonthHeatmap(
                        blocks = monthBlocks,
                        selectedKey = shownSelection?.key,
                        scale = 22.0,
                        onSelect = { picked = it },
                        modifier = viewportModifier,
                    )
                } else {
                    BrktSundayDayHeatmap(
                        blocks = dayBlocks,
                        selectedKey = shownSelection?.key,
                        scale = 5.0,
                        onSelect = { picked = it },
                        modifier = viewportModifier,
                    )
                }
            } else {
                BrktZoomableBarChart(
                    bars = bars,
                    isMonthGranularity = gran == V5VisualGranularity.Month,
                    zoom = zoom,
                    onZoomChange = { zoom = it },
                    selectedKey = shownSelection?.key,
                    onSelect = { picked = it },
                    modifier = viewportModifier,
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
    Row(Modifier.fillMaxWidth().background(Colors.Surface, RoundedCornerShape(8.dp))) {
        for (span in Span.entries) {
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
private fun Totals(period: Period, breakEven: Double) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        val (_, verdict) = brktWinVerdictOf(period.won, period.trades, breakEven)
        Column {
            Txt("Win rate", size = 12, color = Colors.Muted)
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Big(whole(period.total.rate), Colors.Text)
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
            Big(inR(period.r), sign(period.r))
            val risk = period.risk?.let { " (1R = ${money(it, plus = false)})" }.orEmpty()
            Txt(money(period.dollars) + risk, size = 12, color = Colors.Muted)
        }
    }

/** In a row that is a little lower than the letters of the font allow. */
@Composable
private fun Big(text: String, color: Color) =
    Txt(text, Modifier.height(30.dp).wrapContentHeight(unbounded = true), 25, color, FontWeight.SemiBold)

/** The sum of all results after each trade, in R. */
@Composable
private fun Curve(period: Period, span: Span, now: Long) = Column {
    val measurer = rememberTextMeasurer()
    val total = inR(period.r)
    val color = sign(period.r)
    Box(
        Modifier
            .fillMaxWidth()
            .height(112.dp)
            .semantics { contentDescription = "Running total, ending at $total" }
            .drawBehind {
                val values = listOf(0f) + period.curve
                val high = values.max() + ROOM
                val low = values.min() - ROOM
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
        Txt(if (span == Span.Day) shortTime(period.from) else dayOf(period.from, now), size = 11, color = Colors.Muted)
        Txt(if (span == Span.Day) "Now" else "Today", size = 11, color = Colors.Muted)
    }
}

@Composable
private fun Tile(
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
private fun Split(name: String, count: Count, breakEven: Double) {
    Row(Modifier.fillMaxWidth().height(30.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Txt(name, Modifier.width(104.dp), 13)
        BrktRateBar(count, breakEven, Modifier.weight(1f).height(6.dp))
        Txt("${count.won}/${count.trades}", Modifier.width(62.dp), 13, Colors.Muted, align = TextAlign.End)
        val rate = if (count.trades == 0) "-" else whole(count.rate)
        Txt(rate, Modifier.width(38.dp), 13, weight = FontWeight.SemiBold, align = TextAlign.End)
    }
}

@Composable
private fun TradeRow(trade: ClosedTrade, now: Long) {
    Row(Modifier.fillMaxWidth().height(50.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (trade.won) IconView(Icon.Check, 18, Colors.Green, 2.6, label = "Won")
        else IconView(Icon.Cross, 18, Colors.Red, 3, label = "Lost")
        Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Txt(symbolText(trade.symbol), weight = FontWeight.SemiBold)
            SideTag(trade.side)
        }
        Column(horizontalAlignment = Alignment.End) {
            Txt(inR(trade.r, 2), color = if (trade.won) Colors.Green else Colors.Red, weight = FontWeight.SemiBold)
            Txt("${dayOf(trade.time, now)}, ${timeOf(trade.time)}", size = 12, color = Colors.Muted)
        }
    }
}
