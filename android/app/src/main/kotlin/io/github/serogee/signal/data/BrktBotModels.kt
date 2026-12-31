package io.github.serogee.signal.data

import kotlin.math.floor

enum class BotMode(val key: String, val title: String) {
    DEMO("DEMO", "Demo Bot"),
    LIVE("LIVE", "Live Bot");

    val other get() = if (this == DEMO) LIVE else DEMO

    companion object {
        fun of(raw: String?) = entries.find { it.name.equals(raw, ignoreCase = true) } ?: DEMO
    }
}

enum class BotRiskMode(val key: String, val label: String) {
    FIXED("FIXED", "Fixed"),
    PCT("PCT", "% Balance");

    companion object {
        fun of(raw: String?) = entries.find { it.name.equals(raw, ignoreCase = true) } ?: PCT
    }
}

enum class BotTpOrderType(val key: String, val label: String, val caption: String) {
    LIMIT("LIMIT", "Limit", "Maker, reduce-only"),
    MARKET("MARKET", "Market", "Taker, close position");

    companion object {
        fun of(raw: String?) = entries.find { it.name.equals(raw, ignoreCase = true) } ?: LIMIT
    }
}

enum class BotExitReason {
    TAKE_PROFIT,
    STOP_LOSS,
    MANUAL_CLOSE,
    PARTIAL_TP_SL,
    EMERGENCY_CLOSE,
    LIQUIDATION,
    ADL,
    SETTLEMENT,
}

enum class BotHealthStatus(val label: String) {
    TOO_EARLY("Too early"),
    NORMAL("Normal"),
    WATCH("Watch"),
    FAILING("Failing"),
}

enum class BotAlertType {
    CRITICAL,
    ERROR,
    RECOVERED,
    FILLED,
    TAKE_PROFIT,
    STOP_LOSS,
    SKIPPED,
    WATCH,
    TEST,
}

enum class BotActionKind {
    CLOSE_POSITION,
    RESET_DEMO,
    UNLOCK,
}

data class BotNotificationSettings(
    val enabled: Boolean = true,
    val errors: Boolean = true,
    val filled: Boolean = true,
    val takeProfit: Boolean = true,
    val stopLoss: Boolean = true,
    val skipped: Boolean = true,
    val mutePaperWhileOn: Boolean = true,
    val silentDemo: Boolean = true,
) {
    fun toMap(): Map<String, Any> = mapOf(
        "enabled" to enabled,
        "errors" to errors,
        "filled" to filled,
        "takeProfit" to takeProfit,
        "stopLoss" to stopLoss,
        "skipped" to skipped,
        "mutePaperWhileOn" to mutePaperWhileOn,
        "silentDemo" to silentDemo,
    )
}

data class BotStrategyOverride(
    val atrMult: Double = 3.0,
    val rr: Double = 2.0,
    val minConfidence: BrktConfidenceTier = BrktConfidenceTier.MED,
    val confidenceSizing: Boolean = false,
    val tierMult: BrktTierMult = BrktTierMult(),
    val maxOpen: Int = 6,
    val maxPerSide: Int = 3,
    val volCoins: Int = 3,
    val spikeCoins: Int = 0,
) {
    val preset: BrktPreset get() = BrktPreset.of(atrMult, rr)
    val capMode: BrktCapMode get() = BrktCapMode.of(maxOpen, maxPerSide)

    fun toMap(): Map<String, Any> {
        val cap = capMode
        return mapOf(
            "atrMult" to atrMult,
            "rr" to rr,
            "minConfidence" to minConfidence.name,
            "confidenceSizing" to confidenceSizing,
            "tierMult" to mapOf("low" to tierMult.low, "med" to tierMult.med, "high" to tierMult.high),
            "maxOpen" to cap.maxOpen,
            "maxPerSide" to cap.maxPerSide,
            "volCoins" to volCoins,
            "spikeCoins" to spikeCoins,
        )
    }
}

data class BrktBotSettings(
    val enabled: Boolean = false,
    val mode: BotMode = BotMode.DEMO,
    val syncStrategy: Boolean = true,
    val riskMode: BotRiskMode = BotRiskMode.PCT,
    val riskPct: Double = 1.0,
    val fixedRiskUsdt: Double = 0.65,
    val leverage: Int = 4,
    val tpOrderType: BotTpOrderType = BotTpOrderType.LIMIT,
    val lockOnFailingHealth: Boolean = true,
    val demoStartingUsdt: Double = 100.0,
    val notifications: BotNotificationSettings = BotNotificationSettings(),
    val custom: BotStrategyOverride = BotStrategyOverride(),
) {
    fun effectiveCapMode(appBrkt: BrktSettings): BrktCapMode =
        if (syncStrategy) appBrkt.capMode else custom.capMode

    fun effectivePreset(appBrkt: BrktSettings): BrktPreset =
        if (syncStrategy) appBrkt.preset else custom.preset

    fun effectiveMinConfidence(appBrkt: BrktSettings): BrktConfidenceTier =
        if (syncStrategy) appBrkt.minConfidence else custom.minConfidence

    fun toMap(): Map<String, Any> = mapOf(
        "enabled" to enabled,
        "mode" to mode.name,
        "syncStrategy" to syncStrategy,
        "riskMode" to riskMode.name,
        "riskPct" to riskPct,
        "fixedRiskUsdt" to fixedRiskUsdt,
        "leverage" to leverage,
        "tpOrderType" to tpOrderType.name,
        "lockOnFailingHealth" to lockOnFailingHealth,
        "demoStartingUsdt" to demoStartingUsdt,
        "notifications" to notifications.toMap(),
        "custom" to custom.toMap(),
    )

    companion object {
        const val MIN_RISK_FLOOR_USDT = 0.65
        const val DEMO_MIN_USDT = 10.0
        const val DEMO_MAX_USDT = 100_000.0
        val RISK_PCT_CHOICES = listOf(0.5, 1.0, 1.5, 2.0)
        val LEVERAGE_CHOICES = listOf(1, 2, 3, 4, 5)
    }
}

