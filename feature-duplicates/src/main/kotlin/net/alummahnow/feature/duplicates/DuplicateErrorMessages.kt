package net.alummahnow.feature.duplicates

import androidx.annotation.StringRes
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.duplicates.DuplicateApiException
import net.alummahnow.core.bridge.duplicates.DuplicateErrorCode
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.design.R as DesignR

/**
 * Maps duplicate API error codes and bridge errors to friendly localized string resources.
 * Never surfaces raw server text or technical details.
 */
@StringRes
fun DuplicateErrorCode.messageRes(): Int = when (this) {
    DuplicateErrorCode.INVALID_REQUEST -> R.string.dup_err_invalid_request
    DuplicateErrorCode.INVALID_CURSOR -> R.string.dup_err_invalid_cursor
    DuplicateErrorCode.AUTHENTICATION_REQUIRED, DuplicateErrorCode.UNAUTHORIZED -> R.string.dup_err_auth
    DuplicateErrorCode.FORBIDDEN -> R.string.dup_err_forbidden
    DuplicateErrorCode.DELETED_BY_ADMIN -> R.string.dup_err_deleted_by_admin
    DuplicateErrorCode.FEATURE_OFF, DuplicateErrorCode.NOT_FOUND -> R.string.dup_err_not_found
    DuplicateErrorCode.STALE_REVISION -> R.string.dup_err_stale_revision
    DuplicateErrorCode.IDEMPOTENCY_CONFLICT -> R.string.dup_err_idempotency_conflict
    DuplicateErrorCode.INELIGIBLE_SELECTION -> R.string.dup_err_ineligible_selection
    DuplicateErrorCode.JOB_IN_PROGRESS -> R.string.dup_err_job_in_progress
    DuplicateErrorCode.NOT_DELETED -> R.string.dup_err_not_deleted
    DuplicateErrorCode.PREVIEW_EXPIRED -> R.string.dup_err_preview_expired
    DuplicateErrorCode.RESTORE_WINDOW_EXPIRED -> R.string.dup_err_restore_window_expired
    DuplicateErrorCode.RATE_LIMITED -> R.string.dup_err_rate_limited
    DuplicateErrorCode.SERVICE_UNAVAILABLE -> R.string.dup_err_service_unavailable
    DuplicateErrorCode.UNKNOWN -> DesignR.string.aun_error_generic
}

@StringRes
fun Throwable.duplicateErrorMessageRes(): Int = when (this) {
    is DuplicateApiException -> errorCode.messageRes()
    is CoreError.Network -> DesignR.string.aun_error_network
    is CoreError.NotSignedIn -> R.string.dup_err_auth
    is CoreError.NotFound -> R.string.dup_err_not_found
    is StudioError.Forbidden -> R.string.dup_err_forbidden
    is StudioError.RestoreExpired -> R.string.dup_err_restore_window_expired
    else -> DesignR.string.aun_error_generic
}

fun Throwable.isFeatureOff(): Boolean =
    (this is DuplicateApiException && errorCode == DuplicateErrorCode.FEATURE_OFF) || this is StudioError.FeatureOff

fun Throwable.isStaleRevision(): Boolean =
    this is DuplicateApiException && errorCode == DuplicateErrorCode.STALE_REVISION

const val DUPLICATES_RETENTION_DAYS = 30
