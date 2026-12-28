package net.alummahnow.core.bridge.links

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import net.alummahnow.core.bridge.BuildBrand
import net.alummahnow.core.bridge.studio.AnalyticsRange

/**
 * An in-app destination for a link to the videos site (Android App Links), short links, or a
 * custom-scheme link.
 *
 * The site paths each app claims are fixed by the server's `assetlinks.json` table (NAT-REL contract):
 * viewer: `/app/auth/callback`, `/{en,ar}/video/…`, `/shorts/…`, `/live/…`, `/playlist/…`, `/post/…`, `/@…` (each also
 * without the locale prefix); Studio: `/app/studio/…` and `/{en,ar}/studio/…`.
 */
sealed interface AppLink {
    /** `en` or `ar` when the link carried a locale prefix or `?lang=`, else null. */
    val lang: String?

    data class Video(val id: String, override val lang: String? = null) : AppLink
    data class Short(val id: String, override val lang: String? = null) : AppLink
    data class Live(val id: String, override val lang: String? = null) : AppLink
    data class Playlist(val id: String, override val lang: String? = null) : AppLink
    data class Post(val id: String, override val lang: String? = null) : AppLink

    /** A channel page, `/@handle` (the handle without `@`, percent-decoded: handles may be Arabic). */
    data class Channel(val handle: String, override val lang: String? = null) : AppLink

    /** A channel page addressed by channel id (`/c/{id}` or `/channel/{id}`). */
    data class ChannelId(val id: String, override val lang: String? = null) : AppLink

    /** `/app/auth/callback?…`: the sign-in redirect over https. [query] is the raw query string. */
    data class AuthCallback(val query: String?) : AppLink {
        override val lang: String? get() = null
    }

    /** A Studio page: optional channel, section and video (to edit), mirroring the web Studio's routes. */
    data class Studio(
        val channelId: String? = null,
        val section: StudioSection? = null,
        val videoId: String? = null,
        override val lang: String? = null,
        /** The period of the Analytics page (`?period=7|28|90|365`), as a home screen widget shows it. */
        val range: AnalyticsRange? = null,
        /** The one live stream of [StudioSection.LIVE]. */
        val streamId: String? = null,
        /** One invitation to collaborate (`/studio/collaborations/{id}`): the server says which channel it is for. */
        val collaborationId: String? = null
    ) : AppLink
}

enum class StudioSection { DASHBOARD, CONTENT, ANALYTICS, PERMISSIONS, LIVE, COLLABORATIONS, COLLABORATION_SETTINGS }

/** Parsed link together with optional playback query parameters (`?t=`, `?list=`, `?index=`, `?lang=`). */
data class AppLinkInvocation(
    val link: AppLink,
    val startSeconds: Long? = null,
    val playlistId: String? = null,
    val playlistIndex: Int? = null,
    val lang: String? = link.lang
)

/** Parses links into [AppLink]s. Pure JVM (no android.net.Uri), so it is unit-tested directly. */
object AppLinkParser {
    /** `{channel}/content/live/{id}`, after `/studio`. */
    private const val LIVE_STREAM_PARTS = 4

    /** `{channel}/content/{page}`, after `/studio`. */
    private const val PAGE_PARTS = 3
    private val LOCALES = setOf("en", "ar")

    /**
     * Parses [link] if it is `https://[webHost]/…`, `https://[shortLinkHost]/…` (case-insensitive host), or one of
     * the Viewer's custom scheme (`<scheme>://watch/{id}`). Anything else, including other hosts and plain http, is null.
     */
    fun parse(link: String, webHost: String, shortLinkHost: String? = null): AppLink? =
        parseInvocation(link, webHost, shortLinkHost)?.link

