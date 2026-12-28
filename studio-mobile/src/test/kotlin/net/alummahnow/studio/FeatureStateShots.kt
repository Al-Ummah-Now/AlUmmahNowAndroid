package net.alummahnow.studio

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.studio.CommentsSummary
import net.alummahnow.core.bridge.studio.CreatorAccess
import net.alummahnow.core.bridge.studio.HeldComment
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.R as StudioR
import net.alummahnow.feature.studio.content.ContentActions
import net.alummahnow.feature.studio.content.ContentScreen
import net.alummahnow.feature.studio.content.ContentUiState
import net.alummahnow.feature.studio.dashboard.DashboardScreen
import net.alummahnow.feature.studio.dashboard.DashboardSection
import net.alummahnow.feature.studio.dashboard.DashboardUiState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Features that are off, unconfigured or outside the tier: the real Studio frame with only the sections this person
 * has, so no page is ever hollow. Golden screenshots (recorded on Linux), en + ar, phone + tablet.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class FeatureStateShots {
    private val channel = StudioChannel("c1", "Al Ummah Now", mapOf("ar" to "الأمة الآن"), handle = "alummahnow", isMain = true)

    // The one Studio library (StudioLibrary): the same videos, views and counts as every other Studio and viewer frame.
    private val recent = StudioLibrary.published.take(3)
    private val drafts = listOf(StudioLibrary.draft)
    private val scheduled = listOf(StudioLibrary.scheduled)
    private val published = StudioLibrary.published
    private val counts = StudioLibrary.counts

    private fun dashboard(
        canUpload: Boolean,
        comments: DashboardSection<CommentsSummary> = DashboardSection.Ready(StudioLibrary.comments)
    ) = DashboardUiState.Content(
        CreatorAccess(canUpload, false, null),
        counts,
        recent = DashboardSection.Ready(recent),
        comments = comments,
        drafts = DashboardSection.Ready(drafts),
        scheduled = DashboardSection.Ready(scheduled)
    )

    private fun changedComments(arabic: Boolean): DashboardUiState.Content {
        fun text(en: String, ar: String) = if (arabic) ar else en
        val again = HeldComment(
            "h1", text("May Allah reward you. When is the next lesson?", "جزاكم الله خيرًا. متى الدرس القادم؟"), text("Yusuf", "يوسف"),
            "u-yusuf", "video", "v1", false, "2", text("May Allah reward you.", "جزاكم الله خيرًا.")
        )
        val waiting = HeldComment(
            "h2", text("I shared it with my family and friends.", "شاركتها مع عائلتي وأصدقائي."), text("Maryam", "مريم"),
            "u-maryam", "post", "p1", false, "1", text("I shared it with my family.", "شاركتها مع عائلتي.")
        )
        return DashboardUiState.Content(
            CreatorAccess(false, false, null),
            counts = null,
            comments = DashboardSection.Ready(CommentsSummary(held = 2, inbox = 5, items = listOf(again, waiting))),
            changedComments = setOf(again.id),
            commentMessage = StudioR.string.studio_held_text_changed,
            commentError = true
        )
    }

    /** A long new comment, and a long one its writer changed: the first is short with the rest a press away, the second whole. */
    private fun longComments(arabic: Boolean, changed: Boolean): DashboardUiState.Content {
        val first = if (arabic) LONG_AR else LONG_EN
        val more = first + if (arabic) MORE_AR else MORE_EN
        val comment = HeldComment(
            id = "h1",
            text = if (changed) more else first,
            authorName = if (arabic) "يوسف" else "Yusuf",
            authorId = "u-yusuf",
            kind = "video",
            targetId = "v1",
            platformHold = false,
            textVersion = "2",
            publicText = first.takeIf { changed }
        )
        val short = HeldComment(
            id = "h2",
            text = if (arabic) "شاركتها مع عائلتي." else "I shared it with my family.",
            authorName = if (arabic) "مريم" else "Maryam",
            authorId = "u-maryam",
            kind = "post",
            targetId = "p1",
            platformHold = false,
            textVersion = "1"
        )
        return DashboardUiState.Content(
            CreatorAccess(false, false, null),
            counts = null,
            comments = DashboardSection.Ready(CommentsSummary(held = 2, inbox = 5, items = listOf(comment, short))),
            changedComments = if (changed) setOf(comment.id) else emptySet()
        )
    }

    private val contentActions = ContentActions(
        onStatus = {}, onQuery = {}, onPickSuggestion = {}, onToggle = {}, onSelectAll = {}, onClearSelection = {}, onEdit = {},
        onBulkEdit = {}, onDelete = {}, onRestore = {}, onDeleteForever = {}, onRetry = {}, onLoadMore = {}
    )

    private val all = UserFeatures(setOf(UserFeatures.UPLOAD))
    private val noUpload = UserFeatures(emptySet())

    /** Studio's frame with the tabs [studioTabs] leaves for these features. */
    private fun frame(tabs: List<StudioTab>, tab: StudioTab, body: @Composable () -> Unit): @Composable () -> Unit = {
        val wide = LocalConfiguration.current.screenWidthDp.dp >= RAIL_BREAKPOINT
        Scaffold(
            topBar = {
                StudioTopBar(title = stringResource(tab.label), identity = if (wide) null else channel, railAligned = wide, onAccount = {})
            }
        ) { padding ->
            StudioHome(
                tabs,
                tab,
                onSelect = {},
                modifier = Modifier.padding(padding),
                railHeader = { IdentityButton(channel, onClick = {}) }
            ) { body() }
        }
    }

    private val states: List<Pair<String, @Composable () -> Unit>> = listOf(
        // Everything on: every section and tab.
        "all-on" to frame(studioTabs(all, analyticsVisible = true), StudioTab.DASHBOARD) {
            DashboardScreen(dashboard(canUpload = true), onRetry = {})
        },
        // A tier without uploads: no Upload tab and no upload card; the rest stays.
        "upload-off" to frame(studioTabs(noUpload, analyticsVisible = true), StudioTab.DASHBOARD) {
            DashboardScreen(dashboard(canUpload = false), onRetry = {})
        },
        // Analytics switched off by the admin (404 feature_off): its tab is gone.
        "analytics-off" to frame(studioTabs(all, analyticsVisible = false), StudioTab.DASHBOARD) {
            DashboardScreen(dashboard(canUpload = true), onRetry = {})
        },
        // Comments off: that card is gone and recent uploads take the full width.
        "comments-off" to frame(studioTabs(all, analyticsVisible = true), StudioTab.DASHBOARD) {
            DashboardScreen(dashboard(canUpload = true, comments = DashboardSection.Hidden), onRetry = {})
        },
        // One section failed to load: it says so in its own card with Try again; the others stay.
        "section-failed" to frame(studioTabs(all, analyticsVisible = true), StudioTab.DASHBOARD) {
            DashboardScreen(
                dashboard(canUpload = true, comments = DashboardSection.Failed(net.alummahnow.design.R.string.aun_error_generic)),
                onRetry = {}
            )
        },
        // A changed comment that waits, and one its writer changed again while the creator was deciding.
        "comments-changed" to frame(studioTabs(noUpload, analyticsVisible = true), StudioTab.DASHBOARD) {
            val arabic = currentLocale().language == "ar"
            DashboardScreen(changedComments(arabic), onRetry = {})
        },
        "comments-long" to frame(studioTabs(noUpload, analyticsVisible = true), StudioTab.DASHBOARD) {
            DashboardScreen(longComments(currentLocale().language == "ar", changed = false), onRetry = {})
        },
        "comments-long-changed" to frame(studioTabs(noUpload, analyticsVisible = true), StudioTab.DASHBOARD) {
            DashboardScreen(longComments(currentLocale().language == "ar", changed = true), onRetry = {})
        },
        // Nothing left on the Dashboard (no uploads, every section off): Studio opens Content first, and with
        // Recently deleted off there is no such filter.
        "content-only" to frame(studioTabs(noUpload, analyticsVisible = false, dashboardVisible = false), StudioTab.CONTENT) {
            // The Published tab lists published videos only (not the draft or the processing one).
            ContentScreen(ContentUiState(videos = published, loading = false, softDelete = false), contentActions)
        }
    )

    private fun shoot(name: String, lang: StoreLocale, device: StoreDevice, mode: ThemeMode, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-${device.qualifiers}")
        // Infinite animations (lantern loader) never let Compose idle; reduced motion renders them static.
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val lang2 = if (lang == StoreLocale.AR) "ar" else "en"
        val file = "src/test/screenshots/state_${name}_${lang2}_${mode.name.lowercase()}_${device.name.lowercase()}.png"
        captureRoboImage(file) {
            AunTheme(mode = mode) {
                WithFixtureImages { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() } }
            }
        }
    }

    private fun set(lang: StoreLocale, device: StoreDevice, mode: ThemeMode, only: Set<String>? = null) {
        states.filter { only == null || it.first in only }.forEach { (name, screen) -> shoot(name, lang, device, mode, screen) }
    }

    // On a phone, comments-off and section-failed differ from all-on only below the fold, so their phone frames
    // would be identical to all-on; the tablet frames show those two states.
    private val phoneStates =
        setOf("all-on", "upload-off", "analytics-off", "comments-changed", "comments-long", "comments-long-changed", "content-only")

    @Test fun phoneEn() = set(StoreLocale.EN, StoreDevice.PHONE, ThemeMode.DARK, phoneStates)

    @Test fun phoneAr() = set(StoreLocale.AR, StoreDevice.PHONE, ThemeMode.DARK, phoneStates)

    @Test fun phoneEnLight() = set(StoreLocale.EN, StoreDevice.PHONE, ThemeMode.LIGHT, phoneStates)

    @Test fun phoneArLight() = set(StoreLocale.AR, StoreDevice.PHONE, ThemeMode.LIGHT, phoneStates)

    @Test fun tabletEnLight() = set(StoreLocale.EN, StoreDevice.TABLET_10, ThemeMode.LIGHT)

    @Test fun tabletEn() = set(StoreLocale.EN, StoreDevice.TABLET_10, ThemeMode.DARK)

    @Test fun tabletAr() = set(StoreLocale.AR, StoreDevice.TABLET_10, ThemeMode.DARK)
}

