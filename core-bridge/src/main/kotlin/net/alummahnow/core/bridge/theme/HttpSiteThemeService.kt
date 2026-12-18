package net.alummahnow.core.bridge.theme

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** The site theme an admin picks (`site.theme`), as every website reads it. */
fun interface SiteThemeService {
    /** The theme id the websites render (`data-theme`): a built-in id, or the id of a theme package made in the admin. */
    suspend fun siteTheme(): String
}

/**
 * admin-api's `GET /public/site-theme` (AlUmmahNow `apps/admin-api/src/lib/siteSettings.ts`), the same answer the web
 * apps render from (`apps/web/src/lib/theme/site-theme.ts`): `{ "theme": "fawanees" }`, plus `package` for a custom
 * theme. Public, no token. A failed read throws, so the caller keeps the theme it shows.
 */
class HttpSiteThemeService(
    adminApiBaseUrl: String,
    private val client: OkHttpClient = OkHttpClient()
) : SiteThemeService {
    private val url: HttpUrl = adminApiBaseUrl.toHttpUrl().newBuilder().addPathSegments("public/site-theme").build()

    override suspend fun siteTheme(): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        val body = try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw CoreError.Http(response.code)
                response.body.string()
            }
        } catch (e: IOException) {
            AunLog.w("site-theme", "network error", "error" to e.message)
            throw CoreError.Network(e)
        }
        val theme = try {
            ((Json.parseToJsonElement(body) as? JsonObject)?.get("theme") as? JsonPrimitive)
                ?.takeIf { it.isString }?.content
        } catch (e: IllegalArgumentException) {
            throw CoreError.Decode(e)
        }
        theme ?: throw CoreError.Decode(IllegalStateException("no theme in the answer"))
    }
}
