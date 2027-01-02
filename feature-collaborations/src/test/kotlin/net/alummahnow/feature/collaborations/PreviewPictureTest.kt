package net.alummahnow.feature.collaborations

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.studio.CollaborationPreview
import net.alummahnow.picture.PictureRenderer
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Its decoder waits for the surface: started before it, the picture can stay black. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class PreviewPictureTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun player(view: View): ExoPlayer? = (view as? PlayerView)?.player as? ExoPlayer
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { player(group.getChildAt(it)) } }

    @Test
    fun itPlaysWithThePictureRenderer() {
        compose.setContent { PreviewPlayer(CollaborationPreview(playUrl = "file:///none.m3u8"), emptyMap()) }
        val player = checkNotNull(compose.runOnIdle { player(compose.activity.window.decorView) })
        assertTrue((0 until player.rendererCount).any { player.getRenderer(it) is PictureRenderer })
    }
}
