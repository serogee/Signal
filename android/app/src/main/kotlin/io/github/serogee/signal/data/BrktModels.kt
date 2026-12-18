package io.github.serogee.signal.data

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/** Active strategy shown across Coins, Scan, Results, and Alerts. Persisted on the phone. */
enum class Strategy(val key: String, val label: String) {
    V5("v5", "V5"),
    BRKT("brkt", "Brkt");

    companion object {
        fun of(key: String?) = entries.find { it.key == key } ?: V5
    }
}

enum class BrktStatus { LOADING, WAITING, TRIGGERED, BLOCKED, IN_TRADE }

private const val MINUTE = 60_000L
private const val BRKT_LATE_WINDOW = 60 * MINUTE
private const val TINY = 1e-9

data class BrktCoin(
    val symbol: String,
    val kind: Kind,
    val status: BrktStatus,
    val side: Side?,
    val price: Double,
    val prevHigh: Double,
    val prevLow: Double,
    val atrSlPct: Double,
    val slPct: Double,
    val tpPct: Double,
    val posUsd: Double,
    val entry: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val openedAt: Long?,
    val decimals: Int,
    val tick: Double,
    val chart: Int,
) {
    val hasTrade get() = (status == BrktStatus.TRIGGERED || status == BrktStatus.IN_TRADE) && side != null && entry > 0

    /** Profit of an open Brkt trade without costs, rounded to 0.01%. */
    val profit: Double
        get() = if (entry <= 0 || side == null) 0.0
        else round((price / entry - 1) * (if (side == Side.SHORT) -1 else 1) * 10_000) / 10_000

    /** Position of current price across yesterday's 24h range (0 = prevLow, 1 = prevHigh). */
    val rangePos: Float
        get() {
            val span = prevHigh - prevLow
            return if (span <= 0.0) 0.5f else ((price - prevLow) / span).toFloat()
        }

    /** Client-side Enter now availability: unlocked up to 60 minutes after :00 while inside original SL and TP. */
    fun canEnterNow(livePrice: Double, now: Long): Boolean {
        if (!hasTrade || openedAt == null || tick <= 0) return false
        val age = now - openedAt
        return age in 0..BRKT_LATE_WINDOW &&
            livePrice > minOf(stopLoss, takeProfit) &&
            livePrice < maxOf(stopLoss, takeProfit)
    }

    /**
     * Client-side Enter now sizing/SL/TP recalculator using current live price.
     * Server brktTrades/{id} always logs deterministic :00 close entries.
     */
    fun enteredAt(livePrice: Double, settings: BrktSettings): BrktCoin {
        if (tick <= 0 || side == null) return this
        val dir = if (side == Side.LONG) 1 else -1
        val steps = round(livePrice / tick)
        val stopSteps = steps * (1 - dir * slPct)
        val targetSteps = steps * (1 + dir * tpPct)
        val newEntry = steps * tick
        val newStop = (if (side == Side.LONG) ceil(stopSteps - TINY) else floor(stopSteps + TINY)) * tick
        val newTarget = round(targetSteps) * tick
        val actualSl = if (newEntry > 0) abs(newEntry - newStop) / newEntry else slPct
        val actualTp = if (newEntry > 0) abs(newTarget - newEntry) / newEntry else tpPct
        return copy(
            entry = newEntry,
            stopLoss = newStop,
            takeProfit = newTarget,
            slPct = actualSl,
            tpPct = actualTp,
            posUsd = if (actualSl > 0) settings.risk / actualSl else posUsd,
        )
    }
}

data class BrktLive(
    val checkedAt: Long,
    val enabled: Boolean,
    val alt14: Double,
    val btc7: Double,
    val btc30: Double,
    val btcRiseFilter: Boolean,
    val blockedBy: Set<MarketChange>,
    val longsBlocked: Boolean,
    val shortsBlocked: Boolean,
    val openCount: Int,
    val maxOpen: Int,
    val coins: List<BrktCoin>,
) {
    val stopped: Map<MarketChange, Stopped>
        get() = blockedBy.associateWith {
            when (it) {
                MarketChange.Alts14 -> if (alt14 < 0) Stopped.Longs else Stopped.Shorts
                MarketChange.Btc7 -> Stopped.Both
                MarketChange.Btc30 -> Stopped.Longs
            }
        }
}

fun BrktLive.with(prices: Prices?): BrktLive =
    if (prices == null || prices.time < checkedAt) this
    else copy(coins = coins.map { it.copy(price = prices.bySymbol[it.symbol] ?: it.price) })

