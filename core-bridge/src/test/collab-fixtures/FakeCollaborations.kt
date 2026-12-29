package net.alummahnow.fixtures

import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.Collaboration
import net.alummahnow.core.bridge.studio.CollaborationAudience
import net.alummahnow.core.bridge.studio.CollaborationChannel
import net.alummahnow.core.bridge.studio.CollaborationItem
import net.alummahnow.core.bridge.studio.CollaborationPreview
import net.alummahnow.core.bridge.studio.CollaborationRefusal
import net.alummahnow.core.bridge.studio.CollaborationSettings
import net.alummahnow.core.bridge.studio.CollaborationSettingsEdit
import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.CollaborationsPage
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.CollaborationsView
import net.alummahnow.core.bridge.studio.CollaboratorChoice
import net.alummahnow.core.bridge.studio.Collaborators
import net.alummahnow.core.bridge.studio.InvitedChannel
import net.alummahnow.core.bridge.studio.SavedCollaborators
import net.alummahnow.core.bridge.studio.SharedAnalytics
import net.alummahnow.core.bridge.studio.StudioError

/** Made-up channels and one video, for the tests of every module that shows collaborations. */
object CollabFixture {
    val owner = channel("evening", "Evening Lessons", "دروس المساء")
    val nur = channel("nur", "Nur Channel", "قناة نور")
    val seerah = channel("seerah", "Seerah Weekly", "السيرة كل أسبوع")
    val recitations = channel("recitations", "Calm Recitations", "تلاوات هادئة")
    val kitchen = channel("kitchen", "Community Kitchen", "مطبخ الجماعة")
    val young = channel("young", "Stories for Young Hearts", "قصص للقلوب الصغيرة")

    fun channel(id: String, en: String, ar: String) = CollaborationChannel(id, en, mapOf("en" to en, "ar" to ar), handle = id)

    fun invited(channel: CollaborationChannel, state: CollaborationState, analytics: Boolean = false) = InvitedChannel(
        "i-" + channel.id,
        channel,
        state,
        analytics,
        link = "https://videos.example.org/studio/collaborations/i-${channel.id}".takeIf { state == CollaborationState.WAITING }
    )

    fun item(id: String, en: String, ar: String, thumbnail: String? = null, seconds: Double = 1_830.0) =
        CollaborationItem(id, false, en, mapOf("en" to en, "ar" to ar), thumbnail, durationSeconds = seconds)

    fun collaboration(
        id: String,
        state: CollaborationState = CollaborationState.WAITING,
        from: CollaborationChannel = owner,
        item: CollaborationItem? = item("v-$id", "Introduction to Tafsir", "مقدمة في التفسير"),
        canAnswer: Boolean = true,
        expiresAt: String? = "2027-01-06T12:00:00Z",
        analytics: Boolean = false
    ) = Collaboration(id, state, nur, from, item, canAnswer, expiresAt.takeIf { state == CollaborationState.WAITING }, analytics)
}

