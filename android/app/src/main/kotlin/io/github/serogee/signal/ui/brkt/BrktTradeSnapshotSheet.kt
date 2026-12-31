package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BlendedTrade
import io.github.serogee.signal.data.BotExecutionInfo
import io.github.serogee.signal.data.BotExitReason
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BotOverrideKind
import io.github.serogee.signal.data.BotOverrideNote
import io.github.serogee.signal.data.Brkt3Gates
import io.github.serogee.signal.data.BrktBacktestTrade
import io.github.serogee.signal.data.BrktClosedTrade
import io.github.serogee.signal.data.BrktCoin
import io.github.serogee.signal.data.BrktConfidence
import io.github.serogee.signal.data.BrktConfidenceChecks
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktPastSignal
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.ClosedTrade
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.PastSignal
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.V5BacktestTrade
import io.github.serogee.signal.data.brkt3GatesForTrade
import io.github.serogee.signal.ui.DragDismissSheet
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.coins.ChartWindow
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.settings.short
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private const val SNAPSHOT_MIN_MS = 60_000L
private const val SNAPSHOT_HOUR_MS = 3_600_000L
private const val PRE_ENTRY_HOURS = 12L
private const val POST_EXIT_HOURS = 10L
private const val DEFAULT_WINDOW_BARS = 56f
private val SNAPSHOT_DATE_FMT = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val SNAPSHOT_DATE_YEAR_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
private val SNAPSHOT_TIME_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

/**
 * Selects the optimal Binance kline interval and padded window for a V5 trade snapshot
 * so (pre + hold + post) fits cleanly inside a single candle request.
 */
fun v5SnapshotWindow(openedAt: Long, closedAt: Long): Triple<String, Long, Long> {
    val holdMs = (closedAt - openedAt).coerceAtLeast(0L)
    return when {
        holdMs <= 12L * SNAPSHOT_HOUR_MS -> Triple(
            "1m",
            (openedAt - 30L * SNAPSHOT_MIN_MS).coerceAtLeast(0L),
            closedAt + 20L * SNAPSHOT_MIN_MS,
        )
        holdMs <= 60L * SNAPSHOT_HOUR_MS -> Triple(
            "5m",
            (openedAt - 2L * SNAPSHOT_HOUR_MS).coerceAtLeast(0L),
            closedAt + 90L * SNAPSHOT_MIN_MS,
        )
        else -> Triple(
            "15m",
            (openedAt - 6L * SNAPSHOT_HOUR_MS).coerceAtLeast(0L),
            closedAt + 4L * SNAPSHOT_HOUR_MS,
        )
    }
}

/** Unified closed-trade snapshot model shared across Live Results, Backtest Results, Expanded trays, and Coin History. */
data class BrktTradeSnapshot(
    val symbol: String,
    val side: Side,
    val won: Boolean,
    val exitWon: Boolean = won,
    val openedAt: Long?,
    val closedAt: Long,
    val entry: Double?,
    val exitPrice: Double? = null,
    val stopLoss: Double?,
    val takeProfit: Double?,
    val slPct: Double,
    val tpPct: Double?,
    val netR: Double,
    val priceR: Double? = null,
    val fundingR: Double? = null,
    val decimals: Int = 4,
    val confidenceScore: Int? = null,
    val confidenceTier: BrktConfidenceTier? = null,
    val checks: BrktConfidenceChecks? = null,
    val brkt3: Brkt3Gates? = null,
    val maxSl: Double = 12.0,
    val useUtcTime: Boolean = false,
    val sourceLabel: String? = null,
    val interval: String = "1h",
    val hideConfidence: Boolean = false,
    val pickKind: Kind? = null,
    val botExecution: BotExecutionInfo? = null,
    val overrideNote: BotOverrideNote? = null,
) {
    val holdMs: Long?
        get() = openedAt?.let { (closedAt - it).coerceAtLeast(0L) }
}

