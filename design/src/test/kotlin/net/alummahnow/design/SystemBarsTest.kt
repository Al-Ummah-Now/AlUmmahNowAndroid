package net.alummahnow.design

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.components.FanousHeaderBar
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.SystemBarsFollowTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The status and navigation bar icons go by the theme picked in the app, whatever the device is set to. */
@RunWith(AndroidJUnit4::class)
class SystemBarsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun check() {
        var mode by mutableStateOf<ThemeMode?>(ThemeMode.DARK)
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent { AunTheme(mode = mode) { SystemBarsFollowTheme() } }
        assertBars(darkIcons = false)
        mode = ThemeMode.LIGHT
        assertBars(darkIcons = true)
        mode = ThemeMode.DARK
        assertBars(darkIcons = false)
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
        follows = true
        assertBars(darkIcons = true)
        follows = false
        assertBars(darkIcons = true, darkStatusIcons = false)
        header = false
        assertBars(darkIcons = true)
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
