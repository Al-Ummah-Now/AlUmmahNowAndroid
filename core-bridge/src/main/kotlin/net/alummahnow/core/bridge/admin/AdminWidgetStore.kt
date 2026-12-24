package net.alummahnow.core.bridge.admin

import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.math.min
import kotlinx.serialization.Serializable
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.widgets.WidgetOutcome
import net.alummahnow.core.bridge.studio.widgets.WidgetProblem
import net.alummahnow.core.bridge.studio.widgets.WidgetRound
import net.alummahnow.core.bridge.widgets.SavedNumbers

/** Who the widgets are of. Without a member of staff there are no numbers to show, not even old ones. */
enum class AdminWidgetSession { SIGNED_OUT, SIGNED_IN, NOT_STAFF, PASSKEY }

/** The figures of one period, and which parts were asked for: a widget placed since then waits for its own. */
@Serializable
data class AdminWidgetFigures(val parts: Set<AdminFigurePart>, val figures: AdminFigures)

/** What the widgets keep on the device. It has no name, address or account in it: [owner] is a salted mark. */
@Serializable
data class AdminWidgetSnapshot(
    val version: Int = VERSION,
    val session: AdminWidgetSession = AdminWidgetSession.SIGNED_OUT,
    val owner: String? = null,
    /** The server names parts of the site in one language at a time. */
    val language: String? = null,
    /** By period. */
    val readings: Map<Int, AdminWidgetFigures> = emptyMap(),
    /** Why the last reading brought nothing; the figures are then those of the one before. */
    val problem: WidgetProblem? = null
) {
    /** The figures of [days] if every one of [parts] was asked for. */
    fun figures(days: Int, parts: Set<AdminFigurePart>): AdminFigures? = readings[days]?.takeIf { it.parts.containsAll(parts) }?.figures

    companion object {
        const val VERSION = 1

        /** Figures older than this are not shown any more. */
        val SHOWN_FOR: Duration = Duration.ofDays(1)
    }
}

/** The saved numbers of the Admin widgets. */
class AdminWidgetStore(dir: File, salt: () -> String) :
    SavedNumbers<AdminWidgetSnapshot>(
        dir,
        salt,
        AdminWidgetSnapshot.serializer(),
        AdminWidgetSnapshot(),
        { it.version == AdminWidgetSnapshot.VERSION }
    )

/** Reads what all the placed widgets need together. What fails by itself waits 1, 2, 4… minutes, an hour at most, before the next try. */
class AdminWidgetReader(private val store: AdminWidgetStore, private val now: () -> Long = System::currentTimeMillis) {
    private var failures = 0
    private var failedAt = 0L

    /** [ticket] is the store's at the moment [source]'s account was chosen: what is read for another one is dropped. */
    suspend fun read(
        source: AdminFigureReading,
        asked: Map<Int, Set<AdminFigurePart>>,
        language: String,
        round: WidgetRound,
        ticket: Long
    ): WidgetOutcome {
        val held = store.snapshot.value
        if (round != WidgetRound.MANUAL && (isFresh(held, asked, language, round) || isWaiting())) return WidgetOutcome.DONE
        return try {
            val answers = source.widgets(asked, language)
            store.update(ticket) {
                AdminWidgetSnapshot(
                    session = AdminWidgetSession.SIGNED_IN,
                    owner = it.owner,
                    language = language,
                    // Only what a widget shows is kept.
                    readings = answers.mapValues { (days, figures) -> AdminWidgetFigures(asked[days].orEmpty(), figures) }
                )
            }
            failures = 0
            WidgetOutcome.DONE
        } catch (e: ReviewError) {
            failed(e, ticket)
        } catch (e: CoreError) {
            failed(e, ticket)
        }
    }

    private fun failed(why: Exception, ticket: Long): WidgetOutcome {
        AunLog.w("widgets", "reading failed", "type" to why.javaClass.simpleName)
        val isForbidden = why is ReviewError.NotStaff || (why as? CoreError.Http)?.code == FORBIDDEN
        return when {
            isForbidden -> ended(ticket, AdminWidgetSession.NOT_STAFF)
            why is ReviewError.PasskeyRequired -> ended(ticket, AdminWidgetSession.PASSKEY)
            why is CoreError.NotSignedIn -> ended(ticket, AdminWidgetSession.SIGNED_OUT)
            else -> {
                failures++
                failedAt = now()
                val isOffline = why is ReviewError.Offline || why is CoreError.Network
                store.update(ticket) { it.copy(problem = if (isOffline) WidgetProblem.OFFLINE else WidgetProblem.FAILED) }
                if (isOffline) WidgetOutcome.OFFLINE else WidgetOutcome.FAILED
            }
        }
    }

    /** The account may not see the figures any more, so those it had go away. */
    private fun ended(ticket: Long, session: AdminWidgetSession): WidgetOutcome {
        store.reset(ticket, AdminWidgetSnapshot(session = session, owner = store.snapshot.value.owner))
        return WidgetOutcome.SIGNED_OUT
    }

    private fun isFresh(
        held: AdminWidgetSnapshot,
        asked: Map<Int, Set<AdminFigurePart>>,
        language: String,
        round: WidgetRound
    ): Boolean = held.problem == null &&
        held.language == language &&
        asked.all { (days, parts) ->
            held.figures(days, parts)?.let { now() - it.asOf.toEpochMilli() < round.numbersAge } == true
        }

    private fun isWaiting(): Boolean {
        if (failures == 0) return false
        val minutes = min(1L shl min(failures - 1, MOST_DOUBLINGS), MOST_MINUTES)
        return now() - failedAt < Duration.ofMinutes(minutes).toMillis()
    }

    /** Another account starts without the waiting of the one before. */
    fun forget() {
        failures = 0
    }

    private companion object {
        const val FORBIDDEN = 403
        const val MOST_DOUBLINGS = 6
        const val MOST_MINUTES = 60L
    }
}

/** Whether figures from [asOf] are too old to be shown at [now]. */
fun AdminWidgetSnapshot.Companion.isOver(asOf: Instant, now: Instant): Boolean = Duration.between(asOf, now) > SHOWN_FOR
