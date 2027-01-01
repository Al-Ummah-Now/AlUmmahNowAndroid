package net.alummahnow.tv

import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.requestFocus
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.ExploreTrending
import net.alummahnow.core.bridge.catalog.PublicChannelPage
import net.alummahnow.core.bridge.catalog.PublicPlaylist
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.duplicates.DemoDuplicatesRepository
import net.alummahnow.core.bridge.live.HttpLiveRepository
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.core.DeviceSignInPrompt
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.shorts.ShortsStart
import net.alummahnow.fixtures.FakeViewerRepository
import net.alummahnow.fixtures.PausedPlayer
import net.alummahnow.player.ui.LEFT_ALONE_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/** A Short on a TV: from wherever it is opened it plays in the Shorts player, the remote's keys work, and Back goes back. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class TvShortsTest {
    /** A TV is never in touch mode, where a button cannot have the focus */
    @get:Rule(order = 0)
    val remote = object : ExternalResource() {
        override fun before() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val catalog = Shorts()
    private val blocks = ViewerBlockStore()

    private fun app(account: TvViewerAccount? = null) {
        language(StoreLocale.EN)
        compose.setContent {
            TvApp(catalog = catalog, live = HttpLiveRepository("https://example.test/"), account = account, blocks = blocks)
        }
        wait(hasTestTag("home-shorts-row"))
    }

    /** The player alone, with a player to look at. */
    private fun player(
        start: ShortsStart = ShortsStart(),
        locale: StoreLocale = StoreLocale.EN,
        viewer: TvCreditViewer = TvCreditViewer(),
        player: Player = Unloaded(ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build())
    ): Player {
        language(locale)
        val session = TvShortsSession(start)
        compose.setContent { AunTheme { TvShorts(catalog, session, viewer, blocks, player) } }
        return player
    }

    private fun language(locale: StoreLocale) = RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")

    /** A card is found whole, and the words in the picture's place by themselves. */
    private fun found(matcher: SemanticsMatcher) = listOf(false, true).any { isUnmerged ->
        compose.onAllNodes(matcher, useUnmergedTree = isUnmerged).fetchSemanticsNodes().isNotEmpty()
    }

    private fun wait(matcher: SemanticsMatcher) = try {
        compose.waitUntil(10_000) { found(matcher) }
    } catch (error: ComposeTimeoutException) {
        val shown = compose.onAllNodes(isRoot()).printToString(maxDepth = 40)
        throw AssertionError("no ${matcher.description} in\n$shown", error)
    }

    private fun waitForShort(title: String) = wait(hasTestTag("tv-short-title") and hasText(title))

    private fun waitForNotice(text: String) = wait(hasTestTag("tv-short-notice") and hasText(text, substring = true))

    /** In the Shorts player: the page under it keeps a focus of its own. */
    private val inPlayer = hasAnyAncestor(hasTestTag("tv-shorts"))

    private fun waitForFocus(tag: String) = wait(hasTestTag(tag) and isFocused())

    private fun press(key: Key) {
        compose.waitForIdle()
        compose.onNode(isFocused() and inPlayer).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun choose(card: SemanticsMatcher) {
        compose.onNode(card).requestFocus()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
    }

    private fun back() {
        compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun backOnThePage() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun card(title: String) = hasText(title, substring = true) and hasClickAction()

    private fun closed() = !found(hasTestTag("tv-shorts"))

    private fun card(tag: String, title: String): SemanticsMatcher {
        wait(hasTestTag(tag))
        val card = card(title) and hasAnyAncestor(hasTestTag(tag))
        compose.onNodeWithTag(tag).performScrollToNode(card)
        return card
    }

    @Test
    fun `the Shorts button plays the newest, and Back returns to the button`() {
        app()
        val button = hasText("Shorts") and hasClickAction()
        choose(button)
        waitForShort("Short 1")
        press(Key.DirectionDown)
        waitForShort("Short 2")
        back()
        assertTrue(closed())
        wait(button and isFocused())
        choose(button)
        waitForShort("Short 1")
    }

    @Test
    fun `from Home's row it goes on with the next card, and Back finds the card that was opened`() {
        app()
        val card = card("home-shorts-row", "Short 6")
        choose(card)
        waitForShort("Short 6")
        press(Key.DirectionDown)
        waitForShort("Short 7")
        back()
        assertTrue(closed())
        wait(card and isFocused())
    }

    @Test
    fun `See all has the cards, and a card opens the player`() {
        app()
        choose(hasTestTag("home-shorts-all"))
        compose.waitUntil(10_000) { !found(hasTestTag("home-shorts-row")) }
        // The list opens at its first row, not at its end
        wait(card("Short 1"))
        choose(card("Short 3"))
        waitForShort("Short 3")
        back()
        wait(card("Short 3") and isFocused())
        // And Back from the list is on See all again
        backOnThePage()
        waitForFocus("home-shorts-all")
    }

    @Test
    fun `a list that does not say it is a Short opens the Shorts player all the same`() {
        app()
        choose(card("Unmarked"))
        waitForShort("Unmarked")
        back()
        wait(card("Unmarked") and isFocused())
    }

    @Test
    fun `a Short whose first reading failed opens the Shorts player on Try again`() {
        catalog.away += "unmarked"
        app()
        choose(card("Unmarked"))
        val retry = hasText(compose.activity.getString(R.string.tv_retry_video)) and hasClickAction()
        wait(retry)
        assertTrue(closed())
        catalog.away -= "unmarked"
        choose(retry)
        waitForShort("Unmarked")
        press(Key.DirectionDown)
        waitForShort("Short 1")
        back()
        assertTrue(closed())
        wait(hasTestTag("home-shorts-row"))
    }

    @Test
    fun `a normal video opens its own player`() {
        app()
        choose(card("Long lesson"))
        compose.waitUntil(10_000) { !found(hasTestTag("home-shorts-row")) }
        assertTrue(closed())
    }

    @Test
    fun `a channel's Shorts come first, then everyone's from the newest`() {
        player(ShortsStart("c1", channelId = "nur"))
        waitForShort("Channel 1")
        press(Key.DirectionDown)
        waitForShort("Channel 2")
        press(Key.DirectionDown)
        waitForShort("Short 1")
    }

    @Test
    fun `a playlist's Shorts come first`() {
        player(ShortsStart("c1", listId = "list"))
        waitForShort("Channel 1")
        press(Key.DirectionDown)
        waitForShort("Channel 2")
        press(Key.DirectionDown)
        waitForShort("Short 1")
    }

    @Test
    fun `on the picture down is next, up is before, and select pauses and plays`() {
        val player = player()
        waitForShort("Short 1")
        waitForFocus("tv-short")
        assertTrue(player.playWhenReady)
        assertEquals(Player.REPEAT_MODE_ONE, player.repeatMode)
        press(Key.DirectionUp)
        waitForShort("Short 1")
        press(Key.DirectionDown)
        waitForShort("Short 2")
        assertEquals("s2", player.currentMediaItem?.mediaId)
        press(Key.DirectionUp)
        waitForShort("Short 1")
        press(Key.DirectionCenter)
        assertFalse(player.playWhenReady)
        press(Key.DirectionCenter)
        assertTrue(player.playWhenReady)
        press(Key.MediaPlayPause)
        assertFalse(player.playWhenReady)
        press(Key.MediaNext)
        waitForShort("Short 2")
        assertTrue(player.playWhenReady)
    }

    @Test
    fun `two presses before the first is drawn go two Shorts on`() {
        player()
        waitForShort("Short 1")
        compose.waitUntil(10_000) { catalog.pagesRead > 0 }
        compose.runOnIdle {
            val next = picture().config[SemanticsActions.CustomActions].first { it.label == "Next Short" }
            next.action()
            next.action()
        }
        waitForShort("Short 3")
    }

    private fun picture() = compose.onNodeWithTag("tv-short").fetchSemanticsNode()

    @Test
    fun `after an hour without a press the Short stops, and select goes on`() {
        val player = player()
        waitForShort("Short 1")
        waitForFocus("tv-short")
        val almost = LEFT_ALONE_MS - 60_000
        compose.mainClock.advanceTimeBy(almost, ignoreFrameDuration = true)
        assertTrue(player.playWhenReady)
        press(Key.DirectionRight)
        compose.mainClock.advanceTimeBy(almost, ignoreFrameDuration = true)
        assertTrue("a press starts the hour again", player.playWhenReady)
        compose.mainClock.advanceTimeBy(120_000, ignoreFrameDuration = true)
        assertFalse("the screen saver can come", player.playWhenReady)
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        assertTrue(player.playWhenReady)
    }

    @Test
    fun `an address that ended is asked for again once`() {
        val player = PausedPlayer("none", 40_000, videoSize = VideoSize(1080, 1920), plays = true)
        player(player = player)
        waitForShort("Short 1")
        compose.runOnIdle { player.fail() }
        compose.waitUntil(10_000) { catalog.videosRead.count { it == "s1" } == 2 }
        waitForShort("Short 1")
        assertFalse(found(hasTestTag("tv-short-notice")))
        compose.runOnIdle { player.fail() }
        waitForNotice("This Short did not load")
        assertEquals(2, catalog.videosRead.count { it == "s1" })
    }

    @Test
    fun `the Short after one that failed has its own new address`() {
        val player = PausedPlayer("none", 40_000, videoSize = VideoSize(1080, 1920), plays = true)
        player(player = player)
        waitForShort("Short 1")
        compose.runOnIdle { player.fail() }
        compose.waitUntil(10_000) { catalog.videosRead.count { it == "s1" } == 2 }
        waitForShort("Short 1")
        compose.runOnIdle { player.fail() }
        waitForNotice("This Short did not load")
        press(Key.DirectionDown)
        waitForShort("Short 2")
        compose.waitForIdle()
        assertEquals("the first one's error is not its own", 1, catalog.videosRead.count { it == "s2" })
        compose.runOnIdle { player.fail() }
        compose.waitUntil(10_000) { catalog.videosRead.count { it == "s2" } == 2 }
        waitForShort("Short 2")
        assertFalse(found(hasTestTag("tv-short-notice")))
    }

    /** As the phone's player: it takes the sound from other apps, and gives it up when another one takes it. */
    @Test
    fun `the TV's players ask for the sound`() {
        val player = tvExoPlayer(compose.activity)
        assertEquals(C.USAGE_MEDIA, player.audioAttributes.usage)
        assertEquals(C.AUDIO_CONTENT_TYPE_SPEECH, player.audioAttributes.contentType)
        val sound = shadowOf(compose.activity.getSystemService(AudioManager::class.java))
        player.setMediaItem(MediaItem.fromUri("https://example.test/a.m3u8"))
        player.prepare()
        player.play()
        compose.waitUntil(10_000) { sound.lastAudioFocusRequest != null }
        player.release()
    }

    @Test
    fun `right leads to the buttons and left back to the picture`() = buttons(StoreLocale.EN, Key.DirectionRight, Key.DirectionLeft)

    @Test
    fun `in Arabic left leads to the buttons and right back to the picture`() =
        buttons(StoreLocale.AR, Key.DirectionLeft, Key.DirectionRight)

    private fun buttons(locale: StoreLocale, toButtons: Key, toPicture: Key) {
        player(locale = locale, viewer = TvCreditViewer(FakeViewerRepository(), "u-salma"))
        waitForShort("Short 1")
        press(toPicture)
        waitForFocus("tv-short")
        press(toButtons)
        waitForFocus("tv-short-like")
        press(Key.DirectionDown)
        waitForFocus("tv-short-subscribe")
        press(Key.DirectionDown)
        waitForFocus("tv-short-more")
        // More is the last one: nothing under it takes the focus, and the Short stays
        press(Key.DirectionDown)
        waitForFocus("tv-short-more")
        press(Key.DirectionUp)
        waitForFocus("tv-short-subscribe")
        press(toPicture)
        waitForFocus("tv-short")
        waitForShort("Short 1")
    }

    @Test
    fun `at the end of the list the last Short stays`() {
        player(ShortsStart("s10"))
        waitForShort("Short 10")
        press(Key.DirectionDown)
        waitForShort("Short 10")
        press(Key.DirectionDown)
        waitForShort("Short 10")
    }

    @Test
    fun `down before the next ones are read goes to them when they come`() {
        catalog.holds = CompletableDeferred()
        player(ShortsStart("s3"))
        waitForShort("Short 3")
        press(Key.DirectionDown)
        assertFalse(found(hasTestTag("tv-short-title")))
        catalog.holds?.complete(Unit)
        waitForShort("Short 4")
    }

    @Test
    fun `a Short that does not load says so, select tries again, and the keys go on working`() {
        catalog.away += "s2"
        player()
        waitForShort("Short 1")
        press(Key.DirectionDown)
        waitForNotice("This Short did not load")
        press(Key.DirectionDown)
        waitForShort("Short 3")
        press(Key.DirectionUp)
        waitForNotice("This Short did not load")
        catalog.away -= "s2"
        press(Key.DirectionCenter)
        waitForShort("Short 2")
        waitForFocus("tv-short")
    }

    @Test
    fun `five pages of blocked channels stop the search, and down goes on with it`() {
        blocks.blockChannel("blocked", "Blocked")
        catalog.blockedPages = 7
        player()
        waitForNotice("Nothing new yet")
        val asked = catalog.pagesRead
        press(Key.DirectionDown)
        waitForShort("Short 1")
        assertTrue(catalog.pagesRead > asked)
    }

    @Test
    fun `More has only what applies, and Back returns to its button`() {
        app()
        choose(hasText("Shorts") and hasClickAction())
        waitForShort("Short 1")
        openMore()
        waitForFocus("tv-short-report")
        assertTrue(found(hasTestTag("tv-short-block")))
        // A guest has no lists, and this Short no captions and one quality
        listOf("captions", "save", "quality").forEach { assertFalse(it, found(hasTestTag("tv-short-$it"))) }
        back()
        assertFalse(found(hasTestTag("tv-short-panel")))
        waitForFocus("tv-short-more")
        assertFalse(closed())
    }

    private fun openMore() {
        press(Key.DirectionRight)
        while (!found(hasTestTag("tv-short-more") and isFocused())) press(Key.DirectionDown)
        press(Key.DirectionCenter)
        wait(hasTestTag("tv-short-panel"))
    }

    @Test
    fun `a guest's report shows the website's address`() {
        player()
        waitForShort("Short 1")
        openMore()
        waitForFocus("tv-short-report")
        press(Key.DirectionCenter)
        wait(hasTestTag("tv-report-address") and hasText("${BuildConfig.WEB_HOST}/en/report"))
    }

    @Test
    fun `an account reports with a reason, and saves`() {
        val own = FakeViewerRepository()
        player(viewer = TvCreditViewer(own, "u-salma"))
        waitForShort("Short 1")
        openMore()
        waitForFocus("tv-short-report")
        press(Key.DirectionCenter)
        waitForFocus("tv-report-child_safety")
        press(Key.DirectionCenter)
        waitForFocus("tv-short-more")
        compose.waitUntil(10_000) { "report:video:s1" in own.calls }
        compose.waitUntil(10_000) { ShadowToast.getTextOfLatestToast().orEmpty().startsWith("Thank you for your report.") }
        openMore()
        waitForFocus("tv-short-report")
        while (!found(hasTestTag("tv-short-save") and isFocused())) press(Key.DirectionDown)
        press(Key.DirectionCenter)
        wait(hasTestTag("tv-save-p2"))
        choose(hasTestTag("tv-save-p2"))
        compose.waitUntil(10_000) { "playlist:p2:true" in own.calls }
    }

    @Test
    fun `a guest blocks a channel, the next Short plays, and Settings brings it back`() {
        app()
        choose(hasText("Shorts") and hasClickAction())
        waitForShort("Short 1")
        openMore()
        waitForFocus("tv-short-report")
        press(Key.DirectionDown)
        waitForFocus("tv-short-block")
        press(Key.DirectionCenter)
        waitForFocus("tv-short-block-confirm")
        press(Key.DirectionCenter)
        // Every odd one is of the channel that is blocked now
        waitForShort("Short 2")
        waitForFocus("tv-short")
        press(Key.DirectionDown)
        waitForShort("Short 4")
        back()
        compose.waitUntil(10_000) { !found(card("Short 1") and hasAnyAncestor(hasTestTag("home-shorts-row"))) }
        choose(hasText("Settings") and hasClickAction())
        wait(card("Blocked channels"))
        choose(card("Blocked channels"))
        wait(card("Unblock"))
        choose(card("Unblock"))
        wait(hasText("No blocked channels."))
        assertTrue(blocks.entries.value.isEmpty())
        wait(hasText("Back") and isFocused())
        backOnThePage()
        wait(card("Blocked channels"))
    }

    @Test
    fun `an answer that comes after the player was closed does nothing`() {
        app()
        assertClosedForGood(card("home-shorts-row", "Short 6"))
    }

    /** The video itself was to say whether it is a Short. */
    @Test
    fun `nor does one that was to choose the player`() {
        app()
        assertClosedForGood(card("Unmarked"))
    }

    private fun assertClosedForGood(card: SemanticsMatcher) {
        val answer = CompletableDeferred<Unit>()
        catalog.late = answer
        val asked = catalog.videosRead.size
        choose(card)
        wait(isDialog())
        assertTrue("it is asked for", catalog.videosRead.size > asked)
        back()
        answer.complete(Unit)
        compose.waitForIdle()
        assertTrue(closed())
        assertFalse(found(hasTestTag("tv-short-title")))
        wait(card and isFocused())
    }

    @Test
    fun `a guest who likes is taken to sign in, and Back finds the Short`() {
        toSignIn(Guest())
        back()
        waitForShort("Short 2")
        waitForFocus("tv-short")
    }

    @Test
    fun `signing in leads back to the Short, and the like is the account's`() {
        val guest = Guest()
        toSignIn(guest)
        compose.runOnIdle { guest.active.value = StudioAccount("u-salma", "Salma", null, null, null, needsReauth = false) }
        waitForShort("Short 2")
        waitForFocus("tv-short")
        press(Key.DirectionRight)
        waitForFocus("tv-short-like")
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { "like:true" in guest.own.calls }
        assertTrue("s2" in guest.own.likedIds)
    }

    private fun toSignIn(guest: Guest) {
        app(guest)
        choose(hasText("Shorts") and hasClickAction())
        waitForShort("Short 1")
        press(Key.DirectionDown)
        waitForShort("Short 2")
        press(Key.DirectionRight)
        waitForFocus("tv-short-like")
        press(Key.DirectionCenter)
        wait(hasText("Sign in"))
        compose.waitUntil(10_000) { closed() }
    }

    @Test
    fun `the picture is named by its title for a screen reader`() {
        player()
        waitForShort("Short 1")
        wait(hasTestTag("tv-short") and hasContentDescription("Short 1"))
    }

    /** It never asks the network for the video. */
    private class Unloaded(player: Player) : ForwardingPlayer(player) {
        override fun prepare() = Unit
    }

    /** Signing in has no answer of its own; the account is there once [active] is set, as after the real one. */
    private class Guest : TvViewerAccount {
        val own = FakeViewerRepository()
        override val active = MutableStateFlow<StudioAccount?>(null)
        override suspend fun begin(): DeviceSignInPrompt = awaitCancellation()
        override suspend fun complete(prompt: DeviceSignInPrompt) = Unit
        override suspend fun signOut(userId: String) = Unit
        override fun open(userId: String) =
            TvAccountContent(own, DemoDuplicatesRepository(), features = { UserFeatures.NONE })
    }

    /** Ten public Shorts in pages of eight, the odd ones of one channel; a channel and a playlist with two of their own. */
    private class Shorts : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        val away = mutableSetOf<String>()
        var holds: CompletableDeferred<Unit>? = null

        /** Holds the next answer for a video. */
        var late: CompletableDeferred<Unit>? = null
        val videosRead = mutableListOf<String>()
        var blockedPages = 0
        var pagesRead = 0

        private fun summary(id: String, title: String, channel: String, isShort: Boolean = true) = VideoSummary(
            id = id,
            title = LocalizedText.of(title),
            thumbnailUrl = null,
            durationSeconds = 40,
            views = 5,
            channelId = channel,
            channelName = "Channel $channel",
            publishedAt = null,
            category = null,
            isShortFormat = isShort
        )

        private val all = (1..10).map { summary("s$it", "Short $it", if (it % 2 == 1) "odd" else "even") }
        private val own = (1..2).map { summary("c$it", "Channel $it", "nur") }
        private val unmarked = summary("unmarked", "Unmarked", "even")
        private val normal = summary("normal", "Long lesson", "even", isShort = false)

        override suspend fun rankedHomeRails(language: String) =
            listOf(Rail(RailKind.TRENDING, listOf(unmarked.copy(isShortFormat = false), normal)))

        override suspend fun newestVideos(cursor: String?) = VideoFeedPage(emptyList())

        override suspend fun exploreTrending(language: String?) = ExploreTrending(emptyList(), null)

        override suspend fun publicShorts(after: String?): VideoFeedPage {
            pagesRead++
            if (after != null && !after.startsWith("blocked")) holds?.await()
            val page = if (after == null) 0 else after.removePrefix("blocked").toIntOrNull()
            if (page != null && page < blockedPages) {
                return VideoFeedPage(listOf(summary("b$page", "Blocked", "blocked")), "blocked${page + 1}")
            }
            val rest = all.drop(all.indexOfFirst { it.id == after } + 1).take(8)
            return VideoFeedPage(rest, rest.lastOrNull()?.id?.takeUnless { it == all.last().id })
        }

        override suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?) =
            PublicChannelPage(own.map { DiscoveryEntity(it.id, title = it.title.fallback, channelId = "nur", isShort = true) })

        override suspend fun publicPlaylist(id: String) = PublicPlaylist(DiscoveryEntity(id, title = "List"), own + normal)

        override suspend fun video(id: String): VideoDetail {
            videosRead += id
            late.also { late = null }?.await()
            if (id in away) throw CoreError.NotFound(id)
            val summary = (all + own + unmarked + normal).first { it.id == id }
            return VideoDetail(
                summary = summary,
                description = LocalizedText.of(""),
                playUrl = "https://example.test/$id.m3u8?read=${videosRead.size}",
                availableResolutions = emptyList(),
                chapters = emptyList(),
                subtitles = emptyList(),
                likes = 12,
                tags = emptyList(),
                isLive = false,
                isReady = true,
                isShort = summary.isShortFormat
            )
        }
    }
}
