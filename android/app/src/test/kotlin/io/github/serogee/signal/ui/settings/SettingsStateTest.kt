package io.github.serogee.signal.ui.settings

import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Settings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsStateTest {
    private val saved = mutableListOf<Settings>()

    @Test
    fun `nothing changes before the settings were read`() = runTest {
        val state = SettingsState(this) { saved += it }
        state.change { it.copy(risk = 1.0) }
        assertNull(state.value)
        advanceTimeBy(5_000)
        assertEquals(emptyList(), saved)
    }

    @Test
    fun `quick changes are saved once`() = runTest {
        val state = SettingsState(this) { saved += it }
        state.onRead(Read(null))
        repeat(3) { state.change { it.copy(expiryMinutes = it.expiryMinutes + 1) } }
        state.change { it.copy(muted = setOf("WIFUSDT")) }
        assertEquals(5, state.value?.expiryMinutes)
        assertEquals(emptyList(), saved)
        advanceTimeBy(5_000)
        assertEquals(listOf(Settings(expiryMinutes = 5, muted = setOf("WIFUSDT"))), saved)
        assertEquals(saved.single(), state.value)
    }

    @Test
    fun `a change on the server shows`() = runTest {
        val state = SettingsState(this) { saved += it }
        state.onRead(Read(Settings(risk = 2.0)))
        assertEquals(2.0, state.value?.risk)
    }
}
