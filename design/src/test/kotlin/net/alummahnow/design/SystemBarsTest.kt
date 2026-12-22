package net.alummahnow.design

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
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

    private fun assertBars(darkIcons: Boolean) {
        compose.waitForIdle()
        compose.runOnUiThread {
            val window = compose.activity.window
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            assertEquals("status bar", darkIcons, bars.isAppearanceLightStatusBars)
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
