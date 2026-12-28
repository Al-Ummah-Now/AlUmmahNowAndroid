package net.alummahnow.studio

import android.content.Context
import android.content.ContextWrapper
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.alummahnow.core.ApiClient
import net.alummahnow.core.ApiClientConfig
import net.alummahnow.core.TokenSource
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.coreTenant
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import net.alummahnow.core.bridge.studio.core.CoreUploadQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The real upload queue and engine over a slow line that breaks, to a stand-in server (scripts/ci-slow-upload.sh starts
 * both and checks what arrived). Each step is its own `am instrument` call: the first kills the app part way, the second
 * is the app opened again. Skipped unless `-e slowUpload true` is passed.
 */
@RunWith(AndroidJUnit4::class)
class SlowUploadTest {
    private val args = InstrumentationRegistry.getArguments()

    /** Its own files, so that the app's queue is left alone. */
    private val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getFilesDir(): File = File(super.getFilesDir(), "slow-upload").apply { mkdirs() }
        override fun getApplicationContext(): Context = this
    }
    private val tenant = coreTenant(id = "default", auth = HOST, api = HOST, adminApi = HOST)
    private val client by lazy {
        val config = ApiClientConfig(
            baseUrl = HOST,
            userAgent = "slow-upload-test",
            locale = null,
            timeoutMs = null,
            maxAttempts = null,
            client = null
        )
        ApiClient.forTenant(tenant, config, SignedIn)
    }

    private fun queue() = CoreUploadQueue(
        context = context,
        activeUserId = { "slow-upload" },
        clientFor = { client },
        repositoryFor = { CoreStudioRepository({ client }) },
        onWorkNeeded = {},
        tenant = tenant
    )

    @Before
    fun onlyWhenAsked() = assumeTrue("not the slow-line run", args.getString("slowUpload") == "true")

    @Test
    fun startThenDie() = runBlocking {
        context.filesDir.deleteRecursively()
        val size = requireNotNull(args.getString("bytes")).toInt()
        val file = File(context.filesDir, "clip.mp4")
        file.writeBytes(ByteArray(size) { ((it * 31 + (it shr 8) * 7) and 0xff).toByte() })
        val uploads = queue()
        uploads.enqueue(listOf(UploadDraft(file.absolutePath, file.name, file.length(), "video/mp4", TITLE, channelId = "channel")))
        follow(uploads) { it.sentBytes >= size * DIE_AT }
        Process.killProcess(Process.myPid())
    }

    @Test
    fun goOn() = runBlocking {
        val uploads = queue()
        val before = uploads.refresh().single()
        assertTrue("nothing was saved before the app was killed", before.sentBytes > 0)
        val done = follow(uploads) { it.phase == UploadPhase.DONE }
        assertEquals("v1", done.videoId)
        assertEquals(done.totalBytes, done.sentBytes)
    }

    /** Runs the background work until the one upload is as [wanted]. It may wait on the way, but never fails. */
    private suspend fun follow(uploads: CoreUploadQueue, wanted: (UploadItem) -> Boolean): UploadItem {
        val work = CoroutineScope(Dispatchers.IO)
        work.launch { uploads.process { } }
        try {
            return withTimeout(LIMIT_MS) {
                var item: UploadItem? = null
                while (item == null || !wanted(item)) {
                    delay(LOOK_MS)
                    val now = uploads.items.value.singleOrNull() ?: continue
                    if (now.phase != item?.phase) AunLog.i("upload", "slow line", "phase" to now.phase, "saved" to now.sentBytes)
                    assertTrue("it failed: ${now.error}", now.phase != UploadPhase.FAILED)
                    item = now
                }
                item
            }
        } finally {
            work.cancel()
        }
    }

    /** Without a token the engine waits for the person to sign in. */
    private object SignedIn : TokenSource {
        override fun accessToken() = "token"
        override fun refresh() = "token"
    }

    private companion object {
        /** The emulator's own port; `adb reverse` takes it to the line on the computer. */
        const val HOST = "http://127.0.0.1:9400"
        const val TITLE = "Slow line"
        const val DIE_AT = 0.4
        const val LOOK_MS = 100L
        const val LIMIT_MS = 5 * 60_000L
    }
}
