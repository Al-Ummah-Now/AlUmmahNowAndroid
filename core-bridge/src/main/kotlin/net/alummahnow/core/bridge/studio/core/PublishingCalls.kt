package net.alummahnow.core.bridge.studio.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.StudioPlaylist

/** One request about a video's publish time or its playlists. [isOnce]: a repeat of it is the same write. */
internal class PublishingCall(
    val method: String,
    val path: String,
    val params: Map<String, String> = emptyMap(),
    val body: JsonObject? = null,
    val isOnce: Boolean = false
)

/** What [CoreStudioRepository] asks about a video's publish time and playlists, and how the answers are read. */
internal object PublishingCalls {
    /** Reads (GET) or cancels (DELETE) the publish time. */
    fun time(method: String, videoId: String) = PublishingCall(method, SCHEDULE, mapOf("id" to videoId))

    fun setTime(videoId: String, atIso: String, timezone: String, notifyOnPublish: Boolean, isChange: Boolean): PublishingCall {
        val body = buildJsonObject {
            put("scheduledPublishDate", atIso)
            put("timezone", timezone)
            put("notifyOnPublish", notifyOnPublish)
        }
        return PublishingCall(if (isChange) "PATCH" else "POST", SCHEDULE, mapOf("id" to videoId), body, isOnce = !isChange)
    }

    fun add(playlistId: String, videoId: String): PublishingCall {
        val body = buildJsonObject { put("videoIds", JsonArray(listOf(JsonPrimitive(videoId)))) }
        return PublishingCall("POST", "/api/playlists/{id}/videos/bulk", mapOf("id" to playlistId), body)
    }

    /** The answer to [add]. */
    fun added(answer: String) {
        if (J.parse(answer).unwrap().obj().addFailed()) throw CoreError.Unavailable("add to playlist")
    }

    fun remove(playlistId: String, videoId: String) =
        PublishingCall("DELETE", "/api/playlists/{id}/videos/{videoId}", mapOf("id" to playlistId, "videoId" to videoId))

    fun create(title: String, videoId: String): PublishingCall {
        val body = buildJsonObject {
            put("title", title)
            put("isPublic", false)
            put("videos", JsonArray(listOf(JsonPrimitive(videoId))))
        }
        return PublishingCall("POST", "/api/playlists", body = body, isOnce = true)
    }

    /** The answer to [create]. A video still being processed is not in its list, though it is in the playlist. */
    fun created(answer: String, videoId: String): StudioPlaylist {
        val result = J.parse(answer).unwrap().obj()
        val playlist = result?.o("playlist")?.let(StudioMappers::playlist)
            ?: throw CoreError.Decode(IllegalStateException("The new playlist has no id"))
        return playlist.copy(videoIds = if (result.o("add").addFailed()) emptyList() else listOf(videoId))
    }

    /** The playlists chosen for a new upload. */
    fun addUpload(videoId: String, playlistIds: List<String>, orderKey: String): PublishingCall {
        val body = buildJsonObject {
            put("videoId", videoId)
            put("playlistIds", JsonArray(playlistIds.take(MAX_UPLOAD_PLAYLISTS).map(::JsonPrimitive)))
            put("orderKey", orderKey)
        }
        return PublishingCall("POST", "/api/playlists/upload-adds", body = body, isOnce = true)
    }

    private fun JsonObject?.addFailed(): Boolean = this?.s("status") == "failed"

    private const val SCHEDULE = "/api/videos/{id}/schedule"
    private const val MAX_UPLOAD_PLAYLISTS = 20
}
