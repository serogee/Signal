package io.github.serogee.signal.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

const val HEALTH_MIN_TRADES = 30
const val HEALTH_FAIL_MIN_TRADES = 80
const val HEALTH_LAST_N = 100

/** Evaluation window selectable on the Forward Health card. */
enum class HealthWindow(val label: String) {
    SINCE_CUTOFF("Since cutoff"),
    LAST_100("Last 100"),
}

/** Empirical forward compliance state compared against the multi-year static backtest baseline. */
enum class HealthStatus(val label: String) {
    TOO_EARLY("Too early"),
    NORMAL("Normal"),
    WATCH("Watch"),
    FAILING("Failing"),
}

/** Strategy-agnostic closed trade record consumed by [computeStrategyHealth]. */
data class HealthTrade(
    val closedDate: LocalDate,
    val won: Boolean,
    val exitWon: Boolean,
    val netR: Double,
    val fundingR: Double,
)

/** Multi-year static backtest baseline used as the reference distribution for Forward Health. */
data class HealthBaseline(
    val wins: Int,
    val trades: Int,
    val totalR: Double,
    val maxDd: Double,
    val breakEven: Double,
    val totalYears: Int,
    val cutoffDate: LocalDate,
) {
    val p0: Double get() = if (trades > 0) wins.toDouble() / trades else breakEven
    val avgNetR: Double get() = if (trades > 0) totalR / trades else 0.0
}

/** Full statistical evaluation rendered by StrategyHealthCard on Backtest Results. */
data class StrategyHealthReport(
    val window: HealthWindow,
    val status: HealthStatus,
    val trades: Int,
    val forwardTradesCount: Int,
    val wins: Int,
    val exitWins: Int,
    val winRate: Double,
    val priceWr: Double,
    val bandLow: Double,
    val bandHigh: Double,
    val zScore: Double?,
    val pValue: Double?,
    val wilsonHigh: Double,
    val netR: Double,
    val avgNetR: Double,
    val avgFundingR: Double,
    val windowDd: Double,
    val ddRatio: Double,
    val fundingDragWarn: Boolean,
    val baseline: HealthBaseline,
    val fromDate: LocalDate?,
    val toDate: LocalDate?,
    val subtitle: String,
    val verdict: String,
)

private val SHORT_DATE_FMT = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val SHORT_DATE_YEAR_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

/**
 * Standard normal cumulative distribution function using Abramowitz and Stegun 7.1.26 (max error < 1.5e-7).
 */
fun normalCdf(z: Double): Double {
    if (z.isNaN()) return 0.5
    if (z <= -8.0) return 0.0
    if (z >= 8.0) return 1.0
    val x = abs(z) / sqrt(2.0)
    val t = 1.0 / (1.0 + 0.3275911 * x)
    val poly = t * (
        0.254829592 + t * (
            -0.284496736 + t * (
                1.421413741 + t * (
                    -1.453152027 + t * 1.061405429
                )
            )
        )
    )
    val erf = 1.0 - poly * exp(-x * x)
    return if (z >= 0.0) 0.5 * (1.0 + erf) else 0.5 * (1.0 - erf)
}

/** Auto-defaults to Last 100 until 30 strictly post-cutoff trades accumulate, then switches to Since cutoff. */
fun defaultHealthWindow(forwardTradesCount: Int): HealthWindow =
    if (forwardTradesCount >= HEALTH_MIN_TRADES) HealthWindow.SINCE_CUTOFF else HealthWindow.LAST_100

fun BrktBacktestTrade.toHealthTrade(): HealthTrade = HealthTrade(
    closedDate = closedDate,
    won = won,
    exitWon = exitWon,
    netR = netR,
    fundingR = fundingR,
)

fun BrktBacktestStats.toHealthBaseline(breakEven: Double, cutoffDate: LocalDate = BRKT_BACKTEST_END): HealthBaseline =
    HealthBaseline(
        wins = wins,
        trades = trades,
        totalR = totalR,
        maxDd = maxDd,
        breakEven = breakEven,
        totalYears = totalYears.coerceAtLeast(1),
        cutoffDate = cutoffDate,
    )

