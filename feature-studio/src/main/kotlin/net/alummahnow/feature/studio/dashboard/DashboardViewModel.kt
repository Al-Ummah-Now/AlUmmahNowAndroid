package net.alummahnow.feature.studio.dashboard

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.CommentModeration
import net.alummahnow.core.bridge.studio.CommentReportReason
import net.alummahnow.core.bridge.studio.CommentsSummary
import net.alummahnow.core.bridge.studio.ContentCounts
import net.alummahnow.core.bridge.studio.ContentQuery
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.CreatorAccess
import net.alummahnow.core.bridge.studio.HeldComment
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.hidesFeature
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.attempt
import net.alummahnow.feature.studio.studioMessage

/** One Dashboard section: not there for this person, loaded (possibly empty), or failed to load. */
sealed interface DashboardSection<out T> {
    data object Hidden : DashboardSection<Nothing>
    data class Ready<T>(val value: T) : DashboardSection<T>
    data class Failed(@param:StringRes val message: Int) : DashboardSection<Nothing>
}

sealed interface HeldCommentAction {
    data object Approve : HeldCommentAction
    data object Remove : HeldCommentAction

    /** Refuses the new text of a public comment, which stays up with the one everyone sees. */
    data object KeepText : HeldCommentAction
    data object HideAuthor : HeldCommentAction
    data class Report(val reason: CommentReportReason, val details: String?) : HeldCommentAction
}

sealed interface DashboardUiState {
    data object Loading : DashboardUiState

    /**
     * What the Dashboard shows. Every section hides itself when the server says it is not there; a section with no
     * data shows a plain empty state, so the page is never a void.
     */
    data class Content(
        val access: CreatorAccess?,
        val counts: ContentCounts?,
        val recent: DashboardSection<List<StudioVideo>> = DashboardSection.Hidden,
        val comments: DashboardSection<CommentsSummary> = DashboardSection.Hidden,
        val drafts: DashboardSection<List<StudioVideo>> = DashboardSection.Hidden,
        val scheduled: DashboardSection<List<StudioVideo>> = DashboardSection.Hidden,
        val pendingComments: Set<String> = emptySet(),
        /** Changed by their writer while the creator was deciding: the new text is shown, to decide on again. */
        val changedComments: Set<String> = emptySet(),
        val loadingMoreComments: Boolean = false,
        @param:StringRes val commentMessage: Int? = null,
        val commentError: Boolean = false
    ) : DashboardUiState {
        /** A video is being processed: its status changes without anyone doing anything here. */
        val isProcessing: Boolean
            get() = (counts?.processing ?: 0) > 0 ||
                (recent as? DashboardSection.Ready)?.value.orEmpty().any { it.status == ContentStatus.PROCESSING }

        /** Nothing is left once every section is hidden: Studio drops the Dashboard and opens Content first. */
        val nothingLeft: Boolean
            get() = access?.canUpload != true &&
                counts == null &&
                listOf(recent, comments, drafts, scheduled).all { it == DashboardSection.Hidden }
    }

    data class Error(@param:StringRes val message: Int) : DashboardUiState
}

/**
 * The channel Dashboard: upload status, counts, recent videos with their status, comments waiting for review,
 * drafts and scheduled videos. Every load ends in content, a hidden section or an error, never an endless spinner:
 * a "not here" answer (404, `feature_off`, 402, 403) hides its section, any other failure says so with a retry, and
 * a cancelled load that nothing replaced ends in an error with a retry.
 */
