package net.alummahnow.feature.watch

import net.alummahnow.core.bridge.links.ShortLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The website's share addresses (`lib/embed/snippets.ts`) and playlist order (`usePlaylistPlayback`). */
class WatchShareAndQueueTest {
    private val host = "https://www.alummahnow.net/"

    @Test fun `watch page and embed addresses match the website`() {
        assertEquals("https://www.alummahnow.net/ar/video/v1", ShareLinks.watchPageUrl(host, "ar", "v1", 0, null))
        assertEquals(
            "https://www.alummahnow.net/en/video/v1?list=pl1&index=2&t=75",
            ShareLinks.watchPageUrl(host, "en", "v1", 75, ShortLinks.PublicPlaylist("pl1", 2))
        )
        assertEquals("https://www.alummahnow.net/embed/v/v1?start=75&lang=ar", ShareLinks.embedUrl(host, "v1", 75, "ar"))
        assertEquals("https://www.alummahnow.net/embed/v/v1", ShareLinks.embedUrl(host, "v1", 0, "en"))
    }

    @Test fun `embed code is the website's, with the title escaped`() {
        assertEquals(
            "<iframe src=\"https://x.example/embed/v/v1\" width=\"560\" height=\"315\" title=\"A &quot;b&quot; &amp; c\" " +
                "frameborder=\"0\" loading=\"lazy\" allow=\"autoplay; fullscreen; picture-in-picture; encrypted-media\" allowfullscreen " +
                "referrerpolicy=\"strict-origin-when-cross-origin\"></iframe>",
            ShareLinks.iframe("https://x.example/embed/v/v1", 560, 315, "A \"b\" & c")
        )
    }

    @Test fun `share buttons encode like encodeURIComponent`() {
        val targets = ShareLinks.targets("https://s.example/v/1", "تفسير (١)", "https://s.example/v/1?card=player").toMap()
        assertEquals(
            "https://wa.me/?text=%D8%AA%D9%81%D8%B3%D9%8A%D8%B1%20(%D9%A1)%20https%3A%2F%2Fs.example%2Fv%2F1",
            targets[ShareTarget.WHATSAPP]
        )
        assertEquals(
            "https://x.com/intent/post?url=https%3A%2F%2Fs.example%2Fv%2F1%3Fcard%3Dplayer&text=%D8%AA%D9%81%D8%B3%D9%8A%D8%B1%20(%D9%A1)",
            targets[ShareTarget.X]
        )
        assertEquals(
            "mailto:?subject=%D8%AA%D9%81%D8%B3%D9%8A%D8%B1%20(%D9%A1)&body=https%3A%2F%2Fs.example%2Fv%2F1",
            targets[ShareTarget.EMAIL]
        )
        assertEquals("https://a.example/v?x=1&card=player", ShareLinks.xPlayerUrl("https://a.example/v?x=1"))
    }

    @Test fun `next and previous follow the saved order, and Loop wraps`() {
        val videos = sampleVideos
        val middle = PlaylistQueue(videos, videos[1].id, PlaylistChoices())
        assertEquals(1, middle.position)
        assertEquals(videos[2].id, middle.next?.id)
        assertEquals(videos[0].id, middle.previous?.id)
        val last = PlaylistQueue(videos, videos[2].id, PlaylistChoices())
        assertNull(last.next)
        assertEquals(videos[0].id, PlaylistQueue(videos, videos[2].id, PlaylistChoices(loop = true)).next?.id)
        assertNull(PlaylistQueue(videos, videos[0].id, PlaylistChoices()).previous)
    }

    @Test fun `a video outside the list starts it, and Shuffle keeps one order`() {
        val videos = sampleVideos
        val outside = PlaylistQueue(videos, "other", PlaylistChoices())
        assertNull(outside.position)
        assertEquals(videos[0].id, outside.next?.id)
        val shuffled = PlaylistChoices(shuffle = true, seed = 7)
        val visited = mutableListOf(videos[0].id)
        var at = videos[0].id
        repeat(videos.size) {
            val next = PlaylistQueue(videos, at, shuffled.copy(loop = true)).next ?: return@repeat
            at = next.id
            visited += at
        }
        // Every video once before the order comes round again.
        assertEquals(videos.map { it.id }.toSet(), visited.take(videos.size).toSet())
    }
}
