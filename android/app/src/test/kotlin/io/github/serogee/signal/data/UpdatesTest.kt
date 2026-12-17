package io.github.serogee.signal.data

import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UpdatesTest {
    private val newer = Release("0.2.0", 200)

    private class FakeSource(var release: Release?) : UpdateSource {
        var broken = false
        var asked = 0
        val file = CompletableDeferred<File>()

        override suspend fun latest(): Release? {
            asked++
            if (broken) throw IOException("No internet")
            return release
        }

        override suspend fun download(release: Release, onPercent: (Int) -> Unit): File {
            onPercent(40)
            return file.await()
        }
    }

    private fun updates(source: UpdateSource, version: String = "0.1.0") =
        Updates(version, CoroutineScope(Dispatchers.Unconfined), source)

    @Test
    fun `versions are numbers and not text`() {
        assertEquals(Release("0.1.0", 100), releaseOf("v0.1.0"))
        assertEquals(Release("1.10.3", 11_003), releaseOf("1.10.3"))
        for (text in listOf("", "1.0", "v1.2.3-beta", "1.2.300", "latest")) assertNull(releaseOf(text), text)
    }

    @Test
    fun `a release counts only with the file of this app`() {
        fun json(tag: String, file: String) = """{"tag_name":"$tag","assets":[{"name":"notes.txt"},{"name":"$file"}]}"""
        val release = releaseOfJson(json("v0.2.0", "v-signal-0.2.0.apk"))
        assertEquals(newer, release)
        assertEquals("https://github.com/serogee/Signal/releases/download/v0.2.0/v-signal-0.2.0.apk", release?.url)
        assertNull(releaseOfJson(json("v0.2.0", "v-signal-0.1.0.apk")))
        assertNull(releaseOfJson(json("test", "v-signal-0.2.0.apk")))
    }

    @Test
    fun `only a newer release is offered`() {
        for (release in listOf(null, Release("0.1.0", 100), Release("0.0.9", 9))) {
            val updates = updates(FakeSource(release))
            updates.check()
            assertEquals(UpdateState.UpToDate, updates.state)
            updates.forgetUpToDate()
            assertEquals(UpdateState.Idle, updates.state)
        }
        val updates = updates(FakeSource(newer))
        updates.check()
        assertEquals(UpdateState.Found(newer), updates.state)
    }

    @Test
    fun `a download shows how far it is, and a second press does nothing`() {
        val source = FakeSource(newer)
        val updates = updates(source)
        updates.get(newer)
        assertEquals(UpdateState.Downloading(40), updates.state)
        updates.check()
        assertEquals(0, source.asked)
        source.file.complete(File("new.apk"))
        assertEquals(UpdateState.Ready(File("new.apk")), updates.state)
    }

    @Test
    fun `it can be tried again without internet or after a bad file`() {
        val source = FakeSource(newer).apply { broken = true }
        val updates = updates(source)
        updates.check()
        assertEquals(UpdateState.Failed, updates.state)
        source.broken = false
        updates.check()
        updates.get(newer)
        source.file.completeExceptionally(IOException("The file has another signing key"))
        assertEquals(UpdateState.Failed, updates.state)
    }
}
