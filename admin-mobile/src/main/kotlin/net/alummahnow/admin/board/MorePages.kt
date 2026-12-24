package net.alummahnow.admin.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.Role
import java.time.ZoneOffset
import net.alummahnow.admin.R
import net.alummahnow.admin.ui.MinTarget
import net.alummahnow.core.bridge.admin.AdminCause
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminDays
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.core.bridge.admin.AdminPerson
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.dateLabel
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.theme.FanousTokens

/** What failed and why, with Retry, then the work on the server. [onSay] shows what an action did. */
@Composable
internal fun ErrorsPage(state: BoardState, onSay: (Int, String) -> Unit) {
    CardGrid(Modifier.testTag("page-errors")) {
        if (state.access.seesErrors) {
            if (state.board.causes.isEmpty()) {
                item {
                    NothingCard(
                        Icons.Outlined.TaskAlt,
                        stringResource(R.string.board_causes_none),
                        stringResource(R.string.board_causes_none_message)
                    )
                }
            }
            items(state.board.causes) { cause -> CauseCard(state, cause, onSay) }
        }
        if (state.access.seesJobs) {
            state.board.figures.jobs?.let { jobs -> item { JobsCard(jobs, onClick = null) } }
            item { JobList(state) }
        }
    }
}

@Composable
private fun CauseCard(state: BoardState, cause: AdminCause, onSay: (Int, String) -> Unit) {
    BoardCard(cause.title, Icons.Outlined.ErrorOutline) {
        Text(cause.reason, style = MaterialTheme.typography.bodyMedium)
        val stopped = aunPlural(R.plurals.board_cause_items, cause.count, numberLabel(cause.count.toLong()))
        Text(
            joinMeta(stopped, ago(cause.lastSeen, state.board.figures.asOf)),
            style = MaterialTheme.typography.bodySmall,
            color = muted
        )
        cause.items.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1) }
        val more = cause.count - cause.items.size
        if (more > 0) {
            Text(
                aunPlural(R.plurals.board_and_more, more, numberLabel(more.toLong())),
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm, Alignment.End)
        ) {
            FanousButton(stringResource(R.string.board_cause_close), { onSay(R.string.board_cause_closed, cause.title) })
            if (cause.retryable > 0) {
                FanousButton(
                    aunPlural(R.plurals.board_cause_retry, cause.retryable, numberLabel(cause.retryable.toLong())),
                    { onSay(R.string.board_cause_retried, cause.title) },
                    kind = FanousButtonKind.Primary
                )
            }
        }
    }
}

@Composable
private fun JobList(state: BoardState) {
    BoardCard(stringResource(R.string.board_jobs_list), Icons.Outlined.Sync) {
        if (state.board.jobs.isEmpty()) Text(stringResource(R.string.board_jobs_none), color = muted)
        DividedRows(state.board.jobs) { job ->
            val failed = job.state == AdminJob.State.FAILED
            BoardRow(
                title = job.title,
                detail = joinMeta(job.progress?.let { percentLabel(it) }, job.reason, ago(job.updatedAt, state.board.figures.asOf))
            ) { Tag(stringResource(job.state.label), if (failed) bad else muted) }
        }
    }
}

/** Search, users and channels. */
@Composable
internal fun PeoplePage(state: BoardState) {
    var query by rememberSaveable { mutableStateOf("") }
    val now = state.board.figures.asOf
    val people = state.board.people.filter { p -> listOf(p.name, p.handle, p.email).any { it.contains(query, ignoreCase = true) } }
    val channels = state.board.channels.filter { c -> listOf(c.name, c.handle).any { it.contains(query, ignoreCase = true) } }
    CardGrid(Modifier.testTag("page-people")) {
        item(span = StaggeredGridItemSpan.FullLine) {
            OutlinedTextField(
                query,
                { query = it },
                Modifier.fillMaxWidth().testTag("people-search"),
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.board_people_search)) }
            )
        }
        if (people.isEmpty() && channels.isEmpty()) {
            item {
                NothingCard(
                    Icons.Outlined.Search,
                    stringResource(R.string.board_people_none),
                    stringResource(R.string.board_people_none_message)
                )
            }
        }
        if (people.isNotEmpty()) {
            item {
                BoardCard(stringResource(R.string.board_people_title), Icons.Outlined.Group) {
                    DividedRows(people) { person ->
                        BoardRow(
                            title = person.name,
                            detail = joinMeta(person.tier, ago(person.joined, now)),
                            onClick = { state.show(BoardPage.Person(person.id)) },
                            modifier = Modifier.testTag("person-${person.id}")
                        ) { if (person.banned) Tag(stringResource(R.string.board_person_banned), bad) }
                    }
                }
            }
        }
        if (channels.isNotEmpty()) {
            item {
                BoardCard(stringResource(R.string.board_channels_title), Icons.Outlined.Tv) {
                    DividedRows(channels) { channel ->
                        BoardRow(
                            title = channel.name,
                            detail = joinMeta(
                                aunString(R.string.board_channel_subscribers, compactCount(channel.subscribers)),
                                if (channel.verified) stringResource(R.string.board_channel_verified) else null
                            )
                        ) { if (channel.suspended) Tag(stringResource(R.string.board_channel_suspended), bad) }
                    }
                }
            }
        }
    }
}

