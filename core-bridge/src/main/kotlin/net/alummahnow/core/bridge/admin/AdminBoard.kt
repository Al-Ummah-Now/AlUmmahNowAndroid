package net.alummahnow.core.bridge.admin

import java.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// The figures of the Admin app: admin-api `GET /api/widgets/summary`, one state a section. The Apple Admin app has the same
// shapes (AlUmmahNowApple `AUNCoreBridge/Admin/AdminBoard.swift`). They can be saved: the widgets keep the last ones.

/** A part of the figures: what the server gave, or why there is nothing. */
@Serializable(AdminPartSerializer::class)
sealed interface AdminPart<out T> {
    data class Ok<T>(val it: T) : AdminPart<T>

    /** This account may not see it. */
    data object Forbidden : AdminPart<Nothing>

    /** The server has nothing yet, could not read it, or sent what this version cannot. */
    data object Unavailable : AdminPart<Nothing>

    val value: T? get() = (this as? Ok)?.it
}

/** A moment, saved as the milliseconds since 1970. */
typealias Moment =
    @Serializable(MomentSerializer::class)
    Instant

internal object MomentSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Moment", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeLong(value.toEpochMilli())

    override fun deserialize(decoder: Decoder): Instant = Instant.ofEpochMilli(decoder.decodeLong())
}

internal class AdminPartSerializer<T>(value: KSerializer<T>) : KSerializer<AdminPart<T>> {
    @Serializable
    private class Saved<T>(val value: T? = null, val isForbidden: Boolean = false)

    private val saved = Saved.serializer(value)
    override val descriptor: SerialDescriptor = saved.descriptor

    override fun serialize(encoder: Encoder, value: AdminPart<T>) =
        encoder.encodeSerializableValue(saved, Saved(value.value, isForbidden = value == AdminPart.Forbidden))

    override fun deserialize(decoder: Decoder): AdminPart<T> {
        val read = decoder.decodeSerializableValue(saved)
        val value = read.value
        return when {
            value != null -> AdminPart.Ok(value)
            read.isForbidden -> AdminPart.Forbidden
            else -> AdminPart.Unavailable
        }
    }
}

/** A count each day, oldest first; the last day has only begun. */
@Serializable
data class AdminDays(
    val counts: List<Double>,
    /** The server's own comparisons by period, where it sends fewer days than one needs. */
    val changes: Map<Int, Double> = emptyMap()
) {
    val today: Double get() = counts.lastOrNull() ?: 0.0

    fun last(days: Int) = AdminDays(counts.takeLast(days), changes)

    val total: Double get() = counts.sum()

    /** The whole days of a period against as many before it, 0.12 for 12% more; null without days to compare with. */
    fun change(days: Int): Double? {
        changes[days]?.let { return it }
        val whole = counts.dropLast(1)
        if (whole.size < days * 2) return null
        val before = whole.dropLast(days).takeLast(days).sum()
        return if (before > 0) whole.takeLast(days).sum() / before - 1 else null
    }
}

/** A named share of a total: a source, a page, a vendor. */
@Serializable
data class AdminShare(val id: String, val amount: Double)

/** A line of the Cloudflare plan: `workers_requests`, `kv_writes`, as the server names it. */
@Serializable
data class AdminMeter(val id: String, val used: Double, val included: Double)

@Serializable
data class AdminCosts(
    val days: AdminDays,
    val monthToDate: Double,
    val projected: Double,
    /** Null while none is set. */
    val budget: Double?,
    val vendors: List<AdminShare>,
    val meters: List<AdminMeter> = emptyList()
) {
    val isOver: Boolean get() = budget != null && projected > budget
}

@Serializable
data class AdminUsers(val total: Long, val joined: AdminDays, val creators: Long?, val withoutTier: Long?)

/** [sources], [landing] and [devices] are of the period asked for. */
@Serializable
data class AdminVisits(
    val visits: AdminDays,
    val sources: List<AdminShare>,
    val landing: List<AdminShare> = emptyList(),
    val devices: List<AdminShare> = emptyList()
)

@Serializable
data class AdminTopVideo(val id: String, val title: String, val views: Long, val change: Double?)

@Serializable
data class AdminViews(val views: AdminDays, val top: List<AdminTopVideo>)

@Serializable
data class AdminPlayback(
    val plays: AdminDays,
    val errors: AdminDays,
    val watchSeconds: Double,
    /** From the press to the picture; null without plays. */
    val startSeconds: Double?,
    val startSecondsBefore: Double?,
    /** Of the time watched, 0–1. */
    val buffering: Double?,
    val neverStarted: Long
)

@Serializable
data class AdminContent(
    val videos: Long,
    val shorts: Long,
    val channels: Long,
    val added: AdminDays,
    /** Null for those who may not see it. */
    val storageBytes: Long?
)

@Serializable
data class AdminNewsletter(
    val total: Long,
    val english: Long,
    val arabic: Long,
    val joined: AdminDays,
    val lastSentAt: Moment?
)

enum class AdminHealth { OPERATIONAL, MAINTENANCE, DEGRADED, PARTIAL, MAJOR }

