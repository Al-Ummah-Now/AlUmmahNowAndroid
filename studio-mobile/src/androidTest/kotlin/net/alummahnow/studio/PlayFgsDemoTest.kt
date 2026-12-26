package net.alummahnow.studio

import android.Manifest
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.ContentQuery
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.feature.studio.live.LiveStep
import net.alummahnow.testing.typePassword
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

/**
 * QA recordings for Google Play’s upload and camera/microphone foreground service declarations. Run only by
 * play-fgs-video.yml (by hand), one method per `am instrument` call so the network can be throttled between them:
 * [signIn] (not recorded: the password never shows), [recordUpload] or [recordLive], then [cleanUp].
 * Skipped unless `-e playFgsDemo true` is passed, so the PR and release emulator runs never do it.
 */
@RunWith(AndroidJUnit4::class)
class PlayFgsDemoTest {
    @get:Rule(order = 0)
    val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule(order = 1)
    val screenshotOnFailure = object : TestWatcher() {
        override fun failed(e: Throwable?, description: Description) {
            if (description.methodName == "signIn") return
            val dir = args.getString("additionalTestOutputDir") ?: OUT_DIR
            runCatching { device.takeScreenshot(File(dir, "${description.methodName}-failure.png")) }
        }
    }

    private val args = InstrumentationRegistry.getArguments()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val app get() = compose.activity.application as StudioApplication

    private fun requireDemo() = assumeTrue("not the Play FGS demo run", args.getString("playFgsDemo") == "true")

    @Test
    fun signIn() {
        requireDemo()
        val email = args.getString("qaEmail") ?: "qa-creator@delivered.resend.dev"
        val password = args.getString("qaPassword").orEmpty()
        assumeTrue("QA password not provided", password.isNotBlank())
        compose.waitUntil(LIST_TIMEOUT_MS) { has("signin-button") || has("account-button") }
        if (!has("account-button")) {
            compose.onNodeWithTag("signin-button").performClick()
            val deadline = System.currentTimeMillis() + SIGN_IN_TIMEOUT_MS
            var submitted = false
            while (System.currentTimeMillis() < deadline && !has("account-button")) {
                val prompt = CHROME_PROMPTS.firstNotNullOfOrNull { device.findObject(By.text(it)) }
                if (prompt != null) {
                    prompt.click()
                } else if (!submitted) {
                    val fields = device.findObjects(By.clazz("android.widget.EditText"))
                    if (fields.size >= 2) {
                        fields.first().text = email
                        submitted = typePassword(password)
                        if (submitted) device.findObject(By.text("Continue"))?.click() ?: device.pressEnter()
                    }
                }
                device.waitForIdle(POLL_MS)
                Thread.sleep(POLL_MS)
            }
            compose.waitUntil(LIST_TIMEOUT_MS) { has("account-button") }
        }
        pickChannel()
        runBlocking {
            val access = app.container.repository.creatorAccess()
            if (access.termsAccepted == false) access.termsVersion?.let { app.container.repository.acceptCreatorTerms(it) }
        }
        if (args.getString("liveDemo") == "true") {
            LiveDemoPlayback(app).checkChannel()
            return
        }
        // A clip an earlier, failed run left behind would show up in the recording's lists.
        removeLeftovers()
    }

