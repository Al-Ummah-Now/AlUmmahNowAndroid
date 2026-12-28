package net.alummahnow.feature.home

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
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.design.components.VideoCard
import net.alummahnow.design.format.currentLocale

class VideoFeedState internal constructor() {
    var videos by mutableStateOf(emptyList<VideoSummary>())
        internal set
    var loading by mutableStateOf(true)
        internal set
    var failed by mutableStateOf(false)
        internal set
    var cursor by mutableStateOf<String?>(null)
        internal set

    /** Read to the end, and nothing in it. */
    val isEmpty: Boolean get() = !loading && !failed && cursor == null && videos.isEmpty()
    internal var requestCursor by mutableStateOf<String?>(null)
    internal var retry by mutableIntStateOf(0)

    fun loadMore() {
        requestCursor = cursor
    }

    fun retry() {
        retry++
    }
}

@Composable
fun rememberVideoFeed(source: Any?, load: suspend (String?) -> VideoFeedPage): VideoFeedState {
    val query by rememberUpdatedState(load)
    val state = remember(source) { VideoFeedState() }
    LaunchedEffect(state, state.requestCursor, state.retry) {
        state.loading = true
        state.failed = false
        try {
            val page = query(state.requestCursor)
            state.videos = (state.videos + page.videos).distinctBy { it.id }
            state.cursor = page.cursor.takeUnless { it == state.requestCursor }
        } catch (_: CoreError) {
            state.failed = true
        } catch (_: ViewerRejected) {
            // A list of the person's own that the server refuses, for example while its database is away
            state.failed = true
        } finally {
            state.loading = false
        }
    }
    return state
}

fun LazyListScope.videoFeed(
    feed: VideoFeedState,
    videos: List<VideoSummary>,
    title: Int?,
    onVideo: (String) -> Unit,
    empty: Int? = null,
    columns: Int = 1
) {
    if (title != null && videos.isNotEmpty()) item("timeline-title") { SectionHeader(stringResource(title)) }
    items(videos.chunked(columns), key = { "timeline-${it.first().id}" }) { row ->
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth()) {
            row.forEach { video ->
                VideoCard(
                    video.toCard(currentLocale()),
                    { onVideo(video.id) },
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp),
                    width = null
                )
            }
            repeat(columns - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
        }
    }
    item("timeline-status") {
        when {
            feed.loading -> CircularProgressIndicator(Modifier.padding(16.dp))
            feed.failed -> Button(feed::retry, Modifier.padding(16.dp)) { Text(stringResource(DesignR.string.aun_retry)) }
            feed.cursor != null -> Button(feed::loadMore, Modifier.padding(16.dp)) { Text(stringResource(R.string.feed_more)) }
            videos.isEmpty() && empty != null -> Text(stringResource(empty), Modifier.padding(16.dp))
        }
    }
}