class BrktSeries(
    val from: Long,
    val step: Long,
    val open: FloatArray,
    val high: FloatArray,
    val low: FloatArray,
    val close: FloatArray,
) {
    fun toCandles(): List<Candle> = List(close.size) { i ->
        Candle(from + i * step, open[i].toDouble(), high[i].toDouble(), low[i].toDouble(), close[i].toDouble())
    }
}

class BrktCoinCharts(val h1: BrktSeries, val d1: BrktSeries)

data class BrktPastSignal(
    val side: Side,
    val entry: Double,
    val slPct: Double,
    val time: Long,
    val won: Boolean?,
    val closedAt: Long?,
    val r: Double?,
)

data class BrktHistory(
    val since: Long,
    val breakEven: Double,
    val signals: List<BrktPastSignal>,
)

data class BrktClosedTrade(
    val symbol: String,
    val side: Side,
    val won: Boolean,
    val r: Double,
    val slPct: Double,
    val time: Long,
)

data class BrktPeriod(
    val from: Long,
    val won: Int,
    val trades: Int,
    val r: Double,
    val dollars: Double,
    val risk: Double?,
    val avgStopPct: Double?,
    val losingStreak: Int,
    val deepestDrop: Double,
    val curve: List<Float>,
    val shorts: Count,
    val longs: Count,
    val volatile: Count,
    val spike: Count,
    val watched: Count,
    val recent: List<BrktClosedTrade>,
)

data class BrktResults(
    val atrMult: Double,
    val rr: Double,
    val breakEven: Double,
    val backtest: Double?,
    val day: BrktPeriod,
    val week: BrktPeriod,
    val month: BrktPeriod,
)

enum class BrktAlertType { ENTRY, CLOSED, FORMING, NEW_LIST, TEST }

data class BrktAlert(
    val id: String,
    val number: Long,
    val type: BrktAlertType,
    val time: Long,
    val expiresAt: Long,
    val keepUntil: Long,
    val symbol: String?,
    val side: Side?,
    val entry: Double?,
    val stopLoss: Double?,
    val takeProfit: Double?,
    val slPct: Double?,
    val tpPct: Double?,
    val sizeUsd: Double?,
    val r: Double?,
    val dollars: Double?,
    val won: Boolean?,
    val text: String?,
    val decimals: Int,
)

/** Isolated Brkt settings matching server/src/brkt/settings.ts. Percentages are 2 and 12 for 2% and 12%. */
data class BrktSettings(
    val enabled: Boolean = true,
    val atrLen: Int = 14,
    val atrMult: Double = 3.0,
    val rr: Double = 2.0,
    val minSl: Double = 2.0,
    val maxSl: Double = 12.0,
    val risk: Double = 0.6,
    val maxOpen: Int = 0,
    val volCoins: Int = 3,
    val spikeCoins: Int = 0,
    val altFilter: Boolean = true,
    val btcFilter: Boolean = true,
    val btcRiseFilter: Boolean = false,
    val alertsEnabled: Boolean = true,
    val alertsOff: Set<BrktAlertType> = setOf(BrktAlertType.FORMING),
    val muted: Set<String> = emptySet(),
) {
    /** Smallest order notional when ATR hits maxSl. */
    val smallestSize get() = risk / (maxSl / 100.0)

    companion object {
        val MAX_SL_CHOICES = listOf(8.0, 12.0)
        val MAX_OPEN_CHOICES = listOf(0, 3, 5)
        val VOL_CHOICES = listOf(1, 2, 3)
        val SPIKE_CHOICES = listOf(0, 1, 2)
    }
}

/** Strategy-specific coin picker matching server/src/scan/pick-coins.ts. */
fun pickCoins(coins: List<ScannedCoin>, spikeCoins: Int, volCoins: Int): List<PickedCoin> {
    val spikes = coins
        .filter { it.volumeRatio >= 3.0 && abs(it.change) < 0.08 }
        .sortedByDescending { it.volumeRatio }
        .take(spikeCoins)
    val spikeSet = spikes.map { it.symbol }.toSet()
    val volatile = coins
        .filter { it.symbol !in spikeSet }
        .sortedByDescending { it.swing }
        .take((volCoins + spikeCoins - spikes.size).coerceAtLeast(0))
    return volatile.map { PickedCoin(it.symbol, Kind.VOLATILE) } + spikes.map { PickedCoin(it.symbol, Kind.SPIKE) }
}
