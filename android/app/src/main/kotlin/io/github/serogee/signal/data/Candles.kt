package io.github.serogee.signal.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class Candle(val openTime: Long, val open: Double, val high: Double, val low: Double, val close: Double)

/** Candles for the charts, straight from Binance. The server sends only the lines. */
class Candles(private val get: suspend (path: String) -> String = ::fromBinance) {
    private val known = ConcurrentHashMap<String, List<Candle>>()

    /** What was loaded before, so that a coin that opens again shows its chart at once. */
    fun saved(symbol: String, interval: String): List<Candle>? = known[key(symbol, interval)]

    /** Loads the candles, and then renews the last ones for as long as they are collected. Empty is a failure. */
    fun follow(symbol: String, interval: String): Flow<List<Candle>> = flow {
        while (true) {
            val candles = try {
                load(symbol, interval)
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
            // The old candles stay on screen when a later request fails.
            if (candles != null || saved(symbol, interval) == null) emit(candles.orEmpty())
            delay(if (candles == null) RETRY else RENEW)
        }
    }

    private suspend fun load(symbol: String, interval: String): List<Candle> {
        // A coin that was just listed can have none yet.
        val old = saved(symbol, interval).orEmpty()
        val fresh = if (old.isEmpty()) emptyList() else request(symbol, interval, FEW)
        val candles = when {
            // None to join, or too long ago, so everything is loaded.
            fresh.isEmpty() || fresh.first().openTime > old.last().openTime -> request(symbol, interval, ALL)
            else -> (old.filter { it.openTime < fresh.first().openTime } + fresh).takeLast(ALL)
        }
        known[key(symbol, interval)] = candles
        return candles
    }

    private suspend fun request(symbol: String, interval: String, limit: Int): List<Candle> {
        val rows = JSONArray(get("/fapi/v1/klines?symbol=$symbol&interval=$interval&limit=$limit"))
        return List(rows.length()) {
            val row = rows.getJSONArray(it)
            Candle(row.getLong(0), row.getDouble(1), row.getDouble(2), row.getDouble(3), row.getDouble(4))
        }
    }

    private fun key(symbol: String, interval: String) = "$symbol $interval"

    private companion object {
        const val ALL = 300
        const val FEW = 5
        const val RENEW = 3_000L
        const val RETRY = 10_000L
    }
}

/** Reads a public address of Binance futures. */
suspend fun fromBinance(path: String): String = withContext(Dispatchers.IO) {
    val connection = URL("https://fapi.binance.com$path").openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 10_000
    try {
        if (connection.responseCode != 200) throw IOException("Binance answered ${connection.responseCode}")
        connection.inputStream.bufferedReader().readText()
    } finally {
        connection.disconnect()
    }
}
