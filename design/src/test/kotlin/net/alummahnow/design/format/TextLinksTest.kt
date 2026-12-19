package net.alummahnow.design.format

import org.junit.Assert.assertEquals
import org.junit.Test

/** The website's `comment-timestamps.ts` cases, plus links in descriptions. */
class TextLinksTest {
    private fun times(text: String, max: Long? = null) =
        TextLinks.split(text, max).filterIsInstance<TextPiece.Time>().map { it.value to it.seconds }

    @Test fun `minutes and hours become times`() {
        assertEquals(listOf("12:34" to 754L, "1:02:03" to 3723L), times("see 12:34 and 1:02:03"))
        assertEquals(listOf("0:05" to 5L), times("0:05"))
    }

    @Test fun `numbers inside longer runs and out of range fields stay text`() {
        assertEquals(emptyList<Pair<String, Long>>(), times("1:2345 a:12:30 12:345 3:61"))
        assertEquals(emptyList<Pair<String, Long>>(), times("1:75:00"))
        // 10:30am is still a time on the website.
        assertEquals(listOf("10:30" to 630L), times("10:30am"))
    }

    @Test fun `times past the end of the video stay text`() {
        assertEquals(listOf("1:00" to 60L), times("1:00 and 9:00", max = 120))
    }

    @Test fun `links keep trailing punctuation as text and times inside them stay part of the link`() {
        val pieces = TextLinks.split("Read https://example.com/a?t=1:20. Then 2:00، شكرا")
        assertEquals(
            listOf(
                TextPiece.Plain("Read "),
                TextPiece.Link("https://example.com/a?t=1:20"),
                TextPiece.Plain(". Then "),
                TextPiece.Time("2:00", 120),
                TextPiece.Plain("، شكرا")
            ),
            pieces
        )
    }

    @Test fun `kinds can be left out`() {
        assertEquals(
            listOf(TextPiece.Plain("at 1:00 https://a.example")),
            TextLinks.split("at 1:00 https://a.example", times = false, links = false)
        )
    }
}
