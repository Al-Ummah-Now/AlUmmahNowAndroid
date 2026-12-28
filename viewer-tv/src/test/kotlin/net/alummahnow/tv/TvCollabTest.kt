package net.alummahnow.tv

import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.R as Media3R
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.FakeViewerRepository
import net.alummahnow.viewer.CreditCatalog
import net.alummahnow.viewer.CreditFixture
import net.alummahnow.viewer.CreditViewer
import net.alummahnow.viewer.WithFixtureImages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The channels of one video on a TV: on a card, over the player, and in their list, with a remote. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvCollabTest {
    /** A TV is never in touch mode, where a button cannot have the focus */
    @get:Rule(order = 0)
    val remote = object : ExternalResource() {
        override fun before() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val account = CreditViewer(FakeViewerRepository(), CreditFixture.nur.id)

    @Test
    fun `the remote goes from the play button to the channels, to the seek bar, and back`() {
        play(CreditFixture.two)
        focus(Media3R.id.exo_play_pause)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("tv-credit").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("seek bar", view(Media3R.id.exo_progress).isFocused)
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("tv-credit").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("play button", view(Media3R.id.exo_play_pause).isFocused)
    }

    @Test
    fun `the list opens on the first button, subscribes to one channel, and Back returns`() {
        play(CreditFixture.two)
        openPanel()
        wait(hasTestTag("credit-subscribe-c-nur") and isFocused())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("credit-subscribe-c-bayan").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        wait(hasTestTag("credit-subscribe-c-bayan") and hasContentDescription("Subscribed to", substring = true))
        assertEquals(setOf("c-nur", "c-bayan"), account.channels)
        // Nothing behind the list takes the focus
        repeat(3) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        compose.onNodeWithTag("credit-subscribe-c-bayan").assertIsFocused()
        back()
        compose.onNodeWithTag("tv-credit-panel").assertDoesNotExist()
        wait(hasTestTag("tv-credit") and isFocused())
    }

    @Test
    fun `made for kids, the list has names only and Back closes it`() {
        play(CreditFixture.kids)
        openPanel()
        compose.onNodeWithTag("credit-subscribe-c-nur").assertDoesNotExist()
        compose.onNodeWithTag("credit-subscribe-c-bayan").assertDoesNotExist()
        back()
        compose.onNodeWithTag("tv-credit-panel").assertDoesNotExist()
        wait(hasTestTag("tv-credit") and isFocused())
    }

    @Test
    fun `a guest who subscribes is taken to sign in`() {
        var asked = 0
        play(CreditFixture.two, viewer = TvCreditViewer(account, onSignIn = { asked++ }))
        openPanel()
        wait(hasTestTag("credit-subscribe-c-nur") and isFocused())
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { asked == 1 }
        assertEquals(setOf("c-nur"), account.channels)
    }

    @Test
    fun `a video of one channel has the player as it was`() {
        play(CreditFixture.plain)
        compose.onNodeWithTag("tv-credit").assertDoesNotExist()
    }

    @Test fun cardsEnglish() = cards(StoreLocale.EN, ThemeMode.DARK)

    @Test fun cardsArabic() = cards(StoreLocale.AR, ThemeMode.DARK)

    @Test fun cardsArabicLight() = cards(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun watchEnglish() = watch(StoreLocale.EN, ThemeMode.DARK)

    @Test fun watchArabic() = watch(StoreLocale.AR, ThemeMode.DARK)

    @Test fun watchArabicLight() = watch(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun sheetEnglish() = sheet(StoreLocale.EN, ThemeMode.DARK)

    @Test fun sheetArabic() = sheet(StoreLocale.AR, ThemeMode.DARK)

    @Test fun sheetArabicLight() = sheet(StoreLocale.AR, ThemeMode.LIGHT)

    private fun cards(locale: StoreLocale, mode: ThemeMode) {
        show(locale, mode) { TvHomeFeed(CreditCatalog(arabic = locale == StoreLocale.AR), onVideo = {}) }
        wait(hasTestTag("card-credit"))
        capture("cards", locale, mode)
    }

    private fun watch(locale: StoreLocale, mode: ThemeMode) {
        play(CreditFixture.four, locale, mode)
        focus(Media3R.id.exo_play_pause)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        capture("watch", locale, mode)
    }

    private fun sheet(locale: StoreLocale, mode: ThemeMode) {
        play(CreditFixture.four, locale, mode)
        openPanel()
        capture("sheet", locale, mode)
    }

    private fun capture(name: String, locale: StoreLocale, mode: ThemeMode) {
        compose.waitForIdle()
        val file = "tv_collab_${name}_${locale.name.lowercase()}_${mode.name.lowercase()}.png"
        compose.onRoot().captureRoboImage("src/test/screenshots/$file")
    }

    private fun show(locale: StoreLocale, mode: ThemeMode, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        compose.setContent { AunTheme(mode = mode) { WithFixtureImages(content) } }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun play(
        video: VideoSummary,
        locale: StoreLocale = StoreLocale.EN,
        mode: ThemeMode = ThemeMode.DARK,
        viewer: TvCreditViewer = TvCreditViewer(account, "u-salma")
    ) {
        val language = locale.name.lowercase()
        val title = video.title.translations[language] ?: video.title.fallback
        val player = FixedPlayer(positionMs = 300_000, durationMs = 2_710_000)
        show(locale, mode) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                TvPlayer(
                    player,
                    vowelMarks = true,
                    onCaptions = {},
                    overlay = video.credit(language)?.let { credit -> { view -> TvCredit(video.id, title, credit, view, viewer) } }
                ) {
                    controllerShowTimeoutMs = 0
                    showController()
                }
            }
        }
        if (video.collaborators.isNotEmpty()) wait(hasTestTag("tv-credit"))
        compose.waitForIdle()
    }

    private fun openPanel() {
        focus(Media3R.id.exo_play_pause)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        wait(hasTestTag("tv-credit-panel"))
        compose.waitForIdle()
    }

    private fun view(id: Int): View = compose.activity.window.decorView.findViewById(id)

    private fun focus(id: Int) {
        compose.runOnUiThread { view(id).requestFocus() }
        compose.waitForIdle()
    }

    /** As the remote does it: to the window, which gives it to whatever has the focus, a view or a composable. */
    private fun press(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun wait(matcher: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
}
