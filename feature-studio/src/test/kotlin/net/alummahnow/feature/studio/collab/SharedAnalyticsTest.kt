package net.alummahnow.feature.studio.collab

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.CollaborationRefusal
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.widgets.WidgetAudience
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.studio.analytics.SharedAnalyticsScreen
import net.alummahnow.feature.studio.analytics.SharedAnalyticsUiState
import net.alummahnow.feature.studio.analytics.SharedAnalyticsViewModel
import net.alummahnow.fixtures.FakeCollaborations
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "en-ldltr-w411dp-h2900dp-port-mdpi")
class SharedAnalyticsTest {
    @get:Rule val compose = createComposeRule()

    private val server = FakeCollaborations().apply { analyticsResult = SharedNumbers.full }

    @Before fun main() {
        AunLog.enabled = false
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun reset() = Dispatchers.resetMain()

    private fun model() = SharedAnalyticsViewModel(server, "j1").apply { load() }

    @Test
    fun `another period is asked for, and its failure never shows the last one's numbers`() {
        val model = model()
        assertEquals(SharedNumbers.full, model.state.value.data)
        server.refusal = CoreError.Unavailable("x")
        model.setRange(AnalyticsRange.LAST_7)
        assertEquals(listOf("analytics j1 28", "analytics j1 7"), server.log)
        assertNull(model.state.value.data)
        assertNotNull(model.state.value.error)
        server.refusal = null
        model.load()
        assertEquals(SharedNumbers.full to null, model.state.value.run { data to error })
    }

    @Test
    fun `sharing that ended takes the numbers away and says so`() {
        val ends = listOf(
            StudioError.CollaborationRefused(CollaborationRefusal.FORBIDDEN),
            StudioError.CollaborationRefused(CollaborationRefusal.NOT_FOUND)
        )
        for (end in ends) {
            val model = model()
            server.refusal = end
            model.load()
            assertEquals(null to true, model.state.value.run { data to hasEnded })
            server.refusal = null
        }
    }

    private fun show(state: SharedAnalyticsUiState, onRetry: () -> Unit = {}) =
        compose.setContent { AunTheme { SharedAnalyticsScreen(state, {}, onRetry, {}) } }

    private fun says(text: String) = assertTrue(text, compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty())
    private fun isThere(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `groups have names, never the server's keys`() {
        val audience = WidgetAudience(100, mapOf("home" to 60, "made_up" to 40), mapOf("EG" to 80, "unknown" to 20), mapOf("phone" to 100))
        val surfaces = mapOf("ios" to 70L, "fridge" to 30L)
        val data = SharedNumbers.full.copy(audience = audience, surfaces = surfaces, languages = mapOf("ar" to 100))
        show(SharedAnalyticsUiState(data = data))
        listOf("iPhone app", "Egypt", "Arabic", "Unknown", "Phone", "Other").forEach(::says)
        for (key in listOf("made_up", "fridge", "unknown", "EG")) {
            assertTrue(key, compose.onAllNodes(hasText(key, substring = true)).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun `a video without views says so in each part`() {
        show(SharedAnalyticsUiState(data = SharedNumbers.new))
        compose.onNodeWithTag("retention-none").assertIsDisplayed()
        compose.onNodeWithTag("sources-none").assertIsDisplayed()
        assertTrue(!isThere("surfaces-web"))
    }

    @Test
    fun `a failure can be tried again, an ended sharing cannot`() {
        var retried = 0
        show(SharedAnalyticsUiState(error = net.alummahnow.design.R.string.aun_error_network)) { retried++ }
        compose.onNode(hasText("Try again")).performClick()
        assertEquals(1, retried)
    }

    @Test
    fun `an ended sharing offers no period and no second try`() {
        show(SharedAnalyticsUiState(hasEnded = true))
        compose.onNodeWithTag("shared-analytics-ended").assertExists()
        assertTrue(!isThere("range-7"))
        assertTrue(compose.onAllNodes(hasText("Try again")).fetchSemanticsNodes().isEmpty())
    }
}
