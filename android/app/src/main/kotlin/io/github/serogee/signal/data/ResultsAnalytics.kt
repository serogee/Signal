package io.github.serogee.signal.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val ANALYTICS_DAY_MS = 86_400_000.0
private const val ANALYTICS_MIN_MS = 60_000L
private const val ANALYTICS_DAYS_PER_MONTH = 30.4375
private const val ANALYTICS_DAYS_PER_YEAR = 365.25
private const val ANALYTICS_EPS = 1e-6
private const val LIVE_SPAN_CLOCK_SKEW_DAYS = 5.0 / 1440.0

/** Selectable return-pace modes inside the tappable CAGR KPI tile dropdown. */
enum class CagrMetricMode(
    val key: String,
    val tileLabel: String,
    val menuLabel: String,
    val riskPct: Double?,
) {
    CAGR_05("cagr_05", "CAGR 0.5%", "CAGR (0.5% risk)", 0.5),
    CAGR_10("cagr_10", "CAGR 1%", "CAGR (1% risk)", 1.0),
    CAGR_15("cagr_15", "CAGR 1.5%", "CAGR (1.5% risk)", 1.5),
    CAGR_20("cagr_20", "CAGR 2%", "CAGR (2% risk)", 2.0),
    R_PER_YEAR("r_yr", "R / yr", "Avg / year (R)", null),
    R_PER_MONTH("r_mo", "R / mo", "Avg / month (R)", null);

    companion object {
        fun of(key: String?): CagrMetricMode = entries.find { it.key == key } ?: CAGR_10
    }
}

/** Semantic color tone for pure data metrics (mapped to theme Colors in UI). */
enum class MetricTone { POSITIVE, NEGATIVE, NEUTRAL, MUTED }

data class FormattedMetric(
    val text: String,
    val tone: MetricTone,
)

/** Chronological closed-trade point for analytics calculations. */
data class AnalyticsTrade(
    val timeMs: Long,
    val deltaR: Double,
    val won: Boolean,
)

sealed interface LastLoseStreakState {
    data object None : LastLoseStreakState
    data object Active : LastLoseStreakState
    data class Elapsed(val durationMs: Long) : LastLoseStreakState
}

/** Pure computed performance metrics shared by Brkt3 Live, Brkt3 Backtest, V5 Live, and V5 Backtest. */
data class ResultsAnalytics(
    val trades: Int,
    val spanDays: Double,
    val totalR: Double,
    val maxDdAbs: Double,
    val sharpe: Double?,
    val calmar: Double?,
    val dayWrPct: Int?,
    val maxLoseStreak: Int?,
    val lastLoseStreak: LastLoseStreakState,
    val maxLosingDays: Int?,
    val maxUnderwaterMs: Long?,
    val avgUnderwaterMs: Long?,
    private val tradeSeq: List<AnalyticsTrade>,
    private val hasValidTradeSeq: Boolean,
) {
    fun formatSharpe(): FormattedMetric {
        val v = sharpe ?: return FormattedMetric("-", MetricTone.MUTED)
        if (!v.isFinite()) return FormattedMetric("-", MetricTone.MUTED)
        val rounded = BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP)
        if (rounded.compareTo(BigDecimal.ZERO) == 0) {
            return FormattedMetric("0.00", MetricTone.NEUTRAL)
        }
        val neg = rounded < BigDecimal.ZERO
        val mag = rounded.abs().toPlainString()
        return FormattedMetric(
            text = if (neg) "\u2212$mag" else mag,
            tone = if (neg) MetricTone.NEGATIVE else MetricTone.NEUTRAL,
        )
    }

    fun formatCalmar(): FormattedMetric {
        val v = calmar ?: return FormattedMetric("-", MetricTone.MUTED)
        if (!v.isFinite()) return FormattedMetric("-", MetricTone.MUTED)
        val rounded = BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP)
        if (rounded.compareTo(BigDecimal.ZERO) == 0) {
            return FormattedMetric("0.0", MetricTone.NEUTRAL)
        }
        val neg = rounded < BigDecimal.ZERO
        val mag = rounded.abs().toPlainString()
        return FormattedMetric(
            text = if (neg) "\u2212$mag" else mag,
            tone = if (neg) MetricTone.NEGATIVE else MetricTone.NEUTRAL,
        )
    }

    fun evaluatePace(mode: CagrMetricMode): FormattedMetric = when (mode) {
        CagrMetricMode.R_PER_MONTH -> {
            if (trades <= 0 || spanDays < 28.0) {
                FormattedMetric("-", MetricTone.MUTED)
            } else {
                val rMo = totalR / (spanDays / ANALYTICS_DAYS_PER_MONTH)
                formatSignedRMetric(rMo, prefix = "")
            }
        }
        CagrMetricMode.R_PER_YEAR -> {
            if (trades <= 0 || spanDays < 90.0) {
                FormattedMetric("-", MetricTone.MUTED)
            } else {
                val rYr = totalR / (spanDays / ANALYTICS_DAYS_PER_YEAR)
                val prefix = if (spanDays < 365.0) "~" else ""
                formatSignedRMetric(rYr, prefix = prefix)
            }
        }
        else -> {
            val riskPct = mode.riskPct ?: 1.0
            if (!hasValidTradeSeq || tradeSeq.isEmpty() || spanDays < 90.0) {
                FormattedMetric("-", MetricTone.MUTED)
            } else {
                evaluateCompoundedCagr(tradeSeq, spanDays, riskPct)
            }
        }
    }
}

