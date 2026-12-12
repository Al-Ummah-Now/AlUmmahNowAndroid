package net.alummahnow.feature.duplicates

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.duplicates.DemoDuplicatesRepository
import net.alummahnow.core.bridge.duplicates.DuplicateApiException
import net.alummahnow.core.bridge.duplicates.DuplicateBulkPreview
import net.alummahnow.core.bridge.duplicates.DuplicateChannelRef
import net.alummahnow.core.bridge.duplicates.DuplicateConfidence
import net.alummahnow.core.bridge.duplicates.DuplicateErrorCode
import net.alummahnow.core.bridge.duplicates.DuplicateGroup
import net.alummahnow.core.bridge.duplicates.DuplicateJob
import net.alummahnow.core.bridge.duplicates.DuplicateJobError
import net.alummahnow.core.bridge.duplicates.DuplicateJobKind
import net.alummahnow.core.bridge.duplicates.DuplicateJobPoller
import net.alummahnow.core.bridge.duplicates.DuplicateJobStatus
import net.alummahnow.core.bridge.duplicates.DuplicateMatch
import net.alummahnow.core.bridge.duplicates.DuplicateSignal
import net.alummahnow.core.bridge.duplicates.DuplicateVideoSummary
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudioDuplicatesViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun instantPoller(repo: DuplicatesRepository) =
        DuplicateJobPoller(fetchJob = repo::getJob, sleep = {}, jitterFraction = { 1.0 })

    @Test
    fun `selection defaults to directly matched removable members and forbids keeper or unmatched member`() = runTest(dispatcher) {
        val ch = DuplicateChannelRef("c1", "Al Ummah Now")
        val v1 = DuplicateVideoSummary("v1", "Keeper", channelId = "c1", channelName = ch.name, uploadedAt = "2026-09-01T00:00:00Z")
        val v2 = DuplicateVideoSummary("v2", "Direct dup", channelId = "c1", channelName = ch.name, uploadedAt = "2026-09-02T00:00:00Z")
        val v3 = DuplicateVideoSummary("v3", "Indirect only", channelId = "c1", channelName = ch.name, uploadedAt = "2026-09-03T00:00:00Z")
        val group = DuplicateGroup(
            id = "g1",
            revision = "rev-1",
            confidence = DuplicateConfidence.LIKELY,
            signals = listOf(DuplicateSignal.TITLE_DURATION),
            suggestedKeeperId = "v1",
            keeper = v1.preview,
            channels = listOf(ch),
            memberCount = 3,
            members = listOf(v1, v2, v3),
            // v1 matches v2 directly; v3 only matches v2, NOT v1!
            matches = listOf(
                DuplicateMatch("v1", "v2", DuplicateConfidence.LIKELY, listOf(DuplicateSignal.TITLE_DURATION)),
                DuplicateMatch("v2", "v3", DuplicateConfidence.LIKELY, listOf(DuplicateSignal.TITLE_DURATION))
            )
        )
        val repo = DemoDuplicatesRepository(initialGroups = listOf(group))
        val vm = StudioDuplicatesViewModel(repo, poller = instantPoller(repo))
        advanceUntilIdle()

        vm.openGroup("g1")
        advanceUntilIdle()

        assertEquals(setOf("v2"), vm.state.value.selectedRemoveIds)

        // Cannot select keeper or indirectly matched v3
        vm.toggleRemoveMember("v1")
        vm.toggleRemoveMember("v3")
        assertEquals(setOf("v2"), vm.state.value.selectedRemoveIds)

        // Can toggle v2 off and back on
        vm.toggleRemoveMember("v2")
        assertTrue(vm.state.value.selectedRemoveIds.isEmpty())
        vm.toggleRemoveMember("v2")
        assertEquals(setOf("v2"), vm.state.value.selectedRemoveIds)
    }

    @Test
    fun `keeper pin updates revision, recalculates selections, and clear pin restores suggestion`() = runTest(dispatcher) {
        val repo = DemoDuplicatesRepository()
        val vm = StudioDuplicatesViewModel(repo, poller = instantPoller(repo))
        advanceUntilIdle()

        vm.openGroup("grp-exact-1")
        advanceUntilIdle()
        val originalRev = vm.state.value.activeGroup!!.revision
        assertEquals("v4", vm.state.value.activeGroup!!.effectiveKeeperId)
        assertEquals(setOf("v4-dup", "v4-dup2"), vm.state.value.selectedRemoveIds)

        // Pin v4-dup as keeper (in default fixture, v4-dup is matched directly to v4)
        vm.pinKeeper("v4-dup")
        advanceUntilIdle()
        val pinned = vm.state.value.activeGroup!!
        assertEquals("v4-dup", pinned.pinnedKeeperId)
        assertEquals("v4-dup", pinned.effectiveKeeperId)
        assertTrue(pinned.revision != originalRev)
        assertEquals(setOf("v4"), vm.state.value.selectedRemoveIds)

        // Clear pin restores suggested keeper v4
        vm.pinKeeper(null)
        advanceUntilIdle()
        val unpinned = vm.state.value.activeGroup!!
        assertNull(unpinned.pinnedKeeperId)
        assertEquals("v4", unpinned.effectiveKeeperId)
        assertEquals(setOf("v4-dup", "v4-dup2"), vm.state.value.selectedRemoveIds)
    }

    @Test
    fun `stale revision on keep or remove refreshes the group and sets friendly notice`() = runTest(dispatcher) {
        val backing = DemoDuplicatesRepository()
        var staleOnce = true
        val repo = object : DuplicatesRepository by backing {
            override suspend fun keepVideo(groupId: String, revision: String, keeperId: String?, idempotencyKey: String): DuplicateGroup {
                if (staleOnce) {
                    staleOnce = false
                    // Advance server revision behind our back
                    backing.keepVideo(groupId, revision, "v4-dup", "other-client")
                    throw DuplicateApiException(DuplicateErrorCode.STALE_REVISION, httpStatus = 409)
                }
                return backing.keepVideo(groupId, revision, keeperId, idempotencyKey)
            }
        }
        val vm = StudioDuplicatesViewModel(repo, poller = instantPoller(repo))
        advanceUntilIdle()

        vm.openGroup("grp-exact-1")
        advanceUntilIdle()
        val oldRev = vm.state.value.activeGroup!!.revision

        vm.pinKeeper("v4-dup2")
        advanceUntilIdle()

        assertEquals(R.string.dup_err_stale_revision, vm.state.value.noticeRes)
        val refreshed = vm.state.value.activeGroup!!
        assertTrue(refreshed.revision != oldRev)
        assertEquals("v4-dup", refreshed.pinnedKeeperId)
    }

    @Test
    fun `bulk zero-match preview disables submit and confirmBulkRemove never invokes bulkRemove`() = runTest(dispatcher) {
        val backing = DemoDuplicatesRepository(initialGroups = emptyList())
        var bulkRemoveCalls = 0
        val repo = object : DuplicatesRepository by backing {
            override suspend fun previewBulkRemove(channelId: String?, idempotencyKey: String): DuplicateBulkPreview =
                DuplicateBulkPreview(previewId = null, groupCount = 0, videoCount = 0, expiresAt = null)

            override suspend fun bulkRemove(previewId: String, idempotencyKey: String): DuplicateJob {
                bulkRemoveCalls++
                return backing.bulkRemove(previewId, idempotencyKey)
            }
        }
        val vm = StudioDuplicatesViewModel(repo, poller = instantPoller(repo))
        advanceUntilIdle()

        vm.openBulkPreview()
        advanceUntilIdle()

        val previewState = vm.state.value.bulkPreview as BulkPreviewState.Ready
        assertFalse(previewState.preview.hasMatches)
        assertNull(previewState.preview.previewId)
        assertEquals(0, previewState.preview.videoCount)

        vm.confirmBulkRemove()
        advanceUntilIdle()
        assertEquals(0, bulkRemoveCalls)
    }

    @Test
    fun `feature off at start skips API calls and mid-session feature_off hides UI and notifies caller`() = runTest(dispatcher) {
        var listCalls = 0
        var featureOffNotified = 0
        val backing = DemoDuplicatesRepository()
        val repo = object : DuplicatesRepository by backing {
            override suspend fun listGroups(
                channelId: String?,
                confidence: DuplicateConfidence?,
                cursor: String?,
                limit: Int
            ) = backing.listGroups(channelId, confidence, cursor, limit).also { listCalls++ }
        }

        // Starts off -> zero API calls
        val offVm = StudioDuplicatesViewModel(repo, featureEnabled = false, poller = instantPoller(repo))
        advanceUntilIdle()
        assertEquals(0, listCalls)
        assertFalse(offVm.state.value.featureEnabled)

        // Starts on, then server answers feature_off
        val liveVm = StudioDuplicatesViewModel(
            repo,
            featureEnabled = true,
            onFeatureOff = { featureOffNotified++ },
            poller = instantPoller(repo)
        )
        advanceUntilIdle()
        assertEquals(1, listCalls)
        assertTrue(liveVm.state.value.groups.isNotEmpty())

        backing.featureEnabled = false
        liveVm.startScan()
        advanceUntilIdle()

        assertFalse(liveVm.state.value.featureEnabled)
        assertTrue(liveVm.state.value.groups.isEmpty())
        assertEquals(1, featureOffNotified)
    }

    @Test
    fun `failed scan job surfaces Retry which replays scan and succeeds`() = runTest(dispatcher) {
        val backing = DemoDuplicatesRepository()
        var failOnce = true
        val repo = object : DuplicatesRepository by backing {
            override suspend fun startScan(channelId: String?, idempotencyKey: String): DuplicateJob {
                if (failOnce) {
                    failOnce = false
                    return DuplicateJob(
                        id = "job-fail-1",
                        kind = DuplicateJobKind.SCAN,
                        status = DuplicateJobStatus.FAILED,
                        createdAt = "2026-12-12T10:00:00Z",
                        error = DuplicateJobError(DuplicateErrorCode.SERVICE_UNAVAILABLE, "service_unavailable")
                    )
                }
                return backing.startScan(channelId, idempotencyKey)
            }
        }
        val vm = StudioDuplicatesViewModel(repo, poller = instantPoller(repo))
        advanceUntilIdle()

        vm.startScan()
        advanceUntilIdle()

        assertNotNull(vm.state.value.failedJob)
        assertEquals(R.string.dup_err_service_unavailable, vm.state.value.failedJob!!.errorRes)

        vm.retryFailedJob()
        advanceUntilIdle()

        assertNull(vm.state.value.failedJob)
        assertEquals(R.string.dup_job_succeeded_scan, vm.state.value.noticeRes)
    }

    @Test
    fun `trash restore removes item and emits restored notice`() = runTest(dispatcher) {
        val repo = DemoDuplicatesRepository()
        val vm = StudioDuplicatesViewModel(repo, poller = instantPoller(repo))
        advanceUntilIdle()

        vm.selectSection(DuplicatesSection.TRASH)
        advanceUntilIdle()
        assertEquals(1, vm.state.value.trash.size)

        vm.restore("v5-dup")
        advanceUntilIdle()
        assertTrue(vm.state.value.trash.isEmpty())
        assertEquals(R.string.dup_trash_restored_notice, vm.state.value.noticeRes)
    }
}
