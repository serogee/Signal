package io.github.serogee.signal.ui.brkt

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BotOpenPosition
import io.github.serogee.signal.data.BrktCoin
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.DragDismissSheet
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.coins.ChartWindow
import io.github.serogee.signal.ui.coins.profitColor
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val POSITION_HOUR_MS = 3_600_000L
private const val POSITION_PRE_HOURS = 12L
private val SheetQuietSurface = Color(0xFF181C23)
private val SheetQuietDivider = Color(0xFF232833)
private val SheetChartBg = Color(0xFF0A0C0F)

/**
 * Signed entry slippage share matching server binance-trader.ts and demo-engine.ts:
 * positive is favorable (filled cheaper on Long or higher on Short), negative is adverse.
 */
fun botSlippagePct(side: Side, entrySignal: Double, fillPrice: Double): Double {
    if (entrySignal <= 0.0 || fillPrice <= 0.0) return 0.0
    val dir = if (side == Side.LONG) 1.0 else -1.0
    return (dir * (entrySignal - fillPrice)) / entrySignal
}

/** Actual stop-loss distance share measured from fillPrice (accounts for entry slippage). */
fun botActualSlPct(fillPrice: Double, stopLoss: Double, fallbackSlPct: Double): Double =
    if (fillPrice > 0.0 && stopLoss > 0.0) abs(fillPrice - stopLoss) / fillPrice else fallbackSlPct

/** Actual take-profit distance share measured from fillPrice (accounts for entry slippage). */
fun botActualTpPct(fillPrice: Double, takeProfit: Double, fallbackTpPct: Double): Double =
    if (fillPrice > 0.0 && takeProfit > 0.0) abs(takeProfit - fillPrice) / fillPrice else fallbackTpPct

/** Actual position notional size in USDT (qty * fillPrice). */
fun botPositionSizeUsdt(pos: BotOpenPosition): Double = pos.qty * pos.fillPrice

/** Updates the latest 1h candle with the position's live mark price so the chart tracks live moves. */
internal fun patchLatestCandleWithMark(candles: List<Candle>, markPrice: Double): List<Candle> {
    if (candles.isEmpty() || markPrice <= 0.0) return candles
    val last = candles.last()
    val updated = last.copy(
        high = max(last.high, markPrice),
        low = min(last.low, markPrice),
        close = markPrice,
    )
    return candles.dropLast(1) + updated
}

internal fun formatSignedDollar(value: Double): String {
    val absStr = BigDecimal.valueOf(abs(value)).setScale(2, RoundingMode.HALF_UP).toPlainString()
    return if (value < 0.0) "-$$absStr" else "+$$absStr"
}

private fun formatDollar(value: Double): String {
    val absStr = BigDecimal.valueOf(abs(value)).setScale(2, RoundingMode.HALF_UP).toPlainString()
    return "$$absStr"
}

internal fun formatSlippageDisplay(slippageShare: Double): Pair<String, Color> {
    val pct = slippageShare * 100.0
    if (abs(pct) < 0.005) return "0.00%" to Colors.Muted
    val text = String.format(Locale.US, "%+.2f%%", pct)
    return text to if (pct > 0.0) Colors.Green else Colors.Red
}

/** Shared Close confirmation card used both inside the pull-up sheet and from swipe-left Close. */
@Composable
internal fun BotCloseConfirmContent(
    pos: BotOpenPosition,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Txt("Close ${symbolText(pos.symbol)}?", size = 16.5, weight = FontWeight.SemiBold)
            Txt(
                "Market-closes the open ${pos.side.name.lowercase()} position and cancels its SL and TP orders immediately.",
                size = 12.5,
                color = Colors.Muted,
                maxLines = 3,
            )
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            val cancelTouches = remember { MutableInteractionSource() }
            val cancelScale = rememberPressScale(cancelTouches, pressedScale = 0.96f)
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .scale(cancelScale)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Colors.SheetRaised)
                    .press("Cancel", touches = cancelTouches, onClick = onCancel),
                Alignment.Center,
            ) {
                Txt("Cancel", size = 13.5, color = Colors.Text, weight = FontWeight.SemiBold)
            }
            val closeTouches = remember { MutableInteractionSource() }
            val closeScale = rememberPressScale(closeTouches, pressedScale = 0.96f)
            Row(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .scale(closeScale)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Colors.Red)
                    .press("Confirm close ${pos.symbol}", touches = closeTouches, onClick = onConfirm),
                Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                Alignment.CenterVertically,
            ) {
                IconView(Icon.Cross, 14, Colors.OnRed, 2.3)
                Txt("Close position", size = 13.5, color = Colors.OnRed, weight = FontWeight.SemiBold)
            }
        }
    }
}

private enum class PositionChartState { Loading, Loaded, Unavailable }

