package net.alummahnow.admin.board

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminHealth
import net.alummahnow.core.bridge.admin.AdminIncident
import net.alummahnow.core.bridge.admin.AdminLive
import net.alummahnow.core.bridge.admin.AdminStream
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.dateLabel
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.lastedLabel
import net.alummahnow.design.format.numberLabel

/** Each part of the site, what fails first, the open incidents and the last 90 days. */
@Composable
internal fun SitePage(state: BoardState) {
    val figures = state.board.figures
    val site = figures.site ?: return
    CardGrid(Modifier.testTag("page-site")) {
        item { SiteCard(site) }
        if (site.incidents.isNotEmpty()) {
            item {
                BoardCard(stringResource(R.string.board_site_incidents), Icons.Filled.Warning) {
                    DividedRows(site.incidents) {
                        BoardRow(it.title, detail = joinMeta(stringResource(it.state.label), ago(it.startedAt, figures.asOf)), alert = true)
                    }
                }
            }
        }
        item {
            BoardCard(stringResource(R.string.board_site_parts), Icons.Outlined.MonitorHeart) {
                DividedRows(site.parts.sortedBy { it.health == AdminHealth.OPERATIONAL }) { part ->
                    val works = part.health == AdminHealth.OPERATIONAL
                    BoardRow(
                        part.name,
                        detail = part.milliseconds?.let { aunString(R.string.board_site_ms, numberLabel(it)) },
                        icon = if (works) Icons.Outlined.TaskAlt else Icons.Filled.Warning,
                        alert = !works
                    ) {
                        Text(
                            stringResource(part.health.label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (works) good else bad
                        )
                    }
                }
            }
        }
    }
}

/** Who is on air and how many watch, on the Overview. */
@Composable
internal fun LiveCard(live: AdminLive, now: Instant, onClick: () -> Unit) {
    BoardCard(stringResource(R.string.board_live_title), Icons.Outlined.Sensors, Modifier.testTag("tile-live"), onClick) {
        if (live.onAir.isEmpty()) {
            Text(stringResource(R.string.board_live_none), style = MaterialTheme.typography.bodyLarge, color = muted)
        } else {
            BigFigure(
                compactCount(live.watching),
                aunPlural(R.plurals.board_live_watching, live.onAir.size, numberLabel(live.onAir.size.toLong()))
            )
            DividedRows(live.onAir) { StreamRow(it, now) }
        }
    }
}

/** Streams on air, the planned ones and the last ones. */
@Composable
internal fun LivePage(state: BoardState) {
    val live = state.board.figures.live ?: return
    val now = state.board.figures.asOf
    CardGrid(Modifier.testTag("page-live")) {
        item { Streams(R.string.board_live_on_air, Icons.Outlined.Sensors, live.onAir, R.string.board_live_none, now) }
        item { Streams(R.string.board_live_next, Icons.Outlined.CalendarMonth, live.next, R.string.board_live_next_none, now) }
        item { Streams(R.string.board_live_finished, Icons.Outlined.TaskAlt, live.finished, R.string.board_live_finished_none, now) }
    }
}

@Composable
private fun Streams(title: Int, icon: ImageVector, streams: List<AdminStream>, none: Int, now: Instant) {
    BoardCard(stringResource(title), icon) {
        if (streams.isEmpty()) {
            Text(stringResource(none), style = MaterialTheme.typography.bodyLarge, color = muted)
        } else {
            DividedRows(streams) { StreamRow(it, now) }
        }
    }
}

@Composable
private fun StreamRow(stream: AdminStream, now: Instant) {
    val ended = stream.endedAt
    val planned = stream.startedAt.isAfter(now)
    val peak = aunString(R.string.board_live_peak, compactCount(stream.peak))
    val detail = when {
        ended != null -> joinMeta(ago(ended, now), peak)
        planned -> joinMeta(dateLabel(stream.startedAt.atZone(ZoneId.systemDefault()).toLocalDate()), clock(stream.startedAt))
        else -> {
            val lasted = LocalResources.current.lastedLabel(Duration.between(stream.startedAt, now).seconds)
            joinMeta(aunString(R.string.board_live_for, lasted), peak)
        }
    }
    BoardRow(stream.title ?: stringResource(R.string.board_live_private), detail = detail) {
        if (ended == null && !planned) Text(compactCount(stream.viewers), style = MaterialTheme.typography.titleSmall)
    }
}

private val AdminIncident.State.label: Int
    get() = when (this) {
        AdminIncident.State.INVESTIGATING -> R.string.board_incident_investigating
        AdminIncident.State.IDENTIFIED -> R.string.board_incident_identified
        AdminIncident.State.MONITORING -> R.string.board_incident_monitoring
        AdminIncident.State.RESOLVED -> R.string.board_incident_resolved
    }
