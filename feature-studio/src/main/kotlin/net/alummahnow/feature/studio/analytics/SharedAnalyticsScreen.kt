package net.alummahnow.feature.studio.analytics

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.SharedAnalytics
import net.alummahnow.core.bridge.studio.widgets.WidgetAudience
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.ownDirection
import net.alummahnow.design.format.shortDateTimeLabel
import net.alummahnow.design.format.viewsLabel
import net.alummahnow.design.format.watchTimeLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.dashboard.StatTile
import net.alummahnow.feature.studio.studioText

/** The analytics of a video of another channel, as the website shows them to a channel credited on it. */
@Composable
fun SharedAnalyticsScreen(
    state: SharedAnalyticsUiState,
    onRange: (AnalyticsRange) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= WIDE
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(if (wide) FanousTokens.Spacing.xl else FanousTokens.Spacing.lg).testTag("shared-analytics"),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)
            ) {
                Back(onBack)
                val data = state.data
                if (data != null) About(data)
                if (!state.hasEnded) RangeChips(state.range, wide, onRange)
                when {
                    state.hasEnded -> Text(
                        stringResource(R.string.studio_shared_ended),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.testTag("shared-analytics-ended")
                    )
                    data != null -> Numbers(data, wide)
                    state.error != null -> ErrorState(studioText(state.error), onRetry, Modifier.height(240.dp))
                    else -> Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) { LanternLoader() }
                }
            }
        }
    }
}

@Composable
private fun Back(onBack: () -> Unit) = Row(
    Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onBack)
        .padding(end = FanousTokens.Spacing.sm).testTag("shared-analytics-back"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
) {
    val color = LocalFanous.current.colors.textSecondary.color
    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = color)
    Text(stringResource(R.string.studio_shared_back), style = MaterialTheme.typography.bodyMedium, color = color)
}

/** The video, its views since it came out, and when the numbers were counted. */
@Composable
private fun About(data: SharedAnalytics) = Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
    Text(
        data.localizedTitle(currentLocale().language),
        Modifier.fillMaxWidth().semantics { heading() }.testTag("shared-analytics-title"),
        style = MaterialTheme.typography.titleLarge.ownDirection(),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
    if (data.lifetimeViews > 0) Note(aunString(R.string.studio_shared_total, viewsLabel(data.lifetimeViews)))
    shortDateTimeLabel(data.countedAt)?.let { Note(aunString(R.string.studio_shared_updated, isolate(it))) }
}

@Composable
private fun Numbers(data: SharedAnalytics, wide: Boolean) {
    val tiles = listOf<@Composable (Modifier) -> Unit>(
        { StatTile(stringResource(R.string.studio_stat_views), data.views, it) },
        {
            StatTile(
                stringResource(R.string.studio_stat_watch_time),
                data.watchSeconds,
                it,
                shown = LocalResources.current.watchTimeLabel(data.watchSeconds.toDouble())
            )
        },
        {
            val average = data.averageViewSeconds.roundToLong()
            StatTile(stringResource(R.string.studio_stat_average_view), average, it, shown = durationLabel(average))
        },
        { StatTile(stringResource(R.string.studio_stat_likes), data.likes, it) },
        { StatTile(stringResource(R.string.studio_stat_comments), data.comments, it) }
    )
    val columns = if (wide) tiles.size else 2
    tiles.chunked(columns).forEach { chunk ->
        Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
            chunk.forEach { tile -> tile(Modifier.weight(1f)) }
            repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    SideBySide(wide, { ViewsCard(data.daily, it) }, { Retention(data, it) })
    Sources(data.audience)
    Origins(data, wide)
}

/** Two cards side by side, as tall as the taller one, or one under the other on a phone. */
@Composable
private fun SideBySide(wide: Boolean, first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    if (wide) {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)) {
            first(Modifier.weight(1f).fillMaxHeight())
            second(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        first(Modifier.fillMaxWidth())
        second(Modifier.fillMaxWidth())
    }
}

@Composable
private fun Retention(data: SharedAnalytics, modifier: Modifier) =
    Section(R.string.studio_retention, R.string.studio_retention_note, modifier) {
        val points = data.retention
        if (points == null) {
            Text(stringResource(R.string.studio_retention_none), Modifier.testTag("retention-none"))
        } else {
            RetentionChart(points, data.durationSeconds, Modifier.fillMaxWidth())
        }
    }

@Composable
private fun Sources(audience: WidgetAudience) =
    Section(R.string.studio_widget_sources, R.string.studio_sources_note, Modifier.fillMaxWidth()) {
        val resources = LocalResources.current
        val rows = audience.sourceRows()
        if (rows.isEmpty()) Text(stringResource(R.string.studio_chart_empty_views), Modifier.testTag("sources-none"))
        Rows("sources", rows, resources::sourceName)
    }

/** Where viewers watch: each list only when it names something. */
@Composable
private fun Origins(data: SharedAnalytics, wide: Boolean) {
    val resources = LocalResources.current
    val audience = data.audience
    val lists = listOf(
        Origin("surfaces", R.string.studio_origin_surfaces, audience.folded(data.surfaces), resources::surfaceName),
        Origin("devices", R.string.studio_widget_devices, audience.deviceRows(), resources::deviceName),
        Origin("countries", R.string.studio_widget_countries, audience.countryRows(COUNTRIES), resources::countryName),
        Origin("languages", R.string.studio_origin_languages, audience.folded(data.languages), resources::languageName)
    ).filter { list -> list.rows.any { it.key != WidgetAudience.OTHER } }
    if (lists.isEmpty()) return
    Section(R.string.studio_origin, R.string.studio_origin_note, Modifier.fillMaxWidth()) {
        val columns = if (wide) 2 else 1
        lists.chunked(columns).forEach { chunk ->
            Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xl)) {
                chunk.forEach { OriginList(it, Modifier.weight(1f)) }
                repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun OriginList(list: Origin, modifier: Modifier) = Column(modifier.padding(top = FanousTokens.Spacing.md)) {
    Text(stringResource(list.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    Rows(list.id, list.rows, list.name)
}

private class Origin(val id: String, val title: Int, val rows: List<WidgetAudience.Row>, val name: (String) -> String)

@Composable
private fun Section(title: Int, note: Int, modifier: Modifier, content: @Composable () -> Unit) = FanousCard(modifier) {
    Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Note(stringResource(note), Modifier.padding(top = FanousTokens.Spacing.xs, bottom = FanousTokens.Spacing.sm))
    content()
}

@Composable
private fun Rows(id: String, rows: List<WidgetAudience.Row>, name: (String) -> String) = rows.forEach { row ->
    val colors = LocalFanous.current.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {}.testTag("$id-${row.key}")) {
        Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
            Text(name(row.key), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                joinMeta(compactCount(row.views), LocalResources.current.shareLabel(row)),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary.color
            )
        }
        Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(6.dp).background(colors.divider.color, CircleShape)) {
            val width = row.share.toFloat().coerceIn(LEAST_BAR, 1f)
            Box(Modifier.fillMaxWidth(width).fillMaxHeight().background(colors.primary.color, CircleShape))
        }
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = LocalFanous.current.colors.textSecondary.color)

private val WIDE = 840.dp
private const val COUNTRIES = 10
private const val LEAST_BAR = 0.01f
