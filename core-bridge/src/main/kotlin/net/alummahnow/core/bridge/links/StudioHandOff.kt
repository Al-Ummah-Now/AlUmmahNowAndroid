package net.alummahnow.core.bridge.links

/**
 * How the viewer opens Studio on the same device: the Studio page's own address (`/{lang}/studio[/{channel}]`), and
 * beside it, as intent extras, the account the person uses in the viewer and whether Upload was tapped. Never a token:
 * Studio opens its own sign-in of that account, or says who is signed in there. A Studio that does not know the extras
 * yet opens the page.
 */
data class StudioHandOff(val url: String, val accountId: String?, val upload: Boolean) {
    companion object {
        const val EXTRA_ACCOUNT = "net.alummahnow.studio.ACCOUNT"
        const val EXTRA_UPLOAD = "net.alummahnow.studio.UPLOAD"
    }
}
