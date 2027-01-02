package net.alummahnow.viewer.instant

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.picture.PictureRenderer
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Its decoder waits for the surface: started before it, the picture can stay black. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class InstantPictureTest {
    @Test
    fun itPlaysWithThePictureRenderer() {
        val player: ExoPlayer = instantPlayer(ApplicationProvider.getApplicationContext())
        assertTrue((0 until player.rendererCount).any { player.getRenderer(it) is PictureRenderer })
        player.release()
    }
}
