package net.alummahnow.admin

import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminCause
import net.alummahnow.core.bridge.admin.AdminChannel
import net.alummahnow.core.bridge.admin.AdminChoice
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminDecision.Change
import net.alummahnow.core.bridge.admin.AdminDecision.Evidence
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminDecision.Value
import net.alummahnow.core.bridge.admin.AdminJob
import net.alummahnow.core.bridge.admin.AdminPerson

// What waits, failed and runs on the made-up site, and who is on it.

private const val HOUR = 60L
private const val DAY = 24 * HOUR
private val TAKE_DOWN = listOf(AdminAnswer.TAKE_DOWN, AdminAnswer.LEAVE_UP)
private val SUITABLE = listOf(AdminAnswer.SUITABLE, AdminAnswer.NOT_SUITABLE)
private val APPROVE = listOf(AdminAnswer.APPROVE, AdminAnswer.DECLINE)
private val REPLY = listOf(AdminAnswer.REPLY, AdminAnswer.CLOSE)
private val HARDER = listOf(AdminAnswer.WARN, AdminAnswer.BAN, AdminAnswer.DELETE)

internal fun SampleBoard.categories() = listOf(
    AdminChoice("quran", say("Quran", "القرآن الكريم")),
    AdminChoice("food", say("Food", "الطعام")),
    AdminChoice("family", say("Family", "الأسرة")),
    AdminChoice("charity", say("Charity", "العمل الخيري")),
    AdminChoice("travel", say("Travel", "السفر"))
)

internal fun SampleBoard.decisions(): List<AdminDecision> = reports() + texts() + kids() + requests() + messages() + moves()

private fun SampleBoard.reports(): List<AdminDecision> {
    val viewer = say("A viewer", "أحد المشاهدين")
    return listOf(
        AdminDecision(
            Kind.REPORTS, "comment-1", say("Send me your card number to join", "أرسل رقم بطاقتك لتنضم"), "comment",
            say("Quick Prizes", "جوائز سريعة"), say("Debate night", "ليلة مناظرة"), listOf("reports.spam", "reports.other"),
            listOf(
                Evidence(say("This account asks everybody for money.", "هذا الحساب يطلب المال من الجميع."), viewer),
                Evidence(say("Same message on five videos.", "الرسالة نفسها على خمسة مرئيات."), viewer)
            ),
            since = ago(53 * HOUR), due = ago(5 * HOUR), reports = 5, score = 0.93, answers = TAKE_DOWN,
            moreAnswers = listOf(AdminAnswer.BAN, AdminAnswer.DELETE), sitePath = "video/demo-1"
        ),
        AdminDecision(
            Kind.REPORTS, "video-2", say("Street food at night", "طعام الشارع ليلًا"), "video", say("Nour Haddad", "نور حداد"),
            oldCity, listOf("reports.copyright"),
            listOf(Evidence(say("The music from minute two is ours.", "الموسيقى من الدقيقة الثانية لنا."), viewer)),
            since = ago(16 * HOUR), reports = 1, answers = TAKE_DOWN, moreAnswers = HARDER, sitePath = "video/demo-2"
        ),
        AdminDecision(
            Kind.REPORTS, "channel-3", say("Cooking for beginners", "الطبخ للمبتدئين"), "channel", say("Samir A.", "سمير أ."),
            reasons = listOf("reports.misinformation"),
            evidence = listOf(
                Evidence(
                    say("It uses the name and picture of our channel.", "تستخدم اسم قناتنا وصورتها."),
                    say("A channel owner", "صاحب قناة")
                )
            ),
            since = ago(6 * HOUR), reports = 2, answers = TAKE_DOWN, moreAnswers = HARDER, sitePath = "channels/demo-3"
        )
    )
}