    @Test
    fun recordUpload() {
        requireDemo()
        compose.waitUntil(LIST_TIMEOUT_MS) { has("account-button") }
        pickChannel()
        compose.onNodeWithTag("tab-create").performClick()
        // The upload page itself for someone who cannot go live here
        compose.waitUntil(LIST_TIMEOUT_MS) { has("create-upload") || has("upload-pick") }
        if (has("create-upload")) compose.onNodeWithTag("create-upload").performClick()
        compose.waitUntil(LIST_TIMEOUT_MS) { has("upload-pick") }
        compose.waitForIdle()

        dismissNotResponding()
        val recording = startRecording()
        try {
            pause(2_000)

            // The system file picker, then the sample clip the workflow pushed to Movies.
            compose.onNodeWithTag("upload-pick").performClick()
            val clip = By.textContains(CLIP_NAME)
            if (!device.wait(Until.hasObject(clip), 6_000)) {
                device.findObject(By.desc("Show roots"))?.click()
                device.wait(Until.findObject(By.text("Videos")), 4_000)?.click()
                device.wait(Until.hasObject(clip), 8_000)
            }
            pause(1_000)
            device.findObject(clip).click()
            compose.waitUntil(LIST_TIMEOUT_MS) { has("upload-title-0") }
            pause(1_000)

            compose.onNodeWithTag("upload-title-0").performTextClearance()
            compose.onNodeWithTag("upload-title-0").performTextInput(TITLE)
            device.pressBack() // hide the keyboard
            compose.onNodeWithTag("upload-visibility-private").performScrollTo().performClick()
            pause(800)
            // The workflow slows the emulator's upload on this line (loading the app at that speed timed out).
            AunLog.i(TAG, THROTTLE_MARK)
            Thread.sleep(THROTTLE_SETTLE_MS)
            compose.onNodeWithTag("upload-start").performScrollTo().performClick()
            compose.waitUntil(LIST_TIMEOUT_MS) { app.container.uploads.items.value.any { it.title == TITLE } }
            val id = app.container.uploads.items.value.first { it.title == TITLE }.id
            runCatching { compose.onNodeWithTag("upload-item-$id").performScrollTo() }
            pause(3_000)

            // Leave the app: the upload carries on in the dataSync foreground service, with its notification.
            device.pressHome()
            pause(1_500)
            device.openNotification()
            device.wait(Until.hasObject(By.textStartsWith("Uploading")), 5_000)
            pause(5_000)

            // Back to Studio through the notification: "Uploading…" while it runs, "Uploads finished" once done.
            val notification = device.findObject(By.textStartsWith("Uploading"))
                ?: device.findObject(By.text("Uploads finished"))
            if (notification != null) {
                notification.click()
            } else {
                device.pressBack()
                app.startActivity(launchIntent())
            }
            device.wait(Until.hasObject(By.pkg(app.packageName).depth(0)), 5_000)
            pause(1_000)
            runCatching { compose.onNodeWithTag("upload-item-$id").performScrollTo() }
            val until = System.currentTimeMillis() + DONE_WAIT_MS
            while (System.currentTimeMillis() < until && !finished(id)) pause(POLL_MS)
            pause(3_000)
        } finally {
            stopRecording(recording)
        }
        val item = app.container.uploads.items.value.first { it.title == TITLE }
        AunLog.i(TAG, "upload", "phase" to item.phase, "sent" to item.sentBytes, "total" to item.totalBytes)
    }

