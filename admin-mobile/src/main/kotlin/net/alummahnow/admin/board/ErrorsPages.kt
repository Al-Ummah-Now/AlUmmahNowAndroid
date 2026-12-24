package net.alummahnow.admin.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import net.alummahnow.admin.R
import net.alummahnow.admin.ui.ConfirmSheet
import net.alummahnow.core.bridge.admin.AdminCause
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.core.bridge.admin.AdminJobList
import net.alummahnow.core.bridge.admin.AdminPipeline
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.theme.FanousTokens

/** What failed and why, with Retry; and the site's jobs. */
@Composable
internal fun ErrorsPage(state: BoardState) {
    val work = state.work

    suspend fun load(ifOlderThan: Long = 0) {
        if (state.showsJobs) {
            state.loadOverview(ifOlderThan)
            work.loadJobs(ifOlderThan)
        } else {
            work.loadCauses(ifOlderThan)
        }
    }

    LaunchedEffect(state, state.showsJobs) { load(ifOlderThan = LIST_FRESH_S) }
    Column(Modifier.testTag("page-errors")) {
        if (state.access.seesErrors && state.access.seesJobs) {
            ChipRow(listOf(false, true), state.showsJobs, { state.showsJobs = it }) { jobs ->
                val name = stringResource(if (jobs) R.string.board_jobs_title else R.string.board_causes_title)
                (if (jobs) "jobs" else "causes") to
                    (if (jobs) state.failedJobCount else state.causeCount).let { if (it > 0) "$name ${numberLabel(it.toLong())}" else name }
            }
        }
        CardGrid(onRefresh = { load() }) { if (state.showsJobs) jobs(state) else causes(state) }
    }
}

private fun LazyStaggeredGridScope.causes(state: BoardState) {
    val work = state.work
    fetched(work.causes, onRetry = { state.launch { work.loadCauses() } }) { list ->
        if (list.causes.isEmpty()) {
            item {
                NothingCard(
                    Icons.Outlined.TaskAlt,
                    stringResource(R.string.board_causes_none),
                    stringResource(R.string.board_causes_none_message)
                )
            }
        }
        items(list.causes, key = { it.id }) { CauseCard(state, it) }
        if (list.total > list.causes.size) item { MoreLine(stringResource(R.string.board_list_more)) }
    }
}

private fun LazyStaggeredGridScope.jobs(state: BoardState) {
    state.overview.value?.jobs?.value?.let { jobs ->
        item { JobsCard(jobs) }
        if (jobs.pipelines.isNotEmpty()) item { PipelinesCard(jobs.pipelines) }
    }
    fetched(state.work.jobs, onRetry = { state.launch { state.work.loadJobs() } }) { item { JobList(state, it) } }
}

@Composable
private fun CauseCard(state: BoardState, cause: AdminCause) {
    val res = LocalResources.current
    BoardCard(
        cause.name(res),
        Icons.Outlined.ErrorOutline,
        Modifier.testTag("cause-${cause.id}"),
        onClick = { state.show(BoardPage.Cause(cause.id)) }
    ) {
        Text(cause.why(res), style = MaterialTheme.typography.bodyMedium)
        Text(cause.stopped(res), style = MaterialTheme.typography.bodyMedium, color = muted)
        Text(
            joinMeta(res.word(BoardCodes.PART, cause.app), ago(cause.lastSeen, state.now)),
            style = MaterialTheme.typography.bodySmall,
            color = muted
        )
        RefusalLine(cause.id, state.action)
        CauseActions(state, cause, isWhole = false)
    }
}

/** Try again, where that can be; and "fixed", asked again first because it closes everything the cause stopped. */
@Composable
private fun CauseActions(state: BoardState, cause: AdminCause, isWhole: Boolean) {
    val res = LocalResources.current
    var asks by remember { mutableStateOf(false) }
    val idle = state.action.sending == null
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        if (cause.canRetry > 0) {
            FanousButton(
                cause.retryTitle(res),
                { state.launch { state.work.retry(cause) } },
                Modifier.testTag("cause-retry"),
                kind = FanousButtonKind.Primary,
                icon = Icons.Outlined.Refresh,
                enabled = idle
            )
        }
        // On the cause's own page both are there.
        if (isWhole || (cause.canRetry == 0 && cause.retrying == 0)) {
            FanousButton(stringResource(R.string.board_cause_close), { asks = true }, Modifier.testTag("cause-close"), enabled = idle)
        }
    }
    if (asks) {
        ConfirmSheet(
            title = res.counted(R.plurals.board_cause_close_ask, cause.count),
            body = stringResource(R.string.board_cause_close_about),
            confirmLabel = stringResource(R.string.board_cause_close),
            onConfirm = {
                asks = false
                state.launch { state.work.close(cause) }
            },
            onDismiss = { asks = false }
        )
    }
}

