package net.alummahnow.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R as Media3R
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.runBlocking
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.fixtures.captionFile
import net.alummahnow.player.captions.VowelMarkFont
import net.alummahnow.player.ui.CaptionSettingsDialog
import net.alummahnow.player.ui.CaptionStyle
import net.alummahnow.player.ui.CaptionStyleState
import net.alummahnow.player.ui.CaptionStyleStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The TV player's captions and their font: the usual one, or the one that adds vowel marks to Arabic but never to a verse. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvCaptionFramesTest(private val name: String) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val locale get() = StoreLocale.valueOf(name.uppercase())

    private fun player(vararg languages: Pair<String, String>) = PausedPlayer(
        "video",
        durationMs = 2_710_000,
        positionMs = 300_000,
        tracks = Tracks(
            ImmutableList.copyOf(
                languages.mapIndexed { i, (language, label) ->
                    val format = Format.Builder().setId("caption:$i").setSampleMimeType(MimeTypes.TEXT_VTT).setLanguage(language)
                        .setLabel(label).build()
                    Tracks.Group(TrackGroup(format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(i == 0))
                }
            )
        )
    )

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun show(player: PausedPlayer, vowelMarks: Boolean, onCaptions: () -> Unit = {}): PlayerView {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        checkNotNull(runBlocking { VowelMarkFont.load(RuntimeEnvironment.getApplication()) })
        lateinit var view: PlayerView
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                TvPlayer(player, vowelMarks, onCaptions) {
                    controllerShowTimeoutMs = 0
                    view = this
                }
            }
        }
        compose.waitForIdle()
        return view
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun shootCaption(file: String, language: String, text: String, vowelMarks: Boolean) {
        val player = player("ar" to "العربية", "en" to "English")
        val view = show(player, vowelMarks)
        compose.runOnIdle {
            view.hideController()
            player.showCues(captionFile(language, text))
        }
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/tv_player_captions_${file}_$name.png")
    }

    private val line = "أهلا بكم في هذا المرئي، ونبدأ معا من أول سورة الكهف\nإن شاء الله تعالى"

    @Test fun usual() = shootCaption("usual", "ar", line, vowelMarks = false)

    @Test fun vowelMarks() = shootCaption("vowel_marks", "ar", line, vowelMarks = true)

    @Test fun verse() = shootCaption("verse", "ar", "قال الله تعالى:\n﴿إِنَّ مَعَ ٱلْعُسْرِ يُسْرًۭا﴾ (الشرح ٦)", vowelMarks = true)

    @Test
    fun english() {
        val text = "Welcome to this video.\nWe start together from the beginning of the chapter."
        shootCaption("english", "en", text, vowelMarks = true)
    }

    @Test
    fun settings() {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val names = if (locale == StoreLocale.AR) listOf("العربية", "الإنجليزية") else listOf("Arabic", "English")
        val player = player("ar" to names[0], "en" to names[1])
        val store = CaptionStyleStore(RuntimeEnvironment.getApplication())
        val state = CaptionStyleState(store)
        compose.setContent { AunTheme(mode = ThemeMode.DARK) { CaptionSettingsDialog(player, state, onDismiss = {}) } }
        compose.onNodeWithTag("player-caption-font-vowel-marks").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertTrue("kept for the next video", store.load().vowelMarks)
        captureScreenRoboImage("src/test/screenshots/tv_player_caption_settings_$name.png")
        store.save(CaptionStyle())
    }

    @Test
    fun theCaptionsButtonIsThereForAVideoWithCaptions() {
        var opened = 0
        val view = show(player("ar" to "العربية"), vowelMarks = false) { opened++ }
        val button = view.findViewById<android.view.View>(Media3R.id.exo_subtitle)
        assertEquals(android.view.View.VISIBLE, button.visibility)
        compose.runOnIdle { button.performClick() }
        assertEquals(1, opened)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun params(): List<Array<Any>> = StoreLocale.entries.map { arrayOf(it.name.lowercase()) }
    }
}
