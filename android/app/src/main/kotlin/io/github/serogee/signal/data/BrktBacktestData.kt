package io.github.serogee.signal.data

import android.content.Context
import io.github.serogee.signal.R
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.zip.GZIPInputStream

/** Daily realized R bucket shared by Live and Backtest Bars and Heatmap visuals. */
data class BrktDayBucket(
    val date: LocalDate,
    val r: Double,
    val won: Int,
    val lost: Int,
) {
    val trades get() = won + lost
    val yearMonth: YearMonth get() = YearMonth.from(date)
}

data class BrktMonthBucket(
    val yearMonth: YearMonth,
    val r: Double,
    val won: Int,
    val lost: Int,
) {
    val trades get() = won + lost
}

data class BrktQuarterRow(
    val year: Int,
    val quarter: Int,
    val months: List<BrktMonthBucket?>,
    val r: Double,
    val won: Int,
    val lost: Int,
) {
    val trades get() = won + lost
}

data class BrktYearQuarterBlock(
    val year: Int,
    val r: Double,
    val greenMonths: Int,
    val activeMonths: Int,
    val quarters: List<BrktQuarterRow>,
)

/** Sunday-start calendar row (days always has 7 slots: index 0 = Sunday .. index 6 = Saturday). */
data class BrktCalendarWeekRow(
    val yearMonth: YearMonth,
    val weekIndex: Int,
    val days: List<BrktDayBucket?>,
    val r: Double,
    val won: Int,
    val lost: Int,
) {
    val trades get() = won + lost
    val firstDay: LocalDate get() = days.firstNotNullOf { it?.date }
    val lastDay: LocalDate get() = days.last { it != null }!!.date
}

data class BrktMonthCalendarBlock(
    val yearMonth: YearMonth,
    val r: Double,
    val greenDays: Int,
    val activeDays: Int,
    val weeks: List<BrktCalendarWeekRow>,
)

/** Verified Binance FULL 3+0 backtest stats for one confidence floor (2021 to [endDate]). */
data class BrktBacktestStats(
    val tier: BrktConfidenceTier,
    val trades: Int,
    val wins: Int,
    val totalR: Double,
    val maxDd: Double,
    val greenMonths: Int,
    val totalMonths: Int,
    val greenYears: Int,
    val totalYears: Int,
    val days: List<BrktDayBucket>,
    val endDate: LocalDate = BRKT_BACKTEST_END,
) {
    private val spanDays: Double
        get() = (ChronoUnit.DAYS.between(BRKT_BACKTEST_START, endDate) + 1).coerceAtLeast(1).toDouble()

    val winRate: Double get() = if (trades == 0) 0.0 else wins.toDouble() / trades
    val rPerMonth: Double get() = totalR / (spanDays / DAYS_PER_MONTH)
    val rPerYear: Double get() = totalR / (spanDays / DAYS_PER_YEAR)
    val calmar: Double get() = if (maxDd <= 0.0) 0.0 else totalR / maxDd
    val tradesPerWeek: Double get() = trades / (spanDays / 7.0)
}

data class BrktBacktestBundle(
    val low: BrktBacktestStats,
    val med: BrktBacktestStats,
    val high: BrktBacktestStats,
    val endDate: LocalDate = BRKT_BACKTEST_END,
    val years: List<Int> = BRKT_BACKTEST_YEARS,
) {
    fun of(tier: BrktConfidenceTier): BrktBacktestStats = when (tier) {
        BrktConfidenceTier.LOW -> low
        BrktConfidenceTier.MED -> med
        BrktConfidenceTier.HIGH -> high
    }
}

data class BrktBacktestTierDelta(
    val maxDd: Double,
    val days: List<BrktDayBucket>,
)

data class BrktBacktestPresetDelta(
    val low: BrktBacktestTierDelta,
    val med: BrktBacktestTierDelta,
    val high: BrktBacktestTierDelta,
) {
    fun of(tier: BrktConfidenceTier): BrktBacktestTierDelta = when (tier) {
        BrktConfidenceTier.LOW -> low
        BrktConfidenceTier.MED -> med
        BrktConfidenceTier.HIGH -> high
    }
}

/** Appended post-2026-12-17 shadow backtest days synced daily by the server to brktResults/backtestDelta. */
data class BrktBacktestDelta(
    val throughDate: LocalDate,
    val updatedAt: Long,
    val presets: Map<BrktPreset, BrktBacktestPresetDelta>,
)

