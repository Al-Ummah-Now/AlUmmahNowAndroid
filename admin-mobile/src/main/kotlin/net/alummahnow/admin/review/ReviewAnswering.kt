package net.alummahnow.admin.review

import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AnsweredBy
import net.alummahnow.core.bridge.admin.FlagAnswer
import net.alummahnow.core.bridge.admin.FlagVerdict
import net.alummahnow.core.bridge.admin.MissedDraft
import net.alummahnow.core.bridge.admin.ReviewAnswers
import net.alummahnow.core.bridge.admin.ReviewError
import net.alummahnow.core.bridge.admin.ReviewService
import net.alummahnow.core.bridge.admin.with

/** Why what was said of the check as a whole was not saved. */
enum class WholeFailure { FAILED, TOO_MANY }

/** What a reviewer can say about the check. */
interface AnswerActions {
    /** Right or wrong, or null to take the answer back. */
    fun answer(flag: String, verdict: FlagVerdict?, reason: String = "")

    /** Says that every finding without an answer is wrong. */
    fun answerRestWrong()

    /** Adds what was missed, or changes it when [replacing]; [onSaved] is called only when the server has it. */
    fun saveMissed(draft: MissedDraft, replacing: String?, onSaved: () -> Unit)
    fun removeMissed(missed: String)

    /** "Nothing was missed", said or taken back. */
    fun setClean(clean: Boolean)
    fun dismissFailure()
}

/** Sends the answers about a review. They never change the video, so none of it needs a claim or a decision. */
class ReviewAnswering(
    private val review: ReviewService,
    private val reviewId: String,
    private val state: MutableStateFlow<ReviewUiState>,
    private val scope: CoroutineScope,
    private val now: () -> Instant
) : AnswerActions {
    private val marked = Channel<List<String>>(Channel.BUFFERED)

    /** The findings [answerRestWrong] was written for, for the way back. */
    val markedWrong: Flow<List<String>> = marked.receiveAsFlow()
    private val mine: AnsweredBy get() = AnsweredBy(now(), isMine = true)

    override fun answer(flag: String, verdict: FlagVerdict?, reason: String) {
        if (flag in state.value.saving) return
        state.update { it.copy(saving = it.saving + flag, unsaved = it.unsaved - flag) }
        scope.launch {
            val failure = failure {
                review.answer(reviewId, listOf(flag), verdict, reason.trim())
                record(listOf(flag), verdict, reason.trim())
            }
            state.update { it.copy(saving = it.saving - flag, unsaved = if (failure == null) it.unsaved else it.unsaved + flag) }
        }
    }

    override fun answerRestWrong() = saveWhole {
        val answered = review.answer(reviewId, null, FlagVerdict.WRONG, null)
        record(answered, FlagVerdict.WRONG)
        state.update { it.copy(unsaved = it.unsaved - answered.toSet()) }
        if (answered.isNotEmpty()) marked.send(answered)
    }

    /** False when it could not be taken back. */
    suspend fun takeBack(answered: List<String>): Boolean = failure {
        record(review.answer(reviewId, answered, null, null), null)
    } == null

    private fun record(flags: List<String>, verdict: FlagVerdict?, reason: String = "") {
        val answer = verdict?.let { FlagAnswer(it, reason.ifEmpty { null }, mine) }
        state.update { shown ->
            val findings = shown.detail?.findings?.map { if (it.id in flags) it.copy(answer = answer) else it }.orEmpty()
            shown.copy(detail = shown.detail?.copy(findings = findings))
        }
    }

    override fun saveMissed(draft: MissedDraft, replacing: String?, onSaved: () -> Unit) = saveWhole {
        val saved = review.saveMissed(reviewId, draft, replacing)
        // Something was missed, so "nothing was missed" is gone.
        change { ReviewAnswers(it.missed.with(saved)) }
        onSaved()
    }

    override fun removeMissed(missed: String) = saveWhole {
        review.removeMissed(reviewId, missed)
        change { all -> all.copy(missed = all.missed.filter { it.id != missed }) }
    }

    override fun setClean(clean: Boolean) = saveWhole {
        review.setClean(reviewId, clean)
        change { it.copy(clean = if (clean) mine else null) }
    }

    override fun dismissFailure() = state.update { it.copy(wholeFailure = null) }

    private fun change(to: (ReviewAnswers) -> ReviewAnswers) =
        state.update { shown -> shown.copy(detail = shown.detail?.copy(answers = to(shown.detail.answers ?: ReviewAnswers()))) }

    private fun saveWhole(work: suspend () -> Unit) {
        if (state.value.isSavingWhole) return
        state.update { it.copy(isSavingWhole = true, wholeFailure = null) }
        scope.launch {
            val why = failure(work)?.let { if (it is ReviewError.TooMany) WholeFailure.TOO_MANY else WholeFailure.FAILED }
            state.update { it.copy(isSavingWhole = false, wholeFailure = why) }
        }
    }

    private suspend fun failure(work: suspend () -> Unit): Exception? {
        val failure = try {
            work()
            null
        } catch (e: CoreError) {
            e
        } catch (e: ReviewError) {
            e
        }
        if (failure != null) AunLog.w("review", "answer not saved", "type" to failure.javaClass.simpleName)
        return failure
    }
}
