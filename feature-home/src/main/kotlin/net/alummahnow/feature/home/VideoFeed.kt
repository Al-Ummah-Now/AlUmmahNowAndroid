package net.alummahnow.feature.home

import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.KeptReading
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.design.components.ShortCard
import net.alummahnow.design.components.VideoCard
import net.alummahnow.design.components.rememberKept
import net.alummahnow.design.format.currentLocale

class VideoFeedState internal constructor() : KeptReading {
    var videos by mutableStateOf(emptyList<VideoSummary>())
        internal set
    var loading by mutableStateOf(true)
        internal set
    var failed by mutableStateOf(false)
        internal set
    var cursor by mutableStateOf<String?>(null)
        internal set

    /** The first page is read again, as [refresh] asked; what is shown stays until the answer. */
    var isRefreshing by mutableStateOf(false)
        internal set

    override var readAtMs: Long? = null
        internal set

    /** Read to the end, and nothing in it. */
    val isEmpty: Boolean get() = !loading && !failed && cursor == null && videos.isEmpty()
    internal var requestCursor by mutableStateOf<String?>(null)
    internal var retry by mutableIntStateOf(0)

    /** A refresh that fails leaves the list as it was. */
    internal fun failedOn(asked: Pair<String?, Int>) {
        failed = asked.first != null || videos.isEmpty()
        answered = asked
    }

    /** The request that has its answer: coming back to a kept feed asks nothing again. */
    internal var answered: Pair<String?, Int>? = null

    fun loadMore() {
        requestCursor = cursor
    }

    fun retry() {
        retry++
    }

    fun refresh() {
        isRefreshing = true
        requestCursor = null
        retry++
    }
}

/** The feed of [source]. With [isKept] it stays as it was read while another page covers this one, for Back. */
@Composable
fun rememberVideoFeed(source: Any?, isKept: Boolean = false, load: suspend (String?) -> VideoFeedPage): VideoFeedState {
    val query by rememberUpdatedState(load)
    val state = if (isKept) rememberKept("video-feed", source) { VideoFeedState() } else remember(source) { VideoFeedState() }
    LaunchedEffect(state, state.requestCursor, state.retry) {
        val asked = state.requestCursor to state.retry
        if (state.answered == asked) return@LaunchedEffect
        // A refresh that was left before its answer goes on as one: it must not show a loader, nor put the new first page last
        val isFirst = state.requestCursor == null
        state.loading = !(isFirst && state.videos.isNotEmpty())
        state.failed = false
        try {
            val page = query(state.requestCursor)
            state.videos = ((if (isFirst) emptyList() else state.videos) + page.videos).distinctBy { it.id }
            state.cursor = page.cursor.takeUnless { it == state.requestCursor }
            state.answered = asked
            if (isFirst) state.readAtMs = SystemClock.elapsedRealtime()
        } catch (_: CoreError) {
            state.failedOn(asked)
        } catch (_: ViewerRejected) {
            // A list of the person's own that the server refuses, for example while its database is away
            state.failedOn(asked)
        }
        // Not when this was ended by the next request, as More is by a refresh: the spinner is that one's then
        state.loading = false
        state.isRefreshing = false
    }
    return state
}

/** Home's "Latest": the newest videos, without the Shorts, which stand in their own row (also when the server sends them). */
@Composable
fun rememberLatest(catalog: CatalogRepository, isKept: Boolean = false): VideoFeedState =
    rememberVideoFeed(catalog, isKept) { cursor ->
        catalog.newestVideos(cursor).let { page -> page.copy(videos = page.videos.filterNot { it.isShortFormat }) }
    }

fun LazyListScope.videoFeed(
    feed: VideoFeedState,
    videos: List<VideoSummary>,
    title: Int?,
    onVideo: (String) -> Unit,
    empty: Int? = null,
    columns: Int = 1,
    /** The feed holds Shorts only: tall cards. */
    isShorts: Boolean = false
) {
    if (title != null && videos.isNotEmpty()) item("timeline-title") { SectionHeader(stringResource(title)) }
    items(videos.chunked(columns), key = { "timeline-${it.first().id}" }) { row ->
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth()) {
            row.forEach { video ->
                val card = video.toCard(currentLocale())
                val cell = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp)
                if (isShorts) {
                    ShortCard(card, { onVideo(video.id) }, cell)
                } else {
                    VideoCard(card, { onVideo(video.id) }, cell, width = null)
                }
            }
            repeat(columns - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
        }
    }
    // A list stays at the row it shows first, found by its key. Before the first videos that row is this one: under the same
    // key afterwards, the list would stay here, at its end, with the videos above the edge.
    item(if (videos.isEmpty()) "timeline-start" else "timeline-status") {
        when {
            feed.loading -> CircularProgressIndicator(Modifier.padding(16.dp))
            feed.failed -> Button(feed::retry, Modifier.padding(16.dp)) { Text(stringResource(DesignR.string.aun_retry)) }
            feed.cursor != null -> Button(feed::loadMore, Modifier.padding(16.dp)) { Text(stringResource(R.string.feed_more)) }
            videos.isEmpty() && empty != null -> Text(stringResource(empty), Modifier.padding(16.dp))
        }
    }
}
