package net.alummahnow.feature.collaborations

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.Collaboration
import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.CollaborationsView
import net.alummahnow.core.bridge.studio.Collaborators
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.fixtures.CollabFixture
import net.alummahnow.fixtures.CollabFixture.collaboration
import net.alummahnow.fixtures.CollabFixture.invited
import net.alummahnow.fixtures.FakeCollaborations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "en-ldltr-w411dp-h2400dp-port-mdpi")
class CollaborationsUiTest {
    @get:Rule val compose = createComposeRule()

    private val repo = FakeCollaborations(found = listOf(CollabFixture.owner, CollabFixture.nur, CollabFixture.kitchen))
    private var input by mutableStateOf(CollaboratorsInput())

    @Before fun quiet() {
        AunLog.enabled = false
    }

    private fun field(start: CollaboratorsInput = CollaboratorsInput(), madeForKids: Boolean = false) {
        input = start
        compose.setContent {
            AunTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CollaboratorsField(input, { input = it(input) }, "evening", repo::search, madeForKids = madeForKids)
                }
            }
        }
    }

    private fun tag(tag: String) = compose.onNodeWithTag(tag)
    private fun isThere(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private val order get() = input.rows.map { it.channel.id }

    private fun type(text: String) {
        tag("collab-search").performTextInput(text)
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
    }

    @Test
    fun aFoundChannelIsAddedOnceAndTheOwnChannelIsNotOffered() {
        field()
        type("@n")
        assertTrue("one letter alone finds nothing", repo.log.isEmpty())
        type("ur")
        assertEquals(listOf("search nur"), repo.log)
        assertTrue(!isThere("collab-found-evening"))
        tag("collab-found-nur").performClick()
        assertEquals(listOf("nur"), order)
        tag("collab-count").assertTextEquals("1 of 10")
        assertTrue(!isThere("collab-results"))
        type("nur")
        tag("collab-found-nur").assertIsNotEnabled()
        tag("collab-found-kitchen").assertIsEnabled()
    }

    /** The heading begins a part of the form: apart from what is above it, and not tight on its own text. */
    @Test
    fun theHeadingHasRoomAboveAndBelow() {
        field()
        val heading = compose.onNodeWithText("Collaborators").getUnclippedBoundsInRoot()
        val help = compose.onNodeWithText("Each channel gets an invitation", substring = true).getUnclippedBoundsInRoot()
        val above = heading.top - tag("collaborators-field").getUnclippedBoundsInRoot().top
        assertTrue("$above above", above >= FanousTokens.Spacing.md)
        assertTrue("${help.top - heading.bottom} below", help.top - heading.bottom >= FanousTokens.Spacing.xs)
    }

    @Test
    fun nobodyFoundAndAFailedSearchAreSaid() {
        repo.found = emptyList()
        field()
        type("zz")
        compose.onNodeWithText("No channel found. Check the spelling, or try the @handle.").assertExists()
        repo.refusal = CoreError.Unavailable("x")
        type("z")
        compose.onNodeWithText("Couldn’t search. Check your connection.").assertExists()
    }

    /** Names and titles stand between direction marks, which nobody reads. */
    private fun says(text: String) = SemanticsMatcher("says $text") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { line -> line.text.filterNot { it in MARKS } == text }
    }

    private val saved = CollaboratorsInput.of(
        Collaborators(
            "r1",
            3,
            listOf(
                invited(CollabFixture.nur, CollaborationState.ACCEPTED),
                invited(CollabFixture.seerah, CollaborationState.WAITING),
                invited(CollabFixture.kitchen, CollaborationState.DECLINED)
            )
        )
    )

    @Test
    fun onlyAnAcceptedChannelIsAskedAboutBeforeItIsRemoved() {
        field(saved)
        tag("collab-menu-nur").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.onNode(says("Remove Nur Channel from this video?")).assertExists()
        assertEquals(listOf("nur", "seerah", "kitchen"), order)
        compose.onNodeWithText("Remove").performClick()
        assertEquals(listOf("seerah", "kitchen"), order)
        tag("collab-menu-seerah").performClick()
        compose.onNodeWithText("Cancel invitation").performClick()
        assertEquals(listOf("kitchen"), order)
    }

    @Test
    fun theLinkOfAWaitingInvitationIsCopied() {
        field(saved)
        tag("collab-menu-seerah").performClick()
        compose.onNodeWithText("Copy invitation link").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Invitation link copied").assertExists()
        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        assertEquals("https://videos.example.org/studio/collaborations/i-seerah", clipboard.primaryClip?.getItemAt(0)?.text)
    }

    @Test
    fun channelsAreMovedFromTheMenuByActionsAndByDragging() {
        field(saved)
        tag("collab-menu-nur").performClick()
        compose.onNodeWithText("Move down").performClick()
        assertEquals(listOf("seerah", "nur", "kitchen"), order)
        val actions = tag("collab-drag-nur").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Move up", "Move down"), actions.map { it.label })
        compose.runOnIdle { actions.first().action() }
        assertEquals(listOf("nur", "seerah", "kitchen"), order)
        tag("collab-drag-nur").performTouchInput {
            down(center)
            repeat(12) { moveBy(Offset(0f, 20f)) }
            up()
        }
        assertEquals("nur", order.last())
    }

    @Test
    fun aFullListSaysHowManyAndInvitesNobodyAgain() {
        field(saved.add(CollabFixture.recitations))
        assertTrue(isThere("collab-full") && !isThere("collab-search"))
        tag("collab-count").assertTextEquals("3 of 3")
        tag("collab-again-kitchen").assertIsNotEnabled()
        tag("collab-menu-recitations").performClick()
        compose.onNodeWithText("Remove").performClick()
        tag("collab-again-kitchen").performClick()
        assertEquals(RowState.NEW, input.rows.last().state)
    }

    @Test
    fun aVideoMadeForKidsSaysHowItsChannelsAreShown() {
        field(saved, madeForKids = true)
        tag("collab-kids").assertExists()
    }

    private val numbersOf = mutableListOf<String>()

    private fun list(vararg items: Collaboration): CollaborationsViewModel {
        repo.collaborations = items.toList()
        val model = CollaborationsViewModel(repo, "nur")
        model.refresh()
        compose.setContent {
            AunTheme {
                val state by model.state.collectAsState()
                CollaborationsScreen(
                    state,
                    CollaborationsActions(
                        model::show,
                        model::load,
                        model::loadMore,
                        model::open,
                        model::close,
                        model::accept,
                        model::decline,
                        model::leave,
                        onAnalytics = { numbersOf += it.id }
                    ),
                    player = { _, _ -> }
                )
            }
        }
        compose.waitForIdle()
        return model
    }

    @Test
    fun anInvitationIsWatchedThenAcceptedOrDeclined() {
        list(collaboration("i1"), collaboration("i2", from = CollabFixture.seerah))
        tag("collab-open-i1").performClick()
        tag("collab-preview").assertExists()
        assertTrue("preview i1" in repo.log)
        compose.onAllNodes(hasTestTag("collab-accept-i1"))[1].performClick()
        compose.waitForIdle()
        compose.onNode(says("Your channel is now named on “Introduction to Tafsir”.")).assertExists()
        assertTrue(!isThere("collaboration-i1"))
        tag("collab-decline-i2").performScrollTo().performClick()
        tag("collab-refuse").performClick()
        tag("collab-decline-confirm").performClick()
        compose.waitForIdle()
        assertTrue("decline i2 refuse" in repo.log)
        tag("collab-empty").assertExists()
    }

    @Test
    fun aJoinedVideoOpensItsNumbersOnlyWhereTheyAreShared() {
        val stream = CollabFixture.item("s1", "Evening lesson", "درس المساء").copy(isRecording = true)
        val model = list(
            collaboration("yes", CollaborationState.ACCEPTED, analytics = true),
            collaboration("no", CollaborationState.ACCEPTED),
            collaboration("recording", CollaborationState.ACCEPTED, item = stream, analytics = true),
            collaboration("editor", CollaborationState.ACCEPTED, canAnswer = false, analytics = true)
        )
        model.show(CollaborationsView.JOINED)
        compose.waitForIdle()
        for (id in listOf("no", "recording", "editor")) assertTrue(id, !isThere("collab-numbers-$id"))
        tag("collab-numbers-yes").performScrollTo().performClick()
        assertEquals(listOf("yes"), numbersOf)
    }

    @Test
    fun someoneWhoMayNotAnswerSeesWhoCan() {
        list(collaboration("i1", canAnswer = false))
        assertTrue(!isThere("collab-accept-i1"))
        compose.onNodeWithText("Only the owner and admins of this channel can answer.").assertExists()
    }

    @Test
    fun aVideoHeldByReviewCanOnlyBeDeclined() {
        list(collaboration("i1", item = null))
        compose.onNodeWithText("This video can’t be shown at the moment.").assertExists()
        assertTrue(!isThere("collab-open-i1"))
        tag("collab-accept-i1").assertIsNotEnabled()
        tag("collab-decline-i1").assertIsEnabled()
    }

    @Test
    fun leavingAsksFirst() {
        list(collaboration("j1", CollaborationState.ACCEPTED))
        tag("collab-view-joined").performClick()
        compose.waitForIdle()
        tag("collab-leave-j1").performClick()
        compose.onNodeWithText("Leave this video?").assertExists()
        assertTrue(repo.log.none { it.startsWith("leave") })
        compose.onAllNodes(hasText("Leave")).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
        assertTrue("leave j1" in repo.log)
    }

    private companion object {
        val MARKS = setOf('\u2066', '\u2067', '\u2068', '\u2069', '\u200E', '\u200F')
    }
}
