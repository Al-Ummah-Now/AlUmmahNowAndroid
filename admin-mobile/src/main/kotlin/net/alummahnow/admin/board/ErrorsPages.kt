package net.alummahnow.admin.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminCause
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.core.bridge.admin.AdminPipeline
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.theme.FanousTokens

/** What failed and why, with Retry, then the work on the server. [onDone] ends an error or a job and says so. */
@Composable
internal fun ErrorsPage(state: BoardState, onDone: (String, Int, String) -> Unit) {
    CardGrid(Modifier.testTag("page-errors")) {
        if (state.access.seesErrors) {
            if (state.causes.isEmpty()) {
                item {
                    NothingCard(
                        Icons.Outlined.TaskAlt,
                        stringResource(R.string.board_causes_none),
                        stringResource(R.string.board_causes_none_message)
                    )
                }
            }
            items(state.causes, key = { it.id }) { cause -> CauseCard(state, cause, onDone) }
        }
        if (state.access.seesJobs) {
            state.board.figures.jobs?.let { jobs ->
                item { JobsCard(jobs) }
                if (jobs.pipelines.isNotEmpty()) item { PipelinesCard(jobs.pipelines) }
            }
            item { JobList(state) }
        }
    }
}

@Composable
private fun CauseCard(state: BoardState, cause: AdminCause, onDone: (String, Int, String) -> Unit) {
    BoardCard(
        cause.title,
        Icons.Outlined.ErrorOutline,
        Modifier.testTag("cause-${cause.id}"),
        onClick = { state.show(BoardPage.Cause(cause.id)) }
    ) {
        Text(cause.reason, style = MaterialTheme.typography.bodyMedium)
        Text(stopped(cause), style = MaterialTheme.typography.bodyMedium, color = muted)
        Text(
            joinMeta(cause.part, ago(cause.lastSeen, state.board.figures.asOf)),
            style = MaterialTheme.typography.bodySmall,
            color = muted
        )
        CauseActions(cause, onDone)
    }
}

/** "5 items stopped · 3 can be tried again": the second part only when it is not all of them. */
@Composable
private fun stopped(cause: AdminCause): String = joinMeta(
    aunPlural(R.plurals.board_cause_items, cause.count, numberLabel(cause.count.toLong())),
    if (cause.isPartlyRetryable) {
        aunPlural(R.plurals.board_cause_some, cause.retryable, numberLabel(cause.retryable.toLong()))
    } else {
        null
    }
)

@Composable
private fun CauseActions(cause: AdminCause, onDone: (String, Int, String) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        if (cause.retryable > 0) {
            val text = if (cause.isPartlyRetryable) R.plurals.board_cause_retry_some else R.plurals.board_cause_retry
            FanousButton(
                aunPlural(text, cause.retryable, numberLabel(cause.retryable.toLong())),
                { onDone(cause.id, R.string.board_cause_retried, cause.title) },
                Modifier.testTag("cause-retry"),
                kind = FanousButtonKind.Primary,
                icon = Icons.Outlined.Refresh
            )
        }
        FanousButton(
            stringResource(R.string.board_cause_close),
            { onDone(cause.id, R.string.board_cause_closed, cause.title) },
            Modifier.testTag("cause-close")
        )
    }
}

/** One reason things fail: why, what to do about it, and everything it stopped. */
@Composable
internal fun CausePage(state: BoardState, cause: AdminCause, onDone: (String, Int, String) -> Unit) {
    val now = state.board.figures.asOf
    CardGrid(Modifier.testTag("page-cause")) {
        item { PageHead(cause.title, cause.part) }
        item {
            BoardCard(stringResource(R.string.board_cause_why), Icons.AutoMirrored.Outlined.HelpOutline) {
                Text(cause.reason, style = MaterialTheme.typography.bodyLarge)
                CauseActions(cause, onDone)
            }
        }
        item {
            BoardCard(stringResource(R.string.board_cause_stopped), Icons.Outlined.VideoLibrary) {
                Text(stopped(cause), style = MaterialTheme.typography.bodySmall, color = muted)
                DividedRows(cause.items) { BoardRow(it) }
                val more = cause.count - cause.items.size
                if (more > 0) {
                    Text(
                        aunPlural(R.plurals.board_and_more, more, numberLabel(more.toLong())),
                        style = MaterialTheme.typography.bodySmall,
                        color = muted
                    )
                }
            }
        }
        item {
            BoardCard(stringResource(R.string.board_facts), Icons.Outlined.Info) {
                FactLine(stringResource(R.string.board_cause_times), numberLabel(cause.times.toLong()))
                FactLine(stringResource(R.string.board_cause_first), ago(cause.firstSeen, now))
                FactLine(stringResource(R.string.board_cause_last), ago(cause.lastSeen, now))
                FactLine(
                    stringResource(R.string.board_cause_retryable),
                    aunString(R.string.board_meter_of, numberLabel(cause.retryable.toLong()), numberLabel(cause.count.toLong()))
                )
            }
        }
    }
}

