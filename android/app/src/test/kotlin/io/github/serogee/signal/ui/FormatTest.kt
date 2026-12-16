package io.github.serogee.signal.ui

import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FormatTest {
    private val zone = ZoneId.of("Asia/Manila")
    private val now = Instant.parse("2026-12-16T06:41:00Z").toEpochMilli()

    @Test
    fun `prices keep the digits of the coin`() {
        assertEquals("0.02517", price(0.02517, 5))
        assertEquals("2.4180", price(2.418, 4))
        assertEquals("0.00000712", price(7.12e-6, 8))
        assertEquals("64250", price(64250.0, 0))
    }

    @Test
    fun `shares have a real minus sign`() {
        assertEquals("−12.4%", percent(-0.1243))
        assertEquals("+1.3%", percent(0.0125))
        assertEquals("0.0%", percent(-0.0001))
        assertEquals("0.55%", percent(0.0055, 2, plus = false))
    }

    @Test
    fun `large amounts are short`() {
        assertEquals("$164M", millions(164.2e6))
        assertEquals("$1.0B", millions(999.6e6))
        assertEquals("$12.3B", millions(12.34e9))
    }

    @Test
    fun `times and days follow the phone`() {
        assertEquals("2:41 PM", timeOf(now, zone))
        assertEquals("Today", dayOf(now - 10 * 3_600_000, now, zone))
        assertEquals("Yesterday", dayOf(now - 15 * 3_600_000, now, zone))
        assertEquals("Dec 13", dayOf(now - 3 * 86_400_000, now, zone))
    }

    @Test
    fun `symbols are written in full`() {
        assertEquals("KAIAUSDT.P", symbolText("KAIAUSDT").text)
    }

    @Test
    fun `the server is offline after 3 minutes without a check`() {
        assertFalse(isOffline(now - 3 * 60_000, now))
        assertTrue(isOffline(now - 3 * 60_000 - 1, now))
    }
}
