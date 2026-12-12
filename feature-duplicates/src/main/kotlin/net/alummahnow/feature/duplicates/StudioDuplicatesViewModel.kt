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
import net.alummahnow.core.bridge.duplicates.DuplicateBulkPreview
import net.alummahnow.core.bridge.duplicates.DuplicateConfidence
import net.alummahnow.core.bridge.duplicates.DuplicateErrorCode
import net.alummahnow.core.bridge.duplicates.DuplicateGroup
import net.alummahnow.core.bridge.duplicates.DuplicateGroupSummary
import net.alummahnow.core.bridge.duplicates.DuplicateJob
import net.alummahnow.core.bridge.duplicates.DuplicateJobKind
import net.alummahnow.core.bridge.duplicates.DuplicateJobPoller
import net.alummahnow.core.bridge.duplicates.DuplicateJobStatus
import net.alummahnow.core.bridge.duplicates.DuplicateTrashItem
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.studio.StudioChannel

enum class DuplicatesSection { GROUPS, TRASH }

sealed interface BulkPreviewState {
    data object Loading : BulkPreviewState
    data class Ready(val preview: DuplicateBulkPreview) : BulkPreviewState
    data class Failed(@param:StringRes val errorRes: Int) : BulkPreviewState
}

/** A failed background job initiated by this user, with the exact operation to replay on Retry. */
data class FailedDuplicateJob(
    val job: DuplicateJob,
    @param:StringRes val errorRes: Int
)

data class StudioDuplicatesUiState(
    val featureEnabled: Boolean = true,
    val section: DuplicatesSection = DuplicatesSection.GROUPS,
    val availableChannels: List<StudioChannel> = emptyList(),
    val selectedChannelId: String? = null,
    val confidenceFilter: DuplicateConfidence? = null,
    val groups: List<DuplicateGroupSummary> = emptyList(),
    val groupsCursor: String? = null,
    val lastScannedAt: String? = null,
    val canBulkRemove: Boolean = false,
    val groupsLoading: Boolean = false,
    val groupsLoadingMore: Boolean = false,
    @param:StringRes val groupsError: Int? = null,
    val trash: List<DuplicateTrashItem> = emptyList(),
    val trashCursor: String? = null,
    val trashLoading: Boolean = false,
    val trashLoadingMore: Boolean = false,
    @param:StringRes val trashError: Int? = null,
    val activeGroup: DuplicateGroup? = null,
    val groupLoading: Boolean = false,
    @param:StringRes val groupError: Int? = null,
    val selectedRemoveIds: Set<String> = emptySet(),
    val bulkPreview: BulkPreviewState? = null,
    val activeJobs: List<DuplicateJob> = emptyList(),
    val failedJob: FailedDuplicateJob? = null,
    val busy: Boolean = false,
    @param:StringRes val noticeRes: Int? = null,
    val canEdit: Boolean = true,
    val canDelete: Boolean = true
) {
    val hasActiveScan: Boolean get() = activeJobs.any { it.kind == DuplicateJobKind.SCAN && it.status.isActive }
    val showBulkRemove: Boolean get() = featureEnabled && canBulkRemove && canDelete
}

/**
 * ViewModel for Studio › Content › Duplicates (groups list, confidence & channel filters, side-by-side compare,
 * keeper pinning, dismissal, single-group removal, exact bulk removal confirmation, scan status, and Trash/Restore).
 */
