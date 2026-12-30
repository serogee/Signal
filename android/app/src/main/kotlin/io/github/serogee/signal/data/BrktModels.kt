package io.github.serogee.signal.data

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sqrt

/** Active strategy shown across Coins, Scan, Results, and Alerts. Persisted on the phone. */
enum class Strategy(val key: String, val label: String) {
    V5("v5", "V5"),
    BRKT("brkt", "Brkt3");

    val other get() = if (this == V5) BRKT else V5

    companion object {
        fun of(key: String?) = entries.find { it.key == key } ?: V5
    }
}

/** How open trade progress bars and move percentages orient for longs and shorts across V5 and Brkt. */
enum class OpenDirection(val key: String, val label: String, val summary: String) {
    /** Profit is positive (+) and to the right of entry; loss is negative (-) and to the left. */
    ENTRY("entry", "Entry", "Track entry, profit right"),
    /** Upward price movement is positive (+) and to the right; downward is negative (-) and to the left. */
    PRICE("price", "Price", "Track price, up right");

    companion object {
        fun of(key: String?) = entries.find { it.key == key } ?: ENTRY
    }
}

enum class BrktStatus { LOADING, WAITING, TRIGGERED, BLOCKED, IN_TRADE }

/** Max open cap options for Brkt3. Default is [SIDE_3] (3L+3S). */
enum class BrktCapMode(
    val key: String,
    val pillLabel: String,
    val caption: String,
    val shortLabel: String,
    val maxOpen: Int,
    val maxPerSide: Int,
    val bitOffset: Int,
) {
    OFF("cap0", "Off", "Unlimited open trades", "No cap", 0, 0, 3),
    CAP_3("cap3", "3 L/S", "Max 3 total", "Cap 3", 3, 0, 6),
    CAP_5("cap5", "5 L/S", "Max 5 total", "Cap 5", 5, 0, 0),
    SIDE_3("cap3s", "3L+3S", "Max 3 per side (default)", "3L+3S", 6, 3, 9);

    val deltaDocPath: String
        get() = if (this == CAP_5) "brktResults/backtestDelta" else "brktResults/backtestDelta_$key"

    companion object {
        fun of(maxOpen: Int, maxPerSide: Int): BrktCapMode = when {
            maxPerSide == 3 || maxOpen == 6 -> SIDE_3
            maxOpen == 0 -> OFF
            maxOpen == 3 -> CAP_3
            else -> CAP_5
        }
    }
}

/** Pure 5-point Brkt3 confidence tier: 0-2/5 -> LOW, 3/5 -> MED, 4-5/5 -> HIGH. */
enum class BrktConfidenceTier(val label: String, val filterLabel: String) {
    LOW("Low", "Low+"),
    MED("Med", "Med+"),
    HIGH("High", "High");

    fun meets(min: BrktConfidenceTier): Boolean = ordinal >= min.ordinal
}

data class BrktTierMult(
    val low: Double = 0.5,
    val med: Double = 0.75,
    val high: Double = 1.25,
) {
    fun of(tier: BrktConfidenceTier): Double = when (tier) {
        BrktConfidenceTier.LOW -> low
        BrktConfidenceTier.MED -> med
        BrktConfidenceTier.HIGH -> high
    }
}

data class BrktConfidenceChecks(
    val isShort: Boolean?,
    val decisiveBreak: Boolean?,
    val slUncapped: Boolean,
    val highLiquidity: Boolean,
    val retailTrapped: Boolean? = null,
)

/** Unpacks the 5-bit checks mask (bit0=isShort, bit1=decisiveBreak, bit2=slUncapped, bit3=highLiquidity, bit4=retailTrapped). */
fun decodeBrktChecksMask(mask: Int): BrktConfidenceChecks = BrktConfidenceChecks(
    isShort = (mask and 1) != 0,
    decisiveBreak = (mask and 2) != 0,
    slUncapped = (mask and 4) != 0,
    highLiquidity = (mask and 8) != 0,
    retailTrapped = (mask and 16) != 0,
)

