package net.alummahnow.studio

import java.io.File
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.notifications.NotificationsRepository
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository
import net.alummahnow.core.bridge.playlistsuggest.PlaylistSuggestRepository
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.AccountStanding
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.BulkItemResult
import net.alummahnow.core.bridge.studio.BulkResult
import net.alummahnow.core.bridge.studio.ChannelAnalytics
import net.alummahnow.core.bridge.studio.ChannelInvitation
import net.alummahnow.core.bridge.studio.ChannelRefusal
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.ChannelTeam
import net.alummahnow.core.bridge.studio.ChannelTeamRepository
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.ContentCounts
import net.alummahnow.core.bridge.studio.ContentPage
import net.alummahnow.core.bridge.studio.ContentQuery
import net.alummahnow.core.bridge.studio.CreatorAccess
import net.alummahnow.core.bridge.studio.LiveChatPage
import net.alummahnow.core.bridge.studio.LiveIngest
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.core.bridge.studio.LiveStreamKey
import net.alummahnow.core.bridge.studio.LiveStreamStatus
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioLiveRepository
import net.alummahnow.core.bridge.studio.StudioLiveState
import net.alummahnow.core.bridge.studio.StudioLiveStream
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.TeamMember
import net.alummahnow.core.bridge.studio.TeamRefusal
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadQueue
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.deletion.AccountDeletion
import net.alummahnow.core.bridge.studio.deletion.DeletionAnswer
import net.alummahnow.core.bridge.studio.deletion.DeletionApi
import net.alummahnow.core.bridge.studio.deletion.DeletionDevice
import net.alummahnow.core.bridge.studio.deletion.DeletionRecord
import net.alummahnow.core.bridge.studio.deletion.DeletionRecords
import net.alummahnow.core.bridge.studio.deletion.DeletionToken
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.feature.studio.live.LiveSession
import org.robolectric.RuntimeEnvironment

/** A `T` whose every call fails: the fakes below answer only what the app's shell needs. */
private inline fun <reified T : Any> unused(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, _ -> throw CoreError.Unavailable(m.name) } as T

fun studioAccount(id: String) = StudioAccount(id, "Account $id", "$id@example.org", null, null, false)

class FakeSession(vararg ids: String) : AccountSession {
    override val accounts = MutableStateFlow(ids.map(::studioAccount))
    override val active = MutableStateFlow<StudioAccount?>(accounts.value.first())
    var signOutError: Exception? = null

    override fun beginSignIn(mode: SignInMode) = "https://auth.example.org/authorize"
    var signsInAs: String? = null
    override suspend fun completeSignIn(redirectUrl: String): StudioAccount {
        val id = signsInAs ?: throw CoreError.Unavailable("sign-in")
        if (accounts.value.none { it.userId == id }) accounts.value += studioAccount(id)
        switchTo(id)
        authTime = 1_000_000L - 5
        return active.value!!
    }
    var switchError: Exception? = null
    override fun switchTo(userId: String) {
        switchError?.let { throw it }
        active.value = accounts.value.first { it.userId == userId }
    }
    override fun setActiveChannel(channelId: String?) = Unit
    override suspend fun signOut(userId: String): String {
        signOutError?.let { throw it }
        accounts.value = accounts.value.filterNot { it.userId == userId }
        if (active.value?.userId == userId) active.value = accounts.value.firstOrNull()
        delay(50) // the screen that asked is gone by the time the answer comes
        return "https://auth.example.org/logout"
    }
    var authTime = 1_000_000L - 10
    override suspend fun accessToken(): String? = active.value?.let { accessTokenOf(it.userId, authTime) }
    override val logoutUrl = "https://auth.example.org/logout"
    override fun beginStepUp(maxAgeSeconds: Int) = "https://auth.example.org/authorize?max_age=$maxAgeSeconds&state=st-1"
    override suspend fun removeLocally(userId: String) {
        accounts.value = accounts.value.filterNot { it.userId == userId }
        if (active.value?.userId == userId) active.value = accounts.value.firstOrNull()
    }
}

