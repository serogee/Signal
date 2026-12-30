package io.github.serogee.signal.ui.brkt

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.serogee.signal.data.BrktCoin
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.BrktLive
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.Stopped
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.ui.LimitText
import io.github.serogee.signal.ui.LiveDot
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.StrategyBrand
import io.github.serogee.signal.ui.coins.color
import io.github.serogee.signal.ui.coins.profitColor
import io.github.serogee.signal.ui.color
import io.github.serogee.signal.ui.isOffline
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import io.github.serogee.signal.ui.timeOf
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.max
import kotlin.math.min

internal val BRKT_ORDER_BAR_WIDTH = 176.dp
private val MIDDLE = BRKT_ORDER_BAR_WIDTH
private val CURRENT = 62.dp
private const val HOUR_MS = 3_600_000L
internal const val BRKT_VIEW_FADE = 240
private val SwapEase = CubicBezierEasing(0.34f, 1.4f, 0.64f, 1f)
private val SweepRowTint = Color(0xFF081510)
private val Lower30RowTint = Color(0xFF171308)

/** What active Brkt trade rows show in the middle bar and right distance column. */
enum class BrktRowView(val label: String) {
    TpSl("TP/SL"),
    HighLow("High/Low");

    val next get() = if (this == TpSl) HighLow else TpSl
}

internal fun formatPctShare(share: Double): String {
    val pct = BigDecimal.valueOf(share * 100.0).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros()
    return "${pct.toPlainString()}%"
}

internal fun formatUsd(amount: Double): String {
    val text = BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP).toPlainString()
    return "$$text"
}

internal fun nextHourCloseTime(now: Long): Long = (now / HOUR_MS + 1) * HOUR_MS

/** Isolated Brkt (1h 24h breakout) Coins list screen matching the approved preview. */
@Composable
fun BrktCoinsScreen(
    live: Read<BrktLive>?,
    now: Long,
    watched: List<String>,
    muted: Set<String>,
    onTouch: (BrktCoin?) -> Unit,
    onOpen: (BrktCoin) -> Unit,
    onAdd: () -> Unit,
    onScan: (() -> Unit)? = null,
    view: BrktRowView = BrktRowView.TpSl,
    onView: () -> Unit = {},
    openDirection: OpenDirection = OpenDirection.ENTRY,
    levelHints: BrktLevelHints = BrktLevelHints(),
    timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
) = Column(Modifier.fillMaxSize()) {
    val data = live?.value
    BrktHomeBar(data, now, view, onView, strategyActive, onSwitchStrategy)
    if (data == null) {
        if (live != null) Message("No Brkt3 coins yet", "Start the server")
        return@Column
    }
    val offline = isOffline(data.checkedAt, now)
    val old = if (offline) Modifier.gray() else Modifier
    if (offline) BrktOfflineBox(data.checkedAt) else BrktMarketBar(data, now, timeDisplay)
    LazyColumn(Modifier.fillMaxSize()) {
        val row: @Composable (BrktCoin) -> Unit = {
            BrktCoinRow(it, it.symbol in muted, view, openDirection, levelHints, old, onTouch, onOpen)
        }
        val groups = listOf(
            "Top volatility" to data.coins.filter { it.kind == Kind.VOLATILE },
            "Top volume spike" to data.coins.filter { it.kind == Kind.SPIKE },
            "Watched coins" to brktWatchedCoins(data.coins, watched),
        ).filter { (title, coins) -> coins.isNotEmpty() || title == "Watched coins" }
        groups.forEachIndexed { i, (title, coins) ->
            item(title) {
                BrktHeading(title, coins.size, if (i == 0) 16.dp else 18.dp, old)
                if (coins.isNotEmpty()) BrktColumnNames(view)
            }
            items(coins, { "$title ${it.symbol}" }) { row(it) }
        }
        item {
            if (groups.last().second.isNotEmpty()) {
                Box(Modifier.padding(16.dp, 8.dp, 16.dp, 4.dp).fillMaxWidth().height(1.dp).background(Colors.Tag))
            }
        }
        if (!offline) item { BrktAddCoin(onAdd, onScan) }
    }
}

