package io.github.serogee.signal.ui.settings

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The settings, with changes shown at once and saved together a moment later. */
@Stable
class SettingsState(private val scope: CoroutineScope, private val save: (Settings) -> Unit) {
    private var read by mutableStateOf<Read<Settings>?>(null)
    private var draft by mutableStateOf<Settings?>(null)
    private var saving: Job? = null

    /** Null until the settings were read. They are written as a whole, so nothing can change before that. */
    val value get() = draft ?: read?.let { it.value ?: Settings() }

    fun onRead(settings: Read<Settings>?) {
        read = settings
    }

    fun change(with: (Settings) -> Settings) {
        draft = with(value ?: return)
        saving?.cancel()
        saving = scope.launch {
            delay(WAIT)
            saveNow()
        }
    }

    private fun saveNow() {
        val changed = draft ?: return
        save(changed)
        // Firestore gives the change back before it reaches the server, but not in the same moment.
        read = Read(changed)
        draft = null
    }

    private companion object {
        /** Long enough to press plus a few times with one write. */
        const val WAIT = 600L
    }
}

/** Isolated debounced state holder for Brkt settings (config/brktSettings). */
@Stable
class BrktSettingsState(private val scope: CoroutineScope, private val save: (BrktSettings) -> Unit) {
    private var read by mutableStateOf<Read<BrktSettings>?>(null)
    private var draft by mutableStateOf<BrktSettings?>(null)
    private var saving: Job? = null

    val value get() = draft ?: read?.let { it.value ?: BrktSettings() }

    fun onRead(settings: Read<BrktSettings>?) {
        read = settings
    }

    fun change(with: (BrktSettings) -> BrktSettings) {
        draft = with(value ?: return)
        saving?.cancel()
        saving = scope.launch {
            delay(WAIT)
            saveNow()
        }
    }

    private fun saveNow() {
        val changed = draft ?: return
        save(changed)
        read = Read(changed)
        draft = null
    }

    private companion object {
        const val WAIT = 600L
    }
}

/** Isolated state holder for Brkt3 Binance Bot settings with instant emergency Off bypass. */
@Stable
class BrktBotSettingsState(
    private val scope: CoroutineScope,
    private val save: (BrktBotSettings) -> Unit,
    private val emergencyDisable: (BrktBotSettings) -> Unit = {},
    private val saveAwait: (suspend (BrktBotSettings) -> Boolean)? = null,
) {
    private var read by mutableStateOf<Read<BrktBotSettings>?>(null)
    private var draft by mutableStateOf<BrktBotSettings?>(null)
    private var saving: Job? = null
    private var inFlightSave: Deferred<Boolean>? = null

    val value get() = draft ?: read?.let { it.value ?: BrktBotSettings() }

    fun onRead(settings: Read<BrktBotSettings>?) {
        read = settings
    }

    fun change(with: (BrktBotSettings) -> BrktBotSettings) {
        draft = with(value ?: return)
        saving?.cancel()
        saving = scope.launch {
            delay(WAIT)
            saveNow()
        }
    }

    /** Flushes any pending debounced edit immediately (e.g. starting balance before RESET_DEMO). */
    fun flushNow() {
        saving?.cancel()
        saveNow()
    }

    /**
     * Flushes any pending edit and awaits the active save briefly before sending dependent bot actions.
     * Returns true when acknowledged or queued offline (timeout), and false only on an explicit write failure.
     */
    suspend fun flushAndAwait(): Boolean {
        if (draft != null) flushNow()
        val job = inFlightSave ?: return true
        val ok = if (job.isCancelled) {
            false
        } else {
            try {
                withTimeoutOrNull(FLUSH_TIMEOUT_MS) { job.await() } ?: true
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
                false
            } catch (_: Exception) {
                false
            }
        }
        if (inFlightSave === job && !ok) {
            inFlightSave = null
        }
        return ok
    }

    /** Writes immediately without debounce; returns false if settings have not loaded yet. */
    fun saveImmediately(with: (BrktBotSettings) -> BrktBotSettings): Boolean {
        val current = value ?: return false
        val next = with(current)
        saving?.cancel()
        draft = null
        read = Read(next)
        launchSave(next)
        return true
    }

    /** Instant emergency disable using partial update(enabled=false) rules bypass without wiping settings. */
    fun turnOffNow() {
        val current = value ?: BrktBotSettings()
        val next = current.copy(enabled = false)
        saving?.cancel()
        inFlightSave = null
        draft = null
        read = Read(next)
        emergencyDisable(next)
    }

    private fun saveNow() {
        val changed = draft ?: return
        read = Read(changed)
        draft = null
        launchSave(changed)
    }

    private fun launchSave(next: BrktBotSettings) {
        if (saveAwait == null) {
            inFlightSave = null
            save(next)
            return
        }
        inFlightSave = scope.async(start = CoroutineStart.UNDISPATCHED) {
            saveAwait.invoke(next)
        }
    }

    private companion object {
        const val WAIT = 600L
        const val FLUSH_TIMEOUT_MS = 3_000L
    }
}