/**
 * Non-expandable Bot open-position pull-up sheet with live 1h chart, Left V3 Fill/Stop/Target strip
 * (slippage on Fill and slippage-adjusted Stop/Target %), Center V3 position card with Signal and Risk,
 * Binance + Close position on the same bar, and an animated in-sheet Close confirmation transition.
 */
@Composable
internal fun BrktBotPositionSheet(
    position: BotOpenPosition?,
    now: Long,
    loadCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle>,
    onOpenBinance: (String) -> Unit,
    onClosePosition: (BotOpenPosition) -> Unit,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var rendered by remember { mutableStateOf(position) }
    if (position != null) rendered = position
    val shown = rendered

    var confirmingClose by remember(shown?.tradeId) { mutableStateOf(false) }
    var closeSubmitted by remember(shown?.tradeId) { mutableStateOf(false) }
    var wasVisible by remember { mutableStateOf(position != null) }
    val isVisible = position != null
    if (isVisible && !wasVisible) {
        confirmingClose = false
        closeSubmitted = false
    }
    wasVisible = isVisible

    var toast by remember(shown?.tradeId) { mutableStateOf<BrktToastMessage?>(null) }
    var toastSeq by remember(shown?.tradeId) { mutableLongStateOf(0L) }
    LaunchedEffect(toast?.id) {
        if (toast == null) return@LaunchedEffect
        delay(1_500L)
        toast = null
    }

    fun copyValue(label: String, value: String) {
        onCopy(value)
        toast = BrktToastMessage(++toastSeq, label, value)
    }

    Box(Modifier.fillMaxSize()) {
        DragDismissSheet(
            visible = position != null && shown != null,
            onDismiss = onDismiss,
            scrimLabel = "Close position details",
            paneTitleText = shown?.let { "${it.symbol} open position" },
            sheetBackground = Colors.Sheet,
        ) {
            if (shown != null) {
                BackHandler(enabled = position != null && confirmingClose) {
                    confirmingClose = false
                }
                AnimatedContent(
                    targetState = confirmingClose,
                    transitionSpec = {
                        val forward = targetState
                        val enter = slideInHorizontally(tween(240, easing = BrktEase)) { w ->
                            if (forward) w / 6 else -w / 6
                        } + fadeIn(tween(200))
                        val exit = slideOutHorizontally(tween(190, easing = BrktEase)) { w ->
                            if (forward) -w / 6 else w / 6
                        } + fadeOut(tween(150))
                        (enter togetherWith exit).using(
                            SizeTransform(clip = true) { _, _ -> tween(240, easing = BrktEase) },
                        )
                    },
                    label = "botPositionSheetStep",
                ) { inConfirm ->
                    if (inConfirm) {
                        BotCloseConfirmContent(
                            pos = shown,
                            onCancel = { confirmingClose = false },
                            onConfirm = {
                                val active = position ?: return@BotCloseConfirmContent
                                if (!confirmingClose || closeSubmitted) return@BotCloseConfirmContent
                                closeSubmitted = true
                                onClosePosition(active)
                                onDismiss()
                            },
                        )
                    } else {
                        BotPositionDetailsContent(
                            pos = shown,
                            now = now,
                            loadCandles = loadCandles,
                            onCopy = ::copyValue,
                            onOpenBinance = { if (position != null) onOpenBinance(shown.symbol) },
                            onStartClose = { if (position != null) confirmingClose = true },
                        )
                    }
                }
            }
        }

        Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
            BrktCopyToast(
                toast = toast.takeIf { position != null && !confirmingClose },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
            )
        }
    }
}

