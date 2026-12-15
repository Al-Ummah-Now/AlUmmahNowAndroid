package net.alummahnow.feature.playlistsuggest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository.Companion.EXISTING_PLAYLIST_ID
import net.alummahnow.core.bridge.playlistsuggest.SuggestedVideoReason
import net.alummahnow.core.bridge.studio.ContentPage
import net.alummahnow.core.bridge.studio.StudioVideo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VideoPickerViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private val channel = ContentPage(
        items = (1..6).map { StudioVideo("fiqh-$it", "Fiqh of Purification – Lesson $it") },
        cursor = null
    )

    private fun vm(repo: DemoPlaylistSuggestRepository, suggestions: Boolean = true) = VideoPickerViewModel(
        repository = repo,
        channelId = "c1",
        playlistId = EXISTING_PLAYLIST_ID,
        playlistTitle = "Weekend classes",
        suggestionsEnabled = suggestions,
        channelVideos = { channel }
    )

    @Test
    fun `suggested list puts the next numbers first and leaves out what the playlist holds`() = runTest(dispatcher) {
        val model = vm(DemoPlaylistSuggestRepository())
        advanceUntilIdle()
        val s = model.state.value
        assertEquals((1..4).map { "fiqh-$it" }.toSet(), s.existing)
        assertEquals("fiqh-5", s.suggested.first().member.id)
        assertEquals(SuggestedVideoReason.NEXT_IN_SERIES, s.suggested.first().reason)
        assertFalse(s.suggested.any { it.member.id in s.existing })
        assertTrue(s.suggested.size <= 12)
    }

    @Test
    fun `switch off shows no suggested list, picking still works`() = runTest(dispatcher) {
        val model = vm(DemoPlaylistSuggestRepository(), suggestions = false)
        advanceUntilIdle()
        assertTrue(model.state.value.suggested.isEmpty())
        assertEquals(6, model.state.value.videos.size)
    }

    @Test
    fun `ticking a suggested row picks the video, existing ones stay locked, add keeps the pick order`() = runTest(dispatcher) {
        val repo = DemoPlaylistSuggestRepository()
        val model = vm(repo)
        advanceUntilIdle()
        model.toggle("fiqh-6")
        model.toggle("fiqh-5")
        model.toggle("fiqh-2")
        assertEquals(listOf("fiqh-6", "fiqh-5"), model.state.value.picked)
        model.add()
        advanceUntilIdle()
        assertTrue(model.state.value.added)
        assertTrue("add:$EXISTING_PLAYLIST_ID:fiqh-6,fiqh-5" in repo.calls)
    }
}
