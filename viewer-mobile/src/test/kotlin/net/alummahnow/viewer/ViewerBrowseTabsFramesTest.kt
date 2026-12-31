package net.alummahnow.viewer

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bar, the rail and More for a guest: the five places, Explore first in More, and the page that offers sign-in. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerBrowseTabsFramesTest(private val look: ViewerEngagementFramesTest.Look, private val device: DiscoveryFrameDevice) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val file get() = "${look.file}_${device.name.lowercase()}"

    private fun show() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = object : ViewerContainer {
            override val catalog = BrandCatalog(look.ar)
            override val live = NoLive()
            override val displayPrefs = DisplayPrefsStore(context)
            override val blockStore = ViewerBlockStore()
        }
        compose.setContent {
            AunTheme(mode = look.mode) {
                WithFixtureImages { ViewerNavHost(container, false, emptyFlow(), {}, { true }, rememberPlayer = { null }) }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("aun-video-card")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tab(en: String, ar: String) = compose.onNode(hasText(if (look.ar) ar else en) and isSelectable())

    @Test
    fun more() {
        show()
        tab("More", "المزيد").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/viewer_more_$file.png")
    }

    @Test
    fun guestSubscriptions() {
        show()
        tab("Subscriptions", "الاشتراكات").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("sign-in-page")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_guest_subscriptions_$file.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> DiscoveryFrameDevice.entries.map { arrayOf<Any>(look, it) } }
    }
}