/** Derives sensible display precision for backtest prices when exchange tick metadata is absent. */
fun brktPriceDecimals(value: Double): Int {
    val mag = abs(value)
    return when {
        mag >= 1000.0 -> 1
        mag >= 10.0 -> 2
        mag >= 1.0 -> 3
        mag >= 0.1 -> 4
        mag >= 0.01 -> 5
        mag >= 0.001 -> 6
        else -> 7
    }
}

fun BrktClosedTrade.toSnapshot(
    maxSl: Double = 12.0,
    rr: Double = 2.0,
    useUtcTime: Boolean = false,
): BrktTradeSnapshot {
    val resolvedTpPct = tpPct ?: (slPct * rr)
    val dir = if (side == Side.LONG) 1.0 else -1.0
    val resolvedStop = stopLoss ?: entry?.let { it * (1.0 - dir * slPct) }
    val resolvedTarget = takeProfit ?: entry?.let { it * (1.0 + dir * resolvedTpPct) }
    return BrktTradeSnapshot(
        symbol = symbol,
        side = side,
        won = won,
        exitWon = priceR?.let { it > 0.0 } ?: won,
        openedAt = openedAt,
        closedAt = time,
        entry = entry,
        stopLoss = resolvedStop,
        takeProfit = resolvedTarget,
        slPct = slPct,
        tpPct = resolvedTpPct,
        netR = r,
        priceR = priceR,
        fundingR = fundingR,
        decimals = decimals ?: entry?.let(::brktPriceDecimals) ?: 4,
        confidenceScore = confidenceScore,
        confidenceTier = confidenceTier,
        checks = checks,
        brkt3 = brkt3GatesForTrade(side, oiChange12h, takerBuyRatio),
        maxSl = maxSl,
        useUtcTime = useUtcTime,
        sourceLabel = "Live",
    )
}

fun BlendedTrade.toSnapshot(
    maxSl: Double = 12.0,
    rr: Double = 2.0,
    useUtcTime: Boolean = false,
): BrktTradeSnapshot {
    val resolvedTpPct = tpPct ?: (slPct * rr)
    val dir = if (side == Side.LONG) 1.0 else -1.0
    val resolvedStop = stopLoss ?: entry?.let { it * (1.0 - dir * slPct) }
    val resolvedTarget = takeProfit ?: entry?.let { it * (1.0 + dir * resolvedTpPct) }
    val label = when (origin) {
        io.github.serogee.signal.data.BrktTradeOrigin.LIVE -> "Live Bot"
        io.github.serogee.signal.data.BrktTradeOrigin.DEMO -> "Demo Bot"
        io.github.serogee.signal.data.BrktTradeOrigin.PAPER -> "Paper"
    }
    return BrktTradeSnapshot(
        symbol = symbol,
        side = side,
        won = won,
        exitWon = exitWon,
        openedAt = openedAt,
        closedAt = time,
        entry = entry,
        exitPrice = botExecution?.exitPrice,
        stopLoss = resolvedStop,
        takeProfit = resolvedTarget,
        slPct = slPct,
        tpPct = resolvedTpPct,
        netR = r,
        priceR = priceR,
        fundingR = fundingR,
        decimals = decimals ?: entry?.let(::brktPriceDecimals) ?: 4,
        confidenceScore = confidenceScore,
        confidenceTier = confidenceTier,
        checks = checks,
        brkt3 = brkt3GatesForTrade(side, oiChange12h, takerBuyRatio),
        maxSl = maxSl,
        useUtcTime = useUtcTime,
        sourceLabel = label,
        botExecution = botExecution,
        overrideNote = overrideNote,
    )
}

