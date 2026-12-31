package net.alummahnow.core.bridge

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.admin.AdminAlert
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminFigurePart
import net.alummahnow.core.bridge.admin.AdminHttp
import net.alummahnow.core.bridge.admin.HttpAdminAlerts
import net.alummahnow.core.bridge.admin.HttpAdminChecks
import net.alummahnow.core.bridge.admin.HttpAdminDecisions
import net.alummahnow.core.bridge.admin.HttpAdminFigures
import net.alummahnow.core.bridge.admin.HttpAdminPeople
import net.alummahnow.core.bridge.admin.HttpAdminWork
import net.alummahnow.core.bridge.admin.HttpReviewService
import net.alummahnow.core.bridge.admin.ReviewTab
import net.alummahnow.core.bridge.catalog.AudioStream
import net.alummahnow.core.bridge.catalog.DiscoveryQuery
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.downloads.HttpDownloadsApi
import net.alummahnow.core.bridge.live.HttpLiveRepository
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.notifications.HttpEventsRepository
import net.alummahnow.core.bridge.notifications.HttpNotificationsRepository
import net.alummahnow.core.bridge.studio.AccountStanding
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.AnalyticsWindow
import net.alummahnow.core.bridge.studio.CollaborationsView
import net.alummahnow.core.bridge.studio.ContentQuery
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.core.CoreChannelTeamRepository
import net.alummahnow.core.bridge.studio.core.CoreCollaborationsRepository
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import net.alummahnow.core.bridge.studio.core.CoreWidgetSource
import net.alummahnow.core.bridge.studio.widgets.WidgetStream
import net.alummahnow.core.bridge.studio.widgets.WidgetVideo
import net.alummahnow.core.bridge.theme.HttpSiteThemeService
import net.alummahnow.core.bridge.viewer.CommentSort
import net.alummahnow.core.bridge.viewer.CoreViewerRepository
import net.alummahnow.core.bridge.viewer.SubscriptionQuery
import net.alummahnow.core.bridge.viewer.ViewerRejected
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * Every read of the viewer, Studio and Admin apps, asked of the QA sites through the apps' own repositories, as the
 * seeded accounts. It fails when an answer or one row of it cannot be read, when an id, title or name comes out blank
 * (a field the server names differently; a report alone may have no title), and when a list the seed fills is empty. Reads only.
 *
 * It runs in the release gate (`qa-e2e.yml`, through `scripts/qa_read_check.py`, which signs in), never on a pull
 * request; there `scripts/qa_reads.py` checks that each read of the repositories is named here.
 *
 * The repository is public: the report names calls, types and fields, never a value from an answer.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
@Suppress("LargeClass", "TooManyFunctions")
class QaReadCheckTest {
    private val videosApi = System.getenv("AUN_QA_API").orEmpty()
    private val adminApi = System.getenv("AUN_QA_ADMIN_API").orEmpty()
    private val creator = System.getenv("AUN_QA_CREATOR_TOKEN").orEmpty()
    private val viewer = System.getenv("AUN_QA_VIEWER_TOKEN").orEmpty()
    private val admin = System.getenv("AUN_QA_ADMIN_TOKEN").orEmpty()
    private val http = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()

    private val done = mutableSetOf<String>()
    private val notes = mutableListOf<String>()
    private val mistakes = linkedSetOf<String>()

    @Test fun `every answer of QA can be read`() = runBlocking {
        assumeTrue("Only where CI signed in to QA", creator.isNotEmpty())
        assertTrue("Only QA is asked", listOf(videosApi, adminApi).all { ".qa." in it.toHttpUrl().host })
        val studio = CoreStudioRepository(client = { error("Core is not here") }, zone = { ZoneOffset.UTC }, executePath = asking(creator))
        val channels = list("CoreStudioRepository.channels", seeded = true) { studio.channels() }.orEmpty()
        val lesson = channels.firstNotNullOfOrNull { lessonOf(studio, it.id) }
        if (lesson == null) mistakes += "no channel of the seeded creator has the video $LESSON"
        val channel = lesson?.first ?: channels.firstOrNull()?.id
        val video = lesson?.second
        if (channel != null) {
            studioReads(studio, channel, video)
            studioTeamAndWidgetReads(studio, channel)
            catalogReads(channel, video)
            viewerReads(channel, video)
        }
        liveReads(studio, channel)
        adminReads()

        val report = listOf("QA read check: ${done.size} reads answered, ${mistakes.size} mistakes") +
            mistakes.map { "MISTAKE $it" } + notes.map { "note: $it" }
        System.getenv("AUN_QA_REPORT")?.let { File(it).writeText(report.joinToString("\n", postfix = "\n")) }
        assertTrue("${mistakes.size} mistakes, named in the report", mistakes.isEmpty())
        assertTrue("Only ${done.size} reads answered", done.size > MIN_READS)
    }

