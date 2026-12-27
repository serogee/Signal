package io.github.serogee.signal.ui.coins

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.ui.LimitText
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.SideTag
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
import kotlin.math.abs

/**
 * The coins with their checks. [live] is null until something was read. [onTouch] gets the coin under a finger before
 * it counts as a press, so that its chart can start to load, and null when the finger moves on.
 */
@Composable
fun CoinsScreen(
    live: Read<Live>?,
    now: Long,
    watched: List<String>,
    muted: Set<String>,
    view: RowView,
    onView: () -> Unit,
    onTouch: (Coin?) -> Unit,
    onOpen: (Coin) -> Unit,
    onAdd: () -> Unit,
    onScan: (() -> Unit)? = null,
    openDirection: OpenDirection = OpenDirection.ENTRY,
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
) = Column(Modifier.fillMaxSize()) {
    val data = live?.value
    HomeBar(data, now, view, onView, strategyActive = strategyActive, onSwitchStrategy = onSwitchStrategy)
    if (data == null) {
        // Nothing to show for the moment that it takes to read the phone's copy.
        if (live != null) Message("No coins yet", "Start the server")
        return@Column
    }
    val offline = isOffline(data.checkedAt, now)
    val old = if (offline) Modifier.gray() else Modifier
    if (offline) OfflineBox(data.checkedAt) else MarketBar(data)
    LazyColumn(Modifier.fillMaxSize()) {
        val row: @Composable (Coin) -> Unit = { CoinRow(it, data, it.symbol in muted, view, openDirection, old, onTouch, onOpen) }
        val groups = listOf(
            "Top volatility" to data.coins.filter { it.kind == Kind.VOLATILE },
            "Top volume spike" to data.coins.filter { it.kind == Kind.SPIKE },
            "Watched coins" to watchedCoins(data.coins, watched),
        ).filter { (title, coins) -> coins.isNotEmpty() || title == "Watched coins" }
        groups.forEachIndexed { i, (title, coins) ->
            item(title) {
                Heading(title, coins.size, if (i == 0) 16.dp else 18.dp, old)
                if (coins.isNotEmpty()) ColumnNames(view)
            }
            // A coin can be in two groups.
            items(coins, { "$title ${it.symbol}" }) { row(it) }
        }
        item {
            if (groups.last().second.isNotEmpty()) {
                Box(Modifier.padding(16.dp, 8.dp, 16.dp, 4.dp).fillMaxWidth().height(1.dp).background(Colors.Tag))
            }
        }
        // The server has to check a new coin, so there is nothing to add while it is offline.
        if (!offline) item { AddCoin(onAdd, onScan) }
    }
}

/** The name of a group on a line, with the number of its coins. [space] is kept free above it. */
@Composable
private fun Heading(text: String, count: Int, space: Dp, modifier: Modifier) = Row(
    modifier.fillMaxWidth().padding(start = 16.dp, top = space, end = 16.dp, bottom = 7.dp),
    Arrangement.spacedBy(10.dp),
    Alignment.CenterVertically,
) {
    Txt(text, Modifier.semantics { heading() }, 14, Colors.Muted, weight = FontWeight.SemiBold)
    Box(Modifier.weight(1f).height(1.dp).background(Colors.Tag))
    Txt("$count", size = 12, color = Colors.Muted)
}

/** Whether a row has the bar of its order instead of its checks. */
private fun Coin.showsOrder(view: RowView) = side != null && (view == RowView.Open || view == RowView.Mixed && hasOrder)

@Composable
private fun ColumnNames(view: RowView) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
    Txt("Entry", Modifier.weight(1f), 11, Colors.Muted)
    // Mixed names both, so that the press shows here even when no coin has an order.
    Crossfade(view, Modifier.padding(start = 8.dp).width(MIDDLE), tween(FADE), "name") {
        Txt(if (it == RowView.Mixed) "Checks / Open" else it.name, size = 11, color = Colors.Muted)
    }
    Txt("Current", Modifier.padding(start = 4.dp).width(CURRENT), 11, Colors.Muted, align = TextAlign.End)
}

/** 4 checks of 40 dp, and room for the last time frame tag, which sticks out. */
private val MIDDLE = 176.dp
private val CURRENT = 62.dp

