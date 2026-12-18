package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import io.github.serogee.signal.data.BrktLive
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.Stopped
import io.github.serogee.signal.data.Strategy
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val MIDDLE = 176.dp
private val CURRENT = 62.dp
private const val HOUR_MS = 3_600_000L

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
    otherActivity: Color? = null,
    onSwitchStrategy: (() -> Unit)? = null,
) = Column(Modifier.fillMaxSize()) {
    val data = live?.value
    BrktHomeBar(data, now, otherActivity, onSwitchStrategy)
    if (data == null) {
        if (live != null) Message("No Brkt coins yet", "Start the server")
        return@Column
    }
    val offline = isOffline(data.checkedAt, now)
    val old = if (offline) Modifier.gray() else Modifier
    if (offline) BrktOfflineBox(data.checkedAt) else BrktMarketBar(data, now)
    LazyColumn(Modifier.fillMaxSize()) {
        val row: @Composable (BrktCoin) -> Unit = { BrktCoinRow(it, it.symbol in muted, old, onTouch, onOpen) }
        val groups = listOf(
            "Top volatility" to data.coins.filter { it.kind == Kind.VOLATILE },
            "Top volume spike" to data.coins.filter { it.kind == Kind.SPIKE },
            "Watched coins" to brktWatchedCoins(data.coins, watched),
        ).filter { (title, coins) -> coins.isNotEmpty() || title == "Watched coins" }
        groups.forEachIndexed { i, (title, coins) ->
            item(title) {
                BrktHeading(title, coins.size, if (i == 0) 16.dp else 18.dp, old)
                if (coins.isNotEmpty()) BrktColumnNames()
            }
            items(coins, { "$title ${it.symbol}" }) { row(it) }
        }
        item {
            if (groups.last().second.isNotEmpty()) {
                Box(Modifier.padding(16.dp, 8.dp, 16.dp, 4.dp).fillMaxWidth().height(1.dp).background(Colors.Tag))
            }
        }
        if (!offline) item { BrktAddCoin(onAdd) }
    }
}

@Composable
private fun BrktHomeBar(
    live: BrktLive?,
    now: Long,
    otherActivity: Color?,
    onSwitchStrategy: (() -> Unit)?,
) = Row(
    Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.weight(1f), Alignment.CenterStart) {
        StrategyBrand(Strategy.BRKT, otherActivity = otherActivity, onSwitch = onSwitchStrategy)
    }
    if (live != null) {
        Row(Modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            LiveDot(live.checkedAt, now)
            val openText = if (live.maxOpen > 0) "${live.openCount} / ${live.maxOpen} open" else "${live.openCount} open"
            Box(
                Modifier
                    .height(28.dp)
                    .background(Colors.Raised, RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp),
                Alignment.Center,
            ) { Txt(openText, size = 12, color = Colors.Text, weight = FontWeight.Medium) }
        }
    }
}

@Composable
private fun BrktMarketBar(live: BrktLive, now: Long) {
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
                Metric("1h close", timeOf(nextHourCloseTime(now)), Colors.Muted, modifier = Modifier.weight(1f))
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
private fun BrktColumnNames() = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
    Txt("Stop / Tier", Modifier.weight(1f), 11, Colors.Muted)
    Txt("24h Low to High / Open", Modifier.padding(start = 8.dp).width(MIDDLE), 11, Colors.Muted)
    Txt("Current", Modifier.padding(start = 4.dp).width(CURRENT), 11, Colors.Muted, align = TextAlign.End)
}

@Composable
private fun BrktCoinRow(
    coin: BrktCoin,
    muted: Boolean,
    modifier: Modifier,
    onTouch: (BrktCoin?) -> Unit,
    onOpen: (BrktCoin) -> Unit,
) {
    val current by rememberUpdatedState(coin)
    val isTriggered = coin.status == BrktStatus.TRIGGERED
    val isInTrade = coin.status == BrktStatus.IN_TRADE
    val triggeredColor = coin.side?.color.takeIf { isTriggered && !coin.filtered }
    val symColor = when {
        triggeredColor != null -> triggeredColor
        coin.filtered -> Colors.Muted
        else -> Colors.Text
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(66.dp)
            .graphicsLayer { alpha = if (coin.filtered) 0.62f else 1f }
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
            if (isInTrade && coin.isActiveTrade) {
                BrktOrderBar(coin)
            } else if (coin.status != BrktStatus.LOADING && coin.prevHigh > 0 && coin.prevLow > 0) {
                BrktRangeBar(coin)
            }
        }
        Column(Modifier.padding(start = 4.dp).width(CURRENT), horizontalAlignment = Alignment.End) {
            if (coin.status != BrktStatus.LOADING && coin.price > 0) BrktCurrent(coin)
        }
    }
}

/**
 * Horizontal 24h Low to High range bar.
 * Neutral uncolored gray L and H ticks when no trade is armed or when filtered; L sits on the right of the low price.
 */
