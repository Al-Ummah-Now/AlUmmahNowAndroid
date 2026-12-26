package net.alummahnow.design

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.components.FanousHeaderBar
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.SheetStatusBarFollowsHeader
import net.alummahnow.design.theme.SystemBarsFollowTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.design.theme.enableThemedEdgeToEdge
import net.alummahnow.design.theme.sheetIsUnderStatusBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The status and navigation bar icons go by the theme picked in the app, whatever the device is set to. */
@RunWith(AndroidJUnit4::class)
class SystemBarsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun check() {
        var mode by mutableStateOf<ThemeMode?>(ThemeMode.DARK)
        compose.runOnUiThread { compose.activity.enableThemedEdgeToEdge() }
        compose.setContent { AunTheme(mode = mode) { SystemBarsFollowTheme() } }
        assertBars(darkIcons = false)
        mode = ThemeMode.LIGHT
        assertBars(darkIcons = true)
        mode = ThemeMode.DARK
        assertBars(darkIcons = false)
        deviceChanges()
        assertBars(darkIcons = false)
    }

    /** What the window is told when it turns, folds, or comes back from the small window. */
    private fun deviceChanges() = compose.runOnUiThread {
        val decor = compose.activity.window.decorView
        decor.dispatchConfigurationChanged(Configuration(decor.resources.configuration).apply { screenWidthDp /= 2 })
    }

    @Test
    @Config(sdk = [35], qualifiers = "notnight")
    fun `light icons on the header that is dark in both modes`() {
        var header by mutableStateOf(true)
        var follows by mutableStateOf(false)
        compose.setContent {
            AunTheme(mode = ThemeMode.LIGHT) {
                SystemBarsFollowTheme { if (header) FanousHeaderBar(insets = WindowInsets(top = 24.dp), followMode = follows) {} }
            }
        }
        assertBars(darkIcons = true, darkStatusIcons = false)
        deviceChanges()
        assertBars(darkIcons = true, darkStatusIcons = false)
        follows = true
        assertBars(darkIcons = true)
        follows = false
        assertBars(darkIcons = true, darkStatusIcons = false)
        header = false
        assertBars(darkIcons = true)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    @Config(sdk = [35], qualifiers = "notnight")
    fun `a sheet keeps the icons of the header behind it`() {
        var header by mutableStateOf(true)
        var mode by mutableStateOf(ThemeMode.LIGHT)
        compose.setContent {
            AunTheme(mode = mode) {
                SystemBarsFollowTheme {
                    if (header) FanousHeaderBar(insets = WindowInsets(top = 24.dp)) {}
                    val sheet = rememberModalBottomSheetState()
                    ModalBottomSheet(onDismissRequest = {}, sheetState = sheet) {
                        SheetStatusBarFollowsHeader(sheet)
                        Text("Sheet")
                    }
                }
            }
        }
        assertSheetBars(darkIcons = false)
        header = false
        assertSheetBars(darkIcons = true)
        mode = ThemeMode.DARK
        assertSheetBars(darkIcons = false)
    }

    @Test
    @Config(sdk = [35])
    fun `a sheet pulled up under the status bar takes its own icons`() {
        assertFalse(sheetIsUnderStatusBar(sheetTop = 900f, statusBar = 80))
        assertFalse(sheetIsUnderStatusBar(sheetTop = 60f, statusBar = 80))
        assertTrue(sheetIsUnderStatusBar(sheetTop = 0f, statusBar = 80))
    }

    private fun assertSheetBars(darkIcons: Boolean) {
        compose.waitForIdle()
        compose.runOnUiThread {
            val window = ShadowDialog.getLatestDialog().window!!
            assertEquals(darkIcons, WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars)
        }
    }

    private fun assertBars(darkIcons: Boolean, darkStatusIcons: Boolean = darkIcons) {
        compose.waitForIdle()
        compose.runOnUiThread {
            val window = compose.activity.window
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            assertEquals("status bar", darkStatusIcons, bars.isAppearanceLightStatusBars)
            assertEquals("navigation bar", darkIcons, bars.isAppearanceLightNavigationBars)
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "notnight")
    fun `on a light device`() = check()

    @Test
    @Config(sdk = [35], qualifiers = "night")
    fun `on a dark device`() = check()
}