@Composable
private fun BrktHomeBar(
    live: BrktLive?,
    now: Long,
    view: BrktRowView,
    onView: () -> Unit,
    strategyActive: Boolean,
    onSwitchStrategy: (() -> Unit)?,
) = Row(
    Modifier.fillMaxWidth().height(52.dp).padding(start = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.weight(1f), Alignment.CenterStart) {
        StrategyBrand(Strategy.BRKT, active = strategyActive, onSwitch = onSwitchStrategy)
    }
    if (live != null) {
        LiveDot(live.checkedAt, now)
        BrktViewButton(view, onView)
    }
}

@Composable
private fun BrktViewButton(view: BrktRowView, onView: () -> Unit) {
    val labelWidth = with(LocalDensity.current) { 54.sp.toDp() }
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) snap() else tween(BRKT_VIEW_FADE),
        label = "brktViewPress",
    )
    val swapRotation by animateFloatAsState(
        targetValue = if (view == BrktRowView.HighLow) 180f else 0f,
        animationSpec = tween(260, easing = SwapEase),
        label = "brktViewSwap",
    )
    val iconColor = lerp(Colors.Muted, Colors.Text, press)
    Box(
        Modifier
            .height(52.dp)
            .press("Show ${view.next.label}", touches = touches, onClick = onView)
            .padding(start = 12.dp, end = 16.dp),
        Alignment.Center,
    ) {
        Row(
            Modifier
                .scale(1f - 0.05f * press)
                .height(28.dp)
                .background(lerp(Colors.Raised, Colors.Tag, press), RoundedCornerShape(8.dp))
                .padding(horizontal = 9.dp),
            Arrangement.spacedBy(5.dp),
            Alignment.CenterVertically,
        ) {
            AnimatedContent(
                targetState = view,
                modifier = Modifier.width(labelWidth).height(18.dp).clipToBounds(),
                transitionSpec = {
                    val dir = if (targetState == BrktRowView.HighLow) 1 else -1
                    (slideInVertically(tween(BRKT_VIEW_FADE, easing = BrktEase)) { dir * it } + fadeIn(tween(180))) togetherWith
                        (slideOutVertically(tween(BRKT_VIEW_FADE, easing = BrktEase)) { -dir * it } + fadeOut(tween(150))) using
                        SizeTransform(clip = true)
                },
                contentAlignment = Alignment.Center,
                label = "brktViewLabel",
            ) { shown ->
                Txt(
                    shown.label,
                    Modifier.fillMaxWidth(),
                    size = 12,
                    color = Colors.Text,
                    weight = FontWeight.Medium,
                    align = TextAlign.Center,
                )
            }
            Box(Modifier.graphicsLayer { rotationZ = swapRotation }) {
                IconView(Icon.Swap, 13, iconColor, 2.2)
            }
        }
    }
}

