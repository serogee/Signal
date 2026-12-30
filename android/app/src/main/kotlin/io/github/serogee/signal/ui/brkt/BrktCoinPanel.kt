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
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BRKT_BACKTEST_END
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BotOpenPosition
import io.github.serogee.signal.data.BrktBacktestData
import io.github.serogee.signal.data.BrktBacktestDelta
import io.github.serogee.signal.data.BrktBacktestTier
import io.github.serogee.signal.data.BrktCapMode
import io.github.serogee.signal.data.BrktChaseState
import io.github.serogee.signal.data.BrktCoin
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktEnterNowMode
import io.github.serogee.signal.data.BrktEnterNowPlan
import io.github.serogee.signal.data.BrktHistory
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.BrktOrderFormat
import io.github.serogee.signal.data.BrktPastSignal
import io.github.serogee.signal.data.BrktResults
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.BrktSweep
import io.github.serogee.signal.data.BrktTierBreakdown
import io.github.serogee.signal.data.BrktTierStat
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.FundingTone
import io.github.serogee.signal.data.LiveFunding
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.data.mergeBrktBacktest
import io.github.serogee.signal.data.toDisplay
import io.github.serogee.signal.ui.AnimatedDropdownPopup
import io.github.serogee.signal.ui.IconButton
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.animatedChevronRotation
import io.github.serogee.signal.ui.coins.ChartWindow
import io.github.serogee.signal.ui.coins.CoinActions
import io.github.serogee.signal.ui.coins.PanelState
import io.github.serogee.signal.ui.coins.Place
import io.github.serogee.signal.ui.coins.profitColor
import io.github.serogee.signal.ui.coins.wholePercent
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.scan.Yesterday
import io.github.serogee.signal.ui.scan.YesterdayNumbers
import io.github.serogee.signal.ui.settings.short
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.timeOf
import kotlinx.coroutines.delay
import java.util.Locale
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
    val backtestDelta: BrktBacktestDelta? = null,
    val followed: Boolean = true,
    val yesterday: Yesterday? = null,
    val isFresh: Boolean = true,
    val openDirection: OpenDirection = OpenDirection.ENTRY,
    val levelHints: BrktLevelHints = BrktLevelHints(),
    val botPosition: BotOpenPosition? = null,
    val timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
) {
    /** Client-side Enter now plan (Signal TP/SL + Chase TP/SL + drift classification), or null when locked. */
    val enterNowPlan: BrktEnterNowPlan?
        get() = coin.takeIf { isFresh && it.canEnterNow(price, now) }?.enterNowPlan(price, settings)

    /** Client-side Enter now recalculated prices, or null when locked. */
    val lateEntry: BrktCoin?
        get() = enterNowPlan?.chaseOrder

    val showsCheckStrip: Boolean
        get() = yesterday == null && coin.confidence != null

    val showsLevelStrip: Boolean
        get() = yesterday == null && coin.levels != null && levelHints.anyEnabled

    val showsFundingStrip: Boolean
        get() = yesterday == null && coin.funding != null

    val showsBrkt3Strip: Boolean
        get() = yesterday == null && coin.brkt3 != null

    val showsBotStrip: Boolean
        get() = yesterday == null && botPosition != null

    /** Initial preview height estimate used before the first measured layout pass of [BrktBody]. */
    val previewHeight: Float
        get() {
            if (yesterday != null) return PanelState.SCANNED
            val contextExtra = when {
                showsLevelStrip && showsFundingStrip -> 107f
                showsLevelStrip -> 58f
                showsFundingStrip -> 56f
                else -> 0f
            }
            val checkExtra = if (showsCheckStrip) 46f else 0f
            val brkt3Extra = if (showsBrkt3Strip) 38f else 0f
            val botExtra = if (showsBotStrip) 44f else 0f
            return (if (coin.isActiveTrade) 552f else 450f) + checkExtra + contextExtra + brkt3Extra + botExtra
        }

    /** Preview height estimate accounting for the +42dp Enter now mode pill when active. */
    fun previewHeightFor(enterNowActive: Boolean): Float =
        previewHeight + if (enterNowActive && enterNowPlan != null) 42f else 0f
}

