package net.alummahnow.feature.studio.content

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.BulkResult
import net.alummahnow.core.bridge.studio.ContentCounts
import net.alummahnow.core.bridge.studio.ContentPage
import net.alummahnow.core.bridge.studio.ContentQuery
import net.alummahnow.core.bridge.studio.ContentSort
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.FailureRetry
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioSuggestion
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.VideoFilters
import net.alummahnow.core.bridge.studio.hidesFeature
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.attempt
import net.alummahnow.feature.studio.studioMessage

/** A one-off message for the snackbar. */
sealed interface ContentNotice {
    data class Deleted(val count: Int, val failed: Int) : ContentNotice
    data class Restored(val count: Int, val failed: Int) : ContentNotice
    data class Updated(val count: Int, val failed: Int) : ContentNotice
    data class Failed(@param:StringRes val message: Int) : ContentNotice

    /** What became of an appeal, a new check, or a failed video's retry. */
    data class Review(@param:StringRes val message: Int) : ContentNotice
}

/** The appeal dialog for [videoId]. */
data class AppealState(val videoId: String, val sending: Boolean = false, val failed: Boolean = false)

data class ContentUiState(
    /** All by default (owner 2026-12-15); Published where the server has no All list ([allUnsupported]). */
    val status: ContentStatus = ContentStatus.ALL,
    val query: String = "",
    val suggestions: List<StudioSuggestion> = emptyList(),
    val videos: List<StudioVideo> = emptyList(),
    val cursor: String? = null,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    @param:StringRes val error: Int? = null,
    val selected: Set<String> = emptySet(),
    val busy: Boolean = false,
    /**
     * Deletes are restorable for 30 days (soft delete deployed); otherwise they are permanent and "Recently deleted",
     * Restore and Delete forever are not there at all. False until the probe says otherwise (fail closed).
     */
    val softDelete: Boolean = false,
    val notice: ContentNotice? = null,
    /** How long a held video waits for a person now, when that is known. */
    val reviewQueueMinutes: Int? = null,
    val appeal: AppealState? = null,
    /** The review tabs that hold a video. Empty where review is off: its tabs are not there at all. */
    val reviewTabs: Set<ContentStatus> = emptySet(),
    val canEdit: Boolean = true,
    val canDelete: Boolean = true,
    /** This role may process a failed video again, or publish one whose scheduled publish failed. */
    val canUpload: Boolean = true,
    val canPublish: Boolean = true,
    /** The list's filters (the web's params); sort orders whatever they leave. */
    val filters: VideoFilters = VideoFilters(),
    val sort: ContentSort = ContentSort.NEWEST,
    /** How many videos each list holds (`/content/summary`); null until known, or where the server has none. */
    val counts: ContentCounts? = null,
    /** The server predates the All list: Published is the default, and All is not offered. */
    val allUnsupported: Boolean = false
) {
    /** The status the list goes back to when its chip is removed, it is tapped again, or Clear all. */
    val defaultStatus: ContentStatus get() = if (allUnsupported) ContentStatus.PUBLISHED else ContentStatus.ALL

    val selecting: Boolean get() = selected.isNotEmpty()

    /** A video is being processed: its status changes without anyone doing anything here. */
    val isProcessing: Boolean get() = (counts?.processing ?: 0) > 0 || videos.any { it.status == ContentStatus.PROCESSING }

    /** Process again or Try publishing again, where this role may, as on the web. */
    fun retryOffered(v: StudioVideo): FailureRetry? = v.failureRetry?.takeIf {
        when (it) {
            FailureRetry.PROCESS_AGAIN -> canUpload
            FailureRetry.PUBLISH_AGAIN -> canPublish
        }
    }

    /** The server lists Needs attention (and takes `uploaded`): it counts it. */
    val attentionSupported: Boolean get() = counts?.needsAttention != null

    /**
     * The filters offered here: none in Recently deleted (its list takes none), Uploaded only where the server takes it,
     * Has title suggestion to roles that can edit, Has duplicates where the server counts it.
     */
    val offeredFilters: List<VideoFilterKey>
        get() = if (status == ContentStatus.DELETED) {
            emptyList()
        } else {
            VideoFilterKey.entries.filter {
                when (it) {
                    VideoFilterKey.UPLOADED -> attentionSupported
                    VideoFilterKey.HAS_TITLE_SUGGESTION -> canEdit
                    VideoFilterKey.HAS_DUPLICATES -> counts?.duplicates != null
                    else -> true
                }
            }
        }

    /** The filters that are set, in menu order: one chip each. */
    val activeFilters: List<VideoFilterKey> get() = filters.active(offeredFilters)

    /** The status is a chip of its own while it is not the default (docs/studio/VIDEO-FILTERS.md §1). */
    val statusSet: Boolean get() = status != defaultStatus

    /** How many chips are set: the phone's "Filters (n)". */
    val chipCount: Int get() = activeFilters.size + if (statusSet) 1 else 0

    /** Something Clear all would clear: a chip, or text in the search (never the sort). */
    val anythingToClear: Boolean get() = chipCount > 0 || query.isNotBlank()

    /** Rows show why they need attention in Needs attention, and in the Has duplicates list. */
    val showsReasons: Boolean
        get() = status == ContentStatus.NEEDS_ATTENTION || (filters.hasDuplicates && VideoFilterKey.HAS_DUPLICATES in offeredFilters)
    val canSelect: Boolean get() = if (status == ContentStatus.DELETED) canDelete else canEdit || canDelete

    /**
     * The status tabs: "Recently deleted" only where soft delete is deployed and the role can delete,
     * "In review" and "Not approved" only with a video in them (an open one stays until it is left).
     */
    val tabs: List<ContentStatus>
        get() = ContentStatus.entries.filter {
            when (it) {
                ContentStatus.DELETED -> canDelete && softDelete
                ContentStatus.ALL -> !allUnsupported
                ContentStatus.NEEDS_ATTENTION -> attentionSupported || it == status
                in REVIEW_TABS -> it in reviewTabs || it == status
                else -> true
            }
        }
}