fun V5BacktestTrade.toHealthTrade(): HealthTrade = HealthTrade(
    closedDate = closedDate,
    won = won,
    exitWon = exitWon,
    netR = netR,
    fundingR = fundingR,
)

fun V5BacktestStats.toHealthBaseline(breakEven: Double, cutoffDate: LocalDate = V5_BACKTEST_END): HealthBaseline =
    HealthBaseline(
        wins = wins,
        trades = trades,
        totalR = totalR,
        maxDd = maxDd,
        breakEven = breakEven,
        totalYears = totalYears.coerceAtLeast(1),
        cutoffDate = cutoffDate,
    )

private fun pct1(share: Double): String = String.format(Locale.US, "%.1f%%", share * 100.0)
private fun signedR(value: Double, digits: Int): String = String.format(Locale.US, "%+.${digits}fR", value)
private fun fmt1(value: Double): String = String.format(Locale.US, "%.1f", value)
private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)
private fun fmtPVal(p: Double): String = when {
    p < 0.001 -> String.format(Locale.US, "%.4f", p)
    p < 0.10 -> String.format(Locale.US, "%.3f", p)
    else -> String.format(Locale.US, "%.2f", p)
}

/**
 * Evaluates live/forward strategy compliance against the multi-year static backtest baseline.
 * [allTrades] must be sorted chronologically (closedAt ascending) and include both static and synced forward trades.
 */
