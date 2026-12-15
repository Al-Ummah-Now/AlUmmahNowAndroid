package net.alummahnow.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.alummahnow.core.bridge.studio.AttentionReason
import net.alummahnow.core.bridge.studio.ContentCounts
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.VideoFilters
import net.alummahnow.core.bridge.studio.VisibilityFilter
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.content.ContentActions
import net.alummahnow.feature.studio.content.ContentScreen
import net.alummahnow.feature.studio.content.ContentUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Studio Videos' one filter bar (docs/studio/VIDEO-FILTERS.md) on a phone and a tablet, en/ar × dark/light: nothing set
 * (All), three set (a status and two filters), the phone's Filters sheet, the tablet's Filter menu, and Needs attention
 * with each row's reasons.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class VideoFilterShotsTest {
    @get:Rule val compose = createComposeRule()

    private val noop = ContentActions(
        onStatus = {}, onQuery = {}, onPickSuggestion = {}, onToggle = {}, onSelectAll = {}, onClearSelection = {}, onEdit = {},
        onBulkEdit = {}, onDelete = {}, onRestore = {}, onDeleteForever = {}, onRetry = {}, onLoadMore = {},
        canOpenReason = { _, _ -> true }
    )

    private val counts = ContentCounts(
        published = 9,
        scheduled = 1,
        drafts = 2,
        processing = 1,
        failed = 1,
        notApproved = 1,
        needsAttention = 3,
        duplicates = 2,
        all = 14
    )

    private val all =
        ContentUiState(
            videos = libraryVideos,
            loading = false,
            softDelete = true,
            counts = counts,
            reviewTabs = setOf(ContentStatus.NOT_APPROVED)
        )

    private val threeSet = all.copy(
        status = ContentStatus.PUBLISHED,
        filters = VideoFilters(visibility = VisibilityFilter.PUBLIC, hasDuplicates = true),
        videos = libraryVideos.take(2).map { it.copy(attention = listOf(AttentionReason.DUPLICATE), duplicateGroupId = "g1") }
    )

    private val attention = all.copy(
        status = ContentStatus.NEEDS_ATTENTION,
        videos = listOf(
            libraryVideos[0].copy(attention = listOf(AttentionReason.CAPTION_FAILED, AttentionReason.DUPLICATE), duplicateGroupId = "g1"),
            libraryVideos[1].copy(status = ContentStatus.FAILED, attention = listOf(AttentionReason.FAILED)),
            libraryVideos[2].copy(
                isDraft = true,
                status = ContentStatus.DRAFTS,
                attention = listOf(AttentionReason.PLACEHOLDER_TITLE, AttentionReason.MISSING_THUMBNAIL)
            )
        )
    )

    private fun shoot(name: String, lang: Lang, mode: ThemeMode, device: Device, state: ContentUiState, tap: List<String> = emptyList()) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-${device.qualifier}")
        android.provider.Settings.Global.putFloat(
            RuntimeEnvironment.getApplication().contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            0f
        )
        compose.setContent {
            AunTheme(mode = mode) {
                WithFixtureImages {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { ContentScreen(state, noop) }
                }
            }
        }
        tap.forEach {
            compose.onNode(hasTestTag(it)).performClick()
            compose.waitForIdle()
        }
        compose.waitForIdle()
        val file = "src/test/screenshots/${name}_${lang.name.lowercase()}_${mode.name.lowercase()}_${device.name.lowercase()}.png"
        captureScreenRoboImage(file)
    }

    @Test fun noFiltersEnDarkPhone() = shoot("filters_none", Lang.EN, ThemeMode.DARK, Device.PHONE, all)

    @Test fun noFiltersEnLightPhone() = shoot("filters_none", Lang.EN, ThemeMode.LIGHT, Device.PHONE, all)

    @Test fun noFiltersArDarkPhone() = shoot("filters_none", Lang.AR, ThemeMode.DARK, Device.PHONE, all)

    @Test fun noFiltersArLightPhone() = shoot("filters_none", Lang.AR, ThemeMode.LIGHT, Device.PHONE, all)

    @Test fun noFiltersEnDarkTablet() = shoot("filters_none", Lang.EN, ThemeMode.DARK, Device.TABLET, all)

    @Test fun noFiltersEnLightTablet() = shoot("filters_none", Lang.EN, ThemeMode.LIGHT, Device.TABLET, all)

    @Test fun noFiltersArDarkTablet() = shoot("filters_none", Lang.AR, ThemeMode.DARK, Device.TABLET, all)

    @Test fun noFiltersArLightTablet() = shoot("filters_none", Lang.AR, ThemeMode.LIGHT, Device.TABLET, all)

    @Test fun threeSetEnDarkPhone() = shoot("filters_three", Lang.EN, ThemeMode.DARK, Device.PHONE, threeSet)

    @Test fun threeSetEnLightPhone() = shoot("filters_three", Lang.EN, ThemeMode.LIGHT, Device.PHONE, threeSet)

    @Test fun threeSetArDarkPhone() = shoot("filters_three", Lang.AR, ThemeMode.DARK, Device.PHONE, threeSet)

    @Test fun threeSetArLightPhone() = shoot("filters_three", Lang.AR, ThemeMode.LIGHT, Device.PHONE, threeSet)

    @Test fun threeSetEnDarkTablet() = shoot("filters_three", Lang.EN, ThemeMode.DARK, Device.TABLET, threeSet)

    @Test fun threeSetEnLightTablet() = shoot("filters_three", Lang.EN, ThemeMode.LIGHT, Device.TABLET, threeSet)

    @Test fun threeSetArDarkTablet() = shoot("filters_three", Lang.AR, ThemeMode.DARK, Device.TABLET, threeSet)

    @Test fun threeSetArLightTablet() = shoot("filters_three", Lang.AR, ThemeMode.LIGHT, Device.TABLET, threeSet)

    @Test fun sheetEnDarkPhone() = shoot("filters_sheet", Lang.EN, ThemeMode.DARK, Device.PHONE, threeSet, tap = listOf("filters-button"))

    @Test fun sheetEnLightPhone() = shoot("filters_sheet", Lang.EN, ThemeMode.LIGHT, Device.PHONE, threeSet, tap = listOf("filters-button"))

    @Test fun sheetArDarkPhone() = shoot("filters_sheet", Lang.AR, ThemeMode.DARK, Device.PHONE, threeSet, tap = listOf("filters-button"))

    @Test fun sheetArLightPhone() = shoot("filters_sheet", Lang.AR, ThemeMode.LIGHT, Device.PHONE, threeSet, tap = listOf("filters-button"))

    @Test fun menuEnDarkTablet() = shoot(
        "filters_menu",
        Lang.EN,
        ThemeMode.DARK,
        Device.TABLET,
        all,
        tap = listOf("filter-menu", "filter-group-visibility")
    )

    @Test fun menuEnLightTablet() = shoot(
        "filters_menu",
        Lang.EN,
        ThemeMode.LIGHT,
        Device.TABLET,
        all,
        tap = listOf("filter-menu", "filter-group-visibility")
    )

    @Test fun menuArDarkTablet() = shoot(
        "filters_menu",
        Lang.AR,
        ThemeMode.DARK,
        Device.TABLET,
        all,
        tap = listOf("filter-menu", "filter-group-visibility")
    )

    @Test fun menuArLightTablet() = shoot(
        "filters_menu",
        Lang.AR,
        ThemeMode.LIGHT,
        Device.TABLET,
        all,
        tap = listOf("filter-menu", "filter-group-visibility")
    )

    @Test fun attentionEnDarkPhone() = shoot("filters_attention", Lang.EN, ThemeMode.DARK, Device.PHONE, attention)

    @Test fun attentionEnLightPhone() = shoot("filters_attention", Lang.EN, ThemeMode.LIGHT, Device.PHONE, attention)

    @Test fun attentionArDarkPhone() = shoot("filters_attention", Lang.AR, ThemeMode.DARK, Device.PHONE, attention)

    @Test fun attentionArLightPhone() = shoot("filters_attention", Lang.AR, ThemeMode.LIGHT, Device.PHONE, attention)

    @Test fun attentionEnDarkTablet() = shoot("filters_attention", Lang.EN, ThemeMode.DARK, Device.TABLET, attention)

    @Test fun attentionEnLightTablet() = shoot("filters_attention", Lang.EN, ThemeMode.LIGHT, Device.TABLET, attention)

    @Test fun attentionArDarkTablet() = shoot("filters_attention", Lang.AR, ThemeMode.DARK, Device.TABLET, attention)

    @Test fun attentionArLightTablet() = shoot("filters_attention", Lang.AR, ThemeMode.LIGHT, Device.TABLET, attention)
}
