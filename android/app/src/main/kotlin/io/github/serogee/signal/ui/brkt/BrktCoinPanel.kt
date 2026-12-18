package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.semantics.heading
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
import io.github.serogee.signal.data.BrktCoin
import io.github.serogee.signal.data.BrktHistory
import io.github.serogee.signal.data.BrktPastSignal
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.ui.IconButton
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.coins.AXIS
import io.github.serogee.signal.ui.coins.ChartWindow
import io.github.serogee.signal.ui.coins.CoinActions
import io.github.serogee.signal.ui.coins.LateEntrySwitch
import io.github.serogee.signal.ui.coins.PanelState
import io.github.serogee.signal.ui.coins.Place
import io.github.serogee.signal.ui.coins.WinRate
import io.github.serogee.signal.ui.coins.wholePercent
import io.github.serogee.signal.ui.coins.winRateColor
import io.github.serogee.signal.ui.coins.winRatePeriods
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.pastTime
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.scan.Yesterday
import io.github.serogee.signal.ui.scan.YesterdayNumbers
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.timeOf
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

val BRKT_LEVERAGE_STEPS = listOf(1, 2, 3, 4, 5, 7, 10, 15, 20)

data class BrktCoinView(
    val coin: BrktCoin,
    val price: Double,
    val h1Candles: List<Candle>?,
    val d1Candles: List<Candle>?,
    val history: Read<BrktHistory>?,
    val now: Long,
    val settings: BrktSettings = BrktSettings(),
    val followed: Boolean = true,
    val yesterday: Yesterday? = null,
    val isFresh: Boolean = true,
) {
    /** Client-side Enter now recalculated prices, or null when locked or outside the 60-minute window. */
    val lateEntry: BrktCoin?
        get() = coin.takeIf { isFresh && it.canEnterNow(price, now) }?.enteredAt(price, settings)

    val previewHeight: Float
        get() = when {
            yesterday != null -> PanelState.SCANNED
            coin.isActiveTrade -> 624f
            else -> 546f
        }
}

private fun mix(from: Float, to: Float, part: Float) = from + (to - from) * part
private fun ease(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
private val PanelState.late get() = ease((progress - 0.3f) / 0.6f)
private val PanelState.early get() = 1 - ease(progress / 0.6f)
private val Handle = Color(0xFF4A505C)
private val StatusBack = Color(0xFF23272F)

private class HeldBrkt(var view: BrktCoinView)

/**
 * Isolated Brkt coin bottom sheet and full-screen expanded view.
 * Strictly loyal to the approved preview: clean 1h/1d chart, Signal/Enter now switch, 3 copyable boxes
 * (Entry, Stop %, Target %), Leverage margin/order-size calculator, single Risk and Liquidation % row below,
 * and Brkt Coin History on Expanded scroll.
 */
@Composable
fun BrktCoinPanel(
    panel: PanelState,
    view: BrktCoinView,
    muted: Boolean,
    watched: Boolean,
    leverage: Int,
    onLeverage: (Int) -> Unit,
    actions: CoinActions,
) {
    val symbol = view.coin.symbol
    val held = remember(symbol) { HeldBrkt(view) }
    if (!panel.isMoving) held.view = view
    val shown = held.view
    val density = LocalDensity.current.density
    val full = panel.place == Place.FULL
    val scroll = remember(symbol) { LazyListState() }
    LaunchedEffect(scroll, full) { if (!full) scroll.animateScrollToItem(0) }
    val pull = remember(panel, scroll) { PullFromTop(panel, density) { !scroll.canScrollBackward } }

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
        BrktHead(panel, shown.coin, muted.takeIf { shown.followed }, watched, actions)
        LazyColumn(
            Modifier
                .fillMaxWidth()
                .tall { viewport(panel) }
                .pointerInput(pull) { pull.watchStart(this) }
                .nestedScroll(pull),
            scroll,
            userScrollEnabled = full,
        ) {
            item { Column { BrktBody(panel, shown, leverage, onLeverage, actions) } }
            if (shown.yesterday == null) {
                brktHistorySection(shown.history, shown.coin.decimals, shown.now, Modifier.fade { panel.late })
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 16.dp), Arrangement.spacedBy(8.dp)) {
            LinkButton("Binance", Modifier.weight(1f), actions.onBinance)
            LinkButton("TradingView", Modifier.weight(1f), actions.onTradingView)
        }
    }
}

