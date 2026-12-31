package net.alummahnow.viewer

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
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
import net.alummahnow.core.bridge.links.AppLinkParser
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.library.LibraryList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A Short opens in the Shorts player from wherever it is opened, plays there as a Short does, and Back goes back. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerShortsPlayerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val catalog = ShortsCatalog()
    private val opened = mutableListOf<String>()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private lateinit var player: RecordingPlayer
    private lateinit var container: ViewerContainer

    @Before fun setUp() {
        player = RecordingPlayer(ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build())
    }

    @After fun tearDown() = player.release()

    private fun show(signedIn: Boolean = false, route: String? = null, qualifiers: String = "en-ldltr-w411dp-h900dp-port") {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val session = FakeAccountSession().apply { if (signedIn) sign(FakeAccountSession.SALMA) }
        val account = SignInContainer(context, session)
        val catalog = catalog
        container = if (signedIn) {
            object : ViewerContainer by account {
                override val catalog = catalog
                override fun viewerFor(userId: String?, channelId: String?): ViewerRepository? =
                    account.viewerFor(userId, channelId)?.let { SubscribedToShorts(it) }
            }
        } else {
            object : ViewerContainer {
                override val catalog = catalog
                override val live = NoLive()
                override val displayPrefs = DisplayPrefsStore(context)
                override val blockStore = ViewerBlockStore()
            }
        }
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                ViewerNavHost(
                    container,
                    inPip = false,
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

    private fun go(route: String) {
        compose.waitForIdle()
        links.tryEmit(route)
        compose.waitForIdle()
    }

    private fun waitFor(what: () -> Boolean) = compose.waitUntil(TIMEOUT_MS) { what() }

    private fun waitForTag(tag: String) = waitFor { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForText(text: String) = waitFor { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun isGone(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()

    private fun assertInShortsPlayer(id: String) {
        waitForTag("short-title")
        waitFor { player.currentMediaItem?.mediaId == id }
        compose.waitForIdle()
        compose.onNodeWithTag("shorts-player").assertIsDisplayed()
        assertTrue("not the normal player", isGone("watch-title"))
        assertEquals(Player.REPEAT_MODE_ONE, player.repeatMode)
        assertTrue(player.playWhenReady)
    }

    private fun tap(title: String) {
        waitForText(title)
        compose.onAllNodes(hasText(title) and hasClickAction()).onFirst().performClick()
    }

    @Test
    fun fromHome() {
        show()
        tap("Short 1")
        assertInShortsPlayer("s1")
    }

    /** The row and the player share one order, and the row is where it was after Back. */
    @Test
    fun homesThirdCardGoesOnWithTheFourth() {
        show()
        waitForTag("home-shorts-row")
        compose.onNodeWithTag("home-shorts-row").performScrollToNode(hasText("Short 3"))
        tap("Short 3")
        assertInShortsPlayer("s3")
        compose.onRoot().performTouchInput { swipeUp() }
        waitFor { player.currentMediaItem?.mediaId == "s4" }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("Short 3")
        compose.onNodeWithText("Short 3").assertIsDisplayed()
    }

    /** The server may still put a Short in a rail: on Home it stands in the row only. */
    @Test
    fun homeShowsAShortOnlyInTheRow() {
        show()
        waitForText("Short 1")
        assertEquals(1, compose.onAllNodes(hasText("Short 1")).fetchSemanticsNodes().size)
        compose.onNodeWithText("Normal video").assertIsDisplayed()
    }

    @Test
    fun aBlockedChannelLeavesTheRowAtOnce() {
        show()
        waitForTag("home-shorts")
        compose.runOnIdle { container.blockStore.blockChannel("ch-1", "One") }
        waitFor { isGone("home-shorts") }
    }

    @Test
    fun seeAllHasEveryShortAndReadsOn() {
        show()
        waitForTag("home-shorts-all")
        compose.onNodeWithTag("home-shorts-all").performClick()
        waitForTag("all-shorts")
        compose.onNodeWithTag("all-shorts").performScrollToNode(hasText("Short 12"))
        waitFor { "shorts s12" in catalog.asked }
        compose.onNodeWithTag("all-shorts").performScrollToNode(hasText("Short $LAST"))
        tap("Short $LAST")
        assertInShortsPlayer("s$LAST")
        // Back, also after a swipe, finds the card far down the list, with nothing read again
        compose.onRoot().performTouchInput { swipeUp() }
        waitFor { player.currentMediaItem?.mediaId == "o1" }
        val reads = catalog.asked.size
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("Short $LAST")
        compose.onNodeWithText("Short $LAST").assertIsDisplayed()
        assertEquals(reads, catalog.asked.size)
    }

    @Test
    fun fromAChannelsShortsTabItGoesOnWithThatChannel() {
        show(route = Routes.channel("ch-1"))
        tap("Short 2")
        assertInShortsPlayer("s2")
        compose.onRoot().performTouchInput { swipeUp() }
        waitFor { player.currentMediaItem?.mediaId == "s3" }
        compose.onRoot().performTouchInput { swipeDown() }
        waitFor { player.currentMediaItem?.mediaId == "s2" }
    }

    @Test
    fun fromSearch() {
        show(route = Routes.search("education"))
        tap("Short 1")
        assertInShortsPlayer("s1")
    }

    @Test
    fun fromExplore() {
        show(route = Routes.EXPLORE)
        tap("Short 1")
        assertInShortsPlayer("s1")
    }

    @Test
    fun fromSubscriptions() {
        catalog.everyVideoIsShort = true
        show(signedIn = true, route = Routes.SUBSCRIPTIONS)
        openFirstCard("subscriptions")
    }

    @Test
    fun fromHistoryLikedAndWatchLater() {
        catalog.everyVideoIsShort = true
        show(signedIn = true)
        for (list in listOf(LibraryList.HISTORY, LibraryList.WATCH_LATER)) {
            go(Routes.youList(list))
            waitFor { compose.onAllNodes(hasTestTag("library-video") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(hasTestTag("library-video") and hasClickAction()).onFirst().performClick()
            waitForTag("short-title")
            assertTrue(isGone("watch-title"))
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor { isGone("shorts-player") }
        }
    }

    private fun openFirstCard(list: String) {
        waitForTag(list)
        val cards = hasTestTag(VIDEO_CARD_TAG) and hasClickAction()
        waitFor { compose.onAllNodes(cards).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(cards).onFirst().performClick()
        waitForTag("short-title")
        assertTrue(isGone("watch-title"))
    }

    @Test
    fun fromUpNextOfANormalVideo() {
        show(route = Routes.watch("v1"))
        waitForTag("watch-title")
        compose.onNodeWithTag("watch-list").performScrollToNode(hasText("Short 1"))
        tap("Short 1")
        assertInShortsPlayer("s1")
    }

    @Test
    fun fromEveryAddressOfIt() {
        show()
        // Posts open a video by its id alone; notifications and shared links by one of its addresses
        val addresses = listOf("/en/video/s1", "/en/shorts/s1", "/ar/shorts/s1").map { path ->
            val link = checkNotNull(AppLinkParser.parseInvocation("https://${BuildConfig.WEB_HOST}$path", BuildConfig.WEB_HOST)) { path }
            checkNotNull(linkRoute(link.link, link.startSeconds))
        }
        for (route in addresses + Routes.watch("s1")) {
            go(route)
            assertInShortsPlayer("s1")
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor { isGone("shorts-player") }
        }
    }

    @Test
    fun aNormalVideoNeverOpensThere() {
        show()
        for (route in listOf(Routes.watch("v1"), Routes.shorts("v1"))) {
            go(route)
            waitForTag("watch-title")
            waitFor { player.currentMediaItem?.mediaId == "v1" }
            assertTrue(route, isGone("shorts-player"))
            assertEquals(route, Player.REPEAT_MODE_OFF, player.repeatMode)
            // One Back leaves it: the Shorts address does not stay underneath
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitForText("Short 1")
        }
    }

    @Test
    fun fromAPlaylistItGoesOnWithThePlaylistsShorts() {
        show(route = Routes.playlist("p1"))
        tap("Short 1")
        assertInShortsPlayer("s1")
        swipe()
        waitFor { player.currentMediaItem?.mediaId == "s5" }
        // After the last one of the list everyone's come, from the newest, without those shown
        swipe()
        waitFor { player.currentMediaItem?.mediaId == "s2" }
        back()
        waitForText("Normal video")
        compose.onNodeWithText("Short 1").assertIsDisplayed()
    }

    private fun swipe() {
        compose.onRoot().performTouchInput { swipeUp() }
        compose.waitForIdle()
    }

    private fun back() = compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    private fun shortsTab() = compose.onNode(hasText("Shorts") and isSelectable())

    @Test
    fun theBarStaysUnderAShortFromAnywhere() {
        show()
        for (route in listOf(Routes.shorts("s1"), Routes.watch("s1"), Routes.shorts("s2", "ch-1"), Routes.watch("s1", list = "p1"))) {
            go(route)
            waitForTag("short-title")
            shortsTab().assertIsDisplayed().assertIsSelected()
            val bar = shortsTab().fetchSemanticsNode().boundsInRoot
            val picture = compose.onNodeWithTag("short-video").fetchSemanticsNode().boundsInRoot
            assertTrue("$route: the picture ends above the bar", picture.bottom <= bar.top)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor { isGone("shorts-player") }
        }
    }

    @Test
    fun theBarOpensTheNewestWithoutBackAndGoesBackToIt() {
        show()
        shortsTab().performClick()
        assertInShortsPlayer("s1")
        assertTrue("no Back", compose.onAllNodes(hasContentDescription("Back")).fetchSemanticsNodes().isEmpty())
        swipe()
        waitFor { player.currentMediaItem?.mediaId == "s2" }
        val asked = catalog.asked.count { it == "shorts null" }
        shortsTab().performClick()
        assertInShortsPlayer("s1")
        assertEquals("the list is read again", asked + 1, catalog.asked.count { it == "shorts null" })
        back()
        waitForTag("home-shorts")
    }

    /** From a Short that was opened from a card, the button goes to the newest as well. */
    @Test
    fun theBarGoesToTheNewestFromAnotherShort() {
        show(route = Routes.shorts("s3"))
        assertInShortsPlayer("s3")
        swipe()
        waitFor { player.currentMediaItem?.mediaId == "s4" }
        shortsTab().performClick()
        assertInShortsPlayer("s1")
        assertTrue("no Back", compose.onAllNodes(hasContentDescription("Back")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun onATabletTheMenuStaysAndTheTitleIsUnderThePicture() {
        show(route = Routes.shorts("s1"), qualifiers = "en-ldltr-w1024dp-h800dp-land")
        assertInShortsPlayer("s1")
        shortsTab().assertIsDisplayed().assertIsSelected()
        val picture = compose.onNodeWithTag("short-video").fetchSemanticsNode().boundsInRoot
        assertTrue(compose.onNodeWithTag("short-title").fetchSemanticsNode().boundsInRoot.top >= picture.bottom)
        assertTrue(compose.onNodeWithTag("short-like").fetchSemanticsNode().boundsInRoot.left >= picture.right)
    }

    @Test
    fun aGuestReportsOnTheWebsite() {
        show(route = Routes.shorts("s1"))
        assertInShortsPlayer("s1")
        compose.onNodeWithTag("short-more").performClick()
        waitForTag("short-report")
        compose.onNodeWithTag("short-report").performClick()
        waitFor { opened.isNotEmpty() }
        assertEquals("${BuildConfig.WEB_BASE_URL}/en/report", opened.single())
    }

    @Test
    fun aTapPausesAndPlays() {
        show(route = Routes.shorts("s1"))
        assertInShortsPlayer("s1")
        compose.onNodeWithTag("short-video").performClick()
        compose.runOnIdle { assertFalse(player.playWhenReady) }
        compose.onNodeWithTag("short-video").performClick()
        compose.runOnIdle { assertTrue(player.playWhenReady) }
    }

    @Test
    fun talkBackGoesToTheNextAndThePrevious() {
        show(route = Routes.shorts("s1", "ch-1"))
        assertInShortsPlayer("s1")
        assertEquals(listOf("Next Short"), turns().map { it.label })
        compose.runOnUiThread { turns().single().action() }
        waitFor { player.currentMediaItem?.mediaId == "s2" }
        waitFor { turns().map { it.label } == listOf("Next Short", "Previous Short") }
        compose.runOnUiThread { turns().last().action() }
        waitFor { player.currentMediaItem?.mediaId == "s1" }
    }

    private fun turns() = compose.onNodeWithTag("short-video").fetchSemanticsNode().config[SemanticsActions.CustomActions]

    @Test
    fun itStopsInTheBackgroundAndGoesOnAfter() {
        show(route = Routes.shorts("s1"))
        assertInShortsPlayer("s1")
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertFalse(player.playWhenReady)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertTrue(player.playWhenReady)
    }

    @Test
    fun backFindsTheListWhereItWas() {
        show(route = Routes.channel("ch-1"))
        waitForText("Short 1")
        compose.onNodeWithTag("channel-shorts").performScrollToIndex(LAST - 1)
        waitForText("Short $LAST")
        val reads = catalog.asked.count { it == "content ch-1" }
        tap("Short $LAST")
        assertInShortsPlayer("s$LAST")
        // The card is found again after others were swiped to
        compose.onRoot().performTouchInput { swipeUp() }
        waitFor { player.currentMediaItem?.mediaId == "s1" }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("Short $LAST")
        compose.onNodeWithText("Short $LAST").assertIsDisplayed()
        assertFalse("paused when it is left", player.playWhenReady)
        assertEquals(Player.REPEAT_MODE_OFF, player.repeatMode)
        // One read for the player's line, none for the list again
        assertTrue(catalog.asked.count { it == "content ch-1" } <= reads + 1)
    }

    @Test
    fun aGuestMayBlockAndTheChannelsShortsGo() {
        show(route = Routes.shorts("s1", "ch-1"))
        assertInShortsPlayer("s1")
        compose.onNodeWithTag("short-more").performClick()
        waitForTag("short-block")
        compose.onNodeWithTag("short-block").performClick()
        waitForTag("confirm-ok")
        compose.onNodeWithTag("confirm-ok").performClick()
        waitFor { player.currentMediaItem?.mediaId == "o1" }
        assertTrue(container.blockStore.isChannelBlocked("ch-1", null))
    }

    @Test
    fun anAccountSavesAndReports() {
        show(signedIn = true, route = Routes.shorts("s1"))
        assertInShortsPlayer("s1")
        compose.onNodeWithTag("short-more").performClick()
        waitForTag("short-report")
        compose.onNodeWithTag("short-save").assertExists()
        compose.onNodeWithTag("short-quality").assertExists()
        assertTrue("a Short without captions has no such entry", isGone("short-captions"))
    }

    @Test
    fun theDescriptionAndWatchLaterStandAboveTheComments() {
        show(signedIn = true, route = Routes.shorts("s1"))
        assertInShortsPlayer("s1")
        assertTrue(isGone("short-details"))
        compose.onNodeWithTag("short-comments").performClick()
        waitForTag("short-details")
        compose.onNodeWithText("Description").assertIsDisplayed()
        val watchLater = compose.onNodeWithTag("short-watch-later").fetchSemanticsNode().positionInRoot.y
        assertTrue(watchLater < compose.onNodeWithText("Newest").fetchSemanticsNode().positionInRoot.y)
    }

    @Test
    fun theTitleOpensTheDescriptionWithoutAnAccountToo() {
        show(route = Routes.shorts("s1"))
        assertInShortsPlayer("s1")
        compose.onNodeWithTag("short-title").performClick()
        waitForTag("short-details")
        assertTrue("a guest has no Watch later", isGone("short-watch-later"))
    }

    private class SubscribedToShorts(own: ViewerRepository) : ViewerRepository by own {
        override suspend fun subscriptionFeed(cursor: String?) =
            VideoFeedPage(listOf(sampleSafetyVideo("s1", "ch-1", "One", "Short 1").copy(isShortFormat = true)))
    }

    /** Shorts of one channel (s1, s2, …), one of another (o1) and a normal video (v1). */
    private class ShortsCatalog : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        val asked = mutableListOf<String>()
        var everyVideoIsShort = false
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
        override suspend fun newestVideos(cursor: String?) = VideoFeedPage(emptyList())
        override suspend fun exploreTrending(language: String?) = ExploreTrending(listOf(shorts.first(), normal).map(::entity), null)
        override suspend fun related(video: VideoDetail, limit: Int) = listOf(normal, shorts.first())
        override suspend fun discoverySearch(query: DiscoveryQuery, cursor: String?) =
            DiscoveryPage(listOf(DiscoveryHit("video", "s1", entity(shorts.first()))))

        override suspend fun video(id: String): VideoDetail {
            val video = (shorts + other + normal).firstOrNull { it.id == id } ?: sampleSafetyVideo(id, "ch-9", "Nine")
            val isShort = video.isShortFormat || everyVideoIsShort
            return sampleSafetyDetail(playUrl = "https://x.test/$id.m3u8").copy(summary = video, isShort = isShort)
        }

        override suspend fun publicShorts(after: String?): VideoFeedPage {
            asked += "shorts $after"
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

        override suspend fun publicPlaylist(id: String) =
            PublicPlaylist(DiscoveryEntity(id, title = "List"), listOf(shorts.first(), normal, shorts[4]))
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val LAST = 20
        const val PAGE = 12
    }
}
