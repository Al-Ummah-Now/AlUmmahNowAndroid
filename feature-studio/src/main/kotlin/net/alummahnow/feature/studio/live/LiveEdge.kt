package net.alummahnow.feature.studio.live

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.studio.LiveStreamKey
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * A request that got no answer. Holds only a short error kind — never a raw exception message or cause, which can
 * carry the request URL and with it the stream key.
 */
class LiveNoAnswer(val reason: String) : Exception("no answer ($reason)") {
    override fun equals(other: Any?): Boolean = other is LiveNoAnswer && reason == other.reason
    override fun hashCode(): Int = reason.hashCode()
}

data class LiveEdgeReply(val status: Int, val body: ByteArray) {
    override fun equals(other: Any?): Boolean = other is LiveEdgeReply && status == other.status && body.contentEquals(other.body)
    override fun hashCode(): Int = 31 * status + body.contentHashCode()
}

/** Sends one file to the live edge. */
fun interface LiveEdgeSender {
    /** Returns the HTTP status and body, or throws [LiveNoAnswer] or [CancellationException]. */
    suspend fun put(data: ByteArray, url: String, contentType: String): LiveEdgeReply
}

class LiveEdgeClient(
    baseClient: OkHttpClient = OkHttpClient()
) : LiveEdgeSender {
    private val client: OkHttpClient = baseClient.newBuilder()
        // The URL holds the stream key, so it is never repeated to wherever a redirect points.
        .followRedirects(false)
        .followSslRedirects(false)
        .cache(null)
        .cookieJar(CookieJar.NO_COOKIES)
        // No byte moved for this long: the connection is gone.
        .connectTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        // A segment that needs longer than the queue holds is no use any more.
        .callTimeout(LiveSegmentQueue.LIMIT_SECONDS.toLong(), TimeUnit.SECONDS)
        .build()

    override suspend fun put(data: ByteArray, url: String, contentType: String): LiveEdgeReply =
        suspendCancellableCoroutine { cont ->
            val request = Request.Builder()
                .url(url)
                .put(data.toRequestBody(contentType.toMediaType()))
                .build()
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!cont.isActive) return
                    if (call.isCanceled()) {
                        cont.resumeWithException(CancellationException("live put cancelled"))
                    } else {
                        cont.resumeWithException(LiveNoAnswer(e.javaClass.simpleName))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        if (!cont.isActive) return
                        try {
                            val bytes = res.body.bytes()
                            cont.resume(LiveEdgeReply(res.code, bytes))
                        } catch (e: IOException) {
                            if (call.isCanceled()) {
                                cont.resumeWithException(CancellationException("live put cancelled"))
                            } else {
                                cont.resumeWithException(LiveNoAnswer(e.javaClass.simpleName))
                            }
                        }
                    }
                }
            })
        }

    private companion object {
        const val REQUEST_TIMEOUT_SECONDS = 10L
    }
}

/** A failed request to the live edge, for the log and error reports. The stream key is taken out of every part. */
data class LiveRequestFailure(
    val request: String,
    /** Null when there was no answer. */
    val status: Int?,
    val response: String
) {
    companion object {
        private const val MAX_RESPONSE_CHARS = 500

        fun create(url: String, status: Int?, response: String, key: LiveStreamKey): LiveRequestFailure = LiveRequestFailure(
            request = key.removed("PUT $url"),
            status = status,
            // The key goes first: a cut through the middle of it would leave a part that no longer matches.
            response = key.removed(response).take(MAX_RESPONSE_CHARS)
        )

        fun log(failure: LiveRequestFailure) {
            AunLog.e(
                "studio.live",
                "request failed",
                null,
                "request" to failure.request,
                "status" to (failure.status ?: 0),
                "response" to failure.response
            )
        }
    }
}
