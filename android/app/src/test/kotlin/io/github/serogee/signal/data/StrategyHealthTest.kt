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
    fun `funding drag triggers Watch even when price win rate matches backtest`() {
        val trades = List(100) { i ->
            val exitWon = (i % 5) < 2 // 40% price WR (>= 41.26% - 4% = 37.26%)
            val won = exitWon && (i % 20 != 0) // 35% netR wins
            HealthTrade(
                closedDate = LocalDate.of(2026, 9, 1).plusDays(i.toLong()),
                won = won,
                exitWon = exitWon,
                netR = if (exitWon) 1.45 else -1.18, // avgNetR = -0.128 <= 0
                fundingR = -0.18, // <= -0.05
            )
        }
        val report = computeStrategyHealth(trades, baseline, HealthWindow.LAST_100)
        assertTrue(report.fundingDragWarn)
        assertEquals(HealthStatus.WATCH, report.status)
        assertTrue(report.verdict.contains("funding drag"))
    }

    @Test
    fun `80+ trades with severe p-val below BE or 1_5x max DD triggers Failing while 79 stays Watch`() {
        // 18 wins / 79 trades (22.8% WR) -> below 80-trade fail threshold -> Watch, not Failing.
        val under80 = makeTrades(count = 79, wins = 18, startDate = cutoff.plusDays(1))
        val under80Report = computeStrategyHealth(under80, baseline, HealthWindow.SINCE_CUTOFF)
        assertEquals(HealthStatus.WATCH, under80Report.status)

        // 22 wins / 100 trades -> p < 0.0001 and Wilson upper ~ 31.1% < 34% BE -> Failing.
        val severe = makeTrades(count = 100, wins = 22, startDate = cutoff.plusDays(1))
        val severeReport = computeStrategyHealth(severe, baseline, HealthWindow.SINCE_CUTOFF)
        assertEquals(HealthStatus.FAILING, severeReport.status)
        assertTrue(severeReport.wilsonHigh < baseline.breakEven)
        assertTrue(assertNotNull(severeReport.pValue) < 0.01)

        // 80 trades with 40 wins followed by 40 losses -> 40.8R DD > 1.5 * 25.12R (37.68R) -> Failing.
        val hugeDd = makeTrades(count = 80, wins = 40, startDate = cutoff.plusDays(1))
        val hugeDdReport = computeStrategyHealth(hugeDd, baseline, HealthWindow.SINCE_CUTOFF)
        assertEquals(HealthStatus.FAILING, hugeDdReport.status)
        assertTrue(hugeDdReport.ddRatio >= 1.5)
    }
}