enum class BotLeverageSeverity { OK, CAUTION_5X, TIGHT, INCOMPATIBLE }

data class BotRiskPreview(
    val effectiveRiskUsdt: Double,
    val floored: Boolean,
    val effectiveRiskShare: Double,
    val runwayR: Int,
    val peakMarginPct: Double,
    val approxLiqPct: Double,
    val severity: BotLeverageSeverity,
)

/** Mirrors server/src/bot/sizing.ts exactly so UI previews and server risk math stay 100% consistent. */
fun computeBotRiskPreview(
    settings: BrktBotSettings,
    walletUsdt: Double,
    capMode: BrktCapMode,
    serverMaxRiskUsd: Double = 10.0,
): BotRiskPreview {
    val balance = walletUsdt.coerceAtLeast(0.0)
    val rawRisk = if (settings.riskMode == BotRiskMode.FIXED) {
        settings.fixedRiskUsdt
    } else {
        balance * (settings.riskPct / 100.0)
    }
    val floored = rawRisk < BrktBotSettings.MIN_RISK_FLOOR_USDT
    val afterFloor = maxOf(rawRisk, BrktBotSettings.MIN_RISK_FLOOR_USDT)
    val effective = if (serverMaxRiskUsd > 0.0) minOf(afterFloor, serverMaxRiskUsd) else afterFloor
    val share = if (balance > 1e-9) effective / balance else 1.0
    val runway = if (effective > 1e-9) floor(balance / effective).toInt() else 0
    val peakNotionalR = when (capMode) {
        BrktCapMode.CAP_3 -> 75.0
        BrktCapMode.CAP_5 -> 125.0
        BrktCapMode.SIDE_3 -> 150.0
        BrktCapMode.OFF -> 160.0
    }
    val lev = settings.leverage.coerceIn(1, 5)
    val peakMarginPct = ((peakNotionalR * share) / lev) * 100.0
    val approxLiqPct = (100.0 / lev - 0.8).coerceAtLeast(0.0)
    val severity = when {
        peakMarginPct > 90.0 -> BotLeverageSeverity.INCOMPATIBLE
        lev == 5 -> BotLeverageSeverity.CAUTION_5X
        peakMarginPct > 70.0 -> BotLeverageSeverity.TIGHT
        else -> BotLeverageSeverity.OK
    }
    return BotRiskPreview(
        effectiveRiskUsdt = effective,
        floored = floored,
        effectiveRiskShare = share,
        runwayR = runway,
        peakMarginPct = peakMarginPct,
        approxLiqPct = approxLiqPct,
        severity = severity,
    )
}

data class BotAccountSummary(
    val walletUsdt: Double = 100.0,
    val freeMarginUsdt: Double = 100.0,
    val lockedMarginUsdt: Double = 0.0,
    val unrealizedPnlUsdt: Double = 0.0,
    val startingUsdt: Double = 100.0,
    val current1RUsdt: Double = 1.0,
    val floored: Boolean = false,
    val effectiveRiskShare: Double = 0.01,
    val runwayR: Int = 100,
    val peakMarginPct: Double = 37.5,
    val openCount: Int = 0,
    val openLongCount: Int = 0,
    val openShortCount: Int = 0,
    val demoEpoch: Int? = null,
)

data class BotOpenPosition(
    val tradeId: String,
    val mode: BotMode,
    val symbol: String,
    val side: Side,
    val openedAt: Long,
    val barOpenTime: Long,
    val qty: Double,
    val entrySignal: Double,
    val fillPrice: Double,
    val markPrice: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val slPct: Double,
    val tpPct: Double,
    val leverage: Int,
    val plannedRiskUsdt: Double,
    val actualRiskUsdt: Double,
    val marginUsdt: Double,
    val unrealizedPnlUsdt: Double,
    val unrealizedR: Double,
    val slArmed: Boolean,
    val tpArmed: Boolean,
    val tpOrderType: BotTpOrderType,
    val decimals: Int,
    val confidenceScore: Int? = null,
    val confidenceTier: BrktConfidenceTier? = null,
)

