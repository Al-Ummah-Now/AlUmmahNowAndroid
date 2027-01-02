package net.alummahnow.core.bridge.ads

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdModelsTest {
    private val during = Instant.parse("2027-01-10T12:00:00Z")

    @Test fun `reads the contract's example`() {
        val ad = AdReader.read(answer(AD_JSON)).single()
        assertEquals(AD_ID, ad.id)
        assertEquals(AdSponsor("Dalw Water Trust", isOwn = false), ad.sponsor)
        assertNull(ad.paidBy)
        assertEquals("https://www.dalw.example/wells?from=alummahnow", ad.linkUrl)
        assertEquals("dalw.example", ad.linkDomain)
        assertEquals(LocalDate.of(2027, 1, 5) to LocalDate.of(2027, 2, 4), ad.days)
    }

    @Test fun `the days are whole US Eastern days across the change of the clocks`() {
        val ad = AdReader.read(
            answer(adWith("startsAt" to "\"2027-03-01T05:00:00.000Z\"", "endsAt" to "\"2027-04-01T04:00:00.000Z\""))
        ).single()
        assertEquals(LocalDate.of(2027, 3, 1) to LocalDate.of(2027, 3, 31), ad.days)
    }

    @Test fun `reads who paid, no line, and our own ad`() {
        val ad = AdReader.read(
            answer(adWith("paidBy" to "\"Noor Fund\"", "body" to "null", "sponsor" to """{"name":"Studio","kind":"own"}"""))
        ).single()
        assertEquals("Noor Fund", ad.paidBy)
        assertNull(ad.body)
        assertTrue(ad.sponsor.isOwn)
    }

    @Test fun `an answer that is not ours has no ads`() {
        val strange = listOf(
            "", "null", "[]", "not json", "{}",
            answer(AD_JSON, head = """"success":true,"version":2"""),
            answer(AD_JSON, head = """"success":true,"version":"1""""),
            answer(AD_JSON, head = """"success":true"""),
            answer(AD_JSON, head = """"success":false,"version":1"""),
            answer(AD_JSON, head = """"success":"true","version":1"""),
            answer(AD_JSON, head = """"version":1"""),
            """{"success":true,"version":1}""",
            """{"success":true,"version":1,"ads":{}}"""
        )
        strange.forEach { assertEquals(it, emptyList<AdItem>(), AdReader.read(it)) }
    }

    @Test fun `a field beside the ads is ignored, and one inside an ad leaves that ad out`() {
        assertEquals(1, AdReader.read(answer(AD_JSON, head = """"success":true,"version":1,"next":7""")).size)
        val unknown = listOf(
            adWith("country" to "\"US\""),
            adWith("sponsor" to """{"name":"D","kind":"sponsor","logo":"x"}"""),
            adWith("image" to """{"url":"https://i.example/1.jpg","alt":"A well","dark":"x"}"""),
            adWith("link" to """{"url":"https://dalw.example/","domain":"dalw.example","app":"x"}""")
        )
        unknown.forEach { assertEquals(it, listOf(AD_ID), AdReader.read(answer(it, AD_JSON)).map(AdItem::id)) }
    }

    @Test fun `an ad with something missing or strange is left out`() {
        val keys = listOf("id", "sponsor", "paidBy", "headline", "body", "image", "link", "weight", "startsAt", "endsAt")
        val broken = keys.map { adWith(it to null) } + listOf(
            "7",
            adWith("id" to "\" \""),
            adWith("id" to "7"),
            adWith("headline" to "\"\""),
            adWith("body" to "\"\""),
            adWith("paidBy" to "false"),
            adWith("weight" to "4"),
            adWith("weight" to "0"),
            adWith("weight" to "1.5"),
            adWith("weight" to "\"1\""),
            adWith("startsAt" to "\"soon\""),
            adWith("endsAt" to "1"),
            adWith("sponsor" to """{"name":"D","kind":"partner"}"""),
            adWith("sponsor" to """{"name":"","kind":"sponsor"}"""),
            adWith("image" to """{"url":"https://i.example/1.jpg","alt":""}"""),
            adWith("image" to """{"url":"file:///data/x.jpg","alt":"A well"}"""),
            adWith("link" to """{"url":"https://other.example/","domain":"dalw.example"}"""),
            adWith("link" to """{"url":"http://dalw.example/","domain":"dalw.example"}"""),
            adWith("link" to """{"url":"javascript:alert(1)","domain":"dalw.example"}"""),
            adWith("link" to """{"url":"https://a:b@dalw.example/","domain":"dalw.example"}""")
        )
        broken.forEach { assertEquals(it, emptyList<AdItem>(), AdReader.read(answer(it))) }
    }

    @Test fun `reads ten ads at most`() {
        assertEquals(10, AdReader.read(answer(*Array(12) { AD_JSON })).size)
    }

    @Test fun `picks by weight`() {
        val ads = listOf(adNamed("a"), adNamed("b", weight = 3))
        val picked = (0 until 100).map { pickAd(ads, emptySet(), during) { it / 100.0 }?.id }
        assertEquals(mapOf("a" to 25, "b" to 75), picked.groupingBy { it }.eachCount())
    }

    @Test fun `picks no hidden ad, and none outside its dates`() {
        val a = adNamed("a")
        val b = adNamed("b")
        assertEquals("b", pickAd(listOf(a, b), setOf("a"), during) { 0.0 }?.id)
        assertNull(pickAd(listOf(a, b), setOf("a", "b"), during))
        assertNull(pickAd(emptyList(), emptySet(), during))
        assertNull(pickAd(listOf(a), emptySet(), a.startsAt.minusMillis(1)))
        assertEquals("a", pickAd(listOf(a), emptySet(), a.startsAt)?.id)
        assertEquals("a", pickAd(listOf(a), emptySet(), a.endsAt.minusMillis(1))?.id)
        assertNull(pickAd(listOf(a), emptySet(), a.endsAt))
    }
}
