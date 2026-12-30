package io.github.serogee.signal.ui.coins

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.signal.SignalApp
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.MAX_WATCHED
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.data.followPrices
import io.github.serogee.signal.data.with
import io.github.serogee.signal.ui.isOffline
import io.github.serogee.signal.ui.scan.Yesterday
import io.github.serogee.signal.ui.settings.SettingsState
import java.math.BigDecimal
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The coins, what the owner chose for them, and which one is open. */
@Stable
class CoinsState(
    val app: SignalApp,
    val settings: SettingsState,
    symbol: MutableState<String?>,
    yesterday: MutableState<Yesterday?>,
    newPanel: (onClosed: () -> Unit) -> PanelState,
) {
    /** The open coin, until its panel has closed. */
    var opened by symbol
        private set

    /** What the scan knows of the open coin, when it was opened there. */
    var yesterday by yesterday
        private set

    /** The coin under a finger. Its chart starts to load before the panel opens. */
    var touched by mutableStateOf<String?>(null)
    val panel = newPanel { opened = null }

    /** What the rows show. The phone keeps it for the next time. */
    var view by mutableStateOf(RowView.entries.find { it.name == app.screen.getString("rows", null) } ?: RowView.Mixed)
        private set

    var live by mutableStateOf<Read<Live>?>(null)
    var watched by mutableStateOf<Read<List<String>>?>(null)
    val muted get() = settings.value?.muted.orEmpty()

    fun nextView() {
        view = view.next
        app.screen.edit { putString("rows", view.name) }
    }

    fun open(symbol: String, yesterday: Yesterday? = null) {
        opened = symbol
        this.yesterday = yesterday
        panel.go(Place.PREVIEW)
    }

    /** The coins to show, with the latest change of the watched coins. */
    val listed get() = live?.value?.let { withWatched(it.coins, watched?.value) }

    /**
     * Opens the coin of an alert. Just after the app started, the phone's copy of the list can be older than the alert.
     * A coin that has left the list since then does not open.
     */
    suspend fun openOnceListed(symbol: String) {
        val found = withTimeoutOrNull(5_000) {
            snapshotFlow { listed?.any { it.symbol == symbol } == true }.first { it }
        }
        if (found != null) open(symbol)
    }

    fun toggleMuted(symbol: String) =
        settings.change { it.copy(muted = if (symbol in it.muted) it.muted - symbol else it.muted + symbol) }

    /** Does nothing until the list was read, because it writes all of it. */
    fun toggleWatched(symbol: String, context: Context) {
        val old = (watched ?: return).value.orEmpty()
        if (symbol in old || old.size < MAX_WATCHED) {
            app.database.saveWatched(if (symbol in old) old - symbol else old + symbol)
        } else {
            Toast.makeText(context, "You can watch up to $MAX_WATCHED coins", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun rememberCoins(app: SignalApp, settings: SettingsState): CoinsState {
    val scope = rememberCoroutineScope()
    val symbol = rememberSaveable { mutableStateOf<String?>(null) }
    val yesterday = rememberSaveable { mutableStateOf<Yesterday?>(null) }
    val state = remember { CoinsState(app, settings, symbol, yesterday) { PanelState(scope, it) } }
    state.live = app.database.live.collectAsStateWithLifecycle(null).value
    state.watched = app.database.watched.collectAsStateWithLifecycle(null).value
    return state
}

/** A coin that the server has not checked yet. */
private fun newCoin(symbol: String) = Coin(
    symbol, Kind.WATCHED, CoinStatus.LOADING, null, 0.0, 0.0, 0.0, 0.0, 0, emptyList(), null, 0,
)

/** The digits after the point that the prices of these candles have. */
fun decimalsOf(candles: List<Candle>): Int =
    candles.maxOfOrNull { BigDecimal.valueOf(it.close).stripTrailingZeros().scale() }?.coerceAtLeast(0) ?: 0

/** The server takes up to a minute to follow a change of the watched coins, so the list applies it at once. */
fun withWatched(coins: List<Coin>, watched: List<String>?): List<Coin> {
    if (watched == null) return coins
    val shown = coins.filter { it.kind != Kind.WATCHED || it.symbol in watched }
    val known = shown.map { it.symbol }.toSet()
    return shown + watched.filter { it !in known }.map(::newCoin)
}

/** The coins under Watched coins, in the order they were added. They include the watched coins of today's list. */
fun watchedCoins(coins: List<Coin>, watched: List<String>): List<Coin> =
    coins.filter { it.kind == Kind.WATCHED || it.symbol in watched }.sortedBy { watched.indexOf(it.symbol) }

@Composable
fun CoinsTab(
    state: CoinsState,
    now: Long,
    onAdd: () -> Unit,
    onScan: (() -> Unit)? = null,
    openDirection: OpenDirection = OpenDirection.ENTRY,
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
) {
    // The rows of an offline server keep the prices of its last check, so that the whole row is from the same time.
    val follows = state.live?.value?.let { !isOffline(it.checkedAt, now) } == true
    val prices = if (follows) remember { followPrices() }.collectAsStateWithLifecycle(null).value else null
    val live = state.live?.let { read ->
        Read(read.value?.copy(coins = state.listed.orEmpty())?.with(prices))
    }
    val watched = state.watched?.value.orEmpty()
    CoinsScreen(
        live,
        now,
        watched,
        state.muted,
        state.view,
        state::nextView,
        { state.touched = it?.symbol },
        { state.open(it.symbol) },
        onAdd,
        onScan = onScan,
        openDirection = openDirection,
        strategyActive = strategyActive,
        onSwitchStrategy = onSwitchStrategy,
    )
}

/** Loads the open coin, or the one under a finger, and shows it in the panel. */
@Composable
fun CoinPanelHost(state: CoinsState, now: Long, timeDisplay: TimeDisplay = TimeDisplay.LOCAL) {
    val density = LocalDensity.current.density
    var height by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().onSizeChanged { height = it.height / density })
    // After Android closed the app in the background, the coin that was open comes back.
    LaunchedEffect(Unit) { if (state.opened != null) state.panel.go(Place.PREVIEW) }
    val symbol = state.opened ?: state.touched ?: return
    val live = state.live?.value ?: return
    key(symbol) { OpenCoin(state, symbol, live, now, height, timeDisplay) }
}

@Composable
private fun OpenCoin(
    state: CoinsState,
    symbol: String,
    live: Live,
    now: Long,
    height: Float,
    timeDisplay: TimeDisplay,
) {
    val context = LocalContext.current
    val panel = state.panel
    val yesterday = state.yesterday.takeIf { state.opened != null }
    // A coin that leaves the list stays as it was until its panel closes. One of Scan goes back to the scan's numbers.
    val last = remember { mutableStateOf(newCoin(symbol)) }
    val found = (if (yesterday == null) live.coins else state.listed.orEmpty()).find { it.symbol == symbol }
    val coin = found ?: if (yesterday == null) last.value else newCoin(symbol)
    SideEffect { last.value = coin }
    val view = rememberCoinView(state.app, coin, live, now, yesterday.takeIf { coin.mini == null })
        .copy(
            followed = yesterday == null || found != null || yesterday.picked,
            settings = state.settings.value,
            isFresh = found != null && !isOffline(live.checkedAt, now),
            timeDisplay = timeDisplay,
        )
    if (state.opened == null || height == 0f) return
    SideEffect { panel.resize(height, view.previewHeight) }
    BackHandler { panel.go(if (panel.place == Place.FULL) Place.PREVIEW else Place.CLOSED) }
    val actions = CoinActions(
        onBell = { state.toggleMuted(symbol) },
        onStar = { state.toggleWatched(symbol, context) },
        onCopy = { context.copy(it) },
        onBinance = { context.openBinance(symbol) },
        onTradingView = { context.browse("https://www.tradingview.com/chart/?symbol=BINANCE:$symbol.P") },
    )
    CoinPanel(
        panel = panel,
        view = view,
        muted = symbol in state.muted,
        watched = symbol in state.watched?.value.orEmpty(),
        actions = actions,
        loadSnapshotCandles = { sym, interval, start, end -> state.app.candles.loadRange(sym, interval, start, end) },
    )
}

/** Follows the candles, lines, and history of one coin for as long as it is on screen. */
@Composable
private fun rememberCoinView(app: SignalApp, coin: Coin, live: Live, now: Long, yesterday: Yesterday?): CoinView {
    val lines = if (coin.chart == 0) null else key(coin.chart) {
        remember { app.database.charts(coin.chart) }.collectAsStateWithLifecycle(null).value?.value?.get(coin.symbol)
    }
    // The server counts only the signals of the coins that it checks.
    val history = if (yesterday != null) null else {
        remember { app.database.history(coin.symbol) }.collectAsStateWithLifecycle(null).value
    }
    val candles = rememberCandles(app, coin.symbol, live.current)
    val biggerCandles = rememberCandles(app, coin.symbol, live.bigger)
    val chart = remember(candles, lines) { candles?.let { ChartData(it, lines?.current) } }
    val biggerChart = remember(biggerCandles, lines) { biggerCandles?.let { ChartData(it, lines?.bigger) } }
    // The price of the open candle is newer than that of the last check, unless it is an old copy.
    val price = candles?.lastOrNull()?.takeIf { it.openTime > live.checkedAt - 2 * 60_000 }?.close ?: coin.price
    // The server has not told the digits of a new coin yet.
    val isNew = coin.status == CoinStatus.LOADING && coin.decimals == 0
    val digits = remember(candles, isNew) { if (isNew) decimalsOf(candles.orEmpty()) else 0 }
    val shown = if (isNew) coin.copy(decimals = digits) else coin
    return CoinView(shown, price, live.current, live.bigger, chart, biggerChart, history, now, yesterday = yesterday)
}

@Composable
private fun rememberCandles(app: SignalApp, symbol: String, interval: String): List<Candle>? = key(interval) {
    val saved = remember { app.candles.saved(symbol, interval) }
    val candles by remember { app.candles.follow(symbol, interval) }.collectAsStateWithLifecycle(saved)
    candles
}

fun Context.copy(text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Price", text))

/** Opens the chart in the Binance app, which does not accept links of the Binance website. */
fun Context.openBinance(symbol: String) = try {
    val chart = Uri.parse("bnc://app.binance.com/markets/marketsDetail?at=futures&symbol=$symbol")
    startActivity(Intent(Intent.ACTION_VIEW, chart).setPackage("com.binance.dev").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
} catch (_: ActivityNotFoundException) {
    browse("https://www.binance.com/en/futures/$symbol")
}

fun Context.browse(url: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
} catch (_: ActivityNotFoundException) {
    Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show()
}
