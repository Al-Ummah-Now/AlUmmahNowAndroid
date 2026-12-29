package net.alummahnow.feature.upload

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.CollaborationChannel
import net.alummahnow.core.bridge.studio.TagContext
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.VideoCategories
import net.alummahnow.core.bridge.studio.VideoLanguages
import net.alummahnow.core.bridge.studio.Visibility
import net.alummahnow.core.bridge.studio.core.describeDocument
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousChip
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.StudioLabels
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.fileSizeLabel
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.localizedDigits
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.format.titleTooLongText
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.collaborations.CollaboratorsField
import net.alummahnow.feature.tags.TagField

/** Callbacks of [UploadScreen]; [onPick] opens the system picker. */
class UploadActions(
    val onPick: () -> Unit,
    val onRemoveFile: (Int) -> Unit,
    val onTitle: (Int, String) -> Unit,
    val onForm: ((SetForAll) -> SetForAll) -> Unit,
    val onTogglePlaylist: (String) -> Unit,
    val onStart: () -> Unit,
    val onPause: (String) -> Unit,
    val onResume: (String) -> Unit,
    val onRetry: (String) -> Unit,
    val onCancel: (String) -> Unit,
    val onRemove: (String) -> Unit,
    val defaultSchedule: () -> ZonedDateTime,
    /** The Collaborators field; null leaves it out. */
    val collaborators: CollaboratorSearch? = null,
    val onSignIn: () -> Unit = {},
    val onTerms: (String) -> Unit = {},
    /** Opens the system picker for the file of one upload. */
    val onChoose: (String) -> Unit = {},
    /** Another publish time for a finished upload whose own passed. */
    val onPublishTime: (String, ZonedDateTime) -> Unit = { _, _ -> }
)

/** Finds channels to invite. [channelId] is the uploading channel, which can't be added. */
class CollaboratorSearch(val channelId: String, val find: suspend (String) -> List<CollaborationChannel>)

/** Wires [UploadViewModel] to the system picker and the notification permission. */
@Composable
fun UploadRoute(
    viewModel: UploadViewModel,
    modifier: Modifier = Modifier,
    termsRefused: Set<String> = emptySet(),
    snackbarHostState: SnackbarHostState? = null,
    /** Null where channels can't collaborate. */
    searchChannels: (suspend (String) -> List<CollaborationChannel>)? = null,
    onSignIn: () -> Unit = {},
    /** The person wants to read and agree to the Terms an upload needs. */
    onTerms: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val localSnackbar = remember { SnackbarHostState() }
    val hostState = snackbarHostState ?: localSnackbar
    LaunchedEffect(viewModel) { viewModel.refreshPlaylists() }
    LaunchedEffect(state.queuedCount) {
        val count = state.queuedCount
        if (count <= 0) return@LaunchedEffect
        val text = resources.aunPlural(R.plurals.upload_queued, count, count)
        try {
            hostState.showSnackbar(text)
        } finally {
            withContext(NonCancellable) { viewModel.consumeQueued() }
        }
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun picked(uri: Uri): PickedFile {
        val (name, size) = context.describeDocument(uri)
        return PickedFile(uri.toString(), name, size, context.contentResolver.getType(uri))
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        viewModel.addFiles(uris.map(::picked))
    }
    // The picker may outlive this screen's process.
    var choosingFor by rememberSaveable { mutableStateOf<String?>(null) }
    val onePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val id = choosingFor
        choosingFor = null
        if (uri != null && id != null) viewModel.chooseFile(id, picked(uri))
    }
    val actions = UploadActions(
        onPick = { picker.launch(arrayOf("video/*")) },
        onRemoveFile = viewModel::removeFile,
        onTitle = viewModel::setTitle,
        onForm = viewModel::updateForm,
        onTogglePlaylist = viewModel::togglePlaylist,
        onStart = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !UploadNotifications.canNotify(context)) {
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            viewModel.start()
        },
        onPause = viewModel::pause,
        onResume = viewModel::resume,
        onRetry = viewModel::retry,
        onCancel = viewModel::cancel,
        onRemove = viewModel::remove,
        defaultSchedule = viewModel::defaultScheduleTime,
        collaborators = searchChannels?.let { CollaboratorSearch(viewModel.channelId, it) },
        onSignIn = onSignIn,
        onTerms = onTerms,
        onChoose = { id ->
            choosingFor = id
            onePicker.launch(arrayOf("video/*"))
        },
        onPublishTime = viewModel::choosePublishTime
    )
    if (snackbarHostState == null) {
        Box(modifier.fillMaxSize()) {
            UploadScreen(state = state, titles = viewModel.titles(state), actions = actions, termsRefused = termsRefused)
            SnackbarHost(localSnackbar, Modifier.align(Alignment.BottomCenter))
        }
    } else {
        UploadScreen(state = state, titles = viewModel.titles(state), actions = actions, modifier = modifier, termsRefused = termsRefused)
    }
}

