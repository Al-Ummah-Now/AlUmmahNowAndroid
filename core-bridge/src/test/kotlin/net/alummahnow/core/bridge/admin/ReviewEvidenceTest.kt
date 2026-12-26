package net.alummahnow.core.bridge.admin

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.alummahnow.core.bridge.CoreError
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a review says about each thing the check found, on answers of the server's own code (`review-flag-answers.json`, made from
 * admin-api's routes with invented names and videos). The Apple app reads the same file.
 */
class ReviewEvidenceTest {
    private val hosts = setOf("images.example.org")

    private fun detail(name: String): ReviewDetail {
        val steps = Json.parseToJsonElement(checkNotNull(javaClass.getResource("/fixtures/review-flag-answers.json")).readText()).jsonArray
        val step = steps.map { it.jsonObject }.first { it.getValue("name").jsonPrimitive.content == name }
        val path = step.getValue("path").jsonPrimitive.content
        return MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(step.getValue("answer").toString()))
            repeat(2) { server.enqueue(MockResponse().setResponseCode(404)) }
            server.start()
            val base = server.url("/").toString()
            runBlocking { HttpReviewService(base, base, accessToken = { "tok" }).detail(path.substringAfterLast('/')) }
        }
    }

    private fun finding(
        source: String = "transcript",
        category: String = "hate",
        score: Double = 0.5,
        id: String = "1",
        text: String? = null,
        quote: String? = null,
        field: String? = null,
        media: String? = null,
        quran: String? = null
    ) = ReviewFinding(id, source, category, score, text = text, quote = quote, field = field, mediaKey = media, quranRef = quran)

    @Test fun `a review says what each flag is about`() {
        val review = detail("open")
        assertTrue(review.item.isOnlyRecorded)
        assertEquals(62 to 5, review.item.picturesChecked to review.item.picturesSkipped)
        assertEquals(setOf("f1"), review.decisive)
        assertEquals(listOf("f1", "f3", "f4", "f2"), review.orderedFindings.map { it.id })
        val flags = review.findings.associateBy { it.id }

        val said = flags.getValue("f1")
        assertEquals("send it to my own account", said.words?.words)
        assertTrue(said.words!!.before.endsWith("If you want to help, "))
        assertEquals(FlagMoment(FlagMoment.Kind.EXACT, 24_000, 29_000, 21_000), said.moment)
        assertFalse(said.wasFoundInAnotherThan(review.subject))

        val written = flags.getValue("f2")
        assertEquals("description", written.field)
        assertNull(written.moment)
        assertTrue(written.wasFoundInAnotherThan(review.subject))

        val picture = flags.getValue("f3")
        assertTrue(picture.isPictureStored)
        assertEquals("review/v1/a/f3.jpg", picture.mediaKey)
        assertEquals(FlagMoment(FlagMoment.Kind.EXACT, 5_000, null, 2_000), picture.moment)

        // From before the words had their own time: only the passage is known.
        val old = flags.getValue("f4")
        assertEquals("", old.words?.words)
        assertEquals(FlagMoment(FlagMoment.Kind.PASSAGE, 60_000, 120_000, 60_000), old.moment)
        assertNull(old.isDecisive)
    }

    @Test fun `a video that passed was held by nothing`() {
        val review = detail("passed")
        assertEquals("approve", review.item.route)
        assertTrue(review.findings.isEmpty() && review.decisive.isEmpty())
        assertFalse(review.item.isOnlyRecorded)
    }

    @Test fun `an older server says less`() {
        val row = """{"id":"f","source":"transcript","category":"hate","score":0.5,"at_ms":1000,"text":"A passage"}"""
        val old = HttpReviewService.parseFinding(Json.parseToJsonElement(row).jsonObject)
        assertTrue(old.quote == null && old.field == null && old.isDecisive == null && !old.isAboutTime)
        assertEquals(MarkedText("A passage"), old.words)
        val item = HttpReviewService.parseItem(Json.parseToJsonElement("""{"id":"r","subject_id":"v"}""").jsonObject)
        assertTrue(item.picturesChecked == null && item.route == null)
    }

    @Test fun `words are marked where they are`() {
        assertEquals(
            MarkedText("أمثالك ", "لا يحق لهم", " الكلام هنا"),
            finding(text = "أمثالك لا يحق لهم الكلام هنا", quote = "لا يحق لهم").words
        )
        // Words that are not in the passage are shown alone.
        assertEquals(MarkedText(words = "these words"), finding(text = "Something else", quote = "these words").words)
        assertEquals(true, finding(text = "a".repeat(500)).words?.isCut)
        assertNull(finding().words)
    }

    @Test fun `a changed text is noticed and a part of it is not`() {
        val subject = ReviewSubject("v", "Winter appeal", "Give what you can.", listOf("winter"))
        fun isOld(text: String, field: String?) =
            finding("metadata", text = text, quote = text, field = field).wasFoundInAnotherThan(subject)
        assertFalse(isOld("winter  APPEAL!", "title"))
        assertTrue(isOld("Summer appeal", "title"))
        assertTrue(isOld("Give now or never", "description"))
        assertFalse(isOld("what you can", null))
        assertTrue(isOld("now or never", null))
        assertFalse(finding(text = "said", quote = "said").wasFoundInAnotherThan(subject))
        assertFalse("vowel marks and spaces are no change", MarkedText.wasChanged("سَلامٌ عليكم", "سلام عليكم"))
    }

    @Test fun `a picture is never asked of a stranger`() {
        fun picture(key: String?) = finding("thumbnail", media = key).publishedPicture(hosts)
        assertEquals("https://images.example.org/a.jpg", picture("https://images.example.org/a.jpg"))
        val others = listOf(
            null,
            "",
            "review/v/1.jpg",
            "https://example.com/a.jpg",
            "http://images.example.org/a.jpg",
            "https://images.example.org.example.com/a.jpg",
            "https://images.example.org:8443/a.jpg",
            "https://someone@images.example.org/a.jpg",
            "file:///etc/passwd"
        )
        for (key in others) assertNull("$key", picture(key))
    }

    @Test fun `a picture that is not kept says so and nothing is asked`() = runTest {
        MockWebServer().use { server ->
            server.start()
            val base = server.url("/").toString()
            val service = HttpReviewService(base, base, accessToken = { "tok" }, hosts = hosts)
            for (key in listOf(null, "https://example.com/a.jpg")) {
                assertThrows(CoreError.NotFound::class.java) { runBlocking { service.picture("r", finding("thumbnail", media = key)) } }
            }
            assertEquals(0, server.requestCount)
            server.enqueue(MockResponse().setBody("bytes"))
            assertEquals("bytes", service.picture("r", finding("frame", media = "review/v/1.jpg")).decodeToString())
            assertEquals("/api/review/r/media?key=review%2Fv%2F1.jpg", server.takeRequest().path)
        }
    }

    /** The same choice as the web's for a review that does not name what held it. */
    @Test fun `the strongest of its kind held an older review`() {
        val findings = listOf(
            finding("metadata", "spam", 0.9, "spam"),
            finding("transcript", "charity_scam", 0.7, "scam"),
            finding("frame", "gore", 0.5, "gore"),
            finding("frame", "minor_present", 0.8, "child"),
            finding("transcript", "hate", 1.0, "recited", quran = "2:190")
        )
        fun held(cause: HoldCause?, route: String? = null) =
            ReviewDetail(ReviewItem("r", "v", holdCause = cause, route = route), findings).decisive
        assertEquals(setOf("scam"), held(HoldCause.RISK))
        assertEquals(setOf("gore"), held(HoldCause.NSFW))
        assertEquals(setOf("child"), held(HoldCause.ESCALATION))
        for (cause in listOf(
            HoldCause.CHECK_FAILED,
            HoldCause.BUDGET,
            HoldCause.APPEAL,
            null
        )) {
            assertEquals(emptySet<String>(), held(cause))
        }
        assertEquals(emptySet<String>(), held(HoldCause.RISK, route = "approve"))
    }

    @Test fun `a sensitive picture covers the review`() {
        fun covered(finding: ReviewFinding) = ReviewDetail(ReviewItem("r", "v"), listOf(finding)).isSensitive
        assertTrue(covered(finding("frame", "disturbing")))
        assertFalse(covered(finding("frame", "spam")))
        assertFalse(covered(finding("metadata", "sexual")))
    }
}
