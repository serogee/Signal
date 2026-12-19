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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.OpenDirection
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

/** Signed price move vs entry (positive above entry, negative below), rounded to 0.01%. */
val Coin.entryMove: Double
    get() = if (entry <= 0 || price <= 0) 0.0 else round((price / entry - 1) * 10_000) / 10_000

/** Open-trade move percentage according to [direction]: profit-signed for ENTRY, price-signed for PRICE. */
fun Coin.moveFor(direction: OpenDirection = OpenDirection.ENTRY): Double =
    if (direction == OpenDirection.PRICE) entryMove else profit

/** Where [value] sits on the open bar (0 = left edge, 1 = right edge). */
fun Coin.barPlace(value: Double, direction: OpenDirection = OpenDirection.ENTRY): Float {
    val shortPrice = direction == OpenDirection.PRICE && side == Side.SHORT
    val left = if (shortPrice) takeProfit else stopLoss
    val right = if (shortPrice) stopLoss else takeProfit
    val range = right - left
    return if (range == 0.0) 0f else ((value - left) / range).toFloat().coerceIn(0f, 1f)
}

fun Coin.barEntryPlace(direction: OpenDirection = OpenDirection.ENTRY): Float = barPlace(entry, direction)

/** Where the price dot sits on the open bar. A waiting order stays on its entry side until triggered. */
fun Coin.barPricePlace(direction: OpenDirection = OpenDirection.ENTRY): Float {
    val raw = barPlace(price, direction)
    if (status != CoinStatus.READY) return raw
    val entryPos = barEntryPlace(direction)
    return if (direction == OpenDirection.PRICE && side == Side.SHORT) max(raw, entryPos) else min(raw, entryPos)
}

/** Where the dot of the price is in default Track entry orientation. */
val Coin.pricePlace: Float
    get() = barPricePlace(OpenDirection.ENTRY)

val Coin.entryPlace get() = barEntryPlace(OpenDirection.ENTRY)

/** Green for a gain, red for a loss. */
fun profitColor(profit: Double) = if (profit > 0) Colors.Green else if (profit < 0) Colors.Red else Colors.Text

/** Color of the live price vertical bar on V5 OrderBar. */
internal fun orderPriceBarColor(coin: Coin): Color = when {
    coin.status == CoinStatus.IN_TRADE -> profitColor(coin.profit)
    coin.hasOrder -> Colors.Text
    else -> Colors.Faint
}

/** The way between stop loss and take profit, with a neutral dot at the entry and a colored bar at the price. */
@Composable
fun OrderBar(coin: Coin, openDirection: OpenDirection = OpenDirection.ENTRY) =
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp)) {
        val shortPrice = openDirection == OpenDirection.PRICE && coin.side == Side.SHORT
        val fill = when (coin.status) {
            CoinStatus.IN_TRADE -> profitColor(coin.profit)
            CoinStatus.READY -> Colors.Muted
            else -> null
        }
        val barColor = orderPriceBarColor(coin)
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val entry = coin.barEntryPlace(openDirection) * size.width
            val now = coin.barPricePlace(openDirection) * size.width
            val thick = 4.dp.toPx()
            val top = center.y - thick / 2
            drawRoundRect(Colors.Selected, Offset(0f, top), Size(size.width, thick), CornerRadius(thick / 2))
            if (fill != null) drawRect(fill, Offset(min(entry, now), top), Size(max(entry, now) - min(entry, now), thick))
            val entryDot = Offset(entry.coerceIn(5.dp.toPx(), size.width - 5.dp.toPx()), center.y)
            drawCircle(Colors.Black, 5.dp.toPx(), entryDot)
            drawCircle(Colors.Muted, 3.dp.toPx(), entryDot)
            val nowX = now.coerceIn(3.dp.toPx(), size.width - 3.dp.toPx())
            val haloW = 6.dp.toPx()
            val barW = 2.5.dp.toPx()
            drawRoundRect(Colors.Black, Offset(nowX - haloW / 2, 0f), Size(haloW, size.height), CornerRadius(2.dp.toPx()))
            drawRoundRect(barColor, Offset(nowX - barW / 2, 0f), Size(barW, size.height), CornerRadius(1.dp.toPx()))
        }
        // Bigger text would not leave room for both prices.
        LimitText(1f) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                val stop = price(coin.stopLoss, coin.decimals)
                val target = price(coin.takeProfit, coin.decimals)
                val size = if (stop.length + target.length > 18) 11.sp else 12.sp
                val number = SpanStyle(if (coin.hasOrder) Colors.Text else Colors.Muted, size, FontWeight.Medium)
                val leftPrice = if (shortPrice) target else stop
                val leftTag = if (shortPrice) " TP" else " SL"
                val rightTag = if (shortPrice) "SL " else "TP "
                val rightPrice = if (shortPrice) stop else target
                Txt(buildAnnotatedString {
                    withStyle(number) { append(leftPrice) }
                    append(leftTag)
                }, size = 11, color = Colors.Muted)
                Txt(buildAnnotatedString {
                    append(rightTag)
                    withStyle(number) { append(rightPrice) }
                }, size = 11, color = Colors.Muted)
            }
        }
    }
