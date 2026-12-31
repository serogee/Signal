package io.github.serogee.signal.data

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The app reads what the server writes. The server tests fail when the files in contract/ are out of date. */
@RunWith(RobolectricTestRunner::class)
class ContractTest {
    @Test
    fun `reads the coins`() {
        val live = Contract.fields("live-coins").toLive()
        assertEquals("1m", live.current)
        assertEquals("15m", live.bigger)
        assertEquals(-0.289, assertNotNull(live.btc30), 0.001)
        assertEquals(emptySet(), live.blockedBy)
        assertEquals(setOf(Kind.VOLATILE, Kind.SPIKE, Kind.WATCHED), live.coins.map { it.kind }.toSet())
        val coin = live.coins.first()
        assertEquals("COIN7USDT", coin.symbol)
        assertEquals(CoinStatus.NOT_READY, coin.status)
        assertEquals(Side.LONG, coin.side)
        assertEquals(0.5237, coin.entry)
        assertEquals(Check.Name.entries, coin.checks.map { it.name })
        assertEquals(listOf(false, true, true, true), coin.checks.map { it.passed })
        assertEquals(0.0001, coin.tick)
        val coinFunding = assertNotNull(coin.funding)
        assertEquals(8, coinFunding.intervalHours)
        assertEquals(4, assertNotNull(live.coins.first { it.symbol == "COIN0USDT" }.funding).intervalHours)
        assertTrue(live.coins.all { (it.openedAt != null) == (it.status == CoinStatus.IN_TRADE) })
        assertTrue(live.coins.any { it.openedAt != null })
        val mini = assertNotNull(coin.mini)
        assertEquals(12, mini.macd.size)
        // The drawings and the checks tell the same story.
        for (each in live.coins.filter { it.mini != null }) {
            assertEquals(each.checks[0].up, each.mini!!.macd.last() > 0, each.symbol)
            assertEquals(each.checks[1].up, each.mini.macd.last() > each.mini.signal.last(), each.symbol)
            assertEquals(each.checks[3].up, each.mini.biggerMacd.last() > 0, each.symbol)
        }
    }

    @Test
    fun `reads which filters stop a side, and a document of an older server`() {
        fun fields(vararg more: Pair<String, Any>) = Fields(
            mapOf(
                "checkedAt" to 1L, "current" to "1m", "bigger" to "15m", "alt14" to 0.12, "btc7" to 0.05,
                "longsBlocked" to true, "shortsBlocked" to true, "coins" to emptyList<Any>(), *more,
            ),
        ).toLive()
        val live = fields("btc30" to 0.21, "blockedBy" to listOf("alt14", "btc30"))
        assertEquals(setOf(MarketChange.Alts14, MarketChange.Btc30), live.blockedBy)
        assertEquals(mapOf(MarketChange.Alts14 to Stopped.Shorts, MarketChange.Btc30 to Stopped.Longs), live.stopped)
        val fall = live.copy(alt14 = -0.12, blockedBy = setOf(MarketChange.Alts14, MarketChange.Btc7))
        assertEquals(mapOf(MarketChange.Alts14 to Stopped.Longs, MarketChange.Btc7 to Stopped.Both), fall.stopped)
        val old = fields()
        assertEquals(null, old.btc30)
        assertEquals(emptySet(), old.blockedBy)
    }

    @Test
    fun `reads the chart lines`() {
        val charts = Contract.fields("charts-1").toCharts()
        val live = Contract.fields("live-coins").toLive()
        // The sample keeps only the first coin of the document, so that the file stays small.
        assertEquals(setOf(live.coins.first { it.chart == 1 }.symbol), charts.keys)
        for (lines in charts.values.flatMap { listOf(it.current, it.bigger) }) {
            assertTrue(lines.step > 0)
            assertTrue(lines.line.isNotEmpty())
            assertEquals(setOf(lines.line.size), setOf(lines.trend.size, lines.macd.size, lines.signal.size))
        }
        assertEquals(60_000, charts.values.first().current.step)
        assertEquals(900_000, charts.values.first().bigger.step)
    }

