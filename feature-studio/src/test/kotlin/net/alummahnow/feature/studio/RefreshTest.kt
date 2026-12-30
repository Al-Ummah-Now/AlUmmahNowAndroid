package net.alummahnow.feature.studio

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.CommentsSummary
import net.alummahnow.core.bridge.studio.ContentPage
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.HeldComment
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.feature.studio.content.ContentNotice
import net.alummahnow.feature.studio.content.ContentViewModel
import net.alummahnow.feature.studio.dashboard.DashboardSection
import net.alummahnow.feature.studio.dashboard.DashboardUiState
import net.alummahnow.feature.studio.dashboard.DashboardViewModel
import net.alummahnow.feature.studio.dashboard.HeldCommentAction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Content and the Dashboard outlive their screens: read again behind what they show, and never worse for it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RefreshTest {
    private val dispatcher = StandardTestDispatcher()
    private val offline = CoreError.Network(IOException("offline"))

    @Before fun main() = Dispatchers.setMain(dispatcher)

    @After fun reset() = Dispatchers.resetMain()

    private fun emptyChannel() = FakeRepository().apply {
        videos.clear()
        newServer = true
    }

    private fun video(id: String, status: ContentStatus = ContentStatus.PUBLISHED) =
        StudioVideo(id, "Video $id", isPublic = false, status = status)

    private fun ContentViewModel.ids() = state.value.videos.map { it.id }

    private fun DashboardViewModel.content() = state.value as DashboardUiState.Content

    private fun DashboardViewModel.recent() = (content().recent as DashboardSection.Ready).value.map { it.id }

    // --- Content ---

    @Test
    fun `a new video is there without a blank page in between`() = runTest(dispatcher) {
        val repo = emptyChannel()
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        assertEquals(emptyList<String>(), vm.ids())
        repo.videos += video("v1", ContentStatus.PROCESSING)
        vm.refresh()
        runCurrent()
        assertFalse(vm.state.value.loading)
        advanceUntilIdle()
        assertEquals(listOf("v1"), vm.ids())
        assertTrue(vm.state.value.isProcessing)
    }

    @Test
    fun `an upload during the first read is read after it`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val repo = emptyChannel()
        repo.contentAnswer = {
            val answer = ContentPage(repo.videos.toList(), null)
            gate.await()
            answer
        }
        val vm = ContentViewModel(repo, "c1")
        runCurrent()
        repo.videos += video("v1")
        vm.refresh() // opening the page: the read on its way will do
        vm.refresh(evenIfLoading = true)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("v1"), vm.ids())
        assertEquals(2, repo.queries.size)
    }

    @Test
    fun `every page that was scrolled to is still there`() = runTest(dispatcher) {
        val repo = emptyChannel()
        repo.contentAnswer = { q ->
            if (q.cursor == null) {
                ContentPage(repo.videos.toList() + video("a"), "2")
            } else {
                ContentPage(listOf(video("b")), "3")
            }
        }
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        vm.toggle("b")
        vm.refresh()
        advanceUntilIdle()
        assertEquals(listOf("a", "b"), vm.ids())
        assertEquals(setOf("b"), vm.state.value.selected)
        assertEquals("3", vm.state.value.cursor)
    }

    @Test
    fun `when it fails the list stays, and only a person who pulled is told`() = runTest(dispatcher) {
        val repo = emptyChannel().also { it.videos += video("v1") }
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        repo.contentAnswer = { throw offline }
        vm.refresh()
        advanceUntilIdle()
        assertEquals(listOf("v1"), vm.ids())
        assertNull(vm.state.value.error)
        assertNull(vm.state.value.notice)
        launch { vm.pull() }
        advanceUntilIdle()
        assertEquals(listOf("v1"), vm.ids())
        assertTrue(vm.state.value.notice is ContentNotice.Failed)
    }

    private val tagged = BulkChanges(addTags = listOf("new"))

    @Test
    fun `a bulk edit is sent while the list is read again, and an older answer does not undo what is shown`() = runTest(dispatcher) {
        val repo = emptyChannel().also { it.videos += video("v1", ContentStatus.PROCESSING) }
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        vm.toggle("v1")
        val reading = CompletableDeferred<Unit>()
        val old = ContentPage(repo.videos.toList(), null)
        repo.contentAnswer = {
            repo.contentAnswer = { null }
            reading.await()
            old
        }
        vm.refresh()
        runCurrent()
        vm.bulkEdit(tagged)
        advanceUntilIdle()
        reading.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("v1"), repo.bulkCalls.single().first)
        assertEquals(listOf("new"), vm.state.value.videos.single().tags)
        assertEquals(ContentNotice.Updated(1, 0), vm.state.value.notice)
        assertFalse(vm.state.value.selecting || vm.state.value.busy)
    }

    @Test
    fun `a list that answers during a bulk edit leaves it running`() = runTest(dispatcher) {
        val repo = emptyChannel().also { it.videos += video("v1", ContentStatus.PROCESSING) }
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        vm.toggle("v1")
        val reading = CompletableDeferred<Unit>()
        repo.contentAnswer = {
            reading.await()
            null
        }
        repo.bulkGate = CompletableDeferred()
        vm.refresh()
        runCurrent()
        vm.bulkEdit(tagged)
        runCurrent()
        reading.complete(Unit)
        advanceUntilIdle()
        assertTrue(vm.state.value.busy)
        vm.refresh() // the next turn of the clock: nothing is read under an edit
        advanceUntilIdle()
        assertTrue(vm.state.value.busy)
        assertEquals(setOf("v1"), vm.state.value.selected)
        repo.bulkGate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("new"), vm.state.value.videos.single().tags)
        assertFalse(vm.state.value.selecting || vm.state.value.busy)
    }

    @Test
    fun `a bulk edit is for what it was opened for, also when the list read again is without it`() = runTest(dispatcher) {
        val repo = emptyChannel().also { it.videos += video("v1", ContentStatus.PROCESSING) }
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        vm.toggle("v1")
        val opened = vm.state.value.selected
        repo.contentAnswer = { ContentPage(emptyList(), null) }
        vm.refresh()
        advanceUntilIdle()
        assertFalse(vm.state.value.selecting)
        vm.bulkEdit(tagged, opened)
        advanceUntilIdle()
        assertEquals(listOf("v1"), repo.bulkCalls.single().first)
        assertEquals(listOf("new"), repo.videos.single().tags)
    }

    @Test
    fun `a video the server did not change stays selected, and is said`() = runTest(dispatcher) {
        val repo = emptyChannel().also { it.videos += video("v1", ContentStatus.PROCESSING) }
        repo.bulkRefused = setOf("v1")
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        vm.toggle("v1")
        vm.bulkEdit(tagged)
        advanceUntilIdle()
        assertEquals(setOf("v1"), vm.state.value.selected)
        assertEquals(ContentNotice.Updated(0, 1), vm.state.value.notice)
    }

    // --- Dashboard ---

    @Test
    fun `the dashboard counts a new video without a blank page in between`() = runTest(dispatcher) {
        val repo = emptyChannel()
        val vm = DashboardViewModel(repo, "c1")
        advanceUntilIdle()
        assertEquals(emptyList<String>(), vm.recent())
        repo.videos += video("v1", ContentStatus.PROCESSING)
        vm.refresh()
        runCurrent()
        assertTrue(vm.state.value is DashboardUiState.Content)
        advanceUntilIdle()
        assertEquals(listOf("v1"), vm.recent())
        assertTrue(vm.content().isProcessing)
    }

    @Test
    fun `what can't be read again stays, and only a person who pulled is told`() = runTest(dispatcher) {
        val repo = emptyChannel().also { it.videos += video("v1") }
        val vm = DashboardViewModel(repo, "c1")
        advanceUntilIdle()
        val before = vm.content()
        repo.countsError = offline
        repo.commentsError = offline
        repo.creatorAccessError = offline
        repo.contentAnswer = { throw offline }
        vm.refresh()
        advanceUntilIdle()
        assertEquals(before, vm.content())
        var message: Int? = null
        launch { message = vm.pull() }
        advanceUntilIdle()
        assertNotNull(message)
        assertEquals(before, vm.content())
    }

    @Test
    fun `a rewritten comment keeps the text that was read until someone asks for the new one`() = runTest(dispatcher) {
        val held = HeldComment("first", "First", "Author", "user", "video", "target", false, textVersion = "1")
        val rewritten = held.copy(text = "Changed", textVersion = "2")
        val repo = emptyChannel().apply { comments = CommentsSummary(1, 0, listOf(held)) }
        val vm = DashboardViewModel(repo, "c1")
        advanceUntilIdle()
        repo.comments = CommentsSummary(2, 0, listOf(rewritten, held.copy(id = "second")))
        vm.refresh()
        advanceUntilIdle()
        fun items() = (vm.content().comments as DashboardSection.Ready).value.items
        assertEquals(listOf(held, held.copy(id = "second")), items())
        assertEquals(emptySet<String>(), vm.content().changedComments)
        launch { vm.pull() }
        advanceUntilIdle()
        assertEquals(listOf(rewritten, held.copy(id = "second")), items())
        assertEquals(setOf("first"), vm.content().changedComments)
    }

    @Test
    fun `a comment decided on meanwhile does not come back`() = runTest(dispatcher) {
        val held = HeldComment("first", "First", "Author", "user", "video", "target", false)
        val gate = CompletableDeferred<Unit>()
        val repo = emptyChannel().apply { comments = CommentsSummary(1, 0, listOf(held)) }
        val vm = DashboardViewModel(repo, "c1")
        advanceUntilIdle()
        repo.countsGate = gate
        vm.refresh()
        runCurrent()
        vm.actOnComment("first", HeldCommentAction.Approve)
        runCurrent()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(emptyList<HeldComment>(), (vm.content().comments as DashboardSection.Ready).value.items)
    }
}
