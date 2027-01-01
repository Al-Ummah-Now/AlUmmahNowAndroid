package net.alummahnow.feature.upload

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.CollaboratorChoice
import net.alummahnow.core.bridge.studio.CommentModeration
import net.alummahnow.core.bridge.studio.CommentReportReason
import net.alummahnow.core.bridge.studio.ContentQuery
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.HeldComment
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.TagContext
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadQueue
import net.alummahnow.core.bridge.studio.VideoEdit
import net.alummahnow.core.bridge.studio.Visibility
import net.alummahnow.fixtures.CollabFixture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UploadTest {
    private val today = LocalDate.of(2026, 11, 10)
    private val now = Instant.parse("2026-11-10T12:00:00Z")
    private val zone = ZoneId.of("Asia/Riyadh")

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun reset() = Dispatchers.resetMain()

    @Test
    fun `title tokens follow the shared web rename engine`() {
        val ar = java.util.Locale.forLanguageTag("ar")
        assertEquals("Fajr reminder", TitlePattern.apply("{filename}", "Fajr reminder.mp4", 0, today, "Seerah"))
        assertEquals("Lesson 03.final", TitlePattern.apply("{filename}", "Lesson 03.final.mp4", 0, today, "C"))
        assertEquals("Tafsir 03 · 10 November 2026", TitlePattern.apply("Tafsir {n} · {date}", "a.mp4", 2, today, "C", pad = 2))
        assertEquals("Seerah part 12", TitlePattern.apply("{channel} part {n}", "x.mov", 1, today, "Seerah", start = 11))
        assertEquals("{oops} a", TitlePattern.apply("{oops} {filename}", "a.mp4", 0, today, "C"))
        assertEquals("  clip ", TitlePattern.apply("  {filename} ", "clip.mp4", 0, today, "C"))
        assertEquals("clip", TitlePattern.apply("", "clip.mp4", 0, today, "C"))
        assertEquals(" ", TitlePattern.apply("{title} ", "clip.mp4", 0, today, "C"))
        assertTrue(TitlePattern.apply("{date}", "a", 0, today, "C", ar).contains("نوفمبر"))
        // Arabic titles take the app's digits, as the pad hint shows («٠١، ٠٢ …»); English keeps 0–9.
        assertEquals("التفسير ٠٣", TitlePattern.apply("التفسير {n}", "a.mp4", 2, today, "C", ar, pad = 2))
        assertEquals("١٠ نوفمبر ٢٠٢٦", TitlePattern.apply("{date}", "a", 0, today, "C", ar))
        assertEquals("Tafsir 03", TitlePattern.apply("Tafsir {n}", "a.mp4", 2, today, "C", java.util.Locale.ENGLISH, pad = 2))
        assertEquals("-1", TitlePattern.number(0, start = -1))
    }

    @Test
    fun `a tag too long to add stops the upload, stays in the box, and the others are kept`() = runTest {
        val queue = FakeQueue()
        val vm = UploadViewModel(queue, FakeRepo(), "c1", "C", { today }, { now }, { zone })
        val long = "x".repeat(60)
        vm.addFiles(listOf(file("a.mp4")))
        vm.updateForm { it.copy(tags = TagInput(text = "fiqh, $long")) }
        vm.start()
        assertTrue(queue.drafts.isEmpty())
        assertEquals(net.alummahnow.feature.tags.R.string.tags_left, vm.state.value.error)
        assertEquals(TagInput(listOf("fiqh"), long), vm.state.value.form.tags)
        vm.updateForm { it.copy(tags = it.tags.typed("prayer")) }
        vm.start()
        assertEquals(listOf("fiqh", "prayer"), queue.drafts.single().single().tags)
    }

    @Test
    fun `finished uploads are followed until their videos are processed, failed or deleted`() = runTest {
        fun item(video: String, phase: UploadPhase = UploadPhase.DONE) = UploadItem("q-$video", "Video", phase, 1, 1, video, null)
        val queue = FakeQueue()
        val repo = FakeRepo().apply {
            statuses["ready"] = ContentStatus.PROCESSING
            statuses["bad"] = ContentStatus.FAILED
        }
        val vm = UploadViewModel(queue, repo, "c1", "C", { today }, { now }, { zone })
        queue.items.value = listOf(item("ready"), item("bad"), item("gone"), item("sending", UploadPhase.UPLOADING))
        val following = launch { vm.followProcessing() }
        advanceTimeBy(1_000)
        val first = mapOf("ready" to ContentStatus.PROCESSING, "bad" to ContentStatus.FAILED, "gone" to ContentStatus.DELETED)
        assertEquals(first, vm.state.value.videoStatus)
        repo.statuses["ready"] = ContentStatus.PUBLISHED
        advanceTimeBy(16_000)
        assertEquals(ContentStatus.PUBLISHED, vm.state.value.videoStatus["ready"])
        repo.asked.clear()
        advanceTimeBy(60_000)
        assertEquals(emptyList<String>(), repo.asked)
        // Uploaded again: what was said of the video before is over.
        queue.items.value = listOf(item("bad", UploadPhase.UPLOADING))
        assertNull(vm.state.value.videoStatus["bad"])
        following.cancel()
    }

    @Test
    fun `chosen channels go with every video of the batch, and the next batch starts without them`() = runTest {
        val queue = FakeQueue()
        val vm = UploadViewModel(queue, FakeRepo(), "c1", "C", { today }, { now }, { zone })
        vm.addFiles(listOf(file("a.mp4"), file("b.mp4")))
        vm.updateForm {
            it.copy(collaborators = it.collaborators.add(CollabFixture.nur).add(CollabFixture.seerah).analytics("seerah", true))
        }
        vm.start()
        val chosen = listOf(CollaboratorChoice("nur"), CollaboratorChoice("seerah", analytics = true))
        assertEquals(listOf(chosen, chosen), queue.drafts.single().map { it.collaborators })
        assertTrue(vm.state.value.form.collaborators.rows.isEmpty())
    }

    @Test
    fun `batch drafts carry the set-for-all values and per-file titles`() = runTest {
        val queue = FakeQueue()
        val vm = UploadViewModel(queue, FakeRepo(), "c1", "Seerah", { today }, { now }, { zone })
        val playlist = vm.state.value.playlists.single()
        assertEquals("p1", playlist.id)
        assertEquals("السلسلة", playlist.localizedTitle("ar"))
        assertEquals("Series", playlist.localizedTitle("en"))
        vm.addFiles(listOf(file("a.mp4"), file("b.mp4"), file("a.mp4")))
        assertEquals(2, vm.state.value.files.size)
        vm.updateForm {
            it.copy(
                titlePattern = "Tafsir {n}",
                description = "d",
                category = "fiqh",
                language = "ar",
                visibility = Visibility.PRIVATE,
                tags = TagInput(listOf("x"), " y ")
            )
        }
        vm.togglePlaylist("p1")
        vm.setTitle(1, "Custom title")
        assertEquals(listOf("Tafsir 1", "Custom title"), vm.titles())
        vm.start()
        val d = queue.drafts.single()
        assertEquals(listOf("Tafsir 1", "Custom title"), d.map { it.title })
        assertEquals(setOf("c1"), d.map { it.channelId }.toSet())
        assertEquals(Visibility.PRIVATE, d[0].visibility)
        assertEquals("fiqh", d[0].category)
        assertEquals("ar", d[0].language)
        assertEquals(listOf("x", "y"), d[0].tags)
        assertEquals(listOf("p1"), d[1].playlistIds)
        assertNull(d[0].scheduleAtIso)
        assertEquals(2, vm.state.value.queuedCount)
        assertEquals(0, vm.state.value.files.size)
        // What the next batch begins with was sent already
        assertEquals("fiqh", vm.state.value.form.category)
        assertFalse(vm.state.value.hasUnsent)
        vm.updateForm { it.copy(description = "For the next one") }
        assertTrue(vm.state.value.hasUnsent)
    }

    @Test
    fun `schedule must be 5 minutes to a year ahead and is sent in UTC with its zone`() = runTest {
        val queue = FakeQueue()
        val vm = UploadViewModel(queue, FakeRepo(), "c1", "C", { today }, { now }, { zone })
        vm.addFiles(listOf(file("a.mp4")))
        vm.updateForm { it.copy(scheduleAt = ZonedDateTime.ofInstant(now.plusSeconds(60), zone)) }
        vm.start()
        assertEquals(net.alummahnow.design.R.string.aun_publish_time_soon, vm.state.value.error)
        vm.updateForm { it.copy(scheduleAt = ZonedDateTime.ofInstant(now, zone).plusYears(2)) }
        vm.start()
        assertEquals(net.alummahnow.design.R.string.aun_publish_time_far, vm.state.value.error)
        val at = vm.defaultScheduleTime()
        assertEquals(9, at.hour)
        vm.updateForm { it.copy(scheduleAt = at) }
        vm.start()
        val d = queue.drafts.single().single()
        assertEquals(at.toInstant().toString(), d.scheduleAtIso)
        assertEquals("Asia/Riyadh", d.timezone)
    }

    @Test
    fun `long titles are kept whole, up to the 1,000-character cap`() = runTest {
        val queue = FakeQueue()
        val vm = UploadViewModel(queue, FakeRepo(), "c1", "C", { today }, { now }, { zone })
        vm.addFiles(listOf(file("a.mp4"), file("b.mp4")))
        val english = "x".repeat(101)
        val words = "خطبة الجمعة: الصبرُ عند الصدمة الأولى، "
        val arabic = words.repeat(VideoTitle.MAX / words.length)
        vm.setTitle(0, english)
        vm.setTitle(1, arabic)
        vm.start()
        assertNull(vm.state.value.error)
        assertEquals(listOf(english, arabic), queue.drafts.single().map { it.title })
    }

    @Test
    fun `a title over 1,000 characters is refused, not cut`() = runTest {
        val queue = FakeQueue()
        val vm = UploadViewModel(queue, FakeRepo(), "c1", "C", { today }, { now }, { zone })
        vm.addFiles(listOf(file("a.mp4")))
        vm.setTitle(0, "x".repeat(VideoTitle.MAX))
        vm.setTitle(0, "x".repeat(VideoTitle.MAX + 1))
        vm.start()
        assertEquals(UploadViewModel.TITLE_TOO_LONG, vm.state.value.error)
        assertTrue(queue.drafts.isEmpty())
        vm.setTitle(0, "x".repeat(VideoTitle.MAX))
        vm.start()
        assertNull(vm.state.value.error)
        assertEquals(VideoTitle.MAX, queue.drafts.single().single().title.length)
    }

    @Test
    fun `no files or more than 15 are refused`() {
        val vm = UploadViewModel(FakeQueue(), FakeRepo(), "c1", "C", { today }, { now }, { zone })
        vm.start()
        assertEquals(R.string.upload_error_no_files, vm.state.value.error)
        vm.addFiles((1..20).map { file("v$it.mp4") })
        assertEquals(UploadViewModel.MAX_FILES, vm.state.value.files.size)
        assertEquals(R.string.upload_error_too_many, vm.state.value.error)
    }

    @Test
    fun `consumeQueued clears queuedCount so revisiting does not show stale notice`() = runTest {
        val queue = FakeQueue()
        val vm = UploadViewModel(queue, FakeRepo(), "c1", "Seerah", { today }, { now }, { zone })
        vm.addFiles(listOf(file("a.mp4")))
        vm.start()
        assertEquals(1, vm.state.value.queuedCount)
        vm.consumeQueued()
        assertEquals(0, vm.state.value.queuedCount)
    }

    @Test
    fun `refreshPlaylists retries after failure or empty list and skips when already populated`() = runTest {
        var calls = 0
        var fail = true
        var list = emptyList<StudioPlaylist>()
        val repo = object : StudioRepository by FakeRepo() {
            override suspend fun playlists(channelId: String): List<StudioPlaylist> {
                calls++
                if (fail) throw java.io.IOException("offline")
                return list
            }
        }
        val vm = UploadViewModel(FakeQueue(), repo, "c1", "Seerah", { today }, { now }, { zone })
        assertEquals(1, calls)
        assertTrue(vm.state.value.playlists.isEmpty())

        // Retry after failure returns empty list; still eligible to retry on next revisit.
        fail = false
        vm.refreshPlaylists()
        assertEquals(2, calls)
        assertTrue(vm.state.value.playlists.isEmpty())

        // Retry when empty now succeeds with data.
        list = listOf(StudioPlaylist("p1", "Series", true))
        vm.refreshPlaylists()
        assertEquals(3, calls)
        assertEquals(listOf("p1"), vm.state.value.playlists.map { it.id })

        // Subsequent non-forced revisit does not re-fetch populated playlists; force=true does.
        vm.refreshPlaylists()
        assertEquals(3, calls)
        vm.refreshPlaylists(force = true)
        assertEquals(4, calls)
    }

    @Test
    fun `a batch with no room on the device says how much it needs and keeps the files`() = runTest {
        val queue = FakeQueue()
        val shortfall = SpaceShortfall(40_500_000_000, 3_100_000_000)
        queue.refusal = CoreError.NotEnoughSpace(shortfall, 2)
        val vm = UploadViewModel(queue, FakeRepo(), "c1", "Seerah", { today }, { now }, { zone })
        vm.addFiles(listOf(file("a.mp4"), file("b.mp4")))
        vm.start()
        val state = vm.state.value
        assertEquals(NoRoom(shortfall, 2), state.noRoom)
        assertNull(state.error)
        assertEquals(false, state.submitting)
        assertEquals(2, state.files.size)
        assertTrue(queue.drafts.isEmpty())

        // Picking again (a smaller video, or after freeing space) clears it.
        vm.removeFile(1)
        assertNull(vm.state.value.noRoom)
        queue.refusal = null
        vm.start()
        assertNull(vm.state.value.noRoom)
        assertEquals(1, queue.drafts.single().size)
    }

    @Test
    fun `another file chosen for an upload is said, and the right one goes on`() = runTest {
        val queue = FakeQueue()
        val vm = UploadViewModel(queue, FakeRepo(), "c1", "Channel", { today }, { now }, { zone })
        queue.sameFile = false
        vm.chooseFile("up-1", file("other.mp4"))
        assertEquals(setOf("up-1"), vm.state.value.otherFile)
        queue.sameFile = true
        vm.chooseFile("up-1", file("talk.mp4"))
        assertTrue(vm.state.value.otherFile.isEmpty())
        assertEquals(2, queue.chosen.size)
    }

    @Test
    fun `another publish time is sent in UTC with its zone, and one that is too soon is said`() = runTest {
        val queue = FakeQueue()
        val vm = UploadViewModel(queue, FakeRepo(), "c1", "Channel", { today }, { now }, { zone })
        vm.choosePublishTime("up-1", ZonedDateTime.ofInstant(now.plusSeconds(60), zone))
        assertEquals(mapOf("up-1" to net.alummahnow.design.R.string.aun_publish_time_soon), vm.state.value.timeProblem)
        assertTrue(queue.times.isEmpty())
        vm.choosePublishTime("up-1", ZonedDateTime.ofInstant(now.plusSeconds(3600), zone))
        assertTrue(vm.state.value.timeProblem.isEmpty())
        assertEquals(listOf("up-1 2026-11-10T13:00:00Z Asia/Riyadh"), queue.times)
    }

    private fun file(name: String) = PickedFile("content://media/$name", name, 1_000_000, "video/mp4")
}

