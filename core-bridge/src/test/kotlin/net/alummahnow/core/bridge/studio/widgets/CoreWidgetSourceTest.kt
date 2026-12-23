package net.alummahnow.core.bridge.studio.widgets

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.studio.AnalyticsRange
import net.alummahnow.core.bridge.studio.AnalyticsWindow
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import net.alummahnow.core.bridge.studio.core.CoreWidgetSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreWidgetSourceTest {
    private val calls = mutableListOf<PathCall>()
    private val zone = ZoneId.of("America/New_York")
    private val window = AnalyticsWindow.last(7, LocalDate.of(2026, 12, 23), zone)

    private fun source(answer: (PathCall) -> String) = CoreWidgetSource({ Instant.parse("2026-12-23T17:00:00Z") }) { call ->
        calls += call
        answer(call)
    }

    @Test
    fun `the page and the widgets ask for the same days`() = runTest {
        val body = """{"totalViews":900,"recentMetrics":[
            {"date":"2026-12-22","views":3,"likes":1,"watchTime":60},{"date":"2026-12-23","views":4}]}"""
        val source = source { body }
        val days = source.days("c1", window, lifetime = false)
        val page = CoreStudioRepository({ error("unused") }, zone = { zone }, today = { LocalDate.of(2026, 12, 23) }) { call ->
            calls += call
            if (call.pathTemplate.endsWith(
                    "top-content"
                )
            ) {
                """{"success":true,"result":{"items":[{"videoId":"v1","title":"T","views":4}]}}"""
            } else {
                body
            }
        }.analytics("c1", AnalyticsRange.LAST_7)
        assertEquals(7L, WidgetSum.of(days.days).views)
        assertEquals(WidgetSum.of(days.days).views, page.periodViews)
        assertEquals(listOf("v1" to 4L), page.topVideos.map { it.videoId to it.views })
        val sent = calls.map { it.query.filterKeys { key -> key in setOf("dateFrom", "dateTo", "tz") } }.distinct()
        assertEquals(listOf(mapOf("dateFrom" to "2026-12-17", "dateTo" to "2026-12-23", "tz" to "America/New_York")), sent)
    }

    @Test
    fun `a private video leaves its title and picture on the server`() = runTest {
        val top = source {
            """{"success":true,"result":{"items":[
                {"videoId":"v1","title":"Open","thumbnailUrl":"https://i/1.jpg","isPublic":true,"views":9,"avgViewDuration":61.5},
                {"videoId":"v2","title":"Hidden","titleLocalized":{"ar":"x"},"thumbnailUrl":"https://i/2.jpg","isPublic":false,"views":5},
                {"videoId":"v3","title":"Nobody said","thumbnailUrl":"https://i/3.jpg","views":4}]}}"""
        }.top("c1", window, 6)
        assertEquals("Open", top[0].title)
        assertEquals(61.5, top[0].averageViewSeconds, 0.0)
        assertEquals(WidgetVideo("v2", isPublic = false, views = 5), top[1])
        assertEquals("not known to be public", WidgetVideo("v3", isPublic = false, views = 4), top[2])
        assertEquals("6", calls.single().query["limit"])
    }

    @Test
    fun `the latest video counts from the day it was published`() = runTest {
        val latest = source { call ->
            if (call.pathTemplate.endsWith("/content")) {
                """{"success":true,"result":{"items":[{"id":"v1","title":"New","isPublic":true,"dateCreated":"2026-12-23T02:00:00Z"}]}}"""
            } else {
                """{"views":70,"likes":7,"comments":2,"watchTime":600,"avgViewDuration":42,
                    "recentMetrics":[{"date":"2026-12-21","views":0},{"date":"2026-12-22","views":30},{"date":"2026-12-23","views":40}]}"""
            }
        }.latest("c1", window)
        assertEquals("v1", latest.video?.id)
        assertEquals("published in the evening of the 22nd in New York", listOf("2026-12-22", "2026-12-23"), latest.days.map { it.date })
        assertEquals(70L, latest.views)
        assertEquals("public", calls.first().query["visibility"])
        assertNull(source { """{"result":{"items":[]}}""" }.latest("c1", window).video)
    }

    @Test
    fun `the stream on air comes before the next one, and viewers only when they are counted`() = runTest {
        val rows = """{"success":true,"result":{"data":[
            {"id":"s0","title":"Old","status":"scheduled","scheduledStartTime":"2026-12-20T17:00:00Z"},
            {"id":"s1","title":"Later","status":"scheduled","scheduledStartTime":"2026-12-25T17:00:00Z"},
            {"id":"s2","title":"Sooner","status":"scheduled","scheduledStartTime":"2026-12-24T17:00:00Z","isPrivate":true},
            {"id":"s3","title":"Now","status":"%s","actualStartTime":"2026-12-23T16:20:00Z","isPrivate":false}]}}"""
        val live = source {
            if (it.pathTemplate.endsWith("/state")) """{"result":{"status":"live"}}""" else rows.replace("%s", "live")
        }.live("c1")
        assertEquals("s3" to "Now", live.onAir?.let { it.id to it.title })
        assertNull("no count is not zero", live.onAir?.viewers)
        assertNull(live.next)
        assertTrue(calls.all { it.headers == mapOf("channelId" to "c1") })
        val next = source { rows.replace("%s", "ended") }.live("c1")
        assertNull(next.onAir)
        assertEquals(WidgetStream("s2", isPrivate = true, startsAt = "2026-12-24T17:00:00Z"), next.next)
    }

    @Test
    fun `a stream keeps its title only when the server says it is public`() = runTest {
        suspend fun title(flags: String) = source {
            """{"result":[{"id":"s","title":"T","status":"scheduled","scheduledStartTime":"2026-12-24T17:00:00Z"$flags}]}"""
        }.live("c1").next?.title
        assertEquals("T", title(""","isPrivate":false"""))
        assertEquals("", title(""","isPrivate":true"""))
        assertEquals("", title(""))
        assertEquals("", title(""","isPrivate":false,"isHidden":true"""))
    }

    @Test
    fun `what a channel shows follows the role`() = runTest {
        val channels = source {
            """{"success":true,"result":[{"id":"a","name":"A","role":"owner"},
                {"id":"b","name":"B","role":"editor","capabilities":["video.edit","analytics.view"]},
                {"id":"c","name":"C","role":"moderator","capabilities":["comment.moderate"]}]}"""
        }.channels()
        assertEquals(listOf(true, true, false), channels.map { it.seesAnalytics })
        assertEquals(listOf(true, false, false), channels.map { it.seesLive })
        assertFalse(channels.any { it.name.isEmpty() })
    }

    @Test
    fun `shares are of all views, the rest of the countries together`() = runTest {
        val a = source {
            """{"traffic":{"totalViews":200,"sources":{"unknown":100,"search":60,"home":40},
                "countries":{"EG":80,"US":60,"MA":30,"FR":20,"other":10}}}"""
        }.audience("c1", window)
        assertEquals(listOf("search", "home", "unknown"), a.sourceRows().map { it.key })
        assertEquals(0.3, a.sourceRows().first().share, 1e-9)
        assertEquals(listOf("EG" to 80L, "US" to 60L, "MA" to 30L, "other" to 30L), a.countryRows(3).map { it.key to it.views })
    }
}
