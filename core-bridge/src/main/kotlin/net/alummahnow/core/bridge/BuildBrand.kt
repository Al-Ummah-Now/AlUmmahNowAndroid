package net.alummahnow.core.bridge

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A name in the app's two languages. */
@Serializable
data class BrandName(val en: String, val ar: String) {
    fun of(language: String): String = if (language == "ar") ar else en
}

/** One environment's sites: the videos site, its short links, every host, and the support pages (`{lang}` in each). */
@Serializable
data class BrandSite(val web: String, val shortLinks: String? = null, val hosts: List<String>, val links: Map<String, String>)

/**
 * The brand (tenant) a build is for, set by the build from `brands/` (docs/BRANDS.md). The Admin app serves every
 * brand and reads the open one from its own brand list instead.
 */
@Serializable
data class Brand(
    /** The tenant ID. */
    val id: String,
    val name: BrandName,
    /** The brand in a file name: `<fileName>-data-2026-12-20.json`. */
    val fileName: String,
    /** The product in the User-Agent: `<userAgent>-Viewer-Android/1.0`. */
    val userAgent: String,
    /** The theme shown until the brand's site theme is known. */
    val siteTheme: String,
    /** The custom scheme of the brand's Viewer app. */
    val viewerScheme: String,
    val sites: List<BrandSite>
) {
    /** The site [webHost] is the videos host of. */
    fun siteOfWeb(webHost: String): BrandSite? = sites.firstOrNull { it.web.equals(webHost, ignoreCase = true) }

    /** The site any of its hosts ([host]: web, API, short links) belongs to. */
    fun siteOf(host: String): BrandSite? = sites.firstOrNull { site -> site.hosts.any { it.equals(host, ignoreCase = true) } }
}

val BuildBrand: Brand by lazy { Json.decodeFromString(Brand.serializer(), BuildConfig.BRAND) }
