package net.alummahnow.feature.playlistsuggest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository.Companion.ADHKAR_ID
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository.Companion.DISMISSED_ID
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository.Companion.FIQH_ID
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository.Companion.RAMADAN_ID
import net.alummahnow.core.bridge.playlistsuggest.SuggestJobStatus
import net.alummahnow.core.bridge.playlistsuggest.SuggestVisibility
import net.alummahnow.core.bridge.playlistsuggest.SuggestionStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SuggestedPlaylistsViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `lists open suggestions largest first with the last scan time`() = runTest(dispatcher) {
        val vm = SuggestedPlaylistsViewModel(DemoPlaylistSuggestRepository(), "c1")
        advanceUntilIdle()
        val s = vm.state.value
        assertFalse(s.loading)
        assertEquals(listOf("s-prophets", FIQH_ID, RAMADAN_ID, ADHKAR_ID), s.items.map { it.id })
        assertEquals(DemoPlaylistSuggestRepository.DEFAULT_LAST_SCANNED_AT, s.lastScannedAt)
    }

    @Test
    fun `not now filter lists the set aside ones and show again brings one back`() = runTest(dispatcher) {
        val repo = DemoPlaylistSuggestRepository()
        val vm = SuggestedPlaylistsViewModel(repo, "c1")
        advanceUntilIdle()
        vm.selectStatus(SuggestionStatus.DISMISSED)
        advanceUntilIdle()
        assertEquals(listOf(DISMISSED_ID), vm.state.value.items.map { it.id })
        assertTrue(vm.state.value.items.single().dismissed)

        vm.showAgain(vm.state.value.items.single())
        advanceUntilIdle()
        assertTrue(vm.state.value.items.isEmpty())
        assertTrue("restore:$DISMISSED_ID" in repo.calls)
    }

    @Test
    fun `review prefills both names and ticks every video, create sends the ticked ones in series order`() = runTest(dispatcher) {
        val repo = DemoPlaylistSuggestRepository()
        val vm = SuggestedPlaylistsViewModel(repo, "c1")
        advanceUntilIdle()
        vm.toggleReview(FIQH_ID)
        advanceUntilIdle()
        val review = vm.state.value.review!!
        assertEquals("Fiqh of Purification", review.titleEn)
        assertEquals("فقه الطهارة", review.titleAr)
        assertEquals(12, review.ticked.size)
        assertTrue(review.allTicked)

        vm.toggleMember("fiqh-3")
        vm.setVisibility(SuggestVisibility.UNLISTED)
        assertEquals((1..12).filter { it != 3 }.map { "fiqh-$it" }, vm.state.value.review!!.tickedInOrder)
        vm.create()
        advanceUntilIdle()

        val s = vm.state.value
        assertNull(s.review)
        assertFalse(s.items.any { it.id == FIQH_ID })
        assertEquals("Fiqh of Purification", s.created?.name)
        // An Arabic UI names the new playlist in Arabic.
        assertEquals("فقه الطهارة", s.created?.nameIn("ar"))
        assertTrue("create:unlisted:11" in repo.calls)
        assertTrue(repo.calls.any { it.startsWith("accept:$FIQH_ID:") })

        // The confirmation belongs to the Suggested list: switching filters clears it.
        vm.selectStatus(SuggestionStatus.DISMISSED)
        advanceUntilIdle()
        assertNull(vm.state.value.created)
    }

    @Test
    fun `create needs a name and a ticked video`() = runTest(dispatcher) {
        val repo = DemoPlaylistSuggestRepository()
        val vm = SuggestedPlaylistsViewModel(repo, "c1")
        advanceUntilIdle()
        vm.toggleReview(RAMADAN_ID)
        advanceUntilIdle()
        vm.setTitleEn(" ")
        vm.setTitleAr("")
        vm.create()
        assertEquals(R.string.pls_name_required, vm.state.value.review?.validation)

        vm.setTitleAr("تذكير رمضان")
        vm.setAllTicked(false)
        vm.create()
        assertEquals(R.string.pls_none_ticked, vm.state.value.review?.validation)
        advanceUntilIdle()
        assertFalse(repo.calls.any { it.startsWith("create:") })
    }

    @Test
    fun `not now removes the card and a stale revision refreshes the list with a notice`() = runTest(dispatcher) {
        val repo = DemoPlaylistSuggestRepository()
        val vm = SuggestedPlaylistsViewModel(repo, "c1")
        advanceUntilIdle()
        vm.notNow(vm.state.value.items.first { it.id == ADHKAR_ID })
        advanceUntilIdle()
        assertFalse(vm.state.value.items.any { it.id == ADHKAR_ID })

        val stale = vm.state.value.items.first { it.id == RAMADAN_ID }.copy(revision = "old")
        vm.notNow(stale)
        advanceUntilIdle()
        assertEquals(R.string.pls_err_stale, vm.state.value.notice)
        assertTrue(vm.state.value.items.any { it.id == RAMADAN_ID })
    }

    @Test
    fun `find suggestions follows the scan and lists again, a failed scan offers try again`() = runTest(dispatcher) {
        val repo = DemoPlaylistSuggestRepository(lastScannedAt = null)
        val vm = SuggestedPlaylistsViewModel(repo, "c1")
        advanceUntilIdle()
        assertNull(vm.state.value.lastScannedAt)
        vm.findSuggestions()
        advanceUntilIdle()
        assertFalse(vm.state.value.scanning)
        assertFalse(vm.state.value.scanFailed)
        assertNotNull(vm.state.value.lastScannedAt)

        repo.scanOutcome = SuggestJobStatus.FAILED
        vm.findSuggestions()
        advanceUntilIdle()
        assertTrue(vm.state.value.scanFailed)
    }

    @Test
    fun `feature off hides the screen without text`() = runTest(dispatcher) {
        var off = 0
        val repo = DemoPlaylistSuggestRepository(featureEnabled = false)
        val vm = SuggestedPlaylistsViewModel(repo, "c1", onFeatureOff = { off++ })
        advanceUntilIdle()
        assertEquals(1, off)
        assertNull(vm.state.value.loadError)
    }
}
