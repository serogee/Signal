package io.github.serogee.signal.ui.coins

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PanelStateTest {
    private val middle = 302f

    @Test
    fun `where a pull from the preview ends`() {
        assertEquals(Place.PREVIEW, nextPlace(Place.PREVIEW, middle - 80, 0f, middle))
        assertEquals(Place.FULL, nextPlace(Place.PREVIEW, middle - 100, 0f, middle))
        assertEquals(Place.FULL, nextPlace(Place.PREVIEW, middle - 20, -400f, middle))
        assertEquals(Place.PREVIEW, nextPlace(Place.PREVIEW, middle + 100, 0f, middle))
        assertEquals(Place.CLOSED, nextPlace(Place.PREVIEW, middle + 120, 0f, middle))
        assertEquals(Place.CLOSED, nextPlace(Place.PREVIEW, middle + 20, 500f, middle))
        // Pulled far enough, but thrown back.
        assertEquals(Place.PREVIEW, nextPlace(Place.PREVIEW, middle - 100, 400f, middle))
    }

    @Test
    fun `a pull from the full view only goes to the preview`() {
        assertEquals(Place.FULL, nextPlace(Place.FULL, 100f, 0f, middle))
        assertEquals(Place.PREVIEW, nextPlace(Place.FULL, 120f, 0f, middle))
        assertEquals(Place.PREVIEW, nextPlace(Place.FULL, 10f, 400f, middle))
        assertEquals(Place.PREVIEW, nextPlace(Place.FULL, 600f, 2000f, middle))
        assertEquals(Place.FULL, nextPlace(Place.FULL, 120f, -400f, middle))
    }

    @Test
    fun `the spring rests at its goal at every frame rate`() {
        for (frames in listOf(60, 120)) {
            var step = SpringStep(middle, -900f)
            repeat(frames * 3 / 2) { step = springStep(step.y, step.velocity, 0f, 1f / frames, soft = false) }
            assertTrue(abs(step.y) < 0.4f && abs(step.velocity) < 12f, "$frames: ${step.y} at ${step.velocity}")
        }
    }
}
