package io.github.serogee.signal.ui.coins

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.LimitText
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Txt
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** Whether the price is on the losing side of the entry, where it has to come from. */
private val Coin.isBeforeEntry get() = if (side == Side.SHORT) price > entry else price < entry

/**
 * How far the price still has to move to the entry. An order that the price has reached waits at 0% for the next check
 * of the server.
 */
val Coin.toEntry: Double
    get() = if (status == CoinStatus.READY && !isBeforeEntry) 0.0 else abs(entry / price - 1)

/** The profit of an open trade, such as 0.018 for 1.8%, without costs. Rounded as it is shown, so that 0 has no color. */
val Coin.profit: Double
    get() = round((price / entry - 1) * (if (side == Side.SHORT) -1 else 1) * 10_000) / 10_000

/** Where [value] is between the stop loss, 0, and the take profit, 1. It works for both sides. */
private fun Coin.place(value: Double): Float {
    val range = takeProfit - stopLoss
    return if (range == 0.0) 0f else ((value - stopLoss) / range).toFloat().coerceIn(0f, 1f)
}

/** Where the dot of the price is. It waits at the entry until the server has seen that the order was triggered. */
val Coin.pricePlace: Float
    get() = place(price).let { if (status == CoinStatus.READY) min(it, entryPlace) else it }

val Coin.entryPlace get() = place(entry)

/** Green for a gain, red for a loss. */
fun profitColor(profit: Double) = if (profit > 0) Colors.Green else if (profit < 0) Colors.Red else Colors.Text

/** The way from the stop loss to the take profit, with a mark at the entry and a dot at the price. */
@Composable
fun OrderBar(coin: Coin) = Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp)) {
    val fill = when (coin.status) {
        CoinStatus.IN_TRADE -> profitColor(coin.profit)
        CoinStatus.READY -> Colors.Muted
        else -> null
    }
    val entryColor = when {
        coin.status == CoinStatus.IN_TRADE -> fill ?: Colors.Text
        coin.hasOrder -> Colors.Text
        else -> Colors.Muted
    }
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val entry = coin.entryPlace * size.width
        val now = coin.pricePlace * size.width
        val thick = 4.dp.toPx()
        val top = center.y - thick / 2
        drawRoundRect(Colors.Selected, Offset(0f, top), Size(size.width, thick), CornerRadius(thick / 2))
        if (fill != null) drawRect(fill, Offset(min(entry, now), top), Size(max(entry, now) - min(entry, now), thick))
        val mark = 2.dp.toPx()
        drawRect(entryColor, Offset(entry - mark / 2, 0f), Size(mark, size.height))
        val dot = Offset(now.coerceIn(3.dp.toPx(), size.width - 3.dp.toPx()), center.y)
        drawCircle(Colors.Black, 5.dp.toPx(), dot)
        drawCircle(if (coin.hasOrder) Colors.Text else Colors.Faint, 3.dp.toPx(), dot)
    }
    // Bigger text would not leave room for both prices.
    LimitText(1f) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            val stop = price(coin.stopLoss, coin.decimals)
            val target = price(coin.takeProfit, coin.decimals)
            val size = if (stop.length + target.length > 18) 11.sp else 12.sp
            val number = SpanStyle(if (coin.hasOrder) Colors.Text else Colors.Muted, size, FontWeight.Medium)
            Txt(buildAnnotatedString {
                withStyle(number) { append(stop) }
                append(" SL")
            }, size = 11, color = Colors.Muted)
            Txt(buildAnnotatedString {
                append("TP ")
                withStyle(number) { append(target) }
            }, size = 11, color = Colors.Muted)
        }
    }
}
