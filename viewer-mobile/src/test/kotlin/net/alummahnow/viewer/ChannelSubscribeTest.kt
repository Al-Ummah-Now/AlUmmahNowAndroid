package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.discovery.PublicChannelScreen
import net.alummahnow.feature.viewer.terms.ViewerTermsStore
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ChannelSubscribeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `channel subscribe catches ViewerRejected without crashing and shows error`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val viewer = FakeViewerRepository()
        compose.setContent {
            AunTheme {
                PublicChannelScreen(
                    repository = ownerCatalog("other-user"),
                    id = "ch-1",
                    byHandle = false,
                    onOpen = { _, _ -> },
                    viewer = viewer,
                    onSignIn = {}
                )
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Subscribe") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
        }
        viewer.failNext = ViewerRejected(ViewerRejected.FORBIDDEN, 403)
        compose.onNode(hasText("Subscribe") and hasClickAction()).performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Something went wrong. Try again.")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `channel page hides subscribe on the viewer's own channel`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val viewer = FakeViewerRepository()
        compose.setContent {
            AunTheme {
                PublicChannelScreen(
                    repository = ownerCatalog("me"),
                    id = "ch-own",
                    byHandle = false,
                    onOpen = { _, _ -> },
                    viewer = viewer,
                    onSignIn = {},
                    isOwnChannel = { _, ownerUserId -> ownerUserId == "me" }
                )
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Quran channel")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasText("Subscribe")).assertCountEquals(0)
        compose.onAllNodes(hasText("Subscribed")).assertCountEquals(0)
    }

    @Test
    fun `channel page hides subscribe when acting as that channel`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val viewer = FakeViewerRepository().apply {
            commentAuthor = commentAuthor.copy(channelId = "ch-acting")
        }
        compose.setContent {
            AunTheme {
                PublicChannelScreen(
                    repository = ownerCatalog("other-owner"),
                    id = "ch-acting",
                    byHandle = false,
                    onOpen = { _, _ -> },
                    viewer = viewer,
                    onSignIn = {}
                )
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Quran channel")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasText("Subscribe")).assertCountEquals(0)
        compose.onAllNodes(hasText("Subscribed")).assertCountEquals(0)
    }

    @Test
    fun `late channel access hides subscribed and bell even when another account uploaded the video`() {
        val video = runBlocking { WatchChannelCatalog.video(WatchChannelCatalog.MAIN_ID) }.copy(ownerUserId = "importer")
        val community = CommunityHooks(ViewerTermsStore(), ViewerBlockStore()) {}
        val viewer = FakeViewerRepository().apply { subscribed = true }
        val slots = watchEngagementSlots(viewer, "me", {}, community)
        compose.setContent { AunTheme { slots.subscribe(video) } }
        compose.onAllNodes(hasTestTag("engage-bell")).assertCountEquals(0)
        compose.runOnIdle { community.channelsLoaded = true }
        compose.onAllNodes(hasTestTag("engage-bell")).assertCountEquals(1)
        compose.runOnIdle { community.ownChannels = setOf("managed", "c-nur") }
        compose.onAllNodes(hasTestTag("engage-bell")).assertCountEquals(0)
        compose.onAllNodes(hasTestTag("engage-subscribed")).assertCountEquals(0)
        compose.onAllNodes(hasTestTag("engage-subscribe")).assertCountEquals(0)
    }

    @Test
    fun `signed out viewers see subscribe immediately even after an account managed this channel`() {
        val video = runBlocking { WatchChannelCatalog.video(WatchChannelCatalog.MAIN_ID) }.copy(ownerUserId = "me")
        val community = CommunityHooks(ViewerTermsStore(), ViewerBlockStore()) {}
        community.ownChannels = setOf("c-nur")
        val slots = watchEngagementSlots(FakeViewerRepository(), null, {}, community)
        compose.setContent { AunTheme { slots.subscribe(video) } }
        compose.onAllNodes(hasTestTag("engage-subscribe")).assertCountEquals(1)
    }

    @Test
    fun `a channel helper acting as another identity cannot subscribe`() {
        val video = runBlocking { WatchChannelCatalog.video(WatchChannelCatalog.MAIN_ID) }.copy(ownerUserId = "me")
        val community = CommunityHooks(ViewerTermsStore(), ViewerBlockStore()) {}
        community.ownChannels = setOf("c-nur")
        community.channelsLoaded = true
        val viewer = FakeViewerRepository().apply { commentAuthor = commentAuthor.copy(channelId = "another") }
        val slots = watchEngagementSlots(viewer, "me", {}, community)
        compose.setContent { AunTheme { slots.subscribe(video) } }
        compose.onAllNodes(hasTestTag("engage-subscribe")).assertCountEquals(0)
        compose.runOnIdle { community.ownChannels = setOf("another") }
        compose.onAllNodes(hasTestTag("engage-subscribe")).assertCountEquals(1)
    }

    private fun ownerCatalog(ownerUserId: String): CatalogRepository =
        object : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
            override suspend fun publicChannel(id: String, byHandle: Boolean): PublicChannel {
                val base = DiscoveryFixture.channel(id)
                return base.copy(channel = base.channel.copy(userId = ownerUserId, avatarUrl = null, coverUrl = null))
            }

            override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?) =
                PublicChannelPage(emptyList())
        }
}
