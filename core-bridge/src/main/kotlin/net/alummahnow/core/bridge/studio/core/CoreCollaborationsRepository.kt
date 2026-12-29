package net.alummahnow.core.bridge.studio.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.SafeInput
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.Collaboration
import net.alummahnow.core.bridge.studio.CollaborationAudience
import net.alummahnow.core.bridge.studio.CollaborationChannel
import net.alummahnow.core.bridge.studio.CollaborationItem
import net.alummahnow.core.bridge.studio.CollaborationPreview
import net.alummahnow.core.bridge.studio.CollaborationSettings
import net.alummahnow.core.bridge.studio.CollaborationSettingsEdit
import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.CollaborationsPage
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.CollaborationsView
import net.alummahnow.core.bridge.studio.CollaboratorChoice
import net.alummahnow.core.bridge.studio.Collaborators
import net.alummahnow.core.bridge.studio.InvitedChannel
import net.alummahnow.core.bridge.studio.PreviewCaption
import net.alummahnow.core.bridge.studio.RetentionPoint
import net.alummahnow.core.bridge.studio.SavedCollaborators
import net.alummahnow.core.bridge.studio.SharedAnalytics

/** [CollaborationsRepository] over api-videos, acting as the account [api] is bound to. */
class CoreCollaborationsRepository(private val api: CoreStudioRepository) : CollaborationsRepository {
    private suspend fun call(
        method: String,
        path: String,
        ids: Map<String, String>,
        query: Map<String, String> = emptyMap(),
        body: JsonObject? = null,
        channelId: String? = null
    ): String {
        val params = ids.mapValues { (name, id) -> SafeInput.requirePathSegment(id, name) }
        return api.call(method, path, params, query, body, channelId, mapError = ::mapCollaborationError)
    }

    private fun data(answer: String): JsonObject =
        J.parse(answer).unwrap().obj() ?: throw CoreError.Decode(IllegalStateException("Not an object"))

    override suspend fun search(query: String): List<CollaborationChannel> {
        val body = api.call(
            "GET",
            "/api/search/suggestions",
            query = mapOf("q" to query.trim().trimStart('@').take(QUERY_MAX), "limit" to "10", "types" to "channel")
        )
        // A bare array, or one under `data`.
        return J.parse(body).unwrap().arr().orEmpty().mapNotNull { row ->
            val o = row.obj() ?: return@mapNotNull null
            val id = o.text("id") ?: return@mapNotNull null
            CollaborationChannel(id, o.text("text").orEmpty(), handle = o.text("handle"), avatarUrl = o.text("thumbnailUrl"))
        }
    }

    override suspend fun collaborators(videoId: String, channelId: String): Collaborators =
        collaboratorsOf(data(call("GET", COLLABORATORS, mapOf("id" to videoId), channelId = channelId)))

    override suspend fun save(
        videoId: String,
        channelId: String,
        revision: String,
        choices: List<CollaboratorChoice>
    ): SavedCollaborators {
        val body = buildJsonObject {
            put("revision", revision)
            put(
                "collaborators",
                JsonArray(
                    choices.map {
                        buildJsonObject {
                            put("channelId", it.channelId)
                            put("analytics", it.analytics)
                        }
                    }
                )
            )
        }
        val saved = data(call("PUT", COLLABORATORS, mapOf("id" to videoId), body = body, channelId = channelId))
        return SavedCollaborators(collaboratorsOf(saved), saved.a("refused").mapNotNull { it.obj()?.text("channelId") }.toSet())
    }

    override suspend fun list(channelId: String, view: CollaborationsView, cursor: String?): CollaborationsPage {
        val query = mapOf("view" to view.apiValue, "cursor" to cursor.orEmpty())
        val page = data(call("GET", "/api/channels/{id}/collaborations", mapOf("id" to channelId), query))
        return CollaborationsPage(
            items = page.a("items").mapNotNull { it.obj()?.let(::collaborationOf) },
            cursor = page.text("cursor"),
            waiting = page.l("waiting").toInt()
        )
    }

    override suspend fun collaboration(id: String) = one("GET", "/api/collaborations/{id}", id)

    override suspend fun accept(id: String) = one("POST", "/api/collaborations/{id}/accept", id)

    override suspend fun decline(id: String, refuseChannel: Boolean) =
        one("POST", "/api/collaborations/{id}/decline", id, buildJsonObject { put("refuseChannel", refuseChannel) })

    override suspend fun leave(id: String) = one("POST", "/api/collaborations/{id}/withdraw", id)

    private suspend fun one(method: String, path: String, id: String, body: JsonObject? = null): Collaboration =
        collaborationOf(data(call(method, path, mapOf("id" to id), body = body)))
            ?: throw CoreError.Decode(IllegalStateException("The collaboration has no id"))

    override suspend fun preview(id: String): CollaborationPreview {
        val o = data(call("GET", "/api/collaborations/{id}/preview", mapOf("id" to id)))
        return CollaborationPreview(
            // The sources are in the order to try; a recording has only playUrl.
            playUrl = o.text("playUrl") ?: o.a("sources").firstNotNullOfOrNull { it.obj()?.text("src") },
            thumbnailUrl = o.text("thumbnailUrl"),
            durationSeconds = o.d("duration"),
            captions = o.a("captions").mapNotNull { row ->
                val c = row.obj() ?: return@mapNotNull null
                PreviewCaption(
                    language = c.text("language") ?: return@mapNotNull null,
                    label = c.s("label").orEmpty(),
                    labelLocalized = c.strMap("labelLocalized"),
                    isDefault = c.b("isDefault") == true,
                    path = c.text("url") ?: return@mapNotNull null
                )
            }
        )
    }

