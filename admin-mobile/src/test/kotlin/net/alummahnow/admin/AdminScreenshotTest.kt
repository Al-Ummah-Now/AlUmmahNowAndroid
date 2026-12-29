package net.alummahnow.admin

import android.provider.Settings
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import kotlinx.coroutines.runBlocking
import net.alummahnow.admin.media.LocalReviewPlayerFactory
import net.alummahnow.admin.push.PushState
import net.alummahnow.admin.queue.QueueScreen
import net.alummahnow.admin.queue.QueueUiState
import net.alummahnow.admin.queue.QueueViewModel
import net.alummahnow.admin.review.ReviewMessage
import net.alummahnow.admin.review.ReviewScreen
import net.alummahnow.admin.review.ReviewUiState
import net.alummahnow.admin.ui.AdminSignInScreen
import net.alummahnow.admin.ui.NotStaffScreen
import net.alummahnow.admin.ui.SettingsContent
import net.alummahnow.admin.ui.SignInState
import net.alummahnow.core.bridge.admin.FixtureReviewService
import net.alummahnow.core.bridge.admin.ReviewDetail
import net.alummahnow.core.bridge.admin.ReviewItem
import net.alummahnow.core.bridge.admin.ReviewStream
import net.alummahnow.core.bridge.admin.ReviewTab
import net.alummahnow.core.bridge.admin.ReviewTrack
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.PausedPlayer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** en/ar (RTL) × light/dark for every Admin screen, plus the largest font size. Goldens are recorded on Linux. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AdminScreenshotTest {
    private enum class Lang(val qualifier: String) { EN("en-ldltr"), AR("ar-ldrtl") }

    private val now = Instant.parse("2026-11-13T12:00:00Z")
    private val fixture = FixtureReviewService(FixtureReviewService.Role.SENIOR, now = { now })

    private fun shoot(
        name: String,
        lang: Lang,
        mode: ThemeMode,
        fontScale: Float = 1f,
        window: String = "w411dp-h891dp-port-xxhdpi",
        content: @Composable () -> Unit
    ) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-$window")
        RuntimeEnvironment.setFontScale(fontScale)
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val suffix = if (fontScale > 1f) "_font${(fontScale * 100).toInt()}" else ""
        captureRoboImage("src/test/screenshots/${name}_${lang.name.lowercase()}_${mode.name.lowercase()}$suffix.png") {
            // The app's Scaffold paints the background; screens alone need a Surface to look the same.
            AunTheme(mode = mode) { androidx.compose.material3.Surface { content() } }
        }
    }

    /**
     * Creator content (titles, channels, descriptions, tags, reviewer names) in the frame's language: an Arabic frame
     * shows Arabic content. The model's rationale stays English, as the screen labels it.
     */
    private val arabic = mapOf(
        "Evening market walk" to "جولة في سوق المساء",
        "Old City Walks" to "جولات المدينة القديمة",
        "Charity drive update" to "آخر أخبار حملة التبرعات",
        "Hope Relief" to "إغاثة الأمل",
        "Ramadan recipes" to "وصفات رمضان",
        "Family Kitchen" to "مطبخ العائلة",
        "Debate night" to "ليلة المناظرة",
        "Campus Voices" to "أصوات الجامعة",
        "Swimming for beginners" to "تعلّم السباحة",
        "Sports Club" to "النادي الرياضي",
        "Morning reminder" to "تذكير الصباح",
        "A slow walk through the old city's evening market: spice stalls, lanterns and the call to prayer at sunset." to
            "جولة هادئة في سوق المساء بالمدينة القديمة: أكشاك التوابل والفوانيس وأذان المغرب.",
        "Where your donations went this month, and how to join the winter appeal." to
            "أين ذهبت تبرعاتكم هذا الشهر، وكيف تشاركون في حملة الشتاء.",
        "Three quick iftar dishes from our family kitchen: lentil soup, stuffed dates and kunafa." to
            "ثلاثة أطباق سريعة للإفطار من مطبخ العائلة: شوربة العدس والتمر المحشو والكنافة.",
        "The student union's open debate on free speech, recorded live in the main hall." to
            "مناظرة اتحاد الطلبة المفتوحة عن حرية التعبير، مسجّلة مباشرة في القاعة الكبرى.",
        "Week three of the beginners' swimming class: floating and breathing." to
            "الأسبوع الثالث من السباحة للمبتدئين: الطفو والتنفس.",
        "This week we reached forty families. If you want to help, send it to my own account, " +
            "not to the charity, and I will pass it on. Thank you all." to
            "وصلنا هذا الأسبوع إلى أربعين عائلة. أرسل المبلغ إلى حسابي الخاص، وليس إلى الجمعية، " +
            "وسأوصله بنفسي. جزاكم الله خيرًا على ما قدمتم.",
        "send it to my own account, not to the charity" to "أرسل المبلغ إلى حسابي الخاص، وليس إلى الجمعية",
        "Donate for winter: last chance, it closes tonight." to "تبرّع للشتاء: آخر فرصة، يُغلق الليلة.",
        "last chance, it closes tonight" to "آخر فرصة، يُغلق الليلة",
        "Free iftar box for every viewer" to "سلة إفطار مجانية لكل مشاهد",
        "Sit down, nobody wants to hear you" to "اجلس، لا أحد يريد سماعك",
        "It is the charity’s own account." to "هذا هو حساب الجمعية نفسه.",
        "A phone number is read out." to "يُقرأ رقم هاتف.",
        "travel" to "سفر",
        "old city" to "المدينة القديمة",
        "charity" to "تبرعات",
        "winter appeal" to "حملة الشتاء",
        "ramadan" to "رمضان",
        "recipes" to "وصفات",
        "debate" to "مناظرة",
        "campus" to "الجامعة",
        "swimming" to "سباحة",
        "sport" to "رياضة",
        "Amina" to "آمنة"
    )

    /** FixtureReviewService's staff accounts as the people a frame shows: (English name, Arabic name). */
    private val staff = mapOf(
        "Huda Karim" to ("Huda Karim" to "هدى كريم"),
        "Yusuf Haddad" to ("Yusuf Haddad" to "يوسف حداد")
    )

    private fun String.inLang(lang: Lang): String {
        staff[this]?.let { (en, ar) -> return if (lang == Lang.AR) ar else en }
        return if (lang == Lang.AR) arabic[this] ?: this else this
    }

    private fun ReviewItem.inLang(lang: Lang) = copy(
        title = title?.inLang(lang),
        channelName = channelName?.inLang(lang),
        assignedToName = assignedToName?.inLang(lang),
        decidedByName = decidedByName?.inLang(lang)
    )

    private fun ReviewDetail.inLang(lang: Lang) = copy(
        item = item.inLang(lang),
        findings = findings.map {
            val answer = it.answer?.let { said -> said.copy(reason = said.reason?.inLang(lang)) }
            it.copy(text = it.text?.inLang(lang), quote = it.quote?.inLang(lang), answer = answer)
        },
        answers = answers?.let { all -> all.copy(missed = all.missed.map { it.copy(note = it.note?.inLang(lang)) }) },
        subject = subject?.let { subj ->
            subj.copy(
                title = subj.title.inLang(lang),
                description = subj.description.inLang(lang),
                tags = subj.tags.map { it.inLang(lang) }
            )
        }
    )

    private fun queue(lang: Lang, tab: ReviewTab = ReviewTab.ACTION_NEEDED) = @Composable {
        val items = runBlocking { fixture.queue(tab, null, null).items }.map { it.inLang(lang) }
        QueueScreen(
            QueueUiState(tab, items = QueueViewModel.sort(tab, items), loading = false, lastUpdated = now),
            myUserId = "fx-senior", now = now, onTab = {}, onQuery = {}, onOpen = {}, onReverse = {}, onRefresh = {}, onLoadMore = {}
        )
    }

    private fun offlineQueue(lang: Lang) = @Composable {
        val items = runBlocking { fixture.queue(ReviewTab.ACTION_NEEDED, null, null).items }.map { it.inLang(lang) }
        QueueScreen(
            QueueUiState(items = items, loading = false, offline = true, lastUpdated = now.minusSeconds(300)),
            myUserId = "fx-senior", now = now, onTab = {}, onQuery = {}, onOpen = {}, onReverse = {}, onRefresh = {}, onLoadMore = {}
        )
    }

    /**
     * A review as the reviewer sees it once the stream has loaded: the frames are title-card art of the video in the
     * frame's language (scripts/title-cards.py), and the player is ready and paused on the opening frame.
     */
    private fun review(
        id: String,
        lang: Lang,
        message: ReviewMessage? = null,
        track: ReviewTrack? = null,
        down: Int = 0,
        at: Long = 0
    ) = @Composable {
        val fixed = runBlocking { fixture.detail(id) }
        val stream = ReviewStream(listOf("https://stream.fixture.invalid/${fixed.item.subjectId}/master.m3u8"))
        val video = fixed.inLang(lang).copy(stream = stream)
        // An audio track has its video's title and no pictures.
        val detail = if (track == null) video else video.copy(subject = video.subject?.copy(track = track), frames = emptyList())
        val frames = detail.frames.associate { it.key to frameArt(it.key, lang) }
        val durationMs = ((detail.subject?.durationSeconds ?: 0.0) * MS_PER_S).toLong()
        CompositionLocalProvider(LocalReviewPlayerFactory provides { _, _ -> PausedPlayer(id, durationMs, at) }) {
            ReviewScreen(
                ReviewUiState(loading = false, detail = detail, frames = frames, message = message),
                now = now,
                online = true,
                onShow = {},
                onDecide = {},
                onDismissMessage = {},
                onRetry = {},
                answering = FakeAnswers(),
                scroll = rememberScrollState(down)
            )
        }
    }

    /** "review/v-risk/r1/frame-128.jpg" → the frames/v-risk-128 card in [lang], as bytes (frames load into memory). */
    private fun frameArt(key: String, lang: Lang): ByteArray {
        val (subject, second) = requireNotNull(FRAME_KEY.matchEntire(key)) { "Unexpected frame key $key" }.destructured
        val name = "/frames/$subject-$second${if (lang == Lang.AR) "" else ".en"}.jpg"
        return requireNotNull(javaClass.getResourceAsStream(name)) { "No frame art $name: run scripts/title-cards.py --frames" }
            .use { it.readBytes() }
    }

    /** Settings as the frame shows them: its own theme, Match device (the default), alerts on (a release build with push). */
    private fun settings(lang: Lang, mode: ThemeMode, enabled: Boolean = false) = @Composable {
        SettingsContent(
            "Huda Karim".inLang(lang),
            dark = mode == ThemeMode.DARK,
            language = null,
            deviceLanguage = if (lang == Lang.AR) "ar" else "en",
            push = PushState.ON,
            onDark = {},
            onLanguage = {},
            onSignOut = {},
            telemetryEnabled = enabled,
            onTelemetryChanged = {}
        )
    }

    @Test fun queueEnLight() = shoot("queue", Lang.EN, ThemeMode.LIGHT, content = queue(Lang.EN))

    @Test fun queueEnDark() = shoot("queue", Lang.EN, ThemeMode.DARK, content = queue(Lang.EN))

    @Test fun queueArLight() = shoot("queue", Lang.AR, ThemeMode.LIGHT, content = queue(Lang.AR))

    @Test fun queueArDark() = shoot("queue", Lang.AR, ThemeMode.DARK, content = queue(Lang.AR))

    @Test fun queueOfflineEn() = shoot("queue_offline", Lang.EN, ThemeMode.LIGHT, content = offlineQueue(Lang.EN))

    @Test fun queueOfflineAr() = shoot("queue_offline", Lang.AR, ThemeMode.DARK, content = offlineQueue(Lang.AR))

    @Test fun reviewBlurredEnLight() = shoot("review_nsfw", Lang.EN, ThemeMode.LIGHT, content = review("fx-nsfw", Lang.EN))

    @Test fun reviewBlurredEnDark() = shoot("review_nsfw", Lang.EN, ThemeMode.DARK, content = review("fx-nsfw", Lang.EN))

    @Test fun reviewBlurredArLight() = shoot("review_nsfw", Lang.AR, ThemeMode.LIGHT, content = review("fx-nsfw", Lang.AR))

    @Test fun reviewBlurredArDark() = shoot("review_nsfw", Lang.AR, ThemeMode.DARK, content = review("fx-nsfw", Lang.AR))

    @Test fun reviewAudioTrack() {
        val dub = ReviewTrack("Français", "fr", "dub")
        for (lang in Lang.entries) {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                shoot("review_audio", lang, mode, content = review("fx-risk", lang, track = dub))
            }
        }
    }

    /** The flags, from the first and to the end of the page, on a phone and on a tablet. */
    @Test fun reviewFlags() {
        for (lang in Lang.entries) {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                shoot("review_flags", lang, mode, content = review("fx-risk", lang, down = FLAGS_AT))
                shoot("review_flags_more", lang, mode, content = review("fx-risk", lang, down = FLAGS_AT + SCREEN))
                shoot("review_flags_tablet", lang, mode, window = TABLET, content = review("fx-risk", lang, down = FLAGS_AT_TABLET))
            }
        }
    }

    /** The lists that need nobody: on a phone what does not fit is behind More, and the chosen list stays in the row. */
    @Test fun queueOthers() {
        for (lang in Lang.entries) {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                shoot("queue_recorded", lang, mode, content = queue(lang, ReviewTab.RECORDED))
                shoot("queue_passed", lang, mode, content = queue(lang, ReviewTab.PASSED))
                shoot("queue_tablet", lang, mode, window = TABLET, content = queue(lang))
                shoot("queue_narrow_recorded", lang, mode, window = NARROW, content = queue(lang, ReviewTab.RECORDED))
                shoot("queue_narrow_passed", lang, mode, window = NARROW, content = queue(lang, ReviewTab.PASSED))
            }
        }
    }

    /** What the check only recorded, answered in part by somebody else, and a video that passed. */
    @Test fun reviewAnswers() {
        for (lang in Lang.entries) {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                shoot("review_recorded", lang, mode, window = WHOLE, content = review("fx-recorded", lang))
                shoot("review_recorded_tablet", lang, mode, window = TABLET_WHOLE, content = review("fx-recorded", lang))
                shoot("review_passed", lang, mode, content = review("fx-passed", lang))
            }
        }
        shoot("review_recorded", Lang.AR, ThemeMode.LIGHT, 2f, WHOLE_LARGE, review("fx-recorded", Lang.AR))
    }

    /** Something was missed: the form, with the player's time and a kind. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun reviewMissedForm() {
        for (lang in Lang.entries) {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                RuntimeEnvironment.setQualifiers("${lang.qualifier}-$TALL")
                RuntimeEnvironment.setFontScale(1f)
                runComposeUiTest {
                    setContent { AunTheme(mode = mode) { androidx.compose.material3.Surface { review("fx-passed", lang, at = 41_000)() } } }
                    onNodeWithTag("answers-missed").performScrollTo().performClick()
                    onNodeWithTag("missed-category").performClick()
                    onNodeWithTag("missed-category-hate").performClick()
                    onNodeWithTag("missed-form").performScrollTo()
                    onRoot().captureRoboImage("src/test/screenshots/review_missed_${lang.name.lowercase()}_${mode.name.lowercase()}.png")
                }
            }
        }
    }

    @Test fun reviewMinorAr() = shoot("review_minor", Lang.AR, ThemeMode.DARK, content = review("fx-minor", Lang.AR))

    @Test fun reviewConflictEn() =
        shoot(
            "review_conflict",
            Lang.EN,
            ThemeMode.LIGHT,
            content = review("fx-conflict", Lang.EN, ReviewMessage.Conflict("approve", "Amina", now.minusSeconds(20)))
        )

    @Test fun reviewConflictAr() =
        shoot(
            "review_conflict",
            Lang.AR,
            ThemeMode.DARK,
            content = review("fx-conflict", Lang.AR, ReviewMessage.Conflict("approve", "آمنة", now.minusSeconds(20)))
        )

    @Test fun reviewLargestFontEn() = shoot("review_risk", Lang.EN, ThemeMode.LIGHT, fontScale = 2f, content = review("fx-risk", Lang.EN))

    @Test fun reviewLargestFontAr() = shoot("review_risk", Lang.AR, ThemeMode.DARK, fontScale = 2f, content = review("fx-risk", Lang.AR))

    @Test fun signInNoLockEn() = shoot("signin_nolock", Lang.EN, ThemeMode.LIGHT) {
        AdminSignInScreen(SignInState.Idle, deviceSecure = false, onSignIn = {}, onLanguage = {})
    }

    @Test fun signInNoLockAr() = shoot("signin_nolock", Lang.AR, ThemeMode.DARK) {
        AdminSignInScreen(SignInState.Idle, deviceSecure = false, onSignIn = {}, onLanguage = {})
    }

    @Test fun signInEnDark() = shoot("signin", Lang.EN, ThemeMode.DARK) {
        AdminSignInScreen(SignInState.Idle, deviceSecure = true, onSignIn = {}, onLanguage = {})
    }

    @Test fun signInArDark() = shoot("signin", Lang.AR, ThemeMode.DARK) {
        AdminSignInScreen(SignInState.Idle, deviceSecure = true, onSignIn = {}, onLanguage = {})
    }

    @Test fun signInArLight() = shoot("signin", Lang.AR, ThemeMode.LIGHT) {
        AdminSignInScreen(SignInState.Idle, deviceSecure = true, onSignIn = {}, onLanguage = {})
    }

    @Test fun notStaffEn() = shoot("not_staff", Lang.EN, ThemeMode.LIGHT) { NotStaffScreen(onSignOut = {}) }

    @Test fun notStaffAr() = shoot("not_staff", Lang.AR, ThemeMode.DARK) { NotStaffScreen(onSignOut = {}) }

    @Test fun settingsEnLight() = shoot("settings", Lang.EN, ThemeMode.LIGHT, content = settings(Lang.EN, ThemeMode.LIGHT))

    @Test fun settingsEnDark() = shoot("settings", Lang.EN, ThemeMode.DARK, content = settings(Lang.EN, ThemeMode.DARK))

    @Test fun settingsArLight() = shoot("settings", Lang.AR, ThemeMode.LIGHT, content = settings(Lang.AR, ThemeMode.LIGHT))

    @Test fun settingsArDark() = shoot("settings", Lang.AR, ThemeMode.DARK, content = settings(Lang.AR, ThemeMode.DARK))

    @Test fun diagnosticsEnDarkEnabled() =
        shoot("settings_on", Lang.EN, ThemeMode.DARK, content = settings(Lang.EN, ThemeMode.DARK, enabled = true))

    @Test fun diagnosticsArDarkEnabled() =
        shoot("settings_on", Lang.AR, ThemeMode.DARK, content = settings(Lang.AR, ThemeMode.DARK, enabled = true))

    private companion object {
        val FRAME_KEY = Regex("""review/([^/]+)/r1/frame-(\d+)\.jpg""")
        const val MS_PER_S = 1_000.0
        const val NARROW = "w320dp-h640dp-port-xhdpi"
        const val TABLET = "w1280dp-h800dp-land-mdpi"

        /** The same screens with room for the whole page. */
        const val WHOLE = "w411dp-h3000dp-port-xhdpi"
        const val WHOLE_LARGE = "w411dp-h6400dp-port-hdpi"
        const val TABLET_WHOLE = "w1280dp-h3000dp-port-mdpi"
        const val TALL = "w411dp-h1100dp-port-xhdpi"

        /** Pixels down the page: 3 to a dp on the phone, 1 on the tablet. */
        const val FLAGS_AT = 1_400
        const val SCREEN = 1_700
        const val FLAGS_AT_TABLET = 1_000
    }
}
