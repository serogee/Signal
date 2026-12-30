package io.github.serogee.signal.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import io.github.serogee.signal.data.BrktBacktestData
import io.github.serogee.signal.data.BrktBacktestDelta
import io.github.serogee.signal.data.BrktCapMode
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktPreset
import io.github.serogee.signal.data.brktSyncedWrPct
import io.github.serogee.signal.data.brktWholeWrPct
import io.github.serogee.signal.data.mergeBrktBacktest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Dispatcher used when decoding uncached Brkt3 backtest bundles for preset dropdown win rates. */
val LocalBacktestWrDispatcher = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.IO }

/**
 * Resolves live-synced Backtest win-rate percentages across all [BrktPreset] entries for [capMode] and [tier].
 * Uses synchronous cache peeks when decoded (zero flash), falls back to tier-aware standalone static rates
 * while decoding, and merges [backtestDelta] identically to the Backtest hero card.
 */
@Composable
fun rememberSyncedWrMap(
    capMode: BrktCapMode,
    tier: BrktConfidenceTier,
    backtestDelta: BrktBacktestDelta?,
    dispatcher: CoroutineDispatcher = LocalBacktestWrDispatcher.current,
): Map<BrktPreset, Int> {
    val context = LocalContext.current
    val initial = remember(capMode, tier, backtestDelta) {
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
    val synced by produceState(initialValue = initial, context, capMode, tier, backtestDelta, dispatcher) {
        val allCached = BrktPreset.entries.all { BrktBacktestData.peek(it, capMode) != null }
        value = if (allCached) {
            initial
        } else {
            withContext(dispatcher) {
                BrktPreset.entries.associateWith { preset ->
                    brktSyncedWrPct(context, preset, capMode, tier, backtestDelta)
                }
            }
        }
    }
    return synced
}
