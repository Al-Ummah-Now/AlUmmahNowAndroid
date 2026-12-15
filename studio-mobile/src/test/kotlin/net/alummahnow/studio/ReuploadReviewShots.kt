package net.alummahnow.studio

import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.reupload.LocalReuploadPicker
import net.alummahnow.feature.studio.reupload.ReuploadPick
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review frames of "Upload again" from the real Studio shell (header, tabs, Content), walked through as a creator would:
 * the list with Upload again (and one file already going back), what to look for, a picked file that does not look like
 * the first one, the upload under way, the list after, and the editor's banner. The system picker is replaced by a file
 * as the Photo Picker would give it. Off unless `-PaunReviewShotsDir=<abs dir>`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ReuploadReviewShots {
    @get:Rule val compose = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private val dir = System.getProperty("aun.reviewShotsDir").orEmpty()

    private enum class Device(val qualifiers: String) {
        PHONE("w411dp-h891dp-port-xxhdpi"),
        TABLET("w1280dp-h800dp-land-xhdpi")
    }

    @Test fun enTabletDark() = walk("en", Device.TABLET)

    @Test fun arTabletDark() = walk("ar", Device.TABLET)

    @Test fun enPhoneDark() = walk("en", Device.PHONE)

    @Test fun arPhoneDark() = walk("ar", Device.PHONE)

    @Suppress("LongMethod") // One linear walk through the screens, frame by frame.
    private fun walk(lang: String, device: Device) {
        assumeTrue("review frames are written with -PaunReviewShotsDir=<dir>", dir.isNotEmpty())
        val arabic = lang == "ar"
        RuntimeEnvironment.setQualifiers("$lang-${if (arabic) "ldrtl" else "ldltr"}-${device.qualifiers}")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val out = File(dir, "$lang-${device.name.lowercase()}-dark").apply { mkdirs() }
        var n = 0
        fun shot(name: String) {
            compose.waitForIdle()
            n++
            compose.onRoot().captureRoboImage(
                File(out, "%02d-%s.png".format(n, name)).path,
                roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record)
            )
        }
        fun waitFor(tag: String) = compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

        val channel =
            StudioChannel("c1", "Noor Studio", mapOf("ar" to "استوديو نور"), handle = "noorstudio", isMain = true, role = ChannelRole.OWNER)
        val failed = StudioVideo(
            id = "v1",
            title = "Friday khutbah: patience",
            titleLocalized = if (arabic) mapOf("ar" to "خطبة الجمعة: الصبر") else emptyMap(),
            status = ContentStatus.FAILED,
            durationSeconds = 1840.0,
            createdAt = "2026-12-06T12:00:00Z",
            originalFilename = "khutbah-2026-12-06.mp4",
            fileSize = 734_003_200,
            failureKind = "upload",
            failureRecovery = "upload_again"
        )
        val going = failed.copy(
            id = "v2",
            title = "Surah Al-Kahf recitation",
            titleLocalized = if (arabic) mapOf("ar" to "تلاوة سورة الكهف") else emptyMap(),
            originalFilename = "kahf.mov",
            fileSize = 210_000_000
        )
        val published = StudioVideo(
            id = "v3",
            title = "Ramadan reminders, part 3",
            titleLocalized = if (arabic) mapOf("ar" to "تذكيرات رمضان، الجزء الثالث") else emptyMap(),
            status = ContentStatus.PUBLISHED,
            views = 1840,
            durationSeconds = 620.0,
            createdAt = "2026-12-01T12:00:00Z"
        )
        val repo = FakeStudioRepository(channel).apply { videos = listOf(failed, going, published) }
        val container = FakeContainer(File(tmp.root, "studio"), FakeSession("u1"), mapOf("u1" to repo))
        val queue = container.uploads
        queue.byUser["u1"] = listOf(UploadItem("e2", going.title, UploadPhase.UPLOADING, 42, 100, "v2", null))
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                CompositionLocalProvider(
                    LocalReuploadPicker provides { _, answer ->
                        answer(ReuploadPick("content://media/picker/0/video/1142", "VID_20261206_1142.mp4", 512_000_000, "video/mp4"))
                    }
                ) {
                    StudioApp(container = container, redirects = emptyFlow(), openInBrowser = { true })
                }
            }
        }
        waitFor("tab-content")
        compose.onNodeWithTag("tab-content").performClick()
        waitFor("upload-again-button-v1")
        shot("list-upload-again")

        compose.onNodeWithTag("upload-again-button-v1").performClick()
        waitFor("reupload-look-for")
        shot("look-for")

        compose.onNodeWithTag("reupload-pick-videos").performClick()
        waitFor("reupload-mismatch")
        shot("mismatch-warning")

        compose.onNodeWithTag("reupload-upload").performClick()
        compose.waitForIdle()
        queue.items.value = queue.items.value + UploadItem("e1", failed.title, UploadPhase.UPLOADING, 37, 100, "v1", null)
        waitFor("reupload-progress")
        shot("uploading")

        compose.onNodeWithTag("reupload-close").performClick()
        waitFor("upload-again-progress-v1")
        shot("list-uploading")

        queue.items.value = queue.items.value.filterNot { it.videoId == "v1" }
        compose.onNodeWithTag("video-v1").performClick()
        waitFor("edit-upload-again")
        shot("editor-upload-again")
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
