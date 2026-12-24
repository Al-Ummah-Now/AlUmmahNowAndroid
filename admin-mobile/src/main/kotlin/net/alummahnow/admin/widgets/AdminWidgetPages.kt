package net.alummahnow.admin.widgets

import android.util.SizeF
import android.widget.RemoteViews
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.alummahnow.admin.R
import net.alummahnow.admin.board.BoardCard
import net.alummahnow.admin.board.CardGrid
import net.alummahnow.admin.board.ChoiceRow
import net.alummahnow.admin.board.PERIODS
import net.alummahnow.admin.board.muted
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.listLabel
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.widgets.R as WidgetR
import net.alummahnow.widgets.WidgetPace
import net.alummahnow.widgets.WidgetPicture

/** What the Widgets page shows and does. */
class AdminWidgetsPage(
    val pace: WidgetPace,
    val placed: Map<AdminWidgetKind, Int>,
    val sample: (AdminWidgetKind, SizeF) -> RemoteViews,
    /** Null when the launcher takes no widgets from apps: then the page says how to add one by hand. */
    val onAdd: ((AdminWidgetKind) -> Unit)?,
    val onPace: (WidgetPace) -> Unit,
    val onRefresh: () -> Unit
)

/** How often the widgets update, what to expect of them, and every one of them as it looks with a way to add it. */
@Composable
internal fun WidgetsPage(page: AdminWidgetsPage) {
    CardGrid(Modifier.testTag("page-widgets")) {
        item { PaceCard(page) }
        item { ExpectCard(byHand = page.onAdd == null) }
        items(AdminWidgetKind.entries, key = { it.name }) { KindCard(it, page) }
    }
}

@Composable
private fun PaceCard(page: AdminWidgetsPage) {
    BoardCard(stringResource(WidgetR.string.widget_pace_title), Icons.Outlined.Update, Modifier.testTag("widget-pace")) {
        Quiet(stringResource(WidgetR.string.widget_pace_note))
        Column(Modifier.selectableGroup()) {
            WidgetPace.entries.forEach { pace ->
                ChoiceRow(
                    if (pace.minutes == null) stringResource(pace.label) else aunString(pace.label, pace.said),
                    selected = page.pace == pace,
                    Modifier.testTag("pace-${pace.name.lowercase()}"),
                    about = if (pace == WidgetPace.LIVE) stringResource(R.string.admin_widgets_pace_live_note) else null
                ) { page.onPace(pace) }
            }
        }
        if (page.placed.values.sum() > 0) {
            FanousButton(stringResource(WidgetR.string.widget_update_now), page.onRefresh, Modifier.testTag("widgets-update-now"))
        }
    }
}

@Composable
private fun ExpectCard(byHand: Boolean) {
    BoardCard(stringResource(R.string.admin_widgets_expect), Icons.Outlined.Info) {
        Quiet(aunString(R.string.admin_widgets_system, LEAST_MINUTES))
        Quiet(stringResource(R.string.admin_widgets_private))
        if (byHand) Quiet(stringResource(WidgetR.string.widget_add_by_hand))
        Quiet(stringResource(R.string.admin_widgets_change_hint))
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = muted)

@Composable
private fun KindCard(kind: AdminWidgetKind, page: AdminWidgetsPage) {
    val label = stringResource(kind.label)
    BoardCard(label, Icons.Outlined.Widgets, Modifier.testTag("widget-${kind.name.lowercase()}")) {
        Quiet(stringResource(kind.about))
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            WidgetPicture(kind, minOf(maxWidth, kind.usual.width.dp), stringResource(R.string.admin_widgets_sample)) {
                page.sample(kind, it)
            }
        }
        val placed = page.placed[kind] ?: 0
        if (page.onAdd == null && placed == 0) return@BoardCard
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
            page.onAdd?.let { onAdd ->
                val spoken = aunString(WidgetR.string.widget_add_cd, label)
                FanousButton(
                    stringResource(WidgetR.string.widget_add),
                    { onAdd(kind) },
                    Modifier.semantics { contentDescription = spoken }.testTag("add-${kind.name.lowercase()}"),
                    kind = FanousButtonKind.Primary
                )
            }
            if (placed > 0) {
                Text(
                    aunString(WidgetR.string.widget_on_home, numberLabel(placed.toLong())),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted
                )
            }
        }
    }
}

/** The widget's own period, or what the overview shows: when it is placed, and again whenever the person wants another. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminWidgetConfigScreen(
    kind: AdminWidgetKind,
    chosen: AdminWidgetChoice,
    onBack: () -> Unit,
    onSave: (AdminWidgetChoice) -> Unit,
    modifier: Modifier = Modifier
) {
    var days by rememberSaveable { mutableStateOf(chosen.days) }
    var preset by rememberSaveable { mutableStateOf(chosen.preset) }
    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(WidgetR.string.widget_config_title), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = FORM).fillMaxWidth().verticalScroll(rememberScrollState()).padding(FanousTokens.Spacing.lg)
                    .testTag("widget-config"),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
            ) {
                Column {
                    Text(stringResource(kind.label), style = MaterialTheme.typography.headlineSmall)
                    Quiet(stringResource(kind.about))
                }
                if (kind == AdminWidgetKind.OVERVIEW) {
                    Choices(R.string.admin_widgets_preset, Icons.Outlined.Dashboard, AdminWidgetPreset.entries, preset, { preset = it }) {
                        Said(it.name, stringResource(it.label), listLabel(it.kinds.map { one -> stringResource(one.label) }))
                    }
                } else if (kind.hasPeriod) {
                    Choices(WidgetR.string.widget_config_period, Icons.Outlined.DateRange, PERIODS, days, { days = it }) {
                        Said("$it", aunPlural(R.plurals.board_days, it, numberLabel(it.toLong())))
                    }
                }
                FanousButton(
                    stringResource(WidgetR.string.widget_config_save),
                    { onSave(AdminWidgetChoice(days, preset)) },
                    Modifier.fillMaxWidth().testTag("widget-save"),
                    kind = FanousButtonKind.Primary
                )
            }
        }
    }
}

private class Said(val tag: String, val name: String, val about: String? = null)

@Composable
private fun <T> Choices(
    title: Int,
    icon: ImageVector,
    choices: List<T>,
    chosen: T,
    onChoose: (T) -> Unit,
    say: @Composable (T) -> Said
) {
    BoardCard(stringResource(title), icon) {
        Column(Modifier.selectableGroup()) {
            choices.forEach { choice ->
                val said = say(choice)
                ChoiceRow(said.name, choice == chosen, Modifier.testTag("choice-${said.tag.lowercase()}"), about = said.about) {
                    onChoose(choice)
                }
            }
        }
    }
}

private val FORM = 640.dp

/** The most often the system runs an app's work. */
private const val LEAST_MINUTES = 15
