package net.alummahnow.viewer

import android.app.Application
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class, qualifiers = "sw701dp-w841dp-h701dp-land")
class FoldFullscreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun foldDuringFullscreen() = fold(startFullscreen = true)

    @Test fun foldDuringNormalPlayback() = fold(startFullscreen = false)

    private fun fold(startFullscreen: Boolean) {
        val activity = compose.activity
        lateinit var fullscreen: MutableState<Boolean>
        val pip = mutableStateOf(false)
        var size = 0 to 0
        compose.setContent {
            val config = LocalConfiguration.current
            size = config.screenWidthDp to config.screenHeightDp
            fullscreen = rememberFullscreen(pip.value, activity::setFullscreen)
        }
        compose.runOnIdle {
            assertEquals(841 to 701, size)
            fullscreen.value = startFullscreen
        }
        compose.runOnIdle {
            assertEquals(startFullscreen, fullscreen.value)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
            val cover = Configuration(activity.resources.configuration).apply {
                smallestScreenWidthDp = 411
                screenWidthDp = 411
                screenHeightDp = 891
                orientation = Configuration.ORIENTATION_PORTRAIT
            }
            // Robolectric maintains separate Resources for the application and activity.
            @Suppress("DEPRECATION")
            activity.resources.updateConfiguration(cover, activity.resources.displayMetrics)
            activity.window.decorView.dispatchConfigurationChanged(cover)
        }
        compose.runOnIdle {
            assertEquals(411 to 891, size)
            assertFalse(fullscreen.value)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
            fullscreen.value = true
        }
        compose.runOnIdle {
            assertTrue(fullscreen.value)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)
            if (startFullscreen) pip.value = true else activity.onBackPressedDispatcher.onBackPressed()
        }
        compose.runOnIdle {
            assertFalse(fullscreen.value)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
        }
    }
}