/** Picks default CAGR risk mode from Bot settings (% Balance mode) or falls back to 1% risk. */
fun defaultCagrMetricMode(botSettings: BrktBotSettings?): CagrMetricMode {
    if (botSettings == null || botSettings.riskMode != BotRiskMode.PCT) return CagrMetricMode.CAGR_10
    val pct = botSettings.riskPct
    return when {
        abs(pct - 0.5) < 1e-6 -> CagrMetricMode.CAGR_05
        abs(pct - 1.0) < 1e-6 -> CagrMetricMode.CAGR_10
        abs(pct - 1.5) < 1e-6 -> CagrMetricMode.CAGR_15
        abs(pct - 2.0) < 1e-6 -> CagrMetricMode.CAGR_20
        else -> CagrMetricMode.CAGR_10
    }
}

/**
 * Computes normalized Live span days clamped by span ceiling (Day=1, Week<=7, Month<=30, All=unclamped)
 * and clamped forward to [accountAllFromMs] so brand-new accounts do not pad fake zero days on Month/Week.
 */
fun computeLiveSpanDays(
    hasTrades: Boolean,
    periodFromMs: Long,
    accountAllFromMs: Long?,
    nowMs: Long,
    maxSpanDays: Double?,
): Double {
    if (!hasTrades || periodFromMs <= 0L) return 0.0
    val effectiveFrom = if (accountAllFromMs != null && accountAllFromMs > periodFromMs) {
        accountAllFromMs
    } else {
        periodFromMs
    }
    val clampedByAccount = effectiveFrom != periodFromMs
    val raw = ((nowMs - effectiveFrom).coerceAtLeast(ANALYTICS_DAY_MS.toLong()) / ANALYTICS_DAY_MS).coerceAtLeast(1.0)
    if (maxSpanDays == null) return raw
    val adjusted = if (!clampedByAccount && raw >= maxSpanDays - LIVE_SPAN_CLOCK_SKEW_DAYS) {
        maxSpanDays
    } else {
        raw
    }
    return minOf(adjusted, maxSpanDays)
}

/** Extracts chronological trades from Live full-history curvePoints (or un-truncated float curve fallback). */
fun extractLiveAnalyticsTrades(
    trades: Int,
    curvePoints: List<CurvePoint>,
    curve: List<Float>,
): Pair<List<AnalyticsTrade>, Boolean> {
    if (trades <= 0) return emptyList<AnalyticsTrade>() to false
    if (curvePoints.size == trades) {
        val out = ArrayList<AnalyticsTrade>(trades)
        var prev = 0.0
        for (pt in curvePoints) {
            val delta = pt.r - prev
            prev = pt.r
            val won = pt.won ?: (delta > 1e-9)
            out += AnalyticsTrade(timeMs = pt.time, deltaR = delta, won = won)
        }
        return out to true
    }
    if (curve.size == trades) {
        val out = ArrayList<AnalyticsTrade>(trades)
        var prev = 0.0
        for (r in curve) {
            val cur = r.toDouble()
            val delta = cur - prev
            prev = cur
            out += AnalyticsTrade(timeMs = 0L, deltaR = delta, won = delta > 1e-9)
        }
        return out to false
    }
    return emptyList<AnalyticsTrade>() to false
}

/** Extracts chronological trades for Backtest (preferring exact closedTrades, falling back to full curve). */
fun extractBacktestAnalyticsTrades(
    trades: Int,
    closedTrades: List<AnalyticsTrade>,
    curvePoints: List<CurvePoint>,
    curve: List<Float>,
): Pair<List<AnalyticsTrade>, Boolean> {
    if (trades <= 0) return emptyList<AnalyticsTrade>() to false
    if (closedTrades.size == trades) return closedTrades to true
    return extractLiveAnalyticsTrades(trades, curvePoints, curve)
}