    fun parseInvocation(link: String, webHost: String, shortLinkHost: String? = null): AppLinkInvocation? {
        val uri = try {
            URI(link.trim())
        } catch (_: URISyntaxException) {
            return null
        }
        val queryMap = parseQuery(uri.rawQuery)
        val queryLang = queryMap["lang"]?.takeIf { it in LOCALES }
        val appLink = when (uri.scheme?.lowercase()) {
            "https" -> when {
                uri.rawUserInfo != null -> null
                uri.host.equals(webHost, ignoreCase = true) ->
                    parsePath(uri.rawPath.orEmpty(), uri.rawQuery, queryLang).withPeriod(queryMap["period"])
                shortLinkHost != null && uri.host.equals(shortLinkHost, ignoreCase = true) ->
                    parseShortPath(uri.rawPath.orEmpty(), queryLang)
                else -> null
            }
            BuildBrand.viewerScheme -> parseCustom(uri)
            else -> null
        } ?: return null

        val startSeconds = ShortLinks.parseTimestampSeconds(queryMap["t"])
        val playlistId = queryMap["list"]?.takeIf(::isSafeId)
        val playlistIndex = queryMap["index"]?.toIntOrNull()?.takeIf { it >= 0 }
        return AppLinkInvocation(
            link = appLink,
            startSeconds = startSeconds,
            playlistId = playlistId,
            playlistIndex = if (playlistId != null) playlistIndex else null,
            lang = appLink.lang ?: queryLang
        )
    }

    private fun AppLink?.withPeriod(days: String?): AppLink? {
        if (this !is AppLink.Studio || section != StudioSection.ANALYTICS) return this
        return copy(range = AnalyticsRange.entries.firstOrNull { it.days.toString() == days })
    }

    private fun parseCustom(uri: URI): AppLink? {
        if (uri.host != "watch") return null
        val id = segments(uri.rawPath.orEmpty()).firstOrNull()?.takeIf(::isSafeId) ?: return null
        return AppLink.Video(id)
    }

    private fun parseShortPath(rawPath: String, queryLang: String?): AppLink? {
        val all = segments(rawPath)
        val head = all.firstOrNull()
        val id = all.getOrNull(1)?.takeIf { all.size == 2 && isSafeId(it) }
        return when {
            head == null -> null
            head.startsWith("@") && all.size == 1 ->
                head.substring(1).takeIf(::isSafeHandle)?.let { AppLink.Channel(it, queryLang) }
            id == null -> null
            head == "v" -> AppLink.Video(id, queryLang)
            head == "s" -> AppLink.Short(id, queryLang)
            head == "e" -> AppLink.Live(id, queryLang)
            head == "c" -> AppLink.ChannelId(id, queryLang)
            head == "p" -> AppLink.Post(id, queryLang)
            head == "l" -> AppLink.Playlist(id, queryLang)
            else -> null
        }
    }

    private fun parsePath(rawPath: String, rawQuery: String?, queryLang: String?): AppLink? {
        val all = segments(rawPath)
        if (all.size >= 2 && all[0] == "app") {
            return when {
                all[1] == "auth" && all.getOrNull(2) == "callback" && all.size == 3 -> AppLink.AuthCallback(rawQuery)
                all[1] == "studio" -> studio(all.drop(2), lang = null)
                else -> null
            }
        }
        val pathLang = all.firstOrNull()?.takeIf { it in LOCALES }
        val rest = if (pathLang != null) all.drop(1) else all
        val lang = pathLang ?: queryLang
        val head = rest.firstOrNull() ?: return null
        val id = rest.getOrNull(1)?.takeIf(::isSafeId)
        return when {
            head.startsWith("@") -> head.substring(1).takeIf(::isSafeHandle)?.let { AppLink.Channel(it, lang) }
            head == "studio" && pathLang != null -> studio(rest.drop(1), pathLang)
            id == null -> null
            head == "video" -> AppLink.Video(id, lang)
            head == "shorts" -> AppLink.Short(id, lang)
            head == "live" -> AppLink.Live(id, lang)
            head == "playlist" -> AppLink.Playlist(id, lang)
            head == "post" -> AppLink.Post(id, lang)
            head == "channel" -> AppLink.ChannelId(id, lang)
            else -> null
        }
    }

