package io.github.serogee.signal.data

import android.content.Context
import io.github.serogee.signal.R
import java.io.InputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.zip.GZIPInputStream

/** Individual historical or server-synced Brkt backtest trade. */
data class BrktBacktestTrade(
    val symbol: String,
    val side: Side,
    val openedAt: Long,
    val closedAt: Long,
    val entry: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val slPct: Double,
    val tpPct: Double,
    val score: Int,
    val tier: BrktConfidenceTier,
    val checksMask: Int,
    val priceR: Double,
    val fundingR: Double,
    val netR: Double,
    val won: Boolean,
    val exitWon: Boolean = won,
    val oiChange12h: Double? = null,
    val takerBuyRatio: Double? = null,
) {
    /** UTC calendar date of trade exit (consistent with server daily buckets and backtest heatmaps). */
    val closedDate: LocalDate
        get() = Instant.ofEpochMilli((closedAt - 1L).coerceAtLeast(openedAt)).atZone(ZoneOffset.UTC).toLocalDate()

    val holdMs: Long get() = (closedAt - openedAt).coerceAtLeast(0L)
    val checks: BrktConfidenceChecks get() = decodeBrktChecksMask(checksMask)
}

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

/** Verified Binance FULL 3+0 backtest stats for one confidence floor ([startDate] to [endDate]). */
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
    val startDate: LocalDate = BRKT_BACKTEST_START,
    val closedTrades: List<BrktBacktestTrade> = emptyList(),
    val curve: List<Float> = emptyList(),
    val curvePoints: List<CurvePoint> = emptyList(),
    val shorts: Count = Count(0, 0),
    val longs: Count = Count(0, 0),
    val avgStopPct: Double? = null,
    val avgHoldMs: Long? = null,
    val losingStreak: Int = 0,
) {
    val spanDays: Long
        get() = (ChronoUnit.DAYS.between(startDate, endDate) + 1).coerceAtLeast(1)

    val winRate: Double get() = if (trades == 0) 0.0 else wins.toDouble() / trades
    val rPerTrade: Double get() = if (trades == 0) 0.0 else totalR / trades
    val rPerMonth: Double get() = totalR / (spanDays / DAYS_PER_MONTH)
    val rPerYear: Double get() = totalR / (spanDays / DAYS_PER_YEAR)
    val calmar: Double get() = if (maxDd <= 0.0) 0.0 else rPerYear / maxDd
    val tradesPerWeek: Double get() = trades / (spanDays / 7.0)
}

