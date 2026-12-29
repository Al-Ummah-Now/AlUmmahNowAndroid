package net.alummahnow.core.bridge.studio.core

import java.io.IOException
import net.alummahnow.core.AunException
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.ServerFailure
import net.alummahnow.core.bridge.attestation.NATIVE_PROOF_REQUIRED
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.ChannelRefusal
import net.alummahnow.core.bridge.studio.CollaborationRefusal
import net.alummahnow.core.bridge.studio.LiveRefusal
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.TeamRefusal

/** Maps aun-core errors to the bridge's error types the UI understands. */
internal fun mapCoreError(e: Throwable): Throwable = when (e) {
    is AunException.Network -> CoreError.Network(IOException(e.detail))
    is AunException.Offline -> CoreError.Network(IOException("offline"))
    is AunException.Unauthorized -> CoreError.NotSignedIn()
    is AunException.Forbidden -> StudioError.Forbidden(e.code)
    is AunException.NotFound -> if (isFeatureOff(e)) StudioError.FeatureOff() else CoreError.NotFound(e.detail)
    is AunException.InvalidInput -> if (isTitleTooLong(e)) StudioError.TitleTooLong() else StudioError.Invalid(e.detail, e.code)
    is AunException.Conflict -> CoreError.Http(HTTP_CONFLICT).also { it.serverFailure = ServerFailure(HTTP_CONFLICT, e.code, null) }
    is AunException.RateLimited -> CoreError.Http(HTTP_TOO_MANY)
    is AunException.Api -> when (e.body.code) {
        FEATURE_OFF -> StudioError.FeatureOff()
        VideoTitle.TOO_LONG -> StudioError.TitleTooLong()
        else -> CoreError.Http(e.status.toInt()).also { it.serverFailure = ServerFailure(e.status.toInt(), e.body.code, null) }
    }
    is AunException.Http -> mapHttp(e)
    is AunException -> CoreError.Http(0).also { it.initCause(e) }
    else -> e
}

/** The code of the server's refusal, from either form aun-core gives a 403 in; null for any other failure. */
internal fun forbiddenCode(e: Throwable): String? = when (e) {
    is StudioError.Forbidden -> e.code
    is CoreError.Http -> e.serverFailure?.code?.takeIf { e.code == HTTP_FORBIDDEN }
    else -> null
}

/** Why `POST /api/channels` failed, when it is one of the reasons the person is told; else the failure itself. */
internal fun channelRefusal(e: Throwable): Throwable {
    val reason = when (e) {
        is StudioError.Invalid -> ChannelRefusal.NAME_INVALID
        is CoreError.NotFound -> ChannelRefusal.NO_PROFILE
        else -> if ((e as? CoreError.Http)?.code == HTTP_CONFLICT) {
            ChannelRefusal.NAME_TAKEN
        } else {
            when (forbiddenCode(e)) {
                "uploads_by_invitation" -> ChannelRefusal.NOT_ALLOWED
                "channel_limit" -> ChannelRefusal.NO_MORE
                "terms_required" -> ChannelRefusal.TERMS_REQUIRED
                VIDEOS_BANNED -> ChannelRefusal.SUSPENDED
                VIDEOS_PENDING_DELETION -> ChannelRefusal.PENDING_DELETION
                else -> null
            }
        }
    }
    return reason?.let(StudioError::ChannelRefused) ?: e
}

internal const val VIDEOS_BANNED = "videos_banned"
internal const val VIDEOS_PENDING_DELETION = "videos_account_pending_deletion"

private fun mapHttp(e: AunException.Http): Throwable = when (e.status.toInt()) {
    HTTP_PAYMENT_REQUIRED -> StudioError.UpgradeRequired(e.code)
    HTTP_GONE -> StudioError.RestoreExpired()
    HTTP_UNPROCESSABLE, HTTP_BAD_REQUEST -> if (isTitleTooLong(e)) StudioError.TitleTooLong() else StudioError.Invalid(e.detail, e.code)
    else -> CoreError.Http(e.status.toInt()).also { it.serverFailure = ServerFailure(e.status.toInt(), e.code, null) }
}

/**
 * True for a gated API's 404 `{"success":false,"code":"feature_off"}`. aun-core keeps a 404's message only; with no
 * `error`/`message` in the body the message is the body itself, so the code is in it.
 */
