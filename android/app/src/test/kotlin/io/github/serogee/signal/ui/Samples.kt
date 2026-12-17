package io.github.serogee.signal.ui

import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.Check
import io.github.serogee.signal.data.Coin
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.History
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.Lines
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.Mini
import io.github.serogee.signal.data.PastSignal
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.coins.ChartData
import io.github.serogee.signal.ui.coins.CoinView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.pow

/** The coins of the approved pictures in docs/design, with the same prices and candles. */
object Samples {
    val now = at(2026, 12, 16, 14, 41)

    fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int) =
        LocalDateTime.of(year, month, day, hour, minute).atZone(ZoneId.of("Asia/Manila")).toInstant().toEpochMilli()

    private val rows = JSONArray(javaClass.getResource("/sample-coins.json")!!.readText())
        .let { list -> List(list.length()) { list.getJSONObject(it) } }

    private val kinds = mapOf(
        "BULLAUSDT" to Kind.VOLATILE,
        "PIPPINUSDT" to Kind.VOLATILE,
        "KAIAUSDT" to Kind.SPIKE,
        "MYXUSDT" to Kind.SPIKE,
    )

    private val coins = listOf("BULLAUSDT", "PIPPINUSDT", "KAIAUSDT", "MYXUSDT", "ENAUSDT", "WIFUSDT").map { symbol ->
        val row = row(symbol)
        val long = row.getString("side") == "LONG"
        val passed = row.getJSONArray("passed").let { list -> List(4) { list.getBoolean(it) } }
        val order = row.optJSONArray("order")
        val ups = passed.map { it == long }
        Coin(
            symbol,
            kinds[symbol] ?: Kind.WATCHED,
            CoinStatus.valueOf(row.getString("status").uppercase().replace(' ', '_')),
            if (long) Side.LONG else Side.SHORT,
            row.getDouble("price"),
            row.getDouble("entry"),
            // The server sends these for every coin, also without an order.
            order?.getDouble(1) ?: (row.getDouble("entry") * if (long) 0.96 else 1.04),
            order?.getDouble(2) ?: (row.getDouble("entry") * if (long) 1.08 else 0.92),
            row.getInt("decimals"),
            Check.Name.entries.mapIndexed { i, name -> Check(name, passed[i], ups[i]) },
            mini(ups),
            1,
            openedAt = if (symbol == "ENAUSDT") now - 130 * 60_000L else null,
            tick = 10.0.pow(-row.getInt("decimals")),
        )
    }

    val live = Live(now, "1m", "15m", 0.082, 0.061, 0.183, setOf(MarketChange.Btc30), longsBlocked = true, shortsBlocked = false, coins)

    fun coin(name: String) = coins.first { it.symbol == "${name}USDT" }

    private fun row(symbol: String) = rows.first { it.getString("symbol") == symbol }

    /** Drawings in the direction of the checks. */
    private fun mini(ups: List<Boolean>): Mini {
        fun series(up: Boolean, value: (Float) -> Float) =
            FloatArray(12) { i -> value(i / 11f) * if (up) 1 else -1 }

        // Bars that grow when the MACD is on the right side of its signal, and shrink when it is not.
        val macd = series(ups[0]) { (if (ups[0] == ups[1]) it else 1 - it).let { t -> 0.35f + 0.65f * t * (2 - t) } }
        // The signal line starts on the other side of the MACD, so that the two cross.
        val signal = FloatArray(12) { i -> macd[i] + (if (ups[1]) -1 else 1) * (i - 4) * 0.05f }
        return Mini(
            macd,
            signal,
            series(ups[2]) { (it * 2.99f).toInt() * 0.35f },
            series(ups[2]) { it * 0.75f + 0.5f + if ((it * 11).toInt() % 2 == 0) 0.08f else -0.08f },
            series(ups[3]) { 0.35f + 0.65f * it * (2 - it) },
        )
    }

    /** The drawing of a bigger line that turned up. */
    fun biggerTrendUp(old: Mini) =
        mini(List(4) { true }).let { Mini(old.macd, old.signal, it.biggerLine, it.biggerClose, old.biggerMacd) }

    private fun chart(symbol: String, bigger: Boolean): ChartData {
        val data = row(symbol).getJSONArray("charts").getJSONObject(if (bigger) 1 else 0)
        val step = if (bigger) 15 * 60_000L else 60_000L
        val rows = data.getJSONArray("candles")
        val count = rows.length()
        val from = now - now % step - (count - 1) * step
        val candles = List(count) {
            val c = rows.getJSONArray(it)
            Candle(from + it * step, c.getDouble(0), c.getDouble(1), c.getDouble(2), c.getDouble(3))
        }
        // The pictures have 6 steps of the line and 50 bars, whatever the number of candles.
        fun spread(name: String) = data.floats(name).let { v -> FloatArray(count) { v[it * v.size / count] } }
        return ChartData(candles, Lines(from, step, spread("line"), ByteArray(count), spread("macd"), spread("signal")))
    }

    private fun JSONObject.floats(name: String) =
        getJSONArray(name).let { list -> FloatArray(list.length()) { list.getDouble(it).toFloat() } }

    private fun signal(side: Side, entry: Double, time: Long, won: Boolean, minutes: Int) =
        PastSignal(side, entry, time, won, time + minutes * 60_000L)

    private val history = History(
        since = now - 365 * 86_400_000L,
        breakEven = 0.3477,
        signals = listOf(
            signal(Side.SHORT, 0.02544, at(2026, 12, 16, 4, 12), false, 85),
            signal(Side.SHORT, 0.02561, at(2026, 12, 15, 18, 47), true, 14 * 60 + 2),
            signal(Side.SHORT, 0.02303, at(2026, 12, 12, 11, 17), false, 48),
            signal(Side.SHORT, 0.02826, at(2026, 11, 27, 9, 18), true, 54 * 60),
            signal(Side.LONG, 0.03197, at(2026, 11, 10, 17, 18), false, 190),
            signal(Side.SHORT, 0.03058, at(2026, 11, 9, 17, 14), false, 341),
            signal(Side.SHORT, 0.03233, at(2026, 11, 7, 22, 54), true, 27 * 60),
            signal(Side.LONG, 0.03361, at(2026, 11, 6, 22, 38), false, 26),
            signal(Side.SHORT, 0.03207, at(2026, 11, 6, 3, 7), false, 455),
            signal(Side.LONG, 0.03403, at(2025, 12, 30, 14, 5), false, 668),
        ),
    )

    fun view(name: String) = coin(name).let {
        CoinView(it, it.price, "1m", "15m", chart(it.symbol, false), chart(it.symbol, true), Read(history), now, settings = Settings())
    }
}
