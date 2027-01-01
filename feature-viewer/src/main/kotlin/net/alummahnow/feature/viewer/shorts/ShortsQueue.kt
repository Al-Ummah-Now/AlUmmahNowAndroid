package net.alummahnow.feature.viewer.shorts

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
val VideoDetail.opensAsShort: Boolean get() = (isShort || summary.isShortFormat) && !isLive

/**
 * Where the Shorts player was opened: at [id], on the channel [channelId] or in the public playlist [listId]. With none of
 * them it is the Shorts button's: the newest first, and [round] counts how often the button was pressed again.
 */
data class ShortsStart(val id: String? = null, val channelId: String? = null, val listId: String? = null, val round: Int = 0) {
    val hasOwnList get() = channelId != null || listId != null
}

/** A Short in the line: its picture until it plays, and whose it is. */
class QueuedShort(val id: String, val thumbnailUrl: String?, val isBlocked: ((String?, String?) -> Boolean) -> Boolean)

/** The server says that it is not there, or not for this viewer; anything else may be better the next time. */
private val CoreError.isForGood get() = this is CoreError.NotFound || (this is CoreError.Http && code in listOf(401, 403, 404, 410))

private fun VideoSummary.queued() = QueuedShort(id, thumbnailUrl) { isBlockedBy(it) }

private fun DiscoveryEntity.queued() = QueuedShort(id, thumbnailUrl) { anyBlocked(channelId, channelName, collaborators, it) }

/**
 * The Shorts one swipes through, in order: the one opened ([ShortsStart.id]), then, when it was opened on a channel or in
 * a playlist, that list's Shorts after it and those before it, then everyone's from the newest. Opened elsewhere,
 * everyone's go on after the one opened. It outlives the page's drawing, so Back from a channel finds the player where it was.
 */
class ShortsQueue(
    private val catalog: CatalogRepository,
    private val start: ShortsStart,
    first: VideoDetail? = null
) : ViewModel() {
    var shorts by mutableStateOf(listOfNotNull(first?.summary?.queued() ?: start.id?.let { id -> QueuedShort(id, null) { false } }))
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasFailed by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(true)
        private set

    /** Page after page held only blocked channels: the search waits for the viewer, and [loadMore] goes on with it. */
    var isPaused by mutableStateOf(false)
        private set

    /** The Shorts of the channel or the playlist that stand before the one opened, until it is found. */
    private var before = emptyList<QueuedShort>()
    private var isStartFound = start.id == null
    private var isOnOwnList = start.hasOwnList
    private var cursor: String? = null
    private val details = mutableMapOf<String, ReadVideo>()
    private val renewed = mutableSetOf<String>()

    /** The Short on screen. It stays the same one when others before it go, as the channel of some is blocked. */
    var shownId by mutableStateOf(start.id)

    init {
        if (first != null) details[first.id] = ReadVideo(first)
    }

    /** [id] while it may be shown; else the one after it in line, or the one before it when it was the last. */
    fun near(id: String?, blocked: (String?, String?) -> Boolean): String? {
        val at = shorts.indexOfFirst { it.id == id }
        if (at < 0) return null
        return (shorts.drop(at) + shorts.take(at).asReversed()).firstOrNull { !it.isBlocked(blocked) }?.id
    }

    /**
     * Reads on until there are more Shorts to show, none are left, or [MAX_BLOCKED_PAGES] in a row held nothing but
     * [blocked] channels. Pages before the Short that was opened, and pages of Shorts shown already, are no reason to stop,
     * but after [MAX_PAGES] in one go it gives up as after a failure. Then it goes on from the same place.
     */
    fun loadMore(blocked: (String?, String?) -> Boolean = { _, _ -> false }) {
        if (isLoading || !hasMore) return
        isLoading = true
        hasFailed = false
        viewModelScope.launch {
            try {
                val had = shorts.count { !it.isBlocked(blocked) }
                fun isStillLooking() = hasMore && shorts.count { !it.isBlocked(blocked) } == had
                var pages = 0
                var blockedPages = 0
                while (isStillLooking() && pages < MAX_PAGES && blockedPages < MAX_BLOCKED_PAGES) {
                    val page = if (isOnOwnList) readOwnList() else readPublic()
                    pages++
                    blockedPages = if (page.isNotEmpty() && page.all { it.isBlocked(blocked) }) blockedPages + 1 else 0
                }
                isPaused = isStillLooking() && blockedPages == MAX_BLOCKED_PAGES
                hasFailed = isStillLooking() && !isPaused
            } catch (_: CoreError) {
                hasFailed = true
            } finally {
                isLoading = false
            }
        }
    }

    /** The next Shorts of the channel, or all of the playlist, with the place to go on from. */
    private suspend fun ownPage(): Pair<List<QueuedShort>, String?> {
        if (start.listId != null) {
            return catalog.publicPlaylist(start.listId).videos.filter { it.isShortFormat }.map { it.queued() } to null
        }
        val page = catalog.publicChannelContent(requireNotNull(start.channelId), "shorts", cursor)
        return page.items.map { it.queued() } to page.cursor
    }

    /** A list that is gone or closed to the viewer gives way to everyone's. One that did not answer is asked again. */
    private suspend fun readOwnList(): List<QueuedShort> {
        val (page, pageCursor) = try {
            ownPage()
        } catch (error: CoreError) {
            if (!error.isForGood) throw error
            emptyList<QueuedShort>() to null
        }
        var found = page
        if (!isStartFound) {
            val at = found.indexOfFirst { it.id == start.id }
            isStartFound = at >= 0
            before = before + if (at >= 0) found.take(at) else found
            found = if (at >= 0) found.drop(at + 1) else emptyList()
        }
        add(found)
        val next = pageCursor?.takeUnless { it == cursor }
        cursor = next
        if (next == null) {
            add(before)
            before = emptyList()
            isOnOwnList = false
        }
        return page
    }

    private suspend fun readPublic(): List<QueuedShort> {
        // After a channel's or a playlist's Shorts everyone's start at the newest; what was shown is not shown again
        val after = cursor ?: start.id.takeUnless { start.hasOwnList }
        val page = catalog.publicShorts(after)
        val found = page.videos.map { it.queued() }
        add(found)
        // The end is only where the server says so
        cursor = page.cursor
        hasMore = cursor != null
        return found
    }

    private fun add(more: List<QueuedShort>) {
        shorts = (shorts + more).distinctBy { it.id }
    }

    /** The Short as it was read before, to start at once. */
    fun known(id: String): VideoDetail? = details[id]?.whileGood()

    suspend fun read(id: String): VideoDetail = known(id) ?: catalog.video(id).also { details[id] = ReadVideo(it) }

    /** The address did not play: the next [read] asks for a new one. */
    fun forget(id: String) {
        details.remove(id)
    }

    /** As [forget], once for a Short: true the first time. After that the viewer decides to try again. */
    fun renew(id: String): Boolean = renewed.add(id).also { if (it) forget(id) }

    /** Whose the Short is, for one opened by its id alone: blocking its channel then takes it out as well. */
    fun learn(video: VideoDetail) {
        shorts = shorts.map { if (it.id == video.id) video.summary.queued() else it }
    }

    private companion object {
        const val MAX_BLOCKED_PAGES = 5
        const val MAX_PAGES = 40
    }
}