    @Test
    fun `reads the scan`() {
        val scan = Contract.fields("scan-latest").toScan()
        assertTrue(scan.picked.isNotEmpty())
        assertTrue(scan.total >= scan.coins.size)
        assertTrue(scan.symbols.containsAll(scan.coins.map { it.symbol }))
    }

    @Test
    fun `reads the progress of a scan`() {
        val progress = Contract.fields("scan-progress").toScanProgress()
        assertEquals(ScanProgress(1_797_402_603_000, ScanProgress.State.SCANNING, 12, 21), progress)
    }

    @Test
    fun `reads the history of a coin`() {
        val history = Contract.fields("history").toHistory()
        assertTrue(history.breakEven in 0.0..1.0)
        assertTrue(history.signals.isNotEmpty())
        assertTrue(history.signals.all { it.entry > 0 && it.time >= history.since })
        assertTrue(history.signals.all { (it.closedAt == null) == (it.won == null) && (it.closedAt ?: it.time) >= it.time })
        assertTrue(history.signals.all { it.stopLoss != null && it.takeProfit != null && it.decimals != null })
        assertTrue(history.signals.filter { it.won != null }.all { it.r != null })
        // The newest first.
        assertEquals(history.signals.sortedByDescending { it.time }, history.signals)
    }

    @Test
    fun `reads the results`() {
        val results = Contract.fields("results-summary").toResults()
        assertTrue(results.breakEven in 0.0..1.0)
        assertEquals(results.month.trades, results.month.curve.size)
        assertEquals(results.month.curve.size, results.month.curvePoints.size)
        assertTrue(results.month.curvePoints.all { it.time > 0L })
        assertEquals(results.month.r, results.month.curve.lastOrNull()?.toDouble() ?: 0.0, 0.01)
        assertEquals(results.month.r, results.month.curvePoints.lastOrNull()?.r ?: 0.0, 0.01)
        assertTrue(results.day.trades <= results.week.trades)
        assertTrue(results.all.trades >= results.month.trades)
        assertEquals(results.all.trades, results.all.daily.sumOf { it.trades })
        // Backward compatibility when an older server summary lacks "all" or "daily".
        val raw = org.json.JSONTokener(
            java.io.File(System.getProperty("contract")!!).resolve("results-summary.json").readText(),
        ).nextValue()
        val rawMap = toPlain(raw) as Map<*, *>
        val legacyMonth = (rawMap["month"] as Map<*, *>).filterKeys { it != "daily" }
        val legacyMap = rawMap.filterKeys { it != "all" } + ("month" to legacyMonth)
        val legacy = Fields(legacyMap).toResults()
        assertEquals(legacy.month, legacy.all)
        assertTrue(legacy.month.daily.isEmpty())

        val v5Delta = Contract.fields("v5-backtest-delta").toV5BacktestDelta()
        assertEquals(java.time.LocalDate.of(2026, 12, 23), v5Delta.throughDate)
        assertEquals(130.15, v5Delta.list22.maxDd, 0.01)
        assertEquals(110.87, v5Delta.list21.maxDd, 0.01)
        assertEquals(1, v5Delta.list22.trades.size)
        assertEquals("SKYAIUSDT", v5Delta.list22.trades.first().symbol)
        assertEquals(Kind.VOLATILE, v5Delta.list22.trades.first().kind)
    }

    @Test
    fun `reads every alert`() {
        val alerts = Contract.list("alerts").map { it.toAlert() }
        val place = alerts.first { it.type == AlertType.PLACE }
        assertEquals("COIN2USDT", place.symbol)
        assertEquals(Side.LONG, place.side)
        assertEquals(1.4503, place.entry)
        assertTrue(place.expiresAt > place.time)
        assertEquals(AlertType.NEW_LIST, alerts.first().type)
        assertEquals(alerts.map { it.number }.sorted(), alerts.map { it.number })
    }

