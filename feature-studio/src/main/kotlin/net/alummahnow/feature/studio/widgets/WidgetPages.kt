package net.alummahnow.feature.studio.widgets

import android.util.SizeF
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.widgets.WidgetChannel
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.core.bridge.studio.widgets.WidgetSession
import net.alummahnow.core.bridge.studio.widgets.WidgetSnapshot
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FanousChip
import net.alummahnow.design.components.FanousChipRow
import net.alummahnow.design.components.FanousHeaderBar
import net.alummahnow.design.components.FanousHeaderButton
import net.alummahnow.design.components.FanousHeaderTitle
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.channels.ChannelAvatar

/** What the Widgets page does. */
class WidgetsPageActions(
    val onBack: () -> Unit,
    /** Null when the launcher takes no widgets from apps: then the page says how to add one by hand. */
    val onAdd: ((WidgetKind) -> Unit)?,
    val onPace: (WidgetPace) -> Unit,
    val onRefresh: () -> Unit
)

/** Every widget as it looks, a way to add it, and how often they all update. */
@Composable
fun WidgetsScreen(
    pace: WidgetPace,
    placed: Map<WidgetKind, Int>,
    sample: (WidgetKind, SizeF) -> RemoteViews,
    actions: WidgetsPageActions,
    modifier: Modifier = Modifier
) {
    val below = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            PageHeader(stringResource(R.string.studio_widget_title), actions.onBack)
            LazyVerticalGrid(
                GridCells.Adaptive(CARD),
                Modifier.fillMaxSize().testTag("widgets-page"),
                contentPadding = with(FanousTokens.Spacing) { PaddingValues(start = lg, top = lg, end = lg, bottom = lg + below) },
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { Intro(byHand = actions.onAdd == null) }
                item(span = { GridItemSpan(maxLineSpan) }) { PaceCard(pace, placed.values.sum() > 0, actions) }
                items(WidgetKind.entries, key = { it.name }) { kind -> KindCard(kind, placed[kind] ?: 0, sample, actions.onAdd) }
            }
        }
    }
}

@Composable
private fun PageHeader(title: String, onBack: () -> Unit) {
    FanousHeaderBar {
        FanousHeaderButton(
            onBack,
            contentDescription = stringResource(R.string.studio_back_cd),
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            outlined = false,
            modifier = Modifier.testTag("widgets-back")
        )
        FanousHeaderTitle(title, Modifier.weight(1f))
    }
}

@Composable
private fun Intro(byHand: Boolean) {
    val quiet = LocalFanous.current.colors.textSecondary.color
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        Text(stringResource(R.string.studio_widget_intro), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(if (byHand) R.string.studio_widget_add_by_hand else R.string.studio_widget_change_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = quiet
        )
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    color = LocalFanous.current.colors.textPrimary.color,
    modifier = modifier.semantics { heading() }
)

@Composable
private fun PaceCard(pace: WidgetPace, any: Boolean, actions: WidgetsPageActions) {
    val quiet = LocalFanous.current.colors.textSecondary.color
    FanousCard(Modifier.fillMaxWidth().testTag("widget-pace")) {
        Title(stringResource(R.string.studio_widget_pace_title))
        Text(
            stringResource(R.string.studio_widget_pace_note),
            style = MaterialTheme.typography.bodyMedium,
            color = quiet,
            modifier = Modifier.padding(vertical = FanousTokens.Spacing.xs)
        )
        BoxWithConstraints {
            val columns = if (maxWidth >= TWO_COLUMNS) 2 else 1
            Column(Modifier.selectableGroup()) {
                // Down the first column, then the second.
                val rows = (WidgetPace.entries.size + columns - 1) / columns
                repeat(rows) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)) {
                        repeat(columns) { column ->
                            val choice = WidgetPace.entries[row + column * rows]
                            Choice(
                                label = if (choice.minutes == null) stringResource(choice.label) else aunString(choice.label, choice.said),
                                note = if (choice == WidgetPace.LIVE) stringResource(R.string.studio_widget_pace_live_note) else null,
                                selected = pace == choice,
                                onClick = { actions.onPace(choice) },
                                modifier = Modifier.weight(1f).testTag("pace-${choice.name}")
                            )
                        }
                    }
                }
            }
        }
        if (any) {
            FanousButton(
                stringResource(R.string.studio_widget_update_now),
                actions.onRefresh,
                Modifier.padding(top = FanousTokens.Spacing.sm).testTag("widgets-update-now")
            )
        }
    }
}