    // ---- Studio ----

    /** One of the seed's channels has the video with chapters and subtitles: that channel and the video. */
    private suspend fun lessonOf(studio: CoreStudioRepository, channel: String): Pair<String, String>? {
        val found = list("CoreStudioRepository.content") { studio.content(ContentQuery(channel, text = LESSON)).items }
        return found?.firstOrNull { LESSON in it.title }?.let { channel to it.id }
    }

    private suspend fun studioReads(studio: CoreStudioRepository, channel: String, video: String?) {
        read("CoreStudioRepository.creatorAccess") { studio.creatorAccess() }
        val standing = read("CoreStudioRepository.accountStanding") { studio.accountStanding() }
        if (standing != null && standing != AccountStanding.GOOD) mistakes += "CoreStudioRepository.accountStanding: not good on QA"
        val features = read("CoreStudioRepository.features") { studio.features(channel) }
        collaborationReads(CoreCollaborationsRepository(studio), channel, video, isOn = features?.collaborations == true)
        for (status in ContentStatus.entries) {
            val name = "CoreStudioRepository.content"
            list(name, seeded = status == ContentStatus.ALL) { studio.content(ContentQuery(channel, status)).items }
        }
        val counts = read("CoreStudioRepository.counts") { studio.counts(channel) }
        if (counts == null) mistakes += "CoreStudioRepository.counts: no counts"
        read("CoreStudioRepository.commentsSummary") { studio.commentsSummary(channel) }
        list("CoreStudioRepository.playlists", seeded = true) { studio.playlists(channel) }
        val analytics = read("CoreStudioRepository.analytics") { studio.analytics(channel, AnalyticsRange.LAST_28) }
        if (analytics?.totalVideos == 0L) mistakes += "CoreStudioRepository.analytics: no videos, though the seed has some"
        val trash = read("CoreStudioRepository.softDeleteSupported") { studio.softDeleteSupported(channel) }
        if (trash == false) mistakes += "CoreStudioRepository.softDeleteSupported: the trash is not there"
        if (video != null) {
            read("CoreStudioRepository.video") { studio.video(video) }
            read("CoreStudioRepository.videoSchedule") { studio.videoSchedule(video, channel) }
        }
    }

    /** The app asks these only where collaborations are on; channel search is always there. */
    private suspend fun collaborationReads(repository: CoreCollaborationsRepository, channel: String, video: String?, isOn: Boolean) {
        list("CoreCollaborationsRepository.search", seeded = true) { repository.search(PROBE) }
        if (!isOn) {
            listOf("collaborators", "list", "settings", "analytics", "collaboration", "preview", "captions").forEach {
                leaveOut("CoreCollaborationsRepository.$it")
            }
            return
        }
        if (video != null) read("CoreCollaborationsRepository.collaborators") { repository.collaborators(video, channel) }
        read("CoreCollaborationsRepository.settings") { repository.settings(channel) }
        val joined = list("CoreCollaborationsRepository.list") { repository.list(channel, CollaborationsView.JOINED).items }
        val shared = joined?.firstOrNull { it.showsAnalytics }
        if (shared == null) {
            leaveOut("CoreCollaborationsRepository.analytics")
        } else {
            read("CoreCollaborationsRepository.analytics") { repository.analytics(shared.id, AnalyticsRange.LAST_28) }
        }
        val waiting = list("CoreCollaborationsRepository.list") { repository.list(channel, CollaborationsView.INVITATIONS).items }
        val invitation = waiting?.firstOrNull { it.item != null }
        if (invitation == null) {
            listOf("collaboration", "preview", "captions").forEach { leaveOut("CoreCollaborationsRepository.$it") }
            return
        }
        read("CoreCollaborationsRepository.collaboration") { repository.collaboration(invitation.id) }
        val track = read("CoreCollaborationsRepository.preview") { repository.preview(invitation.id) }?.captions?.firstOrNull()
        if (track == null) {
            leaveOut("CoreCollaborationsRepository.captions")
        } else {
            read("CoreCollaborationsRepository.captions") { repository.captions(invitation.id, track.language) }
        }
    }

