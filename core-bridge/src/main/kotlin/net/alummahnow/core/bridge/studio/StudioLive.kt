package net.alummahnow.core.bridge.studio

/** Where a live stream is in its life, as the server says it. */
enum class LiveStreamStatus(val apiValue: String) {
    SCHEDULED("scheduled"),
    LIVE("live"),
    ENDED("ended"),
    CANCELLED("cancelled");

    companion object {
        fun from(value: String?): LiveStreamStatus = entries.firstOrNull { it.apiValue == value } ?: SCHEDULED
    }
}

/** One of the channel's live streams (`GET /api/live-streams`). Times are ISO 8601. */
data class StudioLiveStream(
    val id: String,
    val title: String,
    val status: LiveStreamStatus,
    val isPrivate: Boolean = false,
    val allowChat: Boolean = true,
    val createdAt: String? = null,
    val scheduledStartAt: String? = null,
    val startedAt: String? = null,
    val endedAt: String? = null,
    val thumbnailUrl: String? = null,
    val views: Long = 0,
    val peakViewers: Long = 0,
    /** The recording can be watched. */
    val hasRecording: Boolean = false,
    /** Null when the server did not say. */
    val tags: List<String>? = null,
    val description: String? = null
)

/** What the creator chooses before a stream starts. */
data class LiveStreamDraft(
    val title: String = "",
    val isPrivate: Boolean = false,
    val allowChat: Boolean = true,
    /** Null until there are any: tags the server did not tell of are never written over. */
    val tags: TagInput? = null,
    /** Null until there is one, as the server leaves it out. */
    val description: String? = null
) {
    constructor(stream: StudioLiveStream) :
        this(stream.title, stream.isPrivate, stream.allowChat, stream.tags?.let(TagInput::of), stream.description)

    /** As it is sent: what is typed in the tag box is a tag, or stays there ([hasTagsLeft]). */
    fun committed(): LiveStreamDraft = copy(tags = tags?.committed())

    /** On a [committed] draft: some of the text can't be a tag. */
    val hasTagsLeft: Boolean get() = tags?.text.orEmpty().isNotEmpty()
}

/** `GET /api/live-streams/:id/state`, which the page reads every few seconds. */
data class StudioLiveState(
    val status: LiveStreamStatus,
    /** Video from the encoder arrives at the server. */
    val isReceiving: Boolean = false,
    /** People watching now; null while nobody can or the count is briefly not there. */
    val viewers: Long? = null,
    val hasRecording: Boolean = false,
    val isChatOpen: Boolean = false,
    val canWriteChat: Boolean = false,
    val pollAfterMs: Long? = null
)

data class LiveChatLine(
    val id: String,
    val authorName: String,
    val authorNameLocalized: Map<String, String> = emptyMap(),
    val text: String
) {
    fun localizedAuthor(language: String): String = authorNameLocalized[language]?.takeIf { it.isNotBlank() } ?: authorName
}

/** [restart]: the message asked after is gone, and [lines] are the latest ones instead. */
data class LiveChatPage(val lines: List<LiveChatLine>, val restart: Boolean = false)

/** Why the server does not let this person go live or write in the chat now. The page has words for each. */
enum class LiveRefusal(val code: String) {
    TERMS("terms_required"),
    ALREADY_LIVE("live_concurrent_limit"),
    NOT_NOW("live_hours_used"),
    BUSY("live_capacity"),
    PROVIDER("live_provider_error"),
    CHANNEL_MOVING("transfer_in_progress"),
    CHANNEL_SUSPENDED("channel_suspended"),
    REMOVED("live_stream_removed"),
    CHAT_TOO_LONG("live_chat_too_long"),
    CHAT_BLOCKED_WORD("live_chat_blocked_word"),
    CHAT_SLOW("live_chat_slow_mode"),
    CHAT_REPEATED("live_chat_duplicate");

    /** Passes by itself: worth asking again without the creator. */
    val isPassing: Boolean get() = this == BUSY || this == PROVIDER

    companion object {
        /** [detail]: aun-core keeps some codes only in the message. */
        fun from(code: String?, detail: String?): LiveRefusal? =
            entries.firstOrNull { it.code == code } ?: entries.firstOrNull { detail?.contains(it.code) == true }
    }
}

/** The channel's live streams as the Studio manages them, from this device's camera ([LiveBroadcastService]) or an encoder. */
interface StudioLiveRepository : LiveBroadcastService {
    /** Newest first. */
    suspend fun liveStreams(channelId: String): List<StudioLiveStream>

    suspend fun liveStream(streamId: String, channelId: String): StudioLiveStream

    suspend fun createLiveStream(channelId: String, draft: LiveStreamDraft): StudioLiveStream

    /** For a stream that has not started. */
    suspend fun updateLiveStream(streamId: String, channelId: String, draft: LiveStreamDraft)

    /** Also ends a stream that is on. */
    suspend fun deleteLiveStream(streamId: String, channelId: String)

    /** Address and key for OBS or another encoder; null when the stream is over. */
    suspend fun encoderIngest(streamId: String, channelId: String): LiveIngest?

    /** "Go live" for a stream an encoder sends. */
    suspend fun startLiveStream(streamId: String, channelId: String)

    suspend fun liveState(streamId: String, channelId: String): StudioLiveState

    /** The latest messages, or those after [afterId], oldest first. */
    suspend fun liveChat(streamId: String, channelId: String, afterId: String? = null): LiveChatPage

    suspend fun sendLiveChat(streamId: String, channelId: String, text: String): LiveChatLine?
}
