package net.alummahnow.viewer

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The phone's bar, the rail of a wide window and More (wiki AUN-FEED-RANKING §10.3). Real fonts: the bar measures its labels. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerBrowseTabsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(signedIn: Boolean = false, qualifiers: String = "en-ldltr-w411dp-h900dp-port") {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val session = FakeAccountSession().apply { if (signedIn) sign(FakeAccountSession.SALMA) }
        val container = if (signedIn) SignInContainer(context, session) else Guest(context)
        compose.setContent { AunTheme { ViewerNavHost(container, false, emptyFlow(), {}, { true }, rememberPlayer = { null }) } }
        compose.waitForIdle()
    }

    /** The bar's or the rail's places, by the text or the spoken name they have. */
    private fun places() = compose.onAllNodes(isSelectable()).fetchSemanticsNodes().map { node ->
        val config = node.config
        config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
            ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty()
    }

    private fun tab(name: String) = compose.onNode(hasText(name) and isSelectable())

    /** Not the link at the end of Home. */
    private fun exploreInMore() = compose.onNode(hasText("Explore") and !hasTestTag("explore-link"))

    private fun waitForTag(tag: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun aGuestHasTheFivePlaces() {
        show()
        assertEquals(PHONE, places())
        tab("Home").assertIsSelected()
    }

    @Test fun anAccountHasTheSameFive() {
        show(signedIn = true)
        assertEquals(PHONE, places())
    }

    @Test fun aWideWindowKeepsExploreAfterShorts() {
        show(qualifiers = "en-ldltr-w1024dp-h800dp-land")
        assertEquals(listOf("Home", "Shorts", "Explore", "Subscriptions", "You", "More"), places())
        tab("Explore").performClick()
        tab("Explore").assertIsSelected()
    }

    @Test fun exploreIsTheFirstEntryOfMoreAndMoreIsCurrentThere() {
        show()
        tab("More").performClick()
        val explore = exploreInMore().assertIsDisplayed()
        val settings = compose.onNodeWithText("Settings").fetchSemanticsNode()
        assertTrue(explore.fetchSemanticsNode().positionOnScreen.y < settings.positionOnScreen.y)
        explore.performClick()
        compose.waitForIdle()
        tab("More").assertIsSelected()
    }

    @Test fun anAppClosedOnExploreOpensThereAgain() {
        val restored = StateRestorationTester(compose)
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h900dp-port")
        val container = Guest(ApplicationProvider.getApplicationContext())
        restored.setContent { AunTheme { ViewerNavHost(container, false, emptyFlow(), {}, { true }, rememberPlayer = { null }) } }
        tab("More").performClick()
        exploreInMore().performClick()
        compose.waitForIdle()
        restored.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        tab("More").assertIsSelected()
    }

    @Test fun homeAndSearchLinkToExplore() {
        show()
        waitForTag("aun-video-card")
        val page = compose.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("New")))
        page.performScrollToNode(hasTestTag("explore-link"))
        compose.onNodeWithTag("explore-link").performClick()
        compose.waitForIdle()
        tab("More").assertIsSelected()
        compose.onAllNodes(hasContentDescription("Search")).onFirst().performClick()
        waitForTag("explore-link")
        compose.onNodeWithTag("explore-link").performClick()
        compose.waitForIdle()
        tab("More").assertIsSelected()
    }

    @Test fun aGuestSignsInOnThePageOfThePlace() {
        show()
        for ((name, says) in listOf(
            "Subscriptions" to "Sign in to see new videos from the channels you subscribe to.",
            "You" to "Sign in to see your history, playlists and saved videos."
        )) {
            tab(name).performClick()
            waitForTag("sign-in-page")
            compose.onNodeWithText(says).assertIsDisplayed()
            tab(name).assertIsSelected()
        }
    }

    @Test fun atTwiceTheTextSizeNoLabelIsCut() {
        RuntimeEnvironment.setFontScale(2f)
        show()
        assertEquals("the icons keep their spoken names", PHONE, places())
        assertTrue(compose.onAllNodes(hasText("Subscriptions") and isSelectable()).fetchSemanticsNodes().isEmpty())
    }

    private class Guest(context: Context) : ViewerContainer {
        override val catalog = BrandCatalog()
        override val live = NoLive()
        override val displayPrefs = DisplayPrefsStore(context)
        override val blockStore = ViewerBlockStore()
    }

    private companion object {
        val PHONE = listOf("Home", "Shorts", "Subscriptions", "You", "More")
    }
}
