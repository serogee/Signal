package io.github.serogee.signal.data

import java.io.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs

/** Clock display preference across live results, bot history, past signals, alerts, and 1h close times. */
enum class TimeDisplay(val key: String, val label: String) {
    LOCAL("local", "Local"),
    UTC("utc", "UTC");

    fun zoneId(): ZoneId = if (this == UTC) ZoneOffset.UTC else ZoneId.systemDefault()

    fun summary(now: Long): String {
        if (this == UTC) return "Exchange UTC clock"
        val offset = ZoneId.systemDefault().rules.getOffset(Instant.ofEpochMilli(now))
        val totalSeconds = offset.totalSeconds
        val sign = if (totalSeconds < 0) "-" else "+"
        val absSeconds = abs(totalSeconds)
        val hours = absSeconds / 3600
        val minutes = (absSeconds % 3600) / 60
        val tag = if (minutes == 0) "UTC$sign$hours" else String.format(Locale.US, "UTC%s%d:%02d", sign, hours, minutes)
        return "Your timezone ($tag)"
    }

    companion object {
        fun of(key: String?) = entries.find { it.key == key } ?: LOCAL
    }
}

enum class Side { LONG, SHORT }

enum class CoinStatus { LOADING, NOT_READY, READY, BLOCKED, IN_TRADE }

/** Why a coin is in the list. */
enum class Kind { VOLATILE, SPIKE, WATCHED }

/** One of the four checks. [up] is what the indicator does now: above zero, above its signal, or a green line. */
data class Check(val name: Name, val passed: Boolean, val up: Boolean) {
    enum class Name(val key: String) {
        MACD("macd"),
        SIGNAL("signal"),
        BIGGER_TREND("biggerTrend"),
        BIGGER_MACD("biggerMacd");

        val usesBigger get() = this == BIGGER_TREND || this == BIGGER_MACD
    }
}

data class Coin(
    val symbol: String,
    val kind: Kind,
    val status: CoinStatus,
    val side: Side?,
    val price: Double,
    val entry: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    /** Digits after the point in the prices of this coin. */
    val decimals: Int,
    val checks: List<Check>,
    /** The last candles of each check, for the small drawings. Null while the coin is loading. */
    val mini: Mini?,
    /** Number of the charts document that has the lines of this coin. */
    val chart: Int,
    /** When the open trade was entered. Null without one, and until the server is updated. */
    val openedAt: Long? = null,
    /** The smallest price step that Binance accepts. Null until the server is updated. */
    val tick: Double? = null,
    /** Latest Binance live funding snapshot. Null until the server is updated or when unavailable. */
    val funding: LiveFunding? = null,
) {
    /** A waiting order or an open trade, with prices to copy. */
    val hasOrder get() = status == CoinStatus.READY || status == CoinStatus.IN_TRADE
}

class Mini(
    val macd: FloatArray,
    val signal: FloatArray,
    val biggerLine: FloatArray,
    val biggerClose: FloatArray,
    val biggerMacd: FloatArray,
)

/** The changes that the market filters look at. [key] is the name that the server uses. */
enum class MarketChange(val key: String) { Alts14("alt14"), Btc7("btc7"), Btc30("btc30") }

/** What a market filter stops. */
enum class Stopped { Longs, Shorts, Both }

data class Live(
    val checkedAt: Long,
    val current: String,
    val bigger: String,
    val alt14: Double,
    val btc7: Double,
    /** Null until the server is updated. */
    val btc30: Double?,
    /** The changes that stop longs or shorts now. */
    val blockedBy: Set<MarketChange>,
    val longsBlocked: Boolean,
    val shortsBlocked: Boolean,
    val coins: List<Coin>,
) {
    /** What each change in [blockedBy] stops. */
    val stopped: Map<MarketChange, Stopped>
        get() = blockedBy.associateWith {
            when (it) {
                MarketChange.Alts14 -> if (alt14 < 0) Stopped.Longs else Stopped.Shorts
                MarketChange.Btc7 -> Stopped.Both
                MarketChange.Btc30 -> Stopped.Longs
            }
        }
}

/** The indicator lines of one time frame. Candle i opened at [from] + i * [step]. */
class Lines(
    val from: Long,
    val step: Long,
    val line: FloatArray,
    val trend: ByteArray,
    val macd: FloatArray,
    val signal: FloatArray,
)

class CoinLines(val current: Lines, val bigger: Lines)

