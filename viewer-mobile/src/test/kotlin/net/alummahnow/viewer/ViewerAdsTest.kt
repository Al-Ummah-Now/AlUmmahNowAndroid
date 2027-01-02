package net.alummahnow.viewer

import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.ads.AdViewer
import net.alummahnow.core.bridge.ads.OwnAds
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.fixtures.BrandChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Our own ads in the app's real navigation: when a card comes, when none does, and what leaves the device. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerAdsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeAds(listOf(sampleAd()))
    private val opened = mutableListOf<String>()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private var hasFocus by mutableStateOf(true)
    private val video get() = BrandChannel.published.first().id
    private val otherVideo get() = BrandChannel.published[1].id

    @Before fun setUp() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xhdpi")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun show(hasAds: Boolean = true, videosAllow: Boolean = true) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val base = SignInContainer(context, FakeAccountSession())
        val container = if (hasAds) AdsContainer(base, fake, videosAllow) else base
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                val window = LocalWindowInfo.current
                // No window has the focus under Robolectric
                val focused = remember(window) {
                    object : WindowInfo by window {
                        override val isWindowFocused get() = hasFocus
                    }
                }
                CompositionLocalProvider(LocalWindowInfo provides focused) {
                    WithFixtureImages {
                        ViewerNavHost(container, false, links, {}, {
                            opened += it
                            true
                        }, rememberPlayer = { null })
                    }
                }
            }
        }
        waitFor("home-list")
        compose.waitForIdle()
    }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size
    private fun waitFor(tag: String) = compose.waitUntil(TIMEOUT_MS) { count(tag) > 0 }

    private fun openVideo(id: String = video) {
        links.tryEmit(Routes.watch(id))
        waitFor("watch-list")
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** To the page's end and back to the ad's place, which was out of view meanwhile. */
    private fun scrollPast(list: String) {
        val last = compose.onNodeWithTag(list).fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount
        compose.onNodeWithTag(list).performScrollToIndex(if (last > 0) last - 1 else LAST_ROW)
        compose.waitForIdle()
    }

    private fun scrollToAd(list: String) = compose.onNodeWithTag(list).performScrollToKey(list.replace("list", "ad"))

    private fun findCard(list: String) {
        scrollPast(list)
        scrollToAd(list)
        compose.waitForIdle()
        compose.onNodeWithTag("ad-card").assertIsDisplayed()
    }

    private fun assertNoCard(list: String) {
        scrollPast(list)
        compose.onNodeWithTag(list).performScrollToIndex(0)
        repeat(LAST_ROW) {
            compose.onNodeWithTag(list).performScrollToIndex(it)
            assertEquals(0, count("ad-card"))
            assertEquals(0, count("ad-room"))
        }
    }

    @Test fun homeShowsOneAdAndCountsItOnceAfterASecond() {
        show()
        assertEquals(listOf("home en"), fake.asked)
        compose.mainClock.autoAdvance = false
        scrollPastByHand("home-list")
        assertEquals(1, count("ad-card"))
        compose.mainClock.advanceTimeBy(900)
        assertEquals(emptyList<String>(), fake.counted)
        compose.mainClock.advanceTimeBy(200)
        assertEquals(listOf("home en shown"), fake.counted)
        compose.mainClock.autoAdvance = true
        findCard("home-list")
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals(listOf("home en shown"), fake.counted)
    }

    /** Under a sheet, the notifications or another app nobody sees the card. */
    @Test fun aCardUnderSomethingElseIsNotCounted() {
        hasFocus = false
        show()
        findCard("home-list")
        compose.mainClock.advanceTimeBy(5_000)
        assertEquals(emptyList<String>(), fake.counted)
        hasFocus = true
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_100)
        assertEquals(listOf("home en shown"), fake.counted)
    }

    /** [findCard] without letting a second pass. */
    private fun scrollPastByHand(list: String) {
        compose.onNodeWithTag(list).performScrollToIndex(LAST_ROW)
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        scrollToAd(list)
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
    }

    @Test fun aCardNeverComesWhileItsPlaceIsInView() {
        show()
        // The video page's place is on the first screen here: nothing moves until the person scrolls
        fake.asked.clear()
        openVideo()
        compose.waitUntil(TIMEOUT_MS) { fake.asked == listOf("watch en") }
        compose.waitForIdle()
        assertEquals(0, count("ad-card"))
        findCard("watch-list")
        compose.onNodeWithTag("ad-card").assertIsDisplayed()
        // The next video within five minutes has its ad from the start, without asking for ads again
        openVideo(otherVideo)
        scrollToAd("watch-list")
        compose.onNodeWithTag("ad-card").assertIsDisplayed()
        assertEquals(listOf("watch en"), fake.asked)
    }

    @Test fun theLinkOpensAsItCameAndIsCountedOnce() {
        show()
        findCard("home-list")
        // Only the link leaves
        assertEquals(null, compose.onNodeWithTag("ad-card").fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick))
        repeat(2) { compose.onNodeWithTag("ad-link").performClick() }
        compose.waitForIdle()
        assertEquals(List(2) { "https://dalw.example/wells?from=alummahnow" }, opened)
        assertEquals(1, fake.counted.count { it == "home en opened" })
    }

    @Test fun hideTakesTheCardAwayAndAnotherOpeningDoesNotBringItBack() {
        show()
        findCard("home-list")
        compose.onNodeWithTag("ad-menu").performClick()
        compose.onNodeWithTag("ad-hide").performClick()
        compose.waitForIdle()
        assertEquals(0, count("ad-card"))
        assertEquals(0, count("ad-room"))
        assertEquals(setOf(sampleAd().id), fake.hidden.ids)
        openVideo()
        assertNoCard("watch-list")
    }

    @Test fun reportOpensTheWebsitesPage() {
        show()
        openVideo()
        findCard("watch-list")
        compose.onNodeWithTag("ad-menu").performClick()
        compose.onNodeWithTag("ad-report").performClick()
        assertEquals(listOf("https://${BuildConfig.WEB_HOST}/en/report?type=ad&id=${sampleAd().id}&surface=watch"), opened)
        assertEquals(0, fake.counted.count { "opened" in it })
    }

    @Test fun aboutSaysWhoWhyAndWhatIsNotUsed() {
        show()
        findCard("home-list")
        compose.onNodeWithTag("ad-menu").performClick()
        compose.onNodeWithTag("ad-about").performClick()
        waitFor("ad-about-dialog")
        compose.onNodeWithText("It paid for this ad.", substring = true).assertExists()
        compose.onNodeWithText("on Android in English, from January 5 to February 4.", substring = true).assertExists()
        compose.onNodeWithText("Your account, your watch history, your searches and your location.", substring = true).assertExists()
        compose.onNodeWithTag("ad-about-report").performClick()
        assertTrue(opened.single().contains("/en/report?type=ad&id="))
        assertEquals(0, count("ad-about-dialog"))
    }

    /** "Ad from …" is said first, then the words, and the picture after them. Targets are large enough. */
    @Test fun talkBackHearsTheLabelFirst() {
        show()
        findCard("home-list")
        val label = compose.onNodeWithTag("ad-label").fetchSemanticsNode().config
        assertTrue(label[SemanticsProperties.ContentDescription].single().startsWith("Ad from "))
        assertEquals(true, compose.onNodeWithTag("ad-card").fetchSemanticsNode().config[SemanticsProperties.IsTraversalGroup])
        assertEquals(1f, compose.onNodeWithTag("ad-picture").fetchSemanticsNode().config[SemanticsProperties.TraversalIndex])
        compose.onNodeWithTag("ad-link").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("ad-menu").assertTouchHeightIsEqualTo(48.dp)
    }

    @Test fun noAdsInABuildWithoutThem() {
        show(hasAds = false)
        assertNoCard("home-list")
    }

    @Test fun noAdsWhenTheSwitchIsOffOrThePersonIsAMember() {
        fake.feature = false
        show()
        assertNoCard("home-list")
        openVideo()
        assertNoCard("watch-list")
        assertEquals(emptyList<String>(), fake.asked)
    }

    @Test fun noAdsForAnAccountWithoutAToken() {
        fake.viewer = AdViewer.Account("u-1")
        fake.token = null
        show()
        assertNoCard("home-list")
        assertEquals(emptyList<String?>(), fake.askedWithToken)
        assertEquals(emptyList<String>(), fake.asked)
    }

    @Test fun noAdsOffline() {
        fake.isOnline = false
        show()
        assertNoCard("home-list")
        assertEquals(emptyList<String>(), fake.asked)
    }

    @Test fun noGapWhenThereIsNoAd() {
        fake.list = emptyList()
        show()
        assertNoCard("home-list")
        openVideo()
        assertNoCard("watch-list")
    }

    @Test fun noAdBesideAVideoThatMayNotHaveOne() {
        show(videosAllow = false)
        fake.asked.clear()
        openVideo()
        assertNoCard("watch-list")
        assertEquals(emptyList<String>(), fake.asked)
    }

    @Test fun noOtherScreenAsks() {
        show()
        fake.asked.clear()
        fake.askedWithToken.clear()
        val others = listOf(
            Routes.search(), Routes.EXPLORE, Routes.shorts(), Routes.ALL_SHORTS, Routes.LIVE_LIST, Routes.YOU,
            Routes.SUBSCRIPTIONS, Routes.channel("ch-1"), Routes.playlist("p-1"), Routes.PRIVACY
        )
        for (route in others) {
            links.tryEmit(route)
            compose.waitForIdle()
            assertEquals(route, 0, count("ad-card"))
        }
        assertEquals(emptyList<String>(), fake.asked)
        assertEquals(emptyList<String?>(), fake.askedWithToken)
    }

    @Test fun comingBackToHomeIsAnotherOpening() {
        show()
        findCard("home-list")
        compose.mainClock.advanceTimeBy(2_000)
        openVideo()
        back()
        findCard("home-list")
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(2, fake.counted.count { it == "home en shown" })
    }

    /** An answer that waited longer than five minutes for its place is asked for again. */
    @Test fun anOldAnswerIsNotShown() {
        fake.gate = CompletableDeferred()
        show()
        fake.gate?.complete(Unit)
        compose.waitForIdle()
        assertEquals(0, count("ad-card"))
        fake.list = listOf(sampleAd(id = "adc_new"))
        fake.clock = OwnAds.FRESH_MS
        findCard("home-list")
        assertEquals(listOf("home en", "home en"), fake.asked)
        compose.onNodeWithTag("ad-menu").performClick()
        compose.onNodeWithTag("ad-hide").performClick()
        assertEquals(setOf("adc_new"), fake.hidden.ids)
    }

    /** In its place below the screen, but never drawn: too old at that moment, so asked for again. */
    @Test fun anAnswerThatGrewOldBeforeItWasDrawnIsNotDrawn() {
        fake.gate = CompletableDeferred()
        show()
        compose.onNodeWithTag("home-list").performScrollToIndex(LAST_ROW)
        fake.gate?.complete(Unit)
        compose.waitForIdle()
        fake.list = listOf(sampleAd(id = "adc_new"))
        fake.clock = OwnAds.FRESH_MS
        scrollToAd("home-list")
        compose.waitForIdle()
        assertEquals(0, count("ad-card"))
        assertEquals(listOf("home en", "home en"), fake.asked)
        findCard("home-list")
    }

    @Test fun anAdThatEndedBeforeItWasDrawnIsNotDrawn() {
        fake.gate = CompletableDeferred()
        show()
        compose.onNodeWithTag("home-list").performScrollToIndex(LAST_ROW)
        fake.gate?.complete(Unit)
        compose.waitForIdle()
        fake.now = sampleAd().endsAt
        scrollToAd("home-list")
        compose.waitForIdle()
        assertNoCard("home-list")
    }

    @Test fun aCardOnceDrawnStays() {
        show()
        findCard("home-list")
        fake.clock = OwnAds.FRESH_MS * 3
        scrollPast("home-list")
        scrollToAd("home-list")
        compose.onNodeWithTag("ad-card").assertIsDisplayed()
        assertEquals(listOf("home en"), fake.asked)
    }

    /** TalkBack goes on with what stands after the card, inside the page. */
    @Test fun hideMovesTalkBackToThePage() {
        val manager = compose.activity.getSystemService(AccessibilityManager::class.java)
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(true)
        show()
        findCard("home-list")
        compose.onNodeWithTag("ad-menu").performClick()
        compose.onNodeWithTag("ad-hide").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue(hasTalkBackFocus("Popular"))
    }

    @Test fun backInTheAppReadsAgainWhetherThePersonGetsAds() {
        show()
        findCard("home-list")
        fake.feature = false
        leaveAndComeBack()
        compose.waitUntil(TIMEOUT_MS) { count("ad-card") == 0 }
        // The room stays while it is looked at, and closes once it is out of view
        assertEquals(1, count("ad-room"))
        assertNoCard("home-list")
    }

    @Test fun backInTheAppAfterFiveMinutesIsAnotherOpening() {
        show()
        findCard("home-list")
        fake.asked.clear()
        fake.clock = OwnAds.FRESH_MS
        leaveAndComeBack()
        compose.waitUntil(TIMEOUT_MS) { fake.asked == listOf("home en") }
        assertEquals(0, count("ad-card") + count("ad-room"))
        findCard("home-list")
    }

    private fun hasTalkBackFocus(text: String): Boolean {
        val node = compose.onNodeWithText(text).fetchSemanticsNode()
        val provider = (node.root as ViewRootForTest).view.accessibilityNodeProvider
        return provider.createAccessibilityNodeInfo(node.id)?.isAccessibilityFocused == true
    }

    private fun leaveAndComeBack() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L

        /** Both pages have more rows than this here, and the ad's place is before it. */
        const val LAST_ROW = 6
    }
}