val BRKT_BACKTEST_START: LocalDate = LocalDate.of(2021, 1, 1)
val BRKT_BACKTEST_END: LocalDate = LocalDate.of(2026, 12, 17)
val BRKT_BACKTEST_YEARS: List<Int> = (2021..2026).toList()

private const val TOTAL_BACKTEST_DAYS = 2177
private const val DAYS_PER_MONTH = 30.4375
private const val DAYS_PER_YEAR = 365.25
private const val GREEN_EPS = 1e-6

// Trade-level max drawdown verified on full 686-symbol Binance 3+0, btc30 off, 2-12% SL, after funding & fees.
private val BACKTEST_MAX_DD = mapOf(
    BrktPreset.ATR3_RR2 to mapOf(
        BrktConfidenceTier.LOW to 49.0,
        BrktConfidenceTier.MED to 29.3,
        BrktConfidenceTier.HIGH to 24.2,
    ),
    BrktPreset.ATR3_RR175 to mapOf(
        BrktConfidenceTier.LOW to 43.7,
        BrktConfidenceTier.MED to 25.9,
        BrktConfidenceTier.HIGH to 19.2,
    ),
    BrktPreset.ATR35_RR15 to mapOf(
        BrktConfidenceTier.LOW to 36.6,
        BrktConfidenceTier.MED to 26.2,
        BrktConfidenceTier.HIGH to 19.2,
    ),
)

private val TIER_ORDER = listOf(BrktConfidenceTier.LOW, BrktConfidenceTier.MED, BrktConfidenceTier.HIGH)

private fun rawResOf(preset: BrktPreset): Int = when (preset) {
    BrktPreset.ATR3_RR2 -> R.raw.brkt_backtest_3_2
    BrktPreset.ATR3_RR175 -> R.raw.brkt_backtest_3_175
    BrktPreset.ATR35_RR15 -> R.raw.brkt_backtest_35_15
}

object BrktBacktestData {
    private val cached = mutableMapOf<BrktPreset, BrktBacktestBundle>()

    fun load(context: Context, preset: BrktPreset = BrktPreset.ATR3_RR2): BrktBacktestBundle {
        synchronized(this) {
            cached[preset]?.let { return it }
            return context.resources.openRawResource(rawResOf(preset)).use { decodeBrktBacktest(it, preset) }.also {
                cached[preset] = it
            }
        }
    }
}

/** Decodes the gzipped binary 2021 to 2026 Binance FULL 3+0 daily R payload into typed per-tier stats. */
fun decodeBrktBacktest(stream: InputStream, preset: BrktPreset = BrktPreset.ATR3_RR2): BrktBacktestBundle {
    val bytes = GZIPInputStream(stream).use { it.readBytes() }
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val ddByTier = BACKTEST_MAX_DD.getValue(preset)
    val byTier = mutableMapOf<BrktConfidenceTier, BrktBacktestStats>()
    for (tier in TIER_ORDER) {
        val count = buf.short.toInt() and 0xFFFF
        val days = ArrayList<BrktDayBucket>(count)
        var totalR = 0.0
        var wins = 0
        var losses = 0
        val byMonth = mutableMapOf<YearMonth, Int>()
        val byYear = mutableMapOf<Int, Int>()
        for (y in BRKT_BACKTEST_YEARS) {
            byYear[y] = 0
            for (m in 1..12) byMonth[YearMonth.of(y, m)] = 0
        }
        repeat(count) {
            val dayIdx = buf.short.toInt() and 0xFFFF
            val rCents = buf.short.toInt()
            val won = buf.get().toInt() and 0xFF
            val lost = buf.get().toInt() and 0xFF
            if (dayIdx in 0 until TOTAL_BACKTEST_DAYS) {
                val date = BRKT_BACKTEST_START.plusDays(dayIdx.toLong())
                val r = rCents / 100.0
                days += BrktDayBucket(date, r, won, lost)
                totalR += r
                wins += won
                losses += lost
                val ym = YearMonth.from(date)
                byMonth[ym] = (byMonth[ym] ?: 0) + rCents
                byYear[date.year] = (byYear[date.year] ?: 0) + rCents
            }
        }
        byTier[tier] = BrktBacktestStats(
            tier = tier,
            trades = wins + losses,
            wins = wins,
            totalR = totalR,
            maxDd = ddByTier.getValue(tier),
            greenMonths = byMonth.values.count { it > 0 },
            totalMonths = byMonth.size,
            greenYears = byYear.values.count { it > 0 },
            totalYears = byYear.size,
            days = days,
        )
    }
    return BrktBacktestBundle(
        low = byTier.getValue(BrktConfidenceTier.LOW),
        med = byTier.getValue(BrktConfidenceTier.MED),
        high = byTier.getValue(BrktConfidenceTier.HIGH),
    )
}

