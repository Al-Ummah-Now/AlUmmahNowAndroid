package net.alummahnow.admin

import java.time.Duration
import java.time.Instant
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sin
import net.alummahnow.core.bridge.admin.AdminBoard
import net.alummahnow.core.bridge.admin.AdminCause
import net.alummahnow.core.bridge.admin.AdminChannel
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminContent
import net.alummahnow.core.bridge.admin.AdminCosts
import net.alummahnow.core.bridge.admin.AdminDays
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Evidence
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminDecision.Reason
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.admin.AdminHealth
import net.alummahnow.core.bridge.admin.AdminIncident
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.core.bridge.admin.AdminJobs
import net.alummahnow.core.bridge.admin.AdminLive
import net.alummahnow.core.bridge.admin.AdminMeter
import net.alummahnow.core.bridge.admin.AdminNewsletter
import net.alummahnow.core.bridge.admin.AdminPerson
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

/** Made-up figures, items and people for pictures and tests; the Apple Admin app's sample shows the same site. */
class SampleBoard(private val arabic: Boolean, private val now: Instant, private val state: State = State.USUAL) {
    enum class State { USUAL, TROUBLE, QUIET }

    private val trouble = state == State.TROUBLE
    private val quiet = state == State.QUIET

    private fun ago(minutes: Long): Instant = now.minus(Duration.ofMinutes(minutes))

    private fun say(english: String, arabic: String) = if (this.arabic) arabic else english

    /** The same days every time: a weekly wave, a slow rise and unevenness. */
    private fun wave(ago: Int, noise: Double, seed: Double): Double {
        val i = 200.0 - ago
        val chance = sin(i * 127.1 + seed * 311.7) * 43758.5453
        val uneven = noise * 2 * (chance - floor(chance) - 0.5)
        return maxOf(0.05, 1 + 0.16 * sin((i + seed) * 2 * Math.PI / 7) + uneven - 0.006 * ago) * if (ago == 0) 0.62 else 1.0
    }

    private fun days(count: Int, usual: Double, noise: Double, seed: Double) =
        AdminDays(List(count) { round(usual * wave(count - 1 - it, noise, seed)) })

    private val oldCity = say("Old City Walks", "جولات المدينة")
    private val kitchen = say("Family Kitchen", "مطبخ العائلة")
    private val garden = say("Morning Garden", "حديقة الصباح")
    private val fez = say("Inside the old city of Fez", "في أزقة فاس القديمة")
    private val bread = say("Baking bread for a village", "خبز لقرية كاملة")
    private val friday = say("Friday from Istanbul", "الجمعة من إسطنبول")
    private val rahman = say("Surah Ar-Rahman, Makkah", "سورة الرحمن من مكة المكرمة")
    private val fajr = say("After Fajr: a quiet hour", "بعد الفجر: ساعة هادئة")
    private val well = say("Building the well, week three", "حفر البئر، الأسبوع الثالث")
    private val viewer = say("A viewer", "أحد المشاهدين")

    fun board() = AdminBoard(
        figures = figures(),
        decisions = if (quiet) emptyList() else decisions,
        checks = listOf(
            AdminCheck(AdminCheck.Kind.VIDEOS, AdminCheck.State.OFF),
            AdminCheck(AdminCheck.Kind.KIDS, AdminCheck.State.ON),
            AdminCheck(AdminCheck.Kind.TEXT, AdminCheck.State.ON)
        ),
        causes = if (quiet) emptyList() else causes,
        jobs = if (quiet) emptyList() else jobs,
        people = people,
        channels = channels
    )

