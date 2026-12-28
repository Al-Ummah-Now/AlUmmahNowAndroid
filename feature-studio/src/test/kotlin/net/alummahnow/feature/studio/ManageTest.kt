package net.alummahnow.feature.studio

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.BulkChanges
import net.alummahnow.core.bridge.studio.ContentPage
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.analytics.AnalyticsScreen
import net.alummahnow.feature.studio.analytics.AnalyticsUiState
import net.alummahnow.feature.studio.analytics.AnalyticsViewModel
import net.alummahnow.feature.studio.content.BulkEdit
import net.alummahnow.feature.studio.content.BulkEditSheet
import net.alummahnow.feature.studio.content.ContentActions
import net.alummahnow.feature.studio.content.ContentNotice
import net.alummahnow.feature.studio.content.ContentScreen
import net.alummahnow.feature.studio.content.ContentUiState
import net.alummahnow.feature.studio.content.ContentViewModel
import net.alummahnow.feature.studio.content.actions
import net.alummahnow.feature.studio.edit.EditForm
import net.alummahnow.feature.studio.edit.VideoEditScreen
import net.alummahnow.feature.studio.edit.VideoEditUiState
import net.alummahnow.feature.studio.edit.VideoEditViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ManageTest {
    @get:Rule val compose = createComposeRule()
    private val dispatcher = StandardTestDispatcher()

    @Before fun main() = Dispatchers.setMain(dispatcher)

    @After fun reset() = Dispatchers.resetMain()

    @Test
    fun `content loads per tab and search is debounced`() = runTest(dispatcher) {
        val repo = FakeRepository()
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        assertEquals(3, vm.state.value.videos.size)
        vm.setQuery("ram")
        vm.setQuery("rama")
        advanceUntilIdle()
        assertEquals(listOf("v3"), vm.state.value.videos.map { it.id })
        assertEquals("Ramadan reminders", vm.state.value.suggestions.single().text)
        assertEquals(1, repo.queries.count { it.text == "rama" })
        assertTrue(repo.queries.none { it.text == "ram" })
        vm.setStatus(ContentStatus.DELETED)
        advanceUntilIdle()
        assertTrue(vm.state.value.videos.isEmpty())
    }

    @Test
    fun `bulk edit, delete and restore`() = runTest(dispatcher) {
        val repo = FakeRepository()
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        vm.toggle("v1")
        vm.toggle("v2")
        vm.bulkEdit(BulkChanges(isPublic = false, addTags = listOf("new")))
        advanceUntilIdle()
        assertEquals(listOf("v1", "v2"), repo.bulkCalls.single().first)
        assertEquals("c1", repo.bulkCalls.single().second)
        assertEquals(ContentNotice.Updated(2, 0), vm.state.value.notice)
        assertFalse(vm.state.value.selecting)
        assertTrue(repo.videos.first { it.id == "v1" }.tags.contains("new"))

        vm.toggle("v1")
        vm.delete()
        advanceUntilIdle()
        assertEquals(ContentNotice.Deleted(1, 0), vm.state.value.notice)
        assertTrue(vm.state.value.videos.none { it.id == "v1" })
        assertTrue(vm.state.value.softDelete)

        vm.setStatus(ContentStatus.DELETED)
        advanceUntilIdle()
        assertEquals(listOf("v1"), vm.state.value.videos.map { it.id })
        vm.toggle("v1")
        vm.restore()
        advanceUntilIdle()
        assertEquals(ContentNotice.Restored(1, 0), vm.state.value.notice)
        assertTrue(repo.videos.any { it.id == "v1" })
    }

    @Test
    fun `selection is capped at 50`() = runTest(dispatcher) {
        val repo = FakeRepository()
        repo.videos.clear()
        repo.videos += (1..60).map { sampleVideos[0].copy(id = "x$it") }
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        vm.selectAll()
        assertEquals(BulkChanges.MAX_BULK, vm.state.value.selected.size)
    }

    @Test
    fun `edit sends only what changed`() = runTest(dispatcher) {
        val repo = FakeRepository()
        val vm = VideoEditViewModel(repo, "c1", "v1")
        advanceUntilIdle()
        assertFalse(vm.state.value.dirty)
        vm.update { it.copy(title = "  ") }
        vm.save()
        assertEquals(R.string.studio_title_required, vm.state.value.error)
        vm.update { it.copy(title = "New title", isPublic = false, tags = it.tags.typed("quran")) }
        assertTrue(vm.state.value.dirty)
        vm.save()
        advanceUntilIdle()
        val v = repo.videos.first { it.id == "v1" }
        assertEquals("New title", v.title)
        assertFalse(v.isPublic)
        assertEquals(listOf("tafsir", "quran"), v.tags)
        assertTrue(vm.state.value.saved)
        assertFalse(vm.state.value.dirty)
    }

    @Test
    fun `a tag that is too long is not cut and stops the save`() = runTest(dispatcher) {
        val repo = FakeRepository()
        val vm = VideoEditViewModel(repo, "c1", "v1")
        advanceUntilIdle()
        val long = "x".repeat(60)
        vm.update { it.copy(tags = it.tags.typed("fiqh, $long")) }
        vm.save()
        advanceUntilIdle()
        assertEquals(net.alummahnow.feature.tags.R.string.tags_left, vm.state.value.error)
        assertEquals(TagInput(listOf("tafsir", "fiqh"), long), vm.state.value.form.tags)
        assertEquals(listOf("tafsir"), repo.videos.first { it.id == "v1" }.tags)
        vm.update { it.copy(tags = it.tags.typed(" hadith ")) }
        vm.save()
        advanceUntilIdle()
        assertEquals(listOf("tafsir", "fiqh", "hadith"), repo.videos.first { it.id == "v1" }.tags)
    }

    @Test
    fun `edit keeps long titles whole and refuses one over the cap`() = runTest(dispatcher) {
        val repo = FakeRepository()
        val vm = VideoEditViewModel(repo, "c1", "v1")
        advanceUntilIdle()
        vm.update { it.copy(title = "x".repeat(VideoTitle.MAX + 1)) }
        vm.save()
        advanceUntilIdle()
        assertEquals(TITLE_TOO_LONG, vm.state.value.error)
        assertFalse(repo.videos.first { it.id == "v1" }.title.length > VideoTitle.MAX)
        val long = "خطبة الجمعة: الصبرُ عند الصدمة الأولى، ".repeat(20).trim()
        vm.update { it.copy(title = long) }
        vm.save()
        advanceUntilIdle()
        assertEquals(long, repo.videos.first { it.id == "v1" }.title)
        assertTrue(vm.state.value.saved)
        assertEquals(TITLE_TOO_LONG, StudioError.TitleTooLong().studioMessage())
    }

    @Test
    fun `edit cancels prior load and ignores concurrent duplicate saves`() = runTest(dispatcher) {
        val firstLoad = kotlinx.coroutines.CompletableDeferred<net.alummahnow.core.bridge.studio.StudioVideo>()
        val secondLoad = kotlinx.coroutines.CompletableDeferred<net.alummahnow.core.bridge.studio.StudioVideo>()
        val saveGate = kotlinx.coroutines.CompletableDeferred<net.alummahnow.core.bridge.studio.StudioVideo>()
        var loadCalls = 0
        var saveCalls = 0
        val base = FakeRepository()
        val repo = object : net.alummahnow.core.bridge.studio.StudioRepository by base {
            override suspend fun video(id: String): net.alummahnow.core.bridge.studio.StudioVideo {
                return if (++loadCalls == 1) firstLoad.await() else secondLoad.await()
            }

            override suspend fun update(
                id: String,
                channelId: String,
                edit: net.alummahnow.core.bridge.studio.VideoEdit
            ): net.alummahnow.core.bridge.studio.StudioVideo {
                saveCalls++
                return saveGate.await()
            }
        }
        val vm = VideoEditViewModel(repo, "c1", "v1")
        // Let the first load suspend in flight before starting a replacement load.
        advanceUntilIdle()
        vm.load()
        advanceUntilIdle()
        firstLoad.complete(sampleVideos[0].copy(title = "Stale title"))
        secondLoad.complete(sampleVideos[0].copy(title = "Fresh title"))
        advanceUntilIdle()
        assertEquals(2, loadCalls)
        assertEquals("Fresh title", vm.state.value.form.title)

        // Two rapid save() calls while the first is in flight must trigger only one update().
        vm.update { it.copy(title = "Edited title") }
        vm.save()
        vm.save()
        advanceUntilIdle()
        assertEquals(1, saveCalls)
        assertTrue(vm.state.value.saving)

        saveGate.complete(sampleVideos[0].copy(title = "Edited title"))
        advanceUntilIdle()
        assertFalse(vm.state.value.saving)
        assertTrue(vm.state.value.saved)
    }

    @Test fun `fractional watch hours in English`() = checkWatchHours("en-ldltr", "0.1")

    @Test fun `fractional watch hours in Arabic`() = checkWatchHours("ar-ldrtl", "٠٫١")

    private fun checkWatchHours(qualifiers: String, expected: String) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val data = sampleAnalytics.copy(daily = listOf(sampleAnalytics.daily.first().copy(watchTimeSeconds = 186)))
        compose.setContent { AunTheme { AnalyticsScreen(AnalyticsUiState(loading = false, data = data), {}, {}) } }
        compose.onNodeWithText(expected).assertExists()
    }

    @Test
    fun `analytics reloads on range change`() = runTest(dispatcher) {
        val vm = AnalyticsViewModel(FakeRepository(), "c1")
        advanceUntilIdle()
        assertEquals(sampleAnalytics.totalViews, vm.state.value.data?.totalViews)
        vm.setRange(AnalyticsRange.LAST_90)
        assertTrue(vm.state.value.loading)
        advanceUntilIdle()
        assertFalse(vm.state.value.loading)
    }

    // --- UI behaviour ---

    private fun actions(log: MutableList<String>) = ContentActions(
        onStatus = { log += "status:$it" }, onQuery = {}, onPickSuggestion = {}, onToggle = { log += "toggle:$it" },
        onSelectAll = {}, onClearSelection = {}, onEdit = { log += "edit:$it" }, onBulkEdit = {}, onDelete = { log += "delete" },
        onRestore = {}, onDeleteForever = {}, onRetry = {}, onLoadMore = {}
    )

    @Test
    fun `delete asks first and Cancel keeps the videos`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val log = mutableListOf<String>()
        compose.setContent {
            AunTheme {
                ContentScreen(
                    ContentUiState(videos = sampleVideos, selected = setOf("v1"), loading = false, softDelete = true),
                    actions(log)
                )
            }
        }
        compose.onNodeWithTag("bulk-delete").performClick()
        compose.onNodeWithTag("confirm-cancel").performClick()
        assertTrue("delete" !in log)
        compose.onNodeWithTag("bulk-delete").performClick()
        compose.onNodeWithTag("confirm-ok").performClick()
        assertTrue("delete" in log)
    }

    /** Its processing ended while the question was open: the list reloaded without it, and it left the selection. */
    @Test
    fun `a delete is for the videos it was asked about, also when a reload takes them off the list`() {
        val repo = FakeRepository()
        val vm = selectionLostUnder(repo, "bulk-delete")
        compose.onNodeWithTag("confirm-ok").performClick()
        settle()
        assertEquals(listOf("v1"), repo.deleted.map { it.id })
        assertEquals(ContentNotice.Deleted(1, 0), vm.state.value.notice)
    }

    @Test
    fun `a bulk edit is for the videos it was opened for, also when a reload takes them off the list`() {
        val repo = FakeRepository()
        selectionLostUnder(repo, "bulk-edit")
        compose.onNodeWithTag("bulk-add-tags").performTextInput("new")
        compose.onNodeWithTag("bulk-apply").performScrollTo().performClick()
        settle()
        assertEquals(listOf("v1"), repo.bulkCalls.single().first)
    }

    @Test
    fun `a bulk edit is not applied while a tag is left in a box`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val applied = mutableListOf<BulkChanges>()
        compose.setContent { AunTheme { BulkEditSheet(2, { applied += it }, {}) } }
        compose.onNodeWithTag("bulk-add-tags").performTextInput("fiqh, ${"x".repeat(60)}")
        compose.onNodeWithTag("bulk-remove-tags").performTextInput(" salah ")
        compose.onNodeWithTag("bulk-apply").performScrollTo().performClick()
        compose.onNodeWithTag("bulk-tags-left").assertExists()
        assertTrue(applied.isEmpty())
        compose.onNodeWithTag("bulk-add-tags").performTextReplacement("hadith")
        compose.onNodeWithTag("bulk-apply").performScrollTo().performClick()
        assertEquals(BulkChanges(addTags = listOf("fiqh", "hadith"), removeTags = listOf("salah")), applied.single())
    }

    @Test
    fun `a rotation keeps the bulk edit and what is typed in it`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val rotation = StateRestorationTester(compose)
        val applied = mutableListOf<BulkEdit>()
        val actions = actions(mutableListOf()).let { a ->
            ContentActions(
                a.onStatus, a.onQuery, a.onPickSuggestion, a.onToggle, a.onSelectAll, a.onClearSelection, a.onEdit,
                onBulkEdit = { applied += it }, a.onDelete, a.onRestore, a.onDeleteForever, a.onRetry, a.onLoadMore
            )
        }
        val state = ContentUiState(videos = sampleVideos, selected = setOf("v1"), loading = false, softDelete = true)
        rotation.setContent { AunTheme { ContentScreen(state, actions) } }
        compose.onNodeWithTag("bulk-edit").performClick()
        compose.onNodeWithTag("bulk-add-tags").performTextInput("fiqh,")
        compose.onNodeWithTag("bulk-add-tags").performTextInput("half a wo")
        rotation.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("bulk-add-tags").assertTextContains("half a wo")
        compose.onNodeWithTag("bulk-apply").performScrollTo().performClick()
        assertEquals(BulkEdit(setOf("v1"), BulkChanges(addTags = listOf("fiqh", "half a wo"))), applied.single())
    }

    /** v1 is selected and [button] pressed; then the list reloads without v1. */
    private fun selectionLostUnder(repo: FakeRepository, button: String): ContentViewModel {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val vm = ContentViewModel(repo, "c1")
        compose.setContent {
            val state by vm.state.collectAsState()
            AunTheme { ContentScreen(state, vm.actions(onEdit = {})) }
        }
        settle()
        compose.onNodeWithTag("video-v1").performTouchInput { longClick() }
        settle()
        compose.onNodeWithTag(button).performClick()
        repo.contentAnswer = { ContentPage(repo.videos.filter { it.id != "v1" }, null) }
        vm.load()
        settle()
        assertTrue(vm.state.value.selected.isEmpty())
        return vm
    }

    private fun settle() {
        dispatcher.scheduler.advanceUntilIdle()
        compose.waitForIdle()
    }

    @Test
    fun `tap edits, long press selects`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        val log = mutableListOf<String>()
        compose.setContent { AunTheme { ContentScreen(ContentUiState(videos = sampleVideos, loading = false), actions(log)) } }
        compose.onNodeWithTag("video-v2").performClick()
        compose.onNodeWithTag("video-v3").performTouchInput { longClick() }
        assertEquals(listOf("edit:v2", "toggle:v3"), log)
    }

    // --- Screenshots ---

    private val list = ContentUiState(videos = libraryVideos, loading = false, softDelete = true)
    private val selecting = list.copy(selected = setOf("v1", "v3"))
    private val deletedTab =
        ContentUiState(
            status = ContentStatus.DELETED,
            loading = false,
            softDelete = true,
            videos = libraryVideos.take(2).map {
                it.copy(status = ContentStatus.DELETED, restorableUntil = "2026-12-10T09:00:00Z")
            }
        )
    private val noop = actions(mutableListOf())

    /** The video's own text (title, description, tags) in the frame's language. */
    private fun edit(lang: Lang): VideoEditUiState {
        val form = if (lang == Lang.AR) {
            EditForm("مقدمة في التفسير", "المرئي الأول في السلسلة.", true, "quran_tafsir", "ar", TagInput(listOf("تفسير", "قرآن")))
        } else {
            val tags = TagInput(listOf("tafsir", "quran"))
            EditForm("Introduction to Tafsir", "The first video in the series.", true, "quran_tafsir", "ar", tags)
        }
        val revised = if (lang == Lang.AR) "مقدمة في التفسير (منقّحة)" else "Introduction to Tafsir (revised)"
        return VideoEditUiState(loading = false, original = form, form = form.copy(title = revised))
    }

    @Test fun contentEnLight() = shoot("content", Lang.EN, ThemeMode.LIGHT) { ContentScreen(list, noop) }

    @Test fun contentEnDark() = shoot("content", Lang.EN, ThemeMode.DARK) { ContentScreen(list, noop) }

    @Test fun contentArLight() = shoot("content", Lang.AR, ThemeMode.LIGHT) { ContentScreen(list, noop) }

    @Test fun contentArDark() = shoot("content", Lang.AR, ThemeMode.DARK) { ContentScreen(list, noop) }

    @Test fun contentSelectingEnDark() = shoot("content_selecting", Lang.EN, ThemeMode.DARK) { ContentScreen(selecting, noop) }

    @Test fun contentSelectingArLight() = shoot("content_selecting", Lang.AR, ThemeMode.LIGHT) { ContentScreen(selecting, noop) }

    @Test fun contentDeletedArDark() = shoot("content_deleted", Lang.AR, ThemeMode.DARK) { ContentScreen(deletedTab, noop) }

    @Test fun contentTabletEnLight() = shoot("content", Lang.EN, ThemeMode.LIGHT, Device.TABLET) { ContentScreen(list, noop) }

    @Test fun editEnLight() = shoot("edit", Lang.EN, ThemeMode.LIGHT) { VideoEditScreen(edit(Lang.EN), {}, {}, {}, {}) }

    @Test fun editArDark() = shoot("edit", Lang.AR, ThemeMode.DARK) { VideoEditScreen(edit(Lang.AR), {}, {}, {}, {}) }

    @Test fun analyticsEnDark() = shoot("analytics", Lang.EN, ThemeMode.DARK) {
        AnalyticsScreen(AnalyticsUiState(loading = false, data = sampleAnalytics), {}, {})
    }

    @Test fun analyticsArLight() = shoot("analytics", Lang.AR, ThemeMode.LIGHT) {
        AnalyticsScreen(AnalyticsUiState(loading = false, data = sampleAnalytics), {}, {})
    }

    @Test fun analyticsEnLight() = shoot("analytics", Lang.EN, ThemeMode.LIGHT) {
        AnalyticsScreen(AnalyticsUiState(loading = false, data = sampleAnalytics), {}, {})
    }

    @Test fun analyticsArDark() = shoot("analytics", Lang.AR, ThemeMode.DARK) {
        AnalyticsScreen(AnalyticsUiState(loading = false, data = sampleAnalytics), {}, {})
    }

    @Test fun analyticsTabletArDark() = shoot("analytics", Lang.AR, ThemeMode.DARK, Device.TABLET) {
        AnalyticsScreen(AnalyticsUiState(loading = false, data = sampleAnalytics), {}, {})
    }
}
