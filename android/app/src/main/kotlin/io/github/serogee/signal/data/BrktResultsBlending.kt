package io.github.serogee.signal.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.min

private const val HOUR_MS = 3_600_000L

enum class BrktResultsSource(
    val pillLabel: String,
    val menuLabel: String,
    val description: String,
) {
    ALL("All", "All (Recommended)", "Live > Demo > Paper, no gaps"),
    PAPER("Paper", "Paper", "Paper Brkt3 tracking only"),
    DEMO("Demo", "Demo Bot", "Virtual USDT on Mainnet prices"),
    LIVE("Live", "Live Bot", "Real Binance Futures execution"),
}

enum class BrktTradeOrigin(val badge: String) {
    LIVE("Live"),
    DEMO("Demo"),
    PAPER("Paper"),
}

data class BotExecutionInfo(
    val mode: BotMode,
    val fillPrice: Double,
    val slippagePct: Double,
    val qty: Double,
    val leverage: Int,
    val plannedRiskUsdt: Double,
    val actualRiskUsdt: Double,
    val feeUsdt: Double,
    val fundingUsdt: Double,
    val netUsdt: Double,
    val tpOrderType: BotTpOrderType,
    val exitReason: BotExitReason,
    val orderId: String? = null,
)

fun BotClosedTrade.toExecutionInfo(): BotExecutionInfo = BotExecutionInfo(
    mode = mode,
    fillPrice = fillPrice,
    slippagePct = slippagePct,
    qty = qty,
    leverage = leverage,
    plannedRiskUsdt = plannedRiskUsdt,
    actualRiskUsdt = actualRiskUsdt,
    feeUsdt = feeUsdt,
    fundingUsdt = fundingUsdt,
    netUsdt = netUsdt,
    tpOrderType = tpOrderType,
    exitReason = exitReason,
    orderId = orderId,
)

data class BlendedTrade(
    val key: String,
    val origin: BrktTradeOrigin,
    val symbol: String,
    val side: Side,
    val won: Boolean,
    val exitWon: Boolean,
    val r: Double,
    val priceR: Double?,
    val fundingR: Double?,
    val slPct: Double,
    val tpPct: Double?,
    val openedAt: Long?,
    val time: Long,
    val barOpenTime: Long?,
    val entry: Double?,
    val stopLoss: Double?,
    val takeProfit: Double?,
    val decimals: Int?,
    val netUsdt: Double?,
    val confidenceScore: Int?,
    val confidenceTier: BrktConfidenceTier?,
    val checks: BrktConfidenceChecks?,
    val oiChange12h: Double?,
    val takerBuyRatio: Double?,
    val botExecution: BotExecutionInfo? = null,
)

data class BlendedResultsView(
    val source: BrktResultsSource,
    val from: Long,
    val won: Int,
    val trades: Int,
    val r: Double,
    val dollars: Double,
    val riskHint: Double?,
    val feesUsdt: Double?,
    val fundingUsdt: Double?,
    val vsPaperR: Double?,
    val skippedCount: Int,
    val avgStopPct: Double?,
    val avgHoldMs: Long?,
    val losingStreak: Int,
    val deepestDrop: Double,
    val curve: List<Float>,
    val daily: List<BrktDayBucket>,
    val shorts: Count,
    val longs: Count,
    val volatile: Count,
    val spike: Count,
    val watched: Count,
    val hasKindSplits: Boolean,
    val recent: List<BlendedTrade>,
    val liveCount: Int,
    val demoCount: Int,
    val paperCount: Int,
    val liveSkippedCount: Int,
    val mixedPresets: Boolean,
    val botPresetSummary: String?,
    val paperPresetSummary: String?,
    val sourceSubtitle: String?,
    val showOriginBadges: Boolean,
)

private fun utcDay(ms: Long): LocalDate =
    Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

