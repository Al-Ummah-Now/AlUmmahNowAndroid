package net.alummahnow.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.ReprocessOutcome
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.VideoFilters
import net.alummahnow.core.bridge.studio.VisibilityFilter
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.content.ContentActions
import net.alummahnow.feature.studio.content.ContentNotice
import net.alummahnow.feature.studio.content.ContentScreen
import net.alummahnow.feature.studio.content.ContentUiState
import net.alummahnow.feature.studio.content.ContentViewModel
import net.alummahnow.feature.studio.content.FAILURES
import net.alummahnow.feature.studio.content.failureText
import net.alummahnow.feature.studio.dashboard.DashboardScreen
import net.alummahnow.feature.studio.dashboard.DashboardSection
import net.alummahnow.feature.studio.dashboard.DashboardUiState
import net.alummahnow.fixtures.BrandChannel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dashboard counts open the videos they count, and a failed video says why and what to do next. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class DashboardLinksTest {
    @get:Rule val compose = createComposeRule()
    private val dispatcher = StandardTestDispatcher()

    @Before fun main() = Dispatchers.setMain(dispatcher)

    @After fun reset() = Dispatchers.resetMain()

    private val state = DashboardUiState.Content(
        access = null,
        counts = BrandChannel.counts.copy(inReview = 2, notApproved = 1, failed = 3),
        recent = DashboardSection.Ready(libraryVideos.take(3)),
        comments = DashboardSection.Ready(BrandChannel.comments),
        drafts = DashboardSection.Ready(listOf(BrandChannel.studioDraft)),
        scheduled = DashboardSection.Ready(listOf(BrandChannel.studioScheduled))
    )

    private val failed = listOf(
        video("f1", "Friday khutbah: patience", "خطبة الجمعة: الصبر", "half_written", "upload_again"),
        video("f2", "Seerah: the first revelation", "السيرة: نزول الوحي", "attempt_timeout", "process_again"),
        video("f3", "Morning adhkar", "أذكار الصباح", "source_changed", "contact_team")
    )

    private fun video(id: String, en: String, ar: String, reason: String, recovery: String) = StudioVideo(
        id = id,
        title = en,
        titleLocalized = mapOf("en" to en, "ar" to ar),
        status = ContentStatus.FAILED,
        createdAt = "2026-12-20T12:00:00Z",
        failureKind = "upload",
        failureRecovery = recovery,
        failureReason = reason
    )

    @Test
    fun `every count is a button to its own status`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val opened = mutableListOf<ContentStatus>()
        compose.setContent { AunTheme { DashboardScreen(state, {}, onOpenStatus = { opened += it }) } }
        val statuses = ContentStatus.entries.filter {
            it !in setOf(ContentStatus.ALL, ContentStatus.NEEDS_ATTENTION, ContentStatus.DELETED)
        }
        statuses.forEach {
            compose.onNodeWithTag("dashboard-count-${it.name.lowercase()}").performScrollTo()
                .assertHasClickAction()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assertHeightIsAtLeast(48.dp)
                .performClick()
        }
        assertEquals(statuses, opened)
        compose.onNodeWithTag("dashboard-count-failed").assertTextContains("3").assertTextContains("Failed")
        opened.clear()
        listOf("recent", "drafts", "scheduled").forEach {
            compose.onNodeWithTag("dashboard-$it-all").performScrollTo().performClick()
        }
        assertEquals(listOf(ContentStatus.ALL, ContentStatus.DRAFTS, ContentStatus.SCHEDULED), opened)
    }

    @Test
    fun `the list opens whole, before its review tab is known`() = runTest(dispatcher) {
        val repo = FakeRepository()
        val vm = ContentViewModel(repo, "c1")
        vm.setFilters(VideoFilters(visibility = VisibilityFilter.PRIVATE))
        vm.setQuery("khutbah")
        vm.showList(ContentStatus.IN_REVIEW)
        advanceUntilIdle()
        val s = vm.state.value
        assertEquals(ContentStatus.IN_REVIEW, s.status)
        assertEquals(VideoFilters(), s.filters)
        assertEquals("", s.query)
        assertEquals(ContentStatus.IN_REVIEW, repo.queries.last().status)
        assertEquals("", repo.queries.last().text)
    }

    @Test
    fun `process again sends the video and says what came of it`() = runTest(dispatcher) {
        val repo = FakeRepository().apply { videos += failed }
        val vm = ContentViewModel(repo, "c1")
        vm.showList(ContentStatus.FAILED)
        advanceUntilIdle()
        repo.reprocessOutcome = ReprocessOutcome.COOLDOWN
        vm.retry(failed[1])
        advanceUntilIdle()
        assertEquals(ContentNotice.Review(R.string.studio_failure_cooldown), vm.state.value.notice)
        repo.reprocessOutcome = ReprocessOutcome.QUEUED
        vm.retry(failed[1])
        advanceUntilIdle()
        assertEquals(ContentNotice.Review(R.string.studio_failure_queued), vm.state.value.notice)
        assertEquals(listOf("f1", "f3"), vm.state.value.videos.map { it.id })
        vm.retry(failed[0]) // its file has to be sent again
        vm.retry(failed[1].copy(failureKind = "publish"))
        advanceUntilIdle()
        assertEquals(listOf("process f2", "process f2", "publish f2"), repo.retried)
    }

    @Test
    fun `only roles that may retry are offered it, and every reason has words`() {
        val s = ContentUiState(canUpload = false, canPublish = false)
        assertNull(s.retryOffered(failed[1]))
        assertNull(s.retryOffered(failed[1].copy(failureKind = "publish")))
        assertEquals(24, FAILURES.values.toSet().size)
        assertEquals(R.string.studio_failure_unknown, failureText(failed[0].copy(failureReason = "a_reason_of_next_year")))
        assertEquals(R.string.studio_failure_publish, failureText(failed[0].copy(failureKind = "publish")))
        assertNull(failureText(failed[0].copy(status = ContentStatus.PUBLISHED)))
    }

    private val actions = ContentActions(
        onStatus = {}, onQuery = {}, onPickSuggestion = {}, onToggle = {}, onSelectAll = {}, onClearSelection = {}, onEdit = {},
        onBulkEdit = {}, onDelete = {}, onRestore = {}, onDeleteForever = {}, onRetry = {}, onLoadMore = {}, onUploadAgain = {}
    )
    private val dashboard = @Composable { DashboardScreen(state, {}, onOpenVideo = {}, onOpenStatus = {}) }
    private val list = @Composable { FailedList(failed) }
    private val empty = @Composable { FailedList(emptyList()) }

    @Composable
    private fun FailedList(videos: List<StudioVideo>) =
        ContentScreen(ContentUiState(status = ContentStatus.FAILED, videos = videos, loading = false), actions)

    @Test fun tilesEnDark() = shoot("dashboard_tiles", Lang.EN, ThemeMode.DARK, content = dashboard)

    @Test fun tilesArDark() = shoot("dashboard_tiles", Lang.AR, ThemeMode.DARK, content = dashboard)

    @Test fun tilesArLight() = shoot("dashboard_tiles", Lang.AR, ThemeMode.LIGHT, content = dashboard)

    @Test fun tilesTabletEnDark() = shoot("dashboard_tiles", Lang.EN, ThemeMode.DARK, Device.TABLET, dashboard)

    @Test fun failedEnDark() = shoot("failed_list", Lang.EN, ThemeMode.DARK, content = list)

    @Test fun failedArDark() = shoot("failed_list", Lang.AR, ThemeMode.DARK, content = list)

    @Test fun failedEnLight() = shoot("failed_list", Lang.EN, ThemeMode.LIGHT, content = list)

    @Test fun failedEmptyEnDark() = shoot("failed_list_empty", Lang.EN, ThemeMode.DARK, content = empty)

    @Test fun failedEmptyArDark() = shoot("failed_list_empty", Lang.AR, ThemeMode.DARK, content = empty)

    /** At twice the text size. */
    private fun large(name: String, lang: Lang, content: @Composable () -> Unit) {
        RuntimeEnvironment.setFontScale(2f)
        shoot("${name}_200pct", lang, ThemeMode.DARK, content = content)
    }

    @Test fun tilesLargeEn() = large("dashboard_tiles", Lang.EN, dashboard)

    @Test fun tilesLargeAr() = large("dashboard_tiles", Lang.AR, dashboard)

    @Test fun failedLargeEn() = large("failed_list", Lang.EN, list)

    @Test fun failedLargeAr() = large("failed_list", Lang.AR, list)
}
