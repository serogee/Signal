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
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class Candle(val openTime: Long, val open: Double, val high: Double, val low: Double, val close: Double)

/** Candles for the charts, straight from Binance. The server sends only the lines. */
class Candles internal constructor(
    private val clock: () -> Long,
    private val get: suspend (path: String) -> String,
) {
    constructor(get: suspend (path: String) -> String = ::fromBinance) : this(System::currentTimeMillis, get)
    private val known = ConcurrentHashMap<String, List<Candle>>()
    private val fetchedAt = ConcurrentHashMap<String, Long>()
    private val rangesLock = Any()
    private val ranges = object : LinkedHashMap<String, List<Candle>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Candle>>?): Boolean =
            size > MAX_CACHED_RANGES
    }

    /** What was loaded before, so that a coin that opens again shows its chart at once. */
    fun saved(symbol: String, interval: String): List<Candle>? = known[key(symbol, interval)]

    /** Timestamp of the latest successful fetch for [symbol] and [interval], or null if never fetched. */
    fun savedAt(symbol: String, interval: String): Long? = fetchedAt[key(symbol, interval)]

    /** Loads a historical candle window on demand with in-memory caching. Returns empty on delisted or failed requests. */
    suspend fun loadRange(symbol: String, interval: String, startTime: Long, endTime: Long): List<Candle> {
        if (endTime < startTime) return emptyList()
        val cacheKey = "$symbol|$interval|$startTime|$endTime"
        synchronized(rangesLock) { ranges[cacheKey] }?.let { return it }
        val collected = linkedMapOf<Long, Candle>()
        var cursor = startTime
        var pages = 0
        val encodedSymbol = URLEncoder.encode(symbol, "UTF-8")
        try {
            while (cursor <= endTime && pages < MAX_RANGE_PAGES) {
                val path = "/fapi/v1/klines?symbol=$encodedSymbol&interval=$interval&startTime=$cursor&endTime=$endTime&limit=$RANGE_LIMIT"
                val rows = JSONArray(get(path))
                if (rows.length() == 0) break
                var lastOpen = cursor
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONArray(i)
                    val openTime = row.getLong(0)
                    if (openTime in startTime..endTime) {
                        collected[openTime] = Candle(
                            openTime = openTime,
                            open = row.getDouble(1),
                            high = row.getDouble(2),
                            low = row.getDouble(3),
                            close = row.getDouble(4),
                        )
                    }
                    if (openTime > lastOpen) lastOpen = openTime
                }
                pages++
                if (rows.length() < RANGE_LIMIT || lastOpen < cursor) break
                cursor = lastOpen + 1L
            }
        } catch (_: IOException) {
            return emptyList()
        } catch (_: JSONException) {
            return emptyList()
        }
        val result = collected.values.sortedBy { it.openTime }
        if (result.isNotEmpty()) {
            synchronized(rangesLock) { ranges[cacheKey] = result }
        }
        return result
    }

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
        val cacheKey = key(symbol, interval)
        known[cacheKey] = candles
        fetchedAt[cacheKey] = clock()
        return candles
    }

    private suspend fun request(symbol: String, interval: String, limit: Int): List<Candle> {
        val encodedSymbol = URLEncoder.encode(symbol, "UTF-8")
        val rows = JSONArray(get("/fapi/v1/klines?symbol=$encodedSymbol&interval=$interval&limit=$limit"))
        return List(rows.length()) {
            val row = rows.getJSONArray(it)
            Candle(row.getLong(0), row.getDouble(1), row.getDouble(2), row.getDouble(3), row.getDouble(4))
        }
    }

    private fun key(symbol: String, interval: String) = "$symbol $interval"

    private companion object {
        const val ALL = 300
        const val FEW = 5
        const val RANGE_LIMIT = 1500
        const val MAX_RANGE_PAGES = 3
        const val MAX_CACHED_RANGES = 40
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
