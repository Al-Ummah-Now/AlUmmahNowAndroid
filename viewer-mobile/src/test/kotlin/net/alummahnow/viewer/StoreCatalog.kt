package net.alummahnow.viewer

import java.time.Instant
import java.time.temporal.ChronoUnit
import net.alummahnow.core.bridge.live.LiveChatMessage
import net.alummahnow.core.bridge.live.LiveEventType
import net.alummahnow.core.bridge.live.LiveKind
import net.alummahnow.core.bridge.live.LiveState
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.Chapter
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.feature.home.HomeUiState
import net.alummahnow.feature.live.LiveListContent
import net.alummahnow.feature.live.LiveMode
import net.alummahnow.feature.live.LiveWatchContent
import net.alummahnow.feature.watch.WatchUiState

/**
 * What the viewer's store screenshots show: a few creator channels and their videos, live streams and chat, written in
 * both languages so an Arabic frame is Arabic throughout. Titles follow the copy tone guide (neutral, no lessons or
 * lectures). Each video's thumbnail is an original title card (scripts/title-cards.py STORE, same titles).
 */
internal object StoreCatalog {
    private class Channel(val id: String, val en: String, val ar: String) {
        fun name(arabic: Boolean) = if (arabic) ar else en
    }

    private val noor = Channel("c-noor", "Noor Recitations", "نور للتلاوات")
    private val huda = Channel("c-huda", "Masjid Al-Huda", "مسجد الهدى")
    private val rihla = Channel("c-rihla", "Rihla Travels", "رحلات")
    private val bayan = Channel("c-bayan", "Bayan", "بيان")
    private val sabeel = Channel("c-sabeel", "Sabeel", "سبيل")

    private class Video(
        val thumb: String,
        val en: String,
        val ar: String,
        val channel: Channel,
        val views: Long,
        val seconds: Long,
        val category: String
    ) {
        fun summary(arabic: Boolean) = VideoSummary(
            id = thumb,
            title = LocalizedText(en, mapOf("ar" to ar)),
            thumbnailUrl = "${FIXTURE_THUMBS}$thumb.jpg",
            durationSeconds = seconds,
            views = views,
            channelId = channel.id,
            channelName = channel.name(arabic),
            publishedAt = FIXTURE_NOW.minus(seconds % 40 + 1, ChronoUnit.DAYS).toString(),
            category = category
        )
    }

    private val kahf = Video("kahf", "Surat Al-Kahf, full recitation", "سورة الكهف كاملة", noor, 48_200, 2_710, "quran_recitation")
    private val kinship =
        Video("kinship", "Friday khutbah: ties of kinship", "خطبة الجمعة: صلة الرحم", huda, 12_400, 1_560, "khutbah")
    private val lanterns =
        Video("lanterns", "Old Cairo's lantern market", "سوق الفوانيس في القاهرة القديمة", rihla, 96_300, 1_140, "islamic_lifestyle")
    private val ramadan = Video("ramadan", "Getting ready for Ramadan", "الاستعداد لرمضان", bayan, 23_700, 840, "ramadan")
    private val hijrah = Video("hijrah", "The story of the Hijrah", "قصة الهجرة", sabeel, 31_500, 2_220, "islamic_history")
    private val asr = Video("asr", "Reflections on Surat Al-Asr", "تأملات في سورة العصر", bayan, 7_830, 960, "quran_tafsir")
    private val juzAmma = Video("juzamma", "Juz Amma, calm recitation", "جزء عمّ بتلاوة هادئة", noor, 154_000, 3_420, "quran_recitation")
    private val townMasjid =
        Video("townmasjid", "Building a masjid in a small town", "بناء مسجد في بلدة صغيرة", rihla, 18_900, 1_320, "islamic_lifestyle")

    private fun text(arabic: Boolean, en: String, ar: String) = if (arabic) ar else en

    fun home(arabic: Boolean) = HomeUiState.Content(
        listOf(
            Rail(RailKind.TRENDING, listOf(lanterns, kahf, hijrah, kinship, juzAmma, ramadan).map { it.summary(arabic) }),
            Rail(RailKind.RECENT, listOf(townMasjid, asr, ramadan, kinship, kahf, lanterns).map { it.summary(arabic) })
        )
    )

    /** Surat Al-Kahf with its chapters; up next, more from the community. */
    fun watchKahf(arabic: Boolean) = WatchUiState.Content(
        detail(
            kahf,
            arabic,
            text(
                arabic,
                "The whole of Surat Al-Kahf in one sitting, recited for Friday. Chapters mark each story.",
                "سورة الكهف كاملة في جلسة واحدة، تلاوة ليوم الجمعة. الفصول تحدد كل قصة."
            ),
            likes = 3_120,
            chapters = listOf(
                Triple(0.0, "Opening verses", "الآيات الأولى"),
                Triple(214.0, "The people of the cave", "أصحاب الكهف"),
                Triple(905.0, "The owner of the two gardens", "صاحب الجنتين"),
                Triple(1_512.0, "Musa and Al-Khidr", "موسى والخضر"),
                Triple(2_160.0, "Dhul-Qarnayn", "ذو القرنين")
            )
        ),
        listOf(juzAmma, asr, kinship, hijrah).map { it.summary(arabic) }
    )