/**
 * Merges server-synced daily buckets strictly after [BRKT_BACKTEST_END] onto the bundled 2021 to 2026 binary.
 * Falls back cleanly to [staticBundle] when [delta] is absent, stale, or missing the active preset.
 */
fun mergeBrktBacktest(
    staticBundle: BrktBacktestBundle,
    delta: BrktBacktestDelta?,
    preset: BrktPreset,
): BrktBacktestBundle {
    if (delta == null || !delta.throughDate.isAfter(BRKT_BACKTEST_END)) return staticBundle
    val presetDelta = delta.presets[preset] ?: return staticBundle
    val endDate = delta.throughDate
    val years = (BRKT_BACKTEST_START.year..endDate.year).toList()
    val endYm = YearMonth.from(endDate)

    fun mergeTier(tier: BrktConfidenceTier): BrktBacktestStats {
        val base = staticBundle.of(tier)
        val extra = presetDelta.of(tier)
        val mergedByDate = linkedMapOf<LocalDate, BrktDayBucket>()
        for (d in base.days) {
            if (!d.date.isAfter(BRKT_BACKTEST_END)) mergedByDate[d.date] = d
        }
        for (d in extra.days) {
            if (d.date.isAfter(BRKT_BACKTEST_END) && !d.date.isAfter(endDate) && d.trades > 0) {
                mergedByDate[d.date] = d
            }
        }
        val days = mergedByDate.values.sortedBy { it.date }
        val byMonth = linkedMapOf<YearMonth, Double>()
        var cursor = YearMonth.from(BRKT_BACKTEST_START)
        while (!cursor.isAfter(endYm)) {
            byMonth[cursor] = 0.0
            cursor = cursor.plusMonths(1)
        }
        val byYear = years.associateWith { 0.0 }.toMutableMap()
        var totalR = 0.0
        var wins = 0
        var losses = 0
        for (d in days) {
            totalR += d.r
            wins += d.won
            losses += d.lost
            val ym = d.yearMonth
            byMonth[ym] = (byMonth[ym] ?: 0.0) + d.r
            byYear[d.date.year] = (byYear[d.date.year] ?: 0.0) + d.r
        }
        return BrktBacktestStats(
            tier = tier,
            trades = wins + losses,
            wins = wins,
            totalR = totalR,
            maxDd = maxOf(base.maxDd, extra.maxDd),
            greenMonths = byMonth.values.count { it > GREEN_EPS },
            totalMonths = byMonth.size,
            greenYears = byYear.values.count { it > GREEN_EPS },
            totalYears = years.size,
            days = days,
            endDate = endDate,
        )
    }

    return BrktBacktestBundle(
        low = mergeTier(BrktConfidenceTier.LOW),
        med = mergeTier(BrktConfidenceTier.MED),
        high = mergeTier(BrktConfidenceTier.HIGH),
        endDate = endDate,
        years = years,
    )
}

/** Converts live server BrktDailyStat records into sorted BrktDayBuckets. */
fun brktLiveDayBuckets(daily: List<BrktDailyStat>): List<BrktDayBucket> =
    daily.mapNotNull { stat ->
        runCatching { LocalDate.parse(stat.day) }.getOrNull()?.let { date ->
            BrktDayBucket(date, stat.r, stat.won, stat.lost)
        }
    }.sortedBy { it.date }

/** Returns (green active months, total active months) for the given daily buckets. */
fun brktGreenMonths(days: List<BrktDayBucket>): Pair<Int, Int> {
    val byMonth = brktGroupByMonthBars(days).filter { it.trades > 0 }
    return byMonth.count { it.r > GREEN_EPS } to byMonth.size
}

/** Aggregates daily buckets into chronological monthly buckets for dense R bar charts. */
fun brktGroupByMonthBars(days: List<BrktDayBucket>, fillGaps: Boolean = false): List<BrktMonthBucket> {
    if (days.isEmpty()) return emptyList()
    val byYm = linkedMapOf<YearMonth, MutableList<BrktDayBucket>>()
    for (day in days.sortedBy { it.date }) {
        byYm.getOrPut(day.yearMonth) { mutableListOf() } += day
    }
    val keys = if (fillGaps) {
        val first = byYm.keys.first()
        val last = byYm.keys.last()
        buildList {
            var cur = first
            while (!cur.isAfter(last)) {
                add(cur)
                cur = cur.plusMonths(1)
            }
        }
    } else {
        byYm.keys.sorted()
    }
    return keys.map { ym ->
        val list = byYm[ym].orEmpty()
        BrktMonthBucket(
            yearMonth = ym,
            r = list.sumOf { it.r },
            won = list.sumOf { it.won },
            lost = list.sumOf { it.lost },
        )
    }
}

