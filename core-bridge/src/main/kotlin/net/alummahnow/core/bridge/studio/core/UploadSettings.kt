package net.alummahnow.core.bridge.studio.core

import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.UploadNotice
import net.alummahnow.core.bridge.studio.VideoEdit

/** What `upload/initiate` does not take: each is sent by itself once the video is there, and ends by itself. */
@Serializable
internal enum class SettingsStep { LANGUAGE, PLAYLISTS, COLLABORATORS, SCHEDULE }

/** What to do after an engine upload finishes (keyed by engine upload id). */
@Serializable
internal data class UploadFollowUp(
    val uploadId: String,
    val stagedPath: String,
    val draft: PendingUpload,
    val applied: Boolean = false,
    /** Sent, or refused for good: never sent again. */
    val ended: Set<SettingsStep> = emptySet(),
    /** What the person is told about a refused one. */
    val notice: UploadNotice? = null,
    /** How often a busy server sent it away. */
    val tries: Int = 0
) {
    fun ended(step: SettingsStep, told: UploadNotice?): UploadFollowUp = copy(
        ended = ended + step,
        // The one with something to do comes first
        notice = listOfNotNull(notice, told).minByOrNull { it.ordinal }
    )

    /** Sent away by a busy server once more. One that never gets to it does not keep the phone working for ever. */
    fun sentAway(): UploadFollowUp = copy(tries = tries + 1).let {
        if (it.isGivenUp) it.copy(notice = it.notice ?: UploadNotice.SETTINGS_NOT_SAVED) else it
    }

    val isGivenUp: Boolean get() = tries >= MAX_SETTLE_TRIES

    /** With another publish time, which is sent although the first one was refused. */
    fun publishingAt(iso: String, timezone: String) = copy(
        draft = draft.copy(scheduleAtIso = iso, timezone = timezone),
        applied = false,
        ended = ended - SettingsStep.SCHEDULE,
        notice = null,
        tries = 0
    )
}

/**
 * Sends the settings of a finished upload that have not [UploadFollowUp.ended]. A refusal that will not change ends its
 * own step only, and the others are still sent. Repositories are only opened for what the person chose.
 *
 * Throws what stands in the way when something is left: [CoreError.Network] at once, a busy server ([isBusy]) after the
 * other steps were sent.
 */
internal suspend fun applyAfterUpload(
    videoId: String,
    f: UploadFollowUp,
    repositoryFor: (userId: String) -> StudioRepository,
    collaborationsFor: (userId: String) -> CollaborationsRepository?,
    now: () -> Long,
    onEnded: suspend (SettingsStep, UploadNotice?) -> Unit
) {
    val d = f.draft
    val repo by lazy { repositoryFor(d.userId) }
    var left: Throwable? = null

    suspend fun step(step: SettingsStep, wanted: Boolean, send: suspend () -> Unit) {
        if (!wanted || step in f.ended) return
        val refused = try {
            send()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            if (e is CoreError.Network || e is CoreError.NotSignedIn) throw e
            if (e.isBusy()) {
                left = e
                return
            }
            AunLog.w("upload", "post-upload setting refused", "step" to step.name, "code" to serverCode(e).orEmpty())
            e
        }
        onEnded(step, refused?.let { noticeFor(step, it, d.scheduleAtIso, now()) })
    }

    step(SettingsStep.LANGUAGE, d.language != null) { repo.update(videoId, d.channelId, VideoEdit(language = d.language)) }
    step(SettingsStep.PLAYLISTS, d.playlistIds.isNotEmpty()) {
        repo.addToPlaylists(videoId, d.channelId, d.playlistIds, "${d.batchId}-${d.index}")
    }
    // Before the schedule, as on Desktop: a video that is not published yet can have its invitations out
    step(SettingsStep.COLLABORATORS, d.collaborators.isNotEmpty()) {
        collaborationsFor(d.userId)?.inviteAfterUpload(videoId, d.channelId, d.collaborators)
    }
    d.scheduleAtIso?.let { at ->
        step(SettingsStep.SCHEDULE, true) { repo.schedule(videoId, d.channelId, at, d.timezone ?: "UTC") }
    }
    left?.let { throw it }
    AunLog.i("upload", "post-upload settings ended")
}

/** The refusal in the words of the row; null when there is nothing to say: it is so already, or not for this person. */
private fun noticeFor(step: SettingsStep, e: Throwable, scheduleAtIso: String?, now: Long): UploadNotice? {
    val code = serverCode(e)
    return when {
        e is StudioError.FeatureOff || e is StudioError.UpgradeRequired -> null
        // The answer to the first try was lost and the video is scheduled, or it is public or a premiere already
        step == SettingsStep.SCHEDULE && code in SCHEDULED_ALREADY -> null
        step == SettingsStep.SCHEDULE && code == DATE_REFUSED && isNear(scheduleAtIso, now) -> UploadNotice.PUBLISH_TIME_PASSED
        else -> UploadNotice.SETTINGS_NOT_SAVED
    }
}

/**
 * The server refuses a date that is less than five minutes ahead and one over a year ahead with the same code. Which it
 * was is told by a wide margin, so that a device clock that is wrong does not matter.
 */
private fun isNear(iso: String?, now: Long): Boolean {
    val at = runCatching { Instant.parse(iso) }.getOrNull() ?: return false
    return Duration.between(Instant.ofEpochMilli(now), at) < FAR_AHEAD
}

/** The server can't do it now and may later. */
internal fun Throwable.isBusy(): Boolean = when (this) {
    is StudioError.CollaborationRefused -> reason.isTemporary
    is CoreError.Http -> code in PASSING || code >= SERVER_ERROR || serverFailure?.code == JOB_IN_PROGRESS
    else -> false
}

private fun serverCode(e: Throwable): String? = when (e) {
    is StudioError.Invalid -> e.code
    is StudioError.Forbidden -> e.code
    is CoreError -> e.serverFailure?.code
    else -> null
}

private const val DATE_REFUSED = "SCH001"
private val SCHEDULED_ALREADY = setOf("SCH004", "SCH005", "premiere_scheduled")
private const val JOB_IN_PROGRESS = "job_in_progress"
private val FAR_AHEAD: Duration = Duration.ofDays(180)

/** 0: a failure on this device. */
private val PASSING = setOf(0, 408, 425, 429)
private const val SERVER_ERROR = 500

/** Times a busy server is asked to save one upload's settings: more than an hour with the waits in between. */
internal const val MAX_SETTLE_TRIES = 20

/** When settings the server did not take yet are sent again: after growing pauses. */
internal class SettleWait(private val now: () -> Long) {
    /** 0 when none wait. */
    @Volatile
    private var until = 0L
    private var pause = CoreUploadQueue.SETTLE_WAIT_MS

    val isSet: Boolean get() = until > 0
    val isOver: Boolean get() = now() >= until

    fun end() {
        until = 0
    }

    fun tried(waits: Boolean) {
        if (waits) {
            until = now() + pause
            pause = (pause * 2).coerceAtMost(CoreUploadQueue.SETTLE_WAIT_MAX_MS)
        } else {
            pause = CoreUploadQueue.SETTLE_WAIT_MS
        }
    }
}
