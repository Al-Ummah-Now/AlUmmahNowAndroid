package net.alummahnow.feature.upload

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadNotice
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadStop
import net.alummahnow.core.bridge.studio.UploadWaiting
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class UploadScreenshotTest {
    private val playlists = listOf(
        StudioPlaylist("p1", "Original series", true, mapOf("en" to "Tafsir series", "ar" to "سلسلة التفسير")),
        StudioPlaylist("p2", "Original talks", false, mapOf("en" to "Khutbahs", "ar" to "الخطب"))
    )

    /**
     * Creator content (files, titles, playlists, tags, queue) in the frame's language. Generated titles come from
     * TitlePattern, with the frame language's digits («التفسير ٠١», "Tafsir 01").
     */
    private fun state(arabic: Boolean) = if (arabic) {
        UploadUiState(
            files = listOf(
                PickedFile("u1", "مقدمة-التفسير.mp4", 734_003_200, "video/mp4"),
                PickedFile("u2", "أسباب-النزول.mp4", 512_000_000, "video/mp4")
            ),
            form = SetForAll(
                titlePattern = "التفسير {n}",
                padNumbers = true,
                category = "quran_tafsir",
                language = "ar",
                playlistIds = setOf("p1"),
                tags = TagInput(listOf("تفسير", "قرآن"))
            ),
            playlists = playlists,
            queue = listOf(
                UploadItem("q1", "تذكير رمضان", UploadPhase.UPLOADING, 300_000_000, 700_000_000, null, null),
                UploadItem("q2", "السيرة: الهجرة", UploadPhase.PAUSED, 50_000_000, 400_000_000, null, null),
                UploadItem("q3", "السيرة: غزوة أحد", UploadPhase.FAILED, 0, 400_000_000, null, "network"),
                UploadItem("q4", "السيرة: غزوة بدر", UploadPhase.DONE, 400_000_000, 400_000_000, "v", null)
            )
        )
    } else {
        UploadUiState(
            files = listOf(
                PickedFile("u1", "tafsir-01.mp4", 734_003_200, "video/mp4"),
                PickedFile("u2", "tafsir-02.mp4", 512_000_000, "video/mp4")
            ),
            form = SetForAll(
                titlePattern = "Tafsir {n}",
                padNumbers = true,
                category = "quran_tafsir",
                language = "ar",
                playlistIds = setOf("p1"),
                tags = TagInput(listOf("tafsir", "quran"))
            ),
            playlists = playlists,
            queue = listOf(
                UploadItem("q1", "Ramadan reminder", UploadPhase.UPLOADING, 300_000_000, 700_000_000, null, null),
                UploadItem("q2", "Seerah: the Hijrah", UploadPhase.PAUSED, 50_000_000, 400_000_000, null, null),
                UploadItem("q3", "Seerah: the Battle of Uhud", UploadPhase.FAILED, 0, 400_000_000, null, "network"),
                UploadItem("q4", "Seerah: the Battle of Badr", UploadPhase.DONE, 400_000_000, 400_000_000, "v", null)
            )
        )
    }
    private val actions = UploadActions({}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}, {}, {}, { ZonedDateTime.now() }, onEdit = {})

    private fun screen(arabic: Boolean) = @Composable {
        val state = state(arabic)
        val locale = Locale.forLanguageTag(if (arabic) "ar" else "en")
        val titles = state.files.indices.map { i ->
            TitlePattern.apply(state.form.titlePattern, state.files[i].name, i, LocalDate.of(2026, 11, 21), "", locale, pad = 2)
        }
        UploadScreen(state, titles, actions)
    }

    /** A refused upload says why: the Terms, or the account. */
    private fun refused(arabic: Boolean) = @Composable {
        val (first, second) = if (arabic) "تذكير رمضان" to "السيرة: الهجرة" else "Ramadan reminder" to "Seerah: the Hijrah"
        val queue = listOf(
            UploadItem("q1", first, UploadPhase.FAILED, 0, 400_000_000, null, "forbidden: terms"),
            UploadItem("q2", second, UploadPhase.FAILED, 0, 400_000_000, null, "forbidden: role")
        )
        UploadScreen(UploadUiState(queue = queue), emptyList(), actions, termsRefused = setOf("q1"))
    }

    private fun shootRefused(name: String, qualifiers: String, mode: ThemeMode, fontScale: Float = 1f) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val screen = refused(arabic = qualifiers.startsWith("ar"))
        captureRoboImage("src/test/screenshots/$name.png") { AunTheme(mode = mode) { screen() } }
    }

    @Test fun refusedEnDark() = shootRefused("upload_refused_en_dark_phone", "en-ldltr-w411dp-h1600dp-port-xxhdpi", ThemeMode.DARK)

    @Test fun refusedEnLight() = shootRefused("upload_refused_en_light_phone", "en-ldltr-w411dp-h1600dp-port-xxhdpi", ThemeMode.LIGHT)

    @Test fun refusedArDark() = shootRefused("upload_refused_ar_dark_phone", "ar-ldrtl-w411dp-h1600dp-port-xxhdpi", ThemeMode.DARK)

    @Test fun refusedArLight() = shootRefused("upload_refused_ar_light_phone", "ar-ldrtl-w411dp-h1600dp-port-xxhdpi", ThemeMode.LIGHT)

    @Test fun refusedFont200ArLight() =
        shootRefused("upload_refused_font200_ar_light_phone", "ar-ldrtl-w411dp-h2400dp-port-xxhdpi", ThemeMode.LIGHT, fontScale = 2f)

    /**
     * No room on the device: the batch is refused with how much its copies need and how much is free, and a queued video
     * that had no room when its turn came fails with the same numbers and a Retry.
     */
    private fun noRoom(arabic: Boolean) = @Composable {
        val (first, second) = if (arabic) "مقدمة-التفسير.mp4" to "أسباب-النزول.mp4" else "tafsir-01.mp4" to "tafsir-02.mp4"
        val queued = if (arabic) "السيرة: غزوة أحد" else "Seerah: the Battle of Uhud"
        val shortfall = SpaceShortfall(40_500_000_000, 3_100_000_000)
        val state = UploadUiState(
            files = listOf(
                PickedFile("u1", first, 24_000_000_000, "video/mp4"),
                PickedFile("u2", second, 16_000_000_000, "video/mp4")
            ),
            noRoom = NoRoom(shortfall, 2),
            queue = listOf(
                UploadItem("q1", queued, UploadPhase.FAILED, 0, 12_000_000_000, null, null, SpaceShortfall(12_500_000_000, 3_100_000_000))
            )
        )
        UploadScreen(state, state.files.map { it.name.substringBeforeLast('.') }, actions)
    }

    private fun shootNoRoom(name: String, qualifiers: String, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val screen = noRoom(arabic = qualifiers.startsWith("ar"))
        captureRoboImage("src/test/screenshots/$name.png") { AunTheme(mode = mode) { screen() } }
    }

    @Test fun noRoomEnDark() = shootNoRoom("upload_no_room_en_dark_phone", "en-ldltr-w411dp-h1800dp-port-xxhdpi", ThemeMode.DARK)

    @Test fun noRoomEnLight() = shootNoRoom("upload_no_room_en_light_phone", "en-ldltr-w411dp-h1800dp-port-xxhdpi", ThemeMode.LIGHT)

    @Test fun noRoomArDark() = shootNoRoom("upload_no_room_ar_dark_phone", "ar-ldrtl-w411dp-h1800dp-port-xxhdpi", ThemeMode.DARK)

    @Test fun noRoomArLight() = shootNoRoom("upload_no_room_ar_light_phone", "ar-ldrtl-w411dp-h1800dp-port-xxhdpi", ThemeMode.LIGHT)

    private val longEn =
        "Friday khutbah: patience at the first shock, gratitude in ease, and how the Companions held on through the " +
            "year of sorrow, a full reading of the hadith with its chains, what scholars drew from it across the " +
            "centuries, and the community's questions answered at the end"
    private val longAr =
        "خطبة الجمعة: الصبر عند الصدمة الأولى، والشكر في الرخاء، وكيف ثبت الصحابة في عام الحزن، قراءة كاملة للحديث " +
            "بأسانيده، وما استنبطه العلماء منه عبر القرون، وأسئلة المجتمع مع أجوبتها في الختام"

    /**
     * Long titles (no 100-character limit): the first file's in the frame's language, the second in the other one, each
     * in its own direction. With [overCap], the second is one character over the 1,000 cap: it says so in place and at
     * Upload, and a queued upload the server refused with `title_too_long` says why.
     */
    private fun longTitles(arabic: Boolean, overCap: Boolean) = @Composable {
        val (own, other) = if (arabic) longAr to longEn else longEn to longAr
        val second = if (overCap) {
            List(VideoTitle.MAX / other.length + 2) { other }.joinToString(" ").let {
                it.substring(
                    0,
                    it.offsetByCodePoints(
                        0,
                        VideoTitle.MAX + 1
                    )
                )
            }
        } else {
            other
        }
        val state = UploadUiState(
            files = listOf(
                PickedFile("u1", "khutbah-2026-12-18.mp4", 734_003_200, "video/mp4", titleOverride = own),
                PickedFile("u2", "khutbah-2026-12-11.mp4", 512_000_000, "video/mp4", titleOverride = second)
            ),
            error = if (overCap) UploadViewModel.TITLE_TOO_LONG else null,
            queue = listOf(
                UploadItem("q1", own, UploadPhase.UPLOADING, 300_000_000, 700_000_000, null, null),
                UploadItem("q2", other, UploadPhase.FAILED, 0, 400_000_000, null, if (overCap) "invalid: title_too_long" else "network")
            )
        )
        UploadScreen(state, state.files.map { it.titleOverride.orEmpty() }, actions)
    }

    private fun shootLong(name: String, qualifiers: String, mode: ThemeMode, overCap: Boolean) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val screen = longTitles(arabic = qualifiers.startsWith("ar"), overCap = overCap)
        captureRoboImage("src/test/screenshots/$name.png") { AunTheme(mode = mode) { screen() } }
    }

    @Test fun longEnDark() = shootLong("upload_long_title_en_dark_phone", "en-ldltr-w411dp-h2000dp-port-xxhdpi", ThemeMode.DARK, false)

    @Test fun longEnLight() = shootLong("upload_long_title_en_light_phone", "en-ldltr-w411dp-h2000dp-port-xxhdpi", ThemeMode.LIGHT, false)

    @Test fun longArDark() = shootLong("upload_long_title_ar_dark_phone", "ar-ldrtl-w411dp-h2000dp-port-xxhdpi", ThemeMode.DARK, false)

    @Test fun longArLight() = shootLong("upload_long_title_ar_light_phone", "ar-ldrtl-w411dp-h2000dp-port-xxhdpi", ThemeMode.LIGHT, false)

    @Test fun overCapEnDark() =
        shootLong("upload_title_too_long_en_dark_phone", "en-ldltr-w411dp-h2000dp-port-xxhdpi", ThemeMode.DARK, true)

    @Test fun overCapEnLight() =
        shootLong("upload_title_too_long_en_light_phone", "en-ldltr-w411dp-h2000dp-port-xxhdpi", ThemeMode.LIGHT, true)

    @Test fun overCapArDark() =
        shootLong("upload_title_too_long_ar_dark_phone", "ar-ldrtl-w411dp-h2000dp-port-xxhdpi", ThemeMode.DARK, true)

    @Test fun overCapArLight() =
        shootLong("upload_title_too_long_ar_light_phone", "ar-ldrtl-w411dp-h2000dp-port-xxhdpi", ThemeMode.LIGHT, true)

    private fun shoot(name: String, qualifiers: String, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val screen = screen(arabic = qualifiers.startsWith("ar"))
        captureRoboImage("src/test/screenshots/$name.png") { AunTheme(mode = mode) { screen() } }
    }

    @Test fun enLight() = shoot("upload_en_light_phone", "en-ldltr-w411dp-h1600dp-port-xxhdpi", ThemeMode.LIGHT)

    @Test fun enDark() = shoot("upload_en_dark_phone", "en-ldltr-w411dp-h1600dp-port-xxhdpi", ThemeMode.DARK)

    @Test fun arDark() = shoot("upload_ar_dark_phone", "ar-ldrtl-w411dp-h1600dp-port-xxhdpi", ThemeMode.DARK)

    @Test fun arLight() = shoot("upload_ar_light_phone", "ar-ldrtl-w411dp-h1600dp-port-xxhdpi", ThemeMode.LIGHT)

    @Test fun tabletArDark() = shoot("upload_ar_dark_tablet", "ar-ldrtl-w1280dp-h800dp-land-xhdpi", ThemeMode.DARK)

    /** The states of the approved design: good and slow line, no internet, what needs the person, and the ends. */
    private fun stateQueue(name: String, ar: Boolean): List<UploadItem> {
        fun t(en: String, arabic: String) = if (ar) arabic else en
        val patience = t("Friday khutbah: patience", "خطبة الجمعة: الصبر")
        val tafsir = t("Tafsir of Surah Al-Kahf, part 2", "تفسير سورة الكهف، الجزء الثاني")
        val ramadan = t("Ramadan reminders", "تذكيرات رمضان")
        val long = t(
            "VID_20261227_193015_Lecture_on_the_rights_of_neighbours_full_recording_final",
            "محاضرة_عن_حقوق_الجار_التسجيل_الكامل_النسخة_النهائية_للنشر_على_القناة"
        )
        fun item(id: String, title: String, phase: UploadPhase, percent: Long) = UploadItem(id, title, phase, percent, 100, "v", null)
        val up = item("q1", patience, UploadPhase.UPLOADING, 42)
        val turn = item("q2", tafsir, UploadPhase.QUEUED, 8)
        val last = item("q3", long, UploadPhase.QUEUED, 0)
        return when (name) {
            "good" -> listOf(up.copy(secondsLeft = 240), item("q2", tafsir, UploadPhase.UPLOADING, 8).copy(secondsLeft = 720), last)
            "slow" -> listOf(up.copy(secondsLeft = 10_800, slow = true), turn, last)
            "offline" -> listOf(up.copy(phase = UploadPhase.WAITING, waiting = UploadWaiting.INTERNET), turn, last)
            "ends" -> listOf(
                up.copy(resumed = true),
                item("q2", tafsir, UploadPhase.PAUSED, 68),
                item("q3", ramadan, UploadPhase.DONE, 100)
            )
            "told" -> listOf(
                item("q1", patience, UploadPhase.DONE, 100).copy(notice = UploadNotice.PUBLISH_TIME_PASSED),
                item("q2", tafsir, UploadPhase.DONE, 100).copy(notice = UploadNotice.SETTINGS_NOT_SAVED),
                item("q3", ramadan, UploadPhase.DONE, 100)
            )
            "processed" -> listOf(
                item("q1", patience, UploadPhase.DONE, 100).copy(videoId = "processing"),
                item("q2", tafsir, UploadPhase.DONE, 100).copy(videoId = "ready"),
                item("q3", ramadan, UploadPhase.DONE, 100).copy(videoId = "failed")
            )
            else -> listOf(
                item("q1", tafsir, UploadPhase.WAITING, 68).copy(waiting = UploadWaiting.SIGN_IN),
                item("q2", patience, UploadPhase.PAUSED, 42).copy(finishBy = LocalDate.of(2026, 12, 30)),
                item("q3", t("The night prayer", "قيام الليل"), UploadPhase.FAILED, 0).copy(stop = UploadStop.FILE_GONE),
                item("q4", t("Seerah: the Hijrah", "السيرة: الهجرة"), UploadPhase.WAITING, 0)
                    .copy(waiting = UploadWaiting.LATER, retryAtMs = SHOT_NOW + 5 * DAY / 24),
                item("q5", ramadan, UploadPhase.FAILED, 0).copy(stop = UploadStop.DELETED),
                item("q6", long, UploadPhase.FAILED, 0).copy(stop = UploadStop.TERMS)
            )
        }
    }

    private fun shootStates(qualifiers: String, mode: ThemeMode, device: String, fontScale: Float = 1f) {
        val ar = qualifiers.startsWith("ar")
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        for (name in listOf("good", "slow", "offline", "needs_you", "ends", "told", "processed")) {
            val language = if (ar) "ar" else "en"
            captureRoboImage("src/test/screenshots/upload_state_${name}_${language}_${mode.name.lowercase()}_$device.png") {
                AunTheme(mode = mode) {
                    val status = mapOf("ready" to ContentStatus.PUBLISHED, "failed" to ContentStatus.FAILED)
                    val state = UploadUiState(queue = stateQueue(name, ar), videoStatus = status)
                    UploadScreen(state, emptyList(), actions, nowMs = SHOT_NOW)
                }
            }
        }
    }

    @Test fun statesEnDark() = shootStates("en-ldltr-w411dp-h2000dp-port-xxhdpi", ThemeMode.DARK, "phone")

    @Test fun statesEnLight() = shootStates("en-ldltr-w411dp-h2000dp-port-xxhdpi", ThemeMode.LIGHT, "phone")

    @Test fun statesArDark() = shootStates("ar-ldrtl-w411dp-h2000dp-port-xxhdpi", ThemeMode.DARK, "phone")

    @Test fun statesArLight() = shootStates("ar-ldrtl-w411dp-h2000dp-port-xxhdpi", ThemeMode.LIGHT, "phone")

    @Test fun statesTabletEn() = shootStates("en-ldltr-w1280dp-h900dp-land-xhdpi", ThemeMode.DARK, "tablet")

    @Test fun statesTabletAr() = shootStates("ar-ldrtl-w1280dp-h900dp-land-xhdpi", ThemeMode.DARK, "tablet")

    @Test fun statesFont200Ar() = shootStates("ar-ldrtl-w411dp-h3400dp-port-xxhdpi", ThemeMode.LIGHT, "font200", fontScale = 2f)

    private companion object {
        const val DAY = 86_400_000L

        /** 2026-12-29T12:00:00Z */
        const val SHOT_NOW = 1_798_545_600_000L
    }
}
