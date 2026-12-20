@file:Suppress("SpreadOperator") // vararg arguments are passed through to String.format

package net.alummahnow.feature.studio

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.titleTooLongText

/**
 * A localised message for any failure from the Studio bridge. Failures that mean "not there for this person"
 * ([hidesFeature]) are handled by hiding the entry point; callers check that first and show nothing. If one still
 * reaches here, it reads as the generic error, never as a plan or "not available" message.
 */
@StringRes
fun Throwable.studioMessage(): Int = when (this) {
    is CoreError.Network -> net.alummahnow.design.R.string.aun_error_network
    is CoreError.NotSignedIn -> R.string.studio_error_signed_out
    is CoreError.NotFound -> net.alummahnow.design.R.string.aun_error_not_found
    is StudioError.Forbidden -> R.string.studio_error_forbidden
    is StudioError.RestoreExpired -> R.string.studio_error_restore_expired
    is StudioError.TitleTooLong -> TITLE_TOO_LONG
    is StudioError.Invalid -> R.string.studio_error_invalid
    else -> net.alummahnow.design.R.string.aun_error_generic
}

/** Days a deleted video can be restored (api-videos soft delete). */
const val RESTORE_DAYS = 30

/** The numbers some Studio messages show; they are formatted with the app's digits (٠–٩ in Arabic). */
private fun messageArgs(@StringRes id: Int): Array<Any> = when (id) {
    R.string.studio_error_restore_expired, R.string.studio_delete_body_soft -> arrayOf(RESTORE_DAYS)
    else -> emptyArray()
}

/** A title over [VideoTitle.MAX] (the API's `title_too_long`): the shared message, the web's text. */
val TITLE_TOO_LONG = net.alummahnow.design.R.string.aun_error_title_too_long

/** A Studio message (for example from [studioMessage]) with its numbers. */
@Composable
fun studioText(@StringRes id: Int): String = if (id == TITLE_TOO_LONG) titleTooLongText(VideoTitle.MAX) else aunString(id, *messageArgs(id))

/** [studioText] outside composition (snackbars). */
fun Resources.studioText(@StringRes id: Int): String =
    if (id == TITLE_TOO_LONG) titleTooLongText(VideoTitle.MAX) else aunString(id, *messageArgs(id))
