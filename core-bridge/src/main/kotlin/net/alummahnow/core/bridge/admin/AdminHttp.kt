package net.alummahnow.core.bridge.admin

import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.SafeInput
import net.alummahnow.core.bridge.studio.core.J
import net.alummahnow.core.bridge.studio.core.obj
import net.alummahnow.core.bridge.studio.core.s
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Calls to admin-api with the signed-in person's token, over the private client. URLs and bodies are never logged: they name people
 * and what was reported.
 */
class AdminHttp(
    private val adminApi: String,
    private val accessToken: suspend () -> String?,
    private val http: OkHttpClient = PrivateHttp.client
) {
    /** [path] is from the app's own words after `/api/`; whatever comes from the server or a link goes in [ids], each a `*` of it. */
    internal suspend fun send(
        method: String,
        path: String,
        ids: List<String> = emptyList(),
        query: List<Pair<String, String>> = emptyList(),
        body: JsonObject? = null,
        headers: Map<String, String> = emptyMap()
    ): JsonElement {
        val token = accessToken() ?: throw CoreError.NotSignedIn()
        val left = ArrayDeque(ids)
        val url = adminApi.trimEnd('/').toHttpUrl().newBuilder().addPathSegment("api").apply {
            path.split('/').forEach { addPathSegment(if (it == "*") step(left.removeFirst()) else it) }
            query.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
        val request = PrivateHttp.request(url.toString())
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .method(method, if (method == "GET") null else (body ?: JsonObject(emptyMap())).toString().toRequestBody(JSON))
            .build()
        return withContext(Dispatchers.IO) { answer(request) }
    }

    private fun answer(request: Request): JsonElement = try {
        http.newCall(request).execute().use { answer ->
            val bytes = answer.body.bytes()
            if (!answer.isSuccessful) throw failure(answer.code, bytes)
            parse(bytes)
        }
    } catch (e: IOException) {
        throw HttpReviewService.transport(e)
    }

    internal suspend fun <T> get(
        type: DeserializationStrategy<T>,
        path: String,
        ids: List<String> = emptyList(),
        query: List<Pair<String, String>> = emptyList()
    ): T = decode(type, send("GET", path, ids, query))

    companion object {
        /** [CoreError.Unavailable]'s reason when a part of the server is switched off. */
        const val FEATURE_OFF = "feature_off"
        private const val HTTP_NOT_FOUND = 404
        private const val MAX_ID = 300
        private val JSON = "application/json".toMediaType()

        /** An ID as one step of a path: whatever could reach another route is refused. */
        private fun step(id: String): String {
            if (id.length > MAX_ID) throw CoreError.NotFound("id")
            return runCatching { SafeInput.requirePathSegment(id, "id") }.getOrElse { throw CoreError.NotFound("id") }
        }

        private fun parse(bytes: ByteArray): JsonElement = try {
            J.parse(bytes.decodeToString())
        } catch (e: SerializationException) {
            throw CoreError.Decode(e)
        }

        internal fun <T> decode(type: DeserializationStrategy<T>, answer: JsonElement): T = try {
            J.json.decodeFromJsonElement(type, answer.obj()?.get("result") ?: throw SerializationException("no result"))
        } catch (e: IllegalArgumentException) {
            throw CoreError.Decode(e)
        }

        internal fun failure(status: Int, bytes: ByteArray): Exception {
            val body = runCatching { J.parse(bytes.decodeToString()).obj() }.getOrNull()
            // Older routes put the code where the words go.
            val code = body?.s("code") ?: body?.s("error")
            return when {
                code in AdminRefusal.KNOWN -> AdminRefusal(code!!)
                status == HTTP_NOT_FOUND && code == FEATURE_OFF -> CoreError.Unavailable(FEATURE_OFF)
                else -> HttpReviewService.failure(status, bytes)
            }
        }

        /** ISO 8601, or SQLite's own `2026-12-24 10:00:00`, which is UTC; null for anything else. */
        internal fun date(text: String?): Instant? = text?.let {
            runCatching { Instant.parse(it) }.getOrNull()
                ?: runCatching { LocalDateTime.parse(it.replace(' ', 'T')).toInstant(ZoneOffset.UTC) }.getOrNull()
        }

        internal fun date(milliseconds: Double?): Instant? = milliseconds?.let { Instant.ofEpochMilli(it.toLong()) }
    }
}

/** A list whose unreadable rows are left out: one row with a surprise in it must not hide the others. */
@Serializable(KeptSerializer::class)
internal class Kept<T>(val rows: List<T>)

internal class KeptSerializer<T>(private val row: KSerializer<T>) : KSerializer<Kept<T>> {
    override val descriptor: SerialDescriptor = ListSerializer(row).descriptor

    override fun deserialize(decoder: Decoder): Kept<T> {
        val list = (decoder as JsonDecoder).decodeJsonElement() as? JsonArray ?: throw SerializationException("not a list")
        return Kept(
            list.mapNotNull { element ->
                try {
                    decoder.json.decodeFromJsonElement(row, element)
                } catch (e: IllegalArgumentException) {
                    AunLog.w("admin", "a row could not be read", "type" to e.javaClass.simpleName)
                    null
                }
            }
        )
    }

    override fun serialize(encoder: Encoder, value: Kept<T>) = throw SerializationException("read only")
}

/**
 * Where staff watch a video, as on the web admin (`GET /api/content/videos/:id`): signed for a short while, so it is asked for when it is
 * wanted and kept nowhere.
 */
@Serializable
internal class VideoAddress(
    /** Every ready copy, in the order to try them; servers from before it only have [playUrl]. */
    private val sources: List<Copy>? = null,
    private val playUrl: String? = null,
    private val videoUrl: String? = null
) {
    @Serializable
    class Copy(val src: String)

    /** The copies in the order to try them; none when the video has nothing to play yet. */
    val urls: List<String>
        get() = (sources.orEmpty().map(Copy::src).ifEmpty { listOf(playUrl) } + videoUrl).mapNotNull(AdminQueue::address).distinct()
}

/** Somebody or something the server names. */
@Serializable
internal class Named(val id: String? = null, val name: String? = null)

/** A name in both languages: the reader's, else the other. */
@Serializable
internal class Words(val en: String? = null, val ar: String? = null) {
    /** The reader's own; null when it is not there. */
    fun own(language: String): String? = (if (language == "ar") ar else en).filled()

    fun text(language: String): String? = own(language) ?: en.filled() ?: ar.filled()
}

internal fun String?.filled(): String? = this?.takeIf { it.isNotBlank() }
