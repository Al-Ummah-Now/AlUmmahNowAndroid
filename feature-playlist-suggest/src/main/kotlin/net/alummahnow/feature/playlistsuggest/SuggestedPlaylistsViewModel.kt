package net.alummahnow.feature.playlistsuggest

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
import net.alummahnow.core.bridge.playlistsuggest.PlaylistSuggestRepository
import net.alummahnow.core.bridge.playlistsuggest.SuggestJob
import net.alummahnow.core.bridge.playlistsuggest.SuggestJobStatus
import net.alummahnow.core.bridge.playlistsuggest.SuggestVisibility
import net.alummahnow.core.bridge.playlistsuggest.Suggestion
import net.alummahnow.core.bridge.playlistsuggest.SuggestionStatus
import net.alummahnow.core.bridge.playlistsuggest.SuggestionSummary
import net.alummahnow.design.R as DesignR

/** The draft open under a card: its videos (all ticked), names in both languages and visibility. */
data class SuggestionReview(
    val id: String,
    val suggestion: Suggestion? = null,
    val loading: Boolean = true,
    @param:StringRes val loadError: Int? = null,
    val ticked: Set<String> = emptySet(),
    val titleEn: String = "",
    val titleAr: String = "",
    val visibility: SuggestVisibility = SuggestVisibility.PUBLIC,
    val creating: Boolean = false,
    /** A missing name or no ticked video, shown under the form when Create is pressed. */
    @param:StringRes val validation: Int? = null,
    @param:StringRes val createError: Int? = null
) {
    /** Ticked videos in the suggestion's order: the new playlist's order. */
    val tickedInOrder: List<String> get() = suggestion?.members?.map { it.id }?.filter { it in ticked }.orEmpty()
    val allTicked: Boolean get() = suggestion != null && suggestion.members.all { it.id in ticked }
}

/** "Created “name”" with Open playlist, after a suggestion became a playlist. */
data class CreatedNotice(val playlistId: String, val name: String, val nameEn: String? = null, val nameAr: String? = null) {
    /** The name in the UI language when the creator gave one, so an Arabic line never carries a Latin name it need not. */
    fun nameIn(language: String): String = when (language) {
        "ar" -> nameAr
        "en" -> nameEn
        else -> null
    }?.takeIf { it.isNotBlank() } ?: name
}

data class SuggestedPlaylistsUiState(
    val status: SuggestionStatus = SuggestionStatus.OPEN,
    val items: List<SuggestionSummary> = emptyList(),
    val nextCursor: String? = null,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    @param:StringRes val loadError: Int? = null,
    val lastScannedAt: String? = null,
    val scanJob: SuggestJob? = null,
    val scanFailed: Boolean = false,
    val review: SuggestionReview? = null,
    /** Suggestions with a Not now / Show again in flight. */
    val busyIds: Set<String> = emptySet(),
    @param:StringRes val notice: Int? = null,
    val created: CreatedNotice? = null
) {
    val scanning: Boolean get() = scanJob?.status?.isActive == true
}

/**
 * Studio › Playlists › Suggested (wiki AUN-PLAYLIST-SUGGEST § Screens): the list with its Suggested / Not now filter,
 * Find suggestions with the scan's progress, the in-place review, Create playlist, Not now and Show again.
 */
