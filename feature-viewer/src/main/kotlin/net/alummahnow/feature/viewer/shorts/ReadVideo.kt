package net.alummahnow.feature.viewer.shorts

import android.os.SystemClock
import net.alummahnow.core.bridge.model.VideoDetail

/** A video as it was read, and when: the server signs its addresses for six to seven hours, and then they stop working. */
class ReadVideo(val video: VideoDetail) {
    private val atMs = SystemClock.elapsedRealtime()

    /** The video while its addresses surely work and go on working for a while; null once it is to be asked for again. */
    fun whileGood(): VideoDetail? = video.takeIf { SystemClock.elapsedRealtime() - atMs < GOOD_MS }

    private companion object {
        const val GOOD_MS = 5 * 60 * 60 * 1000L
    }
}