class DashboardViewModel(
    private val repository: StudioRepository,
    private val channelId: String,
    private val canModerateComments: Boolean = true
) : ViewModel() {
    private val mutableState = MutableStateFlow<DashboardUiState>(DashboardUiState.Loading)
    val state: StateFlow<DashboardUiState> = mutableState.asStateFlow()
    private var job: Job? = null
    private var refreshJob: Job? = null

    /** More held comments than the first page are shown: reading that page again would take them away. */
    private var hasMoreComments = false

    private val hiddenAuthors = mutableSetOf<String>()
    private val hiddenCommentIds = mutableSetOf<String>()

    init {
        load()
    }

    fun actOnComment(commentId: String, action: HeldCommentAction) {
        val state = commentActionState() ?: return
        val summary = (state.comments as? DashboardSection.Ready)?.value ?: return
        val comment = summary.items.firstOrNull { it.id == commentId } ?: return
        val ids = affectedCommentIds(summary, comment, action)
        if (ids.isEmpty() || ids.any { it in state.pendingComments }) return
        mutableState.value = state.copy(pendingComments = state.pendingComments + ids, commentMessage = null)
        viewModelScope.launch {
            try {
                val outcome = attempt("studio", "held comment action") {
                    submitCommentAction(comment, action)
                }
                applyCommentOutcome(action, ids, outcome)
            } finally {
                val current = mutableState.value as? DashboardUiState.Content
                if (current != null) mutableState.value = current.copy(pendingComments = current.pendingComments - ids)
            }
        }
    }

    private fun applyCommentOutcome(action: HeldCommentAction, ids: Set<String>, outcome: Result<Int>) {
        val current = mutableState.value as? DashboardUiState.Content ?: return
        val summary = (current.comments as? DashboardSection.Ready)?.value ?: return
        val failure = outcome.exceptionOrNull()
        if (failure is StudioError.FeatureOff) {
            mutableState.value = current.copy(comments = DashboardSection.Hidden, commentMessage = null, commentError = false)
            return
        }
        if (failure is StudioError.CommentChanged) {
            val now = failure.current
            mutableState.value = current.copy(
                comments = DashboardSection.Ready(summary.copy(items = summary.items.map { if (it.id == now.id) now else it })),
                changedComments = current.changedComments + now.id,
                commentMessage = R.string.studio_held_text_changed,
                commentError = true
            )
            return
        }
        val updated = if (failure == null && action !is HeldCommentAction.Report) {
            if (action == HeldCommentAction.HideAuthor) hiddenCommentIds += ids
            val remaining = summary.items.filterNot { it.id in ids }
            summary.copy(items = remaining, held = summary.held - (summary.items.size - remaining.size))
        } else {
            summary
        }
        mutableState.value = current.copy(
            comments = DashboardSection.Ready(updated),
            commentMessage = failure?.studioMessage() ?: outcome.getOrNull(),
            commentError = failure != null
        )
    }

    private fun commentActionState(): DashboardUiState.Content? =
        if (!canModerateComments) null else (mutableState.value as? DashboardUiState.Content)?.takeUnless { it.loadingMoreComments }

    private fun affectedCommentIds(summary: CommentsSummary, comment: HeldComment, action: HeldCommentAction): Set<String> =
        when (action) {
            HeldCommentAction.Approve, HeldCommentAction.Remove, HeldCommentAction.KeepText ->
                if (comment.canModerate) setOf(comment.id) else emptySet()
            HeldCommentAction.HideAuthor -> if (comment.authorId == null) {
                emptySet()
            } else {
                summary.items.filter { it.authorId == comment.authorId }.map(HeldComment::id).toSet()
            }
            is HeldCommentAction.Report -> setOf(comment.id)
        }

    private suspend fun submitCommentAction(comment: HeldComment, action: HeldCommentAction): Int =
        when (action) {
            HeldCommentAction.Approve -> {
                repository.moderateComment(channelId, comment, CommentModeration.APPROVE)
                R.string.studio_held_approved
            }
            HeldCommentAction.Remove -> {
                repository.moderateComment(channelId, comment, CommentModeration.REMOVE)
                R.string.studio_held_removed
            }
            HeldCommentAction.KeepText -> {
                repository.moderateComment(channelId, comment, CommentModeration.KEEP_TEXT)
                R.string.studio_held_text_kept
            }
            HeldCommentAction.HideAuthor -> {
                val authorId = requireNotNull(comment.authorId)
                repository.hideCommentAuthor(channelId, authorId)
                hiddenAuthors += authorId
                R.string.studio_held_hidden
            }
            is HeldCommentAction.Report -> {
                repository.reportComment(comment.id, action.reason, action.details)
                R.string.studio_held_reported
            }
        }

    fun loadMoreComments() {
        val state = (mutableState.value as? DashboardUiState.Content)?.takeIf { canModerateComments } ?: return
        val summary = (state.comments as? DashboardSection.Ready)?.value ?: return
        val cursor = summary.nextCursor ?: return
        if (state.loadingMoreComments || state.pendingComments.isNotEmpty()) return
        mutableState.value = state.copy(loadingMoreComments = true, commentMessage = null)
        viewModelScope.launch {
            try {
                val answer = attempt("studio", "more held comments") { repository.commentsSummary(channelId, cursor) }
                // The rest of the page may have been read again meanwhile.
                val current = mutableState.value as? DashboardUiState.Content ?: return@launch
                mutableState.value = answer.fold(
                    onSuccess = { page ->
                        hasMoreComments = true
                        current.copy(comments = DashboardSection.Ready(mergeHeldPage(summary.items, page)))
                    },
                    onFailure = { current.copy(commentMessage = it.studioMessage(), commentError = true) }
                )
            } finally {
                val current = mutableState.value as? DashboardUiState.Content
                if (current?.loadingMoreComments == true) mutableState.value = current.copy(loadingMoreComments = false)
            }
        }
    }

    private fun mergeHeldPage(previous: List<HeldComment>, page: CommentsSummary): CommentsSummary {
        val items = visibleHeldComments((previous + page.items).distinctBy(HeldComment::id))
        val held = if (page.nextCursor == null) items.size else (page.held - hiddenCommentIds.size).coerceAtLeast(items.size)
        return page.copy(items = items, held = held)
    }

    private fun visibleHeldComments(items: List<HeldComment>): List<HeldComment> = items.filter { comment ->
        val hidden = comment.authorId in hiddenAuthors
        if (hidden) hiddenCommentIds += comment.id
        !hidden
    }

    private fun commentRequestInFlight(): Boolean {
        val state = mutableState.value as? DashboardUiState.Content ?: return false
        return state.loadingMoreComments || state.pendingComments.isNotEmpty()
    }

    fun load() {
        if (commentRequestInFlight()) return
        refreshJob?.cancel()
        job?.cancel()
        hasMoreComments = false
        mutableState.value = DashboardUiState.Loading
        val current = viewModelScope.launch { show(read(), before = null) }
        job = current
        // A load cancelled without a newer one in its place (a call that timed out by cancellation, for example) must
        // not leave the spinner up.
        current.invokeOnCompletion { cause ->
            if (cause is CancellationException && job === current && mutableState.value == DashboardUiState.Loading) {
                mutableState.value = DashboardUiState.Error(net.alummahnow.design.R.string.aun_error_generic)
            }
        }
    }

    /**
     * Reads everything again behind what is shown, so a video uploaded or finished since is counted without a blank page
     * in between; what can't be read stays as it was. A read that is on its way is new enough, except for a change it may
     * have missed: [evenIfLoading] reads again after it.
     */
    fun refresh(evenIfLoading: Boolean = false) {
        val reading = job?.isActive == true || refreshJob?.isActive == true
        if (evenIfLoading || !reading) startRefresh(asked = false)
    }

    /** [refresh] for a person who pulled the page down: it ends with the answer. The message says what could not be read. */
    @StringRes
    suspend fun pull(): Int? {
        hasMoreComments = false
        return startRefresh(asked = true).await()
    }

    private fun startRefresh(asked: Boolean): Deferred<Int?> {
        refreshJob?.cancel()
        val current = viewModelScope.async {
            job?.join()
            val before = mutableState.value as? DashboardUiState.Content
            show(read(), before, asked)
        }
        refreshJob = current
        return current
    }

    /** One answer of the server for every section. */
    private class Reading(
        val access: CreatorAccess?,
        val counts: DashboardSection<ContentCounts?>,
        val recent: DashboardSection<List<StudioVideo>>,
        val comments: DashboardSection<CommentsSummary>,
        val drafts: DashboardSection<List<StudioVideo>>,
        val scheduled: DashboardSection<List<StudioVideo>>
    ) {
        private val sections = listOf(counts, recent, comments, drafts, scheduled)
        val failures = sections.filterIsInstance<DashboardSection.Failed>()
        val isAllFailed get() = failures.size == sections.size
    }

    private suspend fun read(): Reading = coroutineScope {
        val access = async { attempt("studio", "creator access") { repository.creatorAccess() }.getOrNull() }
        val counts = async { section("counts") { repository.counts(channelId) } }
        val processing = async { attempt("studio", "processing") { list(ContentStatus.PROCESSING) } }
        val published = async { attempt("studio", "published") { list(ContentStatus.PUBLISHED) } }
        val recent = async {
            section("recent") {
                // A video that waits for review, or was turned down, is a recent upload too.
                val reviewed = (counts.await() as? DashboardSection.Ready)?.value
                val held = if ((reviewed?.inReview ?: 0) > 0) list(ContentStatus.IN_REVIEW) else emptyList()
                val rejected = if ((reviewed?.notApproved ?: 0) > 0) list(ContentStatus.NOT_APPROVED) else emptyList()
                (processing.await().getOrThrow() + held + rejected + published.await().getOrThrow())
                    .sortedByDescending { it.createdAt.orEmpty() }
                    .take(SECTION_SIZE)
            }
        }
        val comments = async {
            if (canModerateComments) section("held comments") { repository.commentsSummary(channelId) } else DashboardSection.Hidden
        }
        val drafts = async { section("drafts") { list(ContentStatus.DRAFTS) } }
        val scheduled = async { section("scheduled") { list(ContentStatus.SCHEDULED) } }
        Reading(
            access = access.await(),
            counts = counts.await().let { if (it is DashboardSection.Ready && it.value == null) DashboardSection.Hidden else it },
            recent = recent.await(),
            comments = comments.await(),
            drafts = drafts.await(),
            scheduled = scheduled.await()
        )
    }

    /** Shows [new] in place of what is there; [before] is what was there when it was asked for. The first failure's message. */
    @StringRes
    private fun show(new: Reading, before: DashboardUiState.Content?, asked: Boolean = false): Int? {
        val shown = mutableState.value as? DashboardUiState.Content
        val failure = new.failures.firstOrNull()?.message
        if (failure != null && new.isAllFailed) {
            if (shown == null) mutableState.value = DashboardUiState.Error(failure)
            return failure
        }
        // Comments decided on since [new] was asked for are not in it, so what is shown is newer.
        val keepsComments = shown != null && (hasMoreComments || commentRequestInFlight() || shown.comments !== before?.comments)
        val next = shown ?: DashboardUiState.Content(access = null, counts = null)
        val comments = if (keepsComments) next.comments else firstHeldPage(new.comments).orKept(next.comments)
        val rewritten = rewrittenComments(next.comments, comments)
        mutableState.value = next.copy(
            access = new.access ?: next.access,
            counts = when (new.counts) {
                is DashboardSection.Ready -> new.counts.value
                is DashboardSection.Failed -> next.counts
                DashboardSection.Hidden -> null
            },
            recent = new.recent.orKept(next.recent),
            comments = if (asked) comments else comments.withTextOf(rewritten),
            changedComments = if (asked) next.changedComments + rewritten.keys else next.changedComments,
            drafts = new.drafts.orKept(next.drafts),
            scheduled = new.scheduled.orKept(next.scheduled)
        )
        return failure
    }

    private fun firstHeldPage(section: DashboardSection<CommentsSummary>): DashboardSection<CommentsSummary> {
        if (section !is DashboardSection.Ready) return section
        hiddenCommentIds.clear()
        return DashboardSection.Ready(mergeHeldPage(emptyList(), section.value))
    }

    /** The comments of [shown] that have another text in [now], as they are shown. */
    private fun rewrittenComments(
        shown: DashboardSection<CommentsSummary>,
        now: DashboardSection<CommentsSummary>
    ): Map<String, HeldComment> {
        val before = (shown as? DashboardSection.Ready)?.value?.items.orEmpty().associateBy { it.id }
        return (now as? DashboardSection.Ready)?.value?.items.orEmpty().mapNotNull { comment ->
            before[comment.id]?.takeIf { it.text != comment.text || it.textVersion != comment.textVersion }
        }.associateBy { it.id }
    }

    /**
     * Nobody decides on a text they did not read: while nobody asked for new ones, a comment keeps the text on the screen
     * and its version, so the server still refuses a decision on an old one and the new text is then shown.
     */
    private fun DashboardSection<CommentsSummary>.withTextOf(shown: Map<String, HeldComment>): DashboardSection<CommentsSummary> =
        if (this is DashboardSection.Ready && shown.isNotEmpty()) {
            DashboardSection.Ready(value.copy(items = value.items.map { shown[it.id] ?: it }))
        } else {
            this
        }

    /** A section that can't be read again stays as it was. */
    private fun <T> DashboardSection<T>.orKept(shown: DashboardSection<T>): DashboardSection<T> =
        if (this is DashboardSection.Failed && shown is DashboardSection.Ready) shown else this

    private suspend fun list(status: ContentStatus): List<StudioVideo> =
        repository.content(ContentQuery(channelId, status, limit = SECTION_SIZE)).items

    private suspend fun <T> section(what: String, block: suspend () -> T): DashboardSection<T> =
        attempt("studio", what) { block() }.fold(
            onSuccess = { DashboardSection.Ready(it) },
            onFailure = { e -> if (e.isNotHere()) DashboardSection.Hidden else DashboardSection.Failed(e.studioMessage()) }
        )

    private companion object {
        const val SECTION_SIZE = 5
    }
}

/** "This section is not there for you": off, not deployed, outside the plan, or not your role on this channel. */
private fun Throwable.isNotHere(): Boolean = hidesFeature() || this is StudioError.Forbidden || this is CoreError.NotFound
