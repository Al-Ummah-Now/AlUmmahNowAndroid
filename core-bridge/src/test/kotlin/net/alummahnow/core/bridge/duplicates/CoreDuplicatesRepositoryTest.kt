package net.alummahnow.core.bridge.duplicates

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.ApiErrorAction
import net.alummahnow.core.ApiErrorBody
import net.alummahnow.core.ApiErrorLanguage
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
import net.alummahnow.core.Playlist
import net.alummahnow.core.PlaylistEntry
import net.alummahnow.core.PlaylistGroup
import net.alummahnow.core.PlaylistGroupsPage
import net.alummahnow.core.PlaylistPage
import net.alummahnow.core.PlaylistQuery
import net.alummahnow.core.PlaylistRemoval
import net.alummahnow.core.Signal
import net.alummahnow.core.TrashItem
import net.alummahnow.core.TrashPage
import net.alummahnow.core.VideoFormat
import net.alummahnow.core.VideoPlaylist
import net.alummahnow.core.VideoPreview
import net.alummahnow.core.VideoSummary
import net.alummahnow.core.Visibility
import net.alummahnow.core.bridge.CoreError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreDuplicatesRepositoryTest {

    private val samplePreview = VideoPreview(
        id = "v1",
        title = "Kahf",
        titleEn = "Kahf",
        titleAr = "الكهف",
        thumbnailUrl = "https://cdn.example/t.jpg",
        durationSeconds = 180.6
    )

    private val sampleSummary = VideoSummary(
        id = "v1",
        title = "Kahf",
        titleEn = "Kahf",
        titleAr = "الكهف",
        thumbnailUrl = "https://cdn.example/t.jpg",
        durationSeconds = 180.4,
        channelId = "c1",
        channelName = "Channel",
        channelNameEn = "Channel",
        channelNameAr = "القناة",
        format = VideoFormat.SHORT,
        sizeBytes = 12_345uL,
        views = 99uL,
        uploadedAt = "2026-12-10T10:00:00Z",
        publishedAt = "2026-12-10T11:00:00Z",
        visibility = CoreDuplicateVisibility.PUBLIC,
        isDraft = false,
        scheduledPublishAt = null,
        hasChapters = true,
        canRemove = true,
        captionLanguages = listOf("ar", "en"),
        playlists = listOf(VideoPlaylist("p1", "Series", "Series", "السلسلة"))
    )

    private val sampleJob = CoreDuplicateJob(
        id = "job-1",
        kind = JobKind.REMOVE,
        status = JobStatus.QUEUED,
        channelId = "c1",
        targetId = "g1",
        createdAt = "2026-12-12T10:00:00Z",
        startedAt = null,
        finishedAt = null,
        processed = 0uL,
        total = 2uL,
        attempt = 1uL,
        error = null
    )

    private open class FakeCoreApi : CoreDuplicatesApi {
        var lastGroupsQuery: DuplicateGroupsQuery? = null
        var lastPolledJob: CoreDuplicateJob? = null
        var lastRemovals: List<PlaylistRemoval>? = null
        var playlistsResponse = PlaylistPage(emptyList(), "")

        override suspend fun duplicateGroups(query: DuplicateGroupsQuery): GroupsPage {
            lastGroupsQuery = query
            return GroupsPage(items = emptyList(), nextCursor = null, lastScannedAt = null, activeJobs = emptyList(), canBulkRemove = false)
        }

        override suspend fun duplicateGroup(groupId: String): Group = error("unexpected")
        override suspend fun duplicateKeep(groupId: String, revision: String, keeperId: String?, key: String): Group = error("unexpected")
        override suspend fun duplicateDismiss(groupId: String, revision: String, key: String) = Unit
        override suspend fun duplicateRemove(
            groupId: String,
            revision: String,
            keeperId: String,
            removeIds: List<String>,
            key: String
        ): CoreDuplicateJob = error("unexpected")

        override suspend fun duplicateBulkPreview(channelId: String?, key: String): BulkPreview = error("unexpected")
        override suspend fun duplicateBulkRemove(previewId: String, key: String): CoreDuplicateJob = error("unexpected")
        override suspend fun duplicateScan(channelId: String?, key: String): CoreDuplicateJob = error("unexpected")
        override suspend fun duplicateJob(jobId: String): CoreDuplicateJob = error("unexpected")
        override suspend fun duplicatePollJob(job: CoreDuplicateJob): CoreDuplicateJob {
            lastPolledJob = job
            return job.copy(status = JobStatus.SUCCEEDED, processed = job.total ?: 0uL)
        }

        override suspend fun duplicateTrash(channelId: String?, query: DuplicatePageQuery): TrashPage = error("unexpected")
        override suspend fun duplicateRestore(videoId: String, key: String): CoreDuplicateJob = error("unexpected")
        override suspend fun duplicatePlaylistEntries(
            collectionType: CollectionType,
            collectionId: String,
            query: DuplicatePageQuery
        ): PlaylistGroupsPage = error("unexpected")

        override suspend fun duplicatePlaylistRemove(
            collectionType: CollectionType,
            collectionId: String,
            revision: String,
            groups: List<PlaylistRemoval>,
            key: String
        ): CoreDuplicateJob {
            lastRemovals = groups
            error("unexpected")
        }

        override suspend fun playlistsList(query: PlaylistQuery): PlaylistPage = playlistsResponse
    }

    @Test
    fun mapsGroupsDetailBulkTrashAndPlaylistEntries() = runTest {
        val fake = object : FakeCoreApi() {
            override suspend fun duplicateGroups(query: DuplicateGroupsQuery): GroupsPage {
                lastGroupsQuery = query
                return GroupsPage(
                    items = listOf(
                        GroupSummary(
                            id = "g1",
                            revision = "rev-1",
                            confidence = Confidence.EXACT,
                            signals = listOf(Signal.CONTENT_HASH, Signal.UNKNOWN),
                            suggestedKeeperId = "v1",
                            pinnedKeeperId = null,
                            keeper = samplePreview,
                            channels = listOf(GroupChannel("c1", "Ch", "Ch", "قناة")),
                            memberCount = 2uL,
                            crossChannel = false,
                            canRemove = true
                        )
                    ),
                    nextCursor = "cur-2",
                    lastScannedAt = "2026-12-12T09:00:00Z",
                    activeJobs = listOf(sampleJob),
                    canBulkRemove = true
                )
            }

            override suspend fun duplicateGroup(groupId: String): Group = Group(
                id = groupId,
                revision = "rev-1",
                confidence = Confidence.LIKELY,
                signals = listOf(Signal.TITLE_DURATION),
                suggestedKeeperId = "v1",
                pinnedKeeperId = "v1",
                keeper = samplePreview,
                channels = listOf(GroupChannel("c1", "Ch", "Ch", "قناة")),
                memberCount = 2uL,
                crossChannel = false,
                canRemove = true,
                members = listOf(sampleSummary),
                matches = listOf(Match("v1", "v2", Confidence.LIKELY, listOf(Signal.TITLE_DURATION)))
            )

            override suspend fun duplicateBulkPreview(channelId: String?, key: String): BulkPreview =
                BulkPreview(previewId = "prev-1", groupCount = 3uL, videoCount = 5uL, expiresAt = "2026-12-12T10:30:00Z")

            override suspend fun duplicateTrash(channelId: String?, query: DuplicatePageQuery): TrashPage = TrashPage(
                items = listOf(
                    TrashItem(
                        video = sampleSummary,
                        keeperId = "v0",
                        keeperTitle = "Original",
                        keeperTitleEn = "Original",
                        keeperTitleAr = "الأصلي",
                        keeperDeleted = false,
                        removedAt = "2026-12-11T10:00:00Z",
                        restorableUntil = "2027-01-10T10:00:00Z",
                        canRestore = true
                    )
                ),
                nextCursor = null,
                activeJobs = emptyList()
            )

            override suspend fun duplicatePlaylistEntries(
                collectionType: CollectionType,
                collectionId: String,
                query: DuplicatePageQuery
            ): PlaylistGroupsPage = PlaylistGroupsPage(
                items = listOf(
                    PlaylistGroup(
                        videoId = "v1",
                        available = true,
                        video = samplePreview,
                        suggestedKeeperEntryId = "e1",
                        entries = listOf(
                            PlaylistEntry("e1", 1uL, "2026-12-01T00:00:00Z"),
                            PlaylistEntry("e2", 4uL, null)
                        )
                    )
                ),
                revision = "pl-1",
                nextCursor = null,
                activeJobs = emptyList()
            )

            override suspend fun duplicatePlaylistRemove(
                collectionType: CollectionType,
                collectionId: String,
                revision: String,
                groups: List<PlaylistRemoval>,
                key: String
            ): CoreDuplicateJob {
                lastRemovals = groups
                return sampleJob.copy(kind = JobKind.PLAYLIST_REMOVE)
            }
        }
        val repo = CoreDuplicatesRepository(CoreDuplicatesApiProvider { fake })

        val page = repo.listGroups(channelId = "c1", confidence = DuplicateConfidence.EXACT, limit = 50)
        assertEquals("c1", fake.lastGroupsQuery?.channelId)
        assertEquals(Confidence.EXACT, fake.lastGroupsQuery?.confidence)
        assertEquals(50u, fake.lastGroupsQuery?.limit)
        assertTrue(page.canBulkRemove)
        assertEquals("cur-2", page.nextCursor)
        assertEquals(1, page.items.size)
        assertEquals(listOf(DuplicateSignal.CONTENT_HASH), page.items.single().signals)
        assertEquals(181L, page.items.single().keeper.durationSeconds)

        val detail = repo.getGroup("g1")
        assertEquals(DuplicateFormat.SHORT, detail.members.single().format)
        assertEquals(12_345L, detail.members.single().sizeBytes)
        assertEquals(99L, detail.members.single().views)
        assertEquals("v1", detail.pinnedKeeperId)

        val preview = repo.previewBulkRemove("c1", "key-1")
        assertEquals("prev-1", preview.previewId)
        assertEquals(3, preview.groupCount)
        assertEquals(5, preview.videoCount)

        val trash = repo.listTrash("c1")
        assertEquals(1, trash.items.size)
        assertEquals("Original", trash.items.single().keeperTitle)

        val plPage = repo.listPlaylistEntries(DuplicatePlaylistCollectionType.WATCH_LATER, "me")
        assertEquals("pl-1", plPage.revision)
        assertEquals(4, plPage.items.single().entries[1].position)

        val plJob = repo.removePlaylistEntries(
            DuplicatePlaylistCollectionType.WATCH_LATER,
            "me",
            "pl-1",
            listOf(PlaylistRemoveGroupSelection("v1", "e1", listOf("e2"))),
            "key-pl"
        )
        assertEquals(DuplicateJobKind.PLAYLIST_REMOVE, plJob.kind)
        assertEquals(listOf("e2"), fake.lastRemovals?.single()?.removeEntryIds)
    }

    @Test
    fun pollJobDelegatesToCoreSharedPoller() = runTest {
        val fake = FakeCoreApi()
        val repo = CoreDuplicatesRepository(CoreDuplicatesApiProvider { fake })
        val queued = DuplicateJob(
            id = "job-42",
            kind = DuplicateJobKind.SCAN,
            status = DuplicateJobStatus.QUEUED,
            createdAt = "2026-12-12T10:00:00Z",
            processed = 0,
            total = 4
        )
        val terminal = repo.pollJob(queued)
        assertEquals("job-42", fake.lastPolledJob?.id)
        assertEquals(JobKind.SCAN, fake.lastPolledJob?.kind)
        assertEquals(DuplicateJobStatus.SUCCEEDED, terminal.status)
        assertEquals(4, terminal.processed)
    }

    @Test
    fun listViewerCollectionsIncludesWatchLaterAndPersonalPlaylistsOnly() = runTest {
        val fake = FakeCoreApi().apply {
            playlistsResponse = PlaylistPage(
                data = listOf(
                    Playlist(
                        id = "pl-personal",
                        title = "Evening list",
                        description = null,
                        titleLocalized = mapOf("en" to "Evening list", "ar" to "قائمة المساء"),
                        descriptionLocalized = null,
                        thumbnailUrl = null,
                        userId = "u1",
                        channelId = "",
                        videos = listOf("v1", "v2"),
                        visibility = Visibility.PRIVATE,
                        isUnlisted = false
                    ),
                    Playlist(
                        id = "pl-channel",
                        title = "Channel series",
                        description = null,
                        titleLocalized = null,
                        descriptionLocalized = null,
                        thumbnailUrl = null,
                        userId = "u1",
                        channelId = "c1",
                        videos = listOf("v3"),
                        visibility = Visibility.PUBLIC,
                        isUnlisted = false
                    )
                ),
                cursor = ""
            )
        }
        val repo = CoreDuplicatesRepository(CoreDuplicatesApiProvider { fake })
        val collections = repo.listViewerCollections()
        assertEquals(2, collections.size)
        assertEquals(DuplicatePlaylistCollectionType.WATCH_LATER, collections[0].type)
        assertEquals(DuplicatesRepository.WATCH_LATER_COLLECTION_ID, collections[0].id)
        assertEquals(DuplicatePlaylistCollectionType.PERSONAL, collections[1].type)
        assertEquals("pl-personal", collections[1].id)
        assertEquals("قائمة المساء", collections[1].titleAr)
        assertEquals(2, collections[1].itemCount)
    }

    private fun apiError(
        status: UShort,
        code: String,
        retryAfter: ULong? = null,
        jobId: String? = null,
        feature: String? = null
    ) = AunException.Api(
        status = status,
        body = ApiErrorBody(
            success = false,
            code = code,
            message = "raw server message never surfaced",
            lang = ApiErrorLanguage.EN,
            action = ApiErrorAction.RETRY,
            retryAfter = retryAfter,
            feature = feature,
            reference = null,
            errorJson = null,
            jobId = jobId
        )
    )

    @Test
    fun mapsStructuredApiErrorCodesAndNetworkFailures() {
        val mappedStale = mapDuplicateCoreError(apiError(409u, "stale_revision")) as DuplicateApiException
        assertEquals(DuplicateErrorCode.STALE_REVISION, mappedStale.errorCode)
        assertEquals(409, mappedStale.httpStatus)
        assertNull(mappedStale.jobId)

        val mappedBusy = mapDuplicateCoreError(
            apiError(409u, "job_in_progress", retryAfter = 5uL, jobId = "job-99")
        ) as DuplicateApiException
        assertEquals(DuplicateErrorCode.JOB_IN_PROGRESS, mappedBusy.errorCode)
        assertEquals("job-99", mappedBusy.jobId)
        assertEquals(5L, mappedBusy.retryAfterSeconds)

        val mappedOff = mapDuplicateCoreError(
            apiError(404u, "feature_off", feature = "studioDuplicates")
        ) as DuplicateApiException
        assertEquals(DuplicateErrorCode.FEATURE_OFF, mappedOff.errorCode)

        val failedJob = sampleJob.copy(
            status = JobStatus.FAILED,
            error = JobError("service_unavailable", "raw failure")
        )
        assertFalse(failedJob.status == JobStatus.SUCCEEDED)
        assertTrue(mapDuplicateCoreError(AunException.Offline()) is CoreError.Network)
        assertTrue(mapDuplicateCoreError(AunException.Network("timeout")) is CoreError.Network)
    }
}
