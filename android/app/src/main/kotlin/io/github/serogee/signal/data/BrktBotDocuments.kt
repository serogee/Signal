package io.github.serogee.signal.data

fun brktBotSettingsOf(raw: Map<String, Any>?): BrktBotSettings {
    val d = BrktBotSettings()
    if (raw == null) return d
    val f = Fields(raw)
    val notif = f.mapOrNull("notifications")
    val custom = f.mapOrNull("custom")
    val mult = custom?.mapOrNull("tierMult")
    val rawMaxOpen = custom?.doubleOrNull("maxOpen")?.toInt() ?: d.custom.maxOpen
    val rawMaxPerSide = custom?.doubleOrNull("maxPerSide")?.toInt() ?: d.custom.maxPerSide
    val cap = BrktCapMode.of(rawMaxOpen, rawMaxPerSide)
    return BrktBotSettings(
        enabled = f.booleanOrNull("enabled") ?: d.enabled,
        mode = BotMode.of(f.stringOrNull("mode")),
        syncStrategy = f.booleanOrNull("syncStrategy") ?: d.syncStrategy,
        riskMode = BotRiskMode.of(f.stringOrNull("riskMode")),
        riskPct = f.doubleOrNull("riskPct")?.takeIf { it in BrktBotSettings.RISK_PCT_CHOICES } ?: d.riskPct,
        fixedRiskUsdt = (f.doubleOrNull("fixedRiskUsdt") ?: d.fixedRiskUsdt)
            .coerceIn(BrktBotSettings.MIN_RISK_FLOOR_USDT, 100_000.0),
        leverage = (f.doubleOrNull("leverage")?.toInt() ?: d.leverage)
            .takeIf { it in BrktBotSettings.LEVERAGE_CHOICES } ?: d.leverage,
        tpOrderType = BotTpOrderType.of(f.stringOrNull("tpOrderType")),
        lockOnFailingHealth = f.booleanOrNull("lockOnFailingHealth") ?: d.lockOnFailingHealth,
        demoStartingUsdt = (f.doubleOrNull("demoStartingUsdt") ?: d.demoStartingUsdt)
            .coerceIn(BrktBotSettings.DEMO_MIN_USDT, BrktBotSettings.DEMO_MAX_USDT),
        notifications = BotNotificationSettings(
            enabled = notif?.booleanOrNull("enabled") ?: d.notifications.enabled,
            errors = notif?.booleanOrNull("errors") ?: d.notifications.errors,
            filled = notif?.booleanOrNull("filled") ?: d.notifications.filled,
            takeProfit = notif?.booleanOrNull("takeProfit") ?: d.notifications.takeProfit,
            stopLoss = notif?.booleanOrNull("stopLoss") ?: d.notifications.stopLoss,
            skipped = notif?.booleanOrNull("skipped") ?: d.notifications.skipped,
            mutePaperWhileOn = notif?.booleanOrNull("mutePaperWhileOn") ?: d.notifications.mutePaperWhileOn,
            silentDemo = notif?.booleanOrNull("silentDemo") ?: d.notifications.silentDemo,
        ),
        custom = BotStrategyOverride(
            atrMult = custom?.doubleOrNull("atrMult") ?: d.custom.atrMult,
            rr = custom?.doubleOrNull("rr") ?: d.custom.rr,
            minConfidence = custom?.enumOrNull<BrktConfidenceTier>("minConfidence") ?: d.custom.minConfidence,
            confidenceSizing = custom?.booleanOrNull("confidenceSizing") ?: d.custom.confidenceSizing,
            tierMult = BrktTierMult(
                low = (mult?.doubleOrNull("low") ?: d.custom.tierMult.low).coerceIn(0.25, 3.0),
                med = (mult?.doubleOrNull("med") ?: d.custom.tierMult.med).coerceIn(0.25, 3.0),
                high = (mult?.doubleOrNull("high") ?: d.custom.tierMult.high).coerceIn(0.25, 3.0),
            ),
            maxOpen = cap.maxOpen,
            maxPerSide = cap.maxPerSide,
            volCoins = (custom?.doubleOrNull("volCoins")?.toInt() ?: d.custom.volCoins).coerceIn(1, 3),
            spikeCoins = (custom?.doubleOrNull("spikeCoins")?.toInt() ?: d.custom.spikeCoins).coerceIn(0, 2),
        ),
    )
}