@Composable
fun BrktRangeBar(coin: BrktCoin) = Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp)) {
    val breakUp = coin.status == BrktStatus.TRIGGERED && coin.side == Side.LONG && !coin.filtered
    val breakDown = coin.status == BrktStatus.TRIGGERED && coin.side == Side.SHORT && !coin.filtered
    val loTickColor = if (breakDown) Colors.Red else Colors.Muted
    val hiTickColor = if (breakUp) Colors.Green else Colors.Muted
    val dotColor = when {
        coin.filtered -> Colors.Muted
        breakUp -> Colors.Green
        breakDown -> Colors.Red
        else -> Colors.Text
    }
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val loX = size.width * 0.14f
        val hiX = size.width * 0.86f
        val dotX = (loX + coin.rangePos * (hiX - loX)).coerceIn(3.dp.toPx(), size.width - 3.dp.toPx())
        val thick = 4.dp.toPx()
        val top = center.y - thick / 2
        drawRoundRect(Colors.Raised, Offset(0f, top), Size(size.width, thick), CornerRadius(thick / 2))
        drawRect(Colors.Selected, Offset(loX, top), Size(hiX - loX, thick))
        if (breakUp && dotX > hiX) {
            drawRect(Colors.Green, Offset(hiX, top), Size(dotX - hiX, thick))
        } else if (breakDown && dotX < loX) {
            drawRect(Colors.Red, Offset(dotX, top), Size(loX - dotX, thick))
        }
        val tickW = 2.dp.toPx()
        val tickH = 10.dp.toPx()
        val tickTop = center.y - tickH / 2
        drawRect(loTickColor, Offset(loX - tickW / 2, tickTop), Size(tickW, tickH))
        drawRect(hiTickColor, Offset(hiX - tickW / 2, tickTop), Size(tickW, tickH))
        val dot = Offset(dotX, center.y)
        drawCircle(Colors.Black, 5.dp.toPx(), dot)
        drawCircle(dotColor, 3.dp.toPx(), dot)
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

/** SL to TP progress bar shown once a Brkt trade is in progress, matching V5 OrderBar. */
@Composable
fun BrktOrderBar(coin: BrktCoin) = Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp)) {
    val range = coin.takeProfit - coin.stopLoss
    fun place(value: Double): Float = if (range == 0.0) 0f else ((value - coin.stopLoss) / range).toFloat().coerceIn(0f, 1f)
    val fill = profitColor(coin.profit)
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val entry = place(coin.entry) * size.width
        val now = place(coin.price) * size.width
        val thick = 4.dp.toPx()
        val top = center.y - thick / 2
        drawRoundRect(Colors.Selected, Offset(0f, top), Size(size.width, thick), CornerRadius(thick / 2))
        drawRect(fill, Offset(min(entry, now), top), Size(max(entry, now) - min(entry, now), thick))
        val mark = 2.dp.toPx()
        drawRect(Colors.Text, Offset(entry - mark / 2, 0f), Size(mark, size.height))
        val dot = Offset(now.coerceIn(3.dp.toPx(), size.width - 3.dp.toPx()), center.y)
        drawCircle(Colors.Black, 5.dp.toPx(), dot)
        drawCircle(fill, 3.dp.toPx(), dot)
    }
    LimitText(1f) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            val stop = price(coin.stopLoss, coin.decimals)
            val target = price(coin.takeProfit, coin.decimals)
            val size = if (stop.length + target.length > 18) 11.sp else 12.sp
            val number = SpanStyle(Colors.Text, size, FontWeight.Medium)
            Txt(
                buildAnnotatedString {
                    withStyle(number) { append(stop) }
                    append(" SL")
                },
                size = 11,
                color = Colors.Muted,
            )
            Txt(
                buildAnnotatedString {
                    append("TP ")
                    withStyle(number) { append(target) }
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

@Composable
private fun BrktCurrent(coin: BrktCoin) {
    val inTrade = coin.status == BrktStatus.IN_TRADE
    val triggered = coin.status == BrktStatus.TRIGGERED
    val topColor = if (inTrade) profitColor(coin.profit) else Colors.Text
    BrktPriceText(coin.price, coin.decimals, 15, topColor, FontWeight.SemiBold)
    if (inTrade) {
        Txt(percent(coin.profit, 2), size = 12, color = topColor)
        return
    }
    if (triggered && coin.filtered) {
        Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
            IconView(Icon.Lock, 12, Colors.Muted, 2)
            LimitText(1f) { Txt("Filtered", size = 11.5, color = Colors.Muted) }
        }
        return
    }
    if (triggered && coin.side != null) {
        LimitText(1f) { Txt(formatUsd(coin.posUsd), size = 12, color = coin.side.color, weight = FontWeight.SemiBold) }
        return
    }
    if (coin.status == BrktStatus.BLOCKED) {
        Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
            IconView(Icon.Lock, 12, Colors.Muted, 2)
            LimitText(1f) { Txt("Blocked", size = 12, color = Colors.Muted) }
        }
        return
    }
    val toHigh = if (coin.price > 0) abs(coin.prevHigh / coin.price - 1) else 0.0
    val toLow = if (coin.price > 0) abs(coin.prevLow / coin.price - 1) else 0.0
    val closerHigh = toHigh <= toLow
    val dist = if (closerHigh) toHigh else toLow
    Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
        BrktArrow(up = closerHigh)
        Txt(percent(dist, 1, plus = false), size = 12, color = Colors.Muted)
    }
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
private fun BrktAddCoin(onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).press(onClick = onAdd).padding(horizontal = 16.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        IconView(Icon.Plus, 16, Colors.Muted, 2)
        Txt("Add coin", color = Colors.Muted, weight = FontWeight.Medium)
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
