package net.alummahnow.studio

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.Visibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A real file over a slow line that breaks, to QA, in real time: slow-upload.yml, started by hand. The workflow signs in
 * with [PlayFgsDemoTest.signIn], runs [start], leaves the app alone (screen off, app killed, no internet for a while),
 * then runs [done] and [PlayFgsDemoTest.cleanUp]. Skipped unless `-e slowUpload true` is passed.
 */
@RunWith(AndroidJUnit4::class)
class SlowUploadQaTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val args = InstrumentationRegistry.getArguments()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val app get() = compose.activity.application as StudioApplication
    private val item: UploadItem? get() = app.container.uploads.items.value.firstOrNull { it.title == TITLE }

    @Before
    fun onlyWhenAsked() = assumeTrue("not the slow-line run", args.getString("slowUpload") == "true")

    @Test
    fun start() {
        openUploads()
        val clip = File(app.filesDir, "slow-upload.mp4")
        val channel = app.container.session.active.value!!.activeChannelId!!
        runBlocking {
            app.container.uploads.enqueue(
                listOf(UploadDraft(clip.absolutePath, clip.name, clip.length(), "video/mp4", TITLE, "", channel, Visibility.PRIVATE))
            )
        }
        // "Slow" shows after about a minute.
        val until = System.currentTimeMillis() + SLOW_WAIT_MS
        while (System.currentTimeMillis() < until && item?.slow != true) step()
        val now = requireNotNull(item)
        AunLog.i("upload", "slow line", "phase" to now.phase, "saved" to now.sentBytes, "slow" to now.slow, "left" to now.secondsLeft)
        show(now, "started")
        assertEquals("it failed: ${now.error}", false, now.isFinished)
    }

    @Test
    fun done() {
        openUploads()
        val until = System.currentTimeMillis() + END_WAIT_MS
        while (System.currentTimeMillis() < until && item?.isFinished != true) step()
        val now = requireNotNull(item)
        show(now, "done")
        assertEquals("it failed: ${now.error}", UploadPhase.DONE, now.phase)
        val id = now.videoId
        assertNotNull(id)
        assertEquals(TITLE, runBlocking { app.container.repository.video(id!!) }.title)
    }

    private fun openUploads() {
        compose.waitUntil(SCREEN_MS) { has("tab-create") && app.container.session.active.value?.activeChannelId != null }
        compose.onNodeWithTag("tab-create").performClick()
        compose.waitUntil(SCREEN_MS) { has("create-upload") || has("upload-pick") }
        if (has("create-upload")) compose.onNodeWithTag("create-upload").performClick()
        compose.waitUntil(SCREEN_MS) { has("upload-pick") }
    }

    private fun show(item: UploadItem, name: String) {
        runCatching { compose.onNodeWithTag("upload-item-${item.id}").performScrollTo() }
        step()
        device.takeScreenshot(File("/sdcard/Download", "slow-upload-$name.png"))
    }

    private fun step() {
        compose.waitForIdle()
        Thread.sleep(STEP_MS)
        compose.mainClock.advanceTimeBy(STEP_MS)
    }

    private fun has(tag: String): Boolean = runCatching {
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag)).fetchSemanticsNodes().isNotEmpty()
    }.getOrDefault(false)

    private companion object {
        /** The title [PlayFgsDemoTest.cleanUp] deletes. */
        const val TITLE = "QA Video sample"
        const val SCREEN_MS = 120_000L
        const val SLOW_WAIT_MS = 180_000L
        const val END_WAIT_MS = 120_000L
        const val STEP_MS = 1_000L
    }
}
