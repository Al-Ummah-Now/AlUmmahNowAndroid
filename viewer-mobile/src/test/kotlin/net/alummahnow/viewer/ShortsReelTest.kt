package net.alummahnow.viewer

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.media3.common.VideoSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.shorts.ShortsStart
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.player.ui.LEFT_ALONE_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The Short on screen stays the one the viewer is at: when a channel is blocked, when its address ends, and after a while away. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ShortsReelTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val catalog = Line("A1", "B1", "A2", "C1", "D1")
    private val player = PausedPlayer("none", 20_000, 4_000, videoSize = VideoSize(1080, 1920), plays = true)
    private var blockedChannels by mutableStateOf(emptySet<String>())
    private var isOpen by mutableStateOf(true)
    private var window by mutableStateOf(ShortWindow())

    /** What outlives the drawing, as the page's own store does. It is a new one when the system ended the app. */
    private var store = ViewModelStore()

    @Before
    fun screen() = RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h900dp-port")

    private val page: @Composable () -> Unit = {
        val blockedNow = blockedChannels
        val owner = remember {
            object : ViewModelStoreOwner {
                override val viewModelStore = store
            }
        }
        AunTheme {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                if (isOpen) {
                    ShortsReel(
                        catalog,
                        ShortsStart("A1"),
                        player,
                        onBack = {},
                        onSearch = {},
                        blocked = { id, _ -> id in blockedNow },
                        hooks = ShortsHooks(window = window)
                    )
                }
            }
        }
    }

    private fun waitFor(what: () -> Boolean) = compose.waitUntil(TIMEOUT_MS) { what() }

    private fun isThere(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun waitForShort(id: String) {
        waitFor { compose.onAllNodes(hasTestTag("short-title") and hasText("Title $id")).fetchSemanticsNodes().isNotEmpty() }
        waitFor { player.currentMediaItem?.mediaId == id }
        compose.waitForIdle()
        assertEquals(id, player.currentMediaItem?.mediaId)
    }

    private fun swipeTo(id: String) {
        compose.onNodeWithTag("shorts-player").performTouchInput { swipeUp() }
        waitForShort(id)
    }

    private fun toA2() {
        waitForShort("A1")
        swipeTo("B1")
        swipeTo("A2")
    }

    private fun pause() {
        compose.onNodeWithTag("short-video").performClick()
        compose.runOnIdle { assertFalse(player.playWhenReady) }
    }

    @Test
    fun `blocking the channel on screen goes to the next Short, also when an earlier one goes with it`() {
        compose.setContent { page() }
        toA2()
        compose.runOnIdle { blockedChannels = setOf("A") }
        waitForShort("C1")
        assertFalse("nothing was skipped", "D1" in catalog.played())
        swipeTo("D1")
    }

    @Test
    fun `blocking the channel of an earlier Short leaves the one on screen alone`() {
        compose.setContent { page() }
        toA2()
        compose.runOnIdle { blockedChannels = setOf("B") }
        waitForShort("A2")
        assertEquals("not started again", 1, catalog.played().count { it == "A2" })
        swipeTo("C1")
    }

    @Test
    fun `a channel blocked on another page is gone after Back, and the Short is the one that was left or the next`() {
        compose.setContent { page() }
        toA2()
        compose.runOnIdle { isOpen = false }
        compose.runOnIdle {
            blockedChannels = setOf("B")
            isOpen = true
        }
        waitForShort("A2")
        compose.runOnIdle { isOpen = false }
        compose.runOnIdle {
            blockedChannels = setOf("A", "B")
            isOpen = true
        }
        waitForShort("C1")
    }

    @Test
    fun `after the system ended the app it opens on the Short that was swiped to`() {
        val app = StateRestorationTester(compose)
        app.setContent { page() }
        toA2()
        store = ViewModelStore()
        app.emulateSavedInstanceStateRestore()
        waitForShort("A2")
        swipeTo("C1")
    }

    @Test
    fun `a paused Short stays paused when the activity is made anew, and the next one plays`() {
        val app = StateRestorationTester(compose)
        app.setContent { page() }
        waitForShort("A1")
        pause()
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        app.emulateSavedInstanceStateRestore()
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitForShort("A1")
        assertFalse(player.playWhenReady)
        swipeTo("B1")
        assertTrue(player.playWhenReady)
    }

    @Test
    fun `an address that ended is asked for again once, and the Short goes on from its place`() {
        compose.setContent { page() }
        waitForShort("A1")
        compose.runOnIdle { player.fail() }
        waitFor { player.loaded.last().endsWith("A1.m3u8?read=2") }
        compose.waitForIdle()
        assertFalse(isThere("shorts-notice"))
        assertEquals(4_000L, player.startsMs.last())
        assertTrue("it played, so it plays on", player.playWhenReady)
        compose.runOnIdle { player.fail() }
        waitFor { isThere("shorts-notice") }
        compose.waitForIdle()
        assertEquals("by itself only once", 2, catalog.read.count { it == "A1" })
        compose.onNodeWithTag("shorts-retry").performClick()
        waitFor { player.loaded.last().endsWith("A1.m3u8?read=3") }
        compose.waitForIdle()
        assertFalse(isThere("shorts-notice"))
    }

    @Test
    fun `the Short after one that failed has its own new address`() {
        compose.setContent { page() }
        waitForShort("A1")
        compose.runOnIdle { player.fail() }
        waitFor { player.loaded.last().endsWith("A1.m3u8?read=2") }
        compose.runOnIdle { player.fail() }
        waitFor { isThere("shorts-notice") }
        swipeTo("B1")
        assertEquals("the first one's error is not its own", 1, catalog.read.count { it == "B1" })
        compose.runOnIdle { player.fail() }
        waitFor { player.loaded.last().endsWith("B1.m3u8?read=2") }
        compose.waitForIdle()
        assertFalse(isThere("shorts-notice"))
    }

    @Test
    fun `a paused Short stays paused with its new address`() {
        compose.setContent { page() }
        waitForShort("A1")
        pause()
        compose.runOnIdle { player.fail() }
        waitFor { player.loaded.last().endsWith("A1.m3u8?read=2") }
        compose.waitForIdle()
        assertFalse(player.playWhenReady)
        swipeTo("B1")
        assertTrue("the next one plays", player.playWhenReady)
    }

    @Test
    fun `the small window shows nothing of the page while the address is asked for again`() {
        compose.setContent { page() }
        waitForShort("A1")
        compose.runOnIdle { window = ShortWindow(isOpen = true) }
        compose.waitForIdle()
        val answer = CompletableDeferred<Unit>()
        catalog.hold = answer
        compose.runOnIdle { player.fail() }
        waitFor { catalog.read.count { it == "A1" } == 2 }
        compose.waitForIdle()
        assertFalse("the page with its Back", isThere("shorts-player"))
        assertTrue(isThere("short-window-waits"))
        answer.complete(Unit)
        waitFor { player.loaded.last().endsWith("A1.m3u8?read=2") }
        compose.waitForIdle()
        assertTrue(isThere("short-video"))
        assertTrue(player.playWhenReady)
    }

    @Test
    fun `after an hour in the small window the Short stops, and playing it starts the hour again`() {
        compose.setContent { page() }
        waitForShort("A1")
        compose.runOnIdle { window = ShortWindow(isOpen = true) }
        compose.waitForIdle()
        val almost = LEFT_ALONE_MS - 60_000
        compose.mainClock.advanceTimeBy(almost, ignoreFrameDuration = true)
        assertTrue(player.playWhenReady)
        compose.runOnIdle { player.pause() }
        compose.waitForIdle()
        compose.runOnIdle { player.play() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(almost, ignoreFrameDuration = true)
        assertTrue("someone was there", player.playWhenReady)
        compose.mainClock.advanceTimeBy(120_000, ignoreFrameDuration = true)
        assertFalse("nobody sees it behind a locked screen", player.playWhenReady)
    }

    @Test
    fun `the small window shows the picture alone, and the Short goes on in it`() {
        compose.setContent { page() }
        waitForShort("A1")
        compose.runOnIdle { window = ShortWindow(isOpen = true) }
        compose.waitForIdle()
        assertTrue(isThere("short-video"))
        for (tag in listOf("short-title", "short-actions", "short-like")) assertFalse(tag, isThere(tag))
        for (name in listOf("Back", "Search")) {
            assertTrue(name, compose.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes().isEmpty())
        }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertTrue("a locked screen stops the activity too, with the window still there", player.playWhenReady)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.runOnIdle { window = ShortWindow() }
        waitForShort("A1")
        assertEquals("the same player goes on", 1, catalog.played().size)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertFalse("without the window the background stops it", player.playWhenReady)
    }

    @Test
    fun `leaving the app opens the window by itself while a Short plays, and not while it is paused`() {
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        val sent = mutableListOf<PictureInPictureParams>()
        val pip = ViewerPictureInPicture(compose.activity, enterMode = { true }, applyParams = { sent += it })
        compose.setContent {
            val controls = rememberPlayerPictureInPicture(pip, player)
            SideEffect { window = ShortWindow(pip = controls) }
            page()
        }
        waitForShort("A1")
        compose.runOnIdle {
            assertTrue(sent.last().isAutoEnterEnabled)
            assertEquals("upright", Rational(9, 16), sent.last().aspectRatio)
            assertTrue("it grows out of the picture", requireNotNull(sent.last().sourceRectHint).height() > 0)
        }
        pause()
        compose.runOnIdle { assertFalse(sent.last().isAutoEnterEnabled) }
    }

    private fun Line.played() = player.loaded.map { it.substringAfterLast('/').substringBefore(".m3u8") }

    /** Everyone's Shorts in one page; the letter of an id is its channel. Each reading of one signs another address. */
    private class Line(vararg ids: String) : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        private val all = ids.map { sampleSafetyVideo(it, it.take(1), "Channel ${it.take(1)}").copy(isShortFormat = true) }
        val read = mutableListOf<String>()

        /** Holds the answers back. */
        var hold: CompletableDeferred<Unit>? = null

        override suspend fun publicShorts(after: String?) = VideoFeedPage(all.drop(all.indexOfFirst { it.id == after } + 1))

        override suspend fun video(id: String): VideoDetail {
            read += id
            val number = read.count { it == id }
            hold?.await()
            return sampleSafetyDetail(playUrl = "https://x.test/$id.m3u8?read=$number")
                .copy(summary = all.first { it.id == id }, isShort = true)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
