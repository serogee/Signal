package io.github.serogee.signal.data

import io.github.serogee.signal.data.ScanProgress.State
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class RescanTest {
    private class FakeSource : ScanSource {
        override var isOnline = true
        override val progress = MutableStateFlow(ScanProgress(5, State.DONE, 0, 0))
        var before: BeforeScan? = BeforeScan(System.currentTimeMillis(), 5)
        var silent = false
        var requests = 0

        override suspend fun before() = if (silent) awaitCancellation() else before
        override fun request() {
            requests++
        }
    }

    private val source = FakeSource()

    private fun TestScope.start() = Rescan(backgroundScope, source).also {
        it.start()
        runCurrent()
    }

    private fun TestScope.answer(state: State, done: Int = 0, total: Int = 0) {
        source.progress.value = ScanProgress(6, state, done, total)
        runCurrent()
    }

    @Test
    fun `follows the server to the new list`() = runTest {
        val rescan = start()
        assertEquals(RescanState.Asking, rescan.state)
        answer(State.SCANNING)
        assertEquals(RescanState.Asking, rescan.state)
        answer(State.SCANNING, 137, 548)
        assertEquals(RescanState.Scanning(0.25f), rescan.state)
        rescan.start()
        assertEquals(1, source.requests)
        answer(State.DONE)
        assertEquals(RescanState.Done, rescan.state)
        advanceTimeBy(2_001)
        assertEquals(RescanState.Idle, rescan.state)
    }

    @Test
    fun `says at once what is wrong, and asks for nothing`() = runTest {
        source.isOnline = false
        assertEquals(RescanState.Failed("No internet"), start().state)
        source.isOnline = true
        source.before = null
        assertEquals(RescanState.Failed("No internet"), start().state)
        source.before = BeforeScan(System.currentTimeMillis() - 4 * 60_000, 5)
        val rescan = start()
        assertEquals(RescanState.Failed("Server offline"), rescan.state)
        assertEquals(0, currentTime)
        assertEquals(0, source.requests)
        // Another press does not have to wait for the words to go away.
        source.before = BeforeScan(System.currentTimeMillis(), 5)
        rescan.start()
        runCurrent()
        assertEquals(RescanState.Asking, rescan.state)
        assertEquals(1, source.requests)
    }

    @Test
    fun `waits 10 seconds for an answer, and longer between two`() = runTest {
        val rescan = start()
        advanceTimeBy(9_900)
        assertEquals(RescanState.Asking, rescan.state)
        advanceTimeBy(200)
        assertEquals(RescanState.Failed("Server offline"), rescan.state)
        advanceTimeBy(10_001)
        assertEquals(RescanState.Idle, rescan.state)

        val stuck = start()
        answer(State.SCANNING, 100, 548)
        advanceTimeBy(60_000)
        assertEquals(RescanState.Scanning(100f / 548), stuck.state)
        source.isOnline = false
        advanceTimeBy(30_100)
        assertEquals(RescanState.Failed("No internet"), stuck.state)
    }

    @Test
    fun `Firebase that does not answer counts as no internet`() = runTest {
        source.silent = true
        val rescan = start()
        advanceTimeBy(10_100)
        assertEquals(RescanState.Failed("No internet"), rescan.state)
    }

    @Test
    fun `Binance can fail on the way`() = runTest {
        val rescan = start()
        answer(State.SCANNING, 100, 548)
        answer(State.FAILED)
        assertEquals(RescanState.Failed("Binance did not answer"), rescan.state)
    }
}
