package io.github.serogee.signal.data

import java.time.LocalDate

fun Fields.toBrktLive() = BrktLive(
    checkedAt = long("checkedAt"),
    enabled = booleanOrNull("enabled") ?: true,
    alt14 = double("alt14"),
    btc7 = double("btc7"),
    btc30 = double("btc30"),
    btcRiseFilter = booleanOrNull("btcRiseFilter") ?: false,
    blockedBy = stringsOrEmpty("blockedBy").let { keys -> MarketChange.entries.filter { it.key in keys }.toSet() },
    longsBlocked = boolean("longsBlocked"),
    shortsBlocked = boolean("shortsBlocked"),
    openCount = int("openCount"),
    maxOpen = int("maxOpen"),
    coins = maps("coins").map { it.toBrktCoin() },
    minConfidence = enumOrNull<BrktConfidenceTier>("minConfidence") ?: BrktConfidenceTier.MED,
    confidenceSizing = booleanOrNull("confidenceSizing") ?: false,
    maxPerSide = doubleOrNull("maxPerSide")?.toInt() ?: 0,
    openLongCount = doubleOrNull("openLongCount")?.toInt() ?: 0,
    openShortCount = doubleOrNull("openShortCount")?.toInt() ?: 0,
)

private fun Fields.toBrktCoin() = BrktCoin(
    symbol = string("symbol"),
    kind = enum("kind"),
    status = enum("status"),
    side = enumOrNull<Side>("side"),
    price = double("price"),
    prevHigh = double("prevHigh"),
    prevLow = double("prevLow"),
    atrSlPct = double("atrSlPct"),
    slPct = double("slPct"),
    tpPct = double("tpPct"),
    posUsd = double("posUsd"),
    entry = double("entry"),
    stopLoss = double("stopLoss"),
    takeProfit = double("takeProfit"),
    openedAt = longOrNull("openedAt"),
    decimals = int("decimals"),
    tick = double("tick"),
    chart = int("chart"),
    riskUsd = doubleOrNull("riskUsd") ?: 0.0,
    riskMult = doubleOrNull("riskMult") ?: 1.0,
    belowMinNotional = booleanOrNull("belowMinNotional") ?: false,
    confidence = mapOrNull("confidence")?.toBrktConfidence(),
    brkt3 = mapOrNull("brkt3")?.toBrkt3Gates(),
    levels = mapOrNull("levels")?.toBrktLevels(),
    funding = mapOrNull("funding")?.toLiveFunding(),
    filtered = booleanOrNull("filtered") ?: false,
)

private fun Fields.toBrkt3Gates() = Brkt3Gates(
    oiChange12h = doubleOrNull("oiChange12h"),
    oiPassed = booleanOrNull("oiPassed"),
    takerBuyRatio = doubleOrNull("takerBuyRatio"),
    takerPassed = booleanOrNull("takerPassed"),
    vol50Passed = booleanOrNull("vol50Passed") ?: true,
    ruleCPassed = booleanOrNull("ruleCPassed"),
)

private fun Fields.toBrktLevels() = BrktLevels(
    low30 = doubleOrNull("low30"),
    high30 = doubleOrNull("high30"),
    low90 = doubleOrNull("low90"),
    days = doubleOrNull("days")?.toInt() ?: 0,
)

private fun Fields.toBrktConfidenceChecks() = BrktConfidenceChecks(
    isShort = booleanOrNull("isShort"),
    decisiveBreak = booleanOrNull("decisiveBreak"),
    slUncapped = boolean("slUncapped"),
    highLiquidity = boolean("highLiquidity"),
    retailTrapped = booleanOrNull("retailTrapped"),
)

private fun Fields.toBrktConfidence(): BrktConfidence = BrktConfidence(
    score = doubleOrNull("score")?.toInt(),
    tier = enumOrNull<BrktConfidenceTier>("tier"),
    pct = doubleOrNull("pct")?.toInt(),
    checks = map("checks").toBrktConfidenceChecks(),
)

fun Fields.toBrktCharts(): Map<String, BrktCoinCharts> =
    map("coins").entries().mapValues { (_, coin) ->
        BrktCoinCharts(coin.map("h1").toBrktSeries(), coin.map("d1").toBrktSeries())
    }

private fun Fields.toBrktSeries() = BrktSeries(
    from = long("from"),
    step = long("step"),
    open = floats("open"),
    high = floats("high"),
    low = floats("low"),
    close = floats("close"),
)

