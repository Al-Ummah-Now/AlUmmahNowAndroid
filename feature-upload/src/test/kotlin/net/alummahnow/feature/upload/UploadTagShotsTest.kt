package net.alummahnow.feature.upload

import android.provider.Settings
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.ZonedDateTime
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.TagServer
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.tags.WithTagHelp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The tag box of the upload form: suggestions from the titles, before any of the videos exists. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class UploadTagShotsTest(private val frame: String) {
    @get:Rule val compose = createComposeRule()

    private val server = TagServer()

    private fun shoot(name: String, tags: TagInput, error: Int? = null) {
        val isArabic = frame.startsWith("ar")
        val screen = if (frame.endsWith("tablet")) "w1280dp-h1800dp-xhdpi" else "w411dp-h2000dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (isArabic) "ar-ldrtl" else "en-ldltr"}-$screen")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val titles = if (isArabic) listOf("التفسير ٠١", "التفسير ٠٢") else listOf("Tafsir 01", "Tafsir 02")
        val state = UploadUiState(
            files = titles.mapIndexed { i, _ -> PickedFile("u$i", "lesson-0${i + 1}.mp4", 734_003_200, "video/mp4") },
            form = SetForAll(titlePattern = if (isArabic) "التفسير {n}" else "Tafsir {n}", padNumbers = true, tags = tags),
            error = error
        )
        val actions = UploadActions({}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}, {}, {}, { ZonedDateTime.now() })
        compose.setContent {
            AunTheme(mode = if ("dark" in frame) ThemeMode.DARK else ThemeMode.LIGHT) {
                WithTagHelp(server, "c1") { UploadScreen(state, titles, actions) }
            }
        }
        compose.waitForIdle()
        val language = if (isArabic) "ar" else "en"
        val asked = server.calls.first { it.method == "POST" }.bodyJson.orEmpty()
        assertTrue(asked, asked.startsWith("""{"title":{"$language":"${titles.joinToString("\\n")}"},"tags":["""))
        captureScreenRoboImage("src/test/screenshots/upload_${name}_$frame.png")
    }

    @Test fun suggested() =
        shoot("tags", TagInput(listOf("fiqh", "صلاة", "The fiqh of prayer for travellers and the sick now")))

    @Test fun left() = shoot(
        "tags_left",
        TagInput(listOf("fiqh"), "The fiqh of prayer for travellers and for those who are sick and for anyone who joins late"),
        error = net.alummahnow.feature.tags.R.string.tags_left
    )

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun frames(): List<String> = listOf("en", "ar").flatMap { language ->
            listOf("dark", "light").flatMap { mode -> listOf("phone", "tablet").map { "${language}_${mode}_$it" } }
        }
    }
}
