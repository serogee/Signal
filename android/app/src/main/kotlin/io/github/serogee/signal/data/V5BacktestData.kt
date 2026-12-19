package io.github.serogee.signal.data

import android.content.Context
import io.github.serogee.signal.R
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.YearMonth
import java.util.zip.GZIPInputStream

/** Verified 2021 to 2026 V5 1m/15m 4%/8% backtest list sizes (matching Settings spikeCoins 2 or 1). */
enum class V5BacktestList(val label: String, val spikeCoins: Int) {
    LIST_2_2("2+2 list", 2),
    LIST_2_1("2+1 list", 1);

    companion object {
        fun forSpikeCoins(spikeCoins: Int): V5BacktestList =
            if (spikeCoins == 1) LIST_2_1 else LIST_2_2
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
) {
    val winRate: Double get() = if (trades == 0) 0.0 else wins.toDouble() / trades
    val rPerMonth: Double get() = totalR / V5_BACKTEST_MONTHS
    val rPerYear: Double get() = totalR / V5_BACKTEST_YEAR_SPAN
    val calmar: Double get() = if (maxDd <= 0.0) 0.0 else totalR / maxDd
    val tradesPerWeek: Double get() = trades / V5_BACKTEST_WEEKS
}

data class V5BacktestBundle(
    val list22: V5BacktestStats,
    val list21: V5BacktestStats,
) {
    fun of(list: V5BacktestList): V5BacktestStats = when (list) {
        V5BacktestList.LIST_2_2 -> list22
        V5BacktestList.LIST_2_1 -> list21
    }
}

val V5_BACKTEST_START: LocalDate = LocalDate.of(2021, 1, 1)
val V5_BACKTEST_END: LocalDate = LocalDate.of(2026, 12, 3)
val V5_BACKTEST_YEARS: List<Int> = (2021..2026).toList()

private const val V5_TOTAL_DAYS = 2177
private const val V5_BACKTEST_MONTHS = 71.0
private const val V5_BACKTEST_YEAR_SPAN = 5.92
private const val V5_BACKTEST_WEEKS = 309.0

// Trade-level max drawdown verified on Jan 2021 to Dec 2026 Binance 1m replay (1m/15m, 4%/8%, all 3 filters, after fees & funding).
private val V5_BACKTEST_MAX_DD = mapOf(
    V5BacktestList.LIST_2_2 to 115.5,
    V5BacktestList.LIST_2_1 to 106.7,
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

/** Decodes the gzipped binary 2021 to 2026 Binance 1m V5 daily R payload into typed per-list stats. */
fun decodeV5Backtest(stream: InputStream): V5BacktestBundle {
    val bytes = GZIPInputStream(stream).use { it.readBytes() }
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
            if (dayIdx in 0 until V5_TOTAL_DAYS) {
                val date = V5_BACKTEST_START.plusDays(dayIdx.toLong())
                val r = rCents / 100.0
                days += BrktDayBucket(date, r, won, lost)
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
            maxDd = V5_BACKTEST_MAX_DD.getValue(list),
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
