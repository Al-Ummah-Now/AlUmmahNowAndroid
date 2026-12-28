package net.alummahnow.core.bridge.studio

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the app asks the tag endpoints, how it reads their answers, and the tags it sends with every write. */
class TagRepositoryTest {
    private val server = TagServer()
    private val calls = mutableListOf<PathCall>()

    private fun repo(answer: String) = CoreStudioRepository(
        client = { error("unused") },
        executePath = { call ->
            calls += call
            answer
        }
    )

    @Test fun `the most used tags are asked for without a word`() = runTest {
        val tags = server.tagSuggestions("c1", "")
        val call = server.calls.single()
        assertEquals("GET", call.method)
        assertEquals("/api/channels/{channelId}/tag-suggestions", call.pathTemplate)
        assertEquals(mapOf("channelId" to "c1"), call.pathParams)
        assertEquals(mapOf("limit" to "50"), call.query)
        assertEquals(TagSuggestion("fiqh", TagSource.CHANNEL), tags.first())
        assertEquals(TagSuggestion("زكاة", TagSource.GLOSSARY), tags.last())
        server.tagSuggestions("c1", "صلا")
        assertEquals("صلا", server.calls.last().query["q"])
    }

    @Test fun `an item is asked about by its video, its texts and its tags`() = runTest {
        server.found = listOf(TagServer.PENDING, TagServer.DONE)
        val about = TagContext("v1", mapOf("en" to "Tafsir", "ar" to "التفسير"), mapOf("en" to "First lesson"))
        val quick = server.itemTagSuggestions("c1", about, listOf(" fiqh ", "Fiqh"))
        val call = server.calls.single()
        assertEquals("POST", call.method)
        assertEquals("/api/channels/{channelId}/tag-suggestions", call.pathTemplate)
        assertEquals(
            """{"videoId":"v1","title":{"en":"Tafsir","ar":"التفسير"},"description":{"en":"First lesson"},"tags":["fiqh"]}""",
            call.bodyJson
        )
        assertTrue(quick.isPending)
        assertEquals(listOf("Tafsir", "تفسير", "Quran"), quick.suggestions.map { it.tag })
        val all = server.itemTagSuggestions("c1", about, emptyList())
        assertFalse(all.isPending)
        assertEquals(
            listOf(TagSource.TITLE, TagSource.TITLE, TagSource.DESCRIPTION, TagSource.TRANSCRIPT, TagSource.TRANSLATION),
            all.suggestions.map { it.source }
        )
    }

    @Test fun `before the video exists only its texts are sent`() = runTest {
        server.itemTagSuggestions("c1", TagContext.of(listOf("Tafsir 01", "Tafsir 02", " "), ""), emptyList())
        assertEquals("""{"title":{"en":"Tafsir 01\nTafsir 02"}}""", server.calls.single().bodyJson)
        assertTrue(TagContext.of(listOf(" "), "").isEmpty)
    }

    @Test fun `what is being typed stands for the video's own title in that language`() {
        val video = StudioVideo(
            "v1",
            "Old",
            titleLocalized = mapOf("en" to "Old", "ar" to "التفسير", "fr" to "Exégèse"),
            status = ContentStatus.PUBLISHED
        )
        assertEquals(
            TagContext("v1", mapOf("en" to "New", "ar" to "التفسير"), mapOf("ar" to "الدرس الأول")),
            TagContext.of(video, "New", "الدرس الأول")
        )
    }

    @Test fun `a text that was emptied or is in another language now is not looked in`() = runTest {
        val video = StudioVideo(
            "v1",
            "Old",
            description = "الدرس الأول",
            titleLocalized = mapOf("en" to "Old", "ar" to "التفسير"),
            descriptionLocalized = mapOf("ar" to "الدرس الأول"),
            status = ContentStatus.PUBLISHED
        )
        assertEquals(TagContext("v1", mapOf("ar" to "جديد")), TagContext.of(video, "جديد", " "))
        server.itemTagSuggestions("c1", TagContext.of(video.copy(titleLocalized = emptyMap()), "", ""), emptyList())
        assertEquals("""{"videoId":"v1","title":{},"description":{}}""", server.calls.single().bodyJson)
    }