/** Additive Brkt3 entry-gate telemetry emitted on live/brkt coins and closed-trade snapshots. */
data class Brkt3Gates(
    val oiChange12h: Double? = null,
    val oiPassed: Boolean? = null,
    val takerBuyRatio: Double? = null,
    val takerPassed: Boolean? = null,
    val vol50Passed: Boolean = true,
    val ruleCPassed: Boolean? = null,
)

/** Builds Brkt3 gate state for a closed-trade snapshot from stored entry OI and Taker readings (null if absent). */
fun brkt3GatesForTrade(side: Side, oiChange12h: Double?, takerBuyRatio: Double?): Brkt3Gates? {
    if (oiChange12h == null && takerBuyRatio == null) return null
    val oiPassed = oiChange12h?.let { it >= -0.05 }
    val takerPassed = takerBuyRatio?.let { buyRatio ->
        val directional = if (side == Side.LONG) buyRatio else 1.0 - buyRatio
        directional >= 0.52
    }
    return Brkt3Gates(
        oiChange12h = oiChange12h,
        oiPassed = oiPassed,
        takerBuyRatio = takerBuyRatio,
        takerPassed = takerPassed,
        vol50Passed = true,
    )
}

data class BrktConfidence(
    val score: Int?,
    val tier: BrktConfidenceTier?,
    val pct: Int?,
    val checks: BrktConfidenceChecks,
)

data class BrktTierStat(
    val won: Int = 0,
    val trades: Int = 0,
    val r: Double = 0.0,
    val rPerTrade: Double = 0.0,
)

data class BrktTierBreakdown(
    val high: BrktTierStat = BrktTierStat(),
    val med: BrktTierStat = BrktTierStat(),
    val low: BrktTierStat = BrktTierStat(),
) {
    val totalTrades get() = high.trades + med.trades + low.trades
}

private const val MINUTE = 60_000L
private const val BRKT_LATE_WINDOW = 60 * MINUTE
private const val BRKT_LATE_PULLBACK_MIN_R = -0.50
private const val TINY = 1e-9

/** How Stop and Target cells display and copy inside the Brkt3 Coin Panel. Persisted on the phone. */
enum class BrktOrderFormat(val key: String, val label: String) {
    PRICE("price", "Price"),
    OFFSET("offset", "Offset"),
    ROI("roi", "ROI");

    fun triggerLabel(leverage: Int): String = when (this) {
        PRICE -> "Price"
        OFFSET -> "Offset"
        ROI -> "ROI ${leverage}x"
    }

    companion object {
        fun of(key: String?): BrktOrderFormat = entries.find { it.key == key } ?: PRICE
    }
}

/** How Enter now anchors Stop and Target relative to the live market price. */
enum class BrktEnterNowMode(val key: String) {
    /** Keeps the original Signal SL and TP prices and resizes order size to preserve exact 1R risk. */
    SIGNAL_TPSL("signal"),
    /** Re-anchors slPct and tpPct from the current live price. */
    CHASE_TPSL("chase");

    companion object {
        fun of(key: String?): BrktEnterNowMode = entries.find { it.key == key } ?: SIGNAL_TPSL
    }
}

/** Drift classification for Chase TP/SL relative to original signal entry in units of 1R. */
enum class BrktChaseState { PULLBACK, SAFE, MILD_EXTENDED, HEAVY_EXTENDED }

/** Evaluated Enter now plan for an active Brkt3 trade at a live price. */
data class BrktEnterNowPlan(
    val signalOrder: BrktCoin?,
    val chaseOrder: BrktCoin,
    val driftR: Double,
    val movePct: Double,
    val signalRr: Double?,
    val chaseRr: Double,
    val actualSlPct: Double?,
    val nearStopWarning: Boolean,
    val chaseState: BrktChaseState,
) {
    fun orderFor(mode: BrktEnterNowMode): BrktCoin =
        if (mode == BrktEnterNowMode.SIGNAL_TPSL && signalOrder != null) signalOrder else chaseOrder
}

