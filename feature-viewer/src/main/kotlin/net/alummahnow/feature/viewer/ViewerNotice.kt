package net.alummahnow.feature.viewer

import androidx.annotation.StringRes
import kotlin.coroutines.cancellation.CancellationException
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.ViewerRejected

/** A short message after a viewer action (a snackbar or toast): what happened, or why it did not. */
sealed interface ViewerNotice {
    @get:StringRes val text: Int

    /** [arg]: the playlist's title, for "Saved to …" / "Removed from …". */
    data class Plain(@StringRes override val text: Int, val arg: String? = null) : ViewerNotice

    /** The action needs an account: the app offers sign-in. */
    data object SignInNeeded : ViewerNotice {
        override val text: Int get() = R.string.viewer_sign_in_needed
    }
}

/** The notice for a failed viewer call, logged without content. */
fun noticeFor(e: Throwable, action: String): ViewerNotice {
    if (e is CancellationException) throw e
    AunLog.w("viewer", "action failed", "action" to action, "type" to e.javaClass.simpleName, "code" to (e as? ViewerRejected)?.code)
    val text = when (e) {
        is CoreError.NotSignedIn -> return ViewerNotice.SignInNeeded
        is CoreError.Network -> R.string.viewer_error_network
        is ViewerRejected -> when (e.code) {
            ViewerRejected.WATCH_LATER_FULL -> R.string.viewer_error_watch_later_full
            ViewerRejected.VIDEOS_BANNED -> R.string.viewer_error_banned
            ViewerRejected.RATE_LIMITED -> R.string.viewer_error_slow_down
            ViewerRejected.FEATURE_OFF -> R.string.viewer_error_feature_off
            ViewerRejected.ALREADY_REPORTED -> R.string.viewer_error_already_reported
            ViewerRejected.COMMENTS_DISABLED -> R.string.viewer_error_comments_off
            else -> R.string.viewer_error_generic
        }
        else -> R.string.viewer_error_generic
    }
    return ViewerNotice.Plain(text)
}
