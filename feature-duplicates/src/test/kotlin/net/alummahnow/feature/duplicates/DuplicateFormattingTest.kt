package net.alummahnow.feature.duplicates

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.fileSizeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Verifies Arabic day plurals (1, 2, 3, 11, 30, 100) and full Arabic file size units. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class DuplicateFormattingTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun arabicDayPluralsCoverAllGrammaticalForms() {
        RuntimeEnvironment.setQualifiers("ar-ldrtl")
        val results = mutableMapOf<Int, String>()
        var confirm3Days = ""
        var bulk30Days = ""
        compose.setContent {
            for (n in listOf(1, 2, 3, 11, 30, 100)) {
                results[n] = aunPlural(R.plurals.dup_days, n, n)
            }
            confirm3Days = aunString(R.string.dup_confirm_remove_body, aunPlural(R.plurals.dup_days, 3, 3))
            bulk30Days = aunString(
                R.string.dup_bulk_summary,
                aunPlural(R.plurals.dup_video_count, 2, 2),
                aunPlural(R.plurals.dup_group_count, 1, 1),
                aunPlural(R.plurals.dup_days, 30, 30)
            )
            Text(confirm3Days)
        }
        compose.waitForIdle()

        assertEquals("يوم واحد", results[1])
        assertEquals("يومان", results[2])
        assertEquals("٣ أيام", results[3])
        assertEquals("١١ يومًا", results[11])
        assertEquals("٣٠ يومًا", results[30])
        assertEquals("١٠٠ يوم", results[100])
        assertTrue(confirm3Days.contains("خلال ٣ أيام"))
        assertTrue(bulk30Days.contains("خلال ٣٠ يومًا"))
    }

    @Test
    fun arabicFileSizesUseFullUnitNamesNeverAbbreviations() {
        RuntimeEnvironment.setQualifiers("ar-ldrtl")
        val labels = mutableListOf<String>()
        compose.setContent {
            labels += fileSizeLabel(500L)
            labels += fileSizeLabel(12_000L)
            labels += fileSizeLabel(148_400_000L)
            labels += fileSizeLabel(2_500_000_000L)
            labels += fileSizeLabel(1_200_000_000_000L)
            Text(labels.last())
        }
        compose.waitForIdle()

        assertTrue(labels[0].contains("٥٠٠\u00A0بايت"))
        assertTrue(labels[1].contains("١٢\u00A0كيلوبايت"))
        assertTrue(labels[2].contains("١٤٨\u00A0ميغابايت"))
        assertTrue(labels[3].contains("٢٫٥\u00A0غيغابايت"))
        assertTrue(labels[4].contains("١٫٢\u00A0تيرابايت"))
        labels.forEach { label ->
            assertFalse("Unexpected abbreviated unit in $label", label.contains("م.ب") || label.contains("ك.ب"))
        }
    }
}
