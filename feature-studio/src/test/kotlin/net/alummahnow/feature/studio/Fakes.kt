package net.alummahnow.feature.studio

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.AccountStanding
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.AttentionReason
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.BulkItemResult
import net.alummahnow.core.bridge.studio.BulkResult
import net.alummahnow.core.bridge.studio.ChannelAnalytics
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.CommentModeration
import net.alummahnow.core.bridge.studio.CommentReportReason
import net.alummahnow.core.bridge.studio.CommentsSummary
import net.alummahnow.core.bridge.studio.ContentCounts
import net.alummahnow.core.bridge.studio.ContentPage
import net.alummahnow.core.bridge.studio.ContentQuery
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.CreatorAccess
import net.alummahnow.core.bridge.studio.HeldComment
import net.alummahnow.core.bridge.studio.ItemTagSuggestions
import net.alummahnow.core.bridge.studio.ReprocessOutcome
import net.alummahnow.core.bridge.studio.ReviewStep
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioSuggestion
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.TagContext
import net.alummahnow.core.bridge.studio.TagCounterpart
import net.alummahnow.core.bridge.studio.TagSuggestion
import net.alummahnow.core.bridge.studio.UpgradeMode
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.VideoEdit
import net.alummahnow.core.bridge.studio.VideoReview
import net.alummahnow.core.bridge.studio.VideoSchedule
import net.alummahnow.core.bridge.studio.VisibilityFilter
import net.alummahnow.fixtures.BrandChannel

val sampleAccount = StudioAccount("u1", "Amina Yusuf", "amina.yusuf@example.org", null, null, false)

val sampleChannels = listOf(
    StudioChannel("c1", "Seerah", mapOf("ar" to "السيرة"), handle = "seerah", isMain = true),
    StudioChannel("c2", "Nasheeds", mapOf("ar" to "أناشيد"), role = ChannelRole.EDITOR, capabilities = setOf("video.upload", "video.edit"))
)

/** Videos for the view-model tests (selection, search, bulk edit); the frames show [libraryVideos]. */
val sampleVideos = listOf(
    StudioVideo(
        "v1",
        "Introduction to Tafsir",
        thumbnailUrl = "${FIXTURE_THUMBS}tafsir.jpg",
        titleLocalized = mapOf("ar" to "مقدمة في التفسير"),
        views = 1870,
        durationSeconds = 1830.0,
        category = "quran_tafsir",
        status = ContentStatus.PUBLISHED,
        tags = listOf("tafsir"),
        createdAt = "2026-09-06T10:00:00Z"
    ),
    StudioVideo(
        "v2",
        "Seerah overview",
        thumbnailUrl = "${FIXTURE_THUMBS}seerah.jpg",
        titleLocalized = mapOf("ar" to "نظرة عامة على السيرة"),
        isPublic = false,
        views = 87,
        durationSeconds = 600.0,
        status = ContentStatus.PUBLISHED,
        createdAt = "2026-09-03T10:00:00Z"
    ),
    StudioVideo(
        "v3",
        "Ramadan reminders",
        thumbnailUrl = "${FIXTURE_THUMBS}ramadan.jpg",
        titleLocalized = mapOf("ar" to "تذكيرات رمضان"),
        views = 12000,
        durationSeconds = 45.0,
        category = "ramadan",
        status = ContentStatus.PUBLISHED,
        createdAt = "2026-09-02T10:00:00Z"
    )
)

class FakeSession(signedIn: Boolean = true) : AccountSession {
    override val accounts = MutableStateFlow(if (signedIn) listOf(sampleAccount) else emptyList())
    override val active = MutableStateFlow(if (signedIn) sampleAccount else null)
    var completeError: Exception? = null
    var lastMode: SignInMode? = null
    val signedOut = mutableListOf<String>()

    override fun beginSignIn(mode: SignInMode): String {
        lastMode = mode
        return "https://auth.example/authorize?mode=$mode"
    }

    override suspend fun completeSignIn(redirectUrl: String): StudioAccount {
        completeError?.let { throw it }
        accounts.value = listOf(sampleAccount)
        active.value = sampleAccount
        return sampleAccount
    }

    override fun switchTo(userId: String) {
        active.value = accounts.value.first { it.userId == userId }
    }

