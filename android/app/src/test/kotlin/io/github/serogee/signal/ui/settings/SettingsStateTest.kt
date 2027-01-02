package io.github.serogee.signal.ui.settings

import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Settings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    @Test
    fun `bot emergency disable preserves existing settings and flushNow commits pending balance immediately`() = runTest {
        val fullSaves = mutableListOf<BrktBotSettings>()
        val emergencyDisables = mutableListOf<BrktBotSettings>()
        val state = BrktBotSettingsState(
            scope = this,
            save = { fullSaves += it },
            emergencyDisable = { emergencyDisables += it },
        )
        val initial = BrktBotSettings(
            enabled = true,
            mode = BotMode.LIVE,
            leverage = 3,
            demoStartingUsdt = 250.0,
            syncStrategy = false,
        )
        state.onRead(Read(initial))

        // Debounced starting balance edit is flushed immediately before RESET_DEMO
        state.change { it.copy(demoStartingUsdt = 500.0) }
        assertEquals(emptyList(), fullSaves)
        state.flushNow()
        assertEquals(listOf(initial.copy(demoStartingUsdt = 500.0)), fullSaves)
        // Advancing past debounce does not double-save
        advanceTimeBy(5_000)
        assertEquals(1, fullSaves.size)

        // Emergency turn-off passes preserved settings (enabled = false), never default BrktBotSettings()
        state.turnOffNow()
        assertEquals(listOf(initial.copy(demoStartingUsdt = 500.0, enabled = false)), emergencyDisables)
        assertFalse(state.value!!.enabled)
        assertEquals(BotMode.LIVE, state.value!!.mode)
        assertEquals(3, state.value!!.leverage)
        assertEquals(500.0, state.value!!.demoStartingUsdt, 0.001)
    }

    @Test
    fun `flushAndAwait waits for in-flight save and turnOffNow prevents stale delayed saves`() = runTest {
        val written = mutableListOf<BrktBotSettings>()
        val gate = CompletableDeferred<Unit>()
        val emergencyDisables = mutableListOf<BrktBotSettings>()
        val state = BrktBotSettingsState(
            scope = this,
            save = {},
            emergencyDisable = { emergencyDisables += it },
            saveAwait = { s ->
                written += s
                gate.await()
                true
            },
        )
        val initial = BrktBotSettings(enabled = true, mode = BotMode.LIVE, demoStartingUsdt = 100.0)
        state.onRead(Read(initial))

        state.change { it.copy(demoStartingUsdt = 250.0) }
        var flushed = false
        val waiter = launch {
            assertEquals(true, state.flushAndAwait())
            flushed = true
        }
        runCurrent()
        assertEquals(1, written.size)
        assertEquals(250.0, written.single().demoStartingUsdt, 0.001)
        assertFalse(flushed)
        gate.complete(Unit)
        waiter.join()
        assertEquals(true, flushed)

        // Pending debounced edit cancelled by turnOffNow never fires a later set(enabled = true).
        state.change { it.copy(demoStartingUsdt = 300.0) }
        state.turnOffNow()
        advanceTimeBy(5_000)
        assertEquals(1, written.size)
        assertEquals(1, emergencyDisables.size)
        assertFalse(emergencyDisables.single().enabled)
    }

    @Test
    fun `saveImmediately returns false before settings load and flushAndAwait distinguishes explicit failure from offline timeout`() = runTest {
        var nextSaveOk = false
        val slowGate = CompletableDeferred<Unit>()
        var blockOnGate = false
        val state = BrktBotSettingsState(
            scope = this,
            save = {},
            saveAwait = {
                if (blockOnGate) slowGate.await()
                nextSaveOk
            },
        )

        // Before initial settings load, saveImmediately returns false so UNLOCK does not fire blindly.
        assertFalse(state.saveImmediately { it.copy(lockOnFailingHealth = false) })

        state.onRead(Read(BrktBotSettings(enabled = true, mode = BotMode.LIVE, lockOnFailingHealth = true)))

        // Explicit Firestore failure makes flushAndAwait return false.
        assertEquals(true, state.saveImmediately { it.copy(lockOnFailingHealth = false) })
        assertFalse(state.flushAndAwait())

        // Offline write that hangs past timeout returns true (queued locally in Firestore SDK).
        blockOnGate = true
        nextSaveOk = true
        assertEquals(true, state.saveImmediately { it.copy(lockOnFailingHealth = false) })
        assertEquals(true, state.flushAndAwait())
        slowGate.complete(Unit)
    }

    @Test
    fun `overlapping saves do not clobber newer flushAndAwait and consumed failure does not brick later flushes`() = runTest {
        val gate1 = CompletableDeferred<Boolean>()
        val gate2 = CompletableDeferred<Boolean>()
        var call = 0
        val state = BrktBotSettingsState(
            scope = this,
            save = {},
            saveAwait = {
                call++
                if (call == 1) gate1.await() else gate2.await()
            },
        )
        state.onRead(Read(BrktBotSettings(enabled = true, mode = BotMode.LIVE, lockOnFailingHealth = true)))

        // Start slow save #1, then immediately overlap with save #2.
        state.change { it.copy(leverage = 3) }
        state.flushNow()
        assertEquals(true, state.saveImmediately { it.copy(lockOnFailingHealth = false) })

        // Save #2 fails while save #1 later succeeds: flushAndAwait must observe save #2's false result!
        gate2.complete(false)
        gate1.complete(true)
        assertFalse(state.flushAndAwait())

        // Consumed failure must NOT permanently brick a later no-draft flushAndAwait (e.g. Reset Demo).
        assertEquals(true, state.flushAndAwait())
    }

    @Test
    fun `stale unrelated failed save does not drop Reset Demo while active or newly flushed failures still gate`() = runTest {
        var nextOk = false
        val gate = CompletableDeferred<Boolean>()
        var useGate = false
        val state = BrktBotSettingsState(
            scope = this,
            save = {},
            saveAwait = {
                if (useGate) gate.await() else nextOk
            },
        )
        state.onRead(Read(BrktBotSettings(enabled = true, mode = BotMode.DEMO, demoStartingUsdt = 100.0)))

        // An earlier unrelated write fails synchronously (e.g. toggle 10 minutes earlier).
        assertEquals(true, state.saveImmediately { it.copy(leverage = 3) })

        // Reset Demo (onlyActiveOrPending = true) with no pending edit ignores the stale completed failure.
        assertEquals(true, state.flushAndAwait(onlyActiveOrPending = true))

        // A pending balance edit that fails on flush STILL returns false!
        state.change { it.copy(demoStartingUsdt = 250.0) }
        assertFalse(state.flushAndAwait(onlyActiveOrPending = true))

        // An actively in-flight debounced save that fails STILL returns false!
        useGate = true
        state.change { it.copy(demoStartingUsdt = 300.0) }
        state.flushNow()
        var resetOk: Boolean? = null
        val waiter = launch { resetOk = state.flushAndAwait(onlyActiveOrPending = true) }
        runCurrent()
        gate.complete(false)
        waiter.join()
        assertEquals(false, resetOk)

        // saveImmediatelyAndAwait observes its own synchronous false and async true directly.
        useGate = false
        nextOk = false
        assertFalse(state.saveImmediatelyAndAwait { it.copy(lockOnFailingHealth = false) })
        nextOk = true
        assertEquals(true, state.saveImmediatelyAndAwait { it.copy(lockOnFailingHealth = false) })
    }
}
