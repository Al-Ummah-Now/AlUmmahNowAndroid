package net.alummahnow.feature.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.random.Random
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.design.components.CardCredit
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.joinWatchMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.relativeTimeLabel
import net.alummahnow.design.format.viewerViewsLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** The playlist a video is watched from (`?list=`): loading, failed, or its videos in the saved order. */
sealed interface PlaylistLoad {
    data object Loading : PlaylistLoad
    data object Failed : PlaylistLoad

    /** [titles] and [owners] are the list's name and its channel's name per language, over [title] and [owner]. */
    data class Ready(
        val title: String,
        val owner: String?,
        val videos: List<VideoSummary>,
        val titles: Map<String, String> = emptyMap(),
        val owners: Map<String, String> = emptyMap()
    ) : PlaylistLoad {
        fun titleIn(language: String): String = titles[language]?.takeIf { it.isNotBlank() } ?: title

        fun ownerIn(language: String): String? = owners[language]?.takeIf { it.isNotBlank() } ?: owner?.takeIf { it.isNotBlank() }
    }
}

/** The viewer's Loop, Shuffle and collapsed choices for one list, kept while the app runs (the website keeps them per tab). */
data class PlaylistChoices(val loop: Boolean = false, val shuffle: Boolean = false, val collapsed: Boolean = false, val seed: Int = 0)

/** [PlaylistChoices] per list id, for every watch page of this run. */
object PlaylistChoicesStore {
    private val choices = mutableStateMapOf<String, PlaylistChoices>()

    fun of(listId: String): PlaylistChoices = choices[listId] ?: PlaylistChoices()

    fun update(listId: String, change: (PlaylistChoices) -> PlaylistChoices) {
        choices[listId] = change(of(listId))
    }
}

/**
 * The playing order of a list (the website's `usePlaylistPlayback`): the saved order, or with Shuffle a fixed random
 * order for this list (seeded, so moving through it keeps the order). Next and Previous follow that order; with Loop
 * the end goes back to the start.
 */
class PlaylistQueue(private val videos: List<VideoSummary>, private val currentId: String, private val choices: PlaylistChoices) {
    private val order: List<Int> = if (choices.shuffle) videos.indices.shuffled(Random(choices.seed)) else videos.indices.toList()

    /** The current video's place in the saved list (0-based), or null when it is not in the list. */
    val position: Int? = videos.indexOfFirst { it.id == currentId }.takeIf { it >= 0 }
    private val at: Int? = position?.let { order.indexOf(it) }

    val total: Int get() = videos.size

    val next: VideoSummary? get() = step(1)

    val previous: VideoSummary? get() = step(-1)

    private fun step(by: Int): VideoSummary? {
        if (videos.isEmpty()) return null
        val i = at ?: return if (by > 0) videos[order.first()] else null
        val target = i + by
        return when {
            target in order.indices -> videos[order[target]]
            choices.loop && videos.size > 1 -> videos[order[Math.floorMod(target, order.size)]]
            else -> null
        }
    }
}

/** The watch page's playlist (`?list=`): its id, Try again for its pane, and how a video of it opens. */
class WatchPlaylist(
    val listId: String,
    val onRetry: () -> Unit,
    /** Opens a video of the list (keeping the list); [index] is its place in the saved order. */
    val onPlay: (video: VideoSummary, index: Int) -> Unit
)

/**
 * The website's `PlaylistPane`: the list's name, owner and "position / total"; Previous, Next, Loop, Shuffle and
 * collapse; then the videos in their saved order with the playing one marked, kept in view.
 */