    @Test
    fun recordLive() {
        requireDemo()
        compose.waitUntil(LIST_TIMEOUT_MS) { has("account-button") }
        pickChannel()
        val playback = LiveDemoPlayback(app)
        playback.prepare()
        compose.waitUntil(LIST_TIMEOUT_MS) { has("tab-create") }
        dismissNotResponding()
        // Preview and the timer keep changing the accessibility tree. Wait for specific controls
        // instead of spending up to ten seconds waiting for a static window before each device action.
        val config = Configurator.getInstance()
        val idleTimeout = config.waitForIdleTimeout
        config.waitForIdleTimeout = 300
        val recording = startRecording("studio-go-live")
        AunLog.i(TAG, "recording started")
        try {
            hold(900)
            compose.onNodeWithTag("tab-create").performClick()
            compose.waitUntil(LIST_TIMEOUT_MS) { has("create-live") }
            hold(900)
            compose.onNodeWithTag("create-live").performClick()
            // The Compose test clock must advance to launch Android's permission request.
            compose.waitForIdle()
            val allow = By.res(Pattern.compile(".*:id/permission_allow_foreground_only_button"))
            // Both dialogs reuse the same button. Wait for each distinct question before touching it.
            for (question in listOf("take pictures and record video", "record audio")) {
                val prompt = By.textContains(question)
                compose.waitUntil(PERMISSION_MS) { device.hasObject(prompt) && device.hasObject(allow) }
                Thread.sleep(1_500)
                device.findObject(allow).click()
            }
            val context = instrumentation.targetContext
            compose.waitUntil(PERMISSION_MS) {
                context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
                    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
                    !device.hasObject(allow)
            }
            val state = app.container.live.state
            AunLog.i(TAG, "camera and microphone granted", "step" to state.value.step)
            compose.waitUntil(LIST_TIMEOUT_MS) { state.value.camera != null || has("live-camera-retry") }
            check(state.value.camera != null) { "Preview failed: ${state.value.problem}" }
            hold(1_300)
            AunLog.i(TAG, "preview ready")
            val title = compose.onNodeWithTag("live-title")
            title.performTextInput(LiveDemoPlayback.TITLE)
            hold(600)
            title.performImeAction()
            compose.onNode(hasAnyAncestor(hasTestTag("live-who")) and hasClickAction()).performScrollTo().performClick()
            hold(700)
            compose.onNode(hasText("Private")).performClick()
            hold(900)
            check(state.value.draft.isPrivate && state.value.draft.title == LiveDemoPlayback.TITLE)
            val go = compose.onNodeWithTag("live-go").performScrollTo()
            hold(600)
            AunLog.i(TAG, "starting stream")
            go.performClick()
            compose.waitUntil(LIST_TIMEOUT_MS) { state.value.streamId != null || state.value.problem != null }
            state.value.streamId?.let(playback::remember)
            compose.waitUntil(LIST_TIMEOUT_MS) { state.value.step == LiveStep.ON_AIR || state.value.problem != null }
            check(state.value.step == LiveStep.ON_AIR) { "Go live failed: ${state.value.problem}" }
            AunLog.i(TAG, "on air")
            val id = checkNotNull(state.value.streamId)
            runBlocking {
                // Read the baseline while the creator sees the timer advance.
                val before = async(Dispatchers.IO) { playback.beforeHome(id) }
                watchTimer(3_500)
                val last = before.await()
                showNotification()
                playback.verifyBackground(id, last)
            }
            check(state.value.step == LiveStep.ON_AIR)
            device.findObject(By.text(LiveDemoPlayback.TITLE)).click()
            check(device.wait(Until.hasObject(By.pkg(app.packageName).depth(0)), PERMISSION_MS))
            compose.waitUntil(LIST_TIMEOUT_MS) { has("live-end") }
            watchTimer(2_500)
            check(state.value.step == LiveStep.ON_AIR && state.value.streamId == id)
            compose.onNodeWithTag("live-end").performClick()
            hold(900)
            compose.onNodeWithTag("live-end-confirm").performClick()
            compose.waitUntil(LIST_TIMEOUT_MS) { has("live-ended") }
            AunLog.i(TAG, "stream ended")
            hold(2_500)
        } finally {
            config.waitForIdleTimeout = idleTimeout
            stopRecording(recording)
        }
    }

    private fun hold(ms: Long) {
        compose.waitForIdle()
        Thread.sleep(ms)
    }

    /** Give the on-air clock real time between ticks, including after returning through the notification. */
    private fun watchTimer(ms: Long) {
        val end = SystemClock.elapsedRealtime() + ms
        do {
            Thread.sleep(200)
            compose.mainClock.advanceTimeBy(200)
            compose.waitForIdle()
        } while (SystemClock.elapsedRealtime() < end)
    }

    private fun showNotification() {
        device.pressHome()
        Thread.sleep(1_600)
        device.openNotification()
        val title = By.text(LiveDemoPlayback.TITLE)
        check(device.wait(Until.hasObject(title), PERMISSION_MS)) { "Missing live notification" }
        val end = By.text(Pattern.compile("End stream", Pattern.CASE_INSENSITIVE))
        if (!device.wait(Until.hasObject(end), 1_500)) {
            val bounds = device.findObject(title).visibleBounds
            device.swipe(bounds.centerX(), bounds.centerY(), bounds.centerX(), bounds.centerY() + 350, 30)
        }
        check(device.wait(Until.hasObject(end), 3_000)) { "Missing End stream action" }
        check(device.hasObject(By.text("On air")))
        Thread.sleep(2_800)
    }

    @Test
    fun cleanUp() {
        requireDemo()
        compose.waitUntil(LIST_TIMEOUT_MS) { has("account-button") || has("signin-button") }
        if (args.getString("liveDemo") == "true") {
            check(has("account-button")) { "Signed out before live cleanup" }
            pickChannel()
            LiveDemoPlayback(app).cleanUp()
            return
        }
        if (!has("account-button")) return
        pickChannel()
        val queued = app.container.uploads.items.value.filter { it.title == TITLE }
        val until = System.currentTimeMillis() + DONE_WAIT_MS
        while (System.currentTimeMillis() < until && queued.any { !finished(it.id) }) Thread.sleep(POLL_MS)
        val left = removeLeftovers()
        check(left.isEmpty()) { "left on QA: $left" }
    }

    private fun finished(id: String) = app.container.uploads.items.value.firstOrNull { it.id == id }?.phase
        .let { it == null || it == UploadPhase.DONE || it == UploadPhase.FAILED }

