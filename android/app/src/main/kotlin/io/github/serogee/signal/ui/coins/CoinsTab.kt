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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.signal.SignalApp
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.MAX_WATCHED
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Settings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The coins, what the owner chose for them, and which one is open. */
@Stable
class CoinsState(
    val app: SignalApp,
    symbol: MutableState<String?>,
    newPanel: (onClosed: () -> Unit) -> PanelState,
) {
    /** The open coin, until its panel has closed. */
    var opened by symbol
        private set

    /** The coin under a finger. Its chart starts to load before the panel opens. */
    var touched by mutableStateOf<String?>(null)
    val panel = newPanel { opened = null }

    var live by mutableStateOf<Read<Live>?>(null)
    var settings by mutableStateOf<Read<Settings>?>(null)
    var watched by mutableStateOf<Read<List<String>>?>(null)
    val muted get() = settings?.value?.muted.orEmpty()

    fun open(symbol: String) {
        opened = symbol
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

    /** Does nothing until the settings were read, because it writes all of them. */
    fun toggleMuted(symbol: String) {
        val old = (settings ?: return).value ?: Settings()
        app.database.save(old.copy(muted = if (symbol in old.muted) old.muted - symbol else old.muted + symbol))
    }

    /** False when the list is full. */
    fun toggleWatched(symbol: String): Boolean {
        val old = (watched ?: return true).value.orEmpty()
        if (symbol !in old && old.size >= MAX_WATCHED) return false
        app.database.saveWatched(if (symbol in old) old - symbol else old + symbol)
        return true
    }
}

@Composable
fun rememberCoins(app: SignalApp): CoinsState {
    val scope = rememberCoroutineScope()
    val symbol = rememberSaveable { mutableStateOf<String?>(null) }
    val state = remember { CoinsState(app, symbol) { PanelState(scope, it) } }
    state.live = app.database.live.collectAsStateWithLifecycle(null).value
    state.settings = app.database.settings.collectAsStateWithLifecycle(null).value
    state.watched = app.database.watched.collectAsStateWithLifecycle(null).value
    return state
}

/** A coin that the server has not checked yet. */
private fun newCoin(symbol: String) = Coin(
    symbol, Kind.WATCHED, CoinStatus.LOADING, null, 0.0, 0.0, 0.0, 0.0, 0, emptyList(), null, 0,
)

/** The server takes up to a minute to follow a change of the watched coins, so the list applies it at once. */
fun withWatched(coins: List<Coin>, watched: List<String>?): List<Coin> {
    if (watched == null) return coins
    val shown = coins.filter { it.kind != Kind.WATCHED || it.symbol in watched }
    val known = shown.map { it.symbol }.toSet()
    return shown + watched.filter { it !in known }.map(::newCoin)
}

@Composable
fun CoinsTab(state: CoinsState, now: Long, onAdd: () -> Unit) {
    val live = state.live?.let { read ->
        Read(read.value?.copy(coins = state.listed.orEmpty()))
    }
    CoinsScreen(live, now, state.muted, { state.touched = it?.symbol }, { state.open(it.symbol) }, onAdd)
}

/** Loads the open coin, or the one under a finger, and shows it in the panel. */
@Composable
fun CoinPanelHost(state: CoinsState, now: Long) {
    val density = LocalDensity.current.density
    var height by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().onSizeChanged { height = it.height / density })
    // After Android closed the app in the background, the coin that was open comes back.
    LaunchedEffect(Unit) { state.opened?.let(state::open) }
    val symbol = state.opened ?: state.touched ?: return
    val live = state.live?.value ?: return
    key(symbol) { OpenCoin(state, symbol, live, now, height) }
}

@Composable
private fun OpenCoin(state: CoinsState, symbol: String, live: Live, now: Long, height: Float) {
    val context = LocalContext.current
    val panel = state.panel
    // A coin that leaves the list stays as it was until its panel closes.
    val last = remember { mutableStateOf(newCoin(symbol)) }
    val coin = live.coins.find { it.symbol == symbol } ?: last.value
    SideEffect { last.value = coin }
    val view = rememberCoinView(state.app, coin, live, now)
    if (state.opened == null || height == 0f) return
    SideEffect { panel.resize(height, coin.hasOrder) }
    BackHandler { panel.go(if (panel.place == Place.FULL) Place.PREVIEW else Place.CLOSED) }
    val actions = CoinActions(
        onBell = { state.toggleMuted(symbol) },
        onStar = {
            if (!state.toggleWatched(symbol)) {
                Toast.makeText(context, "You can watch up to $MAX_WATCHED coins", Toast.LENGTH_SHORT).show()
            }
        },
        onCopy = { context.copy(it) },
        onBinance = { context.browse("https://www.binance.com/en/futures/$symbol") },
        onTradingView = { context.browse("https://www.tradingview.com/chart/?symbol=BINANCE:$symbol.P") },
    )
    CoinPanel(panel, view, symbol in state.muted, symbol in state.watched?.value.orEmpty(), actions)
}

/** Follows the candles, lines, and history of one coin for as long as it is on screen. */
@Composable
private fun rememberCoinView(app: SignalApp, coin: Coin, live: Live, now: Long): CoinView {
    val lines = if (coin.chart == 0) null else key(coin.chart) {
        remember { app.database.charts(coin.chart) }.collectAsStateWithLifecycle(null).value?.value?.get(coin.symbol)
    }
    val history = remember { app.database.history(coin.symbol) }.collectAsStateWithLifecycle(null).value
    val candles = rememberCandles(app, coin.symbol, live.current)
    val biggerCandles = rememberCandles(app, coin.symbol, live.bigger)
    val chart = remember(candles, lines) { candles?.let { ChartData(it, lines?.current) } }
    val biggerChart = remember(biggerCandles, lines) { biggerCandles?.let { ChartData(it, lines?.bigger) } }
    // The price of the open candle is newer than that of the last check, unless it is an old copy.
    val price = candles?.lastOrNull()?.takeIf { it.openTime > live.checkedAt - 2 * 60_000 }?.close ?: coin.price
    return CoinView(coin, price, live.current, live.bigger, chart, biggerChart, history, now)
}

@Composable
private fun rememberCandles(app: SignalApp, symbol: String, interval: String): List<Candle>? = key(interval) {
    val saved = remember { app.candles.saved(symbol, interval) }
    val candles by remember { app.candles.follow(symbol, interval) }.collectAsStateWithLifecycle(saved)
    candles
}

fun Context.copy(text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Price", text))

fun Context.browse(url: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
} catch (_: ActivityNotFoundException) {
    Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show()
}