/**
 * Aligns both Bot trades (which store 1h candle barOpenTime, e.g. 13:00) and Paper trades
 * (which store openedAt = barCloseTime + 1, e.g. 14:00) onto the same UTC entry hour bucket.
 */
private fun botDedupeKey(symbol: String, side: Side, barOpenTime: Long, openedAt: Long): String {
    val entryAnchor = if (barOpenTime > 0L) barOpenTime + HOUR_MS else openedAt
    return "$symbol:${side.name}:${(entryAnchor + 1_000L) / HOUR_MS}"
}

private fun paperDedupeKey(symbol: String, side: Side, openedAt: Long?, closedAt: Long): String {
    val anchor = openedAt ?: closedAt
    return "$symbol:${side.name}:${(anchor + 1_000L) / HOUR_MS}"
}

private fun BotClosedTrade.toBlended(origin: BrktTradeOrigin): BlendedTrade = BlendedTrade(
    key = "${origin.name.lowercase()}-$tradeId-$time",
    origin = origin,
    symbol = symbol,
    side = side,
    won = won,
    exitWon = exitWon,
    r = r,
    priceR = priceR,
    fundingR = fundingR,
    slPct = slPct,
    tpPct = tpPct,
    openedAt = openedAt,
    time = time,
    barOpenTime = barOpenTime,
    entry = fillPrice,
    stopLoss = stopLoss,
    takeProfit = takeProfit,
    decimals = decimals,
    netUsdt = netUsdt,
    confidenceScore = confidenceScore,
    confidenceTier = confidenceTier,
    checks = checks,
    oiChange12h = oiChange12h,
    takerBuyRatio = takerBuyRatio,
    botExecution = toExecutionInfo(),
)

private fun BrktClosedTrade.toBlended(idx: Int, paperRisk: Double): BlendedTrade = BlendedTrade(
    key = "paper-$symbol-$time-$idx",
    origin = BrktTradeOrigin.PAPER,
    symbol = symbol,
    side = side,
    won = won,
    exitWon = priceR?.let { it > 0.0 } ?: won,
    r = r,
    priceR = priceR,
    fundingR = fundingR,
    slPct = slPct,
    tpPct = tpPct,
    openedAt = openedAt,
    time = time,
    barOpenTime = openedAt,
    entry = entry,
    stopLoss = stopLoss,
    takeProfit = takeProfit,
    decimals = decimals,
    netUsdt = r * paperRisk,
    confidenceScore = confidenceScore,
    confidenceTier = confidenceTier,
    checks = checks,
    oiChange12h = oiChange12h,
    takerBuyRatio = takerBuyRatio,
    botExecution = null,
)

private fun isMixedPresets(appBrkt: BrktSettings, botSettings: BrktBotSettings?): Boolean {
    if (botSettings == null || botSettings.syncStrategy) return false
    val c = botSettings.custom
    return c.preset != appBrkt.preset ||
        c.minConfidence != appBrkt.minConfidence ||
        c.capMode != appBrkt.capMode ||
        c.volCoins != appBrkt.volCoins ||
        c.spikeCoins != appBrkt.spikeCoins ||
        c.confidenceSizing != appBrkt.confidenceSizing ||
        (c.confidenceSizing && c.tierMult != appBrkt.tierMult)
}

private fun compactPresetTag(atrMult: Double, rr: Double): String {
    val a = if (atrMult % 1.0 == 0.0) atrMult.toInt().toString() else atrMult.toString()
    val r = if (rr % 1.0 == 0.0) rr.toInt().toString() else rr.toString()
    return "${a}x/${r}R"
}

private fun bucketsFromPeriod(daily: List<BrktDailyStat>, recentTimesAndR: List<Triple<Long, Double, Boolean>>): List<BrktDayBucket> {
    if (daily.isNotEmpty()) return brktLiveDayBuckets(daily)
    if (recentTimesAndR.isEmpty()) return emptyList()
    return recentTimesAndR
        .groupBy { utcDay(it.first) }
        .entries
        .sortedBy { it.key }
        .map { (date, list) ->
            BrktDayBucket(
                date = date,
                r = list.sumOf { it.second },
                won = list.count { it.third },
                lost = list.count { !it.third },
            )
        }
}

