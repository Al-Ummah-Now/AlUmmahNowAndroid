package net.alummahnow.feature.editor

import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The preview has no controls outside the app: it is silent there. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class EditorPreviewLeavesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** Media3 keeps the player on the view it draws to. */
    private fun player(view: View): Player? = (view as? SurfaceView)?.tag as? Player
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { player(group.getChildAt(it)) } }

    @Test
    fun thePreviewPausesWhenTheAppIsLeft() {
        val editor = EditorViewModel(probe = { 10_000L })
        compose.setContent { AunTheme { EditorRoute(editor, onSendToUpload = null) } }
        compose.runOnUiThread { editor.import(listOf("content://clips/a")) }
        compose.waitForIdle()
        val player = checkNotNull(compose.runOnIdle { player(compose.activity.window.decorView) })
        compose.runOnUiThread { player.play() }
        assertTrue(player.playWhenReady)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertFalse(player.playWhenReady)
    }
}
