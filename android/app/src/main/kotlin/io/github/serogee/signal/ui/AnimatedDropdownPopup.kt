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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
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
 * App-wide smooth dropdown Popup with coordinated fade, scale, and vertical slide enter/exit transitions.
 * Keeps the Popup mounted until the exit transition settles so menus never snap off abruptly.
 */
@Composable
fun AnimatedDropdownPopup(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    alignment: Alignment = Alignment.TopEnd,
    yOffset: Dp = 36.dp,
    transformOrigin: TransformOrigin = when (alignment) {
        Alignment.TopStart -> TransformOrigin(0.1f, 0f)
        Alignment.TopCenter -> TransformOrigin(0.5f, 0f)
        else -> TransformOrigin(0.9f, 0f)
    },
    content: @Composable () -> Unit,
) {
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = expanded
    if (!visibleState.currentState && !visibleState.targetState) return

    val density = LocalDensity.current
    val yOffsetPx = with(density) { yOffset.roundToPx() }
    val slidePx = with(density) { 6.dp.roundToPx() }

    Popup(
        alignment = alignment,
        offset = IntOffset(0, yOffsetPx),
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = visibleState,
            enter = fadeIn(tween(MENU_ENTER_MS, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(MENU_ENTER_MS, easing = FastOutSlowInEasing),
                    initialScale = 0.94f,
                    transformOrigin = transformOrigin,
                ) +
                slideInVertically(tween(MENU_ENTER_MS, easing = FastOutSlowInEasing)) { -slidePx },
            exit = fadeOut(tween(MENU_EXIT_MS)) +
                scaleOut(
                    animationSpec = tween(MENU_EXIT_MS),
                    targetScale = 0.96f,
                    transformOrigin = transformOrigin,
                ) +
                slideOutVertically(tween(MENU_EXIT_MS)) { -slidePx / 2 },
        ) {
            content()
        }
    }
}
