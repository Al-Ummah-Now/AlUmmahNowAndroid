package net.alummahnow.viewer

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.Instant
import java.util.TimeZone
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.islamic.IslamicExperience
import net.alummahnow.feature.viewer.islamic.Prayer
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.fixtures.FakeViewerRepository
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.player.WatchedThisSession
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Design frames for the Islamic features (E21, owner request 2026-12-20): the Settings section off and on, Home's prayer
 * strip, the prayer page with the Qibla, the "Time for salah" card on the paused player, the Hijri date on a video page
 * and the Ramadan rail, in the real viewer shell. Dark, en and ar, phone and tablet; Settings on also light on a phone.
 * Fixture: [IslamicFixture].
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class IslamicFramesTest(private val ar: Boolean, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val zone = TimeZone.getDefault()
    private val app get() = RuntimeEnvironment.getApplication()
    private val lang get() = if (ar) "ar" else "en"
    private val device get() = if (tablet) "tablet" else "phone"
    private val kahf get() = if (ar) BrandChannel.kahf.ar else BrandChannel.kahf.en

    @Before
    fun qualifiers() {
        val size = if (tablet) "w1024dp-h640dp-land-xhdpi" else "w411dp-h891dp-port-xxhdpi"
        RuntimeEnvironment.setQualifiers("${if (ar) "ar-ldrtl" else "en-ldltr"}-$size")
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        TimeZone.setDefault(TimeZone.getTimeZone("Africa/Cairo"))
        WatchedThisSession.clear()
    }

    @After
    fun restore() {
        TimeZone.setDefault(zone)
        WatchedThisSession.clear()
    }

    @Test
    fun settingsOff() = settings("01-settings-off", IslamicFixture.experience(ar, enabled = false), ThemeMode.DARK)

    @Test
    fun settingsOn() = settings("02-settings-on", IslamicFixture.experience(ar), ThemeMode.DARK)

    @Test
    fun settingsOnLight() {
        assumeFalse(tablet)
        settings("02-settings-on", IslamicFixture.experience(ar), ThemeMode.LIGHT, light = true)
    }

    @Test
    fun homeStrip() {
        show(BrandCatalog(ar), Routes.HOME, IslamicFixture.experience(ar))
        waitForText(kahf)
        waitForTag("islamic-prayer-strip")
        capture("03-home-prayer-strip")
    }

    @Test
    fun prayerPage() {
        show(BrandCatalog(ar), Routes.PRAYER, IslamicFixture.experience(ar))
        waitForTag("islamic-prayer-page")
        waitForTag("islamic-qibla")
        capture("04-prayer-times-qibla")
    }

    @Test
    fun salahCard() {
        val islamic = IslamicFixture.experience(ar, salah = Prayer.MAGHRIB)
        show(WatchChannelCatalog, Routes.watch(WatchChannelCatalog.MAIN_ID), islamic, player = paused())
        waitForTag("watch-channel")
        waitForTag("islamic-salah-card")
        capture("05-player-time-for-salah")
    }

    @Test
    fun hijriDate() {
        show(WatchChannelCatalog, Routes.watch(WatchChannelCatalog.MAIN_ID), IslamicFixture.experience(ar), player = paused())
        waitForTag("watch-channel")
        compose.onNodeWithTag("watch-description").performClick()
        waitForTag("watch-hijri-date")
        compose.onAllNodes(hasTestTag("watch-list") and hasAnyDescendant(hasTestTag("watch-description")))
            .onFirst()
            .performScrollToNode(hasTestTag("watch-description"))
        capture("06-video-hijri-date")
    }

    @Test
    fun ramadanRail() {
        show(BrandCatalog(ar), Routes.HOME, IslamicFixture.experience(ar))
        waitForText(kahf)
        waitForTag("islamic-prayer-strip")
        compose.onNode(hasScrollToKeyAction() and hasAnyDescendant(hasTestTag("islamic-prayer-strip")))
            .performScrollToKey("season-rail")
        waitForTag("islamic-ramadan-rail")
        capture("07-home-ramadan-rail")
    }

    private fun settings(name: String, islamic: IslamicExperience, mode: ThemeMode, light: Boolean = false) {
        show(BrandCatalog(ar), Routes.HOME, islamic, mode)
        waitForText(kahf)
        compose.onAllNodes(hasText(app.getString(R.string.browse_more))).onFirst().performClick()
        waitForText(app.getString(R.string.browse_settings))
        compose.onAllNodes(hasText(app.getString(R.string.browse_settings))).onFirst().performClick()
        waitForTag("islamic-master")
        // The section at the top of the sheet: the master switch first, then as many of its rows as fit.
        val list = compose.onNode(hasScrollAction() and hasAnyDescendant(hasTestTag("islamic-master")))
        val top = list.fetchSemanticsNode().boundsInRoot.top
        val master = compose.onNodeWithTag("islamic-master").fetchSemanticsNode().boundsInRoot.top
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, master - top - SETTLE_PX) }
        compose.waitForIdle()
        capture(name, light)
    }

    private fun paused() = PausedPlayer(WatchChannelCatalog.MAIN_ID, DURATION_MS, RESUME_MS, bufferedMs = RESUME_MS + 90_000)

    private fun show(
        catalog: CatalogRepository,
        route: String,
        islamic: IslamicExperience,
        mode: ThemeMode = ThemeMode.DARK,
        player: PausedPlayer? = null
    ) {
        compose.setContent {
            AunTheme(mode = mode) {
                CompositionLocalProvider(LocalNowMs provides { NOW }) {
                    DiscoveryFrameShell(
                        catalog,
                        route,
                        ar,
                        viewer = FakeViewerRepository(ar),
                        player = player,
                        islamic = islamic
                    )
                }
            }
        }
    }

    private fun waitForTag(tag: String) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForText(text: String) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun capture(name: String, light: Boolean = false) {
        compose.waitForIdle()
        val suffix = if (light) "-light" else ""
        captureScreenRoboImage("src/test/screenshots/islamic/$name-$lang-$device$suffix.png")
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L
        private const val DURATION_MS = 2_710_000L
        private const val RESUME_MS = 300_000L
        private const val SETTLE_PX = 8f
        private val NOW = Instant.parse("2026-12-12T12:00:00Z").toEpochMilli()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "ar={0}_tablet={1}")
        fun params(): List<Array<Any>> = listOf(false, true).flatMap { ar -> listOf(false, true).map { arrayOf<Any>(ar, it) } }
    }
}
