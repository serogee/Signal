package io.github.serogee.signal.data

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
        )
    },
)

fun Fields.toBrktResults() = BrktResults(
    atrMult = double("atrMult"),
    rr = double("rr"),
    breakEven = double("breakEven"),
    backtest = doubleOrNull("backtest"),
    day = map("day").toBrktPeriod(),
    week = map("week").toBrktPeriod(),
    month = map("month").toBrktPeriod(),
)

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
        )
    },
)

private fun Fields.toBrktCount() = Count(int("won"), int("trades"))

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
)

private val BRKT_SWITCHES = mapOf(
    BrktAlertType.ENTRY to "entry",
    BrktAlertType.CLOSED to "closed",
    BrktAlertType.FORMING to "forming",
)

fun brktSettingsOf(values: Map<*, *>?): BrktSettings {
    val default = BrktSettings()
    if (values == null) return default
    val fields = Fields(values)
    val alerts = values["alerts"] as? Map<*, *>
    val alertsOff = BRKT_SWITCHES.filter { (type, key) ->
        val raw = alerts?.get(key) as? Boolean
        if (raw != null) !raw else type in default.alertsOff
    }.keys
    return BrktSettings(
        enabled = values["enabled"] as? Boolean ?: default.enabled,
        atrLen = fields.doubleOrNull("atrLen")?.toInt() ?: default.atrLen,
        atrMult = fields.doubleOrNull("atrMult") ?: default.atrMult,
        rr = fields.doubleOrNull("rr") ?: default.rr,
        minSl = fields.doubleOrNull("minSl") ?: default.minSl,
        maxSl = fields.doubleOrNull("maxSl") ?: default.maxSl,
        risk = fields.doubleOrNull("risk") ?: default.risk,
        maxOpen = fields.doubleOrNull("maxOpen")?.toInt() ?: default.maxOpen,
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
    "volCoins" to volCoins,
    "spikeCoins" to spikeCoins,
    "altFilter" to altFilter,
    "btcFilter" to btcFilter,
    "btcRiseFilter" to btcRiseFilter,
    "alerts" to (mapOf("enabled" to alertsEnabled) + BRKT_SWITCHES.entries.associate { (type, name) -> name to (type !in alertsOff) }),
    "muted" to muted.sorted(),
)