    private fun figures(): AdminFigures {
        val visits = days(181, 2850.0, 0.13, 2.0)
        val views = days(181, 14_200.0, 0.12, 8.0)
        val month = views.last(30).total
        return AdminFigures(
            asOf = now,
            waiting = if (quiet) emptyList() else waiting,
            site = site(),
            costs = costs(),
            visits = AdminVisits(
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
            ),
            views = AdminViews(
                views,
                listOf(
                    AdminTopVideo(rahman, (month * 0.118).toLong(), 0.26),
                    AdminTopVideo(friday, (month * 0.081).toLong(), -0.09),
                    AdminTopVideo(fez, (month * 0.047).toLong(), 0.52),
                    AdminTopVideo(bread, (month * 0.033).toLong(), null)
                )
            ),
            users = AdminUsers(12_486, days(181, 46.0, 0.24, 1.0), creators = 214, withoutTier = 6),
            playback = days(181, 9400.0, 0.15, 5.0).let { plays ->
                AdminPlayback(plays, days(181, 21.0, 0.5, 6.0), plays.last(7).total * 262, 1.18, 1.38, 0.0042, 58)
            },
            content = AdminContent(8412, 3170, 268, days(181, 30.0, 0.5, 9.0), 41_700_000_000_000),
            newsletter = AdminNewsletter(3264, 1910, 1354, days(181, 14.0, 0.5, 12.0), now.minus(Duration.ofDays(4))),
            live = live(),
            jobs = AdminJobs(
                running = if (quiet) 0 else 4,
                queued = if (quiet) 0 else 27,
                waiting = if (quiet) 0 else 3,
                failed = if (quiet) 0 else 2,
                doneByHour = List(24) { round(58 * wave(24 - it, 0.45, 11.0)) },
                failedToday = if (trouble) 12 else 6,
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
        )
    }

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
                AdminSitePart(name, if (down) AdminHealth.MAJOR else AdminHealth.OPERATIONAL, 36L + index * 17)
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
                        AdminIncident.State.INVESTIGATING,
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
        AdminWaiting(AdminWaitingKind.SIGNALS, 1, ago(9 * 60)),
        AdminWaiting(AdminWaitingKind.ACCESS, 1, ago(90 * 60)),
        AdminWaiting(AdminWaitingKind.APPROVALS, 1, ago(120)),
        AdminWaiting(AdminWaitingKind.CONTACT, 1, ago(21 * 60)),
        AdminWaiting(AdminWaitingKind.CATEGORIES, 1, ago(40 * 60))
    )