fun Fields.toBrktHistory() = BrktHistory(
    since = long("since"),
    breakEven = double("breakEven"),
    signals = maps("trades").map {
        BrktPastSignal(
            side = it.enum("side"),
            entry = it.double("entry"),
            slPct = it.double("slPct"),
            time = it.long("time"),
            won = it.booleanOrNull("won"),
            closedAt = it.longOrNull("closedAt"),
            r = it.doubleOrNull("r"),
            confidenceScore = it.doubleOrNull("confidenceScore")?.toInt(),
            confidenceTier = it.enumOrNull<BrktConfidenceTier>("confidenceTier"),
            stopLoss = it.doubleOrNull("stopLoss"),
            takeProfit = it.doubleOrNull("takeProfit"),
            tpPct = it.doubleOrNull("tpPct"),
            checks = it.mapOrNull("checks")?.toBrktConfidenceChecks(),
            oiChange12h = it.doubleOrNull("oiChange12h"),
            takerBuyRatio = it.doubleOrNull("takerBuyRatio"),
        )
    },
)

fun Fields.toBrktResults(): BrktResults {
    val month = map("month").toBrktPeriod()
    return BrktResults(
        atrMult = double("atrMult"),
        rr = double("rr"),
        breakEven = double("breakEven"),
        backtest = doubleOrNull("backtest"),
        day = map("day").toBrktPeriod(),
        week = map("week").toBrktPeriod(),
        month = month,
        all = mapOrNull("all")?.toBrktPeriod() ?: month,
        minConfidence = enumOrNull<BrktConfidenceTier>("minConfidence") ?: BrktConfidenceTier.MED,
        allByTier = mapOrNull("allByTier")?.toBrktTierBreakdown() ?: BrktTierBreakdown(),
    )
}

private fun Fields.toBrktPeriod(): BrktPeriod {
    val curvePoints = maps("curve").map { CurvePoint(time = it.long("time"), r = it.double("r")) }
    return BrktPeriod(
        from = long("from"),
        won = int("won"),
        trades = int("trades"),
        r = double("r"),
        dollars = double("dollars"),
        risk = doubleOrNull("risk"),
        avgStopPct = doubleOrNull("avgStopPct"),
        losingStreak = int("losingStreak"),
        deepestDrop = double("deepestDrop"),
        curve = curvePoints.map { it.r.toFloat() },
        shorts = map("shorts").toBrktCount(),
        longs = map("longs").toBrktCount(),
        volatile = map("volatile").toBrktCount(),
        spike = map("spike").toBrktCount(),
        watched = map("watched").toBrktCount(),
        recent = maps("recent").map {
            BrktClosedTrade(
                symbol = it.string("symbol"),
                side = it.enum("side"),
                won = it.boolean("won"),
                r = it.double("r"),
                slPct = it.double("slPct"),
                time = it.long("time"),
                confidenceScore = it.doubleOrNull("confidenceScore")?.toInt(),
                confidenceTier = it.enumOrNull<BrktConfidenceTier>("confidenceTier"),
                openedAt = it.longOrNull("openedAt"),
                entry = it.doubleOrNull("entry"),
                stopLoss = it.doubleOrNull("stopLoss"),
                takeProfit = it.doubleOrNull("takeProfit"),
                tpPct = it.doubleOrNull("tpPct"),
                priceR = it.doubleOrNull("priceR"),
                fundingR = it.doubleOrNull("fundingR"),
                decimals = it.doubleOrNull("decimals")?.toInt(),
                checks = it.mapOrNull("checks")?.toBrktConfidenceChecks(),
                oiChange12h = it.doubleOrNull("oiChange12h"),
                takerBuyRatio = it.doubleOrNull("takerBuyRatio"),
            )
        },
        byTier = mapOrNull("byTier")?.toBrktTierBreakdown() ?: BrktTierBreakdown(),
        daily = runCatching { maps("daily") }.getOrDefault(emptyList()).map {
            BrktDailyStat(
                day = it.string("day"),
                r = it.double("r"),
                won = it.int("won"),
                lost = it.int("lost"),
            )
        },
        avgHoldMs = doubleOrNull("avgHoldMs")?.toLong(),
        curvePoints = curvePoints,
    )
}

private fun Fields.toBrktTierBreakdown() = BrktTierBreakdown(
    high = mapOrNull("high")?.toBrktTierStat() ?: BrktTierStat(),
    med = mapOrNull("med")?.toBrktTierStat() ?: BrktTierStat(),
    low = mapOrNull("low")?.toBrktTierStat() ?: BrktTierStat(),
)