@Composable
private fun BrktMarketBar(live: BrktLive, now: Long, timeDisplay: TimeDisplay) {
    LimitText(1.08f) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            @Composable
            fun Metric(name: String, value: String, color: Color, nameColor: Color = Colors.Muted, modifier: Modifier) =
                Column(modifier) {
                    Txt(name, size = 11, color = nameColor)
                    Txt(value, size = 14, color = color, weight = FontWeight.SemiBold)
                }
            Metric("Alts 14d", percent(live.alt14), live.stopped[MarketChange.Alts14].color, modifier = Modifier.weight(1f))
            Metric("BTC 7d", percent(live.btc7), live.stopped[MarketChange.Btc7].color, modifier = Modifier.weight(1f))
            if (live.btcRiseFilter) {
                Metric("BTC 30d", percent(live.btc30), live.stopped[MarketChange.Btc30].color, modifier = Modifier.weight(1f))
            } else {
                Metric("1h close", timeOf(nextHourCloseTime(now), timeDisplay.zoneId()), Colors.Muted, modifier = Modifier.weight(1f))
            }
            Column(Modifier.width(112.dp), horizontalAlignment = Alignment.End) {
                val (sides, color) = when {
                    !live.enabled -> "Paused" to Colors.Muted
                    live.longsBlocked && live.shortsBlocked -> "Avoid" to Stopped.Both.color
                    live.longsBlocked -> "Shorts only" to Stopped.Longs.color
                    live.shortsBlocked -> "Longs only" to Stopped.Shorts.color
                    else -> "Longs / Shorts" to Colors.Text
                }
                Txt("Sides", size = 11, color = Colors.Text)
                Txt(sides, size = 14, color = color, weight = FontWeight.SemiBold)
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
}

@Composable
private fun BrktHeading(text: String, count: Int, space: Dp, modifier: Modifier) = Row(
    modifier.fillMaxWidth().padding(start = 16.dp, top = space, end = 16.dp, bottom = 7.dp),
    Arrangement.spacedBy(10.dp),
    Alignment.CenterVertically,
) {
    Txt(text, Modifier.semantics { heading() }, 14, Colors.Muted, weight = FontWeight.SemiBold)
    Box(Modifier.weight(1f).height(1.dp).background(Colors.Tag))
    Txt("$count", size = 12, color = Colors.Muted)
}

@Composable
private fun BrktColumnNames(view: BrktRowView) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
    Txt("Stop / Tier", Modifier.weight(1f), 11, Colors.Muted)
    AnimatedContent(
        targetState = view,
        modifier = Modifier.padding(start = 8.dp).width(MIDDLE).clipToBounds(),
        transitionSpec = {
            val dir = if (targetState == BrktRowView.HighLow) 1 else -1
            (slideInVertically(tween(220, easing = BrktEase)) { dir * it } + fadeIn(tween(180))) togetherWith
                (slideOutVertically(tween(220, easing = BrktEase)) { -dir * it } + fadeOut(tween(150))) using
                SizeTransform(clip = true)
        },
        contentAlignment = Alignment.CenterStart,
        label = "brktColName",
    ) { shown ->
        Txt(
            if (shown == BrktRowView.TpSl) "24h Low to High / Open" else "24h Low to High",
            size = 11,
            color = Colors.Muted,
        )
    }
    Txt("Current", Modifier.padding(start = 4.dp).width(CURRENT), 11, Colors.Muted, align = TextAlign.End)
}

