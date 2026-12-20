package net.alummahnow.tv

import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.captureRoboImage
import java.util.TimeZone
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.LiveChatPage
import net.alummahnow.core.bridge.live.LiveEventType
import net.alummahnow.core.bridge.live.LiveFeatures
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveState
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.islamic.IslamicExperience
import net.alummahnow.feature.viewer.islamic.Prayer
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.viewer.IslamicFixture
import net.alummahnow.viewer.WithFixtureImages
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Design frames for the Islamic features on Android TV (E21): Settings off and on, Home's prayer strip with the
 * Ramadan rail, the prayer page (Qibla as a number, no compass) and the "Time for salah" card over the player. Dark,
 * en and ar, with the D-pad focus on the control each frame is about. Fixture: [IslamicFixture].
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvIslamicFramesTest(private val ar: Boolean) {
    @get:Rule val compose = createComposeRule()

    private val zone = TimeZone.getDefault()
    private val app get() = RuntimeEnvironment.getApplication()
    private val lang get() = if (ar) "ar" else "en"

    @Before
    fun qualifiers() {
        RuntimeEnvironment.setQualifiers("${if (ar) StoreLocale.AR.qualifier else StoreLocale.EN.qualifier}-${StoreDevice.TV.qualifiers}")
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        TimeZone.setDefault(TimeZone.getTimeZone("Africa/Cairo"))
    }

    @After
    fun restore() = TimeZone.setDefault(zone)

    @Test
    fun settingsRow() {
        show(IslamicFixture.experience(ar, enabled = false))
        openSettings()
        compose.onNodeWithTag("tv-islamic-row").performSemanticsAction(SemanticsActions.RequestFocus)
        capture("00-settings-row")
    }

    @Test
    fun settingsOff() = settings("01-settings-off", IslamicFixture.experience(ar, enabled = false))

    @Test
    fun settingsOn() = settings("02-settings-on", IslamicFixture.experience(ar))

    @Test
    fun homeStrip() {
        show(IslamicFixture.experience(ar))
        waitForTag("tv-prayer-strip")
        waitForTag("islamic-ramadan-rail")
        compose.onNodeWithTag("tv-prayer-strip").performSemanticsAction(SemanticsActions.RequestFocus)
        capture("03-home-prayer-strip-ramadan")
    }

    @Test
    fun prayerPage() {
        show(IslamicFixture.experience(ar))
        waitForTag("tv-prayer-strip")
        compose.onNodeWithTag("tv-prayer-strip").performClick()
        waitForTag("tv-qibla")
        capture("04-prayer-times-qibla")
    }

    @Test
    fun salahCard() {
        show(IslamicFixture.experience(ar, salah = Prayer.MAGHRIB))
        waitForTag("islamic-ramadan-rail")
        compose.onAllNodes(hasTestTag(VIDEO_CARD_TAG)).onFirst().performClick()
        waitForTag("islamic-salah-card")
        // In use the card appears mid-playback and takes focus from the player; here both appear in one frame.
        compose.onNodeWithTag("islamic-resume-later").performSemanticsAction(SemanticsActions.RequestFocus)
        capture("05-player-time-for-salah")
    }

    private fun settings(name: String, islamic: IslamicExperience) {
        show(islamic)
        openSettings()
        compose.onNodeWithTag("tv-islamic-row").performClick()
        waitForTag("tv-islamic-master")
        compose.onNodeWithTag("tv-islamic-master").performSemanticsAction(SemanticsActions.RequestFocus)
        capture(name)
    }

    private fun openSettings() {
        compose.onAllNodes(hasText(app.getString(R.string.settings))).onFirst().performClick()
        waitForTag("tv-islamic-row")
    }

    private fun show(islamic: IslamicExperience) {
        compose.setContent {
            WithFixtureImages {
                TvApp(mode = ThemeMode.DARK, catalog = TvIslamicCatalog(ar), live = NoLiveTv, islamic = islamic)
            }
        }
    }

    private fun waitForTag(tag: String) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/islamic/$name-$lang-tv.png")
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "ar={0}")
        fun params(): List<Array<Any>> = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }
}

private class TvIslamicCatalog(private val arabic: Boolean) : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    private val videos = BrandChannel.published.map { BrandChannel.summary(it, arabic) }

    override suspend fun rankedHomeRails(language: String) = listOf(Rail(RailKind.TRENDING, videos, rankingLabel = "new_this_week"))

    override suspend fun newestVideos(cursor: String?) = VideoFeedPage(videos)

    override suspend fun video(id: String) = VideoDetail(
        summary = videos.firstOrNull { it.id == id } ?: throw CoreError.NotFound(id),
        description = LocalizedText(""),
        playUrl = "https://example.test/$id.mp4",
        availableResolutions = emptyList(),
        chapters = emptyList(),
        subtitles = emptyList(),
        likes = 0,
        tags = emptyList(),
        isLive = false,
        isReady = true
    )
}

private object NoLiveTv : LiveRepository {
    override suspend fun features() = LiveFeatures(chat = false, premieres = false, events = false)

    override suspend fun streams(status: LiveStatus, event: LiveEventType?) = emptyList<LiveStream>()

    override suspend fun stream(id: String): LiveStream = throw CoreError.NotFound(id)

    override suspend fun state(id: String): LiveState = throw CoreError.NotFound(id)

    override suspend fun chat(id: String): LiveChatPage = throw CoreError.NotFound(id)

    override suspend fun chatReplay(id: String, fromMs: Long, toMs: Long): LiveChatPage = throw CoreError.NotFound(id)

    override suspend fun beat(id: String, viewerId: String, leaving: Boolean): Long? = null
}
