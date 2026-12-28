package net.alummahnow.core.bridge.studio

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository

/**
 * The server's tag endpoints, answering in their own format (AlUmmahNow `docs/features/25-tag-suggestions.md`) and read by
 * the app's own repository. It answers at once, so a screen under test is still when its answers are in.
 */
class TagServer(private val ownRows: List<String> = OWN) : TagRepository {
    val calls = CopyOnWriteArrayList<PathCall>()

    /** Null answers; an error is thrown instead, for a server that is older or down. */
    var failure: Throwable? = null

    /** What is found in the item, one answer after the other; the last one stays. */
    var found: List<String> = listOf(DONE)

    /** The other language's tag of each tag, and its language. */
    var other: Map<String, Pair<String, String>> = OTHER

    private var foundAsked = 0

    private val real = CoreStudioRepository(
        client = { error("The tag endpoints are asked by path") },
        executePath = { call ->
            calls += call
            failure?.let { throw it }
            """{"success":true,"data":${answer(call)}}"""
        }
    )

    private fun answer(call: PathCall): String = when {
        call.pathTemplate.endsWith("/tag-counterparts") -> counterparts(call.bodyJson.orEmpty())
        call.method == "POST" -> found[minOf(foundAsked++, found.lastIndex)]
        else -> {
            val typed = TagRules.key(call.query["q"].orEmpty())
            val rows = ownRows.filter { row -> typed in TagRules.key(row.split('"')[TAG_PART]) }
            """{"suggestions":[${rows.joinToString(",")}]}"""
        }
    }

    private fun counterparts(body: String): String {
        val asked = body.substringAfter('[').substringBefore(']').split(',').map { it.trim('"') }
        return asked.joinToString(",", """{"counterparts":[""", "]}") { tag ->
            val language = TagRules.languageOf(tag)
            other[tag]?.let { (word, its) ->
                """{"tag":"$tag","language":"$language","counterpart":"$word","counterpartLanguage":"$its","source":"glossary"}"""
            } ?: """{"tag":"$tag","language":"$language","counterpart":null,"counterpartLanguage":null,"source":null}"""
        }
    }

    override suspend fun tagSuggestions(channelId: String, query: String) = runBlocking { real.tagSuggestions(channelId, query) }

    override suspend fun itemTagSuggestions(channelId: String, about: TagContext, tags: List<String>) =
        runBlocking { real.itemTagSuggestions(channelId, about, tags) }

    override suspend fun tagCounterparts(channelId: String, tags: List<String>) = runBlocking { real.tagCounterparts(channelId, tags) }

    companion object {
        /** Where the tag is in a row that is split at its quotes. */
        private const val TAG_PART = 3

        val OWN = listOf(
            """{"tag":"fiqh","language":"en","source":"channel"}""",
            """{"tag":"رمضان","language":"ar","source":"channel"}""",
            """{"tag":"Friday sermon","language":"en","source":"channel"}""",
            """{"tag":"Prayer","language":"en","source":"glossary"}""",
            """{"tag":"زكاة","language":"ar","source":"glossary"}"""
        )

        private const val QUICK =
            """{"tag":"Tafsir","language":"en","source":"title"},{"tag":"تفسير","language":"ar","source":"title"},""" +
                """{"tag":"Quran","language":"en","source":"description"}"""

        const val PENDING = """{"status":"pending","suggestions":[$QUICK]}"""

        const val DONE =
            """{"status":"done","suggestions":[$QUICK,{"tag":"أسباب النزول","language":"ar","source":"transcript"},""" +
                """{"tag":"Reasons for revelation","language":"en","source":"translation"}]}"""

        val OTHER = mapOf(
            "Prayer" to ("صلاة" to "ar"),
            "صلاة" to ("Prayer" to "en"),
            "fiqh" to ("فقه" to "ar"),
            "Fasting" to ("صيام" to "ar"),
            "زكاة" to ("Zakat" to "en")
        )
    }
}
