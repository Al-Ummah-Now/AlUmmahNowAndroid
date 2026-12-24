package net.alummahnow.admin.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminCosts
import net.alummahnow.core.bridge.admin.AdminDays
import net.alummahnow.core.bridge.admin.AdminHealth
import net.alummahnow.core.bridge.admin.AdminJobs
import net.alummahnow.core.bridge.admin.AdminSite
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.FanousTokens

/** The first page: what needs a person, whether the site works, and today's figures. Every tile opens what it counts. */
@Composable
internal fun OverviewPage(state: BoardState) {
    val figures = state.board.figures
    val access = state.access
    val openFigures = { state.go(BoardSection.FIGURES) }
    CardGrid(Modifier.testTag("page-overview")) {
        item { NeedsYouCard(state) }
        figures.site?.takeIf { access.seesSite }?.let { site -> item { SiteCard(site) { state.show(BoardPage.Site) } } }
        figures.costs?.takeIf { access.seesCosts }?.let { costs -> item { CostCard(costs, openFigures) } }
        trend(R.string.board_today_visits, BoardSection.FIGURES.icon, figures.visits, openFigures)
        trend(R.string.board_today_views, BoardSection.FIGURES.icon, figures.views, openFigures)
        trend(R.string.board_today_users, BoardSection.PEOPLE.icon, figures.newUsers) { state.go(BoardSection.PEOPLE) }
        figures.jobs?.takeIf { access.seesJobs }?.let { jobs -> item { JobsCard(jobs) { state.go(BoardSection.ERRORS) } } }
    }
}

private fun LazyStaggeredGridScope.trend(title: Int, icon: ImageVector, days: AdminDays?, onClick: () -> Unit) {
    if (days != null) item { TrendTile(stringResource(title), icon, days, onClick) }
}

@Composable
private fun NeedsYouCard(state: BoardState) {
    val rows = state.waiting
    val now = state.board.figures.asOf
    if (rows.isEmpty()) {
        NothingCard(Icons.Outlined.TaskAlt, stringResource(R.string.board_needs_none), stringResource(R.string.board_needs_none_message))
        return
    }
    BoardCard(stringResource(R.string.board_needs_title), Icons.Outlined.NotificationsActive) {
        DividedRows(rows) { row ->
            val late = if (row.overdue > 0) aunPlural(R.plurals.board_needs_late, row.overdue, numberLabel(row.overdue.toLong())) else null
            val oldest = row.oldest?.let { aunString(R.string.board_needs_oldest, ago(it, now)) }
            BoardRow(
                title = stringResource(row.kind.label),
                detail = joinMeta(late, oldest),
                icon = row.kind.icon,
                alert = row.overdue > 0,
                onClick = { state.open(row.kind) },
                modifier = Modifier.testTag("needs-${row.kind.name.lowercase()}")
            ) { CountPill(row.count, alert = row.overdue > 0) }
        }
    }
}

@Composable
private fun SiteCard(site: AdminSite, onClick: (() -> Unit)?) {
    val troubled = site.parts.filter { it.health != AdminHealth.OPERATIONAL }
    val locale = currentLocale()
    val works = good
    val fails = bad
    val unknown = muted.copy(alpha = 0.35f)
    BoardCard(stringResource(R.string.board_site_title), Icons.Outlined.MonitorHeart, Modifier.testTag("tile-site"), onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
            Icon(
                if (troubled.isEmpty()) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = null,
                tint = if (troubled.isEmpty()) works else fails,
                modifier = Modifier.size(30.dp)
            )
            Column {
                Text(
                    if (troubled.isEmpty()) stringResource(R.string.board_site_all_work) else joinMeta(troubled.map { it.name }),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    aunString(
                        R.string.board_site_working,
                        numberLabel((site.parts.size - troubled.size).toLong()),
                        numberLabel(site.parts.size.toLong())
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted
                )
            }
        }
        Bars(site.days.map { 1.0 }, Modifier.height(26.dp), faded = false) { index ->
            val day = site.days[index]
            if (day == null) {
                unknown
            } else if (day < WORKING_DAY) {
                fails
            } else {
                works
            }
        }
        Text(
            aunString(
                R.string.board_site_uptime,
                AunFormat.percent(site.uptime, locale, maxFraction = 2),
                numberLabel(site.days.size.toLong())
            ),
            style = MaterialTheme.typography.bodySmall,
            color = muted
        )
    }
}

