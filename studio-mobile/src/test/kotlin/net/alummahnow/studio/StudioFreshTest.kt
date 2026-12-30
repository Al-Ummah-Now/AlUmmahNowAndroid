package net.alummahnow.studio

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.notifications.NotificationEntry
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.ContentCounts
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.theme.AunTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** The first private video of a new channel, in the whole Studio shell: it is there from the moment its upload exists. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "en-ldltr-w411dp-h2400dp-port-mdpi")
class StudioFreshTest {
    @get:Rule val compose: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule<ComponentActivity>()

    private val base = Files.createTempDirectory("aun-studio").toFile()
    private val repo = FakeStudioRepository(StudioChannel("ca", "Channel A")).apply {
        answersEmpty = true
        counts = ContentCounts(needsAttention = 0, duplicates = 0, all = 0)
    }
    private val opened = mutableListOf<String>()
    private val inbox = FakeStudioNotifications().apply { items = emptyList() }
    private lateinit var container: FakeContainer

    @Before fun start() {
        container = FakeContainer(base, FakeSession("a"), mapOf("a" to repo))
        container.inboxes["a"] = inbox
    }

    @After fun stop() {
        container.appScope.cancel()
        base.deleteRecursively()
    }

    private fun show() {
        compose.setContent { AunTheme { StudioApp(container, emptyFlow(), openInBrowser = { opened.add(it) }, links = emptyFlow()) } }
        waitFor("tab-content")
    }

    private fun waitFor(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(tag: String) {
        waitFor(tag)
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun waitForCount(status: String, count: String) = compose.waitUntil(TIMEOUT_MS) {
        val tile = hasTestTag("dashboard-count-$status")
        compose.onAllNodes(tile and (hasText(count) or hasAnyDescendant(hasText(count))), useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty()
    }

    /** The server has the video from the start of its upload, as `processing`. */
    private fun serverHas(status: ContentStatus) {
        repo.videos = listOf(StudioVideo("v1", "Friday khutbah", channelId = "ca", isPublic = false, status = status))
        repo.counts = ContentCounts(
            published = if (status == ContentStatus.PUBLISHED) 1 else 0,
            processing = if (status == ContentStatus.PROCESSING) 1 else 0,
            needsAttention = 0,
            duplicates = 0,
            all = 1
        )
    }

    private fun upload(phase: UploadPhase) = compose.runOnIdle {
        container.uploads.items.value = listOf(UploadItem("q1", "Friday khutbah", phase, 100, 100, "v1", null))
    }

    @Test fun `a video uploaded after the pages were first read is there when they are opened`() {
        show()
        waitForCount("processing", "0")
        tap("tab-content")
        waitFor("content-empty")
        serverHas(ContentStatus.PROCESSING)
        tap("tab-dashboard")
        waitForCount("processing", "1")
        tap("tab-content")
        waitFor("video-v1")
        serverHas(ContentStatus.PUBLISHED)
        tap("tab-dashboard")
        waitForCount("published", "1")
        waitForCount("processing", "0")
    }

    @Test fun `an upload shows in the open list as soon as the server has its video`() {
        show()
        tap("tab-content")
        waitFor("content-empty")
        serverHas(ContentStatus.PROCESSING)
        upload(UploadPhase.UPLOADING)
        waitFor("video-v1")
    }

    @Test fun `coming back to the app reads the open page again`() {
        show()
        tap("tab-content")
        waitFor("content-empty")
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        serverHas(ContentStatus.PUBLISHED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("video-v1")
    }

    @Test fun `the open page follows a video until it is processed`() {
        serverHas(ContentStatus.PROCESSING)
        show()
        waitForCount("processing", "1")
        serverHas(ContentStatus.PUBLISHED)
        compose.waitUntil(TIMEOUT_MS) {
            ShadowLooper.idleMainLooper(20, TimeUnit.SECONDS)
            compose.mainClock.advanceTimeBy(1_000)
            compose.onAllNodes(hasTestTag("dashboard-count-published") and (hasText("1") or hasAnyDescendant(hasText("1"))), true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        waitForCount("processing", "0")
    }

    @Test fun `a bulk edit in hand outlives the pages being read again`() {
        serverHas(ContentStatus.PROCESSING)
        show()
        upload(UploadPhase.FINISHING)
        tap("tab-content")
        waitFor("video-v1")
        compose.onNodeWithTag("video-v1").performTouchInput { longClick() }
        tap("bulk-edit")
        waitFor("bulk-add-tags")
        compose.onNodeWithTag("bulk-add-tags").performTextInput("fiqh")
        val before = repo.queries.size
        upload(UploadPhase.DONE)
        compose.waitUntil(TIMEOUT_MS) {
            ShadowLooper.idleMainLooper(20, TimeUnit.SECONDS)
            compose.mainClock.advanceTimeBy(20_000)
            repo.queries.size >= before + 3
        }
        compose.onNodeWithTag("bulk-add-tags").assertTextContains("fiqh")
        compose.onNodeWithTag("bulk-apply").performClick()
        compose.waitUntil(TIMEOUT_MS) { repo.bulkEdits.isNotEmpty() }
        assertEquals(listOf("v1") to BulkChanges(addTags = listOf("fiqh")), repo.bulkEdits.single())
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag("selection-bar")).fetchSemanticsNodes().isEmpty() }
    }

    /** The server's own links: the watch page of a finished video, the site's editor of a failed one. */
    private fun bellOpensTheEditor(language: String, key: String, link: String, status: ContentStatus) {
        RuntimeEnvironment.setQualifiers(if (language == "ar") "ar-ldrtl" else "en-ldltr")
        serverHas(status)
        inbox.items = listOf(NotificationEntry("n1", "viewer", "new", key, true, 0, actionUrl = link))
        show()
        tap("studio-notifications")
        tap("notification-n1")
        waitFor("edit-title")
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun `the bell opens a finished private video in Studio`() =
        bellOpensTheEditor("en", "uploadReady", "/video/v1", ContentStatus.PUBLISHED)

    @Test fun `the bell opens a finished private video in Studio in Arabic`() =
        bellOpensTheEditor("ar", "uploadReady", "/video/v1", ContentStatus.PUBLISHED)

    @Test fun `the bell opens a failed private video in Studio`() =
        bellOpensTheEditor("en", "uploadFailed", "/video/v1/edit", ContentStatus.FAILED)

    @Test fun `the bell opens a failed private video in Studio in Arabic`() =
        bellOpensTheEditor("ar", "uploadFailed", "/video/v1/edit", ContentStatus.FAILED)

    @Test fun `without internet the bell stays in Studio`() {
        serverHas(ContentStatus.PUBLISHED)
        inbox.items = listOf(NotificationEntry("n1", "viewer", "new", "uploadReady", true, 0, actionUrl = "/video/v1"))
        show()
        repo.videoError = CoreError.Network(IOException("offline"))
        tap("studio-notifications")
        tap("notification-n1")
        val message = compose.activity.getString(DesignR.string.aun_error_network)
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasText(message)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun `a finished upload's card says how its video is doing and opens its editor`() {
        serverHas(ContentStatus.PUBLISHED)
        show()
        upload(UploadPhase.DONE)
        tap("tab-create")
        val ready = compose.activity.getString(DesignR.string.notification_uploadReady)
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasText(ready)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("upload-edit-q1").performScrollTo().performClick()
        waitFor("edit-title")
        assertEquals(emptyList<String>(), opened)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
