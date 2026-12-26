package net.alummahnow.core.bridge.admin

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The capture audit went to a route the server did not have, and nobody noticed: every call is now held against its list. */
class AdminRoutesTest {
    @get:Rule internal val api = FakeAdminApis()

    @Test fun `a route the server does not have is no route`() {
        assertTrue(AdminRoutes.has("GET /api/review/r1"))
        assertTrue(AdminRoutes.has("GET /api/review/r1/media?key=a/b"))
        assertTrue(AdminRoutes.has("POST /api/review/audit/capture"))
        assertTrue(AdminRoutes.has("GET /api/content/videos/v1"))
        assertTrue(AdminRoutes.has("GET /api/review/r1/audio"))
        assertFalse(AdminRoutes.has("POST /api/review/audit/recording"))
        assertFalse(AdminRoutes.has("DELETE /api/review/r1"))
        assertFalse(AdminRoutes.has("GET /api/review/"))
    }

    /** The answers are no use here; [FakeAdminApis] holds every line against the list. */
    @Test fun `the review queue asks only for routes the server has`() = runTest {
        val site = api()
        val review = HttpReviewService(site.base, site.base, accessToken = { "tok" })
        for (call in listOf<suspend () -> Any?>(
            { review.queue(ReviewTab.ACTION_NEEDED, null, null) },
            { review.profile() },
            { review.detail("r1") },
            { review.claim("r1") },
            { review.reveal("r1", "player") },
            { review.decide("r1", ReviewDecision.APPROVE, null, null, 1) },
            { review.answer("r1", null, FlagVerdict.WRONG, null) },
            { review.saveMissed("r1", MissedDraft("spam"), null) },
            { review.saveMissed("r1", MissedDraft("spam"), "m1") },
            { review.removeMissed("r1", "m1") },
            { review.setClean("r1", true) },
            { review.media("r1", "review/v1/f.jpg") },
            { review.recordCapture(CaptureEvent.SCREENSHOT, "r1", "install-1") }
        )) {
            runCatching { call() }
        }
        assertEquals(CAPTURE, site.asked.last().body)
        assertTrue(site.lines.size >= 13)
    }

    private companion object {
        val CAPTURE = FakeAdminApi.json("""{"event":"screenshot","installId":"install-1","reviewId":"r1"}""")
    }
}
