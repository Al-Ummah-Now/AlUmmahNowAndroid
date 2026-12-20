package net.alummahnow.core.bridge.duplicates

import java.time.Instant
import java.time.temporal.ChronoUnit
import net.alummahnow.core.bridge.BuildBrand

/**
 * In-memory fixture implementation of [DuplicatesRepository] matching the `AUN-DUPLICATES` API contract.
 *
 * Used for Compose UI tests, review screenshots, and until Core #95 (`AlUmmahNowCore`) releases its UniFFI binding.
 * Enforces contract semantics: opaque revisions (`stale_revision`), direct pairwise evidence (`ineligible_selection`),
 * bulk preview expiration & zero-match behavior, active job transitions, and Trash/Restore lifecycle.
 */
class DemoDuplicatesRepository(
    initialGroups: List<DuplicateGroup> = defaultGroups(),
    initialTrash: List<DuplicateTrashItem> = defaultTrash(),
    initialPlaylists: Map<Pair<DuplicatePlaylistCollectionType, String>, List<PlaylistDuplicateGroup>> = defaultPlaylistDuplicates(),
    initialViewerCollections: List<ViewerLibraryCollection> = defaultViewerCollections(),
    var canBulkRemove: Boolean = true,
    var featureEnabled: Boolean = true,
    var lastScannedAt: String? = DEFAULT_LAST_SCANNED_AT,
    var now: () -> Instant = { DEFAULT_NOW }
) : DuplicatesRepository {
    private val groups = initialGroups.associateBy { it.id }.toMutableMap()
    private val trash = initialTrash.associateBy { it.video.id }.toMutableMap()
    private val playlists = initialPlaylists.mapValues { (_, list) -> list.toMutableList() }.toMutableMap()
    private val playlistRevisions = initialPlaylists.keys.associateWith { "pl-rev-1" }.toMutableMap()
    private val viewerCollections = initialViewerCollections.toMutableList()
    private val previews = mutableMapOf<String, StoredPreview>()
    private val jobs = mutableMapOf<String, StoredJob>()
    private var seq = 1

    private data class StoredPreview(
        val preview: DuplicateBulkPreview,
        val targets: List<Pair<String, List<String>>>,
        val expiresAt: Instant
    )

    private data class StoredJob(
        val steps: ArrayDeque<DuplicateJob>,
        var current: DuplicateJob
    )

    private fun checkFeature() {
        requireApi(featureEnabled, DuplicateErrorCode.FEATURE_OFF, httpStatus = 404)
    }

    private fun requireApi(condition: Boolean, code: DuplicateErrorCode, httpStatus: Int) {
        if (!condition) throw DuplicateApiException(code, httpStatus = httpStatus)
    }

    private fun requireGroup(groupId: String): DuplicateGroup =
        groups[groupId] ?: throw DuplicateApiException(DuplicateErrorCode.NOT_FOUND, httpStatus = 404)

    override suspend fun listGroups(
        channelId: String?,
        confidence: DuplicateConfidence?,
        cursor: String?,
        limit: Int
    ): DuplicateGroupsPage {
        checkFeature()
        val filtered = groups.values
            .filter { g -> channelId == null || g.channels.any { it.id == channelId } }
            .filter { g -> confidence == null || g.confidence == confidence }
            .sortedWith(compareBy<DuplicateGroup> { it.confidence.ordinal }.thenBy { it.id })
        val summaries = filtered.map { g ->
            DuplicateGroupSummary(
                id = g.id,
                revision = g.revision,
                confidence = g.confidence,
                signals = g.signals,
                suggestedKeeperId = g.suggestedKeeperId,
                pinnedKeeperId = g.pinnedKeeperId,
                keeper = g.keeper,
                channels = g.channels,
                memberCount = g.members.size,
                crossChannel = g.crossChannel,
                canRemove = g.canRemove
            )
        }
        val activeJobs = jobs.values
            .map { it.current }
            .filter { it.status.isActive && (channelId == null || it.channelId == null || it.channelId == channelId) }
        return DuplicateGroupsPage(
            items = summaries,
            nextCursor = null,
            lastScannedAt = lastScannedAt,
            activeJobs = activeJobs,
            canBulkRemove = canBulkRemove
        )
    }

    override suspend fun getGroup(groupId: String): DuplicateGroup {
        checkFeature()
        return groups[groupId] ?: throw DuplicateApiException(DuplicateErrorCode.NOT_FOUND, httpStatus = 404)
    }

    override suspend fun keepVideo(
        groupId: String,
        revision: String,
        keeperId: String?,
        idempotencyKey: String
    ): DuplicateGroup {
        checkFeature()
        val existing = requireGroup(groupId)
        requireApi(!existing.crossChannel, DuplicateErrorCode.FORBIDDEN, httpStatus = 403)
        requireApi(existing.revision == revision, DuplicateErrorCode.STALE_REVISION, httpStatus = 409)
        if (keeperId == existing.pinnedKeeperId) return existing
        requireApi(
            keeperId == null || existing.members.any { it.id == keeperId },
            DuplicateErrorCode.INELIGIBLE_SELECTION,
            httpStatus = 409
        )
        val effectiveId = keeperId ?: existing.suggestedKeeperId
        val keeperMember = existing.members.firstOrNull { it.id == effectiveId }
        val updated = existing.copy(
            revision = nextRev("grp"),
            pinnedKeeperId = keeperId,
            keeper = keeperMember?.preview ?: existing.keeper
        )
        groups[groupId] = updated
        return updated
    }

    override suspend fun dismissGroup(groupId: String, revision: String, idempotencyKey: String) {
        checkFeature()
        val existing = requireGroup(groupId)
        requireApi(existing.revision == revision, DuplicateErrorCode.STALE_REVISION, httpStatus = 409)
        groups.remove(groupId)
    }

    override suspend fun removeFromGroup(
        groupId: String,
        revision: String,
        keeperId: String,
        removeIds: List<String>,
        idempotencyKey: String
    ): DuplicateJob {
        checkFeature()
        val existing = requireGroup(groupId)
        requireApi(!existing.crossChannel && existing.canRemove, DuplicateErrorCode.FORBIDDEN, httpStatus = 403)
        requireApi(existing.revision == revision, DuplicateErrorCode.STALE_REVISION, httpStatus = 409)
        requireApi(
            removeIds.isNotEmpty() && removeIds.distinct().size == removeIds.size && keeperId !in removeIds,
            DuplicateErrorCode.INVALID_REQUEST,
            httpStatus = 400
        )
        val direct = existing.directlyMatchedTo(keeperId)
        requireApi(removeIds.all { it in direct }, DuplicateErrorCode.INELIGIBLE_SELECTION, httpStatus = 409)
        applyRemoval(existing, keeperId, removeIds.toSet())
        return enqueueCompletedJob(
            kind = DuplicateJobKind.REMOVE,
            channelId = existing.channels.firstOrNull()?.id,
            targetId = groupId,
            total = removeIds.size
        )
    }

    override suspend fun previewBulkRemove(channelId: String?, idempotencyKey: String): DuplicateBulkPreview {
        checkFeature()
        if (!canBulkRemove) throw DuplicateApiException(DuplicateErrorCode.FORBIDDEN, httpStatus = 403)
        val exactGroups = groups.values
            .filter { !it.crossChannel && it.canRemove && it.confidence == DuplicateConfidence.EXACT }
            .filter { g -> channelId == null || g.channels.any { it.id == channelId } }
            .sortedBy { it.id }
        val reserved = mutableSetOf<String>()
        val targets = mutableListOf<Pair<String, List<String>>>()
        for (g in exactGroups) {
            val keeper = g.effectiveKeeperId
            val direct = g.directlyMatchedTo(keeper)
            val removable = g.members
                .filter { it.id != keeper && it.canRemove && it.id in direct && it.id !in reserved }
                .map { it.id }
            if (removable.isNotEmpty()) {
                reserved += keeper
                reserved += removable
                targets += g.id to removable
            }
        }
        if (targets.isEmpty()) {
            return DuplicateBulkPreview(previewId = null, groupCount = 0, videoCount = 0, expiresAt = null)
        }
        val id = "prev-${seq++}"
        val expires = now().plus(PREVIEW_TTL_MINUTES, ChronoUnit.MINUTES)
        val preview = DuplicateBulkPreview(
            previewId = id,
            groupCount = targets.size,
            videoCount = targets.sumOf { it.second.size },
            expiresAt = expires.toString()
        )
        previews[id] = StoredPreview(preview, targets, expires)
        return preview
    }

    override suspend fun bulkRemove(previewId: String, idempotencyKey: String): DuplicateJob {
        checkFeature()
        requireApi(canBulkRemove, DuplicateErrorCode.FORBIDDEN, httpStatus = 403)
        val stored = previews.remove(previewId) ?: throw DuplicateApiException(DuplicateErrorCode.NOT_FOUND, httpStatus = 404)
        requireApi(!now().isAfter(stored.expiresAt), DuplicateErrorCode.PREVIEW_EXPIRED, httpStatus = 410)
        var totalRemoved = 0
        for ((groupId, ids) in stored.targets) {
            val g = groups[groupId] ?: continue
            applyRemoval(g, g.effectiveKeeperId, ids.toSet())
            totalRemoved += ids.size
        }
        return enqueueCompletedJob(
            kind = DuplicateJobKind.BULK_REMOVE,
            channelId = null,
            targetId = previewId,
            total = totalRemoved
        )
    }

    override suspend fun startScan(channelId: String?, idempotencyKey: String): DuplicateJob {
        checkFeature()
        lastScannedAt = now().toString()
        return enqueueCompletedJob(
            kind = DuplicateJobKind.SCAN,
            channelId = channelId,
            targetId = channelId,
            total = groups.size
        )
    }

    override suspend fun getJob(jobId: String): DuplicateJob {
        checkFeature()
        val stored = jobs[jobId] ?: throw DuplicateApiException(DuplicateErrorCode.NOT_FOUND, httpStatus = 404)
        val next = stored.steps.removeFirstOrNull()
        if (next != null) stored.current = next
        return stored.current
    }

    override suspend fun listTrash(channelId: String?, cursor: String?, limit: Int): DuplicateTrashPage {
        checkFeature()
        val items = trash.values
            .filter { channelId == null || it.video.channelId == channelId }
            .sortedWith(compareByDescending<DuplicateTrashItem> { it.removedAt }.thenBy { it.video.id })
        val activeJobs = jobs.values
            .map { it.current }
            .filter { it.status.isActive && it.kind == DuplicateJobKind.RESTORE }
        return DuplicateTrashPage(items = items, nextCursor = null, activeJobs = activeJobs)
    }

    override suspend fun restoreFromTrash(videoId: String, idempotencyKey: String): DuplicateJob {
        checkFeature()
        val item = trash[videoId] ?: throw DuplicateApiException(DuplicateErrorCode.NOT_DELETED, httpStatus = 409)
        if (!item.canRestore) throw DuplicateApiException(DuplicateErrorCode.DELETED_BY_ADMIN, httpStatus = 403)
        trash.remove(videoId)
        return enqueueCompletedJob(
            kind = DuplicateJobKind.RESTORE,
            channelId = item.video.channelId,
            targetId = videoId,
            total = 1
        )
    }

    override suspend fun listPlaylistEntries(
        collectionType: DuplicatePlaylistCollectionType,
        collectionId: String,
        cursor: String?,
        limit: Int
    ): PlaylistDuplicatesPage {
        checkFeature()
        val key = collectionType to collectionId
        val items = playlists[key].orEmpty()
            .sortedWith(
                compareBy<PlaylistDuplicateGroup> {
                    it.entries.minOfOrNull { e -> e.position } ?: Int.MAX_VALUE
                }.thenBy { it.videoId }
            )
        val revision = playlistRevisions.getOrPut(key) { "pl-rev-1" }
        val activeJobs = jobs.values
            .map { it.current }
            .filter { it.status.isActive && it.kind == DuplicateJobKind.PLAYLIST_REMOVE && it.targetId == collectionId }
        return PlaylistDuplicatesPage(items = items, revision = revision, nextCursor = null, activeJobs = activeJobs)
    }

    override suspend fun removePlaylistEntries(
        collectionType: DuplicatePlaylistCollectionType,
        collectionId: String,
        revision: String,
        groups: List<PlaylistRemoveGroupSelection>,
        idempotencyKey: String
    ): DuplicateJob {
        checkFeature()
        val key = collectionType to collectionId
        val currentRev = playlistRevisions.getOrPut(key) { "pl-rev-1" }
        requireApi(currentRev == revision, DuplicateErrorCode.STALE_REVISION, httpStatus = 409)
        requireApi(
            groups.isNotEmpty() && groups.size <= DuplicatesRepository.MAX_PLAYLIST_GROUPS,
            DuplicateErrorCode.INVALID_REQUEST,
            httpStatus = 400
        )
        val list = playlists.getOrPut(key) { mutableListOf() }
        var removedCount = 0
        for (sel in groups) {
            requireApi(
                sel.removeEntryIds.isNotEmpty() && sel.keeperEntryId !in sel.removeEntryIds,
                DuplicateErrorCode.INVALID_REQUEST,
                httpStatus = 400
            )
            val idx = list.indexOfFirst { it.videoId == sel.videoId }
            requireApi(idx >= 0, DuplicateErrorCode.INELIGIBLE_SELECTION, httpStatus = 409)
            val existing = list[idx]
            val remaining = existing.entries.filterNot { it.id in sel.removeEntryIds }
            requireApi(
                remaining.any { it.id == sel.keeperEntryId },
                DuplicateErrorCode.INELIGIBLE_SELECTION,
                httpStatus = 409
            )
            removedCount += existing.entries.size - remaining.size
            if (remaining.size <= 1) {
                list.removeAt(idx)
            } else {
                list[idx] = existing.copy(entries = remaining, suggestedKeeperEntryId = remaining.first().id)
            }
        }
        playlistRevisions[key] = nextRev("pl-rev")
        return enqueueCompletedJob(
            kind = DuplicateJobKind.PLAYLIST_REMOVE,
            channelId = null,
            targetId = collectionId,
            total = removedCount
        )
    }

    override suspend fun listViewerCollections(): List<ViewerLibraryCollection> {
        checkFeature()
        return viewerCollections.toList()
    }

    private fun applyRemoval(group: DuplicateGroup, keeperId: String, removeIds: Set<String>) {
        val keeper = group.members.firstOrNull { it.id == keeperId }
        val removedMembers = group.members.filter { it.id in removeIds }
        val ts = now()
        val restorable = ts.plus(RETENTION_DAYS, ChronoUnit.DAYS).toString()
        removedMembers.forEach { member ->
            trash[member.id] = DuplicateTrashItem(
                video = member,
                keeperId = keeperId,
                keeperTitle = keeper?.title,
                keeperTitleEn = keeper?.titleEn,
                keeperTitleAr = keeper?.titleAr,
                keeperDeleted = false,
                removedAt = ts.toString(),
                restorableUntil = restorable,
                canRestore = true
            )
        }
        val surviving = group.members.filterNot { it.id in removeIds }
        if (surviving.size <= 1) {
            groups.remove(group.id)
        } else {
            val survivingIds = surviving.map { it.id }.toSet()
            groups[group.id] = group.copy(
                revision = nextRev("grp"),
                memberCount = surviving.size,
                members = surviving,
                matches = group.matches.filter { it.leftId in survivingIds && it.rightId in survivingIds }
            )
        }
    }

    private fun enqueueCompletedJob(
        kind: DuplicateJobKind,
        channelId: String?,
        targetId: String?,
        total: Int
    ): DuplicateJob {
        val id = "job-${seq++}"
        val ts = now().toString()
        val queued = DuplicateJob(
            id = id,
            kind = kind,
            status = DuplicateJobStatus.QUEUED,
            channelId = channelId,
            targetId = targetId,
            createdAt = ts,
            processed = 0,
            total = total
        )
        val running = queued.copy(status = DuplicateJobStatus.RUNNING, startedAt = ts, processed = (total / 2).coerceAtLeast(0))
        val succeeded = running.copy(status = DuplicateJobStatus.SUCCEEDED, finishedAt = ts, processed = total)
        jobs[id] = StoredJob(ArrayDeque(listOf(running, succeeded)), queued)
        return queued
    }

    private fun nextRev(prefix: String): String = "$prefix-${++seq}"

    companion object {
        private const val PREVIEW_TTL_MINUTES = 10L
        private const val RETENTION_DAYS = 30L
        private const val DEFAULT_LAST_SCANNED_AT = "2026-12-12T10:15:00Z"
        private val DEFAULT_NOW: Instant = Instant.parse("2026-12-12T10:23:00Z")
        private const val THUMBS = "fixture:thumbs/"

        fun defaultGroups(): List<DuplicateGroup> {
            val ch = DuplicateChannelRef("c1", BuildBrand.name.en, BuildBrand.name.en, BuildBrand.name.ar)
            return listOf(exactDemoGroup(ch), likelyDemoGroup(ch), possibleDemoGroup(ch))
        }

        private fun exactDemoGroup(ch: DuplicateChannelRef): DuplicateGroup {
            val plQuran = DuplicatePlaylistRef("p2", "Quran recitations", "Quran recitations", "تلاوات قرآنية")
            val kahfMain = DuplicateVideoSummary(
                id = "v4", title = "Surat Al-Kahf recitation",
                titleEn = "Surat Al-Kahf recitation", titleAr = "تلاوة سورة الكهف",
                thumbnailUrl = "${THUMBS}kahf.jpg", durationSeconds = 2_710,
                channelId = ch.id, channelName = ch.name, channelNameEn = ch.nameEn, channelNameAr = ch.nameAr,
                sizeBytes = 148_400_000, views = 8_020,
                uploadedAt = "2026-09-07T10:00:00Z", publishedAt = "2026-09-07T10:00:00Z",
                visibility = DuplicateVisibility.PUBLIC, hasChapters = true,
                captionLanguages = listOf("ar", "en"), playlists = listOf(plQuran)
            )
            val kahfCopy = kahfMain.copy(
                id = "v4-dup", title = "Surat Al-Kahf recitation (reupload)",
                titleEn = "Surat Al-Kahf recitation (reupload)", titleAr = "تلاوة سورة الكهف (إعادة رفع)",
                views = 42, uploadedAt = "2026-09-09T14:20:00Z", publishedAt = "2026-09-09T14:20:00Z",
                hasChapters = false, captionLanguages = emptyList(), playlists = emptyList()
            )
            val kahfCopy2 = kahfMain.copy(
                id = "v4-dup2", title = "Surat Al-Kahf recitation backup",
                titleEn = "Surat Al-Kahf recitation backup", titleAr = "تلاوة سورة الكهف نسخة احتياطية",
                views = 0, uploadedAt = "2026-09-10T08:15:00Z", publishedAt = null,
                visibility = DuplicateVisibility.PRIVATE,
                hasChapters = false, captionLanguages = emptyList(), playlists = emptyList()
            )
            return DuplicateGroup(
                id = "grp-exact-1", revision = "rev-e1",
                confidence = DuplicateConfidence.EXACT, signals = listOf(DuplicateSignal.CONTENT_HASH),
                suggestedKeeperId = kahfMain.id, keeper = kahfMain.preview,
                channels = listOf(ch), memberCount = 3,
                members = listOf(kahfMain, kahfCopy, kahfCopy2),
                matches = listOf(
                    DuplicateMatch(kahfMain.id, kahfCopy.id, DuplicateConfidence.EXACT, listOf(DuplicateSignal.CONTENT_HASH)),
                    DuplicateMatch(kahfMain.id, kahfCopy2.id, DuplicateConfidence.EXACT, listOf(DuplicateSignal.CONTENT_HASH))
                )
            )
        }

        private fun likelyDemoGroup(ch: DuplicateChannelRef): DuplicateGroup {
            val plTafsir = DuplicatePlaylistRef("p1", "Tafsir series", "Tafsir series", "سلسلة التفسير")
            val tafsirMain = DuplicateVideoSummary(
                id = "v1",
                title = "Introduction to Tafsir",
                titleEn = "Introduction to Tafsir",
                titleAr = "مقدمة في التفسير",
                thumbnailUrl = "${THUMBS}tafsir.jpg",
                durationSeconds = 1_830,
                channelId = ch.id,
                channelName = ch.name,
                channelNameEn = ch.nameEn,
                channelNameAr = ch.nameAr,
                sizeBytes = 86_200_000,
                views = 1_870,
                uploadedAt = "2026-09-06T10:00:00Z",
                publishedAt = "2026-09-06T10:00:00Z",
                visibility = DuplicateVisibility.PUBLIC,
                captionLanguages = listOf("ar"),
                playlists = listOf(plTafsir)
            )
            val tafsirNear = tafsirMain.copy(
                id = "v1-near",
                title = "Introduction to Tafsir - Part 1",
                titleEn = "Introduction to Tafsir - Part 1",
                titleAr = "مقدمة في التفسير - الجزء الأول",
                sizeBytes = null,
                views = 215,
                uploadedAt = "2026-09-08T11:30:00Z",
                publishedAt = "2026-09-08T11:30:00Z",
                captionLanguages = emptyList()
            )
            return DuplicateGroup(
                id = "grp-likely-1",
                revision = "rev-l1",
                confidence = DuplicateConfidence.LIKELY,
                signals = listOf(DuplicateSignal.TITLE_DURATION),
                suggestedKeeperId = tafsirMain.id,
                keeper = tafsirMain.preview,
                channels = listOf(ch),
                memberCount = 2,
                members = listOf(tafsirMain, tafsirNear),
                matches = listOf(
                    DuplicateMatch(tafsirMain.id, tafsirNear.id, DuplicateConfidence.LIKELY, listOf(DuplicateSignal.TITLE_DURATION))
                )
            )
        }

        private fun possibleDemoGroup(ch: DuplicateChannelRef): DuplicateGroup {
            val fiqhMain = DuplicateVideoSummary(
                id = "v3",
                title = "Fiqh of Prayer",
                titleEn = "Fiqh of Prayer",
                titleAr = "فقه الصلاة",
                thumbnailUrl = "${THUMBS}fiqh.jpg",
                durationSeconds = 3_725,
                channelId = ch.id,
                channelName = ch.name,
                channelNameEn = ch.nameEn,
                channelNameAr = ch.nameAr,
                sizeBytes = 210_000_000,
                views = 2_460,
                uploadedAt = "2026-09-04T10:00:00Z",
                publishedAt = "2026-09-04T10:00:00Z",
                visibility = DuplicateVisibility.PUBLIC,
                captionLanguages = listOf("ar", "en"),
                playlists = emptyList()
            )
            val fiqhPossible = fiqhMain.copy(
                id = "v3-poss",
                title = "Prayer rulings overview",
                titleEn = "Prayer rulings overview",
                titleAr = "نظرة على أحكام الصلاة",
                durationSeconds = 3_726,
                sizeBytes = 195_000_000,
                views = 310,
                uploadedAt = "2026-09-12T09:00:00Z",
                publishedAt = "2026-09-12T09:00:00Z",
                captionLanguages = emptyList()
            )
            return DuplicateGroup(
                id = "grp-possible-1",
                revision = "rev-p1",
                confidence = DuplicateConfidence.POSSIBLE,
                signals = listOf(DuplicateSignal.THUMBNAIL_DURATION),
                suggestedKeeperId = fiqhMain.id,
                keeper = fiqhMain.preview,
                channels = listOf(ch),
                memberCount = 2,
                members = listOf(fiqhMain, fiqhPossible),
                matches = listOf(
                    DuplicateMatch(
                        fiqhMain.id,
                        fiqhPossible.id,
                        DuplicateConfidence.POSSIBLE,
                        listOf(DuplicateSignal.THUMBNAIL_DURATION)
                    )
                )
            )
        }

        fun defaultTrash(): List<DuplicateTrashItem> {
            val ch = DuplicateChannelRef("c1", BuildBrand.name.en, BuildBrand.name.en, BuildBrand.name.ar)
            val removed = DuplicateVideoSummary(
                id = "v5-dup",
                title = "Friday khutbah: patience (copy)",
                titleEn = "Friday khutbah: patience (copy)",
                titleAr = "خطبة الجمعة: الصبر (نسخة)",
                thumbnailUrl = "${THUMBS}khutbah.jpg",
                durationSeconds = 1_260,
                channelId = "c1",
                channelName = ch.name,
                channelNameEn = ch.nameEn,
                channelNameAr = ch.nameAr,
                sizeBytes = 74_500_000,
                views = 18,
                uploadedAt = "2026-09-05T14:00:00Z",
                publishedAt = "2026-09-05T14:00:00Z"
            )
            return listOf(
                DuplicateTrashItem(
                    video = removed,
                    keeperId = "v5",
                    keeperTitle = "Friday khutbah: patience",
                    keeperTitleEn = "Friday khutbah: patience",
                    keeperTitleAr = "خطبة الجمعة: الصبر",
                    keeperDeleted = false,
                    removedAt = "2026-12-10T12:00:00Z",
                    restorableUntil = "2027-01-09T12:00:00Z",
                    canRestore = true
                )
            )
        }

        fun defaultPlaylistDuplicates(): Map<Pair<DuplicatePlaylistCollectionType, String>, List<PlaylistDuplicateGroup>> {
            val kahf = DuplicateVideoPreview(
                id = "v4",
                title = "Surat Al-Kahf recitation",
                titleEn = "Surat Al-Kahf recitation",
                titleAr = "تلاوة سورة الكهف",
                thumbnailUrl = "${THUMBS}kahf.jpg",
                durationSeconds = 2_710
            )
            val tafsir = DuplicateVideoPreview(
                id = "v1",
                title = "Introduction to Tafsir",
                titleEn = "Introduction to Tafsir",
                titleAr = "مقدمة في التفسير",
                thumbnailUrl = "${THUMBS}tafsir.jpg",
                durationSeconds = 1_830
            )
            val repeatedKahf = PlaylistDuplicateGroup(
                videoId = kahf.id,
                available = true,
                video = kahf,
                suggestedKeeperEntryId = "e-1",
                entries = listOf(
                    PlaylistDuplicateEntry("e-1", position = 2, addedAt = "2026-09-08T10:00:00Z"),
                    PlaylistDuplicateEntry("e-2", position = 7, addedAt = "2026-09-12T15:30:00Z")
                )
            )
            val repeatedTafsir = PlaylistDuplicateGroup(
                videoId = tafsir.id,
                available = true,
                video = tafsir,
                suggestedKeeperEntryId = "e-3",
                entries = listOf(
                    PlaylistDuplicateEntry("e-3", position = 1, addedAt = "2026-09-06T12:00:00Z"),
                    PlaylistDuplicateEntry("e-4", position = 5, addedAt = null)
                )
            )
            val unavailableGroup = PlaylistDuplicateGroup(
                videoId = "v-private-9",
                available = false,
                video = null,
                suggestedKeeperEntryId = "e-5",
                entries = listOf(
                    PlaylistDuplicateEntry("e-5", position = 3, addedAt = null),
                    PlaylistDuplicateEntry("e-6", position = 8, addedAt = null)
                )
            )
            return mapOf(
                (DuplicatePlaylistCollectionType.CHANNEL to "p1") to listOf(repeatedTafsir, repeatedKahf),
                (DuplicatePlaylistCollectionType.PERSONAL to "personal-1") to listOf(repeatedKahf, unavailableGroup),
                (DuplicatePlaylistCollectionType.WATCH_LATER to DuplicatesRepository.WATCH_LATER_COLLECTION_ID) to listOf(repeatedTafsir)
            )
        }

        fun defaultViewerCollections(): List<ViewerLibraryCollection> = listOf(
            ViewerLibraryCollection(
                id = DuplicatesRepository.WATCH_LATER_COLLECTION_ID,
                type = DuplicatePlaylistCollectionType.WATCH_LATER,
                title = "Watch later",
                titleEn = "Watch later",
                titleAr = "المشاهدة لاحقًا",
                itemCount = 6
            ),
            ViewerLibraryCollection(
                id = "personal-1",
                type = DuplicatePlaylistCollectionType.PERSONAL,
                title = "Quiet reflections",
                titleEn = "Quiet reflections",
                titleAr = "تأملات هادئة",
                itemCount = 9
            )
        )
    }
}
