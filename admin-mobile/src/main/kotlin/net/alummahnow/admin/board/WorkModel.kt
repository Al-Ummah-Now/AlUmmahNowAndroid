package net.alummahnow.admin.board

import java.util.UUID
import kotlinx.coroutines.delay
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminCause
import net.alummahnow.core.bridge.admin.AdminCauseList
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.core.bridge.admin.AdminJobList
import net.alummahnow.design.format.aunString

/** What failed and why, and the site's jobs. */
class WorkModel(private val board: BoardContext) {
    val causes: Fetched<AdminCauseList> = board.fetched()
    val jobs: Fetched<AdminJobList> = board.fetched()
    val action: ServerAction get() = board.action

    /** Something was tried again, stopped or closed: the counts are read again. With an ID, that is gone. */
    var onChanged: (String?) -> Unit = {}

    private val service = board.services.work
    private val whole = mutableMapOf<String, Fetched<AdminJob>>()

    /** One key for each request about one state of a job: sent again after a lost answer, it is the same request. */
    private val keys = mutableMapOf<String, String>()

    suspend fun loadCauses(ifOlderThan: Long = 0) {
        if (board.access.seesErrors && causes.isOlderThan(ifOlderThan)) causes.load { service.causes() }
    }

    suspend fun loadJobs(ifOlderThan: Long = 0) {
        if (board.access.seesJobs && jobs.isOlderThan(ifOlderThan)) jobs.load { service.jobs() }
    }

    /** The job in full; made when a page asks for it, so that the page can wait on it. */
    fun job(id: String): Fetched<AdminJob> = whole.getOrPut(id) { board.fetched() }

    suspend fun loadJob(id: String) = job(id).load { service.job(id) }

    /** Reads a job, and again while the site has not carried out what was asked of it. */
    suspend fun followJob(id: String) {
        loadJob(id)
        repeat(FOLLOWED) {
            if (job(id).value?.command?.isUnderWay != true) return
            delay(FOLLOW_MS)
            loadJob(id)
        }
    }

    suspend fun retry(cause: AdminCause) {
        val queued = action.run(cause.id, readAgain = { loadCauses() }) { service.retry(cause) }
        if (queued == null) {
            if (action.refusal?.name == "nothing_to_retry") loadCauses()
            return
        }
        board.say { it.counted(R.plurals.board_cause_queued, queued) }
        loadCauses()
        onChanged(null)
    }

    suspend fun close(cause: AdminCause) {
        action.run(cause.id, readAgain = { loadCauses() }) { service.close(cause) } ?: return
        board.say { it.aunString(R.string.board_cause_closed, cause.name(it)) }
        loadCauses()
        onChanged(cause.id)
    }

    /** Asks for it; the page then says that it is on its way, and what came of it. */
    suspend fun ask(wanted: AdminJob.Action, job: AdminJob) {
        val key = keys.getOrPut("${job.id} $wanted ${job.generation} ${job.revision}") { UUID.randomUUID().toString() }
        action.run(job.id, readAgain = { loadJob(job.id) }) { service.ask(wanted, job, key) } ?: return
        followJob(job.id)
        loadJobs()
        onChanged(null)
    }

    private companion object {
        const val FOLLOWED = 20
        const val FOLLOW_MS = 3000L
    }
}
