package net.alummahnow.feature.playlistsuggest

import androidx.annotation.StringRes
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.playlistsuggest.PlaylistSuggestErrorCode
import net.alummahnow.core.bridge.playlistsuggest.PlaylistSuggestException
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.design.R as DesignR

/** A friendly message for a failure, or [fallback] for the ones that have no better words. Never raw server text. */
@StringRes
fun Throwable.suggestMessageRes(@StringRes fallback: Int): Int = when (this) {
    is PlaylistSuggestException -> when (code) {
        PlaylistSuggestErrorCode.STALE_REVISION -> R.string.pls_err_stale
        PlaylistSuggestErrorCode.NOT_FOUND -> R.string.pls_err_not_found
        PlaylistSuggestErrorCode.FORBIDDEN -> R.string.pls_err_forbidden
        PlaylistSuggestErrorCode.UNAUTHORIZED -> R.string.pls_err_auth
        PlaylistSuggestErrorCode.RATE_LIMITED -> R.string.pls_err_rate_limited
        PlaylistSuggestErrorCode.SERVICE_UNAVAILABLE -> R.string.pls_err_unavailable
        else -> fallback
    }
    is CoreError.Network -> DesignR.string.aun_error_network
    is CoreError.NotSignedIn -> R.string.pls_err_auth
    is StudioError.Forbidden -> R.string.pls_err_forbidden
    else -> fallback
}

/** `404 feature_off`: the switch went off while the screen was open; the entry points hide, no text. */
fun Throwable.isSuggestFeatureOff(): Boolean =
    (this is PlaylistSuggestException && code == PlaylistSuggestErrorCode.FEATURE_OFF) || this is StudioError.FeatureOff

fun Throwable.isStaleSuggestion(): Boolean = this is PlaylistSuggestException && code == PlaylistSuggestErrorCode.STALE_REVISION
