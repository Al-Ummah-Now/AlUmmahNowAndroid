package net.alummahnow.design.format

import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AunFormatE22Test {
    private val en = Locale.ENGLISH
    private val ar = Locale.forLanguageTag("ar")

    @Test fun `badgeCap9 uses Eastern Arabic numerals and caps at 9 plus`() {
        assertNull(AunFormat.badgeCap9(0, en))
        assertNull(AunFormat.badgeCap9(-2, ar))
        assertEquals("4", AunFormat.badgeCap9(4, en))
        assertEquals("٤", AunFormat.badgeCap9(4, ar))
        assertEquals("9", AunFormat.badgeCap9(9, en))
        assertEquals("٩", AunFormat.badgeCap9(9, ar))
        assertEquals("9+", AunFormat.badgeCap9(10, en))
        assertEquals("٩+", AunFormat.badgeCap9(25, ar))
    }

    @Test fun `minuteOfDay formats 24h clock in English and Eastern Arabic numerals`() {
        assertEquals("22:00", AunFormat.minuteOfDay(1320, en))
        assertEquals("٢٢:٠٠", AunFormat.minuteOfDay(1320, ar))
        assertEquals("06:05", AunFormat.minuteOfDay(365, en))
        assertEquals("٠٦:٠٥", AunFormat.minuteOfDay(365, ar))
    }

    @Test fun `short dates for list rows, with the year only when it is another one`() {
        val now = ZonedDateTime.of(2026, 12, 22, 9, 0, 0, 0, ZoneOffset.UTC)
        val at = ZonedDateTime.of(2026, 12, 25, 13, 0, 0, 0, ZoneOffset.UTC)
        assertEquals("Dec 25", AunFormat.shortDate(at, now, en))
        assertEquals("٢٥ ديسمبر", AunFormat.shortDate(at, now, ar))
        assertEquals("Dec 25, 1:00 PM", AunFormat.shortDateTime(at, now, en))
        assertEquals("٢٥ ديسمبر، ١:٠٠ م", AunFormat.shortDateTime(at, now, ar))
        assertEquals("Dec 25, 2025", AunFormat.shortDate(at.minusYears(1), now, en))
        assertEquals("٢٥ ديسمبر ٢٠٢٥", AunFormat.shortDate(at.minusYears(1), now, ar))
    }
}
