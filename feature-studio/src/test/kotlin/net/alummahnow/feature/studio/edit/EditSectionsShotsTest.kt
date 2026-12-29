package net.alummahnow.feature.studio.edit

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.TagServer
import net.alummahnow.core.bridge.studio.VideoSchedule
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.Lang
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.tags.WithTagHelp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Publish time and playlists on the edit page, and the date and time dialogs open over it. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class EditSectionsShotsTest(private val frame: String) {
    @get:Rule val compose = createComposeRule()

    private val isArabic = frame.startsWith("ar")
    private val zone = ZoneId.of("Africa/Cairo")

    /** In a month that is over: the calendar rings today's date, which would change the picture every day. */
    private val suggested = ZonedDateTime.of(2026, 11, 21, 9, 0, 0, 0, zone)

    private val playlists = listOf(
        StudioPlaylist("p1", "Tafsir series", true, mapOf("ar" to "سلسلة التفسير"), videoIds = listOf("v1")),
        StudioPlaylist("p2", "Khutbahs 2026", false, mapOf("ar" to "خطب ٢٠٢٦")),
        StudioPlaylist("p3", "Short lessons for travellers, students and families who listen on the way", true)
    )

    private fun shoot(
        name: String,
        publishTime: PublishTimeInput,
        lists: PlaylistsInput = PlaylistsInput(playlists),
        isPublic: Boolean = false,
        height: Int = 1_900,
        act: () -> Unit = {}
    ) {
        val screen = if ("tablet" in frame) "w1280dp-h${height.coerceAtLeast(800)}dp-xhdpi" else "w411dp-h${height}dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (isArabic) Lang.AR.qualifier else Lang.EN.qualifier}-$screen")
        RuntimeEnvironment.setFontScale(if ("font200" in frame) 2f else 1f)
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val title = if (isArabic) "مقدمة في التفسير" else "Introduction to Tafsir"
        val form = EditForm(title, "", isPublic, "quran_tafsir", if (isArabic) "ar" else "en", TagInput(listOf("tafsir")))
        val state = VideoEditUiState(
            loading = false,
            original = form,
            form = form,
            video = StudioVideo("v1", title),
            publishTime = publishTime,
            playlists = lists
        )
        compose.setContent {
            AunTheme(mode = if ("dark" in frame) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    WithTagHelp(TagServer(), "c1") {
                        VideoEditScreen(
                            state,
                            {},
                            {},
                            {},
                            {},
                            publishTime = PublishTimeActions({ suggested }, zone = zone),
                            playlists = PlaylistsActions("v1")
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        act()
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/edit_sections_${name}_$frame.png")
    }

    private val tall get() = if ("font200" in frame) 3_000 else 1_900

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test fun unscheduled() = shoot("unscheduled", PublishTimeInput(), height = tall)

    @Test fun scheduled() = shoot(
        "scheduled",
        PublishTimeInput(VideoSchedule("2026-12-25T18:00:00Z"), note = EditNote(R.string.studio_schedule_success)),
        PlaylistsInput(playlists, note = EditNote(R.string.studio_playlists_added, playlist = playlists[0])),
        height = tall
    )

    @Test fun public() = shoot("public", PublishTimeInput(), PlaylistsInput(emptyList()), isPublic = true, height = tall)

    @Test fun refused() = shoot(
        "refused",
        PublishTimeInput(picked = suggested, note = EditNote(R.string.studio_first_terms_required, isError = true, needsTerms = true)),
        PlaylistsInput(loadFailed = true),
        height = tall
    )

    @Test fun date() = shoot("date", PublishTimeInput(), height = 891) { tap("edit-schedule-choose") }

    @Test fun time() = shoot("time", PublishTimeInput(), height = 891) {
        tap("edit-schedule-choose")
        compose.onNodeWithTag("date-next").performClick()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun frames() = listOf(
            "en_light",
            "en_dark",
            "ar_light",
            "ar_dark",
            "en_dark_font200",
            "ar_dark_font200",
            "en_light_tablet",
            "ar_dark_tablet"
        )
    }
}
