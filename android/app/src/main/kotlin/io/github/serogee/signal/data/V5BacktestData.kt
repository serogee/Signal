package io.github.serogee.signal.data

import android.content.Context
import io.github.serogee.signal.R
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.zip.GZIPInputStream
import kotlin.math.abs

/** Verified 2021 to 2026 V5 1m/15m 4%/8% backtest list sizes (matching Settings spikeCoins 2 or 1). */
enum class V5BacktestList(val label: String, val spikeCoins: Int) {
    LIST_2_2("2+2 list", 2),
    LIST_2_1("2+1 list", 1);

    companion object {
        fun forSpikeCoins(spikeCoins: Int): V5BacktestList =
            if (spikeCoins == 1) LIST_2_1 else LIST_2_2
    }
}

/** Single closed trade from the 2021 to 2026 V5 1m Binance backtest or live server delta. */
data class V5BacktestTrade(
    val symbol: String,
    val side: Side,
    val kind: Kind,
    val openedAt: Long,
    val closedAt: Long,
    val entry: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val slPct: Double,
    val tpPct: Double,
    val priceR: Double,
    val fundingR: Double,
    val netR: Double,
    val won: Boolean,
    val exitWon: Boolean = priceR > 0.0,
) {
    val closedDate: LocalDate
        get() = Instant.ofEpochMilli(closedAt).atZone(ZoneOffset.UTC).toLocalDate()

    val holdMs: Long
        get() = (closedAt - openedAt).coerceAtLeast(0L)
}

/** Daily synced delta stats for one V5 list from results/backtestDelta. */
data class V5BacktestListDelta(
    val maxDd: Double,
    val days: List<BrktDayBucket>,
    val trades: List<V5BacktestTrade> = emptyList(),
)

/** Live server delta document (results/backtestDelta) appended onto the static V52 bundle. */
data class V5BacktestDelta(
    val throughDate: LocalDate,
    val updatedAt: Long,
    val list22: V5BacktestListDelta,
    val list21: V5BacktestListDelta,
) {
    fun of(list: V5BacktestList): V5BacktestListDelta = when (list) {
        V5BacktestList.LIST_2_2 -> list22
        V5BacktestList.LIST_2_1 -> list21
    }
}

/** Verified Jan 2021 to Dec 2026 Binance 1m server-parity V5 backtest stats for one list size. */
data class V5BacktestStats(
    val list: V5BacktestList,
    val trades: Int,
    val wins: Int,
    val totalR: Double,
    val maxDd: Double,
    val greenMonths: Int,
    val totalMonths: Int,
    val greenYears: Int,
    val totalYears: Int,
    val days: List<BrktDayBucket>,
    val startDate: LocalDate = V5_BACKTEST_START,
    val endDate: LocalDate = V5_BACKTEST_END,
    val closedTrades: List<V5BacktestTrade> = emptyList(),
    val curve: List<Float> = emptyList(),
    val curvePoints: List<CurvePoint> = emptyList(),
    val shorts: Count = Count(0, 0),
    val longs: Count = Count(0, 0),
    val volatile: Count = Count(0, 0),
    val spike: Count = Count(0, 0),
    val avgHoldMs: Long? = null,
    val losingStreak: Int = 0,
) {
    val spanDays: Long get() = (ChronoUnit.DAYS.between(startDate, endDate) + 1L).coerceAtLeast(1L)
    val winRate: Double get() = if (trades == 0) 0.0 else wins.toDouble() / trades
    val rPerMonth: Double get() = totalR / (spanDays / 30.4375).coerceAtLeast(1.0)
    val rPerYear: Double get() = totalR / (spanDays / 365.25).coerceAtLeast(0.1)
    val calmar: Double get() = if (maxDd <= 0.0) 0.0 else rPerYear / maxDd
    val tradesPerWeek: Double get() = trades / (spanDays / 7.0).coerceAtLeast(1.0)
}

data class V5BacktestBundle(
    val list22: V5BacktestStats,
    val list21: V5BacktestStats,
    val endDate: LocalDate = V5_BACKTEST_END,
    val syncedThrough: LocalDate? = null,
) {
    fun of(list: V5BacktestList): V5BacktestStats = when (list) {
        V5BacktestList.LIST_2_2 -> list22
        V5BacktestList.LIST_2_1 -> list21
    }
}

