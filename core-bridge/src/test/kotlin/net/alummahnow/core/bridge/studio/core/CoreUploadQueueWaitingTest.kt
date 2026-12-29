package net.alummahnow.core.bridge.studio.core

import android.content.Context
import android.net.Network
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.UploadInfo
import net.alummahnow.core.UploadState
import net.alummahnow.core.UploadWait
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadStop
import net.alummahnow.core.bridge.studio.UploadWaiting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

/** Uploads that wait: for the internet, the person, or a file that is gone. None of them ends because of a break. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class CoreUploadQueueWaitingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val source = File(context.cacheDir, "talk.mp4")
    private val engine = FakeEngine()
    private val staged get() = File(context.filesDir, "upload-staging").listFiles().orEmpty().toList()
    private var workAsked = 0
    private var workLeft = 0
    private var clock = 1_000_000_000_000L

    @Before fun setUp() {
        source.writeText("video")
        context.setOnline(true)
    }

    private fun queue(runs: Boolean = true, repository: StudioRepository? = null) = CoreUploadQueue(
        context = context,
        activeUserId = { "a" },
        clientFor = { error("no client") },
        repositoryFor = { requireNotNull(repository) },
        onWorkNeeded = { workAsked++ },
        onWorkLeft = { workLeft++ },
        newEngine = { _, _ -> engine.also { it.open() } },
        transfersAllowed = { runs },
        freeBytes = { Long.MAX_VALUE / 2 },
        now = { clock }
    )

    private fun draft(playlists: List<String> = emptyList()) =
        UploadDraft(source.path, "talk.mp4", 5, "video/mp4", "Talk", channelId = "c1", playlistIds = playlists)

    private fun info(state: UploadState, change: UploadInfo.() -> UploadInfo = { this }): UploadInfo {
        val e = FakeEngine()
        e.next = state to "network error: gone"
        val id = e.enqueue(
            net.alummahnow.core.UploadRequest(
                filePath = "x", title = "Talk", description = null, mimeType = null, channelId = null, isPublic = false,
                tags = null, category = null, titleLocalized = emptyMap(), descriptionLocalized = emptyMap(), priority = 0,
                visibility = null, reuploadVideoId = null
            )
        )
        return requireNotNull(e.get(id)).change()
    }

    @Test
    fun `a break is a wait and no error, whatever the core remembers of it`() {
        val item = info(UploadState.WAITING) { copy(waitingFor = UploadWait.INTERNET, sentBytes = 2u) }.toItem(clock)
        assertEquals(UploadPhase.WAITING, item.phase)
        assertEquals(UploadWaiting.INTERNET, item.waiting)
        assertNull(item.error)
        assertEquals(2, item.sentBytes)
        assertFalse(item.rests)
        assertEquals("network error: gone", info(UploadState.FAILED).toItem(clock).error)
    }

    @Test
    fun `with internet, an upload the system has not started yet waits its turn`() {
        val waiting = info(UploadState.WAITING) { copy(waitingFor = UploadWait.INTERNET) }
        assertEquals(UploadPhase.QUEUED, waiting.toItem(clock, runs = false).phase)
    }

    @Test
    fun `short waits for the server are not worth a word, long ones say when`() {
        fun at(ms: Long) = info(UploadState.WAITING) { copy(waitingFor = UploadWait.SERVER, retryAtMs = clock + ms) }.toItem(clock)
        assertEquals(UploadPhase.UPLOADING, at(60_000).phase)
        val long = at(5 * 3_600_000)
        assertEquals(UploadWaiting.LATER, long.waiting)
        assertEquals(clock + 5 * 3_600_000, long.retryAtMs)
        assertTrue(long.rests)
    }

    @Test
    fun `each refusal has its reason`() {
        assertEquals(UploadStop.TERMS, uploadStop("forbidden", "terms_required", false))
        assertEquals(UploadStop.ACCOUNT, uploadStop("forbidden", "uploads_by_invitation", false))
        assertEquals(UploadStop.TOO_LARGE, uploadStop("http", "upload_too_large", false))
        assertEquals(UploadStop.PLAN, uploadStop("http", "upgrade_required", false))
        assertEquals(UploadStop.DELETED, uploadStop("not_found", null, true))
        assertNull(uploadStop("not_found", null, false))
        assertEquals(UploadStop.FILE_GONE, uploadStop("invalid_input", "source_missing", true))
        assertNull(uploadStop("network", null, true))
    }

    @Test
    fun `the work stays while an upload waits for the internet and goes on when it is back`() = runTest {
        val queue = queue()
        queue.enqueue(listOf(draft()))
        engine.next = UploadState.WAITING to "network error: gone"
        var rounds = 0
        queue.process {
            when (++rounds) {
                1 -> engine.change("up-1") { copy(waitingFor = UploadWait.INTERNET) }
                50 -> engine.finishAll("v1")
            }
        }
        assertTrue("$rounds rounds", rounds >= 50)
        assertEquals(UploadPhase.DONE, queue.items.value.single().phase)
        assertTrue(staged.isEmpty())
    }

    @Test
    fun `the work ends when only a sign-in is missing, keeps the file, and begins again after it`() = runTest {
        val queue = queue()
        queue.enqueue(listOf(draft()))
        engine.next = UploadState.WAITING to "unauthorized"
        queue.process { engine.change("up-1") { copy(waitingFor = UploadWait.SIGN_IN) } }
        val item = queue.items.value.single()
        assertEquals(UploadWaiting.SIGN_IN, item.waiting)
        assertEquals("video", staged.single().readText())
        assertFalse("no work for every start of the app", queue.hasWork())

        engine.onPoke = { engine.set("up-1", UploadState.UPLOADING) }
        queue.goOn()
        assertEquals(1, workLeft)
        assertTrue(queue.hasWork())
    }

    @Test
    fun `without internet the first in line waits for it and the next for its turn`() = runTest {
        val queue = queue(runs = false)
        queue.enqueue(listOf(draft(), draft()))
        engine.next = UploadState.QUEUED to null
        var rounds = 0
        queue.process {
            when (++rounds) {
                1 -> context.setOnline(false)
                2 -> assertEquals(listOf(UploadPhase.WAITING, UploadPhase.QUEUED), it.map { i -> i.phase })
                3 -> engine.finishAll()
            }
        }
    }

    @Test
    fun `it says that it goes on after a pause until more is saved`() = runTest {
        val queue = queue()
        queue.enqueue(listOf(draft()))
        engine.next = UploadState.PAUSED to null
        queue.process { }
        engine.change("up-1") { copy(sentBytes = 2u) }
        queue.refresh()
        queue.resume("up-1")
        assertTrue(queue.items.value.single().resumed)
        assertTrue(queue.refresh().single().resumed)
        engine.change("up-1") { copy(sentBytes = 3u) }
        assertFalse(queue.refresh().single().resumed)
        assertFalse(queue.refresh().single().resumed)
    }

    @Test
    fun `a picked file that is gone stays in the queue until it is chosen again`() = runTest {
        val queue = queue()
        queue.enqueue(listOf(draft()))
        source.delete()
        queue.process { }
        val item = queue.items.value.single()
        assertEquals(UploadStop.FILE_GONE, item.stop)
        assertTrue(staged.isEmpty())
        assertFalse(queue.hasWork())

        val again = File(context.cacheDir, "again.mp4").apply { writeText("video") }
        val asked = workAsked
        assertTrue(queue.chooseFile(item.id, again.path, again.name, 5))
        assertEquals(asked + 1, workAsked)
        engine.next = UploadState.DONE to null
        queue.process { }
        assertEquals("the engine compares the name of the file that was chosen", "again.mp4", engine.requests.single().fileName)
    }

    @Test
    fun `the engine is told the picked and the kept name, and gets a copy with another`() = runTest {
        val queue = queue()
        queue.enqueue(listOf(draft().copy(reuploadVideoId = "v9", reuploadFileName = "khutbah.mp4")))
        engine.next = UploadState.PAUSED to null
        queue.process { }
        val request = engine.requests.single()
        assertEquals("talk.mp4", request.fileName)
        assertEquals("khutbah.mp4", request.reuploadFileName)
        assertNotEquals("talk.mp4", File(request.filePath).name)
    }

    @Test
    fun `an upload whose copy is gone goes on with the same video only`() = runTest {
        val queue = queue()
        queue.enqueue(listOf(draft()))
        engine.next = UploadState.FAILED to "gone"
        queue.process { }
        staged.single().delete()
        engine.change("up-1") { copy(lastErrorCode = "source_missing") }
        assertEquals(UploadStop.FILE_GONE, queue.refresh().single().stop)

        val other = File(context.cacheDir, "other.mp4").apply { writeText("other") }
        assertFalse(queue.chooseFile("up-1", other.path, other.name, 5))
        assertTrue(staged.isEmpty())
        assertTrue(queue.chooseFile("up-1", source.path, source.name, 5))
        assertEquals("video", staged.single().readText())
        assertTrue("choose up-1" in engine.actions)
        engine.finishAll()
        queue.process { }
        assertTrue("the new copy is deleted at the end", staged.isEmpty())
    }

    @Test
    fun `settings after the upload wait for the internet and are sent once it is back`() = runTest {
        var tries = 0
        val unused = Proxy.newProxyInstance(
            StudioRepository::class.java.classLoader,
            arrayOf(StudioRepository::class.java)
        ) { _, method, _ -> error("unused: ${method.name}") } as StudioRepository
        // Not thrown by the proxy: Java would wrap it.
        val repository = object : StudioRepository by unused {
            override suspend fun addToPlaylists(videoId: String, channelId: String, playlistIds: List<String>, orderKey: String) {
                if (++tries < 4) throw CoreError.Network(IOException("offline"))
            }
        }
        val queue = queue(repository = repository)
        queue.enqueue(listOf(draft(listOf("p1"))))
        engine.next = UploadState.UPLOADING to null
        var rounds = 0
        queue.process {
            if (++rounds == 2) engine.finishAll("v1")
            clock += 1_000
        }
        assertEquals(4, tries)
        assertFalse(queue.hasWork())
    }

    @Test
    fun `a move to another network and the return of the internet are told apart`() {
        val told = mutableListOf<String>()
        val watch = DefaultNetworkWatch(onMoved = { told += "moved" }, onBack = { told += "back" })
        val works = ShadowNetworkCapabilities.newInstance().also {
            shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        val (wifi, mobile) = network(1) to network(2)
        watch.onAvailable(wifi)
        watch.onCapabilitiesChanged(wifi, works)
        watch.onCapabilitiesChanged(wifi, works)
        assertEquals(listOf("back"), told)
        watch.onAvailable(mobile)
        watch.onCapabilitiesChanged(mobile, works)
        assertEquals(listOf("back", "moved", "back"), told)
        watch.onLost(mobile)
        watch.onAvailable(mobile)
        watch.onCapabilitiesChanged(mobile, works)
        assertEquals(listOf("back", "moved", "back", "back"), told)
    }

    private fun network(id: Int): Network = ShadowNetwork.newInstance(id)
}
