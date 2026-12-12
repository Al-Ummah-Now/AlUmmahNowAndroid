package net.alummahnow.core.bridge.duplicates

/**
 * Contract error envelope codes for duplicate management (`AUN-DUPLICATES` §API contract).
 * Clients branch strictly on [DuplicateErrorCode] and present localized Android string resources — never raw text.
 */
enum class DuplicateErrorCode(val apiValue: String) {
    INVALID_REQUEST("invalid_request"),
    INVALID_CURSOR("invalid_cursor"),
    AUTHENTICATION_REQUIRED("authentication_required"),
    UNAUTHORIZED("unauthorized"),
    FORBIDDEN("forbidden"),
    DELETED_BY_ADMIN("deleted_by_admin"),
    FEATURE_OFF("feature_off"),
    NOT_FOUND("not_found"),
    STALE_REVISION("stale_revision"),
    IDEMPOTENCY_CONFLICT("idempotency_conflict"),
    INELIGIBLE_SELECTION("ineligible_selection"),
    JOB_IN_PROGRESS("job_in_progress"),
    NOT_DELETED("not_deleted"),
    PREVIEW_EXPIRED("preview_expired"),
    RESTORE_WINDOW_EXPIRED("restore_window_expired"),
    RATE_LIMITED("rate_limited"),
    SERVICE_UNAVAILABLE("service_unavailable"),
    UNKNOWN("unknown");

    companion object {
        fun from(value: String?): DuplicateErrorCode =
            entries.firstOrNull { it != UNKNOWN && it.apiValue == value } ?: UNKNOWN
    }
}

/** Structured duplicate API error carrying the contract envelope code and optional metadata. */
class DuplicateApiException(
    val errorCode: DuplicateErrorCode,
    val jobId: String? = null,
    val retryAfterSeconds: Long? = null,
    val httpStatus: Int? = null
) : Exception(errorCode.apiValue)
