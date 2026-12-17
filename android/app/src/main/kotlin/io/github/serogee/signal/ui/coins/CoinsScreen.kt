package io.github.serogee.signal.ui.coins

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Stopped
import io.github.serogee.signal.ui.LiveDot
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.TitleBar
import io.github.serogee.signal.ui.isOffline
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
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
    onTouch: (Coin?) -> Unit,
    onOpen: (Coin) -> Unit,
    onAdd: () -> Unit,
) = Column(Modifier.fillMaxSize()) {
    val data = live?.value
    TitleBar("Coins") { if (data != null) LiveDot(data.checkedAt, now) }
    if (data == null) {
        // Nothing to show for the moment that it takes to read the phone's copy.
        if (live != null) Message("No coins yet", "Start the server")
        return@Column
    }
    val offline = isOffline(data.checkedAt, now)
    val old = if (offline) Modifier.gray() else Modifier
    if (offline) OfflineBox(data.checkedAt) else MarketBar(data)
    LazyColumn(Modifier.fillMaxSize()) {
        if (!offline) item { ColumnNames() }
        val row: @Composable (Coin) -> Unit = { CoinRow(it, data, it.symbol in muted, old, onTouch, onOpen) }
        val groups = listOf(
            "Top volatility" to data.coins.filter { it.kind == Kind.VOLATILE },
            "Top volume spike" to data.coins.filter { it.kind == Kind.SPIKE },
            "Watched coins" to watchedCoins(data.coins, watched),
        ).filter { (title, coins) -> coins.isNotEmpty() || title == "Watched coins" }
        groups.forEachIndexed { i, (title, coins) ->
            item(title) { Heading(title, coins.size, if (i == 0) 2.dp else 12.dp, old) }
            // A coin can be in two groups.
            items(coins, { "$title ${it.symbol}" }) { row(it) }
        }
        // The server has to check a new coin, so there is nothing to add while it is offline.
        if (!offline) item { AddCoin(onAdd) }
    }
}

/** A line across the screen with the name of a group below it. [space] is kept free above the line. */
@Composable
private fun Heading(text: String, count: Int, space: Dp, modifier: Modifier) {
    Box(Modifier.padding(top = space).fillMaxWidth().height(1.dp).background(Colors.Tag))
    Row(
        modifier.fillMaxWidth().height(33.dp).padding(start = 16.dp, top = 6.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(text, Modifier.weight(1f).semantics { heading() }, 14, Colors.Muted, weight = FontWeight.SemiBold)
        Txt("$count", size = 12, color = Colors.Muted)
    }
}

/** The changes that the market filters look at, and which side they leave. A change is muted until it stops a side, and then has its color. */
@Composable
private fun MarketBar(live: Live) {
    // Bigger text would cut off the side, which matters most here.
    val density = LocalDensity.current
    val limited = Density(density.density, density.fontScale.coerceAtMost(1.08f))
    CompositionLocalProvider(LocalDensity provides limited) { MarketLine(live) }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
}

@Composable
private fun MarketLine(live: Live) =
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
        @Composable
        fun Change(name: String, days: String, share: Double, change: MarketChange, space: Dp) = Txt(
            buildAnnotatedString {
                append(name)
                withStyle(SpanStyle(live.stopped[change].color)) { append("$days ${percent(share, plus = true)}") }
            },
            Modifier.padding(end = space),
            12,
            Colors.Muted,
        )
        Change("Alts ", "14d", live.alt14, MarketChange.Alts14, 16.dp)
        Change("BTC ", "7d", live.btc7, MarketChange.Btc7, 8.dp)
        if (live.btc30 != null) Change("", "30d", live.btc30, MarketChange.Btc30, 0.dp)
        Spacer(Modifier.weight(1f))
        when {
            live.longsBlocked && live.shortsBlocked -> Txt("No orders", size = 12, color = Stopped.Both.color)
            live.longsBlocked -> Txt("Shorts only", size = 12, color = Stopped.Longs.color)
            live.shortsBlocked -> Txt("Longs only", size = 12, color = Stopped.Shorts.color)
        }
    }

/** The color of the side that is left, or yellow without one. Muted when nothing is stopped. */
val Stopped?.color
    get() = when (this) {
        Stopped.Longs -> Colors.Red
        Stopped.Shorts -> Colors.Green
        Stopped.Both -> Colors.Yellow
        null -> Colors.Muted
    }

@Composable
private fun ColumnNames() {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 2.dp), Arrangement.spacedBy(8.dp)) {
        Txt("Coin", Modifier.weight(1f), 12, Colors.Muted)
        Txt("Checks", Modifier.width(CHECKS), 12, Colors.Muted)
        Txt("Entry", Modifier.width(ENTRY), 12, Colors.Muted, align = TextAlign.End)
    }
}

private val CHECKS = 172.dp
private val ENTRY = 62.dp

@Composable
private fun CoinRow(
    coin: Coin,
    live: Live,
    muted: Boolean,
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
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Txt(symbolText(coin.symbol, 10), size = 15, weight = FontWeight.SemiBold)
            Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                if (coin.side != null) SideTag(coin.side)
                Txt(if (coin.side == null) "Loading" else price(coin.price, coin.decimals), size = 12, color = Colors.Muted)
                if (muted) IconView(Icon.BellOff, 13, Colors.Muted, 2, label = "Muted")
            }
        }
        Row(Modifier.width(CHECKS), Arrangement.spacedBy(4.dp)) {
            if (coin.mini != null) {
                for (check in coin.checks) CheckTile(check, coin.mini, if (check.name.usesBigger) live.bigger else live.current)
            }
        }
        Column(Modifier.width(ENTRY), horizontalAlignment = Alignment.End) { if (coin.side != null) Entry(coin) }
    }
}

@Composable
private fun Entry(coin: Coin) {
    val color = when (coin.status) {
        CoinStatus.READY -> Colors.Green
        CoinStatus.BLOCKED -> Colors.Muted
        else -> Colors.Text
    }
    Txt(price(coin.entry, coin.decimals), size = 15, color = color, weight = FontWeight.SemiBold)
    when (coin.status) {
        CoinStatus.BLOCKED -> Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
            IconView(Icon.Lock, 12, Colors.Muted, 2)
            Txt("Blocked", size = 12, color = Colors.Muted)
        }

        CoinStatus.IN_TRADE -> Txt("In trade", size = 12, weight = FontWeight.SemiBold)
        else -> Txt(distance(coin.price, coin), size = 12, color = Colors.Muted)
    }
}

@Composable
private fun AddCoin(onAdd: () -> Unit) {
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
