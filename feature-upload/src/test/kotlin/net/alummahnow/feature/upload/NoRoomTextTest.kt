package net.alummahnow.feature.upload

import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * No room on the device for the copies of the picked videos: how much they need and how much is free, as the app shows
 * sizes («٥٫٥ غيغابايت»), the Arabic noun and verb agreeing with the number of videos, and «،» between the clauses.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NoRoomTextTest {
    @get:Rule val compose = createComposeRule()

    private val shortfall = SpaceShortfall(neededBytes = 5_500_000_000, freeBytes = 3_100_000_000)

    /** Direction marks and isolates are left out: they don't show. */
    private fun visible(text: String) = text.filterNot { it in "\u200E\u200F\u2066\u2067\u2068\u2069" }

    private fun render(qualifiers: String, vararg videos: Int): List<String> {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val out = mutableListOf<String>()
        compose.setContent {
            videos.forEach { out += visible(noRoomText(NoRoom(shortfall, it))) }
            val item = UploadItem("q1", "t", UploadPhase.FAILED, 0, 1, null, null, shortfall)
            out += visible(LocalResources.current.uploadRow(item, RowContext(0)).main)
        }
        compose.waitForIdle()
        return out
    }

    @Test fun english() {
        val need = "of free space to get ready for upload, and 3.1\u00A0GB is free. Free up space, then try again."
        assertEquals(
            listOf(
                "Not enough space on this device. This video needs 5.5\u00A0GB $need",
                "Not enough space on this device. These 3 videos need 5.5\u00A0GB $need",
                "Not enough space on this device: it needs 5.5\u00A0GB of free space, and 3.1\u00A0GB is free. " +
                    "Free up space, then tap Try again."
            ),
            render("en-ldltr", 1, 3)
        )
    }

    @Test fun arabic() {
        val lead = "لا توجد مساحة كافية على هذا الجهاز. "
        val need = "٥٫٥\u00A0غيغابايت من المساحة الفارغة"
        val free = "والمتاح ٣٫١\u00A0غيغابايت فقط. أفرغ بعض المساحة ثم حاول مرة أخرى."
        assertEquals(
            listOf(
                "${lead}يحتاج هذا المرئي إلى $need لتجهيزه للرفع، $free",
                "${lead}يحتاج هذان المرئيان إلى $need لتجهيزهما للرفع، $free",
                "${lead}تحتاج ٣ مرئيات إلى $need لتجهيزها للرفع، $free",
                "${lead}يحتاج ١١ مرئيًا إلى $need لتجهيزها للرفع، $free",
                "${lead}يحتاج ١٠٠ مرئي إلى $need لتجهيزها للرفع، $free",
                "لا توجد مساحة كافية على هذا الجهاز: يحتاج إلى $need، والمتاح ٣٫١\u00A0غيغابايت فقط. " +
                    "أفرغ بعض المساحة ثم اضغط «إعادة المحاولة»."
            ),
            render("ar-ldrtl", 1, 2, 3, 11, 100)
        )
    }
}
