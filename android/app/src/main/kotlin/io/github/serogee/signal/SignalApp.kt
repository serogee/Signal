package io.github.serogee.signal

import android.app.Application
import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.core.content.edit
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import io.github.serogee.signal.alerts.AlertChannel
import io.github.serogee.signal.alerts.Notifier
import io.github.serogee.signal.alerts.OfflineAlert
import io.github.serogee.signal.alerts.OfflineCheck
import io.github.serogee.signal.data.Account
import io.github.serogee.signal.data.AccountState
import io.github.serogee.signal.data.BrktEnterNowMode
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.BrktOrderFormat
import io.github.serogee.signal.data.Candles
import io.github.serogee.signal.data.Database
import io.github.serogee.signal.data.FirebaseScans
import io.github.serogee.signal.data.GitHubUpdates
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Rescan
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.data.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

class SignalApp : Application() {
    /** For work that a closing screen must not stop. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val account by lazy { Account(FirebaseAuth.getInstance(), getSharedPreferences("account", MODE_PRIVATE)) }
    val candles = Candles()
    val database by lazy {
        Database(
            firestore = FirebaseFirestore.getInstance(),
            onRefused = { scope.launch { account.checkAccess() } },
            onWriteFailed = { message ->
                scope.launch { Toast.makeText(this@SignalApp, message, Toast.LENGTH_SHORT).show() }
            },
        )
    }
    val notifier by lazy {
        Notifier(this, getSharedPreferences("alerts", MODE_PRIVATE)) { brktLevelHints.value }
    }
    val offlineAlert by lazy { OfflineAlert(notifier, phone) }

    val updates by lazy {
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        Updates(version, scope, GitHubUpdates(this))
    }

    val rescan by lazy { Rescan(scope, FirebaseScans(this, database)) }

    /** The coin of an alert that was pressed, until the screen has opened it. */
    val pressedSymbol = MutableStateFlow<String?>(null)

    /** The strategy of an alert that was pressed, so tapping a Brkt alert switches directly to Brkt. */
    val pressedStrategy = MutableStateFlow<Strategy?>(null)

    /** What the owner chose on the screens of this phone. */
    val screen by lazy { getSharedPreferences("screen", MODE_PRIVATE) }

    /** Active strategy persisted across tabs and app restarts. */
    val strategy by lazy { MutableStateFlow(Strategy.of(screen.getString(STRATEGY_KEY, null))) }

    fun setStrategy(next: Strategy) {
        strategy.value = next
        screen.edit { putString(STRATEGY_KEY, next.key) }
    }

    /** Open-trade bar and move orientation across both V5 and Brkt, persisted on this phone. */
    val openDirection by lazy { MutableStateFlow(OpenDirection.of(screen.getString(OPEN_DIRECTION_KEY, null))) }

    fun setOpenDirection(next: OpenDirection) {
        openDirection.value = next
        screen.edit { putString(OPEN_DIRECTION_KEY, next.key) }
    }

    /** Phone-local clock preference (Local vs UTC) across live results, bot trades, past signals, and alerts. */
    val timeDisplay by lazy { MutableStateFlow(TimeDisplay.of(screen.getString(TIME_DISPLAY_KEY, null))) }

    fun setTimeDisplay(next: TimeDisplay) {
        timeDisplay.value = next
        screen.edit { putString(TIME_DISPLAY_KEY, next.key) }
    }

    /** Phone-local Brkt 30d/90d level hint visibility toggles. */
    val brktLevelHints by lazy {
        MutableStateFlow(
            BrktLevelHints(
                showSweep = screen.getBoolean(BRKT_HINT_SWEEP_KEY, true),
                showLower30d = screen.getBoolean(BRKT_HINT_LOW30_KEY, false),
            ),
        )
    }

    fun setBrktLevelHints(next: BrktLevelHints) {
        brktLevelHints.value = next
        screen.edit {
            putBoolean(BRKT_HINT_SWEEP_KEY, next.showSweep)
            putBoolean(BRKT_HINT_LOW30_KEY, next.showLower30d)
        }
    }

