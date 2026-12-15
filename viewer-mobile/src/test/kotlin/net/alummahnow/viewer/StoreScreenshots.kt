package net.alummahnow.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.home.HomeScreen
import net.alummahnow.feature.live.LiveListScreen
import net.alummahnow.feature.live.LiveListUiState
import net.alummahnow.feature.live.LiveRail
import net.alummahnow.feature.live.LiveWatchScreen
import net.alummahnow.feature.live.LiveWatchUiState
import net.alummahnow.feature.watch.WatchScreen
import net.alummahnow.feature.watch.WatchUiState
import net.alummahnow.fixtures.PausedPlayer
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Viewer store screenshots (phone, 7" and 10" tablets; en + ar) from the real screens with [StoreCatalog]'s fixtures:
 * title-card thumbnails, and a loaded player paused partway in (its poster, play button and seek bar) instead of a
 * connecting loader. Best first, dark and light mixed: Play shows the first ones in the listing.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class StoreScreenshots {
    @Before fun enabled() = StoreShots.assumeEnabled()

    private fun home(arabic: Boolean): @Composable () -> Unit = {
        val live = StoreCatalog.liveStreams(arabic)
        HomeScreen(
            StoreCatalog.home(arabic),
            onVideoClick = {},
            onRetry = {},
            onOpenSettings = {},
            liveRail = { width -> LiveRail(live, onOpen = {}, onSeeAll = {}, cardWidth = width) },
            hasLive = true
        )
    }

    private fun watch(state: WatchUiState.Content, positionMs: Long): @Composable () -> Unit = {
        val video = state.video
        val player = remember { PausedPlayer(video.id, (video.summary.durationSeconds ?: 0) * MS_PER_S, positionMs) }
        WatchScreen(state, player = player, isFullscreen = false, isInPictureInPicture = false, onToggleFullscreen = {
        }, onVideoClick = {}, onRetry = {})
    }

    private fun liveWithChat(arabic: Boolean): @Composable () -> Unit = {
        val content = StoreCatalog.liveWithChat(arabic)
        val player = remember { PausedPlayer(content.stream.id, LIVE_WINDOW_MS, LIVE_POSITION_MS) }
        LiveWatchScreen(
            LiveWatchUiState.Content(content),
            player = player,
            isFullscreen = false,
            isInPictureInPicture = false,
            onToggleFullscreen = {},
            onReturnToLive = {},
            onRetry = {}
        )
    }

    private fun liveList(arabic: Boolean): @Composable () -> Unit = {
        LiveListScreen(LiveListUiState.Content(StoreCatalog.liveList(arabic)), onOpen = {}, onEvent = {}, onRetry = {})
    }

    private fun set(locale: StoreLocale, device: StoreDevice) {
        val arabic = locale == StoreLocale.AR
        val shots = listOf(
            Triple("home", ThemeMode.DARK, home(arabic)),
            Triple("watch", ThemeMode.DARK, watch(StoreCatalog.watchKahf(arabic), StoreCatalog.KAHF_POSITION_MS)),
            Triple("live-chat", ThemeMode.DARK, liveWithChat(arabic)),
            Triple("watch", ThemeMode.LIGHT, watch(StoreCatalog.watchLanterns(arabic), StoreCatalog.LANTERNS_POSITION_MS)),
            Triple("live", ThemeMode.LIGHT, liveList(arabic)),
            Triple("home", ThemeMode.LIGHT, home(arabic))
        )
        shots.forEachIndexed { i, (name, mode, content) ->
            StoreShots.shoot("%02d-%s-%s".format(i + 1, name, mode.name.lowercase()), locale, device, mode) {
                WithFixtureImages(content)
            }
        }
    }

    @Test fun phoneEn() = set(StoreLocale.EN, StoreDevice.PHONE)

    @Test fun phoneAr() = set(StoreLocale.AR, StoreDevice.PHONE)

    @Test fun tablet7En() = set(StoreLocale.EN, StoreDevice.TABLET_7)

    @Test fun tablet7Ar() = set(StoreLocale.AR, StoreDevice.TABLET_7)

    @Test fun tablet10En() = set(StoreLocale.EN, StoreDevice.TABLET_10)

    @Test fun tablet10Ar() = set(StoreLocale.AR, StoreDevice.TABLET_10)

    private companion object {
        const val MS_PER_S = 1_000L

        /** The live stream's seekable window and where the player is in it: on air for 42 minutes. */
        const val LIVE_WINDOW_MS = 3_600_000L
        const val LIVE_POSITION_MS = 2_538_000L
    }
}
