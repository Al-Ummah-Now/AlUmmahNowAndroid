package net.alummahnow.core.bridge.studio.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.UploadState
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A picked video is copied into app storage before it uploads: the copy needs its size plus [StagingSpace.MARGIN_BYTES]
 * free, checked when the batch is queued and again before the copy, and a disk that fills during the copy leaves no
 * partial copy.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class CoreUploadQueueSpaceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val source = File(context.cacheDir, "talk.mp4")
    private val engines = mutableMapOf<String, FakeEngine>()
    private var workAsked = 0

    /** Free bytes the queue sees on the device. */
    private var free = 100_000_000_000L

    @Before fun setUp() {
        source.writeText("video")
    }

    private fun queue(openTarget: (File) -> OutputStream = { it.outputStream() }) = CoreUploadQueue(
        context = context,
        activeUserId = { "a" },
        clientFor = { error("no client") },
        repositoryFor = { error("no repository") },
        onWorkNeeded = { workAsked++ },
        newEngine = { userId, _ -> engines.getOrPut(userId) { FakeEngine() }.also { it.open() } },
        freeBytes = { free },
        openTarget = openTarget
    )

    private fun draft() = UploadDraft(source.path, "talk.mp4", 5, "video/mp4", "Talk", channelId = "c1")

    private val staged get() = File(context.filesDir, "upload-staging").listFiles().orEmpty().toList()

    /** The engine ends each upload as [state]; `process` runs until nothing is active. */
    private suspend fun CoreUploadQueue.run(state: UploadState, error: String? = null) {
        engines.getOrPut("a") { FakeEngine() }.next = state to error
        process { }
    }

    @Test
    fun `a batch that does not fit on the device is refused before anything is queued`() = runTest {
        free = StagingSpace.MARGIN_BYTES + 9
        val queue = queue()
        val refused = runCatching { queue.enqueue(listOf(draft(), draft())) }.exceptionOrNull()
        val noRoom = refused as CoreError.NotEnoughSpace
        assertEquals(2, noRoom.videos)
        assertEquals(SpaceShortfall(10 + StagingSpace.MARGIN_BYTES, StagingSpace.MARGIN_BYTES + 9), noRoom.shortfall)
        assertTrue(queue.items.value.isEmpty())
        assertFalse(queue.hasWork())
        assertEquals(emptyList<File>(), staged)
    }

    @Test
    fun `files still waiting for their copy count against the space`() = runTest {
        free = StagingSpace.MARGIN_BYTES + 7
        val queue = queue()
        queue.enqueue(listOf(draft()))
        val second = runCatching { queue.enqueue(listOf(draft())) }.exceptionOrNull()
        assertEquals(10 + StagingSpace.MARGIN_BYTES, (second as CoreError.NotEnoughSpace).shortfall.neededBytes)
        assertEquals(1, queue.items.value.size)
    }

    @Test
    fun `a file with no room when its turn comes fails with the numbers and waits for Retry`() = runTest {
        val queue = queue()
        queue.enqueue(listOf(draft()))
        // Another app filled the device after the batch was queued.
        free = 3_000
        queue.run(UploadState.DONE)
        val item = queue.items.value.single()
        assertEquals(UploadPhase.FAILED, item.phase)
        assertEquals(SpaceShortfall(5 + StagingSpace.MARGIN_BYTES, 3_000), item.noRoom)
        assertEquals(emptyList<File>(), staged)
        assertTrue(engines["a"]?.requests.orEmpty().isEmpty())
        assertFalse(queue.hasWork())

        // Space freed: Retry copies it and hands it on.
        free = 100_000_000_000L
        val asked = workAsked
        queue.retry(item.id)
        assertEquals(asked + 1, workAsked)
        assertEquals(UploadPhase.PREPARING, queue.items.value.single().phase)
        assertTrue(queue.hasWork())
        queue.run(UploadState.FAILED, "network")
        assertEquals(1, engines.getValue("a").requests.size)
        assertEquals("video", staged.single().readText())
    }

    @Test
    fun `a disk that fills during the copy leaves no partial copy and says what is free`() = runTest {
        var writes = 0
        val queue = queue(openTarget = { file ->
            object : FileOutputStream(file) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    super.write(b, off, 2)
                    writes++
                    free = 1_234
                    throw IOException("write failed: ENOSPC (No space left on device)")
                }
            }
        })
        queue.enqueue(listOf(draft()))
        queue.run(UploadState.DONE)
        assertEquals(1, writes)
        val item = queue.items.value.single()
        assertEquals(SpaceShortfall(5 + StagingSpace.MARGIN_BYTES, 1_234), item.noRoom)
        assertEquals(emptyList<File>(), staged)
    }

    @Test
    fun `another copy error is not taken for a full disk`() = runTest {
        val queue = queue(openTarget = { throw IOException("Permission denied") })
        queue.enqueue(listOf(draft()))
        queue.run(UploadState.DONE)
        assertTrue(queue.items.value.isEmpty())
        assertEquals(emptyList<File>(), staged)
    }

    @Test
    fun `removing a file that had no room drops it`() = runTest {
        val queue = queue()
        queue.enqueue(listOf(draft()))
        free = 0
        queue.run(UploadState.DONE)
        queue.remove(queue.items.value.single().id)
        assertTrue(queue.items.value.isEmpty())
        assertFalse(queue.hasWork())
    }

    @Test
    fun `a full disk is recognised under other errors`() {
        assertTrue(StagingSpace.isOutOfSpace(IOException("write failed: ENOSPC (No space left on device)")))
        assertTrue(StagingSpace.isOutOfSpace(RuntimeException("copy", IOException("No space left on device"))))
        assertFalse(StagingSpace.isOutOfSpace(IOException("EACCES (Permission denied)")))
        assertFalse(StagingSpace.isOutOfSpace(null))
        assertEquals(null, StagingSpace.shortfall(5, 5 + StagingSpace.MARGIN_BYTES))
        assertEquals(SpaceShortfall(StagingSpace.MARGIN_BYTES, 0), StagingSpace.shortfall(-1, -3))
    }
}
