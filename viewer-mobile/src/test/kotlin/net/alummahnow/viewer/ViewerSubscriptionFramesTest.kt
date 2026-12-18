package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerSubscriptionFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun feed() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w360dp-h800dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        compose.setContent {
            AunTheme(mode = look.mode) {
                SubscriptionFeed(
                    repository = SubscriptionFixture,
                    userId = "fixture",
                    onBack = {},
                    onSearch = {},
                    onChannels = {},
                    onVideo = {},
                    filter = { it }
                )
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (look.ar) "تلاوة القرآن" else "Quran recitation")).fetchSemanticsNodes().isNotEmpty()
        }
        val size = if (tablet) "tablet" else "phone"
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_subscriptions_${look.file}_$size.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}

private object SubscriptionFixture : ViewerRepository by FakeViewerRepository() {
    override suspend fun subscriptionFeed(cursor: String?): VideoFeedPage = VideoFeedPage(
        listOf(
            VideoSummary(
                "recitation",
                LocalizedText("Quran recitation", mapOf("ar" to "تلاوة القرآن")),
                null, 250, 1200, "channel", "Quran channel", null, null,
                LocalizedText("Quran channel", mapOf("ar" to "قناة القرآن"))
            )
        ),
        cursor = if (cursor == null) "next" else null
    )
}
