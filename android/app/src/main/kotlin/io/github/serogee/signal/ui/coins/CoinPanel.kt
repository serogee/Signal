package io.github.serogee.signal.ui.coins

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.FundingTone
import io.github.serogee.signal.data.History
import io.github.serogee.signal.data.LiveFunding
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.data.toDisplay
import io.github.serogee.signal.ui.IconButton
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.brkt.BrktTradeSnapshot
import io.github.serogee.signal.ui.brkt.BrktTradeSnapshotSheet
import io.github.serogee.signal.ui.brkt.toSnapshot
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.scan.Yesterday
import io.github.serogee.signal.ui.scan.YesterdayNumbers
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import kotlin.math.abs
import kotlinx.coroutines.delay

/** Everything that the panel shows of one coin. The charts are null until they were loaded. */
data class CoinView(
    val coin: Coin,
    val price: Double,
    val current: String,
    val bigger: String,
    val chart: ChartData?,
    val biggerChart: ChartData?,
    /** Null until it was read. Its value is null while the server still counts. */
    val history: Read<History>?,
    val now: Long,
    /** Whether the server checks this coin. Only a coin of Scan can be one that it does not check. */
    val followed: Boolean = true,
    /** Yesterday's numbers, in place of the checks. */
    val yesterday: Yesterday? = null,
    /** Null until they were read. */
    val settings: Settings? = null,
    /** False when the server is offline or the coin has left the list, because its checks are old then. */
    val isFresh: Boolean = true,
    val timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
) {
    /** The coin with the prices of an order now, or null when it is too late for one. */
    val lateEntry
        get() = settings?.takeIf { isFresh && coin.canEnterNow(price, now) }?.let { coin.enteredAt(price, it) }

    val previewHeight: Float
        get() {
            if (yesterday != null) return PanelState.SCANNED
            val fundingExtra = if (coin.funding != null) 58f else 0f
            return when {
                coin.hasLateEntry -> PanelState.PREVIEW + PanelState.ORDER + PanelState.LATE_ENTRY + fundingExtra
                coin.hasOrder -> PanelState.PREVIEW + PanelState.ORDER + fundingExtra
                else -> PanelState.PREVIEW + fundingExtra
            }
        }
}

class CoinActions(
    val onBell: () -> Unit,
    val onStar: () -> Unit,
    val onCopy: (String) -> Unit,
    val onBinance: () -> Unit,
    val onTradingView: () -> Unit,
)

private fun mix(from: Float, to: Float, part: Float) = from + (to - from) * part