    private suspend fun studioTeamAndWidgetReads(studio: CoreStudioRepository, channel: String) {
        val team = CoreChannelTeamRepository(studio)
        list("CoreChannelTeamRepository.team", seeded = true) { team.team(channel).members }
        list("CoreChannelTeamRepository.people") { team.people(PROBE) }
        read("CoreChannelTeamRepository.activity") { team.activity(channel) }
        list("CoreChannelTeamRepository.invitations") { team.invitations() }
        val widgets = CoreWidgetSource(execute = asking(creator))
        val period = AnalyticsWindow.last(28, LocalDate.now(ZoneOffset.UTC), ZoneOffset.UTC)
        list("CoreWidgetSource.channels", seeded = true) { widgets.channels() }
        read("CoreWidgetSource.days") { widgets.days(channel, period, lifetime = true) }
        read("CoreWidgetSource.audience") { widgets.audience(channel, period) }
        list("CoreWidgetSource.top") { widgets.top(channel, period, limit = 5) }
        read("CoreWidgetSource.latest") { widgets.latest(channel, period) }
        read("CoreWidgetSource.live") { widgets.live(channel) }
    }

    // ---- Viewer ----

    private suspend fun catalogReads(channel: String, video: String?) {
        val catalog = TemporaryCatalogRepository(videosApi, http)
        list("TemporaryCatalogRepository.homeRails", seeded = true) { catalog.homeRails() }
        list("TemporaryCatalogRepository.rankedHomeRails") { catalog.rankedHomeRails("en") }
        list("TemporaryCatalogRepository.newestVideos", seeded = true) { catalog.newestVideos(null).videos }
        list("TemporaryCatalogRepository.publicShorts") { catalog.publicShorts(null).videos }
        list("TemporaryCatalogRepository.exploreTrending", seeded = true) { catalog.exploreTrending(null).videos }
        list("TemporaryCatalogRepository.discoveryExplore", seeded = true) { catalog.discoveryExplore(null).categories }
        list("TemporaryCatalogRepository.discoveryCategories", seeded = true) { catalog.discoveryCategories() }
        list("TemporaryCatalogRepository.discoverySuggestions", seeded = true) { catalog.discoverySuggestions(PROBE) }
        list("TemporaryCatalogRepository.discoveryChannelSuggestions") { catalog.discoveryChannelSuggestions(PROBE) }
        list("TemporaryCatalogRepository.search", seeded = true) { catalog.search(PROBE) }
        for (type in listOf("video", "channel", "playlist", "post")) {
            list("TemporaryCatalogRepository.discoverySearch", seeded = type == "video") {
                catalog.discoverySearch(DiscoveryQuery(PROBE, type = type)).results
            }
        }
        list("TemporaryCatalogRepository.publicChannel", seeded = true) { catalog.publicChannel(channel).tabs }
        var playlist: String? = null
        for (tab in listOf("videos", "shorts", "live", "playlists", "community")) {
            val items = list("TemporaryCatalogRepository.publicChannelContent", seeded = tab == "videos" || tab == "playlists") {
                catalog.publicChannelContent(channel, tab, null).items
            }
            if (tab == "playlists") playlist = items?.firstOrNull()?.id
        }
        playlist?.let { id ->
            list("TemporaryCatalogRepository.publicPlaylist", seeded = true) { catalog.publicPlaylist(id).videos }
            list("CoreViewerRepository.personalPlaylistVideos", seeded = true) { repository(viewer).personalPlaylistVideos(id).videos }
        }
        val features = read("TemporaryCatalogRepository.viewerFeatures") { catalog.viewerFeatures(viewer) }
        if (features?.enabled.isNullOrEmpty()) mistakes += "TemporaryCatalogRepository.viewerFeatures: no feature is on"
        if (video == null) return
        val detail = read("TemporaryCatalogRepository.video") { catalog.video(video) } ?: return
        if (detail.chapters.isEmpty()) mistakes += "TemporaryCatalogRepository.video: no chapters, though the seed has some"
        if (detail.subtitles.isEmpty()) mistakes += "TemporaryCatalogRepository.video: no subtitles, though the seed has some"
        list("TemporaryCatalogRepository.related", seeded = true) { catalog.related(detail) }
        when (val audio = read("TemporaryCatalogRepository.audioStream") { catalog.audioStream(video, viewer) }) {
            is AudioStream.Refused -> notes += "TemporaryCatalogRepository.audioStream: refused with ${audio.status}"
            else -> Unit
        }
        val downloads = HttpDownloadsApi(videosApi, http)
        list("HttpDownloadsApi.sync", seeded = true) { downloads.sync(listOf(video), viewer) }
        read("HttpDownloadsApi.revocations") { downloads.revocations(0, viewer) }
    }