class SuggestedPlaylistsViewModel(
    private val repository: PlaylistSuggestRepository,
    private val channelId: String,
    private val onFeatureOff: () -> Unit = {}
) : ViewModel() {
    private val mutable = MutableStateFlow(SuggestedPlaylistsUiState())
    val state: StateFlow<SuggestedPlaylistsUiState> = mutable.asStateFlow()

    private var listJob: Job? = null
    private var scanJob: Job? = null
    private var reviewJob: Job? = null

    init {
        load()
    }

    fun selectStatus(status: SuggestionStatus) {
        if (mutable.value.status == status) return
        mutable.update { it.copy(status = status, review = null, items = emptyList(), nextCursor = null, created = null) }
        load()
    }

    fun retry() = load()

    private fun load() {
        listJob?.cancel()
        val status = mutable.value.status
        mutable.update { it.copy(loading = true, loadError = null) }
        listJob = viewModelScope.launch {
            runCatching { repository.list(channelId, status) }
                .onSuccess { page ->
                    mutable.update {
                        it.copy(
                            items = page.items,
                            nextCursor = page.nextCursor,
                            loading = false,
                            lastScannedAt = page.lastScannedAt,
                            scanJob = page.activeJob?.takeIf { job -> job.status.isActive } ?: it.scanJob
                        )
                    }
                    page.activeJob?.takeIf { it.status.isActive && scanJob?.isActive != true }?.let(::follow)
                }
                .onFailure { e -> fail(e) { s -> s.copy(loading = false, loadError = e.suggestMessageRes(R.string.pls_load_failed)) } }
        }
    }

    fun loadMore() {
        val s = mutable.value
        val cursor = s.nextCursor ?: return
        if (s.loadingMore) return
        mutable.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            runCatching { repository.list(channelId, s.status, cursor) }
                .onSuccess { page ->
                    mutable.update { st ->
                        val known = st.items.map { it.id }.toSet()
                        st.copy(items = st.items + page.items.filter { it.id !in known }, nextCursor = page.nextCursor, loadingMore = false)
                    }
                }
                .onFailure { e -> fail(e) { st -> st.copy(loadingMore = false, notice = e.suggestMessageRes(R.string.pls_load_failed)) } }
        }
    }

    /** Find suggestions: queues a scan, follows it, then lists again. */
    fun findSuggestions() {
        if (mutable.value.scanning) return
        mutable.update { it.copy(scanFailed = false) }
        viewModelScope.launch {
            runCatching { repository.scan(channelId) }
                .onSuccess(::follow)
                .onFailure { e -> fail(e) { s -> s.copy(scanFailed = true) } }
        }
    }

    private fun follow(job: SuggestJob) {
        mutable.update { it.copy(scanJob = job, scanFailed = false) }
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            val result = runCatching { repository.pollJob(job, channelId) }
            val done = result.getOrNull()
            mutable.update { it.copy(scanJob = null) }
            when {
                done?.status == SuggestJobStatus.SUCCEEDED -> load()
                done != null -> {
                    AunLog.w(TAG, "scan ended", "status" to done.status.name, "code" to done.errorCode)
                    mutable.update { it.copy(scanFailed = true) }
                }
                else -> result.exceptionOrNull()?.let { e -> fail(e) { s -> s.copy(scanFailed = true) } }
            }
        }
    }

    /** Review: opens the draft under its card, all videos ticked, names prefilled (D12). Review again hides it. */
    fun toggleReview(id: String) {
        if (mutable.value.review?.id == id) {
            hideReview()
            return
        }
        reviewJob?.cancel()
        mutable.update { it.copy(review = SuggestionReview(id), created = null) }
        reviewJob = viewModelScope.launch {
            runCatching { repository.suggestion(id, channelId) }
                .onSuccess { s ->
                    val summary = s.summary
                    val en = summary.titleEn?.trim().orEmpty()
                    val ar = summary.titleAr?.trim().orEmpty()
                    mutable.updateReview(id) {
                        it.copy(
                            suggestion = s,
                            loading = false,
                            ticked = s.members.map { m -> m.id }.toSet(),
                            titleEn = en.ifEmpty { if (ar.isEmpty()) summary.title else "" },
                            titleAr = ar
                        )
                    }
                }
                .onFailure { e ->
                    fail(e) { st ->
                        if (st.review?.id !=
                            id
                        ) {
                            st
                        } else {
                            st.copy(review = st.review.copy(loading = false, loadError = e.suggestMessageRes(R.string.pls_load_failed)))
                        }
                    }
                }
        }
    }

    fun retryReview() {
        val id = mutable.value.review?.id ?: return
        mutable.update { it.copy(review = null) }
        toggleReview(id)
    }

    fun hideReview() {
        reviewJob?.cancel()
        mutable.update { it.copy(review = null) }
    }

    fun toggleMember(videoId: String) = editReview { r ->
        r.copy(ticked = if (videoId in r.ticked) r.ticked - videoId else r.ticked + videoId, validation = null)
    }

    fun setAllTicked(ticked: Boolean) = editReview { r ->
        r.copy(ticked = if (ticked) r.suggestion?.members?.map { it.id }?.toSet().orEmpty() else emptySet(), validation = null)
    }

    fun setTitleEn(text: String) = editReview { it.copy(titleEn = text.take(MAX_TITLE), validation = null) }

    fun setTitleAr(text: String) = editReview { it.copy(titleAr = text.take(MAX_TITLE), validation = null) }

    fun setVisibility(visibility: SuggestVisibility) = editReview { it.copy(visibility = visibility) }

    private fun editReview(change: (SuggestionReview) -> SuggestionReview) {
        mutable.update { s -> s.review?.takeIf { !it.creating }?.let { s.copy(review = change(it)) } ?: s }
    }

    /** Create playlist: the ticked videos in order, then records the suggestion as created (D11). */
    fun create() {
        val r = mutable.value.review ?: return
        val suggestion = r.suggestion ?: return
        if (r.creating) return
        val validation = when {
            r.titleEn.isBlank() && r.titleAr.isBlank() -> R.string.pls_name_required
            r.ticked.isEmpty() -> R.string.pls_none_ticked
            else -> null
        }
        if (validation != null) {
            editReview { it.copy(validation = validation) }
            return
        }
        val ids = r.tickedInOrder
        mutable.updateReview(r.id) { it.copy(creating = true, createError = null) }
        viewModelScope.launch {
            runCatching { repository.createPlaylist(channelId, r.titleEn, r.titleAr, r.visibility, ids) }
                .onSuccess { playlist ->
                    // If accept fails the server still hides the suggestion once the playlist holds its videos (D8).
                    runCatching { repository.accept(suggestion.summary.id, channelId, playlist.id) }
                        .onFailure { e ->
                            if (e is CancellationException) throw e
                            AunLog.w(TAG, "accept failed", "type" to e.javaClass.simpleName)
                        }
                    mutable.update { s ->
                        s.copy(
                            review = null,
                            items = s.items.filterNot { it.id == r.id },
                            created = CreatedNotice(
                                playlistId = playlist.id,
                                name = playlist.title.ifBlank { r.titleEn.ifBlank { r.titleAr } },
                                nameEn = r.titleEn.trim().ifBlank { null },
                                nameAr = r.titleAr.trim().ifBlank { null }
                            )
                        )
                    }
                }
                .onFailure { e ->
                    fail(e) { s ->
                        if (s.review?.id != r.id) {
                            s
                        } else {
                            s.copy(review = s.review.copy(creating = false, createError = e.suggestMessageRes(R.string.pls_create_failed)))
                        }
                    }
                }
        }
    }

    /** Not now: sets the suggestion aside for the whole team (D10). */
    fun notNow(summary: SuggestionSummary) = decide(summary.id) {
        repository.dismiss(summary.id, channelId, summary.revision)
    }

    /** Show again. */
    fun showAgain(summary: SuggestionSummary) = decide(summary.id) {
        repository.restore(summary.id, channelId)
    }

    private fun decide(id: String, call: suspend () -> Unit) {
        if (id in mutable.value.busyIds) return
        mutable.update { it.copy(busyIds = it.busyIds + id) }
        viewModelScope.launch {
            runCatching { call() }
                .onSuccess {
                    mutable.update { s ->
                        s.copy(
                            busyIds = s.busyIds - id,
                            items = s.items.filterNot { it.id == id },
                            review = s.review?.takeIf { it.id != id }
                        )
                    }
                }
                .onFailure { e ->
                    if (e.isStaleSuggestion()) {
                        mutable.update { it.copy(busyIds = it.busyIds - id, notice = R.string.pls_err_stale) }
                        load()
                    } else {
                        fail(e) { s -> s.copy(busyIds = s.busyIds - id, notice = e.suggestMessageRes(DesignR.string.aun_error_generic)) }
                    }
                }
        }
    }

    fun clearNotice() = mutable.update { it.copy(notice = null) }

    fun clearCreated() = mutable.update { it.copy(created = null) }

    private inline fun fail(e: Throwable, change: (SuggestedPlaylistsUiState) -> SuggestedPlaylistsUiState) {
        if (e is CancellationException) throw e
        if (e.isSuggestFeatureOff()) {
            onFeatureOff()
            return
        }
        AunLog.w(TAG, "request failed", "type" to e.javaClass.simpleName)
        mutable.update(change)
    }

    private fun MutableStateFlow<SuggestedPlaylistsUiState>.updateReview(id: String, change: (SuggestionReview) -> SuggestionReview) =
        update { s -> s.review?.takeIf { it.id == id }?.let { s.copy(review = change(it)) } ?: s }

    private companion object {
        const val TAG = "playlist-suggest"

        /** The playlist title limit of `POST /api/playlists`. */
        const val MAX_TITLE = 200
    }
}