/** An account and what an admin may do with it; what cannot be undone at once asks first. */
@Composable
internal fun PersonPage(state: BoardState, person: AdminPerson, onAct: (PersonAct) -> Unit) {
    CardGrid(Modifier.testTag("page-person")) {
        item {
            BoardCard(person.name, Icons.Outlined.Info) {
                if (person.banned) Tag(stringResource(R.string.board_person_banned), bad)
                FactLine(stringResource(R.string.board_person_email), person.email)
                FactLine(stringResource(R.string.board_person_tier), person.tier)
                FactLine(
                    stringResource(R.string.board_person_joined),
                    dateLabel(person.joined.atZone(ZoneOffset.UTC).toLocalDate())
                )
                FactLine(stringResource(R.string.board_person_videos), numberLabel(person.videos.toLong()))
                FactLine(stringResource(R.string.board_person_comments), numberLabel(person.comments.toLong()))
                FactLine(
                    stringResource(R.string.board_person_warnings),
                    numberLabel(person.warnings.toLong()),
                    alert = person.warnings > 0
                )
            }
        }
        val owned = state.board.channels.filter { it.id in person.channels }
        if (owned.isNotEmpty()) {
            item {
                BoardCard(stringResource(R.string.board_person_channels), Icons.Outlined.Tv) {
                    DividedRows(owned) { BoardRow(it.name, detail = compactCount(it.subscribers)) }
                }
            }
        }
        item {
            BoardCard(stringResource(R.string.board_actions), Icons.Outlined.TaskAlt) {
                val ban = if (person.banned) PersonAct.UNBAN else PersonAct.BAN
                DividedRows(listOf(PersonAct.WARN, PersonAct.TIER, ban)) { act ->
                    BoardRow(
                        stringResource(act.label),
                        detail = stringResource(act.about),
                        onClick = { onAct(act) },
                        modifier = Modifier.testTag("act-${act.name.lowercase()}")
                    )
                }
            }
        }
    }
}

internal enum class PersonAct(val label: Int, val about: Int, val done: Int) {
    WARN(R.string.board_person_do_warn, R.string.board_person_do_warn_about, R.string.board_person_do_warn_done),
    TIER(R.string.board_person_do_tier, R.string.board_person_do_tier_about, R.string.board_person_do_tier_done),
    BAN(R.string.board_person_do_ban, R.string.board_person_do_ban_about, R.string.board_person_do_ban_done),
    UNBAN(R.string.board_person_do_unban, R.string.board_person_do_unban_about, R.string.board_person_do_unban_done)
}

/** Costs, visits, views and users in readable detail. */
@Composable
internal fun FiguresPage(state: BoardState) {
    val figures = state.board.figures
    CardGrid(Modifier.testTag("page-figures")) {
        figures.costs?.takeIf { state.access.seesCosts }?.let { costs ->
            item { CostCard(costs, onClick = null) }
            item {
                BoardCard(stringResource(R.string.board_costs_vendors), Icons.Outlined.CreditCard) {
                    costs.vendors.forEach { vendor ->
                        val name = if (vendor.id == FIXED) stringResource(R.string.board_vendor_fixed) else vendor.id
                        ShareLine(name, money(vendor.amount), vendor.amount / costs.monthToDate)
                    }
                }
            }
        }
        figures.visits?.let { days -> item { TrendCard(R.string.board_trend_visits, Icons.Outlined.Public, days) } }
        if (figures.sources.isNotEmpty()) {
            item {
                val total = figures.sources.sumOf { it.amount }
                BoardCard(stringResource(R.string.board_visits_sources), Icons.Outlined.Public) {
                    figures.sources.forEach { source ->
                        ShareLine(stringResource(sourceName(source.id)), percentLabel(source.amount / total), source.amount / total)
                    }
                }
            }
        }
        figures.views?.let { days -> item { TrendCard(R.string.board_trend_views, Icons.Outlined.PlayCircle, days) } }
        if (figures.topVideos.isNotEmpty()) {
            item {
                BoardCard(stringResource(R.string.board_views_top), Icons.Outlined.PlayCircle) {
                    DividedRows(figures.topVideos) { video ->
                        BoardRow(video.title) {
                            Column(horizontalAlignment = Alignment.End) {
                                Text(compactCount(video.views), style = MaterialTheme.typography.titleSmall)
                                ChangeMark(video.change)
                            }
                        }
                    }
                }
            }
        }
        figures.newUsers?.let { days ->
            item {
                TrendCard(R.string.board_trend_users, Icons.Outlined.Group, days) {
                    FactLine(stringResource(R.string.board_users_total), numberLabel(figures.totalUsers))
                }
            }
        }
    }
}

