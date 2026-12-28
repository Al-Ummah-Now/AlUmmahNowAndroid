package net.alummahnow.feature.studio.live

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.core.bridge.studio.TagContext
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.countLabel
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.tags.TagField

// Over the picture the parts are dark in both modes, as the player's controls are.
internal val GlassFill = FanousTokens.Night.copy(alpha = 0.9f)
internal val GlassInk = FanousTokens.OnNight
internal val GlassInkMuted = FanousTokens.OnNightMuted

internal val LiveCardShape = RoundedCornerShape(FanousTokens.Radius.xl)
private val ButtonShape = RoundedCornerShape(FanousTokens.Radius.lg)
private val FieldShape = RoundedCornerShape(12.dp)

/** A label over the picture. */
@Composable
internal fun GlassPill(modifier: Modifier = Modifier, fill: Color = GlassFill, content: @Composable () -> Unit) {
    Row(
        modifier.heightIn(min = 32.dp).clip(CircleShape).background(fill).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) { content() }
}

@Composable
internal fun GlassText(text: String, modifier: Modifier = Modifier, color: Color = GlassInk) =
    Text(text, modifier, color = color, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)

/** A round button over the picture (close, switch camera): 44dp to see, 48dp to touch. */
@Composable
internal fun GlassIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Color = GlassFill,
    ink: Color = GlassInk,
    state: String? = null
) {
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .size(44.dp)
            .clip(CircleShape)
            .background(fill)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                if (state != null) stateDescription = state
            },
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp)) }
}

/** Mute, Flip, Light and Chat under the picture. [state] is spoken; [isOn] fills the circle with gold. */
@Composable
internal fun LiveControl(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isOn: Boolean = false,
    state: String? = null
) {
    val f = LocalFanous.current
    Column(
        modifier
            .widthIn(min = 64.dp)
            .clip(RoundedCornerShape(FanousTokens.Radius.lg))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { if (state != null) stateDescription = state },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(if (isOn) f.colors.primary.color else GlassFill),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = if (isOn) f.colors.onPrimary.color else GlassInk, modifier = Modifier.size(24.dp))
        }
        Text(
            label,
            color = GlassInk,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
    }
}

internal enum class LiveButtonKind { GOLD, OUTLINE, RED }

