package net.alummahnow.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.MutableStateFlow
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.duplicates.DemoDuplicatesRepository
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.core.DeviceSignInPrompt
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.viewer.DiscoveryFixture
import net.alummahnow.viewer.SubscriptionServer
import net.alummahnow.viewer.WithFixtureImages
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Subscriptions and All subscriptions on a TV, with a remote, over the server's real answers. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvSubscriptionsTest {
    /** A TV is never in touch mode, where a button cannot have the focus */
    @get:Rule(order = 0)
    val remote = object : ExternalResource() {
        override fun before() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the remote opens a channel of the row and Back returns to it`() {
        val server = open()
        compose.onNodeWithText("Back").assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithTag("subscription-row-heading").assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        val history = hasTestTag("subscription-channel") and hasContentDescription("Islamic history", substring = true)
        compose.onNode(history).assertIsFocused()
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { server.calls.any { SubscriptionServer.VISITS in it && "history" in it } }
        back()
        wait(history and isFocused())
    }

    @Test
    fun `All subscriptions - a card, its channel, and back to the same card`() {
        open()
        openAll()
        val card = hasTestTag("subscription-open") and hasContentDescription("Friday reminders", substring = true)
        compose.onNodeWithTag("subscriptions-grid").performScrollToNode(card)
        compose.onNode(card).requestFocus()
        press(Key.DirectionCenter)
        wait(hasText("Recitations and reflections from the Quran."))
        back()
        wait(card and isFocused())
        back()
        wait(hasTestTag("subscription-row"))
    }

    @Test
    fun `the remote reaches the view, and the button beside a channel`() {
        open()
        openAll()
        compose.onNodeWithTag("subscriptions-view-grid").requestFocus()
        press(Key.DirectionRight)
        compose.onNodeWithTag("subscriptions-view-list").assertIsFocused()
        press(Key.DirectionCenter)
        wait(hasTestTag("subscriptions-list"))
        compose.onAllNodesWithTag("subscription-open")[0].requestFocus()
        press(Key.DirectionRight)
        compose.onAllNodesWithTag("subscription-unsubscribe")[0].assertIsFocused()
    }

    @Test
    fun `after an unsubscribe the focus is on Undo, and then on the channel that is back`() {
        open()
        openAll()
        unsubscribeSecond()
        wait(hasTestTag("subscriptions-undo-button") and isFocused())
        press(Key.DirectionCenter)
        wait(hasTestTag("subscription-open") and hasContentDescription("Islamic history", substring = true) and isFocused())
    }

    @Test
    fun `without Undo the focus goes to the channel in its place`() {
        open()
        openAll()
        unsubscribeSecond()
        wait(hasTestTag("subscriptions-undo-button") and isFocused())
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        wait(hasTestTag("subscription-open") and hasContentDescription("The weekly circle", substring = true) and isFocused())
    }

    @Test
    fun `no subscriptions and a failed row are said, not left out`() {
        open(SubscriptionServer(emptyList(), videos = false))
        wait(hasText("You are not subscribed to any channel yet"))
    }

    @Test fun frameRowEnglish() = frame("row", StoreLocale.EN) { focus("subscription-channel") }

    @Test fun frameRowArabic() = frame("row", StoreLocale.AR) { focus("subscription-channel") }

    @Test fun frameRowEnglishLight() = frame("row", StoreLocale.EN, ThemeMode.LIGHT) { focus("subscription-channel") }

    @Test fun frameFailed() = frame("row_failed", StoreLocale.EN, server = failed()) { focus("subscription-row-retry") }

    @Test fun frameNone() = frame("none", StoreLocale.AR, server = SubscriptionServer(emptyList(), videos = false)) {
        focus("subscriptions-none-action")
    }

    @Test fun frameGrid1() = frame("grid_1", StoreLocale.EN, server = SubscriptionServer(SubscriptionServer.seven.take(1))) { grid() }

    @Test fun frameGridEnglish() = frame("grid_7", StoreLocale.EN) { grid() }

    @Test fun frameGridArabic() = frame("grid_7", StoreLocale.AR) { grid() }

    @Test fun frameGridEnglishLight() = frame("grid_7", StoreLocale.EN, ThemeMode.LIGHT) { grid() }

    @Test fun frameGridMany() = frame("grid_40", StoreLocale.EN, server = SubscriptionServer(SubscriptionServer.many(40))) { grid() }

    @Test fun frameGridManyArabic() = frame("grid_40", StoreLocale.AR, server = SubscriptionServer(SubscriptionServer.many(40))) { grid() }

    @Test fun frameListEnglish() = frame("list_7", StoreLocale.EN) { list() }

    @Test fun frameListArabic() = frame("list_7", StoreLocale.AR) { list() }

    @Test fun frameConfirm() = frame("confirm", StoreLocale.EN) {
        openAll()
        askSecond()
    }

    @Test fun frameUndo() = frame("undo", StoreLocale.EN) {
        openAll()
        unsubscribeSecond()
        wait(hasTestTag("subscriptions-undo-button") and isFocused())
    }

    @Test fun frameUndoArabic() = frame("undo", StoreLocale.AR) {
        openAll()
        unsubscribeSecond(next = Key.DirectionLeft)
        wait(hasTestTag("subscriptions-undo-button") and isFocused())
    }

    private fun failed() = SubscriptionServer(SubscriptionServer.seven).apply { down += SubscriptionServer.MENU }

    private fun grid() {
        openAll()
        compose.onAllNodesWithTag("subscription-open")[0].requestFocus()
    }

    private fun list() {
        openAll()
        compose.onNodeWithTag("subscriptions-view-list").performClick()
        compose.onAllNodesWithTag("subscription-open")[1].requestFocus()
    }

    private fun focus(tag: String) {
        wait(hasTestTag(tag))
        compose.onAllNodesWithTag(tag)[0].requestFocus()
    }

    private fun frame(
        name: String,
        locale: StoreLocale,
        mode: ThemeMode = ThemeMode.DARK,
        server: SubscriptionServer = SubscriptionServer(SubscriptionServer.seven),
        prepare: () -> Unit
    ) {
        open(server, locale, mode)
        prepare()
        // The videos below the row have an answer of their own
        compose.waitUntil(10_000) { compose.onAllNodes(loading).fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        val file = "tv_subscriptions_${name}_${locale.name.lowercase()}_${mode.name.lowercase()}.png"
        // A dialog is a window of its own over the app's
        val roots = compose.onAllNodes(SemanticsMatcher("root") { it.isRoot })
        roots[roots.fetchSemanticsNodes().lastIndex].captureRoboImage("src/test/screenshots/$file")
    }

    private fun open(
        server: SubscriptionServer = SubscriptionServer(SubscriptionServer.seven),
        locale: StoreLocale = StoreLocale.EN,
        mode: ThemeMode = ThemeMode.DARK
    ): SubscriptionServer {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        compose.setContent {
            WithFixtureImages { TvApp(mode = mode, catalog = Channels, account = SubscriberFixture(server)) }
        }
        compose.onNodeWithText(if (locale == StoreLocale.AR) "الاشتراكات" else "Subscriptions").performClick()
        compose.waitForIdle()
        if (server.down.isEmpty() && server.count > 0) wait(hasTestTag("subscription-channel"))
        return server
    }

    private fun openAll() {
        compose.onNodeWithTag("subscription-row-heading").performClick()
        wait(hasTestTag("subscription-open"))
    }

    /** With the remote: the button comes into view with the focus, and the dialog begins on Cancel */
    private fun askSecond() {
        compose.onAllNodesWithTag("subscription-unsubscribe")[1].requestFocus()
        press(Key.DirectionCenter)
        wait(hasTestTag("confirm-cancel") and isFocused())
    }

    private fun unsubscribeSecond(next: Key = Key.DirectionRight) {
        askSecond()
        compose.onNodeWithTag("confirm-cancel").performKeyInput { pressKey(next) }
        wait(hasTestTag("confirm-ok") and isFocused())
        compose.onNodeWithTag("confirm-ok").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun wait(matcher: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private val loading = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

    private object Channels : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
        override suspend fun publicChannel(id: String, byHandle: Boolean) = DiscoveryFixture.channel(id)
    }
}

private class SubscriberFixture(private val server: SubscriptionServer) : TvViewerAccount {
    override val active = MutableStateFlow<StudioAccount?>(
        StudioAccount("fixture", "Salma", email = null, avatarUrl = null, activeChannelId = null, needsReauth = false)
    )

    override suspend fun begin(): DeviceSignInPrompt = error("unexpected sign-in")

    override suspend fun complete(prompt: DeviceSignInPrompt) = Unit

    override suspend fun signOut(userId: String) {
        active.value = null
    }

    override fun open(userId: String) = TvAccountContent(
        viewer = server.repository(),
        duplicates = DemoDuplicatesRepository(),
        features = { UserFeatures.NONE }
    )
}
