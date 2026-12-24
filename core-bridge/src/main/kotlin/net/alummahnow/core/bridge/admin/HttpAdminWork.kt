package net.alummahnow.core.bridge.admin

import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError

/**
 * admin-api's Errors page (`/api/errors/causes`) and jobs dashboard (`/api/ops/jobs`). Child-safety work is left out by the server for
 * everybody but super admins.
 */
class HttpAdminWork(private val http: AdminHttp) : AdminWorkService {
    @Serializable
    private class CausePage(val causes: Kept<Cause>, val total: Int)

    @Serializable
    @Suppress("ConstructorParameterNaming") // the server's own names
    private class CauseItem(val title: String, val item_type: String? = null, val item_id: String? = null) {
        /** What the site can give a title for. */
        val named: Pair<String, String>?
            get() = if (item_type in NAMED && !item_id.isNullOrEmpty()) item_type!! to item_id else null
    }

    @Serializable
    @Suppress("ConstructorParameterNaming") // the server's own names
    private class Cause(
        val group_id: String,
        val cause_key: String? = null,
        val app: String,
        val title: String,
        val reason: String? = null,
        val source: String? = null,
        val items: Int,
        val retrying: Int,
        val retryable: Int,
        val occurrences: Int,
        val first_seen: String,
        val last_seen: String,
        val preview: Kept<CauseItem>
    )

    @Serializable
    private class Titled(val title: String? = null)

    @Serializable
    private class Names(val items: Map<String, Titled>)

    @Serializable
    private class Queued(val queued: Int)

    override suspend fun causes(): AdminCauseList {
        val page = http.get(CausePage.serializer(), "errors/causes", query = listOf("limit" to "$CAUSE_LIMIT"))
        val names = names(page.causes.rows.flatMap { it.preview.rows })
        return AdminCauseList(page.causes.rows.mapNotNull { cause(it, names) }, page.total)
    }

    private fun cause(row: Cause, names: Map<String, String>): AdminCause? = AdminCause(
        group = row.group_id,
        cause = row.cause_key,
        title = row.title,
        reason = row.reason.filled(),
        app = row.app,
        source = row.source ?: "other",
        items = row.preview.rows.map { item ->
            item.named?.let { (kind, id) -> names["$kind:$id"] }?.let { AdminCause.Item(it) }
                ?: AdminCause.Item(item.item_id ?: item.title, item.item_type.takeIf { item.item_id != null })
        },
        count = row.items,
        retryable = row.retryable,
        times = row.occurrences,
        firstSeen = AdminHttp.date(row.first_seen) ?: return null,
        lastSeen = AdminHttp.date(row.last_seen) ?: return null,
        retrying = row.retrying
    )

    /**
     * Titles of the videos and channels that stopped, by `<type>:<id>`; without them the list still says what failed. The server names
     * nothing this account may not see.
     */
    private suspend fun names(items: List<CauseItem>): Map<String, String> {
        val named = items.mapNotNull(CauseItem::named).distinct().take(MAX_NAMES)
        if (named.isEmpty()) return emptyMap()
        val body = buildJsonObject {
            putJsonArray("items") {
                named.forEach { (kind, id) ->
                    addJsonObject {
                        put("kind", kind)
                        put("id", id)
                    }
                }
            }
        }
        return try {
            val names = AdminHttp.decode(Names.serializer(), http.send("POST", "names", body = body))
            names.items.mapNotNull { (id, item) -> item.title?.let { id to it } }.toMap()
        } catch (e: CoreError) {
            AunLog.w("admin", "no titles", "type" to e.javaClass.simpleName)
            emptyMap()
        } catch (_: ReviewError.Offline) {
            emptyMap()
        }
    }

    private fun body(cause: AdminCause, status: String? = null): JsonObject = buildJsonObject {
        put("groupId", cause.group)
        put("cause", cause.cause)
        status?.let { put("status", it) }
    }

    override suspend fun retry(cause: AdminCause): Int = try {
        AdminHttp.decode(Queued.serializer(), http.send("POST", "errors/causes/retry", body = body(cause))).queued
    } catch (e: AdminRefusal) {
        // Nothing is left to try, or nothing that this account may.
        throw if (e.code == "conflict") AdminRefusal("nothing_to_retry") else e
    }

    override suspend fun close(cause: AdminCause) {
        http.send("PATCH", "errors/causes", body = body(cause, "resolved"))
    }

    @Serializable
    private class JobPage(val jobs: Kept<Job>, val nextCursor: String? = null, val total: Int? = null)

    @Serializable
    private class Line(
        val at: Double,
        val code: String,
        val phase: String? = null,
        val reason: String? = null,
        val progress: Double? = null
    )

    @Serializable
    private class Attempt(val lines: Kept<Line>)

    @Serializable
    private class Allowed(val allowed: Boolean, val why: String? = null)

