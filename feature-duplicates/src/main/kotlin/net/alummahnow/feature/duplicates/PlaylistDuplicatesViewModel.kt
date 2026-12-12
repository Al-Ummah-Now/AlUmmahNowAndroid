package net.alummahnow.feature.duplicates

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.duplicates.DuplicateApiException
import net.alummahnow.core.bridge.duplicates.DuplicateErrorCode
import net.alummahnow.core.bridge.duplicates.DuplicateJob
import net.alummahnow.core.bridge.duplicates.DuplicateJobPoller
import net.alummahnow.core.bridge.duplicates.DuplicateJobStatus
import net.alummahnow.core.bridge.duplicates.DuplicatePlaylistCollectionType
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.duplicates.PlaylistDuplicateGroup
import net.alummahnow.core.bridge.duplicates.PlaylistRemoveGroupSelection

data class PlaylistDuplicatesUiState(
    val featureEnabled: Boolean = true,
    val collectionType: DuplicatePlaylistCollectionType = DuplicatePlaylistCollectionType.CHANNEL,
    val collectionId: String = "",
    val collectionTitle: String = "",
    val groups: List<PlaylistDuplicateGroup> = emptyList(),
    val revision: String? = null,
    val nextCursor: String? = null,
    /** Chosen keeper entry ID per videoId (defaults to the earliest occurrence `suggestedKeeperEntryId`). */
    val keepersByVideo: Map<String, String> = emptyMap(),
    /** Selected extra occurrence entry IDs to remove per videoId. */
    val removalsByVideo: Map<String, Set<String>> = emptyMap(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    @param:StringRes val errorRes: Int? = null,
    val activeJobs: List<DuplicateJob> = emptyList(),
    val failedJob: FailedDuplicateJob? = null,
    val busy: Boolean = false,
    @param:StringRes val noticeRes: Int? = null
) {
    val totalSelectedRemovals: Int get() = removalsByVideo.values.sumOf { it.size }
    val hasActiveJob: Boolean get() = activeJobs.any { it.status.isActive }
}

/**
 * Shared ViewModel for playlist duplicate cleanup:
 * - Studio playlist editor › Find duplicates (`CHANNEL`)
 * - Viewer library personal playlists › Remove duplicates (`PERSONAL`)
 * - Viewer library Watch later › Remove duplicates (`WATCH_LATER`, `collectionId = "me"`)
 */
class PlaylistDuplicatesViewModel(
    private val repository: DuplicatesRepository,
    private val collectionType: DuplicatePlaylistCollectionType,
    private val collectionId: String,
    collectionTitle: String,
    featureEnabled: Boolean = true,
    private val onFeatureOff: () -> Unit = {},
    private val poller: DuplicateJobPoller? = null
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        PlaylistDuplicatesUiState(
            featureEnabled = featureEnabled,
            collectionType = collectionType,
            collectionId = collectionId,
            collectionTitle = collectionTitle
        )
    )
    val state: StateFlow<PlaylistDuplicatesUiState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private val pollJobs = mutableMapOf<String, Job>()

    init {
        if (featureEnabled) load()
    }

    fun setFeatureEnabled(enabled: Boolean) {
        if (mutableState.value.featureEnabled == enabled) return
        if (!enabled) {
            loadJob?.cancel()
            pollJobs.values.forEach { it.cancel() }
            pollJobs.clear()
            mutableState.update {
                it.copy(
                    featureEnabled = false,
                    groups = emptyList(),
                    keepersByVideo = emptyMap(),
                    removalsByVideo = emptyMap(),
                    activeJobs = emptyList(),
                    failedJob = null,
                    errorRes = null
                )
            }
        } else {
            mutableState.update { it.copy(featureEnabled = true) }
            load()
        }
    }

    fun load() {
        if (!mutableState.value.featureEnabled) return
        loadJob?.cancel()
        mutableState.update { it.copy(loading = true, errorRes = null) }
        loadJob = viewModelScope.launch {
            runCatching { repository.listPlaylistEntries(collectionType, collectionId) }.fold(
                onSuccess = { page ->
                    val (keepers, removals) = initialSelections(page.items)
                    mutableState.update {
                        it.copy(
                            groups = page.items,
                            revision = page.revision,
                            nextCursor = page.nextCursor,
                            keepersByVideo = keepers,
                            removalsByVideo = removals,
                            loading = false,
                            errorRes = null
                        )
                    }
                    page.activeJobs.forEach { trackJob(it) }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    if (e.isFeatureOff()) {
                        triggerFeatureOff()
                    } else {
                        AunLog.w("duplicates", "playlist load failed", "type" to e.javaClass.simpleName)
                        mutableState.update { it.copy(loading = false, errorRes = e.duplicateErrorMessageRes()) }
                    }
                }
            )
        }
    }

    fun loadMore() {
        val s = mutableState.value
        val cursor = s.nextCursor ?: return
        if (!s.featureEnabled || s.loading || s.loadingMore) return
        mutableState.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            runCatching { repository.listPlaylistEntries(collectionType, collectionId, cursor = cursor) }.fold(
                onSuccess = { page ->
                    val merged = (s.groups + page.items).distinctBy { it.videoId }
                    val added = page.items.filter { g -> g.videoId !in s.keepersByVideo }
                    val (addedKeepers, addedRemovals) = initialSelections(added, alreadySelected = s.totalSelectedRemovals)
                    mutableState.update {
                        it.copy(
                            groups = merged,
                            revision = page.revision,
                            nextCursor = page.nextCursor,
                            keepersByVideo = it.keepersByVideo + addedKeepers,
                            removalsByVideo = it.removalsByVideo + addedRemovals,
                            loadingMore = false
                        )
                    }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    if (e.isFeatureOff()) {
                        triggerFeatureOff()
                    } else {
                        mutableState.update { it.copy(loadingMore = false, noticeRes = e.duplicateErrorMessageRes()) }
                    }
                }
            )
        }
    }

    fun chooseKeeper(videoId: String, entryId: String) {
        mutableState.update { s ->
            val group = s.groups.firstOrNull { it.videoId == videoId } ?: return@update s
            if (group.entries.none { it.id == entryId }) return@update s
            val otherRemovalsCount = s.removalsByVideo.filterKeys { it != videoId }.values.sumOf { it.size }
            val remainingBudget = (DuplicatesRepository.MAX_REMOVALS_PER_ACTION - otherRemovalsCount).coerceAtLeast(0)
            val newRemovals = group.entries
                .filter { it.id != entryId }
                .take(remainingBudget)
                .map { it.id }
                .toSet()
            s.copy(
                keepersByVideo = s.keepersByVideo + (videoId to entryId),
                removalsByVideo = s.removalsByVideo + (videoId to newRemovals)
            )
        }
    }

    fun toggleRemoveEntry(videoId: String, entryId: String) {
        mutableState.update { s ->
            val group = s.groups.firstOrNull { it.videoId == videoId } ?: return@update s
            val keeper = s.keepersByVideo[videoId] ?: group.suggestedKeeperEntryId
            if (entryId == keeper || group.entries.none { it.id == entryId }) return@update s
            val current = s.removalsByVideo[videoId].orEmpty()
            val next = if (entryId in current) {
                current - entryId
            } else if (s.totalSelectedRemovals < DuplicatesRepository.MAX_REMOVALS_PER_ACTION) {
                current + entryId
            } else {
                current
            }
            s.copy(removalsByVideo = s.removalsByVideo + (videoId to next))
        }
    }

    fun removeSelected() {
        val s = mutableState.value
        val revision = s.revision ?: return
        if (!s.featureEnabled || s.busy || s.hasActiveJob) return
        val selections = buildSelections(s)
        if (selections.isEmpty()) return
        mutableState.update { it.copy(busy = true, failedJob = null) }
        viewModelScope.launch {
            runCatching {
                repository.removePlaylistEntries(collectionType, collectionId, revision, selections)
            }.fold(
                onSuccess = { job ->
                    mutableState.update { it.copy(busy = false) }
                    trackJob(job)
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleRemoveFailure(e)
                }
            )
        }
    }

    fun retryFailedJob() {
        mutableState.update { it.copy(failedJob = null) }
        removeSelected()
    }

    fun consumeNotice() {
        mutableState.update { it.copy(noticeRes = null) }
    }

    private fun buildSelections(s: PlaylistDuplicatesUiState): List<PlaylistRemoveGroupSelection> =
        s.groups.mapNotNull { group ->
            val keeper = s.keepersByVideo[group.videoId] ?: group.suggestedKeeperEntryId
            val removals = s.removalsByVideo[group.videoId].orEmpty().filter { it != keeper }
            if (removals.isEmpty()) {
                null
            } else {
                PlaylistRemoveGroupSelection(
                    videoId = group.videoId,
                    keeperEntryId = keeper,
                    removeEntryIds = removals
                )
            }
        }.take(DuplicatesRepository.MAX_PLAYLIST_GROUPS)

    private fun initialSelections(
        items: List<PlaylistDuplicateGroup>,
        alreadySelected: Int = 0
    ): Pair<Map<String, String>, Map<String, Set<String>>> {
        val keepers = mutableMapOf<String, String>()
        val removals = mutableMapOf<String, Set<String>>()
        var remaining = (DuplicatesRepository.MAX_REMOVALS_PER_ACTION - alreadySelected).coerceAtLeast(0)
        items.take(DuplicatesRepository.MAX_PLAYLIST_GROUPS).forEach { group ->
            val keeper = group.suggestedKeeperEntryId.takeIf { id -> group.entries.any { it.id == id } }
                ?: group.entries.firstOrNull()?.id
                ?: return@forEach
            keepers[group.videoId] = keeper
            val extras = group.entries.filter { it.id != keeper }.take(remaining).map { it.id }.toSet()
            remaining -= extras.size
            removals[group.videoId] = extras
        }
        return keepers to removals
    }

    private fun trackJob(initial: DuplicateJob) {
        if (pollJobs[initial.id]?.isActive == true) return
        upsertJob(initial)
        if (initial.status.isTerminal) {
            onJobTerminal(initial)
            return
        }
        pollJobs[initial.id] = viewModelScope.launch {
            try {
                runCatching {
                    poller?.pollUntilTerminal(initial, onUpdate = ::upsertJob) ?: repository.pollJob(initial)
                }.fold(
                    onSuccess = { finalJob -> onJobTerminal(finalJob) },
                    onFailure = { e ->
                        if (e is CancellationException) throw e
                        if (e.isFeatureOff()) {
                            triggerFeatureOff()
                        } else {
                            removeActiveJob(initial.id)
                            mutableState.update {
                                it.copy(
                                    failedJob = FailedDuplicateJob(
                                        initial.copy(status = DuplicateJobStatus.FAILED),
                                        e.duplicateErrorMessageRes()
                                    )
                                )
                            }
                        }
                    }
                )
            } finally {
                pollJobs.remove(initial.id)
            }
        }
    }

    private fun upsertJob(job: DuplicateJob) {
        mutableState.update { s ->
            val without = s.activeJobs.filterNot { it.id == job.id }
            s.copy(activeJobs = if (job.status.isActive) without + job else without)
        }
    }

    private fun removeActiveJob(jobId: String) {
        mutableState.update { s -> s.copy(activeJobs = s.activeJobs.filterNot { it.id == jobId }) }
    }

    private fun onJobTerminal(job: DuplicateJob) {
        removeActiveJob(job.id)
        when (job.status) {
            DuplicateJobStatus.SUCCEEDED -> {
                mutableState.update { it.copy(noticeRes = R.string.dup_job_succeeded_playlist, failedJob = null) }
                load()
            }
            DuplicateJobStatus.FAILED, DuplicateJobStatus.CANCELLED -> {
                val errRes = job.error?.code?.messageRes() ?: R.string.dup_job_failed
                mutableState.update { it.copy(failedJob = FailedDuplicateJob(job, errRes)) }
            }
            else -> Unit
        }
    }

    private fun handleRemoveFailure(e: Throwable) {
        if (e.isFeatureOff()) {
            triggerFeatureOff()
            return
        }
        if (e.isStaleRevision()) {
            mutableState.update { it.copy(busy = false, noticeRes = R.string.dup_err_stale_revision) }
            load()
            return
        }
        if (e is DuplicateApiException && e.errorCode == DuplicateErrorCode.JOB_IN_PROGRESS && e.jobId != null) {
            viewModelScope.launch { runCatching { repository.getJob(e.jobId!!) }.onSuccess { trackJob(it) } }
        }
        mutableState.update { it.copy(busy = false, noticeRes = e.duplicateErrorMessageRes()) }
    }

    private fun triggerFeatureOff() {
        setFeatureEnabled(false)
        onFeatureOff()
    }
}