fun BrktBacktestTrade.toSnapshot(maxSl: Double = 12.0): BrktTradeSnapshot = BrktTradeSnapshot(
    symbol = symbol,
    side = side,
    won = won,
    exitWon = exitWon,
    openedAt = openedAt,
    closedAt = closedAt,
    entry = entry,
    stopLoss = stopLoss,
    takeProfit = takeProfit,
    slPct = slPct,
    tpPct = tpPct,
    netR = netR,
    priceR = priceR,
    fundingR = fundingR,
    decimals = brktPriceDecimals(entry),
    confidenceScore = score,
    confidenceTier = tier,
    checks = checks,
    brkt3 = brkt3GatesForTrade(side, oiChange12h, takerBuyRatio),
    maxSl = maxSl,
    useUtcTime = true,
    sourceLabel = "Backtest",
)

fun BrktPastSignal.toSnapshot(
    symbol: String,
    decimals: Int,
    maxSl: Double = 12.0,
    rr: Double = 2.0,
    useUtcTime: Boolean = false,
): BrktTradeSnapshot? {
    val outcome = won ?: return null
    val end = closedAt ?: return null
    val resolvedTpPct = tpPct ?: (slPct * rr)
    val dir = if (side == Side.LONG) 1.0 else -1.0
    val resolvedStop = stopLoss ?: (entry * (1.0 - dir * slPct))
    val resolvedTarget = takeProfit ?: (entry * (1.0 + dir * resolvedTpPct))
    return BrktTradeSnapshot(
        symbol = symbol,
        side = side,
        won = outcome,
        exitWon = outcome,
        openedAt = time,
        closedAt = end,
        entry = entry,
        stopLoss = resolvedStop,
        takeProfit = resolvedTarget,
        slPct = slPct,
        tpPct = resolvedTpPct,
        netR = r ?: if (outcome) rr else -1.0,
        priceR = null,
        fundingR = null,
        decimals = decimals,
        confidenceScore = confidenceScore,
        confidenceTier = confidenceTier,
        checks = checks,
        brkt3 = brkt3GatesForTrade(side, oiChange12h, takerBuyRatio),
        maxSl = maxSl,
        useUtcTime = useUtcTime,
        sourceLabel = "History",
    )
}

fun V5BacktestTrade.toSnapshot(): BrktTradeSnapshot {
    val (interval, _, _) = v5SnapshotWindow(openedAt, closedAt)
    return BrktTradeSnapshot(
        symbol = symbol,
        side = side,
        won = won,
        exitWon = exitWon,
        openedAt = openedAt,
        closedAt = closedAt,
        entry = entry,
        stopLoss = stopLoss,
        takeProfit = takeProfit,
        slPct = slPct,
        tpPct = tpPct,
        netR = netR,
        priceR = priceR,
        fundingR = fundingR,
        decimals = brktPriceDecimals(entry),
        useUtcTime = true,
        sourceLabel = "Backtest",
        interval = interval,
        hideConfidence = true,
        pickKind = kind,
    )
}

fun ClosedTrade.toSnapshot(
    defaultSlPct: Double = 0.04,
    defaultTpPct: Double = 0.08,
    useUtcTime: Boolean = false,
): BrktTradeSnapshot {
    val slPct = if (entry != null && stopLoss != null && entry > 0.0) abs(entry - stopLoss) / entry else defaultSlPct
    val tpPct = if (entry != null && takeProfit != null && entry > 0.0) abs(takeProfit - entry) / entry else defaultTpPct
    val interval = if (openedAt != null) v5SnapshotWindow(openedAt, time).first else "1m"
    return BrktTradeSnapshot(
        symbol = symbol,
        side = side,
        won = won,
        exitWon = priceR?.let { it > 0.0 } ?: won,
        openedAt = openedAt,
        closedAt = time,
        entry = entry,
        stopLoss = stopLoss,
        takeProfit = takeProfit,
        slPct = slPct,
        tpPct = tpPct,
        netR = r,
        priceR = priceR,
        fundingR = fundingR,
        decimals = decimals ?: entry?.let(::brktPriceDecimals) ?: 4,
        useUtcTime = useUtcTime,
        sourceLabel = "Live",
        interval = interval,
        hideConfidence = true,
    )
}

