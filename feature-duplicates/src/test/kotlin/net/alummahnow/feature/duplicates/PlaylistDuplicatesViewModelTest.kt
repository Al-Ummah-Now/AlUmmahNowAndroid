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
import net.alummahnow.core.bridge.duplicates.DuplicateErrorCode
import net.alummahnow.core.bridge.duplicates.DuplicateJob
import net.alummahnow.core.bridge.duplicates.DuplicateJobPoller
import net.alummahnow.core.bridge.duplicates.DuplicatePlaylistCollectionType
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.duplicates.PlaylistRemoveGroupSelection
import net.alummahnow.core.bridge.duplicates.ViewerLibraryCollection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistDuplicatesViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun instantPoller(repo: DuplicatesRepository) =
        DuplicateJobPoller(fetchJob = repo::getJob, sleep = {}, jitterFraction = { 1.0 })

    @Test
    fun `defaults keeper to earliest occurrence and recalculates removals when keeper changes`() = runTest(dispatcher) {
        val repo = DemoDuplicatesRepository()
        val vm = PlaylistDuplicatesViewModel(
            repository = repo,
            collectionType = DuplicatePlaylistCollectionType.PERSONAL,
            collectionId = "personal-1",
            collectionTitle = "Quiet reflections",
            poller = instantPoller(repo)
        )
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(2, s.groups.size)
        assertEquals("e-1", s.keepersByVideo["v4"])
        assertEquals(setOf("e-2"), s.removalsByVideo["v4"])
        assertEquals("e-5", s.keepersByVideo["v-private-9"])
        assertEquals(setOf("e-6"), s.removalsByVideo["v-private-9"])
        assertFalse(s.groups.first { it.videoId == "v-private-9" }.available)

        vm.chooseKeeper("v4", "e-2")
        assertEquals("e-2", vm.state.value.keepersByVideo["v4"])
        assertEquals(setOf("e-1"), vm.state.value.removalsByVideo["v4"])

        // Cannot toggle the keeper entry for removal
        vm.toggleRemoveEntry("v4", "e-2")
        assertEquals(setOf("e-1"), vm.state.value.removalsByVideo["v4"])
    }

    @Test
    fun `stale revision on playlist remove auto-refreshes and shows friendly notice`() = runTest(dispatcher) {
        val backing = DemoDuplicatesRepository()
        var staleOnce = true
        val repo = object : DuplicatesRepository by backing {
            override suspend fun removePlaylistEntries(
                collectionType: DuplicatePlaylistCollectionType,
                collectionId: String,
                revision: String,
                groups: List<PlaylistRemoveGroupSelection>,
                idempotencyKey: String
            ): DuplicateJob {
                if (staleOnce) {
                    staleOnce = false
                    throw DuplicateApiException(DuplicateErrorCode.STALE_REVISION, httpStatus = 409)
                }
                return backing.removePlaylistEntries(collectionType, collectionId, revision, groups, idempotencyKey)
            }
        }
        val vm = PlaylistDuplicatesViewModel(
            repository = repo,
            collectionType = DuplicatePlaylistCollectionType.WATCH_LATER,
            collectionId = DuplicatesRepository.WATCH_LATER_COLLECTION_ID,
            collectionTitle = "Watch later",
            poller = instantPoller(repo)
        )
        advanceUntilIdle()

        vm.removeSelected()
        advanceUntilIdle()

        assertEquals(R.string.dup_err_stale_revision, vm.state.value.noticeRes)
        assertEquals(1, vm.state.value.groups.size)

        // Second submit succeeds and empties repeated entries
        vm.removeSelected()
        advanceUntilIdle()
        assertTrue(vm.state.value.groups.isEmpty())
        assertEquals(R.string.dup_job_succeeded_playlist, vm.state.value.noticeRes)
    }

    @Test
    fun `feature off prevents playlist calls and mid-session feature_off notifies caller`() = runTest(dispatcher) {
        val backing = DemoDuplicatesRepository()
        var featureOffCount = 0
        val offVm = PlaylistDuplicatesViewModel(
            repository = backing,
            collectionType = DuplicatePlaylistCollectionType.CHANNEL,
            collectionId = "p1",
            collectionTitle = "Tafsir series",
            featureEnabled = false,
            poller = instantPoller(backing)
        )
        advanceUntilIdle()
        assertTrue(offVm.state.value.groups.isEmpty())

        val liveVm = PlaylistDuplicatesViewModel(
            repository = backing,
            collectionType = DuplicatePlaylistCollectionType.CHANNEL,
            collectionId = "p1",
            collectionTitle = "Tafsir series",
            featureEnabled = true,
            onFeatureOff = { featureOffCount++ },
            poller = instantPoller(backing)
        )
        advanceUntilIdle()
        assertEquals(2, liveVm.state.value.groups.size)

        backing.featureEnabled = false
        liveVm.removeSelected()
        advanceUntilIdle()
        assertFalse(liveVm.state.value.featureEnabled)
        assertEquals(1, featureOffCount)
    }

    @Test
    fun `viewer library includes only personal playlists and watch later and hides when feature off`() = runTest(dispatcher) {
        val repo = DemoDuplicatesRepository(
            initialViewerCollections = listOf(
                ViewerLibraryCollection("me", DuplicatePlaylistCollectionType.WATCH_LATER, "Watch later"),
                ViewerLibraryCollection("p-1", DuplicatePlaylistCollectionType.PERSONAL, "My playlist"),
                ViewerLibraryCollection("ch-1", DuplicatePlaylistCollectionType.CHANNEL, "Channel playlist")
            )
        )
        val vm = ViewerLibraryViewModel(repo, featureEnabled = true)
        advanceUntilIdle()

        assertEquals(2, vm.state.value.collections.size)
        assertEquals("me", vm.state.value.watchLater?.id)
        assertEquals(listOf("p-1"), vm.state.value.personalPlaylists.map { it.id })

        vm.setFeatureEnabled(false)
        assertFalse(vm.state.value.featureEnabled)
        assertTrue(vm.state.value.collections.isEmpty())
    }
}
