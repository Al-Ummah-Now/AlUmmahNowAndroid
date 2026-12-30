package net.alummahnow.viewer

import android.graphics.Insets
import android.provider.Settings
import android.view.WindowInsets
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.alummahnow.core.bridge.viewer.PlaylistVisibility
import net.alummahnow.core.bridge.viewer.ViewerPlaylist
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.comments.ReportSheet
import net.alummahnow.feature.viewer.engage.SavePlaylistSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The viewer's sheets with a form, in both languages: the button stays on screen above the keyboard, whatever stands
 * above it, and a tap beside the sheet does not throw away what was typed.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class FormSheetsTest(private val language: String) {
    @get:Rule val compose = createComposeRule()

    private val isArabic = language == "ar"
    private var dismissals = 0

    private fun open(device: Device, fontScale: Float = 1f, sheet: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("${if (isArabic) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        RuntimeEnvironment.setFontScale(fontScale)
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { sheet() }
            }
        }
        compose.waitForIdle()
    }

    private fun showKeyboard(device: Device) {
        compose.runOnUiThread {
            val keyboard = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, device.keyboard))
                .setVisible(WindowInsets.Type.ime(), true)
                .build()
            ShadowDialog.getLatestDialog()!!.window!!.decorView.dispatchApplyWindowInsets(keyboard)
        }
        compose.waitForIdle()
    }

    private fun assertInReach(tag: String, device: Device) {
        val button = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode()
        val screen = ShadowDialog.getLatestDialog()!!.window!!.decorView.height
        assertTrue("$tag is behind the keyboard", button.positionInRoot.y + button.size.height <= screen - device.keyboard)
        assertEquals("$tag is cut", button.size.height.toFloat(), button.boundsInRoot.height, 1f)
    }

    private fun capture(name: String) = captureScreenRoboImage("src/test/screenshots/form_sheet_${name}_${language}_dark.png")

    /** A tap beside the sheet asks; Cancel keeps [typed] in [field]. */
    private fun missedTapKeeps(field: String, typed: String) {
        compose.onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(centerX, 20f)) }
        compose.waitForIdle()
        compose.onNodeWithTag("confirm-dialog").assertIsDisplayed()
        assertEquals(0, dismissals)
        compose.onNodeWithTag("confirm-cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(field).assertTextContains(typed)
    }

    private fun newPlaylist(device: Device, fontScale: Float = 1f, shot: Boolean = false) {
        val name = if (isArabic) "دروس الفقه" else "Fiqh lessons"
        val playlists = List(30) { ViewerPlaylist("p$it", "$name ${it + 1}", 3, PlaylistVisibility.PUBLIC, emptySet()) }
        val created = mutableListOf<String>()
        open(device, fontScale) {
            SavePlaylistSheet("v1", playlists, false, {}, { title, _ -> created += title }, {}, { dismissals++ })
        }
        compose.onNodeWithTag("save-create").assertIsDisplayed()
        if (shot) capture("playlists")
        compose.onNodeWithTag("save-new-title").performTextInput(name)
        showKeyboard(device)
        assertInReach("save-create", device)
        compose.onNodeWithTag("save-create").performClick()
        compose.waitForIdle()
        assertEquals(listOf(name), created)
        assertEquals(0, dismissals)
    }

    @Test fun `a new playlist is made below many playlists`() = newPlaylist(Device.PHONE, shot = true)

    @Test fun `a new playlist is made on a small phone at 200 percent text`() = newPlaylist(Device.SMALL, fontScale = 2f)

    @Test
    fun `a missed tap keeps the new playlist's name`() {
        open(Device.PHONE) { SavePlaylistSheet("v1", emptyList(), false, {}, { _, _ -> }, {}, { dismissals++ }) }
        compose.onNodeWithTag("save-new-title").performTextInput("Tafsir")
        missedTapKeeps("save-new-title", "Tafsir")
    }

    private fun report(device: Device, fontScale: Float = 1f, shot: Boolean = false) {
        val sent = mutableListOf<String?>()
        open(device, fontScale) { ReportSheet({ _, details -> sent += details }, { dismissals++ }) }
        compose.onNodeWithTag("report-send").assertIsDisplayed()
        compose.onNodeWithTag("report-spam").performScrollTo().performClick()
        showKeyboard(device)
        compose.onNodeWithTag("report-details").performScrollTo().performTextInput("The link")
        assertInReach("report-send", device)
        if (shot) capture("report")
        compose.onNodeWithTag("report-send").performClick()
        compose.waitForIdle()
        assertEquals(listOf<String?>("The link"), sent)
        assertEquals(0, dismissals)
    }

    @Test fun `a report is sent above the keyboard`() = report(Device.PHONE, shot = true)

    @Test fun `a report is sent on a small phone at 200 percent text`() = report(Device.SMALL, fontScale = 2f)

    @Test
    fun `a missed tap keeps a report's details`() {
        open(Device.PHONE) { ReportSheet({ _, _ -> }, { dismissals++ }) }
        compose.onNodeWithTag("report-details").performTextInput("The link")
        missedTapKeeps("report-details", "The link")
    }

    /** A phone and its keyboard in pixels. */
    private enum class Device(val qualifiers: String, val keyboard: Int) {
        PHONE("w411dp-h891dp-port-xxhdpi", 1000),
        SMALL("w320dp-h568dp-port-xhdpi", 500)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages(): List<String> = listOf("en", "ar")
    }
}
