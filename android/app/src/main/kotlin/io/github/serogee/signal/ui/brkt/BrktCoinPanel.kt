package io.github.serogee.signal.ui.brkt

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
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
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktHistory
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.BrktPastSignal
import io.github.serogee.signal.data.BrktResults
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.BrktSweep
import io.github.serogee.signal.data.BrktTierBreakdown
import io.github.serogee.signal.data.BrktTierStat
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.ui.IconButton
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.coins.AXIS
import io.github.serogee.signal.ui.coins.ChartWindow
import io.github.serogee.signal.ui.coins.CoinActions
import io.github.serogee.signal.ui.coins.PanelState
import io.github.serogee.signal.ui.coins.Place
import io.github.serogee.signal.ui.coins.profitColor
import io.github.serogee.signal.ui.coins.wholePercent
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.pastTime
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.scan.Yesterday
import io.github.serogee.signal.ui.scan.YesterdayNumbers
import io.github.serogee.signal.ui.settings.short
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

private const val LIVE_TIER_MIN_TRADES = 20

data class BrktCoinView(
    val coin: BrktCoin,
    val price: Double,
    val h1Candles: List<Candle>?,
    val d1Candles: List<Candle>?,
    val history: Read<BrktHistory>?,
    val now: Long,
    val settings: BrktSettings = BrktSettings(),
    val results: BrktResults? = null,
    val followed: Boolean = true,
    val yesterday: Yesterday? = null,
    val isFresh: Boolean = true,
    val openDirection: OpenDirection = OpenDirection.ENTRY,
    val levelHints: BrktLevelHints = BrktLevelHints(),
) {
    /** Client-side Enter now recalculated prices, or null when locked or outside the 60-minute window. */
    val lateEntry: BrktCoin?
        get() = coin.takeIf { isFresh && it.canEnterNow(price, now) }?.enteredAt(price, settings)

    val showsLevelStrip: Boolean
        get() = yesterday == null && coin.levels != null && levelHints.anyEnabled

    val previewHeight: Float
        get() = when {
            yesterday != null -> PanelState.SCANNED
            coin.isActiveTrade -> 640f + if (showsLevelStrip) 58f else 0f
            else -> 562f + if (showsLevelStrip) 58f else 0f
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
 * Uses the unified Quiet Single-Surface palette (#0F1115 on Black, #181C23 on Sheet), Single Strip Entry/Stop/Target,
 * Soft Tinted borderless 4-pill check strip, animated Signal/Enter now, rolling Leverage calculator, floating Copy
 * Toast Style A, and Setup win rate (Layout A with animated Live | Backtest toggle) above per-coin past signals.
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
    val palette = brktPanelPalette(panel.progress)

    var entersNow by remember(symbol) { mutableStateOf(false) }
    val late = shown.lateEntry
    LaunchedEffect(late == null) { if (late == null) entersNow = false }
    val shownOrder = late?.takeIf { entersNow } ?: shown.coin

    var toast by remember(symbol) { mutableStateOf<BrktToastMessage?>(null) }
    var toastSeq by remember(symbol) { mutableLongStateOf(0L) }
    LaunchedEffect(toast?.id) {
        if (toast == null) return@LaunchedEffect
        delay(1_600L)
        toast = null
    }
    fun copyWithToast(label: String, displayValue: String, clipValue: String) {
        actions.onCopy(clipValue)
        toast = BrktToastMessage(++toastSeq, label, displayValue)
    }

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
        BrktHead(panel, shownOrder, shown.levelHints, muted.takeIf { shown.followed }, watched, actions)
        LazyColumn(
            Modifier
                .fillMaxWidth()
                .tall { viewport(panel) }
                .pointerInput(pull) { pull.watchStart(this) }
                .nestedScroll(pull),
            scroll,
            userScrollEnabled = full,
        ) {
            item {
                Column {
                    BrktBody(
                        panel = panel,
                        view = shown,
                        shownOrder = shownOrder,
                        late = late,
                        onEntersNow = { entersNow = it },
                        palette = palette,
                        leverage = leverage,
                        onLeverage = onLeverage,
                        onCopy = ::copyWithToast,
                    )
                }
            }
            if (shown.yesterday == null) {
                brktHistorySection(
                    coin = shown.coin,
                    settings = shown.settings,
                    results = shown.results,
                    read = shown.history,
                    palette = palette,
                    now = shown.now,
                    modifier = Modifier.fade { panel.late },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 16.dp), Arrangement.spacedBy(8.dp)) {
            LinkButton("Binance", palette.surface, Modifier.weight(1f), actions.onBinance)
            LinkButton("TradingView", palette.surface, Modifier.weight(1f), actions.onTradingView)
        }
    }
    Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        BrktCopyToast(
            toast = toast.takeIf { panel.place != Place.CLOSED },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 70.dp),
        )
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
private fun BrktHead(
    panel: PanelState,
    coin: BrktCoin,
    levelHints: BrktLevelHints,
    muted: Boolean?,
    watched: Boolean,
    actions: CoinActions,
) {
    val levelEval = if (coin.isActiveTrade) coin.evaluateLevels() else null
    val levelChip: Triple<String, Color, Color>? = when {
        levelEval?.sweep != null && levelHints.showSweep -> Triple(levelEval.sweep.chipLabel, Colors.Green, Colors.GreenBack)
        levelEval?.lower30dLong == true && levelHints.showLower30d -> Triple("\u25BC Low 30d", Colors.Yellow, Colors.YellowBack)
        else -> null
    }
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
        Row(
            Modifier.weight(1f),
            Arrangement.spacedBy(if (levelChip != null) 4.dp else 7.dp),
            Alignment.CenterVertically,
        ) {
            Txt(
                symbolText(coin.symbol, if (levelChip != null) 10 else 12),
                Modifier.weight(1f, fill = false),
                if (levelChip != null) 15.5 else 17.0,
                weight = FontWeight.SemiBold,
            )
            if (coin.hasTrade && coin.side != null) SideTag(coin.side, active = !coin.filtered)
            val tier = coin.confidence?.tier
            val score = coin.confidence?.score
            if (tier != null && score != null) BrktTierBadge(tier, score, compact = levelChip != null)
            if (levelChip != null) {
                Box(
                    Modifier
                        .height(16.dp)
                        .background(levelChip.third, RoundedCornerShape(4.dp))
                        .border(0.75.dp, levelChip.second.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.5.dp),
                    Alignment.Center,
                ) { Txt(levelChip.first, size = 9.5, color = levelChip.second, weight = FontWeight.SemiBold) }
            }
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
    shownOrder: BrktCoin,
    late: BrktCoin?,
    onEntersNow: (Boolean) -> Unit,
    palette: BrktPanelPalette,
    leverage: Int,
    onLeverage: (Int) -> Unit,
    onCopy: (label: String, displayValue: String, clipValue: String) -> Unit,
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
    val candles = if (isDaily) view.d1Candles else view.h1Candles
    val shownEval = shownOrder.evaluateLevels()
    val chartSweep = if (!isDaily && shownOrder.isActiveTrade && view.levelHints.showSweep) {
        when (shownEval.sweep) {
            BrktSweep.LOW_90D -> shownOrder.levels?.low90?.let { BrktSweep.LOW_90D.lineLabel to it }
            BrktSweep.LOW_30D -> shownOrder.levels?.low30?.let { BrktSweep.LOW_30D.lineLabel to it }
            null -> null
        }
    } else {
        null
    }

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
                sweepLevel = chartSweep,
            )
        }
    }

    if (view.yesterday != null) {
        Spacer(Modifier.height(12.dp))
        YesterdayNumbers(view.yesterday) { palette.surface }
        return
    }

    if (coin.isActiveTrade) {
        BrktSlidingSwitch(
            firstLabel = "Signal",
            secondLabel = "Enter now",
            selectedSecond = shownOrder !== coin,
            palette = palette,
            secondLocked = late == null,
            tapAnywhereFlips = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 8.dp),
            onSelectSecond = onEntersNow,
        )
    } else {
        Spacer(Modifier.height(10.dp))
    }

    BrktOrderAndCalculator(
        coin = shownOrder,
        isEnterNow = shownOrder !== coin,
        settings = view.settings,
        levelHints = view.levelHints,
        leverage = leverage,
        onLeverage = onLeverage,
        palette = palette,
        onCopy = onCopy,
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
        when {
            coin.filtered -> {
                val age = coin.openedAt?.let { ", ${duration(view.now - it)} ago" }.orEmpty()
                Txt("Shadow logged$age", size = 12, color = Colors.Muted)
            }
            coin.isActiveTrade && coin.entry > 0 && view.price > 0 -> {
                val move = coin.moveAt(view.price, view.openDirection)
                val pnlColor = profitColor(coin.profitAt(view.price))
                val age = coin.openedAt?.let { ", ${duration(view.now - it)} ago" }.orEmpty()
                Txt(
                    buildAnnotatedString {
                        withStyle(SpanStyle(pnlColor, fontWeight = FontWeight.Medium)) {
                            append(percent(move, 2))
                        }
                        append(" from entry$age")
                    },
                    size = 12,
                    color = Colors.Muted,
                )
            }
            else -> Txt("Next 1h close ${timeOf(nextHourCloseTime(view.now))}", size = 12, color = Colors.Muted)
        }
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
 * Single Strip Entry/Stop/Target, Soft Tinted borderless 4-pill check strip, Quiet Single-Surface Leverage calculator
 * with directional rolling leverage and animated margin/liquidation, plus clean Risk and Liquidation footer.
 */
@Composable
private fun BrktOrderAndCalculator(
    coin: BrktCoin,
    isEnterNow: Boolean,
    settings: BrktSettings,
    levelHints: BrktLevelHints,
    leverage: Int,
    onLeverage: (Int) -> Unit,
    palette: BrktPanelPalette,
    onCopy: (label: String, displayValue: String, clipValue: String) -> Unit,
) {
    var copiedKey by remember(coin.symbol) { mutableStateOf<String?>(null) }
    var copiedSeq by remember(coin.symbol) { mutableLongStateOf(0L) }
    LaunchedEffect(copiedSeq) {
        if (copiedKey == null) return@LaunchedEffect
        delay(1_200L)
        copiedKey = null
    }
    fun triggerCopy(key: String, toastLabel: String, displayValue: String, clipValue: String) {
        onCopy(toastLabel, displayValue, clipValue)
        copiedKey = key
        copiedSeq++
    }

    if (coin.isActiveTrade) {
        val entryLabel = if (isEnterNow) "Entry now" else "Entry"
        val entryVal = price(coin.entry, coin.decimals)
        val stopLabel = "Stop ${formatPctShare(coin.slPct)}"
        val stopVal = price(coin.stopLoss, coin.decimals)
        val tpLabel = "Target ${formatPctShare(coin.tpPct)}"
        val tpVal = price(coin.takeProfit, coin.decimals)

        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .height(54.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.surface),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrderStripCell(
                label = entryLabel,
                value = entryVal,
                valueColor = Colors.Text,
                isEnterNow = isEnterNow,
                isCopied = copiedKey == "entry",
                modifier = Modifier.weight(1f),
            ) { triggerCopy("entry", entryLabel, entryVal, entryVal) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(palette.divider))
            OrderStripCell(
                label = stopLabel,
                value = stopVal,
                valueColor = Colors.Red,
                isEnterNow = isEnterNow,
                isCopied = copiedKey == "sl",
                modifier = Modifier.weight(1f),
            ) { triggerCopy("sl", "Stop", stopVal, stopVal) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(palette.divider))
            OrderStripCell(
                label = tpLabel,
                value = tpVal,
                valueColor = Colors.Green,
                isEnterNow = isEnterNow,
                isCopied = copiedKey == "tp",
                modifier = Modifier.weight(1f),
            ) { triggerCopy("tp", "Target", tpVal, tpVal) }
        }
    }

    // Soft Tinted borderless 4-pill check strip directly below Entry/Stop/Target (or chart when waiting/filtered).
    BrktCheckStrip(coin.confidence, settings.maxSl, pendingSurface = palette.surface)
    if (coin.levels != null && levelHints.anyEnabled) {
        BrktLevelStrip(coin, levelHints, palette)
    }

    val risk = coin.effectiveRisk(settings)
    val mult = coin.effectiveMult(settings)
    val showMult = abs(mult - 1.0) > 1e-6 || (!coin.isActiveTrade && settings.confidenceSizing && coin.confidence?.tier != null)
    val posUsd = if (coin.slPct > 0) risk / coin.slPct else 0.0
    val marginUsd = posUsd / leverage
    val approxLiqPct = (100.0 / leverage) * 0.92
    val liqDanger = approxLiqPct <= coin.slPct * 100.0 + 1.5
    val minWarn = posUsd < 5.0

    var prevLev by remember(coin.symbol) { mutableIntStateOf(leverage) }
    val levDir = if (leverage >= prevLev) 1 else -1
    SideEffect { prevLev = leverage }

    val animatedMargin by animateFloatAsState(
        targetValue = marginUsd.toFloat(),
        animationSpec = tween(220, easing = BrktEase),
        label = "brktMargin",
    )
    val animatedLiq by animateFloatAsState(
        targetValue = approxLiqPct.toFloat(),
        animationSpec = tween(220, easing = BrktEase),
        label = "brktLiq",
    )
    val dangerValueColor by animateColorAsState(
        targetValue = if (liqDanger) Colors.Red else Colors.Text,
        animationSpec = tween(200),
        label = "brktDangerValue",
    )
    val dangerLabelColor by animateColorAsState(
        targetValue = if (liqDanger) Colors.Red else Colors.Muted,
        animationSpec = tween(200),
        label = "brktDangerLabel",
    )
    val shakeX = remember(coin.symbol) { Animatable(0f) }
    var wasDanger by remember(coin.symbol) { mutableStateOf(liqDanger) }
    LaunchedEffect(liqDanger) {
        if (liqDanger && !wasDanger) {
            for (dx in listOf(-3f, 3f, -2f, 1.5f, 0f)) {
                shakeX.animateTo(dx, tween(55))
            }
        }
        wasDanger = liqDanger
    }

    // Quiet Single-Surface Leverage Calculator (zero outer border, hairline internal dividers).
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .background(palette.surface, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt("Leverage", size = 12, color = Colors.Muted, weight = FontWeight.SemiBold)
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                val idx = BRKT_LEVERAGE_STEPS.indexOf(leverage).let { if (it < 0) 4 else it }
                LevButton("−", "Lower leverage", palette.control) {
                    onLeverage(BRKT_LEVERAGE_STEPS[(idx - 1).coerceAtLeast(0)])
                }
                Box(Modifier.widthIn(min = 40.dp).height(28.dp).clipToBounds(), Alignment.Center) {
                    AnimatedContent(
                        targetState = leverage,
                        transitionSpec = {
                            val enter = slideInVertically(tween(210, easing = BrktEase)) { h -> levDir * (h / 2) } +
                                fadeIn(tween(180))
                            val exit = slideOutVertically(tween(170)) { h -> -levDir * (h / 2) } +
                                fadeOut(tween(130))
                            (enter togetherWith exit).using(SizeTransform(clip = false))
                        },
                        label = "brktLevRoll",
                    ) { shownLev ->
                        Txt("${shownLev}x", size = 13.5, color = dangerValueColor, weight = FontWeight.SemiBold)
                    }
                }
                LevButton("+", "Raise leverage", palette.control) {
                    onLeverage(BRKT_LEVERAGE_STEPS[(idx + 1).coerceAtMost(BRKT_LEVERAGE_STEPS.lastIndex)])
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.divider))
        Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
            val exactMargin = formatUsd(marginUsd)
            val shownMargin = formatUsd(animatedMargin.toDouble())
            val sizeText = formatUsd(posUsd)
            CalcStripCell(
                label = "Put in (margin)",
                value = shownMargin,
                semanticsValue = exactMargin,
                valueColor = Colors.Text,
                isCopied = copiedKey == "margin",
                modifier = Modifier.weight(1f).padding(end = 10.dp),
            ) { triggerCopy("margin", "Margin", exactMargin, exactMargin.removePrefix("$")) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(palette.divider))
            CalcStripCell(
                label = "Order size",
                value = sizeText,
                semanticsValue = sizeText,
                valueColor = if (minWarn) Colors.Red else Colors.Text,
                isCopied = copiedKey == "size",
                modifier = Modifier.weight(1f).padding(start = 12.dp),
            ) { triggerCopy("size", "Order size", sizeText, sizeText.removePrefix("$")) }
        }
    }

    // Below calculator: ONLY Risk and Liquidation % (turns red and shakes subtly when unsafe).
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
                if (showMult) append(" (${short(mult)}x)")
                if (minWarn) append(" (under $5 min)")
            },
            size = 12,
            color = if (minWarn) Colors.Red else Colors.Muted,
        )
        val density = LocalDensity.current.density
        Txt(
            buildAnnotatedString {
                append("Liquidation ")
                withStyle(SpanStyle(dangerValueColor, fontWeight = FontWeight.SemiBold)) {
                    append("${animatedLiq.roundToInt()}%")
                }
            },
            Modifier.graphicsLayer { translationX = shakeX.value * density },
            size = 12,
            color = dangerLabelColor,
            weight = if (liqDanger) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun BrktLevelStrip(
    coin: BrktCoin,
    levelHints: BrktLevelHints,
    palette: BrktPanelPalette,
) {
    val levels = coin.levels ?: return
    val eval = coin.evaluateLevels()
    val sweep90 = coin.isActiveTrade && eval.sweep == BrktSweep.LOW_90D && levelHints.showSweep
    val sweep30 = coin.isActiveTrade && eval.sweep == BrktSweep.LOW_30D && levelHints.showSweep
    val low30Long = coin.isActiveTrade && eval.lower30dLong && levelHints.showLower30d
    val pctText = eval.pos30d?.let { "${(it * 100.0).roundToInt().coerceIn(0, 100)}% of 30d range" }

    val (rightText, rightColor, rightWeight) = when {
        sweep90 -> Triple("TP crosses 90d L (58% hist WR)", Colors.Green, FontWeight.SemiBold)
        sweep30 -> Triple("TP crosses 30d L (52% hist WR)", Colors.Green, FontWeight.SemiBold)
        low30Long && pctText != null -> Triple("$pctText (31% hist WR)", Colors.Yellow, FontWeight.SemiBold)
        levels.days < 30 -> Triple("Needs 30d history (${levels.days}d listed)", Colors.Muted, FontWeight.Medium)
        pctText != null -> Triple(pctText, Colors.Muted, FontWeight.Medium)
        else -> Triple("-", Colors.Muted, FontWeight.Medium)
    }

    @Composable
    fun LevelItem(tag: String, value: Double?, highlight: Boolean) {
        val valColor = when {
            value == null -> Colors.Muted.copy(alpha = 0.6f)
            highlight -> Colors.Green
            else -> Colors.Text
        }
        val text = value?.let { price(it, coin.decimals) } ?: "-"
        Txt(
            buildAnnotatedString {
                append("$tag ")
                withStyle(SpanStyle(valColor, fontWeight = FontWeight.SemiBold)) { append(text) }
            },
            size = 10.5,
            color = Colors.Muted,
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .background(palette.surface, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt("30d / 90d levels", size = 11, color = Colors.Muted)
            Txt(rightText, size = 11, color = rightColor, weight = rightWeight)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            LevelItem("90d L", levels.low90, sweep90)
            LevelItem("30d L", levels.low30, sweep30)
            LevelItem("30d H", levels.high30, false)
        }
    }
}

@Composable
private fun OrderStripCell(
    label: String,
    value: String,
    valueColor: Color,
    isEnterNow: Boolean,
    isCopied: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    val scale = rememberPressScale(touches, pressedScale = 0.96f)
    Row(
        modifier
            .fillMaxHeight()
            .scale(scale)
            .press("Copy ${label.lowercase()}, $value", touches = touches, onClick = onClick)
            .padding(horizontal = 10.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Txt(label, size = 10.5, color = Colors.Muted)
            AnimatedContent(
                targetState = isEnterNow to value,
                transitionSpec = {
                    val dir = if (targetState.first) 1 else -1
                    val enter = slideInHorizontally(tween(210, easing = BrktEase)) { w -> dir * (w / 5) } +
                        fadeIn(tween(180))
                    val exit = slideOutHorizontally(tween(160)) { w -> -dir * (w / 5) } +
                        fadeOut(tween(120))
                    (enter togetherWith exit).using(SizeTransform(clip = false))
                },
                label = "orderValueSlide",
            ) { (_, shown) ->
                Txt(shown, size = 13, color = valueColor, weight = FontWeight.SemiBold)
            }
        }
        CopyGlyph(isCopied)
    }
}

@Composable
private fun CalcStripCell(
    label: String,
    value: String,
    semanticsValue: String,
    valueColor: Color,
    isCopied: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    val scale = rememberPressScale(touches, pressedScale = 0.96f)
    Row(
        modifier
            .fillMaxHeight()
            .scale(scale)
            .press("Copy ${label.lowercase()}, $semanticsValue", touches = touches, onClick = onClick),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Txt(label, size = 10.5, color = Colors.Muted)
            Txt(value, size = 15, color = valueColor, weight = FontWeight.SemiBold)
        }
        CopyGlyph(isCopied)
    }
}

@Composable
private fun CopyGlyph(copied: Boolean) {
    AnimatedContent(
        targetState = copied,
        transitionSpec = {
            (fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = 550f), initialScale = 0.6f)) togetherWith
                (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.7f))
        },
        label = "copyGlyph",
    ) { isCheck ->
        if (isCheck) {
            IconView(Icon.Check, 13, Colors.Green, 2.7)
        } else {
            IconView(Icon.Copy, 13, Colors.Muted.copy(alpha = 0.65f))
        }
    }
}

