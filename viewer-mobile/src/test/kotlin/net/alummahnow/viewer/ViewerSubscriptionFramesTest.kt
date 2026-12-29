package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.subscriptions.ChannelView
import net.alummahnow.feature.viewer.subscriptions.ChannelViewStore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Subscriptions (the channels above the videos) and All subscriptions (the channels as cards and as rows). */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerSubscriptionFramesTest(
    private val look: ViewerEngagementFramesTest.Look,
    private val device: DiscoveryFrameDevice,
    private val frame: Frame
) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    enum class Frame(
        val all: Boolean = true,
        val list: Boolean = false,
        val channels: Int = 7,
        val videos: Boolean = true,
        val down: String? = null,
        val silent: String? = null
    ) {
        FEED(all = false),
        ROW_FAILED(all = false, down = SubscriptionServer.MENU),
        ROW_LOADING(all = false, silent = SubscriptionServer.MENU),
        NO_VIDEOS(all = false, videos = false),
        NO_SUBSCRIPTIONS(all = false, channels = 0, videos = false),
        GRID_1(channels = 1),
        LIST_1(channels = 1, list = true),
        GRID_7,
        LIST_7(list = true),
        GRID_40(channels = 40),
        LIST_40(channels = 40, list = true),
        GRID_LOADING(silent = SubscriptionServer.LIST),
        LIST_LOADING(silent = SubscriptionServer.LIST, list = true),
        FAILED(down = SubscriptionServer.LIST),
        NONE_FOUND,
        UNDO
    }

    @Test
    fun capture() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        val server = SubscriptionServer(SubscriptionServer.many(frame.channels.coerceAtLeast(7)).take(frame.channels), frame.videos).apply {
            frame.down?.let { down += it }
            frame.silent?.let { silent += it }
        }
        // The view is chosen on an earlier visit: there is no switch while the channels are read
        if (frame.list && frame.silent != null) ChannelViewStore(compose.activity).choose(ChannelView.List)
        compose.setContent {
            AunTheme(mode = look.mode) {
                DiscoveryFrameShell(
                    BrandCatalog(look.ar),
                    if (frame.all) Routes.ALL_SUBSCRIPTIONS else Routes.SUBSCRIPTIONS,
                    look.ar,
                    server.repository()
                )
            }
        }
        // Loading never settles: its placeholders are the frame
        if (frame.all && frame.silent == null) wait("subscription-item", "subscriptions-failed")
        if (frame.list && frame.silent == null) {
            wait("subscriptions-view-list")
            compose.onNodeWithTag("subscriptions-view-list").performClick()
        }
        reach()
        // The videos below the row have an answer of their own
        if (!frame.all) compose.waitUntil(10_000) { compose.onAllNodes(loading).fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        val name = if (frame == Frame.FEED) "" else "_${frame.name.lowercase()}"
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_subscriptions${name}_${look.file}_${device.name.lowercase()}.png")
    }

    /** The taps and the waiting that bring the page to this frame */
    private fun reach() {
        when (frame) {
            Frame.FEED -> {
                wait("subscription-channel")
                val title = if (look.ar) "تلاوة سورة الكهف" else "Surat Al-Kahf recitation"
                compose.waitUntil(10_000) { compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty() }
            }
            Frame.ROW_FAILED -> wait("subscription-row-retry")
            Frame.ROW_LOADING -> wait("subscription-row-loading")
            Frame.NO_VIDEOS -> wait("subscription-channel")
            Frame.NO_SUBSCRIPTIONS -> wait("subscriptions-none")
            Frame.NONE_FOUND -> {
                compose.onNodeWithTag("subscriptions-search").performTextInput(if (look.ar) "ظظظ" else "zzz")
                wait("subscriptions-no-match")
            }
            Frame.UNDO -> {
                compose.onAllNodesWithTag("subscription-unsubscribe")[1].performClick()
                wait("confirm-ok")
                compose.onNodeWithTag("confirm-ok").performClick()
                wait("subscriptions-undo")
            }
            else -> Unit
        }
    }

    private val loading = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

    private fun wait(vararg tags: String) = compose.waitUntil(10_000) {
        tags.any { compose.onAllNodes(hasTestTag(it)).fetchSemanticsNodes().isNotEmpty() }
    }

    companion object {
        private val dark = listOf(ViewerEngagementFramesTest.Look.EN_DARK, ViewerEngagementFramesTest.Look.AR_DARK)

        /** The feed in every look; the page's views dark on every device and light on a phone; the rest dark on a phone. */
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}_{2}")
        fun params(): List<Array<Any>> = Frame.entries.flatMap { frame ->
            ViewerEngagementFramesTest.Look.entries.flatMap { look ->
                DiscoveryFrameDevice.entries.filter { device ->
                    when (frame) {
                        Frame.FEED -> true
                        Frame.GRID_7, Frame.LIST_7 -> look in dark || device == DiscoveryFrameDevice.PHONE
                        Frame.GRID_40, Frame.LIST_40 -> look in dark && device != DiscoveryFrameDevice.FOLDABLE
                        else -> look in dark && device == DiscoveryFrameDevice.PHONE
                    }
                }.map { arrayOf(look, it, frame) }
            }
        }
    }
}