fun PastSignal.toSnapshot(
    symbol: String,
    decimals: Int,
    defaultSlPct: Double = 0.04,
    defaultTpPct: Double = 0.08,
    useUtcTime: Boolean = false,
): BrktTradeSnapshot? {
    val outcome = won ?: return null
    val end = closedAt ?: return null
    val dir = if (side == Side.LONG) 1.0 else -1.0
    val resolvedStop = stopLoss ?: (entry * (1.0 - dir * defaultSlPct))
    val resolvedTarget = takeProfit ?: (entry * (1.0 + dir * defaultTpPct))
    val slPct = if (entry > 0.0) abs(entry - resolvedStop) / entry else defaultSlPct
    val tpPct = if (entry > 0.0) abs(resolvedTarget - entry) / entry else defaultTpPct
    val interval = v5SnapshotWindow(time, end).first
    return BrktTradeSnapshot(
        symbol = symbol,
        side = side,
        won = outcome,
        exitWon = outcome,
        openedAt = time,
        closedAt = end,
        entry = entry,
        stopLoss = resolvedStop,
        takeProfit = resolvedTarget,
        slPct = slPct,
        tpPct = tpPct,
        netR = r ?: if (outcome) (defaultTpPct / defaultSlPct) else -1.0,
        decimals = this.decimals ?: decimals,
        useUtcTime = useUtcTime,
        sourceLabel = "History",
        interval = interval,
        hideConfidence = true,
    )
}

private enum class SnapshotChartState { Loading, Loaded, Unavailable }

/**
 * Reusable bottom sheet showing a closed trade's bounded candlestick chart, Entry/Stop/Target strip,
 * optional Brkt3 5-pill confidence checks, and Price / Funding / Net R breakdown.
 */
@Composable
fun BrktTradeSnapshotSheet(
    snapshot: BrktTradeSnapshot?,
    loadCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle>,
    onDismiss: () -> Unit,
) {
    BrktTradeSnapshotSheet(
        snapshot = snapshot,
        loadCandlesWithInterval = { sym, _, start, end -> loadCandles(sym, start, end) },
        onDismiss = onDismiss,
    )
}

