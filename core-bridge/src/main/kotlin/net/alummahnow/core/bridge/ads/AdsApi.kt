package net.alummahnow.core.bridge.ads

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.alummahnow.core.bridge.AunLog
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** The public ads, the same for everyone, and the count of totals. Neither says anything about the person or the page. */
interface AdsApi {
    /** Empty when there are none, and for any failure. */
    suspend fun ads(surface: AdSurface, language: AdLanguage): List<AdItem>

    /** Sent once and forgotten: no retry and no queue. */
    suspend fun count(creative: String, surface: AdSurface, language: AdLanguage, event: AdCountEvent)
}

/**
 * api-videos' `GET /api/v1/ads` and `POST /api/v1/ads/count` (AlUmmahNow `docs/features/ads.md`). It has a client of its
 * own, never the app's: no token, cookie, app name or cache can reach these requests.
 */
class HttpAdsApi(baseUrl: String) : AdsApi {
    private val base: HttpUrl = baseUrl.toHttpUrl()
    private val client by lazy {
        OkHttpClient.Builder()
            .callTimeout(SLOW_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .build()
    }

    override suspend fun ads(surface: AdSurface, language: AdLanguage): List<AdItem> {
        val url = base.newBuilder().addPathSegments("api/v1/ads")
            .addQueryParameter("surface", surface.key)
            .addQueryParameter("platform", PLATFORM)
            .addQueryParameter("lang", language.key)
            .build()
        return send(Request.Builder().url(url).build())?.let(AdReader::read).orEmpty()
    }

    override suspend fun count(creative: String, surface: AdSurface, language: AdLanguage, event: AdCountEvent) {
        val message = buildJsonObject {
            put("creative", creative)
            put("surface", surface.key)
            put("platform", PLATFORM)
            put("language", language.key)
            put("event", event.key)
        }
        val url = base.newBuilder().addPathSegments("api/v1/ads/count").build()
        send(Request.Builder().url(url).post(message.toString().toByteArray().toRequestBody(JSON)).build())
    }

    private suspend fun send(request: Request): String? = withContext(Dispatchers.IO) {
        try {
            client.newCall(request).execute().use { if (it.isSuccessful) it.body.string() else null }
        } catch (e: IOException) {
            AunLog.w("ads", "no answer", "type" to e.javaClass.simpleName)
            null
        }
    }

    private companion object {
        const val PLATFORM = "android"

        /** Slower than this: no ad. */
        const val SLOW_SECONDS = 5L
        val JSON = "application/json".toMediaType()
    }
}
