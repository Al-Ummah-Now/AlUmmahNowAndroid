package net.alummahnow.player

import net.alummahnow.core.bridge.model.VideoSummary

/**
 * Resume rules, as the website's `lib/video/resume.ts` (#242). A resume point is only recorded after
 * [MIN_WATCHED_SECONDS] of real playback in this page, and only offered when it is meaningfully into the video and
 * not essentially finished. Shorts, live streams and finished videos always start from the beginning.
 */
object ResumeRules {
    const val MIN_WATCHED_SECONDS = 10.0
    const val MIN_POSITION_SECONDS = 10.0
    const val MAX_RATIO = 0.95
    const val END_MARGIN_SECONDS = 10.0

    /** The "Start from beginning" button stays until playback is this far past the resume point. */
    const val START_OVER_GRACE_SECONDS = 30.0

    /** A step larger than this between two position reads is a seek or a stall, not playback. */
    const val MAX_PLAYBACK_STEP_SECONDS = 1.5

    /** Progress is saved this often while playing, and on pause, seek and end. */
    const val SAVE_INTERVAL_MS = 10_000L

    /** The position to open the player at, in seconds, or null to start from the beginning. */
    fun resumePosition(
        positionSeconds: Double?,
        durationSeconds: Double?,
        completed: Boolean = false,
        isLive: Boolean = false,
        isShort: Boolean = false
    ): Double? {
        if (isLive || isShort || completed) return null
        if (positionSeconds == null || durationSeconds == null) return null
        if (!positionSeconds.isFinite() || !durationSeconds.isFinite() || durationSeconds <= 0) return null
        return when {
            positionSeconds < MIN_POSITION_SECONDS -> null
            positionSeconds / durationSeconds > MAX_RATIO -> null
            durationSeconds - positionSeconds < END_MARGIN_SECONDS -> null
            else -> positionSeconds
        }
    }

    /** Seconds of real playback between two position reads: 0 for seeks, rewinds and stalls. */
    fun playbackStep(previousSeconds: Double?, currentSeconds: Double, maxStep: Double = MAX_PLAYBACK_STEP_SECONDS): Double {
        if (previousSeconds == null) return 0.0
        val step = currentSeconds - previousSeconds
        return if (step > 0 && step <= maxStep) step else 0.0
    }

    fun hasWatchedEnough(watchedSeconds: Double): Boolean = watchedSeconds >= MIN_WATCHED_SECONDS

    /** Whether "Start from beginning" still applies at [currentSeconds] after opening at [resumeAtSeconds]. */
    fun startOverStillRelevant(resumeAtSeconds: Double, currentSeconds: Double): Boolean =
        currentSeconds >= 1 && currentSeconds < resumeAtSeconds + START_OVER_GRACE_SECONDS
}

/** The next video and the related list in display order, as the website's `lib/video/up-next.ts` picks them. */
data class UpNextChoice(val next: VideoSummary?, val ordered: List<VideoSummary>)

object UpNext {
    /**
     * A numbered series' next video wins; otherwise the first related video not yet watched in this session that has
     * the same format (a long video goes to a long video, a Short to a Short). The list shows that video first.
     */
    fun pick(currentId: String, currentIsShort: Boolean, related: List<VideoSummary>, watched: Collection<String>): UpNextChoice {
        val others = related.filter { it.id != currentId }
        val next = others.firstOrNull { it.seriesNext }
            ?: others.firstOrNull { it.id !in watched && it.isShortFormat == currentIsShort }
        return UpNextChoice(next, if (next == null) others else listOf(next) + others.filter { it !== next })
    }
}

/** Videos opened in this app session, newest last (the website keeps the same list per tab). */
object WatchedThisSession {
    private const val MAX = 200
    private val ids = ArrayDeque<String>()

    @Synchronized
    fun record(videoId: String) {
        ids.remove(videoId)
        ids.addLast(videoId)
        while (ids.size > MAX) ids.removeFirst()
    }

    @Synchronized
    fun ids(): List<String> = ids.toList()

    @Synchronized
    fun clear() = ids.clear()
}

/** The website's mobile touch rules (`lib/video/mobile-touch.ts`). */
object TouchRules {
    /** A long press steps through these speeds, wrapping around. */
    val LONG_PRESS_SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

    /** One full swipe of this many dp changes the volume from 0 to 1. */
    const val SWIPE_DP_PER_VOLUME = 200f

    fun nextLongPressSpeed(current: Float): Float {
        val index = LONG_PRESS_SPEEDS.indexOf(current)
        return LONG_PRESS_SPEEDS[(index + 1) % LONG_PRESS_SPEEDS.size]
    }

    /** The volume after a vertical swipe of [upDp] (positive = up) that started at [startVolume]. */
    fun volumeAfterSwipe(startVolume: Float, upDp: Float): Float = (startVolume + upDp / SWIPE_DP_PER_VOLUME).coerceIn(0f, 1f)
}

/** The website's `captionDownloadHref`: an API subtitles URL's `/download` form, or null for any other URL. */
fun captionDownloadUrl(trackUrl: String): String? {
    val match = CAPTION_URL.matchEntire(trackUrl) ?: return null
    val base = match.groupValues[1]
    val track = match.groupValues[2].removePrefix("?").split('&')
        .firstOrNull { it.startsWith("track=") }
        ?.removePrefix("track=")
    return if (track.isNullOrEmpty()) "$base/download" else "$base/download?track=$track"
}

private val CAPTION_URL = Regex("""^(https://[^?#]*/api/(?:v1/)?videos/[^/?#]+/subtitles/[^/?#]+)(\?[^#]*)?(?:#.*)?$""")
