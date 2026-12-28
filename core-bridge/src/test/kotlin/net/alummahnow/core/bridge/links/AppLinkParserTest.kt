package net.alummahnow.core.bridge.links

import net.alummahnow.core.bridge.studio.AnalyticsRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLinkParserTest {
    private val host = "videos.qa.alummahnow.net"
    private val shortHost = "qa.alummahnow.link"
    private fun parse(path: String) = AppLinkParser.parse("https://$host$path", host, shortHost)

    @Test fun `video in en, ar and without a locale`() {
        assertEquals(AppLink.Video("v1", "en"), parse("/en/video/v1"))
        assertEquals(AppLink.Video("v1", "ar"), parse("/ar/video/v1?t=30"))
        assertEquals(AppLink.Video("v1"), parse("/video/v1"))
    }

    @Test fun `shorts, live, playlist and post`() {
        assertEquals(AppLink.Short("s1", "ar"), parse("/ar/shorts/s1"))
        assertEquals(AppLink.Short("s1"), parse("/shorts/s1/"))
        assertEquals(AppLink.Live("l1", "en"), parse("/en/live/l1"))
        assertEquals(AppLink.Live("l1"), parse("/live/l1"))
        assertNull(parse("/live"))
        assertEquals(AppLink.Live("str1", "en"), parse("/en/live/str1"))
        assertEquals(AppLink.Live("str1"), parse("/live/str1"))
        assertEquals(AppLink.Playlist("p1", "en"), parse("/en/playlist/p1"))
        assertEquals(AppLink.Post("x1", "ar"), parse("/ar/post/x1"))
        assertEquals(AppLink.Post("x1"), parse("/post/x1"))
    }

    @Test fun `channel handles, Latin and percent-encoded Arabic, with or without a tab`() {
        assertEquals(AppLink.Channel("alummah", "en"), parse("/en/@alummah"))
        assertEquals(AppLink.Channel("alummah"), parse("/@alummah/videos"))
        assertEquals(AppLink.Channel("قناة", "ar"), parse("/ar/@%D9%82%D9%86%D8%A7%D8%A9"))
        assertNull(parse("/en/@"))
    }

    @Test fun `short links parse across video, short, live, channel, post and playlist`() {
        val inv = AppLinkParser.parseInvocation("https://$shortHost/v/vid_123?t=95&list=pl_1&index=2&lang=ar", host, shortHost)
        assertEquals(AppLink.Video("vid_123", "ar"), inv?.link)
        assertEquals(95L, inv?.startSeconds)
        assertEquals("pl_1", inv?.playlistId)
        assertEquals(2, inv?.playlistIndex)
        assertEquals("ar", inv?.lang)

        assertEquals(AppLink.Short("sh_9"), AppLinkParser.parse("https://$shortHost/s/sh_9", host, shortHost))
        assertEquals(AppLink.Live("str_5", "ar"), AppLinkParser.parse("https://$shortHost/e/str_5?lang=ar", host, shortHost))
        assertEquals(
            AppLink.Channel("الأمة", "ar"),
            AppLinkParser.parse("https://$shortHost/@%D8%A7%D9%84%D8%A3%D9%85%D8%A9?lang=ar", host, shortHost)
        )
        assertEquals(AppLink.ChannelId("ch_42"), AppLinkParser.parse("https://$shortHost/c/ch_42", host, shortHost))
        assertEquals(AppLink.Post("po_7"), AppLinkParser.parse("https://$shortHost/p/po_7", host, shortHost))
        assertEquals(AppLink.Playlist("pl_8"), AppLinkParser.parse("https://$shortHost/l/pl_8", host, shortHost))
    }

    @Test fun `links built by ShortLinks open the same target`() {
        val url = ShortLinks.shareUrl(
            ShortLinks.Target(ShortLinks.Kind.VIDEO, "vid_1"),
            "https://videos.qa.alummahnow.net",
            fallback = "https://videos.qa.alummahnow.net/en/video/vid_1",
            language = "ar",
            isPrivate = false,
            startSeconds = 95
        )!!
        val inv = AppLinkParser.parseInvocation(url, host, shortHost)
        assertEquals(AppLink.Video("vid_1", "ar"), inv?.link)
        assertEquals(95L, inv?.startSeconds)
    }

    @Test fun `timestamp parser accepts seconds and hms notation within 24h`() {
        assertEquals(42L, ShortLinks.parseTimestampSeconds("42"))
        assertEquals(90L, ShortLinks.parseTimestampSeconds("1m30s"))
        assertEquals(3723L, ShortLinks.parseTimestampSeconds("1h2m3s"))
        assertNull(ShortLinks.parseTimestampSeconds("0"))
        assertNull(ShortLinks.parseTimestampSeconds("90000"))
        assertNull(ShortLinks.parseTimestampSeconds("abc"))
    }

    @Test fun `auth callback keeps the raw query`() {
        assertEquals(AppLink.AuthCallback("code=abc&state=xyz"), parse("/app/auth/callback?code=abc&state=xyz"))
        assertEquals(AppLink.AuthCallback(null), parse("/app/auth/callback"))
        assertNull(parse("/app/auth/callback/extra"))
        assertNull(parse("/en/app/auth/callback"))
    }

    @Test fun `studio routes map to channel, section and video`() {
        assertEquals(AppLink.Studio(), parse("/app/studio"))
        assertEquals(AppLink.Studio("ch1", StudioSection.DASHBOARD), parse("/app/studio/ch1"))
        assertEquals(AppLink.Studio("ch1", StudioSection.DASHBOARD, lang = "en"), parse("/en/studio/ch1/dashboard"))
        assertEquals(AppLink.Studio("ch1", StudioSection.ANALYTICS, lang = "ar"), parse("/ar/studio/ch1/analytics"))
        assertEquals(AppLink.Studio("ch1", StudioSection.CONTENT, lang = "en"), parse("/en/studio/ch1/content/videos"))
        assertEquals(AppLink.Studio("ch1", StudioSection.CONTENT, "v9", "ar"), parse("/ar/studio/ch1/content/videos/v9/edit"))
        assertEquals(AppLink.Studio(videoId = "v9", lang = "en"), parse("/en/studio/video/v9/edit"))
        assertEquals(AppLink.Studio(lang = "en"), parse("/en/studio/go/upload"))
        assertEquals(AppLink.Studio("ch1", lang = "en"), parse("/en/studio/ch1/site"))
        assertEquals(AppLink.Studio("ch1", StudioSection.PERMISSIONS, lang = "ar"), parse("/ar/studio/ch1/settings/permissions"))
        assertEquals(AppLink.Studio("ch1", lang = "en"), parse("/en/studio/ch1/settings/customization"))
    }

    @Test fun `a live stream of a channel`() {
        val stream = AppLink.Studio("ch1", StudioSection.LIVE, lang = "ar", streamId = "s1")
        assertEquals(stream, parse("/ar/studio/ch1/content/live/s1"))
        val list = AppLink.Studio("ch1", StudioSection.CONTENT, lang = "ar")
        assertEquals("the list is not one stream", list, parse("/ar/studio/ch1/content/live"))
        assertEquals("an id that could forge a route", list, parse("/ar/studio/ch1/content/live/s%2F1"))
    }

    @Test fun `a widget opens Analytics with its own period`() {
        val analytics = AppLink.Studio("ch1", StudioSection.ANALYTICS, lang = "ar")
        assertEquals(analytics.copy(range = AnalyticsRange.LAST_90), parse("/ar/studio/ch1/analytics?period=90"))
        assertEquals("not a period the page has", analytics, parse("/ar/studio/ch1/analytics?period=5"))
        assertEquals(AppLink.Studio("ch1", StudioSection.DASHBOARD, lang = "en"), parse("/en/studio/ch1/dashboard?period=7"))
    }

    @Test fun `studio is only claimed with a locale or under app`() {
        assertNull(parse("/studio/ch1"))
    }

    @Test fun `other hosts, http, unknown paths and junk are ignored`() {
        assertNull(AppLinkParser.parse("https://videos.alummahnow.net/en/video/v1", host, shortHost))
        assertNull(AppLinkParser.parse("http://$host/en/video/v1", host, shortHost))
        assertNull(AppLinkParser.parse("https://evil.example/$host/en/video/v1", host, shortHost))
        assertNull(parse("/en/video"))
        assertNull(parse("/en/library"))
        assertNull(parse("/"))
        assertNull(AppLinkParser.parse("not a url ::", host, shortHost))
    }

    @Test fun `host match ignores case`() {
        assertEquals(AppLink.Video("v1", "en"), AppLinkParser.parse("https://VIDEOS.QA.alummahnow.net/en/video/v1", host, shortHost))
    }

    @Test fun `custom scheme watch links still work`() {
        assertEquals(AppLink.Video("v1"), AppLinkParser.parse("alummahnow://watch/v1", host, shortHost))
        assertNull(AppLinkParser.parse("alummahnow://other/v1", host, shortHost))
    }

    @Test fun `ids that could forge an in-app route are refused`() {
        assertNull(parse("/en/video/a%2Fb"))
        assertNull(parse("/en/video/a%3Fb=1"))
        assertNull(parse("/shorts/%25"))
        assertNull(AppLinkParser.parse("https://$shortHost/v/a%2Fb", host, shortHost))
        assertNull(AppLinkParser.parse("alummahnow://watch/a%2F..", host, shortHost))
        assertNull(parse("/en/@a%2Fb"))
        assertEquals(AppLink.Studio(lang = "en"), parse("/en/studio/a%2Fb/content"))
        assertEquals(AppLink.Studio("ch1", StudioSection.CONTENT, lang = "en"), parse("/en/studio/ch1/content/videos/x%3Fy"))
    }

    @Test fun `an invitation to collaborate, a channel's invitations and their settings`() {
        assertEquals(
            AppLink.Studio(section = StudioSection.COLLABORATIONS, lang = "en", collaborationId = "i1"),
            parse("/en/studio/collaborations/i1")
        )
        assertEquals(
            AppLink.Studio(section = StudioSection.COLLABORATIONS, lang = "ar", collaborationId = "i1"),
            parse("/ar/studio/collaborations/i1")
        )
        assertEquals(AppLink.Studio("ch1", StudioSection.COLLABORATIONS, lang = "en"), parse("/en/studio/ch1/content/collaborations"))
        assertEquals(
            AppLink.Studio("ch1", StudioSection.COLLABORATION_SETTINGS, lang = "ar"),
            parse("/ar/studio/ch1/settings/collaborations")
        )
        assertEquals(AppLink.Studio("ch1", StudioSection.CONTENT, lang = "en"), parse("/en/studio/ch1/content/videos"))
    }
}
