package net.alummahnow.core.bridge.studio.widgets

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.AnalyticsWindow
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.hidesFeature

/** A request a widget needs. */
enum class WidgetNeed {
    /** The channel's days and totals: the overview, views, subscribers and watch time. */
    NUMBERS,
    TOP,
    AUDIENCE,
    LATEST,
    LIVE
}

/** What one placed widget shows: [channelId] is its own channel, null for the one open in Studio. */
data class WidgetAsk(val channelId: String?, val need: WidgetNeed, val period: WidgetPeriod = WidgetPeriod.DEFAULT)

/** Why a round reads, which says how old a number may be before it is read again. */
enum class WidgetRound(internal val numbersAge: Long, internal val listsAge: Long, internal val latestAge: Long) {
    /** The person asked: everything, whatever its age and whatever failed before. */
    MANUAL(0, 0, 0),

    /** Studio came to the front. */
    OPENED(MINUTE_MS, MINUTE_MS, MINUTE_MS),

    /** Studio is open and the widgets follow it: the numbers that move, each minute; the lists less often. */
    WHILE_OPEN(MINUTE_MS - SLACK_MS, 15 * MINUTE_MS, 5 * MINUTE_MS),

    /** WorkManager's own time. */
    BACKGROUND(5 * MINUTE_MS, 5 * MINUTE_MS, 5 * MINUTE_MS)
}

enum class WidgetOutcome { DONE, OFFLINE, FAILED, SIGNED_OUT }

/**
 * Reads what the placed widgets need, once for all of them: a request is made per channel and period however many widgets
 * share it, one channel after another with a [pause] between them, and channels no widget shows are not asked for. What
 * goes wrong with one channel stays with that channel, which waits 1, 2, 4… minutes (an hour at most) before it is tried
 * again by itself.
 */
