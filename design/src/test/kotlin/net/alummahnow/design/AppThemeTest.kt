package net.alummahnow.design

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.WindowCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import net.alummahnow.design.components.ThemeAndLanguageSheet
import net.alummahnow.design.theme.AppTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.ThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Light or Dark for a whole window: the device's mode the first time, the person's choice ever after. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-ldltr-night")
class AppThemeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val folder = TemporaryFolder()

    private var process = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var prefs = open()

    /** The app's one file, as a new process opens it. */
    private fun open() = DisplayPrefsStore(
        PreferenceDataStoreFactory.create(scope = process) { File(folder.root, "display.preferences_pb") }
    )

    private fun restart() {
        runBlocking { process.coroutineContext.job.cancelAndJoin() }
        process = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        prefs = open()
    }

    @After fun stop() = process.cancel()

    /** What each composition drew, first to last. */
    private val drawn = mutableListOf<Boolean>()

    private fun show(sheet: Boolean = false) = compose.setContent {
        AppTheme(prefs, siteTheme = null) {
            drawn += LocalFanous.current.dark
            if (sheet) ThemeAndLanguageSheet(prefs, onDismiss = {})
        }
    }

    @Test
    fun `the first start keeps the device's mode as the choice`() {
        runBlocking { prefs.adoptDeviceMode(dark = true) }
        assertEquals(ThemeMode.DARK, prefs.themeNow())
        // The phone went light since: the choice stays.
        runBlocking { prefs.adoptDeviceMode(dark = false) }
        assertEquals(ThemeMode.DARK, prefs.themeNow())
    }

    @Test
    fun `a window opened for the first time stores the mode it shows`() {
        show()
        compose.waitUntil(TIMEOUT_MS) { prefs.themeNow() == ThemeMode.DARK }
        assertEquals(setOf(true), drawn.toSet())
    }

    @Test
    fun `light on a dark phone is light from the first frame, and so are its bars`() {
        runBlocking { prefs.setTheme(ThemeMode.LIGHT) }
        show()
        compose.waitForIdle()
        assertEquals(setOf(false), drawn.toSet())
        compose.runOnUiThread {
            val window = compose.activity.window
            assertTrue(WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars)
        }
    }

    @Test
    fun `the sheet has Light and Dark only, and a choice shows at once and is written down`() {
        show(sheet = true)
        compose.onNodeWithText("Night (dark)").assertIsSelected()
        assertTrue(compose.onAllNodesWithText("System", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Parchment (light)").performClick()
        compose.waitUntil(TIMEOUT_MS) { !drawn.last() }
        compose.onNodeWithText("Parchment (light)").assertIsSelected()
        assertEquals(ThemeMode.LIGHT, prefs.themeNow())
        restart()
        assertEquals("after the process was killed", ThemeMode.LIGHT, prefs.themeNow())
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
