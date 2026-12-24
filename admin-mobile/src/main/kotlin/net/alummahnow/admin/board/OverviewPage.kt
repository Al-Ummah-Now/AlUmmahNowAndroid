package net.alummahnow.admin.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.items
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminCosts
import net.alummahnow.core.bridge.admin.AdminDays
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.admin.AdminJobs
import net.alummahnow.core.bridge.admin.AdminSite
import net.alummahnow.core.bridge.admin.AdminWaitingKind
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
    WatchOverview(state)
    CardGrid(Modifier.testTag("page-overview"), onRefresh = { state.loadOverview() }) {
        fetched(state.overview, onRetry = { state.launch { state.loadOverview() } }) { figures ->
            items(state.overviewCards, key = { it }) { OverviewCard(state, figures, it) }
        }
    }
}

/** Reads the figures when a page with them opens or comes back, and once a minute while it is in sight. */
@Composable
internal fun WatchOverview(state: BoardState) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                state.loadOverview(ifOlderThan = FRESH_S)
                delay(MINUTE_MS)
            }
        }
    }
}

@Composable
private fun OverviewCard(state: BoardState, figures: AdminFigures, card: OverviewCard) {
    val short = state.isAlarm(card)
    when (card) {
        OverviewCard.NEEDS -> NeedsYouCard(state, figures)
        OverviewCard.SITE -> figures.site.value?.let { SiteCard(it, short) { state.show(BoardPage.Site) } }
        OverviewCard.COSTS -> figures.costs.value?.let { CostCard(it, short) { state.open(AdminFigure.COSTS) } }
        OverviewCard.VISITS -> TrendTile(state, R.string.board_today_visits, AdminFigure.VISITS, figures.visits.value?.visits)
        OverviewCard.VIEWS -> TrendTile(state, R.string.board_today_views, AdminFigure.VIEWS, figures.views.value?.views)
        OverviewCard.USERS -> TrendTile(state, R.string.board_today_users, AdminFigure.USERS, figures.users.value?.joined)
        OverviewCard.LIVE -> figures.live.value?.let { LiveCard(it, figures.asOf) { state.show(BoardPage.Live) } }
        OverviewCard.JOBS -> figures.jobs.value?.let { JobsCard(it) { state.open(AdminWaitingKind.JOBS) } }
    }
}

@Composable
private fun NeedsYouCard(state: BoardState, figures: AdminFigures) {
    if (figures.waiting.value == null) {
        UnavailableCard()
        return
    }
    val rows = state.waiting
    if (rows.isEmpty()) {
        NothingCard(Icons.Outlined.TaskAlt, stringResource(R.string.board_needs_none), stringResource(R.string.board_needs_none_message))
        return
    }
    BoardCard(stringResource(R.string.board_needs_title), Icons.Outlined.NotificationsActive) {
        DividedRows(rows) { row ->
            val late = if (row.overdue > 0) aunPlural(R.plurals.board_needs_late, row.overdue, numberLabel(row.overdue.toLong())) else null
            val oldest = row.oldest?.let { aunString(R.string.board_needs_oldest, ago(it, figures.asOf)) }
            BoardRow(
                title = stringResource(row.kind.label),
                detail = joinMeta(late, oldest),
                icon = row.kind.icon,
                alert = row.overdue > 0,
                onClick = { state.open(row.kind) },
                modifier = Modifier.testTag("needs-${row.kind.name.lowercase()}")
            ) { CountPill(row.count, alert = row.overdue > 0, hasMore = row.hasMore) }
        }
    }
}

/** Whether every part works; [short] leaves out the days, above what needs a person, which must stay in sight. */
@Composable
internal fun SiteCard(site: AdminSite, short: Boolean = false, onClick: (() -> Unit)? = null) {
    val troubled = site.troubled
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
        if (short) return@BoardCard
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
        val uptime = site.uptime ?: return@BoardCard
        Text(
            aunString(
                R.string.board_site_uptime,
                AunFormat.percent(uptime, locale, maxFraction = 2),
                numberLabel(site.days.size.toLong())
            ),
            style = MaterialTheme.typography.bodySmall,
            color = muted
        )
    }
}

/** Dollars this month against the budget, with where the month is heading; [short] as in [SiteCard]. */
@Composable
internal fun CostCard(costs: AdminCosts, short: Boolean = false, onClick: (() -> Unit)? = null) {
    val budget = costs.budget
    BoardCard(stringResource(R.string.board_costs_title), Icons.Outlined.CreditCard, Modifier.testTag("tile-costs"), onClick) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            BigFigure(money(costs.monthToDate), stringResource(R.string.board_costs_month))
            BigFigure(money(costs.days.today), stringResource(R.string.board_today), small = true)
        }
        if (budget != null) MeterBar(costs.monthToDate / budget, mark = costs.projected / budget)
        Text(
            if (budget == null) {
                aunString(R.string.board_costs_no_budget, money(costs.projected))
            } else {
                aunString(
                    if (costs.isOver) R.string.board_costs_over else R.string.board_costs_within,
                    money(costs.projected),
                    money(budget)
                )
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (costs.isOver) bad else muted
        )
        if (!short) Bars(costs.days.counts)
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
private fun TrendTile(state: BoardState, title: Int, figure: AdminFigure, days: AdminDays?) {
    if (days == null || figure !in state.access.figures) return
    BoardCard(stringResource(title), figure.icon, onClick = { state.open(figure) }) {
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
internal fun JobsCard(jobs: AdminJobs, onClick: (() -> Unit)? = null) {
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
                numberLabel(jobs.failedByHour.sum().toLong()),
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

private const val FRESH_S = 50L
private const val MINUTE_MS = 60_000L
private const val FORTNIGHT = 14
private const val WORKING_DAY = 0.99
