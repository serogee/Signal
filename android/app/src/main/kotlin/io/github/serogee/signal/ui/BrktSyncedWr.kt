package io.github.serogee.signal.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import io.github.serogee.signal.data.BrktBacktestData
import io.github.serogee.signal.data.BrktBacktestDelta
import io.github.serogee.signal.data.BrktCapMode
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktPreset
import io.github.serogee.signal.data.brktWholeWrPct
import io.github.serogee.signal.data.mergeBrktBacktest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Dispatcher used when decoding uncached Brkt3 backtest bundles for preset dropdown win rates. */
val LocalBacktestWrDispatcher = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.IO }

/**
 * Resolves live-synced Backtest win-rate percentages across all [BrktPreset] entries for [capMode] and [tier].
 * Computes synchronously on frame 0 from [BrktBacktestData.peek] when decoded (zero stale-map flash on tier
 * or cap changes), falls back to tier-aware standalone static rates while uncached bundles decode once in the
 * background, and merges [backtestDelta] identically to the Backtest hero card.
 */
@Composable
fun rememberSyncedWrMap(
    capMode: BrktCapMode,
    tier: BrktConfidenceTier,
    backtestDelta: BrktBacktestDelta?,
    dispatcher: CoroutineDispatcher = LocalBacktestWrDispatcher.current,
): Map<BrktPreset, Int> {
    val context = LocalContext.current
    var decodedVersion by remember { mutableIntStateOf(0) }
    val allCached = BrktPreset.entries.all { BrktBacktestData.peek(it, capMode) != null }
    LaunchedEffect(context, capMode, allCached, dispatcher) {
        if (!allCached) {
            withContext(dispatcher) {
                for (preset in BrktPreset.entries) {
                    if (BrktBacktestData.peek(preset, capMode) == null) {
                        runCatching { BrktBacktestData.load(context, preset, capMode) }
                    }
                }
            }
            decodedVersion++
        }
    }
    return remember(capMode, tier, backtestDelta, allCached, decodedVersion) {
        BrktPreset.entries.associateWith { preset ->
            val cached = BrktBacktestData.peek(preset, capMode)
            if (cached != null) {
                val stats = mergeBrktBacktest(cached, backtestDelta, preset).of(tier)
                if (stats.trades > 0) brktWholeWrPct(stats.winRate) else preset.staticWrPct(tier)
            } else {
                preset.staticWrPct(tier)
            }
        }
    }
}
