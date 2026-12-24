package net.alummahnow.core.bridge.admin

import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.core.J
import net.alummahnow.core.bridge.studio.core.o
import net.alummahnow.core.bridge.studio.core.s

/** `GET /api/widgets/summary` of admin-api (`lib/widgets-sections.ts`): one request, each section with its own state. */
class HttpAdminFigures(private val http: AdminHttp, private val clock: () -> Instant = Instant::now) : AdminFigureReading {
    override suspend fun overview(language: String): AdminFigures = figures(
        ask(
            "attention" to 1,
            "costs" to 1,
            "health" to 1,
            "jobs" to 1,
            "live" to 1,
            "users" to MONTH,
            "videos" to MONTH,
            "visits" to MONTH
        ),
        language
    )

    override suspend fun figures(figure: AdminFigure, days: Int, language: String): AdminFigures {
        if (figure == AdminFigure.COSTS) return figures(ask("cloud" to 1, "costs" to 1), language)
        val wanted = ask(figure.wire to days)
        if (days >= QUARTER || figure !in CURVES) return figures(wanted, language)
        return figures(wanted, language, before(figure.wire))
    }

    override suspend fun widgets(asked: Map<Int, Set<AdminFigurePart>>, language: String): Map<Int, AdminFigures> {
        val wanted = asked.filterValues { it.isNotEmpty() }
        val answers = coroutineScope { wanted.map { (days, parts) -> async { days to ask(parts, days) } }.awaitAll() }.toMap()
        val curves = wanted.filterKeys { it < QUARTER }.values.flatten().filter { it.hasCurve }.toSet()
        val before = when {
            curves.isEmpty() -> null
            wanted[QUARTER].orEmpty().containsAll(curves) -> answers[QUARTER]
            else -> before(*curves.map { it.wire }.toTypedArray())
        }
        return answers.mapValues { (days, answer) -> figures(answer, language, before.takeIf { days < QUARTER }) }
    }

    private suspend fun ask(parts: Set<AdminFigurePart>, days: Int): JsonObject =
        ask(*parts.sorted().map { it.wire to if (it.hasPeriod) days else 1 }.toTypedArray())

    /** The longest period of [sections]. Without it there is still everything but the days before. */
    private suspend fun before(vararg sections: String): JsonObject? = try {
        ask(*sections.map { it to QUARTER }.toTypedArray())
    } catch (e: CoreError) {
        AunLog.w("admin", "no figures to compare with", "type" to e.javaClass.simpleName)
        null
    } catch (_: ReviewError.Offline) {
        null
    }

    private suspend fun ask(vararg sections: Pair<String, Int>): JsonObject =
        http.get(JsonObject.serializer(), "widgets/summary", query = sections.map { it.first to it.second.toString() })

    /** [before] is the same section over 90 days: its days replace the shorter ones, so a period has the one before it. */
    internal fun figures(all: JsonObject, language: String, before: JsonObject? = null): AdminFigures {
        val now = clock()
        val asOf = all.keys.mapNotNull { AdminHttp.date(all.o(it)?.s("asOf")) }.maxOrNull() ?: now
        val meters = all.part("cloud", Cloud.serializer()) { it.meters }.value.orEmpty()
        return AdminFigures(
            asOf = minOf(asOf, now),
            waiting = all.part("attention", Attention.serializer()) { it.rows.mapNotNull(::waiting) },
            site = all.part("health", Health.serializer()) { site(it, language) },
            costs = all.part("costs", Costs.serializer()) { costs(it, meters) },
            visits = all.part("visits", Visits.serializer()) {
                val daily = before?.part("visits", Visits.serializer()) { old -> old.daily }?.value ?: it.daily
                AdminVisits(days(daily, it.compared, it.days), sources(it.sources), shares(it.landing), shares(it.devices))
            },
            views = all.part("videos", Videos.serializer()) {
                val daily = before?.part("videos", Videos.serializer()) { old -> old.daily }?.value ?: it.daily
                AdminViews(
                    days(daily, it.compared, it.days),
                    it.videos.map { video -> AdminTopVideo(video.id, video.title, video.views, video.compared.change) }
                )
            },
            users = all.part("users", Users.serializer()) {
                AdminUsers(it.total, days(it.daily, it.compared, it.days), it.creators?.total, it.creators?.needsTier)
            },
            playback = all.part("playback", Playback.serializer()) {
                playback(it, before?.part("playback", Playback.serializer()) { old -> old.daily }?.value ?: it.daily)
            },
            content = all.part("content", Content.serializer()) {
                val added = AdminDays(it.daily.map { day -> day.videos + day.shorts }, changes(it.compared, it.days))
                AdminContent(it.videos, it.shorts, it.channels, added, it.storage?.bytes)
            },
            newsletter = all.part("newsletter", Newsletter.serializer()) {
                AdminNewsletter(
                    it.total,
                    it.languages.en,
                    it.languages.ar,
                    days(it.daily, it.compared, it.days),
                    AdminHttp.date(it.lastSentAt)
                )
            },
            live = all.part("live", Live.serializer(), ::live),
            jobs = all.part("jobs", Jobs.serializer()) {
                AdminJobs(
                    it.running,
                    it.queued,
                    it.waiting,
                    it.failed,
                    it.hours.map(Hour::succeeded),
                    it.hours.map(Hour::failed),
                    it.pipelines.map(::pipeline)
                )
            }
        )
    }