@Suppress("LongMethod")
@Composable
internal fun PlaylistPane(playlist: WatchPlaylist, load: PlaylistLoad, currentId: String, locale: Locale, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    val choices = PlaylistChoicesStore.of(playlist.listId)
    val ready = load as? PlaylistLoad.Ready
    val queue = ready?.let { PlaylistQueue(it.videos, currentId, choices) }
    Column(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(f.colors.surface.color)
            .border(1.dp, f.colors.divider.color, MaterialTheme.shapes.large)
            .testTag("playlist-pane")
    ) {
        Row(
            Modifier.padding(start = FanousTokens.Spacing.lg, end = FanousTokens.Spacing.lg, top = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                Icons.AutoMirrored.Filled.PlaylistPlay,
                contentDescription = null,
                tint = f.colors.accent.color,
                modifier = Modifier.padding(top = 2.dp).size(20.dp)
            )
            Column(Modifier.weight(1f).padding(start = FanousTokens.Spacing.sm)) {
                Text(
                    ready?.titleIn(locale.language)?.takeIf { it.isNotBlank() } ?: stringResource(R.string.watch_playlist),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    color = f.colors.textPrimary.color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }.testTag("playlist-pane-title")
                )
                if (ready != null && queue != null) {
                    val position = queue.position?.let { numberLabel((it + 1).toLong()) } ?: "–"
                    val line = listOfNotNull(
                        ready.ownerIn(locale.language),
                        aunString(R.string.watch_playlist_position, position, numberLabel(queue.total.toLong()))
                    ).joinToString("  ")
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium,
                        color = f.colors.textSecondary.color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("playlist-pane-position")
                    )
                    if (queue.position == null) {
                        Text(
                            stringResource(R.string.watch_playlist_not_in_list),
                            style = MaterialTheme.typography.bodySmall,
                            color = f.colors.textMuted.color
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = FanousTokens.Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            val previous = queue?.previous
            val next = queue?.next
            val videos = ready?.videos.orEmpty()
            PaneButton(
                Icons.Filled.SkipPrevious,
                R.string.watch_playlist_previous,
                enabled = previous != null,
                tag = "playlist-pane-previous"
            ) {
                previous?.let { v -> playlist.onPlay(v, videos.indexOf(v)) }
            }
            PaneButton(Icons.Filled.SkipNext, R.string.watch_playlist_next, enabled = next != null, tag = "playlist-pane-next") {
                next?.let { v -> playlist.onPlay(v, videos.indexOf(v)) }
            }
            PaneToggle(Icons.Filled.Repeat, R.string.watch_playlist_loop, choices.loop, "playlist-pane-loop") {
                PlaylistChoicesStore.update(playlist.listId) { c -> c.copy(loop = !c.loop) }
            }
            PaneToggle(Icons.Filled.Shuffle, R.string.watch_playlist_shuffle, choices.shuffle, "playlist-pane-shuffle") {
                PlaylistChoicesStore.update(playlist.listId) { c -> c.copy(shuffle = !c.shuffle, seed = Random.nextInt()) }
            }
            Spacer(Modifier.weight(1f))
            PaneButton(
                if (choices.collapsed) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                if (choices.collapsed) R.string.watch_playlist_show else R.string.watch_playlist_hide,
                enabled = true,
                tag = "playlist-pane-collapse"
            ) { PlaylistChoicesStore.update(playlist.listId) { c -> c.copy(collapsed = !c.collapsed) } }
        }
        if (!choices.collapsed) {
            when (load) {
                PlaylistLoad.Loading -> Text(
                    stringResource(R.string.watch_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = f.colors.textMuted.color,
                    modifier = Modifier.padding(start = FanousTokens.Spacing.lg, end = FanousTokens.Spacing.lg, bottom = 12.dp)
                )
                PlaylistLoad.Failed -> Row(
                    Modifier.padding(start = FanousTokens.Spacing.lg, end = FanousTokens.Spacing.sm, bottom = FanousTokens.Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.watch_playlist_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = f.colors.errorText.color,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    TextButton(onClick = playlist.onRetry, modifier = Modifier.testTag("playlist-pane-retry")) {
                        Text(stringResource(R.string.watch_try_again))
                    }
                }
                is PlaylistLoad.Ready -> PaneList(load, queue?.position, locale, playlist)
            }
        }
    }
}

@Composable
private fun PaneList(load: PlaylistLoad.Ready, position: Int?, locale: Locale, playlist: WatchPlaylist) {
    val f = LocalFanous.current
    val state = rememberLazyListState()
    LaunchedEffect(position, load.videos.size) {
        position?.let { state.scrollToItem((it - 1).coerceAtLeast(0)) }
    }
    LazyColumn(
        Modifier.fillMaxWidth().heightIn(max = PANE_LIST_MAX).padding(bottom = FanousTokens.Spacing.sm).testTag("playlist-pane-list"),
        state = state
    ) {
        itemsIndexed(load.videos, key = { i, v -> "$i:${v.id}" }) { i, v ->
            val current = i == position
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (current) f.colors.surfaceRaised.color else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { playlist.onPlay(v, i) }
                    .semantics { selected = current }
                    .padding(horizontal = FanousTokens.Spacing.sm, vertical = 6.dp)
                    .testTag("playlist-pane-item-$i"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
            ) {
                Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                    if (current) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.watch_playlist_now_playing),
                            tint = f.colors.accent.color,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Text(numberLabel((i + 1).toLong()), style = MaterialTheme.typography.labelMedium, color = f.colors.textMuted.color)
                    }
                }
                Thumbnail(v.thumbnailUrl, v.durationSeconds, Modifier.width(PANE_THUMB))
                Column(Modifier.weight(1f)) {
                    Text(
                        v.title.resolve(locale),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            lineHeight = 18.sp
                        ),
                        color = f.colors.textPrimary.color,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val credit = v.credit(locale.language)
                    if (credit != null) CardCredit(credit.forCard(), MaterialTheme.typography.bodySmall, f.colors.textSecondary.color)
                    v.channelLabel(locale.language)?.takeIf { credit == null }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = f.colors.textSecondary.color,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val meta = joinWatchMeta(viewerViewsLabel(v.views), relativeTimeLabel(v.publishedAt))
                    if (meta.isNotEmpty()) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = f.colors.textSecondary.color,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaneButton(icon: ImageVector, label: Int, enabled: Boolean, tag: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag(tag)) {
        Icon(icon, contentDescription = stringResource(label), modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PaneToggle(icon: ImageVector, label: Int, on: Boolean, tag: String, onToggle: () -> Unit) {
    val f = LocalFanous.current
    IconToggleButton(
        checked = on,
        onCheckedChange = { onToggle() },
        modifier = Modifier
            .clip(CircleShape)
            .background(if (on) f.colors.surfaceRaised.color else androidx.compose.ui.graphics.Color.Transparent)
            .testTag(tag)
    ) {
        Icon(
            icon,
            contentDescription = stringResource(label),
            tint = if (on) f.colors.accent.color else f.colors.textPrimary.color,
            modifier = Modifier.size(20.dp)
        )
    }
}

private val PANE_LIST_MAX = 448.dp
private val PANE_THUMB = 100.dp