    private fun repository(token: String) = CoreViewerRepository(client = { error("Core is not here") }, executePath = asking(token))

    private suspend fun viewerReads(channel: String, video: String?) {
        val person = repository(viewer)
        val profile = read("CoreViewerRepository.profile") { person.profile() }
        // The seed subscribes with the viewer's channel, and this asks for the person: only that it can be read.
        read("CoreViewerRepository.subscription") { person.subscription(channel) }
        read("CoreViewerRepository.bell") { person.bell(channel) }
        list("CoreViewerRepository.subscriptionRow", seeded = true) { person.subscriptionRow(1).channels }
        list("CoreViewerRepository.subscribedChannels", seeded = true) {
            person.subscribedChannels(SubscriptionQuery(), "en", 1).channels
        }
        list("CoreViewerRepository.subscriptionFeed", seeded = true) { person.subscriptionFeed(null).videos }
        list("CoreViewerRepository.history") { person.history(null).items }
        read("CoreViewerRepository.historyPaused") { person.historyPaused() }
        read("CoreViewerRepository.autoplayNext") { person.autoplayNext() }
        list("CoreViewerRepository.liked", seeded = true) { person.liked(null).items }
        list("CoreViewerRepository.watchLater") { person.watchLater(null).items }
        list("CoreViewerRepository.creatorNavigation", seeded = true) { repository(creator).creatorNavigation().channelIds }
        // Personal playlists only: the seed's belong to channels.
        list("CoreViewerRepository.playlists") { person.playlists() }
        notificationReads()
        communityReads(person, channel)
        if (video == null) return
        read("CoreViewerRepository.reaction") { person.reaction(video, profile?.id.orEmpty()) }
        read("CoreViewerRepository.inWatchLater") { person.inWatchLater(video) }
        read("CoreViewerRepository.savedProgress") { person.savedProgress(video) }
        val comments = list("CoreViewerRepository.comments", seeded = true) { person.comments(video, CommentSort.TOP, null).comments }
        comments?.firstOrNull()?.let { comment ->
            list("CoreViewerRepository.replies") { person.replies(video, comment.id, null).comments }
        } ?: leaveOut("CoreViewerRepository.replies")
    }

    private suspend fun notificationReads() {
        val inbox = HttpNotificationsRepository(videosApi, { viewer }, http)
        read("NotificationsApi.badge") { inbox.badge() }
        read("NotificationsApi.settings") { inbox.settings() }
        list("NotificationsApi.list") { inbox.list().items }
        // The creator hears about comments and subscribers, the viewer about new videos: other kinds of rows.
        list("NotificationsApi.list") { HttpNotificationsRepository(videosApi, { creator }, http).list(limit = 50).items }
        val events = HttpEventsRepository(videosApi, { viewer }, http)
        // The apps show quiet hours and the calendar only where they are on: a switched off one answers 404.
        val on = read("HttpEventsRepository.viewerFeatures") { events.viewerFeatures() }?.enabled.orEmpty()
        if ("quietHours" in on) {
            read("NotificationsApi.quietHours") { inbox.quietHours() }
        } else {
            leaveOut("NotificationsApi.quietHours")
        }
        if ("eventCalendar" in on) {
            list("HttpEventsRepository.upcomingEvents") { events.upcomingEvents() }
        } else {
            leaveOut("HttpEventsRepository.upcomingEvents")
        }
        read("HttpSiteThemeService.siteTheme") { HttpSiteThemeService(adminApi, http).siteTheme() }
    }

