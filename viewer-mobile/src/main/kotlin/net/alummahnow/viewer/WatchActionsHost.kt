package net.alummahnow.viewer

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.SafeInput
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.core.bridge.viewer.ReportTarget
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.comments.ReportSheet
import net.alummahnow.feature.watch.R as WatchR
import net.alummahnow.feature.watch.WatchActions

/**
 * The watch page's Share, Download and Edit video for this app, as the website does them: copy to the clipboard, the
 * device's share sheet, the share buttons' pages, a plain MP4 saved by the system's download manager (only when the
 * account's `offlineDownloads` switch is on), and Edit video on the website's Studio.
 */
internal fun watchActions(
    context: Context,
    repository: ViewerRepository?,
    userId: String?,
    downloadsOn: Boolean,
    language: String,
    openLink: (String) -> Unit,
    openPage: (String) -> Unit
): WatchActions = WatchActions(
    siteOrigin = BuildConfig.WEB_BASE_URL,
    viewerUserId = userId,
    onCopy = { label, text ->
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
    },
    onShareSheet = { title, url ->
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .putExtra(Intent.EXTRA_TEXT, url)
        startOrTell(context, Intent.createChooser(send, title))
    },
    onOpenUrl = openLink,
    download = if (repository != null && userId != null && downloadsOn) {
        { video -> saveVideo(context, repository, video) }
    } else {
        null
    },
    onEditVideo = { video -> openPage("${BuildConfig.WEB_BASE_URL}/${siteLanguage(language)}/studio/video/${Uri.encode(video.id)}/edit") }
)

private fun siteLanguage(language: String) = if (language == "ar") "ar" else "en"

/** Opens an outside page (a share button's, a link in a description) in the app that handles it, else says so. */
internal fun openExternal(context: Context, url: String) {
    val safe = url.startsWith("mailto:") || SafeInput.isSafeBrowserUrl(url)
    if (!safe) {
        AunLog.w("links", "refused unsafe link")
        return
    }
    startOrTell(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

private fun startOrTell(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.settings_no_browser, Toast.LENGTH_SHORT).show()
    }
}

/** Asks the API for the video's file and hands it to the system's download manager; false when that failed. */
@Suppress("TooGenericExceptionCaught") // Any failure, network or answer, shows the same "could not start" alert.
private suspend fun saveVideo(context: Context, repository: ViewerRepository, video: VideoDetail): Boolean {
    val link = try {
        repository.videoDownload(video.id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AunLog.w("watch", "download refused", "error" to e.message)
        return false
    }
    val name = Uri.parse(link.url).lastPathSegment?.takeIf { it.endsWith(".mp4") } ?: "${video.id}.mp4"
    val request = DownloadManager.Request(Uri.parse(link.url))
        .setTitle(video.summary.title.fallback.ifBlank { name })
        .setMimeType("video/mp4")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
    // Android 10+ saves to Downloads without a permission; older versions keep it in the app's own Downloads.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
    } else {
        request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, name)
    }
    return try {
        context.getSystemService(DownloadManager::class.java).enqueue(request)
        Toast.makeText(context, WatchR.string.watch_download_started, Toast.LENGTH_SHORT).show()
        true
    } catch (e: IllegalStateException) {
        AunLog.w("watch", "download not queued", "error" to e.message)
        false
    }
}

/**
 * The website's Report dialog for a video, in the app (`ReportContentButton`): the reasons and details, then "Thank
 * you for your report…", "You have already reported this content." or the failure.
 */
@Composable
@Suppress("TooGenericExceptionCaught") // Any failure other than "already reported" gets the same "failed" note.
internal fun VideoReportSheet(repository: ViewerRepository, video: VideoDetail, context: Context, onClose: () -> Unit) {
    // The sheet closes before the answer comes, so the request runs in the page's scope, not the sheet's.
    val scope = LocalLifecycleOwner.current.lifecycleScope
    ReportSheet(title = stringResource(WatchR.string.watch_report_video), onSend = { reason: ReportReason, details: String? ->
        onClose()
        scope.launch {
            val message = try {
                repository.report(ReportTarget.VIDEO, video.id, reason, details)
                WatchR.string.watch_report_thanks
            } catch (e: CancellationException) {
                throw e
            } catch (e: ViewerRejected) {
                if (e.status == HTTP_CONFLICT) {
                    WatchR.string.watch_report_duplicate
                } else {
                    WatchR.string.watch_report_failed
                }
            } catch (e: Exception) {
                AunLog.w("watch", "report failed", "error" to e.message)
                WatchR.string.watch_report_failed
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }, onDismiss = onClose)
}

private const val HTTP_CONFLICT = 409