private const val PREVIEW_HANDLE_DP = 20f
private const val PREVIEW_HEAD_DP = 44f
private const val PREVIEW_BUTTONS_DP = 8f + 44f + 16f
private const val PREVIEW_CHROME_DP = PREVIEW_HANDLE_DP + PREVIEW_HEAD_DP + PREVIEW_BUTTONS_DP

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
    orderFormat: BrktOrderFormat = BrktOrderFormat.PRICE,
    onOrderFormat: (BrktOrderFormat) -> Unit = {},
    rememberEnterNow: Boolean = false,
    savedEnterNowMode: BrktEnterNowMode = BrktEnterNowMode.SIGNAL_TPSL,
    onSaveEnterNowMode: (BrktEnterNowMode) -> Unit = {},
    onEnterNowChanged: (Boolean) -> Unit = {},
    onPreviewHeightChanged: (Float) -> Unit = {},
    loadSnapshotCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle> = { _, _, _ -> emptyList() },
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
    var enterNowMode by remember(symbol) {
        mutableStateOf(if (rememberEnterNow) savedEnterNowMode else BrktEnterNowMode.SIGNAL_TPSL)
    }
    var activeSnapshot by remember(symbol) { mutableStateOf<BrktTradeSnapshot?>(null) }
    LaunchedEffect(full) { if (!full) activeSnapshot = null }
    val enterNowPlan = shown.enterNowPlan
    LaunchedEffect(enterNowPlan == null) {
        if (enterNowPlan == null) {
            entersNow = false
            if (!rememberEnterNow) enterNowMode = BrktEnterNowMode.SIGNAL_TPSL
        }
    }
    val isEnterNow = entersNow && enterNowPlan != null
    var measuredBodyDp by remember(symbol) { mutableStateOf<Float?>(null) }
    val targetPreviewHeight = measuredBodyDp?.let { it + PREVIEW_CHROME_DP }
        ?: shown.previewHeightFor(isEnterNow)
    val previewOverflows = !full && panel.height > 0f && targetPreviewHeight > panel.height - 40f
    LaunchedEffect(isEnterNow) { onEnterNowChanged(isEnterNow) }
    LaunchedEffect(measuredBodyDp) {
        measuredBodyDp?.let { onPreviewHeightChanged(it + PREVIEW_CHROME_DP) }
    }
    LaunchedEffect(panel.height, targetPreviewHeight, panel.place) {
        if (panel.height > 0f && panel.place == Place.PREVIEW) {
            panel.resize(panel.height, targetPreviewHeight)
        }
    }
    val shownOrder = if (isEnterNow) enterNowPlan.orderFor(enterNowMode) else shown.coin

    fun setEntersNow(next: Boolean) {
        entersNow = next
        if (!next && !rememberEnterNow) {
            enterNowMode = BrktEnterNowMode.SIGNAL_TPSL
        }
    }

    fun setEnterNowMode(next: BrktEnterNowMode) {
        enterNowMode = next
        if (rememberEnterNow) onSaveEnterNowMode(next)
    }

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
            userScrollEnabled = full || previewOverflows,
        ) {
            item {
                Column(
                    Modifier.onSizeChanged { size ->
                        if (panel.progress == 0f && size.height > 0) {
                            val dp = size.height / density
                            val current = measuredBodyDp
                            if (current == null || abs(dp - current) > 0.5f) {
                                measuredBodyDp = dp
                            }
                        }
                    },
                ) {
                    BrktBody(
                        panel = panel,
                        view = shown,
                        shownOrder = shownOrder,
                        isEnterNow = isEnterNow,
                        enterNowPlan = enterNowPlan,
                        enterNowMode = enterNowMode,
                        onEntersNow = ::setEntersNow,
                        onEnterNowMode = ::setEnterNowMode,
                        orderFormat = orderFormat,
                        onOrderFormat = onOrderFormat,
                        palette = palette,
                        leverage = leverage,
                        onLeverage = onLeverage,
                        onCopy = ::copyWithToast,
                    )
                }
            }
            if (shown.yesterday == null && (full || panel.progress > 0.01f)) {
                val useUtc = shown.timeDisplay == TimeDisplay.UTC
                brktHistorySection(
                    coin = shown.coin,
                    settings = shown.settings,
                    results = shown.results,
                    backtestDelta = shown.backtestDelta,
                    read = shown.history,
                    palette = palette,
                    now = shown.now,
                    useUtc = useUtc,
                    onSelectSignal = { signal ->
                        activeSnapshot = signal.toSnapshot(
                            symbol = shown.coin.symbol,
                            decimals = shown.coin.decimals,
                            maxSl = shown.settings.maxSl,
                            rr = shown.settings.rr,
                            useUtcTime = useUtc,
                        )
                    },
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
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }
    BrktTradeSnapshotSheet(
        snapshot = activeSnapshot,
        loadCandles = loadSnapshotCandles,
        onDismiss = { activeSnapshot = null },
    )
}

private fun viewport(panel: PanelState): Float {
    val p = panel.progress
    return panel.height -
        mix(panel.middle, 0f, p) -
        mix(PREVIEW_HANDLE_DP, 0f, p) -
        mix(PREVIEW_HEAD_DP, 52f, p) -
        PREVIEW_BUTTONS_DP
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
    isEnterNow: Boolean,
    enterNowPlan: BrktEnterNowPlan?,
    enterNowMode: BrktEnterNowMode,
    onEntersNow: (Boolean) -> Unit,
    onEnterNowMode: (BrktEnterNowMode) -> Unit,
    orderFormat: BrktOrderFormat,
    onOrderFormat: (BrktOrderFormat) -> Unit,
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
        Modifier.pointerInput(window, candles.size) { brktDragAndZoom(window, candles.size) }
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
                anchorTime = if (!isDaily && shownOrder === coin) coin.openedAt else null,
            )
        }
    }

    if (view.yesterday != null) {
        Spacer(Modifier.height(12.dp))
        YesterdayNumbers(view.yesterday) { palette.surface }
        return
    }

    val dropdownLocked = isEnterNow && enterNowMode == BrktEnterNowMode.SIGNAL_TPSL && enterNowPlan?.signalOrder != null

    if (coin.isActiveTrade) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 8.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            BrktSlidingSwitch(
                firstLabel = "Signal",
                secondLabel = "Enter now",
                selectedSecond = isEnterNow,
                palette = palette,
                secondLocked = enterNowPlan == null,
                tapAnywhereFlips = true,
                modifier = Modifier.weight(1f),
                onSelectSecond = onEntersNow,
            )
            BrktOrderFormatDropdown(
                format = orderFormat,
                leverage = leverage,
                lockedToPrice = dropdownLocked,
                palette = palette,
                onSelect = onOrderFormat,
            )
        }
    } else {
        Spacer(Modifier.height(10.dp))
    }

    BrktOrderAndCalculator(
        coin = shownOrder,
        isEnterNow = isEnterNow,
        enterNowPlan = enterNowPlan,
        enterNowMode = enterNowMode,
        onEnterNowMode = onEnterNowMode,
        effectiveOrderFormat = if (dropdownLocked) BrktOrderFormat.PRICE else orderFormat,
        settings = view.settings,
        levelHints = view.levelHints,
        now = view.now,
        leverage = leverage,
        onLeverage = onLeverage,
        palette = palette,
        botPosition = view.botPosition,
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
                    coin.brkt3?.vol50Passed == false && !coin.isActiveTrade -> "Vol < $50M"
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
            coin.brkt3?.vol50Passed == false && !coin.isActiveTrade -> {
                Txt("Skipped under $50M daily volume floor", size = 12, color = Colors.Muted)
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
            else -> Txt(
                "Next 1h close ${timeOf(nextHourCloseTime(view.now), view.timeDisplay.zoneId())}",
                size = 12,
                color = Colors.Muted,
            )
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
    enterNowPlan: BrktEnterNowPlan?,
    enterNowMode: BrktEnterNowMode,
    onEnterNowMode: (BrktEnterNowMode) -> Unit,
    effectiveOrderFormat: BrktOrderFormat,
    settings: BrktSettings,
    levelHints: BrktLevelHints,
    now: Long,
    leverage: Int,
    onLeverage: (Int) -> Unit,
    palette: BrktPanelPalette,
    botPosition: BotOpenPosition? = null,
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
        val stopPrice = price(coin.stopLoss, coin.decimals)
        val tpPrice = price(coin.takeProfit, coin.decimals)
        val slBare = formatBarePct(coin.slPct * 100.0)
        val tpBare = formatBarePct(coin.tpPct * 100.0)
        val roiSlBare = formatBarePct(coin.slPct * 100.0 * leverage)
        val roiTpBare = formatBarePct(coin.tpPct * 100.0 * leverage)

        val (stopLabel, stopDisplay, stopClip, stopToastLabel) = when (effectiveOrderFormat) {
            BrktOrderFormat.PRICE -> Quad("Stop ${formatPctShare(coin.slPct)}", stopPrice, stopPrice, "Stop")
            BrktOrderFormat.OFFSET -> Quad("Stop $stopPrice", "-$slBare%", slBare, "Stop offset")
            BrktOrderFormat.ROI -> Quad("Stop ${leverage}x", "-$roiSlBare%", roiSlBare, "Stop ROI")
        }
        val (tpLabel, tpDisplay, tpClip, tpToastLabel) = when (effectiveOrderFormat) {
            BrktOrderFormat.PRICE -> Quad("Target ${formatPctShare(coin.tpPct)}", tpPrice, tpPrice, "Target")
            BrktOrderFormat.OFFSET -> Quad("Target $tpPrice", "+$tpBare%", tpBare, "Target offset")
            BrktOrderFormat.ROI -> Quad("Target ${leverage}x", "+$roiTpBare%", roiTpBare, "Target ROI")
        }
        val stopCopyDesc = when (effectiveOrderFormat) {
            BrktOrderFormat.PRICE -> "Copy ${stopLabel.lowercase()}, $stopClip"
            BrktOrderFormat.OFFSET -> "Copy stop offset, $stopClip"
            BrktOrderFormat.ROI -> "Copy stop ROI, $stopClip"
        }
        val tpCopyDesc = when (effectiveOrderFormat) {
            BrktOrderFormat.PRICE -> "Copy ${tpLabel.lowercase()}, $tpClip"
            BrktOrderFormat.OFFSET -> "Copy target offset, $tpClip"
            BrktOrderFormat.ROI -> "Copy target ROI, $tpClip"
        }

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
                copyDesc = "Copy ${entryLabel.lowercase()}, $entryVal",
                valueColor = Colors.Text,
                isEnterNow = isEnterNow,
                isCopied = copiedKey == "entry",
                modifier = Modifier.weight(1f),
            ) { triggerCopy("entry", entryLabel, entryVal, entryVal) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(palette.divider))
            OrderStripCell(
                label = stopLabel,
                value = stopDisplay,
                copyDesc = stopCopyDesc,
                valueColor = Colors.Red,
                isEnterNow = isEnterNow,
                isCopied = copiedKey == "sl",
                modifier = Modifier.weight(1f),
            ) { triggerCopy("sl", stopToastLabel, stopClip, stopClip) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(palette.divider))
            OrderStripCell(
                label = tpLabel,
                value = tpDisplay,
                copyDesc = tpCopyDesc,
                valueColor = Colors.Green,
                isEnterNow = isEnterNow,
                isCopied = copiedKey == "tp",
                modifier = Modifier.weight(1f),
            ) { triggerCopy("tp", tpToastLabel, tpClip, tpClip) }
        }

        if (isEnterNow && enterNowPlan != null) {
            BrktEnterNowModePill(
                mode = enterNowMode,
                plan = enterNowPlan,
                palette = palette,
                onSwitch = {
                    val next = if (enterNowMode == BrktEnterNowMode.SIGNAL_TPSL) {
                        BrktEnterNowMode.CHASE_TPSL
                    } else {
                        BrktEnterNowMode.SIGNAL_TPSL
                    }
                    onEnterNowMode(next)
                },
            )
        }
    }

    // Soft Tinted borderless 5-pill check strip directly below Entry/Stop/Target (or chart when waiting/filtered).
    BrktCheckStrip(coin.confidence, settings.maxSl, side = coin.side, pendingSurface = palette.surface)
    Brkt3GateStrip(coin.brkt3, side = coin.side, pendingSurface = palette.surface)
    val showLevels = coin.levels != null && levelHints.anyEnabled
    val showFunding = coin.funding != null
    if (showLevels || showFunding) {
        BrktContextCard(
            coin = coin,
            levelHints = levelHints,
            showLevels = showLevels,
            funding = coin.funding,
            now = now,
            palette = palette,
        )
    }
    if (botPosition != null) {
        BrktBotPositionStrip(pos = botPosition, palette = palette)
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
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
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
private fun BrktContextCard(
    coin: BrktCoin,
    levelHints: BrktLevelHints,
    showLevels: Boolean,
    funding: LiveFunding?,
    now: Long,
    palette: BrktPanelPalette,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .background(palette.surface, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(7.dp),
    ) {
        if (showLevels && coin.levels != null) {
            BrktLevelRows(coin, levelHints)
        }
        if (showLevels && coin.levels != null && funding != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(palette.divider))
        }
        if (funding != null) {
            BrktFundingRows(coin, funding, now)
        }
    }
}

