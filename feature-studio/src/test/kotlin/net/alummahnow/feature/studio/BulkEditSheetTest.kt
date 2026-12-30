package net.alummahnow.feature.studio

import android.graphics.Insets
import android.provider.Settings
import android.view.WindowInsets
import androidx.activity.ComponentDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.TagServer
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.content.BulkEditSheet
import net.alummahnow.feature.tags.WithTagHelp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The bulk edit sheet with the channel's tag suggestions and the keyboard: its Apply is always in reach, and what is
 * typed is not lost by a tap that misses it.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class BulkEditSheetTest {
    @get:Rule val compose = createComposeRule()

    private val applied = mutableListOf<BulkChanges>()
    private var dismissals = 0

    /** Every tag has the letter typed in the tests, so all of them are offered. */
    private val manySuggestions = List(12) { """{"tag":"Friday fiqh lesson number $it","language":"en","source":"channel"}""" }

    private fun open(device: String, isArabic: Boolean = false, fontScale: Float = 1f, tags: TagServer = TagServer()) {
        RuntimeEnvironment.setQualifiers("${if (isArabic) "ar-ldrtl" else "en-ldltr"}-$device")
        RuntimeEnvironment.setFontScale(fontScale)
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    WithTagHelp(tags, "c1") { BulkEditSheet(1, { applied += it }, { dismissals++ }) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun showKeyboard(height: Int) {
        compose.runOnUiThread {
            val keyboard = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, height))
                .setVisible(WindowInsets.Type.ime(), true)
                .build()
            ShadowDialog.getLatestDialog()!!.window!!.decorView.dispatchApplyWindowInsets(keyboard)
        }
        compose.waitForIdle()
    }

    /** Types a tag, lets the suggestions and the keyboard come, and applies: always with the button on screen. */
    private fun addsATag(
        device: Device,
        isArabic: Boolean = false,
        fontScale: Float = 1f,
        tags: TagServer = TagServer(),
        shot: String? = null
    ) {
        open(device.qualifiers, isArabic, fontScale, tags)
        compose.onNodeWithTag("bulk-apply").assertIsDisplayed()
        compose.onNodeWithTag("bulk-add-tags").performTextInput("fiqh")
        showKeyboard(device.keyboard)
        shot?.let { captureScreenRoboImage("src/test/screenshots/bulk_sheet_${it}_${if (isArabic) "ar" else "en"}_dark.png") }
        val apply = compose.onNodeWithTag("bulk-apply").assertIsDisplayed().fetchSemanticsNode()
        val screen = ShadowDialog.getLatestDialog()!!.window!!.decorView.height
        assertTrue("Apply is behind the keyboard", apply.positionInRoot.y + apply.size.height <= screen - device.keyboard)
        assertEquals("Apply is cut", apply.size.height.toFloat(), apply.boundsInRoot.height, 1f)
        val box = compose.onNodeWithTag("bulk-add-tags").fetchSemanticsNode()
        assertEquals("What is typed is not on screen", box.size.height.toFloat(), box.boundsInRoot.height, 1f)
        compose.onNodeWithTag("bulk-apply").performClick()
        compose.waitForIdle()
        assertEquals(listOf(BulkChanges(addTags = listOf("fiqh"))), applied)
        assertEquals(0, dismissals)
    }

    @Test fun `apply is in reach under suggestions and above the keyboard`() = addsATag(Device.PHONE, shot = "keyboard")

    @Test fun `apply is in reach in Arabic`() = addsATag(Device.PHONE, isArabic = true, shot = "keyboard")

    @Test fun `apply is in reach under many suggestions`() = addsATag(Device.PHONE, tags = TagServer(manySuggestions))

    @Test fun `apply is in reach on a small phone`() = addsATag(Device.SMALL, tags = TagServer(manySuggestions))

    @Test fun `apply is in reach at 200 percent text`() = addsATag(Device.PHONE, fontScale = 2f, shot = "large_text")

    @Test fun `apply is in reach at 200 percent text in Arabic`() =
        addsATag(Device.PHONE, isArabic = true, fontScale = 2f, shot = "large_text")

    @Test fun `apply is in reach on a small phone at 200 percent text`() =
        addsATag(Device.SMALL, fontScale = 2f, tags = TagServer(manySuggestions))

    @Test fun `apply is in reach on a small phone at 200 percent text in Arabic`() =
        addsATag(Device.SMALL, isArabic = true, fontScale = 2f, tags = TagServer(manySuggestions))

    /** Beside the sheet: the top of its window, above it. */
    private fun tapBeside() = compose.onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(centerX, 40f)) }

    private fun closes(isArabic: Boolean = false, shot: String? = null, tryToClose: () -> Unit) {
        open(Device.PHONE.qualifiers, isArabic)
        compose.onNodeWithTag("bulk-add-tags").performTextInput("fiqh")
        tryToClose()
        compose.waitForIdle()
        compose.onNodeWithTag("confirm-dialog").assertIsDisplayed()
        shot?.let { captureScreenRoboImage("src/test/screenshots/bulk_sheet_${it}_${if (isArabic) "ar" else "en"}_dark.png") }
        assertEquals("It closed without asking", 0, dismissals)
        compose.onNodeWithTag("confirm-cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("confirm-dialog").assertDoesNotExist()
        compose.onNodeWithTag("bulk-add-tags").assertTextContains("fiqh")
        compose.waitUntil(TIMEOUT_MS) { compose.onNodeWithTag("bulk-apply").isDisplayed() }
        tryToClose()
        compose.waitForIdle()
        compose.onNodeWithTag("confirm-ok").performClick()
        compose.waitForIdle()
        assertEquals(1, dismissals)
        assertTrue(applied.isEmpty())
    }

    @Test fun `a tap that misses keeps what was typed and asks`() = closes(shot = "discard") { tapBeside() }

    @Test fun `a tap that misses asks in Arabic`() = closes(isArabic = true, shot = "discard") { tapBeside() }

    @Test fun `a swipe down keeps what was typed and asks`() = closes {
        compose.onNodeWithTag("bulk-sheet").performTouchInput { swipeDown(startY = top + 20f, endY = bottom) }
    }

    /** Back comes right after the typing, before the sheet knows of it: it hides, and is there again with the question. */
    @Test
    fun `Back keeps what was typed and asks`() {
        // The sheet's window: after the first question the latest one is the question's, which is closed
        var sheet: ComponentDialog? = null
        closes {
            val window = sheet ?: (ShadowDialog.getLatestDialog() as ComponentDialog).also { sheet = it }
            compose.runOnUiThread { window.onBackPressedDispatcher.onBackPressed() }
        }
    }

    @Test
    fun `an untouched sheet closes at once`() {
        open(Device.PHONE.qualifiers)
        tapBeside()
        compose.waitForIdle()
        compose.onNodeWithTag("confirm-dialog").assertDoesNotExist()
        assertEquals(1, dismissals)
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }

    /** A phone and its keyboard in pixels. */
    private enum class Device(val qualifiers: String, val keyboard: Int) {
        PHONE("w411dp-h914dp-port-420dpi", 900),
        SMALL("w320dp-h568dp-port-xhdpi", 500)
    }
}
