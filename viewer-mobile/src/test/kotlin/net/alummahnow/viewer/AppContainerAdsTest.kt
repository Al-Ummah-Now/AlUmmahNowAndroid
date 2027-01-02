package net.alummahnow.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

/** Ads cost the app's start nothing: what they need is made when a page first wants one. */
class AppContainerAdsTest {
    /** Looked at from outside: the container itself needs the device's native library. */
    @Test fun adsAreMadeWhenFirstUsed() {
        val ads = AppContainer::class.java.declaredFields.filter { it.name.startsWith("ads") }
        assertEquals(listOf(Lazy::class.java), ads.map { it.type })
    }
}
