package io.github.serogee.signal.data

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StrategyHealthTest {
    private val cutoff = LocalDate.of(2026, 12, 20)
    private val baseline = HealthBaseline(
        wins = 498,
        trades = 1207,
        totalR = 262.10,
        maxDd = 25.12,
        breakEven = 0.34,
        totalYears = 5,
        cutoffDate = cutoff,
    )

    private fun makeTrades(
        count: Int,
        wins: Int,
        startDate: LocalDate,
        winNetR: Double = 1.98,
        lossNetR: Double = -1.02,
        fundingR: Double = -0.01,
        exitWins: Int = wins,
    ): List<HealthTrade> = List(count) { i ->
        val won = i < wins
        val exitWon = i < exitWins
        HealthTrade(
            closedDate = startDate.plusDays(i.toLong() / 2L),
            won = won,
            exitWon = exitWon,
            netR = if (won) winNetR else lossNetR,
            fundingR = fundingR,
        )
    }

    @Test
    fun `normalCdf matches standard normal quantiles`() {
        assertEquals(0.5, normalCdf(0.0), 1e-6)
        assertEquals(0.05, normalCdf(-1.6448536), 1e-5)
        assertEquals(0.01, normalCdf(-2.3263479), 1e-5)
        assertEquals(0.975, normalCdf(1.959964), 1e-5)
    }

    @Test
    fun `auto-default uses Last 100 below 30 forward trades and Since cutoff at 30+`() {
        assertEquals(HealthWindow.LAST_100, defaultHealthWindow(0))
        assertEquals(HealthWindow.LAST_100, defaultHealthWindow(29))
        assertEquals(HealthWindow.SINCE_CUTOFF, defaultHealthWindow(30))
        assertEquals(HealthWindow.SINCE_CUTOFF, defaultHealthWindow(84))
    }

    @Test
    fun `fewer than 30 trades reports Too early with null p-value`() {
        val trades = makeTrades(count = 100, wins = 44, startDate = LocalDate.of(2026, 8, 1)) +
            makeTrades(count = 5, wins = 3, startDate = cutoff.plusDays(1))
        val report = computeStrategyHealth(trades, baseline, HealthWindow.SINCE_CUTOFF)
        assertEquals(HealthStatus.TOO_EARLY, report.status)
        assertEquals(5, report.trades)
        assertEquals(5, report.forwardTradesCount)
        assertNull(report.pValue)
        assertNull(report.zScore)
        assertTrue(report.verdict.contains("5 of 30 forward trades"))
    }

    @Test
    fun `normal window stays Normal with positive net R and low drawdown ratio`() {
        // Interleave wins and losses so window DD stays small while WR = 42%.
        val trades = List(100) { i ->
            val won = (i % 5) < 2 || i == 99 || i == 97
            HealthTrade(
                closedDate = LocalDate.of(2026, 9, 1).plusDays(i.toLong()),
                won = won,
                exitWon = won,
                netR = if (won) 1.98 else -1.02,
                fundingR = -0.01,
            )
        }
        val report = computeStrategyHealth(trades, baseline, HealthWindow.LAST_100)
        assertEquals(HealthStatus.NORMAL, report.status)
        assertEquals(100, report.trades)
        val normalP = assertNotNull(report.pValue)
        assertTrue(normalP >= 0.05)
        assertTrue(report.ddRatio < 1.0)
        assertFalse(report.fundingDragWarn)
        assertTrue(report.verdict.contains("5y backtest"))
    }

    @Test
    fun `statistical drift below 5th percentile or DD at 1x triggers Watch`() {
        // 32 wins out of 100 vs 41.26% baseline -> z ~ -1.88, p ~ 0.030 (< 0.05) -> Watch (not Failing since Wilson high > 34%).
        val driftTrades = List(100) { i ->
            val won = (i * 32) / 100 > ((i - 1) * 32) / 100 && i > 0
            HealthTrade(LocalDate.of(2026, 9, 1).plusDays(i.toLong()), won, won, if (won) 1.98 else -1.02, -0.01)
        }
        val driftReport = computeStrategyHealth(driftTrades, baseline, HealthWindow.LAST_100)
        assertEquals(HealthStatus.WATCH, driftReport.status)
        assertTrue(assertNotNull(driftReport.pValue) < 0.05)

        // 42% WR overall (interleaved first, then 26 straight losses) -> 26.52R DD > 25.12R (1.06x) -> Watch.
        val ddTrades = List(74) { i ->
            val won = (i * 42) / 74 > ((i - 1) * 42) / 74 || i == 0
            HealthTrade(LocalDate.of(2026, 9, 1).plusDays(i.toLong()), won, won, if (won) 1.98 else -1.02, 0.0)
        } + List(26) { i ->
            HealthTrade(LocalDate.of(2026, 11, 15).plusDays(i.toLong()), false, false, -1.02, 0.0)
        }
        val ddReport = computeStrategyHealth(ddTrades, baseline, HealthWindow.LAST_100)
        assertEquals(HealthStatus.WATCH, ddReport.status)
        assertTrue(ddReport.ddRatio in 1.0..1.49)
    }

    @Test
    fun `funding drag triggers Watch even when net R stays positive, without false alarms at baseline levels`() {
        // -0.049R/tr matches the 2026 static Last 100 baseline and must remain Normal.
        val baselineFundingTrades = List(100) { i ->
            val won = (i % 5) < 2 || i == 99 || i == 97
            HealthTrade(
                closedDate = LocalDate.of(2026, 9, 1).plusDays(i.toLong()),
                won = won,
                exitWon = won,
                netR = if (won) 1.94 else -1.06,
                fundingR = -0.049,
            )
        }
        val baselineFundingReport = computeStrategyHealth(baselineFundingTrades, baseline, HealthWindow.LAST_100)
        assertFalse(baselineFundingReport.fundingDragWarn)
        assertEquals(HealthStatus.NORMAL, baselineFundingReport.status)

        // -0.07R/tr triggers Watch early even while avgNetR remains solidly positive.
        val earlyBleedTrades = List(40) { i ->
            val won = (i % 5) < 2 || i == 39 // 42.5% WR, avgNetR > 0
            HealthTrade(
                closedDate = cutoff.plusDays(1L + i),
                won = won,
                exitWon = won,
                netR = if (won) 1.91 else -1.09,
                fundingR = -0.07,
            )
        }
        val earlyBleedReport = computeStrategyHealth(earlyBleedTrades, baseline, HealthWindow.SINCE_CUTOFF)
        assertTrue(earlyBleedReport.avgNetR > 0.0)
        assertTrue(earlyBleedReport.fundingDragWarn)
        assertEquals(HealthStatus.WATCH, earlyBleedReport.status)
        assertTrue(earlyBleedReport.verdict.contains("funding drag"))

        // Severe funding drag that erases net profit still triggers Watch with erased-profit wording.
        val severeBleedTrades = List(100) { i ->
            val exitWon = (i % 5) < 2
            val won = exitWon && (i % 20 != 0)
            HealthTrade(
                closedDate = LocalDate.of(2026, 9, 1).plusDays(i.toLong()),
                won = won,
                exitWon = exitWon,
                netR = if (exitWon) 1.45 else -1.18,
                fundingR = -0.18,
            )
        }
        val severeBleedReport = computeStrategyHealth(severeBleedTrades, baseline, HealthWindow.LAST_100)
        assertTrue(severeBleedReport.fundingDragWarn)
        assertEquals(HealthStatus.WATCH, severeBleedReport.status)
        assertTrue(severeBleedReport.verdict.contains("funding drag"))
        assertTrue(severeBleedReport.verdict.contains("erased net profit"))
    }

    @Test
    fun `stat fail requires 80+ trades while 1_5x max DD triggers Failing immediately at any trade count`() {
        // 18 interleaved wins / 79 trades (22.8% WR, DD < 1.5x) -> below 80-trade stat fail gate -> Watch.
        val under80Stat = List(79) { i ->
            val won = (i * 18) / 79 > ((i - 1) * 18) / 79 && i > 0
            HealthTrade(cutoff.plusDays(1L + i / 2), won, won, if (won) 1.98 else -1.02, -0.01)
        }
        val under80Report = computeStrategyHealth(under80Stat, baseline, HealthWindow.SINCE_CUTOFF)
        assertTrue(under80Report.ddRatio < 1.5)
        assertEquals(HealthStatus.WATCH, under80Report.status)

        // 22 wins / 100 trades -> p < 0.0001 and Wilson upper ~ 31.1% < 34% BE -> Failing.
        val severe = makeTrades(count = 100, wins = 22, startDate = cutoff.plusDays(1))
        val severeReport = computeStrategyHealth(severe, baseline, HealthWindow.SINCE_CUTOFF)
        assertEquals(HealthStatus.FAILING, severeReport.status)
        assertTrue(severeReport.wilsonHigh < baseline.breakEven)
        assertTrue(assertNotNull(severeReport.pValue) < 0.01)

        // Fast 1.5x+ max DD crash in 50 trades (under 80) -> triggers Failing immediately (not Watch).
        val fastDd50 = makeTrades(count = 50, wins = 10, startDate = cutoff.plusDays(1))
        val fastDd50Report = computeStrategyHealth(fastDd50, baseline, HealthWindow.SINCE_CUTOFF)
        assertTrue(fastDd50Report.ddRatio >= 1.5)
        assertEquals(HealthStatus.FAILING, fastDd50Report.status)

        // Extreme crash of 25 trades with >1.5x max DD (even under 30 minimum) -> Failing, not Too early.
        val crash25 = List(25) { i ->
            HealthTrade(cutoff.plusDays(1L + i), false, false, -1.60, 0.0)
        }
        val crash25Report = computeStrategyHealth(crash25, baseline, HealthWindow.SINCE_CUTOFF)
        assertTrue(crash25Report.ddRatio >= 1.5)
        assertEquals(HealthStatus.FAILING, crash25Report.status)

        // Breaching 1.0x max DD before 30 forward trades -> Watch immediately, not Too early.
        val earlyDdWatch = List(26) { i ->
            HealthTrade(cutoff.plusDays(1L + i), false, false, -1.02, 0.0)
        }
        val earlyDdWatchReport = computeStrategyHealth(earlyDdWatch, baseline, HealthWindow.SINCE_CUTOFF)
        assertTrue(earlyDdWatchReport.ddRatio in 1.0..1.49)
        assertEquals(HealthStatus.WATCH, earlyDdWatchReport.status)
        assertTrue(earlyDdWatchReport.verdict.contains("Consider halving risk"))
    }
}
