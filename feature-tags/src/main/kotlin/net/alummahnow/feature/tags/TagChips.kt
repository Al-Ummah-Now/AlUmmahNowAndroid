package net.alummahnow.feature.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.alummahnow.core.bridge.studio.TagSource
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** A tag on the item. A long one ends in "…"; long press shows it whole, and TalkBack reads it whole. */
@Composable
internal fun TagChip(tag: String, onRemove: () -> Unit) {
    val f = LocalFanous.current
    Row(
        // A touch on a chip is not one on the text field around it, whose menu a long press opens
        Modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
            .clip(CircleShape).background(f.colors.surfaceRaised.color).border(1.dp, f.colors.outline.color, CircleShape),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WithTooltip(tag, Modifier.weight(1f, fill = false)) {
            // A node of its own, not part of the text field's
            Row(Modifier.heightIn(min = CHIP).semantics(mergeDescendants = true) { }.padding(start = 14.dp), ChipContent, Center) {
                TagText(tag)
            }
        }
        Cross(aunString(R.string.tags_remove_cd, isolate(tag)), "tag-remove-$tag", onRemove)
    }
}

/** A tag that is offered: tapping it adds it. [detail] is shown beside it, [note] only in its label and tooltip. */
@Composable
internal fun SuggestionChip(tag: String, detail: String?, note: String?, onAdd: () -> Unit, onDismiss: () -> Unit) {
    val f = LocalFanous.current
    val own = isolate(tag)
    val description = listOfNotNull(aunString(R.string.tags_add_cd, own), detail, note).joinToString(". ")
    Row(Modifier.clip(CircleShape).border(1.dp, f.colors.outline.color, CircleShape), verticalAlignment = Alignment.CenterVertically) {
        WithTooltip(listOfNotNull(own, detail, note).joinToString("\n"), Modifier.weight(1f, fill = false)) {
            Row(
                Modifier
                    .heightIn(min = CHIP)
                    .clickable(role = Role.Button, onClick = onAdd)
                    .semantics { contentDescription = description }
                    .testTag("tag-add-$tag")
                    .padding(start = 10.dp),
                ChipContent,
                Center
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = f.colors.textSecondary.color, modifier = Modifier.size(18.dp))
                TagText(tag, Modifier.clearAndSetSemantics { })
                if (detail != null) {
                    Text(
                        AunFormat.separator(currentLocale()).trim() + " " + detail,
                        Modifier.clearAndSetSemantics { },
                        color = f.colors.textMuted.color,
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }
            }
        }
        Cross(aunString(R.string.tags_dismiss_cd, own), "tag-dismiss-$tag", onDismiss)
    }
}

@Composable
private fun RowScope.TagText(tag: String, modifier: Modifier = Modifier) = Text(
    tag,
    modifier.weight(1f, fill = false),
    color = LocalFanous.current.colors.textPrimary.color,
    style = TextStyle(fontSize = 14.sp).ownDirection(),
    maxLines = 1,
    overflow = TextOverflow.Ellipsis
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WithTooltip(text: String, modifier: Modifier, content: @Composable () -> Unit) = TooltipBox(
    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
    tooltip = { PlainTooltip { Text(text, style = TextStyle(fontSize = 14.sp).ownDirection()) } },
    state = rememberTooltipState(),
    modifier = modifier,
    content = content
)

@Composable
private fun Cross(description: String, tag: String, onClick: () -> Unit) = Box(
    Modifier.size(CHIP).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = description }.testTag(tag),
    contentAlignment = Alignment.Center
) {
    val tint = LocalFanous.current.colors.textSecondary.color
    Icon(Icons.Filled.Close, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
}

@Composable
internal fun languageName(language: String?): String? = when (language) {
    "ar" -> stringResource(R.string.tags_arabic)
    "en" -> stringResource(R.string.tags_english)
    else -> null
}

@Composable
internal fun sourceName(source: TagSource?): String? = when (source) {
    TagSource.TITLE -> R.string.tags_source_title
    TagSource.DESCRIPTION -> R.string.tags_source_description
    TagSource.TRANSCRIPT -> R.string.tags_source_transcript
    TagSource.TRANSLATION -> R.string.tags_source_translation
    TagSource.CHANNEL -> R.string.tags_source_channel
    TagSource.GLOSSARY -> R.string.tags_source_glossary
    null -> null
}?.let { stringResource(it) }

internal val CHIP = 40.dp
private val ChipContent = Arrangement.spacedBy(6.dp)
private val Center = Alignment.CenterVertically