private fun ease(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

// What belongs to the full view comes late on the way up, and what belongs to the preview leaves early.
private val PanelState.late get() = ease((progress - 0.3f) / 0.6f)
private val PanelState.early get() = 1 - ease(progress / 0.6f)

/**
 * A coin that slides over the list: first a preview, and then the full view. All sizes and fades read [panel] while
 * they are measured or drawn, so that nothing is built again while it moves.
 */
@Composable
fun CoinPanel(
    panel: PanelState,
    view: CoinView,
    muted: Boolean,
    watched: Boolean,
    actions: CoinActions,
    loadSnapshotCandles: suspend (symbol: String, interval: String, startTime: Long, endTime: Long) -> List<Candle> = { _, _, _, _ -> emptyList() },
) {
    val symbol = view.coin.symbol
    // New prices wait until the panel rests.
    val held = remember(symbol) { Held(view) }
    if (!panel.isMoving) held.view = view
    val shown = held.view
    val density = LocalDensity.current.density
    val full = panel.place == Place.FULL
    val scroll = remember(symbol) { LazyListState() }
    LaunchedEffect(scroll, full) { if (!full) scroll.animateScrollToItem(0) }
    val pull = remember(panel, scroll) { PullFromTop(panel, density) { !scroll.canScrollBackward } }
    var activeSnapshot by remember(symbol) { mutableStateOf<BrktTradeSnapshot?>(null) }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = panel.shade) }
                .press("Close") { panel.go(Place.CLOSED) },
        )
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = panel.y * density }
                .semantics { paneTitle = symbol }
                .drawBehind {
                    val corner = CornerRadius(mix(18f, 0f, panel.progress).dp.toPx())
                    // It goes on below the buttons, behind the navigation bar of the phone.
                    val color = lerp(Colors.Sheet, Colors.Black, panel.progress)
                    drawRoundRect(color, size = Size(size.width, size.height + 200.dp.toPx()), cornerRadius = corner)
                }
                .draggable(
                    rememberDraggableState { panel.dragBy(it / density) },
                    Orientation.Vertical,
                    onDragStarted = { panel.grab() },
                    onDragStopped = { panel.release(it / density) },
                ),
        ) {
            Box(Modifier.fillMaxWidth().part({ mix(20f, 0f, panel.progress) }) { panel.early }.height(20.dp), Alignment.Center) {
                Box(Modifier.size(36.dp, 4.dp).background(Handle, RoundedCornerShape(2.dp)))
            }
            Head(panel, shown.coin, muted.takeIf { shown.followed }, watched, actions)
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .tall { viewport(panel) }
                    .pointerInput(pull) { pull.watchStart(this) }
                    .nestedScroll(pull),
                scroll,
                userScrollEnabled = full,
            ) {
                item { Column { Body(panel, shown, actions) } }
                if (shown.yesterday == null) {
                    val useUtc = shown.timeDisplay == TimeDisplay.UTC
                    coinHistory(
                        read = shown.history,
                        decimals = shown.coin.decimals,
                        now = shown.now,
                        modifier = Modifier.fade { panel.late },
                        timeDisplay = shown.timeDisplay,
                        onSelectSignal = { signal ->
                            val sl = (shown.settings?.stopLoss ?: 4.0) / 100.0
                            val tp = (shown.settings?.takeProfit ?: 8.0) / 100.0
                            activeSnapshot = signal.toSnapshot(
                                symbol = shown.coin.symbol,
                                decimals = shown.coin.decimals,
                                defaultSlPct = sl,
                                defaultTpPct = tp,
                                useUtcTime = useUtc,
                            )
                        },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 16.dp), Arrangement.spacedBy(8.dp)) {
                LinkButton("Binance", Modifier.weight(1f), actions.onBinance)
                LinkButton("TradingView", Modifier.weight(1f), actions.onTradingView)
            }
        }
        BrktTradeSnapshotSheet(
            snapshot = activeSnapshot,
            loadCandlesWithInterval = loadSnapshotCandles,
            onDismiss = { activeSnapshot = null },
        )
    }
}

private val Handle = Color(0xFF4A505C)

private class Held(var view: CoinView)

/** The room between the header and the two buttons at the bottom edge. Below the preview, only the position changes. */
private fun viewport(panel: PanelState): Float {
    val p = panel.progress
    val buttons = 8 + 44 + 16
    return panel.height - mix(panel.middle, 0f, p) - mix(20f, 0f, p) - mix(44f, 52f, p) - buttons
}

/** Content that grows and shrinks with the panel. */
private fun Modifier.tall(height: () -> Float) = layout { content, limits ->
    val size = height().coerceAtLeast(0f).dp.roundToPx()
    val item = content.measure(limits.copy(minHeight = size, maxHeight = size))
    layout(item.width, size) { item.place(0, 0) }
}

/** Shows as much of the content as fits in a moving height, without measuring the content again. */
private fun Modifier.part(height: () -> Float, alpha: () -> Float) = clipToBounds().layout { content, limits ->
    val item = content.measure(limits.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(item.width, height().dp.roundToPx()) {
        if (alpha() > 0) item.placeWithLayer(0, 0) { this.alpha = alpha() }
    }
}

/** Like alpha, but what cannot be seen cannot be pressed or read aloud either. */
private fun Modifier.fade(alpha: () -> Float) = layout { content, limits ->
    val item = content.measure(limits)
    layout(item.width, item.height) { if (alpha() > 0) item.placeWithLayer(0, 0) { this.alpha = alpha() } }
}

private fun Modifier.wide(width: () -> Float, alpha: () -> Float) = clipToBounds().layout { content, limits ->
    val item = content.measure(Constraints(maxHeight = limits.maxHeight))
    layout(width().dp.roundToPx(), item.height) {
        if (alpha() > 0) item.placeWithLayer(0, 0) { this.alpha = alpha() }
    }
}

/** There is no bell when [muted] is null. */
@Composable
private fun Head(panel: PanelState, coin: Coin, muted: Boolean?, watched: Boolean, actions: CoinActions) {
    Row(
        Modifier
            .fillMaxWidth()
            .layout { content, limits ->
                val item = content.measure(limits)
                val height = mix(44f, 52f, panel.progress).dp.roundToPx()
                layout(item.width, height) { item.place(0, (height - item.height) / 2) }
            }
            .height(44.dp)
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.wide({ mix(16f, 4f, panel.progress) }) { 0f })
        Box(Modifier.wide({ mix(0f, 44f, panel.progress) }) { panel.late }) {
            IconButton(Icon.Back, "Back to preview", { panel.go(Place.PREVIEW) }, stroke = 2)
        }
        Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Txt(symbolText(coin.symbol, 12), Modifier.weight(1f, fill = false), 17, weight = FontWeight.SemiBold)
            if (coin.side != null) SideTag(coin.side)
        }
        if (muted != null) {
            IconButton(
                if (muted) Icon.BellOff else Icon.Bell,
                if (muted) "Turn alerts on" else "Mute this coin",
                actions.onBell,
                color = if (muted) Colors.Text else Colors.Muted,
            )
        }
        IconButton(
            Icon.Star,
            if (watched) "Stop watching" else "Watch this coin",
            actions.onStar,
            color = if (watched) Colors.Text else Colors.Muted,
            filled = watched,
        )
        Box(Modifier.wide({ mix(40f, 0f, panel.progress) }) { panel.early }) {
            IconButton(Icon.Expand, "Expand", { panel.go(Place.FULL) }, size = 19, stroke = 1.9)
        }
    }
}