/** The number in "Every 15 minutes" and "Every 3 hours". */
private val WidgetPace.said: Int get() = minutes.let { if (it == null || it < MINUTES_IN_HOUR) it ?: 0 else it / MINUTES_IN_HOUR }

@Composable
private fun Choice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
    leading: (@Composable () -> Unit)? = null
) {
    Row(
        modifier
            .heightIn(min = 48.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = FanousTokens.Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        RadioButton(selected, onClick = null)
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge.ownDirection(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note != null) {
                Text(note, style = MaterialTheme.typography.bodySmall, color = LocalFanous.current.colors.textSecondary.color)
            }
        }
    }
}

@Composable
private fun KindCard(kind: WidgetKind, placed: Int, sample: (WidgetKind, SizeF) -> RemoteViews, onAdd: ((WidgetKind) -> Unit)?) {
    val quiet = LocalFanous.current.colors.textSecondary.color
    val label = stringResource(kind.label)
    FanousCard(Modifier.fillMaxWidth().testTag("widget-${kind.name}")) {
        Title(label)
        Text(
            stringResource(kind.about),
            style = MaterialTheme.typography.bodyMedium,
            color = quiet,
            modifier = Modifier.padding(bottom = FanousTokens.Spacing.md)
        )
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            WidgetPicture(kind, minOf(maxWidth, kind.usual.width.dp), sample)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = FanousTokens.Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            if (onAdd != null) {
                val spoken = aunString(R.string.studio_widget_add_cd, label)
                FanousButton(
                    stringResource(R.string.studio_widget_add),
                    { onAdd(kind) },
                    Modifier.semantics { contentDescription = spoken }.testTag("add-${kind.name}"),
                    kind = FanousButtonKind.Primary
                )
            }
            if (placed > 0) {
                Text(
                    aunString(R.string.studio_widget_on_home, numberLabel(placed.toLong())),
                    style = MaterialTheme.typography.bodySmall,
                    color = quiet
                )
            }
        }
    }
}

/** The widget itself, with example numbers: what the launcher will draw. */
@Composable
private fun WidgetPicture(kind: WidgetKind, width: Dp, sample: (WidgetKind, SizeF) -> RemoteViews) {
    val spoken = stringResource(R.string.studio_widget_sample_note)
    val look = LocalFanous.current.dark
    val views = remember(kind, width, look, currentLocale()) { sample(kind, SizeF(width.value, kind.usual.height)) }
    AndroidView(
        factory = { FrameLayout(it) },
        // Read as one sentence; the figures are nobody's.
        modifier = Modifier.size(width, kind.usual.height.dp).clearAndSetSemantics { contentDescription = spoken },
        update = { frame ->
            frame.removeAllViews()
            frame.addView(views.apply(frame.context, frame))
        }
    )
}

/** Which channels a widget may be of, and what was chosen. */
class WidgetConfigActions(
    val onBack: () -> Unit,
    val onUpdates: () -> Unit,
    val onOpenStudio: () -> Unit,
    val onSave: (WidgetChoice) -> Unit
)

