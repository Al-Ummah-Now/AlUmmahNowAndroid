package net.alummahnow.feature.viewer

import net.alummahnow.core.bridge.viewer.ViewerRejected

/**
 * What a form does after the server said that this was too often: it keeps the text, says so, and asks the server nothing
 * until the time the answer named (`Retry-After`) is over. The person sends again; nothing is sent by itself.
 */
class SendPause(private val nowMs: () -> Long = { System.nanoTime() / NANOS_IN_MS }) {
    private var until: Long? = null

    val isOn: Boolean get() = until?.let { nowMs() < it } ?: false

    /** True when [e] says that this was too often. */
    fun begins(e: Throwable): Boolean {
        if ((e as? ViewerRejected)?.code != ViewerRejected.RATE_LIMITED) return false
        until = e.retryAfterMs?.let { nowMs() + it.coerceIn(0, LONGEST_MS) }
        return true
    }

    private companion object {
        const val NANOS_IN_MS = 1_000_000L

        /** The words say "a minute": a longer time from the server doesn't hold the form back beyond that. */
        const val LONGEST_MS = 60_000L
    }
}
