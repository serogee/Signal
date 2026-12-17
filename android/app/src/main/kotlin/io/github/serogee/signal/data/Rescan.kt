package io.github.serogee.signal.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.serogee.signal.ui.isOffline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How far the server is with the scan of one [request]. */
data class ScanProgress(val request: Long, val state: State, val done: Int, val total: Int) {
    enum class State { SCANNING, DONE, FAILED }
}

/** What Firebase knows before a scan: the last check of the server, and the last request that it answered. */
class BeforeScan(val checkedAt: Long, val request: Long)

/** What [Rescan] needs from Firebase and the phone. */
interface ScanSource {
    val isOnline: Boolean
    val progress: Flow<ScanProgress>

    /** Null when Firebase did not answer. */
    suspend fun before(): BeforeScan?
    fun request()
}

sealed interface RescanState {
    data object Idle : RescanState

    /** The server has not answered yet. */
    data object Asking : RescanState
    data class Scanning(val share: Float) : RescanState
    data object Done : RescanState
    data class Failed(val reason: String) : RescanState
}

/** Asks the server for a new list, and follows it. It goes on while another screen is open. */
class Rescan(private val scope: CoroutineScope, private val source: ScanSource) {
    var state by mutableStateOf<RescanState>(RescanState.Idle)
        private set
    private var work: Job? = null

    fun start() {
        if (state == RescanState.Asking || state is RescanState.Scanning) return
        work?.cancel()
        work = scope.launch {
            state = RescanState.Asking
            state = scan()
            delay(if (state == RescanState.Done) SHOW_DONE else SHOW_FAILED)
            state = RescanState.Idle
        }
    }

    private suspend fun scan(): RescanState {
        if (!source.isOnline) return NO_INTERNET
        val before = withTimeoutOrNull(ANSWER) { source.before() } ?: return NO_INTERNET
        if (isOffline(before.checkedAt, System.currentTimeMillis())) return SERVER_OFFLINE
        source.request()
        return coroutineScope {
            val answers = source.progress.filter { it.request > before.request }.conflate().produceIn(this)
            follow(answers).also { answers.cancel() }
        }
    }

    private suspend fun follow(answers: ReceiveChannel<ScanProgress>): RescanState {
        var patience = ANSWER
        while (true) {
            val next = withTimeoutOrNull(patience) { answers.receive() }
                ?: return if (source.isOnline) SERVER_OFFLINE else NO_INTERNET
            when (next.state) {
                ScanProgress.State.DONE -> return RescanState.Done
                ScanProgress.State.FAILED -> return BINANCE_SILENT
                ScanProgress.State.SCANNING ->
                    if (next.total > 0) state = RescanState.Scanning(next.done.toFloat() / next.total)
            }
            patience = NEXT
        }
    }

    private companion object {
        const val ANSWER = 10_000L

        /** The server can wait for a minute when Binance allows no more requests. */
        const val NEXT = 90_000L
        const val SHOW_DONE = 2_000L
        const val SHOW_FAILED = 10_000L
        val NO_INTERNET = RescanState.Failed("No internet")
        val SERVER_OFFLINE = RescanState.Failed("Server offline")
        val BINANCE_SILENT = RescanState.Failed("Binance did not answer")
    }
}

class FirebaseScans(private val context: Context, private val database: Database) : ScanSource {
    override val isOnline: Boolean
        get() {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val network = manager.getNetworkCapabilities(manager.activeNetwork)
            return network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }
    override val progress get() = database.scanProgress
    override suspend fun before() = database.beforeScan()
    override fun request() = database.requestScan()
}
