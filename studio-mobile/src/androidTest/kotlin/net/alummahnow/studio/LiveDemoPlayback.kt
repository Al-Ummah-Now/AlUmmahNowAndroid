package net.alummahnow.studio

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.StudioChannel
import org.json.JSONObject

/** The owner's view of QA. Keep signed URLs in memory and out of instrumentation errors. */
internal class LiveDemoPlayback(private val app: StudioApplication) {
    private val account = checkNotNull(app.container.session.active.value)
    private val channel = checkNotNull(account.activeChannelId)
    private val repository = app.container.liveRepositoryFor(account.userId)
    private val created = File(app.filesDir, "live-demo-id")
    private val samples = List(2) { File(app.cacheDir, "live-sample-$it.mp4") }
    private val decoded = File(app.cacheDir, "live-decoded")

    private suspend fun demos() = repository.liveStreams(channel).filter { it.title == TITLE && it.isPrivate }

    /** Refuse a name collision before recording. Only this take may create a matching stream. */
    fun checkChannel() = runBlocking {
        check(app.packageName.endsWith(".qa"))
        check(demos().isEmpty()) { "There is already a private demo with this title" }
    }

    fun remember(id: String) = created.writeText(id)

    fun prepare() = runBlocking {
        check(app.packageName.endsWith(".qa"))
        samples.forEach { it.delete() }
        decoded.delete()
        val features = get("/api/me/features", query = mapOf("channelId" to channel))
        val live = features.getJSONObject("features").opt("live")
        check(live == true) { "GET /api/me/features features.live=$live" }
        val selected = app.container.repository.channels().first { it.id == channel }
        check(selected.can(StudioChannel.LIVE_MANAGE)) { "QA channel lacks live.manage" }
    }

    /** Also runs in a new process after a failed take. The owner DELETE ends an open session and removes its recording page. */
    fun cleanUp() = runBlocking {
        check(app.packageName.endsWith(".qa"))
        // Prefer the exact id even if the list index lags. If the app crashed before saving it, use the
        // private title whose absence was checked before starting this take.
        val ids = if (created.exists()) listOf(created.readText()) else demos().map { it.id }
        ids.forEach { id ->
            val stream = repository.liveStream(id, channel)
            check(stream.title == TITLE && stream.isPrivate)
            repository.deleteLiveStream(id, channel)
            val result = runCatching { repository.liveStream(id, channel) }
            check(result.exceptionOrNull() is CoreError.NotFound) { "Deleted stream still accessible or deletion unverified" }
        }
        check(demos().isEmpty()) { "Private demo stream left on QA" }
        created.delete()
        AunLog.i(TAG, "QA cleanup", "deleted" to ids.size, "remaining" to 0)
    }

    private suspend fun get(path: String, params: Map<String, String> = emptyMap(), query: Map<String, String> = emptyMap()): JSONObject {
        val call = PathCall(
            method = "GET",
            pathTemplate = path,
            pathParams = params,
            query = query,
            headers = mapOf("channelId" to channel),
            bodyJson = null,
            idempotencyKey = null,
            authRequired = true
        )
        val body = JSONObject(app.container.clientFor(account.userId).requestPath(call).body)
        return body.optJSONObject("result") ?: body
    }

    private fun playlist(id: String): Pair<URL, List<String>> = runBlocking {
        val state = get("/api/live-streams/{id}/state", mapOf("id" to id))
        val status = state.getString("status")
        val receiving = state.optBoolean("receiving")
        AunLog.i(TAG, "QA state", "status" to status, "receiving" to receiving)
        check(status == "live" && receiving) { "QA status=$status receiving=$receiving" }
        val master = URL(state.getString("playbackUrl"))
        val variant = read(master).decodeToString().lines().first { it.isNotBlank() && !it.startsWith("#") }
        val media = URL(master, variant)
        media to read(media).decodeToString().lines()
    }

    private fun read(url: URL): ByteArray {
        check(url.protocol == "https" && url.host == "live." + URL(BuildConfig.API_BASE_URL).host.substringAfter(".api."))
        try {
            val connection = url.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = NETWORK_MS
            connection.readTimeout = NETWORK_MS
            connection.useCaches = false
            try {
                check(connection.responseCode == HttpURLConnection.HTTP_OK) { "QA playback HTTP ${connection.responseCode}" }
                return connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }
        } catch (error: IOException) {
            error("QA playback failed: ${error.javaClass.simpleName}")
        }
    }

    fun beforeHome(id: String): Long {
        val stream = runBlocking { repository.liveStream(id, channel) }
        check(stream.isPrivate && stream.title == TITLE)
        val last = segments(playlist(id).second).last()
        AunLog.i(TAG, "last segment before Home", "number" to last)
        return last
    }

    private fun segments(lines: List<String>) = lines.mapNotNull { SEGMENT.matchEntire(it)?.groupValues?.get(1)?.toLong() }

    fun verifyBackground(id: String, before: Long) {
        val (media, lines) = playlist(id)
        val fresh = segments(lines).filter { it > before }.takeLast(2)
        check(fresh.size == 2) { "Expected two new segments after Home, got ${fresh.size}" }
        // A camera interruption resets decode timestamps. Each fragment must play from its own
        // EXT-X-MAP, including across an EXT-X-DISCONTINUITY.
        fresh.forEachIndexed { index, number ->
            val path = "seg_$number.m4s"
            val map = lines.takeWhile { it != path }.last { it.startsWith("#EXT-X-MAP:") }
            val init = map.substringAfter("URI=\"").substringBefore('"')
            val temp = File(app.cacheDir, "live-sample.tmp")
            temp.outputStream().use { output ->
                output.write(read(URL(media, init)))
                output.write(read(URL(media, path)))
            }
            check(temp.renameTo(samples[index]))
        }
        val deadline = System.currentTimeMillis() + DECODE_MS
        while (!decoded.exists() && System.currentTimeMillis() < deadline) Thread.sleep(250)
        check(decoded.exists()) { "Runner did not decode both video and audio" }
        AunLog.i(TAG, "decoded background segments", "numbers" to fresh, "bytes" to samples.map { it.length() })
        samples.forEach { it.delete() }
        decoded.delete()
    }

    companion object {
        const val TITLE = "Studio live demo"
        private const val TAG = "PlayFgsDemo"
        private const val NETWORK_MS = 5_000
        private const val DECODE_MS = 10_000
        private val SEGMENT = Regex("""seg_(\d+)\.m4s""")
    }
}
