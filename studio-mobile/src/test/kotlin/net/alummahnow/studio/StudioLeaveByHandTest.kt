package net.alummahnow.studio

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.studio.ChannelInvitation
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Another channel or account chosen inside Studio closes the upload form and the editor: not before the person agrees. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "en-ldltr-w411dp-h2400dp-port-mdpi")
class StudioLeaveByHandTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val session = FakeSession("a", "b")
    private val repoA = FakeStudioRepository(
        StudioChannel("ca", "Channel a", role = ChannelRole.EDITOR, capabilities = CAN)
    )
    private val teams = FakeTeams(repoA)
    private val opened = mutableListOf<String>()

    private fun show(until: String = "tab-create") {
        val studios = mapOf("a" to repoA, "b" to FakeStudioRepository(StudioChannel("cb", "Channel b")))
        val container = FakeContainer(folder.root, session, studios).also { it.teams = teams }
        compose.setContent {
            AunTheme { StudioApp(container, MutableSharedFlow(), openInBrowser = { opened.add(it) }) }
        }
        waitFor(until)
    }

    @Test
    fun anotherChannel() {
        repoA.joined += StudioChannel("cx", "Channel x")
        // With two it asks which one
        show(until = "channel-ca")
        tap("channel-ca")
        waitFor("tab-create")
        fillInTheUploadForm()
        // Also with another tab on screen: the form waits behind it
        tap("tab-dashboard")
        fromTheMenu("switch-channel")
        waitForWords(UPLOAD_LOST)
        answer("Cancel")
        tap("tab-create")
        theWordsAreStillThere()
        fromTheMenu("switch-channel")
        waitForWords(UPLOAD_LOST)
        answer("Discard")
        waitFor("channel-ca")
        tap("channel-ca")
        waitFor("tab-create")
        theFormIsEmpty()
    }

    @Test
    fun anotherAccount() {
        show()
        fillInTheUploadForm()
        fromTheMenu("account-b")
        waitForWords(UPLOAD_LOST)
        assertEquals("not before the answer", "a", session.active.value?.userId)
        answer("Cancel")
        assertEquals("a", session.active.value?.userId)
        theWordsAreStillThere()
        fromTheMenu("account-b")
        waitForWords(UPLOAD_LOST)
        answer("Discard")
        compose.waitUntil(WAIT_MS) { session.active.value?.userId == "b" }
        waitFor("tab-create")
        theFormIsEmpty()
    }

    /** The question is about the switch: one that fails has lost nothing. */
    @Test
    fun aSwitchThatFailsKeepsTheWork() {
        session.switchError = IllegalStateException("keys cannot be read")
        show()
        fillInTheUploadForm()
        fromTheMenu("account-b")
        waitForWords(UPLOAD_LOST)
        answer("Discard")
        assertEquals("a", session.active.value?.userId)
        theWordsAreStillThere()
    }

    @Test
    fun signingOut() {
        show()
        fillInTheUploadForm()
        signOut("a")
        waitForWords(UPLOAD_LOST)
        answer("Cancel")
        assertEquals(listOf("a", "b"), session.accounts.value.map { it.userId })
        theWordsAreStillThere()
        signOut("a")
        waitForWords(UPLOAD_LOST)
        answer("Discard")
        compose.waitUntil(WAIT_MS) { session.accounts.value.map { it.userId } == listOf("b") }
    }

    /** The account it signs in is the one Studio goes to. */
    @Test
    fun addingAnAccount() {
        show()
        fillInTheUploadForm()
        fromTheMenu("add-account")
        waitForWords(UPLOAD_LOST)
        answer("Cancel")
        assertTrue(opened.isEmpty())
        theWordsAreStillThere()
        fromTheMenu("add-account")
        waitForWords(UPLOAD_LOST)
        answer("Discard")
        compose.waitUntil(WAIT_MS) { opened.size == 1 }
    }

    @Test
    fun leavingTheChannel() {
        show()
        fillInTheUploadForm()
        fromTheMenu("channel-leave")
        waitForWords(UPLOAD_LOST)
        assertTrue("one question at a time", isGone("leave-dialog"))
        answer("Cancel")
        assertTrue(isGone("leave-dialog"))
        theWordsAreStillThere()
        fromTheMenu("channel-leave")
        waitForWords(UPLOAD_LOST)
        answer("Discard")
        waitFor("leave-dialog")
    }

    @Test
    fun theChannelOfAnInvitation() {
        teams.received = listOf(
            ChannelInvitation(
                "i1",
                ChannelRole.EDITOR,
                StudioChannel("cz", "Lessons", capabilities = CAN),
                "2099-01-01T00:00:00Z",
                "Amina"
            )
        )
        show()
        fillInTheUploadForm()
        fromTheMenu("channel-invitations")
        waitFor("invitation-accept-i1")
        tap("invitation-accept-i1")
        waitFor("invitations-open")
        tap("invitations-open")
        waitForWords(UPLOAD_LOST)
        answer("Cancel")
        compose.onNodeWithTag("invitations-page").assertExists()
        tap("invitations-open")
        waitForWords(UPLOAD_LOST)
        answer("Discard")
        compose.waitUntil(WAIT_MS) { isGone("invitations-page") }
        waitFor("tab-create")
        theFormIsEmpty()
    }

    @Test
    fun nothingIsAskedWhenNothingIsLost() {
        show()
        // The other account's sign-out leaves this one's form alone
        fillInTheUploadForm()
        signOut("b")
        compose.waitUntil(WAIT_MS) { session.accounts.value.map { it.userId } == listOf("a") }
        assertTrue(isGone("confirm-ok"))
        theWordsAreStillThere()
    }

    @Test
    fun anEmptyFormIsNotAskedAbout() {
        show()
        tap("tab-create")
        waitFor("upload-description")
        fromTheMenu("account-b")
        compose.waitUntil(WAIT_MS) { session.active.value?.userId == "b" }
        assertTrue(isGone("confirm-ok"))
    }

    private fun fillInTheUploadForm() {
        tap("tab-create")
        waitFor("upload-description")
        compose.onNodeWithTag("upload-description").performTextReplacement(WORDS)
        compose.waitForIdle()
    }

    private fun theWordsAreStillThere() {
        waitFor("upload-description")
        compose.onNodeWithTag("upload-description").assertTextContains(WORDS)
    }

    private fun theFormIsEmpty() {
        tap("tab-create")
        waitFor("upload-description")
        assertTrue(compose.onAllNodes(hasText(WORDS, substring = true)).fetchSemanticsNodes().isEmpty())
    }

    private fun fromTheMenu(row: String) {
        tap("account-button")
        waitFor(row)
        tap(row)
    }

    /** With the menu's own "Sign out?" answered. */
    private fun signOut(id: String) {
        fromTheMenu("sign-out-$id")
        waitFor("confirm-ok")
        tap("confirm-ok")
    }

    private fun answer(words: String) {
        compose.onNodeWithText(words).performClick()
        compose.waitForIdle()
        assertTrue(isGone("confirm-ok") || !isGone("leave-dialog"))
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun isGone(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()

    private fun waitFor(tag: String) = compose.waitUntil(WAIT_MS) { !isGone(tag) }

    private fun waitForWords(text: String) = compose.waitUntil(WAIT_MS) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        val CAN = setOf(StudioChannel.VIDEO_UPLOAD, StudioChannel.VIDEO_VIEW_PRIVATE)
        const val WAIT_MS = 10_000L
        const val WORDS = "Words nobody saved"
        const val UPLOAD_LOST = "the videos you chose"
    }
}
