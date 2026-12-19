package net.alummahnow.studio

import android.provider.Settings
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review frames of Suggested playlists (AUN-PLAYLIST-SUGGEST) from the real Studio shell (header, tabs, Content's
 * sub-tabs), walked through like a creator would. Off unless `-PaunReviewShotsDir=<abs dir>`; frames land in
 * `<dir>/<lang>-<device>-<mode>/NN-name.png`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class PlaylistSuggestReviewShots {
    @get:Rule val compose = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private val dir = System.getProperty("aun.reviewShotsDir").orEmpty()

    private enum class Device(val qualifiers: String) {
        PHONE("w411dp-h891dp-port-xxhdpi"),
        TABLET("w1280dp-h800dp-land-xhdpi")
    }

    @Test fun enPhoneDark() = walk("en", Device.PHONE, ThemeMode.DARK)

    @Test fun arPhoneDark() = walk("ar", Device.PHONE, ThemeMode.DARK)

    @Test fun enTabletDark() = walk("en", Device.TABLET, ThemeMode.DARK)

    @Test fun arTabletDark() = walk("ar", Device.TABLET, ThemeMode.DARK)

    @Test fun enPhoneLight() = walk("en", Device.PHONE, ThemeMode.LIGHT)

    @Test fun arPhoneLight() = walk("ar", Device.PHONE, ThemeMode.LIGHT)

    @Suppress("LongMethod") // One linear walk through the screens, frame by frame.
    private fun walk(lang: String, device: Device, mode: ThemeMode) {
        assumeTrue("review frames are written with -PaunReviewShotsDir=<dir>", dir.isNotEmpty())
        val arabic = lang == "ar"
        RuntimeEnvironment.setQualifiers("$lang-${if (arabic) "ldrtl" else "ldltr"}-${device.qualifiers}")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val out = File(dir, "$lang-${device.name.lowercase()}-${mode.name.lowercase()}").apply { mkdirs() }
        var n = 0
        fun shot(name: String) {
            compose.waitForIdle()
            n++
            compose.onRoot().captureRoboImage(
                File(out, "%02d-%s.png".format(n, name)).path,
                roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record)
            )
        }

        val suggestions = DemoPlaylistSuggestRepository.defaultSuggestions(arabicNames = arabic)
        val suggest = DemoPlaylistSuggestRepository(
            initial = suggestions,
            lastScannedAt = Instant.now().minus(Duration.ofHours(2)).toString()
        )
        val channel =
            StudioChannel("c1", "Noor Studio", mapOf("ar" to "استوديو نور"), handle = "noorstudio", isMain = true, role = ChannelRole.OWNER)
        val videos = suggestions.flatMap { it.members }.distinctBy { it.id }.map { m ->
            StudioVideo(
                id = m.id,
                title = m.preview.title,
                durationSeconds = m.preview.durationSeconds,
                isPublic = m.visibility.name == "PUBLIC",
                isDraft = m.isDraft,
                titleLocalized = buildMap {
                    m.preview.titleEn?.let { put("en", it) }
                    m.preview.titleAr?.let { put("ar", it) }
                }
            )
        }
        val repo = FakeStudioRepository(channel).apply {
            hideDashboard = true
            featuresResult = UserFeatures(setOf(UserFeatures.PLAYLIST_SUGGESTIONS, UserFeatures.STUDIO_DUPLICATES))
            this.videos = videos
            playlistsResult = listOf(
                StudioPlaylist(
                    DemoPlaylistSuggestRepository.EXISTING_PLAYLIST_ID,
                    "Weekend picks",
                    true,
                    mapOf(
                        "ar" to "مختارات نهاية الأسبوع"
                    )
                ),
                StudioPlaylist("p-khutbah", "Friday khutbahs", true, mapOf("ar" to "خطب الجمعة"))
            )
        }
        val container = FakeContainer(File(tmp.root, "studio"), FakeSession("u1"), mapOf("u1" to repo)).also { it.suggest = suggest }
        compose.setContent {
            AunTheme(mode = mode) {
                StudioApp(container = container, redirects = emptyFlow(), openInBrowser = { true })
            }
        }
        fun waitFor(tag: String) = compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
        fun list(): SemanticsNodeInteraction = compose.onNodeWithTag("suggest-list")
        val fiqh = DemoPlaylistSuggestRepository.FIQH_ID

        waitFor("content-section-playlists")
        compose.onNodeWithTag("content-section-playlists").performClick()
        waitFor("suggested-banner")
        shot("playlists-banner")

        compose.onNodeWithTag("suggested-banner").performClick()
        waitFor("suggestion-$fiqh")
        shot("suggested")
        list().performScrollToNode(hasTestTag("suggestion-${DemoPlaylistSuggestRepository.ADHKAR_ID}"))
        shot("suggested-end")

        list().performScrollToNode(hasTestTag("suggest-review-$fiqh"))
        compose.onNodeWithTag("suggest-review-$fiqh").performClick()
        waitFor("suggest-create")
        list().performScrollToNode(hasTestTag("member-fiqh-6"))
        compose.onNodeWithTag("member-fiqh-6").performClick()
        list().performScrollToNode(hasTestTag("suggest-title-en"))
        shot("review-names")
        list().performScrollToNode(hasTestTag("member-fiqh-3"))
        shot("review-videos")
        list().performScrollToNode(hasTestTag("member-fiqh-11"))
        shot("review-badges")
        list().performScrollToNode(hasTestTag("suggest-create"))
        shot("review-create")

        compose.onNodeWithTag("suggest-create").performClick()
        waitFor("suggest-created")
        list().performScrollToNode(hasTestTag("suggest-created"))
        shot("created")

        list().performScrollToNode(hasTestTag("suggest-filter-dismissed"))
        compose.onNodeWithTag("suggest-filter-dismissed").performClick()
        waitFor("suggestion-${DemoPlaylistSuggestRepository.DISMISSED_ID}")
        shot("not-now")
        compose.onNodeWithTag("suggest-filter-open").performClick()
        waitFor("suggestion-${DemoPlaylistSuggestRepository.RAMADAN_ID}")

        compose.onNodeWithTag("suggest-back").performClick()
        val add = "studio-playlist-add-videos-${DemoPlaylistSuggestRepository.EXISTING_PLAYLIST_ID}"
        waitFor(add)
        // The landing skips the dashboard; the picker then reads the channel's videos.
        repo.hideDashboard = false
        compose.onNodeWithTag(add).performClick()
        waitFor("picker-suggested")
        compose.onNodeWithTag("picker-suggested-fiqh-5").performClick()
        compose.onNodeWithTag("picker-suggested-fiqh-6").performClick()
        shot("picker")
        compose.onNodeWithTag("picker-list").performScrollToNode(hasTestTag("picker-video-fiqh-3"))
        shot("picker-your-videos")
        compose.onNodeWithTag("picker-add").performClick()
        waitFor("playlists-added-notice")
        shot("picker-added")
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
    }
}
