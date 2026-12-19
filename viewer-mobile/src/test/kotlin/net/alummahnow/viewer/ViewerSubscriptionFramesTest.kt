package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.fixtures.BrandChannel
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
class ViewerSubscriptionFramesTest(private val look: ViewerEngagementFramesTest.Look, private val device: DiscoveryFrameDevice) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun feed() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        compose.setContent {
            AunTheme(mode = look.mode) {
                DiscoveryFrameShell(BrandCatalog(look.ar), Routes.SUBSCRIPTIONS, look.ar, SubscriptionFixture(look.ar))
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(if (look.ar) "تلاوة سورة الكهف" else "Surat Al-Kahf recitation")).fetchSemanticsNodes().isNotEmpty()
        }
        val size = device.name.lowercase()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_subscriptions_${look.file}_$size.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> DiscoveryFrameDevice.entries.map { arrayOf<Any>(look, it) } }
    }
}

private class SubscriptionFixture(private val arabic: Boolean) : ViewerRepository by FakeViewerRepository(arabic) {
    override suspend fun subscriptionFeed(cursor: String?): VideoFeedPage = VideoFeedPage(
        (BrandChannel.published + listOf(BrandChannel.draft, BrandChannel.scheduled)).map { BrandChannel.summary(it, arabic) }
    )

    override suspend fun subscriptions(page: Int) = DiscoveryFixture.channels.map {
        SubscribedChannel(it.id, it.label(if (arabic) "ar" else "en"), it.avatarUrl, it.subscribersCount ?: 0)
    }
}
