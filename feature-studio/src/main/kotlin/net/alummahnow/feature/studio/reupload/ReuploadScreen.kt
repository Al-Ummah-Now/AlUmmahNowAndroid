package net.alummahnow.feature.studio.reupload

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.studio.ReuploadMatchReason
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.fileSizeLabel
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R

/** Where a file is picked from: the Photo Picker's videos, or the system's file browser (Downloads, Drive, a USB stick…). */
enum class ReuploadSource { VIDEOS, FILES }

/**
 * Replaces the system pickers (tests and review frames, where no picker can open): asked for a [ReuploadSource], it
 * answers through the callback.
 */
val LocalReuploadPicker = staticCompositionLocalOf<((ReuploadSource, (ReuploadPick?) -> Unit) -> Unit)?> { null }

@Composable
fun ReuploadRoute(viewModel: ReuploadViewModel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val read: (Uri?) -> Unit = { uri ->
        if (uri != null) scope.launch { viewModel.picked(withContext(Dispatchers.IO) { context.describe(uri) }) }
    }
    val videos = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), read)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), read)
    val override = LocalReuploadPicker.current
    val pick: (ReuploadSource) -> Unit = { source ->
        when {
            override != null -> override(source, viewModel::picked)
            source == ReuploadSource.VIDEOS -> videos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            else -> files.launch(arrayOf("video/*"))
        }
    }
    ReuploadScreen(
        state,
        ReuploadActions(
            onPick = pick,
            onUpload = viewModel::upload,
            onChooseAnother = viewModel::chooseAnother,
            onRetry = viewModel::retry,
            onClose = onClose
        ),
        modifier
    )
}

/** The provider's name and size of a picked file; null when it cannot be read. */
private fun Context.describe(uri: Uri): ReuploadPick? = runCatching {
    var name: String? = null
    var size = -1L
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            name = c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(c::getString)
            size = c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let(c::getLong) ?: -1L
        }
    }
    ReuploadPick(uri.toString(), name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment.orEmpty(), size, contentResolver.getType(uri))
}.onFailure { AunLog.e("reupload", "picked file unreadable", it) }.getOrNull()

class ReuploadActions(
    val onPick: (ReuploadSource) -> Unit,
    val onUpload: () -> Unit,
    val onChooseAnother: () -> Unit,
    val onRetry: () -> Unit,
    val onClose: () -> Unit
)

/** "Upload again" for one failed video: what to look for, the pickers, the picked file's check, then its upload. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReuploadScreen(state: ReuploadUiState, actions: ReuploadActions, modifier: Modifier = Modifier) {
    BackHandler(onBack = actions.onClose)
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(stringResource(R.string.studio_reupload_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onClose, modifier = Modifier.testTag("reupload-back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.studio_back_cd))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                windowInsets = androidx.compose.foundation.layout.WindowInsets(0)
            )
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(FanousTokens.Spacing.lg)
                        .testTag("reupload"),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                ) {
                    val language = currentLocale().language
                    val title = state.video.titleLocalized[language]?.takeIf { it.isNotBlank() } ?: state.video.title
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge.ownDirection(),
                        maxLines = HEADING_LINES,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                    when {
                        state.showsProgress -> Progress(state, actions)
                        state.picked != null -> Picked(state, actions)
                        else -> LookFor(state, actions)
                    }
                    state.error?.let {
                        Text(
                            stringResource(it),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }.testTag("reupload-error")
                        )
                    }
                    state.noRoom?.let {
                        Text(
                            noRoomText(it),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }.testTag("reupload-no-room")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .fanousMaterial(FanousMaterialKind.Card, RoundedCornerShape(FanousTokens.Radius.lg))
            .padding(FanousTokens.Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) { content() }
}

/** The name to look for, said left to right when it is a file name (an Arabic name keeps its own direction). */
@Composable
private fun NameText(name: String, isFileName: Boolean, modifier: Modifier = Modifier) {
    Text(
        if (isFileName) isolate(name) else name,
        style = MaterialTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.SemiBold,
            textDirection = if (isFileName) TextDirection.Content else TextDirection.Unspecified
        ),
        modifier = modifier
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookFor(state: ReuploadUiState, actions: ReuploadActions) {
    Text(stringResource(R.string.studio_reupload_intro), style = MaterialTheme.typography.bodyMedium)
    Panel(Modifier.testTag("reupload-look-for")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.studio_reupload_look_for),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = FanousTokens.Spacing.xs)
            )
        }
        NameText(state.lookFor, state.lookForIsFileName, Modifier.testTag("reupload-look-for-name"))
        val size = state.video.fileSize
        Text(
            if (size != null) {
                aunString(R.string.studio_reupload_look_for_hint_size, fileSizeLabel(size))
            } else {
                stringResource(R.string.studio_reupload_look_for_hint)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        FanousButton(
            stringResource(R.string.studio_reupload_pick_videos),
            { actions.onPick(ReuploadSource.VIDEOS) },
            kind = FanousButtonKind.Primary,
            icon = Icons.Filled.VideoLibrary,
            wrap = true,
            modifier = Modifier.testTag("reupload-pick-videos")
        )
        FanousButton(
            stringResource(R.string.studio_reupload_pick_files),
            { actions.onPick(ReuploadSource.FILES) },
            icon = Icons.Filled.FolderOpen,
            wrap = true,
            modifier = Modifier.testTag("reupload-pick-files")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Picked(state: ReuploadUiState, actions: ReuploadActions) {
    val file = state.picked ?: return
    val check = state.check
    Panel(Modifier.testTag("reupload-picked")) {
        Text(stringResource(R.string.studio_reupload_picked), style = MaterialTheme.typography.labelLarge)
        NameText(file.name, isFileName = true)
        if (file.sizeBytes > 0) Text(fileSizeLabel(file.sizeBytes), style = MaterialTheme.typography.bodySmall)
        if (check != null && !check.warn) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("reupload-match")) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    stringResource(
                        when (check.reason) {
                            ReuploadMatchReason.NAME_AND_SIZE -> R.string.studio_reupload_reason_name_and_size
                            ReuploadMatchReason.FILENAME -> R.string.studio_reupload_reason_filename
                            ReuploadMatchReason.TITLE -> R.string.studio_reupload_reason_title
                            ReuploadMatchReason.SIZE -> R.string.studio_reupload_reason_size
                            null -> R.string.studio_reupload_unknown
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = FanousTokens.Spacing.xs)
                )
            }
        }
    }
    if (check?.warn == true) Mismatch(state)
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        FanousButton(
            stringResource(if (check?.warn == true) R.string.studio_reupload_upload_anyway else R.string.studio_reupload_upload),
            actions.onUpload,
            kind = FanousButtonKind.Primary,
            enabled = !state.queuing,
            wrap = true,
            modifier = Modifier.testTag("reupload-upload")
        )
        FanousButton(
            stringResource(R.string.studio_reupload_choose_another),
            actions.onChooseAnother,
            enabled = !state.queuing,
            wrap = true,
            modifier = Modifier.testTag("reupload-choose-another")
        )
    }
}

