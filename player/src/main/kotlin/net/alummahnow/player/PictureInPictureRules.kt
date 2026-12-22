package net.alummahnow.player

import android.graphics.Rect
import android.util.Rational
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import kotlin.math.roundToInt

/** What the small window needs from the player: whether there is a picture for it, its shape and where it is drawn. */
object PictureInPictureRules {
    /** Android's limit is 2.39:1 either way; a shape outside it makes the platform throw. */
    private const val WIDEST = 2.39f
    private const val RATIO_SCALE = 10_000

    /** A video picture is drawn on this device: not while casting, for audio only, or before the stream has a picture. */
    fun hasPicture(player: Player): Boolean {
        val tracks = player.currentTracks
        return player.playerError == null &&
            player.deviceInfo.playbackType != DeviceInfo.PLAYBACK_TYPE_REMOTE &&
            shapeOf(player.videoSize) != null &&
            (tracks.isEmpty || tracks.isTypeSelected(C.TRACK_TYPE_VIDEO))
    }

    /** The window's shape: the video's own (Shorts are upright), brought inside what Android allows. */
    fun aspectRatio(size: VideoSize): Rational? {
        val shape = shapeOf(size) ?: return null
        return when {
            shape > WIDEST -> Rational(239, 100)
            shape < 1 / WIDEST -> Rational(100, 239)
            size.pixelWidthHeightRatio == 1f -> Rational(size.width, size.height)
            else -> Rational((shape * RATIO_SCALE).roundToInt(), RATIO_SCALE)
        }
    }

    /** The picture's place inside [player]'s box, without the black bars: the window grows out of it. */
    fun pictureBounds(player: Rect, size: VideoSize): Rect? {
        val shape = shapeOf(size) ?: return null
        if (player.isEmpty) return null
        val width = minOf(player.width().toFloat(), player.height() * shape)
        val height = width / shape
        val left = player.exactCenterX() - width / 2
        val top = player.exactCenterY() - height / 2
        return Rect(left.roundToInt(), top.roundToInt(), (left + width).roundToInt(), (top + height).roundToInt())
    }

    private fun shapeOf(size: VideoSize): Float? =
        if (size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else null
}
