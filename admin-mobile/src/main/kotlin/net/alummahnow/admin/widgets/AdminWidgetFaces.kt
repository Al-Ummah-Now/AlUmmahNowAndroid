package net.alummahnow.admin.widgets

import android.content.res.Resources
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import net.alummahnow.admin.R
import net.alummahnow.admin.board.BoardCodes
import net.alummahnow.admin.board.counted
import net.alummahnow.admin.board.label
import net.alummahnow.admin.board.sourceName
import net.alummahnow.admin.board.word
import net.alummahnow.core.bridge.admin.AdminContent
import net.alummahnow.core.bridge.admin.AdminCosts
import net.alummahnow.core.bridge.admin.AdminDays
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.admin.AdminHealth
import net.alummahnow.core.bridge.admin.AdminJobs
import net.alummahnow.core.bridge.admin.AdminLive
import net.alummahnow.core.bridge.admin.AdminNewsletter
import net.alummahnow.core.bridge.admin.AdminPart
import net.alummahnow.core.bridge.admin.AdminPlayback
import net.alummahnow.core.bridge.admin.AdminShare
import net.alummahnow.core.bridge.admin.AdminSite
import net.alummahnow.core.bridge.admin.AdminUsers
import net.alummahnow.core.bridge.admin.AdminViews
import net.alummahnow.core.bridge.admin.AdminVisits
import net.alummahnow.core.bridge.admin.AdminWaiting
import net.alummahnow.core.bridge.admin.AdminWidgetSession
import net.alummahnow.core.bridge.admin.AdminWidgetSnapshot
import net.alummahnow.core.bridge.admin.isOver
import net.alummahnow.core.bridge.studio.widgets.WidgetProblem
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.clockLabel
import net.alummahnow.design.format.fileSizeLabel
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.watchTimeLabel
import net.alummahnow.widgets.R as WidgetR
import net.alummahnow.widgets.WidgetFace
import net.alummahnow.widgets.WidgetFace.Aside
import net.alummahnow.widgets.WidgetFace.Chart
import net.alummahnow.widgets.WidgetFace.Headline
import net.alummahnow.widgets.WidgetFace.Line
import net.alummahnow.widgets.WidgetFace.Message
import net.alummahnow.widgets.WidgetFace.Meter
import net.alummahnow.widgets.WidgetFace.Shape
import net.alummahnow.widgets.WidgetFace.Sign
import net.alummahnow.widgets.WidgetFace.Stat
import net.alummahnow.widgets.WidgetFace.Tap
import net.alummahnow.widgets.WidgetFace.Tone
import net.alummahnow.widgets.WidgetSize
import net.alummahnow.widgets.WidgetWords

/**
 * Turns the saved figures into what each widget says, with the sums and formatters of the app's pages, so a number on the home
 * screen is the number on the page. The wording and the choice of figures are those of the Tools and Apple widgets. No widget
 * names a person or an address.
 */