/** Which kinds of work are busy. */
@Composable
private fun PipelinesCard(pipelines: List<AdminPipeline>) {
    BoardCard(stringResource(R.string.board_pipelines), Icons.Outlined.Layers) {
        DividedRows(pipelines) { line ->
            val counts = listOf(
                R.string.board_job_failed to line.failed,
                R.string.board_job_running to line.running,
                R.string.board_job_queued to line.queued
            ).filter { it.second > 0 }.map { (name, count) -> "${numberLabel(count.toLong())} ${stringResource(name)}" }
            FactLine(pipelineName(line.id), joinMeta(counts), alert = line.failed > 0)
        }
    }
}

@Composable
private fun JobList(state: BoardState) {
    BoardCard(stringResource(R.string.board_jobs_list), Icons.Outlined.Sync) {
        if (state.jobs.isEmpty()) Text(stringResource(R.string.board_jobs_none), color = muted)
        DividedRows(state.jobs) { job ->
            val failed = job.state == AdminJob.State.FAILED
            BoardRow(
                title = job.title,
                detail = joinMeta(job.progress?.let { percentLabel(it) }, job.reason, ago(job.updatedAt, state.board.figures.asOf)),
                onClick = { state.show(BoardPage.Job(job.id)) },
                modifier = Modifier.testTag("job-${job.id}")
            ) { Tag(stringResource(job.state.label), if (failed) bad else muted) }
        }
    }
}

/** One job: how it stands, why it failed, what to do and what happened, line by line. */
@Composable
internal fun JobPage(state: BoardState, job: AdminJob, onDone: (String, Int, String) -> Unit) {
    val failed = job.state == AdminJob.State.FAILED
    CardGrid(Modifier.testTag("page-job")) {
        item { PageHead(job.title, stringResource(job.state.label), joinMeta(pipelineName(job.pipeline), job.channel), alert = failed) }
        job.reason?.let { reason ->
            item {
                BoardCard(stringResource(R.string.board_cause_why), Icons.AutoMirrored.Outlined.HelpOutline) {
                    Text(reason, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        item {
            FanousButton(
                stringResource(if (failed) R.string.board_job_retry else R.string.board_job_cancel),
                { onDone(job.id, if (failed) R.string.board_job_retried else R.string.board_job_cancelled, job.title) },
                Modifier.testTag(if (failed) "job-retry" else "job-cancel"),
                kind = if (failed) FanousButtonKind.Primary else FanousButtonKind.Secondary,
                icon = if (failed) Icons.Outlined.Refresh else null
            )
        }
        job.progress?.let { progress ->
            item {
                BoardCard(stringResource(R.string.board_job_progress), Icons.Outlined.HourglassEmpty) {
                    FactLine(stringResource(job.state.label), percentLabel(progress))
                    MeterBar(progress)
                }
            }
        }
        if (job.lines.isNotEmpty()) item { JobLines(job) }
        item {
            BoardCard(stringResource(R.string.board_facts), Icons.Outlined.Info) {
                FactLine(
                    stringResource(R.string.board_job_attempt),
                    aunString(R.string.board_job_attempt_of, numberLabel(job.attempt.toLong()), numberLabel(job.attempts.toLong()))
                )
                FactLine(stringResource(R.string.board_job_updated), ago(job.updatedAt, state.board.figures.asOf))
            }
        }
    }
}

@Composable
private fun JobLines(job: AdminJob) {
    BoardCard(stringResource(R.string.board_job_log), Icons.AutoMirrored.Outlined.List) {
        job.lines.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
                Text(clock(line.at), style = MaterialTheme.typography.bodyMedium, color = muted)
                Text(line.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun pipelineName(id: String): String = when (id) {
    "media" -> stringResource(R.string.board_pipeline_media)
    "captions" -> stringResource(R.string.board_pipeline_captions)
    "shorts" -> stringResource(R.string.board_pipeline_shorts)
    "dub" -> stringResource(R.string.board_pipeline_dub)
    "imports" -> stringResource(R.string.board_pipeline_imports)
    "publish" -> stringResource(R.string.board_pipeline_publish)
    "review" -> stringResource(R.string.board_pipeline_review)
    "mail" -> stringResource(R.string.board_pipeline_mail)
    "duplicates" -> stringResource(R.string.board_pipeline_duplicates)
    "social" -> stringResource(R.string.board_pipeline_social)
    "notes" -> stringResource(R.string.board_pipeline_notes)
    "apps" -> stringResource(R.string.board_pipeline_apps)
    "cost" -> stringResource(R.string.board_pipeline_cost)
    "checks" -> stringResource(R.string.board_pipeline_checks)
    "admin" -> stringResource(R.string.board_pipeline_admin)
    "events" -> stringResource(R.string.board_pipeline_events)
    else -> id
}
