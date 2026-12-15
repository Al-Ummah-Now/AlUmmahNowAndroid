package net.alummahnow.core.bridge.studio

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Videos list's filters reach the server as the web sends them (AlUmmahNow docs/studio/VIDEO-FILTERS.md §4). */
class CoreStudioRepositoryFiltersTest {
    private val calls = mutableListOf<PathCall>()

    private fun repo(summary: String = SUMMARY, list: String = LIST) = CoreStudioRepository(
        client = { error("unused") },
        executePath = { call ->
            calls += call
            if (call.pathTemplate.endsWith("summary")) summary else list
        }
    )

    @Test
    fun `every set filter is a query parameter, none at its default is sent`() = runTest {
        val filters = VideoFilters(
            visibility = VisibilityFilter.PUBLIC,
            type = ContentTypeFilter.SHORTS,
            duration = DurationFilter.LONG,
            uploaded = UploadedFilter.DAYS_30,
            category = "fiqh",
            language = "ar",
            hasTitleSuggestion = true,
            hasDuplicates = true
        )
        repo().content(ContentQuery("c1", ContentStatus.DRAFTS, "  ramadan ", filters, ContentSort.VIEWS))
        val q = calls.single().query
        assertEquals("/api/channels/{id}/content", calls.single().pathTemplate)
        assertEquals("drafts", q["status"])
        assertEquals("ramadan", q["q"])
        assertEquals("public", q["visibility"])
        assertEquals("shorts", q["type"])
        assertEquals("long", q["duration"])
        assertEquals("30d", q["uploaded"])
        assertEquals("fiqh", q["category"])
        assertEquals("ar", q["language"])
        assertEquals("true", q["hasTitleSuggestion"])
        assertEquals("true", q["duplicates"])
        assertEquals("views", q["sort"])

        calls.clear()
        repo().content(ContentQuery("c1", ContentStatus.ALL))
        val plain = calls.single().query
        assertEquals("all", plain["status"])
        listOf("visibility", "type", "duration", "uploaded", "category", "language", "hasTitleSuggestion", "duplicates").forEach {
            assertTrue("$it sent", it !in plain)
        }
    }

    @Test
    fun `rows carry their attention reasons in order and their duplicate group`() = runTest {
        val page = repo().content(ContentQuery("c1", ContentStatus.NEEDS_ATTENTION))
        val v = page.items.single()
        assertEquals(ContentStatus.PUBLISHED, v.status)
        // Unknown codes are dropped, the rest in the server's order of severity
        assertEquals(listOf(AttentionReason.FAILED, AttentionReason.CAPTION_FAILED, AttentionReason.DUPLICATE), v.attention)
        assertEquals("g1", v.duplicateGroupId)
    }

    @Test
    fun `the summary reads All, Needs attention and duplicates, and a server without them reads null`() = runTest {
        val counts = repo().counts("c1")!!
        assertEquals(12, counts.all)
        assertEquals(4, counts.needsAttention)
        assertEquals(2, counts.duplicates)
        assertEquals(4, counts.of(ContentStatus.NEEDS_ATTENTION))
        assertNull(counts.of(ContentStatus.DELETED))

        val old = repo(summary = """{"success":true,"result":{"counts":{"published":3}}}""").counts("c1")!!
        assertNull(old.all)
        assertNull(old.needsAttention)
        assertNull(old.duplicates)
    }

    private companion object {
        const val SUMMARY = """{"success":true,"result":{"counts":{"all":12,"published":9,"needs_attention":4,"duplicates":2}}}"""
        const val LIST = """{"success":true,"result":{"items":[{"id":"v1","studioStatus":"published",""" +
            """"attention":["duplicate","nonsense","caption_failed","failed"],"duplicateGroupId":"g1"}],"cursor":null}}"""
    }
}