/** One account's server side. */
class FakeStudioRepository(var channel: StudioChannel) : StudioRepository by unused() {
    var termsAccepted: Boolean? = true
    var termsVersion: String? = "v1"
    var canUpload = true
    var hideDashboard = false
    var featuresResult = UserFeatures(setOf(UserFeatures.UPLOAD))
    var videos: List<StudioVideo> = emptyList()
    var playlistsResult: List<StudioPlaylist> = emptyList()
    var reads = 0
    var accepts = 0

    /** An account without a channel, until it creates one. */
    var withoutChannel = false
    var createError: Exception? = null
    val created = mutableListOf<String>()

    /** Channels joined besides the account's own. */
    val joined = mutableListOf<StudioChannel>()
    override suspend fun channels() = (if (withoutChannel) emptyList() else listOf(channel)) + joined
    override suspend fun accountStanding() = AccountStanding.GOOD
    override suspend fun createChannel(name: String): StudioChannel {
        created += name
        createError?.let { throw it }
        if (termsAccepted == false) throw StudioError.ChannelRefused(ChannelRefusal.TERMS_REQUIRED)
        withoutChannel = false
        return channel.copy(name = name)
    }
    override suspend fun features(channelId: String?) = featuresResult

    /** What Analytics answers, and the periods it was asked for. */
    var analytics: ChannelAnalytics? = null
    val ranges = mutableListOf<AnalyticsRange>()
    override suspend fun analytics(channelId: String, range: AnalyticsRange): ChannelAnalytics {
        ranges += range
        return analytics ?: throw CoreError.Unavailable("analytics")
    }
    override suspend fun playlists(channelId: String): List<StudioPlaylist> = playlistsResult
    var counts: ContentCounts? = null
    val queries = mutableListOf<ContentQuery>()
    val bulkEdits = mutableListOf<Pair<List<String>, BulkChanges>>()
    override suspend fun bulkUpdate(ids: List<String>, channelId: String, changes: BulkChanges): BulkResult {
        bulkEdits += ids to changes
        return BulkResult(ids.map { BulkItemResult(it, success = true) })
    }

    /** A channel without videos answers empty lists; else no [videos] is a server that does not answer. */
    var answersEmpty = false
    override suspend fun counts(channelId: String): ContentCounts? =
        if (hideDashboard) null else counts ?: throw CoreError.Unavailable("counts")
    override suspend fun content(query: ContentQuery): ContentPage {
        queries += query
        return when {
            hideDashboard -> throw StudioError.FeatureOff()
            videos.isNotEmpty() || answersEmpty -> ContentPage(videos, null)
            else -> throw CoreError.Unavailable("content")
        }
    }
    override suspend fun commentsSummary(channelId: String, cursor: String?) =
        if (hideDashboard) throw StudioError.FeatureOff() else throw CoreError.Unavailable("commentsSummary")
    var videoError: Exception? = null
    override suspend fun video(id: String): StudioVideo = videoError?.let { throw it }
        ?: videos.firstOrNull { it.id == id } ?: throw CoreError.NotFound(id)
    override suspend fun creatorAccess(): CreatorAccess {
        reads++
        return CreatorAccess(
            canUpload = canUpload && !hideDashboard,
            canCreateChannel = true,
            tierName = null,
            termsAccepted = termsAccepted,
            termsVersion = termsVersion
        )
    }

    /** Changes made on the edit page, as they came in. */
    val edits: MutableList<String> = java.util.concurrent.CopyOnWriteArrayList()
    override suspend fun publishNow(id: String, channelId: String) {
        edits += "publish $id"
        if (termsAccepted == false) throw StudioError.Forbidden("terms_required")
    }
    override suspend fun addToPlaylist(playlistId: String, channelId: String, videoId: String) {
        edits += "add $playlistId $videoId"
    }
    val acceptedVersions = mutableListOf<String>()
    override suspend fun acceptCreatorTerms(version: String) {
        accepts++
        acceptedVersions += version
        if (version != termsVersion) throw StudioError.TermsChanged()
        termsAccepted = true
    }
}

