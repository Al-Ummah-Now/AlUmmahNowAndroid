package net.alummahnow.feature.studio

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.format.aunPlural
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The suggestions count agrees with its number: «اقتراح واحد», «اقتراحان», «٣ اقتراحات», «١١ اقتراحًا», «١٠٠ اقتراح»; "1 suggestion". */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SuggestionsCountTest {
    @get:Rule val compose = createComposeRule()

    private fun labels(qualifiers: String, counts: List<Int>): Map<Int, String> {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val out = mutableMapOf<Int, String>()
        compose.setContent {
            for (n in counts) out[n] = aunPlural(R.plurals.studio_suggestions_count, n, n)
            Text(out.values.joinToString())
        }
        compose.waitForIdle()
        return out
    }

    @Test
    fun arabicCoversEveryForm() {
        val ar = labels("ar-ldrtl", listOf(1, 2, 3, 10, 11, 99, 100, 101, 1000))
        assertEquals("اقتراح واحد", ar[1])
        assertEquals("اقتراحان", ar[2])
        assertEquals("٣ اقتراحات", ar[3])
        assertEquals("١٠ اقتراحات", ar[10])
        assertEquals("١١ اقتراحًا", ar[11])
        assertEquals("٩٩ اقتراحًا", ar[99])
        assertEquals("١٠٠ اقتراح", ar[100])
        assertEquals("١٠١ اقتراح", ar[101])
        assertEquals("١٠٠٠ اقتراح", ar[1000])
    }

    @Test
    fun englishSaysOneSuggestion() {
        val en = labels("en", listOf(1, 2))
        assertEquals("1 suggestion", en[1])
        assertEquals("2 suggestions", en[2])
    }
}