private fun viewport(panel: PanelState): Float {
    val p = panel.progress
    val buttons = 8 + 44 + 16
    return panel.height - mix(panel.middle, 0f, p) - mix(20f, 0f, p) - mix(44f, 52f, p) - buttons
}

private fun Modifier.tall(height: () -> Float) = layout { content, limits ->
    val size = height().coerceAtLeast(0f).dp.roundToPx()
    val item = content.measure(limits.copy(minHeight = size, maxHeight = size))
    layout(item.width, size) { item.place(0, 0) }
}

private fun Modifier.part(height: () -> Float, alpha: () -> Float) = clipToBounds().layout { content, limits ->
    val item = content.measure(limits.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(item.width, height().dp.roundToPx()) {
        if (alpha() > 0) item.placeWithLayer(0, 0) { this.alpha = alpha() }
    }
}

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

@Composable
private fun BrktHead(panel: PanelState, coin: BrktCoin, muted: Boolean?, watched: Boolean, actions: CoinActions) {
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
        Row(Modifier.weight(1f), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            Txt(symbolText(coin.symbol, 12), Modifier.weight(1f, fill = false), 17, weight = FontWeight.SemiBold)
            if (coin.hasTrade && coin.side != null) SideTag(coin.side, active = !coin.filtered)
            val tier = coin.confidence?.tier
            val score = coin.confidence?.score
            if (tier != null && score != null) BrktTierBadge(tier, score)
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
private fun BrktBody(
    panel: PanelState,
    view: BrktCoinView,
    leverage: Int,
    onLeverage: (Int) -> Unit,
    actions: CoinActions,
) {
    val coin = view.coin
    val full = panel.place == Place.FULL
    var isDaily by remember(coin.symbol) { mutableStateOf(false) }
    val window = remember(coin.symbol, isDaily) { ChartWindow() }
    LaunchedEffect(panel.isMoving) {
        if (!panel.isMoving && !full) {
            isDaily = false
            window.reset()
        }
    }
    var entersNow by remember(coin.symbol) { mutableStateOf(false) }
    val late = view.lateEntry
    LaunchedEffect(late == null) { if (late == null) entersNow = false }
    val shownOrder = late?.takeIf { entersNow } ?: coin
    val candles = if (isDaily) view.d1Candles else view.h1Candles

    Row(
        Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
        Arrangement.SpaceBetween,
        Alignment.Top,
    ) {
        BrktPriceBlock(view)
        Row(Modifier.fade { panel.late }, Arrangement.spacedBy(4.dp)) {
            TimeFrameChoice("1h", !isDaily) { isDaily = false }
            TimeFrameChoice("1d", isDaily) { isDaily = true }
        }
    }

    if (view.yesterday == null && coin.prevHigh > 0 && coin.prevLow > 0) {
        Row(
            Modifier.padding(horizontal = 16.dp).part({ mix(0f, 22f, panel.progress) }) { panel.late }.height(22.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.CenterVertically,
        ) {
            Txt(
                buildAnnotatedString {
                    append("24h High ")
                    withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) {
                        append(price(coin.prevHigh, coin.decimals))
                    }
                },
                size = 12,
                color = Colors.Muted,
            )
            Txt(
                buildAnnotatedString {
                    append("24h Low ")
                    withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) {
                        append(price(coin.prevLow, coin.decimals))
                    }
                },
                size = 12,
                color = Colors.Muted,
            )
        }
    }

    Spacer(Modifier.height(6.dp))
    val drags = if (full && !candles.isNullOrEmpty()) {
        Modifier.pointerInput(window, candles.size) { dragAndZoom(window, candles.size) }
    } else {
        Modifier
    }
    Box(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .tall { mix(112f, 178f, panel.progress) }
            .then(drags),
        Alignment.Center,
    ) {
        if (candles != null && candles.isEmpty()) {
            Txt("Could not load the chart", size = 12, color = Colors.Muted)
        } else if (candles != null) {
            val label = "${coin.symbol} candles, ${if (isDaily) "1d" else "1h"}"
            BrktPriceChart(
                candles = candles,
                coin = shownOrder,
                window = window,
                showOrder = !isDaily && coin.isActiveTrade,
                crowded = { panel.late },
                modifier = Modifier.fillMaxSize().semantics { contentDescription = label },
            )
        }
    }

    if (view.yesterday != null) {
        Spacer(Modifier.height(12.dp))
        YesterdayNumbers(view.yesterday) { lerp(Colors.SheetRaised, Colors.Surface, panel.progress) }
        return
    }

    if (coin.isActiveTrade) {
        LateEntrySwitch(shownOrder !== coin, late != null) { entersNow = it }
    } else {
        Spacer(Modifier.height(10.dp))
    }

    BrktOrderAndCalculator(
        coin = shownOrder,
        isEnterNow = shownOrder !== coin,
        settings = view.settings,
        leverage = leverage,
        onLeverage = onLeverage,
        cardBack = lerp(Colors.Tile, Colors.Surface, panel.progress),
        onCopy = actions.onCopy,
    )
}

@Composable
private fun BrktPriceBlock(view: BrktCoinView) {
    val coin = view.coin
    Column {
        Row(Modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            val text = if (view.price > 0) price(view.price, coin.decimals) else "-"
            Txt(text, size = 24, weight = FontWeight.SemiBold, lineHeight = 1.2)
            Box(
                Modifier
                    .height(22.dp)
                    .background(if (coin.isActiveTrade) Colors.Text else StatusBack, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp),
                Alignment.Center,
            ) {
                val color = if (coin.isActiveTrade) Colors.Black else Colors.Text
                val label = when {
                    !view.followed -> "Not picked"
                    coin.filtered -> "Filtered"
                    else -> coin.status.label
                }
                Txt(label, size = 12, color = color, weight = FontWeight.SemiBold)
            }
        }
        val subtitle = when {
            coin.filtered -> {
                val age = coin.openedAt?.let { ", ${duration(view.now - it)} ago" }.orEmpty()
                "Shadow logged$age"
            }
            coin.hasTrade && coin.entry > 0 && view.price > 0 -> {
                val dist = percent(abs(view.price / coin.entry - 1), 2, plus = false)
                val age = coin.openedAt?.let { ", ${duration(view.now - it)} ago" }.orEmpty()
                "$dist from entry$age"
            }
            else -> "Next 1h close ${timeOf(nextHourCloseTime(view.now))}"
        }
        Txt(subtitle, size = 12, color = Colors.Muted)
    }
}

private val BrktStatus.label
    get() = when (this) {
        BrktStatus.LOADING -> "Loading"
        BrktStatus.WAITING -> "Waiting"
        BrktStatus.TRIGGERED -> "Triggered"
        BrktStatus.BLOCKED -> "Blocked"
        BrktStatus.IN_TRADE -> "In trade"
    }

@Composable
private fun TimeFrameChoice(text: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(44.dp).semantics { selected = on }.press(onClick = onClick).padding(horizontal = 10.dp),
        Alignment.Center,
    ) { Txt(text, size = 13, color = if (on) Colors.Text else Colors.Muted, weight = FontWeight.SemiBold) }
}

/**
 * 3 copyable order boxes (Entry, Stop %, Target %) for active trades, Option B compact 4-pill check strip directly below,
 * Leverage margin/size calculator, and a single clean footer row below with ONLY Risk and Liquidation %.
 */
@Composable
private fun BrktOrderAndCalculator(
    coin: BrktCoin,
    isEnterNow: Boolean,
    settings: BrktSettings,
    leverage: Int,
    onLeverage: (Int) -> Unit,
    cardBack: Color,
    onCopy: (String) -> Unit,
) {
    var copied by remember(coin.symbol) { mutableStateOf<String?>(null) }
    LaunchedEffect(copied) {
        if (copied == null) return@LaunchedEffect
        delay(2_000)
        copied = null
    }
    fun copyItem(key: String, value: String) {
        onCopy(value)
        copied = key
    }

    if (coin.isActiveTrade) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            val entryLabel = if (isEnterNow) "Entry now" else "Entry"
            val boxes = listOf(
                Triple("entry", entryLabel to price(coin.entry, coin.decimals), Colors.Text),
                Triple("sl", "Stop ${formatPctShare(coin.slPct)}" to price(coin.stopLoss, coin.decimals), Colors.Red),
                Triple("tp", "Target ${formatPctShare(coin.tpPct)}" to price(coin.takeProfit, coin.decimals), Colors.Green),
            )
            for ((key, pair, color) in boxes) {
                val (label, value) = pair
                CopyBox(label, if (copied == key) "Copied" else value, color, Modifier.weight(1f)) {
                    copyItem(key, value)
                }
            }
        }
    }

    // Option B: compact 4-pill check strip directly below Entry/Stop/Target (or below chart while waiting/filtered).
    BrktCheckStrip(coin.confidence, settings.maxSl)

    val risk = coin.effectiveRisk(settings)
    val mult = coin.effectiveMult(settings)
    val showMult = abs(mult - 1.0) > 1e-6 || (!coin.isActiveTrade && settings.confidenceSizing && coin.confidence?.tier != null)
    val posUsd = if (coin.slPct > 0) risk / coin.slPct else 0.0
    val marginUsd = posUsd / leverage
    val approxLiqPct = (100.0 / leverage) * 0.92
    val liqDanger = approxLiqPct <= coin.slPct * 100.0 + 1.5
    val minWarn = posUsd < 5.0

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .background(cardBack, RoundedCornerShape(10.dp))
            .border(1.dp, Colors.Line, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        Arrangement.spacedBy(9.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt("Leverage", size = 12, weight = FontWeight.SemiBold)
            Row(Modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                val idx = BRKT_LEVERAGE_STEPS.indexOf(leverage).let { if (it < 0) 4 else it }
                LevButton("−", "Lower leverage") {
                    onLeverage(BRKT_LEVERAGE_STEPS[(idx - 1).coerceAtLeast(0)])
                }
                Box(
                    Modifier
                        .widthIn(min = 40.dp)
                        .height(28.dp)
                        .background(Colors.Raised, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp),
                    Alignment.Center,
                ) {
                    Txt(
                        "${leverage}x",
                        size = 13,
                        color = if (liqDanger) Colors.Red else Colors.Text,
                        weight = FontWeight.SemiBold,
                    )
                }
                LevButton("+", "Raise leverage") {
                    onLeverage(BRKT_LEVERAGE_STEPS[(idx + 1).coerceAtMost(BRKT_LEVERAGE_STEPS.lastIndex)])
                }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            val marginText = formatUsd(marginUsd)
            val sizeText = formatUsd(posUsd)
            CalcCopyBox(
                label = "Put in (margin)",
                value = if (copied == "margin") "Copied" else marginText,
                color = Colors.Text,
                modifier = Modifier.weight(1f),
            ) { copyItem("margin", marginText.removePrefix("$")) }
            CalcCopyBox(
                label = "Order size",
                value = if (copied == "size") "Copied" else sizeText,
                color = if (minWarn) Colors.Red else Colors.Text,
                modifier = Modifier.weight(1f),
            ) { copyItem("size", sizeText.removePrefix("$")) }
        }
    }

    // Below calculator: ONLY Risk and Liquidation % (turns red when unsafe).
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Txt(
            buildAnnotatedString {
                append("Risk ")
                withStyle(SpanStyle(if (minWarn) Colors.Red else Colors.Text, fontWeight = FontWeight.SemiBold)) {
                    append(formatUsd(risk))
                }
                if (showMult) append(" (${io.github.serogee.signal.ui.settings.short(mult)}x)")
                if (minWarn) append(" (under $5 min)")
            },
            size = 12,
            color = if (minWarn) Colors.Red else Colors.Muted,
        )
        Txt(
            buildAnnotatedString {
                append("Liquidation ")
                withStyle(SpanStyle(if (liqDanger) Colors.Red else Colors.Text, fontWeight = FontWeight.SemiBold)) {
                    append("${approxLiqPct.roundToInt()}%")
                }
            },
            size = 12,
            color = if (liqDanger) Colors.Red else Colors.Muted,
            weight = if (liqDanger) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun CopyBox(label: String, value: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .height(52.dp)
            .background(Colors.SheetRaised, RoundedCornerShape(8.dp))
            .press("Copy ${label.lowercase()}, $value", onClick = onClick)
            .padding(horizontal = 10.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Txt(label, size = 11, color = Colors.Muted)
            Txt(value, size = 13.5, color = color, weight = FontWeight.SemiBold)
        }
        IconView(Icon.Copy, 14, Colors.Muted)
    }
}

@Composable
private fun CalcCopyBox(label: String, value: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .height(48.dp)
            .background(Colors.Raised, RoundedCornerShape(8.dp))
            .press("Copy ${label.lowercase()}, $value", onClick = onClick)
            .padding(horizontal = 10.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Txt(label, size = 11, color = Colors.Muted)
            Txt(value, size = 15, color = color, weight = FontWeight.SemiBold)
        }
        IconView(Icon.Copy, 14, Colors.Muted)
    }
}

