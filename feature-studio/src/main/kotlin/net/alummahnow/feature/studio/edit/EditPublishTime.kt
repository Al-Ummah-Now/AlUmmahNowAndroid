package net.alummahnow.feature.studio.edit

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.VideoEdit
import net.alummahnow.core.bridge.studio.VideoSchedule
import net.alummahnow.core.bridge.studio.needsTerms
import net.alummahnow.design.components.PublishTime
import net.alummahnow.design.format.AunFormat
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.attempt

/** "Schedule Publication" on the edit page, as on the website. */
data class PublishTimeInput(
    /** The time the server has; null when none is set. */
    val schedule: VideoSchedule? = null,
    /** Another time, chosen here and not sent yet. */
    val picked: ZonedDateTime? = null,
    val notifySubscribers: Boolean = true,
    val busy: Boolean = false,
    val note: EditNote? = null
) {
    /** The server takes no other time while it publishes. */
    val canSubmit: Boolean get() = schedule?.isPublishing != true && (picked != null || schedule != null)

    fun at(zone: ZoneId): ZonedDateTime? = picked ?: schedule?.let { AunFormat.parseInstant(it.at)?.atZone(zone) }
}

/**
 * Sets, moves and cancels the time a private video publishes itself, or publishes it now. Each acts at once, apart from
 * the page's Save.
 */
class EditPublishTime internal constructor(
    private val repository: StudioRepository,
    private val channelId: String,
    private val videoId: String,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<VideoEditUiState>,
    private val now: () -> Instant,
    private val zone: () -> ZoneId
) {
    private var reading: Job? = null

    /** What the server refused because the Terms are not accepted. */
    private var refused: (() -> Unit)? = null

    /** The video was read. One that waits for its premiere is published by it, and has no time of its own. */
    internal fun start(video: StudioVideo) {
        reading?.cancel()
        state.update { it.copy(publishTime = if (video.isHeldForPremiere) null else PublishTimeInput(video.schedule)) }
        if (video.isHeldForPremiere || video.isPublic) return
        reading = scope.launch {
            attempt("studio", "video schedule") { repository.videoSchedule(videoId, channelId) }
                .onSuccess { found -> change { it.copy(schedule = found) } }
        }
    }

    fun suggested(): ZonedDateTime = state.value.publishTime?.at(zone()) ?: PublishTime.default(now(), zone())

    fun pick(at: ZonedDateTime) = change { it.copy(picked = at, note = null) }

    fun notifySubscribers(isOn: Boolean) = change { it.copy(notifySubscribers = isOn) }

    fun submit() {
        val input = state.value.publishTime ?: return
        val at = input.at(zone())
        val problem = when {
            at == null -> R.string.studio_schedule_pick
            !at.toInstant().isAfter(now()) -> R.string.studio_schedule_future
            else -> PublishTime.problem(now(), at.toInstant())
        }
        if (at == null || problem != null) {
            change { it.copy(note = problem?.let { text -> EditNote(text, isError = true) }) }
            return
        }
        act(R.string.studio_schedule_failed, ::submit) {
            makePrivate()
            val iso = at.toInstant().toString()
            repository.schedule(videoId, channelId, iso, at.zone.id, input.notifySubscribers, isChange = input.schedule != null)
            change { it.copy(schedule = VideoSchedule(iso), picked = null) }
            R.string.studio_schedule_success
        }
    }

    /** The page asks first. */
    fun cancel() = act(R.string.studio_schedule_cancel_failed, ::cancel) {
        repository.cancelSchedule(videoId, channelId)
        change { it.copy(schedule = null, picked = null) }
        R.string.studio_schedule_cancelled
    }

    fun publishNow() = act(R.string.studio_schedule_publish_failed, ::publishNow) {
        try {
            repository.publishNow(videoId, channelId)
        } catch (e: CoreError.Http) {
            // Published already: the answer to the first try was lost, or its time came
            if (e.code != CONFLICT || readAgain()?.isPublic != true) throw e
        }
        state.update { it.withPublic(true) }
        change { it.copy(schedule = null, picked = null) }
        R.string.studio_schedule_published
    }

    /** The Terms were accepted: what was refused for them is asked again. */
    fun termsAccepted() {
        refused?.invoke()
    }

    /** The page says Private, though that is not saved yet: a video can have a publish time only once it is. */
    private suspend fun makePrivate() {
        val page = state.value
        if (page.original?.isPublic != true || page.form.isPublic) return
        val video = repository.update(videoId, channelId, VideoEdit(isPublic = false))
        state.update { it.copy(original = it.original?.copy(isPublic = false), video = video) }
    }

    private fun act(failure: Int, again: () -> Unit, block: suspend () -> Int) {
        val before = state.value
        if (before.publishTime == null || before.isWorking) return
        reading?.cancel()
        refused = null
        change { it.copy(busy = true, note = null) }
        scope.launch {
            val note = attempt("studio", "publish time") { block() }.fold(
                onSuccess = { EditNote(it) },
                onFailure = { e ->
                    if (e.needsTerms) {
                        refused = again
                        EditNote(R.string.studio_first_terms_required, isError = true, needsTerms = true)
                    } else {
                        // It was changed elsewhere, or its time came: show what is there now
                        if (e is CoreError.NotFound || (e as? CoreError.Http)?.code == CONFLICT) readAgain()
                        EditNote(failure, isError = true)
                    }
                }
            )
            change { it.copy(busy = false, note = note) }
        }
    }

    private suspend fun readAgain(): StudioVideo? =
        attempt("studio", "video") { repository.video(videoId) }.getOrNull()?.also { video ->
            state.update { it.copy(video = video).withPublic(video.isPublic) }
            change { it.copy(schedule = video.schedule) }
        }

    private fun change(transform: (PublishTimeInput) -> PublishTimeInput) =
        state.update { it.copy(publishTime = it.publishTime?.let(transform)) }

    private companion object {
        const val CONFLICT = 409
    }
}
