package net.alummahnow.player

import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.test.utils.FakeClock
import androidx.media3.test.utils.robolectric.RobolectricUtil.runMainLooperUntil
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper.advance
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import net.alummahnow.picture.PictureRenderer
import net.alummahnow.picture.PictureRenderers
import net.alummahnow.player.captions.captionedMediaSources
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Videos played while no page shows them (Home pressed while one loads, started again from the notification, a cast that
 * ended): there is no decoder then, and all goes on as with one. Real clips of 40 seconds in the real player.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = PlayerTestApp::class)
class NothingOnTheScreenTest {
    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    /** Media3 lets a file on the device run down to a second before it reads on, which at this clock's speed is too late. */
    private fun loads(ms: Int) = DefaultLoadControl.Builder().setBufferDurationsMsForLocalPlayback(ms, ms, 1_000, 1_000).build()

    private val context = ApplicationProvider.getApplicationContext<PlayerTestApp>()
    private lateinit var player: ExoPlayer
    private var decoders = 0
    private var loads = 0
    private val ends = mutableListOf<Long>()

    @Before
    fun setUp() = setUp(BUFFER_MS)

    private fun setUp(bufferMs: Int) {
        player = ExoPlayer.Builder(context, PictureRenderers(context).forceDisableMediaCodecAsynchronousQueueing())
            .setMediaSourceFactory(captionedMediaSources(context))
            .setClock(FakeClock(true))
            .setLoadControl(loads(bufferMs))
            .build()
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(time: AnalyticsListener.EventTime, name: String, atMs: Long, tookMs: Long) {
                decoders++
            }

            override fun onPlaybackStateChanged(time: AnalyticsListener.EventTime, state: Int) {
                if (state == Player.STATE_BUFFERING) loads++
            }

            override fun onPositionDiscontinuity(
                time: AnalyticsListener.EventTime,
                from: Player.PositionInfo,
                to: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) ends += from.positionMs
            }
        })
    }

    @After
    fun tearDown() = player.release()

    private fun item(name: String): MediaItem {
        for (file in listOf(name, "${name.substringBefore('.')}.ts")) {
            val bytes = checkNotNull(javaClass.getResourceAsStream("/$file")) { file }.use { it.readBytes() }
            File(context.filesDir, file).writeBytes(bytes)
        }
        return MediaItem.fromUri(Uri.fromFile(File(context.filesDir, name)))
    }

    private fun start(vararg names: String) {
        player.setMediaItems(names.map(::item))
        player.prepare()
        player.play()
    }

    /**
     * For what goes on to another round or video: plays only when [ms] are loaded. The files are read in real time, which
     * the test's clock does not wait for, so on a slow disk it would run past what is there.
     */
    private fun startLoaded(ms: Long, vararg names: String, repeatMode: Int = Player.REPEAT_MODE_OFF) {
        player.release()
        setUp(ALL_MS)
        withoutSound()
        player.repeatMode = repeatMode
        player.setMediaItems(names.map(::item))
        player.prepare()
        runMainLooperUntil { player.totalBufferedDuration >= ms }
        player.play()
    }

    /**
     * For more than one round or video: Robolectric's sound output stands still at the second one, also with Media3's own
     * renderers and a surface. With sound that is tested on the emulator (BackThenPlayAnotherDeviceTest).
     */
    private fun withoutSound() {
        player.trackSelectionParameters =
            player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
    }

    private val picture get() = (0 until player.rendererCount).map(player::getRenderer).filterIsInstance<PictureRenderer>().single()

    /**
     * What the player tells the picture when its page goes. The player's own call also waits until that is done, and after
     * that Media3's test clock can stand still for good, with its own renderers too.
     */
    private fun thePageGoes() {
        player.createMessage(picture).setType(Renderer.MSG_SET_VIDEO_OUTPUT).setPayload(null).send()
    }

    private fun surface() = Surface(SurfaceTexture(0))
    private fun playTo(ms: Long, index: Int = 0) = advance(player).untilPositionAtLeast(index, ms)
    private fun playToTheEnd() = advance(player).untilState(Player.STATE_ENDED)

    private fun assertAtItsEnd(ms: Long) = assertTrue("ended at $ms of 40 s", ms in 39_000..41_000)

    @Test
    fun eachVideoEndsAndTheNextOneStarts() {
        startLoaded(119_000, "red.m3u8", "blue.m3u8", "red.ts")
        playToTheEnd()
        assertEquals(2, player.currentMediaItemIndex)
        assertEquals(2, ends.size)
        ends.forEach(::assertAtItsEnd)
        assertAtItsEnd(player.currentPosition)
        assertEquals("a decoder with nothing to draw on", 0, decoders)
    }

    /** As after the network failed with the screen locked, and Play in the notification. */
    @Test
    fun aVideoPreparedAgainEnds() {
        player.setVideoSurface(surface())
        start("red.m3u8")
        advance(player).untilFirstFrameIsRendered()
        thePageGoes()
        player.stop()
        player.seekTo(NEAR_THE_END_MS)
        player.prepare()
        playToTheEnd()
        assertAtItsEnd(player.currentPosition)
    }

    /** A Short goes round and round, and is seen again when its page is back. */
    @Test
    fun aShortBeginsAgainAndIsSeenWhenThePageIsBack() {
        startLoaded(170_000, "red.m3u8", repeatMode = Player.REPEAT_MODE_ONE)
        repeat(3) { advance(player).untilPositionDiscontinuityWithReason(Player.DISCONTINUITY_REASON_AUTO_TRANSITION) }
        ends.forEach(::assertAtItsEnd)
        playTo(5_000)
        assertPictureComes()
        advance(player).untilPositionDiscontinuityWithReason(Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
    }

    /** Enough is loaded first: the clips are read in real time, which Robolectric's clock does not wait for. */
    private fun assertPictureComes() {
        player.pause()
        runMainLooperUntil { player.totalBufferedDuration > 10_000 }
        player.play()
        val from = player.currentPosition
        playTo(from + 500, player.currentMediaItemIndex)
        val loadsBefore = loads
        player.setVideoSurface(surface())
        advance(player).untilFirstFrameIsRendered()
        assertTrue("seen only after ${player.currentPosition - from} ms", player.currentPosition - from < 1_500)
        playTo(from + 3_000, player.currentMediaItemIndex)
        assertEquals("the page shows that it loads", loadsBefore, loads)
        assertEquals(1, decoders)
    }

    @Test
    fun aPageInTheMiddleShowsThePictureAtOnce() {
        start("red.m3u8")
        playTo(6_500)
        assertPictureComes()
        playToTheEnd()
        assertAtItsEnd(player.currentPosition)
    }

    @Test
    fun aPageInTheMiddleOfTheNextVideoToo() {
        startLoaded(79_000, "red.m3u8", "blue.m3u8")
        playTo(6_500, index = 1)
        assertPictureComes()
        playToTheEnd()
    }

    /** The end of the picture is read, the video itself not over or only just. */
    @Test
    fun aPageAtTheVeryEndChangesNothing() {
        withoutSound()
        start("red.m3u8", "blue.m3u8")
        playTo(39_000) // a renderer that has not started says that it has read to the end
        val renderer = picture
        advance(player).untilBackgroundThreadCondition { renderer.hasReadStreamToEnd() }
        assertEquals("before the next video", 0, player.currentMediaItemIndex)
        player.setVideoSurface(surface())
        advance(player).untilFirstFrameIsRendered()
        playTo(3_000, index = 1)
        playToTheEnd()
        assertAtItsEnd(player.currentPosition)
    }

    @Test
    fun backFromTheEndItPlaysAgain() {
        start("red.m3u8")
        playToTheEnd()
        player.seekTo(20_000)
        playTo(25_000)
        assertPictureComes()
        playToTheEnd()
        assertAtItsEnd(player.currentPosition)
        thePageGoes()
        player.seekTo(30_000)
        playToTheEnd()
        assertAtItsEnd(player.currentPosition)
    }

    /** A larger video comes next, which needs another decoder, and the page has gone; the same again with the one after it. */
    @Test
    fun aDecoderThatIsReplacedWhenThePageHasGone() {
        withoutSound()
        player.setVideoSurface(surface())
        start("red.m3u8", "larger.ts", "red.m3u8")
        player.seekTo(NEAR_THE_END_MS)
        advance(player).untilFirstFrameIsRendered()
        thePageGoes()
        playTo(500, index = 1)
        assertEquals("none for the larger one", 1, decoders)
        player.setVideoSurface(surface())
        advance(player).untilFirstFrameIsRendered()
        assertEquals(2, decoders)
        player.seekTo(NEAR_THE_END_MS)
        advance(player).untilFirstFrameIsRendered()
        thePageGoes()
        playTo(500, index = 2)
        player.seekTo(NEAR_THE_END_MS)
        playToTheEnd()
        assertEquals("none for the last one", 2, decoders)
        ends.forEach(::assertAtItsEnd)
        assertAtItsEnd(player.currentPosition)
    }

    private companion object {
        const val BUFFER_MS = 50_000
        const val ALL_MS = 200_000

        /** Of the clips' 40 seconds. */
        const val NEAR_THE_END_MS = 37_000L
    }
}
