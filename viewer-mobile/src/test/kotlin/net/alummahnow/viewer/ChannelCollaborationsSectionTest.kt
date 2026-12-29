package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.PublicChannelSection
import net.alummahnow.core.bridge.catalog.PublicChannelSectionContent
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.discovery.PublicChannelScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The section of videos a channel is credited on, on its Home tab. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ChannelCollaborationsSectionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun video(id: String, date: String, short: Boolean = false) =
        DiscoveryEntity(id, title = id, channelId = "owner", channelName = "Owner", publishedAt = date, isShort = short)

    private val videos = listOf(video("Oldest", "2026-12-01T10:00:00Z"), video("Newest", "2026-12-20T10:00:00Z"))
    private val short = video("Short", "2026-12-15T10:00:00Z", short = true)
    private val recording = LiveStream(
        id = "Recording",
        title = "Recording",
        status = LiveStatus.ENDED,
        channelId = "owner",
        channelName = "Owner",
        startedAt = Instant.parse("2026-12-10T09:00:00Z"),
        endedAt = Instant.parse("2026-12-10T10:00:00Z"),
        hasRecording = true
    )
    private val all = PublicChannelSectionContent(videos = videos + short, streams = listOf(recording))

    private fun show(section: PublicChannelSection, language: String = "en-ldltr", blocked: String? = null) {
        RuntimeEnvironment.setQualifiers("$language-w1280dp-h1000dp-land-mdpi")
        val catalog = object : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
            override suspend fun publicChannel(id: String, byHandle: Boolean) = PublicChannel(
                channel = DiscoveryEntity("c1", name = "Channel"),
                tabs = listOf(PublicChannelTab("home", "Home")),
                defaultTab = "home",
                sections = listOf(section)
            )
            override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?) =
                PublicChannelPage(listOf(video("Fallback", "2026-12-02T10:00:00Z")))
        }
        compose.setContent {
            AunTheme {
                PublicChannelScreen(catalog, "c1", byHandle = false, onOpen = { _, _ -> }, isBlocked = { id, _ -> id == blocked })
            }
        }
    }

    private fun section(title: String? = null, content: PublicChannelSectionContent = all, words: Map<String, String> = emptyMap()) =
        PublicChannelSection("s1", "collaborations", title = title, titleLocalized = words, populatedContent = content)

    private fun wait(text: String) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun none(text: String) = compose.onAllNodes(hasText(text, substring = true, ignoreCase = true)).assertCountEquals(0)

    @Test
    fun `a section without a title has the app's own word`() {
        show(section())
        wait("Collaborations")
    }

    @Test
    fun `the stored type name is never shown`() {
        show(section("collaborations section"))
        wait("Collaborations")
        none("collaborations section")
    }

    @Test
    fun `an Arabic page has the Arabic word, whatever is stored`() {
        show(section("collaborations section"), "ar-ldrtl")
        wait("التعاونات")
        none("collaborations")
    }

    @Test
    fun `the server's word for the type follows the page's language, not the request's`() {
        show(section("Collaborations", words = mapOf("en" to "Collaborations", "ar" to "التعاونات")), "ar-ldrtl")
        wait("التعاونات")
        none("collaborations")
    }

    @Test
    fun `a title of the channel's own stays`() {
        show(section("Guest lessons"))
        wait("Guest lessons")
        none("collaborations")
    }

    @Test
    fun `videos, Shorts and recordings are one row, newest first`() {
        show(section())
        wait("Newest")
        val places = listOf("Oldest", "Recording", "Short", "Newest").associateWith { title ->
            compose.onNode(hasText(title), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        }
        assertEquals(listOf("Newest", "Short", "Recording", "Oldest"), places.entries.sortedBy { it.value.left }.map { it.key })
        assertEquals("one row", 1, places.values.map { it.top }.toSet().size)
    }

    @Test
    fun `an empty section has no heading, and the channel's own videos show`() {
        show(section(content = PublicChannelSectionContent()))
        wait("Fallback")
        none("collaborations")
    }

    @Test
    fun `a section of blocked channels only is an empty one`() {
        show(section(), blocked = "owner")
        // Everything here is from the blocked channel, the fallback too
        wait("No results found")
        none("collaborations")
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