/** The widget's own channel and period: when it is placed, and again whenever the person wants another. */
@Composable
fun WidgetConfigScreen(
    kind: WidgetKind,
    chosen: WidgetChoice,
    snapshot: WidgetSnapshot,
    actions: WidgetConfigActions,
    modifier: Modifier = Modifier
) {
    var channelId by rememberSaveable { mutableStateOf(chosen.channelId) }
    var days by rememberSaveable { mutableStateOf(chosen.period.days) }
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            PageHeader(stringResource(R.string.studio_widget_config_title), actions.onBack)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier
                        .widthIn(max = FORM)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(FanousTokens.Spacing.lg)
                        .testTag("widget-config"),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
                ) {
                    Column {
                        Title(stringResource(kind.label))
                        Text(
                            stringResource(kind.about),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalFanous.current.colors.textSecondary.color
                        )
                    }
                    Channels(kind, channelId, snapshot, actions) { channelId = it }
                    if (kind.hasPeriod) {
                        FanousCard(Modifier.fillMaxWidth()) {
                            Title(stringResource(R.string.studio_widget_config_period), Modifier.padding(bottom = FanousTokens.Spacing.sm))
                            FanousChipRow(sidePadding = 0.dp) {
                                WidgetPeriod.entries.forEach { period ->
                                    FanousChip(
                                        aunString(period.label, period.days),
                                        selected = period.days == days,
                                        onClick = { days = period.days },
                                        modifier = Modifier.testTag("period-${period.days}")
                                    )
                                }
                            }
                        }
                    }
                    UpdatesLink(actions.onUpdates)
                    FanousButton(
                        stringResource(R.string.studio_widget_config_save),
                        { actions.onSave(WidgetChoice(channelId, WidgetPeriod.ofDays(days))) },
                        Modifier.fillMaxWidth().testTag("widget-save"),
                        kind = FanousButtonKind.Primary
                    )
                }
            }
        }
    }
}

/** Nothing to choose for a person with one channel: it is not mentioned. */
@Composable
private fun ColumnScope.Channels(
    kind: WidgetKind,
    chosen: String?,
    snapshot: WidgetSnapshot,
    actions: WidgetConfigActions,
    onChoose: (String?) -> Unit
) {
    if (snapshot.session != WidgetSession.SIGNED_IN) {
        FanousCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.studio_widget_config_signed_out), Modifier.padding(bottom = FanousTokens.Spacing.md))
            FanousButton(stringResource(R.string.studio_widget_open_studio), actions.onOpenStudio)
        }
        return
    }
    val channels = snapshot.channels
    if (channels == null) {
        if (snapshot.channelsProblem == null) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        } else {
            FanousCard(Modifier.fillMaxWidth()) { Text(stringResource(R.string.studio_widget_config_channels_failed)) }
        }
        return
    }
    if (channels.size < 2) return
    val language = currentLocale().language
    FanousCard(Modifier.fillMaxWidth()) {
        Title(stringResource(R.string.studio_widget_config_channel))
        Column(Modifier.selectableGroup()) {
            Choice(
                stringResource(R.string.studio_widget_config_follow),
                selected = chosen == null,
                onClick = { onChoose(null) },
                modifier = Modifier.fillMaxWidth().testTag("channel-open")
            )
            channels.filter { if (kind == WidgetKind.LIVE) it.seesLive else it.seesAnalytics }.forEach { channel ->
                Choice(
                    channel.localizedName(language),
                    selected = chosen == channel.id,
                    onClick = { onChoose(channel.id) },
                    modifier = Modifier.fillMaxWidth().testTag("channel-${channel.id}"),
                    leading = { ChannelAvatar(channel.shown(), AVATAR) }
                )
            }
        }
    }
}

private fun WidgetChannel.shown() = StudioChannel(id = id, name = name, nameLocalized = nameLocalized, avatarUrl = avatarUrl)

/** How often the widgets update is one setting for all of them, on their own page. */
@Composable
private fun UpdatesLink(onClick: () -> Unit) {
    val f = LocalFanous.current
    Row(
        Modifier
            .fillMaxWidth()
            .border(BorderStroke(1.dp, f.colors.outline.color), MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = FanousTokens.Spacing.lg)
            .testTag("widget-updates"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.studio_widget_pace_title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = f.colors.textSecondary.color)
    }
}

private val CARD = 320.dp
private val FORM = 640.dp
private val TWO_COLUMNS = 600.dp
private const val AVATAR = 36
private const val MINUTES_IN_HOUR = 60