@Composable
private fun LevButton(symbol: String, label: String, back: Color, onClick: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val scale = rememberPressScale(touches, pressedScale = 0.88f)
    Box(
        Modifier
            .size(28.dp)
            .scale(scale)
            .background(back, RoundedCornerShape(6.dp))
            .press(label, touches = touches, onClick = onClick),
        Alignment.Center,
    ) { Txt(symbol, size = 16, color = Colors.Muted) }
}

private fun LazyListScope.brktHistorySection(
    coin: BrktCoin,
    settings: BrktSettings,
    results: BrktResults?,
    read: Read<BrktHistory>?,
    palette: BrktPanelPalette,
    now: Long,
    modifier: Modifier,
) {
    item {
        Box(modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(palette.divider))
        BrktSetupWinRate(
            coin = coin,
            settings = settings,
            results = results,
            history = read?.value,
            historyLoaded = read != null,
            palette = palette,
            modifier = modifier,
        )
    }
    items(read?.value?.signals.orEmpty()) { BrktSignalRow(it, coin.decimals, now, modifier) }
}

private fun liveStatOf(tiers: BrktTierBreakdown, tier: BrktConfidenceTier): BrktTierStat = when (tier) {
    BrktConfidenceTier.HIGH -> tiers.high
    BrktConfidenceTier.MED -> tiers.med
    BrktConfidenceTier.LOW -> tiers.low
}