private fun Fields.toBrktTierStat() = BrktTierStat(
    won = int("won"),
    trades = int("trades"),
    r = doubleOrNull("r") ?: 0.0,
    rPerTrade = doubleOrNull("rPerTrade") ?: 0.0,
)

private fun Fields.toBrktCount() = Count(int("won"), int("trades"))

fun Fields.toBrktBacktestDelta(): BrktBacktestDelta {
    val throughDate = LocalDate.parse(string("throughDate"))
    val updatedAt = long("updatedAt")
    val presetsMap = map("presets")
    val presets = buildMap {
        for (preset in BrktPreset.entries) {
            val raw = presetsMap.mapOrNull(preset.key) ?: continue
            put(
                preset,
                BrktBacktestPresetDelta(
                    low = raw.map("low").toBrktBacktestTierDelta(),
                    med = raw.map("med").toBrktBacktestTierDelta(),
                    high = raw.map("high").toBrktBacktestTierDelta(),
                ),
            )
        }
    }
    return BrktBacktestDelta(throughDate = throughDate, updatedAt = updatedAt, presets = presets)
}

private fun Fields.toBrktBacktestTierDelta() = BrktBacktestTierDelta(
    maxDd = double("maxDd"),
    days = runCatching { maps("days") }.getOrDefault(emptyList()).mapNotNull { row ->
        runCatching { LocalDate.parse(row.string("day")) }.getOrNull()?.let { date ->
            BrktDayBucket(
                date = date,
                r = row.double("r"),
                won = row.int("won"),
                lost = row.int("lost"),
            )
        }
    },
    trades = runCatching { maps("trades") }.getOrDefault(emptyList()).mapNotNull { row ->
        runCatching {
            val side = row.enum<Side>("side")
            val entry = row.double("entry")
            val slPct = row.double("slPct")
            val tpPct = row.double("tpPct")
            val dir = if (side == Side.LONG) 1.0 else -1.0
            val priceR = row.double("priceR")
            val fundingR = row.double("fundingR")
            val netR = row.doubleOrNull("netR") ?: (priceR + fundingR)
            val won = row.boolean("won")
            BrktBacktestTrade(
                symbol = row.string("symbol"),
                side = side,
                openedAt = row.long("openedAt"),
                closedAt = row.long("closedAt"),
                entry = entry,
                stopLoss = entry * (1.0 - dir * slPct),
                takeProfit = entry * (1.0 + dir * tpPct),
                slPct = slPct,
                tpPct = tpPct,
                score = row.int("score"),
                tier = row.enum("tier"),
                checksMask = row.int("checksMask"),
                priceR = priceR,
                fundingR = fundingR,
                netR = netR,
                won = won,
                exitWon = priceR > 0.0,
                oiChange12h = row.doubleOrNull("oiChange12h"),
                takerBuyRatio = row.doubleOrNull("takerBuyRatio"),
            )
        }.getOrNull()
    },
)

fun Fields.toBrktAlert() = BrktAlert(
    id = string("id"),
    number = long("number"),
    type = enum("type"),
    time = long("time"),
    expiresAt = long("expiresAt"),
    keepUntil = doubleOrNull("keepUntil")?.toLong() ?: long("expiresAt"),
    symbol = stringOrNull("symbol"),
    side = enumOrNull<Side>("side"),
    entry = doubleOrNull("entry"),
    stopLoss = doubleOrNull("stopLoss"),
    takeProfit = doubleOrNull("takeProfit"),
    slPct = doubleOrNull("slPct"),
    tpPct = doubleOrNull("tpPct"),
    sizeUsd = doubleOrNull("sizeUsd"),
    r = doubleOrNull("r"),
    dollars = doubleOrNull("dollars"),
    won = booleanOrNull("won"),
    text = stringOrNull("text"),
    decimals = int("decimals"),
    riskUsd = doubleOrNull("riskUsd"),
    confidenceScore = doubleOrNull("confidenceScore")?.toInt(),
    confidenceTier = enumOrNull<BrktConfidenceTier>("confidenceTier"),
    scoreMax = doubleOrNull("scoreMax")?.toInt(),
    levelSweep = BrktSweep.of(stringOrNull("levelSweep")),
    lower30dLong = booleanOrNull("lower30dLong") ?: false,
    filtered = booleanOrNull("filtered") ?: false,
)

private val BRKT_SWITCHES = mapOf(
    BrktAlertType.ENTRY to "entry",
    BrktAlertType.TAKE_PROFIT to "takeProfit",
    BrktAlertType.STOP_LOSS to "stopLoss",
    BrktAlertType.FORMING to "forming",
)

