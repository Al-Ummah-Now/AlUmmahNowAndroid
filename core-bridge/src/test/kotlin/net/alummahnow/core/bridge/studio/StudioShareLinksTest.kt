package net.alummahnow.core.bridge.studio

import org.junit.Assert.assertEquals
import org.junit.Test

/** Studio's channel Share gives the link the web's channel Share copies (shared-types `shortLinkUrl`). */
class StudioShareLinksTest {
    private val qa = "videos.qa.alummahnow.net"
    private val prod = "videos.alummahnow.net"

    @Test
    fun `a channel shares its handle, else its id`() {
        val handle = StudioChannel("c1", "Seerah", handle = "seerah.media")
        assertEquals("https://alummahnow.link/@seerah.media", StudioShareLinks.channel(handle, prod, "en"))
        assertEquals("https://qa.alummahnow.link/@seerah.media?lang=ar", StudioShareLinks.channel(handle, qa, "ar"))
        assertEquals("https://alummahnow.link/@seerah.media", StudioShareLinks.channel(handle.copy(handle = "@seerah.media"), prod, "en"))
        assertEquals("https://alummahnow.link/c/c1?lang=ar", StudioShareLinks.channel(handle.copy(handle = null), prod, "ar"))
        assertEquals("https://alummahnow.link/c/c1", StudioShareLinks.channel(handle.copy(handle = ""), prod, "en"))
    }

    @Test
    fun `an Arabic handle shares the channel page, as the web does`() {
        val arabic = StudioChannel("c1", "السيرة", handle = "السيرة")
        assertEquals(
            "https://videos.alummahnow.net/ar/@%D8%A7%D9%84%D8%B3%D9%8A%D8%B1%D8%A9",
            StudioShareLinks.channel(arabic, prod, "ar")
        )
    }

    @Test
    fun `a host with no short links shares the page`() {
        val channel = StudioChannel("c1", "Seerah")
        assertEquals("https://localhost:3000/en/channels/c1", StudioShareLinks.channel(channel, "localhost:3000", "en"))
        assertEquals("https://localhost:3000/ar/@seerah", StudioShareLinks.channel(channel.copy(handle = "seerah"), "localhost:3000", "ar"))
    }

    @Test
    fun `any other language is English`() {
        assertEquals("https://alummahnow.link/c/c1", StudioShareLinks.channel(StudioChannel("c1", "Seerah"), prod, "fr"))
    }
}
