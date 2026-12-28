package net.alummahnow.feature.studio.live

import androidx.compose.ui.graphics.ImageBitmap
import java.io.IOException
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.LiveChatLine
import net.alummahnow.core.bridge.studio.LiveRefusal
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.core.bridge.studio.StudioError

/** Whose stream it is. It stays theirs when another account or channel is opened in the Studio meanwhile. */
data class LiveOwner(val userId: String, val channelId: String)

enum class LiveStep {
    /** No stream on this device. */
    CLOSED,

    /** Preview and the fields; nothing is sent. */
    SETUP,

    /** Go live was pressed, and the first picture has not reached viewers. */
    STARTING,
    ON_AIR,
    ENDING,
    ENDED,

    /** It stopped by itself, or the server has not confirmed its end. */
    STOPPED,

    /** The app was closed while a stream was on, and the server still shows it. */
    LEFT_OVER
}

enum class LiveConnection { GOOD, WEAK, RECONNECTING, PAUSED_IN_USE, PAUSED_CAMERA }

/** Everything that can go wrong on the way to viewers. `liveProblemText` has the words. */
enum class LiveProblem {
    CAMERA_DENIED,
    MICROPHONE_DENIED,
    NO_CAMERA,
    NO_MICROPHONE,
    CAMERA_FAILED,
    NOT_FROM_THIS_DEVICE,
    KEY_REFUSED,
    REJECTED,
    ENCODER,
    APP_NOT_OPEN,
    END_NOT_CONFIRMED,
    NETWORK,
    SIGNED_OUT,
    TERMS,
    ALREADY_LIVE,
    NOT_NOW,
    BUSY,
    PROVIDER,
    CHANNEL_MOVING,
    CHANNEL_SUSPENDED,
    REMOVED,
    FORBIDDEN,
    TITLE_TOO_LONG,
    TAGS_LEFT,
    CHAT_TOO_LONG,
    CHAT_BLOCKED_WORD,
    CHAT_SLOW,
    CHAT_REPEATED,
    OTHER;

    val isAboutPermission: Boolean get() = this == CAMERA_DENIED || this == MICROPHONE_DENIED
}

/** What the Go live page shows. Times are epoch milliseconds. */
data class LiveSessionState(
    val step: LiveStep = LiveStep.CLOSED,
    val owner: LiveOwner? = null,
    val streamId: String? = null,
    val draft: LiveStreamDraft = LiveStreamDraft(),
    val isTitleMissing: Boolean = false,
    val cameras: List<LiveDevice> = emptyList(),
    val camera: LiveDevice? = null,
    val microphones: List<LiveDevice> = emptyList(),
    val microphone: LiveDevice? = null,
    val hasTorch: Boolean = false,
    val isTorchOn: Boolean = false,
    val isMuted: Boolean = false,
    val connection: LiveConnection = LiveConnection.GOOD,
    val startedAtMs: Long? = null,
    val endedAtMs: Long? = null,
    /** False when it was ended somewhere else. */
    val endedHere: Boolean = true,
    val viewers: Long? = null,
    val peakViewers: Long? = null,
    val isChatOpen: Boolean = false,
    val chat: List<LiveChatLine> = emptyList(),
    /** Null when some were written before this app could count them. */
    val chatCount: Int? = 0,
    val chatText: String = "",
    val isSendingChat: Boolean = false,
    val chatProblem: LiveProblem? = null,
    val hasRecording: Boolean = false,
    val thumbnailUrl: String? = null,
    /** The last picture of the preview, for the page after the stream. */
    val lastPicture: ImageBitmap? = null,
    val isCancelling: Boolean = false,
    val problem: LiveProblem? = null
) {
    /** The stream needs the creator, also when the page is not on the screen. */
    val isOpen: Boolean
        get() = when (step) {
            LiveStep.STARTING, LiveStep.ON_AIR, LiveStep.ENDING, LiveStep.STOPPED, LiveStep.LEFT_OVER -> true
            LiveStep.CLOSED, LiveStep.SETUP, LiveStep.ENDED -> false
        }

    /** Seconds on air. */
    fun elapsedSeconds(nowMs: Long): Long {
        val started = startedAtMs ?: return 0
        return maxOf(0, ((endedAtMs ?: nowMs) - started) / 1_000)
    }
}

internal fun LiveFailure.problem(): LiveProblem = when (this) {
    LiveFailure.NotFromThisDevice -> LiveProblem.NOT_FROM_THIS_DEVICE
    LiveFailure.KeyRefused -> LiveProblem.KEY_REFUSED
    LiveFailure.Encoder -> LiveProblem.ENCODER
    LiveFailure.AppNotOpen -> LiveProblem.APP_NOT_OPEN
    LiveFailure.EndNotConfirmed -> LiveProblem.END_NOT_CONFIRMED
    is LiveFailure.Rejected -> LiveProblem.REJECTED
    is LiveFailure.Refused -> error.liveProblem()
    is LiveFailure.Source -> when (failure) {
        LiveSourceFailure.CameraDenied -> LiveProblem.CAMERA_DENIED
        LiveSourceFailure.MicrophoneDenied -> LiveProblem.MICROPHONE_DENIED
        LiveSourceFailure.NoCamera -> LiveProblem.NO_CAMERA
        LiveSourceFailure.NoMicrophone -> LiveProblem.NO_MICROPHONE
        is LiveSourceFailure.System -> LiveProblem.CAMERA_FAILED
    }
}

internal fun Throwable.liveProblem(): LiveProblem = when (this) {
    is StudioError.LiveRefused -> reason.problem()
    is StudioError.FeatureOff, is StudioError.UpgradeRequired -> LiveProblem.NOT_NOW
    is StudioError.Forbidden -> LiveProblem.FORBIDDEN
    is StudioError.TitleTooLong -> LiveProblem.TITLE_TOO_LONG
    is CoreError.NotFound -> LiveProblem.REMOVED
    is CoreError.NotSignedIn -> LiveProblem.SIGNED_OUT
    is CoreError.Network, is IOException -> LiveProblem.NETWORK
    else -> LiveProblem.OTHER
}

private fun LiveRefusal.problem(): LiveProblem = when (this) {
    LiveRefusal.TERMS -> LiveProblem.TERMS
    LiveRefusal.ALREADY_LIVE -> LiveProblem.ALREADY_LIVE
    LiveRefusal.NOT_NOW -> LiveProblem.NOT_NOW
    LiveRefusal.BUSY -> LiveProblem.BUSY
    LiveRefusal.PROVIDER -> LiveProblem.PROVIDER
    LiveRefusal.CHANNEL_MOVING -> LiveProblem.CHANNEL_MOVING
    LiveRefusal.CHANNEL_SUSPENDED -> LiveProblem.CHANNEL_SUSPENDED
    LiveRefusal.REMOVED -> LiveProblem.REMOVED
    LiveRefusal.CHAT_TOO_LONG -> LiveProblem.CHAT_TOO_LONG
    LiveRefusal.CHAT_BLOCKED_WORD -> LiveProblem.CHAT_BLOCKED_WORD
    LiveRefusal.CHAT_SLOW -> LiveProblem.CHAT_SLOW
    LiveRefusal.CHAT_REPEATED -> LiveProblem.CHAT_REPEATED
}