/** Every signal of a coin in the last year, newest first. */
data class History(
    /** The first moment that was checked. Less than a year ago for a young coin. */
    val since: Long,
    val breakEven: Double,
    val signals: List<PastSignal>,
)

/** [won] is null while the trade is open. [closedAt] and snapshot fields are null on older server documents. */
data class PastSignal(
    val side: Side,
    val entry: Double,
    val time: Long,
    val won: Boolean?,
    val closedAt: Long? = null,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val r: Double? = null,
    val decimals: Int? = null,
)

data class PickedCoin(val symbol: String, val kind: Kind)

/** Yesterday's numbers of a coin. Shares are 0.12 for 12%. */
data class ScannedCoin(
    val symbol: String,
    val volume: Double,
    val volumeRatio: Double,
    val change: Double,
    val swing: Double,
) : Serializable

data class Scan(
    val time: Long,
    val total: Int,
    val picked: List<PickedCoin>,
    val coins: List<ScannedCoin>,
    val symbols: List<String>,
)

data class Count(val won: Int, val trades: Int)

/** One chronological trade step on an equity curve (cumulative R after that trade). */
data class CurvePoint(
    val time: Long,
    val r: Double,
    val won: Boolean? = null,
    val usdt: Double? = null,
)

data class Period(
    val from: Long,
    val won: Int,
    val trades: Int,
    val r: Double,
    val dollars: Double,
    /** Dollars in 1R, or null when the trades had different risks. */
    val risk: Double?,
    val orders: Int,
    val triggered: Int,
    val losingStreak: Int,
    val deepestDrop: Double,
    /** The running sum in R after each trade. */
    val curve: List<Float>,
    val shorts: Count,
    val longs: Count,
    val volatile: Count,
    val spike: Count,
    val watched: Count,
    val recent: List<ClosedTrade>,
    val daily: List<BrktDailyStat> = emptyList(),
    val avgHoldMs: Long? = null,
    val curvePoints: List<CurvePoint> = emptyList(),
)

data class ClosedTrade(
    val symbol: String,
    val side: Side,
    val won: Boolean,
    val r: Double,
    val time: Long,
    val openedAt: Long? = null,
    val entry: Double? = null,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val priceR: Double? = null,
    val fundingR: Double? = null,
    val decimals: Int? = null,
)

data class Results(
    val bigger: String,
    val breakEven: Double,
    /** Null when the settings differ from the backtest. */
    val backtest: Double?,
    val day: Period,
    val week: Period,
    val month: Period,
    val all: Period = month,
)

enum class AlertType { PLACE, MOVE, REMOVE, TRIGGERED, TAKE_PROFIT, STOP_LOSS, ALMOST, NEW_LIST, TEST }

data class Alert(
    val id: String,
    /** Rises with every alert, so that a late one never covers a newer one. 0 is a sample. */
    val number: Long,
    val type: AlertType,
    val time: Long,
    val expiresAt: Long,
    val symbol: String?,
    val side: Side?,
    val entry: Double?,
    val stopLoss: Double?,
    val takeProfit: Double?,
    /** The old entry of a moved order. */
    val from: Double?,
    val text: String?,
    val decimals: Int,
    /** A Place order that comes after [expiresAt] is shown until this time, when the order still waits. */
    val keepUntil: Long = expiresAt,
    val r: Double? = null,
    val dollars: Double? = null,
    val won: Boolean? = null,
)

/** The same settings as in the server. Percentages are 4 for 4%. */
data class Settings(
    val enabled: Boolean = true,
    val bigger: String = "15m",
    val stopLoss: Double = 4.0,
    val takeProfit: Double = 8.0,
    val risk: Double = 0.4,
    val altFilter: Boolean = true,
    val btcFilter: Boolean = true,
    val btcRiseFilter: Boolean = true,
    val volCoins: Int = 2,
    val spikeCoins: Int = 2,
    val alertsEnabled: Boolean = true,
    /** Alert types that are switched off. */
    val alertsOff: Set<AlertType> = emptySet(),
    val expiryMinutes: Int = 2,
    val muted: Set<String> = emptySet(),
) {
    /** Dollars of one position, so that a stop costs [risk]. */
    val position get() = risk / (stopLoss / 100)

    companion object {
        val BIGGER = listOf("15m", "30m", "1h")
        val EXPIRY = listOf(1, 2, 5, 10)
    }
}

const val MAX_WATCHED = 20
