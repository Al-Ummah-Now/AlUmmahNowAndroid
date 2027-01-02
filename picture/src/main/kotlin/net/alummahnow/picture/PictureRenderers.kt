package net.alummahnow.picture

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.SampleStream.FLAG_OMIT_SAMPLE_DATA
import androidx.media3.exoplayer.source.SampleStream.FLAG_PEEK
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/** Media3's own renderers, with [PictureRenderer] for the picture: for every ExoPlayer that shows one. */
@OptIn(UnstableApi::class)
class PictureRenderers(context: Context) : DefaultRenderersFactory(context) {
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
 *
 * Accepted: with no surface, a video without an audio track can run on past what has loaded when the network stalls, as the
 * renderer cannot see how far loading has got. With sound, the sound holds the clock.
 */
@OptIn(UnstableApi::class)
class PictureRenderer(builder: Builder) : MediaCodecVideoRenderer(builder) {
    private val end = DecoderInputBuffer.newNoDataInstance()

    public override fun shouldInitCodec(codecInfo: MediaCodecInfo): Boolean =
        surface?.isValid == true && super.shouldInitCodec(codecInfo)

    /**
     * Without a decoder Media3 passes over what is played but only looks at the end of the stream, never reads it. The player
     * waits for that before it ends the video or goes on to the next, so with nothing on the screen it would play silence.
     */
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        super.render(positionUs, elapsedRealtimeUs)
        if (codec != null || hasReadStreamToEnd()) return
        end.clear()
        val format = formatHolder
        // A look takes a new format along with it, so it must be passed on
        when {
            readSource(format, end, FLAG_PEEK or FLAG_OMIT_SAMPLE_DATA) == C.RESULT_FORMAT_READ -> onInputFormatChanged(format)
            end.isEndOfStream -> readSource(format, end, FLAG_OMIT_SAMPLE_DATA)
        }
    }
}