@Composable
private fun Mismatch(state: ReuploadUiState) {
    val check = state.check ?: return
    val file = state.picked ?: return
    // A warning, not an error: the file can still be sent. Amber (the theme's accent) as the web's warning boxes.
    val colors = LocalFanous.current.colors
    val accent = colors.accent.color
    Surface(
        Modifier.fillMaxWidth().testTag("reupload-mismatch").semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(FanousTokens.Radius.lg),
        color = accent.copy(alpha = 0.16f).compositeOver(MaterialTheme.colorScheme.surface),
        contentColor = colors.textPrimary.color,
        border = BorderStroke(1.dp, accent)
    ) {
        Column(Modifier.padding(FanousTokens.Spacing.lg), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Text(
                    stringResource(R.string.studio_reupload_warn_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = FanousTokens.Spacing.xs)
                )
            }
            val known = state.video.fileSize
            if (check.sizeDiffers && known != null) {
                Text(aunString(R.string.studio_reupload_warn_size, fileSizeLabel(file.sizeBytes), fileSizeLabel(known)))
            }
            if (check.nameDiffers) Text(aunString(R.string.studio_reupload_warn_name, isolate(state.lookFor)))
            Text(
                stringResource(R.string.studio_reupload_warn_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary.color
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Progress(state: ReuploadUiState, actions: ReuploadActions) {
    val upload = state.upload
    Panel(Modifier.testTag("reupload-progress").semantics { liveRegion = LiveRegionMode.Polite }) {
        state.picked?.let { NameText(it.name, isFileName = true) }
        when (upload?.phase) {
            UploadPhase.DONE -> Text(stringResource(R.string.studio_reupload_done))
            UploadPhase.FAILED -> Text(
                upload.noRoom?.let { noRoomText(it) } ?: stringResource(R.string.studio_reupload_failed),
                color = MaterialTheme.colorScheme.error
            )
            null, UploadPhase.PREPARING -> {
                Text(stringResource(R.string.studio_reupload_preparing))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            else -> {
                Text(aunString(R.string.studio_reupload_uploading, percentLabel(upload.fraction.toDouble())))
                LinearProgressIndicator(progress = { upload.fraction }, modifier = Modifier.fillMaxWidth())
            }
        }
        if (upload?.phase != UploadPhase.DONE && upload?.phase != UploadPhase.FAILED) {
            Text(
                stringResource(R.string.studio_reupload_background),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        if (upload?.phase == UploadPhase.FAILED || upload?.phase == UploadPhase.PAUSED) {
            FanousButton(
                stringResource(R.string.studio_reupload_retry),
                actions.onRetry,
                kind = FanousButtonKind.Primary,
                wrap = true,
                modifier = Modifier.testTag("reupload-retry")
            )
        }
        if (upload?.phase == UploadPhase.FAILED) {
            FanousButton(
                stringResource(R.string.studio_reupload_choose_another),
                actions.onChooseAnother,
                wrap = true,
                modifier = Modifier.testTag("reupload-choose-another")
            )
        }
        FanousButton(
            stringResource(R.string.studio_reupload_close),
            actions.onClose,
            wrap = true,
            modifier = Modifier.testTag("reupload-close")
        )
    }
}

/** Lines a video title gets as this screen's heading before it ends with "…". */
private const val HEADING_LINES = 4

/** No room on the device for the copy of the file: how much it needs and how much is free. */
@Composable
private fun noRoomText(shortfall: SpaceShortfall): String =
    aunString(R.string.studio_reupload_no_room, fileSizeLabel(shortfall.neededBytes), fileSizeLabel(shortfall.freeBytes))
