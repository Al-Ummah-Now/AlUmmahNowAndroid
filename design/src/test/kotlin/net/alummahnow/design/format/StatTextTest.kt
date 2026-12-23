package net.alummahnow.design.format

import android.content.res.Resources
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class StatTextTest {
    private fun resources(arabic: Boolean): Resources {
        RuntimeEnvironment.setQualifiers(if (arabic) "ar-ldrtl" else "en-ldltr")
        return RuntimeEnvironment.getApplication().resources
    }

    @Test
    fun `counts and views read as they do on the pages`() {
        val en = resources(arabic = false)
        assertEquals(listOf("0", "950", "1.2K", "3.4M"), listOf(0L, 950L, 1_250L, 3_400_000L).map { en.compactCount(it) })
        assertEquals(listOf("No views", "1 view", "15.6K views"), listOf(0L, 1L, 15_600L).map { en.viewsLabel(it) })
        val ar = resources(arabic = true)
        assertEquals(
            listOf("٩٥٠", "ألف", "ألفان", "١٢ ألفًا", "١٥٫٦ ألف"),
            listOf(950L, 1_000L, 2_000L, 12_000L, 15_600L).map {
                ar.compactCount(it)
            }
        )
        assertEquals("ألفا مشاهدة", ar.viewsLabel(2_000))
        assertEquals("١٥٫٦ ألف مشاهدة", ar.viewsLabel(15_600))
    }

    @Test
    fun `watch time is in hours from two hours on`() {
        val en = resources(arabic = false)
        assertEquals("119.9 min", en.watchTimeLabel(7_194.0).plain())
        assertEquals("2 hr", en.watchTimeLabel(7_200.0).plain())
        assertEquals("0.5 hr", en.watchTimeLabel(1_800.0, hours = true).plain())
        assertEquals("٣٤٫٥ س", resources(arabic = true).watchTimeLabel(124_200.0).plain())
    }

    @Test
    fun `how long and what time`() {
        val at = ZonedDateTime.of(2026, 12, 23, 12, 5, 0, 0, ZoneId.of("America/New_York"))
        val en = resources(arabic = false)
        assertEquals(listOf("1 min", "42 min", "1 hr", "1 hr 5 min"), listOf(5L, 2_520L, 3_600L, 3_900L).map { en.lastedLabel(it).plain() })
        assertEquals("12:05 PM", en.clockLabel(at).plain())
        val ar = resources(arabic = true)
        assertEquals("١ س ٥ د", ar.lastedLabel(3_900).plain())
        assertEquals("١٢:٠٥ م", ar.clockLabel(at).plain())
    }

    private fun String.plain() = replace('\u00A0', ' ').replace('\u202F', ' ')
}
