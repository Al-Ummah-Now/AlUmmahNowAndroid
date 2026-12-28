package net.alummahnow.feature.upload

import android.provider.Settings
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.ZonedDateTime
import net.alummahnow.core.bridge.studio.TagServer
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.collaborations.CollaboratorsInput
import net.alummahnow.feature.tags.WithTagHelp
import net.alummahnow.fixtures.CollabFixture
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Collaborators field on the upload page, for videos that don't exist yet; without the feature it isn't there. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class UploadCollaboratorsTest(private val frame: String) {
    @get:Rule val compose = createComposeRule()

    private fun show(collaborators: CollaboratorSearch?) {
        val isArabic = frame.startsWith("ar")
        val screen = if (frame.endsWith("tablet")) "w1280dp-h1800dp-xhdpi" else "w411dp-h2300dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (isArabic) "ar-ldrtl" else "en-ldltr"}-$screen")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val title = if (isArabic) "مقدمة في التفسير" else "Introduction to Tafsir"
        val chosen = CollaboratorsInput().add(CollabFixture.nur).add(CollabFixture.seerah).analytics("nur", true)
        val state = UploadUiState(
            files = listOf(PickedFile("u1", "lesson-01.mp4", 734_003_200, "video/mp4")),
            form = SetForAll(titlePattern = title, collaborators = chosen)
        )
        val at = ZonedDateTime.parse("2026-12-28T12:00:00Z")
        val actions = UploadActions({}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}, {}, {}, { at }, collaborators)
        compose.setContent {
            AunTheme(mode = if ("dark" in frame) ThemeMode.DARK else ThemeMode.LIGHT) {
                WithTagHelp(TagServer(), "c1") { UploadScreen(state, listOf(title), actions) }
            }
        }
        compose.waitForIdle()
    }

    @Test fun chosen() {
        show(CollaboratorSearch("c1") { listOf(CollabFixture.kitchen, CollabFixture.nur) })
        compose.onNodeWithTag("collab-search").performScrollTo().performTextInput("na")
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        compose.onNodeWithTag("collab-results").assertExists()
        captureScreenRoboImage("src/test/screenshots/upload_collab_$frame.png")
    }

    @Test fun notThereWithoutTheFeature() {
        show(null)
        assertTrue(compose.onAllNodes(hasTestTag("collaborators-field")).fetchSemanticsNodes().isEmpty())
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun frames(): List<String> = listOf("en_dark_phone", "ar_dark_phone", "ar_light_phone", "en_dark_tablet", "ar_dark_tablet")
    }
}
