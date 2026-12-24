package net.alummahnow.feature.studio.widgets

import android.content.res.Resources
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import net.alummahnow.core.bridge.studio.widgets.ChannelDays
import net.alummahnow.core.bridge.studio.widgets.ChannelSnapshot
import net.alummahnow.core.bridge.studio.widgets.WidgetAudience
import net.alummahnow.core.bridge.studio.widgets.WidgetChannel
import net.alummahnow.core.bridge.studio.widgets.WidgetDay
import net.alummahnow.core.bridge.studio.widgets.WidgetLatest
import net.alummahnow.core.bridge.studio.widgets.WidgetLive
import net.alummahnow.core.bridge.studio.widgets.WidgetPart
import net.alummahnow.core.bridge.studio.widgets.WidgetProblem
import net.alummahnow.core.bridge.studio.widgets.WidgetSession
import net.alummahnow.core.bridge.studio.widgets.WidgetSnapshot
import net.alummahnow.core.bridge.studio.widgets.WidgetStream
import net.alummahnow.core.bridge.studio.widgets.WidgetSum
import net.alummahnow.core.bridge.studio.widgets.WidgetVideo
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.clockLabel
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.displayLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.lastedLabel
import net.alummahnow.design.format.viewsLabel
import net.alummahnow.design.format.watchTimeInHours
import net.alummahnow.design.format.watchTimeLabel
import net.alummahnow.feature.studio.R
import net.alummahnow.widgets.WidgetFace
import net.alummahnow.widgets.WidgetFace.Aside
import net.alummahnow.widgets.WidgetFace.Chart
import net.alummahnow.widgets.WidgetFace.Clip
import net.alummahnow.widgets.WidgetFace.Group
import net.alummahnow.widgets.WidgetFace.Headline
import net.alummahnow.widgets.WidgetFace.Message
import net.alummahnow.widgets.WidgetFace.Owner
import net.alummahnow.widgets.WidgetFace.Row
import net.alummahnow.widgets.WidgetFace.Sign
import net.alummahnow.widgets.WidgetFace.Stamp
import net.alummahnow.widgets.WidgetFace.Stat
import net.alummahnow.widgets.WidgetFace.Tap
import net.alummahnow.widgets.WidgetFace.Tone
import net.alummahnow.widgets.WidgetSize

/**
 * Turns the saved numbers into what each widget says, with the sums and formatters of the Analytics page, so a number on
 * the home screen is the number on the page. The wording and the choice of figures are those of the Windows widgets.
 */
