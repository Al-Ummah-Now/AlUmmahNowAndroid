package net.alummahnow.feature.viewer.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShownQueryTest {
    @Test fun `a short query is shown as typed, on one line`() {
        assertEquals("zzqqxx", shownQuery("zzqqxx"))
        assertEquals("سورة الكهف", shownQuery("  سورة\n  الكهف "))
        assertEquals("a".repeat(40), shownQuery("a".repeat(40)))
    }

    @Test fun `a long query is cut with an ellipsis`() {
        assertEquals("a".repeat(40) + "…", shownQuery("a".repeat(41)))
    }

    @Test fun `a letter keeps its marks`() {
        val shown = shownQuery("بِ".repeat(50))
        assertTrue(shown, shown.removeSuffix("…").endsWith("بِ"))
        assertEquals("بِ".repeat(40) + "…", shown)
    }
}