/** Each part of the site, what fails first, with the last 90 days. */
@Composable
internal fun SitePage(state: BoardState) {
    val site = state.board.figures.site ?: return
    CardGrid(Modifier.testTag("page-site")) {
        item { SiteCard(site, onClick = null) }
        item {
            BoardCard(stringResource(R.string.board_site_parts), Icons.Outlined.MonitorHeart) {
                DividedRows(site.parts.sortedBy { it.health == AdminHealth.OPERATIONAL }) { part ->
                    val works = part.health == AdminHealth.OPERATIONAL
                    BoardRow(part.name, icon = if (works) Icons.Outlined.TaskAlt else Icons.Filled.Warning, alert = !works) {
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

/** Dollars this month against the budget, with where the month is heading. */
@Composable
internal fun CostCard(costs: AdminCosts, onClick: (() -> Unit)?) {
    val over = costs.projected > costs.budget
    BoardCard(stringResource(R.string.board_costs_title), Icons.Outlined.CreditCard, Modifier.testTag("tile-costs"), onClick) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            BigFigure(money(costs.monthToDate), stringResource(R.string.board_costs_month))
            BigFigure(money(costs.days.today), stringResource(R.string.board_today), small = true)
        }
        MeterBar(costs.monthToDate / costs.budget, mark = costs.projected / costs.budget)
        Text(
            aunString(
                if (over) R.string.board_costs_over else R.string.board_costs_within,
                money(costs.projected),
                money(costs.budget)
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = if (over) bad else muted
        )
        Bars(costs.days.counts)
    }
}

@Composable
internal fun BigFigure(value: String, name: String, small: Boolean = false) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(value, style = if (small) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall, maxLines = 1)
        Text(name, style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

@Composable
internal fun money(amount: Double): String = AunFormat.money(amount, "USD", currentLocale())

@Composable
private fun TrendTile(title: String, icon: ImageVector, days: AdminDays, onClick: () -> Unit) {
    BoardCard(title, icon, onClick = onClick) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.lg)) {
            Column {
                Text(compactCount(days.today.toLong()), style = MaterialTheme.typography.headlineSmall)
                Text(
                    aunString(R.string.board_month_total, compactCount(days.last(MONTH).total.toLong()), numberLabel(MONTH.toLong())),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted
                )
                ChangeMark(days.change(MONTH))
            }
            Bars(days.last(FORTNIGHT).counts, Modifier.weight(1f))
        }
    }
}

/** Work on the server: what runs, what waits, what failed, and the last day by the hour. */
@Composable
internal fun JobsCard(jobs: AdminJobs, onClick: (() -> Unit)?) {
    BoardCard(stringResource(R.string.board_jobs_title), Icons.Outlined.Sync, Modifier.testTag("tile-jobs"), onClick) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            JobCount(jobs.failed, R.string.board_job_failed, alert = jobs.failed > 0)
            JobCount(jobs.running, R.string.board_job_running)
            JobCount(jobs.queued, R.string.board_job_queued)
            JobCount(jobs.waiting, R.string.board_job_waiting)
        }
        Bars(jobs.doneByHour)
        Text(
            aunString(
                R.string.board_jobs_day,
                numberLabel(jobs.doneByHour.sum().toLong()),
                numberLabel(jobs.failedToday.toLong()),
                numberLabel(jobs.doneByHour.size.toLong())
            ),
            style = MaterialTheme.typography.bodySmall,
            color = muted
        )
    }
}

@Composable
private fun JobCount(count: Int, name: Int, alert: Boolean = false) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(
            numberLabel(count.toLong()),
            style = MaterialTheme.typography.titleLarge,
            color = if (alert) bad else MaterialTheme.colorScheme.onSurface
        )
        Text(stringResource(name), style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

internal const val MONTH = 30
private const val FORTNIGHT = 14
private const val WORKING_DAY = 0.99
