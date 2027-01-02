package net.alummahnow.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

object BlackTest {
    @Volatile var waits = false
    @Volatile var delayMs = 0L
    @Volatile var isCovered = false
    @Volatile var codecStarts = 0
    @Volatile var earlyStarts = 0
}

@OptIn(UnstableApi::class)
internal class PictureRenderers(context: Context) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<androidx.media3.exoplayer.Renderer>
    ) {
        out.add(object : MediaCodecVideoRenderer(
        Builder(context)
            .setCodecAdapterFactory(codecAdapterFactory)
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEnableDecoderFallback(enableDecoderFallback)
            .setEventHandler(eventHandler)
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
    ) {
        override fun shouldInitCodec(codecInfo: MediaCodecInfo): Boolean {
            val has = surface?.isValid == true
            if (BlackTest.waits && !has) return false
            return super.shouldInitCodec(codecInfo).also {
                if (it) BlackTest.codecStarts++
                if (it && !has) BlackTest.earlyStarts++
            }
        }
    })
    }
}

@OptIn(UnstableApi::class)
class LateSurface(private val inner: Player) : ForwardingPlayer(inner) {
    override fun setVideoSurfaceView(surfaceView: android.view.SurfaceView?) {
        if (BlackTest.delayMs == 0L) return inner.setVideoSurfaceView(surfaceView)
        Handler(android.os.Looper.getMainLooper()).postDelayed({ inner.setVideoSurfaceView(surfaceView) }, BlackTest.delayMs)
    }
}