    /** Phone-local Brkt3 Coin Panel Stop/Target display format (Price, Offset, or ROI). */
    val brktOrderFormat by lazy {
        MutableStateFlow(BrktOrderFormat.of(screen.getString(BRKT_ORDER_FORMAT_KEY, null)))
    }

    fun setBrktOrderFormat(next: BrktOrderFormat) {
        brktOrderFormat.value = next
        screen.edit { putString(BRKT_ORDER_FORMAT_KEY, next.key) }
    }

    /** Phone-local setting controlling whether Enter now remembers Signal vs Chase TP/SL across coins (default Off). */
    val brktRememberEnterNow by lazy {
        MutableStateFlow(screen.getBoolean(BRKT_REMEMBER_ENTER_NOW_KEY, false))
    }

    fun setBrktRememberEnterNow(enabled: Boolean) {
        brktRememberEnterNow.value = enabled
        screen.edit { putBoolean(BRKT_REMEMBER_ENTER_NOW_KEY, enabled) }
        if (!enabled) setBrktSavedEnterNowMode(BrktEnterNowMode.SIGNAL_TPSL)
    }

    /** Phone-local remembered Enter now TP/SL mode, used only when [brktRememberEnterNow] is enabled. */
    val brktSavedEnterNowMode by lazy {
        MutableStateFlow(BrktEnterNowMode.of(screen.getString(BRKT_ENTER_NOW_MODE_KEY, null)))
    }

    fun setBrktSavedEnterNowMode(next: BrktEnterNowMode) {
        brktSavedEnterNowMode.value = next
        screen.edit { putString(BRKT_ENTER_NOW_MODE_KEY, next.key) }
    }

    /** Phone-local shared Results chart height (dp) synced across Curve, Bars, Heatmap, Preview, and Expanded. */
    val resultsChartHeightDp by lazy {
        MutableStateFlow(
            screen.getFloat(RESULTS_CHART_HEIGHT_KEY, DEFAULT_RESULTS_CHART_HEIGHT_DP)
                .coerceIn(MIN_RESULTS_CHART_HEIGHT_DP, MAX_RESULTS_CHART_HEIGHT_DP),
        )
    }

    fun setResultsChartHeightDp(next: Float) {
        val clamped = next.coerceIn(MIN_RESULTS_CHART_HEIGHT_DP, MAX_RESULTS_CHART_HEIGHT_DP)
        resultsChartHeightDp.value = clamped
        screen.edit { putFloat(RESULTS_CHART_HEIGHT_KEY, clamped) }
    }

    private val phone by lazy { getSharedPreferences("phone", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        AlertChannel.createAll(this)
    }

    /** Makes alerts reach this phone. Called each time the owner opens the app. */
    fun startAlerts() {
        OfflineCheck.schedule(this)
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener(::saveDevice)
            .addOnFailureListener { Log.w("SignalApp", "No address for alerts yet", it) }
    }

    fun saveDevice(token: String) {
        if (account.state.value != AccountState.Owner) return
        val id = phone.getString("id", null) ?: UUID.randomUUID().toString().also { phone.edit { putString("id", it) } }
        database.saveDevice(id, token)
    }

    private companion object {
        const val STRATEGY_KEY = "active_strategy"
        const val OPEN_DIRECTION_KEY = "open_direction"
        const val TIME_DISPLAY_KEY = "time_display"
        const val BRKT_HINT_SWEEP_KEY = "brkt_hint_sweep"
        const val BRKT_HINT_LOW30_KEY = "brkt_hint_low30"
        const val BRKT_ORDER_FORMAT_KEY = "brkt_order_format"
        const val BRKT_REMEMBER_ENTER_NOW_KEY = "brkt_remember_enter_now"
        const val BRKT_ENTER_NOW_MODE_KEY = "brkt_enter_now_mode"
        const val RESULTS_CHART_HEIGHT_KEY = "results_chart_height_dp"
        const val DEFAULT_RESULTS_CHART_HEIGHT_DP = 280f
        const val MIN_RESULTS_CHART_HEIGHT_DP = 180f
        const val MAX_RESULTS_CHART_HEIGHT_DP = 380f
    }
}

val Context.app get() = applicationContext as SignalApp
