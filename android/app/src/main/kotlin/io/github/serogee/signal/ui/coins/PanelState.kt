package io.github.serogee.signal.ui.coins

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.min

enum class Place { CLOSED, PREVIEW, FULL }

/**
 * The coin panel: one number, the distance [y] of its top edge from the top of the screen, drives every size and
 * fade. All distances are in dp, and speeds in dp per second. Down is positive.
 */
@Stable
class PanelState(private val scope: CoroutineScope, private val onClosed: () -> Unit = {}) {
    var height by mutableFloatStateOf(844f)
        private set
    private var preview by mutableFloatStateOf(PREVIEW)
    var y by mutableFloatStateOf(844f)
        private set

    /** Where it rests, or where it is going. */
    var place by mutableStateOf(Place.CLOSED)
        private set

    /** True while a finger or the spring moves it. New prices wait until it ends. */
    var isMoving by mutableStateOf(false)
        private set
    private var spring: Job? = null

    /** Where the finger is, when the panel got heavy and stays behind. */
    private var finger = 0f

    /** Where the top edge rests in the preview. */
    val middle get() = (height - preview).coerceAtLeast(MIN_MIDDLE)

    /**
     * 0 in the preview, and 1 in the full view. Sizes and fades must read this and not [y]. It stays 0 below the
     * preview, so there only the position is new in each frame.
     */
    val progress by derivedStateOf { (1 - y / middle).coerceIn(0f, 1f) }

    /** How dark the list behind it is. */
    val shade get() = 0.68f * ((height - y) / (height - middle)).coerceIn(0f, 1f)
    val isVisible by derivedStateOf { y < height - 0.5f }

    /** The height of the screen and that of the preview decide where the preview rests. */
    fun resize(height: Float, preview: Float) {
        if (height == this.height && preview == this.preview) return
        val wasHidden = !isVisible
        this.height = height
        this.preview = preview
        if (wasHidden) y = height else if (!isMoving && place == Place.PREVIEW) go(Place.PREVIEW)
    }

    private fun goal(place: Place) = when (place) {
        Place.CLOSED -> height
        Place.PREVIEW -> middle
        Place.FULL -> 0f
    }

    /** A finger takes the panel. */
    fun grab() {
        spring?.cancel()
        isMoving = true
        finger = y
    }

    fun dragBy(distance: Float) {
        finger += distance
        // Beyond the preview it gets heavy, because one pull only goes one step.
        val heavy = if (place == Place.FULL && finger > middle) middle + (finger - middle) * 0.25f else finger
        y = heavy.coerceIn(0f, height)
    }

    /** The finger lets go with [speed]. */
    fun release(speed: Float) = go(nextPlace(place, y, speed, middle), speed)

    /** Springs to [place] and keeps the speed of the finger. */
    fun go(place: Place, speed: Float = 0f) {
        spring?.cancel()
        this.place = place
        isMoving = true
        spring = scope.launch {
            // The goal moves when the coin gets an order on the way.
            val animate = coroutineContext[MotionDurationScale]?.scaleFactor != 0f
            var velocity = speed
            var last = if (animate) withFrameNanos { it } else 0L
            while (animate && !(abs(y - goal(place)) < 0.4f && abs(velocity) < 12f)) {
                val now = withFrameNanos { it }
                val step = springStep(y, velocity, goal(place), ((now - last) / 1e9f).coerceAtMost(0.05f), soft = place == Place.PREVIEW)
                last = now
                velocity = step.velocity
                y = step.y
                if (y < 0) {
                    y = 0f
                    velocity = 0f
                }
                if (place == Place.CLOSED && y > height) break
            }
            y = goal(place)
            isMoving = false
            if (place == Place.CLOSED) onClosed()
        }
    }

    companion object {
        const val PREVIEW = 482f
        const val ORDER = 60f
        const val LATE_ENTRY = 38f

        /** A coin that the server does not check has no second line below its price, and lower numbers. */
        const val SCANNED = 451f
        private const val MIN_MIDDLE = 40f
    }
}

class SpringStep(val y: Float, val velocity: Float)

/** The spring of the approved preview: a little bounce there, and none at the ends. */
fun springStep(y: Float, velocity: Float, goal: Float, seconds: Float, soft: Boolean): SpringStep {
    val damping = if (soft) 27f else 33f
    var at = y
    var speed = velocity
    var left = seconds
    while (left > 0) {
        val d = min(left, 0.004f)
        speed += (-260f * (at - goal) - damping * speed) * d
        at += speed * d
        left -= 0.004f
    }
    return SpringStep(at, speed)
}

/** Where a pull ends: a flick, or a pull of about a quarter of the way, goes one step. Anything less springs back. */
fun nextPlace(from: Place, y: Float, speed: Float, middle: Float): Place = when {
    from == Place.FULL -> if (speed > 300 || (y > 110 && speed > -300)) Place.PREVIEW else Place.FULL
    speed < -300 || (y - middle < -90 && speed < 300) -> Place.FULL
    speed > 450 || (y - middle > 110 && speed > -300) -> Place.CLOSED
    else -> Place.PREVIEW
}
