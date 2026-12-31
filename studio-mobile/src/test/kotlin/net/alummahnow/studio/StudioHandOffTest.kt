package net.alummahnow.studio

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.links.StudioHandOff
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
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

    private fun show() {
        val studios = listOf("a", "b").associateWith { FakeStudioRepository(StudioChannel("c$it", "Channel $it")) }
        val container = FakeContainer(folder.root, session, studios)
        compose.setContent {
            AunTheme { StudioApp(container, MutableSharedFlow(), openInBrowser = { opened.add(it) }, handOffs = handOffs) }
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
        compose.waitUntil(TIMEOUT_MS) { session.active.value?.userId == "b" }
        waitFor("upload-pick")
        assertTrue(opened.isEmpty())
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
