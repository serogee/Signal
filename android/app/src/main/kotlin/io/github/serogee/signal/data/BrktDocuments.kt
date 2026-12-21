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
    levels = mapOrNull("levels")?.toBrktLevels(),
    filtered = booleanOrNull("filtered") ?: false,
)

private fun Fields.toBrktLevels() = BrktLevels(
    low30 = doubleOrNull("low30"),
    high30 = doubleOrNull("high30"),
    low90 = doubleOrNull("low90"),
    days = doubleOrNull("days")?.toInt() ?: 0,
)

private fun Fields.toBrktConfidence(): BrktConfidence {
    val checks = map("checks")
    return BrktConfidence(
        score = doubleOrNull("score")?.toInt(),
        tier = enumOrNull<BrktConfidenceTier>("tier"),
        pct = doubleOrNull("pct")?.toInt(),
        checks = BrktConfidenceChecks(
            isShort = checks.booleanOrNull("isShort"),
            decisiveBreak = checks.booleanOrNull("decisiveBreak"),
            slUncapped = checks.boolean("slUncapped"),
            highLiquidity = checks.boolean("highLiquidity"),
        ),
    )
}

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

private fun Fields.toBrktPeriod() = BrktPeriod(
    from = long("from"),
    won = int("won"),
    trades = int("trades"),
    r = double("r"),
    dollars = double("dollars"),
    risk = doubleOrNull("risk"),
    avgStopPct = doubleOrNull("avgStopPct"),
    losingStreak = int("losingStreak"),
    deepestDrop = double("deepestDrop"),
    curve = maps("curve").map { it.double("r").toFloat() },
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
)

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
    return BrktSettings(
        enabled = values["enabled"] as? Boolean ?: default.enabled,
        atrLen = fields.doubleOrNull("atrLen")?.toInt() ?: default.atrLen,
        atrMult = fields.doubleOrNull("atrMult") ?: default.atrMult,
        rr = fields.doubleOrNull("rr") ?: default.rr,
        minSl = fields.doubleOrNull("minSl") ?: default.minSl,
        maxSl = fields.doubleOrNull("maxSl") ?: default.maxSl,
        risk = fields.doubleOrNull("risk") ?: default.risk,
        maxOpen = fields.doubleOrNull("maxOpen")?.toInt() ?: default.maxOpen,
        minConfidence = fields.enumOrNull<BrktConfidenceTier>("minConfidence") ?: default.minConfidence,
        confidenceSizing = values["confidenceSizing"] as? Boolean ?: default.confidenceSizing,
        tierMult = tierMult,
        volCoins = fields.doubleOrNull("volCoins")?.toInt() ?: default.volCoins,
        spikeCoins = fields.doubleOrNull("spikeCoins")?.toInt() ?: default.spikeCoins,
        altFilter = values["altFilter"] as? Boolean ?: default.altFilter,
        btcFilter = values["btcFilter"] as? Boolean ?: default.btcFilter,
        btcRiseFilter = values["btcRiseFilter"] as? Boolean ?: default.btcRiseFilter,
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
    "maxSl" to maxSl,
    "risk" to risk,
    "maxOpen" to maxOpen,
    "minConfidence" to minConfidence.name,
    "confidenceSizing" to confidenceSizing,
    "tierMult" to mapOf(
        "low" to tierMult.low,
        "med" to tierMult.med,
        "high" to tierMult.high,
    ),
    "volCoins" to volCoins,
    "spikeCoins" to spikeCoins,
    "altFilter" to altFilter,
    "btcFilter" to btcFilter,
    "btcRiseFilter" to btcRiseFilter,
    "alerts" to (mapOf("enabled" to alertsEnabled) + BRKT_SWITCHES.entries.associate { (type, name) -> name to (type !in alertsOff) }),
    "muted" to muted.sorted(),
)