data class BrktBacktestBundle(
    val low: BrktBacktestStats,
    val med: BrktBacktestStats,
    val high: BrktBacktestStats,
    val endDate: LocalDate = BRKT_BACKTEST_END,
    val years: List<Int> = BRKT_BACKTEST_YEARS,
    val syncedThrough: LocalDate? = null,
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
    val trades: List<BrktBacktestTrade> = emptyList(),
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

/** Appended post-2026-12-24 shadow backtest days synced daily by the server to brktResults/backtestDelta. */
data class BrktBacktestDelta(
    val throughDate: LocalDate,
    val updatedAt: Long,
    val presets: Map<BrktPreset, BrktBacktestPresetDelta>,
)

val BRKT_BACKTEST_START: LocalDate = LocalDate.of(2022, 1, 1)
val BRKT_BACKTEST_END: LocalDate = LocalDate.of(2026, 12, 24)
val BRKT_BACKTEST_YEARS: List<Int> = (2022..2026).toList()

private val BRKT_BACKTEST_START_MS: Long =
    BRKT_BACKTEST_START.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private const val HOUR_MS = 3_600_000L
private const val DAYS_PER_MONTH = 30.4375
private const val DAYS_PER_YEAR = 365.25
private const val GREEN_EPS = 1e-6
private const val V2_MAGIC_0: Byte = 0x42 // 'B'
private const val V2_MAGIC_1: Byte = 0x4B // 'K'
private const val V2_MAGIC_2: Byte = 0x32 // '2'
private const val V3_MAGIC_2: Byte = 0x33 // '3'
private const val V2_MAGIC_3: Byte = 0x00
private const val V3_CAPS_MAGIC_3: Byte = 0x01

private fun rawResOf(preset: BrktPreset): Int = when (preset) {
    BrktPreset.ATR3_RR3 -> R.raw.brkt_backtest_3_3
    BrktPreset.ATR3_RR25 -> R.raw.brkt_backtest_3_25
    BrktPreset.ATR3_RR225 -> R.raw.brkt_backtest_3_225
    BrktPreset.ATR3_RR2 -> R.raw.brkt_backtest_3_2
    BrktPreset.ATR3_RR175 -> R.raw.brkt_backtest_3_175
    BrktPreset.ATR35_RR15 -> R.raw.brkt_backtest_35_15
}

object BrktBacktestData {
    private val cached = mutableMapOf<BrktPreset, Map<BrktCapMode, BrktBacktestBundle>>()

    fun peek(
        preset: BrktPreset = BrktPreset.ATR3_RR2,
        capMode: BrktCapMode = BrktCapMode.CAP_5,
    ): BrktBacktestBundle? = synchronized(this) { cached[preset]?.get(capMode) }

    fun load(
        context: Context,
        preset: BrktPreset = BrktPreset.ATR3_RR2,
        capMode: BrktCapMode = BrktCapMode.CAP_5,
    ): BrktBacktestBundle {
        synchronized(this) {
            val byCap = cached[preset] ?: context.resources
                .openRawResource(rawResOf(preset))
                .use { decodeBrktBacktestAllCaps(it, preset) }
                .also { cached[preset] = it }
            return byCap.getValue(capMode)
        }
    }
}

/** Rounds a [0.0, 1.0] win-rate fraction identically to Format.kt wholePct (BigDecimal HALF_UP). */
fun brktWholeWrPct(winRate: Double): Int {
    if (!winRate.isFinite()) return 0
    return BigDecimal.valueOf(winRate * 100.0).setScale(0, RoundingMode.HALF_UP).toInt()
}

/** Computes the live-synced Backtest win-rate percentage for [preset], [capMode], and [tier]. */
fun brktSyncedWrPct(
    context: Context,
    preset: BrktPreset,
    capMode: BrktCapMode,
    tier: BrktConfidenceTier,
    backtestDelta: BrktBacktestDelta?,
): Int = runCatching {
    val staticBundle = BrktBacktestData.load(context, preset, capMode)
    val stats = mergeBrktBacktest(staticBundle, backtestDelta, preset).of(tier)
    if (stats.trades > 0) brktWholeWrPct(stats.winRate) else preset.staticWrPct(tier)
}.getOrElse { preset.staticWrPct(tier) }

/** Builds full backtest metrics, curve, daily buckets, splits, and drawdown from chronologically sorted trades. */
private fun buildBacktestStatsFromTrades(
    tier: BrktConfidenceTier,
    trades: List<BrktBacktestTrade>,
    startDate: LocalDate,
    endDate: LocalDate,
    minMaxDd: Double = 0.0,
): BrktBacktestStats {
    val startYm = YearMonth.from(startDate)
    val endYm = YearMonth.from(endDate)
    val byMonth = linkedMapOf<YearMonth, Double>()
    var ymCursor = startYm
    while (!ymCursor.isAfter(endYm)) {
        byMonth[ymCursor] = 0.0
        ymCursor = ymCursor.plusMonths(1)
    }
    val byYear = (startDate.year..endDate.year).associateWith { 0.0 }.toMutableMap()

    data class DayAcc(var r: Double = 0.0, var won: Int = 0, var lost: Int = 0)
    val byDay = linkedMapOf<LocalDate, DayAcc>()
    val curve = ArrayList<Float>(trades.size)
    val curvePoints = ArrayList<CurvePoint>(trades.size)

    var wins = 0
    var totalR = 0.0
    var peak = 0.0
    var maxDd = 0.0
    var shortWon = 0
    var shortTotal = 0
    var longWon = 0
    var longTotal = 0
    var stopSum = 0.0
    var holdSum = 0L
    var streak = 0
    var maxStreak = 0

    for (tr in trades) {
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
        stopSum += tr.slPct
        holdSum += tr.holdMs
        totalR += tr.netR
        curve += totalR.toFloat()
        curvePoints += CurvePoint(time = tr.closedAt, r = totalR, won = tr.won)
        if (totalR > peak) peak = totalR
        val dd = peak - totalR
        if (dd > maxDd) maxDd = dd

        val date = tr.closedDate
        val acc = byDay.getOrPut(date) { DayAcc() }
        acc.r += tr.netR
        if (tr.won) acc.won++ else acc.lost++

        val ym = YearMonth.from(date)
        if (ym in byMonth) byMonth[ym] = (byMonth[ym] ?: 0.0) + tr.netR
        if (date.year in byYear) byYear[date.year] = (byYear[date.year] ?: 0.0) + tr.netR
    }

    val days = byDay.entries
        .sortedBy { it.key }
        .map { (date, acc) -> BrktDayBucket(date = date, r = acc.r, won = acc.won, lost = acc.lost) }

    return BrktBacktestStats(
        tier = tier,
        trades = trades.size,
        wins = wins,
        totalR = totalR,
        maxDd = maxOf(maxDd, minMaxDd),
        greenMonths = byMonth.values.count { it > GREEN_EPS },
        totalMonths = byMonth.size,
        greenYears = byYear.values.count { it > GREEN_EPS },
        totalYears = byYear.size,
        days = days,
        endDate = endDate,
        startDate = startDate,
        closedTrades = trades,
        curve = curve,
        curvePoints = curvePoints,
        shorts = Count(shortWon, shortTotal),
        longs = Count(longWon, longTotal),
        avgStopPct = if (trades.isEmpty()) null else stopSum / trades.size,
        avgHoldMs = if (trades.isEmpty()) null else holdSum / trades.size,
        losingStreak = maxStreak,
    )
}

/**
 * Decodes the gzipped BK2\0, BK3\0 (Cap 5 only), or BK3\1 (all 4 cap modes: Cap 5, Off, Cap 3, 3L+3S)
 * Binance FULL 3+0 Brkt3 trade binary into per-cap bundles.
 */
fun decodeBrktBacktestAllCaps(
    stream: InputStream,
    preset: BrktPreset = BrktPreset.ATR3_RR2,
): Map<BrktCapMode, BrktBacktestBundle> {
    val bytes = GZIPInputStream(stream).use { it.readBytes() }
    val isV2 = bytes.size >= 10 &&
        bytes[0] == V2_MAGIC_0 &&
        bytes[1] == V2_MAGIC_1 &&
        bytes[2] == V2_MAGIC_2 &&
        bytes[3] == V2_MAGIC_3
    val isV3Single = bytes.size >= 10 &&
        bytes[0] == V2_MAGIC_0 &&
        bytes[1] == V2_MAGIC_1 &&
        bytes[2] == V3_MAGIC_2 &&
        bytes[3] == V2_MAGIC_3
    val isV3MultiCap = bytes.size >= 10 &&
        bytes[0] == V2_MAGIC_0 &&
        bytes[1] == V2_MAGIC_1 &&
        bytes[2] == V3_MAGIC_2 &&
        bytes[3] == V3_CAPS_MAGIC_3
    val isV3 = isV3Single || isV3MultiCap
    require(isV2 || isV3) { "Unsupported Brkt backtest binary header" }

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
    val lowByCap = BrktCapMode.entries.associateWith { ArrayList<BrktBacktestTrade>(tradeCount) }
    val medByCap = BrktCapMode.entries.associateWith { ArrayList<BrktBacktestTrade>(tradeCount) }
    val highByCap = BrktCapMode.entries.associateWith { ArrayList<BrktBacktestTrade>(tradeCount / 2) }

    repeat(tradeCount) {
        val symIdx = buf.short.toInt() and 0xFFFF
        val maskLo = buf.get().toInt() and 0xFF
        val flags = buf.get().toInt() and 0xFF
        val checksMask = buf.get().toInt() and 0xFF
        val maskHi = buf.get().toInt() and 0xFF
        val bookMask = if (isV3MultiCap) maskLo or (maskHi shl 8) else maskLo
        val openedHour = buf.int.toLong() and 0xFFFFFFFFL
        val holdHours = buf.short.toInt() and 0xFFFF
        val entry = buf.float.toDouble()
        val slPct = buf.float.toDouble()
        val priceR = buf.float.toDouble()
        val fundingR = buf.float.toDouble()
        val oiChange12h = if (isV3) buf.float.toDouble().takeIf(Double::isFinite) else null
        val takerBuyRatio = if (isV3) buf.float.toDouble().takeIf(Double::isFinite) else null

        val side = if ((flags and 1) != 0) Side.SHORT else Side.LONG
        val won = (flags and 2) != 0
        val exitWon = (flags and 4) != 0
        val score = (flags ushr 3) and 7
        val tradeTier = when ((flags ushr 6) and 3) {
            0 -> BrktConfidenceTier.LOW
            1 -> BrktConfidenceTier.MED
            else -> BrktConfidenceTier.HIGH
        }
        val openedAt = BRKT_BACKTEST_START_MS + openedHour * HOUR_MS
        val closedAt = openedAt + holdHours * HOUR_MS
        val tpPct = slPct * preset.rr
        val dir = if (side == Side.LONG) 1.0 else -1.0
        val trade = BrktBacktestTrade(
            symbol = symbols[symIdx],
            side = side,
            openedAt = openedAt,
            closedAt = closedAt,
            entry = entry,
            stopLoss = entry * (1.0 - dir * slPct),
            takeProfit = entry * (1.0 + dir * tpPct),
            slPct = slPct,
            tpPct = tpPct,
            score = score,
            tier = tradeTier,
            checksMask = checksMask,
            priceR = priceR,
            fundingR = fundingR,
            netR = priceR + fundingR,
            won = won,
            exitWon = exitWon,
            oiChange12h = oiChange12h,
            takerBuyRatio = takerBuyRatio,
        )
        if (isV3MultiCap) {
            for (cap in BrktCapMode.entries) {
                val capBits = (bookMask ushr cap.bitOffset) and 7
                if ((capBits and 1) != 0) lowByCap.getValue(cap) += trade
                if ((capBits and 2) != 0) medByCap.getValue(cap) += trade
                if ((capBits and 4) != 0) highByCap.getValue(cap) += trade
            }
        } else {
            if ((bookMask and 1) != 0) lowByCap.getValue(BrktCapMode.CAP_5) += trade
            if ((bookMask and 2) != 0) medByCap.getValue(BrktCapMode.CAP_5) += trade
            if ((bookMask and 4) != 0) highByCap.getValue(BrktCapMode.CAP_5) += trade
        }
    }

    if (!isV3MultiCap) {
        val cap5Bundle = BrktBacktestBundle(
            low = buildBacktestStatsFromTrades(BrktConfidenceTier.LOW, lowByCap.getValue(BrktCapMode.CAP_5), BRKT_BACKTEST_START, BRKT_BACKTEST_END),
            med = buildBacktestStatsFromTrades(BrktConfidenceTier.MED, medByCap.getValue(BrktCapMode.CAP_5), BRKT_BACKTEST_START, BRKT_BACKTEST_END),
            high = buildBacktestStatsFromTrades(BrktConfidenceTier.HIGH, highByCap.getValue(BrktCapMode.CAP_5), BRKT_BACKTEST_START, BRKT_BACKTEST_END),
        )
        return BrktCapMode.entries.associateWith { cap5Bundle }
    }

    return BrktCapMode.entries.associateWith { cap ->
        BrktBacktestBundle(
            low = buildBacktestStatsFromTrades(BrktConfidenceTier.LOW, lowByCap.getValue(cap), BRKT_BACKTEST_START, BRKT_BACKTEST_END),
            med = buildBacktestStatsFromTrades(BrktConfidenceTier.MED, medByCap.getValue(cap), BRKT_BACKTEST_START, BRKT_BACKTEST_END),
            high = buildBacktestStatsFromTrades(BrktConfidenceTier.HIGH, highByCap.getValue(cap), BRKT_BACKTEST_START, BRKT_BACKTEST_END),
        )
    }
}

/** Decodes a single cap mode from the gzipped BK2\0, BK3\0, or BK3\1 Binance FULL 3+0 Brkt3 trade binary. */
fun decodeBrktBacktest(
    stream: InputStream,
    preset: BrktPreset = BrktPreset.ATR3_RR2,
    capMode: BrktCapMode = BrktCapMode.CAP_5,
): BrktBacktestBundle = decodeBrktBacktestAllCaps(stream, preset).getValue(capMode)

private data class TradeDedupKey(
    val symbol: String,
    val openedAt: Long,
    val closedAt: Long,
    val side: Side,
)

/**
 * Merges server-synced trades and daily buckets strictly after [BRKT_BACKTEST_END] onto the bundled 2021 to 2026 binary.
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

        val validExtraDays = linkedMapOf<LocalDate, BrktDayBucket>()
        for (d in extra.days) {
            if (d.date.isAfter(BRKT_BACKTEST_END) && !d.date.isAfter(endDate) && d.trades > 0) {
                validExtraDays[d.date] = d
            }
        }
        val extraDayTradeCount = validExtraDays.values.sumOf { it.trades }

        val mergedTrades = LinkedHashMap<TradeDedupKey, BrktBacktestTrade>(base.closedTrades.size + extra.trades.size)
        for (tr in base.closedTrades) {
            if (!tr.closedDate.isAfter(BRKT_BACKTEST_END)) {
                mergedTrades[TradeDedupKey(tr.symbol, tr.openedAt, tr.closedAt, tr.side)] = tr
            }
        }
        var addedTradeCount = 0
        for (tr in extra.trades) {
            val d = tr.closedDate
            if (d.isAfter(BRKT_BACKTEST_END) && !d.isAfter(endDate)) {
                val key = TradeDedupKey(tr.symbol, tr.openedAt, tr.closedAt, tr.side)
                if (key !in mergedTrades) addedTradeCount++
                mergedTrades[key] = tr
            }
        }

        // Full v3 trade-level delta (or zero extra days): rebuild all metrics directly from merged trades.
        if (addedTradeCount >= extraDayTradeCount) {
            val sortedTrades = mergedTrades.values.sortedWith(
                compareBy<BrktBacktestTrade> { it.closedAt }.thenBy { it.openedAt }.thenBy { it.symbol },
            )
            return buildBacktestStatsFromTrades(
                tier = tier,
                trades = sortedTrades,
                startDate = BRKT_BACKTEST_START,
                endDate = endDate,
                minMaxDd = maxOf(base.maxDd, extra.maxDd),
            )
        }

        // Backward-compatible fallback when a legacy delta supplies day buckets without individual trade rows.
        val mergedByDate = linkedMapOf<LocalDate, BrktDayBucket>()
        for (d in base.days) {
            if (!d.date.isAfter(BRKT_BACKTEST_END)) mergedByDate[d.date] = d
        }
        mergedByDate.putAll(validExtraDays)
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
        val sortedTrades = mergedTrades.values.sortedWith(
            compareBy<BrktBacktestTrade> { it.closedAt }.thenBy { it.openedAt }.thenBy { it.symbol },
        )
        return base.copy(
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
            closedTrades = sortedTrades,
        )
    }

    return BrktBacktestBundle(
        low = mergeTier(BrktConfidenceTier.LOW),
        med = mergeTier(BrktConfidenceTier.MED),
        high = mergeTier(BrktConfidenceTier.HIGH),
        endDate = endDate,
        years = years,
        syncedThrough = endDate,
    )
}

/**
 * Slices [stats] to the inclusive UTC date window [[fromDate], [toDate]] and recomputes exact hero metrics,
 * trade-level MaxDD, Calmar, equity curve, side splits, daily buckets, and filtered trade list.
 */
fun sliceBrktBacktest(
    stats: BrktBacktestStats,
    fromDate: LocalDate,
    toDate: LocalDate,
): BrktBacktestStats {
    val from = if (fromDate.isBefore(stats.startDate)) stats.startDate else fromDate
    val to = if (toDate.isAfter(stats.endDate)) stats.endDate else toDate
    if (from == stats.startDate && to == stats.endDate) return stats
    if (from.isAfter(to)) {
        return buildBacktestStatsFromTrades(stats.tier, emptyList(), from, from)
    }
    val filteredTrades = stats.closedTrades.filter { tr ->
        val d = tr.closedDate
        !d.isBefore(from) && !d.isAfter(to)
    }
    if (stats.closedTrades.isNotEmpty()) {
        return buildBacktestStatsFromTrades(stats.tier, filteredTrades, from, to)
    }
    // Fallback if a synthetic test stats object has day buckets without trade records.
    val filteredDays = stats.days.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }
    val byMonth = linkedMapOf<YearMonth, Double>()
    var cursor = YearMonth.from(from)
    val endYm = YearMonth.from(to)
    while (!cursor.isAfter(endYm)) {
        byMonth[cursor] = 0.0
        cursor = cursor.plusMonths(1)
    }
    val byYear = (from.year..to.year).associateWith { 0.0 }.toMutableMap()
    var totalR = 0.0
    var wins = 0
    var losses = 0
    for (d in filteredDays) {
        totalR += d.r
        wins += d.won
        losses += d.lost
        byMonth[d.yearMonth] = (byMonth[d.yearMonth] ?: 0.0) + d.r
        byYear[d.date.year] = (byYear[d.date.year] ?: 0.0) + d.r
    }
    return BrktBacktestStats(
        tier = stats.tier,
        trades = wins + losses,
        wins = wins,
        totalR = totalR,
        maxDd = 0.0,
        greenMonths = byMonth.values.count { it > GREEN_EPS },
        totalMonths = byMonth.size,
        greenYears = byYear.values.count { it > GREEN_EPS },
        totalYears = byYear.size,
        days = filteredDays,
        endDate = to,
        startDate = from,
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

/** Returns (green active calendar years, total active calendar years) for the given daily buckets. */
fun brktGreenYears(days: List<BrktDayBucket>): Pair<Int, Int> {
    val byYear = days.filter { it.trades > 0 }.groupBy { it.date.year }
    if (byYear.isEmpty()) return 0 to 0
    val green = byYear.values.count { list -> list.sumOf { it.r } > GREEN_EPS }
    return green to byYear.size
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
