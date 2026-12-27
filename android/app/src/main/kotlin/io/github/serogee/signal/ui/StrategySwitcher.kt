package io.github.serogee.signal.ui

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Uptime timestamp (ms) of the last user-triggered strategy flip, or 0 in static previews/tests. */
val LocalStrategyFlip = compositionLocalOf { 0L }

private const val FLIP_MS = 250
private const val RECENT_FLIP_WINDOW_MS = 250L
private val SlotEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val IconEase = CubicBezierEasing(0.34f, 1.4f, 0.64f, 1f)
private val PillBorder = Color(0xFF262B35)
private val InactiveLabel = lerp(Colors.Faint, Colors.Muted, 0.35f)

/**
 * Tappable top-left 1-tap strategy toggle showing [V logo] V5/Brkt with a vertical slot-flip animation on tap.
 * Greys out the strategy label when [active] is false.
 */
@Composable
fun StrategyBrand(
    strategy: Strategy,
    active: Boolean = true,
    onSwitch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) snap() else tween(180), label = "press")
    Row(
        modifier
            .height(44.dp)
            .then(
                if (onSwitch != null) {
                    Modifier.press("Switch strategy, ${strategy.label}", touches = touches, onClick = onSwitch)
                } else {
                    Modifier
                },
            )
            .padding(end = 8.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.ic_logo), null, Modifier.size(26.dp, 18.dp))
        Row(
            Modifier
                .scale(1f - 0.05f * press)
                .background(Colors.Raised.copy(alpha = press), RoundedCornerShape(8.dp))
                .padding(start = 2.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            Arrangement.spacedBy(5.dp),
            Alignment.CenterVertically,
        ) {
            FlipStrategyContent(
                strategy = strategy,
                active = active,
                showIcon = onSwitch != null,
                isPill = false,
            )
        }
    }
}

/** Tappable 1-tap vertical slot-flip strategy pill next to the tab title on Scan, Results, and Alerts. */
@Composable
fun StrategyTitleBar(
    title: String,
    strategy: Strategy?,
    active: Boolean = true,
    onSwitch: (() -> Unit)? = null,
    leadingDot: Color? = null,
    end: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).lineBelow().padding(horizontal = 16.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        if (strategy != null && onSwitch != null) {
            val touches = remember { MutableInteractionSource() }
            val pressed by touches.collectIsPressedAsState()
            val press by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) snap() else tween(180), label = "press")
            Row(
                Modifier
                    .height(44.dp)
                    .press("Switch strategy, ${strategy.label}", touches = touches, onClick = onSwitch)
                    .padding(end = 8.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterVertically,
            ) {
                if (leadingDot != null) {
                    Box(Modifier.size(8.dp).background(leadingDot, CircleShape))
                }
                Txt(title, Modifier.semantics { heading() }, 18, weight = FontWeight.SemiBold)
                Row(
                    Modifier
                        .scale(1f - 0.05f * press)
                        .height(26.dp)
                        .background(lerp(Colors.Raised, PillBorder, press), RoundedCornerShape(7.dp))
                        .border(1.dp, PillBorder, RoundedCornerShape(7.dp))
                        .padding(start = 8.dp, end = 6.dp),
                    Arrangement.spacedBy(4.dp),
                    Alignment.CenterVertically,
                ) {
                    FlipStrategyContent(
                        strategy = strategy,
                        active = active,
                        showIcon = true,
                        isPill = true,
                    )
                }
            }
        } else {
            Txt(title, Modifier.semantics { heading() }, 18, weight = FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.CenterVertically) { end() }
    }
}

/**
 * Shared vertical slot-flip animation for both Coins ([isPill] = false) and Scan/Results/Alerts ([isPill] = true).
 * Animates smoothly both when staying mounted (Scan) and when freshly mounted after a toggle tap (Coins/Results/Alerts).
 */
@Composable
private fun FlipStrategyContent(
    strategy: Strategy,
    active: Boolean,
    showIcon: Boolean,
    isPill: Boolean,
) {
    val flipAt = LocalStrategyFlip.current
    val recentlyFlipped = flipAt > 0L && (SystemClock.uptimeMillis() - flipAt) in 0L..RECENT_FLIP_WINDOW_MS
    var previous by remember { mutableStateOf(strategy) }
    var outgoing by remember { mutableStateOf(if (recentlyFlipped) strategy.other else strategy) }
    val slot = remember { Animatable(if (recentlyFlipped) 0f else 1f) }
    val iconSpin = remember { Animatable(if (recentlyFlipped) 0f else 1f) }

    LaunchedEffect(strategy, flipAt) {
        val changedInPlace = strategy != previous
        val freshFlip = flipAt > 0L && (SystemClock.uptimeMillis() - flipAt) in 0L..RECENT_FLIP_WINDOW_MS
        if (changedInPlace || freshFlip) {
            outgoing = if (changedInPlace) previous else strategy.other
            previous = strategy
            slot.snapTo(0f)
            iconSpin.snapTo(0f)
            coroutineScope {
                launch { slot.animateTo(1f, tween(FLIP_MS, easing = SlotEase)) }
                launch { iconSpin.animateTo(1f, tween(FLIP_MS, easing = IconEase)) }
            }
        } else {
            previous = strategy
            outgoing = strategy
            slot.snapTo(1f)
            iconSpin.snapTo(1f)
        }
    }

    val textColor by animateColorAsState(
        targetValue = if (active) Colors.Text else InactiveLabel,
        animationSpec = tween(180),
        label = "strategyColor",
    )
    val fontSize = if (isPill) 12 else 18
    val density = LocalDensity.current
    val targetWidth = with(density) {
        if (isPill) (if (strategy == Strategy.V5) 30.sp else 38.sp).toDp()
        else (if (strategy == Strategy.V5) 24.sp else 50.sp).toDp()
    }
    val boxWidth by animateDpAsState(targetWidth, tween(FLIP_MS, easing = SlotEase), label = "strategyWidth")
    val boxHeight = with(density) { (if (isPill) 18.sp else 24.sp).toDp() }
    val align = if (isPill) Alignment.Center else Alignment.CenterStart
    val textAlign = if (isPill) TextAlign.Center else TextAlign.Start
    val p = slot.value

    Box(Modifier.width(boxWidth).height(boxHeight).clipToBounds(), align) {
        if (p < 1f && outgoing != strategy) {
            Txt(
                outgoing.label,
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationY = -p * size.height
                        alpha = (1f - p * 1.2f).coerceIn(0f, 1f)
                    },
                size = fontSize,
                color = textColor,
                weight = FontWeight.SemiBold,
                align = textAlign,
            )
        }
        Txt(
            strategy.label,
            Modifier
                .fillMaxWidth()
                .then(if (!isPill) Modifier.semantics { heading() } else Modifier)
                .graphicsLayer {
                    translationY = (1f - p) * size.height
                    alpha = (p * 1.25f).coerceIn(0f, 1f)
                },
            size = fontSize,
            color = textColor,
            weight = FontWeight.SemiBold,
            align = textAlign,
        )
    }
    if (showIcon) {
        IconView(
            Icon.UpDown,
            size = if (isPill) 12 else 14,
            color = Colors.Muted,
            stroke = 2.2,
            modifier = Modifier.graphicsLayer { rotationZ = iconSpin.value * 180f },
        )
    }
}
