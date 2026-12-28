package net.alummahnow.core.bridge.notifications

import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import net.alummahnow.core.ApiClient
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.internal.ServerRowsSerializer
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.core.coreCall
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** How opening the notification bell affects the badge (`seen` clears unseen count; `read` marks visible items read). */
@Serializable
enum class NotificationMenuOpenMode {
    @SerialName("seen")
    SEEN,

    @SerialName("read")
    READ
}

/** Bell badge counts from `GET /api/notifications/unread-count` and `GET /api/notifications`. */
data class NotificationBadge(
    val unreadCount: Int = 0,
    val unseenCount: Int = 0,
    val menuOpen: NotificationMenuOpenMode = NotificationMenuOpenMode.SEEN
) {
    val visibleCount: Int
        get() = maxOf(0, if (menuOpen == NotificationMenuOpenMode.READ) unreadCount else unseenCount)
}

/** Local-day prayer quiet window in minutes from midnight (`0..1439`). */
@Serializable
data class PrayerQuietWindow(
    val startMinute: Int,
    val endMinute: Int
)

/** Daily quiet window + optional prayer-time quiet windows (`E22-D6`). */
@Serializable
data class NotificationQuietHours(
    val enabled: Boolean = false,
    val timezone: String = "UTC",
    val startMinute: Int = DEFAULT_START_MINUTE,
    val endMinute: Int = DEFAULT_END_MINUTE,
    val prayerQuietEnabled: Boolean = false,
    val prayerWindows: List<PrayerQuietWindow> = emptyList()
) {
    fun containsMinute(minuteOfDay: Int): Boolean {
        val minute = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        if (enabled && windowContains(startMinute, endMinute, minute)) return true
        if (prayerQuietEnabled) {
            return prayerWindows.take(MAX_PRAYER_WINDOWS).any { windowContains(it.startMinute, it.endMinute, minute) }
        }
        return false
    }

    companion object {
        const val DEFAULT_START_MINUTE = 1320
        const val DEFAULT_END_MINUTE = 360
        private const val MINUTES_PER_DAY = 1440
        private const val MAX_PRAYER_WINDOWS = 5

        private fun windowContains(start: Int, end: Int, minute: Int): Boolean {
            if (start == end) return false
            return if (start < end) minute in start until end else minute >= start || minute < end
        }
    }
}

/**
 * Only the fields that change (`PUT /api/notifications/quiet-hours`). The server keeps every field that is
 * left out, so a patch never resets another device's prayer windows and `false` is always sent explicitly.
 */
@Serializable
data class QuietHoursPatch(
    val enabled: Boolean? = null,
    val timezone: String? = null,
    val startMinute: Int? = null,
    val endMinute: Int? = null,
    val prayerQuietEnabled: Boolean? = null
)

data class NotificationEntry(
    val id: String,
    val category: String,
    val notificationType: String,
    val notificationKey: String,
    val isUnread: Boolean,
    val createdAtMs: Long,
    val params: Map<String, String> = emptyMap(),
    /** Site-relative path the row opens (`/en/video/…`), or null when the row has no target. */
    val actionUrl: String? = null
) {
    /** A param in the reader's language: `name_ar` for Arabic when present, else `name`. */
    fun param(name: String, language: String): String {
        val localized = if (language == "ar") params["${name}_ar"] else params["${name}_en"]
        return localized?.takeIf { it.isNotBlank() } ?: params[name].orEmpty()
    }
}

data class NotificationsPage(
    val items: List<NotificationEntry>,
    val badge: NotificationBadge,
    val nextCursor: String? = null
)

/** Unified online event from `GET /api/events` (`E22-D7`). */
@Serializable
data class CalendarEvent(
    val streamId: String,
    val channelId: String,
    val channelName: String,
    val channelNameAr: String? = null,
    val channelHandle: String? = null,
    val title: String,
    val description: String? = null,
    val kind: String,
    val eventType: String = "live",
    val status: String,
    val scheduledStartAt: String? = null,
    val startedAt: String? = null,
    val watchPath: String
) {
    fun localizedChannelName(language: String): String =
        if (language == "ar" && !channelNameAr.isNullOrBlank()) channelNameAr else channelName
}

