package io.github.serogee.signal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

private const val MENU_ENTER_MS = 170
private const val MENU_EXIT_MS = 120

/** Smoothly rotates a dropdown chevron between closed (0 deg) and open (180 deg). */
@Composable
fun animatedChevronRotation(open: Boolean): Float {
    val rotation by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = tween(MENU_ENTER_MS, easing = FastOutSlowInEasing),
        label = "dropdownChevron",
    )
    return rotation
}

/**
 * Viewport-aware dropdown [PopupPositionProvider]:
 * - Preserves exact downward placement at `anchorBounds.top + yOffsetPx` whenever it fits below.
 * - Flips cleanly above the anchor when the menu would overflow the bottom edge and more room exists above.
 * - Clamps horizontal position with an 8dp edge margin so wide popups stay comfortably inside narrow screens.
 */
internal class AdaptiveDropdownPositionProvider(
    private val alignment: Alignment,
    private val yOffsetPx: Int,
    private val edgeMarginPx: Int,
    private val minGapPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val anchorPoint = alignment.align(IntSize.Zero, anchorBounds.size, layoutDirection)
        val popupPoint = alignment.align(IntSize.Zero, popupContentSize, layoutDirection)
        val rawX = anchorBounds.left + anchorPoint.x - popupPoint.x
        val maxX = (windowSize.width - popupContentSize.width - edgeMarginPx).coerceAtLeast(0)
        val x = if (windowSize.width >= popupContentSize.width + edgeMarginPx * 2) {
            rawX.coerceIn(edgeMarginPx, maxX)
        } else {
            rawX.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        }

        val downY = anchorBounds.top + yOffsetPx
        val gapPx = (yOffsetPx - anchorBounds.height).coerceAtLeast(minGapPx)
        val upY = anchorBounds.top - gapPx - popupContentSize.height
        val fitsBelow = downY + popupContentSize.height <= windowSize.height - edgeMarginPx
        val spaceBelow = windowSize.height - downY - edgeMarginPx
        val spaceAbove = anchorBounds.top - gapPx - edgeMarginPx
        val preferredY = if (fitsBelow || spaceBelow >= spaceAbove) downY else upY

        val maxY = (windowSize.height - popupContentSize.height - edgeMarginPx).coerceAtLeast(0)
        val minY = edgeMarginPx.coerceAtMost(maxY)
        val y = if (windowSize.height >= popupContentSize.height + edgeMarginPx * 2) {
            preferredY.coerceIn(minY, maxY)
        } else {
            preferredY.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
        }
        return IntOffset(x, y)
    }
}

/**
 * App-wide smooth dropdown Popup with viewport-aware placement and coordinated fade/scale enter/exit transitions.
 * Keeps the Popup mounted until the exit transition settles so menus never snap off abruptly.
 */
@Composable
fun AnimatedDropdownPopup(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    alignment: Alignment = Alignment.TopEnd,
    yOffset: Dp = 36.dp,
    transformOrigin: TransformOrigin = when (alignment) {
        Alignment.TopStart -> TransformOrigin(0.1f, 0.5f)
        Alignment.TopCenter -> TransformOrigin(0.5f, 0.5f)
        else -> TransformOrigin(0.9f, 0.5f)
    },
    content: @Composable () -> Unit,
) {
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = expanded
    if (!visibleState.currentState && !visibleState.targetState) return

    val density = LocalDensity.current
    val yOffsetPx = with(density) { yOffset.roundToPx() }
    val edgeMarginPx = with(density) { 8.dp.roundToPx() }
    val minGapPx = with(density) { 4.dp.roundToPx() }
    val positionProvider = remember(alignment, yOffsetPx, edgeMarginPx, minGapPx) {
        AdaptiveDropdownPositionProvider(
            alignment = alignment,
            yOffsetPx = yOffsetPx,
            edgeMarginPx = edgeMarginPx,
            minGapPx = minGapPx,
        )
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = visibleState,
            enter = fadeIn(tween(MENU_ENTER_MS, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(MENU_ENTER_MS, easing = FastOutSlowInEasing),
                    initialScale = 0.95f,
                    transformOrigin = transformOrigin,
                ),
            exit = fadeOut(tween(MENU_EXIT_MS)) +
                scaleOut(
                    animationSpec = tween(MENU_EXIT_MS),
                    targetScale = 0.96f,
                    transformOrigin = transformOrigin,
                ),
        ) {
            content()
        }
    }
}
