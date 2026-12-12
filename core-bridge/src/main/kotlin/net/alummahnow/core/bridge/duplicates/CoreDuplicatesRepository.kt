package net.alummahnow.core.bridge.duplicates

import java.io.IOException
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.alummahnow.core.ApiClientInterface
import net.alummahnow.core.AunException
import net.alummahnow.core.BulkPreview
import net.alummahnow.core.CollectionType
import net.alummahnow.core.Confidence
import net.alummahnow.core.DuplicateGroupsQuery
import net.alummahnow.core.DuplicateJob as CoreDuplicateJob
import net.alummahnow.core.DuplicatePageQuery
import net.alummahnow.core.DuplicateVisibility as CoreDuplicateVisibility
import net.alummahnow.core.Group
import net.alummahnow.core.GroupChannel
import net.alummahnow.core.GroupSummary
import net.alummahnow.core.GroupsPage
import net.alummahnow.core.JobError
import net.alummahnow.core.JobKind
import net.alummahnow.core.JobStatus
import net.alummahnow.core.Match
import net.alummahnow.core.PlaylistEntry
import net.alummahnow.core.PlaylistGroup
import net.alummahnow.core.PlaylistGroupsPage
import net.alummahnow.core.PlaylistQuery
import net.alummahnow.core.PlaylistRemoval
import net.alummahnow.core.Signal
import net.alummahnow.core.TrashItem
import net.alummahnow.core.TrashPage
import net.alummahnow.core.VideoFormat
import net.alummahnow.core.VideoPlaylist
import net.alummahnow.core.VideoPreview
import net.alummahnow.core.VideoSummary
import net.alummahnow.core.bridge.CoreError

/** Narrow slice of Core's [ApiClientInterface] used by [CoreDuplicatesRepository], allowing pure JVM tests. */
internal interface CoreDuplicatesApi {
    suspend fun duplicateGroups(query: DuplicateGroupsQuery): GroupsPage
    suspend fun duplicateGroup(groupId: String): Group
    suspend fun duplicateKeep(groupId: String, revision: String, keeperId: String?, key: String): Group
    suspend fun duplicateDismiss(groupId: String, revision: String, key: String)
    suspend fun duplicateRemove(
        groupId: String,
        revision: String,
        keeperId: String,
        removeIds: List<String>,
        key: String
    ): CoreDuplicateJob

    suspend fun duplicateBulkPreview(channelId: String?, key: String): BulkPreview
    suspend fun duplicateBulkRemove(previewId: String, key: String): CoreDuplicateJob
    suspend fun duplicateScan(channelId: String?, key: String): CoreDuplicateJob
    suspend fun duplicateJob(jobId: String): CoreDuplicateJob
    suspend fun duplicatePollJob(job: CoreDuplicateJob): CoreDuplicateJob
    suspend fun duplicateTrash(channelId: String?, query: DuplicatePageQuery): TrashPage
    suspend fun duplicateRestore(videoId: String, key: String): CoreDuplicateJob
    suspend fun duplicatePlaylistEntries(
        collectionType: CollectionType,
        collectionId: String,
        query: DuplicatePageQuery
    ): PlaylistGroupsPage

    suspend fun duplicatePlaylistRemove(
        collectionType: CollectionType,
        collectionId: String,
        revision: String,
        groups: List<PlaylistRemoval>,
        key: String
    ): CoreDuplicateJob

    suspend fun playlistsList(query: PlaylistQuery): net.alummahnow.core.PlaylistPage
}

