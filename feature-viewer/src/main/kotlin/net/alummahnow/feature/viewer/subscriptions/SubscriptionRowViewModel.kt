package net.alummahnow.feature.viewer.subscriptions

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.core.bridge.viewer.SubscriptionChange
import net.alummahnow.core.bridge.viewer.SubscriptionChanges
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.format.currentLocale
import net.alummahnow.feature.viewer.noticeFor

/** What a list of channels does about its next page. */
enum class NextPage { Idle, Loading, Failed }

/** [total]: every subscription, null until the first answer. */
data class SubscriptionRowState(
    val channels: List<SubscribedChannel> = emptyList(),
    val total: Int? = null,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val hasMore: Boolean = false,
    val next: NextPage = NextPage.Idle
) {
    /** The account has no subscription, for certain. */
    val none: Boolean get() = total == 0

    /** The next page may be asked for by itself: a failed one waits for "Try again" */
    val canLoadMore: Boolean get() = hasMore && !loading && next == NextPage.Idle
}

/** The answer, or null when it failed (logged without content). */
internal suspend fun <T> readSubscriptions(action: String, block: suspend () -> T): T? = try {
    block()
} catch (e: CoreError) {
    noticeFor(e, action)
    null
} catch (e: ViewerRejected) {
    noticeFor(e, action)
    null
}

/** The row of [userId], kept while its screen is there, and read again when the person comes back to it later. */
@Composable
fun rememberSubscriptionRow(viewer: ViewerRepository, userId: String): SubscriptionRowViewModel {
    val row: SubscriptionRowViewModel =
        viewModel(key = "subscription-row-$userId-${System.identityHashCode(viewer)}") { SubscriptionRowViewModel(viewer) }
    LifecycleStartEffect(row) {
        row.returned()
        onStopOrDispose {}
    }
    return row
}

@Composable
fun rememberSubscriptions(viewer: ViewerRepository, userId: String): SubscriptionsViewModel {
    val language = currentLocale().language
    return viewModel(key = "subscriptions-$userId-$language-${System.identityHashCode(viewer)}") {
        SubscriptionsViewModel(viewer, language)
    }
}

/** The channels at the top of Subscriptions: every page of them, kept while it reads again. */
class SubscriptionRowViewModel(
    private val repository: ViewerRepository,
    private val nowMs: () -> Long = { System.nanoTime() / NANOS_IN_MS }
) : ViewModel() {
    private val mutableState = MutableStateFlow(SubscriptionRowState())
    val state: StateFlow<SubscriptionRowState> = mutableState.asStateFlow()
    private var job: Job? = null
    private var page = 1
    private var readAt = 0L

    /** The channel opened last: on a TV, going back returns to it. */
    var opened: String? = null

    /** That channel, when it is still here to return to. */
    val returnTo: String? get() = opened.takeIf { id -> state.value.channels.any { it.id == id } }

    init {
        refresh()
        viewModelScope.launch { SubscriptionChanges.changes.collect(::apply) }
    }

    /** Reads the first page again; what is shown stays until the answer. */
    fun refresh() {
        job?.cancel()
        readAt = nowMs()
        mutableState.update { it.copy(loading = true, failed = false, next = NextPage.Idle) }
        job = viewModelScope.launch {
            val answer = readSubscriptions("subscription_row") { repository.subscriptionRow(1) }
            mutableState.update {
                if (answer == null) {
                    it.copy(loading = false, failed = it.total == null)
                } else {
                    page = 1
                    SubscriptionRowState(answer.channels.distinctBy { c -> c.id }, answer.total, loading = false, hasMore = answer.hasMore)
                }
            }
        }
    }

    /** Back on the screen: read again when the last answer is over a minute old. */
    fun returned() {
        if (nowMs() - readAt > STALE_MS) refresh()
    }

    fun loadMore() {
        val s = mutableState.value
        if (!s.hasMore || s.loading || s.next == NextPage.Loading) return
        mutableState.update { it.copy(next = NextPage.Loading) }
        job = viewModelScope.launch {
            val answer = readSubscriptions("subscription_row_more") { repository.subscriptionRow(page + 1) }
            mutableState.update {
                if (answer == null) {
                    it.copy(next = NextPage.Failed)
                } else {
                    page++
                    // The order can move between two pages: a channel shown already is not shown twice
                    it.copy(
                        channels = (it.channels + answer.channels).distinctBy { c -> c.id },
                        total = answer.total,
                        hasMore = answer.hasMore,
                        next = NextPage.Idle
                    )
                }
            }
        }
    }

    private fun apply(change: SubscriptionChange) {
        when (change) {
            is SubscriptionChange.Visited -> mutableState.update { s ->
                s.copy(channels = s.channels.map { if (it.id == change.channelId) it.copy(hasNew = false) else it })
            }
            is SubscriptionChange.Subscribed -> refresh()
            is SubscriptionChange.Unsubscribed -> {
                mutableState.update { s ->
                    val left = s.channels.filterNot { it.id == change.channelId }
                    s.copy(channels = left, total = if (left.size < s.channels.size) s.total?.minus(1)?.coerceAtLeast(0) else s.total)
                }
                refresh()
            }
        }
    }

    private companion object {
        const val STALE_MS = 60_000L
        const val NANOS_IN_MS = 1_000_000L
    }
}
