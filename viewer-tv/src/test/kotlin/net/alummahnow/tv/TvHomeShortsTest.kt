package net.alummahnow.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.HttpLiveRepository
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.viewer.ChannelShortsFixture
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The remote opens a Short of Home's row, and Back finds the row where it was, on the same card. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class TvHomeShortsTest {
    @get:Rule(order = 0)
    val remote = object : ExternalResource() {
        override fun before() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `Back from a Short returns to its card`() {
        RuntimeEnvironment.setQualifiers("${StoreLocale.EN.qualifier}-${StoreDevice.TV.qualifiers}")
        compose.setContent { TvApp(catalog = Home, live = HttpLiveRepository("https://example.test/")) }
        val row = hasTestTag("home-shorts-row")
        compose.waitUntil(10_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        val card = hasText(ChannelShortsFixture.summaries[5].title.fallback) and hasClickAction()
        compose.onNodeWithTag("home-shorts-row").performScrollToNode(card)
        compose.onNode(card).requestFocus()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(10_000) { compose.onAllNodes(row).fetchSemanticsNodes().isEmpty() }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(10_000) { compose.onAllNodes(card and isFocused()).fetchSemanticsNodes().isNotEmpty() }
    }

    private object Home : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        private val videos = BrandChannel.published.map { BrandChannel.summary(it, arabic = false).copy(thumbnailUrl = null) }
        override suspend fun rankedHomeRails(language: String) = listOf(Rail(RailKind.TRENDING, videos))
        override suspend fun newestVideos(cursor: String?) = VideoFeedPage(videos)
        override suspend fun publicShorts(after: String?) =
            VideoFeedPage(ChannelShortsFixture.summaries.map { it.copy(thumbnailUrl = null) })
        override suspend fun video(id: String) = ChannelShortsFixture.video(id)
    }
}