/**
 * Replaces the noisy single-coin 30d/90d/1y win rate with Setup win rate (Layout A):
 * BE % inline beside the title, animated Live | Backtest sliding switch on top-right, and 3 tier columns
 * highlighting the active setup tier with a borderless quiet surface.
 */
@Composable
private fun BrktSetupWinRate(
    coin: BrktCoin,
    settings: BrktSettings,
    results: BrktResults?,
    history: BrktHistory?,
    historyLoaded: Boolean,
    palette: BrktPanelPalette,
    modifier: Modifier,
) {
    val preset = settings.preset
    val matchingResults = results?.takeIf {
        abs(it.atrMult - settings.atrMult) < 1e-6 && abs(it.rr - settings.rr) < 1e-6
    }
    val liveTiers = matchingResults?.allByTier ?: BrktTierBreakdown()
    val hasEnoughLive = BrktConfidenceTier.entries
        .filter { it.meets(settings.minConfidence) }
        .all { liveStatOf(liveTiers, it).trades >= LIVE_TIER_MIN_TRADES }
    var showLive by remember(coin.symbol, preset) { mutableStateOf(hasEnoughLive) }
    val breakEven = matchingResults?.breakEven ?: (preset.breakEvenPct / 100.0)
    val activeTier = coin.confidence?.tier
    val customRef = !showLive && matchingResults != null && matchingResults.backtest == null

    Column(modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Txt("Setup win rate", Modifier.semantics { heading() }, 14, weight = FontWeight.SemiBold)
                Txt(
                    buildAnnotatedString {
                        append("BE ")
                        withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.Medium)) {
                            append("${wholePercent(breakEven)}%")
                        }
                    },
                    size = 11.5,
                    color = Colors.Muted,
                )
            }
            BrktSlidingSwitch(
                firstLabel = "Live",
                secondLabel = "Backtest",
                selectedSecond = !showLive,
                palette = palette,
                compact = true,
                tapAnywhereFlips = true,
                modifier = Modifier.width(136.dp),
                onSelectSecond = { showLive = !it },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            for (ref in preset.tierBacktest) {
                val isMatch = activeTier == ref.tier
                val colAlpha = if (activeTier != null && !isMatch) 0.40f else 1f
                val stat = liveStatOf(liveTiers, ref.tier)
                Column(
                    Modifier
                        .weight(1f)
                        .graphicsLayer { alpha = colAlpha }
                        .background(if (isMatch) palette.surface else Color.Transparent, RoundedCornerShape(9.dp))
                        .padding(horizontal = if (isMatch) 9.dp else 4.dp, vertical = 8.dp)
                        .semantics(mergeDescendants = true) {},
                ) {
                    Txt(
                        ref.title,
                        size = 11,
                        color = if (isMatch) Colors.Text else Colors.Muted,
                        weight = if (isMatch) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    AnimatedContent(
                        targetState = showLive,
                        transitionSpec = {
                            val enter = slideInVertically(tween(200, easing = BrktEase)) { it / 3 } +
                                fadeIn(tween(180))
                            val exit = fadeOut(tween(120))
                            (enter togetherWith exit).using(SizeTransform(clip = false))
                        },
                        label = "tierRateSwap",
                    ) { liveMode ->
                        val (pctText, pctColor, subText) = if (liveMode) {
                            if (stat.trades == 0) {
                                Triple("-", Colors.Muted, "0 of 0")
                            } else {
                                val rate = stat.won.toDouble() / stat.trades
                                val color = when {
                                    stat.trades < LIVE_TIER_MIN_TRADES -> Colors.Muted
                                    rate >= breakEven -> Colors.Green
                                    else -> Colors.Red
                                }
                                Triple("${wholePercent(rate)}%", color, "${stat.won} of ${stat.trades}")
                            }
                        } else {
                            val color = if (ref.winRate >= breakEven) Colors.Green else Colors.Red
                            Triple("${wholePercent(ref.winRate)}%", color, "${ref.trades} trades")
                        }
                        Column {
                            Txt(pctText, size = 16.5, color = pctColor, weight = FontWeight.SemiBold, lineHeight = 20.0 / 16.5)
                            Txt(subText, size = 10.5, color = Colors.Muted, lineHeight = 14.0 / 10.5)
                        }
                    }
                }
            }
        }
        if (customRef) {
            Txt("6y Binance 3+0 reference", Modifier.padding(top = 4.dp), 11, Colors.Muted)
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.height(24.dp)) {
            Txt(
                "Past signals on ${coin.symbol.removeSuffix("USDT")}",
                Modifier.semantics { heading() },
                weight = FontWeight.SemiBold,
            )
        }
        if (history == null && historyLoaded) {
            Txt("The server is still counting", Modifier.padding(top = 4.dp), 12, Colors.Muted)
        } else if (history != null && history.signals.isEmpty()) {
            Txt("None in the past year", size = 13, color = Colors.Muted)
        }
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
private fun LinkButton(text: String, back: Color, modifier: Modifier, onClick: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val scale = rememberPressScale(touches, pressedScale = 0.96f)
    Box(
        modifier
            .height(44.dp)
            .scale(scale)
            .background(back, RoundedCornerShape(10.dp))
            .press(touches = touches, onClick = onClick),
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
