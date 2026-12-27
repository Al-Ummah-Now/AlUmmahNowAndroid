package net.alummahnow.feature.live

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.live.LiveStreamPage

/**
 * What is live on one channel's page: on air now, coming, and past streams that can be watched. It is read apart from
 * the page's videos and posts, so neither waits for the other or fails with it.
 */
@Stable
class ChannelLiveState(private val channelId: String, private val live: LiveRepository, private val now: () -> Instant = Instant::now) {
    var onAir by mutableStateOf(emptyList<LiveStream>())
        private set

    /** The soonest first. */
    var upcoming by mutableStateOf(emptyList<LiveStream>())
        private set
    private var newest by mutableStateOf(emptyList<LiveStream>())

    /** What "More results" added under the first page. */
    private var older by mutableStateOf(emptyList<LiveStream>())
    private var pastNext by mutableStateOf<String?>(null)
    private var read by mutableStateOf(emptySet<LiveStatus>())
    var isLoadingMore by mutableStateOf(false)
        private set

    /** The last read left something out: the next one reads everything again. */
    private var isIncomplete = false
    private var waitMs = 0L

    /** Over, with a recording; the newest first. */
    val past: List<LiveStream> get() = (newest + older).distinctBy { it.id }
    val isEmpty: Boolean get() = onAir.isEmpty() && upcoming.isEmpty() && past.isEmpty()
    val hasMorePast: Boolean get() = pastNext != null
    val hasReadOnAir: Boolean get() = LiveStatus.LIVE in read

    /** Something could not be read and there is nothing earlier to show in its place. */
    var hasFailed by mutableStateOf(false)
        private set

    /** Reads now and then once a minute, until it is cancelled: run it only while the page is on screen. */
    suspend fun follow() {
        load()
        while (true) {
            delay(maxOf(INTERVAL_MS, waitMs))
            refresh()
        }
    }

    suspend fun load() = coroutineScope {
        val current = async { answer { live.channelStreams(channelId, LiveStatus.LIVE) } }
        val scheduled = async { answer { live.channelStreams(channelId, LiveStatus.SCHEDULED) } }
        val ended = async { answer { recordings(null) } }
        val answers = Triple(current.await(), scheduled.await(), ended.await())
        waitMs = 0
        isIncomplete = false
        take(answers.first, LiveStatus.LIVE)?.let { page -> onAir = page.streams.filter { it.status == LiveStatus.LIVE } }
        take(answers.second, LiveStatus.SCHEDULED)?.let { upcoming = coming(it.streams) }
        take(answers.third, LiveStatus.ENDED)?.let {
            newest = it.streams
            if (older.isEmpty()) pastNext = it.next
        }
        hasFailed = !read.containsAll(READS)
    }

    /** What is on air, and everything again when that changed: a stream that ended has become a recording. */
    internal suspend fun refresh() {
        if (isIncomplete) return load()
        waitMs = 0
        val page = take(answer { live.channelStreams(channelId, LiveStatus.LIVE) }, LiveStatus.LIVE) ?: return
        val current = page.streams.filter { it.status == LiveStatus.LIVE }
        val changed = current.map { it.id }.toSet() != onAir.map { it.id }.toSet()
        onAir = current
        if (changed) load()
    }

    suspend fun loadMorePast() {
        val cursor = pastNext?.takeUnless { isLoadingMore } ?: return
        isLoadingMore = true
        try {
            answer { recordings(cursor) }.getOrNull()?.let {
                older = (older + it.streams).distinctBy { stream -> stream.id }
                pastNext = it.next
            }
        } finally {
            isLoadingMore = false
        }
    }

    private fun coming(streams: List<LiveStream>): List<LiveStream> {
        val oldest = now().minus(NEVER_STARTED)
        return streams.filter { it.status == LiveStatus.SCHEDULED && it.scheduledStart?.isAfter(oldest) != false }
            .sortedBy { it.scheduledStart ?: Instant.MAX }
    }

    private suspend fun recordings(after: String?): LiveStreamPage {
        var cursor = after
        val found = mutableListOf<LiveStream>()
        for (page in 1..PAGES_FOR_RECORDINGS) {
            val answer = live.channelStreams(channelId, LiveStatus.ENDED, cursor)
            found += answer.streams.filter { it.hasRecording }
            cursor = answer.next
            if (found.isNotEmpty() || cursor == null) break
        }
        return LiveStreamPage(found.sortedByDescending { it.endedAt ?: it.startedAt ?: Instant.MIN }, cursor)
    }

    private suspend fun answer(call: suspend () -> LiveStreamPage): Result<LiveStreamPage> = try {
        Result.success(call())
    } catch (e: CoreError) {
        Result.failure(e)
    }

    /** The page, or null when what was read before stays. Live switched off (404) is an empty page. */
    private fun take(answer: Result<LiveStreamPage>, status: LiveStatus): LiveStreamPage? {
        val error = answer.exceptionOrNull()
        if (error != null && error !is CoreError.NotFound) {
            AunLog.w("live", "a channel's streams failed", "status" to status.name, "error" to error.message)
            isIncomplete = true
            waitMs = maxOf(waitMs, (error as? CoreError.Http)?.retryAfterMs ?: 0)
            return null
        }
        read = read + status
        if (error != null && status == LiveStatus.ENDED) {
            older = emptyList()
            pastNext = null
        }
        return answer.getOrNull() ?: LiveStreamPage(emptyList())
    }

    internal companion object {
        /** Only what is on air is asked for between loads: one call a minute. */
        const val INTERVAL_MS = 60_000L

        /** A stream this long past its time never started (the server's rule for a channel's live section). */
        val NEVER_STARTED: Duration = Duration.ofHours(6)

        /** Pages of ended streams read in a row to find the first recordings. */
        const val PAGES_FOR_RECORDINGS = 3
        val READS = setOf(LiveStatus.LIVE, LiveStatus.SCHEDULED, LiveStatus.ENDED)
    }
}
