package net.alummahnow.core.bridge.playlistsuggest

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.alummahnow.core.ApiClientInterface
import net.alummahnow.core.AunException
import net.alummahnow.core.Playlist
import net.alummahnow.core.PlaylistMetadata
import net.alummahnow.core.PlaylistSuggestJob
import net.alummahnow.core.PlaylistSuggestJobStatus
import net.alummahnow.core.PlaylistSuggestVideoPreview
import net.alummahnow.core.PlaylistSuggestVisibility
import net.alummahnow.core.PlaylistSuggestion
import net.alummahnow.core.PlaylistSuggestionKind
import net.alummahnow.core.PlaylistSuggestionMember
import net.alummahnow.core.PlaylistSuggestionStatus
import net.alummahnow.core.PlaylistSuggestionSummary
import net.alummahnow.core.PlaylistSuggestionsPage
import net.alummahnow.core.PlaylistSuggestionsQuery
import net.alummahnow.core.SuggestedVideo as CoreSuggestedVideo
import net.alummahnow.core.SuggestedVideoReason as CoreSuggestedVideoReason
import net.alummahnow.core.SuggestedVideos
import net.alummahnow.core.SuggestedVideosQuery
import net.alummahnow.core.Visibility
import net.alummahnow.core.bridge.CoreError

/** The slice of Core's [ApiClientInterface] this repository uses, so JVM tests can fake it. */
internal interface CorePlaylistSuggestApi {
    suspend fun playlistSuggestions(query: PlaylistSuggestionsQuery): PlaylistSuggestionsPage
    suspend fun playlistSuggestion(id: String, channelId: String): PlaylistSuggestion
    suspend fun playlistSuggestionDismiss(id: String, channelId: String, revision: String, key: String)
    suspend fun playlistSuggestionRestore(id: String, channelId: String, key: String)
    suspend fun playlistSuggestionAccept(id: String, channelId: String, playlistId: String, key: String)
    suspend fun playlistSuggestScan(channelId: String, key: String): PlaylistSuggestJob
    suspend fun playlistSuggestPollJob(job: PlaylistSuggestJob, channelId: String): PlaylistSuggestJob
    suspend fun suggestedVideos(query: SuggestedVideosQuery): SuggestedVideos
    suspend fun playlistCreateWithVideos(channelId: String, metadata: PlaylistMetadata, videoIds: List<String>): Playlist
    suspend fun playlistFetch(id: String, channelId: String): Playlist
    suspend fun playlistAddVideo(id: String, videoId: String, channelId: String)
}

private fun ApiClientInterface.asPlaylistSuggestApi(): CorePlaylistSuggestApi {
    val c = this
    return object : CorePlaylistSuggestApi {
        override suspend fun playlistSuggestions(query: PlaylistSuggestionsQuery) = c.playlistSuggestions(query)
        override suspend fun playlistSuggestion(id: String, channelId: String) = c.playlistSuggestion(id, channelId)
        override suspend fun playlistSuggestionDismiss(id: String, channelId: String, revision: String, key: String) {
            c.playlistSuggestionDismiss(id, channelId, revision, key)
        }
        override suspend fun playlistSuggestionRestore(id: String, channelId: String, key: String) {
            c.playlistSuggestionRestore(id, channelId, key)
        }
        override suspend fun playlistSuggestionAccept(id: String, channelId: String, playlistId: String, key: String) {
            c.playlistSuggestionAccept(id, channelId, playlistId, key)
        }
        override suspend fun playlistSuggestScan(channelId: String, key: String) = c.playlistSuggestScan(channelId, key)
        override suspend fun playlistSuggestPollJob(job: PlaylistSuggestJob, channelId: String) =
            c.playlistSuggestPollJob(job, channelId)
        override suspend fun suggestedVideos(query: SuggestedVideosQuery) = c.suggestedVideos(query)
        override suspend fun playlistCreateWithVideos(channelId: String, metadata: PlaylistMetadata, videoIds: List<String>) =
            c.playlistCreateWithVideos(channelId, metadata, videoIds)
        override suspend fun playlistFetch(id: String, channelId: String) = c.playlistFetch(id, channelId)
        override suspend fun playlistAddVideo(id: String, videoId: String, channelId: String) {
            c.playlistAddVideo(id, videoId, channelId)
        }
    }
}

