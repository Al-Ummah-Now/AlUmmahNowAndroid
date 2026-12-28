package net.alummahnow.core.bridge.studio

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules every app has. `tag-rules.json` is the server repository's own list of cases, unchanged. */
class TagRulesTest {
    private val shared: JsonObject =
        Json.parseToJsonElement(checkNotNull(javaClass.getResource("/tag-rules.json")).readText()).jsonObject

    private fun JsonObject.words(name: String): List<String> =
        (this[name] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }

    @Test fun `every shared case ends the same in the box`() {
        val cases = shared.getValue("parse").jsonArray.map { it.jsonObject }
        assertTrue(cases.size > 20)
        cases.forEach { case ->
            val name = case.getValue("name").jsonPrimitive.content
            val existing = case.words("existing")
            val box = TagInput(existing, case.getValue("text").jsonPrimitive.content).committed()
            assertEquals(name, existing + case.words("tags"), box.tags)
            val stays = (case.words("tooLong") + case.words("overLimit")).joinToString(", ")
            assertEquals("$name: what stays", stays, box.text.removeSuffix(","))
            val problems = setOfNotNull(
                TagProblem.TOO_LONG.takeIf { case.words("tooLong").isNotEmpty() },
                TagProblem.TOO_MANY.takeIf { case.words("overLimit").isNotEmpty() }
            )
            assertEquals("$name: why", problems, box.problems)
        }
    }

    @Test fun `the limits are the shared ones`() {
        val limits = shared.getValue("limits").jsonObject
        assertEquals(limits.getValue("tagLength").jsonPrimitive.content.toInt(), TagRules.MAX_LENGTH)
        assertEquals(limits.getValue("tags").jsonPrimitive.content.toInt(), TagRules.MAX_COUNT)
    }

    /** Pasted, all at once: the same tags as after Enter. */
    @Test fun `the contract's cases, pasted`() {
        mapOf(
            "#fiqh #salah, prayer" to listOf("fiqh", "salah", "prayer"),
            "#Friday sermon #fiqh" to listOf("Friday sermon", "fiqh"),
            "فقه، صلاة؛ #صلاة_الفجر" to listOf("فقه", "صلاة", "صلاة الفجر"),
            "C#, ##x, #" to listOf("C#", "x"),
            "Fiqh, fiqh" to listOf("Fiqh"),
            "صَلاة, صلاة" to listOf("صَلاة")
        ).forEach { (text, tags) -> assertEquals(text, TagInput(tags), TagInput().typed(text)) }
    }

    @Test fun `both ends are trimmed on every way in`() {
        val dirty = "\u200F\u00A0 fiqh\u200B \u202C"
        assertEquals("fiqh", TagRules.clean(dirty))
        assertEquals("Friday sermon", TagRules.clean("Friday   sermon "))
        assertEquals("a b", TagRules.clean("\u2066a\u3000\n b\u2069"))
        assertEquals(listOf("fiqh"), TagInput(text = dirty).committed().tags)
        assertEquals(listOf("fiqh"), TagInput().typed("$dirty,").tags)
        assertEquals(listOf("fiqh"), TagInput().pick(dirty).tags)
        assertEquals(listOf("fiqh"), TagInput.of(listOf(dirty, " ", "\u200F")).tags)
        assertEquals(listOf("fiqh"), TagRules.list(listOf(dirty, "FIQH ")))
    }

    @Test fun `an inner mark is kept in the tag and does not make another`() {
        val joined = "می\u200Cخواهم"
        assertEquals(joined, TagRules.clean(joined))
        assertEquals(TagRules.key("میخواهم"), TagRules.key(joined))
    }

    @Test fun `a tag's length is counted as the server counts it`() {
        assertFalse(TagRules.tooLong("🕌".repeat(25)))
        assertTrue(TagRules.tooLong("🕌".repeat(25) + "x"))
    }

    @Test fun `the language is that of most letters`() {
        assertEquals("ar", TagRules.languageOf("صلاة الفجر 2"))
        assertEquals("en", TagRules.languageOf("Surah الكهف recitation"))
        assertEquals("en", TagRules.languageOf("2026"))
    }
}