/** [termsRefused]: uploads the server refused because the Terms were not accepted; their rows say so. */
@Composable
fun UploadScreen(
    state: UploadUiState,
    titles: List<String>,
    actions: UploadActions,
    modifier: Modifier = Modifier,
    termsRefused: Set<String> = emptySet(),
    nowMs: Long = System.currentTimeMillis()
) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth >= TWO_PANE_WIDTH) {
                Row(
                    Modifier.fillMaxSize().padding(FanousTokens.Spacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xl)
                ) {
                    Column(Modifier.weight(3f).verticalScroll(rememberScrollState())) { Form(state, titles, actions) }
                    Column(Modifier.weight(2f).verticalScroll(rememberScrollState())) { QueueList(state, actions, termsRefused, nowMs) }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(FanousTokens.Spacing.lg).testTag("upload-scroll")
                ) {
                    Form(state, titles, actions)
                    Spacer(Modifier.height(FanousTokens.Spacing.xl))
                    QueueList(state, actions, termsRefused, nowMs)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Form(state: UploadUiState, titles: List<String>, actions: UploadActions) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
        Heading(stringResource(R.string.upload_files))
        // The pick action is the gold one, at the trailing end (owner rule).
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            FanousButton(
                stringResource(R.string.upload_pick),
                actions.onPick,
                kind = FanousButtonKind.Primary,
                icon = Icons.Filled.VideoLibrary,
                modifier = Modifier.testTag("upload-pick")
            )
        }
        if (state.files.isEmpty()) {
            Text(aunString(R.string.upload_no_files, UploadViewModel.MAX_FILES), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.files.forEachIndexed { i, f ->
            Column(
                Modifier.fanousMaterial(FanousMaterialKind.Card, RoundedCornerShape(FanousTokens.Radius.lg)).testTag("upload-file-$i")
            ) {
                Column(Modifier.padding(FanousTokens.Spacing.md), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            joinMeta(isolate(f.name), fileSizeLabel(f.sizeBytes)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { actions.onRemoveFile(i) }) {
                            Icon(Icons.Filled.Close, contentDescription = aunString(R.string.upload_remove_file_cd, isolate(f.name)))
                        }
                    }
                    val title = f.titleOverride ?: titles.getOrElse(i) { "" }
                    val tooLong = VideoTitle.tooLong(title)
                    // A long title wraps (a few lines, then it scrolls inside the field); a line break typed or pasted
                    // becomes a space, as a title is one line everywhere it shows. Nothing is cut.
                    OutlinedTextField(
                        value = title,
                        onValueChange = { actions.onTitle(i, it.replace('\n', ' ')) },
                        label = { Text(aunString(R.string.upload_title_n, i + 1)) },
                        textStyle = LocalTextStyle.current.ownDirection(),
                        isError = tooLong,
                        supportingText = if (tooLong) {
                            { Text(titleTooLongText(VideoTitle.MAX), modifier = Modifier.testTag("upload-title-long-$i")) }
                        } else {
                            null
                        },
                        maxLines = TITLE_FIELD_LINES,
                        modifier = Modifier.fillMaxWidth().testTag("upload-title-$i")
                    )
                }
            }
        }

        SetForAllSection(state, titles, actions)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetForAllSection(state: UploadUiState, titles: List<String>, actions: UploadActions) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
        Heading(stringResource(R.string.upload_set_for_all))
        TitlePatternField(state, actions)
        OutlinedTextField(
            value = state.form.description,
            onValueChange = { v -> actions.onForm { it.copy(description = v) } },
            label = { Text(stringResource(R.string.upload_description)) },
            minLines = 3,
            modifier = Modifier.fillMaxWidth().testTag("upload-description")
        )
        Picker(
            label = stringResource(R.string.upload_category),
            value = state.form.category,
            options = VideoCategories.all,
            labelOf = { v -> v?.let { StudioLabels.category(it) }?.let { stringResource(it) } ?: stringResource(R.string.upload_none) },
            onSelect = { v -> actions.onForm { it.copy(category = v) } },
            tag = "upload-category"
        )
        Picker(
            label = stringResource(R.string.upload_language),
            value = state.form.language,
            options = VideoLanguages.all,
            labelOf = { v -> v?.let { StudioLabels.language(it) }?.let { stringResource(it) } ?: stringResource(R.string.upload_none) },
            onSelect = { v -> actions.onForm { it.copy(language = v) } },
            tag = "upload-language"
        )
        Text(stringResource(R.string.upload_visibility), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            Visibility.entries.forEach { v ->
                FanousChip(
                    stringResource(if (v == Visibility.PUBLIC) R.string.upload_public else R.string.upload_private),
                    selected = state.form.visibility == v,
                    onClick = { actions.onForm { it.copy(visibility = v) } },
                    modifier = Modifier.testTag("upload-visibility-${v.name.lowercase()}")
                )
            }
        }
        if (state.playlists.isNotEmpty()) {
            val language = currentLocale().language
            Text(stringResource(R.string.upload_playlists), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                state.playlists.forEach { p ->
                    FanousChip(
                        p.localizedTitle(language),
                        selected = p.id in state.form.playlistIds,
                        onClick = { actions.onTogglePlaylist(p.id) },
                        modifier = Modifier.testTag("upload-playlist-${p.id}")
                    )
                }
            }
        }
        TagField(
            input = state.form.tags,
            onChange = { change -> actions.onForm { it.copy(tags = change(it.tags)) } },
            label = stringResource(R.string.upload_tags),
            name = "upload-tags",
            about = remember(titles, state.form.description) { TagContext.of(titles, state.form.description) }
        )
        actions.collaborators?.let { search ->
            CollaboratorsField(
                state.form.collaborators,
                onChange = { change -> actions.onForm { it.copy(collaborators = change(it.collaborators)) } },
                channelId = search.channelId,
                search = search.find,
                enabled = !state.submitting
            )
        }
        ScheduleRow(state.form.scheduleAt, actions)

        state.error?.let {
            Text(
                uploadText(it),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("upload-error").semantics { liveRegion = LiveRegionMode.Assertive }
            )
        }
        state.noRoom?.let {
            Text(
                noRoomText(it),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("upload-no-room").semantics { liveRegion = LiveRegionMode.Assertive }
            )
        }
        FanousButton(
            if (state.files.isEmpty()) {
                stringResource(R.string.upload_start_none)
            } else {
                aunPlural(R.plurals.upload_start, state.files.size, state.files.size)
            },
            actions.onStart,
            kind = FanousButtonKind.Primary,
            enabled = state.files.isNotEmpty() && !state.submitting,
            modifier = Modifier.fillMaxWidth().testTag("upload-start")
        )
    }
}