private val REVIEW_TABS = setOf(ContentStatus.IN_REVIEW, ContentStatus.NOT_APPROVED)

/** Studio Content: status tabs, live search, multi-select bulk edit, delete and restore. */
@OptIn(FlowPreview::class)
class ContentViewModel(
    private val repository: StudioRepository,
    private val channelId: String,
    private val canEdit: Boolean = true,
    private val canDelete: Boolean = true,
    canUpload: Boolean = true,
    canPublish: Boolean = true
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        ContentUiState(canEdit = canEdit, canDelete = canDelete, canUpload = canUpload, canPublish = canPublish)
    )
    val state: StateFlow<ContentUiState> = mutableState.asStateFlow()
    private var loadJob: Job? = null
    private var moreJob: Job? = null
    private var countsJob: Job? = null
    private var refreshJob: Job? = null

    /** What the list shows now: more of it is asked for with the same words, whatever was typed since. */
    private var listed = ContentQuery(channelId, ContentStatus.ALL)
    private var suggestJob: Job? = null

    init {
        load()
        if (canDelete) {
            viewModelScope.launch {
                attempt("studio", "soft delete probe") { repository.softDeleteSupported(channelId) }
                    .onSuccess { soft -> mutableState.update { it.copy(softDelete = soft) } }
            }
        }
        // Search as you type: suggestions on every pause, the list a little later.
        viewModelScope.launch {
            mutableState.map { it.query }.distinctUntilChanged().drop(1).debounce(SEARCH_DEBOUNCE_MS).collect { loadList() }
        }
    }

    /**
     * Opens where a reason is fixed when that is one of these lists (Failed, Not approved, Processing): true when it did.
     * The others open the video's editor or the duplicates review, which the screen's caller owns.
     */
    fun openReasonList(reason: net.alummahnow.core.bridge.studio.AttentionReason): Boolean {
        val status = when (reason) {
            net.alummahnow.core.bridge.studio.AttentionReason.FAILED -> ContentStatus.FAILED
            net.alummahnow.core.bridge.studio.AttentionReason.NOT_APPROVED -> ContentStatus.NOT_APPROVED
            net.alummahnow.core.bridge.studio.AttentionReason.STUCK -> ContentStatus.PROCESSING
            else -> return false
        }
        if (status !in mutableState.value.tabs) return false
        setStatus(status)
        return true
    }

    fun setStatus(status: ContentStatus) {
        if (status == mutableState.value.status || status !in mutableState.value.tabs) return
        mutableState.update {
            it.copy(status = status, selected = emptySet(), videos = emptyList(), cursor = null, reviewQueueMinutes = null)
        }
        load()
    }

    /**
     * Opens one whole list, as the Dashboard counted it: whatever was filtered or searched for is cleared. A review
     * status opens before this page has counted its tab, since the Dashboard already did.
     */
    fun showList(status: ContentStatus) {
        suggestJob?.cancel()
        mutableState.update {
            it.copy(
                status = if (status == ContentStatus.ALL) it.defaultStatus else status,
                filters = VideoFilters(),
                query = "",
                suggestions = emptyList(),
                selected = emptySet(),
                videos = emptyList(),
                cursor = null,
                reviewQueueMinutes = null
            )
        }
        load()
    }

    /** New filters: the list reloads from its first page, and a selection made in the old one is let go. */
    fun setFilters(filters: VideoFilters) {
        if (filters == mutableState.value.filters) return
        mutableState.update { it.copy(filters = filters, selected = emptySet(), cursor = null) }
        loadList()
    }

    fun setFilter(key: VideoFilterKey, value: String) = setFilters(mutableState.value.filters.with(key, value))

    fun clearFilter(key: VideoFilterKey) = setFilters(mutableState.value.filters.cleared(key))

    /** Clear all: every filter, the search, and the status back to Published; never the sort (VIDEO-FILTERS.md §1). */
    fun clearAllFilters() {
        val s = mutableState.value
        if (s.filters == VideoFilters() && s.query.isEmpty() && !s.statusSet) return
        suggestJob?.cancel()
        mutableState.update {
            it.copy(
                status = it.defaultStatus,
                filters = VideoFilters(),
                query = "",
                suggestions = emptyList(),
                selected = emptySet(),
                cursor = null,
                videos = if (it.statusSet) emptyList() else it.videos,
                reviewQueueMinutes = if (it.statusSet) null else it.reviewQueueMinutes
            )
        }
        load()
    }

    fun setSort(sort: ContentSort) {
        if (sort == mutableState.value.sort) return
        mutableState.update { it.copy(sort = sort, cursor = null) }
        loadList()
    }

    fun setQuery(text: String) {
        mutableState.update { it.copy(query = text) }
        suggestJob?.cancel()
        if (text.isBlank()) {
            mutableState.update { it.copy(suggestions = emptyList()) }
            return
        }
        suggestJob = viewModelScope.launch {
            kotlinx.coroutines.delay(SUGGEST_DEBOUNCE_MS)
            attempt("studio", "suggestions") { repository.suggestions(channelId, text) }
                .onSuccess { s -> mutableState.update { if (it.query == text) it.copy(suggestions = s) else it } }
        }
    }

    /** Picking a suggestion searches for its text. */
    fun pickSuggestion(s: StudioSuggestion) {
        suggestJob?.cancel()
        mutableState.update { it.copy(query = s.text, suggestions = emptyList()) }
    }

    fun clearSuggestions() = mutableState.update { it.copy(suggestions = emptyList()) }

    fun load() {
        loadList()
        loadReviewTabs()
    }

    /**
     * Reads the list and its counts again behind what is shown, so a video uploaded or finished since is there without a
     * blank page in between; when that fails, what is shown stays. A read that is on its way is new enough, except for a
     * change it may have missed: [evenIfLoading] reads again after it.
     */
    fun refresh(evenIfLoading: Boolean = false) {
        val reading = loadJob?.isActive == true || refreshJob?.isActive == true
        if (evenIfLoading || !reading) startRefresh(asked = false)
    }

    /** [refresh] for a person who pulled the list down: it ends with the answer, and a failure is said. */
    suspend fun pull() = startRefresh(asked = true).join()

    private fun startRefresh(asked: Boolean): Job {
        refreshJob?.cancel()
        val current = viewModelScope.launch {
            loadJob?.join()
            moreJob?.join()
            // An action reads the list itself when it is done.
            if (mutableState.value.busy) return@launch
            loadReviewTabs()
            attempt("studio", "content again") { readAgain() }.fold(
                onSuccess = { page -> mutableState.update { it.showing(page).copy(error = null) } },
                onFailure = { e ->
                    if (asked) mutableState.update { it.copy(notice = ContentNotice.Failed(e.studioMessage())) }
                }
            )
        }
        refreshJob = current
        return current
    }

    /** True when one was on its way: whoever stopped it starts another. */
    private fun stopRefresh(): Boolean {
        val wasReading = refreshJob?.isActive == true
        refreshJob?.cancel()
        return wasReading
    }

    /** The list as far as it is shown now: every page the person scrolled to, not only the first. */
    private suspend fun readAgain(): ContentPage {
        val query = listed
        val shown = mutableState.value.videos.size
        var page = repository.content(query)
        var wait = page.reviewQueueMinutes
        val videos = page.items.toMutableList()
        while (videos.size < shown && page.cursor != null) {
            page = repository.content(query.copy(cursor = page.cursor))
            videos += page.items
            wait = page.reviewQueueMinutes ?: wait
        }
        return ContentPage(videos.distinctBy { it.id }, page.cursor, wait)
    }

    private fun ContentUiState.showing(page: ContentPage) = copy(
        videos = page.items,
        cursor = page.cursor,
        reviewQueueMinutes = page.reviewQueueMinutes,
        selected = selected.intersect(page.items.map { v -> v.id }.toSet())
    )

    /** Which review tabs there are now. When that can't be known they stay as they were. */
    private fun loadReviewTabs() {
        countsJob?.cancel()
        countsJob = viewModelScope.launch {
            attempt("studio", "review tabs") { repository.counts(channelId) }.onSuccess { c ->
                val there = setOfNotNull(
                    ContentStatus.IN_REVIEW.takeIf { (c?.inReview ?: 0) > 0 },
                    ContentStatus.NOT_APPROVED.takeIf { (c?.notApproved ?: 0) > 0 }
                )
                mutableState.update { it.copy(reviewTabs = there, counts = c) }
                // A summary without "all" is a server without the All list: Published is the default there.
                if (c != null && c.all == null) allGone()
            }
        }
    }

    private fun loadList() {
        loadJob?.cancel()
        moreJob?.cancel() // its page belongs to the list this one replaces
        refreshJob?.cancel()
        val s = mutableState.value
        // A filter the server can't take (an older one) is never sent, whatever was set before it was known.
        val query = ContentQuery(channelId, s.status, s.query, s.filters.onlyOffered(s.offeredFilters), s.sort)
        listed = query
        mutableState.update { it.copy(loading = true, error = null) }
        val current = viewModelScope.launch {
            attempt("studio", "content") { repository.content(query) }.fold(
                onSuccess = { page ->
                    mutableState.update { it.showing(page).copy(loading = false) }
                },
                onFailure = { e ->
                    if (e.hidesFeature() && s.status == ContentStatus.DELETED) {
                        softDeleteGone()
                    } else if (s.status == ContentStatus.ALL && s.counts?.all == null && e.isBadRequest()) {
                        // An older server refuses status=all (it never counted it): it has no All list
                        allGone()
                    } else {
                        mutableState.update { it.copy(loading = false, error = e.studioMessage()) }
                    }
                }
            )
        }
        loadJob = current
        // A load cancelled without a newer one in its place must not leave the spinner up.
        current.invokeOnCompletion { cause ->
            if (cause is CancellationException && loadJob === current && mutableState.value.loading) {
                mutableState.update { it.copy(loading = false, error = net.alummahnow.design.R.string.aun_error_generic) }
            }
        }
    }

    /**
     * The server answered a soft-delete route with "not here" (404 / `feature_off`): drop "Recently deleted",
     * Restore and Delete forever without a word, and go back to Published if that tab was open.
     */
    private fun softDeleteGone() {
        val wasDeleted = mutableState.value.status == ContentStatus.DELETED
        mutableState.update {
            it.copy(
                softDelete = false,
                busy = false,
                loading = false,
                notice = null,
                status = if (wasDeleted) it.defaultStatus else it.status,
                selected = if (wasDeleted) emptySet() else it.selected,
                videos = if (wasDeleted) emptyList() else it.videos
            )
        }
        if (wasDeleted) load()
    }

    /** No All list on this server: Published becomes the default, and the list moves there if it showed All. */
    private fun allGone() {
        val wasAll = mutableState.value.status == ContentStatus.ALL
        if (mutableState.value.allUnsupported && !wasAll) return
        mutableState.update {
            it.copy(
                allUnsupported = true,
                status = if (wasAll) ContentStatus.PUBLISHED else it.status,
                videos = if (wasAll) emptyList() else it.videos,
                selected = if (wasAll) emptySet() else it.selected
            )
        }
        if (wasAll) loadList()
    }

    private fun Throwable.isBadRequest() =
        (this is CoreError.Http && code == BAD_REQUEST) || this is net.alummahnow.core.bridge.studio.StudioError.Invalid

    /** A failed action: hidden features vanish quietly, anything else is said in the snackbar. */
    private fun actionFailed(e: Throwable) {
        if (e.hidesFeature()) {
            mutableState.update { it.copy(busy = false, notice = null) }
        } else {
            mutableState.update { it.copy(busy = false, notice = ContentNotice.Failed(e.studioMessage())) }
        }
    }

    fun loadMore() {
        val s = mutableState.value
        val cursor = s.cursor ?: return
        if (s.loadingMore || s.loading) return
        val refreshing = stopRefresh() // it would end with fewer pages than this makes
        val query = listed.copy(cursor = cursor)
        mutableState.update { it.copy(loadingMore = true) }
        val current = viewModelScope.launch {
            attempt("studio", "content more") { repository.content(query) }.fold(
                onSuccess = { page ->
                    mutableState.update {
                        it.copy(
                            videos = (it.videos + page.items).distinctBy { v -> v.id },
                            cursor = page.cursor,
                            // Only a page with a held video says how long the wait is.
                            reviewQueueMinutes = page.reviewQueueMinutes ?: it.reviewQueueMinutes,
                            loadingMore = false
                        )
                    }
                },
                onFailure = { e ->
                    if (e.hidesFeature() && query.status == ContentStatus.DELETED) {
                        softDeleteGone()
                    } else {
                        mutableState.update { it.copy(loadingMore = false, notice = ContentNotice.Failed(e.studioMessage())) }
                    }
                }
            )
        }
        moreJob = current
        current.invokeOnCompletion { cause ->
            if (cause is CancellationException && moreJob === current) mutableState.update { it.copy(loadingMore = false) }
        }
        if (refreshing) startRefresh(asked = false)
    }

    fun toggle(id: String) = mutableState.update { s ->
        if (!s.canSelect) return@update s
        val next = if (id in s.selected) s.selected - id else s.selected + id
        if (next.size >
            BulkChanges.MAX_BULK
        ) {
            s.copy(notice = ContentNotice.Failed(net.alummahnow.feature.studio.R.string.studio_error_invalid))
        } else {
            s.copy(selected = next)
        }
    }

    fun selectAll() = mutableState.update { s ->
        if (!s.canSelect) s else s.copy(selected = s.videos.take(BulkChanges.MAX_BULK).map { it.id }.toSet())
    }

    fun clearSelection() = mutableState.update { it.copy(selected = emptySet()) }

    fun consumeNotice() = mutableState.update { it.copy(notice = null) }

    fun bulkEdit(changes: BulkChanges, ids: Collection<String> = mutableState.value.selected) {
        if (!canEdit) return
        act("bulk edit", { repository.bulkUpdate(it, channelId, changes) }, ids) { r -> ContentNotice.Updated(r.succeeded, r.failed) }
    }

    fun delete(ids: Collection<String> = mutableState.value.selected) {
        if (!canDelete) return
        act("delete", { repository.delete(it, channelId) }, ids) { r -> ContentNotice.Deleted(r.succeeded, r.failed) }
    }

    fun restore(ids: Collection<String> = mutableState.value.selected) {
        if (!canDelete) return
        act("restore", { repository.restore(it, channelId) }, ids, softDeleteRoute = true) { r ->
            ContentNotice.Restored(r.succeeded, r.failed)
        }
    }

    /** Asks for a new check of a video that was turned down. */
    fun resubmit(id: String) {
        if (!canReview(id)) return
        mutableState.update { it.copy(busy = true) }
        viewModelScope.launch {
            attempt("studio", "review resubmit") { repository.resubmitReview(id) }.fold(
                onSuccess = { sentToReview(id, R.string.studio_review_resubmitted) },
                onFailure = { e ->
                    val text = if (e.reviewMoved()) R.string.studio_review_changed else R.string.studio_review_resubmit_failed
                    mutableState.update { it.copy(busy = false, notice = ContentNotice.Review(text)) }
                }
            )
            load()
        }
    }

    /** Processes a failed video again, or publishes it again, and says what came of it. */
    fun retry(v: StudioVideo) {
        val retry = mutableState.value.retryOffered(v) ?: return
        if (mutableState.value.busy) return
        mutableState.update { it.copy(busy = true) }
        viewModelScope.launch {
            attempt("studio", "retry failed video") {
                when (retry) {
                    FailureRetry.PROCESS_AGAIN -> outcomeText(repository.reprocess(v.id, channelId))
                    FailureRetry.PUBLISH_AGAIN -> {
                        repository.publishNow(v.id, channelId)
                        R.string.studio_failure_published
                    }
                }
            }.fold(
                onSuccess = { text ->
                    mutableState.update { it.copy(busy = false, notice = ContentNotice.Review(text)) }
                    load()
                },
                onFailure = ::actionFailed
            )
        }
    }

    fun openAppeal(id: String) {
        if (canReview(id)) mutableState.update { it.copy(appeal = AppealState(id)) }
    }

    fun closeAppeal() = mutableState.update { if (it.appeal?.sending == true) it else it.copy(appeal = null) }

    /** Sends the appeal; the dialog (and what was typed) stays when that fails, unless it can't be appealed any more. */
    fun sendAppeal(message: String) {
        val appeal = mutableState.value.appeal ?: return
        if (appeal.sending || mutableState.value.busy || message.isBlank()) return
        mutableState.update { it.copy(busy = true, appeal = appeal.copy(sending = true, failed = false)) }
        viewModelScope.launch {
            attempt("studio", "review appeal") { repository.appealReview(appeal.videoId, message.trim()) }.fold(
                onSuccess = { sentToReview(appeal.videoId, R.string.studio_appeal_sent) },
                onFailure = { e ->
                    mutableState.update {
                        if (e.reviewMoved()) {
                            it.copy(busy = false, appeal = null, notice = ContentNotice.Review(R.string.studio_review_changed))
                        } else {
                            it.copy(busy = false, appeal = it.appeal?.copy(sending = false, failed = true))
                        }
                    }
                }
            )
            load()
        }
    }

    /** One at a time, and only for a video that is still in the list (and editable by this role). */
    private fun canReview(id: String) = canEdit && with(mutableState.value) { !busy && videos.any { it.id == id } }

    /** It left this tab: the row goes now, so nothing more can be sent for it while (or if never) the list reloads. */
    private fun sentToReview(id: String, @StringRes text: Int) = mutableState.update {
        it.copy(
            busy = false,
            appeal = null,
            videos = it.videos.filterNot { v -> v.id == id },
            selected = it.selected - id,
            reviewTabs = it.reviewTabs + ContentStatus.IN_REVIEW,
            notice = ContentNotice.Review(text)
        )
    }

    /** The server's 409: the video is not turned down any more, or was appealed, on another device or by a reviewer. */
    private fun Throwable.reviewMoved() = this is CoreError.Http && code == CONFLICT

    fun deleteForever(id: String) {
        if (!canDelete) return
        val refreshing = stopRefresh() // it could bring the video back
        mutableState.update { it.copy(busy = true) }
        viewModelScope.launch {
            attempt("studio", "delete forever") { repository.deletePermanently(id, channelId) }.fold(
                onSuccess = {
                    mutableState.update {
                        it.copy(
                            busy = false,
                            videos = it.videos.filterNot { v -> v.id == id },
                            selected =
                            it.selected - id,
                            notice = ContentNotice.Deleted(1, 0)
                        )
                    }
                },
                onFailure = { e -> if (e.hidesFeature()) softDeleteGone() else actionFailed(e) }
            )
            if (refreshing) startRefresh(asked = false)
        }
    }

    private fun act(
        what: String,
        call: suspend (List<String>) -> BulkResult,
        ids: Collection<String> = mutableState.value.selected,
        softDeleteRoute: Boolean = false,
        notice: (BulkResult) -> ContentNotice
    ) {
        val list = ids.toList().take(BulkChanges.MAX_BULK)
        if (list.isEmpty()) return
        mutableState.update { it.copy(busy = true) }
        viewModelScope.launch {
            attempt("studio", what) { call(list) }.fold(
                onSuccess = { r ->
                    // Keep the ones that failed selected so the creator can retry them.
                    mutableState.update { it.copy(busy = false, selected = r.failedIds.toSet(), notice = notice(r)) }
                    load()
                },
                onFailure = { e -> if (softDeleteRoute && e.hidesFeature()) softDeleteGone() else actionFailed(e) }
            )
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 400L
        const val SUGGEST_DEBOUNCE_MS = 150L
        const val CONFLICT = 409
        const val BAD_REQUEST = 400
    }
}
