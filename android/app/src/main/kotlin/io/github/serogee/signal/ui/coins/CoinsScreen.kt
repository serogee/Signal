package io.github.serogee.signal.ui.coins

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.Read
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
        item { Heading("Today's list", old) }
        val row: @Composable (Coin) -> Unit = { CoinRow(it, data, it.symbol in muted, old, onTouch, onOpen) }
        group("Top volatility", data.coins.filter { it.kind == Kind.VOLATILE }, old, row)
        group("Top volume spike", data.coins.filter { it.kind == Kind.SPIKE }, old, row)
        item { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).fillMaxWidth().height(1.dp).background(Colors.Line)) }
        item { Heading("Watched coins", old) }
        // A coin can be in both lists, so the key has to differ from the one in today's list.
        items(watchedCoins(data.coins, watched), { "watched ${it.symbol}" }) { row(it) }
        // The server has to check a new coin, so there is nothing to add while it is offline.
        if (!offline) item { AddCoin(onAdd) }
    }
}

private fun LazyListScope.group(title: String, coins: List<Coin>, modifier: Modifier, row: @Composable (Coin) -> Unit) {
    if (coins.isEmpty()) return
    item(title) {
        Txt(title, modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 6.dp), 12, Colors.Muted)
    }
    items(coins, { it.symbol }) { row(it) }
}

@Composable
private fun Heading(text: String, modifier: Modifier) {
    Box(modifier.fillMaxWidth().height(32.dp).padding(horizontal = 16.dp), Alignment.CenterStart) {
        Txt(text, Modifier.semantics { heading() }, 15, weight = FontWeight.SemiBold)
    }
}

/** The numbers of the market filters, and which side they leave. */
@Composable
private fun MarketBar(live: Live) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
        Change("Alts 14d", live.alt14, Modifier.padding(end = 16.dp))
        Change("BTC 7d", live.btc7, Modifier.weight(1f))
        val sides = when {
            live.longsBlocked && live.shortsBlocked -> "No orders"
            live.longsBlocked -> "Shorts only"
            live.shortsBlocked -> "Longs only"
            else -> ""
        }
        Txt(sides, size = 12)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
}

@Composable
private fun Change(name: String, share: Double, modifier: Modifier) = Txt(
    buildAnnotatedString {
        append("$name ")
        withStyle(SpanStyle(if (share < 0) Colors.Red else Colors.Green)) { append(percent(share, plus = true)) }
    },
    modifier,
    12,
    Colors.Muted,
)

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