@Composable
private fun BrktCoinRow(
    coin: BrktCoin,
    muted: Boolean,
    view: BrktRowView,
    openDirection: OpenDirection,
    levelHints: BrktLevelHints,
    modifier: Modifier,
    onTouch: (BrktCoin?) -> Unit,
    onOpen: (BrktCoin) -> Unit,
) {
    val current by rememberUpdatedState(coin)
    val isTriggered = coin.status == BrktStatus.TRIGGERED
    val showsOrder = coin.isActiveTrade && view == BrktRowView.TpSl
    val lowVolSkipped = coin.brkt3?.vol50Passed == false && !coin.isActiveTrade
    val triggeredColor = coin.side?.color.takeIf { isTriggered && !coin.filtered }
    val symColor = when {
        triggeredColor != null -> triggeredColor
        coin.filtered || lowVolSkipped -> Colors.Muted
        else -> Colors.Text
    }
    val eval = if (coin.isActiveTrade) coin.evaluateLevels() else null
    val stripeColor = when {
        eval?.sweep != null && levelHints.showSweep -> Colors.Green
        eval?.lower30dLong == true && levelHints.showLower30d -> Colors.Yellow
        else -> null
    }
    val rowTint = when (stripeColor) {
        Colors.Green -> SweepRowTint
        Colors.Yellow -> Lower30RowTint
        else -> Color.Transparent
    }
    val stripeMod = if (stripeColor != null) {
        Modifier
            .background(rowTint)
            .drawWithContent {
                drawContent()
                val w = 2.5.dp.toPx()
                val inset = 8.dp.toPx()
                val h = (size.height - inset * 2).coerceAtLeast(0f)
                drawRoundRect(
                    color = stripeColor,
                    topLeft = Offset(0f, inset),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(w, w),
                )
            }
    } else {
        Modifier
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(66.dp)
            .then(stripeMod)
            .graphicsLayer {
                alpha = when {
                    coin.filtered -> 0.62f
                    lowVolSkipped -> 0.55f
                    else -> 1f
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onTouch(current)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        if (event.changes.any { it.pressed && it.isConsumed }) onTouch(null)
                    } while (event.changes.any { it.pressed })
                    onTouch(null)
                }
            }
            .press { onOpen(current) }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Txt(symbolText(coin.symbol, 10), size = 15, color = symColor, weight = FontWeight.SemiBold)
            Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                if (coin.status == BrktStatus.LOADING) {
                    Txt("Loading", size = 12, color = Colors.Muted)
                } else if (coin.hasTrade && coin.side != null) {
                    SideTag(coin.side, active = !coin.filtered)
                    val tier = coin.confidence?.tier
                    val score = coin.confidence?.score
                    if (tier != null && score != null) {
                        BrktTierBadge(tier, score, compact = true)
                    } else {
                        Txt(
                            formatUsd(coin.posUsd),
                            size = 12,
                            color = triggeredColor ?: Colors.Text,
                            weight = FontWeight.Medium,
                        )
                    }
                } else if (lowVolSkipped) {
                    Box(
                        Modifier
                            .height(16.dp)
                            .background(Colors.YellowBack, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp),
                        Alignment.Center,
                    ) { Txt("Vol < $50M", size = 10.5, color = Colors.Yellow, weight = FontWeight.SemiBold) }
                } else {
                    Box(
                        Modifier
                            .height(16.dp)
                            .background(Colors.Raised, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp),
                        Alignment.Center,
                    ) { Txt("SL ${formatPctShare(coin.slPct)}", size = 11, color = Colors.Muted) }
                    Txt(formatUsd(coin.posUsd), size = 12, color = Colors.Muted)
                }
                if (muted) IconView(Icon.BellOff, 13, Colors.Muted, 2, label = "Muted")
            }
        }
        Box(
            Modifier.padding(start = 8.dp).fillMaxHeight().width(MIDDLE).padding(end = 4.dp),
            Alignment.CenterStart,
        ) {
            if (coin.isActiveTrade) {
                AnimatedContent(
                    targetState = showsOrder,
                    transitionSpec = {
                        val dir = if (targetState) -1 else 1
                        (slideInVertically(tween(BRKT_VIEW_FADE, easing = BrktEase)) { dir * it / 2 } + fadeIn(tween(190))) togetherWith
                            (slideOutVertically(tween(BRKT_VIEW_FADE, easing = BrktEase)) { -dir * it / 2 } + fadeOut(tween(150))) using
                            SizeTransform(clip = false)
                    },
                    contentAlignment = Alignment.CenterStart,
                    label = "brktRowBar",
                ) { order ->
                    if (order) {
                        BrktOrderBar(coin, openDirection)
                    } else if (coin.prevHigh > 0 && coin.prevLow > 0) {
                        BrktRangeBar(coin)
                    }
                }
            } else if (coin.status != BrktStatus.LOADING && coin.prevHigh > 0 && coin.prevLow > 0) {
                BrktRangeBar(coin)
            }
        }
        Column(Modifier.padding(start = 4.dp).width(CURRENT), horizontalAlignment = Alignment.End) {
            if (coin.status != BrktStatus.LOADING && coin.price > 0) {
                if (coin.isActiveTrade) {
                    AnimatedContent(
                        targetState = showsOrder,
                        transitionSpec = {
                            val dir = if (targetState) -1 else 1
                            (slideInVertically(tween(BRKT_VIEW_FADE, easing = BrktEase)) { dir * it / 2 } + fadeIn(tween(190))) togetherWith
                                (slideOutVertically(tween(BRKT_VIEW_FADE, easing = BrktEase)) { -dir * it / 2 } + fadeOut(tween(150))) using
                                SizeTransform(clip = false)
                        },
                        contentAlignment = Alignment.CenterEnd,
                        label = "brktRowCurrent",
                    ) { order ->
                        Column(horizontalAlignment = Alignment.End) {
                            if (order) BrktEntryCurrent(coin, openDirection) else BrktRangeCurrent(coin)
                        }
                    }
                } else {
                    BrktInactiveCurrent(coin)
                }
            }
        }
    }
}