private fun SampleBoard.texts(): List<AdminDecision> {
    val debate = say("Debate night", "ليلة مناظرة")
    val omar = say("Omar Fathi", "عمر فتحي")
    val said = say("You never listen, do you?", "أنت لا تسمع أحدًا، أليس كذلك؟")
    val joke = say("It was a joke between friends, and he laughed about it below.", "كانت مزحة بين أصدقاء، وقد ضحك منها في الرد التالي.")
    return listOf(
        AdminDecision(
            Kind.APPEALS, "1", said, "video_comment", omar, debate, listOf("text.harassment"),
            listOf(Evidence(joke, omar), Evidence(said)), since = ago(95), score = 0.55,
            answers = listOf(AdminAnswer.PUT_BACK, AdminAnswer.KEEP_HIDDEN), sitePath = "video/demo-4"
        ),
        AdminDecision(
            Kind.TEXT, "1", say("People like you should not speak here", "أمثالك لا يحق لهم الكلام هنا"), "video_comment",
            say("Visitor 48", "زائر ٤٨"), debate, listOf("text.harassment"),
            listOf(
                Evidence(
                    say("People like you should not speak here.", "أمثالك لا يحق لهم الكلام هنا."),
                    quote = say("People like you", "أمثالك"),
                    said = "It shuts a person out of the talk because of who they are."
                )
            ),
            since = ago(9 * HOUR), score = 0.81, answers = listOf(AdminAnswer.HIDE, AdminAnswer.LEAVE_UP), sitePath = "video/demo-4"
        ),
        AdminDecision(
            Kind.TEXT, "2", say("Donate to this account now", "تبرّع لهذا الحساب الآن"), "live_chat",
            say("Fast Giving", "عطاء سريع"), friday, listOf("text.charity_scam"),
            listOf(
                Evidence(
                    say("Donate to this account now, it closes tonight.", "تبرّع لهذا الحساب الآن، يُغلق الليلة."),
                    quote = say("this account now", "لهذا الحساب الآن"),
                    said = "It asks for money to an unknown account in a hurry."
                )
            ),
            since = ago(50), score = 0.88, answers = listOf(AdminAnswer.KEEP_HIDDEN, AdminAnswer.PUT_BACK), seen = "hidden",
            sitePath = "live/demo-5"
        )
    )
}

/** A video for the kids' section that went to child safety; no list has it, so that the usual numbers stay as they are. */
internal fun SampleBoard.held() = AdminDecision(
    Kind.KIDS, "held", say("A walk by the river", "نزهة عند النهر"), "video", garden, reasons = listOf("kids.unsure"),
    evidence = listOf(Evidence("", seconds = 18, reason = "kids.unsure")), since = ago(3 * HOUR), answers = SUITABLE,
    moreAnswers = listOf(AdminAnswer.CHECK_AGAIN, AdminAnswer.CHOOSE_OTHER), choices = categories(), seen = "1", isHeld = true
)

/** The first message once it was answered and the email with the reply failed. */
internal fun SampleBoard.unsent(): AdminDecision {
    val message = decisions().first { it.id == "messages-1" }
    val reply = say("Choose “Use another way” and sign in by email.", "اختر «طريقة أخرى» وسجّل الدخول بالبريد الإلكتروني.")
    return message.copy(
        evidence = message.evidence + Evidence(reply),
        answers = listOf(AdminAnswer.CLOSE),
        moreAnswers = emptyList(),
        isUnsent = true,
        unsent = listOf(AdminDecision.Unsent(AdminDecision.Unsent.Email.REPLY, "n-1"))
    )
}

private fun SampleBoard.kids(): List<AdminDecision> {
    val more = listOf(AdminAnswer.CHECK_AGAIN, AdminAnswer.CHOOSE_OTHER)
    return listOf(
        AdminDecision(
            Kind.KIDS, "1", say("Paper boats and rivers", "قوارب من ورق وأنهار"), "video", garden,
            reasons = listOf("kids.violence", "kids.unsure"),
            evidence = listOf(
                Evidence(say("The river took the little boat away forever.", "أخذ النهر القارب الصغير إلى الأبد."), seconds = 74),
                Evidence("", seconds = 131, reason = "kids.violence")
            ),
            since = ago(20 * HOUR), answers = SUITABLE, moreAnswers = more, choices = categories(), seen = "1",
            picture = "https://pictures.example/1", sitePath = "video/demo-6", videoId = "demo-6"
        ),
        AdminDecision(
            Kind.KIDS, "2", say("Counting with dates", "نعدّ بالتمر"), "video", kitchen, reasons = listOf("kids.advertising"),
            evidence = listOf(Evidence(say("Ask your parents to buy this box.", "اطلب من والديك شراء هذه العلبة."), seconds = 201)),
            since = ago(5 * HOUR), answers = SUITABLE, moreAnswers = more, choices = categories(), seen = "1",
            picture = "https://pictures.example/2", sitePath = "video/demo-7", videoId = "demo-7"
        )
    )
}

