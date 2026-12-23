package io.github.serogee.signal.data

import io.github.serogee.signal.ui.shouldDismissSheet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveFundingTest {
    private val now = 1_766_049_240_000L

    @Test
    fun `heavy adverse short funding formats carry, signals 55 pct hist WR on Brkt2, and uses yellow not red`() {
        val funding = LiveFunding(rate = -0.0176, intervalHours = 1, nextTime = now + 24 * 60_000L)
        val brkt = funding.toDisplay(side = Side.SHORT, slPct = 0.12, now = now)
        assertEquals("-1.76%/1h", brkt.rateText)
        assertEquals("~-42.2%/d", brkt.dailyText)
        assertEquals("24m", brkt.countdownText)
        assertEquals("~Short -3.52R/d", brkt.carryText)
        assertEquals("High funding (55% hist WR)", brkt.brktSignalText)
        assertTrue(brkt.brktSignalPositive)
        assertEquals(FundingTone.HEAVY_PAYING, brkt.tone)

        // Same funding on V5 with 4% SL gives -10.56R/d carry and no Daily word.
        val v5 = funding.toDisplay(side = Side.SHORT, slPct = 0.04, now = now)
        assertEquals("~-42.2%/d", v5.dailyText)
        assertEquals("~Short -10.56R/d", v5.carryText)
        assertEquals(FundingTone.HEAVY_PAYING, v5.tone)
    }

    @Test
    fun `mild adverse, earning, and waiting funding follow exact empirical buckets`() {
        val mild = LiveFunding(rate = -0.0014, intervalHours = 4, nextTime = now + 72 * 60_000L)
            .toDisplay(side = Side.SHORT, slPct = 0.08, now = now)
        assertEquals("-0.14%/4h", mild.rateText)
        assertEquals("~-0.84%/d", mild.dailyText)
        assertEquals("1h 12m", mild.countdownText)
        assertEquals("High funding (44% hist WR)", mild.brktSignalText)
        assertTrue(mild.brktSignalPositive)
        assertEquals(FundingTone.MILD_PAYING, mild.tone)

        // Long earns when funding is negative.
        val earningLong = LiveFunding(rate = -0.0014, intervalHours = 4, nextTime = now + 192 * 60_000L)
            .toDisplay(side = Side.LONG, slPct = 0.04, now = now)
        assertEquals("3h 12m", earningLong.countdownText)
        assertEquals("~Long +0.21R/d", earningLong.carryText)
        assertEquals("Normal", earningLong.brktSignalText)
        assertFalse(earningLong.brktSignalPositive)
        assertEquals(FundingTone.EARNING, earningLong.tone)

        // Waiting coin (no side) shows daily rate carry and Normal signal.
        val waiting = LiveFunding(rate = 0.0001, intervalHours = 8, nextTime = now + 30_000L)
            .toDisplay(side = null, slPct = null, now = now)
        assertEquals("+0.01%/8h", waiting.rateText)
        assertEquals("<1m", waiting.countdownText)
        assertEquals("+0.03%/d", waiting.carryText)
        assertEquals("Normal", waiting.brktSignalText)
        assertEquals(FundingTone.NORMAL, waiting.tone)
    }

    @Test
    fun `drag dismiss sheet threshold checks 30 pct height or 900 dp per second downward flick`() {
        val density = 3f
        val sheetHeight = 900f
        assertFalse(shouldDismissSheet(offsetPx = 200f, sheetHeightPx = sheetHeight, velocityPxPerSec = 0f, density = density))
        assertTrue(shouldDismissSheet(offsetPx = 280f, sheetHeightPx = sheetHeight, velocityPxPerSec = 0f, density = density))
        assertTrue(shouldDismissSheet(offsetPx = 10f, sheetHeightPx = sheetHeight, velocityPxPerSec = 950f * density, density = density))
        assertFalse(shouldDismissSheet(offsetPx = 10f, sheetHeightPx = sheetHeight, velocityPxPerSec = -1200f * density, density = density))
    }
}