/** Phone-local visibility toggles for Brkt 30d and 90d level hints. Never alters strategy rules. */
data class BrktLevelHints(
    val showSweep: Boolean = true,
    val showLower30d: Boolean = false,
) {
    val anyEnabled get() = showSweep || showLower30d
    val isDefault get() = showSweep && !showLower30d
}

/** Multi-week low level swept between a short trade's entry and take profit. */
enum class BrktSweep(val wire: String, val chipLabel: String, val alertLabel: String, val lineLabel: String) {
    LOW_90D("90d", "\u25B2 90d Low", "90d Low", "90d L"),
    LOW_30D("30d", "\u25B2 30d Low", "30d Low", "30d L");

    companion object {
        fun of(wire: String?): BrktSweep? = entries.find { it.wire == wire }
    }
}

/** Prior closed-UTC-day 30d and 90d levels shipped on Brkt coins. */
data class BrktLevels(
    val low30: Double?,
    val high30: Double?,
    val low90: Double?,
    val days: Int,
)

/** Evaluated multi-week level context for a coin or active order (recalculates dynamically on Enter now). */
data class BrktLevelEval(
    val sweep: BrktSweep? = null,
    val pos30d: Double? = null,
    val lower30dLong: Boolean = false,
)

fun brktAlertHintTag(sweep: BrktSweep?, lower30dLong: Boolean, hints: BrktLevelHints): String? = when {
    sweep != null && hints.showSweep -> sweep.alertLabel
    lower30dLong && hints.showLower30d -> "Low 30d"
    else -> null
}