/** The page's large button. Its label takes more lines before it is cut. */
@Composable
internal fun LiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: LiveButtonKind = LiveButtonKind.GOLD,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    minHeight: Int = 52
) {
    val f = LocalFanous.current
    val ink = when (kind) {
        LiveButtonKind.GOLD -> f.colors.onPrimary
        LiveButtonKind.OUTLINE -> f.colors.textPrimary
        LiveButtonKind.RED -> f.colors.onErrorFill
    }.color
    val surface = when (kind) {
        LiveButtonKind.GOLD -> Modifier.fanousMaterial(FanousMaterialKind.Primary, ButtonShape)
        LiveButtonKind.OUTLINE -> Modifier.border(1.dp, f.colors.outline.color, ButtonShape)
        LiveButtonKind.RED -> Modifier.background(f.colors.errorFill.color, ButtonShape)
    }
    Row(
        modifier
            .heightIn(min = minHeight.dp)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .then(surface)
            .clip(ButtonShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Text(text, color = ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** End stream over the picture. */
@Composable
internal fun EndStreamButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(f.colors.errorFill.color)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("live-end"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            stringResource(R.string.studio_live_end),
            color = f.colors.onErrorFill.color,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** "LIVE 12:34", counting. */
@Composable
internal fun OnAirPill(startedAtMs: Long?, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    val clock = LocalNowMs.current
    var now by remember { mutableLongStateOf(clock()) }
    LaunchedEffect(startedAtMs, clock) {
        while (true) {
            now = clock()
            delay(MS_PER_SECOND - ((now - (startedAtMs ?: now)).coerceAtLeast(0) % MS_PER_SECOND))
        }
    }
    val elapsed = durationLabel((now - (startedAtMs ?: now)).coerceAtLeast(0) / MS_PER_SECOND)
    val spoken = aunString(R.string.studio_live_on_cd, elapsed)
    GlassPill(modifier.clearAndSetSemantics { contentDescription = spoken }.testTag("live-pill"), fill = f.colors.errorFill.color) {
        GlassText(stringResource(R.string.studio_live_on), color = f.colors.onErrorFill.color)
        GlassText(elapsed, color = f.colors.onErrorFill.color)
    }
}

@Composable
internal fun ViewersPill(viewers: Long, icon: ImageVector, modifier: Modifier = Modifier) {
    val spoken = countLabel(R.plurals.studio_live_watching, viewers)
    GlassPill(modifier.clearAndSetSemantics { contentDescription = spoken }) {
        Icon(icon, contentDescription = null, tint = GlassInk, modifier = Modifier.size(18.dp))
        GlassText(compactCount(viewers))
    }
}

/** How strong the connection is: [level] of four bars. */
@Composable
internal fun SignalBars(level: Int, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(18.dp, 14.dp)) {
        val gap = 2.dp.toPx()
        val width = (size.width - gap * (BARS - 1)) / BARS
        repeat(BARS) { i ->
            val height = size.height * (i + 1) / BARS
            drawRoundRect(
                color = color.copy(alpha = if (i < level) 1f else 0.25f),
                topLeft = Offset(i * (width + gap), size.height - height),
                size = Size(width, height),
                cornerRadius = CornerRadius(1.dp.toPx())
            )
        }
    }
}

/** A field's name above it. */
@Composable
internal fun LiveLabel(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier,
    color = LocalFanous.current.colors.textSecondary.color,
    fontSize = 13.sp,
    lineHeight = 20.sp
)

@Composable
internal fun Modifier.liveField(shape: Shape = FieldShape, isWrong: Boolean = false): Modifier {
    val f = LocalFanous.current
    return heightIn(min = 48.dp)
        .clip(shape)
        .background(f.colors.background.color.copy(alpha = FIELD_ALPHA))
        .border(1.dp, (if (isWrong) f.colors.errorText else f.colors.outline).color, shape)
}

@Composable
internal fun LiveTextField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    problem: String? = null,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: (() -> Unit)? = null,
    lines: IntRange = 1..1
) {
    val f = LocalFanous.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.semantics {
            contentDescription = label
            if (problem != null) error(problem)
        },
        singleLine = lines.last == 1,
        minLines = lines.first,
        maxLines = lines.last,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = f.colors.textPrimary.color).ownDirection(),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = imeAction),
        keyboardActions = onImeAction?.let { KeyboardActions(onAny = { it() }) } ?: KeyboardActions.Default,
        decorationBox = { field ->
            Box(
                Modifier.fillMaxWidth().liveField(isWrong = problem != null).padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty() && hint != null) {
                    Text(
                        hint,
                        Modifier.clearAndSetSemantics { },
                        style = MaterialTheme.typography.bodyLarge,
                        color = f.colors.textMuted.color
                    )
                }
                field()
            }
        }
    )
}

/** One of a few choices: a field that opens a menu. */
@Composable
internal fun <T> LiveChoice(
    label: String,
    icon: ImageVector,
    selected: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit = {}
) {
    val f = LocalFanous.current
    var isOpen by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LiveLabel(label, Modifier.clearAndSetSemantics { })
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .liveField()
                    .clickable(enabled = options.isNotEmpty()) {
                        onOpen()
                        isOpen = true
                    }
                    .semantics(mergeDescendants = true) {
                        role = Role.DropdownList
                        contentDescription = label
                        stateDescription = selected
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(
                    selected,
                    Modifier.weight(1f).clearAndSetSemantics { },
                    color = f.colors.textPrimary.color,
                    style = MaterialTheme.typography.bodyLarge
                )
                Icon(
                    Icons.Outlined.KeyboardArrowDown,
                    contentDescription = null,
                    tint = f.colors.textPrimary.color,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
                options.forEach { (value, name) ->
                    DropdownMenuItem(text = { Text(name) }, onClick = {
                        isOpen = false
                        onSelect(value)
                    })
                }
            }
        }
    }
}

/** Title, who can watch and the chat: what the server knows about a stream before it starts. */
@Composable
internal fun LiveTitleField(draft: LiveStreamDraft, isTitleMissing: Boolean, onDraft: ((LiveStreamDraft) -> LiveStreamDraft) -> Unit) {
    val label = stringResource(R.string.studio_live_title)
    val missing = stringResource(R.string.studio_live_title_missing)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LiveLabel(label, Modifier.clearAndSetSemantics { })
        LiveTextField(
            draft.title,
            { text -> onDraft { it.copy(title = text) } },
            label,
            Modifier.testTag("live-title"),
            problem = missing.takeIf { isTitleMissing }
        )
        if (isTitleMissing) LiveProblemText(missing)
    }
}

