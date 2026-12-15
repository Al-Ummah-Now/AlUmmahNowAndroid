package net.alummahnow.core.bridge.studio

import java.net.URLEncoder
import net.alummahnow.core.bridge.links.ShortLinks

/**
 * The link Studio's Share gives for a channel: the one the web's channel Share copies (shared-types `shortLinkUrl`):
 * `/@handle`, else `/c/<id>`, with `?lang=ar` on Arabic and nothing on English. Where the environment has no short-link
 * host, or the short-link Worker would refuse the handle (an Arabic one), the channel page itself, as the web's
 * `channelPath` (`/{locale}/@handle`, else `/{locale}/channels/<id>`).
 */
object StudioShareLinks {
    fun channel(channel: StudioChannel, webHost: String, language: String): String {
        val lang = if (language == "ar") "ar" else "en"
        val handle = channel.handle?.removePrefix("@")?.takeIf { it.isNotEmpty() }
        val page = "https://$webHost/$lang/" +
            if (handle != null) "@${encode(handle)}" else "channels/${encode(channel.id)}"
        return ShortLinks.shareUrl(ShortLinks.Target.channel(channel.id, handle), webHost, page, lang, isPrivate = false)
            ?: page
    }

    private fun encode(segment: String): String = URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
}
