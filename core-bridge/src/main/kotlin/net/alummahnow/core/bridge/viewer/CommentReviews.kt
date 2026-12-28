package net.alummahnow.core.bridge.viewer

import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import net.alummahnow.core.bridge.AunLog
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

sealed interface CommentReviewEvent {
    /** The live connection is open. What was decided before it was is not told again: read the waiting comments. */
    data object Connected : CommentReviewEvent

    /** The channel decided on a text of the viewer's own comment that waited: everyone reads [text] from now on. */
    data class Reviewed(val commentId: String, val text: String, val isEdited: Boolean) : CommentReviewEvent
}

/** The decisions on the signed-in viewer's own comments, for as long as the flow is collected. */
fun interface CommentReviewWatching {
    fun events(): Flow<CommentReviewEvent>
}

/**
 * `comment_reviewed` on the viewer's own channel of the site's live connection ([url], `wss://…/ws`). The connection
 * opens with the first read and closes when reading stops; a lost one is opened again with a fresh token, later each
 * time.
 */
class RealtimeCommentReviews(
    private val url: String,
    private val accessToken: suspend () -> String?,
    private val client: OkHttpClient = OkHttpClient(),
    private val wait: suspend (Duration) -> Unit = { delay(it) }
) : CommentReviewWatching {
    override fun events(): Flow<CommentReviewEvent> = flow {
        var failures = 0
        while (true) {
            // Signed out: nothing to watch. A token that could not be refreshed now is asked for again later.
            val token = runCatching { accessToken() }
                .onFailure { if (it is CancellationException) throw it }
                .fold({ it ?: return@flow }, { null })
            val signedIn = token != null && serve(token)
            failures = if (signedIn) 1 else failures + 1
            wait((1 shl failures.coerceAtMost(MAX_DOUBLINGS)).coerceAtMost(MAX_WAIT_SECONDS).seconds)
        }
    }

    /** Reads one connection until it ends. Whether it was signed in. */
    private suspend fun FlowCollector<CommentReviewEvent>.serve(token: String): Boolean = coroutineScope {
        val messages = Channel<String>(Channel.UNLIMITED)
        val socket = client.newWebSocket(Request.Builder().url(url).build(), Listener(messages))
        // Keeps the connection open, and hears from the server once the token has expired.
        val ping = launch {
            while (true) {
                delay(PING_SECONDS.seconds)
                socket.send(message("type" to "ping"))
            }
        }
        var signedIn = false
        try {
            socket.send(message("type" to "authenticate", "token" to token))
            for (text in messages) {
                val answer = parse(text)
                if (answer.text("type") == "error" && answer.text("code").orEmpty().startsWith("AUTH")) break
                val user = answer.text("userId")
                if (answer.text("type") == "authenticated" && user != null) {
                    socket.send(message("type" to "subscribe", "channel" to "user:$user"))
                    signedIn = true
                    emit(CommentReviewEvent.Connected)
                }
                review(answer)?.let { emit(it) }
            }
        } finally {
            ping.cancel()
            socket.cancel()
        }
        signedIn
    }

    private class Listener(private val messages: Channel<String>) : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            messages.trySend(text)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            messages.close()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            AunLog.i("viewer", "live connection lost", "type" to t.javaClass.simpleName)
            messages.close()
        }
    }

    private companion object {
        const val PING_SECONDS = 30
        const val MAX_WAIT_SECONDS = 60
        const val MAX_DOUBLINGS = 6

        fun message(vararg fields: Pair<String, String>) = JsonObject(fields.toMap().mapValues { JsonPrimitive(it.value) }).toString()

        fun parse(text: String): JsonObject =
            runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())

        fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

        fun review(answer: JsonObject): CommentReviewEvent.Reviewed? {
            val data = (answer["data"] as? JsonObject)?.takeIf { it.text("type") == "comment_reviewed" }
            val comment = data?.get("comment") as? JsonObject
            val id = data?.text("commentId")
            val text = comment?.text("text")
            if (id == null || text == null) return null
            return CommentReviewEvent.Reviewed(id, text, (comment["isEdited"] as? JsonPrimitive)?.booleanOrNull ?: false)
        }
    }
}