@Composable
fun BrktTradeSnapshotSheet(
    snapshot: BrktTradeSnapshot?,
    loadCandlesWithInterval: suspend (symbol: String, interval: String, startTime: Long, endTime: Long) -> List<Candle>,
    onDismiss: () -> Unit,
) {
    var rendered by remember { mutableStateOf(snapshot) }
    if (snapshot != null) rendered = snapshot
    val shown = rendered

    DragDismissSheet(
        visible = snapshot != null && shown != null,
        onDismiss = onDismiss,
        scrimLabel = "Close snapshot",
        paneTitleText = shown?.let { "${it.symbol} trade snapshot" },
        sheetBackground = Colors.Sheet,
    ) {
        if (shown != null) {
            BrktTradeSnapshotCard(
                snapshot = shown,
                loadCandles = loadCandlesWithInterval,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun BrktTradeSnapshotCard(
    snapshot: BrktTradeSnapshot,
    loadCandles: suspend (symbol: String, interval: String, startTime: Long, endTime: Long) -> List<Candle>,
    onDismiss: () -> Unit,
) {
    val canFetchChart = snapshot.openedAt != null &&
        snapshot.entry != null &&
        snapshot.stopLoss != null &&
        snapshot.takeProfit != null
    var chartState by remember(snapshot) {
        mutableStateOf(if (canFetchChart) SnapshotChartState.Loading else SnapshotChartState.Unavailable)
    }
    var candles by remember(snapshot) { mutableStateOf<List<Candle>>(emptyList()) }
    val window = remember(snapshot) { ChartWindow() }

    LaunchedEffect(snapshot) {
        if (!canFetchChart) {
            candles = emptyList()
            chartState = SnapshotChartState.Unavailable
            return@LaunchedEffect
        }
        chartState = SnapshotChartState.Loading
        val (interval, startMs, endMs) = if (snapshot.interval == "1h") {
            Triple(
                "1h",
                (snapshot.openedAt - PRE_ENTRY_HOURS * SNAPSHOT_HOUR_MS).coerceAtLeast(0L),
                snapshot.closedAt + POST_EXIT_HOURS * SNAPSHOT_HOUR_MS,
            )
        } else {
            v5SnapshotWindow(snapshot.openedAt, snapshot.closedAt)
        }
        val loaded = loadCandles(snapshot.symbol, interval, startMs, endMs)
        candles = loaded
        if (loaded.isNotEmpty()) {
            window.reset()
            val desired = loaded.size.toFloat().coerceIn(18f, 200f)
            window.zoom(DEFAULT_WINDOW_BARS / desired, loaded.size)
            chartState = SnapshotChartState.Loaded
        } else {
            chartState = SnapshotChartState.Unavailable
        }
    }

    val zone: ZoneId = if (snapshot.useUtcTime) ZoneOffset.UTC else ZoneId.systemDefault()
    val netColor = if (snapshot.netR < 0) Colors.Red else Colors.Green
    val netText = "${signed(snapshot.netR, 2)}R"

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
    ) {
        // Header: Symbol + Side + Tier on left, Net R + Close on right.
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, bottom = 4.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).padding(end = 8.dp),
                Arrangement.spacedBy(6.dp),
                Alignment.CenterVertically,
            ) {
                Txt(
                    symbolText(snapshot.symbol, 11),
                    Modifier.weight(1f, fill = false),
                    size = 16.5,
                    weight = FontWeight.SemiBold,
                )
                SideTag(snapshot.side)
                if (!snapshot.hideConfidence && snapshot.confidenceTier != null && snapshot.confidenceScore != null) {
                    BrktTierBadge(snapshot.confidenceTier, snapshot.confidenceScore, compact = true)
                }
                if (snapshot.hideConfidence) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(QuietSheetSurface)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        Alignment.Center,
                    ) {
                        Txt(snapshot.interval, size = 10, color = Colors.Muted, weight = FontWeight.SemiBold)
                    }
                    snapshot.pickKind?.let { kind ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(QuietSheetSurface)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            Alignment.Center,
                        ) {
                            Txt(
                                if (kind == Kind.SPIKE) "Spike" else "Volatile",
                                size = 10,
                                color = Colors.Muted,
                                weight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Txt(netText, size = 15.5, color = netColor, weight = FontWeight.Bold)
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(QuietSheetSurface)
                        .press("Close snapshot", onClick = onDismiss),
                    Alignment.Center,
                ) {
                    IconView(Icon.Cross, 13, Colors.Muted, 2.2)
                }
            }
        }

        // Sub-header: open to close timestamps + duration + optional timezone/source tag.
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            val timeSummary = formatSnapshotWindow(snapshot.openedAt, snapshot.closedAt, zone)
            Txt(timeSummary, Modifier.weight(1f).padding(end = 8.dp), size = 11.5, color = Colors.Muted)
            val rightMeta = buildString {
                snapshot.sourceLabel?.let { append(it) }
                if (snapshot.useUtcTime) {
                    if (isNotEmpty()) append(", ")
                    append("UTC")
                }
            }
            if (rightMeta.isNotEmpty()) {
                Txt(rightMeta, size = 11, color = Colors.Muted, weight = FontWeight.Medium)
            }
        }

        // 1h Bounded Chart Viewport (interactive pan/zoom when candles load, graceful fallback when delisted/legacy).
        val chartDrags = if (chartState == SnapshotChartState.Loaded && candles.isNotEmpty()) {
            Modifier.pointerInput(window, candles.size) { brktDragAndZoom(window, candles.size) }
        } else {
            Modifier
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                .height(196.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(VizViewport)
                .then(chartDrags),
            Alignment.Center,
        ) {
            when (chartState) {
                SnapshotChartState.Loading -> {
                    Txt("Loading ${snapshot.interval} candles...", size = 12, color = Colors.Muted)
                }
                SnapshotChartState.Loaded -> {
                    val syntheticCoin = remember(snapshot) { snapshot.toSyntheticCoin() }
                    BrktPriceChart(
                        candles = candles,
                        coin = syntheticCoin,
                        window = window,
                        showOrder = true,
                        crowded = { 1f },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 4.dp)
                            .semantics { contentDescription = "${snapshot.symbol} trade snapshot chart" },
                        anchorTime = snapshot.openedAt,
                        exitTime = snapshot.closedAt,
                        exitWon = snapshot.exitWon,
                        exitPrice = snapshot.exitPrice ?: snapshot.botExecution?.exitPrice,
                    )
                }
                SnapshotChartState.Unavailable -> {
                    Column(
                        Modifier.padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Txt("Historical chart unavailable", size = 13, color = Colors.Text, weight = FontWeight.SemiBold)
                        Txt(
                            if (canFetchChart) "Contract delisted or offline" else "Recorded before trade snapshots",
                            size = 11.5,
                            color = Colors.Muted,
                        )
                    }
                }
            }
        }

        // 3-column Entry / Stop / Target strip.
        val entryText = snapshot.entry?.let { price(it, snapshot.decimals) } ?: "-"
        val stopText = snapshot.stopLoss?.let { price(it, snapshot.decimals) } ?: "-"
        val targetText = snapshot.takeProfit?.let { price(it, snapshot.decimals) } ?: "-"
        val stopLabel = "Stop ${formatPctShare(snapshot.slPct)}"
        val targetLabel = snapshot.tpPct?.let { "Target ${formatPctShare(it)}" } ?: "Target"
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .height(54.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(QuietSheetSurface),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SnapshotMetricCell("Entry", entryText, Colors.Text, Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(QuietSheetDivider))
            SnapshotMetricCell(stopLabel, stopText, Colors.Red, Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(QuietSheetDivider))
            SnapshotMetricCell(targetLabel, targetText, Colors.Green, Modifier.weight(1f))
        }

        // 5-pill confidence check strip and 2-pill Brkt3 hard-gate strip (omitted on V5 snapshots).
        if (!snapshot.hideConfidence && snapshot.checks != null) {
            BrktCheckStrip(
                confidence = BrktConfidence(
                    score = snapshot.confidenceScore,
                    tier = snapshot.confidenceTier,
                    pct = snapshot.confidenceScore?.times(20),
                    checks = snapshot.checks,
                ),
                maxSl = snapshot.maxSl,
                side = snapshot.side,
                pendingSurface = QuietSheetSurface,
            )
        }
        if (!snapshot.hideConfidence && snapshot.brkt3 != null) {
            Brkt3GateStrip(
                gates = snapshot.brkt3,
                side = snapshot.side,
                pendingSurface = QuietSheetSurface,
            )
        }

        // Bot execution breakdown card (Demo/Live snapshots) or override/skip context card (Paper in All).
        if (snapshot.botExecution != null) {
            BotExecutionSnapshotCard(exec = snapshot.botExecution, decimals = snapshot.decimals)
        } else if (snapshot.overrideNote != null) {
            BotOverrideSnapshotCard(note = snapshot.overrideNote)
        }

        // Bottom R breakdown bar (Price R | Funding R | Net R, or Exit | Hold | Net R when unsplit).
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(QuietSheetSurface),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (snapshot.priceR != null || snapshot.fundingR != null) {
                val priceR = snapshot.priceR ?: snapshot.netR
                val fundingR = snapshot.fundingR ?: 0.0
                SnapshotMetricCell(
                    label = "Price R",
                    value = "${signed(priceR, 2)}R",
                    valueColor = if (priceR < 0) Colors.Red else Colors.Green,
                    modifier = Modifier.weight(1f),
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(QuietSheetDivider))
                SnapshotMetricCell(
                    label = "Funding R",
                    value = "${signed(fundingR, 2)}R",
                    valueColor = when {
                        abs(fundingR) < 0.005 -> Colors.Muted
                        fundingR < 0 -> Colors.Red
                        else -> Colors.Green
                    },
                    modifier = Modifier.weight(1f),
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(QuietSheetDivider))
                SnapshotMetricCell(
                    label = "Net R",
                    value = netText,
                    valueColor = netColor,
                    modifier = Modifier.weight(1f),
                )
            } else {
                SnapshotMetricCell(
                    label = "Outcome",
                    value = if (snapshot.exitWon) "Take profit" else "Stop loss",
                    valueColor = if (snapshot.exitWon) Colors.Green else Colors.Red,
                    modifier = Modifier.weight(1f),
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(QuietSheetDivider))
                SnapshotMetricCell(
                    label = "Hold",
                    value = snapshot.holdMs?.let(::duration) ?: "-",
                    valueColor = Colors.Text,
                    modifier = Modifier.weight(1f),
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(QuietSheetDivider))
                SnapshotMetricCell(
                    label = "Net R",
                    value = netText,
                    valueColor = netColor,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun BotExecutionSnapshotCard(exec: BotExecutionInfo, decimals: Int) {
    val modeLabel = if (exec.mode == BotMode.LIVE) "Live Bot" else "Demo Bot"
    val modeColor = if (exec.mode == BotMode.LIVE) Colors.Green else Colors.Orange
    val modeBg = if (exec.mode == BotMode.LIVE) Colors.GreenBack else Colors.OrangeBack
    val exitText = when (exec.exitReason) {
        BotExitReason.TAKE_PROFIT -> "Take profit (${exec.tpOrderType.label})"
        BotExitReason.STOP_LOSS -> "Stop loss (Mark)"
        BotExitReason.MANUAL_CLOSE -> "Manual close"
        BotExitReason.PARTIAL_TP_SL -> "Partial TP + SL"
        BotExitReason.EMERGENCY_CLOSE -> "Emergency close"
        BotExitReason.LIQUIDATION -> "Liquidation"
        BotExitReason.ADL -> "ADL"
        BotExitReason.SETTLEMENT -> "Settlement"
    }
    val feeFund = exec.feeUsdt + exec.fundingUsdt
    val netColor = if (exec.netUsdt < 0) Colors.Red else Colors.Green
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(QuietSheetSurface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(modeBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Txt(modeLabel, size = 10, color = modeColor, weight = FontWeight.SemiBold)
                }
                Txt(exitText, size = 11, color = Colors.Muted)
            }
            Txt("Iso ${exec.leverage}x, ${short(exec.qty)} qty", size = 11, color = Colors.Muted)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(QuietSheetDivider))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BotExecCell(
                label = "Fill (${signed(exec.slippagePct * 100.0, 2)}%)",
                value = price(exec.fillPrice, decimals),
                valueColor = Colors.Text,
                modifier = Modifier.weight(1f),
            )
            BotExecCell(
                label = "Fees + fund",
                value = "${signed(feeFund, 2)} USDT",
                valueColor = if (feeFund < 0) Colors.Red else Colors.Muted,
                modifier = Modifier.weight(1f),
            )
            BotExecCell(
                label = "Net PnL",
                value = "${signed(exec.netUsdt, 2)} USDT",
                valueColor = netColor,
                modifier = Modifier.weight(1f),
                alignEnd = true,
            )
        }
    }
}