@Composable
private fun LevButton(symbol: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(28.dp).background(Colors.Raised, RoundedCornerShape(6.dp)).press(label, onClick = onClick),
        Alignment.Center,
    ) { Txt(symbol, size = 16, color = Colors.Muted) }
}

private fun LazyListScope.brktHistorySection(
    read: Read<BrktHistory>?,
    decimals: Int,
    now: Long,
    modifier: Modifier,
) {
    if (read == null) return
    item {
        Box(modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(Colors.Line))
        BrktWinRates(read.value, now, modifier)
    }
    items(read.value?.signals.orEmpty()) { BrktSignalRow(it, decimals, now, modifier) }
}

private fun brktWinRate(signals: List<BrktPastSignal>, since: Long): WinRate {
    val ended = signals.filter { it.won != null && it.time >= since }
    return WinRate(ended.count { it.won == true }, ended.size)
}

@Composable
private fun BrktWinRates(history: BrktHistory?, now: Long, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(20.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt("Win rate", Modifier.semantics { heading() }, weight = FontWeight.SemiBold)
            if (history != null) {
                Txt(
                    buildAnnotatedString {
                        append("Break-even ")
                        withStyle(SpanStyle(Colors.Text)) { append("${wholePercent(history.breakEven)}%") }
                    },
                    size = 12,
                    color = Colors.Muted,
                )
            }
        }
        if (history == null) {
            Txt("The server is still counting", Modifier.padding(top = 6.dp), 12, Colors.Muted)
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            for ((name, since) in winRatePeriods(now)) {
                val rate = brktWinRate(history.signals, since)
                val color = winRateColor(rate.percent, wholePercent(history.breakEven))
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    Txt(name, size = 12, color = Colors.Muted, lineHeight = 15.0 / 12)
                    val pctText = rate.percent?.let { "$it%" } ?: "-"
                    Txt(pctText, size = 15, color = color, weight = FontWeight.SemiBold, lineHeight = 19.0 / 15)
                    Txt("${rate.won} of ${rate.total}", size = 11, color = Colors.Muted, lineHeight = 14.0 / 11)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.height(24.dp)) {
            Txt("Signals", Modifier.semantics { heading() }, weight = FontWeight.SemiBold)
        }
        if (history.signals.isEmpty()) Txt("None in the past year", size = 13, color = Colors.Muted)
    }
}