    @Test
    fun `settings survive the way to the server and back`() {
        assertEquals(Settings(), settingsOf(null))
        assertEquals(Settings(), settingsOf(Settings().toMap()))
        val changed = Settings(
            enabled = false,
            bigger = "1h",
            stopLoss = 2.5,
            takeProfit = 6.0,
            risk = 1.0,
            altFilter = false,
            btcFilter = false,
            btcRiseFilter = false,
            volCoins = 3,
            spikeCoins = 0,
            alertsEnabled = false,
            alertsOff = setOf(AlertType.TAKE_PROFIT, AlertType.ALMOST),
            expiryMinutes = 5,
            muted = setOf("WIFUSDT"),
        )
        assertEquals(changed, settingsOf(changed.toMap()))
        assertEquals(false, (changed.toMap()["alerts"] as Map<*, *>)["takeProfit"])
        assertEquals(true, (changed.toMap()["alerts"] as Map<*, *>)["stopLoss"])
        assertEquals(false, (changed.toMap()["alerts"] as Map<*, *>)["almost"])
        assertEquals(false, (changed.toMap()["alerts"] as Map<*, *>)["enabled"])
        assertEquals(10.0, Settings().position)
    }

    @Test
    fun `reads all five Brkt contract documents`() {
        val live = Contract.fields("live-brkt").toBrktLive()
        assertTrue(live.enabled)
        assertFalse(live.btcRiseFilter)
        assertEquals(BrktConfidenceTier.MED, live.minConfidence)
        assertFalse(live.confidenceSizing)
        assertEquals(2, live.openCount)
        assertEquals(6, live.maxOpen)
        assertEquals(3, live.maxPerSide)
        assertEquals(4, live.coins.size)
        val arc = live.coins.first { it.symbol == "ARCUSDT" }
        assertEquals(BrktStatus.TRIGGERED, arc.status)
        assertEquals(Side.SHORT, arc.side)
        assertEquals(0.084, arc.slPct, 0.0001)
        assertEquals(0.168, arc.tpPct, 0.0001)
        assertEquals(4, arc.confidence?.score)
        assertEquals(BrktConfidenceTier.HIGH, arc.confidence?.tier)
        assertEquals(true, arc.confidence?.checks?.retailTrapped)
        val arcGates = assertNotNull(arc.brkt3)
        assertEquals(0.042, assertNotNull(arcGates.oiChange12h), 1e-6)
        assertEquals(true, arcGates.oiPassed)
        assertEquals(0.39, assertNotNull(arcGates.takerBuyRatio), 1e-6)
        assertEquals(true, arcGates.takerPassed)
        assertTrue(arcGates.vol50Passed)
        assertEquals(true, arcGates.ruleCPassed)
        assertEquals(BrktLevels(low30 = 0.0472, high30 = 0.0685, low90 = 0.0452, days = 90), arc.levels)
        val arcFunding = assertNotNull(arc.funding)
        assertEquals(-0.0176, arcFunding.rate, 1e-6)
        assertEquals(1, arcFunding.intervalHours)
        assertEquals(BrktSweep.LOW_90D, arc.evaluateLevels().sweep)
        assertFalse(arc.filtered)
        assertTrue(arc.canEnterNow(arc.price, live.checkedAt))
        val late = arc.enteredAt(arc.price, BrktSettings())
        assertEquals(arc.price, late.entry, 0.0001)
        val wif = live.coins.first { it.symbol == "WIFUSDT" }
        assertTrue(wif.filtered)
        assertEquals(BrktConfidenceTier.LOW, wif.confidence?.tier)
        assertEquals(false, wif.brkt3?.oiPassed)
        assertEquals(false, wif.brkt3?.takerPassed)
        assertEquals(false, wif.brkt3?.ruleCPassed)
        assertFalse(wif.isActiveTrade)
        assertFalse(wif.canEnterNow(wif.price, live.checkedAt))

        val charts = Contract.fields("brkt-charts-1").toBrktCharts()
        val arcChart = assertNotNull(charts["ARCUSDT"])
        assertEquals(3_600_000L, arcChart.h1.step)
        assertEquals(86_400_000L, arcChart.d1.step)
        assertEquals(48, arcChart.h1.toCandles().size)
        assertEquals(14, arcChart.d1.toCandles().size)

        val history = Contract.fields("brkt-history").toBrktHistory()
        assertEquals(3, history.signals.size)
        assertTrue(history.breakEven in 0.3..0.4)
        assertEquals(4, history.signals.first().confidenceScore)
        assertEquals(BrktConfidenceTier.HIGH, history.signals.first().confidenceTier)
        assertEquals(0.05355, assertNotNull(history.signals.first().stopLoss), 0.00001)
        assertEquals(0.0411, assertNotNull(history.signals.first().takeProfit), 0.00001)
        assertEquals(0.168, assertNotNull(history.signals.first().tpPct), 0.0001)
        assertEquals(true, history.signals.first().checks?.isShort)
        assertEquals(true, history.signals.first().checks?.retailTrapped)
        assertEquals(0.042, assertNotNull(history.signals.first().oiChange12h), 1e-6)
        assertEquals(0.39, assertNotNull(history.signals.first().takerBuyRatio), 1e-6)

        val results = Contract.fields("brkt-results-summary").toBrktResults()
        assertEquals(3.0, results.atrMult)
        assertEquals(2.0, results.rr)
        assertEquals(BrktConfidenceTier.MED, results.minConfidence)
        assertEquals(0.45, results.backtest)
        assertTrue(results.month.trades >= results.week.trades)
        assertTrue(results.all.trades > results.month.trades)
        assertEquals(5, results.allByTier.totalTrades)
        assertEquals(1, results.allByTier.low.trades)
        assertNotNull(results.month.avgStopPct)
        assertTrue((results.all.avgHoldMs ?: 0L) > 0L)
        val firstRecent = results.all.recent.first()
        assertNotNull(firstRecent.openedAt)
        assertEquals(0.052, assertNotNull(firstRecent.entry), 0.0001)
        assertEquals(0.05637, assertNotNull(firstRecent.stopLoss), 0.00001)
        assertEquals(0.04326, assertNotNull(firstRecent.takeProfit), 0.00001)
        assertEquals(0.015, assertNotNull(firstRecent.fundingR), 0.0001)
        assertEquals(5, firstRecent.decimals)
        assertEquals(true, firstRecent.checks?.decisiveBreak)
        assertEquals(0.042, assertNotNull(firstRecent.oiChange12h), 1e-6)
        assertEquals(0.39, assertNotNull(firstRecent.takerBuyRatio), 1e-6)
        assertTrue(results.all.daily.isNotEmpty())
        assertEquals(results.all.curve.size, results.all.curvePoints.size)
        assertTrue(results.all.curvePoints.all { it.time > 0L })
        assertEquals(results.all.r, results.all.curvePoints.lastOrNull()?.r ?: 0.0, 0.01)
        assertEquals(results.all.trades, results.all.daily.sumOf { it.trades })
        assertEquals(results.all.r, results.all.daily.sumOf { it.r }, 0.001)
        // Backward compatibility when an older server summary lacks the "all" or "daily" fields.
        val raw = org.json.JSONTokener(
            java.io.File(System.getProperty("contract")!!).resolve("brkt-results-summary.json").readText(),
        ).nextValue()
        val rawMap = toPlain(raw) as Map<*, *>
        val legacyMonth = (rawMap["month"] as Map<*, *>).filterKeys { it != "daily" }
        val legacyMap = rawMap.filterKeys { it != "all" } + ("month" to legacyMonth)
        val legacyResults = Fields(legacyMap).toBrktResults()
        assertEquals(legacyResults.month, legacyResults.all)
        assertTrue(legacyResults.month.daily.isEmpty())
        // Wilson 95% confidence bounds.
        assertEquals(BrktWinRange(0.0, 1.0), wilson95(0, 0))
        val early = wilson95(10, 24)
        assertTrue(early.low in 0.23..0.26 && early.high in 0.60..0.63)
        val confirmed = wilson95(72, 175)
        assertTrue(confirmed.low >= 0.34 && confirmed.high in 0.48..0.50)
        val failing = wilson95(42, 160)
        assertTrue(failing.high < 0.34)

        val alerts = Contract.list("brkt-alerts").map { it.toBrktAlert() }
        val entry = alerts.first { it.type == BrktAlertType.ENTRY && !it.filtered }
        assertEquals("ARCUSDT", entry.symbol)
        assertEquals(Side.SHORT, entry.side)
        assertEquals(7.14, entry.sizeUsd)
        assertEquals(0.6, entry.riskUsd)
        assertEquals(4, entry.confidenceScore)
        assertEquals(5, entry.scoreMax)
        assertEquals(5, entry.effectiveScoreMax)
        assertEquals(BrktConfidenceTier.HIGH, entry.confidenceTier)
        assertEquals(BrktSweep.LOW_90D, entry.levelSweep)
        assertFalse(entry.lower30dLong)
        // Legacy pre-upgrade v0.4.x alerts lacking scoreMax infer /4 cleanly for HIGH 3 and MED 2.
        assertEquals(4, entry.copy(confidenceScore = 3, scoreMax = null).effectiveScoreMax)
        assertEquals(4, entry.copy(confidenceTier = BrktConfidenceTier.MED, confidenceScore = 2, scoreMax = null).effectiveScoreMax)
        val filtered = alerts.first { it.type == BrktAlertType.ENTRY && it.filtered }
        assertEquals("WIFUSDT", filtered.symbol)
        assertEquals(BrktConfidenceTier.LOW, filtered.confidenceTier)
        assertEquals(null, filtered.levelSweep)
        assertTrue(filtered.lower30dLong)

        val delta = Contract.fields("brkt-backtest-delta").toBrktBacktestDelta()
        assertEquals(java.time.LocalDate.of(2026, 12, 26), delta.throughDate)
        val med32 = delta.presets.getValue(BrktPreset.ATR3_RR2).med
        assertEquals(2, med32.days.size)
        assertEquals(2, med32.trades.size)
        assertEquals("OUSDT", med32.trades.first().symbol)
        assertEquals(java.time.LocalDate.of(2026, 12, 25), med32.trades.first().closedDate)
        assertEquals(true, med32.trades.first().checks.highLiquidity)
        assertEquals(true, med32.trades.first().checks.retailTrapped)
        assertEquals(0.042, assertNotNull(med32.trades.first().oiChange12h), 1e-6)
        assertEquals(0.39, assertNotNull(med32.trades.first().takerBuyRatio), 1e-6)
        assertEquals(1, delta.presets.getValue(BrktPreset.ATR3_RR175).med.days.size)
        assertEquals(1, delta.presets.getValue(BrktPreset.ATR3_RR175).med.trades.size)
        assertEquals(BrktPreset.entries.toSet(), delta.presets.keys)
        val med25 = delta.presets.getValue(BrktPreset.ATR3_RR25).med
        assertEquals(1, med25.days.size)
        assertEquals(1, med25.trades.size)
        assertEquals("OUSDT", med25.trades.first().symbol)
        assertEquals(2.47, med25.trades.first().netR, 1e-4)
        assertEquals(0.3, med25.trades.first().tpPct, 1e-4)
    }