/** Distance from the closest yesterday 24h level; exact ties prioritize prevHigh. */
data class BrktRangeDistance(
    val distance: Double,
    val up: Boolean,
    val toHigh: Boolean,
)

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
    val riskUsd: Double = 0.0,
    val riskMult: Double = 1.0,
    val belowMinNotional: Boolean = false,
    val confidence: BrktConfidence? = null,
    val brkt3: Brkt3Gates? = null,
    val levels: BrktLevels? = null,
    val funding: LiveFunding? = null,
    val filtered: Boolean = false,
) {
    val hasTrade get() = (status == BrktStatus.TRIGGERED || status == BrktStatus.IN_TRADE) && side != null && entry > 0

    /** True only for real active trades, never for shadow-logged filtered LOW breakouts. */
    val isActiveTrade get() = hasTrade && !filtered

    /** Evaluates 30d/90d sweep and 30d range position from this coin's active order (or current price when waiting). */
    fun evaluateLevels(): BrktLevelEval {
        val lvl = levels ?: return BrktLevelEval()
        val ref = if (hasTrade) entry else price
        val sweep = if (hasTrade && side == Side.SHORT && entry > 0 && takeProfit > 0) {
            when {
                lvl.low90 != null && entry > lvl.low90 && takeProfit < lvl.low90 -> BrktSweep.LOW_90D
                lvl.low30 != null && entry > lvl.low30 && takeProfit < lvl.low30 -> BrktSweep.LOW_30D
                else -> null
            }
        } else {
            null
        }
        val pos30d = if (lvl.low30 != null && lvl.high30 != null && lvl.high30 > lvl.low30 && ref > 0) {
            (ref - lvl.low30) / (lvl.high30 - lvl.low30)
        } else {
            null
        }
        val lower30dLong = hasTrade && side == Side.LONG && pos30d != null && pos30d < 0.5
        return BrktLevelEval(sweep = sweep, pos30d = pos30d, lower30dLong = lower30dLong)
    }

    /** Effective dollar risk: locked at entry for open active trades, reactive to Settings otherwise. */
    fun effectiveRisk(settings: BrktSettings): Double {
        if (isActiveTrade && riskUsd > 0.0) return riskUsd
        return settings.risk * effectiveMult(settings)
    }

    /** Effective tier risk multiplier: locked at entry for open active trades, reactive otherwise. */
    fun effectiveMult(settings: BrktSettings): Double {
        if (isActiveTrade && riskUsd > 0.0) return riskMult
        val tier = confidence?.tier ?: return 1.0
        return if (settings.confidenceSizing) settings.tierMult.of(tier) else 1.0
    }

    /** Signed price move of [livePrice] vs entry (positive above entry, negative below), rounded to 0.01%. */
    fun entryMoveAt(livePrice: Double): Double =
        if (entry <= 0 || livePrice <= 0) 0.0
        else round((livePrice / entry - 1) * 10_000) / 10_000

    /** Signed price move vs entry for the coin's current price, rounded to 0.01%. */
    val entryMove: Double
        get() = entryMoveAt(price)

    /** Profit of [livePrice] on an open Brkt trade without costs, rounded to 0.01%. */
    fun profitAt(livePrice: Double): Double =
        if (entry <= 0 || livePrice <= 0 || side == null) 0.0
        else round((livePrice / entry - 1) * (if (side == Side.SHORT) -1 else 1) * 10_000) / 10_000

    /** Profit of an open Brkt trade without costs, rounded to 0.01%. */
    val profit: Double
        get() = profitAt(price)

    /** Open-trade move percentage according to [direction]: profit-signed for ENTRY, price-signed for PRICE. */
    fun moveAt(livePrice: Double, direction: OpenDirection = OpenDirection.ENTRY): Double =
        if (direction == OpenDirection.PRICE) entryMoveAt(livePrice) else profitAt(livePrice)

    /** Open-trade move percentage for the coin's current price according to [direction]. */
    fun moveFor(direction: OpenDirection = OpenDirection.ENTRY): Double = moveAt(price, direction)

    /** Distance from the closest yesterday 24h level; ties prioritize prevHigh. [up] is true when price >= level. */
    val closestLevel: BrktRangeDistance
        get() {
            val distHigh = abs(prevHigh - price)
            val distLow = abs(price - prevLow)
            val eps = maxOf(abs(prevHigh), abs(prevLow), abs(price)) * TINY
            val closerHigh = distHigh <= distLow + eps
            val ref = if (closerHigh) prevHigh else prevLow
            val distance = if (ref > 0 && price > 0) abs(price / ref - 1) else 0.0
            return BrktRangeDistance(distance = distance, up = price >= ref - eps, toHigh = closerHigh)
        }

    /** Position of current price across yesterday's 24h range (0 = prevLow, 1 = prevHigh). */
    val rangePos: Float
        get() {
            val span = prevHigh - prevLow
            return if (span <= 0.0) 0.5f else ((price - prevLow) / span).toFloat()
        }

    /**
     * Client-side Enter now availability on active trades inside original SL and TP:
     * - Within 60 minutes of :00 entry: unlocked anywhere strictly inside (SL, TP).
     * - After 60 minutes: stays unlocked only on shallow pullbacks at or better than original entry
     *   within [-0.50R, 0R], blocking late chases (> 0R) and deep failing pullbacks (< -0.50R).
     */
    fun canEnterNow(livePrice: Double, now: Long): Boolean {
        if (!isActiveTrade || openedAt == null || side == null || entry <= 0.0 || slPct <= 0.0 || tick <= 0.0) {
            return false
        }
        val age = now - openedAt
        if (age < 0L) return false
        if (livePrice <= minOf(stopLoss, takeProfit) || livePrice >= maxOf(stopLoss, takeProfit)) return false
        if (age <= BRKT_LATE_WINDOW) return true
        val dir = if (side == Side.SHORT) -1.0 else 1.0
        val driftR = ((livePrice / entry - 1.0) * dir) / slPct
        return driftR >= BRKT_LATE_PULLBACK_MIN_R - TINY && driftR <= TINY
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
        val risk = effectiveRisk(settings)
        val nextPos = if (actualSl > 0) risk / actualSl else posUsd
        return copy(
            entry = newEntry,
            stopLoss = newStop,
            takeProfit = newTarget,
            slPct = actualSl,
            tpPct = actualTp,
            posUsd = nextPos,
            belowMinNotional = nextPos < 5.0,
        )
    }

    /**
     * Evaluates both Enter now options at [livePrice]:
     * - Signal TP/SL keeps original Signal stopLoss/takeProfit and resizes posUsd for exact 1R risk.
     * - Chase TP/SL re-anchors slPct and tpPct to livePrice via [enteredAt].
     */
    fun enterNowPlan(livePrice: Double, settings: BrktSettings): BrktEnterNowPlan? {
        if (!isActiveTrade || side == null || tick <= 0 || livePrice <= 0 || slPct <= 0) return null
        val chase = enteredAt(livePrice, settings)
        val steps = round(livePrice / tick)
        val newEntry = steps * tick
        val actualSl = if (newEntry > 0 && stopLoss > 0) {
            if (side == Side.LONG) (newEntry - stopLoss) / newEntry else (stopLoss - newEntry) / newEntry
        } else {
            -1.0
        }
        val actualTp = if (newEntry > 0 && takeProfit > 0) {
            if (side == Side.LONG) (takeProfit - newEntry) / newEntry else (newEntry - takeProfit) / newEntry
        } else {
            -1.0
        }
        val validSignalLevels = actualSl > TINY && actualTp > TINY
        val signalOrder = if (validSignalLevels) {
            val risk = effectiveRisk(settings)
            val nextPos = risk / actualSl
            copy(
                entry = newEntry,
                stopLoss = stopLoss,
                takeProfit = takeProfit,
                slPct = actualSl,
                tpPct = actualTp,
                posUsd = nextPos,
                belowMinNotional = nextPos < 5.0,
            )
        } else {
            null
        }
        val rawMove = if (entry > 0) {
            (livePrice / entry - 1.0) * (if (side == Side.SHORT) -1.0 else 1.0)
        } else {
            0.0
        }
        val driftR = rawMove / slPct
        val chaseState = when {
            driftR < -0.25 -> BrktChaseState.PULLBACK
            driftR > 0.50 -> BrktChaseState.HEAVY_EXTENDED
            driftR > 0.25 -> BrktChaseState.MILD_EXTENDED
            else -> BrktChaseState.SAFE
        }
        return BrktEnterNowPlan(
            signalOrder = signalOrder,
            chaseOrder = chase,
            driftR = driftR,
            movePct = rawMove,
            signalRr = if (validSignalLevels) actualTp / actualSl else null,
            chaseRr = if (chase.slPct > 0) chase.tpPct / chase.slPct else settings.rr,
            actualSlPct = actualSl.takeIf { validSignalLevels },
            nearStopWarning = validSignalLevels && actualSl < 0.01,
            chaseState = chaseState,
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
    val minConfidence: BrktConfidenceTier = BrktConfidenceTier.MED,
    val confidenceSizing: Boolean = false,
    val maxPerSide: Int = 0,
    val openLongCount: Int = 0,
    val openShortCount: Int = 0,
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
    val confidenceScore: Int? = null,
    val confidenceTier: BrktConfidenceTier? = null,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val tpPct: Double? = null,
    val checks: BrktConfidenceChecks? = null,
    val oiChange12h: Double? = null,
    val takerBuyRatio: Double? = null,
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
    val confidenceScore: Int? = null,
    val confidenceTier: BrktConfidenceTier? = null,
    val openedAt: Long? = null,
    val entry: Double? = null,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val tpPct: Double? = null,
    val priceR: Double? = null,
    val fundingR: Double? = null,
    val decimals: Int? = null,
    val checks: BrktConfidenceChecks? = null,
    val oiChange12h: Double? = null,
    val takerBuyRatio: Double? = null,
)

data class BrktDailyStat(
    val day: String,
    val r: Double,
    val won: Int,
    val lost: Int,
) {
    val trades get() = won + lost
}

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
    val byTier: BrktTierBreakdown = BrktTierBreakdown(),
    val daily: List<BrktDailyStat> = emptyList(),
    val avgHoldMs: Long? = null,
)

/** 95% Wilson score interval for a live win rate, clamped to [0, 1]. */
data class BrktWinRange(val low: Double, val high: Double)

private const val WILSON_Z95 = 1.96

fun wilson95(won: Int, trades: Int): BrktWinRange {
    if (trades <= 0) return BrktWinRange(0.0, 1.0)
    val n = trades.toDouble()
    val p = won.coerceIn(0, trades) / n
    val z2 = WILSON_Z95 * WILSON_Z95
    val denom = 1.0 + z2 / n
    val center = (p + z2 / (2.0 * n)) / denom
    val half = (WILSON_Z95 * sqrt((p * (1.0 - p)) / n + z2 / (4.0 * n * n))) / denom
    return BrktWinRange((center - half).coerceIn(0.0, 1.0), (center + half).coerceIn(0.0, 1.0))
}

/** Frozen 5-year (2022 to 2026-12-24) Binance FULL 3+0 3L+3S Brkt3 backtest reference per confidence tier. */
data class BrktBacktestTier(
    val tier: BrktConfidenceTier,
    val title: String,
    val winRate: Double,
    val trades: Int,
    val won: Int = round(winRate * trades).toInt(),
)

/** Verified 5-year Stop / Target presets selectable in Settings -> Brkt3 -> Strategy and Backtest tracker. */
enum class BrktPreset(
    val key: String,
    val atrMult: Double,
    val rr: Double,
    val label: String,
    val shortLabel: String,
    val chipLabel: String,
    val tag: String,
    val breakEvenPct: Int,
    val lowWrPct: Int,
    val medWrPct: Int,
    val highWrPct: Int,
    val tierBacktest: List<BrktBacktestTier>,
) {
    ATR3_RR3(
        key = "3_3",
        atrMult = 3.0,
        rr = 3.0,
        label = "3x ATR / 3R",
        shortLabel = "3x / 3R",
        chipLabel = "3R",
        tag = "Max R:R",
        breakEvenPct = 25,
        lowWrPct = 32,
        medWrPct = 36,
        highWrPct = 35,
        tierBacktest = listOf(
            BrktBacktestTier(BrktConfidenceTier.HIGH, "High (4-5/5)", 116.0 / 322.0, 322, 116),
            BrktBacktestTier(BrktConfidenceTier.MED, "Med (3/5)", 143.0 / 418.0, 418, 143),
            BrktBacktestTier(BrktConfidenceTier.LOW, "Low (0-2/5)", 64.0 / 261.0, 261, 64),
        ),
    ),
    ATR3_RR25(
        key = "3_25",
        atrMult = 3.0,
        rr = 2.5,
        label = "3x ATR / 2.5R",
        shortLabel = "3x / 2.5R",
        chipLabel = "2.5R",
        tag = "High R:R",
        breakEvenPct = 29,
        lowWrPct = 36,
        medWrPct = 40,
        highWrPct = 41,
        tierBacktest = listOf(
            BrktBacktestTier(BrktConfidenceTier.HIGH, "High (4-5/5)", 147.0 / 362.0, 362, 147),
            BrktBacktestTier(BrktConfidenceTier.MED, "Med (3/5)", 177.0 / 467.0, 467, 177),
            BrktBacktestTier(BrktConfidenceTier.LOW, "Low (0-2/5)", 80.0 / 289.0, 289, 80),
        ),
    ),
    ATR3_RR225(
        key = "3_225",
        atrMult = 3.0,
        rr = 2.25,
        label = "3x ATR / 2.25R",
        shortLabel = "3x / 2.25R",
        chipLabel = "2.25R",
        tag = "Higher R:R",
        breakEvenPct = 31,
        lowWrPct = 39,
        medWrPct = 43,
        highWrPct = 42,
        tierBacktest = listOf(
            BrktBacktestTier(BrktConfidenceTier.HIGH, "High (4-5/5)", 163.0 / 382.0, 382, 163),
            BrktBacktestTier(BrktConfidenceTier.MED, "Med (3/5)", 202.0 / 484.0, 484, 202),
            BrktBacktestTier(BrktConfidenceTier.LOW, "Low (0-2/5)", 85.0 / 296.0, 296, 85),
        ),
    ),
    ATR3_RR2(
        key = "3_2",
        atrMult = 3.0,
        rr = 2.0,
        label = "3x ATR / 2R",
        shortLabel = "3x / 2R",
        chipLabel = "2R",
        tag = "Default",
        breakEvenPct = 34,
        lowWrPct = 41,
        medWrPct = 45,
        highWrPct = 45,
        tierBacktest = listOf(
            BrktBacktestTier(BrktConfidenceTier.HIGH, "High (4-5/5)", 178.0 / 402.0, 402, 178),
            BrktBacktestTier(BrktConfidenceTier.MED, "Med (3/5)", 224.0 / 511.0, 511, 224),
            BrktBacktestTier(BrktConfidenceTier.LOW, "Low (0-2/5)", 97.0 / 306.0, 306, 97),
        ),
    ),
    ATR3_RR175(
        key = "3_175",
        atrMult = 3.0,
        rr = 1.75,
        label = "3x ATR / 1.75R",
        shortLabel = "3x / 1.75R",
        chipLabel = "1.75R",
        tag = "Balanced",
        breakEvenPct = 37,
        lowWrPct = 44,
        medWrPct = 47,
        highWrPct = 48,
        tierBacktest = listOf(
            BrktBacktestTier(BrktConfidenceTier.HIGH, "High (4-5/5)", 205.0 / 432.0, 432, 205),
            BrktBacktestTier(BrktConfidenceTier.MED, "Med (3/5)", 246.0 / 544.0, 544, 246),
            BrktBacktestTier(BrktConfidenceTier.LOW, "Low (0-2/5)", 112.0 / 310.0, 310, 112),
        ),
    ),
    ATR35_RR15(
        key = "35_15",
        atrMult = 3.5,
        rr = 1.5,
        label = "3.5x ATR / 1.5R",
        shortLabel = "3.5x / 1.5R",
        chipLabel = "1.5R",
        tag = "Highest WR",
        breakEvenPct = 41,
        lowWrPct = 48,
        medWrPct = 51,
        highWrPct = 52,
        tierBacktest = listOf(
            BrktBacktestTier(BrktConfidenceTier.HIGH, "High (4-5/5)", 197.0 / 375.0, 375, 197),
            BrktBacktestTier(BrktConfidenceTier.MED, "Med (3/5)", 284.0 / 589.0, 589, 284),
            BrktBacktestTier(BrktConfidenceTier.LOW, "Low (0-2/5)", 146.0 / 354.0, 354, 146),
        ),
    );

    /** Exact after-fee break-even win rate at typical 10% SL (matches server trades.ts brktBreakEven). */
    val breakEven: Double
        get() = 1.02 / (1.02 + rr - 0.012)

    /** Standalone 3L+3S 5-year static win rate percentage for [tier] used as offline/initial fallback. */
    fun staticWrPct(tier: BrktConfidenceTier): Int = when (tier) {
        BrktConfidenceTier.LOW -> lowWrPct
        BrktConfidenceTier.MED -> medWrPct
        BrktConfidenceTier.HIGH -> highWrPct
    }

    companion object {
        fun of(atrMult: Double, rr: Double): BrktPreset =
            entries.find { abs(it.atrMult - atrMult) < 1e-6 && abs(it.rr - rr) < 1e-6 } ?: ATR3_RR2
    }
}

val BRKT_TIER_BACKTEST = BrktPreset.ATR3_RR2.tierBacktest

data class BrktResults(
    val atrMult: Double,
    val rr: Double,
    val breakEven: Double,
    val backtest: Double?,
    val day: BrktPeriod,
    val week: BrktPeriod,
    val month: BrktPeriod,
    val all: BrktPeriod = month,
    val minConfidence: BrktConfidenceTier = BrktConfidenceTier.MED,
    val allByTier: BrktTierBreakdown = BrktTierBreakdown(),
)

enum class BrktAlertType { ENTRY, CLOSED, TAKE_PROFIT, STOP_LOSS, FORMING, NEW_LIST, TEST }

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
    val riskUsd: Double? = null,
    val confidenceScore: Int? = null,
    val confidenceTier: BrktConfidenceTier? = null,
    val scoreMax: Int? = null,
    val levelSweep: BrktSweep? = null,
    val lower30dLong: Boolean = false,
    val filtered: Boolean = false,
) {
    /** Denominator for alert badges (5 for Brkt3; cleanly detects legacy 4-point v0.4.x alerts during transition). */
    val effectiveScoreMax: Int
        get() = scoreMax ?: if (
            (confidenceTier == BrktConfidenceTier.HIGH && (confidenceScore ?: 0) <= 3) ||
            (confidenceTier == BrktConfidenceTier.MED && (confidenceScore ?: 0) <= 2)
        ) {
            4
        } else {
            5
        }
}