/** Computes Sharpe, CAGR inputs, annualized Calmar, Day WR %, streaks, and underwater durations. */
fun computeResultsAnalytics(
    trades: Int,
    totalR: Double,
    maxDdAbs: Double,
    fallbackLosingStreak: Int,
    daily: List<BrktDayBucket>,
    spanDays: Double,
    spanEndMs: Long,
    tradeSeq: List<AnalyticsTrade>,
    hasExactTimestamps: Boolean,
): ResultsAnalytics {
    val hasTrades = trades > 0
    val safeSpanDays = if (hasTrades) spanDays.coerceAtLeast(1.0) else 0.0
    val activeDaily = daily.filter { it.trades > 0 }.sortedBy { it.date }
    val greenDays = activeDaily.count { it.r > ANALYTICS_EPS }
    val dayWrPct = if (activeDaily.isEmpty()) null else brktWholeWrPct(greenDays.toDouble() / activeDaily.size)

    // Annualized daily crypto Sharpe (two-pass sample variance over all calendar days; 0-trade days = 0).
    val sharpe = if (trades >= 10 && activeDaily.size >= 5 && safeSpanDays >= 30.0) {
        val n = max(safeSpanDays.roundToInt(), activeDaily.size)
        if (n >= 2) {
            val mean = activeDaily.sumOf { it.r } / n
            val zeroDays = n - activeDaily.size
            var sqDiffSum = zeroDays * mean * mean
            for (d in activeDaily) {
                val diff = d.r - mean
                sqDiffSum += diff * diff
            }
            val std = sqrt((sqDiffSum / (n - 1)).coerceAtLeast(0.0))
            if (std > 1e-9) (mean / std) * sqrt(365.0) else null
        } else {
            null
        }
    } else {
        null
    }

    // Annualized Calmar: (R / year) / |Max DD|, invariant to risk %.
    val calmar = if (hasTrades && safeSpanDays >= 90.0 && abs(maxDdAbs) > ANALYTICS_EPS) {
        val rPerYear = totalR / (safeSpanDays / ANALYTICS_DAYS_PER_YEAR)
        rPerYear / abs(maxDdAbs)
    } else {
        null
    }

    // Longest consecutive red active trading days (0-trade days do not break the streak).
    val maxLosingDays = if (activeDaily.isEmpty()) {
        null
    } else {
        var cur = 0
        var best = 0
        for (d in activeDaily) {
            if (d.r < -ANALYTICS_EPS) {
                cur++
                if (cur > best) best = cur
            } else {
                cur = 0
            }
        }
        best
    }

    // Losing trade streak & delta since most recent max losing streak ended.
    var maxLoseStreak: Int? = if (hasTrades) fallbackLosingStreak.coerceAtLeast(0) else null
    var lastLoseStreak: LastLoseStreakState = LastLoseStreakState.None
    if (hasTrades && tradeSeq.isNotEmpty()) {
        var streak = 0
        var maxStreak = 0
        var lastMaxEndTimeMs = 0L
        for (tr in tradeSeq) {
            if (tr.won) {
                streak = 0
            } else {
                streak++
                if (streak >= maxStreak) {
                    maxStreak = streak
                    lastMaxEndTimeMs = tr.timeMs
                }
            }
        }
        maxLoseStreak = maxStreak
        lastLoseStreak = when {
            maxStreak == 0 || !hasExactTimestamps -> LastLoseStreakState.None
            streak == maxStreak -> LastLoseStreakState.Active
            else -> LastLoseStreakState.Elapsed((spanEndMs - lastMaxEndTimeMs).coerceAtLeast(0L))
        }
    }

    // Peak-to-recovery underwater episodes, batching simultaneous same-timestamp closes so
    // alphabetical ordering never injects phantom 0ms drawdowns.
    var maxUnderwaterMs: Long? = null
    var avgUnderwaterMs: Long? = null
    if (hasTrades && tradeSeq.isNotEmpty() && hasExactTimestamps) {
        var eq = 0.0
        var peak = 0.0
        var underwaterStartMs: Long? = null
        val episodes = ArrayList<Long>()
        var i = 0
        while (i < tradeSeq.size) {
            val batchTime = tradeSeq[i].timeMs
            var batchDelta = 0.0
            while (i < tradeSeq.size && tradeSeq[i].timeMs == batchTime) {
                batchDelta += tradeSeq[i].deltaR
                i++
            }
            eq += batchDelta
            if (eq >= peak - ANALYTICS_EPS) {
                peak = max(peak, eq)
                val start = underwaterStartMs
                if (start != null) {
                    episodes += (batchTime - start).coerceAtLeast(0L)
                    underwaterStartMs = null
                }
            } else if (underwaterStartMs == null) {
                underwaterStartMs = batchTime
            }
        }
        val ongoingStart = underwaterStartMs
        if (ongoingStart != null) {
            episodes += (spanEndMs - ongoingStart).coerceAtLeast(0L)
        }
        if (episodes.isNotEmpty()) {
            maxUnderwaterMs = episodes.max()
            avgUnderwaterMs = episodes.average().toLong()
        }
    }

    return ResultsAnalytics(
        trades = trades,
        spanDays = safeSpanDays,
        totalR = totalR,
        maxDdAbs = abs(maxDdAbs),
        sharpe = sharpe,
        calmar = calmar,
        dayWrPct = dayWrPct,
        maxLoseStreak = maxLoseStreak,
        lastLoseStreak = lastLoseStreak,
        maxLosingDays = maxLosingDays,
        maxUnderwaterMs = maxUnderwaterMs,
        avgUnderwaterMs = avgUnderwaterMs,
        tradeSeq = tradeSeq,
        hasValidTradeSeq = hasTrades && tradeSeq.isNotEmpty(),
    )
}

