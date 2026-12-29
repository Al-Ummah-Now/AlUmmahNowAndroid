package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Subscriptions and All subscriptions in the app's own shell, over the server's real answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerSubscriptionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val channel = "subscription-channel"
    private val item = "subscription-item"

    private fun open(server: SubscriptionServer, arabic: Boolean = false, qualifiers: String = DiscoveryFrameDevice.PHONE.qualifiers) {
        RuntimeEnvironment.setQualifiers("${if (arabic) "ar-ldrtl" else "en-ldltr"}-$qualifiers")
        val catalog = object : CatalogRepository by BrandCatalog(arabic) {
            override suspend fun publicChannel(id: String, byHandle: Boolean) = DiscoveryFixture.channel(id)
        }
        compose.setContent {
            AunTheme { DiscoveryFrameShell(catalog, "subscriptions", arabic, server.repository()) }
        }
    }

    private fun wait(matcher: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(matcher: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

    /** What a screen reader says for each node with [tag], without the marks that isolate a name. */
    private fun spoken(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().map { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty().filterNot { it in ISOLATES }
    }

    private fun openAll(server: SubscriptionServer, count: String) {
        open(server)
        wait(hasTestTag(channel))
        compose.onNodeWithTag("subscription-row-heading").performClick()
        wait(hasText(count) and hasTestTag("subscriptions-total"))
        wait(hasTestTag(item))
    }

    @Test
    fun `the channels are at the top in the server's order, live and new said and counted`() {
        open(SubscriptionServer(SubscriptionServer.seven))
        wait(hasTestTag(channel))
        wait(hasText("Surat Al-Kahf recitation"))
        assertEquals("Quran channel, live now", spoken(channel)[0])
        assertEquals("Islamic history, new videos", spoken(channel)[1])
        compose.onNodeWithText("Your channels").assertIsDisplayed()
        compose.onNodeWithText("7 channels").assertIsDisplayed()
        compose.onNodeWithTag("subscription-row-channels").performScrollToNode(hasTestTag("subscription-row-all"))
        assertEquals("Stories for children", spoken(channel).last())
    }

    @Test
    fun `Arabic has the Arabic names, words and numbers`() {
        open(SubscriptionServer(SubscriptionServer.seven), arabic = true)
        wait(hasTestTag(channel))
        assertEquals("قناة القرآن، مباشر الآن", spoken(channel)[0])
        compose.onNodeWithText("قنواتك").assertIsDisplayed()
        compose.onNodeWithText("٧", substring = true).assertIsDisplayed()
    }

    @Test
    fun `every channel of many is reached, page after page`() {
        val server = SubscriptionServer(SubscriptionServer.many(70))
        open(server)
        wait(hasTestTag(channel))
        val row = compose.onNodeWithTag("subscription-row-channels")
        compose.waitUntil(10_000) {
            row.performScrollToNode(hasTestTag("subscription-row-all"))
            spoken(channel).lastOrNull() == "Lessons, part 70"
        }
        assertEquals(
            listOf("page=1&pageSize=30", "page=2&pageSize=30", "page=3&pageSize=30").map { "GET ${SubscriptionServer.MENU} $it" },
            server.calls.filter { SubscriptionServer.MENU in it }
        )
    }

    @Test
    fun `channels that could not be read say so and can be tried again, beside the videos`() {
        val server = SubscriptionServer(SubscriptionServer.seven).apply { down += SubscriptionServer.MENU }
        open(server)
        wait(hasText("Your channels could not be loaded."))
        wait(hasText("Surat Al-Kahf recitation"))
        server.down.clear()
        compose.onNodeWithTag("subscription-row-retry").performClick()
        wait(hasTestTag(channel))
        waitGone(hasText("Your channels could not be loaded."))
    }

    @Test
    fun `videos that could not be read leave the channels and can be tried again`() {
        val server = SubscriptionServer(SubscriptionServer.seven).apply { down += SubscriptionServer.FEED }
        open(server)
        wait(hasTestTag(channel))
        wait(hasText("Try again"))
        server.down.clear()
        compose.onNodeWithText("Try again").performClick()
        wait(hasText("Surat Al-Kahf recitation"))
    }

    @Test
    fun `someone without subscriptions is told so and led to channels`() {
        open(SubscriptionServer(emptyList(), videos = false))
        wait(hasText("You are not subscribed to any channel yet"))
        compose.onAllNodesWithTag("subscription-row").assertCountEquals(0)
        compose.onNodeWithText("Discover channels").performClick()
        waitGone(hasText("You are not subscribed to any channel yet"))
    }

    @Test
    fun `someone with subscriptions and no videos is not told to subscribe`() {
        open(SubscriptionServer(SubscriptionServer.seven, videos = false))
        wait(hasText("No videos from your channels yet"))
        wait(hasTestTag(channel))
        compose.onAllNodes(hasText("not subscribed", substring = true)).assertCountEquals(0)
    }

    @Test
    fun `opening a channel tells the server and takes its new mark away`() {
        val server = SubscriptionServer(SubscriptionServer.seven)
        open(server)
        wait(hasTestTag(channel))
        compose.onAllNodesWithTag(channel)[1].performClick()
        val visit = """POST ${SubscriptionServer.VISITS} {"target":"channel","channelId":"history"}"""
        compose.waitUntil(10_000) { visit in server.calls }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        wait(hasTestTag(channel))
        assertEquals("Islamic history", spoken(channel)[1])
    }

    @Test
    fun `All subscriptions shows the same channels as cards or as rows without reading them again`() {
        val server = SubscriptionServer(SubscriptionServer.seven)
        openAll(server, "7 channels")
        compose.onNodeWithTag("subscriptions-view-grid").assertIsSelected()
        val reads = server.calls.size
        assertTrue(spoken("subscription-open")[0].startsWith("Quran channel, live now, 1.8K subscribers"))
        compose.onNodeWithTag("subscriptions-view-list").performClick().assertIsSelected()
        wait(hasTestTag("subscriptions-list"))
        assertTrue(spoken("subscription-open")[1], spoken("subscription-open")[1].endsWith("New video 2 days ago"))
        assertEquals(reads, server.calls.size)
        // The choice stays for the next visit
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        wait(hasTestTag(channel))
        compose.onNodeWithTag("subscription-row-heading").performClick()
        wait(hasTestTag("subscriptions-list"))
    }

    @Test
    fun `All subscriptions reads on to the last channel`() {
        val server = SubscriptionServer(SubscriptionServer.many(60))
        openAll(server, "60 channels")
        compose.waitUntil(10_000) {
            compose.onNode(hasScrollToNodeAction() and hasTestTag("subscriptions-grid"))
                .performScrollToNode(hasTestTag("subscriptions-more") or hasContentDescription("Lessons, part 60", substring = true))
            spoken("subscription-open").any { "Lessons, part 60" in it }
        }
        assertEquals(3, server.calls.count { it.startsWith("GET ${SubscriptionServer.LIST} filter=all") })
    }

    @Test
    fun `search, filter and sort are the server's, and nothing found has a way back`() {
        val server = SubscriptionServer(SubscriptionServer.seven)
        openAll(server, "7 channels")
        compose.onNodeWithTag("subscriptions-filter-live").performClick()
        waitGone(hasContentDescription("Islamic history", substring = true) and hasTestTag("subscription-open"))
        compose.onNodeWithTag("subscriptions-filter-all").performClick()
        compose.onNodeWithTag("subscriptions-sort").performClick()
        compose.onNodeWithText("Name").performClick()
        compose.waitUntil(10_000) { spoken("subscription-open").firstOrNull()?.startsWith("Al Ummah Now") == true }
        compose.onNodeWithTag("subscriptions-search").performTextInput("zzz")
        wait(hasText("No channel matches your search."))
        compose.onNodeWithTag("subscriptions-no-match-action").performClick()
        wait(hasTestTag(item))
        assertTrue(server.calls.any { it == "GET ${SubscriptionServer.LIST} filter=all&page=1&pageSize=24&q=zzz&sort=name" })
    }

    @Test
    fun `an unsubscribe asks, is gone everywhere, and Undo puts the channel back in its place with its bell`() {
        val server = SubscriptionServer(SubscriptionServer.seven)
        openAll(server, "7 channels")
        compose.onAllNodesWithTag("subscription-unsubscribe")[1].performClick()
        wait(hasTestTag("confirm-dialog"))
        assertTrue(server.calls.none { it.startsWith("DELETE") })
        compose.onNodeWithTag("confirm-ok").performClick()
        wait(hasText("6 channels"))
        assertTrue("DELETE /api/channels/history/subscriptions scope=all" in server.calls)
        compose.onNodeWithTag("subscriptions-undo-button").performClick()
        wait(hasText("7 channels"))
        assertTrue(spoken("subscription-open")[1].startsWith("Islamic history"))
        assertEquals(
            listOf("POST /api/channels/history/subscriptions", """PUT /api/notifications/channels/history/bell {"bell":"all"}"""),
            server.calls.filter { it.startsWith("POST") || it.startsWith("PUT") }
        )
        compose.onAllNodesWithTag("subscription-unsubscribe").onFirst().performClick()
        compose.onNodeWithTag("confirm-ok").performClick()
        wait(hasText("6 channels"))
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        wait(hasTestTag(channel))
        wait(hasText("6 channels") and hasAnyAncestor(hasTestTag("subscriptions")))
        assertEquals("Islamic history", spoken(channel)[0])
    }

    @Test
    fun `All subscriptions that could not be read is tried again, and a later page keeps what is there`() {
        val server = SubscriptionServer(SubscriptionServer.many(40))
        open(server)
        wait(hasTestTag(channel))
        server.down += SubscriptionServer.LIST
        compose.onNodeWithTag("subscription-row-heading").performClick()
        wait(hasText("Your subscriptions could not be loaded."))
        server.down.clear()
        compose.onNodeWithTag("subscriptions-failed-action").performClick()
        wait(hasTestTag(item))
        server.down += SubscriptionServer.LIST
        compose.onNodeWithTag("subscriptions-grid").performScrollToNode(hasTestTag("subscriptions-more"))
        wait(hasText("More channels could not be loaded."))
        assertTrue(spoken("subscription-open").isNotEmpty())
        server.down.clear()
        compose.onNodeWithTag("subscriptions-more").performClick()
        waitGone(hasText("More channels could not be loaded."))
    }

    private companion object {
        const val ISOLATES = "\u2066\u2067\u2068\u2069\u200E\u200F"
    }
}