fun Fields.toBotStatus() = BotStatus(
    updatedAt = long("updatedAt"),
    mode = BotMode.of(stringOrNull("mode")),
    enabled = boolean("enabled"),
    locked = boolean("locked"),
    lockReason = stringOrNull("lockReason"),
    lockAt = longOrNull("lockAt"),
    hasLiveKeys = boolean("hasLiveKeys"),
    startupRecovered = booleanOrNull("startupRecovered") ?: true,
    serverMaxRiskUsd = doubleOrNull("serverMaxRiskUsd") ?: 10.0,
    healthStatus = runCatching { enum<BotHealthStatus>("healthStatus") }.getOrDefault(BotHealthStatus.TOO_EARLY),
    strategySummary = stringOrNull("strategySummary") ?: "3x / 2R, Med+ flat, 3+0, 3L+3S",
    syncStrategy = booleanOrNull("syncStrategy") ?: true,
    demo = map("demo").toBotAccountSummary(),
    live = map("live").toBotAccountSummary(),
    openPositions = runCatching { maps("openPositions") }.getOrDefault(emptyList()).map { it.toBotOpenPosition() },
    recentEvents = runCatching { maps("recentEvents") }.getOrDefault(emptyList()).map { it.toBotEvent() },
)

private fun Fields.toBotAccountSummary() = BotAccountSummary(
    walletUsdt = double("walletUsdt"),
    freeMarginUsdt = double("freeMarginUsdt"),
    lockedMarginUsdt = double("lockedMarginUsdt"),
    unrealizedPnlUsdt = double("unrealizedPnlUsdt"),
    startingUsdt = double("startingUsdt"),
    current1RUsdt = double("current1RUsdt"),
    floored = boolean("floored"),
    effectiveRiskShare = double("effectiveRiskShare"),
    runwayR = int("runwayR"),
    peakMarginPct = double("peakMarginPct"),
    openCount = int("openCount"),
    openLongCount = int("openLongCount"),
    openShortCount = int("openShortCount"),
    demoEpoch = doubleOrNull("demoEpoch")?.toInt(),
)

private fun Fields.toBotOpenPosition() = BotOpenPosition(
    tradeId = string("tradeId"),
    mode = BotMode.of(string("mode")),
    symbol = string("symbol"),
    side = enum("side"),
    openedAt = long("openedAt"),
    barOpenTime = long("barOpenTime"),
    qty = double("qty"),
    entrySignal = double("entrySignal"),
    fillPrice = double("fillPrice"),
    markPrice = double("markPrice"),
    stopLoss = double("stopLoss"),
    takeProfit = double("takeProfit"),
    slPct = double("slPct"),
    tpPct = double("tpPct"),
    leverage = int("leverage"),
    plannedRiskUsdt = double("plannedRiskUsdt"),
    actualRiskUsdt = double("actualRiskUsdt"),
    marginUsdt = double("marginUsdt"),
    unrealizedPnlUsdt = double("unrealizedPnlUsdt"),
    unrealizedR = double("unrealizedR"),
    slArmed = boolean("slArmed"),
    tpArmed = boolean("tpArmed"),
    tpOrderType = BotTpOrderType.of(string("tpOrderType")),
    decimals = int("decimals"),
    confidenceScore = doubleOrNull("confidenceScore")?.toInt(),
    confidenceTier = enumOrNull<BrktConfidenceTier>("confidenceTier"),
)

private fun Fields.toBotEvent() = BotEvent(
    id = string("id"),
    time = long("time"),
    mode = BotMode.of(string("mode")),
    type = runCatching { enum<BotAlertType>("type") }.getOrDefault(BotAlertType.WATCH),
    symbol = stringOrNull("symbol"),
    side = enumOrNull<Side>("side"),
    title = string("title"),
    detail = string("detail"),
)

fun Fields.toBotResults(): BotResults {
    val month = map("month").toBotResultsPeriod()
    return BotResults(
        mode = BotMode.of(string("mode")),
        updatedAt = long("updatedAt"),
        atrMult = double("atrMult"),
        rr = double("rr"),
        breakEven = double("breakEven"),
        day = map("day").toBotResultsPeriod(),
        week = map("week").toBotResultsPeriod(),
        month = month,
        all = mapOrNull("all")?.toBotResultsPeriod() ?: month,
    )
}