@Composable
private fun Body(panel: PanelState, view: CoinView, actions: CoinActions) {
    val coin = view.coin
    val full = panel.place == Place.FULL
    var isBigger by remember(coin.symbol) { mutableStateOf(false) }
    val window = remember(coin.symbol, isBigger) { ChartWindow() }
    // The preview has no buttons for the time frame, so it returns to the current one once it rests.
    LaunchedEffect(panel.isMoving) {
        if (!panel.isMoving && !full) {
            isBigger = false
            window.reset()
        }
    }
    var entersNow by remember(coin.symbol) { mutableStateOf(false) }
    val late = view.lateEntry
    // Once it locks, the prices of the signal come back, and stay when it opens again.
    LaunchedEffect(late == null) { if (late == null) entersNow = false }
    val order = late?.takeIf { entersNow } ?: coin
    val chart = if (isBigger) view.biggerChart else view.chart
    // A chart that was loaded on the way fades in once the panel rests.
    val shown = remember(coin.symbol) { Animatable(if (chart == null) 0f else 1f) }
    LaunchedEffect(coin.symbol, chart != null && !panel.isMoving) {
        if (chart != null && !panel.isMoving) shown.animateTo(1f)
    }

    val checked = view.yesterday == null
    Row(
        Modifier.fillMaxWidth().height(if (checked) 48.dp else 34.dp).padding(horizontal = 16.dp),
        Arrangement.SpaceBetween,
        if (checked) Alignment.Top else Alignment.CenterVertically,
    ) {
        PriceBlock(view)
        Row(
            Modifier.fade { panel.late },
            Arrangement.spacedBy(4.dp),
        ) {
            TimeFrame(view.current, !isBigger) { isBigger = false }
            TimeFrame(view.bigger, isBigger) { isBigger = true }
        }
    }
    Spacer(Modifier.height(10.dp))
    if (checked) {
        Row(
            Modifier.padding(horizontal = 16.dp).part({ mix(0f, 20f, panel.progress) }) { panel.late }.height(20.dp),
            Arrangement.spacedBy(5.dp),
            Alignment.CenterVertically,
        ) {
            IconView(Icon.Trend, 14, Colors.Trend, 2.2)
            Txt("Trend Magic", size = 12, color = Colors.Muted)
        }
    }
    val drags = if (full && chart != null) {
        Modifier.pointerInput(window, chart.candles.size) { dragAndZoom(window, chart.candles.size) }
    } else {
        Modifier
    }
    Box(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .tall { mix(122f, 236f, panel.progress) }
            .then(drags),
        Alignment.Center,
    ) {
        if (chart != null && chart.candles.isEmpty()) {
            Txt("Could not load the chart", size = 12, color = Colors.Muted)
        } else if (chart != null) {
            val label = "${coin.symbol} candles, ${if (isBigger) view.bigger else view.current}"
            val anchorTime = if (!isBigger && order === coin && coin.status == CoinStatus.IN_TRADE) {
                coin.openedAt
            } else {
                null
            }
            PriceChart(
                chart,
                order,
                window,
                !isBigger,
                { panel.late },
                Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.semantics { contentDescription = label },
                anchorTime = anchorTime,
            )
        }
    }
    if (view.yesterday != null) {
        Spacer(Modifier.height(12.dp))
        YesterdayNumbers(view.yesterday) { lerp(Colors.SheetRaised, Colors.Surface, panel.progress) }
        return
    }
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().part({ mix(0f, 102f, panel.progress) }) { panel.late }) {
        Row(Modifier.padding(top = 6.dp).height(20.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            Legend("MACD", Colors.Text, dashed = false)
            Spacer(Modifier.width(5.dp))
            Legend("MACD signal", Colors.Signal, dashed = true)
        }
        Box(Modifier.fillMaxWidth().height(76.dp).then(drags)) {
            if (chart != null) {
                val hasOrder = coin.hasOrder && !isBigger
                MacdChart(chart, window, hasOrder, Modifier.fillMaxSize().graphicsLayer { alpha = shown.value })
            }
        }
    }
    if (coin.hasLateEntry) LateEntrySwitch(order !== coin, late != null) { entersNow = it } else Spacer(Modifier.height(12.dp))
    if (coin.hasOrder) Order(order, if (order === coin) "Entry" else "Entry now", actions.onCopy)
    val funding = coin.funding
    if (funding != null) {
        val slPct = if (order.entry > 0 && order.stopLoss > 0 && coin.hasOrder) {
            kotlin.math.abs(order.entry - order.stopLoss) / order.entry
        } else {
            (view.settings?.stopLoss ?: 4.0) / 100.0
        }
        V5FundingCard(
            funding = funding,
            side = coin.side,
            slPct = slPct,
            now = view.now,
        )
    }
    Checks(view)
}

