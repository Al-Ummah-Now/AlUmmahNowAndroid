package net.alummahnow.core.bridge

/**
 * Public help, contact, privacy, terms and guidelines URLs opened from Viewer and Studio apps
 * (Play UGC and User Data policies; App Store 1.2 and 5.1.1(i)). They are the build's brand's own pages.
 */
object SupportLinks {
    /** There is no default site: a build whose videos host is not its brand's is a bug. */
    private fun link(page: String, language: String, webHost: String): String {
        val site = requireNotNull(BuildBrand.siteOfWeb(webHost)) { "not a videos host" }
        return site.links.getValue(page).replace("{lang}", if (language.lowercase().startsWith("ar")) "ar" else "en")
    }

    fun helpUrl(language: String, webHost: String): String = link("help", language, webHost)

    fun contactUrl(language: String, webHost: String): String = link("contact", language, webHost)

    fun communityGuidelinesUrl(language: String, webHost: String): String = link("guidelines", language, webHost)

    fun privacyUrl(language: String, webHost: String): String = link("privacy", language, webHost)

    /** The site's own upgrade page. Only while the server says it is on ([net.alummahnow.core.bridge.studio.UpgradeMode]). */
    fun upgradeUrl(language: String, webHost: String): String =
        "https://$webHost/${if (language.lowercase().startsWith("ar")) "ar" else "en"}/upgrade"

    fun termsUrl(language: String, webHost: String): String = link("terms", language, webHost)
}
