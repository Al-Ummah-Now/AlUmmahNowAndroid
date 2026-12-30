package net.alummahnow.feature.studio

import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.TagServer
import net.alummahnow.design.theme.AunTheme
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

/** The bulk edit sheet on a phone, with the channel's tag suggestions and the keyboard: its Apply is always in reach. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class BulkEditSheetTest {
    @get:Rule val compose = createComposeRule()

    private val applied = mutableListOf<BulkChanges>()
    private var dismissals = 0

    private fun open(qualifiers: String) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        compose.setContent {
            AunTheme { WithTagHelp(TagServer(), "c1") { BulkEditSheet(1, { applied += it }, { dismissals++ }) } }
        }
        compose.waitForIdle()
    }

    private fun showKeyboard() {
        compose.runOnUiThread {
            val keyboard = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, KEYBOARD_PX))
                .setVisible(WindowInsets.Type.ime(), true)
                .build()
            ShadowDialog.getLatestDialog()!!.window!!.decorView.dispatchApplyWindowInsets(keyboard)
        }
        compose.waitForIdle()
    }

    private fun addsATag(qualifiers: String) {
        open(qualifiers)
        compose.onNodeWithTag("bulk-apply").assertIsDisplayed()
        compose.onNodeWithTag("bulk-add-tags").performTextInput("fiqh")
        showKeyboard()
        val apply = compose.onNodeWithTag("bulk-apply").assertIsDisplayed().fetchSemanticsNode()
        val screen = ShadowDialog.getLatestDialog()!!.window!!.decorView.height
        assertTrue("Apply is behind the keyboard", apply.positionInRoot.y + apply.size.height <= screen - KEYBOARD_PX)
        compose.onNodeWithTag("bulk-apply").performClick()
        compose.waitForIdle()
        assertEquals(listOf(BulkChanges(addTags = listOf("fiqh"))), applied)
        assertEquals(0, dismissals)
    }

    @Test fun `apply is in reach under suggestions and above the keyboard`() = addsATag("en-ldltr-w411dp-h914dp-port-420dpi")

    @Test fun `apply is in reach under suggestions and above the keyboard in Arabic`() = addsATag("ar-ldrtl-w411dp-h914dp-port-420dpi")

    private companion object {
        const val KEYBOARD_PX = 900
    }
}
