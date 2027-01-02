package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.Instant
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.ads.AdItem
import net.alummahnow.core.bridge.ads.AdSponsor
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.BrandChannel
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Frames of our own ads on Home and on the video page, in the app's shell. Roborazzi goldens (recorded on Linux). */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerAdsFramesTest(private val look: ViewerEngagementFramesTest.Look, private val tablet: Boolean) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private fun show(fontScale: Float = 1f, ad: AdItem = sampleAd(look.ar), phone: String = "w411dp-h891dp-port-xxhdpi") {
        val device = if (tablet) "w1024dp-h640dp-land-xhdpi" else phone
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-$device")
        RuntimeEnvironment.setFontScale(fontScale)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val base = SignInContainer(context, FakeAccountSession(), arabic = look.ar)
        val container = AdsContainer(base, FakeAds(listOf(ad)))
        compose.activityRule.scenario.recreate()
        compose.setContent {
            AunTheme(mode = look.mode) {
                CompositionLocalProvider(LocalNowMs provides { NOW }) {
                    WithFixtureImages {
                        ViewerNavHost(container, false, links, {}, { true }, rememberPlayer = { null })
                    }
                }
            }
        }
        waitForTag("home-list")
    }

    private fun waitForTag(tag: String) =
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    /** The card below the top of the page, with what stands before and after it. */
    private fun showCard(list: String) {
        compose.waitForIdle()
        val rows = compose.onNodeWithTag(list).fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount
        compose.onNodeWithTag(list).performScrollToIndex(PAST_THE_AD.coerceAtMost(rows - 1))
        compose.waitForIdle()
        compose.onNodeWithTag(list).performScrollToKey(list.replace("list", "ad"))
        val before = compose.onNodeWithTag(list).fetchSemanticsNode().size.height / 4f
        compose.onNodeWithTag(list).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -before) }
        compose.waitForIdle()
        compose.onNodeWithTag("ad-card").assertIsDisplayed()
    }

    /** The first video of a visit, as it opens: a phone shows its card without scrolling, a tablet the top of it. */
    private fun openVideo() {
        compose.waitForIdle()
        links.tryEmit(Routes.watch(BrandChannel.patience.id))
        waitForTag("ad-card")
        if (tablet) compose.onNodeWithTag("watch-list").performScrollToKey("watch-ad")
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/${name}_${look.file}_${if (tablet) "tablet" else "phone"}.png")
    }

    @Test fun home() {
        show()
        showCard("home-list")
        capture("viewer_ad_home")
    }

    @Test fun watch() {
        show()
        openVideo()
        capture("viewer_ad_watch")
    }

    @Test fun menu() {
        show()
        showCard("home-list")
        compose.onNodeWithTag("ad-menu").performClick()
        waitForTag("ad-hide")
        capture("viewer_ad_menu")
    }

    @Test fun about() {
        show()
        showCard("home-list")
        compose.onNodeWithTag("ad-menu").performClick()
        compose.onNodeWithTag("ad-about").performClick()
        waitForTag("ad-about-dialog")
        capture("viewer_ad_about")
    }

    @Test fun largeText() {
        show(fontScale = 2f)
        showCard("home-list")
        capture("viewer_ad_home_200pct")
    }

    /** The video page's card where there is least room for it: a phone, one look for each language. */
    private fun tight(name: String, fontScale: Float = 1f, ad: AdItem = sampleAd(look.ar), phone: String = "w411dp-h891dp-port-xxhdpi") {
        assumeTrue(!tablet && look.mode == ThemeMode.LIGHT)
        show(fontScale, ad, phone)
        openVideo()
        compose.onNodeWithTag("watch-list").performScrollToKey("watch-ad")
        capture("viewer_ad_watch_$name")
    }

    @Test fun watchLargeText() = tight("200pct", fontScale = 2f)

    @Test fun watchLongAddress() =
        tight("long_address", ad = sampleAd(look.ar).copy(linkDomain = "wells-and-clean-water-for-every-village.dalw-water-trust.example"))

    @Test fun watchLongName() {
        val name = if (look.ar) {
            "أمانة دلو لحفر الآبار وإصلاحها وتوفير المياه النظيفة للقرى البعيدة"
        } else {
            "Dalw Trust for Drilling and Repairing Wells in Remote Villages"
        }
        tight("long_name", ad = sampleAd(look.ar).copy(sponsor = AdSponsor(name, isOwn = false)))
    }

    @Test fun watchNarrowPhone() = tight("320dp", phone = "w320dp-h640dp-port-xhdpi")

    companion object {
        private const val TIMEOUT_MS = 10_000L
        private const val PAST_THE_AD = 6
        private val NOW = Instant.parse("2027-01-10T12:00:00Z").toEpochMilli()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} tablet={1}")
        fun looks() = ViewerEngagementFramesTest.Look.entries.flatMap { look -> listOf(false, true).map { arrayOf<Any>(look, it) } }
    }
}
