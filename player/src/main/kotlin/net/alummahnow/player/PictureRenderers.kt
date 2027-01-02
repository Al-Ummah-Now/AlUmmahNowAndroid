package net.alummahnow.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/** Media3's own renderers, with [PictureRenderer] for the picture. */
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
        out: ArrayList<Renderer>
    ) {
        out += PictureRenderer(
            MediaCodecVideoRenderer.Builder(context)
                .setCodecAdapterFactory(codecAdapterFactory)
                .setMediaCodecSelector(mediaCodecSelector)
                .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                .setEnableDecoderFallback(enableDecoderFallback)
                .setEventHandler(eventHandler)
                .setEventListener(eventListener)
                .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
        )
    }
}

/**
 * Starts the decoder only when there is a surface to draw on. Media3 starts it without one and moves it to the page's when
 * that comes, a moment later: the picture can then stay black while the sound plays, though the first frame is reported as
 * drawn. Loading does not wait for the surface, and a decoder that runs keeps running when its surface goes.
 */
@OptIn(UnstableApi::class)
internal class PictureRenderer(builder: Builder) : MediaCodecVideoRenderer(builder) {
    public override fun shouldInitCodec(codecInfo: MediaCodecInfo): Boolean =
        surface?.isValid == true && super.shouldInitCodec(codecInfo)
}
