package net.alummahnow.core.bridge.studio

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreStudioRepositoryTermsTest {
    @Test
    fun `creatorAccess GETs api me creator and decodes termsAccepted`() = runTest {
        val calls = mutableListOf<PathCall>()
        val repo = CoreStudioRepository(
            client = { error("client should not be called directly when executePath is injected") },
            executePath = { call ->
                calls += call
                """{"success":true,"result":{"canUpload":true,"canCreateChannel":true,"termsAccepted":false}}"""
            }
        )
        val access = repo.creatorAccess()
        assertEquals(1, calls.size)
        assertEquals("GET", calls[0].method)
        assertEquals("/api/me/creator", calls[0].pathTemplate)
        assertTrue(calls[0].authRequired)
        assertEquals(false, access.termsAccepted)
    }

    @Test
    fun `acceptCreatorTerms POSTs api me creator terms with auth`() = runTest {
        val calls = mutableListOf<PathCall>()
        val repo = CoreStudioRepository(
            client = { error("client should not be called directly when executePath is injected") },
            executePath = { call ->
                calls += call
                """{"success":true}"""
            }
        )
        repo.acceptCreatorTerms("2026-11-24")
        assertEquals(1, calls.size)
        assertEquals("POST", calls[0].method)
        assertEquals("/api/me/creator/terms", calls[0].pathTemplate)
        assertEquals("""{"version":"2026-11-24"}""", calls[0].bodyJson)
        assertTrue(calls[0].authRequired)
    }

    @Test
    fun `an appeal and a new check are POSTs for that video`() = runTest {
        val calls = mutableListOf<PathCall>()
        val repo = CoreStudioRepository(
            client = { error("client should not be called directly when executePath is injected") },
            executePath = { call ->
                calls += call
                """{"success":true}"""
            }
        )
        repo.appealReview("v1", "It is my own recording.")
        repo.resubmitReview("v1")
        assertEquals(listOf("POST", "POST"), calls.map { it.method })
        assertEquals(listOf("/api/videos/{id}/review/appeal", "/api/videos/{id}/review/resubmit"), calls.map { it.pathTemplate })
        assertTrue(calls.all { it.pathParams == mapOf("id" to "v1") && it.authRequired })
        assertEquals("""{"message":"It is my own recording."}""", calls[0].bodyJson)
        assertEquals(null, calls[1].bodyJson)
    }

    @Test
    fun `a failed video keeps its reason, and is sent to process or publish again`() = runTest {
        val calls = mutableListOf<PathCall>()
        val repo = CoreStudioRepository(
            client = { error("client should not be called directly when executePath is injected") },
            executePath = { call ->
                calls += call
                if (call.method == "GET") {
                    """{"success":true,"result":{"items":[{"id":"v1","studioStatus":"failed","failureKind":"upload",
                        "processingFailure":{"reason":"stalled","recovery":"process_again"}}],"cursor":null}}"""
                } else {
                    """{"success":true,"result":{"results":[{"videoId":"v1","outcome":"team_review"}],"cursor":null}}"""
                }
            }
        )
        val video = repo.content(ContentQuery("c1", ContentStatus.FAILED)).items.single()
        assertEquals("stalled", video.failureReason)
        assertEquals(FailureRetry.PROCESS_AGAIN, video.failureRetry)
        assertEquals(ReprocessOutcome.TEAM_REVIEW, repo.reprocess("v1", "c1"))
        repo.publishNow("v1", "c1")
        assertEquals("/api/channels/{id}/content/reprocess", calls[1].pathTemplate)
        assertEquals(mapOf("id" to "c1"), calls[1].pathParams)
        assertEquals("""{"videoId":"v1"}""", calls[1].bodyJson)
        assertEquals("/api/videos/{id}/publish-now", calls[2].pathTemplate)
        assertEquals(mapOf("id" to "v1"), calls[2].pathParams)
        assertEquals("c1", calls[2].headers["channelId"])
    }

    @Test
    fun `content asks for the status and reads the queue, the summary reads both counts`() = runTest {
        val calls = mutableListOf<PathCall>()
        val repo = CoreStudioRepository(
            client = { error("client should not be called directly when executePath is injected") },
            executePath = { call ->
                calls += call
                if (call.pathTemplate.endsWith("summary")) {
                    """{"success":true,"result":{"counts":{"published":3,"in_review":2,"not_approved":1}}}"""
                } else {
                    """{"success":true,"result":{"items":[{"id":"v1","studioStatus":"in_review"}],"cursor":null,"reviewQueueMinutes":40}}"""
                }
            }
        )
        val page = repo.content(ContentQuery("c1", ContentStatus.IN_REVIEW))
        assertEquals("in_review", calls.single().query["status"])
        assertEquals(ContentStatus.IN_REVIEW, page.items.single().status)
        assertEquals(40, page.reviewQueueMinutes)
        assertEquals(ContentCounts(published = 3, inReview = 2, notApproved = 1), repo.counts("c1"))
    }

    @Test
    fun `acceptCreatorTerms surfaces 404 as CoreError NotFound`() = runTest {
        val repo = CoreStudioRepository(
            client = { error("unused") },
            executePath = { throw AunException.NotFound(null, "Not Found") }
        )
        val result = runCatching { repo.acceptCreatorTerms("2026-11-24") }
        assertTrue(result.exceptionOrNull() is CoreError.NotFound)
    }

    @Test
    fun `a 409 is changed Terms, any other failure is not`() = runTest {
        suspend fun failure(e: Exception) =
            runCatching {
                CoreStudioRepository(client = { error("unused") }, executePath = { throw e }).acceptCreatorTerms("v")
            }.exceptionOrNull()
        assertTrue(failure(AunException.Conflict(null, "The Terms of Service were updated")) is StudioError.TermsChanged)
        assertEquals(503, (failure(AunException.Http(503u, null, "x")) as CoreError.Http).code)
    }

    @Test
    fun `softDeleteSupported caches per channel so feature off on one channel never disables another`() = runTest {
        val calls = mutableListOf<String>()
        val repo = CoreStudioRepository(
            client = { error("unused") },
            executePath = { call ->
                val ch = call.pathParams.getValue("id")
                calls += ch
                if (ch == "ch-off") {
                    throw AunException.NotFound("feature_off", "feature off")
                }
                """{"success":true,"items":[]}"""
            }
        )
        assertEquals(false, repo.softDeleteSupported("ch-off"))
        assertEquals(true, repo.softDeleteSupported("ch-on"))
        // Subsequent calls use the per-channel cache.
        assertEquals(false, repo.softDeleteSupported("ch-off"))
        assertEquals(true, repo.softDeleteSupported("ch-on"))
        assertEquals(listOf("ch-off", "ch-on"), calls)
    }

    @Test
    fun `bulkUpdate sends the channelId header`() = runTest {
        val calls = mutableListOf<PathCall>()
        val repo = CoreStudioRepository(
            client = { error("unused") },
            executePath = { call ->
                calls += call
                """{"success":true,"results":[{"videoId":"v1","success":true}]}"""
            }
        )
        val result = repo.bulkUpdate(listOf("v1"), "ch-42", BulkChanges(isPublic = false))
        assertEquals(1, result.succeeded)
        assertEquals(1, calls.size)
        assertEquals("POST", calls[0].method)
        assertEquals("/api/videos/bulk-update", calls[0].pathTemplate)
        assertEquals("ch-42", calls[0].headers["channelId"])
    }

    @Test
    fun `legacy channels fallback assigns OWNER role for scope mine`() = runTest {
        val repo = CoreStudioRepository(
            client = { error("unused") },
            executePath = { call ->
                if (call.pathTemplate == "/api/channels/access") {
                    throw AunException.NotFound(null, "not found")
                }
                """{"cursor":"","limit":100,"data":[{"id":"c1","name":"Legacy Channel"}]}"""
            }
        )
        val channels = repo.channels()
        assertEquals(ChannelRole.OWNER, channels.single().role)
    }
}