    private suspend fun communityReads(person: CoreViewerRepository, channel: String) {
        val posts = list("CoreViewerRepository.posts", seeded = true) { person.posts(channel, 1).posts }.orEmpty()
        if (posts.any { it.poll != null && it.poll.options.isEmpty() }) mistakes += "CoreViewerRepository.posts: a poll without options"
        val post = posts.firstOrNull() ?: return
        read("CoreViewerRepository.post") { person.post(post.id) }
        val comments = list("CoreViewerRepository.postComments") {
            person.postComments(channel, post.id, CommentSort.TOP, null).comments
        }
        comments?.firstOrNull()?.let { comment ->
            list("CoreViewerRepository.postReplies") { person.postReplies(channel, post.id, comment.id, null).comments }
        } ?: leaveOut("CoreViewerRepository.postReplies")
    }

    // ---- Live ----

    private suspend fun liveReads(studio: CoreStudioRepository, channel: String?) {
        val live = HttpLiveRepository(videosApi, http)
        read("HttpLiveRepository.features") { live.features() }
        val streams = mutableListOf<LiveStream>()
        for (status in listOf(LiveStatus.SCHEDULED, LiveStatus.LIVE, LiveStatus.ENDED)) {
            streams += list("HttpLiveRepository.streams") { live.streams(status, null) }.orEmpty()
        }
        val stream = streams.firstOrNull()?.id
        if (stream != null) {
            read("HttpLiveRepository.stream") { live.stream(stream) }
            read("HttpLiveRepository.state") { live.state(stream) }
            read("HttpLiveRepository.chat") { live.chat(stream) }
            read("HttpLiveRepository.chatReplay") { live.chatReplay(stream, 0, 60_000) }
            read("CoreViewerRepository.chatPermissions") { repository(viewer).chatPermissions(stream) }
        } else {
            listOf("stream", "state", "chat", "chatReplay").forEach { leaveOut("HttpLiveRepository.$it") }
            leaveOut("CoreViewerRepository.chatPermissions")
        }
        if (channel == null) return
        for (status in listOf(LiveStatus.LIVE, LiveStatus.SCHEDULED, LiveStatus.ENDED)) {
            list("HttpLiveRepository.channelStreams") { live.channelStreams(channel, status).streams }
        }
        val own = list("CoreStudioRepository.liveStreams") { studio.liveStreams(channel) }?.firstOrNull()?.id
        if (own != null) {
            read("CoreStudioRepository.liveStream") { studio.liveStream(own, channel) }
            read("CoreStudioRepository.liveState") { studio.liveState(own, channel) }
            read("CoreStudioRepository.liveChat") { studio.liveChat(own, channel) }
        } else {
            listOf("liveStream", "liveState", "liveChat").forEach { leaveOut("CoreStudioRepository.$it") }
        }
    }

    // ---- Admin ----

    private suspend fun adminReads() {
        val review = HttpReviewService(adminApi, videosApi, { admin }, servesAllStaff = true)
        list("HttpReviewService.profile", seeded = true) { review.profile().roles }
        val waiting = ReviewTab.entries.flatMap { tab ->
            list("HttpReviewService.queue") { review.queue(tab, null, null).items }.orEmpty()
        }
        waiting.firstOrNull()?.let { item ->
            read("HttpReviewService.detail") { review.detail(item.id) }
        } ?: leaveOut("HttpReviewService.detail")
        val api = AdminHttp(adminApi, { admin })
        val decisions = HttpAdminDecisions(api, review)
        for (kind in AdminDecision.Kind.entries) {
            val item = list("HttpAdminDecisions.list") { decisions.list(kind, "en").items }?.firstOrNull()
            if (item == null) {
                notes += "HttpAdminDecisions.detail: no ${kind.name.lowercase()} on QA to ask about"
                continue
            }
            read("HttpAdminDecisions.detail") { decisions.detail(kind, item.ref, "en") }
            if (item.videoId != null) read("HttpAdminDecisions.video") { decisions.video(item) }
        }
        adminPeopleAndWorkReads(api)
    }

