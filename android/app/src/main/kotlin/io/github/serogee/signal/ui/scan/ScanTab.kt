package io.github.serogee.signal.ui.scan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.signal.SignalApp
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Scan
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.loadTickers
import io.github.serogee.signal.data.pickCoins
import io.github.serogee.signal.ui.brkt.BrktCoinsState
import io.github.serogee.signal.ui.coins.CoinsState

/** Applies the active strategy's volatility + volume-spike counts to the shared daily scan pool. */
fun Scan.forStrategy(strategy: Strategy, v5: Settings, brkt: BrktSettings): Scan {
    val picked = when (strategy) {
        Strategy.V5 -> pickCoins(coins, v5.spikeCoins, v5.volCoins)
        Strategy.BRKT -> pickCoins(coins, brkt.spikeCoins, brkt.volCoins)
    }
    return copy(picked = picked)
}

@Composable
fun ScanTab(
    app: SignalApp,
    strategy: Strategy,
    v5Settings: Settings,
    brktSettings: BrktSettings,
    coins: CoinsState,
    brktCoins: BrktCoinsState,
    onAdd: () -> Unit,
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) {
    val scan by app.database.scan.collectAsStateWithLifecycle(null)
    val scoped = scan?.let { Read(it.value?.forStrategy(strategy, v5Settings, brktSettings)) }
    ScanScreen(
        scan = scoped,
        rescan = app.rescan.state,
        onAdd = onAdd,
        onScan = app.rescan::start,
        onOpen = {
            if (strategy == Strategy.BRKT) brktCoins.open(it.coin.symbol, it)
            else coins.open(it.coin.symbol, it)
        },
        strategy = strategy,
        strategyActive = strategyActive,
        onSwitchStrategy = onSwitchStrategy,
        onBack = onBack,
    )
}

@Composable
fun AddCoinPage(
    app: SignalApp,
    strategy: Strategy,
    v5Settings: Settings,
    brktSettings: BrktSettings,
    coins: CoinsState,
    brktCoins: BrktCoinsState,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scan by app.database.scan.collectAsStateWithLifecycle(null)
    val read = scan ?: return
    val scoped = read.value?.forStrategy(strategy, v5Settings, brktSettings)
    val watched = if (strategy == Strategy.BRKT) brktCoins.watched?.value.orEmpty() else coins.watched?.value.orEmpty()
    AddCoinScreen(
        scoped,
        watched,
        load = { loadTickers() },
        onToggle = { symbol ->
            if (strategy == Strategy.BRKT) brktCoins.toggleWatched(symbol, context)
            else coins.toggleWatched(symbol, context)
        },
        onBack = onBack,
    )
}