    /** A travel video with its chapters, for the light frames. */
    fun watchLanterns(arabic: Boolean) = WatchUiState.Content(
        detail(
            lanterns,
            arabic,
            text(
                arabic,
                "An evening in the old city's lantern market: the workshops, the glass and the lights before Ramadan.",
                "مساء في سوق الفوانيس بالمدينة القديمة: الورش والزجاج والأضواء قبل رمضان."
            ),
            likes = 5_870,
            chapters = listOf(
                Triple(0.0, "The market at dusk", "السوق عند الغروب"),
                Triple(186.0, "How a lantern is made", "كيف يُصنع الفانوس"),
                Triple(512.0, "Coloured glass", "الزجاج الملوّن"),
                Triple(820.0, "The first night of Ramadan", "أول ليلة في رمضان")
            )
        ),
        listOf(townMasjid, ramadan, hijrah, kahf).map { it.summary(arabic) }
    )

    /** Where the paused player sits in each watch frame (ms): partway in, so the seek bar shows progress. */
    const val KAHF_POSITION_MS = 412_000L
    const val LANTERNS_POSITION_MS = 236_000L

    private fun detail(video: Video, arabic: Boolean, description: String, likes: Long, chapters: List<Triple<Double, String, String>>) =
        VideoDetail(
            // The player's poster is a frame of the video (its artwork without the title card), not the thumbnail.
            summary = video.summary(arabic).copy(thumbnailUrl = "${FIXTURE_THUMBS}${video.thumb}-frame.jpg"),
            description = LocalizedText(description),
            playUrl = null,
            availableResolutions = listOf("360p", "720p", "1080p"),
            chapters = chapters.mapIndexed { i, (start, en, ar) ->
                Chapter("ch$i", start, chapters.getOrNull(i + 1)?.first ?: video.seconds.toDouble(), LocalizedText(en, mapOf("ar" to ar)))
            },
            subtitles = emptyList(),
            likes = likes,
            tags = emptyList(),
            isLive = false,
            isReady = true
        )

    private fun maghrib(arabic: Boolean) = LiveStream(
        "maghrib",
        text(arabic, "Questions after Maghrib", "أسئلة بعد المغرب"),
        LiveStatus.LIVE,
        description = text(arabic, "Every week. Send your questions in the chat.", "كل أسبوع. أرسلوا أسئلتكم في المحادثة."),
        eventType = LiveEventType.HALQA,
        channelId = bayan.id,
        channelName = bayan.name(arabic),
        thumbnailUrl = "${FIXTURE_THUMBS}maghrib.jpg",
        viewers = 1_240
    )

    private fun jumuah(arabic: Boolean) = LiveStream(
        "jumuah",
        text(arabic, "Jumu'ah from Masjid Al-Huda", "الجمعة من مسجد الهدى"),
        LiveStatus.LIVE,
        eventType = LiveEventType.JUMUAH,
        channelId = huda.id,
        channelName = huda.name(arabic),
        thumbnailUrl = "${FIXTURE_THUMBS}jumuah.jpg",
        viewers = 3_480
    )

    private fun premiere(arabic: Boolean) = LiveStream(
        "hijrah2",
        text(arabic, "The story of the Hijrah, part 2", "قصة الهجرة، الجزء الثاني"),
        LiveStatus.SCHEDULED,
        kind = LiveKind.PREMIERE,
        channelId = sabeel.id,
        channelName = sabeel.name(arabic),
        thumbnailUrl = "${FIXTURE_THUMBS}hijrah2.jpg",
        scheduledStart = Instant.parse("2026-12-18T18:00:00Z")
    )

    fun liveStreams(arabic: Boolean) = listOf(jumuah(arabic), maghrib(arabic), premiere(arabic))

    fun liveList(arabic: Boolean) = LiveListContent(listOf(jumuah(arabic), maghrib(arabic)), listOf(premiere(arabic)), hasEvents = true)

    fun liveWithChat(arabic: Boolean): LiveWatchContent {
        fun message(id: String, author: Pair<String, String>, body: Pair<String, String>, at: Long, role: LiveChatMessage.Role? = null) =
            LiveChatMessage(id, text(arabic, author.first, author.second), text(arabic, body.first, body.second), at, role)
        return LiveWatchContent(
            maghrib(arabic).copy(thumbnailUrl = "${FIXTURE_THUMBS}maghrib-frame.jpg"),
            LiveState(LiveStatus.LIVE, eventType = LiveEventType.HALQA, chatEnabled = true),
            LiveMode.LIVE,
            viewers = 1_240,
            messages = listOf(
                message("1", "Yusuf" to "يوسف", "Assalamu alaikum from Toronto." to "السلام عليكم من تورنتو.", 4_000),
                message(
                    "2",
                    "Bayan" to "بيان",
                    "Wa alaikum assalam. Welcome, everyone." to "وعليكم السلام ورحمة الله. أهلًا بكم جميعًا.",
                    9_000,
                    LiveChatMessage.Role.OWNER
                ),
                message("3", "Maryam" to "مريم", "Watching with my family from Amman." to "نتابع مع العائلة من عمّان.", 12_000),
                message(
                    "4",
                    "Omar" to "عمر",
                    "Questions are answered at the end, in order." to "تُجاب الأسئلة في آخر البث بالترتيب.",
                    15_000,
                    LiveChatMessage.Role.MODERATOR
                ),
                message("5", "Aisha" to "عائشة", "JazakAllahu khairan for the reminder." to "جزاكم الله خيرًا على التذكير.", 21_000)
            ),
            pinned = LiveChatMessage(
                "0",
                bayan.name(arabic),
                text(arabic, "Please keep to today's subject.", "نرجو الالتزام بموضوع اليوم."),
                0
            )
        )
    }
}