/**
 * Groups daily buckets into newest-first Year blocks containing Quarterly rows ordered Q4 (Oct-Dec)
 * down to Q1 (Jan-Mar), while keeping months left-to-right within each row.
 * When [includeEmptyQuarters] is false (Live mode), quarters with zero activity are omitted to keep the card compact.
 */
fun brktGroupByYearQuarters(
    days: List<BrktDayBucket>,
    years: List<Int>? = null,
    includeEmptyQuarters: Boolean = true,
): List<BrktYearQuarterBlock> {
    val byYm = brktGroupByMonthBars(days).associateBy { it.yearMonth }
    val yearList = (years ?: byYm.keys.map { it.year }.distinct().sorted()).sortedDescending()
    return yearList.mapNotNull { year ->
        val monthsOfYear = (1..12).map { m -> byYm[YearMonth.of(year, m)] }
        val activeMonths = monthsOfYear.filterNotNull().filter { it.trades > 0 }
        val quarters = (3 downTo 0).mapNotNull { qi ->
            val slice = (0..2).map { off -> monthsOfYear[qi * 3 + off] }
            val won = slice.sumOf { it?.won ?: 0 }
            val lost = slice.sumOf { it?.lost ?: 0 }
            if (!includeEmptyQuarters && won + lost == 0) return@mapNotNull null
            BrktQuarterRow(
                year = year,
                quarter = qi + 1,
                months = slice,
                r = slice.sumOf { it?.r ?: 0.0 },
                won = won,
                lost = lost,
            )
        }
        if (quarters.isEmpty()) return@mapNotNull null
        BrktYearQuarterBlock(
            year = year,
            r = activeMonths.sumOf { it.r },
            greenMonths = activeMonths.count { it.r > GREEN_EPS },
            activeMonths = activeMonths.size,
            quarters = quarters,
        )
    }
}

/**
 * Groups daily buckets into newest-first monthly calendar blocks with the latest week at the top,
 * Sunday-start columns (index 0 = Sunday .. 6 = Saturday), and unboxed weekly row totals (R, won, lost).
 */
fun brktGroupBySundayCalendar(
    days: List<BrktDayBucket>,
    months: List<YearMonth>? = null,
    maxDate: LocalDate? = null,
): List<BrktMonthCalendarBlock> {
    val byDate = days.associateBy { it.date }
    val monthList = (months ?: days.map { it.yearMonth }.distinct().sorted()).sortedDescending()
    return monthList.map { ym ->
        val lastDay = if (maxDate != null && ym == YearMonth.from(maxDate)) {
            maxDate.dayOfMonth.coerceIn(1, ym.lengthOfMonth())
        } else {
            ym.lengthOfMonth()
        }
        val monthDays = (1..lastDay).map { dayOfMonth ->
            val date = ym.atDay(dayOfMonth)
            byDate[date] ?: BrktDayBucket(date, 0.0, 0, 0)
        }
        val rows = mutableListOf<BrktCalendarWeekRow>()
        var slots = arrayOfNulls<BrktDayBucket>(7)
        var weekIdx = 0
        fun flush() {
            val present = slots.filterNotNull()
            if (present.isEmpty()) return
            rows += BrktCalendarWeekRow(
                yearMonth = ym,
                weekIndex = weekIdx++,
                days = slots.toList(),
                r = present.sumOf { it.r },
                won = present.sumOf { it.won },
                lost = present.sumOf { it.lost },
            )
            slots = arrayOfNulls(7)
        }
        for (bucket in monthDays) {
            val col = bucket.date.dayOfWeek.value % 7 // Sunday = 0 .. Saturday = 6
            if (col == 0 && slots.any { it != null }) flush()
            slots[col] = bucket
        }
        flush()
        val active = monthDays.filter { it.trades > 0 }
        BrktMonthCalendarBlock(
            yearMonth = ym,
            r = monthDays.sumOf { it.r },
            greenDays = active.count { it.r > GREEN_EPS },
            activeDays = active.size,
            weeks = rows.reversed(),
        )
    }
}
