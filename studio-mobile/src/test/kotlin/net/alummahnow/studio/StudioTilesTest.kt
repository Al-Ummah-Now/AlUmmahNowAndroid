package net.alummahnow.studio

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.studio.ContentCounts
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A Dashboard count opens Content on the videos it counts, and Back returns to the Dashboard. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "en-ldltr-w411dp-h2400dp-port-mdpi")
class StudioTilesTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private fun waitFor(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `the Failed count opens Content on Failed, and Back returns`() {
        val repository = FakeStudioRepository(StudioChannel("ca", "Channel A")).apply {
            counts = ContentCounts(published = 1, failed = 1, needsAttention = 1, all = 2)
            videos = listOf(StudioVideo("v1", "Khutbah", status = ContentStatus.FAILED))
        }
        val container = FakeContainer(folder.root, FakeSession("a"), mapOf("a" to repository))
        lateinit var back: OnBackPressedDispatcher
        compose.setContent {
            back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            AunTheme { StudioApp(container, MutableSharedFlow(), openInBrowser = { true }) }
        }
        waitFor("dashboard-count-failed")
        repository.queries.clear()
        compose.onNodeWithTag("dashboard-count-failed").performScrollTo().performClick()
        waitFor("content-list")
        compose.onNodeWithTag("tab-content").assertIsSelected()
        assertEquals(ContentStatus.FAILED, repository.queries.last().status)
        compose.runOnIdle { back.onBackPressed() }
        waitFor("dashboard-count-failed")
        compose.onNodeWithTag("tab-dashboard").assertIsSelected()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
