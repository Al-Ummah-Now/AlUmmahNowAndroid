package net.alummahnow.core.bridge

/** Metadata from a failed HTTP response. Contains only the status and machine-readable fields. */
data class ServerFailure(val status: Int, val code: String?, val stage: String?)

/** Errors every core call can raise. The UI maps these to localised messages, never raw text. */
sealed class CoreError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    var serverFailure: ServerFailure? = null
        internal set

    class Network(cause: Throwable) : CoreError("network", cause)

    /** [retryAfterMs]: when the server says to ask again (`Retry-After` on a 429 or 503). */
    class Http(val code: Int, val retryAfterMs: Long? = null) : CoreError("http $code")
    class NotFound(val what: String) : CoreError("not found: $what")
    class Decode(cause: Throwable) : CoreError("decode", cause)
    class NotSignedIn : CoreError("not signed in")

    /** The feature depends on a backend piece that is not live yet (e.g. native OAuth client, Epic 9.1). */
    class Unavailable(val reason: String) : CoreError("unavailable: $reason")

    /** The device has no room for the copy of [videos] picked videos that an upload keeps until it is sent. */
    class NotEnoughSpace(val shortfall: net.alummahnow.core.bridge.studio.SpaceShortfall, val videos: Int) :
        CoreError("not enough space")
}