    @Serializable
    private class Actions(val retry: Allowed, val cancel: Allowed)

    @Serializable
    private class Command(val action: String, val state: String, val reason: String? = null) {
        val value: AdminJob.Command?
            get() {
                val known = AdminJob.Action.entries.firstOrNull { it.name.lowercase() == action } ?: return null
                val at = AdminJob.Command.State.entries.firstOrNull { it.name.lowercase() == state } ?: return null
                return AdminJob.Command(known, at, reason)
            }
    }

    /** From [generation] on only of one job. */
    @Serializable
    private class Job(
        val id: String,
        val pipeline: String,
        val kind: String,
        val item: Titled? = null,
        val channel: Named? = null,
        val state: String,
        val phase: String? = null,
        val reason: String? = null,
        val attempt: Int,
        val maxAttempts: Int? = null,
        val progress: Double? = null,
        val updatedAt: Double,
        val nextRunAt: Double? = null,
        val generation: Int? = null,
        val revision: Int? = null,
        val current: Attempt? = null,
        val actions: Actions? = null,
        val command: Command? = null
    )

    override suspend fun jobs(): AdminJobList = coroutineScope {
        val pages = STATES.map { state ->
            async { http.get(JobPage.serializer(), "ops/jobs", query = listOf("state" to state, "limit" to "$JOB_LIMIT")) }
        }.awaitAll()
        AdminJobList(
            jobs = pages.flatMap { it.jobs.rows }.mapNotNull(::job),
            failed = pages.take(FAILED_STATES).sumOf { it.total ?: it.jobs.rows.size },
            hasMore = pages.any { it.nextCursor != null }
        )
    }

    override suspend fun job(id: String): AdminJob {
        return job(http.get(Job.serializer(), "ops/jobs/*", listOf(checked(id))))
            ?: throw CoreError.Decode(IllegalStateException("job state"))
    }

    override suspend fun ask(action: AdminJob.Action, job: AdminJob, key: String): AdminJob.Command {
        val ids = listOf(checked(job.id))
        val body = buildJsonObject {
            put("generation", job.generation)
            put("revision", job.revision)
        }
        val answer = try {
            http.send(
                "POST",
                "ops/jobs/*/${action.name.lowercase()}",
                ids,
                body = body,
                headers = mapOf("Idempotency-Key" to key)
            )
        } catch (e: CoreError.Unavailable) {
            AunLog.w("admin", "job actions are off", "type" to e.javaClass.simpleName)
            throw AdminRefusal("job_actions_off")
        }
        return AdminHttp.decode(Command.serializer(), answer).value ?: throw CoreError.Decode(IllegalStateException("job command"))
    }

    private fun checked(id: String): String = if (AdminJob.isValidId(id)) id else throw CoreError.NotFound("job")

    /** Null for a state this app does not know. */
    private fun job(row: Job): AdminJob? {
        val state = AdminJob.State.entries.firstOrNull { it.name.lowercase() == row.state } ?: return null
        // The one action that fits the state says why it is not there.
        val fitting = if (state.hasFailed) {
            row.actions?.retry
        } else if (state.isOpen) {
            row.actions?.cancel
        } else {
            null
        }
        return AdminJob(
            id = row.id,
            pipeline = row.pipeline,
            kind = row.kind,
            title = row.item?.title,
            channel = row.channel?.name,
            state = state,
            updatedAt = Instant.ofEpochMilli(row.updatedAt.toLong()),
            phase = row.phase,
            reason = row.reason,
            attempt = row.attempt,
            attempts = row.maxAttempts,
            progress = row.progress?.takeIf { state == AdminJob.State.RUNNING }?.div(PERCENT),
            nextTry = AdminHttp.date(row.nextRunAt).takeIf { state.isOpen },
            lines = row.current?.lines?.rows.orEmpty().map {
                AdminJob.Line(Instant.ofEpochMilli(it.at.toLong()), it.code, it.phase, it.reason, it.progress?.div(PERCENT))
            },
            generation = row.generation ?: 0,
            revision = row.revision ?: 0,
            actions = setOfNotNull(
                AdminJob.Action.RETRY.takeIf { row.actions?.retry?.allowed == true },
                AdminJob.Action.CANCEL.takeIf { row.actions?.cancel?.allowed == true }
            ),
            blocked = fitting?.takeUnless { it.allowed || it.why == "state" }?.why,
            command = row.command?.value
        )
    }

    private companion object {
        /** Causes read at once, the most the server gives. */
        const val CAUSE_LIMIT = 100

        /** Jobs read of each state. */
        const val JOB_LIMIT = 25
        const val MAX_NAMES = 100
        const val PERCENT = 100
        val NAMED = setOf("video", "channel")

        /** The states shown, what failed first; what is over is on the web. */
        val STATES = listOf("failed", "dlq", "running", "queued", "waiting")
        const val FAILED_STATES = 2
    }
}
