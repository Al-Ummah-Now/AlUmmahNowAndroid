package net.alummahnow.feature.viewer.subscriptions

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.RemovedSubscription
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.core.bridge.viewer.SubscriptionChange
import net.alummahnow.core.bridge.viewer.SubscriptionChanges
import net.alummahnow.core.bridge.viewer.SubscriptionCounts
import net.alummahnow.core.bridge.viewer.SubscriptionFilter
import net.alummahnow.core.bridge.viewer.SubscriptionQuery
import net.alummahnow.core.bridge.viewer.SubscriptionSort
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.noticeFor

/** An unsubscribe that can be taken back: the channel, and where it stood in the answer to [query]. */
data class UndoOffer(
    val channel: SubscribedChannel,
    val removed: RemovedSubscription,
    val at: Int,
    val query: SubscriptionQuery,
    val busy: Boolean = false,
    val failed: Boolean = false
)

/** [channels]: null until the first answer. [text]: the search as typed, a moment ahead of [query]. */
data class SubscriptionsState(
    val text: String = "",
    val query: SubscriptionQuery = SubscriptionQuery(),
    val channels: List<SubscribedChannel>? = null,
    val total: Int = 0,
    val counts: SubscriptionCounts? = null,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val hasMore: Boolean = false,
    val next: NextPage = NextPage.Idle,
    val removing: String? = null,
    @StringRes val error: Int? = null,
    val undo: UndoOffer? = null
) {
    val narrowed: Boolean get() = query.search.isNotEmpty() || query.filter != SubscriptionFilter.ALL

    /** The account has no subscription, for certain. */
    val none: Boolean get() = !loading && !failed && !narrowed && channels?.isEmpty() == true

    /** The next page may be asked for by itself: a failed one waits for "Try again" */
    val canLoadMore: Boolean get() = hasMore && !loading && next == NextPage.Idle
}

/** All subscriptions: the account's channels, searched, filtered and sorted by the server, with a way out of each. */
@Suppress("TooManyFunctions")
class SubscriptionsViewModel(private val repository: ViewerRepository, private val language: String) : ViewModel() {
    private val mutableState = MutableStateFlow(SubscriptionsState())
    val state: StateFlow<SubscriptionsState> = mutableState.asStateFlow()

    /** The channel opened last: going back returns to it. */
    var opened: String? = null

    /** Whether that channel is still here to return to. */
    val returns: Boolean get() = state.value.channels.orEmpty().any { it.id == opened }
    private var typing: Job? = null
    private var reading: Job? = null
    private var page = 1

    /** Unsubscribed here: an answer that was on its way must not bring one back. */
    private val gone = mutableSetOf<String>()

    init {
        load()
        viewModelScope.launch { SubscriptionChanges.changes.collect(::apply) }
    }

    fun search(text: String) {
        mutableState.update { it.copy(text = text.take(MAX_SEARCH)) }
        typing?.cancel()
        typing = viewModelScope.launch {
            delay(TYPING_MS)
            ask(mutableState.value.query.copy(search = mutableState.value.text.trim()))
        }
    }

    fun clearSearch() {
        typing?.cancel()
        mutableState.update { it.copy(text = "") }
        ask(mutableState.value.query.copy(search = ""))
    }

    fun filter(filter: SubscriptionFilter) = ask(mutableState.value.query.copy(filter = filter))

    fun sort(sort: SubscriptionSort) = ask(mutableState.value.query.copy(sort = sort))

    private fun ask(query: SubscriptionQuery) {
        if (query == mutableState.value.query) return
        mutableState.update { it.copy(query = query) }
        load()
    }

    fun load() {
        reading?.cancel()
        val query = mutableState.value.query
        mutableState.update { it.copy(loading = true, failed = false, next = NextPage.Idle) }
        gone.clear()
        reading = viewModelScope.launch {
            val answer = readSubscriptions("subscriptions") { repository.subscribedChannels(query, language, 1) }
            mutableState.update {
                if (answer == null) {
                    it.copy(loading = false, failed = true)
                } else {
                    page = 1
                    it.copy(
                        channels = answer.channels.distinctBy { c -> c.id },
                        total = answer.total,
                        counts = answer.counts,
                        hasMore = answer.hasMore,
                        loading = false
                    )
                }
            }
        }
    }