internal fun brktRangeBarColor(coin: BrktCoin, beyondHigh: Boolean, beyondLow: Boolean): Color {
    val breakUp = coin.status == BrktStatus.TRIGGERED && coin.side == Side.LONG && !coin.filtered
    val breakDown = coin.status == BrktStatus.TRIGGERED && coin.side == Side.SHORT && !coin.filtered
    return when {
        breakUp && beyondHigh -> Colors.Green
        breakDown && beyondLow -> Colors.Red
        coin.filtered -> Colors.Muted
        else -> Colors.Text
    }
}

private fun DrawScope.drawLevelDot(x: Float) {
    val dot = Offset(x.coerceIn(5.dp.toPx(), size.width - 5.dp.toPx()), center.y)
    drawCircle(Colors.Black, 5.dp.toPx(), dot)
    drawCircle(Colors.Muted, 3.dp.toPx(), dot)
}

private fun DrawScope.drawPriceBar(x: Float, color: Color) {
    val nowX = x.coerceIn(3.dp.toPx(), size.width - 3.dp.toPx())
    val haloW = 6.dp.toPx()
    val barW = 2.5.dp.toPx()
    drawRoundRect(Colors.Black, Offset(nowX - haloW / 2, 0f), Size(haloW, size.height), CornerRadius(2.dp.toPx()))
    drawRoundRect(color, Offset(nowX - barW / 2, 0f), Size(barW, size.height), CornerRadius(1.dp.toPx()))
}

/**
 * Horizontal 24h Low to High range bar.
 * Neutral uncolored gray dots mark L and H while the live price bar carries breakout color; L sits on the right of the low price.
 */
@Composable
fun BrktRangeBar(coin: BrktCoin) = Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp)) {
    val breakUp = coin.status == BrktStatus.TRIGGERED && coin.side == Side.LONG && !coin.filtered
    val breakDown = coin.status == BrktStatus.TRIGGERED && coin.side == Side.SHORT && !coin.filtered
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val loX = size.width * 0.14f
        val hiX = size.width * 0.86f
        val nowX = (loX + coin.rangePos * (hiX - loX)).coerceIn(3.dp.toPx(), size.width - 3.dp.toPx())
        val thick = 4.dp.toPx()
        val top = center.y - thick / 2
        drawRoundRect(Colors.Raised, Offset(0f, top), Size(size.width, thick), CornerRadius(thick / 2))
        drawRect(Colors.Selected, Offset(loX, top), Size(hiX - loX, thick))
        val beyondHigh = nowX > hiX
        val beyondLow = nowX < loX
        if (breakUp && beyondHigh) {
            drawRect(Colors.Green, Offset(hiX, top), Size(nowX - hiX, thick))
        } else if (breakDown && beyondLow) {
            drawRect(Colors.Red, Offset(nowX, top), Size(loX - nowX, thick))
        }
        drawLevelDot(loX)
        drawLevelDot(hiX)
        drawPriceBar(nowX, brktRangeBarColor(coin, beyondHigh, beyondLow))
    }
    LimitText(1f) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            val lowTxt = price(coin.prevLow, coin.decimals)
            val highTxt = price(coin.prevHigh, coin.decimals)
            val size = if (lowTxt.length + highTxt.length > 18) 11.sp else 12.sp
            val number = SpanStyle(Colors.Text, size, FontWeight.Medium)
            Txt(
                buildAnnotatedString {
                    withStyle(number) { append(lowTxt) }
                    append(" L")
                },
                size = 11,
                color = Colors.Muted,
            )
            Txt(
                buildAnnotatedString {
                    append("H ")
                    withStyle(number) { append(highTxt) }
                },
                size = 11,
                color = Colors.Muted,
            )
        }
    }
}

