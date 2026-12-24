package net.alummahnow.admin

import java.time.Duration
import java.time.Instant
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sin
import net.alummahnow.core.bridge.admin.AdminContent
import net.alummahnow.core.bridge.admin.AdminCosts
import net.alummahnow.core.bridge.admin.AdminDays
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.admin.AdminHealth
import net.alummahnow.core.bridge.admin.AdminIncident
import net.alummahnow.core.bridge.admin.AdminJobs
import net.alummahnow.core.bridge.admin.AdminLive
import net.alummahnow.core.bridge.admin.AdminMeter
import net.alummahnow.core.bridge.admin.AdminNewsletter
import net.alummahnow.core.bridge.admin.AdminPart.Ok
import net.alummahnow.core.bridge.admin.AdminPipeline
import net.alummahnow.core.bridge.admin.AdminPlayback
import net.alummahnow.core.bridge.admin.AdminShare
import net.alummahnow.core.bridge.admin.AdminSite
import net.alummahnow.core.bridge.admin.AdminSitePart
import net.alummahnow.core.bridge.admin.AdminStream
import net.alummahnow.core.bridge.admin.AdminTopVideo
import net.alummahnow.core.bridge.admin.AdminUsers
import net.alummahnow.core.bridge.admin.AdminViews
import net.alummahnow.core.bridge.admin.AdminVisits
import net.alummahnow.core.bridge.admin.AdminWaiting
import net.alummahnow.core.bridge.admin.AdminWaitingKind

/** Made-up figures for pictures and tests (SampleItems.kt has the items and people); the Apple Admin app's sample shows the same site. */
class SampleBoard(private val arabic: Boolean, private val now: Instant, private val state: State = State.USUAL) {
    enum class State { USUAL, TROUBLE, QUIET }

    private val trouble = state == State.TROUBLE
    private val quiet = state == State.QUIET

    internal fun ago(minutes: Long): Instant = now.minus(Duration.ofMinutes(minutes))

    internal fun say(english: String, arabic: String) = if (this.arabic) arabic else english

    /** The same days every time: a weekly wave, a slow rise and unevenness. */
    private fun wave(ago: Int, noise: Double, seed: Double): Double {
        val i = 200.0 - ago
        val chance = sin(i * 127.1 + seed * 311.7) * 43758.5453
        val uneven = noise * 2 * (chance - floor(chance) - 0.5)
        return maxOf(0.05, 1 + 0.16 * sin((i + seed) * 2 * Math.PI / 7) + uneven - 0.006 * ago) * if (ago == 0) 0.62 else 1.0
    }

    private fun days(count: Int, usual: Double, noise: Double, seed: Double) =
        AdminDays(List(count) { round(usual * wave(count - 1 - it, noise, seed)) })

    internal val oldCity = say("Old City Walks", "جولات المدينة")
    internal val kitchen = say("Family Kitchen", "مطبخ العائلة")
    internal val garden = say("Morning Garden", "حديقة الصباح")
    internal val fez = say("Inside the old city of Fez", "في أزقة فاس القديمة")
    internal val bread = say("Baking bread for a village", "خبز لقرية كاملة")
    internal val friday = say("Friday from Istanbul", "الجمعة من إسطنبول")
    internal val rahman = say("Surah Ar-Rahman, Makkah", "سورة الرحمن من مكة المكرمة")
    internal val fajr = say("After Fajr: a quiet hour", "بعد الفجر: ساعة هادئة")
    internal val well = say("Building the well, week three", "حفر البئر، الأسبوع الثالث")
    internal val relief = say("Hope Relief", "أمل للإغاثة")

    fun figures(): AdminFigures {
        val views = days(181, 14_200.0, 0.12, 8.0)
        val month = views.last(30).total
        return AdminFigures(
            asOf = now,
            waiting = Ok(if (quiet) emptyList() else waiting),
            site = Ok(site()),
            costs = Ok(costs()),
            visits = Ok(visits()),
            views = Ok(
                AdminViews(
                    views,
                    listOf(
                        AdminTopVideo("demo-0", rahman, (month * 0.118).toLong(), 0.26),
                        AdminTopVideo("demo-1", friday, (month * 0.081).toLong(), -0.09),
                        AdminTopVideo("demo-2", fez, (month * 0.047).toLong(), 0.52),
                        AdminTopVideo("demo-3", bread, (month * 0.033).toLong(), null)
                    )
                )
            ),
            users = Ok(AdminUsers(12_486, days(181, 46.0, 0.24, 1.0), creators = 214, withoutTier = 6)),
            playback = days(181, 9400.0, 0.15, 5.0).let { plays ->
                Ok(AdminPlayback(plays, days(181, 21.0, 0.5, 6.0), plays.last(7).total * 262, 1.18, 1.38, 0.0042, 58))
            },
            content = Ok(AdminContent(8412, 3170, 268, days(181, 30.0, 0.5, 9.0), 41_700_000_000_000)),
            newsletter = Ok(AdminNewsletter(3264, 1910, 1354, days(181, 14.0, 0.5, 12.0), now.minus(Duration.ofDays(4)))),
            live = Ok(live()),
            jobs = Ok(work())
        )
    }