    /** One that is not in the answer, or that this version cannot read, is unavailable: it never takes the others with it. */
    private fun <S, T> JsonObject.part(name: String, type: DeserializationStrategy<S>, change: (S) -> T): AdminPart<T> {
        val section = o(name) ?: return AdminPart.Unavailable
        return when (section.s("state")) {
            "ok" -> try {
                AdminPart.Ok(change(J.json.decodeFromJsonElement(type, section)))
            } catch (e: IllegalArgumentException) {
                AunLog.w("admin", "a section could not be read", "section" to name, "type" to e.javaClass.simpleName)
                AdminPart.Unavailable
            }
            "forbidden" -> AdminPart.Forbidden
            else -> AdminPart.Unavailable
        }
    }

    private companion object {
        const val MONTH = 30
        const val QUARTER = 90
        const val MILLIS = 1000.0

        /** Only these have the days before drawn or compared. */
        val CURVES = setOf(AdminFigure.VISITS, AdminFigure.VIEWS, AdminFigure.PLAYBACK)

        val KINDS = mapOf(
            "reviews" to AdminWaitingKind.REVIEWS,
            "appeals" to AdminWaitingKind.APPEALS,
            "kids" to AdminWaitingKind.KIDS,
            "reports" to AdminWaitingKind.REPORTS,
            "signals" to AdminWaitingKind.SIGNALS,
            "tiers" to AdminWaitingKind.ACCESS,
            "approvals" to AdminWaitingKind.APPROVALS,
            "contact" to AdminWaitingKind.CONTACT,
            "categories" to AdminWaitingKind.CATEGORIES,
            "errors" to AdminWaitingKind.ERRORS,
            "jobs" to AdminWaitingKind.JOBS
        )

        /** Null for a queue this version has no page for. */
        fun waiting(row: Row): AdminWaiting? = KINDS[row.kind]?.let {
            AdminWaiting(it, row.count, AdminHttp.date(row.oldest), row.overdue ?: 0, row.more ?: false)
        }

        fun changes(compared: Compared, period: Int): Map<Int, Double> = compared.change?.let { mapOf(period to it) }.orEmpty()

        /** [period] is how many days the comparison is of; [daily] can hold more than those. */
        fun days(daily: List<Day>, compared: Compared, period: Int) = AdminDays(daily.map(Day::count), changes(compared, period))

        fun shares(parts: List<Part>) = parts.map { AdminShare(it.key, it.count) }

        /** The server names each engine and network ("search:google", "social:x"); staff see each group once, the largest first. */
        fun sources(parts: List<Part>) = parts.groupBy { source(it.key) }.map { (group, all) -> AdminShare(group, all.sumOf(Part::count)) }
            .sortedWith(compareByDescending(AdminShare::amount).thenBy(AdminShare::id))

        private fun source(key: String): String {
            if (key == "search:ai") return "ai"
            return key.substringBefore(':').takeIf { it in SOURCES } ?: "site"
        }

        private val SOURCES = setOf("search", "social", "direct", "platform", "ai")

        fun pipeline(line: Pipeline) = AdminPipeline(line.id, line.running, line.queued, line.failed)

        fun costs(costs: Costs, meters: List<Meter>) = AdminCosts(
            days = AdminDays(costs.daily.map(Spent::usd)),
            monthToDate = costs.mtd,
            projected = costs.projected,
            budget = costs.budget?.takeIf { it > 0 },
            vendors = costs.vendors.map { AdminShare(it.vendor, it.mtd) },
            meters = meters.filter { it.included > 0 }.map { AdminMeter(it.key, it.used, it.included) }
        )

        fun playback(playback: Playback, daily: List<Played>) = AdminPlayback(
            plays = AdminDays(daily.map(Played::plays), changes(Compared(playback.full.plays, playback.previous.plays), playback.days)),
            errors = AdminDays(daily.map(Played::errors), changes(Compared(playback.full.errors, playback.previous.errors), playback.days)),
            watchSeconds = playback.now.watchMs / MILLIS,
            startSeconds = playback.now.startMs?.let { it / MILLIS },
            startSecondsBefore = playback.previous.startMs?.let { it / MILLIS },
            buffering = playback.now.buffering,
            neverStarted = playback.now.failures
        )

        fun site(health: Health, language: String) = AdminSite(
            parts = health.components.map {
                // A state this version does not know is no reason to call a part whole.
                val state = AdminHealth.entries.firstOrNull { known -> known.name.lowercase() == it.state } ?: AdminHealth.DEGRADED
                AdminSitePart(it.id, if (language == "ar") it.ar else it.en, state, it.latencyMs?.let(Math::round))
            },
            uptime = health.uptime,
            days = health.daily.map(Measured::uptime),
            incidents = health.incidents.mapNotNull {
                AdminHttp.date(it.startsAt)?.let { at -> AdminIncident(if (language == "ar") it.ar else it.en, it.status, at) }
            }
        )

        fun live(live: Live) = AdminLive(
            onAir = live.now.mapIndexed { index, on -> AdminStream("now-$index", on.title, moment(on.startedAt), on.viewers, on.peak) },
            next = live.next.mapIndexed { index, next -> AdminStream("next-$index", next.title, moment(next.at)) },
            finished = live.last.mapIndexed { index, last ->
                AdminStream("last-$index", last.title, moment(last.startedAt), peak = last.peak, endedAt = moment(last.endedAt))
            },
            total = live.live
        )

        fun moment(milliseconds: Double): Instant = Instant.ofEpochMilli(milliseconds.toLong())
    }

