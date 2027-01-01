package net.alummahnow.viewer

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import net.alummahnow.core.bridge.links.AppLinkParser
import net.alummahnow.core.bridge.safety.ViewerReportUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** An open Shorts player: pausing, going on, blocking, reporting, the small window and the sheet with the comments. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
internal class ViewerShortsPlayerUseTest : ShortsPlayerTests() {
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
}