private fun ApiClientInterface.asDuplicatesApi(): CoreDuplicatesApi = object : CoreDuplicatesApi {
    override suspend fun duplicateGroups(query: DuplicateGroupsQuery) = this@asDuplicatesApi.duplicateGroups(query)
    override suspend fun duplicateGroup(groupId: String) = this@asDuplicatesApi.duplicateGroup(groupId)
    override suspend fun duplicateKeep(groupId: String, revision: String, keeperId: String?, key: String) =
        this@asDuplicatesApi.duplicateKeep(groupId, revision, keeperId, key)
    override suspend fun duplicateDismiss(groupId: String, revision: String, key: String) {
        this@asDuplicatesApi.duplicateDismiss(groupId, revision, key)
    }
    override suspend fun duplicateRemove(
        groupId: String,
        revision: String,
        keeperId: String,
        removeIds: List<String>,
        key: String
    ) = this@asDuplicatesApi.duplicateRemove(groupId, revision, keeperId, removeIds, key)
    override suspend fun duplicateBulkPreview(channelId: String?, key: String) =
        this@asDuplicatesApi.duplicateBulkPreview(channelId, key)
    override suspend fun duplicateBulkRemove(previewId: String, key: String) =
        this@asDuplicatesApi.duplicateBulkRemove(previewId, key)
    override suspend fun duplicateScan(channelId: String?, key: String) =
        this@asDuplicatesApi.duplicateScan(channelId, key)
    override suspend fun duplicateJob(jobId: String) = this@asDuplicatesApi.duplicateJob(jobId)
    override suspend fun duplicatePollJob(job: CoreDuplicateJob) = this@asDuplicatesApi.duplicatePollJob(job)
    override suspend fun duplicateTrash(channelId: String?, query: DuplicatePageQuery) =
        this@asDuplicatesApi.duplicateTrash(channelId, query)
    override suspend fun duplicateRestore(videoId: String, key: String) =
        this@asDuplicatesApi.duplicateRestore(videoId, key)
    override suspend fun duplicatePlaylistEntries(
        collectionType: CollectionType,
        collectionId: String,
        query: DuplicatePageQuery
    ) = this@asDuplicatesApi.duplicatePlaylistEntries(collectionType, collectionId, query)
    override suspend fun duplicatePlaylistRemove(
        collectionType: CollectionType,
        collectionId: String,
        revision: String,
        groups: List<PlaylistRemoval>,
        key: String
    ) = this@asDuplicatesApi.duplicatePlaylistRemove(collectionType, collectionId, revision, groups, key)
    override suspend fun playlistsList(query: PlaylistQuery) = this@asDuplicatesApi.playlistsList(query)
}

internal fun interface CoreDuplicatesApiProvider {
    fun get(): CoreDuplicatesApi
}

/**
 * [DuplicatesRepository] backed by aun-core (`v0.4.0-rc.19+`) UniFFI [ApiClientInterface].
 *
 * Delegates every duplicate endpoint and background job polling (`duplicatePollJob`) directly to Core,
 * and translates Core's structured [AunException.Api] envelope codes to [DuplicateApiException].
 */