    private val decisions = listOf(
        AdminDecision(
            "d-report-1", Kind.REPORTS, say("Send me your card number to join", "أرسل رقم بطاقتك لتنضم"),
            say("Comment by Quick Prizes", "تعليق من جوائز سريعة"), ago(53 * 60), listOf(Reason.SCAM, Reason.SPAM),
            listOf(
                Evidence(say("Send me your card number to join the draw.", "أرسل رقم بطاقتك لتدخل السحب.")),
                Evidence(say("This account asks everybody for money.", "هذا الحساب يطلب المال من الجميع."), viewer),
                Evidence(say("Same message on five videos.", "الرسالة نفسها على خمسة مرئيات."), viewer)
            ),
            due = ago(5 * 60), reports = 5, score = 0.93
        ),
        AdminDecision(
            "d-report-2",
            Kind.REPORTS,
            say("Street food at night", "طعام الشارع ليلًا"),
            oldCity,
            ago(16 * 60),
            listOf(Reason.COPYRIGHT),
            listOf(Evidence(say("The music from minute two is ours.", "الموسيقى من الدقيقة الثانية لنا."), viewer, 128)),
            reports = 1
        ),
        AdminDecision(
            "d-report-3",
            Kind.REPORTS,
            say("Cooking for beginners", "الطبخ للمبتدئين"),
            say("Channel", "قناة"),
            ago(6 * 60),
            listOf(Reason.IMPERSONATION),
            listOf(Evidence(say("It uses the name and picture of our channel.", "تستخدم اسم قناتنا وصورتها."), viewer)),
            reports = 2
        ),
        AdminDecision(
            "d-appeal-1", Kind.APPEALS, say("Debate night", "ليلة مناظرة"), say("Campus Voices", "أصوات الجامعة"), ago(95),
            listOf(Reason.HARASSMENT),
            listOf(
                Evidence(
                    say(
                        "Both speakers agreed to the format, and the heated part is two minutes of ninety.",
                        "وافق المتحدثان على هذا الأسلوب، والجزء الحاد دقيقتان من تسعين."
                    ),
                    say("The creator", "صاحب المرئي")
                ),
                Evidence(say("You never listen, do you?", "أنت لا تسمع أحدًا، أليس كذلك؟"), seconds = 2712)
            ),
            due = now.plus(Duration.ofMinutes(25)), score = 0.55
        ),
        AdminDecision(
            "d-kids-1",
            Kind.KIDS,
            say("Paper boats and rivers", "قوارب من ورق وأنهار"),
            garden,
            ago(20 * 60),
            listOf(Reason.KIDS_SCARY, Reason.KIDS_UNSURE),
            listOf(Evidence(say("The river took the little boat away forever.", "أخذ النهر القارب الصغير إلى الأبد."), seconds = 74)),
            score = 0.48
        ),
        AdminDecision(
            "d-kids-2",
            Kind.KIDS,
            say("Counting with dates", "نعدّ بالتمر"),
            kitchen,
            ago(5 * 60),
            listOf(Reason.KIDS_ADVERT),
            listOf(Evidence(say("Ask your parents to buy this box.", "اطلب من والديك شراء هذه العلبة."), seconds = 201)),
            score = 0.61
        ),
        AdminDecision(
            "d-text-1",
            Kind.TEXT,
            say("People like you should not speak here", "أمثالك لا يحق لهم الكلام هنا"),
            say("Comment on Debate night", "تعليق على ليلة مناظرة"),
            ago(9 * 60),
            listOf(Reason.HARASSMENT),
            listOf(Evidence(say("People like you should not speak here.", "أمثالك لا يحق لهم الكلام هنا."))),
            score = 0.81
        ),
        AdminDecision(
            "d-access-1",
            Kind.ACCESS,
            say("Mariam Siddiq", "مريم صدّيق"),
            say("Asks to publish", "تطلب النشر"),
            ago(90 * 60),
            evidence = listOf(
                Evidence(
                    say(
                        "I film our village cooperative: bread, olives and the school garden.",
                        "أصوّر تعاونية قريتنا: الخبز والزيتون وحديقة المدرسة."
                    )
                )
            ),
            proposal = say("Creator", "صانع محتوى")
        ),
        AdminDecision(
            "d-approval-1",
            Kind.APPROVALS,
            say("Move a channel to another owner", "نقل قناة إلى مالك آخر"),
            say("Asked by Huda Karim", "بطلب من هدى كريم"),
            ago(120),
            proposal = say("Hope Relief", "أمل للإغاثة")
        ),
        AdminDecision(
            "d-message-1",
            Kind.MESSAGES,
            say("I cannot sign in on my new phone", "لا أستطيع الدخول من هاتفي الجديد"),
            say("Khalid N.", "خالد ن."),
            ago(21 * 60),
            listOf(Reason.ACCOUNT),
            listOf(Evidence(say("The passkey is on my old phone. How do I get back in?", "مفتاح المرور على هاتفي القديم. كيف أعود؟")))
        ),
        AdminDecision(
            "d-category-1",
            Kind.CATEGORIES,
            bread,
            kitchen,
            ago(40 * 60),
            score = 0.64,
            proposal = say("Food", "الطعام")
        )
    )

    private val causes = listOf(
        AdminCause(
            "c-1",
            say("Videos cannot be prepared for playing", "تعذّر تجهيز مرئيات للتشغيل"),
            say("The file ends early: the upload stopped before it was complete.", "الملف ناقص: توقّف الرفع قبل أن يكتمل."),
            listOf(fez, bread, well),
            count = 5,
            retryable = 3,
            lastSeen = ago(12),
            part = say("Transcoding", "ترميز المرئيات"),
            times = 14,
            firstSeen = ago(30 * 60)
        ),
        AdminCause(
            "c-2",
            say("Captions are not translated", "لا تُترجم الترجمات"),
            say("The translation service answered too slowly.", "تأخرت خدمة الترجمة في الرد."),
            listOf(rahman, fajr),
            count = 2,
            retryable = 2,
            lastSeen = ago(44),
            part = say("Captions", "التفريغ والترجمة"),
            times = 6,
            firstSeen = ago(300)
        ),
        AdminCause(
            "c-3",
            say("An email was not sent", "لم تُرسل رسالة بريد"),
            say("The address does not exist.", "العنوان غير موجود."),
            listOf(say("Welcome email", "رسالة الترحيب")),
            count = 1,
            retryable = 0,
            lastSeen = ago(70),
            part = say("Email", "البريد الإلكتروني"),
            times = 1,
            firstSeen = ago(70)
        )
    )

