package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.PublicPlaylist
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.fixtures.BrandChannel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Review frames for the signed-in Home and a public playlist on a 360dp phone, a foldable and a tablet. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerHomePlaylistFramesTest(private val look: ViewerEngagementFramesTest.Look, private val device: DiscoveryFrameDevice) {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val kahf get() = if (look.ar) BrandChannel.kahf.ar else BrandChannel.kahf.en

    @Test
    fun home() = capture(HomeFixture(look.ar), Routes.HOME, "viewer_home")

    /** Every Short, from "See all" of Home's row. */
    @Test
    fun allShorts() {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        compose.setContent { AunTheme(mode = look.mode) { DiscoveryFrameShell(HomeFixture(look.ar), Routes.ALL_SHORTS, look.ar) } }
        val title = ChannelShortsFixture.summaries.first().title.fallback
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("all-shorts")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty() }
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer_all_shorts_${look.file}_${device.name.lowercase()}.png")
    }

    @Test
    fun publicPlaylist() = capture(PlaylistFixture(look.ar), Routes.playlist(DiscoveryFixture.playlists.first().id), "viewer_playlist")

    private fun capture(catalog: CatalogRepository, route: String, name: String) {
        RuntimeEnvironment.setQualifiers("${if (look.ar) "ar-ldrtl" else "en-ldltr"}-${device.qualifiers}")
        compose.setContent { AunTheme(mode = look.mode) { DiscoveryFrameShell(catalog, route, look.ar) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(kahf)).fetchSemanticsNodes().isNotEmpty() }
        compose.onRoot().captureRoboImage("src/test/screenshots/${name}_${look.file}_${device.name.lowercase()}.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun params(): List<Array<Any>> =
            ViewerEngagementFramesTest.Look.entries.flatMap { look -> DiscoveryFrameDevice.entries.map { arrayOf<Any>(look, it) } }
    }
}

private class HomeFixture(arabic: Boolean) : CatalogRepository by BrandCatalog(arabic) {
    override suspend fun publicShorts(after: String?) = VideoFeedPage(ChannelShortsFixture.summaries)
}

private class PlaylistFixture(private val arabic: Boolean) : CatalogRepository by BrandCatalog(arabic) {
    override suspend fun publicPlaylist(id: String): PublicPlaylist {
        // The same playlist the channel's Playlists tab shows, with the same members and so the same count.
        val videos = DiscoveryFixture.playlistVideos.getValue(id).map { BrandChannel.summary(it, arabic) }
        return PublicPlaylist(
            DiscoveryFixture.playlists.first { it.id == id }.copy(
                description = "Recitations of whole surahs, newest first.",
                descriptionLocalized = mapOf("ar" to "تلاوات لسور كاملة، الأحدث أولًا.")
            ),
            videos
        )
    }
}