internal fun interface CorePlaylistSuggestApiProvider {
    fun get(): CorePlaylistSuggestApi
}

/** [PlaylistSuggestRepository] over aun-core (`v0.4.0-rc.20+`, Core PR #97). */
class CorePlaylistSuggestRepository internal constructor(
    private val apiProvider: CorePlaylistSuggestApiProvider
) : PlaylistSuggestRepository {

    constructor(client: () -> ApiClientInterface) : this(CorePlaylistSuggestApiProvider { client().asPlaylistSuggestApi() })

    private fun api(): CorePlaylistSuggestApi = apiProvider.get()

    override suspend fun list(channelId: String, status: SuggestionStatus, cursor: String?, limit: Int): SuggestionsPage =
        coreCall {
            api().playlistSuggestions(
                PlaylistSuggestionsQuery(
                    channelId = channelId,
                    status = when (status) {
                        SuggestionStatus.OPEN -> PlaylistSuggestionStatus.OPEN
                        SuggestionStatus.DISMISSED -> PlaylistSuggestionStatus.DISMISSED
                    },
                    cursor = cursor,
                    limit = limit.coerceIn(1, MAX_PAGE_LIMIT).toUInt()
                )
            ).toModel()
        }

    override suspend fun suggestion(id: String, channelId: String): Suggestion =
        coreCall { api().playlistSuggestion(id, channelId).toModel() }

    override suspend fun dismiss(id: String, channelId: String, revision: String, key: String) =
        coreCall { api().playlistSuggestionDismiss(id, channelId, revision, key) }

    override suspend fun restore(id: String, channelId: String, key: String) =
        coreCall { api().playlistSuggestionRestore(id, channelId, key) }

    override suspend fun accept(id: String, channelId: String, playlistId: String, key: String) =
        coreCall { api().playlistSuggestionAccept(id, channelId, playlistId, key) }

    override suspend fun scan(channelId: String, key: String): SuggestJob =
        coreCall { api().playlistSuggestScan(channelId, key).toModel() }

    override suspend fun pollJob(job: SuggestJob, channelId: String): SuggestJob =
        coreCall { api().playlistSuggestPollJob(job.toCore(), channelId).toModel() }

    override suspend fun suggestedVideos(
        channelId: String,
        playlistId: String?,
        seed: List<String>,
        limit: Int
    ): List<SuggestedVideo> = coreCall {
        api().suggestedVideos(
            SuggestedVideosQuery(
                channelId = channelId,
                playlistId = playlistId,
                seed = seed.take(PlaylistSuggestRepository.MAX_SEED),
                limit = limit.coerceIn(1, MAX_SUGGESTED_VIDEOS).toUInt()
            )
        ).items.map { it.toModel() }
    }

    override suspend fun createPlaylist(
        channelId: String,
        titleEn: String?,
        titleAr: String?,
        visibility: SuggestVisibility,
        videoIds: List<String>
    ): CreatedPlaylist = coreCall {
        val en = titleEn?.trim()?.takeIf { it.isNotEmpty() }
        val ar = titleAr?.trim()?.takeIf { it.isNotEmpty() }
        val localized = buildMap {
            en?.let { put("en", it) }
            ar?.let { put("ar", it) }
        }
        val metadata = PlaylistMetadata(
            title = en ?: ar,
            titleLocalized = localized.ifEmpty { null },
            visibility = when (visibility) {
                SuggestVisibility.UNLISTED -> Visibility.UNLISTED
                SuggestVisibility.PRIVATE -> Visibility.PRIVATE
                else -> Visibility.PUBLIC
            }
        )
        val playlist = api().playlistCreateWithVideos(channelId, metadata, videoIds.take(PlaylistSuggestRepository.MAX_PLAYLIST_VIDEOS))
        CreatedPlaylist(playlist.id, playlist.title)
    }

    override suspend fun playlistVideoIds(playlistId: String, channelId: String): List<String> =
        coreCall { api().playlistFetch(playlistId, channelId).videos }

    override suspend fun addToPlaylist(playlistId: String, channelId: String, videoIds: List<String>) = coreCall {
        videoIds.forEach { api().playlistAddVideo(playlistId, it, channelId) }
    }

    private suspend inline fun <T> coreCall(crossinline block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: AunException) {
            throw mapPlaylistSuggestError(e)
        }
    }

    private companion object {
        const val MAX_PAGE_LIMIT = 50
        const val MAX_SUGGESTED_VIDEOS = 24
    }
}