@Composable
private fun CoinRow(
    coin: Coin,
    live: Live,
    muted: Boolean,
    view: RowView,
    openDirection: OpenDirection,
    modifier: Modifier,
    onTouch: (Coin?) -> Unit,
    onOpen: (Coin) -> Unit,
) {
    val current by rememberUpdatedState(coin)
    Row(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onTouch(current)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        // The list took the finger to scroll.
                        if (event.changes.any { it.pressed && it.isConsumed }) onTouch(null)
                    } while (event.changes.any { it.pressed })
                    // A press has opened the coin by now.
                    onTouch(null)
                }
            }
            .press { onOpen(current) }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            val ready = coin.side?.color.takeIf { coin.status == CoinStatus.READY }
            Txt(symbolText(coin.symbol, 10), size = 15, color = ready ?: Colors.Text, weight = FontWeight.SemiBold)
            Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                if (coin.side == null) {
                    Txt("Loading", size = 12, color = Colors.Muted)
                } else {
                    SideTag(coin.side, active = coin.hasOrder)
                    val color = ready ?: if (coin.status == CoinStatus.BLOCKED) Colors.Muted else Colors.Text
                    Price(coin.entry, coin, 13, color, FontWeight.Medium, Modifier.weight(1f, fill = false))
                }
                if (muted) IconView(Icon.BellOff, 13, Colors.Muted, 2, label = "Muted")
            }
        }
        Crossfade(coin.showsOrder(view), Modifier.padding(start = 8.dp).width(MIDDLE), tween(FADE), "middle") { order ->
            // As large as the column, because a fade cuts off what sticks out.
            Box(Modifier.fillMaxHeight().width(MIDDLE).padding(end = 4.dp), Alignment.CenterStart) {
                if (order) OrderBar(coin, openDirection) else Checks(coin, live)
            }
        }
        Column(Modifier.padding(start = 4.dp).width(CURRENT), horizontalAlignment = Alignment.End) {
            if (coin.side != null) Current(coin, openDirection)
        }
    }
}

/** A long price gets smaller, because a price without its last digits is wrong. */
@Composable
private fun Price(value: Double, coin: Coin, size: Int, color: Color, weight: FontWeight, modifier: Modifier = Modifier) =
    BasicText(
        price(value, coin.decimals),
        modifier,
        textStyle(size, color, weight),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(8.sp, size.sp, 0.5.sp),
    )

@Composable
private fun Checks(coin: Coin, live: Live) {
    val mini = coin.mini ?: return
    // Green means that the order can be placed, so a blocked coin does not get it.
    val ready = coin.status != CoinStatus.BLOCKED && coin.checks.all { it.passed }
    Row(Modifier, Arrangement.spacedBy(4.dp)) {
        for (check in coin.checks) CheckTile(check, mini, if (check.name.usesBigger) live.bigger else live.current, ready)
    }
}

/** The price now, and below it the open-trade move or the way to the entry. */
@Composable
private fun Current(coin: Coin, openDirection: OpenDirection) {
    val inTrade = coin.status == CoinStatus.IN_TRADE
    val color = if (inTrade) profitColor(coin.profit) else Colors.Text
    Price(coin.price, coin, 15, color, FontWeight.SemiBold)
    if (inTrade) {
        Txt(percent(coin.moveFor(openDirection), 2), size = 12, color = color)
        return
    }
    Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
        if (coin.status == CoinStatus.BLOCKED) {
            IconView(Icon.Lock, 12, Colors.Muted, 2)
            // Bigger text would cut off the word.
            LimitText(1f) { Txt("Blocked", size = 12, color = Colors.Muted) }
        } else {
            Arrow(up = coin.entry > coin.price)
            Txt(percent(coin.toEntry, 2, plus = false), size = 12, color = Colors.Muted)
        }
    }
}

/** The way that the price has to move to the entry. */
@Composable
private fun Arrow(up: Boolean) = Canvas(Modifier.size(8.dp, 7.dp).semantics { contentDescription = if (up) "Up" else "Down" }) {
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
private fun AddCoin(onAdd: () -> Unit, onScan: (() -> Unit)? = null) {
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
private fun OfflineBox(checkedAt: Long) {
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

/** How far the price has to move to the entry, or how far it moved since then in an open trade, such as 0.55%. */
fun distance(price: Double, coin: Coin): String {
    val move = if (coin.status == CoinStatus.IN_TRADE) price / coin.entry else coin.entry / price
    return percent(abs(move - 1), 2, plus = false)
}

/** Old numbers lose their color, so that they cannot pass for live ones. */
private fun Modifier.gray(): Modifier {
    val paint = Paint().apply {
        colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
        alpha = 0.72f
    }
    return drawWithContent {
        // The time frame tags stick out of their row.
        val room = 8.dp.toPx()
        drawContext.canvas.saveLayer(Rect(0f, -room, size.width, size.height + room), paint)
        drawContent()
        drawContext.canvas.restore()
    }
}