@Composable
private fun ScheduleRow(scheduleAt: ZonedDateTime?, actions: UploadActions) {
    var pickDate by remember { mutableStateOf(false) }
    val locale = currentLocale()
    val scheduleLabel = stringResource(R.string.upload_schedule)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.upload_schedule), style = MaterialTheme.typography.labelLarge)
            Text(
                scheduleAt?.let {
                    AunFormat.dateTime(it, locale)
                }
                    ?: stringResource(R.string.upload_schedule_off),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (scheduleAt != null) TextButton(onClick = { pickDate = true }) { Text(stringResource(R.string.upload_schedule_change)) }
        Switch(
            checked = scheduleAt != null,
            onCheckedChange = { on -> if (on) pickDate = true else actions.onForm { it.copy(scheduleAt = null) } },
            modifier = Modifier.testTag("upload-schedule").semantics { contentDescription = scheduleLabel }
        )
    }
    if (pickDate) {
        TimeDialogs(
            base = scheduleAt ?: actions.defaultSchedule(),
            onPicked = { at -> actions.onForm { it.copy(scheduleAt = at) } },
            onDismiss = { pickDate = false }
        )
    }
}

/** Asks for a day and then a time, starting from [base]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialogs(base: ZonedDateTime, onPicked: (ZonedDateTime) -> Unit, onDismiss: () -> Unit) {
    var pickTime by remember { mutableStateOf<ZonedDateTime?>(null) }
    val day = pickTime
    if (day == null) {
        val dateState =
            rememberDatePickerState(initialSelectedDateMillis = base.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = {
                    val chosen =
                        dateState.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                            ?: base.toLocalDate()
                    pickTime = base.with(chosen)
                }) { Text(stringResource(R.string.upload_next)) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(net.alummahnow.design.R.string.aun_cancel)) }
            }
        ) { DatePicker(dateState) }
    } else {
        val timeState = rememberTimePickerState(initialHour = day.hour, initialMinute = day.minute)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = {
                    onDismiss()
                    onPicked(day.withHour(timeState.hour).withMinute(timeState.minute))
                }) { Text(stringResource(R.string.upload_done)) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(net.alummahnow.design.R.string.aun_cancel)) }
            },
            text = { TimePicker(timeState) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Picker(
    label: String,
    value: String?,
    options: List<String>,
    labelOf: @Composable (String?) -> String,
    onSelect: (String?) -> Unit,
    tag: String
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = labelOf(value),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).testTag(tag)
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (listOf<String?>(null) + options).forEach { o ->
                DropdownMenuItem(text = { Text(labelOf(o)) }, onClick = {
                    open = false
                    onSelect(o)
                })
            }
        }
    }
}

@Composable
private fun QueueList(state: UploadUiState, actions: UploadActions, termsRefused: Set<String>, nowMs: Long) {
    val items = state.queue
    var confirmCancel by remember { mutableStateOf<UploadItem?>(null) }
    val slowLine = items.any { it.slow }
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md), modifier = Modifier.testTag("upload-queue")) {
        Heading(stringResource(R.string.upload_queue))
        if (items.isEmpty()) Text(stringResource(R.string.upload_queue_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        items.forEach { item ->
            val context = RowContext(
                nowMs = nowMs,
                termsRefused = item.id in termsRefused,
                slowLine = slowLine,
                otherFile = item.id in state.otherFile,
                timeProblem = state.timeProblem[item.id]?.let { uploadText(it) }
            )
            QueueRow(item, LocalResources.current.uploadRow(item, context), actions, onCancel = { confirmCancel = item })
        }
    }
    confirmCancel?.let { item ->
        ConfirmDialog(
            title = aunString(R.string.upload_cancel_title, isolate(item.title)),
            message = stringResource(R.string.upload_cancel_body),
            confirmLabel = stringResource(R.string.upload_cancel_confirm),
            onConfirm = {
                confirmCancel = null
                actions.onCancel(item.id)
            },
            onDismiss = { confirmCancel = null }
        )
    }
}

@Composable
private fun QueueRow(item: UploadItem, row: UploadRow, actions: UploadActions, onCancel: () -> Unit) {
    var pickTime by remember(item.id) { mutableStateOf(false) }
    if (pickTime) {
        TimeDialogs(actions.defaultSchedule(), onPicked = { actions.onPublishTime(item.id, it) }, onDismiss = { pickTime = false })
    }
    Column(
        Modifier
            .fillMaxWidth()
            .fanousMaterial(FanousMaterialKind.Card, RoundedCornerShape(FanousTokens.Radius.lg))
            .testTag("upload-item-${item.id}")
    ) {
        Column(Modifier.padding(FanousTokens.Spacing.md), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.titleSmall.ownDirection(),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    RowText(item.id, row)
                }
                RowIcons(item, actions, onCancel)
            }
            if (showsBar(item)) {
                val percentText = percentLabel(savedPercent(item))
                val moving = item.phase == UploadPhase.UPLOADING || item.phase == UploadPhase.FINISHING
                LinearProgressIndicator(
                    progress = { item.fraction },
                    color = with(MaterialTheme.colorScheme) { if (moving) primary else onSurfaceVariant.copy(alpha = RESTING_BAR) },
                    // The theme's divider colour: the default track (surfaceRaised) is white on the light card.
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    // One plain line: no gap and no dot at its end
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    modifier = Modifier
                        .padding(top = FanousTokens.Spacing.sm)
                        .fillMaxWidth()
                        .semantics { stateDescription = percentText }
                )
            }
            row.button?.let { RowAction(item, it, actions, onTime = { pickTime = true }, Modifier.align(Alignment.End)) }
        }
    }
}

/** A bar for what moves or has something saved; none for an upload that stopped or has not begun. */
private fun showsBar(item: UploadItem): Boolean = when (item.phase) {
    UploadPhase.UPLOADING, UploadPhase.FINISHING, UploadPhase.PREPARING -> true
    UploadPhase.QUEUED, UploadPhase.WAITING, UploadPhase.PAUSED -> item.sentBytes > 0
    else -> false
}

