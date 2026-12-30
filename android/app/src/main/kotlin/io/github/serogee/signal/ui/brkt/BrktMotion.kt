package io.github.serogee.signal.ui.brkt

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt

internal val BrktEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
internal val QuietSheetSurface = Color(0xFF181C23)
internal val QuietSheetControl = Color(0xFF242934)
internal val QuietSheetDivider = Color(0xFF232833)
internal val SoftGreenBack = Color(0xFF0C2019)
internal val SoftRedBack = Color(0xFF261216)
private val ToastPillBack = Color(0xFF1B202A)
private val ToastPillRing = Color(0x10FFFFFF)

/** Unified Quiet Single-Surface tokens interpolating smoothly from Preview Sheet to Expanded Black. */
internal data class BrktPanelPalette(
    val surface: Color,
    val control: Color,
    val divider: Color,
)

internal fun brktPanelPalette(progress: Float): BrktPanelPalette = BrktPanelPalette(
    surface = lerp(QuietSheetSurface, Colors.Surface, progress),
    control = lerp(QuietSheetControl, Colors.Raised, progress),
    divider = lerp(QuietSheetDivider, Colors.Line, progress),
)

internal data class BrktToastMessage(
    val id: Long,
    val label: String,
    val value: String,
)

/** Press-scale helper matching StrategySwitcher.kt tactile feedback. */
@Composable
internal fun rememberPressScale(
    touches: MutableInteractionSource,
    pressedScale: Float = 0.95f,
): Float {
    val pressed by touches.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) snap() else tween(160),
        label = "brktPress",
    )
    return 1f - (1f - pressedScale) * press
}

/**
 * Reusable spring-animated 2-option sliding segmented switch for Brkt (Signal | Enter now and Live | Backtest).
 * Isolated from V5's LateEntrySwitch. Supports tap-anywhere flipping when unlocked and locked state on option 2.
 */