    override fun setActiveChannel(channelId: String?) {
        active.value = active.value?.copy(activeChannelId = channelId)
    }

    override suspend fun signOut(userId: String): String {
        signedOut += userId
        accounts.value = accounts.value.filterNot { it.userId == userId }
        active.value = accounts.value.firstOrNull()
        return "https://auth.example/logout"
    }

    override suspend fun accessToken(): String? = if (active.value != null) "token" else null
}

class FakeRepository : StudioRepository {
    var channels = sampleChannels
    var channelsError: Exception? = null
    val videos = sampleVideos.toMutableList()
    val deleted = mutableListOf<StudioVideo>()
    var softDelete = true
    var features = UserFeatures(setOf(UserFeatures.UPLOAD))
    var featuresError: Exception? = null
    var featuresCalls = 0
    var analyticsError: Exception? = null
    var deletedError: Exception? = null
    var restoreError: Exception? = null
    var bulkError: Exception? = null

    /** Holds a bulk edit on its way until it is completed. */
    var bulkGate: CompletableDeferred<Unit>? = null

    /** The server answers, and says these could not be changed. */
    var bulkRefused = emptySet<String>()
    val contentErrors = mutableMapOf<ContentStatus, Exception>()

    /** Answers (or holds) a list itself; null leaves it to the fake's own videos. */
    var contentAnswer: suspend (ContentQuery) -> ContentPage? = { null }

    /** Holds the counts until it is completed. */
    var countsGate: CompletableDeferred<Unit>? = null
    var comments = CommentsSummary(held = 2, inbox = 14)
    var commentsError: Exception? = null
    var countsError: Exception? = null
    var countsMissing = false

    /** A server with the All list, Needs attention and the duplicates count (docs/studio/VIDEO-FILTERS.md); else an older one. */
    var newServer = false
    var canUpload = true
    var termsAccepted: Boolean? = true
    var termsVersion: String? = "v1"
    val acceptedVersions = mutableListOf<String>()
    var creatorAccessError: Exception? = null
    var acceptTermsError: Exception? = null
    var acceptTermsCalls = 0
    val bulkCalls = mutableListOf<Triple<List<String>, String, BulkChanges>>()
    val queries = mutableListOf<ContentQuery>()

    override suspend fun channels(): List<StudioChannel> {
        channelsError?.let { throw it }
        return channels
    }

    override suspend fun creatorAccess(): CreatorAccess {
        creatorAccessError?.let { throw it }
        return CreatorAccess(
            canUpload = canUpload,
            canCreateChannel = canCreateChannel,
            tierName = "Creator",
            termsAccepted = termsAccepted,
            termsVersion = termsVersion,
            tierHasChannels = canCreateChannel || tierHasChannels,
            upgradeMode = upgradeMode,
            pendingDeletion = pendingDeletion
        )
    }

    var canCreateChannel = false
    var tierHasChannels = false
    var upgradeMode: UpgradeMode? = null
    var pendingDeletion = false
    var standing: suspend () -> AccountStanding = { AccountStanding.GOOD }
    val created = mutableListOf<String>()

    /** Answers a new channel, or throws. */
    var createAnswer: suspend (String) -> StudioChannel = { StudioChannel("new", it) }

    override suspend fun createChannel(name: String): StudioChannel {
        created += name
        return createAnswer(name)
    }

    override suspend fun accountStanding() = standing()

    override suspend fun acceptCreatorTerms(version: String) {
        acceptTermsCalls++
        acceptedVersions += version
        acceptTermsError?.let { throw it }
        if (version != termsVersion) throw StudioError.TermsChanged()
        termsAccepted = true
    }

    override suspend fun features(channelId: String?): UserFeatures {
        featuresCalls++
        featuresError?.let { throw it }
        return features
    }

