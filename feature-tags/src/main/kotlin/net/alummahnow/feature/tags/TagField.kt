package net.alummahnow.feature.tags

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.studio.TagContext
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.TagProblem
import net.alummahnow.core.bridge.studio.TagRules
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.theme.FanousTokens

/** For a form without a view model: the box survives a rotation. */
val TagInputSaver: Saver<TagInput, Any> = listSaver(
    save = { listOf(it.text) + it.tags },
    restore = { TagInput(it.drop(1), it.first()) }
)

/** The form's own look for the box: it draws the border and its label is the form's. */
fun interface TagBoxFrame {
    @Composable
    fun modifier(isWrong: Boolean): Modifier
}

/**
 * The tag box of every form: its tags as chips, the text being typed after them, and suggestions below. The rules are
 * [TagInput]'s; the form keeps the [input] and commits it again when it is saved.
 *
 * [about] is what "From this video" looks in; null where there is no single item (a bulk edit). [channelOnly] suggests
 * only the channel's own tags. Its nodes are tagged with [name].
 */
@Composable
fun TagField(
    input: TagInput,
    onChange: ((TagInput) -> TagInput) -> Unit,
    label: String,
    name: String,
    modifier: Modifier = Modifier,
    about: TagContext? = null,
    isStream: Boolean = false,
    channelOnly: Boolean = false,
    frame: TagBoxFrame? = null
) {
    val assist = rememberTagAssist(input, about)
    val groups = assist.groups(input, channelOnly)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        TagBox(input, onChange, label, name, frame)
        Messages(input.problems, name)
        val isTyping = input.query.isNotEmpty()
        if (groups.fromItem.isNotEmpty() || assist.isLooking) {
            Group(
                stringResource(if (isStream) R.string.tags_from_stream else R.string.tags_from_video),
                "$name-item",
                addAll = groups.fromItem.map { it.tag }.takeIf { it.size > 1 && !isTyping },
                onAddAll = { all -> onChange { it.pickAll(all) } }
            ) {
                groups.fromItem.forEach { suggestion ->
                    SuggestionChip(
                        suggestion.tag,
                        detail = null,
                        note = sourceName(suggestion.source),
                        onAdd = { onChange { it.pick(suggestion.tag, replacesTyped = isTyping) } },
                        onDismiss = { assist.dismiss(suggestion.tag) }
                    )
                }
                if (assist.isLooking) {
                    Text(
                        stringResource(R.string.tags_looking),
                        Modifier.align(Alignment.CenterVertically).testTag("$name-looking"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (groups.offers.isNotEmpty()) {
            Group(
                stringResource(R.string.tags_other_language),
                "$name-offers",
                addAll = groups.offers.mapNotNull { it.counterpart }.takeIf { it.size > 1 },
                onAddAll = { all -> onChange { it.pickAll(all) } },
                isAnnounced = true
            ) {
                groups.offers.forEach { offer ->
                    val tag = offer.counterpart ?: return@forEach
                    SuggestionChip(
                        tag,
                        detail = languageName(offer.language),
                        note = null,
                        onAdd = { onChange { it.pick(tag) } },
                        onDismiss = { assist.dismiss(tag) }
                    )
                }
            }
        }
        if (groups.own.isNotEmpty()) {
            Group(stringResource(if (isTyping) R.string.tags_suggested else R.string.tags_of_channel), "$name-own") {
                groups.own.forEach { suggestion ->
                    SuggestionChip(
                        suggestion.tag,
                        detail = null,
                        note = sourceName(suggestion.source),
                        onAdd = { onChange { it.pick(suggestion.tag, replacesTyped = isTyping) } },
                        onDismiss = { assist.dismiss(suggestion.tag) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TagBox(
    input: TagInput,
    onChange: ((TagInput) -> TagInput) -> Unit,
    label: String,
    name: String,
    frame: TagBoxFrame?
) {
    val interactions = remember { MutableInteractionSource() }
    val isWrong = input.problems.isNotEmpty()
    val problem = problemText(input.problems)
    var wasFocused by remember { mutableStateOf(false) }
    val commit = { onChange(TagInput::committed) }
    // Each language in its own order, and all of it from the side the chips come from
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface).ownDirection()
        .copy(textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textWidth = remember(input.text, textStyle, density, measurer) {
        with(density) { measurer.measure(input.text, textStyle, maxLines = 1, softWrap = false).size.width.toDp() } + CURSOR
    }.coerceAtLeast(TEXT_AT_LEAST)
    val inView = remember { BringIntoViewRequester() }
    val isFocused by interactions.collectIsFocusedAsState()
    val keyboard = WindowInsets.ime.getBottom(density)
    LaunchedEffect(isFocused, keyboard) {
        if (!isFocused) return@LaunchedEffect
        // Once the form has made room for the keyboard: on a small screen the box could be left behind its edge
        withFrameNanos { }
        inView.bringIntoView()
    }
    BasicTextField(
        value = input.text,
        onValueChange = { text -> onChange { it.typed(text) } },
        modifier = Modifier
            .bringIntoViewRequester(inView)
            // Half of the label stands above the border, as in the form's other fields
            .padding(top = if (frame == null) LABEL_ABOVE else 0.dp)
            .fillMaxWidth()
            .onFocusChanged {
                if (wasFocused && !it.isFocused && input.text.isNotEmpty()) commit()
                wasFocused = it.isFocused
            }
            .onPreviewKeyEvent { event ->
                when {
                    event.type != KeyEventType.KeyDown -> false
                    event.key == Key.Enter || event.key == Key.NumPadEnter -> true.also { commit() }
                    event.key == Key.Backspace && input.text.isEmpty() && input.tags.isNotEmpty() -> {
                        // Holding the key empties the text and stops there
                        if (!event.isRepeat) onChange(TagInput::withoutLast)
                        true
                    }
                    else -> false
                }
            }
            .semantics {
                if (frame != null) contentDescription = label
                if (problem != null) error(problem)
            }
            .testTag(name),
        textStyle = textStyle,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        // Not a single line: a tag too long to add is seen whole. Enter still adds
        maxLines = TEXT_LINES,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        interactionSource = interactions,
        decorationBox = { field ->
            val content = @Composable {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
                ) {
                    input.tags.forEach { tag -> TagChip(tag, onRemove = { onChange { it.without(tag) } }) }
                    // Beside the last chip while the text fits there, else on a line of its own
                    Box(
                        Modifier.weight(1f).widthIn(min = textWidth).heightIn(min = if (input.tags.isEmpty()) 0.dp else CHIP),
                        contentAlignment = Alignment.CenterStart
                    ) { field() }
                }
            }
            if (frame != null) {
                Box(
                    frame.modifier(isWrong).fillMaxWidth().padding(horizontal = FanousTokens.Spacing.md, vertical = FanousTokens.Spacing.md)
                ) { content() }
            } else {
                OutlinedTextFieldDefaults.DecorationBox(
                    // With tags in it the box is not empty, and its label is at the top
                    value = input.text.ifEmpty { input.tags.firstOrNull().orEmpty() },
                    innerTextField = content,
                    enabled = true,
                    singleLine = false,
                    visualTransformation = VisualTransformation.None,
                    interactionSource = interactions,
                    isError = isWrong,
                    label = { Text(label) }
                )
            }
        }
    )
}

private val KeyEvent.isRepeat: Boolean get() = nativeKeyEvent.repeatCount > 0

@Composable
private fun problemText(problems: Set<TagProblem>): String? = when {
    TagProblem.TOO_LONG in problems -> tooLongText()
    TagProblem.TOO_MANY in problems -> tooManyText()
    else -> null
}

@Composable
private fun tooLongText(): String = aunString(
    R.string.tags_too_long,
    aunPlural(net.alummahnow.design.R.plurals.aun_characters, TagRules.MAX_LENGTH, TagRules.MAX_LENGTH)
)

@Composable
private fun tooManyText(): String =
    aunString(R.string.tags_too_many, aunPlural(R.plurals.tags_count, TagRules.MAX_COUNT, TagRules.MAX_COUNT))

@Composable
private fun Messages(problems: Set<TagProblem>, name: String) {
    if (problems.isEmpty()) {
        Text(
            stringResource(R.string.tags_hint),
            Modifier.padding(horizontal = FanousTokens.Spacing.lg),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (TagProblem.TOO_LONG in problems) Problem(tooLongText(), "$name-too-long")
    if (TagProblem.TOO_MANY in problems) Problem(tooManyText(), "$name-too-many")
}

@Composable
private fun Problem(text: String, tag: String) = Text(
    text,
    Modifier.padding(horizontal = FanousTokens.Spacing.lg).testTag(tag).semantics { liveRegion = LiveRegionMode.Polite },
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.error
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Group(
    title: String,
    tag: String,
    addAll: List<String>? = null,
    onAddAll: (List<String>) -> Unit = {},
    isAnnounced: Boolean = false,
    chips: @Composable androidx.compose.foundation.layout.FlowRowScope.() -> Unit
) {
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
        Row(Modifier.heightIn(min = HEADING), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                Modifier.weight(1f).then(if (isAnnounced) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (addAll != null) {
                FanousButton(
                    stringResource(R.string.tags_add_all),
                    { onAddAll(addAll) },
                    Modifier.testTag("$tag-all"),
                    kind = FanousButtonKind.Ghost,
                    small = true
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
            content = chips
        )
    }
}

private const val TEXT_LINES = 4
private val TEXT_AT_LEAST = 72.dp
private val CURSOR = 4.dp
private val LABEL_ABOVE = 8.dp

/** With its button or without, a heading stands as far from the group before it. */
private val HEADING = 48.dp
