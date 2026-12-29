package net.alummahnow.feature.upload

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.UploadDraft
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadQueue
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class UploadRouteSnackbarTest {
    @get:Rule val compose = createComposeRule()

    private fun testVm(): UploadViewModel {
        val queue = object : UploadQueue {
            override val items = MutableStateFlow<List<UploadItem>>(emptyList())
            override fun refresh(): List<UploadItem> = items.value
            override suspend fun enqueue(drafts: List<UploadDraft>) = Unit
            override fun pause(id: String) = Unit
            override fun resume(id: String) = Unit
            override fun retry(id: String) = Unit
            override suspend fun chooseFile(id: String, source: String, fileName: String, sizeBytes: Long) = true
            override suspend fun choosePublishTime(id: String, atIso: String, timezone: String) = Unit
            override suspend fun goOn() = Unit
            override suspend fun cancel(id: String) = Unit
            override fun remove(id: String) = Unit
            override suspend fun holdUploads(userId: String) = Unit
            override suspend fun releaseUploads(userId: String) = Unit
            override suspend fun purgeAccount(userId: String) = Unit
        }
        val repo = Proxy.newProxyInstance(
            StudioRepository::class.java.classLoader,
            arrayOf(StudioRepository::class.java)
        ) { _, method, _ ->
            if (method.name == "playlists") emptyList<StudioPlaylist>() else error("unused: ${method.name}")
        } as StudioRepository
        return UploadViewModel(
            queue = queue,
            repository = repo,
            channelId = "c1",
            channelName = "Seerah",
            today = { LocalDate.of(2026, 11, 10) },
            now = { Instant.parse("2026-11-10T12:00:00Z") },
            zone = { ZoneId.of("UTC") }
        )
    }

    @Test
    fun `queued snackbar stays visible until dismissed and then consumes queuedCount`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val vm = testVm()
        val snackbarHostState = SnackbarHostState()
        var visible by mutableStateOf(true)

        compose.setContent {
            AunTheme {
                Box(Modifier.fillMaxSize()) {
                    if (visible) {
                        UploadRoute(vm, snackbarHostState = snackbarHostState)
                    }
                    SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
                }
            }
        }

        compose.runOnIdle {
            vm.addFiles(listOf(PickedFile("content://media/a.mp4", "a.mp4", 1_000L, "video/mp4")))
            vm.start()
        }
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithText("1 video added to uploads").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("1 video added to uploads").assertExists()
        assertNotNull(snackbarHostState.currentSnackbarData)

        // Dismiss the snackbar; queuedCount is consumed and revisiting does not re-show it.
        compose.runOnIdle { snackbarHostState.currentSnackbarData?.dismiss() }
        compose.waitUntil(5_000L) { vm.state.value.queuedCount == 0 }
        assertEquals(0, vm.state.value.queuedCount)

        visible = false
        compose.waitForIdle()
        visible = true
        compose.waitForIdle()
        compose.onAllNodesWithText("1 video added to uploads").assertCountEquals(0)
    }

    @Test
    fun `leaving UploadRoute while queued snackbar is shown still consumes queuedCount`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val vm = testVm()
        val snackbarHostState = SnackbarHostState()
        var visible by mutableStateOf(true)

        compose.setContent {
            AunTheme {
                Box(Modifier.fillMaxSize()) {
                    if (visible) {
                        UploadRoute(vm, snackbarHostState = snackbarHostState)
                    }
                    SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
                }
            }
        }

        compose.runOnIdle {
            vm.addFiles(listOf(PickedFile("content://media/a.mp4", "a.mp4", 1_000L, "video/mp4")))
            vm.start()
        }
        compose.waitUntil(5_000L) { snackbarHostState.currentSnackbarData != null }

        visible = false
        compose.waitUntil(5_000L) { vm.state.value.queuedCount == 0 }
        assertEquals(0, vm.state.value.queuedCount)
    }
}
