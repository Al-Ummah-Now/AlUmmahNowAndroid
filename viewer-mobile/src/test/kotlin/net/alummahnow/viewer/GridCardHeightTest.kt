package net.alummahnow.viewer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicPlaylist
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.viewer.discovery.PublicPlaylistScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Video cards side by side in a grid are the same height, whatever the title's length or language. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class GridCardHeightTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val titles = listOf(
        "Tafsir",
        "The migration to Madinah and the first years of the community there, part two",
        "فقه الصلاة",
        "تلاوة خاشعة من بداية سورة فاطر بصوت القارئ أحمد السيد في صلاة التراويح"
    )

    private fun check(qualifiers: String, fontScale: Float) {
        RuntimeEnvironment.setQualifiers("$qualifiers-w1200dp-h1000dp-xhdpi")
        RuntimeEnvironment.setFontScale(fontScale)
        val videos = titles.mapIndexed { i, title ->
            // The last one has no channel name and no date
            val known = i < titles.lastIndex
            VideoSummary(
                id = "v$i", title = LocalizedText.of(title), thumbnailUrl = null, durationSeconds = null, views = 0, channelId = null,
                channelName = "Channel".takeIf { known }, publishedAt = "2026-12-15T10:00:00Z".takeIf { known }, category = null
            )
        }
        val catalog = object : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
            override suspend fun publicPlaylist(id: String) = PublicPlaylist(DiscoveryEntity(id, title = "Playlist"), videos)
        }
        compose.setContent { AunTheme { PublicPlaylistScreen(catalog, "p1", onVideo = {}) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(titles[0])).fetchSemanticsNodes().isNotEmpty() }
        val cards = titles.map { compose.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode() }
        assertEquals("one row", 1, cards.map { it.positionInRoot.y }.toSet().size)
        assertEquals("card heights", 1, cards.map { it.size.height }.toSet().size)
    }

    @Test fun english() = check("en-ldltr", 1f)

    @Test fun `arabic, large text`() = check("ar-ldrtl", 1.5f)
}