/** One reason things fail: why, what to do about it, and everything it stopped. */
@Composable
internal fun CausePage(state: BoardState, id: String) {
    val work = state.work
    LaunchedEffect(state, id) {
        state.action.forgetRefusal()
        work.loadCauses(ifOlderThan = LIST_FRESH_S)
    }
    CardGrid(Modifier.testTag("page-cause"), onRefresh = { work.loadCauses() }) {
        fetched(work.causes, onRetry = { state.launch { work.loadCauses() } }) { list ->
            val cause = list.causes.firstOrNull { it.id == id }
            if (cause == null) {
                item { GoneCard(R.string.board_cause_gone, R.string.board_cause_gone_message) }
            } else {
                cause(state, cause)
            }
        }
    }
}

/** What an item's page says when the item is no longer there. */
@Composable
internal fun GoneCard(title: Int, message: Int) {
    NothingCard(Icons.Outlined.TaskAlt, stringResource(title), stringResource(message), Modifier.testTag("gone"))
}

private fun LazyStaggeredGridScope.cause(state: BoardState, cause: AdminCause) {
    item {
        val res = LocalResources.current
        PageHead(cause.name(res), res.word(BoardCodes.PART, cause.app))
    }
    item { WhyCard(state, cause) }
    item { StoppedCard(cause) }
    item {
        BoardCard(stringResource(R.string.board_facts), Icons.Outlined.Info) {
            FactLine(stringResource(R.string.board_cause_times), numberLabel(cause.times.toLong()))
            FactLine(stringResource(R.string.board_cause_first), ago(cause.firstSeen, state.now))
            FactLine(stringResource(R.string.board_cause_last), ago(cause.lastSeen, state.now))
            FactLine(
                stringResource(R.string.board_cause_retryable),
                aunString(R.string.board_meter_of, numberLabel(cause.retryable.toLong()), numberLabel(cause.count.toLong()))
            )
        }
    }
}

@Composable
private fun WhyCard(state: BoardState, cause: AdminCause) {
    val res = LocalResources.current
    BoardCard(stringResource(R.string.board_cause_why), Icons.AutoMirrored.Outlined.HelpOutline) {
        val why = cause.why(res)
        Text(why, style = MaterialTheme.typography.bodyLarge)
        // The site's own words, in English.
        cause.reason?.takeIf { it != why }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr), color = muted)
        }
        RefusalLine(cause.id, state.action)
        CauseActions(state, cause, isWhole = true)
        if (cause.retrying > 0) IconLine(Icons.Outlined.Refresh, res.counted(R.plurals.board_cause_retrying, cause.retrying))
    }
}