class CoreDuplicatesRepository internal constructor(
    private val apiProvider: CoreDuplicatesApiProvider
) : DuplicatesRepository {

    constructor(client: () -> ApiClientInterface) : this(CoreDuplicatesApiProvider { client().asDuplicatesApi() })

    private fun client(): CoreDuplicatesApi = apiProvider.get()

    override suspend fun listGroups(
        channelId: String?,
        confidence: DuplicateConfidence?,
        cursor: String?,
        limit: Int
    ): DuplicateGroupsPage = dupCoreCall {
        val query = DuplicateGroupsQuery(
            channelId = channelId,
            confidence = confidence?.toCore(),
            cursor = cursor,
            limit = limit.coerceIn(1, DuplicatesRepository.MAX_PAGE_LIMIT).toUInt()
        )
        client().duplicateGroups(query).toModel()
    }

    override suspend fun getGroup(groupId: String): DuplicateGroup = dupCoreCall {
        client().duplicateGroup(groupId).toModel()
    }

    override suspend fun keepVideo(
        groupId: String,
        revision: String,
        keeperId: String?,
        idempotencyKey: String
    ): DuplicateGroup = dupCoreCall {
        client().duplicateKeep(groupId, revision, keeperId, idempotencyKey).toModel()
    }

    override suspend fun dismissGroup(
        groupId: String,
        revision: String,
        idempotencyKey: String
    ) {
        dupCoreCall {
            client().duplicateDismiss(groupId, revision, idempotencyKey)
        }
    }

    override suspend fun removeFromGroup(
        groupId: String,
        revision: String,
        keeperId: String,
        removeIds: List<String>,
        idempotencyKey: String
    ): DuplicateJob = dupCoreCall {
        client().duplicateRemove(groupId, revision, keeperId, removeIds, idempotencyKey).toModel()
    }

    override suspend fun previewBulkRemove(
        channelId: String?,
        idempotencyKey: String
    ): DuplicateBulkPreview = dupCoreCall {
        client().duplicateBulkPreview(channelId, idempotencyKey).toModel()
    }

    override suspend fun bulkRemove(
        previewId: String,
        idempotencyKey: String
    ): DuplicateJob = dupCoreCall {
        client().duplicateBulkRemove(previewId, idempotencyKey).toModel()
    }

    override suspend fun startScan(
        channelId: String?,
        idempotencyKey: String
    ): DuplicateJob = dupCoreCall {
        client().duplicateScan(channelId, idempotencyKey).toModel()
    }

    override suspend fun getJob(jobId: String): DuplicateJob = dupCoreCall {
        client().duplicateJob(jobId).toModel()
    }

    override suspend fun pollJob(job: DuplicateJob): DuplicateJob = dupCoreCall {
        client().duplicatePollJob(job.toCore()).toModel()
    }

    override suspend fun listTrash(
        channelId: String?,
        cursor: String?,
        limit: Int
    ): DuplicateTrashPage = dupCoreCall {
        val query = DuplicatePageQuery(
            cursor = cursor,
            limit = limit.coerceIn(1, DuplicatesRepository.MAX_PAGE_LIMIT).toUInt()
        )
        client().duplicateTrash(channelId, query).toModel()
    }

    override suspend fun restoreFromTrash(
        videoId: String,
        idempotencyKey: String
    ): DuplicateJob = dupCoreCall {
        client().duplicateRestore(videoId, idempotencyKey).toModel()
    }

    override suspend fun listPlaylistEntries(
        collectionType: DuplicatePlaylistCollectionType,
        collectionId: String,
        cursor: String?,
        limit: Int
    ): PlaylistDuplicatesPage = dupCoreCall {
        val query = DuplicatePageQuery(
            cursor = cursor,
            limit = limit.coerceIn(1, DuplicatesRepository.MAX_PAGE_LIMIT).toUInt()
        )
        client().duplicatePlaylistEntries(collectionType.toCore(), collectionId, query).toModel()
    }

    override suspend fun removePlaylistEntries(
        collectionType: DuplicatePlaylistCollectionType,
        collectionId: String,
        revision: String,
        groups: List<PlaylistRemoveGroupSelection>,
        idempotencyKey: String
    ): DuplicateJob = dupCoreCall {
        val removals = groups.map { PlaylistRemoval(it.videoId, it.keeperEntryId, it.removeEntryIds) }
        client().duplicatePlaylistRemove(collectionType.toCore(), collectionId, revision, removals, idempotencyKey).toModel()
    }

    override suspend fun listViewerCollections(): List<ViewerLibraryCollection> = dupCoreCall {
        val watchLater = ViewerLibraryCollection(
            id = DuplicatesRepository.WATCH_LATER_COLLECTION_ID,
            type = DuplicatePlaylistCollectionType.WATCH_LATER,
            title = "Watch later",
            titleEn = "Watch later",
            titleAr = "المشاهدة لاحقًا",
            itemCount = null
        )
        val page = client().playlistsList(
            PlaylistQuery(
                limit = DuplicatesRepository.MAX_PAGE_LIMIT.toUInt(),
                mine = true
            )
        )
        val personal = page.data
            .filter { it.channelId.isBlank() }
            .map { pl ->
                ViewerLibraryCollection(
                    id = pl.id,
                    type = DuplicatePlaylistCollectionType.PERSONAL,
                    title = pl.title,
                    titleEn = pl.titleLocalized?.get("en"),
                    titleAr = pl.titleLocalized?.get("ar"),
                    itemCount = pl.videos.size
                )
            }
        listOf(watchLater) + personal
    }

    private suspend inline fun <T> dupCoreCall(crossinline block: suspend () -> T): T =
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (e: AunException) {
                throw mapDuplicateCoreError(e)
            }
        }
}

