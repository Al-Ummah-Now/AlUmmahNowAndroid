package net.alummahnow.core.bridge.ads

import java.time.Instant
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.CoreError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every way to have no ad, and the five minutes of an answer. */
class OwnAdsTest {
    private val ad = adNamed("adc_1")

    private inner class Api(var list: List<AdItem> = listOf(ad)) : AdsApi {
        var asked = 0
        val counted = mutableListOf<String>()
        var meanwhile: () -> Unit = {}

        override suspend fun ads(surface: AdSurface, language: AdLanguage): List<AdItem> {
            asked++
            meanwhile()
            return list
        }

        override suspend fun count(creative: String, surface: AdSurface, language: AdLanguage, event: AdCountEvent) {
            counted += "$creative ${surface.key} ${language.key} ${event.key}"
        }
    }

    private class Host(override var viewer: AdViewer = AdViewer.Guest) : AdsHost {
        var token: () -> String? = { "token-1" }
        var feature: Boolean? = true
        val askedWith = mutableListOf<String?>()
        override var isOnline = true

        override suspend fun accessToken() = token()
        var meanwhile: () -> Unit = {}
        override suspend fun adsFeature(token: String?): Boolean? {
            askedWith += token
            meanwhile()
            return feature
        }
    }

    private val api = Api()
    private val host = Host()
    private var clock = 0L
    private var now = Instant.parse("2027-01-10T12:00:00Z")
    private val hidden = HiddenAds()
    private val ads = OwnAds(api, host, hidden, now = { now }, clock = { clock }, random = { 0.0 })

    private suspend fun ask() = ads.ask(AdSurface.HOME, AdLanguage.ENGLISH)
    private fun memory(surface: AdSurface = AdSurface.HOME, language: AdLanguage = AdLanguage.ENGLISH) = ads.fromMemory(surface, language)

    private suspend fun assertNotAsked() {
        assertNull(ask())
        assertEquals("the server was asked for ads", 0, api.asked)
        assertNull(memory())
    }

    @Test fun `a guest is asked about without a token`() = runTest {
        assertEquals(ad, ask()?.ad)
        assertEquals(listOf<String?>(null), host.askedWith)
    }

    @Test fun `an account is asked about with its token`() = runTest {
        host.viewer = AdViewer.Account("u-1")
        assertEquals(ad, ask()?.ad)
        assertEquals(listOf<String?>("token-1"), host.askedWith)
    }

    @Test fun `no ads when the switch is off, missing or unreadable`() = runTest {
        host.feature = false
        assertNotAsked()
        ads.forget()
        host.feature = null
        assertNotAsked()
    }

    @Test fun `signed in but no valid token is no ads, and is not asked about as a guest`() = runTest {
        host.viewer = AdViewer.Account("u-1")
        val noToken: List<() -> String?> = listOf({ null }, { " " }, { throw CoreError.NotSignedIn() })
        for (token in noToken) {
            host.token = token
            assertNotAsked()
        }
        host.viewer = AdViewer.Unknown
        host.token = { "token-1" }
        assertNotAsked()
        assertEquals(emptyList<String?>(), host.askedWith)
    }

    @Test fun `no ads offline, also not from memory, and nothing is counted`() = runTest {
        ask()
        host.isOnline = false
        assertNull(memory())
        assertNull(ask())
        assertEquals(1, api.asked)
        ads.count(ad, AdSurface.HOME, AdLanguage.ENGLISH, AdCountEvent.SHOWN)
        assertEquals(emptyList<String>(), api.counted)
    }

    @Test fun `no ads when the list is empty`() = runTest {
        api.list = emptyList()
        assertNull(ask())
    }

    @Test fun `an answer for the one before a sign-in is dropped`() = runTest {
        api.meanwhile = { host.viewer = AdViewer.Account("u-1") }
        assertNull(ask())
        assertNull(memory())
    }

    @Test fun `an answer is for its place, language and person`() = runTest {
        ask()
        assertEquals(ad, memory()?.ad)
        assertNull(memory(surface = AdSurface.WATCH))
        assertNull(memory(language = AdLanguage.ARABIC))
        host.viewer = AdViewer.Account("u-1")
        assertNull(memory())
    }

