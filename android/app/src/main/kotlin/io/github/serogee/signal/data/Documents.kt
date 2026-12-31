package io.github.serogee.signal.data

import com.google.firebase.firestore.Blob
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads the documents that the server writes. The files in contract/ show one of each, and both sides test them.
 * Firestore returns whole numbers as Long, also when the field is a price.
 */
class Fields(private val values: Map<*, *>) {
    private fun <T> need(name: String, value: T?): T = requireNotNull(value) { "The field $name is missing or wrong." }

    fun string(name: String) = need(name, stringOrNull(name))
    fun stringOrNull(name: String) = values[name] as? String
    fun double(name: String) = need(name, doubleOrNull(name))
    fun doubleOrNull(name: String) = (values[name] as? Number)?.toDouble()
    fun long(name: String) = need(name, longOrNull(name))
    fun longOrNull(name: String) = (values[name] as? Number)?.toLong()
    fun int(name: String) = long(name).toInt()
    fun boolean(name: String) = need(name, values[name] as? Boolean)
    fun booleanOrNull(name: String) = values[name] as? Boolean
    fun map(name: String) = Fields(need(name, values[name] as? Map<*, *>))
    fun mapOrNull(name: String) = (values[name] as? Map<*, *>)?.let(::Fields)
    fun list(name: String) = need(name, values[name] as? List<*>)
    fun strings(name: String) = list(name).filterIsInstance<String>()
    fun stringsOrEmpty(name: String) = (values[name] as? List<*>).orEmpty().filterIsInstance<String>()
    fun maps(name: String) = list(name).map { Fields(it as Map<*, *>) }
    fun entries() = values.entries.associate { (key, value) -> key as String to Fields(value as Map<*, *>) }
    fun bytes(name: String): ByteArray = need(name, values[name] as? Blob).toBytes()