@Composable
private fun RowText(id: String, row: UploadRow) {
    val colors = LocalFanous.current.colors
    val color = when (row.tone) {
        RowTone.PLAIN -> MaterialTheme.colorScheme.onSurface
        RowTone.NEEDS_YOU -> colors.accent.color
        RowTone.STOPPED -> colors.errorText.color
        RowTone.DONE -> colors.successText.color
    }
    Row(
        Modifier.padding(top = FanousTokens.Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        row.icon?.let {
            Icon(it, contentDescription = null, tint = color, modifier = Modifier.size(with(LocalDensity.current) { ROW_ICON.toDp() }))
        }
        Column {
            Text(
                row.main,
                style = MaterialTheme.typography.bodySmall,
                color = color,
                modifier = Modifier.testTag("upload-phase-$id")
            )
            row.second?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("upload-second-$id")
                )
            }
        }
    }
}

@Composable
private fun RowIcons(item: UploadItem, actions: UploadActions, onCancel: () -> Unit) {
    when (item.phase) {
        UploadPhase.UPLOADING, UploadPhase.QUEUED, UploadPhase.WAITING -> if (!item.rests) {
            IconButton(onClick = { actions.onPause(item.id) }) {
                Icon(Icons.Filled.Pause, contentDescription = aunString(R.string.upload_pause_cd, isolate(item.title)))
            }
        }
        UploadPhase.PAUSED -> IconButton(onClick = { actions.onResume(item.id) }) {
            Icon(Icons.Filled.PlayArrow, contentDescription = aunString(R.string.upload_resume_cd, isolate(item.title)))
        }
        else -> Unit
    }
    if (item.isFinished) {
        IconButton(onClick = { actions.onRemove(item.id) }) {
            Icon(Icons.Filled.Close, contentDescription = aunString(R.string.upload_dismiss_cd, isolate(item.title)))
        }
    } else if (item.phase != UploadPhase.FINISHING) {
        IconButton(onClick = onCancel, modifier = Modifier.testTag("upload-cancel-${item.id}")) {
            Icon(Icons.Filled.Close, contentDescription = aunString(R.string.upload_cancel_cd, isolate(item.title)))
        }
    }
}

