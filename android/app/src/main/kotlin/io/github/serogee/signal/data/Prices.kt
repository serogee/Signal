package io.github.serogee.signal.data

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

private const val RENEW = 3_000L
private const val RETRY = 10_000L

/** The price of every coin at [time]. */
class Prices(val time: Long, val bySymbol: Map<String, Double>)

/**
 * The prices straight from Binance, for as long as they are collected. One request has every coin, so that more watched
 * coins do not use more of Binance's limit. Nothing comes while Binance does not answer.
 */
fun followPrices(
    get: suspend (path: String) -> String = ::fromBinance,
    clock: () -> Long = System::currentTimeMillis,
): Flow<Prices> = flow {
    while (true) {
        val prices = try {
            val answer = get("/fapi/v1/ticker/price")
            withContext(Dispatchers.Default) { read(answer) }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
        if (prices != null) emit(Prices(clock(), prices))
        delay(if (prices == null) RETRY else RENEW)
    }
}

private fun read(answer: String): Map<String, Double> {
    val rows = JSONArray(answer)
    return List(rows.length(), rows::getJSONObject).associate { it.getString("symbol") to it.getDouble("price") }
}

/** The same coins with newer prices. After a while without [prices], those of the last check are newer again. */
fun Live.with(prices: Prices?): Live =
    if (prices == null || prices.time < checkedAt) this
    else copy(coins = coins.map { it.copy(price = prices.bySymbol[it.symbol] ?: it.price) })
