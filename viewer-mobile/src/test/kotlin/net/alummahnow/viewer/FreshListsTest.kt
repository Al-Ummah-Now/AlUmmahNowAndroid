package net.alummahnow.viewer

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.ExploreTrending
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.core.bridge.catalog.PublicPlaylist
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.LiveEventType
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.viewer.SubscriptionChange
import net.alummahnow.core.bridge.viewer.SubscriptionChanges
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/**
 * A list is kept for Back, but never for too long: not past its age, not past a refresh or a change of the subscriptions,
 * and never as a failure. Every reading here has its own number, and the number on screen says which one it is.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class FreshListsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val links = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val catalog = Numbered()
    private val live = NumberedLive()
    private val subscriptions = mutableListOf<String?>()
    private val blocks = ViewerBlockStore()

    private fun show(route: String? = null, signedIn: Boolean = false) {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h900dp-port")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val catalog = catalog
        val live = live
        val container = if (signedIn) {
            val account = SignInContainer(context, FakeAccountSession().apply { sign(FakeAccountSession.SALMA) })
            object : ViewerContainer by account {
                override val catalog = catalog
                override fun viewerFor(userId: String?, channelId: String?): ViewerRepository? =
                    account.viewerFor(userId, channelId)?.let(::Subscribed)
            }
        } else {
            object : ViewerContainer {
                override val catalog = catalog
                override val live = live
                override val displayPrefs = DisplayPrefsStore(context)
                override val blockStore = blocks
            }
        }
        compose.setContent {
            AunTheme { ViewerNavHost(container, inPip = false, links, onFullscreen = {}, { true }, rememberPlayer = { null }) }
        }
        compose.waitForIdle()
        if (route != null) go(route)
    }

    private fun go(route: String) {
        compose.waitForIdle()
        links.tryEmit(route)
        compose.waitForIdle()
    }

    private fun back() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** To another page for [time], and back. */
    private fun away(time: Duration = Duration.ofMinutes(1), to: String = Routes.channel("other"), change: () -> Unit = {}) {
        go(to)
        compose.runOnIdle {
            change()
            ShadowSystemClock.advanceBy(time)
        }
        back()
    }

    private fun isThere(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(text: String) = compose.waitUntil("\"$text\"", TIMEOUT_MS) { isThere(text) }

    private fun pullDown(on: String) {
        compose.onAllNodes(hasText(on)).onFirst().performTouchInput { swipe(center, center + Offset(0f, 350f), 400) }
        compose.waitForIdle()
    }

    private fun retry() = compose.onAllNodes(hasText("Try again")).onFirst().performClick()

    @Test
    fun `Home's Latest is the same after a short while, and read again after half an hour`() {
        show()
        waitFor("Latest 1")
        away()
        waitFor("Latest 1")
        // Each way back is short, and together they are long: the age counts from the reading
        repeat(4) { away(Duration.ofMinutes(9)) }
        waitFor("Latest 2")
    }

    @Test
    fun `pulling Home down reads Latest again`() {
        show()
        waitFor("Latest 1")
        pullDown("Latest 1")
        waitFor("Latest 2")
        assertTrue("the old ones are gone", !isThere("Latest 1"))
    }

    @Test
    fun `Latest leaves Shorts out, whatever the server sends`() {
        show()
        waitFor("Latest 1")
        assertTrue(!isThere("Short among them"))
    }

    @Test
    fun `a Latest that failed is read again on the way back`() {
        catalog.isAway = true
        show()
        compose.waitForIdle()
        away { catalog.isAway = false }
        waitFor("Latest 1")
    }

    @Test
    fun `the subscriptions' videos are read again after a channel came or went`() {
        show(Routes.SUBSCRIPTIONS, signedIn = true)
        waitFor("Subscribed 1")
        away()
        waitFor("Subscribed 1")
        away { SubscriptionChanges.tell(SubscriptionChange.Unsubscribed("ch-1")) }
        waitFor("Subscribed 2")
        away { SubscriptionChanges.tell(SubscriptionChange.Subscribed("ch-1")) }
        waitFor("Subscribed 3")
        // Only looking at a channel changes nothing
        away { SubscriptionChanges.tell(SubscriptionChange.Visited("ch-1")) }
        waitFor("Subscribed 3")
        assertEquals(3, subscriptions.size)
    }

    @Test
    fun `pulling the subscriptions down reads them again`() {
        show(Routes.SUBSCRIPTIONS, signedIn = true)
        waitFor("Subscribed 1")
        pullDown("Subscribed 1")
        waitFor("Subscribed 2")
    }

    @Test
    fun `a channel that was refreshed stays so after Back`() {
        show(Routes.channel("ch-1"))
        waitFor("On ch-1, 1")
        pullDown("On ch-1, 1")
        waitFor("On ch-1, 2")
        // A link to another channel would take this one's place
        away(to = Routes.playlist("p1"))
        waitFor("On ch-1, 2")
        assertTrue(!isThere("On ch-1, 1"))
    }

    @Test
    fun `a playlist that came on Try again is there after Back`() {
        catalog.isAway = true
        show(Routes.playlist("p1"))
        compose.waitUntil(TIMEOUT_MS) { catalog.playlists == 1 }
        catalog.isAway = false
        retry()
        waitFor("In the list 2")
        away()
        waitFor("In the list 2")
        assertEquals("kept", 2, catalog.playlists)
    }

    @Test
    fun `a playlist that failed is read again on the way back`() {
        catalog.isAway = true
        show(Routes.playlist("p1"))
        compose.waitUntil(TIMEOUT_MS) { catalog.playlists == 1 }
        away { catalog.isAway = false }
        waitFor("In the list 2")
    }

    @Test
    fun `what is live on Explore is read again after a minute away, and after a failure`() {
        show()
        // Home asks too
        val before = live.reads
        live.isAway = true
        go(Routes.EXPLORE)
        compose.waitUntil(TIMEOUT_MS) { live.reads == before + 1 }
        away(Duration.ofSeconds(1)) { live.isAway = false }
        waitFor("On air ${before + 2}")
        away(Duration.ofSeconds(20))
        waitFor("On air ${before + 2}")
        assertEquals(before + 2, live.reads)
        away(Duration.ofSeconds(61))
        waitFor("On air ${before + 3}")
    }

    @Test
    fun `All Shorts stops after five pages of blocked channels, and its button goes on`() {
        blocks.blockChannel("blocked", "Blocked")
        show(Routes.ALL_SHORTS)
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag("all-shorts-more")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(5, catalog.shorts)
        compose.onNodeWithTag("all-shorts-more").performClick()
        waitFor("An open Short")
        assertEquals(8, catalog.shorts)
    }

    private inner class Subscribed(own: ViewerRepository) : ViewerRepository by own {
        override suspend fun subscriptionFeed(cursor: String?): VideoFeedPage {
            subscriptions += cursor
            return VideoFeedPage(listOf(sampleSafetyVideo("v1", "ch-1", "One", "Subscribed ${subscriptions.size}")))
        }
    }

    private class NumberedLive(own: LiveRepository = NoLive()) : LiveRepository by own {
        var reads = 0
        var isAway = false
        override suspend fun streams(status: LiveStatus, event: LiveEventType?): List<LiveStream> {
            reads++
            if (isAway) throw CoreError.Network(IOException("away"))
            return listOf(sampleSafetyStream("live", "ch-1", "One").copy(title = "On air $reads"))
        }
    }

    private class Numbered : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        var isAway = false
        var playlists = 0
        var shorts = 0
        private var latest = 0
        private val contents = mutableMapOf<String, Int>()

        private fun clip(title: String, channel: String = "ch-1") = sampleSafetyVideo(title, channel, "Channel $channel", title)

        override suspend fun rankedHomeRails(language: String) = homeRails()
        override suspend fun homeRails() = listOf(Rail(RailKind.RECENT, listOf(clip("In a row"))))
        override suspend fun exploreTrending(language: String?) = ExploreTrending(emptyList(), null)

        override suspend fun newestVideos(cursor: String?): VideoFeedPage {
            if (isAway) throw CoreError.Network(IOException("away"))
            latest++
            return VideoFeedPage(listOf(clip("Latest $latest"), clip("Short among them").copy(isShortFormat = true)))
        }

        /** Seven pages of a blocked channel, then one of another. */
        override suspend fun publicShorts(after: String?): VideoFeedPage {
            if (after == null) shorts = 0
            shorts++
            val channel = if (shorts < 8) "blocked" else "ch-1"
            val title = if (shorts < 8) "Hidden $shorts" else "An open Short"
            return VideoFeedPage(listOf(clip(title, channel).copy(isShortFormat = true)), "p$shorts".takeIf { shorts < 8 })
        }

        override suspend fun publicChannel(id: String, byHandle: Boolean) =
            PublicChannel(DiscoveryEntity(id, name = "Channel $id"), listOf(PublicChannelTab("videos", "Videos")), "videos", emptyList())

        override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?): PublicChannelPage {
            val count = (contents[channelId] ?: 0) + 1
            contents[channelId] = count
            return PublicChannelPage(listOf(DiscoveryEntity("v-$channelId", title = "On $channelId, $count", channelId = channelId)))
        }

        override suspend fun publicPlaylist(id: String): PublicPlaylist {
            playlists++
            if (isAway) throw CoreError.Network(IOException("away"))
            return PublicPlaylist(DiscoveryEntity(id, title = "List"), listOf(clip("In the list $playlists")))
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