@Composable
private fun RowAction(item: UploadItem, button: RowButton, actions: UploadActions, onTime: () -> Unit, modifier: Modifier) {
    val retry = aunString(R.string.upload_retry_cd, isolate(item.title))
    val (text, tag, onClick) = when (button) {
        RowButton.SIGN_IN -> Triple(R.string.upload_button_sign_in, "sign-in", actions.onSignIn)
        RowButton.CHOOSE -> Triple(R.string.upload_button_choose, "choose", { actions.onChoose(item.id) })
        RowButton.AGAIN -> Triple(R.string.upload_button_again, "retry", { actions.onRetry(item.id) })
        RowButton.TERMS -> Triple(R.string.upload_button_terms, "terms", { actions.onTerms(item.id) })
        RowButton.TIME -> Triple(R.string.upload_button_time, "time", onTime)
    }
    FanousButton(
        stringResource(text),
        onClick,
        kind = FanousButtonKind.Primary,
        wrap = true,
        modifier = modifier
            .padding(top = FanousTokens.Spacing.xs)
            .testTag("upload-$tag-${item.id}")
            .then(if (button == RowButton.AGAIN) Modifier.semantics { contentDescription = retry } else Modifier)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TitlePatternField(state: UploadUiState, actions: UploadActions) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    OutlinedTextField(
        value = state.form.titlePattern,
        onValueChange = { v -> actions.onForm { it.copy(titlePattern = v) } },
        label = { Text(stringResource(R.string.upload_title_pattern)) },
        supportingText = { Text(stringResource(R.string.upload_title_pattern_help)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("upload-pattern")
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            // The example shows what {n} becomes when padded: title text keeps 0–9, the hint shows ٠–٩ in Arabic.
            aunString(
                R.string.upload_pad_numbers,
                localizedDigits(TitlePattern.number(0, pad = 2)),
                localizedDigits(TitlePattern.number(1, pad = 2))
            ),
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = state.form.padNumbers,
            onCheckedChange = { on -> actions.onForm { it.copy(padNumbers = on) } },
            modifier = Modifier.testTag("upload-pad")
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        TitlePattern.TOKENS.forEach { token ->
            FilterChip(
                selected = false,
                onClick = { actions.onForm { it.copy(titlePattern = (it.titlePattern + " " + token).trim()) } },
                label = { Text(isolate(token)) },
                modifier = Modifier.semantics { contentDescription = resources.aunString(R.string.upload_insert_token_cd, isolate(token)) }
            )
        }
    }
}

@Composable
private fun Heading(text: String) {
    Box(Modifier.padding(top = FanousTokens.Spacing.sm)) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    }
}

private val TWO_PANE_WIDTH = 840.dp

/** Grows with the text beside it. */
private val ROW_ICON = 16.sp

/** The bar of an upload that waits is quieter than one that moves. */
private const val RESTING_BAR = 0.6f

/** Lines a title field grows to before it scrolls inside itself. */
private const val TITLE_FIELD_LINES = 4
