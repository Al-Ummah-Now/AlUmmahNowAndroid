package net.alummahnow.viewer

import android.content.ComponentName
import android.graphics.Color
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.live.LiveChatPage
import net.alummahnow.core.bridge.live.LiveEventType
import net.alummahnow.core.bridge.live.LiveFeatures
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveState
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.player.AunPlaybackService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * One video after another without pausing, with the real playback service and real pictures: a red clip and a blue one
 * from the device itself (no network). What is seen is read from the screen.
 */
@RunWith(AndroidJUnit4::class)
class BackThenPlayAnotherDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private lateinit var session: MediaController

    @Before
    fun setUp() {
        val context = instrumentation.targetContext
        val folder = File(context.filesDir, "clips").apply { mkdirs() }
        for (name in listOf("red.m3u8", "red.ts", "blue.m3u8", "blue.ts")) {
            instrumentation.context.assets.open(name).use { from -> File(folder, name).outputStream().use(from::copyTo) }
        }
        val container = object : ViewerContainer {
            override val catalog = Clips(folder)
            override val live = NoStreams
            override val displayPrefs = DisplayPrefsStore(context)
            override val blockStore = ViewerBlockStore()
        }
        compose.runOnUiThread {
            compose.activity.setContent {
                AunTheme(mode = ThemeMode.DARK) {
                    ViewerNavHost(container, false, links, onFullscreen = {}, openInBrowser = { true })
                }
            }
        }
        session = runBlocking {
            withContext(Dispatchers.Main) {
                MediaController.Builder(context, SessionToken(context, ComponentName(context, AunPlaybackService::class.java)))
                    .buildAsync()
                    .await()
            }
        }
        // Real time from here on: a page fades into the next one while the next one already loads.
        compose.mainClock.autoAdvance = false
        pass(1_000)
    }

    @After
    fun tearDown() = compose.runOnUiThread {
        session.stop()
        session.clearMediaItems()
        session.release()
    }

    @Test
    fun backStopsTheSound() {
        open("red")
        back()
        pass(1_500)
        compose.runOnUiThread {
            assertEquals("still playing on Home", false, session.isPlaying)
            assertNull("the media notification still names it", session.currentMediaItem)
        }
    }

    @Test
    fun eachVideoShowsItsOwnPicture() {
        open("red")
        open("blue") // from the page itself: the red page fades out over it
        open("red")
        back()
        pass(200) // before the page has faded out
        open("blue")
        back()
        pass(1_500)
        open("red")
    }

    /** Opens [id] and waits until it plays; its picture must be there a while after the old page has gone. */
    private fun open(id: String) {
        // The page's own thread: the link is followed where it is sent from.
        compose.runOnUiThread { links.tryEmit(Routes.watch(id)) }
        val end = SystemClock.uptimeMillis() + WAIT_MS
        while (compose.runOnUiThread { !session.isPlaying || session.currentMediaItem?.mediaId != id }) {
            check(SystemClock.uptimeMillis() < end) { "$id does not play" }
            pass(50)
        }
        pass(2_500)
        val seen = seen()
        shot(id)
        assertEquals("the picture while $id plays", id, seen)
        compose.runOnUiThread {
            assertEquals(id, session.currentMediaItem?.mediaId)
            assertEquals(Player.STATE_READY, session.playbackState)
        }
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    /** Lets the app run for [ms]: the test's frame clock keeps step with real time. */
    private fun pass(ms: Long) {
        val end = SystemClock.uptimeMillis() + ms
        var last = SystemClock.uptimeMillis()
        while (last < end) {
            Thread.sleep(FRAME_MS)
            val now = SystemClock.uptimeMillis()
            compose.mainClock.advanceTimeBy(now - last)
            last = now
        }
    }

    /** The clip whose colour fills the upper part of the screen, where the player is. */
    private fun seen(): String {
        val shot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        // The player is 16:9 under the status bar; a point left of the middle is clear of its buttons.
        val colour = shot.getPixel(shot.width / 4, shot.height / 6)
        val (r, g, b) = Triple(Color.red(colour), Color.green(colour), Color.blue(colour))
        return when {
            r > 2 * maxOf(g, b, 40) -> "red"
            b > 2 * maxOf(r, g, 40) -> "blue"
            else -> "no picture (%06x)".format(colour and 0xffffff)
        }
    }

    private var shots = 0

    /** The whole screen, for the run's report. */
    private fun shot(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        val picture = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(folder, "one-after-another-${shots++}-$name.png").outputStream().use {
            picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private class Clips(private val folder: File) : CatalogRepository {
        private val videos = listOf("red", "blue").map {
            VideoSummary(
                id = it,
                title = LocalizedText.of("Clip $it"),
                thumbnailUrl = null,
                durationSeconds = 40L,
                views = 1L,
                channelId = "ch-$it",
                channelName = "Channel $it",
                publishedAt = null,
                category = null
            )
        }

        override suspend fun homeRails() = listOf(Rail(RailKind.RECENT, videos))
        override suspend fun video(id: String) = VideoDetail(
            summary = videos.firstOrNull { it.id == id } ?: throw CoreError.NotFound(id),
            description = LocalizedText.of(""),
            playUrl = File(folder, "$id.m3u8").toURI().toString(),
            availableResolutions = emptyList(),
            chapters = emptyList(),
            subtitles = emptyList(),
            likes = 0,
            tags = emptyList(),
            isLive = false,
            isReady = true
        )
        override suspend fun related(video: VideoDetail, limit: Int) = videos.filterNot { it.id == video.id }
        override suspend fun search(query: String, limit: Int) = emptyList<VideoSummary>()
    }

    private object NoStreams : LiveRepository {
        override suspend fun features() = LiveFeatures(chat = false, premieres = false, events = false)
        override suspend fun streams(status: LiveStatus, event: LiveEventType?) = emptyList<LiveStream>()
        override suspend fun stream(id: String): LiveStream = throw CoreError.NotFound(id)
        override suspend fun state(id: String): LiveState = throw CoreError.NotFound(id)
        override suspend fun chat(id: String) = LiveChatPage(emptyList())
        override suspend fun chatReplay(id: String, fromMs: Long, toMs: Long) = LiveChatPage(emptyList())
        override suspend fun beat(id: String, viewerId: String, leaving: Boolean): Long? = null
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val FRAME_MS = 16L
    }
}