    private suspend fun adminPeopleAndWorkReads(api: AdminHttp) {
        val people = HttpAdminPeople(api)
        list("HttpAdminPeople.tiers", seeded = true) { people.tiers("en") }
        list("HttpAdminPeople.people", seeded = true) { people.people("", "en").items }?.firstOrNull()?.let { person ->
            read("HttpAdminPeople.person") { people.person(person.id, "en") }
        }
        list("HttpAdminPeople.channels", seeded = true) { people.channels("", "en").items }?.firstOrNull()?.let { channel ->
            read("HttpAdminPeople.channel") { people.channel(channel.id, "en") }
        }
        val figures = HttpAdminFigures(api)
        read("HttpAdminFigures.overview") { figures.overview("en") }
        for (figure in AdminFigure.entries) read("HttpAdminFigures.figures") { figures.figures(figure, 30, "en") }
        read("HttpAdminFigures.widgets") { figures.widgets(mapOf(7 to AdminFigurePart.entries.toSet()), "en") }
        val work = HttpAdminWork(api)
        list("HttpAdminWork.causes") { work.causes().causes }
        list("HttpAdminWork.jobs") { work.jobs().jobs }?.firstOrNull()?.let { job ->
            read("HttpAdminWork.job") { work.job(job.id) }
        } ?: leaveOut("HttpAdminWork.job")
        list("HttpAdminChecks.checks", seeded = true) { HttpAdminChecks(api).checks() }
        val alerts = HttpAdminAlerts(api)
        for (reviewsOnly in listOf(true, false)) {
            val emails = read("HttpAdminAlerts.alerts") { alerts.alerts(reviewsOnly) }?.emails
            if (!reviewsOnly && emails?.keys?.containsAll(AdminAlert.entries) == false) notes += "HttpAdminAlerts.alerts: not every alert"
        }
    }

    // ---- The check itself ----

    private fun leaveOut(name: String) {
        notes += "$name: nothing on QA to ask it about"
    }

    /** One read of a list. [seeded]: the QA seed always fills it. */
    private suspend fun <T : Collection<*>> list(name: String, seeded: Boolean = false, call: suspend () -> T): T? {
        val rows = read(name, call) ?: return null
        if (rows.isEmpty()) {
            if (seeded) mistakes += "$name: empty, though the seed fills it" else notes += "$name: empty on QA"
        }
        return rows
    }

    /** One read. Null when it failed, so what depends on it is left out. Whatever the app only logs is a mistake here. */
    @Suppress("TooGenericExceptionCaught") // every failure becomes a line of the report
    private suspend fun <T> read(name: String, call: suspend () -> T): T? {
        ShadowLog.clear()
        val answer = try {
            call().also {
                done += name
                val (allowed, wrong) = blanks(it).partition { blank -> blank == UNTITLED_REPORT }
                mistakes += wrong.map { blank -> "$name: $blank" }
                notes += allowed.map { blank -> "$name: $blank" }
            }
        } catch (e: Exception) {
            if (isOff(e)) notes += "$name: switched off on QA" else mistakes += "$name: ${words(e)}"
            null
        }
        mistakes += ShadowLog.getLogs()
            .filter { it.tag.startsWith("AUN/") && it.type >= android.util.Log.WARN && "feature_off" !in it.msg }
            .map { "$name: the app logged \"${logged(it.msg)}\"" }
        return answer
    }

    private fun isOff(e: Exception): Boolean = e is StudioError.FeatureOff ||
        (e is CoreError.Unavailable && e.reason == AdminHttp.FEATURE_OFF) ||
        (e is ViewerRejected && e.code == ViewerRejected.FEATURE_OFF)

    /** The app's own words and the row's type: what follows can quote the answer. */
    private fun logged(message: String): String {
        val line = message.lineSequence().first()
        val row = Regex("""\brow=(\S+)""").find(line)?.value
        return listOfNotNull(line.replace(Regex("""\s\w+=.*"""), ""), row).joinToString(" ")
    }

    /** The kind of failure and where, without the server's own words. */
    private fun words(e: Exception): String = when (e) {
        is CoreError.Http -> "HTTP ${e.code}"
        is CoreError.Network -> "network error"
        is CoreError.Decode -> "could not be read. " + places(e.cause?.message.orEmpty())
        is ViewerRejected -> "refused with ${e.status}"
        else -> e.javaClass.simpleName + ". " + places(e.message.orEmpty())
    }

    /** What a serialization error says of names and paths; the rest of it quotes the answer. */
    private fun places(message: String): String = listOfNotNull(
        Regex("""Fields? .{1,300}? (?:is|are) required for type with serial name '[\w.]+'""").find(message)?.value,
        Regex("""at path:? \$[\w.\[\]]*""").find(message)?.value
    ).joinToString(" ")

