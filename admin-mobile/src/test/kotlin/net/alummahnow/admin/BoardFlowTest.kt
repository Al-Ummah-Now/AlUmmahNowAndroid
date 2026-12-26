package net.alummahnow.admin

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import net.alummahnow.admin.media.LocalReviewPlayerFactory
import net.alummahnow.admin.ui.AdminApp
import net.alummahnow.admin.ui.OpenTarget
import net.alummahnow.admin.widgets.AdminPagePath
import net.alummahnow.admin.widgets.AdminTap
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import net.alummahnow.core.bridge.admin.CaptureEvent
import net.alummahnow.core.bridge.admin.FixtureReviewService
import net.alummahnow.core.bridge.admin.ReviewError
import net.alummahnow.core.bridge.admin.StaffProfile
import net.alummahnow.feature.passkey.LocalPasskeyAuthenticator
import net.alummahnow.fixtures.PausedPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowNetworkCapabilities

/** The whole Admin app over the made-up site: from sign-in to an answer the server has taken. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class BoardFlowTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = SampleServer(NOON)
    private val fixture = FixtureReviewService()
    private val session = FakeSession()
    private val browser = mutableListOf<String>()
    private val redirects = MutableSharedFlow<String>(extraBufferCapacity = 1)
    private val targets = MutableStateFlow<OpenTarget?>(null)
    private val captures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val players = mutableListOf<PausedPlayer>()
    private val admin = StaffProfile("fx-reviewer", "Yusuf Haddad", listOf("super_admin"))
    private val review = StaffReview(fixture) { admin }
    private val services = FakeServices(context, fixture, session, board = server.services, review = review)

    @Before fun setUp() {
        AunLog.enabled = false
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp")
        val network = context.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(network).setNetworkCapabilities(network.activeNetwork, caps)
    }

    private fun launch() = compose.setContent {
        CompositionLocalProvider(
            LocalPasskeyAuthenticator provides { FakePasskeys() },
            LocalReviewPlayerFactory provides { _, _ -> PausedPlayer("demo-6", durationMs = 312_000).also(players::add) }
        ) {
            AdminApp(
                services = services,
                redirects = redirects,
                openTargets = targets,
                captures = captures,
                deviceSecure = { true },
                openInBrowser = { browser.add(it) },
                requestUnlock = { services.lock.unlocked() },
                onLanguageChanged = {},
                clock = { NOON }
            )
        }
    }

    private fun waitFor(tag: String) = compose.waitUntil(WAIT) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForText(text: String) =
        compose.waitUntil(WAIT) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(tag: String) {
        waitFor(tag)
        compose.onNodeWithTag(tag).performClick()
    }

    private fun openReport() {
        launch()
        tap("section-decisions")
        tap("decision-reports-comment-1")
        waitFor("answer-take_down")
    }

    @Test fun `taking something down asks first and closes once the server has it`() {
        openReport()
        tap("answer-take_down")
        waitFor("answer-sheet")
        assertTrue("nothing is sent before the question is answered", server.asked.none { it.startsWith("decide") })
        tap("sheet-send")
        compose.waitUntil(WAIT) { "decide reports-comment-1 TAKE_DOWN" in server.asked }
        compose.waitUntil(WAIT) { compose.onAllNodesWithTag("page-decision").fetchSemanticsNodes().isEmpty() }
        assertTrue(compose.onAllNodesWithTag("decision-reports-comment-1").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `a kids video is watched from the moment a reason names, and a screenshot closes it`() {
        launch()
        tap("section-decisions")
        tap("decision-kids-1")
        waitFor("decision-video")
        assertTrue("nothing is asked for before somebody watches", server.asked.none { it.startsWith("video") })
        waitFor("play-from-74")
        compose.onNodeWithTag("play-from-74").performScrollTo().performClick()
        waitFor("decision-player")
        assertEquals(listOf(74_000L), players.map { it.lastSeekMs })
        compose.onNodeWithTag("play-from-131").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(131_000L), players.map { it.lastSeekMs })
        assertEquals("the open video only moves", 1, server.asked.count { it == "video kids-1" })
        captures.tryEmit(Unit)
        waitFor("decision-video")
        assertTrue(compose.onAllNodesWithTag("decision-player").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `a copy that does not play gives way to the next, and the page says when none is left`() {
        server.addresses = listOf("https://a.example/1", "https://b.example/2")
        launch()
        tap("section-decisions")
        tap("decision-kids-1")
        tap("decision-video")
        waitFor("decision-player")
        players.single().fail()
        compose.waitForIdle()
        assertEquals(listOf("https://a.example/1", "https://b.example/2"), players.single().loaded)
        compose.onNodeWithTag("decision-player").assertIsDisplayed()
        players.single().fail()
        waitForText(context.getString(R.string.board_video_failed))
    }

    @Test fun `a video that needs nobody is found, its flags are answered and that is taken back`() {
        launch()
        tap("section-decisions")
        waitFor("chips")
        compose.onNodeWithTag("chips").performScrollToNode(hasTestTag("chip-videos"))
        tap("chip-videos")
        waitFor("reviews-shadow")
        compose.onNodeWithTag("reviews-shadow").performScrollTo().performClick()
        tap("row-fx-recorded")
        waitFor("answers-all-wrong")
        compose.onNodeWithTag("answers-all-wrong").performScrollTo().performClick()
        waitForText("3 marked wrong.")
        compose.onNodeWithText("Undo").performClick()
        waitForText("Answers taken back.")
        waitForText("0 right, 1 wrong, 3 not answered")
        tap("back")
        waitFor("page-reviews")
    }

    @Test fun `a refused answer stays on the page and says why`() {
        server.refusals += CoreError.Http(403)
        openReport()
        tap("answer-leave_up")
        waitFor("refused")
        compose.onNodeWithTag("page-decision").assertIsDisplayed()
        assertFalse("reports-comment-1" in server.gone)
    }

    @Test fun `alerts are turned off and on again for this device`() {
        services.pushDevice.isConfigured = true
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        launch()
        compose.waitUntil(WAIT) { fixture.registeredInstalls.isNotEmpty() }
        tap("settings")
        tap("settings-alerts")
        waitFor("alert-device")
        compose.onNodeWithTag("alert-device").assertIsOn().performClick()
        compose.waitUntil(WAIT) { fixture.registeredInstalls.isEmpty() }
        compose.waitUntil(WAIT) { services.prefs.alertsOff }
        compose.onNodeWithTag("alert-device").assertIsOff().performClick()
        compose.waitUntil(WAIT) { fixture.registeredInstalls.values.toList() == listOf("token-1") }
        compose.waitForIdle()
        compose.onNodeWithTag("alert-device").assertIsOn()
    }

    @Test fun `a reply cannot be sent empty`() {
        launch()
        tap("section-decisions")
        waitFor("chips")
        compose.onNodeWithTag("chips").performScrollToNode(hasTestTag("chip-messages"))
        tap("chip-messages")
        tap("decision-messages-1")
        tap("answer-reply")
        waitFor("sheet-send")
        compose.onNodeWithTag("sheet-send").assertIsNotEnabled()
        compose.onNodeWithTag("sheet-text").performTextInput("Use the other way to sign in.")
        tap("sheet-send")
        compose.waitUntil(WAIT) { "decide messages-1 REPLY Use the other way to sign in." in server.asked }
    }

    @Test fun `an email that failed is sent again from the message's page`() {
        server.isUnsent = true
        launch()
        tap("section-decisions")
        waitFor("chips")
        compose.onNodeWithTag("chips").performScrollToNode(hasTestTag("chip-messages"))
        tap("chip-messages")
        waitFor("decision-messages-1")
        compose.onNodeWithTag("unsent", useUnmergedTree = true).assertExists()
        tap("decision-messages-1")
        tap("answer-send_again")
        compose.waitUntil(WAIT) { "decide messages-1 SEND_AGAIN" in server.asked }
        compose.waitUntil(WAIT) { compose.onAllNodesWithTag("decision-unsent").fetchSemanticsNodes().isEmpty() }
        waitFor("page-decision")
    }

    @Test fun `an answer that needs a new sign-in goes on by itself after it`() {
        server.refusals += ReviewError.StepUpRequired()
        openReport()
        tap("answer-leave_up")
        compose.waitUntil(WAIT) { browser.size == 1 }
        assertEquals(listOf(900), session.stepUps)
        redirects.tryEmit("alummahnow-admin://auth/callback?code=c&state=s")
        compose.waitUntil(WAIT) { "reports-comment-1" in server.gone }
        assertEquals(2, server.asked.count { it.startsWith("decide") })
    }

    @Test fun `a notification opens the video's review, and a screenshot names it`() {
        launch()
        waitFor("page-overview")
        targets.value = OpenTarget.Review("fx-appeal", claim = true)
        waitFor("page-review")
        compose.waitUntil(WAIT) { fixture.claims.contains("fx-appeal") }
        captures.tryEmit(Unit)
        compose.waitUntil(WAIT) { fixture.captures == listOf(CaptureEvent.SCREENSHOT) }
        assertTrue(targets.value == null)
    }

    @Test fun `a widget opens its own page with its own period`() {
        launch()
        waitFor("page-overview")
        targets.value = OpenTarget.Page(AdminTap(AdminPagePath.Figures(AdminFigure.VISITS), 7))
        compose.waitUntil(WAIT) { "figures VISITS 7" in server.asked }
        targets.value = OpenTarget.Page(AdminTap(AdminPagePath.Waiting(AdminWaitingKind.REPORTS)))
        waitFor("page-decisions")
        targets.value = OpenTarget.Page(AdminTap(AdminPagePath.Overview))
        waitFor("page-overview")
        assertTrue(targets.value == null)
    }

    @Test fun `a widget tapped on a locked device opens its page after the unlock`() {
        services.lock.lockNow()
        targets.value = OpenTarget.Page(AdminTap(AdminPagePath.Figures(AdminFigure.COSTS)))
        launch()
        waitFor("unlock")
        assertTrue("nothing is read while it is locked", server.asked.none { "COSTS" in it })
        tap("unlock")
        compose.waitUntil(WAIT) { server.asked.any { it.startsWith("figures COSTS") } }
    }

    @Test fun `a video approved in the board goes back to the list`() {
        launch()
        waitFor("page-overview")
        targets.value = OpenTarget.Review("fx-risk", claim = false)
        waitFor("approve")
        compose.waitUntil(WAIT) { fixture.claims.contains("fx-risk") }
        server.asked.clear()
        tap("approve")
        waitFor("page-decisions")
        compose.waitUntil(WAIT) { "list VIDEOS" in server.asked && "overview en" in server.asked }
    }

    @Test fun `a sign-in the server no longer takes ends the session and says so`() {
        launch()
        waitFor("page-overview")
        server.failure = CoreError.NotSignedIn()
        tap("section-people")
        waitFor("sign-in")
        assertTrue(session.signedOut)
        waitForText(context.getString(R.string.board_sign_in_expired))
        assertTrue("no name of the site's people is left", compose.onAllNodesWithTag("page-people").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `an account that needs a passkey is told so, and goes on after signing in with it`() {
        review.me = { throw ReviewError.PasskeyRequired() }
        launch()
        waitFor("needs-passkey")
        review.me = { admin }
        tap("passkey-sign-in")
        waitFor("page-overview")
    }

    @Test fun `the next account starts with nothing of the one before`() {
        launch()
        tap("section-people")
        waitFor("person-p-1")
        tap("settings")
        waitFor("settings-device")
        compose.onNodeWithTag("settings-device").performScrollTo().performClick()
        waitFor("sign-out")
        compose.onNodeWithTag("sign-out").performScrollTo().performClick()
        waitFor("signin-passkey")
        server.failure = CoreError.Http(500)
        tap("signin-passkey")
        // Signing out locks the app too.
        tap("unlock")
        waitFor("page-overview")
        compose.onNodeWithTag("section-people").performClick()
        waitFor("page-people")
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("person-p-1").fetchSemanticsNodes().isEmpty())
    }

    private companion object {
        const val WAIT = 5_000L
    }
}
