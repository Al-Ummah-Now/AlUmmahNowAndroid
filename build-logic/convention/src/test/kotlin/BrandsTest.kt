import groovy.json.JsonSlurper
import java.io.File
import java.nio.file.Files
import org.gradle.api.GradleException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandsTest {
    private val folder = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "brands") }.first { File(it, "brands.json").isFile }
    private val catalog = BrandCatalog.load(folder)
    private val ours = catalog.brand(DEFAULT_BRAND)

    // Installed apps depend on these. A change signs people out, loses their drafts and downloads, or breaks links.
    @Test fun `Al Ummah Now keeps its application IDs and schemes`() {
        assertEquals(
            listOf("net.alummahnow.app", "net.alummahnow.tv", "net.alummahnow.studio"),
            listOf("viewer", "tv", "studio").map(ours::applicationId)
        )
        assertEquals("net.alummahnow.admin", catalog.sharedApplicationId("admin"))
        assertEquals(".qa", catalog.qaSuffix)
        assertEquals(listOf("alummahnow", "alummahnow-studio"), listOf("viewer", "studio").map(ours::urlScheme))
        assertEquals("alummahnow-admin", catalog.sharedUrlScheme("admin"))
    }

    // Turn this on only when Studio's Google Play page opens for everyone: the viewer then offers it.
    @Test fun `Studio is not public on Google Play yet`() = assertFalse(ours.isPublished("studio"))

    @Test fun `Al Ummah Now keeps its hosts and sign-in clients`() {
        val hosts = listOf("web", "api", "adminApi", "auth", "shortLinks", "realtime")
        val production = ours.environment("production")
        assertEquals(
            listOf(
                "videos.alummahnow.net",
                "videos.api.alummahnow.net",
                "admin.api.alummahnow.net",
                "auth.alummahnow.net",
                "alummahnow.link",
                "realtime.alummahnow.net"
            ),
            hosts.map(production::host)
        )
        assertEquals("alummahnow.net", production.passkeyDomain)
        val qa = ours.environment("qa")
        assertEquals(
            listOf(
                "videos.qa.alummahnow.net",
                "videos.api.qa.alummahnow.net",
                "admin.api.qa.alummahnow.net",
                "auth.qa.alummahnow.net",
                "qa.alummahnow.link",
                "realtime.qa.alummahnow.net"
            ),
            hosts.map(qa::host)
        )
        assertEquals("567a2cbc-dab8-4d5c-9437-a9e61c7120f5", production.oauthClient("viewer"))
        assertEquals("111648c6-24e6-4c35-8bcf-f50ab5c0d96d", production.oauthClient("tv"))
        assertEquals("6f8073c6-754b-4d63-bf80-0546214e0d62", production.oauthClient("studio"))
        assertEquals("6634c4c9-a80d-4961-9427-d997349f8ea2", production.oauthClient("admin"))
    }

    @Test fun `no two brands share an app ID, a scheme or a host`() {
        val apps = listOf("viewer", "tv", "studio")
        fun unique(values: List<String>) = assertEquals(values.distinct(), values)
        unique(catalog.brands.flatMap { b -> apps.map(b::applicationId) } + catalog.sharedApplicationId("admin"))
        unique(catalog.brands.flatMap { b -> listOf("viewer", "studio").map(b::urlScheme) } + catalog.sharedUrlScheme("admin"))
        unique(catalog.brands.flatMap { b -> listOf("production", "qa").flatMap { env -> listOf("web", "api", "auth").map(b.environment(env)::host) } })
    }

    @Test fun `the test brand is no choice in Admin`() {
        assertTrue(catalog.brand("testbrand").isTest)
        val shown = (JsonSlurper().parseText(catalog.adminJson("production")) as List<*>).map { (it as Map<*, *>)["id"] }
        assertEquals(catalog.real.map { it.id }, shown)
        assertFalse("testbrand" in shown)
    }

    @Test fun `an unknown brand or value stops the build`() {
        assertThrows(GradleException::class.java) { catalog.brand("nobody") }
        assertThrows(GradleException::class.java) { ours.environment("moon") }
        assertThrows(GradleException::class.java) { ours.applicationId("watch") }
        // Stage has no Android build, so no client there.
        assertThrows(GradleException::class.java) { ours.environment("stage").oauthClient("viewer") }
    }

    @Test fun `the Arabic prefix joins the name`() {
        assertEquals("للأمة الآن", withLam("الأمة الآن"))
        assertEquals("للغة", withLam("اللغة"))
        assertEquals("لنيمبوس", withLam("نيمبوس"))
        assertEquals("لـ\u00A0Nimbus", withLam("Nimbus"))
    }

    @Test fun `text takes the brand in both languages`() {
        val tokens = BrandTemplates.tokens(ours)
        assertEquals("Welcome to Al Ummah Now", BrandTemplates.fill("Welcome to {brand}", "en", tokens, "t"))
        assertEquals("مرحبًا بك في الأمة الآن", BrandTemplates.fill("مرحبًا بك في {brand}", "ar", tokens, "t"))
        assertEquals("حسابك للأمة الآن", BrandTemplates.fill("حسابك {brand_li}", "ar", tokens, "t"))
        assertEquals("O\\'Neil &amp; Co", BrandTemplates.escape("O'Neil & Co"))
    }

    @Test fun `a prefix typed onto the name, or an unknown placeholder, is refused`() {
        val tokens = BrandTemplates.tokens(ours)
        listOf("بـ{brand}", "ل{brand}", "و{brand_short}").forEach {
            assertThrows(it, GradleException::class.java) { BrandTemplates.fill(it, "ar", tokens, "t") }
        }
        assertThrows(GradleException::class.java) { BrandTemplates.fill("{brnad}", "en", tokens, "t") }
    }

    @Test fun `a string in one language only is reported`() {
        val templates = Files.createTempDirectory("brand").toFile()
        fun write(dir: String, text: String) = File(templates, "$dir/strings.xml").apply { parentFile.mkdirs() }.writeText("<resources>$text</resources>")
        write("values", "<string name=\"a\">A</string><string name=\"b\">B</string><string name=\"c\" translatable=\"false\">C</string>")
        write("values-ar", "<string name=\"a\">أ</string><string name=\"d\">د</string>")
        assertEquals(listOf("b has no Arabic", "d has no English"), BrandTemplates.missingTranslations(templates))
    }
}
