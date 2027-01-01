package net.alummahnow.core.bridge.links

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.alummahnow.core.bridge.AunLog
import okhttp3.OkHttpClient
import okhttp3.Request

/** The certificates the brand's site says an app of ours is signed with, as lower-case SHA-256 hex. */
fun interface AppCertificates {
    /** Empty when the site names none; null when it could not be read. */
    suspend fun of(packageName: String): Set<String>?
}

/**
 * Read from the site's `/.well-known/assetlinks.json`, the list Android itself checks App Links against. Play signs each
 * app with a key of its own, so two of our apps from Play do not share one.
 */
class SiteAppCertificates(
    private val webBaseUrl: String,
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(TIMEOUT_S, TimeUnit.SECONDS).build()
) : AppCertificates {
    override suspend fun of(packageName: String): Set<String>? = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url("$webBaseUrl/.well-known/assetlinks.json").build()).execute().use { answer ->
                if (answer.isSuccessful) parse(answer.body.string(), packageName) else null
            }
        } catch (error: IOException) {
            AunLog.w("links", "app certificates not read", "error" to error.message)
            null
        }
    }

    companion object {
        private const val TIMEOUT_S = 3L
        private val SHA256 = Regex("[0-9a-f]{64}")

        internal fun parse(json: String, packageName: String): Set<String>? {
            val statements = try {
                Json.parseToJsonElement(json) as? JsonArray
            } catch (_: IllegalArgumentException) {
                null
            }
            if (statements == null) return null
            return statements
                .mapNotNull { (it as? JsonObject)?.get("target") as? JsonObject }
                .filter { it.text("namespace") == "android_app" && it.text("package_name") == packageName }
                .flatMap { (it["sha256_cert_fingerprints"] as? JsonArray).orEmpty() }
                .mapNotNull { (it as? JsonPrimitive)?.content?.replace(":", "")?.lowercase() }
                .filter(SHA256::matches)
                .toSet()
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.content
    }
}
