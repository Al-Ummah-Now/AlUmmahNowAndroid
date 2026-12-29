package net.alummahnow.feature.studio.edit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.CollaborationChannel
import net.alummahnow.core.bridge.studio.FailureRetry
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.TagContext
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.VideoCategories
import net.alummahnow.core.bridge.studio.VideoLanguages
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.StudioLabels
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.format.titleTooLongText
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.collaborations.CollaboratorsField
import net.alummahnow.feature.collaborations.CollaboratorsInput
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.TITLE_TOO_LONG
import net.alummahnow.feature.studio.content.FailureNotice
import net.alummahnow.feature.studio.content.failureText
import net.alummahnow.feature.studio.studioText
import net.alummahnow.feature.tags.TagField

/** Single-video edit. Leaving with unsaved changes asks first (Cancel focused). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoEditScreen(
    state: VideoEditUiState,
    onChange: ((EditForm) -> EditForm) -> Unit,
    onSave: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    canEdit: Boolean = true,
    /** "Upload again" for a failed upload; null where this role or plan can't upload. */
    onUploadAgain: ((StudioVideo) -> Unit)? = null,
    /** The queue's row of its file going back into it, while there is one. */
    reupload: UploadItem? = null,
    /** Process again or Try publishing again, where this role may; null hides it. */
    retryOf: (StudioVideo) -> FailureRetry? = { null },
    onRetryFailed: (StudioVideo) -> Unit = {},
    /** What the Collaborators field needs; null leaves it out. */
    collaborators: CollaboratorsActions? = null,
    /** What the publish time and the playlists need; null leaves them out. */
    publishTime: PublishTimeActions? = null,
    playlists: PlaylistsActions? = null
) {
    var confirmDiscard by remember { mutableStateOf(false) }
    val back = { if (state.hasUnsent) confirmDiscard = true else onClose() }
    BackHandler(onBack = back)
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(stringResource(R.string.studio_edit_title)) },
                navigationIcon = {
                    IconButton(onClick = back, modifier = Modifier.testTag("edit-back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.studio_back_cd))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                // The app bar above already handles the status bar.
                windowInsets = androidx.compose.foundation.layout.WindowInsets(0)
            )
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.original == null -> ErrorState(
                    studioText(state.error ?: net.alummahnow.design.R.string.aun_error_generic),
                    onRetry
                )
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier.widthIn(
                            max = 720.dp
                        ).fillMaxWidth().verticalScroll(rememberScrollState()).padding(FanousTokens.Spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                    ) {
                        val video = state.video
                        if (video != null && onUploadAgain != null && video.needsUploadAgain) {
                            UploadAgainBanner(video, reupload, onUploadAgain)
                        } else if (video != null) {
                            FailureNotice(video, retryOf(video), enabled = !state.saving, Modifier.testTag("edit-failure")) {
                                onRetryFailed(video)
                            }
                        }
                        Fields(
                            state,
                            onChange,
                            onSave,
                            canEdit,
                            collaborators,
                            publishTime = {
                                if (state.publishTime != null && publishTime != null) {
                                    PublishTimeSection(state, state.publishTime, publishTime)
                                }
                            },
                            playlists = {
                                if (state.playlists != null && playlists != null) PlaylistsSection(state.playlists, playlists)
                            }
                        )
                    }
                }
            }
        }
    }
    if (confirmDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.studio_discard_title),
            message = stringResource(R.string.studio_discard_body),
            confirmLabel = stringResource(R.string.studio_discard),
            onConfirm = {
                confirmDiscard = false
                onClose()
            },
            onDismiss = { confirmDiscard = false }
        )
    }
}

/** A failed upload's file can be sent again from the editor too (as Desktop's editor). */
@Composable
private fun UploadAgainBanner(video: StudioVideo, upload: UploadItem?, onUploadAgain: (StudioVideo) -> Unit) {
    Surface(
        Modifier.fillMaxWidth().testTag("edit-upload-again"),
        shape = RoundedCornerShape(FanousTokens.Radius.lg),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Column(Modifier.padding(FanousTokens.Spacing.lg), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            val active = upload != null && (upload.isActive || upload.phase == UploadPhase.PAUSED)
            Text(
                if (active) {
                    aunString(R.string.studio_reupload_uploading, percentLabel((upload?.fraction ?: 0f).toDouble()))
                } else {
                    stringResource(failureText(video) ?: R.string.studio_edit_reupload_banner)
                }
            )
            FanousButton(
                stringResource(R.string.studio_reupload_action),
                { onUploadAgain(video) },
                kind = if (active) FanousButtonKind.Secondary else FanousButtonKind.Primary,
                icon = Icons.Filled.Upload,
                wrap = true,
                modifier = Modifier.testTag("edit-upload-again-button")
            )
        }
    }
}

