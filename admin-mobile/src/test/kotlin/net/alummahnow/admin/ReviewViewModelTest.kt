package net.alummahnow.admin

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.admin.review.ReviewMessage
import net.alummahnow.admin.review.ReviewViewModel
import net.alummahnow.admin.review.WholeFailure
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.admin.FixtureReviewService
import net.alummahnow.core.bridge.admin.FlagVerdict
import net.alummahnow.core.bridge.admin.MissedDraft
import net.alummahnow.core.bridge.admin.ReviewDecision
import net.alummahnow.core.bridge.admin.ReviewItem
import net.alummahnow.core.bridge.admin.ReviewReason
import net.alummahnow.core.bridge.admin.mayBeClean
import net.alummahnow.core.bridge.admin.unanswered
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReviewViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() {
        AunLog.enabled = false
        Dispatchers.setMain(dispatcher)
    }

    /** The claim renews forever while an item is open; each test closes it, as leaving the screen does. */
    private val opened = mutableListOf<ReviewViewModel>()

    @After fun tearDown() = Dispatchers.resetMain()

    /** runTest drains the scheduler when the body ends, so the open items are closed inside it. */
    private fun reviewTest(body: suspend kotlinx.coroutines.test.TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            body()
        } finally {
            opened.forEach { it.viewModelScope.cancel() }
        }
    }

    private fun vm(fixture: FixtureReviewService, id: String, claimed: MutableList<String> = mutableListOf()) =
        ReviewViewModel(fixture, id, "fx-reviewer", onClaimed = { claimed += it }).also { opened += it }

    @Test fun `opening an item claims it and renews the claim every minute`() = reviewTest {
        val fixture = FixtureReviewService()
        val claimed = mutableListOf<String>()
        val vm = vm(fixture, "fx-risk", claimed)
        runCurrent()
        assertEquals(listOf("fx-risk"), fixture.claims)
        assertEquals(listOf("fx-risk"), claimed)
        advanceTimeBy(ReviewViewModel.CLAIM_RENEW_MS + 1)
        assertEquals(2, fixture.claims.size)
        vm.decide(ReviewDecision.APPROVE, null, null, onStepUp = {}, onDone = {})
        runCurrent()
        advanceTimeBy(ReviewViewModel.CLAIM_RENEW_MS * 3)
        assertEquals("no renewals after the decision", 2, fixture.claims.size)
    }

    @Test fun `flagged frames come first and load into memory`() = reviewTest {
        val vm = vm(FixtureReviewService(), "fx-nsfw")
        runCurrent()
        val frames = vm.state.value.detail!!.frames
        assertTrue(frames.first().flagged)
        assertTrue(frames.drop(1).none { it.flagged })
        assertEquals(frames.size, vm.state.value.frames.size)
    }

    @Test fun `Show is audited first, and blurs again on reblur`() = reviewTest {
        val fixture = FixtureReviewService()
        val vm = vm(fixture, "fx-nsfw")
        runCurrent()
        assertFalse(vm.state.value.revealed)
        vm.reveal()
        runCurrent()
        assertEquals(listOf("fx-nsfw:item"), fixture.reveals)
        assertTrue(vm.state.value.revealed)
        vm.reblur()
        assertFalse(vm.state.value.revealed)
    }

    @Test fun `Show does nothing offline`() = reviewTest {
        val fixture = FixtureReviewService()
        val vm = vm(fixture, "fx-nsfw")
        runCurrent()
        fixture.offline = true
        vm.reveal()
        runCurrent()
        assertFalse(vm.state.value.revealed)
        assertEquals(ReviewMessage.Offline, vm.state.value.message)
    }

    @Test fun `a version conflict says who decided first`() = reviewTest {
        val vm = vm(FixtureReviewService(), "fx-conflict")
        runCurrent()
        var done: ReviewItem? = null
        vm.decide(ReviewDecision.APPROVE, null, null, onStepUp = {}, onDone = { done = it })
        runCurrent()
        val conflict = vm.state.value.message as ReviewMessage.Conflict
        assertEquals("approve", conflict.decision)
        assertEquals("Amina", conflict.byName)
        assertNull(done)
    }

    @Test fun `reject sends the reason and returns the decided row for the undo toast`() = reviewTest {
        val vm = vm(FixtureReviewService(), "fx-risk")
        runCurrent()
        var done: ReviewItem? = null
        vm.decide(ReviewDecision.REJECT, ReviewReason.SPAM_SCAM, "Fake appeal", onStepUp = {}, onDone = { done = it })
        runCurrent()
        assertEquals("rejected", done!!.status)
        assertFalse(vm.state.value.busy)
        assertTrue(vm.isMine)
    }

    @Test fun `no decisions offline`() = reviewTest {
        val fixture = FixtureReviewService()
        val vm = vm(fixture, "fx-risk")
        runCurrent()
        fixture.offline = true
        var done = false
        vm.decide(ReviewDecision.APPROVE, null, null, onStepUp = {}, onDone = { done = true })
        runCurrent()
        assertFalse(done)
        assertEquals(ReviewMessage.Offline, vm.state.value.message)
    }

    private fun ReviewViewModel.flag(id: String) = state.value.detail!!.findings.first { it.id == id }

    @Test fun `an answer is given, changed and taken back`() = reviewTest {
        val vm = vm(FixtureReviewService(), "fx-recorded-2")
        runCurrent()
        val flag = "fx-recorded-2-f1"
        vm.answers.answer(flag, FlagVerdict.RIGHT)
        assertEquals(setOf(flag), vm.state.value.saving)
        runCurrent()
        assertEquals(FlagVerdict.RIGHT, vm.flag(flag).answer?.verdict)
        vm.answers.answer(flag, FlagVerdict.WRONG, "  It is a debate.  ")
        runCurrent()
        assertEquals("It is a debate.", vm.flag(flag).answer?.reason)
        assertTrue(vm.flag(flag).answer!!.by.isMine)
        vm.answers.answer(flag, null)
        runCurrent()
        assertNull(vm.flag(flag).answer)
        assertTrue(vm.state.value.saving.isEmpty())
        assertEquals("the video stays as it is", "shadow", vm.state.value.detail!!.item.status)
    }

    @Test fun `an answer that is not saved says so`() = reviewTest {
        val fixture = FixtureReviewService()
        val vm = vm(fixture, "fx-recorded-2")
        runCurrent()
        fixture.offline = true
        vm.answers.answer("fx-recorded-2-f1", FlagVerdict.RIGHT)
        var saved = false
        vm.answers.saveMissed(MissedDraft("spam"), null) { saved = true }
        runCurrent()
        assertEquals(setOf("fx-recorded-2-f1"), vm.state.value.unsaved)
        assertNull(vm.flag("fx-recorded-2-f1").answer)
        assertFalse(saved)
        assertEquals(WholeFailure.FAILED, vm.state.value.wholeFailure)
        fixture.offline = false
        vm.answers.answer("fx-recorded-2-f1", FlagVerdict.RIGHT)
        runCurrent()
        assertTrue(vm.state.value.unsaved.isEmpty())
    }

    @Test fun `only what had no answer becomes wrong, and only that is taken back`() = reviewTest {
        val vm = vm(FixtureReviewService(), "fx-recorded")
        runCurrent()
        vm.answers.answer("fx-recorded-f3", FlagVerdict.RIGHT)
        runCurrent()
        vm.answers.answerRestWrong()
        runCurrent()
        assertEquals(0, vm.state.value.detail!!.unanswered)
        val marked = vm.answers.markedWrong.first()
        assertEquals(listOf("fx-recorded-f2", "fx-recorded-f4"), marked)
        assertTrue(vm.answers.takeBack(marked))
        assertEquals(2, vm.state.value.detail!!.unanswered)
        assertFalse("another person's answer stays", vm.flag("fx-recorded-f1").answer!!.by.isMine)
        assertEquals(FlagVerdict.RIGHT, vm.flag("fx-recorded-f3").answer?.verdict)
    }

    @Test fun `what was missed is added, changed and removed`() = reviewTest {
        val vm = vm(FixtureReviewService(), "fx-passed")
        runCurrent()
        vm.answers.setClean(true)
        runCurrent()
        assertTrue(vm.state.value.detail!!.answers!!.clean!!.isMine)
        vm.answers.saveMissed(MissedDraft("spam", 2_000, "x"), null) {}
        runCurrent()
        val answers = vm.state.value.detail!!.answers!!
        assertNull("both cannot be true", answers.clean)
        assertEquals(0L, answers.missed.single().playMs)
        vm.answers.saveMissed(MissedDraft("other"), answers.missed.single().id) {}
        runCurrent()
        assertEquals(listOf("other"), vm.state.value.detail!!.answers!!.missed.map { it.category })
        vm.answers.removeMissed(answers.missed.single().id)
        runCurrent()
        assertTrue(vm.state.value.detail!!.mayBeClean)
    }
}
