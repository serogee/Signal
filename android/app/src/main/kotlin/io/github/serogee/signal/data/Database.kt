package io.github.serogee.signal.data

import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.tasks.await
import java.util.UUID

/** A document that was read. [value] is null when the server has not written it yet. */
data class Read<T>(val value: T?)

/**
 * Follows the documents of the server. Firestore keeps a copy on the phone, so the last data shows without internet.
 * Each flow listens only while a screen collects it.
 */
class Database(
    private val firestore: FirebaseFirestore,
    private val onRefused: () -> Unit,
    private val onWriteFailed: (String) -> Unit = {},
) {
    val live = document("live/coins") { Fields(it).toLive() }
    val brktLive = document("live/brkt") { Fields(it).toBrktLive() }
    val scan = document("scan/latest") { Fields(it).toScan() }
    val scanProgress = document(SCAN_PROGRESS) { Fields(it).toScanProgress() }.mapNotNull { it.value }
    val results = document("results/summary") { Fields(it).toResults() }
    val v5BacktestDelta = document("results/backtestDelta") { Fields(it).toV5BacktestDelta() }
    val brktResults = document("brktResults/summary") { Fields(it).toBrktResults() }
    val brktBacktestDelta = document("brktResults/backtestDelta") { Fields(it).toBrktBacktestDelta() }
    private val brktBacktestDeltas = BrktCapMode.entries.associateWith { capMode ->
        if (capMode == BrktCapMode.CAP_5) brktBacktestDelta
        else document(capMode.deltaDocPath) { Fields(it).toBrktBacktestDelta() }
    }
    fun brktBacktestDelta(capMode: BrktCapMode): Flow<Read<BrktBacktestDelta>> = brktBacktestDeltas.getValue(capMode)
    val settings = document("config/settings") { settingsOf(it) }
    val brktSettings = document("config/brktSettings") { brktSettingsOf(it) }
    val brktBotSettings = document("config/brktBotSettings") { brktBotSettingsOf(it) }
    val brktBotStatus = document("brktBot/status") { Fields(it).toBotStatus() }
    val brktBotDemoResults = document("brktBot/demoResults") { Fields(it).toBotResults() }
    val brktBotLiveResults = document("brktBot/liveResults") { Fields(it).toBotResults() }
    val watched = document("config/watchlist") { Fields(it).strings("symbols") }
    val brktWatched = document("config/brktWatchlist") { Fields(it).strings("symbols") }

    /** The last check of the server, asked from Firebase itself. Null when that did not work. */
    suspend fun lastCheck(): Live? = fromFirebase { ask("live/coins") { Fields(it).toLive() } }

    /** Null when Firebase did not answer. */
    suspend fun beforeScan(): BeforeScan? = fromFirebase {
        val live = ask("live/coins") { Fields(it).toLive() }
        val progress = ask(SCAN_PROGRESS) { Fields(it).toScanProgress() }
        BeforeScan(live?.checkedAt ?: 0, progress?.request ?: 0)
    }

    private suspend fun <T> ask(path: String, convert: (Map<String, Any>) -> T): T? =
        read(path, firestore.document(path).get(Source.SERVER).await().data, convert)

    private suspend fun <T> fromFirebase(ask: suspend () -> T?): T? = try {
        ask()
    } catch (error: FirebaseFirestoreException) {
        Log.w("Database", "Firebase did not answer", error)
        null
    }

    /** The lines of up to four coins, about 80 KB. Follow it only while a coin is open. */
    fun charts(number: Int) = document("charts/$number") { Fields(it).toCharts() }

    /** Isolated Brkt 1h and 1d candle series. Follow it only while a Brkt coin is open. */
    fun brktCharts(number: Int) = document("brktCharts/$number") { Fields(it).toBrktCharts() }

    /** The last year of a coin. Follow it only while the coin is open. */
    fun history(symbol: String) = document("history/$symbol") { Fields(it).toHistory() }

    /** The last year of a Brkt coin. Follow it only while the Brkt coin is open. */
    fun brktHistory(symbol: String) = document("brktHistory/$symbol") { Fields(it).toBrktHistory() }

    /** The newest alerts first. */
    val alerts: Flow<List<Alert>> = callbackFlow {
        val query = firestore.collection("alerts").orderBy("number", Query.Direction.DESCENDING).limit(ALERTS)
        val listener = query.addSnapshotListener { result, error ->
            if (error != null) {
                refused(error)
            } else if (result != null) {
                trySend(result.documents.mapNotNull { read(it.reference.path, it.data) { data -> Fields(data).toAlert() } })
            }
        }
        awaitClose { listener.remove() }
    }

    /** Isolated Brkt alerts, newest first. */
    val brktAlerts: Flow<List<BrktAlert>> = callbackFlow {
        val query = firestore.collection("brktAlerts").orderBy("number", Query.Direction.DESCENDING).limit(ALERTS)
        val listener = query.addSnapshotListener { result, error ->
            if (error != null) {
                refused(error)
            } else if (result != null) {
                trySend(result.documents.mapNotNull { read(it.reference.path, it.data) { data -> Fields(data).toBrktAlert() } })
            }
        }
        awaitClose { listener.remove() }
    }

    /** Isolated Brkt3 Binance Bot alerts, newest first. */
    val brktBotAlerts: Flow<List<BotAlert>> = callbackFlow {
        val query = firestore.collection("brktBotAlerts").orderBy("number", Query.Direction.DESCENDING).limit(ALERTS)
        val listener = query.addSnapshotListener { result, error ->
            if (error != null) {
                refused(error)
            } else if (result != null) {
                trySend(result.documents.mapNotNull { read(it.reference.path, it.data) { data -> Fields(data).toBotAlert() } })
            }
        }
        awaitClose { listener.remove() }
    }

    fun save(settings: Settings) {
        firestore.document("config/settings").set(settings.toMap())
            .addOnFailureListener { error ->
                Log.w("Database", "Could not save V5 settings", error)
                onWriteFailed("Could not save settings")
            }
    }

    fun saveBrkt(settings: BrktSettings) {
        firestore.document("config/brktSettings").set(settings.toMap())
            .addOnFailureListener { error ->
                Log.w("Database", "Could not save Brkt3 settings", error)
                onWriteFailed("Could not save settings")
            }
    }

    fun saveBrktBot(settings: BrktBotSettings): Task<Void> =
        firestore.document("config/brktBotSettings").set(settings.toMap())
            .addOnFailureListener { error ->
                Log.w("Database", "Could not save Brkt3 Bot settings", error)
                onWriteFailed("Could not save bot settings")
            }

    /** Submits the bot settings write synchronously and returns true unless Firestore explicitly rejects it. */
    suspend fun saveBrktBotAwait(settings: BrktBotSettings): Boolean {
        val task = saveBrktBot(settings)
        return try {
            task.await()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Failure logging and UI callback are already handled by addOnFailureListener.
            false
        }
    }

    /** Uses partial update(enabled=false) to trigger the emergency off bypass in firestore.rules. */
    fun emergencyDisableBrktBot(fallback: BrktBotSettings) {
        firestore.document("config/brktBotSettings").update("enabled", false)
            .addOnFailureListener { error ->
                Log.w("Database", "Emergency disable update failed, retrying full set", error)
                saveBrktBot(fallback.copy(enabled = false))
            }
    }

    /** Enqueues a unique UUID action stamped with serverTimestamp and statusObservedAt for offline-safe TTL. */
    fun sendBrktBotAction(
        action: BotActionKind,
        mode: BotMode,
        statusObservedAt: Long,
        symbol: String? = null,
        tradeId: String? = null,
        expectedLockAt: Long? = null,
        expectedDemoEpoch: Int? = null,
    ) {
        val requestId = UUID.randomUUID().toString()
        val payload = buildMap<String, Any> {
            put("requestId", requestId)
            put("action", action.name)
            put("mode", mode.name)
            put("statusObservedAt", statusObservedAt)
            put("at", FieldValue.serverTimestamp())
            if (symbol != null) put("symbol", symbol)
            if (tradeId != null) put("tradeId", tradeId)
            if (expectedLockAt != null) put("expectedLockAt", expectedLockAt)
            if (expectedDemoEpoch != null) put("expectedDemoEpoch", expectedDemoEpoch)
        }
        firestore.document("brktBotActions/$requestId").set(payload)
            .addOnFailureListener { error ->
                Log.w("Database", "Could not queue bot action $action", error)
                onWriteFailed("Could not send bot action")
            }
    }

    fun saveWatched(symbols: List<String>) {
        firestore.document("config/watchlist").set(mapOf("symbols" to symbols))
    }

    fun saveBrktWatched(symbols: List<String>) {
        firestore.document("config/brktWatchlist").set(mapOf("symbols" to symbols))
    }

    fun requestScan() = request("rescan")
    fun requestTest() = request("test")
    fun requestBrktTest() = request("testBrkt")

    private fun request(name: String) {
        firestore.document("requests/$name").set(mapOf("at" to FieldValue.serverTimestamp()))
    }

    /** Tells the server where to send alerts. */
    fun saveDevice(id: String, token: String) {
        firestore.document("devices/$id").set(mapOf("token" to token, "updatedAt" to FieldValue.serverTimestamp()))
    }

    private fun <T> document(path: String, convert: (Map<String, Any>) -> T): Flow<Read<T>> = callbackFlow {
        var sentMissing = false
        var lastData: Map<String, Any>? = null
        // Include metadata changes so a missing document emits Read(null) once the server confirms isFromCache = false.
        val listener = firestore.document(path).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) {
                refused(error)
            } else if (snapshot != null) {
                val data = snapshot.data
                // A missing document in the phone's copy only means that it was never downloaded.
                if (data != null) {
                    sentMissing = false
                    if (data != lastData) {
                        lastData = data
                        read(path, data, convert)?.let { trySend(Read(it)) }
                    }
                } else if (!snapshot.metadata.isFromCache && !sentMissing) {
                    lastData = null
                    sentMissing = true
                    trySend(Read(null))
                }
            }
        }
        awaitClose { listener.remove() }
    }

    /** A document from another version of the server must not stop the app. */
    private fun <T> read(path: String, data: Map<String, Any>?, convert: (Map<String, Any>) -> T): T? = try {
        data?.let(convert)
    } catch (error: RuntimeException) {
        Log.e("Database", "Could not read $path", error)
        null
    }

    private fun refused(error: FirebaseFirestoreException) {
        if (error.code == Code.PERMISSION_DENIED || error.code == Code.UNAUTHENTICATED) onRefused()
        else Log.w("Database", "Firestore stopped listening", error)
    }

    private companion object {
        const val ALERTS = 100L
        const val SCAN_PROGRESS = "scan/progress"
    }
}