/**
 * Which kinds of notifications the person gets (`GET /api/notifications/settings`). [categories] are the ones this
 * server lets them choose: one whose feature is off is not listed, and is not shown.
 */
@Serializable
data class NotificationSettings(
    val settings: Map<String, Boolean> = emptyMap(),
    val categories: List<String> = emptyList()
) {
    fun offers(category: String): Boolean = category in categories

    /** On unless it was turned off, as on the server. */
    fun isOn(category: String): Boolean = settings[category] != false

    companion object {
        const val COLLABORATIONS = "collaborations"
    }
}

interface NotificationsRepository {
    suspend fun badge(): NotificationBadge
    suspend fun list(limit: Int = 20, cursor: String? = null): NotificationsPage
    suspend fun markSeen(ids: List<String>): NotificationBadge
    suspend fun markAllRead(): NotificationBadge
    suspend fun quietHours(): NotificationQuietHours
    suspend fun updateQuietHours(patch: QuietHoursPatch): NotificationQuietHours
    suspend fun settings(): NotificationSettings = NotificationSettings()

    /** Turns one category on or off; the others stay as they are. */
    suspend fun setCategory(category: String, on: Boolean): NotificationSettings = NotificationSettings()
}

/**
 * Event list filter. Live streams and premieres are stream `kind`s; jumuah, taraweeh, conference and halqa
 * are `eventType`s (server `LIVE_STREAM_KINDS` / `LIVE_EVENT_TYPES`).
 */
enum class EventsFilter(val kind: String? = null, val eventType: String? = null) {
    ALL,
    LIVE(kind = "live"),
    PREMIERE(kind = "premiere"),
    HALQA(eventType = "halqa")
}

interface EventsRepository {
    suspend fun viewerFeatures(): UserFeatures
    suspend fun upcomingEvents(filter: EventsFilter = EventsFilter.ALL, limit: Int = 24): List<CalendarEvent>
}

interface AppPushRegistrar {
    suspend fun register(app: String, installId: String, token: String, locale: String, appVersion: String)
    suspend fun unregister(installId: String)
}

