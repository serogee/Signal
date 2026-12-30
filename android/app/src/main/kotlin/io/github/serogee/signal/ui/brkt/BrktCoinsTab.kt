package io.github.serogee.signal.ui.brkt

import android.content.Context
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
import androidx.compose.runtime.mutableIntStateOf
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
import io.github.serogee.signal.data.BotOpenPosition
import io.github.serogee.signal.data.BrktCoin
import io.github.serogee.signal.data.BrktEnterNowMode
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.BrktLive
import io.github.serogee.signal.data.BrktOrderFormat
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.MAX_WATCHED
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.data.followPrices
import io.github.serogee.signal.data.with
import io.github.serogee.signal.ui.coins.CoinActions
import io.github.serogee.signal.ui.coins.PanelState
import io.github.serogee.signal.ui.coins.Place
import io.github.serogee.signal.ui.coins.browse
import io.github.serogee.signal.ui.coins.copy
import io.github.serogee.signal.ui.coins.decimalsOf
import io.github.serogee.signal.ui.coins.openBinance
import io.github.serogee.signal.ui.isOffline
import io.github.serogee.signal.ui.scan.Yesterday
import io.github.serogee.signal.ui.settings.BrktSettingsState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val LEVERAGE_KEY = "brkt_leverage"
private const val ROWS_KEY = "brkt_rows"
private const val DEFAULT_LEVERAGE = 5

