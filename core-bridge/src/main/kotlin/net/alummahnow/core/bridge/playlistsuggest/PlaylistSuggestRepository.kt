package net.alummahnow.core.bridge.playlistsuggest

import java.util.UUID

/**
 * Suggested playlists for a channel and suggested videos for its playlist editor (wiki AUN-PLAYLIST-SUGGEST),
 * backed by aun-core ([CorePlaylistSuggestRepository]) and by [DemoPlaylistSuggestRepository] in tests and review shots.
 * Every call needs `playlist.manage` on [channelId]; failures throw [PlaylistSuggestException] or
 * [net.alummahnow.core.bridge.CoreError.Network].
 */
interface PlaylistSuggestRepository {
    suspend fun list(
        channelId: String,
        status: SuggestionStatus = SuggestionStatus.OPEN,
        cursor: String? = null,
        limit: Int = DEFAULT_PAGE_LIMIT
    ): SuggestionsPage

    suspend fun suggestion(id: String, channelId: String): Suggestion

    /** "Not now". Throws [PlaylistSuggestErrorCode.STALE_REVISION] when the group changed since it was shown. */
    suspend fun dismiss(id: String, channelId: String, revision: String, key: String = newActionKey())

    /** "Show again". */
    suspend fun restore(id: String, channelId: String, key: String = newActionKey())

    /** Records that [playlistId] was created from suggestion [id], so it leaves the list. */
    suspend fun accept(id: String, channelId: String, playlistId: String, key: String = newActionKey())

    /** "Find suggestions": queues a scan of the channel's videos. */
    suspend fun scan(channelId: String, key: String = newActionKey()): SuggestJob

    /** Polls [job] (2 s with backoff and jitter, at most 30 s apart) until it settles. */
    suspend fun pollJob(job: SuggestJob, channelId: String): SuggestJob

    /** Up to [limit] videos to add next: from [playlistId]'s series, or seeded by [seed] while creating. */
    suspend fun suggestedVideos(
        channelId: String,
        playlistId: String? = null,
        seed: List<String> = emptyList(),
        limit: Int = DEFAULT_SUGGESTED_VIDEOS
    ): List<SuggestedVideo>

    /** Creates a channel playlist holding [videoIds] in this order (at most [MAX_PLAYLIST_VIDEOS]). */
    suspend fun createPlaylist(
        channelId: String,
        titleEn: String?,
        titleAr: String?,
        visibility: SuggestVisibility,
        videoIds: List<String>
    ): CreatedPlaylist

    /** The ids of the videos already in [playlistId], in order. */
    suspend fun playlistVideoIds(playlistId: String, channelId: String): List<String>

    /** Adds [videoIds] to the end of [playlistId], in this order. */
    suspend fun addToPlaylist(playlistId: String, channelId: String, videoIds: List<String>)

    companion object {
        const val DEFAULT_PAGE_LIMIT = 25
        const val DEFAULT_SUGGESTED_VIDEOS = 12
        const val MAX_SEED = 50
        const val MAX_PLAYLIST_VIDEOS = 1_000

        /** One key per user action; reuse it for every retry of that action. */
        fun newActionKey(): String = UUID.randomUUID().toString()
    }
}