internal fun mapPlaylistSuggestError(e: AunException): Throwable = when (e) {
    is AunException.Api -> PlaylistSuggestException(PlaylistSuggestErrorCode.from(e.body.code), e.status.toInt())
    is AunException.Network -> CoreError.Network(IOException(e.detail))
    is AunException.Offline -> CoreError.Network(IOException("offline"))
    is AunException.Unauthorized -> PlaylistSuggestException(codeOr(e.code, PlaylistSuggestErrorCode.UNAUTHORIZED), 401)
    is AunException.Forbidden -> PlaylistSuggestException(codeOr(e.code, PlaylistSuggestErrorCode.FORBIDDEN), 403)
    is AunException.NotFound -> PlaylistSuggestException(codeOr(e.code, PlaylistSuggestErrorCode.NOT_FOUND), 404)
    is AunException.Conflict -> PlaylistSuggestException(codeOr(e.code, PlaylistSuggestErrorCode.STALE_REVISION), 409)
    is AunException.RateLimited -> PlaylistSuggestException(PlaylistSuggestErrorCode.RATE_LIMITED, 429)
    is AunException.InvalidInput -> PlaylistSuggestException(codeOr(e.code, PlaylistSuggestErrorCode.INVALID_REQUEST), 400)
    is AunException.Http -> PlaylistSuggestException(PlaylistSuggestErrorCode.from(e.code), e.status.toInt())
    else -> PlaylistSuggestException(PlaylistSuggestErrorCode.UNKNOWN)
}

private fun codeOr(raw: String?, fallback: PlaylistSuggestErrorCode): PlaylistSuggestErrorCode =
    PlaylistSuggestErrorCode.from(raw).takeIf { it != PlaylistSuggestErrorCode.UNKNOWN } ?: fallback

private fun PlaylistSuggestVideoPreview.toModel() = SuggestVideoPreview(id, title, titleEn, titleAr, thumbnailUrl, durationSeconds)

private fun PlaylistSuggestionKind.toModel() = when (this) {
    PlaylistSuggestionKind.SERIES -> SuggestionKind.SERIES
    PlaylistSuggestionKind.TOPIC -> SuggestionKind.TOPIC
    else -> SuggestionKind.UNKNOWN
}

private fun PlaylistSuggestVisibility.toModel() = when (this) {
    PlaylistSuggestVisibility.PUBLIC -> SuggestVisibility.PUBLIC
    PlaylistSuggestVisibility.UNLISTED -> SuggestVisibility.UNLISTED
    PlaylistSuggestVisibility.PRIVATE -> SuggestVisibility.PRIVATE
    else -> SuggestVisibility.UNKNOWN
}

private fun PlaylistSuggestionMember.toModel() = SuggestionMember(
    preview = SuggestVideoPreview(id, title, titleEn, titleAr, thumbnailUrl, durationSeconds),
    number = number?.toLong(),
    isShort = isShort,
    visibility = visibility.toModel(),
    isDraft = isDraft,
    scheduledPublishAt = scheduledPublishAt,
    playlists = playlists.map { SuggestPlaylistRef(it.id, it.title) }
)