@Composable
private fun BrktLevelRows(
    coin: BrktCoin,
    levelHints: BrktLevelHints,
) {
    val levels = coin.levels ?: return
    val eval = coin.evaluateLevels()
    val sweep90 = coin.isActiveTrade && eval.sweep == BrktSweep.LOW_90D && levelHints.showSweep
    val sweep30 = coin.isActiveTrade && eval.sweep == BrktSweep.LOW_30D && levelHints.showSweep
    val low30Long = coin.isActiveTrade && eval.lower30dLong && levelHints.showLower30d
    val pctText = eval.pos30d?.let { "${(it * 100.0).roundToInt().coerceIn(0, 100)}% of 30d range" }

    val (rightText, rightColor, rightWeight) = when {
        sweep90 -> Triple("TP crosses 90d L (55% hist WR)", Colors.Green, FontWeight.SemiBold)
        sweep30 -> Triple("TP crosses 30d L (47% hist WR)", Colors.Green, FontWeight.SemiBold)
        low30Long && pctText != null -> Triple("$pctText (27% hist WR)", Colors.Yellow, FontWeight.SemiBold)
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

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
private fun BrktFundingRows(
    coin: BrktCoin,
    funding: LiveFunding,
    now: Long,
) {
    val activeSide = coin.side.takeIf { coin.isActiveTrade }
    val display = funding.toDisplay(
        side = activeSide,
        slPct = coin.slPct.takeIf { activeSide != null && it > 0.0 },
        now = now,
    )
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

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt("Funding", size = 11, color = Colors.Muted)
            Txt(
                display.brktSignalText,
                size = 11,
                color = if (display.brktSignalPositive) Colors.Green else Colors.Muted,
                weight = if (display.brktSignalPositive) FontWeight.SemiBold else FontWeight.Medium,
            )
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
            Txt(
                display.carryText,
                size = 10.5,
                color = carryColor,
                weight = FontWeight.SemiBold,
            )
        }
    }
}

