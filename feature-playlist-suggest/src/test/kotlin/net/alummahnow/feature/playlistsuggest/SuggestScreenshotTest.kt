package net.alummahnow.feature.playlistsuggest

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository
import net.alummahnow.core.bridge.playlistsuggest.SuggestJob
import net.alummahnow.core.bridge.playlistsuggest.SuggestJobStatus
import net.alummahnow.core.bridge.playlistsuggest.SuggestVisibility
import net.alummahnow.core.bridge.playlistsuggest.SuggestedVideo
import net.alummahnow.core.bridge.playlistsuggest.SuggestedVideoReason
import net.alummahnow.core.bridge.playlistsuggest.SuggestionStatus
import net.alummahnow.core.bridge.playlistsuggest.SuggestionSummary
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Suggested playlists, the review, the picker's Suggested list and the states: en (LTR) + ar (RTL), dark + light, phone + tablet. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SuggestScreenshotTest {
    private enum class Lang(val qualifier: String) { EN("en-ldltr"), AR("ar-ldrtl") }

    private enum class Device(val qualifier: String) {
        PHONE("w411dp-h891dp-port-xxhdpi"),
        TABLET("w1280dp-h800dp-land-xhdpi")
    }

    private val now = Instant.parse("2026-12-15T14:00:00Z")

    private fun suggestions(lang: Lang) = DemoPlaylistSuggestRepository.defaultSuggestions(arabicNames = lang == Lang.AR)

    private fun open(lang: Lang): List<SuggestionSummary> =
        suggestions(lang).map { it.summary }.filter { it.id != DemoPlaylistSuggestRepository.DISMISSED_ID }
            .sortedByDescending { it.memberCount }

    private fun listState(lang: Lang, review: Boolean = false): SuggestedPlaylistsUiState {
        val fiqh = suggestions(lang).first { it.summary.id == DemoPlaylistSuggestRepository.FIQH_ID }
        return SuggestedPlaylistsUiState(
            items = open(lang),
            loading = false,
            lastScannedAt = DemoPlaylistSuggestRepository.DEFAULT_LAST_SCANNED_AT,
            review = if (review) {
                SuggestionReview(
                    id = fiqh.summary.id,
                    suggestion = fiqh,
                    loading = false,
                    ticked = fiqh.members.map { it.id }.toSet() - "fiqh-6",
                    titleEn = fiqh.summary.titleEn.orEmpty(),
                    titleAr = fiqh.summary.titleAr.orEmpty(),
                    visibility = SuggestVisibility.PUBLIC
                )
            } else {
                null
            }
        ).let { s ->
            if (review) {
                s.copy(
                    items =
                    listOf(s.items.first { it.id == fiqh.summary.id }) + s.items.filter { it.id != fiqh.summary.id }
                )
            } else {
                s
            }
        }
    }

    private fun shoot(
        name: String,
        lang: Lang,
        mode: ThemeMode = ThemeMode.DARK,
        device: Device = Device.PHONE,
        content: @Composable () -> Unit
    ) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-${device.qualifier}")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val file = "src/test/screenshots/${name}_${lang.name.lowercase()}_${mode.name.lowercase()}_${device.name.lowercase()}.png"
        captureRoboImage(file) {
            AunTheme(mode = mode) {
                WithFixtureImages {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
                }
            }
        }
    }

    private val noActions = object : SuggestedPlaylistsActions {
        override fun selectStatus(status: SuggestionStatus) = Unit
        override fun retry() = Unit
        override fun loadMore() = Unit
        override fun findSuggestions() = Unit
        override fun toggleReview(id: String) = Unit
        override fun retryReview() = Unit
        override fun toggleMember(videoId: String) = Unit
        override fun setAllTicked(ticked: Boolean) = Unit
        override fun setTitleEn(text: String) = Unit
        override fun setTitleAr(text: String) = Unit
        override fun setVisibility(visibility: SuggestVisibility) = Unit
        override fun create() = Unit
        override fun notNow(summary: SuggestionSummary) = Unit
        override fun showAgain(summary: SuggestionSummary) = Unit
        override fun clearNotice() = Unit
    }

    private val noPicker = object : VideoPickerActions {
        override fun toggle(videoId: String) = Unit
        override fun add() = Unit
        override fun retry() = Unit
        override fun loadMore() = Unit
    }

    private fun screen(state: SuggestedPlaylistsUiState) =
        @Composable { SuggestedPlaylistsScreen(state, noActions, onBack = {}, onOpenPlaylist = {}, now = now) }

    @Test fun listPhone() = Lang.entries.forEach { l ->
        ThemeMode.entries.forEach { m -> shoot("pls_list", l, m, content = screen(listState(l))) }
    }

    @Test fun listTablet() = Lang.entries.forEach { l -> shoot("pls_list", l, device = Device.TABLET, content = screen(listState(l))) }

    @Test fun reviewPhone() = Lang.entries.forEach { l -> shoot("pls_review", l, content = screen(listState(l, review = true))) }

    @Test fun reviewTablet() = Lang.entries.forEach { l ->
        listOf(ThemeMode.DARK, ThemeMode.LIGHT).forEach { m ->
            shoot("pls_review", l, m, Device.TABLET, screen(listState(l, review = true)))
        }
    }

    @Test fun states() = Lang.entries.forEach { l ->
        shoot("pls_loading", l, content = screen(SuggestedPlaylistsUiState()))
        shoot("pls_empty", l, content = screen(SuggestedPlaylistsUiState(loading = false, lastScannedAt = null)))
        shoot("pls_error", l, content = screen(SuggestedPlaylistsUiState(loading = false, loadError = R.string.pls_load_failed)))
        shoot(
            "pls_scanning",
            l,
            content = screen(listState(l).copy(scanJob = SuggestJob("j1", SuggestJobStatus.RUNNING)))
        )
        shoot("pls_scan_failed", l, content = screen(listState(l).copy(scanFailed = true)))
        shoot(
            "pls_dismissed",
            l,
            content = screen(
                SuggestedPlaylistsUiState(
                    status = SuggestionStatus.DISMISSED,
                    loading = false,
                    lastScannedAt = DemoPlaylistSuggestRepository.DEFAULT_LAST_SCANNED_AT,
                    items = suggestions(l).filter {
                        it.summary.id == DemoPlaylistSuggestRepository.DISMISSED_ID
                    }.map { it.summary.copy(dismissed = true) }
                )
            )
        )
        shoot(
            "pls_created",
            l,
            content = screen(
                listState(l).copy(
                    created = CreatedNotice(
                        "pl-1",
                        if (l ==
                            Lang.AR
                        ) {
                            "فقه الطهارة"
                        } else {
                            "Fiqh of Purification"
                        }
                    )
                )
            )
        )
    }

    private fun pickerState(lang: Lang): VideoPickerUiState {
        val all = suggestions(lang)
        val fiqh = all.first { it.summary.id == DemoPlaylistSuggestRepository.FIQH_ID }.members
        val ramadan = all.first { it.summary.id == DemoPlaylistSuggestRepository.RAMADAN_ID }.members
        val suggested = fiqh.drop(4).take(3).map { SuggestedVideo(it, SuggestedVideoReason.NEXT_IN_SERIES, it.number) } +
            ramadan.take(2).map { SuggestedVideo(it, SuggestedVideoReason.RELATED, null) }
        return VideoPickerUiState(
            playlistTitle = if (lang == Lang.AR) "مختارات نهاية الأسبوع" else "Weekend picks",
            loading = false,
            existing = fiqh.take(4).map { it.id }.toSet(),
            suggested = suggested,
            videos = fiqh + ramadan,
            picked = listOf("fiqh-5")
        )
    }

    @Test fun picker() = Lang.entries.forEach { l ->
        shoot("pls_picker", l) { VideoPickerScreen(pickerState(l), noPicker, onCancel = {}) }
        shoot("pls_picker", l, ThemeMode.LIGHT) { VideoPickerScreen(pickerState(l), noPicker, onCancel = {}) }
        shoot("pls_picker", l, device = Device.TABLET) { VideoPickerScreen(pickerState(l), noPicker, onCancel = {}) }
    }

    @Test fun banner() = Lang.entries.forEach { l ->
        ThemeMode.entries.forEach { m ->
            shoot("pls_banner", l, m) { Box(Modifier.padding(16.dp)) { SuggestedBannerContent(4, onReview = {}) } }
        }
    }
}