    @Test
    fun `Brkt settings survive the way to the server and back and lock Brkt3 invariants`() {
        assertEquals(BrktSettings(), brktSettingsOf(null))
        assertEquals(BrktSettings(), brktSettingsOf(BrktSettings().toMap()))
        val changed = BrktSettings(
            enabled = false,
            risk = 0.4,
            maxOpen = 6,
            maxPerSide = 3,
            minConfidence = BrktConfidenceTier.HIGH,
            confidenceSizing = true,
            tierMult = BrktTierMult(low = 0.25, med = 1.0, high = 1.5),
            volCoins = 2,
            spikeCoins = 1,
            alertsEnabled = false,
            alertsOff = setOf(BrktAlertType.TAKE_PROFIT, BrktAlertType.STOP_LOSS),
            muted = setOf("ARCUSDT"),
        )
        assertEquals(changed, brktSettingsOf(changed.toMap()))
        assertEquals(BrktCapMode.SIDE_3, BrktSettings().capMode)
        assertEquals(BrktCapMode.SIDE_3, changed.capMode)
        assertEquals(BrktCapMode.SIDE_3, brktSettingsOf(mapOf("maxOpen" to 6.0)).capMode)
        assertEquals(BrktCapMode.SIDE_3, brktSettingsOf(mapOf("maxOpen" to 5.0, "maxPerSide" to 3.0)).capMode)
        assertEquals(BrktCapMode.SIDE_3, brktSettingsOf(mapOf("maxPerSide" to 3.0)).capMode)
        assertEquals(BrktCapMode.CAP_5, brktSettingsOf(mapOf("maxPerSide" to 0.0)).capMode)
        assertEquals(BrktCapMode.OFF, brktSettingsOf(mapOf("maxOpen" to 0.0)).capMode)
        assertEquals(BrktCapMode.CAP_3, brktSettingsOf(mapOf("maxOpen" to 3.0)).capMode)
        assertEquals(BrktCapMode.CAP_5, brktSettingsOf(mapOf("maxOpen" to 5.0)).capMode)
        // Legacy Firestore docs with non-locked maxSl or filter toggles silently coerce to Brkt3 invariants.
        val coerced = brktSettingsOf(
            mapOf("maxSl" to 8.0, "altFilter" to false, "btcFilter" to false, "btcRiseFilter" to true),
        )
        assertEquals(12.0, coerced.maxSl)
        assertTrue(coerced.altFilter)
        assertTrue(coerced.btcFilter)
        assertFalse(coerced.btcRiseFilter)
        // Legacy Firestore docs with "closed: false" still turn both TP and SL switches off.
        val legacyClosedOff = brktSettingsOf(mapOf("alerts" to mapOf("closed" to false)))
        assertEquals(
            setOf(BrktAlertType.TAKE_PROFIT, BrktAlertType.STOP_LOSS, BrktAlertType.FORMING),
            legacyClosedOff.alertsOff,
        )
        assertEquals(0.65 / 0.12, BrktSettings().smallestSize, 0.001)
        assertEquals(0.65 * 0.5 / 0.12, BrktSettings(minConfidence = BrktConfidenceTier.LOW, confidenceSizing = true).smallestSize, 0.001)
        assertEquals(0.65 * 0.75 / 0.12, BrktSettings(minConfidence = BrktConfidenceTier.MED, confidenceSizing = true).smallestSize, 0.001)
        assertEquals(0.65 * 1.25 / 0.12, BrktSettings(minConfidence = BrktConfidenceTier.HIGH, confidenceSizing = true).smallestSize, 0.001)
    }