    /**
     * The web Studio's routes: `/studio`, `/studio/video/{id}/{action}`, `/studio/go/…`, `/studio/{channel}`,
     * `/studio/{channel}/{dashboard|analytics}`, `/studio/{channel}/content/videos[/{id}/edit]`,
     * `/studio/{channel}/content/live/{id}`, `/studio/{channel}/settings/permissions`, `/studio/collaborations/{id}`,
     * `/studio/{channel}/{content|settings}/collaborations`.
     */
    private fun studio(s: List<String>, lang: String?): AppLink.Studio {
        val first = s.firstOrNull()?.takeIf(::isSafeId) ?: return AppLink.Studio(lang = lang)
        return when (first) {
            "video" -> AppLink.Studio(videoId = s.getOrNull(1)?.takeIf(::isSafeId), lang = lang)
            "collaborations" -> AppLink.Studio(
                section = StudioSection.COLLABORATIONS,
                lang = lang,
                collaborationId = s.getOrNull(1)?.takeIf(::isSafeId)
            )
            "go" -> AppLink.Studio(
                section = when (s.getOrNull(1)) {
                    "analytics" -> StudioSection.ANALYTICS
                    "content" -> StudioSection.CONTENT
                    "dashboard" -> StudioSection.DASHBOARD
                    else -> null
                },
                lang = lang
            )
            else -> when (s.getOrNull(1)) {
                null, "dashboard" -> AppLink.Studio(first, StudioSection.DASHBOARD, lang = lang)
                "analytics" -> AppLink.Studio(first, StudioSection.ANALYTICS, lang = lang)
                "content" -> {
                    if (s.size == PAGE_PARTS && s[2] == "collaborations") {
                        return AppLink.Studio(first, StudioSection.COLLABORATIONS, lang = lang)
                    }
                    val stream = if (s.size == LIVE_STREAM_PARTS && s[2] == "live") s[LIVE_STREAM_PARTS - 1].takeIf(::isSafeId) else null
                    if (stream != null) return AppLink.Studio(first, StudioSection.LIVE, lang = lang, streamId = stream)
                    val video = if (s.getOrNull(2) == "videos") s.getOrNull(3)?.takeIf(::isSafeId) else null
                    AppLink.Studio(first, StudioSection.CONTENT, video, lang)
                }
                "settings" -> {
                    val page = when (s.getOrNull(2)) {
                        "permissions" -> StudioSection.PERMISSIONS
                        "collaborations" -> StudioSection.COLLABORATION_SETTINGS
                        else -> null
                    }
                    AppLink.Studio(first, page, lang = lang)
                }
                else -> AppLink.Studio(first, lang = lang)
            }
        }
    }

    /** Ids go into in-app routes: only URL-safe id characters, so a decoded `/`, `?` or `%` can't forge a route. */
    internal fun isSafeId(s: String): Boolean = ID.matches(s)

    /** Handles may be Arabic; they only ever leave the app as the original URL, but still no separators or control chars. */
    internal fun isSafeHandle(s: String): Boolean =
        s.length in 1..MAX_HANDLE &&
            s != "." &&
            s != ".." &&
            s.none { it in HANDLE_STOPS || it.isWhitespace() || it < ' ' || it == '\u007F' }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
            val rawVal = if (idx >= 0) pair.substring(idx + 1) else ""
            val key = decodeSegment(rawKey)
            if (key.isNotEmpty() && key !in out) {
                out[key] = decodeSegment(rawVal)
            }
        }
        return out
    }

    private fun decodeSegment(s: String): String = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")

    private const val HANDLE_STOPS = "/?#\\"

    private val ID = Regex("^[A-Za-z0-9_-]{1,128}$")
    private const val MAX_HANDLE = 100

    private fun segments(rawPath: String): List<String> =
        rawPath.split('/').filter { it.isNotEmpty() }.map(::decodeSegment)
}
