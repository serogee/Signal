package io.github.serogee.signal.ui.scan

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.signal.SignalApp
import io.github.serogee.signal.data.loadTickers
import io.github.serogee.signal.ui.coins.CoinsState
import kotlinx.coroutines.delay

/** The server looks for a request every minute, and then reads every coin. */
private const val PATIENCE = 3 * 60_000L

@Composable
fun ScanTab(app: SignalApp, onAdd: () -> Unit) {
    val context = LocalContext.current
    val scan by app.database.scan.collectAsStateWithLifecycle(null)
    val time = scan?.value?.time
    // The time of the list that was on screen when the owner asked for a new one.
    var replacing by remember { mutableStateOf<Long?>(null) }
    val scanning = replacing != null
    LaunchedEffect(time) { if (time != replacing) replacing = null }
    LaunchedEffect(scanning) {
        if (!scanning) return@LaunchedEffect
        delay(PATIENCE)
        replacing = null
        Toast.makeText(context, "The server did not answer", Toast.LENGTH_SHORT).show()
    }
    ScanScreen(scan, scanning, onAdd) {
        if (!scanning) app.database.requestScan()
        replacing = time ?: 0
    }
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