@Serializable
data class AdminSitePart(val id: String, val name: String, val health: AdminHealth, val milliseconds: Long? = null)

/** [status] is the server's: `investigating`, `identified`, `monitoring`. */
@Serializable
data class AdminIncident(val title: String, val status: String, val startedAt: Moment)

/** [days] are the last 90 days' uptime, oldest first; null was not measured. */
@Serializable
data class AdminSite(
    val parts: List<AdminSitePart>,
    val uptime: Double?,
    val days: List<Double?>,
    val incidents: List<AdminIncident> = emptyList()
) {
    val troubled: List<AdminSitePart> get() = parts.filter { it.health != AdminHealth.OPERATIONAL }
}

/** [title] is null for a stream that is not public. */
@Serializable
data class AdminStream(
    val id: String,
    val title: String?,
    val startedAt: Moment,
    /** Null where the server does not say. */
    val viewers: Long? = null,
    val peak: Long = 0,
    val endedAt: Moment? = null
)

/** [total] counts every stream on air; the server names only the first ones. */
@Serializable
data class AdminLive(
    val onAir: List<AdminStream>,
    val next: List<AdminStream>,
    val finished: List<AdminStream>,
    val total: Int = onAir.size
) {
    val watching: Long get() = onAir.sumOf { it.viewers ?: 0 }
}

/** A kind of work on the server: `media`, `captions`. */
@Serializable
data class AdminPipeline(val id: String, val running: Int, val queued: Int, val failed: Int)

@Serializable
data class AdminJobs(
    val running: Int,
    val queued: Int,
    val waiting: Int,
    val failed: Int,
    /** The last 24 hours, oldest first. */
    val doneByHour: List<Double>,
    val failedByHour: List<Double>,
    val pipelines: List<AdminPipeline> = emptyList()
)

/** What waits for a person, by kind. */
enum class AdminWaitingKind { REVIEWS, APPEALS, KIDS, REPORTS, SIGNALS, ACCESS, APPROVALS, CONTACT, CATEGORIES, ERRORS, JOBS }

@Serializable
data class AdminWaiting(
    val kind: AdminWaitingKind,
    val count: Int,
    val oldest: Moment?,
    val overdue: Int = 0,
    val hasMore: Boolean = false
)

/** Which figures a page or a widget is about; [wire] is the server's name for the section. */
enum class AdminFigure(val wire: String) {
    COSTS("costs"),
    VISITS("visits"),
    VIEWS("videos"),
    USERS("users"),
    PLAYBACK("playback"),
    CONTENT("content"),
    NEWSLETTER("newsletter")
}

@Serializable
data class AdminFigures(
    val asOf: Moment,
    val waiting: AdminPart<List<AdminWaiting>> = AdminPart.Unavailable,
    val site: AdminPart<AdminSite> = AdminPart.Unavailable,
    val costs: AdminPart<AdminCosts> = AdminPart.Unavailable,
    val visits: AdminPart<AdminVisits> = AdminPart.Unavailable,
    val views: AdminPart<AdminViews> = AdminPart.Unavailable,
    val users: AdminPart<AdminUsers> = AdminPart.Unavailable,
    val playback: AdminPart<AdminPlayback> = AdminPart.Unavailable,
    val content: AdminPart<AdminContent> = AdminPart.Unavailable,
    val newsletter: AdminPart<AdminNewsletter> = AdminPart.Unavailable,
    val live: AdminPart<AdminLive> = AdminPart.Unavailable,
    val jobs: AdminPart<AdminJobs> = AdminPart.Unavailable
)

/** A section of the summary; [wire] is the server's name for it. */
enum class AdminFigurePart(
    val wire: String,
    /** The others are as they are now, whatever period is asked for. */
    val hasPeriod: Boolean = false,
    /** A curve is drawn over the days before it, so it needs the longest period for a shorter one. */
    val hasCurve: Boolean = false
) {
    ATTENTION("attention"),
    HEALTH("health"),
    LIVE("live"),
    JOBS("jobs"),
    COSTS("costs"),
    CLOUD("cloud"),
    USERS("users", hasPeriod = true),
    VISITS("visits", hasPeriod = true, hasCurve = true),
    VIEWS("videos", hasPeriod = true, hasCurve = true),
    PLAYBACK("playback", hasPeriod = true, hasCurve = true),
    CONTENT("content", hasPeriod = true),
    NEWSLETTER("newsletter", hasPeriod = true)
}

/** The figures of the app and its widgets. [language] is `en` or `ar`: the server names parts and incidents in both. */
interface AdminFigureReading {
    /** What the first page shows: what waits, the site, costs, the last 30 days, live streams and jobs. */
    suspend fun overview(language: String): AdminFigures

    /** One kind of figures for 7, 30 or 90 days, with the days before to compare with; every other part is unavailable. */
    suspend fun figures(figure: AdminFigure, days: Int, language: String): AdminFigures

    /**
     * The parts that all widgets of a device need, by period (7, 30 or 90 days), in as few requests as the periods allow. Parts nobody
     * asked for are unavailable.
     */
    suspend fun widgets(asked: Map<Int, Set<AdminFigurePart>>, language: String): Map<Int, AdminFigures>
}