    // The answer, as admin-api writes it.

    @Serializable
    private class Day(val count: Double)

    @Serializable
    private class Compared(val count: Double, val previous: Double) {
        val change: Double? get() = if (previous > 0) count / previous - 1 else null
    }

    @Serializable
    private class Part(val key: String, val count: Double)

    /** [oldest] is as the queue's own table writes it: one that cannot be read must not hide what waits. */
    @Serializable
    private class Row(val kind: String, val count: Int, val more: Boolean? = null, val oldest: String? = null, val overdue: Int? = null)

    @Serializable
    private class Attention(val rows: List<Row>)

    @Serializable
    private class Creators(val total: Long, val needsTier: Long)

    @Serializable
    private class Users(val total: Long, val days: Int, val daily: List<Day>, val compared: Compared, val creators: Creators? = null)

    @Serializable
    private class Visits(
        val days: Int,
        val compared: Compared,
        val daily: List<Day>,
        val sources: List<Part>,
        val landing: List<Part>,
        val devices: List<Part>
    )

    @Serializable
    private class Video(val id: String, val title: String, val views: Long, val compared: Compared)

    @Serializable
    private class Videos(val days: Int, val compared: Compared, val daily: List<Day>, val videos: List<Video>)

    @Serializable
    private class Spent(val usd: Double)

    @Serializable
    private class Vendor(val vendor: String, val mtd: Double)

    @Serializable
    private class Costs(
        val mtd: Double,
        val projected: Double,
        val budget: Double? = null,
        val daily: List<Spent>,
        val vendors: List<Vendor>
    )

    @Serializable
    private class Meter(val key: String, val used: Double, val included: Double)

    @Serializable
    private class Cloud(val meters: List<Meter>)

    @Serializable
    private class Totals(
        val plays: Double,
        val watchMs: Double,
        val startMs: Double? = null,
        val buffering: Double? = null,
        val errors: Double,
        val failures: Long
    )

    @Serializable
    private class Played(val plays: Double, val errors: Double)

    @Serializable
    private class Playback(val days: Int, val now: Totals, val full: Totals, val previous: Totals, val daily: List<Played>)

    @Serializable
    private class Added(val videos: Double, val shorts: Double)

    @Serializable
    private class Storage(val bytes: Long)

    @Serializable
    private class Content(
        val videos: Long,
        val shorts: Long,
        val channels: Long,
        val days: Int,
        val daily: List<Added>,
        val compared: Compared,
        val storage: Storage? = null
    )

    @Serializable
    private class Languages(val en: Long, val ar: Long)

    @Serializable
    private class Newsletter(
        val total: Long,
        val languages: Languages,
        val days: Int,
        val daily: List<Day>,
        val compared: Compared,
        val lastSentAt: String? = null
    )

    @Serializable
    private class Component(val id: String, val en: String, val ar: String, val state: String, val latencyMs: Double? = null)

    @Serializable
    private class Incident(val en: String, val ar: String, val status: String, val startsAt: String)

    @Serializable
    private class Measured(val uptime: Double? = null)

    @Serializable
    private class Health(
        val components: List<Component>,
        val incidents: List<Incident>,
        val uptime: Double? = null,
        val daily: List<Measured>
    )

    @Serializable
    private class Now(val title: String? = null, val startedAt: Double, val viewers: Long? = null, val peak: Long)

    @Serializable
    private class Next(val title: String, val at: Double)

    @Serializable
    private class Last(val title: String? = null, val startedAt: Double, val endedAt: Double, val peak: Long)

    @Serializable
    private class Live(val now: List<Now>, val live: Int, val next: List<Next>, val last: List<Last>)

    @Serializable
    private class Hour(val succeeded: Double, val failed: Double)

    @Serializable
    private class Pipeline(val id: String, val running: Int, val queued: Int, val failed: Int)

    @Serializable
    private class Jobs(
        val running: Int,
        val queued: Int,
        val waiting: Int,
        val failed: Int,
        val hours: List<Hour>,
        val pipelines: List<Pipeline>
    )
}
