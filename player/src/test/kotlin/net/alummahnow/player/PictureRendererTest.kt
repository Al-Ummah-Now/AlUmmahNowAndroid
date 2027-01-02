package net.alummahnow.player

import android.graphics.SurfaceTexture
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.picture.PictureRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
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

    /** The next format arrives between Media3's own look at the stream and the one for its end: it must not get lost. */
    @Test
    fun aFormatThatComesWithTheLookForTheEndIsPassedOn() {
        val small = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setWidth(160).setHeight(90).build()
        val large = small.buildUpon().setWidth(320).setHeight(180).build()
        // What is read one after another: Media3 the first format and then nothing, the renderer the second format
        val answers = ArrayDeque(listOf(small, null, large))
        val stream = object : SampleStream {
            override fun isReady() = true
            override fun maybeThrowError() = Unit
            override fun skipData(positionUs: Long) = 0
            override fun readData(formatHolder: FormatHolder, buffer: DecoderInputBuffer, readFlags: Int): Int {
                formatHolder.format = answers.removeFirstOrNull() ?: return C.RESULT_NOTHING_READ
                return C.RESULT_FORMAT_READ
            }
        }
        val seen = mutableListOf<Format>()
        val listener = object : VideoRendererEventListener {
            override fun onVideoInputFormatChanged(format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                seen += format
            }
        }
        val renderer = PictureRenderer(
            MediaCodecVideoRenderer.Builder(context)
                .setMediaCodecSelector { _, _, _ -> listOf(decoder) }
                .setEventHandler(Handler(Looper.getMainLooper()))
                .setEventListener(listener)
        )
        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT)
        val id = MediaSource.MediaPeriodId(Any())
        renderer.enable(RendererConfiguration.DEFAULT, arrayOf(small), stream, 0, false, true, 0, 0, id)
        renderer.render(0, 0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(small, large), seen)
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