    private val jobs = listOf(
        AdminJob(
            "j-1",
            fez,
            AdminJob.State.FAILED,
            ago(12),
            "media",
            oldCity,
            say("The file ends early.", "الملف ناقص."),
            attempt = 3,
            lines = listOf(
                AdminJob.Line(ago(21), say("Started, third try", "بدأت، المحاولة الثالثة")),
                AdminJob.Line(ago(20), say("File read from storage", "قُرئ الملف من التخزين")),
                AdminJob.Line(ago(14), say("Making the small sizes, 38%", "تجهيز الأحجام الصغيرة، ٣٨٪")),
                AdminJob.Line(ago(12), say("Stopped: the file ends early", "توقفت: الملف ناقص"))
            )
        ),
        AdminJob(
            "j-2",
            bread,
            AdminJob.State.FAILED,
            ago(270),
            "imports",
            kitchen,
            say("The source page no longer has the video.", "لم يعد المرئي في صفحة المصدر."),
            attempt = 3
        ),
        AdminJob("j-3", friday, AdminJob.State.RUNNING, ago(1), "media", progress = 0.72),
        AdminJob("j-4", rahman, AdminJob.State.RUNNING, ago(2), "captions", garden, progress = 0.41),
        AdminJob("j-6", well, AdminJob.State.QUEUED, ago(11), "media")
    )

    private val people = listOf(
        AdminPerson(
            "p-1",
            say("Mariam Siddiq", "مريم صدّيق"),
            "mariam",
            "mariam@example.org",
            ago(DAY_MINUTES * 212),
            say("Viewer", "مشاهد"),
            comments = 38
        ),
        AdminPerson(
            "p-2", say("Yusuf Haddad", "يوسف حداد"), "yusuf.h", "yusuf@example.org", ago(DAY_MINUTES * 540),
            say("Creator", "صانع محتوى"), warnings = 1, videos = 124, comments = 310, channels = listOf("ch-1", "ch-2")
        ),
        AdminPerson(
            "p-3", say("Quick Prizes", "جوائز سريعة"), "prizes4u", "prizes@example.org", ago(DAY_MINUTES * 3),
            say("Viewer", "مشاهد"), banned = true, warnings = 2, comments = 57
        ),
        AdminPerson(
            "p-4", say("Bilal Osman", "بلال عثمان"), "bilal", "bilal@example.org", ago(DAY_MINUTES * 88),
            say("Creator", "صانع محتوى"), videos = 31, comments = 12, channels = listOf("ch-3")
        )
    )

    private val channels = listOf(
        AdminChannel(
            "ch-1", oldCity, "oldcity", 48_210, 96, "p-2", 2_940_300, ago(DAY_MINUTES * 500), verified = true, openReports = 1
        ),
        AdminChannel("ch-2", kitchen, "familykitchen", 12_840, 28, "p-2", 611_700, ago(DAY_MINUTES * 260)),
        AdminChannel("ch-3", garden, "morninggarden", 3120, 31, "p-4", 88_400, ago(DAY_MINUTES * 80)),
        AdminChannel(
            "ch-4", say("Cooking for beginners", "الطبخ للمبتدئين"), "cook.now", 41, 5, "p-1", 1260, ago(DAY_MINUTES * 9),
            suspended = true, openReports = 2
        )
    )

    private companion object {
        const val DAY = 24
        const val DAY_MINUTES = 60L * 24
    }
}
