package net.alummahnow.feature.tags

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.alummahnow.core.bridge.studio.TagContext
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.TagServer
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every state of the tag box, on a phone and a tablet, in English and Arabic, dark and light. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class TagFieldShotsTest(private val frame: String) {
    @get:Rule val compose = createComposeRule()

    private val isArabic = frame.startsWith("ar")
    private val server = TagServer()
    private val mixed = listOf("fiqh", "صلاة", "Friday sermon", "أسباب النزول", "The fiqh of prayer for travellers and the sick now", "C#")
    private val long = "The fiqh of prayer for travellers and for those who are sick and for anyone who joins late"

    private fun shoot(name: String, start: TagInput, about: TagContext? = null, act: () -> Unit = {}) {
        val screen = if (frame.endsWith("tablet")) "w1280dp-h800dp-land-xhdpi" else "w411dp-h891dp-port-xxhdpi"
        RuntimeEnvironment.setQualifiers("${if (isArabic) "ar-ldrtl" else "en-ldltr"}-$screen")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.setContent {
            AunTheme(mode = if ("dark" in frame) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                    var box by remember { mutableStateOf(start) }
                    WithTagHelp(server, "c1") {
                        TagField(box, { box = it(box) }, if (isArabic) "الوسوم" else "Tags", "tags", Modifier.widthIn(max = 720.dp), about)
                    }
                }
            }
        }
        act()
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/tags_${name}_$frame.png")
    }

    @Test fun empty() = shoot("empty", TagInput())

    @Test fun mixedWithTheVideosOwn() {
        server.found = listOf(TagServer.PENDING)
        shoot("from_video_looking", TagInput(mixed), TagContext("v1"))
    }

    @Test fun found() = shoot("from_video", TagInput(listOf("Friday sermon")), TagContext("v1"))

    @Test fun tooLong() = shoot("too_long", TagInput(listOf("فقه"))) {
        compose.onNodeWithTag("tags").performTextReplacement("fiqh, $long, صلاة")
    }

    @Test fun tooMany() = shoot("too_many", TagInput((1..29).map { if (isArabic) "درس $it" else "lesson $it" })) {
        compose.onNodeWithTag("tags").performTextReplacement("Prayer, Fasting, زكاة")
    }

    @Test fun otherLanguage() = shoot("other_language", TagInput(listOf("Seerah"))) {
        compose.onNodeWithTag("tags").performTextReplacement("Prayer, Fasting, زكاة,")
    }

    @Test fun typing() = shoot("typing", TagInput(listOf("فقه")), TagContext("v1")) {
        compose.onNodeWithTag("tags").performTextReplacement("fi")
    }

    /** A word in the page's other language: it starts beside the last chip all the same. */
    @Test fun typingTheOtherLanguage() = shoot("typing_other_language", TagInput(listOf("fiqh", "صلاة"))) {
        compose.onNodeWithTag("tags").performTextReplacement(if (isArabic) "Ramadan" else "رمض")
    }

    @Test fun wholeTag() = shoot("long_press", TagInput(mixed)) {
        compose.onNodeWithText(mixed[4]).performTouchInput { longClick() }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun frames(): List<String> = listOf("en", "ar").flatMap { language ->
            listOf("dark", "light").flatMap { mode -> listOf("phone", "tablet").map { "${language}_${mode}_$it" } }
        }
    }
}
