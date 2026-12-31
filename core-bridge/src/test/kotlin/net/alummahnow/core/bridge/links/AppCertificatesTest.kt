package net.alummahnow.core.bridge.links

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class AppCertificatesTest {
    private val play = List(32) { "AB" }.joinToString(":")
    private val answer = """[
        {"relation":["delegate_permission/common.handle_all_urls"],
         "target":{"namespace":"android_app","package_name":"a.studio","sha256_cert_fingerprints":["$play","short"]}},
        {"relation":["x"],"target":{"namespace":"android_app","package_name":"a.app","sha256_cert_fingerprints":["$play"]}},
        {"relation":["x"],"target":{"namespace":"web","site":"https://a.test"}}
    ]"""

    @Test
    fun readsTheCertificatesOfOneApp() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(body = answer))
            assertEquals(setOf("ab".repeat(32)), SiteAppCertificates(server.url("/").toString().trimEnd('/')).of("a.studio"))
            assertEquals("/.well-known/assetlinks.json", server.takeRequest().url.encodedPath)
        }
    }

    @Test
    fun anUnknownAppOrAnAnswerThatCannotBeReadHasNone() {
        assertEquals(emptySet<String>(), SiteAppCertificates.parse(answer, "a.other"))
        for (json in listOf("", "<html>", "{}", "[1, {\"target\": 2}]")) {
            assertEquals(json, emptySet<String>(), SiteAppCertificates.parse(json, "a.studio"))
        }
    }
}