private class FakeQueue : UploadQueue {
    override val items = MutableStateFlow<List<UploadItem>>(emptyList())
    val drafts = mutableListOf<List<UploadDraft>>()
    var refusal: Throwable? = null
    override fun refresh(): List<UploadItem> = items.value
    override suspend fun enqueue(drafts: List<UploadDraft>) {
        refusal?.let { throw it }
        this.drafts += drafts
    }
    override fun pause(id: String) = Unit
    override fun resume(id: String) = Unit
    override fun retry(id: String) = Unit
    val chosen = mutableListOf<String>()
    var sameFile = true
    override suspend fun chooseFile(id: String, source: String, fileName: String, sizeBytes: Long): Boolean {
        chosen += "$id $source $fileName $sizeBytes"
        return sameFile
    }
    val times = mutableListOf<String>()
    override suspend fun choosePublishTime(id: String, atIso: String, timezone: String) {
        times += "$id $atIso $timezone"
    }
    override suspend fun goOn() = Unit
    override suspend fun cancel(id: String) = Unit
    override fun remove(id: String) = Unit
    override suspend fun holdUploads(userId: String) = Unit
    override suspend fun releaseUploads(userId: String) = Unit
    override suspend fun purgeAccount(userId: String) = Unit
}

private class FakeRepo : StudioRepository {
    override suspend fun playlists(channelId: String) =
        listOf(StudioPlaylist("p1", "Series", true, titleLocalized = mapOf("ar" to "السلسلة")))
    override suspend fun channels() = error("unused")
    override suspend fun creatorAccess() = error("unused")
    override suspend fun createChannel(name: String) = error("unused")
    override suspend fun accountStanding() = error("unused")
    override suspend fun acceptCreatorTerms(version: String) = error("unused")
    override suspend fun features(channelId: String?) = error("unused")
    override suspend fun content(query: ContentQuery) = error("unused")
    override suspend fun counts(channelId: String) = error("unused")
    override suspend fun commentsSummary(channelId: String, cursor: String?) = error("unused")
    override suspend fun moderateComment(channelId: String, comment: HeldComment, action: CommentModeration) = error("unused")
    override suspend fun reportComment(commentId: String, reason: CommentReportReason, description: String?) = error("unused")
    override suspend fun hideCommentAuthor(channelId: String, authorId: String) = error("unused")
    override suspend fun suggestions(channelId: String, text: String) = error("unused")
    override suspend fun tagSuggestions(channelId: String, query: String) = error("unused")
    override suspend fun itemTagSuggestions(channelId: String, about: TagContext, tags: List<String>) = error("unused")
    override suspend fun tagCounterparts(channelId: String, tags: List<String>) = error("unused")
    val statuses = mutableMapOf<String, ContentStatus>()
    val asked = mutableListOf<String>()
    override suspend fun video(id: String): StudioVideo {
        asked += id
        return StudioVideo(id, "Video", status = statuses[id] ?: throw CoreError.NotFound(id))
    }
    override suspend fun update(id: String, channelId: String, edit: VideoEdit) = error("unused")
    override suspend fun bulkUpdate(ids: List<String>, channelId: String, changes: BulkChanges) = error("unused")
    override suspend fun softDeleteSupported(channelId: String) = error("unused")
    override suspend fun delete(ids: List<String>, channelId: String) = error("unused")
    override suspend fun restore(ids: List<String>, channelId: String) = error("unused")
    override suspend fun deletePermanently(id: String, channelId: String) = error("unused")
    override suspend fun appealReview(id: String, message: String) = error("unused")
    override suspend fun resubmitReview(id: String) = error("unused")
    override suspend fun reprocess(id: String, channelId: String) = error("unused")
    override suspend fun publishNow(id: String, channelId: String) = error("unused")
    override suspend fun addToPlaylist(playlistId: String, channelId: String, videoId: String) = error("unused")
    override suspend fun removeFromPlaylist(playlistId: String, channelId: String, videoId: String) = error("unused")
    override suspend fun createPlaylist(channelId: String, title: String, videoId: String) = error("unused")
    override suspend fun videoSchedule(videoId: String, channelId: String) = error("unused")
    override suspend fun schedule(
        videoId: String,
        channelId: String,
        publishAtIso: String,
        timezone: String,
        notifyOnPublish: Boolean,
        isChange: Boolean
    ) = error("unused")
    override suspend fun cancelSchedule(videoId: String, channelId: String) = error("unused")
    override suspend fun addToPlaylists(videoId: String, channelId: String, playlistIds: List<String>, orderKey: String) = error("unused")
    override suspend fun analytics(channelId: String, range: AnalyticsRange) = error("unused")
}