private fun PlaylistSuggestionSummary.toModel() = SuggestionSummary(
    id = id,
    revision = revision,
    kind = kind.toModel(),
    title = title,
    titleEn = titleEn,
    titleAr = titleAr,
    memberCount = memberCount.toLong(),
    numbers = numbers?.let { SuggestionNumbers(it.first.toLong(), it.last.toLong()) },
    previews = previews.map { it.toModel() },
    dismissed = dismissed
)

private fun PlaylistSuggestion.toModel() = Suggestion(
    summary = SuggestionSummary(
        id = id,
        revision = revision,
        kind = kind.toModel(),
        title = title,
        titleEn = titleEn,
        titleAr = titleAr,
        memberCount = memberCount.toLong(),
        numbers = numbers?.let { SuggestionNumbers(it.first.toLong(), it.last.toLong()) },
        previews = previews.map { it.toModel() },
        dismissed = dismissed
    ),
    members = members.map { it.toModel() },
    moreCount = moreCount.toLong()
)

private fun PlaylistSuggestionsPage.toModel() = SuggestionsPage(
    items = items.map { it.toModel() },
    nextCursor = nextCursor,
    lastScannedAt = lastScannedAt,
    activeJob = activeJob?.toModel()
)

private fun PlaylistSuggestJobStatus.toModel() = when (this) {
    PlaylistSuggestJobStatus.QUEUED -> SuggestJobStatus.QUEUED
    PlaylistSuggestJobStatus.RUNNING -> SuggestJobStatus.RUNNING
    PlaylistSuggestJobStatus.RETRYING -> SuggestJobStatus.RETRYING
    PlaylistSuggestJobStatus.SUCCEEDED -> SuggestJobStatus.SUCCEEDED
    PlaylistSuggestJobStatus.FAILED -> SuggestJobStatus.FAILED
    PlaylistSuggestJobStatus.CANCELLED -> SuggestJobStatus.CANCELLED
    else -> SuggestJobStatus.UNKNOWN
}

private fun SuggestJobStatus.toCore() = when (this) {
    SuggestJobStatus.QUEUED -> PlaylistSuggestJobStatus.QUEUED
    SuggestJobStatus.RUNNING -> PlaylistSuggestJobStatus.RUNNING
    SuggestJobStatus.RETRYING -> PlaylistSuggestJobStatus.RETRYING
    SuggestJobStatus.SUCCEEDED -> PlaylistSuggestJobStatus.SUCCEEDED
    SuggestJobStatus.FAILED -> PlaylistSuggestJobStatus.FAILED
    SuggestJobStatus.CANCELLED -> PlaylistSuggestJobStatus.CANCELLED
    SuggestJobStatus.UNKNOWN -> PlaylistSuggestJobStatus.UNKNOWN
}

private fun PlaylistSuggestJob.toModel() = SuggestJob(
    id = id,
    status = status.toModel(),
    createdAt = createdAt,
    finishedAt = finishedAt,
    processed = processed.toLong(),
    errorCode = error?.code
)

private fun SuggestJob.toCore() = PlaylistSuggestJob(
    id = id,
    status = status.toCore(),
    createdAt = createdAt,
    finishedAt = finishedAt,
    processed = processed.coerceAtLeast(0).toULong(),
    error = null
)

private fun CoreSuggestedVideoReason.toModel() = when (this) {
    CoreSuggestedVideoReason.NEXT_IN_SERIES -> SuggestedVideoReason.NEXT_IN_SERIES
    CoreSuggestedVideoReason.MISSING_IN_SERIES -> SuggestedVideoReason.MISSING_IN_SERIES
    CoreSuggestedVideoReason.RELATED -> SuggestedVideoReason.RELATED
    else -> SuggestedVideoReason.UNKNOWN
}

private fun CoreSuggestedVideo.toModel() = SuggestedVideo(
    member = video.toModel(),
    reason = reason.toModel(),
    number = number?.toLong()
)