    @Test
    fun `pickCoins supports 3+0 and 2+2 independently`() {
        val coins = listOf(
            ScannedCoin("S1USDT", 5e7, 5.0, 0.01, 0.1),
            ScannedCoin("S2USDT", 5e7, 4.0, 0.01, 0.1),
            ScannedCoin("V1USDT", 5e7, 1.0, 0.01, 0.5),
            ScannedCoin("V2USDT", 5e7, 1.0, 0.01, 0.4),
            ScannedCoin("V3USDT", 5e7, 1.0, 0.01, 0.3),
        )
        assertEquals(
            listOf("V1USDT", "V2USDT", "V3USDT"),
            pickCoins(coins, spikeCoins = 0, volCoins = 3).map { it.symbol },
        )
        assertEquals(
            listOf("V1USDT", "V2USDT", "S1USDT", "S2USDT"),
            pickCoins(coins, spikeCoins = 2, volCoins = 2).map { it.symbol },
        )
    }

    @Test
    fun `reads whole numbers as prices`() {
        // Firestore gives a Long when a price has nothing after the point.
        val fields = Fields(mapOf("entry" to 2L, "open" to true))
        assertEquals(2.0, fields.double("entry"))
        assertFalse(runCatching { fields.double("open") }.isSuccess)
    }

