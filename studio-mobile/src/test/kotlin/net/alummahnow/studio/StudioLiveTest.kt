package net.alummahnow.studio

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.studio.LiveStreamStatus
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioLiveStream
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.studio.live.LiveSession
import net.alummahnow.feature.studio.live.LiveStep
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Create and the live pages in the whole Studio shell, with the real [LiveSession] of a device whose camera is not allowed. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "en-ldltr-w411dp-h891dp-port-mdpi")
class StudioLiveTest {
    @get:Rule val compose: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule<ComponentActivity>()

    private val base: File = Files.createTempDirectory("aun-studio-live").toFile()
    private val repo = FakeStudioRepository(StudioChannel("ca", "Channel A", handle = "a")).apply {
        featuresResult = UserFeatures(setOf(UserFeatures.UPLOAD, UserFeatures.LIVE))
    }
    private val session = FakeSession("a", "b")
    private val other = FakeStudioRepository(StudioChannel("cb", "Channel B"))
    private val streams = FakeLiveStreams(
        listOf(
            StudioLiveStream("planned", "Friday khutbah", LiveStreamStatus.SCHEDULED),
            StudioLiveStream("on", "Evening adhkar", LiveStreamStatus.LIVE),
            StudioLiveStream("over", "Morning adhkar", LiveStreamStatus.ENDED)
        )
    )
    private val opened = mutableListOf<String>()
    private lateinit var container: FakeContainer
    private lateinit var live: LiveSession

