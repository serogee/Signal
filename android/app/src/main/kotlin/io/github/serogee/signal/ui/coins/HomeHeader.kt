package io.github.serogee.signal.ui.coins

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.serogee.signal.R
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.Stopped
import io.github.serogee.signal.ui.LimitText
import io.github.serogee.signal.ui.LiveDot
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt

/** What the middle of each row shows. Mixed has the checks of a coin until it has an order. */
enum class RowView {
    Checks,
    Open,
    Mixed;

    val next get() = entries[(ordinal + 1) % entries.size]
}

/** How long it takes to fade from the checks to the bar. */
const val FADE = 220

/** The logo, the time of the last check, and the button that goes to the next view. */
@Composable
fun HomeBar(live: Live?, now: Long, view: RowView, onView: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(52.dp).padding(start = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Image(painterResource(R.drawable.ic_logo), null, Modifier.size(26.dp, 18.dp))
    Txt("Signal", Modifier.weight(1f).padding(start = 8.dp).semantics { heading() }, 18, weight = FontWeight.SemiBold)
    if (live != null) {
        LiveDot(live.checkedAt, now)
        ViewButton(view, onView)
    }
}

@Composable
private fun ViewButton(view: RowView, onView: () -> Unit) {
    // Wide enough for the longest name, so that nothing moves when the name changes.
    val name = with(LocalDensity.current) { 40.sp.toDp() }
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    // At once on the way in, so that a quick press shows too, and softly on the way out.
    val press by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) snap() else tween(FADE), label = "press")
    val color = lerp(Colors.Muted, Colors.Text, press)
    Box(
        Modifier.height(52.dp).press("Show ${view.next.name}", touches = touches, onClick = onView).padding(start = 12.dp, end = 16.dp),
        Alignment.Center,
    ) {
        Row(
            Modifier
                .scale(1 - 0.05f * press)
                .height(28.dp)
                .background(lerp(Colors.Raised, Colors.Tag, press), RoundedCornerShape(8.dp))
                .padding(horizontal = 9.dp),
            Arrangement.spacedBy(5.dp),
            Alignment.CenterVertically,
        ) {
            Crossfade(view, Modifier.width(name), tween(FADE), "view") {
                Txt(it.name, Modifier.fillMaxWidth(), 12, color, align = TextAlign.Center)
            }
            IconView(Icon.Swap, 13, color, 2.2)
        }
    }
}

/** The changes that the market filters look at, and which orders they leave. Only a change that stops a side has a color. */
@Composable
fun MarketBar(live: Live) {
    // Bigger text would cut off the orders, which matter most here.
    LimitText(1.08f) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            @Composable
            fun Change(name: String, share: Double?, change: MarketChange) = Column(Modifier.weight(1f)) {
                if (share != null) Number(name, percent(share), live.stopped[change].color)
            }
            Change("Alts 14d", live.alt14, MarketChange.Alts14)
            Change("BTC 7d", live.btc7, MarketChange.Btc7)
            // Unknown until the server is updated.
            Change("BTC 30d", live.btc30, MarketChange.Btc30)
            Column(Modifier.width(108.dp), horizontalAlignment = Alignment.End) {
                val (orders, color) = when {
                    live.longsBlocked && live.shortsBlocked -> "Avoid" to Stopped.Both.color
                    live.longsBlocked -> "Shorts only" to Stopped.Longs.color
                    live.shortsBlocked -> "Longs only" to Stopped.Shorts.color
                    else -> "Longs / Shorts" to Colors.Text
                }
                Number("Orders", orders, color, Colors.Text)
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
}

@Composable
private fun Number(name: String, value: String, color: Color, nameColor: Color = Colors.Muted) {
    Txt(name, size = 11, color = nameColor)
    Txt(value, size = 14, color = color, weight = FontWeight.SemiBold)
}

/** The color of the side that is left, or yellow without one. Muted when nothing is stopped. */
val Stopped?.color
    get() = when (this) {
        Stopped.Longs -> Colors.Red
        Stopped.Shorts -> Colors.Green
        Stopped.Both -> Colors.Yellow
        null -> Colors.Muted
    }