private fun SampleBoard.requests(): List<AdminDecision> {
    val creator = say("Creator", "صانع محتوى")
    val film = say(
        "I film our village cooperative: bread, olives and the school garden. Two videos a month.",
        "أصوّر تعاونية قريتنا: الخبز والزيتون وحديقة المدرسة. مرئيّان كل شهر."
    )
    return listOf(
        AdminDecision(
            Kind.ACCESS, "1", say("Mariam Siddiq", "مريم صدّيق"), by = "@mariam.films", place = say("Viewer", "مشاهد"),
            evidence = listOf(Evidence(film)), since = ago(90 * HOUR), proposal = creator, answers = APPROVE
        ),
        AdminDecision(
            Kind.ACCESS, "2", say("Bilal Osman", "بلال عثمان"), by = "@bilal.osman", place = creator,
            evidence = listOf(Evidence(say("Our mosque records every Friday talk.", "يسجّل مسجدنا كل خطبة جمعة."))),
            since = ago(31 * HOUR), proposal = say("Institution", "مؤسسة"), answers = APPROVE
        ),
        AdminDecision(
            Kind.APPROVALS, "1", say("Move a channel to another owner", "نقل قناة إلى مالك آخر"), by = say("Huda Karim", "هدى كريم"),
            evidence = listOf(Evidence(say("The owner confirmed it by email on Tuesday.", "أكّد المالك ذلك بالبريد يوم الثلاثاء."))),
            changes = listOf(
                Change(say("Channel", "القناة"), Value.Text(relief), Value.Text(relief)),
                Change(
                    say("Owner", "المالك"),
                    Value.Text(say("Idris Bello", "إدريس بيلو")),
                    Value.Text(say("Salma Noor", "سلمى نور"))
                )
            ),
            since = ago(120), due = ago(-46 * HOUR), answers = APPROVE, seen = "1"
        )
    )
}

private fun SampleBoard.messages(): List<AdminDecision> {
    val khalid = say("Khalid N.", "خالد ن.")
    val sana = say("Sana R.", "سناء ر.")
    val phone = say(
        "I changed my phone and the passkey is on the old one. How do I get back in?",
        "غيّرت هاتفي ومفتاح المرور على القديم. كيف أعود إلى حسابي؟"
    )
    return listOf(
        AdminDecision(
            Kind.MESSAGES, "1", say("I cannot sign in on my new phone", "لا أستطيع الدخول من هاتفي الجديد"), by = khalid,
            reasons = listOf("messages.account"), evidence = listOf(Evidence(phone, khalid)), since = ago(21 * HOUR),
            answers = REPLY, moreAnswers = listOf(AdminAnswer.SPAM)
        ),
        AdminDecision(
            Kind.MESSAGES, "2", say("Subtitles in Urdu", "ترجمة بالأردية"), by = sana, reasons = listOf("messages.general"),
            evidence = listOf(Evidence(say("Will there be Urdu subtitles?", "هل ستتوفر ترجمة بالأردية؟"), sana)), since = ago(8 * HOUR),
            answers = REPLY, moreAnswers = listOf(AdminAnswer.SPAM)
        )
    )
}

private fun SampleBoard.moves(): List<AdminDecision> {
    val answers = listOf(AdminAnswer.ACCEPT, AdminAnswer.CHOOSE_OTHER)
    return listOf(
        AdminDecision(
            Kind.CATEGORIES, "1", bread, "video", kitchen, since = ago(40 * HOUR), score = 0.64, proposal = say("Food", "الطعام"),
            answers = answers, choices = categories(), sitePath = "video/demo-4"
        ),
        AdminDecision(
            Kind.CATEGORIES, "2", well, "video", relief, since = ago(12 * HOUR), score = 0.58,
            proposal = say("Charity", "العمل الخيري"), answers = answers, choices = categories(), sitePath = "video/demo-6"
        )
    )
}

internal fun SampleBoard.causes(): List<AdminCause> {
    fun stopped(vararg names: String) = names.map { AdminCause.Item(it) }
    return listOf(
        AdminCause(
            "c", "1", say("Videos cannot be prepared for playing", "تعذّر تجهيز مرئيات للتشغيل"),
            say("The file ends early: the upload stopped before it was complete.", "الملف ناقص: توقّف الرفع قبل أن يكتمل."),
            "processor", "processing", stopped(fez, bread, well), count = 5, retryable = 3, times = 14,
            firstSeen = ago(30 * HOUR), lastSeen = ago(12)
        ),
        AdminCause(
            "c", "2", "Caption translation failed", "The request timed out", "api-videos", "ai", stopped(rahman, fajr),
            count = 2, retryable = 2, times = 6, firstSeen = ago(300), lastSeen = ago(44)
        ),
        AdminCause(
            "c", "3", "Contact email not sent", null, "admin-api", "email", stopped(say("A reply to a message", "رد على رسالة")),
            count = 1, retryable = 0, times = 1, firstSeen = ago(70), lastSeen = ago(70)
        )
    )
}

