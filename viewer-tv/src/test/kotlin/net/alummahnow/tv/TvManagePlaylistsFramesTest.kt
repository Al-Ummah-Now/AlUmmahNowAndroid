package net.alummahnow.tv

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.MutableStateFlow
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.duplicates.DemoDuplicatesRepository
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.core.bridge.studio.core.DeviceSignInPrompt
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.fixtures.FakeViewerRepository
import net.alummahnow.viewer.WithFixtureImages
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvManagePlaylistsFramesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun englishLight() = capture(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun englishDark() = capture(StoreLocale.EN, ThemeMode.DARK)

    @Test fun arabicLight() = capture(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun arabicDark() = capture(StoreLocale.AR, ThemeMode.DARK)

    /** A list of the person's own mixes every kind of video: wide cards, not the tall ones of a page of Shorts. */
    @Test fun `watch later shows wide cards`() {
        RuntimeEnvironment.setQualifiers("${StoreLocale.EN.qualifier}-${StoreDevice.TV.qualifiers}")
        val resources = RuntimeEnvironment.getApplication().resources
        compose.setContent {
            TvApp(catalog = TemporaryCatalogRepository("https://example.test/"), account = TvPlaylistAccountFixture(arabic = false))
        }
        compose.onNodeWithText(resources.getString(ViewerR.string.viewer_manage_playlists)).performClick()
        compose.onNodeWithText(resources.getString(ViewerR.string.viewer_watch_later)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(VIDEO_CARD_TAG).fetchSemanticsNodes().isNotEmpty() }
        val card = compose.onAllNodesWithTag(VIDEO_CARD_TAG)[0].fetchSemanticsNode().size
        assertTrue("$card", card.width > card.height)
    }

    private fun capture(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val resources = RuntimeEnvironment.getApplication().resources
        val account = TvPlaylistAccountFixture(locale == StoreLocale.AR)
        compose.setContent {
            WithFixtureImages { TvApp(mode = mode, catalog = TemporaryCatalogRepository("https://example.test/"), account = account) }
        }
        compose.onNodeWithText(resources.getString(ViewerR.string.viewer_manage_playlists)).performClick()
        compose.onNodeWithText(resources.getString(ViewerR.string.discovery_back)).assertIsFocused().performKeyInput {
            pressKey(Key.DirectionDown)
        }
        compose.onNodeWithText(resources.getString(ViewerR.string.viewer_watch_later)).assertIsFocused()
        compose.onRoot().captureRoboImage(
            "src/test/screenshots/tv_manage_playlists_${locale.name.lowercase()}_${mode.name.lowercase()}.png"
        )
    }
}

private class TvPlaylistAccountFixture(private val arabic: Boolean) : TvViewerAccount {
    override val active = MutableStateFlow<StudioAccount?>(
        StudioAccount(
            "fixture",
            if (arabic) "سلمى" else "Salma",
            email = null,
            avatarUrl = null,
            activeChannelId = null,
            needsReauth = false
        )
    )

    override suspend fun begin(): DeviceSignInPrompt = error("unexpected sign-in")

    override suspend fun complete(prompt: DeviceSignInPrompt) = Unit

    override suspend fun signOut(userId: String) {
        active.value = null
    }

    // The same account as the phone's Manage playlists frames: one source of the lists, their sizes and covers.
    override fun open(userId: String): TvAccountContent = TvAccountContent(
        viewer = FakeViewerRepository(arabic),
        duplicates = DemoDuplicatesRepository(),
        features = { UserFeatures(setOf(UserFeatures.DUPLICATES)) }
    )
}
