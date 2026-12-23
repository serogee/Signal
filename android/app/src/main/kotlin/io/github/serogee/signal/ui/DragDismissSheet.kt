package io.github.serogee.signal.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.ui.theme.Colors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val SheetEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val SheetHandleColor = Color(0xFF4A505C)
private const val SCRIM_MAX_ALPHA = 0.68f
private const val DISMISS_HEIGHT_FRACTION = 0.30f
private const val DISMISS_FLICK_DP_PER_SEC = 900f

/** Pure release decision for [DragDismissSheet]: dismiss past 30% height or downward flick > 900 dp/s. */
internal fun shouldDismissSheet(
    offsetPx: Float,
    sheetHeightPx: Float,
    velocityPxPerSec: Float,
    density: Float,
): Boolean {
    if (velocityPxPerSec > DISMISS_FLICK_DP_PER_SEC * density) return true
    return sheetHeightPx > 0f && offsetPx > sheetHeightPx * DISMISS_HEIGHT_FRACTION
}

/**
 * Shared slide-up bottom sheet with 1:1 downward drag tracking, proportional scrim fade, velocity flick
 * dismissal, spring snap-back, nested-scroll handoff for scrollable children, and MotionDurationScale == 0 safety.
 */
@Composable
fun DragDismissSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    scrimLabel: String = "Close",
    paneTitleText: String? = null,
    sheetBackground: Color = Colors.Sheet,
    topCornerRadius: Dp = 18.dp,
    showHandle: Boolean = true,
    isContentAtTop: () -> Boolean = { true },
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val offsetY = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(visible) {
        if (visible) offsetY.snapTo(0f)
    }

    fun dragBy(deltaPx: Float) {
        val next = (offsetY.value + deltaPx).coerceAtLeast(0f)
        scope.launch { offsetY.snapTo(next) }
    }

    fun release(velocityPxPerSec: Float) {
        val dismiss = shouldDismissSheet(offsetY.value, sheetHeightPx, velocityPxPerSec, density)
        scope.launch {
            val animate = coroutineContext[MotionDurationScale]?.scaleFactor != 0f
            if (dismiss) {
                if (animate && sheetHeightPx > 0f) {
                    offsetY.animateTo(sheetHeightPx, tween(130, easing = SheetEase))
                }
                onDismiss()
            } else {
                if (animate) {
                    offsetY.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 420f))
                } else {
                    offsetY.snapTo(0f)
                }
            }
        }
    }

    val pull = remember(scope, isContentAtTop) {
        SheetPullFromTop(
            scope = scope,
            isAtTop = isContentAtTop,
            onDragBy = ::dragBy,
            onRelease = ::release,
        )
    }

    val dragFraction = if (sheetHeightPx > 0f) (offsetY.value / sheetHeightPx).coerceIn(0f, 1f) else 0f
    val scrimAlpha = SCRIM_MAX_ALPHA * (1f - dragFraction)

    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(150)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = scrimAlpha) }
                .press(scrimLabel, onClick = onDismiss),
        )
    }

    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        enter = slideInVertically(tween(240, easing = SheetEase)) { it / 2 } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(180, easing = SheetEase)) { it / 2 } + fadeOut(tween(140)),
    ) {
        Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
            val paneMod = if (paneTitleText != null) {
                Modifier.semantics { paneTitle = paneTitleText }
            } else {
                Modifier
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { sheetHeightPx = it.height.toFloat() }
                    .graphicsLayer { translationY = offsetY.value.coerceAtLeast(0f) }
                    .then(paneMod)
                    .clip(RoundedCornerShape(topStart = topCornerRadius, topEnd = topCornerRadius))
                    .drawBehind {
                        val corner = CornerRadius(topCornerRadius.toPx())
                        drawRoundRect(
                            color = sheetBackground,
                            size = Size(size.width, size.height + 200.dp.toPx()),
                            cornerRadius = corner,
                        )
                    }
                    .pointerInput(Unit) {}
                    .pointerInput(pull) { pull.watchStart(this) }
                    .nestedScroll(pull)
                    .draggable(
                        state = rememberDraggableState { dragBy(it) },
                        orientation = Orientation.Vertical,
                        onDragStopped = { release(it) },
                    ),
            ) {
                if (showHandle) {
                    Box(Modifier.fillMaxWidth().height(20.dp), Alignment.Center) {
                        Box(Modifier.size(38.dp, 4.dp).background(SheetHandleColor, RoundedCornerShape(2.dp)))
                    }
                }
                content()
            }
        }
    }
}

private class SheetPullFromTop(
    private val scope: CoroutineScope,
    private val isAtTop: () -> Boolean,
    private val onDragBy: (Float) -> Unit,
    private val onRelease: (Float) -> Unit,
) : NestedScrollConnection {
    private var startedAtTop = false
    private var pulling = false

    suspend fun watchStart(pointerScope: PointerInputScope) = pointerScope.awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        startedAtTop = isAtTop()
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (!pulling) {
            if (!startedAtTop || !isAtTop() || available.y <= 0f) return Offset.Zero
            pulling = true
        }
        onDragBy(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!pulling) return Velocity.Zero
        pulling = false
        onRelease(available.y)
        return available
    }
}
