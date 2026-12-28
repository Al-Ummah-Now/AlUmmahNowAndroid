package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.notifications.NotificationsSheet
import net.alummahnow.fixtures.FakeViewerRepository
import net.alummahnow.player.WatchedThisSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The channels of one video, in the viewer app's own shell: what they say, where they lead, and what they save. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerCollaborationsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val account = FakeViewerRepository()

    /** It outlives a test, and orders "Up next" of the tests after this one. */
    @After
    fun forgetWatched() = WatchedThisSession.clear()

    private fun open(main: VideoSummary, vararg subscribedTo: String, language: String = "en-ldltr"): CreditViewer {
        RuntimeEnvironment.setQualifiers("$language-w411dp-h891dp-port-xxhdpi")
        val viewer = CreditViewer(account, *subscribedTo)
        val arabic = language.startsWith("ar")
        compose.setContent {
            AunTheme { DiscoveryFrameShell(CreditCatalog(main, arabic), Routes.watch(main.id), arabic, viewer) }
        }
        return viewer
    }

    private fun wait(matcher: SemanticsMatcher) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitGone(tag: String) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
    }

    private fun button(text: String) = wait(hasText(text) and hasAnyAncestor(hasTestTag("watch-credit-subscribe")))

    private fun openSheet() {
        wait(hasTestTag("watch-credit-subscribe"))
        compose.onNodeWithTag("watch-credit-subscribe").performClick()
        wait(hasTestTag("credit-sheet"))
    }

    @Test
    fun `the watch page names the owner and the other channel, and a screen reader hears both`() {
        open(CreditFixture.two)
        wait(hasTestTag("watch-credit-names"))
        val both = "${AunFormat.isolate("Majalis An-Nur")} and ${AunFormat.isolate("Bayan")}"
        compose.onNode(hasTestTag("watch-credit-names") and hasContentDescription(both)).assertExists()
        compose.onNodeWithTag("watch-channel").assertDoesNotExist()
    }

    @Test
    fun `the page's button says Subscribed only with every channel subscribed to`() {
        val viewer = open(CreditFixture.two, CreditFixture.nur.id)
        button("Subscribe")
        openSheet()
        compose.onNodeWithTag("credit-subscribe-c-bayan").performClick()
        wait(hasTestTag("credit-subscribe-c-bayan") and hasContentDescription("Subscribed to", substring = true))
        assertEquals(setOf("c-nur", "c-bayan"), viewer.channels)
        assertEquals(listOf("subscribe:true"), account.calls.filter { it.startsWith("subscribe") })
        button("Subscribed")
    }

    @Test
    fun `leaving one channel is asked first and leaves the others alone`() {
        val viewer = open(CreditFixture.two, CreditFixture.nur.id, CreditFixture.bayan.id)
        button("Subscribed")
        openSheet()
        compose.onNodeWithTag("credit-subscribe-c-nur").performClick()
        wait(hasTestTag("confirm-ok"))
        assertEquals("nothing before the answer", setOf("c-nur", "c-bayan"), viewer.channels)
        compose.onNodeWithTag("confirm-ok").performClick()
        compose.waitUntil(TIMEOUT_MS) { viewer.channels == setOf("c-bayan") }
        button("Subscribe")
    }

    @Test
    fun `a name in the list opens that channel's page`() {
        open(CreditFixture.two)
        openSheet()
        compose.onNode(hasText("Bayan") and hasAnyAncestor(hasTestTag("credit-channel-c-bayan"))).performClick()
        wait(hasText("Collaborations"))
        waitGone("credit-sheet")
    }

    @Test
    fun `a video made for kids lists its channels without buttons, counts or links`() {
        open(CreditFixture.kids)
        wait(hasTestTag("watch-credit-names"))
        compose.onNodeWithTag("watch-credit-subscribe").assertDoesNotExist()
        compose.onNodeWithTag("watch-credit-names").performClick()
        wait(hasTestTag("credit-channel-c-bayan"))
        compose.onNodeWithTag("credit-subscribe-c-bayan").assertDoesNotExist()
        val inSheet = hasAnyAncestor(hasTestTag("credit-sheet"))
        compose.onAllNodes(hasText("subscriber", substring = true) and inSheet, useUnmergedTree = true).assertCountEquals(0)
        compose.onNode(hasText("Bayan") and inSheet).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("credit-sheet").assertExists()
    }

    @Test
    fun `the viewer's own channel has a word in place of the button`() {
        account.ownChannels = setOf(CreditFixture.bayan.id)
        open(CreditFixture.two, CreditFixture.nur.id)
        button("Subscribed")
        openSheet()
        compose.onNodeWithTag("credit-subscribe-c-bayan").assertDoesNotExist()
        compose.onNode(hasText("Your channel") and hasAnyAncestor(hasTestTag("credit-channel-c-bayan"))).assertExists()
    }

    @Test
    fun `Arabic joins the second name to its letter, and spaces it from a Latin one`() {
        open(CreditFixture.two, language = "ar-ldrtl")
        wait(hasTestTag("watch-credit-names"))
        val spoken = "${AunFormat.isolate("مجالس النور")} و${AunFormat.isolate("بيان")}"
        compose.onNode(hasTestTag("watch-credit-names") and hasContentDescription(spoken)).assertExists()
    }

    @Test
    fun `a video of one channel keeps its row and shows nothing new`() {
        open(CreditFixture.plain)
        wait(hasTestTag("watch-channel"))
        compose.onNodeWithTag("watch-credit").assertDoesNotExist()
        compose.onNodeWithTag("watch-credit-subscribe").assertDoesNotExist()
    }

    private fun notifications(repository: CollabNotifications) {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xxhdpi")
        compose.setContent {
            AunTheme { NotificationsSheet(repository, true, onBadgeChange = {}, onOpenAction = { _, _ -> }, onDismiss = {}) }
        }
        wait(hasTestTag("notification-n-Invited"))
        compose.waitForIdle()
    }

    @Test
    fun `an invitation's notice says who, which channel and which video`() {
        notifications(CollabNotifications(NOTICES.take(1)))
        val text = "${AunFormat.isolate("Majalis An-Nur")} invited ${AunFormat.isolate("Bayan")} to collaborate"
        compose.onNodeWithTag("notification-n-Invited", useUnmergedTree = true).assertExists()
        wait(hasText(text, substring = true))
    }

    @Test
    fun `the notices' switch saves, and goes back with a word when the save fails`() {
        val server = CollabNotifications(NOTICES.take(1))
        notifications(server)
        val switch = compose.onNodeWithTag("notifications-collaborations")
        switch.performScrollTo().assertIsOn().performClick()
        switch.assertIsOff()
        compose.waitUntil(TIMEOUT_MS) { server.saved.settings["collaborations"] == false }
        server.isSaveRefused = true
        switch.performClick()
        wait(hasTestTag("notifications-setting-failed"))
        switch.assertIsOff()
        assertFalse(server.saved.isOn("collaborations"))
    }

    @Test
    fun `a server that does not offer the choice shows no switch`() {
        notifications(CollabNotifications(NOTICES.take(1), offered = false))
        compose.onNodeWithTag("notifications-collaborations").assertDoesNotExist()
        compose.onNodeWithTag("quiet-hours-switch").performScrollTo().assertExists()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