    override suspend fun captions(id: String, language: String): String =
        call("GET", "/api/collaborations/{id}/preview/captions/{language}", mapOf("id" to id, "language" to language))

    override suspend fun analytics(id: String, range: AnalyticsRange): SharedAnalytics {
        val o = data(call("GET", "/api/collaborations/{id}/analytics", mapOf("id" to id), api.window(range).params()))
        val traffic = o.o("traffic") ?: throw CoreError.Decode(IllegalStateException("The analytics have no traffic"))
        return SharedAnalytics(
            title = o.s("title").orEmpty(),
            titleLocalized = o.strMap("titleLocalized"),
            durationSeconds = o.d("duration"),
            views = o.l("rangeViews"),
            likes = o.l("rangeLikes"),
            comments = o.l("rangeComments"),
            watchSeconds = o.l("watchTime"),
            averageViewSeconds = o.d("avgViewDuration") ?: 0.0,
            lifetimeViews = o.l("views"),
            daily = StudioMappers.daily(o),
            audience = StudioMappers.audience(traffic),
            surfaces = traffic.countMap("surfaces"),
            languages = traffic.countMap("languages"),
            retention = o.o("retention")?.a("points")?.mapNotNull { row ->
                val point = row.obj() ?: return@mapNotNull null
                RetentionPoint(point.l("bucket").toInt(), point.d("share") ?: return@mapNotNull null)
            }?.takeIf { it.isNotEmpty() },
            countedAt = o.text("totalsUpdatedAt")
        )
    }

    override suspend fun settings(channelId: String, refusedCursor: String?): CollaborationSettings =
        settingsOf(data(call("GET", SETTINGS, mapOf("id" to channelId), mapOf("refusedCursor" to refusedCursor.orEmpty()))))

    override suspend fun saveSettings(channelId: String, edit: CollaborationSettingsEdit): CollaborationSettings {
        val body = buildJsonObject {
            edit.showInTabs?.let { put("showInTabs", it) }
            edit.whoCanInvite?.let { put("whoCanInvite", it.apiValue) }
            if (edit.allowChannels.isNotEmpty()) put("allowChannels", JsonArray(edit.allowChannels.map(::JsonPrimitive)))
        }
        return settingsOf(data(call("PUT", SETTINGS, mapOf("id" to channelId), body = body)))
    }

    private fun collaboratorsOf(o: JsonObject): Collaborators = Collaborators(
        revision = o.s("revision") ?: throw CoreError.Decode(IllegalStateException("The list has no revision")),
        limit = o.l("limit").toInt().takeIf { it > 0 } ?: Collaborators.DEFAULT_LIMIT,
        channels = o.a("collaborators").mapNotNull { row ->
            val c = row.obj() ?: return@mapNotNull null
            InvitedChannel(
                id = c.text("id") ?: return@mapNotNull null,
                channel = channelOf(c.o("channel")) ?: return@mapNotNull null,
                state = CollaborationState.from(c.s("state")),
                analytics = c.b("analytics") == true,
                link = c.text("link")
            )
        }
    )

    private fun collaborationOf(o: JsonObject): Collaboration? {
        return Collaboration(
            id = o.text("id") ?: return null,
            state = CollaborationState.from(o.s("state")),
            channel = channelOf(o.o("channel")) ?: return null,
            ownerChannel = channelOf(o.o("ownerChannel")) ?: return null,
            item = o.o("item")?.let(::itemOf),
            canAnswer = o.b("canAnswer") == true,
            expiresAt = o.text("expiresAt"),
            analytics = o.b("analytics") == true
        )
    }

    private fun itemOf(o: JsonObject): CollaborationItem? = CollaborationItem(
        id = o.text("id") ?: return null,
        isRecording = o.s("kind") == "stream",
        title = o.s("title").orEmpty(),
        titleLocalized = o.strMap("titleLocalized"),
        thumbnailUrl = o.text("thumbnailUrl"),
        isShort = o.b("isShort") == true,
        scheduledFor = o.text("scheduledFor"),
        durationSeconds = o.d("duration"),
        publishedAt = o.text("publishedAt")
    )

    private fun settingsOf(o: JsonObject) = CollaborationSettings(
        showInTabs = o.b("showInTabs") ?: throw CoreError.Decode(IllegalStateException("The settings have no showInTabs")),
        whoCanInvite = CollaborationAudience.from(o.s("whoCanInvite"))
            ?: throw CoreError.Decode(IllegalStateException("Unknown whoCanInvite")),
        refusedChannels = o.a("refusedChannels").mapNotNull { channelOf(it.obj()) },
        refusedCursor = o.text("refusedCursor")
    )

    private fun channelOf(o: JsonObject?): CollaborationChannel? = CollaborationChannel(
        id = o?.text("id") ?: return null,
        name = o.s("name").orEmpty(),
        nameLocalized = o.strMap("nameLocalized"),
        handle = o.text("handle"),
        avatarUrl = o.text("avatarUrl")
    )

    private fun JsonObject.text(key: String): String? = s(key)?.takeIf { it.isNotBlank() }

    private companion object {
        const val COLLABORATORS = "/api/videos/{id}/collaborators"
        const val SETTINGS = "/api/channels/{id}/collaboration-settings"
        const val QUERY_MAX = 100
    }
}