@Composable
internal fun BrktSlidingSwitch(
    firstLabel: String,
    secondLabel: String,
    selectedSecond: Boolean,
    palette: BrktPanelPalette,
    modifier: Modifier = Modifier,
    secondLocked: Boolean = false,
    compact: Boolean = false,
    tapAnywhereFlips: Boolean = true,
    onSelectSecond: (Boolean) -> Unit,
) {
    val thumbFraction by animateFloatAsState(
        targetValue = if (selectedSecond && !secondLocked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f),
        label = "brktSwitchThumb",
    )
    val firstColor by animateColorAsState(
        targetValue = if (!selectedSecond || secondLocked) Colors.Text else Colors.Muted,
        animationSpec = tween(180),
        label = "brktSwitchFirst",
    )
    val secondColor by animateColorAsState(
        targetValue = when {
            secondLocked -> Colors.Muted
            selectedSecond -> Colors.Text
            else -> Colors.Muted
        },
        animationSpec = tween(180),
        label = "brktSwitchSecond",
    )
    val outerRadius = if (compact) 7.dp else 8.dp
    val thumbRadius = if (compact) 5.dp else 6.dp
    val trackPad = if (compact) 2.dp else 2.5.dp
    val trackHeight = if (compact) 26.dp else 34.dp
    val textSize = if (compact) 11.0 else 12.5
    val halfPadH = if (compact) 6.dp else 12.dp

    Row(
        modifier
            .height(trackHeight)
            .background(palette.surface, RoundedCornerShape(outerRadius))
            .drawBehind {
                val pad = trackPad.toPx()
                val halfW = (size.width - pad * 2f) / 2f
                val h = size.height - pad * 2f
                if (halfW > 0f && h > 0f) {
                    drawRoundRect(
                        color = palette.control,
                        topLeft = Offset(pad + thumbFraction * halfW, pad),
                        size = Size(halfW, h),
                        cornerRadius = CornerRadius(thumbRadius.toPx(), thumbRadius.toPx()),
                    )
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val firstSelected = !selectedSecond || secondLocked
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .semantics { selected = firstSelected }
                .press(firstLabel) {
                    if (!secondLocked) {
                        onSelectSecond(if (tapAnywhereFlips) !selectedSecond else false)
                    } else {
                        onSelectSecond(false)
                    }
                }
                .padding(horizontal = halfPadH),
            Alignment.Center,
        ) {
            Txt(firstLabel, size = textSize, color = firstColor, weight = FontWeight.SemiBold)
        }
        val secondSelected = selectedSecond && !secondLocked
        val secondDesc = if (secondLocked) "$secondLabel, locked" else secondLabel
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .semantics { selected = secondSelected }
                .press(secondDesc, enabled = !secondLocked) {
                    onSelectSecond(if (tapAnywhereFlips) !selectedSecond else true)
                }
                .padding(horizontal = halfPadH),
            Alignment.Center,
        ) {
            Row(Modifier, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
                if (secondLocked) IconView(Icon.Lock, if (compact) 11 else 13, Colors.Muted, 1.9)
                Txt(secondLabel, size = textSize, color = secondColor, weight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Reusable spring-animated N-option sliding segmented switch for Brkt Results and Bot spans
 * (Curve | Bars | Heatmap, Month | Day, Low+ | Med+ | High, Day | Week | Month | All).
 */
@Composable
internal fun BrktSegmentSwitch(
    labels: List<String>,
    selectedIndex: Int,
    trackColor: Color,
    thumbColor: Color,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    trackHeight: Dp? = null,
    trackPad: Dp? = null,
    textSize: Double? = null,
    itemRole: Role? = null,
    contentDescOf: ((String) -> String)? = { it },
    onSelect: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val clamped = selectedIndex.coerceIn(0, labels.lastIndex)
    val thumbIndex by animateFloatAsState(
        targetValue = clamped.toFloat(),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f),
        label = "brktSegThumb",
    )
    val outerRadius = if (compact) 7.dp else 8.dp
    val thumbRadius = if (compact) 5.dp else 6.dp
    val resolvedPad = trackPad ?: if (compact) 2.5.dp else 3.dp
    val resolvedHeight = trackHeight ?: if (compact) 26.dp else 30.dp
    val resolvedTextSize = textSize ?: if (compact) 11.0 else 12.0

    Row(
        modifier
            .height(resolvedHeight)
            .background(trackColor, RoundedCornerShape(outerRadius))
            .drawBehind {
                val pad = resolvedPad.toPx()
                val slotW = (size.width - pad * 2f) / labels.size
                val h = size.height - pad * 2f
                if (slotW > 0f && h > 0f) {
                    drawRoundRect(
                        color = thumbColor,
                        topLeft = Offset(pad + thumbIndex * slotW, pad),
                        size = Size(slotW, h),
                        cornerRadius = CornerRadius(thumbRadius.toPx(), thumbRadius.toPx()),
                    )
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val on = index == clamped
            val textColor by animateColorAsState(
                targetValue = if (on) Colors.Text else Colors.Muted,
                animationSpec = tween(160),
                label = "brktSegText$index",
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics { selected = on }
                    .press(contentDescOf?.invoke(label), role = itemRole ?: Role.Button) { onSelect(index) }
                    .padding(horizontal = 4.dp),
                Alignment.Center,
            ) {
                Txt(label, size = resolvedTextSize, color = textColor, weight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Floating Copy Toast (Style A) displayed cleanly above the bottom Binance / TradingView bar.
 * Springs in smoothly and re-bounces on rapid consecutive copies.
 */
@Composable
internal fun BrktCopyToast(
    toast: BrktToastMessage?,
    modifier: Modifier = Modifier,
) {
    val bump = remember { Animatable(1f) }
    LaunchedEffect(toast?.id) {
        if (toast != null) {
            bump.snapTo(0.95f)
            bump.animateTo(1f, spring(dampingRatio = 0.58f, stiffness = 620f))
        }
    }
    AnimatedVisibility(
        visible = toast != null,
        modifier = modifier,
        enter = fadeIn(tween(180)) +
            slideInVertically(spring(dampingRatio = 0.78f, stiffness = 500f)) { it / 2 } +
            scaleIn(tween(180), initialScale = 0.94f),
        exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { it / 3 },
    ) {
        val shown = toast ?: return@AnimatedVisibility
        Row(
            Modifier
                .scale(bump.value)
                .background(ToastPillBack, RoundedCornerShape(999.dp))
                .border(1.dp, ToastPillRing, RoundedCornerShape(999.dp))
                .padding(horizontal = 13.dp, vertical = 8.dp),
            Arrangement.spacedBy(7.dp),
            Alignment.CenterVertically,
        ) {
            IconView(Icon.Check, 13, Colors.Green, 2.7)
            Txt(
                buildAnnotatedString {
                    append("Copied ${shown.label} ")
                    withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) {
                        append(shown.value)
                    }
                },
                size = 12,
                color = Colors.Muted,
                weight = FontWeight.Medium,
            )
        }
    }
}