@Composable
private fun TrendCard(
    title: Int,
    icon: ImageVector,
    days: AdminDays,
    more: @Composable () -> Unit = {}
) {
    BoardCard(stringResource(title), icon) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            BigFigure(
                compactCount(days.last(MONTH).total.toLong()),
                aunString(R.string.board_last_days, numberLabel(MONTH.toLong()))
            )
            BigFigure(compactCount(days.today.toLong()), stringResource(R.string.board_today), small = true)
        }
        ChangeMark(days.change(MONTH))
        Bars(days.last(MONTH).counts)
        more()
    }
}

private fun sourceName(id: String): Int = when (id) {
    "search" -> R.string.board_source_search
    "social" -> R.string.board_source_social
    "direct" -> R.string.board_source_direct
    else -> R.string.board_source_site
}

/** The app's settings: the site's checks, the alerts, then the device's own (language, appearance, sign-out). */
@Composable
internal fun SettingsPage(state: BoardState, onDevice: () -> Unit) {
    CardGrid(Modifier.testTag("page-settings")) {
        item {
            BoardCard(stringResource(R.string.board_checks_title), Icons.AutoMirrored.Outlined.FactCheck, onClick = {
                state.show(BoardPage.Checks)
            }) {
                AdminCheck.Kind.entries.forEach { FactLine(stringResource(it.label), stringResource(state.state(it).label)) }
            }
        }
        item {
            BoardCard(
                stringResource(R.string.board_alerts_title),
                Icons.Outlined.NotificationsActive,
                onClick = { state.show(BoardPage.Alerts) }
            ) { Text(stringResource(R.string.board_alerts_about), style = MaterialTheme.typography.bodyMedium, color = muted) }
        }
        item {
            BoardCard(stringResource(R.string.board_settings_look), Icons.Outlined.Palette, onClick = onDevice) {}
        }
    }
}

/** Each automatic check with what every state does, in plain words. A change asks first: it counts for the whole site. */
@Composable
internal fun ChecksPage(state: BoardState, onChange: (AdminCheck) -> Unit) {
    CardGrid(Modifier.testTag("page-checks")) {
        items(AdminCheck.Kind.entries) { check ->
            BoardCard(stringResource(check.label), Icons.AutoMirrored.Outlined.FactCheck) {
                check.states.forEach { choice ->
                    val chosen = state.state(check) == choice
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = MinTarget)
                            .selectable(chosen, enabled = state.access.isAdmin, role = Role.RadioButton) {
                                if (!chosen) onChange(AdminCheck(check, choice))
                            }
                            .padding(vertical = FanousTokens.Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                    ) {
                        RadioButton(chosen, onClick = null, enabled = state.access.isAdmin)
                        Column {
                            Text(stringResource(choice.label), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(check.effect(choice)), style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                    }
                }
                if (!state.access.isAdmin) Text(stringResource(R.string.board_checks_read_only), color = muted)
            }
        }
    }
}

/** What reaches this device and what only comes by email. */
@Composable
internal fun AlertsPage() {
    CardGrid(Modifier.testTag("page-alerts")) {
        item {
            BoardCard(stringResource(R.string.board_alerts_device), Icons.Outlined.NotificationsActive) {
                AlertLine(R.string.board_alert_reviews)
                Text(stringResource(R.string.board_alerts_device_about), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
        item {
            BoardCard(stringResource(R.string.board_alerts_email), Icons.Outlined.NotificationsActive) {
                EMAIL_ALERTS.forEach { AlertLine(it) }
                Text(stringResource(R.string.board_alerts_email_about), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
    }
}

@Composable
private fun AlertLine(name: Int) {
    BoardRow(stringResource(name)) { Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = good) }
}

private val EMAIL_ALERTS = listOf(
    R.string.board_alert_errors,
    R.string.board_alert_contact,
    R.string.board_alert_reports,
    R.string.board_alert_approvals,
    R.string.board_alert_tiers,
    R.string.board_alert_cost_budget,
    R.string.board_alert_cost_spike
)
private const val FIXED = "fixed"