@Composable
private fun StoppedCard(cause: AdminCause) {
    val res = LocalResources.current
    BoardCard(stringResource(R.string.board_cause_stopped), Icons.Outlined.VideoLibrary) {
        Text(cause.stopped(res), style = MaterialTheme.typography.bodySmall, color = muted)
        DividedRows(cause.items) { item ->
            BoardRow(joinMeta(item.kind?.let { res.known(BoardCodes.ITEM, it) }, item.name))
        }
        val more = cause.count - cause.items.size
        if (more > 0) {
            Text(res.counted(R.plurals.board_and_more, more), style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}

/** Which kinds of work are busy. */
@Composable
private fun PipelinesCard(pipelines: List<AdminPipeline>) {
    val res = LocalResources.current
    BoardCard(stringResource(R.string.board_pipelines), Icons.Outlined.Layers) {
        pipelines.forEach { line ->
            val counts = listOf(
                R.string.board_job_failed to line.failed,
                R.string.board_job_running to line.running,
                R.string.board_job_queued to line.queued
            ).filter { it.second > 0 }.map { (name, count) -> "${numberLabel(count.toLong())} ${stringResource(name)}" }
            FactLine(res.word(BoardCodes.PIPELINE, line.id), joinMeta(counts), alert = line.failed > 0)
        }
    }
}

@Composable
private fun JobList(state: BoardState, list: AdminJobList) {
    val res = LocalResources.current
    BoardCard(stringResource(R.string.board_jobs_list), Icons.Outlined.Sync) {
        if (list.jobs.isEmpty()) Text(stringResource(R.string.board_jobs_none), color = muted)
        DividedRows(list.jobs) { job ->
            BoardRow(
                title = job.name(res),
                detail = joinMeta(job.progress?.let { percentLabel(it) }, job.about(res), ago(job.updatedAt, state.now)),
                onClick = { state.show(BoardPage.Job(job.id)) },
                modifier = Modifier.testTag("job-${job.id}")
            ) { Tag(stringResource(job.state.label), if (job.state.hasFailed) bad else muted) }
        }
        if (list.hasMore) MoreLine(stringResource(R.string.board_list_more))
    }
}

/** One job: how it stands, why it failed, what to do and what happened, line by line. */
@Composable
internal fun JobPage(state: BoardState, id: String) {
    val work = state.work
    val source = work.job(id)
    LaunchedEffect(state, id) {
        state.action.forgetRefusal()
        work.followJob(id)
    }
    CardGrid(Modifier.testTag("page-job"), onRefresh = { work.loadJob(id) }) {
        if (source.failure == AdminFailure.MISSING) {
            item { GoneCard(R.string.board_job_gone, R.string.board_job_gone_message) }
        } else {
            fetched(source, onRetry = { state.launch { work.loadJob(id) } }) { job(state, it) }
        }
    }
}

private fun LazyStaggeredGridScope.job(state: BoardState, job: AdminJob) {
    item {
        val res = LocalResources.current
        val under = joinMeta(res.word(BoardCodes.PIPELINE, job.pipeline), if (job.title == null) null else job.kindName(res), job.channel)
        PageHead(job.name(res), stringResource(job.state.label), under, alert = job.state.hasFailed)
    }
    if (job.hasWhy) {
        item {
            BoardCard(stringResource(R.string.board_cause_why), Icons.AutoMirrored.Outlined.HelpOutline) {
                Text(job.why(LocalResources.current).orEmpty(), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    item { JobActions(state, job) }
    job.progress?.let { progress ->
        item {
            BoardCard(stringResource(R.string.board_job_progress), Icons.Outlined.HourglassEmpty) {
                FactLine(stringResource(job.state.label), percentLabel(progress))
                MeterBar(progress)
            }
        }
    }
    if (job.lines.isNotEmpty()) item { JobLines(job) }
    item { JobFacts(state, job) }
}

@Composable
private fun JobFacts(state: BoardState, job: AdminJob) {
    BoardCard(stringResource(R.string.board_facts), Icons.Outlined.Info) {
        if (job.attempt > 0) {
            val attempt = numberLabel(job.attempt.toLong())
            FactLine(
                stringResource(R.string.board_job_attempt),
                job.attempts?.let { aunString(R.string.board_job_attempt_of, attempt, numberLabel(it.toLong())) } ?: attempt
            )
        }
        job.nextTry?.let { FactLine(stringResource(R.string.board_job_next_try), clock(it)) }
        FactLine(stringResource(R.string.board_job_updated), ago(job.updatedAt, state.now))
    }
}

/** Retry or Stop where the server offers it, else why not; and what came of the last one asked for. */
@Composable
private fun JobActions(state: BoardState, job: AdminJob) {
    val res = LocalResources.current
    val idle = state.action.sending == null
    var asksToStop by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
        RefusalLine(job.id, state.action)
        val command = job.command
        val outcome = command?.outcome(res)
        val blocked = job.blocked
        if (command != null && outcome != null) {
            val icon = if (command.isUnderWay) Icons.AutoMirrored.Outlined.Send else Icons.Outlined.ErrorOutline
            IconLine(icon, outcome, Modifier.testTag("job-command"), alert = !command.isUnderWay)
        } else if (blocked != null) {
            IconLine(Icons.Outlined.Lock, res.word(BoardCodes.JOB_BLOCKED, blocked), Modifier.testTag("job-blocked"))
        }
        if (AdminJob.Action.RETRY in job.actions) {
            FanousButton(
                stringResource(R.string.board_job_retry),
                { state.launch { state.work.ask(AdminJob.Action.RETRY, job) } },
                Modifier.testTag("job-retry"),
                kind = FanousButtonKind.Primary,
                icon = Icons.Outlined.Refresh,
                enabled = idle
            )
        }
        if (AdminJob.Action.CANCEL in job.actions) {
            FanousButton(stringResource(R.string.board_job_cancel), { asksToStop = true }, Modifier.testTag("job-cancel"), enabled = idle)
        }
    }
    if (asksToStop) {
        ConfirmSheet(
            title = stringResource(R.string.board_job_cancel_ask),
            body = stringResource(R.string.board_job_cancel_about),
            confirmLabel = stringResource(R.string.board_job_cancel),
            onConfirm = {
                asksToStop = false
                state.launch { state.work.ask(AdminJob.Action.CANCEL, job) }
            },
            onDismiss = { asksToStop = false }
        )
    }
}

@Composable
private fun JobLines(job: AdminJob) {
    val res = LocalResources.current
    BoardCard(stringResource(R.string.board_job_log), Icons.AutoMirrored.Outlined.List) {
        job.lines.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
                Text(clock(line.at), style = MaterialTheme.typography.bodyMedium, color = muted)
                Text(line.text(res), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Lists read less than this many seconds ago are shown as they are. */
internal const val LIST_FRESH_S = 30L
