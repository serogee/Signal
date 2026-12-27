package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.serogee.signal.data.BotClosedTrade
import io.github.serogee.signal.data.BotExitReason
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BotResults
import io.github.serogee.signal.data.BotResultsPeriod
import io.github.serogee.signal.data.BotStrategyOverride
import io.github.serogee.signal.data.BotTpOrderType
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktClosedTrade
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktDailyStat
import io.github.serogee.signal.data.BrktPeriod
import io.github.serogee.signal.data.BrktResults
import io.github.serogee.signal.data.BrktResultsSource
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Contract
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.toBotResults
import io.github.serogee.signal.data.toBotStatus
import io.github.serogee.signal.data.toBrktLive
import io.github.serogee.signal.ui.BottomBar
import io.github.serogee.signal.ui.Screenshots
import io.github.serogee.signal.ui.Tab
import io.github.serogee.signal.ui.coins.CoinActions
import io.github.serogee.signal.ui.coins.PanelState
import io.github.serogee.signal.ui.coins.Place
import io.github.serogee.signal.ui.theme.Colors
import kotlin.test.Test

class BrktResultsBotUiTest : Screenshots() {
    private val now = 1_797_402_603_000L
    private val hour = 3_600_000L
    private val contractStatus = Contract.fields("brkt-bot-status").toBotStatus()
    private val contractBotResults = Contract.fields("brkt-bot-results").toBotResults()

    private fun sampleCandles(base: Double): List<Candle> = List(48) { idx ->
        val t = now - (48 - idx) * hour
        val p = base * (1.0 + (idx % 5 - 2) * 0.008)
        Candle(t, p, p * 1.015, p * 0.985, p * 1.004)
    }