/** Viewer transport using the signed-in viewer's bearer token. */
class HttpNotificationsRepository(
    baseUrl: String,
    accessToken: suspend () -> String?,
    client: OkHttpClient = OkHttpClient()
) : NotificationsRepository by NotificationsApi({ call ->
    val token = accessToken()
    if (token == null && call.method == "POST") {
        """{"result":{}}"""
    } else {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegments(call.pathTemplate.trimStart('/')).apply {
            call.query.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        executeJson<JsonObject>(client, Json, call.method, url, call.bodyJson, token ?: throw CoreError.NotSignedIn()).toString()
    }
})

/** Studio transport pinned to the account's core client, including token refresh on 401. */
class CoreNotificationsRepository(client: () -> ApiClient) : NotificationsRepository by NotificationsApi({ call ->
    withContext(Dispatchers.IO) { coreCall { client().requestPath(call).body } }
})

private class NotificationsApi(private val execute: suspend (PathCall) -> String) : NotificationsRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        // `false` and `0` must reach the server: a missing field means "keep the current value".
        encodeDefaults = true
    }

    @Serializable
    private data class Envelope<T>(val result: T)

    @Serializable
    private data class CountsDto(
        val unreadCount: Int = 0,
        val unseenCount: Int? = null,
        val menuOpen: NotificationMenuOpenMode = NotificationMenuOpenMode.SEEN
    ) {
        fun toBadge() = NotificationBadge(unreadCount, unseenCount ?: unreadCount, menuOpen)
    }

    @Serializable
    private data class ItemDto(
        val id: String,
        val category: String,
        val notificationType: String,
        val notificationKey: String,
        val params: Map<String, JsonElement>? = null,
        val actionUrl: String? = null,
        val isRead: Boolean = false,
        val createdAt: String? = null
    )

    @Serializable
    private data class ListDto(
        @Serializable(ServerRowsSerializer::class) val items: List<ItemDto> = emptyList(),
        val unreadCount: Int = 0,
        val unseenCount: Int? = null,
        val menuOpen: NotificationMenuOpenMode = NotificationMenuOpenMode.SEEN,
        val nextCursor: String? = null
    )

    @Serializable
    private data class SeenBody(val ids: List<String>)

    override suspend fun badge(): NotificationBadge =
        send<Envelope<CountsDto>>("GET", "/api/notifications/unread-count").result.toBadge()

    override suspend fun list(limit: Int, cursor: String?): NotificationsPage {
        val clamped = limit.coerceIn(1, MAX_PAGE_SIZE)
        val query = buildMap {
            put("limit", clamped.toString())
            if (!cursor.isNullOrBlank()) put("cursor", cursor)
        }
        val dto = send<Envelope<ListDto>>("GET", "/api/notifications", query = query).result
        val entries = dto.items.map { item ->
            NotificationEntry(
                id = item.id,
                category = item.category,
                notificationType = item.notificationType,
                notificationKey = item.notificationKey,
                isUnread = !item.isRead,
                createdAtMs = item.createdAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L,
                params = item.params.orEmpty().mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull.orEmpty() },
                actionUrl = item.actionUrl?.takeIf { it.startsWith("/") && !it.startsWith("//") }
            )
        }
        val badge = NotificationBadge(dto.unreadCount, dto.unseenCount ?: dto.unreadCount, dto.menuOpen)
        return NotificationsPage(entries, badge, dto.nextCursor)
    }

    override suspend fun markSeen(ids: List<String>): NotificationBadge {
        val payload = json.encodeToString(SeenBody.serializer(), SeenBody(ids.take(MAX_SEEN_IDS)))
        return send<Envelope<CountsDto>>("POST", "/api/notifications/seen", body = payload).result.toBadge()
    }

    override suspend fun markAllRead(): NotificationBadge =
        send<Envelope<CountsDto>>("POST", "/api/notifications/read-all", body = "{}").result.toBadge()

    override suspend fun quietHours(): NotificationQuietHours =
        send<Envelope<NotificationQuietHours>>("GET", "/api/notifications/quiet-hours").result

    override suspend fun updateQuietHours(patch: QuietHoursPatch): NotificationQuietHours {
        val payload = patchJson.encodeToString(QuietHoursPatch.serializer(), patch)
        return send<Envelope<NotificationQuietHours>>("PUT", "/api/notifications/quiet-hours", body = payload).result
    }

    override suspend fun settings(): NotificationSettings =
        send<Envelope<NotificationSettings>>("GET", "/api/notifications/settings").result

    @Serializable
    private data class SettingsBody(val settings: Map<String, Boolean>)

    override suspend fun setCategory(category: String, on: Boolean): NotificationSettings {
        val payload = json.encodeToString(SettingsBody.serializer(), SettingsBody(mapOf(category to on)))
        return send<Envelope<NotificationSettings>>("PUT", "/api/notifications/settings", body = payload).result
    }

    /** Leaves out unchanged (null) fields; every set field, `false` included, is written. */
    private val patchJson = Json { explicitNulls = false }

    private suspend inline fun <reified T> send(
        method: String,
        path: String,
        body: String? = null,
        query: Map<String, String> = emptyMap()
    ): T {
        val result = execute(
            PathCall(
                method = method,
                pathTemplate = path,
                pathParams = emptyMap(),
                query = query,
                headers = emptyMap(),
                bodyJson = body,
                idempotencyKey = if (method == "GET") null else UUID.randomUUID().toString(),
                authRequired = true
            )
        )
        return try {
            json.decodeFromString<T>(result)
        } catch (error: SerializationException) {
            throw CoreError.Decode(error)
        }
    }

    companion object {
        private const val MAX_PAGE_SIZE = 50
        private const val MAX_SEEN_IDS = 100
    }
}

