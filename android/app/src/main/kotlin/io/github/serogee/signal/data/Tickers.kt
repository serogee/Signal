package io.github.serogee.signal.data

import org.json.JSONArray
import org.json.JSONException
import java.io.IOException

/** The last 24 hours of a coin. [change] is 0.05 for 5%, and [volume] is in dollars. */
data class Ticker(val symbol: String, val change: Double, val volume: Double)

/** The last 24 hours of every coin, straight from Binance. Null when that did not work. */
suspend fun loadTickers(get: suspend (path: String) -> String = ::fromBinance): List<Ticker>? = try {
    val rows = JSONArray(get("/fapi/v1/ticker/24hr"))
    List(rows.length()) {
        val row = rows.getJSONObject(it)
        Ticker(row.getString("symbol"), row.getDouble("priceChangePercent") / 100, row.getDouble("quoteVolume"))
    }
} catch (_: IOException) {
    null
} catch (_: JSONException) {
    null
}
