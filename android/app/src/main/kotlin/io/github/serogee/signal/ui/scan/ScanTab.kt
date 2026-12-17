package io.github.serogee.signal.ui.scan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.signal.SignalApp
import io.github.serogee.signal.data.loadTickers
import io.github.serogee.signal.ui.coins.CoinsState

@Composable
fun ScanTab(app: SignalApp, coins: CoinsState, onAdd: () -> Unit) {
    val scan by app.database.scan.collectAsStateWithLifecycle(null)
    ScanScreen(scan, app.rescan.state, onAdd, app.rescan::start) { coins.open(it.coin.symbol, it) }
}

@Composable
fun AddCoinPage(app: SignalApp, coins: CoinsState, onBack: () -> Unit) {
    val context = LocalContext.current
    val scan by app.database.scan.collectAsStateWithLifecycle(null)
    val read = scan ?: return
    AddCoinScreen(
        read.value,
        coins.watched?.value.orEmpty(),
        load = { loadTickers() },
        onToggle = { coins.toggleWatched(it, context) },
        onBack = onBack,
    )
}