class WidgetReader(
    private val store: WidgetStore,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val pause: suspend () -> Unit = {}
) {
    /** [ticket] is the store's at the moment [source]'s account was chosen: what is read for another one is dropped. */
    suspend fun read(source: WidgetSource, asks: Set<WidgetAsk>, round: WidgetRound, ticket: Long = store.ticket): WidgetOutcome {
        if (store.ticket != ticket) return WidgetOutcome.SIGNED_OUT
        if (store.snapshot.value.session != WidgetSession.SIGNED_IN) return WidgetOutcome.SIGNED_OUT
        if (asks.isEmpty()) return WidgetOutcome.DONE
        val job = Job(ticket, source, round)
        return try {
            job.run(asks)
        } catch (e: CoreError.NotSignedIn) {
            AunLog.i("widgets", "sign-in needed", "type" to e.javaClass.simpleName)
            if (store.ticket == ticket) store.reset(WidgetSession.EXPIRED)
            WidgetOutcome.SIGNED_OUT
        }
    }

    private inner class Job(private val ticket: Long, private val source: WidgetSource, private val round: WidgetRound) {
        private var offline = false
        private var listRead = false
        private var failed = false
        private val current: WidgetSnapshot get() = store.snapshot.value

        suspend fun run(asks: Set<WidgetAsk>): WidgetOutcome {
            channels(asks)
            if (!offline && current.channels != null) {
                val wanted = asks.mapNotNull { a ->
                    current.channelFor(a.channelId)?.let { it.id to a }
                }.groupBy({ it.first }, { it.second })
                store.update(ticket) { s -> s.copy(byChannel = s.byChannel.filterKeys(wanted::containsKey)) }
                wanted.entries.forEachIndexed { i, (id, its) ->
                    if (offline || store.ticket != ticket) return@forEachIndexed
                    if (i > 0) pause()
                    channel(id, its)
                }
            }
            if (offline) {
                store.update(ticket) { s ->
                    s.copy(channelsProblem = WidgetProblem.OFFLINE, byChannel = s.byChannel.mapValues { it.value.offline() })
                }
            }
            return when {
                store.ticket != ticket -> WidgetOutcome.SIGNED_OUT
                offline -> WidgetOutcome.OFFLINE
                failed -> WidgetOutcome.FAILED
                else -> WidgetOutcome.DONE
            }
        }

        /** The channels and what the person may see of each: hourly, when asked for, and when a widget's channel is not among them. */
        private suspend fun channels(asks: Set<WidgetAsk>) {
            val known = current.channels
            val stranger = asks.any { a -> a.channelId != null && known?.none { it.id == a.channelId } == true }
            val open = current.openChannelId
            val newlyOpen = open != null && known?.none { it.id == open } == true
            val age = now() - current.channelsAt
            val due = known == null ||
                round == WidgetRound.MANUAL ||
                age !in 0..CHANNELS_AGE_MS ||
                ((stranger || newlyOpen) && age > MINUTE_MS) ||
                current.channelsProblem != null
            if (due) readChannels()
        }

        private suspend fun readChannels() {
            listRead = true
            attempt { source.channels() }.fold(
                onSuccess = { list ->
                    store.update(ticket) { s ->
                        val seen = list.associateBy { it.id }
                        s.copy(
                            channels = list,
                            channelsAt = now(),
                            channelsProblem = null,
                            byChannel = s.byChannel.filterKeys { it in seen }.mapValues { (id, had) -> had.allowed(seen.getValue(id)) }
                        )
                    }
                },
                onFailure = { why ->
                    if (why != WidgetProblem.OFFLINE) {
                        failed = true
                        store.update(ticket) { it.copy(channelsProblem = WidgetProblem.FAILED) }
                    }
                }
            )
        }

        private suspend fun channel(id: String, asks: List<WidgetAsk>) {
            val had = current.byChannel[id] ?: ChannelSnapshot()
            if (round != WidgetRound.MANUAL && now() < had.notBefore) return
            val channel = current.channels?.firstOrNull { it.id == id } ?: return
            val may = asks.filter { if (it.need == WidgetNeed.LIVE) channel.seesLive else channel.seesAnalytics }
            val steps = Steps(id)
            var next = steps.all(had, may.groupBy({ it.need }, { it.period }).mapValues { it.value.distinct() })
            next = if (steps.failed) {
                failed = true
                val failures = next.failures + 1
                next.copy(failures = failures, notBefore = now() + backoffMs(failures))
            } else if (offline) {
                next
            } else {
                next.copy(failures = 0, notBefore = 0)
            }
            store.update(ticket) { it.copy(byChannel = it.byChannel + (id to next)) }
            // A refusal may mean that the role changed or the channel is gone: the list says which.
            if (steps.refused && !listRead && !offline) readChannels()
        }

        /** The requests of one channel. */
        private inner class Steps(private val id: String) {
            var failed = false
                private set
            var refused = false
                private set
            private val today: LocalDate = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()
            private fun window(days: Int) = AnalyticsWindow.last(days, today, zone())

            /** What the widgets need of the channel, and for which periods. */
            suspend fun all(had: ChannelSnapshot, needs: Map<WidgetNeed, List<WidgetPeriod>>): ChannelSnapshot {
                fun of(need: WidgetNeed) = needs[need].orEmpty()
                fun asked(need: WidgetNeed, days: Int) = of(need).any { it.days == days }
                // Kept for the periods that are still asked for, so nothing a widget stopped showing stays on the device.
                var next = had.copy(
                    top = had.top.filterKeys { asked(WidgetNeed.TOP, it) },
                    audience = had.audience.filterKeys { asked(WidgetNeed.AUDIENCE, it) }
                )
                of(WidgetNeed.NUMBERS).maxOfOrNull { it.days }?.let { next = numbers(next, it) }
                of(WidgetNeed.TOP).forEach { next = top(next, it) }
                of(WidgetNeed.AUDIENCE).forEach { next = audience(next, it) }
                if (WidgetNeed.LATEST in needs) next = latest(next)
                if (WidgetNeed.LIVE in needs) next = live(next)
                return next
            }

            /** The days before yesterday no longer change by much: between the hourly whole reads only the last two are read. */
            private fun wholeIsDue(had: ChannelSnapshot, keep: Int): Boolean {
                val days = had.numbers.value?.days.orEmpty()
                val last = days.lastOrNull()?.day
                return round == WidgetRound.MANUAL ||
                    days.size < keep ||
                    had.zone != zone().id ||
                    last == null ||
                    last !in today.minusDays(1)..today ||
                    now() - had.wholeAt !in 0..WHOLE_AGE_MS
            }

            suspend fun numbers(had: ChannelSnapshot, longest: Int): ChannelSnapshot {
                val keep = 2 * longest
                val old = had.numbers.value
                val whole = wholeIsDue(had, keep)
                val part = part(had.numbers, if (old != null && old.days.size < keep) 0 else round.numbersAge) {
                    val read = source.days(id, window(if (whole) keep else TAIL_DAYS), lifetime = whole)
                    if (whole || old == null) read else old.mergedWith(read, maxOf(keep, old.days.size))
                }
                val read = part.at != had.numbers.at && part.problem == null
                return had.copy(
                    numbers = part,
                    wholeAt = if (read && whole) part.at else had.wholeAt,
                    zone = if (read) zone().id else had.zone
                )
            }

            suspend fun top(had: ChannelSnapshot, period: WidgetPeriod): ChannelSnapshot =
                part(had.top[period.days], round.listsAge) { source.top(id, window(period.days), TOP_VIDEOS) }
                    .let { had.copy(top = had.top + (period.days to it)) }

            suspend fun audience(had: ChannelSnapshot, period: WidgetPeriod): ChannelSnapshot =
                part(had.audience[period.days], round.listsAge) { source.audience(id, window(period.days)) }
                    .let { had.copy(audience = had.audience + (period.days to it)) }

            suspend fun latest(had: ChannelSnapshot): ChannelSnapshot =
                had.copy(latest = part(had.latest, round.latestAge) { source.latest(id, window(WidgetLatest.DAYS)) })

            suspend fun live(had: ChannelSnapshot): ChannelSnapshot =
                had.copy(live = part(had.live, round.numbersAge) { source.live(id) })

            private suspend fun <T> part(had: WidgetPart<T>?, maxAge: Long, read: suspend () -> T): WidgetPart<T> {
                val old = had ?: WidgetPart()
                if (offline) return old
                val fresh = when (old.problem) {
                    null -> old.value != null && now() - old.at in 0 until maxAge
                    // A refusal is asked again now and then, not each minute.
                    WidgetProblem.NO_ACCESS -> now() - old.at in 0 until round.listsAge
                    else -> false
                }
                if (fresh) return old
                return attempt(read).fold(
                    onSuccess = { WidgetPart(value = it, at = now()) },
                    onFailure = { why ->
                        if (why == WidgetProblem.FAILED) failed = true
                        if (why == WidgetProblem.NO_ACCESS) refused = true
                        old.failed(why, now())
                    }
                )
            }
        }

        private suspend fun <T> attempt(read: suspend () -> T): Answer<T> = try {
            Answer.Value(read())
        } catch (e: CancellationException) {
            throw e
        } catch (e: CoreError.NotSignedIn) {
            throw e
        } catch (e: CoreError.Network) {
            offline = true
            Answer.Problem(noted(WidgetProblem.OFFLINE, e))
        } catch (e: CoreError.NotFound) {
            Answer.Problem(noted(WidgetProblem.NO_ACCESS, e))
        } catch (e: StudioError) {
            val refused = e is StudioError.Forbidden || e.hidesFeature()
            Answer.Problem(noted(if (refused) WidgetProblem.NO_ACCESS else WidgetProblem.FAILED, e))
        } catch (e: CoreError) {
            Answer.Problem(noted(WidgetProblem.FAILED, e))
        }

        private fun noted(problem: WidgetProblem, e: Exception): WidgetProblem {
            AunLog.w("widgets", "read failed", "problem" to problem.name, "type" to e.javaClass.simpleName)
            return problem
        }
    }

    private sealed interface Answer<out T> {
        data class Value<T>(val value: T) : Answer<T>
        data class Problem(val why: WidgetProblem) : Answer<Nothing>
    }

    private inline fun <T, R> Answer<T>.fold(onSuccess: (T) -> R, onFailure: (WidgetProblem) -> R): R = when (this) {
        is Answer.Value -> onSuccess(value)
        is Answer.Problem -> onFailure(why)
    }

    companion object {
        /** The rows of the largest "Top videos" widget. */
        const val TOP_VIDEOS = 6
        private const val TAIL_DAYS = 2
        private const val CHANNELS_AGE_MS = 60 * MINUTE_MS
        private const val WHOLE_AGE_MS = 60 * MINUTE_MS
        private const val MAX_BACKOFF_MIN = 60L
        private const val MAX_DOUBLINGS = 6

        /** 1, 2, 4, 8… minutes, at most an hour. */
        fun backoffMs(failures: Int): Long =
            (1L shl (failures - 1).coerceIn(0, MAX_DOUBLINGS)).coerceAtMost(MAX_BACKOFF_MIN) * MINUTE_MS
    }
}

/** What a channel's numbers become when the connection is lost: the same, with that said. */
private fun ChannelSnapshot.offline(): ChannelSnapshot = copy(
    numbers = numbers.offline(),
    top = top.mapValues { it.value.offline() },
    audience = audience.mapValues { it.value.offline() },
    latest = latest.offline(),
    live = live.offline()
)

private fun <T> WidgetPart<T>.offline(): WidgetPart<T> =
    if (problem == WidgetProblem.NO_ACCESS || (value == null && problem == null)) this else copy(problem = WidgetProblem.OFFLINE)

/** Without what the person may no longer see. */
private fun ChannelSnapshot.allowed(channel: WidgetChannel): ChannelSnapshot {
    val numbers = if (channel.seesAnalytics) this else ChannelSnapshot(live = live, failures = failures, notBefore = notBefore)
    return if (channel.seesLive) numbers else numbers.copy(live = WidgetPart())
}

private const val MINUTE_MS = 60_000L
private const val SLACK_MS = 10_000L
