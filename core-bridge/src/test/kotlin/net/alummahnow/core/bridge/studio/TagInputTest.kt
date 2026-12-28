package net.alummahnow.core.bridge.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TagInputTest {
    private val long = "x".repeat(60)
    private val full = TagInput((1..30).map { "t$it" })

    /** One key after the other, as a keyboard sends them. */
    private fun TagInput.keys(text: String): TagInput = text.fold(this) { box, c -> box.typed(box.text + c) }

    @Test fun `typing adds a tag at each separator, not at a space`() {
        assertEquals(TagInput(text = "Friday sermon"), TagInput().keys("Friday sermon"))
        assertEquals(TagInput(listOf("Friday sermon")), TagInput().keys("Friday sermon,"))
        assertEquals(TagInput(listOf("فقه", "صلاة"), "حديث"), TagInput().keys("فقه، صلاة؛ حديث"))
    }

    @Test fun `typing a hash adds what is before it and starts a tag`() {
        assertEquals(TagInput(listOf("Friday sermon"), "#fiqh"), TagInput().keys("#Friday sermon #fiqh"))
        assertEquals(TagInput(text = "C#"), TagInput().keys("C#"))
        assertEquals(TagInput(listOf("صلاة الفجر")), TagInput().keys("#صلاة_الفجر").committed())
    }

    @Test fun `a list with a tag that is too long loses nothing`() {
        val box = TagInput(listOf("seerah")).typed("fiqh, $long, salah")
        assertEquals("with the comma behind it, for the next tag", TagInput(listOf("seerah", "fiqh", "salah"), "$long,"), box)
        assertEquals(setOf(TagProblem.TOO_LONG), box.problems)
        assertEquals("Save keeps it too", box, box.committed())
        val shorter = box.typed("x".repeat(20))
        assertEquals("shortening it does not add it halfway", 3, shorter.tags.size)
        assertTrue(shorter.problems.isEmpty())
        assertEquals("x".repeat(20), shorter.committed().tags.last())
    }

    @Test fun `the tag typed after one that is too long does not run into it`() {
        listOf(",", "،", ";", "؛").forEach { separator ->
            val refused = TagInput(text = long).keys(separator)
            assertEquals(TagInput(text = "$long$separator"), refused)
            assertEquals(setOf(TagProblem.TOO_LONG), refused.problems)
            assertEquals("Save does not take it away", refused, refused.committed())
            assertEquals("", refused.query)
            assertEquals(TagInput(listOf("fiqh"), "$long$separator"), refused.keys(" fiqh$separator"))
            assertEquals("fiqh", refused.keys("fiqh").query)
            assertEquals("after Enter too", refused.copy(tags = listOf("fiqh")), refused.keys("fiqh").committed())
        }
        assertEquals("$long, #fiqh", TagInput(text = long).keys(" #fiqh").text)
    }

    @Test fun `the tag typed after one that has no room does not run into it`() {
        listOf(",", "،").forEach { separator ->
            val refused = full.keys("salah$separator")
            assertEquals("salah$separator", refused.text)
            val both = refused.keys("fiqh$separator")
            assertEquals("salah, fiqh$separator", both.text)
            assertEquals(full.tags.drop(2) + listOf("salah", "fiqh"), both.without("t1").without("t2").committed().tags)
        }
    }

    @Test fun `a pasted list that ends with a separator keeps it after what stays`() {
        assertEquals(TagInput(listOf("fiqh"), "$long،"), TagInput().typed("fiqh، $long، "))
        assertEquals("nothing stays, so no separator does", TagInput(listOf("fiqh")), TagInput().typed("fiqh, "))
    }

    @Test fun `tags beyond thirty stay in the box`() {
        val box = TagInput(full.tags.take(29)).typed("a, b, c")
        assertEquals(30, box.tags.size)
        assertEquals("b, c", box.text)
        assertEquals(setOf(TagProblem.TOO_MANY), box.problems)
        val room = box.without("t1").without("t2").committed()
        assertEquals(listOf("a", "b", "c"), room.tags.takeLast(3))
        assertEquals("", room.text)
    }

    @Test fun `both faults are told at once`() {
        assertEquals(setOf(TagProblem.TOO_LONG, TagProblem.TOO_MANY), full.typed("a, $long").problems)
        assertTrue("one that is there already is no fault", full.typed("T1").problems.isEmpty())
    }

    @Test fun `backspace takes the last tag only from an empty box`() {
        assertEquals(TagInput(listOf("a")), TagInput(listOf("a", "b")).withoutLast())
        val typing = TagInput(listOf("a", "b"), "c")
        assertSame(typing, typing.withoutLast())
    }

    @Test fun `a suggestion completes what is typed, or leaves it`() {
        val box = TagInput(listOf("a"), "fri")
        assertEquals("fri", box.query)
        assertEquals(TagInput(listOf("a", "Friday sermon")), box.pick("Friday sermon", replacesTyped = true))
        assertEquals(TagInput(listOf("a", "صلاة"), "fri"), box.pick("صلاة"))
        assertEquals(TagInput(listOf("a", "fiqh"), "$long,"), TagInput(listOf("a"), "$long, fi").pick("fiqh", replacesTyped = true))
        assertEquals(TagInput(listOf("fiqh"), "$long,"), TagInput(text = "$long #fi").pick("fiqh", replacesTyped = true))
    }

    @Test fun `a suggestion that is on the item already is not added twice`() {
        assertEquals(TagInput(listOf("Fiqh")), TagInput(listOf("Fiqh"), "fiq").pick("fiqh", replacesTyped = true))
    }

    @Test fun `add all stops at the limit`() {
        val box = TagInput(full.tags.take(28)).pickAll(listOf("t1", "a", "b", "c"))
        assertEquals(full.tags.take(28) + listOf("a", "b"), box.tags)
        assertTrue(box.isFull)
    }

    @Test fun `nothing is looked up for a text that can't be a tag`() {
        assertEquals("", TagInput(text = long).query)
        assertEquals("", TagInput(text = "fiqh, ").query)
        assertEquals("صلاة", TagInput(text = "#صلاة ").query)
        assertFalse("FIQH" in TagInput(listOf("salah")))
        assertTrue("FIQH" in TagInput(listOf("fiqh")))
    }
}