/** SL/TP progress bar shown once a Brkt trade is in progress, matching V5 OrderBar and Open direction. */
@Composable
fun BrktOrderBar(coin: BrktCoin, openDirection: OpenDirection = OpenDirection.ENTRY) =
    BrktOrderProgressBar(
        side = coin.side,
        entry = coin.entry,
        stopLoss = coin.stopLoss,
        takeProfit = coin.takeProfit,
        currentPrice = coin.price,
        profit = coin.profit,
        decimals = coin.decimals,
        openDirection = openDirection,
    )

/** Shared 176dp SL/TP progress bar reused identically by Coins trade rows and Bot open positions. */
@Composable
internal fun BrktOrderProgressBar(
    side: Side?,
    entry: Double,
    stopLoss: Double,
    takeProfit: Double,
    currentPrice: Double,
    profit: Double,
    decimals: Int,
    openDirection: OpenDirection = OpenDirection.ENTRY,
) = Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp)) {
    val shortPrice = openDirection == OpenDirection.PRICE && side == Side.SHORT
    val left = if (shortPrice) takeProfit else stopLoss
    val right = if (shortPrice) stopLoss else takeProfit
    val range = right - left
    fun place(value: Double): Float = if (range == 0.0) 0f else ((value - left) / range).toFloat().coerceIn(0f, 1f)
    val fill = profitColor(profit)
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val entryX = place(entry) * size.width
        val nowX = place(currentPrice) * size.width
        val thick = 4.dp.toPx()
        val top = center.y - thick / 2
        drawRoundRect(Colors.Selected, Offset(0f, top), Size(size.width, thick), CornerRadius(thick / 2))
        drawRect(fill, Offset(min(entryX, nowX), top), Size(max(entryX, nowX) - min(entryX, nowX), thick))
        drawLevelDot(entryX)
        drawPriceBar(nowX, fill)
    }
    LimitText(1f) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            val stop = price(stopLoss, decimals)
            val target = price(takeProfit, decimals)
            val size = if (stop.length + target.length > 18) 11.sp else 12.sp
            val number = SpanStyle(Colors.Text, size, FontWeight.Medium)
            val leftPrice = if (shortPrice) target else stop
            val leftTag = if (shortPrice) " TP" else " SL"
            val rightTag = if (shortPrice) "SL " else "TP "
            val rightPrice = if (shortPrice) stop else target
            Txt(
                buildAnnotatedString {
                    withStyle(number) { append(leftPrice) }
                    append(leftTag)
                },
                size = 11,
                color = Colors.Muted,
            )
            Txt(
                buildAnnotatedString {
                    append(rightTag)
                    withStyle(number) { append(rightPrice) }
                },
                size = 11,
                color = Colors.Muted,
            )
        }
    }
}

@Composable
private fun BrktPriceText(value: Double, decimals: Int, size: Int, color: Color, weight: FontWeight) = BasicText(
    price(value, decimals),
    style = textStyle(size, color, weight),
    maxLines = 1,
    autoSize = TextAutoSize.StepBased(8.sp, size.sp, 0.5.sp),
)

/** Active trade price and move percentage per Open direction, colored green on profit and red on loss. */
@Composable
private fun BrktEntryCurrent(coin: BrktCoin, openDirection: OpenDirection) {
    val color = profitColor(coin.profit)
    BrktPriceText(coin.price, coin.decimals, 15, color, FontWeight.SemiBold)
    Txt(percent(coin.moveFor(openDirection), 2), size = 12, color = color)
}