data class BotEvent(
    val id: String,
    val time: Long,
    val mode: BotMode,
    val type: BotAlertType,
    val symbol: String?,
    val side: Side?,
    val title: String,
    val detail: String,
)

data class BotStatus(
    val updatedAt: Long = 0L,
    val mode: BotMode = BotMode.DEMO,
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val lockReason: String? = null,
    val lockAt: Long? = null,
    val hasLiveKeys: Boolean = false,
    val startupRecovered: Boolean = true,
    val serverMaxRiskUsd: Double = 10.0,
    val healthStatus: BotHealthStatus = BotHealthStatus.TOO_EARLY,
    val strategySummary: String = "3x / 2R, Med+ flat, 3+0, 3L+3S",
    val syncStrategy: Boolean = true,
    val demo: BotAccountSummary = BotAccountSummary(),
    val live: BotAccountSummary = BotAccountSummary(walletUsdt = 0.0, freeMarginUsdt = 0.0, startingUsdt = 0.0, runwayR = 0),
    val openPositions: List<BotOpenPosition> = emptyList(),
    val recentEvents: List<BotEvent> = emptyList(),
) {
    val activeAccount: BotAccountSummary get() = if (mode == BotMode.LIVE) live else demo
}

fun BotStatus?.isLockedFor(mode: BotMode): Boolean = this != null && this.mode == mode && locked

fun BotStatus?.lockReasonFor(mode: BotMode): String? = if (isLockedFor(mode)) this?.lockReason else null

fun BotStatus?.lockAtFor(mode: BotMode): Long? = if (isLockedFor(mode)) this?.lockAt else null

fun BotStatus?.healthStatusFor(mode: BotMode): BotHealthStatus? =
    if (this != null && this.mode == mode) healthStatus else null

fun isLiveBotRecovering(
    mode: BotMode,
    enabled: Boolean,
    locked: Boolean,
    status: BotStatus?,
): Boolean = mode == BotMode.LIVE && enabled && !locked && status != null && status.hasLiveKeys && !status.startupRecovered

data class BotClosedTrade(
    val tradeId: String,
    val mode: BotMode,
    val symbol: String,
    val side: Side,
    val won: Boolean,
    val exitWon: Boolean,
    val r: Double,
    val priceR: Double,
    val fundingR: Double,
    val slPct: Double,
    val tpPct: Double,
    val openedAt: Long,
    val time: Long,
    val barOpenTime: Long,
    val entry: Double,
    val fillPrice: Double,
    val exitPrice: Double,
    val slippagePct: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val qty: Double,
    val leverage: Int,
    val plannedRiskUsdt: Double,
    val actualRiskUsdt: Double,
    val feeUsdt: Double,
    val fundingUsdt: Double,
    val netUsdt: Double,
    val tpOrderType: BotTpOrderType,
    val exitReason: BotExitReason,
    val orderId: String?,
    val decimals: Int,
    val confidenceScore: Int? = null,
    val confidenceTier: BrktConfidenceTier? = null,
    val checks: BrktConfidenceChecks? = null,
    val oiChange12h: Double? = null,
    val takerBuyRatio: Double? = null,
)

data class BotSkippedEntry(
    val symbol: String,
    val side: Side,
    val barOpenTime: Long,
    val time: Long,
    val reason: String,
)

data class BotResultsPeriod(
    val from: Long = 0L,
    val won: Int = 0,
    val trades: Int = 0,
    val r: Double = 0.0,
    val usdt: Double = 0.0,
    val feesUsdt: Double = 0.0,
    val fundingUsdt: Double = 0.0,
    val vsPaperR: Double? = null,
    val skippedCount: Int = 0,
    val avgStopPct: Double? = null,
    val avgHoldMs: Long? = null,
    val losingStreak: Int = 0,
    val deepestDrop: Double = 0.0,
    val curve: List<Float> = emptyList(),
    val daily: List<BrktDailyStat> = emptyList(),
    val byTier: BrktTierBreakdown = BrktTierBreakdown(),
    val recent: List<BotClosedTrade> = emptyList(),
    val skips: List<BotSkippedEntry> = emptyList(),
    val curvePoints: List<CurvePoint> = emptyList(),
)

data class BotResults(
    val mode: BotMode = BotMode.DEMO,
    val updatedAt: Long = 0L,
    val atrMult: Double = 3.0,
    val rr: Double = 2.0,
    val breakEven: Double = 0.34,
    val day: BotResultsPeriod = BotResultsPeriod(),
    val week: BotResultsPeriod = BotResultsPeriod(),
    val month: BotResultsPeriod = BotResultsPeriod(),
    val all: BotResultsPeriod = BotResultsPeriod(),
)

data class BotAlert(
    val id: String,
    val number: Long,
    val mode: BotMode,
    val type: BotAlertType,
    val time: Long,
    val keepUntil: Long,
    val symbol: String?,
    val side: Side?,
    val title: String,
    val body: String,
    val silent: Boolean,
    val tradeId: String? = null,
    val r: Double? = null,
    val netUsdt: Double? = null,
)