    @Test
    fun `results 4-way pill blends Live Demo Paper, flags Mixed presets, and opens Bot execution snapshot`() {
        val liveTrade = BotClosedTrade(
            tradeId = "ARCUSDT-live",
            mode = BotMode.LIVE,
            symbol = "ARCUSDT",
            side = Side.SHORT,
            won = true,
            exitWon = true,
            r = 1.93,
            priceR = 1.95,
            fundingR = -0.02,
            slPct = 0.084,
            tpPct = 0.168,
            openedAt = now - 26 * hour,
            time = now - 14 * hour,
            barOpenTime = now - 26 * hour,
            entry = 0.052,
            fillPrice = 0.05195,
            exitPrice = 0.04326,
            slippagePct = -0.0009,
            stopLoss = 0.05637,
            takeProfit = 0.04326,
            qty = 248.0,
            leverage = 4,
            plannedRiskUsdt = 1.0,
            actualRiskUsdt = 1.01,
            feeUsdt = -0.02,
            fundingUsdt = -0.01,
            netUsdt = 1.95,
            tpOrderType = BotTpOrderType.LIMIT,
            exitReason = BotExitReason.TAKE_PROFIT,
            orderId = "live-ord-1",
            decimals = 5,
            confidenceScore = 4,
            confidenceTier = BrktConfidenceTier.HIGH,
        )
        val liveBotRes = contractBotResults.copy(
            mode = BotMode.LIVE,
            month = BotResultsPeriod(
                from = now - 30L * 24 * hour,
                won = 1,
                trades = 1,
                r = 1.93,
                usdt = 1.95,
                feesUsdt = -0.02,
                fundingUsdt = -0.01,
                vsPaperR = -0.05,
                skippedCount = 1,
                avgStopPct = 0.084,
                avgHoldMs = 12 * hour,
                curve = listOf(1.93f),
                daily = listOf(BrktDailyStat("2026-12-15", 1.93, 1, 0)),
                recent = listOf(liveTrade),
            ),
        )
        val emptyP = BrktPeriod(
            from = now - 24 * hour,
            won = 0,
            trades = 0,
            r = 0.0,
            dollars = 0.0,
            risk = 0.65,
            avgStopPct = null,
            losingStreak = 0,
            deepestDrop = 0.0,
            curve = emptyList(),
            shorts = Count(0, 0),
            longs = Count(0, 0),
            volatile = Count(0, 0),
            spike = Count(0, 0),
            watched = Count(0, 0),
            recent = emptyList(),
        )
        val paperRes = BrktResults(
            atrMult = 3.0,
            rr = 2.0,
            minConfidence = BrktConfidenceTier.MED,
            breakEven = 0.34,
            backtest = 0.45,
            day = emptyP,
            week = emptyP.copy(from = now - 7 * 24 * hour),
            month = emptyP.copy(
                from = now - 30L * 24 * hour,
                won = 0,
                trades = 1,
                r = -1.01,
                dollars = -0.66,
                avgStopPct = 0.075,
                losingStreak = 1,
                deepestDrop = -1.01,
                curve = listOf(-1.01f),
                longs = Count(0, 1),
                recent = listOf(
                    BrktClosedTrade(
                        symbol = "WIFUSDT",
                        side = Side.LONG,
                        won = false,
                        r = -1.01,
                        slPct = 0.075,
                        time = now - 36 * hour,
                        openedAt = now - 42 * hour,
                        entry = 1.55,
                        stopLoss = 1.43,
                        takeProfit = 1.78,
                        tpPct = 0.15,
                        decimals = 4,
                        confidenceScore = 3,
                        confidenceTier = BrktConfidenceTier.MED,
                    ),
                ),
            ),
        )
        val customBot = BrktBotSettings(
            enabled = true,
            mode = BotMode.DEMO,
            syncStrategy = false,
            custom = BotStrategyOverride(atrMult = 3.5, rr = 1.5),
        )

        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    BrktResultsScreen(
                        results = Read(paperRes),
                        now = now,
                        settings = BrktSettings(),
                        onSwitchStrategy = {},
                        botSettings = customBot,
                        botDemoResults = contractBotResults,
                        botLiveResults = liveBotRes,
                        loadSnapshotCandles = { sym, _, _ -> sampleCandles(if (sym == "ARCUSDT") 0.05195 else 400.0) },
                    )
                }
                BottomBar(Tab.Results, botDotColor = Colors.Yellow) {}
            }
        }
        compare("brkt-results-bot-all")
        compose.onNodeWithText("1 Live (1 skip), 1 Demo, 1 Paper").assertIsDisplayed()
        compose.onNodeWithText("Mixed presets: Bot (3.5x/1.5R) + Paper (3x/2R)").assertIsDisplayed()

        // Tap "Bot only" shortcut -> switches cleanly to Demo Bot view with vs Paper + Fees + fund KPIs
        compose.onNodeWithContentDescription("Switch to Bot only").performClick()
        compose.waitForIdle()
        compare("brkt-results-bot-demo")
        compose.onNodeWithText("1 Demo Bot").assertIsDisplayed()
        compose.onNodeWithText("vs Paper").assertIsDisplayed()
        compose.onNodeWithText("Fees + fund").assertIsDisplayed()

        // Open source dropdown -> switch to Live Bot and back to Paper
        compose.onNodeWithContentDescription("Results source, Demo Bot").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Filter results Live Bot").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1 Live Bot (1 skip)").assertIsDisplayed()

        // Tap Live trade row -> opens snapshot sheet showing BotExecutionSnapshotCard
        compose.onNodeWithText("ARCUSDT.P").performClick()
        compose.waitForIdle()
        compare("brkt-bot-snapshot")
        compose.onNodeWithText("Take profit (Limit)").assertIsDisplayed()
        compose.onNodeWithText("Fill (\u22120.09%)").assertIsDisplayed()
        compose.onAllNodesWithText("+1.95 USDT")[1].assertIsDisplayed()
    }

    @Test
    fun `coin panel shows active 1-line Bot fill strip with zero bottom gap`() {
        val live = Contract.fields("live-brkt").toBrktLive()
        val arcCoin = live.coins.first { it.symbol == "ARCUSDT" }
        val openPos = contractStatus.openPositions.first()
        val view = BrktCoinView(
            coin = arcCoin,
            price = openPos.markPrice,
            h1Candles = sampleCandles(openPos.fillPrice),
            d1Candles = sampleCandles(openPos.fillPrice),
            history = null,
            now = now,
            settings = BrktSettings(),
            botPosition = openPos,
        )
        lateinit var panel: PanelState
        show {
            val scope = rememberCoroutineScope()
            panel = remember { PanelState(scope) }
            val actions = CoinActions({}, {}, {}, {}, {})
            BrktCoinPanel(
                panel = panel,
                view = view,
                muted = false,
                watched = false,
                leverage = 4,
                onLeverage = {},
                actions = actions,
            )
        }
        compose.runOnIdle {
            panel.resize(844f, view.previewHeight)
            panel.go(Place.PREVIEW)
        }
        compose.waitForIdle()
        compare("brkt-coin-panel-bot")
        compose.onNodeWithText("Demo Bot").assertIsDisplayed()
        compose.onNodeWithText("Fill 0.04935, SL/TP armed").assertIsDisplayed()
        compose.onNodeWithText("+0.41 USDT").assertIsDisplayed()
    }
}