    private fun launchIntent() = app.packageManager.getLaunchIntentForPackage(app.packageName)!!.addFlags(
        android.content.Intent.FLAG_ACTIVITY_NEW_TASK
    )

    /** Deletes every "QA Video sample" on the channel for good (also ones a failed earlier run left). Returns what is still there. */
    private fun removeLeftovers(): List<String> = runBlocking {
        val repository = app.container.repository
        val channel = app.container.session.active.value!!.activeChannelId!!
        val queued = app.container.uploads.items.value.filter { it.title == TITLE }
        queued.filterNot { it.isFinished }.forEach { runCatching { app.container.uploads.cancel(it.id) } }
        suspend fun find() = ContentStatus.entries.flatMap { status ->
            runCatching { repository.content(ContentQuery(channel, status, TITLE)).items }.getOrDefault(emptyList())
        }.filter { it.title == TITLE }.map { it.id }
        val ids = (queued.mapNotNull { it.videoId } + find()).distinct()
        ids.forEach { id ->
            runCatching { repository.delete(listOf(id), channel) }
            runCatching { repository.deletePermanently(id, channel) }.onFailure { failure ->
                if (failure !is CoreError.NotFound && failure !is StudioError.NotSupported) {
                    AunLog.w(TAG, "purge failed", "error" to failure)
                }
            }
        }
        AunLog.i(TAG, "removed demo uploads", "count" to ids.size)
        find()
    }

    /** A slow CI emulator's launcher can raise "… isn't responding" over the app; it must not be in the recording. */
    private fun dismissNotResponding() {
        repeat(NOT_RESPONDING_CHECKS) {
            device.findObject(By.textContains("isn't responding"))?.let { device.findObject(By.text("Wait"))?.click() }
            Thread.sleep(POLL_MS)
        }
        device.waitForIdle()
    }

    private fun startRecording(name: String = "studio-upload-dataSync"): ParcelFileDescriptor {
        val pfd = instrumentation.uiAutomation.executeShellCommand(
            "sh /data/local/tmp/record-studio.sh $name"
        )
        Thread.sleep(1_000)
        return pfd
    }

    private fun stopRecording(pfd: ParcelFileDescriptor) {
        instrumentation.uiAutomation.executeShellCommand("sh /data/local/tmp/stop-studio.sh").close()
        // screenrecord exits (and closes its output) once the file is finalised.
        runCatching { ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() } }
        Thread.sleep(1_500)
    }

    /** Holds the screen for [ms]. The test clock only moves while the test waits, so it is moved along with real time:
     *  otherwise the "added to uploads" snackbar never times out and covers the upload's progress. */
    private fun pause(ms: Long) {
        compose.waitForIdle()
        Thread.sleep(ms)
        compose.mainClock.advanceTimeBy(ms)
    }

    private fun has(tag: String): Boolean = runCatching {
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag)).fetchSemanticsNodes().isNotEmpty()
    }.getOrDefault(false)

    private fun pickChannel() {
        compose.waitUntil(LIST_TIMEOUT_MS) { has("channel-list") || has("dashboard") || has("tab-create") }
        if (has("channel-list")) {
            compose.onNode(hasText("Al Ummah Now QA —", substring = true) and channelRow).performClick()
        }
        compose.waitUntil(LIST_TIMEOUT_MS) { app.container.session.active.value?.activeChannelId != null }
    }

    private val channelRow = SemanticsMatcher("channel row") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("channel-") == true
    }

    private companion object {
        const val TAG = "PlayFgsDemo"
        const val TITLE = "QA Video sample"
        const val THROTTLE_MARK = "throttle now"
        const val THROTTLE_SETTLE_MS = 1_500L
        const val CLIP_NAME = "qa-video-sample"
        const val PERMISSION_MS = 10_000L
        const val OUT_DIR = "/sdcard/Download"
        const val SIGN_IN_TIMEOUT_MS = 90_000L
        const val LIST_TIMEOUT_MS = 30_000L
        const val DONE_WAIT_MS = 25_000L
        const val POLL_MS = 500L
        const val NOT_RESPONDING_CHECKS = 4
        val CHROME_PROMPTS = listOf(
            "Wait",
            "Accept & continue",
            "Use without an account",
            "No thanks",
            "No, thanks",
            "Got it",
            "Continue as guest"
        )
    }
}
