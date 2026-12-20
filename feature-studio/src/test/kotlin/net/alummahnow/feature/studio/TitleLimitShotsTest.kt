package net.alummahnow.feature.studio

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.content.ContentActions
import net.alummahnow.feature.studio.content.ContentScreen
import net.alummahnow.feature.studio.content.ContentUiState
import net.alummahnow.feature.studio.edit.EditForm
import net.alummahnow.feature.studio.edit.VideoEditScreen
import net.alummahnow.feature.studio.edit.VideoEditUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Titles have no 100-character limit, only the 1,000-character safety cap (AlUmmahNow#2628). Long titles wrap in the
 * editor and end with "…" in the list and dialogs, each in its own direction (an English title in the Arabic UI ends on
 * its right); over the cap the editor says so in place, nothing cut.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class TitleLimitShotsTest {
    @get:Rule val compose = createComposeRule()

    private val longEn =
        "Friday khutbah: patience at the first shock, gratitude in ease, and how the Companions held on through the " +
            "year of sorrow, a full reading of the hadith with its chains, what scholars drew from it across the " +
            "centuries, and the community's questions answered at the end"
    private val longAr =
        "خطبة الجمعة: الصبر عند الصدمة الأولى، والشكر في الرخاء، وكيف ثبت الصحابة في عام الحزن، قراءة كاملة للحديث " +
            "بأسانيده، وما استنبطه العلماء منه عبر القرون، وأسئلة المجتمع مع أجوبتها في الختام"
    private val englishOnly =
        "Surah Al-Kahf recitation, complete, with the English meaning shown line by line on screen, recorded live in " +
            "the masjid after Fajr on the first Friday of Ramadan"
    private val arabicOnly =
        "تلاوة سورة الكهف كاملة مع معاني الآيات على الشاشة، مسجلة مباشرة في المسجد بعد صلاة الفجر في أول جمعة من رمضان"

    /** One title in each language, one English only, one Arabic only: each shows in its own direction. */
    private val list = libraryVideos.let { v ->
        ContentUiState(
            loading = false,
            softDelete = true,
            videos = listOf(
                v[0].copy(title = longEn, titleLocalized = mapOf("ar" to longAr)),
                v[1].copy(title = englishOnly, titleLocalized = emptyMap()),
                v[2].copy(title = arabicOnly, titleLocalized = emptyMap())
            ) + v.drop(3)
        )
    }

    private val noop = ContentActions(
        onStatus = {}, onQuery = {}, onPickSuggestion = {}, onToggle = {}, onSelectAll = {}, onClearSelection = {},
        onEdit = {}, onBulkEdit = {}, onDelete = {}, onRestore = {}, onDeleteForever = {}, onRetry = {}, onLoadMore = {}
    )

    private fun edit(lang: Lang, title: (String) -> String): VideoEditUiState {
        val base = if (lang == Lang.AR) longAr else longEn
        val form = EditForm(base, "", true, "quran_tafsir", "ar", "")
        return VideoEditUiState(loading = false, original = form, form = form.copy(title = title(base)))
    }

    /** About 600 characters: far over the old 100, well under the cap. */
    private fun long(base: String) = "$base. $base. $base"

    /** One character over the cap. */
    private fun overCap(base: String): String {
        val text = generateSequence { base }.joinToString(" ").take(VideoTitle.MAX * 2)
        return text.substring(0, text.offsetByCodePoints(0, VideoTitle.MAX + 1))
    }

    @Test fun listEnDark() = shoot("content_long_titles", Lang.EN, ThemeMode.DARK) { ContentScreen(list, noop) }

    @Test fun listEnLight() = shoot("content_long_titles", Lang.EN, ThemeMode.LIGHT) { ContentScreen(list, noop) }

    @Test fun listArDark() = shoot("content_long_titles", Lang.AR, ThemeMode.DARK) { ContentScreen(list, noop) }

    @Test fun listArLight() = shoot("content_long_titles", Lang.AR, ThemeMode.LIGHT) { ContentScreen(list, noop) }

    @Test fun editLongEnDark() = shoot("edit_long_title", Lang.EN, ThemeMode.DARK) {
        VideoEditScreen(edit(Lang.EN, ::long), {}, {}, {}, {})
    }

    @Test fun editLongEnLight() = shoot("edit_long_title", Lang.EN, ThemeMode.LIGHT) {
        VideoEditScreen(edit(Lang.EN, ::long), {}, {}, {}, {})
    }

    @Test fun editLongArDark() = shoot("edit_long_title", Lang.AR, ThemeMode.DARK) {
        VideoEditScreen(edit(Lang.AR, ::long), {}, {}, {}, {})
    }

    @Test fun editLongArLight() = shoot("edit_long_title", Lang.AR, ThemeMode.LIGHT) {
        VideoEditScreen(edit(Lang.AR, ::long), {}, {}, {}, {})
    }

    @Test fun editOverCapEnDark() = shoot("edit_title_too_long", Lang.EN, ThemeMode.DARK) {
        VideoEditScreen(edit(Lang.EN, ::overCap).copy(error = TITLE_TOO_LONG), {}, {}, {}, {})
    }

    @Test fun editOverCapEnLight() = shoot("edit_title_too_long", Lang.EN, ThemeMode.LIGHT) {
        VideoEditScreen(edit(Lang.EN, ::overCap).copy(error = TITLE_TOO_LONG), {}, {}, {}, {})
    }

    @Test fun editOverCapArDark() = shoot("edit_title_too_long", Lang.AR, ThemeMode.DARK) {
        VideoEditScreen(edit(Lang.AR, ::overCap).copy(error = TITLE_TOO_LONG), {}, {}, {}, {})
    }

    @Test fun editOverCapArLight() = shoot("edit_title_too_long", Lang.AR, ThemeMode.LIGHT) {
        VideoEditScreen(edit(Lang.AR, ::overCap).copy(error = TITLE_TOO_LONG), {}, {}, {}, {})
    }

    /** "Delete «…» forever?" with a long title: a few lines, then "…"; the buttons stay on screen. */
    private fun dialog(lang: Lang, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-${Device.PHONE.qualifier}")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val title = long(if (lang == Lang.AR) longAr else longEn)
        compose.setContent {
            AunTheme(mode = mode) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                ConfirmDialog(
                    title = aunString(R.string.studio_delete_forever_title, isolate(title)),
                    message = stringResource(R.string.studio_delete_body_hard),
                    confirmLabel = stringResource(R.string.studio_delete_forever),
                    onConfirm = {},
                    onDismiss = {}
                )
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/dialog_long_title_${lang.name.lowercase()}_${mode.name.lowercase()}_phone.png")
    }

    @Test fun dialogEnDark() = dialog(Lang.EN, ThemeMode.DARK)

    @Test fun dialogEnLight() = dialog(Lang.EN, ThemeMode.LIGHT)

    @Test fun dialogArDark() = dialog(Lang.AR, ThemeMode.DARK)

    @Test fun dialogArLight() = dialog(Lang.AR, ThemeMode.LIGHT)
}
