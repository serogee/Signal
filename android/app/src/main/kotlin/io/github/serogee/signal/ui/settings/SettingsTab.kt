package io.github.serogee.signal.ui.settings

import android.content.Context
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
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.UpdateState
import io.github.serogee.signal.data.Updates
import io.github.serogee.signal.data.installIntent
import io.github.serogee.signal.data.isTestVersion
import kotlinx.coroutines.delay

@Composable
fun rememberSettings(app: SignalApp): SettingsState {
    // A change that was made just before the screen closed must still be saved.
    val state = remember { SettingsState(app.scope, app.database::save) }
    val read = app.database.settings.collectAsStateWithLifecycle(null).value
    LaunchedEffect(read) { state.onRead(read) }
    return state
}

@Composable
fun rememberBrktSettings(app: SignalApp): BrktSettingsState {
    val state = remember { BrktSettingsState(app.scope, app.database::saveBrkt) }
    val read = app.database.brktSettings.collectAsStateWithLifecycle(null).value
    LaunchedEffect(read) { state.onRead(read) }
    return state
}

@Composable
fun rememberBrktBotSettings(app: SignalApp): BrktBotSettingsState {
    val state = remember {
        BrktBotSettingsState(
            scope = app.scope,
            save = { app.database.saveBrktBot(it) },
            emergencyDisable = app.database::emergencyDisableBrktBot,
            saveAwait = app.database::saveBrktBotAwait,
        )
    }
    val read = app.database.brktBotSettings.collectAsStateWithLifecycle(null).value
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
fun NotificationsPage(
    app: SignalApp,
    state: SettingsState,
    brktState: BrktSettingsState,
    botState: BrktBotSettingsState? = null,
    botLocked: Boolean = false,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val sounds = onEachVisit { AlertChannel.entries.associateWith { it.soundName(context) } }
    var offlineOn by remember { mutableStateOf(app.offlineAlert.isOn) }
    var playing by remember { mutableStateOf<AlertChannel?>(null) }
    val player = remember { TonePlayer(context) { playing = null } }
    DisposableEffect(player) { onDispose(player::stop) }
    NotificationsScreen(
        settings = state.value ?: Settings(),
        brktSettings = brktState.value ?: BrktSettings(),
        botSettings = botState?.value ?: BrktBotSettings(),
        botLocked = botLocked,
        offlineOn = offlineOn,
        sounds = sounds,
        playing = playing,
        onChange = state::change,
        onBrktChange = brktState::change,
        onBotChange = { update -> botState?.change(update) },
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

/** What the button of the version row does now. */
fun Context.nextUpdateStep(updates: Updates) {
    when (val state = updates.state) {
        UpdateState.Idle, UpdateState.Failed -> updates.check()
        is UpdateState.Found ->
            if (isTestVersion) Toast.makeText(this, "Uninstall this test version first", Toast.LENGTH_LONG).show()
            else updates.get(state.release)
        // Android may have deleted the file to make space.
        is UpdateState.Ready -> if (state.file.exists()) startActivity(installIntent(state.file)) else updates.check()
        UpdateState.Checking, UpdateState.UpToDate, is UpdateState.Downloading -> Unit
    }
}

@Composable
fun PhoneSetupPage(app: SignalApp, strategy: Strategy = Strategy.V5, onBack: () -> Unit) {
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
            if (!testSent) {
                if (strategy == Strategy.BRKT) app.database.requestBrktTest() else app.database.requestTest()
            }
            testSent = true
        },
        onBack = onBack,
    )
}
