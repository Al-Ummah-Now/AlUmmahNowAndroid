package net.alummahnow.design

import java.io.IOException
import kotlinx.coroutines.test.runTest
import net.alummahnow.design.theme.SiteThemeCache
import net.alummahnow.design.theme.SiteThemeStore
import net.alummahnow.fanous.FanousThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The site theme follows admin-api's `GET /public/site-theme`, keeps the last answer, and falls back to Fawanees. */
class SiteThemeStoreTest {
    private class MemoryCache(var value: String? = null) : SiteThemeCache {
        override fun read(): String? = value

        override fun write(id: String) {
            value = id
        }
    }

    private val offline: suspend () -> String = { throw IOException("offline") }

    @Test fun `starts on Fawanees with nothing kept`() {
        assertEquals(FanousThemeId.FAWANEES, SiteThemeStore(read = null, cache = MemoryCache()).id.value)
        assertEquals(FanousThemeId.FALLBACK, FanousThemeId.FAWANEES)
    }

    @Test fun `every theme the websites can show exists natively`() {
        // SITE_THEMES in AlUmmahNow packages/shared-types/src/site-theme.ts
        for (id in listOf("lantern", "zujaj", "nahas", "fawanees")) {
            assertEquals(id, FanousThemeId.fromSite(id).wire)
        }
    }

    @Test fun `follows the endpoint and keeps the answer`() = runTest {
        val cache = MemoryCache()
        val store = SiteThemeStore(read = { "nahas" }, cache = cache)
        store.refresh()
        assertEquals(FanousThemeId.NAHAS, store.id.value)
        assertEquals("nahas", cache.value)
    }

    @Test fun `the next launch starts on the kept theme and keeps it offline`() = runTest {
        val cache = MemoryCache("zujaj")
        val store = SiteThemeStore(read = offline, cache = cache)
        assertEquals(FanousThemeId.ZUJAJ, store.id.value)
        store.refresh()
        assertEquals(FanousThemeId.ZUJAJ, store.id.value)
        assertEquals("zujaj", cache.value)
    }

    @Test fun `offline with nothing kept is Fawanees`() = runTest {
        val cache = MemoryCache()
        val store = SiteThemeStore(read = offline, cache = cache)
        store.refresh()
        assertEquals(FanousThemeId.FAWANEES, store.id.value)
        assertNull(cache.value)
    }

    @Test fun `a theme package made in the admin, or any unknown id, is Fawanees`() = runTest {
        val cache = MemoryCache("lantern")
        val store = SiteThemeStore(read = { "ramadan-2027" }, cache = cache)
        store.refresh()
        assertEquals(FanousThemeId.FAWANEES, store.id.value)
        assertEquals("fawanees", cache.value)
        assertEquals(FanousThemeId.FAWANEES, SiteThemeStore(read = null, cache = MemoryCache("retro")).id.value)
    }

    @Test fun `another brand falls back to its own theme`() = runTest {
        val store = SiteThemeStore(read = offline, cache = MemoryCache(), brandTheme = FanousThemeId.ZUJAJ)
        assertEquals(FanousThemeId.ZUJAJ, store.id.value)
        store.refresh()
        assertEquals(FanousThemeId.ZUJAJ, store.id.value)
    }

    @Test fun `a pinned theme wins and is never read`() = runTest {
        var reads = 0
        val store = SiteThemeStore(read = {
            reads++
            "lantern"
        }, cache = MemoryCache("nahas"), pinned = "zujaj")
        store.refresh()
        assertEquals(FanousThemeId.ZUJAJ, store.id.value)
        assertEquals(0, reads)
    }

    @Test fun `reads at most every 30 seconds unless forced, and a failed read is tried again`() = runTest {
        var now = 0L
        var answer = "lantern"
        var fail = false
        var reads = 0
        val store = SiteThemeStore(
            read = {
                reads++
                if (fail) throw IOException("down")
                answer
            },
            cache = MemoryCache(),
            nowMs = { now }
        )
        store.refresh()
        assertEquals(FanousThemeId.LANTERN, store.id.value)
        answer = "nahas"
        now = SiteThemeStore.MIN_INTERVAL_MS - 1
        store.refresh()
        assertEquals("a read inside the window is skipped", 1, reads)
        assertEquals(FanousThemeId.LANTERN, store.id.value)
        store.refresh(force = true)
        assertEquals(FanousThemeId.NAHAS, store.id.value)

        now += SiteThemeStore.MIN_INTERVAL_MS
        fail = true
        store.refresh()
        assertEquals(FanousThemeId.NAHAS, store.id.value)
        fail = false
        answer = "zujaj"
        store.refresh()
        assertEquals("a failed read does not start the window", 4, reads)
        assertEquals(FanousThemeId.ZUJAJ, store.id.value)
    }

    @Test fun `a cache that cannot be read or written never breaks the theme`() = runTest {
        val broken = object : SiteThemeCache {
            override fun read(): String = error("disk")
            override fun write(id: String) = error("disk")
        }
        val store = SiteThemeStore(read = { "lantern" }, cache = broken)
        assertEquals(FanousThemeId.FAWANEES, store.id.value)
        store.refresh()
        assertEquals(FanousThemeId.LANTERN, store.id.value)
    }
}
