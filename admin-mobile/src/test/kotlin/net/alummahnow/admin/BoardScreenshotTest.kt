package net.alummahnow.admin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runComposeUiTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.alummahnow.admin.board.AccountAsk
import net.alummahnow.admin.board.AccountForm
import net.alummahnow.admin.board.AccountTarget
import net.alummahnow.admin.board.AnswerForm
import net.alummahnow.admin.board.BoardPage
import net.alummahnow.admin.board.BoardSection
import net.alummahnow.admin.board.BoardServices
import net.alummahnow.admin.board.BoardShell
import net.alummahnow.admin.board.BoardState
import net.alummahnow.admin.board.BoardWays
import net.alummahnow.admin.board.Draft
import net.alummahnow.admin.board.RefusalLine
import net.alummahnow.admin.media.LocalReviewPlayerFactory
import net.alummahnow.admin.push.PushState
import net.alummahnow.admin.queue.QueueRows
import net.alummahnow.admin.queue.QueueUiState
import net.alummahnow.admin.ui.PasskeyNeededScreen
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminAccountAction
import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminHttp
import net.alummahnow.core.bridge.admin.AdminRefusal
import net.alummahnow.core.bridge.admin.FixtureReviewService
import net.alummahnow.core.bridge.admin.ReviewItem
import net.alummahnow.core.bridge.admin.ReviewTab
import net.alummahnow.core.bridge.admin.StaffProfile
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.PausedPlayer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every page of the Admin app with sample data, in English and Arabic. Goldens are recorded on Linux. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class BoardScreenshotTest {
    private val admin = StaffProfile("u-1", "Amina", listOf("super_admin"))
    private val reviewer = StaffProfile("u-2", "Omar", listOf("content_reviewer"), listOf("review:decide"))

    /** A picture of a video, for the page that covers it: three bands of colour. */
    /** Hills under an evening sky, so that a page shows how a real picture sits in it. */
    private val picture: ByteArray by lazy {
        val image = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val sky = intArrayOf(Color.parseColor("#1D4E6B"), Color.parseColor("#D9B56A"))
        paint.shader = LinearGradient(0f, 0f, 0f, 260f, sky, null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 640f, 360f, paint)
        paint.shader = null
        paint.color = Color.parseColor("#F7E3B0")
        canvas.drawCircle(450f, 170f, 34f, paint)
        paint.color = Color.parseColor("#3F8F7A")
        canvas.drawOval(-160f, 200f, 420f, 560f, paint)
        paint.color = Color.parseColor("#23604F")
        canvas.drawOval(220f, 240f, 860f, 600f, paint)
        ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun eachLanguage(name: String, window: String, modes: List<ThemeMode>, draw: (Boolean, ThemeMode, String) -> Unit) {
        for (arabic in listOf(false, true)) {
            for (mode in modes) {
                RuntimeEnvironment.setQualifiers("${if (arabic) "ar-ldrtl" else "en-ldltr"}-$window")
                Settings.Global.putFloat(
                    RuntimeEnvironment.getApplication().contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    0f
                )
                draw(arabic, mode, "src/test/screenshots/board_${name}_${if (arabic) "ar" else "en"}_${mode.name.lowercase()}.png")
            }
        }
    }

    private fun state(server: SampleServer, arabic: Boolean, profile: StaffProfile): BoardState {
        server.language = if (arabic) "ar" else "en"
        return BoardState(
            BoardServices(server, server, server, server, server, server, "https://site.example") { picture },
            profile,
            server.language,
            CoroutineScope(Dispatchers.Unconfined)
        ) { NOON }
    }

    /** The page [at] opens, with everything read unless not [reads]; then the site changes by [server] and [after] reads again. */
    private fun shoot(
        name: String,
        window: String = PHONE,
        sample: SampleBoard.State = SampleBoard.State.USUAL,
        profile: StaffProfile = admin,
        modes: List<ThemeMode> = both,
        server: SampleServer.() -> Unit = {},
        reads: Boolean = true,
        push: PushState = PushState.ON,
        after: suspend BoardState.() -> Unit = {},
        at: suspend BoardState.() -> Unit
    ) = eachLanguage(name, window, modes) { arabic, mode, file ->
        val site = SampleServer(NOON, sample)
        val state = state(site, arabic, profile)
        runBlocking {
            if (reads) state.read()
            state.at()
            if (reads) state.loadFigures()
        }
        site.server()
        runBlocking { state.after() }
        captureRoboImage(file) {
            CompositionLocalProvider(LocalReviewPlayerFactory provides { _, _ -> PausedPlayer("demo-6", durationMs = 312_000) }) {
                AunTheme(mode = mode) { BoardShell(state, ways, push) }
            }
        }
    }

    private suspend fun BoardState.read() {
        loadOverview()
        decisions.load()
        work.loadCauses()
        work.loadJobs()
        people.find("", isChannels = false)
        people.find("", isChannels = true)
        if (access.isModerator) alerts.load()
    }

    private val reviews = FixtureReviewService(FixtureReviewService.Role.SENIOR, now = { NOON })
    private val ways = BoardWays(review = { _, modifier -> Box(modifier) }, reviews = { tab, modifier ->
        val arabic = LocalConfiguration.current.locales[0].language == "ar"
        val items = runBlocking { reviews.queue(tab, null, null).items }.map { if (arabic) it.inArabic() else it }
        QueueRows(QueueUiState(tab, items = items, loading = false, lastUpdated = NOON), "fx-senior", NOON, {}, {}, {}, {}, modifier)
    }, open = {}, deviceSettings = {}, turnAlerts = {}, widgets = {})

    private fun ReviewItem.inArabic() = copy(title = ARABIC[title] ?: title, channelName = ARABIC[channelName] ?: channelName)

    private fun sheet(name: String, content: @Composable (BoardState) -> Unit) =
        eachLanguage("sheet_$name", PHONE, both) { arabic, mode, file ->
            val state = state(SampleServer(NOON), arabic, admin)
            runBlocking {
                state.read()
                state.people.loadTiers()
            }
            captureRoboImage(file) { AunTheme(mode = mode) { Surface { content(state) } } }
        }

    private fun answerSheet(name: String, id: String, answer: AdminAnswer, draft: Draft) = sheet(name) { state ->
        AnswerForm(state, checkNotNull(state.decisions.listed(id)), answer, draft) {}
    }

    @Test fun overview() = shoot("overview") {}

    @Test fun `overview when all is well`() = shoot("overview_quiet", sample = SampleBoard.State.QUIET) {}

    /** On a phone's first screen: what is broken over what waits. */
    @Test fun `overview in trouble`() = shoot("overview_trouble", sample = SampleBoard.State.TROUBLE) {}

    @Test fun `overview in trouble, in full`() = shoot("overview_trouble_long", LONG, SampleBoard.State.TROUBLE) {}

    @Test fun decisions() = shoot("decisions") { go(BoardSection.DECISIONS) }

    @Test fun `a check that is off says so`() = shoot("check_off") {
        go(BoardSection.DECISIONS)
        decisions.kind = AdminDecision.Kind.VIDEOS
    }

    @Test fun `the videos that need nobody`() = shoot("reviews_recorded") {
        go(BoardSection.DECISIONS)
        show(BoardPage.Reviews(ReviewTab.RECORDED))
    }

    @Test fun `the videos that need nobody, on a tablet`() = shoot("tablet_reviews_passed", TABLET) {
        go(BoardSection.DECISIONS)
        show(BoardPage.Reviews(ReviewTab.PASSED))
    }

    @Test fun `one text the check stopped at`() = shoot("decision_text") {
        go(BoardSection.DECISIONS)
        show(BoardPage.Decision("text-1"))
        decisions.loadDetail("text-1")
    }

    @Test fun `one report`() = shoot("decision") {
        go(BoardSection.DECISIONS)
        show(BoardPage.Decision("reports-comment-1"))
        decisions.loadDetail("reports-comment-1")
    }

    @Test fun `messages, one with an email that failed`() =
        shoot("unsent_list", server = { isUnsent = true }, after = { decisions.load() }) {
            go(BoardSection.DECISIONS)
            decisions.kind = AdminDecision.Kind.MESSAGES
        }

    @Test fun `a message whose email failed`() =
        shoot("unsent", server = { isUnsent = true }, after = { decisions.loadDetail("messages-1") }) {
            go(BoardSection.DECISIONS)
            show(BoardPage.Decision("messages-1"))
        }

    @Test fun `an answer the server refuses says why above the answers`() {
        eachLanguage("refusal", PHONE, both) { arabic, mode, file ->
            val site = SampleServer(NOON).apply { refusals += AdminRefusal("different_reviewer") }
            val state = state(site, arabic, admin)
            runBlocking {
                state.read()
                state.decisions.answer(checkNotNull(state.decisions.listed("appeals-1")), AdminAnswer.PUT_BACK)
            }
            captureRoboImage(file) { AunTheme(mode = mode) { Surface { RefusalLine("appeals-1", state.action) } } }
        }
    }

    @Test fun `an approval says what it changes`() = shoot("decision_approval", TALL) {
        go(BoardSection.DECISIONS)
        show(BoardPage.Decision("approvals-1"))
        decisions.loadDetail("approvals-1")
    }

    @Test fun `a video for the kids' section, its picture covered`() = shoot("decision_kids", TALL) {
        go(BoardSection.DECISIONS)
        show(BoardPage.Decision("kids-1"))
        decisions.loadDetail("kids-1")
    }

    @Test fun `a video for the kids' section while it is watched`() = shoot("decision_kids_player", TALL) {
        go(BoardSection.DECISIONS)
        show(BoardPage.Decision("kids-1"))
        decisions.loadDetail("kids-1")
        decisions.video("kids-1").open(74)
    }

    @Test fun `a video that went to child safety`() = shoot("decision_kids_held", TALL) {
        go(BoardSection.DECISIONS)
        show(BoardPage.Decision("kids-held"))
        decisions.loadDetail("kids-held")
    }

    @Test fun `a video that does not open`() = shoot("decision_kids_failed", TALL) {
        go(BoardSection.DECISIONS)
        show(BoardPage.Decision("kids-1"))
        decisions.loadDetail("kids-1")
        decisions.video("kids-1").fail()
    }

    @Test fun `an item that is gone`() = shoot("decision_gone") {
        go(BoardSection.DECISIONS)
        show(BoardPage.Decision("reports-nobody"))
        decisions.loadDetail("reports-nobody")
    }

    @Test fun `asked before something is taken down`() =
        answerSheet("take_down", "reports-comment-1", AdminAnswer.TAKE_DOWN, Draft())

    @Test fun `a reply`() = answerSheet("reply", "messages-1", AdminAnswer.REPLY, Draft())

    @Test fun `another category`() = answerSheet("category", "categories-1", AdminAnswer.CHOOSE_OTHER, Draft(choice = "family"))

    @Test fun `a warning`() = sheet("warn") { state ->
        val person = checkNotNull(state.people.people.value).items[1]
        AccountForm(state, AccountAsk(AdminAccountAction.WARN, AccountTarget(person), person.tierId), Draft(choice = "spam")) {}
    }

    @Test fun `another tier`() = sheet("tier") { state ->
        val person = checkNotNull(state.people.people.value).items[1]
        AccountForm(state, AccountAsk(AdminAccountAction.TIER, AccountTarget(person), person.tierId), Draft()) {}
    }

    @Test fun `a reviewer sees the review queues only`() = shoot("reviewer", profile = reviewer) {}

    @Test fun errors() = shoot("errors") { go(BoardSection.ERRORS) }

    @Test fun jobs() = shoot("jobs") {
        showsJobs = true
        go(BoardSection.ERRORS)
    }

    @Test fun `one error`() = shoot("error") {
        go(BoardSection.ERRORS)
        show(BoardPage.Cause("c-1"))
    }

    @Test fun `one job`() = shoot("job") {
        go(BoardSection.ERRORS)
        show(BoardPage.Job("transcode:1"))
        work.loadJob("transcode:1")
    }

    @Test fun `live now`() = shoot("live") { show(BoardPage.Live) }

    @Test fun people() = shoot("people") { go(BoardSection.PEOPLE) }

    @Test fun `one person`() = shoot("person") {
        go(BoardSection.PEOPLE)
        show(BoardPage.Person("p-2"))
        people.loadPerson("p-2")
    }

    @Test fun `one channel`() = shoot("channel") {
        go(BoardSection.PEOPLE)
        show(BoardPage.Channel("ch-1"))
        people.loadChannel("ch-1")
    }

    @Test fun figures() {
        for (figure in AdminFigure.entries) shoot("figures_${figure.name.lowercase()}", TALL) { open(figure) }
    }

    @Test fun `the parts of the site`() = shoot("site", sample = SampleBoard.State.TROUBLE) { show(BoardPage.Site) }

    @Test fun settings() = shoot("settings") { show(BoardPage.Settings) }

    @Test fun checks() = shoot("checks") { show(BoardPage.Checks) }

    @Test fun alerts() = shoot("alerts") { show(BoardPage.Alerts) }

    @Test fun `overview on a tablet`() = shoot("tablet_overview", TABLET) {}

    @Test fun `decisions on a tablet`() = shoot("tablet_decisions", TABLET) { go(BoardSection.DECISIONS) }

    @Test fun `errors on a tablet`() = shoot("tablet_errors", TABLET) { go(BoardSection.ERRORS) }

    @Test fun `people on a tablet`() = shoot("tablet_people", TABLET) { go(BoardSection.PEOPLE) }

    @Test fun `one person on a tablet`() = shoot("tablet_person", TABLET) {
        go(BoardSection.PEOPLE)
        show(BoardPage.Person("p-2"))
        people.loadPerson("p-2")
    }

    @Test fun `figures on a tablet`() = shoot("tablet_figures", TABLET) { open(AdminFigure.VISITS) }

    @Test fun `settings on a tablet`() = shoot("tablet_settings", TABLET) { show(BoardPage.Settings) }

    @Test fun `alerts turned off`() = shoot("alerts_off", push = PushState.OFF) { show(BoardPage.Alerts) }

    @Test fun `alerts blocked by the device`() = shoot("alerts_blocked", push = PushState.BLOCKED) { show(BoardPage.Alerts) }

    /** The last card stands clear of the bar when the page is at its end. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `the end of the alerts`() = eachLanguage("alerts_end", PHONE, both) { arabic, mode, file ->
        val state = state(SampleServer(NOON), arabic, admin)
        runBlocking {
            state.read()
            state.show(BoardPage.Alerts)
        }
        runComposeUiTest {
            setContent { AunTheme(mode = mode) { BoardShell(state, ways, PushState.ON) } }
            onNode(hasScrollToIndexAction()).performScrollToIndex(3)
            onRoot().captureRoboImage(file)
        }
    }

    // What a page shows when there is nothing to show.

    @Test fun loading() = shoot("state_loading", reads = false, server = { waits = true }) {}

    @Test fun offline() = shoot("state_offline", reads = false, server = { failure = CoreError.Network(IOException()) }) {}

    @Test fun `not allowed`() = shoot("state_forbidden", reads = false, server = {
        failure = CoreError.Http(403)
    }) { go(BoardSection.PEOPLE) }

    @Test fun `switched off`() = shoot("state_off", reads = false, server = { failure = CoreError.Unavailable(AdminHttp.FEATURE_OFF) }) {
        showsJobs = true
        go(BoardSection.ERRORS)
    }

    @Test fun `offline with the last answer`() = shoot(
        "state_old",
        server = { failure = CoreError.Network(IOException()) },
        after = {
            loadOverview()
            loadFigures()
        }
    ) { choose(AdminFigure.USERS) }

    @Test fun `one queue that cannot be read`() = shoot("state_partly", reads = false, server = {
        broken = setOf(AdminDecision.Kind.KIDS)
    }) {
        go(BoardSection.DECISIONS)
    }

    @Test fun `needs a passkey`() = eachLanguage("needs_passkey", PHONE, both) { _, mode, file ->
        captureRoboImage(file) { AunTheme(mode = mode) { PasskeyNeededScreen(false, onPasskey = {}, onAdd = {}, onSignOut = {}) } }
    }

    private companion object {
        val both = listOf(ThemeMode.DARK, ThemeMode.LIGHT)
        val ARABIC = mapOf(
            "Charity drive update" to "آخر أخبار حملة التبرعات",
            "Hope Relief" to "إغاثة الأمل",
            "Debate night" to "ليلة المناظرة",
            "Campus Voices" to "أصوات الجامعة",
            "Ramadan recipes" to "وصفات رمضان",
            "Family Kitchen" to "مطبخ العائلة",
            "Evening market walk" to "جولة في سوق المساء",
            "Old City Walks" to "جولات المدينة القديمة"
        )
        const val PHONE = "w411dp-h891dp-port-xxhdpi"

        /** The same phone with room for the whole page. */
        const val LONG = "w411dp-h2300dp-port-xhdpi"
        const val TALL = "w411dp-h1400dp-port-xhdpi"
        const val TABLET = "w1280dp-h800dp-land-xhdpi"
    }
}