    /** Numbers of 4 bytes each, as the server packs them. */
    fun floats(name: String): FloatArray {
        val buffer = ByteBuffer.wrap(bytes(name)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(buffer.remaining()).also(buffer::get)
    }

    /** The name as the server writes it, such as "volatile" for VOLATILE. */
    inline fun <reified T : Enum<T>> enum(name: String): T = enumValueOf(string(name).uppercase())
    inline fun <reified T : Enum<T>> enumOrNull(name: String): T? =
        stringOrNull(name)?.let {
            try {
                enumValueOf<T>(it.uppercase())
            } catch (_: IllegalArgumentException) {
                null
            }
        }
}

fun Fields.toLive() = Live(
    checkedAt = long("checkedAt"),
    current = string("current"),
    bigger = string("bigger"),
    alt14 = double("alt14"),
    btc7 = double("btc7"),
    btc30 = doubleOrNull("btc30"),
    blockedBy = stringsOrEmpty("blockedBy").let { keys -> MarketChange.entries.filter { it.key in keys }.toSet() },
    longsBlocked = boolean("longsBlocked"),
    shortsBlocked = boolean("shortsBlocked"),
    coins = maps("coins").map { it.toCoin() },
)

private fun Fields.toCoin() = Coin(
    symbol = string("symbol"),
    kind = enum("kind"),
    status = enum("status"),
    side = enumOrNull<Side>("side"),
    price = double("price"),
    entry = double("entry"),
    stopLoss = double("stopLoss"),
    takeProfit = double("takeProfit"),
    decimals = int("decimals"),
    checks = maps("checks").map { check ->
        val key = check.string("name")
        Check(Check.Name.entries.first { it.key == key }, check.boolean("passed"), check.boolean("up"))
    },
    mini = mapOrNull("mini")?.run {
        Mini(floats("macd"), floats("signal"), floats("biggerLine"), floats("biggerClose"), floats("biggerMacd"))
    },
    chart = int("chart"),
    openedAt = longOrNull("openedAt"),
    tick = doubleOrNull("tick"),
    funding = mapOrNull("funding")?.toLiveFunding(),
)

internal fun Fields.toLiveFunding(): LiveFunding? {
    val rate = doubleOrNull("rate") ?: return null
    val intervalHours = longOrNull("intervalHours")?.toInt() ?: return null
    val nextTime = longOrNull("nextTime") ?: return null
    return LiveFunding(rate = rate, intervalHours = intervalHours, nextTime = nextTime)
}

fun Fields.toCharts(): Map<String, CoinLines> =
    map("coins").entries().mapValues { (_, coin) -> CoinLines(coin.map("current").toLines(), coin.map("bigger").toLines()) }

private fun Fields.toLines() = Lines(
    from = long("from"),
    step = long("step"),
    line = floats("line"),
    trend = bytes("trend"),
    macd = floats("macd"),
    signal = floats("signal"),
)

fun Fields.toScan() = Scan(
    time = long("time"),
    total = int("total"),
    picked = maps("picked").map { PickedCoin(it.string("symbol"), it.enum("kind")) },
    coins = maps("coins").map {
        ScannedCoin(it.string("symbol"), it.double("volume"), it.double("volumeRatio"), it.double("change"), it.double("swing"))
    },
    symbols = strings("symbols"),
)

fun Fields.toScanProgress() = ScanProgress(long("request"), enum("state"), int("done"), int("total"))

fun Fields.toHistory() = History(
    since = long("since"),
    breakEven = double("breakEven"),
    signals = maps("trades").map {
        PastSignal(
            side = it.enum("side"),
            entry = it.double("entry"),
            time = it.long("time"),
            won = it.booleanOrNull("won"),
            closedAt = it.longOrNull("closedAt"),
            stopLoss = it.doubleOrNull("stopLoss"),
            takeProfit = it.doubleOrNull("takeProfit"),
            r = it.doubleOrNull("r"),
            decimals = it.longOrNull("decimals")?.toInt(),
        )
    },
)

fun Fields.toResults(): Results {
    val month = map("month").toPeriod()
    return Results(
        bigger = string("bigger"),
        breakEven = double("breakEven"),
        backtest = doubleOrNull("backtest"),
        day = map("day").toPeriod(),
        week = map("week").toPeriod(),
        month = month,
        all = mapOrNull("all")?.toPeriod() ?: month,
    )
}

private fun Fields.toPeriod(): Period {
    val curvePoints = maps("curve").map { CurvePoint(time = it.long("time"), r = it.double("r")) }
    return Period(
        from = long("from"),
        won = int("won"),
        trades = int("trades"),
        r = double("r"),
        dollars = double("dollars"),
        risk = doubleOrNull("risk"),
        orders = int("orders"),
        triggered = int("triggered"),
        losingStreak = int("losingStreak"),
        deepestDrop = double("deepestDrop"),
        curve = curvePoints.map { it.r.toFloat() },
        shorts = map("shorts").toCount(),
        longs = map("longs").toCount(),
        volatile = map("volatile").toCount(),
        spike = map("spike").toCount(),
        watched = map("watched").toCount(),
        recent = maps("recent").map {
            ClosedTrade(
                symbol = it.string("symbol"),
                side = it.enum("side"),
                won = it.boolean("won"),
                r = it.double("r"),
                time = it.long("time"),
                openedAt = it.longOrNull("openedAt"),
                entry = it.doubleOrNull("entry"),
                stopLoss = it.doubleOrNull("stopLoss"),
                takeProfit = it.doubleOrNull("takeProfit"),
                priceR = it.doubleOrNull("priceR"),
                fundingR = it.doubleOrNull("fundingR"),
                decimals = it.longOrNull("decimals")?.toInt(),
            )
        },
        daily = runCatching { maps("daily") }.getOrDefault(emptyList()).map {
            BrktDailyStat(
                day = it.string("day"),
                r = it.double("r"),
                won = it.int("won"),
                lost = it.int("lost"),
            )
        },
        avgHoldMs = longOrNull("avgHoldMs"),
        curvePoints = curvePoints,
    )
}

fun Fields.toV5BacktestDelta(): V5BacktestDelta {
    val lists = map("lists")
    fun readListDelta(key: String): V5BacktestListDelta {
        val node = lists.map(key)
        val days = runCatching { node.maps("days") }.getOrDefault(emptyList()).map {
            BrktDayBucket(
                date = LocalDate.parse(it.string("day")),
                r = it.double("r"),
                won = it.int("won"),
                lost = it.int("lost"),
            )
        }
        val trades = runCatching { node.maps("trades") }.getOrDefault(emptyList()).map {
            val side = it.enum<Side>("side")
            val entry = it.double("entry")
            val slPct = it.doubleOrNull("slPct") ?: 0.04
            val tpPct = slPct * 2.0
            val dir = if (side == Side.LONG) 1.0 else -1.0
            val priceR = it.double("priceR")
            val fundingR = it.double("fundingR")
            val netR = it.double("netR")
            V5BacktestTrade(
                symbol = it.string("symbol"),
                side = side,
                kind = it.enumOrNull<Kind>("kind") ?: Kind.VOLATILE,
                openedAt = it.long("openedAt"),
                closedAt = it.long("closedAt"),
                entry = entry,
                stopLoss = entry * (1.0 - dir * slPct),
                takeProfit = entry * (1.0 + dir * tpPct),
                slPct = slPct,
                tpPct = tpPct,
                priceR = priceR,
                fundingR = fundingR,
                netR = netR,
                won = it.boolean("won"),
                exitWon = it.booleanOrNull("exitWon") ?: (priceR > 0.0),
            )
        }
        return V5BacktestListDelta(maxDd = node.double("maxDd"), days = days, trades = trades)
    }
    return V5BacktestDelta(
        throughDate = LocalDate.parse(string("throughDate")),
        updatedAt = long("updatedAt"),
        list22 = readListDelta("2_2"),
        list21 = readListDelta("2_1"),
    )
}

private fun Fields.toCount() = Count(int("won"), int("trades"))

fun Fields.toAlert() = Alert(
    id = string("id"),
    number = long("number"),
    type = enum("type"),
    time = long("time"),
    expiresAt = long("expiresAt"),
    symbol = stringOrNull("symbol"),
    side = enumOrNull<Side>("side"),
    entry = doubleOrNull("entry"),
    stopLoss = doubleOrNull("stopLoss"),
    takeProfit = doubleOrNull("takeProfit"),
    from = doubleOrNull("from"),
    text = stringOrNull("text"),
    decimals = int("decimals"),
    // Alerts from before this field are still in the list.
    keepUntil = doubleOrNull("keepUntil")?.toLong() ?: long("expiresAt"),
    r = doubleOrNull("r"),
    dollars = doubleOrNull("dollars"),
    won = booleanOrNull("won"),
)

private val SWITCHES = mapOf(
    AlertType.PLACE to "place",
    AlertType.MOVE to "move",
    AlertType.REMOVE to "remove",
    AlertType.TRIGGERED to "triggered",
    AlertType.TAKE_PROFIT to "takeProfit",
    AlertType.STOP_LOSS to "stopLoss",
    AlertType.ALMOST to "almost",
)

/** [values] is null until the first change in the app, so that the defaults of both sides are used. */
fun settingsOf(values: Map<*, *>?): Settings {
    val default = Settings()
    if (values == null) return default
    val fields = Fields(values)
    val alerts = values["alerts"] as? Map<*, *>
    return Settings(
        enabled = values["enabled"] as? Boolean ?: default.enabled,
        bigger = fields.stringOrNull("bigger") ?: default.bigger,
        stopLoss = fields.doubleOrNull("stopLoss") ?: default.stopLoss,
        takeProfit = fields.doubleOrNull("takeProfit") ?: default.takeProfit,
        risk = fields.doubleOrNull("risk") ?: default.risk,
        altFilter = values["altFilter"] as? Boolean ?: default.altFilter,
        btcFilter = values["btcFilter"] as? Boolean ?: default.btcFilter,
        btcRiseFilter = values["btcRiseFilter"] as? Boolean ?: default.btcRiseFilter,
        volCoins = fields.doubleOrNull("volCoins")?.toInt() ?: default.volCoins,
        spikeCoins = fields.doubleOrNull("spikeCoins")?.toInt() ?: default.spikeCoins,
        alertsEnabled = alerts?.get("enabled") as? Boolean ?: default.alertsEnabled,
        alertsOff = SWITCHES.filterValues { alerts?.get(it) == false }.keys,
        expiryMinutes = fields.doubleOrNull("expiryMinutes")?.toInt() ?: default.expiryMinutes,
        muted = (values["muted"] as? List<*>).orEmpty().filterIsInstance<String>().toSet(),
    )
}

fun Settings.toMap(): Map<String, Any> = mapOf(
    "enabled" to enabled,
    "bigger" to bigger,
    "stopLoss" to stopLoss,
    "takeProfit" to takeProfit,
    "risk" to risk,
    "altFilter" to altFilter,
    "btcFilter" to btcFilter,
    "btcRiseFilter" to btcRiseFilter,
    "volCoins" to volCoins,
    "spikeCoins" to spikeCoins,
    "alerts" to (mapOf("enabled" to alertsEnabled) + SWITCHES.entries.associate { (type, name) -> name to (type !in alertsOff) }),
    "expiryMinutes" to expiryMinutes,
    "muted" to muted.sorted(),
)

/** Alerts arrive as JSON, with the same fields as in Firestore. */
fun fieldsOfJson(json: String) = Fields(toPlain(JSONObject(json)) as Map<*, *>)

fun toPlain(value: Any?): Any? = when (value) {
    is JSONObject -> value.keys().asSequence().associateWith { toPlain(value[it]) }
    is JSONArray -> List(value.length()) { toPlain(value[it]) }
    JSONObject.NULL -> null
    else -> value
}
