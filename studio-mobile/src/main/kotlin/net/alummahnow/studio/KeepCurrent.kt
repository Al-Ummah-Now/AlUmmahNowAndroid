package net.alummahnow.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.feature.studio.content.ContentViewModel
import net.alummahnow.feature.studio.dashboard.DashboardViewModel

/**
 * Keeps an open page of a channel right. Its [model] lives as long as the channel is open, so its first answer would stay:
 * it is read again whenever the page opens or the app is back in front, and while a video [isProcessing].
 */
@Composable
internal fun KeepCurrent(model: Any, refresh: () -> Unit, isProcessing: () -> Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestRefresh by rememberUpdatedState(refresh)
    val latestIsProcessing by rememberUpdatedState(isProcessing)
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            latestRefresh()
            while (true) {
                delay(PROCESSING_REFRESH_MS)
                if (latestIsProcessing()) latestRefresh()
            }
        }
    }
}

/**
 * Reads the channel's pages again as soon as one of [uploads] has its video on the server, and when it is all there: the
 * video is in the lists from then on. [uploads] is null until the account's own queue is known.
 */
@Composable
internal fun ReadAgainAfterUploads(uploads: List<UploadItem>?, content: ContentViewModel, dashboard: DashboardViewModel) {
    val now = uploads?.mapNotNull { item -> item.videoId?.let { it to (item.phase == UploadPhase.DONE) } }?.toSet()
    var known by remember(content, dashboard) { mutableStateOf<Set<Pair<String, Boolean>>?>(null) }
    LaunchedEffect(content, dashboard, now) {
        if (now == null) return@LaunchedEffect
        val before = known
        known = now
        if (before == null || before.containsAll(now)) return@LaunchedEffect
        // The first read of a page may have been asked for just before the video was there.
        content.refresh(evenIfLoading = true)
        dashboard.refresh(evenIfLoading = true)
    }
}

/** As the website follows a video that is being processed. */
private const val PROCESSING_REFRESH_MS = 15_000L
