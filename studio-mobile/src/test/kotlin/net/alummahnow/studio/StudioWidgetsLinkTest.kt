package net.alummahnow.studio

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.ChannelAnalytics
import net.alummahnow.core.bridge.studio.DailyMetric
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.studio.widgets.WidgetChoice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Between the widgets and the pages they are of. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "en-ldltr-w411dp-h2400dp-port-mdpi")
class StudioWidgetsLinkTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val links = MutableSharedFlow<String>(extraBufferCapacity = 1)

    private fun waitFor(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `a widget opens Analytics on its own period, and one added there starts with it`() {
        val repository = FakeStudioRepository(StudioChannel("ca", "Channel A"))
        repository.analytics = ChannelAnalytics(9, 1, 2, 0, 0, 9.0, 0.0, emptyList(), listOf(DailyMetric("2026-12-23", 4, 0, 0, 60, 0)))
        val container = FakeContainer(folder.root, FakeSession("a"), mapOf("a" to repository))
        val choices = mutableListOf<WidgetChoice>()
        compose.setContent {
            AunTheme { StudioApp(container, MutableSharedFlow(), openInBrowser = { true }, links = links, onWidgets = { choices += it }) }
        }
        waitFor("tab-analytics")
        compose.runOnIdle { links.tryEmit("https://${BuildConfig.WEB_HOST}/en/studio/ca/analytics?period=90") }
        waitFor("range-90")
        compose.waitUntil(TIMEOUT_MS) { repository.ranges.lastOrNull() == AnalyticsRange.LAST_90 }
        compose.onNodeWithTag("range-90").assertIsSelected()
        waitFor("analytics-widgets")
        compose.onNodeWithTag("analytics-widgets").performScrollTo().performClick()
        compose.onNodeWithTag("account-button").performClick()
        waitFor("studio-widgets")
        compose.onNodeWithTag("studio-widgets").performClick()
        compose.runOnIdle { assertEquals(listOf(WidgetChoice("ca", WidgetPeriod.DAYS_90), WidgetChoice()), choices) }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
