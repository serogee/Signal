package io.github.serogee.signal.ui.settings

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.signal.SignalApp
import io.github.serogee.signal.alerts.AlertChannel
import io.github.serogee.signal.alerts.notifications
import io.github.serogee.signal.data.Settings
import kotlinx.coroutines.delay

@Composable
fun rememberSettings(app: SignalApp): SettingsState {
    // A change that was made just before the screen closed must still be saved.
    val state = remember { SettingsState(app.scope, app.database::save) }
    val read = app.database.settings.collectAsStateWithLifecycle(null).value
    LaunchedEffect(read) { state.onRead(read) }
    return state
}

/** Renews [read] each time the owner comes back, because they may have been on a page of the phone. */
@Composable
private fun <T> onEachVisit(read: () -> T): T {
    var value by remember { mutableStateOf(read()) }
    LifecycleResumeEffect(Unit) {
        value = read()
        onPauseOrDispose {}
    }
    return value
}

@Composable
fun NotificationsPage(app: SignalApp, state: SettingsState, onBack: () -> Unit) {
    val context = LocalContext.current
    val sounds = onEachVisit { AlertChannel.entries.associateWith { it.soundName(context) } }
    var offlineOn by remember { mutableStateOf(app.offlineAlert.isOn) }
    var playing by remember { mutableStateOf<AlertChannel?>(null) }
    val player = remember { TonePlayer(context) { playing = null } }
    DisposableEffect(player) { onDispose(player::stop) }
    NotificationsScreen(
        settings = state.value ?: Settings(),
        offlineOn = offlineOn,
        sounds = sounds,
        playing = playing,
        onChange = state::change,
        onOffline = {
            offlineOn = it
            app.offlineAlert.isOn = it
        },
        onPlay = {
            playing = it.takeIf(player::play)
            if (playing == null) Toast.makeText(context, "This sound cannot be played", Toast.LENGTH_SHORT).show()
        },
        onSound = { context.startActivity(it.settingsIntent(context)) },
        onBack = onBack,
    )
}

@Composable
fun PhoneSetupPage(app: SignalApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val notificationsOn = onEachVisit { app.notifications.areNotificationsEnabled() }
    val batteryOn = onEachVisit { app.isBatteryFree() }
    var testSent by remember { mutableStateOf(false) }
    LaunchedEffect(testSent) {
        if (!testSent) return@LaunchedEffect
        delay(5_000)
        testSent = false
    }
    PhoneSetupScreen(
        notificationsOn = notificationsOn,
        batteryOn = batteryOn,
        testSent = testSent,
        onOpen = { context.open(it) },
        onTest = {
            if (!testSent) app.database.requestTest()
            testSent = true
        },
        onBack = onBack,
    )
}
