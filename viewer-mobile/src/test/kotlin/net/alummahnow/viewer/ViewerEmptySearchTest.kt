package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.DiscoveryExplore
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.search.ViewerSearchScreen
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A search that finished and found nothing: what it says, in which order, and what its suggestions open. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-ldltr-w411dp-h1800dp-xhdpi", application = android.app.Application::class)
class ViewerEmptySearchTest {
    @get:org.junit.Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val opened = mutableListOf<Pair<String, String>>()

    private fun show(catalog: EmptySearchFixture, isBlocked: (String?, String?) -> Boolean = { _, _ -> false }) {
        compose.setContent {
            AunTheme {
                WithFixtureImages {
                    ViewerSearchScreen(catalog, onBack = null, onOpen = { type, id -> opened += type to id }, isBlocked = isBlocked)
                }
            }
        }
    }

    private fun search(text: String) {
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNode(hasSetTextAction()).performTextInput(text)
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size

    private fun top(text: String) = compose.onNodeWithText(text, substring = true).fetchSemanticsNode().positionInRoot.y

    @Test fun `the message, then channels, then topics, in this order`() {
        show(EmptySearchFixture())
        search("zzqqxx")
        val order =
            listOf("No results found", "Check the spelling or try other words.", "New channels", "Quran channel", "Categories", "Fiqh")
        assertEquals(order.map(::top).sorted(), order.map(::top))
        compose.onNodeWithText("Nothing matches “\u2066zzqqxx\u2069”. Check the spelling or try other words.").assertExists()
        assertEquals("nothing to clear", 0, count("Clear filters"))
        compose.onNode(hasText("No results found") and isHeading()).assertExists()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "No results found")).assertExists()
    }

    @Test fun `at most 6 channels and 8 topics, without blocked channels and empty topics`() {
        val channels = List(9) { DiscoveryFixture.channels.first().copy(id = "c$it", name = "Channel $it") }
        val topics = List(11) { DiscoveryFixture.categories.first().copy(value = "t$it", label = mapOf("en" to "Topic $it")) }
        val explore = DiscoveryExplore(topics.mapIndexed { i, t -> if (i == 0) t.copy(count = 0) else t }, channels)
        show(EmptySearchFixture(explore = { explore })) { id, _ -> id == "c0" }
        search("zzqqxx")
        assertEquals(listOf(0, 1, 0), listOf("Channel 0", "Channel 1", "Channel 7").map(::count))
        assertEquals(List(11) { if (it in 1..8) 1 else 0 }, List(11) { count("Topic $it") })
    }

    @Test fun `a channel opens the channel, a topic its videos`() {
        val catalog = EmptySearchFixture()
        show(catalog)
        search("zzqqxx")
        compose.onNodeWithText("Quran channel").performClick()
        assertEquals(listOf("channel" to "channel-0"), opened)
        compose.onNodeWithText("Fiqh").performClick()
        compose.waitForIdle()
        val topic = catalog.searches.last()
        assertEquals(mapOf("type" to "video", "category" to "fiqh"), topic.parameters)
        // That topic is empty here too: no words to quote, and its filter can be cleared.
        assertEquals(1, count("No results found"))
        compose.onAllNodes(hasText("Nothing matches", substring = true)).assertCountEquals(0)
        assertEquals(1, count("Clear filters"))
    }

    @Test fun `back from a topic returns to the words and their filter, then leaves`() {
        val catalog = EmptySearchFixture()
        show(catalog)
        compose.onNodeWithText("Videos").performClick()
        search("zzqqxx")
        assertEquals(mapOf("q" to "zzqqxx", "type" to "video"), catalog.searches.last().parameters)
        compose.onNodeWithText("Fiqh").performClick()
        compose.waitForIdle()
        val back = compose.activity.onBackPressedDispatcher
        assertEquals(true, back.hasEnabledCallbacks())
        compose.runOnUiThread { back.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Nothing matches “\u2066zzqqxx\u2069”", substring = true).assertExists()
        assertEquals("the filter is on again", 1, count("Clear filters"))
        assertEquals("what was read is not asked for again", listOf("video", "fiqh"), catalog.searches.last().parameters.values.toList())
        assertEquals("the next back leaves search", false, back.hasEnabledCallbacks())
    }

    @Test fun `Clear filters searches the same words again without them`() {
        val catalog = EmptySearchFixture(found = { it.type == null })
        show(catalog)
        compose.onNodeWithText("Videos").performClick()
        search("zzqqxx")
        compose.onNodeWithText("Clear filters").performClick()
        compose.waitForIdle()
        assertEquals(mapOf("q" to "zzqqxx"), catalog.searches.last().parameters)
        assertEquals(0, count("No results found"))
        assertEquals(1, count(DiscoveryFixture.videos.first().label("en")))
    }

    @Test fun `suggestions load only when nothing was found, and a new search removes them`() {
        val catalog = EmptySearchFixture(found = { it.text == "Quran" })
        show(catalog)
        search("Quran")
        assertEquals(0, catalog.exploreLoads)
        search("zzqqxx")
        assertEquals(1, catalog.exploreLoads)
        assertEquals(1, count("New channels"))
        compose.onNode(hasSetTextAction()).performTextInput("y")
        assertEquals(listOf(0, 0), listOf("No results found", "New channels").map(::count))
        search("Quran")
        assertEquals(listOf(0, 0), listOf("No results found", "New channels").map(::count))
    }

    @Test fun `suggestions that fail or are empty leave no trace`() {
        show(EmptySearchFixture(explore = { throw CoreError.NotFound("explore") }))
        search("zzqqxx")
        assertEquals(listOf(1, 0, 0, 0), listOf("No results found", "New channels", "Categories", "Retry section").map(::count))
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(0)
    }

    @Test fun `only one list shows alone`() {
        show(EmptySearchFixture(explore = { DiscoveryExplore(categories = DiscoveryFixture.categories) }))
        search("zzqqxx")
        assertEquals(listOf(0, 1), listOf("New channels", "Categories").map(::count))
    }

    @Test fun `a failed search keeps its own Retry`() {
        val catalog = EmptySearchFixture().apply { searchFails = true }
        show(catalog)
        search("zzqqxx")
        assertEquals(listOf(1, 0), listOf("Retry search", "No results found").map(::count))
        assertEquals(0, catalog.exploreLoads)
    }
}