private const val LONG_EN =
    "May Allah reward you for this lesson. I listened to it twice with my children, and we wrote down the main points. " +
        "The part about patience in small things stayed with us all week, and we talked about it every evening after dinner. " +
        "My daughter asked how to keep it up when nobody notices, and your answer about sincerity helped her a lot. " +
        "We also tried the exercise you gave at the end. The first two days were easy, the third was hard, and by the " +
        "end of the week the children were reminding each other before I could say anything. My mother listened with us " +
        "on Friday and asked me to thank you, because she had been looking for a lesson that explains this in simple " +
        "words. " +
        "Could you make a short series on this, with one example from daily life in each part?"

private const val MORE_EN =
    " I also have a question about minute twelve: is the narration you mention in both books, or only in one of them?" +
        " Please add the reference under the video, so we can read it together."

private const val LONG_AR =
    "جزاكم الله خيرًا على هذا الدرس. استمعت إليه مرتين مع أولادي، وكتبنا أهم النقاط. " +
        "وبقي معنا طوال الأسبوع ما ذكرتموه عن الصبر في الأمور الصغيرة، وكنا نتحدث عنه كل مساء بعد العشاء. " +
        "وسألتني ابنتي كيف يثبت الإنسان عليه حين لا يلاحظه أحد، فنفعها جوابكم عن الإخلاص كثيرًا. " +
        "وجرّبنا أيضًا التمرين الذي ذكرتموه في آخر الدرس. كان اليومان الأولان سهلين، وكان الثالث صعبًا، وفي نهاية " +
        "الأسبوع صار الأولاد يذكّر بعضهم بعضًا قبل أن أقول شيئًا. واستمعت أمي معنا يوم الجمعة، وطلبت مني أن أشكركم، فقد " +
        "كانت تبحث عن درس يشرح هذا الأمر بكلمات سهلة، وتريد أن تشاركه مع جاراتها وقريباتها. " +
        "وقد نقلنا ما كتبناه إلى ورقة علّقناها في المطبخ، فصار كل واحد منا يقرؤها في الصباح ويختار منها أمرًا واحدًا " +
        "يعمل به في يومه، ثم نجتمع في المساء ويحكي كل واحد ما وجده سهلًا وما وجده صعبًا. " +
        "فهل يمكن أن تعدّوا سلسلة قصيرة في هذا الموضوع، وفي كل جزء مثال من الحياة اليومية؟"

private const val MORE_AR =
    " ولدي سؤال عن الدقيقة الثانية عشرة: هل الرواية التي ذكرتموها في الكتابين معًا أم في أحدهما فقط؟" +
        " وأرجو أن تضيفوا المرجع أسفل المرئي لنقرأه معًا."
