package net.alummahnow.viewer

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.live.LiveChatPage
import net.alummahnow.core.bridge.live.LiveEventType
import net.alummahnow.core.bridge.live.LiveFeatures
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveState
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The owner's report of 2026-12-30: leave a video while it plays, without pausing, and open another. The app has one
 * player: only the page on top may use it, and nothing sounds without a page that shows it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class BackThenPlayAnotherTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** v-3 is a Short. */
    private val catalog = SlowCatalog(
        listOf("v-1", "v-2", "v-3").map {
            sampleSafetyVideo(it, "ch-$it", "Channel $it", "Video $it").copy(isShortFormat = it == "v-3")
        }
    )
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val player by lazy { TapePlayer { compose.mainClock.currentTime } }
    private lateinit var progress: DeviceWatchProgress

    /** The app's connection to the player: gone for a moment while its activity is made again. */
    private var connected by mutableStateOf(true)

    @Before fun setUp() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h2000dp-port")
        progress = DeviceWatchProgress(ApplicationProvider.getApplicationContext<Context>())
        progress.clear()
    }

    private fun show() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = object : ViewerContainer {
            override val catalog = this@BackThenPlayAnotherTest.catalog
            override val live = OneStream
            override val displayPrefs = DisplayPrefsStore(context)
            override val blockStore = ViewerBlockStore()
            override val watchProgress = progress
        }
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                ViewerNavHost(
                    container,
                    inPip = false,
                    links = links,
                    onFullscreen = {},
                    openInBrowser = { true },
                    rememberPlayer = { player.takeIf { connected } }
                )
            }
        }
        waitFor("Home") { compose.onAllNodes(hasText("Video v-1")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitFor(what: String, condition: () -> Boolean) = compose.waitUntil(what, TIMEOUT_MS, condition)

    private fun open(route: String) {
        compose.waitForIdle()
        links.tryEmit(route)
        compose.waitForIdle()
    }

    private fun openAndPlay(id: String, route: String = Routes.watch(id)) {
        open(route)
        waitFor("$id plays") { player.sounding == id }
    }

    private fun back() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun play(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.runOnUiThread { player.tick() }
    }

    private fun assertSilent() {
        assertNull("sound with no page that shows it", player.sounding)
        assertNull("the media notification still names it", player.currentMediaItem)
    }

    @Test
    fun backStopsTheVideoAndKeepsItsPlace() {
        show()
        openAndPlay("v-1")
        play(15_000)
        back()
        assertSilent()
        assertEquals(15.0, checkNotNull(progress.load("v-1")).positionSeconds, 1.0)
        compose.waitForIdle()
        assertSilent()
    }

    @Test
    fun backWhileItLoadsStopsItToo() {
        show()
        player.stalled = true
        open(Routes.watch("v-1"))
        waitFor("v-1 loads") { player.currentMediaItem?.mediaId == "v-1" }
        back()
        player.stalled = false
        compose.waitForIdle()
        assertSilent()
    }

    @Test
    fun backBeforeItsDetailsArriveNeverStartsIt() {
        show()
        val details = catalog.hold("v-1")
        open(Routes.watch("v-1"))
        compose.mainClock.autoAdvance = false
        back()
        play(100) // the page is still fading out
        details.complete(Unit)
        repeat(20) { play(50) }
        assertSilent()
        assertFalse("started for a page that was left", "v-1" in player.loaded)
    }

    @Test
    fun backFromFullScreenThenAnotherVideo() {
        show()
        openAndPlay("v-1")
        val full = compose.activity.getString(net.alummahnow.player.R.string.aun_player_fullscreen)
        compose.onNodeWithContentDescription(full).performClick()
        compose.waitForIdle()
        back()
        compose.waitForIdle()
        assertEquals("the first Back only leaves full screen", "v-1", player.sounding)
        back()
        assertSilent()
        openAndPlay("v-2")
    }

    @Test
    fun theOldVideoIsSilentWhileTheNextOneLoads() {
        show()
        val next = listOf(Routes.watch("v-2") to "v-2", Routes.watch("v-2", list = "p-1") to "v-2", Routes.shorts("v-3") to "v-3")
        for ((route, id) in next) {
            openAndPlay("v-1")
            val details = catalog.hold(id)
            // From the page itself: a related video, or a notification or link that arrives while it plays.
            open(route)
            assertSilent()
            details.complete(Unit)
            waitFor("$route plays") { player.sounding == id }
            // A video over a video takes its place; a Short is a page over it.
            repeat(if (route.startsWith("shorts")) 2 else 1) {
                back()
                compose.waitForIdle()
            }
        }
    }

    @Test
    fun anotherVideoThatFailsLeavesNoSound() {
        show()
        openAndPlay("v-1")
        open(Routes.watch("gone"))
        compose.waitForIdle()
        assertSilent()
    }

    @Test
    fun everyKindOfPageThenAnother() {
        show()
        for ((route, id) in listOf(Routes.watch("v-1") to "v-1", Routes.shorts("v-3") to "v-3", Routes.watch("v-2", list = "p") to "v-2")) {
            openAndPlay(id, route)
            back()
            assertSilent()
            compose.waitForIdle()
            open(Routes.live("s-1"))
            waitFor("the stream plays after $route") { player.sounding?.contains("s-1") == true }
            back()
            assertSilent()
            compose.waitForIdle()
        }
    }

    @Test
    fun theHeaderArrowStopsAShort() {
        show()
        openAndPlay("v-3", Routes.shorts("v-3"))
        val arrow = compose.activity.getString(net.alummahnow.feature.viewer.R.string.discovery_back)
        waitFor("arrow") { compose.onAllNodes(hasContentDescription(arrow)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(arrow).performClick()
        compose.waitForIdle()
        assertSilent()
    }

    @Test
    fun quicklyAndAgain() {
        show()
        repeat(4) {
            for (id in listOf("v-1", "v-2", "v-3")) {
                links.tryEmit(Routes.watch(id))
                play(120)
                back()
                play(40)
            }
        }
        compose.waitForIdle()
        assertSilent()
        openAndPlay("v-2")
        play(2_000)
        assertEquals("v-2", player.sounding)
    }

    @Test
    fun theSameVideoAgainGoesOnFromItsPlace() {
        show()
        openAndPlay("v-1")
        play(40_000)
        back()
        compose.waitForIdle()
        openAndPlay("v-1")
        assertEquals(40_000.0, player.currentPosition.toDouble(), 2_000.0)
    }

    @Test
    fun aFinishedVideoOpensFromItsStart() {
        show()
        openAndPlay("v-1")
        play(TapePlayer.LENGTH_MS - 1_000)
        compose.mainClock.autoAdvance = false
        play(1_500)
        back()
        repeat(200) { play(50) }
        assertSilent()
        assertEquals("the countdown of a page that was left opened its next video", listOf("v-1"), player.loaded)
        compose.mainClock.autoAdvance = true
        openAndPlay("v-1")
        assertTrue(player.currentPosition < 5_000)
    }

    @Test
    fun aChannelPageOverTheVideoIsSilentAndBackGoesOn() {
        show()
        openAndPlay("v-1")
        play(12_000)
        open(Routes.channel("ch-v-1"))
        assertNull(player.sounding)
        play(5_000)
        back()
        waitFor("v-1 goes on") { player.sounding == "v-1" }
        assertEquals(12_000.0, player.currentPosition.toDouble(), 1_500.0)
        assertEquals("not loaded again", listOf("v-1"), player.loaded)
    }

    @Test
    fun backFromTheNextVideoReturnsToThePlaceInTheFirst() {
        show()
        openAndPlay("v-1")
        play(30_000)
        waitFor("related") { compose.onAllNodes(hasText("Video v-2")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText("Video v-2"))[0].performClick()
        waitFor("v-2 plays") { player.sounding == "v-2" }
        assertEquals(30.0, checkNotNull(progress.load("v-1")).positionSeconds, 1.5)
        play(5_000)
        assertNull("the second video's few seconds are not the first's", progress.load("v-2"))
        back()
        waitFor("v-1 plays") { player.sounding == "v-1" }
        assertEquals(30_000.0, player.currentPosition.toDouble(), 2_000.0)
    }

    /** Playing in the background from before: opening the app leaves it, and its own page goes on with it. */
    @Test
    fun theAppOpensOntoWhatPlaysInTheBackground() {
        compose.runOnUiThread {
            player.setMediaItem(MediaItem.Builder().setMediaId("v-1").setUri("https://x.test/v-1.m3u8").build())
            player.prepare()
            player.play()
        }
        show()
        assertEquals("v-1", player.sounding)
        play(8_000)
        openAndPlay("v-1")
        assertTrue(player.currentPosition >= 8_000)
        assertEquals(1, player.loaded.size)
    }

    @Test
    fun connectingAgainGoesOnWithWhatPlays() {
        show()
        openAndPlay("v-1")
        connected = false
        compose.waitForIdle()
        connected = true
        compose.waitForIdle()
        assertEquals("v-1", player.sounding)
        assertEquals(listOf("v-1"), player.loaded)
    }

    @Test
    fun backBeforeItConnectsAgainStillStopsIt() {
        show()
        openAndPlay("v-1")
        connected = false
        compose.waitForIdle()
        back()
        compose.waitForIdle()
        connected = true
        compose.waitForIdle()
        assertSilent()
    }

    /** On a TV through Chromecast the phone is the remote: looking for the next video leaves the TV playing. */
    @Test
    fun backWhileCastingLeavesTheTvPlaying() {
        show()
        player.casting = true
        openAndPlay("v-1")
        back()
        compose.waitForIdle()
        assertEquals("v-1", player.sounding)
        openAndPlay("v-2")
        assertEquals(listOf("v-1", "v-2"), player.loaded)
    }

    /** The phone takes over what the TV played, with nobody watching it here. */
    @Test
    fun theCastEndsOnHomeAndThePhoneStaysSilent() {
        show()
        player.casting = true
        openAndPlay("v-1")
        back()
        compose.waitForIdle()
        compose.runOnUiThread { player.casting = false }
        compose.waitForIdle()
        assertSilent()
    }

    @Test
    fun theCastEndsUnderAChannelPageAndThePhoneStaysSilent() {
        show()
        player.casting = true
        openAndPlay("v-1")
        open(Routes.channel("ch-v-1"))
        assertEquals("v-1", player.sounding)
        compose.runOnUiThread { player.casting = false }
        compose.waitForIdle()
        assertNull(player.sounding)
        assertEquals("kept for the way back", "v-1", player.currentMediaItem?.mediaId)
    }

    @Test
    fun theCastEndsOnItsOwnPageAndThePhoneGoesOn() {
        show()
        player.casting = true
        openAndPlay("v-1")
        compose.runOnUiThread { player.casting = false }
        compose.waitForIdle()
        assertEquals("v-1", player.sounding)
    }

    /** Else the media notification or a headset's button plays it over Home. */
    @Test
    fun homeFromTheChannelPageLetsGoOfTheVideo() {
        show()
        openAndPlay("v-1")
        open(Routes.channel("ch-v-1"))
        assertEquals("v-1", player.currentMediaItem?.mediaId)
        // The bar shows its icons alone where its labels do not fit
        compose.onNode((hasText("Home") or hasContentDescription("Home")) and isSelectable()).performClick()
        compose.waitForIdle()
        assertSilent()
    }

    @Test
    fun backToAShortGoesOnWhereItWas() {
        show()
        openAndPlay("v-3", Routes.shorts("v-3"))
        play(15_000)
        open(Routes.channel("ch-v-3"))
        play(5_000)
        back()
        waitFor("v-3 goes on") { player.sounding == "v-3" }
        assertEquals(15.0, player.currentPosition / 1_000.0, 1.0)
        // Another video took the player meanwhile
        open(Routes.channel("ch-v-3"))
        openAndPlay("v-1")
        back()
        back()
        waitFor("v-3 plays again") { player.sounding == "v-3" }
        assertEquals(15.0, player.currentPosition / 1_000.0, 2.0)
    }

    /** The same page of the player, opened again by a link on another channel, is another line of Shorts. */
    @Test
    fun aShortOfAnotherChannelStartsFromItsBeginning() {
        show()
        openAndPlay("v-3", Routes.shorts("v-3"))
        play(15_000)
        open(Routes.shorts("v-3", "ch-v-3"))
        waitFor("v-3 plays") { player.sounding == "v-3" }
        assertTrue(player.currentPosition < 5_000)
    }

    @Test
    fun backToAStreamKeepsAPlaceItStillHas() {
        show()
        open(Routes.live("s-1"))
        waitFor("the stream plays") { player.sounding != null }
        compose.runOnUiThread { player.seekTo(20_000) }
        open(Routes.channel("ch-9"))
        back()
        waitFor("the stream plays on") { player.sounding != null }
        assertFalse(player.atLiveEdge)
        assertEquals(20_000.0, player.currentPosition.toDouble(), 2_000.0)
    }

    @Test
    fun backToAStreamGoesToItsNewestMoment() {
        show()
        open(Routes.live("s-1"))
        waitFor("the stream plays") { player.sounding != null }
        open(Routes.channel("ch-9"))
        compose.runOnUiThread { player.windowMovesOn() }
        back()
        compose.waitForIdle()
        assertTrue(player.atLiveEdge)
        assertTrue("the stream stays on its error", player.sounding != null)
    }

    private class SlowCatalog(private val videos: List<VideoSummary>) : CatalogRepository {
        private val held = mutableMapOf<String, CompletableDeferred<Unit>>()
        fun hold(id: String) = CompletableDeferred<Unit>().also { held[id] = it }

        override suspend fun homeRails() = listOf(Rail(RailKind.RECENT, videos))
        override suspend fun video(id: String): VideoDetail {
            held[id]?.await()
            val summary = videos.firstOrNull { it.id == id } ?: throw CoreError.NotFound(id)
            return sampleSafetyDetail(playUrl = "https://x.test/$id.m3u8").copy(summary = summary)
        }
        override suspend fun related(video: VideoDetail, limit: Int) = videos.filterNot { it.id == video.id }
        override suspend fun search(query: String, limit: Int) = emptyList<VideoSummary>()
    }

    private object OneStream : LiveRepository {
        override suspend fun features() = LiveFeatures(chat = false, premieres = false, events = false)
        override suspend fun streams(status: LiveStatus, event: LiveEventType?) = emptyList<LiveStream>()
        override suspend fun stream(id: String) = sampleSafetyStream(id, "ch-9", "Live channel")
        override suspend fun state(id: String) = LiveState(LiveStatus.LIVE, playbackUrl = "https://x.test/$id.m3u8", chatEnabled = false)
        override suspend fun chat(id: String) = LiveChatPage(emptyList())
        override suspend fun chatReplay(id: String, fromMs: Long, toMs: Long) = LiveChatPage(emptyList())
        override suspend fun beat(id: String, viewerId: String, leaving: Boolean): Long? = 1
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}

/** Plays what it is given in the test's time: the position moves while it plays, and the video ends. */
@OptIn(UnstableApi::class)
internal class TapePlayer(private val now: () -> Long) : SimpleBasePlayer(Looper.getMainLooper()) {
    /** Every video it was given, in order. */
    val loaded = mutableListOf<String>()

    /** The network is too slow to play. */
    var stalled = false
        set(value) {
            settle()
            field = value
            invalidateState()
        }
    var casting = false
        set(value) {
            field = value
            invalidateState()
        }

    /** Last sent to the newest moment of a stream, not to a position. */
    var atLiveEdge = false
        private set
    private var error: PlaybackException? = null
    private var behind = false

    /** A stream left for longer than it can be wound back: what it was at is gone. */
    fun windowMovesOn() {
        settle()
        atLiveEdge = false
        behind = true
        from = -5_000
        invalidateState()
    }

    private var item: MediaItem? = null
    private var wanted = false
    private var repeats = REPEAT_MODE_OFF
    private var prepared = false
    private var from = 0L
    private var since = 0L

    /** Time passed: the end is reported when it is reached. */
    fun tick() = invalidateState()

    private fun runs() = item != null && prepared && wanted && !stalled
    private fun position() = (if (runs()) from + now() - since else from).coerceAtMost(LENGTH_MS)

    /** The video that can be heard now. */
    val sounding: String? get() = item?.mediaId?.takeIf { runs() && position() < LENGTH_MS }

    private fun settle() {
        from = position()
        since = now()
    }

    override fun getState(): State {
        val ended = item != null && prepared && position() >= LENGTH_MS
        return State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(
                listOfNotNull(item).map {
                    MediaItemData.Builder(it.mediaId).setMediaItem(it).setDurationUs(LENGTH_MS * 1_000).setIsSeekable(true)
                        .apply { if (it.mediaId.startsWith("live:")) setIsDynamic(true).setLiveConfiguration(it.liveConfiguration) }
                        .build()
                }
            )
            .setDeviceInfo(DeviceInfo.Builder(if (casting) DeviceInfo.PLAYBACK_TYPE_REMOTE else DeviceInfo.PLAYBACK_TYPE_LOCAL).build())
            .setRepeatMode(repeats)
            .setPlayWhenReady(wanted, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlayerError(error)
            .setPlaybackState(
                when {
                    !prepared -> STATE_IDLE
                    item == null || ended -> STATE_ENDED
                    stalled -> STATE_BUFFERING
                    else -> STATE_READY
                }
            )
            .setContentPositionMs { position() }
            .build()
    }

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        item = mediaItems.firstOrNull()
        item?.let { loaded += it.mediaId }
        from = startPositionMs.coerceAtLeast(0)
        since = now()
        return done()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int) = done {
        item = null
        from = 0
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean) = done { wanted = playWhenReady }
    override fun handleSetRepeatMode(repeatMode: Int) = done { repeats = repeatMode }
    override fun handlePrepare() = done {
        prepared = true
        error = null
        if (atLiveEdge) behind = false
    }
    override fun handleStop() = done { prepared = false }
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = done {
        atLiveEdge = positionMs == C.TIME_UNSET
        from = positionMs.coerceAtLeast(0)
    }
    override fun handleSetTrackSelectionParameters(trackSelectionParameters: androidx.media3.common.TrackSelectionParameters) = done()
    override fun handleSetVideoOutput(videoOutput: Any) = done()
    override fun handleClearVideoOutput(videoOutput: Any?) = done()
    override fun handleRelease() = done()

    private fun done(change: () -> Unit = {}): ListenableFuture<*> {
        settle()
        change()
        // As the real one: what it has buffered leads to the part after it, also when it was sent elsewhere
        if (behind && prepared && wanted) {
            prepared = false
            error = PlaybackException("behind", null, PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)
        }
        return Futures.immediateVoidFuture()
    }

    companion object {
        const val LENGTH_MS = 120_000L
    }
}
