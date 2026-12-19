package net.alummahnow.feature.viewer.chat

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
import net.alummahnow.core.bridge.viewer.ChatModeration
import net.alummahnow.core.bridge.viewer.ChatPermissions
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.core.bridge.viewer.ReportTarget
import net.alummahnow.core.bridge.viewer.SentChatMessage
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.noticeFor
import net.alummahnow.feature.viewer.terms.ViewerTermsStore

/**
 * Sending in a live stream's chat, with the website's rules: chat on or off, subscribers only, slow mode (the gap the
 * server enforces between one person's messages, shown as a countdown), 500 characters, and the server's refusals
 * (links, blocked words, the same message twice, a ban). A channel moderator also removes, pins and blocks.
 */
data class ChatState(
    val signedIn: Boolean,
    val permissions: ChatPermissions? = null,
    val loading: Boolean = false,
    val sending: Boolean = false,
    /** Until when (ms, [ChatViewModel]'s clock) the next message has to wait. */
    val waitUntilMs: Long = 0,
    /** A message held until the account accepts the Terms. */
    val pendingTerms: String? = null
) {
    val canModerate: Boolean get() = permissions?.canModerate == true
}

class ChatViewModel(
    private val repository: ViewerRepository?,
    private val streamId: String,
    val userId: String?,
    private val terms: ViewerTermsStore,
    private val clock: () -> Long = System::currentTimeMillis
) : ViewModel() {
    private val mutableState = MutableStateFlow(ChatState(signedIn = repository != null && userId != null))
    val state: StateFlow<ChatState> = mutableState.asStateFlow()
    private val noticeChannel = Channel<ViewerNotice>(Channel.BUFFERED)
    val notices: Flow<ViewerNotice> = noticeChannel.receiveAsFlow()
    private val sentChannel = Channel<SentChatMessage>(Channel.BUFFERED)

    /** Messages the server took, for the chat to show before its next read. */
    val sent: Flow<SentChatMessage> = sentChannel.receiveAsFlow()

    init {
        load()
    }

    fun now(): Long = clock()

    /** The account's rights in this chat; read again when the chat changes (slow mode, subscribers only). */
    fun load() {
        val repo = repository ?: return
        if (userId == null) return
        mutableState.update { it.copy(loading = true) }
        viewModelScope.launch {
            val permissions = runCatching { repo.chatPermissions(streamId) }
                .onFailure { noticeFor(it, "chat_permissions") }
                .getOrNull()
            mutableState.update { it.copy(loading = false, permissions = permissions ?: it.permissions) }
        }
    }

    fun send(text: String): Boolean {
        val repo = repository
        val user = userId
        if (repo == null || user == null) {
            noticeChannel.trySend(ViewerNotice.SignInNeeded)
            return false
        }
        val clean = text.trim().take(ChatPermissions.MAX_LENGTH)
        if (!readyToSend(clean, user)) return false
        mutableState.update { it.copy(sending = true) }
        viewModelScope.launch {
            runCatching { repo.sendChat(streamId, clean) }
                .onSuccess { message ->
                    val gap = mutableState.value.permissions?.minGapMs ?: DEFAULT_GAP_MS
                    mutableState.update { it.copy(sending = false, waitUntilMs = clock() + gap) }
                    sentChannel.send(message)
                }
                .onFailure { e ->
                    val retry = (e as? ViewerRejected)?.retryAfterMs
                    mutableState.update { it.copy(sending = false, waitUntilMs = if (retry != null) clock() + retry else it.waitUntilMs) }
                    noticeChannel.send(chatNotice(e))
                    if ((e as? ViewerRejected)?.code == ViewerRejected.CHAT_SUBSCRIBERS_ONLY) load()
                }
        }
        return true
    }

    /** False when [clean] is not sent now: empty, a send under way, the Terms still to accept, or the gap not over. */
    private fun readyToSend(clean: String, user: String): Boolean {
        val s = mutableState.value
        when {
            clean.isEmpty() || s.sending -> Unit
            !terms.isAccepted(user) -> mutableState.update { it.copy(pendingTerms = clean) }
            clock() < s.waitUntilMs -> noticeChannel.trySend(ViewerNotice.Plain(R.string.viewer_chat_wait))
            else -> return true
        }
        return false
    }

    fun acceptTerms() {
        val user = userId ?: return
        val pending = mutableState.value.pendingTerms ?: return
        terms.accept(user)
        mutableState.update { it.copy(pendingTerms = null) }
        send(pending)
    }

    fun declineTerms() = mutableState.update { it.copy(pendingTerms = null) }

    /** A channel moderator's action on [messageId]; [onDone] updates the chat before its next read. */
    fun moderate(messageId: String, action: ChatModeration, onDone: () -> Unit = {}) {
        val repo = repository ?: return
        if (!mutableState.value.canModerate) return
        viewModelScope.launch {
            runCatching { repo.moderateChat(streamId, messageId, action) }
                .onSuccess {
                    onDone()
                    if (action == ChatModeration.BLOCK_AUTHOR) noticeChannel.send(ViewerNotice.Plain(R.string.viewer_chat_blocked_author))
                }
                .onFailure { e -> noticeChannel.send(chatNotice(e)) }
        }
    }

    /** Removes the viewer's own message: the server lets an author remove what they wrote, as the website does. */
    fun removeOwn(messageId: String, onDone: () -> Unit = {}) {
        val repo = repository ?: return
        if (userId == null) return
        viewModelScope.launch {
            runCatching { repo.moderateChat(streamId, messageId, ChatModeration.REMOVE) }
                .onSuccess {
                    onDone()
                    noticeChannel.send(ViewerNotice.Plain(R.string.viewer_chat_removed_own))
                }
                .onFailure { e -> noticeChannel.send(chatNotice(e)) }
        }
    }

    fun report(messageId: String, reason: ReportReason, details: String?) {
        val repo = repository
        if (repo == null || userId == null) {
            noticeChannel.trySend(ViewerNotice.SignInNeeded)
            return
        }
        viewModelScope.launch {
            runCatching { repo.report(ReportTarget.LIVE_CHAT, messageId, reason, details) }
                .onSuccess { noticeChannel.send(ViewerNotice.Plain(R.string.viewer_report_sent)) }
                .onFailure { e -> noticeChannel.send(noticeFor(e, "chat_report")) }
        }
    }

    private fun chatNotice(e: Throwable): ViewerNotice {
        val code = (e as? ViewerRejected)?.code ?: return noticeFor(e, "chat")
        val text = when (code) {
            ViewerRejected.CHAT_SLOW_MODE, ViewerRejected.RATE_LIMITED -> R.string.viewer_chat_wait
            ViewerRejected.CHAT_DUPLICATE -> R.string.viewer_chat_duplicate
            ViewerRejected.CHAT_TOO_LONG -> R.string.viewer_chat_too_long
            ViewerRejected.CHAT_LINK -> R.string.viewer_chat_link
            ViewerRejected.CHAT_BLOCKED_WORD -> R.string.viewer_chat_blocked_word
            ViewerRejected.CHAT_SUBSCRIBERS_ONLY -> R.string.viewer_chat_subscribers_only
            ViewerRejected.CHAT_CANNOT_BLOCK -> R.string.viewer_chat_cannot_block
            ViewerRejected.FORBIDDEN -> R.string.viewer_chat_cannot_post
            else -> return noticeFor(e, "chat")
        }
        noticeFor(e, "chat")
        return ViewerNotice.Plain(text)
    }

    private companion object {
        const val DEFAULT_GAP_MS = 2_000L
    }
}
