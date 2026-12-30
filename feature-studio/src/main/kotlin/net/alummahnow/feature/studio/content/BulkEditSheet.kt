package net.alummahnow.feature.studio.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.VideoCategories
import net.alummahnow.core.bridge.studio.VideoEdit
import net.alummahnow.design.components.DraftSheet
import net.alummahnow.design.components.HoldsDraft
import net.alummahnow.design.format.StudioLabels
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.tags.TagField
import net.alummahnow.feature.tags.TagInputSaver

/**
 * Changes applied to every selected video; untouched fields stay as they are ("No change"). The fields scroll and Apply
 * stays below them, above the keyboard: tag suggestions that come in late would push it off the screen.
 */
@Composable
fun BulkEditSheet(count: Int, onApply: (BulkChanges) -> Unit, onDismiss: () -> Unit) {
    var visibility by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var addTags by rememberSaveable(stateSaver = TagInputSaver) { mutableStateOf(TagInput()) }
    var removeTags by rememberSaveable(stateSaver = TagInputSaver) { mutableStateOf(TagInput()) }
    var isApplyAsked by rememberSaveable { mutableStateOf(false) }
    val changes = BulkChanges(visibility, category, addTags.committed().tags, removeTags.committed().tags)
    val isTagLeft = isApplyAsked && (addTags.problems + removeTags.problems).isNotEmpty()
    val apply = {
        isApplyAsked = true
        addTags = addTags.committed()
        removeTags = removeTags.committed()
        if (addTags.text.isEmpty() && removeTags.text.isEmpty()) onApply(changes)
    }
    val hasChanges = !changes.isEmpty || addTags.text.isNotBlank() || removeTags.text.isNotBlank()
    DraftSheet(
        onDismiss = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.testTag("bulk-sheet")
    ) {
        HoldsDraft(hasChanges)
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = FanousTokens.Spacing.lg).padding(top = FanousTokens.Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            Text(
                aunPlural(R.plurals.studio_bulk_title, count, count),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics {
                    heading()
                }
            )
            Text(stringResource(R.string.studio_visibility), style = MaterialTheme.typography.labelLarge)
            val options = listOf(
                null to R.string.studio_no_change,
                true to R.string.studio_visibility_public,
                false to R.string.studio_visibility_private
            )
            // As tall as the tallest: with large text a label takes two lines, and the tick gives its room to it
            val hasRoomForTick = LocalDensity.current.fontScale < LARGE_TEXT
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                options.forEachIndexed { i, (value, label) ->
                    SegmentedButton(
                        selected = visibility == value,
                        onClick = { visibility = value },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size),
                        icon = { if (hasRoomForTick) SegmentedButtonDefaults.Icon(visibility == value) },
                        modifier = Modifier.fillMaxHeight().testTag("bulk-visibility-$i")
                    ) { Text(stringResource(label), textAlign = TextAlign.Center) }
                }
            }
            CategoryPicker(category) { category = it }
            TagField(
                input = addTags,
                onChange = { addTags = it(addTags) },
                label = stringResource(R.string.studio_add_tags),
                name = "bulk-add-tags"
            )
            TagField(
                input = removeTags,
                onChange = { removeTags = it(removeTags) },
                label = stringResource(R.string.studio_remove_tags),
                name = "bulk-remove-tags",
                channelOnly = true
            )
        }
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(FanousTokens.Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            if (isTagLeft) {
                Text(
                    stringResource(net.alummahnow.feature.tags.R.string.tags_left),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("bulk-tags-left").semantics { liveRegion = LiveRegionMode.Assertive }
                )
            }
            Button(
                onClick = apply,
                enabled = hasChanges,
                modifier = Modifier.fillMaxWidth().testTag("bulk-apply")
            ) {
                Text(stringResource(R.string.studio_apply))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryPicker(value: String?, onChange: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = @Composable { v: String? ->
        when (v) {
            null -> stringResource(R.string.studio_no_change)
            VideoEdit.CLEAR -> stringResource(R.string.studio_category_none)
            else -> StudioLabels.category(v)?.let { stringResource(it) } ?: v
        }
    }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = label(value),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.studio_category)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).testTag("bulk-category")
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (listOf(null, VideoEdit.CLEAR) + VideoCategories.all).forEach { o ->
                DropdownMenuItem(text = { Text(label(o)) }, onClick = {
                    open = false
                    onChange(o)
                })
            }
        }
    }
}

/** From here on the labels beside each other need all the room. */
private const val LARGE_TEXT = 1.5f
