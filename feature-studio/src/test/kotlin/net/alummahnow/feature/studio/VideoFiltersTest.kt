package net.alummahnow.feature.studio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.studio.AttentionReason
import net.alummahnow.core.bridge.studio.ContentCounts
import net.alummahnow.core.bridge.studio.ContentSort
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.ContentTypeFilter
import net.alummahnow.core.bridge.studio.UploadedFilter
import net.alummahnow.core.bridge.studio.VideoFilters
import net.alummahnow.core.bridge.studio.VisibilityFilter
import net.alummahnow.design.format.AunFormat.isolate
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.studio.content.ContentActions
import net.alummahnow.feature.studio.content.ContentScreen
import net.alummahnow.feature.studio.content.ContentUiState
import net.alummahnow.feature.studio.content.ContentViewModel
import net.alummahnow.feature.studio.content.VideoFilterKey
import net.alummahnow.feature.studio.content.active
import net.alummahnow.feature.studio.content.cleared
import net.alummahnow.feature.studio.content.isSet
import net.alummahnow.feature.studio.content.metaLines
import net.alummahnow.feature.studio.content.onlyOffered
import net.alummahnow.feature.studio.content.with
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

/** Studio Videos' one filter system (AlUmmahNow docs/studio/VIDEO-FILTERS.md): state, view model and the bar in Arabic. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class VideoFiltersTest {
    @get:Rule val compose = createComposeRule()
    private val dispatcher = StandardTestDispatcher()

    @Before fun main() = Dispatchers.setMain(dispatcher)

    @After fun reset() = Dispatchers.resetMain()

    // --- The state ---

    @Test
    fun `a filter at its default is not set, and each one clears on its own`() {
        val f = VideoFilters()
            .with(VideoFilterKey.VISIBILITY, "public")
            .with(VideoFilterKey.UPLOADED, "7d")
            .with(VideoFilterKey.HAS_DUPLICATES, "true")
        assertEquals(
            listOf(VideoFilterKey.VISIBILITY, VideoFilterKey.UPLOADED, VideoFilterKey.HAS_DUPLICATES),
            f.active(VideoFilterKey.entries)
        )
        assertFalse(f.cleared(VideoFilterKey.UPLOADED).isSet(VideoFilterKey.UPLOADED))
        assertTrue(f.cleared(VideoFilterKey.UPLOADED).isSet(VideoFilterKey.VISIBILITY))
        // An unknown value reads as All, as the web's parser
        assertFalse(VideoFilters().with(VideoFilterKey.TYPE, "nonsense").isSet(VideoFilterKey.TYPE))
        // What isn't offered is never sent
        assertEquals(VisibilityFilter.PUBLIC, f.onlyOffered(listOf(VideoFilterKey.VISIBILITY)).visibility)
        assertEquals(UploadedFilter.ALL, f.onlyOffered(listOf(VideoFilterKey.VISIBILITY)).uploaded)
        assertEquals(mapOf("visibility" to "public", "uploaded" to "7d", "duplicates" to "true"), f.params())
    }

    @Test
    fun `chips count the status off All, Clear all is offered only with something set`() {
        val plain = ContentUiState(loading = false, counts = newCounts)
        assertEquals(0, plain.chipCount)
        assertFalse(plain.anythingToClear)
        val set = plain.copy(status = ContentStatus.DRAFTS, filters = VideoFilters(type = ContentTypeFilter.SHORTS))
        assertEquals(2, set.chipCount)
        assertTrue(set.anythingToClear)
        assertTrue(plain.copy(query = "ramadan").anythingToClear)
        // Sort is never a filter
        assertEquals(0, plain.copy(sort = ContentSort.VIEWS).chipCount)
    }

    @Test
    fun `an older server offers neither All, Needs attention, Uploaded nor Has duplicates`() {
        val old =
            ContentUiState(loading = false, counts = ContentCounts(published = 3), allUnsupported = true, status = ContentStatus.PUBLISHED)
        assertEquals(ContentStatus.PUBLISHED, old.defaultStatus)
        assertFalse(ContentStatus.ALL in old.tabs)
        assertFalse(ContentStatus.NEEDS_ATTENTION in old.tabs)
        assertFalse(VideoFilterKey.UPLOADED in old.offeredFilters)
        assertFalse(VideoFilterKey.HAS_DUPLICATES in old.offeredFilters)
        val new = ContentUiState(loading = false, counts = newCounts)
        assertEquals(ContentStatus.ALL, new.tabs.first())
        assertTrue(ContentStatus.NEEDS_ATTENTION in new.tabs)
        assertTrue(new.offeredFilters.containsAll(listOf(VideoFilterKey.UPLOADED, VideoFilterKey.HAS_DUPLICATES)))
        // Recently deleted takes no filters
        assertTrue(new.copy(status = ContentStatus.DELETED).offeredFilters.isEmpty())
        // A role that can't edit has no title-suggestion filter
        assertFalse(VideoFilterKey.HAS_TITLE_SUGGESTION in new.copy(canEdit = false).offeredFilters)
    }

    // --- The view model ---

    @Test
    fun `All is the default list, and filters, sort and Clear all go to the server`() = runTest(dispatcher) {
        val repo = FakeRepository().apply { newServer = true }
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        assertEquals(ContentStatus.ALL, vm.state.value.status)
        assertEquals(ContentStatus.ALL, repo.queries.last().status)
        assertEquals(3, vm.state.value.videos.size)

        vm.setFilter(VideoFilterKey.VISIBILITY, "private")
        vm.setSort(ContentSort.VIEWS)
        advanceUntilIdle()
        assertEquals(VisibilityFilter.PRIVATE, repo.queries.last().filters.visibility)
        assertEquals(ContentSort.VIEWS, repo.queries.last().sort)
        assertEquals(listOf("v2"), vm.state.value.videos.map { it.id })

        vm.setStatus(ContentStatus.PUBLISHED)
        vm.setQuery("seerah")
        advanceUntilIdle()
        assertEquals(2, vm.state.value.chipCount)

        vm.clearAllFilters()
        advanceUntilIdle()
        with(vm.state.value) {
            assertEquals(ContentStatus.ALL, status)
            assertEquals(VideoFilters(), filters)
            assertEquals("", query)
            // Sort stays
            assertEquals(ContentSort.VIEWS, sort)
        }
        assertEquals(VideoFilters(), repo.queries.last().filters)
        assertEquals(3, vm.state.value.videos.size)
    }

    @Test
    fun `on a server without All the list falls back to Published and never sends what it can't take`() = runTest(dispatcher) {
        val repo = FakeRepository()
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        assertEquals(ContentStatus.PUBLISHED, vm.state.value.status)
        assertTrue(vm.state.value.allUnsupported)
        assertEquals(null, vm.state.value.error)
        assertEquals(3, vm.state.value.videos.size)
        vm.setFilter(VideoFilterKey.UPLOADED, "7d")
        advanceUntilIdle()
        assertEquals(UploadedFilter.ALL, repo.queries.last().filters.uploaded)
        assertEquals(0, vm.state.value.chipCount)
    }

    @Test
    fun `a reason opens the list where it is fixed when there is one`() = runTest(dispatcher) {
        val repo = FakeRepository().apply {
            newServer = true
            videos[0] = videos[0].copy(attention = listOf(AttentionReason.STUCK))
        }
        val vm = ContentViewModel(repo, "c1")
        advanceUntilIdle()
        vm.setStatus(ContentStatus.NEEDS_ATTENTION)
        advanceUntilIdle()
        assertEquals(listOf("v1"), vm.state.value.videos.map { it.id })
        assertTrue(vm.state.value.showsReasons)
        assertTrue(vm.openReasonList(AttentionReason.STUCK))
        assertEquals(ContentStatus.PROCESSING, vm.state.value.status)
        // Fixed in the editor: the screen's caller opens it
        assertFalse(vm.openReasonList(AttentionReason.MISSING_THUMBNAIL))
    }

    // --- The bar, in Arabic ---

    private val log = mutableListOf<String>()
    private val actions = ContentActions(
        onStatus = { log += "status:$it" }, onQuery = { log += "query:$it" }, onPickSuggestion = {}, onToggle = {}, onSelectAll = {},
        onClearSelection = {}, onEdit = { log += "edit:$it" }, onBulkEdit = {}, onDelete = {}, onRestore = {}, onDeleteForever = {},
        onRetry = {}, onLoadMore = {},
        onFilter = { k, v -> log += "filter:$k=$v" },
        onClearFilter = { log += "clear:$it" },
        onClearAll = { log += "clearAll" },
        onSort = { log += "sort:$it" },
        onReason = { v, r -> log += "reason:${v.id}:${r.apiValue}" },
        canOpenReason = { _, _ -> true }
    )

    private fun show(state: ContentUiState, qualifiers: String = "ar-ldrtl-w411dp-h891dp-port") {
        RuntimeEnvironment.setQualifiers(qualifiers)
        compose.setContent { AunTheme { ContentScreen(state, actions) } }
    }

    private val selected = SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)

    @Test fun `the search stays one line high - Arabic narrow phone`() = searchIsOneLine("ar-ldrtl-w360dp-h780dp-port", "filters-button")

    @Test fun `the search stays one line high - Arabic phone`() = searchIsOneLine("ar-ldrtl-w411dp-h891dp-port", "filters-button")

    @Test fun `the search stays one line high - English phone`() = searchIsOneLine("en-ldltr-w360dp-h780dp-port", "filters-button")

    @Test fun `the search stays one line high - Arabic tablet`() = searchIsOneLine("ar-ldrtl-w1280dp-h800dp-land", "filter-menu")

    /**
     * Material's one-line field is 56dp (59dp with Arabic line height); the wrapped Arabic hint had grown it to about
     * 128dp beside a one-line Filters pill.
     */
    private fun searchIsOneLine(qualifiers: String, filtersTag: String) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        compose.setContent {
            AunTheme { ContentScreen(ContentUiState(videos = sampleVideos, loading = false, counts = newCounts), actions) }
        }
        val density = compose.density.density
        val search = compose.onNodeWithTag("content-search").fetchSemanticsNode().boundsInRoot
        val filters = compose.onNodeWithTag(filtersTag).fetchSemanticsNode().boundsInRoot
        assertTrue("search is ${search.height / density}dp high", search.height / density <= ONE_LINE_FIELD_DP)
        assertTrue("search $search overlaps Filters $filters", search.left >= filters.right || search.right <= filters.left)
    }

    @Test
    fun `phone - one Filters button with the count, and a sheet of choices that apply at once`() {
        var state by mutableStateOf(ContentUiState(videos = sampleVideos, loading = false, counts = newCounts))
        RuntimeEnvironment.setQualifiers("ar-ldrtl-w411dp-h891dp-port")
        compose.setContent { AunTheme { ContentScreen(state, actions) } }
        compose.onNodeWithTag("filters-button").assertContentDescriptionEquals("عوامل التصفية")
        compose.onAllNodesWithTag("filter-chip-status").assertCountEquals(0)
        compose.onNodeWithTag("filters-button").performClick()
        // All is chosen, with its count in Arabic digits
        compose.onNodeWithTag("sheet-status-all").assert(selected).assertTextContains("الكل (١٢)")
        compose.onNodeWithTag("sheet-status-needs_attention").assertTextContains("يحتاج إلى انتباه (٤)")
        compose.onNodeWithTag("sheet-clear-all").assertIsNotEnabled()
        compose.onNodeWithTag("sheet-visibility-public").performScrollTo().performClick()
        compose.onNodeWithTag("sheet-toggle-has_duplicates").performScrollTo().assertTextContains("له نسخ مكررة (٢)").performClick()
        compose.onNodeWithTag("sheet-sort-views").performScrollTo().performClick()
        assertEquals(listOf("filter:VISIBILITY=public", "filter:HAS_DUPLICATES=true", "sort:VIEWS"), log)

        state =
            state.copy(status = ContentStatus.DRAFTS, filters = VideoFilters(visibility = VisibilityFilter.PUBLIC, hasDuplicates = true))
        compose.waitForIdle()
        compose.onNodeWithTag("sheet-visibility-public").performScrollTo().assert(selected)
        // The chosen one again deselects it
        log.clear()
        compose.onNodeWithTag("sheet-visibility-public").performClick()
        compose.onNodeWithTag("sheet-status-drafts").performScrollTo().performClick()
        assertEquals(listOf("clear:VISIBILITY", "status:ALL"), log)
        compose.onNodeWithTag("sheet-done").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("filters-button").assertContentDescriptionEquals("عوامل التصفية (٣)")
    }

    @Test
    fun `tablet - chips say what is set, remove one, Clear all, and the Filter menu opens each group`() {
        show(
            ContentUiState(
                videos = sampleVideos,
                loading = false,
                counts = newCounts,
                status = ContentStatus.DRAFTS,
                filters = VideoFilters(visibility = VisibilityFilter.PUBLIC, uploaded = UploadedFilter.DAYS_30)
            ),
            "ar-ldrtl-w1280dp-h800dp-land"
        )
        compose.onNodeWithTag("filter-chip-label-status").assertTextContains("الحالة: مسودات")
        compose.onNodeWithTag("filter-chip-label-visibility").assertTextContains("الظهور: عام")
        compose.onNodeWithTag("filter-chip-label-uploaded").assertTextContains("تاريخ الرفع: آخر ٣٠ يومًا")
        val sort = compose.onNodeWithTag("sort-menu").fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithTag("filter-bar").fetchSemanticsNode().boundsInRoot
        // Arabic: the end side is the left
        assertTrue("$sort $bar", sort.left - bar.left < 80f)
        compose.onNodeWithTag("filter-remove-uploaded").performClick()
        compose.onNodeWithTag("filter-clear-all").performClick()
        compose.onNodeWithTag("filter-menu").performClick()
        compose.onNodeWithTag("filter-group-duration").performClick()
        compose.onNodeWithTag("filter-option-duration-long").assertTextContains("أكثر من ٢٠ دقيقة").performClick()
        assertEquals(listOf("clear:UPLOADED", "clearAll", "filter:DURATION=long"), log)
    }

    @Test
    fun `needs attention rows say their status and why, and each reason opens where it is fixed`() {
        val v = sampleVideos[0].copy(attention = listOf(AttentionReason.CAPTION_FAILED, AttentionReason.DUPLICATE), duplicateGroupId = "g1")
        show(ContentUiState(videos = listOf(v), loading = false, counts = newCounts, status = ContentStatus.NEEDS_ATTENTION))
        compose.onNodeWithTag("meta-v1", useUnmergedTree = true).assertTextContains("منشور", substring = true)
        compose.onNodeWithTag("attention-v1-caption_failed", useUnmergedTree = true).assertTextEquals("فشلت الترجمة")
        compose.onNodeWithTag("attention-v1-duplicate", useUnmergedTree = true).performClick()
        assertEquals(listOf("reason:v1:duplicate"), log)
    }

    @Test
    fun `a row's details break only between items, and say the status in both languages`() {
        show(ContentUiState(videos = sampleVideos, loading = false, counts = newCounts), "en-ldltr-w411dp-h891dp-port")
        val en = compose.onNodeWithTag("meta-v1", useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString { it.text }
        assertTrue(en, en.contains("Published") && en.contains("\u00A0views") && !en.contains(" views"))
    }

    @Test
    fun `a separator never ends or starts a line - the item that wraps leaves it behind`() {
        val en = metaLines(listOf("Published", "Public", "1.8K\u00A0views"), " · ") { it.length <= 24 }.split('\n')
        assertEquals(listOf(isolate("Published") + " · " + isolate("Public"), isolate("1.8K\u00A0views")), en)
        val ar = metaLines(listOf("منشور", "عام", "١٢٣\u00A0ألف\u00A0مشاهدة"), "، ") { it.length <= 16 }.split('\n')
        assertEquals(listOf(isolate("منشور") + "، " + isolate("عام"), isolate("١٢٣\u00A0ألف\u00A0مشاهدة")), ar)
    }

    @Test
    fun `phone rows that wrap never leave a separator at a line's end, in English or Arabic`() {
        val long = sampleVideos[0].copy(views = 123_456_789)
        show(ContentUiState(videos = listOf(long), loading = false, counts = newCounts), "en-ldltr-w360dp-h800dp-port")
        val en = metaText("v1")
        assertTrue(en, en.contains('\n'))
        noDanglingSeparator(en, "·")
    }

    @Test
    fun `Arabic phone rows with a long count wrap between items too`() {
        val long = sampleVideos[0].copy(views = 123_456_789)
        show(ContentUiState(videos = listOf(long), loading = false, counts = newCounts), "ar-ldrtl-w320dp-h800dp-port")
        noDanglingSeparator(metaText("v1"), "،")
    }

    @Test
    fun `Arabic tablet rows use the same separator as phone rows`() {
        show(
            ContentUiState(videos = sampleVideos.take(1), loading = false, counts = newCounts, status = ContentStatus.PUBLISHED),
            "ar-ldrtl-w1280dp-h800dp-land"
        )
        assertEquals(isolate("عام") + "\u060C " + isolate("١٫٨\u00A0ألف\u00A0مشاهدة"), metaText("v1"))
    }

    @Test
    fun `wrapped details are as far apart as the date below them, in English and Arabic`() {
        val long = sampleVideos[0].copy(views = 123_456_789)
        show(ContentUiState(videos = listOf(long), loading = false, counts = newCounts), "en-ldltr-w360dp-h800dp-port")
        assertEvenLines("v1")
    }

    @Test
    fun `Arabic wrapped details are as far apart as the date below them`() {
        val long = sampleVideos[0].copy(views = 123_456_789)
        show(ContentUiState(videos = listOf(long), loading = false, counts = newCounts), "ar-ldrtl-w320dp-h800dp-port")
        assertEvenLines("v1")
    }

    /** The gap between the details' two lines equals the gap from their last line to the date (baseline to baseline). */
    private fun assertEvenLines(id: String) {
        val meta = layout("meta-$id")
        assertEquals(2, meta.second.lineCount)
        val date = layout("date-$id")
        val inside = meta.second.getLineBaseline(1) - meta.second.getLineBaseline(0)
        val below = (date.first + date.second.getLineBaseline(0)) - (meta.first + meta.second.getLineBaseline(1))
        assertEquals("inside $inside, to the date $below", inside, below, 2f)
    }

    private fun layout(tag: String): Pair<Float, TextLayoutResult> {
        val node = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return node.positionInRoot.y to results.first()
    }

    private fun metaText(id: String) =
        compose.onNodeWithTag("meta-$id", useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString { it.text }

    private fun noDanglingSeparator(text: String, separator: String) = text.split('\n').forEach {
        val bare = it.trim().trim('\u2066', '\u2067', '\u2069', '\u200F').trim()
        assertFalse(text, bare.endsWith(separator) || bare.startsWith(separator))
    }

    @Test
    fun `Arabic rows carry the same items as English`() {
        show(ContentUiState(videos = sampleVideos, loading = false, counts = newCounts))
        val ar = compose.onNodeWithTag("meta-v1", useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString { it.text }
        assertTrue(ar, ar.contains("منشور") && ar.contains("عام") && ar.contains("مشاهدة"))
        assertFalse(ar, ar.contains(" مشاهدة"))
    }

    @Test
    fun `tablet - a group opens beside the Filter menu, and sort shows its order with its full name`() {
        show(ContentUiState(videos = sampleVideos, loading = false, counts = newCounts), "en-ldltr-w1280dp-h800dp-land")
        compose.onNodeWithTag("sort-menu").assertTextContains("Newest")
        // Sort sits at the end of the bar, apart from the filters
        val sort = compose.onNodeWithTag("sort-menu").fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithTag("filter-bar").fetchSemanticsNode().boundsInRoot
        assertTrue("$sort $bar", bar.right - sort.right < 80f)
        compose.onNodeWithTag(
            "sort-menu"
        ).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Sort by: Newest")))
        compose.onNodeWithTag("filter-menu").performClick()
        compose.onNodeWithTag("filter-group-visibility").performClick()
        // Both stay: the choices open beside the groups, not in their place
        compose.onNodeWithTag("filter-menu-list").assertExists()
        // Each menu is its own window: compare where they are on the screen
        val groups = compose.onNodeWithTag("filter-group-visibility").fetchSemanticsNode()
        val choice = compose.onNodeWithTag("filter-option-visibility-public").fetchSemanticsNode()
        assertTrue(
            "${groups.positionOnScreen} ${choice.positionOnScreen}",
            choice.positionOnScreen.x >= groups.positionOnScreen.x + groups.size.width - 1
        )
        compose.onNodeWithTag("filter-option-visibility-public").performClick()
        assertEquals(listOf("filter:VISIBILITY=public"), log)
    }

    @Test
    fun `filters with no match say so and offer Clear all`() {
        show(ContentUiState(loading = false, counts = newCounts, filters = VideoFilters(type = ContentTypeFilter.SHORTS)))
        compose.onNodeWithTag("content-empty").assertTextEquals("لا توجد مرئيات تطابق عوامل التصفية.")
        compose.onNodeWithTag("empty-clear-all").performClick()
        assertEquals(listOf("clearAll"), log)
    }

    private companion object {
        val newCounts = ContentCounts(published = 9, drafts = 1, failed = 1, needsAttention = 4, duplicates = 2, all = 12)
    }
}

private const val ONE_LINE_FIELD_DP = 64f
