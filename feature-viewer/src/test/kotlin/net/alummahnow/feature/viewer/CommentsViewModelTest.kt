package net.alummahnow.feature.viewer

import app.cash.turbine.test
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.CommentSettings
import net.alummahnow.core.bridge.viewer.CommentSort
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.feature.viewer.comments.CommentThread
import net.alummahnow.feature.viewer.comments.CommentsViewModel
import net.alummahnow.feature.viewer.comments.PendingPost
import net.alummahnow.feature.viewer.terms.ViewerTermsStore
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CommentsViewModelTest {
    private val thread = CommentThread.Video(BrandChannel.kahf.id)
    private val me = "u-salma"

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun accepted() = ViewerTermsStore().apply { accept(me) }

    @Test
    fun `a guest reads comments and is asked to sign in to write`() = runTest {
        val repo = FakeViewerRepository()
        val vm = CommentsViewModel(repo, thread, null, ViewerTermsStore())
        assertEquals(listOf("c1", "c2", "c3", "c4"), vm.state.value.comments.map { it.id })
        assertEquals(4, vm.state.value.total)
        assertFalse(vm.state.value.signedIn)
        vm.notices.test {
            vm.post("Salam")
            assertEquals(ViewerNotice.SignInNeeded, awaitItem())
            vm.toggleLike(vm.state.value.comments.first())
            assertEquals(ViewerNotice.SignInNeeded, awaitItem())
        }
        assertTrue(repo.calls.none { it.startsWith("comment:") || it.startsWith("comment_like") })
    }

    @Test
    fun `the first comment waits for the terms, then posts`() = runTest {
        val repo = FakeViewerRepository()
        val terms = ViewerTermsStore()
        val vm = CommentsViewModel(repo, thread, me, terms)
        vm.post("  Salam  ")
        assertEquals(PendingPost("Salam", null), vm.state.value.pendingTerms)
        assertTrue(repo.calls.none { it.startsWith("comment:") })

        vm.acceptTerms()
        assertNull(vm.state.value.pendingTerms)
        assertTrue(terms.isAccepted(me))
        assertTrue("comment::Salam" in repo.calls)
        assertEquals("Salam", vm.state.value.comments.first().text)
        assertEquals(5, vm.state.value.total)
    }

    @Test
    fun `declining the terms posts nothing and asks again next time`() = runTest {
        val repo = FakeViewerRepository()
        val vm = CommentsViewModel(repo, thread, me, ViewerTermsStore())
        vm.post("Salam")
        vm.declineTerms()
        assertNull(vm.state.value.pendingTerms)
        vm.post("Salam")
        assertEquals(PendingPost("Salam", null), vm.state.value.pendingTerms)
        assertTrue(repo.calls.none { it.startsWith("comment:") })
    }

    @Test
    fun `a reply lands under its comment and counts`() = runTest {
        val repo = FakeViewerRepository()
        val vm = CommentsViewModel(repo, thread, me, accepted())
        val parent = vm.state.value.comments.first { it.id == "c2" }
        vm.toggleReplies(parent)
        assertEquals(listOf("r2", "r3"), vm.state.value.replies.getValue("c2").items.map { it.id })
        vm.post("Ameen", "c2")
        assertTrue("comment:c2:Ameen" in repo.calls)
        assertEquals(3, vm.state.value.replies.getValue("c2").items.size)
        assertEquals(3, vm.state.value.comments.first { it.id == "c2" }.repliesCount)
    }

    @Test
    fun `a held comment says it waits for review`() = runTest {
        val repo = FakeViewerRepository().apply { commentSettings = CommentSettings.HELD }
        val vm = CommentsViewModel(repo, thread, me, accepted())
        assertEquals(CommentSettings.HELD, vm.state.value.settings)
        vm.notices.test {
            vm.post("Salam")
            assertEquals(ViewerNotice.Plain(R.string.viewer_comment_held), awaitItem())
        }
        assertTrue(vm.state.value.comments.first().isHeld)
    }

    @Test
    fun `own comments are edited and deleted, others' are not`() = runTest {
        val repo = FakeViewerRepository()
        val vm = CommentsViewModel(repo, thread, me, accepted())
        val mine = vm.state.value.comments.first { it.id == "c3" }
        val theirs = vm.state.value.comments.first { it.id == "c4" }

        vm.edit(mine, "Where is the text?")
        assertTrue("comment_edit:c3:Where is the text?" in repo.calls)
        assertTrue(vm.state.value.comments.first { it.id == "c3" }.isEdited)
        vm.edit(theirs, "changed")
        vm.delete(theirs)
        assertTrue(repo.calls.none { it.contains("c4") })

        vm.notices.test {
            vm.delete(mine)
            assertEquals(ViewerNotice.Plain(R.string.viewer_comment_deleted), awaitItem())
        }
        assertTrue(vm.state.value.comments.none { it.id == "c3" })
        assertEquals(3, vm.state.value.total)
    }

    @Test
    fun `a failed delete puts the comment back`() = runTest {
        val repo = FakeViewerRepository()
        val vm = CommentsViewModel(repo, thread, me, accepted())
        val mine = vm.state.value.comments.first { it.id == "c3" }
        repo.failNext = CoreError.Network(IOException("offline"))
        vm.notices.test {
            vm.delete(mine)
            assertEquals(ViewerNotice.Plain(R.string.viewer_error_network), awaitItem())
        }
        assertTrue(vm.state.value.comments.any { it.id == "c3" })
    }

    @Test
    fun `liking counts up and a failure reverts`() = runTest {
        val repo = FakeViewerRepository()
        val vm = CommentsViewModel(repo, thread, me, accepted())
        val c2 = vm.state.value.comments.first { it.id == "c2" }
        vm.toggleLike(c2)
        assertEquals(22L, vm.state.value.comments.first { it.id == "c2" }.likesCount)
        assertTrue(vm.state.value.comments.first { it.id == "c2" }.isLiked)

        repo.failNext = CoreError.Network(IOException("offline"))
        val c4 = vm.state.value.comments.first { it.id == "c4" }
        vm.toggleLike(c4)
        assertFalse(vm.state.value.comments.first { it.id == "c4" }.isLiked)
        assertEquals(0L, vm.state.value.comments.first { it.id == "c4" }.likesCount)
    }

    @Test
    fun `newest sorts by date and a report is sent`() = runTest {
        val repo = FakeViewerRepository()
        val vm = CommentsViewModel(repo, thread, me, accepted())
        vm.load(CommentSort.NEWEST)
        assertEquals(listOf("c4", "c3", "c2", "c1"), vm.state.value.comments.map { it.id })
        vm.notices.test {
            vm.report(vm.state.value.comments.first(), ReportReason.SPAM, null)
            assertEquals(ViewerNotice.Plain(R.string.viewer_report_sent), awaitItem())
        }
        assertTrue("report:comment:c4" in repo.calls)
    }

    @Test
    fun `terms are kept per account`() {
        val terms = ViewerTermsStore()
        terms.accept("a")
        assertTrue(terms.isAccepted("a"))
        assertFalse(terms.isAccepted("b"))
        terms.forget("a")
        assertFalse(terms.isAccepted("a"))
    }

    @Test
    fun `the video's owner deletes anyone's comment and approves a held one`() = runTest {
        val repo = FakeViewerRepository()
        repo.commentsList[0] = repo.commentsList[0].copy(isHeld = true)
        val owner = CommentsViewModel(repo, CommentThread.Video(BrandChannel.kahf.id, ownerUserId = me), me, accepted())
        assertTrue(owner.state.value.isVideoOwner)
        val held = owner.state.value.comments.first { it.isHeld }
        owner.approve(held)
        assertTrue("comment_approve:${held.id}" in repo.calls)
        assertFalse(owner.state.value.comments.first { it.id == held.id }.isHeld)
        val other = owner.state.value.comments.first { !it.isMine(me) }
        owner.delete(other)
        assertTrue("comment_delete:${other.id}" in repo.calls)

        // Anyone else may neither approve nor delete another's comment.
        val viewer = CommentsViewModel(repo, CommentThread.Video(BrandChannel.kahf.id, ownerUserId = "someone-else"), me, accepted())
        assertFalse(viewer.state.value.isVideoOwner)
        val theirs = viewer.state.value.comments.first { !it.isMine(me) }
        repo.calls.clear()
        viewer.delete(theirs)
        viewer.approve(theirs.copy(isHeld = true))
        assertTrue(repo.calls.none { it.startsWith("comment_delete") || it.startsWith("comment_approve") })
    }
}
