package net.alummahnow.viewer

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import net.alummahnow.design.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The status bar's icons keep to the app's theme after the small window, whatever the device is set to. */
@RunWith(AndroidJUnit4::class)
class StatusBarAfterPictureInPictureTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun nightKeepsLightIcons() = goAndComeBack(ThemeMode.DARK)

    @Test
    fun parchmentKeepsDarkIcons() = goAndComeBack(ThemeMode.LIGHT)

    private fun goAndComeBack(mode: ThemeMode) {
        val activity = compose.activity
        assumeTrue(activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
        runBlocking { (activity.application as AunViewerApp).container.displayPrefs.setTheme(mode) }
        val darkIcons = mode == ThemeMode.LIGHT
        compose.waitUntil(WAIT_MS) { darkIcons() == darkIcons }

        val full = activity.resources.configuration.screenWidthDp
        compose.runOnUiThread { activity.enterPictureInPictureMode(PictureInPictureParams.Builder().build()) }
        // The mode is set at once; the window is small, and can be opened again, only when its new size has arrived.
        compose.waitUntil(WAIT_MS) { compose.runOnUiThread { activity.resources.configuration.screenWidthDp < full } }
        var tried = 0L
        compose.waitUntil(WAIT_MS) {
            val back = compose.runOnUiThread {
                !activity.isInPictureInPictureMode &&
                    activity.resources.configuration.screenWidthDp == full &&
                    activity.lifecycle.currentState == Lifecycle.State.RESUMED
            }
            // Asked again while the small window is still moving to its corner: the device drops a start until then.
            if (!back && SystemClock.uptimeMillis() - tried > AGAIN_MS) {
                openAsTheHomeScreenDoes()
                tried = SystemClock.uptimeMillis()
            }
            back
        }
        val search = activity.getString(net.alummahnow.feature.home.R.string.home_search)
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithContentDescription(search).fetchSemanticsNodes().isNotEmpty() }
        val onHome = darkIcons()
        picture("home", mode)
        compose.onAllNodesWithContentDescription(search)[0].performClick()
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        val onSearch = darkIcons()
        picture("search", mode)
        assertEquals("dark icons on Home, then on Search", listOf(darkIcons, darkIcons), listOf(onHome, onSearch))
    }

    /** From outside the app: a start by the app itself reaches the small window and leaves it small. */
    private fun openAsTheHomeScreenDoes() {
        val component = compose.activity.componentName.flattenToString()
        val command = "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $component"
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes() }
    }

    private fun darkIcons(): Boolean = compose.runOnUiThread {
        val window = compose.activity.window
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars
    }

    /** The whole screen, status bar included, for the run's report. */
    private fun picture(screen: String, mode: ThemeMode) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        instrumentation.uiAutomation.waitForIdle(QUIET_MS, WAIT_MS)
        val shot = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(folder, "status-bar-after-pip-$screen-${mode.name.lowercase()}.png").outputStream().use {
            shot.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val QUIET_MS = 2_000L
        const val AGAIN_MS = 3_000L
    }
}