val V5_BACKTEST_START: LocalDate = LocalDate.of(2021, 1, 1)
val V5_BACKTEST_END: LocalDate = LocalDate.of(2026, 12, 22)
val V5_BACKTEST_YEARS: List<Int> = (2021..2026).toList()

private val V5_BACKTEST_START_MS: Long = V5_BACKTEST_START.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private const val MIN_MS = 60_000L
private const val V5_DEFAULT_RR = 2.0
private const val V5_LEGACY_TOTAL_DAYS = 2177

private const val V52_MAGIC_0: Byte = 'V'.code.toByte()
private const val V52_MAGIC_1: Byte = '5'.code.toByte()
private const val V52_MAGIC_2: Byte = '2'.code.toByte()
private const val V52_MAGIC_3: Byte = 0

private val V5_LEGACY_MAX_DD = mapOf(
    V5BacktestList.LIST_2_2 to 130.15,
    V5BacktestList.LIST_2_1 to 110.87,
)

private val V5_LIST_ORDER = listOf(V5BacktestList.LIST_2_2, V5BacktestList.LIST_2_1)

object V5BacktestData {
    @Volatile
    private var cached: V5BacktestBundle? = null

    fun load(context: Context): V5BacktestBundle {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: context.resources.openRawResource(R.raw.v5_backtest_binance).use(::decodeV5Backtest).also {
                cached = it
            }
        }
    }
}

internal fun buildV5BacktestStatsFromTrades(
    list: V5BacktestList,
    trades: List<V5BacktestTrade>,
    startDate: LocalDate,
    endDate: LocalDate,
    maxDdOverride: Double? = null,
): V5BacktestStats {
    val byDay = LinkedHashMap<LocalDate, Triple<Double, Int, Int>>()
    val byMonth = LinkedHashMap<YearMonth, Double>()
    val byYear = LinkedHashMap<Int, Double>()
    var cursor = YearMonth.from(startDate)
    val endYm = YearMonth.from(endDate)
    while (!cursor.isAfter(endYm)) {
        byMonth[cursor] = 0.0
        cursor = cursor.plusMonths(1)
    }
    for (y in startDate.year..endDate.year) byYear[y] = 0.0

    val curve = ArrayList<Float>(trades.size)
    val curvePoints = ArrayList<CurvePoint>(trades.size)
    var eq = 0.0
    var peak = 0.0
    var maxDd = 0.0
    var wins = 0
    var shortWon = 0
    var shortTotal = 0
    var longWon = 0
    var longTotal = 0
    var volWon = 0
    var volTotal = 0
    var spikeWon = 0
    var spikeTotal = 0
    var holdSum = 0L
    var streak = 0
    var maxStreak = 0

    for (tr in trades) {
        eq += tr.netR
        if (eq > peak) peak = eq
        val dd = peak - eq
        if (dd > maxDd) maxDd = dd
        curve += eq.toFloat()
        curvePoints += CurvePoint(time = tr.closedAt, r = eq, won = tr.won)

        if (tr.won) {
            wins++
            streak = 0
        } else {
            streak++
            if (streak > maxStreak) maxStreak = streak
        }
        if (tr.side == Side.SHORT) {
            shortTotal++
            if (tr.won) shortWon++
        } else {
            longTotal++
            if (tr.won) longWon++
        }
        if (tr.kind == Kind.SPIKE) {
            spikeTotal++
            if (tr.won) spikeWon++
        } else {
            volTotal++
            if (tr.won) volWon++
        }
        holdSum += tr.holdMs

        val d = tr.closedDate
        val prev = byDay[d]
        byDay[d] = if (prev == null) {
            Triple(tr.netR, if (tr.won) 1 else 0, if (tr.won) 0 else 1)
        } else {
            Triple(prev.first + tr.netR, prev.second + if (tr.won) 1 else 0, prev.third + if (tr.won) 0 else 1)
        }
        val ym = YearMonth.from(d)
        byMonth[ym] = (byMonth[ym] ?: 0.0) + tr.netR
        byYear[d.year] = (byYear[d.year] ?: 0.0) + tr.netR
    }

    val days = byDay.entries
        .sortedBy { it.key }
        .map { (d, v) -> BrktDayBucket(d, v.first, v.second, v.third) }

    return V5BacktestStats(
        list = list,
        trades = trades.size,
        wins = wins,
        totalR = eq,
        maxDd = maxDdOverride ?: maxDd,
        greenMonths = byMonth.values.count { it > 0.0 },
        totalMonths = byMonth.size,
        greenYears = byYear.values.count { it > 0.0 },
        totalYears = byYear.size,
        days = days,
        startDate = startDate,
        endDate = endDate,
        closedTrades = trades,
        curve = curve,
        curvePoints = curvePoints,
        shorts = Count(shortWon, shortTotal),
        longs = Count(longWon, longTotal),
        volatile = Count(volWon, volTotal),
        spike = Count(spikeWon, spikeTotal),
        avgHoldMs = if (trades.isEmpty()) null else holdSum / trades.size,
        losingStreak = maxStreak,
    )
}

