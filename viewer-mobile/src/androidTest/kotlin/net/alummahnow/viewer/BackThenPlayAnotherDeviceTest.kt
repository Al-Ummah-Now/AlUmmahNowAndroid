package net.alummahnow.viewer

import android.content.ComponentName
import android.graphics.Color
import android.os.SystemClock
import android.view.SurfaceView
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import kotlin.concurrent.thread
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
import net.alummahnow.core.bridge.live.LiveKind
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveState
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.player.AunPlaybackService
import net.alummahnow.player.MediaItems
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private lateinit var stream: SlidingStream

    @Before
    fun setUp() {
        val context = instrumentation.targetContext
        val folder = File(context.filesDir, "clips").apply { mkdirs() }
        for (name in listOf("red.m3u8", "red.ts", "blue.m3u8", "blue.ts")) {
            instrumentation.context.assets.open(name).use { from -> File(folder, name).outputStream().use(from::copyTo) }
        }
        stream = SlidingStream(folder)
        val container = object : ViewerContainer {
            override val catalog = Clips(folder)
            override val live = OneStream(stream)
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
    fun tearDown() {
        stream.end()
        compose.runOnUiThread {
            session.stop()
            session.clearMediaItems()
            session.release()
        }
    }

    /** Longer on the channel's page than the stream can be wound back: the place it was left at is gone. */
    @Test
    fun backToAStreamAfterItsWindowHasPassed() {
        follow(Routes.live("s-1"))
        waitForPlay("the stream")
        pass(3_000)
        follow(Routes.channel("ch-1"))
        pass(1_000)
        stream.skip(20)
        pass(10_000) // the player reads the list again while it waits
        back()
        waitForPlay("the stream again")
        pass(15_000) // longer than what it had buffered before
        shot("live-again")
        compose.runOnUiThread {
            assertNull(session.playerError)
            assertEquals("still playing", true, session.isPlaying)
        }
    }

    private fun follow(route: String) = compose.runOnUiThread { links.tryEmit(route) }

    private fun waitForPlay(what: String) {
        val end = SystemClock.uptimeMillis() + WAIT_MS
        while (compose.runOnUiThread { !session.isPlaying }) {
            check(SystemClock.uptimeMillis() < end) {
                "$what does not play: " + compose.runOnUiThread { "state ${session.playbackState}, ${session.playerError?.errorCodeName}" }
            }
            pass(50)
        }
    }

    /** From Android itself, as a headset's comes. */
    @Test
    fun theStopKeyStops() {
        open("red")
        instrumentation.uiAutomation.executeShellCommand("cmd media_session dispatch stop").close()
        val end = SystemClock.uptimeMillis() + WAIT_MS
        while (compose.runOnUiThread { session.playbackState != Player.STATE_IDLE }) {
            check(SystemClock.uptimeMillis() < end) { "the Stop key does nothing" }
            pass(50)
        }
        compose.runOnUiThread { assertNull(session.playerError) }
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

    /** The place for the picture comes after the video has begun, as on a busy phone: again and again, for it is a matter of luck. */
    @Test
    fun thePictureComesWhenItsPlaceIsLate() {
        val clip = runBlocking { Clips(File(compose.activity.filesDir, "clips")).video("red") }
        repeat(5) { time ->
            lateinit var view: SurfaceView
            compose.runOnUiThread {
                view = SurfaceView(compose.activity)
                compose.activity.setContentView(view)
                session.setMediaItem(MediaItems.playable(clip))
                session.prepare()
                session.play()
            }
            waitForPlay("the clip")
            pass(600)
            compose.runOnUiThread { session.setVideoSurfaceView(view) }
            pass(2_500)
            val seen = seen(atHeight = .5f)
            shot("late-place-$time")
            assertEquals("the picture, time ${time + 1}", "red", seen)
            compose.runOnUiThread {
                session.clearVideoSurfaceView(view)
                session.stop()
                session.clearMediaItems()
            }
            pass(500)
        }
    }

    /** No page shows them: the first video ends, the next one starts, and that one ends too. */
    @Test
    fun videosEndWithNothingOnTheScreen() {
        val clips = Clips(File(compose.activity.filesDir, "clips"))
        val items = runBlocking { listOf("red", "blue").map { MediaItems.playable(clips.video(it)) } }
        compose.runOnUiThread {
            compose.activity.setContentView(SurfaceView(compose.activity))
            session.setMediaItems(items)
            session.prepare()
            session.play()
        }
        waitForPlay("the first video")
        pass(2_000)
        compose.runOnUiThread { session.seekTo(NEAR_THE_END_MS) }
        waitUntil("the next video does not start") {
            session.currentMediaItemIndex == 1 && session.isPlaying && session.currentPosition > 500
        }
        compose.runOnUiThread { session.seekTo(NEAR_THE_END_MS) }
        waitUntil("the last video does not end") { session.playbackState == Player.STATE_ENDED }
        compose.runOnUiThread { assertNull(session.playerError) }
    }

    /** The app is left while a video loads, while it is seen, and while it is started again from the notification. */
    @Test
    fun thePictureIsThereWhenTheAppIsBack() {
        val clip = runBlocking { Clips(File(compose.activity.filesDir, "clips")).video("red") }
        repeat(4) { time ->
            lateinit var view: SurfaceView
            fun start() = compose.runOnUiThread {
                session.setMediaItem(MediaItems.playable(clip))
                session.prepare()
                session.play()
            }
            compose.runOnUiThread {
                view = SurfaceView(compose.activity)
                compose.activity.setContentView(view)
                session.setVideoSurfaceView(view)
            }
            start()
            leaveAndComeBack("while it loads, time ${time + 1}") { }
            leaveAndComeBack("while it is seen, time ${time + 1}") { }
            leaveAndComeBack("started again, time ${time + 1}") {
                compose.runOnUiThread { session.stop() }
                start()
            }
            compose.runOnUiThread {
                session.clearVideoSurfaceView(view)
                session.stop()
                session.clearMediaItems()
            }
        }
    }

    private fun leaveAndComeBack(whenLeft: String, meanwhile: () -> Unit) {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        meanwhile()
        waitForPlay("the clip, left $whenLeft,")
        pass(1_000)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        pass(2_500)
        val seen = seen(atHeight = .5f)
        shot("back-in-the-app")
        assertEquals("the picture, left $whenLeft", "red", seen)
        compose.runOnUiThread { assertEquals("playing, left $whenLeft", true, session.isPlaying) }
    }

    private fun waitUntil(otherwise: String, isSo: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + WAIT_MS
        while (!compose.runOnUiThread { isSo() }) {
            check(SystemClock.uptimeMillis() < end) {
                val error = compose.runOnUiThread { session.playerError?.errorCodeName }
                "$otherwise: at ${compose.runOnUiThread { session.currentPosition }}, $error"
            }
            pass(50)
        }
    }

    /** Started with no page to show it, and for longer than what a live list holds; then a page comes. */
    @Test
    fun aStreamGoesOnWithNothingOnTheScreen() {
        lateinit var view: SurfaceView
        compose.runOnUiThread {
            view = SurfaceView(compose.activity)
            compose.activity.setContentView(view)
            session.setMediaItem(MediaItem.Builder().setMediaId("s-1").setUri(stream.url).setMimeType(MimeTypes.APPLICATION_M3U8).build())
            session.prepare()
            session.play()
        }
        waitForPlay("the stream")
        repeat(25) {
            pass(1_000)
            compose.runOnUiThread { assertEquals("playing after ${it + 1} s", true, session.isPlaying) }
        }
        compose.runOnUiThread { session.setVideoSurfaceView(view) }
        pass(2_500)
        val seen = seen(atHeight = .5f)
        shot("late-stream")
        assertEquals("the picture of the stream", "red", seen)
        compose.runOnUiThread { session.clearVideoSurfaceView(view) }
    }

    /** By a finger: to the next Short, to the one before, out to a channel and back, and Home. */
    @Test
    fun fromOneShortToTheNextAndBack() {
        follow(Routes.shorts("red-short"))
        assertShortPlays("red")
        swipe(from = .75f, to = .15f)
        assertShortPlays("blue")
        swipe(from = .15f, to = .75f)
        assertShortPlays("red")
        val left = compose.runOnUiThread { session.currentPosition }
        follow(Routes.channel("ch-red"))
        pass(1_000)
        compose.runOnUiThread { assertEquals("heard under the channel's page", false, session.isPlaying) }
        back()
        assertShortPlays("red")
        compose.runOnUiThread { assertTrue("from its beginning again", session.currentPosition >= left) }
        back()
        pass(1_500)
        compose.runOnUiThread {
            assertEquals("still playing on Home", false, session.isPlaying)
            assertNull("the media notification still names it", session.currentMediaItem)
        }
        open("blue")
    }

    /** Past the middle: a slow emulator sees too few steps of a short one to tell its speed. */
    private fun swipe(from: Float, to: Float) {
        val screen = compose.activity.resources.displayMetrics
        val x = screen.widthPixels / 2
        val (start, end) = listOf(from, to).map { (screen.heightPixels * it).toInt() }
        instrumentation.uiAutomation.executeShellCommand("input swipe $x $start $x $end 400").close()
    }

    private fun assertShortPlays(colour: String) {
        val end = SystemClock.uptimeMillis() + WAIT_MS
        while (compose.runOnUiThread { !session.isPlaying || session.currentMediaItem?.mediaId != "$colour-short" }) {
            if (SystemClock.uptimeMillis() >= end) {
                shot("no-$colour")
                error("the $colour Short does not play")
            }
            pass(50)
        }
        pass(2_500)
        // The clip is wide: whole, in the middle of the tall page
        val seen = seen(atHeight = .5f)
        shot("short-$colour")
        assertEquals("the picture of the Short", colour, seen)
        compose.runOnUiThread {
            assertEquals("$colour-short", session.currentMediaItem?.mediaId)
            assertEquals(Player.STATE_READY, session.playbackState)
        }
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

    /** The clip whose colour fills the screen [atHeight]: by default the upper part, where the player is. */
    private fun seen(atHeight: Float = 1 / 6f): String {
        val shot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        // The player is 16:9 under the status bar; a point left of the middle is clear of its buttons.
        val colour = shot.getPixel(shot.width / 4, (shot.height * atHeight).toInt())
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
        private val shorts = listOf("red-short", "blue-short").map { clip(it).copy(isShortFormat = true) }
        private val videos = listOf("red", "blue").map(::clip)

        private fun clip(id: String) = VideoSummary(
            id = id,
            title = LocalizedText.of("Clip $id"),
            thumbnailUrl = null,
            durationSeconds = 40L,
            views = 1L,
            channelId = "ch-$id",
            channelName = "Channel $id",
            publishedAt = null,
            category = null
        )

        override suspend fun homeRails() = listOf(Rail(RailKind.RECENT, videos))
        override suspend fun video(id: String) = VideoDetail(
            summary = (videos + shorts).firstOrNull { it.id == id } ?: throw CoreError.NotFound(id),
            description = LocalizedText.of(""),
            playUrl = File(folder, "${id.removeSuffix("-short")}.m3u8").toURI().toString(),
            availableResolutions = emptyList(),
            chapters = emptyList(),
            subtitles = emptyList(),
            likes = 0,
            tags = emptyList(),
            isLive = false,
            isReady = true
        )
        override suspend fun publicShorts(after: String?) = VideoFeedPage(shorts.drop(shorts.indexOfFirst { it.id == after } + 1))
        override suspend fun related(video: VideoDetail, limit: Int) = videos.filterNot { it.id == video.id }
        override suspend fun search(query: String, limit: Int) = emptyList<VideoSummary>()
    }

    /** A live playlist on the device: the red clip over and over, five parts of four seconds at a time. */
    private class SlidingStream(private val folder: File) {
        val url: String get() = file.toURI().toString()
        private val file = File(folder, "live.m3u8")
        private val parts = File(folder, "red.m3u8").readLines().filter { it.startsWith("#EXT-X-BYTERANGE") }
        private val began = SystemClock.elapsedRealtime()

        @Volatile private var skipped = 0

        @Volatile private var ended = false

        init {
            write()
            thread {
                while (!ended) {
                    Thread.sleep(500)
                    write()
                }
            }
        }

        fun skip(count: Int) {
            skipped += count
            write()
        }

        fun end() {
            ended = true
        }

        @Synchronized
        private fun write() {
            val first = ((SystemClock.elapsedRealtime() - began) / PART_MS).toInt() + skipped
            val text = buildString {
                appendLine("#EXTM3U")
                appendLine("#EXT-X-VERSION:4")
                appendLine("#EXT-X-TARGETDURATION:4")
                appendLine("#EXT-X-MEDIA-SEQUENCE:$first")
                // Each time the clip starts over its clock does too
                appendLine("#EXT-X-DISCONTINUITY-SEQUENCE:${if (first == 0) 0 else (first - 1) / parts.size}")
                for (part in first until first + WINDOW) {
                    if (part > 0 && part % parts.size == 0) appendLine("#EXT-X-DISCONTINUITY")
                    appendLine("#EXTINF:4.0,")
                    appendLine(parts[part % parts.size])
                    appendLine("red.ts")
                }
            }
            // In one step, so that a half-written list is never read
            File(folder, "live.tmp").apply { writeText(text) }.renameTo(file)
        }

        private companion object {
            const val PART_MS = 4_000L
            const val WINDOW = 5
        }
    }

    private class OneStream(private val sliding: SlidingStream) : LiveRepository {
        override suspend fun features() = LiveFeatures(chat = false, premieres = false, events = false)
        override suspend fun streams(status: LiveStatus, event: LiveEventType?) = emptyList<LiveStream>()
        override suspend fun stream(id: String) = LiveStream(
            id = id,
            title = "Live",
            description = null,
            channelId = "ch-1",
            channelName = "Channel",
            thumbnailUrl = null,
            kind = LiveKind.LIVE,
            status = LiveStatus.LIVE,
            eventType = null,
            scheduledStart = Instant.EPOCH,
            viewers = 1L
        )
        override suspend fun state(id: String) = LiveState(LiveStatus.LIVE, playbackUrl = sliding.url, chatEnabled = false)
        override suspend fun chat(id: String) = LiveChatPage(emptyList())
        override suspend fun chatReplay(id: String, fromMs: Long, toMs: Long) = LiveChatPage(emptyList())
        override suspend fun beat(id: String, viewerId: String, leaving: Boolean): Long? = null
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val FRAME_MS = 16L

        /** Of the clips' 40 seconds. */
        const val NEAR_THE_END_MS = 35_000L
    }
}
