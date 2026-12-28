package net.alummahnow.feature.viewer.engage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.model.CreditedChannel
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.core.bridge.viewer.SubscriptionState
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.noticeFor

/** What is known of the viewer and one channel of a credit; null is "not read yet". */
data class CreditSubscription(val subscribed: Boolean? = null, val subscribers: Long? = null, val busy: Boolean = false)

/**
 * The viewer's subscriptions to the channels of one video. The page's answer says part of it; the rest is read, the
 * owner first and the others only while the button could still say "Subscribed", or once the list is open.
 */
class CreditViewModel(
    private val repository: ViewerRepository?,
    private val userId: String?,
    private val credit: VideoCredit,
    private val isOwn: (String) -> Boolean = { false }
) : ViewModel() {
    private val known = credit.channels.mapNotNull { channel -> channel.id?.let { it to channel } }.toMap()
    private val mutableState = MutableStateFlow(
        known.mapValues { (_, channel) -> CreditSubscription(channel.isSubscribed.takeIf { userId != null }, channel.subscriberCount) }
    )
    val state: StateFlow<Map<String, CreditSubscription>> = mutableState.asStateFlow()
    private val noticeChannel = Channel<ViewerNotice>(Channel.BUFFERED)
    val notices: Flow<ViewerNotice> = noticeChannel.receiveAsFlow()

    init {
        if (userId != null && !credit.madeForKids) {
            viewModelScope.launch {
                for (id in known.keys.filterNot(isOwn)) {
                    if (mutableState.value[id]?.subscribed == null) read(id)
                    if (mutableState.value[id]?.subscribed != true) break
                }
            }
        }
    }

    /** The list is open: every row says its count and its state. */
    fun readAll() {
        if (credit.madeForKids) return
        known.keys.forEach { id ->
            val row = mutableState.value[id]
            val complete = row?.subscribers != null && (userId == null || row.subscribed != null)
            if (!complete) viewModelScope.launch { read(id) }
        }
    }

    private suspend fun read(id: String) {
        val answer = runCatching { repository?.subscription(id) }.onFailure { noticeFor(it, "credit") }.getOrNull() ?: return
        update(id) { if (it.busy) it else it.with(answer) }
    }

    fun toggle(channel: CreditedChannel) {
        val id = channel.id ?: return
        val repo = repository
        if (repo == null || userId == null) {
            noticeChannel.trySend(ViewerNotice.SignInNeeded)
            return
        }
        val before = mutableState.value[id] ?: return
        if (before.busy) return
        val subscribe = before.subscribed != true
        update(id) {
            val count = it.subscribers?.let { n -> (n + if (subscribe) 1 else -1).coerceAtLeast(0) }
            CreditSubscription(subscribe, count, busy = true)
        }
        viewModelScope.launch {
            runCatching { repo.setSubscribed(id, subscribe) }
                .onSuccess { answer -> update(id) { it.with(answer).copy(busy = false) } }
                .onFailure { e ->
                    update(id) { before }
                    noticeChannel.send(noticeFor(e, "subscribe"))
                }
        }
    }

    private fun CreditSubscription.with(answer: SubscriptionState) =
        copy(subscribed = answer.subscribed.takeIf { userId != null }, subscribers = maxOf(answer.subscriberCount, 0))

    private fun update(id: String, change: (CreditSubscription) -> CreditSubscription) =
        mutableState.update { all -> all + (id to change(all[id] ?: CreditSubscription())) }
}

/** One or some is not enough, and the viewer's own channels don't count: there is nothing to subscribe to. */
fun VideoCredit.subscribedToAll(state: Map<String, CreditSubscription>, isOwn: (String) -> Boolean): Boolean {
    val others = channels.filterNot { channel -> channel.id?.let(isOwn) == true }
    return others.isNotEmpty() && others.all { state[it.id]?.subscribed == true }
}
