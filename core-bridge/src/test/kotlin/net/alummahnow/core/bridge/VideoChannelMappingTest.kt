package net.alummahnow.core.bridge

import kotlinx.serialization.json.Json
import net.alummahnow.core.bridge.catalog.PlaylistDetails
import net.alummahnow.core.bridge.internal.VideoDto
import net.alummahnow.core.bridge.internal.toDetail
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `GET /api/videos/{id}` carries the channel's names, logo, badge and owner; the watch page shows them as the web does. */
class VideoChannelMappingTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun `video payload maps the channel row fields`() {
        val dto = json.decodeFromString<VideoDto>(
            """
            {"id":"v1","title":"Ihya","channelId":"c1","channelName":"Ahmad","channelNameLocalized":{"en":"Ahmad","ar":"أحمد"},
             "channelAvatarUrl":"https://cdn.example/a.png","channelIsVerified":true,"userId":"u1","commentsCount":4,
             "dateCreated":"2026-12-01T10:00:00Z","publishedAt":"2026-12-02T10:00:00Z","playUrl":"https://cdn.example/p.m3u8"}
            """.trimIndent()
        )
        val detail = dto.toDetail()
        assertEquals("أحمد", detail.summary.channelLabel("ar"))
        assertEquals("Ahmad", detail.summary.channelLabel("en"))
        assertEquals("https://cdn.example/a.png", detail.summary.channelAvatarUrl)
        assertTrue(detail.summary.channelVerified)
        assertEquals("u1", detail.ownerUserId)
        assertEquals(4L, detail.commentsCount)
        // The website's publishedDateOf: the publish date once recorded, else the upload.
        assertEquals("2026-12-02T10:00:00Z", detail.summary.publishedAt)
    }

    @Test fun `older payloads fall back to the upload date and no logo`() {
        val dto = json.decodeFromString<VideoDto>(
            """{"id":"v1","channelName":"X","channelAvatarUrl":"","dateCreated":"2026-12-01T10:00:00Z"}"""
        )
        val summary = dto.toDetail().summary
        assertEquals("2026-12-01T10:00:00Z", summary.publishedAt)
        assertNull(summary.channelAvatarUrl)
    }

    @Test fun `a playlist's videos take the channel name the server puts on the playlist`() {
        val videos = json.decodeFromString<PlaylistDetails>(
            """
            {"id":"p1","title":"Tafsir","channelId":"c1","channelName":"Ahmad","channelNameLocalized":{"ar":"أحمد"},
             "videoItems":[{"id":"v1","title":"One","channelId":"c1","channelName":""},
              {"id":"v2","title":"Two","channelId":"c2","channelName":""}]}
            """.trimIndent()
        ).videos()
        assertEquals("Ahmad", videos[0].channelName)
        assertEquals("أحمد", videos[0].channelLabel("ar"))
        assertNull(videos[1].channelName)
    }

    @Test fun `channel label falls back like the website`() {
        fun summary(name: String?, names: Map<String, String>) = VideoSummary(
            "v", LocalizedText.of("t"), null, null, 0, "c", name, null, null,
            localizedChannelName = name?.let { LocalizedText(it, names) } ?: LocalizedText("", names)
        )
        assertEquals("Default", summary("Default", mapOf("ar" to " ")).channelLabel("ar"))
        assertEquals("قناة", summary(null, mapOf("ar" to "قناة")).channelLabel("en"))
        assertNull(summary(null, emptyMap()).channelLabel("ar"))
    }

    @Test fun `download is offered only as the website's isWatchDownloadAvailable allows`() {
        fun detail(extra: String) = json.decodeFromString<VideoDto>(
            """{"id":"v1","playUrl":"https://cdn.example/p.m3u8","allowDownloads":true,"contentUrl":"https://cdn.example/v.mp4"$extra}"""
        ).toDetail()
        assertTrue(detail("").downloadable)
        assertTrue(detail(""","isPublic":true""").downloadable)
        assertFalse(detail(""","isPublic":false""").downloadable)
        assertFalse(detail(""","isUnlisted":true""").downloadable)
        assertFalse(detail(""","isLive":true""").downloadable)
        assertFalse(detail(""","allowDownloads":false""").downloadable)
        assertFalse(detail(""","contentUrl":"" """).downloadable)
    }
}