@Composable
private fun BotPositionDetailsContent(
    pos: BotOpenPosition,
    now: Long,
    loadCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle>,
    onCopy: (label: String, value: String) -> Unit,
    onOpenBinance: () -> Unit,
    onStartClose: () -> Unit,
) {
    var chartState by remember(pos.tradeId) { mutableStateOf(PositionChartState.Loading) }
    var rawCandles by remember(pos.tradeId) { mutableStateOf<List<Candle>>(emptyList()) }
    val window = remember(pos.tradeId) { ChartWindow() }

    LaunchedEffect(pos.tradeId) {
        chartState = PositionChartState.Loading
        val start = (pos.openedAt - POSITION_PRE_HOURS * POSITION_HOUR_MS).coerceAtLeast(0L)
        val end = ((max(now, pos.openedAt) / 60_000L) + 1L) * 60_000L
        val loaded = try {
            loadCandles(pos.symbol, start, end)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            emptyList()
        }
        if (loaded.isNotEmpty()) {
            rawCandles = loaded
            window.reset()
            chartState = PositionChartState.Loaded
        } else {
            rawCandles = emptyList()
            chartState = PositionChartState.Unavailable
        }
    }

    val liveCandles = remember(rawCandles, pos.markPrice) {
        patchLatestCandleWithMark(rawCandles, pos.markPrice)
    }

    val isLive = pos.mode == BotMode.LIVE
    val modeLabel = if (isLive) "Live" else "Demo"
    val modeColor = if (isLive) Colors.Green else Colors.Orange
    val modeBg = if (isLive) Colors.GreenBack else Colors.OrangeBack

    val armedLabel = when {
        pos.slArmed && pos.tpArmed -> "SL/TP armed"
        pos.slArmed -> "SL only"
        else -> "Unarmed"
    }
    val armedColor = when {
        pos.slArmed && pos.tpArmed -> Colors.Green
        pos.slArmed -> Colors.Yellow
        else -> Colors.Red
    }
    val armedBg = when {
        pos.slArmed && pos.tpArmed -> Colors.GreenBack
        pos.slArmed -> Colors.YellowBack
        else -> Colors.RedBack
    }

    val pnlColor = profitColor(pos.unrealizedPnlUsdt)
    val openAge = duration((now - pos.openedAt).coerceAtLeast(0L))
    val slippageShare = botSlippagePct(pos.side, pos.entrySignal, pos.fillPrice)
    val (slipText, slipColor) = formatSlippageDisplay(slippageShare)
    val actualSlPct = botActualSlPct(pos.fillPrice, pos.stopLoss, pos.slPct)
    val actualTpPct = botActualTpPct(pos.fillPrice, pos.takeProfit, pos.tpPct)
    val sizeUsdt = botPositionSizeUsdt(pos)

    val fillStr = price(pos.fillPrice, pos.decimals)
    val stopStr = price(pos.stopLoss, pos.decimals)
    val tpStr = price(pos.takeProfit, pos.decimals)
    val signalStr = price(pos.entrySignal, pos.decimals)
    val tpStatus = if (pos.tpArmed) "Armed" else "Pending"

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
    ) {
        // Header: Symbol + Side + Mode + Tier (no Bell, no Star, no Expand)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            Txt(
                symbolText(pos.symbol, 11),
                Modifier.weight(1f, fill = false),
                size = 16.5,
                weight = FontWeight.SemiBold,
            )
            SideTag(pos.side)
            Box(
                Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(modeBg)
                    .padding(horizontal = 5.dp, vertical = 1.5.dp),
            ) {
                Txt(modeLabel, size = 10.5, color = modeColor, weight = FontWeight.SemiBold)
            }
            if (pos.confidenceTier != null && pos.confidenceScore != null) {
                BrktTierBadge(pos.confidenceTier, pos.confidenceScore, compact = true)
            }
        }

        // Live mark price + armed badge + PnL & open duration
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), Arrangement.spacedBy(2.dp)) {
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Txt(price(pos.markPrice, pos.decimals), size = 21, weight = FontWeight.SemiBold, lineHeight = 1.15)
                Box(
                    Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(armedBg)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Txt(armedLabel, size = 11, color = armedColor, weight = FontWeight.SemiBold)
                }
            }
            Txt(
                buildAnnotatedString {
                    withStyle(SpanStyle(pnlColor, fontWeight = FontWeight.Medium)) {
                        append("${formatSignedDollar(pos.unrealizedPnlUsdt)} USDT (${signed(pos.unrealizedR, 2)}R)")
                    }
                    append(", $openAge open")
                },
                size = 12,
                color = Colors.Muted,
            )
        }

        // Live 1h candlestick chart (no pan/zoom drag so vertical swipe-down dismisses smoothly anywhere)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .height(112.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(SheetChartBg),
            Alignment.Center,
        ) {
            when (chartState) {
                PositionChartState.Loading -> {
                    Txt("Loading 1h candles...", size = 12, color = Colors.Muted)
                }
                PositionChartState.Loaded -> {
                    val chartCoin = remember(pos) { pos.toSyntheticChartCoin() }
                    BrktPriceChart(
                        candles = liveCandles,
                        coin = chartCoin,
                        window = window,
                        showOrder = true,
                        crowded = { 0f },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 4.dp)
                            .semantics { contentDescription = "${pos.symbol} open position chart" },
                        anchorTime = pos.openedAt,
                    )
                }
                PositionChartState.Unavailable -> {
                    Txt("1h chart unavailable", size = 12, color = Colors.Muted)
                }
            }
        }

        // Left-aligned V3 Fill / Stop / Target strip (slippage on Fill, actual SL & TP % from Fill)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .height(52.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(SheetQuietSurface),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PositionOrderCell(
                label = buildAnnotatedString {
                    append("Fill ")
                    withStyle(SpanStyle(slipColor, fontWeight = FontWeight.Medium)) { append(slipText) }
                },
                value = fillStr,
                valueColor = Colors.Text,
                copyDesc = "Copy fill, $fillStr",
                modifier = Modifier.weight(1f),
            ) { onCopy("Fill", fillStr) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(SheetQuietDivider))
            PositionOrderCell(
                label = buildAnnotatedString { append("Stop ${formatPctShare(actualSlPct)}") },
                value = stopStr,
                valueColor = Colors.Red,
                copyDesc = "Copy stop, $stopStr",
                modifier = Modifier.weight(1f),
            ) { onCopy("Stop", stopStr) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(SheetQuietDivider))
            PositionOrderCell(
                label = buildAnnotatedString { append("Target ${formatPctShare(actualTpPct)}") },
                value = tpStr,
                valueColor = Colors.Green,
                copyDesc = "Copy target, $tpStr",
                modifier = Modifier.weight(1f),
            ) { onCopy("Target", tpStr) }
        }

        // Center V3 bottom Position Card (Signal, TP status, Margin, Size, Risk, Iso leverage)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(SheetQuietSurface)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            Arrangement.spacedBy(7.dp),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt(
                    buildAnnotatedString {
                        append("Signal ")
                        withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) { append(signalStr) }
                    },
                    size = 12,
                    color = Colors.Muted,
                )
                Txt(
                    buildAnnotatedString {
                        append("TP ")
                        withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) {
                            append("${pos.tpOrderType.label}, $tpStatus")
                        }
                    },
                    size = 12,
                    color = Colors.Muted,
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(SheetQuietDivider))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt(
                    buildAnnotatedString {
                        append("Margin ")
                        withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) {
                            append(formatDollar(pos.marginUsdt))
                        }
                    },
                    size = 12,
                    color = Colors.Muted,
                )
                Txt(
                    buildAnnotatedString {
                        append("Size ")
                        withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) {
                            append(formatDollar(sizeUsdt))
                        }
                    },
                    size = 12,
                    color = Colors.Muted,
                )
                Txt(
                    buildAnnotatedString {
                        append("Risk ")
                        withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) {
                            append(formatDollar(pos.actualRiskUsdt))
                        }
                    },
                    size = 12,
                    color = Colors.Muted,
                )
                Txt("Iso ${pos.leverage}x", size = 12, color = Colors.Text, weight = FontWeight.SemiBold)
            }
        }

        // Bottom Action Bar: Binance + Close position on the same bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            val binanceTouches = remember { MutableInteractionSource() }
            val binanceScale = rememberPressScale(binanceTouches, pressedScale = 0.96f)
            Box(
                Modifier
                    .weight(1f)
                    .height(42.dp)
                    .scale(binanceScale)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SheetQuietSurface)
                    .press("Open ${pos.symbol} on Binance", touches = binanceTouches, onClick = onOpenBinance),
                Alignment.Center,
            ) {
                Txt("Binance", size = 13.5, color = Colors.Text, weight = FontWeight.Medium)
            }
            val closeTouches = remember { MutableInteractionSource() }
            val closeScale = rememberPressScale(closeTouches, pressedScale = 0.96f)
            Row(
                Modifier
                    .weight(1f)
                    .height(42.dp)
                    .scale(closeScale)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Colors.RedBack)
                    .border(1.dp, Colors.Red.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .press("Close ${pos.symbol} position", touches = closeTouches, onClick = onStartClose),
                Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                Alignment.CenterVertically,
            ) {
                IconView(Icon.Cross, 14, Colors.Red, 2.2)
                Txt("Close position", size = 13.5, color = Colors.Red, weight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PositionOrderCell(
    label: androidx.compose.ui.text.AnnotatedString,
    value: String,
    valueColor: Color,
    copyDesc: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    val scale = rememberPressScale(touches, pressedScale = 0.96f)
    Column(
        modifier
            .fillMaxHeight()
            .scale(scale)
            .press(copyDesc, touches = touches, onClick = onClick)
            .padding(horizontal = 10.dp),
        Arrangement.Center,
        Alignment.Start,
    ) {
        Txt(label, size = 11, color = Colors.Muted)
        Txt(value, size = 13, color = valueColor, weight = FontWeight.SemiBold)
    }
}

private fun BotOpenPosition.toSyntheticChartCoin(): BrktCoin = BrktCoin(
    symbol = symbol,
    kind = Kind.VOLATILE,
    status = BrktStatus.IN_TRADE,
    side = side,
    price = markPrice,
    prevHigh = 0.0,
    prevLow = 0.0,
    atrSlPct = slPct,
    slPct = slPct,
    tpPct = tpPct,
    posUsd = botPositionSizeUsdt(this),
    entry = fillPrice,
    stopLoss = stopLoss,
    takeProfit = takeProfit,
    openedAt = openedAt,
    decimals = decimals,
    tick = 0.0,
    chart = 0,
)