@Composable
private fun BotOverrideSnapshotCard(note: BotOverrideNote) {
    val modeLabel = if (note.botMode == BotMode.LIVE) "Live Bot" else "Demo Bot"
    val modeColor = if (note.botMode == BotMode.LIVE) Colors.Green else Colors.Orange
    val modeBg = if (note.botMode == BotMode.LIVE) Colors.GreenBack else Colors.OrangeBack
    val heading = when (note.kind) {
        BotOverrideKind.MANUAL_CLOSE -> "Manual close, Paper result shown"
        BotOverrideKind.SKIPPED -> "Entry skipped, Paper result shown"
    }
    val pillText = when (note.kind) {
        BotOverrideKind.MANUAL_CLOSE -> "Manual"
        BotOverrideKind.SKIPPED -> "Skipped"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(QuietSheetSurface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row(Modifier.weight(1f).padding(end = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(modeBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Txt(modeLabel, size = 10, color = modeColor, weight = FontWeight.SemiBold)
                }
                Txt(heading, Modifier.weight(1f, fill = false), size = 11, color = Colors.Muted)
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Colors.Raised)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Txt(pillText, size = 10, color = Colors.Muted, weight = FontWeight.Medium)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(QuietSheetDivider))
        Txt(note.detail, size = 11.5, color = Colors.Text, maxLines = 3)
    }
}

@Composable
private fun BotExecCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier,
    alignEnd: Boolean = false,
) {
    Column(modifier, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Txt(label, size = 10, color = Colors.Muted)
        Txt(value, size = 12, color = valueColor, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun SnapshotMetricCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier,
) {
    Column(
        modifier.fillMaxHeight().padding(horizontal = 10.dp),
        Arrangement.Center,
    ) {
        Txt(label, size = 10.5, color = Colors.Muted)
        Txt(value, size = 13, color = valueColor, weight = FontWeight.SemiBold)
    }
}

private fun compactClock(zdt: java.time.ZonedDateTime): String =
    SNAPSHOT_TIME_FMT.format(zdt).replace(":00", "")

private fun formatSnapshotWindow(openedAt: Long?, closedAt: Long, zone: ZoneId): String {
    val closeZdt = Instant.ofEpochMilli(closedAt).atZone(zone)
    if (openedAt == null) {
        return "Closed ${SNAPSHOT_DATE_YEAR_FMT.format(closeZdt)}, ${compactClock(closeZdt)}"
    }
    val openZdt = Instant.ofEpochMilli(openedAt).atZone(zone)
    val dur = duration((closedAt - openedAt).coerceAtLeast(0L))
    return when {
        openZdt.toLocalDate() == closeZdt.toLocalDate() ->
            "${SNAPSHOT_DATE_YEAR_FMT.format(openZdt)}, ${compactClock(openZdt)} to ${compactClock(closeZdt)} ($dur)"
        openZdt.year == closeZdt.year ->
            "${SNAPSHOT_DATE_FMT.format(openZdt)} ${compactClock(openZdt)} to ${SNAPSHOT_DATE_YEAR_FMT.format(closeZdt)} ${compactClock(closeZdt)} ($dur)"
        else ->
            "${SNAPSHOT_DATE_YEAR_FMT.format(openZdt)} to ${SNAPSHOT_DATE_YEAR_FMT.format(closeZdt)} ($dur)"
    }
}

private fun BrktTradeSnapshot.toSyntheticCoin(): BrktCoin = BrktCoin(
    symbol = symbol,
    kind = Kind.VOLATILE,
    status = BrktStatus.IN_TRADE,
    side = side,
    price = entry ?: 0.0,
    prevHigh = 0.0,
    prevLow = 0.0,
    atrSlPct = slPct,
    slPct = slPct,
    tpPct = tpPct ?: (slPct * 2.0),
    posUsd = 0.0,
    entry = entry ?: 0.0,
    stopLoss = stopLoss ?: 0.0,
    takeProfit = takeProfit ?: 0.0,
    openedAt = openedAt,
    decimals = decimals,
    tick = 0.0,
    chart = 0,
)