private data class Quad(val first: String, val second: String, val third: String, val fourth: String)

private fun formatBarePct(pct: Double): String = String.format(Locale.US, "%.1f", abs(pct))
private fun formatRr(rr: Double): String = String.format(Locale.US, "%.1f", rr)
private fun formatDriftR(driftR: Double): String = String.format(Locale.US, "%+.2f", driftR)

private val OrderMenuBg = Color(0xFF1A1E26)
private val OrderMenuBorder = Color(0xFF2E3442)
private val OrderMenuActiveBg = Color(0xFF232935)
private val OrderMenuInactiveText = Color(0xFFC5CBD6)
private val MildAmberBg = Color(0xFF221D14)

@Composable
private fun BrktOrderFormatDropdown(
    format: BrktOrderFormat,
    leverage: Int,
    lockedToPrice: Boolean,
    palette: BrktPanelPalette,
    onSelect: (BrktOrderFormat) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(lockedToPrice) { if (lockedToPrice) open = false }
    val chevronRot = animatedChevronRotation(open && !lockedToPrice)
    val triggerText = format.triggerLabel(leverage)
    val contentDesc = if (lockedToPrice) {
        "Order display, $triggerText, unavailable in Signal TP/SL"
    } else {
        "Order display, $triggerText"
    }

    Box {
        Row(
            Modifier
                .height(34.dp)
                .widthIn(min = 76.dp)
                .graphicsLayer { alpha = if (lockedToPrice) 0.42f else 1f }
                .clip(RoundedCornerShape(8.dp))
                .background(palette.surface)
                .border(
                    1.dp,
                    if (open && !lockedToPrice) OrderMenuBorder else palette.divider,
                    RoundedCornerShape(8.dp),
                )
                .press(contentDesc, enabled = !lockedToPrice) { open = !open }
                .padding(horizontal = 10.dp),
            Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            Txt(
                triggerText,
                size = 11.5,
                color = if (lockedToPrice) Colors.Muted else Colors.Text,
                weight = FontWeight.SemiBold,
            )
            IconView(
                Icon.Down,
                11,
                Colors.Muted,
                2.1,
                Modifier.graphicsLayer { rotationZ = chevronRot },
            )
        }
        AnimatedDropdownPopup(
            expanded = open && !lockedToPrice,
            onDismissRequest = { open = false },
            alignment = Alignment.TopEnd,
            yOffset = 38.dp,
        ) {
            Column(
                Modifier
                    .width(214.dp)
                    .shadow(14.dp, RoundedCornerShape(11.dp))
                    .clip(RoundedCornerShape(11.dp))
                    .background(OrderMenuBg)
                    .border(1.dp, OrderMenuBorder, RoundedCornerShape(11.dp))
                    .padding(4.dp),
                Arrangement.spacedBy(2.dp),
            ) {
                val items = listOf(
                    Triple(BrktOrderFormat.PRICE, "Price", "Exact stop and target prices"),
                    Triple(BrktOrderFormat.OFFSET, "Offset", "% move from entry (any lev)"),
                    Triple(BrktOrderFormat.ROI, "ROI (${leverage}x)", "Matches ${leverage}x calc leverage"),
                )
                for ((choice, title, sub) in items) {
                    val active = choice == format
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (active) OrderMenuActiveBg else Color.Transparent)
                            .semantics { selected = active }
                            .press("Select $title") {
                                open = false
                                onSelect(choice)
                            }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                title,
                                size = 12.5,
                                color = if (active) Colors.Text else OrderMenuInactiveText,
                                weight = FontWeight.SemiBold,
                            )
                            Txt(sub, size = 10.5, color = Colors.Muted)
                        }
                        if (active) IconView(Icon.Check, 14, Colors.Green, 2.5)
                    }
                }
            }
        }
    }
}

