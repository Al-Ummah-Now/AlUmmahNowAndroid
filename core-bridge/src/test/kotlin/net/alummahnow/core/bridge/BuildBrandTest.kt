package net.alummahnow.core.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** A build without `-Paun.brand` is Al Ummah Now's. */
class BuildBrandTest {
    @Test fun `the build's brand is Al Ummah Now`() {
        assertEquals("default", BuildBrand.id)
        assertEquals("Al Ummah Now", BuildBrand.name.of("en"))
        assertEquals("الأمة الآن", BuildBrand.name.of("ar"))
        // Servers and file names already in use.
        assertEquals("AlUmmahNow", BuildBrand.userAgent)
        assertEquals("al-ummah-now", BuildBrand.fileName)
        assertEquals("alummahnow", BuildBrand.viewerScheme)
    }

    @Test fun `a host belongs to its own environment, and an unknown host to none`() {
        assertEquals("alummahnow.link", BuildBrand.siteOfWeb("videos.alummahnow.net")?.shortLinks)
        assertEquals("videos.qa.alummahnow.net", BuildBrand.siteOf("VIDEOS.API.QA.ALUMMAHNOW.NET")?.web)
        assertNull(BuildBrand.siteOf("videos.nimbus-video.example"))
        assertThrows(IllegalArgumentException::class.java) { SupportLinks.helpUrl("en", "videos.nimbus-video.example") }
    }
}
