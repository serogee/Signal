package io.github.serogee.signal.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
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

enum class BrktTradeModifier(val badge: String, val activated: Boolean) {
    MANUAL_ACTIVE("Manual", activated = true),
    MANUAL_PAPER("Manual", activated = false),
    SKIPPED_PAPER("Skipped", activated = false),
}

enum class BotOverrideKind { MANUAL_CLOSE, SKIPPED }

data class BotOverrideNote(
    val botMode: BotMode,
    val kind: BotOverrideKind,
    val detail: String,
)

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
    val exitPrice: Double? = null,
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
    exitPrice = exitPrice,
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
    val modifier: BrktTradeModifier? = null,
    val overrideNote: BotOverrideNote? = null,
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
    val curvePoints: List<CurvePoint> = emptyList(),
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
    val dailyUsesServerUtc: Boolean = false,
)

private fun dayInZone(ms: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

/**
 * Zips exact per-trade [won] and optional [usdt] from newest-first [recentOldestFirst] onto the tail
 * of [base] curve points (exact for <= 200 trades and newest 200 when > 200).
 */
private fun zipRecentOntoCurve(
    base: List<CurvePoint>,
    recentOldestFirst: List<Triple<Long, Boolean, Double?>>,
): List<CurvePoint> {
    if (base.isEmpty() || recentOldestFirst.isEmpty()) return base
    val offset = base.size - recentOldestFirst.size
    if (offset < 0) return base
    val out = ArrayList<CurvePoint>(base.size)
    for (i in base.indices) {
        val pt = base[i]
        val rIdx = i - offset
        if (rIdx >= 0) {
            val (rTime, rWon, rUsdt) = recentOldestFirst[rIdx]
            if (abs(pt.time - rTime) <= 1_000L) {
                out += pt.copy(won = rWon, usdt = rUsdt)
                continue
            }
        }
        out += pt
    }
    return out
}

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

private fun skipDedupeKey(symbol: String, side: Side, barOpenTime: Long): String {
    val entryAnchor = barOpenTime + HOUR_MS
    return "$symbol:${side.name}:${(entryAnchor + 1_000L) / HOUR_MS}"
}

private fun formatSignedValue(value: Double, decimals: Int = 2): String {
    val rounded = String.format(Locale.US, "%.${decimals}f", abs(value))
    return when {
        value < -1e-9 -> "\u2212$rounded"
        value > 1e-9 -> "+$rounded"
        else -> rounded
    }
}

private fun formatHoldBrief(ms: Long): String {
    val minutes = ms / 60_000L
    if (minutes < 1L) return "<1m"
    if (minutes < 60L) return "${minutes}m"
    val hours = minutes / 60L
    if (hours < 24L) {
        val remMins = minutes % 60L
        return if (remMins == 0L) "${hours}h" else "${hours}h ${remMins}m"
    }
    val days = hours / 24L
    val remHours = hours % 24L
    return if (remHours == 0L) "${days}d" else "${days}d ${remHours}h"
}

private fun manualOverrideNote(tr: BotClosedTrade): BotOverrideNote {
    val hold = formatHoldBrief((tr.time - tr.openedAt).coerceAtLeast(0L))
    val detail = "Closed manually at ${formatSignedValue(tr.r, 2)}R (${formatSignedValue(tr.netUsdt, 2)} USDT) after $hold"
    return BotOverrideNote(botMode = tr.mode, kind = BotOverrideKind.MANUAL_CLOSE, detail = detail)
}

private fun skippedOverrideNote(mode: BotMode, skip: BotSkippedEntry): BotOverrideNote =
    BotOverrideNote(botMode = mode, kind = BotOverrideKind.SKIPPED, detail = skip.reason)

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
    modifier = if (exitReason == BotExitReason.MANUAL_CLOSE) BrktTradeModifier.MANUAL_ACTIVE else null,
    overrideNote = null,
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

/**
 * Derives daily buckets from [recentTimesAndR] in [zone] whenever [recentTimesAndR] covers all trades in the period
 * (<= 200 trades) so chart taps align with row timestamps. Falls back to server UTC [daily] when [totalTrades]
 * exceeds the recent window.
 */
private fun bucketsFromPeriod(
    daily: List<BrktDailyStat>,
    totalTrades: Int,
    recentTimesAndR: List<Triple<Long, Double, Boolean>>,
    zone: ZoneId,
): Pair<List<BrktDayBucket>, Boolean> {
    if (recentTimesAndR.isNotEmpty() && recentTimesAndR.size == totalTrades) {
        val buckets = recentTimesAndR
            .groupBy { dayInZone(it.first, zone) }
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
        return buckets to false
    }
    if (daily.isNotEmpty()) return brktLiveDayBuckets(daily) to true
    if (recentTimesAndR.isEmpty()) return emptyList<BrktDayBucket>() to false
    val buckets = recentTimesAndR
        .groupBy { dayInZone(it.first, zone) }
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
    return buckets to false
}

/**
 * Pure 4-way source resolver for Brkt3 Results:
 * - ALL: prioritizes non-manual Live > non-manual Demo > closed Paper for manual closes (with
 *   temporary Live > Demo manual fallback while Paper is open) > unclaimed Paper (annotated for skips).
 *   Preserves full server-side Paper aggregates when no Bot trades exist in the span and always shows
 *   origin badges for span-to-span consistency.
 * - PAPER: pure Paper Brkt3 results (closed trades and exact server Paper aggregates unchanged),
 *   annotated with Paper origin plus Manual/Skipped modifier pills and override notes when applicable.
 * - DEMO: pure Demo Bot results (origin pill + active blue Manual pill on manual closes).
 * - LIVE: pure Live Bot results (origin pill + active blue Manual pill on manual closes).
 */
fun blendBrktResults(
    source: BrktResultsSource,
    paper: BrktPeriod?,
    demo: BotResultsPeriod?,
    live: BotResultsPeriod?,
    appBrkt: BrktSettings,
    botSettings: BrktBotSettings?,
    liveAll: BotResultsPeriod? = live,
    demoAll: BotResultsPeriod? = demo,
    timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
): BlendedResultsView {
    val zone = timeDisplay.zoneId()
    val paperRisk = paper?.risk ?: appBrkt.risk
    val mixed = isMixedPresets(appBrkt, botSettings)
    val botPresetTag = botSettings?.let { compactPresetTag(it.custom.atrMult, it.custom.rr) }
    val paperPresetTag = compactPresetTag(appBrkt.atrMult, appBrkt.rr)

    // Cross-span lookups (Live > Demo) strictly for tagging Paper rows in ALL and PAPER across midnight boundaries.
    val annotatePaper = source == BrktResultsSource.ALL || source == BrktResultsSource.PAPER
    val liveNormalKeys = HashSet<String>()
    val manualLookup = HashMap<String, BotClosedTrade>()
    if (annotatePaper) {
        for (tr in live?.recent.orEmpty() + liveAll?.recent.orEmpty()) {
            val k = botDedupeKey(tr.symbol, tr.side, tr.barOpenTime, tr.openedAt)
            if (tr.exitReason == BotExitReason.MANUAL_CLOSE) {
                manualLookup.putIfAbsent(k, tr)
            } else {
                liveNormalKeys.add(k)
            }
        }
        for (tr in demo?.recent.orEmpty() + demoAll?.recent.orEmpty()) {
            if (tr.exitReason == BotExitReason.MANUAL_CLOSE) {
                val k = botDedupeKey(tr.symbol, tr.side, tr.barOpenTime, tr.openedAt)
                if (k !in liveNormalKeys) {
                    manualLookup.putIfAbsent(k, tr)
                }
            }
        }
    }

    val skipLookup = HashMap<String, Pair<BotMode, BotSkippedEntry>>()
    if (annotatePaper) {
        for (sk in live?.skips.orEmpty() + liveAll?.skips.orEmpty()) {
            val k = skipDedupeKey(sk.symbol, sk.side, sk.barOpenTime)
            if (k !in liveNormalKeys) {
                skipLookup.putIfAbsent(k, BotMode.LIVE to sk)
            }
        }
        for (sk in demo?.skips.orEmpty() + demoAll?.skips.orEmpty()) {
            val k = skipDedupeKey(sk.symbol, sk.side, sk.barOpenTime)
            if (k !in liveNormalKeys) {
                skipLookup.putIfAbsent(k, BotMode.DEMO to sk)
            }
        }
    }

    fun annotatePaperRow(base: BlendedTrade): BlendedTrade {
        val k = paperDedupeKey(base.symbol, base.side, base.openedAt, base.time)
        val manual = manualLookup[k]
        val skipped = skipLookup[k]
        return when {
            manual != null -> base.copy(
                modifier = BrktTradeModifier.MANUAL_PAPER,
                overrideNote = manualOverrideNote(manual),
                botExecution = null,
            )
            skipped != null -> base.copy(
                modifier = BrktTradeModifier.SKIPPED_PAPER,
                overrideNote = skippedOverrideNote(skipped.first, skipped.second),
                botExecution = null,
            )
            else -> base
        }
    }

    fun paperOnlyView(): BlendedResultsView {
        val isAll = source == BrktResultsSource.ALL
        val liveSkips = if (isAll) live?.skippedCount ?: 0 else 0
        val demoSkips = if (isAll) demo?.skippedCount ?: 0 else 0
        val p = paper
        if (p == null) {
            return emptyBlendedView(source, skippedCount = liveSkips + demoSkips).copy(
                liveSkippedCount = liveSkips,
            )
        }
        val rows = p.recent.mapIndexed { idx, tr ->
            annotatePaperRow(tr.toBlended(idx, paperRisk))
        }
        val (daily, usesServerUtc) = bucketsFromPeriod(
            p.daily,
            p.trades,
            p.recent.map { Triple(it.time, it.r, it.won) },
            zone,
        )
        val anyTagged = isAll && rows.any { it.modifier != null }
        val showSubtitle = isAll && (anyTagged || liveSkips > 0 || demoSkips > 0)
        val subtitle = if (showSubtitle) {
            buildList {
                if (liveSkips > 0) add("$liveSkips Live skip")
                if (demoSkips > 0) add("$demoSkips Demo skip")
                if (p.trades > 0) add("${p.trades} Paper")
            }.joinToString(", ")
        } else {
            null
        }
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
            skippedCount = liveSkips + demoSkips,
            avgStopPct = p.avgStopPct,
            avgHoldMs = p.avgHoldMs,
            losingStreak = p.losingStreak,
            deepestDrop = p.deepestDrop,
            curve = p.curve,
            curvePoints = zipRecentOntoCurve(
                p.curvePoints,
                p.recent.asReversed().map { Triple(it.time, it.won, null) },
            ),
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
            liveSkippedCount = liveSkips,
            mixedPresets = false,
            botPresetSummary = null,
            paperPresetSummary = null,
            sourceSubtitle = subtitle,
            showOriginBadges = true,
            dailyUsesServerUtc = usesServerUtc,
        )
    }

    fun botOnlyView(period: BotResultsPeriod?, origin: BrktTradeOrigin): BlendedResultsView {
        if (period == null || period.trades == 0) {
            val skips = period?.skippedCount ?: 0
            return emptyBlendedView(source, skippedCount = skips).copy(
                liveSkippedCount = if (origin == BrktTradeOrigin.LIVE) skips else 0,
            )
        }
        val rows = period.recent.map { it.toBlended(origin) }
        val (daily, usesServerUtc) = bucketsFromPeriod(
            period.daily,
            period.trades,
            period.recent.map { Triple(it.time, it.r, it.won) },
            zone,
        )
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
            curvePoints = zipRecentOntoCurve(
                period.curvePoints,
                period.recent.asReversed().map { Triple(it.time, it.won, it.netUsdt) },
            ),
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
            showOriginBadges = true,
            dailyUsesServerUtc = usesServerUtc,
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
            val demoSkips = demo?.skippedCount ?: 0
            // When neither Live nor Demo has trades in this span, preserve exact server-side Paper aggregates.
            if (liveTrades.isEmpty() && demoTrades.isEmpty()) {
                return paperOnlyView()
            }
            val paperRows = paper?.recent.orEmpty()
            val paperByKey = LinkedHashMap<String, Pair<Int, BrktClosedTrade>>(paperRows.size)
            for ((idx, tr) in paperRows.withIndex()) {
                paperByKey.putIfAbsent(paperDedupeKey(tr.symbol, tr.side, tr.openedAt, tr.time), idx to tr)
            }

            val claimed = HashSet<String>()
            val merged = ArrayList<BlendedTrade>()

            var liveCount = 0
            // 1. Non-manual Live Bot trades
            for (tr in liveTrades) {
                if (tr.exitReason == BotExitReason.MANUAL_CLOSE) continue
                val k = botDedupeKey(tr.symbol, tr.side, tr.barOpenTime, tr.openedAt)
                if (claimed.add(k)) {
                    merged += tr.toBlended(BrktTradeOrigin.LIVE)
                    liveCount++
                }
            }

            var demoCount = 0
            // 2. Non-manual Demo Bot trades
            for (tr in demoTrades) {
                if (tr.exitReason == BotExitReason.MANUAL_CLOSE) continue
                val k = botDedupeKey(tr.symbol, tr.side, tr.barOpenTime, tr.openedAt)
                if (claimed.add(k)) {
                    merged += tr.toBlended(BrktTradeOrigin.DEMO)
                    demoCount++
                }
            }

            var paperCount = 0
            // 3. Manual Bot closes (Live before Demo): closed Paper wins; otherwise Option 2 temporary Bot fallback
            val manualBots = liveTrades.filter { it.exitReason == BotExitReason.MANUAL_CLOSE }
                .map { BrktTradeOrigin.LIVE to it } +
                demoTrades.filter { it.exitReason == BotExitReason.MANUAL_CLOSE }
                    .map { BrktTradeOrigin.DEMO to it }
            for ((origin, tr) in manualBots) {
                val k = botDedupeKey(tr.symbol, tr.side, tr.barOpenTime, tr.openedAt)
                if (origin == BrktTradeOrigin.DEMO && k in liveNormalKeys) {
                    claimed.add(k)
                    continue
                }
                if (!claimed.add(k)) continue
                val closedPaper = paperByKey[k]
                if (closedPaper != null) {
                    merged += closedPaper.second.toBlended(closedPaper.first, paperRisk).copy(
                        modifier = BrktTradeModifier.MANUAL_PAPER,
                        overrideNote = manualOverrideNote(tr),
                        botExecution = null,
                    )
                    paperCount++
                } else {
                    merged += tr.toBlended(origin)
                    if (origin == BrktTradeOrigin.LIVE) liveCount++ else demoCount++
                }
            }

            // 4. Unclaimed closed Paper trades (annotated across spans for manual closes and skips)
            for ((idx, tr) in paperRows.withIndex()) {
                val k = paperDedupeKey(tr.symbol, tr.side, tr.openedAt, tr.time)
                if (claimed.add(k)) {
                    merged += annotatePaperRow(tr.toBlended(idx, paperRisk))
                    paperCount++
                }
            }

            if (merged.isEmpty()) {
                return emptyBlendedView(source).copy(
                    skippedCount = liveSkips + demoSkips,
                    liveSkippedCount = liveSkips,
                )
            }

            val oldestFirst = merged.sortedBy { it.time }
            val newestFirst = oldestFirst.asReversed()
            var cumR = 0.0
            var peakR = 0.0
            var maxDd = 0.0
            var curStreak = 0
            var maxStreak = 0
            val curve = ArrayList<Float>(oldestFirst.size)
            val curvePoints = ArrayList<CurvePoint>(oldestFirst.size)
            for (tr in oldestFirst) {
                cumR += tr.r
                curve += cumR.toFloat()
                curvePoints += CurvePoint(
                    time = tr.time,
                    r = cumR,
                    won = tr.won,
                    usdt = if (tr.origin == BrktTradeOrigin.PAPER) null else tr.netUsdt,
                )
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
                .groupBy { dayInZone(it.time, zone) }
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
            val fromCandidates = listOfNotNull(
                paper?.takeIf { it.trades > 0 }?.from,
                demo?.takeIf { it.trades > 0 }?.from,
                live?.takeIf { it.trades > 0 }?.from,
            ).filter { it > 0L }
            val anyCapped = (paper != null && paper.trades > paper.recent.size) ||
                (demo != null && demo.trades > demo.recent.size) ||
                (live != null && live.trades > live.recent.size)
            val from = fromCandidates.minOrNull() ?: oldestFirst.first().time

            val parts = buildList {
                if (liveCount > 0) {
                    add(if (liveSkips > 0) "$liveCount Live ($liveSkips skip)" else "$liveCount Live")
                } else if (liveSkips > 0) {
                    add("$liveSkips Live skip")
                }
                if (demoCount > 0) {
                    add(if (demoSkips > 0) "$demoCount Demo ($demoSkips skip)" else "$demoCount Demo")
                } else if (demoSkips > 0) {
                    add("$demoSkips Demo skip")
                }
                if (paperCount > 0) add("$paperCount Paper")
            }

            val shorts = Count(oldestFirst.count { it.side == Side.SHORT && it.won }, oldestFirst.count { it.side == Side.SHORT })
            val longs = Count(oldestFirst.count { it.side == Side.LONG && it.won }, oldestFirst.count { it.side == Side.LONG })

            BlendedResultsView(
                source = source,
                from = if (anyCapped) max(from, oldestFirst.first().time) else min(from, oldestFirst.first().time),
                won = won,
                trades = oldestFirst.size,
                r = cumR,
                dollars = totalDollars,
                riskHint = null,
                feesUsdt = feesUsdt,
                fundingUsdt = fundingUsdt,
                vsPaperR = live?.vsPaperR ?: demo?.vsPaperR,
                skippedCount = liveSkips + demoSkips,
                avgStopPct = avgStopPct,
                avgHoldMs = avgHoldMs,
                losingStreak = maxStreak,
                deepestDrop = maxDd,
                curve = curve,
                curvePoints = curvePoints,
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
    curvePoints = emptyList(),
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