@Composable
private fun BrktSignalRow(signal: BrktPastSignal, decimals: Int, now: Long, modifier: Modifier) {
    Column(modifier.padding(horizontal = 16.dp).semantics(mergeDescendants = true) {}) {
        Row(Modifier.fillMaxWidth().heightIn(min = 43.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            when (signal.won) {
                true -> IconView(Icon.Check, 18, Colors.Green, 2.7, label = "Won")
                false -> IconView(Icon.Cross, 18, Colors.Red, 2.7, label = "Lost")
                null -> IconView(Icon.Clock, 18, Colors.Muted, 2, label = "Open")
            }
            SideTag(signal.side)
            if (signal.confidenceTier != null && signal.confidenceScore != null) {
                BrktTierBadge(signal.confidenceTier, signal.confidenceScore, compact = true)
            }
            Txt(price(signal.entry, decimals), weight = FontWeight.SemiBold)
            Txt("${formatPctShare(signal.slPct)} SL", Modifier.weight(1f), 11, Colors.Muted)
            Column(horizontalAlignment = Alignment.End) {
                if (signal.won == null) {
                    Txt("Open", size = 13, color = Colors.Muted, weight = FontWeight.Medium, lineHeight = 16.0 / 13)
                } else if (signal.closedAt != null) {
                    Txt(duration(signal.closedAt - signal.time), size = 13, weight = FontWeight.Medium, lineHeight = 16.0 / 13)
                }
                Txt(pastTime(signal.time, now), size = 11.5, color = Colors.Muted, lineHeight = 16.0 / 11.5)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
    }
}

@Composable
private fun LinkButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(44.dp).background(Colors.SheetRaised, RoundedCornerShape(8.dp)).press(onClick = onClick),
        Alignment.Center,
    ) { Txt(text, weight = FontWeight.Medium) }
}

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
