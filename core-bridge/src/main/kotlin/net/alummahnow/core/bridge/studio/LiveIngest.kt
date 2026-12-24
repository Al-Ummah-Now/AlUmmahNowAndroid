package net.alummahnow.core.bridge.studio

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import net.alummahnow.core.bridge.SafeInput
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The key a stream is sent with. Every way of turning it into text gives `[stream key]`, so it cannot reach a log, a
 * screen or an error report by accident; only [reveal] returns it, for the request itself.
 */
class LiveStreamKey(private val value: String) {
    fun reveal(): String = value

    /** [text] with the key taken out, also where it was percent-encoded. */
    fun removed(from: String): String {
        if (value.isEmpty()) return from
        val formEncoded = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
        val percentEncoded = formEncoded.replace("+", "%20")
        return from
            .replace(value, PLACEHOLDER)
            .replace(percentEncoded, PLACEHOLDER)
            .replace(formEncoded, PLACEHOLDER)
    }

    override fun toString(): String = PLACEHOLDER

    override fun equals(other: Any?): Boolean = other is LiveStreamKey && value == other.value

    override fun hashCode(): Int = value.hashCode()

    companion object {
        const val PLACEHOLDER = "[stream key]"
    }
}

/**
 * Where a stream's encoder sends to (`GET /api/live-streams/:id/ingest`). The server's `ffmpegExample` holds the key
 * too, so it is never kept.
 */
data class LiveIngest(
    val transport: String,
    val url: String,
    val streamKey: LiveStreamKey
) {
    /**
     * The folder this app sends the stream's files to, or null when it cannot send to this server: another protocol,
     * a malformed key, or an address that would send the key unencrypted. Plain HTTP is for a local loopback server only.
     */
    val folderUrl: String?
        get() = folderHttpUrl()?.toString()

    /** The full URL for [relativePath] (e.g. `master.m3u8` or `720/index.m3u8`), or null when [folderUrl] is null. */
    fun fileUrl(relativePath: String): String? {
        val base = folderHttpUrl() ?: return null
        val segments = relativePath.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null
        val builder = base.newBuilder()
        // Drop the trailing empty segment from the folder URL so path segments append cleanly.
        val pathCount = base.pathSegments.size
        if (pathCount > 0 && base.pathSegments.last().isEmpty()) {
            builder.removePathSegment(pathCount - 1)
        }
        for (segment in segments) {
            if (!isSafeSegment(segment)) return null
            builder.addPathSegment(segment)
        }
        return builder.build().toString()
    }

    /** The session's id (last non-empty path segment of [url], not secret), or empty string if unreadable. */
    val sessionId: String
        get() = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull { it.isNotEmpty() }.orEmpty()

    private fun folderHttpUrl(): HttpUrl? {
        val key = streamKey.reveal()
        if (transport != HTTPS_HLS || !isSafeSegment(key)) return null
        val base = url.toHttpUrlOrNull() ?: return null
        if (!isAllowedBaseUrl(base)) return null
        val builder = base.newBuilder()
        val count = base.pathSegments.size
        if (count > 0 && base.pathSegments.last().isEmpty()) {
            builder.removePathSegment(count - 1)
        }
        return builder.addPathSegment(key).addPathSegment("").build()
    }

    private fun isAllowedBaseUrl(base: HttpUrl): Boolean {
        val allowedScheme = base.scheme == "https" || (base.scheme == "http" && SafeInput.isLoopbackHost(base.host))
        val hasExtras = base.query != null || base.fragment != null
        val hasUserInfo = base.username.isNotEmpty() || base.password.isNotEmpty()
        return allowedScheme && !hasExtras && !hasUserInfo
    }

    companion object {
        /** The only protocol the app itself can send (`docs/live-broadcast/APP-GO-LIVE.md`). */
        const val HTTPS_HLS = "https-hls"

        /** What most encoders send, plain or encrypted. */
        val RTMP = setOf("rtmp", "rtmps")

        private fun isSafeSegment(value: String): Boolean =
            value.isNotEmpty() &&
                !value.all { it == '.' } &&
                value.none { it == '/' || it == '\\' || it == '?' || it == '#' || it < ' ' || it == '\u007F' }
    }
}

/** The server's side of going live from this device (`GET /api/live-streams/:id/ingest`, `POST /api/live-streams/:id/end`). */
interface LiveBroadcastService {
    /**
     * The settings to send with, asked for with `protocol=https-hls`; null when the stream is over. Check
     * [LiveIngest.folderUrl]: the answer can still be another protocol (e.g. `rtmp`).
     */
    suspend fun liveIngest(streamId: String, channelId: String? = null): LiveIngest?

    /** Ends the stream; its recording follows. */
    suspend fun endLiveStream(streamId: String, channelId: String? = null)
}
