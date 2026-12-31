package net.alummahnow.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.shorts.ShortsStart
import net.alummahnow.fixtures.FakeViewerRepository
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.viewer.ChannelShortsFixture
import net.alummahnow.viewer.WithFixtureImages
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Shorts player on a TV: a Short, its More, a guest's report and a Short that did not load. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvShortsFramesTest(private val look: Look) {
    enum class Look(internal val locale: StoreLocale, internal val mode: ThemeMode) {
        EN_LIGHT(StoreLocale.EN, ThemeMode.LIGHT),
        EN_DARK(StoreLocale.EN, ThemeMode.DARK),
        AR_LIGHT(StoreLocale.AR, ThemeMode.LIGHT),
        AR_DARK(StoreLocale.AR, ThemeMode.DARK)
    }

    @get:Rule(order = 0)
    val remote = object : ExternalResource() {
        override fun before() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val short = ChannelShortsFixture.shorts[if (look.locale == StoreLocale.AR) 0 else 5].id

    private fun show(userId: String? = null, isAway: Boolean = false) {
        RuntimeEnvironment.setQualifiers("${look.locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val catalog = object : CatalogRepository by ChannelShortsFixture {
            override suspend fun publicShorts(after: String?) = VideoFeedPage(emptyList())
            override suspend fun video(id: String) = if (isAway) throw CoreError.NotFound(id) else ChannelShortsFixture.video(id)
        }
        val viewer = TvCreditViewer(FakeViewerRepository(look.locale == StoreLocale.AR), userId, onSignIn = {})
        val session = TvShortsSession(ShortsStart(short))
        compose.setContent {
            AunTheme(mode = look.mode) {
                WithFixtureImages { TvShorts(catalog, session, viewer, player = PausedPlayer(short, 42_000)) }
            }
        }
        wait(hasTestTag(if (isAway) "tv-short-notice" else "tv-short-title"))
        wait(hasTestTag("tv-short") and isFocused())
    }

    private fun wait(matcher: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun openMore() {
        press(if (look.locale == StoreLocale.AR) Key.DirectionLeft else Key.DirectionRight)
        repeat(2) { press(Key.DirectionDown) }
        press(Key.DirectionCenter)
        wait(hasTestTag("tv-short-report") and isFocused())
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_shorts_${name}_${look.name.lowercase()}.png")
    }

    @Test
    fun player() {
        show()
        capture("player")
    }

    @Test
    fun more() {
        show(userId = "u-salma")
        openMore()
        capture("more")
    }

    @Test
    fun report() {
        show()
        openMore()
        press(Key.DirectionCenter)
        wait(hasTestTag("tv-report-address"))
        capture("report")
    }

    @Test
    fun notLoaded() {
        show(isAway = true)
        capture("not_loaded")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks() = Look.entries.toList()
    }
}