internal fun mapDuplicateCoreError(e: AunException): Throwable = when (e) {
    is AunException.Api -> DuplicateApiException(
        errorCode = DuplicateErrorCode.from(e.body.code),
        jobId = e.body.jobId,
        retryAfterSeconds = e.body.retryAfter?.toLong(),
        httpStatus = e.status.toInt()
    )
    is AunException.Network -> CoreError.Network(IOException(e.detail))
    is AunException.Offline -> CoreError.Network(IOException("offline"))
    is AunException.Unauthorized -> DuplicateApiException(
        errorCode = codeOr(e.code, DuplicateErrorCode.UNAUTHORIZED),
        httpStatus = HTTP_UNAUTHORIZED
    )
    is AunException.Forbidden -> DuplicateApiException(
        errorCode = codeOr(e.code, DuplicateErrorCode.FORBIDDEN),
        httpStatus = HTTP_FORBIDDEN
    )
    is AunException.NotFound -> DuplicateApiException(
        errorCode = codeOr(e.code, DuplicateErrorCode.NOT_FOUND),
        httpStatus = HTTP_NOT_FOUND
    )
    is AunException.Conflict -> DuplicateApiException(
        errorCode = codeOr(e.code, DuplicateErrorCode.STALE_REVISION),
        httpStatus = HTTP_CONFLICT
    )
    is AunException.RateLimited -> DuplicateApiException(
        errorCode = DuplicateErrorCode.RATE_LIMITED,
        retryAfterSeconds = e.retryAfterMs?.let { (it.toLong() + MS_PER_SECOND - 1) / MS_PER_SECOND },
        httpStatus = HTTP_TOO_MANY
    )
    is AunException.InvalidInput -> DuplicateApiException(
        errorCode = codeOr(e.code, DuplicateErrorCode.INVALID_REQUEST),
        httpStatus = HTTP_BAD_REQUEST
    )
    is AunException.Http -> DuplicateApiException(
        errorCode = DuplicateErrorCode.from(e.code),
        httpStatus = e.status.toInt()
    )
    else -> DuplicateApiException(DuplicateErrorCode.UNKNOWN)
}

private fun codeOr(raw: String?, fallback: DuplicateErrorCode): DuplicateErrorCode =
    DuplicateErrorCode.from(raw).takeIf { it != DuplicateErrorCode.UNKNOWN } ?: fallback

private fun DuplicateConfidence.toCore(): Confidence = when (this) {
    DuplicateConfidence.EXACT -> Confidence.EXACT
    DuplicateConfidence.LIKELY -> Confidence.LIKELY
    DuplicateConfidence.POSSIBLE -> Confidence.POSSIBLE
}

private fun Confidence.toModel(): DuplicateConfidence = when (this) {
    Confidence.EXACT -> DuplicateConfidence.EXACT
    Confidence.LIKELY -> DuplicateConfidence.LIKELY
    Confidence.POSSIBLE, Confidence.UNKNOWN -> DuplicateConfidence.POSSIBLE
}

private fun Signal.toModel(): DuplicateSignal? = when (this) {
    Signal.CONTENT_HASH -> DuplicateSignal.CONTENT_HASH
    Signal.IMPORT_SOURCE -> DuplicateSignal.IMPORT_SOURCE
    Signal.UPLOAD_FINGERPRINT -> DuplicateSignal.UPLOAD_FINGERPRINT
    Signal.TITLE_DURATION -> DuplicateSignal.TITLE_DURATION
    Signal.THUMBNAIL_DURATION -> DuplicateSignal.THUMBNAIL_DURATION
    Signal.KEYFRAME_DURATION -> DuplicateSignal.KEYFRAME_DURATION
    Signal.RENDITION_DURATION -> DuplicateSignal.RENDITION_DURATION
    Signal.UNKNOWN -> null
}

private fun VideoFormat.toModel(): DuplicateFormat = when (this) {
    VideoFormat.SHORT -> DuplicateFormat.SHORT
    VideoFormat.VIDEO, VideoFormat.UNKNOWN -> DuplicateFormat.VIDEO
}

private fun CoreDuplicateVisibility.toModel(): DuplicateVisibility = when (this) {
    CoreDuplicateVisibility.PUBLIC -> DuplicateVisibility.PUBLIC
    CoreDuplicateVisibility.UNLISTED -> DuplicateVisibility.UNLISTED
    CoreDuplicateVisibility.PRIVATE, CoreDuplicateVisibility.UNKNOWN -> DuplicateVisibility.PRIVATE
}