private fun Fields.toBotResultsPeriod(): BotResultsPeriod {
    val curvePoints = runCatching { maps("curve") }.getOrDefault(emptyList()).map {
        CurvePoint(time = it.long("time"), r = it.double("r"))
    }
    return BotResultsPeriod(
        from = long("from"),
        won = int("won"),
        trades = int("trades"),
        r = double("r"),
        usdt = double("usdt"),
        feesUsdt = double("feesUsdt"),
        fundingUsdt = double("fundingUsdt"),
        vsPaperR = doubleOrNull("vsPaperR"),
        skippedCount = int("skippedCount"),
        avgStopPct = doubleOrNull("avgStopPct"),
        avgHoldMs = doubleOrNull("avgHoldMs")?.toLong(),
        losingStreak = int("losingStreak"),
        deepestDrop = double("deepestDrop"),
        curve = curvePoints.map { it.r.toFloat() },
        daily = runCatching { maps("daily") }.getOrDefault(emptyList()).map {
            BrktDailyStat(
                day = it.string("day"),
                r = it.double("r"),
                won = it.int("won"),
                lost = it.int("lost"),
            )
        },
        byTier = mapOrNull("byTier")?.toBotTierBreakdown() ?: BrktTierBreakdown(),
        recent = runCatching { maps("recent") }.getOrDefault(emptyList()).map { it.toBotClosedTrade() },
        skips = runCatching { maps("skips") }.getOrDefault(emptyList()).mapNotNull { entry ->
            runCatching {
                BotSkippedEntry(
                    symbol = entry.string("symbol"),
                    side = entry.enum("side"),
                    barOpenTime = entry.long("barOpenTime"),
                    time = entry.long("time"),
                    reason = entry.string("reason"),
                )
            }.getOrNull()
        },
        curvePoints = curvePoints,
    )
}

private fun Fields.toBotTierBreakdown() = BrktTierBreakdown(
    high = mapOrNull("high")?.toBotTierStat() ?: BrktTierStat(),
    med = mapOrNull("med")?.toBotTierStat() ?: BrktTierStat(),
    low = mapOrNull("low")?.toBotTierStat() ?: BrktTierStat(),
)

private fun Fields.toBotTierStat() = BrktTierStat(
    won = int("won"),
    trades = int("trades"),
    r = doubleOrNull("r") ?: 0.0,
    rPerTrade = doubleOrNull("rPerTrade") ?: 0.0,
)

private fun Fields.toBotClosedTrade() = BotClosedTrade(
    tradeId = string("tradeId"),
    mode = BotMode.of(string("mode")),
    symbol = string("symbol"),
    side = enum("side"),
    won = boolean("won"),
    exitWon = booleanOrNull("exitWon") ?: boolean("won"),
    r = double("r"),
    priceR = double("priceR"),
    fundingR = double("fundingR"),
    slPct = double("slPct"),
    tpPct = double("tpPct"),
    openedAt = long("openedAt"),
    time = long("time"),
    barOpenTime = long("barOpenTime"),
    entry = double("entry"),
    fillPrice = double("fillPrice"),
    exitPrice = double("exitPrice"),
    slippagePct = double("slippagePct"),
    stopLoss = double("stopLoss"),
    takeProfit = double("takeProfit"),
    qty = double("qty"),
    leverage = int("leverage"),
    plannedRiskUsdt = double("plannedRiskUsdt"),
    actualRiskUsdt = double("actualRiskUsdt"),
    feeUsdt = double("feeUsdt"),
    fundingUsdt = double("fundingUsdt"),
    netUsdt = double("netUsdt"),
    tpOrderType = BotTpOrderType.of(string("tpOrderType")),
    exitReason = runCatching { enum<BotExitReason>("exitReason") }.getOrDefault(BotExitReason.STOP_LOSS),
    orderId = stringOrNull("orderId"),
    decimals = int("decimals"),
    confidenceScore = doubleOrNull("confidenceScore")?.toInt(),
    confidenceTier = enumOrNull<BrktConfidenceTier>("confidenceTier"),
    checks = mapOrNull("checks")?.let {
        BrktConfidenceChecks(
            isShort = it.booleanOrNull("isShort"),
            decisiveBreak = it.booleanOrNull("decisiveBreak"),
            slUncapped = it.boolean("slUncapped"),
            highLiquidity = it.boolean("highLiquidity"),
            retailTrapped = it.booleanOrNull("retailTrapped"),
        )
    },
    oiChange12h = doubleOrNull("oiChange12h"),
    takerBuyRatio = doubleOrNull("takerBuyRatio"),
)

fun Fields.toBotAlert() = BotAlert(
    id = string("id"),
    number = long("number"),
    mode = BotMode.of(string("mode")),
    type = runCatching { enum<BotAlertType>("type") }.getOrDefault(BotAlertType.WATCH),
    time = long("time"),
    keepUntil = longOrNull("keepUntil") ?: (long("time") + 86_400_000L),
    symbol = stringOrNull("symbol"),
    side = enumOrNull<Side>("side"),
    title = string("title"),
    body = string("body"),
    silent = booleanOrNull("silent") ?: false,
    tradeId = stringOrNull("tradeId"),
    r = doubleOrNull("r"),
    netUsdt = doubleOrNull("netUsdt"),
)