fun brktSettingsOf(values: Map<*, *>?): BrktSettings {
    val default = BrktSettings()
    if (values == null) return default
    val fields = Fields(values)
    val alerts = values["alerts"] as? Map<*, *>
    val legacyClosed = alerts?.get("closed") as? Boolean
    val alertsOff = BRKT_SWITCHES.filter { (type, key) ->
        val raw = (alerts?.get(key) as? Boolean)
            ?: if (type == BrktAlertType.TAKE_PROFIT || type == BrktAlertType.STOP_LOSS) legacyClosed else null
        if (raw != null) !raw else type in default.alertsOff
    }.keys
    val rawMult = fields.mapOrNull("tierMult")
    val tierMult = BrktTierMult(
        low = rawMult?.doubleOrNull("low") ?: default.tierMult.low,
        med = rawMult?.doubleOrNull("med") ?: default.tierMult.med,
        high = rawMult?.doubleOrNull("high") ?: default.tierMult.high,
    )
    val rawMaxOpen = fields.doubleOrNull("maxOpen")?.toInt()
    val rawMaxPerSide = fields.doubleOrNull("maxPerSide")?.toInt()
    val capMode = when {
        rawMaxOpen == null && rawMaxPerSide == null -> default.capMode
        rawMaxPerSide != null -> BrktCapMode.of(
            rawMaxOpen ?: if (rawMaxPerSide == 3) 6 else 5,
            rawMaxPerSide,
        )
        else -> BrktCapMode.of(rawMaxOpen!!, if (rawMaxOpen == 6) 3 else 0)
    }
    return BrktSettings(
        enabled = values["enabled"] as? Boolean ?: default.enabled,
        atrLen = fields.doubleOrNull("atrLen")?.toInt() ?: default.atrLen,
        atrMult = fields.doubleOrNull("atrMult") ?: default.atrMult,
        rr = fields.doubleOrNull("rr") ?: default.rr,
        minSl = fields.doubleOrNull("minSl") ?: default.minSl,
        maxSl = BrktSettings.LOCKED_MAX_SL,
        risk = fields.doubleOrNull("risk") ?: default.risk,
        maxOpen = capMode.maxOpen,
        maxPerSide = capMode.maxPerSide,
        minConfidence = fields.enumOrNull<BrktConfidenceTier>("minConfidence") ?: default.minConfidence,
        confidenceSizing = values["confidenceSizing"] as? Boolean ?: default.confidenceSizing,
        tierMult = tierMult,
        volCoins = fields.doubleOrNull("volCoins")?.toInt() ?: default.volCoins,
        spikeCoins = fields.doubleOrNull("spikeCoins")?.toInt() ?: default.spikeCoins,
        altFilter = BrktSettings.LOCKED_ALT_FILTER,
        btcFilter = BrktSettings.LOCKED_BTC_FILTER,
        btcRiseFilter = BrktSettings.LOCKED_BTC_RISE_FILTER,
        alertsEnabled = alerts?.get("enabled") as? Boolean ?: default.alertsEnabled,
        alertsOff = alertsOff,
        muted = (values["muted"] as? List<*>).orEmpty().filterIsInstance<String>().toSet(),
    )
}

fun BrktSettings.toMap(): Map<String, Any> = mapOf(
    "enabled" to enabled,
    "atrLen" to atrLen,
    "atrMult" to atrMult,
    "rr" to rr,
    "minSl" to minSl,
    "maxSl" to BrktSettings.LOCKED_MAX_SL,
    "risk" to risk,
    "maxOpen" to capMode.maxOpen,
    "maxPerSide" to capMode.maxPerSide,
    "minConfidence" to minConfidence.name,
    "confidenceSizing" to confidenceSizing,
    "tierMult" to mapOf(
        "low" to tierMult.low,
        "med" to tierMult.med,
        "high" to tierMult.high,
    ),
    "volCoins" to volCoins,
    "spikeCoins" to spikeCoins,
    "altFilter" to BrktSettings.LOCKED_ALT_FILTER,
    "btcFilter" to BrktSettings.LOCKED_BTC_FILTER,
    "btcRiseFilter" to BrktSettings.LOCKED_BTC_RISE_FILTER,
    "alerts" to (mapOf("enabled" to alertsEnabled) + BRKT_SWITCHES.entries.associate { (type, name) -> name to (type !in alertsOff) }),
    "muted" to muted.sorted(),
)
