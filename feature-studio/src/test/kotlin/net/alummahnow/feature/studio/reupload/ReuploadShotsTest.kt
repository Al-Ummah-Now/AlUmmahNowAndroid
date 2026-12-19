package net.alummahnow.feature.studio.reupload

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.ReuploadMatcher
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.Device
import net.alummahnow.feature.studio.Lang
import net.alummahnow.feature.studio.WithFixtureImages
import net.alummahnow.feature.studio.content.ContentActions
import net.alummahnow.feature.studio.content.ContentScreen
import net.alummahnow.feature.studio.content.ContentUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * "Upload again" (en/ar × dark/light × phone/tablet): the Failed list with the row action and one row uploading, what to
 * look for before the picker, a picked file that does not look like the first one, and the upload under way.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ReuploadShotsTest {
    @get:Rule val compose = createComposeRule()

    private fun video(arabic: Boolean) = StudioVideo(
        id = "v1",
        title = "Friday khutbah: patience",
        titleLocalized = if (arabic) mapOf("ar" to "خطبة الجمعة: الصبر") else emptyMap(),
        status = ContentStatus.FAILED,
        isPublic = true,
        durationSeconds = 1840.0,
        createdAt = "2026-12-06T12:00:00Z",
        originalFilename = "khutbah-2026-12-06.mp4",
        fileSize = 734_003_200,
        failureKind = "upload",
        failureRecovery = "upload_again"
    )

    private fun state(arabic: Boolean, picked: ReuploadPick? = null, upload: UploadItem? = null): ReuploadUiState {
        val v = video(arabic)
        return ReuploadUiState(
            video = v,
            lookFor = "khutbah-2026-12-06.mp4",
            lookForIsFileName = true,
            picked = picked,
            check = picked?.let { ReuploadMatcher.check(v, it.name, it.sizeBytes) },
            upload = upload
        )
    }

    private val noop = ReuploadActions({}, {}, {}, {}, {})

    private fun shoot(name: String, lang: Lang, mode: ThemeMode, device: Device, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-${device.qualifier}")
        android.provider.Settings.Global.putFloat(
            RuntimeEnvironment.getApplication().contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            0f
        )
        compose.setContent {
            AunTheme(mode = mode) {
                WithFixtureImages { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() } }
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage(
            "src/test/screenshots/${name}_${lang.name.lowercase()}_${mode.name.lowercase()}_${device.name.lowercase()}.png"
        )
    }

    private fun list(lang: Lang, mode: ThemeMode, device: Device) {
        val arabic = lang == Lang.AR
        val first = video(arabic)
        val second = first.copy(
            id = "v2",
            title = "Surah Al-Kahf recitation",
            titleLocalized = if (arabic) mapOf("ar" to "تلاوة سورة الكهف") else emptyMap()
        )
        val uploading = UploadItem("e1", second.title, UploadPhase.UPLOADING, 42, 100, "v2", null)
        val actions = ContentActions(
            onStatus = {}, onQuery = {}, onPickSuggestion = {}, onToggle = {}, onSelectAll = {}, onClearSelection = {}, onEdit = {},
            onBulkEdit = {}, onDelete = {}, onRestore = {}, onDeleteForever = {}, onRetry = {}, onLoadMore = {},
            onUploadAgain = {},
            reuploadOf = { if (it == "v2") uploading else null }
        )
        shoot("reupload_list", lang, mode, device) {
            ContentScreen(ContentUiState(videos = listOf(first, second), loading = false, status = ContentStatus.FAILED), actions)
        }
    }

    private fun lookFor(lang: Lang, mode: ThemeMode, device: Device) =
        shoot("reupload_look_for", lang, mode, device) { ReuploadScreen(state(lang == Lang.AR), noop) }

    private fun mismatch(lang: Lang, mode: ThemeMode, device: Device) = shoot("reupload_mismatch", lang, mode, device) {
        ReuploadScreen(state(lang == Lang.AR, ReuploadPick("content://p/1", "VID_20261206_1142.mp4", 512_000_000, "video/mp4")), noop)
    }

    private fun uploading(lang: Lang, mode: ThemeMode, device: Device) = shoot("reupload_uploading", lang, mode, device) {
        ReuploadScreen(
            state(
                lang == Lang.AR,
                ReuploadPick("content://p/1", "khutbah-2026-12-06.mp4", 734_003_200, "video/mp4"),
                UploadItem("e1", "Friday khutbah", UploadPhase.UPLOADING, 42, 100, "v1", null)
            ),
            noop
        )
    }

    @Test fun listEnDarkPhone() = list(Lang.EN, ThemeMode.DARK, Device.PHONE)

    @Test fun listArDarkPhone() = list(Lang.AR, ThemeMode.DARK, Device.PHONE)

    @Test fun listEnLightPhone() = list(Lang.EN, ThemeMode.LIGHT, Device.PHONE)

    @Test fun listArLightPhone() = list(Lang.AR, ThemeMode.LIGHT, Device.PHONE)

    @Test fun listEnDarkTablet() = list(Lang.EN, ThemeMode.DARK, Device.TABLET)

    @Test fun listArDarkTablet() = list(Lang.AR, ThemeMode.DARK, Device.TABLET)

    @Test fun lookForEnDarkPhone() = lookFor(Lang.EN, ThemeMode.DARK, Device.PHONE)

    @Test fun lookForArDarkPhone() = lookFor(Lang.AR, ThemeMode.DARK, Device.PHONE)

    @Test fun lookForEnLightPhone() = lookFor(Lang.EN, ThemeMode.LIGHT, Device.PHONE)

    @Test fun lookForArLightPhone() = lookFor(Lang.AR, ThemeMode.LIGHT, Device.PHONE)

    @Test fun lookForEnDarkTablet() = lookFor(Lang.EN, ThemeMode.DARK, Device.TABLET)

    @Test fun lookForArDarkTablet() = lookFor(Lang.AR, ThemeMode.DARK, Device.TABLET)

    @Test fun mismatchEnDarkPhone() = mismatch(Lang.EN, ThemeMode.DARK, Device.PHONE)

    @Test fun mismatchArDarkPhone() = mismatch(Lang.AR, ThemeMode.DARK, Device.PHONE)

    @Test fun mismatchEnLightPhone() = mismatch(Lang.EN, ThemeMode.LIGHT, Device.PHONE)

    @Test fun mismatchArLightPhone() = mismatch(Lang.AR, ThemeMode.LIGHT, Device.PHONE)

    @Test fun mismatchEnDarkTablet() = mismatch(Lang.EN, ThemeMode.DARK, Device.TABLET)

    @Test fun mismatchArDarkTablet() = mismatch(Lang.AR, ThemeMode.DARK, Device.TABLET)

    @Test fun uploadingEnDarkPhone() = uploading(Lang.EN, ThemeMode.DARK, Device.PHONE)

    @Test fun uploadingArDarkPhone() = uploading(Lang.AR, ThemeMode.DARK, Device.PHONE)

    @Test fun uploadingEnLightPhone() = uploading(Lang.EN, ThemeMode.LIGHT, Device.PHONE)

    @Test fun uploadingArLightPhone() = uploading(Lang.AR, ThemeMode.LIGHT, Device.PHONE)

    @Test fun uploadingEnDarkTablet() = uploading(Lang.EN, ThemeMode.DARK, Device.TABLET)

    @Test fun uploadingArDarkTablet() = uploading(Lang.AR, ThemeMode.DARK, Device.TABLET)
}
