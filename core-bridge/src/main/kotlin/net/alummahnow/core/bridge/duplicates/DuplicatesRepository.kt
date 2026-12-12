package net.alummahnow.core.bridge.duplicates

import java.util.UUID

/**
 * Duplicate-management contract interface backed by aun-core (Core #95) in production builds and
 * [DemoDuplicatesRepository] in demo/review-shot flows.
 *
 * Every mutation takes an [idempotencyKey] (1–128 chars) so retries replay safely.
 * Implementations never send the `channelId` HTTP header on duplicate routes.
 */
interface DuplicatesRepository {
    suspend fun listGroups(
        channelId: String? = null,
        confidence: DuplicateConfidence? = null,
        cursor: String? = null,
        limit: Int = DEFAULT_PAGE_LIMIT
    ): DuplicateGroupsPage

    suspend fun getGroup(groupId: String): DuplicateGroup

    suspend fun keepVideo(
        groupId: String,
        revision: String,
        keeperId: String?,
        idempotencyKey: String = newIdempotencyKey()
    ): DuplicateGroup

    suspend fun dismissGroup(
        groupId: String,
        revision: String,
        idempotencyKey: String = newIdempotencyKey()
    )

    suspend fun removeFromGroup(
        groupId: String,
        revision: String,
        keeperId: String,
        removeIds: List<String>,
        idempotencyKey: String = newIdempotencyKey()
    ): DuplicateJob

    suspend fun previewBulkRemove(
        channelId: String? = null,
        idempotencyKey: String = newIdempotencyKey()
    ): DuplicateBulkPreview

    suspend fun bulkRemove(
        previewId: String,
        idempotencyKey: String = newIdempotencyKey()
    ): DuplicateJob

    suspend fun startScan(
        channelId: String? = null,
        idempotencyKey: String = newIdempotencyKey()
    ): DuplicateJob

    suspend fun getJob(jobId: String): DuplicateJob

    /**
     * Polls [job] until it reaches a terminal state using Core's shared poller (`ApiClient.duplicatePollJob`).
     * In-memory and test repositories fall back to [DuplicateJobPoller].
     */
    suspend fun pollJob(job: DuplicateJob): DuplicateJob =
        DuplicateJobPoller(fetchJob = ::getJob).pollUntilTerminal(job)

    suspend fun listTrash(
        channelId: String? = null,
        cursor: String? = null,
        limit: Int = DEFAULT_PAGE_LIMIT
    ): DuplicateTrashPage

    suspend fun restoreFromTrash(
        videoId: String,
        idempotencyKey: String = newIdempotencyKey()
    ): DuplicateJob

    suspend fun listPlaylistEntries(
        collectionType: DuplicatePlaylistCollectionType,
        collectionId: String,
        cursor: String? = null,
        limit: Int = DEFAULT_PAGE_LIMIT
    ): PlaylistDuplicatesPage

    suspend fun removePlaylistEntries(
        collectionType: DuplicatePlaylistCollectionType,
        collectionId: String,
        revision: String,
        groups: List<PlaylistRemoveGroupSelection>,
        idempotencyKey: String = newIdempotencyKey()
    ): DuplicateJob

    /** Signed-in viewer's personal playlists and Watch later (eligible for duplicate cleanup). */
    suspend fun listViewerCollections(): List<ViewerLibraryCollection> = emptyList()

    companion object {
        const val DEFAULT_PAGE_LIMIT = 25
        const val MAX_PAGE_LIMIT = 100
        const val MAX_PLAYLIST_GROUPS = 100
        const val MAX_REMOVALS_PER_ACTION = 100
        const val WATCH_LATER_COLLECTION_ID = "me"

        fun newIdempotencyKey(): String = UUID.randomUUID().toString()
    }
}