    /** Ids, titles and names that came out blank anywhere in what the app made of an answer. */
    private fun blanks(value: Any?, depth: Int = 0): Set<String> = when {
        value == null || value is Enum<*> || depth > MAX_DEPTH -> emptySet()
        value is Collection<*> -> value.flatMapTo(linkedSetOf()) { blanks(it, depth + 1) }
        !value.javaClass.name.startsWith("net.alummahnow.") -> emptySet()
        // The widgets never show the title of a private stream or video, so the app leaves it out itself
        value is WidgetStream && value.isPrivate -> emptySet()
        value is WidgetVideo && !value.isPublic -> emptySet()
        else -> value.javaClass.declaredFields.filterNot { java.lang.reflect.Modifier.isStatic(it.modifiers) || it.isSynthetic }
            .flatMapTo(linkedSetOf()) { field ->
                field.isAccessible = true
                val inside = field.get(value)
                if (value is AdminDecision && value.kind == AdminDecision.Kind.REPORTS && field.name in REPORT_NAMES) {
                    reportBlanks(value, field.name)
                } else if (inside is String && inside.isBlank() && field.name in NAMES) {
                    setOf("a blank ${field.name} in ${value.javaClass.simpleName}")
                } else {
                    blanks(inside, depth + 1)
                }
            }
    }

    /** What was reported may be deleted or taken down: the server sends no title then. Its type and id are always there. */
    private fun reportBlanks(report: AdminDecision, field: String): Set<String> {
        val parts = report.ref.split('-', limit = 2)
        return when {
            field == "title" -> if (report.title.isBlank()) setOf(UNTITLED_REPORT) else emptySet()
            parts.size == 2 && parts.none { it.isBlank() } -> emptySet()
            else -> setOf("a report without its type or id in AdminDecision")
        }
    }

    @Test fun `only a report may have no title`() {
        val report = AdminDecision(AdminDecision.Kind.REPORTS, ref = "video-1", title = "", what = "video")
        assertEquals(setOf(UNTITLED_REPORT), blanks(listOf(report)))
        assertEquals(emptySet<String>(), blanks(report.copy(title = "A title")))
        for (ref in listOf("video-", "-1", "", "video")) {
            assertEquals(ref, setOf("a report without its type or id in AdminDecision"), blanks(report.copy(ref = ref, title = "A title")))
        }
        for (kind in AdminDecision.Kind.entries - AdminDecision.Kind.REPORTS) {
            assertEquals(kind.name, setOf("a blank title in AdminDecision"), blanks(report.copy(kind = kind)))
        }
    }

    /** What Core's `request_path` does with a call, over OkHttp: Core's library does not run on the JVM. */
    @Suppress("SwallowedException") // its message can name an address
    private fun asking(token: String): suspend (PathCall) -> String = { call ->
        check(call.method == "GET") { "The check only reads" }
        val url = videosApi.toHttpUrl().newBuilder().apply {
            call.pathTemplate.trim('/').split('/').forEach { step ->
                addPathSegment(if (step.startsWith("{")) call.pathParams.getValue(step.trim('{', '}')) else step)
            }
            call.query.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json").header("Authorization", "Bearer $token")
            .apply { call.headers.forEach { (name, value) -> header(name, value) } }.build()
        val (status, body) = try {
            http.newCall(request).execute().use { it.code to it.body.string() }
        } catch (e: IOException) {
            throw AunException.Network(e.javaClass.simpleName)
        }
        if (status !in 200..299) throw refusal(status, body)
        body
    }

    private fun refusal(status: Int, body: String): AunException {
        val answer = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        fun word(element: JsonElement?): String? = (element as? JsonPrimitive)?.takeIf { it.isString }?.content
        val code = word(answer?.get("code")) ?: word(answer?.get("error")) ?: word((answer?.get("error") as? JsonObject)?.get("code"))
        return when (status) {
            400 -> AunException.InvalidInput(code, "")
            403 -> AunException.Forbidden(code, "")
            404 -> AunException.NotFound(code, "")
            409 -> AunException.Conflict(code, "")
            else -> AunException.Http(status.toUShort(), code, "")
        }
    }

    private companion object {
        /** In the titles of the seed's videos. */
        const val PROBE = "QA"

        /** The seed's video with chapters, subtitles and comments. */
        const val LESSON = "Introduction to Tafsir"
        const val MIN_READS = 60
        const val MAX_DEPTH = 6
        const val UNTITLED_REPORT = "a report without a title, as when its item is deleted or taken down"
        val REPORT_NAMES = setOf("title", "ref")
        val NAMES = setOf("id", "title", "name", "displayName", "channelName")
    }
}
