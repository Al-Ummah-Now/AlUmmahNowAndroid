package net.alummahnow.core.bridge.admin

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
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

/** What people answer about a review, held against what the server's own code took and gave (`review-flag-answers.json`). */
class ReviewAnswersTest {
    private val steps: List<JsonObject> =
        Json.parseToJsonElement(checkNotNull(javaClass.getResource("/fixtures/review-flag-answers.json")).readText())
            .jsonArray.map { it.jsonObject }

    private fun step(name: String) = steps.first { it.text("name") == name }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    /** Answers as the server did in the step, and holds the call against the one it was made with. */
    private fun <T> on(name: String, call: suspend HttpReviewService.() -> T): T {
        val step = step(name)
        return MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(step.getValue("status").jsonPrimitive.int).setBody(step.getValue("answer").toString())
            )
            repeat(2) { server.enqueue(MockResponse().setResponseCode(404)) }
            server.start()
            val base = server.url("/").toString()
            val result = runCatching { runBlocking { HttpReviewService(base, base, accessToken = { "tok" }).call() } }
            val asked = server.takeRequest()
            assertEquals("${step.text("method")} ${step.text("path")}", "${asked.method} ${asked.path}")
            val body = asked.body.readUtf8().takeIf { it.isNotEmpty() }?.let(Json::parseToJsonElement)
            assertEquals(name, step["body"]?.takeUnless { it is JsonNull }, body)
            result.getOrThrow()
        }
    }

    @Test fun `answers are sent as the server takes them`() {
        assertEquals(listOf("f3"), on("other") { answer("r1", listOf("f3"), FlagVerdict.RIGHT, null) })
        assertEquals(listOf("f1"), on("wrong") { answer("r1", listOf("f1"), FlagVerdict.WRONG, "It is the charity’s own account.") })
        assertEquals(listOf("f2", "f4"), on("allWrong") { answer("r1", null, FlagVerdict.WRONG, "") })
        assertEquals(listOf("f2", "f4"), on("undoAll") { answer("r1", listOf("f2", "f4"), null, null) })

        val said = on("missed") { saveMissed("r1", MissedDraft("spam", 41_000, " A phone number is read out. "), null) }
        assertEquals(38_000L, said.playMs)
        assertTrue(said.by.isMine)
        assertEquals("يوسف حداد", said.by.name("ar"))

        val id = step("missedChanged").text("path").substringAfterLast('/')
        val changed = on("missedChanged") { saveMissed("r1", MissedDraft("other"), id) }
        assertEquals(id, changed.id)
        assertNull(changed.atMs)
        assertNull(changed.note)
        on("missedRemoved") { removeMissed("r1", id) }
        on("clean") { setClean("r2", true) }
    }

    @Test fun `what was answered is read`() {
        val review = on("answered") { detail("r1") }
        assertEquals(listOf(1, 1, 2), listOf(review.count(FlagVerdict.RIGHT), review.count(FlagVerdict.WRONG), review.unanswered))
        val mine = checkNotNull(review.findings.first { it.id == "f1" }.answer)
        assertTrue(mine.by.isMine && mine.by.at != null)
        assertEquals("It is the charity’s own account.", mine.reason)
        val other = checkNotNull(review.findings.first { it.id == "f3" }.answer)
        assertFalse(other.by.isMine)
        assertEquals("Huda Karim" to "هدى كريم", other.by.name("en") to other.by.name("ar"))
        assertEquals(listOf("other"), review.answers?.missed?.map { it.category })
        assertFalse(review.mayBeClean)

        assertTrue(on("passed") { detail("r2") }.mayBeClean)
        val clean = on("passedClean") { detail("r2") }
        assertTrue(clean.item.passedByItself && clean.answers?.clean?.isMine == true)
        assertFalse(clean.mayBeClean)
    }

    @Test fun `a server that takes no answers is asked for none`() {
        val old = AnswerJson.whole(JsonObject(emptyMap()))
        assertNull(old)
        assertFalse(ReviewDetail(ReviewItem("r", "v", route = "approve"), emptyList()).mayBeClean)
        assertNull(HttpReviewService.parseFinding(JsonObject(emptyMap())).answer)
    }

    @Test fun `a refused answer is an error`() {
        assertThrows(CoreError.NotFound::class.java) { on("unknown") { answer("r1", listOf("nope"), FlagVerdict.RIGHT, null) } }
        assertThrows(ReviewError::class.java) { on("notPassed") { setClean("r1", true) } }
        fun refusal(status: Int, code: String) = HttpReviewService.failure(status, """{"code":"$code"}""".toByteArray())
        assertTrue(refusal(403, "senior_only") is ReviewError.SeniorOnly)
        assertTrue(refusal(409, "too_many") is ReviewError.TooMany)
    }

    @Test fun `the lists that need nobody are read`() {
        val recorded = on("recordedList") { queue(ReviewTab.RECORDED, null, null) }.items.single()
        assertTrue(recorded.isOnlyRecorded && recorded.checkedAt != null)
        val passed = on("passedList") { queue(ReviewTab.PASSED, null, null) }.items.single()
        assertTrue(passed.passedByItself)
        assertFalse(passed.copy(decidedAt = passed.checkedAt).passedByItself)
    }
}