class StudioDuplicatesViewModel(
    private val repository: DuplicatesRepository,
    availableChannels: List<StudioChannel> = emptyList(),
    initialChannelId: String? = null,
    featureEnabled: Boolean = true,
    canEdit: Boolean = true,
    canDelete: Boolean = true,
    private val onFeatureOff: () -> Unit = {},
    private val poller: DuplicateJobPoller? = null
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        StudioDuplicatesUiState(
            featureEnabled = featureEnabled,
            availableChannels = availableChannels,
            selectedChannelId = initialChannelId,
            canEdit = canEdit,
            canDelete = canDelete
        )
    )
    val state: StateFlow<StudioDuplicatesUiState> = mutableState.asStateFlow()

    private var groupsJob: Job? = null
    private var trashJob: Job? = null
    private var detailJob: Job? = null
    private var lastRetryAction: (() -> Unit)? = null
    private val pollJobs = mutableMapOf<String, Job>()

    init {
        if (featureEnabled) loadGroups()
    }

    fun setFeatureEnabled(enabled: Boolean) {
        val was = mutableState.value.featureEnabled
        if (was == enabled) return
        if (!enabled) {
            cancelAllWork()
            mutableState.update {
                it.copy(
                    featureEnabled = false,
                    groups = emptyList(),
                    trash = emptyList(),
                    activeGroup = null,
                    bulkPreview = null,
                    activeJobs = emptyList(),
                    failedJob = null,
                    groupsError = null,
                    trashError = null,
                    groupError = null
                )
            }
        } else {
            mutableState.update { it.copy(featureEnabled = true) }
            loadGroups()
        }
    }

    fun selectSection(section: DuplicatesSection) {
        if (!mutableState.value.featureEnabled || mutableState.value.section == section) return
        mutableState.update { it.copy(section = section, activeGroup = null, groupError = null) }
        when (section) {
            DuplicatesSection.GROUPS -> loadGroups()
            DuplicatesSection.TRASH -> loadTrash()
        }
    }

    fun setConfidenceFilter(confidence: DuplicateConfidence?) {
        if (!mutableState.value.featureEnabled || mutableState.value.confidenceFilter == confidence) return
        mutableState.update { it.copy(confidenceFilter = confidence, groups = emptyList(), groupsCursor = null) }
        loadGroups()
    }

    fun setChannelFilter(channelId: String?) {
        if (!mutableState.value.featureEnabled || mutableState.value.selectedChannelId == channelId) return
        mutableState.update {
            it.copy(
                selectedChannelId = channelId,
                groups = emptyList(),
                groupsCursor = null,
                trash = emptyList(),
                trashCursor = null
            )
        }
        when (mutableState.value.section) {
            DuplicatesSection.GROUPS -> loadGroups()
            DuplicatesSection.TRASH -> loadTrash()
        }
    }

    fun loadGroups() {
        val s = mutableState.value
        if (!s.featureEnabled) return
        groupsJob?.cancel()
        mutableState.update { it.copy(groupsLoading = true, groupsError = null) }
        groupsJob = viewModelScope.launch {
            runCatching {
                repository.listGroups(
                    channelId = s.selectedChannelId,
                    confidence = s.confidenceFilter
                )
            }.fold(
                onSuccess = { page ->
                    mutableState.update {
                        it.copy(
                            groups = page.items,
                            groupsCursor = page.nextCursor,
                            lastScannedAt = page.lastScannedAt,
                            canBulkRemove = page.canBulkRemove,
                            groupsLoading = false,
                            groupsError = null
                        )
                    }
                    page.activeJobs.forEach { trackJob(it) }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleReadFailure(e, isTrash = false)
                }
            )
        }
    }

    fun loadMoreGroups() {
        val s = mutableState.value
        val cursor = s.groupsCursor ?: return
        if (!s.featureEnabled || s.groupsLoading || s.groupsLoadingMore) return
        mutableState.update { it.copy(groupsLoadingMore = true) }
        viewModelScope.launch {
            runCatching {
                repository.listGroups(
                    channelId = s.selectedChannelId,
                    confidence = s.confidenceFilter,
                    cursor = cursor
                )
            }.fold(
                onSuccess = { page ->
                    mutableState.update {
                        it.copy(
                            groups = (it.groups + page.items).distinctBy { g -> g.id },
                            groupsCursor = page.nextCursor,
                            groupsLoadingMore = false
                        )
                    }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleMutationFailure(e)
                    mutableState.update { it.copy(groupsLoadingMore = false) }
                }
            )
        }
    }

    fun loadTrash() {
        val s = mutableState.value
        if (!s.featureEnabled) return
        trashJob?.cancel()
        mutableState.update { it.copy(trashLoading = true, trashError = null) }
        trashJob = viewModelScope.launch {
            runCatching { repository.listTrash(channelId = s.selectedChannelId) }.fold(
                onSuccess = { page ->
                    mutableState.update {
                        it.copy(
                            trash = page.items,
                            trashCursor = page.nextCursor,
                            trashLoading = false,
                            trashError = null
                        )
                    }
                    page.activeJobs.forEach { trackJob(it) }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleReadFailure(e, isTrash = true)
                }
            )
        }
    }

    fun loadMoreTrash() {
        val s = mutableState.value
        val cursor = s.trashCursor ?: return
        if (!s.featureEnabled || s.trashLoading || s.trashLoadingMore) return
        mutableState.update { it.copy(trashLoadingMore = true) }
        viewModelScope.launch {
            runCatching { repository.listTrash(channelId = s.selectedChannelId, cursor = cursor) }.fold(
                onSuccess = { page ->
                    mutableState.update {
                        it.copy(
                            trash = (it.trash + page.items).distinctBy { t -> t.video.id },
                            trashCursor = page.nextCursor,
                            trashLoadingMore = false
                        )
                    }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleMutationFailure(e)
                    mutableState.update { it.copy(trashLoadingMore = false) }
                }
            )
        }
    }

    fun openGroup(groupId: String) {
        if (!mutableState.value.featureEnabled) return
        detailJob?.cancel()
        mutableState.update { it.copy(groupLoading = true, groupError = null, selectedRemoveIds = emptySet()) }
        detailJob = viewModelScope.launch {
            runCatching { repository.getGroup(groupId) }.fold(
                onSuccess = { group -> applyLoadedGroup(group) },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    if (e.isFeatureOff()) {
                        triggerFeatureOff()
                    } else {
                        AunLog.w("duplicates", "open group failed", "type" to e.javaClass.simpleName)
                        mutableState.update { it.copy(groupLoading = false, groupError = e.duplicateErrorMessageRes()) }
                    }
                }
            )
        }
    }

    fun closeGroup() {
        detailJob?.cancel()
        mutableState.update { it.copy(activeGroup = null, groupLoading = false, groupError = null, selectedRemoveIds = emptySet()) }
    }

    fun pinKeeper(keeperId: String?) {
        val s = mutableState.value
        val group = s.activeGroup ?: return
        val allowed = s.featureEnabled && s.canEdit && !group.crossChannel
        if (!allowed || s.busy) return
        mutableState.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { repository.keepVideo(group.id, group.revision, keeperId) }.fold(
                onSuccess = { updated ->
                    applyLoadedGroup(updated, keepBusyFalse = true)
                    updateGroupSummaryInList(updated)
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleGroupMutationFailure(e, group.id)
                }
            )
        }
    }

    fun toggleRemoveMember(videoId: String) {
        mutableState.update { s ->
            val group = s.activeGroup ?: return@update s
            val canToggle = s.canDelete && group.canRemove && !group.crossChannel && isMemberRemovable(group, videoId)
            if (!canToggle) return@update s
            val next = if (videoId in s.selectedRemoveIds) {
                s.selectedRemoveIds - videoId
            } else if (s.selectedRemoveIds.size < DuplicatesRepository.MAX_REMOVALS_PER_ACTION) {
                s.selectedRemoveIds + videoId
            } else {
                s.selectedRemoveIds
            }
            s.copy(selectedRemoveIds = next)
        }
    }

    fun removeSelected() {
        val s = mutableState.value
        val group = s.activeGroup ?: return
        val ids = s.selectedRemoveIds.toList()
        val hasPermission = s.featureEnabled && s.canDelete
        val groupAllowsRemove = group.canRemove && !group.crossChannel
        if (!hasPermission || !groupAllowsRemove) return
        if (ids.isEmpty() || s.busy) return
        val keeperId = group.effectiveKeeperId
        val retryOp: () -> Unit = { removeSelected() }
        mutableState.update { it.copy(busy = true, failedJob = null) }
        viewModelScope.launch {
            runCatching { repository.removeFromGroup(group.id, group.revision, keeperId, ids) }.fold(
                onSuccess = { job ->
                    lastRetryAction = retryOp
                    mutableState.update { it.copy(busy = false, activeGroup = null, selectedRemoveIds = emptySet()) }
                    trackJob(job)
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleGroupMutationFailure(e, group.id)
                }
            )
        }
    }

    fun dismissActiveGroup() {
        val s = mutableState.value
        val group = s.activeGroup ?: return
        if (!s.featureEnabled || !s.canEdit || s.busy) return
        mutableState.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { repository.dismissGroup(group.id, group.revision) }.fold(
                onSuccess = {
                    mutableState.update {
                        it.copy(
                            busy = false,
                            activeGroup = null,
                            selectedRemoveIds = emptySet(),
                            groups = it.groups.filterNot { g -> g.id == group.id }
                        )
                    }
                    loadGroups()
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleGroupMutationFailure(e, group.id)
                }
            )
        }
    }

    fun startScan() {
        val s = mutableState.value
        val canScan = s.featureEnabled && s.canEdit
        if (!canScan || s.busy || s.hasActiveScan) return
        val channelId = s.selectedChannelId
        val retryOp: () -> Unit = { startScan() }
        mutableState.update { it.copy(busy = true, failedJob = null) }
        viewModelScope.launch {
            runCatching { repository.startScan(channelId = channelId) }.fold(
                onSuccess = { job ->
                    lastRetryAction = retryOp
                    mutableState.update { it.copy(busy = false) }
                    trackJob(job)
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleMutationFailure(e)
                    mutableState.update { it.copy(busy = false) }
                }
            )
        }
    }

    fun openBulkPreview() {
        val s = mutableState.value
        if (!s.showBulkRemove || s.busy) return
        mutableState.update { it.copy(bulkPreview = BulkPreviewState.Loading) }
        viewModelScope.launch {
            runCatching { repository.previewBulkRemove(channelId = s.selectedChannelId) }.fold(
                onSuccess = { preview -> mutableState.update { it.copy(bulkPreview = BulkPreviewState.Ready(preview)) } },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    if (e.isFeatureOff()) {
                        triggerFeatureOff()
                    } else {
                        AunLog.w("duplicates", "bulk preview failed", "type" to e.javaClass.simpleName)
                        mutableState.update { it.copy(bulkPreview = BulkPreviewState.Failed(e.duplicateErrorMessageRes())) }
                    }
                }
            )
        }
    }

    fun dismissBulkPreview() {
        mutableState.update { it.copy(bulkPreview = null) }
    }

    fun confirmBulkRemove() {
        val s = mutableState.value
        val ready = (s.bulkPreview as? BulkPreviewState.Ready)?.preview ?: return
        val previewId = ready.previewId ?: return
        if (!s.showBulkRemove || !ready.hasMatches || s.busy) return
        val retryOp: () -> Unit = { openBulkPreview() }
        mutableState.update { it.copy(busy = true, bulkPreview = null, failedJob = null) }
        viewModelScope.launch {
            runCatching { repository.bulkRemove(previewId) }.fold(
                onSuccess = { job ->
                    lastRetryAction = retryOp
                    mutableState.update { it.copy(busy = false) }
                    trackJob(job)
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleMutationFailure(e)
                    mutableState.update { it.copy(busy = false) }
                }
            )
        }
    }

    fun restore(videoId: String) {
        val s = mutableState.value
        val item = s.trash.firstOrNull { it.video.id == videoId } ?: return
        val allowed = s.featureEnabled && s.canDelete && item.canRestore
        if (!allowed || s.busy) return
        val retryOp: () -> Unit = { restore(videoId) }
        mutableState.update { it.copy(busy = true, failedJob = null) }
        viewModelScope.launch {
            runCatching { repository.restoreFromTrash(videoId) }.fold(
                onSuccess = { job ->
                    lastRetryAction = retryOp
                    mutableState.update { it.copy(busy = false) }
                    trackJob(job)
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    handleMutationFailure(e)
                    mutableState.update { it.copy(busy = false) }
                    if (e is DuplicateApiException && e.errorCode == DuplicateErrorCode.NOT_DELETED) {
                        loadTrash()
                    }
                }
            )
        }
    }

    fun retryFailedJob() {
        val action = lastRetryAction
        mutableState.update { it.copy(failedJob = null) }
        action?.invoke()
    }

    fun consumeNotice() {
        mutableState.update { it.copy(noticeRes = null) }
    }

    private fun applyLoadedGroup(group: DuplicateGroup, keepBusyFalse: Boolean = false) {
        val s = mutableState.value
        val eligible = defaultRemovableIds(group, s.canDelete)
        mutableState.update {
            it.copy(
                activeGroup = group,
                groupLoading = false,
                groupError = null,
                selectedRemoveIds = eligible,
                busy = if (keepBusyFalse) false else it.busy
            )
        }
    }

    private fun updateGroupSummaryInList(group: DuplicateGroup) {
        mutableState.update { s ->
            s.copy(
                groups = s.groups.map { item ->
                    if (item.id == group.id) {
                        item.copy(
                            revision = group.revision,
                            pinnedKeeperId = group.pinnedKeeperId,
                            keeper = group.keeper,
                            memberCount = group.members.size
                        )
                    } else {
                        item
                    }
                }
            )
        }
    }

    private fun isMemberRemovable(group: DuplicateGroup, videoId: String): Boolean {
        val keeper = group.effectiveKeeperId
        if (videoId == keeper) return false
        val member = group.members.firstOrNull { it.id == videoId } ?: return false
        return member.canRemove && videoId in group.directlyMatchedTo(keeper)
    }

    private fun defaultRemovableIds(group: DuplicateGroup, canDelete: Boolean): Set<String> {
        if (!canDelete || !group.canRemove || group.crossChannel) return emptySet()
        val keeper = group.effectiveKeeperId
        val direct = group.directlyMatchedTo(keeper)
        return group.members
            .filter { it.id != keeper && it.canRemove && it.id in direct }
            .take(DuplicatesRepository.MAX_REMOVALS_PER_ACTION)
            .map { it.id }
            .toSet()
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
                            AunLog.w("duplicates", "job polling stopped", "type" to e.javaClass.simpleName)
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
            val next = if (job.status.isActive) without + job else without
            s.copy(activeJobs = next)
        }
    }

    private fun removeActiveJob(jobId: String) {
        mutableState.update { s -> s.copy(activeJobs = s.activeJobs.filterNot { it.id == jobId }) }
    }

    private fun onJobTerminal(job: DuplicateJob) {
        removeActiveJob(job.id)
        when (job.status) {
            DuplicateJobStatus.SUCCEEDED -> {
                val notice = when (job.kind) {
                    DuplicateJobKind.SCAN -> R.string.dup_job_succeeded_scan
                    DuplicateJobKind.REMOVE, DuplicateJobKind.BULK_REMOVE -> R.string.dup_job_succeeded_remove
                    DuplicateJobKind.RESTORE -> R.string.dup_trash_restored_notice
                    DuplicateJobKind.PLAYLIST_REMOVE -> R.string.dup_job_succeeded_playlist
                }
                mutableState.update { it.copy(noticeRes = notice, failedJob = null) }
                loadGroups()
                if (mutableState.value.section == DuplicatesSection.TRASH || job.kind == DuplicateJobKind.RESTORE) {
                    loadTrash()
                }
            }
            DuplicateJobStatus.FAILED, DuplicateJobStatus.CANCELLED -> {
                val errRes = job.error?.code?.messageRes() ?: R.string.dup_job_failed
                mutableState.update { it.copy(failedJob = FailedDuplicateJob(job, errRes)) }
            }
            else -> Unit
        }
    }

    private fun handleReadFailure(e: Throwable, isTrash: Boolean) {
        if (e.isFeatureOff()) {
            triggerFeatureOff()
            return
        }
        AunLog.w("duplicates", "read failed", "type" to e.javaClass.simpleName)
        val msg = e.duplicateErrorMessageRes()
        mutableState.update {
            if (isTrash) it.copy(trashLoading = false, trashError = msg) else it.copy(groupsLoading = false, groupsError = msg)
        }
    }

    private fun handleGroupMutationFailure(e: Throwable, groupId: String) {
        if (e.isFeatureOff()) {
            triggerFeatureOff()
            return
        }
        if (e.isStaleRevision()) {
            mutableState.update { it.copy(busy = false, noticeRes = R.string.dup_err_stale_revision) }
            refreshGroupAfterStaleRevision(groupId)
            return
        }
        handleMutationFailure(e)
        mutableState.update { it.copy(busy = false) }
    }

    private fun refreshGroupAfterStaleRevision(groupId: String) {
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            runCatching { repository.getGroup(groupId) }.fold(
                onSuccess = { refreshed ->
                    applyLoadedGroup(refreshed, keepBusyFalse = true)
                    updateGroupSummaryInList(refreshed)
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    if (err.isFeatureOff()) {
                        triggerFeatureOff()
                    } else {
                        closeGroup()
                        loadGroups()
                    }
                }
            )
        }
    }

    private fun handleMutationFailure(e: Throwable) {
        if (e.isFeatureOff()) {
            triggerFeatureOff()
            return
        }
        AunLog.w("duplicates", "mutation failed", "type" to e.javaClass.simpleName)
        if (e is DuplicateApiException && e.errorCode == DuplicateErrorCode.JOB_IN_PROGRESS && e.jobId != null) {
            viewModelScope.launch {
                runCatching { repository.getJob(e.jobId!!) }.onSuccess { trackJob(it) }
            }
        }
        mutableState.update { it.copy(noticeRes = e.duplicateErrorMessageRes()) }
    }

    private fun triggerFeatureOff() {
        setFeatureEnabled(false)
        onFeatureOff()
    }

    private fun cancelAllWork() {
        groupsJob?.cancel()
        trashJob?.cancel()
        detailJob?.cancel()
        pollJobs.values.forEach { it.cancel() }
        pollJobs.clear()
    }
}