/** Decodes the gzipped V52 (or legacy daily) 2021 to 2026 Binance 1m V5 backtest binary into per-list stats. */
fun decodeV5Backtest(stream: InputStream): V5BacktestBundle {
    val bytes = GZIPInputStream(stream).use { it.readBytes() }
    val isV52 = bytes.size >= 10 &&
        bytes[0] == V52_MAGIC_0 &&
        bytes[1] == V52_MAGIC_1 &&
        bytes[2] == V52_MAGIC_2 &&
        bytes[3] == V52_MAGIC_3
    if (!isV52) return decodeLegacyV5Backtest(bytes)

    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    buf.position(4)
    val symCount = buf.short.toInt() and 0xFFFF
    val symbols = Array(symCount) {
        val len = buf.get().toInt() and 0xFF
        val symBytes = ByteArray(len)
        buf.get(symBytes)
        String(symBytes, StandardCharsets.UTF_8)
    }
    val tradeCount = buf.int
    val trades22 = ArrayList<V5BacktestTrade>(tradeCount)
    val trades21 = ArrayList<V5BacktestTrade>(tradeCount)

    repeat(tradeCount) {
        val symIdx = buf.short.toInt() and 0xFFFF
        val listMask = buf.get().toInt() and 0xFF
        val flags = buf.get().toInt() and 0xFF
        val openedMin = buf.int.toLong() and 0xFFFFFFFFL
        val holdMin = buf.short.toInt() and 0xFFFF
        val entry = buf.float.toDouble()
        val slPct = buf.float.toDouble()
        val priceR = buf.float.toDouble()
        val fundingR = buf.float.toDouble()

        val side = if ((flags and 1) != 0) Side.SHORT else Side.LONG
        val won = (flags and 2) != 0
        val exitWon = (flags and 4) != 0
        val kind = if ((flags and 8) != 0) Kind.SPIKE else Kind.VOLATILE
        val openedAt = V5_BACKTEST_START_MS + openedMin * MIN_MS
        val closedAt = openedAt + holdMin * MIN_MS
        val tpPct = slPct * V5_DEFAULT_RR
        val dir = if (side == Side.LONG) 1.0 else -1.0
        val trade = V5BacktestTrade(
            symbol = symbols[symIdx],
            side = side,
            kind = kind,
            openedAt = openedAt,
            closedAt = closedAt,
            entry = entry,
            stopLoss = entry * (1.0 - dir * slPct),
            takeProfit = entry * (1.0 + dir * tpPct),
            slPct = slPct,
            tpPct = tpPct,
            priceR = priceR,
            fundingR = fundingR,
            netR = priceR + fundingR,
            won = won,
            exitWon = exitWon,
        )
        if ((listMask and 1) != 0) trades22 += trade
        if ((listMask and 2) != 0) trades21 += trade
    }

    return V5BacktestBundle(
        list22 = buildV5BacktestStatsFromTrades(V5BacktestList.LIST_2_2, trades22, V5_BACKTEST_START, V5_BACKTEST_END),
        list21 = buildV5BacktestStatsFromTrades(V5BacktestList.LIST_2_1, trades21, V5_BACKTEST_START, V5_BACKTEST_END),
        endDate = V5_BACKTEST_END,
    )
}

