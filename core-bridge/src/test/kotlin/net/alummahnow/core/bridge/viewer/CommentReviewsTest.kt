package net.alummahnow.core.bridge.viewer

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

/** The site's live connection as the websocket server speaks it. */
class CommentReviewsTest {
    private val received = CopyOnWriteArrayList<String>()

    /** A server that signs the client in, then sends [events] and, when [close], ends the connection. */
    private fun connection(vararg events: String, close: Boolean = false) = MockResponse().withWebSocketUpgrade(
        object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"type":"connection_acknowledged","timestamp":1}""")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                received += text
                if ("authenticate" in text) webSocket.send("""{"type":"authenticated","userId":"u1","sessionId":"s1"}""")
                if ("subscribe" in text) {
                    webSocket.send("""{"type":"subscribed","channel":"user:u1"}""")
                    events.forEach(webSocket::send)
                    if (close) webSocket.close(1000, null)
                }
            }
        }
    )

    private fun read(count: Int, waits: MutableList<Duration>, vararg answers: MockResponse) = MockWebServer().use { server ->
        answers.forEach(server::enqueue)
        val reviews = RealtimeCommentReviews(server.url("/ws").toString(), accessToken = { "token" }, wait = { waits += it })
        runBlocking { withTimeout(10.seconds) { reviews.events().take(count).toList() } }
    }

    @Test
    fun `signs in, asks for the viewer's own channel and tells what was decided`() {
        val events = read(
            2,
            mutableListOf(),
            connection(
                """{"type":"new_notification","channel":"user:u1","timestamp":2,"data":{"type":"new_notification"}}""",
                """{"type":"comment_reviewed","channel":"user:u1","timestamp":3,"data":{"type":"comment_reviewed","kind":"video",
                    "targetId":"v1","commentId":"c9","parentCommentId":null,"comment":{"id":"c9","text":"A & B","isEdited":true}}}"""
            )
        )
        assertEquals(listOf(CommentReviewEvent.Connected, CommentReviewEvent.Reviewed("c9", "A & B", isEdited = true)), events)
        assertEquals(
            listOf("""{"type":"authenticate","token":"token"}""", """{"type":"subscribe","channel":"user:u1"}"""),
            received.toList()
        )
    }

    @Test
    fun `a lost connection opens again and says so`() {
        val waits = mutableListOf<Duration>()
        val events = read(2, waits, connection(close = true), connection())
        assertEquals(listOf(CommentReviewEvent.Connected, CommentReviewEvent.Connected), events)
        assertEquals(listOf(2.seconds), waits)
    }

    @Test
    fun `a refused connection is tried later each time, and at most a minute later`() {
        val waits = mutableListOf<Duration>()
        val refused = Array(7) { MockResponse().setResponseCode(503) }
        read(1, waits, *refused, connection())
        assertEquals(listOf(2, 4, 8, 16, 32, 60, 60).map { it.seconds }, waits)
    }

    @Test
    fun `nothing is opened once signed out`() {
        val reviews = RealtimeCommentReviews("ws://127.0.0.1:1/ws", accessToken = { null })
        assertEquals(emptyList<CommentReviewEvent>(), runBlocking { withTimeout(10.seconds) { reviews.events().toList() } })
    }
}