    override suspend fun content(query: ContentQuery): ContentPage {
        queries += query
        contentAnswer(query)?.let { return it }
        if (query.status == ContentStatus.DELETED) deletedError?.let { throw it }
        // An older server refuses the views it doesn't have
        val refused = CoreError.Http(400).takeIf { !newServer && query.status in setOf(ContentStatus.ALL, ContentStatus.NEEDS_ATTENTION) }
        (contentErrors[query.status] ?: refused)?.let { throw it }
        val source = when (query.status) {
            ContentStatus.DELETED -> deleted
            ContentStatus.ALL -> videos
            ContentStatus.NEEDS_ATTENTION -> videos.filter { it.attention.isNotEmpty() }
            else -> videos.filter { it.status == query.status }
        }
        val f = query.filters
        val found = source.filter { query.text.isBlank() || it.title.contains(query.text, ignoreCase = true) }
            .filter { f.visibility == VisibilityFilter.ALL || it.isPublic == (f.visibility == VisibilityFilter.PUBLIC) }
            .filter { f.category.isEmpty() || it.category == f.category }
            .filter { f.language.isEmpty() || it.language == f.language }
            .filter { !f.hasDuplicates || AttentionReason.DUPLICATE in it.attention }
        return ContentPage(found, null, reviewQueueMinutes)
    }

    override suspend fun moderateComment(channelId: String, comment: HeldComment, action: CommentModeration) = Unit
    override suspend fun reportComment(commentId: String, reason: CommentReportReason, description: String?) = Unit
    override suspend fun hideCommentAuthor(channelId: String, authorId: String) = Unit

    override suspend fun commentsSummary(channelId: String, cursor: String?): CommentsSummary {
        commentsError?.let { throw it }
        return comments
    }

    override suspend fun counts(channelId: String): ContentCounts? {
        countsGate?.await()
        countsError?.let { throw it }
        if (countsMissing) return null
        return sampleCounts()
    }

    private fun sampleCounts() = ContentCounts(
        published = videos.size,
        scheduled = 1,
        drafts = 2,
        processing = 0,
        failed = 1,
        inReview = videos.count { it.status == ContentStatus.IN_REVIEW },
        notApproved = videos.count { it.status == ContentStatus.NOT_APPROVED },
        all = videos.size.takeIf { newServer },
        needsAttention = videos.count { it.attention.isNotEmpty() }.takeIf { newServer },
        duplicates = videos.count { AttentionReason.DUPLICATE in it.attention }.takeIf { newServer }
    )

    override suspend fun suggestions(channelId: String, text: String) =
        videos.filter { it.title.contains(text, ignoreCase = true) }.map { StudioSuggestion(it.title, it.id, null) }

    override suspend fun tagSuggestions(channelId: String, query: String) = emptyList<TagSuggestion>()
    override suspend fun itemTagSuggestions(channelId: String, about: TagContext, tags: List<String>) =
        ItemTagSuggestions(emptyList(), isPending = false)
    override suspend fun tagCounterparts(channelId: String, tags: List<String>) = emptyList<TagCounterpart>()

    override suspend fun video(id: String) = (videos + deleted).firstOrNull { it.id == id } ?: throw CoreError.NotFound(id)

    override suspend fun update(id: String, channelId: String, edit: VideoEdit): StudioVideo {
        val i = videos.indexOfFirst { it.id == id }
        val v = videos[i]
        val updated = v.copy(
            title = edit.title ?: v.title,
            description = edit.description ?: v.description,
            isPublic = edit.isPublic ?: v.isPublic,
            category = if (edit.category == VideoEdit.CLEAR) null else edit.category ?: v.category,
            language = edit.language ?: v.language,
            tags = edit.tags ?: v.tags
        )
        videos[i] = updated
        return updated
    }

    override suspend fun bulkUpdate(ids: List<String>, channelId: String, changes: BulkChanges): BulkResult {
        bulkError?.let { throw it }
        bulkCalls += Triple(ids, channelId, changes)
        bulkGate?.await()
        (ids - bulkRefused).forEach { id ->
            val i = videos.indexOfFirst { it.id == id }
            if (i >= 0) {
                val v = videos[i]
                videos[i] = v.copy(
                    isPublic = changes.isPublic ?: v.isPublic,
                    tags = (v.tags + changes.addTags).distinct() - changes.removeTags.toSet()
                )
            }
        }
        return BulkResult(ids.map { BulkItemResult(it, it !in bulkRefused && videos.any { v -> v.id == it }) })
    }

    override suspend fun softDeleteSupported(channelId: String) = softDelete

    override suspend fun delete(ids: List<String>, channelId: String): BulkResult {
        val gone = videos.filter { it.id in ids }
        videos.removeAll(gone)
        deleted += gone.map { it.copy(status = ContentStatus.DELETED, restorableUntil = "2026-12-10T00:00:00Z") }
        return BulkResult(ids.map { BulkItemResult(it, true) })
    }