/** Price and distance from the closest 24h High/Low level (exact ties prioritize High). */
@Composable
private fun BrktRangeCurrent(coin: BrktCoin) {
    BrktPriceText(coin.price, coin.decimals, 15, Colors.Text, FontWeight.SemiBold)
    if (coin.prevHigh > 0 && coin.prevLow > 0) {
        val closest = coin.closestLevel
        Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
            BrktArrow(up = closest.up)
            Txt(percent(closest.distance, 1, plus = false), size = 12, color = Colors.Muted)
        }
    }
}

@Composable
private fun BrktInactiveCurrent(coin: BrktCoin) {
    if (coin.brkt3?.vol50Passed == false && !coin.isActiveTrade) {
        BrktPriceText(coin.price, coin.decimals, 15, Colors.Muted, FontWeight.SemiBold)
        LimitText(1f) { Txt("Inactive", size = 11.5, color = Colors.Muted) }
        return
    }
    if (coin.status == BrktStatus.TRIGGERED && coin.filtered) {
        BrktPriceText(coin.price, coin.decimals, 15, Colors.Text, FontWeight.SemiBold)
        Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
            IconView(Icon.Lock, 12, Colors.Muted, 2)
            LimitText(1f) { Txt("Filtered", size = 11.5, color = Colors.Muted) }
        }
        return
    }
    if (coin.status == BrktStatus.BLOCKED) {
        BrktPriceText(coin.price, coin.decimals, 15, Colors.Text, FontWeight.SemiBold)
        Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
            IconView(Icon.Lock, 12, Colors.Muted, 2)
            LimitText(1f) { Txt("Blocked", size = 12, color = Colors.Muted) }
        }
        return
    }
    BrktRangeCurrent(coin)
}

@Composable
private fun BrktArrow(up: Boolean) =
    Canvas(Modifier.size(8.dp, 7.dp).semantics { contentDescription = if (up) "Up" else "Down" }) {
        val base = if (up) size.height else 0f
        drawPath(
            Path().apply {
                moveTo(0f, base)
                lineTo(size.width, base)
                lineTo(center.x, size.height - base)
                close()
            },
            Colors.Muted,
        )
    }

@Composable
private fun BrktAddCoin(onAdd: () -> Unit, onScan: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Row(
            Modifier.fillMaxHeight().press(onClick = onAdd),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            IconView(Icon.Plus, 16, Colors.Muted, 2)
            Txt("Add coin", color = Colors.Muted, weight = FontWeight.Medium)
        }
        if (onScan != null) {
            Row(
                Modifier.fillMaxHeight().press("Daily scan", onClick = onScan),
                Arrangement.spacedBy(6.dp),
                Alignment.CenterVertically,
            ) {
                IconView(Icon.Scan, 15, Colors.Muted, 1.9)
                Txt("Daily scan", color = Colors.Muted, weight = FontWeight.Medium)
            }
        }
    }
}

private val OnRedBack = Color(0xFFD9A3AB)

@Composable
private fun BrktOfflineBox(checkedAt: Long) {
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .fillMaxWidth()
            .background(Colors.RedBack, RoundedCornerShape(10.dp))
            .padding(14.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        IconView(Icon.ServerOff, 24, Colors.Red, 1.9)
        Column(Modifier.weight(1f)) {
            Txt("Server offline", size = 15, weight = FontWeight.SemiBold)
            Txt("No alerts until it is back", size = 13, color = OnRedBack)
        }
        Txt("Last update\n${timeOf(checkedAt)}", size = 12, color = OnRedBack, align = TextAlign.End, maxLines = 2)
    }
}

fun brktWatchedCoins(coins: List<BrktCoin>, watched: List<String>): List<BrktCoin> =
    coins.filter { it.kind == Kind.WATCHED || it.symbol in watched }.sortedBy { watched.indexOf(it.symbol) }

private fun Modifier.gray(): Modifier {
    val paint = Paint().apply {
        colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
        alpha = 0.72f
    }
    return drawWithContent {
        val room = 8.dp.toPx()
        drawContext.canvas.saveLayer(Rect(0f, -room, size.width, size.height + room), paint)
        drawContent()
        drawContext.canvas.restore()
    }
}