    fun loadMore() {
        val s = mutableState.value
        if (!s.hasMore || s.loading || s.next == NextPage.Loading) return
        mutableState.update { it.copy(next = NextPage.Loading) }
        reading = viewModelScope.launch {
            // Counted from what is shown, so that an unsubscribe leaves no gap; the page this starts in can be shown already
            var next = minOf(page + 1, mutableState.value.channels.orEmpty().size / PAGE + 1)
            var added = 0
            do {
                val answer = readSubscriptions("subscriptions_more") { repository.subscribedChannels(s.query, language, next) }
                if (answer == null) {
                    mutableState.update { it.copy(next = NextPage.Failed) }
                    return@launch
                }
                val before = mutableState.value.channels.orEmpty()
                val all = (before + answer.channels.filterNot { it.id in gone }).distinctBy { it.id }
                added += all.size - before.size
                page = next++
                mutableState.update { it.copy(channels = all, total = answer.total, counts = answer.counts, hasMore = answer.hasMore) }
            } while (answer.hasMore && added < PAGE / 2)
            mutableState.update { it.copy(next = NextPage.Idle) }
        }
    }

    fun unsubscribe(channel: SubscribedChannel) {
        if (mutableState.value.removing != null) return
        mutableState.update { it.copy(removing = channel.id, error = null) }
        viewModelScope.launch {
            val before = mutableState.value
            val at = before.channels.orEmpty().indexOfFirst { it.id == channel.id }
            try {
                val removed = repository.unsubscribeEverywhere(channel.id)
                drop(channel.id)
                mutableState.update { it.copy(undo = UndoOffer(channel, removed, at.coerceAtLeast(0), before.query)) }
            } catch (e: CoreError) {
                mutableState.update { it.copy(error = noticeFor(e, "unsubscribe").text) }
            } catch (e: ViewerRejected) {
                mutableState.update { it.copy(error = noticeFor(e, "unsubscribe").text) }
            }
            mutableState.update { it.copy(removing = null) }
        }
    }

    /** Takes the channel out of the list and the counts; twice is once. */
    private fun drop(id: String) {
        gone += id
        val channel = mutableState.value.channels?.firstOrNull { it.id == id } ?: return
        mutableState.update { s ->
            s.copy(
                channels = s.channels?.filterNot { it.id == id },
                total = (s.total - 1).coerceAtLeast(0),
                counts = s.counts?.move(channel, -1)
            )
        }
        // The last one shown is gone and more match, or an answer from before this is on its way
        if (mutableState.value.run { loading || (channels?.isEmpty() == true && total > 0) }) load()
    }

    fun undo() {
        val offer = mutableState.value.undo?.takeUnless { it.busy } ?: return
        mutableState.update { it.copy(undo = offer.copy(busy = true, failed = false)) }
        viewModelScope.launch {
            val done = readSubscriptions("resubscribe") {
                repository.resubscribe(offer.channel.id, offer.removed)
                true
            }
            if (done == null) {
                mutableState.update { it.copy(undo = offer.copy(failed = true)) }
                return@launch
            }
            gone -= offer.channel.id
            // The list answers another question by now: that question is asked again
            if (mutableState.value.query != offer.query) load()
            mutableState.update { s ->
                val list = s.channels
                if (s.query != offer.query || list == null || list.any { it.id == offer.channel.id }) {
                    s.copy(undo = null)
                } else {
                    // In its place again. Subscribed from now on: what came out before is not new
                    val back = offer.channel.copy(hasNew = false)
                    val at = offer.at.coerceAtMost(list.size)
                    s.copy(
                        channels = list.take(at) + back + list.drop(at),
                        total = s.total + 1,
                        counts = s.counts?.move(back, 1),
                        undo = null
                    )
                }
            }
        }
    }

    fun dismissUndo() = mutableState.update { it.copy(undo = null) }

    private fun apply(change: SubscriptionChange) {
        when (change) {
            is SubscriptionChange.Visited -> mutableState.update { s ->
                val seen = s.channels?.firstOrNull { it.id == change.channelId && it.hasNew } ?: return@update s
                s.copy(
                    channels = s.channels.map { if (it.id == seen.id) it.copy(hasNew = false) else it },
                    counts = s.counts?.let { it.copy(new = (it.new - 1).coerceAtLeast(0)) }
                )
            }
            is SubscriptionChange.Unsubscribed -> if (mutableState.value.removing != change.channelId) drop(change.channelId)
            // Undo puts its channel back itself
            is SubscriptionChange.Subscribed -> mutableState.value.run {
                if (undo?.channel?.id != change.channelId && channels.orEmpty().none { it.id == change.channelId }) load()
            }
        }
    }

    private fun SubscriptionCounts.move(channel: SubscribedChannel, by: Int) = SubscriptionCounts(
        all = (all + by).coerceAtLeast(0),
        new = (new + if (channel.hasNew) by else 0).coerceAtLeast(0),
        live = (live + if (channel.isLive) by else 0).coerceAtLeast(0)
    )

    private companion object {
        /** The page size the repository asks for. */
        const val PAGE = 24
        const val MAX_SEARCH = 100
        const val TYPING_MS = 300L
    }
}
