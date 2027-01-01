package net.alummahnow.studio

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.links.StudioHandOff
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Studio and Upload tapped in the viewer app: the same account and channel here, where it is signed in. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "en-ldltr-w411dp-h2400dp-port-mdpi")
class StudioHandOffTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val session = FakeSession("a", "b")
    private val opened = mutableListOf<String>()
    private val handOffs = MutableSharedFlow<StudioHandOff>(extraBufferCapacity = 1)
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 1)

    private fun show() {
        val studios = listOf("a", "b").associateWith { FakeStudioRepository(StudioChannel("c$it", "Channel $it")) }
        studios.getValue("a").videos = listOf(StudioVideo("vid", "Upload", isPublic = false, channelId = "ca"))
        val container = FakeContainer(folder.root, session, studios)
        compose.setContent {
            AunTheme { StudioApp(container, MutableSharedFlow(), openInBrowser = { opened.add(it) }, links = links, handOffs = handOffs) }
        }
        waitFor("tab-create")
    }

    private fun waitFor(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun fromTheViewer(account: String?, channel: String, upload: Boolean) = compose.runOnIdle {
        handOffs.tryEmit(StudioHandOff("https://${BuildConfig.WEB_HOST}/en/studio/$channel", account, upload))
    }

    @Test
    fun uploadInTheViewerOpensUploadHere() {
        show()
        fromTheViewer("a", "ca", upload = true)
        waitFor("upload-pick")
        assertEquals("a", session.active.value?.userId)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun theViewersAccountIsTheOneThatOpens() {
        show()
        fromTheViewer("b", "cb", upload = true)
        waitForWords("Switch to ")
        assertEquals("not before the person says so", "a", session.active.value?.userId)
        compose.onNodeWithText("Switch").performClick()
        compose.waitUntil(TIMEOUT_MS) { session.active.value?.userId == "b" }
        waitFor("upload-pick")
        assertTrue(opened.isEmpty())
    }

    /** Any app and any web page can send it. */
    @Test
    fun refusingTheSwitchChangesNothing() {
        show()
        fromTheViewer("b", "cb", upload = true)
        waitForWords("Switch to ")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals("a", session.active.value?.userId)
        assertTrue(isGone("upload-pick") && isGone("confirm-ok"))
        // And it does not come back with the next link
        fromTheViewer("a", "ca", upload = false)
        compose.waitForIdle()
        assertTrue(isGone("upload-pick") && isGone("confirm-ok"))
    }

    @Test
    fun anAccountThatCannotBeOpenedLeavesStudioWhereItIs() {
        session.switchError = IllegalStateException("keys cannot be read")
        show()
        fromTheViewer("b", "cb", upload = false)
        waitForWords("Switch to ")
        compose.onNodeWithText("Switch").performClick()
        waitForWords("You use another account")
        assertEquals("a", session.active.value?.userId)
        compose.onNodeWithTag("tab-create").assertExists()
    }

    /** The tap in the viewer, and a link that was tapped anywhere. */
    @Test
    fun changesThatAreNotSavedAreAskedAbout() {
        show()
        val page = "https://${BuildConfig.WEB_HOST}/en/studio/ca"
        val arrivals = listOf<() -> Unit>(
            { fromTheViewer("a", "ca", upload = true) },
            { compose.runOnIdle { links.tryEmit(page) } },
            { compose.runOnIdle { links.tryEmit("https://${BuildConfig.WEB_HOST}/en/settings/channel-invites") } }
        )
        for (arrive in arrivals) {
            openTheEditorAndChangeIt()
            arrive()
            waitForWords("Discard changes?")
            compose.onNodeWithText("Cancel").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("edit-title").assertTextContains("Another title")
            arrive()
            waitForWords("Discard changes?")
            compose.onNodeWithText("Discard").performClick()
            compose.waitUntil(TIMEOUT_MS) { isGone("edit-title") }
            assertTrue(isGone("confirm-ok"))
        }
    }

    @Test
    fun anotherAccountIsAskedAboutAfterTheChanges() {
        show()
        openTheEditorAndChangeIt()
        fromTheViewer("b", "cb", upload = true)
        waitForWords("Discard changes?")
        assertEquals("a", session.active.value?.userId)
        compose.onNodeWithText("Discard").performClick()
        waitForWords("Switch to ")
        compose.onNodeWithText("Switch").performClick()
        waitFor("upload-pick")
        assertEquals("b", session.active.value?.userId)
    }

    /** Started again from Recents, the app gets the same intent with this flag: it was answered then. */
    @Test
    fun anOldTapIsNotAnsweredAgain() {
        val tap = Intent(Intent.ACTION_VIEW, Uri.parse("https://${BuildConfig.WEB_HOST}/en/studio/ca"))
            .putExtra(StudioHandOff.EXTRA_ACCOUNT, "a")
            .putExtra(StudioHandOff.EXTRA_UPLOAD, true)
        assertEquals(StudioHandOff(tap.dataString!!, "a", upload = true), tap.studioHandOff())
        assertNull(tap.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY).studioHandOff())
    }

    private fun openTheEditorAndChangeIt() {
        compose.runOnIdle { links.tryEmit("https://${BuildConfig.WEB_HOST}/en/studio/ca/content/videos/vid/edit") }
        waitFor("edit-title")
        // What was discarded before is gone
        compose.onNodeWithTag("edit-title").assertTextContains("Upload")
        compose.onNodeWithTag("edit-title").performTextReplacement("Another title")
        compose.waitForIdle()
    }

    private fun isGone(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()

    private fun waitForWords(text: String) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun anAccountThatIsNotSignedInHereIsSaidAndNothingChanges() {
        show()
        fromTheViewer("z", "cz", upload = false)
        val label = session.active.value!!.label
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasText("Here you are signed in as", substring = true) and hasText(label, substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("a", session.active.value?.userId)
        assertTrue("the website is not opened for the other account's channel", opened.isEmpty())
        compose.onNodeWithTag("tab-create").assertExists()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
