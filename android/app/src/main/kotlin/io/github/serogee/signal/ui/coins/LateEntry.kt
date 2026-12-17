package io.github.serogee.signal.ui.coins

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.Check
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

private const val MINUTE = 60_000L

/** Late entries earned up to this long after the signal, in a test on the trades of 2021 to 2026. */
private const val LATEST = 8 * 60 * MINUTE

/** From then on, the bigger MACD has to agree too. */
private const val NEEDS_MACD = 30 * MINUTE

/** Whether the panel offers a late entry. An older server does not say when a trade opened. */
val Coin.hasLateEntry get() = status == CoinStatus.IN_TRADE && openedAt != null && tick != null

/** Whether the open trade can still be entered at [price]. Its stop and target must not be reached yet. */
fun Coin.canEnterNow(price: Double, now: Long): Boolean {
    if (!hasLateEntry) return false
    val age = now - openedAt!!
    fun passed(name: Check.Name) = checks.any { it.name == name && it.passed }
    return age <= LATEST &&
        price > minOf(stopLoss, takeProfit) &&
        price < maxOf(stopLoss, takeProfit) &&
        passed(Check.Name.BIGGER_TREND) &&
        (age < NEEDS_MACD || passed(Check.Name.BIGGER_MACD))
}

// Division leaves tiny errors, such as 0.3 / 0.1 = 2.9999999999999996.
private const val TINY = 1e-9

/** The coin with the prices of an order at [price] now. They are rounded like those of the server. */
fun Coin.enteredAt(price: Double, settings: Settings): Coin {
    val step = tick ?: return this
    val direction = if (side == Side.LONG) 1 else -1
    val steps = round(price / step)
    val stop = steps * (1 - direction * settings.stopLoss / 100)
    return copy(
        entry = steps * step,
        // Toward the entry, so that the risk is never bigger than the one in Settings.
        stopLoss = (if (side == Side.LONG) ceil(stop - TINY) else floor(stop + TINY)) * step,
        takeProfit = round(steps * (1 + direction * settings.takeProfit / 100)) * step,
    )
}

/** The prices of the signal, or those of an order now. Enter now has a lock while it is not [open]. */
@Composable
fun LateEntrySwitch(entersNow: Boolean, open: Boolean, onChange: (Boolean) -> Unit) {
    Box(Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 16.dp)) {
        Box(Modifier.fillMaxSize().padding(top = 8.dp, bottom = 10.dp).background(Colors.SheetRaised, RoundedCornerShape(8.dp)))
        // The halves are higher than the box, so that they are easier to press.
        Row(Modifier.fillMaxSize()) {
            Half(!entersNow, "Signal", Modifier.weight(1f), { onChange(false) }) {
                Txt("Signal", size = 13, color = if (entersNow) Colors.Muted else Colors.Text, weight = FontWeight.Medium)
            }
            Half(entersNow, if (open) "Enter now" else "Enter now, locked", Modifier.weight(1f), { onChange(true) }.takeIf { open }) {
                Row(Modifier, Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
                    if (!open) IconView(Icon.Lock, 16, Colors.Muted, 1.8)
                    Txt("Enter now", size = 13, color = if (open) Colors.Green else Colors.Muted, weight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun Half(
    on: Boolean,
    label: String,
    modifier: Modifier,
    onPress: (() -> Unit)?,
    content: @Composable BoxScope.() -> Unit,
) {
    val back by animateColorAsState(if (on) Colors.Tag else Colors.Tag.copy(alpha = 0f), label = "half")
    Box(
        modifier
            .fillMaxHeight()
            .semantics { selected = on }
            .press(label, enabled = onPress != null) { onPress?.invoke() }
            .padding(start = 2.5.dp, top = 10.5.dp, end = 2.5.dp, bottom = 12.5.dp)
            .background(back, RoundedCornerShape(6.dp)),
        Alignment.Center,
        content = content,
    )
}
