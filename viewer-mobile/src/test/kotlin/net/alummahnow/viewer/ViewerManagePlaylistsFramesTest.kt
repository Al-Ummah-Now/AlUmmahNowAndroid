package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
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
class ViewerManagePlaylistsFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun cleanupMenu() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w360dp-h800dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        val fixture = playlistManagerFixture(UserFeatures(setOf(UserFeatures.DUPLICATES)), look.ar)
        val links = MutableSharedFlow<String>(extraBufferCapacity = 1)
        compose.setContent {
            AunTheme(mode = look.mode) {
                WithFixtureImages {
                    ViewerNavHost(
                        fixture,
                        inPip = false,
                        links = links,
                        onPipEligible = {},
                        onFullscreen = {},
                        openInBrowser = { true },
                        rememberPlayer = { null }
                    )
                }
            }
        }
        compose.waitForIdle()
        links.tryEmit(Routes.youList(net.alummahnow.feature.viewer.library.LibraryList.PLAYLISTS))
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("manage-actions-me")).fetchSemanticsNodes().isNotEmpty()
        }
        // Covers, sizes and visibility come from the lists themselves; wait for Watch later's preview too.
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("playlist-details"), useUnmergedTree = true).fetchSemanticsNodes().size >=
                3
        }
        val size = if (tablet) "tablet" else "phone"
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_manage_playlists_list_${look.file}_$size.png")
        compose.onNodeWithTag("manage-actions-me").performClick()
        compose.onNodeWithTag("viewer-remove-dup-me").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_manage_playlists_${look.file}_$size.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}