/** The channel's live streams; [log] has what was written. */
class FakeLiveStreams(var streams: List<StudioLiveStream> = emptyList()) : StudioLiveRepository by unused() {
    val log = java.util.concurrent.CopyOnWriteArrayList<String>()
    override suspend fun liveStreams(channelId: String) = streams
    override suspend fun liveStream(streamId: String, channelId: String) = streams.first { it.id == streamId }
    override suspend fun createLiveStream(channelId: String, draft: LiveStreamDraft): StudioLiveStream {
        log += "create ${draft.title}"
        return StudioLiveStream("new", draft.title, LiveStreamStatus.SCHEDULED).also { streams = listOf(it) + streams }
    }
    override suspend fun encoderIngest(streamId: String, channelId: String) =
        LiveIngest("rtmps", "rtmps://live.example.org/app", LiveStreamKey("fixture-key"))
    override suspend fun liveState(streamId: String, channelId: String) = StudioLiveState(liveStream(streamId, channelId).status)
    override suspend fun liveChat(streamId: String, channelId: String, afterId: String?) = LiveChatPage(emptyList())
    override suspend fun endLiveStream(streamId: String, channelId: String?) {
        log += "end $streamId"
    }
}

/** The team of [repository]'s channel and what the person was invited to. */
class FakeTeams(private val repository: FakeStudioRepository) : ChannelTeamRepository by unused() {
    var received = emptyList<ChannelInvitation>()
    var leaveError: Exception? = null
    val removed = mutableListOf<String>()
    override suspend fun team(channelId: String) = when (repository.channel.role) {
        ChannelRole.OWNER, ChannelRole.ADMIN ->
            ChannelTeam(listOf(TeamMember("u-owner", ChannelRole.OWNER, "Amina", isYou = repository.channel.role == ChannelRole.OWNER)))
        else -> throw StudioError.TeamRefused(TeamRefusal.FORBIDDEN)
    }
    override suspend fun invitations() = received
    override suspend fun accept(inviteId: String): ChannelRole {
        val invitation = received.first { it.id == inviteId }
        received = received - invitation
        repository.joined += invitation.channel.copy(role = invitation.role)
        return invitation.role
    }
    override suspend fun removeMember(channelId: String, userId: String) {
        leaveError?.let { throw it }
        removed += "$channelId $userId"
        repository.withoutChannel = true
    }
}

class FakeUploadQueue(private val session: FakeSession) : UploadQueue {
    val byUser = mutableMapOf<String, List<UploadItem>>()
    override val items = MutableStateFlow<List<UploadItem>>(emptyList())
    val retried = mutableListOf<String>()

    /** While set, a refresh waits: the list of the account before is still there. */
    var refreshWaits: java.util.concurrent.CountDownLatch? = null
    override fun refresh(): List<UploadItem> {
        refreshWaits?.await(5, java.util.concurrent.TimeUnit.SECONDS)
        return byUser[session.active.value?.userId].orEmpty().also { items.value = it }
    }
    override suspend fun enqueue(drafts: List<UploadDraft>) = Unit
    override fun pause(id: String) = Unit
    override fun resume(id: String) = Unit
    override fun retry(id: String) {
        retried += id
    }
    override suspend fun chooseFile(id: String, source: String, fileName: String, sizeBytes: Long) = true
    override suspend fun choosePublishTime(id: String, atIso: String, timezone: String) = Unit
    override suspend fun goOn() = Unit
    override suspend fun cancel(id: String) = Unit
    override fun remove(id: String) = Unit
    val held = mutableSetOf<String>()
    val purged = mutableListOf<String>()
    var purgeError: Exception? = null
    var holdError: Exception? = null
    override suspend fun holdUploads(userId: String) {
        holdError?.let { throw it }
        held += userId
    }
    override suspend fun releaseUploads(userId: String) {
        held -= userId
    }
    override suspend fun purgeAccount(userId: String) {
        purgeError?.let { throw it }
        purged += userId
    }
}

/** Auth's access token as it really is: `sub` is not the account's id. */
fun accessTokenOf(userId: String, authTime: Long): String {
    val enc = java.util.Base64.getUrlEncoder().withoutPadding()
    fun part(json: String) = enc.encodeToString(json.toByteArray())
    return part("""{"alg":"ES256"}""") + "." +
        part("""{"sub":"user:3f2a9c8b10294e1f","properties":{"id":"$userId"},"auth_time":$authTime}""") + ".sig"
}