fun computeStrategyHealth(
    allTrades: List<HealthTrade>,
    baseline: HealthBaseline,
    window: HealthWindow,
): StrategyHealthReport {
    val forwardTrades = allTrades.filter { it.closedDate.isAfter(baseline.cutoffDate) }
    val selected = when (window) {
        HealthWindow.SINCE_CUTOFF -> forwardTrades
        HealthWindow.LAST_100 -> allTrades.takeLast(HEALTH_LAST_N)
    }

    val n = selected.size
    val wins = selected.count { it.won }
    val exitWins = selected.count { it.exitWon }
    val netR = selected.sumOf { it.netR }
    val fundingR = selected.sumOf { it.fundingR }

    var eq = 0.0
    var peak = 0.0
    var windowDd = 0.0
    for (tr in selected) {
        eq += tr.netR
        if (eq > peak) peak = eq
        val dd = peak - eq
        if (dd > windowDd) windowDd = dd
    }

    val p0 = baseline.p0.coerceIn(0.01, 0.99)
    val pHat = if (n > 0) wins.toDouble() / n else 0.0
    val priceWr = if (n > 0) exitWins.toDouble() / n else 0.0
    val avgNetR = if (n > 0) netR / n else 0.0
    val avgFundingR = if (n > 0) fundingR / n else 0.0
    val ddRatio = if (baseline.maxDd > 1e-9) windowDd / baseline.maxDd else 0.0

    val bandN = max(n, HEALTH_MIN_TRADES)
    val displaySe = sqrt(p0 * (1.0 - p0) / bandN)
    val bandLow = max(0.0, p0 - 1.96 * displaySe)
    val bandHigh = min(1.0, p0 + 1.96 * displaySe)

    val se = if (n > 0) sqrt(p0 * (1.0 - p0) / n) else 0.0
    val zScore = if (n >= HEALTH_MIN_TRADES && se > 0.0) (pHat - p0) / se else null
    val pValue = zScore?.let(::normalCdf)
    val wilsonHigh = wilson95(wins, n).high

    val fundingDragWarn = n >= HEALTH_MIN_TRADES && avgFundingR <= -0.06

    val statFail = n >= HEALTH_FAIL_MIN_TRADES &&
        pValue != null &&
        pValue < 0.01 &&
        wilsonHigh < baseline.breakEven
    val ddFail = ddRatio >= 1.5
    val statWatch = pValue != null && pValue < 0.05
    val ddWatch = ddRatio >= 1.0

    val status = when {
        ddFail || statFail -> HealthStatus.FAILING
        ddWatch -> HealthStatus.WATCH
        n < HEALTH_MIN_TRADES -> HealthStatus.TOO_EARLY
        statWatch || fundingDragWarn -> HealthStatus.WATCH
        else -> HealthStatus.NORMAL
    }

    val fromDate = selected.firstOrNull()?.closedDate
    val toDate = selected.lastOrNull()?.closedDate
    val cutoffLabel = baseline.cutoffDate.format(SHORT_DATE_YEAR_FMT)
    val subtitle = when (window) {
        HealthWindow.SINCE_CUTOFF -> "Out-of-sample since $cutoffLabel"
        HealthWindow.LAST_100 -> if (fromDate != null && toDate != null) {
            "Last $n trades (${fromDate.format(SHORT_DATE_FMT)} to ${toDate.format(SHORT_DATE_FMT)})"
        } else {
            "Last $HEALTH_LAST_N trades"
        }
    }

    val yearsTag = "${baseline.totalYears}y"
    val pValText = pValue?.let(::fmtPVal) ?: "n/a"
    val verdict = when (status) {
        HealthStatus.TOO_EARLY -> if (window == HealthWindow.SINCE_CUTOFF) {
            "$n of $HEALTH_MIN_TRADES forward trades since ${baseline.cutoffDate.format(SHORT_DATE_FMT)}. " +
                "Switch to Last 100 for a full statistical read while forward trades build up."
        } else {
            "$n of $HEALTH_MIN_TRADES minimum trades needed for a statistical read."
        }
        HealthStatus.FAILING -> when {
            statFail && ddFail ->
                "95% Wilson upper bound (${pct1(wilsonHigh)}) is below ${pct1(baseline.breakEven)} BE (p < 0.01) " +
                    "and DD passed 1.5x $yearsTag max. Pause strategy."
            statFail ->
                "95% Wilson upper bound (${pct1(wilsonHigh)}) dropped below ${pct1(baseline.breakEven)} BE " +
                    "(p = $pValText). Pause strategy."
            else ->
                "Drawdown (${fmt1(windowDd)}R) exceeded 1.5x $yearsTag max (${fmt1(baseline.maxDd)}R). Pause strategy."
        }
        HealthStatus.WATCH -> when {
            statWatch && ddWatch ->
                "Win rate dropped past the 5th percentile (p = $pValText) and DD exceeded 1.0x $yearsTag max. " +
                    "Consider halving risk."
            fundingDragWarn && !statWatch && !ddWatch -> if (avgNetR <= 0.0) {
                "Severe funding drag (${signedR(avgFundingR, 2)}/tr) erased net profit (price WR ${pct1(priceWr)}). " +
                    "Watch short funding."
            } else {
                "Elevated funding drag (${signedR(avgFundingR, 2)}/tr) is eating into returns (price WR ${pct1(priceWr)}). " +
                    "Watch short funding."
            }
            statWatch ->
                "Win rate slipped below the 5th percentile (p = $pValText). Watch closely or reduce risk."
            else ->
                "Drawdown (${fmt1(windowDd)}R) reached ${fmt2(ddRatio)}x $yearsTag max (${fmt1(baseline.maxDd)}R). " +
                    "Consider halving risk."
        }
        HealthStatus.NORMAL ->
            "Tracking within the normal 95% band of the $yearsTag backtest " +
                "(${signedR(netR, 1)} net, ${fmt2(ddRatio)}x max DD). Keep normal sizing."
    }

    return StrategyHealthReport(
        window = window,
        status = status,
        trades = n,
        forwardTradesCount = forwardTrades.size,
        wins = wins,
        exitWins = exitWins,
        winRate = pHat,
        priceWr = priceWr,
        bandLow = bandLow,
        bandHigh = bandHigh,
        zScore = zScore,
        pValue = pValue,
        wilsonHigh = wilsonHigh,
        netR = netR,
        avgNetR = avgNetR,
        avgFundingR = avgFundingR,
        windowDd = windowDd,
        ddRatio = ddRatio,
        fundingDragWarn = fundingDragWarn,
        baseline = baseline,
        fromDate = fromDate,
        toDate = toDate,
        subtitle = subtitle,
        verdict = verdict,
    )
}
