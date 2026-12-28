package net.alummahnow.feature.studio

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.TagServer
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.content.BulkEditSheet
import net.alummahnow.feature.studio.edit.EditForm
import net.alummahnow.feature.studio.edit.VideoEditScreen
import net.alummahnow.feature.studio.edit.VideoEditUiState
import net.alummahnow.feature.studio.live.EncoderActions
import net.alummahnow.feature.studio.live.GoLiveActions
import net.alummahnow.feature.studio.live.GoLivePage
import net.alummahnow.feature.studio.live.GoLiveScreen
import net.alummahnow.feature.studio.live.LiveEncoderScreen
import net.alummahnow.feature.studio.live.LiveEncoderState
import net.alummahnow.feature.studio.live.LiveOwner
import net.alummahnow.feature.studio.live.LiveProblem
import net.alummahnow.feature.studio.live.LiveSessionState
import net.alummahnow.feature.studio.live.LiveStep
import net.alummahnow.feature.studio.live.StudioScene
import net.alummahnow.feature.tags.WithTagHelp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The tag box in every Studio form that has one, with its suggestions: long, mixed and left-over tags. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TagShotsTest(private val frame: String) {
    @get:Rule val compose = createComposeRule()

    private val isArabic = frame.startsWith("ar")
    private val server = TagServer()
    private val mixed = listOf("fiqh", "صلاة", "Friday sermon", "The fiqh of prayer for travellers and the sick now")
    private val title = if (isArabic) "مقدمة في التفسير" else "Introduction to Tafsir"
    private val description =
        if (isArabic) "لماذا نقرأ التفسير، وكيف نبدأ. الأسئلة في الختام." else "Why we read tafsir, and how to begin. Questions at the end."

    private fun shoot(name: String, act: () -> Unit = {}, content: @Composable () -> Unit) {
        val screen = if (frame.endsWith("tablet")) "w1280dp-h1400dp-xhdpi" else "w411dp-h1500dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (isArabic) Lang.AR.qualifier else Lang.EN.qualifier}-$screen")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.setContent {
            AunTheme(mode = if ("dark" in frame) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    WithTagHelp(server, "c1", content)
                }
            }
        }
        act()
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/tags_${name}_$frame.png")
    }

    @Test fun edit() = shoot("edit") {
        val video = StudioVideo("v1", title)
        val form = EditForm(title, "", true, "quran_tafsir", if (isArabic) "ar" else "en", TagInput(mixed))
        VideoEditScreen(VideoEditUiState(loading = false, original = form, form = form, video = video), {}, {}, {}, {})
    }

    @Test fun editTagLeft() = shoot("edit_left") {
        val video = StudioVideo("v1", title)
        val form = EditForm(title, "", true, "quran_tafsir", if (isArabic) "ar" else "en", TagInput(listOf("fiqh"), LONG))
        val error = net.alummahnow.feature.tags.R.string.tags_left
        VideoEditScreen(VideoEditUiState(loading = false, original = form, form = form, video = video, error = error), {}, {}, {}, {})
    }

    @Test fun bulk() = shoot("bulk", {
        compose.onNodeWithTag("bulk-add-tags").performTextReplacement("Prayer, ${mixed.last()}, ")
        compose.onNodeWithTag("bulk-remove-tags").performTextReplacement(LONG)
        // The whole sheet, where it stops halfway
        val stops = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))
        if (stops.fetchSemanticsNodes().isNotEmpty()) stops.onFirst().performSemanticsAction(SemanticsActions.Expand)
    }) { BulkEditSheet(3, {}, {}) }

    @Test fun live() = shoot("live") {
        val state = LiveSessionState(
            step = LiveStep.SETUP,
            owner = LiveOwner("u1", "c1"),
            draft = LiveStreamDraft(title, tags = TagInput(mixed), description = description)
        )
        GoLiveScreen(state, GoLivePage(), GoLiveActions()) { StudioScene(it) }
    }

    @Test fun encoder() = shoot("encoder") {
        val draft = LiveStreamDraft(title, tags = TagInput(listOf("fiqh"), LONG), description = description)
        LiveEncoderScreen(LiveEncoderState(draft = draft, problem = LiveProblem.TAGS_LEFT), isEndAsked = false, EncoderActions())
    }

    companion object {
        private const val LONG = "The fiqh of prayer for travellers and for those who are sick and for anyone who joins late"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun frames(): List<String> = listOf("en", "ar").flatMap { language ->
            listOf("dark", "light").flatMap { mode -> listOf("phone", "tablet").map { "${language}_${mode}_$it" } }
        }
    }
}