class FakeDeletionApi : DeletionApi {
    val calls = mutableListOf<String>()
    var now = 1_000_000L
    val erases = ArrayDeque<DeletionAnswer>()
    var account = DeletionAnswer(200, """{"deleted":true}""")
    override suspend fun erase(token: String, resumeToken: String?): DeletionAnswer {
        calls += "erase ${DeletionToken.userIdOf(token)} ${resumeToken ?: "-"}"
        return erases.removeFirstOrNull() ?: DeletionAnswer(200, """{"success":true,"complete":true}""")
    }
    override suspend fun deleteAccount(token: String): DeletionAnswer {
        calls += "account ${DeletionToken.userIdOf(token)}"
        return account
    }

    /** `null`: no answer. */
    var status: DeletionAnswer? = DeletionAnswer(404, "")
    var receipt = DeletionAnswer(200, """{"receipt":"r-1","expiresAt":${Long.MAX_VALUE}}""")
    override suspend fun deletionReceipt(token: String) = receipt
    override suspend fun accountStatus(receipt: String): DeletionAnswer {
        calls += "status $receipt"
        return status ?: throw java.io.IOException("offline")
    }
    override suspend fun serverNowSeconds() = now
}

class MemoryRecords : DeletionRecords {
    override val records = MutableStateFlow<List<DeletionRecord>>(emptyList())
    override fun get(userId: String) = records.value.firstOrNull { it.userId == userId }
    override fun put(record: DeletionRecord) {
        records.value = records.value.filterNot { it.userId == record.userId } + record
    }
    override fun remove(userId: String) {
        records.value = records.value.filterNot { it.userId == userId }
    }
}

class FakeContainer(base: File, override val session: FakeSession, private val repositories: Map<String, FakeStudioRepository>) :
    StudioContainer {
    override val repository: StudioRepository = object : StudioRepository by unused() {
        private val active get() = repositories.getValue(session.active.value!!.userId)
        override suspend fun channels() = active.channels()
        override suspend fun features(channelId: String?) = active.features(channelId)
        override suspend fun playlists(channelId: String) = active.playlists(channelId)
        // The Terms are never read or recorded through this one: it acts as whoever is active by then.
    }
    override val uploads = FakeUploadQueue(session)
    override val exports = PendingExports(File(base, "editor-exports"), File(base, "pending.json"))
    val forgotten = mutableListOf<String>()
    override val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override val displayPrefs by lazy { DisplayPrefsStore(RuntimeEnvironment.getApplication()) }
    override val deletionRecords = MemoryRecords()
    val deletionApi = FakeDeletionApi()
    override val deletion = AccountDeletion(
        deletionRecords,
        deletionApi,
        object : DeletionDevice {
            override suspend fun token(userId: String) = if (session.active.value?.userId == userId) session.accessToken() else null
            override suspend fun holdUploads(userId: String) = uploads.holdUploads(userId)
            override suspend fun releaseUploads(userId: String) = uploads.releaseUploads(userId)
            override suspend fun purgeUploads(userId: String) {
                uploads.purgeAccount(userId)
                exports.remove(userId)
            }
            override suspend fun endSession(userId: String) = session.removeLocally(userId)
        }
    )
    override fun repositoryFor(userId: String) = repositories.getValue(userId)
    val inboxes = mutableMapOf<String, NotificationsRepository>()
    override fun notificationsFor(userId: String) = inboxes[userId]

    /** Suggested playlists for every account (AUN-PLAYLIST-SUGGEST). */
    var suggest: PlaylistSuggestRepository = DemoPlaylistSuggestRepository()
    override fun playlistSuggestFor(userId: String) = suggest

    /** Live streaming, off unless a test gives both. */
    override var live: LiveSession? = null
    var liveRepository: StudioLiveRepository? = null
    override fun liveRepositoryFor(userId: String) = liveRepository

    /** The channel's team and the person's invitations, absent unless a test gives them. */
    var teams: ChannelTeamRepository? = null
    override fun teamRepositoryFor(userId: String) = teams

    /** Channel collaborations, absent unless a test gives them. */
    var collaborations: CollaborationsRepository? = null
    override fun collaborationsFor(userId: String) = collaborations
    override fun forget(userId: String) {
        forgotten += userId
    }
}