    @Test
    fun `reads all three Brkt bot contract documents and computes risk preview`() {
        val status = Contract.fields("brkt-bot-status").toBotStatus()
        assertEquals(BotMode.DEMO, status.mode)
        assertTrue(status.enabled)
        assertFalse(status.locked)
        assertFalse(status.hasLiveKeys)
        assertFalse(status.startupRecovered)
        assertEquals(10.0, status.serverMaxRiskUsd, 0.001)

        // Missing startupRecovered from older servers defaults to true so Live does not appear stuck recovering
        val rawStatusMap = toPlain(
            org.json.JSONTokener(
                java.io.File(System.getProperty("contract")!!).resolve("brkt-bot-status.json").readText(),
            ).nextValue(),
        ) as Map<*, *>
        val legacyStatus = Fields(rawStatusMap.filterKeys { it != "startupRecovered" }).toBotStatus()
        assertTrue(legacyStatus.startupRecovered)

        // isLiveBotRecovering only activates on enabled, unlocked Live Bot with keys before recovery completes
        val liveUnrecovered = status.copy(mode = BotMode.LIVE, hasLiveKeys = true, startupRecovered = false)
        assertTrue(isLiveBotRecovering(BotMode.LIVE, enabled = true, locked = false, status = liveUnrecovered))
        assertFalse(isLiveBotRecovering(BotMode.LIVE, enabled = true, locked = true, status = liveUnrecovered))
        assertFalse(isLiveBotRecovering(BotMode.LIVE, enabled = false, locked = false, status = liveUnrecovered))
        assertFalse(isLiveBotRecovering(BotMode.DEMO, enabled = true, locked = false, status = liveUnrecovered))
        assertFalse(
            isLiveBotRecovering(
                BotMode.LIVE,
                enabled = true,
                locked = false,
                status = liveUnrecovered.copy(startupRecovered = true),
            ),
        )
        assertFalse(
            isLiveBotRecovering(
                BotMode.LIVE,
                enabled = true,
                locked = false,
                status = liveUnrecovered.copy(hasLiveKeys = false),
            ),
        )
        assertEquals(BotHealthStatus.NORMAL, status.healthStatus)
        assertEquals(107.94, status.demo.walletUsdt, 0.001)
        assertEquals(1, status.demo.demoEpoch)
        assertEquals(1, status.openPositions.size)
        val open = status.openPositions.first()
        assertEquals("ARCUSDT", open.symbol)
        assertEquals(Side.SHORT, open.side)
        assertEquals(4, open.leverage)
        assertTrue(open.slArmed && open.tpArmed)
        assertEquals(BotTpOrderType.LIMIT, open.tpOrderType)

        val results = Contract.fields("brkt-bot-results").toBotResults()
        assertEquals(BotMode.DEMO, results.mode)
        assertEquals(1, results.all.trades)
        assertEquals(results.all.curve.size, results.all.curvePoints.size)
        assertTrue(results.all.curvePoints.all { it.time > 0L })
        assertEquals(1.94, results.all.r, 0.001)
        assertEquals(1.94, results.all.curvePoints.lastOrNull()?.r ?: 0.0, 0.01)
        assertEquals(1.94, results.all.usdt, 0.001)
        assertEquals(-0.04, assertNotNull(results.all.vsPaperR), 0.001)
        assertTrue(results.all.skips.isEmpty())
        val trade = results.all.recent.first()
        assertEquals("TAOUSDT", trade.symbol)
        assertEquals(BotExitReason.TAKE_PROFIT, trade.exitReason)
        assertEquals(0.99, trade.plannedRiskUsdt, 0.001)
        assertEquals(1.0, trade.actualRiskUsdt, 0.001)

        // Verify BotSkippedEntry parsing & backward compatibility when "skips" is omitted.
        val rawBot = org.json.JSONTokener(
            java.io.File(System.getProperty("contract")!!).resolve("brkt-bot-results.json").readText(),
        ).nextValue()
        val rawBotMap = toPlain(rawBot) as Map<*, *>
        val sampleSkip = mapOf(
            "symbol" to "WIFUSDT",
            "side" to "SHORT",
            "barOpenTime" to 1_797_350_400_000L,
            "time" to 1_797_354_003_000L,
            "reason" to "Price drifted 1.45% (max 1.00%)",
        )
        val withSkipsAll = (rawBotMap["all"] as Map<*, *>) + ("skips" to listOf(sampleSkip))
        val parsedWithSkips = Fields(rawBotMap + ("all" to withSkipsAll)).toBotResults()
        assertEquals(1, parsedWithSkips.all.skips.size)
        assertEquals(
            BotSkippedEntry("WIFUSDT", Side.SHORT, 1_797_350_400_000L, 1_797_354_003_000L, "Price drifted 1.45% (max 1.00%)"),
            parsedWithSkips.all.skips.first(),
        )
        val legacyAll = (rawBotMap["all"] as Map<*, *>).filterKeys { it != "skips" }
        assertTrue(Fields(rawBotMap + ("all" to legacyAll)).toBotResults().all.skips.isEmpty())

        val alerts = Contract.list("brkt-bot-alerts").map { it.toBotAlert() }
        assertEquals(2, alerts.size)
        assertEquals(BotAlertType.FILLED, alerts[0].type)
        assertTrue(alerts[0].silent)
        assertEquals(BotAlertType.TAKE_PROFIT, alerts[1].type)
        for (a in alerts) {
            assertFalse(a.title.contains('\u00b7') || a.body.contains('\u00b7'))
            assertFalse(a.title.contains('\u2014') || a.body.contains('\u2014'))
        }

        // BrktBotSettings round-trip
        assertEquals(BrktBotSettings(), brktBotSettingsOf(null))
        assertEquals(BrktBotSettings(), brktBotSettingsOf(BrktBotSettings().toMap()))
        val custom = BrktBotSettings(
            enabled = true,
            mode = BotMode.LIVE,
            syncStrategy = false,
            riskMode = BotRiskMode.FIXED,
            riskPct = 1.5,
            fixedRiskUsdt = 2.0,
            leverage = 5,
            tpOrderType = BotTpOrderType.MARKET,
            lockOnFailingHealth = false,
            demoStartingUsdt = 250.0,
            notifications = BotNotificationSettings(
                enabled = true,
                errors = false,
                filled = true,
                takeProfit = false,
                stopLoss = true,
                skipped = false,
                mutePaperWhileOn = false,
                silentDemo = false,
            ),
            custom = BotStrategyOverride(
                atrMult = 3.5,
                rr = 1.5,
                minConfidence = BrktConfidenceTier.HIGH,
                confidenceSizing = true,
                tierMult = BrktTierMult(low = 0.5, med = 0.75, high = 1.5),
                maxOpen = 5,
                maxPerSide = 0,
                volCoins = 2,
                spikeCoins = 1,
            ),
        )
        assertEquals(custom, brktBotSettingsOf(custom.toMap()))

        // Risk preview math (mirrors server/src/bot/sizing.ts)
        val ok = computeBotRiskPreview(BrktBotSettings(), walletUsdt = 100.0, capMode = BrktCapMode.SIDE_3)
        assertEquals(1.0, ok.effectiveRiskUsdt, 0.001)
        assertFalse(ok.floored)
        assertEquals(37.5, ok.peakMarginPct, 0.1)
        assertEquals(BotLeverageSeverity.OK, ok.severity)

        val small = computeBotRiskPreview(BrktBotSettings(riskPct = 1.0, leverage = 4), walletUsdt = 30.0, capMode = BrktCapMode.SIDE_3)
        assertEquals(0.65, small.effectiveRiskUsdt, 0.001)
        assertTrue(small.floored)
        assertEquals(0.65 / 30.0, small.effectiveRiskShare, 0.0001)
        assertEquals(BotLeverageSeverity.TIGHT, small.severity)

        val lev5 = computeBotRiskPreview(BrktBotSettings(leverage = 5), walletUsdt = 100.0, capMode = BrktCapMode.SIDE_3)
        assertEquals(BotLeverageSeverity.CAUTION_5X, lev5.severity)

        val incompat = computeBotRiskPreview(BrktBotSettings(riskPct = 2.0, leverage = 2), walletUsdt = 100.0, capMode = BrktCapMode.SIDE_3)
        assertEquals(BotLeverageSeverity.INCOMPATIBLE, incompat.severity)
        assertTrue(incompat.peakMarginPct > 90.0)
    }

    @Test
    fun `an alert from before keepUntil is still read`() {
        val old = mapOf(
            "id" to "1", "number" to 1L, "type" to "PLACE", "time" to 5L, "expiresAt" to 7L, "decimals" to 2L,
        )
        assertEquals(7L, Fields(old).toAlert().keepUntil)
    }

    @Test
    fun `enumOrNull returns null on unknown future enum strings`() {
        assertEquals(null, Fields(mapOf("side" to "FUTURE_SIDE")).enumOrNull<Side>("side"))
        assertEquals(Side.LONG, Fields(mapOf("side" to "long")).enumOrNull<Side>("side"))
    }
}