    private fun visits(): AdminVisits {
        val visits = days(181, 2850.0, 0.13, 2.0)
        return AdminVisits(
            visits,
            sources = shares(visits, "search" to 0.42, "direct" to 0.22, "social" to 0.21, "platform" to 0.10, "site" to 0.05),
            landing = shares(
                visits,
                "watch" to 0.46,
                "home" to 0.21,
                "shorts" to 0.14,
                "channel" to 0.09,
                "search" to 0.05,
                "other" to 0.05
            ),
            devices = shares(visits, "phone" to 0.64, "desktop" to 0.29, "tablet" to 0.07)
        )
    }

    private fun work() = AdminJobs(
        running = if (quiet) 0 else 4,
        queued = if (quiet) 0 else 27,
        waiting = if (quiet) 0 else 3,
        failed = if (quiet) 0 else 2,
        doneByHour = List(24) { round(58 * wave(24 - it, 0.45, 11.0)) },
        failedByHour = List(24) {
            when {
                it % 6 == 1 -> if (trouble) 3.0 else 1.0
                it == 9 -> 2.0
                else -> 0.0
            }
        },
        pipelines = if (quiet) {
            emptyList()
        } else {
            listOf(
                AdminPipeline("media", 2, 14, 1),
                AdminPipeline("captions", 1, 9, 0),
                AdminPipeline("imports", 1, 3, 1),
                AdminPipeline("mail", 0, 1, 0)
            )
        }
    )

    private fun shares(days: AdminDays, vararg parts: Pair<String, Double>) =
        parts.map { AdminShare(it.first, it.second * days.last(30).total) }

    private fun live() = AdminLive(
        onAir = if (quiet) {
            emptyList()
        } else {
            listOf(
                AdminStream("s-1", friday, ago(134), 1284, 1613),
                AdminStream("s-2", fajr, ago(47), 312, 340),
                AdminStream("s-3", null, ago(9), 4, 5)
            )
        },
        next = listOf(AdminStream("s-4", rahman, ago(-300)), AdminStream("s-5", well, ago(-27 * 60))),
        finished = listOf(
            AdminStream("s-6", fez, ago(26 * 60), peak = 906, endedAt = ago(1464)),
            AdminStream("s-7", bread, ago(51 * 60), peak = 233, endedAt = ago(50 * 60))
        )
    )

    private fun costs(): AdminCosts {
        val dear = if (trouble) 2.1 else 1.0
        val spent = AdminDays(List(DAY) { round((if (it == 0) 21.4 else 8.6 * wave(DAY - 1 - it, 0.3, 3.0)) * dear * 100) / 100 })
        val vendors = listOf("cloudflare" to 0.52, "bunny" to 0.27, "fixed" to 0.13, "deepl" to 0.06, "resend" to 0.02)
        return AdminCosts(
            days = spent,
            monthToDate = spent.total,
            projected = spent.total + (31 - DAY) * 9.6 * dear,
            budget = 500.0,
            vendors = vendors.map { AdminShare(it.first, it.second * spent.total) },
            meters = listOf(
                AdminMeter("workers_requests", 8.31e6, 1e7),
                AdminMeter("queues_operations", 6.4e5, 1e6),
                AdminMeter("do_requests", if (trouble) 1.31e6 else 5.9e5, 1e6),
                AdminMeter("workers_cpu_ms", 1.24e7, 3e7),
                AdminMeter("kv_writes", 3.7e5, 1e6)
            )
        )
    }

    private fun site(): AdminSite {
        val names = listOf(
            say("Website", "الموقع"), say("Videos API", "واجهة المرئيات"), say("Sign-in", "تسجيل الدخول"), say("Studio", "الاستوديو"),
            say("Playback", "التشغيل"), say("Uploads", "الرفع"), say("Search", "البحث"), say("Email", "البريد"),
            say("Live streams", "البث المباشر")
        )
        return AdminSite(
            parts = names.mapIndexed { index, name ->
                val down = trouble && index == names.lastIndex
                AdminSitePart("part-$index", name, if (down) AdminHealth.MAJOR else AdminHealth.OPERATIONAL, 36L + index * 17)
            },
            uptime = if (trouble) 0.9991 else 0.99946,
            days = List(90) {
                when (89 - it) {
                    in 82..89 -> null
                    37 -> 0.962
                    0 -> if (trouble) 0.971 else 1.0
                    else -> 1.0
                }
            },
            incidents = if (trouble) {
                listOf(
                    AdminIncident(
                        say("Live streams do not start", "البث المباشر لا يبدأ"),
                        "investigating",
                        ago(34)
                    )
                )
            } else {
                emptyList()
            }
        )
    }

    private val waiting = listOf(
        AdminWaiting(AdminWaitingKind.REPORTS, 3, ago(53 * 60), overdue = 1),
        AdminWaiting(AdminWaitingKind.ERRORS, 3, ago(30 * 60)),
        AdminWaiting(AdminWaitingKind.JOBS, 2, ago(270)),
        AdminWaiting(AdminWaitingKind.APPEALS, 1, ago(95)),
        AdminWaiting(AdminWaitingKind.KIDS, 2, ago(20 * 60)),
        AdminWaiting(AdminWaitingKind.SIGNALS, 2, ago(9 * 60)),
        AdminWaiting(AdminWaitingKind.ACCESS, 2, ago(90 * 60)),
        AdminWaiting(AdminWaitingKind.APPROVALS, 1, ago(120)),
        AdminWaiting(AdminWaitingKind.CONTACT, 2, ago(21 * 60)),
        AdminWaiting(AdminWaitingKind.CATEGORIES, 2, ago(40 * 60))
    )

    private companion object {
        const val DAY = 24
    }
}