/** Isolated state for the Brkt Coins tab, watchlist, leverage calculator preference, and open coin sheet. */
@Stable
class BrktCoinsState(
    val app: SignalApp,
    val settings: BrktSettingsState,
    symbol: MutableState<String?>,
    yesterday: MutableState<Yesterday?>,
    newPanel: (onClosed: () -> Unit) -> PanelState,
) {
    var opened by symbol
        private set

    var yesterday by yesterday
        private set

    var touched by mutableStateOf<String?>(null)
    val panel = newPanel { opened = null }

    var live by mutableStateOf<Read<BrktLive>?>(null)
    var watched by mutableStateOf<Read<List<String>>?>(null)

    var view by mutableStateOf(
        BrktRowView.entries.find { it.name == app.screen.getString(ROWS_KEY, null) } ?: BrktRowView.TpSl,
    )
        private set

    var leverage by mutableIntStateOf(
        app.screen.getInt(LEVERAGE_KEY, DEFAULT_LEVERAGE).takeIf { it in BRKT_LEVERAGE_STEPS } ?: DEFAULT_LEVERAGE,
    )
        private set

    val muted get() = settings.value?.muted.orEmpty()

    val listed get() = live?.value?.let { withBrktWatched(it.coins, watched?.value) }

    fun toggleView() {
        view = view.next
        app.screen.edit { putString(ROWS_KEY, view.name) }
    }

    fun changeLeverage(next: Int) {
        if (next !in BRKT_LEVERAGE_STEPS) return
        leverage = next
        app.screen.edit { putInt(LEVERAGE_KEY, next) }
    }

    fun open(symbol: String, yesterday: Yesterday? = null) {
        opened = symbol
        this.yesterday = yesterday
        panel.go(Place.PREVIEW)
    }

    suspend fun openOnceListed(symbol: String) {
        val found = withTimeoutOrNull(5_000) {
            snapshotFlow { listed?.any { it.symbol == symbol } == true }.first { it }
        }
        if (found != null) open(symbol)
    }

    fun toggleMuted(symbol: String) =
        settings.change { it.copy(muted = if (symbol in it.muted) it.muted - symbol else it.muted + symbol) }

    fun toggleWatched(symbol: String, context: Context) {
        val old = (watched ?: return).value.orEmpty()
        if (symbol in old || old.size < MAX_WATCHED) {
            app.database.saveBrktWatched(if (symbol in old) old - symbol else old + symbol)
        } else {
            Toast.makeText(context, "You can watch up to $MAX_WATCHED coins", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun rememberBrktCoins(app: SignalApp, settings: BrktSettingsState): BrktCoinsState {
    val scope = rememberCoroutineScope()
    val symbol = rememberSaveable { mutableStateOf<String?>(null) }
    val yesterday = rememberSaveable { mutableStateOf<Yesterday?>(null) }
    val state = remember { BrktCoinsState(app, settings, symbol, yesterday) { PanelState(scope, it) } }
    state.live = app.database.brktLive.collectAsStateWithLifecycle(null).value
    state.watched = app.database.brktWatched.collectAsStateWithLifecycle(null).value
    return state
}

private fun newBrktCoin(symbol: String) = BrktCoin(
    symbol = symbol,
    kind = Kind.WATCHED,
    status = BrktStatus.LOADING,
    side = null,
    price = 0.0,
    prevHigh = 0.0,
    prevLow = 0.0,
    atrSlPct = 0.0,
    slPct = 0.0,
    tpPct = 0.0,
    posUsd = 0.0,
    entry = 0.0,
    stopLoss = 0.0,
    takeProfit = 0.0,
    openedAt = null,
    decimals = 0,
    tick = 0.0,
    chart = 0,
)

fun withBrktWatched(coins: List<BrktCoin>, watched: List<String>?): List<BrktCoin> {
    if (watched == null) return coins
    val shown = coins.filter { it.kind != Kind.WATCHED || it.symbol in watched }
    val known = shown.map { it.symbol }.toSet()
    return shown + watched.filter { it !in known }.map(::newBrktCoin)
}

@Composable
fun BrktCoinsTab(
    state: BrktCoinsState,
    now: Long,
    onAdd: () -> Unit,
    onScan: (() -> Unit)? = null,
    openDirection: OpenDirection = OpenDirection.ENTRY,
    levelHints: BrktLevelHints = BrktLevelHints(),
    timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
) {
    val follows = state.live?.value?.let { !isOffline(it.checkedAt, now) } == true
    val prices = if (follows) remember { followPrices() }.collectAsStateWithLifecycle(null).value else null
    val live = state.live?.let { read ->
        Read(read.value?.copy(coins = state.listed.orEmpty())?.with(prices))
    }
    val watched = state.watched?.value.orEmpty()
    BrktCoinsScreen(
        live = live,
        now = now,
        watched = watched,
        muted = state.muted,
        onTouch = { state.touched = it?.symbol },
        onOpen = { state.open(it.symbol) },
        onAdd = onAdd,
        onScan = onScan,
        view = state.view,
        onView = state::toggleView,
        openDirection = openDirection,
        levelHints = levelHints,
        timeDisplay = timeDisplay,
        strategyActive = strategyActive,
        onSwitchStrategy = onSwitchStrategy,
    )
}

@Composable
fun BrktCoinPanelHost(
    state: BrktCoinsState,
    now: Long,
    openDirection: OpenDirection = OpenDirection.ENTRY,
    levelHints: BrktLevelHints = BrktLevelHints(),
    orderFormat: BrktOrderFormat = BrktOrderFormat.PRICE,
    onOrderFormat: (BrktOrderFormat) -> Unit = {},
    rememberEnterNow: Boolean = false,
    savedEnterNowMode: BrktEnterNowMode = BrktEnterNowMode.SIGNAL_TPSL,
    onSaveEnterNowMode: (BrktEnterNowMode) -> Unit = {},
    botPositions: List<BotOpenPosition> = emptyList(),
    timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
) {
    val density = LocalDensity.current.density
    var height by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().onSizeChanged { height = it.height / density })
    LaunchedEffect(Unit) { if (state.opened != null) state.panel.go(Place.PREVIEW) }
    val symbol = state.opened ?: state.touched ?: return
    val live = state.live?.value ?: return
    key(symbol) {
        OpenBrktCoin(
            state = state,
            symbol = symbol,
            live = live,
            now = now,
            height = height,
            openDirection = openDirection,
            levelHints = levelHints,
            orderFormat = orderFormat,
            onOrderFormat = onOrderFormat,
            rememberEnterNow = rememberEnterNow,
            savedEnterNowMode = savedEnterNowMode,
            onSaveEnterNowMode = onSaveEnterNowMode,
            botPosition = botPositions.find { it.symbol == symbol },
            timeDisplay = timeDisplay,
        )
    }
}

@Composable
private fun OpenBrktCoin(
    state: BrktCoinsState,
    symbol: String,
    live: BrktLive,
    now: Long,
    height: Float,
    openDirection: OpenDirection,
    levelHints: BrktLevelHints,
    orderFormat: BrktOrderFormat,
    onOrderFormat: (BrktOrderFormat) -> Unit,
    rememberEnterNow: Boolean,
    savedEnterNowMode: BrktEnterNowMode,
    onSaveEnterNowMode: (BrktEnterNowMode) -> Unit,
    botPosition: BotOpenPosition?,
    timeDisplay: TimeDisplay,
) {
    val context = LocalContext.current
    val panel = state.panel
    val yesterday = state.yesterday.takeIf { state.opened != null }
    val last = remember { mutableStateOf(newBrktCoin(symbol)) }
    val found = (if (yesterday == null) live.coins else state.listed.orEmpty()).find { it.symbol == symbol }
    val coin = found ?: if (yesterday == null) last.value else newBrktCoin(symbol)
    SideEffect { last.value = coin }
    val view = rememberBrktCoinView(
        app = state.app,
        coin = coin,
        live = live,
        now = now,
        settings = state.settings.value ?: BrktSettings(),
        yesterday = yesterday.takeIf { coin.status == BrktStatus.LOADING && found == null },
    ).copy(
        followed = yesterday == null || found != null || yesterday.picked,
        isFresh = found != null && !isOffline(live.checkedAt, now),
        openDirection = openDirection,
        levelHints = levelHints,
        botPosition = botPosition,
        timeDisplay = timeDisplay,
    )
    if (state.opened == null || height == 0f) return
    var enterNowActive by remember(symbol) { mutableStateOf(false) }
    var measuredPreviewHeight by remember(symbol) { mutableStateOf<Float?>(null) }
    SideEffect { panel.resize(height, measuredPreviewHeight ?: view.previewHeightFor(enterNowActive)) }
    BackHandler { panel.go(if (panel.place == Place.FULL) Place.PREVIEW else Place.CLOSED) }
    val actions = CoinActions(
        onBell = { state.toggleMuted(symbol) },
        onStar = { state.toggleWatched(symbol, context) },
        onCopy = { context.copy(it) },
        onBinance = { context.openBinance(symbol) },
        onTradingView = { context.browse("https://www.tradingview.com/chart/?symbol=BINANCE:$symbol.P") },
    )
    BrktCoinPanel(
        panel = panel,
        view = view,
        muted = symbol in state.muted,
        watched = symbol in state.watched?.value.orEmpty(),
        leverage = state.leverage,
        onLeverage = state::changeLeverage,
        actions = actions,
        orderFormat = orderFormat,
        onOrderFormat = onOrderFormat,
        rememberEnterNow = rememberEnterNow,
        savedEnterNowMode = savedEnterNowMode,
        onSaveEnterNowMode = onSaveEnterNowMode,
        onEnterNowChanged = { enterNowActive = it },
        onPreviewHeightChanged = { measuredPreviewHeight = it },
        loadSnapshotCandles = { sym, start, end -> state.app.candles.loadRange(sym, "1h", start, end) },
    )
}

@Composable
private fun rememberBrktCoinView(
    app: SignalApp,
    coin: BrktCoin,
    live: BrktLive,
    now: Long,
    settings: BrktSettings,
    yesterday: Yesterday?,
): BrktCoinView {
    val storedCharts = if (coin.chart == 0) null else key(coin.chart) {
        remember { app.database.brktCharts(coin.chart) }.collectAsStateWithLifecycle(null).value?.value?.get(coin.symbol)
    }
    val history = if (yesterday != null) null else {
        remember { app.database.brktHistory(coin.symbol) }.collectAsStateWithLifecycle(null).value
    }
    val results = if (yesterday != null) null else {
        remember { app.database.brktResults }.collectAsStateWithLifecycle(null).value?.value
    }
    val backtestDelta = if (yesterday != null) null else {
        remember(settings.capMode) { app.database.brktBacktestDelta(settings.capMode) }
            .collectAsStateWithLifecycle(null).value?.value
    }
    val liveH1 = rememberBrktCandles(app, coin.symbol, "1h")
    val liveD1 = rememberBrktCandles(app, coin.symbol, "1d")
    val h1Candles = remember(liveH1, storedCharts) {
        when {
            !liveH1.isNullOrEmpty() -> liveH1
            storedCharts != null -> storedCharts.h1.toCandles()
            else -> liveH1
        }
    }
    val d1Candles = remember(liveD1, storedCharts) {
        when {
            !liveD1.isNullOrEmpty() -> liveD1
            storedCharts != null -> storedCharts.d1.toCandles()
            else -> liveD1
        }
    }
    val price = liveBrktPrice(
        liveH1 = liveH1,
        fetchedAt = app.candles.savedAt(coin.symbol, "1h"),
        checkedAt = live.checkedAt,
        fallback = coin.price,
    )
    val isNew = coin.status == BrktStatus.LOADING && coin.decimals == 0
    val digits = remember(h1Candles, isNew) { if (isNew) decimalsOf(h1Candles.orEmpty()) else 0 }
    val shown = if (isNew) coin.copy(decimals = digits) else coin
    return BrktCoinView(
        coin = shown,
        price = price,
        h1Candles = h1Candles,
        d1Candles = d1Candles,
        history = history,
        results = results,
        backtestDelta = backtestDelta,
        now = now,
        settings = settings,
        yesterday = yesterday,
    )
}

/**
 * Picks the live 1h Binance candle close when the last direct fetch succeeded within 2 minutes of [checkedAt]
 * and the candle belongs to the current hour (plus a 2m rollover grace), falling back to the Firestore snapshot
 * price whenever direct Binance polling is offline or stale.
 */
internal fun liveBrktPrice(
    liveH1: List<Candle>?,
    fetchedAt: Long?,
    checkedAt: Long,
    fallback: Double,
): Double {
    if (fetchedAt == null || fetchedAt < checkedAt - 2 * 60_000L) return fallback
    return liveH1?.lastOrNull()
        ?.takeIf { it.openTime > checkedAt - 3_600_000L - 2 * 60_000L }
        ?.close ?: fallback
}

@Composable
private fun rememberBrktCandles(app: SignalApp, symbol: String, interval: String): List<Candle>? = key(interval) {
    val saved = remember { app.candles.saved(symbol, interval) }
    val candles by remember { app.candles.follow(symbol, interval) }.collectAsStateWithLifecycle(saved)
    candles
}