@Composable
private fun PriceBlock(view: CoinView) {
    val coin = view.coin
    Column {
        Row(Modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            val text = if (view.price > 0) price(view.price, coin.decimals) else "–"
            Txt(text, size = 24, weight = FontWeight.SemiBold, lineHeight = 1.2)
            Box(
                Modifier
                    .height(22.dp)
                    .background(if (coin.hasOrder) Colors.Text else StatusBack, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp),
                Alignment.Center,
            ) {
                val color = if (coin.hasOrder) Colors.Black else Colors.Text
                Txt(if (view.followed) coin.status.label else "Not picked", size = 12, color = color, weight = FontWeight.SemiBold)
            }
        }
        if (coin.side != null && view.price > 0) {
            val age = coin.openedAt?.takeIf { coin.hasLateEntry }?.let { ", ${duration(view.now - it)} ago" }.orEmpty()
            Txt("${distance(view.price, coin)} from entry$age", size = 12, color = Colors.Muted)
        }
    }
}

private val StatusBack = Color(0xFF23272F)

private val CoinStatus.label
    get() = when (this) {
        CoinStatus.LOADING -> "Loading"
        CoinStatus.NOT_READY -> "Not ready"
        CoinStatus.READY -> "Ready"
        CoinStatus.BLOCKED -> "Blocked"
        CoinStatus.IN_TRADE -> "In trade"
    }

@Composable
private fun TimeFrame(text: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(44.dp).semantics { selected = on }.press(onClick = onClick).padding(horizontal = 10.dp),
        Alignment.Center,
    ) { Txt(text, size = 13, color = if (on) Colors.Text else Colors.Muted, weight = FontWeight.SemiBold) }
}

@Composable
private fun Legend(text: String, color: Color, dashed: Boolean) {
    Box(
        Modifier.size(16.dp, 8.dp).drawBehind {
            val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.dp.toPx())).takeIf { dashed }
            drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), pathEffect = dashes)
        },
    )
    Txt(text, size = 12, color = Colors.Muted)
}

/** The three prices of the order. A press copies one. */
@Composable
private fun Order(coin: Coin, entry: String, onCopy: (String) -> Unit) {
    var copied by remember(coin.symbol) { mutableStateOf<String?>(null) }
    LaunchedEffect(copied) {
        delay(2_000)
        copied = null
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
        val prices = listOf(
            Triple(entry, coin.entry, Colors.Text),
            Triple("Stop loss", coin.stopLoss, Colors.Red),
            Triple("Take profit", coin.takeProfit, Colors.Green),
        )
        for ((name, value, color) in prices) {
            val text = price(value, coin.decimals)
            Row(
                Modifier
                    .weight(1f)
                    .height(52.dp)
                    .background(Colors.SheetRaised, RoundedCornerShape(8.dp))
                    .press("Copy ${name.lowercase()}, $text") {
                        onCopy(text)
                        copied = name
                    }
                    .padding(horizontal = 10.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Txt(name, size = 12, color = Colors.Muted)
                    Txt(if (copied == name) "Copied" else text, color = color, weight = FontWeight.SemiBold)
                }
                IconView(Icon.Copy, 14, Colors.Muted)
            }
        }
    }
}

