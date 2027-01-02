package net.alummahnow.player

import android.graphics.SurfaceTexture
import android.os.Bundle
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** A decoder started before there is a surface can leave the picture black. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = PlayerTestApp::class)
class PictureRendererTest {
    private val context = ApplicationProvider.getApplicationContext<PlayerTestApp>()
    private val decoder =
        MediaCodecInfo.newInstance("decoder", MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H264, null, true, false, true, false, false)

    @Test
    fun theDecoderWaitsForTheSurface() {
        val renderer = PictureRenderer(MediaCodecVideoRenderer.Builder(context))
        assertFalse("without a surface", renderer.shouldInitCodec(decoder))

        val surface = Surface(SurfaceTexture(0))
        renderer.handleMessage(Renderer.MSG_SET_VIDEO_OUTPUT, surface)
        assertTrue("with one", renderer.shouldInitCodec(decoder))

        surface.release()
        assertFalse("with one that is gone", renderer.shouldInitCodec(decoder))
        renderer.handleMessage(Renderer.MSG_SET_VIDEO_OUTPUT, null)
        assertFalse("when it was taken away", renderer.shouldInitCodec(decoder))
    }

    @Test
    fun theServicePlaysWithIt() {
        val service = Robolectric.buildService(AunPlaybackService::class.java).create()
        val anyone = MediaSession.ControllerInfo.createTestOnlyControllerInfo(context.packageName, 1, 1, 1, 1, true, Bundle.EMPTY, true)
        val player = checkNotNull(service.get().onGetSession(anyone)).player as ExoPlayer
        val picture = (0 until player.rendererCount).map(player::getRenderer).filter { it.trackType == C.TRACK_TYPE_VIDEO }
        assertEquals(listOf(PictureRenderer::class.java), picture.map { it.javaClass })
        service.destroy()
    }
}
