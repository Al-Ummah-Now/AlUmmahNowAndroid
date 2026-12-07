package net.alummahnow.viewer.instant

import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstantWatchTest {
    private val webHost = "videos.qa.alummahnow.net"
    private val shortHost = "qa.alummahnow.link"

    @Test fun `resolves shared video and short links with optional timestamp`() {
        val fromShort = InstantInvocation.resolve("https://$shortHost/v/vid_42?t=90&lang=ar", webHost, shortHost)
        assertEquals(InstantInvocation(videoId = "vid_42", startSeconds = 90L, lang = "ar"), fromShort)

        val fromWeb = InstantInvocation.resolve("https://$webHost/en/shorts/sh_7", webHost, shortHost)
        assertEquals(InstantInvocation(videoId = "sh_7", startSeconds = null, lang = "en"), fromWeb)

        assertNull(InstantInvocation.resolve("https://$shortHost/c/ch_1", webHost, shortHost))
        assertNull(InstantInvocation.resolve("https://evil.example/v/vid_42", webHost, shortHost))
    }

    private fun detail(category: String? = null, playUrl: String? = "https://cdn.example/master.m3u8", isReady: Boolean = true) =
        VideoDetail(
            summary = VideoSummary(
                id = "v1",
                title = LocalizedText.of("Title"),
                thumbnailUrl = null,
                durationSeconds = 60L,
                views = 10L,
                channelId = "ch1",
                channelName = "Channel",
                publishedAt = null,
                category = category
            ),
            description = LocalizedText.of(""),
            playUrl = playUrl,
            availableResolutions = emptyList(),
            chapters = emptyList(),
            subtitles = emptyList(),
            likes = 0L,
            tags = emptyList(),
            isLive = false,
            isReady = isReady
        )

    @Test fun `kids category hides store install prompt`() {
        assertTrue(InstantInvocation.isKidsSafeOnly(detail("islamic_kids")))
        assertFalse(InstantInvocation.isKidsSafeOnly(detail("quran_tafsir")))
    }

    @Test fun `a video without a play url or still processing is shown, never handed to the player`() {
        assertTrue(InstantState.of(detail()) is InstantState.Playable)
        assertTrue(InstantState.of(detail(playUrl = null)) is InstantState.NotPlayable)
        assertTrue(InstantState.of(detail(playUrl = " ")) is InstantState.NotPlayable)
        assertTrue(InstantState.of(detail(isReady = false)) is InstantState.NotPlayable)
    }

    @Test fun `network errors can be retried, other failures read as not available`() {
        assertEquals(InstantState.Failed(network = true), InstantState.of(CoreError.Network(java.io.IOException("offline"))))
        assertEquals(InstantState.Failed(network = false), InstantState.of(CoreError.NotFound("video")))
    }
}