/** HTTP implementation of [EventsRepository] (`GET /api/me/features` and `GET /api/events`). */
class HttpEventsRepository(
    baseUrl: String,
    private val accessToken: suspend () -> String? = { null },
    private val client: OkHttpClient = OkHttpClient()
) : EventsRepository {
    private val base: HttpUrl = baseUrl.toHttpUrl()
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    @Serializable
    private data class FeaturesDto(val features: JsonObject = JsonObject(emptyMap()))

    @Serializable
    private data class EventsPageDto(@Serializable(ServerRowsSerializer::class) val items: List<CalendarEvent> = emptyList())

    @Serializable
    private data class EventsEnvelopeDto(val result: EventsPageDto = EventsPageDto())

    override suspend fun viewerFeatures(): UserFeatures {
        val url = base.newBuilder().addPathSegments("api/me/features").build()
        val dto = executeJson<FeaturesDto>(client, json, "GET", url, token = accessToken())
        val flags = dto.features.mapValues { (_, v) -> (v as? JsonPrimitive)?.booleanOrNull }
        return UserFeatures(enabled = flags.filterValues { it == true }.keys, disabled = flags.filterValues { it == false }.keys)
    }

    override suspend fun upcomingEvents(filter: EventsFilter, limit: Int): List<CalendarEvent> {
        val clamped = limit.coerceIn(1, MAX_EVENTS_LIMIT)
        val url = base.newBuilder()
            .addPathSegments("api/events")
            .addQueryParameter("limit", clamped.toString())
            .apply {
                filter.kind?.let { addQueryParameter("kind", it) }
                filter.eventType?.let { addQueryParameter("eventType", it) }
            }
            .build()
        // Only site-relative paths: an event never sends the app to another host.
        return executeJson<EventsEnvelopeDto>(client, json, "GET", url, token = accessToken()).result.items
            .filter { it.watchPath.startsWith("/") && !it.watchPath.startsWith("//") && '\\' !in it.watchPath }
    }

    companion object {
        private const val MAX_EVENTS_LIMIT = 50
    }
}

/** HTTP implementation of [AppPushRegistrar] (`PUT / DELETE /api/devices/:installId`). */
class HttpAppPushRegistrar(
    baseUrl: String,
    private val accessToken: suspend () -> String?,
    private val client: OkHttpClient = OkHttpClient()
) : AppPushRegistrar {
    private val base: HttpUrl = baseUrl.toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class RegisterDto(
        val app: String,
        val provider: String,
        val platform: String,
        val token: String,
        val locale: String,
        val appVersion: String
    )

    override suspend fun register(app: String, installId: String, token: String, locale: String, appVersion: String) {
        if (!SAFE_ID.matches(installId)) throw CoreError.NotFound("device")
        val bearer = accessToken() ?: return
        val url = base.newBuilder().addPathSegments("api/devices").addPathSegment(installId).build()
        val body = json.encodeToString(
            RegisterDto.serializer(),
            RegisterDto(
                app = app,
                provider = "fcm",
                platform = "android",
                token = token,
                locale = locale,
                appVersion = appVersion.take(MAX_VERSION_LEN)
            )
        )
        executeJson<JsonObject>(client, json, "PUT", url, body = body, token = bearer)
    }

    override suspend fun unregister(installId: String) {
        if (!SAFE_ID.matches(installId)) return
        val bearer = accessToken() ?: return
        val url = base.newBuilder().addPathSegments("api/devices").addPathSegment(installId).build()
        executeJson<JsonObject>(client, json, "DELETE", url, token = bearer)
    }

    companion object {
        private val SAFE_ID = Regex("^[A-Za-z0-9_-]{8,64}$")
        private const val MAX_VERSION_LEN = 32
    }
}

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

private suspend inline fun <reified T> executeJson(
    client: OkHttpClient,
    json: Json,
    method: String,
    url: HttpUrl,
    body: String? = null,
    token: String? = null
): T = withContext(Dispatchers.IO) {
    val reqBody = when {
        body != null -> body.toRequestBody(JSON_MEDIA_TYPE)
        method == "POST" || method == "PUT" -> "{}".toRequestBody(JSON_MEDIA_TYPE)
        else -> null
    }
    val request = Request.Builder()
        .url(url)
        .method(method, reqBody)
        .header("Accept", "application/json")
        .apply {
            if (!token.isNullOrBlank()) header("Authorization", "Bearer $token")
        }
        .build()
    val raw = try {
        client.newCall(request).execute().use { response ->
            when {
                response.code == 401 -> throw CoreError.NotSignedIn()
                response.code == 404 -> throw CoreError.NotFound(url.encodedPath)
                !response.isSuccessful -> throw CoreError.Http(response.code)
                else -> response.body.string()
            }
        }
    } catch (e: IOException) {
        throw CoreError.Network(e)
    }
    try {
        json.decodeFromString<T>(raw.ifBlank { "{}" })
    } catch (e: SerializationException) {
        throw CoreError.Decode(e)
    }
}