private fun DuplicatePlaylistCollectionType.toCore(): CollectionType = when (this) {
    DuplicatePlaylistCollectionType.CHANNEL -> CollectionType.CHANNEL
    DuplicatePlaylistCollectionType.PERSONAL -> CollectionType.PERSONAL
    DuplicatePlaylistCollectionType.WATCH_LATER -> CollectionType.WATCH_LATER
}

private fun JobKind.toModel(): DuplicateJobKind = when (this) {
    JobKind.SCAN -> DuplicateJobKind.SCAN
    JobKind.REMOVE -> DuplicateJobKind.REMOVE
    JobKind.BULK_REMOVE -> DuplicateJobKind.BULK_REMOVE
    JobKind.PLAYLIST_REMOVE -> DuplicateJobKind.PLAYLIST_REMOVE
    JobKind.RESTORE -> DuplicateJobKind.RESTORE
    JobKind.UNKNOWN -> DuplicateJobKind.SCAN
}

private fun DuplicateJobKind.toCore(): JobKind = when (this) {
    DuplicateJobKind.SCAN -> JobKind.SCAN
    DuplicateJobKind.REMOVE -> JobKind.REMOVE
    DuplicateJobKind.BULK_REMOVE -> JobKind.BULK_REMOVE
    DuplicateJobKind.PLAYLIST_REMOVE -> JobKind.PLAYLIST_REMOVE
    DuplicateJobKind.RESTORE -> JobKind.RESTORE
}

private fun JobStatus.toModel(): DuplicateJobStatus = when (this) {
    JobStatus.QUEUED -> DuplicateJobStatus.QUEUED
    JobStatus.RUNNING -> DuplicateJobStatus.RUNNING
    JobStatus.RETRYING -> DuplicateJobStatus.RETRYING
    JobStatus.SUCCEEDED -> DuplicateJobStatus.SUCCEEDED
    JobStatus.FAILED -> DuplicateJobStatus.FAILED
    JobStatus.CANCELLED, JobStatus.UNKNOWN -> DuplicateJobStatus.CANCELLED
}

private fun DuplicateJobStatus.toCore(): JobStatus = when (this) {
    DuplicateJobStatus.QUEUED -> JobStatus.QUEUED
    DuplicateJobStatus.RUNNING -> JobStatus.RUNNING
    DuplicateJobStatus.RETRYING -> JobStatus.RETRYING
    DuplicateJobStatus.SUCCEEDED -> JobStatus.SUCCEEDED
    DuplicateJobStatus.FAILED -> JobStatus.FAILED
    DuplicateJobStatus.CANCELLED -> JobStatus.CANCELLED
}

private fun VideoPreview.toModel() = DuplicateVideoPreview(
    id = id,
    title = title,
    titleEn = titleEn,
    titleAr = titleAr,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds?.roundToLong()
)

private fun GroupChannel.toModel() = DuplicateChannelRef(
    id = id,
    name = name,
    nameEn = nameEn,
    nameAr = nameAr
)

private fun VideoPlaylist.toModel() = DuplicatePlaylistRef(
    id = id,
    title = title,
    titleEn = titleEn,
    titleAr = titleAr
)

private fun VideoSummary.toModel() = DuplicateVideoSummary(
    id = id,
    title = title,
    titleEn = titleEn,
    titleAr = titleAr,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds?.roundToLong(),
    channelId = channelId,
    channelName = channelName,
    channelNameEn = channelNameEn,
    channelNameAr = channelNameAr,
    format = format.toModel(),
    sizeBytes = sizeBytes?.toLong(),
    views = views.toLong(),
    uploadedAt = uploadedAt,
    publishedAt = publishedAt,
    visibility = visibility.toModel(),
    isDraft = isDraft,
    scheduledPublishAt = scheduledPublishAt,
    hasChapters = hasChapters,
    canRemove = canRemove,
    captionLanguages = captionLanguages,
    playlists = playlists.map { it.toModel() }
)

private fun Match.toModel() = DuplicateMatch(
    leftId = leftId,
    rightId = rightId,
    confidence = confidence.toModel(),
    signals = signals.mapNotNull { it.toModel() }
)

