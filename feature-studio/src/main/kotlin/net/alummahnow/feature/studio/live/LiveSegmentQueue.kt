package net.alummahnow.feature.studio.live

import android.content.Context

/** One segment from the encoder, waiting to be sent. */
data class LiveSegment(
    val number: Long,
    /** The encoder start it belongs to; its initialization file goes first. */
    val run: Int,
    val data: ByteArray,
    val durationSeconds: Double,
    val epochMs: Long,
    /** What the encoder aimed for, in bits per second. */
    val bitrate: Int
) {
    override fun equals(other: Any?): Boolean = other is LiveSegment &&
        number == other.number &&
        run == other.run &&
        data.contentEquals(other.data) &&
        durationSeconds == other.durationSeconds &&
        epochMs == other.epochMs &&
        bitrate == other.bitrate

    override fun hashCode(): Int {
        var result = number.hashCode()
        result = 31 * result + run
        result = 31 * result + data.contentHashCode()
        result = 31 * result + durationSeconds.hashCode()
        result = 31 * result + epochMs.hashCode()
        result = 31 * result + bitrate
        return result
    }
}

/** Unsent segments, at most 30 s of video in memory. When it is full the oldest go. */
class LiveSegmentQueue {
    private val items = mutableListOf<LiveSegment>()

    val segments: List<LiveSegment> get() = items.toList()
    var dropped: Int = 0
        private set

    /** The first segment is on its way: it stays, and the next oldest goes instead. */
    var isSending: Boolean = false

    val first: LiveSegment? get() = items.firstOrNull()
    val seconds: Double get() = items.sumOf { it.durationSeconds }

    fun append(segment: LiveSegment) {
        items.add(segment)
        val oldest = if (isSending) 1 else 0
        // A hundredth of slack: fifteen segments that are each a hair over 2 s still fit.
        while (seconds > LIMIT_SECONDS + SLACK_SECONDS && items.size > oldest + 1) {
            items.removeAt(oldest)
            dropped += 1
        }
    }

    fun removeFirst() {
        isSending = false
        if (items.isNotEmpty()) items.removeAt(0)
    }

    companion object {
        const val LIMIT_SECONDS = 30.0
        private const val SLACK_SECONDS = 0.01
    }
}

/** The last numbers used in a session, kept so that an app that was closed on air never overwrites a file. */
data class LiveNumbers(
    val segment: Long,
    val initialization: Int
)

interface LiveNumberStore {
    fun numbers(sessionId: String): LiveNumbers?
    fun save(numbers: LiveNumbers, sessionId: String)
}

/** Keeps the latest session only: a device sends one stream at a time. */
class SharedPrefsLiveNumbers(context: Context) : LiveNumberStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun numbers(sessionId: String): LiveNumbers? {
        if (sessionId.isEmpty() || prefs.getString(KEY_SESSION, null) != sessionId) return null
        val segment = prefs.getLong(KEY_SEGMENT, -1L)
        val init = prefs.getInt(KEY_INIT, -1)
        return if (segment >= 0L && init >= 0) LiveNumbers(segment, init) else null
    }

    override fun save(numbers: LiveNumbers, sessionId: String) {
        if (sessionId.isEmpty()) return
        prefs.edit()
            .putString(KEY_SESSION, sessionId)
            .putLong(KEY_SEGMENT, numbers.segment)
            .putInt(KEY_INIT, numbers.initialization)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "aun_studio_live_numbers"
        const val KEY_SESSION = "session"
        const val KEY_SEGMENT = "segment"
        const val KEY_INIT = "init"
    }
}

/**
 * Segment numbers: the first is the Unix time in seconds, or two after the last this session used. An encoder start
 * skips one, because the server puts a discontinuity in the recording where numbers have a hole.
 */
class LiveSegmentNumbers {
    private var last: Long? = null
    private var lastRun: Int? = null

    fun next(run: Int, nowEpochMs: Long, storedSegment: Long?): Long {
        val currentLast = last
        val number = if (currentLast != null) {
            currentLast + if (run == lastRun) 1L else 2L
        } else {
            maxOf(nowEpochMs / 1000L, (storedSegment ?: 0L) + 2L)
        }
        last = number
        lastRun = run
        return number
    }
}