private fun decodeLegacyV5Backtest(bytes: ByteArray): V5BacktestBundle {
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val byList = mutableMapOf<V5BacktestList, V5BacktestStats>()
    for (list in V5_LIST_ORDER) {
        val count = buf.short.toInt() and 0xFFFF
        val days = ArrayList<BrktDayBucket>(count)
        var totalCents = 0L
        var wins = 0
        var losses = 0
        val byMonth = mutableMapOf<YearMonth, Int>()
        val byYear = mutableMapOf<Int, Int>()
        for (y in V5_BACKTEST_YEARS) {
            byYear[y] = 0
            for (m in 1..12) byMonth[YearMonth.of(y, m)] = 0
        }
        repeat(count) {
            val dayIdx = buf.short.toInt() and 0xFFFF
            val rCents = buf.short.toInt()
            val won = buf.get().toInt() and 0xFF
            val lost = buf.get().toInt() and 0xFF
            if (dayIdx in 0 until V5_LEGACY_TOTAL_DAYS) {
                val date = V5_BACKTEST_START.plusDays(dayIdx.toLong())
                days += BrktDayBucket(date, rCents / 100.0, won, lost)
                totalCents += rCents
                wins += won
                losses += lost
                val ym = YearMonth.from(date)
                byMonth[ym] = (byMonth[ym] ?: 0) + rCents
                byYear[date.year] = (byYear[date.year] ?: 0) + rCents
            }
        }
        byList[list] = V5BacktestStats(
            list = list,
            trades = wins + losses,
            wins = wins,
            totalR = totalCents / 100.0,
            maxDd = V5_LEGACY_MAX_DD.getValue(list),
            greenMonths = byMonth.values.count { it > 0 },
            totalMonths = byMonth.size,
            greenYears = byYear.values.count { it > 0 },
            totalYears = byYear.size,
            days = days,
        )
    }
    return V5BacktestBundle(
        list22 = byList.getValue(V5BacktestList.LIST_2_2),
        list21 = byList.getValue(V5BacktestList.LIST_2_1),
    )
}

private data class V5TradeKey(
    val symbol: String,
    val openedAt: Long,
    val closedAt: Long,
    val side: Side,
    val kind: Kind,
)

/** Merges server-synced post-cutoff trades from results/backtestDelta onto the bundled static V52 bundle. */
fun mergeV5Backtest(base: V5BacktestBundle, delta: V5BacktestDelta?): V5BacktestBundle {
    if (delta == null || !delta.throughDate.isAfter(base.endDate)) return base
    fun mergeList(list: V5BacktestList, staticStats: V5BacktestStats, listDelta: V5BacktestListDelta): V5BacktestStats {
        val seen = HashSet<V5TradeKey>(staticStats.closedTrades.size + listDelta.trades.size)
        val merged = ArrayList<V5BacktestTrade>(staticStats.closedTrades.size + listDelta.trades.size)
        for (tr in staticStats.closedTrades) {
            if (seen.add(V5TradeKey(tr.symbol, tr.openedAt, tr.closedAt, tr.side, tr.kind))) merged += tr
        }
        for (tr in listDelta.trades) {
            if (!tr.closedDate.isAfter(base.endDate)) continue
            if (seen.add(V5TradeKey(tr.symbol, tr.openedAt, tr.closedAt, tr.side, tr.kind))) merged += tr
        }
        merged.sortWith(compareBy<V5BacktestTrade> { it.closedAt }.thenBy { it.openedAt }.thenBy { it.symbol })
        val ddOverride = listDelta.maxDd.takeIf { it > 0.0 && abs(it - staticStats.maxDd) < 500.0 }
        return buildV5BacktestStatsFromTrades(
            list = list,
            trades = merged,
            startDate = staticStats.startDate,
            endDate = delta.throughDate,
            maxDdOverride = ddOverride,
        )
    }
    return V5BacktestBundle(
        list22 = mergeList(V5BacktestList.LIST_2_2, base.list22, delta.list22),
        list21 = mergeList(V5BacktestList.LIST_2_1, base.list21, delta.list21),
        endDate = delta.throughDate,
        syncedThrough = delta.throughDate,
    )
}

/** Dynamically slices a V5BacktestStats book to an inclusive UTC date range [from]..[to]. */
fun sliceV5Backtest(stats: V5BacktestStats, from: LocalDate, to: LocalDate): V5BacktestStats {
    val clampedFrom = maxOf(from, stats.startDate)
    val clampedTo = minOf(to, stats.endDate)
    if (clampedFrom == stats.startDate && clampedTo == stats.endDate) return stats
    if (clampedFrom.isAfter(clampedTo)) {
        return buildV5BacktestStatsFromTrades(stats.list, emptyList(), clampedFrom, clampedFrom)
    }
    val filtered = stats.closedTrades.filter { !it.closedDate.isBefore(clampedFrom) && !it.closedDate.isAfter(clampedTo) }
    return buildV5BacktestStatsFromTrades(stats.list, filtered, clampedFrom, clampedTo)
}