/**
 * Pure 4-way source resolver for Brkt3 Results:
 * - ALL: prioritizes Live Bot > Demo Bot > Paper on (symbol, side, barHour) with zero gaps or double-counts.
 *   Falls back cleanly to full server-side Paper aggregates when no Bot trades exist in the span.
 * - PAPER: pure Paper Brkt3 results.
 * - DEMO: pure Demo Bot results (compounded USDT, fees, funding, vs Paper).
 * - LIVE: pure Live Bot results (compounded USDT, fees, funding, vs Paper).
 */
fun blendBrktResults(
    source: BrktResultsSource,
    paper: BrktPeriod?,
    demo: BotResultsPeriod?,
    live: BotResultsPeriod?,
    appBrkt: BrktSettings,
    botSettings: BrktBotSettings?,
): BlendedResultsView {
    val paperRisk = paper?.risk ?: appBrkt.risk
    val mixed = isMixedPresets(appBrkt, botSettings)
    val botPresetTag = botSettings?.let { compactPresetTag(it.custom.atrMult, it.custom.rr) }
    val paperPresetTag = compactPresetTag(appBrkt.atrMult, appBrkt.rr)

    fun paperOnlyView(): BlendedResultsView {
        val p = paper
        if (p == null) {
            return emptyBlendedView(source)
        }
        val rows = p.recent.mapIndexed { idx, tr -> tr.toBlended(idx, paperRisk) }
        val daily = bucketsFromPeriod(p.daily, p.recent.map { Triple(it.time, it.r, it.won) })
        return BlendedResultsView(
            source = source,
            from = p.from,
            won = p.won,
            trades = p.trades,
            r = p.r,
            dollars = p.dollars,
            riskHint = p.risk,
            feesUsdt = null,
            fundingUsdt = null,
            vsPaperR = null,
            skippedCount = 0,
            avgStopPct = p.avgStopPct,
            avgHoldMs = p.avgHoldMs,
            losingStreak = p.losingStreak,
            deepestDrop = p.deepestDrop,
            curve = p.curve,
            daily = daily,
            shorts = p.shorts,
            longs = p.longs,
            volatile = p.volatile,
            spike = p.spike,
            watched = p.watched,
            hasKindSplits = true,
            recent = rows,
            liveCount = 0,
            demoCount = 0,
            paperCount = p.trades,
            liveSkippedCount = 0,
            mixedPresets = false,
            botPresetSummary = null,
            paperPresetSummary = null,
            sourceSubtitle = null,
            showOriginBadges = false,
        )
    }

    fun botOnlyView(period: BotResultsPeriod?, origin: BrktTradeOrigin): BlendedResultsView {
        if (period == null || period.trades == 0) {
            return emptyBlendedView(source, skippedCount = period?.skippedCount ?: 0)
        }
        val rows = period.recent.map { it.toBlended(origin) }
        val daily = bucketsFromPeriod(period.daily, period.recent.map { Triple(it.time, it.r, it.won) })
        val shorts = Count(rows.count { it.side == Side.SHORT && it.won }, rows.count { it.side == Side.SHORT })
        val longs = Count(rows.count { it.side == Side.LONG && it.won }, rows.count { it.side == Side.LONG })
        val label = if (origin == BrktTradeOrigin.LIVE) "Live Bot" else "Demo Bot"
        val skipText = if (period.skippedCount > 0) " (${period.skippedCount} skip)" else ""
        return BlendedResultsView(
            source = source,
            from = period.from,
            won = period.won,
            trades = period.trades,
            r = period.r,
            dollars = period.usdt,
            riskHint = null,
            feesUsdt = period.feesUsdt,
            fundingUsdt = period.fundingUsdt,
            vsPaperR = period.vsPaperR,
            skippedCount = period.skippedCount,
            avgStopPct = period.avgStopPct,
            avgHoldMs = period.avgHoldMs,
            losingStreak = period.losingStreak,
            deepestDrop = period.deepestDrop,
            curve = period.curve,
            daily = daily,
            shorts = shorts,
            longs = longs,
            volatile = Count(0, 0),
            spike = Count(0, 0),
            watched = Count(0, 0),
            hasKindSplits = false,
            recent = rows,
            liveCount = if (origin == BrktTradeOrigin.LIVE) period.trades else 0,
            demoCount = if (origin == BrktTradeOrigin.DEMO) period.trades else 0,
            paperCount = 0,
            liveSkippedCount = if (origin == BrktTradeOrigin.LIVE) period.skippedCount else 0,
            mixedPresets = false,
            botPresetSummary = null,
            paperPresetSummary = null,
            sourceSubtitle = "${period.trades} $label$skipText",
            showOriginBadges = false,
        )
    }

    return when (source) {
        BrktResultsSource.PAPER -> paperOnlyView()
        BrktResultsSource.DEMO -> botOnlyView(demo, BrktTradeOrigin.DEMO)
        BrktResultsSource.LIVE -> botOnlyView(live, BrktTradeOrigin.LIVE)
        BrktResultsSource.ALL -> {
            val liveTrades = live?.recent.orEmpty()
            val demoTrades = demo?.recent.orEmpty()
            val liveSkips = live?.skippedCount ?: 0
            // When neither Live nor Demo has trades in this span, preserve exact server-side Paper aggregates.
            if (liveTrades.isEmpty() && demoTrades.isEmpty()) {
                return paperOnlyView()
            }
            val claimed = HashSet<String>()
            val merged = ArrayList<BlendedTrade>()

            var liveCount = 0
            for (tr in liveTrades) {
                val k = botDedupeKey(tr.symbol, tr.side, tr.barOpenTime, tr.openedAt)
                if (claimed.add(k)) {
                    merged += tr.toBlended(BrktTradeOrigin.LIVE)
                    liveCount++
                }
            }
            var demoCount = 0
            for (tr in demoTrades) {
                val k = botDedupeKey(tr.symbol, tr.side, tr.barOpenTime, tr.openedAt)
                if (claimed.add(k)) {
                    merged += tr.toBlended(BrktTradeOrigin.DEMO)
                    demoCount++
                }
            }
            var paperCount = 0
            val paperRows = paper?.recent.orEmpty()
            for ((idx, tr) in paperRows.withIndex()) {
                val k = paperDedupeKey(tr.symbol, tr.side, tr.openedAt, tr.time)
                if (claimed.add(k)) {
                    merged += tr.toBlended(idx, paperRisk)
                    paperCount++
                }
            }

            if (merged.isEmpty()) return emptyBlendedView(source)

            val oldestFirst = merged.sortedBy { it.time }
            val newestFirst = oldestFirst.asReversed()
            var cumR = 0.0
            var peakR = 0.0
            var maxDd = 0.0
            var curStreak = 0
            var maxStreak = 0
            val curve = ArrayList<Float>(oldestFirst.size)
            for (tr in oldestFirst) {
                cumR += tr.r
                curve += cumR.toFloat()
                if (cumR > peakR) peakR = cumR
                val dd = cumR - peakR
                if (dd < maxDd) maxDd = dd
                if (tr.won) {
                    curStreak = 0
                } else {
                    curStreak++
                    if (curStreak > maxStreak) maxStreak = curStreak
                }
            }

            val won = oldestFirst.count { it.won }
            val totalDollars = oldestFirst.sumOf { it.netUsdt ?: (it.r * paperRisk) }
            val botRows = oldestFirst.mapNotNull { it.botExecution }
            val feesUsdt = if (botRows.isNotEmpty()) botRows.sumOf { it.feeUsdt } else null
            val fundingUsdt = if (botRows.isNotEmpty()) botRows.sumOf { it.fundingUsdt } else null
            val avgStopPct = oldestFirst.map { it.slPct }.average()
            val holds = oldestFirst.mapNotNull { tr -> tr.openedAt?.let { (tr.time - it).coerceAtLeast(0L) } }
            val avgHoldMs = if (holds.isNotEmpty()) holds.average().toLong() else null
            val daily = oldestFirst
                .groupBy { utcDay(it.time) }
                .entries
                .sortedBy { it.key }
                .map { (date, list) ->
                    BrktDayBucket(
                        date = date,
                        r = list.sumOf { it.r },
                        won = list.count { it.won },
                        lost = list.count { !it.won },
                    )
                }
            val fromCandidates = listOfNotNull(paper?.from, demo?.from, live?.from).filter { it > 0L }
            val from = fromCandidates.minOrNull() ?: oldestFirst.first().time

            val parts = buildList {
                if (liveCount > 0) {
                    add(if (liveSkips > 0) "$liveCount Live ($liveSkips skip)" else "$liveCount Live")
                }
                if (demoCount > 0) add("$demoCount Demo")
                if (paperCount > 0) add("$paperCount Paper")
            }

            val shorts = Count(oldestFirst.count { it.side == Side.SHORT && it.won }, oldestFirst.count { it.side == Side.SHORT })
            val longs = Count(oldestFirst.count { it.side == Side.LONG && it.won }, oldestFirst.count { it.side == Side.LONG })

            BlendedResultsView(
                source = source,
                from = min(from, oldestFirst.first().time),
                won = won,
                trades = oldestFirst.size,
                r = cumR,
                dollars = totalDollars,
                riskHint = null,
                feesUsdt = feesUsdt,
                fundingUsdt = fundingUsdt,
                vsPaperR = live?.vsPaperR ?: demo?.vsPaperR,
                skippedCount = liveSkips + (demo?.skippedCount ?: 0),
                avgStopPct = avgStopPct,
                avgHoldMs = avgHoldMs,
                losingStreak = maxStreak,
                deepestDrop = maxDd,
                curve = curve,
                daily = daily,
                shorts = shorts,
                longs = longs,
                volatile = Count(0, 0),
                spike = Count(0, 0),
                watched = Count(0, 0),
                hasKindSplits = false,
                recent = newestFirst,
                liveCount = liveCount,
                demoCount = demoCount,
                paperCount = paperCount,
                liveSkippedCount = liveSkips,
                mixedPresets = mixed && (liveCount > 0 || demoCount > 0),
                botPresetSummary = botPresetTag,
                paperPresetSummary = paperPresetTag,
                sourceSubtitle = parts.joinToString(", "),
                showOriginBadges = true,
            )
        }
    }
}

private fun emptyBlendedView(source: BrktResultsSource, skippedCount: Int = 0) = BlendedResultsView(
    source = source,
    from = 0L,
    won = 0,
    trades = 0,
    r = 0.0,
    dollars = 0.0,
    riskHint = null,
    feesUsdt = null,
    fundingUsdt = null,
    vsPaperR = null,
    skippedCount = skippedCount,
    avgStopPct = null,
    avgHoldMs = null,
    losingStreak = 0,
    deepestDrop = 0.0,
    curve = emptyList(),
    daily = emptyList(),
    shorts = Count(0, 0),
    longs = Count(0, 0),
    volatile = Count(0, 0),
    spike = Count(0, 0),
    watched = Count(0, 0),
    hasKindSplits = false,
    recent = emptyList(),
    liveCount = 0,
    demoCount = 0,
    paperCount = 0,
    liveSkippedCount = 0,
    mixedPresets = false,
    botPresetSummary = null,
    paperPresetSummary = null,
    sourceSubtitle = null,
    showOriginBadges = false,
)