private data class EnterNowPillStyle(
    val bg: Color,
    val border: Color,
    val headColor: Color,
    val detailColor: Color,
    val btnBg: Color,
    val btnTextColor: Color,
    val showWarn: Boolean,
)

@Composable
private fun BrktEnterNowModePill(
    mode: BrktEnterNowMode,
    plan: BrktEnterNowPlan,
    palette: BrktPanelPalette,
    onSwitch: () -> Unit,
) {
    val forcedChase = plan.signalOrder == null
    val isSignal = !forcedChase && mode == BrktEnterNowMode.SIGNAL_TPSL
    val style = when {
        forcedChase || (isSignal && plan.nearStopWarning) -> EnterNowPillStyle(
            bg = Colors.YellowBack,
            border = Colors.Yellow.copy(alpha = 0.50f),
            headColor = Colors.Yellow,
            detailColor = Colors.Yellow,
            btnBg = Colors.Yellow.copy(alpha = 0.20f),
            btnTextColor = Colors.Yellow,
            showWarn = true,
        )
        isSignal -> EnterNowPillStyle(
            bg = palette.surface,
            border = palette.divider,
            headColor = Colors.Text,
            detailColor = Colors.Muted,
            btnBg = palette.control,
            btnTextColor = Colors.Text,
            showWarn = false,
        )
        plan.chaseState == BrktChaseState.PULLBACK -> EnterNowPillStyle(
            bg = Colors.GreenBack,
            border = Colors.Green.copy(alpha = 0.38f),
            headColor = Colors.Text,
            detailColor = Colors.Green,
            btnBg = Colors.Green.copy(alpha = 0.16f),
            btnTextColor = Colors.Green,
            showWarn = false,
        )
        plan.chaseState == BrktChaseState.MILD_EXTENDED -> EnterNowPillStyle(
            bg = MildAmberBg,
            border = Colors.Yellow.copy(alpha = 0.32f),
            headColor = Colors.Yellow,
            detailColor = Colors.Muted,
            btnBg = Colors.Yellow.copy(alpha = 0.14f),
            btnTextColor = Colors.Yellow,
            showWarn = false,
        )
        plan.chaseState == BrktChaseState.HEAVY_EXTENDED -> EnterNowPillStyle(
            bg = Colors.YellowBack,
            border = Colors.Yellow.copy(alpha = 0.55f),
            headColor = Colors.Yellow,
            detailColor = Colors.Yellow,
            btnBg = Colors.Yellow.copy(alpha = 0.20f),
            btnTextColor = Colors.Yellow,
            showWarn = true,
        )
        else -> EnterNowPillStyle(
            bg = palette.surface,
            border = palette.divider,
            headColor = Colors.Text,
            detailColor = Colors.Muted,
            btnBg = palette.control,
            btnTextColor = Colors.Text,
            showWarn = false,
        )
    }

    val prefix = if (isSignal) "Signal TP/SL" else "Chase TP/SL"
    val detail = when {
        forcedChase -> "Past original level"
        isSignal && plan.nearStopWarning -> "Stop < 1% (${formatPctShare(plan.actualSlPct ?: 0.0)}), high size"
        isSignal -> "Original levels, ${formatRr(plan.signalRr ?: plan.chaseRr)}R"
        plan.chaseState == BrktChaseState.PULLBACK ->
            "Pullback, Signal gives ${formatRr(plan.signalRr ?: plan.chaseRr)}R"
        plan.chaseState == BrktChaseState.MILD_EXTENDED || plan.chaseState == BrktChaseState.HEAVY_EXTENDED ->
            "${formatDriftR(plan.driftR)}R (+${formatBarePct(plan.movePct * 100.0)}%) past"
        else -> "Re-anchored, ${formatRr(plan.chaseRr)}R"
    }
    val actionLabel = if (isSignal) "Chase" else "Signal"
    val actionDesc = if (isSignal) "Switch to Chase TP/SL" else "Switch to Signal TP/SL"

    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(style.bg)
            .border(1.dp, style.border, RoundedCornerShape(8.dp))
            .padding(start = 10.dp, end = 6.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).padding(end = 6.dp),
            Arrangement.spacedBy(5.dp),
            Alignment.CenterVertically,
        ) {
            if (style.showWarn) {
                IconView(Icon.Warning, 12, Colors.Yellow, 2.0)
            }
            Txt(
                buildAnnotatedString {
                    withStyle(SpanStyle(style.headColor, fontWeight = FontWeight.SemiBold)) {
                        append(prefix)
                    }
                    withStyle(SpanStyle(Colors.Faint)) { append(" | ") }
                    withStyle(SpanStyle(style.detailColor, fontWeight = FontWeight.Medium)) {
                        append(detail)
                    }
                },
                size = 11,
                color = Colors.Muted,
            )
        }
        if (!forcedChase) {
            Row(
                Modifier
                    .height(22.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(style.btnBg)
                    .press(actionDesc, onClick = onSwitch)
                    .padding(horizontal = 7.dp),
                Arrangement.spacedBy(4.dp),
                Alignment.CenterVertically,
            ) {
                IconView(Icon.Swap, 10, style.btnTextColor, 2.1)
                Txt(actionLabel, size = 10.5, color = style.btnTextColor, weight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun OrderStripCell(
    label: String,
    value: String,
    copyDesc: String,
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
            .press(copyDesc, touches = touches, onClick = onClick)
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
private fun BrktBotPositionStrip(pos: BotOpenPosition, palette: BrktPanelPalette) {
    val isLive = pos.mode == BotMode.LIVE
    val modeLabel = if (isLive) "Live Bot" else "Demo Bot"
    val modeColor = if (isLive) Colors.Green else Colors.Yellow
    val modeBg = if (isLive) Colors.GreenBack else Colors.YellowBack
    val armedLabel = when {
        pos.slArmed && pos.tpArmed -> "SL/TP armed"
        pos.slArmed -> "SL armed"
        else -> "SL unarmed"
    }
    val pnlColor = profitColor(pos.unrealizedPnlUsdt)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .height(36.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(palette.surface)
            .padding(horizontal = 10.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(modeBg)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Txt(modeLabel, size = 10, color = modeColor, weight = FontWeight.SemiBold)
            }
            Txt(
                "Fill ${price(pos.fillPrice, pos.decimals)}, $armedLabel",
                size = 11.5,
                color = Colors.Muted,
            )
        }
        Txt(
            "${signed(pos.unrealizedPnlUsdt, 2)} USDT",
            size = 11.5,
            color = pnlColor,
            weight = FontWeight.SemiBold,
        )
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
    backtestDelta: BrktBacktestDelta?,
    read: Read<BrktHistory>?,
    palette: BrktPanelPalette,
    now: Long,
    useUtc: Boolean,
    onSelectSignal: (BrktPastSignal) -> Unit,
    modifier: Modifier,
) {
    item {
        Box(modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(palette.divider))
        BrktSetupWinRate(
            coin = coin,
            settings = settings,
            results = results,
            backtestDelta = backtestDelta,
            history = read?.value,
            historyLoaded = read != null,
            palette = palette,
            modifier = modifier,
        )
    }
    val grouped = groupByBrktMonth(
        items = read?.value?.signals.orEmpty(),
        yearMonthOf = { brktYearMonthOf(it.time, useUtc = useUtc) },
        keyOf = { idx, s -> "sig-${s.time}-$idx" },
    )
    items(grouped, key = { it.key }) { entry ->
        when (entry) {
            is BrktGroupedItem.Header -> BrktMonthSeparator(
                label = entry.label,
                modifier = modifier.padding(horizontal = 16.dp),
            )
            is BrktGroupedItem.Entry -> {
                val signal = entry.item
                val isClosed = signal.won != null && signal.closedAt != null
                BrktUnifiedTradeRow(
                    won = signal.won,
                    primaryLabel = AnnotatedString(price(signal.entry, coin.decimals)),
                    side = signal.side,
                    confidenceTier = signal.confidenceTier,
                    confidenceScore = signal.confidenceScore,
                    slPct = signal.slPct,
                    timestampText = brktRowTimestamp(signal.time, now, useUtc = useUtc),
                    r = signal.r,
                    durationText = signal.closedAt?.let { duration((it - signal.time).coerceAtLeast(0L)) },
                    modifier = modifier.padding(horizontal = 16.dp),
                    showDivider = entry.showDivider,
                    onClick = if (isClosed) ({ onSelectSignal(signal) }) else null,
                )
            }
        }
    }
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
    backtestDelta: BrktBacktestDelta?,
    history: BrktHistory?,
    historyLoaded: Boolean,
    palette: BrktPanelPalette,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val preset = settings.preset
    val capMode = settings.capMode
    val tierBacktest = remember(context, preset, capMode, backtestDelta) {
        val hasFreshDelta = backtestDelta != null && backtestDelta.throughDate.isAfter(BRKT_BACKTEST_END)
        if (capMode == BrktCapMode.SIDE_3 && !hasFreshDelta) {
            preset.tierBacktest
        } else {
            val allTrades = runCatching {
                val staticBundle = BrktBacktestData.load(context, preset, capMode)
                mergeBrktBacktest(staticBundle, backtestDelta, preset).low.closedTrades
            }.getOrNull()
            if (allTrades.isNullOrEmpty()) {
                preset.tierBacktest
            } else {
                listOf(
                    Triple(BrktConfidenceTier.HIGH, "High (4-5/5)", allTrades.filter { it.tier == BrktConfidenceTier.HIGH }),
                    Triple(BrktConfidenceTier.MED, "Med (3/5)", allTrades.filter { it.tier == BrktConfidenceTier.MED }),
                    Triple(BrktConfidenceTier.LOW, "Low (0-2/5)", allTrades.filter { it.tier == BrktConfidenceTier.LOW }),
                ).map { (tier, title, group) ->
                    val won = group.count { it.won }
                    val wr = if (group.isEmpty()) 0.0 else won.toDouble() / group.size
                    BrktBacktestTier(tier, title, wr, group.size, won)
                }
            }
        }
    }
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
            for (ref in tierBacktest) {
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
            Txt("5y Binance 3+0 ${capMode.shortLabel} reference", Modifier.padding(top = 4.dp), 11, Colors.Muted)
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