private fun GroupSummary.toModel() = DuplicateGroupSummary(
    id = id,
    revision = revision,
    confidence = confidence.toModel(),
    signals = signals.mapNotNull { it.toModel() },
    suggestedKeeperId = suggestedKeeperId,
    pinnedKeeperId = pinnedKeeperId,
    keeper = keeper.toModel(),
    channels = channels.map { it.toModel() },
    memberCount = memberCount.toInt(),
    crossChannel = crossChannel,
    canRemove = canRemove
)

private fun Group.toModel() = DuplicateGroup(
    id = id,
    revision = revision,
    confidence = confidence.toModel(),
    signals = signals.mapNotNull { it.toModel() },
    suggestedKeeperId = suggestedKeeperId,
    pinnedKeeperId = pinnedKeeperId,
    keeper = keeper.toModel(),
    channels = channels.map { it.toModel() },
    memberCount = memberCount.toInt(),
    crossChannel = crossChannel,
    canRemove = canRemove,
    members = members.map { it.toModel() },
    matches = matches.map { it.toModel() }
)

private fun CoreDuplicateJob.toModel() = DuplicateJob(
    id = id,
    kind = kind.toModel(),
    status = status.toModel(),
    channelId = channelId,
    targetId = targetId,
    createdAt = createdAt,
    startedAt = startedAt,
    finishedAt = finishedAt,
    processed = processed.toInt(),
    total = total?.toInt(),
    attempt = attempt.toInt(),
    error = error?.let { DuplicateJobError(DuplicateErrorCode.from(it.code), it.code) }
)

private fun DuplicateJob.toCore() = CoreDuplicateJob(
    id = id,
    kind = kind.toCore(),
    status = status.toCore(),
    channelId = channelId,
    targetId = targetId,
    createdAt = createdAt,
    startedAt = startedAt,
    finishedAt = finishedAt,
    processed = processed.coerceAtLeast(0).toULong(),
    total = total?.coerceAtLeast(0)?.toULong(),
    attempt = attempt.coerceAtLeast(0).toULong(),
    error = error?.let { JobError(it.rawCode, it.rawCode) }
)

private fun GroupsPage.toModel() = DuplicateGroupsPage(
    items = items.map { it.toModel() },
    nextCursor = nextCursor,
    lastScannedAt = lastScannedAt,
    activeJobs = activeJobs.map { it.toModel() },
    canBulkRemove = canBulkRemove
)

private fun BulkPreview.toModel() = DuplicateBulkPreview(
    previewId = previewId,
    groupCount = groupCount.toInt(),
    videoCount = videoCount.toInt(),
    expiresAt = expiresAt
)

private fun TrashItem.toModel() = DuplicateTrashItem(
    video = video.toModel(),
    keeperId = keeperId,
    keeperTitle = keeperTitle,
    keeperTitleEn = keeperTitleEn,
    keeperTitleAr = keeperTitleAr,
    keeperDeleted = keeperDeleted,
    removedAt = removedAt,
    restorableUntil = restorableUntil,
    canRestore = canRestore
)

private fun TrashPage.toModel() = DuplicateTrashPage(
    items = items.map { it.toModel() },
    nextCursor = nextCursor,
    activeJobs = activeJobs.map { it.toModel() }
)

private fun PlaylistEntry.toModel() = PlaylistDuplicateEntry(
    id = id,
    position = position.toInt(),
    addedAt = addedAt
)

private fun PlaylistGroup.toModel() = PlaylistDuplicateGroup(
    videoId = videoId,
    available = available,
    video = video?.toModel(),
    suggestedKeeperEntryId = suggestedKeeperEntryId,
    entries = entries.map { it.toModel() }
)

private fun PlaylistGroupsPage.toModel() = PlaylistDuplicatesPage(
    items = items.map { it.toModel() },
    revision = revision,
    nextCursor = nextCursor,
    activeJobs = activeJobs.map { it.toModel() }
)

private const val HTTP_BAD_REQUEST = 400
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
private const val HTTP_NOT_FOUND = 404
private const val HTTP_CONFLICT = 409
private const val HTTP_TOO_MANY = 429
private const val MS_PER_SECOND = 1_000L