class AdminWidgetFaces(
    private val res: Resources,
    private val now: Instant,
    /** The brand's name, which one of the sources of visits has. */
    private val brand: String,
    private val zone: ZoneId = ZoneId.systemDefault()
) {
    private val words = WidgetWords(res, now, zone)
    private val locale = words.locale

    /** What a placed widget shows. */
    fun face(kind: AdminWidgetKind, size: WidgetSize, choice: AdminWidgetChoice, snapshot: AdminWidgetSnapshot): WidgetFace {
        val face = Maker(kind, size, choice).face(snapshot)
        return face.copy(spoken = words.spoken(face))
    }

    /** While an update the person asked for is on its way. */
    fun updating(face: WidgetFace): WidgetFace = words.updating(face)

    /** One thing the app knows: its number, what the number is of, and what else there is to say about it. */
    private class Told(
        val number: String,
        val note: String?,
        val aside: Aside? = null,
        val isAlert: Boolean = false,
        /** In the overview: [number] where that is too long or not what matters, and [aside] in words. */
        val short: String = number,
        val detail: String? = null,
        /** Where even [short] has no room. */
        val brief: String? = null,
        val isShortAlert: Boolean = isAlert,
        val isDetailAlert: Boolean = isShortAlert,
        val change: Aside? = null
    )

    private inner class Maker(private val kind: AdminWidgetKind, private val size: WidgetSize, private val choice: AdminWidgetChoice) {
        private val small = size == WidgetSize.SMALL
        private val large = size == WidgetSize.LARGE
        private val asked = choice.asks(kind)
        private val days = asked.first
        private val period = res.counted(R.plurals.board_last_days, days)
        private val blank = WidgetFace(
            kind.sign,
            Shape.LINES,
            size,
            res.getString(kind.label),
            context = when {
                kind == AdminWidgetKind.OVERVIEW -> res.getString(choice.preset.label)
                kind.hasPeriod -> period
                else -> ""
            },
            tap = AdminTap(kind.page, days.takeIf { kind.hasPeriod })
        )

        fun face(snapshot: AdminWidgetSnapshot): WidgetFace {
            val figures = snapshot.figures(days, asked.second)
            return when (snapshot.session) {
                AdminWidgetSession.SIGNED_OUT -> says(
                    message(
                        Sign.KEY,
                        R.string.admin_widget_signed_out,
                        R.string.admin_widget_signed_out_message,
                        R.string.admin_widget_open
                    )
                )
                AdminWidgetSession.NOT_STAFF ->
                    says(message(Sign.LOCK, R.string.admin_widget_not_staff, R.string.admin_widget_not_staff_message))
                AdminWidgetSession.PASSKEY -> says(
                    message(Sign.KEY, R.string.admin_widget_passkey, R.string.admin_widget_passkey_message, R.string.admin_widget_open)
                )
                AdminWidgetSession.SIGNED_IN -> when {
                    figures == null -> without(snapshot.problem)
                    AdminWidgetSnapshot.isOver(figures.asOf, now) -> says(
                        message(
                            Sign.CLOCK,
                            R.string.admin_widget_expired,
                            R.string.admin_widget_expired_message,
                            R.string.admin_widget_open
                        )
                    )
                    else -> of(figures).let {
                        val sign = when (snapshot.problem) {
                            null -> Sign.CLOCK
                            WidgetProblem.OFFLINE -> Sign.OFFLINE
                            else -> Sign.WARNING
                        }
                        // The time of numbers that are not there says nothing.
                        if (it.message == null) it.copy(stamp = words.stamp(figures.asOf, sign)) else it
                    }
                }
            }
        }

        private fun without(problem: WidgetProblem?): WidgetFace = when (problem) {
            null -> blank.copy(loading = true)
            WidgetProblem.OFFLINE -> says(words.offline(), Tap.Refresh)
            else -> says(words.failed(), Tap.Refresh)
        }

        private fun says(message: Message, tap: Tap = Tap.App) = blank.copy(context = "", message = message, tap = tap)

        private fun of(figures: AdminFigures): WidgetFace = when (kind) {
            AdminWidgetKind.OVERVIEW -> overview(figures)
            AdminWidgetKind.ATTENTION -> with(figures.waiting) { attention(it, figures.asOf) }
            AdminWidgetKind.HEALTH -> with(figures.site, ::health)
            AdminWidgetKind.LIVE -> with(figures.live) { live(it, figures.asOf) }
            AdminWidgetKind.JOBS -> with(figures.jobs, ::jobs)
            AdminWidgetKind.USERS -> with(figures.users) { users(it, figures.asOf) }
            AdminWidgetKind.VISITS -> with(figures.visits) { visits(it, figures.asOf) }
            AdminWidgetKind.VIEWS -> with(figures.views) { views(it, figures.asOf) }
            AdminWidgetKind.PLAYBACK -> with(figures.playback) { playback(it, figures.asOf) }
            AdminWidgetKind.CONTENT -> with(figures.content) { content(it, figures.asOf) }
            AdminWidgetKind.COSTS -> with(figures.costs) { costs(it, figures.asOf) }
            AdminWidgetKind.CLOUD -> with(figures.costs, ::cloud)
            AdminWidgetKind.NEWSLETTER -> with(figures.newsletter) { newsletter(it, figures.asOf) }
        }

        private fun <T> with(part: AdminPart<T>, make: (T) -> WidgetFace): WidgetFace = when (part) {
            is AdminPart.Ok -> make(part.it)
            AdminPart.Forbidden -> says(message(Sign.LOCK, R.string.board_state_forbidden, R.string.admin_widget_forbidden_message))
            AdminPart.Unavailable -> says(words.failed(), Tap.Refresh)
        }

        /** A small widget has no room for its period beside its name, so it says it with its number. */
        private fun face(told: Told) = blank.copy(
            headline = if (told.number.first().isDigit()) {
                Headline.of(told.number).copy(alert = told.isAlert)
            } else {
                Headline(told.number, alert = told.isAlert)
            },
            headlineNote = told.note,
            aside = if (small && kind.hasPeriod) {
                told.aside?.copy(caption = period) ?: Aside(Sign.NONE, "", Tone.QUIET, period)
            } else {
                told.aside
            }
        )

        // Looking after the site

        private fun attention(waiting: List<AdminWaiting>, asOf: Instant): WidgetFace {
            val rows = waiting.waitingFirst()
            return face(told(rows, asOf)).copy(
                lines = rows.take(if (small) SMALL_LINES else rows.size).map { row ->
                    val late = row.overdue > 0
                    Line(
                        res.getString(row.kind.label),
                        number(row.count.toLong()) + if (row.hasMore) "+" else "",
                        if (late) late(row.overdue) else row.oldest?.let { ago(it, asOf) },
                        alert = late,
                        valueAlert = false,
                        tap = AdminTap(AdminPagePath.Waiting(row.kind))
                    )
                }
            )
        }

        private fun health(site: AdminSite): WidgetFace {
            val shown = if (small) site.days.takeLast(SMALL_DAYS) else site.days
            return face(told(site)).copy(
                chart = Chart(
                    emptyList(),
                    bars = true,
                    from = res.aunString(R.string.admin_widget_days_ago, number(shown.size.toLong())),
                    to = res.getString(R.string.board_today),
                    unfinished = false,
                    strip = shown
                ).takeIf { shown.isNotEmpty() },
                columns = if (large) 2 else 1,
                lines = if (large) {
                    (site.troubled + (site.parts - site.troubled.toSet())).map { part ->
                        val works = part.health == AdminHealth.OPERATIONAL
                        val speed = part.milliseconds?.let { res.aunString(R.string.board_site_ms, number(it)) }
                        Line(
                            part.name,
                            if (works) speed ?: res.getString(part.health.label) else res.getString(part.health.label),
                            alert = !works
                        )
                    }
                } else {
                    emptyList()
                }
            )
        }

        private fun live(live: AdminLive, asOf: Instant): WidgetFace {
            val name = { title: String? -> title ?: res.getString(R.string.board_live_private) }
            val next = live.next.map { Line(name(it.title), starts(it.startedAt, asOf), isTitle = true) }
            val face = face(told(live, asOf))
            if (small) {
                val first = next.firstOrNull() ?: return face
                // With nobody on air, its time is the widget's note already.
                val time = Line(res.getString(R.string.board_live_next), first.value).takeIf { live.total > 0 }
                return face.copy(spare = listOfNotNull(time), line = first.name)
            }
            return face.copy(
                // Together they tell each other apart: how many watch, or when it starts.
                linesTitle = when {
                    !large || (live.onAir.isNotEmpty() && next.isNotEmpty()) -> null
                    live.onAir.isEmpty() -> res.getString(R.string.board_live_next)
                    else -> res.getString(R.string.board_live_on_air)
                },
                lines = live.onAir.map { Line(name(it.title), it.viewers?.let(words::count) ?: UNKNOWN, isTitle = true) } + next
            )
        }

        private fun jobs(jobs: AdminJobs): WidgetFace {
            val done = jobs.doneByHour
            return face(told(jobs)).copy(
                chart = if (done.size < 2 || done.max() <= 0) {
                    null
                } else {
                    Chart(
                        done,
                        bars = true,
                        from = res.aunString(R.string.admin_widget_hours_ago, number(done.size.toLong())),
                        to = res.getString(R.string.admin_widget_now),
                        unfinished = true,
                        middle = res.getString(R.string.admin_widget_jobs_by_hour)
                    )
                },
                stats = if (small) {
                    emptyList()
                } else {
                    listOf(
                        stat(R.string.board_job_queued, words.count(jobs.queued.toLong())),
                        stat(R.string.board_job_waiting, words.count(jobs.waiting.toLong())),
                        Stat(res.aunString(R.string.admin_widget_jobs_done, number(done.size.toLong())), words.count(done.sum().toLong()))
                    )
                },
                lines = if (large) {
                    jobs.pipelines.map {
                        Line(
                            res.word(BoardCodes.PIPELINE, it.id),
                            number((it.running + it.queued).toLong()),
                            if (it.failed > 0) failed(it.failed) else null,
                            alert = it.failed > 0,
                            valueAlert = false
                        )
                    }
                } else {
                    emptyList()
                }
            )
        }

        // People and viewing

        private fun users(users: AdminUsers, asOf: Instant): WidgetFace = face(told(users)).copy(
            chart = chart(users.joined, asOf),
            stats = stats(
                users.joined,
                stat(R.string.board_users_creators, known(users.creators)),
                stat(R.string.admin_widget_without_tier, known(users.withoutTier))
            )
        )

        private fun visits(visits: AdminVisits, asOf: Instant): WidgetFace = face(told(visits.visits)).copy(
            chart = compared(visits.visits, asOf),
            linesTitle = res.getString(R.string.board_visits_sources),
            lines = if (large) shares(visits.sources, { res.sourceName(it, brand) }) { words.count(it.toLong()) } else emptyList()
        )

        private fun views(views: AdminViews, asOf: Instant): WidgetFace = face(told(views.views)).copy(
            chart = compared(views.views, asOf),
            linesTitle = res.getString(R.string.board_views_top),
            lines = if (large) {
                views.top.map {
                    Line(it.title, words.count(it.views), change = it.change?.let { change -> words.change(change) }, isTitle = true)
                }
            } else {
                emptyList()
            }
        )

        private fun playback(playback: AdminPlayback, asOf: Instant): WidgetFace {
            val start = playback.startSeconds?.let {
                res.aunString(R.string.board_seconds, AunFormat.number(it, locale, minFraction = 1))
            } ?: UNKNOWN
            return face(told(playback.plays)).copy(
                chart = compared(playback.plays, asOf),
                stats = if (small) {
                    emptyList()
                } else {
                    listOf(
                        stat(R.string.board_playback_watched, res.watchTimeLabel(playback.watchSeconds)),
                        stat(R.string.board_playback_start, start),
                        stat(R.string.board_section_errors, words.count(playback.errors.last(days).total.toLong()))
                    )
                }
            )
        }

        private fun content(content: AdminContent, asOf: Instant): WidgetFace = face(told(content)).copy(
            chart = chart(content.added, asOf),
            stats = if (small) {
                emptyList()
            } else {
                listOfNotNull(
                    stat(R.string.board_content_shorts, words.count(content.shorts)),
                    stat(R.string.board_content_channels, words.count(content.channels)),
                    content.storageBytes?.let { stat(R.string.board_content_storage, res.fileSizeLabel(it)) }
                )
            }
        )

        private fun newsletter(letter: AdminNewsletter, asOf: Instant): WidgetFace = face(told(letter)).copy(
            chart = chart(letter.joined, asOf),
            stats = if (small) {
                emptyList()
            } else {
                listOf(
                    stat(R.string.board_newsletter_english, words.count(letter.english)),
                    stat(R.string.board_newsletter_arabic, words.count(letter.arabic)),
                    stat(R.string.board_newsletter_sent, letter.lastSentAt?.let { ago(it, asOf) } ?: res.getString(R.string.board_never))
                )
            }
        )

        // Money

        private fun costs(costs: AdminCosts, asOf: Instant): WidgetFace = face(told(costs)).copy(
            spare = if (small) {
                listOfNotNull(
                    Line(res.getString(R.string.board_today), money(costs.days.today)),
                    costs.budget?.let { Line(res.getString(R.string.admin_widget_budget), money(it, whole = true)) }
                )
            } else {
                emptyList()
            },
            meter = costs.budget?.takeIf { it > 0 }?.let { Meter(costs.monthToDate / it, costs.isOver) },
            chart = if (large) chart(costs.days, asOf) { money(it, whole = true) } else null,
            stats = if (small) {
                emptyList()
            } else {
                listOfNotNull(
                    stat(R.string.board_today, money(costs.days.today)),
                    costs.budget?.let { stat(R.string.admin_widget_budget, money(it, whole = true)) }
                )
            },
            linesTitle = res.getString(R.string.board_costs_vendors),
            lines = if (large) shares(costs.vendors, { res.word(BoardCodes.VENDOR, it) }) { money(it) } else emptyList()
        )

        private fun cloud(costs: AdminCosts): WidgetFace {
            val meters = costs.meters.filter { it.included > 0 }.sortedByDescending { it.used / it.included }
            if (meters.isEmpty()) {
                return says(message(Sign.GAUGE, R.string.board_state_unavailable, R.string.admin_widget_cloud_none))
            }
            val lines = meters.map {
                val share = it.used / it.included
                Line(
                    res.word(BoardCodes.METER, it.id),
                    AunFormat.percent(share, locale),
                    res.aunString(R.string.board_meter_of, words.count(it.used.toLong()), words.count(it.included.toLong())),
                    share = share,
                    alert = share >= 1
                )
            }
            val face = face(checkNotNull(toldCloud(costs)))
            return face.copy(
                meter = if (small) meters.first().let { Meter(it.used / it.included, it.used >= it.included) } else null,
                headline = face.headline.takeIf { small },
                headlineNote = face.headlineNote.takeIf { small },
                context = res.getString(R.string.board_costs_month),
                aside = if (small) Aside(Sign.NONE, "", Tone.QUIET, res.getString(R.string.board_costs_month)) else null,
                lines = if (small) emptyList() else lines,
                spare = if (small) lines.drop(1).take(SMALL_LINES) else emptyList()
            )
        }

        // The overview

        private fun overview(figures: AdminFigures): WidgetFace {
            val lines = choice.preset.kinds.mapNotNull { one ->
                val told = told(one, figures) ?: return@mapNotNull null
                Line(
                    res.getString(one.label),
                    told.short,
                    told.detail.takeIf { large },
                    change = told.change,
                    alert = told.isShortAlert || told.isDetailAlert,
                    valueAlert = told.isShortAlert,
                    detailAlert = told.isDetailAlert,
                    brief = told.brief,
                    spoken = listOfNotNull(told.short, told.detail).joinToString(words.comma).takeIf { !large },
                    tap = AdminTap(one.page)
                )
            }
            if (lines.isEmpty()) return says(message(Sign.LOCK, R.string.board_state_forbidden, R.string.admin_widget_forbidden_message))
            return blank.copy(lines = lines, columns = if (size == WidgetSize.MEDIUM && lines.size > MEDIUM_LINES) 2 else 1)
        }

        private fun told(kind: AdminWidgetKind, figures: AdminFigures): Told? = when (kind) {
            AdminWidgetKind.OVERVIEW -> null
            AdminWidgetKind.ATTENTION -> figures.waiting.value?.let { told(it.waitingFirst(), figures.asOf) }
            AdminWidgetKind.HEALTH -> figures.site.value?.let(::told)
            AdminWidgetKind.LIVE -> figures.live.value?.let { told(it, figures.asOf) }
            AdminWidgetKind.JOBS -> figures.jobs.value?.let(::told)
            AdminWidgetKind.USERS -> figures.users.value?.let(::told)
            AdminWidgetKind.VISITS -> figures.visits.value?.let { told(it.visits) }
            AdminWidgetKind.VIEWS -> figures.views.value?.let { told(it.views) }
            AdminWidgetKind.PLAYBACK -> figures.playback.value?.let { told(it.plays) }
            AdminWidgetKind.CONTENT -> figures.content.value?.let(::told)
            AdminWidgetKind.COSTS -> figures.costs.value?.let(::told)
            AdminWidgetKind.CLOUD -> figures.costs.value?.let(::toldCloud)
            AdminWidgetKind.NEWSLETTER -> figures.newsletter.value?.let(::told)
        }

        // Each number with its words

        private fun told(rows: List<AdminWaiting>, asOf: Instant): Told {
            if (rows.isEmpty()) {
                return Told(
                    res.getString(R.string.board_needs_none),
                    res.getString(R.string.board_needs_none_message),
                    short = res.getString(R.string.admin_widget_none)
                )
            }
            val late = rows.sumOf { it.overdue }
            val oldest = rows.mapNotNull { it.oldest }.minOrNull()?.let { res.aunString(R.string.board_needs_oldest, ago(it, asOf)) }
            val all = number(rows.sumOf { it.count }.toLong()) + if (rows.any { it.hasMore }) "+" else ""
            // Red is for what is late, not for all that waits.
            return Told(
                all,
                res.getString(R.string.admin_widget_attention_caption),
                if (late > 0) Aside(Sign.WARNING, late(late), Tone.BAD, "") else oldest?.let { Aside(Sign.NONE, "", Tone.QUIET, it) },
                short = if (late > 0) late(late) else all,
                brief = all,
                detail = if (late > 0) res.aunString(R.string.admin_widget_attention_all, all) else oldest,
                isShortAlert = late > 0,
                isDetailAlert = false
            )
        }

        private fun told(site: AdminSite): Told {
            val troubled = site.troubled.firstOrNull()
            val works = number((site.parts.size - site.troubled.size).toLong())
            val all = number(site.parts.size.toLong())
            val uptime = site.uptime?.let { AunFormat.percent(it, locale, maxFraction = 2) }
            return Told(
                troubled?.name ?: res.getString(R.string.board_site_all_work),
                troubled?.let { res.getString(it.health.label) } ?: res.aunString(R.string.board_site_working, works, all),
                uptime?.let {
                    Aside(
                        Sign.NONE,
                        it,
                        Tone.QUIET,
                        res.aunString(R.string.admin_widget_uptime_caption, number(site.days.size.toLong())),
                        named = true
                    )
                },
                isAlert = troubled != null,
                isShortAlert = false,
                isDetailAlert = troubled != null,
                short = res.aunString(R.string.board_meter_of, works, all),
                detail = troubled?.name ?: uptime?.let { res.aunString(R.string.admin_widget_uptime, it) }
            )
        }

        private fun told(live: AdminLive, asOf: Instant): Told {
            if (live.total == 0) {
                val next = live.next.firstOrNull()?.let { starts(it.startedAt, asOf) }
                return Told(
                    res.getString(R.string.admin_widget_live_none),
                    next?.let { res.aunString(R.string.admin_widget_live_next, it) } ?: res.getString(R.string.board_live_next_none),
                    short = res.getString(R.string.admin_widget_none),
                    detail = next?.let { res.aunString(R.string.admin_widget_live_next, it) }
                )
            }
            val peak = live.onAir.maxOfOrNull { it.peak }?.takeIf { it > 0 }?.let(words::count)
            return Told(
                words.count(live.watching),
                res.counted(R.plurals.board_live_watching, live.total),
                peak?.let { Aside(Sign.NONE, it, Tone.QUIET, res.getString(R.string.admin_widget_peak), named = true) },
                detail = peak?.let { res.aunString(R.string.board_live_peak, it) }
            )
        }

        private fun told(jobs: AdminJobs): Told {
            val done = res.aunString(
                R.string.admin_widget_jobs_idle_caption,
                words.count(jobs.doneByHour.sum().toLong()),
                number(jobs.doneByHour.size.toLong())
            )
            val idle = jobs.running + jobs.queued + jobs.waiting == 0
            val hasFailed = jobs.failed > 0
            val running = if (idle) {
                res.getString(R.string.admin_widget_jobs_idle)
            } else {
                res.aunString(R.string.admin_widget_jobs_running, number(jobs.running.toLong()))
            }
            // Red is for what failed: a red number of running jobs reads as so many failures.
            return Told(
                if (idle) res.getString(R.string.admin_widget_jobs_idle) else number(jobs.running.toLong()),
                if (idle) done else res.getString(R.string.admin_widget_jobs_caption),
                if (hasFailed) Aside(Sign.WARNING, failed(jobs.failed), Tone.BAD, "") else null,
                short = when {
                    hasFailed -> failed(jobs.failed)
                    idle -> res.getString(R.string.admin_widget_none)
                    else -> running
                },
                detail = running.takeIf { hasFailed },
                isShortAlert = hasFailed,
                isDetailAlert = false
            )
        }

        private fun told(users: AdminUsers): Told = total(users.total, res.getString(R.string.board_users_total), users.joined)

        private fun told(content: AdminContent): Told =
            total(content.videos + content.shorts, res.getString(R.string.admin_widget_content_caption), content.added)

        private fun told(letter: AdminNewsletter): Told =
            total(letter.total, res.getString(R.string.board_newsletter_total), letter.joined)

        /** How many there are, and how many of them are new. */
        private fun total(all: Long, note: String, joined: AdminDays): Told {
            val new = joined.last(days).total.toLong()
            return Told(
                words.count(all),
                note,
                Aside(
                    if (new > 0) Sign.UP else Sign.LEVEL,
                    words.count(new),
                    if (new > 0) Tone.GOOD else Tone.QUIET,
                    res.getString(R.string.admin_widget_new)
                ),
                detail = res.aunString(R.string.admin_widget_new_count, words.count(new)),
                change = joined.change(days)?.let(words::change)
            )
        }

        /** What a period adds up to, against the one before. */
        private fun told(counts: AdminDays): Told {
            val change = counts.change(days)?.let(words::change)
            return Told(
                words.count(counts.last(days).total.toLong()),
                null,
                change,
                detail = today(words.count(counts.today.toLong())),
                change = change
            )
        }

        private fun told(costs: AdminCosts): Told {
            val forecast = money(costs.projected, whole = true)
            return Told(
                money(costs.monthToDate),
                res.getString(R.string.board_costs_month),
                Aside(
                    if (costs.isOver) Sign.WARNING else Sign.NONE,
                    forecast,
                    if (costs.isOver) Tone.BAD else Tone.QUIET,
                    res.getString(R.string.admin_widget_forecast),
                    named = true
                ),
                short = money(costs.monthToDate, whole = true),
                detail = res.aunString(R.string.admin_widget_forecast_of, forecast),
                isDetailAlert = costs.isOver
            )
        }

        private fun toldCloud(costs: AdminCosts): Told? {
            val fullest = costs.meters.filter { it.included > 0 }.maxByOrNull { it.used / it.included } ?: return null
            val share = fullest.used / fullest.included
            val name = res.word(BoardCodes.METER, fullest.id)
            return Told(AunFormat.percent(share, locale), name, isAlert = share >= 1, detail = name)
        }

        // Charts, shares and figures

        private fun chart(counts: AdminDays, asOf: Instant, say: (Double) -> String = { words.count(it.toLong()) }): Chart? {
            val values = counts.last(days).counts
            if (values.size < 2) return null
            // The server counts in UTC days, and the last one is the day it answered on.
            val last = asOf.atZone(ZoneOffset.UTC).toLocalDate()
            val first = last.minusDays(values.size - 1L)
            return words.chart(
                values,
                AunFormat.dayMonth(first, locale),
                last,
                AunFormat.dayMonth(last, locale),
                now.atZone(ZoneOffset.UTC).toLocalDate(),
                say
            ).copy(top = if (large && values.max() > 0) say(values.max()) else null)
        }

        /** In a large widget the days before are behind the period's own. */
        private fun compared(counts: AdminDays, asOf: Instant): Chart? {
            val chart = chart(counts, asOf) ?: return null
            val before = counts.counts.dropLast(days).takeLast(days)
            if (!large || before.size < days || before.sum() <= 0) return chart
            return chart.copy(
                before = before,
                middle = res.getString(R.string.admin_widget_period_before),
                top = words.count(maxOf(chart.values.max(), before.max()).toLong())
            )
        }

        private fun stats(joined: AdminDays, vararg more: Stat): List<Stat> =
            if (small) emptyList() else listOf(stat(R.string.board_today, words.count(joined.today.toLong()))) + more

        private fun shares(shares: List<AdminShare>, name: (String) -> String, say: (Double) -> String): List<Line> {
            val total = shares.sumOf { it.amount }
            if (total <= 0) return emptyList()
            return shares.sortedByDescending { it.amount }.map { Line(name(it.id), say(it.amount), share = it.amount / total) }
        }
    }

    /** What waits, the overdue first and then the oldest. */
    private fun List<AdminWaiting>.waitingFirst(): List<AdminWaiting> =
        filter { it.count > 0 }.sortedWith(compareBy({ it.overdue == 0 }, { it.oldest ?: Instant.MAX }))

    private fun number(value: Long): String = AunFormat.number(value, locale)

    private fun known(value: Long?): String = value?.let(words::count) ?: UNKNOWN

    private fun money(amount: Double, whole: Boolean = false): String = AunFormat.money(amount, "USD", locale, whole)

    private fun ago(at: Instant, asOf: Instant): String = AunFormat.relativeTime(at, asOf, locale)

    private fun late(count: Int): String = res.counted(R.plurals.board_needs_late, count)

    private fun failed(count: Int): String = res.aunString(R.string.admin_widget_jobs_failed, number(count.toLong()))

    private fun today(count: String): String = res.aunString(WidgetR.string.widget_today, count)

    private fun stat(label: Int, value: String) = Stat(res.getString(label), value)

    /** "7:00 PM" today, else with its day. */
    private fun starts(at: Instant, asOf: Instant): String {
        val start = at.atZone(zone)
        val time = res.clockLabel(start)
        if (start.toLocalDate() == asOf.atZone(zone).toLocalDate()) return time
        return AunFormat.joinMeta(listOf(AunFormat.dayMonth(start.toLocalDate(), locale), isolate(time)), locale)
    }

    private fun message(sign: Sign, title: Int, body: Int, button: Int? = null) =
        Message(sign, res.getString(title), res.getString(body), button?.let(res::getString))

    private companion object {
        /** A number the server does not know now. */
        const val UNKNOWN = "–"
        const val SMALL_LINES = 2
        const val SMALL_DAYS = 30

        /** More than this stand side by side in a medium widget. */
        const val MEDIUM_LINES = 4
    }
}
