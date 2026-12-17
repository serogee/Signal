package io.github.serogee.signal.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.serogee.signal.ui.theme.Colors
import kotlinx.coroutines.delay

/** The server checks every minute. After this time without one, it counts as offline. */
const val OFFLINE_AFTER = 3 * 60_000L

fun isOffline(checkedAt: Long, now: Long) = now - checkedAt > OFFLINE_AFTER

/** The time, renewed every 10 seconds while the app is on screen. */
@Composable
fun rememberNow(): LongState {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now.longValue = System.currentTimeMillis()
                delay(10_000)
            }
        }
    }
    return now
}

/** The time of the last check, or Offline in red. */
@Composable
fun LiveDot(checkedAt: Long, now: Long) {
    if (isOffline(checkedAt, now)) StatusDot("Offline", Colors.Red)
    else StatusDot(timeOf(checkedAt), Colors.Green, Colors.Muted)
}