/** The collaboration routes over lists, as the server keeps them. [refusal] answers every call while set; [log] has the calls. */
class FakeCollaborations(
    var saved: Collaborators = Collaborators("r1", Collaborators.DEFAULT_LIMIT, emptyList()),
    var collaborations: List<Collaboration> = emptyList(),
    var found: List<CollaborationChannel> = emptyList(),
    var channelSettings: CollaborationSettings = CollaborationSettings(true, CollaborationAudience.ANYONE)
) : CollaborationsRepository {
    val log = mutableListOf<String>()
    var refusal: Exception? = null

    /** Channels the server does not invite. */
    var cannotInvite: Set<String> = emptySet()
    var analyticsResult = SharedAnalytics("Fiqh of Prayer")
    var previewResult = CollaborationPreview("https://media.example.org/v.m3u8", durationSeconds = 61.0)

    private fun <T> call(what: String, answer: () -> T): T {
        log += what
        refusal?.let { throw it }
        return answer()
    }

    override suspend fun search(query: String) = call("search $query") { found }

    override suspend fun collaborators(videoId: String, channelId: String) = call("collaborators $videoId") { saved }

    override suspend fun save(
        videoId: String,
        channelId: String,
        revision: String,
        choices: List<CollaboratorChoice>
    ): SavedCollaborators = call("save $videoId " + choices.joinToString { it.channelId + if (it.analytics) "+" else "" }) {
        if (revision != saved.revision) throw StudioError.CollaborationRefused(CollaborationRefusal.CHANGED_ELSEWHERE)
        val known = saved.channels.associateBy { it.channel.id }
        val rows = choices.filter { it.channelId !in cannotInvite }.map { choice ->
            val row = known[choice.channelId]?.takeIf { it.state == CollaborationState.WAITING || it.state == CollaborationState.ACCEPTED }
                ?: CollabFixture.invited(channelOf(choice.channelId), CollaborationState.WAITING)
            row.copy(analytics = choice.analytics)
        }
        saved = Collaborators("r" + (revision.drop(1).toInt() + 1), saved.limit, rows)
        SavedCollaborators(saved, choices.map { it.channelId }.filter { it in cannotInvite }.toSet())
    }

    private fun channelOf(id: String) =
        (found + saved.channels.map { it.channel }).firstOrNull { it.id == id } ?: CollaborationChannel(id, id)

    override suspend fun list(channelId: String, view: CollaborationsView, cursor: String?): CollaborationsPage =
        call("list ${view.apiValue} ${cursor.orEmpty()}".trim()) {
            val waiting = collaborations.filter { it.state == CollaborationState.WAITING }
            val rows = if (view == CollaborationsView.INVITATIONS) {
                waiting
            } else {
                collaborations.filter { it.state == CollaborationState.ACCEPTED }
            }
            val from = cursor?.toInt() ?: 0
            CollaborationsPage(rows.drop(from).take(PAGE), (from + PAGE).toString().takeIf { rows.size > from + PAGE }, waiting.size)
        }

    override suspend fun collaboration(id: String) = call("collaboration $id") {
        collaborations.firstOrNull { it.id == id } ?: throw StudioError.CollaborationRefused(CollaborationRefusal.NOT_FOUND)
    }

    private fun answer(what: String, id: String, from: CollaborationState, to: CollaborationState) = call(what) {
        val row = collaborations.first { it.id == id }
        if (row.state != from) throw StudioError.CollaborationRefused(CollaborationRefusal.INVITATION_CLOSED)
        val next = row.copy(state = to, item = row.item.takeIf { to == CollaborationState.ACCEPTED }, expiresAt = null)
        collaborations = collaborations.map { if (it.id == id) next else it }
        next
    }

    override suspend fun accept(id: String) = answer("accept $id", id, CollaborationState.WAITING, CollaborationState.ACCEPTED)
    override suspend fun decline(id: String, refuseChannel: Boolean) =
        answer("decline $id" + if (refuseChannel) " refuse" else "", id, CollaborationState.WAITING, CollaborationState.DECLINED)
    override suspend fun leave(id: String) = answer("leave $id", id, CollaborationState.ACCEPTED, CollaborationState.WITHDRAWN)
    override suspend fun preview(id: String) = call("preview $id") { previewResult }
    override suspend fun captions(id: String, language: String) = call("captions $id $language") { "WEBVTT\n" }
    override suspend fun analytics(id: String, range: AnalyticsRange) = call("analytics $id ${range.days}") { analyticsResult }
    override suspend fun settings(channelId: String, refusedCursor: String?) = call("settings") { channelSettings }
    override suspend fun saveSettings(channelId: String, edit: CollaborationSettingsEdit) = call("save settings") {
        channelSettings = channelSettings.copy(
            showInTabs = edit.showInTabs ?: channelSettings.showInTabs,
            whoCanInvite = edit.whoCanInvite ?: channelSettings.whoCanInvite,
            refusedChannels = channelSettings.refusedChannels.filterNot { it.id in edit.allowChannels }
        )
        channelSettings
    }

    private companion object {
        const val PAGE = 20
    }
}