    override suspend fun restore(ids: List<String>, channelId: String): BulkResult {
        restoreError?.let { throw it }
        val back = deleted.filter { it.id in ids }
        deleted.removeAll(back)
        videos += back.map { it.copy(status = ContentStatus.PUBLISHED, restorableUntil = null) }
        return BulkResult(ids.map { BulkItemResult(it, true) })
    }

    override suspend fun deletePermanently(id: String, channelId: String) {
        deleted.removeAll { it.id == id }
    }

    var reviewError: Exception? = null

    /** What else happens on the server when a review call comes in (another device was first). */
    var onReview: () -> Unit = {}
    var reviewQueueMinutes: Int? = null
    val appeals = mutableListOf<Pair<String, String>>()
    val resubmits = mutableListOf<String>()

    override suspend fun appealReview(id: String, message: String) {
        onReview()
        reviewError?.let { throw it }
        appeals += id to message
        inReview(id, VideoReview(ReviewStep.APPEALED, appealUsed = true))
    }

    override suspend fun resubmitReview(id: String) {
        onReview()
        reviewError?.let { throw it }
        resubmits += id
        inReview(id, VideoReview(ReviewStep.CHECKING))
    }

    var reprocessOutcome = ReprocessOutcome.QUEUED
    val retried = mutableListOf<String>()

    override suspend fun reprocess(id: String, channelId: String): ReprocessOutcome {
        retried += "process $id"
        if (reprocessOutcome == ReprocessOutcome.QUEUED) {
            videos.replaceAll { if (it.id == id) it.copy(status = ContentStatus.PROCESSING) else it }
        }
        return reprocessOutcome
    }

    override suspend fun publishNow(id: String, channelId: String) {
        retried += "publish $id"
        videos.replaceAll { if (it.id == id) it.copy(status = ContentStatus.PUBLISHED) else it }
    }

    private fun inReview(id: String, review: VideoReview) {
        videos.replaceAll { if (it.id == id) it.copy(status = ContentStatus.IN_REVIEW, review = review) else it }
    }

    var playlists = listOf(StudioPlaylist("p1", "Tafsir series", true), StudioPlaylist("p2", "Khutbahs", false))

    /** Thrown by the calls for one playlist and for the publish time. */
    var editError: Exception? = null
    val editCalls = mutableListOf<String>()
    var schedule: VideoSchedule? = null

    private fun editCall(what: String) {
        editCalls += what
        editError?.let { throw it }
    }

    override suspend fun playlists(channelId: String) = playlists

    override suspend fun addToPlaylist(playlistId: String, channelId: String, videoId: String) = editCall("add $playlistId $videoId")

    override suspend fun removeFromPlaylist(playlistId: String, channelId: String, videoId: String) =
        editCall("remove $playlistId $videoId")

    override suspend fun createPlaylist(channelId: String, title: String, videoId: String): StudioPlaylist {
        editCall("create $title")
        return StudioPlaylist("new", title, false, videoIds = listOf(videoId))
    }

    override suspend fun videoSchedule(videoId: String, channelId: String) = schedule

    override suspend fun schedule(
        videoId: String,
        channelId: String,
        publishAtIso: String,
        timezone: String,
        notifyOnPublish: Boolean,
        isChange: Boolean
    ) = editCall("${if (isChange) "move" else "schedule"} $publishAtIso $timezone notify=$notifyOnPublish")

    override suspend fun cancelSchedule(videoId: String, channelId: String) = editCall("cancel")

    override suspend fun addToPlaylists(videoId: String, channelId: String, playlistIds: List<String>, orderKey: String) = Unit

    override suspend fun analytics(channelId: String, range: AnalyticsRange): ChannelAnalytics {
        analyticsError?.let { throw it }
        return sampleAnalytics
    }
}

/**
 * Every Studio frame shows the brand channel ([BrandChannel], shared with Home, Watch and the Studio app): its videos
 * went up in September, its analytics cover 1–28 October, its scheduled video goes out in December, and the dashboard
 * tiles count the same lists the cards show.
 */
val libraryVideos = BrandChannel.studioPublished

/** The channel's October analytics; the fake repository answers them too. */
val sampleAnalytics = BrandChannel.analytics
