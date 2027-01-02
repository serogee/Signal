package io.github.serogee.signal.data

import java.time.Instant
import java.time.LocalDate
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResultsAnalyticsTest {
    private val dayMs = 86_400_000L
    private val hourMs = 3_600_000L
    private val t0 = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()

    @Test
    fun `daily Sharpe gates sparse samples, computes exact two-pass annualized Sharpe, and normalizes zero`() {
        // 1 active day in 30d (degenerate +-3.49 trap) must stay gated to "-".
        val singleDay = listOf(BrktDayBucket(LocalDate.of(2026, 1, 15), 2.0, 1, 0))
        val sparse = computeResultsAnalytics(
            trades = 1,
            totalR = 2.0,
            maxDdAbs = 0.0,
            fallbackLosingStreak = 0,
            daily = singleDay,
            spanDays = 30.0,
            spanEndMs = t0 + 30 * dayMs,
            tradeSeq = listOf(AnalyticsTrade(t0 + 15 * dayMs, 2.0, true)),
            hasExactTimestamps = true,
        )
        assertNull(sparse.sharpe)
        assertEquals("-", sparse.formatSharpe().text)
        assertEquals(MetricTone.MUTED, sparse.formatSharpe().tone)

        // 10 trades across 5 active days in 30 calendar days: exact two-pass sample variance.
        val rVals = listOf(2.0, -1.0, 2.0, 1.0, -1.0)
        val daily = rVals.mapIndexed { i, r ->
            BrktDayBucket(LocalDate.of(2026, 1, i + 1), r, won = if (r > 0) 2 else 0, lost = if (r > 0) 0 else 2)
        }
        val trades = List(10) { idx ->
            AnalyticsTrade(t0 + (idx + 1) * dayMs, if (idx % 3 == 0) -1.0 else 1.5, idx % 3 != 0)
        }
        val res = computeResultsAnalytics(
            trades = 10,
            totalR = 3.0,
            maxDdAbs = 2.0,
            fallbackLosingStreak = 1,
            daily = daily,
            spanDays = 30.0,
            spanEndMs = t0 + 30 * dayMs,
            tradeSeq = trades,
            hasExactTimestamps = true,
        )
        val mean = 3.0 / 30.0
        val sqSum = 25 * mean * mean + rVals.sumOf { (it - mean) * (it - mean) }
        val expected = (mean / sqrt(sqSum / 29.0)) * sqrt(365.0)
        assertEquals(expected, res.sharpe!!, 1e-6)
        assertEquals(MetricTone.NEUTRAL, res.formatSharpe().tone)

        // Tiny negative value that rounds to -0.00 normalizes cleanly to "0.00" NEUTRAL; non-finite formats as "-".
        val tinyNeg = res.copy(sharpe = -0.0001, calmar = -0.01)
        assertEquals(FormattedMetric("0.00", MetricTone.NEUTRAL), tinyNeg.formatSharpe())
        assertEquals(FormattedMetric("0.0", MetricTone.NEUTRAL), tinyNeg.formatCalmar())
        val nonFinite = res.copy(sharpe = Double.NaN, calmar = Double.POSITIVE_INFINITY)
        assertEquals(FormattedMetric("-", MetricTone.MUTED), nonFinite.formatSharpe())
        assertEquals(FormattedMetric("-", MetricTone.MUTED), nonFinite.formatCalmar())
    }

    @Test
    fun `CAGR uses log-space compounding, gates short spans, prefixes tilde under 1y, handles blowup and caps overflow`() {
        val wins = List(60) { i -> AnalyticsTrade(t0 + (i + 1) * 2 * dayMs, 1.0, true) }
        // 120d span -> ~ prefix on CAGR and R/yr, plain on R/mo
        val mid = computeResultsAnalytics(
            trades = wins.size,
            totalR = 60.0,
            maxDdAbs = 5.0,
            fallbackLosingStreak = 0,
            daily = emptyList(),
            spanDays = 120.0,
            spanEndMs = t0 + 120 * dayMs,
            tradeSeq = wins,
            hasExactTimestamps = true,
        )
        assertTrue(mid.evaluatePace(CagrMetricMode.CAGR_10).text.startsWith("~+"))
        assertTrue(mid.evaluatePace(CagrMetricMode.R_PER_YEAR).text.startsWith("~+"))
        assertEquals("+15.2R", mid.evaluatePace(CagrMetricMode.R_PER_MONTH).text)
        // Calmar is annualized: (60 / (120 / 365.25)) / 5 = 36.525 -> "36.5"
        assertEquals("36.5", mid.formatCalmar().text)

        // 89d span computed directly -> CAGR, R/yr, and Calmar gated to "-", R/mo still active (>= 28d).
        val shortSpan = computeResultsAnalytics(
            trades = wins.size,
            totalR = 60.0,
            maxDdAbs = 5.0,
            fallbackLosingStreak = 0,
            daily = emptyList(),
            spanDays = 89.0,
            spanEndMs = t0 + 89 * dayMs,
            tradeSeq = wins,
            hasExactTimestamps = true,
        )
        assertEquals("-", shortSpan.evaluatePace(CagrMetricMode.CAGR_10).text)
        assertEquals("-", shortSpan.evaluatePace(CagrMetricMode.R_PER_YEAR).text)
        assertEquals("-", shortSpan.formatCalmar().text)
        assertTrue(shortSpan.evaluatePace(CagrMetricMode.R_PER_MONTH).text.startsWith("+"))

        // 365.25d span -> plain CAGR without "~", scaling smoothly across 0.5% / 1% / 2%.
        val oneYear = computeResultsAnalytics(
            trades = 20,
            totalR = 20.0,
            maxDdAbs = 4.0,
            fallbackLosingStreak = 0,
            daily = emptyList(),
            spanDays = 365.25,
            spanEndMs = t0 + 365 * dayMs,
            tradeSeq = List(20) { i -> AnalyticsTrade(t0 + (i + 1) * 15 * dayMs, 1.0, true) },
            hasExactTimestamps = true,
        )
        assertEquals("+10%", oneYear.evaluatePace(CagrMetricMode.CAGR_05).text)
        assertEquals("+22%", oneYear.evaluatePace(CagrMetricMode.CAGR_10).text)
        assertEquals("+49%", oneYear.evaluatePace(CagrMetricMode.CAGR_20).text)

        // Huge gain on 90d at 2% caps cleanly at >+9,999% instead of crashing BigDecimal on Infinity.
        val hugeTrades = List(400) { i -> AnalyticsTrade(t0 + i * hourMs, 2.0, true) }
        val huge = computeResultsAnalytics(
            trades = hugeTrades.size,
            totalR = 800.0,
            maxDdAbs = 0.0,
            fallbackLosingStreak = 0,
            daily = emptyList(),
            spanDays = 90.0,
            spanEndMs = t0 + 90 * dayMs,
            tradeSeq = hugeTrades,
            hasExactTimestamps = true,
        )
        assertEquals("~>+9,999%", huge.evaluatePace(CagrMetricMode.CAGR_20).text)

        // Ruin (single -60R loss at 2% risk -> factor = -0.2 <= 0) short-circuits to -100% even if later wins follow.
        val ruined = computeResultsAnalytics(
            trades = 2,
            totalR = 40.0,
            maxDdAbs = 60.0,
            fallbackLosingStreak = 1,
            daily = emptyList(),
            spanDays = 365.25,
            spanEndMs = t0 + 365 * dayMs,
            tradeSeq = listOf(
                AnalyticsTrade(t0 + dayMs, -60.0, false),
                AnalyticsTrade(t0 + 2 * dayMs, 100.0, true),
            ),
            hasExactTimestamps = true,
        )
        assertEquals(FormattedMetric("\u2212100%", MetricTone.NEGATIVE), ruined.evaluatePace(CagrMetricMode.CAGR_20))

        // Empty trade sequence returns "-" for CAGR (never bogus 0%), while R/yr still works.
        val noSeq = computeResultsAnalytics(
            trades = 50,
            totalR = 25.0,
            maxDdAbs = 5.0,
            fallbackLosingStreak = 4,
            daily = emptyList(),
            spanDays = 365.25,
            spanEndMs = t0 + 365 * dayMs,
            tradeSeq = emptyList(),
            hasExactTimestamps = false,
        )
        assertEquals("-", noSeq.evaluatePace(CagrMetricMode.CAGR_10).text)
        assertEquals("+25.0R", noSeq.evaluatePace(CagrMetricMode.R_PER_YEAR).text)
        assertEquals(4, noSeq.maxLoseStreak)
    }

    @Test
    fun `streaks, Day WR, max losing days, simultaneous-close underwater batching, and duration formatter are exact`() {
        // Day WR 99/200 rounds HALF_UP to 50%, and max losing days ignores 0-trade calendar gaps.
        val daily = listOf(
            BrktDayBucket(LocalDate.of(2026, 1, 1), -1.0, 0, 1),
            BrktDayBucket(LocalDate.of(2026, 1, 5), -2.0, 0, 2), // 3 empty days skipped -> streak = 2
            BrktDayBucket(LocalDate.of(2026, 1, 10), -0.5, 0, 1), // streak = 3
            BrktDayBucket(LocalDate.of(2026, 1, 11), 2.0, 1, 0), // breaks streak
            BrktDayBucket(LocalDate.of(2026, 1, 12), 1.5, 1, 0),
        )
        // Simultaneous 12:00 closes (-1R then +2R) net to +1R -> MUST NOT create a phantom 0ms underwater episode!
        // Real drawdown episode: drops below peak (+1R) at day 5, recovers at day 9 (4d); then drops at day 12 until spanEnd day 20 (8d).
        val seq = listOf(
            AnalyticsTrade(t0 + 1 * dayMs, -1.0, false),
            AnalyticsTrade(t0 + 1 * dayMs, 2.0, true), // same timestamp -> net +1R (never underwater)
            AnalyticsTrade(t0 + 5 * dayMs, -1.0, false), // loss #1 -> underwater starts day 5
            AnalyticsTrade(t0 + 6 * dayMs, -1.0, false), // loss #2 (max streak = 2, ends day 6)
            AnalyticsTrade(t0 + 9 * dayMs, 2.5, true), // recovers peak (+1.5R) -> 4d episode
            AnalyticsTrade(t0 + 12 * dayMs, -1.0, false), // loss #1 -> underwater starts day 12
            AnalyticsTrade(t0 + 14 * dayMs, -1.0, false), // tied max streak = 2 (most recent ends day 14!)
            AnalyticsTrade(t0 + 15 * dayMs, 0.5, true), // breaks streak, still underwater (+0.0R < +1.5R)
        )
        val res = computeResultsAnalytics(
            trades = seq.size,
            totalR = 0.0,
            maxDdAbs = 2.0,
            fallbackLosingStreak = 2,
            daily = daily,
            spanDays = 20.0,
            spanEndMs = t0 + 20 * dayMs,
            tradeSeq = seq,
            hasExactTimestamps = true,
        )
        assertEquals(40, res.dayWrPct)
        assertEquals(3, res.maxLosingDays)
        assertEquals(2, res.maxLoseStreak)
        assertEquals(LastLoseStreakState.Elapsed(6 * dayMs), res.lastLoseStreak)
        assertEquals(8 * dayMs, res.maxUnderwaterMs)
        assertEquals(6 * dayMs, res.avgUnderwaterMs) // (4d + 8d) / 2 = 6d

        // Active max streak when latest trade ties/extends maxStreak.
        val activeRes = computeResultsAnalytics(
            trades = 2,
            totalR = -2.0,
            maxDdAbs = 2.0,
            fallbackLosingStreak = 2,
            daily = emptyList(),
            spanDays = 5.0,
            spanEndMs = t0 + 5 * dayMs,
            tradeSeq = listOf(
                AnalyticsTrade(t0 + dayMs, -1.0, false),
                AnalyticsTrade(t0 + 2 * dayMs, -1.0, false),
            ),
            hasExactTimestamps = true,
        )
        assertEquals(LastLoseStreakState.Active, activeRes.lastLoseStreak)

        // All wins (maxStreak == 0) returns None ("-"), NEVER Active!
        val allWin = computeResultsAnalytics(
            trades = 2,
            totalR = 4.0,
            maxDdAbs = 0.0,
            fallbackLosingStreak = 0,
            daily = emptyList(),
            spanDays = 5.0,
            spanEndMs = t0 + 5 * dayMs,
            tradeSeq = listOf(
                AnalyticsTrade(t0 + dayMs, 2.0, true),
                AnalyticsTrade(t0 + 2 * dayMs, 2.0, true),
            ),
            hasExactTimestamps = true,
        )
        assertEquals(0, allWin.maxLoseStreak)
        assertEquals(LastLoseStreakState.None, allWin.lastLoseStreak)
        assertNull(allWin.maxUnderwaterMs)

        // formatAnalyticsDuration never produces "1y 12mo" on 725..729d.
        assertEquals("1y 11mo", formatAnalyticsDuration(728L * dayMs))
        assertEquals("2y", formatAnalyticsDuration(730L * dayMs))
        assertEquals("2y 3mo", formatAnalyticsDuration((730L + 90L) * dayMs))
        assertEquals("24d", formatAnalyticsDuration(24L * dayMs))
        assertEquals("6d 4h", formatAnalyticsDuration(6L * dayMs + 4L * hourMs))
        assertEquals("<1m", formatAnalyticsDuration(10_000L))

        // Live span clamping caps Month at 30d, absorbs <5m clock skew on rolling windows, and clamps forward to accountAllFromMs.
        assertEquals(30.0, computeLiveSpanDays(true, t0, null, t0 + 90 * dayMs, 30.0), 1e-6)
        assertEquals(30.0, computeLiveSpanDays(true, t0, null, t0 + 30 * dayMs - 3 * 60_000L, 30.0), 1e-6)
        assertEquals(7.0, computeLiveSpanDays(true, t0, null, t0 + 7 * dayMs - 3 * 60_000L, 7.0), 1e-6)
        // Brand-new account forward-clamped by accountAllFromMs does NOT snap up to 30d.
        assertTrue(computeLiveSpanDays(true, t0, t0 + 1 * dayMs, t0 + 30 * dayMs, 30.0) < 29.5)
        assertEquals(3.0, computeLiveSpanDays(true, t0, t0 + 27 * dayMs, t0 + 30 * dayMs, 30.0), 1e-6)

        // Truncated legacy day-only delta closedTrades (closedTrades.size < trades) is rejected cleanly.
        val (truncSeq, truncExact) = extractBacktestAnalyticsTrades(
            trades = 5,
            closedTrades = listOf(AnalyticsTrade(t0 + dayMs, 1.0, true)),
            curvePoints = emptyList(),
            curve = listOf(1.0f),
        )
        assertTrue(truncSeq.isEmpty())
        assertEquals(false, truncExact)

        assertEquals(CagrMetricMode.CAGR_20, defaultCagrMetricMode(BrktBotSettings(riskMode = BotRiskMode.PCT, riskPct = 2.0)))
        assertEquals(CagrMetricMode.CAGR_10, defaultCagrMetricMode(BrktBotSettings(riskMode = BotRiskMode.FIXED, riskPct = 2.0)))
    }
}
