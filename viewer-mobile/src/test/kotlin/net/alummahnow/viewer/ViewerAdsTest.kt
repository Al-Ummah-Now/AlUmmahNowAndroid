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
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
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
import net.alummahnow.viewer.ads.endThatFits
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
    private val session = FakeAccountSession()
    private var inPip by mutableStateOf(false)
    private var hasFocus by mutableStateOf(true)
    private val video get() = BrandChannel.patience.id
    private val otherVideo get() = BrandChannel.khutbah.id

    @Before fun setUp() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xhdpi")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun tablet() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w1024dp-h640dp-land-xhdpi")
        compose.activityRule.scenario.recreate()
    }

    private fun show(hasAds: Boolean = true, videosAllow: Boolean = true) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val base = SignInContainer(context, session)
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
                        ViewerNavHost(container, inPip, links, {}, {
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
        // The video page's place is on the first screen here, and nobody waits for an answer that is not about them
        fake.featureGate = CompletableDeferred()
        show()
        openVideo()
        assertEquals(1, count("comments-entry"))
        fake.featureGate?.complete(Unit)
        compose.waitUntil(TIMEOUT_MS) { "watch en" in fake.asked }
        fake.asked.clear()
        compose.waitForIdle()
        assertEquals(0, count("ad-card"))
        findCard("watch-list")
        compose.onNodeWithTag("ad-card").assertIsDisplayed()
        // The next video within five minutes has its ad from the start, without asking for ads again
        openVideo(otherVideo)
        scrollToAd("watch-list")
        compose.onNodeWithTag("ad-card").assertIsDisplayed()
        assertEquals(emptyList<String>(), fake.asked)
    }

    /** The first video of a visit has its card as it opens, without scrolling: a fast answer comes with the rest. */
    private fun fastAnswer() {
        show()
        fake.gate = CompletableDeferred()
        holdVideo()
        fake.gate?.complete(Unit)
        frames()
        assertEquals(1, videoCards())
        // On the wide page the comments then stand below the screen
        if (count("comments-entry") == 0) compose.onNodeWithTag("watch-list").performScrollToKey("below")
        frames()
        assertEquals(1, count("comments-entry"))
        assertTrue(top("comments-entry") > top("ad-card"))
    }

    /** After a second the page goes on without it, and a late card moves nothing. */
    private fun slowAnswer() {
        show()
        fake.gate = CompletableDeferred()
        holdVideo()
        compose.mainClock.advanceTimeBy(1_100)
        frames()
        assertEquals(1, count("comments-entry"))
        val before = top("comments-entry")
        fake.gate?.complete(Unit)
        frames()
        assertEquals(0, videoCards())
        assertEquals(before, top("comments-entry"))
    }

    /** No ad: the rest comes with that answer, not after the second. */
    private fun noAnswer() {
        fake.list = emptyList()
        show()
        fake.gate = CompletableDeferred()
        holdVideo()
        fake.gate?.complete(Unit)
        frames()
        assertEquals(0, videoCards())
        assertEquals(1, count("comments-entry"))
    }

    /** Opens the video with the clock in hand, up to where only what stands below the ad's place is missing. */
    private fun holdVideo() {
        compose.mainClock.autoAdvance = false
        links.tryEmit(Routes.watch(video))
        repeat(MAX_FRAMES) { if (count("watch-list") == 0) frames(1) }
        frames()
        assertEquals(1, count("watch-list"))
        assertEquals(0, count("comments-entry"))
        assertEquals(0, videoCards())
    }

    private fun frames(number: Int = 5) = repeat(number) {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    /** Not the one of Home, which is still on its way out. */
    private fun onVideoPage(tag: String) = hasTestTag(tag) and hasAnyAncestor(hasTestTag("watch-list"))

    private fun videoCards() = compose.onAllNodes(onVideoPage("ad-card")).fetchSemanticsNodes().size

    private fun top(tag: String) = compose.onNode(onVideoPage(tag)).fetchSemanticsNode().boundsInRoot.top

    @Test fun firstVideoFastAnswerPhone() = fastAnswer()

    @Test fun firstVideoSlowAnswerPhone() {
        slowAnswer()
        compose.mainClock.autoAdvance = true
        findCard("watch-list")
    }

    @Test fun firstVideoNoAnswerPhone() = noAnswer()

    @Test fun firstVideoFastAnswerTablet() {
        tablet()
        fastAnswer()
    }

    @Test fun firstVideoSlowAnswerTablet() {
        tablet()
        slowAnswer()
    }

    @Test fun firstVideoNoAnswerTablet() {
        tablet()
        noAnswer()
    }

    /** Not for a member, and not beside a video without ads. */
    @Test fun nobodyElseWaits() {
        fake.feature = false
        show()
        compose.mainClock.autoAdvance = false
        for (id in listOf(video, BrandChannel.kahf.id)) {
            links.tryEmit(Routes.watch(id))
            repeat(MAX_FRAMES) { if (count("watch-list") == 0) frames(1) }
            // The first frame with the page has all of it
            assertEquals(1, count("comments-entry"))
            fake.feature = true
            fake.gate = CompletableDeferred()
            compose.mainClock.autoAdvance = true
            back()
            compose.mainClock.autoAdvance = false
        }
    }

    /** A domain too long for two lines loses its front, never its end. TalkBack says all of it. */
    private fun longDomain(fontScale: Float) {
        val domain = "a-very-long-name-of-a-trust-that-digs-wells-in-many-villages.dalw-water-trust.example"
        RuntimeEnvironment.setFontScale(fontScale)
        compose.activityRule.scenario.recreate()
        fake.list = listOf(sampleAd().copy(linkDomain = domain))
        show()
        findCard("home-list")
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(
            "Open",
            substring = true,
            useUnmergedTree = true
        ).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(layouts)
        }
        val layout = layouts.single()
        val end = layout.layoutInput.text.text.substringAfter("…\u2060").trimEnd('\u2069')
        assertTrue(end.endsWith("trust.example") && domain.endsWith(end) && end != domain)
        assertEquals(2, layout.lineCount)
        // The "…" stands with what it cuts, not alone at the end of the line before
        assertEquals(
            layout.getLineForOffset(layout.layoutInput.text.text.indexOf("…")),
            layout.getLineForOffset(layout.layoutInput.text.text.indexOf(end))
        )
        assertEquals(false, layout.hasVisualOverflow)
        compose.onNodeWithContentDescription(domain, substring = true, useUnmergedTree = true).assertExists()
    }

    @Test fun aLongDomainKeepsItsEnd() = longDomain(fontScale = 1f)

    @Test fun aLongDomainKeepsItsEndInLargeText() = longDomain(fontScale = 2f)

    @Test fun onlyWhatDoesNotFitIsCut() {
        assertEquals("dalw.example", endThatFits("dalw.example") { it.length <= 12 })
        assertEquals("…\u2060w.example", endThatFits("dalw.example") { it.length <= 11 })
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

    /** Once drawn it stays until the page is left: the same card, counted once. */
    @Test fun aDrawnCardStaysHoweverLongTheAppWasLeft() {
        show()
        findCard("home-list")
        compose.mainClock.advanceTimeBy(2_000)
        fake.asked.clear()
        fake.list = listOf(sampleAd(id = "adc_new"))
        fake.clock = OwnAds.FRESH_MS * 3
        leaveAndComeBack()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithTag("ad-card").assertIsDisplayed()
        assertEquals(emptyList<String>(), fake.asked)
        assertEquals(listOf("home en shown"), fake.counted)
        compose.onNodeWithTag("ad-menu").performClick()
        compose.onNodeWithTag("ad-hide").performClick()
        assertEquals(setOf(sampleAd().id), fake.hidden.ids)
    }

    /** What was answered before the app was left is not used after it, by any page. */
    @Test fun leavingTheAppForgetsTheAnswers() {
        show()
        openVideo()
        back()
        leaveAndComeBack()
        fake.asked.clear()
        fake.gate = CompletableDeferred()
        openVideo(otherVideo)
        assertEquals(0, videoCards())
        assertEquals(listOf("watch en"), fake.asked)
    }

    /** Asked before the app was left, answered after it: the person may have become a member in between. */
    @Test fun aCheckFromBeforeTheAppWasLeftIsNotUsed() {
        fake.featureGate = CompletableDeferred()
        show()
        val before = fake.featureGate
        fake.featureGate = null
        fake.feature = false
        leaveAndComeBack()
        fake.feature = true
        before?.complete(Unit)
        compose.waitForIdle()
        assertEquals(2, fake.askedWithToken.size)
        assertEquals(emptyList<String>(), fake.asked)
        assertNoCard("home-list")
    }

    /** A card taken away by a "no" is not in the next page's memory either. */
    @Test fun aNoEndsTheAdsOfLaterPages() {
        show()
        openVideo()
        fake.feature = false
        back()
        compose.waitForIdle()
        fake.featureGate = CompletableDeferred()
        openVideo(otherVideo)
        assertEquals(0, videoCards())
        assertEquals(1, count("comments-entry"))
    }

    @Test fun whoGetsNoAdsIsNotAskedAboutOnEveryPage() {
        fake.feature = false
        show()
        openVideo()
        openVideo(otherVideo)
        back()
        assertEquals(1, fake.askedWithToken.size)
    }

    @Test fun aVideoWithoutAdsAsksNothing() {
        show()
        fake.askedWithToken.clear()
        openVideo(BrandChannel.kahf.id)
        assertEquals(emptyList<String?>(), fake.askedWithToken)
    }

    /** Signed in and out again: the same guest, but not the same answer. */
    @Test fun signingInOrOutForgetsTheNo() {
        fake.feature = false
        show()
        fake.feature = true
        session.sign(FakeAccountSession.SALMA)
        compose.waitForIdle()
        openVideo()
        compose.waitUntil(TIMEOUT_MS) { "watch en" in fake.asked }
    }

    /** The server said a moment ago that there is no ad for this place: the comments do not wait for another answer. */
    @Test fun nothingWaitsAfterAnEmptyAnswer() {
        fake.list = emptyList()
        show()
        openVideo()
        back()
        fake.gate = CompletableDeferred()
        compose.mainClock.autoAdvance = false
        links.tryEmit(Routes.watch(otherVideo))
        repeat(MAX_FRAMES) { if (count("watch-list") == 0) frames(1) }
        frames()
        assertEquals(1, count("watch-list"))
        assertEquals(1, count("comments-entry"))
    }

    /** Only the player is there in picture-in-picture: asked when the page is back, and the card comes with it. */
    @Test fun nothingIsAskedInPictureInPicture() {
        show()
        fake.asked.clear()
        fake.askedWithToken.clear()
        inPip = true
        links.tryEmit(Routes.watch(video))
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEquals(emptyList<String?>(), fake.askedWithToken)
        assertEquals(emptyList<String>(), fake.asked)
        inPip = false
        waitFor("watch-list")
        compose.waitForIdle()
        assertEquals(listOf("watch en"), fake.asked)
        assertEquals(1, videoCards())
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
        const val MAX_FRAMES = 120
    }
}