    @Test fun `counterparts keep the order, and none is no error`() = runTest {
        val found = server.tagCounterparts("c1", listOf("Prayer", "Al-Andalus", "زكاة"))
        val call = server.calls.single()
        assertEquals("/api/channels/{channelId}/tag-counterparts", call.pathTemplate)
        assertEquals("""{"tags":["Prayer","Al-Andalus","زكاة"]}""", call.bodyJson)
        assertEquals(
            listOf(TagCounterpart("Prayer", "صلاة", "ar"), TagCounterpart("Al-Andalus", null, null), TagCounterpart("زكاة", "Zakat", "en")),
            found
        )
    }

    @Test fun `an answer is trimmed, and what can't be a tag is not offered`() = runTest {
        val rows = listOf(" fiqh ", "", "x".repeat(51), "Fiqh", "hadith").joinToString(",") { """{"tag":"$it","source":"podcast"}""" }
        val tags = repo("""{"success":true,"data":{"suggestions":[$rows]}}""").tagSuggestions("c1", "")
        assertEquals(listOf(TagSuggestion("fiqh", null), TagSuggestion("hadith", null)), tags)
        val long = """{"tag":"a","counterpart":"${"س".repeat(51)}","counterpartLanguage":"ar"}"""
        assertEquals(
            TagCounterpart("a", null, null),
            repo("""{"success":true,"data":{"counterparts":[$long]}}""").tagCounterparts("c1", listOf("a")).single()
        )
    }

    @Test fun `a server without the endpoints says not found`() = runTest {
        server.failure = AunException.NotFound(null, "")
        val asked = listOf<suspend () -> Any>(
            { server.tagSuggestions("c1", "") },
            { server.itemTagSuggestions("c1", TagContext("v1"), emptyList()) },
            { server.tagCounterparts("c1", listOf("a")) }
        )
        asked.forEach { ask -> assertTrue(runCatching { ask() }.exceptionOrNull() is CoreError.NotFound) }
    }

    @Test fun `every write sends clean tags`() = runTest {
        val repo = repo("""{"success":true,"result":{"id":"v1","title":"T","updated":1,"stream":{"id":"s1","title":"T"}}}""")
        repo.update("v1", "c1", VideoEdit(tags = listOf(" fiqh ", "Fiqh", "\u200F")))
        repo.bulkUpdate(listOf("v1"), "c1", BulkChanges(addTags = listOf("Friday   sermon"), removeTags = listOf(" salah")))
        repo.createLiveStream("c1", LiveStreamDraft("T", tags = TagInput(listOf("fiqh"), " salah ")))
        assertTrue(calls[0].bodyJson.orEmpty().contains(""""tags":["fiqh"]"""))
        assertTrue(calls[1].bodyJson.orEmpty().contains(""""addTags":["Friday sermon"],"removeTags":["salah"]"""))
        assertTrue(calls[2].bodyJson.orEmpty().endsWith(""""tags":["fiqh","salah"]}"""))
    }

    @Test fun `a stream keeps its tags, and an older server's stream is not emptied`() = runTest {
        fun stream(tags: String) = """{"success":true,"result":{"stream":{"id":"s1","title":"T","status":"scheduled"$tags}}}"""
        val known = repo(stream(""","tags":["fiqh"]""")).createLiveStream("c1", LiveStreamDraft("T"))
        assertEquals(TagInput(listOf("fiqh")), LiveStreamDraft(known).tags)
        val unknown = LiveStreamDraft(repo(stream("")).createLiveStream("c1", LiveStreamDraft("T")))
        assertNull(unknown.tags)
        calls.clear()
        repo("""{"success":true}""").updateLiveStream("s1", "c1", unknown)
        assertFalse("tags" in calls.single().bodyJson.orEmpty())
    }
}
