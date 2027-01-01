package net.alummahnow.viewer

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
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
import net.alummahnow.core.bridge.links.AppLinkParser
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.safety.ViewerReportUrls
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.library.LibraryList
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.fixtures.FakeViewerRepository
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
    private var inPip by mutableStateOf(false)
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private lateinit var player: RecordingPlayer
    private lateinit var container: ViewerContainer

    /** What the signed-in account has and did. */
    private val own = FakeViewerRepository()

    @Before fun setUp() {
        player = RecordingPlayer(ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build())
    }

    @After fun tearDown() = player.release()

    private fun show(signedIn: Boolean = false, route: String? = null, qualifiers: String = "en-ldltr-w411dp-h900dp-port") {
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
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeUp() }
        waitFor { player.currentMediaItem?.mediaId == "s4" }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("Short 3")
        compose.onNodeWithText("Short 3").assertIsDisplayed()
    }

    /** The server may still put a Short in a rail: on Home it stands in the row only. */
    @Test
    fun homeShowsAShortOnlyInTheRow() {
        catalog.sendsShortsInLatest = true
        show()
        waitForText("Newest video")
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
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeUp() }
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
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeUp() }
        waitFor { player.currentMediaItem?.mediaId == "s3" }
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeDown() }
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
        own.likedIds += BrandChannel.fiqh.id
        show(signedIn = true)
        for (list in listOf(LibraryList.HISTORY, LibraryList.LIKED, LibraryList.WATCH_LATER)) {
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
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeUp() }
        compose.waitForIdle()
    }

    private fun back() = compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    /** The bar shows its icons alone where its labels do not fit. */
    private fun shortsTab() = compose.onNode((hasText("Shorts") or hasContentDescription("Shorts")) and isSelectable())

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

    /** The newest takes the place of the Short that is open, by whichever address it was opened. */
    @Test
    fun theBarGoesToTheNewestInPlaceOfTheOpenShort() {
        show()
        for (route in listOf(Routes.shorts("s3"), Routes.watch("s3"))) {
            go(route)
            assertInShortsPlayer("s3")
            swipe()
            waitFor { player.currentMediaItem?.mediaId == "s4" }
            shortsTab().performClick()
            assertInShortsPlayer("s1")
            assertTrue("no Back", compose.onAllNodes(hasContentDescription("Back")).fetchSemanticsNodes().isEmpty())
            back()
            waitForTag("home-shorts")
            assertTrue("$route: not the same Short twice", isGone("shorts-player"))
        }
    }

    @Test
    fun aShortThatDoesNotLoadSaysSoAndTheOthersGoOn() {
        catalog.away += "s2"
        show(route = Routes.shorts("s1", "ch-1"))
        assertInShortsPlayer("s1")
        swipe()
        waitForText(NOT_LOADED)
        assertFalse("the last one is not heard under it", player.playWhenReady)
        swipe()
        assertInShortsPlayer("s3")
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeDown() }
        waitForText(NOT_LOADED)
        catalog.away.clear()
        compose.onNodeWithTag("shorts-retry").performClick()
        assertInShortsPlayer("s2")
        compose.onNodeWithTag("shorts-player").performKeyInput { pressKey(Key.DirectionDown) }
        waitFor { player.currentMediaItem?.mediaId == "s3" }
    }

    @Test
    fun aShortThatIsGoneHasNextAndBackOnATablet() {
        catalog.away += "s1"
        show(route = Routes.shorts("s1", "ch-1"), qualifiers = "en-ldltr-w1024dp-h800dp-land")
        waitForText(NOT_LOADED)
        waitFor { compose.onAllNodes(hasTestTag("short-next") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("short-next").performClick()
        assertInShortsPlayer("s2")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForTag("home-shorts")
    }

    /** Next before the playlist is read stays where it is, and then goes on inside the playlist. */
    @Test
    fun aSwipeWhileThePlaylistLoadsStaysInThePlaylist() {
        val answer = CompletableDeferred<Unit>()
        catalog.late["p1"] = answer
        show(route = Routes.watch("s1", list = "p1"))
        assertInShortsPlayer("s1")
        swipe()
        swipe()
        assertInShortsPlayer("s1")
        assertTrue("everyone's are not asked for", catalog.asked.none { it == "shorts s1" })
        answer.complete(Unit)
        compose.waitForIdle()
        swipe()
        waitFor { player.currentMediaItem?.mediaId == "s5" }
    }

    @Test
    fun aShortBeingProcessedSaysSoAndPlaysOnceItIsReady() {
        catalog.processing += "s1"
        show(route = Routes.watch("s1"))
        waitForText("Processing, ready soon")
        assertTrue("not the player's fault, nothing to try again", isGone("shorts-retry"))
        shortsTab().assertIsSelected()
        catalog.processing.clear()
        compose.mainClock.advanceTimeBy(15_500)
        assertInShortsPlayer("s1")
    }

    @Test
    fun onItsSideNoButtonCoversAnother() = assertButtonsStandApart("w800dp-h360dp")

    @Test
    fun onItsSideOnASmallPhoneNoButtonCoversAnother() = assertButtonsStandApart("w640dp-h360dp")

    @Test
    fun onItsSideBesideTheRailNoButtonCoversAnother() = assertButtonsStandApart("w915dp-h411dp")

    /** The upper half of a split screen. */
    @Test
    fun inHalfAScreenNoButtonCoversAnother() = assertInOneRow("en-ldltr-w411dp-h420dp-port")

    @Test
    fun inArabicOnItsSideTheButtonsStandInARow() = assertInOneRow("ar-ldrtl-w800dp-h360dp-land")

    /** Like, Comments, Share and More in a row at the top beside Search, without their counts (SH25). */
    private fun assertInOneRow(qualifiers: String) {
        show(signedIn = true, route = Routes.shorts("s1"), qualifiers = qualifiers)
        assertInShortsPlayer("s1")
        val tags = listOf("short-like", "short-comments", "short-share", "short-more")
        val search = if (qualifiers.startsWith("ar")) "بحث" else "Search"
        val buttons = tags.map { compose.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot } +
            compose.onNodeWithContentDescription(search).fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        for (button in buttons) {
            assertEquals("one row", buttons.last().top, button.top, 1f)
            assertTrue("whole on the screen", button.left >= 0 && button.right <= root.right && button.width >= 48)
        }
        val inOrder = if (qualifiers.startsWith("ar")) buttons.reversed() else buttons
        inOrder.zipWithNext { one, next -> assertTrue("they stand apart", one.right <= next.left) }
        val words = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) and hasAnyAncestor(hasTestTag("short-actions"))
        assertTrue("no count", compose.onAllNodes(words, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    private fun assertButtonsStandApart(size: String) {
        show(signedIn = true, route = Routes.shorts("s1"), qualifiers = "en-ldltr-$size-land")
        assertInShortsPlayer("s1")
        val page = compose.onNodeWithTag("shorts-player").fetchSemanticsNode().boundsInRoot
        val always = listOf("short-like", "short-comments", "short-share", "short-more", "short-previous", "short-next")
        val tags = always + listOf("short-title", "short-subscribe")
        val named = tags.filterNot(::isGone).associateWith { compose.onNodeWithTag(it).fetchSemanticsNode() } +
            listOf("Back", "Search").associateWith { compose.onNodeWithContentDescription(it).fetchSemanticsNode() }
        assertTrue(size, named.keys.containsAll(always))
        val places = named.mapValues { (_, node) -> Rect(node.positionInRoot, node.size.toSize()) }
        for ((name, place) in places) {
            assertTrue("$size: $name is on the page", page.contains(place.topLeft) && page.contains(place.bottomRight - Offset(1f, 1f)))
            for ((other, there) in places) assertTrue("$size: $name and $other", name == other || !place.overlaps(there))
        }
    }

    @Test
    fun onlyBlockedChannelsStopTheSearchAndASwipeGoesOn() {
        catalog.blockedPages = 7
        show()
        compose.runOnIdle { container.blockStore.blockChannel("ch-blocked", "Blocked") }
        shortsTab().performClick()
        waitForText(NOTHING_NEW)
        val asked = catalog.asked.filter { it.startsWith("shorts b") }.toSet()
        assertEquals("the first page and four more", (1..4).map { "shorts b$it" }.toSet(), asked)
        swipe()
        assertInShortsPlayer("s1")
        assertTrue(isGone("shorts-notice"))
    }

    /** The answer for a Short the viewer has left. */
    @Test
    fun anAnswerThatComesLateDoesNothing() {
        val answer = CompletableDeferred<Unit>()
        catalog.late["s2"] = answer
        show(route = Routes.shorts("s1", "ch-1"))
        assertInShortsPlayer("s1")
        swipe()
        waitFor { "video s2" in catalog.asked }
        swipe()
        assertInShortsPlayer("s3")
        answer.complete(Unit)
        compose.waitForIdle()
        assertInShortsPlayer("s3")
        val second = CompletableDeferred<Unit>()
        catalog.late["s4"] = second
        go(Routes.shorts("s4", "ch-1"))
        waitFor { catalog.asked.count { it == "video s4" } > 0 }
        back()
        waitFor { isGone("shorts-player") }
        second.complete(Unit)
        compose.waitForIdle()
        assertFalse(player.playWhenReady)
        assertTrue(player.currentMediaItem?.mediaId != "s4")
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
        assertEquals(ViewerReportUrls.videoUrl("s1", "en", BuildConfig.WEB_HOST), opened.single())
        assertTrue("the form knows the Short", "id=s1" in opened.single())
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
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeUp() }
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
        // Nothing of the channel is left in the line, before or after
        assertInShortsPlayer("o1")
        assertEquals("none of the channel's were played on the way", listOf("s1", "o1"), loaded())
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeDown() }
        compose.waitForIdle()
        swipe()
        assertInShortsPlayer("o1")
        assertEquals(emptyList<String>(), turns().map { it.label })
        back()
        waitForText("Normal video")
        assertTrue("nor in Home's row", isGone("home-shorts"))
    }

    private fun loaded() = player.calls.filter { it.startsWith("setMediaItem ") }.map { it.removePrefix("setMediaItem ") }

    @Test
    fun anAccountSavesAndReports() {
        show(signedIn = true, route = Routes.shorts("s1"))
        assertInShortsPlayer("s1")
        compose.onNodeWithTag("short-more").performClick()
        waitForTag("short-report")
        compose.onNodeWithTag("short-save").assertExists()
        compose.onNodeWithTag("short-quality").assertExists()
        assertTrue("a Short without captions has no such entry", isGone("short-captions"))
        compose.onNodeWithTag("short-report").performClick()
        waitForTag("report-send")
        compose.onNodeWithTag("report-spam").performScrollTo().performClick()
        compose.onNodeWithTag("report-send").performClick()
        waitFor { "report:video:s1" in own.calls }
        waitFor { isGone("report-send") }
        assertTrue("an account reports in the app", opened.isEmpty())
        compose.onNodeWithTag("short-more").performClick()
        waitForTag("short-save")
        compose.onNodeWithTag("short-save").performClick()
        waitForTag("save-playlist-p2")
        compose.onNodeWithTag("save-playlist-p2").performClick()
        waitFor { "playlist:p2:true" in own.calls }
    }

    @Test
    fun aPausedShortIsStillPausedAfterBack() {
        show(route = Routes.shorts("s1", "ch-1"))
        assertInShortsPlayer("s1")
        compose.onNodeWithTag("short-video").performClick()
        compose.runOnIdle { assertFalse(player.playWhenReady) }
        go(Routes.channel("ch-1"))
        back()
        waitForTag("short-title")
        compose.waitForIdle()
        assertEquals("s1", player.currentMediaItem?.mediaId)
        assertFalse(player.playWhenReady)
        swipe()
        assertInShortsPlayer("s2")
        // One that played goes on
        go(Routes.channel("ch-1"))
        back()
        assertInShortsPlayer("s2")
    }

    @Test
    fun aLinksTimeIsWhereItStartsOnce() {
        show()
        val address = "https://${BuildConfig.WEB_HOST}/en/shorts/s1?t=12"
        val link = checkNotNull(AppLinkParser.parseInvocation(address, BuildConfig.WEB_HOST))
        go(checkNotNull(linkRoute(link.link, link.startSeconds)))
        assertInShortsPlayer("s1")
        assertEquals("start 12000", player.calls.last { it.startsWith("start ") })
        swipe()
        assertInShortsPlayer("s2")
        assertEquals("start 0", player.calls.last { it.startsWith("start ") })
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeDown() }
        assertInShortsPlayer("s1")
        assertEquals("start 0", player.calls.last { it.startsWith("start ") })
    }

    /** What the phone sees of the small window: no bar, and the picture alone. */
    @Test
    fun theSmallWindowHasNoBar() {
        show(route = Routes.shorts("s1"))
        assertInShortsPlayer("s1")
        compose.runOnIdle { inPip = true }
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(isSelectable()).fetchSemanticsNodes().isEmpty())
        assertTrue(isGone("short-title"))
        compose.onNodeWithTag("short-video").assertIsDisplayed()
        assertTrue("it goes on", player.playWhenReady)
        compose.runOnIdle { inPip = false }
        assertInShortsPlayer("s1")
        assertEquals("the same one", listOf("s1"), loaded())
    }

    /** After Home and back: what was being written, and the comment it answers. */
    @Test
    fun aCommentBeingWrittenIsThereAfterTheSmallWindow() {
        show(signedIn = true, route = Routes.shorts("s1"))
        assertInShortsPlayer("s1")
        compose.onNodeWithTag("short-comments").performClick()
        waitForTag("comment-reply-c1")
        compose.onNodeWithTag("comments-list").performScrollToNode(hasTestTag("comment-reply-c1"))
        compose.onNodeWithTag("comment-reply-c1").performClick()
        waitForTag("comment-field")
        compose.onNodeWithTag("comment-field").performTextInput("Half a thought")
        compose.onNode(hasText("Replying to", substring = true)).assertExists()
        compose.runOnIdle { inPip = true }
        compose.waitForIdle()
        assertTrue("the picture alone", isGone("comment-field"))
        compose.runOnIdle { inPip = false }
        waitForTag("comment-field")
        compose.onNodeWithTag("comment-field").assertTextContains("Half a thought")
        compose.onNode(hasText("Replying to", substring = true)).assertExists()
    }

    @Test
    fun theDescriptionAndWatchLaterStandAboveTheComments() {
        show(signedIn = true, route = Routes.shorts("s1"))
        assertInShortsPlayer("s1")
        assertTrue(isGone("short-details"))
        compose.onNodeWithTag("short-comments").performClick()
        waitForTag("short-details")
        compose.onNodeWithText("Description").assertIsDisplayed()
        // It repeats under the sheet: nothing moves on while someone reads or writes
        assertEquals(Player.REPEAT_MODE_ONE, player.repeatMode)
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

    /** Shorts of one channel (s1, s2, …), one of another (o1) and a normal video (v1). */
    private class ShortsCatalog : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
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

    private companion object {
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