internal fun SampleBoard.jobs(): List<AdminJob> {
    val stop = setOf(AdminJob.Action.CANCEL)
    return listOf(
        AdminJob(
            "transcode:1", "media", "transcode", fez, oldCity, AdminJob.State.FAILED, ago(12), reason = "invalid_input", attempt = 3,
            lines = listOf(
                AdminJob.Line(ago(21), "queued"),
                AdminJob.Line(ago(20), "started"),
                AdminJob.Line(ago(18), "phase", phase = "processing"),
                AdminJob.Line(ago(14), "progress", progress = 0.38),
                AdminJob.Line(ago(12), "failed", reason = "invalid_input")
            ),
            actions = setOf(AdminJob.Action.RETRY)
        ),
        AdminJob(
            "import:2", "imports", "import-file", bread, kitchen, AdminJob.State.FAILED, ago(270), reason = "not_found", attempt = 3,
            blocked = "pipeline_off"
        ),
        AdminJob(
            "transcode:3", "media", "transcode", friday, say("City Mosques", "مساجد المدن"), AdminJob.State.RUNNING, ago(1),
            progress = 0.72, actions = stop
        ),
        AdminJob(
            "caption:4", "captions", "transcribe", rahman, garden, AdminJob.State.RUNNING, ago(2), phase = "transcribing",
            progress = 0.41, actions = stop
        ),
        AdminJob(
            "caption:5", "captions", "translate", fajr, garden, AdminJob.State.RETRYING, ago(6), reason = "rate_limited", attempt = 2,
            nextTry = ago(-8), actions = stop
        ),
        AdminJob("transcode:6", "media", "transcode", well, relief, AdminJob.State.QUEUED, ago(11), attempt = 0, actions = stop)
    )
}

internal fun SampleBoard.tiers() = listOf(
    AdminChoice("member", say("Viewer", "مشاهد")),
    AdminChoice("creator", say("Creator", "صانع محتوى")),
    AdminChoice("unlimited", say("Unlimited", "بلا حدود"))
)

internal fun SampleBoard.people(): List<AdminPerson> {
    val channels = channels()
    fun person(id: String, name: String, handle: String, days: Long, tier: String, whole: AdminPerson.Whole) = AdminPerson(
        id,
        name,
        handle,
        "$handle@example.org",
        ago(days * DAY),
        tiers().first { it.id == tier }.name,
        tier,
        whole = whole.copy(channels = channels.filter { it.owner?.id == id })
    )
    val scam = say("Prize scams in comments", "احتيال بالجوائز في التعليقات")
    return listOf(
        person("p-1", say("Mariam Siddiq", "مريم صدّيق"), "mariam", 212, "member", AdminPerson.Whole(comments = 38)),
        person("p-2", say("Yusuf Haddad", "يوسف حداد"), "yusuf.h", 540, "creator", AdminPerson.Whole(124, 310)).copy(warnings = 1),
        person("p-3", say("Quick Prizes", "جوائز سريعة"), "prizes4u", 3, "member", AdminPerson.Whole(comments = 57, banReason = scam))
            .copy(isBanned = true, warnings = 2),
        person("p-4", say("Bilal Osman", "بلال عثمان"), "bilal", 88, "creator", AdminPerson.Whole(31, 12)),
        person("p-5", say("Sana Rahman", "سناء رحمن"), "sana", 19, "member", AdminPerson.Whole(comments = 4))
    )
}

internal fun SampleBoard.channels(): List<AdminChannel> {
    val yusuf = AdminChannel.Owner("p-2", say("Yusuf Haddad", "يوسف حداد"))
    val bilal = AdminChannel.Owner("p-4", say("Bilal Osman", "بلال عثمان"))
    val sana = AdminChannel.Owner("p-5", say("Sana Rahman", "سناء رحمن"))
    return listOf(
        AdminChannel(
            "ch-1", oldCity, "oldcity", 48_210, 2_940_300, isVerified = true, openReports = 1, created = ago(500 * DAY), videos = 96,
            owner = yusuf
        ),
        AdminChannel("ch-2", kitchen, "familykitchen", 12_840, 611_700, created = ago(260 * DAY), videos = 28, owner = yusuf),
        AdminChannel("ch-3", garden, "morninggarden", 3120, 88_400, created = ago(80 * DAY), videos = 31, owner = bilal),
        AdminChannel(
            "ch-4", say("Cooking for beginners", "الطبخ للمبتدئين"), "cook.now", 41, 1260, isSuspended = true, openReports = 2,
            created = ago(9 * DAY), videos = 5, owner = sana, suspensionReason = say("Copies of other channels", "نسخ من قنوات أخرى")
        )
    )
}