/** Standalone borderless 2-row V5 live Funding card (Option 2: ~-42.2%/d top-right, Rate | Next | ~Side R/d bottom). */
@Composable
private fun V5FundingCard(
    funding: LiveFunding,
    side: Side?,
    slPct: Double,
    now: Long,
) {
    val display = funding.toDisplay(side = side, slPct = slPct.takeIf { it > 0.0 }, now = now)
    val rateColor = when (display.tone) {
        FundingTone.HEAVY_PAYING -> Colors.Yellow
        FundingTone.EARNING -> Colors.Green
        FundingTone.MILD_PAYING -> Colors.Text
        FundingTone.NORMAL -> Colors.Muted
    }
    val carryColor = when (display.tone) {
        FundingTone.HEAVY_PAYING -> Colors.Yellow
        FundingTone.EARNING -> Colors.Green
        FundingTone.MILD_PAYING, FundingTone.NORMAL -> Colors.Muted
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .background(Colors.SheetRaised, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt("Funding", size = 11, color = Colors.Muted)
            Txt(display.dailyText, size = 11, color = rateColor, weight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt(
                buildAnnotatedString {
                    append("Rate ")
                    withStyle(SpanStyle(rateColor, fontWeight = FontWeight.SemiBold)) { append(display.rateText) }
                },
                size = 10.5,
                color = Colors.Muted,
            )
            Txt(
                buildAnnotatedString {
                    append("Next ")
                    withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) {
                        append(display.countdownText)
                    }
                },
                size = 10.5,
                color = Colors.Muted,
            )
            Txt(display.carryText, size = 10.5, color = carryColor, weight = FontWeight.SemiBold)
        }
    }
}

/** The current time frame on the left, and the bigger one on the right. */
@Composable
private fun Checks(view: CoinView) {
    val coin = view.coin
    // A young coin has candles, but too few for the checks.
    val mini = coin.mini.takeIf { coin.checks.isNotEmpty() } ?: return Spacer(Modifier.height(154.dp))
    Column(
        Modifier.fillMaxWidth().height(154.dp).padding(start = 16.dp, top = 6.dp, end = 16.dp),
        Arrangement.spacedBy(12.5.dp),
    ) {
        // Macd, bigger trend, signal, and bigger Macd, as in the approved pictures.
        for (pair in listOf(listOf(0, 2), listOf(1, 3))) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                for (i in pair) {
                    val check = coin.checks[i]
                    CheckCard(check, mini, if (check.name.usesBigger) view.bigger else view.current, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun LinkButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(44.dp).background(Colors.SheetRaised, RoundedCornerShape(8.dp)).press(onClick = onClick),
        Alignment.Center,
    ) { Txt(text, weight = FontWeight.Medium) }
}

/** In the full view, a pull that starts at the very top moves the panel instead of the content. */
private class PullFromTop(
    private val panel: PanelState,
    private val density: Float,
    private val isAtTop: () -> Boolean,
) : NestedScrollConnection {
    private var startedAtTop = false
    private var pulling = false

    suspend fun watchStart(scope: PointerInputScope) = scope.awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        startedAtTop = isAtTop()
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (!pulling) {
            if (!startedAtTop || !isAtTop() || available.y <= 0) return Offset.Zero
            pulling = true
            panel.grab()
        }
        panel.dragBy(available.y / density)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!pulling) return Velocity.Zero
        pulling = false
        panel.release(available.y / density)
        return available
    }
}

/** One finger moves the chart sideways, and two fingers zoom. Up and down stays with the panel. */
private suspend fun PointerInputScope.dragAndZoom(window: ChartWindow, total: Int) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    var sideways = false
    var moved = Offset.Zero
    while (true) {
        val event = awaitPointerEvent()
        val down = event.changes.filter { it.pressed }
        if (down.isEmpty()) break
        val pan = event.calculatePan()
        if (down.size > 1) {
            sideways = true
            window.zoom(event.calculateZoom(), total)
        } else if (!sideways) {
            moved += down[0].positionChange()
            if (moved.getDistance() < viewConfiguration.touchSlop) continue
            if (abs(moved.x) < abs(moved.y)) break
            sideways = true
        }
        window.move(pan.x / ((size.width - AXIS.toPx()) / window.count), total)
        event.changes.forEach { it.consume() }
    }
}