    @Test fun `an answer older than five minutes shows nothing`() = runTest {
        val pick = ask()!!
        clock = OwnAds.FRESH_MS - 1
        assertNotNull(memory())
        assertTrue(ads.mayShow(pick))
        clock = OwnAds.FRESH_MS
        assertNull(memory())
        assertFalse(ads.mayShow(pick))
    }

    @Test fun `an ad that ends meanwhile is not shown`() = runTest {
        val pick = ask()!!
        now = ad.endsAt
        assertFalse(ads.mayShow(pick))
        assertNull(memory())
    }

    @Test fun `no answer is kept after the switch went off or the app was left`() = runTest {
        ask()
        ads.forget()
        assertFalse(ads.isKnownOn)
        assertNull(memory())
        ask()
        host.feature = false
        ask()
        assertNull(memory())
    }

    @Test fun `a no ends the answers of every place at once`() = runTest {
        ask()
        ads.ask(AdSurface.WATCH, AdLanguage.ENGLISH)
        host.feature = false
        assertFalse(ads.isOn())
        assertNull(memory())
        assertNull(memory(surface = AdSurface.WATCH))
        host.feature = true
        clock = OwnAds.FRESH_MS - 1
        assertNull(memory())
    }

    @Test fun `a no is remembered for five minutes, a yes is always looked at again`() = runTest {
        host.feature = false
        assertFalse(ads.isOn())
        clock = OwnAds.FRESH_MS - 1
        assertFalse(ads.isOn())
        assertEquals(1, host.askedWith.size)
        host.feature = true
        clock = OwnAds.FRESH_MS
        assertTrue(ads.isOn())
        assertTrue(ads.isOn())
        assertEquals(3, host.askedWith.size)
    }

    @Test fun `a no is for one person, and is forgotten with the rest`() = runTest {
        host.feature = false
        ads.isOn()
        host.feature = true
        ads.forget()
        assertTrue(ads.isOn())
        host.feature = false
        ads.isOn()
        host.feature = true
        host.viewer = AdViewer.Account("u-1")
        assertTrue(ads.isOn())
    }

    @Test fun `an unreadable answer is not remembered as a no`() = runTest {
        host.feature = null
        assertFalse(ads.isOn())
        host.feature = true
        assertTrue(ads.isOn())
    }

    @Test fun `a request on its way when everything is forgotten is not kept`() = runTest {
        api.meanwhile = { ads.forget() }
        assertNull(ask())
        api.meanwhile = {}
        // Known again, so only the dropped answer itself can be missing
        assertTrue(ads.isOn())
        assertNull(memory())
        host.meanwhile = { ads.forget() }
        assertFalse(ads.isOn())
        assertFalse(ads.isKnownOn)
    }

    @Test fun `an empty answer is known to be empty, for its place and five minutes`() = runTest {
        assertFalse(ads.isKnownEmpty(AdSurface.HOME, AdLanguage.ENGLISH))
        api.list = emptyList()
        ask()
        assertTrue(ads.isKnownEmpty(AdSurface.HOME, AdLanguage.ENGLISH))
        assertFalse(ads.isKnownEmpty(AdSurface.WATCH, AdLanguage.ENGLISH))
        assertFalse(ads.isKnownEmpty(AdSurface.HOME, AdLanguage.ARABIC))
        clock = OwnAds.FRESH_MS
        assertFalse(ads.isKnownEmpty(AdSurface.HOME, AdLanguage.ENGLISH))
        api.list = listOf(ad)
        ask()
        assertFalse(ads.isKnownEmpty(AdSurface.HOME, AdLanguage.ENGLISH))
    }

    @Test fun `a hidden ad does not come back`() = runTest {
        ask()
        ads.hide(ad.id)
        assertNull(memory())
        assertNull(ask())
    }

    @Test fun `counts the ad and its place`() = runTest {
        ads.count(ad, AdSurface.WATCH, AdLanguage.ARABIC, AdCountEvent.OPENED)
        assertEquals(listOf("adc_1 watch ar opened"), api.counted)
    }
}