class CollaboratorsActions(
    val onChange: ((CollaboratorsInput) -> CollaboratorsInput) -> Unit,
    /** The video's own channel, which can't be added. */
    val channelId: String,
    val search: suspend (String) -> List<CollaborationChannel>,
    val onRetry: () -> Unit
)

/** The page's one Save ends it: whatever is added to the page goes above it. */
@Composable
private fun Fields(
    state: VideoEditUiState,
    onChange: ((EditForm) -> EditForm) -> Unit,
    onSave: () -> Unit,
    canEdit: Boolean,
    collaborators: CollaboratorsActions?,
    /** Both are cards with their own buttons, which act at once. */
    publishTime: @Composable () -> Unit,
    playlists: @Composable () -> Unit
) {
    val f = state.form
    val tooLong = VideoTitle.tooLong(f.title)
    // A long title wraps (a few lines, then it scrolls inside the field); a line break typed or pasted becomes a space,
    // as a title is one line everywhere it shows. Over the cap it says so here, as it is typed; nothing is cut.
    OutlinedTextField(
        value = f.title,
        onValueChange = { v -> onChange { it.copy(title = v.replace('\n', ' ')) } },
        label = { Text(stringResource(R.string.studio_field_title)) },
        textStyle = LocalTextStyle.current.ownDirection(),
        isError = f.title.isBlank() || tooLong,
        supportingText = if (tooLong) {
            {
                Text(
                    titleTooLongText(VideoTitle.MAX),
                    modifier = Modifier.testTag("edit-title-long").semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        } else {
            null
        },
        maxLines = TITLE_FIELD_LINES,
        modifier = Modifier.fillMaxWidth().testTag("edit-title")
    )
    OutlinedTextField(
        value = f.description,
        onValueChange = { v -> onChange { it.copy(description = v) } },
        label = { Text(stringResource(R.string.studio_field_description)) },
        minLines = 4,
        modifier = Modifier.fillMaxWidth().testTag("edit-description")
    )
    Text(stringResource(R.string.studio_visibility), style = MaterialTheme.typography.labelLarge)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(true to R.string.studio_visibility_public, false to R.string.studio_visibility_private).forEachIndexed { i, (pub, label) ->
            SegmentedButton(
                selected = f.isPublic == pub,
                onClick = { onChange { it.copy(isPublic = pub) } },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                modifier = Modifier.testTag("edit-public-$pub")
            ) { Text(stringResource(label)) }
        }
    }
    // Its text says "using the visibility setting above".
    publishTime()
    Choice(stringResource(R.string.studio_category), f.category, VideoCategories.all, {
        StudioLabels.category(it)
    }, "edit-category") { v -> onChange { it.copy(category = v) } }
    Choice(stringResource(R.string.studio_field_language), f.language, VideoLanguages.all, {
        StudioLabels.language(it)
    }, "edit-language") { v -> onChange { it.copy(language = v) } }
    TagField(
        input = f.tags,
        onChange = { change -> onChange { it.copy(tags = change(it.tags)) } },
        label = stringResource(R.string.studio_field_tags),
        name = "edit-tags",
        about = remember(state.video, f.title, f.description) { state.video?.let { TagContext.of(it, f.title, f.description) } }
    )
    playlists()
    if (state.collaborators != null && collaborators != null) {
        CollaboratorsField(
            state.collaborators,
            collaborators.onChange,
            collaborators.channelId,
            collaborators.search,
            onRetry = collaborators.onRetry,
            madeForKids = state.video?.madeForKids == true,
            enabled = canEdit && !state.saving
        )
    }
    // The cap's message already shows under the title field: not twice.
    state.error?.takeUnless { it == TITLE_TOO_LONG && tooLong }?.let {
        Text(
            studioText(it),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics {
                liveRegion =
                    LiveRegionMode.Assertive
            }
        )
    }
    if (state.saved) {
        Text(
            stringResource(R.string.studio_saved),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.testTag("edit-saved").semantics {
                liveRegion =
                    LiveRegionMode.Polite
            }
        )
    }
    Button(
        onClick = onSave,
        enabled = canEdit && state.dirty && !state.isWorking,
        modifier = Modifier.fillMaxWidth().testTag("edit-save")
    ) {
        Text(stringResource(R.string.studio_save))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choice(
    label: String,
    value: String?,
    options: List<String>,
    labelRes: (String?) -> Int?,
    tag: String,
    onSelect: (String?) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val text = @Composable { v: String? -> labelRes(v)?.let { stringResource(it) } ?: v ?: stringResource(R.string.studio_category_none) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = text(value),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).testTag(tag)
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (listOf<String?>(null) + options).forEach { o ->
                DropdownMenuItem(text = { Text(text(o)) }, onClick = {
                    open = false
                    onSelect(o)
                })
            }
        }
    }
}

/** Lines the title field grows to before it scrolls inside itself. */
private const val TITLE_FIELD_LINES = 4
