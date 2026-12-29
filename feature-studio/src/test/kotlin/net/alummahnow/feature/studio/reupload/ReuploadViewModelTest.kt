package net.alummahnow.feature.studio.reupload

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.ReuploadMatchReason
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadQueue
import net.alummahnow.core.bridge.studio.Visibility
import net.alummahnow.feature.studio.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "Upload again": what to look for, the after-pick check, and the file queued into the same video. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReuploadViewModelTest {
    private class Queue : UploadQueue {
        override val items = MutableStateFlow<List<UploadItem>>(emptyList())
        val queued = mutableListOf<UploadDraft>()
        val retried = mutableListOf<String>()
        val resumed = mutableListOf<String>()
        var fail = false
        var refusal: Throwable? = null
        override fun refresh() = items.value
        override suspend fun enqueue(drafts: List<UploadDraft>) {
            if (fail) error("no space")
            refusal?.let { throw it }
            queued += drafts
            items.value =
                items.value +
                drafts.map { UploadItem("local-${queued.size}", it.title, UploadPhase.PREPARING, 0, 0, it.reuploadVideoId, null) }
        }
        override fun pause(id: String) = Unit
        override fun resume(id: String) {
            resumed += id
        }
        override fun retry(id: String) {
            retried += id
        }
        override suspend fun chooseFile(id: String, source: String, fileName: String, sizeBytes: Long) = true
        override suspend fun choosePublishTime(id: String, atIso: String, timezone: String) = Unit
        override suspend fun goOn() = Unit
        override suspend fun cancel(id: String) = Unit
        override fun remove(id: String) = Unit
        override suspend fun holdUploads(userId: String) = Unit
        override suspend fun releaseUploads(userId: String) = Unit
        override suspend fun purgeAccount(userId: String) = Unit
    }

    private val video = StudioVideo(
        id = "v9",
        title = "Friday khutbah",
        description = "Patience",
        isPublic = false,
        status = ContentStatus.FAILED,
        category = "education",
        tags = listOf("khutbah", " "),
        titleLocalized = mapOf("ar" to "خطبة الجمعة", "en" to ""),
        originalFilename = "khutbah-2024-12-06.mp4",
        fileSize = 734_003_200,
        failureKind = "upload",
        failureRecovery = "upload_again"
    )

    private val queue = Queue()

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun reset() = Dispatchers.resetMain()

    @Test fun looksForTheOriginalFileNameElseTheTitle() {
        val vm = ReuploadViewModel(queue, video, "c1", "ar")
        assertEquals("khutbah-2024-12-06.mp4", vm.state.value.lookFor)
        assertTrue(vm.state.value.lookForIsFileName)
        val noName = ReuploadViewModel(queue, video.copy(originalFilename = null), "c1", "ar").state.value
        assertEquals("خطبة الجمعة", noName.lookFor)
        assertFalse(noName.lookForIsFileName)
    }

    @Test fun theSameFileIsNotWarnedAbout() {
        val vm = ReuploadViewModel(queue, video, "c1", "en")
        vm.picked(ReuploadPick("content://p/1", "Khutbah 2024-12-06.MP4", 734_003_200, "video/mp4"))
        assertEquals(ReuploadMatchReason.NAME_AND_SIZE, vm.state.value.check?.reason)
        assertFalse(vm.state.value.check!!.warn)
    }

    @Test fun anotherFileIsWarnedAboutButStillUploads() {
        val vm = ReuploadViewModel(queue, video, "c1", "en")
        vm.picked(ReuploadPick("content://p/2", "holiday.mp4", 12_000_000, "video/mp4"))
        val check = vm.state.value.check!!
        assertTrue(check.warn)
        assertTrue(check.sizeDiffers)
        assertTrue(check.nameDiffers)
        vm.upload()
        assertEquals(1, queue.queued.size)
    }

    @Test fun queuesTheFileIntoTheSameVideoWithItsDetails() {
        val vm = ReuploadViewModel(queue, video, "c1", "en")
        vm.picked(ReuploadPick("content://p/1", "khutbah-2024-12-06.mp4", 734_003_200, "video/mp4"))
        vm.upload()
        val d = queue.queued.single()
        assertEquals("v9", d.reuploadVideoId)
        assertEquals("khutbah-2024-12-06.mp4", d.reuploadFileName)
        assertEquals("content://p/1", d.source)
        assertEquals("Friday khutbah", d.title)
        assertEquals("Patience", d.description)
        assertEquals("c1", d.channelId)
        assertEquals(Visibility.PRIVATE, d.visibility)
        assertEquals(listOf("khutbah"), d.tags)
        assertEquals(mapOf("ar" to "خطبة الجمعة"), d.titleLocalized)
        // Its row in the queue is followed
        assertEquals(UploadPhase.PREPARING, vm.state.value.upload?.phase)
        assertTrue(vm.state.value.showsProgress)
        queue.items.value = listOf(UploadItem("e1", "Friday khutbah", UploadPhase.UPLOADING, 50, 100, "v9", null))
        assertEquals(0.5f, vm.state.value.upload!!.fraction)
        // A second tap while it uploads queues nothing more
        vm.upload()
        assertEquals(1, queue.queued.size)
    }

    @Test fun aStoppedUploadIsRetriedOrAnotherFileChosen() {
        val vm = ReuploadViewModel(queue, video, "c1", "en")
        queue.items.value = listOf(UploadItem("e1", "Friday khutbah", UploadPhase.FAILED, 50, 100, "v9", "network"))
        assertTrue(vm.state.value.showsProgress)
        vm.retry()
        assertEquals(listOf("e1"), queue.retried)
        queue.items.value = listOf(UploadItem("e1", "Friday khutbah", UploadPhase.PAUSED, 50, 100, "v9", null))
        vm.retry()
        assertEquals(listOf("e1"), queue.resumed)
        queue.items.value = listOf(UploadItem("e1", "Friday khutbah", UploadPhase.FAILED, 50, 100, "v9", "network"))
        vm.chooseAnother()
        assertFalse(vm.state.value.showsProgress)
        vm.picked(ReuploadPick("content://p/3", "khutbah-2024-12-06.mp4", 734_003_200, null))
        vm.upload()
        assertEquals(1, queue.queued.size)
        assertFalse(vm.state.value.choosingAgain)
    }

    @Test fun aFinishedRowFromBeforeIsNotThisUpload() {
        // The first upload's own row (done, then failed on the server) must not read as "Uploaded"
        queue.items.value = listOf(UploadItem("old", "Friday khutbah", UploadPhase.DONE, 100, 100, "v9", null))
        val vm = ReuploadViewModel(queue, video, "c1", "en")
        assertNull(vm.state.value.upload)
        assertFalse(vm.state.value.showsProgress)
    }

    @Test fun aFileThatCannotBeReadOrQueuedSaysSo() {
        val vm = ReuploadViewModel(queue, video, "c1", "en")
        vm.picked(null)
        assertEquals(R.string.studio_reupload_unreadable, vm.state.value.error)
        queue.fail = true
        vm.picked(ReuploadPick("content://p/1", "khutbah-2024-12-06.mp4", 734_003_200, null))
        vm.upload()
        assertEquals(R.string.studio_reupload_error_queue, vm.state.value.error)
        assertFalse(vm.state.value.queuing)
    }

    @Test fun aFileWithNoRoomOnTheDeviceSaysHowMuchItNeeds() {
        val vm = ReuploadViewModel(queue, video, "c1", "en")
        val shortfall = SpaceShortfall(1_234_003_200, 300_000_000)
        queue.refusal = CoreError.NotEnoughSpace(shortfall, 1)
        vm.picked(ReuploadPick("content://p/1", "khutbah-2024-12-06.mp4", 734_003_200, null))
        vm.upload()
        assertEquals(shortfall, vm.state.value.noRoom)
        assertNull(vm.state.value.error)
        assertFalse(vm.state.value.queuing)
        vm.chooseAnother()
        assertNull(vm.state.value.noRoom)
    }
}
