package net.alummahnow.viewer

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.DiscoveryHit
import net.alummahnow.core.bridge.catalog.DiscoveryPage
import net.alummahnow.core.bridge.catalog.DiscoveryQuery
import net.alummahnow.core.bridge.catalog.ExploreTrending
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.core.bridge.catalog.PublicPlaylist
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.robolectric.RuntimeEnvironment

/** The app with a few Shorts, and what the tests of their player do in it. */
internal open class ShortsPlayerTests {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    protected val catalog = ShortsCatalog()
    protected val opened = mutableListOf<String>()
    protected var inPip by mutableStateOf(false)
    protected val links = MutableSharedFlow<String>(extraBufferCapacity = 8)
    protected lateinit var player: RecordingPlayer
    protected lateinit var container: ViewerContainer

    /** What the signed-in account has and did. */
    protected val own = FakeViewerRepository()

    @Before fun setUp() {
        player = RecordingPlayer(ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build())
    }

    @After fun tearDown() = player.release()

    protected fun show(signedIn: Boolean = false, route: String? = null, qualifiers: String = "en-ldltr-w411dp-h900dp-port") {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val context = ApplicationProvider.getApplicationContext<Context>()
        container = shortsContainer(context, catalog, own, signedIn)
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                ViewerNavHost(
                    container,
                    inPip = inPip,
                    links = links,
                    onFullscreen = {},
                    openInBrowser = { opened.add(it) },
                    rememberPlayer = { player }
                )
            }
        }
        compose.waitForIdle()
        if (route != null) go(route)
    }

    protected fun go(route: String) {
        compose.waitForIdle()
        links.tryEmit(route)
        compose.waitForIdle()
    }

    protected fun waitFor(what: () -> Boolean) = compose.waitUntil(TIMEOUT_MS) { what() }

    protected fun waitForTag(tag: String) = waitFor { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    protected fun waitForText(text: String) = waitFor { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    protected fun isGone(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()

    protected fun assertInShortsPlayer(id: String) {
        waitForTag("short-title")
        waitFor { player.currentMediaItem?.mediaId == id }
        compose.waitForIdle()
        compose.onNodeWithTag("shorts-player").assertIsDisplayed()
        assertTrue("not the normal player", isGone("watch-title"))
        assertEquals(Player.REPEAT_MODE_ONE, player.repeatMode)
        assertTrue(player.playWhenReady)
    }

    protected fun tap(title: String) {
        waitForText(title)
        compose.onAllNodes(hasText(title) and hasClickAction()).onFirst().performClick()
    }

    protected fun swipe() {
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeUp() }
        compose.waitForIdle()
    }

    protected fun back() = compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    /** The bar shows its icons alone where its labels do not fit. */
    protected fun shortsTab() = compose.onNode((hasText("Shorts") or hasContentDescription("Shorts")) and isSelectable())

    protected fun turns() = compose.onNodeWithTag("short-video").fetchSemanticsNode().config[SemanticsActions.CustomActions]

    protected fun loaded() = player.calls.filter { it.startsWith("setMediaItem ") }.map { it.removePrefix("setMediaItem ") }

    /** Shorts of one channel (s1, s2, …), one of another (o1) and a normal video (v1). */
    protected class ShortsCatalog : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        val asked = mutableListOf<String>()
        var everyVideoIsShort = false

        /** An older server does not know the question for normal videos only. */
        var sendsShortsInLatest = false

        /** Shorts that cannot be read, and those whose answer is held back. */
        val away = mutableSetOf<String>()
        val processing = mutableSetOf<String>()
        val late = mutableMapOf<String, CompletableDeferred<Unit>>()

        /** How many pages of a blocked channel come before everyone's. */
        var blockedPages = 0
        private val shorts = (1..LAST).map { sampleSafetyVideo("s$it", "ch-1", "One", "Short $it").copy(isShortFormat = true) }
        private val other = sampleSafetyVideo("o1", "ch-2", "Two", "Other Short").copy(isShortFormat = true)
        private val normal = sampleSafetyVideo("v1", "ch-2", "Two", "Normal video")

        private fun entity(video: VideoSummary) = DiscoveryEntity(
            video.id,
            title = video.title.fallback,
            channelId = video.channelId,
            channelName = video.channelName,
            isShort = video.isShortFormat
        )

        override suspend fun homeRails() = listOf(Rail(RailKind.RECENT, listOf(shorts.first(), normal)))
        override suspend fun rankedHomeRails(language: String) = homeRails()
        override suspend fun newestVideos(cursor: String?) = VideoFeedPage(
            if (sendsShortsInLatest) listOf(shorts.first(), sampleSafetyVideo("v2", "ch-2", "Two", "Newest video")) else emptyList()
        )
        override suspend fun exploreTrending(language: String?) = ExploreTrending(listOf(shorts.first(), normal).map(::entity), null)
        override suspend fun related(video: VideoDetail, limit: Int) = listOf(normal, shorts.first())
        override suspend fun discoverySearch(query: DiscoveryQuery, cursor: String?) =
            DiscoveryPage(listOf(DiscoveryHit("video", "s1", entity(shorts.first()))))

        override suspend fun video(id: String): VideoDetail {
            asked += "video $id"
            late[id]?.await()
            if (id in away) throw CoreError.NotFound(id)
            val video = (shorts + other + normal).firstOrNull { it.id == id } ?: sampleSafetyVideo(id, "ch-9", "Nine")
            val isShort = video.isShortFormat || everyVideoIsShort
            val detail = sampleSafetyDetail(playUrl = "https://x.test/$id.m3u8").copy(summary = video, isShort = isShort)
            return if (id in processing) detail.copy(playUrl = null, isReady = false, isProcessing = true) else detail
        }

        override suspend fun publicShorts(after: String?): VideoFeedPage {
            asked += "shorts $after"
            val page0 = if (after == null) 0 else after.takeIf { it.startsWith("b") }?.drop(1)?.toInt()
            if (page0 != null && page0 < blockedPages) {
                return VideoFeedPage(listOf(sampleSafetyVideo("x$page0", "ch-blocked", "Blocked")), "b${page0 + 1}")
            }
            val rest = (shorts + other).let { all -> all.drop(all.indexOfFirst { it.id == after } + 1) }
            val page = rest.take(PAGE)
            return VideoFeedPage(page, page.last().id.takeIf { rest.size > PAGE })
        }

        override suspend fun publicChannel(id: String, byHandle: Boolean) = PublicChannel(
            DiscoveryEntity(id, name = "One"),
            listOf(PublicChannelTab("shorts", "Shorts")),
            "shorts",
            emptyList()
        )

        override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?): PublicChannelPage {
            asked += "content $channelId"
            return PublicChannelPage(shorts.map(::entity))
        }

        override suspend fun publicPlaylist(id: String): PublicPlaylist {
            late[id]?.await()
            return PublicPlaylist(DiscoveryEntity(id, title = "List"), listOf(shorts.first(), normal, shorts[4]))
        }
    }

    protected companion object {
        const val TIMEOUT_MS = 10_000L
        const val LAST = 20
        const val NOT_LOADED = "This Short did not load. It may have been removed, or the connection was lost."
        const val NOTHING_NEW = "Nothing new yet. Swipe up to keep looking."
        const val PAGE = 12
    }
}

/** An app with these Shorts: a guest's, or that of an account which follows their channel. */
private fun shortsContainer(context: Context, shorts: CatalogRepository, own: FakeViewerRepository, signedIn: Boolean): ViewerContainer {
    if (!signedIn) {
        return object : ViewerContainer {
            override val catalog = shorts
            override val live = NoLive()
            override val displayPrefs = DisplayPrefsStore(context)
            override val blockStore = ViewerBlockStore()
        }
    }
    val account = SignInContainer(context, FakeAccountSession().apply { sign(FakeAccountSession.SALMA) }, viewer = own)
    return object : ViewerContainer by account {
        override val catalog = shorts
        override fun viewerFor(userId: String?, channelId: String?): ViewerRepository? =
            account.viewerFor(userId, channelId)?.let { SubscribedToShorts(it) }
    }
}

private class SubscribedToShorts(own: ViewerRepository) : ViewerRepository by own {
    override suspend fun subscriptionFeed(cursor: String?) =
        VideoFeedPage(listOf(sampleSafetyVideo("s1", "ch-1", "One", "Short 1").copy(isShortFormat = true)))
}