class WidgetFaces(
    private val res: Resources,
    private val now: Instant,
    private val zone: ZoneId = ZoneId.systemDefault()
) {
    private val locale: Locale = res.displayLocale()
    private val comma = if (AunFormat.isArabic(locale)) "\u060C " else ", "

    /** What a placed widget shows. */
    fun face(kind: WidgetKind, size: WidgetSize, choice: WidgetChoice, snapshot: WidgetSnapshot): WidgetFace {
        val face = Maker(kind, size, choice, snapshot).face()
        return face.copy(spoken = spoken(face))
    }

    /** While an update the person asked for is on its way. */
    fun updating(face: WidgetFace): WidgetFace {
        val word = res.getString(R.string.studio_widget_updating)
        return face.copy(
            stamp = face.stamp?.copy(text = word, long = word),
            message = face.message?.let { if (face.tap == Tap.Refresh) it.copy(button = word) else it }
        )
    }

    private inner class Maker(
        private val kind: WidgetKind,
        private val size: WidgetSize,
        private val choice: WidgetChoice,
        private val snapshot: WidgetSnapshot
    ) {
        private val small = size == WidgetSize.SMALL
        private val large = size == WidgetSize.LARGE
        private val period = res.aunString(choice.period.label, choice.period.days)
        private val blank = WidgetFace(
            kind.sign,
            kind.shape,
            size,
            res.getString(kind.label),
            context = if (kind.hasPeriod) period else "",
            spares = kind == WidgetKind.CHANNEL
        )

        /** With several channels each widget says whose numbers it has; a person with one is never told. */
        private val several = (snapshot.channels?.size ?: 0) > 1

        /** Whether a small widget has to say which days it is of beside its number. */
        private val saysPeriod = small && !(several && kind == WidgetKind.CHANNEL)

        fun face(): WidgetFace {
            val channels = snapshot.channels
            val channel = snapshot.channelFor(choice.channelId)
            return when {
                snapshot.session != WidgetSession.SIGNED_IN -> says(signedOut(snapshot.session == WidgetSession.EXPIRED))
                channels == null -> when (snapshot.channelsProblem) {
                    null -> blank.copy(loading = true)
                    WidgetProblem.OFFLINE -> says(offline(), Tap.Refresh)
                    else -> says(failed(), Tap.Refresh)
                }
                channels.isEmpty() -> says(noChannel())
                channel == null -> says(gone(), Tap.Choose)
                else -> ofChannel(channel)
            }
        }

        private fun says(message: Message, tap: Tap = blank.tap) = blank.copy(context = "", message = message, tap = tap)

        private fun ofChannel(channel: WidgetChannel): WidgetFace {
            val name = channel.localizedName(locale.language)
            val tap = if (kind == WidgetKind.LIVE) StudioTap.Live(channel.id) else StudioTap.Analytics(channel.id, choice.period)
            var face = blank.copy(tap = tap)
            face = when {
                several && kind == WidgetKind.CHANNEL ->
                    face.copy(label = name, context = "", owner = Owner(period, name, channel.avatarUrl))
                several -> face.copy(owner = Owner(name, name, channel.avatarUrl))
                kind == WidgetKind.CHANNEL -> face.copy(label = name)
                kind.hasPeriod -> face.copy(longContext = AunFormat.joinMeta(listOf(period, name), locale))
                else -> face.copy(longContext = name)
            }
            val had = snapshot.byChannel[channel.id] ?: ChannelSnapshot()
            return when {
                kind == WidgetKind.LIVE && !channel.seesLive -> face.copy(message = noLive())
                kind != WidgetKind.LIVE && !channel.seesAnalytics -> face.copy(message = noAccess())
                else -> ofParts(face, channel, had)
            }
        }

        private fun ofParts(face: WidgetFace, channel: WidgetChannel, had: ChannelSnapshot): WidgetFace = when (kind) {
            WidgetKind.TOP -> with(had.top[choice.period.days], face) { top(it, face, channel) }
            WidgetKind.AUDIENCE -> with(had.audience[choice.period.days], face) { audience(it, face) }
            WidgetKind.LATEST -> with(had.latest, face) { latest(it, face, channel) }
            WidgetKind.LIVE -> with(had.live, face) { live(it, face) }
            else -> with(had.numbers, face, countedAt = had.numbers.value?.countedAt) { numbers(it, face) }
        }

        /** A part with the time it is from; or that it is on its way, or what is the matter. */
        private fun <T> with(part: WidgetPart<T>?, face: WidgetFace, countedAt: Long? = null, make: (T) -> WidgetFace): WidgetFace {
            val value = part?.value
            if (value == null) {
                return when (part?.problem ?: snapshot.channelsProblem) {
                    null -> face.copy(loading = true)
                    WidgetProblem.OFFLINE -> face.copy(message = offline(), tap = Tap.Refresh)
                    WidgetProblem.FAILED -> face.copy(message = failed(), tap = Tap.Refresh)
                    WidgetProblem.NO_ACCESS -> face.copy(message = if (kind == WidgetKind.LIVE) noLive() else noAccess())
                }
            }
            // The server may say that its own counters are older than its answer.
            val at = Instant.ofEpochMilli(minOf(part.at, countedAt ?: Long.MAX_VALUE)).atZone(zone)
            val time = res.clockLabel(at)
            val today = at.toLocalDate() == now.atZone(zone).toLocalDate()
            val day = AunFormat.dayMonth(at.toLocalDate(), locale)
            val sign = when (part.problem) {
                null -> Sign.CLOCK
                WidgetProblem.OFFLINE -> Sign.OFFLINE
                else -> Sign.WARNING
            }
            val full = if (today) isolate(time) else isolate(day) + comma + isolate(time)
            return make(value).copy(stamp = Stamp(sign, if (today) time else day, res.aunString(R.string.studio_widget_updated, full)))
        }

        // The period

        private fun numbers(data: ChannelDays, face: WidgetFace): WidgetFace {
            val days = data.last(choice.period.days)
            if (data.totalVideos == 0L && data.totalViews == 0L && data.days.all { it.views == 0L }) return face.copy(message = noVideos())
            val sum = WidgetSum.of(days)
            val before = data.before(choice.period.days)
            return when (kind) {
                WidgetKind.CHANNEL -> overview(data, days, sum, before, face)
                WidgetKind.VIEWS -> views(data, days, sum, before, face)
                WidgetKind.SUBSCRIBERS -> subscribers(data, days, sum, face)
                else -> watchTime(days, sum, before, face)
            }
        }

        private fun overview(
            data: ChannelDays,
            days: List<WidgetDay>,
            sum: WidgetSum,
            before: List<WidgetDay>?,
            face: WidgetFace
        ): WidgetFace {
            val was = before?.let(WidgetSum::of)
            val subscribers = Stat(res.getString(R.string.studio_widget_kind_subscribers), count(data.totalSubscribers))
            val gained =
                if (sum.subscribers > 0) subscribers.copy(note = count(sum.subscribers), sign = Sign.UP, tone = Tone.GOOD) else subscribers
            val watch = compared(
                R.string.studio_widget_kind_watch,
                watched(sum.watchSeconds),
                sum.watchSeconds.toDouble(),
                was?.watchSeconds?.toDouble()
            )
            val length = compared(
                R.string.studio_widget_average_view,
                length(sum.averageViewSeconds),
                sum.averageViewSeconds,
                was?.averageViewSeconds
            )
            return face.copy(
                headline = split(res.viewsLabel(sum.views)),
                aside = change(sum.views, was?.views),
                chart = chart(days, { it.views.toDouble() }) { count(it.toLong()) },
                stats = when (size) {
                    WidgetSize.SMALL -> listOf(gained, watch.copy(note = null, sign = Sign.NONE))
                    WidgetSize.MEDIUM -> listOf(gained, watch, length)
                    WidgetSize.LARGE -> listOf(
                        subscribers,
                        compared(R.string.studio_widget_new_subscribers, sum.subscribers, was?.subscribers),
                        watch,
                        length,
                        compared(R.string.studio_widget_likes, sum.likes, was?.likes),
                        compared(R.string.studio_widget_comments, sum.comments, was?.comments)
                    )
                }
            )
        }

        private fun views(
            data: ChannelDays,
            days: List<WidgetDay>,
            sum: WidgetSum,
            before: List<WidgetDay>?,
            face: WidgetFace
        ): WidgetFace {
            val was = before?.let(WidgetSum::of)
            val best = days.maxByOrNull { it.views }?.takeIf { it.views > 0 }
            val average = if (days.isEmpty()) 0.0 else sum.views.toDouble() / days.size
            val plain = chart(days, { it.views.toDouble() }) { count(it.toLong()) }
            val chart = when {
                plain == null || small || best == null -> plain
                large && before != null && was != null && was.views > 0 -> plain.copy(
                    before = before.map { it.views.toDouble() },
                    middle = res.getString(R.string.studio_widget_period_before),
                    top = count(maxOf(best.views, before.maxOf { it.views }))
                )
                else -> plain.copy(
                    average = average,
                    middle = res.aunString(R.string.studio_widget_average_day, count(average.roundToLong()))
                )
            }
            val stats = if (!large) {
                emptyList()
            } else {
                listOfNotNull(
                    best?.let { Stat(res.getString(R.string.studio_widget_best_day), count(it.views), dayOf(it)) },
                    Stat(res.getString(R.string.studio_widget_a_day), count(average.roundToLong())),
                    was?.let { Stat(res.getString(R.string.studio_widget_period_before), count(it.views)) },
                    Stat(res.getString(R.string.studio_widget_all_time), count(data.totalViews))
                )
            }
            return face.copy(headline = split(count(sum.views)), aside = change(sum.views, was?.views), chart = chart, stats = stats)
        }

        private fun subscribers(data: ChannelDays, days: List<WidgetDay>, sum: WidgetSum, face: WidgetFace): WidgetFace {
            val best = days.maxByOrNull { it.subscribers }?.takeIf { it.subscribers > 0 }
            val chart = chart(days, { it.subscribers.toDouble() }) { count(it.toLong()) }
            val gained = sum.subscribers > 0
            return face.copy(
                headline = split(count(data.totalSubscribers)),
                aside = Aside(
                    if (gained) Sign.UP else Sign.LEVEL,
                    AunFormat.number(sum.subscribers, locale),
                    if (gained) Tone.GOOD else Tone.QUIET,
                    if (small) period else res.getString(R.string.studio_widget_new_subscribers)
                ),
                chart = if (small || best == null) {
                    chart
                } else {
                    chart?.copy(middle = res.aunString(R.string.studio_widget_best_day_line, count(best.subscribers), isolate(dayOf(best))))
                }
            )
        }

        private fun watchTime(days: List<WidgetDay>, sum: WidgetSum, before: List<WidgetDay>?, face: WidgetFace): WidgetFace {
            // One unit for every day, as the page's chart has it.
            val hours = watchTimeInHours(days.maxOfOrNull { it.watchSeconds }?.toDouble() ?: 0.0)
            val chart = chart(days, { it.watchSeconds.toDouble() }) { res.watchTimeLabel(it, hours) }
            val average = readout(res.getString(R.string.studio_widget_average_view), length(sum.averageViewSeconds))
            return face.copy(
                headline = split(watched(sum.watchSeconds)),
                aside = change(sum.watchSeconds, before?.let { WidgetSum.of(it).watchSeconds }),
                chart = if (small) chart else chart?.copy(middle = average)
            )
        }

        private fun audience(data: WidgetAudience, face: WidgetFace): WidgetFace {
            fun group(title: Int, rows: List<WidgetAudience.Row>, most: Int, name: (String) -> String): Group? =
                rows.take(most).map { Row(name(it.key), share(it), it.share, count(it.views)) }.takeIf { it.isNotEmpty() }
                    ?.let { Group(res.getString(title), it) }

            val groups = listOfNotNull(
                group(R.string.studio_widget_sources, data.sourceRows(), if (large) LARGE_SOURCES else MEDIUM_SOURCES, ::sourceName),
                if (large) group(R.string.studio_widget_countries, data.countryRows(COUNTRIES), COUNTRIES + 1, ::countryName) else null,
                if (large) group(R.string.studio_widget_devices, data.deviceRows(), DEVICES, ::deviceName) else null
            )
            return if (groups.isEmpty()) {
                face.copy(message = message(Sign.GLOBE, R.string.studio_widget_no_audience_title, R.string.studio_widget_no_audience_body))
            } else {
                face.copy(groups = groups)
            }
        }

        // Videos

        private fun top(videos: List<WidgetVideo>, face: WidgetFace, channel: WidgetChannel): WidgetFace {
            if (videos.isEmpty()) {
                return face.copy(message = message(Sign.RANK, R.string.studio_widget_no_top_title, R.string.studio_widget_no_top_body))
            }
            return face.copy(
                tap = StudioTap.Analytics(channel.id, choice.period),
                clips = videos.map { v ->
                    val length = if (large && v.averageViewSeconds > 0) {
                        readout(res.getString(R.string.studio_widget_average_view), length(v.averageViewSeconds))
                    } else {
                        null
                    }
                    Clip(
                        if (v.isPublic) v.localizedTitle(locale.language) else res.getString(R.string.studio_widget_private_video),
                        AunFormat.joinMeta(listOf(res.viewsLabel(v.views), length), locale),
                        v.thumbnailUrl.takeIf { v.isPublic },
                        hidden = !v.isPublic,
                        tap = StudioTap.Video(channel.id, v.id)
                    )
                }
            )
        }

        private fun latest(data: WidgetLatest, face: WidgetFace, channel: WidgetChannel): WidgetFace {
            val video = data.video ?: return face.copy(message = noVideos())
            val published = AunFormat.parseInstant(data.publishedAt)
            val note = published?.let { res.aunString(R.string.studio_widget_published, AunFormat.relativeTime(it, now, locale)) }
            val stats = listOf(
                // Since it was published, as on the video's own page.
                Stat(res.getString(R.string.studio_widget_kind_views), count(data.views)),
                Stat(res.getString(R.string.studio_widget_likes), count(data.likes)),
                Stat(res.getString(R.string.studio_widget_comments), count(data.comments))
            )
            val ofDays = listOf(
                Stat(res.getString(R.string.studio_widget_kind_watch), watched(data.watchSeconds)),
                Stat(res.getString(R.string.studio_widget_average_view), length(data.averageViewSeconds))
            )
            val first = data.days.firstOrNull()?.day
            val whole = published != null && first != null && published.atZone(zone).toLocalDate() >= first
            return face.copy(
                tap = StudioTap.Video(channel.id, video.id),
                clips = listOf(Clip(video.localizedTitle(locale.language), note, video.thumbnailUrl)),
                stats = if (large) stats + ofDays else stats,
                chart = if (large) chart(data.days, { it.views.toDouble() }) { count(it.toLong()) }?.copy(top = null) else null,
                // The chart's days, which the last two figures are of too.
                chartTitle = if (large) res.getString(R.string.studio_widget_views_chart) else null,
                chartSpan = when {
                    !large -> null
                    whole -> res.getString(R.string.studio_widget_since_published)
                    else -> res.aunString(R.string.studio_widget_period_28, WidgetLatest.DAYS)
                }
            )
        }

        // Live

        private fun live(data: WidgetLive, face: WidgetFace): WidgetFace {
            data.onAir?.let { return onAir(it, face) }
            val next = data.next
            val start = AunFormat.parseInstant(next?.startsAt)
            if (next == null || start == null) {
                return face.copy(message = message(Sign.AIR, R.string.studio_widget_no_stream_title, R.string.studio_widget_no_stream_body))
            }
            val at = start.atZone(zone)
            return face.copy(
                label = res.getString(R.string.studio_widget_next_live),
                headline = split(AunFormat.dayMonth(at.toLocalDate(), locale)),
                aside = Aside(Sign.NONE, res.clockLabel(at), Tone.QUIET, until(Duration.between(now, start))),
                line = titleOf(next)
            )
        }

        private fun onAir(stream: WidgetStream, face: WidgetFace): WidgetFace {
            val began = AunFormat.parseInstant(stream.startedAt)
            val lasted = began?.let { res.lastedLabel(Duration.between(it, now).seconds) }
            // Viewers only when the server counts them: no count is not zero.
            val viewers = stream.viewers
            return face.copy(
                onAir = res.getString(R.string.studio_widget_on_air),
                headline = if (viewers != null) Headline(AunFormat.number(viewers, locale)) else lasted?.let(::split),
                headlineNote = when {
                    viewers != null -> res.getString(R.string.studio_widget_watching_now)
                    lasted != null -> res.getString(R.string.studio_widget_on_air_for)
                    else -> null
                },
                aside = if (viewers == null || lasted == null) {
                    null
                } else {
                    Aside(Sign.NONE, lasted, Tone.QUIET, res.getString(R.string.studio_widget_on_air_for))
                },
                line = titleOf(stream),
                note = began?.let { res.aunString(R.string.studio_widget_started_at, isolate(res.clockLabel(it.atZone(zone)))) }
            )
        }

        private fun titleOf(stream: WidgetStream): String =
            if (stream.isPrivate) res.getString(R.string.studio_widget_private_stream) else stream.title

        private fun until(time: Duration): String = when {
            time.toMinutes() < 1 -> res.getString(R.string.studio_widget_soon)
            time.toHours() < HOURS_IN_DAY -> res.aunString(R.string.studio_widget_in, res.lastedLabel(time.seconds))
            else -> time.toDays().toInt().let { res.aunPlural(R.plurals.studio_widget_in_days, it, AunFormat.number(it.toLong(), locale)) }
        }

        // Comparisons

        private fun change(current: Long, previous: Long?): Aside? {
            val change = percent(current.toDouble(), previous?.toDouble())
                ?: return if (saysPeriod) Aside(Sign.NONE, "", Tone.QUIET, period) else null
            val than = if (saysPeriod) period else res.getString(R.string.studio_widget_than_before)
            return Aside(arrow(change), percentOf(change), mood(change), than)
        }

        private fun compared(label: Int, current: Long, previous: Long?): Stat =
            compared(label, count(current), current.toDouble(), previous?.toDouble())

        private fun compared(label: Int, value: String, current: Double, previous: Double?): Stat {
            val change = percent(current, previous) ?: return Stat(res.getString(label), value)
            return Stat(res.getString(label), value, percentOf(change), arrow(change), mood(change))
        }

        private fun chart(days: List<WidgetDay>, value: (WidgetDay) -> Double, say: (Double) -> String): Chart? {
            if (days.size < 2) return null
            val values = days.map(value)
            // Numbers saved yesterday end on yesterday: that day is over, and is called by its date.
            val unfinished = days.last().day == now.atZone(zone).toLocalDate()
            val last = say(values.last())
            return Chart(
                values,
                bars = days.size <= MOST_BARS,
                from = dayOf(days.first()),
                to = if (unfinished) {
                    res.aunString(R.string.studio_widget_today, last)
                } else {
                    res.aunString(R.string.studio_widget_day_value, isolate(dayOf(days.last())), last)
                },
                unfinished = unfinished,
                top = if (large && values.max() > 0) say(values.max()) else null
            )
        }
    }

    private fun count(value: Long): String = res.compactCount(value)

    private fun length(seconds: Double): String = AunFormat.duration(seconds.roundToLong(), locale)

    /** None is a word in Arabic: «٠» on its own reads as a dot. */
    private fun watched(seconds: Long): String = if (seconds < 1) {
        res.aunString(R.string.studio_widget_none_word, AunFormat.number(0L, locale))
    } else {
        res.watchTimeLabel(seconds.toDouble())
    }

    private fun dayOf(day: WidgetDay): String = day.day?.let { AunFormat.dayMonth(it, locale) } ?: day.date

    private fun readout(name: String, value: String): String = res.aunString(R.string.studio_widget_day_value, name, value)

    /** A whole percent, as the web's `changePercent`: none when there was nothing before to compare with. */
    private fun percent(current: Double, previous: Double?): Int? =
        if (previous == null || previous <= 0) null else ((current - previous) / previous * PERCENT).roundToInt()

    private fun percentOf(change: Int): String = AunFormat.percent(abs(change) / PERCENT, locale)

    private fun arrow(change: Int): Sign = if (change > 0) {
        Sign.UP
    } else if (change < 0) {
        Sign.DOWN
    } else {
        Sign.LEVEL
    }

    private fun mood(change: Int): Tone = if (change > 0) {
        Tone.GOOD
    } else if (change < 0) {
        Tone.BAD
    } else {
        Tone.QUIET
    }

    private fun share(row: WidgetAudience.Row): String = if (row.share < UNDER_ONE) {
        res.aunString(R.string.studio_widget_less_than, AunFormat.percent(ONE_PERCENT, locale))
    } else {
        AunFormat.percent(row.share, locale)
    }

    private fun sourceName(key: String): String = SOURCES[key]?.let(res::getString) ?: key

    private fun deviceName(key: String): String = DEVICE_NAMES[key]?.let(res::getString) ?: key

    private fun countryName(code: String): String = if (code == WidgetAudience.OTHER) {
        res.getString(R.string.studio_widget_other_countries)
    } else {
        Locale.Builder().runCatching { setRegion(code).build() }.getOrNull()?.getDisplayCountry(locale)?.ifEmpty { null } ?: code
    }

    // What is the matter

    private fun message(sign: Sign, title: Int, body: Int, button: Int? = null) =
        Message(sign, res.getString(title), res.getString(body), button?.let(res::getString))

    private fun signedOut(expired: Boolean) = message(
        Sign.KEY,
        if (expired) R.string.studio_widget_expired_title else R.string.studio_widget_signed_out_title,
        R.string.studio_widget_signed_out_body,
        R.string.studio_widget_open_studio
    )

    private fun noChannel() =
        message(
            Sign.CHANNEL,
            R.string.studio_widget_no_channel_title,
            R.string.studio_widget_no_channel_body,
            R.string.studio_widget_open_studio
        )

    private fun gone() =
        message(Sign.CHANNEL, R.string.studio_widget_gone_title, R.string.studio_widget_gone_body, R.string.studio_widget_gone_button)

    private fun noAccess() = message(Sign.LOCK, R.string.studio_widget_no_access_title, R.string.studio_widget_no_access_body)

    private fun noLive() = message(Sign.LOCK, R.string.studio_widget_no_live_title, R.string.studio_widget_no_live_body)

    private fun offline() =
        message(Sign.OFFLINE, R.string.studio_widget_offline_title, R.string.studio_widget_offline_body, R.string.studio_widget_retry)

    private fun failed() =
        message(Sign.WARNING, R.string.studio_widget_failed_title, R.string.studio_widget_failed_body, R.string.studio_widget_retry)

    private fun noVideos() = message(Sign.FILM, R.string.studio_widget_empty_title, R.string.studio_widget_empty_body)

    // For a screen reader

    private fun spoken(face: WidgetFace): String {
        val parts = buildList {
            add(face.label)
            add(face.owner?.line?.let(::isolate))
            add(face.longContext ?: face.context)
            add(face.onAir)
            if (face.loading) add(res.getString(R.string.studio_widget_loading))
            face.message?.let {
                add(it.title)
                add(it.body)
            }
            face.headline?.let { add(listOfNotNull(it.number + it.after, face.headlineNote).joinToString(" ")) }
            add(face.line?.let(::isolate))
            add(face.note)
            face.aside?.let { add(listOf(changed(it.sign, it.figure), it.caption).filter(String::isNotEmpty).joinToString(" ")) }
            face.stats.forEach { s -> add(readout(s.label, s.value) + (s.note?.let { " " + changed(s.sign, it) } ?: "")) }
            face.groups.forEach { g ->
                add(g.title)
                g.rows.forEach { add(readout(it.name, it.value)) }
            }
            face.clips.forEach { c -> add(c.note?.let { readout(isolate(c.title), it) } ?: isolate(c.title)) }
            add(face.chart?.to)
            add(face.stamp?.long)
        }
        return parts.filterNot { it.isNullOrBlank() }.distinct().joinToString(comma)
    }

    private fun changed(sign: Sign, figure: String): String = when (sign) {
        Sign.UP -> res.aunString(R.string.studio_widget_spoken_up, figure)
        Sign.DOWN -> res.aunString(R.string.studio_widget_spoken_down, figure)
        else -> figure
    }

    companion object {
        private const val LARGE_SOURCES = 4
        private const val MEDIUM_SOURCES = 5
        private const val COUNTRIES = 3
        private const val DEVICES = 3
        private const val HOURS_IN_DAY = 24
        private const val PERCENT = 100.0
        private const val ONE_PERCENT = 0.01
        private const val UNDER_ONE = 0.005
        private const val MOST_BARS = 31

        private val SOURCES = mapOf(
            "home" to R.string.studio_widget_source_home,
            "search" to R.string.studio_widget_source_search,
            "subscriptions" to R.string.studio_widget_source_subscriptions,
            "channel" to R.string.studio_widget_source_channel,
            "playlist" to R.string.studio_widget_source_playlist,
            "up_next" to R.string.studio_widget_source_up_next,
            "explore" to R.string.studio_widget_source_explore,
            "library" to R.string.studio_widget_source_library,
            "notification" to R.string.studio_widget_source_notification,
            "embed" to R.string.studio_widget_source_embed,
            "external" to R.string.studio_widget_source_external,
            "direct" to R.string.studio_widget_source_direct,
            "unknown" to R.string.studio_widget_source_unknown
        )
        private val DEVICE_NAMES = mapOf(
            "phone" to R.string.studio_widget_device_phone,
            "tablet" to R.string.studio_widget_device_tablet,
            "desktop" to R.string.studio_widget_device_desktop,
            "tv" to R.string.studio_widget_device_tv,
            "unknown" to R.string.studio_widget_device_unknown
        )

        /** "15.6K views" is a number and what follows it; a word on its own («ألفان») is the number. */
        internal fun split(text: String): Headline {
            val plain = text.filterNot { it in '\u2066'..'\u2069' || it == '\u200F' }
            val end = plain.indexOfFirst { !it.isDigit() && it !in ".,\u066B\u066C" }.let { if (it < 0) plain.length else it }
            return if (end == 0) Headline(plain) else Headline(plain.substring(0, end), plain.substring(end))
        }
    }
}
