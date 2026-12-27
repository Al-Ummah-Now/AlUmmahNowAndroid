package net.alummahnow.feature.viewer

import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.feature.viewer.posts.PostViewModel
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PostViewModelTest {
    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun `a guest reads a post and is asked to sign in to like or vote`() = runTest {
        val repo = FakeViewerRepository()
        val vm = PostViewModel(repo, "post-poll", null)
        assertEquals("post-poll", vm.state.value.post?.id)
        vm.notices.test {
            vm.toggleLike()
            assertEquals(ViewerNotice.SignInNeeded, awaitItem())
            vm.choose("option-1")
            assertEquals(ViewerNotice.SignInNeeded, awaitItem())
        }
        assertTrue(repo.calls.isEmpty())
    }

    @Test
    fun `a missing post says so`() = runTest {
        val vm = PostViewModel(FakeViewerRepository(), "gone", "u-salma")
        assertTrue(vm.state.value.missing)
        assertFalse(vm.state.value.failed)
    }

    @Test
    fun `liking counts and a failure reverts`() = runTest {
        val repo = FakeViewerRepository()
        val vm = PostViewModel(repo, "post-poll", "u-salma")
        vm.toggleLike()
        assertEquals(88L, vm.state.value.post?.likes)
        assertTrue(vm.state.value.post!!.likedByMe)
        repo.failNext = CoreError.Network(java.io.IOException("offline"))
        vm.toggleLike()
        assertTrue(vm.state.value.post!!.likedByMe)
        assertEquals(88L, vm.state.value.post?.likes)
    }

    @Test
    fun `a single-choice poll votes at once and shows results`() = runTest {
        val repo = FakeViewerRepository()
        val vm = PostViewModel(repo, "post-poll", "u-salma")
        vm.choose("option-2")
        assertEquals(listOf("vote:post-poll:option-2"), repo.calls)
        val poll = vm.state.value.post!!.poll!!
        assertEquals(setOf("option-2"), poll.myVotes)
        assertEquals(231L, poll.totalVotes)
        assertEquals(65L, poll.options.first { it.id == "option-2" }.votes)
        // Voted: another tap does nothing.
        vm.choose("option-1")
        assertEquals(1, repo.calls.size)
    }

    @Test
    fun `a multiple-choice poll picks, then votes`() = runTest {
        val repo = FakeViewerRepository()
        repo.postsById["post-poll"] = repo.postsById.getValue("post-poll").let { it.copy(poll = it.poll!!.copy(multipleChoice = true)) }
        val vm = PostViewModel(repo, "post-poll", "u-salma")
        vm.choose("option-1")
        vm.choose("option-3")
        vm.choose("option-1")
        assertEquals(setOf("option-3"), vm.state.value.picked)
        assertTrue(repo.calls.isEmpty())
        vm.choose("option-2")
        vm.vote()
        assertEquals(listOf("vote:post-poll:option-2,option-3"), repo.calls)
        assertTrue(vm.state.value.picked.isEmpty())
    }

    @Test
    fun `a closed poll takes no votes`() = runTest {
        val repo = FakeViewerRepository()
        repo.postsById["post-poll"] = repo.postsById.getValue("post-poll").let { it.copy(poll = it.poll!!.copy(endsAtMs = 1)) }
        val vm = PostViewModel(repo, "post-poll", "u-salma")
        vm.choose("option-1")
        assertTrue(repo.calls.isEmpty())
    }

    @Test
    fun `a post is reported`() = runTest {
        val repo = FakeViewerRepository()
        val vm = PostViewModel(repo, "post-image", "u-salma")
        vm.notices.test {
            vm.report(ReportReason.SPAM, null)
            assertEquals(ViewerNotice.Plain(R.string.viewer_report_sent), awaitItem())
        }
        assertEquals(listOf("report:post:post-image"), repo.calls)
    }
}
