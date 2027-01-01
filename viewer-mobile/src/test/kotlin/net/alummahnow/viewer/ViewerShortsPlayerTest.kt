package net.alummahnow.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.toSize
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import net.alummahnow.core.bridge.links.AppLinkParser
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.feature.viewer.library.LibraryList
import net.alummahnow.fixtures.BrandChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A Short opens in the Shorts player from wherever it is opened, beside the bar and with its buttons, and Back goes back. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
internal class ViewerShortsPlayerTest : ShortsPlayerTests() {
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
}