/** Isolated Brkt3 settings matching server/src/brkt/settings.ts. Percentages are 2 and 12 for 2% and 12%. */
data class BrktSettings(
    val enabled: Boolean = true,
    val atrLen: Int = 14,
    val atrMult: Double = 3.0,
    val rr: Double = 2.0,
    val minSl: Double = 2.0,
    val maxSl: Double = LOCKED_MAX_SL,
    val risk: Double = 0.65,
    val maxOpen: Int = 6,
    val maxPerSide: Int = 3,
    val minConfidence: BrktConfidenceTier = BrktConfidenceTier.MED,
    val confidenceSizing: Boolean = false,
    val tierMult: BrktTierMult = BrktTierMult(),
    val volCoins: Int = 3,
    val spikeCoins: Int = 0,
    val altFilter: Boolean = LOCKED_ALT_FILTER,
    val btcFilter: Boolean = LOCKED_BTC_FILTER,
    val btcRiseFilter: Boolean = LOCKED_BTC_RISE_FILTER,
    val alertsEnabled: Boolean = true,
    val alertsOff: Set<BrktAlertType> = setOf(BrktAlertType.FORMING),
    val muted: Set<String> = emptySet(),
) {
    val preset: BrktPreset get() = BrktPreset.of(atrMult, rr)
    val capMode: BrktCapMode get() = BrktCapMode.of(maxOpen, maxPerSide)

    /** Lowest multiplier among tiers that pass minConfidence (1.0 when flat). */
    val lowestActiveMult: Double
        get() = if (!confidenceSizing) {
            1.0
        } else {
            BrktConfidenceTier.entries
                .filter { it.meets(minConfidence) }
                .minOf { tierMult.of(it) }
        }

    /** Smallest order notional across active tiers when ATR hits maxSl. */
    val smallestSize get() = (risk * lowestActiveMult) / (LOCKED_MAX_SL / 100.0)

    companion object {
        const val LOCKED_MAX_SL = 12.0
        const val LOCKED_ALT_FILTER = true
        const val LOCKED_BTC_FILTER = true
        const val LOCKED_BTC_RISE_FILTER = false
        val VOL_CHOICES = listOf(1, 2, 3)
        val SPIKE_CHOICES = listOf(0, 1, 2)
        val TIER_MULT_RANGE = 0.25..3.0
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
        .sortedWith(compareByDescending<ScannedCoin> { it.swing }.thenBy { it.symbol })
        .take((volCoins + spikeCoins - spikes.size).coerceAtLeast(0))
    return volatile.map { PickedCoin(it.symbol, Kind.VOLATILE) } + spikes.map { PickedCoin(it.symbol, Kind.SPIKE) }
}
