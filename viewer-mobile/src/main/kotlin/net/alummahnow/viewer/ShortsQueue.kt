package net.alummahnow.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.model.anyBlocked
import net.alummahnow.core.bridge.model.isBlockedBy

/** Whether the video opens in the Shorts player: the one rule for every list, link and notification. */
internal val VideoDetail.opensAsShort: Boolean get() = (isShort || summary.isShortFormat) && !isLive

/** A Short in the line: its picture until it plays, and whose it is. */
internal class QueuedShort(val id: String, val thumbnailUrl: String?, val isBlocked: ((String?, String?) -> Boolean) -> Boolean)

private fun VideoSummary.queued() = QueuedShort(id, thumbnailUrl) { isBlockedBy(it) }

private fun DiscoveryEntity.queued() = QueuedShort(id, thumbnailUrl) { anyBlocked(channelId, channelName, collaborators, it) }

/**
 * The Shorts one swipes through, in order: the one opened ([startId]), then, when it was opened on a channel
 * ([channelId]), that channel's Shorts after it and those before it, then everyone's from the newest. Opened elsewhere,
 * everyone's go on after the one opened. It outlives the page's drawing, so Back from a channel finds the player where it was.
 */
internal class ShortsQueue(
    private val catalog: CatalogRepository,
    private val startId: String?,
    private val channelId: String?,
    first: VideoDetail? = null
) : ViewModel() {
    var shorts by mutableStateOf(listOfNotNull(first?.summary?.queued() ?: startId?.let { id -> QueuedShort(id, null) { false } }))
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasFailed by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(true)
        private set

    /** The channel's Shorts that stand before the one opened, until it is found. */
    private var before = emptyList<QueuedShort>()
    private var isStartFound = startId == null
    private var isOnChannel = channelId != null
    private var cursor: String? = null
    private val details = mutableMapOf<String, VideoDetail>()

    init {
        if (first != null) details[first.id] = first
    }

    /** Reads on until there are more Shorts or none are left. After a failure it goes on from the same place. */
    fun loadMore() {
        if (isLoading || !hasMore) return
        isLoading = true
        hasFailed = false
        viewModelScope.launch {
            try {
                val had = shorts.size
                while (hasMore && shorts.size == had) if (isOnChannel) readChannel() else readPublic()
            } catch (_: CoreError) {
                hasFailed = true
            } finally {
                isLoading = false
            }
        }
    }

    private suspend fun readChannel() {
        val page = catalog.publicChannelContent(requireNotNull(channelId), "shorts", cursor)
        var found = page.items.map { it.queued() }
        if (!isStartFound) {
            val at = found.indexOfFirst { it.id == startId }
            isStartFound = at >= 0
            before = before + if (at >= 0) found.take(at) else found
            found = if (at >= 0) found.drop(at + 1) else emptyList()
        }
        add(found)
        val next = page.cursor?.takeUnless { it == cursor }
        cursor = next
        if (next == null) {
            add(before)
            before = emptyList()
            isOnChannel = false
        }
    }

    private suspend fun readPublic() {
        // After a channel's Shorts everyone's start at the newest; what was shown is not shown again
        val after = cursor ?: startId.takeIf { channelId == null }
        val page = catalog.publicShorts(after)
        add(page.videos.map { it.queued() })
        cursor = page.cursor?.takeUnless { it == after }
        hasMore = cursor != null
    }

    private fun add(more: List<QueuedShort>) {
        shorts = (shorts + more).distinctBy { it.id }
    }

    /** The Short as it was read before, to start at once. */
    fun known(id: String): VideoDetail? = details[id]

    suspend fun read(id: String): VideoDetail = details[id] ?: catalog.video(id).also { details[id] = it }

    /** The address did not play: the next [read] asks for a new one. */
    fun forget(id: String) {
        details.remove(id)
    }

    /** Whose the Short is, for one opened by its id alone: blocking its channel then takes it out as well. */
    fun learn(video: VideoDetail) {
        shorts = shorts.map { if (it.id == video.id) video.summary.queued() else it }
    }
}
