package net.alummahnow.core.bridge.viewer

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A channel the account is subscribed to. [names]: its name in other languages; [latestVideoAt]: null without a public video. */
data class SubscribedChannel(
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val subscriberCount: Long = 0,
    val handle: String? = null,
    val names: Map<String, String> = emptyMap(),
    val isLive: Boolean = false,
    val hasNew: Boolean = false,
    val latestVideoAt: String? = null
) {
    /** The name in [language], else its own name, else the handle; empty when it has none of them. */
    fun label(language: String): String = names[language]?.takeIf { it.isNotBlank() }
        ?: name.takeIf { it.isNotBlank() }
        ?: handleLabel.orEmpty()

    val handleLabel: String? get() = handle?.removePrefix("@")?.takeIf { it.isNotBlank() }?.let { "@$it" }
}

/**
 * A page of the row on Subscriptions (`GET /api/profile/subscriptions/menu`), in the server's order. [total] counts
 * every subscription, also of channels that can't be shown, so only [hasMore] says whether to read on.
 */
data class SubscriptionRowPage(val channels: List<SubscribedChannel>, val total: Int, val hasMore: Boolean)

enum class SubscriptionSort(val apiValue: String) {
    ACTIVITY("activity"),
    NAME("name"),
    RECENT("recent"),
    OLDEST("oldest")
}

enum class SubscriptionFilter(val apiValue: String) {
    ALL("all"),
    NEW("new"),
    LIVE("live")
}

data class SubscriptionQuery(
    val search: String = "",
    val filter: SubscriptionFilter = SubscriptionFilter.ALL,
    val sort: SubscriptionSort = SubscriptionSort.ACTIVITY
)

/** How many channels each filter has, whatever the search. */
data class SubscriptionCounts(val all: Int, val new: Int, val live: Int)

/** A page of All subscriptions. [total] is what the question matches; [counts] is null from a server without them. */
data class SubscriptionListPage(
    val channels: List<SubscribedChannel>,
    val total: Int,
    val counts: SubscriptionCounts?,
    val hasMore: Boolean
)

/** What an unsubscribe took away, for Undo: who was subscribed ([ME], or one of the account's channels) and the bell. */
data class RemovedSubscription(val identities: List<String> = listOf(ME), val bell: BellLevel? = null) {
    companion object {
        const val ME = "me"
    }
}

/** Something about a subscription changed in this app, on whichever screen. */
sealed interface SubscriptionChange {
    val channelId: String

    data class Subscribed(override val channelId: String) : SubscriptionChange

    data class Unsubscribed(override val channelId: String) : SubscriptionChange

    /** Its page was opened: what came out before is no longer new. */
    data class Visited(override val channelId: String) : SubscriptionChange
}

/** The one place every list of subscribed channels hears about changes from, so that none of them goes stale. */
object SubscriptionChanges {
    private val flow = MutableSharedFlow<SubscriptionChange>(extraBufferCapacity = 16)
    val changes: SharedFlow<SubscriptionChange> = flow.asSharedFlow()

    private val changed = MutableStateFlow(0)

    /** Goes up with every channel that comes or goes: a list of their videos read under another number is out of date. */
    val round: StateFlow<Int> = changed.asStateFlow()

    fun tell(change: SubscriptionChange) {
        if (change !is SubscriptionChange.Visited) changed.update { it + 1 }
        flow.tryEmit(change)
    }
}
