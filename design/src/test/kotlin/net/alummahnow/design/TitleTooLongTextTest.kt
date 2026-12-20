package net.alummahnow.design

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.format.titleTooLongText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The title cap's message is the web's `title_too_long` text (AlUmmahNow#2628): the exact limit (never compact), grouped
 * in English, «١٠٠٠» in Arabic, its noun agreeing with the number.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class TitleTooLongTextTest {
    @get:Rule val compose = createComposeRule()

    private fun render(qualifiers: String, vararg max: Int): List<String> {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val out = mutableListOf<String>()
        compose.setContent { max.forEach { out += titleTooLongText(it) } }
        compose.waitForIdle()
        return out
    }

    @Test fun english() {
        assertEquals(
            listOf("This title is too long. A title can have up to 1,000 characters in each language."),
            render("en-ldltr", 1000)
        )
    }

    @Test fun arabic() {
        val lead = "هذا العنوان طويل جدًا. الحد الأقصى للعنوان في كل لغة "
        assertEquals(
            listOf("١٠٠٠ حرف.", "حرف واحد.", "حرفان.", "٣ أحرف.", "١١ حرفًا.", "١٠٠ حرف.").map { lead + it },
            render("ar-ldrtl", 1000, 1, 2, 3, 11, 100)
        )
    }
}
