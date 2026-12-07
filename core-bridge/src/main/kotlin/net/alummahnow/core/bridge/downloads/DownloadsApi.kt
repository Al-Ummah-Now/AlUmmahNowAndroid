package net.alummahnow.core.bridge.downloads

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.alummahnow.core.bridge.AunClient
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** One answer of `POST /api/v1/downloads/sync`. */
@Serializable
data class AvailabilitySyncDecision(
    val videoId: String,
    val available: Boolean,
    val reason: String? = null
)

/** One entry of the urgent revocations feed (E14-D8): only a sequence number and a video id. */
@Serializable
data class DownloadRevocation(val seq: Long, val videoId: String)

@Serializable
data class DownloadRevocationsPage(
    val items: List<DownloadRevocation> = emptyList(),
    val nextCursor: Long = 0,
    val hasMore: Boolean = false
)

/** Thrown when the caller is signed out or the token was rejected; the sync stops without touching files. */
class DownloadsNotSignedInException : IOException("downloads_not_signed_in")

/**
 * Viewer offline-download cleanup routes (Epic 14). Both are signed-in only and exempt from the
 * `offlineDownloads` switch, so local copies keep being cleaned up after the feature is turned off.
 */
interface DownloadsApi {
    /** `POST /api/v1/downloads/sync` for at most [MAX_SYNC_BATCH] ids. */
    suspend fun sync(videoIds: List<String>, bearerToken: String): List<AvailabilitySyncDecision>

    /** `GET /api/v1/downloads/revocations?since=<seq>`. */
    suspend fun revocations(since: Long, bearerToken: String): DownloadRevocationsPage

    companion object {
        const val MAX_SYNC_BATCH = 50
    }
}

class HttpDownloadsApi(
    baseUrl: String,
    private val client: OkHttpClient = OkHttpClient(),
    private val clientHeader: String? = null
) : DownloadsApi {
    private val base: HttpUrl = baseUrl.toHttpUrl()
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Serializable
    private data class SyncBody(val videoIds: List<String>)

    @Serializable
    private data class SyncResponse(val results: List<AvailabilitySyncDecision> = emptyList())

    override suspend fun sync(videoIds: List<String>, bearerToken: String): List<AvailabilitySyncDecision> {
        require(videoIds.size <= DownloadsApi.MAX_SYNC_BATCH) { "sync batch too large" }
        if (videoIds.isEmpty()) return emptyList()
        val url = base.newBuilder().addPathSegments("api/v1/downloads/sync").build()
        val body = json.encodeToString(SyncBody(videoIds)).toRequestBody("application/json".toMediaType())
        val text = execute(request(url, bearerToken).post(body).build())
        return json.decodeFromString<SyncResponse>(text).results
    }

    override suspend fun revocations(since: Long, bearerToken: String): DownloadRevocationsPage {
        val url = base.newBuilder()
            .addPathSegments("api/v1/downloads/revocations")
            .addQueryParameter("since", since.coerceAtLeast(0L).toString())
            .build()
        return json.decodeFromString(execute(request(url, bearerToken).get().build()))
    }

    private fun request(url: HttpUrl, bearerToken: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $bearerToken")
            .apply { clientHeader?.let { header(AunClient.HEADER, it) } }

    private suspend fun execute(req: Request): String = withContext(Dispatchers.IO) {
        client.newCall(req).execute().use { resp ->
            if (resp.code == 401) throw DownloadsNotSignedInException()
            if (!resp.isSuccessful) throw IOException("downloads_http_${resp.code}")
            resp.body.string()
        }
    }
}
