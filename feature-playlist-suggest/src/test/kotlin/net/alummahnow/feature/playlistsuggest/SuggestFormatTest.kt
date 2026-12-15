package net.alummahnow.feature.playlistsuggest

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import net.alummahnow.core.bridge.playlistsuggest.SuggestionKind
import net.alummahnow.core.bridge.playlistsuggest.SuggestionNumbers
import net.alummahnow.core.bridge.playlistsuggest.SuggestionSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Arabic numbers: Arabic-Indic digits, never grouped, compact from a thousand; the separator «،». */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SuggestFormatTest {
    @get:Rule val compose = createComposeRule()

    private fun summary(count: Long, numbers: SuggestionNumbers?) =
        SuggestionSummary("s", "r", SuggestionKind.SERIES, "t", memberCount = count, numbers = numbers)

    private fun render(qualifier: String, block: @androidx.compose.runtime.Composable () -> String): String {
        RuntimeEnvironment.setQualifiers(qualifier)
        var out = ""
        compose.setContent { out = block() }
        compose.waitForIdle()
        // joinMeta isolates each part with bidi marks; compare the visible text.
        return out.filterNot { it in BIDI_MARKS }
    }

    private companion object {
        const val BIDI_MARKS = "\u200E\u200F\u2066\u2067\u2068\u2069"
    }

    @Test
    fun arabicMetaUsesArabicDigitsAndComma() {
        val text = render("ar-ldrtl") { suggestionMeta(summary(12, SuggestionNumbers(1, 12))) }
        assertEquals("١٢ مرئيًا، الأرقام ١–١٢", text)
    }

    @Test
    fun englishMeta() {
        val text = render("en-ldltr") { suggestionMeta(summary(12, SuggestionNumbers(1, 12))) }
        assertEquals("12 videos · Numbers 1–12", text)
    }

    @Test
    fun arabicCountsAreNeverGroupedAndCompactFromAThousand() {
        val small = render("ar-ldrtl") { videoCountLabel(999) }
        assertEquals("٩٩٩ مرئيًا", small)
        assertFalse(small.contains('٬'))
    }

    @Test
    fun arabicThousandIsCompact() {
        val big = render("ar-ldrtl") { videoCountLabel(1_000) }
        assertFalse(big.any { it in '0'..'9' || it == '٬' || it == ',' })
        assertFalse(big.contains("١٠٠٠"))
    }

    @Test
    fun arabicLastCheckedIsRelative() {
        val now = Instant.parse("2026-12-15T14:00:00Z")
        val text = render("ar-ldrtl") { lastCheckedLabel("2026-12-15T12:00:00Z", now) + "|" + lastCheckedLabel(null, now) }
        assertEquals("آخر بحث قبل ساعتين|لم نبحث بعد", text)
    }

    @Test
    fun englishLastCheckedIsRelative() {
        val now = Instant.parse("2026-12-15T14:00:00Z")
        assertEquals("Last checked 2 hours ago", render("en-ldltr") { lastCheckedLabel("2026-12-15T12:00:00Z", now) })
    }
}
