package net.alummahnow.core.bridge.viewer

import net.alummahnow.core.TokenSource

/**
 * The token source of the guest client: no account, no token. Public reads (comments, posts, live chat state) go out
 * without `Authorization`, as on the website for a visitor; a write through it is refused (401) and asks to sign in.
 */
object GuestTokens : TokenSource {
    override fun accessToken(): String? = null
    override fun refresh(): String? = null
}