/** Formats elapsed duration concisely without middle dots (e.g. "24d", "1y 11mo", "6d 4h", "14h 30m", "<1m"). */
fun formatAnalyticsDuration(spanMs: Long): String {
    val safe = spanMs.coerceAtLeast(0L)
    if (safe < ANALYTICS_MIN_MS) return "<1m"
    val totalMins = safe / ANALYTICS_MIN_MS
    val days = totalMins / (60L * 24L)
    val hours = (totalMins / 60L) % 24L
    val mins = totalMins % 60L
    return when {
        days >= 365L -> {
            val yrs = days / 365L
            val remDays = days % 365L
            val mos = (remDays / 30L).coerceAtMost(11L)
            if (mos > 0L) "${yrs}y ${mos}mo" else "${yrs}y"
        }
        days >= 14L -> "${days}d"
        days >= 1L -> if (hours > 0L) "${days}d ${hours}h" else "${days}d"
        hours >= 1L -> if (mins > 0L) "${hours}h ${mins}m" else "${hours}h"
        else -> "${mins}m"
    }
}

private fun evaluateCompoundedCagr(
    trades: List<AnalyticsTrade>,
    spanDays: Double,
    riskPct: Double,
): FormattedMetric {
    val prefix = if (spanDays < 365.0) "~" else ""
    val f = riskPct / 100.0
    var logEquity = 0.0
    for (tr in trades) {
        val factor = 1.0 + tr.deltaR * f
        if (factor <= 0.0) {
            return FormattedMetric("${prefix}\u2212100%", MetricTone.NEGATIVE)
        }
        logEquity += ln(factor)
    }
    val years = spanDays / ANALYTICS_DAYS_PER_YEAR
    val annualLog = logEquity / years
    if (!annualLog.isFinite()) {
        return if (annualLog > 0.0) {
            FormattedMetric("${prefix}>+9,999%", MetricTone.POSITIVE)
        } else {
            FormattedMetric("${prefix}\u2212100%", MetricTone.NEGATIVE)
        }
    }
    if (annualLog > ln(100.99)) {
        return FormattedMetric("${prefix}>+9,999%", MetricTone.POSITIVE)
    }
    val cagrPct = (exp(annualLog) - 1.0) * 100.0
    if (!cagrPct.isFinite()) {
        return FormattedMetric("${prefix}>+9,999%", MetricTone.POSITIVE)
    }
    if (cagrPct > 9999.0) {
        return FormattedMetric("${prefix}>+9,999%", MetricTone.POSITIVE)
    }
    val scale = if (abs(cagrPct) < 10.0) 1 else 0
    val rounded = BigDecimal.valueOf(cagrPct).setScale(scale, RoundingMode.HALF_UP)
    if (rounded.compareTo(BigDecimal.ZERO) == 0) {
        return FormattedMetric("${prefix}0%", MetricTone.NEUTRAL)
    }
    val neg = rounded < BigDecimal.ZERO
    val magStr = if (scale == 0) {
        NumberFormat.getIntegerInstance(Locale.US).format(rounded.abs().toLong())
    } else {
        rounded.abs().toPlainString()
    }
    return FormattedMetric(
        text = if (neg) "${prefix}\u2212$magStr%" else "$prefix+$magStr%",
        tone = if (neg) MetricTone.NEGATIVE else MetricTone.POSITIVE,
    )
}

private fun formatSignedRMetric(value: Double, prefix: String): FormattedMetric {
    if (!value.isFinite()) return FormattedMetric("-", MetricTone.MUTED)
    val rounded = BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP)
    if (rounded.compareTo(BigDecimal.ZERO) == 0) {
        return FormattedMetric("${prefix}0.0R", MetricTone.NEUTRAL)
    }
    val neg = rounded < BigDecimal.ZERO
    val mag = rounded.abs().toPlainString()
    return FormattedMetric(
        text = if (neg) "${prefix}\u2212${mag}R" else "$prefix+${mag}R",
        tone = if (neg) MetricTone.NEGATIVE else MetricTone.POSITIVE,
    )
}
