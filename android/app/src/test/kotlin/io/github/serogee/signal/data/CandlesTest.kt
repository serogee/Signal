package io.github.serogee.signal.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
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
}