internal fun isFeatureOff(e: Throwable): Boolean = when (e) {
    is AunException.NotFound -> e.code == FEATURE_OFF || e.detail.contains(FEATURE_OFF)
    is AunException.Api -> e.body.code == FEATURE_OFF
    is AunException.Http -> e.code == FEATURE_OFF
    else -> false
}

internal const val FEATURE_OFF = "feature_off"

/** True for the API's 400 `title_too_long` (a title over [VideoTitle.MAX]); the code, or the message when no code is kept. */
internal fun isTitleTooLong(e: Throwable): Boolean = when (e) {
    is AunException.InvalidInput -> e.code == VideoTitle.TOO_LONG || e.detail.contains(VideoTitle.TOO_LONG)
    is AunException.Http -> e.code == VideoTitle.TOO_LONG || e.detail.contains(VideoTitle.TOO_LONG)
    is AunException.Api -> e.body.code == VideoTitle.TOO_LONG
    else -> false
}

/** [mapCoreError] for the live routes, whose refusals the page explains one by one. */
internal fun mapLiveError(e: Throwable): Throwable {
    val refusal = when (e) {
        is AunException.Forbidden -> LiveRefusal.from(e.code, e.detail)
        is AunException.Conflict -> LiveRefusal.from(e.code, e.detail)
        is AunException.InvalidInput -> LiveRefusal.from(e.code, e.detail)
        is AunException.Http -> LiveRefusal.from(e.code, e.detail)
        is AunException.Api -> LiveRefusal.from(e.body.code, null)
        else -> null
    }
    return refusal?.let { StudioError.LiveRefused(it) } ?: mapCoreError(e)
}

/** [mapCoreError] for the team and invitation routes, whose refusals show beside the control that caused them. */
internal fun mapTeamError(e: Throwable): Throwable {
    val refusal = when (e) {
        is AunException.Forbidden -> TeamRefusal.from(e.code, e.detail)
        is AunException.NotFound -> TeamRefusal.from(e.code, e.detail)
        is AunException.Conflict -> TeamRefusal.from(e.code, e.detail)
        is AunException.InvalidInput -> TeamRefusal.from(e.code, e.detail)
        is AunException.Http -> TeamRefusal.from(e.code, e.detail)
        is AunException.Api -> TeamRefusal.from(e.body.code)
        is AunException.RateLimited -> TeamRefusal.RATE_LIMITED
        else -> null
    }
    return refusal?.let(StudioError::TeamRefused) ?: mapCoreError(e)
}

/** [mapCoreError] for the collaboration routes. Feature off stays [StudioError.FeatureOff]: it hides, it is never explained. */
internal fun mapCollaborationError(e: Throwable): Throwable {
    val refusal = when (e) {
        is AunException.Forbidden -> CollaborationRefusal.from(e.code, e.detail)
        is AunException.NotFound -> CollaborationRefusal.from(e.code, e.detail)
        is AunException.Conflict -> CollaborationRefusal.from(e.code, e.detail)
        is AunException.InvalidInput -> CollaborationRefusal.from(e.code, e.detail)
        is AunException.Http -> CollaborationRefusal.from(e.code, e.detail)
        is AunException.Api -> CollaborationRefusal.from(e.body.code)
        is AunException.RateLimited -> CollaborationRefusal.RATE_LIMITED
        else -> null
    }
    return refusal?.let(StudioError::CollaborationRefused) ?: mapCoreError(e)
}

/** Runs [block], rethrowing aun-core errors as bridge errors. */
internal inline fun <T> coreCall(mapError: (Throwable) -> Throwable = ::mapCoreError, block: () -> T): T = try {
    block()
} catch (e: AunException) {
    throw mapError(e)
}

private const val HTTP_BAD_REQUEST = 400
private const val HTTP_PAYMENT_REQUIRED = 402
private const val HTTP_FORBIDDEN = 403
internal const val HTTP_CONFLICT = 409
private const val HTTP_GONE = 410
private const val HTTP_UNPROCESSABLE = 422
private const val HTTP_TOO_MANY = 429

/**
 * True for the server's 403 `native_proof_required`. aun-core keeps only the message of a 403 (not its `code`), so
 * the server sends the code as the message too (NAT-REL contract: `{code, error: "native_proof_required"}`).
 */
internal fun isNativeProofRequired(e: Throwable): Boolean = when (e) {
    is AunException.Forbidden -> e.code == NATIVE_PROOF_REQUIRED || e.detail.contains(NATIVE_PROOF_REQUIRED)
    is AunException.Http -> e.code == NATIVE_PROOF_REQUIRED
    else -> false
}