    @Before fun start() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-mdpi")
        container = FakeContainer(base, session, mapOf("a" to repo, "b" to other))
        live = LiveSession.create(RuntimeEnvironment.getApplication(), container.appScope) { streams }
        container.live = live
        container.liveRepository = streams
    }

    @After fun stop() {
        container.appScope.cancel()
        base.deleteRecursively()
    }

    private val links = MutableSharedFlow<String>(replay = 1)

    /** A tap on a notification: before [show] it is the tap that starts the app. */
    private fun tapNotification(path: String, key: String = "reviewApproved") {
        links.tryEmit(studioNotificationTarget("https://${BuildConfig.WEB_HOST}/en$path", key))
    }

    private fun show(until: String = "tab-create") {
        compose.setContent { AunTheme { StudioApp(container, emptyFlow(), openInBrowser = { opened.add(it) }, links = links) } }
        waitFor(until)
    }

    private fun waitFor(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(tag: String) {
        waitFor(tag)
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    /** As an app that was killed on air left it. */
    private fun leaveStreamOn() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("aun_studio_live_session", Context.MODE_PRIVATE).edit()
        .putString("user", "a").putString("channel", "ca").putString("stream", "on").putString("title", "Evening adhkar")
        .putLong("startedAt", 1_000).commit()

    @Test fun `Upload opens from Create and goes back to it`() {
        show()
        tap("tab-create")
        tap("create-upload")
        waitFor("studio-back")
        compose.onAllNodes(hasTestTag("create")).assertCountEquals(0)
        tap("studio-back")
        waitFor("create")
        tap("create-upload")
        waitFor("studio-back")
        back()
        waitFor("create")
        tap("create-upload")
        tap("tab-create")
        waitFor("create")
    }

    @Test fun `without live streams Create is the upload page`() {
        repo.featuresResult = UserFeatures(setOf(UserFeatures.UPLOAD))
        show()
        tap("tab-create")
        compose.onAllNodes(hasTestTag("create")).assertCountEquals(0)
        compose.onAllNodes(hasTestTag("studio-back")).assertCountEquals(0)
    }

    @Test fun `someone who cannot upload still goes live`() {
        repo.featuresResult = UserFeatures(setOf(UserFeatures.LIVE))
        show()
        tap("tab-create")
        waitFor("create-live")
        compose.onAllNodes(hasTestTag("create-upload")).assertCountEquals(0)
    }

    @Test fun `without the camera permission nothing starts`() {
        show()
        tap("tab-create")
        tap("create-live")
        waitFor("go-live")
        compose.onNodeWithTag("live-go").assertIsNotEnabled()
        compose.runOnIdle { live.goLive() }
        assertEquals(LiveStep.SETUP, live.state.value.step)
        assertTrue(streams.log.isEmpty())
        tap("live-close")
        waitFor("create")
        assertEquals(LiveStep.CLOSED, live.state.value.step)
    }

    @Test fun `a planned stream opens with its title`() {
        show()
        tap("tab-create")
        tap("live-stream-planned")
        tap("live-stream-device")
        waitFor("go-live")
        assertEquals("planned", live.state.value.streamId)
        assertEquals("Friday khutbah", live.state.value.draft.title)
    }

    @Test fun `the Terms come before a new stream`() {
        repo.termsAccepted = false
        show()
        tap("tab-create")
        tap("create-live")
        waitFor("creator-terms-gate")
        compose.onAllNodes(hasTestTag("go-live")).assertCountEquals(0)
        tap("live-terms-close")
        waitFor("create")
        tap("create-encoder")
        waitFor("creator-terms-gate")
        tap("creator-terms-checkbox")
        tap("creator-terms-agree")
        waitFor("live-encoder")
    }

    @Test fun `a stream sent by an encoder opens its own page, one that is over opens on the web`() {
        show()
        tap("tab-create")
        tap("live-stream-on")
        waitFor("encoder-end")
        tap("encoder-close")
        waitFor("create")
        tap("live-stream-over")
        assertEquals(listOf("https://${BuildConfig.WEB_HOST}/en/live/over"), opened)
    }

    @Test fun `each visit to the encoder page starts with a new stream`() {
        show()
        tap("tab-create")
        tap("live-stream-on")
        waitFor("encoder-end")
        tap("encoder-close")
        tap("create-encoder")
        waitFor("encoder-create")
    }

    @Test fun `a stream left on by a killed app asks, and a banner leads back to it`() {
        leaveStreamOn()
        show(until = "live-left-over")
        assertEquals(LiveStep.LEFT_OVER, live.state.value.step)
        back()
        waitFor("live-banner")
        tap("tab-content")
        tap("live-banner-return")
        waitFor("live-left-over")
        tap("live-end-confirm")
        waitFor("live-ended")
        assertEquals(listOf("end on"), streams.log)
    }

    @Test fun `signing out ends the stream first`() {
        leaveStreamOn()
        show(until = "live-left-over")
        back()
        waitFor("live-banner")
        tap("account-button")
        tap("sign-out-a")
        tap("confirm-ok")
        compose.waitUntil(TIMEOUT_MS) { "a" in container.forgotten }
        assertEquals(listOf("end on"), streams.log)
        assertEquals(LiveStep.CLOSED, live.state.value.step)
    }

    @Test fun `a notification that starts Studio opens its live stream`() {
        tapNotification("/studio/ca/content/live/on")
        show(until = "encoder-end")
        assertTrue(opened.isEmpty())
        tap("encoder-close")
        waitFor("create")
    }

    @Test fun `a notification of a planned stream opens its choices once`() {
        show()
        tapNotification("/studio/ca/content/live/planned")
        tap("live-stream-device")
        waitFor("go-live")
        assertEquals("planned", live.state.value.streamId)
        tap("live-close")
        waitFor("create")
        compose.onAllNodes(hasTestTag("live-stream-device")).assertCountEquals(0)
    }

    @Test fun `the stream of another channel opens in that channel`() {
        repo.joined += StudioChannel("cc", "Channel C", handle = "c")
        tapNotification("/studio/cc/content/live/on")
        show(until = "encoder-end")
        assertTrue(opened.isEmpty())
    }

    @Test fun `a stream that is over, gone or not this person's opens its page on the website`() {
        show()
        val paths = listOf("/studio/ca/content/live/over", "/studio/ca/content/live/gone", "/studio/unknown/content/live/on")
        paths.forEachIndexed { index, path ->
            tapNotification(path)
            compose.waitUntil(TIMEOUT_MS) { opened.size == index + 1 }
        }
        assertEquals(paths.map { "https://${BuildConfig.WEB_HOST}/en$it" }, opened)
    }

    @Test fun `without live streams a stream's notification opens the website`() {
        repo.featuresResult = UserFeatures(setOf(UserFeatures.UPLOAD))
        tapNotification("/studio/ca/content/live/on")
        show()
        compose.waitUntil(TIMEOUT_MS) { opened.isNotEmpty() }
        assertEquals(listOf("https://${BuildConfig.WEB_HOST}/en/studio/ca/content/live/on"), opened)
    }

    @Test fun `the result of an upload opens the video's editor in its channel`() {
        repo.joined += StudioChannel("cc", "Channel C", handle = "c")
        repo.videos = listOf(StudioVideo("v1", "Friday khutbah", channelId = "cc"))
        tapNotification("/video/v1", key = "uploadReady")
        show(until = "edit-title")
        assertTrue(opened.isEmpty())
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