@Composable
internal fun LiveDescriptionField(draft: LiveStreamDraft, onDraft: ((LiveStreamDraft) -> LiveStreamDraft) -> Unit) {
    val label = stringResource(R.string.studio_field_description)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LiveLabel(label, Modifier.clearAndSetSemantics { })
        LiveTextField(
            draft.description.orEmpty(),
            { text -> onDraft { it.copy(description = text) } },
            label,
            Modifier.testTag("live-description"),
            imeAction = ImeAction.Default,
            lines = 2..4
        )
    }
}

/** The stream's tags. Suggestions come from its title and description. */
@Composable
internal fun LiveTagsField(draft: LiveStreamDraft, onDraft: ((LiveStreamDraft) -> LiveStreamDraft) -> Unit) {
    val label = stringResource(R.string.studio_field_tags)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LiveLabel(label, Modifier.clearAndSetSemantics { })
        TagField(
            input = draft.tags ?: TagInput(),
            onChange = { change -> onDraft { it.copy(tags = change(it.tags ?: TagInput())) } },
            label = label,
            name = "live-tags",
            about = remember(draft.title, draft.description) { TagContext.of(listOf(draft.title), draft.description.orEmpty()) },
            isStream = true,
            frame = { isWrong -> Modifier.liveField(isWrong = isWrong) }
        )
    }
}

@Composable
internal fun WhoCanWatch(draft: LiveStreamDraft, onDraft: ((LiveStreamDraft) -> LiveStreamDraft) -> Unit, modifier: Modifier = Modifier) {
    val everyone = stringResource(R.string.studio_live_public)
    val nobody = stringResource(R.string.studio_live_private)
    LiveChoice(
        label = stringResource(R.string.studio_live_who),
        icon = if (draft.isPrivate) Icons.Outlined.Lock else Icons.Outlined.Public,
        selected = if (draft.isPrivate) nobody else everyone,
        options = listOf(false to everyone, true to nobody),
        onSelect = { isPrivate -> onDraft { it.copy(isPrivate = isPrivate) } },
        modifier = modifier.testTag("live-who")
    )
}

@Composable
internal fun ChatSwitch(isOn: Boolean, onChange: (Boolean) -> Unit) {
    val f = LocalFanous.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(isOn, role = Role.Switch, onValueChange = onChange)
            .testTag("live-chat-switch"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.studio_live_chat_switch),
            Modifier.weight(1f),
            color = f.colors.textPrimary.color,
            style = MaterialTheme.typography.bodyLarge
        )
        Switch(
            checked = isOn,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedThumbColor = Color.White,
                uncheckedTrackColor = Color.Transparent,
                uncheckedBorderColor = f.colors.outline.color,
                uncheckedThumbColor = f.colors.outline.color
            )
        )
    }
}

/** A plain fact beside a mark. Material's primary, here and in the fields, is a colour that stays visible in light mode. */
@Composable
internal fun LiveNote(text: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Outlined.Info) {
    val f = LocalFanous.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(text, color = f.colors.textSecondary.color, fontSize = 13.sp, lineHeight = 20.sp)
    }
}

/** What went wrong, read out when it appears. */
@Composable
internal fun LiveProblemText(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.testTag("live-problem").semantics { liveRegion = LiveRegionMode.Assertive },
    color = LocalFanous.current.colors.errorText.color,
    style = MaterialTheme.typography.bodyMedium
)

/** A question or a message over the page. What is behind it is covered, and the page hides it from TalkBack. */
@Composable
internal fun LiveDialog(title: String, tag: String, onDismiss: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    val f = LocalFanous.current
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = SCRIM_ALPHA))
            // Pointer input, not a click action: TalkBack must not find a button without a name here
            .pointerInput(onDismiss) { detectTapGestures { onDismiss?.invoke() } },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .padding(28.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .fanousMaterial(FanousMaterialKind.Card, LiveCardShape)
                .pointerInput(Unit) { detectTapGestures { } }
                .semantics { paneTitle = title }
                .testTag(tag)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                title,
                Modifier.semantics { heading() },
                color = f.colors.textPrimary.color,
                fontSize = 20.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

@Composable
internal fun LiveDialogText(text: String) =
    Text(text, color = LocalFanous.current.colors.textSecondary.color, fontSize = 15.sp, lineHeight = 24.sp)

private const val DISABLED_ALPHA = 0.45f
private const val FIELD_ALPHA = 0.55f
private const val SCRIM_ALPHA = 0.62f
private const val BARS = 4
private const val MS_PER_SECOND = 1_000L
