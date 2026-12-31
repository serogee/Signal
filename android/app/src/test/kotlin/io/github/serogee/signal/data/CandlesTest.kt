package io.github.serogee.signal.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class CandlesTest {
    private val asked = mutableListOf<String>()
    private var newest = 1000L
    private var works = true
    private var listed = true

    private val candles = Candles { path ->
        asked += path.substringAfter('?')
        if (!works) throw IOException("No connection")
        if (!listed) return@Candles "[]"
        val limit = path.substringAfter("limit=").toInt()
        (0 until limit).joinToString(",", "[", "]") {
            val time = newest - limit + 1 + it
            """[$time,"1.0","2.0","0.5","1.${time % 10}","9"]"""
        }
    }

    @Test
    fun `loads all candles once, and then only the newest`() = runTest {
        val rounds = candles.follow("KAIAUSDT", "1m").take(1).toList()
        assertEquals(300, rounds[0].size)
        assertEquals(1000L, rounds[0].last().openTime)
        newest += 2
        val next = candles.follow("KAIAUSDT", "1m").first()
        assertEquals((703L..1002L).toList(), next.map { it.openTime })
        assertEquals(
            listOf("symbol=KAIAUSDT&interval=1m&limit=300", "symbol=KAIAUSDT&interval=1m&limit=5"),
            asked,
        )
    }

    @Test
    fun `loads everything again after a gap`() = runTest {
        candles.follow("KAIAUSDT", "1m").first()
        newest += 100
        val next = candles.follow("KAIAUSDT", "1m").first()
        assertEquals((801L..1100L).toList(), next.map { it.openTime })
    }

    @Test
    fun `a new coin gets its first candles later`() = runTest {
        listed = false
        assertEquals(emptyList(), candles.follow("NEWUSDT", "1m").first())
        listed = true
        assertEquals(300, candles.follow("NEWUSDT", "1m").first().size)
    }

    @Test
    fun `a failure is empty, but keeps what was loaded before`() = runTest {
        works = false
        val rounds = candles.follow("KAIAUSDT", "1m").take(1).toList()
        assertEquals(emptyList(), rounds[0])
        works = true
        assertEquals(300, candles.follow("KAIAUSDT", "1m").first().size)
        works = false
        assertEquals(300, candles.saved("KAIAUSDT", "1m")?.size)
    }

    @Test
    fun `loadRange pages historical klines, caches hits, and returns empty on delisted errors`() = runTest {
        val calls = mutableListOf<String>()
        var fail = false
        val rangeCandles = Candles { path ->
            calls += path
            if (fail) throw IOException("Binance answered 400")
            val start = path.substringAfter("startTime=").substringBefore('&').toLong()
            val end = path.substringAfter("endTime=").substringBefore('&').toLong()
            val limit = path.substringAfter("limit=").toInt()
            val step = 3_600_000L
            val firstAligned = ((start + step - 1) / step) * step
            val times = mutableListOf<Long>()
            var t = firstAligned
            while (t <= end && times.size < limit) {
                times += t
                t += step
            }
            times.joinToString(",", "[", "]") { ts ->
                """[$ts,"1.0","1.2","0.9","1.1","50"]"""
            }
        }

        val start = 3_600_000L * 10
        val end = start + 3_600_000L * 1600 // spans 2 pages of 1500
        val loaded = rangeCandles.loadRange("ARCUSDT", "1h", start, end)
        assertEquals(1601, loaded.size)
        assertEquals(start, loaded.first().openTime)
        assertEquals(end, loaded.last().openTime)
        assertEquals(2, calls.size)

        // Second identical load hits cache without extra HTTP calls.
        val cached = rangeCandles.loadRange("ARCUSDT", "1h", start, end)
        assertEquals(loaded, cached)
        assertEquals(2, calls.size)

        // Purged delisted HTTP 400 returns empty cleanly.
        fail = true
        assertEquals(emptyList(), rangeCandles.loadRange("BZRXUSDT", "1h", start, start + 3_600_000L * 24))
    }

    @Test
    fun `savedAt tracks the latest successful fetch timestamp and freezes when Binance fails`() = runTest {
        var now = 10_000L
        var ok = true
        val timed = Candles(clock = { now }) {
            if (!ok) throw IOException("offline")
            """[[3600000,"1.0","1.1","0.9","1.05","25"]]"""
        }
        assertEquals(null, timed.savedAt("ARCUSDT", "1h"))
        timed.follow("ARCUSDT", "1h").first()
        assertEquals(10_000L, timed.savedAt("ARCUSDT", "1h"))

        // Failed renewal runs load(), keeps cached candles, and does not advance savedAt.
        now = 900_000L
        ok = false
        val failedPoll = launch { timed.follow("ARCUSDT", "1h").collect {} }
        runCurrent()
        advanceTimeBy(100)
        failedPoll.cancel()
        assertEquals(1, timed.saved("ARCUSDT", "1h")?.size)
        assertEquals(10_000L, timed.savedAt("ARCUSDT", "1h"))

        // Subsequent successful renewal advances savedAt to current clock.
        ok = true
        timed.follow("ARCUSDT", "1h").first()
        assertEquals(900_000L, timed.savedAt("ARCUSDT", "1h"))
    }

    @Test
    fun `encodes non-ASCII perpetual symbols in Binance kline queries`() = runTest {
        val paths = mutableListOf<String>()
        val utf8Candles = Candles { path ->
            paths += path
            """[[3600000,"1.0","1.1","0.9","1.05","25"]]"""
        }
        val loaded = utf8Candles.loadRange("龙虾USDT", "1h", 3_600_000L, 7_200_000L)
        assertEquals(1, loaded.size)
        assertEquals(
            "/fapi/v1/klines?symbol=%E9%BE%99%E8%99%BEUSDT&interval=1h&startTime=3600000&endTime=7200000&limit=1500",
            paths.single(),
        )
    }

    @Test
    fun `loadRange evicts least-recently-used entries beyond 40 cached ranges`() = runTest {
        var fetches = 0
        val lruCandles = Candles {
            fetches++
            """[[3600000,"1.0","1.1","0.9","1.05","25"]]"""
        }
        for (i in 0 until 41) {
            lruCandles.loadRange("SYM${i}USDT", "1h", 3_600_000L, 7_200_000L)
        }
        assertEquals(41, fetches)
        // SYM1..SYM40 stay cached; SYM0 was evicted.
        lruCandles.loadRange("SYM1USDT", "1h", 3_600_000L, 7_200_000L)
        assertEquals(41, fetches)
        lruCandles.loadRange("SYM0USDT", "1h", 3_600_000L, 7_200_000L)
        assertEquals(42, fetches)
    }
}
