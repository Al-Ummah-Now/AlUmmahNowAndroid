package net.alummahnow.feature.studio.live

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.roundToLong

/**
 * The picture and sound every live stream from this device has (`docs/live-broadcast/APP-GO-LIVE.md`).
 * The size is chosen when the stream starts and does not change while it is on air.
 */
data class LiveFormat(
    /** True for 720x1280, a device held upright. */
    val isUpright: Boolean
) {
    val width: Int get() = if (isUpright) 720 else 1280
    val height: Int get() = if (isUpright) 1280 else 720

    /** `master.m3u8`: H.264 Main at level 3.1 and AAC-LC. */
    val mainPlaylist: String
        get() {
            // The encoder keeps under 1.2 times its average; the rest is sound and packaging.
            val peak = MAX_BITRATE * 6 / 5 + AUDIO_BITRATE + 150_000
            val average = MAX_BITRATE + AUDIO_BITRATE
            return buildString {
                appendLine("#EXTM3U")
                appendLine("#EXT-X-VERSION:7")
                appendLine("#EXT-X-INDEPENDENT-SEGMENTS")
                append("#EXT-X-STREAM-INF:BANDWIDTH=").append(peak)
                append(",AVERAGE-BANDWIDTH=").append(average)
                append(",CODECS=\"avc1.4D401F,mp4a.40.2\"")
                append(",RESOLUTION=").append(width).append('x').append(height)
                appendLine(",FRAME-RATE=$FRAMES_PER_SECOND.000")
                appendLine("$RENDITION/${LiveFiles.PLAYLIST}")
            }
        }

    companion object {
        /** The folder of the one rendition this device sends; the server makes no others. */
        const val RENDITION = "720"
        const val FRAMES_PER_SECOND = 30
        const val SEGMENT_SECONDS = 2.0
        const val AUDIO_SAMPLE_RATE = 48_000
        const val AUDIO_CHANNELS = 2
        const val AUDIO_BITRATE = 128_000
        val MAX_BITRATE: Int = LiveBitrate.STEPS.first()
    }
}

/** `720/index.m3u8`: the last six segments the server has stored. */
class LivePlaylist(
    /** True when this device sent to the same session before, so the first segment does not follow what players have. */
    continues: Boolean = false
) {
    data class Entry(
        val number: Long,
        val durationSeconds: Double,
        val epochMs: Long,
        /** The file name of the encoder start this segment belongs to. */
        val initName: String,
        val isDiscontinuous: Boolean = false
    )

    private val mutableEntries = ArrayDeque<Entry>()
    val entries: List<Entry> get() = mutableEntries.toList()

    /**
     * Counts listed segments, not file numbers: a dropped segment leaves a hole in the file numbers, and players need
     * this to go up by exactly one for each segment that leaves the list.
     */
    var mediaSequence: Long = 0
        private set

    var discontinuitySequence: Int = 0
        private set

    private var last: Long? = if (continues) -1L else null

    /**
     * Lists a stored segment. A hole in the numbers (dropped segments, a new encoder start) is a discontinuity; the
     * server marks the recording by the same rule.
     */
    fun add(number: Long, durationSeconds: Double, epochMs: Long, initName: String) {
        val discontinuous = last?.let { number != it + 1L } ?: false
        if (mutableEntries.isEmpty()) mediaSequence = number
        last = number
        mutableEntries.addLast(Entry(number, durationSeconds, epochMs, initName, discontinuous))
        while (mutableEntries.size > WINDOW) {
            if (mutableEntries.removeFirst().isDiscontinuous) discontinuitySequence += 1
            mediaSequence += 1L
        }
    }

    val text: String
        get() = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:7")
            appendLine("#EXT-X-TARGETDURATION:${LiveFormat.SEGMENT_SECONDS.toInt()}")
            appendLine("#EXT-X-MEDIA-SEQUENCE:$mediaSequence")
            appendLine("#EXT-X-DISCONTINUITY-SEQUENCE:$discontinuitySequence")
            appendLine("#EXT-X-INDEPENDENT-SEGMENTS")
            var currentInit: String? = null
            for (entry in mutableEntries) {
                if (entry.isDiscontinuous) appendLine("#EXT-X-DISCONTINUITY")
                if (entry.initName != currentInit) {
                    appendLine("#EXT-X-MAP:URI=\"${entry.initName}\"")
                    currentInit = entry.initName
                }
                appendLine("#EXT-X-PROGRAM-DATE-TIME:${timestamp(entry.epochMs)}")
                appendLine("#EXTINF:${seconds(entry.durationSeconds)},")
                appendLine(LiveFiles.segment(entry.number))
            }
        }

    companion object {
        const val WINDOW = 6

        internal fun timestamp(epochMs: Long): String {
            val dt = Instant.ofEpochMilli(epochMs).atOffset(ZoneOffset.UTC)
            val year = dt.year.toString().padStart(4, '0')
            val month = dt.monthValue.toString().padStart(2, '0')
            val day = dt.dayOfMonth.toString().padStart(2, '0')
            val hour = dt.hour.toString().padStart(2, '0')
            val minute = dt.minute.toString().padStart(2, '0')
            val second = dt.second.toString().padStart(2, '0')
            val millis = (dt.nano / 1_000_000).toString().padStart(3, '0')
            return "$year-$month-${day}T$hour:$minute:$second.${millis}Z"
        }

        /** Three decimals with a point, whatever the device's language. Never zero: the server lists no such segment. */
        internal fun seconds(value: Double): String {
            val millis = maxOf(1L, (value * 1000.0).roundToLong())
            val whole = millis / 1000L
            val fraction = (millis % 1000L).toString().padStart(3, '0')
            return "$whole.$fraction"
        }
    }
}

/** File names the server accepts (`apps/api-videos/src/lib/live/edge.ts`). */
object LiveFiles {
    const val MAIN = "master.m3u8"
    const val PLAYLIST = "index.m3u8"

    /** `init_<n>.mp4` has at most three digits. */
    const val MAX_INIT_NUMBER = 999

    fun segment(number: Long): String = "seg_$number.m4s"

    fun initialization(number: Int): String = if (number == 0) "init.mp4" else "init_$number.mp4"
}
