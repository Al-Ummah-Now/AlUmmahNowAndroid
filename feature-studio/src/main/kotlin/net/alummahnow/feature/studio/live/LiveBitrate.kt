package net.alummahnow.feature.studio.live

/**
 * Picks the video bitrate from how long segments take to send. One step down for a segment that takes longer than it
 * lasts; one step up only after half a minute of segments that went out in under half their length.
 */
class LiveBitrate {
    private var step = 0
    private var calm = 0

    val current: Int get() = STEPS[step]
    val isReduced: Boolean get() = step > 0

    /** [tookSeconds]: seconds the segment's own request needed. [waitingSeconds]: seconds of video still unsent after it. */
    fun sent(segment: LiveSegment, tookSeconds: Double, waitingSeconds: Double) {
        if (tookSeconds > segment.durationSeconds) {
            calm = 0
            // Segments encoded before the last step down say nothing about the bitrate in use now.
            if (segment.bitrate <= current) {
                step = minOf(step + 1, STEPS.lastIndex)
            }
        } else if (tookSeconds < segment.durationSeconds / 2.0 && waitingSeconds < LiveFormat.SEGMENT_SECONDS * 2.0) {
            calm += 1
            if (calm >= CALM_SEGMENTS && step > 0) {
                step -= 1
                calm = 0
            }
        } else {
            calm = 0
        }
    }

    companion object {
        val STEPS: List<Int> = listOf(2_500_000, 1_800_000, 1_300_000, 900_000, 600_000)
        const val CALM_SEGMENTS = 15
    }
}
