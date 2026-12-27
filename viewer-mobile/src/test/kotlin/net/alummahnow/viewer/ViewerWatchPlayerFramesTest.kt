package net.alummahnow.viewer

import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.google.common.collect.ImmutableList
import java.time.Instant
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.AudioTrackInfo
import net.alummahnow.core.bridge.model.AudioTrackKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.viewer.SavedProgress
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.FakeViewerRepository
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.fixtures.captionFile
import net.alummahnow.player.R as PlayerR
import net.alummahnow.player.WatchedThisSession
import net.alummahnow.player.captions.VowelMarkFont
import net.alummahnow.player.ui.CaptionStyle
import net.alummahnow.player.ui.CaptionStyleStore
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The watch page's player as on the website (#165): resumed where the viewer stopped with "Start from beginning", chapter
 * markers and the chapter bar, the Next button, the Autoplay switch and the picture-in-picture button; the settings sheet
 * (Quality "Auto", 0.25× to 2×, the audio tracks, captions named in the app's language and marked when machine-made,
 * caption style); the end screen counting down to Up next; the error screen with "Report a problem". Roborazzi goldens
 * (recorded on Linux): en and ar, dark and light, phone and tablet. One activity per frame.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerWatchPlayerFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val suffix get() = "${look.file}_${if (tablet) "tablet" else "phone"}"
    private val zone = TimeZone.getDefault()
    private val resources get() = RuntimeEnvironment.getApplication().resources

    @Before
    fun qualifiers() {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w411dp-h891dp-port-xxhdpi"
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Riyadh"))
        WatchedThisSession.clear()
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
    }

    @After
    fun restore() {
        TimeZone.setDefault(zone)
        WatchedThisSession.clear()
    }

    /** Autoplay on, as it starts for everyone. */
    private val autoplay = AutoplayPreference(
        RuntimeEnvironment.getApplication().getSharedPreferences("frames-autoplay", android.content.Context.MODE_PRIVATE).also {
            it.edit().clear().commit()
        },
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
    )

    /** The viewer stopped five minutes into Surat Al-Kahf last time. */
    private val viewer: ViewerRepository = object : ViewerRepository by FakeViewerRepository(look.ar) {
        override suspend fun savedProgress(videoId: String) = SavedProgress(RESUME_S, DURATION_S, completed = false)
    }

    /** The video's two audio tracks, as `GET /api/videos/{id}` names them. */
    private val catalog: CatalogRepository = object : CatalogRepository by WatchChannelCatalog {
        override suspend fun video(id: String): VideoDetail = WatchChannelCatalog.video(id).copy(
            audioTracks = listOf(
                AudioTrackInfo("a-ar", "ar", "العربية", AudioTrackKind.ORIGINAL, isDefault = true),
                AudioTrackInfo("a-en", "en", "English", AudioTrackKind.DUB, isDefault = false)
            )
        )
    }

    /** What the stream offers: three renditions, the two audio tracks, and the creator's Arabic captions plus a machine English track. */
    private fun streamTracks(): Tracks {
        fun group(
            format: Format,
            selected: Boolean = false
        ) = Tracks.Group(TrackGroup(format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(selected))
        val video = Tracks.Group(
            TrackGroup(
                *listOf(1080, 720, 360).map { h ->
                    Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setWidth(h * 16 / 9).setHeight(h).build()
                }.toTypedArray()
            ),
            true,
            intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED, C.FORMAT_HANDLED),
            booleanArrayOf(true, true, true)
        )
        val audio = listOf("ar" to "العربية", "en" to "English").mapIndexed { i, (lang, label) ->
            group(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setLanguage(lang).setLabel(label).build(), selected = i == 0)
        }
        val captions = listOf(
            Triple("ar", if (look.ar) "العربية" else "Arabic", true),
            Triple("en", if (look.ar) "الإنجليزية (ترجمة آلية)" else "English (auto-translated)", false)
        ).mapIndexed { i, (lang, label, on) ->
            group(
                Format.Builder().setId("caption:$i").setSampleMimeType(MimeTypes.TEXT_VTT).setLanguage(lang).setLabel(label).build(),
                selected = on
            )
        }
        return Tracks(ImmutableList.copyOf(listOf(video) + audio + captions))
    }

    private fun show(player: PausedPlayer, viewer: ViewerRepository = this.viewer) {
        compose.setContent {
            AunTheme(mode = look.mode) {
                CompositionLocalProvider(LocalNowMs provides { NOW }) {
                    DiscoveryFrameShell(
                        catalog,
                        Routes.watch(WatchChannelCatalog.MAIN_ID),
                        look.ar,
                        viewer = viewer,
                        player = player,
                        autoplay = autoplay,
                        pip = remember { ViewerPictureInPicture(compose.activity) }
                    )
                }
            }
        }
        waitForTag("watch-channel")
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/${name}_$suffix.png")
    }

    private fun resumed() = PausedPlayer(
        WatchChannelCatalog.MAIN_ID,
        DURATION_MS,
        RESUME_MS,
        bufferedMs = RESUME_MS + 90_000,
        tracks = streamTracks(),
        videoSize = androidx.media3.common.VideoSize(1280, 720)
    )

    @Test
    fun resume() {
        show(resumed())
        waitForTag("player-start-over")
        waitForTag("watch-chapter-bar")
        capture("watch_player_resume")
    }

    /** A caption while the controls show: between them, never under a button. */
    @Test
    fun captions() {
        val player = resumed()
        show(player, viewer = FakeViewerRepository(look.ar))
        val caption = if (look.ar) {
            "أهلًا بكم في هذا المرئي، ونبدأ معًا من أول سورة الكهف إن شاء الله"
        } else {
            "Welcome to this video. We start together from the beginning of Surat Al-Kahf"
        }
        compose.runOnIdle { player.showCaption(caption) }
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasText(caption)).fetchSemanticsNodes().isNotEmpty() }
        capture("watch_player_captions")
    }

    /** The same on a narrow phone, with a caption that has its source: readable, and clear of the buttons and the timeline. */
    @Test
    fun captionsNarrow() {
        assumeFalse("a phone", tablet)
        RuntimeEnvironment.setQualifiers("+w360dp-h780dp")
        val player = resumed()
        show(player, viewer = FakeViewerRepository(look.ar))
        val caption = if (look.ar) {
            "نص أطول من ذلك، بالطول الذي يأخذ سطرين على هاتف تمسكه بيد واحدة"
        } else {
            "A longer caption, of the length that takes two lines on a phone held upright in one hand"
        }
        val source = if (look.ar) "\u200fالمصدر: مؤسسة القرآن" else "Source: Quran Foundation"
        compose.runOnIdle { player.showCaption("$caption\n$source") }
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasText(caption)).fetchSemanticsNodes().isNotEmpty() }
        capture("watch_player_captions_360dp")
    }

    /** Arabic captions in the font that adds vowel marks: marks whole above and below, on two lines. */
    @Test
    fun captionsVowelMarks() =
        vowelMarks("watch_player_captions_vowel_marks", "أهلا بكم في هذا المرئي، ونبدأ معا من أول سورة الكهف\nإن شاء الله تعالى")

    /** With the same font chosen a recognized verse keeps the usual one, with the marks it was served with. */
    @Test
    fun captionsVowelMarksVerse() =
        vowelMarks("watch_player_captions_vowel_marks_verse", "قال الله تعالى:\n﴿إِنَّ مَعَ ٱلْعُسْرِ يُسْرًۭا﴾ (الشرح ٦)")

    /** And an English caption is as it was. */
    @Test
    fun captionsVowelMarksEnglish() =
        vowelMarks("watch_player_captions_vowel_marks_english", "Welcome to this video.\nWe start together from the beginning.", "en")

    private fun vowelMarks(name: String, caption: String, language: String = "ar") {
        assumeFalse("dark is enough", look.mode == ThemeMode.LIGHT)
        val context = RuntimeEnvironment.getApplication()
        checkNotNull(runBlocking { VowelMarkFont.load(context) })
        CaptionStyleStore(context).save(CaptionStyle(vowelMarks = true))
        val player = resumed()
        show(player, viewer = FakeViewerRepository(look.ar))
        compose.runOnIdle { player.showCues(captionFile(language, caption)) }
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasText(caption)).fetchSemanticsNodes().isNotEmpty() }
        capture(name)
    }

    /** Turned off with the player's own button: play and skip are back in the middle. */
    @Test
    fun captionsOff() {
        show(resumed(), viewer = FakeViewerRepository(look.ar))
        compose.onNodeWithTag("player-captions").performClick()
        capture("watch_player_captions_off")
    }

    @Test
    fun settings() {
        show(resumed())
        waitForTag("player-start-over")
        compose.onNodeWithContentDescription(resources.getString(PlayerR.string.aun_player_settings)).performClick()
        waitForTag("player-settings")
        capture("watch_player_settings")
    }

    /** The bottom of the same sheet: audio tracks, captions with their notes, and the caption style. */
    @Test
    fun settingsCaptions() {
        show(resumed())
        waitForTag("player-start-over")
        compose.onNodeWithContentDescription(resources.getString(PlayerR.string.aun_player_settings)).performClick()
        waitForTag("player-settings")
        // To the end of the sheet, whatever its height on this device.
        compose.onNodeWithTag("player-settings").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, SHEET_END_PX) }
        capture("watch_player_settings_captions")
    }

    @Test
    fun endScreen() {
        val player = resumed()
        show(player)
        waitForTag("player-start-over")
        // From here the clock only moves when the test moves it: the countdown is one second in, on every runner.
        compose.mainClock.autoAdvance = false
        player.end()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(COUNTDOWN_SHOWN_MS)
        capture("watch_player_end")
    }

    @Test
    fun error() {
        show(PausedPlayer(WatchChannelCatalog.MAIN_ID, DURATION_MS, failed = true))
        waitForTag("player-report-problem")
        capture("watch_player_error")
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L
        private const val DURATION_S = 2_710.0
        private const val RESUME_S = 300.0
        private const val DURATION_MS = 2_710_000L
        private const val RESUME_MS = 300_000L
        private const val COUNTDOWN_SHOWN_MS = 1_000L
        private const val SHEET_END_PX = 10_000f
        private val NOW = Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_tablet={1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}
